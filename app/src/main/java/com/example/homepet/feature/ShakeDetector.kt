package com.example.homepet.feature

import kotlin.math.sqrt

/**
 * Pure shake-gesture recogniser (no Android classes, so it is unit-testable). Allocation-free per sample.
 *
 * Pipeline: low-pass filter estimates gravity -> subtract it (linear acceleration) -> a sample is "strong" when its
 * magnitude passes [threshold] -> a shake needs [MIN_JERKS] strong jerks, at least [MIN_REVERSALS] of them in the
 * opposite direction of the previous one, inside [MAX_WINDOW_MS]. After a shake fires the detector is disarmed for the
 * cooldown AND until the phone has been calm for [QUIET_MS], so one continuous shaking gesture fires once.
 *
 * Returns 0 (no shake) or the intensity 1 (light), 2 (medium), 3 (strong) of the shake that just completed.
 */
class ShakeDetector(threshold: Float = DEFAULT_THRESHOLD, cooldownMs: Long = 4000L) {
    @Volatile var threshold: Float = threshold
    @Volatile var cooldownMs: Long = cooldownMs

    private var gx = 0f; private var gy = 0f; private var gz = 0f
    private var haveGravity = false
    private var jerks = 0
    private var reversals = 0
    private var windowStart = 0L
    private var lastJerkT = 0L
    private var lastStrongT = Long.MIN_VALUE / 2
    private var px = 0f; private var py = 0f; private var pz = 0f
    private var peak = 0f
    private var armed = true
    private var cooldownUntil = 0L

    fun reset() {
        haveGravity = false; jerks = 0; reversals = 0; peak = 0f
        armed = true; cooldownUntil = 0L; lastStrongT = Long.MIN_VALUE / 2
    }

    fun onSample(x: Float, y: Float, z: Float, tMs: Long): Int {
        if (!haveGravity) { gx = x; gy = y; gz = z; haveGravity = true; return 0 }
        gx = ALPHA * gx + (1f - ALPHA) * x
        gy = ALPHA * gy + (1f - ALPHA) * y
        gz = ALPHA * gz + (1f - ALPHA) * z
        val lx = x - gx; val ly = y - gy; val lz = z - gz
        val mag = sqrt(lx * lx + ly * ly + lz * lz)
        val thr = threshold
        val strong = mag >= thr

        if (!armed && tMs >= cooldownUntil && tMs - lastStrongT >= QUIET_MS) {
            armed = true; jerks = 0; reversals = 0; peak = 0f
        }
        if (!strong) return 0
        lastStrongT = tMs
        if (!armed) return 0

        if (jerks > 0 && tMs - windowStart > MAX_WINDOW_MS) { jerks = 0; reversals = 0; peak = 0f }
        if (jerks == 0 || tMs - lastJerkT >= MIN_GAP_MS) {
            if (jerks == 0) windowStart = tMs
            else if (lx * px + ly * py + lz * pz < 0f) reversals++
            jerks++
            lastJerkT = tMs
            px = lx; py = ly; pz = lz
        }
        if (mag > peak) peak = mag

        if (jerks >= MIN_JERKS && reversals >= MIN_REVERSALS) {
            val ratio = peak / thr
            val level = if (ratio < LIGHT_MAX) 1 else if (ratio < MEDIUM_MAX) 2 else 3
            armed = false
            cooldownUntil = tMs + cooldownMs
            jerks = 0; reversals = 0; peak = 0f
            return level
        }
        return 0
    }

    companion object {
        const val DEFAULT_THRESHOLD = 15f      // m/s^2 of linear acceleration (gravity removed)
        const val ALPHA = 0.9f                 // gravity low-pass
        const val MIN_JERKS = 3
        const val MIN_REVERSALS = 2
        const val MIN_GAP_MS = 70L
        const val MAX_WINDOW_MS = 1200L
        const val QUIET_MS = 400L
        const val LIGHT_MAX = 1.4f
        const val MEDIUM_MAX = 1.9f

        /** Sensitivity 0..1 -> threshold in m/s^2 (0.5 -> 15). Higher sensitivity = lower threshold. */
        fun thresholdFor(sensitivity: Float): Float = 19f - 8f * sensitivity.coerceIn(0f, 1f)
    }
}
