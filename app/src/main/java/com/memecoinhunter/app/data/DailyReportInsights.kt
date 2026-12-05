package com.memecoinhunter.app.data

data class DailyReportSummary(
    val totalScans: Int,
    val totalAlerts: Int,
    val activeDays: Int,
    val scoredRatePercent: Int,
    val latestDate: String?
)

object DailyReportInsights {
    fun summarize(reports: List<DailyReport>, days: Int = 7): DailyReportSummary {
        val window = reports
            .sortedByDescending { it.date }
            .take(days.coerceAtLeast(0))
        val totalPools = window.sumOf { it.poolCount.coerceAtLeast(0) }
        val totalScored = window.sumOf { it.scoredCount.coerceIn(0, it.poolCount.coerceAtLeast(0)) }
        val rate = if (totalPools == 0) 0 else
            ((totalScored.toDouble() / totalPools.toDouble()) * 100.0).toInt().coerceIn(0, 100)
        return DailyReportSummary(
            totalScans = window.sumOf { it.scans.coerceAtLeast(0) },
            totalAlerts = window.sumOf { it.alertCount.coerceAtLeast(0) },
            activeDays = window.count { it.scans > 0 },
            scoredRatePercent = rate,
            latestDate = window.firstOrNull()?.date
        )
    }
}
