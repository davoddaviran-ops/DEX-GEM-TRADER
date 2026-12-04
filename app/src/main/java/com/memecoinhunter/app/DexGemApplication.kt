package com.memecoinhunter.app

import android.app.Application
import android.util.Log
import java.io.PrintWriter
import java.io.StringWriter

class DexGemApplication : Application() {
    override fun onCreate() {
        super.onCreate()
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
                Log.e("DEX_GEM_CRASH", "Uncaught application crash", error)
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
