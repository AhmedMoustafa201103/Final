package com.example.homepet.icons

import org.junit.Assert.*
import org.junit.Test

/** Layouts are described in dp and scaled, so the same scenario runs at several screen densities. */
class IconDetectorTest {
    private val IMG = "android.widget.ImageView"
    private val TXT = "android.widget.TextView"
    private val BTV = "com.android.launcher3.BubbleTextView"
    private val FRAME = "android.widget.FrameLayout"

    private class Ctx(val d: Float) {
        fun px(dp: Float) = (dp * d).toInt()
        fun box(l: Float, t: Float, w: Float, h: Float) = Box(px(l), px(t), px(l + w), px(t + h))
        val screen = Box(0, 0, px(360f), px(780f))
    }

    private fun node(cls: String, box: Box, text: String = "", desc: String = "", clickable: Boolean = false, kids: List<UiNode> = emptyList()) =
        UiNode(cls, text, desc, box, clickable, kids)

    private fun run(c: Ctx, root: UiNode, geometric: Boolean = true, rejected: Boolean = false) =
        IconDetector.detect(root, DetectorConfig(c.d, c.screen, collectRejected = rejected, allowGeometric = geometric))

    private val densities = floatArrayOf(1f, 2f, 2.625f, 3.5f)

    /** The core guarantee: whatever is detected never sits on, or overlaps, the label. */
    private fun assertNotOnLabel(ic: DetectedAppIcon) {
        val lb = ic.labelBounds ?: return
        assertTrue("icon ${ic.iconBounds} must end above label $lb", ic.iconBounds.b <= lb.t + 1)
        assertEquals(0L, ic.iconBounds.overlapArea(lb))
    }

    private fun cellWithImage(c: Ctx, x: Float, y: Float, label: String = "Maps"): UiNode {
        val img = node(IMG, c.box(x + 12, y + 4, 56f, 56f))
        val lab = node(TXT, c.box(x, y + 64, 80f, 20f), text = label)
        return node(FRAME, c.box(x, y, 80f, 90f), clickable = true, kids = listOf(img, lab))
    }

    @Test fun separateImageAndLabelNodes_usesImageBounds() {
        for (d in densities) {
            val c = Ctx(d)
            val cell = cellWithImage(c, 20f, 100f)
            val root = node(FRAME, c.screen, kids = listOf(cell))
            val r = run(c, root)
            assertEquals(1, r.accepted.size)
            val ic = r.accepted[0]
            assertEquals(DetectionMethod.ACCESSIBILITY_IMAGE_NODE, ic.method)
            assertEquals(c.box(32f, 104f, 56f, 56f), ic.iconBounds)
            assertTrue(ic.confidence >= 0.9f)
            assertEquals("Maps", ic.label)
            assertNotOnLabel(ic)
        }
    }

    @Test fun iconAndLabelAsSiblingsWithoutContainer_arePaired() {
        for (d in densities) {
            val c = Ctx(d)
            val img = node(IMG, c.box(32f, 104f, 56f, 56f))
            val lab = node(TXT, c.box(20f, 164f, 80f, 20f), text = "Clock")
            val grid = node("com.android.launcher3.CellLayout", c.screen, kids = listOf(img, lab))
            val r = run(c, grid)
            assertEquals(1, r.accepted.size)
            assertEquals(img.box, r.accepted[0].iconBounds)
            assertEquals(DetectionMethod.ACCESSIBILITY_IMAGE_NODE, r.accepted[0].method)
            assertNotOnLabel(r.accepted[0])
        }
    }

    @Test fun combinedNode_isEstimated_withLowerConfidence_andStaysAboveLabelArea() {
        for (d in densities) {
            val c = Ctx(d)
            val cell = node(BTV, c.box(20f, 100f, 80f, 96f), text = "Camera", clickable = true)
            val r = run(c, node(FRAME, c.screen, kids = listOf(cell)))
            assertEquals(1, r.accepted.size)
            val ic = r.accepted[0]
            assertEquals(DetectionMethod.GEOMETRIC_ESTIMATION, ic.method)
            assertTrue(ic.confidence < 0.6f)
            // top edge is at the top of the cell; icon never reaches the bottom label strip
            assertTrue(ic.iconBounds.t - cell.box.t <= c.px(8f))
            assertTrue("icon must stay in the upper part of the cell", ic.iconBounds.b <= cell.box.t + 0.75f * cell.box.h)
            assertTrue(ic.iconBounds.l >= cell.box.l && ic.iconBounds.r <= cell.box.r)
            assertNotOnLabel(ic)
        }
    }

