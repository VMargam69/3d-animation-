package com.example

import android.app.Application
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.data.SceneSerializer
import com.example.engine.animation.PreviewAngleTab
import com.example.engine.io.GlbExporter
import com.example.engine.io.ModelImporter
import com.example.engine.model.BoneNode
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.MeshEditingOps
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import com.example.engine.physics.PhysicsSimBody
import com.example.engine.physics.RigidBodyPhysicsEngine
import com.example.viewmodel.EditorModalSheet
import com.example.viewmodel.StudioAppViewModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BugFixVerificationTest {

    @Test
    fun `scene serializer round-trips smoothnessAngle sanitizes non-finite floats and preserves json nulls`() {
        val node = SceneNode(
            id = "n_nan",
            name = "NaN Mesh",
            nodeType = NodeType.MESH,
            parentId = null,
            parentBoneId = null,
            transform = Transform3D(
                position = Vec3(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY),
                rotation = Vec3(Float.NaN, 15f, 0f),
                scale = Vec3(1f, Float.NaN, 1f)
            ),
            material = MaterialData(
                metallic = Float.NaN,
                roughness = Float.POSITIVE_INFINITY,
                smoothnessAngle = 42.5f,
                texturePath = null,
                normalMapPath = null,
                roughnessMapPath = null,
                metallicMapPath = null,
                reflectionMapPath = null
            ),
            mesh = PrimitiveMeshFactory.createCube()
        )
        val doc = SceneDocument(
            projectName = "Sanitize Test",
            nodes = listOf(node),
            viewportCamera = ViewportCameraState(
                target = Vec3(Float.NaN, 1f, 0f),
                distance = Float.POSITIVE_INFINITY,
                yawDeg = Float.NaN,
                pitchDeg = 20f
            )
        )

        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json)
        val restoredNode = restored.nodes.first()

        assertEquals(42.5f, restoredNode.material.smoothnessAngle, 0.01f)
        assertTrue(restoredNode.transform.position.x.isFinite())
        assertTrue(restoredNode.transform.position.y.isFinite())
        assertTrue(restoredNode.transform.position.z.isFinite())
        assertTrue(restoredNode.material.metallic.isFinite())
        assertTrue(restoredNode.material.roughness.isFinite())
        assertTrue(restored.viewportCamera.distance.isFinite())

        // Explicit JSON null strings must decode as Kotlin null, never literal "null"
        val explicitNullJson = """
            {
              "projectId": "p_null",
              "projectName": "Null Fields",
              "nodes": [
                {
                  "id": "n1",
                  "name": "Prop",
                  "nodeType": "MESH",
                  "parentId": null,
                  "parentBoneId": null,
                  "visible": true,
                  "material": {
                    "texturePath": null,
                    "normalMapPath": null,
                    "roughnessMapPath": null,
                    "metallicMapPath": null,
                    "reflectionMapPath": null
                  }
                }
              ],
              "timeline": {
                "keyframes": [
                  {
                    "id": "kf1",
                    "targetNodeId": "n1",
                    "targetBoneId": null,
                    "frame": 0,
                    "property": "POSITION",
                    "vec3": [0, 0, 0]
                  }
                ]
              }
            }
        """.trimIndent()
        val decodedNulls = SceneSerializer.deserializeScene(explicitNullJson)
        val decodedNode = decodedNulls.nodes.first()
        assertNull(decodedNode.parentId)
        assertNull(decodedNode.parentBoneId)
        assertNull(decodedNode.material.texturePath)
        assertNull(decodedNode.material.normalMapPath)
        assertNull(decodedNode.material.roughnessMapPath)
        assertNull(decodedNode.material.metallicMapPath)
        assertNull(decodedNode.material.reflectionMapPath)
        assertNull(decodedNulls.timeline.keyframes.first().targetBoneId)

        // Pose map with NaN must also serialize safely
        val poseJson = SceneSerializer.serializePoseMap(mapOf("head" to Vec3(Float.NaN, 12f, Float.POSITIVE_INFINITY)))
        val poseDecoded = SceneSerializer.deserializePoseMap(poseJson)
        assertTrue(poseDecoded["head"]!!.x.isFinite())
        assertEquals(12f, poseDecoded["head"]!!.y, 0.01f)
        assertTrue(poseDecoded["head"]!!.z.isFinite())
    }

    @Test
    fun `skeleton bone world matrices terminate safely on cyclic and self-parented hierarchies`() {
        val cyclicSkeleton = SkeletonData(
            bones = listOf(
                BoneNode(id = "a", name = "A", parentId = "b", localOffset = Vec3(0f, 0f, 0f), length = 1f),
                BoneNode(id = "b", name = "B", parentId = "a", localOffset = Vec3(0f, 1f, 0f), length = 1f),
                BoneNode(id = "self", name = "Self", parentId = "self", localOffset = Vec3(1f, 0f, 0f), length = 1f)
            )
        )

        val matrices = cyclicSkeleton.computeBoneWorldMatrices(
            mapOf("a" to Vec3(10f, 0f, 0f), "b" to Vec3(0f, 20f, 0f), "self" to Vec3(0f, 0f, 30f))
        )
        assertEquals(3, matrices.size)
        for ((_, mat) in matrices) {
            assertEquals(16, mat.size)
            assertTrue(mat.all { it.isFinite() })
        }
    }

    @Test
    fun `mesh editing operations survive empty auxiliary arrays and out-of-range indices`() {
        val sparseMesh = MeshData(
            vertices = floatArrayOf(
                0f, 0f, 0f,
                1f, 0f, 0f,
                0f, 1f, 0f
            ),
            normals = FloatArray(0),
            uvs = FloatArray(0),
            colors = FloatArray(0),
            indices = intArrayOf(0, 1, 2, 0, 1, 999),
            jointIndices = IntArray(0),
            jointWeights = FloatArray(0)
        )

        val recomputed = MeshEditingOps.recomputeNormals(sparseMesh)
        assertEquals(sparseMesh.vertices.size, recomputed.normals.size)

        val moved = MeshEditingOps.translateSubElement(sparseMesh, EditSubMode.FACE, 0, Vec3(0f, 0.5f, 0f))
        assertEquals(0.5f, moved.vertices[1], 0.001f)

        val extruded = MeshEditingOps.extrudeFace(sparseMesh, 0, 0.25f)
        assertEquals(6, extruded.vertexCount)
        assertEquals(extruded.vertexCount * 2, extruded.uvs.size)

        val inset = MeshEditingOps.insetFace(sparseMesh, 0, 0.2f)
        assertEquals(6, inset.vertexCount)
        assertEquals(inset.vertexCount * 2, inset.uvs.size)

        val subdivided = MeshEditingOps.subdivideMesh(sparseMesh)
        assertTrue(subdivided.triangleCount >= 4)

        val beveled = MeshEditingOps.bevelMesh(sparseMesh, 0.1f)
        assertTrue(beveled.vertexCount > 0)

        val smoothed = MeshEditingOps.applySmoothnessAngle(sparseMesh, 45f)
        assertTrue(smoothed.vertexCount > 0)

        val mirrored = MeshEditingOps.mirrorMeshX(sparseMesh)
        assertEquals(sparseMesh.vertexCount * 2, mirrored.vertexCount)
        assertEquals(mirrored.vertexCount * 2, mirrored.uvs.size)
    }

    @Test
    fun `glb exporter normalizes missing UVs escapes Collada XML and bounds-checks STL indices`() {
        val uvLessMesh = MeshData(
            vertices = floatArrayOf(
                0f, 0f, 0f,
                1f, 0f, 0f,
                0f, 1f, 0f
            ),
            normals = floatArrayOf(
                0f, 0f, 1f,
                0f, 0f, 1f,
                0f, 0f, 1f
            ),
            uvs = FloatArray(0),
            indices = intArrayOf(0, 1, 2)
        )
        val specialNode = SceneNode(
            id = "n_xml",
            name = "A & B <Hero> \"1\" '2'",
            nodeType = NodeType.MESH,
            mesh = uvLessMesh
        )
        val doc = SceneDocument(
            projectName = "Scene <1> & \"Test\" 'Ok'",
            nodes = listOf(specialNode)
        )

        // 1. GLB binary must have valid header + UV bufferView matching vertexCount * 8 bytes
        val glbBytes = GlbExporter.serializeSceneToGlbBytes(doc)
        assertTrue(glbBytes.size > 28)
        assertEquals('g'.code.toByte(), glbBytes[0])
        assertEquals('l'.code.toByte(), glbBytes[1])
        assertEquals('T'.code.toByte(), glbBytes[2])
        assertEquals('F'.code.toByte(), glbBytes[3])

        val bb = ByteBuffer.wrap(glbBytes).order(ByteOrder.LITTLE_ENDIAN)
        val jsonChunkLen = bb.getInt(12)
        val glbJson = JSONObject(String(glbBytes, 20, jsonChunkLen, Charsets.UTF_8))
        val bufferViews = glbJson.getJSONArray("bufferViews")
        // bufferView 2 is TEXCOORD_0 for single baked node: 3 vertices * 2 floats * 4 bytes = 24
        assertEquals(24, bufferViews.getJSONObject(2).getInt("byteLength"))

        val reimported = ModelImporter.importFromBytes(null, "roundtrip.glb", glbBytes)
        assertTrue("Re-imported GLB must be supported", reimported.supported)
        assertEquals(1, reimported.triangleCount)

        // 2. Collada DAE must escape XML special characters
        val dae = GlbExporter.serializeSceneToDaeString(doc)
        assertTrue(dae.contains("Scene &lt;1&gt; &amp; &quot;Test&quot; &apos;Ok&apos;"))
        assertTrue(dae.contains("A &amp; B &lt;Hero&gt; &quot;1&quot; &apos;2&apos;"))
        assertFalse(dae.contains("<Hero>"))

        // 3. Binary STL must skip out-of-range triangle indices without throwing
        val badIndexDoc = SceneDocument(
            projectName = "BadStl",
            nodes = listOf(
                SceneNode(
                    id = "n_bad",
                    name = "Bad",
                    nodeType = NodeType.MESH,
                    mesh = uvLessMesh.copy(indices = intArrayOf(0, 1, 2, 0, 1, 999))
                )
            )
        )
        val stlBytes = GlbExporter.serializeSceneToStlBytes(badIndexDoc)
        val stlTriCount = ByteBuffer.wrap(stlBytes).order(ByteOrder.LITTLE_ENDIAN).getInt(80)
        assertEquals(1, stlTriCount)
        assertEquals(84 + 50, stlBytes.size)
    }

    @Test
    fun `model importer reads packed glTF UNSIGNED_SHORT and UNSIGNED_BYTE UVs accurately and survives malformed files`() {
        // Build glTF 2.0 buffer:
        // [0..35]: 3 * VEC3 FLOAT positions (36 bytes)
        // [36..47]: 3 * VEC2 UNSIGNED_SHORT normalized UVs (12 bytes, stride 4 bytes)
        // [48..53]: 3 * UNSIGNED_SHORT indices (6 bytes)
        val binBuf = ByteBuffer.allocate(56).order(ByteOrder.LITTLE_ENDIAN)
        // Positions
        binBuf.putFloat(0f).putFloat(0f).putFloat(0f)
        binBuf.putFloat(1f).putFloat(0f).putFloat(0f)
        binBuf.putFloat(0f).putFloat(1f).putFloat(0f)
        // UNSIGNED_SHORT normalized UVs: (0, 65535), (32768, 0), (65535, 32768)
        binBuf.putShort(0).putShort(0xFFFF.toShort())
        binBuf.putShort(0x8000.toShort()).putShort(0)
        binBuf.putShort(0xFFFF.toShort()).putShort(0x8000.toShort())
        // Indices: 0, 1, 2
        binBuf.putShort(0).putShort(1).putShort(2)

        val b64 = Base64.encodeToString(binBuf.array(), Base64.NO_WRAP)
        val gltfJson = """
            {
              "asset": { "version": "2.0" },
              "buffers": [{ "uri": "data:application/octet-stream;base64,$b64", "byteLength": 56 }],
              "bufferViews": [
                { "buffer": 0, "byteOffset": 0, "byteLength": 36 },
                { "buffer": 0, "byteOffset": 36, "byteLength": 12 },
                { "buffer": 0, "byteOffset": 48, "byteLength": 6 }
              ],
              "accessors": [
                { "bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3" },
                { "bufferView": 1, "componentType": 5123, "normalized": true, "count": 3, "type": "VEC2" },
                { "bufferView": 2, "componentType": 5123, "count": 3, "type": "SCALAR" }
              ],
              "meshes": [{
                "primitives": [{
                  "attributes": { "POSITION": 0, "TEXCOORD_0": 1 },
                  "indices": 2
                }]
              }]
            }
        """.trimIndent()

        val gltfReport = ModelImporter.importFromBytes(null, "packed_u16.gltf", gltfJson.toByteArray(Charsets.UTF_8))
        assertTrue("Valid packed UNSIGNED_SHORT glTF must import cleanly", gltfReport.supported)
        val uvs = gltfReport.importedNode!!.mesh!!.uvs
        assertEquals(6, uvs.size)
        assertEquals(0.0f, uvs[0], 0.01f)
        assertEquals(1.0f, uvs[1], 0.01f)
        assertEquals(0.5f, uvs[2], 0.01f)
        assertEquals(0.0f, uvs[3], 0.01f)
        assertEquals(1.0f, uvs[4], 0.01f)
        assertEquals(0.5f, uvs[5], 0.01f)

        // Also test UNSIGNED_BYTE (5121) packed UVs (stride 2 bytes per VEC2)
        val u8Buf = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN)
        u8Buf.putFloat(0f).putFloat(0f).putFloat(0f)
        u8Buf.putFloat(1f).putFloat(0f).putFloat(0f)
        u8Buf.putFloat(0f).putFloat(1f).putFloat(0f)
        u8Buf.put(0.toByte()).put(255.toByte())
        u8Buf.put(128.toByte()).put(0.toByte())
        u8Buf.put(255.toByte()).put(128.toByte())
        val u8B64 = Base64.encodeToString(u8Buf.array(), Base64.NO_WRAP)
        val gltfU8Json = """
            {
              "asset": { "version": "2.0" },
              "buffers": [{ "uri": "data:application/octet-stream;base64,$u8B64", "byteLength": 48 }],
              "bufferViews": [
                { "buffer": 0, "byteOffset": 0, "byteLength": 36 },
                { "buffer": 0, "byteOffset": 36, "byteLength": 6 }
              ],
              "accessors": [
                { "bufferView": 0, "componentType": 5126, "count": 3, "type": "VEC3" },
                { "bufferView": 1, "componentType": 5121, "normalized": true, "count": 3, "type": "VEC2" }
              ],
              "meshes": [{ "primitives": [{ "attributes": { "POSITION": 0, "TEXCOORD_0": 1 } }] }]
            }
        """.trimIndent()
        val u8Report = ModelImporter.importFromBytes(null, "packed_u8.gltf", gltfU8Json.toByteArray(Charsets.UTF_8))
        assertTrue(u8Report.supported)
        val u8Uvs = u8Report.importedNode!!.mesh!!.uvs
        assertEquals(0.0f, u8Uvs[0], 0.01f)
        assertEquals(1.0f, u8Uvs[1], 0.01f)
        assertEquals(0.5f, u8Uvs[2], 0.02f)
        assertEquals(0.0f, u8Uvs[3], 0.01f)
        assertEquals(1.0f, u8Uvs[4], 0.01f)
        assertEquals(0.5f, u8Uvs[5], 0.02f)

        // Malformed GLB with corrupt JSON chunk must return unsupported instead of throwing
        val badJson = "{not valid json".toByteArray(Charsets.UTF_8)
        val badGlb = ByteBuffer.allocate(20 + badJson.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put('g'.code.toByte()).put('l'.code.toByte()).put('T'.code.toByte()).put('F'.code.toByte())
            putInt(2)
            putInt(20 + badJson.size)
            putInt(badJson.size)
            putInt(0x4E4F534A)
            put(badJson)
        }.array()
        assertFalse(ModelImporter.importFromBytes(null, "corrupt.glb", badGlb).supported)

        // DAE with < 3 vertices must return unsupported without crashing
        val tinyDae = """<COLLADA><float_array id="p" count="3">0 0 0</float_array><p>0 0 0</p></COLLADA>"""
        assertFalse(ModelImporter.importFromBytes(null, "tiny.dae", tinyDae.toByteArray()).supported)

        // PLY with negative counts or out-of-range face indices must never crash
        val negPly = "ply\nformat ascii 1.0\nelement vertex -5\nelement face -2\nend_header\n"
        assertFalse(ModelImporter.importFromBytes(null, "neg.ply", negPly.toByteArray()).supported)

        val badIdxPly = """
            ply
            format ascii 1.0
            element vertex 3
            element face 2
            end_header
            0 0 0
            1 0 0
            0 1 0
            3 0 1 2
            3 0 1 999
        """.trimIndent()
        val plyReport = ModelImporter.importFromBytes(null, "bad_idx.ply", badIdxPly.toByteArray())
        assertTrue(plyReport.supported)
        assertEquals(1, plyReport.triangleCount)

        // OBJ with out-of-range negative index (-99) must reject that face instead of clamping to vertex 0
        val badObj = """
            v 0 0 0
            v 1 0 0
            v 0 1 0
            f -99 -2 -1
        """.trimIndent()
        assertFalse(ModelImporter.importFromBytes(null, "bad_neg.obj", badObj.toByteArray()).supported)
    }

    @Test
    fun `rigid body physics clamps stacked bodies above floor after pairwise separation`() {
        val bottom = PhysicsSimBody(
            nodeId = "bottom",
            isDynamic = true,
            mass = 1f,
            bounciness = 0.2f,
            friction = 0.5f,
            gravityScale = 1f,
            radius = 0.5f,
            halfHeight = 0.5f,
            position = Vec3(0f, 0.5f, 0f),
            velocity = Vec3(0f, 0f, 0f)
        )
        val top = PhysicsSimBody(
            nodeId = "top",
            isDynamic = true,
            mass = 5f,
            bounciness = 0.2f,
            friction = 0.5f,
            gravityScale = 1f,
            radius = 0.5f,
            halfHeight = 0.5f,
            position = Vec3(0f, 0.9f, 0f),
            velocity = Vec3(0f, -4f, 0f)
        )

        repeat(30) {
            RigidBodyPhysicsEngine.stepBodies(listOf(bottom, top), 1f / 90f)
            assertTrue("Bottom body must never sink below floor", bottom.position.y >= bottom.halfHeight - 1e-4f)
            assertTrue("Top body must never sink below floor", top.position.y >= top.halfHeight - 1e-4f)
        }
    }

    @Test
    fun `viewmodel hierarchy deletion bone deletion keyframe dedupe text bold and exit cleanup work correctly`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)

        // 1. 3D Text respects bold = false
        vm.add3DTextNode("SLIM TEXT", 0xFFF8FAFC, 0.2f, 0.6f, bold = false)
        val slimTextId = vm.uiState.value.selectedNodeId!!
        val slimTextNode = vm.uiState.value.scene.nodes.first { it.id == slimTextId }
        assertEquals(false, slimTextNode.textData?.bold)

        // 2. Keyframe duplicate / paste / move deduplicate at same (node, bone, frame, property)
        vm.addPrimitive(PrimitiveKind.CUBE)
        val cubeId = vm.uiState.value.selectedNodeId!!
        vm.scrubToFrame(0f)
        vm.updateSelectedTransform(Transform3D(position = Vec3(1f, 0f, 0f)))
        vm.insertKeyframeAtCurrentFrame()
        val kf0Pos = vm.uiState.value.scene.timeline.keyframes.first {
            it.targetNodeId == cubeId && it.frame == 0 && it.property == com.example.engine.model.KeyframeProperty.POSITION
        }

        vm.scrubToFrame(10f)
        vm.updateSelectedTransform(Transform3D(position = Vec3(9f, 0f, 0f)))
        vm.insertKeyframeAtCurrentFrame()

        vm.selectKeyframe(kf0Pos.id)
        vm.duplicateSelectedKeyframe(offsetFrames = 10)
        val atFrame10AfterDup = vm.uiState.value.scene.timeline.keyframes.filter {
            it.targetNodeId == cubeId && it.frame == 10 && it.property == com.example.engine.model.KeyframeProperty.POSITION
        }
        assertEquals("Duplicate onto occupied slot must replace existing keyframe", 1, atFrame10AfterDup.size)
        assertEquals(1f, atFrame10AfterDup.first().vec3Value.x, 0.01f)

        vm.selectKeyframe(kf0Pos.id)
        vm.copySelectedKeyframe()
        vm.scrubToFrame(10f)
        vm.pasteKeyframeAtPlayhead()
        val atFrame10AfterPaste = vm.uiState.value.scene.timeline.keyframes.filter {
            it.targetNodeId == cubeId && it.frame == 10 && it.property == com.example.engine.model.KeyframeProperty.POSITION
        }
        assertEquals("Paste onto occupied slot must replace existing keyframe", 1, atFrame10AfterPaste.size)

        vm.selectKeyframe(kf0Pos.id)
        vm.moveSelectedKeyframe(10)
        val atFrame10AfterMove = vm.uiState.value.scene.timeline.keyframes.filter {
            it.targetNodeId == cubeId && it.frame == 10 && it.property == com.example.engine.model.KeyframeProperty.POSITION
        }
        assertEquals("Move onto occupied slot must replace existing keyframe", 1, atFrame10AfterMove.size)

        // 3. Hierarchy parenting, cycle rejection, bone deletion, and node deletion cleanup
        vm.addPrimitive(PrimitiveKind.CAPSULE)
        vm.attachHumanoidRigToSelected()
        val charId = vm.uiState.value.selectedNodeId!!
        val charNode = vm.uiState.value.scene.nodes.first { it.id == charId && it.skeleton != null }
        vm.addPrimitive(PrimitiveKind.SPHERE)
        val propId = vm.uiState.value.selectedNodeId!!

        // Attach prop to character's head bone
        vm.attachNodeToBone(propId, charNode.id, "head")
        val attachedProp = vm.uiState.value.scene.nodes.first { it.id == propId }
        assertEquals(charNode.id, attachedProp.parentId)
        assertEquals("head", attachedProp.parentBoneId)

        // Re-parenting via setNodeParent must clear stale parentBoneId
        vm.addPrimitive(PrimitiveKind.CUBE)
        val otherId = vm.uiState.value.selectedNodeId!!
        vm.setNodeParent(propId, otherId)
        val reparentedProp = vm.uiState.value.scene.nodes.first { it.id == propId }
        assertEquals(otherId, reparentedProp.parentId)
        assertNull("setNodeParent must clear parentBoneId", reparentedProp.parentBoneId)

        // attachNodeToBone must reject ancestor->descendant cycles
        vm.setNodeParent(charNode.id, propId)
        vm.attachNodeToBone(propId, charNode.id, "head")
        val cycleCheckProp = vm.uiState.value.scene.nodes.first { it.id == propId }
        assertFalse("attachNodeToBone must reject cycle", cycleCheckProp.parentId == charNode.id)

        // Detach character back to root, attach prop to head bone, add bone keyframe, then delete head bone
        vm.setNodeParent(charNode.id, null)
        vm.attachNodeToBone(propId, charNode.id, "head")
        vm.setEditorMode(EditorMode.POSE)
        vm.selectNode(charNode.id, "head")
        vm.insertKeyframeAtCurrentFrame()
        val headKf = vm.uiState.value.scene.timeline.keyframes.firstOrNull {
            it.targetNodeId == charNode.id && it.targetBoneId == "head"
        }
        assertNotNull(headKf)
        vm.selectKeyframe(headKf!!.id)

        vm.deleteSelectedBone()
        val updatedChar = vm.uiState.value.scene.nodes.first { it.id == charNode.id }
        val updatedSkel = updatedChar.skeleton!!
        val remainingBoneCount = updatedSkel.bones.size
        assertFalse("Deleted bone must be removed from skeleton", updatedSkel.bones.any { it.id == "head" })
        assertTrue(
            "Orphan bone keyframes must be removed",
            vm.uiState.value.scene.timeline.keyframes.none { it.targetNodeId == charNode.id && it.targetBoneId == "head" }
        )
        assertNull("Stale selectedKeyframeId must be cleared", vm.uiState.value.selectedKeyframeId)
        assertNull(
            "Prop attached to deleted bone must clear parentBoneId",
            vm.uiState.value.scene.nodes.first { it.id == propId }.parentBoneId
        )
        assertTrue(
            "Rebound mesh jointIndices must remain within remaining bone count",
            updatedChar.mesh!!.jointIndices.all { it in 0 until remainingBoneCount }
        )

        // Deleting character must clear child's parentBoneId, track hidden/locked sets, and multi-selection
        val remainingBoneId = updatedSkel.bones.first().id
        vm.attachNodeToBone(propId, charNode.id, remainingBoneId)
        vm.toggleTrackVisibility(charNode.id)
        vm.toggleTrackLock(charNode.id)
        vm.toggleNodeMultiSelect(charNode.id)
        vm.selectNode(charNode.id)
        vm.deleteSelectedNode()

        val orphanedProp = vm.uiState.value.scene.nodes.first { it.id == propId }
        assertNull(orphanedProp.parentId)
        assertNull(orphanedProp.parentBoneId)
        assertFalse(charNode.id in vm.uiState.value.scene.timeline.hiddenTrackNodeIds)
        assertFalse(charNode.id in vm.uiState.value.scene.timeline.lockedTrackNodeIds)
        assertFalse(charNode.id in vm.uiState.value.multiSelectedNodeIds)

        // 4. Exiting editor during an active modal preview must discard temporary preview clips
        vm.selectNode(propId)
        val clipsBeforePreview = vm.uiState.value.scene.timeline.clips
        vm.openModal(EditorModalSheet.ANIMATION_LIBRARY)
        vm.beginFullBodyPreview()
        vm.updateFullBodyPreview("fb_walk", autoFaceAngleDeg = PreviewAngleTab.SIDE.yawDeg)
        assertEquals(clipsBeforePreview.size + 1, vm.uiState.value.scene.timeline.clips.size)

        vm.exitEditorToHub()
        assertEquals(
            "Exiting editor must discard uncommitted preview clip",
            clipsBeforePreview,
            vm.uiState.value.scene.timeline.clips
        )
    }
}
