package com.example.homepet

import android.graphics.Rect
import com.example.homepet.icons.DetectionMethod

/**
 * A thing the pet can stand on: one home screen icon (screen coordinates).
 * [rect] is the ICON's own bounds (never the label or the icon+label container); its top edge is the surface the
 * feet land on. [confidence]/[method] say how the rectangle was found (lower = estimated, see icons/IconDetector).
 */
class Platform(
    val label: String,
    val rect: Rect,
    val confidence: Float = 1f,
    val method: DetectionMethod = DetectionMethod.ACCESSIBILITY_IMAGE_NODE
)

object World {
    @Volatile var platforms: List<Platform> = emptyList()
    @Volatile var foreground: String = ""   // package in front (used by the conversation update later)

    // Scan health, for the UI only (same process as the accessibility service). Not used by the physics.
    /** IconScanService is bound and running (Android connected it), not merely enabled in Settings. */
    @Volatile var scanConnected: Boolean = false
    /** Icons found by the most recent scan of a launcher screen; -1 = no launcher scan has completed yet. */
    @Volatile var scanIcons: Int = -1
}
