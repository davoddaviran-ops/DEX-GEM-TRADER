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
    private var appKitRegistered = false
    private var walletRefreshJob: Job? = null

    private data class WalletInfo(
        val address: String,
        val balanceText: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_wallet_connect)

        findViewById<TextView>(R.id.wallet_back_button).setOnClickListener { finish() }

        if (BuildConfig.REOWN_PROJECT_ID.isBlank()) {
            findViewById<TextView>(R.id.wallet_config_status).apply {
                text = "اتصال کیف پول هنوز پیکربندی نشده است. شناسه پروژه Reown باید در تنظیمات امن ساخت قرار بگیرد."
                isVisible = true
            }
            // Do not inflate AppKitView when configuration is absent. Its Compose ViewModel
            // requires AppKitEngine in Koin, which is not installed without SDK initialization.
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
        handleWalletDeepLink(intent)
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
        if (appKitRegistered) runCatching { AppKit.unregister() }
        super.onDestroy()
    }
}
