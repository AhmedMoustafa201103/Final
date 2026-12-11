package com.example.homepet.character

enum class AnimFormat { PNG, LOTTIE }
enum class PngType { SEQUENCE, SPRITESHEET }
enum class Direction { FORWARD, REVERSE }
enum class FrameOrdering { LISTED, NATURAL }
enum class CharacterEvent { ON_IDLE, ON_TAP, ON_DRAG_START, ON_DRAG_END, ON_SCREEN_WAKE, ON_INTERACTION_COMPLETE }

data class SpriteSheet(
    val file: String, val frameWidth: Int, val frameHeight: Int,
    val rows: Int, val columns: Int, val frameCount: Int
)

data class AnimationDef(
    val id: String,
    val name: String,
    val format: AnimFormat,
    val type: PngType = PngType.SEQUENCE,       // PNG only
    val frames: List<String> = emptyList(),      // PNG sequence
    val sheet: SpriteSheet? = null,              // PNG sprite sheet
    val file: String? = null,                    // Lottie
    val fps: Float = 12f,
    val loop: Boolean = true,
    val speed: Float = 1f,
    val direction: Direction = Direction.FORWARD,
    val ordering: FrameOrdering = FrameOrdering.LISTED
)

data class CharacterManifest(
    val schemaVersion: Int,
    val id: String,
    val name: String,
    val description: String = "",
    val preview: String? = null,
    val sizeDp: Float = 110f,
    val footY: Float = 96f,                      // % of height where the feet touch the ground
    val defaultAnimation: String? = null,
    val animations: List<AnimationDef> = emptyList(),
    val mappings: Map<String, String> = emptyMap(),
    val masterReference: String? = null,         // optional master/reference artwork
    val featureMappings: Map<String, String> = emptyMap()   // optional: feature animation id (e.g. shake_dizzy) -> this character's animation id
)
