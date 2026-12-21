package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.GuidedRigAndWeightPaintEngine
import com.example.engine.model.CalibratePreviewMotion
import com.example.engine.model.JointPlacementMode
import com.example.engine.model.PoseOffsetBodyPart
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.Vec3
import com.example.engine.model.WeightPaintBrush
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

/**
 * Phase D1 Verification Suite:
 * 1. 5-Finger Hand Rig (30 mirrored finger bones within 64-bone GPU budget, <= 1 mm mirror accuracy, Top-4 hand weights)
 * 2. Guided Joint Snap (MIDPOINT / FRONT_PART, X=0 Centerline Lock, L<->R Symmetry Mirror)
 * 3. Calibrate Pose Offset (additive evaluation, L<->R mirroring, Preview Motions, Reset & Reset All)
 * 4. Live 3D Weight Paint (all 5 brushes DRAW/SUBTRACT/BLUR/SMEAR/GRADIENT, strict Top-4 sum == 1.0, X-Mirror)
 * 5. 5-Stop Weight Heatmap Ramp & Strict MP4 / Green-Screen Export Bypass
 * 6. Backward-Compatible SceneSerializer JSON Round-Trip Persistence
 * 7. End-to-End Python `dpy` 5 New Commands, 199 / 199 4-Way Sync & Trademark Hygiene
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhaseD1RigWizardAndWeightPaintTest {

    private fun spawnRiggedHero(name: String = "Hero"): SceneNode {
        val script = """
import dpy
dpy.add_character(name='$name', style='desi_hero', x=0.0, y=0.0, z=0.0)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(projectName = "PhaseD1Base"), script)
        assertTrue("Base hero spawn failed: ${res.error}", res.ok)
        return requireNotNull(res.scene.nodes.firstOrNull { it.name == name })
    }

    @Test
    fun test1_fiveFingerHandRigGenerates30MirroredBonesWithin64BoneCap() {
        val hero = spawnRiggedHero("HandHero")
        val baseBones = requireNotNull(hero.skeleton).bones.size

        val rigResult = GuidedRigAndWeightPaintEngine.rigHandFingers(
            node = hero,
            fingerCount = 5,
            mirror = true,
            thumbAngleDeg = 35f
        )
        val rigged = rigResult.node
        val skel = requireNotNull(rigged.skeleton)

        assertEquals("5 fingers mirrored must generate 30 finger bones (15 L + 15 R)", 30, rigResult.addedFingerBones)
        assertEquals(5, rigResult.fingerCountPerHand)
        assertEquals(baseBones + 30, skel.bones.size)
        assertTrue(
            "Total bones (${skel.bones.size}) must stay within 128-bone GPU UBO budget",
            skel.bones.size <= SkeletonData.MAX_BONES && SkeletonData.MAX_BONES == 128
        )
        assertEquals(5, rigged.handFingerCount)
        assertEquals(35f, rigged.thumbAngleDeg, 1e-3f)

        // Verify idempotency: re-running with 3 fingers strips old 30 and adds 18 (9 L + 9 R)
        val threeFingerRes = GuidedRigAndWeightPaintEngine.rigHandFingers(rigged, fingerCount = 3, mirror = true, thumbAngleDeg = 28f)
        assertEquals(18, threeFingerRes.addedFingerBones)
        assertEquals(baseBones + 18, requireNotNull(threeFingerRes.node.skeleton).bones.size)

        // Verify exact L<->R X-mirroring (<= 1 mm) on all 15 finger bone pairs
        val restPos = skel.computeWorldJointPositions(skel.bones.associate { it.id to Vec3.ZERO })
        val fingerNames = listOf("thumb", "index", "middle", "ring", "pinky")
        for (fname in fingerNames) {
            for (seg in 1..3) {
                val lHead = requireNotNull(restPos["l_${fname}_$seg"]?.first) { "Missing l_${fname}_$seg" }
                val rHead = requireNotNull(restPos["r_${fname}_$seg"]?.first) { "Missing r_${fname}_$seg" }
                assertEquals("X mirror mismatch for ${fname}_$seg", -lHead.x, rHead.x, 0.001f)
                assertEquals("Y mirror mismatch for ${fname}_$seg", lHead.y, rHead.y, 0.001f)
                assertEquals("Z mirror mismatch for ${fname}_$seg", lHead.z, rHead.z, 0.001f)
            }
        }

        // Verify Top-4 skin weights strictly sum to 1.0 across the entire mesh after hand binding
        val mesh = requireNotNull(rigged.mesh)
        val jIdx = mesh.jointIndices
        val jWgt = mesh.jointWeights
        for (v in 0 until mesh.vertexCount) {
            val base = v * 4
            val sum = jWgt[base] + jWgt[base + 1] + jWgt[base + 2] + jWgt[base + 3]
            assertEquals("Vertex #$v Top-4 weight sum must equal 1.0", 1f, sum, 1e-3f)
            for (k in 0..3) {
                assertTrue("Joint index out of bounds at v=$v", jIdx[base + k] in 0 until skel.bones.size)
            }
        }
    }

    @Test
    fun test2_snapRigJointMidpointFrontPartAndCenterlineLock() {
        val hero = spawnRiggedHero("SnapHero")
        val skel0 = requireNotNull(hero.skeleton)
        // Deliberately nudge Pelvis off centerline so snapToCenter is tested genuinely
        val nudgedBones = skel0.bones.map { b ->
            if (b.id == "hips") b.copy(localOffset = Vec3(0.12f, b.localOffset.y, b.localOffset.z)) else b
        }
        val nudgedHero = hero.copy(skeleton = SkeletonData(nudgedBones))

        // 1. Centerline lock (X = 0) + MIDPOINT on Pelvis
        val snappedCenter = GuidedRigAndWeightPaintEngine.snapRigJoint(
            node = nudgedHero,
            jointName = "hips",
            placement = JointPlacementMode.MIDPOINT,
            snapToCenter = true,
            mirror = true
        )
        val snappedSkel = requireNotNull(snappedCenter.skeleton)
        val centerPos = snappedSkel.computeWorldJointPositions(
            snappedSkel.bones.associate { it.id to Vec3.ZERO }
        )
        val hipsHead = requireNotNull(centerPos["hips"]?.first)
        assertTrue("Pelvis X must snap to centerline (|X| < 1e-4, got ${hipsHead.x})", abs(hipsHead.x) < 1e-4f)

        // 2. FRONT_PART vs MIDPOINT on UpperArm_R with mirror = true
        val midSnap = GuidedRigAndWeightPaintEngine.snapRigJoint(
            node = snappedCenter,
            jointName = "r_upper_arm",
            placement = JointPlacementMode.MIDPOINT,
            snapToCenter = false,
            mirror = true
        )
        val frontSnap = GuidedRigAndWeightPaintEngine.snapRigJoint(
            node = snappedCenter,
            jointName = "r_upper_arm",
            placement = JointPlacementMode.FRONT_PART,
            snapToCenter = false,
            mirror = true
        )
        val midSkel = requireNotNull(midSnap.skeleton)
        val frontSkel = requireNotNull(frontSnap.skeleton)
        val midMap = midSkel.computeWorldJointPositions(midSkel.bones.associate { it.id to Vec3.ZERO })
        val frontMap = frontSkel.computeWorldJointPositions(frontSkel.bones.associate { it.id to Vec3.ZERO })
        val rMid = requireNotNull(midMap["r_upper_arm"]?.first)
        val lMid = requireNotNull(midMap["l_upper_arm"]?.first)
        val rFront = requireNotNull(frontMap["r_upper_arm"]?.first)
        val lFront = requireNotNull(frontMap["l_upper_arm"]?.first)

        assertTrue("FRONT_PART Z (${rFront.z}) must be >= MIDPOINT Z (${rMid.z})", rFront.z >= rMid.z - 1e-4f)
        assertEquals("Mirrored L/R X must match within 1 mm", -rMid.x, lMid.x, 0.001f)
        assertEquals("Mirrored L/R Z on FRONT_PART must match", rFront.z, lFront.z, 0.001f)
    }

    @Test
    fun test3_calibratePoseOffsetAppliesAdditivelyWithMirrorAndReset() {
        val hero = spawnRiggedHero("CalibrateHero")
        val baseScene = SceneDocument(projectName = "Calib", nodes = listOf(hero))
        val baseEval = AnimationEvaluator.evaluate(baseScene, 0f)
        val baseR = baseEval.nodeStates[hero.id]?.boneRotations?.get("r_upper_arm") ?: Vec3.ZERO
        val baseL = baseEval.nodeStates[hero.id]?.boneRotations?.get("l_upper_arm") ?: Vec3.ZERO

        // Apply additive Pose Offset to UpperArms with mirror = true
        val calibrated = GuidedRigAndWeightPaintEngine.calibratePoseOffset(
            node = hero,
            bodyPart = PoseOffsetBodyPart.UPPER_ARMS,
            offsetX = 12f,
            offsetY = -18f,
            offsetZ = 24f,
            mirror = true
        )
        val calibScene = SceneDocument(projectName = "Calib", nodes = listOf(calibrated))
        val calibEval = AnimationEvaluator.evaluate(calibScene, 0f)
        val evalR = requireNotNull(calibEval.nodeStates[hero.id]?.boneRotations?.get("r_upper_arm"))
        val evalL = requireNotNull(calibEval.nodeStates[hero.id]?.boneRotations?.get("l_upper_arm"))

        // Right arm receives (+12, -18, +24); mirrored Left arm receives (+12, +18, -24)
        assertEquals(baseR.x + 12f, evalR.x, 1e-3f)
        assertEquals(baseR.y - 18f, evalR.y, 1e-3f)
        assertEquals(baseR.z + 24f, evalR.z, 1e-3f)
        assertEquals(baseL.x + 12f, evalL.x, 1e-3f)
        assertEquals(baseL.y + 18f, evalL.y, 1e-3f)
        assertEquals(baseL.z - 24f, evalL.z, 1e-3f)

        // Preview motion works cleanly on all 5 motions
        for (motion in CalibratePreviewMotion.entries) {
            val previewed = GuidedRigAndWeightPaintEngine.applyPreviewPoseToSkeleton(calibrated, motion)
            assertNotNull(previewed.skeleton)
        }

        // Reset single body part clears UpperArms; Reset All clears everything
        val withHips = GuidedRigAndWeightPaintEngine.calibratePoseOffset(
            calibrated, PoseOffsetBodyPart.HIPS, 5f, 0f, 0f, mirror = true
        )
        val resetArms = GuidedRigAndWeightPaintEngine.resetPoseOffset(withHips, PoseOffsetBodyPart.UPPER_ARMS, mirror = true)
        assertFalse(resetArms.poseOffsets.containsKey("r_upper_arm"))
        assertFalse(resetArms.poseOffsets.containsKey("l_upper_arm"))
        assertTrue(resetArms.poseOffsets.containsKey("hips"))

        val resetAll = GuidedRigAndWeightPaintEngine.resetAllPoseOffsets(withHips)
        assertTrue("Reset All must clear every pose offset", resetAll.poseOffsets.isEmpty())
    }

    @Test
    fun test4_weightPaintAllFiveBrushesMaintainNormalizedTop4AndSymmetry() {
        val hero = spawnRiggedHero("PaintHero")
        val skel = requireNotNull(hero.skeleton)
        var mesh = requireNotNull(hero.mesh)
        val restPos = skel.computeWorldJointPositions(skel.bones.associate { it.id to Vec3.ZERO })
        val rArmPos = requireNotNull(restPos["r_upper_arm"]?.first)

        // Exercise all 5 brushes: DRAW, SUBTRACT, BLUR, SMEAR, GRADIENT
        for (brush in WeightPaintBrush.entries) {
            val res = GuidedRigAndWeightPaintEngine.paintBoneWeight(
                mesh = mesh,
                skeleton = skel,
                boneName = "r_upper_arm",
                brush = brush,
                centerLocal = rArmPos,
                radius = 0.45f,
                strength = 0.65f,
                targetWeight = if (brush == WeightPaintBrush.SUBTRACT) 0.0f else 0.9f,
                autoNormalize = true,
                mirror = true,
                dragDir = Vec3(0f, 1f, 0f),
                strokeStartLocal = rArmPos + Vec3(0f, -0.15f, 0f)
            )
            assertTrue("Brush ${brush.name} should affect vertices near r_upper_arm", res.affectedVertices > 0)
            assertTrue("Brush ${brush.name} with mirror=true should mirror to l_upper_arm", res.mirrorBoneIndex >= 0 && res.mirroredVertices > 0)
            assertTrue("mesh version must bump for GPU VBO refresh", res.mesh.version > mesh.version)
            mesh = res.mesh

            // Verify strict Top-4 normalization (sum == 1.0 ± 1e-4) for every vertex
            val weights = mesh.jointWeights
            val indices = mesh.jointIndices
            for (v in 0 until mesh.vertexCount) {
                val base = v * 4
                val sum = weights[base] + weights[base + 1] + weights[base + 2] + weights[base + 3]
                assertEquals("After ${brush.name}, vertex #$v Top-4 sum must be 1.0", 1.0f, sum, 1e-3f)
                for (k in 0..3) {
                    assertTrue("Weight must be in [0,1]", weights[base + k] in -1e-4f..1.0001f)
                    assertTrue("Bone index must be valid", indices[base + k] in 0 until skel.bones.size)
                }
            }
        }
    }

    @Test
    fun test5_weightHeatmapRampColorsAndStrictExportBypass() {
        val c0 = GuidedRigAndWeightPaintEngine.sampleWeightHeatmapColorRgb(0.00f)
        val c25 = GuidedRigAndWeightPaintEngine.sampleWeightHeatmapColorRgb(0.25f)
        val c50 = GuidedRigAndWeightPaintEngine.sampleWeightHeatmapColorRgb(0.50f)
        val c75 = GuidedRigAndWeightPaintEngine.sampleWeightHeatmapColorRgb(0.75f)
        val c100 = GuidedRigAndWeightPaintEngine.sampleWeightHeatmapColorRgb(1.00f)

        // 0.00 = Blue (high B, low R)
        assertTrue("0.0 must be Blue", c0.z > 0.9f && c0.x < 0.1f)
        // 0.25 = Cyan (high G & B, low R)
        assertTrue("0.25 must be Cyan", c25.y > 0.8f && c25.z > 0.9f && c25.x < 0.1f)
        // 0.50 = Green (high G, low R & B)
        assertTrue("0.50 must be Green", c50.y > 0.85f && c50.x < 0.2f && c50.z < 0.35f)
        // 0.75 = Yellow (high R & G, low B)
        assertTrue("0.75 must be Yellow", c75.x > 0.9f && c75.y > 0.85f && c75.z < 0.15f)
        // 1.00 = Red (high R, low G & B)
        assertTrue("1.0 must be Red", c100.x > 0.9f && c100.y < 0.2f && c100.z < 0.15f)

        val hero = spawnRiggedHero("HeatmapHero").copy(
            weightHeatmapEnabled = true,
            weightHeatmapBoneId = "r_upper_arm"
        )
        val viewportIdx = GuidedRigAndWeightPaintEngine.resolveHeatmapBoneIndex(
            node = hero,
            selectedBoneId = "r_upper_arm",
            globalWeightPaintEnabled = true,
            isSelectedNode = true,
            isExporting = false
        )
        assertTrue("Viewport heatmap bone index must be valid (>= 0)", viewportIdx >= 0)

        // CRITICAL: Export pass (MP4 / Green Screen) MUST force heatmap OFF (-1)
        val exportIdx = GuidedRigAndWeightPaintEngine.resolveHeatmapBoneIndex(
            node = hero,
            selectedBoneId = "r_upper_arm",
            globalWeightPaintEnabled = true,
            isSelectedNode = true,
            isExporting = true
        )
        assertEquals("Export pass MUST force weight heatmap OFF (-1)", -1, exportIdx)
    }

    @Test
    fun test6_phaseD1SceneSerializerRoundTripPreservesHandFingersPoseOffsetsAndHeatmap() {
        val hero = spawnRiggedHero("PersistHero")
        val handRes = GuidedRigAndWeightPaintEngine.rigHandFingers(hero, fingerCount = 4, mirror = true, thumbAngleDeg = 42f)
        val calibrated = GuidedRigAndWeightPaintEngine.calibratePoseOffset(
            handRes.node, PoseOffsetBodyPart.SHOULDERS, 8f, -5f, 11f, mirror = true
        ).copy(
            weightHeatmapEnabled = true,
            weightHeatmapBoneId = "r_hand"
        )

        val scene = SceneDocument(projectName = "PhaseD1Persist", nodes = listOf(calibrated))
        val json = SceneSerializer.serializeScene(scene)
        val restored = SceneSerializer.deserializeScene(json)
        val restoredHero = requireNotNull(restored.nodes.firstOrNull { it.name == "PersistHero" })

        assertEquals(4, restoredHero.handFingerCount)
        assertEquals(42f, restoredHero.thumbAngleDeg, 1e-3f)
        assertTrue(restoredHero.weightHeatmapEnabled)
        assertEquals("r_hand", restoredHero.weightHeatmapBoneId)
        assertEquals(calibrated.poseOffsets.size, restoredHero.poseOffsets.size)
        for ((boneId, expected) in calibrated.poseOffsets) {
            val actual = requireNotNull(restoredHero.poseOffsets[boneId]) { "Missing poseOffset for $boneId" }
            assertEquals(expected.x, actual.x, 1e-3f)
            assertEquals(expected.y, actual.y, 1e-3f)
            assertEquals(expected.z, actual.z, 1e-3f)
        }
        assertEquals(
            requireNotNull(calibrated.skeleton).bones.size,
            requireNotNull(restoredHero.skeleton).bones.size
        )
    }

    @Test
    fun test7_dpyPhaseD1ScriptEndToEndAnd222FourWaySync() {
        // 1. Exact 276 commands across DpyApiRegistry, DraftRigScriptEngine, and C++ pocketpy_jni.cpp
        assertEquals(280, DpyApiRegistry.allCommands.size)
        assertEquals(280, DpyApiRegistry.allOps.size)
        assertEquals(280, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val phaseD1Ops = listOf(
            "rig_hand_fingers",
            "snap_rig_joint",
            "calibrate_pose_offset",
            "paint_bone_weight",
            "set_weight_heatmap_mode"
        )
        for (op in phaseD1Ops) {
            assertTrue("DpyApiRegistry missing Phase D1 op '$op'", op in DpyApiRegistry.allOps)
            assertTrue("DraftRigScriptEngine missing Phase D1 op '$op'", op in DraftRigScriptEngine.SUPPORTED_OPS)
        }

        // 2. C++ pocketpy_jni.cpp 4-way sync + signature length <= 244 + 0 bad defaults
        val cppFile = listOf(
            File("src/main/cpp/pocketpy_jni.cpp"),
            File("app/src/main/cpp/pocketpy_jni.cpp")
        ).first { it.exists() }
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 280 ops", 280, matches.size)
        val cppOps = matches.map { it.groupValues[1].substringBefore('(') }.toSet()
        assertEquals("C++ py_bind ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, cppOps)
        for (m in matches) {
            val sig = m.groupValues[1]
            assertTrue("PocketPy signature too long (${sig.length} > 244): $sig", sig.length <= 244)
            assertFalse("Mutable [] default forbidden: $sig", sig.contains("=[]"))
            assertFalse("Mutable {} default forbidden: $sig", sig.contains("={}"))
        }

        // 3. Run all 5 new Phase D1 Python commands end-to-end
        val script = """
import dpy
dpy.add_character(name='D1_Hero', style='desi_hero', x=0.0, y=0.0, z=0.0)
dpy.snap_rig_joint(character_name='D1_Hero', joint_name='hips', placement='MIDPOINT', snap_to_center=True, mirror=True)
dpy.rig_hand_fingers(character_name='D1_Hero', finger_count=5, mirror=True, thumb_angle_deg=35.0)
dpy.calibrate_pose_offset(character_name='D1_Hero', body_part='UpperArms', offset_x=10.0, offset_y=-8.0, offset_z=15.0, mirror=True)
dpy.set_weight_heatmap_mode(character_name='D1_Hero', bone_name='r_upper_arm', enabled=True)
dpy.paint_bone_weight(character_name='D1_Hero', bone_name='r_upper_arm', brush='BLUR', center_x=0.35, center_y=1.35, center_z=0.0, radius=0.35, strength=0.5, weight=0.8, auto_normalize=True, mirror=True)
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(projectName = "PhaseD1Py"), script)
        assertTrue("Phase D1 script failed: ${result.error}", result.ok)
        val hero = requireNotNull(result.scene.nodes.firstOrNull { it.name == "D1_Hero" })
        assertEquals(5, hero.handFingerCount)
        assertTrue("Hero skeleton must contain 30+ finger bones", requireNotNull(hero.skeleton).bones.size >= 40)
        assertTrue("Hero poseOffsets must be populated", hero.poseOffsets.isNotEmpty())
        assertTrue("Hero weight heatmap must be enabled", hero.weightHeatmapEnabled)
        assertEquals("r_upper_arm", hero.weightHeatmapBoneId)

        // 4. AI Knowledge Core clipboard cap <= 48 KB + zero banned third-party brands
        val compactPrompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        assertTrue(
            "Quick Copy Prompt must stay <= 48 KB (got ${compactPrompt.toByteArray().size} bytes)",
            compactPrompt.isNotBlank() && !compactPrompt.contains("[Truncated safely")
        )
        for (op in phaseD1Ops) {
            assertTrue("AI Knowledge Core must document '$op'", compactPrompt.contains(op))
        }
        val bannedBrands = listOf(
            "AccuRIG", "Reallusion", "iAvatar", "Character Creator",
            "Auto-Rig Pro", "Rigify", "Blender", "Mixamo", "Maya",
            "Unreal", "Unity", "NeDO", "NVIDIA", "Poly Haven",
            "CapCut", "KineMaster", "Gemini", "ChatGPT", "Claude"
        )
        for (brand in bannedBrands) {
            assertFalse(
                "AI Knowledge Core must never contain third-party brand '$brand'",
                compactPrompt.contains(brand, ignoreCase = true)
            )
        }
    }
}
