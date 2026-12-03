package com.example

import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.InstancedBatchPlanner
import com.example.engine.gl.InstancedDrawCandidate
import com.example.engine.gl.MaterialRenderSignature
import com.example.engine.model.BoneNode
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NativeMathBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class NativeAndInstancingUpgradeTest {

    @Test
    fun nativeMathBridge_unskinnedTransform_matchesMath3DReference() {
        // On desktop JVM host tests, Android ARM .so is unavailable and bridge must fall back safely
        assertFalse(NativeMathBridge.isNativeLoaded)

        val cube = PrimitiveMeshFactory.createCube(1.2f)
        val worldMat = Math3D.createTrsMatrix(
            position = Vec3(2.5f, -1.25f, 4.0f),
            rotationDeg = Vec3(25f, -40f, 15f),
            scale = Vec3(1.5f, 0.75f, 2.25f)
        )
        val out = FloatArray(cube.vertexCount * 3)
        NativeMathBridge.skinAndTransformVertices(
            vertices = cube.vertices,
            jointIndices = cube.jointIndices,
            jointWeights = cube.jointWeights,
            skinPalette = null,
            modelMatrix = worldMat,
            outWorldVerts = out,
            vertexCount = cube.vertexCount
        )

        for (i in 0 until cube.vertexCount) {
            val expected = Math3D.transformPoint(
                worldMat,
                Vec3(cube.vertices[i * 3], cube.vertices[i * 3 + 1], cube.vertices[i * 3 + 2])
            )
            assertEquals("v[$i].x", expected.x, out[i * 3], 1e-4f)
            assertEquals("v[$i].y", expected.y, out[i * 3 + 1], 1e-4f)
            assertEquals("v[$i].z", expected.z, out[i * 3 + 2], 1e-4f)
        }
    }

    @Test
    fun nativeMathBridge_fourBoneSkinning_matchesReferenceAndHandlesBoundsSafely() {
        val skeleton = SkeletonData(
            bones = listOf(
                BoneNode(id = "root", name = "Root", parentId = null, localOffset = Vec3(0f, 0f, 0f), length = 0.5f),
                BoneNode(id = "spine", name = "Spine", parentId = "root", localOffset = Vec3(0f, 0.5f, 0f), length = 0.6f),
                BoneNode(id = "arm", name = "Arm", parentId = "spine", localOffset = Vec3(0.3f, 0.5f, 0f), length = 0.5f)
            )
        )
        val pose = mapOf(
            "root" to Vec3(5f, 20f, -10f),
            "spine" to Vec3(18f, -12f, 8f),
            "arm" to Vec3(-30f, 15f, 45f)
        )
        val palette = skeleton.computeSkinningPalette(pose)
        val worldMat = Math3D.createTrsMatrix(Vec3(1f, 2f, -3f), Vec3(10f, 35f, -5f), Vec3(1.1f, 1.0f, 0.9f))

        // 4 test vertices:
        // v0: 4-bone unnormalized blend (sums to 2.0)
        // v1: zero weight sum -> falls back to joint 0
        // v2: out-of-range joint indices (-5, 99) -> safely clamped to [0, 31]
        // v3: single bone weight
        val vertices = floatArrayOf(
            0.2f, 0.7f, -0.1f,
            -0.3f, 0.4f, 0.25f,
            0.5f, 1.1f, 0.0f,
            0.0f, 0.2f, 0.4f
        )
        val jointIndices = intArrayOf(
            0, 1, 2, 0,
            1, 0, 0, 0,
            -5, 99, 2, 1,
            2, 0, 0, 0
        )
        val jointWeights = floatArrayOf(
            0.6f, 0.8f, 0.4f, 0.2f,
            0.0f, 0.0f, 0.0f, 0.0f,
            0.5f, 0.5f, 0.0f, 0.0f,
            1.0f, 0.0f, 0.0f, 0.0f
        )

        val out = FloatArray(4 * 3)
        NativeMathBridge.skinAndTransformVertices(
            vertices = vertices,
            jointIndices = jointIndices,
            jointWeights = jointWeights,
            skinPalette = palette,
            modelMatrix = worldMat,
            outWorldVerts = out,
            vertexCount = 4
        )

        // Verify v0 against explicit linear-blend matrix formula
        val w0 = 0.6f / 2.0f
        val w1 = 0.8f / 2.0f
        val w2 = 0.4f / 2.0f
        val w3 = 0.2f / 2.0f
        val blended = FloatArray(16) { k ->
            w0 * palette[0 * 16 + k] +
                w1 * palette[1 * 16 + k] +
                w2 * palette[2 * 16 + k] +
                w3 * palette[0 * 16 + k]
        }
        val expectedV0 = Math3D.transformPoint(worldMat, Math3D.transformPoint(blended, Vec3(0.2f, 0.7f, -0.1f)))
        assertEquals(expectedV0.x, out[0], 1e-4f)
        assertEquals(expectedV0.y, out[1], 1e-4f)
        assertEquals(expectedV0.z, out[2], 1e-4f)

        // Verify v1 (zero-sum weights -> safely preserves rest vertex transformed by worldMat)
        val expectedV1 = Math3D.transformPoint(worldMat, Vec3(-0.3f, 0.4f, 0.25f))
        assertEquals(expectedV1.x, out[3], 1e-4f)
        assertEquals(expectedV1.y, out[4], 1e-4f)
        assertEquals(expectedV1.z, out[5], 1e-4f)

        // Verify v2 (clamped out-of-range bone indices produce finite numbers, no crash)
        assertTrue(out[6].isFinite() && out[7].isFinite() && out[8].isFinite())

        // Verify short output buffer bounds safety (only 2 vertices fit even if 4 requested)
        val shortOut = FloatArray(2 * 3)
        NativeMathBridge.skinAndTransformVertices(
            vertices = vertices,
            jointIndices = jointIndices,
            jointWeights = jointWeights,
            skinPalette = palette,
            modelMatrix = worldMat,
            outWorldVerts = shortOut,
            vertexCount = 4
        )
        assertEquals(out[0], shortOut[0], 1e-5f)
        assertEquals(out[5], shortOut[5], 1e-5f)
    }

    @Test
    fun nativeMathBridge_batchMultiplyMat4_matchesMath3DAndIsAliasingSafe() {
        val count = 8
        val aBatch = FloatArray(count * 16)
        val bBatch = FloatArray(count * 16)
        val outBatch = FloatArray(count * 16)

        for (i in 0 until count) {
            val a = Math3D.createTrsMatrix(
                Vec3(i * 0.5f, -i * 0.25f, 1.0f),
                Vec3(i * 12f, i * -9f, i * 6f),
                Vec3(1f + i * 0.1f, 0.9f, 1.2f)
            )
            val b = Math3D.createTrsMatrix(
                Vec3(-0.3f * i, 0.7f, 0.2f * i),
                Vec3(-15f, 22f * i, 7f),
                Vec3(0.8f, 1.1f + i * 0.05f, 1.0f)
            )
            System.arraycopy(a, 0, aBatch, i * 16, 16)
            System.arraycopy(b, 0, bBatch, i * 16, 16)
        }

        NativeMathBridge.batchMultiplyMat4(aBatch, bBatch, count, outBatch)

        for (i in 0 until count) {
            val a = aBatch.copyOfRange(i * 16, i * 16 + 16)
            val b = bBatch.copyOfRange(i * 16, i * 16 + 16)
            val expected = Math3D.multiply(a, b)
            for (k in 0 until 16) {
                assertEquals("mat[$i][$k]", expected[k], outBatch[i * 16 + k], 1e-5f)
            }
        }

        // Verify in-place aliasing safety (out === a)
        val aliasedA = aBatch.copyOf()
        NativeMathBridge.batchMultiplyMat4(aliasedA, bBatch, count, aliasedA)
        assertArrayEquals(outBatch, aliasedA, 1e-5f)
    }

    @Test
    fun animationEvaluator_reusableScratchPool_deterministicAndNoStaleStateLeakage() {
        val parent = SceneNode(
            id = "parent_node",
            name = "Parent",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(0f, 0f, 0f)),
            mesh = PrimitiveMeshFactory.createCube()
        )
        val child = SceneNode(
            id = "child_node",
            parentId = "parent_node",
            name = "Child",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(1f, 2f, 0f)),
            mesh = PrimitiveMeshFactory.createCube()
        )
        val extra = SceneNode(
            id = "ephemeral_node",
            name = "Ephemeral",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(5f, 0f, -2f)),
            mesh = PrimitiveMeshFactory.createCube()
        )

        val keyframes = listOf(
            Keyframe(
                id = "kf0",
                targetNodeId = "parent_node",
                frame = 0,
                property = KeyframeProperty.POSITION,
                vec3Value = Vec3(0f, 0f, 0f),
                interpolation = InterpolationType.LINEAR
            ),
            Keyframe(
                id = "kf30",
                targetNodeId = "parent_node",
                frame = 30,
                property = KeyframeProperty.POSITION,
                vec3Value = Vec3(6f, 0f, 0f),
                interpolation = InterpolationType.LINEAR
            )
        )

        val sceneV1 = SceneDocument(
            nodes = listOf(parent, child, extra),
            timeline = TimelineState(currentFrame = 15f, keyframes = keyframes)
        )

        val eval1 = AnimationEvaluator.evaluate(sceneV1, 15f)
        val eval2 = AnimationEvaluator.evaluate(sceneV1, 30f)
        val eval1Repeat = AnimationEvaluator.evaluate(sceneV1, 15f)

        // Determinism across repeated evaluations using pooled scratch maps/matrices
        val childMat1 = eval1.nodeStates["child_node"]!!.worldMatrix
        val childMat1Repeat = eval1Repeat.nodeStates["child_node"]!!.worldMatrix
        assertArrayEquals(childMat1, childMat1Repeat, 1e-6f)

        // At frame 15 (midpoint of 0..6), parent.x == 3, child.x == 4
        assertEquals(3f, eval1.nodeStates["parent_node"]!!.worldMatrix[12], 1e-4f)
        assertEquals(4f, childMat1[12], 1e-4f)
        // At frame 30, parent.x == 6, child.x == 7 (and eval1's snapshot wasn't mutated by eval2!)
        assertEquals(7f, eval2.nodeStates["child_node"]!!.worldMatrix[12], 1e-4f)
        assertEquals(4f, eval1.nodeStates["child_node"]!!.worldMatrix[12], 1e-4f)

        // Remove ephemeral_node and evaluate again -> zero stale node leakage from scratch pool
        val sceneV2 = sceneV1.copy(nodes = listOf(parent, child))
        val evalV2 = AnimationEvaluator.evaluate(sceneV2, 0f)
        assertEquals(setOf("parent_node", "child_node"), evalV2.nodeStates.keys)
        assertEquals(0f, evalV2.nodeStates["parent_node"]!!.worldMatrix[12], 1e-4f)
        assertEquals(1f, evalV2.nodeStates["child_node"]!!.worldMatrix[12], 1e-4f)
    }

    @Test
    fun instancedBatchPlanner_groupsIdenticalStaticOpaqueProps_andKeepsExceptionsSingleDraw() {
        val matBlueA = MaterialData(name = "Blue 1", baseColor = 0xFF3B82F6, roughness = 0.4f, metallic = 0.1f)
        val matBlueB = MaterialData(name = "Blue 2", baseColor = 0xFF3B82F6, roughness = 0.4f, metallic = 0.1f)
        val matRed = MaterialData(name = "Red", baseColor = 0xFFEF4444, roughness = 0.4f, metallic = 0.1f)
        val matTranslucent = matBlueA.copy(opacity = 0.5f)

        // Independently created cubes have different mesh.version timestamps but identical geometry
        val cubeMesh1 = PrimitiveMeshFactory.createCube(1f)
        val cubeMesh2 = PrimitiveMeshFactory.createCube(1f)
        val sphereMesh = PrimitiveMeshFactory.createSphere(0.5f)
        val pyramidMesh = PrimitiveMeshFactory.createPyramid(1f, 1f)

        val sigCube1 = InstancedBatchPlanner.computeMeshSignature(cubeMesh1)
        val sigCube2 = InstancedBatchPlanner.computeMeshSignature(cubeMesh2)
        assertEquals("Identical primitive geometry must produce same signature", sigCube1, sigCube2)

        fun cand(
            id: String,
            mesh: MeshData,
            mat: MaterialData,
            staticNonSkinned: Boolean = true,
            selected: Boolean = false,
            opaque: Boolean = mat.opacity >= 0.995f,
            mediaPlane: Boolean = false,
            facial: Boolean = false
        ) = InstancedDrawCandidate(
            payload = id,
            meshCacheKey = InstancedBatchPlanner.computeMeshSignature(mesh),
            materialSignature = MaterialRenderSignature.from(mat),
            worldMatrix = Math3D.identity(),
            isStaticNonSkinned = staticNonSkinned,
            isSelected = selected,
            isOpaque = opaque,
            isMediaPlane = mediaPlane,
            hasActiveFacialOverlay = facial
        )

        val candidates = listOf(
            // 4 eligible identical static opaque cubes (should collapse into 1 batch of 4)
            cand("cube_1", cubeMesh1, matBlueA),
            cand("cube_2", cubeMesh2, matBlueB),
            cand("cube_3", cubeMesh1, matBlueA),
            cand("cube_4", cubeMesh2, matBlueB),
            // 1 selected cube with same mesh/material -> MUST remain single
            cand("cube_selected", cubeMesh1, matBlueA, selected = true),
            // 2 identical rigged/skinned characters -> MUST remain singles
            cand("char_1", cubeMesh1, matBlueA, staticNonSkinned = false),
            cand("char_2", cubeMesh1, matBlueA, staticNonSkinned = false),
            // 2 identical translucent cubes -> MUST remain singles
            cand("glass_1", cubeMesh1, matTranslucent),
            cand("glass_2", cubeMesh1, matTranslucent),
            // 2 identical media planes -> MUST remain singles
            cand("vfx_1", cubeMesh1, matBlueA, mediaPlane = true),
            cand("vfx_2", cubeMesh1, matBlueA, mediaPlane = true),
            // 2 identical spheres with DIFFERENT materials -> MUST remain singles
            cand("sphere_blue", sphereMesh, matBlueA),
            cand("sphere_red", sphereMesh, matRed),
            // 1 unique pyramid (batch size 1) -> MUST remain single
            cand("pyramid_solo", pyramidMesh, matBlueA)
        )

        val plan = InstancedBatchPlanner.planSolid(candidates, isEditOrWireframeMode = false)
        assertEquals(1, plan.batches.size)
        assertEquals(4, plan.batches[0].instanceCount)
        assertEquals(listOf("cube_1", "cube_2", "cube_3", "cube_4"), plan.batches[0].items)

        val expectedSingles = setOf(
            "cube_selected",
            "char_1", "char_2",
            "glass_1", "glass_2",
            "vfx_1", "vfx_2",
            "sphere_blue", "sphere_red",
            "pyramid_solo"
        )
        assertEquals(expectedSingles, plan.singles.toSet())
        assertEquals(expectedSingles.size, plan.singles.size)

        // In edit or wireframe mode, ZERO instanced batches may be created
        val editPlan = InstancedBatchPlanner.planSolid(candidates, isEditOrWireframeMode = true)
        assertTrue(editPlan.batches.isEmpty())
        assertEquals(candidates.size, editPlan.singles.size)
    }

    @Test
    fun instancedBatchPlanner_shadowPass_batchesStaticPropsAcrossMaterials_excludesSkinned() {
        val cubeA = PrimitiveMeshFactory.createCube(1f)
        val cubeB = PrimitiveMeshFactory.createCube(1f)
        val sphere = PrimitiveMeshFactory.createSphere(0.5f)
        val matA = MaterialData(baseColor = 0xFF22C55E)
        val matB = MaterialData(baseColor = 0xFFF59E0B)

        val candidates = listOf(
            InstancedDrawCandidate("tree_green", InstancedBatchPlanner.computeMeshSignature(cubeA), MaterialRenderSignature.from(matA), Math3D.identity(), true, false, true, false, false),
            InstancedDrawCandidate("tree_autumn", InstancedBatchPlanner.computeMeshSignature(cubeB), MaterialRenderSignature.from(matB), Math3D.identity(), true, false, true, false, false),
            InstancedDrawCandidate("hero_rigged_1", InstancedBatchPlanner.computeMeshSignature(cubeA), MaterialRenderSignature.from(matA), Math3D.identity(), false, false, true, false, false),
            InstancedDrawCandidate("hero_rigged_2", InstancedBatchPlanner.computeMeshSignature(cubeA), MaterialRenderSignature.from(matA), Math3D.identity(), false, false, true, false, false),
            InstancedDrawCandidate("solo_sphere", InstancedBatchPlanner.computeMeshSignature(sphere), MaterialRenderSignature.from(matA), Math3D.identity(), true, false, true, false, false)
        )

        val shadowPlan = InstancedBatchPlanner.planShadow(candidates)
        assertEquals(1, shadowPlan.batches.size)
        assertEquals(listOf("tree_green", "tree_autumn"), shadowPlan.batches[0].items)
        assertEquals(setOf("hero_rigged_1", "hero_rigged_2", "solo_sphere"), shadowPlan.singles.toSet())
    }

    @Test
    fun instancedBatchPlanner_editedMeshProducesDistinctSignature() {
        val original = PrimitiveMeshFactory.createCube(1f)
        val editedVerts = original.vertices.copyOf()
        editedVerts[0] += 0.35f
        val edited = original.copy(vertices = editedVerts).bumpVersion()

        val sigOrig = InstancedBatchPlanner.computeMeshSignature(original)
        val sigEdited = InstancedBatchPlanner.computeMeshSignature(edited)
        assertNotEquals("Edited mesh geometry must not share batch key with unedited mesh", sigOrig, sigEdited)
        assertTrue(abs(edited.vertices[0] - original.vertices[0]) > 0.1f)
    }
}
