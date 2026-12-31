package com.example.engine.animation

import com.example.engine.io.ModularSubSkillsBuilder
import com.example.engine.model.CameraCutMarker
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
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase12APixarFilmDirectorTest {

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
    fun testShotListMultiCutAndLensFov() {
        val nodes = mutableListOf(meshNode("Hero", pos = Vec3(0f, 0.5f, 0f), size = 1.0f))
        val keys = mutableListOf<Keyframe>()
        val cuts = mutableListOf<CameraCutMarker>()

        val shots = listOf(
            PixarFilmDirector.ShotSpec(name = "Wide", frames = 36, lensMm = 24f, targetName = "Hero", angleDeg = 35f),
            PixarFilmDirector.ShotSpec(name = "Medium", frames = 48, lensMm = 50f, targetName = "Hero", angleDeg = -20f, dolly = 0.85f),
            PixarFilmDirector.ShotSpec(name = "CloseUp", frames = 24, lensMm = 85f, rollDeg = 8f, targetName = "Hero", blendFrames = 6)
        )
        val res = PixarFilmDirector.bakeShotList(shots, nodes, keys, cuts, fps = 24, startFrame = 0, clearExisting = true)
        assertTrue(res.ok)
        assertEquals(3, res.cutsAdded)
        assertEquals(0, res.startFrame)
        assertEquals(107, res.endFrame)

        val cams = nodes.filter { it.nodeType == NodeType.CAMERA }
        assertEquals(3, cams.size)
        assertTrue("Shot 1 must be active", cams[0].camera?.isActive == true)
        assertFalse("Shot 2 must be inactive", cams[1].camera?.isActive == true)
        assertFalse("Shot 3 must be inactive", cams[2].camera?.isActive == true)
        assertEquals(8f, cams[2].camera?.dutchRollDeg ?: 0f, 1e-3f)

        assertEquals(3, cuts.size)
        assertEquals(0, cuts[0].frame)
        assertEquals(36, cuts[1].frame)
        assertEquals(84, cuts[2].frame)
        assertEquals(6, cuts[2].blendFrames)

        val fov24 = PixarFilmDirector.lensMmToVerticalFovDeg(24f)
        val fov50 = PixarFilmDirector.lensMmToVerticalFovDeg(50f)
        val fov85 = PixarFilmDirector.lensMmToVerticalFovDeg(85f)
        assertTrue("24mm ($fov24) > 50mm ($fov50) > 85mm ($fov85)", fov24 > fov50 && fov50 > fov85)

        val script = """
            import dpy
            h = dpy.box(1.0, 1.0, 1.0, name='Subject')
            dpy.shot_list([
                {'name': 'Wide', 'target': h, 'lens_mm': 24, 'frames': 36},
                {'name': 'Med', 'target': h, 'lens_mm': 50, 'frames': 48},
                {'name': 'CU', 'target': h, 'lens_mm': 85, 'roll_deg': 8, 'frames': 24}
            ], fps=24)
        """.trimIndent()
        val sRes = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${sRes.error}", sRes.ok)
        assertTrue("Expected SHOT_LIST[OK]: ${sRes.logs}", sRes.logs.any { it.contains("SHOT_LIST[OK]") })
        assertEquals(3, sRes.scene.timeline.cameraCuts.size)
        assertTrue("totalFrames must extend to >= 108 (got ${sRes.scene.timeline.totalFrames})", sRes.scene.timeline.totalFrames >= 108)
    }

    @Test
    fun testSquashStretchVolumePreservationAndGroundLock() {
        val node = meshNode("Bouncer", pos = Vec3(0f, 0.5f, 0f), size = 1.0f)
        val keys = mutableListOf<Keyframe>()
        val res = PixarFilmDirector.bakeSquashStretch(
            node = node,
            keyframes = keys,
            seconds = 1.0f,
            squash = 0.72f,
            stretch = 1.32f,
            anticipation = 0.18f,
            cycles = 2,
            fps = 24,
            groundLock = true
        )
        assertTrue(res.ok)
        val scaleKeys = keys.filter { it.targetNodeId == node.id && it.property == KeyframeProperty.SCALE }
        val posKeys = keys.filter { it.targetNodeId == node.id && it.property == KeyframeProperty.POSITION }
        assertTrue("Expected multiple scale keys", scaleKeys.size >= 8)
        assertEquals(scaleKeys.size, posKeys.size)
        for (k in scaleKeys) {
            val vol = k.vec3Value.x * k.vec3Value.y * k.vec3Value.z
            assertEquals("Volume must stay 1.0 at frame ${k.frame}", 1.0f, vol, 1e-3f)
        }
        assertTrue("Ground lock must shift POSITION.y during deformation", posKeys.any { abs(it.vec3Value.y - 0.5f) > 0.05f })

        val script = """
            import dpy
            a = dpy.box(1.0, 1.0, 1.0, name='PipeSq', pos=(0.0, 0.5, 0.0)) | dpy.squash_stretch(seconds=1.0, squash=0.75, stretch=1.28)
            b = dpy.box(1.0, 1.0, 1.0, name='FuncSq', pos=(2.0, 0.5, 0.0))
            dpy.squash_stretch(b, seconds=1.0, ground_lock=True)
        """.trimIndent()
        val sRes = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${sRes.error}", sRes.ok)
        assertTrue("Expected PipeSq log", sRes.logs.any { it.contains("SQUASH_STRETCH[OK][PipeSq]") })
        assertTrue("Expected FuncSq log", sRes.logs.any { it.contains("SQUASH_STRETCH[OK][FuncSq]") })
    }

    @Test
    fun testAnimateArcAnticipationPeakAndOvershoot() {
        val node = meshNode("Hopper", pos = Vec3(0f, 0.5f, 0f), size = 0.8f)
        val keys = mutableListOf<Keyframe>()
        val endPos = Vec3(3.0f, 0.5f, 0.0f)
        val res = PixarFilmDirector.bakeAnimateArc(
            node = node,
            keyframes = keys,
            to = endPos,
            delta = null,
            seconds = 1.5f,
            arcHeight = 1.6f,
            anticipation = 0.15f,
            overshoot = 0.12f,
            bankDeg = 12f,
            autoSquash = true,
            fps = 24
        )
        assertTrue(res.ok)
        val posKeys = keys.filter { it.targetNodeId == node.id && it.property == KeyframeProperty.POSITION }.sortedBy { it.frame }
        val scaleKeys = keys.filter { it.targetNodeId == node.id && it.property == KeyframeProperty.SCALE }
        assertTrue("Expected >= 10 arc position keys", posKeys.size >= 10)
        assertTrue("Anticipation must pull back in -X (minX=${posKeys.minOf { it.vec3Value.x }})", posKeys.minOf { it.vec3Value.x } < -0.05f)
        val peakY = posKeys.maxOf { it.vec3Value.y }
        assertTrue("Parabolic peak ($peakY) must reach >= ${0.5f + 1.6f * 0.7f}", peakY >= 0.5f + 1.6f * 0.7f)
        assertEquals(endPos.x, posKeys.last().vec3Value.x, 1e-3f)
        assertEquals(endPos.y, posKeys.last().vec3Value.y, 1e-3f)
        assertTrue("Overshoot must pass x=3.0 (maxX=${posKeys.maxOf { it.vec3Value.x }})", posKeys.maxOf { it.vec3Value.x } > 3.1f)
        for (sk in scaleKeys) {
            val vol = sk.vec3Value.x * sk.vec3Value.y * sk.vec3Value.z
            assertEquals("Auto-squash volume must stay 1.0", 1.0f, vol, 1e-3f)
        }

        val script = """
            import dpy
            a = dpy.sphere(0.4, 16, name='ArcPipe') | dpy.animate_arc(delta=(2.0, 0.0, 0.0), arc_height=1.2)
            b = dpy.sphere(0.4, 16, name='ArcFunc')
            dpy.animate_arc(b, to=(0.0, 0.0, 2.5), seconds=1.2, arc_height=1.0)
        """.trimIndent()
        val sRes = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${sRes.error}", sRes.ok)
        assertTrue(sRes.logs.any { it.contains("ANIMATE_ARC[OK][ArcPipe]") })
        assertTrue(sRes.logs.any { it.contains("ANIMATE_ARC[OK][ArcFunc]") })
    }

    @Test
    fun testLivingIdleDeterministicOrganicMotion() {
        val node = meshNode("Character", pos = Vec3(0f, 1.0f, 0f))
        val keysA = mutableListOf<Keyframe>()
        val keysB = mutableListOf<Keyframe>()
        val resA = PixarFilmDirector.bakeLivingIdle(node, keysA, seconds = 3.0f, breathAmp = 0.04f, swayDeg = 3.5f, cycleSec = 2.4f, seed = 42, fps = 24)
        val resB = PixarFilmDirector.bakeLivingIdle(node, keysB, seconds = 3.0f, breathAmp = 0.04f, swayDeg = 3.5f, cycleSec = 2.4f, seed = 42, fps = 24)
        assertTrue(resA.ok && resB.ok)
        assertEquals(keysA.size, keysB.size)

        val scaleA = keysA.filter { it.property == KeyframeProperty.SCALE }.sortedBy { it.frame }
        val scaleB = keysB.filter { it.property == KeyframeProperty.SCALE }.sortedBy { it.frame }
        val rotA = keysA.filter { it.property == KeyframeProperty.ROTATION }.sortedBy { it.frame }
        assertTrue("Breathing scale must vary", scaleA.maxOf { it.vec3Value.y } - scaleA.minOf { it.vec3Value.y } > 0.02f)
        assertTrue("Sway rotation must vary", rotA.maxOf { it.vec3Value.y } - rotA.minOf { it.vec3Value.y } > 1.0f)
        for (i in scaleA.indices) {
            assertEquals("Seed must be deterministic", scaleA[i].vec3Value.y, scaleB[i].vec3Value.y, 1e-6f)
            val vol = scaleA[i].vec3Value.x * scaleA[i].vec3Value.y * scaleA[i].vec3Value.z
            assertEquals("Breathing must preserve volume", 1.0f, vol, 1e-3f)
        }
        for (rk in rotA) {
            assertTrue("Sway Y bounded", abs(rk.vec3Value.y) <= 3.55f)
        }

        val script = """
            import dpy
            a = dpy.box(0.6, 1.4, 0.4, name='IdlePipe') | dpy.living_idle(seconds=2.0, seed=5)
            b = dpy.box(0.6, 1.4, 0.4, name='IdleFunc')
            dpy.living_idle(b, seconds=2.0, breath_amp=0.03, sway_deg=2.0, seed=5)
        """.trimIndent()
        val sRes = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Script failed: ${sRes.error}", sRes.ok)
        assertTrue(sRes.logs.any { it.contains("LIVING_IDLE[OK][IdlePipe]") })
        assertTrue(sRes.logs.any { it.contains("LIVING_IDLE[OK][IdleFunc]") })
    }

    @Test
    fun testExtremeInputsAndMissingNodeClamping() {
        val nodes = mutableListOf(meshNode("ClampBox"))
        val keys = mutableListOf<Keyframe>()
        val cuts = mutableListOf<CameraCutMarker>()

        val emptyShots = PixarFilmDirector.bakeShotList(emptyList(), nodes, keys, cuts)
        assertFalse("Empty shot list must return ok=false", emptyShots.ok)

        val sq = PixarFilmDirector.bakeSquashStretch(nodes[0], keys, seconds = Float.NaN, squash = -5f, stretch = 99f, anticipation = 9f, cycles = 999, fps = 999)
        assertTrue(sq.ok && sq.endFrame <= 480)
        val arc = PixarFilmDirector.bakeAnimateArc(nodes[0], keys, to = Vec3(Float.POSITIVE_INFINITY, 0f, 0f), seconds = -1f, arcHeight = 999f, bankDeg = 999f, fps = 1)
        assertTrue(arc.ok)
        val idle = PixarFilmDirector.bakeLivingIdle(nodes[0], keys, seconds = 999f, breathAmp = 50f, swayDeg = 999f, cycleSec = 0f, fps = 999)
        assertTrue(idle.ok)
        for (k in keys) {
            assertTrue("All clamped keyframes must be finite", k.vec3Value.x.isFinite() && k.vec3Value.y.isFinite() && k.vec3Value.z.isFinite())
        }

        val missingScript = """
            import dpy
            dpy.squash_stretch('DoesNotExist')
            dpy.animate_arc('DoesNotExist', delta=(1, 0, 0))
            dpy.living_idle('DoesNotExist')
        """.trimIndent()
        val mRes = DraftRigScriptEngine.runScript(SceneDocument(), missingScript)
        assertTrue("Missing nodes should fail gracefully without throwing: ${mRes.error}", mRes.ok)
        assertTrue(mRes.logs.any { it.contains("SQUASH_STRETCH[FAIL]") })
        assertTrue(mRes.logs.any { it.contains("ANIMATE_ARC[FAIL]") })
        assertTrue(mRes.logs.any { it.contains("LIVING_IDLE[FAIL]") })
    }

    @Test
    fun testCheckpointRollbackRevertsPixarDirector() {
        val script = """
            import dpy
            hero = dpy.box(1.0, 1.0, 1.0, name='Actor', pos=(0.0, 0.5, 0.0))
            dpy.checkpoint('before_p12a')
            hero | dpy.squash_stretch(seconds=1.0)
            hero | dpy.animate_arc(delta=(2.5, 0.0, 0.0), seconds=1.5)
            dpy.shot_list([
                {'name': 'CutA', 'target': hero, 'lens_mm': 28, 'frames': 40},
                {'name': 'CutB', 'target': hero, 'lens_mm': 70, 'frames': 40}
            ], fps=24)
            dpy.rollback('before_p12a')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Rollback failed: ${res.error}", res.ok)
        assertTrue("Rollback must clear shot_list cameras", res.scene.nodes.none { it.nodeType == NodeType.CAMERA })
        assertTrue("Rollback must clear cameraCuts", res.scene.timeline.cameraCuts.isEmpty())
        assertTrue("Rollback must clear keyframes", res.scene.timeline.keyframes.isEmpty())
    }

    @Test
    fun testEndToEndPixarMiniFilmPipeline() {
        val script = """
            import dpy
            hero = dpy.sphere(0.4, 16, name='Star') | dpy.subdiv_crease(levels=1, crease=0.6) | dpy.align('y', dpy.MIN, 0.0)
            hero | dpy.living_idle(seconds=2.0, seed=7) | dpy.animate_arc(delta=(2.2, 0.0, 0.0), seconds=1.6, arc_height=1.4)
            dpy.studio_lighting('three_point')
            dpy.shot_list([
                {'name': 'Wide', 'target': hero, 'lens_mm': 24, 'frames': 24},
                {'name': 'CU', 'target': hero, 'lens_mm': 85, 'roll_deg': 5, 'frames': 24}
            ], fps=24)
            dpy.render_pathtrace(width=64, height=48, samples=1, bounces=2)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("End-to-end mini-film failed: ${res.error}", res.ok)
        assertTrue(res.logs.any { it.contains("LIVING_IDLE[OK][Star]") })
        assertTrue(res.logs.any { it.contains("ANIMATE_ARC[OK][Star]") })
        assertTrue(res.logs.any { it.contains("SHOT_LIST[OK]") })
        assertTrue(res.logs.any { it.contains("PATHTRACE_RENDER[OK]") })
        assertNotNull(res.scene.nodes.firstOrNull { it.name == "Star" })
        assertEquals(2, res.scene.timeline.cameraCuts.size)
    }

    @Test
    fun testStaticGuardrailsPhase12A() {
        assertEquals("dpy API registry must stay at 285", 285, DpyApiRegistry.allCommands.size)
        val root = projectRoot()
        val cppJni = File(root, "app/src/main/cpp/pocketpy_jni.cpp").readText()
        val coreText = File(root, "app/src/main/java/com/example/engine/scripting/DraftRigAiKnowledgeCore.kt").readText()
        val skillsText = File(root, "app/src/main/java/com/example/engine/io/ModularSubSkillsBuilder.kt").readText()
        val dirText = File(root, "app/src/main/java/com/example/engine/animation/PixarFilmDirector.kt").readText()

        assertEquals("Must preserve exactly 285 py_bind calls", 285, Regex("""\bpy_bind\(""").findAll(cppJni).count())
        for (fn in listOf("def shot_list(", "def squash_stretch(", "def animate_arc(", "def living_idle(")) {
            assertTrue("pocketpy_jni.cpp missing $fn", cppJni.contains(fn))
        }

        val subSkills = ModularSubSkillsBuilder.buildAll()
        assertEquals("Sub-skills count must stay at 11", 11, subSkills.size)
        assertTrue(
            "Knowledge Core must contain <PIXAR_FILM_DIRECTOR_AND_12_PRINCIPLES>",
            DraftRigAiKnowledgeCore.buildKnowledgeCore().contains("<PIXAR_FILM_DIRECTOR_AND_12_PRINCIPLES>")
        )
        assertTrue(
            "draftrig-animation-camera must mention shot_list and living_idle",
            subSkills.any {
                it.zipPath.contains("draftrig-animation-camera") &&
                    it.markdown.contains("shot_list") &&
                    it.markdown.contains("squash_stretch") &&
                    it.markdown.contains("animate_arc") &&
                    it.markdown.contains("living_idle")
            }
        )

        val bannedBrands = listOf("blender", "pixar", "disney", "dreamworks", "ghibli", "maya", "houdini", "zbrush")
        val scan = (coreText + "\n" + skillsText + "\n" + dirText).lowercase()
        val hits = bannedBrands.filter { Regex("""\b$it\b""").containsMatchIn(scan) }
        assertTrue("Unexpected standalone brand hits found: $hits", hits.isEmpty())
    }
}
