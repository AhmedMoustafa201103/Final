package com.example.homepet

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import com.example.homepet.icons.ScreenMetrics
import com.example.homepet.character.CharacterController
import com.example.homepet.character.CharacterEvent
import com.example.homepet.character.CharacterRepository
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import com.example.homepet.PetView.Mood
import com.example.homepet.feature.BehaviorDirector
import com.example.homepet.feature.FeaturePrefs
import com.example.homepet.feature.MusicAccess
import com.example.homepet.feature.MusicMonitor
import com.example.homepet.feature.ShakeSensor
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sign
import kotlin.math.sqrt
import kotlin.random.Random

/** The pet's body + physics. Icons from World.platforms are solid ground (one-way platforms). */
class PetService : Service() {
    private lateinit var wm: WindowManager
    private lateinit var lp: WindowManager.LayoutParams
    private lateinit var theme: PetTheme
    private var pet: PetView? = null
    private val handler = Handler(Looper.getMainLooper())

    private var px = 0f; private var py = 0f      // window top-left (screen px)
    private var vx = 0f; private var vy = 0f      // px per tick
    private var onGround = false
    private var timer = 30
    private var idleRounds = 0
    private var walkTargetX = 0f
    private var keyboardTarget: Platform? = null
    private var keyboardRiding = false
    private var keyboardHopPending = false
    private var returnX: Float? = null
    private var returnFeetY = 0f
    private var returnPlatformLabel: String? = null
    private var returning = false
    private var keyboardSuppressedUntilHidden = false

    private var d = 1f
    private var size = 0
    private var screenW = 0; private var screenH = 0
    private var foot = 0f            // distance from window top to the feet
    private var g = 0f; private var tol = 0f; private var maxFall = 0f
    private var floorY = 0f; private var topInset = 0f; private var walkSpeed = 0f

    private class Support(val y: Float, val plat: Platform?)
    private class Tgt(val x: Float, val top: Float)

    private val loop = object : Runnable {
        override fun run() { step(); if (pet != null) handler.postDelayed(this, 33) }   // no more ticks once the overlay is detached
    }

    private val overlayErrors = OverlayErrorTracker()
    private var stopping = false
    private var permissionTicks = 0

    private lateinit var repo: CharacterRepository
    private lateinit var controller: CharacterController

