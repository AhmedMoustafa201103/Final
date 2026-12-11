package com.example.homepet.icons

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import android.view.WindowManager

/**
 * Debug-only visualisation (never created unless IconDebug.enabled). Uses an accessibility overlay window, so it needs
 * no extra permission, is not touchable, and shares the pet's coordinate system (see ScreenMetrics.overlayParams).
 *
 * Legend: green box = accepted icon (orange when confidence < 0.9), cyan bar = the platform's top edge (where the
 * feet go), yellow box = label bounds (dashed yellow = estimated), grey dashed = container, red dashed = rejected.
 */
internal class DebugOverlay(private val service: AccessibilityService) {
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var view: DebugView? = null

    fun show(report: DetectionReport) {
        val v = view ?: DebugView(service).also {
            val lp = ScreenMetrics.overlayParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            )
            try { wm.addView(it, lp); view = it } catch (_: Exception) { return }
        }
        v.report = report
        v.invalidate()
    }

    fun hide() {
        view?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        view = null
    }

    private class DebugView(ctx: Context) : View(ctx) {
        var report: DetectionReport? = null
        private val d = resources.displayMetrics.density
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dash = DashPathEffect(floatArrayOf(8f * d, 6f * d), 0f)
        private val r = Rect()

        private fun stroke(c: Int, w: Float, dashed: Boolean = false) {
            p.style = Paint.Style.STROKE; p.color = c; p.strokeWidth = w * d; p.pathEffect = if (dashed) dash else null
        }
        private fun box(cv: Canvas, b: Box) = cv.drawRect(b.l.toFloat(), b.t.toFloat(), b.r.toFloat(), b.b.toFloat(), p)

        override fun onDraw(cv: Canvas) {
            val rep = report ?: return
            p.textSize = 10f * d
            for (x in rep.rejected) {
                stroke(0xFFE53935.toInt(), 1.5f, true); box(cv, x.bounds)
                x.labelBounds?.let { stroke(0xFFFDD835.toInt(), 1f, true); box(cv, it) }
                p.style = Paint.Style.FILL; p.pathEffect = null; p.color = 0xFFE53935.toInt()
                cv.drawText("✗ " + x.reason.take(34), x.bounds.l.toFloat(), x.bounds.b + 11f * d, p)
            }
            for (a in rep.accepted) {
                a.containerBounds?.let { stroke(0x88888888.toInt(), 1f, true); box(cv, it) }
                a.labelBounds?.let {
                    stroke(0xFFFDD835.toInt(), 1.5f, a.method == DetectionMethod.GEOMETRIC_ESTIMATION); box(cv, it)
                }
                stroke(if (a.confidence >= 0.9f) 0xFF43A047.toInt() else 0xFFFB8C00.toInt(), 2f); box(cv, a.iconBounds)
                stroke(0xFF00E5FF.toInt(), 4f)                                   // the surface the feet stand on
                cv.drawLine(a.iconBounds.l.toFloat(), a.iconBounds.t.toFloat(), a.iconBounds.r.toFloat(), a.iconBounds.t.toFloat(), p)
                p.style = Paint.Style.FILL; p.pathEffect = null; p.color = 0xFF00E5FF.toInt()
                cv.drawCircle(a.iconBounds.cx, a.iconBounds.t.toFloat(), 3f * d, p)
                p.color = 0xFF000000.toInt()
                cv.drawText("%s %.2f".format(a.method.name.removePrefix("ACCESSIBILITY_").take(8), a.confidence),
                    a.iconBounds.l + 2f * d, a.iconBounds.t + 12f * d, p)
            }
        }
    }
}
