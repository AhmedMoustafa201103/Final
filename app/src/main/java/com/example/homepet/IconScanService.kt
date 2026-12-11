package com.example.homepet

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.example.homepet.icons.Box
import com.example.homepet.icons.DebugOverlay
import com.example.homepet.icons.DetectionReport
import com.example.homepet.icons.DetectorConfig
import com.example.homepet.icons.IconDebug
import com.example.homepet.icons.IconDetector
import com.example.homepet.icons.NodeSnapshotter
import com.example.homepet.icons.RootLossTracker
import com.example.homepet.icons.ScreenMetrics
import com.example.homepet.icons.KeyboardBoundsPolicy
import com.example.homepet.KeyboardDetection
import com.example.homepet.Platform
import com.example.homepet.PlatformSource
import kotlin.math.max
import kotlin.math.min

/**
 * Reads icon positions from the launcher so the pet can treat them as solid ground.
 *
 * Event-driven, never polling: a scan happens only after a window change, a launcher layout change, a scroll that
 * has settled, or a rotation, and is debounced. Content/scroll events are only acted on when they come from a launcher
 * package (checked on the event itself, before any tree access). The previous result stays in World.platforms until a
 * newer scan replaces it (the cache) - except when it can no longer be trusted: the launcher left the foreground, the
 * screen configuration changed, the service was unbound, or the accessibility root stayed unavailable for longer than
 * RootLossTracker.GRACE_MS. What is actually an icon (vs a label) is decided in icons/IconDetector.
 */
