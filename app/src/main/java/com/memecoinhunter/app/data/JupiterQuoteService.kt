package com.memecoinhunter.app.data

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Read-only Jupiter Swap API v2 quote client.
 *
 * This client deliberately omits the taker parameter, so Jupiter returns a quote
 * without assembling an executable transaction. It cannot sign, submit, or trade.
 */
data class JupiterQuote(
    val inputMint: String,
    val outputMint: String,
    val inputAmount: String,
    val outputAmount: String,
    val priceImpactPercent: BigDecimal?,
    val feeBps: Int?,
    val feeMint: String?,
    val routeLabels: List<String>,
    val router: String?
)

internal fun parseJupiterQuote(
    inputMint: String,
    outputMint: String,
    amount: String,
    body: String
): JupiterQuote {
    val root = JSONObject(body)
    require(root.optString("inputMint") == inputMint) {
        "Jupiter quote input mint did not match the request."
    }
    require(root.optString("outputMint") == outputMint) {
        "Jupiter quote output mint did not match the request."
    }
    val inAmount = root.optString("inAmount")
    val outAmount = root.optString("outAmount")
    require(inAmount.matches(Regex("[0-9]+")) && inAmount == amount) {
        "Jupiter quote input amount did not match the request."
    }
    require(outAmount.matches(Regex("[0-9]+")) && outAmount.toBigDecimal() > BigDecimal.ZERO) {
        "Jupiter quote output amount is missing or invalid."
    }
    // A read-only quote must never accidentally accept a ready-to-sign transaction.
    require(!root.has("transaction") || root.isNull("transaction")) {
        "Unexpected executable transaction in read-only quote response."
    }

    val impact = when {
        root.isNull("priceImpactPct") || !root.has("priceImpactPct") -> null
        else -> root.optString("priceImpactPct").toBigDecimalOrNull()?.multiply(BigDecimal("100"))
            ?.takeIf { it >= BigDecimal.ZERO && it <= BigDecimal("100") }
    }
    val feeBps = if (root.has("feeBps") && !root.isNull("feeBps")) {
        root.optInt("feeBps", -1).takeIf { it >= 0 }
    } else null
    val feeMint = root.optString("feeMint").takeIf { it.isNotBlank() && it != "null" }
    val routeLabels = root.optJSONArray("routePlan")?.let { routes ->
        (0 until routes.length()).mapNotNull { index ->
            routes.optJSONObject(index)
                ?.optJSONObject("swapInfo")
                ?.optString("label")
                ?.takeIf { it.isNotBlank() && it != "null" }
        }.distinct()
    } ?: emptyList()

    return JupiterQuote(
        inputMint = inputMint,
        outputMint = outputMint,
        inputAmount = inAmount,
        outputAmount = outAmount,
        priceImpactPercent = impact,
        feeBps = feeBps,
        feeMint = feeMint,
        routeLabels = routeLabels,
        router = root.optString("router").takeIf { it.isNotBlank() && it != "null" }
    )
}

class JupiterQuoteService(
    private val connectionProvider: ((URL) -> HttpURLConnection)? = null
) {
    fun fetchQuote(inputMint: String, outputMint: String, amount: String): JupiterQuote {
        require(isSolanaAddress(inputMint) && isSolanaAddress(outputMint)) {
            "Invalid Solana mint address."
        }
        require(inputMint != outputMint) { "Input and output tokens must be different." }
        require(amount.matches(Regex("[1-9][0-9]{0,19}"))) {
            "Amount must be a positive integer in token base units."
        }

        enforceRateLimit()
        val query = listOf(
            "inputMint" to inputMint,
            "outputMint" to outputMint,
            "amount" to amount
        ).joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, "UTF-8")}"
        }
        val url = URL("$BASE_URL/order?$query")
        val connection = connectionProvider?.invoke(url)
            ?: (url.openConnection() as HttpURLConnection)
        connection.instanceFollowRedirects = false
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "DEX-GEM-TRADER/2.48")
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
                    require(total <= MAX_RESPONSE_BYTES) { "Jupiter response is too large." }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            } ?: throw IllegalStateException("Jupiter returned an empty response.")
            if (status !in 200..299) {
                throw IllegalStateException("Jupiter quote request failed (HTTP $status).")
            }
            return parseJupiterQuote(inputMint, outputMint, amount, body)
        } finally {
            connection.disconnect()
        }
    }

    private fun isSolanaAddress(value: String): Boolean =
        value.length in 32..44 &&
            value.all { it in "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz" }

    private fun enforceRateLimit() {
        synchronized(rateLock) {
            val now = System.currentTimeMillis()
            val waitMs = MIN_REQUEST_INTERVAL_MS - (now - lastRequestAt)
            if (lastRequestAt > 0L && waitMs > 0L) {
                try {
                    Thread.sleep(waitMs)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IllegalStateException("Jupiter quote request interrupted.", interrupted)
                }
            }
            lastRequestAt = System.currentTimeMillis()
        }
    }

    companion object {
        private const val BASE_URL = "https://api.jup.ag/swap/v2"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_RESPONSE_BYTES = 256 * 1024
        private const val MIN_REQUEST_INTERVAL_MS = 2_000L
        private val rateLock = Any()
        private var lastRequestAt = 0L
    }
}
