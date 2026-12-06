package com.memecoinhunter.app.data

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Jupiter Swap API v2 live-order client.
 *
 * It can prepare an unsigned mainnet order and submit a wallet-signed order.
 * It never has access to a wallet key and never signs transactions.
 */
data class JupiterSwapOrder(
    val requestId: String,
    val inputMint: String,
    val outputMint: String,
    val inputAmount: String,
    val outputAmount: String,
    val transactionBase64: String,
    val priceImpactPercent: BigDecimal?,
    val feeBps: Int?,
    val feeMint: String?,
    val minimumOutputAmount: String?,
    val slippageBps: Int?,
    val signatureFeeLamports: Long?,
    val signatureFeePayer: String?,
    val prioritizationFeeLamports: Long?,
    val prioritizationFeePayer: String?,
    val rentFeeLamports: Long?,
    val rentFeePayer: String?,
    val gasless: Boolean?,
    val routeLabels: List<String>,
    val router: String?,
    val lastValidBlockHeight: Long?,
    val expireAt: String?,
    val transactionVersion: String?
)

data class JupiterSwapExecution(
    val successful: Boolean,
    val signature: String?,
    val inputAmount: String?,
    val outputAmount: String?,
    val error: String?
)

internal fun parseJupiterSwapOrder(
    inputMint: String,
    outputMint: String,
    amount: String,
    body: String
): JupiterSwapOrder {
    val root = JSONObject(body)
    require(root.optString("inputMint") == inputMint) { "Jupiter order input mint mismatch." }
    require(root.optString("outputMint") == outputMint) { "Jupiter order output mint mismatch." }
    val inAmount = root.optString("inAmount")
    val outAmount = root.optString("outAmount")
    require(inAmount.matches(Regex("[0-9]+")) && inAmount == amount) {
        "Jupiter order input amount mismatch."
    }
    require(outAmount.matches(Regex("[1-9][0-9]*"))) {
        "Jupiter order output amount is missing or invalid."
    }
    val requestId = root.optString("requestId")
    require(requestId.isNotBlank() && requestId != "null") { "Jupiter requestId is missing." }
    val transaction = root.optString("transaction")
    require(transaction.isNotBlank() && transaction != "null") {
        "Jupiter did not return an executable unsigned transaction."
    }
    require(transaction.matches(Regex("^[A-Za-z0-9+/]+={0,2}$")) &&
        transaction.length in 87..1644 && transaction.length % 4 != 1
    ) { "Jupiter transaction is not valid base64." }
    val estimatedTransactionBytes = transaction.length * 3 / 4 -
        transaction.takeLastWhile { it == '=' }.length
    require(estimatedTransactionBytes in 65..1232) { "Jupiter transaction size is invalid." }

    // Current Swap API v2 reports percentage points in priceImpact.
    // Fall back to deprecated priceImpactPct, which is a decimal ratio.
    val currentImpact = when (val value = root.opt("priceImpact")) {
        is Number -> value.toString().toBigDecimalOrNull()
        is String -> value.toBigDecimalOrNull()
        else -> null
    }
    val legacyImpact = root.optString("priceImpactPct").toBigDecimalOrNull()
        ?.multiply(BigDecimal("100"))
    val impact = (currentImpact ?: legacyImpact)
        ?.abs()
        ?.takeIf { it <= BigDecimal("100") }
    val feeBps = if (root.has("feeBps") && !root.isNull("feeBps")) {
        root.optInt("feeBps", -1).takeIf { it >= 0 }
    } else null
    val feeMint = root.optString("feeMint").takeIf { it.isNotBlank() && it != "null" }
    val minimumOutput = root.optString("otherAmountThreshold")
        .takeIf { it.matches(Regex("[1-9][0-9]*")) }
        ?.takeIf { runCatching { java.math.BigInteger(it) <= java.math.BigInteger(outAmount) }.getOrDefault(false) }
    val slippageBps = root.opt("slippageBps").let { value ->
        when (value) {
            is Number -> runCatching { BigDecimal(value.toString()).intValueExact() }.getOrNull()
            is String -> value.toIntOrNull()
            else -> null
        }
    }?.takeIf { it in 0..10_000 }
    fun nonNegativeLamports(key: String): Long? = when (val value = root.opt(key)) {
        is Number -> runCatching { BigDecimal(value.toString()).longValueExact() }.getOrNull()
        is String -> value.toLongOrNull()
        else -> null
    }?.takeIf { it >= 0L }
    fun optionalAddress(key: String): String? =
        root.optString(key).takeIf { it.isNotBlank() && it != "null" }
    val gasless = root.opt("gasless") as? Boolean
    val routeLabels = root.optJSONArray("routePlan")?.let { routes ->
        (0 until routes.length()).mapNotNull { index ->
            routes.optJSONObject(index)?.optJSONObject("swapInfo")?.optString("label")
                ?.takeIf { it.isNotBlank() && it != "null" }
        }.distinct()
    } ?: emptyList()

    return JupiterSwapOrder(
        requestId = requestId,
        inputMint = inputMint,
        outputMint = outputMint,
        inputAmount = inAmount,
        outputAmount = outAmount,
        transactionBase64 = transaction,
        priceImpactPercent = impact,
        feeBps = feeBps,
        feeMint = feeMint,
        minimumOutputAmount = minimumOutput,
        slippageBps = slippageBps,
        signatureFeeLamports = nonNegativeLamports("signatureFeeLamports"),
        signatureFeePayer = optionalAddress("signatureFeePayer"),
        prioritizationFeeLamports = nonNegativeLamports("prioritizationFeeLamports"),
        prioritizationFeePayer = optionalAddress("prioritizationFeePayer"),
        rentFeeLamports = nonNegativeLamports("rentFeeLamports"),
        rentFeePayer = optionalAddress("rentFeePayer"),
        gasless = gasless,
        routeLabels = routeLabels,
        router = root.optString("router").takeIf { it.isNotBlank() && it != "null" },
        lastValidBlockHeight = root.optLong("lastValidBlockHeight", -1L).takeIf { it > 0L },
        expireAt = root.optString("expireAt").takeIf { it.isNotBlank() && it != "null" },
        transactionVersion = root.optString("transactionVersion").takeIf { it.isNotBlank() && it != "null" }
    )
}

