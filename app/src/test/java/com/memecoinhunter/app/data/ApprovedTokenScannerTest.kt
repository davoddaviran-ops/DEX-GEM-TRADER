package com.memecoinhunter.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ApprovedTokenScannerTest {
    private fun order(
        priceImpact: BigDecimal? = BigDecimal("0.5"),
        feeBps: Int? = 40,
        slippageBps: Int? = 100,
        minimumOutput: String? = "900",
        signatureFee: Long? = 5000,
        priorityFee: Long? = 7000,
        rentFee: Long? = 0
    ) = JupiterSwapOrder(
        requestId = "request-1",
        inputMint = ApprovedTokenScanner.SOL_MINT,
        outputMint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v",
        inputAmount = ApprovedTokenScanner.SCREENING_AMOUNT_LAMPORTS,
        outputAmount = "1000",
        transactionBase64 = "A".repeat(88),
        priceImpactPercent = priceImpact,
        feeBps = feeBps,
        feeMint = null,
        minimumOutputAmount = minimumOutput,
        slippageBps = slippageBps,
        signatureFeeLamports = signatureFee,
        signatureFeePayer = null,
        prioritizationFeeLamports = priorityFee,
        prioritizationFeePayer = null,
        rentFeeLamports = rentFee,
        rentFeePayer = null,
        gasless = false,
        routeLabels = emptyList(),
        router = "test",
        lastValidBlockHeight = 123456L,
        expireAt = null,
        transactionVersion = "0"
    )

    @Test
    fun acceptsOrderOnlyWhenEveryConservativeLimitIsPresentAndWithinBounds() {
        assertTrue(passesConservativeSwapOrder(order()))
    }

    @Test
    fun rejectsHighPriceImpactFeeAndSlippage() {
        assertFalse(passesConservativeSwapOrder(order(priceImpact = BigDecimal("5.01"))))
        assertFalse(passesConservativeSwapOrder(order(feeBps = 101)))
        assertFalse(passesConservativeSwapOrder(order(slippageBps = 501)))
    }

    @Test
    fun rejectsMissingMinimumOutputOrAnyFeeComponent() {
        assertFalse(passesConservativeSwapOrder(order(minimumOutput = null)))
        assertFalse(passesConservativeSwapOrder(order(signatureFee = null)))
        assertFalse(passesConservativeSwapOrder(order(priorityFee = null)))
        assertFalse(passesConservativeSwapOrder(order(rentFee = null)))
    }

    @Test
    fun rejectsQuoteForDifferentAmountOrInputMint() {
        val differentAmount = order().copy(inputAmount = "1000000")
        val differentMint = order().copy(inputMint = "11111111111111111111111111111111")
        assertFalse(passesConservativeSwapOrder(differentAmount))
        assertFalse(passesConservativeSwapOrder(differentMint))
    }

    @Test
    fun parsesIsoAndNumericExpiryTimes() {
        assertTrue(parseOrderExpiryMillis("2026-12-06T14:00:00Z") != null)
        assertTrue(parseOrderExpiryMillis("1796565600") != null)
        assertTrue(parseOrderExpiryMillis("not-an-expiry") == null)
    }
}
