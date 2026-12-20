package com.example

import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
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
 * Phase 3 Ultimate 1-Line Recipes test suite:
 * - 4-Way Python `dpy` Sync (235 -> 244 APIs, py_bind <= 244 chars, 0 mutable defaults)
 * - 3 Upgraded recipes: add_part(ground=True), audit_scene(auto_fix_floating=True), add_styled_row(jitter/scale_var/rot_var)
 * - 9 New recipes: place_relative, frame_camera, add_radial_ring, add_lighting_rig,
 *   add_arch_or_frame, add_scatter_zone, add_building_block, add_street_segment, add_storyboard_shots
 * - 8 Modular Sub-Skills packaged inside exported Skill `.zip`
 */
@RunWith(RobolectricTestRunner::class)
class Phase3UltimateRecipesTest {

    private val phase3NewOps = setOf(
        "place_relative",
        "frame_camera",
        "add_radial_ring",
        "add_lighting_rig",
        "add_arch_or_frame",
        "add_scatter_zone",
        "add_building_block",
        "add_street_segment",
        "add_storyboard_shots"
    )

    private val phase3UpgradedOps = setOf(
        "add_part",
        "audit_scene",
        "add_styled_row"
    )

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath), File("../..", relativePath))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not resolve project file: $relativePath from cwd=${File(".").absolutePath}")
    }

    @Test
    fun test1_fourWaySync244AndPocketPyLimits() {
        assertEquals(261, DpyApiRegistry.allCommands.size)
        assertEquals(261, DpyApiRegistry.allOps.size)
        assertEquals(261, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)
        assertTrue(DpyApiRegistry.allOps.containsAll(phase3NewOps))
        assertTrue(DpyApiRegistry.allOps.containsAll(phase3UpgradedOps))

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 261 ops", 261, matches.size)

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
        println("PHASE3_MAX_PY_BIND_SIG_LEN=$maxSigLen")
        assertEquals(DpyApiRegistry.allOps, boundOps)

        for (op in phase3NewOps + phase3UpgradedOps) {
            assertTrue("kCommonOps must include $op", cppText.contains("\"$op\""))
        }

        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in phase3NewOps + phase3UpgradedOps) {
            assertTrue("NativePythonBridge must dispatch '$op'", bridgeText.contains("\"$op\" ->"))
        }
    }

    @Test
    fun test2_upgradedThreeHelpers() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Ground', kind='plane', pos=(0.0, 0.0, 0.0), size=(30.0, 1.0, 30.0), color='#334155')
            dpy.add_part(name='Flush_Box', kind='cube', pos=(-3.0, 0.0, 0.0), size=(1.0, 2.4, 1.0), color='#38BDF8', ground=True)
            dpy.add_part(name='Box_Float', kind='cube', pos=(3.0, 4.0, 0.0), size=(1.0, 1.0, 1.0), color='#EF4444')
            dpy.add_part(name='Cloud_01', kind='sphere', pos=(0.0, 6.0, -4.0), size=(2.0, 1.0, 2.0), color='#F8FAFC')
            dpy.add_styled_row(prefix='Fence', count=5, start=(-4.0, 0.5, -3.0), step=(2.0, 0.0, 0.0), kind='cube', size=(0.5, 1.0, 0.5), jitter=0.5, scale_var=0.2, rot_var=25.0, seed=7)
            dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Upgraded helpers failed: ${res.error}", res.ok)

        val flushBox = res.scene.nodes.first { it.name == "Flush_Box" }
        assertEquals(0f, ProjectTelemetryBuilder.computeNodeWorldBounds(flushBox).min.y, 0.01f)

        val boxFloat = res.scene.nodes.first { it.name == "Box_Float" }
        assertEquals("auto_fix_floating=True must snap Box_Float to Y=0", 0f, ProjectTelemetryBuilder.computeNodeWorldBounds(boxFloat).min.y, 0.01f)

        val jsonLog = res.logs.lastOrNull { it.trimStart().startsWith("{\"meshes\":") }
        assertNotNull("Expected audit JSON log", jsonLog)
        val json = JSONObject(jsonLog!!)
        val elevated = (0 until json.getJSONArray("elevated").length()).map { json.getJSONArray("elevated").getString(it) }
        val floating = (0 until json.getJSONArray("floating").length()).map { json.getJSONArray("floating").getString(it) }
        assertTrue("Cloud_01 must be in elevated ($elevated)", "Cloud_01" in elevated)
        assertFalse("Cloud_01 must NOT be in floating ($floating)", "Cloud_01" in floating)
        assertEquals("auto_fixed must equal 1", 1, json.getInt("auto_fixed"))

        val fence = res.scene.nodes.filter { it.name.startsWith("Fence_") }
        assertEquals(5, fence.size)
        val distinctRotY = fence.map { it.transform.rotation.y }.toSet()
        val distinctScaleX = fence.map { it.transform.scale.x }.toSet()
        assertTrue("jitter/rot_var must produce variation", distinctRotY.size > 1 && distinctScaleX.size > 1)
    }

    @Test
    fun test3_spatialRecipesPlaceRelativeRingAndScatter() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Base', kind='cube', pos=(0.0, 0.0, 0.0), size=(2.0, 1.0, 2.0), ground=True)
            dpy.add_part(name='Top', kind='cube', pos=(5.0, 5.0, 5.0), size=(0.8, 0.8, 0.8))
            dpy.add_part(name='RightSide', kind='cube', pos=(-5.0, 2.0, -5.0), size=(0.6, 0.6, 0.6))
            dpy.add_part(name='FrontSide', kind='cube', pos=(-5.0, 2.0, 5.0), size=(0.6, 0.6, 0.6))
            dpy.place_relative(child='Top', target='Base', relation='on_top', gap=0.1)
            dpy.place_relative(child='RightSide', target='Base', relation='right', gap=0.2, face_target=True)
            dpy.place_relative(child='FrontSide', target='Base', relation='front', gap=0.3, face_target=True)
            dpy.add_radial_ring(prefix='Pillar', count=8, center=(0.0, 0.5, 0.0), radius=3.0, kind='cylinder', size=(0.4, 1.0, 0.4), face_center=True)
            dpy.add_scatter_zone(prefix='Rock', count=12, center=(0.0, 0.0, 0.0), radius_x=8.0, radius_z=8.0, kind='rock', min_scale=0.4, max_scale=1.1, seed=42, clear_radius=2.0)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Spatial recipes failed: ${res.error}", res.ok)

        val baseB = ProjectTelemetryBuilder.computeNodeWorldBounds(res.scene.nodes.first { it.name == "Base" })
        val topB = ProjectTelemetryBuilder.computeNodeWorldBounds(res.scene.nodes.first { it.name == "Top" })
        assertEquals(baseB.max.y + 0.1f, topB.min.y, 0.02f)

        val rightNode = res.scene.nodes.first { it.name == "RightSide" }
        val rightB = ProjectTelemetryBuilder.computeNodeWorldBounds(rightNode)
        assertEquals(baseB.max.x + 0.2f, rightB.min.x, 0.02f)
        assertTrue("face_target=True must orient RightSide toward Base", abs(rightNode.transform.rotation.y) > 45f)

        val frontB = ProjectTelemetryBuilder.computeNodeWorldBounds(res.scene.nodes.first { it.name == "FrontSide" })
        assertEquals(baseB.max.z + 0.3f, frontB.min.z, 0.02f)

        val pillars = res.scene.nodes.filter { it.name.startsWith("Pillar_") }
        assertEquals(8, pillars.size)
        for (p in pillars) {
            val r = sqrt(p.transform.position.x * p.transform.position.x + p.transform.position.z * p.transform.position.z)
            assertEquals(3.0f, r, 0.05f)
        }

        val rocks = res.scene.nodes.filter { it.name.startsWith("Rock_") }
        assertEquals(12, rocks.size)
        for (rk in rocks) {
            val dist = sqrt(rk.transform.position.x * rk.transform.position.x + rk.transform.position.z * rk.transform.position.z)
            assertTrue("Scatter must respect clear_radius=2.0 (got $dist)", dist >= 1.99f)
            assertEquals(0f, ProjectTelemetryBuilder.computeNodeWorldBounds(rk).min.y, 0.02f)
        }
    }

    @Test
    fun test4_worldAndArchitectureRecipes() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_arch_or_frame(prefix='Door', width=3.0, height=3.2, pos=(-6.0, 0.0, 0.0), arch_segments=0)
            dpy.add_arch_or_frame(prefix='Arch', width=3.6, height=3.6, pos=(6.0, 0.0, 0.0), arch_segments=6)
            dpy.add_building_block(prefix='Tower', pos=(0.0, 0.0, -8.0), width=6.0, depth=6.0, floors=4, floor_height=3.0, lit_ratio=0.5, seed=9)
            dpy.add_street_segment(prefix='Ave', pos=(0.0, 0.0, 0.0), length=20.0, road_width=6.0, sidewalk_width=2.0, lamp_count=4, wet_roughness=0.22)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("World recipes failed: ${res.error}", res.ok)

        assertNotNull(res.scene.nodes.firstOrNull { it.name == "Door_Lintel" })
        assertEquals(6, res.scene.nodes.count { it.name.startsWith("Arch_Seg_") })

        val towerBody = res.scene.nodes.first { it.name == "Tower_Body" }
        assertEquals(0f, ProjectTelemetryBuilder.computeNodeWorldBounds(towerBody).min.y, 0.02f)
        assertNotNull(res.scene.nodes.firstOrNull { it.name == "Tower_Roof_Parapet" })
        val wins = res.scene.nodes.filter { it.name.startsWith("Tower_Win_") }
        assertTrue("Windows must be created and capped <= 32 (${wins.size})", wins.size in 1..32)
        assertTrue("Expected mix of lit/unlit windows", wins.any { it.material.emissionStrength > 0f } && wins.any { it.material.emissionStrength == 0f })

        val lightsBefore = res.scene.nodes.count { it.nodeType == NodeType.LIGHT }
        val aveRoad = res.scene.nodes.first { it.name == "Ave_Road" }
        assertEquals(0f, ProjectTelemetryBuilder.computeNodeWorldBounds(aveRoad).min.y, 0.02f)
        assertNotNull(res.scene.nodes.firstOrNull { it.name == "Ave_Sidewalk_L" })
        assertNotNull(res.scene.nodes.firstOrNull { it.name == "Ave_Sidewalk_R" })
        assertEquals(4, res.scene.nodes.count { it.name.startsWith("Ave_LampHead_") })
        assertTrue("add_street_segment must NOT spawn extra hardware point lights (lights=$lightsBefore)", lightsBefore <= 2)
    }

    @Test
    fun test5_cameraAndLightingRecipes() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_part(name='Hero', kind='cube', pos=(0.0, 0.0, 0.0), size=(2.0, 2.0, 2.0), ground=True)
            dpy.add_lighting_rig(preset='NEON_CYBER', target='Hero', radius=6.0, height=4.0)
            dpy.frame_camera(name='Hero_Cam', target='Hero', angle_deg=30.0, elevation_deg=18.0, fill=0.65, fov=44.0, make_active=True)
            dpy.add_storyboard_shots(target='Hero', shots='wide,closeup,orbit', seconds_per_shot=2.0, radius=6.0, height=2.2, fov=44.0)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Camera/lighting recipes failed: ${res.error}", res.ok)

        val lights = res.scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        assertEquals("add_lighting_rig must leave a clean 3-light rig", 3, lights.size)
        assertTrue("Rig lights must be <= 8", lights.size <= 8)
        assertNotNull(res.scene.nodes.firstOrNull { it.name == "Rig_Key" })

        val frameCam = res.scene.nodes.first { it.name == "Hero_Cam" }
        val heroCenterY = 1.0f
        val d = sqrt(
            frameCam.transform.position.x * frameCam.transform.position.x +
                (frameCam.transform.position.y - heroCenterY) * (frameCam.transform.position.y - heroCenterY) +
                frameCam.transform.position.z * frameCam.transform.position.z
        )
        assertTrue("frame_camera must compute valid distance > 1.2m (got $d)", d > 1.2f && d < 180f)

        val storyCams = res.scene.nodes.filter { it.name.startsWith("Story_") && it.nodeType == NodeType.CAMERA }
        assertEquals("add_storyboard_shots must create 3 cameras", 3, storyCams.size)
        assertEquals("add_storyboard_shots must register 3 cameraCuts", 3, res.scene.timeline.cameraCuts.size)
    }

    @Test
    fun test6_eightModularSubSkillsInExportedZip() {
        val scene = SceneDocument(
            projectName = "Phase 3 City Reel",
            nodes = listOf(SceneNode(id = "h1", name = "Hero", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(0f, 1f, 0f))))
        )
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
        val tmpZip = File.createTempFile("draftrig_phase3_skill_test", ".zip")
        try {
            SkillPackageExporter.buildSkillZipToFile(outFile = tmpZip, scene = scene, mode = AiPromptMode.NEW_PROJECT, includeScreenshots = false)
            ZipFile(tmpZip).use { zf ->
                assertNotNull("Root SKILL.md must exist", zf.getEntry("SKILL.md"))
                for (path in expectedSubSkills) {
                    val entry = zf.getEntry(path)
                    assertNotNull("Missing sub-skill $path", entry)
                    val content = zf.getInputStream(entry).bufferedReader(Charsets.UTF_8).readText()
                    assertTrue("$path missing YAML frontmatter", content.startsWith("---\n"))
                    assertTrue("$path missing description: Use when", content.contains("description: \"Use when "))
                    assertTrue("$path missing Common Mistakes", content.contains("## Common Mistakes"))
                }
            }
        } finally {
            tmpZip.delete()
        }

        val prompts = listOf(
            "NEW_PROJECT" to ProjectTelemetryBuilder.buildNewProjectPrompt(),
            "EXISTING_PROJECT" to ProjectTelemetryBuilder.buildExistingProjectEditPrompt(scene, "h1"),
            "CHARACTER_BUILDER" to ProjectTelemetryBuilder.buildCharacterBuilderPrompt(scene, "h1")
        )
        for ((mode, p) in prompts) {
            println("PHASE3_FULL_PROMPT_BYTES[$mode]=${p.toByteArray(Charsets.UTF_8).size}")
            assertFalse("$mode must NOT be truncated", p.contains("[Truncated safely"))
            assertTrue("$mode must mention Example 7", p.contains("1-Line City & Hero Reel"))
            for (op in phase3NewOps) {
                assertTrue("$mode must document dpy.$op(", p.contains("dpy.$op("))
            }
        }
    }
}
