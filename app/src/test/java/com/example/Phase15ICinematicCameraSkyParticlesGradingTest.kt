package com.example

import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.CinematicCameraEngine
import com.example.engine.animation.ResolvedCameraPose
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentEnvironmentManager
import com.example.engine.filament.FilamentHdriPreset
import com.example.engine.filament.FilamentParticleRenderer
import com.example.engine.filament.FilamentQualityPreset
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.gl.ViewportCameraMath
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraPreset
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.ColorGradingPreset
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class Phase15ICinematicCameraSkyParticlesGradingTest {

    @Test
    fun directorCamera_resolvesCutsAndBlendsIdenticallyForLiveAndExport() {
        val hero = SceneNode(
            id = "hero",
            name = "Hero",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(0f, 1f, 0f))
        )
        val camA = SceneNode(
            id = "cam_a",
            name = "Wide Cam",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(0f, 2f, 8f)),
            camera = CameraData(isActive = true, fov = 50f, lookAtTargetNodeId = "hero")
        )
        val camB = SceneNode(
            id = "cam_b",
            name = "Close Cam",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(2f, 1.5f, 3f)),
            camera = CameraData(isActive = false, fov = 32f, lookAtTargetNodeId = "hero")
        )
        val doc = SceneDocument(
            nodes = listOf(hero, camA, camB),
            viewportCamera = ViewportCameraState(preset = CameraPreset.FREE),
            timeline = TimelineState(
                fps = 24,
                totalFrames = 100,
                currentFrame = 25f,
                cameraCuts = listOf(
                    CameraCutMarker(frame = 0, cameraNodeId = "cam_a", blendFrames = 0),
                    CameraCutMarker(frame = 20, cameraNodeId = "cam_b", blendFrames = 10)
                )
            )
        )
        val eval = AnimationEvaluator.evaluate(doc, 25f)
        // FREE mode stays on editor orbit camera when forExport == false
        assertNull(CinematicCameraEngine.resolveEffectiveCameraPose(doc, eval, 25f, forExport = false))
        // Export always uses director camera with smoothstep blend between cam_a and cam_b
        val exportPose = CinematicCameraEngine.resolveEffectiveCameraPose(doc, eval, 25f, forExport = true)
        assertNotNull(exportPose)
        exportPose!!
        assertTrue("Expected blended eye X between 0 and 2, got ${exportPose.eye.x}", exportPose.eye.x in 0.8f..1.2f)
        assertTrue("Expected blended FOV between 32 and 50, got ${exportPose.fovDeg}", exportPose.fovDeg in 39f..43f)

        // Switching viewport to CAMERA_VIEW matches export pose bit-for-bit
        val liveCamDoc = doc.copy(viewportCamera = ViewportCameraState(preset = CameraPreset.CAMERA_VIEW))
        val livePose = CinematicCameraEngine.resolveEffectiveCameraPose(liveCamDoc, eval, 25f, forExport = false)
        assertEquals(exportPose, livePose)

        // SceneViewportPicker computes identical camera position for live CAMERA_VIEW and export
        val picker = SceneViewportPicker()
        val liveEye = picker.computeCameraMatrices(liveCamDoc, eval, 16f / 9f, forExport = false, commitSnapshot = false, frame = 25f)
        val exportEye = picker.computeCameraMatrices(doc, eval, 16f / 9f, forExport = true, commitSnapshot = false, frame = 25f)
        assertEquals(exportEye.x, liveEye.x, 1e-4f)
        assertEquals(exportEye.y, liveEye.y, 1e-4f)
        assertEquals(exportEye.z, liveEye.z, 1e-4f)
    }

    @Test
    fun sanitizeCameraPose_repairsDegenerateAndNonFiniteValues() {
        val degenerate = ResolvedCameraPose(
            cameraNodeId = "bad",
            eye = Vec3(Float.NaN, 2f, 4f),
            target = Vec3(Float.NaN, 2f, 4f),
            up = Vec3(0f, 0f, 0f),
            fovDeg = Float.POSITIVE_INFINITY,
            nearClip = -1f,
            farClip = 2f
        )
        val safe = CinematicCameraEngine.sanitizeCameraPose(degenerate)
        assertTrue(safe.eye.x.isFinite() && safe.eye.y.isFinite() && safe.eye.z.isFinite())
        assertTrue((safe.target - safe.eye).length() > 0.5f)
        assertTrue(safe.up.length() in 0.99f..1.01f)
        assertTrue(safe.fovDeg in 18f..105f)
        assertTrue(safe.nearClip >= 0.02f)
        assertTrue(safe.farClip >= 20f)
    }

    @Test
    fun unlockCameraFromPose_roundTripsWithoutSnap() {
        val eye = Vec3(4.2f, 3.1f, 5.5f)
        val target = Vec3(0.5f, 1.2f, -0.3f)
        val pose = ResolvedCameraPose(
            cameraNodeId = "cam_1",
            eye = eye,
            target = target,
            up = Vec3(0f, 1f, 0f),
            fovDeg = 45f,
            nearClip = 0.05f,
            farClip = 200f
        )
        val initial = ViewportCameraState(preset = CameraPreset.CAMERA_VIEW, orthographic = true)
        val unlocked = ViewportCameraMath.unlockCameraFromPose(initial, pose)
        assertEquals(CameraPreset.FREE, unlocked.preset)
        assertFalse(unlocked.orthographic)

        val rebuiltEye = Math3D.orbitCameraPosition(unlocked.target, unlocked.yawDeg, unlocked.pitchDeg, unlocked.distance)
        assertEquals(eye.x, rebuiltEye.x, 1e-2f)
        assertEquals(eye.y, rebuiltEye.y, 1e-2f)
        assertEquals(eye.z, rebuiltEye.z, 1e-2f)
    }

    @Test
    fun orbitExitsOrthographic_whilePanZoomPreservesOrthographic() {
        val orthoFront = ViewportCameraState(preset = CameraPreset.FRONT, orthographic = true, distance = 6f)
        val afterPan = ViewportCameraMath.applyDistanceAndPan(orthoFront, 8f, 0.1f, -0.05f)
        assertTrue("2-finger pan/zoom should preserve ortho mode", afterPan.orthographic)
        assertEquals(CameraPreset.FRONT, afterPan.preset)

        val afterOrbit = ViewportCameraMath.applyOrbit(orthoFront, deltaYaw = 15f, deltaPitch = 10f)
        assertFalse("1-finger orbit should exit ortho mode", afterOrbit.orthographic)
        assertEquals(CameraPreset.FREE, afterOrbit.preset)
        assertTrue(afterOrbit.pitchDeg in -88f..88f)
    }

    @Test
    fun resolveSkyBackdropAndHdri_mapsAllFivePresetsAndGreenScreenPurity() {
        for (preset in SkyEnvironmentPreset.entries) {
            val resolved = FilamentEnvironmentManager.resolveSkyBackdropAndHdri(
                SkyEnvironmentConfig(preset = preset, greenScreenEnabled = false)
            )
            assertFalse(resolved.isGreenScreen)
            assertEquals(4, resolved.skyboxRgbaLinear.size)
            assertTrue(resolved.iblIntensity in 4_000f..60_000f)
        }
        val day = FilamentEnvironmentManager.resolveSkyBackdropAndHdri(
            SkyEnvironmentConfig(preset = SkyEnvironmentPreset.BRIGHT_DAYLIGHT)
        )
        assertEquals(FilamentHdriPreset.OUTDOOR_DAYLIGHT, day.hdriPreset)
        val night = FilamentEnvironmentManager.resolveSkyBackdropAndHdri(
            SkyEnvironmentConfig(preset = SkyEnvironmentPreset.NIGHT_MOON)
        )
        assertEquals(FilamentHdriPreset.NEON_NIGHT, night.hdriPreset)

        // Exact chroma #00FF00 Green Screen
        val gs = FilamentEnvironmentManager.resolveSkyBackdropAndHdri(
            SkyEnvironmentConfig(preset = SkyEnvironmentPreset.VILLAGE_SUNSET, greenScreenEnabled = true)
        )
        assertTrue(gs.isGreenScreen)
        assertEquals(0f, gs.skyboxRgbaLinear[0], 0f)
        assertEquals(1f, gs.skyboxRgbaLinear[1], 0f)
        assertEquals(0f, gs.skyboxRgbaLinear[2], 0f)
        assertEquals(1f, gs.skyboxRgbaLinear[3], 0f)
    }

    @Test
    fun computeSunDirectionFromAngles_producesUnitVectorPointingDownward() {
        val (dx, dy, dz) = FilamentEnvironmentManager.computeSunDirectionFromAngles(35f, 45f)
        val len = sqrt(dx * dx + dy * dy + dz * dz)
        assertEquals(1f, len, 1e-4f)
        assertTrue("Sun travel vector should point downward (dy < 0), got $dy", dy < 0f)

        val (_, highDy, _) = FilamentEnvironmentManager.computeSunDirectionFromAngles(0f, 88f)
        assertTrue("High noon should point nearly straight down, got $highDy", highDy < -0.99f)
    }

    @Test
    fun resolveHeightFogParams_enablesMistAndDisablesOnGreenScreen() {
        val misty = SkyEnvironmentConfig(
            preset = SkyEnvironmentPreset.OCEAN_HORIZON,
            heightFogDensity = 0.65f,
            heightFogHeight = 6.0f,
            heightFogColor = 0xFFCBD8EC,
            fogEnabled = false
        )
        val liveFog = FilamentEngineController.resolveHeightFogParams(misty, FilamentQualityPreset.PERFORMANCE, forExport = false)
        assertTrue("Explicit height fog should render even on PERFORMANCE tier", liveFog.enabled)
        assertEquals(6.0f, liveFog.height, 1e-3f)
        assertFalse(liveFog.fogColorFromIbl)

        val gsFog = FilamentEngineController.resolveHeightFogParams(
            misty.copy(greenScreenEnabled = true),
            FilamentQualityPreset.CINEMA,
            forExport = true
        )
        assertFalse("Green screen MUST disable fog", gsFog.enabled)
        assertEquals(0f, gsFog.maximumOpacity, 0f)
    }

    @Test
    fun particleRenderer_suppressesOnGreenScreenAndSynthesizesWeatherPreset() {
        val stormDoc = SceneDocument(
            skyConfig = SkyEnvironmentConfig(
                activeWeatherPreset = "MONSOON_STORM",
                weatherIntensity = 0.8f,
                greenScreenEnabled = false
            )
        )
        val emitters = FilamentParticleRenderer.collectActiveParticleEmitters(stormDoc)
        assertEquals(1, emitters.size)
        assertEquals(AmbientParticlePreset.RAIN, emitters[0].data.preset)

        val gsDoc = stormDoc.copy(skyConfig = stormDoc.skyConfig.copy(greenScreenEnabled = true))
        assertTrue(
            "Green screen MUST suppress all weather/ambient particles",
            FilamentParticleRenderer.collectActiveParticleEmitters(gsDoc).isEmpty()
        )
    }

    @Test
    fun particleRenderer_buildsDeterministicBillboardQuadsAndEnforcesCap() {
        val emitterA = SceneNode(
            id = "e1",
            name = "Dust",
            nodeType = NodeType.GROUP,
            ambientParticles = AmbientParticleData(preset = AmbientParticlePreset.DUST, count = 250, area = 14f, speed = 1f, seed = 11)
        )
        val emitterB = SceneNode(
            id = "e2",
            name = "Fireflies",
            nodeType = NodeType.GROUP,
            ambientParticles = AmbientParticleData(preset = AmbientParticlePreset.FIREFLIES, count = 250, area = 12f, speed = 1f, seed = 23)
        )
        val emitterC = SceneNode(
            id = "e3",
            name = "Snow",
            nodeType = NodeType.GROUP,
            ambientParticles = AmbientParticleData(preset = AmbientParticlePreset.SNOW, count = 150, area = 16f, speed = 1f, seed = 37)
        )
        val doc = SceneDocument(nodes = listOf(emitterA, emitterB, emitterC))
        val emitters = FilamentParticleRenderer.collectActiveParticleEmitters(doc)
        val pos = FloatArray(FilamentParticleRenderer.MAX_TOTAL_PARTICLES * 12)
        val col = ByteArray(FilamentParticleRenderer.MAX_TOTAL_PARTICLES * 16)
        val count = FilamentParticleRenderer.buildParticleQuads(emitters, 2.5f, Vec3(0f, 2f, 8f), pos, col)
        assertEquals(FilamentParticleRenderer.MAX_TOTAL_PARTICLES, count)

        val pos2 = FloatArray(FilamentParticleRenderer.MAX_TOTAL_PARTICLES * 12)
        val col2 = ByteArray(FilamentParticleRenderer.MAX_TOTAL_PARTICLES * 16)
        FilamentParticleRenderer.buildParticleQuads(emitters, 2.5f, Vec3(0f, 2f, 8f), pos2, col2)
        for (i in 0 until 120) {
            assertEquals("Particle evaluation must be deterministic at same time", pos[i], pos2[i], 0f)
        }
    }

    @Test
    fun computeColorGradingParams_appliesPresetsAndNeutralizesOnGreenScreen() {
        val vibrantSky = SkyEnvironmentConfig(
            preset = SkyEnvironmentPreset.VILLAGE_SUNSET,
            colorGrading = ColorGradingConfig.fromPreset(ColorGradingPreset.SUNSET_NEON),
            bloomIntensity = 0.65f,
            vignetteStrength = 0.50f,
            greenScreenEnabled = false
        )
        val resolved = FilamentEngineController.computeColorGradingParams(vibrantSky, FilamentQualityPreset.BALANCED)
        assertFalse(resolved.isNeutralGreenScreen)
        assertTrue(resolved.bloomEnabled)
        assertTrue(resolved.bloomStrength > 0.1f)
        assertTrue(resolved.vignetteEnabled)
        assertEquals(1.38f, resolved.saturation, 0.01f)
        assertEquals(0.34f, resolved.temperature, 0.01f)

        val noirSky = vibrantSky.copy(colorGrading = ColorGradingConfig.fromPreset(ColorGradingPreset.NOIR))
        val noirResolved = FilamentEngineController.computeColorGradingParams(noirSky, FilamentQualityPreset.BALANCED)
        assertNotEquals(resolved.gradingSignature, noirResolved.gradingSignature)
        assertTrue(abs(noirResolved.saturation - 0.06f) < 0.01f)

        val gsResolved = FilamentEngineController.computeColorGradingParams(
            vibrantSky.copy(greenScreenEnabled = true),
            FilamentQualityPreset.CINEMA
        )
        assertTrue(gsResolved.isNeutralGreenScreen)
        assertEquals(0f, gsResolved.exposureEv, 0f)
        assertEquals(1f, gsResolved.contrast, 0f)
        assertEquals(1f, gsResolved.saturation, 0f)
        assertEquals(1f, gsResolved.vibrance, 0f)
        assertEquals(0f, gsResolved.temperature, 0f)
        assertFalse(gsResolved.bloomEnabled)
        assertEquals(0f, gsResolved.bloomStrength, 0f)
        assertFalse(gsResolved.vignetteEnabled)
    }

    @Test
    fun computeColorGradingParams_neutralKeepsSafeBaselineAndClampsOutliers() {
        val extreme = SkyEnvironmentConfig(
            colorGrading = ColorGradingConfig(
                preset = ColorGradingPreset.WARM_CINEMA,
                exposure = 99f,
                contrast = -5f,
                saturation = 10f,
                temperature = -9f
            ),
            bloomIntensity = 5f,
            vignetteStrength = 4f
        )
        val res = FilamentEngineController.computeColorGradingParams(extreme, FilamentQualityPreset.PERFORMANCE)
        assertTrue(res.exposureEv in -2.5f..2.5f)
        assertTrue(res.contrast in 0.5f..1.8f)
        assertTrue(res.saturation in 0.0f..2.0f)
        assertTrue(res.temperature in -1.0f..1.0f)
        assertTrue(res.bloomStrength in 0f..0.45f)
        assertTrue(res.vignetteMidPoint in 0.32f..0.85f)
    }
}
