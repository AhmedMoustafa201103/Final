package com.example.homepet.icons

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class DetectorConfig(
    val density: Float,
    val screen: Box,
    /** Debug only: also report what was refused, and why. Off in normal use (saves allocations + avoids keeping text). */
    val collectRejected: Boolean = false,
    /** Allow icon rectangles derived from geometry. They always score lower than directly detected visuals. */
    val allowGeometric: Boolean = true,
    val minConfidence: Float = 0.4f
)

/**
 * Finds app icons in a snapshot of a launcher's accessibility tree and returns the *icon* rectangle, never the
 * label or the label+icon container. Pure Kotlin (no Android types) so it can be unit tested on the JVM.
 *
 * Order of evidence, strongest first:
 *  1. an image node inside/next to a label               -> ACCESSIBILITY_IMAGE_NODE   (0.95)
 *  2. a non-text visual leaf found through the hierarchy -> ACCESSIBILITY_VISUAL_NODE  (0.80)
 *  3. container minus a separately exposed label          -> GEOMETRIC_ESTIMATION       (0.60)
 *  4. a combined icon+label node, strictly gated          -> GEOMETRIC_ESTIMATION       (0.45-0.50)
 * Anything that is only a label, or whose layout is not predictable, is rejected rather than guessed.
 */
object IconDetector {
    private const val MIN_ITEM_DP = 24f
    private const val MAX_ITEM_W_DP = 140f
    private const val MAX_ITEM_H_DP = 170f
    private const val MIN_ICON_DP = 24f
    private const val MAX_ICON_DP = 120f
    private const val MAX_LABEL_CHARS = 40
    private const val MAX_DESCENT = 4
    private const val SQUARE_MAX_ASPECT = 1.05f      // h/w up to this still counts as an icon-only (square) node

    fun detect(root: UiNode, cfg: DetectorConfig): DetectionReport {
        val run = Run(cfg)
        run.visit(root)
        return DetectionReport(run.accepted, run.rejected)
    }

    // --- class heuristics (launchers use custom classes, so these are hints, not guarantees) ---
    internal fun isImage(cls: String) = cls.contains("Image")
    internal fun isTextClass(cls: String) =
        !isImage(cls) && (cls.contains("TextView") || cls.endsWith(".Button") || cls.contains("EditText"))
    private fun isLayoutClass(cls: String) =
        cls.endsWith("Layout") || cls.endsWith("ViewGroup") || cls.contains("RecyclerView") ||
            cls.contains("ScrollView") || cls.contains("ViewPager") || cls.contains("WebView") || cls.contains("ListView")

    private class Run(val cfg: DetectorConfig) {
        val accepted = ArrayList<DetectedAppIcon>()
        val rejected = ArrayList<RejectedItem>()
        private val d = cfg.density
        private fun dp(px: Int) = px / d
        private fun px(dp: Float) = (dp * d).toInt()

        fun visit(n: UiNode) {
            if (n.box.isEmpty() || n.box.overlapArea(cfg.screen) == 0L) return
            val wd = dp(n.box.w); val hd = dp(n.box.h)
            if (!n.used && wd in MIN_ITEM_DP..MAX_ITEM_W_DP && hd in MIN_ITEM_DP..MAX_ITEM_H_DP) {
                val labels = ArrayList<UiNode>(2)
                collectText(n, labels, 2, 0)
                if (labels.size <= 1 && (labels.size == 1 || n.desc.isNotEmpty())) {
                    if (handleItem(n, labels.firstOrNull())) return
                }
            }
            for (c in n.children) visit(c)
            pairSiblings(n)
        }

        private fun collectText(n: UiNode, out: MutableList<UiNode>, limit: Int, depth: Int) {
            if (out.size >= limit || depth > 8) return
            if (n.hasText) out.add(n)
            for (c in n.children) collectText(c, out, limit, depth + 1)
        }

        private fun markUsed(n: UiNode) { n.used = true; for (c in n.children) markUsed(c) }

