package com.adriantache.antigravitywrapper

import com.adriantache.antigravitywrapper.util.KeepScreenOnController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepScreenOnControllerTest {

    private class FakeHarness(timeoutMs: Long = KeepScreenOnController.DEFAULT_TIMEOUT_MS) {
        val flagHistory = mutableListOf<Boolean>()
        var isFlagOn = false
        var lastScheduledDelayMs: Long? = null
        var scheduledCount = 0
        var cancelCount = 0
        private var pendingCallback: (() -> Unit)? = null

        val controller = KeepScreenOnController(
            timeoutMs = timeoutMs,
            applyFlag = { on ->
                isFlagOn = on
                flagHistory.add(on)
            },
            scheduleTimeout = { delayMs, onTimeout ->
                scheduledCount++
                lastScheduledDelayMs = delayMs
                pendingCallback = onTimeout
            },
            cancelScheduledTimeout = {
                cancelCount++
                pendingCallback = null
            }
        )

        val hasPendingTimeout: Boolean
            get() = pendingCallback != null

        fun fireTimeout() {
            val cb = pendingCallback
            pendingCallback = null
            cb?.invoke()
        }
    }

    @Test
    fun defaultTimeout_isFiveMinutes() {
        assertEquals(300_000L, KeepScreenOnController.DEFAULT_TIMEOUT_MS)
    }

    @Test
    fun enabledInForeground_appliesFlagAndClearsAfterTimeout() {
        val h = FakeHarness()

        h.controller.setEnabled(true)
        assertFalse(h.isFlagOn)
        assertFalse(h.hasPendingTimeout)

        h.controller.onResume()
        assertTrue(h.isFlagOn)
        assertTrue(h.hasPendingTimeout)
        assertEquals(300_000L, h.lastScheduledDelayMs)
        assertEquals(listOf(true), h.flagHistory)

        h.fireTimeout()
        assertFalse(h.isFlagOn)
        assertFalse(h.hasPendingTimeout)
        assertEquals(listOf(true, false), h.flagHistory)
    }

    @Test
    fun userInteraction_resetsTimerAndReactivatesAfterExpiry() {
        val h = FakeHarness()
        h.controller.setEnabled(true)
        h.controller.onResume()
        assertEquals(1, h.scheduledCount)

        // User interacts before expiry: timer resets without redundant flag toggles
        h.controller.onUserInteraction()
        assertTrue(h.isFlagOn)
        assertEquals(2, h.scheduledCount)
        assertEquals(listOf(true), h.flagHistory)

        // Timeout fires -> flag cleared
        h.fireTimeout()
        assertFalse(h.isFlagOn)
        assertEquals(listOf(true, false), h.flagHistory)

        // User interacts again -> flag re-applied and new 5-minute timeout scheduled
        h.controller.onUserInteraction()
        assertTrue(h.isFlagOn)
        assertTrue(h.hasPendingTimeout)
        assertEquals(3, h.scheduledCount)
        assertEquals(listOf(true, false, true), h.flagHistory)
    }

    @Test
    fun disablingSettingOrPausing_cancelsTimeoutAndClearsFlag() {
        val h = FakeHarness()
        h.controller.setEnabled(true)
        h.controller.onResume()
        assertTrue(h.isFlagOn)
        assertTrue(h.hasPendingTimeout)

        // Going to background clears flag and cancels timeout
        h.controller.onPause()
        assertFalse(h.isFlagOn)
        assertFalse(h.hasPendingTimeout)

        // User interaction while paused does nothing
        h.controller.onUserInteraction()
        assertFalse(h.isFlagOn)
        assertFalse(h.hasPendingTimeout)

        // Returning to foreground re-enables and starts fresh 5-minute window
        h.controller.onResume()
        assertTrue(h.isFlagOn)
        assertTrue(h.hasPendingTimeout)

        // Toggling setting off clears flag and cancels timeout immediately
        h.controller.setEnabled(false)
        assertFalse(h.isFlagOn)
        assertFalse(h.hasPendingTimeout)

        // Further interactions do nothing while disabled
        h.controller.onUserInteraction()
        assertFalse(h.isFlagOn)
        assertFalse(h.hasPendingTimeout)
    }

    @Test
    fun onDestroy_clearsFlagAndCancelsTimer() {
        val h = FakeHarness()
        h.controller.onResume()
        h.controller.setEnabled(true)
        assertTrue(h.isFlagOn)
        assertNotNull(h.lastScheduledDelayMs)

        h.controller.onDestroy()
        assertFalse(h.isFlagOn)
        assertFalse(h.hasPendingTimeout)
    }
}
