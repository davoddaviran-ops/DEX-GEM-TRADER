package com.memecoinhunter.app.data

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class RugCheckAssessment(
    val tokenAddress: String,
    val normalizedScore: Int,
    val lpLockedPercent: Double,
    val riskCount: Int,
    val dangerRiskCount: Int,
    val riskNames: List<String>
) {
    /**
     * Conservative local threshold: RugCheck "Good" band (<=25), at least
     * 90% locked LP, and no reported risk entries. Missing data never passes.
     */
    val passesConservativeGate: Boolean
        get() = normalizedScore <= MAX_ACCEPTED_SCORE &&
            lpLockedPercent >= MIN_LP_LOCK_PERCENT &&
            riskCount == 0

    companion object {
        const val MAX_ACCEPTED_SCORE = 25
        const val MIN_LP_LOCK_PERCENT = 90.0
    }
}

internal fun parseRugCheckAssessment(tokenAddress: String, body: String): RugCheckAssessment {
    val root = JSONObject(body)
    val reportedMint = root.optString("mint").takeIf { it.isNotBlank() && it != "null" }
    require(reportedMint == null || reportedMint == tokenAddress) {
        "RugCheck response mint does not match the requested token."
    }
    val scoreValue = root.opt("score_normalised")
    val score = when (scoreValue) {
        is Number -> scoreValue.toInt()
        is String -> scoreValue.toIntOrNull()
        else -> null
    } ?: throw IllegalArgumentException("RugCheck normalized score is missing.")
    require(score in 0..100) { "RugCheck normalized score is outside the expected range." }

    val lockedValue = root.opt("lpLockedPct")
    val locked = when (lockedValue) {
        is Number -> lockedValue.toDouble()
        is String -> lockedValue.toDoubleOrNull()
        else -> null
    } ?: throw IllegalArgumentException("RugCheck LP lock percentage is missing.")
    require(locked.isFinite() && locked in 0.0..100.0) {
        "RugCheck LP lock percentage is invalid."
    }

    val risks = root.optJSONArray("risks")
        ?: throw IllegalArgumentException("RugCheck risk list is missing.")
    val riskNames = (0 until risks.length()).mapNotNull { index ->
        risks.optJSONObject(index)?.optString("name")
            ?.takeIf { it.isNotBlank() && it != "null" }
    }
    val dangerCount = (0 until risks.length()).count { index ->
        val level = risks.optJSONObject(index)?.optString("level").orEmpty()
        level.equals("danger", ignoreCase = true) ||
            level.equals("critical", ignoreCase = true)
    }

    return RugCheckAssessment(
        tokenAddress = tokenAddress,
        normalizedScore = score,
        lpLockedPercent = locked,
        riskCount = risks.length(),
        dangerRiskCount = dangerCount,
        riskNames = riskNames
    )
}

data class TradeSecurityDecision(
    val verified: Boolean,
    val status: String,
    val reasons: List<String>
)

internal fun evaluateTradeSecurity(
    goPlus: TokenSecurityAssessment,
    rugCheck: RugCheckAssessment
): TradeSecurityDecision {
    val goPlusCompleteAndClear = goPlus.status == "PARTIAL CHECK ONLY — BUY BLOCKED"
    val rugCheckClear = rugCheck.passesConservativeGate
    val reasons = mutableListOf<String>()
    if (!goPlusCompleteAndClear) {
        reasons.add("GoPlus data is incomplete or contains a flagged risk.")
    }
    if (rugCheck.normalizedScore > RugCheckAssessment.MAX_ACCEPTED_SCORE) {
        reasons.add("RugCheck score exceeds the conservative threshold of 25.")
    }
    if (rugCheck.lpLockedPercent < RugCheckAssessment.MIN_LP_LOCK_PERCENT) {
        reasons.add("RugCheck reports less than 90% locked liquidity.")
    }
    if (rugCheck.riskCount > 0) {
        reasons.add("RugCheck reported ${rugCheck.riskCount} risk item(s).")
    }
    val verified = goPlusCompleteAndClear && rugCheckClear
    return TradeSecurityDecision(
        verified = verified,
        status = if (verified) "VERIFIED — MANUAL APPROVAL REQUIRED" else "NOT VERIFIED — BLOCK BUY",
        reasons = reasons
    )
}

class RugCheckSecurityService(
    private val connectionProvider: ((URL) -> HttpURLConnection)? = null
) {
    fun fetchAssessment(tokenAddress: String): RugCheckAssessment {
        require(isValidSolanaAddress(tokenAddress)) { "Invalid Solana token address." }
        val url = URL("$BASE_URL/v1/tokens/${URLEncoder.encode(tokenAddress, "UTF-8")}/report/summary")
        val connection = connectionProvider?.invoke(url) ?: (url.openConnection() as HttpURLConnection)
        connection.instanceFollowRedirects = false
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", "DEX-GEM-TRADER/2.49")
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
                    require(total <= MAX_RESPONSE_BYTES) { "RugCheck response is too large." }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            } ?: throw IllegalStateException("RugCheck returned an empty response.")
            if (status !in 200..299) {
                throw IllegalStateException("RugCheck request failed (HTTP $status).")
            }
            return parseRugCheckAssessment(tokenAddress, body)
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val BASE_URL = "https://api.rugcheck.xyz"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 15_000
        private const val MAX_RESPONSE_BYTES = 256 * 1024
    }
}
