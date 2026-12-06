package com.memecoinhunter.app.data

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

internal fun parseSolanaBlockHeight(body: String): Long {
    val root = JSONObject(body)
    require(root.optJSONObject("error") == null) {
        "Solana RPC could not read current block height."
    }
    val result = root.opt("result")
    val height = when (result) {
        is Number -> result.toLong()
        is String -> result.toLongOrNull()
        else -> null
    } ?: throw IllegalArgumentException("Solana RPC block height is missing.")
    require(height > 0L) { "Solana RPC block height is invalid." }
    return height
}

class SolanaBlockHeightService(
    private val connectionProvider: ((URL) -> HttpURLConnection)? = null
) {
    fun fetchCurrentBlockHeight(): Long {
        val url = URL(RPC_URL)
        val connection = connectionProvider?.invoke(url) ?: (url.openConnection() as HttpURLConnection)
        connection.instanceFollowRedirects = false
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.doOutput = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("User-Agent", "DEX-GEM-TRADER/2.49")
            val payload = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 1)
                .put("method", "getBlockHeight")
                .put("params", org.json.JSONArray().put(JSONObject().put("commitment", "confirmed")))
                .toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_RESPONSE_BYTES) { "Solana RPC response is too large." }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            } ?: throw IllegalStateException("Solana RPC returned an empty response.")
            if (status !in 200..299) {
                throw IllegalStateException("Solana RPC request failed (HTTP $status).")
            }
            return parseSolanaBlockHeight(body)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val RPC_URL = "https://api.mainnet-beta.solana.com"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_RESPONSE_BYTES = 64 * 1024
    }
}
