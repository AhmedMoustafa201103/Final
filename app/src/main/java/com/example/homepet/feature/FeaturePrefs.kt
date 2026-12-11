package com.example.homepet.feature

import android.content.Context
import android.content.SharedPreferences

/**
 * Settings for the shake + music features. Same persistence mechanism as the rest of the app (SharedPreferences);
 * PetService listens for changes so toggles apply immediately without restarting the overlay.
 */
class FeaturePrefs(ctx: Context) {
    val prefs: SharedPreferences = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    var shakeEnabled: Boolean
        get() = prefs.getBoolean(K_SHAKE, true)
        set(v) { prefs.edit().putBoolean(K_SHAKE, v).apply() }

    /** 0 = needs a hard shake, 1 = reacts to a gentle one. */
    var shakeSensitivity: Float
        get() = prefs.getFloat(K_SENS, 0.5f).coerceIn(0f, 1f)
        set(v) { prefs.edit().putFloat(K_SENS, v.coerceIn(0f, 1f)).apply() }

    var shakeCooldownSec: Int
        get() = prefs.getInt(K_COOLDOWN, 4).coerceIn(2, 15)
        set(v) { prefs.edit().putInt(K_COOLDOWN, v.coerceIn(2, 15)).apply() }

    /** On: stronger shakes play longer reaction sequences. Off: every shake plays the short one. */
    var shakeIntensity: Boolean
        get() = prefs.getBoolean(K_INTENSITY, true)
        set(v) { prefs.edit().putBoolean(K_INTENSITY, v).apply() }

    var musicEnabled: Boolean
        get() = prefs.getBoolean(K_MUSIC, true)
        set(v) { prefs.edit().putBoolean(K_MUSIC, v).apply() }

    var keyboardEnabled: Boolean
        get() = prefs.getBoolean(K_KEYBOARD, true)
        set(v) { prefs.edit().putBoolean(K_KEYBOARD, v).apply() }

    companion object {
        const val NAME = "mimo_features"
        private const val K_SHAKE = "shake_enabled"
        private const val K_SENS = "shake_sensitivity"
        private const val K_COOLDOWN = "shake_cooldown_s"
        private const val K_INTENSITY = "shake_intensity"
        private const val K_MUSIC = "music_enabled"
        private const val K_KEYBOARD = "keyboard_enabled"
    }
}
