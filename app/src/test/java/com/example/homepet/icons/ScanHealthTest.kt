package com.example.homepet.icons

import com.example.homepet.icons.RootLossTracker.Step
import org.junit.Assert.*
import org.junit.Test

class RootLossTrackerTest {
    private fun tracker() = RootLossTracker(graceMs = 3000L, retryMs = 500L)

    @Test fun temporaryLoss_keepsPlatforms_retries_andNeverInvalidatesOnceTheRootReturns() {
        val t = tracker()
        val a = t.onRootMissing(1000)
        assertEquals(Step.KEEP_AND_RETRY, a.step); assertEquals(500L, a.retryInMs)
        assertEquals(Step.KEEP_AND_RETRY, t.onRootMissing(1500).step)
        assertTrue(t.isLost)
        t.onRootAvailable()                                   // root is back after 500 ms: nothing was dropped
        assertFalse(t.isLost)
        assertEquals(Step.KEEP_AND_RETRY, t.onRootMissing(60_000).step)   // a later, separate loss gets a fresh grace period
    }

    @Test fun permanentLoss_invalidatesExactlyAtTheEndOfTheGracePeriod() {
        val t = tracker()
        assertEquals(Step.KEEP_AND_RETRY, t.onRootMissing(0).step)
        val last = t.onRootMissing(2999)
        assertEquals(Step.KEEP_AND_RETRY, last.step)
        assertEquals("retry never overshoots the grace period", 1L, last.retryInMs)
        assertEquals(Step.INVALIDATE, t.onRootMissing(3000).step)
    }

    @Test fun afterInvalidation_noFurtherRetriesAreRequested_untilARootReturns() {
        val t = tracker()
        t.onRootMissing(0)
        assertEquals(Step.INVALIDATE, t.onRootMissing(5000).step)
        assertEquals(Step.ALREADY_INVALID, t.onRootMissing(5500).step)
        assertEquals(Step.ALREADY_INVALID, t.onRootMissing(9000).step)
    }

    @Test fun retriesAreBounded_noPollingLoop() {
        val t = tracker()
        var now = 0L; var retries = 0
        while (true) {
            val d = t.onRootMissing(now)
            if (d.step != Step.KEEP_AND_RETRY) { assertEquals(Step.INVALIDATE, d.step); break }
            retries++; now += d.retryInMs
            assertTrue("runaway retries", retries < 20)
        }
        assertTrue(now >= 3000L)
        assertTrue("about GRACE/RETRY retries at most", retries <= 7)
    }

    @Test fun newScanAfterInvalidation_restoresNormalOperation() {
        val t = tracker()
        t.onRootMissing(0); t.onRootMissing(3500)             // invalidated
        t.onRootAvailable()                                   // a successful scan
        assertFalse(t.isLost)
        assertEquals(Step.KEEP_AND_RETRY, t.onRootMissing(10_000).step)
    }
}

class A11yStatusTest {
    private val pkg = "com.example.homepet"
    private val cls = "com.example.homepet.IconScanService"

    @Test fun fullAndShortComponentNamesAreBothRecognised() {
        assertTrue(A11yStatus.isEnabled("$pkg/$cls", true, pkg, cls))
        assertTrue(A11yStatus.isEnabled("$pkg/.IconScanService", true, pkg, cls))
        assertTrue(A11yStatus.isEnabled("a.b/a.b.X:$pkg/.IconScanService:c.d/c.d.Y", true, pkg, cls))
    }

    @Test fun otherServicesAndOtherPackagesDoNotCount() {
        assertFalse(A11yStatus.isEnabled("$pkg/$pkg.feature.Other", true, pkg, cls))     // same package, different service
        assertFalse(A11yStatus.isEnabled("${pkg}2/${pkg}2.IconScanService", true, pkg, cls))
        assertFalse(A11yStatus.isEnabled("other.app/$cls", true, pkg, cls))
    }

    @Test fun masterSwitchOffOrEmptySettingMeansNotEnabled() {
        assertFalse(A11yStatus.isEnabled("$pkg/$cls", false, pkg, cls))
        assertFalse(A11yStatus.isEnabled(null, true, pkg, cls))
        assertFalse(A11yStatus.isEnabled("  ", true, pkg, cls))
        assertFalse(A11yStatus.isEnabled("garbage-without-slash", true, pkg, cls))
    }
}
