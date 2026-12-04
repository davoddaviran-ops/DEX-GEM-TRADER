package com.memecoinhunter.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SolanaAddressValidatorTest {

    @Test
    fun acceptsKnown32ByteSolanaAddresses() {
        assertTrue(isValidSolanaAddress("So1111111111111111111111111111111111111112"))
        assertTrue(isValidSolanaAddress("EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"))
    }

    @Test
    fun rejectsInvalidAlphabetAndWrongDecodedLength() {
        assertFalse(isValidSolanaAddress("0EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v"))
        assertFalse(isValidSolanaAddress("1111111111111111111111111111111"))
        assertFalse(isValidSolanaAddress(""))
    }
}
