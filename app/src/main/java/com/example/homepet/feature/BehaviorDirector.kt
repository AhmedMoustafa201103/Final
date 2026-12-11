package com.example.homepet.feature

import android.os.Handler
import android.os.SystemClock
import com.example.homepet.character.CharacterController
import kotlin.random.Random

/**
 * Single owner of the shake and music behaviours, layered on top of the existing CharacterController.
 *
 * Priority (highest first): direct user interaction > shake reaction > music companion > movement/exploration > random idle.
 *  - user touch cancels shake + music at once; music resumes after the interaction ends (if still playing)
 *  - a shake interrupts music; music resumes after the reaction (if still playing)
 *  - music never starts while a higher-priority behaviour is active or while the pet is mid-air / walking
 *    (it waits for [onPetSettled]); while shake/music owns the character, [holdsPet] tells PetService not to start new walks/jumps
 * Animations are only ever played through CharacterController.playOwned, so there is exactly one animation controller.
 * Every delayed action carries a serial number; bumping the serial invalidates stale callbacks (no cancel races).
 * Everything runs on the main thread.
 */
class BehaviorDirector(
    private val controller: CharacterController,
    private val handler: Handler,
    private val host: Host
) {
    interface Host {
        /** True when the pet stands still on the ground (idle or asleep), i.e. it is a good moment for an ambient animation. */
        fun isSettled(): Boolean
        /** The director is taking the character: stop walking, wake up. */
        fun onHold()
    }

    companion object {
        const val STOP_GRACE_MS = 1500L          // a pause/stop must last this long before it counts (track changes, app switches)
        const val MIN_STOP_REACTION_MS = 4000L   // music_stop only if the music behaviour had been running this long
        const val RELISTEN_AFTER_MS = 60_000L    // "notice the music" intro is skipped for a quick resume
        const val STEP_LOOP_MS = 1600L           // how long a looping animation is held as a shake step
        const val STEP_MAX_MS = 12_000L          // safety net for non-looping steps that never report completion
        const val LISTEN_LOOP_MS = 2500L
        const val DWELL_MIN_MS = 9_000L          // music animations are held at least this long before varying
        const val DWELL_MAX_MS = 18_000L
        const val MAX_CONTINUOUS_MS = 180_000L   // after this long the pet goes back to exploring (music keeps playing)
        private val LOOP_WEIGHTS = intArrayOf(45, 25, 15, 15)   // head_bob, dance, slow_dance, excited
    }

    var shakeEnabled = true
        set(v) { if (field == v) return; field = v; if (!v) abortShake() }
    var intensityReactions = true
    var musicEnabled = true
        set(v) { if (field == v) return; field = v; if (!v) stopMusicSilently() else if (musicState == MusicState.PLAYING) requestMusic(shouldListen()) }

    val holdsPet: Boolean get() = shakeActive || musicRunning

    private val token = Any()
    private var screenOn = true
    private var userBusy = false

    // shake
    private var shakeActive = false
    private var shakeSteps: List<String> = emptyList()
    private var shakeIdx = 0
    private var shakeSerial = 0

    // music
    private var musicState = MusicState.NONE
    private var musicRunning = false     // the music behaviour currently owns the character
    private var musicShown = false       // already shown for this playback (prevents restarts)
    private var musicPending = false     // wants to start, waiting for the pet to settle
    private var stopping = false         // music_stop reaction is playing
    private var musicStartAt = 0L
    private var lastMusicEnd = 0L
    private var loopIds: List<String> = emptyList()
    private var loopWeights: List<Int> = emptyList()
    private var lastLoop: String? = null
    private var phaseSerial = 0
    private var runSerial = 0
    private var graceSerial = 0
    private var reconcileSerial = 0

    private fun later(delayMs: Long, block: () -> Unit) {
        handler.postAtTime({ block() }, token, SystemClock.uptimeMillis() + delayMs)
    }

    private fun anims() = FeatureAnimations(controller.registryOrNull)

    // ───────────────────────── shake ─────────────────────────

    /** [level] 1 light, 2 medium, 3 strong. */
    fun onShake(level: Int) {
        if (!shakeEnabled || !screenOn || userBusy || shakeActive) return
        val steps = buildShake(anims(), if (intensityReactions) level else 1)
        if (steps.isEmpty()) return                   // character has nothing usable: do not interrupt anything
        interruptMusic()
        reconcileSerial++
        shakeActive = true
        shakeSteps = steps; shakeIdx = 0
        shakeSerial++
        host.onHold()
        runShakeStep()
    }

    private fun buildShake(a: FeatureAnimations, level: Int): List<String> {
        val sur = a.resolve(FeatureAnim.SHAKE_SURPRISED)
        val stu = a.resolve(FeatureAnim.SHAKE_STUMBLE)
        val diz = a.resolve(FeatureAnim.SHAKE_DIZZY)
        val bal = a.resolve(FeatureAnim.SHAKE_BALANCE)
        val rec = a.resolve(FeatureAnim.SHAKE_RECOVER)
        val seq: List<String?> = when {
            level <= 1 -> listOf(sur, rec)
            level == 2 -> listOf(sur, if (Random.nextBoolean()) stu else diz, if (Random.nextInt(100) < 70) bal else null, rec)
            else -> listOf(sur, stu, diz, bal, rec)
        }
        val out = seq.filterNotNull().distinct()
        return if (out.isNotEmpty()) out else listOfNotNull(a.tapReaction())
    }

    private fun runShakeStep() {
        val s = shakeSerial
        while (shakeIdx < shakeSteps.size) {
            val i = shakeIdx
            val id = shakeSteps[i]
            val ok = controller.playOwned(id) { if (shakeActive && s == shakeSerial && shakeIdx == i) advanceShake() }
            if (ok) {
                val wait = if (anims().isLooping(id)) STEP_LOOP_MS else STEP_MAX_MS
                later(wait) { if (shakeActive && s == shakeSerial && shakeIdx == i) advanceShake() }
                return
            }
            shakeIdx++                                 // unplayable step: skip it, never get stuck
        }
        endShake()
    }

    private fun advanceShake() { shakeIdx++; runShakeStep() }

    private fun endShake() {
        shakeActive = false; shakeSteps = emptyList(); shakeSerial++
        controller.stopOwned()                         // back to the previous resting behaviour
        reconcileMusic(600)
    }

    private fun abortShake() {
        if (!shakeActive) return
        shakeActive = false; shakeSteps = emptyList(); shakeSerial++
        controller.stopOwned()
        reconcileMusic(300)
    }

    // ───────────────────────── music ─────────────────────────

    fun onMusicState(s: MusicState) {
        musicState = s
        if (!musicEnabled || !screenOn) return
        if (s == MusicState.PLAYING) {
            graceSerial++                              // cancels a pending "music stopped" decision
            if (stopping) { stopping = false; musicRunning = false; phaseSerial++; controller.stopOwned() }
            if (!musicRunning) requestMusic(!musicShown && shouldListen())
            return
        }
        if (!musicShown) { musicPending = false; return }
        val g = ++graceSerial
        later(STOP_GRACE_MS) {
            if (g == graceSerial && musicState != MusicState.PLAYING) {
                endMusic(playStop = musicState == MusicState.STOPPED || musicState == MusicState.NONE)
            }
        }
    }

    /** Access was revoked / the monitor stopped: end the behaviour quietly (no music_stop reaction). */
    fun onMusicUnavailable() { musicState = MusicState.NONE; stopMusicSilently() }

    private fun stopMusicSilently() {
        graceSerial++; phaseSerial++; runSerial++
        val was = musicRunning
        musicRunning = false; musicShown = false; musicPending = false; stopping = false
        if (was && !shakeActive) controller.stopOwned()
    }

    private fun shouldListen(): Boolean = lastMusicEnd == 0L || SystemClock.uptimeMillis() - lastMusicEnd > RELISTEN_AFTER_MS

    private fun canStartAmbient() = screenOn && !userBusy && !shakeActive && host.isSettled()

    private fun requestMusic(listen: Boolean) {
        if (!musicEnabled || musicRunning || musicState != MusicState.PLAYING) return
        if (!canStartAmbient()) { musicPending = true; return }
        startMusic(listen)
    }

    /** PetService calls this whenever the pet comes to rest on the ground. */
    fun onPetSettled() {
        if (!musicPending) return
        if (musicState != MusicState.PLAYING || !musicEnabled) { musicPending = false; return }
        requestMusic(!musicShown && shouldListen())
    }

    private fun startMusic(listen: Boolean) {
        val a = anims()
        val order = listOf(FeatureAnim.MUSIC_HEAD_BOB, FeatureAnim.MUSIC_DANCE, FeatureAnim.MUSIC_SLOW_DANCE, FeatureAnim.MUSIC_EXCITED)
        val ids = ArrayList<String>(); val ws = ArrayList<Int>()
        for ((i, fa) in order.withIndex()) {
            val id = a.resolve(fa) ?: continue
            if (id !in ids) { ids += id; ws += LOOP_WEIGHTS[i] }
        }
        var listenId = if (listen) a.resolve(FeatureAnim.MUSIC_LISTEN) else null
        if (listenId != null && ids.size == 1 && ids[0] == listenId) listenId = null   // would just replay the same clip
        if (listenId == null && ids.isEmpty()) { musicPending = false; return }       // character has no music animations
        loopIds = ids; loopWeights = ws; lastLoop = null
        musicPending = false; musicShown = true; musicRunning = true; stopping = false
        musicStartAt = SystemClock.uptimeMillis()
        phaseSerial++
        val r = ++runSerial
        host.onHold()
        later(MAX_CONTINUOUS_MS) { if (musicRunning && r == runSerial) finishMusicVisual() }
        if (listenId != null) playPhase(listenId, true) else nextPhase()
    }

    private fun playPhase(id: String, listen: Boolean) {
        val p = ++phaseSerial
        val loops = anims().isLooping(id)
        val ok = controller.playOwned(id) { if (musicRunning && p == phaseSerial) onPhaseFinished(listen) }
        if (!ok) {
            if (!listen) { loopIds = loopIds - id; loopWeights = rebuildWeights() }
            nextPhase(); return
        }
        if (listen) {
            later(if (loops) LISTEN_LOOP_MS else STEP_MAX_MS) { if (musicRunning && p == phaseSerial) onPhaseFinished(true) }
        } else if (loops) {
            if (loopIds.size > 1) later(Random.nextLong(DWELL_MIN_MS, DWELL_MAX_MS)) { if (musicRunning && p == phaseSerial) nextPhase() }
        } else {
            later(STEP_MAX_MS) { if (musicRunning && p == phaseSerial) onPhaseFinished(false) }
        }
    }

    private fun rebuildWeights(): List<Int> {
        // Weights are positional; after dropping an id just fall back to equal weights.
        return loopIds.map { 1 }
    }

    private fun onPhaseFinished(listen: Boolean) {
        if (listen) { nextPhase(); return }
        controller.stopOwned()                          // finished a one-shot dance: relax briefly, then vary
        val p = ++phaseSerial
        later(Random.nextLong(2500L, 5000L)) { if (musicRunning && p == phaseSerial) nextPhase() }
    }

    private fun nextPhase() {
        if (!musicRunning) return
        if (loopIds.isEmpty()) { finishMusicVisual(); return }
        playPhase(pickLoop(), false)
    }

    private fun pickLoop(): String {
        if (loopIds.size == 1) return loopIds[0]
        var total = 0
        for (i in loopIds.indices) if (loopIds[i] != lastLoop) total += loopWeights.getOrElse(i) { 1 }
        var roll = Random.nextInt(maxOf(total, 1))
        for (i in loopIds.indices) {
            if (loopIds[i] == lastLoop) continue
            roll -= loopWeights.getOrElse(i) { 1 }
            if (roll < 0) { lastLoop = loopIds[i]; return loopIds[i] }
        }
        lastLoop = loopIds[0]; return loopIds[0]
    }

    /** Releases the pet but keeps [musicShown], so the same playback does not trigger the behaviour again. */
    private fun finishMusicVisual() {
        musicRunning = false; phaseSerial++; runSerial++
        controller.stopOwned()
    }

    private fun endMusic(playStop: Boolean) {
        val ranFor = SystemClock.uptimeMillis() - musicStartAt
        val was = musicRunning
        musicShown = false; musicPending = false
        lastMusicEnd = SystemClock.uptimeMillis()
        phaseSerial++; runSerial++
        if (!was) return
        val stopId = if (playStop && ranFor >= MIN_STOP_REACTION_MS && !shakeActive && !userBusy) anims().resolve(FeatureAnim.MUSIC_STOP) else null
        if (stopId == null) { musicRunning = false; controller.stopOwned(); return }
        stopping = true                                  // pet stays still during the reaction
        val p = ++phaseSerial
        val ok = controller.playOwned(stopId) { if (stopping && p == phaseSerial) finishStop() }
        if (!ok) { finishStop(); return }
        later(STEP_MAX_MS) { if (stopping && p == phaseSerial) finishStop() }
    }

    private fun finishStop() {
        stopping = false; musicRunning = false; phaseSerial++
        controller.stopOwned()
    }

    /** Suspends the music behaviour for a higher-priority one. [musicShown] is kept so it resumes without the intro. */
    private fun interruptMusic() {
        musicRunning = false; stopping = false; phaseSerial++; runSerial++
    }

    /** After an interruption: resume music if it is still playing, otherwise forget it silently. */
    private fun reconcileMusic(delayMs: Long) {
        val r = ++reconcileSerial
        later(delayMs) {
            if (r != reconcileSerial || !musicEnabled) return@later
            if (musicState == MusicState.PLAYING) requestMusic(!musicShown && shouldListen())
            else { musicShown = false; musicPending = false }
        }
    }

    // ───────────────────────── user / system ─────────────────────────

    /** The user touched the pet (drag start or tap). Highest priority: everything else stops now. */
    fun onUserBegin() {
        userBusy = true
        reconcileSerial++
        shakeActive = false; shakeSteps = emptyList(); shakeSerial++
        interruptMusic()
        controller.stopOwned()
    }

    /** Interaction finished; [holdMs] keeps ambient behaviour away while the interaction's own animation plays. */
    fun onUserEnd(holdMs: Long) {
        val r = ++reconcileSerial
        later(holdMs) {
            if (r != reconcileSerial) return@later
            userBusy = false
            reconcileMusic(0)
        }
    }

    fun setScreenOn(on: Boolean) {
        if (screenOn == on) return
        screenOn = on
        if (!on) {
            reconcileSerial++
            shakeActive = false; shakeSteps = emptyList(); shakeSerial++
            interruptMusic()
            controller.stopOwned()
            musicShown = false; musicPending = false
            graceSerial++
        } else if (musicEnabled && musicState == MusicState.PLAYING) {
            val r = ++reconcileSerial
            later(1500L) { if (r == reconcileSerial) requestMusic(shouldListen()) }    // let the wake animation finish first
        }
    }

    /** The active character is being replaced: forget everything tied to the old one. */
    fun reset() {
        shakeActive = false; shakeSteps = emptyList(); shakeSerial++
        musicRunning = false; stopping = false; musicShown = false; musicPending = false
        phaseSerial++; runSerial++; graceSerial++
        val r = ++reconcileSerial
        if (musicEnabled && screenOn && musicState == MusicState.PLAYING) {
            later(800L) { if (r == reconcileSerial) requestMusic(shouldListen()) }
        }
    }

    fun release() {
        handler.removeCallbacksAndMessages(token)
        shakeActive = false; musicRunning = false; stopping = false; musicShown = false; musicPending = false
        shakeSerial++; phaseSerial++; runSerial++; graceSerial++; reconcileSerial++
    }
}
