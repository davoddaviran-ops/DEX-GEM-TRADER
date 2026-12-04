package com.memecoinhunter.app.data

import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

data class ScoredPool(
    val pool: DexPool,
    val score: Int?,
    val completeness: Int,
    val componentScores: Map<String, Int?>,
    val securityStatus: String = "NOT VERIFIED — BLOCK BUY"
)

class DexMomentumScorer {

    companion object {
        private const val MIN_LIQUIDITY_USD = 5_000.0
        private const val MIN_VOLUME_1H_USD = 1_000.0
        private const val MIN_VALID_METRICS = 4
        private const val MAX_POOL_AGE_SECONDS = 7 * 24 * 60 * 60L
        private const val MAX_FUTURE_SKEW_SECONDS = 5 * 60L

        // Screening heuristics only; these thresholds are not safety guarantees.
        private const val SEVERE_1H_DRAWDOWN_PERCENT = -15.0
        private const val NEGATIVE_MOMENTUM_PENALTY_PER_PERCENT = 3.0
    }

    private data class Metric(
        val key: String,
        val weight: Int,
        val value: (DexPool) -> Double?,
        val score: (Double) -> Int
    )

    private fun isFreshPool(createdAt: String): Boolean {
        val match = Regex(
            """^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2})(?:\.(\d+))?Z$"""
        ).matchEntire(createdAt) ?: return false
        val fraction = match.groupValues[2].padEnd(3, '0').take(3)
        val normalized = match.groupValues[1] + "." + fraction + "Z"
        val formatter = SimpleDateFormat(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            Locale.US
        ).apply {
            isLenient = false
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val position = ParsePosition(0)
        val parsed = formatter.parse(normalized, position) ?: return false
        if (position.index != normalized.length) return false

        val ageMillis = System.currentTimeMillis() - parsed.time
        return ageMillis >= -MAX_FUTURE_SKEW_SECONDS * 1000L &&
            ageMillis <= MAX_POOL_AGE_SECONDS * 1000L
    }

    private fun logarithmicScore(
        value: Double,
        minimum: Double,
        maximum: Double
    ): Int {
        if (!value.isFinite() || value <= minimum) return 0
        val ratio = ln(value / minimum) / ln(maximum / minimum)
        return (ratio * 100.0).roundToInt().coerceIn(0, 100)
    }

    private val metrics = listOf(
        Metric("volume_1h", 25,
            { it.volume1hUsd?.takeIf { v -> v.isFinite() && v >= 0.0 } },
            { logarithmicScore(it, MIN_VOLUME_1H_USD, 100_000.0) }),
        Metric("unique_traders", 20,
            { it.uniqueTraders1h?.toDouble()?.takeIf { v -> v > 0.0 } },
            { logarithmicScore(it, 5.0, 100.0) }),
        Metric("liquidity", 25,
            { it.liquidityUsd?.takeIf { v -> v.isFinite() && v >= 0.0 } },
            { logarithmicScore(it, MIN_LIQUIDITY_USD, 100_000.0) }),
        Metric("price_momentum", 15,
            { it.priceChange1h?.takeIf { v -> v.isFinite() } },
            {
                if (!it.isFinite() || it <= 0.0) 0
                else ((it.coerceAtMost(20.0) / 20.0) * 100.0)
                    .roundToInt().coerceIn(0, 100)
            }),
        Metric("buy_pressure", 15,
            {
                val buyers = it.buyers1h
                val sellers = it.sellers1h
                if (buyers == null || sellers == null || buyers < 0 || sellers < 0) null
                else {
                    val total = buyers.toDouble() + sellers.toDouble()
                    if (total <= 0.0) null else buyers.toDouble() / total * 100.0
                }
            },
            { it.coerceIn(0.0, 100.0).roundToInt() })
    )

    fun scoreAll(pools: List<DexPool>): List<ScoredPool> {
        if (pools.isEmpty()) return emptyList()
        return pools.map { pool ->
            val components = mutableMapOf<String, Int?>()
            var weightedTotal = 0.0
            var totalWeight = 0
            for (metric in metrics) {
                val value = metric.value(pool)
                val component = value?.let(metric.score)
                components[metric.key] = component
                if (component != null) {
                    weightedTotal += component * metric.weight
                    totalWeight += metric.weight
                }
            }
            val presentCount = components.values.count { it != null }
            val completeness = presentCount * 100 / metrics.size
            val liquidity = pool.liquidityUsd
            val volume = pool.volume1hUsd
            val hasMinimumMarketData =
                liquidity != null && liquidity.isFinite() && liquidity >= MIN_LIQUIDITY_USD &&
                    volume != null && volume.isFinite() && volume >= MIN_VOLUME_1H_USD

            val priceChange = pool.priceChange1h?.takeIf { it.isFinite() }
            val severeDrawdown = priceChange != null &&
                priceChange <= SEVERE_1H_DRAWDOWN_PERCENT
            val eligible = isFreshPool(pool.createdAt) &&
                hasMinimumMarketData && presentCount >= MIN_VALID_METRICS &&
                totalWeight > 0 && !severeDrawdown

            val score = if (eligible) {
                val rawScore = (weightedTotal / totalWeight).roundToInt()
                val downsidePenalty = priceChange
                    ?.takeIf { it < 0.0 }
                    ?.let {
                        (abs(it) * NEGATIVE_MOMENTUM_PENALTY_PER_PERCENT)
                            .roundToInt()
                    } ?: 0
                (rawScore - downsidePenalty).coerceIn(0, 100)
            } else null

            ScoredPool(pool, score, completeness, components)
        }.sortedWith(
            compareByDescending<ScoredPool> { it.score ?: -1 }
                .thenByDescending { it.completeness }
        )
    }
}
