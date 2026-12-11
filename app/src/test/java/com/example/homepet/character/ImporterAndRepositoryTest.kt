package com.example.homepet.character

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

class ImporterAndRepositoryTest {
    @get:Rule val tmp = TemporaryFolder()

    private class MemStore : ActiveStore { override var activeId: String? = null }
    private fun importer(): Pair<CharacterImporter, File> { val root = File(tmp.root, "characters"); return CharacterImporter(root) to root }
    private fun stage(imp: CharacterImporter, files: Map<String, ByteArray>) =
        imp.stage(ByteArrayInputStream(TestData.zip(files)))
    private fun ok(s: CharacterImporter.Stage) = s as CharacterImporter.Stage.Ok

    @Test fun importsFiveAnimationCharacter() {
        val (imp, root) = importer()
        val m = imp.commit(ok(stage(imp, TestData.five().build())), CharacterImporter.Conflict.REJECT)
        assertEquals("five", m.id)
        assertTrue(File(root, "five/character.json").isFile)
        assertEquals(5, m.animations.size)
    }

    @Test fun importsThreeAnimationAndMixedFormatCharacters() {
        val (imp, _) = importer()
        assertEquals(3, imp.commit(ok(stage(imp, TestData.three().build())), CharacterImporter.Conflict.REJECT).animations.size)
        assertEquals(5, imp.commit(ok(stage(imp, TestData.five().build())), CharacterImporter.Conflict.REJECT).animations.size)
    }

    @Test fun idConflictPolicies() {
        val (imp, root) = importer()
        imp.commit(ok(stage(imp, TestData.five().build())), CharacterImporter.Conflict.REJECT)
        assertThrows(IllegalStateException::class.java) {
            imp.commit(ok(stage(imp, TestData.five().build())), CharacterImporter.Conflict.REJECT)
        }
        val renamed = imp.commit(ok(stage(imp, TestData.five().build())), CharacterImporter.Conflict.RENAME)
        assertEquals("five_2", renamed.id)
        assertEquals("five_2", ManifestParser.parse(File(root, "five_2/character.json").readText()).id)
        imp.commit(ok(stage(imp, TestData.five().build())), CharacterImporter.Conflict.REPLACE)
        assertTrue(File(root, "five/character.json").isFile)
    }

    @Test fun missingAssetFailsImport() {
        val (imp, _) = importer()
        val files = TestData.five().build().toMutableMap().also { it.remove("animations/a/frame_002.png") }
        val s = stage(imp, files)
        assertTrue(s is CharacterImporter.Stage.Fail)
        assertTrue((s as CharacterImporter.Stage.Fail).errors.any { it.contains("frame_002") })
    }

    @Test fun corruptedImageFailsImport() {
        val (imp, _) = importer()
        val files = TestData.five().build().toMutableMap().also { it["animations/a/frame_001.png"] = ByteArray(40) { 7 } }
        assertTrue(stage(imp, files) is CharacterImporter.Stage.Fail)
    }

    @Test fun invalidLottieFailsImport() {
        val (imp, _) = importer()
        val files = TestData.five().build().toMutableMap().also { it["animations/e.json"] = "{}".toByteArray() }
        assertTrue(stage(imp, files) is CharacterImporter.Stage.Fail)
    }

    @Test fun unsafeArchiveFailsImport() {
        val (imp, _) = importer()
        val files = TestData.five().build().toMutableMap().also { it["../evil.png"] = TestData.png() }
        assertTrue(stage(imp, files) is CharacterImporter.Stage.Fail)
        assertFalse(File(tmp.root, "evil.png").exists())
    }

    @Test fun zippedFolderAndMissingManifest() {
        val (imp, _) = importer()
        val wrapped = TestData.three().build().mapKeys { "pkg/" + it.key }
        assertTrue(stage(imp, wrapped) is CharacterImporter.Stage.Ok)
        assertTrue(stage(imp, mapOf("readme.txt" to ByteArray(3))) is CharacterImporter.Stage.Fail)
    }

    @Test fun persistenceAndSwitching() {
        val (imp, root) = importer()
        val store = MemStore()
        imp.commit(ok(stage(imp, TestData.five().build())), CharacterImporter.Conflict.REJECT)
        imp.commit(ok(stage(imp, TestData.three().build())), CharacterImporter.Conflict.REJECT)

        val repo = CharacterRepository(root, store)
        assertEquals(setOf("five", "three"), repo.list().map { it.id }.toSet())
        assertNull(repo.active())

        repo.activeId = "five"
        assertEquals("five", CharacterRepository(root, store).active()?.id)   // survives a "restart"
        repo.activeId = "three"                                               // switching
        assertEquals(3, repo.active()?.animations?.size)

        repo.rename("three", "Renamed")
        assertEquals("Renamed", CharacterRepository(root, store).load("three")?.name)

        val edited = repo.load("three")!!.let { it.copy(mappings = it.mappings + ("ON_IDLE" to "sleep")) }
        repo.save(edited)
        assertEquals("sleep", CharacterRepository(root, store).load("three")?.mappings?.get("ON_IDLE"))

        repo.delete("three")
        assertNull(repo.activeId)
        assertEquals(listOf("five"), repo.list().map { it.id })
    }

    @Test fun repositoryRejectsInvalidSave() {
        val (imp, root) = importer()
        imp.commit(ok(stage(imp, TestData.three().build())), CharacterImporter.Conflict.REJECT)
        val repo = CharacterRepository(root, MemStore())
        val bad = repo.load("three")!!.copy(defaultAnimation = "ghost")
        assertThrows(IllegalArgumentException::class.java) { repo.save(bad) }
    }
}
