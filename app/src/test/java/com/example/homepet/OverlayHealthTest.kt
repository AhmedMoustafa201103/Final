package com.example.homepet

import com.example.homepet.OverlayErrorTracker.Verdict
import org.junit.Assert.*
import org.junit.Test

class OverlayErrorTrackerTest {
    @Test fun permissionLoss_isFatalImmediately_evenOnTheFirstError() {
        val t = OverlayErrorTracker()
        assertEquals(Verdict.STOP_PERMISSION, t.onError(permissionGranted = false))
    }

    @Test fun otherFailures_areToleratedWhileTransient_andResetBySuccess() {
        val t = OverlayErrorTracker(maxConsecutive = 5)
        repeat(4) { assertEquals(Verdict.TOLERATE, t.onError(true)) }
        t.onSuccess()
        assertEquals(0, t.consecutive)
        repeat(4) { assertEquals(Verdict.TOLERATE, t.onError(true)) }     // streak restarted: still tolerated
    }

    @Test fun persistentFailure_stopsWithAWindowError_notAPermissionError() {
        val t = OverlayErrorTracker(maxConsecutive = 5)
        repeat(4) { t.onError(true) }
        assertEquals(Verdict.STOP_ERROR, t.onError(true))
    }

    @Test fun permissionLossOverridesAnEarlierTransientStreak() {
        val t = OverlayErrorTracker(maxConsecutive = 5)
        repeat(3) { t.onError(true) }
        assertEquals(Verdict.STOP_PERMISSION, t.onError(false))
    }

    @Test fun defaultThresholdIsAboutOneSecondOfTicks() {
        assertEquals(30, OverlayErrorTracker.MAX_CONSECUTIVE)
    }
}
