package com.example.homepet.character

import org.json.JSONObject
import java.io.File
import kotlin.math.ceil

/** Looks at package files without touching Android APIs (so it is unit-testable). */
interface AssetProbe {
    fun pngSize(path: String): Pair<Int, Int>?
    fun lottieError(path: String): String?
}

class FileProbe(private val base: File) : AssetProbe {
    override fun pngSize(path: String): Pair<Int, Int>? {
        val f = File(base, path)
        return if (AssetValidator.checkPng(f) == null) AssetValidator.pngSize(f) else null
    }
    override fun lottieError(path: String): String? = AssetValidator.checkLottie(File(base, path))
}

/**
 * Reads the "animations is an object" schema:
 *   { schema_version, character_id, display_name, preview_image, master_reference, default_animation,
 *     animations: { <key>: { id?, sprite_sheet, frame_width, frame_height, frame_count, fps, loop, ... } } }
 * Every key is discovered at runtime. Broken animations are skipped with a note; structural problems throw.
 */
object DynamicConfigReader {
    class Result(val manifest: CharacterManifest, val warnings: List<String>, val skipped: Int)

    private val EVENTS = CharacterEvent.values().map { it.name }.toSet()

    private fun sanitizeId(raw: String): String =
        raw.trim().replace(Regex("[^A-Za-z0-9_-]+"), "_").trim('_').take(64).ifEmpty { "item" }

    fun read(o: JSONObject, fallbackName: String, probe: AssetProbe): Result {
        val warnings = ArrayList<String>()
        val errors = ArrayList<String>()

        val sv = o.opt("schema_version") ?: o.opt("schemaVersion")
        if (sv == null) warnings += "No schema_version found; assuming 1.0.0"
        else if (sv.toString().trim().substringBefore('.').toIntOrNull() != 1)
            throw ManifestParser.ManifestException(listOf("Unsupported schema_version '$sv' (this app supports 1.x)"))

        val rawChar = o.optString("character_id").ifBlank { o.optString("id") }
        val display = o.optString("display_name").ifBlank { o.optString("name") }
        val charId = sanitizeId(rawChar.ifBlank { display.ifBlank { fallbackName } })
        val name = display.ifBlank { rawChar.ifBlank { fallbackName } }.take(80)

        fun optionalImage(k1: String, k2: String, label: String): String? {
            val p = o.optString(k1).ifBlank { o.optString(k2) }
            if (p.isBlank()) return null
            if (!ManifestParser.safePath(p)) { warnings += "$label path is unsafe and was ignored: $p"; return null }
            if (probe.pngSize(p) == null) { warnings += "$label '$p' is missing or not a valid PNG and was ignored"; return null }
            return p
        }
        val master = optionalImage("master_reference", "masterReference", "Master reference")
        val preview = optionalImage("preview_image", "preview", "Preview image") ?: master

        val ao = o.optJSONObject("animations")
            ?: throw ManifestParser.ManifestException(listOf("\"animations\" must be an object"))
        val anims = ArrayList<AnimationDef>()
        val alias = HashMap<String, String>()      // original key or raw id -> final id
        val rawSeen = HashMap<String, String>()    // raw id -> JSON key (duplicate detection)
        val used = HashSet<String>()
        var skipped = 0

        for (key in ao.keys().asSequence().toList()) {
            val e = ao.optJSONObject(key)
            if (e == null) { warnings += "Animation '$key' is not an object and was skipped"; skipped++; continue }
            val rawId = e.optString("id").ifBlank { key }
            val dup = rawSeen[rawId]
            if (dup != null) { errors += "Duplicate animation id '$rawId' (entries '$dup' and '$key')"; continue }
            rawSeen[rawId] = key

            var id = sanitizeId(rawId)
            if (id != rawId) warnings += "Animation id '$rawId' contains unsupported characters; registered as '$id'"
            var n = 2
            while (!used.add(id)) id = sanitizeId(rawId) + "_" + n++
            val animName = e.optString("name").ifBlank { rawId }

            val (def, problem) = build(id, animName, e, probe)
            if (def == null) { warnings += "Animation '$key' skipped: $problem"; skipped++; used.remove(id); continue }
            anims += def
            alias[key] = id; alias[rawId] = id
        }
        if (errors.isNotEmpty()) throw ManifestParser.ManifestException(errors)

        val defRaw = o.optString("default_animation").ifBlank { o.optString("defaultAnimation") }
        var default: String? = null
        if (defRaw.isNotBlank()) {
            default = alias[defRaw]
            if (default == null) warnings += "default_animation '$defRaw' was not found among the valid animations"
        }

        val maps = LinkedHashMap<String, String>()
        (o.optJSONObject("behavior_mappings") ?: o.optJSONObject("behaviorMappings"))?.let { b ->
            b.keys().forEach { ev ->
                val target = alias[b.optString(ev)]
                if (ev in EVENTS && target != null) maps[ev] = target
                else warnings += "Ignored behavior mapping '$ev' (unknown event or animation)"
            }
        }

        val feat = LinkedHashMap<String, String>()
        (o.optJSONObject("feature_mappings") ?: o.optJSONObject("featureMappings"))?.let { b ->
            b.keys().forEach { k -> alias[b.optString(k)]?.let { feat[k] = it } }
        }

        val m = CharacterManifest(
            schemaVersion = ManifestParser.SCHEMA_VERSION, id = charId, name = name,
            description = o.optString("description"), preview = preview, masterReference = master,
            sizeDp = o.optDouble("size_dp", 110.0).toFloat().coerceIn(48f, 300f),
            footY = o.optDouble("foot_y", 96.0).toFloat().coerceIn(50f, 100f),
            defaultAnimation = default, animations = anims, mappings = maps, featureMappings = feat
        )
        val v = ManifestParser.validate(m)
        if (v.isNotEmpty()) throw ManifestParser.ManifestException(v)
        return Result(m, warnings, skipped)
    }

