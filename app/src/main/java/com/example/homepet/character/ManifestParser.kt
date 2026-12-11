package com.example.homepet.character

import org.json.JSONArray
import org.json.JSONObject

object ManifestParser {
    const val SCHEMA_VERSION = 1
    val ID_RE = Regex("^[A-Za-z0-9_-]{1,64}$")
    private val EVENTS = CharacterEvent.values().map { it.name }.toSet()

    class ManifestException(val errors: List<String>) : Exception(errors.joinToString("; "))

    fun parse(text: String): CharacterManifest {
        val errs = ArrayList<String>()
        val m = try { read(JSONObject(text), errs) }
        catch (e: Exception) { throw ManifestException(listOf("Invalid manifest JSON: ${e.message}")) }
        errs += validate(m)
        if (errs.isNotEmpty()) throw ManifestException(errs)
        return m
    }

    /** Import-time parse: a missing default animation or mapping target is dropped with a note instead of rejecting the package. */
    fun parseLenient(text: String, warnings: MutableList<String>): CharacterManifest {
        val errs = ArrayList<String>()
        var m = try { read(JSONObject(text), errs) }
        catch (e: Exception) { throw ManifestException(listOf("Invalid manifest JSON: ${e.message}")) }
        val ids = m.animations.map { it.id }.toSet()
        val def = m.defaultAnimation
        if (def != null && def !in ids) { warnings += "Default animation '$def' does not exist"; m = m.copy(defaultAnimation = null) }
        val bad = m.mappings.filterValues { it !in ids }
        if (bad.isNotEmpty()) { warnings += "Ignored event mappings to missing animations: ${bad.keys.joinToString()}"; m = m.copy(mappings = m.mappings - bad.keys) }
        errs += validate(m)
        if (errs.isNotEmpty()) throw ManifestException(errs)
        return m
    }

    private fun read(o: JSONObject, errs: MutableList<String>): CharacterManifest {
        val c = o.optJSONObject("character")
        if (c == null) errs += "Missing \"character\" object"
        val anims = ArrayList<AnimationDef>()
        val arr = o.optJSONArray("animations")
        if (arr == null) errs += "Missing \"animations\" array"
        else for (i in 0 until arr.length()) {
            val a = arr.optJSONObject(i)
            if (a == null) { errs += "animations[$i] is not an object"; continue }
            readAnim(a, i, errs)?.let { anims += it }
        }
        val map = LinkedHashMap<String, String>()
        o.optJSONObject("behaviorMappings")?.let { b ->
            b.keys().forEach { k -> if (k in EVENTS) map[k] = b.optString(k) }   // unknown events are ignored
        }
        val feat = LinkedHashMap<String, String>()
        o.optJSONObject("featureMappings")?.let { b ->
            b.keys().forEach { k -> b.optString(k).takeIf { it.isNotBlank() }?.let { v -> feat[k] = v } }   // resolved leniently at runtime
        }
        return CharacterManifest(
            schemaVersion = o.optInt("schemaVersion", -1),
            id = c?.optString("id").orEmpty(),
            name = c?.optString("name").orEmpty(),
            description = c?.optString("description").orEmpty(),
            preview = c?.optString("preview")?.takeIf { it.isNotEmpty() },
            sizeDp = c?.optDouble("sizeDp", 110.0)?.toFloat() ?: 110f,
            footY = c?.optDouble("footY", 96.0)?.toFloat() ?: 96f,
            masterReference = c?.optString("masterReference")?.takeIf { it.isNotEmpty() },
            defaultAnimation = o.optString("defaultAnimation", "").takeIf { it.isNotEmpty() },
            animations = anims, mappings = map, featureMappings = feat
        )
    }

    private fun readAnim(a: JSONObject, i: Int, errs: MutableList<String>): AnimationDef? {
        val w = "animations[$i]"
        val id = a.optString("id")
        val format = when (a.optString("format").lowercase()) {
            "png" -> AnimFormat.PNG
            "lottie" -> AnimFormat.LOTTIE
            else -> { errs += "$w: format must be \"png\" or \"lottie\""; return null }
        }
        val type = when (a.optString("type", "sequence").lowercase()) {
            "sequence" -> PngType.SEQUENCE
            "spritesheet", "sprite_sheet" -> PngType.SPRITESHEET
            else -> { errs += "$w: type must be \"sequence\" or \"spritesheet\""; return null }
        }
        val dir = when (a.optString("direction", "forward").lowercase()) {
            "forward" -> Direction.FORWARD
            "reverse" -> Direction.REVERSE
            else -> { errs += "$w: direction must be forward or reverse"; return null }
        }
        val ord = when (a.optString("ordering", "listed").lowercase()) {
            "listed" -> FrameOrdering.LISTED
            "natural" -> FrameOrdering.NATURAL
            else -> { errs += "$w: ordering must be listed or natural"; return null }
        }
        val frames = a.optJSONArray("frames")?.let { fa -> (0 until fa.length()).map { fa.optString(it) } } ?: emptyList()
        val sheet = a.optJSONObject("sheet")?.let { s ->
            SpriteSheet(
                s.optString("file"), s.optInt("frameWidth"), s.optInt("frameHeight"),
                s.optInt("rows"), s.optInt("columns"), s.optInt("frameCount")
            )
        }
        return AnimationDef(
            id, a.optString("name", id), format, type, frames, sheet,
            a.optString("file").takeIf { it.isNotEmpty() },
            a.optDouble("fps", 12.0).toFloat(), a.optBoolean("loop", true),
            a.optDouble("speed", 1.0).toFloat(), dir, ord
        )
    }

