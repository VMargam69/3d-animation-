package com.example

import com.example.engine.gl.ShaderLibrary
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.model.SkyEnvironmentPreset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Verifies Blender-style true-color selection (no interior orange wash),
 * Material (PBR) custom-light brightness parity with Toon, clean foreground fog falloff,
 * and neutral-balanced VILLAGE_SUNSET SH irradiance.
 */
class MaterialClarityAndSelectionTest {

    @Test
    fun testSelectionHasNoInteriorOrangeWash() {
        val frag = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("uIsSelected uniform must remain declared for GL binding stability", frag.contains("uniform int uIsSelected;"))
        assertFalse("Interior selectionOrange face tint must be removed from all branches", frag.contains("+= selectionOrange"))
        assertFalse("Unused local selectionOrange declaration should be removed", frag.contains("vec3 selectionOrange"))
    }

    @Test
    fun testPbrCustomLightDiffuseGainMatchesToonParity() {
        val frag = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("PBR custom-light loop must define pbrDirectGain = 2.35", frag.contains("const float pbrDirectGain = 2.35;"))
        assertTrue("PBR custom-light loop must apply (pbrDirectGain / PI)", frag.contains("kD * albedo * (pbrDirectGain / PI)"))
    }

    @Test
    fun testAtmosphericFogClearsForegroundSubjects() {
        val frag = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("Distance fog must start at uFogDistance * 0.38", frag.contains("uFogDistance * 0.38"))
        assertTrue("Height fog distance factor must start at 10.0m", frag.contains("dist - 10.0"))
        assertTrue("Height fog must cap at 0.38", frag.contains("0.0, 0.38"))
    }

    @Test
    fun testVillageSunsetShAmbientIsNeutralBalanced() {
        val cfg = SkyEnvironmentManager.presetConfig(SkyEnvironmentPreset.VILLAGE_SUNSET)
        val evaluated = SkyEnvironmentManager.evaluateLighting(cfg)
        val sh = evaluated.shIrradianceBands3
        assertTrue("SH band-0 R-G delta must be < 0.08f (was ${abs(sh[0] - sh[1])})", abs(sh[0] - sh[1]) < 0.08f)
        assertTrue("SH band-0 must preserve healthy ambient floor (R=${sh[0]})", sh[0] >= 0.56f)
        assertTrue("SH band-0 must preserve healthy ambient floor (G=${sh[1]})", sh[1] >= 0.56f)
        assertTrue("SH band-0 must preserve healthy ambient floor (B=${sh[2]})", sh[2] >= 0.56f)
    }
}
