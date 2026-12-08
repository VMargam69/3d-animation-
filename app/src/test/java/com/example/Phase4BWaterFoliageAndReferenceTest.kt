package com.example

import com.example.data.SceneSerializer
import com.example.engine.model.CullMode
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SurfaceFoliageEngine
import com.example.engine.model.SurfaceScatterMode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.viewmodel.ReferencePinMode
import com.example.viewmodel.StudioUiState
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
class Phase4BWaterFoliageAndReferenceTest {

    private fun projectRoot(): File {
        val cwd = File(".").canonicalFile
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    @Test
    fun animatedWaterLakeCreationAndSerializationRoundTrip() {
        val lake = SurfaceFoliageEngine.createWaterLakeNode(
            name = "Emerald_Lake",
            width = 24f,
            length = 18f,
            y = -0.35f,
            waveSpeed = 1.6f,
            waveHeight = 0.14f,
            deepColorHex = "#0B3D52",
            shallowColorHex = "#34B3C4"
        )
        assertTrue(lake.isWaterSurface)
        assertFalse("Water lake must not cast hard shadows", lake.castShadow)
        assertEquals(CullMode.NONE, lake.material.cullMode)
        assertEquals(1.6f, lake.waterWaveSpeed, 1e-4f)
        assertEquals(0.14f, lake.waterWaveHeight, 1e-4f)
        assertEquals(-0.35f, lake.transform.position.y, 1e-4f)
        val lakeMesh = lake.mesh
        assertNotNull(lakeMesh)
        assertTrue("Water lake must be a subdivided plane for vertex waves", lakeMesh!!.vertexCount >= 25 * 25)
        assertTrue("Water lake must have >= 1152 triangles", lakeMesh.triangleCount >= 1152)

        val scene = SceneDocument(nodes = listOf(lake))
        val json = SceneSerializer.serializeScene(scene)
        val restored = SceneSerializer.deserializeScene(json)
        val restoredLake = restored.nodes.first()
        assertTrue(restoredLake.isWaterSurface)
        assertEquals(1.6f, restoredLake.waterWaveSpeed, 1e-4f)
        assertEquals(0.14f, restoredLake.waterWaveHeight, 1e-4f)
        assertEquals(lake.waterDeepColor, restoredLake.waterDeepColor)
        assertEquals(lake.waterShallowColor, restoredLake.waterShallowColor)

        // Legacy JSON without Phase 4B fields must deserialize safely with defaults
        val legacyJson = """{"id":"legacy","name":"Legacy","nodes":[{"id":"n1","name":"Box","nodeType":"MESH"}]}"""
        val legacyScene = SceneSerializer.deserializeScene(legacyJson)
        assertFalse(legacyScene.nodes.first().isWaterSurface)
        assertEquals(1.0f, legacyScene.nodes.first().waterWaveSpeed, 1e-4f)
        assertEquals(0.08f, legacyScene.nodes.first().waterWaveHeight, 1e-4f)
        assertEquals(0f, legacyScene.skyConfig.vignetteStrength, 1e-4f)
    }

    @Test
    fun surfaceFoliageScatterFiltersNormalsDeterministicallyAndEnforces250Cap() {
        val cliff = SceneNode(
            name = "CliffBlock",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            transform = Transform3D(position = Vec3(0f, 1.0f, 0f), scale = Vec3(2f, 2f, 2f)),
            mesh = PrimitiveMeshFactory.createCube()
        )
        val mossProp = SceneNode(
            name = "MossClump",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.SPHERE,
            mesh = PrimitiveMeshFactory.createSphere(0.5f)
        )

        // 1. TOP_MOSS must place every instance on the top face (world Y ~= 2.0 + 0.006 offset)
        val topA = SurfaceFoliageEngine.scatterOnMesh(
            targetNode = cliff,
            sourcePropNode = mossProp,
            count = 30,
            mode = SurfaceScatterMode.TOP_MOSS,
            minScale = 0.5f,
            maxScale = 1.1f,
            seed = 77
        )
        val topB = SurfaceFoliageEngine.scatterOnMesh(
            targetNode = cliff,
            sourcePropNode = mossProp,
            count = 30,
            mode = SurfaceScatterMode.TOP_MOSS,
            minScale = 0.5f,
            maxScale = 1.1f,
            seed = 77
        )
        assertEquals(30, topA.size)
        for (i in topA.indices) {
            assertEquals("Deterministic X for same seed", topA[i].transform.position.x, topB[i].transform.position.x, 1e-5f)
            assertEquals("Deterministic Y for same seed", topA[i].transform.position.y, topB[i].transform.position.y, 1e-5f)
            assertEquals("Deterministic Z for same seed", topA[i].transform.position.z, topB[i].transform.position.z, 1e-5f)
            assertTrue("TOP_MOSS must land on top face (~2.0m), got ${topA[i].transform.position.y}", topA[i].transform.position.y > 1.95f)
            assertEquals("Foliage_CliffBlock", topA[i].layerName)
            assertEquals(mossProp.id, topA[i].sharedMeshId)
            assertFalse(topA[i].castShadow)
        }

        // 2. SIDE_VINES must land strictly on vertical side faces (world Y in [0..2], |x|~=1 or |z|~=1)
        val sides = SurfaceFoliageEngine.scatterOnMesh(
            targetNode = cliff,
            sourcePropNode = mossProp,
            count = 40,
            mode = SurfaceScatterMode.SIDE_VINES,
            seed = 99
        )
        assertEquals(40, sides.size)
        for (n in sides) {
            val p = n.transform.position
            assertTrue("SIDE_VINES must stay within side wall height", p.y in -0.05f..2.05f)
            assertTrue(
                "SIDE_VINES must sit on an outer vertical wall (|x|~1 or |z|~1), got $p",
                abs(p.x) > 0.95f || abs(p.z) > 0.95f
            )
        }

        // 3. Hard 60 FPS cap <= 250 instances even if caller requests 999
        val capped = SurfaceFoliageEngine.scatterOnMesh(
            targetNode = cliff,
            sourcePropNode = mossProp,
            count = 999,
            mode = SurfaceScatterMode.ALL,
            seed = 12
        )
        assertEquals(SurfaceFoliageEngine.MAX_SURFACE_SCATTER, capped.size)
    }

    @Test
    fun hangingVinesGenerateSingleBatchedGreenGradientMeshCappedAt250() {
        val tower = SceneNode(
            name = "AncientWall",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            transform = Transform3D(position = Vec3(0f, 3f, 0f), scale = Vec3(3f, 6f, 2f)),
            mesh = PrimitiveMeshFactory.createCube()
        )
        val vines = SurfaceFoliageEngine.addHangingVines(
            targetNode = tower,
            count = 500, // should clamp to 250
            minLength = 0.8f,
            maxLength = 2.4f,
            seed = 17
        )
        assertEquals("AncientWall_Vines", vines.name)
        assertEquals("Foliage_AncientWall", vines.layerName)
        assertFalse("Hanging vines must disable shadows for 60 FPS", vines.castShadow)
        assertEquals(CullMode.NONE, vines.material.cullMode)
        assertTrue("Hanging vines should have subtle wind sway", vines.proceduralMotion.swayEnabled)

        val mesh = vines.mesh!!
        assertTrue("Hanging vines must use lush green vertex colors", mesh.useVertexColors)
        assertTrue("Mesh must be non-empty", mesh.vertexCount > 0 && mesh.triangleCount > 0)
        // 250 strands x 2 crossed blades x 7 rows x 2 verts = 7000 vertices max
        assertEquals(SurfaceFoliageEngine.MAX_HANGING_VINES * 2 * 7 * 2, mesh.vertexCount)

        // Verify vertex colors are green-dominant (G > R and G > B)
        for (i in 0 until mesh.vertexCount step 17) {
            val r = mesh.colors[i * 3]
            val g = mesh.colors[i * 3 + 1]
            val b = mesh.colors[i * 3 + 2]
            assertTrue("Vine vertex color must be lush green (R=$r, G=$g, B=$b)", g > r && g > b)
        }
    }

    @Test
    fun setRealHeightScalesWorldBoundsAccuratelyAndGuardsFlatMeshes() {
        val box = SceneNode(
            name = "HeroProp",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            transform = Transform3D(scale = Vec3(0.5f, 0.5f, 0.5f)),
            mesh = PrimitiveMeshFactory.createCube()
        )
        val matchedHuman = SurfaceFoliageEngine.setRealHeight(box, 1.75f)
        assertEquals(1.75f, SurfaceFoliageEngine.measureWorldHeightMeters(matchedHuman), 0.005f)

        val matchedTower = SurfaceFoliageEngine.setRealHeight(matchedHuman, 12.0f)
        assertEquals(12.0f, SurfaceFoliageEngine.measureWorldHeightMeters(matchedTower), 0.005f)
        // Uniform scale preserved
        assertEquals(matchedTower.transform.scale.x, matchedTower.transform.scale.y, 1e-4f)
        assertEquals(matchedTower.transform.scale.y, matchedTower.transform.scale.z, 1e-4f)

        // Flat zero-height horizontal plane MUST NOT explode to NaN/Infinity
        val flatPlane = SceneNode(
            name = "FlatQuad",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.PLANE,
            mesh = MeshData(
                vertices = floatArrayOf(-1f, 0f, -1f, 1f, 0f, -1f, 1f, 0f, 1f),
                normals = floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f),
                uvs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f),
                indices = intArrayOf(0, 1, 2)
            )
        )
        val guarded = SurfaceFoliageEngine.setRealHeight(flatPlane, 3.0f)
        assertEquals(flatPlane.transform.scale, guarded.transform.scale)
        assertTrue(guarded.transform.scale.x.isFinite() && guarded.transform.scale.y.isFinite())
    }

    @Test
    fun cinematicVignetteClampsSerializesAndStrictlyBypassesGreenScreen() {
        val cfg = SkyEnvironmentConfig(vignetteStrength = 0.65f, greenScreenEnabled = false)
        assertEquals(0.65f, cfg.effectiveVignetteStrength(), 1e-4f)

        val greenCfg = cfg.copy(greenScreenEnabled = true)
        assertEquals(
            "Cinematic Vignette MUST strictly bypass #00FF00 Green Screen mode",
            0f,
            greenCfg.effectiveVignetteStrength(),
            1e-6f
        )

        val scene = SceneDocument(skyConfig = cfg)
        val roundTripped = SceneSerializer.deserializeScene(SceneSerializer.serializeScene(scene))
        assertEquals(0.65f, roundTripped.skyConfig.vignetteStrength, 1e-4f)
    }

    @Test
    fun referenceImagePinIsStrictlyExcludedFromVideoExporterAndSceneSerializer() {
        val uiState = StudioUiState(
            referenceImagePath = "/tmp/concept_ref.jpg",
            referenceImageVisible = true,
            referenceImageMode = ReferencePinMode.FULL_GHOST,
            referenceImageOpacity = 0.45f
        )
        assertEquals("/tmp/concept_ref.jpg", uiState.referenceImagePath)
        assertEquals(ReferencePinMode.FULL_GHOST, uiState.referenceImageMode)

        val root = projectRoot()
        val exporterFile = File(root, "app/src/main/java/com/example/engine/io/VideoExporter.kt")
        assertTrue("VideoExporter.kt must exist", exporterFile.exists())
        val exporterText = exporterFile.readText()
        assertFalse(
            "VideoExporter must NEVER reference or bake referenceImagePath into MP4",
            exporterText.contains("referenceImage")
        )

        val serializerFile = File(root, "app/src/main/java/com/example/data/SceneSerializer.kt")
        assertTrue("SceneSerializer.kt must exist", serializerFile.exists())
        assertFalse(
            "SceneSerializer must keep Viewport Reference Image Pin out of scene geometry",
            serializerFile.readText().contains("referenceImage")
        )
    }

    @Test
    fun dpy155CommandsAre4WaySyncedExecutePhase4BEndToEndAndPassUiHygieneAudit() {
        // 1. Strict 4-way sync at 170 unique ops (161 Phase 4D baseline + 9 new Phase 5 ops)
        assertEquals(170, DpyApiRegistry.allCommands.size)
        assertEquals(170, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val root = projectRoot()
        val cppFile = File(root, "app/src/main/cpp/pocketpy_jni.cpp")
        assertTrue("pocketpy_jni.cpp must exist", cppFile.exists())
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,\s*dpy_[a-zA-Z0-9_]+\s*\);""")
        val boundOps = mutableSetOf<String>()
        bindRegex.findAll(cppText).forEach { m ->
            val sig = m.groupValues[1]
            assertTrue("PocketPy signature must be < 244 chars: $sig", sig.length < 244)
            assertFalse("PocketPy signature must NEVER contain [] default: $sig", sig.contains("=[]"))
            assertFalse("PocketPy signature must NEVER contain {} default: $sig", sig.contains("={}"))
            boundOps += sig.substringBefore("(").trim()
        }
        assertEquals("C++ pocketpy_jni.cpp must match DpyApiRegistry.allOps 1:1 (161 ops)", DpyApiRegistry.allOps, boundOps)

        // 2. End-to-end Phase 4B Python script execution (all 5 new commands)
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_primitive(kind='cube', name='CliffRock', x=0.0, y=1.5, z=0.0, sx=3.0, sy=3.0, sz=3.0)
            dpy.add_primitive(kind='sphere', name='MossBit', x=5.0, y=0.0, z=0.0, sx=0.25, sy=0.25, sz=0.25)
            dpy.add_water_lake(name='Forest_Lake', width=22.0, length=18.0, y=-0.1, wave_speed=1.4, deep_color_hex='#0E4D64')
            dpy.scatter_on_mesh(target_mesh='CliffRock', source_prop='MossBit', count=25, mode='TOP_MOSS', min_scale=0.5, max_scale=1.1, seed=42)
            dpy.add_hanging_vines(target_mesh='CliffRock', count=20, min_length=0.9, max_length=2.2, seed=17)
            dpy.set_real_height(name='CliffRock', target_height_meters=6.0)
            dpy.set_cinematic_vignette(strength=0.40)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Phase 4B script must succeed, error=${result.error}", result.ok)

        val lake = result.scene.nodes.firstOrNull { it.name == "Forest_Lake" }
        assertNotNull("Forest_Lake must be spawned", lake)
        assertTrue(lake!!.isWaterSurface)
        assertEquals(1.4f, lake.waterWaveSpeed, 1e-4f)

        val foliageNodes = result.scene.nodes.filter { it.layerName == "Foliage_CliffRock" }
        assertEquals("25 moss instances + 1 batched hanging vine mesh = 26", 26, foliageNodes.size)

        val cliff = result.scene.nodes.first { it.name == "CliffRock" }
        assertEquals(6.0f, SurfaceFoliageEngine.measureWorldHeightMeters(cliff), 0.01f)
        assertEquals(0.40f, result.scene.skyConfig.vignetteStrength, 1e-4f)

        // 3. UI Hygiene Audit across Phase4BStudioCards.kt, InspectorPanel.kt & EditorScreen.kt
        val uiDir = File(root, "app/src/main/java/com/example/ui")
        val uiFiles = uiDir.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(uiFiles.isNotEmpty())
        val rawSliderRegex = Regex("""(?<![A-Za-z0-9_])Slider\s*\(""")
        for (f in uiFiles) {
            val txt = f.readText()
            assertFalse("Zero .blur() allowed in UI (${f.name})", txt.contains(".blur("))
            assertFalse("Zero raw Material Slider( allowed in UI (${f.name})", rawSliderRegex.containsMatchIn(txt))
        }
    }
}
