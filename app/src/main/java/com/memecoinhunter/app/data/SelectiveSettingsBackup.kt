package com.memecoinhunter.app.data

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Versioned, allowlist-only backup for non-sensitive scanner preferences.
 *
 * Wallet/account data, positions, agent state, notification permission state,
 * market snapshots, alert history and diagnostics are intentionally not modeled.
 */
data class SelectiveSettingsBackup(
    val watchlistTokens: Set<String>,
    val sortOrder: String,
    val minScore: Int?,
    val minLiquidity: Double?,
    val minVolume: Double?,
    val maxAgeHours: Double?,
    val watchlistOnly: Boolean,
    val watchlistAlertsOnly: Boolean,
    val enabledAlertTypes: Set<String>
)

object SelectiveSettingsBackupCodec {
    const val SCHEMA_VERSION = 1
    const val MAX_FILE_BYTES = 256 * 1024
    const val MAX_WATCHLIST_ITEMS = 500

    private val sortOrders = setOf("SCORE", "LIQUIDITY", "VOLUME", "NEWEST")
    private val alertTypes = setOf(
        "VOLUME_SURGE", "PRICE_DRAWDOWN", "LIQUIDITY_DROP", "SCORE_CHANGE"
    )
    private val scoreValues = setOf(40, 60, 75)
    private val liquidityValues = setOf(5_000.0, 10_000.0, 25_000.0)
    private val volumeValues = setOf(1_000.0, 5_000.0, 10_000.0)
    private val ageValues = setOf(24.0, 72.0, 168.0)

    fun encode(settings: SelectiveSettingsBackup): String {
        validate(settings)
        val watchlist = JSONArray()
        settings.watchlistTokens.sorted().forEach(watchlist::put)
        val alerts = JSONArray()
        settings.enabledAlertTypes.sorted().forEach(alerts::put)

        val filters = JSONObject()
            .put("sort_order", settings.sortOrder)
            .put("min_score", settings.minScore ?: JSONObject.NULL)
            .put("min_liquidity", settings.minLiquidity ?: JSONObject.NULL)
            .put("min_volume", settings.minVolume ?: JSONObject.NULL)
            .put("max_age_hours", settings.maxAgeHours ?: JSONObject.NULL)
            .put("watchlist_only", settings.watchlistOnly)

        val alertSettings = JSONObject()
            .put("watchlist_alerts_only", settings.watchlistAlertsOnly)
            .put("enabled_alert_types", alerts)

        return JSONObject()
            .put("schema_version", SCHEMA_VERSION)
            .put("watchlist_tokens", watchlist)
            .put("market_filters", filters)
            .put("alert_settings", alertSettings)
            .toString()
            .also { require(it.toByteArray(Charsets.UTF_8).size <= MAX_FILE_BYTES) }
    }

    @Throws(IllegalArgumentException::class)
    fun decode(json: String): SelectiveSettingsBackup {
        require(json.toByteArray(Charsets.UTF_8).size in 1..MAX_FILE_BYTES) {
            "Backup file is empty or too large"
        }
        try {
            val root = JSONObject(json)
            require(root.keys().asSequence().toSet() == setOf(
                "schema_version", "watchlist_tokens", "market_filters", "alert_settings"
            )) { "Unexpected backup fields" }
            require(root.strictInt("schema_version") == SCHEMA_VERSION) {
                "Unsupported backup version"
            }

            val watchlistArray = root.getJSONArray("watchlist_tokens")
            require(watchlistArray.length() <= MAX_WATCHLIST_ITEMS) { "Watchlist is too large" }
            val watchlist = linkedSetOf<String>()
            for (index in 0 until watchlistArray.length()) {
                val address = watchlistArray.get(index) as? String
                    ?: throw IllegalArgumentException("Watchlist entries must be strings")
                require(isValidSolanaAddress(address)) { "Invalid Solana address in watchlist" }
                require(watchlist.add(address)) { "Duplicate watchlist address" }
            }

            val filtersJson = root.getJSONObject("market_filters")
            require(filtersJson.keys().asSequence().toSet() == setOf(
                "sort_order", "min_score", "min_liquidity", "min_volume",
                "max_age_hours", "watchlist_only"
            )) { "Invalid market filter fields" }
            val alertsJson = root.getJSONObject("alert_settings")
            require(alertsJson.keys().asSequence().toSet() == setOf(
                "watchlist_alerts_only", "enabled_alert_types"
            )) { "Invalid alert settings fields" }

            val alertsArray = alertsJson.getJSONArray("enabled_alert_types")
            require(alertsArray.length() <= alertTypes.size) { "Too many alert types" }
            val alerts = linkedSetOf<String>()
            for (index in 0 until alertsArray.length()) {
                val type = alertsArray.get(index) as? String
                    ?: throw IllegalArgumentException("Alert types must be strings")
                require(type in alertTypes) { "Unknown alert type" }
                require(alerts.add(type)) { "Duplicate alert type" }
            }

            val settings = SelectiveSettingsBackup(
                watchlistTokens = watchlist,
                sortOrder = filtersJson.getString("sort_order"),
                minScore = filtersJson.nullableInt("min_score"),
                minLiquidity = filtersJson.nullableDouble("min_liquidity"),
                minVolume = filtersJson.nullableDouble("min_volume"),
                maxAgeHours = filtersJson.nullableDouble("max_age_hours"),
                watchlistOnly = filtersJson.strictBoolean("watchlist_only"),
                watchlistAlertsOnly = alertsJson.strictBoolean("watchlist_alerts_only"),
                enabledAlertTypes = alerts
            )
            validate(settings)
            return settings
        } catch (error: JSONException) {
            throw IllegalArgumentException("Invalid backup JSON", error)
        }
    }

    private fun validate(settings: SelectiveSettingsBackup) {
        require(settings.watchlistTokens.size <= MAX_WATCHLIST_ITEMS)
        require(settings.watchlistTokens.all(::isValidSolanaAddress))
        require(settings.sortOrder in sortOrders)
        require(settings.minScore == null || settings.minScore in scoreValues)
        require(settings.minLiquidity == null || settings.minLiquidity in liquidityValues)
        require(settings.minVolume == null || settings.minVolume in volumeValues)
        require(settings.maxAgeHours == null || settings.maxAgeHours in ageValues)
        require(settings.enabledAlertTypes.all { it in alertTypes })
    }

    private fun JSONObject.strictInt(key: String): Int {
        val value = get(key)
        require(value is Number)
        val number = value.toDouble()
        require(number.isFinite() && number % 1.0 == 0.0 &&
            number >= Int.MIN_VALUE && number <= Int.MAX_VALUE)
        return number.toInt()
    }

    private fun JSONObject.nullableInt(key: String): Int? =
        if (isNull(key)) null else strictInt(key)

    private fun JSONObject.nullableDouble(key: String): Double? {
        if (isNull(key)) return null
        val value = get(key)
        require(value is Number)
        return value.toDouble().also { require(it.isFinite()) }
    }

    private fun JSONObject.strictBoolean(key: String): Boolean {
        val value = get(key)
        require(value is Boolean)
        return value
    }
}
