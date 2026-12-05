package com.memecoinhunter.app.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DexPoolParserIntegrityTest {

    private val poolAddress = "Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB"
    private val tokenAddress = "EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"

    private fun response(
        includedId: String,
        includedAddress: String,
        poolId: String? = null
    ): JSONObject {
        return JSONObject(
            """
            {
              "data": [{
                "id": "${poolId ?: "solana_$poolAddress"}",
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
    fun rejectsNegativeAndMalformedMarketMetrics() {
        val json = response(tokenAddress, tokenAddress)
        val attributes = json.getJSONArray("data")
            .getJSONObject(0)
            .getJSONObject("attributes")
        attributes.put("reserve_in_usd", "-25")
        attributes.getJSONObject("volume_usd").put("h1", "NaN")
        attributes.getJSONObject("transactions").getJSONObject("h1")
            .put("buyers", 1.5)
            .put("sellers", -2)
            .put("unique_traders", "not-a-number")
        attributes.getJSONObject("price_change_percentage").put("h1", "Infinity")

        val parsed = DexPoolParser().parse(json)
        assertEquals(1, parsed.size)
        val pool = parsed.single()
        assertNull(pool.liquidityUsd)
        assertNull(pool.volume1hUsd)
        assertNull(pool.buyers1h)
        assertNull(pool.sellers1h)
        assertNull(pool.uniqueTraders1h)
        assertNull(pool.priceChange1h)
    }

    @Test
    fun acceptsConsistentSolanaTokenAndPoolIdentity() {
        val parsed = DexPoolParser().parse(response(tokenAddress, tokenAddress))
        assertEquals(1, parsed.size)
        assertEquals(poolAddress, parsed.single().address)
        assertEquals(tokenAddress, parsed.single().tokenAddress)
    }

    @Test
    fun rejectsPoolResourceIdThatDoesNotMatchPoolAddress() {
        val parsed = DexPoolParser().parse(
            response(tokenAddress, tokenAddress, poolId = "solana_$tokenAddress")
        )
        assertEquals(0, parsed.size)
    }

    @Test
    fun rejectsRelationshipIdThatDoesNotMatchIncludedTokenAddress() {
        val parsed = DexPoolParser().parse(response(tokenAddress, poolAddress))
        assertEquals(0, parsed.size)
    }

    @Test
    fun rejectsBase58StringWithWrongDecodedPublicKeyLength() {
        val parsed = DexPoolParser().parse(
            response(
                "1111111111111111111111111111111",
                "1111111111111111111111111111111"
            )
        )
        assertEquals(0, parsed.size)
    }
}
