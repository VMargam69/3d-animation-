package com.example.engine

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.Aabb3D
import com.example.engine.model.ModularAssemblyEngine
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase13CUnitBoundsAndSmoothLimbsTest {

    private val tol = 0.003f

    private fun runAndRequireNode(script: String, nodeName: String) =
        DraftRigScriptEngine.runScript(SceneDocument(), script).let { result ->
            assertTrue("Script failed for $nodeName: ${result.error}\nlogs=${result.logs}", result.ok)
            val node = result.scene.nodes.firstOrNull { it.name == nodeName }
            assertNotNull("Expected node '$nodeName' in scene: ${result.scene.nodes.map { it.name }}", node)
            node!!
        }

    private fun extentOf(bounds: Aabb3D): Vec3 = Vec3(
        bounds.max.x - bounds.min.x,
        bounds.max.y - bounds.min.y,
        bounds.max.z - bounds.min.z
    )

    private fun assertBoundsExtent(
        label: String,
        extent: Vec3,
        expected: Vec3,
        tolerance: Float = tol
    ) {
        assertEquals("$label X extent mismatch", expected.x, extent.x, tolerance)
        assertEquals("$label Y extent mismatch", expected.y, extent.y, tolerance)
        assertEquals("$label Z extent mismatch", expected.z, extent.z, tolerance)
    }

    @Test
    fun addPart_sphere_hasExactRequestedWorldBounds() {
        val script = """
            import dpy
            dpy.add_part(name='Head_Sphere', kind='sphere', pos=(0.0, 1.4, 0.0), size=(0.24, 0.27, 0.23))
            dpy.add_part(name='Orb_UvSphere', kind='uv_sphere', pos=(1.0, 1.0, 0.0), size=(0.50, 0.40, 0.60))
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${result.error}", result.ok)

        val head = result.scene.nodes.first { it.name == "Head_Sphere" }
        val headBounds = ModularAssemblyEngine.computeWorldBounds(head)
        assertBoundsExtent("Head_Sphere", extentOf(headBounds), Vec3(0.24f, 0.27f, 0.23f))

        val orb = result.scene.nodes.first { it.name == "Orb_UvSphere" }
        val orbBounds = ModularAssemblyEngine.computeWorldBounds(orb)
        assertBoundsExtent("Orb_UvSphere", extentOf(orbBounds), Vec3(0.50f, 0.40f, 0.60f))
    }

    @Test
    fun addPart_cylinderConeTorusCapsule_haveExactRequestedWorldBounds() {
        val script = """
            import dpy
            dpy.add_part(name='Part_Cyl', kind='cylinder', pos=(0.0, 0.5, 0.0), size=(0.30, 0.80, 0.30))
            dpy.add_part(name='Part_Cone', kind='cone', pos=(1.0, 0.5, 0.0), size=(0.40, 0.70, 0.40))
            dpy.add_part(name='Part_Pyramid', kind='pyramid', pos=(2.0, 0.5, 0.0), size=(0.55, 0.65, 0.55))
            dpy.add_part(name='Part_Torus', kind='torus', pos=(3.0, 0.5, 0.0), size=(0.90, 0.25, 0.90))
            dpy.add_part(name='Part_Capsule', kind='capsule', pos=(4.0, 0.5, 0.0), size=(0.22, 0.75, 0.22))
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${result.error}", result.ok)

        val expected = listOf(
            "Part_Cyl" to Vec3(0.30f, 0.80f, 0.30f),
            "Part_Cone" to Vec3(0.40f, 0.70f, 0.40f),
            "Part_Pyramid" to Vec3(0.55f, 0.65f, 0.55f),
            "Part_Torus" to Vec3(0.90f, 0.25f, 0.90f),
            "Part_Capsule" to Vec3(0.22f, 0.75f, 0.22f)
        )
        for ((name, expSize) in expected) {
            val node = result.scene.nodes.firstOrNull { it.name == name }
            assertNotNull("Missing node $name", node)
            val bounds = ModularAssemblyEngine.computeWorldBounds(node!!)
            assertBoundsExtent(name, extentOf(bounds), expSize)
        }
    }

    @Test
    fun addPart_planeAndCube_preserveLegacyBounds() {
        val rawCubeBounds = extentOf(PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE).computeLocalBounds())
        val rawPlaneBounds = extentOf(PrimitiveMeshFactory.createPrimitive(PrimitiveKind.PLANE).computeLocalBounds())

        val script = """
            import dpy
            dpy.add_part(name='Legacy_Cube', kind='cube', pos=(0.0, 0.5, 0.0), size=(2.0, 1.5, 0.8))
            dpy.add_part(name='Legacy_Plane', kind='plane', pos=(0.0, 0.0, 0.0), size=(3.0, 1.0, 4.0))
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${result.error}", result.ok)

        val cube = result.scene.nodes.first { it.name == "Legacy_Cube" }
        val plane = result.scene.nodes.first { it.name == "Legacy_Plane" }

        assertEquals(2.0f, cube.transform.scale.x, 1e-4f)
        assertEquals(1.5f, cube.transform.scale.y, 1e-4f)
        assertEquals(0.8f, cube.transform.scale.z, 1e-4f)
        assertBoundsExtent(
            "Legacy_Cube",
            extentOf(ModularAssemblyEngine.computeWorldBounds(cube)),
            Vec3(rawCubeBounds.x * 2.0f, rawCubeBounds.y * 1.5f, rawCubeBounds.z * 0.8f)
        )

        assertEquals(3.0f, plane.transform.scale.x, 1e-4f)
        assertEquals(1.0f, plane.transform.scale.y, 1e-4f)
        assertEquals(4.0f, plane.transform.scale.z, 1e-4f)
        assertBoundsExtent(
            "Legacy_Plane",
            extentOf(ModularAssemblyEngine.computeWorldBounds(plane)),
            Vec3(
                max(0f, rawPlaneBounds.x * 3.0f),
                max(0f, rawPlaneBounds.y * 1.0f),
                max(0f, rawPlaneBounds.z * 4.0f)
            )
        )
    }

    @Test
    fun addBatchParts_sphere_normalizesUnitBounds() {
        val script = """
            import dpy
            dpy.add_batch_parts(
                prefix='Bead',
                kind='sphere',
                specs='A,0.0,0.5,0.0,0.24,0.27,0.23,#F5CBA7;B,0.8,0.5,0.0,0.40,0.20,0.35,#38BDF8'
            )
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${result.error}", result.ok)

        val beadA = result.scene.nodes.firstOrNull { it.name == "Bead_A" }
        val beadB = result.scene.nodes.firstOrNull { it.name == "Bead_B" }
        assertNotNull("Bead_A missing", beadA)
        assertNotNull("Bead_B missing", beadB)

        assertBoundsExtent("Bead_A", extentOf(ModularAssemblyEngine.computeWorldBounds(beadA!!)), Vec3(0.24f, 0.27f, 0.23f))
        assertBoundsExtent("Bead_B", extentOf(ModularAssemblyEngine.computeWorldBounds(beadB!!)), Vec3(0.40f, 0.20f, 0.35f))
    }

    @Test
    fun facialSurfZ_eyeAndNoseSitFlushOutsideNormalizedHead() {
        val hx = 0.24f
        val hy = 0.27f
        val hz = 0.23f
        val rx = hx * 0.5f
        val ry = hy * 0.5f
        val rz = hz * 0.5f

        val eyeDx = 0.045f
        val eyeDy = 0.02f
        val eyeSurfZ = rz * sqrt(max(0.0f, 1.0f - (eyeDx / rx) * (eyeDx / rx) - (eyeDy / ry) * (eyeDy / ry)))
        val eyeSizeZ = 0.022f
        val eyeCenterZ = eyeSurfZ - eyeSizeZ * 0.35f

        val noseDy = -0.015f
        val noseSurfZ = rz * sqrt(max(0.0f, 1.0f - (noseDy / ry) * (noseDy / ry)))
        val noseSizeZ = 0.032f
        val noseCenterZ = noseSurfZ + noseSizeZ * 0.25f

        val script = """
            import dpy
            dpy.add_part(name='Char_Head', kind='sphere', pos=(0.0, 1.4, 0.0), size=(0.24, 0.27, 0.23), color='#F5CBA7')
            dpy.add_part(name='Char_Eye_R', kind='sphere', pos=($eyeDx, ${1.4f + eyeDy}, $eyeCenterZ), size=(0.032, 0.034, $eyeSizeZ), color='#FFFFFF')
            dpy.add_part(name='Char_Nose', kind='sphere', pos=(0.0, ${1.4f + noseDy}, $noseCenterZ), size=(0.028, 0.036, $noseSizeZ), color='#E8B08A')
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${result.error}", result.ok)

        val headBounds = ModularAssemblyEngine.computeWorldBounds(result.scene.nodes.first { it.name == "Char_Head" })
        val eyeBounds = ModularAssemblyEngine.computeWorldBounds(result.scene.nodes.first { it.name == "Char_Eye_R" })
        val noseBounds = ModularAssemblyEngine.computeWorldBounds(result.scene.nodes.first { it.name == "Char_Nose" })

        assertEquals("Head front surface must match rz exactly", rz, headBounds.max.z, tol)
        assertTrue("Eye must sit embedded across head surface (minZ=${eyeBounds.min.z}, surfZ=$eyeSurfZ)", eyeBounds.min.z < eyeSurfZ)
        assertTrue("Eye cornea must emerge slightly past head surface (maxZ=${eyeBounds.max.z}, surfZ=$eyeSurfZ)", eyeBounds.max.z > eyeSurfZ)
        assertTrue("Eye must not bulge excessively (protrusion=${eyeBounds.max.z - eyeSurfZ})", (eyeBounds.max.z - eyeSurfZ) < 0.020f)
        assertTrue("Nose must protrude cleanly outside normalized head front (noseMaxZ=${noseBounds.max.z}, headMaxZ=${headBounds.max.z})", noseBounds.max.z > headBounds.max.z)
    }

    @Test
    fun buildLimbBetweenNode_hasSmoothHemisphericalCapsAndUnitNormals() {
        val r1 = 0.08f
        val r2 = 0.06f
        val p1 = Vec3(0f, 0f, 0f)
        val p2 = Vec3(0f, 0.4f, 0f)
        val limb = ModularAssemblyEngine.buildLimbBetweenNode(
            name = "Arm_Upper_R",
            p1 = p1,
            p2 = p2,
            r1 = r1,
            r2 = r2,
            segments = 12
        )
        val mesh = limb.mesh
        assertNotNull("Limb mesh must not be null", mesh)
        mesh!!
        assertTrue("Expected > 100 verts for smooth hemispherical capsule, got ${mesh.vertexCount}", mesh.vertexCount > 100)
        assertEquals("Normals array must match vertex array", mesh.vertices.size, mesh.normals.size)

        val localStartY = -0.2f
        val localEndY = 0.2f
        for (i in 0 until mesh.vertexCount) {
            val vx = mesh.vertices[i * 3]
            val vy = mesh.vertices[i * 3 + 1]
            val vz = mesh.vertices[i * 3 + 2]
            val nx = mesh.normals[i * 3]
            val ny = mesh.normals[i * 3 + 1]
            val nz = mesh.normals[i * 3 + 2]

            assertTrue("Vertex $i position not finite", vx.isFinite() && vy.isFinite() && vz.isFinite())
            assertTrue("Vertex $i normal not finite", nx.isFinite() && ny.isFinite() && nz.isFinite())

            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("Vertex $i normal length out of unit range: $nLen", nLen in 0.95f..1.05f)

            val axisY = vy.coerceIn(localStartY, localEndY)
            val ox = vx
            val oy = vy - axisY
            val oz = vz
            val dot = nx * ox + ny * oy + nz * oz
            assertTrue("Vertex $i normal points inward (dot=$dot, pos=($vx,$vy,$vz), n=($nx,$ny,$nz))", dot > 0f)
        }

        val bounds = ModularAssemblyEngine.computeWorldBounds(limb)
        val expectedHeight = (p2.y - p1.y) + r1 + r2
        assertEquals("Capsule total height should include both full hemisphere radii", expectedHeight, extentOf(bounds).y, 0.005f)
        assertTrue("World min.y should reach p1.y - r1", abs(bounds.min.y - (p1.y - r1)) < 0.005f)
        assertTrue("World max.y should reach p2.y + r2", abs(bounds.max.y - (p2.y + r2)) < 0.005f)
    }

    @Test
    fun knowledgeCoreAndSubSkills_includePhase13CRulesAndZeroBannedBrands() {
        val core = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        val subSkills = ModularSubSkillsBuilder.buildAll()
        val refs = ModularSubSkillsBuilder.buildAllReferences()

        assertEquals("Expected 11 modular sub-skills", 11, subSkills.size)
        assertEquals("Expected 3 reference files", 3, refs.size)

        val modelingSkill = subSkills.first { it.zipPath.contains("draftrig-modeling-recipes") }.markdown
        val riggingSkill = subSkills.first { it.zipPath.contains("draftrig-character-rigging") }.markdown

        val requiredTokens = listOf(
            "add_batch_parts",
            "add_loft_limb",
            "add_curve_tube",
            "bake_crevice_ao=True",
            "lint_scene('visual')"
        )
        for (token in requiredTokens) {
            assertTrue("Knowledge core missing '$token'", core.contains(token))
            assertTrue("Modeling sub-skill missing '$token'", modelingSkill.contains(token))
            assertTrue("Rigging sub-skill missing '$token'", riggingSkill.contains(token))
        }
        assertTrue("Knowledge core should mention unit-box bounds", core.contains("1×1×1") || core.contains("unit-box", ignoreCase = true))
        assertTrue("Knowledge core should warn against flat cube garments", core.contains("kind='cube'"))
        assertTrue("Knowledge core should mention contoured feet", core.contains("contoured", ignoreCase = true))
        assertFalse("Knowledge core must not reference hallucinated add_tube_path", core.contains("add_tube_path"))
        assertFalse("Modeling sub-skill must not reference hallucinated add_tube_path", modelingSkill.contains("add_tube_path"))
        assertFalse("Rigging sub-skill must not reference hallucinated add_tube_path", riggingSkill.contains("add_tube_path"))

        val bannedBrands = listOf(
            "Auto-Rig Pro", "Rigify", "CGDive", "Blender", "Mixamo", "Maya",
            "ZBrush", "Substance", "Overwatch", "Pixar", "Unreal", "Unity",
            "NeDO", "NVIDIA", "Poly Haven", "CapCut", "KineMaster",
            "Gemini", "ChatGPT", "Claude", "Prisma3D", "Cinema4D"
        )
        for (brand in bannedBrands) {
            val rx = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse("Banned brand '$brand' found in KnowledgeCore", rx.containsMatchIn(core))
            for (skill in subSkills) {
                assertFalse("Banned brand '$brand' found in sub-skill ${skill.zipPath}", rx.containsMatchIn(skill.markdown))
            }
        }
    }

    @Test
    fun dpyRegistryParity_remains280UniqueCommands() {
        val all = DpyApiRegistry.allCommands
        assertEquals("DpyApiRegistry.allCommands count must remain 281", 281, all.size)
        val uniqueOps = all.map { it.op }.toSet()
        assertEquals("DpyApiRegistry ops must be 100% unique (281)", 281, uniqueOps.size)
    }
}
