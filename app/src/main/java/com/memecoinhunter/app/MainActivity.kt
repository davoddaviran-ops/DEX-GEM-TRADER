package com.memecoinhunter.app

import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import com.google.android.material.card.MaterialCardView
import androidx.core.app.ActivityCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.EditText
import android.text.InputType
import com.memecoinhunter.app.databinding.ActivityMainBinding
import com.memecoinhunter.app.data.DexMarketService
import com.memecoinhunter.app.data.DexScreenerService
import com.memecoinhunter.app.data.DexPoolParser
import com.memecoinhunter.app.data.DexMomentumScorer
import com.memecoinhunter.app.data.DexPool
import com.memecoinhunter.app.data.ScoredPool
import com.memecoinhunter.app.data.GoPlusSecurityService
import com.memecoinhunter.app.data.TokenSecurityAssessment
import com.memecoinhunter.app.data.CandidateTier
import com.memecoinhunter.app.data.CandidateTierClassifier
import com.memecoinhunter.app.data.MarketFilterConfig
import com.memecoinhunter.app.data.MarketSortOrder
import com.memecoinhunter.app.data.MarketPoolFilter
import com.memecoinhunter.app.data.MarketSnapshot
import com.memecoinhunter.app.data.MarketAlert
import com.memecoinhunter.app.data.MarketSourceBatch
import com.memecoinhunter.app.data.MarketSourceMerger
import com.memecoinhunter.app.data.MarketAlertEngine
import com.memecoinhunter.app.data.MarketAlertType
import com.memecoinhunter.app.data.MarketAlertTypeFilter
import com.memecoinhunter.app.data.BackgroundMarketAlertWorker
import com.memecoinhunter.app.data.MarketAlertNotifications
import com.memecoinhunter.app.data.MarketAlertScopeFilter
import com.memecoinhunter.app.data.PositionMath
import com.memecoinhunter.app.data.DailyReport
import com.memecoinhunter.app.data.DailyReportArchive
import com.memecoinhunter.app.data.DailyReportInsights
import com.memecoinhunter.app.data.DailyReportDay
import com.memecoinhunter.app.data.MarketDataFreshness
import com.memecoinhunter.app.data.WatchlistCsvExport
import com.memecoinhunter.app.data.WatchlistExportEntry
import com.memecoinhunter.app.data.SelectiveSettingsBackup
import com.memecoinhunter.app.data.SelectiveSettingsBackupCodec
import com.memecoinhunter.app.data.isValidSolanaAddress
import org.json.JSONObject
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.io.ByteArrayOutputStream
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class MainActivity : AppCompatActivity() {

    companion object {
        private const val NOTIFICATION_PERMISSION_REQUEST = 2202
        private const val REQUEST_EXPORT_SETTINGS_BACKUP = 2310
        private const val REQUEST_IMPORT_SETTINGS_BACKUP = 2311
    }

    private var _binding: ActivityMainBinding? = null
    private val binding: ActivityMainBinding
        get() = checkNotNull(_binding)

    private val executor = Executors.newFixedThreadPool(3)
    private val goPlusSecurityService = GoPlusSecurityService()
    private val securityStatusViews = mutableMapOf<String, MutableList<TextView>>()
    private val securityRetryViews = mutableMapOf<String, MutableList<TextView>>()
    private val securityReportViews = mutableMapOf<String, MutableList<TextView>>()
    private val securityChecksInProgress = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val candidateTierViews = mutableMapOf<String, MutableList<TextView>>()
    private val scoredPoolsByToken = mutableMapOf<String, ScoredPool>()
    private val dataLoading = java.util.concurrent.atomic.AtomicBoolean(false)
    private val marketLoading = java.util.concurrent.atomic.AtomicBoolean(false)
    private val marketGeneration = java.util.concurrent.atomic.AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())

    // Refresh market data every 60 seconds while the app is in the foreground.
    private val autoRefreshIntervalMs = 60_000L
    @Volatile private var autoRefreshEnabled = false
    private var agentEnabled = false
    private val autoRefreshRunnable = object : Runnable {
        override fun run() {
            if (!autoRefreshEnabled || isFinishing || isDestroyed) return
            refreshMarketOnly()
            mainHandler.postDelayed(this, autoRefreshIntervalMs)
        }
    }

    private var statusView: TextView? = null
    private var poolView: TextView? = null
    private var approvedView: TextView? = null
    private var signalsView: TextView? = null
    private var refreshView: TextView? = null
    private var detailsView: TextView? = null
    private var scannerView: TextView? = null
    private var poolListContainer: LinearLayout? = null

    private var marketListContainer: LinearLayout? = null
    private var marketStatusView: TextView? = null
    private var marketMetaView: TextView? = null
    private var marketRefreshView: TextView? = null
    private var signalStatusView: TextView? = null
    private var signalRefreshView: TextView? = null
    private var signalListContainer: LinearLayout? = null
    private var homeSignalsPreviewView: TextView? = null
    private var homeDashboardView: TextView? = null
    private var homeAlertsPreviewView: TextView? = null
    private var homeScannerStatusView: TextView? = null
    private var toolPageContent: LinearLayout? = null
    private var activeToolPage: String = "growth"
    private var lastCandidateCount: Int = 0
    private var latestScoredPools: List<ScoredPool> = emptyList()
    private var marketSortOrder = MarketSortOrder.SCORE
    private var minScoreFilter: Int? = null
    private var minLiquidityFilter: Double? = null
    private var minVolumeFilter: Double? = null
    private var maxAgeHoursFilter: Double? = null
    private val watchedTokens = mutableSetOf<String>()
    private var watchlistOnly = false
    private var watchlistAlertsOnly = false
    private val enabledAlertTypes = mutableSetOf<MarketAlertType>().apply {
        addAll(MarketAlertType.values())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        _binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        findViewById<TextView>(R.id.app_version_badge)?.text = "SCANNER  /  v${packageManager.getPackageInfo(packageName, 0).versionName ?: "2.29"}"
        findViewById<TextView>(R.id.tool_back_button)?.setOnClickListener { navigateToDashboard() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                val toolsPage = findViewById<View>(R.id.page_tools)
                if (toolsPage?.visibility == View.VISIBLE) {
                    navigateToDashboard()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })
        agentEnabled = getSharedPreferences("dex_gem_agent", MODE_PRIVATE).getBoolean("enabled", false)
        showPreviousCrashReport()
        // Background alert setup must never prevent the main scanner UI from opening.
        // WorkManager initialization can fail on some device configurations; keep launch resilient.

        poolListContainer = findViewById(R.id.pool_list_container)
        marketListContainer = findViewById(R.id.market_list_container)
        marketStatusView = findViewById(R.id.market_status)
        marketMetaView = findViewById(R.id.market_meta)
        marketRefreshView = findViewById(R.id.market_refresh_button)
        signalStatusView = findViewById(R.id.signal_status)
        signalRefreshView = findViewById(R.id.signal_refresh_button)
        signalListContainer = findViewById(R.id.signal_list_container)
        homeSignalsPreviewView = findViewById(R.id.home_signals_preview)
        homeDashboardView = findViewById(R.id.home_market_dashboard)
        homeAlertsPreviewView = findViewById(R.id.home_alerts_preview)
        homeScannerStatusView = findViewById(R.id.home_scanner_status)
        toolPageContent = findViewById(R.id.tool_page_content)
        getSharedPreferences("dex_gem_watchlist", MODE_PRIVATE)
            .getStringSet("tokens", emptySet())
            ?.let { watchedTokens.addAll(it) }
        restoreMarketFilterPreferences()
        renderSavedMarketFreshness()
        val intelligencePrefs = getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
        watchlistAlertsOnly = intelligencePrefs.getBoolean("watchlist_alerts_only", false)
        intelligencePrefs.getStringSet("enabled_alert_types", null)?.let { savedTypes ->
            enabledAlertTypes.clear()
            savedTypes.forEach { saved ->
                runCatching { MarketAlertType.valueOf(saved) }.getOrNull()?.let(enabledAlertTypes::add)
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        statusView = findText(binding.root, "موتور تحلیل هنوز متصل نیست")
        poolView = findStatValue(binding.root, "بررسی‌شده")
        approvedView = findStatValue(binding.root, "تأییدشده")
        signalsView = findStatValue(binding.root, "سیگنال‌ها")
        refreshView = findViewById(R.id.home_refresh_button)
        detailsView = findText(binding.root, "هنوز سیگنالی ثبت نشده است")
        scannerView = findText(
            binding.root,
            "هنوز اسکن زنده به اپلیکیشن متصل نشده است. پس از اتصال موتور تحلیل، نتایج واقعی اینجا نمایش داده می‌شوند."
        )


        marketRefreshView?.setOnClickListener {
            refreshMarketOnly()
        }
        signalRefreshView?.setOnClickListener {
            refreshMarketOnly()
        }

        findViewById<TextView>(R.id.open_wallet_connect)?.setOnClickListener {
            startActivity(Intent(this, WalletConnectActivity::class.java))
        }

        renderSimpleDashboard()
        fetchData()

        runCatching { MarketAlertNotifications.createChannel(this) }
        runCatching { scheduleBackgroundAlertChecks() }
        runCatching { requestNotificationPermissionIfNeeded() }
    }



    private fun showPreviousCrashReport() {
        val prefs = getSharedPreferences("dex_gem_crash_report", MODE_PRIVATE)
        val report = prefs.getString("last_crash", null) ?: return
        val time = prefs.getLong("crash_time", 0L)
        val timestamp = if (time > 0L) java.text.DateFormat.getDateTimeInstance().format(java.util.Date(time)) else "نامشخص"
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("گزارش خطای اجرای قبلی")
            .setMessage("زمان: $timestamp\\n\\n$report")
            .setPositiveButton("کپی گزارش") { _, _ ->
                val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("DEX GEM TRADER crash report", report))
                android.widget.Toast.makeText(this, "گزارش خطا کپی شد", android.widget.Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("بستن", null)
            .show()
    }

    private fun scheduleBackgroundAlertChecks() {
        if (!agentEnabled) {
            runCatching { WorkManager.getInstance(applicationContext).cancelUniqueWork(BackgroundMarketAlertWorker.UNIQUE_WORK_NAME) }
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<BackgroundMarketAlertWorker>(
            15, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                30, TimeUnit.SECONDS
            )
            .build()
        WorkManager.getInstance(applicationContext).enqueueUniquePeriodicWork(
            BackgroundMarketAlertWorker.UNIQUE_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return
        val prefs = getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
        if (prefs.getBoolean("notification_permission_asked", false)) return
        prefs.edit().putBoolean("notification_permission_asked", true).apply()
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            NOTIFICATION_PERMISSION_REQUEST
        )
    }

    private fun findText(root: View, value: String): TextView? {
        if (root is TextView && root.text.toString() == value) {
            return root
        }

        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findText(root.getChildAt(i), value)?.let {
                    return it
                }
            }
        }
        return null
    }

    private fun findStatValue(root: View, label: String): TextView? {
        val labelView = findText(root, label) ?: return null
        val parent = labelView.parent as? ViewGroup ?: return null

        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (child is TextView && child !== labelView) {
                return child
            }
        }
        return null
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun formatUsd(value: Double): String {
        return String.format(Locale.US, "$%,.2f", value)
    }

    private fun addWatchlistControl(tokenAddress: String, container: LinearLayout) {
        if (tokenAddress.isBlank()) return
        val control = TextView(this).apply {
            text = if (watchedTokens.contains(tokenAddress)) "★ در واچ‌لیست" else "☆ افزودن به واچ‌لیست"
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(6))
            isClickable = true
            setOnClickListener {
                if (!watchedTokens.add(tokenAddress)) watchedTokens.remove(tokenAddress)
                getSharedPreferences("dex_gem_watchlist", MODE_PRIVATE)
                    .edit()
                    .putStringSet("tokens", HashSet(watchedTokens))
                    .apply()
                text = if (watchedTokens.contains(tokenAddress)) "★ در واچ‌لیست" else "☆ افزودن به واچ‌لیست"
                applyMarketWatchlistFilter()
                android.widget.Toast.makeText(
                    this@MainActivity,
                    if (watchedTokens.contains(tokenAddress)) "به واچ‌لیست اضافه شد" else "از واچ‌لیست حذف شد",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
        container.addView(control)
    }

    private fun addMarketWatchlistFilter() {
        val container = marketListContainer ?: return
        val filter = TextView(this).apply {
            tag = "market_watchlist_filter"
            text = if (watchlistOnly) "★ نمایش واچ‌لیست (${watchedTokens.size})  |  نمایش همه" else "☆ فیلتر واچ‌لیست (${watchedTokens.size})"
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(12), dp(10), dp(8))
            isClickable = true
            setOnClickListener {
                watchlistOnly = !watchlistOnly
                applyMarketWatchlistFilter()
            }
        }
        container.addView(filter, 0)
        val export = TextView(this).apply {
            tag = "market_watchlist_export"
            text = "خروجی گرفتن از واچ‌لیست  ↗"
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 11f
            setPadding(dp(10), dp(5), dp(10), dp(5))
            isClickable = true
            isFocusable = true
            setOnClickListener { exportWatchlist() }
        }
        container.addView(export, 1)

        val controls = LinearLayout(this).apply {
            tag = "market_filter_controls"
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(10))
            visibility = View.GONE
        }
        val advancedToggle = TextView(this).apply {
            tag = "market_filter_toggle"
            text = "فیلترهای پیشرفته و تنظیم هشدارها  ▾"
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val show = controls.visibility != View.VISIBLE
                controls.visibility = if (show) View.VISIBLE else View.GONE
                text = if (show) "بستن فیلترهای پیشرفته  ▴" else "فیلترهای پیشرفته و تنظیم هشدارها  ▾"
            }
        }
        container.addView(advancedToggle, 1)
        val firstRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val secondRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val thirdRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val fourthRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        firstRow.addView(createMarketFilterChip("مرتب‌سازی: امتیاز") {
            marketSortOrder = when (marketSortOrder) {
                MarketSortOrder.SCORE -> MarketSortOrder.LIQUIDITY
                MarketSortOrder.LIQUIDITY -> MarketSortOrder.VOLUME
                MarketSortOrder.VOLUME -> MarketSortOrder.NEWEST
                MarketSortOrder.NEWEST -> MarketSortOrder.SCORE
            }
            renderFilteredMarketCards()
        }, weightedFilterParams())
        firstRow.addView(createMarketFilterChip("حداقل امتیاز: ${minScoreFilter ?: "همه"}") {
            minScoreFilter = nextFilterValue(minScoreFilter, listOf(null, 40, 60, 75))
            renderFilteredMarketCards()
        }, weightedFilterParams())
        firstRow.addView(createMarketFilterChip("نقدینگی: ${minLiquidityFilter?.let { "$" + it.toLong() } ?: "همه"}") {
            minLiquidityFilter = nextFilterValue(minLiquidityFilter, listOf(null, 5_000.0, 10_000.0, 25_000.0))
            renderFilteredMarketCards()
        }, weightedFilterParams())
        secondRow.addView(createMarketFilterChip("حجم ۱س: ${minVolumeFilter?.let { "$" + it.toLong() } ?: "همه"}") {
            minVolumeFilter = nextFilterValue(minVolumeFilter, listOf(null, 1_000.0, 5_000.0, 10_000.0))
            renderFilteredMarketCards()
        }, weightedFilterParams())
        secondRow.addView(createMarketFilterChip("سن استخر: ${maxAgeHoursFilter?.let { "≤ ${it.toInt()}ساعت" } ?: "همه"}") {
            maxAgeHoursFilter = nextFilterValue(maxAgeHoursFilter, listOf(null, 24.0, 72.0, 168.0))
            renderFilteredMarketCards()
        }, weightedFilterParams())
        thirdRow.addView(createMarketFilterChip(if (watchlistAlertsOnly) "هشدارها: فقط واچ‌لیست" else "هشدارها: همه توکن‌ها") {
            watchlistAlertsOnly = !watchlistAlertsOnly
            getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE).edit()
                .putBoolean("watchlist_alerts_only", watchlistAlertsOnly).apply()
            renderFilteredMarketCards()
            android.widget.Toast.makeText(
                this@MainActivity,
                if (watchlistAlertsOnly) "هشدارها فقط برای واچ‌لیست ثبت می‌شوند" else "هشدارها برای همه توکن‌ها ثبت می‌شوند",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }, weightedFilterParams())
        MarketAlertType.values().forEach { type ->
            fourthRow.addView(createAlertTypeChip(type), weightedFilterParams())
        }
        controls.addView(firstRow)
        controls.addView(secondRow)
        controls.addView(thirdRow)
        controls.addView(fourthRow)
        container.addView(controls, 2)
    }

    private fun exportWatchlist() {
        if (watchedTokens.isEmpty()) {
            android.widget.Toast.makeText(this, "واچ‌لیست خالی است.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val rows = watchedTokens.sorted().map { address ->
            val scored = latestScoredPools.firstOrNull {
                it.pool.tokenAddress.equals(address, ignoreCase = true)
            }
            val pool = scored?.pool
            WatchlistExportEntry(
                address = address,
                name = pool?.name ?: "Unknown",
                symbol = pool?.symbol ?: "",
                score = scored?.score,
                priceUsd = pool?.priceUsd,
                liquidityUsd = pool?.liquidityUsd,
                volume1hUsd = pool?.volume1hUsd,
                priceChange1hPercent = pool?.priceChange1h,
                priceChange24hPercent = pool?.priceChange24h
            )
        }
        val csv = WatchlistCsvExport.build(rows)
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_SUBJECT, "DEX GEM TRADER watchlist")
            putExtra(Intent.EXTRA_TEXT, csv)
        }
        startActivity(Intent.createChooser(share, "اشتراک‌گذاری خروجی واچ‌لیست"))
    }

    private fun weightedFilterParams(): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(4)
            bottomMargin = dp(5)
        }

    private fun createMarketFilterChip(label: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            tag = when {
                label.startsWith("مرتب‌سازی") -> "market_sort_control"
                label.startsWith("حداقل امتیاز") -> "market_score_control"
                label.startsWith("نقدینگی") -> "market_liquidity_control"
                label.startsWith("حجم") -> "market_volume_control"
                label.startsWith("هشدارها") -> "market_alert_scope_control"
                else -> "market_age_control"
            }
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            gravity = android.view.Gravity.CENTER
            setPadding(dp(3), dp(9), dp(3), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.rgb(28, 35, 47))
                cornerRadius = dp(7).toFloat()
                setStroke(dp(1), Color.rgb(65, 73, 84))
            }
            isClickable = true
            setOnClickListener { action() }
        }

    private fun createAlertTypeChip(type: MarketAlertType): TextView =
        TextView(this).apply {
            tag = "alert_type_${type.name}"
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            gravity = android.view.Gravity.CENTER
            setPadding(dp(3), dp(9), dp(3), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.rgb(28, 35, 47))
                cornerRadius = dp(7).toFloat()
                setStroke(dp(1), Color.rgb(65, 73, 84))
            }
            isClickable = true
            setOnClickListener {
                if (!enabledAlertTypes.add(type)) enabledAlertTypes.remove(type)
                getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE).edit()
                    .putStringSet("enabled_alert_types", enabledAlertTypes.map { it.name }.toSet())
                    .apply()
                updateAlertTypeChip(type)
                android.widget.Toast.makeText(
                    this@MainActivity,
                    if (enabledAlertTypes.contains(type)) "این نوع هشدار فعال شد" else "این نوع هشدار غیرفعال شد",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
            updateAlertTypeChip(type)
        }

    private fun updateAlertTypeChip(type: MarketAlertType) {
        val chip = marketListContainer?.findViewWithTag<TextView>("alert_type_${type.name}") ?: return
        val label = when (type) {
            MarketAlertType.VOLUME_SURGE -> "جهش حجم"
            MarketAlertType.PRICE_DRAWDOWN -> "افت قیمت"
            MarketAlertType.LIQUIDITY_DROP -> "افت نقدینگی"
            MarketAlertType.SCORE_CHANGE -> "تغییر امتیاز"
        }
        chip.text = (if (enabledAlertTypes.contains(type)) "● " else "○ ") + label
        chip.alpha = if (enabledAlertTypes.contains(type)) 1f else 0.55f
    }

    private fun <T> nextFilterValue(current: T?, values: List<T?>): T? {
        val index = values.indexOf(current)
        return values[(index + 1).mod(values.size)]
    }

    private fun restoreMarketFilterPreferences() {
        val prefs = getSharedPreferences("dex_gem_market_filters", MODE_PRIVATE)
        marketSortOrder = runCatching {
            MarketSortOrder.valueOf(prefs.getString("sort_order", MarketSortOrder.SCORE.name) ?: MarketSortOrder.SCORE.name)
        }.getOrDefault(MarketSortOrder.SCORE)
        minScoreFilter = prefs.getInt("min_score", -1).takeIf { it in setOf(40, 60, 75) }
        fun savedDouble(key: String, allowed: Set<Double>): Double? =
            prefs.getString(key, null)?.toDoubleOrNull()?.takeIf { it.isFinite() && it in allowed }
        minLiquidityFilter = savedDouble("min_liquidity", setOf(5_000.0, 10_000.0, 25_000.0))
        minVolumeFilter = savedDouble("min_volume", setOf(1_000.0, 5_000.0, 10_000.0))
        maxAgeHoursFilter = savedDouble("max_age_hours", setOf(24.0, 72.0, 168.0))
        watchlistOnly = prefs.getBoolean("watchlist_only", false)
    }

    private fun persistMarketFilterPreferences() {
        getSharedPreferences("dex_gem_market_filters", MODE_PRIVATE).edit()
            .putString("sort_order", marketSortOrder.name)
            .putInt("min_score", minScoreFilter ?: -1)
            .putString("min_liquidity", minLiquidityFilter?.toString())
            .putString("min_volume", minVolumeFilter?.toString())
            .putString("max_age_hours", maxAgeHoursFilter?.toString())
            .putBoolean("watchlist_only", watchlistOnly)
            .apply()
    }

    private fun renderFilteredMarketCards() {
        val container = marketListContainer ?: return
        for (index in container.childCount - 1 downTo 0) {
            val child = container.getChildAt(index)
            if (child.tag != "market_watchlist_filter" &&
                child.tag != "market_filter_controls" &&
                child.tag != "market_filter_toggle" &&
                child.tag != "market_watchlist_export"
            ) {
                container.removeViewAt(index)
            }
        }
        val config = MarketFilterConfig(
            minScore = minScoreFilter,
            minLiquidityUsd = minLiquidityFilter,
            minVolume1hUsd = minVolumeFilter,
            maxAgeHours = maxAgeHoursFilter,
            sortOrder = marketSortOrder
        )
        val filtered = MarketPoolFilter.apply(latestScoredPools, config)
        filtered.forEach { addLiveMarketCard(it) }
        container.findViewWithTag<TextView>("market_sort_control")?.text =
            "مرتب‌سازی: " + when (marketSortOrder) {
                MarketSortOrder.SCORE -> "امتیاز"
                MarketSortOrder.LIQUIDITY -> "نقدینگی"
                MarketSortOrder.VOLUME -> "حجم"
                MarketSortOrder.NEWEST -> "جدیدترین"
            }
        container.findViewWithTag<TextView>("market_score_control")?.text =
            "حداقل امتیاز: ${minScoreFilter ?: "همه"}"
        container.findViewWithTag<TextView>("market_liquidity_control")?.text =
            "نقدینگی: ${minLiquidityFilter?.let { "$" + it.toLong() } ?: "همه"}"
        container.findViewWithTag<TextView>("market_volume_control")?.text =
            "حجم ۱س: ${minVolumeFilter?.let { "$" + it.toLong() } ?: "همه"}"
        container.findViewWithTag<TextView>("market_age_control")?.text =
            "سن استخر: ${maxAgeHoursFilter?.let { "≤ ${it.toInt()}ساعت" } ?: "همه"}"
        container.findViewWithTag<TextView>("market_alert_scope_control")?.text =
            if (watchlistAlertsOnly) "هشدارها: فقط واچ‌لیست" else "هشدارها: همه توکن‌ها"
        MarketAlertType.values().forEach { updateAlertTypeChip(it) }
        applyMarketWatchlistFilter()
        marketStatusView?.text =
            "نمایش ${filtered.size} از ${latestScoredPools.size} استخر؛ فیلترها فقط برای مرتب‌سازی و غربال اولیه‌اند."
        persistMarketFilterPreferences()
    }

    private fun applyMarketWatchlistFilter() {
        val container = marketListContainer ?: return
        for (index in 0 until container.childCount) {
            val child = container.getChildAt(index)
            if (child.tag == "market_watchlist_filter" ||
                child.tag == "market_filter_controls" ||
                child.tag == "market_filter_toggle" ||
                child.tag == "market_watchlist_export"
            ) continue
            val tokenAddress = child.tag as? String
            child.visibility = if (!watchlistOnly ||
                (tokenAddress != null && watchedTokens.contains(tokenAddress))) View.VISIBLE else View.GONE
        }
        container.findViewWithTag<TextView>("market_watchlist_filter")?.text =
            if (watchlistOnly) "★ نمایش واچ‌لیست (${watchedTokens.size})  |  نمایش همه" else "☆ فیلتر واچ‌لیست (${watchedTokens.size})"
        persistMarketFilterPreferences()
    }

    private fun loadMarketSnapshots(): Map<String, MarketSnapshot> {
        val raw = getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
            .getString("snapshots", null) ?: return emptyMap()
        val prefs = getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
        val savedAt = prefs.getLong("snapshot_saved_at", 0L)
        if (savedAt <= 0L || System.currentTimeMillis() - savedAt > 5 * 60_000L) return emptyMap()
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

    private fun saveMarketSnapshots(snapshots: Map<String, MarketSnapshot>) {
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
        getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
            .edit()
            .putString("snapshots", array.toString())
            .putLong("snapshot_saved_at", System.currentTimeMillis())
            .apply()
    }

    private fun loadDailyReports(): List<DailyReport> {
        val raw = getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
            .getString("daily_report_archive", "[]") ?: "[]"
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val top = item.optJSONArray("topCandidates") ?: JSONArray()
            DailyReport(
                date = item.optString("date"),
                scans = item.optInt("scans").coerceAtLeast(0),
                poolCount = item.optInt("poolCount").coerceAtLeast(0),
                scoredCount = item.optInt("scoredCount").coerceAtLeast(0),
                watchlistCount = item.optInt("watchlistCount").coerceAtLeast(0),
                alertCount = item.optInt("alertCount").coerceAtLeast(0),
                topCandidates = (0 until top.length()).map { top.optString(it) }.filter { it.isNotBlank() }.take(3),
                updatedAt = item.optLong("updatedAt").coerceAtLeast(0L)
            ).takeIf { it.date.isNotBlank() }
        }.sortedByDescending { it.date }.take(30)
    }

    private fun persistDailyReport(scoredPools: List<ScoredPool>, alerts: List<MarketAlert>, watchlistCount: Int) {
        val now = System.currentTimeMillis()
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val candidates = scoredPools.asSequence()
            .filter { it.score != null }
            .sortedByDescending { it.score ?: -1 }
            .map { "${it.pool.symbol.ifBlank { it.pool.name }}  •  ${it.score}/100" }
            .toList()
        val reports = DailyReportArchive.recordScan(
            existing = loadDailyReports(),
            date = date,
            timestamp = now,
            poolCount = scoredPools.size,
            scoredCount = scoredPools.count { it.score != null },
            watchlistCount = watchlistCount,
            alertCount = alerts.size,
            topCandidates = candidates
        )
        val array = JSONArray()
        reports.forEach { report ->
            val top = JSONArray()
            report.topCandidates.forEach(top::put)
            array.put(JSONObject()
                .put("date", report.date)
                .put("scans", report.scans)
                .put("poolCount", report.poolCount)
                .put("scoredCount", report.scoredCount)
                .put("watchlistCount", report.watchlistCount)
                .put("alertCount", report.alertCount)
                .put("topCandidates", top)
                .put("updatedAt", report.updatedAt))
        }
        getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
            .edit()
            .putString("daily_report_archive", array.toString())
            .apply()
    }

    private fun persistAndRenderAlerts(alerts: List<MarketAlert>) {
        val prefs = getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
        val history = prefs.getString("alert_history", "")
            .orEmpty().lines().filter { it.isNotBlank() }.toMutableList()
        if (alerts.isNotEmpty()) {
            val timestamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            alerts.forEach { alert ->
                history.add("$timestamp • ${alert.tokenName}: ${alert.title} — ${alert.detail}")
            }
            prefs.edit().putString("alert_history", history.takeLast(12).joinToString("\n")).apply()
        }
        val visible = history.takeLast(4).asReversed()
        homeAlertsPreviewView?.text = if (visible.isEmpty()) {
            "هنوز هشداری ثبت نشده است؛ هشدارها پس از مقایسهٔ دو اسکن معتبر ایجاد می‌شوند."
        } else visible.joinToString("\n")
    }

    private fun updateHomeDashboard(scoredPools: List<ScoredPool>, alerts: List<MarketAlert>) {
        val scored = scoredPools.filter { it.score != null }
        val top = scored.firstOrNull()
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
        homeDashboardView?.text =
            "آخرین اسکن: $timestamp\n" +
            "استخرهای دریافت‌شده: ${scoredPools.size} | نامزدهای امتیازدار: ${scored.size}\n" +
            "توکن‌های واچ‌لیست: ${watchedTokens.size} | هشدارهای تازه: ${alerts.size}\n" +
            "برترین امتیاز فعلی: ${top?.let { it.pool.name + " — " + it.score + "/100" } ?: "نامشخص"}\n" +
            "وضعیت خرید: NOT VERIFIED — BLOCK BUY"
        homeScannerStatusView?.text =
            "● اسکن زنده بازار فعال است\n" +
            "آخرین دریافت: $timestamp\n" +
            "منبع داده: GeckoTerminal و DexScreener\n" +
            "نامزدهای قابل بررسی: ${scored.size} از ${scoredPools.size} استخر\n" +
            "رتبه نخست فعلی: ${top?.let { it.pool.name + " (" + it.pool.symbol + ") — " + it.score + "/100" } ?: "هنوز مشخص نیست"}\n" +
            "این رتبه‌بندی فقط غربال اولیه بازار است؛ تأیید رشد پایدار یا امنیت نیست."
    }

    private fun showPoolMessage(message: String) {
        val container = poolListContainer ?: return
        container.removeAllViews()

        val view = TextView(this).apply {
            text = message
            setTextColor(Color.rgb(112, 124, 134))
            textSize = 13f
            setPadding(dp(12), dp(14), dp(12), dp(14))
        }

        container.addView(
            view,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun addPoolCard(pool: JSONObject) {
        val container = poolListContainer ?: return

        val name = pool.optString("name", "Unknown")
        val reserve = pool.optDouble("reserve_usd", 0.0)
        val created = pool.optString("created_at")
            .takeIf { it.isNotBlank() && it != "null" }
            ?: pool.optString("first_seen", "نامشخص")

        val card = MaterialCardView(this).apply {
            radius = dp(8).toFloat()
            cardElevation = dp(1).toFloat()
            setCardBackgroundColor(Color.rgb(17, 27, 41))
            strokeWidth = dp(1)
            setStrokeColor(Color.rgb(43, 59, 77))
            useCompatPadding = true
            setContentPadding(dp(16), dp(15), dp(16), dp(15))
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val title = TextView(this).apply {
            text = name
            setTextColor(Color.rgb(245, 242, 234))
            textSize = 17f
            setTypeface(null, Typeface.BOLD)
        }

        val liquidity = TextView(this).apply {
            text = "نقدینگی: ${formatUsd(reserve)}"
            setTextColor(Color.rgb(143, 216, 192))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(10), 0, dp(7))
        }

        val date = TextView(this).apply {
            text = "زمان ایجاد: $created"
            setTextColor(Color.rgb(156, 170, 187))
            textSize = 12f
        }

        content.addView(title)
        content.addView(liquidity)
        content.addView(date)

        card.addView(
            content,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(12)

        container.addView(card, params)
    }
    private fun renderPools(data: JSONObject) {
        val container = poolListContainer ?: return
        container.removeAllViews()

        val pools: JSONArray = data.optJSONArray("pools") ?: JSONArray()
        poolView?.text = pools.length().toString()

        if (pools.length() == 0) {
            showPoolMessage("هیچ استخری در فهرست ذخیره‌شده وجود ندارد.")
            return
        }

        for (i in 0 until pools.length()) {
            val pool = pools.optJSONObject(i) ?: continue
            addPoolCard(pool)
        }

        scannerView?.text =
            "فهرست استخرهای ذخیره‌شده دریافت شد. این موارد داده‌های قبلی دیتابیس هستند و اسکن زنده محسوب نمی‌شوند."
    }

    private fun addMarketCard(pool: JSONObject) {
        val container = marketListContainer ?: return

        val name = pool.optString("name", "Unknown")
        val dex = pool.optString("dex_id", "unknown")
        val mint = pool.optString("base_mint", "").trim()
        val liquidity = pool.optDouble("liquidity_usd", 0.0)
        val volume = pool.optDouble("volume_1h_usd", 0.0)
        val buyers = pool.optInt("buyers_1h", 0)
        val sellers = pool.optInt("sellers_1h", 0)
        val score = pool.optInt("market_score", 0)
        val age = pool.optDouble("age_hours", -1.0)

        val card = MaterialCardView(this).apply {
            radius = dp(8).toFloat()
            cardElevation = dp(1).toFloat()
            setCardBackgroundColor(Color.rgb(17, 27, 41))
            strokeWidth = dp(1)
            setStrokeColor(Color.rgb(43, 59, 77))
            useCompatPadding = true
            setContentPadding(dp(16), dp(15), dp(16), dp(15))
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val title = TextView(this).apply {
            text = name
            setTextColor(Color.rgb(245, 242, 234))
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
        }

        val dexView = TextView(this).apply {
            text = "صرافی: $dex"
            setTextColor(Color.rgb(156, 170, 187))
            textSize = 12f
            setPadding(0, dp(6), 0, dp(10))
        }

        val mintView = TextView(this).apply {
            text = if (mint.isNotEmpty()) {
                "Mint: $mint\nبرای کپی آدرس، لمس کن"
            } else {
                "Mint: نامشخص"
            }
            setTextColor(Color.rgb(143, 216, 192))
            textSize = 11f
            setTextIsSelectable(false)
            setPadding(dp(10), dp(9), dp(10), dp(9))
            background = GradientDrawable().apply {
                setColor(Color.rgb(27, 39, 54))
                cornerRadius = dp(10).toFloat()
            }

            if (mint.isNotEmpty()) {
                setOnClickListener {
                    val clipboard = getSystemService(
                        android.content.Context.CLIPBOARD_SERVICE
                    ) as android.content.ClipboardManager

                    clipboard.setPrimaryClip(
                        android.content.ClipData.newPlainText("Mint", mint)
                    )

                    android.widget.Toast.makeText(
                        this@MainActivity,
                        "آدرس Mint کپی شد",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        val scoreView = TextView(this).apply {
            text = "امتیاز بازار: $score / 100"
            setTextColor(Color.rgb(143, 216, 192))
            textSize = 16f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(12), 0, dp(5))
        }

        val stats = TextView(this).apply {
            text = "نقدینگی: ${formatUsd(liquidity)}\n" +
                "حجم یک‌ساعته: ${formatUsd(volume)}\n" +
                "خریداران: $buyers    |    فروشندگان: $sellers"
            setTextColor(Color.rgb(207, 216, 226))
            textSize = 13f
            setLineSpacing(dp(5).toFloat(), 1f)
            setPadding(0, dp(7), 0, dp(9))
        }

        val ageView = TextView(this).apply {
            text = if (age >= 0) {
                String.format(Locale.US, "سن استخر: %.2f ساعت", age)
            } else {
                "سن استخر: نامشخص"
            }
            setTextColor(Color.rgb(156, 170, 187))
            textSize = 12f
        }

        content.addView(title)
        content.addView(dexView)
        content.addView(mintView)
        content.addView(scoreView)
        content.addView(stats)
        content.addView(ageView)

        card.tag = mint
        addWatchlistControl(mint, content)
        card.addView(content)

        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(12)

        container.addView(card, params)
    }
    private fun addLiveMarketCard(scored: ScoredPool) {
        val pool = scored.pool
        val container = marketListContainer ?: return
        val card = MaterialCardView(this).apply {
            tag = pool.tokenAddress
            setCardBackgroundColor(Color.rgb(17, 23, 34))
            radius = dp(8).toFloat()
            cardElevation = dp(1).toFloat()
            useCompatPadding = true
            setContentPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val scoreText = scored.score?.let { "${it}/100" } ?: "نامشخص"
        val summary = TextView(this).apply {
            text = "${pool.name} (${pool.symbol})\nامتیاز بازار: $scoreText  •  نقدینگی: ${pool.liquidityUsd?.let { formatUsd(it) } ?: "نامشخص"}\nحجم ۱ساعته: ${pool.volume1hUsd?.let { formatUsd(it) } ?: "نامشخص"}"
            setTextColor(Color.WHITE)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            maxLines = 3
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        content.addView(summary)
        addWatchlistControl(pool.tokenAddress, content)

        val safetyView = TextView(this).apply {
            text = "امنیت: NOT VERIFIED — BLOCK BUY"
            setTextColor(Color.rgb(255, 190, 90))
            textSize = 11f
            setPadding(0, dp(4), 0, dp(2))
        }
        content.addView(safetyView)
        securityStatusViews.getOrPut(pool.tokenAddress) { mutableListOf() }.add(safetyView)

        val toggle = TextView(this).apply {
            text = "جزئیات بازار و امنیت  ▾"
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(7), 0, dp(3))
            isClickable = true
            isFocusable = true
        }
        val detailsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(5), 0, 0)
        }
        val priceChange = pool.priceChange1h?.let { String.format(Locale.US, "%.2f%%", it) } ?: "نامشخص"
        val details = TextView(this).apply {
            text = "شبکه: Solana  •  DEX: ${pool.dex}\nقیمت: ${pool.priceUsd?.let { formatUsd(it) } ?: "نامشخص"}\nتغییر قیمت ۱ساعته: $priceChange\nکامل بودن داده‌ها: ${scored.completeness}%\nآدرس توکن: ${pool.tokenAddress}"
            setTextColor(Color.rgb(220, 225, 232))
            textSize = 11f
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        detailsPanel.addView(details)
        detailsPanel.addView(positionActionButton("کپی آدرس توکن") {
            val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Solana token address", pool.tokenAddress))
            android.widget.Toast.makeText(this, "آدرس توکن کپی شد", android.widget.Toast.LENGTH_SHORT).show()
        }.apply {
            textSize = 11f
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        addSecurityRetryControl(pool.tokenAddress, detailsPanel)
        addSecurityReportControl(pool.tokenAddress, detailsPanel)
        toggle.setOnClickListener {
            val show = detailsPanel.visibility != View.VISIBLE
            detailsPanel.visibility = if (show) View.VISIBLE else View.GONE
            toggle.text = if (show) "بستن جزئیات  ▴" else "جزئیات بازار و امنیت  ▾"
        }
        content.addView(toggle)
        content.addView(detailsPanel)
        card.addView(content)
        container.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
    }

    private fun updateSecurityStatus(assessment: TokenSecurityAssessment) {
        val highTopHolder = assessment.topHolderPercent?.let { it >= 20.0 } == true
        val highTopTen = assessment.topTenHolderPercent?.let { it >= 50.0 } == true
        val hasConcentrationWarning = highTopHolder || highTopTen
        val details = mutableListOf<String>()

        details.add(
            if (assessment.status.startsWith("PARTIAL")) {
                "دریافت GoPlus موفق؛ بررسی اولیه ناقص است و خرید همچنان مسدود است."
            } else {
                "دریافت GoPlus موفق، اما داده‌های امنیتی برای ارزیابی کامل کافی نیست؛ خرید مسدود است."
            }
        )
        fun authorityState(value: Boolean?): String = when (value) {
            true -> "فعال / ریسک موجود"
            false -> "غیرفعال طبق داده دریافتی"
            null -> "نامشخص؛ داده معتبر دریافت نشد"
        }
        details.add("اختیار Mint: " + authorityState(assessment.mintable))
        details.add("اختیار Freeze: " + authorityState(assessment.freezable))
        details.add("اختیار بستن حساب توکن: " + authorityState(assessment.closable))
        details.add("قابلیت انتقال محدود: " + authorityState(assessment.nonTransferable))
        details.add("قابلیت تغییر Metadata: " + authorityState(assessment.metadataMutable))
        details.add("اختیار تغییر موجودی: " + authorityState(assessment.balanceMutable))
        details.add("وضعیت پیش‌فرض حساب: " + (assessment.defaultAccountState ?: "نامشخص"))
        details.add("وضعیت کارمزد انتقال: " + authorityState(assessment.transferFeePresent))
        details.add("قابلیت ارتقای کارمزد انتقال: " + authorityState(assessment.transferFeeUpgradable))
        details.add("وجود Transfer Hook: " + authorityState(assessment.transferHookPresent))
        details.add("قابلیت ارتقای Transfer Hook: " + authorityState(assessment.transferHookUpgradable))
        details.add("قابلیت ارتقای وضعیت پیش‌فرض حساب: " + authorityState(assessment.defaultAccountStateUpgradable))
        details.add("تعداد هولدرها: " + (assessment.holderCount?.toString() ?: "نامشخص"))

        val topHolderText = assessment.topHolderPercent?.let {
            String.format(Locale.US, "%.2f%%", it)
        } ?: "نامشخص"
        val topTenText = assessment.topTenHolderPercent?.let {
            String.format(Locale.US, "%.2f%%", it)
        } ?: "نامشخص"

        details.add(
            (if (highTopHolder) "⚠ تمرکز هولدر اول: " else "سهم هولدر اول: ") +
                topHolderText + if (highTopHolder) " — بالاتر از حد احتیاطی ۲۰٪" else ""
        )
        details.add(
            (if (highTopTen) "⚠ تمرکز ۱۰ هولدر اول: " else "سهم ۱۰ هولدر اول: ") +
                topTenText + if (highTopTen) " — بالاتر از حد احتیاطی ۵۰٪" else ""
        )

        val translations = listOf(
            "Top holder concentration is high (20% or more) — manual review required" to "تمرکز مالکیت هولدر اول بالاست؛ بررسی دستی لازم است.",
            "Top-ten holder concentration is high (50% or more) — manual review required" to "تمرکز مالکیت ۱۰ هولدر اول بالاست؛ بررسی دستی لازم است.",
            "Mint authority risk" to "اختیار ایجاد توکن فعال است؛ ریسک افزایش عرضه.",
            "Freeze authority risk" to "اختیار مسدودسازی توکن فعال است.",
            "Token account closable risk" to "امکان بستن حساب توکن گزارش شده است.",
            "Token is non-transferable" to "انتقال این توکن محدود یا غیرفعال است.",
            "Metadata can be changed — review required" to "اطلاعات توکن قابل تغییر است؛ بررسی دستی لازم است.",
            "Default token account state is frozen" to "وضعیت پیش‌فرض حساب توکن منجمد گزارش شده است.",
            "Balance mutable authority is enabled" to "اختیار تغییر موجودی فعال گزارش شده است.",
            "Default account state can be upgraded" to "وضعیت پیش‌فرض حساب قابل تغییر است.",
            "Transfer fee configuration reported — inspect details" to "کارمزد انتقال گزارش شده؛ جزئیات باید بررسی شود.",
            "Transfer fee configuration can be upgraded" to "تنظیمات کارمزد انتقال قابل تغییر است.",
            "Transfer hook present — behavior requires inspection" to "کد/قابلیت جانبی انتقال وجود دارد؛ رفتار آن باید بررسی شود.",
            "Transfer hook can be upgraded" to "قابلیت جانبی انتقال قابل ارتقا است.",
            "Mint status unavailable" to "وضعیت اختیار ایجاد توکن در دسترس نیست.",
            "Freeze status unavailable" to "وضعیت اختیار مسدودسازی در دسترس نیست.",
            "Closable status unavailable" to "وضعیت امکان بستن حساب در دسترس نیست.",
            "Transfer status unavailable" to "وضعیت قابلیت انتقال در دسترس نیست.",
            "Default account state unavailable" to "وضعیت پیش‌فرض حساب در دسترس نیست.",
            "Balance mutable authority unavailable" to "وضعیت اختیار تغییر موجودی در دسترس نیست.",
            "Valid holder count unavailable" to "تعداد معتبر هولدرها دریافت نشد.",
            "Holder distribution unavailable" to "اطلاعات توزیع هولدرها دریافت نشد.",
            "Top-ten holder concentration unavailable" to "اطلاعات سهم ۱۰ هولدر اول کامل نیست.",
            "Transfer fee details unavailable" to "جزئیات کارمزد انتقال در دسترس نیست."
        )
        val translatedReasons = assessment.reasons.map { reason ->
            translations.firstOrNull { it.first == reason }?.second ?: "نیازمند بررسی: $reason"
        }
        if (translatedReasons.isNotEmpty()) {
            details.add("موارد هشدار / اطلاعات ناقص:")
            details.addAll(translatedReasons)
        }

        details.add("خرید: کاملاً مسدود است؛ این بررسی اولیه تأیید امنیت یا توصیه خرید نیست.")
        val message = details.joinToString("\n")
        securityStatusViews[assessment.tokenAddress]?.forEach { view ->
            view.text = if (assessment.status.startsWith("PARTIAL")) {
                "وضعیت: PARTIAL CHECK ONLY — BUY BLOCKED\nبررسی ناقص؛ گزارش را مشاهده کنید."
            } else {
                "وضعیت: NOT VERIFIED — BLOCK BUY\nگزارش امنیتی کامل نیست؛ جزئیات را مشاهده کنید."
            }
            view.setTextColor(
                if (hasConcentrationWarning) Color.rgb(255, 120, 100)
                else Color.rgb(255, 190, 90)
            )
        }
        securityReportViews[assessment.tokenAddress]?.forEach { report ->
            report.text = message
        }
        securityRetryViews[assessment.tokenAddress]?.forEach {
            it.visibility = View.GONE
            it.isEnabled = true
        }
        updateCandidateTier(assessment.tokenAddress, assessment)
    }

    private fun addSecurityReportControl(tokenAddress: String, container: LinearLayout) {
        val toggle = TextView(this).apply {
            text = "مشاهده گزارش امنیتی"
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(4))
            isClickable = true
        }
        val report = TextView(this).apply {
            text = "گزارش هنوز دریافت نشده است. وضعیت فعلی: NOT VERIFIED — BLOCK BUY\nخرید مسدود است."
            setTextColor(Color.rgb(220, 220, 220))
            textSize = 12f
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(27, 34, 45))
                cornerRadius = dp(8).toFloat()
            }
            visibility = View.GONE
        }
        toggle.setOnClickListener {
            val show = report.visibility != View.VISIBLE
            report.visibility = if (show) View.VISIBLE else View.GONE
            toggle.text = if (show) "بستن گزارش امنیتی" else "مشاهده گزارش امنیتی"
        }
        container.addView(toggle)
        container.addView(report)
        securityReportViews.getOrPut(tokenAddress) { mutableListOf() }.add(report)
    }

    private fun addSecurityRetryControl(tokenAddress: String, container: LinearLayout) {
        val retry = TextView(this).apply {
            text = "تلاش مجدد بررسی امنیتی"
            setTextColor(Color.rgb(214, 173, 85))
            textSize = 12f
            setPadding(0, dp(8), 0, dp(4))
            visibility = View.GONE
            isClickable = true
            setOnClickListener {
                requestSecurityAssessment(tokenAddress, marketGeneration.get())
            }
        }
        container.addView(retry)
        securityRetryViews.getOrPut(tokenAddress) { mutableListOf() }.add(retry)
    }

    private fun requestSecurityAssessment(tokenAddress: String, generation: Int) {
        if (!securityChecksInProgress.add(tokenAddress)) return
        postUi {
            securityStatusViews[tokenAddress]?.forEach {
                it.text = "GoPlus: در حال بررسی مجدد...\nNOT VERIFIED — BLOCK BUY"
            }
            securityRetryViews[tokenAddress]?.forEach {
                it.text = "در حال تلاش..."
                it.isEnabled = false
                it.visibility = View.VISIBLE
            }
        }
        executor.execute {
            try {
                val assessment = goPlusSecurityService.fetchAssessment(tokenAddress)
                if (generation == marketGeneration.get()) {
                    postUi {
                        if (generation == marketGeneration.get()) updateSecurityStatus(assessment)
                    }
                }
            } catch (e: Exception) {
                if (generation == marketGeneration.get()) {
                    val reason = e.message?.take(160) ?: e.javaClass.simpleName
                    postUi {
                        if (generation == marketGeneration.get()) {
                            securityStatusViews[tokenAddress]?.forEach {
                                it.text = "GoPlus: دریافت ناموفق\nعلت: $reason\nNOT VERIFIED — BLOCK BUY"
                                it.setTextColor(Color.rgb(255, 120, 100))
                            }
                            securityRetryViews[tokenAddress]?.forEach {
                                it.text = "تلاش مجدد بررسی امنیتی"
                                it.isEnabled = true
                                it.visibility = View.VISIBLE
                            }
                            candidateTierViews[tokenAddress]?.forEach {
                                it.text = "سطح ۲ — نیازمند احتیاط\nدریافت اطلاعات امنیتی ناموفق بود؛ وضعیت تأییدنشده است.\nخرید همچنان مسدود است."
                                it.setTextColor(Color.rgb(255, 190, 90))
                            }
                        }
                    }
                }
            } finally {
                securityChecksInProgress.remove(tokenAddress)
            }
        }
    }

    private fun updateCandidateTier(
        tokenAddress: String,
        assessment: TokenSecurityAssessment? = null
    ) {
        val scored = scoredPoolsByToken[tokenAddress] ?: return
        val tier = CandidateTierClassifier.classify(
            scored.score,
            scored.completeness,
            assessment
        )
        candidateTierViews[tokenAddress]?.forEach { view ->
            view.text = tier.title + "\n" + tier.explanation +
                "\nاین دسته‌بندی توصیه خرید نیست."
            view.setTextColor(
                when (tier) {
                    CandidateTier.REVIEW -> Color.rgb(80, 190, 145)
                    CandidateTier.CAUTION -> Color.rgb(255, 190, 90)
                    CandidateTier.HIGH_RISK -> Color.rgb(255, 120, 100)
                }
            )
        }
    }


    private fun addLivePoolCard(scored: ScoredPool) {
        val pool = scored.pool
        val container = poolListContainer ?: return
        val card = MaterialCardView(this).apply {
            radius = dp(8).toFloat()
            cardElevation = dp(2).toFloat()
            setCardBackgroundColor(Color.rgb(17, 23, 34))
            useCompatPadding = true
            setContentPadding(dp(14), dp(14), dp(14), dp(14))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val details = TextView(this).apply {
            text = pool.name + " (" + pool.symbol + ")\n" +
                "DEX: " + pool.dex + "\n" +
                "آدرس توکن: " + pool.tokenAddress + "\n" +
                "نقدینگی: " + (pool.liquidityUsd?.let { formatUsd(it) } ?: "نامشخص") + "\n" +
                "حجم یک‌ساعته: " + (pool.volume1hUsd?.let { formatUsd(it) } ?: "نامشخص") + "\n" +
                "سن استخر: " + pool.createdAt
            setTextColor(Color.rgb(245, 242, 234))
            textSize = 13f
            setLineSpacing(dp(4).toFloat(), 1f)
        }
        content.addView(details)
        val security = TextView(this).apply {
            text = "وضعیت امنیتی: NOT VERIFIED — BLOCK BUY"
            setTextColor(Color.rgb(255, 190, 90))
            textSize = 12f
            setPadding(0, dp(10), 0, 0)
        }
        content.addView(security)
        card.addView(content)
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.bottomMargin = dp(12)
        container.addView(card, params)
    }

    private fun renderSignals(scoredPools: List<ScoredPool>) {
        val container = signalListContainer ?: return
        container.removeAllViews()
        candidateTierViews.clear()
        scoredPoolsByToken.clear()
        securityStatusViews.clear()
        securityRetryViews.clear()
        securityReportViews.clear()

        val candidates = scoredPools.filter { it.score != null }.take(10)
        lastCandidateCount = candidates.size
        signalsView?.text = candidates.size.toString()
        signalStatusView?.text = "نامزدهای دارای امتیاز: ${candidates.size} از ${scoredPools.size} استخر"
        homeSignalsPreviewView?.text = if (candidates.isEmpty()) {
            "فعلاً نامزد دارای داده کافی برای امتیازدهی پیدا نشد."
        } else {
            "${candidates.size} نامزد بررسی بازار؛ این موارد سیگنال خرید نیستند."
        }

        if (candidates.isEmpty()) {
            val empty = TextView(this).apply {
                text = "در اسکن فعلی هیچ استخری حداقل شرایط داده و نقدینگی لازم برای امتیازدهی را نداشت. برای جزئیات، بخش بازار را بررسی کنید."
                setTextColor(Color.rgb(184, 179, 167))
                textSize = 13f
                setPadding(dp(16), dp(16), dp(16), dp(16))
                setBackgroundColor(Color.rgb(17, 23, 34))
            }
            container.addView(empty)
            return
        }

        for (scored in candidates) {
            val pool = scored.pool
            val card = MaterialCardView(this).apply {
                radius = dp(8).toFloat()
                cardElevation = dp(1).toFloat()
                setCardBackgroundColor(Color.rgb(17, 23, 34))
                useCompatPadding = true
                setContentPadding(dp(12), dp(11), dp(12), dp(11))
            }
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }

            val score = scored.score ?: 0
            val header = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            val summary = TextView(this).apply {
                text = "${pool.name} (${pool.symbol})"
                setTextColor(Color.rgb(245, 242, 234))
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
            header.addView(summary, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val scoreBadge = TextView(this).apply {
                text = "$score / 100"
                setTextColor(Color.rgb(17, 23, 34))
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                gravity = android.view.Gravity.CENTER
                setPadding(dp(10), dp(6), dp(10), dp(6))
                background = GradientDrawable().apply {
                    setColor(Color.rgb(214, 173, 85))
                    cornerRadius = dp(7).toFloat()
                }
                contentDescription = "امتیاز بازار $score از ۱۰۰"
            }
            header.addView(scoreBadge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginStart = dp(8)
            })
            content.addView(header)

            val scoreBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 100
                progress = score
                progressTintList = android.content.res.ColorStateList.valueOf(Color.rgb(214, 173, 85))
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.rgb(55, 65, 81))
                contentDescription = "نوار امتیاز بازار"
            }
            content.addView(scoreBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply {
                topMargin = dp(9)
                bottomMargin = dp(9)
            })

            val metricRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            fun addSignalMetric(label: String, value: String, valueColor: Int = Color.rgb(220, 225, 232)) {
                val cell = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(7), dp(7), dp(7), dp(7))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(25, 34, 48))
                        cornerRadius = dp(6).toFloat()
                    }
                }
                cell.addView(TextView(this).apply {
                    text = label
                    setTextColor(Color.rgb(142, 155, 173))
                    textSize = 9f
                })
                cell.addView(TextView(this).apply {
                    text = value
                    setTextColor(valueColor)
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                metricRow.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(4)
                })
            }
            val priceChange = pool.priceChange1h
            val priceText = priceChange?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "نامشخص"
            val priceColor = when {
                priceChange == null -> Color.rgb(142, 155, 173)
                priceChange > 0.0 -> Color.rgb(119, 221, 176)
                priceChange < 0.0 -> Color.rgb(255, 130, 130)
                else -> Color.rgb(220, 225, 232)
            }
            addSignalMetric("تغییر ۱س", priceText, priceColor)
            addSignalMetric("نقدینگی", pool.liquidityUsd?.let { formatUsd(it) } ?: "نامشخص")
            addSignalMetric("حجم ۱س", pool.volume1hUsd?.let { formatUsd(it) } ?: "نامشخص")
            content.addView(metricRow)

            val safetyLabel = TextView(this).apply {
                text = "امنیت: تأییدنشده  •  خرید مسدود"
                setTextColor(Color.rgb(255, 190, 90))
                textSize = 11f
                setPadding(0, dp(5), 0, dp(2))
            }
            content.addView(safetyLabel)
            addWatchlistControl(pool.tokenAddress, content)
            scoredPoolsByToken[pool.tokenAddress] = scored

            val expand = TextView(this).apply {
                text = "نمایش جزئیات بازار و بررسی امنیت  ▾"
                setTextColor(Color.rgb(214, 173, 85))
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(8), 0, dp(4))
                isClickable = true
                isFocusable = true
            }
            val detailsPanel = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                visibility = View.GONE
                setPadding(0, dp(6), 0, 0)
            }

            val details = TextView(this).apply {
                val priceChange = pool.priceChange1h?.let {
                    String.format(Locale.US, "%.2f%%", it)
                } ?: "نامشخص"
                val traders = pool.uniqueTraders1h?.toString() ?: "نامشخص"
                val buyers = pool.buyers1h?.toString() ?: "نامشخص"
                val sellers = pool.sellers1h?.toString() ?: "نامشخص"
                text = "وضعیت: نامزد بررسی بازار — نه سیگنال خرید\n" +
                    "امتیاز حرکت بازار: ${scored.score ?: 0} / 100\n" +
                    "کامل بودن داده‌های بازار: ${scored.completeness}%\n" +
                    "تغییر قیمت یک‌ساعته: $priceChange\n" +
                    "معامله‌گران یکتا: $traders | خریدار: $buyers | فروشنده: $sellers\n" +
                    "DEX: ${pool.dex}\n" +
                    "آدرس توکن: ${pool.tokenAddress}"
                setTextColor(Color.rgb(220, 225, 232))
                textSize = 12f
                setLineSpacing(dp(4).toFloat(), 1f)
            }
            detailsPanel.addView(details)

            val detailSectionTitle = TextView(this).apply {
                text = "نمای دقیق بازار"
                setTextColor(Color.rgb(214, 173, 85))
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(12), 0, dp(7))
            }
            detailsPanel.addView(detailSectionTitle)

            val detailMetrics = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
            }
            fun addDetailMetric(label: String, value: String) {
                val metric = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(25, 34, 48))
                        cornerRadius = dp(7).toFloat()
                        setStroke(dp(1), Color.rgb(48, 59, 76))
                    }
                }
                metric.addView(TextView(this).apply {
                    text = label
                    setTextColor(Color.rgb(142, 155, 173))
                    textSize = 10f
                })
                metric.addView(TextView(this).apply {
                    text = value
                    setTextColor(Color.rgb(245, 242, 234))
                    textSize = 12f
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                detailMetrics.addView(metric, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(5)
                })
            }
            addDetailMetric("قیمت توکن", pool.priceUsd?.let { formatUsd(it) } ?: "نامشخص")
            addDetailMetric("خریداران ۱س", pool.buyers1h?.toString() ?: "نامشخص")
            addDetailMetric("فروشندگان ۱س", pool.sellers1h?.toString() ?: "نامشخص")
            detailsPanel.addView(detailMetrics)

            val explorerActions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                setPadding(0, dp(9), 0, dp(2))
            }
            fun createDetailAction(label: String, action: () -> Unit): TextView =
                TextView(this).apply {
                    text = label
                    gravity = android.view.Gravity.CENTER
                    setTextColor(Color.rgb(214, 173, 85))
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(10), dp(9), dp(10), dp(9))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(25, 34, 48))
                        cornerRadius = dp(7).toFloat()
                        setStroke(dp(1), Color.rgb(90, 75, 48))
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { action() }
                }
            explorerActions.addView(createDetailAction("کپی آدرس توکن") {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Solana token address", pool.tokenAddress))
                android.widget.Toast.makeText(this, "آدرس توکن کپی شد.", android.widget.Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(5)
            })
            explorerActions.addView(createDetailAction("مشاهده در Solscan") {
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://solscan.io/token/${pool.tokenAddress}")))
                }.onFailure {
                    android.widget.Toast.makeText(this, "مرورگر در دسترس نیست.", android.widget.Toast.LENGTH_SHORT).show()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            detailsPanel.addView(explorerActions)

            val tierView = TextView(this).apply {
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                setPadding(0, dp(8), 0, dp(4))
            }
            detailsPanel.addView(tierView)
            candidateTierViews.getOrPut(pool.tokenAddress) { mutableListOf() }.add(tierView)
            updateCandidateTier(pool.tokenAddress)

            val security = TextView(this).apply {
                text = "GoPlus: در انتظار بررسی\nNOT VERIFIED — BLOCK BUY"
                setTextColor(Color.rgb(255, 190, 90))
                textSize = 12f
                setPadding(0, dp(8), 0, 0)
            }
            detailsPanel.addView(security)
            addSecurityRetryControl(pool.tokenAddress, detailsPanel)
            addSecurityReportControl(pool.tokenAddress, detailsPanel)
            securityStatusViews.getOrPut(pool.tokenAddress) { mutableListOf() }.add(security)

            expand.setOnClickListener {
                val show = detailsPanel.visibility != View.VISIBLE
                detailsPanel.visibility = if (show) View.VISIBLE else View.GONE
                expand.text = if (show) "بستن جزئیات  ▴" else "نمایش جزئیات بازار و بررسی امنیت  ▾"
            }
            content.addView(expand)
            content.addView(detailsPanel)
            card.addView(content)

            val params = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            params.bottomMargin = dp(8)
            container.addView(card, params)
        }
    }

    private fun renderMarket(data: JSONObject) {
        val container = marketListContainer ?: return
        container.removeAllViews()
        addMarketWatchlistFilter()

        val pools = data.optJSONArray("pools") ?: JSONArray()

        if (pools.length() == 0) {
            marketStatusView?.text = "داده‌ای برای نمایش دریافت نشد."
            return
        }

        for (i in 0 until pools.length()) {
            val pool = pools.optJSONObject(i) ?: continue
            addMarketCard(pool)
        }

        val source = data.optString("source", "نامشخص")
        val fetchedAt = data.optString("fetched_at", "نامشخص")
        val invalid = data.optInt("invalid_count", 0)

        marketStatusView?.text =
            "دریافت موفق؛ ${pools.length()} استخر بازار"

        marketMetaView?.text =
            "منبع: $source\nزمان دریافت: $fetchedAt\nرکوردهای نامعتبر: $invalid\nامتیازها فقط معیار مقدماتی بازار هستند و سیگنال خرید یا تأیید امنیت نیستند."
    }

    private fun savedMarketFreshnessText(): String {
        val lastSuccess = getSharedPreferences("dex_gem_market_state", MODE_PRIVATE)
            .getLong("last_success_at", 0L)
        val state = MarketDataFreshness.classify(lastSuccess, System.currentTimeMillis())
        val receivedAt = if (lastSuccess > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(lastSuccess))
        } else {
            "ثبت نشده"
        }
        return "تازگی آخرین داده موفق: ${state.label}\nزمان آخرین دریافت موفق: $receivedAt"
    }

    private fun renderSavedMarketFreshness() {
        marketMetaView?.text = savedMarketFreshnessText()
    }

    private fun showMarketError(reason: String) {
        marketListContainer?.removeAllViews()
        showPoolMessage("دریافت داده زنده استخرها ناموفق بود؛ دوباره تلاش کنید.")
        marketStatusView?.text = "دریافت بازار ناموفق بود؛ اتصال اینترنت را بررسی کنید."
        marketMetaView?.text =
            "جزئیات خطا: " + reason.replace(Regex("[\\r\\n\\t]+"), " ").take(240) +
            "\nاطلاعات قبلی به‌عنوان داده زنده نمایش داده نمی‌شوند.\n" + savedMarketFreshnessText()
        statusView?.text = "اتصال به منبع داده زنده برقرار نشد"
        homeScannerStatusView?.text =
            "● دریافت تازه ناموفق بود\n" +
            "داده‌های قبلی به‌عنوان اطلاعات زنده نمایش داده نمی‌شوند. اتصال اینترنت را بررسی و دوباره اسکن کنید."
    }

    private fun postUi(action: () -> Unit) {
        mainHandler.post {
            if (_binding != null && !isFinishing && !isDestroyed) {
                action()
            }
        }
    }

    private fun refreshMarketOnly() {
        if (!marketLoading.compareAndSet(false, true)) return
        val generation = marketGeneration.incrementAndGet()

        marketRefreshView?.text = "در حال دریافت..."
        signalRefreshView?.text = "در حال دریافت..."
        marketStatusView?.text = "در حال دریافت اطلاعات از GeckoTerminal..."
        marketMetaView?.text = ""

        val watchedTokenSnapshot = watchedTokens.toSet()
        val alertsForWatchlistOnly = watchlistAlertsOnly
        val enabledAlertTypesSnapshot = enabledAlertTypes.toSet()
        executor.execute {
            var success = false
            try {
                val sourceBatches = mutableListOf<MarketSourceBatch>()

                // GeckoTerminal supplies newly created Solana pools.
                try {
                    val endpoint =
                        "https://api.geckoterminal.com/api/v2/networks/solana/new_pools" +
                            "?include=base_token,quote_token,dex"
                    val json = DexMarketService().getJson(endpoint)
                    sourceBatches.add(
                        MarketSourceBatch("GeckoTerminal", DexPoolParser().parse(json))
                    )
                } catch (e: Exception) {
                    sourceBatches.add(
                        MarketSourceBatch(
                            "GeckoTerminal",
                            emptyList(),
                            e.message ?: e.javaClass.simpleName
                        )
                    )
                }

                // DEX Screener is independent; its failure must not discard GeckoTerminal data.
                try {
                    sourceBatches.add(
                        MarketSourceBatch(
                            "DEX Screener",
                            DexScreenerService().fetchSolanaPools(maxTokens = 30)
                        )
                    )
                } catch (e: Exception) {
                    sourceBatches.add(
                        MarketSourceBatch(
                            "DEX Screener",
                            emptyList(),
                            e.message ?: e.javaClass.simpleName
                        )
                    )
                }

                // Preserve GeckoTerminal priority for duplicate pool records.
                val mergedSources = MarketSourceMerger.merge(sourceBatches)
                val pools = mergedSources.pools
                val successfulSources = mergedSources.successfulSources
                val failedSources = mergedSources.failedSources
                val geckoPoolCount = mergedSources.sourcePoolCounts["GeckoTerminal"] ?: 0
                val dexScreenerPoolCount = mergedSources.sourcePoolCounts["DEX Screener"] ?: 0
                if (pools.isEmpty()) {
                    throw IllegalStateException(
                        "No market pools returned by any source: " +
                            failedSources.joinToString(" | ")
                                .ifBlank { "Both sources returned no usable pools." }
                    )
                }

                val scoredPools = DexMomentumScorer().scoreAll(pools)
                val previousSnapshots = loadMarketSnapshots()
                val evaluatedAlerts = MarketAlertEngine.evaluate(previousSnapshots, scoredPools)
                val scopedAlerts = MarketAlertScopeFilter.filter(
                    evaluatedAlerts,
                    watchedTokenSnapshot,
                    alertsForWatchlistOnly
                )
                val marketAlerts = MarketAlertTypeFilter.filter(scopedAlerts, enabledAlertTypesSnapshot)
                saveMarketSnapshots(MarketAlertEngine.snapshot(scoredPools))
                persistDailyReport(scoredPools, marketAlerts, watchedTokenSnapshot.size)

                postUi {
                    if (generation != marketGeneration.get()) return@postUi
                    latestScoredPools = scoredPools
                    securityStatusViews.clear()
                    securityRetryViews.clear()
                    securityReportViews.clear()
                    marketListContainer?.removeAllViews()
                    renderSignals(scoredPools)
                    addMarketWatchlistFilter()
                    renderFilteredMarketCards()
                    poolListContainer?.removeAllViews()
                    scoredPools.forEach { addLivePoolCard(it) }
                    poolView?.text = pools.size.toString()
                    statusView?.text = "● اتصال زنده بازار برقرار است"
                    val successfulAt = System.currentTimeMillis()
                    getSharedPreferences("dex_gem_market_state", MODE_PRIVATE).edit()
                        .putLong("last_success_at", successfulAt)
                        .apply()
                    val freshnessLabel = MarketDataFreshness.classify(successfulAt, successfulAt).label
                    persistAndRenderAlerts(marketAlerts)
                    updateHomeDashboard(scoredPools, marketAlerts)
                    renderSimpleDashboard()
                    if (activeToolPage == "scanner") renderToolPage("scanner")
                    marketStatusView?.text =
                        (if (failedSources.isEmpty()) "دریافت موفق؛ " else "دریافت ناقص؛ ") +
                        pools.size + " استخر یکتا؛ GeckoTerminal: " + geckoPoolCount +
                        "؛ DEX Screener: " + dexScreenerPoolCount +
                        "؛ منابع پاسخ‌داده: " + successfulSources.size
                    marketMetaView?.text =
                        "تازگی داده: $freshnessLabel\n" +
                        "منابع پاسخ‌داده: " +
                        (if (successfulSources.isEmpty()) "هیچ‌کدام" else successfulSources.joinToString("، ")) +
                        "\nتعداد دریافتی: GeckoTerminal=$geckoPoolCount | DEX Screener=$dexScreenerPoolCount" +
                        "\nمنابع ناموفق: " +
                        (if (failedSources.isEmpty()) "هیچ‌کدام" else failedSources.joinToString(" | ")) +
                        "\nبررسی GoPlus فقط برای حداکثر ۵ توکن برتر انجام می‌شود." +
                        "\nآخرین دریافت موفق: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()) +
                        "\nوضعیت خرید: NOT VERIFIED — BLOCK BUY"
                    val topTokens = scoredPools
                        .asSequence()
                        .filter { it.score != null }
                        .map { it.pool.tokenAddress }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .take(5)
                        .toList()

                    topTokens.forEach { tokenAddress ->
                        requestSecurityAssessment(tokenAddress, generation)
                    }
                }
                success = true
            } catch (e: Exception) {
                postUi {
                    if (generation == marketGeneration.get()) showMarketError(e.message ?: e.javaClass.simpleName)
                }
            } finally {
                marketLoading.set(false)
                postUi {
                    if (generation == marketGeneration.get()) {
                        val refreshLabel = if (success) "به‌روزرسانی" else "تلاش دوباره"
                        marketRefreshView?.text = if (success) "به‌روزرسانی بازار" else refreshLabel
                        signalRefreshView?.text = refreshLabel
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) renderSimpleDashboard()
        renderSavedMarketFreshness()
        autoRefreshEnabled = agentEnabled
        mainHandler.removeCallbacks(autoRefreshRunnable)
        if (agentEnabled) mainHandler.postDelayed(autoRefreshRunnable, autoRefreshIntervalMs)
    }

    override fun onPause() {
        autoRefreshEnabled = false
        mainHandler.removeCallbacks(autoRefreshRunnable)
        super.onPause()
    }

    private fun fetchData() {
        if (!agentEnabled) {
            statusView?.text = "ربات خاموش است؛ برای شروع پایش، دکمه روشن را بزن."
            refreshView?.text = "ربات خاموش"
            showPoolMessage("پایش متوقف است.")
            renderSimpleDashboard()
            return
        }
        statusView?.text = "در حال اتصال به منبع داده زنده..."
        refreshView?.text = "در حال اجرای اسکن..."
        showPoolMessage("در حال دریافت فهرست زنده استخرها...")
        refreshMarketOnly()
        refreshView?.text = "▶  اجرای اسکن هوشمند"
    }

    private fun showMoreMenu() {
        navigateToDashboard()
    }

    private fun navigateToDashboard() {
        findViewById<View>(R.id.tool_back_button)?.visibility = View.GONE
        val ids = intArrayOf(R.id.page_home, R.id.page_market, R.id.page_pools, R.id.page_signals, R.id.page_tools)
        ids.forEach { id -> findViewById<View>(id)?.visibility = if (id == R.id.page_home) View.VISIBLE else View.GONE }
        renderSimpleDashboard()
    }

    private fun setAgentEnabled(enabled: Boolean) {
        agentEnabled = enabled
        getSharedPreferences("dex_gem_agent", MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply()
        autoRefreshEnabled = enabled
        mainHandler.removeCallbacks(autoRefreshRunnable)
        if (enabled) {
            refreshMarketOnly()
            mainHandler.postDelayed(autoRefreshRunnable, autoRefreshIntervalMs)
            runCatching { scheduleBackgroundAlertChecks() }
        } else {
            runCatching { WorkManager.getInstance(applicationContext).cancelUniqueWork(BackgroundMarketAlertWorker.UNIQUE_WORK_NAME) }
        }
        renderSimpleDashboard()
    }

    private fun dashboardText(value: String, size: Float = 13f, color: Int = Color.rgb(235, 232, 224), bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(dp(2), dp(5), dp(2), dp(5))
        }

    private fun addDashboardCard(root: LinearLayout, title: String, body: String, accent: Int = Color.rgb(214, 173, 85)) {
        val card = MaterialCardView(this).apply {
            radius = dp(15).toFloat()
            cardElevation = dp(1).toFloat()
            setCardBackgroundColor(Color.rgb(17, 27, 41))
            strokeWidth = dp(1)
            strokeColor = Color.rgb(43, 59, 77)
            setContentPadding(dp(14), dp(11), dp(14), dp(11))
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutDirection = View.LAYOUT_DIRECTION_RTL }
        content.addView(dashboardText(title, 14f, accent, true))
        content.addView(dashboardText(body, 12f, Color.rgb(207, 216, 226)))
        card.addView(content)
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun addDailyTrendChart(root: LinearLayout, days: List<DailyReportDay>) {
        val maxValue = (days.maxOfOrNull { maxOf(it.scans, it.alerts) } ?: 0).coerceAtLeast(1)
        val card = MaterialCardView(this).apply {
            radius = dp(15).toFloat()
            cardElevation = dp(1).toFloat()
            setCardBackgroundColor(Color.rgb(17, 27, 41))
            strokeWidth = dp(1)
            strokeColor = Color.rgb(43, 59, 77)
            setContentPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        content.addView(dashboardText("نمودار هفتگی اسکن و هشدار", 14f, Color.rgb(214, 173, 85), true))
        content.addView(dashboardText("اسکن موفق  •  هشدار ثبت‌شده", 10f, Color.rgb(146, 156, 169)))
        val chart = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.BOTTOM
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setPadding(0, dp(8), 0, dp(2))
        }
        days.forEach { day ->
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            }
            val bars = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
            }
            fun bar(value: Int, color: Int): View = View(this).apply {
                background = GradientDrawable().apply {
                    setColor(color)
                    cornerRadius = dp(4).toFloat()
                }
                val ratio = value.coerceAtLeast(0).toFloat() / maxValue.toFloat()
                val height = if (value <= 0) dp(2) else (dp(62) * ratio).toInt().coerceAtLeast(dp(4))
                layoutParams = LinearLayout.LayoutParams(dp(7), height).apply {
                    marginStart = dp(2)
                    marginEnd = dp(2)
                }
                contentDescription = value.toString()
            }
            bars.addView(bar(day.scans, Color.rgb(214, 173, 85)))
            bars.addView(bar(day.alerts, Color.rgb(93, 164, 220)))
            column.addView(bars)
            val dayLabel = runCatching {
                val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(day.date)
                if (parsed == null) day.date.takeLast(2)
                else SimpleDateFormat("EEE", Locale("fa")).format(parsed)
            }.getOrDefault(day.date.takeLast(2))
            column.addView(dashboardText(dayLabel, 9f, Color.rgb(170, 181, 194)))
            chart.addView(column, LinearLayout.LayoutParams(0, dp(86), 1f))
        }
        content.addView(chart, LinearLayout.LayoutParams(-1, dp(94)))
        card.addView(content)
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
    }

    private fun renderSimpleDashboard() {
        val page = findViewById<android.widget.ScrollView>(R.id.page_home) ?: return
        val root = page.getChildAt(0) as? LinearLayout ?: return
        root.removeAllViews()
        root.layoutDirection = View.LAYOUT_DIRECTION_RTL
        root.addView(dashboardText("DEX GEM TRADER", 21f, Color.WHITE, true))
        root.addView(dashboardText("داشبورد مدیریت ربات سولانا", 12f, Color.rgb(146, 156, 169)))
        val toggle = TextView(this).apply {
            text = if (agentEnabled) "●  ربات روشن است  |  برای خاموش‌کردن لمس کن" else "○  ربات خاموش است  |  برای روشن‌کردن لمس کن"
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            gravity = android.view.Gravity.CENTER
            setTextColor(if (agentEnabled) Color.rgb(8, 24, 18) else Color.rgb(17, 23, 34))
            setPadding(dp(14), dp(18), dp(14), dp(18))
            background = GradientDrawable().apply {
                setColor(if (agentEnabled) Color.rgb(119, 221, 176) else Color.rgb(214, 173, 85))
                cornerRadius = dp(14).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { setAgentEnabled(!agentEnabled) }
        }
        root.addView(toggle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16); bottomMargin = dp(12) })
        val records = loadPositionRecords()
        val items = (0 until records.length()).mapNotNull { records.optJSONObject(it) }
        val openItems = items.filter { it.optString("status") == "OPEN" }
        val closedItems = items.filter { it.optString("status") == "CLOSED" }
        val realized = closedItems.sumOf { it.optDouble("realizedPnl", 0.0) }
        val unrealized = openItems.sumOf { record -> currentPositionPrice(record.optString("tokenAddress"))?.let { price -> PositionMath.calculatePnl(record.optDouble("entryPrice"), price, record.optDouble("remainingQuantity", record.optDouble("quantity"))) } ?: 0.0 }
        addDashboardCard(root, "پوزیشن‌های باز: ${openItems.size}", "سود/زیان باز: ${formatUsd(unrealized)}")
        addDashboardCard(root, "توکن‌های ثبت‌شده در تاریخچه: ${closedItems.size}", "این سوابق فعلاً ثبت‌های آزمایشی داخل برنامه هستند؛ نه معاملات آن‌چین.")
        addDashboardCard(root, "سود و ضرر", "تحقق‌یافته: ${formatUsd(realized)}\nبازِ قابل محاسبه: ${formatUsd(unrealized)}\nمجموع قابل محاسبه: ${formatUsd(realized + unrealized)}")
        val savedPhantomAddress = getSharedPreferences("phantom_read_only_account", MODE_PRIVATE)
            .getString("public_address", null)
            ?.takeIf { address ->
                address.length in 32..44 &&
                    address.all { char -> "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz".contains(char) }
            }
        val walletSummary = savedPhantomAddress?.let { address ->
            "کیف پول: Phantom\nوضعیت: آدرس عمومی ذخیره شده؛ نشست فعال تأیید نشده\nآدرس: ${address.take(8)}…${address.takeLast(8)}\nبرای مشاهده موجودی به صفحه اتصال کیف پول برو."
        } ?: "وضعیت: کیف پول متصل نیست\nموجودی: پس از اتصال کیف پول قابل دریافت است."
        addDashboardCard(root, "کیف پول", walletSummary, Color.rgb(119, 221, 176))
        root.addView(positionActionButton("اتصال کیف پول سولانا") {
            startActivity(Intent(this, WalletConnectActivity::class.java))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        val watchlistSummary = if (watchedTokens.isEmpty()) "هنوز توکنی ذخیره نشده است. از صفحه بازار می‌توانی توکن‌های موردنظر را به واچ‌لیست اضافه کنی." else "تعداد توکن‌های ذخیره‌شده: ${watchedTokens.size}\nفیلتر واچ‌لیست در بازار: ${if (watchlistOnly) "فعال" else "غیرفعال"}\nهشدارهای اختصاصی واچ‌لیست: ${if (watchlistAlertsOnly) "فعال" else "غیرفعال"}"
        addDashboardCard(root, "واچ‌لیست شخصی: ${watchedTokens.size} توکن", watchlistSummary)
        val watchlistPools = latestScoredPools
            .filter { watchedTokens.contains(it.pool.tokenAddress) }
            .distinctBy { it.pool.tokenAddress }
        val scoredWatchlistPools = watchlistPools
            .filter { it.score != null }
            .sortedByDescending { it.score ?: -1 }
        val watchlistRadarSummary = when {
            watchedTokens.isEmpty() ->
                "برای فعال شدن رادار، ابتدا چند توکن را از صفحه بازار ذخیره کن."
            latestScoredPools.isEmpty() ->
                "هنوز داده‌ای از بازار در نشست فعلی دریافت نشده است.\n" + savedMarketFreshnessText() +
                    "\nپس از اسکن موفق، وضعیت آدرس‌های ذخیره‌شده با داده تازه مقایسه می‌شود."
            else -> buildString {
                append(savedMarketFreshnessText())
                append("\n")
                append("آدرس‌های واچ‌لیست: ${watchedTokens.size}\n")
                append("توکن‌های پیدا‌شده در فهرست آخرین دریافت: ${watchlistPools.size}\n")
                append("دارای امتیاز قابل محاسبه: ${scoredWatchlistPools.size}\n")
                append("بدون امتیاز کافی: ${watchlistPools.size - scoredWatchlistPools.size}\n")
                append("در فهرست آخرین دریافت دیده‌نشده: ${(watchedTokens.size - watchlistPools.size).coerceAtLeast(0)}")
                if (scoredWatchlistPools.isNotEmpty()) {
                    append("\nبرترین امتیازهای فعلی: ")
                    append(scoredWatchlistPools.take(3).joinToString("، ") { "${it.pool.symbol} (${it.score}/100)" })
                }
                append("\nعدم مشاهده در آخرین فهرست به معنی حذف توکن از شبکه نیست؛ فقط در داده دریافتی فعلی دیده نشده است.")
            }
        }
        addDashboardCard(root, "رادار زنده واچ‌لیست", watchlistRadarSummary, Color.rgb(93, 164, 220))
        addDashboardCard(root, "وضعیت پایش", if (agentEnabled) "پایش بازار فعال است؛ فقط داده‌خوانی و تحلیل انجام می‌شود." else "پایش متوقف است. خریدوفروش و امضای تراکنش در این نسخه قفل است.", if (agentEnabled) Color.rgb(119, 221, 176) else Color.rgb(255, 190, 90))
        root.addView(positionActionButton("مشاهده پوزیشن‌های باز") { openToolPage("positions") }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        root.addView(positionActionButton("مشاهده توکن‌های معامله‌شده / تاریخچه") { openToolPage("history") }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
        root.addView(positionActionButton("مشاهده کیف پول") { openToolPage("wallet") }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
    }

    private fun openToolPage(page: String) {
        activeToolPage = page
        findViewById<View>(R.id.tool_back_button)?.visibility = View.VISIBLE
        val pageIds = intArrayOf(R.id.page_home, R.id.page_market, R.id.page_pools, R.id.page_signals, R.id.page_tools)
        pageIds.forEach { id ->
            findViewById<View>(id)?.visibility =
                if (id == R.id.page_tools) View.VISIBLE else View.GONE
        }
        renderToolPage(page)
        val navIds = intArrayOf(R.id.nav_home, R.id.nav_market, R.id.nav_pools, R.id.nav_signals)
        val iconIds = intArrayOf(R.id.nav_home_icon, R.id.nav_market_icon, R.id.nav_pools_icon, R.id.nav_signals_icon)
        val labelIds = intArrayOf(R.id.nav_home_label, R.id.nav_market_label, R.id.nav_pools_label, R.id.nav_signals_label)
        for (i in navIds.indices) {
            findViewById<TextView>(iconIds[i])?.setTextColor(Color.parseColor("#7D8B9D"))
            findViewById<TextView>(labelIds[i])?.setTextColor(Color.parseColor("#929CA5"))
            findViewById<View>(navIds[i])?.background = null
        }
    }

    private fun addToolText(container: LinearLayout, value: String, size: Float = 13f, color: Int = Color.rgb(235, 232, 224), bold: Boolean = false) {
        val view = TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(null, Typeface.BOLD)
            setLineSpacing(dp(4).toFloat(), 1f)
            setPadding(dp(2), dp(5), dp(2), dp(5))
        }
        container.addView(view)
    }

    private fun addToolCard(title: String, body: String, accent: Int = Color.rgb(214, 173, 85)) {
        val root = toolPageContent ?: return
        val card = MaterialCardView(this).apply {
            radius = dp(15).toFloat()
            cardElevation = dp(2).toFloat()
            setCardBackgroundColor(Color.rgb(17, 27, 41))
            strokeWidth = dp(1)
            strokeColor = Color.rgb(43, 59, 77)
            useCompatPadding = false
            setContentPadding(dp(15), dp(13), dp(15), dp(13))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        addToolText(content, title, 14f, accent, true)
        val divider = View(this).apply { setBackgroundColor(Color.rgb(43, 59, 77)) }
        content.addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(5)
            bottomMargin = dp(6)
        })
        addToolText(content, body, 12f, Color.rgb(207, 216, 226))
        card.addView(content)
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(11)
        root.addView(card, params)
    }


    private fun loadPositionRecords(): JSONArray {
        val raw = getSharedPreferences("dex_gem_positions", MODE_PRIVATE)
            .getString("records", "[]") ?: "[]"
        return runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
    }

    private fun savePositionRecords(records: JSONArray) {
        getSharedPreferences("dex_gem_positions", MODE_PRIVATE)
            .edit()
            .putString("records", records.toString())
            .apply()
    }

    private fun currentPositionPrice(tokenAddress: String): Double? =
        latestScoredPools.firstOrNull {
            it.pool.tokenAddress.equals(tokenAddress, ignoreCase = true)
        }?.pool?.priceUsd?.takeIf { it.isFinite() && it > 0.0 }

    private fun positionInput(hintText: String, inputTypeValue: Int): EditText =
        EditText(this).apply {
            hint = hintText
            inputType = inputTypeValue
            textSize = 14f
            setSingleLine(true)
            setTextColor(Color.rgb(245, 242, 234))
            setHintTextColor(Color.rgb(146, 156, 169))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(8, 12, 19))
                cornerRadius = dp(9).toFloat()
                setStroke(dp(1), Color.rgb(54, 70, 88))
            }
        }

    private fun positionActionButton(label: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(17, 23, 34))
            gravity = android.view.Gravity.CENTER
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = GradientDrawable().apply {
                setColor(Color.rgb(214, 173, 85))
                cornerRadius = dp(10).toFloat()
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun openSimulatedPositionDialog() {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val textType = InputType.TYPE_CLASS_TEXT
        val decimalType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        val name = positionInput("نام توکن", textType)
        val symbol = positionInput("نماد توکن (مثلاً GEM)", textType)
        val address = positionInput("آدرس Mint توکن سولانا", textType)
        val quantity = positionInput("تعداد توکن", decimalType)
        val entry = positionInput("قیمت ورود به دلار", decimalType)
        val stop = positionInput("حد ضرر (USD)", decimalType)
        val target = positionInput("حد سود (USD)", decimalType)
        listOf(name, symbol, address, quantity, entry, stop, target).forEach { field ->
            form.addView(field, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(9) })
        }

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("ثبت پوزیشن آزمایشی")
            .setMessage("این فرم فقط یک رکورد محلی برای پایش می‌سازد؛ هیچ سفارش یا تراکنشی ارسال نمی‌شود.")
            .setView(form)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ثبت پوزیشن", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val qty = quantity.text.toString().trim().toDoubleOrNull()
                val entryPrice = entry.text.toString().trim().toDoubleOrNull()
                val stopPrice = stop.text.toString().trim().toDoubleOrNull()
                val targetPrice = target.text.toString().trim().toDoubleOrNull()
                val tokenName = name.text.toString().trim()
                val tokenSymbol = symbol.text.toString().trim()
                val mint = address.text.toString().trim()
                val valid = tokenName.isNotBlank() && tokenSymbol.isNotBlank() &&
                    isValidSolanaAddress(mint) && qty != null && entryPrice != null &&
                    stopPrice != null && targetPrice != null &&
                    PositionMath.isValidLongPlan(qty, entryPrice, stopPrice, targetPrice)
                if (!valid) {
                    android.widget.Toast.makeText(
                        this,
                        "اطلاعات را بررسی کن؛ آدرس سولانا و ترتیب حد ضرر < ورود < حد سود الزامی است.",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }
                val records = loadPositionRecords()
                records.put(JSONObject().apply {
                    put("id", java.util.UUID.randomUUID().toString())
                    put("tokenName", tokenName)
                    put("symbol", tokenSymbol)
                    put("tokenAddress", mint)
                    put("quantity", qty!!)
                    put("remainingQuantity", qty!!)
                    put("completedTakeProfits", JSONArray())
                    put("realizedPnl", 0.0)
                    put("entryPrice", entryPrice!!)
                    put("stopLoss", stopPrice!!)
                    put("takeProfit", targetPrice!!)
                    put("status", "OPEN")
                    put("openedAt", System.currentTimeMillis())
                })
                savePositionRecords(records)
                renderPositionsPage()
                android.widget.Toast.makeText(this, "پوزیشن آزمایشی ثبت شد؛ معامله‌ای انجام نشد.", android.widget.Toast.LENGTH_LONG).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun closeSimulatedPosition(positionId: String) {
        val records = loadPositionRecords()
        val record = (0 until records.length())
            .mapNotNull { index -> records.optJSONObject(index) }
            .firstOrNull { it.optString("id") == positionId && it.optString("status") == "OPEN" }
            ?: return
        val livePrice = currentPositionPrice(record.optString("tokenAddress"))
        val exitInput = positionInput("قیمت خروج به دلار", InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL)
        if (livePrice != null) exitInput.setText(livePrice.toString())
        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("بستن پوزیشن آزمایشی")
            .setMessage(if (livePrice != null) "قیمت فعلی از آخرین اسکن بازار پیش‌پر شده است؛ در صورت نیاز اصلاح کن." else "قیمت زنده این توکن در آخرین اسکن موجود نیست؛ قیمت خروج را دستی وارد کن.")
            .setView(exitInput)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ثبت خروج", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val exitPrice = exitInput.text.toString().trim().toDoubleOrNull()
                if (exitPrice == null || !exitPrice.isFinite() || exitPrice <= 0.0) {
                    android.widget.Toast.makeText(this, "قیمت خروج معتبر وارد کن.", android.widget.Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val remaining = record.optDouble("remainingQuantity", record.optDouble("quantity"))
                val pnl = PositionMath.calculatePnl(
                    record.optDouble("entryPrice"),
                    exitPrice,
                    remaining
                ) ?: return@setOnClickListener
                record.put("status", "CLOSED")
                record.put("remainingQuantity", 0.0)
                record.put("exitPrice", exitPrice)
                record.put("realizedPnl", record.optDouble("realizedPnl", 0.0) + pnl)
                record.put("closedAt", System.currentTimeMillis())
                savePositionRecords(records)
                renderPositionsPage()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun recordSimulatedTakeProfit(positionId: String, levelIndex: Int, targetPrice: Double) {
        val records = loadPositionRecords()
        val record = (0 until records.length())
            .mapNotNull { index -> records.optJSONObject(index) }
            .firstOrNull { it.optString("id") == positionId && it.optString("status") == "OPEN" }
            ?: return
        val livePrice = currentPositionPrice(record.optString("tokenAddress"))
        if (livePrice == null || livePrice < targetPrice) {
            android.widget.Toast.makeText(this, "قیمت معتبر بازار هنوز به هدف TP$levelIndex نرسیده است.", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        val completed = record.optJSONArray("completedTakeProfits") ?: JSONArray()
        if (levelIndex != completed.length() + 1) {
            android.widget.Toast.makeText(this, "ابتدا باید هدف بعدی را به‌ترتیب ثبت کنی.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if ((0 until completed.length()).any { completed.optInt(it) == levelIndex }) {
            android.widget.Toast.makeText(this, "این سطح قبلاً در دفتر آزمایشی ثبت شده است.", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val originalQuantity = record.optDouble("quantity")
        val remaining = record.optDouble("remainingQuantity", originalQuantity)
        val closeQuantity = PositionMath.partialCloseQuantity(originalQuantity, remaining, 25)
            ?: return
        val pnl = PositionMath.calculatePnl(record.optDouble("entryPrice"), livePrice, closeQuantity)
            ?: return
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("ثبت خروج پله‌ای آزمایشی — TP$levelIndex")
            .setMessage("قیمت آخرین اسکن: ${formatUsd(livePrice)}\nمقدار خروج: ${String.format(Locale.US, "%.8f", closeQuantity)} توکن (۲۵٪ از مقدار اولیه)\nسود/زیان این بخش: ${formatUsd(pnl)}\n\nاین فقط ثبت داخلی و شبیه‌سازی است؛ هیچ تراکنشی ارسال نمی‌شود.")
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ثبت خروج آزمایشی") { _, _ ->
                val latestRecords = loadPositionRecords()
                val latestRecord = (0 until latestRecords.length())
                    .mapNotNull { index -> latestRecords.optJSONObject(index) }
                    .firstOrNull { it.optString("id") == positionId && it.optString("status") == "OPEN" }
                    ?: return@setPositiveButton
                val latestCompleted = latestRecord.optJSONArray("completedTakeProfits") ?: JSONArray()
                if (levelIndex != latestCompleted.length() + 1) return@setPositiveButton
                if ((0 until latestCompleted.length()).any { latestCompleted.optInt(it) == levelIndex }) return@setPositiveButton
                val latestOriginal = latestRecord.optDouble("quantity")
                val latestRemaining = latestRecord.optDouble("remainingQuantity", latestOriginal)
                val latestClose = PositionMath.partialCloseQuantity(latestOriginal, latestRemaining, 25) ?: return@setPositiveButton
                val latestPnl = PositionMath.calculatePnl(latestRecord.optDouble("entryPrice"), livePrice, latestClose) ?: return@setPositiveButton
                latestRecord.put("remainingQuantity", (latestRemaining - latestClose).coerceAtLeast(0.0))
                latestRecord.put("realizedPnl", latestRecord.optDouble("realizedPnl", 0.0) + latestPnl)
                latestCompleted.put(levelIndex)
                latestRecord.put("completedTakeProfits", latestCompleted)
                latestRecord.put("lastPartialExitPrice", livePrice)
                latestRecord.put("lastPartialExitAt", System.currentTimeMillis())
                if (latestCompleted.length() >= 4 || latestRecord.optDouble("remainingQuantity") <= latestOriginal * 1e-10) {
                    latestRecord.put("status", "CLOSED")
                    latestRecord.put("closedAt", System.currentTimeMillis())
                    latestRecord.put("exitPrice", livePrice)
                }
                savePositionRecords(latestRecords)
                renderPositionsPage()
                android.widget.Toast.makeText(this, "خروج پله‌ای فقط در تاریخچه آزمایشی ثبت شد.", android.widget.Toast.LENGTH_LONG).show()
            }
            .show()
    }

    private fun addPositionMetric(parent: LinearLayout, label: String, value: String, accent: Int = Color.rgb(235, 232, 224)) {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            setPadding(dp(7), dp(10), dp(7), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(25, 20, 38))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.rgb(67, 52, 86))
            }
        }
        cell.addView(dashboardText(label, 10f, Color.rgb(160, 151, 173)))
        cell.addView(dashboardText(value, 13f, accent, true))
        parent.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(5)
        })
    }

    private fun addPositionVisualCard(record: JSONObject, currentPrice: Double?, pnl: Double?, pnlPercent: Double?, rr: Double?, level: String) {
        val root = toolPageContent ?: return
        val entry = record.optDouble("entryPrice")
        val stop = record.optDouble("stopLoss")
        val target = record.optDouble("takeProfit")
        val accent = if ((pnl ?: 0.0) >= 0.0) Color.rgb(90, 224, 178) else Color.rgb(255, 112, 145)
        val card = MaterialCardView(this).apply {
            radius = dp(17).toFloat()
            cardElevation = dp(2).toFloat()
            setCardBackgroundColor(Color.rgb(15, 13, 25))
            strokeWidth = dp(1)
            strokeColor = Color.rgb(65, 48, 83)
            setContentPadding(dp(14), dp(13), dp(14), dp(13))
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        header.addView(dashboardText("${record.optString("symbol")}  •  ${record.optString("tokenName")}", 16f, Color.WHITE, true),
            LinearLayout.LayoutParams(0, -2, 1f))
        val badge = TextView(this).apply {
            text = "SIMULATED"
            textSize = 9f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.rgb(244, 202, 111))
            setPadding(dp(8), dp(5), dp(8), dp(5))
            background = GradientDrawable().apply {
                setColor(Color.rgb(48, 36, 24))
                cornerRadius = dp(8).toFloat()
            }
        }
        header.addView(badge)
        content.addView(header)
        content.addView(dashboardText(
            if (currentPrice != null) "قیمت فعلی: ${formatUsd(currentPrice)}" else "قیمت فعلی: در داده‌های آخرین اسکن موجود نیست",
            11f, Color.rgb(164, 174, 190)
        ))
        content.addView(dashboardText(if (pnl != null) formatUsd(pnl) else "نامشخص", 23f,
            if (pnl == null) Color.LTGRAY else accent, true))
        content.addView(dashboardText(
            pnlPercent?.let { String.format(Locale.US, "%+.2f%% سود/زیان شناور", it) } ?: "درصد سود/زیان فعلاً قابل محاسبه نیست",
            10f, Color.rgb(139, 132, 151)
        ))
        val metrics = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        addPositionMetric(metrics, "حد ضرر", formatUsd(stop), Color.rgb(255, 125, 150))
        addPositionMetric(metrics, "قیمت ورود", formatUsd(entry), Color.WHITE)
        addPositionMetric(metrics, "هدف قیمتی", formatUsd(target), Color.rgb(90, 224, 178))
        content.addView(metrics, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        content.addView(dashboardText(
            "نسبت ریسک به بازده: ${rr?.let { String.format(Locale.US, "%.2f : 1", it) } ?: "نامعتبر"}",
            11f, Color.rgb(210, 192, 230)
        ))
        content.addView(dashboardText("وضعیت: $level", 11f, Color.rgb(230, 215, 187)))
        val ladder = PositionMath.buildTakeProfitLadder(entry, stop)
        if (ladder != null) {
            val completed = record.optJSONArray("completedTakeProfits") ?: JSONArray()
            val ladderText = ladder.joinToString("\\n") { tp ->
                val done = (0 until completed.length()).any { completed.optInt(it) == tp.index }
                "TP${tp.index}: ${formatUsd(tp.price)}  •  ۲۵٪  •  ${if (done) "ثبت‌شده" else "در انتظار"}"
            }
            content.addView(dashboardText("نردبان حد سود\\n$ladderText", 10f, Color.rgb(210, 192, 230)))
        }
        val mint = record.optString("tokenAddress")
        content.addView(dashboardText("Mint: ${if (mint.length > 18) mint.take(9) + "…" + mint.takeLast(7) else mint}", 9f, Color.rgb(132, 143, 159)))
        card.addView(content)
        root.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
    }

    private fun renderPositionsPage() {
        val root = toolPageContent ?: return
        val records = loadPositionRecords()
        val items = (0 until records.length()).mapNotNull { records.optJSONObject(it) }
        val openItems = items.filter { it.optString("status") == "OPEN" }.reversed()
        val closedItems = items.filter { it.optString("status") == "CLOSED" }.reversed()
        val realizedTotal = items.sumOf { it.optDouble("realizedPnl", 0.0) }
        val livePnlValues = openItems.mapNotNull { record ->
            currentPositionPrice(record.optString("tokenAddress"))?.let { price ->
                PositionMath.calculatePnl(record.optDouble("entryPrice"), price, record.optDouble("remainingQuantity", record.optDouble("quantity")))
            }
        }
        addToolCard("DEX GEM  /  مدیریت پوزیشن",
            "SOLANA SPOT TRACKER  •  OPEN ${openItems.size}  •  CLOSED ${closedItems.size}\nسود/زیان تحقق‌یافته: ${formatUsd(realizedTotal)}\nسود/زیان بازِ قابل محاسبه: ${formatUsd(livePnlValues.sum())}")
        addToolCard("حالت شبیه‌سازی امن",
            "این صفحه دفتر ثبت و پایش پوزیشن است. قیمت زنده فقط در صورت وجود داده معتبر از آخرین اسکن نمایش داده می‌شود. هیچ سفارش، امضا یا تراکنش آن‌چین اجرا نمی‌شود.",
            Color.rgb(244, 202, 111))
        root.addView(positionActionButton("＋  ثبت پوزیشن آزمایشی") { openSimulatedPositionDialog() },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        addToolCard("پوزیشن‌های باز", "تعداد پوزیشن‌های باز: ${openItems.size}")
        if (openItems.isEmpty()) addToolCard("هنوز پوزیشن بازی وجود ندارد", "با ثبت یک پوزیشن آزمایشی، قیمت ورود، حد ضرر و هدف را دنبال کن.")
        openItems.forEach { record ->
            val entryPrice = record.optDouble("entryPrice")
            val currentPrice = currentPositionPrice(record.optString("tokenAddress"))
            val remainingQuantity = record.optDouble("remainingQuantity", record.optDouble("quantity"))
            val pnl = currentPrice?.let { PositionMath.calculatePnl(entryPrice, it, remainingQuantity) }
            val pnlPercent = currentPrice?.let { PositionMath.calculatePnlPercent(entryPrice, it) }
            val rr = PositionMath.riskRewardRatio(entryPrice, record.optDouble("stopLoss"), record.optDouble("takeProfit"))
            val level = when {
                currentPrice == null -> "قیمت زنده در اسکن فعلی موجود نیست"
                currentPrice <= record.optDouble("stopLoss") -> "به محدوده حد ضرر رسیده؛ بررسی دستی لازم است"
                currentPrice >= record.optDouble("takeProfit") -> "به هدف قیمتی رسیده؛ بررسی دستی لازم است"
                else -> "داخل محدوده برنامه‌ریزی‌شده"
            }
            addPositionVisualCard(record, currentPrice, pnl, pnlPercent, rr, level)
            val ladder = PositionMath.buildTakeProfitLadder(entryPrice, record.optDouble("stopLoss"))
            val completed = record.optJSONArray("completedTakeProfits") ?: JSONArray()
            val nextTakeProfitIndex = completed.length() + 1
            ladder?.forEach { tp ->
                if (tp.index == nextTakeProfitIndex && currentPrice != null && currentPrice >= tp.price) {
                    root.addView(positionActionButton("ثبت خروج آزمایشی ۲۵٪ — TP${tp.index}") {
                        recordSimulatedTakeProfit(record.optString("id"), tp.index, tp.price)
                    }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
                }
            }
            root.addView(positionActionButton("بستن باقی‌مانده پوزیشن آزمایشی") {
                closeSimulatedPosition(record.optString("id"))
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        }
        addToolCard("خلاصه عملکرد", "پوزیشن‌های بسته: ${closedItems.size}\nسود/زیان تحقق‌یافته: ${formatUsd(realizedTotal)}")
        if (closedItems.isEmpty()) addToolCard("تاریخچه خالی است", "پس از بستن دستی یک پوزیشن آزمایشی، نتیجه اینجا ثبت می‌شود.")
        closedItems.forEach { record ->
            val pnl = record.optDouble("realizedPnl", 0.0)
            addToolCard("${record.optString("symbol")}  •  ${record.optString("tokenName")}",
                "ورود: ${formatUsd(record.optDouble("entryPrice"))}\nخروج: ${formatUsd(record.optDouble("exitPrice"))}\nنتیجه: ${formatUsd(pnl)}\nوضعیت: بسته‌شده آزمایشی",
                if (pnl >= 0.0) Color.rgb(90, 224, 178) else Color.rgb(255, 112, 145))
        }
    }

    private fun renderHistoryPage() {
        val root = toolPageContent ?: return
        val records = loadPositionRecords()
        val closed = (0 until records.length()).mapNotNull { records.optJSONObject(it) }.filter { it.optString("status") == "CLOSED" }.reversed()
        val total = closed.sumOf { it.optDouble("realizedPnl", 0.0) }
        addToolCard("توکن‌های معامله‌شده / تاریخچه آزمایشی", "تعداد رکوردهای بسته: ${closed.size}\nسود/زیان تحقق‌یافته: ${formatUsd(total)}")
        if (closed.isEmpty()) addToolCard("تاریخچه خالی است", "پس از ثبت و بستن پوزیشن آزمایشی، توکن در این بخش نمایش داده می‌شود.")
        closed.forEach { record ->
            val pnl = record.optDouble("realizedPnl", 0.0)
            addToolCard("${record.optString("tokenName")} (${record.optString("symbol")})", "ورود: ${formatUsd(record.optDouble("entryPrice"))}\nخروج: ${formatUsd(record.optDouble("exitPrice"))}\nسود/زیان: ${formatUsd(pnl)}\nوضعیت: بسته‌شده آزمایشی", if (pnl >= 0.0) Color.rgb(119, 221, 176) else Color.rgb(255, 130, 130))
        }
    }


    private var pendingSettingsBackupJson: String? = null

    private fun launchSettingsBackupExport() {
        val watchlistPrefs = getSharedPreferences("dex_gem_watchlist", MODE_PRIVATE)
        val filterPrefs = getSharedPreferences("dex_gem_market_filters", MODE_PRIVATE)
        val alertPrefs = getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
        fun allowedDouble(key: String, allowed: Set<Double>): Double? =
            filterPrefs.getString(key, null)?.toDoubleOrNull()?.takeIf { it.isFinite() && it in allowed }
        val savedTypes = alertPrefs.getStringSet(
            "enabled_alert_types", MarketAlertType.values().map { it.name }.toSet()
        ) ?: emptySet()
        val backup = SelectiveSettingsBackup(
            watchlistTokens = watchlistPrefs.getStringSet("tokens", emptySet())
                ?.filter(::isValidSolanaAddress)?.toSet() ?: emptySet(),
            sortOrder = filterPrefs.getString("sort_order", "SCORE")
                ?.takeIf { it in setOf("SCORE", "LIQUIDITY", "VOLUME", "NEWEST") } ?: "SCORE",
            minScore = filterPrefs.getInt("min_score", -1).takeIf { it in setOf(40, 60, 75) },
            minLiquidity = allowedDouble("min_liquidity", setOf(5_000.0, 10_000.0, 25_000.0)),
            minVolume = allowedDouble("min_volume", setOf(1_000.0, 5_000.0, 10_000.0)),
            maxAgeHours = allowedDouble("max_age_hours", setOf(24.0, 72.0, 168.0)),
            watchlistOnly = filterPrefs.getBoolean("watchlist_only", false),
            watchlistAlertsOnly = alertPrefs.getBoolean("watchlist_alerts_only", false),
            enabledAlertTypes = savedTypes.filter { value ->
                MarketAlertType.values().any { it.name == value }
            }.toSet()
        )
        val json = SelectiveSettingsBackupCodec.encode(backup)
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "dex-gem-trader-settings-backup.json")
        }
        try {
            pendingSettingsBackupJson = json
            startActivityForResult(intent, REQUEST_EXPORT_SETTINGS_BACKUP)
        } catch (_: Exception) {
            pendingSettingsBackupJson = null
            android.widget.Toast.makeText(this, "امکان ساخت فایل پشتیبان وجود ندارد.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun launchSettingsBackupImport() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
        }
        try {
            startActivityForResult(intent, REQUEST_IMPORT_SETTINGS_BACKUP)
        } catch (_: Exception) {
            android.widget.Toast.makeText(this, "انتخاب فایل پشتیبان در دسترس نیست.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun readSettingsBackup(uri: android.net.Uri): String {
        val output = ByteArrayOutputStream()
        contentResolver.openInputStream(uri).use { input ->
            requireNotNull(input) { "Cannot open backup file" }
            val buffer = ByteArray(4096)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= SelectiveSettingsBackupCodec.MAX_FILE_BYTES) {
                    "Backup file is too large"
                }
                output.write(buffer, 0, count)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private fun commitAllowlistedPreferences(
        prefs: android.content.SharedPreferences,
        values: Map<String, Any?>
    ): Boolean {
        val editor = prefs.edit()
        values.forEach { (key, value) ->
            when (value) {
                null -> editor.remove(key)
                is String -> editor.putString(key, value)
                is Int -> editor.putInt(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                else -> throw IllegalArgumentException("Unsupported preference type")
            }
        }
        return editor.commit()
    }

    private fun snapshotAllowlistedPreferences(
        prefs: android.content.SharedPreferences,
        keys: Set<String>
    ): Map<String, Any?> {
        val all = prefs.all
        return keys.associateWith { key ->
            when (val value = all[key]) {
                is Set<*> -> value.filterIsInstance<String>().toSet()
                else -> value
            }
        }
    }

    private fun restoreSettingsBackup(settings: SelectiveSettingsBackup) {
        val watchlistPrefs = getSharedPreferences("dex_gem_watchlist", MODE_PRIVATE)
        val filterPrefs = getSharedPreferences("dex_gem_market_filters", MODE_PRIVATE)
        val alertPrefs = getSharedPreferences("dex_gem_intelligence", MODE_PRIVATE)
        val oldWatchlist = snapshotAllowlistedPreferences(watchlistPrefs, setOf("tokens"))
        val filterKeys = setOf("sort_order", "min_score", "min_liquidity", "min_volume", "max_age_hours", "watchlist_only")
        val oldFilters = snapshotAllowlistedPreferences(filterPrefs, filterKeys)
        val alertKeys = setOf("watchlist_alerts_only", "enabled_alert_types")
        val oldAlerts = snapshotAllowlistedPreferences(alertPrefs, alertKeys)

        val newWatchlist = mapOf("tokens" to settings.watchlistTokens)
        val newFilters = mapOf<String, Any?>(
            "sort_order" to settings.sortOrder,
            "min_score" to (settings.minScore ?: -1),
            "min_liquidity" to settings.minLiquidity?.toString(),
            "min_volume" to settings.minVolume?.toString(),
            "max_age_hours" to settings.maxAgeHours?.toString(),
            "watchlist_only" to settings.watchlistOnly
        )
        val newAlerts = mapOf<String, Any?>(
            "watchlist_alerts_only" to settings.watchlistAlertsOnly,
            "enabled_alert_types" to settings.enabledAlertTypes
        )

        val success = commitAllowlistedPreferences(watchlistPrefs, newWatchlist) &&
            commitAllowlistedPreferences(filterPrefs, newFilters) &&
            commitAllowlistedPreferences(alertPrefs, newAlerts)
        if (!success) {
            val rollbackWatchlist = commitAllowlistedPreferences(watchlistPrefs, oldWatchlist)
            val rollbackFilters = commitAllowlistedPreferences(filterPrefs, oldFilters)
            val rollbackAlerts = commitAllowlistedPreferences(alertPrefs, oldAlerts)
            val rollbackOk = rollbackWatchlist && rollbackFilters && rollbackAlerts
            throw IllegalStateException(
                if (rollbackOk) "Settings restore failed; previous settings were restored"
                else "Settings restore and rollback failed"
            )
        }

        watchedTokens.clear()
        watchedTokens.addAll(settings.watchlistTokens)
        marketSortOrder = MarketSortOrder.valueOf(settings.sortOrder)
        minScoreFilter = settings.minScore
        minLiquidityFilter = settings.minLiquidity
        minVolumeFilter = settings.minVolume
        maxAgeHoursFilter = settings.maxAgeHours
        watchlistOnly = settings.watchlistOnly
        watchlistAlertsOnly = settings.watchlistAlertsOnly
        enabledAlertTypes.clear()
        settings.enabledAlertTypes.forEach { value ->
            MarketAlertType.values().firstOrNull { it.name == value }?.let(enabledAlertTypes::add)
        }
        renderFilteredMarketCards()
        renderToolPage(activeToolPage)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            pendingSettingsBackupJson = null
            return
        }
        val uri = data?.data ?: return
        when (requestCode) {
            REQUEST_EXPORT_SETTINGS_BACKUP -> {
                val json = pendingSettingsBackupJson ?: return
                try {
                    contentResolver.openOutputStream(uri, "wt").use { stream ->
                        requireNotNull(stream) { "Cannot write backup file" }
                        stream.write(json.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    }
                    android.widget.Toast.makeText(this, "فایل پشتیبان تنظیمات ذخیره شد.", android.widget.Toast.LENGTH_LONG).show()
                } catch (_: Exception) {
                    android.widget.Toast.makeText(this, "ذخیره فایل پشتیبان ناموفق بود.", android.widget.Toast.LENGTH_LONG).show()
                } finally {
                    pendingSettingsBackupJson = null
                }
            }
            REQUEST_IMPORT_SETTINGS_BACKUP -> {
                try {
                    val settings = SelectiveSettingsBackupCodec.decode(readSettingsBackup(uri))
                    restoreSettingsBackup(settings)
                    android.widget.Toast.makeText(this, "تنظیمات مجاز بازیابی شد؛ اطلاعات کیف پول تغییر نکرد.", android.widget.Toast.LENGTH_LONG).show()
                } catch (error: Exception) {
                    android.widget.Toast.makeText(
                        this,
                        "فایل پشتیبان رد شد: ${error.message ?: "محتوای نامعتبر"}",
                        android.widget.Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun renderToolPage(page: String) {
        val root = toolPageContent ?: return
        root.removeAllViews()
        val title = when (page) {
            "modules" -> "مرکز ماژول‌های ایجنت"
            "scanner" -> "اسکنر هوشمند"
            "growth" -> "رشد بازار"
            "analysis" -> "تحلیل هوشمند"
            "security" -> "امنیت توکن‌ها"
            "alerts" -> "هشدارها و واچ‌لیست"
            "daily" -> "گزارش روزانه"
            "settings" -> "تنظیمات پایش"
            "wallet" -> "مدیریت کیف پول"
            "positions" -> "مدیریت پوزیشن‌ها"
            else -> "مرکز ماژول‌های ایجنت"
        }
        addToolCard("DEX GEM  /  AUTONOMOUS AGENT", "$title\nSOLANA NETWORK  •  LIVE MARKET DATA  •  READ ONLY", Color.rgb(119, 221, 176))
        when (page) {
            "modules" -> {
                addToolCard("مرکز عملیات", "همه بخش‌های ربات از اینجا در دسترس‌اند. وضعیت داده‌ها از موتور اصلی خوانده می‌شود؛ هیچ عدد آزمایشی به‌عنوان داده زنده نمایش داده نمی‌شود.")
                val modules = listOf(
                    "scanner" to "اسکنر هوشمند  /  دریافت و غربال استخرهای تازه",
                    "growth" to "رشد بازار  /  نامزدهای دارای مومنتوم",
                    "analysis" to "تحلیل هوشمند  /  امتیاز و اجزای تحلیل",
                    "security" to "مرکز امنیت  /  وضعیت GoPlus و ریسک توکن",
                    "alerts" to "هشدارها و واچ‌لیست  /  قوانین پایش",
                    "daily" to "گزارش روزانه  /  خلاصه وضعیت نشست",
                    "settings" to "پشتیبان‌گیری و تنظیمات  /  تنظیمات غیرحساس برنامه",
                    "positions" to "پوزیشن‌ها  /  ثبت آزمایشی، حد ضرر و حد سود، سود و زیان",
                    "wallet" to "کیف پول  /  MetaMask و Trust Wallet؛ اتصال امن در مرحله بعد"
                )
                modules.forEach { (key, label) ->
                    val action = TextView(this).apply {
                        text = "◈  $label     ←"
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(Color.rgb(226, 189, 104))
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(dp(16), dp(17), dp(16), dp(17))
                        background = GradientDrawable().apply {
                            setColor(Color.rgb(17, 27, 41))
                            cornerRadius = dp(13).toFloat()
                            setStroke(dp(1), Color.rgb(54, 70, 88))
                        }
                        isClickable = true
                        isFocusable = true
                        setOnClickListener { openToolPage(key) }
                    }
                    root.addView(action, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
                }
                addToolCard("قفل اجرای معامله", "اتصال کیف پول، امضای تراکنش و خریدوفروش خودکار در این نسخه غیرفعال است. این مرکز فقط داده را پایش و تحلیل می‌کند.", Color.rgb(255, 190, 90))
            }
            "scanner" -> {
                val candidates = latestScoredPools.filter { it.score != null }
                    .sortedWith(compareByDescending<ScoredPool> { it.score ?: -1 }.thenByDescending { it.completeness })
                addToolCard("وضعیت موتور اسکن", "شبکه: Solana\\nاستخرهای آخرین دریافت: ${latestScoredPools.size}\\nنامزدهای دارای امتیاز: ${candidates.size}\\nموارد فاقد داده کافی: ${latestScoredPools.size - candidates.size}\\nواچ‌لیست: ${watchedTokens.size} آدرس\\nوضعیت معامله: NOT VERIFIED — BLOCK BUY")
                val refresh = TextView(this).apply {
                    text = "↻  اسکن دوباره بازار"
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.rgb(17, 23, 34))
                    gravity = android.view.Gravity.CENTER
                    setPadding(dp(12), dp(14), dp(12), dp(14))
                    background = GradientDrawable().apply {
                        setColor(Color.rgb(214, 173, 85))
                        cornerRadius = dp(9).toFloat()
                    }
                    setOnClickListener { refreshMarketOnly() }
                }
                root.addView(refresh, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(12)
                })
                addToolCard("روش غربال", "امتیاز فقط از معیارهای دارای داده معتبر محاسبه می‌شود. استخرهای فاقد حداقل نقدینگی، حجم یا تازگی لازم امتیاز واجد شرایط نمی‌گیرند. رتبه بالا به معنی رشد پایدار یا امنیت توکن نیست.")
                if (candidates.isEmpty()) {
                    addToolCard("در انتظار نامزد معتبر", "پس از دریافت داده کافی از منابع بازار، نامزدهای واجد شرایط در این بخش نمایش داده می‌شوند.")
                } else {
                    candidates.take(20).forEachIndexed { index, item ->
                        val p = item.pool
                        addToolCard(
                            "${index + 1}. ${p.name} (${p.symbol})  •  ${item.score}/100",
                            "نقدینگی: ${p.liquidityUsd?.let { formatUsd(it) } ?: "نامشخص"}\\n" +
                                "حجم ۱س: ${p.volume1hUsd?.let { formatUsd(it) } ?: "نامشخص"}\\n" +
                                "تغییر قیمت ۱س: ${p.priceChange1h?.let { String.format(Locale.US, "%.2f%%", it) } ?: "نامشخص"}\\n" +
                                "کامل بودن داده: ${item.completeness}٪\\n" +
                                "واچ‌لیست: ${if (watchedTokens.contains(p.tokenAddress)) "فعال" else "غیرفعال"}\\n" +
                                "وضعیت امنیت: NOT VERIFIED — BLOCK BUY\\n" +
                                "آدرس توکن: ${p.tokenAddress}"
                        )
                    }
                }
            }
            "growth" -> {
                val candidates = latestScoredPools.filter { it.score != null }
                    .sortedWith(compareByDescending<ScoredPool> { it.score ?: -1 }.thenByDescending { it.completeness })
                addToolCard("منطق این صفحه", "نامزدها بر اساس امتیاز حرکت بازار و کامل بودن داده مرتب می‌شوند. داده فعلی برای اثبات «رشد پایدار» در بازه‌های زمانی متعدد کافی نیست؛ بنابراین این صفحه نامزد رشد اولیه را نشان می‌دهد، نه پیش‌بینی یا سیگنال خرید.")
                if (candidates.isEmpty()) addToolCard("هنوز نامزدی وجود ندارد", "پس از دریافت داده کافی از منابع بازار، نامزدهای واجد شرایط اینجا نمایش داده می‌شوند.")
                candidates.take(20).forEachIndexed { index, item ->
                    val p = item.pool
                    addToolCard("${index + 1}. ${p.name} (${p.symbol})  •  امتیاز ${item.score}/100",
                        "نقدینگی: ${p.liquidityUsd?.let { formatUsd(it) } ?: "نامشخص"}\nحجم ۱س: ${p.volume1hUsd?.let { formatUsd(it) } ?: "نامشخص"}\nتغییر قیمت ۱س: ${p.priceChange1h?.let { String.format(Locale.US, "%.2f%%", it) } ?: "نامشخص"}\nکامل بودن داده: ${item.completeness}٪\nنتیجه: نامزد بررسی؛ پایداری رشد هنوز تأیید نشده.")
                }
            }
            "analysis" -> {
                addToolCard("نحوه امتیازدهی", "امتیاز از داده‌های حجم، معامله‌گران یکتا، نقدینگی، حرکت قیمت و فشار خرید محاسبه می‌شود. مؤلفه‌ای که داده معتبر ندارد، خالی می‌ماند و به‌عنوان امتیاز مثبت فرض نمی‌شود.")
                val labels = mapOf("volume_1h" to "حجم یک‌ساعته", "unique_traders" to "معامله‌گران یکتا", "liquidity" to "نقدینگی", "price_momentum" to "مومنتوم قیمت", "buy_pressure" to "فشار خرید")
                latestScoredPools.filter { it.score != null }.take(15).forEach { item ->
                    val lines = item.componentScores.entries.joinToString("\n") { (key, value) ->
                        "${labels[key] ?: key}: ${value?.let { "$it/100" } ?: "داده موجود نیست"}"
                    }
                    addToolCard("${item.pool.name}  •  امتیاز کل ${item.score}/100", "$lines\nکامل بودن داده: ${item.completeness}٪")
                }
                if (latestScoredPools.none { it.score != null }) addToolCard("در انتظار داده", "پس از اسکن موفق و وجود حداقل داده‌های معتبر، تحلیل هر توکن نمایش داده می‌شود.")
            }
            "security" -> {
                addToolCard("هشدار مهم", "بررسی خودکار اولیه جایگزین ممیزی قرارداد نیست. وضعیت تأییدنشده به معنی امن بودن نیست؛ خرید در تمام حالت‌ها مسدود باقی می‌ماند.")
                latestScoredPools.filter { it.score != null }.take(5).forEach { item ->
                    addToolCard("${item.pool.name} (${item.pool.symbol})", "وضعیت فعلی: NOT VERIFIED — BLOCK BUY\nآدرس: ${item.pool.tokenAddress}\nبرای جزئیات گزارش GoPlus و دلایل ناقص بودن بررسی، کارت همین توکن را در صفحه سیگنال‌ها باز کنید.")
                }
                if (latestScoredPools.isEmpty()) addToolCard("توکنی برای بررسی نیست", "پس از اسکن بازار، توکن‌های منتخب در این بخش فهرست می‌شوند.")
            }
            "positions" -> {
                renderPositionsPage()
            }
            "history" -> {
                renderHistoryPage()
            }
            "wallet" -> {
                addToolCard("اتصال کیف پول", "اتصال فقط‌خواندنی برای نمایش آدرس عمومی و موجودی SOL در صفحه اتصال کیف پول. پس از اتصال Phantom، خلاصه آدرس در داشبورد نیز نمایش داده می‌شود.")
                addToolCard("MetaMask و Trust Wallet", "این دو کیف پول از طریق فهرست کامل Reown قابل انتخاب هستند؛ سازگاری و نمایش موجودی هرکدام باید جداگانه روی دستگاه واقعی آزمایش شود. اتصال تأییدنشده به‌عنوان اتصال موفق نمایش داده نمی‌شود.")
                addToolCard("حفاظت دارایی", "کلید خصوصی و عبارت بازیابی هرگز نباید در این برنامه وارد یا ذخیره شوند. هر تراکنش احتمالی در آینده باید فقط داخل کیف پول و با تأیید صریح شما امضا شود.")
                addToolCard("وضعیت معاملات", "مشاهده داده‌ها: فقط‌خواندنی\nامضای تراکنش: قفل\nخریدوفروش خودکار: غیرفعال\nارسال تراکنش: غیرفعال", Color.rgb(255, 190, 90))
            }
            "alerts" -> {
                addToolCard("وضعیت واچ‌لیست", "تعداد آدرس‌های ذخیره‌شده: ${watchedTokens.size}\nفیلتر هشدار فقط واچ‌لیست: ${if (watchlistAlertsOnly) "فعال" else "غیرفعال"}\nانواع هشدار فعال: ${enabledAlertTypes.size} از ${MarketAlertType.values().size}")
                addToolCard("قواعد هشدار", "افزایش حجم یک‌ساعته، افت شدید قیمت، کاهش نقدینگی و تغییر محسوس امتیاز بررسی می‌شوند. هشدارها فقط پس از وجود snapshot قبلی و داده جدید قابل مقایسه‌اند.")
                addToolCard("آخرین وضعیت اسکن", "تعداد استخرهای دریافت‌شده: ${latestScoredPools.size}\nنامزدهای امتیازدار: ${latestScoredPools.count { it.score != null }}\nبرای مدیریت واچ‌لیست از صفحه سیگنال‌ها استفاده کنید.")
            }
            "daily" -> {
                val reports = loadDailyReports()
                val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                val todayReport = reports.firstOrNull { it.date == today }
                val weekSummary = DailyReportInsights.summarize(reports)
                addToolCard(
                    "خلاصه عملکرد ۷ روز تقویمی اخیر",
                    "بازه: ${weekSummary.startDate ?: "نامشخص"} تا ${weekSummary.endDate ?: "نامشخص"}\n" +
                        "روزهای دارای اسکن: ${weekSummary.activeDays} از ۷\n" +
                        "مجموع اسکن‌های موفق: ${weekSummary.totalScans}\n" +
                        "مجموع هشدارهای ثبت‌شده: ${weekSummary.totalAlerts}\n" +
                        "نسبت نامزدهای امتیازدار به استخرهای ثبت‌شده: ${weekSummary.scoredRatePercent}٪\n" +
                        "روند روزانه (اسکن / هشدار):\n" +
                        weekSummary.dailyBreakdown.joinToString("\n") { "${it.date}: ${it.scans} / ${it.alerts}" } +
                        "\nآخرین روز دارای گزارش: ${weekSummary.latestDate ?: "هنوز ثبت نشده"}"
                )
                addDailyTrendChart(root, weekSummary.dailyBreakdown)
                addToolCard(
                    "گزارش امروز  •  ${todayReport?.date ?: today}",
                    "آخرین اسکن: ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())}\\n" +
                        "اسکن‌های موفق ثبت‌شده: ${todayReport?.scans ?: 0}\\n" +
                        "استخرهای آخرین اسکن: ${todayReport?.poolCount ?: latestScoredPools.size}\\n" +
                        "نامزدهای امتیازدار: ${todayReport?.scoredCount ?: latestScoredPools.count { it.score != null }}\\n" +
                        "آدرس‌های واچ‌لیست: ${todayReport?.watchlistCount ?: watchedTokens.size}\\n" +
                        "هشدارهای ثبت‌شده امروز: ${todayReport?.alertCount ?: 0}"
                )
                addToolCard(
                    "نامزدهای برتر آخرین اسکن امروز",
                    todayReport?.topCandidates?.takeIf { it.isNotEmpty() }?.joinToString("\\n")
                        ?: "هنوز نامزد امتیازداری در گزارش امروز ثبت نشده است."
                )
                addToolCard("آرشیو ۳۰ روز اخیر", "گزارش‌ها روی همین دستگاه ذخیره می‌شوند. هر روز با اسکن موفق به‌روزرسانی می‌شود؛ تعداد استخر و نامزدها مربوط به آخرین اسکن همان روز و تعداد هشدارها مجموع روزانه است.")
                if (reports.isEmpty()) {
                    addToolCard("آرشیو هنوز خالی است", "پس از اولین اسکن موفق، گزارش روزانه از همین‌جا ثبت می‌شود.")
                } else {
                    reports.forEach { report ->
                        val label = runCatching {
                            SimpleDateFormat("EEE، d MMM", Locale.getDefault()).format(
                                SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(report.date) ?: Date(report.updatedAt)
                            )
                        }.getOrDefault(report.date)
                        addToolCard(
                            label,
                            "اسکن موفق: ${report.scans}\\nاستخرهای آخرین اسکن: ${report.poolCount}\\nنامزدهای امتیازدار: ${report.scoredCount}\\nواچ‌لیست: ${report.watchlistCount}\\nهشدارهای روز: ${report.alertCount}\\nبرترین‌ها: ${report.topCandidates.ifEmpty { listOf("ثبت نشده") }.joinToString("، ")}"
                        )
                    }
                }
                addToolCard("محدودیت داده", "این گزارش فقط تاریخچه اسکن‌های دریافت‌شده در برنامه است؛ عملکرد قیمت، سود و زیان بازار یا امنیت توکن‌ها را اثبات نمی‌کند. داده‌ها با حذف برنامه یا پاک‌کردن اطلاعات آن ممکن است از بین بروند.", Color.rgb(255, 190, 90))
            }
            "settings" -> {
                addToolCard("پایش در پیش‌زمینه", "بازه هدف: ۶۰ ثانیه هنگام باز بودن برنامه. اجرای واقعی تابع وضعیت برنامه، شبکه و منابع دستگاه است.")
                addToolCard("پایش پس‌زمینه", "WorkManager با حداقل بازه ۱۵ دقیقه اجرا می‌شود؛ اندروید ممکن است به‌دلیل باتری و محدودیت‌های سیستم اجرای آن را به تعویق بیندازد.")
                addToolCard("حالت امنیتی", "شبکه: Solana\nدسترسی داده: فقط خواندن\nذخیره کلید خصوصی یا عبارت بازیابی: انجام نمی‌شود\nخرید، امضا و ارسال تراکنش: قفل و غیرفعال")
                addToolCard(
                    "پشتیبان‌گیری امن تنظیمات",
                    "فقط واچ‌لیست آدرس‌های معتبر سولانا، فیلترهای بازار و تنظیمات هشدار ذخیره می‌شوند. آدرس و اتصال کیف پول، کلیدها، پوزیشن‌ها، تاریخچه و داده‌های موقت وارد فایل نمی‌شوند."
                )
                root.addView(positionActionButton("ذخیره فایل پشتیبان JSON") {
                    launchSettingsBackupExport()
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(9) })
                root.addView(positionActionButton("بازیابی از فایل JSON") {
                    launchSettingsBackupImport()
                }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
                addToolCard(
                    "کنترل بازیابی",
                    "فایل پیش از هر تغییری کامل اعتبارسنجی می‌شود. فقط کلیدهای مجاز تنظیمات نوشته می‌شوند و سایر اطلاعات برنامه، از جمله اطلاعات کیف پول، دست‌نخورده می‌مانند.",
                    Color.rgb(119, 221, 176)
                )
            }
            else -> {
                addToolCard("پایش در پیش‌زمینه", "بازه هدف: ۶۰ ثانیه هنگام باز بودن برنامه. اجرای واقعی تابع وضعیت برنامه، شبکه و منابع دستگاه است.")
                addToolCard("پایش پس‌زمینه", "WorkManager با حداقل بازه ۱۵ دقیقه اجرا می‌شود؛ اندروید ممکن است به‌دلیل باتری و محدودیت‌های سیستم اجرای آن را به تعویق بیندازد.")
                addToolCard("حالت امنیتی", "شبکه: Solana\nدسترسی داده: فقط خواندن\nذخیره کلید خصوصی یا عبارت بازیابی: انجام نمی‌شود\nخرید، امضا و ارسال تراکنش: قفل و غیرفعال")
                addToolCard("تنظیمات هشدار", "انواع هشدار و فیلتر واچ‌لیست از کنترل‌های صفحه بازار قابل تنظیم هستند. هیچ تنظیمی در این صفحه مجوز معامله ایجاد نمی‌کند.")
            }
        }
    }

    private fun showDailyStatusReport() {
        val verified = latestScoredPools.count { it.securityStatus == "VERIFIED" }
        val message = buildString {
            append("شبکه: Solana\\n")
            append("نامزدهای فعلی: ${latestScoredPools.size}\\n")
            append("موارد واچ‌لیست: ${watchedTokens.size}\\n")
            append("بررسی امنیتی تأییدشده: $verified\\n\\n")
            append("وضعیت معاملات: قفل و غیرفعال\\n")
            append("این گزارش فقط خلاصه داده‌های موجود در نشست فعلی است؛ گزارش تاریخی روزانه هنوز فعال نشده است.")
        }
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("گزارش وضعیت")
            .setMessage(message)
            .setPositiveButton("متوجه شدم", null)
            .show()
    }

    private fun showMonitoringSettings() {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("تنظیمات پایش خودکار")
            .setMessage(
                "پایش هنگام باز بودن برنامه: هر ۶۰ ثانیه\\n" +
                    "پایش پس‌زمینه: حداقل بازه ۱۵ دقیقه (وابسته به محدودیت‌های اندروید و باتری)\\n" +
                    "شبکه فعال: Solana\\n" +
                    "حالت دسترسی: فقط خواندن\\n" +
                    "خرید و ارسال تراکنش: قفل و غیرفعال"
            )
            .setPositiveButton("تأیید", null)
            .show()
    }

    fun navigateToPage(view: View) {
        val page = view.tag?.toString() ?: return
        if (page == "home") navigateToDashboard() else if (page in setOf("positions", "history", "wallet")) openToolPage(page)
        val names = arrayOf("home", "positions", "history", "wallet")
        val navIds = intArrayOf(R.id.nav_home, R.id.nav_market, R.id.nav_pools, R.id.nav_signals)
        val iconIds = intArrayOf(R.id.nav_home_icon, R.id.nav_market_icon, R.id.nav_pools_icon, R.id.nav_signals_icon)
        val labelIds = intArrayOf(R.id.nav_home_label, R.id.nav_market_label, R.id.nav_pools_label, R.id.nav_signals_label)
        for (i in names.indices) {
            val active = names[i] == page
            val color = if (active) Color.parseColor("#E2BD68") else Color.parseColor("#7D8B9D")
            findViewById<TextView>(iconIds[i])?.setTextColor(color)
            findViewById<TextView>(labelIds[i])?.setTextColor(color)
            findViewById<View>(navIds[i])?.background = if (active) getDrawable(R.drawable.bg_nobitex_nav_active) else null
        }
    }

    fun refreshData(view: View) {
        fetchData()
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
        _binding = null
    }
}