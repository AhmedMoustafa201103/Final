package com.example.homepet

/** Why the overlay is not running although it was asked to. Read by the UI (Home / Settings). */
enum class OverlayFailure {
    NONE,
    /** "Display over other apps" is not granted (never was, or was revoked while Mimo was running). */
    PERMISSION_REVOKED,
    /** WindowManager refused to attach/update the view for a reason other than the permission. */
    WINDOW_ERROR
}

/**
 * Decides what a failed WindowManager.updateViewLayout means. Permission loss is fatal at once; any other failure is
 * tolerated while it looks transient and treated as fatal when it persists. Pure Kotlin: unit tested on the JVM.
 */
internal class OverlayErrorTracker(private val maxConsecutive: Int = MAX_CONSECUTIVE) {
    enum class Verdict { TOLERATE, STOP_PERMISSION, STOP_ERROR }

    var consecutive = 0
        private set

    fun onSuccess() { consecutive = 0 }

    fun onError(permissionGranted: Boolean): Verdict {
        consecutive++
        return when {
            !permissionGranted -> Verdict.STOP_PERMISSION
            consecutive >= maxConsecutive -> Verdict.STOP_ERROR
            else -> Verdict.TOLERATE
        }
    }

    companion object { const val MAX_CONSECUTIVE = 30 }   // ~1 s of failed updates at the 33 ms tick
}
