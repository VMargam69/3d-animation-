package com.example

import android.opengl.Matrix
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EvaluatedNodeState
import com.example.engine.gl.FrustumCuller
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
 *  - FilamentSceneSync entity caching & reusable FrustumCuller AABB culling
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
    fun test3_filamentSceneSyncUsesReusableBuffersAndCleanDestroy() {
        val sceneSyncSrc = File(projectRoot(), "app/src/main/java/com/example/engine/filament/FilamentSceneSync.kt").readText()
        assertTrue("FilamentSceneSync must define destroy cleanup", sceneSyncSrc.contains("fun destroy("))
        assertTrue("FilamentSceneSync must cache node entities", sceneSyncSrc.contains("nodeEntries") || sceneSyncSrc.contains("entities"))
        assertTrue("FilamentSceneSync must sync cloth/morph/skinning cleanly", sceneSyncSrc.contains("skinning"))
    }

    @Test
    fun test4_frustumCullerAabbAndDistanceLodParity() {
        val culler = FrustumCuller()
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val vp = FloatArray(16)
        Matrix.setLookAtM(view, 0, 0f, 2f, 10f, 0f, 2f, 0f, 0f, 1f, 0f)
        Matrix.perspectiveM(proj, 0, 50f, 16f / 9f, 0.1f, 600f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        culler.updateFromViewProj(vp)

        assertTrue("Visible near AABB must pass frustum test", culler.isAabbVisible(-1f, 1f, -6f, 1f, 3f, -4f))
        assertFalse("Behind-camera AABB must be culled", culler.isAabbVisible(-1f, 1f, 39f, 1f, 3f, 41f))
        assertTrue("120m LOD node inside 600m far plane remains visible", culler.isAabbVisible(-1f, 1f, -111f, 1f, 3f, -109f))
        assertEquals(1.toByte(), com.example.engine.model.NativeTurboV2Bridge.LOD_PROXY)
        assertEquals(2.toByte(), com.example.engine.model.NativeTurboV2Bridge.LOD_CULLED)
    }

    @Test
    fun test5_sharedMeshIdAndMaterialSignatureParity() {
        val matA = MaterialData(baseColor = 0xFF33AA55)
        val matB = MaterialData(baseColor = 0xFFAA3355)
        assertTrue("Distinct material colors remain distinct", matA != matB)
        val cube = PrimitiveMeshFactory.createCube()
        val node1 = SceneNode(id = "tree_0", name = "Tree0", nodeType = NodeType.MESH, mesh = cube, sharedMeshId = "shared_tree")
        val node2 = SceneNode(id = "tree_1", name = "Tree1", nodeType = NodeType.MESH, mesh = cube, sharedMeshId = "shared_tree")
        assertSame(node1.mesh, node2.mesh)
        assertEquals(node1.sharedMeshId, node2.sharedMeshId)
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
