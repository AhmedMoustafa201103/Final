package com.example.homepet.feature

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * Android only lets an app read active media sessions if it owns an ENABLED notification-listener component.
 * This service exists purely to satisfy that requirement: it overrides no notification callbacks, so it never
 * sees notification content. MusicMonitor uses only the media sessions' playback state.
 */
class MimoNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() { MusicAccess.notifyChanged() }
    override fun onListenerDisconnected() { MusicAccess.notifyChanged() }
}

object MusicAccess {
    /** Set by PetService while it runs; called (on the main thread) when access is granted / revoked. */
    @Volatile var onChanged: (() -> Unit)? = null

    fun component(ctx: Context) = ComponentName(ctx.applicationContext, MimoNotificationListener::class.java)

    fun isGranted(ctx: Context): Boolean =
        try { NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName) } catch (_: Exception) { false }

    fun settingsIntent(ctx: Context): Intent =
        if (Build.VERSION.SDK_INT >= 30)
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(ctx).flattenToString())
        else generalSettingsIntent()

    fun generalSettingsIntent() = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    /** Opens the system page; falls back to the general list if the detail page is unavailable. */
    fun openSettings(ctx: Context) {
        try { ctx.startActivity(settingsIntent(ctx)) }
        catch (_: Exception) { try { ctx.startActivity(generalSettingsIntent()) } catch (_: Exception) {} }
    }

    fun notifyChanged() {
        val cb = onChanged ?: return
        Handler(Looper.getMainLooper()).post { cb() }
    }
}
