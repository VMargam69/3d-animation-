package com.example

import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.AutoRigEngine
import com.example.engine.animation.AutoRigTemplate
import com.example.engine.animation.IkChainKind
import com.example.engine.animation.IkSolverEngine
import com.example.engine.animation.InbetweenStyle
import com.example.engine.animation.LimbPinEngine
import com.example.engine.animation.MotionInbetweenEngine
import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.Math3D
import com.example.engine.model.NativeMathBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ProjectTelemetryBuilder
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class IkRigAndInbetweenTest {

    private fun buildRiggedHeroScene(name: String = "Hero"): Pair<SceneDocument, SceneNode> {
        val node = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = name))
            .copy(transform = Transform3D(position = Vec3(0f, 0f, 0f)))
        val scene = SceneDocument(projectName = "IK Test", nodes = listOf(node))
        return scene to node
    }

    @Test
    fun test1_twoBoneAnalyticalIkAccuracyAndReachClamping() {
        val (scene, hero) = buildRiggedHeroScene("Hero")
        val skel = hero.skeleton!!
        val worldMat = Math3D.identity()
        val zeroPose = skel.bones.associate { it.id to Vec3.ZERO }
        val joints = skel.computeWorldJointPositions(zeroPose)
        val rShoulder = joints["r_upper_arm"]!!.first
        val rForearmLen = skel.bones.first { it.id == "r_forearm" }.length
        val rUpperLen = skel.bones.first { it.id == "r_upper_arm" }.length

        // Reachable target strictly inside limb envelope
        val reachableTarget = rShoulder + Vec3(0.10f, -0.25f, (rUpperLen + rForearmLen) * 0.55f)
        val solved = IkSolverEngine.solveChainIk(
            skeleton = skel,
            nodeWorldMatrix = worldMat,
            currentPose = zeroPose,
            chainRaw = "R_ARM",
            targetWorld = reachableTarget
        )
        assertNotNull("2-Bone IK should solve R_ARM", solved)
        assertEquals("2-Bone Analytical", solved!!.solverType)
        assertFalse("Reachable target should not be reach-clamped", solved.reachClamped)
        assertTrue("2-Bone IK error should be < 2cm (was ${solved.errorMeters}m)", solved.errorMeters < 0.02f)
        assertTrue("Hinge bend should be within 0..145 deg (was ${solved.hingeAngleDeg})", solved.hingeAngleDeg in 0f..145.01f)
        solved.boneRotations.values.forEach { rot ->
            assertTrue("No NaN in IK rotation", rot.x.isFinite() && rot.y.isFinite() && rot.z.isFinite())
        }

        // Far unreachable target -> clamps safely at 99.5% reach with zero NaN
        val farTarget = rShoulder + Vec3(4.0f, 3.0f, 5.0f)
        val clamped = IkSolverEngine.solveChainIk(
            skeleton = skel,
            nodeWorldMatrix = worldMat,
            currentPose = zeroPose,
            chainRaw = "R_ARM",
            targetWorld = farTarget
        )
        assertNotNull("Far target should still produce safe clamped solution", clamped)
        assertTrue("Far target must trigger 99.5% reach clamp", clamped!!.reachClamped)
        clamped.boneRotations.values.forEach { rot ->
            assertTrue("Clamped IK must have finite angles", rot.x.isFinite() && rot.y.isFinite() && rot.z.isFinite())
        }

        // Verify via dpy.solve_ik script execution end-to-end
        val script = """
import dpy
dpy.solve_ik(node_name='Hero', chain='R_ARM', target_x=${reachableTarget.x}, target_y=${reachableTarget.y}, target_z=${reachableTarget.z}, frame=12)
""".trimIndent()
        val res = DraftRigScriptEngine.runScript(scene, script)
        assertTrue("dpy.solve_ik should succeed: ${res.error}", res.ok)
        assertTrue("dpy.solve_ik should log SOLVE_IK", res.logs.any { it.contains("SOLVE_IK[Hero.R_ARM @F12]") })
        val boneKeysAt12 = res.scene.timeline.keyframes.filter {
            it.targetNodeId == hero.id && it.frame == 12 && it.property == KeyframeProperty.BONE_ROTATION
        }
        assertEquals("Should write 2 bone keyframes for 2-bone R_ARM", 2, boneKeysAt12.size)
    }

    @Test
    fun test2_multiBoneFabrikChainIkConvergenceOnDragonTailAndSnakeSpine() {
        val dragonMesh = PrimitiveMeshFactory.createCapsule(radius = 0.6f, cylinderHeight = 1.6f, segments = 16)
        val dragonSkel = AutoRigEngine.fitSkeletonToMesh(dragonMesh, AutoRigTemplate.DRAGON)
        val zeroPose = dragonSkel.bones.associate { it.id to Vec3.ZERO }
        val joints = dragonSkel.computeWorldJointPositions(zeroPose)
        val tailRoot = joints["tail_1"]!!.first
        val tailTip = joints["tail_4"]!!.second
        val tailSpan = (tailTip - tailRoot).length()

        // Reachable offset curving the 4-bone dragon tail upward and right
        val target = tailRoot + Vec3(tailSpan * 0.35f, tailSpan * 0.25f, -tailSpan * 0.65f)
        val solved = IkSolverEngine.solveChainIk(
            skeleton = dragonSkel,
            nodeWorldMatrix = Math3D.identity(),
            currentPose = zeroPose,
            chainRaw = "TAIL",
            targetWorld = target
        )
        assertNotNull("FABRIK should solve 4-bone Dragon TAIL chain", solved)
        assertEquals("FABRIK", solved!!.solverType)
        assertEquals("Dragon TAIL has 4 bones", 4, solved.boneRotations.size)
        assertTrue("FABRIK tail error should be < 2cm (was ${solved.errorMeters}m)", solved.errorMeters < 0.02f)
        solved.boneRotations.values.forEach { rot ->
            assertTrue("FABRIK angles must be finite", rot.x.isFinite() && rot.y.isFinite() && rot.z.isFinite())
        }

        // Also verify Snake 10-bone SPINE chain
        val snakeMesh = PrimitiveMeshFactory.createCylinder(topRadius = 0.2f, bottomRadius = 0.2f, height = 2.2f, segments = 16)
        val snakeSkel = AutoRigEngine.fitSkeletonToMesh(snakeMesh, AutoRigTemplate.SNAKE)
        val snakeZero = snakeSkel.bones.associate { it.id to Vec3.ZERO }
        val snakeJoints = snakeSkel.computeWorldJointPositions(snakeZero)
        val spineRoot = snakeJoints["spine_01"]!!.first
        val spineTarget = spineRoot + Vec3(0.30f, 0.15f, -0.35f)
        val snakeSolved = IkSolverEngine.solveChainIk(
            skeleton = snakeSkel,
            nodeWorldMatrix = Math3D.identity(),
            currentPose = snakeZero,
            chainRaw = "SPINE",
            targetWorld = spineTarget
        )
        assertNotNull("FABRIK should solve Snake SPINE chain", snakeSolved)
        assertEquals("FABRIK", snakeSolved!!.solverType)
        assertTrue("Snake spine has >= 3 bones", snakeSolved.boneRotations.size >= 3)
        assertTrue("Snake FABRIK should stay finite", snakeSolved.achievedTipWorld.x.isFinite())
    }

    @Test
    fun test3_limbPinningKeepsFootLockedUnder1CmDuringRootPelvisDrop() {
        val (baseScene, hero) = buildRiggedHeroScene("Hero")
        val initialFootWorld = IkSolverEngine.getChainEffectorWorldPosition(baseScene, hero, "L_LEG", 0f)!!

        // Animate the character squatting/dropping pelvis down 0.22m and shifting slightly in X across F0..F30
        val movingScene = baseScene.copy(
            timeline = baseScene.timeline.copy(
                keyframes = listOf(
                    Keyframe(
                        targetNodeId = hero.id,
                        frame = 0,
                        property = KeyframeProperty.POSITION,
                        vec3Value = Vec3(0f, 0f, 0f)
                    ),
                    Keyframe(
                        targetNodeId = hero.id,
                        frame = 15,
                        property = KeyframeProperty.POSITION,
                        vec3Value = Vec3(0.06f, -0.22f, 0.04f)
                    ),
                    Keyframe(
                        targetNodeId = hero.id,
                        frame = 30,
                        property = KeyframeProperty.POSITION,
                        vec3Value = Vec3(0f, -0.05f, 0f)
                    )
                )
            )
        )

        val script = """
import dpy
dpy.pin_limb(node_name='Hero', chain='L_LEG', pin_x=${initialFootWorld.x}, pin_y=${initialFootWorld.y}, pin_z=${initialFootWorld.z}, start_frame=0, end_frame=30)
""".trimIndent()
        val res = DraftRigScriptEngine.runScript(movingScene, script)
        assertTrue("dpy.pin_limb must succeed: ${res.error}", res.ok)
        assertTrue("Log must confirm PIN_LIMB", res.logs.any { it.contains("PIN_LIMB[Hero.L_LEG F0..F30]") })

        val pinnedHero = res.scene.nodes.first { it.id == hero.id }
        // Verify foot tip stays locked within < 1 cm across every sampled frame F0..F30
        for (frame in listOf(0, 5, 10, 15, 20, 25, 30)) {
            val evaluatedTip = IkSolverEngine.getChainEffectorWorldPosition(res.scene, pinnedHero, "L_LEG", frame.toFloat())!!
            val drift = (evaluatedTip - initialFootWorld).length()
            assertTrue(
                "Pinned foot drift at F$frame must be < 1cm (was ${"%.4f".format(drift)}m)",
                drift < 0.01f
            )
        }
    }

    @Test
    fun test4_smartMotionInbetweenAndShortestPathQuaternionSlerp() {
        // 1. Verify shortest-path Quaternion SLERP across the +/-180 deg seam (170 -> -170 passes via +/-180, NOT 0!)
        val mid = IkSolverEngine.slerpEulerDeg(Vec3(0f, 170f, 0f), Vec3(0f, -170f, 0f), 0.5f)
        assertTrue(
            "Shortest-path SLERP midpoint between +170 and -170 must be near +/-180 (got ${mid.y})",
            abs(abs(mid.y) - 180f) < 2.0f
        )

        // 2. Verify all 5 inbetween styles generate clean intermediate frames inside (0, 30)
        val (baseScene, hero) = buildRiggedHeroScene("Hero")
        val blockedScene = baseScene.copy(
            timeline = baseScene.timeline.copy(
                keyframes = listOf(
                    Keyframe(targetNodeId = hero.id, frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3(0f, 0f, 0f)),
                    Keyframe(targetNodeId = hero.id, frame = 30, property = KeyframeProperty.POSITION, vec3Value = Vec3(1.5f, 0f, 0f)),
                    Keyframe(targetNodeId = hero.id, targetBoneId = "r_upper_arm", frame = 0, property = KeyframeProperty.BONE_ROTATION, vec3Value = Vec3(0f, 0f, 0f)),
                    Keyframe(targetNodeId = hero.id, targetBoneId = "r_upper_arm", frame = 30, property = KeyframeProperty.BONE_ROTATION, vec3Value = Vec3(-75f, 0f, 15f))
                )
            )
        )

        for (style in InbetweenStyle.entries) {
            val (updated, result) = MotionInbetweenEngine.generateInbetween(
                scene = blockedScene,
                nodeId = hero.id,
                startFrame = 0,
                endFrame = 30,
                style = style,
                arcHeight = 0.20f
            )
            assertNotNull("Style $style should produce result", result)
            assertTrue("Style $style must generate intermediate frames", result!!.generatedFrames.isNotEmpty())
            assertTrue(
                "All generated frames must lie strictly inside (0, 30)",
                result.generatedFrames.all { it in 1..29 }
            )
            assertTrue("Style $style must write keyframes", result.keyframesWritten > 0)
            // Verify evaluation at midpoint is finite
            val midEval = AnimationEvaluator.evaluate(updated, 15f).nodeStates[hero.id]
            assertNotNull(midEval)
            assertTrue(midEval!!.transform.position.y.isFinite())
        }

        // Verify via dpy.inbetween_pose end-to-end
        val script = """
import dpy
dpy.inbetween_pose(node_name='Hero', start_frame=0, end_frame=30, style='SQUAT_RISE', arc_height=0.18)
""".trimIndent()
        val res = DraftRigScriptEngine.runScript(blockedScene, script)
        assertTrue("dpy.inbetween_pose must succeed: ${res.error}", res.ok)
        assertTrue("Log must mention INBETWEEN", res.logs.any { it.contains("INBETWEEN[Hero F0..F30 SQUAT_RISE]") })
    }

    @Test
    fun test5_autoRigQualityGateAndVerifyRigAcrossAll6Species() {
        // Direct unit test of NativeMathBridge.applyRigQualityGate on deliberately broken joints
        val bounds = floatArrayOf(-0.5f, 0.0f, -0.3f, 0.5f, 1.8f, 0.3f)
        val heads = floatArrayOf(
            -0.95f, 0.45f, 0.10f, // L_Foot (stray outside -X!)
            0.22f,  0.55f, 0.02f  // R_Foot (asymmetric X, Y, Z!)
        )
        val tails = floatArrayOf(
            -0.95f, 0.18f, 0.15f, // L_Foot floating 18cm above minY=0!
            0.22f,  0.24f, 0.10f  // R_Foot floating 24cm above minY=0!
        )
        NativeMathBridge.applyRigQualityGate(
            meshBounds = bounds,
            jointHeads = heads,
            jointTails = tails,
            symmetryPairs = intArrayOf(0, 1),
            footIndices = intArrayOf(0, 1)
        )
        // 1. Inside mesh bounds
        assertTrue("L_Foot head X pulled inside bounds", heads[0] in -0.5f..0.5f)
        // 2. Exact Left/Right symmetry around cx=0
        assertEquals("Symmetric +/-X heads", abs(heads[0]), abs(heads[3]), 1e-4f)
        assertEquals("Symmetric Y heads", heads[1], heads[4], 1e-4f)
        assertEquals("Symmetric Z heads", heads[2], heads[5], 1e-4f)
        // 3. Flush ground-foot contact at minY = 0.0
        assertEquals("L_Foot tail snapped flush to minY", 0.0f, tails[1], 1e-4f)
        assertEquals("R_Foot tail snapped flush to minY", 0.0f, tails[4], 1e-4f)

        // Verify all 6 species templates pass AutoRigEngine.verifyRig cleanly
        val testMesh = PrimitiveMeshFactory.createCapsule(radius = 0.45f, cylinderHeight = 1.2f, segments = 16)
        for (template in AutoRigTemplate.entries) {
            val riggedNode = AutoRigEngine.autoRigNode(
                node = SceneNode(name = "Spec_${template.name}", nodeType = NodeType.MESH, mesh = testMesh),
                template = template,
                voxelRes = 24
            )
            val report = AutoRigEngine.verifyRig(riggedNode)
            assertTrue("Template ${template.name} must have bones", report.boneCount > 0)
            assertEquals("Template ${template.name} must have 0 out-of-bounds joints", 0, report.outOfBoundsJointCount)
            assertTrue(
                "Template ${template.name} symmetry delta must be <= 1mm (was ${report.symmetryDeltaMm}mm)",
                report.symmetryDeltaMm <= 1.0f
            )
            assertTrue(
                "Template ${template.name} ground-foot delta must be <= 2mm (was ${report.groundFootDeltaMm}mm)",
                report.groundFootDeltaMm <= 2.0f
            )
            assertTrue("Template ${template.name} verifyRig must PASS: ${report.summary}", report.isClean)
        }

        // Verify dpy.verify_rig script command end-to-end
        val riggedHuman = AutoRigEngine.autoRigNode(
            node = SceneNode(name = "AutoHero", nodeType = NodeType.MESH, mesh = testMesh),
            template = AutoRigTemplate.HUMAN,
            voxelRes = 24
        )
        val res = DraftRigScriptEngine.runScript(
            SceneDocument(projectName = "Rig Audit", nodes = listOf(riggedHuman)),
            "import dpy\ndpy.verify_rig(node_name='AutoHero')"
        )
        assertTrue("dpy.verify_rig must succeed: ${res.error}", res.ok)
        assertTrue("dpy.verify_rig must log PASS", res.logs.any { it.contains("VERIFY_RIG[AutoHero]: PASS") })
    }

    @Test
    fun test6_dpy174FourWaySyncSignatureSafetyAiPlaybookAndTrademarkHygiene() {
        // 1. Exact 205 commands in DpyApiRegistry & DraftRigScriptEngine
        assertEquals(205, DpyApiRegistry.allCommands.size)
        assertEquals(205, DpyApiRegistry.allOps.size)
        assertEquals(205, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        // 2. Verify C++ pocketpy_jni.cpp 1:1 sync, max signature < 244, ZERO [] / {} defaults
        val cppFile = File("src/main/cpp/pocketpy_jni.cpp").takeIf { it.exists() }
            ?: File("app/src/main/cpp/pocketpy_jni.cpp")
        assertTrue("pocketpy_jni.cpp must exist", cppFile.exists())
        val cppText = cppFile.readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val boundSigs = bindRegex.findAll(cppText).map { it.groupValues[1] }.toList()
        assertEquals("C++ py_bind count must be exactly 205", 205, boundSigs.size)
        val boundOps = boundSigs.map { it.substringBefore("(") }.toSet()
        assertEquals("C++ pocketpy_jni.cpp ops must match DpyApiRegistry 1:1", DpyApiRegistry.allOps, boundOps)
        val maxSigLen = boundSigs.maxOf { it.length }
        assertTrue("Max PocketPy signature length must be < 244 (was $maxSigLen)", maxSigLen < 244)
        boundSigs.forEach { sig ->
            assertFalse("Signature must not contain [] default: $sig", sig.contains("=[]"))
            assertFalse("Signature must not contain {} default: $sig", sig.contains("={}"))
        }

        // 3. Verify AI Knowledge Core & Quick Copy Prompts <= 48 KB with all 174 commands + IK Playbook
        val quickPrompt = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true)
        assertTrue(
            "Clipboard Knowledge Core must stay <= 48 KB (was ${quickPrompt.toByteArray().size} B)",
            quickPrompt.toByteArray().size <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES
        )
        assertTrue(quickPrompt.contains("IK, Foot-Pinning & Studio Keyframe Playbook"))
        assertTrue(quickPrompt.contains("dpy.solve_ik("))
        assertTrue(quickPrompt.contains("dpy.pin_limb("))
        assertTrue(quickPrompt.contains("dpy.inbetween_pose("))
        assertTrue(quickPrompt.contains("dpy.verify_rig("))
        assertTrue(quickPrompt.contains("MOVING_HOLD"))

        val skillMd = SkillPackageExporter.buildSkillMarkdown(
            scene = SceneDocument(projectName = "Clean"),
            mode = AiPromptMode.NEW_PROJECT,
            vaultAssets = emptyList()
        )
        for (op in DpyApiRegistry.allOps) {
            assertTrue("Quick prompt missing dpy.$op", quickPrompt.contains("dpy.$op("))
            assertTrue("SKILL.md missing dpy.$op", skillMd.contains("dpy.$op("))
        }

        // 4. Strict Trademark-Free Hygiene across Registry, Knowledge Core, SKILL.md & new UI card
        val bannedBrands = listOf(
            "UniMate", "UniRig", "DINOv2", "Mixamo", "Blender", "Maya",
            "Prisma3D", "CapCut", "KineMaster", "Gemini", "ChatGPT", "Claude"
        )
        val uiCardFile = File("src/main/java/com/example/ui/screens/Phase5IkPinInspectorCard.kt").takeIf { it.exists() }
            ?: File("app/src/main/java/com/example/ui/screens/Phase5IkPinInspectorCard.kt")
        val combinedAuditText = buildString {
            appendLine(quickPrompt)
            appendLine(skillMd)
            DpyApiRegistry.allCommands.forEach { appendLine(it.signature); appendLine(it.description) }
            if (uiCardFile.exists()) appendLine(uiCardFile.readText())
        }
        for (brand in bannedBrands) {
            val regex = Regex("""\b${Regex.escape(brand)}\b""", RegexOption.IGNORE_CASE)
            assertFalse(
                "Forbidden third-party brand '$brand' found in prompts/registry/UI!",
                regex.containsMatchIn(combinedAuditText)
            )
        }
        assertTrue("UI card must exist", uiCardFile.exists())
        val uiCardText = uiCardFile.readText()
        assertFalse("UI card must not use .blur(", uiCardText.contains(".blur("))
        assertFalse("UI card must not use raw Material Slider(", Regex("""(?<![A-Za-z])Slider\s*\(""").containsMatchIn(uiCardText))
    }
}
