package com.memecoinhunter.app.data

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class TokenSecurityAssessment(
    val tokenAddress: String,
    val mintable: Boolean?,
    val freezable: Boolean?,
    val closable: Boolean?,
    val nonTransferable: Boolean?,
    val metadataMutable: Boolean?,
    val defaultAccountState: String?,
    val balanceMutable: Boolean?,
    val defaultAccountStateUpgradable: Boolean?,
    val transferFeePresent: Boolean?,
    val transferFeeUpgradable: Boolean?,
    val transferHookPresent: Boolean?,
    val transferHookUpgradable: Boolean?,
    val holderCount: Long?,
    val topHolderPercent: Double?,
    val topTenHolderPercent: Double?,
    val trustedToken: Int?,
    val status: String,
    val reasons: List<String>,
    val diagnosticFields: List<String> = emptyList(),
    val maliciousAddressDetected: Boolean = false
) {
    val buyBlocked: Boolean
        get() = true
}

internal fun parseHolderPercent(raw: String?): Double? {
    val fraction = raw?.toDoubleOrNull() ?: return null
    if (!fraction.isFinite() || fraction !in 0.0..1.0) return null
    return fraction * 100.0
}

internal fun parseGoPlusAssessment(
    tokenAddress: String,
    body: String
): TokenSecurityAssessment {
    val root = JSONObject(body)
    if (root.strictNumericNonNegativeInt("code") != 1) {
        throw IllegalStateException("GoPlus API response not successful")
    }

    val result = root.optJSONObject("result")
        ?: throw IllegalStateException("GoPlus result missing")
    val token = result.optJSONObject(tokenAddress)
        ?: throw IllegalStateException("Token security data missing")

    fun status(key: String): Boolean? {
        val obj = token.optJSONObject(key) ?: return null
        return when (obj.opt("status") as? String) {
            "0" -> false
            "1" -> true
            else -> null
        }
    }

    val mintable = status("mintable")
    val freezable = status("freezable")
    val closable = status("closable")

    val nonTransferable = when (token.opt("non_transferable") as? String) {
        "0" -> false
        "1" -> true
        else -> null
    }

    val metadataMutable = status("metadata_mutable")
    val stateRaw = token.opt("default_account_state") as? String
    val defaultAccountState = stateRaw?.takeIf { it == "1" || it == "2" }
    val balanceMutable = status("balance_mutable_authority")
    val stateUpgradable = status("default_account_state_upgradable")

    val feeObject = token.optJSONObject("transfer_fee")
    val transferFeePresent = when {
        feeObject == null -> null
        feeObject.length() == 0 -> null
        else -> true
    }
    val feeUpgradable = status("transfer_fee_upgradable")

    val hookArray = token.optJSONArray("transfer_hook")
    val hookPresent = hookArray?.let { it.length() > 0 }
    val hookUpgradable = status("transfer_hook_upgradable")

    val holderCount = (token.opt("holder_count") as? String)?.toLongOrNull()
    val holders = token.optJSONArray("holders")

    // Do not assume the provider's holder array is ordered by descending share.
    // Derive the largest share from the complete ten-row sample.
    val holderPercentages = if (holders != null && holders.length() == 10) {
        (0 until 10).mapNotNull { index ->
            holders.optJSONObject(index)
                ?.let { holder -> parseHolderPercent(holder.opt("percent") as? String) }
        }.takeIf { it.size == 10 }
    } else {
        null
    }
    val topHolderPercent = holderPercentages?.maxOrNull()

    // This is the top-ten share, not the complete holder distribution.
    val topTenHolderPercent = holderPercentages
        ?.sum()
        ?.takeIf { it <= 100.0 }

    val trustedToken = token.strictNumericNonNegativeInt("trusted_token")
        ?.takeIf { it in 0..1 }

    // GoPlus documents malicious_address flags on creator and authority records,
    // as well as individual transfer-hook entries. Accept only explicit flag value 1.
    fun hasMaliciousFlag(value: Any?): Boolean = when (value) {
        is String -> value == "1"
        is Number -> value.toDouble() == 1.0
        else -> false
    }

    fun containsMaliciousAddress(value: Any?): Boolean = when (value) {
        is JSONObject -> {
            hasMaliciousFlag(value.opt("malicious_address")) ||
                value.keys().asSequence().any { key ->
                    containsMaliciousAddress(value.opt(key))
                }
        }
        is org.json.JSONArray -> (0 until value.length()).any { index ->
            containsMaliciousAddress(value.opt(index))
        }
        else -> false
    }

    // Traverse the complete provider object so newly added authority fields are
    // screened automatically instead of relying on a fixed list of known paths.
    val maliciousAddressDetected = containsMaliciousAddress(token)

    val diagnosticFields = token.keys().asSequence().toList().sorted().map { key ->
        val value = token.opt(key)
        val type = when (value) {
            is JSONObject -> if (value.length() == 0) "object(empty)" else "object"
            is org.json.JSONArray -> "array(${value.length()})"
            JSONObject.NULL -> "null"
            null -> "missing"
            is String -> "string"
            is Number -> "number"
            is Boolean -> "boolean"
            else -> value.javaClass.simpleName
        }
        "$key:$type"
    }

    // Conservative concentration flags are screening heuristics, not proof of fraud.
    val highTopHolderConcentration = topHolderPercent != null && topHolderPercent >= 20.0
    val highTopTenConcentration = topTenHolderPercent != null && topTenHolderPercent >= 50.0

    val reasons = mutableListOf<String>()

    if (highTopHolderConcentration) reasons.add("Top holder concentration is high (20% or more) — manual review required")
    if (highTopTenConcentration) reasons.add("Top-ten holder concentration is high (50% or more) — manual review required")

    if (mintable == true) reasons.add("Mint authority risk")
    if (freezable == true) reasons.add("Freeze authority risk")
    if (closable == true) reasons.add("Token account closable risk")
    if (nonTransferable == true) reasons.add("Token is non-transferable")
    if (metadataMutable == true) reasons.add("Metadata can be changed — review required")
    if (defaultAccountState == "2") reasons.add("Default token account state is frozen")
    if (balanceMutable == true) reasons.add("Balance mutable authority is enabled")
    if (stateUpgradable == true) reasons.add("Default account state can be upgraded")
    if (transferFeePresent == true) reasons.add("Transfer fee configuration reported — inspect details")
    if (feeUpgradable == true) reasons.add("Transfer fee configuration can be upgraded")
    if (hookPresent == true) reasons.add("Transfer hook present — behavior requires inspection")
    if (hookUpgradable == true) reasons.add("Transfer hook can be upgraded")
    if (maliciousAddressDetected) reasons.add("GoPlus flagged a creator or authority address as malicious")

    if (mintable == null) reasons.add("Mint status unavailable")
    if (freezable == null) reasons.add("Freeze status unavailable")
    if (closable == null) reasons.add("Closable status unavailable")
    if (nonTransferable == null) reasons.add("Transfer status unavailable")
    if (defaultAccountState == null) reasons.add("Default account state unavailable")
    if (balanceMutable == null) reasons.add("Balance mutable authority unavailable")
    if (holderCount == null || holderCount <= 0) reasons.add("Valid holder count unavailable")
    if (holders == null || holders.length() == 0) reasons.add("Holder distribution unavailable")
    if (topTenHolderPercent == null) reasons.add("Top-ten holder concentration unavailable")
    if (transferFeePresent == null) reasons.add("Transfer fee details unavailable")
    if (hookPresent == null) reasons.add("Transfer hook details unavailable")
    if (metadataMutable == null) reasons.add("Metadata mutability status unavailable")
    if (stateUpgradable == null) reasons.add("Default account state upgradeability unavailable")
    if (feeUpgradable == null) reasons.add("Transfer fee upgradeability unavailable")
    if (hookUpgradable == null) reasons.add("Transfer hook upgradeability unavailable")

    val criticalKnown = mintable != null &&
        freezable != null &&
        closable != null &&
        nonTransferable != null &&
        defaultAccountState != null &&
        balanceMutable != null

    val criticalRisk = mintable == true ||
        freezable == true ||
        closable == true ||
        nonTransferable == true ||
        defaultAccountState == "2" ||
        balanceMutable == true ||
        highTopHolderConcentration ||
        highTopTenConcentration ||
        maliciousAddressDetected

    val extendedAuthoritiesKnown = metadataMutable != null &&
        stateUpgradable != null &&
        feeUpgradable != null &&
        hookUpgradable != null

    val extendedAuthorityRisk = metadataMutable == true ||
        stateUpgradable == true ||
        feeUpgradable == true ||
        hookUpgradable == true

    // Presence/absence of both transfer extensions must be explicit.
    // Missing or ambiguous provider fields must never count as a clean check.
    val transferExtensionsKnown = transferFeePresent == false &&
        hookPresent == false

    val minimumDataPresent = holderCount != null &&
        holderCount > 0 &&
        holders != null &&
        holders.length() == 10 &&
        topTenHolderPercent != null

    val finalStatus = if (criticalKnown && !criticalRisk && minimumDataPresent &&
        extendedAuthoritiesKnown && !extendedAuthorityRisk && transferExtensionsKnown
    ) {
        "PARTIAL CHECK ONLY — BUY BLOCKED"
    } else {
        "NOT VERIFIED — BLOCK BUY"
    }

    return TokenSecurityAssessment(
        tokenAddress = tokenAddress,
        mintable = mintable,
        freezable = freezable,
        closable = closable,
        nonTransferable = nonTransferable,
        metadataMutable = metadataMutable,
        defaultAccountState = defaultAccountState,
        balanceMutable = balanceMutable,
        defaultAccountStateUpgradable = stateUpgradable,
        transferFeePresent = transferFeePresent,
        transferFeeUpgradable = feeUpgradable,
        transferHookPresent = hookPresent,
        transferHookUpgradable = hookUpgradable,
        holderCount = holderCount,
        topHolderPercent = topHolderPercent,
        topTenHolderPercent = topTenHolderPercent,
        trustedToken = trustedToken,
        status = finalStatus,
        reasons = reasons,
        diagnosticFields = diagnosticFields,
        maliciousAddressDetected = maliciousAddressDetected
    )
}

