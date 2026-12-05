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
        assertTrue(csv.startsWith("\uFEFFname,symbol,token_address"))
        assertTrue(csv.indexOf("\"Alpha\"") < csv.indexOf("\"Beta\""))
        assertTrue(!csv.contains("Duplicate"))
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
