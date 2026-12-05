package com.memecoinhunter.app.data

data class DailyReport(
    val date: String,
    val scans: Int,
    val poolCount: Int,
    val scoredCount: Int,
    val watchlistCount: Int,
    val alertCount: Int,
    val topCandidates: List<String>,
    val updatedAt: Long
)

object DailyReportArchive {
    fun recordScan(
        existing: List<DailyReport>,
        date: String,
        timestamp: Long,
        poolCount: Int,
        scoredCount: Int,
        watchlistCount: Int,
        alertCount: Int,
        topCandidates: List<String>
    ): List<DailyReport> {
        if (date.isBlank() || timestamp <= 0L) return existing.take(30)
        val safePools = poolCount.coerceAtLeast(0)
        val safeScored = scoredCount.coerceIn(0, safePools)
        val safeWatchlist = watchlistCount.coerceAtLeast(0)
        val safeAlerts = alertCount.coerceAtLeast(0)
        val safeTop = topCandidates.asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .take(3)
            .toList()
        val previous = existing.firstOrNull { it.date == date }
        val updated = DailyReport(
            date = date,
            scans = (previous?.scans ?: 0) + 1,
            poolCount = safePools,
            scoredCount = safeScored,
            watchlistCount = safeWatchlist,
            alertCount = (previous?.alertCount ?: 0) + safeAlerts,
            topCandidates = safeTop,
            updatedAt = timestamp
        )
        return (existing.filterNot { it.date == date } + updated)
            .sortedByDescending { it.date }
            .take(30)
    }
}
