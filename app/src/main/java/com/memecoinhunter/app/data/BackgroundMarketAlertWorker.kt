package com.memecoinhunter.app.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.memecoinhunter.app.MainActivity
import com.memecoinhunter.app.R
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object MarketAlertNotifications {
    const val CHANNEL_ID = "dex_gem_market_alerts"

    fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "هشدارهای بازار DEX GEM",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "هشدارهای تغییر حجم، قیمت، نقدینگی و امتیاز بازار"
        }
        manager.createNotificationChannel(channel)
    }

    fun show(context: Context, alert: MarketAlert) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) return
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return

        val openApp = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            0,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("DEX GEM TRADER • ${alert.title}")
            .setContentText(alert.tokenName)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("${alert.tokenName}\n${alert.detail}\nاین هشدار به‌تنهایی تأیید امنیت یا سیگنال خرید نیست.")
            )
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        val id = ("${alert.tokenAddress}:${alert.type.name}").hashCode() and 0x7fffffff
        NotificationManagerCompat.from(context).notify(id, notification)
    }
}

class BackgroundMarketAlertWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    companion object {
        const val UNIQUE_WORK_NAME = "dex_gem_background_alert_checks"
        private const val PREFS = "dex_gem_intelligence"
        private const val SNAPSHOT_MAX_AGE_MS = 45 * 60_000L
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val previous = loadSnapshots(prefs)
            val endpoint = "https://api.geckoterminal.com/api/v2/networks/solana/new_pools?include=base_token,quote_token,dex"
            val parser = DexPoolParser()
            val discovered = mutableListOf<DexPool>()
            var geckoSucceeded = false
            var dexScreenerSucceeded = false

            // Keep the background monitor aligned with the foreground dual-source scanner.
            // A temporary outage at either provider must not discard the other provider's data.
            runCatching {
                parser.parse(DexMarketService().getJson(endpoint))
            }.onSuccess { result ->
                discovered.addAll(result)
                geckoSucceeded = true
            }

            runCatching {
                DexScreenerService().fetchSolanaPools(maxTokens = 30)
            }.onSuccess { result ->
                discovered.addAll(result)
                dexScreenerSucceeded = true
            }

            if (!geckoSucceeded && !dexScreenerSucceeded) {
                throw IllegalStateException("Both Solana discovery providers failed")
            }
            val pools = discovered.distinctBy { it.network + ":" + it.address }
            if (pools.isEmpty()) throw IllegalStateException("No valid Solana pools")
            prefs.edit()
                .putLong("last_background_check_at", System.currentTimeMillis())
                .putBoolean("last_gecko_source_ok", geckoSucceeded)
                .putBoolean("last_dexscreener_source_ok", dexScreenerSucceeded)
                .remove("background_scheduler_error")
                .apply()
            val scored = DexMomentumScorer().scoreAll(pools)
            val evaluated = if (previous.isEmpty()) emptyList()
                else MarketAlertEngine.evaluate(previous, scored)

            val watched = prefs.getStringSet("watchlist_tokens_cache", emptySet())
                ?.toSet().orEmpty().ifEmpty {
                    applicationContext.getSharedPreferences("dex_gem_watchlist", Context.MODE_PRIVATE)
                        .getStringSet("tokens", emptySet())?.toSet().orEmpty()
                }
            val watchlistOnly = prefs.getBoolean("watchlist_alerts_only", false)
            val enabledTypes = prefs.getStringSet("enabled_alert_types", null)
                ?.mapNotNull { value -> runCatching { MarketAlertType.valueOf(value) }.getOrNull() }
                ?.toSet() ?: MarketAlertType.values().toSet()
            val alerts = MarketAlertTypeFilter.filter(
                MarketAlertScopeFilter.filter(evaluated, watched, watchlistOnly),
                enabledTypes
            )

            saveSnapshots(prefs, MarketAlertEngine.snapshot(scored))
            if (alerts.isNotEmpty()) {
                val timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                val history = prefs.getString("alert_history", "")
                    .orEmpty().lines().filter { it.isNotBlank() }.toMutableList()
                alerts.forEach { alert ->
                    history.add("$timestamp • ${alert.tokenName}: ${alert.title} — ${alert.detail}")
                    MarketAlertNotifications.show(applicationContext, alert)
                }
                prefs.edit().putString("alert_history", history.takeLast(12).joinToString("\n")).apply()
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    private fun loadSnapshots(prefs: android.content.SharedPreferences): Map<String, MarketSnapshot> {
        val savedAt = prefs.getLong("snapshot_saved_at", 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > SNAPSHOT_MAX_AGE_MS) {
            return emptyMap()
        }
        val raw = prefs.getString("snapshots", null) ?: return emptyMap()
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyMap()
        val result = mutableMapOf<String, MarketSnapshot>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val token = item.optString("token")
            if (token.isBlank()) continue
            fun number(key: String): Double? =
                if (!item.has(key) || item.isNull(key)) null
                else item.optDouble(key).takeIf { it.isFinite() }
            val score = if (!item.has("score") || item.isNull("score")) null else item.optInt("score")
            result[token] = MarketSnapshot(
                tokenAddress = token,
                name = item.optString("name", "Unknown"),
                score = score,
                liquidityUsd = number("liquidity"),
                volume1hUsd = number("volume"),
                priceChange1h = number("change")
            )
        }
        return result
    }

    private fun saveSnapshots(
        prefs: android.content.SharedPreferences,
        snapshots: Map<String, MarketSnapshot>
    ) {
        val array = JSONArray()
        snapshots.values.forEach { snapshot ->
            val item = JSONObject()
                .put("token", snapshot.tokenAddress)
                .put("name", snapshot.name)
            snapshot.score?.let { item.put("score", it) } ?: item.put("score", JSONObject.NULL)
            snapshot.liquidityUsd?.let { item.put("liquidity", it) } ?: item.put("liquidity", JSONObject.NULL)
            snapshot.volume1hUsd?.let { item.put("volume", it) } ?: item.put("volume", JSONObject.NULL)
            snapshot.priceChange1h?.let { item.put("change", it) } ?: item.put("change", JSONObject.NULL)
            array.put(item)
        }
        prefs.edit()
            .putString("snapshots", array.toString())
            .putLong("snapshot_saved_at", System.currentTimeMillis())
            .apply()
    }
}
