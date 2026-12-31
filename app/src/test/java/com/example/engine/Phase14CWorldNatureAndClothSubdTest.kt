package com.example.engine

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.CullMode
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.NativeWorldNatureBridge
import com.example.engine.model.NativeWorldNatureBridge.TreeSpecies
import com.example.engine.model.SceneDocument
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.NativePythonBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase14CWorldNatureAndClothSubdTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun sampleBilinear(h: FloatArray, g: Int, wx: Float, wz: Float, worldSize: Float): Float {
        val fx = ((wx / worldSize) + 0.5f) * (g - 1).toFloat()
        val fz = ((wz / worldSize) + 0.5f) * (g - 1).toFloat()
        val cx = fx.coerceIn(0f, (g - 1).toFloat() - 1e-4f)
        val cz = fz.coerceIn(0f, (g - 1).toFloat() - 1e-4f)
        val ix = cx.toInt().coerceIn(0, g - 2)
        val iz = cz.toInt().coerceIn(0, g - 2)
        val tx = cx - ix
        val tz = cz - iz
        val h00 = h[iz * g + ix]
        val h10 = h[iz * g + ix + 1]
        val h01 = h[(iz + 1) * g + ix]
        val h11 = h[(iz + 1) * g + ix + 1]
        val hx0 = h00 + (h10 - h00) * tx
        val hx1 = h01 + (h11 - h01) * tx
        return hx0 + (hx1 - hx0) * tz
    }

    @Test
    fun test1_fourWayDpyParityAndSubSkills() {
        val newOps = listOf("erode_terrain", "grow_tree_pro", "add_wind_grass")
        assertEquals(285, DpyApiRegistry.allCommands.size)
        assertEquals(285, DpyApiRegistry.allOps.size)
        assertEquals(285, DraftRigScriptEngine.SUPPORTED_OPS.size)

        for (op in newOps) {
            assertTrue("DpyApiRegistry missing $op", DpyApiRegistry.allOps.contains(op))
            assertTrue("SUPPORTED_OPS missing $op", DraftRigScriptEngine.SUPPORTED_OPS.contains(op))
            val spec = DpyApiRegistry.allCommands.first { it.op == op }
            assertTrue("$op signature exceeds 244 chars: ${spec.signature.length}", spec.signature.length <= 244)
        }

        val skills = ModularSubSkillsBuilder.buildAll()
        assertEquals("Must preserve exactly 11 modular sub-skills", 11, skills.size)
        val stageSkill = skills.first { it.zipPath.contains("draftrig-stage-lighting") }
        val modelSkill = skills.first { it.zipPath.contains("draftrig-modeling-recipes") }
        val physSkill = skills.first { it.zipPath.contains("draftrig-physics-vfx") }
        assertTrue(stageSkill.markdown.contains("erode_terrain"))
        assertTrue(stageSkill.markdown.contains("add_wind_grass"))
        assertTrue(modelSkill.markdown.contains("grow_tree_pro"))
        assertTrue(physSkill.markdown.contains("Drag + Lift"))

        val coreText = DraftRigAiKnowledgeCore.buildKnowledgeCore(emptyList(), compactForClipboard = false, includePromptFooter = false)
        assertTrue("KnowledgeCore must report 285 APIs", coreText.contains("285 APIs"))
        for (op in newOps) {
            assertTrue("KnowledgeCore missing $op", coreText.contains(op))
        }

        val root = projectRoot()
        val jniText = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindMatches = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"""").findAll(jniText).toList()
        assertEquals("pocketpy_jni.cpp must bind exactly 285 ops", 285, bindMatches.size)
        val maxBindLen = bindMatches.maxOf { it.groupValues[1].length }
        assertTrue("Max py_bind signature len=$maxBindLen exceeds 244", maxBindLen <= 244)
        val boundOps = bindMatches.map { it.groupValues[1].substringBefore('(') }
        assertEquals("Zero duplicate py_bind op names allowed", 285, boundOps.toSet().size)
        assertEquals(DpyApiRegistry.allOps, boundOps.toSet())

        val fallbackParsed = NativePythonBridge.execute(
            """
            import dpy
            dpy.erode_terrain(name='T', grid=24, droplets=100)
            dpy.grow_tree_pro(name='Tr', species='banyan')
            dpy.add_wind_grass(name='G', terrain_name='T', blades=120)
            """.trimIndent()
        )
        assertTrue("Fallback parse failed: ${fallbackParsed.error}", fallbackParsed.ok)
        val parsedOps = fallbackParsed.commands.map { it.optString("op") }.toSet()
        assertTrue(parsedOps.containsAll(newOps))
    }

    @Test
    fun test2_erodeTerrainWatertightNormalsAndHeightDelta() {
        val g = 32
        val base = NativeWorldNatureBridge.erodeTerrain(
            gridSize = g, worldSize = 20f, heightScale = 5.0f,
            droplets = 0, thermalSteps = 0, talusAngleDeg = 42f, seed = 77
        )
        val eroded = NativeWorldNatureBridge.erodeTerrain(
            gridSize = g, worldSize = 20f, heightScale = 5.0f,
            droplets = 4000, thermalSteps = 6, talusAngleDeg = 38f, seed = 77
        )

        assertEquals(g * g, eroded.mesh.vertexCount)
        assertEquals((g - 1) * (g - 1) * 2, eroded.mesh.triangleCount)
        assertEquals(g, eroded.heightGridSize)
        assertEquals(g * g, eroded.heightfield.size)
        assertTrue(eroded.mesh.useVertexColors)
        assertEquals(g * g * 3, eroded.mesh.colors.size)

        var maxDelta = 0f
        var changedCells = 0
        for (i in base.heightfield.indices) {
            val d = abs(eroded.heightfield[i] - base.heightfield[i])
            if (d > 1e-4f) changedCells++
            if (d > maxDelta) maxDelta = d
        }
        assertTrue("Expected hydraulic+thermal erosion to alter heightfield (changed=$changedCells, maxDelta=$maxDelta)", changedCells > 50 && maxDelta > 0.02f)

        var upNormals = 0
        for (i in 0 until eroded.mesh.vertexCount) {
            val nx = eroded.mesh.normals[i * 3]
            val ny = eroded.mesh.normals[i * 3 + 1]
            val nz = eroded.mesh.normals[i * 3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("Normal must be unit-length at $i, got $len", abs(len - 1f) < 0.02f)
            if (ny > 0f) upNormals++
        }
        assertEquals("All terrain normals must face +Y", eroded.mesh.vertexCount, upNormals)
    }

    @Test
    fun test3_growTreeProAllFiveSpecies() {
        assertEquals(TreeSpecies.PINE, TreeSpecies.fromString("conifer"))
        assertEquals(TreeSpecies.BANYAN, TreeSpecies.fromString("banyan"))
        assertEquals(TreeSpecies.WILLOW, TreeSpecies.fromString("weeping"))
        assertEquals(TreeSpecies.PALM, TreeSpecies.fromString("tropical"))
        assertEquals(TreeSpecies.OAK, TreeSpecies.fromString("unknown_species"))

        for (species in TreeSpecies.entries) {
            val res = NativeWorldNatureBridge.growTreePro(
                species = species,
                height = 5.5f,
                crownRadius = 2.4f,
                trunkRadius = 0.28f,
                attractors = 140,
                leafDensity = 0.85f,
                seed = 42
            )
            assertTrue("${species.slug} must emit > 100 verts", res.mesh.vertexCount > 100)
            assertTrue("${species.slug} must emit > 100 tris", res.mesh.triangleCount > 100)
            assertTrue("${species.slug} must enable vertex colors", res.mesh.useVertexColors)
            for (idx in res.mesh.indices) {
                assertTrue("${species.slug} out-of-bounds index $idx >= ${res.mesh.vertexCount}", idx in 0 until res.mesh.vertexCount)
            }
            for (v in 0 until res.mesh.vertexCount) {
                val nx = res.mesh.normals[v * 3]
                val ny = res.mesh.normals[v * 3 + 1]
                val nz = res.mesh.normals[v * 3 + 2]
                val l = sqrt(nx * nx + ny * ny + nz * nz)
                assertTrue("${species.slug} non-unit normal at $v: $l", l.isFinite() && abs(l - 1f) < 0.05f)
            }
        }

        val bareOak = NativeWorldNatureBridge.growTreePro(
            species = TreeSpecies.OAK, attractors = 120, leafDensity = 0.0f, seed = 42
        )
        val leafyOak = NativeWorldNatureBridge.growTreePro(
            species = TreeSpecies.OAK, attractors = 120, leafDensity = 0.85f, seed = 42
        )
        assertTrue(
            "Leafy oak (${leafyOak.mesh.vertexCount}) must exceed bare trunk+branches (${bareOak.mesh.vertexCount})",
            leafyOak.mesh.vertexCount > bareOak.mesh.vertexCount + 40
        )
    }

    @Test
    fun test4_windGrassTerrainConformingAndAoGradient() {
        val g = 24
        val worldSize = 18f
        val terrain = NativeWorldNatureBridge.erodeTerrain(
            gridSize = g, worldSize = worldSize, heightScale = 4.5f,
            droplets = 500, thermalSteps = 3, seed = 13
        )
        val blades = 240
        val grass = NativeWorldNatureBridge.buildWindGrass(
            width = 12f,
            depth = 12f,
            bladeCount = blades,
            bladeHeight = 0.4f,
            bladeWidth = 0.045f,
            windLean = 0.35f,
            seed = 99,
            terrainHeights = terrain.heightfield,
            terrainGridSize = g,
            terrainWorldSize = worldSize,
            terrainOriginX = 0f,
            terrainOriginY = 0f,
            terrainOriginZ = 0f
        )

        assertEquals(blades * 7, grass.mesh.vertexCount)
        assertEquals(blades * 5, grass.mesh.triangleCount)
        assertTrue(grass.mesh.useVertexColors)

        var maxErr = 0f
        var rootSum = 0.0
        var tipSum = 0.0
        for (b in 0 until blades) {
            val vb = b * 7
            val rx = 0.5f * (grass.mesh.vertices[(vb + 0) * 3] + grass.mesh.vertices[(vb + 1) * 3])
            val ry = 0.5f * (grass.mesh.vertices[(vb + 0) * 3 + 1] + grass.mesh.vertices[(vb + 1) * 3 + 1])
            val rz = 0.5f * (grass.mesh.vertices[(vb + 0) * 3 + 2] + grass.mesh.vertices[(vb + 1) * 3 + 2])
            val expectedY = sampleBilinear(terrain.heightfield, g, rx, rz, worldSize)
            maxErr = max(maxErr, abs(ry - expectedY))

            rootSum += grass.mesh.colors[(vb + 0) * 3 + 1]
            tipSum += grass.mesh.colors[(vb + 6) * 3 + 1]
        }
        assertTrue("Grass root must conform to terrain within 0.08m, got $maxErr", maxErr < 0.08f)
        assertTrue("Grass tip green AO ($tipSum) must be brighter than root ($rootSum)", tipSum > rootSum * 1.8)
    }

    @Test
    fun test5_dnatBinaryDecoderParity() {
        val vc = 3
        val tc = 1
        val hg = 2
        val byteCount = 16 + vc * (3 + 3 + 2 + 3) * 4 + tc * 3 * 4 + hg * hg * 4
        val bb = ByteBuffer.allocate(byteCount).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(NativeWorldNatureBridge.DNAT_MAGIC)
        bb.putInt(vc)
        bb.putInt(tc)
        bb.putInt(hg)
        // vertices
        floatArrayOf(0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f).forEach { bb.putFloat(it) }
        // normals
        floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f).forEach { bb.putFloat(it) }
        // uvs
        floatArrayOf(0f, 0f, 1f, 0f, 0.5f, 1f).forEach { bb.putFloat(it) }
        // colors
        floatArrayOf(0.2f, 0.4f, 0.1f, 0.3f, 0.5f, 0.2f, 0.4f, 0.6f, 0.3f).forEach { bb.putFloat(it) }
        // indices
        intArrayOf(0, 1, 2).forEach { bb.putInt(it) }
        // heightfield
        floatArrayOf(0.1f, 0.2f, 0.3f, 0.4f).forEach { bb.putFloat(it) }

        val decoded = NativeWorldNatureBridge.decodeDnatBytes(bb.array(), usedNative = true)
        assertNotNull(decoded)
        assertTrue(decoded!!.usedNative)
        assertEquals(vc, decoded.mesh.vertexCount)
        assertEquals(tc, decoded.mesh.triangleCount)
        assertEquals(hg, decoded.heightGridSize)
        assertEquals(0.4f, decoded.heightfield[3], 1e-6f)
        assertEquals(0.6f, decoded.mesh.colors[7], 1e-6f)

        val badMagic = bb.array().copyOf()
        badMagic[0] = 0x00
        assertNull(NativeWorldNatureBridge.decodeDnatBytes(badMagic, usedNative = true))
        assertNull(NativeWorldNatureBridge.decodeDnatBytes(bb.array().copyOf(20), usedNative = true))
    }

    @Test
    fun test6_scriptEngineErodeTerrainWithPbrBake() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.erode_terrain(name='Alpine_Peak', size=16.0, height=4.0, grid=20, droplets=250, thermal_steps=3, talus_deg=42.0, seed=11, pos=(0.0, 0.0, 0.0), bake_biome_pbr=True)
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("erode_terrain script failed: ${result.error}\nlogs=${result.logs}", result.ok)
        val node = result.scene.nodes.firstOrNull { it.name == "Alpine_Peak" }
        assertNotNull(node)
        assertEquals(400, node!!.mesh!!.vertexCount)
        assertTrue(node.mesh!!.useVertexColors)

        val paths = listOf(
            node.material.texturePath,
            node.material.normalMapPath,
            node.material.roughnessMapPath,
            node.material.metallicMapPath,
            node.material.heightMapPath
        )
        for (p in paths) {
            assertNotNull("Expected baked terrain PBR map path", p)
            val f = File(p!!)
            assertTrue("Expected baked PNG to exist: $p", f.exists() && f.length() > 100)
        }
    }

    @Test
    fun test7_scriptEngineTreeAndConformedWindGrassKeyframes() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.erode_terrain(name='Valley', size=18.0, height=4.5, grid=20, droplets=200, thermal_steps=2, seed=5, pos=(0.0, 1.0, 0.0), bake_biome_pbr=False)
            dpy.grow_tree_pro(name='Hero_Oak', species='oak', height=5.0, crown_radius=2.2, trunk_radius=0.25, attractors=90, leaf_density=0.8, seed=7, pos=(2.0, 1.0, -1.0))
            dpy.add_wind_grass(name='Meadow', terrain_name='Valley', width=10.0, depth=10.0, blades=150, height=0.35, wind_lean=0.4, seed=9, pos=(0.0, 1.0, 0.0), animate_wind=True)
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Nature scene script failed: ${result.error}\nlogs=${result.logs}", result.ok)
        val valley = result.scene.nodes.firstOrNull { it.name == "Valley" }
        val tree = result.scene.nodes.firstOrNull { it.name == "Hero_Oak" }
        val grass = result.scene.nodes.firstOrNull { it.name == "Meadow" }
        assertNotNull(valley)
        assertNotNull(tree)
        assertNotNull(grass)

        assertEquals(CullMode.NONE, tree!!.material.cullMode)
        assertEquals(CullMode.NONE, grass!!.material.cullMode)
        assertEquals(150 * 7, grass.mesh!!.vertexCount)
        assertEquals(150 * 5, grass.mesh!!.triangleCount)

        // Confirm grass blades followed terrain height (non-flat Y distribution)
        var minGrassY = Float.POSITIVE_INFINITY
        var maxGrassY = Float.NEGATIVE_INFINITY
        for (b in 0 until 150) {
            val y = grass.mesh!!.vertices[b * 7 * 3 + 1]
            minGrassY = min(minGrassY, y)
            maxGrassY = max(maxGrassY, y)
        }
        assertTrue("Conformed grass must span terrain elevation, got [$minGrassY, $maxGrassY]", maxGrassY - minGrassY > 0.25f)

        val swayKfs = result.scene.timeline.keyframes.filter {
            it.targetNodeId == grass.id && it.property == KeyframeProperty.ROTATION
        }.sortedBy { it.frame }
        assertEquals("Expected 3 looping wind-sway keyframes (0, 30, 60)", listOf(0, 30, 60), swayKfs.map { it.frame })
    }

    @Test
    fun test8_clothV2AeroAndSubdLimitSurfaceGuardrails() {
        val root = projectRoot()
        val clothCpp = File(root, "app/src/main/cpp/cloth_v2_solver.cpp").readText()
        assertTrue("cloth_v2_solver.cpp must reconstruct stretch triangles", clothCpp.contains("aeroTris"))
        assertTrue("cloth_v2_solver.cpp must cache aerodynamic acceleration", clothCpp.contains("aeroAccel"))
        assertTrue("cloth_v2_solver.cpp must compute drag", clothCpp.contains("cDrag"))
        assertTrue("cloth_v2_solver.cpp must compute lift", clothCpp.contains("cLift"))
        assertTrue("cloth_v2_solver.cpp must include spatially-varying gust", clothCpp.contains("gustPhase"))
        assertTrue("cloth_v2_solver.cpp must fall back gracefully for loose strands", clothCpp.contains("vertInAeroTri"))

        val clothHeader = File(root, "app/src/main/cpp/cloth_v2_solver.h").readText()
        assertFalse("cloth_v2_solver.h JNI struct must not add mandatory triangle buffers", clothHeader.contains("aeroTris"))

        val subdCpp = File(root, "app/src/main/cpp/subdiv_crease_engine.cpp").readText()
        assertTrue("subdiv_crease_engine.cpp must restrict limit-surface mask to kRem == 0", subdCpp.contains("else if (kRem == 0)"))
        assertTrue("subdiv_crease_engine.cpp must preserve exact bicubic B-spline weights", subdCpp.contains("nfF * (nfF + 5.0f)"))
    }
}
