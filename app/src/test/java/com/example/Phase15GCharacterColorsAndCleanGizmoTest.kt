package com.example

import com.example.engine.filament.FilamentMaterialLibrary
import com.example.engine.filament.FilamentSceneSync
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.model.MaterialData
import com.example.engine.model.ShadingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Phase15GCharacterColorsAndCleanGizmoTest {

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate project file: $relativePath (cwd=${File(".").absolutePath})")
    }

    @Test
    fun phase15g_packLinearUbyte4ColorBufferConvertsSrgbToLinearAndHandlesShortArrays() {
        val buf = FilamentSceneSync.packLinearUbyte4ColorBuffer(
            colors = floatArrayOf(0.5f, 1.0f, 0.0f),
            vCount = 2
        )
        assertEquals(8, buf.remaining())

        // Vertex 0: sRGB 0.5 -> linear ~0.214 (~54/255), 1.0 -> 255, 0.0 -> 0, alpha -> 255
        val r0 = buf.get().toInt() and 0xFF
        val g0 = buf.get().toInt() and 0xFF
        val b0 = buf.get().toInt() and 0xFF
        val a0 = buf.get().toInt() and 0xFF
        assertTrue("Expected linear sRGB 0.5f around 54..55, got $r0", r0 in 53..56)
        assertEquals(255, g0)
        assertEquals(0, b0)
        assertEquals(255, a0)

        // Vertex 1 (past end of short colors array) defaults safely to opaque white
        val r1 = buf.get().toInt() and 0xFF
        val g1 = buf.get().toInt() and 0xFF
        val b1 = buf.get().toInt() and 0xFF
        val a1 = buf.get().toInt() and 0xFF
        assertEquals(255, r1)
        assertEquals(255, g1)
        assertEquals(255, b1)
        assertEquals(255, a1)

        // Empty array / 0 vertices handled safely
        val emptyBuf = FilamentSceneSync.packLinearUbyte4ColorBuffer(FloatArray(0), 0)
        assertEquals(0, emptyBuf.remaining())
    }

    @Test
    fun phase15g_resolveShaderKindRoutesVertexColoredCharactersToPbrLitPro() {
        val dressedCharMat = MaterialData(
            baseColor = 0xFFDC2626L,
            subsurface = 0.25f,
            skinPreset = "WARM_SKIN"
        )
        assertEquals(
            FilamentShaderKind.PBR_LIT_PRO,
            FilamentMaterialLibrary.resolveShaderKind(dressedCharMat, ShadingMode.MATERIAL, useVertexColors = true)
        )
        assertEquals(
            FilamentShaderKind.SUBSURFACE_SKIN,
            FilamentMaterialLibrary.resolveShaderKind(dressedCharMat, ShadingMode.MATERIAL, useVertexColors = false)
        )
        assertEquals(
            FilamentShaderKind.SUBSURFACE_SKIN,
            FilamentMaterialLibrary.resolveShaderKind(
                MaterialData(shaderStyle = "SKIN"),
                ShadingMode.MATERIAL,
                useVertexColors = true
            )
        )
    }

    @Test
    fun phase15g_materialLibraryCacheVersionVertexColorAssignAndUbershaderNeutralFactor() {
        assertEquals("v182c", FilamentMaterialLibrary.CACHE_VERSION)
        val matSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentMaterialLibrary.kt").readText()
        assertFalse(
            "Shaders must NOT multiply baseColor over vertex colors",
            matSrc.contains("col.rgb *= getColor().rgb;")
        )
        val assignMatches = Regex("""col\.rgb = getColor\(\)\.rgb;""").findAll(matSrc).count()
        assertEquals("Expected all 4 vertex-colored shaders to assign col.rgb = getColor().rgb;", 4, assignMatches)
        assertTrue(
            "Ubershader fallback must pass neutral white baseColorFactor for vertex-colored meshes",
            matSrc.contains("floatArrayOf(1.0f, 1.0f, 1.0f, material.opacity.coerceIn(0f, 1f))")
        )
    }

    @Test
    fun phase15g_overlayRendererRemovesCenterCubesAndSkipsCharacterInvertedHull() {
        val overlaySrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentOverlayRenderer.kt").readText()
        assertFalse(
            "Move, Rotate, and Scale gizmos must not draw center cube at origin",
            overlaySrc.contains("addCube(triBatch, origin,")
        )
        assertTrue(
            "syncSelectionOutline must skip inverted-hull for characters and skinned meshes",
            overlaySrc.contains("isCharacterOrSkinned")
        )
        assertTrue(
            "syncSelectionOutline must pass materialLibrary when destroying outline entity",
            overlaySrc.contains("destroyOutlineEntity(engine, scene, materialLibrary)")
        )
        assertTrue(
            "Prop outlineWidth must be tightened to 0.008f",
            overlaySrc.contains("matInst.setParameter(\"outlineWidth\", 0.008f)")
        )
        assertTrue(
            "Character selection must draw a ground ring",
            overlaySrc.contains("segments = 36")
        )
    }
}
