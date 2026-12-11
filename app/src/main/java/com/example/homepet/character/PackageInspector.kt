package com.example.homepet.character

import org.json.JSONObject
import java.io.File

/**
 * Looks inside an extracted package, finds the character JSON wherever it is, works out which folder
 * its asset paths are relative to, and returns a validated manifest. Folder names and animation
 * names are never assumed.
 */
object PackageInspector {
    class Result(val base: File, val manifest: CharacterManifest, val warnings: List<String>, val needsWrite: Boolean, val config: File)
    private class Attempt(val manifest: CharacterManifest?, val errors: List<String>, val warnings: List<String>, val skipped: Int)

    private val PREFERRED = listOf("character.json", "manifest.json", "config.json", "character_config.json", "package.json")

    private fun depthOf(root: File, f: File) = f.relativeTo(root).path.count { it == File.separatorChar }

    fun inspect(root: File, fallbackName: String = "character"): Result {
        val candidates = root.walkTopDown().maxDepth(8)
            .filter { it.isFile && it.extension.equals("json", true) && it.length() <= 2L * 1024 * 1024 }
            .sortedWith(compareBy<File>(
                { depthOf(root, it) },
                { PREFERRED.indexOf(it.name.lowercase()).let { i -> if (i < 0) 99 else i } },
                { it.relativeTo(root).path }
            )).take(50).toList()

        var failure: List<String>? = null
        for (cfg in candidates) {
            val text = try { cfg.readText() } catch (e: Exception) { continue }
            val o = try { JSONObject(text) } catch (e: Exception) {
                if (cfg.name.lowercase() in PREFERRED) failure = failure ?: listOf("${cfg.name} is not valid JSON: ${e.message}")
                continue
            }
            if (!o.has("animations")) continue                       // e.g. a Lottie animation file
            val dynamic = o.opt("animations") is JSONObject

            // Asset paths are relative to the package root: try the config's folder, then each parent folder.
            val chain = generateSequence(cfg.parentFile) { p -> if (p.path == root.path) null else p.parentFile }.toList()
            var best: Attempt? = null
            var bestBase = chain.first()
            for (b in chain) {
                val att = if (dynamic) dynamicAttempt(o, b, fallbackName) else nativeAttempt(text, b)
                val prev = best
                if (prev == null || att.errors.size < prev.errors.size ||
                    (att.errors.size == prev.errors.size && att.skipped < prev.skipped)) { best = att; bestBase = b }
                if (att.errors.isEmpty() && att.skipped == 0) break
            }
            val a = best!!
            val m = a.manifest
            if (a.errors.isNotEmpty() || m == null) { failure = failure ?: a.errors; continue }

            val warnings = ArrayList(a.warnings)
            val withDefault = ensureDefault(m, warnings)
            val needsWrite = dynamic || cfg.name != "character.json" || cfg.parentFile.path != bestBase.path || withDefault != m
            return Result(bestBase, withDefault, warnings, needsWrite, cfg)
        }
        throw ManifestParser.ManifestException(
            failure ?: listOf("No character configuration was found: expected a .json file with an \"animations\" section")
        )
    }

    private fun nativeAttempt(text: String, base: File): Attempt {
        val w = ArrayList<String>()
        return try {
            val m = ManifestParser.parseLenient(text, w)
            val ae = AssetValidator.checkAssets(m, base)
            Attempt(if (ae.isEmpty()) m else null, ae, w, ae.size)
        } catch (e: ManifestParser.ManifestException) { Attempt(null, e.errors, w, 0) }
    }

    private fun dynamicAttempt(o: JSONObject, base: File, fallbackName: String): Attempt = try {
        val r = DynamicConfigReader.read(o, fallbackName, FileProbe(base))
        Attempt(r.manifest, emptyList(), r.warnings, r.skipped)
    } catch (e: ManifestParser.ManifestException) { Attempt(null, e.errors, emptyList(), 0) }

    /**
     * If the default animation is missing or invalid, pick a valid one deterministically:
     * the animation id that sorts first (case-insensitive). No animation name is special.
     */
    fun ensureDefault(m: CharacterManifest, warnings: MutableList<String>): CharacterManifest {
        if (m.animations.isEmpty()) { warnings += "No usable animations were found; the preview image will be shown"; return m }
        val cur = m.defaultAnimation
        if (cur != null && m.animations.any { it.id == cur }) return m
        val fb = m.animations.map { it.id }.sortedWith(compareBy<String>({ it.lowercase() }, { it })).first()
        warnings += if (cur != null) "Default animation '$cur' is not valid; using '$fb'" else "No default animation set; using '$fb'"
        return m.copy(defaultAnimation = fb)
    }
}
