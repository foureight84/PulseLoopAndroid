package com.pulseloop.service

import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class BackgroundBleGuardTest {
    @Before
    fun setUp() {
        BackgroundBleGuard.resetForTests()
    }

    @After
    fun tearDown() {
        BackgroundBleGuard.resetForTests()
    }

    @Test
    fun doesNotDeferWhenIdleFalseAndNoRecentStop() {
        assertFalse(BackgroundBleGuard.shouldDefer(isDeviceIdleMode = false, nowMs = 1_000_000L))
    }

    @Test
    fun defersDuringDeepDoze() {
        assertTrue(BackgroundBleGuard.shouldDefer(isDeviceIdleMode = true, nowMs = 1_000_000L))
    }

    @Test
    fun defersWithinCooldownAfterOsStop() {
        val stoppedAt = 1_000_000L
        BackgroundBleGuard.recordOsStop(stoppedAt)

        // Issue #157 field logs showed a new client connecting 95–135 ms after Doze stopped the job.
        assertTrue(BackgroundBleGuard.shouldDefer(isDeviceIdleMode = false, nowMs = stoppedAt + 135L))
        assertTrue(BackgroundBleGuard.shouldDefer(isDeviceIdleMode = false, nowMs = stoppedAt + 59_999L))
        assertFalse(BackgroundBleGuard.shouldDefer(isDeviceIdleMode = false, nowMs = stoppedAt + 60_000L))
    }

    @Test
    fun clockJumpBackwardDoesNotTrapCooldown() {
        BackgroundBleGuard.recordOsStop(1_000_000L)
        assertFalse(BackgroundBleGuard.shouldDefer(isDeviceIdleMode = false, nowMs = 999_000L))
    }
}
