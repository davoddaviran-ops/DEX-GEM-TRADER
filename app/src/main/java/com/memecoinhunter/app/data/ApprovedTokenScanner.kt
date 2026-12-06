package com.memecoinhunter.app.data

import java.math.BigDecimal
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class ApprovedTokenCandidate(
    val name: String,
    val symbol: String,
    val contractAddress: String,
    val lastValidBlockHeight: Long?,
    val expireAtMillis: Long?
)

/**
 * Builds a short list for the simple home screen.
 *
 * A candidate is displayed only after the same composite security checks used by
 * TradeActivity, on-chain mint metadata, and a fresh executable Jupiter order
 * have all passed conservative limits. The order is never signed or submitted.
 */
class ApprovedTokenScanner(
    private val goPlus: GoPlusSecurityService = GoPlusSecurityService(),
    private val rugCheck: RugCheckSecurityService = RugCheckSecurityService(),
    private val metadataService: SolanaTokenMetadataService = SolanaTokenMetadataService(),
    private val jupiter: JupiterSwapService = JupiterSwapService(),
    private val blockHeightService: SolanaBlockHeightService = SolanaBlockHeightService()
) {
    fun scan(
        scoredPools: List<ScoredPool>,
        walletAddress: String,
        maxCandidates: Int = MAX_CANDIDATES
    ): List<ApprovedTokenCandidate> {
        require(isValidSolanaAddress(walletAddress)) { "A connected Solana wallet is required." }
        val candidates = scoredPools.asSequence()
            .filter { it.score != null && it.score >= MIN_MARKET_SCORE }
            .filter { it.completeness >= MIN_MARKET_COMPLETENESS }
            .filter { it.pool.liquidityUsd?.let { value -> value.isFinite() && value >= MIN_LIQUIDITY_USD } == true }
            .filter { it.pool.volume1hUsd?.let { value -> value.isFinite() && value >= MIN_VOLUME_1H_USD } == true }
            .distinctBy { it.pool.tokenAddress }
            .take(maxCandidates.coerceIn(1, MAX_CANDIDATES))
            .toList()

        val approved = mutableListOf<ApprovedTokenCandidate>()

        for (scored in candidates) {
            val pool = scored.pool
            if (!isValidSolanaAddress(pool.tokenAddress)) continue
            try {
                val goPlusAssessment = goPlus.fetchAssessment(pool.tokenAddress)
                val rugCheckAssessment = rugCheck.fetchAssessment(pool.tokenAddress)
                val securityDecision = evaluateTradeSecurity(goPlusAssessment, rugCheckAssessment)
                if (!securityDecision.verified) continue

                val metadata = metadataService.fetchTokenMetadata(pool.tokenAddress)
                if (metadata.mint != pool.tokenAddress ||
                    metadata.decimals !in 0..18 ||
                    metadata.rawSupply.toBigIntegerOrNull()?.let { it > BigInteger.ZERO } != true
                ) continue

                val order = jupiter.createOrder(
                    inputMint = SOL_MINT,
                    outputMint = pool.tokenAddress,
                    amount = SCREENING_AMOUNT_LAMPORTS,
                    takerAddress = walletAddress
                )
                if (!passesConservativeSwapOrder(order)) continue

                val blockExpiry = order.lastValidBlockHeight
                val expiryText = order.expireAt?.takeIf { it.isNotBlank() }
                val timeExpiry = if (expiryText != null) {
                    parseOrderExpiryMillis(expiryText) ?: continue
                } else null
                if (blockExpiry == null && timeExpiry == null) continue
                if (timeExpiry != null && timeExpiry <= System.currentTimeMillis() + MIN_REMAINING_ORDER_MS) {
                    continue
                }

                approved.add(
                    ApprovedTokenCandidate(
                        name = pool.name,
                        symbol = pool.symbol,
                        contractAddress = pool.tokenAddress,
                        lastValidBlockHeight = blockExpiry,
                        expireAtMillis = timeExpiry
                    )
                )
            } catch (_: Exception) {
                // Any missing, stale, malformed, or unavailable check fails closed.
            }
        }
        // Re-check all quote expiries after the full scan; early quotes must not
        // remain green merely because later candidates took time to evaluate.
        val currentBlockHeight = if (approved.any { it.lastValidBlockHeight != null }) {
            runCatching { blockHeightService.fetchCurrentBlockHeight() }.getOrNull()
        } else null
        val now = System.currentTimeMillis()
        return approved.filter { candidate ->
            val blockStillFresh = candidate.lastValidBlockHeight?.let { expiry ->
                currentBlockHeight != null && currentBlockHeight < expiry
            } ?: true
            val timeStillFresh = candidate.expireAtMillis?.let {
                it > now + MIN_REMAINING_ORDER_MS
            } ?: true
            blockStillFresh && timeStillFresh
        }
    }

    companion object {
        const val SOL_MINT = "So11111111111111111111111111111111111111112"
        const val SCREENING_AMOUNT_LAMPORTS = "10000000" // 0.01 SOL quote only; never executed.
        const val MAX_CANDIDATES = 5
        private const val MIN_MARKET_SCORE = 45
        private const val MIN_MARKET_COMPLETENESS = 60
        private const val MIN_LIQUIDITY_USD = 5_000.0
        private const val MIN_VOLUME_1H_USD = 1_000.0
        const val MAX_PRICE_IMPACT_PERCENT = 5.0
        const val MAX_FEE_BPS = 100
        const val MAX_SLIPPAGE_BPS = 500
        private const val MIN_REMAINING_ORDER_MS = 5_000L
    }
}

internal fun passesConservativeSwapOrder(order: JupiterSwapOrder): Boolean =
    order.inputMint == ApprovedTokenScanner.SOL_MINT &&
        order.outputMint.isNotBlank() &&
        order.inputAmount == ApprovedTokenScanner.SCREENING_AMOUNT_LAMPORTS &&
        order.requestId.isNotBlank() &&
        order.transactionBase64.isNotBlank() &&
        order.priceImpactPercent?.let {
            it <= BigDecimal(ApprovedTokenScanner.MAX_PRICE_IMPACT_PERCENT.toString())
        } == true &&
        order.feeBps?.let { it <= ApprovedTokenScanner.MAX_FEE_BPS } == true &&
        order.slippageBps?.let { it <= ApprovedTokenScanner.MAX_SLIPPAGE_BPS } == true &&
        order.minimumOutputAmount != null &&
        order.signatureFeeLamports != null &&
        order.prioritizationFeeLamports != null &&
        order.rentFeeLamports != null

internal fun parseOrderExpiryMillis(value: String): Long? {
    value.toLongOrNull()?.let { numeric ->
        return if (numeric < 10_000_000_000L) numeric * 1000L else numeric
    }
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSSZ",
        "yyyy-MM-dd'T'HH:mm:ssZ"
    )
    return patterns.firstNotNullOfOrNull { pattern ->
        runCatching {
            SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(value)?.time
        }.getOrNull()
    }
}
