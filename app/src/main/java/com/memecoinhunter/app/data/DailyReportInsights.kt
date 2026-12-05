package com.memecoinhunter.app.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

data class DailyReportDay(
    val date: String,
    val scans: Int,
    val alerts: Int
)

data class DailyReportSummary(
    val totalScans: Int,
    val totalAlerts: Int,
    val activeDays: Int,
    val scoredRatePercent: Int,
    val latestDate: String?,
    val startDate: String?,
    val endDate: String?,
    val dailyBreakdown: List<DailyReportDay>
)

object DailyReportInsights {
    private fun formatter() = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
        isLenient = false
    }

    fun summarize(
        reports: List<DailyReport>,
        days: Int = 7,
        today: String = formatter().format(Date())
    ): DailyReportSummary {
        val count = days.coerceAtLeast(0)
        val end = runCatching { formatter().parse(today) }.getOrNull()
            ?: return emptySummary()
        if (count == 0) return emptySummary()

        val calendar = Calendar.getInstance().apply { time = end }
        calendar.add(Calendar.DAY_OF_YEAR, -(count - 1))
        val startDate = formatter().format(calendar.time)
        val endDate = formatter().format(end)
        val inWindow = reports.filter { report ->
            runCatching { formatter().parse(report.date) }.isSuccess &&
                report.date in startDate..endDate
        }
        val byDate = inWindow.groupBy { it.date }
        val breakdown = (0 until count).map { offset ->
            val dayCalendar = Calendar.getInstance().apply {
                time = calendar.time
                add(Calendar.DAY_OF_YEAR, offset)
            }
            val key = formatter().format(dayCalendar.time)
            val dayReports = byDate[key].orEmpty()
            DailyReportDay(
                date = key,
                scans = dayReports.sumOf { it.scans.coerceAtLeast(0) },
                alerts = dayReports.sumOf { it.alertCount.coerceAtLeast(0) }
            )
        }
        val totalPools = inWindow.sumOf { it.poolCount.coerceAtLeast(0) }
        val totalScored = inWindow.sumOf {
            it.scoredCount.coerceIn(0, it.poolCount.coerceAtLeast(0))
        }
        val rate = if (totalPools == 0) 0 else
            ((totalScored.toDouble() / totalPools.toDouble()) * 100.0)
                .toInt().coerceIn(0, 100)

        return DailyReportSummary(
            totalScans = breakdown.sumOf { it.scans },
            totalAlerts = breakdown.sumOf { it.alerts },
            activeDays = breakdown.count { it.scans > 0 },
            scoredRatePercent = rate,
            latestDate = inWindow.maxOfOrNull { it.date },
            startDate = startDate,
            endDate = endDate,
            dailyBreakdown = breakdown
        )
    }

    private fun emptySummary() = DailyReportSummary(
        totalScans = 0,
        totalAlerts = 0,
        activeDays = 0,
        scoredRatePercent = 0,
        latestDate = null,
        startDate = null,
        endDate = null,
        dailyBreakdown = emptyList()
    )
}
