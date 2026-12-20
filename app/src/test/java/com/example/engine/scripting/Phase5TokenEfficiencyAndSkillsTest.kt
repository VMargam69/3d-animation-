package com.example.engine.scripting

import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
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
 * Comprehensive Phase 5 test suite:
 * - Exact 4-Way Python `dpy` Sync (261 -> 276, new/updated py_bind <= 220 chars, all <= 244, 0 mutable defaults, 0 dup ops)
 * - All 9 new recipes + 0 extra hardware point lights in `add_neon_sign` + valid gear mesh & counter-rotating RPM ratio
 * - `audit_scene(fix_flat_roughness=True)` + z-fighting sibling detection
 * - Compact `get_scene_summary()` Root-Tree output
 * - `DraftRigAiKnowledgeCore` Top-25 Recipe-First cheat-sheet + 3 Gold-Standard blueprints
 * - All 10 `skills/draftrig-[name]/SKILL.md` + 3 Tier-3 `references/[blueprint].py` inside exported `.zip` & untruncated prompts
 */
@RunWith(RobolectricTestRunner::class)
class Phase5TokenEfficiencyAndSkillsTest {

    private val phase5NewOps = setOf(
        "spawn_preset_scene",
        "add_camera_shake_rig",
        "animate_exploded_view",
        "add_data_chart_3d",
        "animate_beat_sync",
        "add_flock_formation",
        "add_gear_mechanism",
        "add_neon_sign",
        "add_dialogue_cameras"
    )

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath), File("../..", relativePath))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not resolve project file: $relativePath from cwd=${File(".").absolutePath}")
    }

    @Test
    fun test1_fourWaySync270AndPocketPyLimits() {
        assertEquals(276, DpyApiRegistry.allCommands.size)
        assertEquals(276, DpyApiRegistry.allOps.size)
        assertEquals(276, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)
        assertTrue(DpyApiRegistry.allOps.containsAll(phase5NewOps))

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 276 ops", 276, matches.size)

        val boundOps = mutableSetOf<String>()
        var maxSigLen = 0
        var maxNewSigLen = 0
        for (m in matches) {
            val sig = m.groupValues[1]
            if (sig.length > maxSigLen) maxSigLen = sig.length
            val opName = sig.substringBefore("(").trim()
            if (opName in phase5NewOps || opName == "audit_scene") {
                if (sig.length > maxNewSigLen) maxNewSigLen = sig.length
                assertTrue("Phase 5 sig must be <= 220 chars ($opName len=${sig.length})", sig.length <= 220)
            }
            assertTrue("PocketPy sig must be <= 244 chars ($opName len=${sig.length})", sig.length <= 244)
            assertFalse("No mutable [] default in $sig", sig.contains("=[]"))
            assertFalse("No mutable {} default in $sig", sig.contains("={}"))
            assertTrue("Duplicate C++ py_bind op: $opName", boundOps.add(opName))
        }
        println("PHASE5_PY_BIND_COUNT=${matches.size} MAX_NEW_SIG_LEN=$maxNewSigLen MAX_ALL_SIG_LEN=$maxSigLen")
        assertEquals(DpyApiRegistry.allOps, boundOps)

        for (op in phase5NewOps) {
            assertTrue("kCommonOps must include $op", cppText.contains("\"$op\""))
        }

        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in phase5NewOps) {
            assertTrue("NativePythonBridge must dispatch '$op'", bridgeText.contains("\"$op\" ->"))
        }
    }

    @Test
    fun test2_allNineNewRecipesAndZeroLightNeonAndGearMath() {
        val script = """
            import dpy
            dpy.spawn_preset_scene(preset='cyberpunk_street', seed=42, seconds=5, fps=30)
            dpy.add_neon_sign(prefix='ExtraNeon', style='cyber_arch', pos=(0.0, 4.0, -4.0), flicker=True, start_frame=0, end_frame=120)
            dpy.add_gear_mechanism(prefix='Clock', teeth_a=12, teeth_b=18, module=0.12, thickness=0.25, pos=(-4.0, 1.5, 2.0), rpm=20.0, start_frame=0, end_frame=120)
            dpy.animate_exploded_view(root_name='Clock', mode='axial', distance=1.2, spin_deg=30.0, start_frame=0, hold_frame=30, end_frame=60)
            dpy.add_data_chart_3d(prefix='Stats', kind='bar', values='10,25,18,40,32', pos=(5.0, 0.0, 2.0), animate_grow=True, start_frame=0, end_frame=45)
            dpy.animate_beat_sync(prefix_filter='Stats_Bar', bpm=120.0, mode='pulse_scale', amplitude=0.2, start_frame=45, end_frame=120, stagger_frames=2)
            dpy.add_flock_formation(prefix='Drones', kind='drones', formation='v_wedge', count=7, points='-6,5,0;0,6,-4;6,5,2', start_frame=0, end_frame=120)
            dpy.add_camera_shake_rig(camera='Cyber_HeroCam', preset='vehicle', intensity=0.5, speed=1.0, start_frame=0, end_frame=90, blend_in=8, blend_out=8)
            dpy.add_part(name='SpeakerA', kind='capsule', pos=(-2.0, 0.0, 0.0), size=(0.5, 1.7, 0.5), ground=True)
            dpy.add_part(name='SpeakerB', kind='capsule', pos=(2.0, 0.0, 0.0), size=(0.5, 1.7, 0.5), ground=True)
            dpy.add_dialogue_cameras(speaker_a='SpeakerA', speaker_b='SpeakerB', start_frame=0, seconds_per_cut=2.0, cuts=4, fov=42.0)
            dpy.get_scene_summary()
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Phase 5 recipes failed: ${res.error}", res.ok)

        // Preset rig uses 3 lights; ExtraNeon MUST add 0 extra hardware point lights (<= 8 total)
        val lights = res.scene.nodes.count { it.nodeType == NodeType.LIGHT }
        assertTrue("Neon sign must add 0 extra lights (total=$lights)", lights <= 3)

        // Gear pitch center distance & valid mesh normals/indices
        val gearRoot = res.scene.nodes.first { it.name == "Clock" && it.nodeType == NodeType.GROUP }
        val gearA = res.scene.nodes.first { it.parentId == gearRoot.id && it.name == "Clock_GearA" }
        val gearB = res.scene.nodes.first { it.parentId == gearRoot.id && it.name == "Clock_GearB" }
        val expectedDist = ((12 + 18) * 0.12f) * 0.5f
        assertEquals(expectedDist, gearB.transform.position.x, 0.001f)
        val meshA = gearA.mesh ?: error("Missing gearA mesh")
        assertTrue(meshA.vertexCount > 0 && meshA.triangleCount > 0)
        for (idx in meshA.indices) assertTrue(idx in 0 until meshA.vertexCount)
        var ni = 0
        while (ni + 2 < meshA.normals.size) {
            val len = sqrt(meshA.normals[ni] * meshA.normals[ni] + meshA.normals[ni + 1] * meshA.normals[ni + 1] + meshA.normals[ni + 2] * meshA.normals[ni + 2])
            assertTrue("Gear normal must be unit finite (got $len)", len.isFinite() && len > 0.5f && len < 1.5f)
            ni += 3
        }
        // Check counter-rotating gear keyframes exist on both gears
        assertTrue(res.scene.timeline.keyframes.any { it.targetNodeId == gearA.id })
        assertTrue(res.scene.timeline.keyframes.any { it.targetNodeId == gearB.id })

        // Chart, flock, neon grouping
        val chartRoot = res.scene.nodes.first { it.name == "Stats" && it.nodeType == NodeType.GROUP }
        assertEquals(6, res.scene.nodes.count { it.parentId == chartRoot.id }) // base + 5 bars
        val flockRoot = res.scene.nodes.first { it.name == "Drones" && it.nodeType == NodeType.GROUP }
        assertEquals(7, res.scene.nodes.count { it.parentId == flockRoot.id })
        val neonRoot = res.scene.nodes.first { it.name == "ExtraNeon" && it.nodeType == NodeType.GROUP }
        assertTrue(res.scene.nodes.count { it.parentId == neonRoot.id } >= 4)

        // Dialogue cameras 180-degree rule (same Z-side relative to A->B along +X) + 4 cuts
        val camA = res.scene.nodes.first { it.name.startsWith("Dlg_OTS_SpeakerA") }
        val camB = res.scene.nodes.first { it.name.startsWith("Dlg_OTS_SpeakerB") }
        assertTrue("180-deg rule: both OTS cams must stay on same side of A->B axis", camA.transform.position.z * camB.transform.position.z > 0f)
        assertTrue("Dialogue cuts must create >= 4 markers", res.scene.timeline.cameraCuts.size >= 4)

        // Compact Root-Tree get_scene_summary
        val logs = res.logs.joinToString("\n")
        assertTrue("get_scene_summary must emit SCENE_ROOT_TREE", logs.contains("SCENE_ROOT_TREE"))
        assertTrue("Root tree must summarize grouped children count", logs.contains("[group]") && logs.contains("children="))
    }

    @Test
    fun test3_auditSceneFixFlatRoughnessAndZFighting() {
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val seedNodes = listOf(
            SceneNode(name = "Flat_A", nodeType = NodeType.MESH, primitiveKind = PrimitiveKind.CUBE, mesh = cube, transform = Transform3D(position = Vec3(0f, 0.5f, 0f)), material = MaterialData(roughness = 0.5f)),
            SceneNode(name = "Flat_B", nodeType = NodeType.MESH, primitiveKind = PrimitiveKind.CUBE, mesh = cube, transform = Transform3D(position = Vec3(0f, 0.5f, 0f)), material = MaterialData(roughness = 0.5f)),
            SceneNode(name = "Flat_C", nodeType = NodeType.MESH, primitiveKind = PrimitiveKind.CUBE, mesh = cube, transform = Transform3D(position = Vec3(3f, 0.5f, 0f)), material = MaterialData(roughness = 0.5f))
        )
        val script = """
            import dpy
            dpy.audit_scene(ground_tol=0.05, max_lights=8, auto_fix_floating=True, fix_flat_roughness=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(nodes = seedNodes), script)
        assertTrue(res.ok)
        val logText = res.logs.joinToString("\n")
        assertTrue("Audit must detect z-fighting siblings", logText.contains("Flat_A == Flat_B"))
        assertTrue("Audit must report roughness_fixed=3", logText.contains("roughness_fixed=3"))
        val distinctRough = res.scene.nodes.map { it.material.roughness }.distinct()
        assertTrue("Flat roughness must now be varied (got $distinctRough)", distinctRough.size >= 3)
        for (r in distinctRough) {
            assertTrue("Clamped roughness expected: $r", abs(r - 0.5f) >= 0.01f && r in 0.08f..0.95f)
        }
    }

    @Test
    fun test4_tenSubSkillsThreeReferencesAndUntruncatedPrompts() {
        val scene = SceneDocument(
            projectName = "Phase 5 Showcase",
            nodes = listOf(SceneNode(id = "h1", name = "Hero", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(0f, 1f, 0f))))
        )
        val zipFile = File.createTempFile("draftrig_phase5_skill", ".zip")
        try {
            SkillPackageExporter.buildSkillZipToFile(outFile = zipFile, scene = scene, mode = AiPromptMode.NEW_PROJECT, includeScreenshots = false)
            ZipFile(zipFile).use { zf ->
                val skillEntries = zf.entries().toList().map { it.name }.filter { it.startsWith("skills/draftrig-") && it.endsWith("/SKILL.md") }
                assertEquals("Must contain exactly 10 modular sub-skills", 10, skillEntries.size)
                assertNotNull(zf.getEntry("skills/draftrig-touch-sculpt-pro/SKILL.md"))
                assertNotNull(zf.getEntry("skills/draftrig-motion-graphics-vfx/SKILL.md"))

                val refEntries = listOf(
                    "skills/draftrig-modeling-recipes/references/cozy_room_35lines.py",
                    "skills/draftrig-animation-camera/references/cyberpunk_chase_35lines.py",
                    "skills/draftrig-motion-graphics-vfx/references/product_exploded_ad_35lines.py"
                )
                for (refPath in refEntries) {
                    val entry = zf.getEntry(refPath)
                    assertNotNull("Missing Tier-3 reference blueprint: $refPath", entry)
                    val body = zf.getInputStream(entry).bufferedReader().readText()
                    assertTrue("$refPath must import dpy", body.contains("import dpy"))
                }
            }
        } finally {
            zipFile.delete()
        }

        val pNew = ProjectTelemetryBuilder.buildNewProjectPrompt()
        val pEdit = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(scene, "h1")
        val pChar = ProjectTelemetryBuilder.buildCharacterBuilderPrompt(scene, "h1")
        println("PHASE5_PROMPT_BYTES NEW=${pNew.toByteArray(Charsets.UTF_8).size} EDIT=${pEdit.toByteArray(Charsets.UTF_8).size} CHAR=${pChar.toByteArray(Charsets.UTF_8).size}")
        assertFalse(pNew.contains("[Truncated safely"))
        assertFalse(pEdit.contains("[Truncated safely"))
        assertFalse(pChar.contains("[Truncated safely"))
        assertTrue(pNew.contains("<RECIPE_FIRST_CHEATSHEET>"))
        assertTrue(pNew.contains("<GOLD_STANDARD_BLUEPRINTS>"))
        assertTrue(pNew.contains("spawn_preset_scene") && pNew.contains("add_dialogue_cameras"))
        assertTrue(pNew.contains("count=\"276\""))
    }
}
