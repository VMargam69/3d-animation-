package com.example

import com.example.engine.filament.FilamentBackendChoice
import com.example.engine.filament.FilamentBufferAction
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentEnvironmentManager
import com.example.engine.filament.FilamentHdriPreset
import com.example.engine.filament.FilamentMaterialLibrary
import com.example.engine.filament.FilamentQualityPreset
import com.example.engine.filament.FilamentSceneSync
import com.example.engine.filament.FilamentShaderKind
import com.example.engine.filament.FilamentViewportPreferences
import com.example.engine.model.MaterialData
import com.example.engine.model.ShadingMode
import com.google.android.filament.View
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase15AFilamentCoreEngineTest {

    @Test
    fun testGpuAwareBackendSelection() {
        assertEquals(
            FilamentBackendChoice.VULKAN,
            FilamentEngineController.selectBackend(
                rendererString = "Adreno (TM) 750",
                hardware = "qcom",
                socModel = "SM8650",
                sdkInt = 34
            )
        )
        assertEquals(
            FilamentBackendChoice.OPENGL,
            FilamentEngineController.selectBackend(
                rendererString = "Adreno (TM) 610",
                hardware = "qcom",
                sdkInt = 28
            )
        )
        assertEquals(
            FilamentBackendChoice.OPENGL,
            FilamentEngineController.selectBackend(
                rendererString = "Mali-G715 MC11",
                hardware = "mt6985",
                sdkInt = 34
            )
        )
        assertEquals(
            FilamentBackendChoice.OPENGL,
            FilamentEngineController.selectBackend(
                rendererString = "PowerVR Rogue GE8320",
                hardware = "mt6765",
                sdkInt = 31
            )
        )
        assertEquals(
            FilamentBackendChoice.OPENGL,
            FilamentEngineController.selectBackend(
                rendererString = "Android Emulator OpenGL ES Translator (SwiftShader)",
                hardware = "ranchu",
                sdkInt = 35
            )
        )
        assertEquals(
            FilamentBackendChoice.OPENGL,
            FilamentEngineController.selectBackend(rendererString = null, hardware = null, sdkInt = 34)
        )
    }

    @Test
    fun testThreeTierQualityPresetConfigurations() {
        val perf = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.PERFORMANCE)
        val bal = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.BALANCED)
        val cine = FilamentEngineController.buildQualityConfig(FilamentQualityPreset.CINEMA, bokehDofOverride = true)

        assertTrue(perf.useAgxToneMapper && bal.useAgxToneMapper && cine.useAgxToneMapper)
        assertTrue(perf.dynamicResEnabled && bal.dynamicResEnabled && cine.dynamicResEnabled)
        assertEquals(0.65f, perf.dynamicResMinScale, 0.001f)
        assertEquals(0.75f, bal.dynamicResMinScale, 0.001f)
        assertEquals(0.90f, cine.dynamicResMinScale, 0.001f)

        assertEquals(View.ShadowType.PCF, perf.shadowType)
        assertEquals(View.ShadowType.PCF, bal.shadowType)
        assertEquals(View.ShadowType.PCSS, cine.shadowType)

        assertFalse(perf.ssaoEnabled)
        assertFalse(perf.contactShadowsEnabled)
        assertTrue(bal.ssaoEnabled)
        assertTrue(bal.contactShadowsEnabled)
        assertFalse(bal.ssrEnabled)
        assertTrue(cine.ssrEnabled)
        assertTrue(cine.taaEnabled)
        assertTrue(cine.dofEnabled)
        assertTrue(cine.agxPunchyLook)
    }

    @Test
    fun testProceduralEquirectHdrAndShIrradianceSanity() {
        for (preset in FilamentHdriPreset.entries) {
            val w = 64
            val h = 32
            val hdr = FilamentEnvironmentManager.generateProceduralEquirectHdr(preset, w, h)
            assertEquals(w * h * 4, hdr.size)
            var maxLum = 0f
            for (i in 0 until w * h) {
                val r = hdr[i * 4]
                val g = hdr[i * 4 + 1]
                val b = hdr[i * 4 + 2]
                val a = hdr[i * 4 + 3]
                assertTrue("Non-finite HDR pixel in $preset", r.isFinite() && g.isFinite() && b.isFinite() && a.isFinite())
                assertTrue("Negative HDR radiance in $preset", r >= 0f && g >= 0f && b >= 0f)
                val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
                if (lum > maxLum) maxLum = lum
            }
            assertTrue("Expected bright HDR peak (> 2.0) for $preset, got $maxLum", maxLum > 2.0f)

            val sh = FilamentEnvironmentManager.computeShIrradiance3Band(hdr, w, h)
            assertEquals(27, sh.size)
            assertTrue("Expected positive L0 SH irradiance for $preset", sh[0] > 0f && sh[1] > 0f && sh[2] > 0f)
            assertTrue(sh.all { it.isFinite() })

            val halfBuf = FilamentEnvironmentManager.packRgba16fBuffer(hdr)
            assertEquals(w * h * 4 * 2, halfBuf.remaining())
        }
    }

    @Test
    fun testTriangleIndexBoundsSanitization_Issue10521() {
        val raw = intArrayOf(
            0, 1, 2,   // valid
            -1, 1, 2,  // negative index -> drop
            0, 4, 2,   // out-of-range (>= vertexCount=4) -> drop
            1, 1, 2,   // degenerate duplicate -> drop
            0, 2, 3,   // valid
            1, 2, 3    // valid
        )
        val clean = FilamentSceneSync.sanitizeTriangles(vertexCount = 4, rawIndices = raw)
        assertEquals(9, clean.size)
        assertTrue(clean.contentEquals(intArrayOf(0, 1, 2, 0, 2, 3, 1, 2, 3)))

        assertEquals(0, FilamentSceneSync.sanitizeTriangles(vertexCount = 2, rawIndices = raw).size)
        assertEquals(0, FilamentSceneSync.sanitizeTriangles(vertexCount = 10, rawIndices = intArrayOf(0, 1)).size)
    }

    @Test
    fun testDirtyHashIncrementalSyncAndInPlaceBufferClassification() {
        assertEquals(
            FilamentBufferAction.SKIP_UNCHANGED,
            FilamentSceneSync.classifyBufferUpdate(
                prevVersion = 42L, prevVertexCount = 100, prevIndexCount = 300,
                newVersion = 42L, newVertexCount = 100, newIndexCount = 300
            )
        )
        assertEquals(
            FilamentBufferAction.REUSE_IN_PLACE,
            FilamentSceneSync.classifyBufferUpdate(
                prevVersion = 42L, prevVertexCount = 100, prevIndexCount = 300,
                newVersion = 43L, newVertexCount = 100, newIndexCount = 300
            )
        )
        assertEquals(
            FilamentBufferAction.REBUILD_BUFFERS,
            FilamentSceneSync.classifyBufferUpdate(
                prevVersion = 42L, prevVertexCount = 100, prevIndexCount = 300,
                newVersion = 43L, newVertexCount = 104, newIndexCount = 312
            )
        )
        val m1 = FloatArray(16) { if (it % 5 == 0) 1f else 0f }
        val m2 = m1.copyOf().also { it[12] = 2.5f }
        assertTrue(FilamentSceneSync.computeTransformHash(m1) != FilamentSceneSync.computeTransformHash(m2))
    }

    @Test
    fun testDiskShaderCacheKeysAndMaterialClassifier() {
        val vkKey = FilamentMaterialLibrary.buildCacheFileName(
            FilamentShaderKind.PBR_LIT_PRO, FilamentBackendChoice.VULKAN
        )
        val glKey = FilamentMaterialLibrary.buildCacheFileName(
            FilamentShaderKind.PBR_LIT_PRO, FilamentBackendChoice.OPENGL
        )
        assertTrue(vkKey.contains("pbr_lit_pro") && vkKey.contains("vulkan") && vkKey.contains("v182") && vkKey.endsWith(".filamat"))
        assertTrue(glKey.contains("pbr_lit_pro") && glKey.contains("opengl") && glKey.contains("v182") && glKey.endsWith(".filamat"))
        assertTrue(vkKey != glKey)

        assertEquals(
            FilamentShaderKind.TOON_CEL,
            FilamentMaterialLibrary.resolveShaderKind(MaterialData(), ShadingMode.TOON)
        )
        assertEquals(
            FilamentShaderKind.SUBSURFACE_SKIN,
            FilamentMaterialLibrary.resolveShaderKind(MaterialData(subsurface = 0.4f), ShadingMode.MATERIAL)
        )
        assertEquals(
            FilamentShaderKind.CLOTH_SHEEN,
            FilamentMaterialLibrary.resolveShaderKind(MaterialData(shaderStyle = "CLOTH"), ShadingMode.MATERIAL)
        )
        assertEquals(
            FilamentShaderKind.GLASS_REFRACTIVE,
            FilamentMaterialLibrary.resolveShaderKind(MaterialData(shaderStyle = "GLASS", opacity = 0.35f, ior = 1.52f), ShadingMode.MATERIAL)
        )
        assertEquals(
            FilamentShaderKind.PBR_LIT_PRO,
            FilamentMaterialLibrary.resolveShaderKind(MaterialData(metallic = 0.8f, roughness = 0.2f), ShadingMode.MATERIAL)
        )
    }

    @Test
    fun testGpuSkinningAndMorphEligibilityAndTangentQuaternions() {
        assertTrue(FilamentSceneSync.isGpuSkinningEligible(boneCount = 64, jointIndicesSize = 400, jointWeightsSize = 400, vertexCount = 100))
        assertFalse(FilamentSceneSync.isGpuSkinningEligible(boneCount = 0, jointIndicesSize = 400, jointWeightsSize = 400, vertexCount = 100))
        assertFalse(FilamentSceneSync.isGpuSkinningEligible(boneCount = 256, jointIndicesSize = 400, jointWeightsSize = 400, vertexCount = 100))
        assertFalse(FilamentSceneSync.isGpuSkinningEligible(boneCount = 32, jointIndicesSize = 200, jointWeightsSize = 400, vertexCount = 100))

        assertTrue(FilamentSceneSync.isGpuMorphEligible(targetCount = 4, vertexCount = 500))
        assertFalse(FilamentSceneSync.isGpuMorphEligible(targetCount = 0, vertexCount = 500))
        assertFalse(FilamentSceneSync.isGpuMorphEligible(targetCount = 5, vertexCount = 500))

        val normals = floatArrayOf(
            0f, 1f, 0f,
            1f, 0f, 0f,
            0f, 0f, 1f,
            0f, -1f, 0f
        )
        val quats = FilamentSceneSync.buildFallbackTangentQuaternions(normals, 4)
        assertEquals(16, quats.size)
        for (i in 0 until 4) {
            val qx = quats[i * 4]; val qy = quats[i * 4 + 1]; val qz = quats[i * 4 + 2]; val qw = quats[i * 4 + 3]
            val norm = sqrt(qx * qx + qy * qy + qz * qz + qw * qw)
            assertTrue("Tangent quaternion $i must be finite unit length, got $norm", norm.isFinite() && norm in 0.98f..1.02f)
        }
    }

    @Test
    fun testSafeJvmFallbackAndLivePreferencesStateFlow() {
        // On desktop Robolectric JVM, native Filament .so libs are not loaded; controller must safely degrade.
        assertFalse(FilamentEngineController.hasFilamentNative)
        val ctrl = FilamentEngineController()
        assertFalse(ctrl.initialize())
        assertFalse(ctrl.isInitialized)
        assertFalse(ctrl.renderFrame(1_000_000L))
        ctrl.destroy() // must be safe no-op

        val origQuality = FilamentViewportPreferences.qualityPreset.value
        val origHdri = FilamentViewportPreferences.hdriPreset.value
        try {
            FilamentViewportPreferences.setQualityPreset(FilamentQualityPreset.CINEMA)
            assertEquals(FilamentQualityPreset.CINEMA, FilamentViewportPreferences.qualityPreset.value)
            FilamentViewportPreferences.setHdriPreset(FilamentHdriPreset.NEON_NIGHT)
            assertEquals(FilamentHdriPreset.NEON_NIGHT, FilamentViewportPreferences.hdriPreset.value)
        } finally {
            FilamentViewportPreferences.setQualityPreset(origQuality)
            FilamentViewportPreferences.setHdriPreset(origHdri)
        }
    }
}
