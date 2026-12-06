package com.memecoinhunter.app.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal fun normalizeDexScreenerCreatedAt(epochMillis: Long): String {
    // The scorer accepts four-digit ISO years only.
    if (epochMillis <= 0L || epochMillis > 253402300799999L) return ""
    val pattern = if (epochMillis % 1000L == 0L) {
        "yyyy-MM-dd'T'HH:mm:ss'Z'"
    } else {
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'"
    }
    return SimpleDateFormat(pattern, Locale.US).apply {
        isLenient = false
        timeZone = TimeZone.getTimeZone("UTC")
    }.format(Date(epochMillis))
}

data class DexScreenerCandidate(
    val tokenAddress: String,
    val source: String
)

internal fun validateDexScreenerEndpoint(endpoint: String) {
    val url = URL(endpoint)
    require(url.protocol.equals("https", ignoreCase = true)) {
        "Only HTTPS endpoints are allowed"
    }
    require(url.host.equals("api.dexscreener.com", ignoreCase = true)) {
        "Untrusted DEX Screener API host"
    }
    require(url.port == -1 || url.port == 443) {
        "Untrusted DEX Screener API port"
    }
    require(url.userInfo == null && url.ref == null) {
        "Invalid DEX Screener API URL authority or fragment"
    }
}

class DexScreenerService {

    private val baseUrl = "https://api.dexscreener.com"

    private fun validAddress(value: String): Boolean =
        isValidSolanaAddress(value)

    private fun getArray(endpoint: String): JSONArray {
        validateDexScreenerEndpoint(endpoint)

        for (attempt in 0..2) {
            val connection =
                URL(endpoint).openConnection() as HttpURLConnection

            connection.instanceFollowRedirects = false
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty(
                    "User-Agent",
                    "DEX-GEM-TRADER/1.0"
                )

                val code = connection.responseCode

                if (code == HttpURLConnection.HTTP_OK) {
                    val body = connection.inputStream
                        .use { it.readUtf8Limited() }

                    return JSONArray(body)
                }

                if ((code == 429 || code >= 500) && attempt < 2) {
                    val retryAfter =
                        connection.getHeaderField("Retry-After")
                            ?.toLongOrNull()

                    val waitSeconds =
                        retryAfter ?: (3L * (attempt + 1))

                    sleepBeforeRetry(
                        waitSeconds.coerceIn(2L, 15L) * 1000L
                    )
                    continue
                }

                throw IllegalStateException("DEX Screener HTTP $code")

            } finally {
                connection.disconnect()
            }
        }

        throw IllegalStateException("DEX Screener retries exhausted")
    }

    private fun getLatestCandidates(): List<DexScreenerCandidate> {
        val result = mutableListOf<DexScreenerCandidate>()

        val profiles = getArray(
            "$baseUrl/token-profiles/latest/v1"
        )

        for (i in 0 until profiles.length()) {
            val item = profiles.optJSONObject(i) ?: continue

            if (item.optString("chainId") != "solana") continue

            val address = item.optString("tokenAddress")

            if (validAddress(address)) {
                result.add(
                    DexScreenerCandidate(address, "PROFILE")
                )
            }
        }

        val boosts = getArray(
            "$baseUrl/token-boosts/latest/v1"
        )

        for (i in 0 until boosts.length()) {
            val item = boosts.optJSONObject(i) ?: continue

            if (item.optString("chainId") != "solana") continue

            val address = item.optString("tokenAddress")

            if (validAddress(address)) {
                result.add(
                    DexScreenerCandidate(address, "BOOST")
                )
            }
        }

        return result.distinctBy { it.tokenAddress }
    }

    private fun readNumber(
        obj: JSONObject,
        key: String,
        allowNegative: Boolean = false
    ): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null

        val value = obj.strictNumber(key) ?: return null
        if (!allowNegative && value < 0.0) return null
        return value
    }

    private fun readInteger(
        obj: JSONObject,
        key: String
    ): Int? {
        if (!obj.has(key) || obj.isNull(key)) return null

        return obj.strictNonNegativeInt(key)
    }

    fun fetchSolanaPools(
        maxTokens: Int = 30
    ): List<DexPool> {

        require(maxTokens in 1..30) {
            "maxTokens must be between 1 and 30"
        }

        val candidates = getLatestCandidates()
            .take(maxTokens)

        if (candidates.isEmpty()) return emptyList()

        val result = mutableListOf<DexPool>()

        for (batch in candidates.chunked(30)) {

            val addresses = batch.map { it.tokenAddress }
            val addressSet = addresses.toSet()

            val endpoint =
                "$baseUrl/tokens/v1/solana/" +
                    addresses.joinToString(",")

            val pairs = getArray(endpoint)

            for (i in 0 until pairs.length()) {
                val pair = pairs.optJSONObject(i) ?: continue

                if (pair.optString("chainId") != "solana") {
                    continue
                }

                val pairAddress = pair.optString("pairAddress")
                if (!validAddress(pairAddress)) continue

                val base = pair.optJSONObject("baseToken")
                    ?: continue

                val tokenAddress = base.optString("address")

                // Keep base-token attribution to avoid incorrect quote metrics.
                if (tokenAddress !in addressSet) continue
                if (!validAddress(tokenAddress)) continue

                val name = base.optString("name").trim()
                val symbol = base.optString("symbol").trim()

                if (
                    name.isBlank() ||
                    symbol.isBlank() ||
                    name == "." ||
                    symbol == "."
                ) continue

                val liquidity = pair.optJSONObject("liquidity")
                    ?: JSONObject()

                val volume = pair.optJSONObject("volume")
                    ?: JSONObject()

                val txns = pair.optJSONObject("txns")
                    ?.optJSONObject("h1")
                    ?: JSONObject()

                val change = pair.optJSONObject("priceChange")
                    ?: JSONObject()

                val price = readNumber(pair, "priceUsd")
                    ?.takeIf { it > 0.0 }

                result.add(
                    DexPool(
                        address = pairAddress,
                        tokenAddress = tokenAddress,
                        name = name,
                        symbol = symbol,
                        network = "solana",
                        dex = pair.optString("dexId"),
                        priceUsd = price,
                        liquidityUsd = readNumber(
                            liquidity,
                            "usd"
                        ),
                        volume1hUsd = readNumber(
                            volume,
                            "h1"
                        ),
                        buyers1h = readInteger(
                            txns,
                            "buys"
                        ),
                        sellers1h = readInteger(
                            txns,
                            "sells"
                        ),
                        uniqueTraders1h = null,
                        priceChange1h = readNumber(
                            change,
                            "h1",
                            allowNegative = true
                        ),
                        priceChange24h = readNumber(
                            change,
                            "h24",
                            allowNegative = true
                        ),
                        createdAt = normalizeDexScreenerCreatedAt(
                            pair.optLong("pairCreatedAt", 0L)
                        )
                    )
                )
            }
        }

        return result.distinctBy {
            it.network + ":" + it.address
        }
    }
}
