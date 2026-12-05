package com.memecoinhunter.app.data

import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class MarketSortOrder {
    SCORE, LIQUIDITY, VOLUME, NEWEST
}

data class MarketFilterConfig(
    val minScore: Int? = null,
    val minLiquidityUsd: Double? = null,
    val minVolume1hUsd: Double? = null,
    val maxAgeHours: Double? = null,
    val sortOrder: MarketSortOrder = MarketSortOrder.SCORE
)

object MarketPoolFilter {
    fun apply(
        pools: List<ScoredPool>,
        config: MarketFilterConfig,
        nowMillis: Long = System.currentTimeMillis()
    ): List<ScoredPool> {
        val filtered = pools.filter { scored ->
            val pool = scored.pool
            (config.minScore == null || (scored.score ?: -1) >= config.minScore) &&
                (config.minLiquidityUsd == null ||
                    (pool.liquidityUsd?.takeIf { it.isFinite() } ?: -1.0) >= config.minLiquidityUsd) &&
                (config.minVolume1hUsd == null ||
                    (pool.volume1hUsd?.takeIf { it.isFinite() } ?: -1.0) >= config.minVolume1hUsd) &&
                (config.maxAgeHours == null ||
                    (poolAgeHours(pool.createdAt, nowMillis)?.let { it <= config.maxAgeHours } == true))
        }
        return when (config.sortOrder) {
            MarketSortOrder.SCORE -> filtered.sortedWith(
                compareByDescending<ScoredPool> { it.score ?: -1 }
                    .thenByDescending { it.completeness }
            )
            MarketSortOrder.LIQUIDITY -> filtered.sortedByDescending {
                it.pool.liquidityUsd?.takeIf { value -> value.isFinite() } ?: -1.0
            }
            MarketSortOrder.VOLUME -> filtered.sortedByDescending {
                it.pool.volume1hUsd?.takeIf { value -> value.isFinite() } ?: -1.0
            }
            MarketSortOrder.NEWEST -> filtered.sortedBy { poolAgeHours(it.pool.createdAt, nowMillis) ?: Double.MAX_VALUE }
        }
    }

    private fun poolAgeHours(createdAt: String, nowMillis: Long): Double? {
        val match = Regex(
            """^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.(\d+))?Z$"""
        ).matchEntire(createdAt) ?: return null
        val fraction = match.groupValues[2].padEnd(3, '0').take(3)
        val normalized = match.groupValues[1] + "." + fraction + "Z"
        val parser = SimpleDateFormat(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            Locale.US
        ).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val date = runCatching { parser.parse(normalized) }.getOrNull() ?: return null
        val age = (nowMillis - date.time) / 3_600_000.0
        return if (age >= -0.0834) age.coerceAtLeast(0.0) else null
    }
}

data class MarketSnapshot(
    val tokenAddress: String,
    val name: String,
    val score: Int?,
    val liquidityUsd: Double?,
    val volume1hUsd: Double?,
    val priceChange1h: Double?
)

/**
 * Parses persisted market snapshots defensively. Corrupt records are skipped rather
 * than coerced into values that could trigger false market alerts.
 */
internal fun parseMarketSnapshots(raw: String?): Map<String, MarketSnapshot> {
    if (raw.isNullOrBlank()) return emptyMap()
    val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyMap()
    val snapshots = linkedMapOf<String, MarketSnapshot>()
    for (index in 0 until minOf(array.length(), 500)) {
        val item = array.optJSONObject(index) ?: continue
        val token = item.opt("token") as? String ?: continue
        if (!isValidSolanaAddress(token)) continue

        val name = (item.opt("name") as? String)
            ?.trim()
            ?.take(80)
            ?.takeIf { it.isNotBlank() } ?: "Unknown"
        val score = strictJsonNonNegativeInt(item.opt("score"))
            ?.takeIf { it in 0..100 }
        fun number(key: String, allowNegative: Boolean = false): Double? {
            val value = strictJsonDouble(item.opt(key)) ?: return null
            return value.takeIf { allowNegative || it >= 0.0 }
        }

        snapshots[token] = MarketSnapshot(
            tokenAddress = token,
            name = name,
            score = score,
            liquidityUsd = number("liquidity"),
            volume1hUsd = number("volume"),
            priceChange1h = number("change", allowNegative = true)
        )
    }
    return snapshots
}

enum class MarketAlertType {
    VOLUME_SURGE, PRICE_DRAWDOWN, LIQUIDITY_DROP, SCORE_CHANGE
}

data class MarketAlert(
    val tokenAddress: String,
    val tokenName: String,
    val type: MarketAlertType,
    val title: String,
    val detail: String
)

