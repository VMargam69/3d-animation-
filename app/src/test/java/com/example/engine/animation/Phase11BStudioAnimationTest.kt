package com.example.engine.animation

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.CameraData
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.scripting.DraftRigAiKnowledgeCore
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.StudioLookdevDirector
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase11BStudioAnimationTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    private fun meshNode(name: String, pos: Vec3 = Vec3.ZERO, size: Float = 1f): SceneNode =
        SceneNode(
            name = name,
            nodeType = NodeType.MESH,
            transform = Transform3D(position = pos),
            mesh = PrimitiveMeshFactory.createCube(size)
        )

    @Test
    fun turntableBakesExactLoopingRotationKeyframesInPipeAndFunctionalMode() {
        val node = meshNode("HeroCube")
        val keys = mutableListOf<Keyframe>()
        val res1 = StudioAnimationDirector.bakeTurntable(
            node = node,
            keyframes = keys,
            seconds = 4.0f,
            turns = 1.0f,
            axis = "y",
            ease = "linear",
            fps = 30
        )
        assertTrue(res1.ok)
        assertEquals(5, res1.keyframesAdded)
        val rotKeys1 = keys.filter { it.targetNodeId == node.id && it.property == KeyframeProperty.ROTATION }.sortedBy { it.frame }
        assertEquals(5, rotKeys1.size)
        assertEquals(0f, rotKeys1.first().vec3Value.y, 1e-4f)
        assertEquals(360f, rotKeys1.last().vec3Value.y, 1e-4f)
        assertEquals(180f, rotKeys1[2].vec3Value.y, 1e-4f)
        assertEquals(InterpolationType.LINEAR, rotKeys1.first().interpolation)

        val res2 = StudioAnimationDirector.bakeTurntable(
            node = node,
            keyframes = keys,
            seconds = 4.0f,
            turns = 2.0f,
            axis = "y",
            ease = "ease_in_out",
            fps = 30
        )
        assertTrue(res2.ok)
        val rotKeys2 = keys.filter { it.targetNodeId == node.id && it.property == KeyframeProperty.ROTATION }.sortedBy { it.frame }
        assertEquals(5, rotKeys2.size)
        assertEquals(720f, rotKeys2.last().vec3Value.y, 1e-4f)
        assertEquals(InterpolationType.EASE_IN_OUT, rotKeys2.first().interpolation)

        val script = """
            import dpy
            p1 = dpy.box(1.0, 1.0, 1.0, name='PipeTurn') | dpy.turntable(seconds=2.0, turns=1.0, axis='y')
            p2 = dpy.box(0.8, 0.8, 0.8, name='FuncTurn')
            dpy.turntable(p2, seconds=2.0, turns=2.0, axis='z', ease='ease_in_out')
        """.trimIndent()
        val sRes = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${sRes.error}", sRes.ok)
        assertTrue("Expected TURNTABLE[OK] for PipeTurn: ${sRes.logs}", sRes.logs.any { it.contains("TURNTABLE[OK][PipeTurn]") })
        assertTrue("Expected TURNTABLE[OK] for FuncTurn: ${sRes.logs}", sRes.logs.any { it.contains("TURNTABLE[OK][FuncTurn]") })
        val p1Node = sRes.scene.nodes.first { it.name == "PipeTurn" }
        val p2Node = sRes.scene.nodes.first { it.name == "FuncTurn" }
        assertEquals(5, sRes.scene.timeline.keyframes.count { it.targetNodeId == p1Node.id && it.property == KeyframeProperty.ROTATION })
        val p2Keys = sRes.scene.timeline.keyframes.filter { it.targetNodeId == p2Node.id && it.property == KeyframeProperty.ROTATION }.sortedBy { it.frame }
        assertEquals(5, p2Keys.size)
        assertEquals(720f, p2Keys.last().vec3Value.z, 1e-3f)
    }

    @Test
    fun cameraOrbitFramesTargetOrWholeSceneWithContinuousUnwrappedYawAndDolly() {
        val nodes = mutableListOf(
            SceneNode(
                name = "OldCam",
                nodeType = NodeType.CAMERA,
                camera = CameraData(fov = 45f, isActive = true)
            ),
            meshNode("Subject", pos = Vec3(0f, 1f, 0f), size = 1.6f)
        )
        val keys = mutableListOf<Keyframe>()
        val res = StudioAnimationDirector.bakeCameraOrbit(
            nodes = nodes,
            keyframes = keys,
            targetName = "Subject",
            seconds = 5.0f,
            sweepDeg = 360.0f,
            elevationDeg = 22.0f,
            lensMm = 50.0f,
            fillRatio = 0.72f,
            dollyZoom = -0.25f,
            fps = 30
        )
        assertTrue(res.ok)
        val heroCam = nodes.firstOrNull { it.name == StudioLookdevDirector.HERO_CAMERA_NAME }
        assertNotNull("Studio_Hero_Cam must exist", heroCam)
        assertTrue("Studio_Hero_Cam must be active", heroCam!!.camera?.isActive == true)
        val oldCam = nodes.first { it.name == "OldCam" }
        assertTrue("Previous camera must be deactivated", oldCam.camera?.isActive == false)

        val bounds = StudioLookdevDirector.computeWorldBounds(nodes, "Subject")
        val posKeys = keys.filter { it.targetNodeId == heroCam.id && it.property == KeyframeProperty.POSITION }.sortedBy { it.frame }
        val rotKeys = keys.filter { it.targetNodeId == heroCam.id && it.property == KeyframeProperty.ROTATION }.sortedBy { it.frame }
        assertTrue("Expected >= 13 orbit position keyframes, got ${posKeys.size}", posKeys.size >= 13)
        assertEquals(posKeys.size, rotKeys.size)

        for (k in posKeys) {
            assertTrue("Non-finite orbit position", k.vec3Value.x.isFinite() && k.vec3Value.y.isFinite() && k.vec3Value.z.isFinite())
            assertTrue("Orbit camera dipped below floor: y=${k.vec3Value.y}", k.vec3Value.y >= bounds.minY + 0.049f)
        }
        for (i in 1 until rotKeys.size) {
            val yawJump = abs(rotKeys[i].vec3Value.y - rotKeys[i - 1].vec3Value.y)
            assertTrue("Detected unwrapped yaw snap jump=$yawJump deg between step ${i - 1} and $i", yawJump < 90f)
        }
        val startDist = (posKeys.first().vec3Value - bounds.center).length()
        val endDist = (posKeys.last().vec3Value - bounds.center).length()
        assertTrue("Negative dolly_zoom=-0.25 must pull camera closer (start=$startDist, end=$endDist)", endDist < startDist * 0.85f)
    }

    @Test
    fun springFollowProducesPhysicalLagAndOvershootWhenLeaderMoves() {
        val leader = meshNode("Leader", pos = Vec3(0f, 0f, 0f))
        val follower = meshNode("Follower", pos = Vec3(0f, 1.0f, 0f))
        val keys = mutableListOf(
            Keyframe(targetNodeId = leader.id, frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3(0f, 0f, 0f)),
            Keyframe(targetNodeId = leader.id, frame = 2, property = KeyframeProperty.POSITION, vec3Value = Vec3(2f, 0f, 0f)),
            Keyframe(targetNodeId = leader.id, frame = 96, property = KeyframeProperty.POSITION, vec3Value = Vec3(2f, 0f, 0f))
        )
        val res = StudioAnimationDirector.bakeSpringFollow(
            leader = leader,
            follower = follower,
            keyframes = keys,
            stiffness = 25.0f,
            damping = 2.0f,
            seconds = 4.0f,
            fps = 24
        )
        assertTrue(res.ok)
        val fKeys = keys.filter { it.targetNodeId == follower.id && it.property == KeyframeProperty.POSITION }.sortedBy { it.frame }
        assertTrue("Expected spring keyframes", fKeys.size >= 90)
        for (k in fKeys) {
            assertTrue("Spring position must stay finite", k.vec3Value.x.isFinite() && k.vec3Value.y.isFinite() && k.vec3Value.z.isFinite())
            assertEquals("Rest Y offset must be preserved", 1.0f, k.vec3Value.y, 1e-3f)
        }

        val frame2 = fKeys.first { it.frame == 2 }.vec3Value.x
        assertTrue("Follower must lag behind leader jump at frame 2 (got $frame2)", frame2 < 1.0f)
        val maxX = fKeys.maxOf { it.vec3Value.x }
        assertTrue("Under-damped spring must overshoot x=2.0 (maxX=$maxX)", maxX > 2.15f)
        val settledX = fKeys.last().vec3Value.x
        assertTrue("Spring must settle near x=2.0 (settledX=$settledX)", abs(settledX - 2.0f) < 0.25f)
    }

    @Test
    fun springFollowStaysAtRestOffsetWhenLeaderIsStationary() {
        val leader = meshNode("StaticLeader", pos = Vec3(1f, 0f, -2f))
        val follower = meshNode("StaticFollower", pos = Vec3(1.5f, 0.8f, -1.75f))
        val keys = mutableListOf<Keyframe>()
        val res = StudioAnimationDirector.bakeSpringFollow(
            leader = leader,
            follower = follower,
            keyframes = keys,
            stiffness = 20.0f,
            damping = 4.0f,
            seconds = 2.0f,
            fps = 24
        )
        assertTrue(res.ok)
        val fKeys = keys.filter { it.targetNodeId == follower.id && it.property == KeyframeProperty.POSITION }
        assertTrue(fKeys.isNotEmpty())
        for (k in fKeys) {
            assertEquals(1.5f, k.vec3Value.x, 1e-4f)
            assertEquals(0.8f, k.vec3Value.y, 1e-4f)
            assertEquals(-1.75f, k.vec3Value.z, 1e-4f)
        }
    }

    @Test
    fun animationClampsPreventExtremeDurationsOrUnstableSpringSteps() {
        val leader = meshNode("L")
        val follower = meshNode("F", pos = Vec3(0f, 1f, 0f))
        val nodes = mutableListOf(leader, follower)
        val keys = mutableListOf(
            Keyframe(targetNodeId = leader.id, frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3.ZERO),
            Keyframe(targetNodeId = leader.id, frame = 10, property = KeyframeProperty.POSITION, vec3Value = Vec3(5f, 0f, 0f))
        )

        val tRes = StudioAnimationDirector.bakeTurntable(leader, keys, seconds = 999f, turns = 999f, fps = 500)
        assertTrue(tRes.endFrame <= 360)
        val rotEnd = keys.filter { it.targetNodeId == leader.id && it.property == KeyframeProperty.ROTATION }.maxBy { it.frame }
        assertEquals(3600f, rotEnd.vec3Value.y, 1e-2f)

        val cRes = StudioAnimationDirector.bakeCameraOrbit(nodes, keys, seconds = 999f, sweepDeg = 9999f, lensMm = 1f, fillRatio = 9f, dollyZoom = -5f, fps = 500)
        assertTrue(cRes.endFrame <= 360)
        for (k in keys) {
            assertTrue("Orbit clamp must keep finite values", k.vec3Value.x.isFinite() && k.vec3Value.y.isFinite() && k.vec3Value.z.isFinite())
        }

        val sRes = StudioAnimationDirector.bakeSpringFollow(leader, follower, keys, stiffness = 9999f, damping = 0.001f, seconds = 999f, fps = 500)
        assertTrue(sRes.endFrame <= 360)
        val fKeys = keys.filter { it.targetNodeId == follower.id && it.property == KeyframeProperty.POSITION }
        assertTrue(fKeys.isNotEmpty())
        for (k in fKeys) {
            val mag = sqrt(k.vec3Value.x * k.vec3Value.x + k.vec3Value.y * k.vec3Value.y + k.vec3Value.z * k.vec3Value.z)
            assertTrue("Clamped spring must stay finite and bounded (mag=$mag)", mag.isFinite() && mag < 100f)
        }
    }

    @Test
    fun checkpointAndRollbackRestoreTurntableOrbitAndSpringKeyframes() {
        val script = """
            import dpy
            hero = dpy.box(1.0, 1.0, 1.0, name='HeroBox')
            tail = dpy.box(0.3, 0.3, 0.3, name='TailBox', pos=(0.0, 1.5, 0.0))
            dpy.checkpoint('before_p11b')
            hero | dpy.turntable(seconds=2.0, turns=1.0)
            dpy.camera_orbit(hero, seconds=2.0, dolly_zoom=-0.2)
            dpy.spring_follow(hero, tail, stiffness=20.0, damping=3.5, seconds=2.0)
            dpy.rollback('before_p11b')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Rollback script failed: ${res.error}", res.ok)
        assertEquals(
            "Rollback must remove Studio_Hero_Cam added after checkpoint",
            null,
            res.scene.nodes.firstOrNull { it.name == StudioLookdevDirector.HERO_CAMERA_NAME }
        )
        assertTrue(
            "Rollback must restore empty keyframes list",
            res.scene.timeline.keyframes.isEmpty()
        )
    }

    @Test
    fun endToEndHeroGearTurntableOrbitLookdevAndPathTracePasses() {
        val script = """
            import dpy
            g = dpy.gear(teeth=16, module=0.05, height=0.14, bore=0.12, name='HeroGear') | dpy.mat('#CBD5E1', surface='brushed_metal') | dpy.align('y', dpy.MIN, 0.0) | dpy.turntable(seconds=3.0)
            dpy.studio_lighting('product_softbox')
            dpy.camera_orbit(seconds=3.0)
            dpy.render_pathtrace(64, 64, samples=4, bounces=2)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("End-to-end script failed: ${res.error}", res.ok)
        assertTrue("Expected TURNTABLE[OK]: ${res.logs}", res.logs.any { it.contains("TURNTABLE[OK][HeroGear]") })
        assertTrue("Expected CAMERA_ORBIT[OK]: ${res.logs}", res.logs.any { it.contains("CAMERA_ORBIT[OK][Studio_Hero_Cam]") })
        assertTrue("Expected PATHTRACE_RENDER[OK]: ${res.logs}", res.logs.any { it.contains("PATHTRACE_RENDER[OK]") })
        assertNotNull(res.scene.nodes.firstOrNull { it.name == "HeroGear" })
        assertNotNull(res.scene.nodes.firstOrNull { it.name == StudioLookdevDirector.HERO_CAMERA_NAME && it.camera?.isActive == true })
    }

    @Test
    fun phase11BGuardrailsPreserveApiSyncSkillsAndNoBrandNames() {
        assertEquals("dpy API registry must stay at 280", 280, DpyApiRegistry.allCommands.size)
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val coreText = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt").readText()
        val skillsText = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt").readText()
        val dirText = File(root, "app/src/main/java/com/example/engine/animation/StudioAnimationDirector.kt").readText()

        assertEquals("Must preserve exactly 280 py_bind calls", 280, Regex("""\bpy_bind\(""").findAll(cppJni).count())
        for (fn in listOf("def turntable(", "def camera_orbit(", "def spring_follow(")) {
            assertTrue("pocketpy_jni.cpp missing $fn", cppJni.contains(fn))
        }

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals("Sub-skills count must stay at 11", 11, subSkills.size)
        assertTrue(
            "Knowledge Core must contain <STUDIO_ANIMATION_AND_SECONDARY_MOTION>",
            DraftRigAiKnowledgeCore.buildKnowledgeCore().contains("<STUDIO_ANIMATION_AND_SECONDARY_MOTION>")
        )
        assertTrue(
            "draftrig-animation-camera must mention camera_orbit and spring_follow",
            subSkills.any {
                it.zipPath.contains("draftrig-animation-camera") &&
                    it.markdown.contains("turntable") &&
                    it.markdown.contains("camera_orbit") &&
                    it.markdown.contains("spring_follow")
            }
        )

        val bannedBrands = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreText + "\n" + skillsText + "\n" + dirText).lowercase()
        val hits = bannedBrands.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected third-party brand hits found: $hits", hits.isEmpty())
    }
}
