package com.example

import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.EasingCurve
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LightType
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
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
import java.io.File

/**
 * Unit test suite verifying the 5 Compact High-Level `dpy` Recipe Helpers (`226 -> 231`),
 * strict 4-Way Sync (`DpyApiRegistry`, `DraftRigScriptEngine`, `NativePythonBridge`, `pocketpy_jni.cpp`),
 * runtime execution, and all 3 Quick Copy Prompt byte sizes (<= 48 KB / 49,152 bytes, untruncated).
 */
@RunWith(RobolectricTestRunner::class)
class CompactDpyRecipesTest {

    private val newRecipeOps = setOf(
        "setup_stage",
        "add_part",
        "add_batch_parts",
        "add_styled_row",
        "add_camera_move"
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
    fun test1_exact231FourWaySyncAndPocketPyLimits() {
        assertEquals(231, DpyApiRegistry.allCommands.size)
        assertEquals(231, DpyApiRegistry.allOps.size)
        assertEquals(231, DraftRigScriptEngine.SUPPORTED_OPS.size)
        assertEquals(DpyApiRegistry.allOps, DraftRigScriptEngine.SUPPORTED_OPS)
        assertTrue("Registry must contain all 5 recipe ops", DpyApiRegistry.allOps.containsAll(newRecipeOps))

        val cppText = resolveProjectFile("app/src/main/cpp/pocketpy_jni.cpp").readText()
        val bindRegex = Regex("""py_bind\(\s*dpy\s*,\s*"([^"]+)"\s*,""")
        val matches = bindRegex.findAll(cppText).toList()
        assertEquals("C++ pocketpy_jni.cpp must bind exactly 231 ops", 231, matches.size)

        val boundOps = mutableSetOf<String>()
        for (m in matches) {
            val sig = m.groupValues[1]
            assertTrue("PocketPy signature <= 244 chars ($sig len=${sig.length})", sig.length <= 244)
            assertFalse("No mutable [] default in $sig", sig.contains("=[]"))
            assertFalse("No mutable {} default in $sig", sig.contains("={}"))
            val opName = sig.substringBefore("(").trim()
            assertTrue("Duplicate C++ py_bind op: $opName", boundOps.add(opName))
        }
        assertEquals(DpyApiRegistry.allOps, boundOps)

        for (op in newRecipeOps) {
            assertTrue("kCommonOps must include $op", cppText.contains("\"$op\""))
        }

        val bridgeText = resolveProjectFile("app/src/main/java/com/example/engine/scripting/NativePythonBridge.kt").readText()
        for (op in newRecipeOps) {
            assertTrue("NativePythonBridge must dispatch '$op'", bridgeText.contains("\"$op\" ->"))
        }
    }

    @Test
    fun test2_setupStageConfiguresCinemaEnvironmentAndSingleKeyLight() {
        val initial = SceneDocument(
            nodes = listOf(
                SceneNode(id = "old_cube", name = "Old_Cube", nodeType = NodeType.MESH),
                SceneNode(id = "old_light", name = "Key Light", nodeType = NodeType.LIGHT)
            )
        )
        val script = """
            import dpy
            dpy.setup_stage(
                sky='NIGHT_MOON',
                seconds=6.0,
                fps=30,
                aspect='9:16',
                fog_density=0.025,
                fog_height=7.5,
                fog_color='#102030',
                bloom=0.12,
                vignette=0.28,
                exposure=0.15,
                contrast=1.1,
                saturation=0.95,
                temperature=-0.2,
                key_light_color='#93C5FD',
                key_light_intensity=0.85,
                clear=True
            )
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(initial, script)
        assertTrue("setup_stage failed: ${result.error}", result.ok)

        val scene = result.scene
        assertTrue("Old nodes must be cleared", scene.nodes.none { it.name == "Old_Cube" })
        val lights = scene.nodes.filter { it.nodeType == NodeType.LIGHT }
        assertEquals("Exactly 1 Stage_Key_Light with zero ghost default lights", 1, lights.size)
        assertEquals("Stage_Key_Light", lights.single().name)
        assertEquals(LightType.DIRECTIONAL, lights.single().light?.lightType)
        assertEquals(0.85f, lights.single().light?.intensity ?: 0f, 1e-3f)

        assertTrue("Default Main Camera must exist", scene.nodes.any { it.nodeType == NodeType.CAMERA })
        assertEquals(30, scene.timeline.fps)
        assertEquals(180, scene.timeline.totalFrames)
        assertEquals(AspectRatioPreset.RATIO_9_16, scene.aspectRatioPreset)
        assertEquals(SkyEnvironmentPreset.NIGHT_MOON.backdrop, scene.backdropPreset)
        assertEquals(0.025f, scene.skyConfig.heightFogDensity, 1e-4f)
        assertEquals(7.5f, scene.skyConfig.heightFogHeight, 1e-3f)
        assertEquals(0.12f, scene.skyConfig.bloomIntensity, 1e-3f)
        assertEquals(0.28f, scene.skyConfig.vignetteStrength, 1e-3f)
        assertEquals(0.15f, scene.skyConfig.colorGrading.exposure, 1e-3f)
        assertEquals(1.1f, scene.skyConfig.colorGrading.contrast, 1e-3f)
        assertEquals(0.95f, scene.skyConfig.colorGrading.saturation, 1e-3f)
        assertEquals(-0.2f, scene.skyConfig.colorGrading.temperature, 1e-3f)
    }

    @Test
    fun test3_addPartMirrorEmissionFacetAndParent() {
        val script = """
            import dpy
            dpy.setup_stage(sky='NIGHT_MOON', clear=True)
            dpy.add_part(name='Body_Base', kind='cube', pos=(0.0, 1.0, 0.0), size=(1.2, 2.0, 0.8), color='#334155', roughness=0.7)
            dpy.add_part(
                name='Pod_R',
                kind='cube',
                pos=(1.2, 1.4, -0.2),
                size=(0.4, 0.6, 0.5),
                color='#FDE68A',
                metallic=0.3,
                roughness=0.25,
                emission=2.4,
                emission_color='#FBBF24',
                facet=0.05,
                mirror_x=True,
                parent='Body_Base'
            )
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("add_part failed: ${result.error}", result.ok)

        val body = result.scene.nodes.firstOrNull { it.name == "Body_Base" }
        val podR = result.scene.nodes.firstOrNull { it.name == "Pod_R" }
        val podL = result.scene.nodes.firstOrNull { it.name == "Pod_L" }
        assertNotNull(body)
        assertNotNull("Pod_R must exist", podR)
        assertNotNull("Mirrored Pod_L must exist", podL)

        assertEquals(body!!.id, podR!!.parentId)
        assertEquals(body.id, podL!!.parentId)
        assertEquals(1.2f, podR.transform.position.x, 1e-3f)
        assertEquals(-1.2f, podL.transform.position.x, 1e-3f)
        assertEquals(1.4f, podL.transform.position.y, 1e-3f)
        assertEquals(2.4f, podR.material.emissionStrength, 1e-3f)
        assertEquals(2.4f, podL.material.emissionStrength, 1e-3f)
        assertEquals(podR.material.emissionColor, podL.material.emissionColor)
        assertEquals(podR.material.metallic, podL.material.metallic, 1e-3f)
        assertEquals(podR.material.roughness, podL.material.roughness, 1e-3f)
        assertEquals("Faceted part should promote to CUSTOM mesh", PrimitiveKind.CUSTOM, podR.primitiveKind)
    }

    @Test
    fun test4_addBatchPartsCsvAndListSpecs() {
        val script = """
            import dpy
            dpy.setup_stage(clear=True)
            dpy.add_batch_parts(
                prefix='Crate',
                specs='A,-2.0,0.35,-1.5,0.7,0.7,0.7,#8B5A2B;B,2.0,0.5,-2.5,1.0,1.0,1.0,#6B4423;Crate_C,0.0,0.25,-3.0,0.5,0.5,0.5,#94A3B8',
                kind='cube'
            )
            dpy.add_batch_parts(
                prefix='Pillar',
                specs=[('Left', -3.0, 1.0, -4.0, 0.5, 2.0, 0.5, '#CBD5E1'), ('Right', 3.0, 1.0, -4.0, 0.5, 2.0, 0.5, '#CBD5E1')],
                kind='cylinder'
            )
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("add_batch_parts failed: ${result.error}", result.ok)

        val crateA = result.scene.nodes.firstOrNull { it.name == "Crate_A" }
        val crateB = result.scene.nodes.firstOrNull { it.name == "Crate_B" }
        val crateC = result.scene.nodes.firstOrNull { it.name == "Crate_C" }
        assertNotNull(crateA)
        assertNotNull(crateB)
        assertNotNull(crateC)
        assertEquals(-2.0f, crateA!!.transform.position.x, 1e-3f)
        assertEquals(0.35f, crateA.transform.position.y, 1e-3f)
        assertEquals(0xFF8B5A2BL, crateA.material.baseColor and 0xFFFFFFFFL)
        assertEquals(2.0f, crateB!!.transform.position.x, 1e-3f)
        assertEquals(1.0f, crateB.transform.scale.y, 1e-3f)
        assertEquals(0.5f, crateC!!.transform.scale.x, 1e-3f)

        val pillarL = result.scene.nodes.firstOrNull { it.name == "Pillar_Left" }
        val pillarR = result.scene.nodes.firstOrNull { it.name == "Pillar_Right" }
        assertNotNull("List-of-tuples Pillar_Left must exist", pillarL)
        assertNotNull("List-of-tuples Pillar_Right must exist", pillarR)
        assertEquals(-3.0f, pillarL!!.transform.position.x, 1e-3f)
        assertEquals(3.0f, pillarR!!.transform.position.x, 1e-3f)
    }

    @Test
    fun test5_addStyledRowAndAddCameraMove() {
        val script = """
            import dpy
            dpy.setup_stage(sky='NIGHT_MOON', seconds=5.0, fps=30, key_light_color='#93C5FD', key_light_intensity=0.8, clear=True)
            dpy.add_part(name='Cabin_Wall', kind='cube', pos=(0.0, 1.2, -5.0), size=(4.0, 2.4, 3.0), color='#5C4033')
            dpy.add_styled_row(prefix='Fence', count=5, start=(-4.0, 0.45, -1.5), step=(2.0, 0.0, 0.0), kind='cube', size=(0.18, 0.9, 0.18), color='#4B3621', roughness=0.9)
            dpy.add_camera_move(
                name='Night_Shot',
                start_pos=(4.5, 2.4, 7.5),
                end_pos=(2.0, 1.9, 5.2),
                target='Cabin_Wall',
                start_frame=10,
                end_frame=120,
                fov=42.0,
                easing='EASE_IN_OUT',
                blend_frames=12,
                make_active=True
            )
        """.trimIndent()
        val result = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("row + camera_move failed: ${result.error}", result.ok)

        val fences = result.scene.nodes.filter { it.name.startsWith("Fence_") }.sortedBy { it.name }
        assertEquals(5, fences.size)
        for (i in 0 until 5) {
            assertEquals(-4.0f + i * 2.0f, fences[i].transform.position.x, 1e-3f)
            assertEquals(0.45f, fences[i].transform.position.y, 1e-3f)
        }

        val target = result.scene.nodes.first { it.name == "Cabin_Wall" }
        val cam = result.scene.nodes.firstOrNull { it.name == "Night_Shot" }
        assertNotNull(cam)
        assertEquals(NodeType.CAMERA, cam!!.nodeType)
        assertTrue(cam.camera?.isActive == true)
        assertEquals(42f, cam.camera?.fov ?: 0f, 1e-3f)
        assertEquals(target.id, cam.camera?.lookAtTargetNodeId)

        val kfs = result.scene.timeline.keyframes.filter {
            it.targetNodeId == cam.id && it.property == KeyframeProperty.POSITION
        }.sortedBy { it.frame }
        assertEquals(2, kfs.size)
        assertEquals(10, kfs[0].frame)
        assertEquals(120, kfs[1].frame)
        assertEquals(EasingCurve.EASE_IN_OUT, kfs[0].easing)
        assertEquals(EasingCurve.EASE_IN_OUT, kfs[1].easing)
        assertEquals(4.5f, kfs[0].vec3Value.x, 1e-3f)
        assertEquals(2.0f, kfs[1].vec3Value.x, 1e-3f)

        val cut = result.scene.timeline.cameraCuts.firstOrNull { it.cameraNodeId == cam.id }
        assertNotNull(cut)
        assertEquals(10, cut!!.frame)
        assertEquals(12, cut.blendFrames)
    }

    @Test
    fun test6_allThreeQuickCopyPromptsStayUnder48KbAndTeachRecipes() {
        val sampleScene = SceneDocument(
            projectName = "Night Cabin",
            nodes = listOf(
                SceneNode(
                    id = "n1",
                    name = "Cabin_Wall",
                    nodeType = NodeType.MESH,
                    transform = Transform3D(position = Vec3(0f, 1.2f, -5f))
                )
            )
        )
        val newPrompt = ProjectTelemetryBuilder.buildNewProjectPrompt()
        val editPrompt = ProjectTelemetryBuilder.buildExistingProjectEditPrompt(sampleScene, "n1", TransformTool.MOVE)
        val charPrompt = ProjectTelemetryBuilder.buildCharacterBuilderPrompt(sampleScene, "n1")

        val prompts = listOf(
            "NEW_PROJECT" to newPrompt,
            "EXISTING_PROJECT" to editPrompt,
            "CHARACTER_BUILDER" to charPrompt
        )
        for ((label, prompt) in prompts) {
            val bytes = prompt.toByteArray(Charsets.UTF_8).size
            println("QUICK_COPY_BYTES[$label]=$bytes")
            assertTrue("$label ($bytes B) must be <= 49152 B", bytes <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES)
            assertFalse("$label must NOT be truncated", prompt.contains("[Truncated safely"))
            for (op in newRecipeOps) {
                assertTrue("$label must include dpy.$op(", prompt.contains("dpy.$op("))
            }
            assertTrue("$label must include Recipe-First instruction", prompt.contains("Recipe-First"))
            assertTrue("$label must include bloom=0.0 parity rule", prompt.contains("bloom=0.0"))
        }
        val knowledgeBytes = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = true).toByteArray(Charsets.UTF_8).size
        println("KNOWLEDGE_CORE_COMPACT_BYTES=$knowledgeBytes")
        assertTrue("Compact core ($knowledgeBytes B) must be <= 49152 B", knowledgeBytes <= ProjectTelemetryBuilder.MAX_CLIPBOARD_BYTES)
    }
}
