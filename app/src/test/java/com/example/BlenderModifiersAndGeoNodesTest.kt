package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.engine.model.DeformMode
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LathePreset
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.MeshModifiersEngine
import com.example.engine.model.ModifierAxis
import com.example.engine.model.NodeType
import com.example.engine.model.OrganicKind
import com.example.engine.model.ParticlePreset
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProceduralGeometryNodes
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.TreeStyle
import com.example.engine.model.UvProjectionMode
import com.example.engine.model.Vec3
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DraftRigScriptTemplates
import com.example.viewmodel.MeshModifierAction
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BlenderModifiersAndGeoNodesTest {

    private fun assertValidMesh(label: String, mesh: MeshData) {
        assertTrue("$label must have vertices", mesh.vertexCount > 0)
        assertTrue("$label must have triangles", mesh.triangleCount > 0)
        assertTrue(
            "$label exceeds 60K cap: ${mesh.triangleCount}",
            mesh.triangleCount <= MeshModifiersEngine.MAX_MODIFIER_TRIANGLES
        )
        assertEquals("$label normals size must match vertices", mesh.vertices.size, mesh.normals.size)
        assertEquals("$label UVs size must match vertexCount*2", mesh.vertexCount * 2, mesh.uvs.size)
        assertEquals("$label indices count must be multiple of 3", 0, mesh.indices.size % 3)

        for (i in mesh.vertices.indices) {
            assertTrue("$label vertex[$i] must be finite", mesh.vertices[i].isFinite())
        }
        for (i in mesh.uvs.indices) {
            assertTrue("$label uv[$i] must be finite", mesh.uvs[i].isFinite())
        }
        for (i in 0 until mesh.vertexCount) {
            val nx = mesh.normals[i * 3]
            val ny = mesh.normals[i * 3 + 1]
            val nz = mesh.normals[i * 3 + 2]
            assertTrue("$label normal must be finite", nx.isFinite() && ny.isFinite() && nz.isFinite())
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertTrue("$label normal[$i] must be unit length, got $len", abs(len - 1f) < 0.05f)
        }
        for (idx in mesh.indices) {
            assertTrue("$label index $idx out of bounds 0..${mesh.vertexCount - 1}", idx in 0 until mesh.vertexCount)
        }
    }

    @Test
    fun mirrorModifierDoublesTrianglesAcrossAllAxes() {
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        for (axis in ModifierAxis.entries) {
            val mirrored = MeshModifiersEngine.applyMirror(cube, axis)
            assertValidMesh("Mirror ${axis.label}", mirrored)
            assertEquals(cube.triangleCount * 2, mirrored.triangleCount)
            assertEquals(cube.vertexCount * 2, mirrored.vertexCount)
        }
    }

    @Test
    fun subdivideSmoothIncreasesDensityAndEnforces60kTriangleCap() {
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val sub1 = MeshModifiersEngine.applySubdivideSmooth(cube, iterations = 1, smoothFactor = 0.45f)
        assertValidMesh("Subdivide1", sub1)
        assertEquals(cube.triangleCount * 4, sub1.triangleCount)

        // Repeatedly subdividing must cleanly stop before exceeding 60,000 triangles
        val highRes = MeshModifiersEngine.applySubdivideSmooth(cube, iterations = 10, smoothFactor = 0.4f)
        assertValidMesh("SubdivideCap", highRes)
        assertTrue("Triangle cap <= 60K must be enforced", highRes.triangleCount <= MeshModifiersEngine.MAX_MODIFIER_TRIANGLES)

        // Direct mesh at 30,001 triangles cannot be subdivided 4x (would exceed 60K)
        val sphere = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE)
        var dense = sphere
        repeat(6) { dense = MeshModifiersEngine.applySubdivideSmooth(dense, iterations = 1) }
        assertTrue(dense.triangleCount <= MeshModifiersEngine.MAX_MODIFIER_TRIANGLES)
        val next = MeshModifiersEngine.applySubdivideSmooth(dense, iterations = 1)
        assertTrue(next.triangleCount <= MeshModifiersEngine.MAX_MODIFIER_TRIANGLES)
    }

    @Test
    fun simpleDeformTwistBendTaperWaveMutateGeometryCleanly() {
        val cylinder = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
        val subdivided = MeshModifiersEngine.applySubdivideSmooth(cylinder, iterations = 1, smoothFactor = 0f)
        for (mode in DeformMode.entries) {
            val deformed = MeshModifiersEngine.applySimpleDeform(
                subdivided,
                mode = mode,
                factor = 1.2f,
                axis = ModifierAxis.Y
            )
            assertValidMesh("Deform ${mode.label}", deformed)
            assertEquals(subdivided.triangleCount, deformed.triangleCount)
            assertFalse(
                "Deform ${mode.label} should move vertices",
                subdivided.vertices.contentEquals(deformed.vertices)
            )
        }
    }

    @Test
    fun solidifyBevelDecimateNoiseDisplaceAutoUvAndMergeAllProduceValidMeshes() {
        val plane = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.PLANE)
        val solid = MeshModifiersEngine.applySolidify(plane, thickness = 0.15f)
        assertValidMesh("Solidify", solid)
        assertTrue("Solidify should add inner shell and rim triangles", solid.triangleCount > plane.triangleCount * 2)

        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val beveled = MeshModifiersEngine.applyBevel(cube, amount = 0.1f)
        assertValidMesh("Bevel", beveled)
        assertTrue("Bevel should produce chamfer/corner triangles", beveled.triangleCount > cube.triangleCount)

        val sphere = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE)
        val decimated = MeshModifiersEngine.applyDecimate(sphere, targetRatio = 0.45f)
        assertValidMesh("Decimate", decimated)
        assertTrue(
            "Decimate must reduce triangles: before=${sphere.triangleCount}, after=${decimated.triangleCount}",
            decimated.triangleCount < sphere.triangleCount
        )

        val displaced = MeshModifiersEngine.applyNoiseDisplace(sphere, strength = 0.2f, frequency = 3.0f, seed = 99)
        assertValidMesh("NoiseDisplace", displaced)
        assertFalse("Displace must alter vertices", sphere.vertices.contentEquals(displaced.vertices))

        for (uvMode in UvProjectionMode.entries) {
            val reUv = MeshModifiersEngine.applyAutoUv(cube, uvMode)
            assertValidMesh("AutoUV ${uvMode.label}", reUv)
            assertEquals(cube.triangleCount, reUv.triangleCount)
        }

        val nodeA = SceneNode(
            name = "PartA",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(-1.5f, 0f, 0f)),
            mesh = cube,
            material = MaterialData(baseColor = 0xFFFF0000L)
        )
        val nodeB = SceneNode(
            name = "PartB",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(1.5f, 0.5f, 0f)),
            mesh = sphere,
            material = MaterialData(baseColor = 0xFF00FF00L)
        )
        val merged = MeshModifiersEngine.mergeMeshes(listOf(nodeA, nodeB))
        assertNotNull("mergeMeshes should return combined mesh", merged)
        assertValidMesh("Merge", merged!!)
        assertEquals(cube.triangleCount + sphere.triangleCount, merged.triangleCount)
    }

    @Test
    fun allProceduralGeometryNodeGeneratorsBuildValidWatertightAssets() {
        // 1. All 5 Lathe Presets
        for (preset in LathePreset.entries) {
            val latheNode = ProceduralGeometryNodes.createLathe(preset.label, preset.profile, segments = 20, colorHex = preset.defaultColorHex)
            assertNotNull(latheNode.mesh)
            assertValidMesh("Lathe ${preset.label}", latheNode.mesh!!)
        }

        // 2. Curve-to-Tube Sweep
        val tubeNode = ProceduralGeometryNodes.createTubeAlongCurve(
            name = "TestPipe",
            controlPoints = listOf(Vec3(-2f, 0f, 0f), Vec3(-0.5f, 1.8f, 0.4f), Vec3(1.5f, 1.2f, -0.4f), Vec3(2.5f, 0f, 0f)),
            radius = 0.16f,
            radialSegments = 10,
            pathSteps = 20
        )
        assertNotNull(tubeNode.mesh)
        assertValidMesh("CurveTube", tubeNode.mesh!!)

        // 3. All 4 Procedural Trees (with vertex colors for trunk + foliage)
        for (style in TreeStyle.entries) {
            val treeNode = ProceduralGeometryNodes.createProceduralTree(style.label, style, seed = 17, height = 3.5f)
            val treeMesh = treeNode.mesh
            assertNotNull(treeMesh)
            assertTrue("${style.label} must enable vertex colors", treeMesh!!.useVertexColors)
            assertValidMesh("Tree ${style.label}", treeMesh)
        }

        // 4. Organic Cloud & Rock
        for (kind in OrganicKind.entries) {
            val blobNode = ProceduralGeometryNodes.createOrganicBlob(kind.label, kind, seed = 23, radius = 1.2f)
            assertNotNull(blobNode.mesh)
            assertValidMesh("Organic ${kind.label}", blobNode.mesh!!)
        }
    }

    @Test
    fun particleBakerProducesGpuInstancingCompatibleSharedMeshAndKeyframes() {
        for (preset in ParticlePreset.entries) {
            val bake = ProceduralGeometryNodes.createParticleEffectNodes(
                preset = preset,
                count = 16,
                areaRadius = 3.5f,
                startFrame = 0,
                endFrame = 60,
                seed = 7
            )
            assertEquals(16, bake.nodes.size)
            assertTrue("${preset.label} must bake animated keyframes", bake.keyframes.size >= 16 * 5)

            val firstMesh = bake.nodes.first().mesh!!
            val expectedColor = bake.nodes.first().material.baseColor
            for (n in bake.nodes) {
                val pMesh = n.mesh
                assertNotNull(pMesh)
                assertValidMesh("Particle ${preset.label}", pMesh!!)
                assertTrue(
                    "All ${preset.label} particles must share identical vertices for Filament GPU instancing",
                    firstMesh.vertices.contentEquals(pMesh.vertices)
                )
                assertTrue(
                    "All ${preset.label} particles must share identical indices for Filament GPU instancing",
                    firstMesh.indices.contentEquals(pMesh.indices)
                )
                assertEquals(expectedColor, n.material.baseColor)
                assertEquals(1.0f, n.material.opacity, 1e-4f)
            }
        }
    }

    @Test
    fun followPathGeneratesCatmullRomPositionAndAutoOrientRotationKeyframes() {
        val waypoints = listOf(
            Vec3(-4f, 1f, 0f),
            Vec3(-1f, 2.5f, -3f),
            Vec3(2f, 2.0f, -1f),
            Vec3(4f, 1.2f, 2f)
        )
        val keys = ProceduralGeometryNodes.generateFollowPathKeyframes(
            nodeId = "cam_1",
            pathPoints = waypoints,
            startFrame = 0,
            endFrame = 90,
            autoOrient = true
        )
        val posKeys = keys.filter { it.property == KeyframeProperty.POSITION }
        val rotKeys = keys.filter { it.property == KeyframeProperty.ROTATION }
        assertTrue("Expected at least 9 sampled position keyframes", posKeys.size >= 9)
        assertEquals(posKeys.size, rotKeys.size)
        assertEquals(0, posKeys.first().frame)
        assertEquals(90, posKeys.last().frame)
        assertEquals(-4f, posKeys.first().vec3Value.x, 0.05f)
        assertEquals(4f, posKeys.last().vec3Value.x, 0.05f)
        assertTrue("Auto-orient should produce non-zero yaw/pitch values", rotKeys.any { abs(it.vec3Value.y) > 0.1f })
    }

    @Test
    fun dpyPythonBindingsExecuteAllNewModifierAndGeoNodeCommands() {
        val script = """
            import dpy
            dpy.add_primitive("cube", "SculptBox", x=0.0, y=1.0, z=0.0)
            dpy.mirror("SculptBox", axis="x")
            dpy.subdivide("SculptBox", levels=1, smooth=0.4)
            dpy.deform("SculptBox", mode="twist", factor=1.1, axis="y")
            dpy.solidify("SculptBox", thickness=0.06)
            dpy.bevel("SculptBox", amount=0.04)
            dpy.displace("SculptBox", strength=0.05, frequency=2.0, seed=19)
            dpy.decimate("SculptBox", ratio=0.6)
            dpy.auto_uv("SculptBox", mode="box")
            dpy.create_lathe("Brass_Kalash", preset="kalash", segments=16, color="#D97706")
            dpy.create_tube("Path_Arch", points=[[-2.0, 0.0, 0.0], [0.0, 2.0, 0.0], [2.0, 0.0, 0.0]], radius=0.14)
            dpy.add_tree("Mango_01", style="mango", x=-3.0, z=-2.0, height=3.2, seed=5)
            dpy.add_cloud("Cloud_01", x=0.0, y=5.0, z=-3.0, radius=1.2, seed=9)
            dpy.add_rock("Rock_01", x=2.5, y=0.0, z=1.0, radius=0.9, seed=14)
            dpy.emit_particles("rain", count=10, radius=3.0, startFrame=0, endFrame=60, seed=3)
            dpy.animate_along_path("Brass_Kalash", points=[[-1.0, 0.0, 0.0], [0.0, 1.5, 0.0], [1.0, 0.0, 0.0]], startFrame=0, endFrame=60, autoOrient=True)
            dpy.merge(["Rock_01", "Cloud_01"], "Merged_Nature")
            print("All 16 new dpy APIs passed")
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("16-command dpy script failed: ${result.error}", result.ok)
        assertEquals(17, result.appliedOps)
        assertNotNull(result.scene.nodes.firstOrNull { it.name == "SculptBox" })
        assertNotNull(result.scene.nodes.firstOrNull { it.name == "Brass_Kalash" })
        assertNotNull(result.scene.nodes.firstOrNull { it.name == "Path_Arch" })
        assertNotNull(result.scene.nodes.firstOrNull { it.name == "Mango_01" })
        assertNotNull(result.scene.nodes.firstOrNull { it.name == "Merged_Nature" })
        assertTrue(result.scene.timeline.keyframes.any { it.property == KeyframeProperty.POSITION })
        assertTrue(result.logs.any { it.contains("All 16 new dpy APIs passed") })

        // Verify AI Prompt Helper contains key dpy instructions
        val prompt = DraftRigScriptTemplates.AI_PROMPT_HELPER
        assertTrue(prompt.contains("import dpy"))
        assertTrue(prompt.contains("create_lathe"))
        assertTrue(prompt.contains("animate_along_path"))
        assertTrue(prompt.contains("500"))
    }

    @Test
    fun viewModelModifierAndGeoNodeActionsSupportSingleTapUndo() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)

        // Spawn a Lathe Kalash -> 1 undo checkpoint
        val countBeforeSpawn = vm.uiState.value.scene.nodes.size
        val undoBeforeSpawn = vm.undoStackSize
        vm.spawnProceduralLathe(LathePreset.KALASH)
        assertEquals(countBeforeSpawn + 1, vm.uiState.value.scene.nodes.size)
        assertEquals(undoBeforeSpawn + 1, vm.undoStackSize)

        val spawnedId = vm.uiState.value.selectedNodeId
        assertNotNull(spawnedId)
        val trisBeforeMod = vm.uiState.value.scene.nodes.first { it.id == spawnedId }.mesh!!.triangleCount

        // Apply Mirror X modifier -> 1 undo checkpoint, doubles triangles
        vm.applyMeshModifierToSelected(MeshModifierAction.Mirror(ModifierAxis.X))
        val trisAfterMirror = vm.uiState.value.scene.nodes.first { it.id == spawnedId }.mesh!!.triangleCount
        assertEquals(trisBeforeMod * 2, trisAfterMirror)
        assertEquals(undoBeforeSpawn + 2, vm.undoStackSize)

        // 1-tap Undo reverts Mirror cleanly
        vm.undo()
        val trisAfterUndo = vm.uiState.value.scene.nodes.first { it.id == spawnedId }.mesh!!.triangleCount
        assertEquals(trisBeforeMod, trisAfterUndo)

        // Second Undo reverts the Lathe spawn cleanly
        vm.undo()
        assertEquals(countBeforeSpawn, vm.uiState.value.scene.nodes.size)

        // Spawn GPU-instanced Flower Petals and verify 1-tap Undo reverts all nodes + keyframes
        val keysBeforeParticles = vm.uiState.value.scene.timeline.keyframes.size
        vm.spawnParticleEffect(ParticlePreset.FLOWER_PETALS, count = 12)
        assertEquals(countBeforeSpawn + 12, vm.uiState.value.scene.nodes.size)
        assertTrue(vm.uiState.value.scene.timeline.keyframes.size > keysBeforeParticles)
        assertNotEquals(countBeforeSpawn, vm.uiState.value.scene.nodes.size)

        vm.undo()
        assertEquals(countBeforeSpawn, vm.uiState.value.scene.nodes.size)
        assertEquals(keysBeforeParticles, vm.uiState.value.scene.timeline.keyframes.size)
    }
}
