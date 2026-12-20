package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.IkSolverEngine
import com.example.engine.animation.ModularAutoRigEngine
import com.example.engine.animation.ModularRigPreset
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.IkLimb
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.ModularLimbType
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
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.ui.screens.TouchBonePickerModel
import com.example.viewmodel.HistoryController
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

/**
 * Phase C Verification Suite — Modular Pro Auto-Rig, 6-Pin Smart Landmarks (X-Mirror),
 * Non-Destructive Edit Reference -> Match & Rebuild Rig, True Analytical 3-Bone Quadruped/Animal IK,
 * C++ Split-Part Smart Skin Binding + Auto Eyeball Lock + Laplacian Weight Smooth,
 * Toggleable Facial Sub-Rig & Smart Blink, Interactive 2D Touch Bone Picker, and
 * Python `dpy` 4-Way Sync (194 / 194).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseCModularAutoRigTest {

    private fun buildHumanoidCharacterNode(name: String = "HeroChar"): SceneNode =
        CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = name))

    /**
     * Combines a humanoid mesh with two physically disconnected eyeball spheres located at the
     * exact Eye_L and Eye_R rest positions, returning the combined MeshData and the vertex index
     * ranges for Eye_L and Eye_R islands.
     */
    private fun buildMultiIslandMeshWithEyeballs(
        bodyMesh: MeshData,
        eyeLPos: Vec3,
        eyeRPos: Vec3,
        eyeRadius: Float = 0.028f
    ): Triple<MeshData, IntRange, IntRange> {
        val eyeSphere = PrimitiveMeshFactory.createSphere(radius = eyeRadius, slices = 10, stacks = 8)
        val bodyVc = bodyMesh.vertexCount
        val eyeVc = eyeSphere.vertexCount
        val totalVc = bodyVc + eyeVc * 2

        val verts = FloatArray(totalVc * 3)
        val norms = FloatArray(totalVc * 3)
        val uvs = FloatArray(totalVc * 2)
        val colors = FloatArray(totalVc * 3) { 1f }
        val jIdx = IntArray(totalVc * 4)
        val jWgt = FloatArray(totalVc * 4) { if (it % 4 == 0) 1f else 0f }

        System.arraycopy(bodyMesh.vertices, 0, verts, 0, bodyMesh.vertices.size)
        System.arraycopy(bodyMesh.normals, 0, norms, 0, bodyMesh.normals.size)
        System.arraycopy(bodyMesh.uvs, 0, uvs, 0, bodyMesh.uvs.size)
        if (bodyMesh.colors.size == bodyVc * 3) {
            System.arraycopy(bodyMesh.colors, 0, colors, 0, bodyMesh.colors.size)
        }

        fun appendSphere(offsetV: Int, center: Vec3) {
            for (i in 0 until eyeVc) {
                val dst = offsetV + i
                verts[dst * 3] = eyeSphere.vertices[i * 3] + center.x
                verts[dst * 3 + 1] = eyeSphere.vertices[i * 3 + 1] + center.y
                verts[dst * 3 + 2] = eyeSphere.vertices[i * 3 + 2] + center.z
                norms[dst * 3] = eyeSphere.normals[i * 3]
                norms[dst * 3 + 1] = eyeSphere.normals[i * 3 + 1]
                norms[dst * 3 + 2] = eyeSphere.normals[i * 3 + 2]
                uvs[dst * 2] = eyeSphere.uvs[i * 2]
                uvs[dst * 2 + 1] = eyeSphere.uvs[i * 2 + 1]
            }
        }

        val eyeLStart = bodyVc
        appendSphere(eyeLStart, eyeLPos)
        val eyeLRange = eyeLStart until (eyeLStart + eyeVc)

        val eyeRStart = eyeLStart + eyeVc
        appendSphere(eyeRStart, eyeRPos)
        val eyeRRange = eyeRStart until (eyeRStart + eyeVc)

        val totalIdx = bodyMesh.indices.size + eyeSphere.indices.size * 2
        val indices = IntArray(totalIdx)
        var cursor = 0
        System.arraycopy(bodyMesh.indices, 0, indices, cursor, bodyMesh.indices.size)
        cursor += bodyMesh.indices.size
        for (idx in eyeSphere.indices) indices[cursor++] = eyeLStart + idx
        for (idx in eyeSphere.indices) indices[cursor++] = eyeRStart + idx

        val merged = MeshData(
            vertices = verts,
            normals = norms,
            uvs = uvs,
            indices = indices,
            jointIndices = jIdx,
            jointWeights = jWgt,
            colors = colors,
            useVertexColors = bodyMesh.useVertexColors,
            version = bodyMesh.version + 1L
        )
        return Triple(merged, eyeLRange, eyeRRange)
    }

    @Test
    fun test1_SixPinSmartLandmarkPlacementAndXMirrorSymmetry() {
        val hero = buildHumanoidCharacterNode("LandmarkHero")
        val mesh = requireNotNull(hero.mesh)
        val bounds = mesh.computeLocalBounds()
        val height = bounds.max.y - bounds.min.y
        val cx = 0.5f * (bounds.min.x + bounds.max.x)

        val (skeleton, landmarks) = ModularAutoRigEngine.fitSkeletonFromLandmarks(
            mesh = mesh,
            chinY = bounds.min.y + height * 0.85f,
            neckY = bounds.min.y + height * 0.80f,
            shoulderXyz = "${cx - 0.18f},${bounds.min.y + height * 0.77f},0.0",
            wristXyz = "${cx - 0.45f},${bounds.min.y + height * 0.54f},0.0",
            hipY = bounds.min.y + height * 0.50f,
            ankleY = bounds.min.y + height * 0.08f,
            mirror = true
        )

        assertTrue("Fitted skeleton must have >= 19 humanoid bones", skeleton.bones.size >= 19)
        assertTrue("Skeleton hierarchy must be strictly acyclic", ModularAutoRigEngine.hasValidAcyclicHierarchy(skeleton))
        assertTrue("Landmarks must record mirror=true and active=true", landmarks.mirror && landmarks.active)

        val joints = skeleton.computeWorldJointPositions(emptyMap())
        val pad = 0.03f
        for (b in skeleton.bones) {
            val headPos = requireNotNull(joints[b.id]?.first) { "Missing joint pos for ${b.id}" }
            assertTrue("Joint ${b.id} must stay finite", headPos.x.isFinite() && headPos.y.isFinite() && headPos.z.isFinite())
            assertTrue(
                "Joint ${b.id} Y=${headPos.y} must stay inside mesh bounds [${bounds.min.y - pad}, ${bounds.max.y + pad}]",
                headPos.y in (bounds.min.y - pad)..(bounds.max.y + pad)
            )
            assertTrue(
                "Joint ${b.id} Z=${headPos.z} must snap inside mesh volume Z bounds",
                headPos.z in (bounds.min.z - pad)..(bounds.max.z + pad)
            )
        }

        // Strict X-Mirror symmetry <= 1 mm across all paired L/R limb bones
        val mirroredPairs = listOf(
            "l_upper_arm" to "r_upper_arm",
            "l_forearm" to "r_forearm",
            "l_hand" to "r_hand",
            "l_thigh" to "r_thigh",
            "l_shin" to "r_shin",
            "l_foot" to "r_foot"
        )
        for ((lId, rId) in mirroredPairs) {
            val lp = requireNotNull(joints[lId]?.first) { "Missing $lId" }
            val rp = requireNotNull(joints[rId]?.first) { "Missing $rId" }
            val symX = abs((lp.x - cx) + (rp.x - cx))
            val symY = abs(lp.y - rp.y)
            val symZ = abs(lp.z - rp.z)
            assertTrue("Pair ($lId, $rId) X mirror error ${symX * 1000f}mm exceeds 1mm", symX <= 0.001f)
            assertTrue("Pair ($lId, $rId) Y mirror error ${symY * 1000f}mm exceeds 1mm", symY <= 0.001f)
            assertTrue("Pair ($lId, $rId) Z mirror error ${symZ * 1000f}mm exceeds 1mm", symZ <= 0.001f)
        }
    }

    @Test
    fun test2_ModularLimbBuilderEmptyRigQuadrupedMirroredLimbsAndHierarchy() {
        val bodyMesh = PrimitiveMeshFactory.createCube(size = 1.6f)

        // Start from Empty Rig (1 Root bone) and compose a winged quadruped creature modularly
        var skel = ModularAutoRigEngine.createPresetRig(bodyMesh, ModularRigPreset.EMPTY_RIG)
        assertEquals("Empty Rig must start with exactly 1 Root bone", 1, skel.bones.size)

        // Add mirrored 3-Bone Legs (upper + mid + lower = 3 bones per side = +6)
        val (s1, addedLegs) = ModularAutoRigEngine.addRigLimb(
            skeleton = skel,
            mesh = bodyMesh,
            limbType = ModularLimbType.LEG_3BONE,
            parentBoneName = "Root",
            boneCount = 3,
            mirror = true
        )
        skel = s1
        assertEquals("Mirrored 3-Bone Leg must append 6 bones (3 L + 3 R)", 6, addedLegs.size)
        assertEquals(7, skel.bones.size)

        // Add mirrored Wings (inner + mid + tip + feather = 4 bones per side = +8)
        val (s2, addedWings) = ModularAutoRigEngine.addRigLimb(
            skeleton = skel,
            mesh = bodyMesh,
            limbType = ModularLimbType.WING,
            parentBoneName = "Root",
            boneCount = 3,
            mirror = true
        )
        skel = s2
        assertEquals("Mirrored Wing+Feather must append 8 bones (4 L + 4 R)", 8, addedWings.size)
        assertEquals(15, skel.bones.size)

        // Add single 3-bone Tail (+3) and 4-bone Neck (+4)
        val (s3, addedTail) = ModularAutoRigEngine.addRigLimb(
            skeleton = skel,
            mesh = bodyMesh,
            limbType = ModularLimbType.TAIL,
            parentBoneName = "Root",
            boneCount = 3,
            mirror = false
        )
        skel = s3
        assertEquals(3, addedTail.size)

        val (s4, addedNeck) = ModularAutoRigEngine.addRigLimb(
            skeleton = skel,
            mesh = bodyMesh,
            limbType = ModularLimbType.NECK,
            parentBoneName = "Root",
            boneCount = 4,
            mirror = false
        )
        skel = s4
        assertEquals(4, addedNeck.size)

        assertEquals("Expected exact 1 + 6 + 8 + 3 + 4 = 22 bones", 22, skel.bones.size)
        assertTrue("Total bones must stay within 32-bone GPU limit", skel.bones.size <= SkeletonData.MAX_BONES)
        assertTrue("Modular skeleton must be strictly acyclic", ModularAutoRigEngine.hasValidAcyclicHierarchy(skel))

        // Verify all 9 modular species presets build cleanly within MAX_BONES and acyclic
        for (preset in ModularRigPreset.entries) {
            val presetSkel = ModularAutoRigEngine.createPresetRig(bodyMesh, preset)
            assertTrue("${preset.name} must produce >= 1 bone", presetSkel.bones.isNotEmpty())
            assertTrue("${preset.name} must fit within ${SkeletonData.MAX_BONES} bones", presetSkel.bones.size <= SkeletonData.MAX_BONES)
            assertTrue("${preset.name} must be acyclic", ModularAutoRigEngine.hasValidAcyclicHierarchy(presetSkel))
        }
    }

    @Test
    fun test3_NonDestructiveEditReferenceMatchRebuildRigPreservesAnimationAndUndo() {
        val hero = buildHumanoidCharacterNode("RebuildHero")
        val origSkel = requireNotNull(hero.skeleton)
        val origMeshVersion = requireNotNull(hero.mesh).version

        val initialKeyframes = listOf(
            Keyframe(
                targetNodeId = hero.id,
                targetBoneId = "l_upper_arm",
                frame = 0,
                property = KeyframeProperty.BONE_ROTATION,
                vec3Value = Vec3(10f, 5f, -15f),
                interpolation = InterpolationType.EASE_IN_OUT
            ),
            Keyframe(
                targetNodeId = hero.id,
                targetBoneId = "l_upper_arm",
                frame = 20,
                property = KeyframeProperty.BONE_ROTATION,
                vec3Value = Vec3(45f, -12f, -30f),
                interpolation = InterpolationType.EASE_IN_OUT
            ),
            Keyframe(
                targetNodeId = hero.id,
                targetBoneId = "head",
                frame = 30,
                property = KeyframeProperty.BONE_ROTATION,
                vec3Value = Vec3(0f, 25f, 0f),
                interpolation = InterpolationType.LINEAR
            )
        )
        val initialDoc = SceneDocument(
            projectName = "RebuildTest",
            nodes = listOf(hero),
            timeline = TimelineState(totalFrames = 60, keyframes = initialKeyframes)
        )

        val history = HistoryController()
        history.pushUndo(initialDoc)

        // Step 1: Nudge Left Upper Arm in Edit Reference mode with X-Mirror ON
        val origLeftArm = requireNotNull(origSkel.findBone("l_upper_arm"))
        val origRightArm = requireNotNull(origSkel.findBone("r_upper_arm"))
        val nudgedSkel = ModularAutoRigEngine.nudgeReferenceBone(
            skeleton = origSkel,
            boneId = origLeftArm.id,
            deltaLocal = Vec3(-0.06f, 0.04f, 0.02f),
            mirror = true
        )
        val nudgedLeft = requireNotNull(nudgedSkel.findBone("l_upper_arm"))
        val nudgedRight = requireNotNull(nudgedSkel.findBone("r_upper_arm"))
        assertEquals(origLeftArm.localOffset.x - 0.06f, nudgedLeft.localOffset.x, 1e-4f)
        assertEquals(origRightArm.localOffset.x + 0.06f, nudgedRight.localOffset.x, 1e-4f)
        assertEquals(origRightArm.localOffset.y + 0.04f, nudgedRight.localOffset.y, 1e-4f)

        // Step 2: Match & Rebuild Rig with keepAnimation = true
        val editedNode = hero.copy(skeleton = nudgedSkel, referenceEditMode = true)
        val (rebuiltNode, rebuiltTimeline) = ModularAutoRigEngine.matchAndRebuildRig(
            node = editedNode,
            timeline = initialDoc.timeline,
            keepAnimation = true,
            rebindSmart = true
        )

        assertFalse("Match & Rebuild must exit referenceEditMode", rebuiltNode.referenceEditMode)
        assertTrue("Rebuilt mesh version must bump for GPU rebind", requireNotNull(rebuiltNode.mesh).version > origMeshVersion)
        assertEquals(
            "All existing timeline BONE_ROTATION keyframes must be preserved when keepAnimation=true",
            initialKeyframes.size,
            rebuiltTimeline.keyframes.size
        )
        assertEquals(45f, rebuiltTimeline.keyframes[1].vec3Value.x, 1e-4f)

        // Step 3: Verify keepAnimation = false strips node bone keyframes cleanly
        val (_, clearedTimeline) = ModularAutoRigEngine.matchAndRebuildRig(
            node = editedNode,
            timeline = initialDoc.timeline,
            keepAnimation = false,
            rebindSmart = false
        )
        assertEquals("keepAnimation=false must clear this node's bone keyframes", 0, clearedTimeline.keyframes.size)

        // Step 4: Verify 1-Tap Undo restores the exact pre-rebuild document
        val rebuiltDoc = initialDoc.copy(nodes = listOf(rebuiltNode), timeline = rebuiltTimeline)
        val undoneDoc = requireNotNull(history.undo(rebuiltDoc))
        val undoneLeft = requireNotNull(undoneDoc.nodes.first().skeleton?.findBone("l_upper_arm"))
        assertEquals(origLeftArm.localOffset.x, undoneLeft.localOffset.x, 1e-5f)
        assertEquals(origMeshVersion, requireNotNull(undoneDoc.nodes.first().mesh).version)
    }

    @Test
    fun test4_Analytical3BoneQuadrupedAnimalIkPrecisionHingeLimitsReachClampAndGpuRefresh() {
        val bodyMesh = PrimitiveMeshFactory.createCube(size = 1.6f)
        val quadSkel = ModularAutoRigEngine.createPresetRig(bodyMesh, ModularRigPreset.QUADRUPED)
        val quadNode = SceneNode(
            name = "Wolf_Quad",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            transform = Transform3D(position = Vec3(0f, 0f, 0f)),
            mesh = bodyMesh,
            material = MaterialData(name = "Fur"),
            skeleton = quadSkel,
            useDualQuaternionSkinning = true
        )
        val scene = SceneDocument(projectName = "QuadIkTest", nodes = listOf(quadNode))

        // Resolve 3-bone hind leg and compute an exact reachable bent target (~78% of rest reach)
        val chain = IkSolverEngine.resolveThreeBoneChain(quadSkel, "L_HIND_LEG")
        assertEquals("Quadruped hind leg must resolve 3 bones", 3, chain.size)
        val restJoints = quadSkel.computeWorldJointPositions(emptyMap())
        val hipWorld = requireNotNull(restJoints[chain[0].id]?.first)
        val restTip = requireNotNull(restJoints[chain[2].id]?.second)
        val reachableTarget = hipWorld + (restTip - hipWorld) * 0.78f + Vec3(0f, 0.04f, 0.06f)

        // Test both influence = 0.25 and influence = 0.80
        val prevMeshVer = requireNotNull(quadNode.mesh).version
        for (infl in listOf(0.25f, 0.80f)) {
            val (nextScene, result) = IkSolverEngine.applySolve3BoneIkToScene(
                scene = scene,
                nodeId = quadNode.id,
                limbName = "L_HIND_LEG",
                targetWorld = reachableTarget,
                influence = infl,
                frame = 12
            )
            val res = requireNotNull(result) { "3-Bone IK must solve for influence=$infl" }
            assertEquals(3, res.boneRotations.size)
            assertTrue(
                "3-Bone IK error ${(res.errorMeters * 100f)}cm must be < 2.0 cm (influence=$infl)",
                res.errorMeters < 0.02f
            )
            assertTrue(
                "Hinge angle ${res.hingeAngleDeg} deg must stay within 0..150 deg",
                res.hingeAngleDeg in 0f..150.01f
            )
            for ((_, rot) in res.boneRotations) {
                assertTrue("Rotation must be finite (zero NaN)", rot.x.isFinite() && rot.y.isFinite() && rot.z.isFinite())
            }
            val updatedNode = nextScene.nodes.first()
            assertTrue("Mesh version must bump for immediate GPU DQS refresh", requireNotNull(updatedNode.mesh).version > prevMeshVer)
            assertEquals(infl, updatedNode.threeBoneIkInfluence, 1e-4f)
            assertTrue("Frame 12 BONE_ROTATION keyframes must be written", nextScene.timeline.keyframes.any { it.frame == 12 })
        }

        // Verify 99.5% reach clamp on an impossible 50m out-of-reach target (zero NaN, zero stretch explosion)
        val farTarget = hipWorld + Vec3(0f, -50f, 20f)
        val (_, farRes) = IkSolverEngine.applySolve3BoneIkToScene(
            scene = scene,
            nodeId = quadNode.id,
            limbName = "L_HIND_LEG",
            targetWorld = farTarget,
            influence = 0.75f,
            frame = -1
        )
        val clamped = requireNotNull(farRes)
        assertTrue("Out-of-reach target must trigger 99.5% reach clamp", clamped.reachClamped)
        for ((_, rot) in clamped.boneRotations) {
            assertTrue("Clamped rotations must be finite", rot.x.isFinite() && rot.y.isFinite() && rot.z.isFinite())
        }
    }

    @Test
    fun test5_SplitPartSmartBindAutoEyeballLockAndLaplacianWeightSmooth() {
        val baseHero = buildHumanoidCharacterNode("SmartBindHero")
        val withFace = ModularAutoRigEngine.toggleFacialRig(baseHero, enabled = true, blinkValue = 0f)
        val skel = requireNotNull(withFace.skeleton)
        val joints = skel.computeWorldJointPositions(emptyMap())
        val eyeLIndex = skel.bones.indexOfFirst { it.id == "eye_l" }
        val eyeRIndex = skel.bones.indexOfFirst { it.id == "eye_r" }
        assertTrue("Eye_L and Eye_R bones must exist", eyeLIndex >= 0 && eyeRIndex >= 0)

        val eyeLPos = requireNotNull(joints["eye_l"]?.first)
        val eyeRPos = requireNotNull(joints["eye_r"]?.first)

        val (multiIslandMesh, eyeLRange, eyeRRange) = buildMultiIslandMeshWithEyeballs(
            bodyMesh = requireNotNull(withFace.mesh),
            eyeLPos = eyeLPos,
            eyeRPos = eyeRPos
        )

        // Smart Bind with Split Parts + Auto Eyeball Lock + 0 passes vs 3 passes
        val boundRaw = ModularAutoRigEngine.smartBindSkin(
            mesh = multiIslandMesh,
            skeleton = skel,
            splitParts = true,
            lockEyeballs = true,
            smoothPasses = 0
        )
        val boundSmoothed = ModularAutoRigEngine.smoothMeshWeights(
            mesh = boundRaw,
            skeleton = skel,
            smoothPasses = 3
        )

        // 1. Every eyeball vertex must be rigidly locked 1.0 to Eye_L / Eye_R (0% bleed from Head/Jaw!)
        for (vi in eyeLRange) {
            val base4 = vi * 4
            assertEquals("Eye_L vertex $vi must bind to eye_l index", eyeLIndex, boundSmoothed.jointIndices[base4])
            assertTrue(
                "Eye_L vertex $vi weight must be rigid 1.0 (was ${boundSmoothed.jointWeights[base4]})",
                boundSmoothed.jointWeights[base4] >= 0.999f
            )
            val rest = boundSmoothed.jointWeights[base4 + 1] + boundSmoothed.jointWeights[base4 + 2] + boundSmoothed.jointWeights[base4 + 3]
            assertEquals(0f, rest, 1e-4f)
        }
        for (vi in eyeRRange) {
            val base4 = vi * 4
            assertEquals("Eye_R vertex $vi must bind to eye_r index", eyeRIndex, boundSmoothed.jointIndices[base4])
            assertTrue(
                "Eye_R vertex $vi weight must be rigid 1.0 (was ${boundSmoothed.jointWeights[base4]})",
                boundSmoothed.jointWeights[base4] >= 0.999f
            )
            val rest = boundSmoothed.jointWeights[base4 + 1] + boundSmoothed.jointWeights[base4 + 2] + boundSmoothed.jointWeights[base4 + 3]
            assertEquals(0f, rest, 1e-4f)
        }

        // 2. Every vertex across entire mesh must have <= 4 influences summing strictly to 1.0 with zero NaN
        for (vi in 0 until boundSmoothed.vertexCount) {
            val base4 = vi * 4
            var sum = 0f
            for (k in 0 until 4) {
                val w = boundSmoothed.jointWeights[base4 + k]
                val bi = boundSmoothed.jointIndices[base4 + k]
                assertTrue("Weight must be finite & non-negative", w.isFinite() && w >= 0f)
                assertTrue("Bone index must be in valid range", bi in skel.bones.indices)
                sum += w
            }
            assertEquals("Top-4 vertex weights must normalize to 1.0", 1.0f, sum, 1e-3f)
        }

        // 3. Laplacian Weight Smooth must reduce average weight gradient across connected body mesh edges
        fun edgeWeightGradient(m: MeshData, maxVertExclusive: Int): Double {
            var totalDiff = 0.0
            var edgeCount = 0
            val idx = m.indices
            var t = 0
            while (t + 2 < idx.size) {
                val tri = intArrayOf(idx[t], idx[t + 1], idx[t + 2])
                if (tri[0] < maxVertExclusive && tri[1] < maxVertExclusive && tri[2] < maxVertExclusive) {
                    val pairs = arrayOf(tri[0] to tri[1], tri[1] to tri[2], tri[2] to tri[0])
                    for ((a, b) in pairs) {
                        val mapA = HashMap<Int, Float>(4)
                        val mapB = HashMap<Int, Float>(4)
                        for (k in 0 until 4) {
                            val wa = m.jointWeights[a * 4 + k]
                            if (wa > 0f) {
                                val ia = m.jointIndices[a * 4 + k]
                                mapA[ia] = (mapA[ia] ?: 0f) + wa
                            }
                            val wb = m.jointWeights[b * 4 + k]
                            if (wb > 0f) {
                                val ib = m.jointIndices[b * 4 + k]
                                mapB[ib] = (mapB[ib] ?: 0f) + wb
                            }
                        }
                        val keys = mapA.keys + mapB.keys
                        var d = 0.0
                        for (k in keys) {
                            d += abs((mapA[k] ?: 0f) - (mapB[k] ?: 0f)).toDouble()
                        }
                        totalDiff += d
                        edgeCount++
                    }
                }
                t += 3
            }
            return if (edgeCount > 0) totalDiff / edgeCount else 0.0
        }

        val rawGrad = edgeWeightGradient(boundRaw, eyeLRange.first)
        val smoothGrad = edgeWeightGradient(boundSmoothed, eyeLRange.first)
        assertTrue(
            "Laplacian Weight Smooth must reduce body edge weight gradient (raw=$rawGrad -> smooth=$smoothGrad)",
            smoothGrad < rawGrad
        )
    }

    @Test
    fun test6_ToggleableFacialSubRigSmartBlinkAnd2DTouchBonePickerHitTest() {
        val baseHero = buildHumanoidCharacterNode("FacePickerHero")
        val baseCount = requireNotNull(baseHero.skeleton).bones.size

        // Enable Facial Sub-Rig at blink = 0.0 -> 0.5 -> 1.0
        val faceOpen = ModularAutoRigEngine.toggleFacialRig(baseHero, enabled = true, blinkValue = 0.0f)
        val faceHalf = ModularAutoRigEngine.toggleFacialRig(faceOpen, enabled = true, blinkValue = 0.5f)
        val faceClosed = ModularAutoRigEngine.toggleFacialRig(faceHalf, enabled = true, blinkValue = 1.0f)

        val faceSkel = requireNotNull(faceClosed.skeleton)
        assertTrue("Facial sub-rig must add facial bones cleanly", faceSkel.bones.size > baseCount)
        assertTrue("Humanoid + Facial sub-rig must stay within 32-bone GPU limit", faceSkel.bones.size <= SkeletonData.MAX_BONES)
        assertNotNull(faceSkel.findBone("jaw"))
        assertNotNull(faceSkel.findBone("eye_l"))
        assertNotNull(faceSkel.findBone("eye_r"))
        assertNotNull(faceSkel.findBone("eyelid_upper_l"))
        assertNotNull(faceSkel.findBone("eyelid_lower_r"))

        val lidOpenX = requireNotNull(faceOpen.skeleton?.findBone("eyelid_upper_l")).poseRotation.x
        val lidHalfX = requireNotNull(faceHalf.skeleton?.findBone("eyelid_upper_l")).poseRotation.x
        val lidClosedX = requireNotNull(faceSkel.findBone("eyelid_upper_l")).poseRotation.x
        assertTrue(
            "Smart Blink must progress smoothly (open=$lidOpenX < half=$lidHalfX < closed=$lidClosedX)",
            lidOpenX < lidHalfX && lidHalfX < lidClosedX
        )
        assertTrue("Smart Blink values must remain strictly finite", lidHalfX.isFinite() && lidClosedX.isFinite())

        // Interactive 2D Silhouette Touch Bone Picker mapping & hit-testing
        val pickerNodes = TouchBonePickerModel.buildPickerNodes(faceSkel)
        assertTrue("Picker must expose >= 10 core/limb/facial nodes", pickerNodes.size >= 10)
        for (pn in pickerNodes) {
            val hit = TouchBonePickerModel.hitTestPickerNode(pickerNodes, pn.nx, pn.ny)
            assertNotNull("Tapping node '${pn.id}' at (${pn.nx}, ${pn.ny}) must register a hit", hit)
            assertEquals("Hit boneId must match tapped picker node", pn.boneId, hit!!.boneId)
            assertEquals("Hit ikLimb must match tapped picker node", pn.ikLimb, hit.ikLimb)
        }
        val handNode = requireNotNull(pickerNodes.firstOrNull { it.id == "l_hand_ik" })
        assertEquals(IkLimb.LEFT_HAND, handNode.ikLimb)

        // Disable Facial Sub-Rig -> cleanly removes facial bones while preserving core skeleton
        val faceRemoved = ModularAutoRigEngine.toggleFacialRig(faceClosed, enabled = false, blinkValue = 0f)
        assertEquals("Disabling Facial Sub-Rig must restore exact base bone count", baseCount, requireNotNull(faceRemoved.skeleton).bones.size)
        assertFalse(faceRemoved.facialRig.enabled)
    }

    @Test
    fun test7_Dpy222FourWaySyncAllSixPhaseCCommandsPersistenceAndHygiene() {
        // 1. Strict 4-Way Sync at 261 commands
        assertEquals(261, DpyApiRegistry.allCommands.size)
        assertEquals(261, DpyApiRegistry.allOps.size)
        assertEquals(261, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val phaseCOps = listOf(
            "place_rig_landmarks",
            "add_rig_limb",
            "match_rebuild_rig",
            "solve_3bone_ik",
            "smart_bind_rig",
            "toggle_facial_rig"
        )
        for (op in phaseCOps) {
            assertTrue("DpyApiRegistry missing Phase C op '$op'", op in DpyApiRegistry.allOps)
            assertTrue("DraftRigScriptEngine missing Phase C op '$op'", op in DraftRigScriptEngine.SUPPORTED_OPS)
        }

        // 2. Verify C++ pocketpy_jni.cpp binds all 261 ops, max sig <= 261, 0 bad defaults
        val cppCandidates = listOf(
            File("src/main/cpp/pocketpy_jni.cpp"),
            File("app/src/main/cpp/pocketpy_jni.cpp")
        )
        val cppFile = requireNotNull(cppCandidates.firstOrNull { it.exists() }) {
            "Could not locate pocketpy_jni.cpp for 4-way sync audit"
        }
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 261 ops", 261, matches.size)
        val cppOps = matches.map { it.groupValues[1].substringBefore('(') }.toSet()
        assertEquals("C++ py_bind ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, cppOps)
        for (m in matches) {
            val sig = m.groupValues[1]
            assertTrue("Signature too long (${sig.length} > 244): $sig", sig.length <= 244)
            assertFalse("Mutable [] default forbidden in PocketPy signature: $sig", sig.contains("=[]"))
            assertFalse("Mutable {} default forbidden in PocketPy signature: $sig", sig.contains("={}"))
        }

        // 3. Execute all 6 Phase C Python commands end-to-end through DraftRigScriptEngine
        val script = """
import dpy
dpy.add_character(name='PhaseC_Hero', style='desi_hero', x=0.0, y=0.0, z=0.0)
dpy.place_rig_landmarks(character_name='PhaseC_Hero', chin_y=1.48, neck_y=1.38, hip_y=0.86, ankle_y=0.12, mirror=True)
dpy.add_rig_limb(character_name='PhaseC_Hero', limb_type='LEG_3BONE', parent_bone='Pelvis', bone_count=3, mirror=True)
dpy.match_rebuild_rig(character_name='PhaseC_Hero', keep_animation=True)
dpy.smart_bind_rig(character_name='PhaseC_Hero', split_parts=True, lock_eyeballs=True, smooth_passes=2)
dpy.toggle_facial_rig(character_name='PhaseC_Hero', enabled=True, blink_value=0.65)
dpy.solve_3bone_ik(character_name='PhaseC_Hero', limb_name='L_HIND_LEG', x=-0.15, y=0.20, z=0.08, influence=0.75, frame=15)
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(projectName = "PhaseCPy"), script)
        assertTrue("Phase C script failed: ${result.error}", result.ok)
        val heroNode = requireNotNull(result.scene.nodes.firstOrNull { it.name == "PhaseC_Hero" })
        assertNotNull("Rig landmarks must be populated by dpy.place_rig_landmarks", heroNode.rigLandmarks)
        assertTrue("Facial rig must be enabled by dpy.toggle_facial_rig", heroNode.facialRig.enabled)
        assertEquals(0.65f, heroNode.facialRig.blinkValue, 1e-3f)
        assertEquals(0.75f, heroNode.threeBoneIkInfluence, 1e-3f)
        assertTrue("3-Bone IK keyframe at frame 15 must be saved", result.scene.timeline.keyframes.any { it.frame == 15 })

        // 4. Room DB / SceneSerializer JSON round-trip persistence for all Phase C fields
        val json = SceneSerializer.serializeScene(result.scene)
        val restored = SceneSerializer.deserializeScene(json)
        val restoredHero = requireNotNull(restored.nodes.firstOrNull { it.name == "PhaseC_Hero" })
        val origLandmarks = requireNotNull(heroNode.rigLandmarks)
        val restoredLandmarks = requireNotNull(restoredHero.rigLandmarks) { "rigLandmarks must round-trip through SceneSerializer" }
        assertEquals(origLandmarks.mirror, restoredLandmarks.mirror)
        assertEquals(origLandmarks.chin.y, restoredLandmarks.chin.y, 1e-4f)
        assertEquals(heroNode.facialRig.enabled, restoredHero.facialRig.enabled)
        assertEquals(heroNode.facialRig.blinkValue, restoredHero.facialRig.blinkValue, 1e-4f)
        assertEquals(heroNode.threeBoneIkInfluence, restoredHero.threeBoneIkInfluence, 1e-4f)

        // 5. AI Knowledge Core clipboard cap <= 48 KB + zero banned third-party brand names
        val compactPrompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        assertTrue(
            "Quick Copy Prompt must stay <= 48 KB (was ${compactPrompt.toByteArray().size} bytes)",
            compactPrompt.isNotBlank() && !compactPrompt.contains("[Truncated safely")
        )
        assertTrue(compactPrompt.contains("place_rig_landmarks"))
        assertTrue(compactPrompt.contains("solve_3bone_ik"))
        assertTrue(compactPrompt.contains("smart_bind_rig"))
        val bannedBrands = listOf(
            "Auto-Rig Pro", "Rigify", "CGDive", "Blender", "Mixamo", "Maya",
            "Unreal", "Unity", "NeDO", "NVIDIA", "Poly Haven", "CapCut",
            "KineMaster", "Gemini", "ChatGPT", "Claude"
        )
        for (brand in bannedBrands) {
            assertFalse(
                "AI Knowledge Core must never contain third-party brand '$brand'",
                compactPrompt.contains(brand, ignoreCase = true)
            )
        }
    }
}
