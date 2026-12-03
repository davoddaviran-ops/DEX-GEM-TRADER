package com.memecoinhunter.app.data

/**
 * Sleeps before a retry without swallowing thread cancellation.
 * Restores the interrupt flag before propagating an interruption.
 */
internal fun sleepBeforeRetry(delayMillis: Long) {
    require(delayMillis >= 0L) { "Retry delay must not be negative" }
    try {
        Thread.sleep(delayMillis)
    } catch (error: InterruptedException) {
        Thread.currentThread().interrupt()
        throw IllegalStateException("Retry interrupted", error)
    }
}
