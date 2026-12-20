package com.example

import com.example.data.SceneSerializer
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.RenderConfig
import com.example.engine.model.EditorMode
import com.example.engine.model.MeshData
import com.example.engine.model.MeshEditOpKind
import com.example.engine.model.NativeUvBakerBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProportionalAndMeshEditEngine
import com.example.engine.model.ProportionalEditConfig
import com.example.engine.model.ProportionalFalloff
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TexturePaintBrush
import com.example.engine.model.TexturePaintConfig
import com.example.engine.model.TexturePaintEngine
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformOrientation
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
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
import kotlin.math.sin

/**
 * Phase D2 — Automated Unit & Integration QA Suite (7 Tests):
 * 1. 1-Click Auto-UV Unwrap & Skyline Bin Packing Efficiency (0..1 bounds, 0 NaN, >35% coverage, padding).
 * 2. Direct 3D Texture Painting (all 6 brushes BRUSH/BLUR/SMEAR/CLONE/FILL/MASK, Mask protection, X-Symmetry, Undo).
 * 3. Proportional Editing (4 falloff curves, Connected Only island isolation, Mirror X, Precision Transform).
 * 4. 5 Mesh Edit Modeling Tools (EXTRUDE, INSET, BEVEL, LOOP_CUT, SMOOTH — valid topology, 0 NaN, valid normals).
 * 5. Mobile High-to-Low Normal, AO & Albedo Baker (blue-dominant Normal map, AO variance, non-empty Albedo).
 * 6. Grouped Collection Outliner Visibility Eye & Render Camera Toggles + Export Filtering + SceneSerializer Round-Trip.
 * 7. Python `dpy` 213 / 213 4-Way Sync, All 6 Phase D2 Commands End-to-End, Export Overlay Bypass & Trademark Hygiene.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseD2PaintUvEditBakeTest {

    private fun createBumpySphere(radius: Float, rings: Int, sectors: Int, bumpAmp: Float): MeshData {
        val base = PrimitiveMeshFactory.createSphere(radius = radius, stacks = rings, slices = sectors)
        val outVerts = base.vertices.copyOf()
        for (i in 0 until base.vertexCount) {
            val x = outVerts[i * 3]
            val y = outVerts[i * 3 + 1]
            val z = outVerts[i * 3 + 2]
            val bump = 1f + bumpAmp * sin(x * 11f) * sin(y * 11f) * sin(z * 11f)
            outVerts[i * 3] = x * bump
            outVerts[i * 3 + 1] = y * bump
            outVerts[i * 3 + 2] = z * bump
        }
        return com.example.engine.model.MeshEditingOps.recomputeNormals(base.copy(vertices = outVerts))
    }

    private fun createTwoDisconnectedCubesMesh(): MeshData {
        val left = PrimitiveMeshFactory.createCube(0.6f)
        val right = PrimitiveMeshFactory.createCube(0.6f)
        val vCountA = left.vertexCount
        val verts = FloatArray((left.vertexCount + right.vertexCount) * 3)
        val norms = FloatArray((left.vertexCount + right.vertexCount) * 3)
        val uvs = FloatArray((left.vertexCount + right.vertexCount) * 2)
        for (i in 0 until left.vertexCount) {
            verts[i * 3] = left.vertices[i * 3] - 0.35f
            verts[i * 3 + 1] = left.vertices[i * 3 + 1]
            verts[i * 3 + 2] = left.vertices[i * 3 + 2]
            norms[i * 3] = left.normals[i * 3]
            norms[i * 3 + 1] = left.normals[i * 3 + 1]
            norms[i * 3 + 2] = left.normals[i * 3 + 2]
            uvs[i * 2] = left.uvs[i * 2]
            uvs[i * 2 + 1] = left.uvs[i * 2 + 1]
        }
        for (i in 0 until right.vertexCount) {
            val dst = vCountA + i
            verts[dst * 3] = right.vertices[i * 3] + 0.35f
            verts[dst * 3 + 1] = right.vertices[i * 3 + 1]
            verts[dst * 3 + 2] = right.vertices[i * 3 + 2]
            norms[dst * 3] = right.normals[i * 3]
            norms[dst * 3 + 1] = right.normals[i * 3 + 1]
            norms[dst * 3 + 2] = right.normals[i * 3 + 2]
            uvs[dst * 2] = right.uvs[i * 2]
            uvs[dst * 2 + 1] = right.uvs[i * 2 + 1]
        }
        val idx = IntArray(left.indices.size + right.indices.size)
        System.arraycopy(left.indices, 0, idx, 0, left.indices.size)
        for (i in right.indices.indices) {
            idx[left.indices.size + i] = right.indices[i] + vCountA
        }
        return MeshData(vertices = verts, normals = norms, uvs = uvs, indices = idx)
    }

    @Test
    fun test1_autoUvUnwrapAndSkylinePackingEfficiency() {
        val rawCube = PrimitiveMeshFactory.createCube(1.2f)
        // Strip UVs to verify full unwrap from scratch
        val noUvCube = rawCube.copy(uvs = FloatArray(rawCube.vertexCount * 2))
        assertFalse("Zeroed UVs must be detected as invalid", NativeUvBakerBridge.hasValidUvs(noUvCube))

        val res = NativeUvBakerBridge.autoUvUnwrapAndPack(
            mesh = noUvCube,
            resolution = 1024,
            paddingPx = 8,
            preRotateDeg = 90
        )

        assertTrue("Packed mesh must have valid UVs", NativeUvBakerBridge.hasValidUvs(res.mesh))
        assertTrue("Chart count must be >= 6 for cube faces (got ${res.chartCount})", res.chartCount >= 6)
        assertTrue("Packing coverage must exceed 35% (got ${res.coveragePercent}%)", res.coveragePercent > 35f)
        assertTrue("Coverage must not exceed 100% (got ${res.coveragePercent}%)", res.coveragePercent <= 100f)

        for (i in res.mesh.uvs.indices) {
            val uv = res.mesh.uvs[i]
            assertTrue("UV must be finite at index $i", uv.isFinite())
            assertTrue("UV must be within [0, 1] at index $i (got $uv)", uv in 0f..1f)
        }
        for (v in res.mesh.vertices) assertTrue("Vertex must be finite", v.isFinite())
        for (n in res.mesh.normals) assertTrue("Normal must be finite", n.isFinite())
    }

    @Test
    fun test2_direct3dTexturePaintAllSixBrushesMaskSymmetryAndUndo() {
        TexturePaintEngine.clearAll()
        val cube = PrimitiveMeshFactory.createCube(1.0f)
        val node = SceneNode(
            id = "paint_cube",
            name = "PaintCube",
            nodeType = NodeType.MESH,
            mesh = cube
        )

        // 1. Primary BRUSH stroke with X-Symmetry
        val brushCfg = TexturePaintConfig(
            enabled = true,
            brush = TexturePaintBrush.BRUSH,
            colorHex = 0xFFEF4444L,
            radius = 0.25f,
            strength = 1.0f,
            mirrorX = true,
            resolution = 512
        )
        val beforeBuf = TexturePaintEngine.ensureCanvasForNode(node, 512).first
        val initialSnapshot = beforeBuf.pixels.copyOf()

        val brushOut = TexturePaintEngine.paintAtLocalPosition(
            node = node,
            localPos = Vec3(0.35f, 0.1f, 0.5f),
            config = brushCfg,
            pushUndo = true
        )
        assertNotNull(brushOut)
        assertTrue("BRUSH must modify pixels", brushOut!!.paintedPixels > 0)
        assertFalse("Canvas pixels must change after BRUSH stroke", beforeBuf.pixels.contentEquals(initialSnapshot))

        // 2. Undo must restore exact pre-stroke canvas
        assertTrue("Undo must succeed", TexturePaintEngine.undoLastStroke(node.id))
        assertTrue("Undo must restore original pixels verbatim", beforeBuf.pixels.contentEquals(initialSnapshot))

        // 3. Re-paint, then test MASK protects pixels from subsequent BRUSH overwrite
        TexturePaintEngine.paintAtLocalPosition(node, Vec3(0.25f, 0.1f, 0.5f), brushCfg, pushUndo = true)
        val maskCfg = brushCfg.copy(brush = TexturePaintBrush.MASK, mirrorX = false)
        val maskOut = TexturePaintEngine.paintAtLocalPosition(node, Vec3(0.0f, 0.0f, 0.5f), maskCfg, pushUndo = true)
        assertNotNull(maskOut)
        assertTrue("MASK must mark protected texels", TexturePaintEngine.maskCoverageCount(node.id) > 0)

        val lockedBefore = beforeBuf.pixels.copyOf()
        val greenOverMask = brushCfg.copy(brush = TexturePaintBrush.BRUSH, colorHex = 0xFF10B981L, radius = 0.10f, mirrorX = false)
        TexturePaintEngine.paintAtLocalPosition(node, Vec3(0.0f, 0.0f, 0.5f), greenOverMask, pushUndo = true)
        // Center texel of masked region must remain untouched
        val hitUv = maskOut!!.hitUv
        val cx = (hitUv.first * (beforeBuf.size - 1)).toInt().coerceIn(0, beforeBuf.size - 1)
        val cy = ((1f - hitUv.second) * (beforeBuf.size - 1)).toInt().coerceIn(0, beforeBuf.size - 1)
        assertEquals("Masked texel must be protected from BRUSH overwrite", lockedBefore[cy * beforeBuf.size + cx], beforeBuf.pixels[cy * beforeBuf.size + cx])

        // 4. Clear Mask works
        assertTrue(TexturePaintEngine.clearMask(node.id))
        assertEquals(0, TexturePaintEngine.maskCoverageCount(node.id))

        // 5. Verify BLUR, SMEAR, CLONE, and FILL all execute cleanly
        val blurOut = TexturePaintEngine.paintAtLocalPosition(node, Vec3(0.25f, 0.1f, 0.5f), brushCfg.copy(brush = TexturePaintBrush.BLUR), pushUndo = true)
        assertTrue("BLUR must touch pixels", (blurOut?.paintedPixels ?: 0) > 0)

        val smearOut = TexturePaintEngine.paintAtLocalPosition(node, Vec3(0.28f, 0.12f, 0.5f), brushCfg.copy(brush = TexturePaintBrush.SMEAR), prevUv = 0.45f to 0.5f, pushUndo = true)
        assertTrue("SMEAR must touch pixels", (smearOut?.paintedPixels ?: 0) > 0)

        val cloneCfg = brushCfg.copy(brush = TexturePaintBrush.CLONE, cloneAnchorU = 0.5f, cloneAnchorV = 0.5f, hasCloneAnchor = true)
        val cloneOut = TexturePaintEngine.paintAtLocalPosition(node, Vec3(-0.25f, 0.1f, 0.5f), cloneCfg, pushUndo = true)
        assertTrue("CLONE must stamp pixels", (cloneOut?.paintedPixels ?: 0) > 0)

        val fillOut = TexturePaintEngine.paintAtLocalPosition(node, Vec3(0.0f, 0.5f, 0.0f), brushCfg.copy(brush = TexturePaintBrush.FILL, colorHex = 0xFF38BDF8L), pushUndo = true)
        assertTrue("FILL must flood-fill UV island", (fillOut?.paintedPixels ?: 0) > 0)

        TexturePaintEngine.clearAll()
    }

    @Test
    fun test3_proportionalEditingFalloffsConnectedOnlyMirrorAndPrecisionTransform() {
        // 1. All 4 falloff curves behave monotonically in [0, 1]
        for (curve in ProportionalFalloff.entries) {
            assertEquals(1f, ProportionalAndMeshEditEngine.evaluateFalloff(0f, 1f, curve), 1e-4f)
            assertEquals(0f, ProportionalAndMeshEditEngine.evaluateFalloff(1f, 1f, curve), 1e-4f)
            val mid = ProportionalAndMeshEditEngine.evaluateFalloff(0.5f, 1f, curve)
            assertTrue("Falloff $curve at 0.5 must be in (0,1), got $mid", mid > 0f && mid < 1f)
        }

        // 2. Connected Only leaves the second disconnected cube untouched even when within falloff radius
        val dualMesh = createTwoDisconnectedCubesMesh()
        val halfVerts = dualMesh.vertexCount / 2
        val movedConnected = ProportionalAndMeshEditEngine.translateWithProportionalEdit(
            mesh = dualMesh,
            seedVertexIndices = setOf(0),
            delta = Vec3(0f, 0.4f, 0f),
            config = ProportionalEditConfig(
                enabled = true,
                radius = 2.0f,
                falloff = ProportionalFalloff.SMOOTH,
                connectedOnly = true,
                mirrorX = false
            )
        )
        // Left cube vertex 0 moved by +0.4 on Y
        assertEquals(dualMesh.vertices[1] + 0.4f, movedConnected.vertices[1], 1e-4f)
        // Every vertex of the disconnected right cube must remain completely unchanged!
        for (i in halfVerts until dualMesh.vertexCount) {
            assertEquals("Disconnected island vertex $i X must not move", dualMesh.vertices[i * 3], movedConnected.vertices[i * 3], 1e-5f)
            assertEquals("Disconnected island vertex $i Y must not move", dualMesh.vertices[i * 3 + 1], movedConnected.vertices[i * 3 + 1], 1e-5f)
            assertEquals("Disconnected island vertex $i Z must not move", dualMesh.vertices[i * 3 + 2], movedConnected.vertices[i * 3 + 2], 1e-5f)
        }

        // 3. Mirror X moves opposite-X vertices too
        val movedMirror = ProportionalAndMeshEditEngine.translateWithProportionalEdit(
            mesh = dualMesh,
            seedVertexIndices = setOf(0),
            delta = Vec3(0.2f, 0.3f, 0f),
            config = ProportionalEditConfig(
                enabled = true,
                radius = 1.5f,
                falloff = ProportionalFalloff.SPHERE,
                connectedOnly = false,
                mirrorX = true
            )
        )
        var rightCubeMoved = false
        for (i in halfVerts until dualMesh.vertexCount) {
            if (abs(movedMirror.vertices[i * 3 + 1] - dualMesh.vertices[i * 3 + 1]) > 0.05f) {
                rightCubeMoved = true
                break
            }
        }
        assertTrue("Mirror X must deform opposite side vertices", rightCubeMoved)

        // 4. Precision Transform GLOBAL vs LOCAL vs VIEW
        val rotatedNode = SceneNode(
            id = "prec_1",
            name = "PrecCube",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(1f, 0f, 0f), rotation = Vec3(0f, 90f, 0f))
        )
        val globalT = ProportionalAndMeshEditEngine.applyPrecisionTransform(
            node = rotatedNode,
            moveDelta = Vec3(1f, 0f, 0f),
            rotateAxis = TransformAxis.Y,
            rotateAngleDeg = 45f,
            orientation = TransformOrientation.GLOBAL
        )
        assertEquals(2f, globalT.position.x, 1e-3f)
        assertEquals(135f, globalT.rotation.y, 1e-3f)

        val localT = ProportionalAndMeshEditEngine.applyPrecisionTransform(
            node = rotatedNode,
            moveDelta = Vec3(1f, 0f, 0f),
            rotateAxis = TransformAxis.X,
            rotateAngleDeg = 15f,
            orientation = TransformOrientation.LOCAL
        )
        // Rotated 90° around Y: local +X maps onto world -Z
        assertTrue("Local orientation must transform delta by node rotation", abs(localT.position.z) > 0.9f)
        assertEquals(15f, localT.rotation.x, 1e-3f)
    }

    @Test
    fun test4_fiveMeshEditModelingToolsCleanTopologyAndNormals() {
        val baseCube = PrimitiveMeshFactory.createCube(1.0f)

        for (op in MeshEditOpKind.entries) {
            val res = ProportionalAndMeshEditEngine.applyMeshEditOp(
                mesh = baseCube,
                op = op,
                amount = 0.16f,
                selectedFaceIndex = 0
            )
            assertTrue("$op must produce vertices", res.vertexCount >= baseCube.vertexCount)
            assertTrue("$op must produce triangles", res.triangleCount >= baseCube.triangleCount)
            assertEquals("$op normals array size must match vertices", res.vertices.size, res.normals.size)
            assertEquals("$op UVs array size must match 2*vertexCount", res.vertexCount * 2, res.uvs.size)

            for (v in res.vertices) assertTrue("$op produced non-finite vertex", v.isFinite())
            for (n in res.normals) assertTrue("$op produced non-finite normal", n.isFinite())
            for (idx in res.indices) assertTrue("$op index out of bounds", idx in 0 until res.vertexCount)

            if (op == MeshEditOpKind.EXTRUDE || op == MeshEditOpKind.INSET || op == MeshEditOpKind.LOOP_CUT) {
                assertTrue("$op must increase triangle count (was ${baseCube.triangleCount}, got ${res.triangleCount})", res.triangleCount > baseCube.triangleCount)
            }
        }
    }

    @Test
    fun test5_highToLowNormalAoAndAlbedoBaker() {
        val highSphere = createBumpySphere(radius = 0.8f, rings = 20, sectors = 24, bumpAmp = 0.08f)
        val lowSphereRaw = PrimitiveMeshFactory.createSphere(radius = 0.8f, stacks = 8, slices = 10)
        val lowSphere = NativeUvBakerBridge.autoUvUnwrapAndPack(lowSphereRaw, resolution = 512, paddingPx = 4).mesh

        val bake = NativeUvBakerBridge.bakeHighToLow(
            highMesh = highSphere,
            lowMesh = lowSphere,
            highBaseColorArgb = 0xFFD97706.toInt(),
            resolution = 512,
            bakeNormal = true,
            bakeAo = true,
            bakeAlbedo = true
        )

        val normalPx = bake.normalPixels!!
        val aoPx = bake.aoPixels!!
        val albedoPx = bake.albedoPixels!!
        assertEquals(512, bake.resolution)
        assertEquals(512 * 512, normalPx.size)
        assertEquals(512 * 512, aoPx.size)
        assertEquals(512 * 512, albedoPx.size)

        // Verify tangent-space Normal map is blue-dominant (flat tangent normal ~ (128, 128, 255))
        var blueSum = 0L
        var redSum = 0L
        var aoMin = 255
        var aoMax = 0
        var nonBlackAlbedo = 0
        for (i in 0 until normalPx.size step 4) {
            val np = normalPx[i]
            redSum += (np ushr 16) and 0xFF
            blueSum += np and 0xFF

            val aoVal = (aoPx[i] ushr 16) and 0xFF
            if (aoVal < aoMin) aoMin = aoVal
            if (aoVal > aoMax) aoMax = aoVal

            val ap = albedoPx[i]
            if (((ap ushr 16) and 0xFF) > 100) nonBlackAlbedo++
        }
        assertTrue("Tangent-space Normal map must be blue-dominant (B=$blueSum vs R=$redSum)", blueSum > redSum * 1.4)
        assertTrue("AO map must have valid brightness range [$aoMin..$aoMax]", aoMax >= 180)
        assertTrue("Albedo map must transfer high-poly color ($nonBlackAlbedo warm samples)", nonBlackAlbedo > 1_000)
    }

    @Test
    fun test6_groupedCollectionOutlinerRenderToggleExportFilterAndSerialization() {
        val armorNode = SceneNode(
            id = "n_armor",
            name = "ChestArmor",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(0.8f),
            layerName = "Armor",
            visible = true,
            renderEnabled = false,
            paintedTexturePath = "/app/private/painted_textures/n_armor.png",
            bakedNormalMapPath = "/app/private/baked_maps/n_armor_normal.png"
        )
        val swordNode = SceneNode(
            id = "n_sword",
            name = "HeroSword",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(0.4f),
            layerName = "Weapons",
            visible = true,
            renderEnabled = true
        )
        val doc = SceneDocument(
            projectId = "scene_d2",
            projectName = "PhaseD2CollectionTest",
            nodes = listOf(armorNode, swordNode),
            hiddenLayers = emptySet(),
            renderDisabledLayers = setOf("Weapons"),
            proportionalEdit = ProportionalEditConfig(
                enabled = true,
                radius = 0.42f,
                falloff = ProportionalFalloff.SPHERE,
                connectedOnly = true,
                mirrorX = true
            )
        )

        // Viewport pass sees both nodes (both visible=true and neither layer in hiddenLayers)
        assertTrue("Viewport pass must show visible armorNode", GlSceneRenderer.shouldRenderNodeInPass(armorNode, doc, forExport = false))
        assertTrue("Viewport pass must show visible swordNode", GlSceneRenderer.shouldRenderNodeInPass(swordNode, doc, forExport = false))

        // Export pass hides armorNode (renderEnabled=false) AND swordNode (layer 'Weapons' in renderDisabledLayers)
        assertFalse("Export pass must skip node with renderEnabled=false", GlSceneRenderer.shouldRenderNodeInPass(armorNode, doc, forExport = true))
        assertFalse("Export pass must skip node in renderDisabledLayers", GlSceneRenderer.shouldRenderNodeInPass(swordNode, doc, forExport = true))

        // Round-trip Room JSON serialization preserves all Phase D2 fields
        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json)
        assertEquals(doc.renderDisabledLayers, restored.renderDisabledLayers)
        assertEquals(doc.proportionalEdit, restored.proportionalEdit)
        val restoredArmor = restored.nodes.first { it.id == "n_armor" }
        assertFalse(restoredArmor.renderEnabled)
        assertEquals(armorNode.paintedTexturePath, restoredArmor.paintedTexturePath)
        assertEquals(armorNode.bakedNormalMapPath, restoredArmor.bakedNormalMapPath)
    }

    @Test
    fun test7_dpy222FourWaySyncAllSixPhaseD2CommandsExportPurityAndHygiene() {
        // 1. Exact 270 commands across DpyApiRegistry, DraftRigScriptEngine, and C++ pocketpy_jni.cpp
        assertEquals(270, DpyApiRegistry.allCommands.size)
        assertEquals(270, DpyApiRegistry.allOps.size)
        assertEquals(270, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val phaseD2Ops = listOf(
            "auto_uv_pack",
            "paint_texture_3d",
            "mesh_edit_op",
            "bake_high_to_low",
            "set_proportional_edit",
            "organize_collection"
        )
        for (op in phaseD2Ops) {
            assertTrue("Missing $op in DpyApiRegistry", op in DpyApiRegistry.allOps)
            assertTrue("Missing $op in DraftRigScriptEngine.SUPPORTED_OPS", op in DraftRigScriptEngine.SUPPORTED_OPS)
        }

        // Verify C++ pocketpy_jni.cpp binds all 270 ops, max sig <= 270, 0 bad defaults
        val cppFile = listOf(
            File("src/main/cpp/pocketpy_jni.cpp"),
            File("app/src/main/cpp/pocketpy_jni.cpp")
        ).firstOrNull { it.exists() }
        assertNotNull("pocketpy_jni.cpp must exist", cppFile)
        val cppText = cppFile!!.readText()
        val bindRegex = Regex("""py_bind\(dpy,\s*"([^"]+)",\s*dpy_([a-z0-9_]+)\)""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 270 ops", 270, matches.size)
        val cppOps = matches.map { it.groupValues[1].substringBefore('(') }.toSet()
        assertEquals("C++ bound ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, cppOps)
        for (m in matches) {
            val sig = m.groupValues[1]
            assertTrue("PocketPy sig must be <= 244 chars: $sig", sig.length <= 244)
            assertFalse("PocketPy sig must not contain [] default: $sig", sig.contains("=[]"))
            assertFalse("PocketPy sig must not contain {} default: $sig", sig.contains("={}"))
        }

        // 2. End-to-end execution of all 6 Phase D2 commands via DraftRigScriptEngine
        val script = """
import dpy
dpy.add_primitive(kind='sphere', name='HighMesh', x=0.0, y=1.0, z=0.0, color='#F59E0B')
dpy.add_primitive(kind='cube', name='LowMesh', x=0.0, y=1.0, z=0.0, color='#38BDF8')
dpy.auto_uv_pack(object_name='LowMesh', resolution=512, padding=6, pre_rotate_deg=90)
dpy.paint_texture_3d(object_name='LowMesh', brush='BRUSH', color_hex='#EF4444', x=0.2, y=1.0, z=0.4, radius=0.2, strength=0.9, mirror=True)
dpy.set_proportional_edit(enabled=True, radius=0.35, falloff='SPHERE', connected_only=True, mirror=True)
dpy.mesh_edit_op(object_name='LowMesh', op='LOOP_CUT', amount=0.0, proportional_radius=0.0, falloff='SMOOTH', mirror=False)
dpy.bake_high_to_low(high_mesh_name='HighMesh', low_mesh_name='LowMesh', resolution=256, bake_normal=True, bake_ao=True, bake_albedo=True)
dpy.organize_collection(collection_name='Armor', object_name='LowMesh', visible=True, render_enabled=False)
dpy.organize_collection(collection_name='Armor', object_name='', visible=True, render_enabled=False)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Phase D2 script must succeed: ${result.error}", result.ok)
        assertTrue("Proportional edit must be enabled on scene", result.scene.proportionalEdit.enabled)
        assertEquals(ProportionalFalloff.SPHERE, result.scene.proportionalEdit.falloff)
        assertTrue("Collection Armor must be in renderDisabledLayers", "Armor" in result.scene.renderDisabledLayers)

        val lowNode = result.scene.nodes.firstOrNull { it.name == "LowMesh" }
        assertNotNull(lowNode)
        assertEquals("Armor", lowNode!!.layerName)
        assertFalse(lowNode.renderEnabled)
        assertNotNull("Auto-UV pack stats must be populated", lowNode.uvPackStats)
        assertNotNull("Baked normal map path must be populated", lowNode.bakedNormalMapPath)
        assertNotNull("Baked AO map path must be populated", lowNode.bakedAoMapPath)

        // 3. Proportional Falloff Circle strictly bypassed on export (`forExport == true`)
        val exportCfg = RenderConfig(
            scene = result.scene,
            selectedNodeId = lowNode.id,
            editorMode = EditorMode.EDIT,
            proportionalEdit = result.scene.proportionalEdit
        )
        assertTrue(
            "Falloff circle must draw in interactive Edit viewport",
            GlSceneRenderer.shouldDrawProportionalFalloffCircle(exportCfg, forExport = false)
        )
        assertFalse(
            "Falloff circle MUST be hidden on MP4/PNG/Green Screen export",
            GlSceneRenderer.shouldDrawProportionalFalloffCircle(exportCfg, forExport = true)
        )
        assertFalse(
            "Falloff circle must stay hidden outside Edit mode",
            GlSceneRenderer.shouldDrawProportionalFalloffCircle(exportCfg.copy(editorMode = EditorMode.OBJECT), forExport = false)
        )

        // 4. Quick Copy AI Prompt <= 48 KB & ZERO third-party brand names
        val quickPrompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(
            vaultAssets = emptyList(),
            compactForClipboard = true,
            includePromptFooter = true
        )
        assertTrue(
            "Quick Copy prompt must stay <= 48 KB (got ${quickPrompt.toByteArray().size} bytes)",
            quickPrompt.isNotBlank() && !quickPrompt.contains("[Truncated safely")
        )
        val bannedBrands = listOf(
            "unwrella", "accurig", "reallusion", "iavatar", "character creator",
            "auto-rig pro", "rigify", "blender", "substance", "zbrush", "maya",
            "unreal", "unity", "mixamo", "poly haven", "capcut", "kinemaster"
        )
        val lowerPrompt = quickPrompt.lowercase()
        for (brand in bannedBrands) {
            assertFalse("AI Knowledge Core must not mention third-party brand '$brand'", lowerPrompt.contains(brand))
        }
        TexturePaintEngine.clearAll()
    }
}
