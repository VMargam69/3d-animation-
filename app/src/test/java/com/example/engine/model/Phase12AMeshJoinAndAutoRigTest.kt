package com.example.engine.model

import com.example.engine.animation.AutoRigEngine
import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DpyApiRegistry
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase12AMeshJoinAndAutoRigTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun coloredBox(
        name: String,
        pos: Vec3,
        size: Float = 1f,
        scale: Vec3 = Vec3(1f, 1f, 1f),
        rot: Vec3 = Vec3.ZERO,
        argb: Long = 0xFFFFFFFFL,
        parentId: String? = null
    ): SceneNode = SceneNode(
        name = name,
        parentId = parentId,
        nodeType = NodeType.MESH,
        transform = Transform3D(position = pos, rotation = rot, scale = scale),
        mesh = PrimitiveMeshFactory.createCube(size),
        material = MaterialData(baseColor = argb, roughness = 0.55f, metallic = 0.1f)
    )

    private fun meshMinY(mesh: MeshData): Float {
        var minY = Float.POSITIVE_INFINITY
        var i = 1
        while (i < mesh.vertices.size) {
            if (mesh.vertices[i] < minY) minY = mesh.vertices[i]
            i += 3
        }
        return minY
    }

    private fun meshMaxY(mesh: MeshData): Float {
        var maxY = Float.NEGATIVE_INFINITY
        var i = 1
        while (i < mesh.vertices.size) {
            if (mesh.vertices[i] > maxY) maxY = mesh.vertices[i]
            i += 3
        }
        return maxY
    }

    private fun signedVolume(mesh: MeshData): Float {
        val v = mesh.vertices
        val idx = mesh.indices
        var vol = 0.0
        var i = 0
        while (i + 2 < idx.size) {
            val a = idx[i] * 3
            val b = idx[i + 1] * 3
            val c = idx[i + 2] * 3
            val ax = v[a].toDouble(); val ay = v[a + 1].toDouble(); val az = v[a + 2].toDouble()
            val bx = v[b].toDouble(); val by = v[b + 1].toDouble(); val bz = v[b + 2].toDouble()
            val cx = v[c].toDouble(); val cy = v[c + 1].toDouble(); val cz = v[c + 2].toDouble()
            vol += (ax * (by * cz - bz * cy) + ay * (bz * cx - bx * cz) + az * (bx * cy - by * cx)) / 6.0
            i += 3
        }
        return vol.toFloat()
    }

    @Test
    fun testJoinPartsPreservesPerVertexColorsAndWorldTransforms() {
        val parent = SceneNode(
            name = "Rig_Root",
            nodeType = NodeType.GROUP,
            transform = Transform3D(position = Vec3(2.0f, 1.0f, -1.0f))
        )
        val redPart = coloredBox("Hero_Red", pos = Vec3(0f, 0.5f, 0f), size = 1f, argb = 0xFFFF0000L, parentId = parent.id)
        val bluePart = coloredBox("Hero_Blue", pos = Vec3(1.5f, 2.0f, 0f), size = 1f, argb = 0xFF0000FFL, parentId = parent.id)
        val allNodes = listOf(parent, redPart, bluePart)

        val matched = UniversalMeshJoinEngine.resolveAssemblyNodes(allNodes, prefix = "Hero_")
        assertEquals(2, matched.size)

        val res = UniversalMeshJoinEngine.joinNodes(
            sourceNodes = matched,
            allNodes = allNodes,
            targetName = "Hero_Joined",
            weldTol = 0f,
            centerPivotGround = true
        )
        assertTrue(res.summary, res.ok)
        val joined = res.joinedNode!!
        val mesh = joined.mesh!!
        assertTrue("Expected useVertexColors=true", mesh.useVertexColors)
        assertEquals("Combined material baseColor must be neutral white", 0xFFFFFFFFL, joined.material.baseColor)
        assertEquals(redPart.mesh!!.vertexCount + bluePart.mesh!!.vertexCount, mesh.vertexCount)
        assertEquals(redPart.mesh!!.triangleCount + bluePart.mesh!!.triangleCount, mesh.triangleCount)

        // Verify both pure red and pure blue vertex colors are preserved
        var hasRed = false
        var hasBlue = false
        var i = 0
        while (i + 2 < mesh.colors.size) {
            val r = mesh.colors[i]; val g = mesh.colors[i + 1]; val b = mesh.colors[i + 2]
            if (r > 0.9f && g < 0.1f && b < 0.1f) hasRed = true
            if (b > 0.9f && r < 0.1f && g < 0.1f) hasBlue = true
            i += 3
        }
        assertTrue("Red vertex colors must survive join", hasRed)
        assertTrue("Blue vertex colors must survive join", hasBlue)

        // Grounded pivot: local minY == 0, world position.y == world minY (1.0 + 0.5 - 0.5 = 1.0)
        assertEquals(0f, meshMinY(mesh), 1e-4f)
        assertEquals(1.0f, joined.transform.position.y, 1e-4f)
        assertEquals(2.75f, joined.transform.position.x, 1e-4f)
        assertEquals(-1.0f, joined.transform.position.z, 1e-4f)
        // Height spans from 0.5-0.5=0.0 up to 2.0+0.5=2.5 => height 2.5
        assertEquals(2.5f, meshMaxY(mesh), 1e-4f)
    }

    @Test
    fun testJoinPartsHandlesNegativeScaleMirrorWithoutInsideOutNormals() {
        val mirrored = coloredBox(
            name = "Arm_Mirrored",
            pos = Vec3(-1.0f, 1.0f, 0.0f),
            size = 1.0f,
            scale = Vec3(-1.0f, 1.0f, 1.0f),
            argb = 0xFF22AA55L
        )
        val res = UniversalMeshJoinEngine.joinNodes(
            sourceNodes = listOf(mirrored),
            allNodes = listOf(mirrored),
            targetName = "Mirrored_Joined",
            weldTol = 0f,
            centerPivotGround = true
        )
        assertTrue(res.summary, res.ok)
        val mesh = res.joinedNode!!.mesh!!
        val vol = signedVolume(mesh)
        assertTrue("Signed volume must remain positive after negative-scale winding flip (got $vol)", vol > 0.5f)

        // Confirm normals are unit-length and point outward (dot(normal, pos_centered) > 0)
        val centerY = (meshMinY(mesh) + meshMaxY(mesh)) * 0.5f
        var outward = 0
        var total = 0
        var i = 0
        while (i + 2 < mesh.vertices.size) {
            val nx = mesh.normals[i]; val ny = mesh.normals[i + 1]; val nz = mesh.normals[i + 2]
            val nLen = sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("Normal must be unit-length", 1f, nLen, 1e-3f)
            val vx = mesh.vertices[i]
            val vy = mesh.vertices[i + 1] - centerY
            val vz = mesh.vertices[i + 2]
            if (nx * vx + ny * vy + nz * vz > 0f) outward++
            total++
            i += 3
        }
        assertEquals("All mirrored cube normals must point outward", total, outward)
    }

    @Test
    fun testJoinPartsExcludeAndKeepOriginals() {
        val scriptRemove = """
            import dpy
            dpy.box(1.0, 1.0, 1.0, name='Bot_Torso', pos=(0.0, 0.5, 0.0))
            dpy.box(0.5, 0.5, 0.5, name='Bot_Head', pos=(0.0, 1.3, 0.0))
            dpy.box(0.3, 0.3, 0.3, name='Bot_Prop_Cape', pos=(0.0, 0.8, -0.5))
            dpy.join_parts(prefix='Bot_', name='Bot_Joined', exclude=['Prop'], keep_originals=False)
        """.trimIndent()
        val r1 = DraftRigScriptEngine.runScript(SceneDocument(), scriptRemove)
        assertTrue("Script failed: ${r1.error}", r1.ok)
        assertTrue(r1.logs.any { it.contains("JOIN_PARTS[OK][Bot_Joined]") })
        assertNotNull(r1.scene.nodes.firstOrNull { it.name == "Bot_Joined" })
        assertNull("Joined source Bot_Torso must be removed", r1.scene.nodes.firstOrNull { it.name == "Bot_Torso" })
        assertNull("Joined source Bot_Head must be removed", r1.scene.nodes.firstOrNull { it.name == "Bot_Head" })
        assertNotNull("Excluded Bot_Prop_Cape must stay", r1.scene.nodes.firstOrNull { it.name == "Bot_Prop_Cape" })

        val scriptKeep = """
            import dpy
            dpy.box(1.0, 1.0, 1.0, name='Unit_A', pos=(0.0, 0.5, 0.0))
            dpy.box(1.0, 1.0, 1.0, name='Unit_B', pos=(1.2, 0.5, 0.0))
            dpy.join_parts(parts=['Unit_A', 'Unit_B'], name='Unit_Merged', keep_originals=True)
        """.trimIndent()
        val r2 = DraftRigScriptEngine.runScript(SceneDocument(), scriptKeep)
        assertTrue("Keep-originals script failed: ${r2.error}", r2.ok)
        assertNotNull(r2.scene.nodes.firstOrNull { it.name == "Unit_A" })
        assertNotNull(r2.scene.nodes.firstOrNull { it.name == "Unit_B" })
        assertNotNull(r2.scene.nodes.firstOrNull { it.name == "Unit_Merged" })
    }

    @Test
    fun testJoinPartsSpatialWeldPreservesColorSeams() {
        // Two co-located triangles with identical normals: same color welds, different color stays separate
        val verts = floatArrayOf(
            0f, 0f, 0f,  1f, 0f, 0f,  0f, 1f, 0f,
            0f, 0f, 0f,  1f, 0f, 0f,  0f, 1f, 0f
        )
        val norms = floatArrayOf(
            0f, 0f, 1f,  0f, 0f, 1f,  0f, 0f, 1f,
            0f, 0f, 1f,  0f, 0f, 1f,  0f, 0f, 1f
        )
        val idx = intArrayOf(0, 1, 2, 3, 4, 5)
        val triMesh = MeshData(vertices = verts, normals = norms, uvs = FloatArray(12), indices = idx)

        val sameA = SceneNode(name = "Same_A", nodeType = NodeType.MESH, mesh = triMesh, material = MaterialData(baseColor = 0xFFFF0000L))
        val sameB = SceneNode(name = "Same_B", nodeType = NodeType.MESH, mesh = triMesh, material = MaterialData(baseColor = 0xFFFF0000L))
        val resSame = UniversalMeshJoinEngine.joinNodes(listOf(sameA, sameB), listOf(sameA, sameB), "Welded_Same", weldTol = 0.01f)
        assertTrue(resSame.ok)
        assertEquals("Identical position/color/normal must weld from 6 down to 3 vertices", 3, resSame.vertexCount)

        val diffB = SceneNode(name = "Diff_B", nodeType = NodeType.MESH, mesh = triMesh, material = MaterialData(baseColor = 0xFF0000FFL))
        val resDiff = UniversalMeshJoinEngine.joinNodes(listOf(sameA, diffB), listOf(sameA, diffB), "Welded_Diff", weldTol = 0.01f)
        assertTrue(resDiff.ok)
        assertEquals("Distinct colors must NOT weld across color seam", 6, resDiff.vertexCount)
    }

    @Test
    fun testAutoRigAssemblyFullMultiPartHumanoid() {
        val script = """
            import dpy
            dpy.box(0.38, 0.52, 0.24, name='Hero_Torso', pos=(0.0, 1.15, 0.0), color='#3B82F6')
            dpy.box(0.28, 0.28, 0.28, name='Hero_Head', pos=(0.0, 1.62, 0.0), color='#F5CBA7')
            dpy.box(0.34, 0.20, 0.22, name='Hero_Hips', pos=(0.0, 0.84, 0.0), color='#1E293B')
            dpy.box(0.14, 0.65, 0.14, name='Hero_Leg_L', pos=(-0.11, 0.44, 0.0), color='#1E293B')
            dpy.box(0.14, 0.65, 0.14, name='Hero_Leg_R', pos=(0.11, 0.44, 0.0), color='#1E293B')
            dpy.box(0.14, 0.10, 0.24, name='Hero_Foot_L', pos=(-0.11, 0.05, 0.05), color='#7C2D12')
            dpy.box(0.14, 0.10, 0.24, name='Hero_Foot_R', pos=(0.11, 0.05, 0.05), color='#7C2D12')
            dpy.box(0.50, 0.13, 0.13, name='Hero_Arm_L', pos=(-0.44, 1.32, 0.0), color='#3B82F6')
            dpy.box(0.50, 0.13, 0.13, name='Hero_Arm_R', pos=(0.44, 1.32, 0.0), color='#3B82F6')
            dpy.box(0.10, 0.10, 0.10, name='Hero_Tool_Hammer', pos=(0.75, 1.32, 0.0), color='#94A3B8')
            dpy.auto_rig_assembly(prefix='Hero_', name='Hero_Rig', template='HUMAN', voxel_res=28, exclude=['Tool'])
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Auto-rig assembly script failed: ${res.error}", res.ok)
        assertTrue("Expected AUTO_RIG_ASSEMBLY[OK]: ${res.logs}", res.logs.any { it.contains("AUTO_RIG_ASSEMBLY[OK][Hero_Rig]") })

        val rigged = res.scene.nodes.firstOrNull { it.name == "Hero_Rig" }
        assertNotNull("Rigged assembly node must exist", rigged)
        assertNotNull("Excluded tool must remain unmerged", res.scene.nodes.firstOrNull { it.name == "Hero_Tool_Hammer" })
        assertNull("Original Hero_Torso must be removed", res.scene.nodes.firstOrNull { it.name == "Hero_Torso" })

        val skel = rigged!!.skeleton
        assertNotNull("Skeleton must be attached", skel)
        assertTrue("Humanoid skeleton must have >= 15 bones (got ${skel!!.bones.size})", skel.bones.size >= 15)
        assertTrue("DQS must be enabled", rigged.useDualQuaternionSkinning)

        val mesh = rigged.mesh!!
        assertTrue("Joint weights must be populated", mesh.jointWeights.size == mesh.vertexCount * 4)
        var nonZeroWeightVerts = 0
        for (v in 0 until mesh.vertexCount) {
            val sum = mesh.jointWeights[v * 4] + mesh.jointWeights[v * 4 + 1] +
                mesh.jointWeights[v * 4 + 2] + mesh.jointWeights[v * 4 + 3]
            if (abs(sum - 1f) < 0.05f) nonZeroWeightVerts++
        }
        assertTrue("All vertices should carry normalized skin weights ($nonZeroWeightVerts / ${mesh.vertexCount})", nonZeroWeightVerts == mesh.vertexCount)

        val report = AutoRigEngine.verifyRig(rigged)
        assertTrue("Rig report must be valid: ${report.summary}", report.boneCount >= 15 && report.hasFootBones)
    }

    @Test
    fun testExtremeAndEmptyInputsFailGracefully() {
        val emptyRes = UniversalMeshJoinEngine.resolveAssemblyNodes(emptyList(), prefix = "Ghost_")
        assertTrue(emptyRes.isEmpty())
        val joinEmpty = UniversalMeshJoinEngine.joinNodes(emptyList(), emptyList(), "Empty_Out")
        assertFalse(joinEmpty.ok)
        assertNull(joinEmpty.joinedNode)

        val script = """
            import dpy
            dpy.join_parts(prefix='NoSuchPrefix_', name='Ghost_Join')
            dpy.auto_rig_assembly(parts=['MissingA', 'MissingB'], name='Ghost_Rig', template='DRAGON', voxel_res=999, weld_tol=-5.0)
        """.trimIndent()
        val sRes = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Missing parts must fail gracefully without throwing: ${sRes.error}", sRes.ok)
        assertTrue("Expected JOIN_PARTS[FAIL]: ${sRes.logs}", sRes.logs.any { it.contains("JOIN_PARTS[FAIL][Ghost_Join]") })
        assertTrue("Expected AUTO_RIG_ASSEMBLY[FAIL]: ${sRes.logs}", sRes.logs.any { it.contains("AUTO_RIG_ASSEMBLY[FAIL][Ghost_Rig]") })
        assertNull(sRes.scene.nodes.firstOrNull { it.name == "Ghost_Join" })
        assertNull(sRes.scene.nodes.firstOrNull { it.name == "Ghost_Rig" })
    }

    @Test
    fun testCheckpointRollbackRevertsJoinAndAutoRig() {
        val script = """
            import dpy
            dpy.box(0.5, 0.8, 0.4, name='M_Body', pos=(0.0, 0.9, 0.0))
            dpy.box(0.3, 0.3, 0.3, name='M_Head', pos=(0.0, 1.5, 0.0))
            dpy.box(0.2, 0.6, 0.2, name='M_Leg', pos=(0.0, 0.3, 0.0))
            dpy.checkpoint('before_join_rig')
            dpy.auto_rig_assembly(prefix='M_', name='M_Rig', template='HUMAN', voxel_res=24)
            dpy.rollback('before_join_rig')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Rollback failed: ${res.error}", res.ok)
        assertNull("Rollback must remove M_Rig", res.scene.nodes.firstOrNull { it.name == "M_Rig" })
        assertNotNull("Rollback must restore M_Body", res.scene.nodes.firstOrNull { it.name == "M_Body" })
        assertNotNull("Rollback must restore M_Head", res.scene.nodes.firstOrNull { it.name == "M_Head" })
        assertNotNull("Rollback must restore M_Leg", res.scene.nodes.firstOrNull { it.name == "M_Leg" })
    }

    @Test
    fun testStaticGuardrailsPhase12A() {
        assertEquals("dpy API registry must stay at 280", 280, DpyApiRegistry.allCommands.size)
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val coreText = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt").readText()
        val skillsText = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt").readText()
        val joinEngineText = File(root, "app/src/main/java/com/example/engine/model/UniversalMeshJoinEngine.kt").readText()

        assertEquals("Must preserve exactly 280 py_bind calls", 280, Regex("""\bpy_bind\(""").findAll(cppJni).count())
        for (fn in listOf("def shot_list(", "def squash_stretch(", "def animate_arc(", "def living_idle(", "def join_parts(", "def auto_rig_assembly(")) {
            assertTrue("pocketpy_jni.cpp missing $fn", cppJni.contains(fn))
        }

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals("Sub-skills count must stay at 11", 11, subSkills.size)
        assertTrue(
            "Knowledge Core must contain <UNIVERSAL_MULTI_PART_JOIN_AND_AUTORIG>",
            DraftRigAiKnowledgeCore.buildKnowledgeCore().contains("<UNIVERSAL_MULTI_PART_JOIN_AND_AUTORIG>")
        )
        assertTrue(
            "draftrig-character-rigging must document join_parts and auto_rig_assembly",
            subSkills.any {
                it.zipPath.contains("draftrig-character-rigging") &&
                    it.markdown.contains("join_parts") &&
                    it.markdown.contains("auto_rig_assembly")
            }
        )

        val bannedBrands = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreText + "\n" + skillsText + "\n" + joinEngineText).lowercase()
        val hits = bannedBrands.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected standalone brand hits found: $hits", hits.isEmpty())
    }
}
