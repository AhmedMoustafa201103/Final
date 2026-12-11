package com.example.homepet.character

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File

/** Builds packages in the "animations is an object, one sprite sheet each" schema. */
private class Dyn(val charId: String) {
    val files = LinkedHashMap<String, ByteArray>()
    private val anims = ArrayList<String>()
    var default: String? = null
    var schema: String? = "1.0.0"
    init { files["preview.png"] = TestData.png(); files["master.png"] = TestData.png() }

    fun sheet(
        key: String, frames: Int = 4, fw: Int = 8, fh: Int = 8, path: String = "animations/$key.png",
        imgW: Int = frames * fw, imgH: Int = fh, id: String? = null, write: Boolean = true
    ): Dyn {
        if (write) files[path] = TestData.png(imgW, imgH)
        val idPart = if (id != null) "\"id\":\"$id\"," else ""
        anims += "\"$key\":{$idPart\"sprite_sheet\":\"$path\",\"frame_width\":$fw,\"frame_height\":$fh,\"frame_count\":$frames,\"fps\":8,\"loop\":true}"
        return this
    }
    fun lottie(key: String): Dyn { files["animations/$key.json"] = TestData.LOTTIE.toByteArray(); anims += "\"$key\":{\"lottie\":\"animations/$key.json\",\"loop\":false}"; return this }
    fun config(): String {
        val sv = schema?.let { "\"schema_version\":\"$it\"," } ?: ""
        val df = default?.let { "\"default_animation\":\"$it\"," } ?: ""
        return "{$sv\"character_id\":\"$charId\",\"display_name\":\"Dyn $charId\",\"preview_image\":\"preview.png\",\"master_reference\":\"master.png\",$df\"animations\":{${anims.joinToString(",")}}}"
    }
    fun build(prefix: String = "", configName: String = "character.json"): Map<String, ByteArray> {
        val m = LinkedHashMap<String, ByteArray>()
        files.forEach { (k, v) -> m[prefix + k] = v }
        m[prefix + configName] = config().toByteArray()
        return m
    }
}

class PackageInspectorTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun importer() = CharacterImporter(File(tmp.root, "characters"))
    private fun stage(files: Map<String, ByteArray>) = importer().stage(ByteArrayInputStream(TestData.zip(files)))
    private fun ok(files: Map<String, ByteArray>): CharacterImporter.Stage.Ok {
        val s = stage(files)
        if (s is CharacterImporter.Stage.Fail) throw AssertionError("import failed: " + s.errors.joinToString("; "))
        return s as CharacterImporter.Stage.Ok
    }
    private fun errors(files: Map<String, ByteArray>) = (stage(files) as CharacterImporter.Stage.Fail).errors
    private fun ids(s: CharacterImporter.Stage.Ok) = s.manifest.animations.map { it.id }.toSet()

    @Test fun testA_standardCharacter() {
        val d = Dyn("std").sheet("idle").sheet("walking").sheet("sleeping"); d.default = "idle"
        val s = ok(d.build())
        assertEquals(setOf("idle", "walking", "sleeping"), ids(s))
        assertEquals("idle", s.manifest.defaultAnimation)
        assertEquals("master.png", s.manifest.masterReference)
        assertTrue(s.manifest.animations.all { it.type == PngType.SPRITESHEET })
    }

    @Test fun testB_customAnimationsNoCodeChanges() {
        val s = ok(Dyn("custom").sheet("dancing").sheet("reading").sheet("celebrating").build())
        assertEquals(setOf("dancing", "reading", "celebrating"), ids(s))
    }

    @Test fun testC_differentCounts() {
        assertEquals(2, ok(Dyn("two").sheet("a").sheet("b").build()).manifest.animations.size)
        val big = Dyn("fifteen"); (1..15).forEach { big.sheet("anim_$it") }
        assertEquals(15, ok(big.build()).manifest.animations.size)
    }

    @Test fun testD_noIdleOrWalking() {
        val s = ok(Dyn("d").sheet("spin").sheet("wave").build())
        assertFalse("idle" in ids(s)); assertFalse("walking" in ids(s))
        assertNotNull(s.manifest.defaultAnimation)
    }

    @Test fun testE_missingDefaultFallsBackDeterministically() {
        val d = Dyn("e").sheet("zebra").sheet("Apple").sheet("mango"); d.default = "ghost"
        val s = ok(d.build())
        assertEquals("Apple", s.manifest.defaultAnimation)                    // first id, case-insensitive
        assertTrue(s.warnings.any { it.contains("ghost") })
        val none = ok(Dyn("e2").sheet("zebra").sheet("mango").build())         // no default at all
        assertEquals("mango", none.manifest.defaultAnimation)
    }

    @Test fun testF_nestedFoldersAndAnyConfigName() {
        val d = Dyn("nested").sheet("hop", path = "art/sheets/hop.png")
        val s = ok(d.build(prefix = "pack/data/", configName = "my_character_config.json"))
        assertEquals(setOf("hop"), ids(s))
        assertTrue(s.needsWrite)
    }

    @Test fun testF_assetsRelativeToParentOfConfigFolder() {
        val d = Dyn("anc").sheet("hop", path = "animations/hop.png")
        val files = LinkedHashMap<String, ByteArray>()
        d.files.forEach { (k, v) -> files["pack/$k"] = v }
        files["pack/meta/config.json"] = d.config().toByteArray()       // config in a sub-folder, assets at pack/
        val s = ok(files)
        assertEquals(setOf("hop"), ids(s))
        assertEquals("pack", s.base.name)
    }

    @Test fun importWritesCanonicalCharacterJsonThatTheAppCanReload() {
        val imp = importer()
        val m = imp.commit(ok(Dyn("canon").sheet("x").sheet("y").build("pkg/", "cfg.json")), CharacterImporter.Conflict.REJECT)
        val back = CharacterRepository(File(tmp.root, "characters"), object : ActiveStore { override var activeId: String? = null }).load("canon")
        assertNotNull(back); assertEquals(m.animations.size, back!!.animations.size)
        assertEquals(m.defaultAnimation, back.defaultAnimation)
    }

    // ---- validation / errors ----
    @Test fun noConfigAndInvalidJson() {
        assertTrue(errors(mapOf("a.txt" to ByteArray(3))).isNotEmpty())
        assertTrue(errors(mapOf("character.json" to "{ nope".toByteArray())).any { it.contains("not valid JSON") })
    }
    @Test fun unsupportedSchemaVersion() {
        val d = Dyn("v2"); d.schema = "2.0.0"; d.sheet("a")
        assertTrue(errors(d.build()).any { it.contains("schema_version") })
    }
    @Test fun duplicateAnimationIds() {
        val d = Dyn("dup").sheet("one", id = "same").sheet("two", id = "same")
        assertTrue(errors(d.build()).any { it.contains("Duplicate") })
    }
    @Test fun missingSpriteSheetSkipsOnlyThatAnimation() {
        val s = ok(Dyn("m").sheet("good").sheet("gone", write = false).build())
        assertEquals(setOf("good"), ids(s))
        assertTrue(s.warnings.any { it.contains("gone") })
    }
    @Test fun invalidFrameDimensionsAndSmallSheetAreSkipped() {
        val s = ok(Dyn("dims").sheet("ok").sheet("zero", fw = 0).sheet("small", frames = 4, fw = 8, imgW = 16).build())
        assertEquals(setOf("ok"), ids(s))
    }
    @Test fun noValidAnimationsStillImportsWithPreview() {
        val s = ok(Dyn("none").sheet("bad", write = false).build())
        assertTrue(s.manifest.animations.isEmpty()); assertNull(s.manifest.defaultAnimation)
        assertEquals("preview.png", s.manifest.preview)
    }
    @Test fun customNamesArePreservedAndUnusualIdsSanitised() {
        val s = ok(Dyn("san").sheet("Dance Move!").build())
        val a = s.manifest.animations.single()
        assertEquals("Dance_Move", a.id); assertEquals("Dance Move!", a.name)
    }
    @Test fun sheetLayoutIsDerivedFromImageSize() {
        val s = ok(Dyn("lay")
            .sheet("strip", frames = 4, fw = 8, fh = 8)                              // 32x8  -> 4x1
            .sheet("column", frames = 4, fw = 8, fh = 8, imgW = 8, imgH = 32)         // 8x32  -> 1x4
            .sheet("grid", frames = 8, fw = 8, fh = 8, imgW = 32, imgH = 16).build()) // 32x16 -> 4x2
        fun sh(id: String) = s.manifest.animations.first { it.id == id }.sheet!!
        assertEquals(4 to 1, sh("strip").columns to sh("strip").rows)
        assertEquals(1 to 4, sh("column").columns to sh("column").rows)
        assertEquals(4 to 2, sh("grid").columns to sh("grid").rows)
    }
    @Test fun lottieEntriesAreSupportedInTheSameSchema() {
        val s = ok(Dyn("mix").sheet("a").lottie("pulse").build())
        assertEquals(setOf(AnimFormat.PNG, AnimFormat.LOTTIE), s.manifest.animations.map { it.format }.toSet())
    }
    @Test fun nativeFormatStillWorksAndInvalidDefaultFallsBack() {
        val p = TestData.three(); p.default = "ghost"
        val s = ok(p.build())
        assertTrue(s.manifest.defaultAnimation in setOf("calm", "wave", "sleep"))
        assertTrue(s.warnings.any { it.contains("ghost") })
    }
}
