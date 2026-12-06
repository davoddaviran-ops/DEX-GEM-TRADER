package com.memecoinhunter.app.data

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class SolanaTokenMetadata(
    val mint: String,
    val decimals: Int,
    val rawSupply: String
)

internal fun parseSolanaTokenMetadata(mint: String, body: String): SolanaTokenMetadata {
    val root = JSONObject(body)
    val error = root.optJSONObject("error")
    require(error == null) {
        "Solana RPC rejected token metadata request: ${error?.optString("message") ?: "unknown error"}"
    }
    val value = root.optJSONObject("result")
        ?.optJSONObject("value")
        ?: throw IllegalArgumentException("Solana RPC token supply result is missing.")
    val decimals = value.optInt("decimals", -1)
    require(decimals in 0..18) { "Solana token decimals are missing or invalid." }
    val supply = value.optString("amount")
    require(supply.matches(Regex("[0-9]+"))) { "Solana token supply is missing or invalid." }
    return SolanaTokenMetadata(mint, decimals, supply)
}

class SolanaTokenMetadataService(
    private val connectionProvider: ((URL) -> HttpURLConnection)? = null
) {
    fun fetchTokenMetadata(mint: String): SolanaTokenMetadata {
        require(isValidSolanaAddress(mint)) { "Invalid Solana token mint." }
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
                .put("method", "getTokenSupply")
                .put("params", org.json.JSONArray().put(mint))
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
            return parseSolanaTokenMetadata(mint, body)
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
