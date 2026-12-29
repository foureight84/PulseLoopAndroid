package com.pulseloop.service

import android.content.Context
import android.os.PowerManager

/**
 * Prevents background BLE workers from immediately opening a fresh GATT connection right after
 * Android (Doze / Battery Saver) stops a running worker job (issue #157).
 *
 * Field logs on build 96 and 98 showed WorkManager launching a brand-new `generation=1` client
 * ~95–135 ms after Doze stopped the previous job — leaving the new link open inside the cached-app
 * freezer for 29–41 minutes until the phone left Doze. Deferring while [PowerManager.isDeviceIdleMode]
 * is active or within [OS_STOP_COOLDOWN_MS] of an OS-initiated stop avoids opening a doomed link.
 */
object BackgroundBleGuard {
    /** Cooldown after an OS-initiated worker stop before allowing another background BLE connect. */
    const val OS_STOP_COOLDOWN_MS = 60_000L

    @Volatile
    private var lastOsStopAtMs: Long = 0L

    /** Record that Android stopped a background BLE worker (`isStopped == true`). */
    fun recordOsStop(nowMs: Long = System.currentTimeMillis()) {
        lastOsStopAtMs = nowMs
    }

    /** True if an OS-initiated stop happened within [OS_STOP_COOLDOWN_MS]. */
    fun isInCooldown(nowMs: Long = System.currentTimeMillis()): Boolean {
        val last = lastOsStopAtMs
        if (last <= 0L) return false
        val elapsed = nowMs - last
        return elapsed in 0L until OS_STOP_COOLDOWN_MS
    }

    /** Pure policy check: defer when the device is in deep Doze or cooling down after a stop. */
    fun shouldDefer(isDeviceIdleMode: Boolean, nowMs: Long = System.currentTimeMillis()): Boolean =
        isDeviceIdleMode || isInCooldown(nowMs)

    /** Context-backed check combining [PowerManager.isDeviceIdleMode] and [isInCooldown]. */
    fun shouldDefer(context: Context, nowMs: Long = System.currentTimeMillis()): Boolean =
        shouldDefer(isDeviceIdle(context), nowMs)

    /** True while the device is currently in deep Doze (`PowerManager.isDeviceIdleMode`). */
    fun isDeviceIdle(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isDeviceIdleMode
    }

    internal fun resetForTests() {
        lastOsStopAtMs = 0L
    }
}
