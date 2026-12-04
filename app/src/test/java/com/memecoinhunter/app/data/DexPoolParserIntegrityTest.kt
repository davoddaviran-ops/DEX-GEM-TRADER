package com.memecoinhunter.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class DexPoolParserIntegrityTest {

    private val poolAddress = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"
    private val tokenAddress = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    private fun response(includedId: String, includedAddress: String): JSONObject {
        return JSONObject(
            """
            {
              "data": [{
                "id": "solana_$poolAddress",
                "type": "pool",
                "attributes": {
                  "address": "$poolAddress",
                  "pool_created_at": "2026-12-04T00:00:00Z",
                  "base_token_price_usd": "1.0",
                  "reserve_in_usd": "25000",
                  "volume_usd": {"h1": "5000"},
                  "transactions": {"h1": {"buyers": 10, "sellers": 5, "unique_traders": 15}},
                  "price_change_percentage": {"h1": "2.5"}
                },
                "relationships": {
                  "network": {"data": {"id": "solana", "type": "network"}},
                  "base_token": {"data": {"id": "solana_$includedId", "type": "token"}},
                  "dex": {"data": {"id": "raydium", "type": "dex"}}
                }
              }],
              "included": [{
                "id": "solana_$includedId",
                "type": "token",
                "attributes": {
                  "address": "$includedAddress",
                  "name": "Test Token",
                  "symbol": "TEST"
                }
              }]
            }
            """.trimIndent()
        )
    }

    @Test
    fun acceptsConsistentSolanaTokenRelationship() {
        val parsed = DexPoolParser().parse(response(tokenAddress, tokenAddress))
        assertEquals(1, parsed.size)
        assertEquals(tokenAddress, parsed.single().tokenAddress)
    }

    @Test
    fun rejectsRelationshipIdThatDoesNotMatchIncludedTokenAddress() {
        val parsed = DexPoolParser().parse(response(tokenAddress, poolAddress))
        assertEquals(0, parsed.size)
    }

    @Test
    fun rejectsBase58StringWithWrongDecodedPublicKeyLength() {
        val parsed = DexPoolParser().parse(response("11111111111111111111111111111111", "11111111111111111111111111111111"))
        assertEquals(0, parsed.size)
    }
}
