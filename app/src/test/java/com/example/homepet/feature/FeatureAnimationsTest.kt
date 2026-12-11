package com.example.homepet.feature

import com.example.homepet.character.AnimationRegistry
import com.example.homepet.character.CharacterEvent
import com.example.homepet.character.ManifestParser
import com.example.homepet.character.TestData
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class FeatureAnimationsTest {
    private fun reg(p: TestData.Pkg, patch: (String) -> String = { it }) =
        AnimationRegistry(ManifestParser.parse(patch(p.manifest())), File("."))

    @Test fun exactIdWins() {
        val r = FeatureAnimations(reg(TestData.Pkg("c").seq("shake_surprised", 2, false).seq("shake_dizzy", 2)))
        assertEquals("shake_surprised", r.resolve(FeatureAnim.SHAKE_SURPRISED))
        assertEquals("shake_dizzy", r.resolve(FeatureAnim.SHAKE_DIZZY))
    }

    @Test fun missingFallsBackToClosest() {
        val r = FeatureAnimations(reg(TestData.Pkg("c").seq("shake_dizzy", 2)))
        assertEquals("shake_dizzy", r.resolve(FeatureAnim.SHAKE_SURPRISED))
        assertEquals("shake_dizzy", r.resolve(FeatureAnim.SHAKE_STUMBLE))
        assertNull(r.resolve(FeatureAnim.SHAKE_RECOVER))            // nothing sensible: caller skips the step
    }

    @Test fun musicStopHasNoSubstitute() {
        val r = FeatureAnimations(reg(TestData.Pkg("c").seq("music_dance", 2).seq("music_head_bob", 2)))
        assertNull(r.resolve(FeatureAnim.MUSIC_STOP))
        assertEquals("music_head_bob", r.resolve(FeatureAnim.MUSIC_SLOW_DANCE))
    }

    @Test fun keywordMatchFindsDifferentlyNamedAnimation() {
        val r = FeatureAnimations(reg(TestData.Pkg("c").seq("happy_dance_loop", 2).seq("walk", 2)))
        assertEquals("happy_dance_loop", r.resolve(FeatureAnim.MUSIC_DANCE))
        assertNull(r.resolve(FeatureAnim.SHAKE_DIZZY))
    }

    @Test fun characterWithoutAnyFeatureAnimationsResolvesNothing() {
        val r = FeatureAnimations(reg(TestData.five()))
        FeatureAnim.values().forEach { assertNull(it.name, r.resolve(it)) }
    }

    @Test fun nullRegistryIsSafe() {
        val r = FeatureAnimations(null)
        FeatureAnim.values().forEach { assertNull(r.resolve(it)) }
        assertNull(r.tapReaction()); assertFalse(r.isLooping("x"))
    }

    @Test fun featureMappingsOverrideAndInvalidOnesAreIgnored() {
        val p = TestData.Pkg("c").seq("a", 2).seq("b", 2)
        val r = FeatureAnimations(reg(p) { it.replace("\"behaviorMappings\":{", "\"featureMappings\":{\"shake_surprised\":\"b\",\"shake_dizzy\":\"ghost\"},\"behaviorMappings\":{") })
        assertEquals("b", r.resolve(FeatureAnim.SHAKE_SURPRISED))
        assertNull(r.resolve(FeatureAnim.SHAKE_DIZZY))               // mapped to an animation that does not exist
    }

    @Test fun featureMappingsSurviveSaveAndReload() {
        val p = TestData.Pkg("c").seq("a", 2)
        val m = ManifestParser.parse(p.manifest().replace("\"behaviorMappings\":{", "\"featureMappings\":{\"music_dance\":\"a\"},\"behaviorMappings\":{"))
        val again = ManifestParser.parse(ManifestParser.toJson(m))
        assertEquals(mapOf("music_dance" to "a"), again.featureMappings)
    }

    @Test fun oldManifestsWithoutFeatureMappingsStillParse() {
        assertTrue(ManifestParser.parse(TestData.five().manifest()).featureMappings.isEmpty())
    }

    @Test fun tapReactionIsTheSafeShakeFallback() {
        val p = TestData.Pkg("c").seq("wave", 2, false); p.maps["ON_TAP"] = "wave"
        val a = reg(p)
        assertEquals("wave", FeatureAnimations(a).tapReaction())
        assertEquals("wave", a.idFor(CharacterEvent.ON_TAP))
    }
}
