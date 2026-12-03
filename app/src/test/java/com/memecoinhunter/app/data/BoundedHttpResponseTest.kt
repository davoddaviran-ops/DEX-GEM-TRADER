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
}
