package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SolanaBlockHeightServiceTest {
    @Test
    fun parsesConfirmedBlockHeight() {
        assertEquals(321_456_789L, parseSolanaBlockHeight("""{"jsonrpc":"2.0","result":321456789,"id":1}"""))
    }

    @Test
    fun rejectsMissingOrFailedBlockHeight() {
        assertThrows(IllegalArgumentException::class.java) {
            parseSolanaBlockHeight("""{"jsonrpc":"2.0","result":null,"id":1}""")
        }
        assertThrows(IllegalArgumentException::class.java) {
            parseSolanaBlockHeight("""{"error":{"code":-32005,"message":"node is behind"}}""")
        }
    }
}
