package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EyeblinkMode
import com.example.engine.animation.FullBodyAnimationCatalog
import com.example.engine.animation.ModularActionEngine
import com.example.engine.animation.ModularControlSelection
import com.example.engine.animation.PreviewAngleTab
import com.example.engine.animation.SpeakingMode
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.MeshEditingOps
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TimelineState
import com.example.engine.model.Vec3
import com.example.viewmodel.EditorModalSheet
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("DraftRig 3D", appName)
    }

    @Test
    fun `primitive mesh editing extrude inset and subdivide mutate real 3d geometry`() {
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        assertEquals(24, cube.vertexCount)
        assertEquals(12, cube.triangleCount)

        val extruded = MeshEditingOps.extrudeFace(cube, 0, 0.35f)
        assertEquals(27, extruded.vertexCount)
        assertEquals(18, extruded.triangleCount)

        val inset = MeshEditingOps.insetFace(cube, 0, 0.25f)
        assertEquals(27, inset.vertexCount)

        val subdivided = MeshEditingOps.subdivideMesh(cube)
        assertEquals(48, subdivided.triangleCount)
    }

    @Test
    fun `rigged character evaluates keyframes and serializes cleanly`() {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "Test Rig"))
        assertTrue((hero.skeleton?.bones?.size ?: 0) >= 11)
        assertTrue((hero.mesh?.vertexCount ?: 0) > 100)

        val kfs = listOf(
            Keyframe(targetNodeId = hero.id, frame = 0, property = KeyframeProperty.POSITION, vec3Value = Vec3(0f, 0f, 0f), interpolation = InterpolationType.LINEAR),
            Keyframe(targetNodeId = hero.id, frame = 10, property = KeyframeProperty.POSITION, vec3Value = Vec3(10f, 0f, 0f), interpolation = InterpolationType.LINEAR)
        )
        val doc = SceneDocument(
            projectName = "Test Scene",
            nodes = listOf(hero),
            timeline = TimelineState(keyframes = kfs)
        )
        val midEval = AnimationEvaluator.evaluate(doc, 5f)
        assertEquals(5.0f, midEval.nodeStates[hero.id]!!.transform.position.x, 0.05f)

        val serialized = SceneSerializer.serializeScene(doc)
        val restored = SceneSerializer.deserializeScene(serialized)
        assertEquals("Test Scene", restored.projectName)
        assertEquals(1, restored.nodes.size)
        assertEquals(hero.mesh!!.vertexCount, restored.nodes.first().mesh!!.vertexCount)
        assertEquals(hero.skeleton!!.bones.size, restored.nodes.first().skeleton!!.bones.size)
    }

    @Test
    fun `scene serializer round-trips full modular scene and survives corrupted base64`() {
        val hero = CharacterMeshBuilder.buildRiggedCharacterNode(CharacterBuildSpec(name = "RoundTripHero"))
        val light = SceneNode(
            id = "key_light",
            name = "Sun",
            nodeType = NodeType.LIGHT,
            light = LightData(lightType = LightType.DIRECTIONAL, intensity = 1.6f)
        )
        val clip = AnimationClipTrack(
            targetNodeId = hero.id,
            clipName = "Custom Mix",
            presetId = ModularActionEngine.encodeSelection(
                ModularControlSelection(
                    speakingMode = SpeakingMode.YES,
                    expressionId = "expr_fear",
                    handPartId = "hand_namaskar",
                    legPartId = "leg_walk",
                    speed = 1.4f,
                    intensity = 1.2f,
                    crossFadeSec = 0.35f
                )
            )
        )
        val fullDoc = SceneDocument(
            projectName = "FullAuditScene",
            nodes = listOf(hero, light),
            timeline = TimelineState(clips = listOf(clip))
        )
        val json = SceneSerializer.serializeScene(fullDoc)
        val decodedDoc = SceneSerializer.deserializeScene(json)
        assertEquals("FullAuditScene", decodedDoc.projectName)
        assertEquals(2, decodedDoc.nodes.size)
        assertEquals(1, decodedDoc.timeline.clips.size)
        val restoredSel = ModularActionEngine.decodeSelection(decodedDoc.timeline.clips.first().presetId)!!
        assertEquals(1.4f, restoredSel.speed, 0.01f)
        assertEquals(1.2f, restoredSel.intensity, 0.01f)
        assertEquals(0.35f, restoredSel.crossFadeSec, 0.01f)

        // Corrupted Base64 payload must never crash deserialization
        val corruptedJson = json.replace("\"verticesB64\":\"", "\"verticesB64\":\"%%%CORRUPT%%%")
        val recovered = runCatching { SceneSerializer.deserializeScene(corruptedJson) }
        assertTrue("Deserializer must survive corrupted Base64 payloads gracefully", recovered.isSuccess)
    }

    @Test
    fun `modular control live preview cancels cleanly and apply commits single undo snapshot`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        // Populate a target mesh in the scene first
        vm.addPrimitive(PrimitiveKind.CUBE)
        val baselineClips = vm.uiState.value.scene.timeline.clips

        // 1. Open Control modal + live preview + Cancel must leave scene clips & undo depth untouched
        vm.openModal(EditorModalSheet.ACTION_CONTROL)
        vm.beginModularControlPreview()
        vm.updateModularControlPreview(
            ModularControlSelection(
                speakingMode = SpeakingMode.YES,
                expressionId = "expr_laugh_face",
                handPartId = "hand_namaskar",
                legPartId = "leg_walk",
                speed = 1.5f
            )
        )
        assertEquals("Live preview should temporarily inject modular clip", baselineClips.size + 1, vm.uiState.value.scene.timeline.clips.size)

        vm.cancelModularControlPreview()
        assertEquals("Cancel must restore exact pre-modal clips", baselineClips, vm.uiState.value.scene.timeline.clips)
        assertEquals(EditorModalSheet.NONE, vm.uiState.value.activeModal)

        // 2. Open Control modal + multiple live previews + Apply must record EXACTLY ONE undo step
        vm.openModal(EditorModalSheet.ACTION_CONTROL)
        vm.beginModularControlPreview()
        vm.updateModularControlPreview(ModularControlSelection(handPartId = "hand_clapping"))
        vm.updateModularControlPreview(ModularControlSelection(handPartId = "hand_salute", legPartId = "leg_sitting"))
        val finalSelection = ModularControlSelection(
            speakingMode = SpeakingMode.AUTO_LIP_SYNC,
            eyeblinkMode = EyeblinkMode.ENABLE,
            expressionId = "expr_fear",
            handPartId = "hand_namaskar",
            legPartId = "leg_walk",
            speed = 1.25f,
            intensity = 1.15f,
            crossFadeSec = 0.3f
        )
        vm.applyModularControlSelection(finalSelection)

        assertEquals(EditorModalSheet.NONE, vm.uiState.value.activeModal)
        assertTrue("Apply must enable Undo", vm.uiState.value.canUndo)
        val appliedClip = vm.uiState.value.scene.timeline.clips.last()
        val decoded = ModularActionEngine.decodeSelection(appliedClip.presetId, appliedClip.durationFrames)!!
        assertEquals("expr_fear", decoded.expressionId)
        assertEquals(1.25f, decoded.speed, 0.01f)
        assertEquals(1.15f, decoded.intensity, 0.01f)

        // Single undo reverts all previews + applied selection back to exact pre-modal clips (without undoing the cube!)
        vm.undo()
        assertEquals("Single undo must restore exact pre-modal clips", baselineClips, vm.uiState.value.scene.timeline.clips)
        assertEquals("Single undo must preserve the node added prior to modal", 1, vm.uiState.value.scene.nodes.size)
        assertTrue("Redo must be available after undo", vm.uiState.value.canRedo)

        vm.redo()
        assertEquals(baselineClips.size + 1, vm.uiState.value.scene.timeline.clips.size)
        assertFalse(vm.uiState.value.canRedo)
    }

    @Test
    fun fullBodyLibraryPreviewAutoFaceUndoSerializerAndActionControlInterop() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = StudioAppViewModel(context.applicationContext as Application)

        // Add a character/mesh target with initial Y rotation = 15 deg
        vm.addPrimitive(PrimitiveKind.CUBE)
        val targetId = vm.uiState.value.selectedNodeId!!
        val initialNode = vm.uiState.value.scene.nodes.first { it.id == targetId }
        val initialRotY = initialNode.transform.rotation.y
        val baselineClips = vm.uiState.value.scene.timeline.clips

        // 1. Live Preview with Auto-Face SIDE (90 deg) + Cancel must restore BOTH clips and original Y rotation
        vm.openModal(EditorModalSheet.ANIMATION_LIBRARY)
        vm.beginFullBodyPreview()
        vm.updateFullBodyPreview("fb_namaskar", autoFaceAngleDeg = PreviewAngleTab.SIDE.yawDeg)

        val previewNode = vm.uiState.value.scene.nodes.first { it.id == targetId }
        assertEquals(90f, previewNode.transform.rotation.y, 0.01f)
        assertEquals(baselineClips.size + 1, vm.uiState.value.scene.timeline.clips.size)

        vm.cancelFullBodyPreview()
        val restoredNode = vm.uiState.value.scene.nodes.first { it.id == targetId }
        assertEquals("Cancel must restore original Y rotation", initialRotY, restoredNode.transform.rotation.y, 0.01f)
        assertEquals("Cancel must restore original clips", baselineClips, vm.uiState.value.scene.timeline.clips)
        assertEquals(EditorModalSheet.NONE, vm.uiState.value.activeModal)

        // 2. Preview multiple full-body clips + Apply 3/4 FRONT (45 deg) -> single Undo step
        vm.openModal(EditorModalSheet.ANIMATION_LIBRARY)
        vm.beginFullBodyPreview()
        vm.updateFullBodyPreview("fb_walk", autoFaceAngleDeg = PreviewAngleTab.FRONT.yawDeg)
        vm.updateFullBodyPreview("fb_sleeping_on_back", autoFaceAngleDeg = PreviewAngleTab.BACK.yawDeg)
        vm.applyFullBodyAnimation("fb_talking", autoFaceAngleDeg = PreviewAngleTab.THREE_QUARTER_FRONT.yawDeg)

        assertEquals(EditorModalSheet.NONE, vm.uiState.value.activeModal)
        assertEquals("fb_talking", vm.getActiveFullBodyAnimIdForSelected())
        val appliedNode = vm.uiState.value.scene.nodes.first { it.id == targetId }
        assertEquals(45f, appliedNode.transform.rotation.y, 0.01f)

        // 3. ActionControlSheet seamlessly pre-populates from active Full-Body clip
        val linkedModular = vm.getActiveModularSelectionForSelected()
        assertEquals(SpeakingMode.AUTO_LIP_SYNC, linkedModular.speakingMode)
        assertEquals("hand_talking", linkedModular.handPartId)

        // 4. SceneSerializer round-trip preserves Full-Body clip and character Y angle
        val json = SceneSerializer.serializeScene(vm.uiState.value.scene)
        val reloaded = SceneSerializer.deserializeScene(json)
        val reloadedClip = reloaded.timeline.clips.last()
        assertEquals(FullBodyAnimationCatalog.encodeClipId("fb_talking"), reloadedClip.presetId)
        assertEquals(45f, reloaded.nodes.first { it.id == targetId }.transform.rotation.y, 0.01f)

        // 5. Single Undo reverts BOTH the clip and the Auto-Face rotation back to exact pre-modal state
        vm.undo()
        assertEquals(baselineClips, vm.uiState.value.scene.timeline.clips)
        assertEquals(initialRotY, vm.uiState.value.scene.nodes.first { it.id == targetId }.transform.rotation.y, 0.01f)

        vm.redo()
        assertEquals("fb_talking", vm.getActiveFullBodyAnimIdForSelected())
        assertEquals(45f, vm.uiState.value.scene.nodes.first { it.id == targetId }.transform.rotation.y, 0.01f)
    }

    @Test
    fun fullBodyOneShotClipsPersistLoopFalseAndLoopingClipsPersistLoopTrue() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val vm = StudioAppViewModel(context.applicationContext as Application)
        vm.addPrimitive(PrimitiveKind.CUBE)

        // Apply one-shot animation -> clip.loop must be false
        vm.applyFullBodyAnimation("fb_fainting_collapse", autoFaceAngleDeg = PreviewAngleTab.FRONT.yawDeg)
        val faintClip = vm.uiState.value.scene.timeline.clips.last()
        assertEquals(FullBodyAnimationCatalog.encodeClipId("fb_fainting_collapse"), faintClip.presetId)
        assertFalse("One-shot fb_fainting_collapse must set loop=false on timeline track", faintClip.loop)

        // Round-trip through SceneSerializer
        val restored = SceneSerializer.deserializeScene(SceneSerializer.serializeScene(vm.uiState.value.scene))
        assertFalse("Deserialized one-shot clip must preserve loop=false", restored.timeline.clips.last().loop)

        // Apply looping expansion animation -> clip.loop must be true
        vm.applyFullBodyAnimation("fb_sprinting", autoFaceAngleDeg = PreviewAngleTab.SIDE.yawDeg)
        val sprintClip = vm.uiState.value.scene.timeline.clips.last()
        assertEquals(FullBodyAnimationCatalog.encodeClipId("fb_sprinting"), sprintClip.presetId)
        assertTrue("Looping fb_sprinting must set loop=true on timeline track", sprintClip.loop)
    }
}
