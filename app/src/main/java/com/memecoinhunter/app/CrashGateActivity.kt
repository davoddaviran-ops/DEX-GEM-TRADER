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
import android.widget.ScrollView
import android.widget.TextView
import java.io.PrintWriter
import java.io.StringWriter

class CrashGateActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        installDiagnosticHandler()

        val prefs = getSharedPreferences("dex_gem_crash_report", MODE_PRIVATE)
        val report = prefs.getString("last_crash", null)
        val time = prefs.getLong("crash_time", 0L)
        val timestamp = if (time > 0L) {
            java.text.DateFormat.getDateTimeInstance().format(java.util.Date(time))
        } else {
            "نامشخص"
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(32, 48, 32, 32)
            setBackgroundColor(Color.rgb(8, 10, 15))
        }
        root.addView(TextView(this).apply {
            text = "DEX GEM TRADER — مرکز عیب‌یابی"
            textSize = 20f
            setTextColor(Color.rgb(214, 173, 85))
            gravity = Gravity.CENTER
        })

        val message = TextView(this).apply {
            text = if (report.isNullOrBlank()) {
                "صفحه تشخیصی مستقل اجرا شد. برای آزمایش، ورود به برنامه را بزن. اگر بخش اصلی خراب شود، گزارش خطا در اجرای بعدی اینجا نمایش داده می‌شود."
            } else {
                "گزارش خطای اجرای قبلی — زمان: $timestamp\n\n$report"
            }
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, 32, 0, 32)
        }
        val scroll = ScrollView(this).apply { addView(message) }
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        if (!report.isNullOrBlank()) {
            root.addView(Button(this).apply {
                text = "کپی گزارش خطا"
                setOnClickListener {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("DEX GEM crash report", report))
                    android.widget.Toast.makeText(this@CrashGateActivity, "گزارش کپی شد", android.widget.Toast.LENGTH_LONG).show()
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
    }

    private fun installDiagnosticHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                val writer = StringWriter()
                error.printStackTrace(PrintWriter(writer))
                getSharedPreferences("dex_gem_crash_report", MODE_PRIVATE)
                    .edit()
                    .putString("last_crash", "Thread: ${thread.name}\n${writer}")
                    .putLong("crash_time", System.currentTimeMillis())
                    .commit()
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
