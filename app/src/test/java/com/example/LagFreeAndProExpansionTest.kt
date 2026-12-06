package com.example

import android.app.Application
import android.opengl.Matrix
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.engine.gl.AdaptivePerformanceController
import com.example.engine.gl.FrustumCuller
import com.example.engine.model.EmotionIconKind
import com.example.engine.model.IndianStoryGenerators
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LightType
import com.example.engine.model.MeshData
import com.example.engine.model.MeshModifiersAdvanced
import com.example.engine.model.ModifierAxis
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.StoryGeneratorPreset
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.model.WeaponKind
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.viewmodel.StudioAppViewModel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LagFreeAndProExpansionTest {

    private fun assertValidMesh(label: String, mesh: MeshData?) {
        assertNotNull("$label must produce non-null MeshData", mesh)
        val m = mesh!!
        assertTrue("$label vertexCount must be > 0", m.vertexCount > 0)
        assertTrue("$label triangleCount must be in 1..60_000 (was ${m.triangleCount})", m.triangleCount in 1..60_000)
        assertEquals("$label normals length must match vertices", m.vertices.size, m.normals.size)
        assertEquals("$label uvs length must be vertexCount*2", m.vertexCount * 2, m.uvs.size)

        for (v in m.vertices) {
            assertTrue("$label contains non-finite vertex coordinate", v.isFinite())
        }
        for (uv in m.uvs) {
            assertTrue("$label contains non-finite UV coordinate", uv.isFinite())
        }
        for (i in 0 until m.vertexCount) {
            val nx = m.normals[i * 3]
            val ny = m.normals[i * 3 + 1]
            val nz = m.normals[i * 3 + 2]
            assertTrue("$label normal[$i] must be finite", nx.isFinite() && ny.isFinite() && nz.isFinite())
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            assertEquals("$label normal[$i] must be unit length", 1.0f, len, 0.05f)
        }
        for (idx in m.indices) {
            assertTrue("$label index $idx out of bounds [0, ${m.vertexCount})", idx in 0 until m.vertexCount)
        }
        if (m.useVertexColors) {
            assertEquals("$label colors length must match vertices", m.vertices.size, m.colors.size)
        }
    }

    @Test
    fun frustumCullerExtractsValidPlanesAndCullsOutsideSpheres() {
        val culler = FrustumCuller()
        // Conservative before initialization
        assertFalse(culler.isValid())
        assertTrue(culler.isSphereVisible(100f, 100f, 100f, 1f))

        val proj = FloatArray(16)
        val view = FloatArray(16)
        val vp = FloatArray(16)
        Matrix.perspectiveM(proj, 0, 50f, 16f / 9f, 0.2f, 50f)
        Matrix.setLookAtM(view, 0, 0f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)

        culler.updateFromViewProj(vp)
        assertTrue("Frustum planes should be valid after perspective ViewProj", culler.isValid())

        val plane = FloatArray(4)
        for (p in 0 until 6) {
            culler.copyPlane(p, plane)
            val nLen = sqrt(plane[0] * plane[0] + plane[1] * plane[1] + plane[2] * plane[2])
            assertEquals("Plane $p normal must be normalized", 1f, nLen, 1e-3f)
            assertTrue("Plane $p d must be finite", plane[3].isFinite())
        }

        // Inside frustum
        assertTrue("Sphere directly in front must be visible", culler.isSphereVisible(0f, 0f, -5f, 1.0f))
        assertTrue("Sphere near far plane edge must be visible", culler.isSphereVisible(0f, 0f, -49f, 1.5f))

        // Outside frustum
        assertFalse("Sphere behind camera must be culled", culler.isSphereVisible(0f, 0f, 10f, 1.0f))
        assertFalse("Sphere far left must be culled", culler.isSphereVisible(-40f, 0f, -5f, 1.0f))
        assertFalse("Sphere far right must be culled", culler.isSphereVisible(40f, 0f, -5f, 1.0f))
        assertFalse("Sphere far above must be culled", culler.isSphereVisible(0f, 40f, -5f, 1.0f))
        assertFalse("Sphere beyond far clip must be culled", culler.isSphereVisible(0f, 0f, -80f, 1.0f))

        // NaN inputs stay conservative (never wrongly disappear)
        assertTrue(culler.isSphereVisible(Float.NaN, 0f, -5f, 1f))
    }

    @Test
    fun adaptivePerformanceControllerScalesDownRecoversAndProtectsExport() {
        val perf = AdaptivePerformanceController()
        assertEquals(AdaptivePerformanceController.SCALE_FULL, perf.renderScale, 1e-4f)
        assertEquals(AdaptivePerformanceController.SCALE_FULL, perf.effectiveRenderScale(forExport = false), 1e-4f)

        // Heavy frames (~30ms) push EMA past 24ms -> step down to 0.85x
        repeat(12) { perf.recordFrameTimeMs(30f, forExport = false) }
        assertEquals(AdaptivePerformanceController.SCALE_MEDIUM, perf.renderScale, 1e-4f)

        // Very heavy frames (~48ms) push EMA past 34ms -> step down to 0.75x
        repeat(12) { perf.recordFrameTimeMs(48f, forExport = false) }
        assertEquals(AdaptivePerformanceController.SCALE_LOW, perf.renderScale, 1e-4f)

        // CRITICAL: Export MUST ALWAYS stay 1.0f even when live viewport is at 0.75x!
        assertEquals(AdaptivePerformanceController.SCALE_FULL, perf.effectiveRenderScale(forExport = true), 1e-4f)
        assertEquals(AdaptivePerformanceController.SCALE_FULL, perf.recordFrameTimeMs(55f, forExport = true), 1e-4f)
        assertEquals(AdaptivePerformanceController.SCALE_LOW, perf.effectiveRenderScale(forExport = false), 1e-4f)

        // Sustained smooth 12ms frames recover smoothly back to 0.85x then 1.0f
        repeat(35) { perf.recordFrameTimeMs(12f, forExport = false) }
        assertEquals(AdaptivePerformanceController.SCALE_FULL, perf.renderScale, 1e-4f)
    }

    @Test
    fun all18ProMeshModifiersProduceValidGeometryAndExactSemantics() {
        val cube = PrimitiveMeshFactory.createCube()
        val sphere = PrimitiveMeshFactory.createSphere(0.75f, slices = 14, stacks = 10)

        // 1. Wireframe
        val wire = MeshModifiersAdvanced.applyWireframe(cube, thickness = 0.04f)
        assertValidMesh("wireframe", wire)
        assertTrue(wire.triangleCount > cube.triangleCount)

        // 2. Voxel Remesh
        val voxel = MeshModifiersAdvanced.applyVoxelRemesh(sphere, voxelSize = 0.25f)
        assertValidMesh("voxel_remesh", voxel)

        // 3. Low-Poly Facet
        val facet = MeshModifiersAdvanced.applyLowPolyFacet(sphere, jitter = 0.04f)
        assertValidMesh("low_poly_facet", facet)

        // 4. Cast Sphere
        val cast = MeshModifiersAdvanced.applyCastSphere(cube, factor = 0.85f)
        assertValidMesh("cast_sphere", cast)

        // 5. Inflate
        val inflated = MeshModifiersAdvanced.applyInflate(cube, amount = 0.15f)
        assertValidMesh("inflate", inflated)

        // 6. Ground Snap -> minY must be 0.0
        val floatingVerts = cube.vertices.copyOf()
        for (i in 0 until cube.vertexCount) floatingVerts[i * 3 + 1] += 3.5f
        val floatingCube = cube.copy(vertices = floatingVerts)
        val grounded = MeshModifiersAdvanced.applyGroundSnap(floatingCube)
        assertValidMesh("ground_snap", grounded)
        var minY = Float.POSITIVE_INFINITY
        for (i in 0 until grounded.vertexCount) minY = min(minY, grounded.vertices[i * 3 + 1])
        assertEquals("Ground snap must place minY at 0", 0f, minY, 1e-3f)

        // 7. Explode Pieces -> exact requested shard count (8)
        val shards = MeshModifiersAdvanced.applyExplodePieces(cube, pieces = 8, spread = 1.2f)
        assertEquals("Explode pieces should produce 8 shards", 8, shards.size)
        shards.forEachIndexed { idx, shard ->
            assertValidMesh("explode_shard_$idx", shard.mesh)
        }

        // 8. Squash & Stretch
        val squashed = MeshModifiersAdvanced.applySquashStretch(sphere, amount = 0.35f, axis = ModifierAxis.Y)
        assertValidMesh("squash_stretch", squashed)

        // 9. Snap to Terrain
        val terrainRes = DraftRigScriptEngine.runScript(
            SceneDocument(),
            "import dpy\ndpy.add_terrain(\"Hill_Terrain\", size=14.0, height=3.0, seed=9, resolution=16)"
        )
        assertTrue(terrainRes.ok)
        val terrainNode = terrainRes.scene.nodes.first { it.name == "Hill_Terrain" }
        val terrainMesh = terrainNode.mesh!!
        val propNode = SceneNode(
            name = "Village_Prop",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(1.5f, 10.0f, -1.0f)),
            mesh = MeshModifiersAdvanced.applyGroundSnap(cube)
        )
        val snapped = MeshModifiersAdvanced.snapNodeToTerrain(propNode, terrainNode)
        val expectedY = MeshModifiersAdvanced.sampleTerrainHeightAt(terrainMesh, terrainNode.transform, 1.5f, -1.0f)!!
        assertEquals("Snap to terrain should match surface height", expectedY, snapped.transform.position.y, 1e-3f)

        // 10. Auto-Smooth Normals
        val autoSmoothed = MeshModifiersAdvanced.applyAutoSmooth(cube, angleDeg = 35f)
        assertValidMesh("auto_smooth", autoSmoothed)

        // 11. Clean Mesh
        val cleaned = MeshModifiersAdvanced.applyCleanMesh(cube, mergeDist = 0.002f)
        assertValidMesh("clean_mesh", cleaned)

        // 12. Screw / Helix
        val helix = MeshModifiersAdvanced.applyScrewHelix(cube, turns = 1.5f, height = 2.0f, steps = 16)
        assertValidMesh("screw_helix", helix)

        // 13. Shear
        val sheared = MeshModifiersAdvanced.applyShear(cube, amount = 0.45f, axis = ModifierAxis.X, along = ModifierAxis.Y)
        assertValidMesh("shear", sheared)

        // 14. Flip Normals
        val flipped = MeshModifiersAdvanced.applyFlipNormals(cube)
        assertValidMesh("flip_normals", flipped)
        // Dot product of original normal[0] and flipped normal[0] should be negative
        val dot0 = cube.normals[0] * flipped.normals[0] + cube.normals[1] * flipped.normals[1] + cube.normals[2] * flipped.normals[2]
        assertTrue("Flip normals must invert face normal direction", dot0 < -0.5f)

        // 15. Bulge
        val bulged = MeshModifiersAdvanced.applyBulge(sphere, strength = 0.4f, axis = ModifierAxis.Y)
        assertValidMesh("bulge", bulged)

        // 16. Paint Gradient
        val painted = MeshModifiersAdvanced.applyPaintGradient(cube, bottomColorHex = 0xFF16A34A, topColorHex = 0xFFFACC15, axis = ModifierAxis.Y)
        assertValidMesh("paint_gradient", painted)
        assertTrue("Paint gradient must enable vertex colors", painted.useVertexColors)

        // 17. UV Transform
        val uvTx = MeshModifiersAdvanced.applyUvTransform(cube, scaleU = 2.0f, scaleV = 3.0f, offsetU = 0.25f, offsetV = 0.1f, rotateDeg = 45f)
        assertValidMesh("uv_transform", uvTx)

        // 18. Normalize Scale -> max extent == 2.5f
        val normalized = MeshModifiersAdvanced.applyNormalizeScale(cube, targetSize = 2.5f)
        assertValidMesh("normalize_scale", normalized)
        var mnX = Float.POSITIVE_INFINITY; var mxX = Float.NEGATIVE_INFINITY
        var mnY = Float.POSITIVE_INFINITY; var mxY = Float.NEGATIVE_INFINITY
        var mnZ = Float.POSITIVE_INFINITY; var mxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until normalized.vertexCount) {
            val x = normalized.vertices[i * 3]
            val y = normalized.vertices[i * 3 + 1]
            val z = normalized.vertices[i * 3 + 2]
            mnX = min(mnX, x); mxX = max(mxX, x)
            mnY = min(mnY, y); mxY = max(mxY, y)
            mnZ = min(mnZ, z); mxZ = max(mxZ, z)
        }
        val maxExtent = maxOf(mxX - mnX, mxY - mnY, mxZ - mnZ)
        assertEquals("Normalize scale max extent must equal targetSize", 2.5f, maxExtent, 1e-2f)
    }

    @Test
    fun all37IndianStoryGeneratorsAndVariantsProduceValidVertexColoredMeshes() {
        assertEquals("Expected exactly 37 StoryGeneratorPreset entries", 37, StoryGeneratorPreset.entries.size)

        for (preset in StoryGeneratorPreset.entries) {
            val generated = IndianStoryGenerators.createFromPreset(preset)
            assertValidMesh("preset_${preset.name}", generated.primaryNode.mesh)
            assertTrue(
                "preset_${preset.name} should use vertex colors",
                generated.primaryNode.mesh?.useVertexColors == true
            )
            assertEquals(NodeType.MESH, generated.primaryNode.nodeType)
            assertEquals(PrimitiveKind.CUSTOM, generated.primaryNode.primitiveKind)
        }

        // Verify all 4 mythic weapon kinds
        for (kind in WeaponKind.entries) {
            val weaponNode = IndianStoryGenerators.createWeapon(name = "W_${kind.name}", kind = kind)
            assertValidMesh("weapon_${kind.name}", weaponNode.mesh)
        }

        // Verify all 4 cartoon emotion icons
        for (kind in EmotionIconKind.entries) {
            val iconNode = IndianStoryGenerators.createEmotionIcon(name = "E_${kind.name}", kind = kind)
            assertValidMesh("emotion_${kind.name}", iconNode.mesh)
        }

        // Verify Lamp Post spawns child POINT light when addLight=true
        val lamp = IndianStoryGenerators.createLampPost(name = "Desi_Lamp", addLight = true)
        assertValidMesh("lamp_post", lamp.primaryNode.mesh)
        assertEquals("Lamp post with addLight=true should add 1 point light", 1, lamp.extraNodes.size)
        assertEquals(NodeType.LIGHT, lamp.extraNodes[0].nodeType)
        assertEquals(LightType.POINT, lamp.extraNodes[0].light?.lightType)
        assertEquals(lamp.primaryNode.id, lamp.extraNodes[0].parentId)

        // Verify Divine Magic Aura emits 2 spinning ROTATION keyframes (0° -> 360°)
        val aura = IndianStoryGenerators.createMagicAura(name = "Chakra_Halo", rotate = true)
        assertValidMesh("magic_aura", aura.primaryNode.mesh)
        assertEquals("Rotating magic aura should emit 2 rotation keyframes", 2, aura.keyframes.size)
        assertTrue(aura.keyframes.all { it.property == KeyframeProperty.ROTATION && it.targetNodeId == aura.primaryNode.id })
        assertEquals(0, aura.keyframes[0].frame)
        assertEquals(120, aura.keyframes[1].frame)
        assertEquals(360f, abs(aura.keyframes[1].vec3Value.z), 1e-2f)
    }

    @Test
    fun endToEndDpyScriptCombinesNewModifiersAndStoryPacksWith1TapUndo() {
        // Confirm strict 138-op sync
        assertEquals(138, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_terrain("Desi_Ground", size=18.0, height=2.2, seed=7, resolution=16)
            dpy.add_temple_tower("Shiv_Mandir", tiers=4, height=5.8, x=0.0, y=0.0, z=-4.0)
            dpy.add_auto_rickshaw("Village_Auto", x=-3.5, y=0.0, z=1.5)
            dpy.add_cow("Gau_Mata", x=2.8, y=0.0, z=1.2)
            dpy.add_lamp_post("Gali_Lamp", x=-1.5, y=0.0, z=2.5, add_light=True)
            dpy.add_magic_aura("Divya_Chakra", radius=1.2, x=0.0, y=3.0, z=-4.0, rotate=True)
            dpy.add_weapon("GADA", name="Hanuman_Gada", x=1.2, y=0.8, z=0.0)
            dpy.add_emotion_icon("IDEA", name="Idea_Bulb", x=2.8, y=2.5, z=1.2)
            dpy.snap_to_terrain("Village_Auto", "Desi_Ground")
            dpy.bulge("Gau_Mata", strength=0.15)
            dpy.paint_gradient("Shiv_Mandir", bottom_color="#B45309", top_color="#FACC15", axis="Y")
            dpy.add_primitive("cube", "Crate_Break", x=4.0, y=1.0, z=0.0)
            dpy.explode_pieces("Crate_Break", pieces=6, spread=1.1)
        """.trimIndent()

        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        val baseline = vm.uiState.value.scene

        vm.runDraftRigScript(script)
        val deadline = System.currentTimeMillis() + 6000L
        while (vm.uiState.value.isScriptRunning && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertNull("Pro expansion script must succeed cleanly: ${vm.uiState.value.lastScriptError}", vm.uiState.value.lastScriptError)
        val after = vm.uiState.value.scene
        assertNotNull(after.nodes.firstOrNull { it.name == "Shiv_Mandir" })
        assertNotNull(after.nodes.firstOrNull { it.name == "Village_Auto" })
        assertNotNull(after.nodes.firstOrNull { it.name == "Gau_Mata" })
        assertNotNull(after.nodes.firstOrNull { it.name == "Gali_Lamp" })
        assertNotNull(after.nodes.firstOrNull { it.name == "Gali_Lamp_Light" })
        assertNotNull(after.nodes.firstOrNull { it.name == "Divya_Chakra" })
        assertNotNull(after.nodes.firstOrNull { it.name == "Hanuman_Gada" })
        assertNotNull(after.nodes.firstOrNull { it.name == "Idea_Bulb" })
        assertEquals("Explode pieces must replace Crate_Break with 6 shards", 6, after.nodes.count { it.name.startsWith("Crate_Break_Shard_") })
        assertTrue("Divya_Chakra must emit rotation keyframes", after.timeline.keyframes.any { it.property == KeyframeProperty.ROTATION })

        // 1-Tap Undo reverts the entire multi-asset script atomically
        vm.undo()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baseline.nodes.size, vm.uiState.value.scene.nodes.size)
        assertEquals(baseline.timeline.keyframes.size, vm.uiState.value.scene.timeline.keyframes.size)

        // Direct UI Story Generator spawn + 1-Tap Undo
        vm.spawnStoryGenerator(StoryGeneratorPreset.AUTO_RICKSHAW)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baseline.nodes.size + 1, vm.uiState.value.scene.nodes.size)
        vm.undo()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(baseline.nodes.size, vm.uiState.value.scene.nodes.size)
    }
}
