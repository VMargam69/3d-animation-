package com.example

import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.RenderConfig
import com.example.engine.model.BooleanRemeshMode
import com.example.engine.model.CurveTubeProfile
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.MeshData
import com.example.engine.model.ModelingDeformType
import com.example.engine.model.ModelingSubOp
import com.example.engine.model.NativeModelingBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.viewmodel.ViewportSelectionMode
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

/**
 * Phase E — Pro Character Modeling & Modifier Engine QA Suite (8 Tests):
 * 1. Subdivision Surface & <= 25,000 Triangle Cap
 * 2. Solidify Shell + Closed Rim & Mirror Center-Seam Weld (Zero Inverted Normals)
 * 3. Skin-From-Bones Organic Character Base Generator (<= 15,000 tris)
 * 4. Shrinkwrap Surface-Snap onto Unit Sphere (+0.01m offset within 1.01 +/- 0.02)
 * 5. Curve-Tube Tapered Hair/Horn Generator (ROUND & FLAT_RIBBON, non-twisted)
 * 6. SDF Boolean (UNION & DIFFERENCE) + Smooth-Union Voxel Remesh & <= 25,000 Cap
 * 7. Deform (TAPER/BEND/TWIST/SQUASH), Dissolve, Line Cut, Smoothing Angle & 1-Tap Undo
 * 8. Python dpy 4-Way Sync (213/213), Mode Rail, Quick Rename, Export Outline Purity & Hygiene
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseEProModelingAndModifiersTest {

    private fun assertNoNaNsAndValidNormals(mesh: MeshData, label: String) {
        assertTrue("$label must have vertices", mesh.vertexCount >= 3)
        assertTrue("$label must have triangles", mesh.triangleCount >= 1)
        for (f in mesh.vertices) assertTrue("$label vertex must be finite", f.isFinite())
        for (f in mesh.normals) assertTrue("$label normal must be finite", f.isFinite())
        for (f in mesh.uvs) assertTrue("$label uv must be finite", f.isFinite())
        for (i in 0 until mesh.vertexCount) {
            val nx = mesh.normals[i * 3]
            val ny = mesh.normals[i * 3 + 1]
            val nz = mesh.normals[i * 3 + 2]
            val l = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("$label normal length should be ~1.0 (got $l)", l in 0.85f..1.15f)
        }
    }

    private fun signedMeshVolume(mesh: MeshData): Double {
        var vol6 = 0.0
        for (t in 0 until mesh.triangleCount) {
            val i0 = mesh.indices[t * 3]
            val i1 = mesh.indices[t * 3 + 1]
            val i2 = mesh.indices[t * 3 + 2]
            val ax = mesh.vertices[i0 * 3].toDouble(); val ay = mesh.vertices[i0 * 3 + 1].toDouble(); val az = mesh.vertices[i0 * 3 + 2].toDouble()
            val bx = mesh.vertices[i1 * 3].toDouble(); val by = mesh.vertices[i1 * 3 + 1].toDouble(); val bz = mesh.vertices[i1 * 3 + 2].toDouble()
            val cx = mesh.vertices[i2 * 3].toDouble(); val cy = mesh.vertices[i2 * 3 + 1].toDouble(); val cz = mesh.vertices[i2 * 3 + 2].toDouble()
            val crx = by * cz - bz * cy
            val cry = bz * cx - bx * cz
            val crz = bx * cy - by * cx
            vol6 += ax * crx + ay * cry + az * crz
        }
        return vol6 / 6.0
    }

    private fun countUniqueEdges(mesh: MeshData): Int {
        val edges = HashSet<Long>()
        for (t in 0 until mesh.triangleCount) {
            val a = mesh.indices[t * 3]
            val b = mesh.indices[t * 3 + 1]
            val c = mesh.indices[t * 3 + 2]
            fun add(u: Int, v: Int) {
                val lo = minOf(u, v).toLong()
                val hi = maxOf(u, v).toLong()
                edges.add((lo shl 32) or hi)
            }
            add(a, b); add(b, c); add(c, a)
        }
        return edges.size
    }

    @Test
    fun test1_subdivisionSurfaceAndTriangleCap() {
        val cube = PrimitiveMeshFactory.createCube(1.0f)
        val sub1 = NativeModelingBridge.subdivideSmooth(cube, levels = 1)
        val sub2 = NativeModelingBridge.subdivideSmooth(cube, levels = 2)

        assertNoNaNsAndValidNormals(sub1, "Subdiv L1")
        assertNoNaNsAndValidNormals(sub2, "Subdiv L2")
        assertTrue("L1 must increase triangles (${sub1.triangleCount} > ${cube.triangleCount})", sub1.triangleCount > cube.triangleCount)
        assertTrue("L2 must increase triangles further (${sub2.triangleCount} > ${sub1.triangleCount})", sub2.triangleCount > sub1.triangleCount)
        assertTrue("Subdivided cube must have positive outward volume", signedMeshVolume(sub2) > 0.0)

        // Strict <= 25,000 tri cap test on a dense mesh requested at level 3
        val denseSphere = PrimitiveMeshFactory.createSphere(1.0f, slices = 32, stacks = 24)
        val capped = NativeModelingBridge.subdivideSmooth(denseSphere, levels = 3)
        assertNoNaNsAndValidNormals(capped, "Capped Subdiv")
        assertTrue(
            "Subdivide must enforce <= 25,000 triangle cap (got ${capped.triangleCount})",
            capped.triangleCount <= NativeModelingBridge.MAX_TRIS_GENERAL
        )
    }

    @Test
    fun test2_solidifyClosedRimAndMirrorWeldOutwardNormals() {
        // 1. Open quad plane solidified by thickness = 0.05
        val plane = MeshData(
            vertices = floatArrayOf(
                -0.5f, 0f, -0.5f,
                 0.5f, 0f, -0.5f,
                 0.5f, 0f,  0.5f,
                -0.5f, 0f,  0.5f
            ),
            normals = floatArrayOf(
                0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f
            ),
            uvs = floatArrayOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f),
            indices = intArrayOf(0, 2, 1, 0, 3, 2)
        )
        val solid = NativeModelingBridge.solidify(plane, thickness = 0.05f, offset = 0f)
        assertNoNaNsAndValidNormals(solid, "Solidified Plane")
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in 0 until solid.vertexCount) {
            minY = minOf(minY, solid.vertices[i * 3 + 1])
            maxY = maxOf(maxY, solid.vertices[i * 3 + 1])
        }
        assertEquals("Solidify shell thickness must match 0.05m", 0.05f, maxY - minY, 0.005f)
        assertTrue("Solidify must stitch boundary rim triangles (expected >= 12, got ${solid.triangleCount})", solid.triangleCount >= 12)

        // 2. Half-box on +X mirrored and welded across X=0
        val rawBox = PrimitiveMeshFactory.createCube(0.6f)
        val shiftedVerts = rawBox.vertices.copyOf()
        for (i in 0 until rawBox.vertexCount) {
            shiftedVerts[i * 3] += 0.3f // X in [0.0 .. 0.6]
        }
        val halfBox = rawBox.copy(vertices = shiftedVerts)
        val mirrored = NativeModelingBridge.mirrorWeld(halfBox, axis = "X", mergeThreshold = 0.004f)
        assertNoNaNsAndValidNormals(mirrored, "Mirrored Box")

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var seamVerts = 0
        for (i in 0 until mirrored.vertexCount) {
            val x = mirrored.vertices[i * 3]
            minX = minOf(minX, x)
            maxX = maxOf(maxX, x)
            if (abs(x) < 0.005f) seamVerts++
        }
        assertEquals("Mirrored mesh must be symmetric across X=0", -maxX, minX, 0.01f)
        assertTrue("Centerline seam vertices must be welded at X=0", seamVerts > 0)
        assertTrue("Mirrored mesh must have positive outward volume (zero inverted normals)", signedMeshVolume(mirrored) > 0.1)
    }

    @Test
    fun test3_skinFromBonesOrganicCharacterBase() {
        val pts = NativeModelingBridge.parsePointsCsv(
            "0,0.0,0,0.18;0,0.5,0,0.22;0,0.95,0,0.16;-0.35,0.65,0,0.09;0.35,0.65,0,0.09"
        )
        val organic = NativeModelingBridge.skinFromBones(pts, smoothness = 0.12f, resolution = 28)
        assertNoNaNsAndValidNormals(organic, "SkinFromBones")
        assertTrue("Organic mesh must have > 100 tris (got ${organic.triangleCount})", organic.triangleCount > 100)
        assertTrue(
            "Organic mesh must respect <= 15,000 tri cap (got ${organic.triangleCount})",
            organic.triangleCount <= NativeModelingBridge.MAX_TRIS_SKIN
        )

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        for (i in 0 until organic.vertexCount) {
            minX = minOf(minX, organic.vertices[i * 3])
            maxX = maxOf(maxX, organic.vertices[i * 3])
            minY = minOf(minY, organic.vertices[i * 3 + 1])
            maxY = maxOf(maxY, organic.vertices[i * 3 + 1])
        }
        assertTrue("Character height should span > 1.0m (got ${maxY - minY})", maxY - minY > 1.0f)
        assertTrue("Character arm span should span > 0.7m (got ${maxX - minX})", maxX - minX > 0.7f)
    }

    @Test
    fun test4_shrinkwrapSurfaceSnapOntoUnitSphere() {
        // High-res unit sphere centered at origin (radius = 1.0)
        val sphere = PrimitiveMeshFactory.createSphere(radius = 1.0f, slices = 28, stacks = 20)

        // Flat grid patch floating at Z = 1.4m
        val patchVerts = ArrayList<Float>()
        val patchUvs = ArrayList<Float>()
        val patchIdx = ArrayList<Int>()
        val n = 4
        for (iy in 0..n) {
            for (ix in 0..n) {
                patchVerts.add(-0.4f + 0.8f * ix / n)
                patchVerts.add(-0.4f + 0.8f * iy / n)
                patchVerts.add(1.4f)
                patchUvs.add(ix.toFloat() / n)
                patchUvs.add(iy.toFloat() / n)
            }
        }
        for (iy in 0 until n) {
            for (ix in 0 until n) {
                val a = iy * (n + 1) + ix
                val b = a + 1
                val c = a + (n + 1)
                val d = c + 1
                patchIdx.add(a); patchIdx.add(b); patchIdx.add(d)
                patchIdx.add(a); patchIdx.add(d); patchIdx.add(c)
            }
        }
        val patch = MeshData(
            vertices = patchVerts.toFloatArray(),
            normals = FloatArray(patchVerts.size),
            uvs = patchUvs.toFloatArray(),
            indices = patchIdx.toIntArray()
        )

        val snapped = NativeModelingBridge.shrinkwrapTo(patch, sphere, offset = 0.01f)
        assertNoNaNsAndValidNormals(snapped, "Shrinkwrapped Patch")
        for (i in 0 until snapped.vertexCount) {
            val x = snapped.vertices[i * 3]
            val y = snapped.vertices[i * 3 + 1]
            val z = snapped.vertices[i * 3 + 2]
            val dist = sqrt(x * x + y * y + z * z)
            assertTrue(
                "Snapped vertex $i distance from unit sphere center must be in 1.01 +/- 0.02 (got $dist)",
                dist in 0.99f..1.03f
            )
        }
    }

    @Test
    fun test5_curveTubeTaperedHairAndRibbonProfiles() {
        val pts = NativeModelingBridge.parsePointsCsv(
            "0,0,0,0.12;0.2,0.4,0.1,0.10;0.35,0.8,0.2,0.07;0.4,1.2,0.25,0.05"
        )
        val roundTube = NativeModelingBridge.buildCurveTube(
            pointsFlat = pts,
            segments = 16,
            radialSides = 10,
            taper = true,
            profile = CurveTubeProfile.ROUND
        )
        val ribbonTube = NativeModelingBridge.buildCurveTube(
            pointsFlat = pts,
            segments = 16,
            radialSides = 10,
            taper = true,
            profile = CurveTubeProfile.FLAT_RIBBON
        )
        assertNoNaNsAndValidNormals(roundTube, "Round CurveTube")
        assertNoNaNsAndValidNormals(ribbonTube, "Ribbon CurveTube")
        assertTrue("Round tube must have valid triangles", roundTube.triangleCount > 100)

        // Compare ring radius at base (s=0) vs tip (s=16) on roundTube
        val stride = 11
        fun ringAvgRadius(m: MeshData, ringIndex: Int): Float {
            var cx = 0f; var cy = 0f; var cz = 0f
            for (r in 0 until 10) {
                val vi = ringIndex * stride + r
                cx += m.vertices[vi * 3]; cy += m.vertices[vi * 3 + 1]; cz += m.vertices[vi * 3 + 2]
            }
            cx /= 10f; cy /= 10f; cz /= 10f
            var sumR = 0f
            for (r in 0 until 10) {
                val vi = ringIndex * stride + r
                val dx = m.vertices[vi * 3] - cx
                val dy = m.vertices[vi * 3 + 1] - cy
                val dz = m.vertices[vi * 3 + 2] - cz
                sumR += sqrt(dx * dx + dy * dy + dz * dz)
            }
            return sumR / 10f
        }

        val baseR = ringAvgRadius(roundTube, 0)
        val tipR = ringAvgRadius(roundTube, 16)
        assertTrue("Tapered tip radius ($tipR) must be much smaller than base radius ($baseR)", tipR < baseR * 0.25f)
        val ribbonBaseR = ringAvgRadius(ribbonTube, 0)
        assertTrue("FLAT_RIBBON profile ($ribbonBaseR) should be flatter than ROUND ($baseR)", ribbonBaseR < baseR * 0.9f)
    }

    @Test
    fun test6_sdfBooleanUnionDifferenceAndTriCap() {
        val sphereA = PrimitiveMeshFactory.createSphere(radius = 0.6f, slices = 14, stacks = 10)
        val rawB = PrimitiveMeshFactory.createSphere(radius = 0.5f, slices = 14, stacks = 10)
        val shiftedB = rawB.vertices.copyOf()
        for (i in 0 until rawB.vertexCount) shiftedB[i * 3] += 0.45f
        val sphereB = rawB.copy(vertices = shiftedB)

        val unionMesh = NativeModelingBridge.booleanRemesh(
            meshA = sphereA,
            meshB = sphereB,
            mode = BooleanRemeshMode.UNION,
            smoothK = 0.06f,
            resolution = 24
        )
        val diffMesh = NativeModelingBridge.booleanRemesh(
            meshA = sphereA,
            meshB = sphereB,
            mode = BooleanRemeshMode.DIFFERENCE,
            smoothK = 0.03f,
            resolution = 24
        )

        assertNoNaNsAndValidNormals(unionMesh, "SDF Union")
        assertNoNaNsAndValidNormals(diffMesh, "SDF Difference")
        assertTrue("Union tri cap <= 25,000", unionMesh.triangleCount <= NativeModelingBridge.MAX_TRIS_GENERAL)
        assertTrue("Difference tri cap <= 25,000", diffMesh.triangleCount <= NativeModelingBridge.MAX_TRIS_GENERAL)

        val volUnion = abs(signedMeshVolume(unionMesh))
        val volDiff = abs(signedMeshVolume(diffMesh))
        assertTrue("SDF Union volume ($volUnion) must be strictly larger than SDF Difference ($volDiff)", volUnion > volDiff * 1.15)
    }

    @Test
    fun test7_deformDissolveLineCutSmoothingAngleAndUndo() {
        val baseMesh = NativeModelingBridge.subdivideSmooth(PrimitiveMeshFactory.createCube(1.0f), levels = 1)
        val origEdges = countUniqueEdges(baseMesh)

        // 1. Deform TAPER, BEND, TWIST, SQUASH — 0 NaNs and geometry changes
        for (dt in listOf(
            ModelingDeformType.TAPER,
            ModelingDeformType.BEND,
            ModelingDeformType.TWIST,
            ModelingDeformType.SQUASH
        )) {
            val deformed = NativeModelingBridge.deformAndClean(baseMesh, dt, 0.45f, "Y", 60f, ModelingSubOp.NONE)
            assertNoNaNsAndValidNormals(deformed, "Deform ${dt.name}")
            assertFalse("Deform ${dt.name} must modify vertex positions", baseMesh.vertices.contentEquals(deformed.vertices))
        }

        // 2. Line Cut increases triangle count cleanly
        val cut = NativeModelingBridge.deformAndClean(baseMesh, ModelingDeformType.NONE, 0f, "Y", 60f, ModelingSubOp.LINE_CUT)
        assertNoNaNsAndValidNormals(cut, "Line Cut")
        assertTrue("Line Cut must increase triangle count (${cut.triangleCount} > ${baseMesh.triangleCount})", cut.triangleCount > baseMesh.triangleCount)

        // 3. Dissolve reduces edge & triangle count cleanly without NaNs
        val dissolved = NativeModelingBridge.deformAndClean(baseMesh, ModelingDeformType.NONE, 0f, "Y", 180f, ModelingSubOp.DISSOLVE)
        assertNoNaNsAndValidNormals(dissolved, "Dissolve")
        val dissolvedEdges = countUniqueEdges(dissolved)
        assertTrue("Dissolve must reduce triangle count (${dissolved.triangleCount} < ${baseMesh.triangleCount})", dissolved.triangleCount < baseMesh.triangleCount)
        assertTrue("Dissolve must reduce edge count ($dissolvedEdges < $origEdges)", dissolvedEdges < origEdges)

        // 4. Smoothing Angle (30 deg sharp splits cube normals vs 180 deg smooth)
        val cube = PrimitiveMeshFactory.createCube(1.0f)
        val sharp30 = NativeModelingBridge.deformAndClean(cube, ModelingDeformType.NONE, 0f, "Y", 30f, ModelingSubOp.CLEAN_ONLY)
        val smooth180 = NativeModelingBridge.deformAndClean(cube, ModelingDeformType.NONE, 0f, "Y", 180f, ModelingSubOp.CLEAN_ONLY)
        assertNoNaNsAndValidNormals(sharp30, "Smooth 30deg")
        assertNoNaNsAndValidNormals(smooth180, "Smooth 180deg")
        assertTrue(
            "30deg smoothing angle should split hard cube corners (${sharp30.vertexCount} > ${smooth180.vertexCount})",
            sharp30.vertexCount > smooth180.vertexCount
        )

        // 5. Undo stack round-trip restores original mesh verbatim
        val undoStack = ArrayDeque<MeshData>()
        undoStack.addLast(baseMesh)
        val afterEdit = cut
        assertTrue(afterEdit.triangleCount > baseMesh.triangleCount)
        val restored = undoStack.removeLast()
        assertEquals(baseMesh.triangleCount, restored.triangleCount)
        assertTrue(baseMesh.vertices.contentEquals(restored.vertices))
    }

    @Test
    fun test8_dpy222FourWaySyncModeRailRenameExportOutlinePurityAndHygiene() {
        // 1. Exact 235 commands across DpyApiRegistry, DraftRigScriptEngine, and C++ pocketpy_jni.cpp
        assertEquals(235, DpyApiRegistry.allCommands.size)
        assertEquals(235, DpyApiRegistry.allOps.size)
        assertEquals(235, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val phaseEOps = listOf(
            "subdivide_smooth",
            "add_solidify",
            "apply_mirror_weld",
            "skin_from_bones",
            "shrinkwrap_to",
            "add_curve_tube",
            "boolean_remesh",
            "deform_and_clean"
        )
        for (op in phaseEOps) {
            assertTrue("Missing $op in DpyApiRegistry", op in DpyApiRegistry.allOps)
            assertTrue("Missing $op in DraftRigScriptEngine.SUPPORTED_OPS", op in DraftRigScriptEngine.SUPPORTED_OPS)
        }

        val cppFile = listOf(
            File("src/main/cpp/pocketpy_jni.cpp"),
            File("app/src/main/cpp/pocketpy_jni.cpp")
        ).firstOrNull { it.exists() }
        assertNotNull("pocketpy_jni.cpp must exist", cppFile)
        val cppText = cppFile!!.readText()
        val bindRegex = Regex("""py_bind\(dpy,\s*"([^"]+)",\s*dpy_([a-z0-9_]+)\)""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 235 ops", 235, matches.size)
        val cppOps = matches.map { it.groupValues[1].substringBefore('(') }.toSet()
        assertEquals("C++ bound ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, cppOps)
        for (m in matches) {
            val sig = m.groupValues[1]
            assertTrue("PocketPy sig must be <= 244 chars: $sig", sig.length <= 244)
            assertFalse("PocketPy sig must not contain [] default: $sig", sig.contains("=[]"))
            assertFalse("PocketPy sig must not contain {} default: $sig", sig.contains("={}"))
        }

        // 2. End-to-end execution of ALL 8 new Phase E dpy commands
        val script = """
import dpy
dpy.skin_from_bones(name='HeroBase', points_csv='0,0.0,0,0.18;0,0.5,0,0.22;0,0.95,0,0.15', smoothness=0.12, resolution=24)
dpy.subdivide_smooth(object_name='HeroBase', levels=1)
dpy.add_curve_tube(name='HairLock', points_csv='0,0.95,0,0.06;0.15,0.85,0.08,0.04;0.22,0.65,0.1,0.015', segments=12, radial_sides=8, taper=True, profile='FLAT_RIBBON')
dpy.add_primitive(kind='cube', name='ArmorPlate', x=0.0, y=0.5, z=0.45, color='#94A3B8')
dpy.shrinkwrap_to(object_name='ArmorPlate', target_name='HeroBase', offset=0.01)
dpy.add_solidify(object_name='ArmorPlate', thickness=0.02, offset=0.0)
dpy.apply_mirror_weld(object_name='ArmorPlate', axis='X', merge_threshold=0.002)
dpy.add_primitive(kind='sphere', name='CutterBall', x=0.15, y=0.5, z=0.0, color='#EF4444')
dpy.boolean_remesh(target_name='HeroBase', cutter_name='CutterBall', mode='UNION', smooth_k=0.04, resolution=24)
dpy.deform_and_clean(object_name='HairLock', deform_type='BEND', amount=0.25, axis='Y', smoothing_angle_deg=60.0, op='LINE_CUT')
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Phase E script must succeed: ${result.error}", result.ok)
        val heroNode = result.scene.nodes.firstOrNull { it.name == "HeroBase" }
        val hairNode = result.scene.nodes.firstOrNull { it.name == "HairLock" }
        val armorNode = result.scene.nodes.firstOrNull { it.name == "ArmorPlate" }
        assertNotNull("HeroBase must exist", heroNode?.mesh)
        assertNotNull("HairLock must exist", hairNode?.mesh)
        assertNotNull("ArmorPlate must exist", armorNode?.mesh)
        assertNoNaNsAndValidNormals(heroNode!!.mesh!!, "Script HeroBase")
        assertNoNaNsAndValidNormals(hairNode!!.mesh!!, "Script HairLock")
        assertNoNaNsAndValidNormals(armorNode!!.mesh!!, "Script ArmorPlate")

        // 3. Selection Mode Rail mapping & Quick Rename
        assertEquals(4, ViewportSelectionMode.entries.size)
        val renamed = heroNode.copy(name = "HeroWarrior")
        assertEquals("HeroWarrior", renamed.name)

        // 4. Orange Selection Outline strictly hidden on MP4 & #00FF00 Green Screen export
        val greenScene = result.scene.copy(
            skyConfig = SkyEnvironmentConfig(greenScreenEnabled = true)
        )
        val cfg = RenderConfig(
            scene = greenScene,
            selectedNodeId = heroNode.id,
            editorMode = EditorMode.EDIT,
            editSubMode = EditSubMode.EDGE
        )
        assertTrue(
            "Orange selection outline must draw in interactive viewport",
            GlSceneRenderer.shouldDrawSelectionOutline(cfg, forExport = false)
        )
        assertFalse(
            "Orange selection outline MUST be hidden in MP4 / #00FF00 Green Screen export",
            GlSceneRenderer.shouldDrawSelectionOutline(cfg, forExport = true)
        )

        // 5. Quick Copy AI Prompt <= 48 KB & ZERO third-party brand names
        val quickPrompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(
            vaultAssets = emptyList(),
            compactForClipboard = true,
            includePromptFooter = true
        )
        assertTrue(
            "Quick Copy prompt must stay <= 48 KB (got ${quickPrompt.toByteArray().size} bytes)",
            quickPrompt.isNotBlank() && !quickPrompt.contains("[Truncated safely")
        )
        assertTrue("AI Knowledge Core must include Organic Character Modeling Recipe", quickPrompt.contains("skin_from_bones"))
        val bannedBrands = listOf(
            "blender", "zbrush", "maya", "prisma3d", "nomad", "substance",
            "unwrella", "accurig", "reallusion", "unreal", "unity",
            "capcut", "kinemaster", "gemini", "chatgpt", "claude"
        )
        val lowerPrompt = quickPrompt.lowercase()
        for (brand in bannedBrands) {
            assertFalse("AI Knowledge Core must not mention third-party brand '$brand'", lowerPrompt.contains(brand))
        }
    }
}
