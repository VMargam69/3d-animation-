package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.AutoRigEngine
import com.example.engine.animation.AutoRigTemplate
import com.example.engine.animation.CreatureMotionEngine
import com.example.engine.model.BoneNode
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.Math3D
import com.example.engine.model.MeshData
import com.example.engine.model.NativeMathBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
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
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4AutoRigAndMotionTest {

    private fun buildBoxMesh(
        cx: Float,
        cy: Float,
        cz: Float,
        sx: Float,
        sy: Float,
        sz: Float
    ): MeshData {
        val base = PrimitiveMeshFactory.createCube()
        val verts = FloatArray(base.vertices.size)
        for (i in verts.indices step 3) {
            verts[i] = base.vertices[i] * sx + cx
            verts[i + 1] = base.vertices[i + 1] * sy + cy
            verts[i + 2] = base.vertices[i + 2] * sz + cz
        }
        return base.copy(vertices = verts)
    }

    private fun combineMeshes(a: MeshData, b: MeshData): MeshData {
        val vCountA = a.vertices.size / 3
        val verts = a.vertices + b.vertices
        val norms = a.normals + b.normals
        val uvs = a.uvs + b.uvs
        val idxB = IntArray(b.indices.size) { b.indices[it] + vCountA }
        val indices = a.indices + idxB
        val vCount = verts.size / 3
        return MeshData(
            vertices = verts,
            normals = norms,
            uvs = uvs,
            indices = indices,
            jointIndices = IntArray(vCount * 4),
            jointWeights = FloatArray(vCount * 4) { if (it % 4 == 0) 1f else 0f }
        )
    }

    @Test
    fun geodesicVoxelBindingPreservesPartitionOfUnityAndPreventsCrossLimbBleed() {
        // Two separate parallel leg pillars separated by empty air gap in X in [-0.15, +0.15]
        val leftPillar = buildBoxMesh(cx = -0.35f, cy = 1.0f, cz = 0f, sx = 0.25f, sy = 2.0f, sz = 0.25f)
        val rightPillar = buildBoxMesh(cx = +0.35f, cy = 1.0f, cz = 0f, sx = 0.25f, sy = 2.0f, sz = 0.25f)
        val combined = combineMeshes(leftPillar, rightPillar)
        val leftVertCount = leftPillar.vertices.size / 3
        val totalVerts = combined.vertices.size / 3

        val boneHeads = floatArrayOf(
            -0.35f, 0.2f, 0f,
            +0.35f, 0.2f, 0f
        )
        val boneTails = floatArrayOf(
            -0.35f, 1.8f, 0f,
            +0.35f, 1.8f, 0f
        )

        val (ji, jw) = NativeMathBridge.computeGeodesicVoxelWeights(
            vertices = combined.vertices,
            indices = combined.indices,
            boneHeads = boneHeads,
            boneTails = boneTails,
            voxelRes = 40
        )

        assertEquals(totalVerts * 4, ji.size)
        assertEquals(totalVerts * 4, jw.size)

        var leftPrimaryAvg = 0f
        var rightPrimaryAvg = 0f
        for (v in 0 until totalVerts) {
            var sum = 0f
            var wBone0 = 0f
            var wBone1 = 0f
            for (k in 0 until 4) {
                val idx = ji[v * 4 + k]
                val w = jw[v * 4 + k]
                assertTrue("Weight must be finite", w.isFinite())
                assertTrue("Weight must be >= 0", w >= -1e-6f)
                assertTrue("Bone index must be valid", idx in 0..1)
                sum += w
                if (idx == 0) wBone0 += w
                if (idx == 1) wBone1 += w
            }
            assertEquals("Weights must sum to 1.0 (partition of unity)", 1.0f, sum, 1e-3f)
            if (v < leftVertCount) leftPrimaryAvg += wBone0 else rightPrimaryAvg += wBone1
        }
        leftPrimaryAvg /= leftVertCount
        rightPrimaryAvg /= (totalVerts - leftVertCount)

        assertTrue("Left pillar must bind cleanly to Bone 0 without cross-air bleed (got $leftPrimaryAvg)", leftPrimaryAvg > 0.90f)
        assertTrue("Right pillar must bind cleanly to Bone 1 without cross-air bleed (got $rightPrimaryAvg)", rightPrimaryAvg > 0.90f)
    }

    @Test
    fun dualQuaternionSkinningPreservesVolumeOn180DegTwistAndAntipodalHemisphere() {
        // Ring of 16 vertices at mid-height (Y = 1.0, radius = 0.5) weighted 50/50 between Bone 0 (identity) and Bone 1 (176° Y-twist)
        val count = 16
        val radius = 0.5f
        val vertices = FloatArray(count * 3)
        val ji = IntArray(count * 4)
        val jw = FloatArray(count * 4)
        for (i in 0 until count) {
            val a = (i.toFloat() / count) * 2f * PI.toFloat()
            vertices[i * 3] = cos(a) * radius
            vertices[i * 3 + 1] = 1.0f
            vertices[i * 3 + 2] = sin(a) * radius
            ji[i * 4] = 0
            ji[i * 4 + 1] = 1
            jw[i * 4] = 0.5f
            jw[i * 4 + 1] = 0.5f
        }

        val identity = Math3D.identity()
        val twist176 = Math3D.createTrsMatrix(Vec3.ZERO, Vec3(0f, 176f, 0f), Vec3.ONE)
        val skinPalette = FloatArray(32)
        System.arraycopy(identity, 0, skinPalette, 0, 16)
        System.arraycopy(twist176, 0, skinPalette, 16, 16)

        val outLbs = FloatArray(count * 3)
        val outDqs = FloatArray(count * 3)

        NativeMathBridge.skinAndTransformVertices(
            vertices = vertices,
            jointIndices = ji,
            jointWeights = jw,
            skinPalette = skinPalette,
            modelMatrix = identity,
            vertexCount = count,
            maxBones = 2,
            outWorldVerts = outLbs,
            useDualQuaternion = false
        )
        NativeMathBridge.skinAndTransformVertices(
            vertices = vertices,
            jointIndices = ji,
            jointWeights = jw,
            skinPalette = skinPalette,
            modelMatrix = identity,
            vertexCount = count,
            maxBones = 2,
            outWorldVerts = outDqs,
            useDualQuaternion = true
        )

        var avgRadiusLbs = 0f
        var avgRadiusDqs = 0f
        for (i in 0 until count) {
            assertTrue("DQS vertex must be finite", outDqs[i * 3].isFinite() && outDqs[i * 3 + 2].isFinite())
            avgRadiusLbs += hypot(outLbs[i * 3], outLbs[i * 3 + 2])
            avgRadiusDqs += hypot(outDqs[i * 3], outDqs[i * 3 + 2])
        }
        avgRadiusLbs /= count
        avgRadiusDqs /= count

        assertTrue("LBS should collapse radius under 176-deg twist (got $avgRadiusLbs)", avgRadiusLbs < 0.05f)
        assertTrue("DQS MUST preserve cylinder volume radius >= 0.45 (got $avgRadiusDqs)", avgRadiusDqs >= 0.45f)

        // Verify antipodal shortest-path hemisphere stability: -176° vs +176° produces identical preserved radius with zero NaN
        val twistNeg176 = Math3D.createTrsMatrix(Vec3.ZERO, Vec3(0f, -176f, 0f), Vec3.ONE)
        val negPalette = FloatArray(32)
        System.arraycopy(identity, 0, negPalette, 0, 16)
        System.arraycopy(twistNeg176, 0, negPalette, 16, 16)
        val outNeg = FloatArray(count * 3)
        NativeMathBridge.skinAndTransformVerticesDqsKotlin(
            vertices = vertices,
            jointIndices = ji,
            jointWeights = jw,
            skinPalette = negPalette,
            modelMatrix = identity,
            vertexCount = count,
            maxBones = 2,
            outWorldVerts = outNeg
        )
        var avgRadiusNeg = 0f
        for (i in 0 until count) {
            assertTrue("Antipodal DQS vertex must be finite", outNeg[i * 3].isFinite() && outNeg[i * 3 + 2].isFinite())
            avgRadiusNeg += hypot(outNeg[i * 3], outNeg[i * 3 + 2])
        }
        avgRadiusNeg /= count
        assertEquals("Shortest-path hemisphere alignment must preserve exact radius on opposite-sign twist", avgRadiusDqs, avgRadiusNeg, 1e-3f)
    }

    @Test
    fun allSixAutoRigSpeciesTemplatesFitWithinMaxBonesAndProduceValidWeightsAndBoneMap() {
        val sampleMesh = PrimitiveMeshFactory.createCapsule(0.35f, 1.0f, 16)
        val baseNode = SceneNode(
            name = "CreatureMesh",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CAPSULE,
            mesh = sampleMesh
        )

        for (template in AutoRigTemplate.entries) {
            val rigged = AutoRigEngine.autoRigNode(baseNode, template, voxelRes = 28)
            val skel = rigged.skeleton
            assertNotNull("${template.name} skeleton must not be null", skel)
            assertTrue("${template.name} bone count must be in 8..32 (got ${skel!!.bones.size})", skel.bones.size in 8..SkeletonData.MAX_BONES)
            assertTrue("Auto-rigged node should enable Dual Quaternion Skinning by default", rigged.useDualQuaternionSkinning)

            val idSet = skel.bones.map { it.id }.toSet()
            assertEquals("${template.name} bone IDs must be unique", skel.bones.size, idSet.size)
            for (b in skel.bones) {
                if (b.parentId != null) {
                    assertTrue("${template.name} parent '${b.parentId}' must exist", b.parentId in idSet)
                }
            }

            // Check bound mesh partition of unity
            val bound = rigged.mesh!!
            val vCount = bound.vertices.size / 3
            assertEquals(vCount * 4, bound.jointWeights.size)
            for (v in 0 until vCount) {
                val sum = bound.jointWeights[v * 4] + bound.jointWeights[v * 4 + 1] +
                    bound.jointWeights[v * 4 + 2] + bound.jointWeights[v * 4 + 3]
                assertEquals("${template.name} vertex $v weight sum", 1.0f, sum, 1e-3f)
            }

            val aiMap = AutoRigEngine.buildBoneMapForAi(rigged)
            assertTrue("AI Bone Map must list node name", aiMap.contains("CreatureMesh"))
            assertTrue("AI Bone Map must include dpy.pose_bone helper", aiMap.contains("dpy.pose_bone"))
        }
    }

    @Test
    fun boneSocketAttachmentTracksMovingCharacterBoneAcrossFrames() {
        val heroMesh = buildBoxMesh(0f, 0.9f, 0f, 0.6f, 1.8f, 0.4f)
        val heroNode = AutoRigEngine.autoRigNode(
            SceneNode(id = "hero_1", name = "Hero", nodeType = NodeType.MESH, mesh = heroMesh),
            AutoRigTemplate.HUMAN,
            voxelRes = 24
        )
        val upperArm = heroNode.skeleton!!.findBone("R_UpperArm")!!
        val swordNode = SceneNode(
            id = "sword_1",
            name = "Sword",
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.createCube(),
            transform = Transform3D(position = Vec3(5f, 0f, 5f)),
            attachedToNodeId = heroNode.id,
            attachedBoneName = "RightHand",
            socketOffsetPos = Vec3(0f, 0.25f, 0f)
        )

        val scene = SceneDocument(
            nodes = listOf(heroNode, swordNode),
            timeline = TimelineState(
                totalFrames = 60,
                keyframes = listOf(
                    Keyframe(
                        targetNodeId = heroNode.id,
                        targetBoneId = upperArm.id,
                        frame = 0,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = Vec3.ZERO
                    ),
                    Keyframe(
                        targetNodeId = heroNode.id,
                        targetBoneId = upperArm.id,
                        frame = 24,
                        property = KeyframeProperty.BONE_ROTATION,
                        vec3Value = Vec3(0f, 0f, 90f)
                    )
                )
            )
        )

        val eval0 = AnimationEvaluator.evaluate(scene, 0f)
        val eval24 = AnimationEvaluator.evaluate(scene, 24f)
        val m0 = eval0.nodeStates[swordNode.id]!!.worldMatrix
        val m24 = eval24.nodeStates[swordNode.id]!!.worldMatrix

        val dx = m24[12] - m0[12]
        val dy = m24[13] - m0[13]
        val dz = m24[14] - m0[14]
        val displacement = sqrt(dx * dx + dy * dy + dz * dz)

        assertTrue("Sword attached to RightHand must physically move when R_UpperArm rotates 90° (moved ${displacement}m)", displacement > 0.2f)
    }

    @Test
    fun creatureMotionGeneratorsProduceDeterministicPhaseAlignedKeyframes() {
        val baseMesh = PrimitiveMeshFactory.createCapsule(0.35f, 1.0f, 16)

        // 1. Snake Bone Wave
        val snake = AutoRigEngine.autoRigNode(SceneNode(id = "snake_1", name = "Cobra", nodeType = NodeType.MESH, mesh = baseMesh), AutoRigTemplate.SNAKE, voxelRes = 20)
        val waveKfs = CreatureMotionEngine.animateBoneWave(snake, bonePrefix = "Spine", axis = "Y", amplitudeDeg = 22f, speed = 1.5f, phaseLag = 0.6f, startFrame = 0, endFrame = 60)
        assertTrue("Snake wave should generate keyframes across spine bones", waveKfs.size >= 50)
        val spine1F12 = waveKfs.first { it.targetBoneId == "spine_01" && it.frame == 12 }.vec3Value.y
        val spine5F12 = waveKfs.first { it.targetBoneId == "spine_05" && it.frame == 12 }.vec3Value.y
        assertTrue("Traveling wave must produce phase-lagged distinct angles along spine", abs(spine1F12 - spine5F12) > 1.0f)

        // 2. Dragon Wing Flap (exact mirror symmetry)
        val dragon = AutoRigEngine.autoRigNode(SceneNode(id = "dragon_1", name = "Dragon", nodeType = NodeType.MESH, mesh = baseMesh), AutoRigTemplate.DRAGON, voxelRes = 20)
        val wingKfs = CreatureMotionEngine.animateWingFlap(dragon, amplitudeDeg = 40f, speed = 2.0f, startFrame = 0, endFrame = 60)
        assertTrue("Dragon wing flap should generate left & right wing keyframes", wingKfs.size >= 40)
        val lWingF6 = wingKfs.first { it.targetBoneId == "l_wing_1" && it.frame == 6 }.vec3Value.z
        val rWingF6 = wingKfs.first { it.targetBoneId == "r_wing_1" && it.frame == 6 }.vec3Value.z
        assertEquals("Left and right wings must mirror Z roll symmetrically", -lWingF6, rWingF6, 1e-3f)

        // 3. Quadruped Walk (diagonal pair FL vs FR opposite phase)
        val wolf = AutoRigEngine.autoRigNode(SceneNode(id = "wolf_1", name = "Wolf", nodeType = NodeType.MESH, mesh = baseMesh), AutoRigTemplate.QUADRUPED, voxelRes = 20)
        val walkKfs = CreatureMotionEngine.animateQuadrupedWalk(wolf, speed = 1.0f, strideDeg = 26f, bodyWeight = 0.6f, startFrame = 0, endFrame = 60)
        assertTrue("Quadruped walk should generate 4-leg + body keyframes", walkKfs.size >= 100)
        val flF6 = walkKfs.first { it.targetBoneId == "fl_upper" && it.frame == 6 }.vec3Value.x
        val frF6 = walkKfs.first { it.targetBoneId == "fr_upper" && it.frame == 6 }.vec3Value.x
        assertEquals("FL and FR upper legs must swing in exact opposite phase (180°)", -flF6, frF6, 1e-3f)
    }

    @Test
    fun sceneSerializerRoundTripsPhase4FieldsAndPreservesLegacyCompatibility() {
        val node = SceneNode(
            id = "prop_1",
            name = "MagicStaff",
            nodeType = NodeType.MESH,
            skeleton = SkeletonData(
                listOf(
                    BoneNode(id = "root", name = "Root", parentId = null, localOffset = Vec3(0f, 0.1f, 0f), length = 0.5f, tailOffset = Vec3(0f, 0.5f, 0.1f))
                )
            ),
            attachedToNodeId = "hero_1",
            attachedBoneName = "RightHand",
            socketOffsetPos = Vec3(0.1f, 0.2f, -0.05f),
            socketOffsetRot = Vec3(15f, -30f, 45f),
            useDualQuaternionSkinning = false
        )
        val doc = SceneDocument(nodes = listOf(node))
        val json = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(json).nodes.first()

        assertEquals("hero_1", restored.attachedToNodeId)
        assertEquals("RightHand", restored.attachedBoneName)
        assertEquals(0.1f, restored.socketOffsetPos.x, 1e-4f)
        assertEquals(0.2f, restored.socketOffsetPos.y, 1e-4f)
        assertEquals(-0.05f, restored.socketOffsetPos.z, 1e-4f)
        assertEquals(15f, restored.socketOffsetRot.x, 1e-4f)
        assertEquals(-30f, restored.socketOffsetRot.y, 1e-4f)
        assertEquals(45f, restored.socketOffsetRot.z, 1e-4f)
        assertFalse(restored.useDualQuaternionSkinning)
        assertEquals(0.5f, restored.skeleton!!.bones.first().tailOffset!!.y, 1e-4f)

        // Legacy JSON node without Phase 4A keys must default cleanly
        val legacyObj = JSONObject().apply {
            put("id", "legacy_1")
            put("name", "LegacyHero")
            put("nodeType", "MESH")
        }
        val legacyNode = SceneSerializer.deserializeNode(legacyObj)
        assertNull(legacyNode.attachedToNodeId)
        assertNull(legacyNode.attachedBoneName)
        assertEquals(Vec3.ZERO, legacyNode.socketOffsetPos)
        assertTrue("Legacy nodes must default to Dual Quaternion Skinning ON", legacyNode.useDualQuaternionSkinning)
    }

    @Test
    fun dpy145CommandsAre4WaySyncedExecutePhase4EndToEndAndPassUiHygieneAudit() {
        // 1. Strict 4-way sync at 145 unique ops (138 baseline + 7 new Phase 4A ops; pose_bone upgraded in-place)
        assertEquals(145, DpyApiRegistry.allCommands.size)
        assertEquals(145, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val cppCandidates = listOf(
            File("src/main/cpp/pocketpy_jni.cpp"),
            File("app/src/main/cpp/pocketpy_jni.cpp")
        )
        val cppFile = cppCandidates.firstOrNull { it.exists() }
        assertNotNull("pocketpy_jni.cpp must exist", cppFile)
        val cppText = cppFile!!.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,\s*dpy_[a-zA-Z0-9_]+\s*\);""")
        val boundOps = mutableSetOf<String>()
        bindRegex.findAll(cppText).forEach { m ->
            val sig = m.groupValues[1]
            assertTrue("PocketPy signature must be < 244 chars: $sig", sig.length < 244)
            assertFalse("PocketPy signature must NEVER contain [] default: $sig", sig.contains("=[]"))
            assertFalse("PocketPy signature must NEVER contain {} default: $sig", sig.contains("={}"))
            boundOps += sig.substringBefore("(").trim()
        }
        assertEquals("C++ pocketpy_jni.cpp must match DpyApiRegistry.allOps 1:1 (145 ops)", DpyApiRegistry.allOps, boundOps)

        // 2. End-to-end Phase 4A script execution
        val script = """
            import dpy
            dpy.add_primitive(kind='capsule', name='DragonMesh', x=0.0, y=1.0, z=0.0)
            dpy.add_primitive(kind='cube', name='Crown', x=4.0, y=0.0, z=0.0, sx=0.3, sy=0.3, sz=0.3)
            dpy.auto_rig_mesh(mesh_name='DragonMesh', template='DRAGON')
            dpy.list_bones(node_name='DragonMesh')
            dpy.pose_bone(name='DragonMesh', bone='Head', rx=15.0, ry=10.0, rz=0.0, frame=12)
            dpy.reset_pose(node_name='DragonMesh', frame=30)
            dpy.attach_to_bone(prop_name='Crown', char_name='DragonMesh', bone_name='Head', ox=0.0, oy=0.35, oz=0.0)
            dpy.animate_bone_wave(node_name='DragonMesh', bone_prefix='Tail', axis='Y', amplitude_deg=20.0, speed=1.5, phase_lag=0.5, start_frame=0, end_frame=60)
            dpy.animate_wing_flap(node_name='DragonMesh', left_prefix='L_Wing', right_prefix='R_Wing', amplitude_deg=35.0, speed=2.0, start_frame=0, end_frame=60)
            dpy.animate_quadruped_walk(node_name='DragonMesh', speed=1.0, stride_deg=20.0, body_weight=0.5, start_frame=0, end_frame=60)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Phase 4A script must succeed: ${result.error}", result.ok)
        val dragon = result.scene.nodes.firstOrNull { it.name == "DragonMesh" }
        val crown = result.scene.nodes.firstOrNull { it.name == "Crown" }
        assertNotNull(dragon)
        assertNotNull(crown)
        assertEquals(28, dragon!!.skeleton!!.bones.size)
        assertEquals(dragon.id, crown!!.attachedToNodeId)
        assertEquals("Head", crown.attachedBoneName)
        assertTrue("list_bones must emit bone summary into script logs", result.logs.any { it.contains("Bones of 'DragonMesh'") })
        assertTrue("Creature motion must generate BONE_ROTATION keyframes", result.scene.timeline.keyframes.any { it.property == KeyframeProperty.BONE_ROTATION })

        // 3. UI Hygiene Audit: 0 .blur(, 0 raw Slider(, 0 forbidden trademarks in Phase 4A UI files
        val uiRootCandidates = listOf(
            File("src/main/java/com/example/ui"),
            File("app/src/main/java/com/example/ui")
        )
        val uiRoot = uiRootCandidates.firstOrNull { it.exists() }
        assertNotNull("UI source folder must exist", uiRoot)
        val rawSliderRegex = Regex("""(?<![A-Za-z0-9_])Slider\s*\(""")
        val forbiddenBrands = listOf("Mixamo", "Maya", "Meshy", "Blender", "Prisma3D", "Pixar", "Unreal", "Unity")
        val phase4UiFile = File(uiRoot!!, "screens/Phase4RigInspectorCards.kt")
        assertTrue("Phase4RigInspectorCards.kt must exist", phase4UiFile.exists())
        val phase4UiText = phase4UiFile.readText()
        for (brand in forbiddenBrands) {
            assertFalse("Phase 4A UI must not mention third-party brand '$brand'", phase4UiText.contains(brand, ignoreCase = true))
        }
        uiRoot.walkTopDown().filter { it.extension == "kt" }.forEach { ktFile ->
            val src = ktFile.readText()
            assertFalse("Zero .blur( allowed in ${ktFile.name}", src.contains(".blur("))
            assertFalse("Zero raw Material Slider( allowed in ${ktFile.name}", rawSliderRegex.containsMatchIn(src))
        }
    }
}
