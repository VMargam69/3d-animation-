package com.example.engine.model

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DpyApiRegistry
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase10CSubdivCreaseTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun makeUnitCube(): MeshData = PrimitiveMeshFactory.createCube(1f)

    private fun maxCornerRadius(mesh: MeshData): Float {
        var maxR = 0f
        for (i in 0 until mesh.vertexCount) {
            val x = mesh.vertices[i * 3]
            val y = mesh.vertices[i * 3 + 1]
            val z = mesh.vertices[i * 3 + 2]
            val r = sqrt(x * x + y * y + z * z)
            if (r > maxR) maxR = r
        }
        return maxR
    }

    private fun bboxSize(mesh: MeshData): Triple<Float, Float, Float> {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until mesh.vertexCount) {
            val x = mesh.vertices[i * 3]
            val y = mesh.vertices[i * 3 + 1]
            val z = mesh.vertices[i * 3 + 2]
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
        }
        return Triple(maxX - minX, maxY - minY, maxZ - minZ)
    }

    private fun maxAbsExtentAtRegion(mesh: MeshData, top: Boolean): Float {
        var maxHoriz = 0f
        for (i in 0 until mesh.vertexCount) {
            val x = mesh.vertices[i * 3]
            val y = mesh.vertices[i * 3 + 1]
            val z = mesh.vertices[i * 3 + 2]
            val matches = if (top) y > 0.30f else y < -0.30f
            if (matches) {
                val h = maxOf(abs(x), abs(z))
                if (h > maxHoriz) maxHoriz = h
            }
        }
        return maxHoriz
    }

    private fun maxCornerRadiusAtBand(mesh: MeshData, top: Boolean): Float {
        var maxR = 0f
        for (i in 0 until mesh.vertexCount) {
            val x = mesh.vertices[i * 3]
            val y = mesh.vertices[i * 3 + 1]
            val z = mesh.vertices[i * 3 + 2]
            val matches = if (top) y > 0.25f else y < -0.25f
            if (matches) {
                val r = sqrt(x * x + y * y + z * z)
                if (r > maxR) maxR = r
            }
        }
        return maxR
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
    fun creaseZeroRoundsCubeWhileCreaseOnePreservesExactSharpCorners() {
        val cube = makeUnitCube()
        val smoothRes = NativeSubdivCreaseBridge.subdivideWithCrease(
            mesh = cube,
            levels = 2,
            crease = 0.0f,
            angleDeg = 35f,
            limitSurface = true
        )
        val sharpRes = NativeSubdivCreaseBridge.subdivideWithCrease(
            mesh = cube,
            levels = 2,
            crease = 1.0f,
            angleDeg = 35f,
            limitSurface = true
        )

        assertAllFiniteUnitNormals(smoothRes.mesh)
        assertAllFiniteUnitNormals(sharpRes.mesh)
        assertTrue("Subdiv level 2 should increase triangle count", smoothRes.outputTris > cube.triangleCount * 4)

        val smoothR = maxCornerRadius(smoothRes.mesh)
        val sharpR = maxCornerRadius(sharpRes.mesh)
        val (sharpW, sharpH, sharpD) = bboxSize(sharpRes.mesh)
        val (smoothW, _, _) = bboxSize(smoothRes.mesh)

        assertTrue("crease=0 should round corners inward (got $smoothR)", smoothR < 0.72f)
        assertTrue("crease=0 bounds should shrink inward (got $smoothW)", smoothW < 0.90f)
        assertEquals("crease=1 should preserve exact unit cube width", 1.0f, sharpW, 0.01f)
        assertEquals("crease=1 should preserve exact unit cube height", 1.0f, sharpH, 0.01f)
        assertEquals("crease=1 should preserve exact unit cube depth", 1.0f, sharpD, 0.01f)
        assertEquals("crease=1 should preserve sharp corner radius sqrt(0.75)", sqrt(0.75f), sharpR, 0.01f)
    }

    @Test
    fun semiSharpCreaseAndLimitSurfaceConvergeSmoothlyBetweenZeroAndOne() {
        val cube = makeUnitCube()
        val r0 = maxCornerRadius(
            NativeSubdivCreaseBridge.subdivideWithCrease(cube, levels = 2, crease = 0.0f, limitSurface = true).mesh
        )
        val rHalfNoLimit = maxCornerRadius(
            NativeSubdivCreaseBridge.subdivideWithCrease(cube, levels = 2, crease = 0.5f, limitSurface = false).mesh
        )
        val rHalfLimit = maxCornerRadius(
            NativeSubdivCreaseBridge.subdivideWithCrease(cube, levels = 2, crease = 0.5f, limitSurface = true).mesh
        )
        val r1 = maxCornerRadius(
            NativeSubdivCreaseBridge.subdivideWithCrease(cube, levels = 2, crease = 1.0f, limitSurface = true).mesh
        )

        assertTrue(
            "crease=0.5 should sit strictly between 0.0 ($r0) and 1.0 ($r1), got $rHalfLimit",
            rHalfLimit > r0 && rHalfLimit < r1
        )

        val lvl2NoLim = NativeSubdivCreaseBridge.subdivideWithCrease(cube, levels = 2, crease = 0.0f, limitSurface = false).mesh
        val lvl2Lim = NativeSubdivCreaseBridge.subdivideWithCrease(cube, levels = 2, crease = 0.0f, limitSurface = true).mesh
        val lvl3Ref = NativeSubdivCreaseBridge.subdivideWithCrease(cube, levels = 3, crease = 0.0f, limitSurface = false).mesh
        val refR = maxCornerRadius(lvl3Ref)
        val errNoLim = abs(maxCornerRadius(lvl2NoLim) - refR)
        val errLim = abs(maxCornerRadius(lvl2Lim) - refR)
        assertTrue(
            "limit_surface=True should project closer to level-3 limit radius ($refR): errLim=$errLim vs errNoLim=$errNoLim",
            errLim < errNoLim
        )
        assertTrue(
            "limit_surface=True must keep semi-sharp vertex <= non-limit ($rHalfLimit <= $rHalfNoLimit)",
            rHalfLimit <= rHalfNoLimit
        )
    }

    @Test
    fun semanticRimAndTopRegionCreasingPreservesSelectedRegionSharply() {
        val cube = makeUnitCube()
        val topCreased = NativeSubdivCreaseBridge.subdivideWithCrease(
            mesh = cube,
            levels = 2,
            crease = 1.0f,
            angleDeg = 35f,
            region = "top",
            limitSurface = true
        )
        assertAllFiniteUnitNormals(topCreased.mesh)
        val topR = maxCornerRadiusAtBand(topCreased.mesh, top = true)
        val botR = maxCornerRadiusAtBand(topCreased.mesh, top = false)
        assertTrue("region=top should keep top corners sharper ($topR) than rounded bottom ($botR)", topR > botR + 0.08f)
        // Analytical closed creased square loop (k=2 cubic B-spline limit): midpoint = 11/24 = 0.458333...
        assertEquals("region=top top edge extent matches exact cubic B-spline limit 11/24", 11f / 24f, maxAbsExtentAtRegion(topCreased.mesh, top = true), 0.005f)
        val topMaxY = (0 until topCreased.mesh.vertexCount).maxOf { topCreased.mesh.vertices[it * 3 + 1] }
        val botMinY = (0 until topCreased.mesh.vertexCount).minOf { topCreased.mesh.vertices[it * 3 + 1] }
        assertEquals("region=top must keep top plane flat at y=0.5", 0.5f, topMaxY, 0.005f)
        assertTrue("region=top must allow uncreased bottom to round inward (minY=$botMinY)", botMinY > -0.46f)

        val rimCreased = NativeSubdivCreaseBridge.subdivideWithCrease(
            mesh = cube,
            levels = 2,
            crease = 1.0f,
            angleDeg = 35f,
            region = "rim",
            limitSurface = true
        )
        assertAllFiniteUnitNormals(rimCreased.mesh)
        val (_, rimH, _) = bboxSize(rimCreased.mesh)
        assertEquals("region=rim should preserve full cube height via top+bottom rims", 1.0f, rimH, 0.01f)
    }

    @Test
    fun subdivCreaseEnforcesLevelsClampAndMaxTriangleBudget() {
        val cube = makeUnitCube()
        val clamped = NativeSubdivCreaseBridge.subdivideWithCrease(
            mesh = cube,
            levels = 99,
            crease = 5.0f,
            angleDeg = 1.0f,
            limitSurface = true
        )
        val level3 = NativeSubdivCreaseBridge.subdivideWithCrease(
            mesh = cube,
            levels = 3,
            crease = 1.0f,
            angleDeg = 5.0f,
            limitSurface = true
        )
        assertAllFiniteUnitNormals(clamped.mesh)
        assertEquals("levels=99 must clamp to level 3", level3.outputTris, clamped.outputTris)
        assertTrue("Output triangles must stay under Android cap", clamped.outputTris <= 120_000)
    }

    @Test
    fun pipeAndFunctionalSubdivCreaseWorkIdenticallyInScriptEngine() {
        val script = """
            import dpy
            p = dpy.box(1.0, 1.0, 1.0, name='PipeBox') | dpy.subdiv_crease(levels=2, crease=0.8)
            dpy.box(1.0, 1.0, 1.0, name='MyBox')
            dpy.subdiv_crease('MyBox', levels=1, crease=0.9)
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${result.error}", result.ok)
        val pipeNode = result.scene.nodes.firstOrNull { it.name == "PipeBox" }
        val funcNode = result.scene.nodes.firstOrNull { it.name == "MyBox" }
        assertTrue("PipeBox should exist with subdivided mesh", pipeNode?.mesh != null && pipeNode.mesh.triangleCount > 100)
        assertTrue("MyBox should exist with subdivided mesh", funcNode?.mesh != null && funcNode.mesh.triangleCount > 24)
        assertTrue("Expected SUBDIV_CREASE[OK] for PipeBox: ${result.logs}", result.logs.any { it.contains("SUBDIV_CREASE[OK][PipeBox]") })
        assertTrue("Expected SUBDIV_CREASE[OK] for MyBox: ${result.logs}", result.logs.any { it.contains("SUBDIV_CREASE[OK][MyBox]") })
    }

    @Test
    fun endToEndExtrudeSubdivCreasePbrLookdevAndPathTracePasses() {
        val script = """
            import dpy
            prof = dpy.rect2d(1.2, 0.8)
            obj = dpy.extrude2d(prof, height=0.45, name='CeramicBody') | dpy.subdiv_crease(2, 0.85) | dpy.mat('#F5F5F4', surface='ceramic') | dpy.align('y', dpy.MIN, 0.0)
            dpy.studio_lighting('product_softbox')
            dpy.auto_frame(obj)
            dpy.render_pathtrace(64, 64, samples=4, bounces=2)
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("End-to-end script failed: ${result.error}", result.ok)
        val body = result.scene.nodes.firstOrNull { it.name == "CeramicBody" }
        assertTrue("CeramicBody should exist with mesh", body?.mesh != null && body.mesh.triangleCount > 60)
        assertTrue("Log must confirm SUBDIV_CREASE[OK]: ${result.logs}", result.logs.any { it.contains("SUBDIV_CREASE[OK][CeramicBody]") })
        assertTrue(
            "Log must confirm path trace render completion: ${result.logs}",
            result.logs.any { it.contains("PATHTRACE_RENDER[OK]") }
        )
    }

    @Test
    fun subdivCreaseHandlesEmptyOrDegenerateMeshGracefully() {
        val emptyMesh = MeshData(
            vertices = FloatArray(0),
            normals = FloatArray(0),
            uvs = FloatArray(0),
            indices = IntArray(0)
        )
        val emptyRes = NativeSubdivCreaseBridge.subdivideWithCrease(emptyMesh, levels = 2, crease = 0.75f)
        assertEquals(0, emptyRes.outputTris)
        assertEquals(0, emptyRes.creasedEdges)

        val degenMesh = MeshData(
            vertices = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            normals = floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f),
            uvs = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f),
            indices = intArrayOf(0, 1, 2)
        )
        val degenRes = NativeSubdivCreaseBridge.subdivideWithCrease(degenMesh, levels = 2, crease = 0.5f)
        assertEquals(0, degenRes.creasedEdges)
    }

    @Test
    fun phase10CGuardrailsPreserveApiSyncSkillsAndNoBrandNames() {
        assertEquals("dpy API registry must stay at 285", 285, DpyApiRegistry.allCommands.size)
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val subdivCpp = File(root, "app/src/main/cpp/subdiv_crease_engine.cpp").readText()
        val cmake = File(root, "app/src/main/cpp/CMakeLists.txt").readText()
        val coreText = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt").readText()
        val skillsText = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt").readText()

        assertEquals("Must preserve exactly 285 py_bind calls", 285, Regex("""\bpy_bind\(""").findAll(cppJni).count())
        assertTrue("pocketpy_jni.cpp missing def subdiv_crease(", cppJni.contains("def subdiv_crease("))
        assertTrue("CMakeLists.txt missing subdiv_crease_engine.cpp", cmake.contains("subdiv_crease_engine.cpp"))
        assertTrue(
            "subdiv_crease_engine.cpp missing JNI export",
            subdivCpp.contains("Java_com_example_engine_model_NativeSubdivCreaseBridge_nativeSubdivCrease")
        )

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals("Sub-skills count must stay at 11", 11, subSkills.size)
        assertTrue(
            "Knowledge Core must contain <CREASED_SUBDIVISION_SURFACES>",
            DraftRigAiKnowledgeCore.buildKnowledgeCore().contains("<CREASED_SUBDIVISION_SURFACES>")
        )
        assertTrue(
            "draftrig-modeling-recipes must mention subdiv_crease",
            subSkills.any { it.zipPath.contains("draftrig-modeling-recipes") && it.markdown.contains("subdiv_crease") }
        )

        val bannedBrands = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreText + "\n" + skillsText + "\n" + subdivCpp).lowercase()
        val hits = bannedBrands.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected third-party brand hits found: $hits", hits.isEmpty())
    }
}
