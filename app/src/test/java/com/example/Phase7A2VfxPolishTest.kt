package com.example

import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.SceneDocument
import com.example.engine.model.VfxParticlePreset
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ScriptCommand
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

/**
 * Phase 7A.2 Test Suite — Verifies additive plasma VFX blending (with #00FF00 Green Screen
 * cutout safety), organic scrolling vertex ripple, smooth anti-faceted plasma shading without
 * interior selection wash, flat XZ GroundRing orientation, spark/streak energy clashes, and
 * 4-frame anime impact flash (dimFrames = 1, flashFrames = 3).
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
    fun testDrawStylizedVfxPassUsesAdditiveBlendWithGreenScreenFallback() {
        val renderer = resolveProjectFile("app/src/main/java/com/example/engine/gl/GlSceneRenderer.kt").readText()
        val start = renderer.indexOf("private fun drawStylizedVfxPass(")
        assertTrue("drawStylizedVfxPass must exist", start >= 0)
        val end = renderer.indexOf("private fun drawVignetteOverlayPass(", start)
        assertTrue("drawVignetteOverlayPass boundary must exist", end > start)
        val body = renderer.substring(start, end)

        assertTrue("Must branch on greenScreenEnabled", body.contains("if (greenScreenEnabled)"))
        assertTrue("Normal mode must use GL_ONE additive blending", body.contains("GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)"))
        assertTrue("Green Screen mode and post-pass restore must use GL_ONE_MINUS_SRC_ALPHA", body.countOccurrences("GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)") >= 2)
    }

    @Test
    fun testStylizedVfxVertexShaderHasOrganicVertexRipple() {
        val vert = ShaderLibrary.STYLIZED_VFX_VERTEX_SHADER
        assertTrue("Vertex shader must declare uTimeSeconds", vert.contains("uniform float uTimeSeconds;"))
        assertTrue("Vertex shader must declare uScrollSpeed", vert.contains("uniform float uScrollSpeed;"))
        assertTrue("Vertex shader must declare uErosion", vert.contains("uniform float uErosion;"))
        assertTrue("Vertex shader must compute displacedPos ripple", vert.contains("vec3 displacedPos = aPosition + normalize(aNormal"))
        assertTrue("Vertex shader must pass displacedPos as vLocalPos", vert.contains("vLocalPos = displacedPos;"))
    }

    @Test
    fun testStylizedVfxFragmentShaderSmoothPlasmaNoSelectionWash() {
        val frag = ShaderLibrary.STYLIZED_VFX_FRAGMENT_SHADER
        assertTrue("Fragment shader must keep uniform int uSelected; declared", frag.contains("uniform int uSelected;"))
        assertFalse("Interior uSelected == 1 color wash must be removed", frag.contains("uSelected == 1 && uGreenScreen == 0"))
        assertTrue("Fragment shader must keep #00FF00 Green Screen discard", frag.contains("if (uGreenScreen == 1 && finalAlpha < 0.25)"))
        assertTrue("Fragment shader must use smoothstep anti-faceted cel banding", frag.contains("smoothstep(0.18, 0.82, fract(scaledEnergy))"))
        assertTrue("Fragment shader must include soft plasma corona", frag.contains("float corona = pow(clamp(1.0 - ndv, 0.0, 1.0), 2.0);"))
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

    private fun String.countOccurrences(needle: String): Int {
        var idx = 0
        var count = 0
        while (true) {
            val found = indexOf(needle, idx)
            if (found < 0) return count
            count++
            idx = found + needle.length
        }
    }
}
