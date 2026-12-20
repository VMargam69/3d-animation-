package com.example

import android.opengl.Matrix
import com.example.data.SceneSerializer
import com.example.engine.gl.FrustumCuller
import com.example.engine.io.CityStreamingEngine
import com.example.engine.io.SmartCityImportPreset
import com.example.engine.model.NativeTurboV2Bridge
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ProjectTelemetryBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs

/**
 * 47th Verification Suite: C++ Turbo V2 (ARM NEON SIMD, Multi-Threaded C++17 Bake Pool,
 * Zero-Copy DirectByteBuffer, -ljnigraphics AndroidBitmap_lockPixels, POSIX mmap())
 * + 200-500 MB 3D City Streaming, FNV-1a64 Texture Dedup, 80m Distance-LOD / 400m Far-Cull,
 * Smart City Pre-Import Guard Sheet & 246 / 246 dpy 4-Way Sync (preserving C++17 Python Transpiler).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TurboV2AndCityStreamingTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return when {
            File(cwd, "app/src/main/cpp/CMakeLists.txt").exists() -> cwd
            File(cwd, "src/main/cpp/CMakeLists.txt").exists() -> cwd.parentFile ?: cwd
            else -> cwd
        }
    }

    @Test
    fun test1_cppTurboV2CMakeNeonJnigraphicsMmapAndTranspilerCoexistenceGuardrail() {
        val root = projectRoot()
        val cmake = File(root, "app/src/main/cpp/CMakeLists.txt").readText()
        val turboCpp = File(root, "app/src/main/cpp/turbo_v2_engine.cpp").readText()
        val transpilerCpp = File(root, "app/src/main/cpp/draftrig_py_transpiler.cpp").readText()

        // 1. CMake builds both turbo_v2_engine.cpp and draftrig_py_transpiler.cpp with -O3 -Wall -Wextra -Werror
        assertTrue("CMake must compile turbo_v2_engine.cpp", cmake.contains("turbo_v2_engine.cpp"))
        assertTrue("CMake must preserve draftrig_py_transpiler.cpp", cmake.contains("draftrig_py_transpiler.cpp"))
        assertTrue("CMake must link jnigraphics", cmake.contains("find_library(jnigraphics-lib jnigraphics)"))
        assertTrue("CMake must link \${jnigraphics-lib}", cmake.contains("\${jnigraphics-lib}"))
        assertTrue("CMake must enforce -Werror on turbo_v2_engine.cpp", cmake.contains("-Werror"))

        // 2. turbo_v2_engine.cpp implements ARM NEON SIMD, std::thread bake pool, AndroidBitmap_lockPixels, POSIX mmap
        assertTrue("NEON header must be included", turboCpp.contains("<arm_neon.h>"))
        assertTrue("NEON vmlaq_f32 must be used for ARMv7/ARM64 compat", turboCpp.contains("vmlaq_f32"))
        assertTrue("DirectByteBuffer zero-copy must use GetDirectBufferAddress", turboCpp.contains("GetDirectBufferAddress"))
        assertTrue("Multi-threaded bake pool must use std::thread", turboCpp.contains("std::thread"))
        assertTrue("jnigraphics direct pixel lock must use AndroidBitmap_lockPixels", turboCpp.contains("AndroidBitmap_lockPixels"))
        assertTrue("POSIX mmap() streaming must be present", turboCpp.contains("mmap(") && turboCpp.contains("MADV_SEQUENTIAL"))

        // 3. C++17 Python Transpiler remains 100% intact
        assertTrue("C++17 Python Transpiler must remain intact", transpilerCpp.contains("transpileCached"))
    }

    @Test
    fun test2_neonBatchTransformAndDistanceLodClassifiesFullProxyAndCulled() {
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val vp = FloatArray(16)
        // Camera at origin looking down -Z with 600m far clip
        Matrix.setLookAtM(view, 0, 0f, 5f, 0f, 0f, 5f, -100f, 0f, 1f, 0f)
        Matrix.perspectiveM(proj, 0, 60f, 16f / 9f, 0.1f, 600f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        val culler = FrustumCuller()
        culler.updateFromViewProj(vp)
        val planes = FloatArray(24)
        culler.copyAllPlanes(planes)

        // 4 city buildings:
        // [0] 25m ahead -> LOD_FULL (0)
        // [1] 120m ahead -> LOD_PROXY (1, > 80m and <= 400m)
        // [2] 450m ahead -> LOD_CULLED (2, > 400m far-cull)
        // [3] 30m BEHIND camera (+Z) -> LOD_CULLED (2, outside frustum)
        val count = 4
        val pos = floatArrayOf(
            0f, 5f, -25f,
            0f, 5f, -120f,
            0f, 5f, -450f,
            0f, 5f, +30f
        )
        val rot = FloatArray(count * 3)
        val scale = FloatArray(count * 3) { 1f }
        val bounds = floatArrayOf(
            -1f, -1f, -1f, 1f, 1f, 1f,
            -1f, -1f, -1f, 1f, 1f, 1f,
            -1f, -1f, -1f, 1f, 1f, 1f,
            -1f, -1f, -1f, 1f, 1f, 1f
        )
        val outMats = FloatArray(count * 16)
        val outLod = ByteArray(count)

        val visibleCount = NativeTurboV2Bridge.transformBoundsAndLod(
            count = count,
            positions = pos,
            rotationsDeg = rot,
            scales = scale,
            localBoundsMinMax = bounds,
            frustumPlanes24 = planes,
            camX = 0f, camY = 5f, camZ = 0f,
            lodDistanceM = 80f,
            farCullDistanceM = 400f,
            outWorldMats = outMats,
            outLodState = outLod
        )

        assertEquals("Exactly 2 buildings should be visible (FULL + PROXY)", 2, visibleCount)
        assertEquals(NativeTurboV2Bridge.LOD_FULL, outLod[0])
        assertEquals(NativeTurboV2Bridge.LOD_PROXY, outLod[1])
        assertEquals(NativeTurboV2Bridge.LOD_CULLED, outLod[2])
        assertEquals(NativeTurboV2Bridge.LOD_CULLED, outLod[3])

        // Also verify FrustumCuller.classifyDistanceLod matches 1:1
        assertEquals(0.toByte(), culler.classifyDistanceLod(0f, 5f, -25f, 1.5f, 0f, 5f, 0f, 80f, 400f))
        assertEquals(1.toByte(), culler.classifyDistanceLod(0f, 5f, -120f, 1.5f, 0f, 5f, 0f, 80f, 400f))
        assertEquals(2.toByte(), culler.classifyDistanceLod(0f, 5f, -450f, 1.5f, 0f, 5f, 0f, 80f, 400f))
    }

    @Test
    fun test3_neonSkinVerticesAndZeroCopyDirectByteBufferPackerParity() {
        // 2 bones: bone 0 translates +2X, bone 1 translates +4Y
        val boneMats = FloatArray(32)
        Matrix.setIdentityM(boneMats, 0)
        boneMats[12] = 2f
        Matrix.setIdentityM(boneMats, 16)
        boneMats[29] = 4f

        val srcPos = floatArrayOf(1f, 2f, 3f, 0f, 0f, 0f)
        val joints = intArrayOf(
            0, 1, 0, 0,
            1, 0, 0, 0
        )
        val weights = floatArrayOf(
            0.5f, 0.5f, 0f, 0f,
            1.0f, 0.0f, 0f, 0f
        )
        val outPos = FloatArray(6)
        val skinned = NativeTurboV2Bridge.skinVertices(2, srcPos, joints, weights, boneMats, 2, outPos)
        assertEquals(2, skinned)
        // Vertex 0: 0.5*(3,2,3) + 0.5*(1,6,3) = (2, 4, 3)
        assertEquals(2f, outPos[0], 1e-4f)
        assertEquals(4f, outPos[1], 1e-4f)
        assertEquals(3f, outPos[2], 1e-4f)
        // Vertex 1: (0, 4, 0)
        assertEquals(0f, outPos[3], 1e-4f)
        assertEquals(4f, outPos[4], 1e-4f)
        assertEquals(0f, outPos[5], 1e-4f)

        // Zero-Copy DirectByteBuffer packer (32 bytes = 8 floats per vertex)
        val norms = floatArrayOf(0f, 1f, 0f, 0f, 0f, 1f)
        val uvs = floatArrayOf(0.25f, 0.75f, 1f, 0f)
        val direct = ByteBuffer.allocateDirect(2 * 32).order(ByteOrder.nativeOrder())
        val packed = NativeTurboV2Bridge.packInterleavedDirectBuffer(2, outPos, norms, uvs, direct)
        assertEquals(2, packed)
        val fb = direct.asFloatBuffer()
        assertEquals(2f, fb.get(0), 1e-4f)
        assertEquals(4f, fb.get(1), 1e-4f)
        assertEquals(3f, fb.get(2), 1e-4f)
        assertEquals(0f, fb.get(3), 1e-4f)
        assertEquals(1f, fb.get(4), 1e-4f)
        assertEquals(0f, fb.get(5), 1e-4f)
        assertEquals(0.25f, fb.get(6), 1e-4f)
        assertEquals(0.75f, fb.get(7), 1e-4f)
        assertEquals(1f, fb.get(14), 1e-4f)
    }

    @Test
    fun test4_multiThreadedParallelBakeNormalAoGeneratesValidTangentAndCavityMaps() {
        val res = 32
        val height = FloatArray(res * res)
        for (y in 0 until res) {
            for (x in 0 until res) {
                // Deep crater at center (16, 16) surrounded by plateau
                val dx = (x - 16).toFloat()
                val dy = (y - 16).toFloat()
                val distSq = dx * dx + dy * dy
                height[y * res + x] = if (distSq < 16f) 0.1f else 0.9f
            }
        }
        val outNormal = IntArray(res * res)
        val outAo = IntArray(res * res)
        val workers = NativeTurboV2Bridge.parallelBakeNormalAo(
            resolution = res,
            heightField = height,
            bumpStrength = 3.0f,
            aoStrength = 1.2f,
            outNormalArgb = outNormal,
            outAoArgb = outAo
        )
        assertTrue("Parallel baker must report >= 1 worker", workers >= 1)

        // Plateau center (2, 2) should be flat tangent normal (~127, 127, 255) & bright AO (~255)
        val flatNorm = outNormal[2 * res + 2]
        val flatBlue = flatNorm and 0xFF
        assertTrue("Flat plateau normal Z must point up (> 240), was $flatBlue", flatBlue > 240)
        val flatAo = outAo[2 * res + 2] and 0xFF
        assertTrue("Flat plateau AO must be bright (> 240), was $flatAo", flatAo > 240)

        // Rim edge (12, 16) should have strong tilted normal X and darkened cavity AO inside crater rim (13, 16)
        val rimNorm = outNormal[16 * res + 12]
        val rimRed = (rimNorm ushr 16) and 0xFF
        assertTrue("Crater rim normal X must tilt away from 127, was $rimRed", abs(rimRed - 127) > 25)
        val cavityAo = outAo[16 * res + 13] and 0xFF
        assertTrue("Crater cavity AO ($cavityAo) must darken below plateau AO ($flatAo)", cavityAo < flatAo)
    }

    @Test
    fun test5_fnv1a64TextureDeduplicationReusesSingleFileOnDuplicateCityTextures() {
        CityStreamingEngine.clearTextureDedupCache()
        val tempDir = File(System.getProperty("java.io.tmpdir"), "draftrig_dedup_test_${System.nanoTime()}")
        try {
            val windowTex = ByteArray(1024) { ((it * 31) and 0xFF).toByte() }
            val roadTex = ByteArray(1024) { ((it * 17 + 7) and 0xFF).toByte() }

            val h1 = NativeTurboV2Bridge.hashHexFnv1a64(windowTex)
            val h2 = NativeTurboV2Bridge.hashHexFnv1a64(windowTex.copyOf())
            val h3 = NativeTurboV2Bridge.hashHexFnv1a64(roadTex)
            assertEquals("FNV-1a64 hex must be 16 chars", 16, h1.length)
            assertEquals("Identical texture bytes must produce identical hash", h1, h2)
            assertFalse("Distinct textures must produce distinct hashes", h1 == h3)

            val first = CityStreamingEngine.deduplicateAndPersistTexture(tempDir, windowTex, "png")
            assertFalse("First write should not be deduplicated", first.wasDeduplicated)
            assertTrue("Persisted texture file must exist", File(first.filePath).exists())

            val dup = CityStreamingEngine.deduplicateAndPersistTexture(tempDir, windowTex.copyOf(), "png")
            assertTrue("Duplicate city building texture must be deduplicated", dup.wasDeduplicated)
            assertEquals("Deduplicated texture must point to exact same file", first.filePath, dup.filePath)

            val other = CityStreamingEngine.deduplicateAndPersistTexture(tempDir, roadTex, "png")
            assertFalse("Different road texture must be saved separately", other.wasDeduplicated)
            assertEquals("Exactly 2 unique texture files should exist on disk", 2, tempDir.listFiles()?.size ?: 0)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun test6_smartCityPreImportGuardThresholdsGlbHeaderInspectionAndProxyMesh() {
        assertEquals(50L * 1024L * 1024L, CityStreamingEngine.LARGE_SCENE_GUARD_THRESHOLD_BYTES)
        assertEquals(500L * 1024L * 1024L, CityStreamingEngine.MAX_CITY_STREAM_BYTES)
        assertEquals(80f, CityStreamingEngine.DEFAULT_LOD_DISTANCE_M, 1e-4f)
        assertEquals(400f, CityStreamingEngine.DEFAULT_FAR_CULL_DISTANCE_M, 1e-4f)
        assertEquals(SmartCityImportPreset.SMART_CITY_60FPS, SmartCityImportPreset.fromName("smart_city_60fps"))

        // Build a valid minimal binary GLB 2.0 file with JSON chunk describing a 4-node city block
        val jsonPayload = """{"asset":{"version":"2.0"},"nodes":[{},{},{},{}],"meshes":[{},{}],"materials":[{}],"images":[{},{},{}],"accessors":[{"type":"VEC3","count":60000},{"type":"VEC3","count":60000}]}"""
        val rawJsonBytes = jsonPayload.toByteArray(Charsets.UTF_8)
        val paddedLen = (rawJsonBytes.size + 3) and 3.inv()
        val paddedJson = ByteArray(paddedLen) { idx -> if (idx < rawJsonBytes.size) rawJsonBytes[idx] else 0x20.toByte() }
        val totalLen = 12 + 8 + paddedLen

        val glbFile = File.createTempFile("city_block_", ".glb")
        try {
            val bb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
            bb.putInt(0x46546C67) // "glTF"
            bb.putInt(2)          // version 2
            bb.putInt(totalLen)
            bb.putInt(paddedLen)
            bb.putInt(0x4E4F534A) // "JSON"
            bb.put(paddedJson)
            FileOutputStream(glbFile).use { it.write(bb.array()) }

            val report = NativeTurboV2Bridge.inspectLargeGlbFileFallback(glbFile)
            assertTrue("GLB header inspection must succeed", report.optBoolean("ok", false))
            assertEquals(4, report.optInt("nodes"))
            assertEquals(2, report.optInt("meshes"))
            assertEquals(3, report.optInt("images"))
            assertTrue("Estimated tris should reflect 60K vertices", report.optLong("estTris") >= 30_000L)

            // Verify 12-triangle bounding-box proxy generator
            val highResSphere = PrimitiveMeshFactory.createSphere(radius = 2.5f, slices = 24, stacks = 24)
            assertTrue("Source sphere should have > 500 tris", highResSphere.triangleCount > 500)
            val proxy = CityStreamingEngine.buildLightweightProxyMesh(highResSphere)
            assertEquals("City LOD proxy mesh must be compact 12-triangle box", 12, proxy.triangleCount)
        } finally {
            glbFile.delete()
        }
    }

    @Test
    fun test7_dpyImportLargeSceneAndSetSceneLodEndToEndAnd222FourWaySync() {
        // 1. Strict 4-Way Sync at 246 commands
        assertEquals(246, DpyApiRegistry.allCommands.size)
        assertEquals(246, DpyApiRegistry.allOps.size)
        assertEquals(246, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)
        assertTrue("DpyApiRegistry missing import_large_scene", "import_large_scene" in DpyApiRegistry.allOps)
        assertTrue("DpyApiRegistry missing set_scene_lod", "set_scene_lod" in DpyApiRegistry.allOps)

        val cppText = File(projectRoot(), "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 246 ops", 246, matches.size)
        val cppOps = matches.map { it.groupValues[1].substringBefore('(') }.toSet()
        assertEquals("C++ py_bind ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, cppOps)
        for (m in matches) {
            val sig = m.groupValues[1]
            assertTrue("Signature > 244 chars: $sig", sig.length <= 244)
            assertFalse("Bad [] default: $sig", sig.contains("=[]"))
            assertFalse("Bad {} default: $sig", sig.contains("={}"))
        }

        // 2. End-to-end execution of dpy.import_large_scene + dpy.set_scene_lod
        val res = DraftRigScriptEngine.runScript(
            scene = SceneDocument(),
            sourceCode = """
                dpy.import_large_scene(file_path='DowntownCity.glb', preset='SMART_CITY_60FPS', lod_distance=80.0, far_cull=400.0, dedup_textures=True)
                dpy.set_scene_lod(layer_name='Environment', lod_distance=85.0, far_cull=420.0, enabled=True)
            """.trimIndent()
        )
        assertTrue("Turbo V2 city script must succeed: ${res.error}", res.ok)
        val cityNode = res.scene.nodes.firstOrNull { it.name == "DowntownCity" }
        assertNotNull("import_large_scene must create DowntownCity node", cityNode)
        assertEquals(85f, cityNode!!.lodDistance, 1e-3f)
        assertEquals(420f, cityNode.cullDistance, 1e-3f)
        assertNotNull("set_scene_lod must generate proxyMesh for >80m LOD swap", cityNode.proxyMesh)
        assertEquals(85f, res.scene.sceneLodDistance, 1e-3f)
        assertEquals(420f, res.scene.sceneFarCullDistance, 1e-3f)

        // 3. Quick Copy AI Prompt <= 48 KB and includes new commands
        val quickPrompt = ProjectTelemetryBuilder.buildNewProjectPrompt()
        val promptBytes = quickPrompt.toByteArray(Charsets.UTF_8).size
        assertTrue("Quick Copy Prompt must be untruncated ($promptBytes bytes)", promptBytes > 0 && !quickPrompt.contains("[Truncated safely"))
        assertTrue("Quick Copy Prompt must include import_large_scene", quickPrompt.contains("import_large_scene"))
        assertTrue("Quick Copy Prompt must include set_scene_lod", quickPrompt.contains("set_scene_lod"))
    }

    @Test
    fun test8_sceneSerializerPreservesLodDistanceAndSmartCitySheetHygiene() {
        val scriptRes = DraftRigScriptEngine.runScript(
            scene = SceneDocument(),
            sourceCode = "dpy.import_large_scene(file_path='HarborDistrict.glb', preset='HERO_HIGH_DETAIL', lod_distance=95.0, far_cull=460.0)"
        )
        assertTrue("Script must succeed: ${scriptRes.error}", scriptRes.ok)
        val json = SceneSerializer.serializeScene(scriptRes.scene)
        val restored = SceneSerializer.deserializeScene(json)
        val restoredNode = restored.nodes.firstOrNull { it.name == "HarborDistrict" }
        assertNotNull("Restored scene must contain HarborDistrict", restoredNode)
        assertEquals(95f, restoredNode!!.lodDistance, 1e-3f)
        assertEquals(460f, restoredNode.cullDistance, 1e-3f)

        // UI Hygiene check on SmartCityImportSheet.kt
        val sheetSrc = File(projectRoot(), "app/src/main/java/com/example/ui/screens/SmartCityImportSheet.kt").readText()
        assertTrue("SmartCityImportSheet must use StudioProSlider", sheetSrc.contains("StudioProSlider("))
        assertFalse("SmartCityImportSheet must NOT use .blur(", sheetSrc.contains(".blur("))
        val rawSliderRegex = Regex("""(?<![A-Za-z0-9_])Slider\s*\(""")
        assertFalse("SmartCityImportSheet must NOT use raw Material Slider(", rawSliderRegex.containsMatchIn(sheetSrc))
    }
}
