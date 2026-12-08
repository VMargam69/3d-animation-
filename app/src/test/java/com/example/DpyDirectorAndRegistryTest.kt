package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.SceneSerializer
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LightType
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.DraftRigScriptTemplates
import com.example.engine.scripting.ScriptCommand
import com.example.viewmodel.StudioAppViewModel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DpyDirectorAndRegistryTest {

    @Test
    fun registryIsSelfEnforcingTwoWaySyncedWithEngineAndDynamicPrompt() {
        // 1. No duplicate ops in DpyApiRegistry.allCommands
        assertEquals(
            "Duplicate op detected in DpyApiRegistry.allCommands",
            DpyApiRegistry.allCommands.size,
            DpyApiRegistry.allOps.size
        )
        assertEquals("Expected all 170 registered dpy director commands", 170, DpyApiRegistry.allOps.size)

        // 2. Strict 2-way equality between DpyApiRegistry and DraftRigScriptEngine
        val missingInRegistry = DraftRigScriptEngine.SUPPORTED_OPS - DpyApiRegistry.allOps
        val missingInEngine = DpyApiRegistry.allOps - DraftRigScriptEngine.SUPPORTED_OPS
        assertTrue("Ops missing in DpyApiRegistry: $missingInRegistry", missingInRegistry.isEmpty())
        assertTrue("Ops missing in DraftRigScriptEngine: $missingInEngine", missingInEngine.isEmpty())

        // 3. Every registered op is actually accepted by DraftRigScriptEngine.applyCommands (never hits Unsupported)
        val probeScene = SceneDocument()
        for (op in DpyApiRegistry.allOps) {
            val res = DraftRigScriptEngine.applyCommands(
                probeScene,
                listOf(ScriptCommand(op, JSONObject().put("op", op)))
            )
            assertFalse(
                "Op '$op' hit Unsupported branch in DraftRigScriptEngine!",
                res.error.contains("Unsupported dpy command")
            )
        }

        // 4. Dynamic AI Story Prompt Helper pulls live enums, 166+ catalog presets, and all registered commands
        val prompt = DpyApiRegistry.buildDynamicAiStoryPrompt()
        assertEquals(prompt, DraftRigScriptTemplates.AI_PROMPT_HELPER)
        val expectedTokens = listOf(
            "VILLAGE_SUNSET",
            "BRIGHT_DAYLIGHT",
            "FLOWER_PETALS",
            "HANDHELD",
            "MANGO",
            "KALASH",
            "TWIST",
            "fb_namaskar",
            "fb_gods_ashirwaad",
            "fb_walk",
            "set_green_screen",
            "apply_preset",
            "pose_bone",
            "set_expression",
            "set_speaker",
            "set_camera_fov",
            "camera_roll",
            "parent",
            "set_visibility",
            "keyframe_transform",
            "bake_physics",
            "bake_ragdoll"
        )
        for (token in expectedTokens) {
            assertTrue("Dynamic AI prompt missing '$token'", prompt.contains(token))
        }
    }

    @Test
    fun desiVillageStoryTemplateDirectsFullAtomicScene() {
        val tpl = DraftRigScriptTemplates.ALL.firstOrNull { it.id == "desi_village_story" }
        assertNotNull("A-to-Z Desi Village Story template must exist", tpl)

        val res = DraftRigScriptEngine.runScript(SceneDocument(), tpl!!.code)
        assertTrue("Desi Village Story template failed: ${res.error}", res.ok)
        assertEquals(180, res.scene.timeline.totalFrames)
        assertEquals(30, res.scene.timeline.fps)
        assertEquals(SkyEnvironmentPreset.VILLAGE_SUNSET, res.scene.skyConfig.preset)
        assertFalse(res.scene.skyConfig.greenScreenEnabled)

        val aarav = res.scene.nodes.firstOrNull { it.name == "Aarav" }
        val maya = res.scene.nodes.firstOrNull { it.name == "Maya" }
        assertNotNull("Aarav character must be spawned", aarav)
        assertNotNull("Maya character must be spawned", maya)
        assertEquals(NodeType.CHARACTER, aarav!!.nodeType)
        assertEquals(NodeType.CHARACTER, maya!!.nodeType)
        assertEquals(11, aarav.skeleton?.bones?.size)
        assertEquals(11, maya.skeleton?.bones?.size)

        // Animation & expression clips on Aarav and Maya
        val aaravClips = res.scene.timeline.clips.filter { it.targetNodeId == aarav.id }
        val mayaClips = res.scene.timeline.clips.filter { it.targetNodeId == maya.id }
        assertTrue("Aarav should have fb_walk clip", aaravClips.any { it.presetId == "fullbody:fb_walk" })
        assertTrue("Maya should have fb_namaskar clip", mayaClips.any { it.presetId == "fullbody:fb_namaskar" })
        assertTrue("Aarav should have modular expression clip", aaravClips.any { it.presetId.startsWith("modular:") })
        assertTrue("Maya should have modular speaking clip", mayaClips.any { it.presetId.contains("spk=YES") })

        // Environment props + 3D Title + GPU-instanced particles
        assertNotNull(res.scene.nodes.firstOrNull { it.name == "Village_Mango" })
        assertNotNull(res.scene.nodes.firstOrNull { it.name == "Temple_Kalash" })
        val titleNode = res.scene.nodes.firstOrNull { it.name == "Story_Title" }
        assertNotNull(titleNode)
        assertEquals(NodeType.TEXT_3D, titleNode!!.nodeType)
        assertEquals("DESI VILLAGE", titleNode.textData?.text)
        assertTrue("Expected >= 24 flower petal particle nodes", res.scene.nodes.count { it.name.startsWith("Flower Petals_") } >= 24)

        // Two director cameras + Look-At + Smooth Blend camera cuts
        val wideCam = res.scene.nodes.firstOrNull { it.name == "Wide_Cam" }
        val closeCam = res.scene.nodes.firstOrNull { it.name == "Close_Cam" }
        assertNotNull(wideCam)
        assertNotNull(closeCam)
        assertEquals(true, wideCam!!.camera?.isActive)
        assertEquals(false, closeCam!!.camera?.isActive)
        assertEquals(aarav.id, wideCam.camera?.lookAtTargetNodeId)
        assertEquals(1.2f, wideCam.camera?.lookAtHeightOffset ?: 0f, 1e-3f)
        assertEquals(maya.id, closeCam.camera?.lookAtTargetNodeId)
        assertEquals(true, closeCam.camera?.followTargetOffset)
        assertEquals(1.35f, closeCam.camera?.lookAtHeightOffset ?: 0f, 1e-3f)

        assertEquals(2, res.scene.timeline.cameraCuts.size)
        assertEquals(0, res.scene.timeline.cameraCuts[0].frame)
        assertEquals(85, res.scene.timeline.cameraCuts[1].frame)
        assertEquals(20, res.scene.timeline.cameraCuts[1].blendFrames)
    }

    @Test
    fun stageGreenScreenLightsTextAndSerializerRoundTrip() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.set_timeline(total_frames=240, fps=24)
            dpy.set_sky("NIGHT_MOON")
            dpy.set_green_screen(True)
            dpy.add_light("SPOT", "Rim_Spot", x=-3.0, y=5.0, z=-2.0, color="#38BDF8", intensity=2.4)
            dpy.add_text3d("NAMASTE", name="Banner_3D", x=0.0, y=2.8, z=0.0, color="#F59E0B", scale=1.25)
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Stage script failed: ${res.error}", res.ok)
        assertEquals(240, res.scene.timeline.totalFrames)
        assertEquals(24, res.scene.timeline.fps)
        assertEquals(SkyEnvironmentPreset.NIGHT_MOON, res.scene.skyConfig.preset)
        assertTrue(res.scene.skyConfig.greenScreenEnabled)

        // Green screen disables fog, horizon hills & studio grid and outputs pure #00FF00 clear color
        val resolvedSky = SkyEnvironmentManager.resolveEffectiveSkyConfig(res.scene.skyConfig, res.scene.backdropPreset)
        assertTrue(resolvedSky.greenScreenEnabled)
        val lit = SkyEnvironmentManager.evaluateLighting(resolvedSky)
        assertFalse(lit.fogEnabled)
        assertFalse(lit.showHorizonHills)
        assertFalse(lit.showStudioGrid)
        assertEquals(0.0f, lit.skyClearColorLinear[0], 1e-4f)
        assertEquals(1.0f, lit.skyClearColorLinear[1], 1e-4f)
        assertEquals(0.0f, lit.skyClearColorLinear[2], 1e-4f)

        val spot = res.scene.nodes.firstOrNull { it.name == "Rim_Spot" }
        assertNotNull(spot)
        assertEquals(NodeType.LIGHT, spot!!.nodeType)
        assertEquals(LightType.SPOT, spot.light?.lightType)
        assertEquals(2.4f, spot.light?.intensity ?: 0f, 1e-3f)

        val textNode = res.scene.nodes.firstOrNull { it.name == "Banner_3D" }
        assertNotNull(textNode)
        assertEquals(NodeType.TEXT_3D, textNode!!.nodeType)
        assertEquals(1.25f, textNode.transform.scale.x, 1e-3f)
        assertTrue((textNode.mesh?.triangleCount ?: 0) > 0)

        // Verify SceneSerializer round-trip preserves greenScreenEnabled
        val serialized = SceneSerializer.serializeScene(res.scene)
        val deserialized = SceneSerializer.deserializeScene(serialized)
        assertTrue("greenScreenEnabled must survive JSON serialization", deserialized.skyConfig.greenScreenEnabled)
        assertEquals(SkyEnvironmentPreset.NIGHT_MOON, deserialized.skyConfig.preset)
    }

    @Test
    fun charactersActingHierarchyKeyframesCameraAndPhysicsBake() {
        val script = """
            import dpy
            dpy.clear_scene()
            dpy.add_character("Hero", style="desi_hero", x=0.0, y=0.0, z=0.0, rot_y=15.0)
            dpy.pose_bone("Hero", "head", rx=12.0, ry=-18.0, rz=5.0, frame=10)
            dpy.set_expression("Hero", mood="ANGRY", start_frame=0, duration=60)
            dpy.set_speaker("Hero")

            dpy.add_primitive("cylinder", "Prop_Staff", x=0.2, y=1.0, z=0.0, sx=0.08, sy=1.4, sz=0.08, color="#92400E")
            dpy.parent("Prop_Staff", "Hero", "r_forearm")
            dpy.set_visibility("Prop_Staff", False, frame=30)
            dpy.keyframe_transform("Prop_Staff", frame=15, x=0.3, y=1.2, z=0.1, rx=10.0, ry=25.0, rz=0.0, sx=1.1, sy=1.2, sz=1.1)

            dpy.add_camera("Dir_Cam", x=0.0, y=2.0, z=5.5, fov=45.0, make_active=True)
            dpy.set_camera_fov("Dir_Cam", fov=28.0, frame=40)
            dpy.camera_roll("Dir_Cam", deg=-12.5)

            dpy.add_primitive("sphere", "Fall_Ball", x=2.0, y=4.0, z=0.0, sx=0.6, sy=0.6, sz=0.6, color="#38BDF8")
            dpy.set_physics("Fall_Ball", dynamic=True, mass=1.5, bounciness=0.5)
            dpy.bake_physics(start_frame=0, end_frame=20)
            dpy.bake_ragdoll("Hero", impulse=4.0, start_frame=40, end_frame=60)
        """.trimIndent()

        val res = DraftRigScriptEngine.runScript(SceneDocument(), script)
        assertTrue("Director feature script failed: ${res.error}", res.ok)

        val hero = res.scene.nodes.first { it.name == "Hero" }
        val staff = res.scene.nodes.first { it.name == "Prop_Staff" }
        val dirCam = res.scene.nodes.first { it.name == "Dir_Cam" }
        val ball = res.scene.nodes.first { it.name == "Fall_Ball" }

        // Bone pose + speaker routing + expression
        val headKf = res.scene.timeline.keyframes.firstOrNull {
            it.targetNodeId == hero.id && it.targetBoneId == "head" && it.frame == 10 && it.property == KeyframeProperty.BONE_ROTATION
        }
        assertNotNull("Expected head bone keyframe at frame 10", headKf)
        assertEquals(hero.id, res.scene.audioTrack?.lipSyncTargetNodeId)
        assertTrue(res.scene.timeline.clips.any { it.targetNodeId == hero.id && it.presetId.contains("expr_idle_angry") })

        // Hierarchy parenting + visibility + full transform keyframes
        assertEquals(hero.id, staff.parentId)
        assertEquals("r_forearm", staff.parentBoneId)
        val visKf = res.scene.timeline.keyframes.firstOrNull {
            it.targetNodeId == staff.id && it.frame == 30 && it.property == KeyframeProperty.VISIBILITY
        }
        assertNotNull(visKf)
        assertEquals(false, visKf!!.boolValue)
        assertTrue(res.scene.timeline.keyframes.any { it.targetNodeId == staff.id && it.frame == 15 && it.property == KeyframeProperty.POSITION })
        assertTrue(res.scene.timeline.keyframes.any { it.targetNodeId == staff.id && it.frame == 15 && it.property == KeyframeProperty.ROTATION })
        assertTrue(res.scene.timeline.keyframes.any { it.targetNodeId == staff.id && it.frame == 15 && it.property == KeyframeProperty.SCALE })

        // Camera FOV keyframe + Dutch roll
        assertEquals(-12.5f, dirCam.camera?.dutchRollDeg ?: 0f, 1e-3f)
        val fovKf = res.scene.timeline.keyframes.firstOrNull {
            it.targetNodeId == dirCam.id && it.frame == 40 && it.property == KeyframeProperty.CAMERA_FOV
        }
        assertNotNull(fovKf)
        assertEquals(28.0f, fovKf!!.floatValue, 1e-3f)

        // Rigid-body physics bake + Ragdoll bake keyframes
        assertTrue("Expected baked rigid-body keyframes for Fall_Ball",
            res.scene.timeline.keyframes.count { it.targetNodeId == ball.id && it.property == KeyframeProperty.POSITION } >= 5)
        assertTrue("Expected baked ragdoll bone keyframes for Hero",
            res.scene.timeline.keyframes.count { it.targetNodeId == hero.id && it.property == KeyframeProperty.BONE_ROTATION } >= 20)

        // set_speaker(None) resets speaker routing back to ALL (null)
        val resetRes = DraftRigScriptEngine.runScript(res.scene, "import dpy\ndpy.set_speaker(None)")
        assertTrue(resetRes.ok)
        assertNull(resetRes.scene.audioTrack?.lipSyncTargetNodeId)
    }

    @Test
    fun viewModelRunDirectorScriptRevertsCleanlyOnSingleUndo() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        val baseline = vm.uiState.value.scene

        val tpl = DraftRigScriptTemplates.ALL.first { it.id == "desi_village_story" }
        vm.runDraftRigScript(tpl.code)

        val deadline = System.currentTimeMillis() + 5000L
        while (vm.uiState.value.isScriptRunning && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val afterRun = vm.uiState.value.scene
        assertNull("Director script should succeed with zero errors", vm.uiState.value.lastScriptError)
        assertEquals(SkyEnvironmentPreset.VILLAGE_SUNSET, afterRun.skyConfig.preset)
        assertTrue(afterRun.nodes.any { it.name == "Aarav" })
        assertTrue(afterRun.timeline.clips.isNotEmpty())

        // 1-tap Undo reverts the entire directed story cleanly
        vm.undo()
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val afterUndo = vm.uiState.value.scene
        assertEquals(baseline.nodes.size, afterUndo.nodes.size)
        assertEquals(baseline.skyConfig, afterUndo.skyConfig)
        assertEquals(baseline.timeline.clips.size, afterUndo.timeline.clips.size)
        assertEquals(baseline.timeline.cameraCuts.size, afterUndo.timeline.cameraCuts.size)
    }
}
