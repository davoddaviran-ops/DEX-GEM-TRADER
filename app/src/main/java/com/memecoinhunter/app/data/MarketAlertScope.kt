package com.memecoinhunter.app.data

/**
 * Applies the user's alert scope without changing the underlying market analysis.
 * Watchlist-only mode is a display/notification preference, not a token safety verdict.
 */
object MarketAlertScopeFilter {
    fun filter(
        alerts: List<MarketAlert>,
        watchedTokenAddresses: Set<String>,
        watchlistOnly: Boolean
    ): List<MarketAlert> {
        if (!watchlistOnly) return alerts
        return alerts.filter { it.tokenAddress in watchedTokenAddresses }
    }
}
