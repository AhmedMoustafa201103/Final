package com.example.homepet.character

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class AnimationRegistryTest {
    private fun reg(p: TestData.Pkg) = AnimationRegistry(ManifestParser.parse(p.manifest()), File("."))

    @Test fun dynamicIdsAndLookup() {
        val r = reg(TestData.five())
        assertEquals(listOf("a", "b", "c", "d", "e"), r.ids)
        assertNotNull(r.get("d")); assertNull(r.get("nope")); assertNull(r.get(null))
    }
    @Test fun baseFallsBackToDefaultThenNone() {
        assertNull(reg(TestData.five()).baseId())                         // no idle, no default
        assertEquals("calm", reg(TestData.three()).baseId())              // default animation
        val p = TestData.three(); p.maps["ON_IDLE"] = "sleep"
        assertEquals("sleep", reg(p).baseId())                            // ON_IDLE mapping wins
    }
    @Test fun eventLookup() {
        val r = reg(TestData.three())
        assertEquals("wave", r.idFor(CharacterEvent.ON_TAP))
        assertNull(r.idFor(CharacterEvent.ON_DRAG_START))
    }
}
