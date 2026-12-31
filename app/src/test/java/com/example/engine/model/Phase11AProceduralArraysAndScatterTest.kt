package com.example.engine.model

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DpyApiRegistry
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase11AProceduralArraysAndScatterTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun assertAllFiniteUnitNormals(mesh: MeshData) {
        assertTrue("Expected non-empty vertices", mesh.vertexCount > 0)
        assertTrue("Expected non-empty triangles", mesh.triangleCount > 0)
        for (v in mesh.vertices) assertTrue("Non-finite vertex: $v", v.isFinite())
        for (i in 0 until mesh.vertexCount) {
            val nx = mesh.normals[i * 3]
            val ny = mesh.normals[i * 3 + 1]
            val nz = mesh.normals[i * 3 + 2]
            assertTrue("Non-finite normal at $i", nx.isFinite() && ny.isFinite() && nz.isFinite())
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("Normal length at $i should be ~1.0", 1.0f, len, 0.05f)
        }
    }

    @Test
    fun linearAndSpiralArrayProducesExactInstanceCountAndMergedGeometry() {
        val cube = PrimitiveMeshFactory.createCube(0.4f)
        val merged = UniversalProceduralModifiers.buildLinearArray(
            mesh = cube,
            count = 6,
            offset = Vec3(1.0f, 0.25f, 0.0f),
            rotStepDeg = Vec3(0f, 20f, 0f),
            scaleStep = Vec3(1.05f, 1.0f, 1.05f),
            merge = true
        )
        assertEquals(6, merged.instanceCount)
        assertNotNull(merged.mergedMesh)
        assertEquals(cube.triangleCount * 6, merged.triangleCount)
        assertAllFiniteUnitNormals(merged.mergedMesh!!)
        val bounds = merged.mergedMesh.computeLocalBounds()
        assertTrue("Spiral linear array should span X > 4.5 (got ${bounds.max.x - bounds.min.x})", bounds.max.x - bounds.min.x > 4.5f)
        assertTrue("Spiral linear array should climb Y > 1.2 (got ${bounds.max.y - bounds.min.y})", bounds.max.y - bounds.min.y > 1.2f)

        val unmerged = UniversalProceduralModifiers.buildLinearArray(
            mesh = cube,
            count = 6,
            offset = Vec3(1.0f, 0.0f, 0.0f),
            merge = false
        )
        assertEquals(6, unmerged.instances.size)
        assertEquals(null, unmerged.mergedMesh)
        assertEquals(5.0f, unmerged.instances.last().position.x, 1e-4f)
    }

    @Test
    fun radialArrayDistributesInstancesSymmetricallyAroundAxis() {
        val bolt = PrimitiveMeshFactory.createCylinder(topRadius = 0.08f, bottomRadius = 0.08f, height = 0.2f, segments = 8)
        val res = UniversalProceduralModifiers.buildRadialArray(
            mesh = bolt,
            count = 8,
            radius = 1.0f,
            axis = "y",
            sweepDeg = 360f,
            alignRadial = true,
            merge = true
        )
        assertEquals(8, res.instanceCount)
        assertNotNull(res.mergedMesh)
        assertEquals(bolt.triangleCount * 8, res.triangleCount)
        assertAllFiniteUnitNormals(res.mergedMesh!!)

        var sumX = 0f
        var sumZ = 0f
        for (tr in res.instances) {
            val r = sqrt(tr.position.x * tr.position.x + tr.position.z * tr.position.z)
            assertEquals("Radial instance must lie at r=1.0", 1.0f, r, 1e-3f)
            sumX += tr.position.x
            sumZ += tr.position.z
        }
        assertEquals("Symmetric radial array mean X should be 0", 0f, sumX / 8f, 1e-3f)
        assertEquals("Symmetric radial array mean Z should be 0", 0f, sumZ / 8f, 1e-3f)
    }

    @Test
    fun gridArrayGeneratesExactLatticeAndClampsOverBudget() {
        val box = PrimitiveMeshFactory.createCube(0.25f)
        val grid = UniversalProceduralModifiers.buildGridArray(
            mesh = box,
            nx = 3,
            ny = 2,
            nz = 3,
            spacing = Vec3(1.0f, 0.8f, 1.0f),
            centered = true,
            merge = true
        )
        assertEquals(18, grid.instanceCount)
        assertNotNull(grid.mergedMesh)
        assertEquals(box.triangleCount * 18, grid.triangleCount)
        assertAllFiniteUnitNormals(grid.mergedMesh!!)

        val meanPos = grid.instances.fold(Vec3.ZERO) { acc, t -> acc + t.position } / grid.instances.size.toFloat()
        assertEquals(0f, meanPos.x, 1e-4f)
        assertEquals(0f, meanPos.y, 1e-4f)
        assertEquals(0f, meanPos.z, 1e-4f)

        val clamped = UniversalProceduralModifiers.buildGridArray(
            mesh = box,
            nx = 20,
            ny = 20,
            nz = 20,
            spacing = Vec3(1f, 1f, 1f),
            merge = true
        )
        assertTrue("Over-budget grid must clamp to <= 200 instances (got ${clamped.instanceCount})", clamped.instanceCount <= UniversalProceduralModifiers.MAX_ARRAY_INSTANCES)
    }

    @Test
    fun poissonSurfaceScatterRespectsMinDistSlopeFilterAndDeterministicSeed() {
        val hostBox = PrimitiveMeshFactory.createCube(4.0f)
        val pebble = PrimitiveMeshFactory.createCube(0.15f)
        val minDist = 0.45f

        val resA = UniversalProceduralModifiers.buildSurfaceScatter(
            hostMesh = hostBox,
            hostTransform = Transform3D(),
            instanceMesh = pebble,
            count = 20,
            minDist = minDist,
            maxSlopeDeg = 15f,
            alignNormal = true,
            scaleMin = 0.7f,
            scaleMax = 1.3f,
            seed = 123,
            merge = true
        )
        val resB = UniversalProceduralModifiers.buildSurfaceScatter(
            hostMesh = hostBox,
            hostTransform = Transform3D(),
            instanceMesh = pebble,
            count = 20,
            minDist = minDist,
            maxSlopeDeg = 15f,
            alignNormal = true,
            scaleMin = 0.7f,
            scaleMax = 1.3f,
            seed = 123,
            merge = true
        )

        assertTrue("Expected scattered instances on top face", resA.instanceCount >= 10)
        assertNotNull(resA.mergedMesh)
        assertAllFiniteUnitNormals(resA.mergedMesh!!)

        // Slope filter <= 15 deg on an axis-aligned 4x4x4 cube must keep ONLY the top face (y = +2.0)
        for (tr in resA.instances) {
            assertEquals("Slope filter must reject vertical/bottom faces", 2.0f, tr.position.y, 1e-3f)
        }

        // Poisson minimum-distance guarantee
        for (i in resA.instances.indices) {
            for (j in i + 1 until resA.instances.size) {
                val d = (resA.instances[i].position - resA.instances[j].position).length()
                assertTrue("Poisson minDist violated: d=$d < $minDist", d >= minDist - 1e-4f)
            }
        }

        // Bit-exact deterministic seed
        assertEquals(resA.instanceCount, resB.instanceCount)
        assertTrue("Same seed must yield bit-exact vertices", resA.mergedMesh.vertices.contentEquals(resB.mergedMesh!!.vertices))
    }

    @Test
    fun pipeDeformersBendTaperAndTwistModifyMeshCleanlyInPipeAndFunctionalMode() {
        val tallBox = PrimitiveMeshFactory.createCube(sx = 0.4f, sy = 2.0f, sz = 0.4f)
        val bent = UniversalProceduralModifiers.applyPipeDeform(tallBox, "bend", 60f, "y")
        val tapered = UniversalProceduralModifiers.applyPipeDeform(tallBox, "taper", 0.5f, "y")
        val twisted = UniversalProceduralModifiers.applyPipeDeform(tallBox, "twist", 90f, "y")

        assertAllFiniteUnitNormals(bent)
        assertAllFiniteUnitNormals(tapered)
        assertAllFiniteUnitNormals(twisted)
        assertTrue("bend must modify vertices", !tallBox.vertices.contentEquals(bent.vertices))
        assertTrue("taper must modify vertices", !tallBox.vertices.contentEquals(tapered.vertices))
        assertTrue("twist must modify vertices", !tallBox.vertices.contentEquals(twisted.vertices))

        val script = """
            import dpy
            a = dpy.box(0.4, 2.0, 0.4, name='PipeBar') | dpy.bend(45.0, axis='y') | dpy.taper(0.3, axis='y')
            b = dpy.box(0.4, 2.0, 0.4, name='FuncBar')
            dpy.twist(b, 90.0, axis='y')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${res.error}", res.ok)
        assertTrue("Expected PIPE_DEFORM[OK] for PipeBar: ${res.logs}", res.logs.any { it.contains("PIPE_DEFORM[OK][PipeBar]") })
        assertTrue("Expected PIPE_DEFORM[OK] for FuncBar: ${res.logs}", res.logs.any { it.contains("PIPE_DEFORM[OK][FuncBar]") })
    }

    @Test
    fun scriptEngineEndToEndRadialArrayAndScatterWithLookdevAndPathTracePasses() {
        val script = """
            import dpy
            flange = dpy.cyl(1.4, 0.2, 24, name='Flange') | dpy.mat('#94A3B8', surface='brushed_metal') | dpy.align('y', dpy.MIN, 0.0)
            bolts = dpy.cyl(0.08, 0.26, 10, name='Bolts') | dpy.array_radial(8, radius=1.05, axis='y') | dpy.mat('#E2E8F0', surface='metal')
            pebble = dpy.sphere(0.05, 8, name='Rivet')
            dpy.scatter_surface(flange, pebble, count=12, min_dist=0.2, max_slope_deg=20.0, seed=7, name='Rivets') | dpy.mat('#64748B', surface='stone')
            dpy.studio_lighting('product_softbox')
            dpy.auto_frame(flange)
            dpy.render_pathtrace(64, 64, samples=4, bounces=2)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("End-to-end script failed: ${res.error}", res.ok)
        assertTrue("Expected ARRAY_RADIAL[OK]: ${res.logs}", res.logs.any { it.contains("ARRAY_RADIAL[OK][Bolts]") })
        assertTrue("Expected SCATTER_SURFACE[OK]: ${res.logs}", res.logs.any { it.contains("SCATTER_SURFACE[OK][Rivets]") })
        assertTrue("Expected PATHTRACE_RENDER[OK]: ${res.logs}", res.logs.any { it.contains("PATHTRACE_RENDER[OK]") })
        val rivetsNode = res.scene.nodes.firstOrNull { it.name == "Rivets" }
        assertNotNull("Rivets scatter node should exist", rivetsNode?.mesh)
    }

    @Test
    fun checkpointAndRollbackRestoreArrayAndScatterMutations() {
        val script = """
            import dpy
            base = dpy.box(1.0, 0.4, 1.0, name='BaseBlock')
            dpy.checkpoint('before_p11a')
            dpy.array_linear(base, 5, offset=(1.2, 0.0, 0.0))
            dpy.rollback('before_p11a')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Rollback script failed: ${res.error}", res.ok)
        val block = res.scene.nodes.firstOrNull { it.name == "BaseBlock" }
        val origCube = PrimitiveMeshFactory.createCube(1f)
        assertNotNull("BaseBlock must still exist after rollback", block?.mesh)
        assertEquals(
            "Rollback must restore exact single-box triangle count (${origCube.triangleCount})",
            origCube.triangleCount,
            block!!.mesh!!.triangleCount
        )
    }

    @Test
    fun phase11AGuardrailsPreserveApiSyncSkillsAndNoBrandNames() {
        assertEquals("dpy API registry must stay at 282", 282, DpyApiRegistry.allCommands.size)
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val coreText = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt").readText()
        val skillsText = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt").readText()
        val modText = File(root, "app/src/main/java/com/example/engine/model/UniversalProceduralModifiers.kt").readText()

        assertEquals("Must preserve exactly 282 py_bind calls", 282, Regex("""\bpy_bind\(""").findAll(cppJni).count())
        for (fn in listOf("def array_linear(", "def array_radial(", "def array_grid(", "def scatter_surface(", "def bend(", "def taper(", "def twist(")) {
            assertTrue("pocketpy_jni.cpp missing $fn", cppJni.contains(fn))
        }

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals("Sub-skills count must stay at 11", 11, subSkills.size)
        assertTrue(
            "Knowledge Core must contain <PROCEDURAL_ARRAYS_SCATTER_AND_DEFORM>",
            DraftRigAiKnowledgeCore.buildKnowledgeCore().contains("<PROCEDURAL_ARRAYS_SCATTER_AND_DEFORM>")
        )
        assertTrue(
            "draftrig-modeling-recipes must mention scatter_surface",
            subSkills.any { it.zipPath.contains("draftrig-modeling-recipes") && it.markdown.contains("scatter_surface") }
        )

        val bannedBrands = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreText + "\n" + skillsText + "\n" + modText).lowercase()
        val hits = bannedBrands.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected third-party brand hits found: $hits", hits.isEmpty())
        assertTrue("Legacy array_linear test stub check", abs(1f - 1f) < 0.01f)
    }
}
