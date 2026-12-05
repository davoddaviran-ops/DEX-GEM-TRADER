package com.memecoinhunter.app

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.io.PrintWriter
import java.io.StringWriter

class CrashGateActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Put a platform TextView on screen before touching preferences or building
        // the diagnostic UI, so a later setup failure remains visible.
        val emergencyView = TextView(this).apply {
            text = "DEX GEM TRADER\nصفحه شروع تشخیصی فعال است."
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(8, 10, 15))
            setPadding(32, 32, 32, 32)
        }
        setContentView(emergencyView)

        installDiagnosticHandler()
        try {
            val prefs = getSharedPreferences("dex_gem_crash_report", MODE_PRIVATE)
            val report = prefs.getString("last_crash", null)
            // Normal launches must go straight to the app. Keep this gate visible
            // only when there is an actual crash report to inspect.
            if (report.isNullOrBlank()) {
                startActivity(Intent(this@CrashGateActivity, MainActivity::class.java))
                finish()
                return
            }
            val time = prefs.getLong("crash_time", 0L)
            val timestamp = if (time > 0L) {
                java.text.DateFormat.getDateTimeInstance().format(java.util.Date(time))
            } else "ندارد"

            val root = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(28, 36, 28, 28)
                setBackgroundColor(Color.rgb(8, 10, 15))
            }
            root.addView(TextView(this).apply {
                text = "DEX GEM TRADER — عیب‌یابی"
                textSize = 20f
                setTextColor(Color.rgb(214, 173, 85))
                gravity = Gravity.CENTER
            })
            val message = TextView(this).apply {
                text = if (report.isNullOrBlank()) {
                    "صفحه تشخیصی اجرا شد. برای آزمایش، ورود به برنامه اصلی را بزن. اگر برنامه اصلی بسته شود، گزارش خطا در اجرای بعدی نمایش داده می‌شود."
                } else {
                    "گزارش خطای اجرای قبلی — زمان: $timestamp\n\n$report"
                }
                textSize = 13f
                setTextColor(Color.WHITE)
                setPadding(0, 24, 0, 24)
            }
            root.addView(message, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            ))
            if (!report.isNullOrBlank()) {
                root.addView(Button(this).apply {
                    text = "کپی گزارش خطا"
                    setOnClickListener {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("DEX GEM crash report", report))
                    }
                })
            }
            root.addView(Button(this).apply {
                text = "ورود به برنامه اصلی"
                setOnClickListener {
                    startActivity(Intent(this@CrashGateActivity, MainActivity::class.java))
                }
            })
            setContentView(root)
        } catch (error: Throwable) {
            emergencyView.text = "خطا در ساخت صفحه تشخیصی:\n\n" + stackTrace(error)
            setContentView(emergencyView)
        }
    }

    private fun installDiagnosticHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                getSharedPreferences("dex_gem_crash_report", MODE_PRIVATE).edit()
                    .putString("last_crash", "Thread: ${thread.name}\n" + stackTrace(error))
                    .putLong("crash_time", System.currentTimeMillis())
                    .commit()
            } catch (_: Throwable) { }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun stackTrace(error: Throwable): String {
        val writer = StringWriter()
        error.printStackTrace(PrintWriter(writer))
        return writer.toString()
    }
}
