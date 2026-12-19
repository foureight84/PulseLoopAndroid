package com.pulseloop.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LateRingCompletionTest {
    @Test
    fun timelyYcbtCompletionIsAccepted() {
        // Normal YCBT spot SpO2 runs 35–63 s (with a 75 s ceiling).
        assertFalse(
            RingSyncCoordinator.isLateRingCompletion(
                completedByRing = true,
                elapsedMs = 61_000L,
                windowSeconds = 75L,
            )
        )
        assertFalse(
            RingSyncCoordinator.isLateRingCompletion(
                completedByRing = true,
                elapsedMs = 85_000L,
                windowSeconds = 75L,
            )
        )
    }

    @Test
    fun delayedCompletionAfterProcessFreezeIsRejected() {
        // Issue #156: 04 0e arrived ~7 min after 03 2f while the app was suspended.
        assertTrue(
            RingSyncCoordinator.isLateRingCompletion(
                completedByRing = true,
                elapsedMs = 439_000L,
                windowSeconds = 75L,
            )
        )
        assertTrue(
            RingSyncCoordinator.isLateRingCompletion(
                completedByRing = true,
                elapsedMs = 85_001L,
                windowSeconds = 75L,
            )
        )
    }

    @Test
    fun shorterWindowStillUses75SecondFloor() {
        // YCBT HR uses a 45 s window, so threshold stays at the 75 s floor.
        assertFalse(
            RingSyncCoordinator.isLateRingCompletion(
                completedByRing = true,
                elapsedMs = 75_000L,
                windowSeconds = 45L,
            )
        )
        assertTrue(
            RingSyncCoordinator.isLateRingCompletion(
                completedByRing = true,
                elapsedMs = 75_001L,
                windowSeconds = 45L,
            )
        )
    }

    @Test
    fun nonRingCompletedRunsAreNeverRejectedAsLate() {
        assertFalse(
            RingSyncCoordinator.isLateRingCompletion(
                completedByRing = false,
                elapsedMs = 439_000L,
                windowSeconds = 75L,
            )
        )
    }
}
