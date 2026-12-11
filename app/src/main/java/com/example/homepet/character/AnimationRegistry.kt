package com.example.homepet.character

import java.io.File

/** Looks animations up by id from the manifest. No names or counts are hardcoded. */
class AnimationRegistry(val manifest: CharacterManifest, val dir: File) {
    private val byId = manifest.animations.associateBy { it.id }

    val ids: List<String> get() = manifest.animations.map { it.id }
    fun get(id: String?): AnimationDef? = if (id == null) null else byId[id]
    fun has(id: String) = byId.containsKey(id)

    /** The looping "resting" animation: ON_IDLE mapping, else the default animation, else none. */
    fun baseId(): String? = manifest.mappings[CharacterEvent.ON_IDLE.name]?.takeIf { it in byId }
        ?: manifest.defaultAnimation?.takeIf { it in byId }

    fun idFor(event: CharacterEvent): String? = manifest.mappings[event.name]?.takeIf { it in byId }

    /** Picks the renderer from the animation's format. Returns null for an unknown animation. */
    fun createRenderer(def: AnimationDef?): CharacterAnimationRenderer? = when (def?.format) {
        AnimFormat.PNG -> PngAnimationRenderer()
        AnimFormat.LOTTIE -> LottieAnimationRenderer()
        null -> null
    }
}
