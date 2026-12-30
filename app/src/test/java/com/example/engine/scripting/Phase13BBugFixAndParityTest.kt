package com.example.engine.scripting

import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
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
class Phase13BBugFixAndParityTest {

    private fun projectRoot(): File {
        val cwd = File(System.getProperty("user.dir") ?: ".")
        return if (File(cwd, "app/src/main").exists()) cwd else cwd.parentFile ?: cwd
    }

    @Test
    fun joinPartsRespectsBakeCreviceAoTrueAndFalse() {
        val scriptOn = """
            import dpy
            dpy.box(0.8, 0.8, 0.8, name='Test_Base', pos=(0.0, 0.4, 0.0), color='#E2E8F0')
            dpy.box(0.9, 0.3, 0.9, name='Test_Cap', pos=(0.0, 0.92, 0.0), color='#CBD5E1')
            dpy.join_parts(prefix='Test_', name='Joined_On', bake_crevice_ao=True)
        """.trimIndent()
        val scriptOff = """
            import dpy
            dpy.box(0.8, 0.8, 0.8, name='Test_Base', pos=(0.0, 0.4, 0.0), color='#E2E8F0')
            dpy.box(0.9, 0.3, 0.9, name='Test_Cap', pos=(0.0, 0.92, 0.0), color='#CBD5E1')
            dpy.join_parts(prefix='Test_', name='Joined_Off', bake_crevice_ao=False)
        """.trimIndent()

        val resOn = DraftRigScriptEngine.runScript(SceneDocument(), scriptOn)
        val resOff = DraftRigScriptEngine.runScript(SceneDocument(), scriptOff)

        assertTrue("join_parts(bake_crevice_ao=True) failed: ${resOn.error}", resOn.ok)
        assertTrue("join_parts(bake_crevice_ao=False) failed: ${resOff.error}", resOff.ok)

        val meshOn = resOn.scene.nodes.firstOrNull { it.name == "Joined_On" }?.mesh
        val meshOff = resOff.scene.nodes.firstOrNull { it.name == "Joined_Off" }?.mesh
        assertNotNull("Joined_On mesh must exist", meshOn)
        assertNotNull("Joined_Off mesh must exist", meshOff)

        val colorsOn = meshOn!!.colors
        val colorsOff = meshOff!!.colors
        assertEquals("Vertex color arrays must match in size", colorsOff.size, colorsOn.size)
        var maxDelta = 0f
        var avgOn = 0.0
        var avgOff = 0.0
        for (i in colorsOn.indices) {
            val d = abs(colorsOn[i] - colorsOff[i])
            if (d > maxDelta) maxDelta = d
            avgOn += colorsOn[i]
            avgOff += colorsOff[i]
        }
        assertTrue(
            "Expected bake_crevice_ao=True to measurably darken vertex colors vs False (maxDelta=$maxDelta, avgOn=${avgOn / colorsOn.size}, avgOff=${avgOff / colorsOff.size})",
            maxDelta > 0.02f && avgOn < avgOff
        )
    }

    @Test
    fun autoRigAssemblyAcceptsBakeCreviceAoParam() {
        val script = """
            import dpy
            dpy.box(0.42, 0.56, 0.24, name='RigTest_Torso', pos=(0.0, 1.04, 0.0), color='#3B82F6')
            dpy.box(0.28, 0.28, 0.28, name='RigTest_Head', pos=(0.0, 1.54, 0.0), color='#F5CBA7')
            dpy.box(0.14, 0.65, 0.14, name='RigTest_Leg_L', pos=(-0.11, 0.44, 0.0), color='#1E293B')
            dpy.box(0.14, 0.65, 0.14, name='RigTest_Leg_R', pos=(0.11, 0.44, 0.0), color='#1E293B')
            dpy.box(0.14, 0.10, 0.24, name='RigTest_Foot_L', pos=(-0.11, 0.05, 0.05), color='#7C2D12')
            dpy.box(0.14, 0.10, 0.24, name='RigTest_Foot_R', pos=(0.11, 0.05, 0.05), color='#7C2D12')
            dpy.auto_rig_assembly(prefix='RigTest_', name='Rigged_On', template='HUMAN', voxel_res=24, bake_crevice_ao=True)
        """.trimIndent()
        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("auto_rig_assembly(bake_crevice_ao=True) failed: ${res.error}", res.ok)
        assertTrue(
            "Expected AUTO_RIG_ASSEMBLY[OK][Rigged_On] in logs: ${res.logs}",
            res.logs.any { it.contains("AUTO_RIG_ASSEMBLY[OK][Rigged_On]") }
        )
        val rigged = res.scene.nodes.firstOrNull { it.name == "Rigged_On" }
        assertNotNull("Rigged_On node must exist", rigged)
        assertNotNull("Rigged_On must have a skeleton", rigged!!.skeleton)
    }

    @Test
    fun knowledgeCoreHasZeroHallucinatedJoinNodesAndUpdatedSculptGuidance() {
        val full = DraftRigAiKnowledgeCore.buildKnowledgeCore(compactForClipboard = false)
        assertFalse("KnowledgeCore must not reference hallucinated dpy.join_nodes(", full.contains("dpy.join_nodes("))
        assertFalse("KnowledgeCore must not claim 'Sculpt is UI-only'", full.contains("Sculpt is UI-only"))
        assertTrue("KnowledgeCore should document real dpy.join_parts(", full.contains("dpy.join_parts("))
        assertTrue("KnowledgeCore should keep bake_crevice_ao=True", full.contains("bake_crevice_ao=True"))
        assertTrue("KnowledgeCore should reference dpy.sculpt_stroke(...)", full.contains("dpy.sculpt_stroke(...)"))
    }

