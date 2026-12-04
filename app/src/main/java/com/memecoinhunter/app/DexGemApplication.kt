package com.memecoinhunter.app

import android.app.Application
import android.util.Log
import androidx.work.Configuration
import androidx.work.WorkManager
import java.io.PrintWriter
import java.io.StringWriter

class DexGemApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        installCrashHandler()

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
