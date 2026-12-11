package com.example.homepet.feature

import android.content.Context
import android.media.AudioAttributes
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler

enum class MusicState {
    NONE,       // no active media session (or no access)
    STOPPED,    // sessions exist, nothing playing or paused
    PAUSED,     // paused, or only transitional (buffering / skipping)
    PLAYING;    // at least one music session is actually playing

    companion object {
        /** Pure aggregation of the per-session counts, kept separate so it can be unit-tested. */
        fun combine(sessions: Int, playing: Int, pausedLike: Int): MusicState = when {
            sessions <= 0 -> NONE
            playing > 0 -> PLAYING
            pausedLike > 0 -> PAUSED
            else -> STOPPED
        }

        /** Transitional states count as "paused" so a track change / buffering blip is never mistaken for "stopped". */
        fun isPausedLike(playbackState: Int): Boolean = when (playbackState) {
            PlaybackState.STATE_PAUSED, PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING,
            PlaybackState.STATE_SKIPPING_TO_NEXT, PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
            PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> true
            else -> false
        }
    }
}

/**
 * Event-driven music detection through MediaSessionManager. No polling: it only reacts to
 * (a) the list of active sessions changing and (b) each session's playback-state callback.
 * It reads playback state + audio content type only. It never touches audio, metadata or notifications.
 * All callbacks arrive on [main].
 */
class MusicMonitor(private val ctx: Context, private val main: Handler, private val onState: (MusicState) -> Unit) {
    private val msm = ctx.applicationContext.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val component = MusicAccess.component(ctx)
    private val controllers = HashMap<MediaSession.Token, MediaController>()
    private val callbacks = HashMap<MediaSession.Token, MediaController.Callback>()
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    var state: MusicState = MusicState.NONE
        private set
    val running: Boolean get() = sessionsListener != null

    /** Idempotent. Returns false (and reports NONE) when access is missing or the platform refuses. */
    fun start(): Boolean {
        if (running) return true
        val m = msm ?: return false
        if (!MusicAccess.isGranted(ctx)) { publish(MusicState.NONE); return false }
        return try {
            val l = MediaSessionManager.OnActiveSessionsChangedListener { list -> rebind(list ?: emptyList()) }
            m.addOnActiveSessionsChangedListener(l, component, main)
            sessionsListener = l
            rebind(m.getActiveSessions(component))
            true
        } catch (e: Exception) {          // SecurityException when access was revoked, or vendor quirks
            teardown()
            publish(MusicState.NONE)
            false
        }
    }

    /** Unregisters everything. Does not publish a state (the owner decides what a stop means). */
    fun stop() {
        teardown()
        state = MusicState.NONE
    }

    private fun teardown() {
        sessionsListener?.let { try { msm?.removeOnActiveSessionsChangedListener(it) } catch (_: Exception) {} }
        sessionsListener = null
        for ((t, c) in controllers) callbacks[t]?.let { try { c.unregisterCallback(it) } catch (_: Exception) {} }
        controllers.clear(); callbacks.clear()
    }

    private fun rebind(list: List<MediaController>) {
        val seen = HashSet<MediaSession.Token>()
        for (c in list) {
            val t = c.sessionToken
            seen.add(t)
            if (controllers.containsKey(t)) continue
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(s: PlaybackState?) { recompute() }
                override fun onSessionDestroyed() {
                    controllers.remove(t)?.let { old -> callbacks.remove(t)?.let { try { old.unregisterCallback(it) } catch (_: Exception) {} } }
                    recompute()
                }
            }
            try { c.registerCallback(cb, main) } catch (_: Exception) { continue }
            controllers[t] = c; callbacks[t] = cb
        }
        val gone = controllers.keys.filter { it !in seen }
        for (t in gone) {
            val c = controllers.remove(t)
            val cb = callbacks.remove(t)
            if (c != null && cb != null) try { c.unregisterCallback(cb) } catch (_: Exception) {}
        }
        recompute()
    }

    private fun recompute() {
        if (!running) return
        var playing = 0; var pausedLike = 0
        for (c in controllers.values) {
            val ps = (try { c.playbackState } catch (_: Exception) { null }) ?: continue
            if (ps.state == PlaybackState.STATE_PLAYING) { if (isMusic(c)) playing++ }
            else if (MusicState.isPausedLike(ps.state)) pausedLike++
        }
        publish(MusicState.combine(controllers.size, playing, pausedLike))
    }

    /** Video / speech sessions declare their content type; everything else (incl. unspecified) counts as music. */
    private fun isMusic(c: MediaController): Boolean = try {
        val ct = c.playbackInfo?.audioAttributes?.contentType
        ct != AudioAttributes.CONTENT_TYPE_MOVIE && ct != AudioAttributes.CONTENT_TYPE_SPEECH
    } catch (_: Exception) { true }

    private fun publish(s: MusicState) {
        if (s == state) return
        state = s
        onState(s)
    }
}
