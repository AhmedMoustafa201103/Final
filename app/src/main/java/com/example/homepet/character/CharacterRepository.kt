package com.example.homepet.character

import android.content.Context
import java.io.File

interface ActiveStore { var activeId: String? }

class PrefsStore(ctx: Context) : ActiveStore {
    private val p = ctx.getSharedPreferences("mimo_characters", Context.MODE_PRIVATE)
    override var activeId: String?
        get() = p.getString("active", null)
        set(v) { p.edit().putString("active", v).apply() }
}

/** Characters live in filesDir/characters/<id>/. The active id is persisted in an ActiveStore. */
class CharacterRepository(val root: File, private val store: ActiveStore) {
    companion object {
        fun create(ctx: Context) = CharacterRepository(File(ctx.filesDir, "characters"), PrefsStore(ctx))
    }

    var activeId: String?
        get() = store.activeId
        set(v) { store.activeId = v }

    fun dir(id: String) = File(root, id)

    // Parsed manifests are cached until the file changes (avoids re-parsing on every refresh).
    private val cache = HashMap<String, Pair<Long, CharacterManifest>>()
    private fun stamp(f: File) = f.lastModified() * 31 + f.length()

    fun load(id: String): CharacterManifest? = try {
        if (!ManifestParser.ID_RE.matches(id)) null
        else {
            val f = File(dir(id), "character.json")
            val st = stamp(f)
            val hit = cache[id]?.takeIf { it.first == st }?.second
            hit ?: ManifestParser.parse(f.readText()).takeIf { it.id == id }?.also { cache[id] = st to it }
        }
    } catch (e: Exception) { null }

    fun list(): List<CharacterManifest> =
        (root.listFiles() ?: emptyArray()).filter { it.isDirectory && !it.name.startsWith(".") }
            .mapNotNull { load(it.name) }.sortedBy { it.name.lowercase() }

    fun active(): CharacterManifest? = activeId?.let { load(it) }

    fun save(m: CharacterManifest) {
        val errs = ManifestParser.validate(m)
        require(errs.isEmpty()) { errs.first() }
        val d = dir(m.id)
        val tmp = File(d, "character.json.tmp")
        tmp.writeText(ManifestParser.toJson(m))
        val dst = File(d, "character.json")
        if (!tmp.renameTo(dst)) { dst.writeText(tmp.readText()); tmp.delete() }
        cache[m.id] = stamp(dst) to m
    }

    fun rename(id: String, newName: String) { load(id)?.let { save(it.copy(name = newName.trim())) } }

    fun delete(id: String) {
        cache.remove(id)
        dir(id).deleteRecursively()
        if (activeId == id) activeId = null
    }
}
