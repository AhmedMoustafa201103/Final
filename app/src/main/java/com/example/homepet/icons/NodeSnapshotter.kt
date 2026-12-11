package com.example.homepet.icons

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Copies the visible part of an accessibility tree into UiNode objects for the detector.
 * - Prunes invisible / off-screen subtrees (other launcher pages, hidden panels), which is most of the savings.
 * - Hard caps on depth and node count so a pathological tree cannot stall the main thread.
 * - Text is clipped, password fields are skipped, and the copy is discarded right after detection.
 */
internal class NodeSnapshotter(private val screen: Box) {
    private var budget = MAX_NODES
    private val r = Rect()

    fun snapshot(n: AccessibilityNodeInfo, depth: Int = 0): UiNode? {
        if (depth > MAX_DEPTH || budget <= 0 || !n.isVisibleToUser) return null
        n.getBoundsInScreen(r)
        if (r.isEmpty) return null
        val box = Box(r.left, r.top, r.right, r.bottom)
        if (box.overlapArea(screen) == 0L) return null
        budget--
        val count = n.childCount
        val kids = ArrayList<UiNode>(count.coerceAtLeast(0))
        for (i in 0 until count) {
            val c = n.getChild(i) ?: continue
            try { snapshot(c, depth + 1)?.let { kids.add(it) } } finally { release(c) }
        }
        val secret = n.isPassword
        return UiNode(
            n.className?.toString().orEmpty(),
            if (secret) "" else n.text?.toString()?.trim().orEmpty().take(CLIP),
            if (secret) "" else n.contentDescription?.toString()?.trim().orEmpty().take(CLIP),
            box, n.isClickable, kids
        )
    }

    companion object {
        private const val MAX_NODES = 1500
        private const val MAX_DEPTH = 40
        private const val CLIP = 64

        @Suppress("DEPRECATION")
        fun release(n: AccessibilityNodeInfo) { if (Build.VERSION.SDK_INT < 33) n.recycle() }
    }
}