object MarketAlertEngine {
    const val VOLUME_SURGE_RATIO = 1.5
    const val PRICE_DRAWDOWN_THRESHOLD = -10.0
    const val LIQUIDITY_DROP_RATIO = 0.75
    const val SCORE_CHANGE_THRESHOLD = 15

    fun snapshot(pools: List<ScoredPool>): Map<String, MarketSnapshot> =
        pools.associate { scored ->
            val pool = scored.pool
            pool.tokenAddress to MarketSnapshot(
                tokenAddress = pool.tokenAddress,
                name = pool.name,
                score = scored.score,
                liquidityUsd = pool.liquidityUsd?.takeIf { it.isFinite() && it >= 0.0 },
                volume1hUsd = pool.volume1hUsd?.takeIf { it.isFinite() && it >= 0.0 },
                priceChange1h = pool.priceChange1h?.takeIf { it.isFinite() }
            )
        }

    fun evaluate(
        previous: Map<String, MarketSnapshot>,
        current: List<ScoredPool>
    ): List<MarketAlert> {
        val alerts = mutableListOf<MarketAlert>()
        for ((token, now) in snapshot(current)) {
            val before = previous[token] ?: continue

            val oldVolume = before.volume1hUsd
            val newVolume = now.volume1hUsd
            if (oldVolume != null && newVolume != null &&
                oldVolume >= 1_000.0 &&
                newVolume >= oldVolume * VOLUME_SURGE_RATIO &&
                newVolume - oldVolume >= 1_000.0
            ) {
                alerts += MarketAlert(
                    token, now.name, MarketAlertType.VOLUME_SURGE,
                    "رشد غیرعادی حجم",
                    "حجم یک‌ساعته از ${oldVolume.toLong()} به ${newVolume.toLong()} دلار رسیده است."
                )
            }

            val oldChange = before.priceChange1h
            val newChange = now.priceChange1h
            if (oldChange != null && newChange != null &&
                oldChange > PRICE_DRAWDOWN_THRESHOLD &&
                newChange <= PRICE_DRAWDOWN_THRESHOLD
            ) {
                alerts += MarketAlert(
                    token, now.name, MarketAlertType.PRICE_DRAWDOWN,
                    "افت شدید قیمت",
                    "تغییر قیمت یک‌ساعته به ${String.format(Locale.US, "%.2f", newChange)}٪ رسیده است."
                )
            }

            val oldLiquidity = before.liquidityUsd
            val newLiquidity = now.liquidityUsd
            if (oldLiquidity != null && newLiquidity != null &&
                oldLiquidity >= 5_000.0 &&
                newLiquidity <= oldLiquidity * LIQUIDITY_DROP_RATIO
            ) {
                alerts += MarketAlert(
                    token, now.name, MarketAlertType.LIQUIDITY_DROP,
                    "کاهش نقدینگی",
                    "نقدینگی از ${oldLiquidity.toLong()} به ${newLiquidity.toLong()} دلار کاهش یافته است."
                )
            }

            val oldScore = before.score
            val newScore = now.score
            if (oldScore != null && newScore != null &&
                abs(newScore - oldScore) >= SCORE_CHANGE_THRESHOLD
            ) {
                alerts += MarketAlert(
                    token, now.name, MarketAlertType.SCORE_CHANGE,
                    "تغییر محسوس امتیاز بازار",
                    "امتیاز بازار از $oldScore به $newScore تغییر کرده است."
                )
            }
        }
        return alerts
    }
}


/**
 * Suppresses repeated notifications for the same token and alert category.
 * The caller persists timestamps so cooldown survives worker restarts.
 */
object MarketAlertCooldownFilter {
    const val DEFAULT_COOLDOWN_MS = 6 * 60 * 60 * 1_000L

    fun key(alert: MarketAlert): String = "${alert.tokenAddress}:${alert.type.name}"

    fun filter(
        alerts: List<MarketAlert>,
        lastSentAt: Map<String, Long>,
        nowMillis: Long,
        cooldownMs: Long = DEFAULT_COOLDOWN_MS
    ): List<MarketAlert> {
        if (cooldownMs <= 0L) return alerts
        return alerts.filter { alert ->
            val previous = lastSentAt[key(alert)] ?: return@filter true
            previous <= 0L || (nowMillis >= previous && nowMillis - previous >= cooldownMs)
        }
    }
}


object MarketAlertTypeFilter {
    fun filter(
        alerts: List<MarketAlert>,
        enabledTypes: Set<MarketAlertType>
    ): List<MarketAlert> = alerts.filter { it.type in enabledTypes }
}