        /** @return true when the node was consumed (accepted, or rejected as a look-alike); false to keep descending. */
        private fun handleItem(n: UiNode, label: UiNode?): Boolean {
            val labelText = (label?.text ?: n.desc).trim()
            if (labelText.isEmpty() || labelText.length > MAX_LABEL_CHARS) return false

            // 0. The node itself is the icon (image with a content description, no separate text).
            if (label == null && n.children.isEmpty()) {
                if (isImage(n.cls)) return accept(n, labelText, n.box, n.box, null, 0.90f, DetectionMethod.ACCESSIBILITY_IMAGE_NODE)
                val aspect = n.box.h.toFloat() / n.box.w
                // Only a (nearly) square leaf is "the icon itself". A leaf clearly taller than wide may be icon + label
                // exposed as one node, so taking its whole box would put the label strip inside the platform: it falls
                // through to the combined-node gate below, which estimates the icon conservatively or rejects it.
                if (!isLayoutClass(n.cls) && !isTextClass(n.cls) && aspect in 0.75f..SQUARE_MAX_ASPECT)
                    return accept(n, labelText, n.box, n.box, null, 0.75f, DetectionMethod.ACCESSIBILITY_VISUAL_NODE)
            }

            // 1. A real visual descendant that does not contain/overlap the label.
            pickVisual(n, label)?.let { v ->
                val img = isImage(v.cls)
                val aspect = v.box.w.toFloat() / v.box.h
                var conf = if (img) 0.95f else 0.80f
                if (aspect !in 0.85f..1.2f) conf -= 0.10f
                return accept(n, labelText, v.box, n.box, label?.box?.takeIf { label !== n }, conf,
                    if (img) DetectionMethod.ACCESSIBILITY_IMAGE_NODE else DetectionMethod.ACCESSIBILITY_VISUAL_NODE)
            }

            // 2. Label exposed as its own node, icon not exposed: icon = container area above the label.
            if (label != null && label !== n && label.box.cy > n.box.cy && label.box.t > n.box.t) {
                val avail = label.box.t - n.box.t
                if (dp(avail) >= MIN_ICON_DP) {
                    val pad = (avail * 0.05f).toInt()
                    val side = min(avail - pad, n.box.w)
                    val l = (n.box.cx - side / 2f).toInt()
                    val icon = Box(l, n.box.t + pad, l + side, n.box.t + pad + side)
                    return acceptEstimate(n, labelText, icon, label.box, 0.60f)
                }
                return reject(n, labelText, "label exposed separately but no room above it for an icon", label.box, leafOnly = false)
            }

            // 3. Combined icon+label node (BubbleTextView-style): only when the layout strongly supports an estimate.
            if (n.children.any { dp(max(it.box.w, it.box.h)) >= MIN_ICON_DP }) return false   // has real children we could not use: descend
            val aspect = n.box.h.toFloat() / n.box.w
            if (aspect < 0.95f) return false                       // wide + short = looks like a label; let sibling pairing decide
            val textual = isTextClass(n.cls)
            if (!textual && !n.clickable) return reject(n, labelText, "combined node is neither text-like nor clickable", null)
            if (aspect > 1.7f) return reject(n, labelText, "combined node too tall to estimate (aspect %.2f)".format(aspect), null)
            if (dp(n.box.w) < 40f) return reject(n, labelText, "combined node too narrow to estimate", null)
            val side = min(0.72f * n.box.w, 0.62f * n.box.h).toInt()
            if (dp(side) < 28f) return reject(n, labelText, "estimated icon too small (%.0fdp)".format(dp(side)), null)
            val pad = (0.06f * n.box.h).coerceIn(px(2f).toFloat(), px(8f).toFloat()).toInt()
            val l = (n.box.cx - side / 2f).toInt()
            val icon = Box(l, n.box.t + pad, l + side, n.box.t + pad + side)
            val estLabel = Box(n.box.l, icon.b, n.box.r, n.box.b)  // estimated only (debug display)
            val conf = if (textual && n.clickable && aspect in 1.05f..1.5f) 0.50f else 0.45f
            return acceptEstimate(n, labelText, icon, estLabel, conf)
        }

        /** Best visual descendant of [n]: image classes first, then non-text, non-layout leaves; never the label. */
        private fun pickVisual(n: UiNode, label: UiNode?): UiNode? {
            var best: UiNode? = null
            fun consider(v: UiNode, depth: Int) {
                if (depth > MAX_DESCENT || v === label) return
                if (isVisualCandidate(v, n, label)) {
                    val b = best
                    if (b == null || rank(v) > rank(b)) best = v
                }
                for (c in v.children) consider(c, depth + 1)
            }
            for (c in n.children) consider(c, 1)
            return best
        }

        private fun rank(v: UiNode): Long = (if (isImage(v.cls)) 1L shl 40 else 0L) + v.box.area

        private fun isVisualCandidate(v: UiNode, container: UiNode, label: UiNode?): Boolean {
            if (v.hasText || isTextClass(v.cls) || v.box.isEmpty()) return false
            if (!isImage(v.cls) && (v.children.isNotEmpty() || isLayoutClass(v.cls))) return false
            if (dp(v.box.w) < MIN_ICON_DP || dp(v.box.h) < MIN_ICON_DP) return false          // badges, dots
            if (dp(v.box.w) > MAX_ICON_DP || dp(v.box.h) > MAX_ICON_DP) return false
            if (v.box.w > container.box.w + 2 || v.box.h > container.box.h + 2) return false
            val aspect = v.box.w.toFloat() / v.box.h
            if (aspect !in 0.6f..1.6f) return false
            if (label != null && label !== container) {
                val ov = v.box.overlapArea(label.box)
                if (ov > 0.2 * label.box.area || ov > 0.2 * v.box.area) return false
                if (v.box.contains(label.box.cx, label.box.cy)) return false                   // covers the label
            } else if (label === container && v.box.area > 0.9 * container.box.area) {
                return false
            }
            return true
        }

