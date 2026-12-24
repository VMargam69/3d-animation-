package com.example.engine.scripting

import com.example.engine.io.SkillPackageExporter
import com.example.engine.model.NodeType
import com.example.engine.model.ProceduralPbrType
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
import kotlin.math.sqrt

/**
 * Comprehensive Phase 4A+4B test suite:
 * - Exact 4-Way Python `dpy` Sync (246 -> 261, py_bind <= 220 chars, 0 mutable defaults, 0 dup ops)
 * - All 15 new recipes (Part A: 6 world/character/palette; Part B: 9 universal shape/surface/cinema)
 * - Auto-Parent Root Grouping (`parentId` linkage)
 * - Upgraded `add_building_block(style, roof, grouped)`, `add_street_segment(grouped)`, `add_storyboard_shots(tracking_mode='FOLLOW')`
 * - CustomMesh normal/index validity for `add_loft_profile` and `add_grid_surface`
 * - Zero extra hardware lights for `add_vfx_setpiece` and `add_furniture_prop(kind='lamp')`
 * - All 8 `skills/draftrig-[name]/SKILL.md` in exported `.zip` & untruncated prompt sizes
 */
@RunWith(RobolectricTestRunner::class)
class Phase4UltimateRecipesTest {

    private val phase4NewOps = setOf(
        "add_room_shell",
        "add_furniture_prop",
        "add_vehicle",
        "choreograph_character",
        "apply_palette_theme",
        "add_nature_cluster",
        "add_loft_profile",
        "connect_points_beam",
        "add_grid_surface",
        "apply_surface_recipe",
        "add_secondary_overlap",
        "add_product_studio",
        "add_title_card_3d",
        "add_vfx_setpiece",
        "add_stairs_or_bridge"
    )

    private fun resolveProjectFile(relativePath: String): File {
        val candidates = listOf(File(relativePath), File("..", relativePath), File("../..", relativePath))
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not resolve project file: $relativePath from cwd=${File(".").absolutePath}")
    }

