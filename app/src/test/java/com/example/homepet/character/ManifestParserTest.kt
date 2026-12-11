package com.example.homepet.character

import org.junit.Assert.*
import org.junit.Test

class ManifestParserTest {
    private fun errors(json: String) = try { ManifestParser.parse(json); emptyList() } catch (e: ManifestParser.ManifestException) { e.errors }

    @Test fun fiveAnimations_noIdle_noDefault() {
        val m = ManifestParser.parse(TestData.five().manifest())
        assertEquals(5, m.animations.size)
        assertNull(m.defaultAnimation)
        assertFalse(m.animations.any { it.id == "idle" })
    }

    @Test fun threeAnimations_withDefaultAndMapping() {
        val m = ManifestParser.parse(TestData.three().manifest())
        assertEquals(3, m.animations.size)
        assertEquals("calm", m.defaultAnimation)
        assertEquals("wave", m.mappings["ON_TAP"])
    }

    @Test fun mixedFormats() {
        val m = ManifestParser.parse(TestData.five().manifest())
        assertEquals(setOf(AnimFormat.PNG, AnimFormat.LOTTIE), m.animations.map { it.format }.toSet())
        assertTrue(m.animations.any { it.type == PngType.SPRITESHEET })
    }

    @Test fun duplicateAnimationIds() {
        val e = errors(TestData.Pkg("dup").seq("x", 1).seq("x", 1).manifest())
        assertTrue(e.any { it.contains("Duplicate") })
    }

    @Test fun mappingToMissingAnimation() {
        val p = TestData.three(); p.maps["ON_DRAG_START"] = "nope"
        assertTrue(errors(p.manifest()).any { it.contains("does not exist") })
    }

    @Test fun defaultToMissingAnimation() {
        val p = TestData.three(); p.default = "ghost"
        assertTrue(errors(p.manifest()).any { it.contains("defaultAnimation") })
    }

    @Test fun unsupportedSchema() {
        assertTrue(errors(TestData.three().manifest().replace("\"schemaVersion\":1", "\"schemaVersion\":99")).isNotEmpty())
    }

    @Test fun unsafePathsRejected() {
        val bad = TestData.three().manifest().replace("animations/calm/frame_001.png", "../evil.png")
        assertTrue(errors(bad).any { it.contains("unsafe") })
        assertFalse(ManifestParser.safePath("/abs.png")); assertFalse(ManifestParser.safePath("a\\b.png"))
        assertTrue(ManifestParser.safePath("animations/a/b.png"))
    }

    @Test fun spriteSheetFrameCountValidated() {
        val bad = TestData.Pkg("s").sheet("d").manifest().replace("\"frameCount\":8", "\"frameCount\":99")
        assertTrue(errors(bad).any { it.contains("frameCount") })
    }

    @Test fun invalidJson() { assertTrue(errors("{ nope").isNotEmpty()) }

    @Test fun unknownEventKeysAreIgnored() {
        val m = ManifestParser.parse(TestData.three().manifest().replace("\"ON_TAP\"", "\"ON_SOMETHING_ELSE\""))
        assertTrue(m.mappings.isEmpty())
    }

    @Test fun roundTrip() {
        val m = ManifestParser.parse(TestData.five().manifest())
        assertEquals(m, ManifestParser.parse(ManifestParser.toJson(m)))
    }
}
