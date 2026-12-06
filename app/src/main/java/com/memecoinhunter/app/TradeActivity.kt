package com.memecoinhunter.app

import android.content.Intent
import android.os.Bundle
import android.util.Base64
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.memecoinhunter.app.data.GoPlusSecurityService
import com.memecoinhunter.app.data.JupiterSwapOrder
import com.memecoinhunter.app.data.JupiterSwapService
import com.memecoinhunter.app.data.RugCheckSecurityService
import com.memecoinhunter.app.data.RugCheckAssessment
import com.memecoinhunter.app.data.SolanaTokenMetadata
import com.memecoinhunter.app.data.SolanaTokenMetadataService
import com.memecoinhunter.app.data.SolanaBlockHeightService
import com.memecoinhunter.app.data.TradeSecurityDecision
import com.memecoinhunter.app.data.evaluateTradeSecurity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * One-shot, user-confirmed SOL -> SPL token trade preparation.
 * Signing and execution remain fail-closed until security assessment is VERIFIED.
 */
class TradeActivity : AppCompatActivity() {
    private val solMint = "So11111111111111111111111111111111111111112"
    private var pendingOrder: JupiterSwapOrder? = null
    private var latestDecision: TradeSecurityDecision? = null
    private var pendingWalletAddress: String? = null
    private var lastSignedSignature: String? = null
    private var pendingTokenDecimals: Int? = null
    private var busy = false
    private var callbackInProgress = false

    private data class PreparedOrder(
        val assessment: com.memecoinhunter.app.data.TokenSecurityAssessment,
        val rugCheck: RugCheckAssessment,
        val order: JupiterSwapOrder,
        val tokenMetadata: SolanaTokenMetadata,
        val decision: TradeSecurityDecision
    )

