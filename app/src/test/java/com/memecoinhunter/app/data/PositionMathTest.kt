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
    fun rejectsArithmeticOverflowAndKeepsLargePartialCloseFinite() {
        assertNull(PositionMath.calculatePnl(0.01, Double.MAX_VALUE, Double.MAX_VALUE))
        assertNull(PositionMath.calculatePnlPercent(Double.MIN_VALUE, Double.MAX_VALUE))
        assertNull(PositionMath.buildTakeProfitLadder(Double.MAX_VALUE, Double.MIN_VALUE))
        assertNull(PositionMath.riskRewardRatio(1.0, 0.9999999999999999, Double.MAX_VALUE))
        val close = PositionMath.partialCloseQuantity(Double.MAX_VALUE, Double.MAX_VALUE, 25)
        assertTrue(close != null && close.isFinite() && close > 0.0)
    }

    @Test
    fun buildsFourEqualPartialTakeProfitTargetsFromInitialRisk() {
        val ladder = PositionMath.buildTakeProfitLadder(10.0, 9.0)!!
        assertEquals(4, ladder.size)
        assertEquals(11.0, ladder[0].price, 0.0000001)
        assertEquals(12.0, ladder[1].price, 0.0000001)
        assertEquals(13.0, ladder[2].price, 0.0000001)
        assertEquals(14.0, ladder[3].price, 0.0000001)
        assertTrue(ladder.all { it.closePercent == 25 })
        assertEquals(100, ladder.sumOf { it.closePercent })
    }

    @Test
    fun rejectsInvalidTakeProfitLadderInputs() {
        assertNull(PositionMath.buildTakeProfitLadder(10.0, 10.0))
        assertNull(PositionMath.buildTakeProfitLadder(10.0, 11.0))
        assertNull(PositionMath.buildTakeProfitLadder(Double.NaN, 9.0))
    }

    @Test
    fun calculatesPartialCloseQuantityFromOriginalSizeAndCapsAtRemaining() {
        assertEquals(25.0, PositionMath.partialCloseQuantity(100.0, 100.0, 25)!!, 0.0000001)
        assertEquals(25.0, PositionMath.partialCloseQuantity(100.0, 50.0, 25)!!, 0.0000001)
        assertEquals(10.0, PositionMath.partialCloseQuantity(100.0, 10.0, 25)!!, 0.0000001)
        assertNull(PositionMath.partialCloseQuantity(0.0, 10.0, 25))
        assertNull(PositionMath.partialCloseQuantity(100.0, 0.0, 25))
        assertNull(PositionMath.partialCloseQuantity(100.0, 10.0, 0))
    }

    @Test
    fun fourPartialClosesNeverExceedOriginalPosition() {
        val original = 3.75
        var remaining = original
        var totalClosed = 0.0

        repeat(4) {
            val close = PositionMath.partialCloseQuantity(original, remaining, 25)
            assertTrue(close != null && close.isFinite() && close > 0.0)
            remaining -= close!!
            totalClosed += close
        }

        assertEquals(original, totalClosed, 0.0000001)
        assertEquals(0.0, remaining, 0.0000001)
        assertNull(PositionMath.partialCloseQuantity(original, remaining, 25))
    }

    @Test
    fun calculatesRiskRewardRatio() {
        assertEquals(2.0, PositionMath.riskRewardRatio(10.0, 9.0, 12.0)!!, 0.0000001)
        assertNull(PositionMath.riskRewardRatio(10.0, 10.0, 12.0))
    }
}
