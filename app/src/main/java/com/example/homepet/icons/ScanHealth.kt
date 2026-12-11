package com.example.homepet.icons

import kotlin.math.max
import kotlin.math.min

/**
 * Policy for "the accessibility root is unavailable" (rootInActiveWindow == null).
 *
 * A null root is normally transient (window transition, returning from another app, the launcher redrawing), so the
 * cached platforms are kept for a short, explicit grace period and the scan is retried. If the root is still missing
 * when the grace period ends, the cached coordinates can no longer be trusted and must be dropped. Once dropped, no
 * further retries are requested: the next accessibility event (or a successful scan) restarts everything.
 *
 * Pure Kotlin (no Android types, time is passed in) so it is unit tested on the JVM.
 */
internal class RootLossTracker(
    /** How long old platforms may outlive a missing root. */
    val graceMs: Long = GRACE_MS,
    /** Delay between retries while inside the grace period. */
    private val retryMs: Long = RETRY_MS
) {
    enum class Step { KEEP_AND_RETRY, INVALIDATE, ALREADY_INVALID }
    class Decision(val step: Step, val retryInMs: Long)

    private var lostSince = -1L
    private var invalidated = false

    /** True while a loss is being tracked (root missing and not yet recovered). */
    val isLost get() = lostSince >= 0

    /** A root was obtained: the loss (if any) is over and the next loss starts a fresh grace period. */
    fun onRootAvailable() { lostSince = -1L; invalidated = false }

    fun onRootMissing(now: Long): Decision {
        if (invalidated) return Decision(Step.ALREADY_INVALID, 0L)
        if (lostSince < 0) lostSince = now
        val elapsed = now - lostSince
        if (elapsed >= graceMs) { invalidated = true; return Decision(Step.INVALIDATE, 0L) }
        return Decision(Step.KEEP_AND_RETRY, max(1L, min(retryMs, graceMs - elapsed)))
    }

    fun reset() = onRootAvailable()

    companion object {
        const val GRACE_MS = 3000L
        const val RETRY_MS = 500L
    }
}

/** Reads Android's "enabled accessibility services" setting exactly (no substring matching). */
object A11yStatus {
    /**
     * @param enabledServices raw Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES value: "pkg/cls:pkg/cls" (class may be
     *   written in full or in the short ".Cls" form).
     * @param masterEnabled Settings.Secure.ACCESSIBILITY_ENABLED == 1
     */
    fun isEnabled(enabledServices: String?, masterEnabled: Boolean, pkg: String, cls: String): Boolean {
        if (!masterEnabled || enabledServices.isNullOrBlank()) return false
        val shortCls = if (cls.startsWith("$pkg.")) cls.removePrefix(pkg) else cls     // ".IconScanService"
        return enabledServices.split(':').any { entry ->
            val i = entry.indexOf('/')
            if (i <= 0) return@any false
            val p = entry.substring(0, i).trim()
            val c = entry.substring(i + 1).trim()
            p == pkg && (c == cls || c == shortCls)
        }
    }
}
