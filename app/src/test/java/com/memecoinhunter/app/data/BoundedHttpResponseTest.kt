package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class BoundedHttpResponseTest {

    @Test
    fun acceptsBodyAtConfiguredLimit() {
        val body = "a".repeat(32)
        val actual = ByteArrayInputStream(body.toByteArray()).readUtf8Limited(32)
        assertEquals(body, actual)
    }

    @Test
    fun rejectsBodyOneByteOverConfiguredLimit() {
        val body = "a".repeat(33)
        try {
            ByteArrayInputStream(body.toByteArray()).readUtf8Limited(32)
            throw AssertionError("Oversized response must be rejected")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("exceeds size limit"))
        }
    }

    @Test
    fun acceptsEmptyResponse() {
        assertEquals("", ByteArrayInputStream(byteArrayOf()).readUtf8Limited(32))
    }

    @Test
    fun rejectsInvalidLimit() {
        try {
            ByteArrayInputStream(byteArrayOf()).readUtf8Limited(0)
            throw AssertionError("Zero response limit must be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("Invalid"))
        }
    }

    @Test
    fun rejectsMalformedUtf8Bytes() {
        val malformed = byteArrayOf(0xC3.toByte(), 0x28)
        try {
            ByteArrayInputStream(malformed).readUtf8Limited(32)
            throw AssertionError("Malformed UTF-8 must be rejected")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("valid UTF-8"))
        }
    }

    @Test
    fun rejectsTruncatedUtf8Sequence() {
        val truncated = byteArrayOf(0xE2.toByte(), 0x82.toByte())
        try {
            ByteArrayInputStream(truncated).readUtf8Limited(32)
            throw AssertionError("Truncated UTF-8 must be rejected")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("valid UTF-8"))
        }
    }
}
