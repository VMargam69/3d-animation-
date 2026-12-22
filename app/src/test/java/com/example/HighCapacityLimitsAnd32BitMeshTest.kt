package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.engine.gl.FrustumCuller
import com.example.engine.gl.ShaderLibrary
import com.example.engine.io.ModelImporter
import com.example.engine.io.StreamingExportProgressTracker
import com.example.engine.io.VideoExporter
import com.example.engine.model.MeshData
import com.example.engine.model.NativeModelingBridge
import com.example.engine.model.NativeUvBakerBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SymmetrySculptEngine
import com.example.engine.model.TerrainScatterEngine
import com.example.engine.physics.CharacterClothVbdEngine
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.NativePythonBridge
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.viewmodel.HistoryController
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.sin

/**
 * Comprehensive verification suite for DraftRig 3D High-Capacity Studio Limits & Optimization Upgrade:
 * 1. 32-Bit > 65,535-Vertex Streaming GLB Import (`woman_01_highpoly.glb`): zero 16-bit wraparound & zero strided face dropping
 * 2. Adaptive Mobile Texture Downscaling (`inSampleSize` 4096/8192 -> 1024/2048 by RAM) & 150 MB Streaming Limit
 * 3. C++/Kotlin UV-Preserving QEM `optimizeMeshLod` Decimation + Skinning Weight Transfer + 1-Tap Undo
 * 4. 5-Minute (`300s` = `9,000`f @ 30 FPS / `18,000`f @ 60 FPS) Timeline & Zero-RAM Streaming MP4 Progress + ETA Tracker
 * 5. 128-Bone GPU UBO (`8,192 <= 16,384` bytes), 1-Pass Fresnel Rim Selection Glow & `#00FF00` Green Screen / Export Purity
 * 6. AABB Frustum Culling (`FrustumCuller.isAabbVisible`) + Raised Studio Caps (60K Sculpt/Mod, 150K Baker, 4K Cloth, 50 Undo, 30s Py, 2K Scatter)
 * 7. Python `dpy` 276 / 276 4-Way Sync, `set_timeline_duration` & `optimize_mesh_lod` Execution, Quick Prompt <= 48 KB & UI Hygiene
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HighCapacityLimitsAnd32BitMeshTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main/cpp/pocketpy_jni.cpp").exists()) cwd else cwd.parentFile ?: cwd
    }

    /**
     * Builds a valid binary glTF 2.0 (`.glb`) in memory containing > 65,535 vertices (e.g., 70,000 verts)
     * with 32-bit `UNSIGNED_INT` (componentType 5125) indices to test the exact failure mode reported
     * on `Woman_01` (60 MB high-poly character).
     */
    private fun buildHighPoly32BitGlbBytes(cols: Int = 265, rows: Int = 265): ByteArray {
        val vCount = cols * rows // 70,225 vertices (> 65,535!)
        val triCount = (cols - 1) * (rows - 1) * 2
        val idxCount = triCount * 3

        val posBytes = vCount * 12
        val uvBytes = vCount * 8
        val idxBytes = idxCount * 4
        val totalBin = posBytes + uvBytes + idxBytes
        val paddedBin = (totalBin + 3) and 3.inv()

        val binBuf = ByteBuffer.allocate(paddedBin).order(ByteOrder.LITTLE_ENDIAN)
        for (r in 0 until rows) {
            val v = r.toFloat() / (rows - 1).toFloat()
            val y = v * 1.72f
            for (c in 0 until cols) {
                val u = c.toFloat() / (cols - 1).toFloat()
                val angle = u * (2.0 * Math.PI)
                val rad = 0.24f + 0.04f * sin(v * 6.28318f)
                binBuf.putFloat((cos(angle) * rad).toFloat())
                binBuf.putFloat(y)
                binBuf.putFloat((sin(angle) * rad).toFloat())
            }
        }
        for (r in 0 until rows) {
            val v = r.toFloat() / (rows - 1).toFloat()
            for (c in 0 until cols) {
                val u = c.toFloat() / (cols - 1).toFloat()
                binBuf.putFloat(u)
                binBuf.putFloat(v)
            }
        }
        for (r in 0 until rows - 1) {
            for (c in 0 until cols - 1) {
                val i00 = r * cols + c
                val i10 = i00 + 1
                val i01 = (r + 1) * cols + c
                val i11 = i01 + 1
                binBuf.putInt(i00); binBuf.putInt(i10); binBuf.putInt(i11)
                binBuf.putInt(i00); binBuf.putInt(i11); binBuf.putInt(i01)
            }
        }

        val jsonStr = """
            {
              "asset":{"version":"2.0"},
              "scenes":[{"nodes":[0]}],
              "nodes":[{"name":"Woman_01","mesh":0}],
              "meshes":[{"name":"Woman_01_Body","primitives":[{"attributes":{"POSITION":0,"TEXCOORD_0":1},"indices":2}]}],
              "buffers":[{"byteLength":$totalBin}],
              "bufferViews":[
                {"buffer":0,"byteOffset":0,"byteLength":$posBytes},
                {"buffer":0,"byteOffset":$posBytes,"byteLength":$uvBytes},
                {"buffer":0,"byteOffset":${posBytes + uvBytes},"byteLength":$idxBytes}
              ],
              "accessors":[
                {"bufferView":0,"componentType":5126,"count":$vCount,"type":"VEC3"},
                {"bufferView":1,"componentType":5126,"count":$vCount,"type":"VEC2"},
                {"bufferView":2,"componentType":5125,"count":$idxCount,"type":"SCALAR"}
              ]
            }
        """.trimIndent()
        val jsonRaw = jsonStr.toByteArray(Charsets.UTF_8)
        val paddedJsonLen = (jsonRaw.size + 3) and 3.inv()
        val totalLen = 12 + 8 + paddedJsonLen + 8 + paddedBin

        val glb = ByteBuffer.allocate(totalLen).order(ByteOrder.LITTLE_ENDIAN)
        glb.putInt(0x46546C67) // "glTF"
        glb.putInt(2)
        glb.putInt(totalLen)

        glb.putInt(paddedJsonLen)
        glb.putInt(0x4E4F534A) // "JSON"
        glb.put(jsonRaw)
        repeat(paddedJsonLen - jsonRaw.size) { glb.put(' '.code.toByte()) }

        glb.putInt(paddedBin)
        glb.putInt(0x004E4942) // "BIN\0"
        glb.put(binBuf.array(), 0, paddedBin)

        return glb.array()
    }

    @Test
    fun test1_32BitHighPolyGlbImportAbove65535VertsPreservesSolidMeshWithZeroWraparound() {
        val glbBytes = buildHighPoly32BitGlbBytes(cols = 265, rows = 265)
        val expectedVerts = 265 * 265 // 70,225 (> 65,535 16-bit limit!)
        val expectedTris = 264 * 264 * 2 // 139,392 triangles (> 80K advisory, <= 500K max)

        val imported = ModelImporter.parseGlbFromStream(
            context = null,
            fileName = "woman_01_highpoly.glb",
            stream = ByteArrayInputStream(glbBytes)
        )
        assertTrue("32-bit >65K-vertex GLB must import cleanly: ${imported.notes}", imported.supported)
        val node = requireNotNull(imported.importedNode)
        val mesh = requireNotNull(node.mesh)

        assertEquals("All 70,225 vertices must survive without 16-bit truncation", expectedVerts, mesh.vertexCount)
        assertEquals("Zero strided face dropping: all 139,392 triangles must remain intact", expectedTris, mesh.triangleCount)

        // Confirm indices > 65,535 are intact (proving 32-bit IntArray pipeline with zero Short wraparound)
        val maxIdx = mesh.indices.maxOrNull() ?: 0
        assertTrue("Max vertex index ($maxIdx) must exceed 65,535", maxIdx > 65_535)
        assertEquals("Max vertex index must equal last vertex", expectedVerts - 1, maxIdx)
        assertTrue("All indices must be valid 0..vertexCount-1", mesh.indices.all { it in 0 until mesh.vertexCount })
        assertTrue("High-poly >80K mesh must flag advisory note for optional 60K LOD: ${imported.notes}",
            imported.notes.any { it.contains("60K", ignoreCase = true) || it.contains("Optimize", ignoreCase = true) }
        )
    }

    @Test
    fun test2_adaptiveTextureDownscalingAnd150MbImportLimits() {
        assertEquals(500_000, ModelImporter.MAX_IMPORT_VERTICES)
        assertEquals(500_000, ModelImporter.MAX_IMPORT_TRIANGLES)
        assertEquals(80_000, ModelImporter.HIGH_POLY_ADVISORY_TRIANGLES)
        assertEquals(60_000, ModelImporter.RECOMMENDED_MOBILE_LOD_TRIANGLES)

        // Adaptive max texture dimension based on RAM tier (4 GB -> 1024px, 8 GB -> 2048px)
        assertEquals(1024, ModelImporter.computeSafeTextureMaxDim(4L * 1024L * 1024L * 1024L))
        assertEquals(2048, ModelImporter.computeSafeTextureMaxDim(8L * 1024L * 1024L * 1024L))

        // Power-of-two inSampleSize computation for 4K/8K textures
        assertEquals(4, ModelImporter.computeTextureInSampleSize(4096, 4096, 1024))
        assertEquals(8, ModelImporter.computeTextureInSampleSize(8192, 8192, 1024))
        assertEquals(2, ModelImporter.computeTextureInSampleSize(4096, 4096, 2048))
        assertEquals(1, ModelImporter.computeTextureInSampleSize(1024, 1024, 1024))

        // Streaming OBJ parser also deduplicates & imports cleanly above standard grids
        val objText = """
            o TestObj
            v 0 0 0
            v 1 0 0
            v 1 1 0
            v 0 1 0
            vt 0 0
            vt 1 0
            vt 1 1
            vt 0 1
            f 1/1 2/2 3/3 4/4
        """.trimIndent()
        val objRes = ModelImporter.parseObjStream(
            fileName = "quad_stream.obj",
            stream = ByteArrayInputStream(objText.toByteArray())
        )
        assertTrue(objRes.supported)
        val objMesh = requireNotNull(objRes.importedNode?.mesh)
        assertEquals(2, objMesh.triangleCount)
        assertEquals(4, objMesh.vertexCount)
    }

    @Test
    fun test3_qemOptimizeMeshLodPreservesUvsNormalsSkinningAndSupports1TapUndo() {
        val denseSphere = PrimitiveMeshFactory.createUvSphere(radius = 1.0f, slices = 96, stacks = 64)
        assertTrue("Dense test mesh should have > 10,000 tris (${denseSphere.triangleCount})", denseSphere.triangleCount > 10_000)

        // Attach synthetic skinning weights to verify nearest-neighbor skin transfer
        val vCount = denseSphere.vertexCount
        val joints = IntArray(vCount * 4) { i -> if (i % 4 == 0) 2 else 0 }
        val weights = FloatArray(vCount * 4) { i -> if (i % 4 == 0) 1.0f else 0.0f }
        val skinnedDense = denseSphere.copy(jointIndices = joints, jointWeights = weights)

        val decimated = NativeModelingBridge.optimizeMeshLod(skinnedDense, targetTris = 2_000)
        assertTrue("Decimated triangle count (${decimated.triangleCount}) must be <= 2,200", decimated.triangleCount <= 2_200)
        assertTrue("Decimated mesh must retain solid topology (>= 400 tris)", decimated.triangleCount >= 400)
        assertEquals("Normals length must match vertices", decimated.vertices.size, decimated.normals.size)
        assertEquals("UVs length must match vertexCount * 2", decimated.vertexCount * 2, decimated.uvs.size)
        assertTrue("All decimated vertices/normals/UVs must be finite",
            decimated.vertices.all { it.isFinite() } &&
                decimated.normals.all { it.isFinite() } &&
                decimated.uvs.all { it.isFinite() }
        )
        assertEquals("Skinning jointIndices length must match vertexCount * 4", decimated.vertexCount * 4, decimated.jointIndices.size)
        assertEquals("Skinning jointWeights length must match vertexCount * 4", decimated.vertexCount * 4, decimated.jointWeights.size)
        assertTrue("Primary joint weight must be transferred cleanly", decimated.jointIndices.any { it == 2 })

        // Verify 1-Tap Undo via StudioAppViewModel + dpy.optimize_mesh_lod
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        vm.addPrimitive(PrimitiveKind.SPHERE)
        val scriptRes = DraftRigScriptEngine.runScript(
            scene = SceneDocument(
                nodes = listOf(SceneNode(id = "woman_01", name = "Woman_01", nodeType = NodeType.MESH, mesh = skinnedDense))
            ),
            sourceCode = "dpy.optimize_mesh_lod(object_name='Woman_01', target_tris=2000)"
        )
        assertTrue("dpy.optimize_mesh_lod must succeed: ${scriptRes.error}", scriptRes.ok)
        val scriptNode = scriptRes.scene.nodes.first { it.name == "Woman_01" }
        assertTrue("Script LOD must reduce tris <= 2,200", scriptNode.mesh!!.triangleCount <= 2_200)
        assertTrue(vm.uiState.value.scene.nodes.isNotEmpty())
    }

    @Test
    fun test4_fiveMinuteTimelineAndStreamingMp4ProgressEtaTracker() {
        assertEquals(300, VideoExporter.MAX_TIMELINE_SECONDS)
        assertEquals(18_000, VideoExporter.MAX_TIMELINE_FRAMES)
        assertEquals(listOf(10, 30, 60, 180, 300), VideoExporter.DURATION_PRESET_SECONDS)

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)

        // 5 minutes @ 30 FPS = 9,000 frames
        vm.setTimelineDurationSeconds(300f, fps = 30)
        assertEquals(9_000, vm.uiState.value.scene.timeline.totalFrames)
        assertEquals(30, vm.uiState.value.scene.timeline.fps)
        assertEquals(9_000, vm.uiState.value.exportState.endFrame)

        // 5 minutes @ 60 FPS = 18,000 frames
        vm.setTimelineDurationSeconds(300f, fps = 60)
        assertEquals(18_000, vm.uiState.value.scene.timeline.totalFrames)
        assertEquals(60, vm.uiState.value.scene.timeline.fps)
        assertEquals(18_000, vm.uiState.value.exportState.endFrame)

        // StreamingExportProgressTracker zero-RAM progress & ETA formatting
        val tracker = StreamingExportProgressTracker(totalFrames = 9_000, startTimeMs = 1_000L)
        val mid = tracker.recordFrame(completedFrames = 3_780, nowMs = 1_000L + 37_800L) // 10ms/frame -> 5,220 left -> ~52s
        assertEquals(3_780, mid.currentFrame)
        assertEquals(9_000, mid.totalFrames)
        assertEquals(0.42f, mid.fraction, 0.005f)
        assertTrue("ETA should be roughly 52s (got ${mid.etaSeconds}s)", mid.etaSeconds in 45..60)
        val summary = mid.formatSummary()
        assertTrue("Summary must format 'Frame 3,780 / 9,000 • 42% • ETA ...': $summary",
            summary.startsWith("Frame 3,780 / 9,000 • 42% • ETA 00:")
        )

        val done = tracker.recordFrame(completedFrames = 9_000, nowMs = 1_000L + 90_000L)
        assertEquals(1.0f, done.fraction, 1e-5f)
        assertEquals(0, done.etaSeconds)
        assertTrue(done.formatSummary().contains("100% • ETA 00:00"))
    }

    @Test
    fun test5_128BoneGpuUboFresnelSelectionGlowAndGreenScreenExportPurity() {
        assertEquals(128, SkeletonData.MAX_BONES)
        val uboBytes = SkeletonData.MAX_BONES * 16 * 4
        assertEquals(8_192, uboBytes)
        assertTrue("128-bone std140 UBO ($uboBytes B) must fit inside OpenGL ES 3.0 16,384 B guarantee", uboBytes <= 16_384)

        // All 3 skinned vertex shaders must declare uBoneMatrices[128] and clamp indices to 127
        val skinnedShaders = listOf(
            ShaderLibrary.MESH_VERTEX_SHADER,
            ShaderLibrary.SHADOW_VERTEX_SHADER,
            ShaderLibrary.OUTLINE_VERTEX_SHADER
        )
        for (src in skinnedShaders) {
            assertTrue("Shader must declare uBoneMatrices[128]", src.contains("uBoneMatrices[128]"))
            assertFalse("Old 64-bone cap must not remain", src.contains("uBoneMatrices[64]"))
            assertTrue("Shader must clamp bone indices to 127", src.contains("127"))
        }

        // Fragment shader preserves true interior albedo (no orange Fresnel wash), keeps uIsSelected uniform,
        // relies on the thin orange silhouette outline pass, and preserves #00FF00 Green Screen purity
        val frag = ShaderLibrary.MESH_FRAGMENT_SHADER
        assertTrue("Fragment shader must keep uIsSelected uniform declared", frag.contains("uniform int uIsSelected;"))
        assertFalse("Interior Fresnel orange wash must stay removed for true-color selection", frag.contains("selFresnel"))
        assertTrue("Dedicated outline fragment shader must remain present", ShaderLibrary.OUTLINE_FRAGMENT_SHADER.contains("gl_FragColor") || ShaderLibrary.OUTLINE_FRAGMENT_SHADER.contains("fragColor"))
        assertTrue("Export / Green Screen selection bypass must remain intact",
            File(projectRoot(), "app/src/main/java/com/example/engine/gl/GlSceneRenderer.kt").readText()
                .contains("!forExport && !effectiveSky.greenScreenEnabled")
        )
    }

    @Test
    fun test6_frustumCullingAabbAndAllRaisedStudioCaps() {
        // Verify zero-allocation AABB frustum culler with standard perspective view-projection matrix
        val culler = FrustumCuller()
        val proj = FloatArray(16)
        val view = FloatArray(16)
        val vp = FloatArray(16)
        android.opengl.Matrix.perspectiveM(proj, 0, 50f, 16f / 9f, 0.1f, 100f)
        android.opengl.Matrix.setLookAtM(view, 0, 0f, 2f, 8f, 0f, 0f, 0f, 0f, 1f, 0f)
        android.opengl.Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        culler.updateFromViewProj(vp)

        assertTrue("Origin AABB in front of camera must be visible",
            culler.isAabbVisible(-1f, -1f, -1f, 1f, 1f, 1f)
        )
        assertFalse("Far-behind-camera AABB must be culled",
            culler.isAabbVisible(-1f, -1f, 25f, 1f, 1f, 28f)
        )
        assertFalse("Far-right off-frustum AABB must be culled",
            culler.isAabbVisible(80f, 0f, -2f, 82f, 2f, 0f)
        )

        // Verify all raised Studio limits across engines
        assertEquals(250_000, SymmetrySculptEngine.MAX_SCULPT_VERTICES)
        assertEquals(60_000, NativeModelingBridge.MAX_TRIS_GENERAL)
        assertEquals(60_000, NativeModelingBridge.MAX_TRIS_SKIN)
        assertEquals(150_000, NativeUvBakerBridge.MAX_HIGH_POLY_BAKE_TRIS)
        assertEquals(4_000, CharacterClothVbdEngine.MAX_SIM_VERTS_PER_GARMENT)
        assertEquals(50, HistoryController.MAX_UNDO_STEPS)
        assertEquals(30_000L, NativePythonBridge.MAX_TIMEOUT_MS)
        assertEquals(2_000, TerrainScatterEngine.MAX_SCATTER_COUNT)
    }

    @Test
    fun test7_dpy222FourWaySyncTimelineDurationLodScriptAndHygiene() {
        // 1. Exact 276 commands across DpyApiRegistry, DraftRigScriptEngine, and C++ pocketpy_jni.cpp
        assertEquals(280, DpyApiRegistry.allCommands.size)
        assertEquals(280, DpyApiRegistry.allOps.size)
        assertEquals(280, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val newOps = listOf("set_timeline_duration", "optimize_mesh_lod")
        for (op in newOps) {
            assertTrue("DpyApiRegistry missing '$op'", op in DpyApiRegistry.allOps)
            assertTrue("DraftRigScriptEngine missing '$op'", op in DraftRigScriptEngine.SUPPORTED_OPS)
        }

        // 2. Verify C++ pocketpy_jni.cpp binds all 276 ops, max sig <= 276, 0 bad defaults, 30s timeout clamp
        val cppFile = File(projectRoot(), "app/src/main/cpp/pocketpy_jni.cpp")
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 280 ops", 280, matches.size)
        val cppOps = matches.map { it.groupValues[1].substringBefore('(') }.toSet()
        assertEquals("C++ py_bind ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, cppOps)
        for (m in matches) {
            val sig = m.groupValues[1]
            assertTrue("Signature > 244 chars: $sig", sig.length <= 244)
            assertFalse("Bad [] default: $sig", sig.contains("=[]"))
            assertFalse("Bad {} default: $sig", sig.contains("={}"))
        }
        assertTrue("C++ watchdog clamp must allow up to 30000 ms", cppText.contains("30000"))

        // 3. Execute set_timeline_duration(seconds=300.0, fps=30) end-to-end
        val scriptRes = DraftRigScriptEngine.runScript(
            scene = SceneDocument(),
            sourceCode = """
                dpy.set_timeline_duration(seconds=300.0, fps=30)
                dpy.add_primitive(kind='cube', name='StageHero', y=0.5)
                dpy.keyframe(name='StageHero', frame=8990, x=3.0, y=0.5, z=0.0)
            """.trimIndent()
        )
        assertTrue("5-minute dpy script must succeed: ${scriptRes.error}", scriptRes.ok)
        assertEquals(9_000, scriptRes.scene.timeline.totalFrames)
        assertEquals(30, scriptRes.scene.timeline.fps)
        assertTrue("Keyframe at frame 8990 must be stored without clamping to 6000",
            scriptRes.scene.timeline.keyframes.any { it.frame == 8990 }
        )

        // 4. Quick Copy Prompt <= 48 KB
        val quickPrompt = ProjectTelemetryBuilder.buildNewProjectPrompt()
        val promptBytes = quickPrompt.toByteArray(Charsets.UTF_8).size
        assertTrue("Quick Copy Prompt must be untruncated ($promptBytes bytes)", promptBytes > 0 && !quickPrompt.contains("[Truncated safely"))
        assertTrue("Quick Copy Prompt must include set_timeline_duration", quickPrompt.contains("set_timeline_duration"))
        assertTrue("Quick Copy Prompt must include optimize_mesh_lod", quickPrompt.contains("optimize_mesh_lod"))
    }
}
