package com.example

import com.example.engine.filament.FilamentEnvironmentManager
import com.example.engine.filament.FilamentHdriPreset
import com.example.engine.filament.FilamentMaterialLibrary
import com.example.engine.filament.FilamentQualityPreset
import com.example.engine.filament.FilamentSceneSync
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.filament.computeWorldHitNormal
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.model.MeshData
import com.example.engine.model.Vec3
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteOrder

class Phase15FEngineStabilityAndPbrTest {

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("../$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate project file: $relativePath (cwd=${File(".").absolutePath})")
    }

    private fun halfToFloat(h: Short): Float {
        val bits = h.toInt() and 0xFFFF
        val sign = (bits and 0x8000) shl 16
        val exp = (bits ushr 10) and 0x1F
        val mant = bits and 0x03FF
        val fBits = when {
            exp == 0 && mant == 0 -> sign
            exp == 0 -> {
                var e = -14
                var m = mant
                while ((m and 0x0400) == 0) {
                    m = m shl 1
                    e--
                }
                m = m and 0x03FF
                sign or ((e + 127) shl 23) or (m shl 13)
            }
            exp == 31 -> sign or 0x7F800000 or (mant shl 13)
            else -> sign or ((exp - 15 + 127) shl 23) or (mant shl 13)
        }
        return java.lang.Float.intBitsToFloat(fBits)
    }

    @Test
    fun phase15f_cpuCubemapGeneratesFiniteNonZeroRgba16fFaces() {
        val faceSize = 32
        val expectedFaceBytes = faceSize * faceSize * 4 * 2 // 8192
        val expectedOffsets = IntArray(6) { it * expectedFaceBytes }

        for (preset in listOf(FilamentHdriPreset.STUDIO_SOFTBOX, FilamentHdriPreset.GOLDEN_SUNSET)) {
            val equirect = FilamentEnvironmentManager.generateProceduralEquirectHdr(preset, 64, 32)
            val (buf, offsets) = FilamentEnvironmentManager.generateCpuCubemapRgba16fData(
                equirectData = equirect,
                width = 64,
                height = 32,
                faceSize = faceSize
            )
            assertEquals(expectedFaceBytes * 6, buf.remaining())
            assertArrayEquals(expectedOffsets, offsets)

            val dup = buf.duplicate().order(ByteOrder.nativeOrder())
            var nonZeroRgb = 0
            while (dup.remaining() >= 8) {
                val r = halfToFloat(dup.short)
                val g = halfToFloat(dup.short)
                val b = halfToFloat(dup.short)
                val a = halfToFloat(dup.short)
                assertTrue("Non-finite R in $preset: $r", r.isFinite())
                assertTrue("Non-finite G in $preset: $g", g.isFinite())
                assertTrue("Non-finite B in $preset: $b", b.isFinite())
                assertEquals("Alpha must be 1.0 in $preset", 1.0f, a, 0.01f)
                if (r > 0.001f || g > 0.001f || b > 0.001f) {
                    nonZeroRgb++
                }
            }
            assertTrue("Expected non-zero studio reflection texels for $preset, got $nonZeroRgb", nonZeroRgb > faceSize * faceSize)
        }
    }

    @Test
    fun phase15f_orthoHalfExtentsMatchSceneViewportPickerOneToOne() {
        val cases = listOf(
            6.0f to 0.45f,
            10.0f to 1.77f,
            0.01f to 1.0f,
            25.0f to 2.2f
        )
        for ((distance, aspect) in cases) {
            val (halfW, halfH) = FilamentSceneSync.computeOrthoHalfExtents(distance, aspect)
            val clampedDist = distance.coerceIn(
                SceneViewportPicker.MIN_CAMERA_DISTANCE,
                SceneViewportPicker.MAX_CAMERA_DISTANCE
            )
            val safeAspect = aspect.coerceIn(0.25f, 4.0f)
            val expectedHalfH = (clampedDist * SceneViewportPicker.ORTHO_HALF_HEIGHT_FACTOR).coerceAtLeast(0.06f).toDouble()
            val expectedHalfW = expectedHalfH * safeAspect
            assertEquals("halfH mismatch for dist=$distance", expectedHalfH, halfH, 1e-6)
            assertEquals("halfW mismatch for dist=$distance aspect=$aspect", expectedHalfW, halfW, 1e-6)
        }
    }

    @Test
    fun phase15f_directionalShadowConfigMatchesQualityTiers() {
        val perf = FilamentSceneSync.computeDirectionalShadowConfig(FilamentQualityPreset.PERFORMANCE)
        assertEquals(1024, perf.mapSize)
        assertEquals(1, perf.shadowCascades)
        assertFalse(perf.screenSpaceContactShadows)

        val bal = FilamentSceneSync.computeDirectionalShadowConfig(FilamentQualityPreset.BALANCED)
        assertEquals(1024, bal.mapSize)
        assertEquals(2, bal.shadowCascades)
        assertFalse(bal.screenSpaceContactShadows)

        val cine = FilamentSceneSync.computeDirectionalShadowConfig(FilamentQualityPreset.CINEMA)
        assertEquals(2048, cine.mapSize)
        assertEquals(2, cine.shadowCascades)
        assertTrue(cine.screenSpaceContactShadows)
    }

    @Test
    fun phase15f_warmUpOrderQueuesOverlaysFirstAndRemovesSharedUbershaderPool() {
        val order = FilamentMaterialLibrary.buildWarmUpShaderOrder()
        val firstPbr = order.indexOf(FilamentShaderKind.PBR_LIT_PRO)
        assertTrue("PBR_LIT_PRO must be present in warm-up order", firstPbr >= 4)

        val overlayKinds = listOf(
            FilamentShaderKind.OVERLAY_UNLIT_XRAY,
            FilamentShaderKind.OVERLAY_UNLIT_DEPTH,
            FilamentShaderKind.INFINITE_GRID,
            FilamentShaderKind.SELECTION_OUTLINE
        )
        for (kind in overlayKinds) {
            val idx = order.indexOf(kind)
            assertTrue("$kind must compile before PBR_LIT_PRO (idx=$idx, pbr=$firstPbr)", idx in 0 until firstPbr)
        }
        assertEquals(FilamentShaderKind.entries.size, order.toSet().size)

        val matSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentMaterialLibrary.kt").readText()
        assertFalse("Shared ubershaderPool must be removed", matSrc.contains("ubershaderPool"))
        assertTrue("In-place parameter updater must exist", matSrc.contains("fun updateMaterialInstanceParams("))
        assertTrue("Leak-free release helper must exist", matSrc.contains("fun releaseMaterialInstance("))
        assertTrue("Overlay Ubershader fallback must exist", matSrc.contains("isUbershaderInstance"))

        val surfaceSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentViewportSurface.kt").readText()
        assertTrue("onDispose must release overlay material instances", surfaceSrc.contains("overlayRenderer.destroy(eng, scn, matLibrary)"))
        assertTrue("onDispose must release sceneSync material instances", surfaceSrc.contains("sceneSync.destroy(eng, scn, matLibrary)"))
    }

    @Test
    fun phase15f_offscreenRendererDefaultsToPerformanceAndSafeStartupBackend() {
        val offscreenSrc = resolveProjectFile("app/src/main/java/com/example/engine/filament/FilamentOffscreenRenderer.kt").readText()
        assertTrue(
            "FilamentOffscreenSession must default to PERFORMANCE",
            offscreenSrc.contains("qualityPreset: FilamentQualityPreset = FilamentQualityPreset.PERFORMANCE")
        )
        assertTrue(
            "FilamentOffscreenSession must use selectSafeStartupBackend()",
            offscreenSrc.contains("FilamentEngineController.selectSafeStartupBackend()")
        )
        assertTrue(
            "FilamentOffscreenSession must configure camera exposure",
            offscreenSrc.contains("cam.setExposure(16.0f, 1.0f / 125.0f, 100.0f)")
        )
    }

    @Test
    fun phase15f_computeWorldHitNormalTransformsAndHandlesDegenerateInputs() {
        // Triangle in XY plane (CCW facing +Z)
        val mesh = MeshData(
            vertices = floatArrayOf(
                0f, 0f, 0f,
                1f, 0f, 0f,
                0f, 1f, 0f
            ),
            normals = floatArrayOf(
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f
            ),
            uvs = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f),
            indices = intArrayOf(0, 1, 2)
        )
        // Rotate +90 deg around Y (maps local +Z to world +X), column-major
        val rotY90 = floatArrayOf(
            0f, 0f, -1f, 0f,
            0f, 1f, 0f, 0f,
            1f, 0f, 0f, 0f,
            0f, 0f, 0f, 1f
        )
        val worldN = computeWorldHitNormal(mesh, 0, rotY90)
        assertEquals(1f, worldN.x, 1e-4f)
        assertEquals(0f, worldN.y, 1e-4f)
        assertEquals(0f, worldN.z, 1e-4f)

        // Invalid triangle index & null mesh must fall back cleanly to (0, 1, 0)
        val fallbackBadIdx = computeWorldHitNormal(mesh, 5, rotY90)
        assertEquals(Vec3(0f, 1f, 0f), fallbackBadIdx)
        val fallbackNull = computeWorldHitNormal(null, 0, rotY90)
        assertEquals(Vec3(0f, 1f, 0f), fallbackNull)
    }
}
