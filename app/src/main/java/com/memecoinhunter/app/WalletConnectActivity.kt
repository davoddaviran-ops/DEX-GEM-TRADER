package com.memecoinhunter.app

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.reown.appkit.client.AppKit
import com.reown.appkit.ui.AppKitView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.URL

class WalletConnectActivity : AppCompatActivity() {
    companion object {
        private const val PHANTOM_PREFS = "phantom_read_only_account"
        private const val PHANTOM_ADDRESS_KEY = "public_address"
    }

    private var appKitRegistered = false
    private var walletRefreshJob: Job? = null
    private var phantomBalanceJob: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_wallet_connect)

        findViewById<TextView>(R.id.wallet_back_button).setOnClickListener { finish() }
        findViewById<android.widget.Button>(R.id.trade_open_button).setOnClickListener {
            startActivity(Intent(this, TradeActivity::class.java))
        }
        restoreSavedPhantomAddress()
        findViewById<TextView>(R.id.phantom_refresh_button).setOnClickListener {
            refreshSavedPhantomBalance()
        }
        findViewById<TextView>(R.id.phantom_clear_button).setOnClickListener {
            PhantomDeepLinkConnector.clearSession(this)
            getSharedPreferences(PHANTOM_PREFS, MODE_PRIVATE).edit().remove(PHANTOM_ADDRESS_KEY).apply()
            phantomBalanceJob?.cancel()
            findViewById<TextView>(R.id.phantom_account_status).text = "Phantom: آدرس ذخیره‌شده پاک شد"
            findViewById<TextView>(R.id.phantom_public_address).text = "آدرس عمومی Phantom: —"
            findViewById<TextView>(R.id.phantom_sol_balance).text = "موجودی Phantom: —"
            findViewById<TextView>(R.id.phantom_connect_button).text = "اتصال امن به Phantom"
        }
        findViewById<TextView>(R.id.phantom_connect_button).setOnClickListener {
            runCatching {
                val connectUri = PhantomDeepLinkConnector.createConnectUri()
                startActivity(Intent(Intent.ACTION_VIEW, connectUri))
            }.onFailure { error ->
                Toast.makeText(
                    this,
                    "بازکردن Phantom ناموفق بود: ${error.message ?: "خطای نامشخص"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

        // Handle a Phantom callback even when Reown is not configured.
        handlePhantomDeepLink(intent)

        if (BuildConfig.REOWN_PROJECT_ID.isBlank()) {
            findViewById<TextView>(R.id.wallet_config_status).apply {
                text = "اتصال کیف پول‌های فهرست Reown هنوز پیکربندی نشده است؛ اتصال مستقل Phantom در دسترس است."
                isVisible = true
            }
            findViewById<android.view.ViewStub>(R.id.wallet_appkit_stub).visibility = android.view.View.GONE
            return
        }

        lifecycleScope.launch {
            val walletApplication = application as DexGemApplication
            var waitedMs = 0
            while (!walletApplication.walletSdkReady &&
                walletApplication.walletSdkInitError == null &&
                waitedMs < 20_000
            ) {
                delay(100)
                waitedMs += 100
            }

            when {
                walletApplication.walletSdkReady -> initializeWalletUi()
                walletApplication.walletSdkInitError != null -> showWalletSetupError(
                    "راه‌اندازی امن Reown ناموفق بود: ${walletApplication.walletSdkInitError}"
                )
                else -> showWalletSetupError("راه‌اندازی سرویس کیف پول بیش از حد طول کشید. دوباره تلاش کن.")
            }
        }
    }

    private fun initializeWalletUi() {
        runCatching {
            AppKit.register(this)
            appKitRegistered = true
            val appKitView = findViewById<android.view.ViewStub>(R.id.wallet_appkit_stub).inflate() as AppKitView
            appKitView.setOnCloseModal { refreshWalletInfo() }
            handleWalletDeepLink(intent)
        }.onFailure { error ->
            showWalletSetupError("راه‌اندازی رابط کیف پول ناموفق بود: ${error.message ?: "خطای نامشخص"}")
        }
    }

    private fun showWalletSetupError(message: String) {
        findViewById<TextView>(R.id.wallet_config_status).apply {
            text = message
            isVisible = true
        }
        findViewById<android.view.ViewStub>(R.id.wallet_appkit_stub).visibility = android.view.View.GONE
    }

    override fun onResume() {
        super.onResume()
        if (appKitRegistered) refreshWalletInfo()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handlePhantomDeepLink(intent)
        handleWalletDeepLink(intent)
    }

    private fun handlePhantomDeepLink(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme != "dexgemtrader" || uri.host != "phantom" || uri.path != "/connect") return

        runCatching {
            PhantomDeepLinkConnector.consumeCallback(this, uri)
        }.onSuccess { connection ->
            getSharedPreferences(PHANTOM_PREFS, MODE_PRIVATE)
                .edit()
                .putString(PHANTOM_ADDRESS_KEY, connection.publicAddress)
                .apply()
            showPhantomAddress(connection.publicAddress, newlyConnected = true)
        }.onFailure { error ->
            findViewById<TextView>(R.id.phantom_account_status).text =
                "Phantom: اتصال ناموفق — ${error.message ?: "خطای نامشخص"}"
            Toast.makeText(
                this,
                "اتصال امن Phantom کامل نشد. در صورت انقضای درخواست، دوباره تلاش کن.",
                Toast.LENGTH_LONG
            ).show()
        }
    }


    /**
     * Only the public address is persisted for read-only display.
     * The Phantom encrypted session is not retained and is never represented
     * as a live signing authorization after the activity is reopened.
     */
    private fun restoreSavedPhantomAddress() {
        val record = PhantomSessionStore(this).load() ?: return
        val address = record.publicAddress
        record.dappSecretKey.fill(0)
        showPhantomAddress(address, newlyConnected = false)
    }

    private fun showPhantomAddress(address: String, newlyConnected: Boolean) {
        findViewById<TextView>(R.id.phantom_account_status).text = if (newlyConnected) {
            "Phantom: اتصال تأیید شد"
        } else {
            "Phantom: آدرس ذخیره‌شده؛ نشست فعال تأیید نشده"
        }
        findViewById<TextView>(R.id.phantom_public_address).text =
            "آدرس عمومی Phantom: $address"
        findViewById<TextView>(R.id.phantom_sol_balance).text = "موجودی Phantom: در حال دریافت…"
        findViewById<TextView>(R.id.phantom_connect_button).text = "اتصال مجدد / تغییر کیف پول"
        refreshPhantomBalance(address)
    }

    private fun refreshSavedPhantomBalance() {
        val address = getSharedPreferences(PHANTOM_PREFS, MODE_PRIVATE)
            .getString(PHANTOM_ADDRESS_KEY, null)
            ?.takeIf { it.length in 32..44 && it.all { char -> "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz".contains(char) } }
        if (address == null) {
            Toast.makeText(this, "ابتدا Phantom را متصل کن.", Toast.LENGTH_SHORT).show()
            return
        }
        refreshPhantomBalance(address)
    }

    private fun refreshPhantomBalance(address: String) {
        val balanceView = findViewById<TextView>(R.id.phantom_sol_balance)
        val refreshButton = findViewById<TextView>(R.id.phantom_refresh_button)
        phantomBalanceJob?.cancel()
        balanceView.text = "موجودی Phantom: در حال تازه‌سازی…"
        refreshButton.isEnabled = false
        refreshButton.alpha = 0.6f
        phantomBalanceJob = lifecycleScope.launch {
            val balanceText = withContext(Dispatchers.IO) {
                runCatching {
                    val lamports = fetchSolanaBalanceLamports(address)
                    val sol = BigDecimal.valueOf(lamports)
                        .movePointLeft(9)
                        .stripTrailingZeros()
                        .toPlainString()
                    "موجودی Phantom: $sol SOL"
                }.getOrElse { "موجودی Phantom: دریافت نشد" }
            }
            if (!isFinishing && !isDestroyed) {
                balanceView.text = balanceText
                refreshButton.isEnabled = true
                refreshButton.alpha = 1f
                if (balanceText.endsWith("دریافت نشد")) {
                    Toast.makeText(this@WalletConnectActivity, "دریافت موجودی ناموفق بود؛ دوباره تلاش کن.", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this@WalletConnectActivity, "موجودی SOL به‌روز شد.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun refreshWalletInfo() {
        if (!appKitRegistered || isFinishing || isDestroyed) return
        walletRefreshJob?.cancel()
        walletRefreshJob = lifecycleScope.launch {
            val status = findViewById<TextView>(R.id.wallet_account_status)
            val addressView = findViewById<TextView>(R.id.wallet_public_address)
            val balanceView = findViewById<TextView>(R.id.wallet_sol_balance)
            status.text = "در حال بررسی اتصال کیف پول…"

            try {
                val account = AppKit.getAccount()
                if (
                    account == null ||
                    account.chain.chainNamespace != "solana" ||
                    account.chain.chainReference != "5eykt4UsFv8P8NJdTREpY1vzqKqZKvdp"
                ) {
                    status.text = "هنوز کیف پول سولانا متصل نشده است."
                    addressView.text = "آدرس عمومی: —"
                    balanceView.text = "موجودی SOL: —"
                } else {
                    status.text = "کیف پول سولانا متصل است"
                    addressView.text = "آدرس عمومی: ${account.address}"
                    balanceView.text = withContext(Dispatchers.IO) {
                        runCatching {
                            val lamports = fetchSolanaBalanceLamports(account.address)
                            val sol = BigDecimal.valueOf(lamports).movePointLeft(9).stripTrailingZeros().toPlainString()
                            "موجودی SOL: $sol"
                        }.getOrElse {
                            "موجودی SOL: دریافت نشد"
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                status.text = "خواندن اطلاعات کیف پول ناموفق بود."
                balanceView.text = "موجودی SOL: دریافت نشد"
                Toast.makeText(
                    this@WalletConnectActivity,
                    "خطا در دریافت اطلاعات عمومی کیف پول: ${error.message ?: "نامشخص"}",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun fetchSolanaBalanceLamports(address: String): Long {
        val connection = (URL("https://api.mainnet-beta.solana.com").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            val payload = JSONObject()
                .put("jsonrpc", "2.0")
                .put("id", 1)
                .put("method", "getBalance")
                .put("params", org.json.JSONArray().put(address).put(JSONObject().put("commitment", "confirmed")))
            connection.outputStream.use { output ->
                output.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val responseCode = connection.responseCode
            val responseStream = if (responseCode in 200..299) connection.inputStream else connection.errorStream
            val responseText = responseStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            if (responseCode !in 200..299) {
                throw IllegalStateException("Solana RPC HTTP $responseCode")
            }
            val response = JSONObject(responseText)
            if (response.has("error")) {
                throw IllegalStateException("Solana RPC returned an error")
            }
            return response.getJSONObject("result").getLong("value")
        } finally {
            connection.disconnect()
        }
    }

    private fun handleWalletDeepLink(intent: Intent?) {
        val uri = intent?.dataString ?: return
        if (!uri.contains("wc_ev")) return
        runCatching {
            AppKit.handleDeepLink(uri) { error ->
                lifecycleScope.launch(Dispatchers.Main) {
                    Toast.makeText(
                        this@WalletConnectActivity,
                        "خطا در بازگشت از کیف پول: ${error.throwable.message ?: "نامشخص"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.onFailure { error ->
            Toast.makeText(this, "خطا در پردازش لینک کیف پول: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onDestroy() {
        walletRefreshJob?.cancel()
        phantomBalanceJob?.cancel()
        if (isFinishing) PhantomDeepLinkConnector.clearPendingKey()
        if (appKitRegistered) runCatching { AppKit.unregister() }
        super.onDestroy()
    }
}
