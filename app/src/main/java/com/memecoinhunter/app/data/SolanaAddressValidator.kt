package com.memecoinhunter.app.data

import java.math.BigInteger

/**
 * Validates Base58 syntax and the decoded 32-byte Solana public-key length.
 * This does not prove that an address is a program-derived address, on-curve,
 * trusted, or associated with a legitimate token.
 */
internal fun isValidSolanaAddress(value: String): Boolean {
    if (value.length !in 32..44) return false

    val alphabet = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz"
    var decoded = BigInteger.ZERO
    for (character in value) {
        val digit = alphabet.indexOf(character)
        if (digit < 0) return false
        decoded = decoded.multiply(BigInteger.valueOf(58L))
            .add(BigInteger.valueOf(digit.toLong()))
    }

    val leadingZeroBytes = value.takeWhile { it == '1' }.length
    val significantBytes = if (decoded == BigInteger.ZERO) {
        0
    } else {
        decoded.toByteArray().let { bytes ->
            if (bytes.size > 1 && bytes[0] == 0.toByte()) bytes.size - 1
            else bytes.size
        }
    }
    return leadingZeroBytes + significantBytes == 32
}
