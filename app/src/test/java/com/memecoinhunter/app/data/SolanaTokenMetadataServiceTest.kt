package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SolanaTokenMetadataServiceTest {
    private val mint = "So11111111111111111111111111111111111111112"

    @Test
    fun parsesDecimalsAndSupplyFromMainnetRpc() {
        val result = parseSolanaTokenMetadata(
            mint,
            """{"jsonrpc":"2.0","result":{"context":{"slot":123},"value":{"amount":"1000000000","decimals":9,"uiAmount":1.0,"uiAmountString":"1"}}}"""
        )
        assertEquals(9, result.decimals)
        assertEquals("1000000000", result.rawSupply)
        assertEquals(mint, result.mint)
    }

    @Test
    fun rejectsMissingDecimalsOrRpcErrors() {
        assertThrows(IllegalArgumentException::class.java) {
            parseSolanaTokenMetadata(mint, """{"result":{"value":{"amount":"1000"}}}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseSolanaTokenMetadata(mint, """{"error":{"code":-32602,"message":"invalid param"}}""")
        }
    }
}
