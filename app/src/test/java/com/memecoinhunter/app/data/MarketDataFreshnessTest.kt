package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class MarketDataFreshnessTest {
    @Test fun missingTimestampIsUnknown() {
        assertEquals(MarketFreshness.UNKNOWN, MarketDataFreshness.classify(0L, 100_000L))
    }

    @Test fun futureTimestampIsClockSkewNotFresh() {
        assertEquals(MarketFreshness.CLOCK_SKEW, MarketDataFreshness.classify(101L, 100L))
    }

    @Test fun freshBoundaryIsInclusive() {
        assertEquals(MarketFreshness.FRESH, MarketDataFreshness.classify(10_000L, 100_000L))
    }

    @Test fun agingBoundaryIsInclusive() {
        assertEquals(MarketFreshness.AGING, MarketDataFreshness.classify(100_000L - 90_001L, 100_000L))
    }

    @Test fun staleStartsAfterFiveMinutes() {
        assertEquals(MarketFreshness.STALE, MarketDataFreshness.classify(1L, 300_002L))
    }

    @Test fun invalidThresholdsFailClosedToUnknown() {
        assertEquals(MarketFreshness.UNKNOWN, MarketDataFreshness.classify(1L, 2L, 5L, 4L))
    }
}