    @Test fun combinedEstimate_isDisabledByConfig() {
        val c = Ctx(2f)
        val cell = node(BTV, c.box(20f, 100f, 80f, 96f), text = "Camera", clickable = true)
        val r = run(c, node(FRAME, c.screen, kids = listOf(cell)), geometric = false, rejected = true)
        assertTrue(r.accepted.isEmpty())
        assertTrue(r.rejected.any { it.reason.contains("disabled") })
    }

    @Test fun labelOnlyNode_isNeverAPlatform() {
        for (d in densities) {
            val c = Ctx(d)
            val lab = node(TXT, c.box(20f, 164f, 90f, 30f), text = "Settings", clickable = true)   // wide + short
            val r = run(c, node(FRAME, c.screen, kids = listOf(lab)), rejected = true)
            assertTrue(r.accepted.isEmpty())
            assertTrue(r.rejected.isNotEmpty())
        }
    }

    @Test fun customVisualNode_isAcceptedAsVisual_belowImageConfidence() {
        val c = Ctx(2.75f)
        val vis = node("com.vendor.launcher.IconView", c.box(32f, 104f, 56f, 56f))
        val lab = node(TXT, c.box(20f, 164f, 80f, 20f), text = "Files")
        val cell = node(FRAME, c.box(20f, 100f, 80f, 90f), clickable = true, kids = listOf(vis, lab))
        val r = run(c, node(FRAME, c.screen, kids = listOf(cell)))
        assertEquals(1, r.accepted.size)
        assertEquals(DetectionMethod.ACCESSIBILITY_VISUAL_NODE, r.accepted[0].method)
        assertTrue(r.accepted[0].confidence < 0.95f)
        assertEquals(vis.box, r.accepted[0].iconBounds)
    }

    @Test fun badgeIsIgnored_largestImageWins() {
        val c = Ctx(3f)
        val img = node(IMG, c.box(32f, 104f, 56f, 56f))
        val badge = node(IMG, c.box(76f, 100f, 12f, 12f))
        val lab = node(TXT, c.box(20f, 164f, 80f, 20f), text = "Mail")
        val cell = node(FRAME, c.box(20f, 100f, 80f, 90f), clickable = true, kids = listOf(badge, img, lab))
        val r = run(c, node(FRAME, c.screen, kids = listOf(cell)))
        assertEquals(img.box, r.accepted.single().iconBounds)
    }

    @Test fun imageCoveringTheLabel_isRejected_thenFallsBackToLabelSubtraction() {
        val c = Ctx(2f)
        val big = node(IMG, c.box(20f, 100f, 80f, 90f))                 // background covering icon AND label
        val lab = node(TXT, c.box(20f, 164f, 80f, 20f), text = "Photos")
        val cell = node(FRAME, c.box(20f, 100f, 80f, 90f), clickable = true, kids = listOf(big, lab))
        val ic = run(c, node(FRAME, c.screen, kids = listOf(cell))).accepted.single()
        assertEquals(DetectionMethod.GEOMETRIC_ESTIMATION, ic.method)
        assertEquals(0.60f, ic.confidence, 0.001f)
        assertNotOnLabel(ic)
    }

    @Test fun iconOnlyImageWithDescription_isAccepted() {
        val c = Ctx(2f)
        val dock = node(IMG, c.box(40f, 700f, 56f, 56f), desc = "Phone", clickable = true)
        val ic = run(c, node(FRAME, c.screen, kids = listOf(dock))).accepted.single()
        assertEquals(dock.box, ic.iconBounds)
        assertEquals("Phone", ic.label)
    }

    @Test fun confidenceOrdering_imageAboveVisualAboveSubtractionAboveCombined() {
        val c = Ctx(2f)
        fun conf(root: UiNode) = run(c, node(FRAME, c.screen, kids = listOf(root))).accepted.single().confidence
        val image = conf(cellWithImage(c, 20f, 100f))
        val visual = conf(node(FRAME, c.box(20f, 100f, 80f, 90f), clickable = true, kids = listOf(
            node("x.IconView", c.box(32f, 104f, 56f, 56f)), node(TXT, c.box(20f, 164f, 80f, 20f), text = "A"))))
        val subtraction = conf(node(FRAME, c.box(20f, 100f, 80f, 90f), clickable = true,
            kids = listOf(node(TXT, c.box(20f, 164f, 80f, 20f), text = "A"))))
        val combined = conf(node(BTV, c.box(20f, 100f, 80f, 96f), text = "A", clickable = true))
        assertTrue(image > visual && visual > subtraction && subtraction > combined)
    }