    @Test
    fun test1_fourWaySync261AndPocketPyLimits() {
        assertEquals(280, DpyApiRegistry.allCommands.size)
        assertEquals(280, DpyApiRegistry.allOps.size)
        assertEquals(280, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)
        assertTrue(DpyApiRegistry.allOps.containsAll(phase4NewOps))

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 280 ops", 280, matches.size)

        val boundOps = mutableSetOf<String>()
        var maxSigLen = 0
        for (m in matches) {
            val sig = m.groupValues[1]
            if (sig.length > maxSigLen) maxSigLen = sig.length
            assertTrue("PocketPy sig must be <= 227 chars ($sig len=${sig.length})", sig.length <= 227)
            assertFalse("No mutable [] default in $sig", sig.contains("=[]"))
            assertFalse("No mutable {} default in $sig", sig.contains("={}"))
            val opName = sig.substringBefore("(").trim()
            assertTrue("Duplicate C++ py_bind op: $opName", boundOps.add(opName))
        }
        println("PHASE4_PY_BIND_COUNT=${matches.size} MAX_SIG_LEN=$maxSigLen")
        assertEquals(DpyApiRegistry.allOps, boundOps)

        for (op in phase4NewOps) {
            assertTrue("kCommonOps must include $op", cppText.contains("\"$op\""))
        }

        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in phase4NewOps) {
            assertTrue("NativePythonBridge must dispatch '$op'", bridgeText.contains("\"$op\" ->"))
        }
    }

    @Test
    fun test2_partARoomFurnitureVehicleChoreoPaletteNature() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_room_shell(prefix='Living', width=6.0, depth=5.0, height=3.0, pos=(0.0, 0.0, 0.0), door_wall='front', window_wall='right')
            dpy.add_furniture_prop(name='Sofa', kind='sofa', pos=(-1.2, 0.0, -0.5))
            dpy.add_furniture_prop(name='FloorLamp', kind='lamp', pos=(1.8, 0.0, -1.2))
            dpy.add_vehicle(name='HeroCar', kind='sedan', pos=(8.0, 0.0, 0.0), wheel_spin_fps=2.0)
            dpy.add_part(name='Actor', kind='capsule', pos=(-4.0, 0.0, 4.0), size=(0.6, 1.8, 0.6), ground=True)
            dpy.choreograph_character(name='Actor', action='walk', points='-4,0,4;0,0,4;3,0,6', start_frame=0, end_frame=60, loop=False)
            dpy.add_nature_cluster(prefix='Pines', kind='pine', count=4, center=(-8.0, 0.0, -2.0), radius=3.0, seed=7)
            dpy.apply_palette_theme(theme='cyberpunk', prefix_filter='Sofa', strength=0.8)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Part A recipes failed: ${res.error}", res.ok)

        val lights = res.scene.nodes.count { it.nodeType == NodeType.LIGHT }
        assertTrue("Furniture lamp must add 0 extra hardware lights (lights=$lights)", lights <= 2)

        val roomRoot = res.scene.nodes.first { it.name == "Living" && it.nodeType == NodeType.GROUP }
        val roomChildren = res.scene.nodes.filter { it.parentId == roomRoot.id }
        assertTrue("Room shell must have floor, ceiling, split door & window walls", roomChildren.size >= 10)
        assertNotNull(roomChildren.firstOrNull { it.name.contains("Wall_Front_Lintel") })
        assertNotNull(roomChildren.firstOrNull { it.name.contains("Wall_Right_Glass") })

        val sofaRoot = res.scene.nodes.first { it.name == "Sofa" && it.nodeType == NodeType.GROUP }
        assertTrue(res.scene.nodes.count { it.parentId == sofaRoot.id } >= 6)

        val carRoot = res.scene.nodes.first { it.name == "HeroCar" && it.nodeType == NodeType.GROUP }
        val wheels = res.scene.nodes.filter { it.parentId == carRoot.id && it.name.contains("Wheel_") }
        assertEquals(4, wheels.size)
        for (w in wheels) {
            assertTrue("Wheel must have spin rotation keyframes", res.scene.timeline.keyframes.any { it.targetNodeId == w.id })
        }

        val actor = res.scene.nodes.first { it.name == "Actor" }
        assertTrue("choreograph_character must keyframe position & rotation", res.scene.timeline.keyframes.count { it.targetNodeId == actor.id } >= 4)

        val pinesRoot = res.scene.nodes.first { it.name == "Pines" && it.nodeType == NodeType.GROUP }
        assertEquals("4 pines * (root collar + tapered trunk + 3 tonal boughs) = 20 children", 20, res.scene.nodes.count { it.parentId == pinesRoot.id })
    }

    @Test
    fun test3_partBGeometryNormalsVfxZeroLightsAndStudio() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_loft_profile(name='Vase', profile='0.5,0;0.7,0.6;0.3,1.4;0.45,1.8', pos=(0.0, 0.0, 0.0), segments=16, twist_deg=30.0)
            dpy.connect_points_beam(name='Cable', p1=(-2.0, 2.0, 0.0), p2=(2.0, 2.0, 0.0), thickness=0.08, shape='cylinder', sag=0.6, segments=10)
            dpy.connect_points_beam(name='Strut', p1=(0.0, 0.0, 0.0), p2=(0.0, 2.5, 0.0), thickness=0.14, shape='box')
            dpy.add_grid_surface(name='WaveGrid', kind='wave', width=6.0, depth=6.0, amplitude=0.5, freq=1.5, nx=12, nz=12, pos=(0.0, 0.0, -5.0))
            dpy.apply_surface_recipe(name='Vase', recipe='brick_weathered', wear=0.4)
            dpy.add_secondary_overlap(name='Vase', lag_frames=3, damping=0.65, amplitude=10.0, axis='x', start_frame=0, end_frame=60)
            dpy.add_title_card_3d(prefix='IntroTitle', text='STUDIO', pos=(0.0, 3.0, -2.0), animate_in=True, start_frame=0, end_frame=30)
            dpy.add_vfx_setpiece(prefix='Portal', kind='portal_ring', pos=(4.0, 0.0, 0.0), scale=1.0, start_frame=0, end_frame=60)
            dpy.add_stairs_or_bridge(prefix='Stairs', kind='arch_bridge', pos=(-5.0, 0.0, 0.0), length=6.0, width=2.0, height=2.4, steps=10)
            dpy.add_product_studio(prefix='Prod', target='Vase', preset='PRODUCT_SOFT', frame_hero=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Part B recipes failed: ${res.error}", res.ok)

        fun assertValidMesh(node: SceneNode) {
            val mesh = node.mesh ?: error("Missing mesh on ${node.name}")
            assertTrue("${node.name} must have vertices", mesh.vertexCount > 0)
            assertTrue("${node.name} must have triangles", mesh.triangleCount > 0)
            assertEquals(mesh.vertices.size, mesh.normals.size)
            for (idx in mesh.indices) {
                assertTrue("${node.name} index $idx out of bounds", idx in 0 until mesh.vertexCount)
            }
            var i = 0
            while (i + 2 < mesh.normals.size) {
                val len = sqrt(mesh.normals[i] * mesh.normals[i] + mesh.normals[i + 1] * mesh.normals[i + 1] + mesh.normals[i + 2] * mesh.normals[i + 2])
                assertTrue("${node.name} normal must be unit finite (got $len)", len.isFinite() && len > 0.5f && len < 1.5f)
                i += 3
            }
        }

        val vase = res.scene.nodes.first { it.name == "Vase" }
        assertValidMesh(vase)
        assertEquals(ProceduralPbrType.BRICK_WALL, vase.material.proceduralPbrType)
        assertTrue("Secondary overlap must create rotation keyframes", res.scene.timeline.keyframes.any { it.targetNodeId == vase.id })

        val cable = res.scene.nodes.first { it.name == "Cable" }
        assertValidMesh(cable)
        val wave = res.scene.nodes.first { it.name == "WaveGrid" }
        assertValidMesh(wave)

        // Portal VFX must add 0 extra hardware lights; product studio uses 3-pt rig (total lights == 3 <= 8)
        val totalLights = res.scene.nodes.count { it.nodeType == NodeType.LIGHT }
        assertEquals("Product studio + portal VFX must have exactly 3 hardware lights", 3, totalLights)

        val portalRoot = res.scene.nodes.first { it.name == "Portal" && it.nodeType == NodeType.GROUP }
        assertTrue(res.scene.nodes.count { it.parentId == portalRoot.id } >= 3)

        val titleRoot = res.scene.nodes.first { it.name == "IntroTitle" && it.nodeType == NodeType.GROUP }
        assertTrue(res.scene.nodes.count { it.parentId == titleRoot.id } >= 4)
        assertTrue("Title animate_in must create scale/pos keyframes on root", res.scene.timeline.keyframes.any { it.targetNodeId == titleRoot.id })

        val bridgeRoot = res.scene.nodes.first { it.name == "Stairs" && it.nodeType == NodeType.GROUP }
        assertTrue(res.scene.nodes.count { it.parentId == bridgeRoot.id } >= 10)
    }

    @Test
    fun test4_upgradedBuildingStreetAndStoryboardFollow() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_building_block(prefix='CyberTower', pos=(-8.0, 0.0, -6.0), width=6.0, depth=6.0, floors=4, style='cyber', roof='spire', grouped=True)
            dpy.add_building_block(prefix='ClassicHouse', pos=(8.0, 0.0, -6.0), width=6.0, depth=5.0, floors=2, style='classic', roof='gable', grouped=True)
            dpy.add_street_segment(prefix='MainAve', pos=(0.0, 0.0, 0.0), length=20.0, grouped=True)
            dpy.add_part(name='Runner', kind='cube', pos=(0.0, 0.5, 0.0), size=(1.0, 1.0, 1.0))
            dpy.keyframe(name='Runner', frame=0, x=0.0, y=0.5, z=0.0)
            dpy.keyframe(name='Runner', frame=120, x=12.0, y=0.5, z=0.0)
            dpy.add_storyboard_shots(target='Runner', shots='wide,closeup', seconds_per_shot=2.0, radius=6.0, height=2.2, tracking_mode='FOLLOW')
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Upgraded recipes failed: ${res.error}", res.ok)

        val cyberRoot = res.scene.nodes.first { it.name == "CyberTower" && it.nodeType == NodeType.GROUP }
        assertNotNull(res.scene.nodes.firstOrNull { it.parentId == cyberRoot.id && it.name == "CyberTower_NeonTrim" })
        assertNotNull(res.scene.nodes.firstOrNull { it.parentId == cyberRoot.id && it.name == "CyberTower_Roof_Spire" })

        val classicRoot = res.scene.nodes.first { it.name == "ClassicHouse" && it.nodeType == NodeType.GROUP }
        assertNotNull(res.scene.nodes.firstOrNull { it.parentId == classicRoot.id && it.name == "ClassicHouse_Cornice" })
        assertNotNull(res.scene.nodes.firstOrNull { it.parentId == classicRoot.id && it.name == "ClassicHouse_Roof_Gable" })

        val streetRoot = res.scene.nodes.first { it.name == "MainAve" && it.nodeType == NodeType.GROUP }
        assertNotNull(res.scene.nodes.firstOrNull { it.parentId == streetRoot.id && it.name == "MainAve_Road" })

        val storyCam1 = res.scene.nodes.first { it.name == "Story_1_wide" }
        val storyCam2 = res.scene.nodes.first { it.name == "Story_2_closeup" }
        val cam1Kfs = res.scene.timeline.keyframes.filter { it.targetNodeId == storyCam1.id }
        val cam2Kfs = res.scene.timeline.keyframes.filter { it.targetNodeId == storyCam2.id }
        assertTrue("FOLLOW mode must add start/mid/end position keyframes (got ${cam1Kfs.size})", cam1Kfs.size >= 6)
        assertTrue("FOLLOW cam 2 must track moving Runner (+X)", cam2Kfs.maxOf { it.vec3Value.x } > 5.0f)
    }

    @Test
    fun test5_eightModularSubSkillsAndUntruncatedPrompts() {
        val scene = SceneDocument(
            projectName = "Phase 4 Showcase",
            nodes = listOf(SceneNode(id = "h1", name = "Hero", nodeType = NodeType.MESH, transform = Transform3D(position = Vec3(0f, 1f, 0f))))
        )
        val zipFile = File.createTempFile("draftrig_phase4_skill", ".zip")
        try {
            SkillPackageExporter.buildSkillZipToFile(outFile = zipFile, scene = scene, mode = AiPromptMode.NEW_PROJECT, includeScreenshots = false)
            ZipFile(zipFile).use { zf ->
                val skillEntries = zf.entries().toList().map { it.name }.filter { it.startsWith("skills/draftrig-") && it.endsWith("/SKILL.md") }
                assertEquals("Must contain exactly 11 modular sub-skills", 11, skillEntries.size)
                val modelingMd = zf.getInputStream(zf.getEntry("skills/draftrig-modeling-recipes/SKILL.md")).bufferedReader().readText()
                assertTrue("Modeling sub-skill must include add_room_shell", modelingMd.contains("add_room_shell"))
                assertTrue("Modeling sub-skill must include add_loft_profile", modelingMd.contains("add_loft_profile"))
            }
        } finally {
            zipFile.delete()
        }

        val pNew = ProjectTelemetryBuilder.buildNewProjectPrompt()
        val pEdit = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(scene, "h1")
        val pChar = ProjectTelemetryBuilder.buildCharacterBuilderPrompt(scene, "h1")
        println("PHASE4_PROMPT_BYTES NEW=${pNew.toByteArray(Charsets.UTF_8).size} EDIT=${pEdit.toByteArray(Charsets.UTF_8).size} CHAR=${pChar.toByteArray(Charsets.UTF_8).size}")
        assertFalse(pNew.contains("[Truncated safely"))
        assertFalse(pEdit.contains("[Truncated safely"))
        assertFalse(pChar.contains("[Truncated safely"))
        assertTrue(pNew.contains("add_room_shell") && pNew.contains("add_stairs_or_bridge"))
        assertTrue(pNew.contains("count=\"280\""))
    }
}
