package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.ShaderLibrary
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.AmbientParticleSystem
import com.example.engine.model.CloudClusterConfig
import com.example.engine.model.EasingCurve
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LandscapeConfig
import com.example.engine.model.LandscapeNoiseType
import com.example.engine.model.LandscapePreset
import com.example.engine.model.LightBeamData
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProceduralLandscapeEngine
import com.example.engine.model.ProceduralMotionConfig
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.ui.components.StudioProSliderMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2WorldMotionSliderTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "src/main").exists()) cwd.parentFile ?: cwd else cwd
    }

    @Test
    fun studioProSliderMathAndZeroBlurZeroRawSliderHygiene() {
        // 1. Standard & bipolar math
        assertEquals(0.5f, StudioProSliderMath.normalizedFraction(0f, -10f..10f), 1e-4f)
        assertEquals(0.25f, StudioProSliderMath.normalizedFraction(25f, 0f..100f), 1e-4f)
        assertTrue(StudioProSliderMath.isBipolarRange(-180f..180f))
        assertFalse(StudioProSliderMath.isBipolarRange(0f..10f))
        assertEquals(0.5f, StudioProSliderMath.zeroFraction(-180f..180f), 1e-4f)
        assertEquals(0f, StudioProSliderMath.valueFromFraction(0.5f, -10f..10f), 1e-4f)
        assertEquals(0f, StudioProSliderMath.resolveResetValue(0f, -10f..10f)!!, 1e-4f)
        assertEquals("0.50m", StudioProSliderMath.formatValue(0.5f, "m"))
        assertEquals("45°", StudioProSliderMath.formatValue(45f, "°"))

        // 2. Source hygiene scan: ZERO .blur( calls and ZERO raw Material Slider( calls across app/src/main/java/com/example/ui/
        val uiDir = File(projectRoot(), "app/src/main/java/com/example/ui")
        assertTrue("UI source directory must exist", uiDir.exists())
        val rawSliderRegex = Regex("""(?<![A-Za-z0-9_])Slider\s*\(""")
        val blurRegex = Regex("""\.blur\s*\(""")
        val uiFiles = uiDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected UI Kotlin files", uiFiles.isNotEmpty())
        for (file in uiFiles) {
            val content = file.readText()
            assertFalse("Forbidden Modifier.blur() found in ${file.name}", blurRegex.containsMatchIn(content))
            assertFalse("Raw Material Slider( found in ${file.name}", rawSliderRegex.containsMatchIn(content))
        }

        // 3. Trademark-free UI string hygiene in Phase 2 UI files
        val phase2UiFiles = listOf(
            File(projectRoot(), "app/src/main/java/com/example/ui/components/StudioProSlider.kt"),
            File(projectRoot(), "app/src/main/java/com/example/ui/screens/Phase2InspectorCards.kt")
        )
        val forbiddenBrands = listOf("Blender", "Prisma3D", "Pixar", "Unity", "Unreal")
        for (file in phase2UiFiles) {
            val text = file.readText()
            for (brand in forbiddenBrands) {
                assertFalse("Forbidden brand '$brand' found in ${file.name}", text.contains(brand, ignoreCase = true))
            }
        }
    }

    @Test
    fun parametricLandscapeGeneratesAllPresetsCapsGridAndPaintsBiomes() {
        for (preset in LandscapePreset.entries) {
            val cfg = LandscapeConfig(
                preset = preset,
                noiseType = LandscapeNoiseType.RIDGED,
                gridSize = 128, // exceeds 64 cap -> must clamp to 64
                size = 24f,
                heightScale = 6f,
                seed = 42,
                seaLevel = 0.8f,
                erosion = 0.4f
            )
            val mesh = ProceduralLandscapeEngine.generateLandscapeMesh(cfg)
            val maxVerts = (ProceduralLandscapeEngine.MAX_GRID_SIZE + 1) * (ProceduralLandscapeEngine.MAX_GRID_SIZE + 1)
            assertEquals("Grid size must clamp to <= 64", maxVerts, mesh.vertexCount)
            assertTrue("Landscape must have vertex colors", mesh.useVertexColors && mesh.colors.size == mesh.vertexCount * 3)
            // Verify seaLevel clamp holds for every vertex
            for (i in 0 until mesh.vertexCount) {
                val y = mesh.vertices[i * 3 + 1]
                assertTrue("Vertex Y=$y must be >= seaLevel (${cfg.seaLevel})", y >= cfg.seaLevel - 1e-4f)
            }
        }

        // Verify biome painter produces distinct snow / valley colors
        val alpine = ProceduralLandscapeEngine.generateLandscapeMesh(
            LandscapeConfig(preset = LandscapePreset.ALPINE, gridSize = 32, heightScale = 8f, seaLevel = 0f)
        )
        val repainted = ProceduralLandscapeEngine.paintTerrainBiomes(
            mesh = alpine,
            snowLine = 0.65f,
            cliffSlope = 0.70f,
            seaLevel = 0.05f,
            preset = LandscapePreset.ALPINE
        )
        val colors = repainted.colors
        var maxLum = 0f
        var minLum = 1f
        for (i in 0 until repainted.vertexCount) {
            val lum = (colors[i * 3] + colors[i * 3 + 1] + colors[i * 3 + 2]) / 3f
            if (lum > maxLum) maxLum = lum
            if (lum < minLum) minLum = lum
        }
        assertTrue("Biome painting must differentiate snow peaks from meadow/cliff (max=$maxLum, min=$minLum)", maxLum - minLum > 0.25f)
    }

    @Test
    fun cloudClusterLightBeamAndAmbientParticlesAreDeterministicAndCapped() {
        // Cloud cluster (5..18 puffs clamping)
        val cloud = ProceduralLandscapeEngine.generateCloudClusterMesh(
            CloudClusterConfig(puffs = 30, scale = 5f, roughness = 0.5f, storminess = 0.6f, seed = 9)
        )
        assertTrue("Cloud mesh must be non-empty", cloud.triangleCount > 100)
        assertTrue("Cloud mesh must include vertex colors", cloud.useVertexColors && cloud.colors.size == cloud.vertexCount * 3)

        // Volumetric light beam cone + shaders exist
        val beamMesh = ProceduralLandscapeEngine.generateLightBeamMesh(LightBeamData(length = 14f, radius = 3f))
        assertTrue("Light beam cone must have triangles", beamMesh.triangleCount >= 48)
        assertTrue(ShaderLibrary.LIGHT_BEAM_VERTEX_SHADER.contains("#version 300 es"))
        assertTrue(ShaderLibrary.LIGHT_BEAM_FRAGMENT_SHADER.contains("#version 300 es"))

        // Ambient particles deterministic & capped at 250 across all 5 presets
        val matA = FloatArray(AmbientParticleSystem.MAX_AMBIENT_PARTICLES * 16)
        val matB = FloatArray(AmbientParticleSystem.MAX_AMBIENT_PARTICLES * 16)
        for (preset in AmbientParticlePreset.entries) {
            val data = AmbientParticleData(preset = preset, count = 999, area = 14f, speed = 1.2f, seed = 21)
            val countA = AmbientParticleSystem.evaluateParticles(data, 2.5f, matA)
            val countB = AmbientParticleSystem.evaluateParticles(data, 2.5f, matB)
            assertEquals("Ambient particles must cap at 250 for $preset", AmbientParticleSystem.MAX_AMBIENT_PARTICLES, countA)
            assertEquals(countA, countB)
            for (k in 0 until countA * 16) {
                assertEquals("Deterministic particle matrix mismatch for $preset", matA[k], matB[k], 1e-6f)
            }
            val pMesh = AmbientParticleSystem.createParticleMesh(preset)
            assertTrue("Particle mesh must be lightweight for $preset", pMesh.triangleCount in 1..16)
        }
    }

    @Test
    fun proEasingCurvesAndDeterministicProceduralMotionEvaluateAccurately() {
        // 1. All 5 easing curves hit exact endpoints 0 -> 0 and 1 -> 1
        for (curve in EasingCurve.entries) {
            assertEquals("${curve.name} at t=0", 0f, curve.evaluate(0f), 1e-4f)
            assertEquals("${curve.name} at t=1", 1f, curve.evaluate(1f), 1e-4f)
        }
        assertTrue("OVERSHOOT must exceed 1.0 mid-curve", EasingCurve.OVERSHOOT.evaluate(0.65f) > 1.0f)
        assertTrue("BOUNCE must progress non-trivially", EasingCurve.BOUNCE.evaluate(0.5f) in 0.5f..1.0f)
        assertTrue("ELASTIC must oscillate near target", EasingCurve.ELASTIC.evaluate(0.35f) > 0.9f)

        // 2. Keyframe interpolation with EasingCurve.OVERSHOOT + Procedural Sway/Spin/Flicker
        val mover = SceneNode(
            id = "mover",
            name = "Hero",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(),
            proceduralMotion = ProceduralMotionConfig(
                swayEnabled = true, swayAxis = "Z", swayAmplitudeDeg = 10f, swaySpeed = 1f,
                spinEnabled = true, spinAxis = "Y", spinDegPerSec = 90f
            )
        )
        val torch = SceneNode(
            id = "torch",
            name = "TorchLight",
            nodeType = NodeType.LIGHT,
            light = LightData(lightType = LightType.POINT, intensity = 1.5f),
            proceduralMotion = ProceduralMotionConfig(
                flickerEnabled = true, flickerMinIntensity = 0.5f, flickerMaxIntensity = 1.4f, flickerSpeed = 6f, flickerSeed = 7
            )
        )
        val doc = SceneDocument(
            nodes = listOf(mover, torch),
            timeline = TimelineState(
                fps = 30,
                totalFrames = 60,
                keyframes = listOf(
                    Keyframe(targetNodeId = "mover", frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3(0f, 0f, 0f), easing = EasingCurve.OVERSHOOT),
                    Keyframe(targetNodeId = "mover", frame = 30, property = KeyframeProperty.POSITION, vec3Value = Vec3(10f, 0f, 0f), easing = EasingCurve.OVERSHOOT)
                )
            )
        )

        val evalAt20 = AnimationEvaluator.evaluate(doc, 20f)
        val evalAt20Repeat = AnimationEvaluator.evaluate(doc, 20f)
        val moverState = evalAt20.nodeStates["mover"]!!
        assertTrue("Overshoot easing at F20 should exceed 10.0m, got ${moverState.transform.position.x}", moverState.transform.position.x > 10.0f)
        // Spin at t = 20/30 s = 0.6667s -> 90 deg/s * 0.6667 = 60 deg on Y
        assertEquals(60f, moverState.transform.rotation.y, 0.2f)
        // Deterministic repeat check
        assertEquals(moverState.transform.rotation.z, evalAt20Repeat.nodeStates["mover"]!!.transform.rotation.z, 1e-5f)

        val torchMult = evalAt20.nodeStates["torch"]!!.lightIntensityMultiplier
        assertTrue("Flicker multiplier $torchMult must be within [0.5, 1.4]", torchMult in 0.5f..1.4f)
        assertEquals(torchMult, evalAt20Repeat.nodeStates["torch"]!!.lightIntensityMultiplier, 1e-6f)
    }

    @Test
    fun sceneSerializerRoundTripsPhase2FieldsAndLoadsLegacyProjectsSafely() {
        val cfg = LandscapeConfig(preset = LandscapePreset.VOLCANO, noiseType = LandscapeNoiseType.ROCK, size = 30f, heightScale = 9f, seed = 77)
        val terrainNode = SceneNode(
            id = "terr1",
            name = "Volcano",
            nodeType = NodeType.MESH,
            mesh = ProceduralLandscapeEngine.generateLandscapeMesh(cfg),
            landscapeConfig = cfg,
            proceduralMotion = ProceduralMotionConfig(swayEnabled = true, swayAxis = "X", swayAmplitudeDeg = 4f, swaySpeed = 2f)
        )
        val beamNode = SceneNode(
            id = "beam1",
            name = "SunBeam",
            nodeType = NodeType.MESH,
            mesh = ProceduralLandscapeEngine.generateLightBeamMesh(LightBeamData(length = 15f, radius = 3.2f)),
            lightBeam = LightBeamData(length = 15f, radius = 3.2f, color = 0xFFFFD580, intensity = 0.8f, softness = 2.0f),
            proceduralMotion = ProceduralMotionConfig(flickerEnabled = true, flickerMinIntensity = 0.7f, flickerMaxIntensity = 1.3f)
        )
        val particleNode = SceneNode(
            id = "part1",
            name = "Fireflies",
            nodeType = NodeType.MESH,
            ambientParticles = AmbientParticleData(preset = AmbientParticlePreset.FIREFLIES, count = 120, area = 16f, speed = 1.4f, seed = 19)
        )
        val cloudNode = SceneNode(
            id = "cloud1",
            name = "Cumulus",
            nodeType = NodeType.MESH,
            mesh = ProceduralLandscapeEngine.generateCloudClusterMesh(CloudClusterConfig(puffs = 12, scale = 5f)),
            cloudConfig = CloudClusterConfig(puffs = 12, scale = 5f, roughness = 0.6f, storminess = 0.35f, seed = 9)
        )
        val doc = SceneDocument(
            projectName = "Phase2RoundTrip",
            nodes = listOf(terrainNode, beamNode, particleNode, cloudNode),
            timeline = TimelineState(
                keyframes = listOf(
                    Keyframe(targetNodeId = "cloud1", frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3.ZERO, easing = EasingCurve.OVERSHOOT)
                )
            )
        )

        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json)

        val rTerr = restored.nodes.first { it.id == "terr1" }
        assertEquals(LandscapePreset.VOLCANO, rTerr.landscapeConfig?.preset)
        assertEquals(LandscapeNoiseType.ROCK, rTerr.landscapeConfig?.noiseType)
        assertTrue(rTerr.proceduralMotion.swayEnabled)
        assertEquals("X", rTerr.proceduralMotion.swayAxis)

        val rBeam = restored.nodes.first { it.id == "beam1" }
        assertNotNull(rBeam.lightBeam)
        assertEquals(15f, rBeam.lightBeam!!.length, 1e-4f)
        assertTrue(rBeam.proceduralMotion.flickerEnabled)

        val rPart = restored.nodes.first { it.id == "part1" }
        assertEquals(AmbientParticlePreset.FIREFLIES, rPart.ambientParticles?.preset)
        assertEquals(120, rPart.ambientParticles?.count)

        val rCloud = restored.nodes.first { it.id == "cloud1" }
        assertEquals(12, rCloud.cloudConfig?.puffs)

        val rKf = restored.timeline.keyframes.first()
        assertEquals(EasingCurve.OVERSHOOT, rKf.easing)

        // Legacy minimal JSON without any Phase 2 keys must still deserialize cleanly
        val legacyJson = """{"projectId":"legacy1","projectName":"OldScene","nodes":[{"id":"n1","name":"Cube","nodeType":"MESH"}]}"""
        val legacyDoc = SceneSerializer.deserializeScene(legacyJson)
        assertEquals("OldScene", legacyDoc.projectName)
        assertEquals(1, legacyDoc.nodes.size)
        assertFalse(legacyDoc.nodes.first().proceduralMotion.isAnyEnabled)
    }

    @Test
    fun dpy155CommandsAreIn4WaySyncAndExecuteEndToEnd() {
        assertEquals(205, DpyApiRegistry.allCommands.size)
        assertEquals(205, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        // Verify C++ pocketpy_jni.cpp binds all 161 ops with < 244 char signatures and ZERO []/{} defaults
        val cppFile = File(projectRoot(), "app/src/main/cpp/pocketpy_jni.cpp")
        assertTrue("pocketpy_jni.cpp must exist", cppFile.exists())
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(dpy,\s*"([^"]+)"\s*,\s*dpy_[a-zA-Z0-9_]+\)""")
        val boundOps = mutableSetOf<String>()
        for (m in bindRegex.findAll(cppText)) {
            val sig = m.groupValues[1]
            assertTrue("PocketPy signature exceeds 244 chars (${sig.length}): $sig", sig.length < 244)
            assertFalse("PocketPy signature must NEVER use [] default: $sig", sig.contains("=[]") || sig.contains("= []"))
            assertFalse("PocketPy signature must NEVER use {} default: $sig", sig.contains("={}") || sig.contains("= {}"))
            val opName = sig.substringBefore("(").trim()
            boundOps.add(opName)
        }
        assertEquals("C++ py_bind ops must match DpyApiRegistry 100%", DpyApiRegistry.allOps, boundOps)

        // Execute all 9 new Phase 2 commands end-to-end
        val script = """
            import dpy
            dpy.add_landscape(name='Himalaya', preset='ALPINE', noise='RIDGED', size=28.0, height=7.5, seed=42, sea_level=0.2, erosion=0.4)
            dpy.paint_terrain_biomes(name='Himalaya', snow_line=0.68, cliff_slope=0.65, sea_level=0.2)
            dpy.add_cloud_cluster(name='Monsoon_Cloud', puffs=12, scale=5.0, roughness=0.5, storminess=0.6, seed=9)
            dpy.add_light_beam(name='Sun_Ray', length=14.0, radius=3.0, color_hex='#FFE8B0', intensity=0.7, softness=1.8)
            dpy.add_particles(name='Forest_Fireflies', preset='FIREFLIES', count=150, area=15.0, speed=1.2, seed=17)
            dpy.keyframe('Monsoon_Cloud', frame=0, x=-4.0, y=6.0, z=-4.0)
            dpy.keyframe('Monsoon_Cloud', frame=60, x=4.0, y=6.0, z=-4.0)
            dpy.set_keyframe_easing(name='Monsoon_Cloud', frame=0, easing='OVERSHOOT')
            dpy.animate_sway(name='Monsoon_Cloud', axis='Z', amplitude_deg=5.0, speed=1.2, phase=0.5)
            dpy.animate_spin(name='Monsoon_Cloud', axis='Y', deg_per_sec=15.0)
            dpy.animate_flicker(light_name='Sun_Ray', min_intensity=0.7, max_intensity=1.3, speed=5.0, seed=4)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(projectName = "Phase2Test"), script)
        assertTrue("Expected Phase 2 script to succeed, got error: ${result.error}", result.ok)
        val sc = result.scene

        val terr = sc.nodes.firstOrNull { it.name == "Himalaya" }
        assertNotNull(terr)
        assertEquals(LandscapePreset.ALPINE, terr!!.landscapeConfig?.preset)
        assertEquals(0.68f, terr.landscapeConfig!!.snowLine, 1e-3f)

        val cloud = sc.nodes.firstOrNull { it.name == "Monsoon_Cloud" }
        assertNotNull(cloud)
        assertEquals(12, cloud!!.cloudConfig?.puffs)
        assertTrue(cloud.proceduralMotion.swayEnabled)
        assertTrue(cloud.proceduralMotion.spinEnabled)
        assertEquals(15f, cloud.proceduralMotion.spinDegPerSec, 1e-3f)

        val ray = sc.nodes.firstOrNull { it.name == "Sun_Ray" }
        assertNotNull(ray?.lightBeam)
        assertTrue(ray!!.proceduralMotion.flickerEnabled)
        assertEquals(1.3f, ray.proceduralMotion.flickerMaxIntensity, 1e-3f)

        val fireflies = sc.nodes.firstOrNull { it.name == "Forest_Fireflies" }
        assertEquals(AmbientParticlePreset.FIREFLIES, fireflies?.ambientParticles?.preset)
        assertEquals(150, fireflies?.ambientParticles?.count)

        val cloudKf0 = sc.timeline.keyframes.firstOrNull { it.targetNodeId == cloud.id && it.frame == 0 }
        assertEquals(EasingCurve.OVERSHOOT, cloudKf0?.easing)
    }
}
