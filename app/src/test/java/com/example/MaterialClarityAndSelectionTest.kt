package com.example

import com.example.engine.filament.FilamentShaderKind
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.model.SkyEnvironmentPreset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * Verifies Blender-style true-color selection (dedicated SELECTION_OUTLINE shader with zero
 * interior wash), Filament physically based shading + atmospheric fog clearance,
 * and neutral-balanced VILLAGE_SUNSET SH irradiance.
 */
class MaterialClarityAndSelectionTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun testSelectionHasNoInteriorOrangeWash() {
        val matSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentMaterialLibrary.kt").readText()
        assertTrue(
            "Filament must expose dedicated SELECTION_OUTLINE shader kind",
            FilamentShaderKind.entries.contains(FilamentShaderKind.SELECTION_OUTLINE)
        )
        assertTrue(
            "SELECTION_OUTLINE must render emissive silhouette border without interior wash",
            matSrc.contains("SELECTION_OUTLINE_FRAGMENT_GLSL") && matSrc.contains("material.emissive = vec4(materialParams.outlineColor.rgb")
        )
        assertFalse("Interior selectionOrange face tint must not exist in Filament shaders", matSrc.contains("+= selectionOrange"))
    }

    @Test
    fun testPbrUsesFilamentPhysicallyBasedShading() {
        val matSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentMaterialLibrary.kt").readText()
        assertTrue("Filament PBR library must define PBR_LIT_PRO shader kind", FilamentShaderKind.entries.contains(FilamentShaderKind.PBR_LIT_PRO))
        assertTrue("Filament PBR library must use ShadingModel.LIT", matSrc.contains("Shading.LIT"))
        assertTrue("Filament PBR material must wire roughness/metallic/baseColor", matSrc.contains("material.roughness") && matSrc.contains("material.metallic"))
    }

    @Test
    fun testAtmosphericFogClearsForegroundSubjects() {
        val controllerSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentEngineController.kt").readText()
        assertTrue("Atmospheric fog must start at >= 6m to clear foreground subjects", controllerSrc.contains("distance.coerceIn(6f, 200f)"))
        assertTrue("Atmospheric fog must cap maximumOpacity at 0.85f", controllerSrc.contains("maximumOpacity.coerceIn(0f, 0.85f)"))
        assertTrue("Atmospheric fog must disable in PERFORMANCE preset", controllerSrc.contains("preset != FilamentQualityPreset.PERFORMANCE"))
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