    @Test fun widgetsAndWideContainers_areNotIcons() {
        val c = Ctx(2f)
        val widget = node(FRAME, c.box(10f, 60f, 300f, 110f), kids = listOf(node(TXT, c.box(20f, 70f, 120f, 40f), text = "10:45")))
        val r = run(c, node(FRAME, c.screen, kids = listOf(widget)))
        assertTrue(r.accepted.isEmpty())
    }

    @Test fun offscreenPages_areIgnored_andPartiallyVisibleIconsAreClipped() {
        val c = Ctx(2f)
        val next = cellWithImage(c, 380f, 100f, "Off")                    // next launcher page, fully off-screen
        val edge = cellWithImage(c, 320f, 300f, "Edge")                   // 40dp of an 80dp cell visible
        val r = run(c, node(FRAME, c.screen, kids = listOf(next, edge)))
        assertTrue(r.accepted.none { it.label == "Off" })
        r.accepted.forEach { assertTrue(it.iconBounds.r <= c.screen.r) }
    }

    @Test fun rejectedListIsOnlyBuiltInDebugMode() {
        val c = Ctx(2f)
        val lab = node(TXT, c.box(20f, 164f, 90f, 30f), text = "Settings")
        val root = node(FRAME, c.screen, kids = listOf(lab))
        assertTrue(run(c, root, rejected = false).rejected.isEmpty())
        assertTrue(run(c, root, rejected = true).rejected.isNotEmpty())
    }

    @Test fun manyIconsOnOnePage_allDetectedOnce() {
        val c = Ctx(2.625f)
        val cells = ArrayList<UiNode>()
        for (row in 0 until 5) for (col in 0 until 4)
            cells.add(cellWithImage(c, 8f + col * 88f, 80f + row * 100f, "App$row$col"))
        val r = run(c, node(FRAME, c.screen, kids = cells))
        assertEquals(20, r.accepted.size)
        r.accepted.forEach { assertNotOnLabel(it); assertEquals(DetectionMethod.ACCESSIBILITY_IMAGE_NODE, it.method) }
    }

    // --- combined icon+label exposed as ONE node whose only text is its contentDescription ---

    @Test fun descriptionOnlyNode_withRoomForALabelStrip_isEstimatedNotTakenWholeAsTheIcon() {
        for (d in densities) {
            val c = Ctx(d)
            val cell = node("android.view.View", c.box(20f, 100f, 80f, 92f), desc = "Phone", clickable = true)   // 1.15 tall: icon + label
            val ic = run(c, node(FRAME, c.screen, kids = listOf(cell))).accepted.single()
            assertEquals(DetectionMethod.GEOMETRIC_ESTIMATION, ic.method)
            assertTrue("must not be the whole cell", ic.iconBounds != cell.box)
            assertTrue("icon must stay in the upper part of the cell", ic.iconBounds.b <= cell.box.t + 0.75f * cell.box.h)
            assertTrue(ic.confidence < 0.6f)
        }
    }

    @Test fun descriptionOnlySquareCustomView_isStillTheIconItself() {
        for (d in densities) {
            val c = Ctx(d)
            val v = node("android.view.View", c.box(40f, 700f, 56f, 56f), desc = "Phone", clickable = true)
            val ic = run(c, node(FRAME, c.screen, kids = listOf(v))).accepted.single()
            assertEquals(v.box, ic.iconBounds)
            assertEquals(DetectionMethod.ACCESSIBILITY_VISUAL_NODE, ic.method)
        }
    }

    @Test fun nonClickableDescriptionOnlyView_thatCouldBeIconPlusLabel_isNotInvented() {
        val c = Ctx(2f)
        val v = node("android.view.View", c.box(20f, 100f, 80f, 92f), desc = "Weather")      // not clickable, not text
        val r = run(c, node(FRAME, c.screen, kids = listOf(v)), rejected = true)
        assertTrue(r.accepted.isEmpty())
        assertTrue(r.rejected.isNotEmpty())
    }
}
