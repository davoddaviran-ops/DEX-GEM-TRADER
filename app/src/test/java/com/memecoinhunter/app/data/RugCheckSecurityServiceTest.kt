package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class RugCheckSecurityServiceTest {
    private val mint = "So11111111111111111111111111111111111111112"

    @Test
    fun acceptsOnlyCompleteLowRiskReportWithLockedLiquidity() {
        val result = parseRugCheckAssessment(
            mint,
            """{"mint":"$mint","score_normalised":18,"lpLockedPct":100,"risks":[]}"""
        )
        assertTrue(result.passesConservativeGate)
        assertEquals(0, result.riskCount)
        assertEquals(100.0, result.lpLockedPercent, 0.001)
    }

    @Test
    fun blocksRiskFlagsEvenWhenScoreIsLow() {
        val result = parseRugCheckAssessment(
            mint,
            """{"mint":"$mint","score_normalised":10,"lpLockedPct":100,"risks":[{"name":"Mutable metadata","level":"warn"}]}"""
        )
        assertFalse(result.passesConservativeGate)
        assertEquals(listOf("Mutable metadata"), result.riskNames)
    }

    @Test
    fun blocksWeakLpLockAndHighScore() {
        val result = parseRugCheckAssessment(
            mint,
            """{"mint":"$mint","score_normalised":40,"lpLockedPct":50,"risks":[]}"""
        )
        assertFalse(result.passesConservativeGate)
    }

    @Test
    fun rejectsMissingCriticalFieldsAndMintMismatch() {
        assertThrows(IllegalArgumentException::class.java) {
            parseRugCheckAssessment(mint, """{"score_normalised":10,"risks":[]}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseRugCheckAssessment(mint, """{"mint":"11111111111111111111111111111111","score_normalised":10,"lpLockedPct":100,"risks":[]}""")
        }
    }

    @Test
    fun combinedGateRequiresClearGoPlusAndRugCheck() {
        val clearGoPlus = TokenSecurityAssessment(
            tokenAddress = mint,
            mintable = false,
            freezable = false,
            closable = false,
            nonTransferable = false,
            metadataMutable = false,
            defaultAccountState = "1",
            balanceMutable = false,
            defaultAccountStateUpgradable = false,
            transferFeePresent = false,
            transferFeeUpgradable = false,
            transferHookPresent = false,
            transferHookUpgradable = false,
            holderCount = 1000,
            topHolderPercent = 1.0,
            topTenHolderPercent = 10.0,
            trustedToken = 1,
            status = "PARTIAL CHECK ONLY — BUY BLOCKED",
            reasons = emptyList()
        )
        val rugCheck = parseRugCheckAssessment(
            mint,
            """{"mint":"$mint","score_normalised":18,"lpLockedPct":100,"risks":[]}"""
        )
        val approved = evaluateTradeSecurity(clearGoPlus, rugCheck)
        assertTrue(approved.verified)
        assertEquals("VERIFIED — MANUAL APPROVAL REQUIRED", approved.status)

        val unknownGoPlus = clearGoPlus.copy(status = "NOT VERIFIED — BLOCK BUY")
        assertFalse(evaluateTradeSecurity(unknownGoPlus, rugCheck).verified)
    }
}
