package com.example

import com.example.data.SceneSerializer
import com.example.engine.gl.FrustumCuller
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.AmbientParticleSystem
import com.example.engine.model.LandscapeConfig
import com.example.engine.model.LandscapeNoiseType
import com.example.engine.model.LandscapePreset
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProceduralLandscapeEngine
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.TerrainScatterEngine
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.model.WeatherController
import com.example.engine.model.WeatherPreset
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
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
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3OpenWorldWeatherTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "src/main").exists()) cwd.parentFile ?: cwd else cwd
    }

    @Test
    fun heightmapGeneratesClamped3DTerrainMatchingGrayscalePeak() {
        val srcW = 32
        val srcH = 32
        val grayscale = FloatArray(srcW * srcH) { idx ->
            val x = idx % srcW
            val y = idx / srcW
            val nx = (x.toFloat() / (srcW - 1)) * 2f - 1f
            val ny = (y.toFloat() / (srcH - 1)) * 2f - 1f
            val dist = sqrt(nx * nx + ny * ny)
            (1f - dist).coerceIn(0f, 1f)
        }

        // Request gridSize = 128 (above MAX_GRID_SIZE = 64) -> must strictly clamp to 64
        val mesh = ProceduralLandscapeEngine.generateFromHeightmap(
            grayscaleGrid = grayscale,
            sourceWidth = srcW,
            sourceHeight = srcH,
            size = 24f,
            heightScale = 10f,
            gridSize = 128,
            seaLevel = 0.25f
        )

        val expectedVerts = (ProceduralLandscapeEngine.MAX_GRID_SIZE + 1) * (ProceduralLandscapeEngine.MAX_GRID_SIZE + 1)
        assertEquals("Heightmap grid must clamp to <= 64 (4225 vertices)", expectedVerts, mesh.vertexCount)
        assertTrue("Heightmap terrain must emit biome vertex colors", mesh.useVertexColors && mesh.colors.size == mesh.vertexCount * 3)

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until mesh.vertexCount) {
            val y = mesh.vertices[i * 3 + 1]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        assertTrue("Sea level clamp must hold (minY=$minY)", minY >= 0.249f)
        assertTrue("Center peak should approach heightScale=10m (maxY=$maxY)", maxY in 8.5f..10.05f)

        val terrainNode = SceneNode(
            id = "hm1",
            name = "HeightmapPeak",
            nodeType = NodeType.MESH,
            mesh = mesh
        )
        val centerSample = ProceduralLandscapeEngine.sampleTerrainSurface(terrainNode, 0f, 0f)
        val edgeSample = ProceduralLandscapeEngine.sampleTerrainSurface(terrainNode, 11.5f, 11.5f)
        assertTrue("Center must be in bounds", centerSample.inBounds)
        assertTrue("Edge must be in bounds", edgeSample.inBounds)
        assertTrue("Center height (${centerSample.heightY}) must greatly exceed corner (${edgeSample.heightY})", centerSample.heightY > edgeSample.heightY + 6f)
    }

    @Test
    fun valleySmoothAndRiverCarveDepressPathWhilePreservingHighPeaks() {
        val cfg = LandscapeConfig(
            preset = LandscapePreset.ALPINE,
            noiseType = LandscapeNoiseType.RIDGED,
            gridSize = 40,
            size = 28f,
            heightScale = 9f,
            seed = 17,
            seaLevel = 0f,
            erosion = 0.2f
        )
        val original = ProceduralLandscapeEngine.generateLandscapeMesh(cfg)
        val carved = ProceduralLandscapeEngine.carveTerrainPath(
            mesh = original,
            width = 3.6f,
            depth = 1.8f,
            valleySmooth = 0.65f,
            seed = 7,
            snowLine = cfg.snowLine,
            cliffSlope = cfg.cliffSlope,
            seaLevel = -2.0f,
            preset = cfg.preset
        )

        assertEquals(original.vertexCount, carved.vertexCount)

        var origMaxY = Float.NEGATIVE_INFINITY
        var carvedMaxY = Float.NEGATIVE_INFINITY
        var origMinY = Float.POSITIVE_INFINITY
        var carvedMinY = Float.POSITIVE_INFINITY
        var loweredCount = 0
        for (i in 0 until original.vertexCount) {
            val oy = original.vertices[i * 3 + 1]
            val cy = carved.vertices[i * 3 + 1]
            if (oy > origMaxY) origMaxY = oy
            if (cy > carvedMaxY) carvedMaxY = cy
            if (oy < origMinY) origMinY = oy
            if (cy < carvedMinY) carvedMinY = cy
            if (cy < oy - 0.15f) loweredCount++
        }

        assertTrue("Carving must meaningfully depress vertices along the channel (lowered=$loweredCount)", loweredCount >= 25)
        assertTrue("Carved channel minY ($carvedMinY) must drop below original minY ($origMinY)", carvedMinY < origMinY - 0.3f)
        assertTrue("High alpine peaks must remain tall (origMax=$origMaxY, carvedMax=$carvedMaxY)", carvedMaxY >= origMaxY * 0.72f)
    }

    @Test
    fun scatterOnTerrainRespectsHeightSlopeDeterminismCapAndLinkedInstancing() {
        val cfg = LandscapeConfig(
            preset = LandscapePreset.ALPINE,
            noiseType = LandscapeNoiseType.BILLOW,
            gridSize = 40,
            size = 32f,
            heightScale = 8f,
            seed = 33,
            seaLevel = 0f
        )
        val terrainMesh = ProceduralLandscapeEngine.generateLandscapeMesh(cfg)
        val terrainNode = SceneNode(
            id = "terr_scatter",
            name = "AlpineTerrain",
            nodeType = NodeType.MESH,
            mesh = terrainMesh,
            landscapeConfig = cfg
        )
        val treeSource = SceneNode(
            id = "tree_src",
            name = "PineTree",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube()
        )

        // 1. Test height/slope filtering + determinism + Linked GPU Instancing
        val scatterCfg = TerrainScatterEngine.ScatterConfig(
            count = 55,
            minHeight = 0.08f,
            maxHeight = 0.65f,
            maxSlopeDeg = 32f,
            minScale = 0.8f,
            maxScale = 1.3f,
            alignToNormal = true,
            seed = 101,
            layerName = "Scatter",
            cullDistance = 42f
        )
        val resA = TerrainScatterEngine.scatterOnTerrain(terrainNode, treeSource, scatterCfg)
        val resB = TerrainScatterEngine.scatterOnTerrain(terrainNode, treeSource, scatterCfg)

        assertTrue("Expected scattered copies on alpine terrain, got ${resA.scatteredNodes.size}", resA.scatteredNodes.size >= 15)
        assertEquals("Deterministic seed must produce exact same count", resA.scatteredNodes.size, resB.scatteredNodes.size)
        assertNotNull("Source node must receive a sharedMeshId for GPU instancing", resA.updatedSourceNode.sharedMeshId)

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until terrainMesh.vertexCount) {
            val y = terrainMesh.vertices[i * 3 + 1]
            if (y < minY) minY = y
            if (y > maxY) maxY = y
        }
        val spanY = (maxY - minY).coerceAtLeast(1e-4f)

        for (i in resA.scatteredNodes.indices) {
            val a = resA.scatteredNodes[i]
            val b = resB.scatteredNodes[i]
            assertEquals("Linked GPU instancing sharedMeshId must match source", resA.updatedSourceNode.sharedMeshId, a.sharedMeshId)
            assertEquals("Scatter layer must match config", "Scatter", a.layerName)
            assertEquals("Cull distance must propagate", 42f, a.cullDistance, 1e-4f)
            assertEquals("Deterministic X mismatch at #$i", a.transform.position.x, b.transform.position.x, 1e-5f)
            assertEquals("Deterministic Y mismatch at #$i", a.transform.position.y, b.transform.position.y, 1e-5f)
            assertEquals("Deterministic Z mismatch at #$i", a.transform.position.z, b.transform.position.z, 1e-5f)
            assertEquals("Deterministic rotation mismatch at #$i", a.transform.rotation.y, b.transform.rotation.y, 1e-5f)

            val sample = ProceduralLandscapeEngine.sampleTerrainSurface(terrainNode, a.transform.position.x, a.transform.position.z)
            assertTrue("Scattered prop #$i slope (${sample.slopeDeg}) must be <= maxSlopeDeg (32°)", sample.slopeDeg <= 32.1f)
            val normH = (sample.heightY - minY) / spanY
            assertTrue("Scattered prop #$i normH ($normH) must lie inside [0.08, 0.65]", normH in 0.075f..0.655f)
        }

        // 2. Test strict <= 300 cap on a flat roomy terrain when count = 500
        val flatMesh = ProceduralLandscapeEngine.generateLandscapeMesh(
            LandscapeConfig(preset = LandscapePreset.DUNES, gridSize = 24, size = 60f, heightScale = 0.5f, seed = 3)
        )
        val flatTerrain = SceneNode(id = "flat", name = "Plains", nodeType = NodeType.MESH, mesh = flatMesh)
        val capped = TerrainScatterEngine.scatterOnTerrain(
            terrainNode = flatTerrain,
            sourceNode = treeSource,
            config = TerrainScatterEngine.ScatterConfig(count = 500, minHeight = 0f, maxHeight = 1f, maxSlopeDeg = 85f, seed = 9)
        )
        assertTrue(
            "Scatter count must strictly cap at <= ${TerrainScatterEngine.MAX_SCATTER_COUNT} (got ${capped.scatteredNodes.size})",
            capped.scatteredNodes.size <= TerrainScatterEngine.MAX_SCATTER_COUNT
        )
        assertTrue("Expected substantial scatter on open plains (got ${capped.scatteredNodes.size})", capped.scatteredNodes.size >= 150)
    }

    @Test
    fun snapToTerrainAndTerrainFollowMotionHugTransformedSlopeAccurately() {
        // Sloped plane heightmap: rises linearly along +X from 0 to 6m across 20m width
        val w = 16
        val h = 16
        val ramp = FloatArray(w * h) { idx ->
            val x = idx % w
            x.toFloat() / (w - 1).toFloat()
        }
        val rampMesh = ProceduralLandscapeEngine.generateFromHeightmap(
            grayscaleGrid = ramp,
            sourceWidth = w,
            sourceHeight = h,
            size = 20f,
            heightScale = 6f,
            gridSize = 24
        )
        val terrain = SceneNode(
            id = "ramp",
            name = "HillRamp",
            nodeType = NodeType.MESH,
            mesh = rampMesh,
            transform = Transform3D(position = Vec3(0f, 1.5f, 0f))
        )
        val cube = SceneNode(
            id = "car",
            name = "Jeep",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(), // local Y in [-0.5, +0.5]
            transform = Transform3D(position = Vec3(0f, 12f, 0f), scale = Vec3(1f, 2f, 1f))
        )

        // At x=0, local ramp height is ~3.0m + terrain offset 1.5m = ~4.5m; cube bottom offset = -0.5 * scaleY(2) = -1.0 -> center Y should be ~5.5m
        val snapped = TerrainScatterEngine.snapNodeToTerrain(cube, terrain, alignSlope = true)
        val sampleCenter = ProceduralLandscapeEngine.sampleTerrainSurface(terrain, 0f, 0f)
        assertEquals("Snapped Y must sit bottom flush on terrain", sampleCenter.heightY + 1.0f, snapped.transform.position.y, 0.08f)
        assertTrue("Align slope on tilted ramp must produce non-zero tilt", abs(snapped.transform.rotation.x) + abs(snapped.transform.rotation.z) > 10f)

        // Terrain-follow path keyframes from x=-8 to x=+8 should climb steadily matching surface height
        val kfs = TerrainScatterEngine.buildTerrainFollowKeyframes(
            node = cube,
            terrainNode = terrain,
            startX = -8f,
            startZ = 0f,
            endX = 8f,
            endZ = 0f,
            startFrame = 0,
            endFrame = 60,
            alignSlope = true
        )
        val posKfs = kfs.filter { it.property == com.example.engine.model.KeyframeProperty.POSITION }
        assertTrue("Expected at least 7 sampled path keyframes", posKfs.size >= 7)
        assertTrue(
            "Terrain-follow path must climb upward along ramp (${posKfs.first().vec3Value.y} -> ${posKfs.last().vec3Value.y})",
            posKfs.last().vec3Value.y > posKfs.first().vec3Value.y + 4.0f
        )
        for (kf in posKfs) {
            val s = ProceduralLandscapeEngine.sampleTerrainSurface(terrain, kf.vec3Value.x, kf.vec3Value.z)
            assertEquals("Keyframe Y at frame ${kf.frame} must hug terrain", s.heightY + 1.0f, kf.vec3Value.y, 0.08f)
        }
    }

    @Test
    fun distanceCullerSkipsDistantNodesAndRespectsDisabledZero() {
        val culler = FrustumCuller()
        // Distance = 50m, radius = 2m, cullDistance = 30m -> 50 > 32 -> culled (false)
        assertFalse(culler.isWithinDistance(50f, 0f, 0f, 2f, 0f, 0f, 0f, 30f))
        // Distance = 20m, radius = 2m, cullDistance = 30m -> 20 <= 32 -> visible (true)
        assertTrue(culler.isWithinDistance(20f, 0f, 0f, 2f, 0f, 0f, 0f, 30f))
        // Boundary with radius: distance = 31.5m, radius = 2m, cullDistance = 30m -> 31.5 <= 32 -> visible (true)
        assertTrue(culler.isWithinDistance(31.5f, 0f, 0f, 2f, 0f, 0f, 0f, 30f))
        // Disabled (cullDistance == 0f) -> ALWAYS visible even at 900m
        assertTrue(culler.isWithinDistance(900f, 0f, 0f, 1f, 0f, 0f, 0f, 0f))
    }

    @Test
    fun dynamicWeatherPresetsSyncAtomicallyWithoutDuplicatesAndPreserveGreenScreen() {
        val terrain = SceneNode(
            id = "t1",
            name = "Valley_Terrain",
            nodeType = NodeType.MESH,
            mesh = ProceduralLandscapeEngine.generateLandscapeMesh(LandscapeConfig(gridSize = 16)),
            landscapeConfig = LandscapeConfig(gridSize = 16)
        )
        var doc = SceneDocument(projectName = "WeatherTest", nodes = listOf(terrain))

        // Switch across all 6 weather presets -> verify no duplicate Weather emitters ever pile up
        for (preset in WeatherPreset.entries) {
            doc = WeatherController.applyWeatherPreset(doc, preset, intensity = 0.85f)
            assertEquals(preset.name, doc.skyConfig.activeWeatherPreset)
            assertEquals(0.85f, doc.skyConfig.weatherIntensity, 1e-4f)

            val weatherEmitters = doc.nodes.filter {
                it.layerName.equals(WeatherPreset.WEATHER_LAYER_NAME, ignoreCase = true) && it.ambientParticles != null
            }
            if (preset.particlePreset == null) {
                assertEquals("CLEAR_SUNNY should have 0 Weather emitters", 0, weatherEmitters.size)
            } else {
                assertEquals("${preset.name} must have exactly 1 Weather emitter", 1, weatherEmitters.size)
                assertEquals(preset.particlePreset, weatherEmitters.first().ambientParticles?.preset)
            }
        }

        // Monsoon Storm must make terrain visibly wet and raise height fog + rain particles
        val stormDoc = WeatherController.applyWeatherPreset(doc, WeatherPreset.MONSOON_STORM, intensity = 0.9f)
        val wetTerrain = stormDoc.nodes.first { it.id == "t1" }
        assertTrue("Monsoon Storm must wet terrain (${wetTerrain.material.wetness})", wetTerrain.material.wetness > 0.65f)
        assertTrue("Monsoon Storm must enable height fog", stormDoc.skyConfig.heightFogDensity > 0.4f)
        val stormEmitters = stormDoc.nodes.filter { it.layerName == WeatherPreset.WEATHER_LAYER_NAME && it.ambientParticles != null }
        assertEquals(1, stormEmitters.size)
        assertEquals(AmbientParticlePreset.RAIN, stormEmitters.first().ambientParticles?.preset)

        // Green Screen Purity Guardrail: #00FF00 mode must NEVER inject fog, heightFog, clouds, or bloom
        val greenBase = doc.copy(skyConfig = SkyEnvironmentConfig(greenScreenEnabled = true))
        val greenStorm = WeatherController.applyWeatherPreset(greenBase, WeatherPreset.MONSOON_STORM, intensity = 1.0f)
        assertTrue(greenStorm.skyConfig.greenScreenEnabled)
        assertFalse(greenStorm.skyConfig.fogEnabled)
        assertEquals(0f, greenStorm.skyConfig.fogOpacity, 1e-6f)
        assertEquals(0f, greenStorm.skyConfig.heightFogDensity, 1e-6f)
        assertEquals(0f, greenStorm.skyConfig.cloudDensity, 1e-6f)
        assertEquals(0f, greenStorm.skyConfig.bloomIntensity, 1e-6f)

        // Birds flock ambient particle preset deterministic & capped <= 250
        val birdsData = AmbientParticleData(preset = AmbientParticlePreset.BIRDS, count = 400, area = 24f, speed = 1.3f, seed = 11)
        val m1 = FloatArray(AmbientParticleSystem.MAX_AMBIENT_PARTICLES * 16)
        val m2 = FloatArray(AmbientParticleSystem.MAX_AMBIENT_PARTICLES * 16)
        val c1 = AmbientParticleSystem.evaluateParticles(birdsData, 3.2f, m1)
        val c2 = AmbientParticleSystem.evaluateParticles(birdsData, 3.2f, m2)
        assertEquals(AmbientParticleSystem.MAX_AMBIENT_PARTICLES, c1)
        assertEquals(c1, c2)
        for (i in 0 until c1 * 16) {
            assertEquals("Birds particle matrix must be deterministic", m1[i], m2[i], 1e-6f)
        }
        val birdMesh = AmbientParticleSystem.createParticleMesh(AmbientParticlePreset.BIRDS)
        assertTrue("Birds V-wing silhouette should be lightweight", birdMesh.triangleCount in 2..8)
    }

    @Test
    fun sceneSerializerRoundTripsPhase3FieldsAndLoadsLegacyProjects() {
        val cfg = LandscapeConfig(
            preset = LandscapePreset.ALPINE,
            heightmapPath = "/data/user/0/heightmaps/test_hm.png",
            valleySmooth = 0.55f,
            pathWidth = 4.2f,
            pathDepth = 1.6f,
            pathSeed = 19
        )
        val node = SceneNode(
            id = "p3_node",
            name = "Valley",
            nodeType = NodeType.MESH,
            mesh = ProceduralLandscapeEngine.generateLandscapeMesh(cfg.copy(gridSize = 16)),
            landscapeConfig = cfg,
            cullDistance = 48.5f
        )
        val doc = SceneDocument(
            projectName = "Phase3RoundTrip",
            nodes = listOf(node),
            skyConfig = SkyEnvironmentConfig(
                activeWeatherPreset = WeatherPreset.MISTY_DAWN.name,
                weatherIntensity = 0.82f
            )
        )
        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json)

        assertEquals(WeatherPreset.MISTY_DAWN.name, restored.skyConfig.activeWeatherPreset)
        assertEquals(0.82f, restored.skyConfig.weatherIntensity, 1e-4f)
        val rNode = restored.nodes.first { it.id == "p3_node" }
        assertEquals(48.5f, rNode.cullDistance, 1e-4f)
        val rCfg = rNode.landscapeConfig
        assertNotNull(rCfg)
        assertEquals("/data/user/0/heightmaps/test_hm.png", rCfg!!.heightmapPath)
        assertEquals(0.55f, rCfg.valleySmooth, 1e-4f)
        assertEquals(4.2f, rCfg.pathWidth, 1e-4f)
        assertEquals(1.6f, rCfg.pathDepth, 1e-4f)
        assertEquals(19, rCfg.pathSeed)

        // Legacy JSON missing all Phase 3 keys must deserialize with safe defaults
        val legacyJson = """{"projectId":"old","projectName":"Legacy","nodes":[{"id":"n1","name":"Box","nodeType":"MESH"}]}"""
        val legacy = SceneSerializer.deserializeScene(legacyJson)
        assertEquals(0f, legacy.nodes.first().cullDistance, 1e-6f)
        assertEquals(null, legacy.skyConfig.activeWeatherPreset)
    }

    @Test
    fun dpy138CommandsAre4WaySyncedExecutePhase3EndToEndAndUiIsHygieneClean() {
        // 1. Strict 4-way sync at 138 unique ops (132 baseline + 6 new Phase 3 ops; snap_to_terrain upgraded in-place)
        assertEquals(138, DpyApiRegistry.allCommands.size)
        assertEquals(138, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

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
            boundOps.add(sig.substringBefore("(").trim())
        }
        assertEquals("C++ py_bind ops must match DpyApiRegistry 100%", DpyApiRegistry.allOps, boundOps)

        // 2. End-to-end execution of Phase 3 dpy commands
        val script = """
            import dpy
            dpy.add_landscape(name='OpenValley', preset='ALPINE', noise='BILLOW', size=30.0, height=7.0, seed=12)
            dpy.carve_terrain_path(terrain_name='OpenValley', width=3.2, depth=1.5, valley_smooth=0.5, seed=9)
            dpy.add_tree(name='PineMaster', x=0.0, y=0.0, z=0.0)
            dpy.scatter_on_terrain(terrain_name='OpenValley', source_name='PineMaster', count=24, min_height=0.05, max_height=0.75, max_slope_deg=38.0, min_scale=0.8, max_scale=1.2, align_normal=True, seed=5, layer_name='Scatter')
            dpy.set_cull_distance(name='PineMaster', distance=45.0)
            dpy.set_weather_preset(preset='MONSOON_STORM', intensity=0.85)
            dpy.add_particles(name='SkyFlock', preset='BIRDS', count=40, area=22.0, speed=1.2, seed=8)
            dpy.add_primitive('cube', name='Rover', x=-4.0, y=9.0, z=0.0)
            dpy.snap_to_terrain(name='Rover', terrain_name='OpenValley', align_slope=True)
            dpy.animate_terrain_follow(name='Rover', terrain_name='OpenValley', start_x=-8.0, start_z=-2.0, end_x=8.0, end_z=2.0, start_frame=0, end_frame=60, align_slope=True)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(projectName = "Phase3Script"), script)
        assertTrue("Phase 3 script must succeed, got: ${result.error}", result.ok)
        val sc = result.scene

        val valley = sc.nodes.firstOrNull { it.name == "OpenValley" }
        assertNotNull(valley)
        val valleyCfg = valley!!.landscapeConfig
        assertNotNull(valleyCfg)
        assertEquals(0.5f, valleyCfg!!.valleySmooth, 1e-3f)
        assertEquals(3.2f, valleyCfg.pathWidth, 1e-3f)

        val pineMaster = sc.nodes.firstOrNull { it.name == "PineMaster" }
        assertNotNull(pineMaster)
        assertEquals(45f, pineMaster!!.cullDistance, 1e-3f)
        assertNotNull(pineMaster.sharedMeshId)

        val scatteredPines = sc.nodes.filter { it.layerName == "Scatter" && it.sharedMeshId == pineMaster.sharedMeshId }
        assertTrue("Expected scattered linked pines, got ${scatteredPines.size}", scatteredPines.size >= 8)

        assertEquals(WeatherPreset.MONSOON_STORM.name, sc.skyConfig.activeWeatherPreset)
        assertTrue("Weather emitter must exist in Weather layer", sc.nodes.any { it.layerName == "Weather" && it.ambientParticles?.preset == AmbientParticlePreset.RAIN })
        assertTrue("Birds flock emitter must exist", sc.nodes.any { it.name == "SkyFlock" && it.ambientParticles?.preset == AmbientParticlePreset.BIRDS })

        val rover = sc.nodes.firstOrNull { it.name == "Rover" }
        assertNotNull(rover)
        val roverKfs = sc.timeline.keyframes.filter { it.targetNodeId == rover!!.id }
        assertTrue("Terrain-follow must create position+rotation keyframes (got ${roverKfs.size})", roverKfs.size >= 14)

        // 3. UI Hygiene Check: zero forbidden brands in any user-facing string literals across Phase 2/3 UI
        val checkedUiFiles = listOf(
            File(projectRoot(), "app/src/main/java/com/example/ui/screens/Phase2InspectorCards.kt"),
            File(projectRoot(), "app/src/main/java/com/example/ui/screens/InspectorPanel.kt"),
            File(projectRoot(), "app/src/main/java/com/example/ui/screens/EditorScreen.kt")
        )
        val quotedStringRegex = Regex("\"([^\"\\\\]*(?:\\\\.[^\"\\\\]*)*)\"")
        val forbiddenBrands = listOf("Gaea", "Unreal", "Blender", "Prisma3D", "Pixar", "Unity")
        for (file in checkedUiFiles) {
            val content = file.readText()
            for (match in quotedStringRegex.findAll(content)) {
                val literal = match.groupValues[1]
                for (brand in forbiddenBrands) {
                    assertFalse(
                        "Forbidden brand '$brand' found in UI string \"$literal\" of ${file.name}",
                        literal.contains(brand, ignoreCase = true)
                    )
                }
            }
        }
    }
}
