package com.example.homepet

import android.graphics.Rect
import com.example.homepet.icons.DetectionMethod

/**
 * A thing the pet can stand on (screen coordinates). For APP_ICON, [rect] is the icon bounds only; for a keyboard,
 * it is the accessibility IME window bounds. Its top edge is the one-way surface. Confidence/method describe icon
 * geometry and are not used to infer keyboard position.
 */
class Platform(
    val label: String,
    val rect: Rect,
    val confidence: Float = 1f,
    val method: DetectionMethod = DetectionMethod.ACCESSIBILITY_IMAGE_NODE,
    val source: PlatformSource = PlatformSource.APP_ICON,
    val valid: Boolean = true
)

enum class PlatformSource { SCREEN_GROUND, APP_ICON, KEYBOARD_GROUND }

object World {
    @Volatile var platforms: List<Platform> = emptyList()
    /** Current reliable IME window platform. Kept separate so launcher scans cannot overwrite it. */
    @Volatile var keyboardPlatform: Platform? = null
    @Volatile var keyboardDetection: KeyboardDetection = KeyboardDetection.UNAVAILABLE
    @Volatile var foreground: String = ""   // package in front (used by the conversation update later)

    // Scan health, for the UI only (same process as the accessibility service). Not used by the physics.
    /** IconScanService is bound and running (Android connected it), not merely enabled in Settings. */
    @Volatile var scanConnected: Boolean = false
    /** Icons found by the most recent scan of a launcher screen; -1 = no launcher scan has completed yet. */
    @Volatile var scanIcons: Int = -1
}

enum class KeyboardDetection { UNAVAILABLE, HIDDEN, VISIBLE, UNRELIABLE }
