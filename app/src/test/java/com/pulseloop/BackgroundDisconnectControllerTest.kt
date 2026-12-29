package com.pulseloop

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundDisconnectControllerTest {

    @Test
    fun disconnectsAfterGracePeriodWhenStayingInBackground() = runTest {
        var disconnects = 0
        val controller = BackgroundDisconnectController(
            scope = this,
            isWorkoutActive = { false },
            disconnect = { disconnects++ },
        )

        controller.onBackground()
        advanceTimeBy(BACKGROUND_DISCONNECT_GRACE_MS - 1L)
        runCurrent()
        assertEquals(0, disconnects)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, disconnects)
    }

    @Test
    fun foregroundBeforeGracePeriodCancelsDisconnect() = runTest {
        var disconnects = 0
        val controller = BackgroundDisconnectController(
            scope = this,
            isWorkoutActive = { false },
            disconnect = { disconnects++ },
        )

        controller.onBackground()
        advanceTimeBy(2_000L)
        controller.onForeground()

        advanceTimeBy(BACKGROUND_DISCONNECT_GRACE_MS * 2)
        runCurrent()
        assertEquals(0, disconnects)
    }

    @Test
    fun repeatedBackgroundRestartsGracePeriod() = runTest {
        var disconnects = 0
        val controller = BackgroundDisconnectController(
            scope = this,
            isWorkoutActive = { false },
            disconnect = { disconnects++ },
        )

        controller.onBackground()
        advanceTimeBy(30_000L)
        controller.onBackground()

        advanceTimeBy(BACKGROUND_DISCONNECT_GRACE_MS - 1L)
        runCurrent()
        assertEquals(0, disconnects)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, disconnects)
    }

    @Test
    fun skipsDisconnectWhenWorkoutActiveOnBackground() = runTest {
        var disconnects = 0
        val controller = BackgroundDisconnectController(
            scope = this,
            isWorkoutActive = { true },
            disconnect = { disconnects++ },
        )

        controller.onBackground()
        advanceTimeBy(BACKGROUND_DISCONNECT_GRACE_MS * 2)
        runCurrent()
        assertEquals(0, disconnects)
    }

    @Test
    fun skipsDisconnectWhenWorkoutStartsDuringGracePeriod() = runTest {
        var workoutActive = false
        var disconnects = 0
        val controller = BackgroundDisconnectController(
            scope = this,
            isWorkoutActive = { workoutActive },
            disconnect = { disconnects++ },
        )

        controller.onBackground()
        advanceTimeBy(10_000L)
        workoutActive = true

        advanceTimeBy(BACKGROUND_DISCONNECT_GRACE_MS)
        runCurrent()
        assertEquals(0, disconnects)
    }

    @Test
    fun workoutActiveOnSecondBackgroundCancelsPriorPendingDisconnect() = runTest {
        var workoutActive = false
        var disconnects = 0
        val controller = BackgroundDisconnectController(
            scope = this,
            isWorkoutActive = { workoutActive },
            disconnect = { disconnects++ },
        )

        controller.onBackground()
        advanceTimeBy(10_000L)
        workoutActive = true
        controller.onBackground()
        workoutActive = false

        advanceTimeBy(BACKGROUND_DISCONNECT_GRACE_MS * 2)
        runCurrent()
        assertEquals(0, disconnects)
    }
}
