package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateTierClassifierTest {

    @Test
    fun highScoreAndCompleteDataAreReviewOnly() {
        assertEquals(
            CandidateTier.REVIEW,
            CandidateTierClassifier.classify(82, 100)
        )
    }

    @Test
    fun mediumScoreIsCaution() {
        assertEquals(
            CandidateTier.CAUTION,
            CandidateTierClassifier.classify(58, 80)
        )
    }

    @Test
    fun lowScoreIsHighRisk() {
        assertEquals(
            CandidateTier.HIGH_RISK,
            CandidateTierClassifier.classify(30, 100)
        )
    }

    @Test
    fun missingScoreIsHighRisk() {
        assertEquals(
            CandidateTier.HIGH_RISK,
            CandidateTierClassifier.classify(null, 100)
        )
    }

    @Test
    fun incompleteSecurityCheckCannotRemainTopTier() {
        val assessment = TokenSecurityAssessment(
            tokenAddress = "token",
            mintable = false,
            freezable = false,
            closable = false,
            nonTransferable = false,
            metadataMutable = null,
            defaultAccountState = "1",
            balanceMutable = false,
            defaultAccountStateUpgradable = null,
            transferFeePresent = null,
            transferFeeUpgradable = null,
            transferHookPresent = null,
            transferHookUpgradable = null,
            holderCount = 100L,
            topHolderPercent = 5.0,
            topTenHolderPercent = null,
            trustedToken = null,
            status = "NOT VERIFIED — BLOCK BUY",
            reasons = emptyList()
        )

        assertEquals(
            CandidateTier.CAUTION,
            CandidateTierClassifier.classify(90, 100, assessment)
        )
    }

    @Test
    fun highHolderConcentrationOverridesMarketScore() {
        val assessment = TokenSecurityAssessment(
            tokenAddress = "token",
            mintable = false,
            freezable = false,
            closable = false,
            nonTransferable = false,
            metadataMutable = null,
            defaultAccountState = "1",
            balanceMutable = false,
            defaultAccountStateUpgradable = null,
            transferFeePresent = null,
            transferFeeUpgradable = null,
            transferHookPresent = null,
            transferHookUpgradable = null,
            holderCount = 100L,
            topHolderPercent = 24.0,
            topTenHolderPercent = 40.0,
            trustedToken = null,
            status = "NOT VERIFIED — BLOCK BUY",
            reasons = emptyList()
        )

        assertEquals(
            CandidateTier.HIGH_RISK,
            CandidateTierClassifier.classify(95, 100, assessment)
        )
    }
}
