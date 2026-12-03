package com.memecoinhunter.app.data

import org.junit.Assert.assertTrue
import org.junit.Test

class DexMarketEndpointValidationTest {

    @Test
    fun acceptsGeckoTerminalHttpsEndpoint() {
        validateDexMarketEndpoint(
            "https://api.geckoterminal.com/api/v2/networks/solana/new_pools"
        )
    }

    @Test
    fun rejectsPlainHttp() {
        assertRejected("http://api.geckoterminal.com/api/v2/networks/solana/new_pools")
    }

    @Test
    fun rejectsUntrustedHost() {
        assertRejected("https://api.geckoterminal.com.attacker.example/data")
    }

    @Test
    fun rejectsUserInfoEvenWhenHostLooksTrusted() {
        assertRejected("https://user@api.geckoterminal.com/data")
    }

    @Test
    fun rejectsNonStandardPort() {
        assertRejected("https://api.geckoterminal.com:444/data")
    }

    @Test
    fun rejectsUrlFragment() {
        assertRejected("https://api.geckoterminal.com/data#redirect")
    }

    private fun assertRejected(endpoint: String) {
        try {
            validateDexMarketEndpoint(endpoint)
            throw AssertionError("Untrusted endpoint must be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }
}
