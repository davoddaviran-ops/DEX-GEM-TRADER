package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class DexScreenerTimestampTest {

    @Test
    fun convertsEpochMillisecondsToUtcIsoTimestamp() {
        val expected = "2026-12-03T00:00:00Z"
        val epochMillis = Instant.parse(expected).toEpochMilli()

        assertEquals(expected, normalizeDexScreenerCreatedAt(epochMillis))
    }

    @Test
    fun rejectsMissingOrNegativeEpochTimestamp() {
        assertEquals("", normalizeDexScreenerCreatedAt(0L))
        assertEquals("", normalizeDexScreenerCreatedAt(-1L))
    }

    @Test
    fun rejectsOutOfRangeEpochTimestamp() {
        assertEquals("", normalizeDexScreenerCreatedAt(Long.MAX_VALUE))
    }
}
