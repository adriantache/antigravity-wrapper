package com.adriantache.antigravitywrapper.util

/**
 * Manages a bounded "Keep Screen On" session so the display stays awake for at most
 * [timeoutMs] (default 5 minutes) after the user opens/resumes the app or interacts with it.
 */
class KeepScreenOnController(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val applyFlag: (Boolean) -> Unit,
    private val scheduleTimeout: (delayMs: Long, onTimeout: () -> Unit) -> Unit,
    private val cancelScheduledTimeout: () -> Unit
) {
    companion object {
        const val DEFAULT_TIMEOUT_MS: Long = 5 * 60 * 1000L // 5 minutes
    }

    private var isEnabled: Boolean = false
    private var isForeground: Boolean = false
    private var isFlagApplied: Boolean = false

    fun setEnabled(enabled: Boolean) {
        isEnabled = enabled
        if (enabled && isForeground) {
            activateAndResetTimer()
        } else {
            deactivate()
        }
    }

    fun onResume() {
        isForeground = true
        if (isEnabled) {
            activateAndResetTimer()
        } else {
            deactivate()
        }
    }

    fun onPause() {
        isForeground = false
        deactivate()
    }

    fun onUserInteraction() {
        if (isEnabled && isForeground) {
            activateAndResetTimer()
        }
    }

    fun onDestroy() {
        isForeground = false
        deactivate()
    }

    private fun activateAndResetTimer() {
        if (!isFlagApplied) {
            isFlagApplied = true
            applyFlag(true)
        }
        cancelScheduledTimeout()
        scheduleTimeout(timeoutMs) {
            if (isFlagApplied) {
                isFlagApplied = false
                applyFlag(false)
            }
        }
    }

    private fun deactivate() {
        cancelScheduledTimeout()
        if (isFlagApplied) {
            isFlagApplied = false
            applyFlag(false)
        }
    }
}
