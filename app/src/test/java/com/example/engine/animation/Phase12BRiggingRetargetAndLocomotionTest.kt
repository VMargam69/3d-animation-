package com.example.engine.animation

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.BoneNode
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Transform3D
import com.example.engine.model.UniversalMeshJoinEngine
import com.example.engine.model.Vec3
import com.example.engine.scripting.DraftRigScriptEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase12BRiggingRetargetAndLocomotionTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun buildAPoseHumanoidNode(height: Float = 1.36f): SceneNode {
        val s = height / 1.36f
        val parts = listOf(
            SceneNode(name = "P_Head", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(0f, 1.22f * s, 0f)), mesh = PrimitiveMeshFactory.createCube(0.26f * s)),
            SceneNode(name = "P_Torso", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(0f, 0.86f * s, 0f), scale = Vec3(0.34f * s, 0.44f * s, 0.20f * s)), mesh = PrimitiveMeshFactory.createCube(1f)),
            SceneNode(name = "P_Leg_L", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(-0.09f * s, 0.34f * s, 0f), scale = Vec3(0.11f * s, 0.68f * s, 0.12f * s)), mesh = PrimitiveMeshFactory.createCube(1f)),
            SceneNode(name = "P_Leg_R", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(0.09f * s, 0.34f * s, 0f), scale = Vec3(0.11f * s, 0.68f * s, 0.12f * s)), mesh = PrimitiveMeshFactory.createCube(1f)),
            // Arms angled ~42 degrees downward (classic A-pose)
            SceneNode(name = "P_Arm_L", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(-0.34f * s, 0.82f * s, 0f), rotation = Vec3(0f, 0f, 42f), scale = Vec3(0.46f * s, 0.09f * s, 0.09f * s)), mesh = PrimitiveMeshFactory.createCube(1f)),
            SceneNode(name = "P_Arm_R", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(0.34f * s, 0.82f * s, 0f), rotation = Vec3(0f, 0f, -42f), scale = Vec3(0.46f * s, 0.09f * s, 0.09f * s)), mesh = PrimitiveMeshFactory.createCube(1f))
        )
        val joined = UniversalMeshJoinEngine.joinNodes(parts, parts, "APose_Body", weldTol = 0f, centerPivotGround = true)
        assertTrue(joined.summary, joined.ok)
        return joined.joinedNode!!
    }

    private fun buildHumanoidSkeleton(height: Float, armDropDegFromHorizontal: Float): SkeletonData {
        val s = height / 1.80f
        val rad = Math.toRadians(armDropDegFromHorizontal.toDouble()).toFloat()
        val upperLen = 0.28f * s
        val foreLen = 0.26f * s
        val armDx = cos(rad)
        val armDy = -sin(rad)

        val pelvisY = 0.96f * s
        return SkeletonData(
            bones = listOf(
                BoneNode("pelvis", "Pelvis", null, Vec3(0f, pelvisY, 0f), 0.14f * s, tailOffset = Vec3(0f, 0.14f * s, 0f)),
                BoneNode("spine", "Spine", "pelvis", Vec3(0f, 0.20f * s, 0f), 0.26f * s, tailOffset = Vec3(0f, 0.26f * s, 0f)),
                BoneNode("head", "Head", "spine", Vec3(0f, 0.34f * s, 0f), 0.22f * s, tailOffset = Vec3(0f, 0.22f * s, 0f)),
                BoneNode("l_upper_arm", "L_UpperArm", "spine", Vec3(-0.18f * s, 0.26f * s, 0f), upperLen, tailOffset = Vec3(-armDx * upperLen, armDy * upperLen, 0f)),
                BoneNode("l_forearm", "L_ForeArm", "l_upper_arm", Vec3(-armDx * upperLen, armDy * upperLen, 0f), foreLen, tailOffset = Vec3(-armDx * foreLen, armDy * foreLen, 0f)),
                BoneNode("r_upper_arm", "R_UpperArm", "spine", Vec3(0.18f * s, 0.26f * s, 0f), upperLen, tailOffset = Vec3(armDx * upperLen, armDy * upperLen, 0f)),
                BoneNode("r_forearm", "R_ForeArm", "r_upper_arm", Vec3(armDx * upperLen, armDy * upperLen, 0f), foreLen, tailOffset = Vec3(armDx * foreLen, armDy * foreLen, 0f)),
                BoneNode("l_thigh", "L_Thigh", "pelvis", Vec3(-0.10f * s, -0.04f * s, 0f), 0.44f * s, tailOffset = Vec3(0f, -0.44f * s, 0f)),
                BoneNode("l_shin", "L_Shin", "l_thigh", Vec3(0f, -0.44f * s, 0f), 0.43f * s, tailOffset = Vec3(0f, -0.43f * s, 0f)),
                BoneNode("r_thigh", "R_Thigh", "pelvis", Vec3(0.10f * s, -0.04f * s, 0f), 0.44f * s, tailOffset = Vec3(0f, -0.44f * s, 0f)),
                BoneNode("r_shin", "R_Shin", "r_thigh", Vec3(0f, -0.44f * s, 0f), 0.43f * s, tailOffset = Vec3(0f, -0.43f * s, 0f))
            )
        )
    }

    @Test
    fun testAutoRigMedialSnappingCentersBonesInsideAPoseArms() {
        val body = buildAPoseHumanoidNode(1.36f)
        val rigged = AutoRigEngine.autoRigNode(body, AutoRigTemplate.HUMAN, voxelRes = 24)
        val skel = rigged.skeleton
        assertNotNull(skel)
        val mesh = rigged.mesh!!
        val bounds = mesh.computeLocalBounds()
        val joints = skel!!.computeWorldJointPositions(emptyMap())

        // Verify left/right forearm and hand bones stay inside mesh lateral/vertical bounds
        // and sit low near the angled A-pose arms rather than floating near the shoulders.
        val shoulderY = joints["l_shoulder"]!!.first.y
        for (armBoneId in listOf("l_forearm", "r_forearm", "l_hand", "r_hand")) {
            val head = joints[armBoneId]!!.first
            assertTrue("$armBoneId head.x out of bounds", head.x >= bounds.min.x && head.x <= bounds.max.x)
            assertTrue("$armBoneId head.y out of bounds", head.y >= bounds.min.y && head.y <= bounds.max.y)
            assertTrue("$armBoneId (${head.y}) should snap below shoulder ($shoulderY)", head.y < shoulderY - 0.05f)
        }
        assertTrue("l_forearm must be on -X side", joints["l_forearm"]!!.first.x < 0f)
        assertTrue("r_forearm must be on +X side", joints["r_forearm"]!!.first.x > 0f)
        assertTrue("l_hand must be farther out than l_forearm", joints["l_hand"]!!.first.x < joints["l_forearm"]!!.first.x)
        assertTrue("r_hand must be farther out than r_forearm", joints["r_hand"]!!.first.x > joints["r_forearm"]!!.first.x)
    }

    @Test
    fun testAutoRigAppliesLaplacianWeightSmoothing() {
        val body = buildAPoseHumanoidNode(1.36f)
        val rigged = AutoRigEngine.autoRigNode(body, AutoRigTemplate.HUMAN, voxelRes = 24)
        val mesh = rigged.mesh!!
        assertEquals(mesh.vertexCount * 4, mesh.jointWeights.size)

        var blendedVerts = 0
        for (v in 0 until mesh.vertexCount) {
            val w0 = mesh.jointWeights[v * 4]
            val w1 = mesh.jointWeights[v * 4 + 1]
            val w2 = mesh.jointWeights[v * 4 + 2]
            val w3 = mesh.jointWeights[v * 4 + 3]
            assertTrue("Weight NaN at vert $v", w0.isFinite() && w1.isFinite() && w2.isFinite() && w3.isFinite())
            val sum = w0 + w1 + w2 + w3
            assertEquals("Normalized weight sum at vert $v", 1.0f, sum, 1e-2f)
            if (w1 > 0.02f) blendedVerts++
        }
        assertTrue("Laplacian smoothing must create multi-bone blended vertices (got $blendedVerts)", blendedVerts > 0)
        assertTrue("DQS must be enabled", rigged.useDualQuaternionSkinning)
    }

    @Test
    fun testUniversalArmRetargetingLowersTPoseAndAPoseDuringWalk() {
        val walkEval = FullBodyAnimationCatalog.evaluate("fb_walk", phase = 0.25f, timeSec = 0.4f)
        val tPoseSkel = buildHumanoidSkeleton(1.65f, armDropDegFromHorizontal = 0f)
        val aPoseSkel = buildHumanoidSkeleton(1.36f, armDropDegFromHorizontal = 45f)
        val armsDownSkel = buildHumanoidSkeleton(1.75f, armDropDegFromHorizontal = 85f)

        val tMapped = UniversalBoneMapper.remapBoneRotations(tPoseSkel, walkEval.boneRotations)
        val aMapped = UniversalBoneMapper.remapBoneRotations(aPoseSkel, walkEval.boneRotations)
        val dMapped = UniversalBoneMapper.remapBoneRotations(armsDownSkel, walkEval.boneRotations)

        fun rotatedArmY(skel: SkeletonData, boneId: String, rot: Vec3): Float {
            val restJoints = skel.computeWorldJointPositions(emptyMap())
            val head = restJoints[boneId]!!.first
            val child = skel.bones.first { it.parentId == boneId }
            val d = restJoints[child.id]!!.first - head
            val m = Math3D.createTrsMatrix(Vec3.ZERO, rot, Vec3.ONE)
            return Math3D.transformPoint(m, d).y
        }

        // Verify both left and right upper arms rotate strictly downward for T-pose and A-pose
        for (armId in listOf("l_upper_arm", "r_upper_arm")) {
            val tBaseY = rotatedArmY(tPoseSkel, armId, walkEval.boneRotations[armId]!!)
            val tNewY = rotatedArmY(tPoseSkel, armId, tMapped[armId]!!)
            assertTrue("T-pose $armId must lower downward ($tNewY < $tBaseY)", tNewY < tBaseY - 0.15f)

            val aBaseY = rotatedArmY(aPoseSkel, armId, walkEval.boneRotations[armId]!!)
            val aNewY = rotatedArmY(aPoseSkel, armId, aMapped[armId]!!)
            assertTrue("A-pose $armId must lower downward ($aNewY < $aBaseY)", aNewY < aBaseY - 0.04f)

            // Arms-Down bind pose must remain unchanged (no extra adduction offset)
            assertEquals("Arms-down $armId Z must stay unchanged", walkEval.boneRotations[armId]!!.z, dMapped[armId]!!.z, 1e-3f)
        }
    }

    @Test
    fun testHighArmGestureNotSuppressedByArmRetargeting() {
        val tPoseSkel = buildHumanoidSkeleton(1.65f, armDropDegFromHorizontal = 0f)
        val highArmRotations = mapOf(
            "l_upper_arm" to Vec3(-130f, 0f, -15f),
            "r_upper_arm" to Vec3(-10f, 0f, 95f)
        )
        val mapped = UniversalBoneMapper.remapBoneRotations(tPoseSkel, highArmRotations)
        assertEquals("Overhead X=-130 arm must not be forced downward", -15f, mapped["l_upper_arm"]!!.z, 1e-2f)
        assertEquals("High Z=95 arm must not be forced downward", 95f, mapped["r_upper_arm"]!!.z, 1e-2f)
    }

    @Test
    fun testProportionAwareFloorClampPreventsMidAirFloating() {
        for (h in listOf(1.36f, 0.85f)) {
            val skel = buildHumanoidSkeleton(height = h, armDropDegFromHorizontal = 45f)
            var maxRootY = Float.NEGATIVE_INFINITY
            var minLowestY = Float.POSITIVE_INFINITY
            for (step in 0 until 20) {
                val phase = step / 20f
                val res = FullBodyAnimationCatalog.evaluate("fb_walk", phase = phase, timeSec = phase * 1.5f, skeleton = skel)
                if (res.rootPositionDelta.y > maxRootY) maxRootY = res.rootPositionDelta.y
                val lowY = FullBodyAnimationCatalog.computeLowestBodyPointY(
                    res.rootPositionDelta, res.rootRotationDelta, res.boneRotations, skel
                )
                if (lowY < minLowestY) minLowestY = lowY
            }
            assertTrue("Height ${h}m walk must stay grounded (maxRootY=$maxRootY <= 0.08)", maxRootY <= 0.08f)
            assertTrue("Height ${h}m lowest foot must stay >= -0.02 (got $minLowestY)", minLowestY >= -0.02f)
        }
    }

    @Test
    fun testBalancedWalkTorsoStabilityNoExtremeSidewaysLean() {
        val skel = buildHumanoidSkeleton(1.36f, armDropDegFromHorizontal = 45f)
        for (step in 0 until 20) {
            val phase = step / 20f
            val res = FullBodyAnimationCatalog.evaluate("fb_walk", phase = phase, timeSec = phase * 1.5f, skeleton = skel)
            val mapped = UniversalBoneMapper.remapBoneRotations(skel, res.boneRotations)
            val pelvisZ = mapped["pelvis"]?.z ?: 0f
            val spineZ = mapped["spine"]?.z ?: 0f
            assertTrue("Pelvis Z roll too high at phase $phase: $pelvisZ", abs(pelvisZ) <= 8f)
            assertTrue("Combined torso Z roll too high at phase $phase: ${pelvisZ + spineZ}", abs(pelvisZ + spineZ) <= 10f)
        }
    }

    @Test
    fun testEndToEndMultiPartJoinAutoRigAndSmoothWalk() {
        val script = """
            import dpy
            dpy.box(0.32, 0.42, 0.20, name='Hero_Torso', pos=(0.0, 0.86, 0.0))
            dpy.box(0.24, 0.24, 0.24, name='Hero_Head', pos=(0.0, 1.22, 0.0))
            dpy.box(0.11, 0.62, 0.11, name='Hero_Leg_L', pos=(-0.09, 0.31, 0.0))
            dpy.box(0.11, 0.62, 0.11, name='Hero_Leg_R', pos=(0.09, 0.31, 0.0))
            dpy.box(0.44, 0.09, 0.09, name='Hero_Arm_L', pos=(-0.34, 0.82, 0.0), rot=(0.0, 0.0, 42.0))
            dpy.box(0.44, 0.09, 0.09, name='Hero_Arm_R', pos=(0.34, 0.82, 0.0), rot=(0.0, 0.0, -42.0))
            dpy.auto_rig_assembly(prefix='Hero_', name='Hero_Rig', template='HUMAN', voxel_res=24)
        """.trimIndent()
        val sRes = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${sRes.error}", sRes.ok)
        val rigged = sRes.scene.nodes.firstOrNull { it.name == "Hero_Rig" }
        assertNotNull("Hero_Rig must exist", rigged)
        assertNotNull("Skeleton must be attached", rigged!!.skeleton)

        val clip = AnimationClipTrack(
            targetNodeId = rigged.id,
            clipName = "Walk",
            presetId = FullBodyAnimationCatalog.encodeClipId("fb_walk"),
            startFrame = 0,
            durationFrames = 44,
            loop = true
        )
        val sceneWithClip = sRes.scene.copy(
            timeline = sRes.scene.timeline.copy(clips = listOf(clip), totalFrames = 60)
        )

        for (f in 0 until 12) {
            val evaluated = AnimationEvaluator.evaluate(sceneWithClip, frame = f * 3.5f)
            val nodeEval = evaluated.nodeStates[rigged.id]
            assertNotNull("Evaluated node missing at frame $f", nodeEval)
            val pos = nodeEval!!.transform.position
            assertTrue("Grounded pos.y must stay <= 0.10 at frame $f (got ${pos.y})", pos.y.isFinite() && pos.y <= 0.10f)
            val boneMatrices = rigged.skeleton!!.computeBoneWorldMatrices(nodeEval.boneRotations)
            assertTrue("Bone matrices must exist", boneMatrices.isNotEmpty())
            for (mat in boneMatrices.values) {
                for (v in mat) {
                    assertTrue("NaN bone matrix value at frame $f", v.isFinite())
                }
            }
            val lArmRot = nodeEval.boneRotations["l_upper_arm"]
            val rArmRot = nodeEval.boneRotations["r_upper_arm"]
            assertNotNull("l_upper_arm rotation must be evaluated", lArmRot)
            assertNotNull("r_upper_arm rotation must be evaluated", rArmRot)
            assertTrue("l_upper_arm rotation must be finite", lArmRot!!.x.isFinite() && lArmRot.y.isFinite() && lArmRot.z.isFinite())
            assertTrue("r_upper_arm rotation must be finite", rArmRot!!.x.isFinite() && rArmRot.y.isFinite() && rArmRot.z.isFinite())
        }
    }

    @Test
    fun testStaticGuardrailsPhase12B() {
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        assertEquals("Must preserve exactly 282 py_bind calls", 282, Regex("""\bpy_bind\(""").findAll(cppJni).count())

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals("Sub-skills count must stay at 11", 11, subSkills.size)

        val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
        val storagePerms = Regex("""READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE|READ_MEDIA_IMAGES|READ_MEDIA_VIDEO""").findAll(manifest).count()
        assertEquals("Must have zero legacy storage permissions", 0, storagePerms)

        val bannedBrands = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val autoRig = File(root, "app/src/main/java/com/example/engine/animation/AutoRigEngine.kt").readText()
        val fbCatalog = File(root, "app/src/main/java/com/example/engine/animation/FullBodyAnimationCatalog.kt").readText()
        val animEval = File(root, "app/src/main/java/com/example/engine/animation/AnimationEvaluator.kt").readText()
        val scan = (autoRig + "\n" + fbCatalog + "\n" + animEval).lowercase()
        val hits = bannedBrands.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected standalone brand hits found: $hits", hits.isEmpty())
    }
}
