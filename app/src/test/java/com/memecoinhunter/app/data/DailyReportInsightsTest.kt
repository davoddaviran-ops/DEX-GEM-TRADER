package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DailyReportInsightsTest {
    @Test
    fun summarizesCalendarWindowAndClampsInvalidValues() {
        val reports = listOf(
            DailyReport("2026-12-05", 3, 20, 10, 2, 4, emptyList(), 5L),
            DailyReport("2026-12-04", 2, 10, 5, 1, 2, emptyList(), 4L),
            DailyReport("2026-12-03", 0, 0, 0, 0, 0, emptyList(), 3L)
        )
        val summary = DailyReportInsights.summarize(reports, today = "2026-12-05")
        assertEquals(5, summary.totalScans)
        assertEquals(6, summary.totalAlerts)
        assertEquals(2, summary.activeDays)
        assertEquals(50, summary.scoredRatePercent)
        assertEquals("2026-12-05", summary.latestDate)
        assertEquals("2026-11-29", summary.startDate)
        assertEquals(7, summary.dailyBreakdown.size)
    }

    @Test
    fun usesSevenCalendarDaysRatherThanSevenAvailableRecords() {
        val dates = listOf(
            "2026-11-27", "2026-11-28", "2026-11-29", "2026-11-30",
            "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04", "2026-12-05"
        )
        val reports = dates.mapIndexed { index, date ->
            DailyReport(date, 1, 10, 5, 0, 1, emptyList(), index.toLong())
        }
        val summary = DailyReportInsights.summarize(reports, 7, "2026-12-05")
        assertEquals(7, summary.totalScans)
        assertEquals(7, summary.totalAlerts)
        assertEquals("2026-11-29", summary.startDate)
        assertEquals("2026-12-05", summary.endDate)
        assertEquals(7, summary.dailyBreakdown.size)
        assertEquals(50, summary.scoredRatePercent)
    }

    @Test
    fun fillsMissingDaysAndHandlesEmptyData() {
        val reports = listOf(
            DailyReport("2026-12-05", 2, 10, 5, 0, 3, emptyList(), 5L),
            DailyReport("2026-12-02", 1, 10, 5, 0, 1, emptyList(), 2L)
        )
        val summary = DailyReportInsights.summarize(reports, today = "2026-12-05")
        assertEquals(2, summary.activeDays)
        assertEquals(7, summary.dailyBreakdown.size)
        assertEquals(0, summary.dailyBreakdown[0].scans)
        assertEquals(0, DailyReportInsights.summarize(emptyList()).totalScans)
    }
}
