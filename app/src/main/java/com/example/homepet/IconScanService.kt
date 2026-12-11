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
import com.example.homepet.icons.ScreenMetrics
import kotlin.math.max
import kotlin.math.min

/**
 * Reads icon positions from the launcher so the pet can treat them as solid ground.
 *
 * Event-driven, never polling: a scan happens only after a window change, a launcher layout change, a scroll that
 * has settled, or a rotation, and is debounced. While another app is in front, its content/scroll events are dropped
 * before any tree access. The previous result stays in World.platforms until a newer scan replaces it (the cache).
 * What is actually an icon (vs a label) is decided in icons/IconDetector.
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

    private val scanTask = Runnable { pending = false; scan() }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == IconDebug.KEY) { lastSignature = 0; schedule(DELAY_WINDOW) }
    }

    override fun onServiceConnected() {
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        launchers = packageManager.queryIntentActivities(home, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }.toSet()
        if (IconDebug.available(this)) IconDebug.prefs(this).registerOnSharedPreferenceChangeListener(prefsListener)
        schedule(DELAY_WINDOW)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        val ev = e ?: return
        val pkg = ev.packageName?.toString() ?: return
        if (pkg == packageName) return
        when (ev.eventType) {
            // Foreground window changed: returning home, opening another app, shade, recents... (cheap early-out in scan)
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> schedule(DELAY_WINDOW)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (!homeActive || pkg !in launchers) return          // another app is busy: ignore without touching the tree
                val t = ev.contentChangeTypes
                if (t != 0 && t and TEXT_ONLY.inv() == 0) return      // clock/weather text ticking: geometry unchanged
                schedule(DELAY_CONTENT)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {                 // launcher page swipe: rescan once it settles
                if (!homeActive || pkg !in launchers) return
                schedule(DELAY_SCROLL)
            }
        }
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)          // rotation / density / display-size change
        lastSignature = 0                                // cached positions are no longer valid
        schedule(DELAY_WINDOW)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        handler.removeCallbacks(scanTask)
        pending = false
        if (IconDebug.available(this)) IconDebug.prefs(this).unregisterOnSharedPreferenceChangeListener(prefsListener)
        debugOverlay?.hide(); debugOverlay = null
        World.platforms = emptyList()
        return super.onUnbind(intent)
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
        val root = rootInActiveWindow ?: return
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

    private fun leaveHome() {
        homeActive = false
        lastSignature = 0
        if (World.platforms.isNotEmpty()) World.platforms = emptyList()
        debugOverlay?.hide()
    }

    private fun publish(report: DetectionReport, debug: Boolean) {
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