class IconScanService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var launchers: Set<String> = emptySet()
    private var homeActive = false          // launcher was the active window at the last scan
    private var pending = false
    private var pendingDelay = 0L
    private var firstPendingAt = 0L
    private var lastSignature = 0           // 0 = nothing cached / cache invalid
    private var debugOverlay: DebugOverlay? = null
    private lateinit var wm: WindowManager
    private val rootLoss = RootLossTracker()
    private var graceTimerArmed = false
    private val rootGraceExpired = Runnable { graceTimerArmed = false; onRootMissing() }   // fires exactly at the end of the grace period

    private val scanTask = Runnable { pending = false; scan() }
    private val keyboardCheckTask = Runnable { refreshKeyboardWindow() }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == IconDebug.KEY) { lastSignature = 0; schedule(DELAY_WINDOW) }
    }

    override fun onServiceConnected() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        launchers = packageManager.queryIntentActivities(home, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }.toSet()
        if (IconDebug.available(this)) IconDebug.prefs(this).registerOnSharedPreferenceChangeListener(prefsListener)
        rootLoss.reset()
        World.scanConnected = true
        refreshKeyboardWindow()
        schedule(DELAY_WINDOW)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        val ev = e ?: return
        if (ev.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            ev.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) scheduleKeyboardCheck(80L)
        else if (ev.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED) scheduleKeyboardCheck(180L)
        val pkg = ev.packageName?.toString() ?: return
        if (pkg == packageName) return
        when (ev.eventType) {
            // Foreground window changed: returning home, opening another app, shade, recents... (cheap early-out in scan)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> schedule(DELAY_WINDOW)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // Only the launcher's own events matter; another app being busy is ignored without touching the tree.
                // homeActive is deliberately NOT required: after a transient window (shade, folder popup, app return)
                // the launcher's first event is exactly what must trigger the rescan that restores the platforms.
                if (pkg !in launchers) return
                val t = ev.contentChangeTypes
                if (t != 0 && t and TEXT_ONLY.inv() == 0) return      // clock/weather text ticking: geometry unchanged
                schedule(DELAY_CONTENT)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {                 // launcher page swipe: rescan once it settles
                if (pkg !in launchers) return
                schedule(DELAY_SCROLL)
            }
        }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)          // rotation / density / display-size change
        refreshKeyboardWindow()
        invalidatePlatforms()                            // positions from the old orientation / density are wrong by definition
        schedule(DELAY_WINDOW)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()          // idempotent: covers a destroy that was not preceded by onUnbind
        super.onDestroy()
    }

    /** Service disabled / disconnected: nothing the pet could stand on is valid any more, and the UI must see that. */
    private fun shutdown() {
        handler.removeCallbacks(scanTask)
        handler.removeCallbacks(keyboardCheckTask)
        handler.removeCallbacks(rootGraceExpired); graceTimerArmed = false
        pending = false
        homeActive = false
        rootLoss.reset()
        if (IconDebug.available(this)) IconDebug.prefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        debugOverlay?.hide(); debugOverlay = null
        lastSignature = 0
        World.platforms = emptyList()
        World.foreground = ""
        World.scanConnected = false
        World.keyboardPlatform = null
        World.keyboardDetection = KeyboardDetection.UNAVAILABLE
        World.scanIcons = -1
    }

    /** Coalesces noisy accessibility events (including typing) while keeping window changes prompt. */
    private fun scheduleKeyboardCheck(delayMs: Long) {
        handler.removeCallbacks(keyboardCheckTask)
        handler.postDelayed(keyboardCheckTask, delayMs)
    }

    /** Reads only accessibility window metadata; never reads the active app's input field or node tree. */
    private fun refreshKeyboardWindow() {
        try {
            val screen = ScreenMetrics.bounds(wm)
            val ime = windows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            if (ime == null) {
                if (World.keyboardPlatform != null || World.keyboardDetection != KeyboardDetection.HIDDEN) {
                    World.keyboardPlatform = null
                    World.keyboardDetection = KeyboardDetection.HIDDEN
                }
                return
            }
            val bounds = Rect()
            ime.getBoundsInScreen(bounds)
            // Reject stale, empty, off-screen, or implausibly tiny/full-screen bounds instead of guessing a height.
            val clipped = Rect(bounds).apply { intersect(screen) }
            val reliable = !clipped.isEmpty && KeyboardBoundsPolicy.isReliable(
                screen.width(), screen.height(), bounds.left - screen.left, bounds.top - screen.top,
                bounds.right - screen.left, bounds.bottom - screen.top
            )
            if (!reliable) {
                World.keyboardPlatform = null
                World.keyboardDetection = KeyboardDetection.UNRELIABLE
                return
            }
            // Accessibility screen coordinates and overlay coordinates both start at the display origin.
            val rel = Rect(clipped).apply { offset(-screen.left, -screen.top) }
            val old = World.keyboardPlatform
            if (old?.rect != rel) World.keyboardPlatform = Platform("Keyboard", rel, 1f,
                source = PlatformSource.KEYBOARD_GROUND)
            World.keyboardDetection = KeyboardDetection.VISIBLE
        } catch (e: Exception) {
            World.keyboardPlatform = null
            World.keyboardDetection = KeyboardDetection.UNRELIABLE
            Log.d(TAG, "Keyboard window bounds unavailable", e)
        }
    }

    /**
     * Trailing debounce: each new event pushes the scan back (never earlier-requested scans are lost: the shortest
     * requested delay wins), but a scan is guaranteed within MAX_WAIT so a busy launcher cannot starve it.
     */
    private fun schedule(delayMs: Long) {
        val now = SystemClock.uptimeMillis()
        if (!pending) { pending = true; firstPendingAt = now; pendingDelay = delayMs } else pendingDelay = min(pendingDelay, delayMs)
        handler.removeCallbacks(scanTask)
        handler.postDelayed(scanTask, min(pendingDelay, max(0L, MAX_WAIT - (now - firstPendingAt))))
    }

    private fun scan() {
        val root = rootInActiveWindow
        if (root == null) { onRootMissing(); return }
        rootLoss.onRootAvailable()
        handler.removeCallbacks(rootGraceExpired); graceTimerArmed = false
        try {
            val pkg = root.packageName?.toString().orEmpty()
            World.foreground = pkg
            if (pkg !in launchers) { leaveHome(); return }
            homeActive = true

            val b: Rect = ScreenMetrics.bounds(wm)
            val screen = Box(b.left, b.top, b.right, b.bottom)
            val debug = IconDebug.enabled(this)
            val tree = NodeSnapshotter(screen).snapshot(root)
            val report = if (tree == null) DetectionReport(emptyList(), emptyList())
            else IconDetector.detect(tree, DetectorConfig(resources.displayMetrics.density, screen, collectRejected = debug))
            publish(report, debug)
        } finally {
            NodeSnapshotter.release(root)
        }
    }

    /**
     * rootInActiveWindow was null. Usually a transition, so the cached platforms survive a bounded grace period (no
     * flicker from a momentary null) while the scan is retried; when the period ends they are dropped, so the pet never
     * keeps jumping at coordinates that may be long gone. A successful scan afterwards restores platforms normally.
     */
    private fun onRootMissing() {
        val d = rootLoss.onRootMissing(SystemClock.uptimeMillis())
        when (d.step) {
            RootLossTracker.Step.KEEP_AND_RETRY -> {
                if (!graceTimerArmed) { graceTimerArmed = true; handler.postDelayed(rootGraceExpired, rootLoss.graceMs) }
                schedule(d.retryInMs)
            }
            RootLossTracker.Step.INVALIDATE -> {
                handler.removeCallbacks(rootGraceExpired); graceTimerArmed = false
                Log.w(TAG, "Accessibility root unavailable for ${rootLoss.graceMs} ms: dropping ${World.platforms.size} cached platforms")
                homeActive = false          // cannot confirm the launcher is in front; the next window event re-checks
                invalidatePlatforms()
            }
            RootLossTracker.Step.ALREADY_INVALID -> {}
        }
    }

    private fun invalidatePlatforms() {
        lastSignature = 0
        if (World.platforms.isNotEmpty()) World.platforms = emptyList()
        debugOverlay?.hide()
    }

    private fun leaveHome() {
        homeActive = false
        invalidatePlatforms()
    }

    private fun publish(report: DetectionReport, debug: Boolean) {
        World.scanIcons = report.accepted.size                  // scan completed on a launcher screen (status only)
        var sig = 17
        for (a in report.accepted) sig = sig * 31 + a.iconBounds.hashCode()
        sig = sig * 31 + report.rejected.size + 1               // never 0
        if (sig == lastSignature) return                        // same layout as the cached result: nothing to redo
        lastSignature = sig

        World.platforms = report.accepted.map {
            Platform(it.label.orEmpty(), Rect(it.iconBounds.l, it.iconBounds.t, it.iconBounds.r, it.iconBounds.b), it.confidence, it.method)
        }
        if (debug) {
            val ov = debugOverlay ?: DebugOverlay(this).also { debugOverlay = it }
            ov.show(report)
            for (a in report.accepted) Log.d(TAG, "ACCEPT ${a.label} icon=${a.iconBounds} container=${a.containerBounds} label=${a.labelBounds} ${a.method} %.2f".format(a.confidence))
            for (x in report.rejected) Log.d(TAG, "REJECT ${x.label} bounds=${x.bounds} label=${x.labelBounds} reason=${x.reason}")
        } else if (debugOverlay != null) { debugOverlay?.hide(); debugOverlay = null }
    }

    private companion object {
        const val TAG = "MimoIcons"
        const val DELAY_WINDOW = 150L      // window change / rotation: user is waiting to see the pet land
        const val DELAY_SCROLL = 350L      // wait for the page swipe to settle
        const val DELAY_CONTENT = 700L     // generic layout churn: be lazy
        const val MAX_WAIT = 2000L
        // CONTENT_CHANGE_TYPE_TEXT (2) | CONTENT_DESCRIPTION (4) | STATE_DESCRIPTION (0x40, API 30)
        const val TEXT_ONLY = 0x2 or 0x4 or 0x40
    }
}