class GoPlusSecurityService(
    private val responseProvider: ((String) -> String)? = null,
    private val connectionProvider: ((URL) -> HttpURLConnection)? = null
) {

    private data class CacheEntry(
        val assessment: TokenSecurityAssessment,
        val savedAt: Long
    )

    private val lock = Any()
    private val cache = LinkedHashMap<String, CacheEntry>()
    private var lastRequestAt = 0L

    fun fetchAssessment(tokenAddress: String): TokenSecurityAssessment =
        synchronized(lock) {
            require(tokenAddress.matches(Regex("[1-9A-HJ-NP-Za-km-z]{32,44}"))) {
                "Invalid Solana token address"
            }

            val now = System.currentTimeMillis()
            val cached = cache[tokenAddress]
            if (cached != null && now - cached.savedAt < CACHE_TTL_MS) {
                return@synchronized cached.assessment
            }

            val body = if (responseProvider != null) {
                responseProvider.invoke(tokenAddress)
            } else {
                val waitMs = MIN_REQUEST_INTERVAL_MS - (now - lastRequestAt)
                if (lastRequestAt > 0L && waitMs > 0L) {
                    try {
                        Thread.sleep(waitMs)
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IllegalStateException("GoPlus request interrupted", e)
                    }
                }

                lastRequestAt = System.currentTimeMillis()
                val endpoint =
                    "https://api.gopluslabs.io/api/v1/solana/token_security?contract_addresses=$tokenAddress"
                val url = URL(endpoint)
                val connection = connectionProvider?.invoke(url)
                    ?: (url.openConnection() as HttpURLConnection)
                connection.instanceFollowRedirects = false

                try {
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 10000
                    connection.readTimeout = 15000
                    connection.setRequestProperty("Accept", "application/json")
                    connection.setRequestProperty("User-Agent", "DEX-GEM-TRADER/1.3")

                    val responseCode = connection.responseCode
                    if (responseCode != HttpURLConnection.HTTP_OK) {
                        throw IllegalStateException("GoPlus HTTP $responseCode")
                    }

                    connection.inputStream.use { it.readUtf8Limited() }
                } finally {
                    connection.disconnect()
                }
            }

            val assessment = parseGoPlusAssessment(tokenAddress, body)
            cache[tokenAddress] = CacheEntry(assessment, System.currentTimeMillis())

            while (cache.size > MAX_CACHE_ENTRIES) {
                val oldestKey = cache.keys.firstOrNull() ?: break
                cache.remove(oldestKey)
            }

            assessment
        }

    companion object {
        private const val CACHE_TTL_MS = 10 * 60 * 1000L
        private const val MIN_REQUEST_INTERVAL_MS = 1500L
        private const val MAX_CACHE_ENTRIES = 256
    }
}
