package com.memecoinhunter.app.data

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class DexMarketService {

    fun getJson(endpoint: String): JSONObject {
        require(endpoint.startsWith("https://")) {
            "Only HTTPS endpoints are allowed"
        }

        for (attempt in 0..2) {
            val connection = URL(endpoint).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 10000
                connection.readTimeout = 15000
                connection.setRequestProperty("Accept", "application/json;version=20230203")
                connection.setRequestProperty("User-Agent", "DEX-GEM-TRADER/1.0")

                val code = connection.responseCode
                if (code == HttpURLConnection.HTTP_OK) {
                    val body = connection.inputStream.use { it.readUtf8Limited() }
                    return JSONObject(body)
                }

                if ((code == 429 || code >= 500) && attempt < 2) {
                    val retryAfter = connection.getHeaderField("Retry-After")?.toLongOrNull()
                    val waitSeconds = retryAfter ?: (3L * (attempt + 1))
                    sleepBeforeRetry(waitSeconds.coerceIn(2L, 15L) * 1000L)
                    continue
                }
                throw IllegalStateException("HTTP $code")
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalStateException("Request retries exhausted")
    }
}