internal fun parseJupiterSwapExecution(body: String): JupiterSwapExecution {
    val root = JSONObject(body)
    val status = root.optString("status")
    val signature = root.optString("signature").takeIf { it.isNotBlank() && it != "null" }
    val success = status.equals("Success", ignoreCase = true) && signature != null
    val error = root.optString("error").takeIf { it.isNotBlank() && it != "null" }
        ?: root.optString("code").takeIf { !success && it.isNotBlank() && it != "null" }
    return JupiterSwapExecution(
        successful = success,
        signature = signature,
        inputAmount = root.optString("totalInputAmount")
            .takeIf { it.isNotBlank() && it != "null" },
        outputAmount = root.optString("totalOutputAmount")
            .takeIf { it.isNotBlank() && it != "null" },
        error = error ?: if (success) null else "Jupiter did not confirm a successful execution."
    )
}

class JupiterSwapService(
    private val connectionProvider: ((URL) -> HttpURLConnection)? = null,
    private val apiKey: String? = null
) {
    fun createOrder(
        inputMint: String,
        outputMint: String,
        amount: String,
        takerAddress: String
    ): JupiterSwapOrder {
        require(isSolanaAddress(inputMint) && isSolanaAddress(outputMint)) {
            "Invalid Solana mint address."
        }
        require(inputMint != outputMint) { "Input and output tokens must be different." }
        require(isSolanaAddress(takerAddress)) { "Invalid Solana wallet address." }
        require(amount.matches(Regex("[1-9][0-9]{0,19}"))) {
            "Amount must be a positive integer in token base units."
        }
        enforceOrderRateLimit()
        val query = listOf(
            "inputMint" to inputMint,
            "outputMint" to outputMint,
            "amount" to amount,
            "taker" to takerAddress
        ).joinToString("&") { (key, value) ->
            "$key=${URLEncoder.encode(value, "UTF-8")}"
        }
        val body = request("GET", "$BASE_URL/order?$query", null)
        return parseJupiterSwapOrder(inputMint, outputMint, amount, body)
    }

    /**
     * Execute exactly once. Call only after explicit user approval and wallet signing.
     * Automatic retries are intentionally forbidden to avoid ambiguous duplicate submissions.
     */
    fun executeSignedOrder(
        signedTransactionBase64: String,
        requestId: String,
        lastValidBlockHeight: Long? = null
    ): JupiterSwapExecution {
        require(requestId.isNotBlank() && requestId.length <= 256) { "Invalid Jupiter requestId." }
        require(signedTransactionBase64.matches(Regex("^[A-Za-z0-9+/]+={0,2}$")) &&
            signedTransactionBase64.length in 87..1644 && signedTransactionBase64.length % 4 != 1
        ) { "Signed transaction is not valid base64." }
        val estimatedBytes = signedTransactionBase64.length * 3 / 4 -
            signedTransactionBase64.takeLastWhile { it == '=' }.length
        require(estimatedBytes in 65..1232) { "Signed transaction size is invalid." }
        val payloadJson = JSONObject()
            .put("signedTransaction", signedTransactionBase64)
            .put("requestId", requestId)
        lastValidBlockHeight?.let { payloadJson.put("lastValidBlockHeight", it) }
        val payload = payloadJson.toString()
        val body = request("POST", "$BASE_URL/execute", payload)
        return parseJupiterSwapExecution(body)
    }

    private fun request(method: String, endpoint: String, payload: String?): String {
        val url = URL(endpoint)
        val connection = connectionProvider?.invoke(url) ?: (url.openConnection() as HttpURLConnection)
        connection.instanceFollowRedirects = false
        try {
            connection.requestMethod = method
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "DEX-GEM-TRADER/2.49")
            apiKey?.takeIf { it.isNotBlank() }?.let { connection.setRequestProperty("x-api-key", it) }
            if (payload != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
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
                throw IllegalStateException("Jupiter request failed (HTTP $status).")
            }
            return body
        } finally {
            connection.disconnect()
        }
    }

    private fun enforceOrderRateLimit() {
        synchronized(rateLock) {
            val now = System.currentTimeMillis()
            val waitMs = MIN_ORDER_INTERVAL_MS - (now - lastOrderAt)
            if (lastOrderAt > 0L && waitMs > 0L) {
                try {
                    Thread.sleep(waitMs)
                } catch (interrupted: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IllegalStateException("Jupiter order request interrupted.", interrupted)
                }
            }
            lastOrderAt = System.currentTimeMillis()
        }
    }

    private fun isSolanaAddress(value: String): Boolean = isValidSolanaAddress(value)

    companion object {
        private const val BASE_URL = "https://api.jup.ag/swap/v2"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
        private const val MAX_RESPONSE_BYTES = 512 * 1024
        private const val MIN_ORDER_INTERVAL_MS = 2_000L
        private val rateLock = Any()
        private var lastOrderAt = 0L
    }
}
