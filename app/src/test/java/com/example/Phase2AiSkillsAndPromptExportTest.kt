package com.example

import com.example.engine.model.EasingCurve
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.io.SkillPackageExporter
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.ProjectTelemetryBuilder
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Phase 2 AI Skills, 4 New High-Level `dpy` APIs (231 -> 273), Unlimited Full Prompts,
 * and SAF `.md`/`.txt` Download + Safe Clipboard verification suite.
 */
@RunWith(RobolectricTestRunner::class)
class Phase2AiSkillsAndPromptExportTest {

    private val phase2Ops = setOf(
        "audit_scene",
        "animate_prop_loop",
        "setup_turntable",
        "prepare_game_ready"
    )

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("../..", relativePath)
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not resolve project file: $relativePath from cwd=${File(".").absolutePath}")
    }

    @Test
    fun test1_fourWaySync235AndPocketPyLimits() {
        assertEquals(273, DpyApiRegistry.allCommands.size)
        assertEquals(273, DpyApiRegistry.allOps.size)
        assertEquals(273, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)
        assertTrue("Registry must contain all 4 Phase 2 ops", DpyApiRegistry.allOps.containsAll(phase2Ops))

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 273 ops", 273, matches.size)

        val boundOps = mutableSetOf<String>()
        var maxSigLen = 0
        for (m in matches) {
            val sig = m.groupValues[1]
            if (sig.length > maxSigLen) maxSigLen = sig.length
            assertTrue("PocketPy sig <= 244 chars ($sig len=${sig.length})", sig.length <= 244)
            assertFalse("No mutable [] default in $sig", sig.contains("=[]"))
            assertFalse("No mutable {} default in $sig", sig.contains("={}"))
            val opName = sig.substringBefore("(").trim()
            assertTrue("Duplicate C++ py_bind op: $opName", boundOps.add(opName))
        }
        println("MAX_PY_BIND_SIG_LEN=$maxSigLen")
        assertEquals(DpyApiRegistry.allOps, boundOps)

        for (op in phase2Ops) {
            assertTrue("kCommonOps must include $op", cppText.contains("\"$op\""))
        }

        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in phase2Ops) {
            assertTrue("NativePythonBridge must dispatch '$op'", bridgeText.contains("\"$op\" ->"))
        }
    }

    @Test
    fun test2_auditSceneReportsFloatingOverlapsTrisAndLightOverflow() {
        val script = """
            import dpy
            dpy.setup_stage(sky='NIGHT_MOON', key_light_color='#FFFFFF', key_light_intensity=1.0, clear=True)
            dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(24.0, 1.0, 24.0), color='#1E293B')
            dpy.add_part(name='Grounded_Box', kind='cube', pos=(-4.0, 0.5, 0.0), size=(1.0, 1.0, 1.0), color='#94A3B8')
            dpy.add_part(name='Float_Box', kind='cube', pos=(4.0, 2.5, 0.0), size=(1.0, 1.0, 1.0), color='#38BDF8')
            dpy.add_part(name='Cloud_01', kind='sphere', pos=(0.0, 5.5, -5.0), size=(2.0, 1.0, 2.0), color='#F8FAFC')
            dpy.add_part(name='Clash_A', kind='cube', pos=(0.0, 0.5, 0.0), size=(1.5, 1.0, 1.5), color='#EF4444')
            dpy.add_part(name='Clash_B', kind='cube', pos=(0.4, 0.5, 0.2), size=(1.5, 1.0, 1.5), color='#F59E0B')
            for i in range(8):
                dpy.add_light(kind='POINT', name='Extra_Light_' + str(i), x=float(i - 4), y=3.0, z=-2.0, color='#FDE68A', intensity=0.5, radius=5.0)
            dpy.audit_scene(ground_tol=0.05, max_lights=8)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("audit_scene script failed: ${res.error}", res.ok)

        val jsonLog = res.logs.lastOrNull { it.trimStart().startsWith("{\"meshes\":") }
        assertNotNull("Expected compact audit JSON log in ${res.logs}", jsonLog)
        val json = JSONObject(jsonLog!!)

        val expectedMeshes = res.scene.nodes.count { it.visible && it.nodeType == NodeType.MESH && it.mesh != null }
        val expectedTris = res.scene.nodes.filter { it.visible && it.nodeType == NodeType.MESH && it.mesh != null }.sumOf { it.mesh!!.triangleCount }
        assertEquals(expectedMeshes, json.getInt("meshes"))
        assertEquals(expectedTris, json.getInt("tris"))
        assertEquals(9, json.getInt("lights"))
        assertTrue("9 lights > 8 max_lights must flag light_overflow=true", json.getBoolean("light_overflow"))

        val floatingArr = json.getJSONArray("floating")
        val floating = (0 until floatingArr.length()).map { floatingArr.getString(it) }
        assertTrue("Float_Box must be reported as floating ($floating)", "Float_Box" in floating)
        assertFalse("Grounded_Box must not be floating ($floating)", "Grounded_Box" in floating)
        assertFalse("Ground plane must be skipped from floating ($floating)", "Ground" in floating)
        assertFalse("Cloud_01 must NOT be flagged in floating ($floating)", "Cloud_01" in floating)

        val elevatedArr = json.getJSONArray("elevated")
        val elevated = (0 until elevatedArr.length()).map { elevatedArr.getString(it) }
        assertTrue("Cloud_01 must be classified under elevated ($elevated)", "Cloud_01" in elevated)

        val overlapsArr = json.getJSONArray("overlaps")
        val overlaps = (0 until overlapsArr.length()).map { overlapsArr.getString(it) }
        assertTrue(
            "Clash_A <-> Clash_B must be reported in overlaps ($overlaps)",
            overlaps.any { it.contains("Clash_A") && it.contains("Clash_B") }
        )
    }

    @Test
    fun test3_animatePropLoopAllFourModes() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Spinner', kind='cube', pos=(0.0, 1.0, 0.0), size=(1.0, 1.0, 1.0), color='#38BDF8')
            dpy.add_part(name='Bobber', kind='sphere', pos=(2.0, 1.5, 0.0), size=(0.8, 0.8, 0.8), color='#F472B6')
            dpy.add_part(name='Swayer', kind='cube', pos=(-2.0, 1.0, 0.0), size=(0.5, 1.5, 0.5), color='#34D399')
            dpy.add_part(name='Pulser', kind='icosphere', pos=(0.0, 1.0, -3.0), size=(1.0, 1.0, 1.0), color='#FBBF24')
            dpy.animate_prop_loop(name='Spinner', mode='spin', axis='y', start_frame=0, end_frame=120, cycles=2.0, speed=1.0)
            dpy.animate_prop_loop(name='Bobber', mode='bob', amplitude=0.5, start_frame=0, end_frame=120, cycles=2.0)
            dpy.animate_prop_loop(name='Swayer', mode='sway', axis='z', amplitude=15.0, start_frame=0, end_frame=120, cycles=2.0)
            dpy.animate_prop_loop(name='Pulser', mode='pulse', amplitude=0.25, start_frame=0, end_frame=120, cycles=2.0)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("animate_prop_loop failed: ${res.error}", res.ok)

        val spinner = res.scene.nodes.first { it.name == "Spinner" }
        val spinKfs = res.scene.timeline.keyframes.filter { it.targetNodeId == spinner.id && it.property == KeyframeProperty.ROTATION }.sortedBy { it.frame }
        assertTrue("Spin must emit >= 5 keyframes", spinKfs.size >= 5)
        assertEquals(0f, spinKfs.first().vec3Value.y, 1e-2f)
        assertEquals(720f, spinKfs.last().vec3Value.y, 1e-2f)
        assertTrue(spinKfs.all { it.easing == EasingCurve.LINEAR })

        val bobber = res.scene.nodes.first { it.name == "Bobber" }
        val bobKfs = res.scene.timeline.keyframes.filter { it.targetNodeId == bobber.id && it.property == KeyframeProperty.POSITION }
        assertTrue("Bob must emit >= 9 keyframes", bobKfs.size >= 9)
        val maxBobY = bobKfs.maxOf { it.vec3Value.y }
        val minBobY = bobKfs.minOf { it.vec3Value.y }
        assertTrue("Bob Y range should span ~1.5 +/- 0.5 ($minBobY..$maxBobY)", maxBobY > 1.9f && minBobY < 1.1f)
        assertTrue(bobKfs.all { it.easing == EasingCurve.EASE_IN_OUT })

        val swayer = res.scene.nodes.first { it.name == "Swayer" }
        val swayKfs = res.scene.timeline.keyframes.filter { it.targetNodeId == swayer.id && it.property == KeyframeProperty.ROTATION }
        assertTrue("Sway must emit >= 9 keyframes", swayKfs.size >= 9)
        assertTrue("Sway Z must swing +/-15 deg", swayKfs.maxOf { it.vec3Value.z } > 12f && swayKfs.minOf { it.vec3Value.z } < -12f)

        val pulser = res.scene.nodes.first { it.name == "Pulser" }
        val pulseKfs = res.scene.timeline.keyframes.filter { it.targetNodeId == pulser.id && it.property == KeyframeProperty.SCALE }
        assertTrue("Pulse must emit >= 9 keyframes", pulseKfs.size >= 9)
        assertTrue("Pulse must breathe above and below 1.0", pulseKfs.maxOf { it.vec3Value.x } > 1.2f && pulseKfs.minOf { it.vec3Value.x } < 0.8f)
    }

    @Test
    fun test4_setupTurntableCreates13LinearOrbitKeyframes() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_camera_move(name='Main_Cam', start_pos=(0.0, 2.0, 8.0), end_pos=(0.0, 2.0, 7.0), target='', start_frame=0, end_frame=60, fov=45.0, make_active=True)
            dpy.add_part(name='Hero', kind='cube', pos=(2.0, 1.0, -1.0), size=(1.0, 2.0, 1.0), color='#38BDF8')
            dpy.setup_turntable(name='Hero_Orbit', target='Hero', radius=5.0, height=2.0, start_frame=0, end_frame=120, fov=44.0, make_active=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("setup_turntable failed: ${res.error}", res.ok)

        val mainCam = res.scene.nodes.firstOrNull { it.name == "Main_Cam" }
        assertNotNull("Existing Main_Cam must be preserved non-destructively", mainCam)
        assertFalse("Main_Cam should no longer be active after Hero_Orbit takes over", mainCam!!.camera?.isActive == true)

        val hero = res.scene.nodes.first { it.name == "Hero" }
        val cam = res.scene.nodes.firstOrNull { it.name == "Hero_Orbit" }
        assertNotNull("Hero_Orbit camera must exist", cam)
        assertEquals(NodeType.CAMERA, cam!!.nodeType)
        assertTrue("Hero_Orbit must be active camera", cam.camera?.isActive == true)
        assertEquals(44f, cam.camera?.fov ?: 0f, 1e-3f)

        val posKfs = res.scene.timeline.keyframes.filter {
            it.targetNodeId == cam.id && it.property == KeyframeProperty.POSITION
        }.sortedBy { it.frame }
        assertEquals("Turntable must create exactly 13 position keyframes", 13, posKfs.size)
        assertEquals(0, posKfs.first().frame)
        assertEquals(120, posKfs.last().frame)

        val heroCenter = Vec3(hero.transform.position.x, hero.transform.position.y, hero.transform.position.z)
        for (kf in posKfs) {
            assertEquals(EasingCurve.LINEAR, kf.easing)
            val dx = kf.vec3Value.x - heroCenter.x
            val dz = kf.vec3Value.z - heroCenter.z
            val horizRadius = sqrt(dx * dx + dz * dz)
            assertEquals("Orbit radius must be ~5.0m", 5.0f, horizRadius, 0.05f)
            assertEquals("Orbit height must be center.y + 2.0m", heroCenter.y + 2.0f, kf.vec3Value.y, 0.05f)
        }
    }

    @Test
    fun test5_prepareGameReadyDecimatesUvsAndGroundsToHeight() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='HiSphere', kind='sphere', pos=(0.0, 3.0, 0.0), size=(1.5, 1.5, 1.5), color='#94A3B8')
            dpy.subdivide_smooth(object_name='HiSphere', levels=1)
            dpy.prepare_game_ready(name='HiSphere', target_tris=400, uv_res=512, target_height=2.0)
        """.trimIndent()
        val base = SceneDocument()
        val spawnOnly = DraftRigScriptEngine.runScript(
            base,
            "import dpy\ndpy.setup_stage(clear=True)\ndpy.add_part(name='HiSphere', kind='sphere', pos=(0.0, 3.0, 0.0), size=(1.5, 1.5, 1.5), color='#94A3B8')\ndpy.subdivide_smooth(object_name='HiSphere', levels=1)"
        )
        val beforeTris = spawnOnly.scene.nodes.first { it.name == "HiSphere" }.mesh!!.triangleCount

        val res = DraftRigScriptEngine.runScript(base, script)
        assertTrue("prepare_game_ready failed: ${res.error}", res.ok)

        val optimized = res.scene.nodes.first { it.name == "HiSphere" }
        val mesh = optimized.mesh!!
        assertTrue("Triangle count should be reduced ($beforeTris -> ${mesh.triangleCount})", mesh.triangleCount < beforeTris)
        assertTrue("UV array must be populated", mesh.uvs.size >= mesh.vertexCount * 2)
        assertNotNull("UV pack stats should be recorded", optimized.uvPackStats)
        assertEquals(512, optimized.uvPackStats?.resolution)

        val bounds = ProjectTelemetryBuilder.computeNodeWorldBounds(optimized)
        val height = bounds.max.y - bounds.min.y
        assertEquals("Height should be scaled cleanly to ~2.0m", 2.0f, height, 0.08f)
        assertTrue("Bottom minY should be grounded near 0.0 (got ${bounds.min.y})", abs(bounds.min.y) < 0.05f)
    }

    @Test
    fun test6_selfCorrectingDpyHints() {
        assertEquals("add_primitive", DraftRigScriptEngine.suggestClosestDpyCommand("add_box"))
        assertEquals("add_primitive", DraftRigScriptEngine.suggestClosestDpyCommand("add_cube"))
        assertEquals("add_primitive", DraftRigScriptEngine.suggestClosestDpyCommand("add_primitve"))
        assertEquals("set_material", DraftRigScriptEngine.suggestClosestDpyCommand("set_color"))
        assertEquals("add_light", DraftRigScriptEngine.suggestClosestDpyCommand("add_point_light"))
        assertEquals("setup_turntable", DraftRigScriptEngine.suggestClosestDpyCommand("orbit_camera"))

        // Verify every suggested alias actually exists in DpyApiRegistry
        listOf("add_box", "add_ball", "add_plane", "set_color", "delete_all", "add_point_light", "orbit_camera").forEach { bad ->
            val suggestion = DraftRigScriptEngine.suggestClosestDpyCommand(bad)
            assertNotNull("Expected suggestion for '$bad'", suggestion)
            assertTrue(
                "Suggested command '$suggestion' for '$bad' must exist in DpyApiRegistry",
                suggestion in DpyApiRegistry.allOps
            )
        }

        val badScript = "import dpy\ndpy.add_box(name='Oops')\n"
        val res = DraftRigScriptEngine.runScript(SceneDocument(), badScript)
        assertFalse("Unknown dpy.add_box() must fail", res.ok)
        assertTrue(
            "Error must include self-correcting suggestion, got: ${res.error}",
            res.error.contains("Did you mean dpy.add_primitive()?")
        )
    }

    @Test
    fun test7_unlimitedPromptsCommonMistakesAndEightSubSkillsZip() {
        val scene = SceneDocument(
            projectName = "Showcase Scene",
            nodes = listOf(
                SceneNode(
                    id = "hero_1",
                    name = "Hero_Crystal",
                    nodeType = NodeType.MESH,
                    transform = Transform3D(position = Vec3(0f, 1.6f, 0f))
                )
            )
        )
        val newPrompt = ProjectTelemetryBuilder.buildNewProjectPrompt()
        val editPrompt = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(scene, "hero_1", TransformTool.MOVE)
        val charPrompt = ProjectTelemetryBuilder.buildCharacterBuilderPrompt(scene, "hero_1")

        val all = listOf(
            "NEW_PROJECT" to newPrompt,
            "EXISTING_PROJECT" to editPrompt,
            "CHARACTER_BUILDER" to charPrompt
        )
        for ((mode, prompt) in all) {
            val bytes = prompt.toByteArray(Charsets.UTF_8).size
            println("FULL_PROMPT_BYTES[$mode]=$bytes")
            assertTrue("$mode must be non-empty", prompt.isNotBlank())
            assertFalse("$mode must NOT be truncated", prompt.contains("[Truncated safely"))
            assertTrue("$mode must include 5-Step Agent Pipeline", prompt.contains("5-STEP AGENT PIPELINE"))
            assertTrue("$mode must include Common Mistakes table", prompt.contains("Common Mistakes"))
            for (op in phase2Ops) {
                assertTrue("$mode must document dpy.$op(", prompt.contains("dpy.$op("))
            }
        }

        val expectedSubSkills = listOf(
            "skills/draftrig-stage-lighting/SKILL.md",
            "skills/draftrig-modeling-recipes/SKILL.md",
            "skills/draftrig-character-rigging/SKILL.md",
            "skills/draftrig-animation-camera/SKILL.md",
            "skills/draftrig-materials-uv/SKILL.md",
            "skills/draftrig-physics-vfx/SKILL.md",
            "skills/draftrig-optimization-qa/SKILL.md",
            "skills/draftrig-scene-edit/SKILL.md"
        )
        val tmpZip = File.createTempFile("draftrig_phase2_skill_test", ".zip")
        try {
            SkillPackageExporter.buildSkillZipToFile(
                outFile = tmpZip,
                scene = scene,
                mode = AiPromptMode.NEW_PROJECT,
                includeScreenshots = false
            )
            ZipFile(tmpZip).use { zf ->
                assertNotNull("Root SKILL.md must exist in ZIP", zf.getEntry("SKILL.md"))
                for (path in expectedSubSkills) {
                    val entry = zf.getEntry(path)
                    assertNotNull("Missing modular sub-skill in ZIP: $path", entry)
                    val content = zf.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                    assertTrue("$path must start with YAML frontmatter", content.startsWith("---\n"))
                    assertTrue("$path must contain name: field", content.contains("\nname: "))
                    assertTrue("$path must contain Use when description", content.contains("description: \"Use when "))
                    assertTrue("$path must contain Quick Start section", content.contains("## Quick Start"))
                    assertTrue("$path must contain Common Mistakes section", content.contains("## Common Mistakes"))
                }
            }
        } finally {
            tmpZip.delete()
        }
    }
}
