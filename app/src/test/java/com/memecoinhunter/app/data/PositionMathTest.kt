package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionMathTest {
    @Test
    fun acceptsOnlyValidLongRiskPlan() {
        assertTrue(PositionMath.isValidLongPlan(100.0, 0.01, 0.009, 0.012))
        assertFalse(PositionMath.isValidLongPlan(0.0, 0.01, 0.009, 0.012))
        assertFalse(PositionMath.isValidLongPlan(100.0, 0.01, 0.01, 0.012))
        assertFalse(PositionMath.isValidLongPlan(100.0, 0.01, 0.009, 0.01))
    }

    @Test
    fun calculatesUnrealizedProfitAndLoss() {
        assertEquals(2.0, PositionMath.calculatePnl(0.01, 0.012, 1000.0)!!, 0.0000001)
        assertEquals(-2.0, PositionMath.calculatePnl(0.01, 0.008, 1000.0)!!, 0.0000001)
        assertEquals(20.0, PositionMath.calculatePnlPercent(0.01, 0.012)!!, 0.0000001)
    }

    @Test
    fun rejectsInvalidMarketValues() {
        assertNull(PositionMath.calculatePnl(0.0, 0.01, 10.0))
        assertNull(PositionMath.calculatePnl(0.01, Double.NaN, 10.0))
        assertNull(PositionMath.calculatePnlPercent(0.01, 0.0))
    }

    @Test
    fun calculatesRiskRewardRatio() {
        assertEquals(2.0, PositionMath.riskRewardRatio(10.0, 9.0, 12.0)!!, 0.0000001)
        assertNull(PositionMath.riskRewardRatio(10.0, 10.0, 12.0))
    }
}
