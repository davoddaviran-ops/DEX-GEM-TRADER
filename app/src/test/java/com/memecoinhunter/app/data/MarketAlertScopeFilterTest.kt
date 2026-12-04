package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MarketAlertScopeFilterTest {
    private fun alert(token: String) = MarketAlert(
        tokenAddress = token,
        tokenName = token,
        type = MarketAlertType.VOLUME_SURGE,
        title = "Volume surge",
        detail = "Test alert"
    )

    @Test
    fun allTokenModeKeepsEveryAlert() {
        val alerts = listOf(alert("A"), alert("B"))
        assertEquals(alerts, MarketAlertScopeFilter.filter(alerts, setOf("A"), false))
    }

    @Test
    fun watchlistModeKeepsOnlyWatchedTokens() {
        val alerts = listOf(alert("A"), alert("B"), alert("C"))
        assertEquals(
            listOf(alert("A"), alert("C")),
            MarketAlertScopeFilter.filter(alerts, setOf("A", "C"), true)
        )
    }

    @Test
    fun emptyWatchlistProducesNoAlertsInWatchlistMode() {
        val alerts = listOf(alert("A"))
        assertEquals(emptyList<MarketAlert>(), MarketAlertScopeFilter.filter(alerts, emptySet(), true))
    }
}