        /** Icon and label as separate siblings under one parent (no container node of their own). */
        private fun pairSiblings(p: UiNode) {
            if (p.children.isEmpty()) return
            val labels = p.children.filter {
                !it.used && it.hasText && it.children.isEmpty() && it.text.length <= MAX_LABEL_CHARS &&
                    dp(it.box.w) >= MIN_ITEM_DP && dp(it.box.h) in 8f..60f && it.box.overlapArea(cfg.screen) > 0
            }.sortedBy { it.box.t }
            if (labels.isEmpty()) return
            val visuals = p.children.filter {
                !it.used && !it.box.isEmpty() && isVisualCandidate(it, p.copyBoundsOnly(), null)
            }
            for (lab in labels) {
                var best: UiNode? = null; var bestGap = Int.MAX_VALUE
                for (v in visuals) {
                    if (v.used) continue
                    val overlapW = min(v.box.r, lab.box.r) - max(v.box.l, lab.box.l)
                    if (overlapW < 0.5f * min(v.box.w, lab.box.w)) continue
                    val gap = lab.box.t - v.box.b
                    if (gap < -0.15f * v.box.h || gap > px(20f)) continue
                    if (abs(gap) < bestGap) { best = v; bestGap = abs(gap) }
                }
                val v = best
                if (v != null) {
                    v.used = true; lab.used = true
                    val img = isImage(v.cls)
                    val container = Box(min(v.box.l, lab.box.l), v.box.t, max(v.box.r, lab.box.r), max(v.box.b, lab.box.b))
                    add(lab.text, v.box, container, lab.box, if (img) 0.92f else 0.78f,
                        if (img) DetectionMethod.ACCESSIBILITY_IMAGE_NODE else DetectionMethod.ACCESSIBILITY_VISUAL_NODE)
                } else if (cfg.collectRejected) {
                    rejected.add(RejectedItem(lab.text, lab.box, lab.box, "text node with no visual sibling above it (label is never a platform)"))
                }
            }
        }

        // The sibling-visual test needs a container box only for the size sanity check; use the parent's.
        private fun UiNode.copyBoundsOnly() = UiNode("", "", "", box, false, emptyList())

        private fun accept(n: UiNode, label: String, icon: Box, container: Box, labelBox: Box?, conf: Float, m: DetectionMethod): Boolean {
            markUsed(n)
            return add(label, icon, container, labelBox, conf, m)
        }

        private fun acceptEstimate(n: UiNode, label: String, icon: Box, labelBox: Box?, conf: Float): Boolean {
            if (!cfg.allowGeometric) return reject(n, label, "geometric estimation disabled", labelBox)
            markUsed(n)
            return add(label, icon, n.box, labelBox, conf, DetectionMethod.GEOMETRIC_ESTIMATION)
        }

        private fun reject(n: UiNode, label: String, why: String, labelBox: Box?, leafOnly: Boolean = true): Boolean {
            if (leafOnly && n.children.isNotEmpty()) return false
            if (cfg.collectRejected) rejected.add(RejectedItem(label, n.box, labelBox, why))
            return true
        }

        /** Final gate shared by every path: size sanity, on-screen clipping, confidence, de-duplication. */
        private fun add(label: String, icon: Box, container: Box?, labelBox: Box?, conf: Float, m: DetectionMethod): Boolean {
            fun no(why: String): Boolean {
                if (cfg.collectRejected) rejected.add(RejectedItem(label, icon, labelBox, why))
                return true
            }
            if (icon.isEmpty()) return no("empty icon bounds")
            if (dp(icon.w) > MAX_ICON_DP || dp(icon.h) > MAX_ICON_DP) return no("icon rectangle too large")
            if (conf < cfg.minConfidence) return no("confidence %.2f below %.2f".format(conf, cfg.minConfidence))
            val vis = icon.intersect(cfg.screen)
            if (vis.isEmpty() || vis.area < 0.6 * icon.area) return no("icon mostly off-screen")
            for (a in accepted) {
                val inter = a.iconBounds.overlapArea(vis)
                if (inter > 0.8 * min(a.iconBounds.area, vis.area)) return no("duplicate of an icon already accepted")
            }
            accepted.add(DetectedAppIcon(label.take(MAX_LABEL_CHARS), vis, container, labelBox, conf, m))
            return true
        }
    }
}
