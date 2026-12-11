package com.example.homepet.feature

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin

class ShakeDetectorTest {
    /** Feeds synthetic 50 Hz accelerometer samples (gravity on z, motion on x). */
    private class Sim(val d: ShakeDetector) {
        var t = 0L
        val levels = ArrayList<Int>()
        private fun step(x: Float) { val l = d.onSample(x, 0f, 9.81f, t); if (l > 0) levels += l; t += 20 }
        fun rest(ms: Int) { repeat(ms / 20) { step(0f) } }
        fun walk(ms: Int) { for (i in 0 until ms / 20) step(sin(i * 0.3f) * 3f) }
        fun shake(ms: Int, amp: Float) { for (i in 0 until ms / 20) step(if ((i / 5) % 2 == 0) amp else -amp) }
    }

    private fun sim(cooldownMs: Long = 1000L) = Sim(ShakeDetector(ShakeDetector.thresholdFor(0.5f), cooldownMs))

    @Test fun thresholdMapsSensitivity() {
        assertEquals(15f, ShakeDetector.thresholdFor(0.5f), 0.001f)
        assertTrue(ShakeDetector.thresholdFor(1f) < ShakeDetector.thresholdFor(0f))
    }

    @Test fun lyingStillAndWalkingNeverTrigger() {
        val s = sim()
        s.rest(5000); s.walk(5000); s.rest(1000)
        assertTrue(s.levels.isEmpty())
    }

    @Test fun aSingleBumpDoesNotTrigger() {
        val s = sim()
        s.rest(1000); s.shake(100, 40f); s.rest(2000)
        assertTrue(s.levels.isEmpty())
    }

    @Test fun realShakeTriggersOnce() {
        val s = sim()
        s.rest(500); s.shake(1000, 25f); s.rest(1000)
        assertEquals(1, s.levels.size)
    }

    @Test fun oneContinuousShakeDoesNotRepeat() {
        val s = sim(cooldownMs = 1000L)
        s.rest(500); s.shake(5000, 25f); s.rest(500)
        assertEquals(1, s.levels.size)          // cooldown passed during the shake, but the phone never calmed down
    }

    @Test fun cooldownBlocksThenReleases() {
        val s = sim(cooldownMs = 4000L)
        s.rest(500); s.shake(1000, 25f); s.rest(800)
        s.shake(1000, 25f); s.rest(500)          // still inside the 4 s cooldown
        assertEquals(1, s.levels.size)
        s.rest(4000); s.shake(1000, 25f); s.rest(500)
        assertEquals(2, s.levels.size)
    }

    @Test fun harderShakesGiveHigherIntensity() {
        val soft = sim(); soft.rest(500); soft.shake(1000, 18f)
        val hard = sim(); hard.rest(500); hard.shake(1000, 45f)
        assertTrue(hard.levels.isNotEmpty())
        assertEquals(3, hard.levels.first())
        if (soft.levels.isNotEmpty()) assertTrue(soft.levels.first() <= hard.levels.first())
    }

    @Test fun lowSensitivityIgnoresModerateShake() {
        val s = Sim(ShakeDetector(ShakeDetector.thresholdFor(0f), 1000L))   // threshold 19
        s.rest(500); s.shake(1000, 12f); s.rest(500)
        assertTrue(s.levels.isEmpty())
    }
}
