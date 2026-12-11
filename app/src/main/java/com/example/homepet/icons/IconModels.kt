package com.example.homepet.icons

/**
 * Plain integer rectangle used by the detector. The detector deliberately avoids android.graphics.Rect so it
 * can be unit-tested on the JVM (the project's unit tests run without Robolectric). Converted at the edges.
 */
class Box(val l: Int, val t: Int, val r: Int, val b: Int) {
    val w get() = r - l
    val h get() = b - t
    val cx get() = (l + r) / 2f
    val cy get() = (t + b) / 2f
    val area get() = maxOf(0, w).toLong() * maxOf(0, h)
    fun isEmpty() = w <= 0 || h <= 0
    fun intersect(o: Box) = Box(maxOf(l, o.l), maxOf(t, o.t), minOf(r, o.r), minOf(b, o.b))
    fun overlapArea(o: Box): Long { val i = intersect(o); return if (i.isEmpty()) 0L else i.area }
    fun contains(x: Float, y: Float) = x >= l && x <= r && y >= t && y <= b
    override fun toString() = "[$l,$t,$r,$b]"
    override fun equals(other: Any?) = other is Box && l == other.l && t == other.t && r == other.r && b == other.b
    override fun hashCode() = ((l * 31 + t) * 31 + r) * 31 + b
}

enum class DetectionMethod {
    /** A real image node (ImageView etc.) with its own bounds: best case. */
    ACCESSIBILITY_IMAGE_NODE,
    /** A non-text visual node (custom view) found through the parent/child hierarchy. */
    ACCESSIBILITY_VISUAL_NODE,
    /** Icon rectangle derived from container geometry (optionally minus a known separate label). */
    GEOMETRIC_ESTIMATION,
    /** Reserved. Not implemented: it would need a screenshot capability (see the final report). */
    COMPUTER_VISION
}

/**
 * One accepted app icon. [iconBounds] is the visual icon only, never the label.
 * (packageName from the proposed model is intentionally absent: launchers don't expose it through accessibility
 * and resolving it would need QUERY_ALL_PACKAGES.)
 */
class DetectedAppIcon(
    val label: String?,
    val iconBounds: Box,
    val containerBounds: Box?,
    val labelBounds: Box?,
    val confidence: Float,
    val method: DetectionMethod
)

/** An item that looked like an app icon but was refused. Only collected in debug mode. */
class RejectedItem(val label: String?, val bounds: Box, val labelBounds: Box?, val reason: String)

class DetectionReport(val accepted: List<DetectedAppIcon>, val rejected: List<RejectedItem>)

/**
 * Minimal, immutable-ish copy of one accessibility node. Built once per scan by NodeSnapshotter, used by the
 * detector, then dropped. Only what the detector needs is kept (text is clipped; nothing is stored long-term).
 */
class UiNode(
    val cls: String,
    val text: String,
    val desc: String,
    val box: Box,
    val clickable: Boolean,
    val children: List<UiNode>
) {
    /** Set by the detector once the node belongs to an accepted/handled item. */
    var used = false
    val hasText get() = text.isNotEmpty()
}
