package com.example.engine.animation

import com.example.engine.gl.RenderConfig
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.CameraData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.UniversalMeshJoinEngine
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase12CTouchPickAndBodyPartRigTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun configurePicker(scene: SceneDocument, width: Int = 1080, height: Int = 1920): SceneViewportPicker {
        val picker = SceneViewportPicker()
        val evaluated = AnimationEvaluator.evaluate(scene, 0f)
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val camPos = picker.computeCameraMatrices(
            scene = scene,
            evaluated = evaluated,
            aspect = width.toFloat() / height.toFloat(),
            forExport = false,
            viewOut = view,
            projOut = proj,
            commitSnapshot = false
        )
        picker.updateCameraSnapshot(view, proj, camPos, width, height)
        return picker
    }

    /**
     * Builds a densely subdivided multi-part humanoid mesh (with ~200+ vertices per limb/torso)
     * so all 48 horizontal cross-section slices are cleanly populated just like a real imported model.
     */
    private fun buildSubdividedPart(
        name: String,
        pos: Vec3,
        scale: Vec3,
        rot: Vec3 = Vec3.ZERO
    ): SceneNode {
        val mesh = PrimitiveMeshFactory.createUvSphere(radius = 0.5f, slices = 16, stacks = 12)
        return SceneNode(
            name = name,
            nodeType = NodeType.MESH,
            transform = Transform3D(position = pos, rotation = rot, scale = scale),
            mesh = mesh
        )
    }

    private fun buildStylizedShortAPoseHumanoid(): SceneNode {
        // Total height ~1.36m (minY=0, maxY=1.36):
        // crotch ~0.58 (0.43), shoulder ~0.90 (0.66), neck ~0.98 (0.72), large helmet top ~1.36 (1.0)
        val parts = listOf(
            buildSubdividedPart("S_Helmet", pos = Vec3(0f, 1.18f, 0f), scale = Vec3(0.36f, 0.36f, 0.36f)),
            buildSubdividedPart("S_Neck", pos = Vec3(0f, 0.98f, 0f), scale = Vec3(0.11f, 0.08f, 0.11f)),
            buildSubdividedPart("S_Torso", pos = Vec3(0f, 0.77f, 0f), scale = Vec3(0.32f, 0.38f, 0.22f)),
            buildSubdividedPart("S_Leg_L", pos = Vec3(-0.095f, 0.29f, 0f), scale = Vec3(0.11f, 0.58f, 0.12f)),
            buildSubdividedPart("S_Leg_R", pos = Vec3(0.095f, 0.29f, 0f), scale = Vec3(0.11f, 0.58f, 0.12f)),
            buildSubdividedPart("S_Arm_L", pos = Vec3(-0.34f, 0.76f, 0f), rot = Vec3(0f, 0f, 40f), scale = Vec3(0.46f, 0.10f, 0.10f)),
            buildSubdividedPart("S_Arm_R", pos = Vec3(0.34f, 0.76f, 0f), rot = Vec3(0f, 0f, -40f), scale = Vec3(0.46f, 0.10f, 0.10f))
        )
        val joined = UniversalMeshJoinEngine.joinNodes(parts, parts, "Stylized_Short", weldTol = 0f, centerPivotGround = true)
        assertTrue(joined.summary, joined.ok)
        return joined.joinedNode!!
    }

    private fun buildTallTPoseHumanoid(): SceneNode {
        // Total height ~1.85m (minY=0, maxY=1.85):
        // crotch ~0.89 (0.48), shoulder ~1.48 (0.80), neck ~1.57 (0.85), head top ~1.85 (1.0)
        val parts = listOf(
            buildSubdividedPart("T_Head", pos = Vec3(0f, 1.72f, 0f), scale = Vec3(0.24f, 0.26f, 0.26f)),
            buildSubdividedPart("T_Neck", pos = Vec3(0f, 1.57f, 0f), scale = Vec3(0.11f, 0.08f, 0.11f)),
            buildSubdividedPart("T_Torso", pos = Vec3(0f, 1.22f, 0f), scale = Vec3(0.36f, 0.66f, 0.24f)),
            buildSubdividedPart("T_Leg_L", pos = Vec3(-0.11f, 0.445f, 0f), scale = Vec3(0.13f, 0.89f, 0.14f)),
            buildSubdividedPart("T_Leg_R", pos = Vec3(0.11f, 0.445f, 0f), scale = Vec3(0.13f, 0.89f, 0.14f)),
            buildSubdividedPart("T_Arm_L", pos = Vec3(-0.48f, 1.48f, 0f), scale = Vec3(0.68f, 0.11f, 0.11f)),
            buildSubdividedPart("T_Arm_R", pos = Vec3(0.48f, 1.48f, 0f), scale = Vec3(0.68f, 0.11f, 0.11f))
        )
        val joined = UniversalMeshJoinEngine.joinNodes(parts, parts, "Tall_TPose", weldTol = 0f, centerPivotGround = true)
        assertTrue(joined.summary, joined.ok)
        return joined.joinedNode!!
    }

    @Test
    fun testAutoRigNodeSetsNodeTypeCharacter() {
        val rawMeshNode = buildStylizedShortAPoseHumanoid()
        assertEquals(NodeType.MESH, rawMeshNode.nodeType)

        val rigged = AutoRigEngine.autoRigNode(rawMeshNode, AutoRigTemplate.HUMAN, voxelRes = 24)
        assertEquals("autoRigNode must promote nodeType to CHARACTER", NodeType.CHARACTER, rigged.nodeType)
        assertNotNull("Skeleton must be populated", rigged.skeleton)
        assertTrue("Expected 19 humanoid bones", rigged.skeleton!!.bones.size == 19)
        assertTrue("DQS must be enabled", rigged.useDualQuaternionSkinning)
    }

    @Test
    fun testPickAtScreenPointPrioritizesCharacterOverFrontCamera() {
        val charNode = buildStylizedShortAPoseHumanoid().copy(
            name = "Hero",
            nodeType = NodeType.CHARACTER,
            transform = Transform3D(position = Vec3(0f, 0f, 0f))
        )
        // Hero_Cam sits directly between viewport camera (0, 0.7, +4.0) and character (0, 0.7, 0)
        val heroCam = SceneNode(
            name = "Hero_Cam",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(0f, 0.70f, 1.80f)),
            camera = CameraData(isActive = false)
        )
        val scene = SceneDocument(
            nodes = listOf(heroCam, charNode),
            viewportCamera = ViewportCameraState(target = Vec3(0f, 0.70f, 0f), yawDeg = 0f, pitchDeg = 0f, distance = 4.0f)
        )
        val picker = configurePicker(scene, 1080, 1920)
        val (pickedId, pickedBone) = picker.pickAtScreenPoint(RenderConfig(scene = scene), 540f, 960f)
        assertEquals("Character must win over Hero_Cam helper directly in front", charNode.id, pickedId)
        assertNull(pickedBone)
    }

    @Test
    fun testPickAtScreenPointSelectsCameraWhenNoGeometryBehindIt() {
        val soloCam = SceneNode(
            name = "Solo_Cam",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(0f, 0.70f, 1.80f)),
            camera = CameraData(isActive = false)
        )
        val scene = SceneDocument(
            nodes = listOf(soloCam),
            viewportCamera = ViewportCameraState(target = Vec3(0f, 0.70f, 0f), yawDeg = 0f, pitchDeg = 0f, distance = 4.0f)
        )
        val picker = configurePicker(scene, 1080, 1920)
        val (pickedId, _) = picker.pickAtScreenPoint(RenderConfig(scene = scene), 540f, 960f)
        assertEquals("Camera helper must still be selectable with empty space behind it", soloCam.id, pickedId)
    }

    @Test
    fun testGizmoBasisRecognizesRiggedMeshNodeAsCharacter() {
        val riggedChar = AutoRigEngine.autoRigNode(buildStylizedShortAPoseHumanoid(), AutoRigTemplate.HUMAN, voxelRes = 24)
        // Simulate a legacy saved scene where nodeType is still MESH even though skeleton != null
        val legacyRiggedMesh = riggedChar.copy(nodeType = NodeType.MESH)
        val scene = SceneDocument(nodes = listOf(legacyRiggedMesh))
        val state = AnimationEvaluator.evaluate(scene, 0f).nodeStates[legacyRiggedMesh.id]!!

        val basis = SceneViewportPicker.computeGizmoBasis(legacyRiggedMesh, state, TransformTool.MOVE)
        assertTrue(
            "Rigged MESH gizmo origin must elevate to hips/pelvis Y (> 0.35m), got ${basis.origin.y}",
            basis.origin.y > 0.35f
        )
        val hipsJointY = legacyRiggedMesh.skeleton!!.computeWorldJointPositions(emptyMap())["pelvis"]!!.first.y
        assertEquals("Gizmo origin Y must match live pelvis joint Y", hipsJointY, basis.origin.y, 0.05f)
    }

    @Test
    fun testTopologicalDetectorFindsCrotchShoulderNeckOnStylizedShortHumanoid() {
        val node = buildStylizedShortAPoseHumanoid()
        val mesh = node.mesh!!
        val bounds = mesh.computeLocalBounds()
        val height = bounds.max.y - bounds.min.y
        val lm = AutoRigEngine.detectHumanoidLandmarks(mesh, bounds)

        assertTrue("Detector must succeed on stylized short A-pose humanoid", lm.detected)
        val tol = 0.08f * height
        assertTrue("Pelvis (${lm.pelvisY}) near ~0.475*H (${0.475f * height})", abs(lm.pelvisY - (bounds.min.y + 0.475f * height)) <= tol)
        assertTrue("Shoulder (${lm.shoulderY}) near ~0.66*H (${0.66f * height})", abs(lm.shoulderY - (bounds.min.y + 0.66f * height)) <= tol)
        assertTrue("Neck (${lm.neckY}) near ~0.72*H (${0.72f * height})", abs(lm.neckY - (bounds.min.y + 0.72f * height)) <= tol)

        val skel = AutoRigEngine.fitSkeletonToMesh(mesh, AutoRigTemplate.HUMAN)
        val joints = skel.computeWorldJointPositions(emptyMap())
        assertEquals(19, skel.bones.size)
        assertTrue("A-pose hand must slope lower than shoulder", joints["l_hand"]!!.first.y < joints["l_shoulder"]!!.first.y)
    }

    @Test
    fun testTopologicalDetectorHandlesTallTPoseHumanoid() {
        val node = buildTallTPoseHumanoid()
        val mesh = node.mesh!!
        val bounds = mesh.computeLocalBounds()
        val height = bounds.max.y - bounds.min.y
        val lm = AutoRigEngine.detectHumanoidLandmarks(mesh, bounds)

        assertTrue("Detector must succeed on tall T-pose humanoid", lm.detected)
        val tol = 0.08f * height
        assertTrue("Pelvis (${lm.pelvisY}) near ~0.525*H (${0.525f * height})", abs(lm.pelvisY - (bounds.min.y + 0.525f * height)) <= tol)
        assertTrue("Shoulder (${lm.shoulderY}) near ~0.80*H (${0.80f * height})", abs(lm.shoulderY - (bounds.min.y + 0.80f * height)) <= tol)
        assertTrue("Neck (${lm.neckY}) near ~0.85*H (${0.85f * height})", abs(lm.neckY - (bounds.min.y + 0.85f * height)) <= tol)

        val skel = AutoRigEngine.fitSkeletonToMesh(mesh, AutoRigTemplate.HUMAN)
        val joints = skel.computeWorldJointPositions(emptyMap())
        assertEquals(19, skel.bones.size)
        // T-pose arms stay nearly level horizontally
        assertTrue(
            "T-pose forearm (${joints["r_forearm"]!!.first.y}) should stay near shoulder (${joints["r_shoulder"]!!.first.y})",
            abs(joints["r_forearm"]!!.first.y - joints["r_shoulder"]!!.first.y) <= 0.10f * height
        )
    }

    @Test
    fun testTopologicalDetectorGracefulFallbackOnPlainCube() {
        val cube = PrimitiveMeshFactory.createCube(1.0f)
        val skel = AutoRigEngine.fitSkeletonToMesh(cube, AutoRigTemplate.HUMAN)
        assertEquals(19, skel.bones.size)
        assertTrue("Fallback cube skeleton must be acyclic", ModularAutoRigEngine.hasValidAcyclicHierarchy(skel))
        val joints = skel.computeWorldJointPositions(emptyMap())
        for ((_, pair) in joints) {
            val (h, t) = pair
            assertTrue("Joint head must be finite", h.x.isFinite() && h.y.isFinite() && h.z.isFinite())
            assertTrue("Joint tail must be finite", t.x.isFinite() && t.y.isFinite() && t.z.isFinite())
        }
    }

    @Test
    fun testStaticGuardrailsPhase12C() {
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
        val picker = File(root, "app/src/main/java/com/example/engine/gl/ViewportGizmoPicker.kt").readText()
        val scan = (autoRig + "\n" + picker).lowercase()
        val hits = bannedBrands.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected standalone brand hits found: $hits", hits.isEmpty())
    }
}
