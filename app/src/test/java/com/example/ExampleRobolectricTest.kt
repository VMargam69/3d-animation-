package com.example

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SceneSerializer
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.EyeblinkMode
import com.example.engine.animation.ModularActionEngine
import com.example.engine.animation.ModularControlSelection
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
}
