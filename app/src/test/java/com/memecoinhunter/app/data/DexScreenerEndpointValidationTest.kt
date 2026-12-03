package com.memecoinhunter.app.data

import org.junit.Assert.assertTrue
import org.junit.Test

class DexScreenerEndpointValidationTest {

    @Test
    fun acceptsTrustedDexScreenerHttpsEndpoint() {
        validateDexScreenerEndpoint(
            "https://api.dexscreener.com/token-profiles/latest/v1"
        )
    }

    @Test
    fun rejectsPlainHttp() {
        assertRejected("http://api.dexscreener.com/data")
    }

    @Test
    fun rejectsUntrustedHostAndSuffixLookalike() {
        assertRejected("https://api.dexscreener.com.attacker.example/data")
        assertRejected("https://attacker.example/data")
    }

    @Test
    fun rejectsUserInfoEvenWhenHostLooksTrusted() {
        assertRejected("https://user@api.dexscreener.com/data")
    }

    @Test
    fun rejectsNonStandardPort() {
        assertRejected("https://api.dexscreener.com:444/data")
    }

    @Test
    fun rejectsUrlFragment() {
        assertRejected("https://api.dexscreener.com/data#redirect")
    }

    private fun assertRejected(endpoint: String) {
        try {
            validateDexScreenerEndpoint(endpoint)
            throw AssertionError("Untrusted endpoint must be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.isNotBlank())
        }
    }
}