    /** Returns the animation, or null plus the reason it was skipped. */
    private fun build(id: String, name: String, e: JSONObject, probe: AssetProbe): Pair<AnimationDef?, String?> {
        val fps = e.optDouble("fps", 12.0).toFloat()
        val speed = e.optDouble("speed", 1.0).toFloat()
        val loop = e.optBoolean("loop", true)
        if (fps.isNaN() || fps !in 1f..120f) return null to "fps must be between 1 and 120"
        if (speed.isNaN() || speed !in 0.1f..10f) return null to "speed must be between 0.1 and 10"
        val dir = if (e.optString("direction").equals("reverse", true)) Direction.REVERSE else Direction.FORWARD

        val lottie = e.optString("lottie").ifBlank { e.optString("file").takeIf { it.endsWith(".json", true) } ?: "" }
        if (lottie.isNotBlank()) {
            if (!ManifestParser.safePath(lottie)) return null to "unsafe Lottie path '$lottie'"
            probe.lottieError(lottie)?.let { return null to "Lottie file '$lottie': $it" }
            return AnimationDef(id, name, AnimFormat.LOTTIE, file = lottie, fps = fps, loop = loop, speed = speed) to null
        }

        val frames = e.optJSONArray("frames")
        if (frames != null) {
            val list = (0 until frames.length()).map { frames.optString(it) }
            if (list.isEmpty()) return null to "no frames listed"
            for (f in list) {
                if (!ManifestParser.safePath(f)) return null to "unsafe frame path '$f'"
                if (probe.pngSize(f) == null) return null to "frame '$f' is missing or not a valid PNG"
            }
            val ord = if (e.optString("ordering").equals("natural", true)) FrameOrdering.NATURAL else FrameOrdering.LISTED
            return AnimationDef(id, name, AnimFormat.PNG, PngType.SEQUENCE, frames = list, fps = fps, loop = loop,
                speed = speed, direction = dir, ordering = ord) to null
        }

        val sheet = listOf("sprite_sheet", "spriteSheet", "sheet").map { e.optString(it) }.firstOrNull { it.isNotBlank() }
            ?: return null to "no sprite_sheet, frames or Lottie file is specified"
        if (!ManifestParser.safePath(sheet)) return null to "unsafe sprite sheet path '$sheet'"
        val size = probe.pngSize(sheet) ?: return null to "sprite sheet '$sheet' is missing or not a valid PNG"
        fun int(vararg keys: String) = keys.map { e.optInt(it, 0) }.firstOrNull { it != 0 } ?: 0
        val fw = int("frame_width", "frameWidth")
        val fh = int("frame_height", "frameHeight")
        val count = int("frame_count", "frameCount")
        if (fw !in 1..4096 || fh !in 1..4096) return null to "invalid frame dimensions (${fw}x$fh)"
        if (count !in 1..2000) return null to "frame_count must be between 1 and 2000"
        val (w, h) = size
        if (w.toLong() * h > AssetValidator.MAX_SHEET_PIXELS) return null to "sprite sheet is too large"
        var cols = int("columns")
        var rows = int("rows")
        if (cols == 0) cols = (w / fw).coerceAtMost(count)
        if (cols < 1) return null to "sprite sheet is narrower than one frame"
        if (rows == 0) rows = ceil(count / cols.toDouble()).toInt()
        if (cols * rows < count) return null to "$cols x $rows cells cannot hold $count frames"
        if (w < cols * fw || h < rows * fh) return null to "sprite sheet is ${w}x$h but $cols x $rows frames of ${fw}x$fh need more space"
        return AnimationDef(id, name, AnimFormat.PNG, PngType.SPRITESHEET, sheet = SpriteSheet(sheet, fw, fh, rows, cols, count),
            fps = fps, loop = loop, speed = speed, direction = dir) to null
    }
}
