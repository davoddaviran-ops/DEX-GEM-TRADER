package com.memecoinhunter.app.data

import org.junit.Assert.assertTrue
import org.junit.Test

class WatchlistCsvExportTest {
    @Test fun exportsHeaderAndSortedUniqueAddresses() {
        val csv = WatchlistCsvExport.build(
            listOf(
                WatchlistExportEntry("B", "Beta", "BET"),
                WatchlistExportEntry("A", "Alpha", "ALP"),
                WatchlistExportEntry("A", "Duplicate", "DUP")
            )
        )
        assertTrue(csv.startsWith("\uFEFFname,symbol,token_address,score_0_100,price_usd,liquidity_usd,volume_1h_usd,price_change_1h_percent,price_change_24h_percent"))
        assertTrue(csv.indexOf("\"Alpha\"") < csv.indexOf("\"Beta\""))
        assertTrue(!csv.contains("Duplicate"))
    }

    @Test fun exportsAvailableMarketSnapshotValuesAsPlainDecimals() {
        val csv = WatchlistCsvExport.build(
            listOf(
                WatchlistExportEntry(
                    address = "A",
                    name = "Alpha",
                    symbol = "ALP",
                    score = 82,
                    priceUsd = 0.0000123,
                    liquidityUsd = 15000.0,
                    volume1hUsd = 4200.5,
                    priceChange1hPercent = -12.75,
                    priceChange24hPercent = 34.5
                )
            )
        )
        assertTrue(csv.contains("\"82\""))
        assertTrue(csv.contains("\"0.0000123\""))
        assertTrue(csv.contains("\"15000\""))
        assertTrue(csv.contains("\"4200.5\""))
        assertTrue(csv.contains("\"-12.75\""))
        assertTrue(csv.contains("\"34.5\""))
    }

    @Test fun missingOrInvalidMarketValuesRemainBlank() {
        val csv = WatchlistCsvExport.build(
            listOf(
                WatchlistExportEntry(
                    address = "A",
                    name = "Alpha",
                    symbol = "ALP",
                    score = 101,
                    priceUsd = Double.NaN,
                    liquidityUsd = -1.0,
                    volume1hUsd = null
                )
            )
        )
        assertTrue(csv.endsWith("\"Alpha\",\"ALP\",\"A\",\"\",\"\",\"\",\"\",\"\",\"\"\n"))
    }

    @Test fun quotesCommasAndEscapesQuotes() {
        val csv = WatchlistCsvExport.build(
            listOf(WatchlistExportEntry("A", "Token, \"One\"", "T\"O"))
        )
        assertTrue(csv.contains("\"Token, \"\"One\"\"\""))
        assertTrue(csv.contains("\"T\"\"O\""))
    }

    @Test fun prefixesFormulaLikeMetadata() {
        val csv = WatchlistCsvExport.build(
            listOf(WatchlistExportEntry("A", "=HYPERLINK(1)", "+SUM(1,2)"))
        )
        assertTrue(csv.contains("\"'=HYPERLINK(1)\""))
        assertTrue(csv.contains("\"'+SUM(1,2)\""))
    }

    @Test fun ignoresBlankAddresses() {
        val csv = WatchlistCsvExport.build(listOf(WatchlistExportEntry(" ", "Bad", "BAD")))
        assertTrue(!csv.contains("\"Bad\""))
    }
}
