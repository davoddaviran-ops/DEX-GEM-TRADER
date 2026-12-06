package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigDecimal

class JupiterSwapServiceTest {
    private val inputMint = "So11111111111111111111111111111111111111112"
    private val outputMint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"
    private val taker = "11111111111111111111111111111111"
    private val transaction = "A".repeat(88)

    @Test
    fun parsesExecutableOrderAndRiskFields() {
        val body = """
            {
              "requestId":"req-123",
              "inputMint":"$inputMint",
              "outputMint":"$outputMint",
              "inAmount":"100000000",
              "outAmount":"11680143",
              "priceImpact":0.12,
              "feeBps":10,
              "feeMint":"$outputMint",
              "router":"metis",
              "transaction":"$transaction",
              "lastValidBlockHeight":123456,
              "expireAt":"2026-12-06T14:00:00Z",
              "transactionVersion":"0",
              "routePlan":[{"swapInfo":{"label":"Raydium"}}]
            }
        """.trimIndent()

        val order = parseJupiterSwapOrder(inputMint, outputMint, "100000000", body)

        assertEquals("req-123", order.requestId)
        assertEquals("11680143", order.outputAmount)
        assertTrue(order.priceImpactPercent?.compareTo(BigDecimal("0.12")) == 0)
        assertEquals(10, order.feeBps)
        assertEquals(listOf("Raydium"), order.routeLabels)
        assertEquals(123456L, order.lastValidBlockHeight)
        assertEquals("2026-12-06T14:00:00Z", order.expireAt)
    }

    @Test
    fun parsesDeprecatedPriceImpactPctAsFallback() {
        val body = """{"requestId":"r","inputMint":"$inputMint","outputMint":"$outputMint","inAmount":"100000000","outAmount":"1000","priceImpactPct":"0.0012","transaction":"$transaction"}"""
        val order = parseJupiterSwapOrder(inputMint, outputMint, "100000000", body)
        assertTrue(order.priceImpactPercent?.compareTo(BigDecimal("0.12")) == 0)
    }

    @Test
    fun rejectsMissingTransactionAndRequestId() {
        val body = """{"inputMint":"$inputMint","outputMint":"$outputMint","inAmount":"100000000","outAmount":"1000"}"""
        assertThrows(IllegalArgumentException::class.java) {
            parseJupiterSwapOrder(inputMint, outputMint, "100000000", body)
        }
    }

    @Test
    fun rejectsMismatchedInputAndMalformedTransaction() {
        val body = """{"requestId":"r","inputMint":"$inputMint","outputMint":"$outputMint","inAmount":"999","outAmount":"1000","transaction":"bad"}"""
        assertThrows(IllegalArgumentException::class.java) {
            parseJupiterSwapOrder(inputMint, outputMint, "100000000", body)
        }
    }

    @Test
    fun parsesOnlyExplicitSuccessfulExecution() {
        val success = parseJupiterSwapExecution(
            """{"status":"Success","signature":"sig123","inputAmountResult":"100","outputAmountResult":"200","totalInputAmount":"101","totalOutputAmount":"199"}"""
        )
        assertTrue(success.successful)
        assertEquals("sig123", success.signature)
        assertEquals("199", success.outputAmount)

        val failed = parseJupiterSwapExecution("""{"status":"Failed","error":"slippage"}""")
        assertFalse(failed.successful)
        assertNull(failed.signature)
        assertEquals("slippage", failed.error)
    }
}
