package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DailyReportInsightsTest {
    @Test
    fun summarizesLatestSevenDaysAndClampsInvalidValues() {
        val reports = listOf(
            DailyReport("2026-12-05", 3, 20, 10, 2, 4, emptyList(), 5L),
            DailyReport("2026-12-04", 2, 10, 5, 1, 2, emptyList(), 4L),
            DailyReport("2026-12-03", 0, 0, 0, 0, 0, emptyList(), 3L)
        )
        val summary = DailyReportInsights.summarize(reports)
        assertEquals(5, summary.totalScans)
        assertEquals(6, summary.totalAlerts)
        assertEquals(2, summary.activeDays)
        assertEquals(50, summary.scoredRatePercent)
        assertEquals("2026-12-05", summary.latestDate)
    }

    @Test
    fun limitsWindowAndHandlesEmptyData() {
        val reports = (1..9).map { day ->
            DailyReport("2026-12-" + day.toString().padStart(2, '0'), 1, 10, 5, 0, 1, emptyList(), day.toLong())
        }
        val summary = DailyReportInsights.summarize(reports, 7)
        assertEquals(7, summary.totalScans)
        assertEquals(7, summary.totalAlerts)
        assertEquals(50, summary.scoredRatePercent)
        assertEquals(0, DailyReportInsights.summarize(emptyList()).totalScans)
    }
}
