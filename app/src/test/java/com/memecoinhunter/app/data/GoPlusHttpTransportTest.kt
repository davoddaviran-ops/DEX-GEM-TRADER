package com.memecoinhunter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL

class GoPlusHttpTransportTest {

    private val address = "123456789ABCDEFGHJKLMNPQRSTUVWXYZ"

    @Test
    fun nonSuccessfulHttpStatusIsNotCachedAndConnectionIsClosed() {
        var requestCount = 0
        val connections = mutableListOf<FakeHttpURLConnection>()
        val service = GoPlusSecurityService(connectionProvider = { url ->
            requestCount++
            FakeHttpURLConnection(url, 200 + if (requestCount == 1) 303 else 0, validResponse())
                .also { connections.add(it) }
        })

        try {
            service.fetchAssessment(address)
            throw AssertionError("HTTP 503 must be rejected")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("HTTP 503"))
        }

        assertTrue(connections.first().disconnected)
        assertFalse(connections.first().instanceFollowRedirects)
        val recovered = service.fetchAssessment(address)

        assertEquals(2, requestCount)
        assertTrue(recovered.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", recovered.status)
        assertTrue(connections.last().disconnected)
    }

    @Test
    fun httpTimeoutIsNotCachedAndConnectionIsClosed() {
        var requestCount = 0
        val connections = mutableListOf<FakeHttpURLConnection>()
        val service = GoPlusSecurityService(connectionProvider = { url ->
            requestCount++
            FakeHttpURLConnection(
                url = url,
                status = 200,
                body = validResponse(),
                timeoutOnResponseCode = requestCount == 1
            ).also { connections.add(it) }
        })

        try {
            service.fetchAssessment(address)
            throw AssertionError("Socket timeout must be propagated")
        } catch (_: SocketTimeoutException) {
            // Expected: timeout must not be converted into a security assessment.
        }

        assertTrue(connections.first().disconnected)
        val recovered = service.fetchAssessment(address)

        assertEquals(2, requestCount)
        assertTrue(recovered.buyBlocked)
        assertEquals("NOT VERIFIED — BLOCK BUY", recovered.status)
        assertTrue(connections.last().disconnected)
    }

    private fun validResponse(): String {
        val holders = (1..10).joinToString(",") { """{"percent":"0.01"}""" }
        return """
            {
              "code":1,
              "result":{
                "$address":{
                  "mintable":{"status":"0"},
                  "freezable":{"status":"0"},
                  "closable":{"status":"0"},
                  "non_transferable":"0",
                  "default_account_state":"1",
                  "balance_mutable_authority":{"status":"0"},
                  "metadata_mutable":{"status":"0"},
                  "default_account_state_upgradable":{"status":"0"},
                  "transfer_fee":{},
                  "transfer_fee_upgradable":{"status":"0"},
                  "transfer_hook_upgradable":{"status":"0"},
                  "holder_count":"1000",
                  "holders":[$holders]
                }
              }
            }
        """.trimIndent()
    }

    private class FakeHttpURLConnection(
        url: URL,
        private val status: Int,
        private val body: String,
        private val timeoutOnResponseCode: Boolean = false
    ) : HttpURLConnection(url) {
        var disconnected = false
            private set

        override fun connect() = Unit

        override fun disconnect() {
            disconnected = true
        }

        override fun usingProxy(): Boolean = false

        override fun getResponseCode(): Int {
                if (timeoutOnResponseCode) throw SocketTimeoutException("simulated read timeout")
                return status
            }

        override fun getInputStream(): InputStream = ByteArrayInputStream(body.toByteArray(Charsets.UTF_8))
    }
}