    @Test
    fun pocketPyJniDefinesBakeCreviceAoOnJoinPartsAndAutoRigAssembly() {
        val cpp = File(projectRoot(), "app/src/main/cpp/pocketpy_jni.cpp").readText()
        assertTrue(
            "pocketpy_jni.cpp join_parts must accept bake_crevice_ao=True",
            cpp.contains("def join_parts(parts=None, prefix=None, name='Joined_Mesh', exclude=None, keep_originals=False, weld_tol=0.0, center_pivot_ground=True, bake_crevice_ao=True):")
        )
        assertTrue(
            "pocketpy_jni.cpp auto_rig_assembly must accept bake_crevice_ao=True",
            cpp.contains("def auto_rig_assembly(parts=None, prefix=None, name='Rigged_Model', template='HUMAN', voxel_res=40, exclude=None, keep_originals=False, weld_tol=0.0, bake_crevice_ao=True):")
        )
        val emitCount = Regex("""'bake_crevice_ao':\s*bool\(bake_crevice_ao\)""").findAll(cpp).count()
        assertEquals("Both join_parts and auto_rig_assembly must emit bake_crevice_ao", 2, emitCount)
    }

    @Test
    fun uiNumericAndDialogGuardsPresentInSource() {
        val root = projectRoot()
        val overlay = File(root, "app/src/main/java/com/example/ui/components/StudioOverlayBars.kt").readText()
        val phaseD2 = File(root, "app/src/main/java/com/example/ui/screens/PhaseD2StudioCards.kt").readText()
        val matStrip = File(root, "app/src/main/java/com/example/ui/screens/MaterialStripPanel.kt").readText()
        val charCreator = File(root, "app/src/main/java/com/example/ui/screens/CharacterCreatorScreen.kt").readText()
        val inspector = File(root, "app/src/main/java/com/example/ui/screens/InspectorPanel.kt").readText()

        assertTrue("StudioOverlayBars must guard numeric input with isFinite()", overlay.contains("isFinite()"))
        assertTrue("StudioOverlayBars must disable OK button when invalid", overlay.contains("enabled = isValueValid"))
        assertTrue("PhaseD2StudioCards must guard dx/dy/dz/deg with isFinite()", phaseD2.contains("takeIf { it.isFinite() }"))
        assertTrue("MaterialStripPanel must guard dialogs with isNotBlank()", matStrip.contains("enabled = nameDraft.isNotBlank()"))
        assertFalse("CharacterCreatorScreen must not contain force-unwrap !!", charCreator.contains("!!"))
        assertFalse("InspectorPanel must not contain force-unwrap !!", inspector.contains("!!"))
    }

    @Test
    fun linterExcludesDegenerateNanMeshesFromContactGraphAndFloatingChecks() {
        val goodGroundBox = SceneNode(
            name = "Prop_Box",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(0f, 0.5f, 0f)),
            mesh = PrimitiveMeshFactory.createCube(1f)
        )
        val nanMesh = MeshData(
            vertices = floatArrayOf(Float.NaN, 5f, 0f, 0f, 5f, 1f, 1f, 5f, 0f),
            normals = floatArrayOf(0f, 1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f),
            uvs = floatArrayOf(0f, 0f, 0f, 1f, 1f, 0f),
            indices = intArrayOf(0, 1, 2)
        )
        val corruptNode = SceneNode(
            name = "Bad_Nan",
            nodeType = NodeType.MESH,
            transform = Transform3D(position = Vec3(0f, 2f, 0f)),
            mesh = nanMesh
        )
        val report = SceneCraftsmanshipLinter.lint(
            SceneDocument(nodes = listOf(goodGroundBox, corruptNode)),
            profile = LintProfile.STRICT
        )
        assertTrue(
            "Corrupt NaN mesh must emit DEGENERATE_MESH",
            report.findings.any { it.code == "DEGENERATE_MESH" && it.target == "Bad_Nan" }
        )
        assertFalse(
            "Corrupt NaN mesh must NOT emit spurious FLOATING_PART",
            report.findings.any { it.code == "FLOATING_PART" && it.target == "Bad_Nan" }
        )
        assertEquals("Only valid Prop_Box should enter connected-component BFS", 1, report.connectedComponents)
        assertTrue("Contacts must not reference degenerate Bad_Nan", report.contacts.none { it.partA == "Bad_Nan" || it.partB == "Bad_Nan" })
    }

    @Test
    fun timelineAudioManagerRemovesForceUnwrapAndGuardsMediaPlayerStateQueries() {
        val src = File(projectRoot(), "app/src/main/java/com/example/engine/audio/TimelineAudioManager.kt").readText()
        assertFalse("TimelineAudioManager must not contain mediaPlayer!!", src.contains("mediaPlayer!!"))
        assertTrue("TimelineAudioManager must guard mp.duration with runCatching", src.contains("runCatching { mp.duration.toLong() }"))
        assertTrue("TimelineAudioManager must guard mp.isPlaying with runCatching", src.contains("runCatching { mp.isPlaying }"))
        assertTrue("TimelineAudioManager must guard mp.currentPosition with runCatching", src.contains("runCatching { mp.currentPosition }"))
    }
}
