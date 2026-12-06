package com.memecoinhunter.app

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import androidx.work.WorkManager
import java.io.PrintWriter
import java.io.StringWriter

class DexGemApplication : Application() {
    @Volatile
    var walletSdkReady: Boolean = false
        private set

    @Volatile
    var walletSdkInitError: String? = null
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashHandler()

        initializeWalletConnect()

        // WorkManager auto-start is intentionally removed from the manifest because
        // it previously blocked launch on some devices. Initialize it explicitly here,
        // before MainActivity schedules periodic background monitoring.
        runCatching {
            WorkManager.initialize(
                this,
                Configuration.Builder()
                    .setMinimumLoggingLevel(Log.INFO)
                    .build()
            )
        }.onFailure { error ->
            Log.e("DEX_GEM_WORK", "Background scheduler initialization failed", error)
            getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
                .edit()
                .putString("background_scheduler_error", error.javaClass.simpleName)
                .apply()
        }
    }

    private fun initializeWalletConnect() {
        val projectId = BuildConfig.REOWN_PROJECT_ID.trim()
        if (projectId.isEmpty()) {
            Log.w("DEX_GEM_WALLET", "Reown Project ID is not configured; wallet connection remains unavailable.")
            return
        }

        runCatching {
            val metadata = com.reown.android.Core.Model.AppMetaData(
                name = "DEX GEM TRADER",
                description = "Solana token market scanner",
                url = "https://github.com/davoddaviran-ops/DEX-GEM-TRADER",
                icons = emptyList(),
                redirect = "dexgemtrader://request",
                linkMode = false,
                appLink = ""
            )
            com.reown.android.CoreClient.initialize(
                projectId = projectId,
                connectionType = com.reown.android.relay.ConnectionType.AUTOMATIC,
                application = this,
                metaData = metadata
            ) { error ->
                Log.e("DEX_GEM_WALLET", "Reown Core initialization failed", error.throwable)
            }
            com.reown.appkit.client.AppKit.initialize(
                init = com.reown.appkit.client.Modal.Params.Init(
                    core = com.reown.android.CoreClient,
                    // Promote Phantom in the existing full wallet list without hiding other wallets.
                    recommendedWalletsIds = listOf("a797aa35c0fadbfc1a53e7f675162ed5226968b44a19ee3d24385c64d1d3c393")
                ),
                onSuccess = {
                    walletSdkReady = true
                    walletSdkInitError = null
                    Log.i("DEX_GEM_WALLET", "Reown AppKit initialized successfully.")
                },
                onError = { error ->
                    walletSdkInitError = error.throwable.message ?: error.throwable.javaClass.simpleName
                    Log.e("DEX_GEM_WALLET", "Reown AppKit initialization failed", error.throwable)
                }
            )
            val solanaChain = com.reown.appkit.client.Modal.Model.Chain(
                chainName = "Solana Mainnet",
                chainNamespace = "solana",
                chainReference = "5eykt4UsFv8P8NJdTREpY1vzqKqZKvdp",
                requiredMethods = emptyList(),
                optionalMethods = emptyList(),
                events = emptyList(),
                token = com.reown.appkit.client.Modal.Model.Token(
                    name = "Solana",
                    symbol = "SOL",
                    decimal = 9
                ),
                rpcUrl = "https://api.mainnet-beta.solana.com",
                blockExplorerUrl = "https://solscan.io"
            )
            com.reown.appkit.client.AppKit.setChains(listOf(solanaChain))
        }.onFailure { error ->
            Log.e("DEX_GEM_WALLET", "Wallet connection setup failed; scanner remains available.", error)
        }
    }

    private fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val writer = StringWriter()
                error.printStackTrace(PrintWriter(writer))
                getSharedPreferences("dex_gem_crash_report", MODE_PRIVATE)
                    .edit()
                    .putString("last_crash", "Thread: ${thread.name}\\n${writer}")
                    .putLong("crash_time", System.currentTimeMillis())
                    .commit()
                Log.e("DEX_GEM_CRASH", "Uncaught application crash", error)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
