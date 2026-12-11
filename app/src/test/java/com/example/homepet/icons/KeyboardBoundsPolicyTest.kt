package com.example.homepet.icons

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardBoundsPolicyTest {
    @Test fun acceptsReasonableDockedKeyboardBounds() {
        assertTrue(KeyboardBoundsPolicy.isReliable(1080, 2400, 0, 1580, 1080, 2400))
    }

    @Test fun acceptsAReasonableFloatingWindowRectangle() {
        assertTrue(KeyboardBoundsPolicy.isReliable(1080, 2400, 120, 900, 960, 1550))
    }

    @Test fun rejectsEmptyOrTinyBounds() {
        assertFalse(KeyboardBoundsPolicy.isReliable(1080, 2400, 0, 2300, 1080, 2300))
        assertFalse(KeyboardBoundsPolicy.isReliable(1080, 2400, 0, 1800, 200, 2400))
    }

    @Test fun rejectsImplausiblyTallBounds() {
        assertFalse(KeyboardBoundsPolicy.isReliable(1080, 2400, 0, 0, 1080, 2000))
    }

    @Test fun clipsOffscreenRectangleBeforeApplyingThresholds() {
        assertFalse(KeyboardBoundsPolicy.isReliable(1080, 2400, -1000, 1500, 100, 2400))
        assertTrue(KeyboardBoundsPolicy.isReliable(1080, 2400, -20, 1500, 1080, 2400))
    }
}
