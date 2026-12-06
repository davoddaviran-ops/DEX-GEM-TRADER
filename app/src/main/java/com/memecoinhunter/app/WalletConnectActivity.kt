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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class WalletConnectActivity : AppCompatActivity() {
    private var appKitRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_wallet_connect)

        findViewById<TextView>(R.id.wallet_back_button).setOnClickListener { finish() }

        if (BuildConfig.REOWN_PROJECT_ID.isBlank()) {
            findViewById<TextView>(R.id.wallet_config_status).apply {
                text = "اتصال کیف پول هنوز پیکربندی نشده است. شناسه پروژه Reown باید در تنظیمات امن ساخت قرار بگیرد."
                isVisible = true
            }
            findViewById<AppKitView>(R.id.wallet_appkit_view).isVisible = false
            return
        }

        runCatching {
            AppKit.register(this)
            appKitRegistered = true
            findViewById<AppKitView>(R.id.wallet_appkit_view).setOnCloseModal { finish() }
            handleWalletDeepLink(intent)
        }.onFailure { error ->
            findViewById<TextView>(R.id.wallet_config_status).apply {
                text = "راه‌اندازی اتصال کیف پول ناموفق بود: ${error.message ?: "خطای نامشخص"}"
                isVisible = true
            }
            findViewById<AppKitView>(R.id.wallet_appkit_view).isVisible = false
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWalletDeepLink(intent)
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
        if (appKitRegistered) runCatching { AppKit.unregister() }
        super.onDestroy()
    }
}
