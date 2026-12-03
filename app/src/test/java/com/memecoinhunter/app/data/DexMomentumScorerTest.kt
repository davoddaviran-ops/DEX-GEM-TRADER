package com.memecoinhunter.app.data

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class DexMomentumScorerTest {

    private fun pool(
        address: String,
        volume: Double? = 10_000.0,
        traders: Int? = 20,
        liquidity: Double? = 20_000.0,
        change: Double? = 5.0,
        buyers: Int? = 20,
        sellers: Int? = 10,
        createdAt: String = Instant.now().minusSeconds(3600).toString()
    ) = DexPool(
        address = address,
        tokenAddress = "token_$address",
        name = address,
        symbol = address,
        network = "solana",
        dex = "test",
        priceUsd = null,
        liquidityUsd = liquidity,
        volume1hUsd = volume,
        buyers1h = buyers,
        sellers1h = sellers,
        uniqueTraders1h = traders,
        priceChange1h = change,
        createdAt = createdAt
    )

    @Test
    fun higherVolumeRanksAboveLowerVolume() {
        val low = pool("LOW", volume = 2_000.0)
        val high = pool("HIGH", volume = 20_000.0)

        val result = DexMomentumScorer().scoreAll(listOf(low, high))

        assertEquals("HIGH", result.first().pool.symbol)
        assertTrue(result.first().score!! > result.last().score!!)
    }

    @Test
    fun missingMetricsDoNotCreateScore() {
        val result = DexMomentumScorer().scoreAll(
            listOf(pool("EMPTY", volume = null, traders = null,
                liquidity = null, change = null, buyers = null, sellers = null))
        )

        assertNull(result.first().score)
        assertEquals(0, result.first().completeness)
    }

    @Test
    fun twoMissingMetricsCannotReceiveScore() {
        val result = DexMomentumScorer().scoreAll(
            listOf(pool("PARTIAL", change = null, buyers = null, sellers = null))
        )

        assertNull(result.first().score)
        assertEquals(60, result.first().completeness)
    }

    @Test
    fun oneMissingMetricCanReceiveScoreWithReducedCompleteness() {
        val result = DexMomentumScorer().scoreAll(
            listOf(pool("MOSTLY_COMPLETE", change = null))
        )

        assertNotNull(result.first().score)
        assertEquals(80, result.first().completeness)
    }

    @Test
    fun lowLiquidityCannotReceiveScore() {
        val result = DexMomentumScorer().scoreAll(
            listOf(pool("LOW_LIQUIDITY", liquidity = 500.0))
        )

        assertNull(result.first().score)
    }

    @Test
    fun lowVolumeCannotReceiveScore() {
        val result = DexMomentumScorer().scoreAll(
            listOf(pool("LOW_VOLUME", volume = 100.0))
        )

        assertNull(result.first().score)
    }

    @Test
    fun negativeMomentumScoresBelowPositiveMomentum() {
        val negative = pool("NEGATIVE", change = -20.0)
        val positive = pool("POSITIVE", change = 10.0)

        val result = DexMomentumScorer().scoreAll(
            listOf(negative, positive)
        )

        val negativeScore = result.first { it.pool.symbol == "NEGATIVE" }
        val positiveScore = result.first { it.pool.symbol == "POSITIVE" }

        assertTrue(positiveScore.score!! > negativeScore.score!!)
    }

    @Test
    fun nonPositivePriceMomentumContributesZero() {
        val result = DexMomentumScorer().scoreAll(
            listOf(
                pool("BEARISH", change = -10.0),
                pool("FLAT", change = 0.0)
            )
        )

        assertEquals(0, result.first { it.pool.symbol == "BEARISH" }
            .componentScores["price_momentum"])
        assertEquals(0, result.first { it.pool.symbol == "FLAT" }
            .componentScores["price_momentum"])
    }

    @Test
    fun securityRemainsBlocked() {
        val result = DexMomentumScorer().scoreAll(
            listOf(pool("ACTIVE"))
        )

        assertEquals(
            "NOT VERIFIED — BLOCK BUY",
            result.first().securityStatus
        )
    }

    @Test
    fun largeBuyerAndSellerCountsDoNotOverflow() {
        val result = DexMomentumScorer().scoreAll(
            listOf(
                pool(
                    "LARGE",
                    buyers = Int.MAX_VALUE,
                    sellers = Int.MAX_VALUE
                )
            )
        )

        assertEquals(
            50,
            result.first().componentScores["buy_pressure"]
        )
    }

    @Test
    fun poolsOlderThanSevenDaysCannotReceiveScore() {
        val oldPool = pool(
            "OLD",
            createdAt = Instant.now().minusSeconds(8 * 24 * 60 * 60L).toString()
        )

        val result = DexMomentumScorer().scoreAll(listOf(oldPool))

        assertNull(result.first().score)
    }

    @Test
    fun futureDatedPoolBeyondAllowedSkewCannotReceiveScore() {
        val futurePool = pool(
            "FUTURE",
            createdAt = Instant.now().plusSeconds(10 * 60L).toString()
        )

        val result = DexMomentumScorer().scoreAll(listOf(futurePool))

        assertNull(result.first().score)
    }

    @Test
    fun malformedCalendarTimestampCannotReceiveScore() {
        val malformed = pool(
            "BAD_DATE",
            createdAt = "2026-99-99T99:99:99Z"
        )

        val result = DexMomentumScorer().scoreAll(listOf(malformed))

        assertNull(result.first().score)
    }

    @Test
    fun nonFiniteLiquidityAndVolumeAreNotCountedAsValidMetrics() {
        val invalidMarketData = pool(
            "NON_FINITE",
            volume = Double.POSITIVE_INFINITY,
            liquidity = Double.NaN
        )

        val result = DexMomentumScorer().scoreAll(listOf(invalidMarketData))
        val scored = result.first()

        assertNull(scored.score)
        assertNull(scored.componentScores["volume_1h"])
        assertNull(scored.componentScores["liquidity"])
        assertEquals(60, scored.completeness)
    }

    @Test
    fun negativeUniqueTraderCountIsNotCountedAsValidMetric() {
        val invalidTraderCount = pool(
            "NEGATIVE_TRADERS",
            traders = -1
        )

        val result = DexMomentumScorer().scoreAll(listOf(invalidTraderCount))
        val scored = result.first()

        assertNotNull(scored.score)
        assertNull(scored.componentScores["unique_traders"])
        assertEquals(80, scored.completeness)
    }

    @Test
    fun zeroUniqueTraderCountIsNotCountedAsValidMetric() {
        val zeroTraderCount = pool(
            "ZERO_TRADERS",
            traders = 0
        )

        val result = DexMomentumScorer().scoreAll(listOf(zeroTraderCount))
        val scored = result.first()

        assertNotNull(scored.score)
        assertNull(scored.componentScores["unique_traders"])
        assertEquals(80, scored.completeness)
    }

    @Test
    fun missingPoolCreationTimeCannotReceiveScore() {
        val unknownAge = pool("UNKNOWN_AGE", createdAt = "")

        val result = DexMomentumScorer().scoreAll(listOf(unknownAge))

        assertNull(result.first().score)
    }

    @Test
    fun emptyPoolListReturnsEmptyResult() {
        assertTrue(DexMomentumScorer().scoreAll(emptyList()).isEmpty())
    }
}
