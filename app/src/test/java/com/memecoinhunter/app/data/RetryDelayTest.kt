package com.memecoinhunter.app.data

import org.junit.Assert.assertTrue
import org.junit.Test

class RetryDelayTest {

    @Test
    fun interruptionIsPropagatedAndInterruptFlagRestored() {
        Thread.currentThread().interrupt()
        try {
            sleepBeforeRetry(1L)
            throw AssertionError("Interrupted retry delay must fail")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message!!.contains("interrupted"))
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            // Clear the test thread's interrupt flag so it cannot affect later tests.
            Thread.interrupted()
        }
    }

    @Test
    fun negativeDelayIsRejected() {
        try {
            sleepBeforeRetry(-1L)
            throw AssertionError("Negative retry delay must fail")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("negative"))
        }
    }
}
