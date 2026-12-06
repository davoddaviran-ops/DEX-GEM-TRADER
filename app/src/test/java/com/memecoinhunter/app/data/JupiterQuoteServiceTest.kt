package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class JupiterQuoteServiceTest {
    private val inputMint = "So11111111111111111111111111111111111111112"
    private val outputMint = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    @Test
    fun parsesQuoteWithoutExecutableTransaction() {
        val body = """
            {
              "inputMint":"$inputMint",
              "outputMint":"$outputMint",
              "inAmount":"100000000",
              "outAmount":"11680143",
              "priceImpactPct":"0.0012",
              "feeBps":10,
              "feeMint":"$outputMint",
              "router":"metis",
              "routePlan":[
                {"swapInfo":{"label":"Raydium"}},
                {"swapInfo":{"label":"Orca"}}
              ],
              "transaction":null
            }
        """.trimIndent()

        val quote = parseJupiterQuote(inputMint, outputMint, "100000000", body)

        assertEquals("11680143", quote.outputAmount)
        assertTrue(quote.priceImpactPercent?.compareTo(BigDecimal("0.12")) == 0)
        assertEquals(10, quote.feeBps)
        assertEquals(listOf("Raydium", "Orca"), quote.routeLabels)
        assertEquals("metis", quote.router)
    }

    @Test
    fun rejectsExecutableTransactionInQuoteResponse() {
        val body = """
            {"inputMint":"$inputMint","outputMint":"$outputMint","inAmount":"100000000","outAmount":"1","transaction":"base64-tx"}
        """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) {
            parseJupiterQuote(inputMint, outputMint, "100000000", body)
        }
    }

    @Test
    fun rejectsMismatchedInputAmount() {
        val body = """{"inputMint":"$inputMint","outputMint":"$outputMint","inAmount":"999","outAmount":"100"}"""

        assertThrows(IllegalArgumentException::class.java) {
            parseJupiterQuote(inputMint, outputMint, "100000000", body)
        }
    }

    @Test
    fun permitsMissingOptionalFeeAndRouteFields() {
        val body = """{"inputMint":"$inputMint","outputMint":"$outputMint","inAmount":"100000000","outAmount":"1000"}"""

        val quote = parseJupiterQuote(inputMint, outputMint, "100000000", body)

        assertNull(quote.feeBps)
        assertNull(quote.feeMint)
        assertEquals(emptyList<String>(), quote.routeLabels)
    }
}
