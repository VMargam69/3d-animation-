package com.example

import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.VfxParticlePreset
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ScriptCommand
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/**
 * Phase 7A.2 Test Suite — Verifies Filament translucent/emissive VFX shading support,
 * LAYER_OVERLAY export isolation, flat XZ GroundRing orientation, spark/streak energy clashes,
 * and 4-frame anime impact flash (dimFrames = 1, flashFrames = 3).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase7A2VfxPolishTest {

    private fun resolveProjectFile(relative: String): File {
        val candidates = listOf(File(relative), File("..", relative), File("../..", relative))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relative from ${File(".").absolutePath}")
    }

    @Test
    fun testFilamentMaterialLibraryProvidesVfxShadingAndLayerIsolation() {
        val matSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentMaterialLibrary.kt").readText()
        assertTrue("Filament must expose PBR_LIT_PRO shader", FilamentShaderKind.entries.contains(FilamentShaderKind.PBR_LIT_PRO))
        assertTrue("Filament must expose GLASS_REFRACTIVE shader", FilamentShaderKind.entries.contains(FilamentShaderKind.GLASS_REFRACTIVE))
        assertTrue("Filament must expose TOON_CEL shader", FilamentShaderKind.entries.contains(FilamentShaderKind.TOON_CEL))
        assertTrue("Filament PBR material must wire emissive output", matSrc.contains("material.emissive"))
        assertTrue("Filament overlay layers must remain distinct", FilamentEngineController.LAYER_SCENE != FilamentEngineController.LAYER_OVERLAY)
    }

    @Test
    fun testClashCollisionFlatGroundRingNoDebrisAndThreeFlashFrames() {
        val res = DraftRigScriptEngine.applyCommands(
            SceneDocument(projectName = "Scene_6_Clash"),
            listOf(
                ScriptCommand(
                    "fuse_aaa_vfx",
                    JSONObject()
                        .put("prefix", "Clash")
                        .put("kind_a", "energy_wave")
                        .put("kind_b", "violet_void")
                        .put("mode", "CLASH_COLLISION")
                        .put("pos", JSONArray(listOf(-4.0, 1.2, 0.0)))
                        .put("target", JSONArray(listOf(4.0, 1.2, 0.0)))
                        .put("scale", 1.0)
                        .put("start_frame", 0)
                        .put("end_frame", 60)
                        .put("impact_frames", true)
                )
            )
        )
        assertTrue("CLASH_COLLISION fuse_aaa_vfx must succeed: ${res.logs}", res.ok)

        val groundRings = res.scene.nodes.filter { it.name.contains("GroundRing") }
        assertTrue("Expected at least 1 GroundRing node in clash", groundRings.isNotEmpty())
        for (ring in groundRings) {
            assertTrue("GroundRing '${ring.name}' must be flat in XZ (rot.x=${ring.transform.rotation.x})", abs(ring.transform.rotation.x) < 0.001f)
            assertTrue("GroundRing '${ring.name}' must have rot.y=0 (got ${ring.transform.rotation.y})", abs(ring.transform.rotation.y) < 0.001f)
            assertTrue("GroundRing '${ring.name}' must have rot.z=0 (got ${ring.transform.rotation.z})", abs(ring.transform.rotation.z) < 0.001f)
        }

        val debrisCount = res.scene.vfxEmitters.count { it.preset == VfxParticlePreset.DEBRIS_ROCKS }
        assertEquals("Energy clash must spawn zero muddy DEBRIS_ROCKS emitters", 0, debrisCount)
        assertTrue(
            "Energy clash must emit glowing STREAKS",
            res.scene.vfxEmitters.any { it.preset == VfxParticlePreset.STREAKS }
        )
        assertTrue(
            "Energy clash must emit SHOCKWAVE_RING",
            res.scene.vfxEmitters.any { it.preset == VfxParticlePreset.SHOCKWAVE_RING }
        )

        assertTrue("Expected ImpactFrameEvent on clash", res.scene.impactFrames.isNotEmpty())
        val ev = res.scene.impactFrames.first()
        assertEquals("Impact frame dimFrames must be 1", 1, ev.dimFrames)
        assertEquals("Impact frame flashFrames must be 3", 3, ev.flashFrames)
    }
}
