package com.memecoinhunter.app.data

import org.junit.Assert.assertTrue
import org.junit.Test

class MarketEndpointValidationTest {
    @Test
    fun acceptsOnlyCanonicalHttpsProviderHosts() {
        validateDexMarketEndpoint("https://api.geckoterminal.com/api/v2/networks/solana/new_pools")
        validateDexScreenerEndpoint("https://api.dexscreener.com/token-profiles/latest/v1")
    }

    @Test
    fun acceptsExplicitStandardHttpsPort() {
        validateDexMarketEndpoint("https://api.geckoterminal.com:443/api/v2/networks/solana/new_pools")
        validateDexScreenerEndpoint("https://api.dexscreener.com:443/token-profiles/latest/v1")
    }

    @Test
    fun rejectsUntrustedEndpointVariants() {
        val invalidDex = listOf(
            "http://api.dexscreener.com/token-profiles/latest/v1",
            "https://api.dexscreener.com.evil.example/token-profiles/latest/v1",
            "https://evil.api.dexscreener.com/token-profiles/latest/v1",
            "https://api.dexscreener.com@evil.example/token-profiles/latest/v1",
            "https://api.dexscreener.com:8443/token-profiles/latest/v1",
            "https://api.dexscreener.com/token-profiles/latest/v1#fragment"
        )
        val invalidGecko = listOf(
            "http://api.geckoterminal.com/api/v2/networks/solana/new_pools",
            "https://api.geckoterminal.com.evil.example/api/v2/networks/solana/new_pools",
            "https://evil.api.geckoterminal.com/api/v2/networks/solana/new_pools",
            "https://api.geckoterminal.com@evil.example/api/v2/networks/solana/new_pools",
            "https://api.geckoterminal.com:8443/api/v2/networks/solana/new_pools",
            "https://api.geckoterminal.com/api/v2/networks/solana/new_pools#fragment"
        )

        for (endpoint in invalidDex) {
            assertRejected { validateDexScreenerEndpoint(endpoint) }
        }
        for (endpoint in invalidGecko) {
            assertRejected { validateDexMarketEndpoint(endpoint) }
        }
    }

    private fun assertRejected(block: () -> Unit) {
        try {
            block()
            throw AssertionError("Untrusted endpoint was accepted")
        } catch (_: IllegalArgumentException) {
            // Expected: endpoint validation fails closed.
        }
    }
}
