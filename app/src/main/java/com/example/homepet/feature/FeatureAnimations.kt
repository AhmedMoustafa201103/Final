package com.example.homepet.feature

import com.example.homepet.character.AnimationRegistry
import com.example.homepet.character.CharacterEvent

/** The optional animation ids the shake / music features look for. [fallbacks] are tried in order, then [keywords]. */
enum class FeatureAnim(val id: String, val fallbacks: List<String>, val keywords: List<String>) {
    SHAKE_SURPRISED("shake_surprised", listOf("shake_stumble", "shake_dizzy"), listOf("surpris", "startl")),
    SHAKE_STUMBLE("shake_stumble", listOf("shake_dizzy", "shake_surprised", "shake_balance"), listOf("stumbl", "wobbl")),
    SHAKE_DIZZY("shake_dizzy", listOf("shake_stumble", "shake_balance", "shake_surprised"), listOf("dizz")),
    SHAKE_BALANCE("shake_balance", listOf("shake_recover", "shake_dizzy", "shake_stumble"), listOf("balanc")),
    SHAKE_RECOVER("shake_recover", listOf("shake_balance"), listOf("recover")),
    MUSIC_LISTEN("music_listen", listOf("music_head_bob", "music_slow_dance"), listOf("listen", "headphone")),
    MUSIC_HEAD_BOB("music_head_bob", listOf("music_slow_dance", "music_listen", "music_excited", "music_dance"), listOf("headbob", "head_bob", "groov")),
    MUSIC_DANCE("music_dance", listOf("music_excited", "music_head_bob", "music_slow_dance"), listOf("danc")),
    MUSIC_SLOW_DANCE("music_slow_dance", listOf("music_head_bob", "music_listen", "music_dance"), listOf("slow_danc", "slowdanc", "sway")),
    MUSIC_EXCITED("music_excited", listOf("music_dance", "music_head_bob"), listOf("excit", "cheer")),
    MUSIC_STOP("music_stop", emptyList(), emptyList())   // no substitute: without it the character just relaxes
}

/**
 * Resolves a [FeatureAnim] to an animation id that really exists in the ACTIVE character. Nothing is assumed:
 * 1. the character's optional "featureMappings" entry (feature id -> its own animation id)
 * 2. an animation with exactly the feature id
 * 3. the documented fallbacks, each checked the same way
 * 4. an animation whose id/name contains a keyword (e.g. "dizz")
 * 5. null -> the caller skips the step (the character simply keeps its normal idle)
 */
class FeatureAnimations(private val reg: AnimationRegistry?) {
    private fun direct(id: String): String? {
        val r = reg ?: return null
        r.manifest.featureMappings[id]?.takeIf { r.has(it) }?.let { return it }
        return id.takeIf { r.has(it) }
    }

    fun resolve(a: FeatureAnim): String? {
        val r = reg ?: return null
        direct(a.id)?.let { return it }
        for (f in a.fallbacks) direct(f)?.let { return it }
        if (a.keywords.isEmpty()) return null
        for (def in r.manifest.animations) {
            val hay = (def.id + " " + def.name).lowercase()
            if (a.keywords.any { hay.contains(it) }) return def.id
        }
        return null
    }

    /** Safe existing reaction used when a character has no shake animation at all. */
    fun tapReaction(): String? = reg?.idFor(CharacterEvent.ON_TAP)

    fun isLooping(id: String): Boolean = reg?.get(id)?.loop ?: false
}
