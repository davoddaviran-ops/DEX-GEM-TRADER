package com.memecoinhunter.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class CrashGateActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            setBackgroundColor(android.graphics.Color.rgb(8, 10, 15))
        }

        val title = TextView(this).apply {
            text = "DEX GEM TRADER — مرکز عیب‌یابی"
            textSize = 20f
            setTextColor(android.graphics.Color.rgb(214, 173, 85))
            gravity = Gravity.CENTER
        }
        root.addView(title)

        val message = TextView(this).apply {
            text = if (report.isNullOrBlank()) {
                "هنوز گزارش خطای ذخیره‌شده‌ای وجود ندارد. برای آزمایش، ورود به برنامه را انتخاب کنید. اگر برنامه بسته شود، خطا برای اجرای بعدی ثبت می‌شود."
            } else {
                "خطای اجرای قبلی ثبت شده است. زمان: $timestamp\n\n$report"
            }
            textSize = 14f
            setTextColor(android.graphics.Color.WHITE)
            setPadding(0, 32, 0, 32)
        }
        val scroll = ScrollView(this)
        scroll.addView(message)
        root.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        if (!report.isNullOrBlank()) {
            val copy = Button(this).apply {
                text = "کپی گزارش خطا"
                setOnClickListener {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("DEX GEM crash report", report))
                    android.widget.Toast.makeText(this@CrashGateActivity, "گزارش کپی شد", android.widget.Toast.LENGTH_LONG).show()
                }
            }
            root.addView(copy)
        }

        val launch = Button(this).apply {
            text = "ورود به برنامه"
            setOnClickListener {
                startActivity(Intent(this@CrashGateActivity, MainActivity::class.java))
            }
        }
        root.addView(launch)
        setContentView(root)
    }
}
