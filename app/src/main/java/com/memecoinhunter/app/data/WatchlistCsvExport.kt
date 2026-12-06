package com.memecoinhunter.app.data

import java.math.BigDecimal

data class WatchlistExportEntry(
    val address: String,
    val name: String,
    val symbol: String,
    val score: Int? = null,
    val priceUsd: Double? = null,
    val liquidityUsd: Double? = null,
    val volume1hUsd: Double? = null,
    val priceChange1hPercent: Double? = null,
    val priceChange24hPercent: Double? = null
)

/** Builds spreadsheet-safe CSV without executing formulas from token metadata. */
object WatchlistCsvExport {
    fun build(entries: List<WatchlistExportEntry>): String {
        val rows = entries
            .filter { it.address.isNotBlank() }
            .distinctBy { it.address }
            .sortedBy { it.address }
        return buildString {
            append('\uFEFF')
            appendLine("name,symbol,token_address,score_0_100,price_usd,liquidity_usd,volume_1h_usd,price_change_1h_percent,price_change_24h_percent")
            rows.forEach { entry ->
                append(csvCell(entry.name))
                append(',')
                append(csvCell(entry.symbol))
                append(',')
                append(csvCell(entry.address))
                append(',')
                append(csvCell(entry.score?.takeIf { it in 0..100 }?.toString().orEmpty()))
                append(',')
                append(csvCell(entry.priceUsd.csvNumber()))
                append(',')
                append(csvCell(entry.liquidityUsd.csvNumber()))
                append(',')
                append(csvCell(entry.volume1hUsd.csvNumber()))
                append(',')
                append(csvNumericCell(entry.priceChange1hPercent.csvSignedNumber()))
                append(',')
                append(csvNumericCell(entry.priceChange24hPercent.csvSignedNumber()))
                appendLine()
            }
        }
    }

    private fun Double?.csvNumber(): String =
        this?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }
            .orEmpty()

    private fun Double?.csvSignedNumber(): String =
        this?.takeIf { it.isFinite() }
            ?.let { BigDecimal.valueOf(it).stripTrailingZeros().toPlainString() }
            .orEmpty()

    /** Numeric cells are generated only from finite parsed numbers, so a minus sign is data, not a formula. */
    private fun csvNumericCell(raw: String): String = "\"" + raw + "\""

    private fun csvCell(raw: String): String {
        val value = raw.replace("\r", " ").replace("\n", " ").trim()
        val first = value.firstOrNull()
        val safe = if (first != null && (first in setOf('=', '+', '-', '@') || first.code == 9)) "'" + value else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
