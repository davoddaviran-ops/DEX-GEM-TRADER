package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class CandidateTierClassifierTest {

    @Test
    fun highScoreAndCompleteDataAreReviewOnly() {
        assertEquals(CandidateTier.REVIEW, CandidateTierClassifier.classify(82, 100))
    }

    @Test
    fun mediumScoreIsCaution() {
        assertEquals(CandidateTier.CAUTION, CandidateTierClassifier.classify(58, 80))
    }

    @Test
    fun lowScoreIsHighRisk() {
        assertEquals(CandidateTier.HIGH_RISK, CandidateTierClassifier.classify(30, 100))
    }

    @Test
    fun missingScoreIsHighRisk() {
        assertEquals(CandidateTier.HIGH_RISK, CandidateTierClassifier.classify(null, 100))
    }

    private fun assessment(
        status: String = "PARTIAL CHECK ONLY — BUY BLOCKED",
        mintable: Boolean? = false,
        freezable: Boolean? = false,
        closable: Boolean? = false,
        nonTransferable: Boolean? = false,
        defaultAccountState: String? = "1",
        balanceMutable: Boolean? = false,
        topHolderPercent: Double? = 5.0,
        topTenHolderPercent: Double? = 35.0,
        transferFeePresent: Boolean? = false,
        transferHookPresent: Boolean? = false
    ) = TokenSecurityAssessment(
        tokenAddress = "TestSolanaTokenAddress",
        mintable = mintable,
        freezable = freezable,
        closable = closable,
        nonTransferable = nonTransferable,
        metadataMutable = null,
        defaultAccountState = defaultAccountState,
        balanceMutable = balanceMutable,
        defaultAccountStateUpgradable = null,
        transferFeePresent = transferFeePresent,
        transferFeeUpgradable = null,
        transferHookPresent = transferHookPresent,
        transferHookUpgradable = null,
        holderCount = 100L,
        topHolderPercent = topHolderPercent,
        topTenHolderPercent = topTenHolderPercent,
        trustedToken = null,
        status = status,
        reasons = emptyList()
    )

    @Test
    fun incompleteSecurityCheckIsCaution() {
        assertEquals(
            CandidateTier.CAUTION,
            CandidateTierClassifier.classify(
                90, 100, assessment(status = "NOT VERIFIED — BLOCK BUY")
            )
        )
    }

    @Test
    fun highTopHolderConcentrationOverridesMarketScore() {
        assertEquals(
            CandidateTier.HIGH_RISK,
            CandidateTierClassifier.classify(
                95, 100, assessment(topHolderPercent = 20.0)
            )
        )
    }

    @Test
    fun highTopTenConcentrationOverridesMarketScore() {
        assertEquals(
            CandidateTier.HIGH_RISK,
            CandidateTierClassifier.classify(
                95, 100, assessment(topTenHolderPercent = 50.0)
            )
        )
    }

    @Test
    fun activeMintAuthorityOverridesMarketScore() {
        assertEquals(
            CandidateTier.HIGH_RISK,
            CandidateTierClassifier.classify(
                95, 100, assessment(mintable = true)
            )
        )
    }

    @Test
    fun frozenDefaultAccountStateOverridesMarketScore() {
        assertEquals(
            CandidateTier.HIGH_RISK,
            CandidateTierClassifier.classify(
                95, 100, assessment(defaultAccountState = "2")
            )
        )
    }

    @Test
    fun transferFeePresenceRequiresManualCautionEvenWithHighScore() {
        assertEquals(
            CandidateTier.CAUTION,
            CandidateTierClassifier.classify(
                95, 100, assessment(transferFeePresent = true)
            )
        )
    }

    @Test
    fun transferHookPresenceRequiresManualCautionEvenWithHighScore() {
        assertEquals(
            CandidateTier.CAUTION,
            CandidateTierClassifier.classify(
                95, 100, assessment(transferHookPresent = true)
            )
        )
    }

    @Test
    fun partialSecurityCheckDoesNotUnlockBuying() {
        val result = assessment()
        assertEquals("PARTIAL CHECK ONLY — BUY BLOCKED", result.status)
        assertEquals(true, result.buyBlocked)
        assertEquals(
            CandidateTier.REVIEW,
            CandidateTierClassifier.classify(82, 100, result)
        )
    }

    @Test
    fun incompleteMarketDataIsHighRiskEvenWithStrongScore() {
        assertEquals(
            CandidateTier.HIGH_RISK,
            CandidateTierClassifier.classify(95, 59)
        )
    }
}
