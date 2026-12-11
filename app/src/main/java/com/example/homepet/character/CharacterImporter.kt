package com.example.homepet.character

import java.io.File
import java.io.InputStream

/** Two-step import: stage (extract + inspect + validate in a temp folder) then commit (move into place). */
class CharacterImporter(private val root: File) {
    sealed class Stage {
        class Ok(
            val tmp: File, val base: File, val manifest: CharacterManifest,
            val warnings: List<String> = emptyList(), val needsWrite: Boolean = false
        ) : Stage()
        class Fail(val errors: List<String>) : Stage()
    }
    enum class Conflict { REJECT, REPLACE, RENAME }

    fun exists(id: String) = File(root, id).exists()

    fun stage(input: InputStream): Stage {
        root.mkdirs()
        root.listFiles()?.filter { it.name.startsWith(".import-") }?.forEach { it.deleteRecursively() }
        val tmp = File(root, ".import-${System.nanoTime()}")
        return try {
            ZipSecurity.extract(input, tmp)
            val r = PackageInspector.inspect(tmp)
            Stage.Ok(tmp, r.base, r.manifest, r.warnings, r.needsWrite)
        } catch (e: ManifestParser.ManifestException) { fail(tmp, e.errors)
        } catch (e: ZipSecurity.ZipRejected) { fail(tmp, listOf(e.message ?: "Rejected archive"))
        } catch (e: Exception) { fail(tmp, listOf("Could not read the archive: ${e.message}")) }
    }

    private fun fail(tmp: File, errs: List<String>): Stage { tmp.deleteRecursively(); return Stage.Fail(errs) }

    fun commit(s: Stage.Ok, policy: Conflict): CharacterManifest {
        var m = s.manifest
        var target = File(root, m.id)
        var renamed = false
        if (target.exists()) when (policy) {
            Conflict.REJECT -> { s.tmp.deleteRecursively(); throw IllegalStateException("Character '${m.id}' already exists") }
            Conflict.REPLACE -> target.deleteRecursively()
            Conflict.RENAME -> {
                var n = 2
                while (File(root, "${m.id}_$n").exists()) n++
                m = m.copy(id = "${m.id}_$n"); target = File(root, m.id); renamed = true
            }
        }
        if (!s.base.renameTo(target)) s.base.copyRecursively(target, true)
        s.tmp.deleteRecursively()
        if (s.needsWrite || renamed) {
            // Store the parsed result as the canonical character.json (the app reads this cached form later).
            val cj = File(target, "character.json")
            if (s.needsWrite && cj.exists()) { val bak = File(target, "character.source.json"); bak.delete(); cj.renameTo(bak) }
            cj.writeText(ManifestParser.toJson(m))
        }
        return m
    }

    fun discard(s: Stage.Ok) { s.tmp.deleteRecursively() }
}