    // Shake reactions + music companion (feature/). Created in spawn(), torn down in onDestroy().
    private lateinit var features: FeaturePrefs
    private lateinit var director: BehaviorDirector
    private var shakeSensor: ShakeSensor? = null
    private var music: MusicMonitor? = null
    private var screenOn = true
    private val featureListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> applyFeatureSettings() }   // strong ref: SharedPreferences only holds it weakly

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_OFF) {
                handler.removeCallbacks(loop); controller.pause()
                screenOn = false
                if (::director.isInitialized) { director.setScreenOn(false); applyFeatureSettings() }   // stops the accelerometer
            } else if (i.action == Intent.ACTION_SCREEN_ON) {
                handler.removeCallbacks(loop); handler.post(loop)
                controller.resume(); controller.fire(CharacterEvent.ON_SCREEN_WAKE)
                screenOn = true
                if (::director.isInitialized) { director.setScreenOn(true); applyFeatureSettings() }
            }
        }
    }

    companion object {
        private const val TAG = "MimoPet"
        private const val PERMISSION_RECHECK_TICKS = 30      // ~1 s: cheap AppOps read, catches a revoke even if no WindowManager call fails

        /** True only while the overlay view is actually attached to WindowManager (set after addView succeeds). */
        @Volatile var running = false
        /** Why the overlay is not running although it was requested; NONE after a clean start or an explicit stop. */
        @Volatile var failure = OverlayFailure.NONE
        fun reloadIfRunning(ctx: Context) {
            if (running) ctx.startForegroundService(Intent(ctx, PetService::class.java).setAction("RELOAD"))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") { failure = OverlayFailure.NONE; stopSelf(); return START_NOT_STICKY }
        startInForeground()
        // Permission is rechecked on every start command too: first activation, a RELOAD while running, and the
        // system restarting a sticky service after the user revoked it.
        if (!Settings.canDrawOverlays(this)) { failOverlay(OverlayFailure.PERMISSION_REVOKED); return START_NOT_STICKY }
        if (pet == null) { stopping = false; spawn() } else if (intent?.action == "RELOAD") applyTheme()
        return if (stopping) START_NOT_STICKY else START_STICKY
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("pet", getString(R.string.notification_channel), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, PetService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, "pet")
            .setSmallIcon(android.R.drawable.star_on)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_body))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, getString(R.string.notification_stop), stop)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        else startForeground(1, n)
    }

    private fun spawn() {
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        computeMetrics()

        repo = CharacterRepository.create(this)
        theme = PetTheme.load(this)
        val ch = repo.active()
        size = (((ch?.sizeDp) ?: theme.sizeDp) * d).toInt()
        foot = size * (ch?.footY ?: theme.footY) / 100f
        px = (screenW - size) / 2f
        py = screenH * 0.2f

        // Same screen-origin overlay setup as the icon debug overlay, so detected icon rectangles (screen coordinates)
        // and the pet's window coordinates are the same space regardless of status bar / nav bar / cutout.
        lp = ScreenMetrics.overlayParams(
            size, size, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        )

        val v = PetView(this)
        v.theme = theme
        controller = CharacterController(v)
        v.character = controller
        controller.setCharacter(ch, ch?.let { repo.dir(it.id) })

        features = FeaturePrefs(this)
        director = BehaviorDirector(controller, handler, object : BehaviorDirector.Host {
            override fun isSettled() = onGround && (pet?.mood == Mood.IDLE || pet?.mood == Mood.SLEEP)
            override fun onHold() {
                val pv = pet ?: return
                if (onGround && (pv.mood == Mood.WALK || pv.mood == Mood.SLEEP)) { pv.mood = Mood.IDLE; vx = 0f; timer = 30 }
            }
        })
        shakeSensor = ShakeSensor(this, handler) { level -> director.onShake(level) }
        music = MusicMonitor(this, handler) { st -> director.onMusicState(st) }
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var offX = 0f; var offY = 0f; var moved = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    offX = px - e.rawX; offY = py - e.rawY
                    moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!moved && hypot(e.rawX - downX, e.rawY - downY) > slop) {
                        moved = true; keyboardRiding = false; keyboardHopPending = false; returning = false; returnX = null
                        keyboardSuppressedUntilHidden = true
                        v.mood = Mood.DRAGGED; vx = 0f; vy = 0f; onGround = false
                        director.onUserBegin()
                        controller.fire(CharacterEvent.ON_DRAG_START)
                    }
                    if (moved) {
                        px = (e.rawX + offX).coerceIn(0f, (screenW - size).toFloat())
                        py = (e.rawY + offY).coerceIn(0f, floorY - foot)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        v.mood = Mood.AIR; vx = 0f; vy = 0f; onGround = false
                        controller.fire(CharacterEvent.ON_DRAG_END)
                        director.onUserEnd(1200L)
                    }
                    else {                                  // tap: a real hop
                        v.mood = Mood.HAPPY
                        director.onUserBegin(); director.onUserEnd(2500L)
                        controller.fire(CharacterEvent.ON_TAP)
                        if (onGround) { vy = -sqrt(2f * g * 30f * d); onGround = false }
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    if (moved) keyboardSuppressedUntilHidden = true
                    keyboardRiding = false; keyboardHopPending = false; returning = false; returnX = null
                    v.mood = Mood.AIR; vx = 0f; vy = 0f; onGround = false
                    if (moved) director.onUserEnd(1200L)
                }
            }
            true
        }

        lp.x = px.toInt(); lp.y = py.toInt()
        try { wm.addView(v, lp) } catch (e: Exception) {
            failOverlay(classifyOverlayError(), e)        // permission vs other WindowManager failure; never silent
            return
        }
        try {
            pet = v
            handler.post(loop)
            running = true
            failure = OverlayFailure.NONE
            overlayErrors.onSuccess()
            screenOn = true
            features.prefs.registerOnSharedPreferenceChangeListener(featureListener)
            MusicAccess.onChanged = { applyFeatureSettings() }
            applyFeatureSettings()
            val f = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF) }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(screenReceiver, f)
        } catch (e: Exception) {
            failOverlay(OverlayFailure.WINDOW_ERROR, e)   // detaches the view that was just attached
        }
    }

    private fun classifyOverlayError() =
        if (!Settings.canDrawOverlays(this)) OverlayFailure.PERMISSION_REVOKED else OverlayFailure.WINDOW_ERROR

    /** Stops the overlay for a reason the UI can show. Idempotent; safe to call from any tick. */
    private fun failOverlay(reason: OverlayFailure, cause: Throwable? = null) {
        if (stopping) return
        stopping = true
        failure = reason
        Log.w(TAG, "Overlay stopped: $reason", cause)
        detachOverlay()
        stopSelf()
    }

    /** Removes the overlay view (at most once) and marks the pet as not running. Never throws. */
    private fun detachOverlay() {
        handler.removeCallbacks(loop)
        running = false
        val v = pet
        pet = null
        if (v != null && ::wm.isInitialized) {
            try { wm.removeView(v) }
            catch (_: IllegalArgumentException) { /* the system already removed it (e.g. permission revoked) */ }
            catch (e: Exception) { Log.w(TAG, "removeView failed", e) }
        }
    }

    private fun onOverlayUpdateError(e: Exception) {
        when (overlayErrors.onError(Settings.canDrawOverlays(this))) {
            OverlayErrorTracker.Verdict.STOP_PERMISSION -> failOverlay(OverlayFailure.PERMISSION_REVOKED, e)
            OverlayErrorTracker.Verdict.STOP_ERROR -> failOverlay(OverlayFailure.WINDOW_ERROR, e)
            OverlayErrorTracker.Verdict.TOLERATE -> if (overlayErrors.consecutive == 1) Log.w(TAG, "updateViewLayout failed (retrying)", e)
        }
    }

    private fun computeMetrics() {
        d = resources.displayMetrics.density
        val b = ScreenMetrics.bounds(wm)
        screenW = b.width(); screenH = b.height()
        g = 0.5f * d; maxFall = 28f * d; tol = 4f * d; walkSpeed = 2.2f * d; topInset = 4f * d
        floorY = screenH - 24f * d
    }

    /** Rotation / display-size / density change: re-measure the screen so physics matches the new icon coordinates. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val v = pet ?: return
        keyboardTarget = null; keyboardRiding = false; keyboardHopPending = false
        returning = false; returnX = null; returnPlatformLabel = null
        computeMetrics()
        val ch = repo.active()
        size = (((ch?.sizeDp) ?: theme.sizeDp) * d).toInt()
        foot = size * (ch?.footY ?: theme.footY) / 100f
        lp.width = size; lp.height = size
        px = px.coerceIn(0f, (screenW - size).toFloat().coerceAtLeast(0f))
        py = py.coerceIn(0f, (floorY - foot).coerceAtLeast(0f))
        vx = 0f; vy = 0f                 // gravity re-settles the pet against the freshly scanned icons
        v.invalidate()
    }

    /**
     * Single place that turns the stored settings + screen state + permission into running / stopped listeners.
     * Sensors and media callbacks exist only while the matching feature is enabled, the overlay runs and (for the sensor) the screen is on.
     */
    private fun applyFeatureSettings() {
        if (!::director.isInitialized) return
        val shake = shakeSensor
        director.shakeEnabled = features.shakeEnabled
        director.intensityReactions = features.shakeIntensity
        if (features.shakeEnabled && screenOn) shake?.start(features.shakeSensitivity, features.shakeCooldownSec * 1000L)
        else shake?.stop()

        director.musicEnabled = features.musicEnabled
        val m = music
        if (features.musicEnabled && MusicAccess.isGranted(this)) {
            if (m != null && !m.running) m.start()
        } else {
            m?.stop()
            director.onMusicUnavailable()
        }
    }

    private fun applyTheme() {
        val v = pet ?: return
        theme = PetTheme.load(this)
        val ch = repo.active()
        size = (((ch?.sizeDp) ?: theme.sizeDp) * d).toInt()
        foot = size * (ch?.footY ?: theme.footY) / 100f
        lp.width = size; lp.height = size
        v.theme = theme
        director.reset()                                           // forget behaviour state tied to the old character
        controller.setCharacter(ch, ch?.let { repo.dir(it.id) })   // releases the old character's resources
    }

    private fun setIdle(frames: Int) {
        pet?.mood = Mood.IDLE; timer = frames; controller.fire(CharacterEvent.ON_IDLE)
        if (::director.isInitialized) director.onPetSettled()
    }

    /** Highest surface the feet are resting on / landing on this tick (icons are one-way platforms). */
    private fun findSupport(prevFeet: Float, feet: Float): Support? {
        val cx = px + size / 2f
        var best: Support? = null
        for (pl in World.platforms + listOfNotNull(World.keyboardPlatform)) {
            if (pl.source == PlatformSource.KEYBOARD_GROUND && pl.rect.width() < size + 16f * d) continue
            if (cx < pl.rect.left || cx > pl.rect.right) continue
            val top = pl.rect.top + if (pl.source == PlatformSource.KEYBOARD_GROUND) 0f else topInset
            if (top >= prevFeet - tol && top <= feet + tol && (best == null || top < best.y)) best = Support(top, pl)
        }
        if (floorY <= feet + tol && (best == null || floorY < best.y)) best = Support(floorY, null)
        return best
    }

    private fun startWalk() {
        val v = pet ?: return
        val feet = py + foot
        val pl = findSupport(feet - 1f, feet + 1f)?.plat
        walkTargetX = if (pl != null) {
            val lo = pl.rect.left + 8f * d
            val hi = pl.rect.right - 8f * d
            if (hi > lo) Random.nextFloat() * (hi - lo) + lo else pl.rect.exactCenterX()
        } else Random.nextFloat() * (screenW - size) + size / 2f
        v.mood = Mood.WALK
    }

    private fun tryJump(): Boolean {
        val v = pet ?: return false
        val feet = py + foot
        val cx = px + size / 2f
        val targets = ArrayList<Tgt>()
        for (pl in World.platforms + listOfNotNull(World.keyboardPlatform)) {
            if (pl.source == PlatformSource.KEYBOARD_GROUND && pl.rect.width() < size + 16f * d) continue
            val top = pl.rect.top + if (pl.source == PlatformSource.KEYBOARD_GROUND) 0f else topInset
            if (abs(top - feet) < tol * 2 && cx >= pl.rect.left && cx <= pl.rect.right) continue
            if (feet - top > 320f * d) continue
            val lo = pl.rect.left + 8f * d
            val hi = pl.rect.right - 8f * d
            val x = if (hi > lo) Random.nextFloat() * (hi - lo) + lo else pl.rect.exactCenterX()
            targets.add(Tgt(x, top))
        }
        if (feet < floorY - tol * 2) targets.add(Tgt(Random.nextFloat() * (screenW - size) + size / 2f, floorY))
        if (targets.isEmpty()) return false
        targets.sortBy { abs(it.x - cx) + abs(it.top - feet) }
        val t = targets.take(6).random()

        val tx = t.x.coerceIn(size / 2f, screenW - size / 2f)
        val h = feet - t.top                       // >0 = target is higher
        val big = maxOf(h, 0f) + 36f * d           // apex height above current feet
        vy = -sqrt(2f * g * big)
        val up = sqrt(2f * big / g)
        val down = sqrt(2f * (big - h) / g)
        val dx = tx - cx
        vx = dx / (up + down)
        onGround = false
        v.mood = Mood.AIR
        if (abs(dx) > 4f) v.facing = if (dx > 0) 1 else -1
        return true
    }

    private fun decide() {
        val v = pet ?: return
        idleRounds++
        val r = Random.nextInt(100)
        when {
            idleRounds >= 4 && r < 35 -> { idleRounds = 0; v.mood = Mood.SLEEP; timer = Random.nextInt(150, 300) }
            r < 45 -> startWalk()
            else -> if (!tryJump()) startWalk()
        }
    }

    private fun step() {
        val v = pet ?: return
        if (++permissionTicks >= PERMISSION_RECHECK_TICKS) {
            permissionTicks = 0
            if (!Settings.canDrawOverlays(this)) { failOverlay(OverlayFailure.PERMISSION_REVOKED); return }
        }
        v.t += 1f

        updateKeyboardTarget(v)

        if (keyboardRiding && keyboardTarget != null && v.mood != Mood.DRAGGED) {
            val kb = keyboardTarget!!
            val x = safeKeyboardCenter(kb)
            px = x - size / 2f
            py = kb.rect.top - foot
            vx = 0f; vy = 0f; onGround = true
            v.mood = Mood.IDLE
            timer = 30
        } else if (returning && v.mood != Mood.DRAGGED) {
            if (!advanceReturn()) returning = false
        }

        if (v.mood != Mood.DRAGGED && !keyboardRiding) {
            val prevFeet = py + foot
            vy = (vy + g).coerceAtMost(maxFall)
            py += vy
            px = (px + vx).coerceIn(0f, (screenW - size).toFloat())
            val sy = findSupport(prevFeet, py + foot)
            if (sy != null && vy >= 0f) {
                py = sy.y - foot
                vy = 0f
                if (sy.plat?.source == PlatformSource.KEYBOARD_GROUND && keyboardTarget != null) {
                    keyboardRiding = true
                    px = safeKeyboardCenter(keyboardTarget!!) - size / 2f
                    py = keyboardTarget!!.rect.top - foot
                }
                if (!onGround && (v.mood == Mood.AIR || v.mood == Mood.HAPPY)) {
                    vx = 0f; setIdle(Random.nextInt(25, 60))
                }
                onGround = true
            } else {
                onGround = false
                if (v.mood == Mood.IDLE || v.mood == Mood.WALK || v.mood == Mood.SLEEP) v.mood = Mood.AIR
            }
        }

        if (onGround && !keyboardRiding && !returning) {
            when (v.mood) {
                Mood.IDLE -> { vx = 0f; if (--timer <= 0 && !director.holdsPet) decide() }
                Mood.SLEEP -> { vx = 0f; if (--timer <= 0) setIdle(20) }
                Mood.WALK -> {
                    val dx = walkTargetX - (px + size / 2f)
                    if (abs(dx) <= walkSpeed) { vx = 0f; setIdle(Random.nextInt(30, 100)) }
                    else { vx = sign(dx) * walkSpeed; v.facing = if (dx > 0) 1 else -1 }
                }
                else -> {}
            }
        }

        lp.x = px.toInt(); lp.y = py.toInt()
        try {
            wm.updateViewLayout(v, lp)
            overlayErrors.onSuccess()
        } catch (e: Exception) {
            onOverlayUpdateError(e)
            return
        }
        v.invalidate()
    }

    private fun safeKeyboardCenter(p: Platform): Float {
        val margin = size / 2f + 8f * d
        val lo = p.rect.left + margin
        val hi = p.rect.right - margin
        return if (hi >= lo) p.rect.exactCenterX().coerceIn(lo, hi) else p.rect.exactCenterX()
    }

    /** Converts event-published IME geometry into one directed jump using the existing gravity and landing loop. */
    private fun updateKeyboardTarget(v: PetView) {
        val published = World.keyboardPlatform?.takeIf { it.valid }
        if (published == null) keyboardSuppressedUntilHidden = false
        val next = if (::features.isInitialized && features.keyboardEnabled && !keyboardSuppressedUntilHidden) published else null
        if (next?.rect != keyboardTarget?.rect) {
            val wasRiding = keyboardRiding
            keyboardTarget = next
            if (next != null) {
                returning = false
                if (returnX == null && onGround) {
                    returnX = px + size / 2f
                    val support = findSupport(py + foot - tol, py + foot + tol)
                    returnFeetY = support?.y ?: (py + foot)
                    returnPlatformLabel = support?.plat?.label
                }
                keyboardHopPending = true
                if (wasRiding) { px = safeKeyboardCenter(next) - size / 2f; py = next.rect.top - foot }
            } else {
                keyboardHopPending = false
                if (wasRiding) beginReturn(v)
                keyboardRiding = false
            }
        }
        if (keyboardHopPending && next != null && onGround && v.mood != Mood.DRAGGED) {
            keyboardHopPending = false
            if (next.rect.width() < size + 16f * d) return
            val tx = safeKeyboardCenter(next)
            val targetY = next.rect.top.toFloat()
            val feet = py + foot
            val h = feet - targetY
            val apex = maxOf(h, 56f * d)
            if (h <= 320f * d && apex <= 360f * d && g > 0f) {
                val peak = maxOf(apex, h)
                vy = -sqrt(2f * g * peak)
                val up = sqrt(2f * peak / g)
                val down = sqrt(2f * (peak - h).coerceAtLeast(1f) / g)
                vx = (tx - (px + size / 2f)) / (up + down)
                onGround = false; v.mood = Mood.AIR
            }
        }
        if (next == null && returnX != null && !keyboardRiding && !returning && v.mood != Mood.DRAGGED && onGround) {
            beginReturn(v)
        }
    }

    private fun beginReturn(v: PetView) {
        val x = returnX ?: return
        val label = returnPlatformLabel
        val valid = if (label == null) abs(returnFeetY - floorY) <= 48f * d
        else World.platforms.any { it.label == label && x >= it.rect.left + size / 2f && x <= it.rect.right - size / 2f }
        if (!valid) { returnX = null; returning = false; return }
        val delta = returnFeetY - (py + foot)
        val targetSupport = if (label == null) floorY else World.platforms.first { it.label == label }.rect.top + topInset
        val h = py + foot - targetSupport
        val apex = maxOf(h, 48f * d)
        if (abs(delta) > 320f * d || g <= 0f) { returnX = null; return }
        val peak = maxOf(apex, h)
        vy = -sqrt(2f * g * peak)
        val up = sqrt(2f * peak / g)
        val down = sqrt(2f * (peak - h).coerceAtLeast(1f) / g)
        vx = (x - (px + size / 2f)) / (up + down)
        returning = true; keyboardRiding = false; onGround = false; v.mood = Mood.AIR
        // The normal landing detector remains responsible for support contact; the target is advisory.
    }

    private fun advanceReturn(): Boolean {
        val tx = returnX ?: return false
        if (onGround) {
            val support = findSupport(py + foot - tol, py + foot + tol)
            val expected = returnPlatformLabel
            if (support != null && (expected == null || support.plat?.label == expected)) {
                returnX = null; returnPlatformLabel = null
                vx = 0f; vy = 0f; setIdle(35)
                return false
            }
        }
        if (abs(tx - (px + size / 2f)) < 6f * d) { vx = 0f }
        return true
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        running = false
        try { unregisterReceiver(screenReceiver) } catch (_: Exception) {}
        shakeSensor?.stop(); shakeSensor = null
        music?.stop(); music = null
        MusicAccess.onChanged = null
        if (::features.isInitialized) features.prefs.unregisterOnSharedPreferenceChangeListener(featureListener)
        if (::director.isInitialized) director.release()
        if (::controller.isInitialized) controller.release()
        detachOverlay()
        super.onDestroy()
    }
}
