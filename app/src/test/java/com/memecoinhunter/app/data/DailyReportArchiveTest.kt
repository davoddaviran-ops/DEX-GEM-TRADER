package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DailyReportArchiveTest {
    @Test
    fun aggregatesScansAndAlertsWithinSameDay() {
        val first = DailyReportArchive.recordScan(
            emptyList(), "2026-12-05", 100L, 20, 8, 3, 2, listOf("ALPHA", "BETA")
        )
        val second = DailyReportArchive.recordScan(
            first, "2026-12-05", 200L, 25, 10, 4, 1, listOf("GAMMA", "ALPHA")
        )
        assertEquals(1, second.size)
        assertEquals(2, second.single().scans)
        assertEquals(3, second.single().alertCount)
        assertEquals(25, second.single().poolCount)
        assertEquals(10, second.single().scoredCount)
        assertEquals(listOf("GAMMA", "ALPHA"), second.single().topCandidates)
    }

    @Test
    fun keepsNewestThirtyDaysAndOnlyThreeUniqueCandidates() {
        var reports = emptyList<DailyReport>()
        for (day in 1..35) {
            val date = "2026-12-" + day.toString().padStart(2, '0')
            reports = DailyReportArchive.recordScan(
                reports, date, day.toLong(), 10, 5, 2, 0,
                listOf("A", "A", "B", "C", "D")
            )
        }
        assertEquals(30, reports.size)
        assertEquals("2026-12-35", reports.first().date)
        assertEquals(listOf("A", "B", "C"), reports.first().topCandidates)
        assertTrue(reports.none { it.date == "2026-12-01" })
    }

    @Test
    fun clampsInvalidCountsAndIgnoresBlankCandidateNames() {
        val reports = DailyReportArchive.recordScan(
            emptyList(), "2026-12-05", 1L, -2, 50, -1, -3,
            listOf("", "  ", "TOKEN")
        )
        val report = reports.single()
        assertEquals(0, report.poolCount)
        assertEquals(0, report.scoredCount)
        assertEquals(0, report.watchlistCount)
        assertEquals(0, report.alertCount)
        assertEquals(listOf("TOKEN"), report.topCandidates)
    }
}