    private lateinit var tokenMintInput: EditText
    private lateinit var solAmountInput: EditText
    private lateinit var statusView: TextView
    private lateinit var orderView: TextView
    private lateinit var approvalCheck: CheckBox
    private lateinit var orderButton: Button
    private lateinit var signButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_trade)
        tokenMintInput = findViewById(R.id.trade_token_mint)
        solAmountInput = findViewById(R.id.trade_sol_amount)
        statusView = findViewById(R.id.trade_status)
        orderView = findViewById(R.id.trade_order_details)
        approvalCheck = findViewById(R.id.trade_approval_check)
        orderButton = findViewById(R.id.trade_get_order_button)
        signButton = findViewById(R.id.trade_sign_button)

        findViewById<TextView>(R.id.trade_back_button).setOnClickListener { finish() }
        approvalCheck.setOnCheckedChangeListener { _, checked ->
            signButton.isEnabled = checked && canSignCurrentOrder()
        }
        orderButton.setOnClickListener { prepareOrder() }
        signButton.setOnClickListener { requestWalletSignature() }
        intent.getStringExtra(EXTRA_TOKEN_MINT)
            ?.takeIf { it.isNotBlank() }
            ?.let { tokenMintInput.setText(it) }
        refreshWalletAndSecurityStatus()
        handleSignedCallback(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleSignedCallback(intent)
    }

    private fun refreshWalletAndSecurityStatus() {
        val session = PhantomSessionStore(this).load()
        if (session == null) {
            statusView.text = "کیف پول Phantom متصل نیست. ابتدا اتصال امن را از صفحه کیف پول انجام بده."
        } else {
            statusView.text = "کیف پول متصل: ${shortAddress(session.publicAddress)}\nارزیابی امنیت توکن هنگام دریافت سفارش انجام می‌شود."
            session.dappSecretKey.fill(0)
        }
    }

    private fun prepareOrder() {
        if (busy) return
        val session = PhantomSessionStore(this).load()
        if (session == null) {
            statusView.text = "برای آماده‌سازی سفارش، ابتدا Phantom را متصل کن."
            return
        }
        val taker = session.publicAddress
        session.dappSecretKey.fill(0)

        val outputMint = tokenMintInput.text.toString().trim()
        val amountText = solAmountInput.text.toString().trim()
        val amountLamports = runCatching {
            BigDecimal(amountText)
                .takeIf { it > BigDecimal.ZERO }
                ?.movePointRight(9)
                ?.setScale(0, RoundingMode.UNNECESSARY)
                ?.toBigIntegerExact()
                ?.toString()
                ?: throw IllegalArgumentException("مقدار SOL باید بیشتر از صفر باشد.")
        }.getOrElse {
            statusView.text = "مقدار SOL نامعتبر است؛ حداکثر ۹ رقم اعشار وارد کن."
            return
        }
        if (outputMint.isBlank() || outputMint == solMint) {
            statusView.text = "آدرس Mint توکن مقصد را وارد کن."
            return
        }

        busy = true
        orderButton.isEnabled = false
        signButton.isEnabled = false
        approvalCheck.isChecked = false
        statusView.text = "در حال دریافت ارزیابی امنیتی و سفارش واقعی از سرویس‌ها…"
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val assessment = GoPlusSecurityService().fetchAssessment(outputMint)
                    val rugCheck = RugCheckSecurityService().fetchAssessment(outputMint)
                    val decision = evaluateTradeSecurity(assessment, rugCheck)
                    val tokenMetadata = SolanaTokenMetadataService().fetchTokenMetadata(outputMint)
                    val order = JupiterSwapService().createOrder(
                        inputMint = solMint,
                        outputMint = outputMint,
                        amount = amountLamports,
                        takerAddress = taker
                    )
                    PreparedOrder(assessment, rugCheck, order, tokenMetadata, decision)
                }
                latestDecision = result.decision
                pendingOrder = result.order
                pendingWalletAddress = taker
                lastSignedSignature = null
                val assessment = result.assessment
                val rugCheck = result.rugCheck
                val order = result.order
                val metadata = result.tokenMetadata
                pendingTokenDecimals = metadata.decimals
                val decision = result.decision
                val formattedOutput = BigDecimal(order.outputAmount)
                    .movePointLeft(metadata.decimals)
                    .stripTrailingZeros()
                    .toPlainString()
                val formattedMinimumOutput = order.minimumOutputAmount?.let { raw ->
                    BigDecimal(raw).movePointLeft(metadata.decimals).stripTrailingZeros().toPlainString()
                } ?: "نامشخص"
                val securityLine = "GoPlus: ${assessment.status}\nRugCheck: score ${rugCheck.normalizedScore}/100 • LP قفل‌شده ${rugCheck.lpLockedPercent}% • ریسک‌ها ${rugCheck.riskCount}\nنتیجه ترکیبی: ${decision.status}"
                orderView.text = buildString {
                    append("شبکه: Solana Mainnet\n")
                    append("ورودی: $amountText SOL\n")
                    append("خروجی تقریبی: $formattedOutput توکن\n")
                    append("واحد خام: ${order.outputAmount} • اعشار: ${metadata.decimals}\n")
                    append("حداقل خروجی پس از لغزش: $formattedMinimumOutput توکن\n")
                    append("لغزش قیمت: ${order.slippageBps?.let { "$it bps (${BigDecimal(it).movePointLeft(2).stripTrailingZeros().toPlainString()}٪)" } ?: "نامشخص"}\n")
                    append("Price impact: ${order.priceImpactPercent?.toPlainString() ?: "نامشخص"}٪\n")
                    append("نرخ کل کارمزد معامله: ${order.feeBps?.toString() ?: "نامشخص"} bps")
                    order.feeMint?.let { append(" • Fee Mint: $it") }
                    append("\nهزینه امضای تراکنش: ${formatLamports(order.signatureFeeLamports)} SOL • پرداخت‌کننده: ${formatPayer(order.signatureFeePayer)}")
                    append("\nهزینه اولویت شبکه: ${formatLamports(order.prioritizationFeeLamports)} SOL • پرداخت‌کننده: ${formatPayer(order.prioritizationFeePayer)}")
                    append("\nهزینه اجاره حساب: ${formatLamports(order.rentFeeLamports)} SOL • پرداخت‌کننده: ${formatPayer(order.rentFeePayer)}")
                    append("\nپرداخت هزینه شبکه توسط سرویس دیگر (Gasless): ${when (order.gasless) { true -> "بله"; false -> "خیر"; else -> "نامشخص" }}")
                    append("\nمسیر: ${order.routeLabels.joinToString(" → ").ifBlank { order.router ?: "نامشخص" }}")
                    append("\nRequest ID: ${order.requestId}")
                    order.lastValidBlockHeight?.let { append("\nآخرین Block Height معتبر: $it") }
                    order.expireAt?.let { append("\nانقضای RFQ: $it") }
                    append("\n$securityLine")
                    if (decision.reasons.isNotEmpty()) {
                        append("\nدلایل مسدودسازی:")
                        decision.reasons.forEach { append("\n• $it") }
                    }
                }
                val swapLimitsPass = order.priceImpactPercent?.let { it <= MAX_PRICE_IMPACT_PERCENT } == true &&
                    order.feeBps?.let { it <= MAX_FEE_BPS } == true &&
                    order.slippageBps?.let { it <= MAX_SLIPPAGE_BPS } == true &&
                    order.minimumOutputAmount != null &&
                    order.signatureFeeLamports != null &&
                    order.prioritizationFeeLamports != null &&
                    order.rentFeeLamports != null
                approvalCheck.isEnabled = decision.verified && swapLimitsPass
                if (!decision.verified) {
                    statusView.text = "سفارش واقعی از Jupiter دریافت شد؛ اما بررسی ترکیبی GoPlus و RugCheck کامل نیست یا ریسک گزارش شده است؛ امضا/ارسال مسدود است."
                } else if (!swapLimitsPass) {
                    statusView.text = "قفل معامله فعال است: اثر قیمت حداکثر ۵٪، نرخ کارمزد حداکثر ۱٪، لغزش حداکثر ۵٪ و حداقل خروجی و تمام اجزای هزینه باید مشخص باشند."
                } else {
                    statusView.text = "سفارش آماده است. جزئیات را بررسی و تأیید کن."
                }
                signButton.isEnabled = approvalCheck.isChecked && canSignCurrentOrder()
            } catch (error: Exception) {
                pendingOrder = null
                pendingWalletAddress = null
                pendingTokenDecimals = null
                latestDecision = null
                orderView.text = "سفارشی آماده نشد."
                statusView.text = "آماده‌سازی ناموفق: ${error.message ?: "خطای نامشخص"}"
            } finally {
                busy = false
                orderButton.isEnabled = true
            }
        }
    }

    private fun canSignCurrentOrder(): Boolean {
        val order = pendingOrder ?: return false
        if (tokenMintInput.text.toString().trim() != order.outputMint) return false
        val currentAmount = runCatching {
            BigDecimal(solAmountInput.text.toString().trim())
                .movePointRight(9)
                .setScale(0, RoundingMode.UNNECESSARY)
                .toBigIntegerExact()
                .toString()
        }.getOrNull() ?: return false
        if (currentAmount != order.inputAmount) return false
        val impact = order.priceImpactPercent ?: return false
        val feeBps = order.feeBps ?: return false
        val slippageBps = order.slippageBps ?: return false
        return latestDecision?.verified == true &&
            impact <= MAX_PRICE_IMPACT_PERCENT &&
            feeBps <= MAX_FEE_BPS &&
            slippageBps <= MAX_SLIPPAGE_BPS &&
            order.minimumOutputAmount != null &&
            order.signatureFeeLamports != null &&
            order.prioritizationFeeLamports != null &&
            order.rentFeeLamports != null
    }

    private fun requestWalletSignature() {
        if (!canSignCurrentOrder()) {
            statusView.text = "قفل امنیتی یا محدودیت قیمت/کارمزد فعال است؛ امضای تراکنش مجاز نیست."
            return
        }
        val order = pendingOrder ?: return
        signButton.isEnabled = false
        statusView.text = "در حال بررسی اعتبار سفارش روی شبکهٔ اصلی…"
        lifecycleScope.launch {
            try {
                val activeSession = PhantomSessionStore(this@TradeActivity).load()
                    ?: throw IllegalStateException("نشست امن Phantom موجود نیست؛ دوباره متصل شو.")
                val activeAddress = activeSession.publicAddress
                activeSession.dappSecretKey.fill(0)
                require(activeAddress == pendingWalletAddress) {
                    "کیف پول فعال با کیف پول سفارش مطابقت ندارد؛ سفارش تازه بساز."
                }
                withContext(Dispatchers.IO) { ensureOrderFresh(order) }
                val unsignedBytes = Base64.decode(order.transactionBase64, Base64.DEFAULT)
                val unsignedBase58 = PhantomDeepLinkConnector.encodeBase58(unsignedBytes)
                val uri = PhantomDeepLinkConnector.createSignTransactionUri(this@TradeActivity, unsignedBase58)
                statusView.text = "سفارش معتبر است؛ Phantom برای امضای همین تراکنش باز می‌شود."
                startActivity(Intent(Intent.ACTION_VIEW, uri))
            } catch (error: Exception) {
                statusView.text = "سفارش منقضی یا نامعتبر است؛ سفارش تازه بگیر. ${error.message ?: "خطای نامشخص"}"
                signButton.isEnabled = approvalCheck.isChecked && canSignCurrentOrder()
            }
        }
    }

    private fun ensureOrderFresh(order: JupiterSwapOrder) {
        val hasBlockHeightExpiry = order.lastValidBlockHeight != null
        val hasTimeExpiry = !order.expireAt.isNullOrBlank()
        require(hasBlockHeightExpiry || hasTimeExpiry) {
            "Jupiter did not provide an expiry field; fail-closed."
        }
        order.lastValidBlockHeight?.let { lastValid ->
            val currentHeight = SolanaBlockHeightService().fetchCurrentBlockHeight()
            require(currentHeight < lastValid) {
                "آخرین Block Height معتبر سفارش گذشته است."
            }
        }
        order.expireAt?.let { expiryText ->
            val expiryMillis = parseExpiryMillis(expiryText)
                ?: throw IllegalStateException("فرمت زمان انقضای Jupiter قابل تشخیص نیست.")
            require(expiryMillis > System.currentTimeMillis() + 5_000L) {
                "مهلت سفارش RFQ تمام شده یا کمتر از ۵ ثانیه باقی مانده است."
            }
        }
    }

    private fun parseExpiryMillis(value: String): Long? {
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

    private fun handleSignedCallback(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "dexgemtrader" || uri.host != "trade" || uri.path != "/signed") return
        val order = pendingOrder
        if (order == null) {
            statusView.text = "پاسخ امضا دریافت شد، اما سفارش در حافظهٔ امن این نشست موجود نیست؛ سفارش جدید بساز."
            return
        }
        if (!canSignCurrentOrder()) {
            statusView.text = "امضا دریافت شد، اما بررسی امنیتی در این نشست معتبر نیست؛ ارسال تراکنش مسدود ماند."
            return
        }
        if (callbackInProgress) return
        callbackInProgress = true
        lifecycleScope.launch {
            signButton.isEnabled = false
            statusView.text = "در حال اعتبارسنجی امضا و بررسی مجدد امنیت توکن…"
            try {
                val signed = withContext(Dispatchers.IO) {
                    PhantomDeepLinkConnector.consumeSignTransactionCallback(this@TradeActivity, uri)
                }
                val activeSession = PhantomSessionStore(this@TradeActivity).load()
                    ?: throw IllegalStateException("نشست Phantom در زمان بازگشت امضا موجود نیست.")
                val expectedWallet = pendingWalletAddress
                    ?: throw IllegalStateException("آدرس کیف پول سفارش در حافظه موجود نیست.")
                if (activeSession.publicAddress != expectedWallet) {
                    activeSession.dappSecretKey.fill(0)
                    throw SecurityException("کیف پول فعال با کیف پولی که سفارش را ساخته مطابقت ندارد.")
                }
                activeSession.dappSecretKey.fill(0)
                val unsignedBytes = Base64.decode(order.transactionBase64, Base64.DEFAULT)
                val unsignedBase58 = PhantomDeepLinkConnector.encodeBase58(unsignedBytes)
                PhantomDeepLinkConnector.verifySignedTransaction(
                    unsignedBase58,
                    signed.transactionBase58,
                    expectedWallet
                )
                val signedBytes = PhantomDeepLinkConnector.decodeBase58(signed.transactionBase58)
                val signedBase64 = Base64.encodeToString(signedBytes, Base64.NO_WRAP)
                lastSignedSignature = PhantomDeepLinkConnector.primarySignatureBase58(signed.transactionBase58)
                statusView.text = "امضای کیف پول دریافت شد. Signature: $lastSignedSignature\nدر حال بررسی نهایی امنیت و ارسال…"
                val latest = withContext(Dispatchers.IO) {
                    ensureOrderFresh(order)
                    val goPlus = GoPlusSecurityService().fetchAssessment(order.outputMint)
                    val rugCheck = RugCheckSecurityService().fetchAssessment(order.outputMint)
                    Triple(goPlus, rugCheck, evaluateTradeSecurity(goPlus, rugCheck))
                }
                latestDecision = latest.third
                if (!latest.third.verified) {
                    statusView.text = "بررسی مجدد امنیت توکن موفق به تأیید نشد؛ تراکنش به Jupiter ارسال نشد.\n${latest.third.reasons.joinToString("\n")}"
                    pendingOrder = null
                    pendingWalletAddress = null
                    pendingTokenDecimals = null
                    return@launch
                }
                val result = withContext(Dispatchers.IO) {
                    JupiterSwapService().executeSignedOrder(
                        signedBase64,
                        order.requestId,
                        order.lastValidBlockHeight
                    )
                }
                val inputSol = result.inputAmount?.let {
                    BigDecimal(it).movePointLeft(9).stripTrailingZeros().toPlainString()
                } ?: "نامشخص"
                val outputToken = result.outputAmount?.let { raw ->
                    BigDecimal(raw)
                        .movePointLeft(pendingTokenDecimals ?: 0)
                        .stripTrailingZeros()
                        .toPlainString()
                } ?: "نامشخص"
                statusView.text = if (result.successful) {
                    "تراکنش در Jupiter موفق اعلام شد.\nورودی کل: $inputSol SOL\nخروجی کل: $outputToken توکن\nSignature: ${result.signature}"
                } else {
                    "اجرای تراکنش موفق تأیید نشد: ${result.error ?: "وضعیت نامشخص"}\nSignature: ${result.signature ?: "—"}"
                }
                pendingOrder = null
                pendingWalletAddress = null
                pendingTokenDecimals = null
                latestDecision = null
            } catch (error: Exception) {
                val signature = lastSignedSignature
                if (signature != null) {
                    pendingOrder = null
                    pendingWalletAddress = null
                    pendingTokenDecimals = null
                    latestDecision = null
                    statusView.text = "وضعیت ارسال قطعی نیست: ${error.message ?: "خطای نامشخص"}\nSignature: $signature\nقبل از هر اقدام دوباره، این Signature را در Solscan بررسی کن."
                } else {
                    statusView.text = "امضا یا ارسال کامل نشد: ${error.message ?: "خطای نامشخص"}"
                    signButton.isEnabled = approvalCheck.isChecked && canSignCurrentOrder()
                }
            } finally {
                callbackInProgress = false
            }
        }
    }

    private fun shortAddress(address: String): String =
        if (address.length > 12) "${address.take(6)}…${address.takeLast(5)}" else address

    private fun formatLamports(value: Long?): String =
        value?.let {
            BigDecimal(it).movePointLeft(9).stripTrailingZeros().toPlainString()
        } ?: "نامشخص"

    private fun formatPayer(address: String?): String =
        address?.let(::shortAddress) ?: "اعلام نشده"

    companion object {
        const val EXTRA_TOKEN_MINT = "com.memecoinhunter.app.EXTRA_TOKEN_MINT"
        private val MAX_PRICE_IMPACT_PERCENT = BigDecimal("5.0")
        private const val MAX_FEE_BPS = 100
        private const val MAX_SLIPPAGE_BPS = 500
    }
}
