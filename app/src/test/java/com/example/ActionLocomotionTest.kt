package com.example

import com.example.data.SceneSerializer
import com.example.engine.animation.ActionChoreographyEngine
import com.example.engine.animation.ActionLocomotionEngine
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.DuelStyle
import com.example.engine.animation.InteractionAction
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LandscapeConfig
import com.example.engine.model.LandscapeNoiseType
import com.example.engine.model.LandscapePreset
import com.example.engine.model.LocomotionConfig
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.MeshModifiersAdvanced
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProceduralLandscapeEngine
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ActionLocomotionTest {

    private fun buildRiggedHero(name: String, pos: Vec3 = Vec3.ZERO): SceneNode {
        val built = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = name))
        return built.copy(transform = built.transform.copy(position = pos))
    }

    private fun buildBoxProp(name: String, pos: Vec3, scale: Vec3 = Vec3.ONE): SceneNode =
        SceneNode(
            name = name,
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUBE,
            transform = Transform3D(position = pos, scale = scale),
            mesh = PrimitiveMeshFactory.createCube()
        )

    private fun Vec3.isAllFinite(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

    private fun normalizeDeg(d: Float): Float {
        var r = d % 360f
        if (r > 180f) r -= 360f
        if (r < -180f) r += 360f
        return r
    }

    @Test
    fun all10LocomotionStylesProduceUniqueFinitePosesAndSmoothCrossfade() {
        assertEquals(10, LocomotionStyle.entries.size)
        val signatures = mutableSetOf<String>()
        for (style in LocomotionStyle.entries) {
            val poseA = ActionLocomotionEngine.evaluateStyle(style, 0.25f, 1.0f)
            val poseB = ActionLocomotionEngine.evaluateStyle(style, 0.75f, 1.2f)
            assertTrue("${style.name} rootPosDelta must be finite", poseA.rootPosDelta.isAllFinite())
            assertTrue("${style.name} rootRotDeltaDeg must be finite", poseA.rootRotDeltaDeg.isAllFinite())
            assertTrue("${style.name} boneRotations must be non-empty", poseA.boneRotations.size >= 10)
            poseA.boneRotations.values.forEach { assertTrue("${style.name} bone finite", it.isAllFinite()) }
            poseB.boneRotations.values.forEach { assertTrue("${style.name} bone B finite", it.isAllFinite()) }

            val spine = poseA.boneRotations["spine"] ?: Vec3.ZERO
            val rArm = poseA.boneRotations["r_upper_arm"] ?: Vec3.ZERO
            val lThigh = poseA.boneRotations["l_thigh"] ?: Vec3.ZERO
            val sig = "%.2f|%.2f|%.2f|%.2f|%.2f".format(
                poseA.rootPosDelta.y,
                poseA.rootRotDeltaDeg.x,
                spine.x,
                rArm.x,
                lThigh.x
            )
            signatures.add(sig)
        }
        assertEquals("All 10 locomotion styles must have distinct signatures", 10, signatures.size)

        // Smooth cubic crossfade from ZOMBIE -> SPRINT across 12 frames (no pop)
        val blendCfg = LocomotionConfig(
            style = LocomotionStyle.SPRINT,
            speed = 1.0f,
            blendFrames = 12,
            startFrame = 10,
            previousStyle = LocomotionStyle.ZOMBIE,
            enabled = true
        )
        val atStart = ActionLocomotionEngine.evaluateBlended(blendCfg, 10f, 24)
        val atMid = ActionLocomotionEngine.evaluateBlended(blendCfg, 16f, 24)
        val atEnd = ActionLocomotionEngine.evaluateBlended(blendCfg, 22f, 24)
        val pureZombieAt10 = ActionLocomotionEngine.evaluateStyle(LocomotionStyle.ZOMBIE, 10f / 24f, 1.0f)
        val pureSprintAt22 = ActionLocomotionEngine.evaluateStyle(LocomotionStyle.SPRINT, 22f / 24f, 1.0f)

        assertEquals(pureZombieAt10.boneRotations["r_upper_arm"]!!.x, atStart.boneRotations["r_upper_arm"]!!.x, 0.01f)
        assertEquals(pureSprintAt22.boneRotations["r_upper_arm"]!!.x, atEnd.boneRotations["r_upper_arm"]!!.x, 0.01f)
        assertTrue(atMid.rootPosDelta.isAllFinite())
        assertTrue(atMid.boneRotations.values.all { it.isAllFinite() })

        // Verify AnimationEvaluator + SceneSerializer round-trip on rigged AND unrigged nodes
        val rigged = buildRiggedHero("Hero").copy(locomotionConfig = blendCfg)
        val unrigged = buildBoxProp("Crate", Vec3(2f, 0f, 0f)).copy(
            locomotionConfig = LocomotionConfig(style = LocomotionStyle.HAPPY_DANCE, speed = 1.2f, enabled = true)
        )
        val doc = SceneDocument(nodes = listOf(rigged, unrigged))
        val json = SceneSerializer.serializeScene(doc)
        val roundTripped = SceneSerializer.deserializeScene(json)
        assertEquals(LocomotionStyle.SPRINT, roundTripped.nodes[0].locomotionConfig?.style)
        assertEquals(LocomotionStyle.ZOMBIE, roundTripped.nodes[0].locomotionConfig?.previousStyle)
        assertEquals(12, roundTripped.nodes[0].locomotionConfig?.blendFrames)

        val evalFrame16 = AnimationEvaluator.evaluate(roundTripped, 16f)
        val riggedEval = evalFrame16.nodeStates[rigged.id]
        val unriggedEval = evalFrame16.nodeStates[unrigged.id]
        assertNotNull(riggedEval)
        assertNotNull(unriggedEval)
        assertTrue("Rigged bones must animate from locomotionConfig", riggedEval!!.boneRotations.values.any { abs(it.x) > 1f })
        assertTrue("Unrigged fallback must animate root bounce/tilt", abs(unriggedEval!!.transform.position.y) > 0.001f || abs(unriggedEval.transform.rotation.z) > 0.1f)
    }

    @Test
    fun walkToTargetAutoTurnsReachesDestinationAndFollowsTerrainHeight() {
        val terrainCfg = LandscapeConfig(
            preset = LandscapePreset.ALPINE,
            noiseType = LandscapeNoiseType.RIDGED,
            gridSize = 24,
            size = 24f,
            heightScale = 6f,
            seed = 42
        )
        val terrain = SceneNode(
            name = "Hills",
            nodeType = NodeType.MESH,
            mesh = ProceduralLandscapeEngine.generateLandscapeMesh(terrainCfg),
            landscapeConfig = terrainCfg
        )
        val hero = buildRiggedHero("Traveler", Vec3(-3f, 0f, -2f))
        val unriggedBox = buildBoxProp("SlidingBox", Vec3(-1f, 0f, -1f))
        val scene = SceneDocument(nodes = listOf(terrain, hero, unriggedBox))

        val targetX = 4.5f
        val targetZ = 5.0f
        val walkRes = ActionLocomotionEngine.generateWalkToTarget(
            node = hero,
            targetX = targetX,
            targetZ = targetZ,
            style = LocomotionStyle.STEALTH,
            startFrame = 0,
            endFrame = 60,
            scene = scene,
            fps = 24
        )
        assertTrue("Must emit position, rotation, and bone keyframes", walkRes.keyframes.size > 40)

        val updatedScene = scene.copy(
            timeline = scene.timeline.copy(
                totalFrames = 90,
                keyframes = ActionLocomotionEngine.mergeKeyframes(scene.timeline.keyframes, walkRes.keyframes)
            )
        )
        val endEval = AnimationEvaluator.evaluate(updatedScene, 60f).nodeStates[hero.id]!!
        assertEquals(targetX, endEval.transform.position.x, 0.05f)
        assertEquals(targetZ, endEval.transform.position.z, 0.05f)

        val expectedYaw = Math.toDegrees(atan2((targetX - (-3f)).toDouble(), (targetZ - (-2f)).toDouble())).toFloat()
        assertEquals(0f, normalizeDeg(endEval.transform.rotation.y - expectedYaw), 2.5f)

        // Verify terrain height sampling matches MeshModifiersAdvanced at arrival
        val terrainH = MeshModifiersAdvanced.sampleTerrainHeightAt(terrain.mesh!!, terrain.transform, targetX, targetZ)
        assertNotNull(terrainH)
        val heroMinY = hero.mesh?.computeLocalBounds()?.min?.y ?: 0f
        val bottomOffset = if (heroMinY < -0.01f) -heroMinY * hero.transform.scale.y else 0f
        assertEquals(terrainH!! + bottomOffset, endEval.transform.position.y, 0.12f)

        // Verify unrigged fallback also reaches target cleanly with finite transforms
        val boxWalk = ActionLocomotionEngine.generateWalkToTarget(
            node = unriggedBox,
            targetX = 2.5f,
            targetZ = 1.5f,
            style = LocomotionStyle.SPRINT,
            startFrame = 0,
            endFrame = 48,
            scene = scene,
            fps = 24
        )
        assertEquals(2.5f, boxWalk.arrivedX, 0.05f)
        assertEquals(1.5f, boxWalk.arrivedZ, 0.05f)
        assertTrue(boxWalk.keyframes.all { it.vec3Value.isAllFinite() })
    }

    @Test
    fun smartObjectInteractionsSitPickUpJumpOverAndCrouch() {
        val hero = buildRiggedHero("Hero", Vec3(0f, 0f, 0f))
        val chair = buildBoxProp("Chair", Vec3(0f, 0.35f, 3.0f), Vec3(0.8f, 0.7f, 0.8f))
        val cup = buildBoxProp("Cup", Vec3(2.0f, 0.2f, 0f), Vec3(0.25f, 0.35f, 0.25f))
        val crate = buildBoxProp("Crate", Vec3(0f, 0.5f, 3.0f), Vec3(1.0f, 1.0f, 1.0f))
        val scene = SceneDocument(nodes = listOf(hero, chair, cup, crate))

        // 1) WALK_SIT
        val sitRes = ActionChoreographyEngine.choreographInteraction(hero, chair, InteractionAction.WALK_SIT, 0, scene)
        val sitDoc = scene.copy(timeline = scene.timeline.copy(totalFrames = sitRes.endFrame + 10, keyframes = sitRes.keyframes))
        val seatedState = AnimationEvaluator.evaluate(sitDoc, sitRes.endFrame.toFloat()).nodeStates[hero.id]!!
        assertTrue("Seated Y (${seatedState.transform.position.y}) must lower pelvis", seatedState.transform.position.y < hero.transform.position.y - 0.1f)
        assertTrue("Seated thighs must bend forward", (seatedState.boneRotations["l_thigh"]?.x ?: 0f) < -60f)

        // 2) PICK_UP -> attaches prop to RightHand bone socket
        val pickRes = ActionChoreographyEngine.choreographInteraction(hero, cup, InteractionAction.PICK_UP, 0, scene)
        val attachedCup = pickRes.updatedNodes[cup.id]
        assertNotNull("PICK_UP must update prop with bone socket attachment", attachedCup)
        assertEquals(hero.id, attachedCup!!.attachedToNodeId)
        assertTrue("Attached bone name must be non-blank", !attachedCup.attachedBoneName.isNullOrBlank())

        // 3) JUMP_OVER -> apex clears obstacle topY strictly
        val jumpRes = ActionChoreographyEngine.choreographInteraction(hero, crate, InteractionAction.JUMP_OVER, 0, scene)
        val crateTopY = crate.transform.position.y + (crate.mesh!!.computeLocalBounds().max.y * crate.transform.scale.y)
        val posKfs = jumpRes.keyframes.filter { it.property == KeyframeProperty.POSITION }
        val apexY = posKfs.maxOf { it.vec3Value.y }
        val finalZ = posKfs.maxByOrNull { it.frame }!!.vec3Value.z
        assertTrue("Jump apex ($apexY) must strictly clear crate top ($crateTopY)", apexY > crateTopY + 0.35f)
        assertTrue("Character must land past crate (finalZ=$finalZ)", finalZ > crate.transform.position.z + 0.5f)

        // 4) CROUCH -> lowers pelvis and bends knees
        val crouchRes = ActionChoreographyEngine.choreographInteraction(hero, null, InteractionAction.CROUCH, 0, scene)
        val crouchDoc = scene.copy(timeline = scene.timeline.copy(totalFrames = crouchRes.endFrame + 10, keyframes = crouchRes.keyframes))
        val crouched = AnimationEvaluator.evaluate(crouchDoc, crouchRes.endFrame.toFloat()).nodeStates[hero.id]!!
        assertTrue("Crouch must lower pelvis", crouched.transform.position.y < hero.transform.position.y - 0.25f)
        assertTrue("Crouch must bend knees", (crouched.boneRotations["l_shin"]?.x ?: 0f) > 50f)
    }

    @Test
    fun actionDuelAutoFacesFightersAndAppliesDeterministicSlowMoImpact() {
        val fighterA = buildRiggedHero("WarriorA", Vec3(-2.5f, 0f, 0.5f))
        val fighterB = buildRiggedHero("WarriorB", Vec3(2.5f, 0f, -0.5f))
        val scene = SceneDocument(nodes = listOf(fighterA, fighterB))

        for (style in DuelStyle.entries) {
            val resSlow = ActionChoreographyEngine.choreographDuel(fighterA, fighterB, style, 0, slowmoImpact = true, scene = scene)
            val resFast = ActionChoreographyEngine.choreographDuel(fighterA, fighterB, style, 0, slowmoImpact = false, scene = scene)

            assertTrue("${style.name} slow-mo must extend total frame duration", resSlow.endFrame > resFast.endFrame + 10)
            assertTrue("${style.name} clashFrame must be valid", resSlow.clashFrame in 15 until resSlow.endFrame)

            val docSlow = scene.copy(timeline = scene.timeline.copy(totalFrames = resSlow.endFrame + 10, keyframes = resSlow.keyframes))
            val eval0 = AnimationEvaluator.evaluate(docSlow, 0f)
            val stateA = eval0.nodeStates[fighterA.id]!!
            val stateB = eval0.nodeStates[fighterB.id]!!

            // Auto-facing ~180 degrees opposite & safe spacing ~1.85m
            val yawDiff = abs(normalizeDeg(stateA.transform.rotation.y - stateB.transform.rotation.y))
            assertEquals("${style.name} fighters must face each other (~180 deg)", 180f, yawDiff, 2.0f)
            val spacing = hypot(
                (stateB.transform.position.x - stateA.transform.position.x).toDouble(),
                (stateB.transform.position.z - stateA.transform.position.z).toDouble()
            ).toFloat()
            assertEquals("${style.name} duel spacing", 1.85f, spacing, 0.15f)
            assertTrue(resSlow.keyframes.all { it.vec3Value.isAllFinite() })
        }
    }

    @Test
    fun crowdSurroundSpacesAttackersNonOverlappingAndStaggersTurns() {
        val hero = buildRiggedHero("Hero", Vec3(1f, 0f, -1f))
        val attackers = (1..5).map { idx ->
            buildRiggedHero("Bandit_$idx", Vec3(idx.toFloat(), 0f, 0f))
        }
        val scene = SceneDocument(nodes = listOf(hero) + attackers)

        val radius = 3.2f
        val res = ActionChoreographyEngine.choreographCrowdSurround(hero, attackers, radius = radius, startFrame = 0, scene = scene)
        assertTrue(res.keyframes.isNotEmpty())
        assertTrue(res.endFrame > 100)

        val doc = scene.copy(timeline = scene.timeline.copy(totalFrames = res.endFrame + 10, keyframes = res.keyframes))
        val eval0 = AnimationEvaluator.evaluate(doc, 0f)
        val ringPositions = attackers.map { a -> eval0.nodeStates[a.id]!!.transform.position }

        // Every attacker stands at exact ring radius from hero and faces inward
        ringPositions.forEachIndexed { idx, p ->
            val d = hypot((p.x - hero.transform.position.x).toDouble(), (p.z - hero.transform.position.z).toDouble()).toFloat()
            assertEquals("Attacker $idx ring distance", radius, d, 0.08f)
            val expectedYaw = Math.toDegrees(
                atan2((hero.transform.position.x - p.x).toDouble(), (hero.transform.position.z - p.z).toDouble())
            ).toFloat()
            val actualYaw = eval0.nodeStates[attackers[idx].id]!!.transform.rotation.y
            assertEquals("Attacker $idx must face hero", 0f, normalizeDeg(actualYaw - expectedYaw), 2.0f)
        }

        // Pairwise non-overlapping clearance check
        for (i in ringPositions.indices) {
            for (j in i + 1 until ringPositions.size) {
                val sep = hypot(
                    (ringPositions[i].x - ringPositions[j].x).toDouble(),
                    (ringPositions[i].z - ringPositions[j].z).toDouble()
                ).toFloat()
                assertTrue("Attackers $i and $j must not overlap (sep=$sep)", sep > 1.5f)
            }
        }

        // Staggered turn-based attack peak frames must strictly increase across attackers
        val peakFrames = attackers.map { a ->
            val aPosKfs = res.keyframes.filter { it.targetNodeId == a.id && it.property == KeyframeProperty.POSITION }
            aPosKfs.minByOrNull { kf ->
                hypot(
                    (kf.vec3Value.x - hero.transform.position.x).toDouble(),
                    (kf.vec3Value.z - hero.transform.position.z).toDouble()
                )
            }!!.frame
        }
        for (i in 0 until peakFrames.size - 1) {
            assertTrue("Attack turns must be staggered (${peakFrames[i]} < ${peakFrames[i + 1]})", peakFrames[i] < peakFrames[i + 1])
        }
    }

    @Test
    fun dpy155CommandsAre4WaySyncedExecutePhase4CEndToEndAndPassUiHygieneAudit() {
        // 1. Strict 4-way sync at 170 unique ops (161 Phase 4D baseline + 9 new Phase 5 ops)
        assertEquals(170, DpyApiRegistry.allCommands.size)
        assertEquals(170, DpyApiRegistry.allOps.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)

        val phase4COps = setOf(
            "set_locomotion_style",
            "walk_to_target",
            "interact_with_object",
            "choreograph_duel",
            "choreograph_crowd_surround"
        )
        assertTrue(DpyApiRegistry.allOps.containsAll(phase4COps))

        // Verify C++ pocketpy_jni.cpp binds all 161 ops with < 244 char signatures and ZERO []/{} defaults
        val cppFile = listOf(File("src/main/cpp/pocketpy_jni.cpp"), File("app/src/main/cpp/pocketpy_jni.cpp")).first { it.exists() }
        val cppText = cppFile.readText()
        val pyBindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val boundOps = mutableSetOf<String>()
        pyBindRegex.findAll(cppText).forEach { m ->
            val sig = m.groupValues[1]
            assertTrue("Signature too long (>= 244 chars): $sig", sig.length < 244)
            assertTrue("Forbidden []/{} default in signature: $sig", !sig.contains("[]") && !sig.contains("{}"))
            boundOps.add(sig.substringBefore("(").trim())
        }
        assertEquals("C++ pocketpy_jni.cpp must match DpyApiRegistry.allOps 1:1 (161 ops)", DpyApiRegistry.allOps, boundOps)

        // Verify dynamic AI prompt lists all Phase 4C enums & commands
        val prompt = DpyApiRegistry.buildDynamicAiStoryPrompt()
        LocomotionStyle.entries.forEach { assertTrue("Prompt missing ${it.name}", prompt.contains(it.name)) }
        InteractionAction.entries.forEach { assertTrue("Prompt missing ${it.name}", prompt.contains(it.name)) }
        DuelStyle.entries.forEach { assertTrue("Prompt missing ${it.name}", prompt.contains(it.name)) }
        phase4COps.forEach { assertTrue("Prompt missing dpy.$it", prompt.contains("dpy.$it(")) }

        // 2. End-to-end execution of all 5 Phase 4C commands in one Python script
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_character(name='Hero', style='desi_hero', x=0.0, y=0.0, z=0.0)
            dpy.add_character(name='Rival', style='royal_knight', x=3.0, y=0.0, z=0.0)
            dpy.add_character(name='Guard1', style='desi_police', x=-3.0, y=0.0, z=2.0)
            dpy.add_character(name='Guard2', style='desi_police', x=3.0, y=0.0, z=2.0)
            dpy.add_primitive(kind='cube', name='GoldenCup', x=1.5, y=0.25, z=0.0, sx=0.3, sy=0.3, sz=0.3)
            dpy.set_locomotion_style(name='Hero', style='BOXING', speed=1.25, blend_frames=12)
            dpy.walk_to_target(name='Hero', target_x=1.0, target_z=1.0, style='STEALTH', start_frame=0, end_frame=40)
            dpy.interact_with_object(character='Hero', prop='GoldenCup', action='PICK_UP', start_frame=42)
            dpy.choreograph_duel(fighter_a='Hero', fighter_b='Rival', style='PARRY', start_frame=95, slowmo_impact=True)
            dpy.choreograph_crowd_surround(hero='Hero', attackers_csv='Rival,Guard1,Guard2', radius=3.5, start_frame=175)
        """.trimIndent()

        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Phase 4C Python script must succeed: ${result.error}", result.ok)

        val heroNode = result.scene.nodes.firstOrNull { it.name == "Hero" }
        val cupNode = result.scene.nodes.firstOrNull { it.name == "GoldenCup" }
        assertNotNull(heroNode)
        assertNotNull(cupNode)
        assertEquals(LocomotionStyle.BOXING, heroNode!!.locomotionConfig?.style)
        assertEquals(1.25f, heroNode.locomotionConfig?.speed ?: 0f, 0.01f)
        assertEquals(heroNode.id, cupNode!!.attachedToNodeId)
        assertTrue("Script must generate rich keyframes", result.scene.timeline.keyframes.size > 100)

        // 3. UI Hygiene Check on Phase4CActionDirectorCard.kt (0 .blur, 0 raw Slider, 0 forbidden brands)
        val cardFile = listOf(
            File("src/main/java/com/example/ui/screens/Phase4CActionDirectorCard.kt"),
            File("app/src/main/java/com/example/ui/screens/Phase4CActionDirectorCard.kt")
        ).first { it.exists() }
        val cardText = cardFile.readText()
        assertTrue("Zero .blur() allowed", !cardText.contains(".blur("))
        assertTrue("Zero raw Material Slider( allowed", !Regex("""(?<!StudioPro)\bSlider\s*\(""").containsMatchIn(cardText))
        val forbiddenBrands = listOf("Blender", "Prisma3D", "Pixar", "Maya", "Mixamo", "Unreal", "Unity", "Gaea", "Meshy", "MotionBricks", "Gemini", "ChatGPT")
        forbiddenBrands.forEach { brand ->
            assertTrue("Forbidden brand '$brand' found in Phase4CActionDirectorCard.kt", !cardText.contains(brand, ignoreCase = true))
        }
    }
}
