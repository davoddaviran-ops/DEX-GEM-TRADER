package com.memecoinhunter.app.data

data class WatchlistExportEntry(
    val address: String,
    val name: String,
    val symbol: String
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
            appendLine("name,symbol,token_address")
            rows.forEach { entry ->
                append(csvCell(entry.name))
                append(',')
                append(csvCell(entry.symbol))
                append(',')
                append(csvCell(entry.address))
                appendLine()
            }
        }
    }

    private fun csvCell(raw: String): String {
        val value = raw.replace("\r", " ").replace("\n", " ").trim()
        val first = value.firstOrNull()
        val safe = if (first != null && (first in setOf('=', '+', '-', '@') || first.code == 9)) "'" + value else value
        return "\"" + safe.replace("\"", "\"\"") + "\""
    }
}
