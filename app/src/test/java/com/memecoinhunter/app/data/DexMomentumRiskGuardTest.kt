package com.memecoinhunter.app.data

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class DexMomentumRiskGuardTest {

    private fun pool(change: Double?) = DexPool(
        address = "pool",
        tokenAddress = "token",
        name = "Test",
        symbol = "TEST",
        network = "solana",
        dex = "test",
        priceUsd = 1.0,
        liquidityUsd = 100_000.0,
        volume1hUsd = 100_000.0,
        buyers1h = 100,
        sellers1h = 0,
        uniqueTraders1h = 100,
        priceChange1h = change,
        createdAt = Instant.now().minusSeconds(600).toString()
    )

    @Test
    fun moderateNegativeMomentumReducesTheScore() {
        val flat = DexMomentumScorer().scoreAll(listOf(pool(0.0))).single()
        val declining = DexMomentumScorer().scoreAll(listOf(pool(-10.0))).single()

        assertEquals(85, flat.score)
        assertEquals(55, declining.score)
        assertTrue(declining.score!! < flat.score!!)
    }

    @Test
    fun severeOneHourDrawdownIsNotRanked() {
        val result = DexMomentumScorer().scoreAll(listOf(pool(-15.0))).single()

        assertNull(result.score)
        assertEquals(100, result.completeness)
    }

    @Test
    fun drawdownJustAboveVetoThresholdReceivesPenalty() {
        val result = DexMomentumScorer().scoreAll(listOf(pool(-14.9))).single()

        assertNotNull(result.score)
        assertTrue(result.score!! < 50)
    }

    @Test
    fun missingPriceChangeDoesNotInventMomentum() {
        val result = DexMomentumScorer().scoreAll(listOf(pool(null))).single()

        assertNotNull(result.score)
        assertNull(result.componentScores["price_momentum"])
        assertEquals(80, result.completeness)
    }

    @Test
    fun buyRemainsBlockedForEveryMarketScoreOutcome() {
        val results = DexMomentumScorer().scoreAll(
            listOf(pool(5.0), pool(-10.0), pool(-20.0))
        )
        assertTrue(results.all { it.securityStatus == "NOT VERIFIED — BLOCK BUY" })
    }
}
