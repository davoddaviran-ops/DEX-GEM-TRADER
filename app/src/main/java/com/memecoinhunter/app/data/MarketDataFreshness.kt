package com.memecoinhunter.app.data

enum class MarketFreshness(val label: String) {
    UNKNOWN("نامشخص"),
    CLOCK_SKEW("اختلاف ساعت دستگاه"),
    FRESH("تازه"),
    AGING("در حال کهنه‌شدن"),
    STALE("قدیمی")
}

/** A conservative age label for the last successful market fetch. */
object MarketDataFreshness {
    const val FRESH_FOR_MS = 90_000L
    const val STALE_AFTER_MS = 5 * 60_000L

    fun classify(
        lastSuccessAtMillis: Long,
        nowMillis: Long,
        freshForMillis: Long = FRESH_FOR_MS,
        staleAfterMillis: Long = STALE_AFTER_MS
    ): MarketFreshness {
        if (lastSuccessAtMillis <= 0L || nowMillis < 0L ||
            freshForMillis < 0L || staleAfterMillis < freshForMillis
        ) return MarketFreshness.UNKNOWN
        if (lastSuccessAtMillis > nowMillis) return MarketFreshness.CLOCK_SKEW
        val age = nowMillis - lastSuccessAtMillis
        return when {
            age <= freshForMillis -> MarketFreshness.FRESH
            age <= staleAfterMillis -> MarketFreshness.AGING
            else -> MarketFreshness.STALE
        }
    }
}
