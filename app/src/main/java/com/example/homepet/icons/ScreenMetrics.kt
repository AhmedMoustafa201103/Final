package com.example.homepet.icons

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager

/**
 * One definition of "screen coordinates" shared by icon detection (AccessibilityNodeInfo.getBoundsInScreen) and every
 * overlay window (the pet, the debug overlay). Overlays are laid out against the physical display origin
 * (IN_SCREEN + NO_LIMITS + cutout mode), so status bar, navigation bar and display-cutout insets cannot shift them.
 */
object ScreenMetrics {
    @Suppress("DEPRECATION")
    fun bounds(wm: WindowManager): Rect =
        if (Build.VERSION.SDK_INT >= 30) Rect(wm.currentWindowMetrics.bounds)
        else DisplayMetrics().let { wm.defaultDisplay.getRealMetrics(it); Rect(0, 0, it.widthPixels, it.heightPixels) }

    fun overlayParams(width: Int, height: Int, type: Int, extraFlags: Int): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            width, height, type,
            extraFlags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
}

/** Debug switch for icon detection. Only ever active in debuggable builds, so release builds cannot show it. */
object IconDebug {
    const val PREFS = "mimo_debug"
    const val KEY = "icon_overlay"
    fun available(ctx: Context) = ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
    fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun enabled(ctx: Context) = available(ctx) && prefs(ctx).getBoolean(KEY, false)
    fun set(ctx: Context, on: Boolean) { prefs(ctx).edit().putBoolean(KEY, on).apply() }
}
