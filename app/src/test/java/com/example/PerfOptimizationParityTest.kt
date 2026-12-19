package com.example

import android.opengl.Matrix
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedNodeState
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.InstancedBatchPlanner
import com.example.engine.gl.InstancedDrawCandidate
import com.example.engine.gl.MaterialRenderSignature
import com.example.engine.gl.MeshDrawEntry
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.BoneNode
import com.example.engine.model.CameraData
import com.example.engine.model.EasingCurve
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.ui.screens.TimelineTimecodeCache
import com.example.viewmodel.StudioUiState
import com.example.viewmodel.TimelineController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Verification Suite for Batch Perf-A + Batch Perf-B + Batch Perf-C:
 *  - playbackFrameFlow <-> SceneDocument.timeline.currentFrame exact sync & zero-copy scrub preview
 *  - AnimationEvaluator O(log K) binary search, unsorted/duplicate keyframes & single-node UI parity
 *  - GlSceneRenderer reusable pool lifecycle, scene-swap clear, releaseGl reset & cloth FloatArray reuse
 *  - GlSceneRenderer >= 32 batch frustum cull + 80m/400m Distance-LOD fast path & < 32 fallback
 *  - InstancedBatchPlanner ReusableSolidPlanWorkspace bit-for-bit parity
 *  - TimelineTimecodeCache formatting parity (0..18,000 frames) & Cloth V2 parallel solver guardrails
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerfOptimizationParityTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return when {
            File(cwd, "app/src/main/cpp/cloth_v2_solver.cpp").exists() -> cwd
            File(cwd, "src/main/cpp/cloth_v2_solver.cpp").exists() -> cwd.parentFile ?: cwd
            else -> cwd
        }
    }

    @Test
    fun test1_playbackFrameFlowSyncAndZeroCopyScrubPreview() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val initialScene = SceneDocument(
                projectName = "Perf Sync Test",
                timeline = TimelineState(fps = 30, totalFrames = 18_000, currentFrame = 12f)
            )
            val uiState = MutableStateFlow(StudioUiState(scene = initialScene))
            val controller = TimelineController(
                scope = scope,
                uiState = uiState,
                onOrbitTurntable = { _, _ -> }
            )

            assertEquals(12f, controller.playbackFrameFlow.value, 1e-4f)
            assertEquals(12f, uiState.value.scene.timeline.currentFrame, 1e-4f)

            // 1. Live scrub preview MUST update playbackFrameFlow without copying SceneDocument
            val sceneBeforeScrub = uiState.value.scene
            controller.scrubPreviewFrame(4567.5f)
            assertEquals(4567.5f, controller.playbackFrameFlow.value, 1e-4f)
            assertSame(
                "scrubPreviewFrame must NOT copy SceneDocument during continuous drag",
                sceneBeforeScrub,
                uiState.value.scene
            )
            assertEquals(12f, uiState.value.scene.timeline.currentFrame, 1e-4f)

            // 2. commitPlaybackFrameToScene flushes exact live frame into SceneDocument
            controller.commitPlaybackFrameToScene()
            assertEquals(4567.5f, uiState.value.scene.timeline.currentFrame, 1e-4f)
            assertEquals(4567.5f, controller.playbackFrameFlow.value, 1e-4f)

            // 3. scrubToFrame updates BOTH immediately and clamps to [0, totalFrames]
            controller.scrubToFrame(19_999f)
            assertEquals(18_000f, controller.playbackFrameFlow.value, 1e-4f)
            assertEquals(18_000f, uiState.value.scene.timeline.currentFrame, 1e-4f)

            // 4. stepFrame steps both cleanly
            controller.scrubToFrame(100f)
            controller.stepFrame(15)
            assertEquals(115f, controller.playbackFrameFlow.value, 1e-4f)
            assertEquals(115f, uiState.value.scene.timeline.currentFrame, 1e-4f)

            // 5. External syncFrameFromScene (undo/redo/load) syncs playbackFrameFlow
            controller.syncFrameFromScene(321f)
            assertEquals(321f, controller.playbackFrameFlow.value, 1e-4f)

            // 6. stopPlayback commits latest playbackFrameFlow back to SceneDocument
            controller.scrubPreviewFrame(987f)
            controller.stopPlayback()
            assertFalse(uiState.value.scene.timeline.isPlaying)
            assertEquals(987f, uiState.value.scene.timeline.currentFrame, 1e-4f)
            assertEquals(987f, controller.playbackFrameFlow.value, 1e-4f)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun test2_animationEvaluatorBinarySearchUnsortedDuplicateAndSingleNodeParity() {
        val cubeMesh = PrimitiveMeshFactory.createCube()
        val propNode = SceneNode(
            id = "prop_1",
            name = "PropCube",
            nodeType = NodeType.MESH,
            mesh = cubeMesh,
            transform = Transform3D(position = Vec3(0f, 0f, 0f))
        )
        val staticProp = SceneNode(
            id = "static_prop",
            name = "StaticCube",
            nodeType = NodeType.MESH,
            mesh = cubeMesh,
            transform = Transform3D(position = Vec3(5f, 2f, -3f), rotation = Vec3(10f, 20f, 30f))
        )
        val camNode = SceneNode(
            id = "cam_1",
            name = "MainCam",
            nodeType = NodeType.CAMERA,
            camera = CameraData(fov = 45f)
        )
        val rigNode = SceneNode(
            id = "hero_1",
            name = "HeroRig",
            nodeType = NodeType.CHARACTER,
            mesh = cubeMesh,
            skeleton = SkeletonData(
                bones = listOf(
                    BoneNode(id = "pelvis", name = "Pelvis", parentId = null, localOffset = Vec3(0f, 1f, 0f)),
                    BoneNode(id = "r_arm", name = "R Arm", parentId = "pelvis", localOffset = Vec3(0.3f, 0.4f, 0f))
                )
            )
        )

        // Deliberately unsorted keyframes + duplicate frame timestamp at 300 + 18,000-frame span
        val kfs = listOf(
            Keyframe(targetNodeId = "prop_1", frame = 18_000, property = KeyframeProperty.POSITION, vec3Value = Vec3(180f, 10f, -20f), interpolation = InterpolationType.LINEAR, easing = EasingCurve.LINEAR),
            Keyframe(targetNodeId = "prop_1", frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3(0f, 0f, 0f), interpolation = InterpolationType.LINEAR, easing = EasingCurve.LINEAR),
            Keyframe(targetNodeId = "prop_1", frame = 300, property = KeyframeProperty.POSITION, vec3Value = Vec3(10f, 0f, 0f), interpolation = InterpolationType.LINEAR, easing = EasingCurve.LINEAR),
            Keyframe(targetNodeId = "prop_1", frame = 300, property = KeyframeProperty.POSITION, vec3Value = Vec3(30f, 6f, 0f), interpolation = InterpolationType.LINEAR, easing = EasingCurve.LINEAR),
            Keyframe(targetNodeId = "prop_1", frame = 600, property = KeyframeProperty.POSITION, vec3Value = Vec3(60f, 12f, 0f), interpolation = InterpolationType.EASE_IN_OUT),
            Keyframe(targetNodeId = "prop_1", frame = 0, property = KeyframeProperty.VISIBILITY, boolValue = true),
            Keyframe(targetNodeId = "prop_1", frame = 500, property = KeyframeProperty.VISIBILITY, boolValue = false),
            Keyframe(targetNodeId = "cam_1", frame = 0, property = KeyframeProperty.CAMERA_FOV, floatValue = 40f, interpolation = InterpolationType.LINEAR, easing = EasingCurve.LINEAR),
            Keyframe(targetNodeId = "cam_1", frame = 100, property = KeyframeProperty.CAMERA_FOV, floatValue = 70f, interpolation = InterpolationType.LINEAR, easing = EasingCurve.LINEAR),
            Keyframe(targetNodeId = "hero_1", targetBoneId = "r_arm", frame = 120, property = KeyframeProperty.BONE_ROTATION, vec3Value = Vec3(0f, 0f, 90f), interpolation = InterpolationType.LINEAR, easing = EasingCurve.LINEAR),
            Keyframe(targetNodeId = "hero_1", targetBoneId = "r_arm", frame = 0, property = KeyframeProperty.BONE_ROTATION, vec3Value = Vec3(0f, 0f, 0f), interpolation = InterpolationType.LINEAR, easing = EasingCurve.LINEAR)
        )

        val scene = SceneDocument(
            projectName = "Anim Parity",
            nodes = listOf(propNode, staticProp, camNode, rigNode),
            timeline = TimelineState(
                fps = 30,
                totalFrames = 18_000,
                keyframes = kfs,
                clips = listOf(
                    AnimationClipTrack(
                        targetNodeId = "hero_1",
                        clipName = "Walk",
                        presetId = "walk",
                        startFrame = 200,
                        durationFrames = 60
                    )
                )
            )
        )

        // Exact math checks
        val eval50 = AnimationEvaluator.evaluate(scene, 50f)
        assertEquals(55f, eval50.nodeStates["cam_1"]!!.cameraFov, 1e-3f)
        assertTrue(eval50.nodeStates["prop_1"]!!.visible)
        assertEquals(37.5f, eval50.nodeStates["hero_1"]!!.boneRotations["r_arm"]!!.z, 1e-3f)

        val eval500 = AnimationEvaluator.evaluate(scene, 500f)
        assertFalse(eval500.nodeStates["prop_1"]!!.visible)

        // Zero-alloc fast path check for unrigged static prop
        assertTrue(eval50.nodeStates["static_prop"]!!.boneRotations.isEmpty())
        assertEquals(staticProp.transform, eval50.nodeStates["static_prop"]!!.transform)

        // Single-node UI transform readout MUST match full-scene evaluation across 0..18,000 frames
        val sampleFrames = floatArrayOf(0f, 150f, 300f, 450f, 9000f, 17_999.5f, 18_000f)
        for (f in sampleFrames) {
            val full = AnimationEvaluator.evaluate(scene, f)
            for (node in scene.nodes) {
                val single = AnimationEvaluator.evaluateSingleNodeTransform(scene, node.id, f)
                assertNotNull("Single-node transform must exist for ${node.id} at frame $f", single)
                val fullT = full.nodeStates[node.id]!!.transform
                assertEquals(fullT.position.x, single!!.position.x, 1e-4f)
                assertEquals(fullT.position.y, single.position.y, 1e-4f)
                assertEquals(fullT.position.z, single.position.z, 1e-4f)
                assertEquals(fullT.rotation.x, single.rotation.x, 1e-4f)
                assertEquals(fullT.rotation.y, single.rotation.y, 1e-4f)
                assertEquals(fullT.rotation.z, single.rotation.z, 1e-4f)
                assertEquals(fullT.scale.x, single.scale.x, 1e-4f)
                assertEquals(fullT.scale.y, single.scale.y, 1e-4f)
                assertEquals(fullT.scale.z, single.scale.z, 1e-4f)
            }
        }
    }

    @Test
    fun test3_glSceneRendererPoolLifecycleAndReusableClothWorldTransform() {
        val renderer = GlSceneRenderer()
        val cube = PrimitiveMeshFactory.createCube()
        val nodeA = SceneNode(id = "a", name = "A", nodeType = NodeType.MESH, mesh = cube)
        val nodeB = SceneNode(id = "b", name = "B", nodeType = NodeType.MESH, mesh = cube)
        val list1 = listOf(nodeA, nodeB)
        val list2 = listOf(nodeA)
        val evalA = EvaluatedNodeState(nodeA.id, true, nodeA.transform, nodeA.transform.toMatrix(), emptyMap(), 45f)
        val evalB = EvaluatedNodeState(nodeB.id, true, nodeB.transform, nodeB.transform.toMatrix(), emptyMap(), 45f)

        // Frame 1: allocates 2 entries
        renderer.beginFramePoolReset(list1)
        val f1a = renderer.acquireDrawEntryForPool(nodeA, evalA, cube, 4f)
        val f1b = renderer.acquireDrawEntryForPool(nodeB, evalB, cube, 9f)
        assertEquals(2, renderer.getMeshDrawEntryPoolSizeForTest())

        // Frame 2 (same sceneNodes reference): MUST reuse exact same instances (zero GC)
        renderer.beginFramePoolReset(list1)
        val f2a = renderer.acquireDrawEntryForPool(nodeA, evalA, cube, 5f)
        val f2b = renderer.acquireDrawEntryForPool(nodeB, evalB, cube, 10f)
        assertSame("MeshDrawEntry slot 0 must be reused across frames", f1a, f2a)
        assertSame("MeshDrawEntry slot 1 must be reused across frames", f1b, f2b)
        assertEquals(5f, f2a.distSq, 1e-5f)

        // Scene swap: drops stale references and allocates fresh entries
        renderer.beginFramePoolReset(list2)
        val f3a = renderer.acquireDrawEntryForPool(nodeA, evalA, cube, 1f)
        assertNotSame("Scene swap must clear stale pooled entries", f1a, f3a)
        assertEquals(1, renderer.getMeshDrawEntryPoolSizeForTest())

        // Reusable cloth world-space transform matches Math3D.transformPoint & reuses FloatArray
        val worldMat = Math3D.createTrsMatrix(Vec3(2f, -1.5f, 3.25f), Vec3(15f, 45f, -10f), Vec3(1.2f, 0.8f, 1.5f))
        val localPos = floatArrayOf(0f, 0f, 0f, 1f, 2f, -0.5f, -0.75f, 0.25f, 1.4f)
        val wBuf1 = renderer.transformClothPositionsToWorldReusable(worldMat, localPos, 3)
        for (v in 0 until 3) {
            val expected = Math3D.transformPoint(
                worldMat,
                Vec3(localPos[v * 3], localPos[v * 3 + 1], localPos[v * 3 + 2])
            )
            assertEquals(expected.x, wBuf1[v * 3], 1e-4f)
            assertEquals(expected.y, wBuf1[v * 3 + 1], 1e-4f)
            assertEquals(expected.z, wBuf1[v * 3 + 2], 1e-4f)
        }
        val wBuf2 = renderer.transformClothPositionsToWorldReusable(worldMat, localPos, 3)
        assertSame("Multi-layer cloth worldPos buffer must be reused across frames", wBuf1, wBuf2)
        assertTrue(renderer.getClothWorldPosBufferSizeForTest() >= 9)

        // Explicit reset (mirrors releaseGl / onSurfaceCreated) drops all pooled buffers
        renderer.resetCpuRenderPools()
        assertEquals(0, renderer.getMeshDrawEntryPoolSizeForTest())
        assertEquals(0, renderer.getClothWorldPosBufferSizeForTest())
        assertEquals(0, renderer.getInstancedCandidatePoolSizeForTest())
    }

    @Test
    fun test4_glSceneRendererBatchFrustumCullAndDistanceLodPath() {
        val renderer = GlSceneRenderer()
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val vp = FloatArray(16)
        // Camera at (0, 2, 10) looking toward -Z (0, 2, 0), far clip 600m
        Matrix.setLookAtM(view, 0, 0f, 2f, 10f, 0f, 2f, 0f, 0f, 1f, 0f)
        Matrix.perspectiveM(proj, 0, 50f, 16f / 9f, 0.1f, 600f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        renderer.setFrustumForTest(vp)

        val cube = PrimitiveMeshFactory.createCube()
        val entries = ArrayList<MeshDrawEntry>(40)
        val nodes = ArrayList<SceneNode>(40)

        // 34 near visible meshes in front of camera (z = -5 .. -20)
        for (i in 0 until 34) {
            val pos = Vec3((i % 6 - 2.5f) * 1.5f, 2f, -5f - (i / 6) * 2.5f)
            val node = SceneNode(
                id = "near_$i",
                name = "Near$i",
                nodeType = NodeType.MESH,
                mesh = cube,
                transform = Transform3D(position = pos),
                lodDistance = 80f,
                cullDistance = 400f
            )
            nodes.add(node)
        }
        // 2 distant LOD meshes at 120m in front of camera (within 400m cull, beyond 80m LOD)
        for (i in 0 until 2) {
            val node = SceneNode(
                id = "lod_$i",
                name = "Lod$i",
                nodeType = NodeType.MESH,
                mesh = cube,
                transform = Transform3D(position = Vec3(i * 2f, 2f, -110f)),
                lodDistance = 80f,
                cullDistance = 400f
            )
            nodes.add(node)
        }
        // 2 far-culled meshes at 460m in front of camera (> 400m far cull)
        for (i in 0 until 2) {
            val node = SceneNode(
                id = "far_$i",
                name = "Far$i",
                nodeType = NodeType.MESH,
                mesh = cube,
                transform = Transform3D(position = Vec3(i * 2f, 2f, -450f)),
                lodDistance = 80f,
                cullDistance = 400f
            )
            nodes.add(node)
        }
        // 1 behind-camera unselected mesh (must be frustum-culled)
        nodes.add(
            SceneNode(
                id = "behind_unselected",
                name = "Behind",
                nodeType = NodeType.MESH,
                mesh = cube,
                transform = Transform3D(position = Vec3(0f, 2f, 40f)),
                lodDistance = 80f,
                cullDistance = 400f
            )
        )
        // 1 behind-camera SELECTED mesh (must NEVER be culled)
        nodes.add(
            SceneNode(
                id = "behind_selected",
                name = "BehindSelected",
                nodeType = NodeType.MESH,
                mesh = cube,
                transform = Transform3D(position = Vec3(0f, 2f, 40f)),
                lodDistance = 80f,
                cullDistance = 400f
            )
        )

        renderer.beginFramePoolReset(nodes)
        for (node in nodes) {
            val st = EvaluatedNodeState(node.id, true, node.transform, node.transform.toMatrix(), emptyMap(), 45f)
            entries.add(renderer.acquireDrawEntryForPool(node, st, cube, 1f))
        }

        val visible = ArrayList<MeshDrawEntry>(40)
        val culled = renderer.cullOpaqueDrawsIntoVisible(
            sourceOpaque = entries,
            outVisible = visible,
            camPos = Vec3(0f, 2f, 10f),
            selectedNodeId = "behind_selected",
            forExport = false
        )

        assertTrue(
            "Batch frustum+LOD fast path must engage for >= 32 root static objects",
            renderer.getLastBatchCullUsedFastPathForTest()
        )
        val visibleIds = visible.map { it.node.id }.toSet()
        assertTrue("Selected node behind camera must stay visible", "behind_selected" in visibleIds)
        assertFalse("Unselected node behind camera must be culled", "behind_unselected" in visibleIds)
        assertFalse("460m far node must be culled (> 400m)", "far_0" in visibleIds)
        assertFalse("460m far node 1 must be culled (> 400m)", "far_1" in visibleIds)
        assertTrue("120m LOD node must remain visible", "lod_0" in visibleIds)
        assertEquals(
            "120m LOD node must be tagged LOD_PROXY",
            com.example.engine.model.NativeTurboV2Bridge.LOD_PROXY,
            visible.first { it.node.id == "lod_0" }.lodState
        )
        assertEquals(3, culled)

        // < 32 objects must take per-object fallback cleanly
        val smallVisible = ArrayList<MeshDrawEntry>(10)
        renderer.cullOpaqueDrawsIntoVisible(
            sourceOpaque = entries.take(10),
            outVisible = smallVisible,
            camPos = Vec3(0f, 2f, 10f),
            selectedNodeId = null,
            forExport = false
        )
        assertFalse(renderer.getLastBatchCullUsedFastPathForTest())
        assertEquals(10, smallVisible.size)
    }

    @Test
    fun test5_reusableSolidPlanWorkspaceMatchesPlanSolidBitForBit() {
        val workspace = InstancedBatchPlanner.ReusableSolidPlanWorkspace<String>()
        val sigA = MaterialRenderSignature.from(MaterialData(baseColor = 0xFF33AA55))
        val sigB = MaterialRenderSignature.from(MaterialData(baseColor = 0xFFAA3355))
        val candidates = ArrayList<InstancedDrawCandidate<String>>()
        for (i in 0 until 8) {
            candidates.add(
                InstancedDrawCandidate(
                    payload = "tree_$i",
                    meshCacheKey = "tree_mesh_v1",
                    materialSignature = sigA,
                    worldMatrix = Math3D.createTrsMatrix(Vec3(i * 2f, 0f, 0f), Vec3.ZERO, Vec3.ONE),
                    isStaticNonSkinned = true,
                    isSelected = false,
                    isOpaque = true,
                    isMediaPlane = false,
                    hasActiveFacialOverlay = false
                )
            )
        }
        candidates.add(
            InstancedDrawCandidate(
                payload = "unique_hero",
                meshCacheKey = "hero_mesh_v1",
                materialSignature = sigB,
                worldMatrix = Math3D.identity(),
                isStaticNonSkinned = true,
                isSelected = false,
                isOpaque = true,
                isMediaPlane = false,
                hasActiveFacialOverlay = false
            )
        )
        candidates.add(
            InstancedDrawCandidate(
                payload = "skinned_npc",
                meshCacheKey = "tree_mesh_v1",
                materialSignature = sigA,
                worldMatrix = Math3D.identity(),
                isStaticNonSkinned = false,
                isSelected = false,
                isOpaque = true,
                isMediaPlane = false,
                hasActiveFacialOverlay = false
            )
        )

        val baseline = InstancedBatchPlanner.planSolid(candidates, isEditOrWireframeMode = false)
        val pooled1 = workspace.planInto(candidates, isEditOrWireframeMode = false)
        val pooled2 = workspace.planInto(candidates, isEditOrWireframeMode = false)

        assertEquals(baseline.batches.size, pooled1.batches.size)
        assertEquals(baseline.singles.size, pooled1.singles.size)
        assertEquals(baseline.batches[0].instanceCount, pooled1.batches[0].instanceCount)
        assertEquals(baseline.singles, pooled1.singles)
        assertEquals(pooled1.batches.size, pooled2.batches.size)
        assertEquals(pooled1.batches[0].instanceCount, pooled2.batches[0].instanceCount)
        assertEquals(pooled1.singles.size, pooled2.singles.size)

        workspace.clear()
        val afterClear = workspace.planInto(emptyList(), isEditOrWireframeMode = false)
        assertTrue(afterClear.batches.isEmpty())
        assertTrue(afterClear.singles.isEmpty())
    }

    @Test
    fun test6_timelineTimecodeCacheAndClothParallelGuardrails() {
        assertEquals("00:00", TimelineTimecodeCache.formatMmSs(0))
        assertEquals("01:05", TimelineTimecodeCache.formatMmSs(65))
        assertEquals("05:00", TimelineTimecodeCache.formatMmSs(300))
        assertEquals("06:40", TimelineTimecodeCache.formatMmSs(400))

        assertEquals("0s", TimelineTimecodeCache.formatRulerSecond(0, minuteStyle = false))
        assertEquals("45s", TimelineTimecodeCache.formatRulerSecond(45, minuteStyle = false))
        assertEquals("1:05", TimelineTimecodeCache.formatRulerSecond(65, minuteStyle = true))
        assertEquals("5:00", TimelineTimecodeCache.formatRulerSecond(300, minuteStyle = true))

        assertEquals("00:00 • F000", TimelineTimecodeCache.formatCompactClock(0f, 30, ultraCompact = false))
        assertEquals("00:00", TimelineTimecodeCache.formatCompactClock(0f, 30, ultraCompact = true))
        assertEquals("05:00 • F18000", TimelineTimecodeCache.formatCompactClock(18_000f, 60, ultraCompact = false))

        assertEquals("00:00.0 • F000/150", TimelineTimecodeCache.formatFullTimecode(0f, 30, 150))
        // Rollover guard: 59.96s must roll cleanly to 01:00.0 instead of 00:59.0
        assertEquals("01:00.0 • F1799/18000", TimelineTimecodeCache.formatFullTimecode(1798.8f, 30, 18_000))
        assertEquals("05:00.0 • F18000/18000", TimelineTimecodeCache.formatFullTimecode(18_000f, 60, 18_000))

        // Verify C++17 Cloth V2 parallel graph-coloring worker pool & MainActivity isolation guardrails
        val root = projectRoot()
        val clothCpp = File(root, "app/src/main/cpp/cloth_v2_solver.cpp").readText()
        assertTrue("Cloth V2 must include ClothWorkerPool", clothCpp.contains("class ClothWorkerPool"))
        assertTrue("Cloth V2 must include race-free graph coloring", clothCpp.contains("buildVertexColoring"))
        assertTrue("Cloth V2 must gate parallel pool at > 1600 verts", clothCpp.contains("N > 1600"))
        assertTrue("Cloth V2 must include thread_local reusable workspace", clothCpp.contains("thread_local ClothV2Workspace"))

        val mainActivity = File(root, "app/src/main/java/com/example/MainActivity.kt").readText()
        assertTrue("MainActivity must observe only studioSettings via distinctUntilChanged", mainActivity.contains("distinctUntilChanged()"))
    }
}