    fun safePath(p: String): Boolean =
        p.isNotEmpty() && p.length <= 255 && !p.startsWith("/") && !p.contains('\\') &&
            !p.contains(':') && !p.contains('\u0000') && p.split('/').none { it.isEmpty() || it == "." || it == ".." }

    fun validate(m: CharacterManifest): List<String> {
        val e = ArrayList<String>()
        if (m.schemaVersion != SCHEMA_VERSION) e += "Unsupported schemaVersion ${m.schemaVersion} (expected $SCHEMA_VERSION)"
        if (!ID_RE.matches(m.id)) e += "Character id must be 1-64 letters, digits, _ or -"
        if (m.name.isBlank()) e += "Character name is required"
        if (m.name.length > 80) e += "Character name is too long (max 80)"
        m.preview?.let { if (!safePath(it)) e += "Unsafe preview path: $it" }
        m.masterReference?.let { if (!safePath(it)) e += "Unsafe master reference path: $it" }
        if (m.sizeDp !in 48f..300f) e += "sizeDp must be 48-300"
        if (m.footY !in 50f..100f) e += "footY must be 50-100"
        val seen = HashSet<String>()
        for (a in m.animations) {
            val w = "Animation '${a.id}'"
            if (!ID_RE.matches(a.id)) { e += "Invalid animation id '${a.id}'"; continue }
            if (!seen.add(a.id)) e += "Duplicate animation id '${a.id}'"
            if (a.name.isBlank()) e += "$w: name is blank"
            if (a.speed !in 0.1f..10f) e += "$w: speed must be 0.1-10"
            if (a.format == AnimFormat.PNG) {
                if (a.fps !in 1f..120f) e += "$w: fps must be 1-120"
                if (a.type == PngType.SEQUENCE) {
                    if (a.frames.isEmpty()) e += "$w: no frames listed"
                    if (a.frames.size > 2000) e += "$w: too many frames (max 2000)"
                    a.frames.filterNot { safePath(it) }.take(3).forEach { e += "$w: unsafe frame path '$it'" }
                } else {
                    val s = a.sheet
                    if (s == null) e += "$w: sprite sheet settings are required"
                    else {
                        if (!safePath(s.file)) e += "$w: unsafe sheet path '${s.file}'"
                        if (s.frameWidth <= 0 || s.frameHeight <= 0 || s.rows <= 0 || s.columns <= 0)
                            e += "$w: frame size, rows and columns must be positive"
                        else if (s.frameCount !in 1..(s.rows * s.columns))
                            e += "$w: frameCount must be between 1 and rows*columns"
                    }
                }
            } else {
                val f = a.file
                if (f.isNullOrEmpty() || !safePath(f) || !f.endsWith(".json", true)) e += "$w: a valid .json file is required"
            }
        }
        m.defaultAnimation?.let { if (it !in seen) e += "defaultAnimation '$it' does not exist" }
        m.mappings.forEach { (ev, id) -> if (id !in seen) e += "Mapping $ev -> '$id': animation does not exist" }
        return e
    }

    fun toJson(m: CharacterManifest): String {
        val o = JSONObject()
        o.put("schemaVersion", m.schemaVersion)
        val c = JSONObject().put("id", m.id).put("name", m.name).put("description", m.description)
            .put("sizeDp", m.sizeDp.toDouble()).put("footY", m.footY.toDouble())
        m.preview?.let { c.put("preview", it) }
        m.masterReference?.let { c.put("masterReference", it) }
        o.put("character", c)
        m.defaultAnimation?.let { o.put("defaultAnimation", it) }
        val arr = JSONArray()
        m.animations.forEach { arr.put(animJson(it)) }
        o.put("animations", arr)
        o.put("behaviorMappings", JSONObject(m.mappings))
        if (m.featureMappings.isNotEmpty()) o.put("featureMappings", JSONObject(m.featureMappings))
        return o.toString(2)
    }

    private fun animJson(a: AnimationDef): JSONObject {
        val o = JSONObject().put("id", a.id).put("name", a.name).put("format", a.format.name.lowercase())
            .put("loop", a.loop).put("speed", a.speed.toDouble())
        if (a.format == AnimFormat.PNG) {
            o.put("type", a.type.name.lowercase()).put("fps", a.fps.toDouble())
                .put("direction", a.direction.name.lowercase()).put("ordering", a.ordering.name.lowercase())
            if (a.type == PngType.SEQUENCE) o.put("frames", JSONArray(a.frames))
            else a.sheet?.let { s ->
                o.put("sheet", JSONObject().put("file", s.file).put("frameWidth", s.frameWidth)
                    .put("frameHeight", s.frameHeight).put("rows", s.rows).put("columns", s.columns)
                    .put("frameCount", s.frameCount))
            }
        } else o.put("file", a.file)
        return o
    }
}
