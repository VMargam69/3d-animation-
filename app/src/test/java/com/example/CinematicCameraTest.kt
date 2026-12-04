package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.CinematicCameraEngine
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CinematicCameraTest {

    private fun vecLen(v: Vec3): Float = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)

    private fun createAnimatedHeroScene(
        cameraData: CameraData,
        camPos: Vec3 = Vec3(0f, 2f, 6f)
    ): Triple<SceneDocument, SceneNode, SceneNode> {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(
            CharacterBuildSpec(name = "Hero", styleId = "char_desi_hero")
        ).copy(transform = Transform3D(position = Vec3(0f, 0f, 0f)))

        val cam = SceneNode(
            id = "cam_main",
            name = "Camera 1",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = camPos),
            camera = cameraData.copy(lookAtTargetNodeId = hero.id)
        )

        val keyframes = listOf(
            Keyframe(
                targetNodeId = hero.id,
                frame = 0,
                property = KeyframeProperty.POSITION,
                vec3Value = Vec3(0f, 0f, 0f),
                interpolation = InterpolationType.LINEAR
            ),
            Keyframe(
                targetNodeId = hero.id,
                frame = 30,
                property = KeyframeProperty.POSITION,
                vec3Value = Vec3(4f, 0f, -2f),
                interpolation = InterpolationType.LINEAR
            )
        )

        val scene = SceneDocument(
            projectName = "Cinematic Test",
            nodes = listOf(hero, cam),
            timeline = TimelineState(fps = 30, totalFrames = 60, keyframes = keyframes)
        )
        return Triple(scene, hero, cam)
    }

    @Test
    fun lookAtTargetTracksMovingCharacterWorldPositionPlusHeightOffset() {
        val (scene, _, cam) = createAnimatedHeroScene(
            CameraData(
                fov = 45f,
                isActive = true,
                lookAtHeightOffset = 1.4f,
                followTargetOffset = false
            )
        )

        val eval15 = AnimationEvaluator.evaluate(scene, frame = 15f)
        val pose15 = CinematicCameraEngine.resolveDirectorCamera(scene, eval15, frame = 15f)!!
        assertEquals(cam.id, pose15.cameraNodeId)
        assertEquals(0f, pose15.eye.x, 1e-4f)
        assertEquals(2f, pose15.eye.y, 1e-4f)
        assertEquals(6f, pose15.eye.z, 1e-4f)
        assertEquals(2f, pose15.target.x, 1e-3f)
        assertEquals(1.4f, pose15.target.y, 1e-3f)
        assertEquals(-1f, pose15.target.z, 1e-3f)

        val eval30 = AnimationEvaluator.evaluate(scene, frame = 30f)
        val pose30 = CinematicCameraEngine.resolveDirectorCamera(scene, eval30, frame = 30f)!!
        assertEquals(4f, pose30.target.x, 1e-3f)
        assertEquals(1.4f, pose30.target.y, 1e-3f)
        assertEquals(-2f, pose30.target.z, 1e-3f)
    }

    @Test
    fun followTargetOffsetTranslatesCameraEyeByCharacterDisplacement() {
        val (scene, _, _) = createAnimatedHeroScene(
            CameraData(
                fov = 45f,
                isActive = true,
                lookAtHeightOffset = 1.15f,
                followTargetOffset = true
            ),
            camPos = Vec3(0f, 2f, 6f)
        )

        val eval30 = AnimationEvaluator.evaluate(scene, frame = 30f)
        val pose30 = CinematicCameraEngine.resolveDirectorCamera(scene, eval30, frame = 30f)!!

        // Hero moved by (+4, 0, -2) from rest position (0, 0, 0), so camera eye moves from (0, 2, 6) to (4, 2, 4)
        assertEquals(4f, pose30.eye.x, 1e-3f)
        assertEquals(2f, pose30.eye.y, 1e-3f)
        assertEquals(4f, pose30.eye.z, 1e-3f)
        assertEquals(4f, pose30.target.x, 1e-3f)
        assertEquals(1.15f, pose30.target.y, 1e-3f)
        assertEquals(-2f, pose30.target.z, 1e-3f)
    }

    @Test
    fun multiCameraCutSwitchesAtCutFrameAndSmoothBlendsHalfway() {
        val cam1 = SceneNode(
            id = "cam_1",
            name = "Wide Cam",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(0f, 2f, 6f)),
            camera = CameraData(fov = 45f, isActive = true)
        )
        val cam2 = SceneNode(
            id = "cam_2",
            name = "Close-Up Cam",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(6f, 4f, 2f)),
            camera = CameraData(fov = 30f, isActive = false)
        )

        // 1. Hard cut at frame 30 (blendFrames = 0)
        val hardCutScene = SceneDocument(
            nodes = listOf(cam1, cam2),
            timeline = TimelineState(
                fps = 30,
                totalFrames = 90,
                cameraCuts = listOf(
                    CameraCutMarker(id = "c1", frame = 0, cameraNodeId = cam1.id, blendFrames = 0),
                    CameraCutMarker(id = "c2", frame = 30, cameraNodeId = cam2.id, blendFrames = 0)
                )
            )
        )
        val beforeCut = CinematicCameraEngine.resolveDirectorCamera(
            hardCutScene, AnimationEvaluator.evaluate(hardCutScene, 29f), 29f
        )!!
        assertEquals(cam1.id, beforeCut.cameraNodeId)
        assertEquals(0f, beforeCut.eye.x, 1e-4f)
        assertEquals(45f, beforeCut.fovDeg, 1e-4f)

        val atHardCut = CinematicCameraEngine.resolveDirectorCamera(
            hardCutScene, AnimationEvaluator.evaluate(hardCutScene, 30f), 30f
        )!!
        assertEquals(cam2.id, atHardCut.cameraNodeId)
        assertEquals(6f, atHardCut.eye.x, 1e-4f)
        assertEquals(30f, atHardCut.fovDeg, 1e-4f)

        // 2. Smooth blended cut at frame 30 with blendFrames = 10 -> frame 35 is exact smoothstep midpoint (t = 0.5)
        val blendScene = hardCutScene.copy(
            timeline = hardCutScene.timeline.copy(
                cameraCuts = listOf(
                    CameraCutMarker(id = "c1", frame = 0, cameraNodeId = cam1.id, blendFrames = 0),
                    CameraCutMarker(id = "c2", frame = 30, cameraNodeId = cam2.id, blendFrames = 10)
                )
            )
        )
        val midPose = CinematicCameraEngine.resolveDirectorCamera(
            blendScene, AnimationEvaluator.evaluate(blendScene, 35f), 35f
        )!!
        assertEquals(3f, midPose.eye.x, 1e-3f)
        assertEquals(3f, midPose.eye.y, 1e-3f)
        assertEquals(4f, midPose.eye.z, 1e-3f)
        assertEquals(37.5f, midPose.fovDeg, 1e-3f)
        assertEquals(1f, vecLen(midPose.up), 1e-3f)

        // At frame 40, blend completes at exact Cam 2 pose
        val endPose = CinematicCameraEngine.resolveDirectorCamera(
            blendScene, AnimationEvaluator.evaluate(blendScene, 40f), 40f
        )!!
        assertEquals(cam2.id, endPose.cameraNodeId)
        assertEquals(6f, endPose.eye.x, 1e-3f)
        assertEquals(4f, endPose.eye.y, 1e-3f)
        assertEquals(2f, endPose.eye.z, 1e-3f)
        assertEquals(30f, endPose.fovDeg, 1e-3f)
    }

    @Test
    fun cameraShakeIsDeterministicZeroWhenOffAndScalesMonotonically() {
        val basePos = Vec3(0f, 1.8f, 5.5f)
        fun sceneWithShake(preset: CameraShakePreset, intensity: Float): SceneDocument {
            val cam = SceneNode(
                id = "cam_shake",
                name = "Shake Cam",
                nodeType = NodeType.CAMERA,
                transform = Transform3D(position = basePos),
                camera = CameraData(
                    fov = 45f,
                    isActive = true,
                    shakePreset = preset,
                    shakeIntensity = intensity,
                    shakeFrequency = 6f
                )
            )
            return SceneDocument(nodes = listOf(cam), timeline = TimelineState(fps = 30, totalFrames = 90))
        }

        // NONE and intensity=0f produce exact zero offset
        val noneScene = sceneWithShake(CameraShakePreset.NONE, 1.0f)
        val zeroIntScene = sceneWithShake(CameraShakePreset.EARTHQUAKE, 0.0f)
        val pNone = CinematicCameraEngine.resolveDirectorCamera(noneScene, AnimationEvaluator.evaluate(noneScene, 12f), 12f)!!
        val pZero = CinematicCameraEngine.resolveDirectorCamera(zeroIntScene, AnimationEvaluator.evaluate(zeroIntScene, 12f), 12f)!!
        assertEquals(0f, vecLen(pNone.eye - basePos), 1e-6f)
        assertEquals(0f, vecLen(pZero.eye - basePos), 1e-6f)

        // Determinism: evaluating the same frame twice gives bit-for-bit identical results
        val impactScene = sceneWithShake(CameraShakePreset.IMPACT, 0.7f)
        val eval17 = AnimationEvaluator.evaluate(impactScene, 17f)
        val run1 = CinematicCameraEngine.resolveDirectorCamera(impactScene, eval17, 17f)!!
        val run2 = CinematicCameraEngine.resolveDirectorCamera(impactScene, eval17, 17f)!!
        assertEquals(run1.eye, run2.eye)
        assertEquals(run1.target, run2.target)
        assertTrue("Active shake should displace camera eye", vecLen(run1.eye - basePos) > 0.005f)

        // Monotonic RMS & peak amplitude scaling across presets: HANDHELD < IMPACT < EARTHQUAKE
        fun measureRmsAndPeak(preset: CameraShakePreset): Pair<Float, Float> {
            val s = sceneWithShake(preset, 0.8f)
            var sumSq = 0.0
            var peak = 0f
            val count = 60
            for (f in 0 until count) {
                val ev = AnimationEvaluator.evaluate(s, f.toFloat())
                val pose = CinematicCameraEngine.resolveDirectorCamera(s, ev, f.toFloat())!!
                val disp = vecLen(pose.eye - basePos)
                sumSq += (disp * disp).toDouble()
                if (disp > peak) peak = disp
            }
            return sqrt(sumSq / count).toFloat() to peak
        }

        val (rmsHand, peakHand) = measureRmsAndPeak(CameraShakePreset.HANDHELD)
        val (rmsImp, peakImp) = measureRmsAndPeak(CameraShakePreset.IMPACT)
        val (rmsQuake, peakQuake) = measureRmsAndPeak(CameraShakePreset.EARTHQUAKE)

        assertTrue("HANDHELD RMS ($rmsHand) must be > 0", rmsHand > 0.01f)
        assertTrue("IMPACT RMS ($rmsImp) must exceed HANDHELD RMS ($rmsHand)", rmsImp > rmsHand * 1.8f)
        assertTrue("EARTHQUAKE RMS ($rmsQuake) must exceed IMPACT RMS ($rmsImp)", rmsQuake > rmsImp * 1.3f)
        assertTrue("Peak scaling must be monotonic ($peakHand < $peakImp < $peakQuake)", peakHand < peakImp && peakImp < peakQuake)
    }

    @Test
    fun dutchRollRotatesUpVectorAccuratelyAndRemainsUnitLength() {
        fun resolveWithRoll(rollDeg: Float): Vec3 {
            val cam = SceneNode(
                id = "cam_roll",
                name = "Roll Cam",
                nodeType = NodeType.CAMERA,
                transform = Transform3D(position = Vec3(0f, 1.5f, 5f)),
                camera = CameraData(fov = 45f, isActive = true, dutchRollDeg = rollDeg)
            )
            val scene = SceneDocument(nodes = listOf(cam))
            val eval = AnimationEvaluator.evaluate(scene, 0f)
            val pose = CinematicCameraEngine.resolveDirectorCamera(scene, eval, 0f)!!
            val fwd = (pose.target - pose.eye).normalized()
            assertEquals("Up vector must remain unit length", 1f, vecLen(pose.up), 1e-4f)
            assertEquals("Up vector must stay orthogonal to forward", 0f, abs(pose.up.dot(fwd)), 1e-4f)
            return pose.up
        }

        val up0 = resolveWithRoll(0f)
        assertEquals(0f, up0.x, 1e-4f)
        assertEquals(1f, up0.y, 1e-4f)
        assertEquals(0f, up0.z, 1e-4f)

        val upPos30 = resolveWithRoll(30f)
        val rad30 = Math.toRadians(30.0)
        assertEquals(cos(rad30).toFloat(), upPos30.y, 1e-3f)
        assertEquals(sin(rad30).toFloat(), abs(upPos30.x), 1e-3f)

        val upNeg25 = resolveWithRoll(-25f)
        val rad25 = Math.toRadians(25.0)
        assertEquals(cos(rad25).toFloat(), upNeg25.y, 1e-3f)
        assertEquals(sin(rad25).toFloat(), abs(upNeg25.x), 1e-3f)
        assertTrue("Opposite roll signs must tilt up.x in opposite directions", upPos30.x * upNeg25.x < 0f)
    }

    @Test
    fun serializerRoundTripsCinematicCameraFieldsAndPreservesLegacyDefaults() {
        val cam1 = SceneNode(
            id = "cam_a",
            name = "Director Cam A",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(1f, 2f, 5f)),
            camera = CameraData(
                fov = 38f,
                nearClip = 0.2f,
                farClip = 200f,
                isActive = true,
                lookAtTargetNodeId = "hero_node",
                lookAtHeightOffset = 1.65f,
                followTargetOffset = true,
                shakePreset = CameraShakePreset.IMPACT,
                shakeIntensity = 0.65f,
                shakeFrequency = 9.5f,
                dutchRollDeg = -18.5f
            )
        )
        val cam2 = SceneNode(
            id = "cam_b",
            name = "Director Cam B",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(-3f, 3f, 4f)),
            camera = CameraData(fov = 52f, isActive = false)
        )
        val cuts = listOf(
            CameraCutMarker(id = "cut_1", frame = 0, cameraNodeId = "cam_a", blendFrames = 0, label = "Opening"),
            CameraCutMarker(id = "cut_2", frame = 45, cameraNodeId = "cam_b", blendFrames = 15, label = "Reverse")
        )
        val original = SceneDocument(
            projectName = "Director RoundTrip",
            nodes = listOf(cam1, cam2),
            timeline = TimelineState(fps = 30, totalFrames = 120, cameraCuts = cuts)
        )

        val json = SceneSerializer.serializeScene(original)
        val restored = SceneSerializer.deserializeScene(json)

        val rCam1 = restored.nodes.first { it.id == "cam_a" }.camera
        assertNotNull(rCam1)
        assertEquals("hero_node", rCam1!!.lookAtTargetNodeId)
        assertEquals(1.65f, rCam1.lookAtHeightOffset, 1e-4f)
        assertTrue(rCam1.followTargetOffset)
        assertEquals(CameraShakePreset.IMPACT, rCam1.shakePreset)
        assertEquals(0.65f, rCam1.shakeIntensity, 1e-4f)
        assertEquals(9.5f, rCam1.shakeFrequency, 1e-4f)
        assertEquals(-18.5f, rCam1.dutchRollDeg, 1e-4f)

        assertEquals(2, restored.timeline.cameraCuts.size)
        assertEquals("cut_1", restored.timeline.cameraCuts[0].id)
        assertEquals(0, restored.timeline.cameraCuts[0].frame)
        assertEquals("cam_a", restored.timeline.cameraCuts[0].cameraNodeId)
        assertEquals(0, restored.timeline.cameraCuts[0].blendFrames)
        assertEquals("Opening", restored.timeline.cameraCuts[0].label)

        assertEquals("cut_2", restored.timeline.cameraCuts[1].id)
        assertEquals(45, restored.timeline.cameraCuts[1].frame)
        assertEquals("cam_b", restored.timeline.cameraCuts[1].cameraNodeId)
        assertEquals(15, restored.timeline.cameraCuts[1].blendFrames)
        assertEquals("Reverse", restored.timeline.cameraCuts[1].label)

        // Legacy JSON without new camera fields or cameraCuts loads cleanly with safe defaults
        val legacyJson = """
            {
              "projectId": "legacy_cam_doc",
              "projectName": "Legacy Camera Scene",
              "nodes": [
                {
                  "id": "legacy_cam",
                  "name": "Main Camera",
                  "nodeType": "CAMERA",
                  "primitiveKind": "CUSTOM",
                  "transform": { "position": [0, 2, 6], "rotation": [0, 0, 0], "scale": [1, 1, 1] },
                  "camera": { "fov": 45.0, "nearClip": 0.1, "farClip": 120.0, "isActive": true }
                }
              ],
              "timeline": { "fps": 30, "totalFrames": 90, "keyframes": [], "clips": [] }
            }
        """.trimIndent()
        val legacyDoc = SceneSerializer.deserializeScene(legacyJson)
        val legacyCam = legacyDoc.nodes.first().camera!!
        assertNull(legacyCam.lookAtTargetNodeId)
        assertEquals(1.15f, legacyCam.lookAtHeightOffset, 1e-4f)
        assertFalse(legacyCam.followTargetOffset)
        assertEquals(CameraShakePreset.NONE, legacyCam.shakePreset)
        assertEquals(0f, legacyCam.shakeIntensity, 1e-4f)
        assertEquals(6f, legacyCam.shakeFrequency, 1e-4f)
        assertEquals(0f, legacyCam.dutchRollDeg, 1e-4f)
        assertTrue(legacyDoc.timeline.cameraCuts.isEmpty())
    }
}
