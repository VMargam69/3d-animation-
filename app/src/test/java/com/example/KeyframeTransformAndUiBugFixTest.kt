package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.viewmodel.StudioAppViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeyframeTransformAndUiBugFixTest {

    private fun setupViewModelWithCubeAtOrigin(): Pair<StudioAppViewModel, String> {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = StudioAppViewModel(app)
        vm.addPrimitive(PrimitiveKind.CUBE)
        val nodeId = vm.uiState.value.selectedNodeId
        assertNotNull("Expected newly added cube to be selected", nodeId)
        vm.scrubToFrame(0f)
        vm.updateSelectedTransform(
            Transform3D(
                position = Vec3(0f, 0.5f, 0f),
                rotation = Vec3(0f, 0f, 0f),
                scale = Vec3(1f, 1f, 1f)
            )
        )
        // Insert Frame 0 keyframe (Auto-Key remains OFF to reproduce real-device bug)
        assertFalse("Auto-key should default to false", vm.uiState.value.scene.timeline.autoKey)
        vm.insertKeyframeAtCurrentFrame()
        return vm to nodeId!!
    }

    @Test
    fun moveKeyframeAtFrame24SticksInterpolatesAndSupportsUndoRedo() {
        val (vm, nodeId) = setupViewModelWithCubeAtOrigin()

        // Scrub to Frame 24 and move cube to (2.0, 0.5, 0.0)
        vm.scrubToFrame(24f)
        vm.beginGestureUndoSnapshot()
        vm.updateSelectedTransform(
            Transform3D(
                position = Vec3(2.0f, 0.5f, 0.0f),
                rotation = Vec3(0f, 0f, 0f),
                scale = Vec3(1f, 1f, 1f)
            )
        )

        val scene = vm.uiState.value.scene
        val eval0 = AnimationEvaluator.evaluate(scene, 0f).nodeStates[nodeId]!!.transform
        val eval12 = AnimationEvaluator.evaluate(scene, 12f).nodeStates[nodeId]!!.transform
        val eval24 = AnimationEvaluator.evaluate(scene, 24f).nodeStates[nodeId]!!.transform

        assertEquals(0.0f, eval0.position.x, 0.001f)
        assertEquals(0.5f, eval0.position.y, 0.001f)
        assertEquals(1.0f, eval12.position.x, 0.001f)
        assertEquals(2.0f, eval24.position.x, 0.001f)

        // Verify Undo reverts Frame 24 move cleanly and Redo restores it
        vm.undo()
        val eval24AfterUndo = AnimationEvaluator.evaluate(vm.uiState.value.scene, 24f).nodeStates[nodeId]!!.transform
        assertEquals(0.0f, eval24AfterUndo.position.x, 0.001f)

        vm.redo()
        val eval24AfterRedo = AnimationEvaluator.evaluate(vm.uiState.value.scene, 24f).nodeStates[nodeId]!!.transform
        assertEquals(2.0f, eval24AfterRedo.position.x, 0.001f)
    }

    @Test
    fun rotateKeyframeAtFrame24SticksAndInterpolatesMidpoint() {
        val (vm, nodeId) = setupViewModelWithCubeAtOrigin()

        vm.scrubToFrame(24f)
        vm.beginGestureUndoSnapshot()
        vm.updateSelectedTransform(
            Transform3D(
                position = Vec3(0f, 0.5f, 0f),
                rotation = Vec3(0f, 90f, 0f),
                scale = Vec3(1f, 1f, 1f)
            )
        )

        val scene = vm.uiState.value.scene
        val eval0 = AnimationEvaluator.evaluate(scene, 0f).nodeStates[nodeId]!!.transform
        val eval12 = AnimationEvaluator.evaluate(scene, 12f).nodeStates[nodeId]!!.transform
        val eval24 = AnimationEvaluator.evaluate(scene, 24f).nodeStates[nodeId]!!.transform

        assertEquals(0.0f, eval0.rotation.y, 0.01f)
        assertEquals(45.0f, eval12.rotation.y, 0.01f)
        assertEquals(90.0f, eval24.rotation.y, 0.01f)
    }

    @Test
    fun scaleKeyframeAtFrame24SticksAndInterpolatesMidpoint() {
        val (vm, nodeId) = setupViewModelWithCubeAtOrigin()

        vm.scrubToFrame(24f)
        vm.beginGestureUndoSnapshot()
        vm.updateSelectedTransform(
            Transform3D(
                position = Vec3(0f, 0.5f, 0f),
                rotation = Vec3(0f, 0f, 0f),
                scale = Vec3(2f, 2f, 2f)
            )
        )

        val scene = vm.uiState.value.scene
        val eval0 = AnimationEvaluator.evaluate(scene, 0f).nodeStates[nodeId]!!.transform
        val eval12 = AnimationEvaluator.evaluate(scene, 12f).nodeStates[nodeId]!!.transform
        val eval24 = AnimationEvaluator.evaluate(scene, 24f).nodeStates[nodeId]!!.transform

        assertEquals(1.0f, eval0.scale.x, 0.001f)
        assertEquals(1.5f, eval12.scale.x, 0.001f)
        assertEquals(2.0f, eval24.scale.x, 0.001f)
        assertEquals(2.0f, eval24.scale.y, 0.001f)
        assertEquals(2.0f, eval24.scale.z, 0.001f)
    }

    @Test
    fun gizmoDragAtFrame24AppliesDeltaFromEvaluatedFrameNotStaleFrame0() {
        val (vm, nodeId) = setupViewModelWithCubeAtOrigin()

        // First move at Frame 24 to x = 2.0 (base node.transform at Frame 0 remains x = 0.0)
        vm.scrubToFrame(24f)
        vm.updateSelectedTransform(
            Transform3D(
                position = Vec3(2.0f, 0.5f, 0f),
                rotation = Vec3(0f, 30f, 0f),
                scale = Vec3(2f, 2f, 2f)
            )
        )

        // Verify base node.transform at Frame 0 was NOT clobbered
        val baseNode = vm.uiState.value.scene.nodes.first { it.id == nodeId }
        assertEquals(0.0f, baseNode.transform.position.x, 0.001f)

        // Drag Move gizmo by +0.5 on X at Frame 24 -> must become 2.5 (NOT 0.5!)
        vm.beginGestureUndoSnapshot()
        vm.applyGizmoDrag(
            axis = GizmoAxisHit.X,
            tool = TransformTool.MOVE,
            worldDelta = Vec3(0.5f, 0f, 0f),
            dpDx = 20f,
            dpDy = 0f
        )
        val afterMove = AnimationEvaluator.evaluate(vm.uiState.value.scene, 24f).nodeStates[nodeId]!!.transform
        assertEquals(2.5f, afterMove.position.x, 0.001f)

        // Drag Rotate gizmo by +15 deg on Y at Frame 24 -> must become 45 deg (NOT 15 deg!)
        vm.applyGizmoDrag(
            axis = GizmoAxisHit.Y,
            tool = TransformTool.ROTATE,
            worldDelta = Vec3.ZERO,
            dpDx = 0f,
            dpDy = 0f,
            rotateAngleDeg = 15f
        )
        val afterRotate = AnimationEvaluator.evaluate(vm.uiState.value.scene, 24f).nodeStates[nodeId]!!.transform
        assertEquals(45.0f, afterRotate.rotation.y, 0.1f)

        // Drag Scale gizmo positively on X at Frame 24 -> must grow above 2.0 (NOT reset to 1.0!)
        vm.applyGizmoDrag(
            axis = GizmoAxisHit.X,
            tool = TransformTool.SCALE,
            worldDelta = Vec3(0.5f, 0f, 0f),
            dpDx = 12f,
            dpDy = 0f
        )
        val afterScale = AnimationEvaluator.evaluate(vm.uiState.value.scene, 24f).nodeStates[nodeId]!!.transform
        assertTrue("Scale X at Frame 24 must grow strictly above 2.0f, was ${afterScale.scale.x}", afterScale.scale.x > 2.05f)

        // Verify + Key at midpoint Frame 12 captures evaluated interpolated position (1.25f) instead of snapping to Frame 0
        vm.scrubToFrame(12f)
        vm.insertKeyframeAtCurrentFrame()
        val kf12 = vm.uiState.value.scene.timeline.keyframes.firstOrNull {
            it.targetNodeId == nodeId && it.frame == 12 && it.property == KeyframeProperty.POSITION
        }
        assertNotNull("Expected + Key to insert Frame 12 POSITION keyframe", kf12)
        assertEquals(1.25f, kf12!!.vec3Value.x, 0.001f)
    }

    @Test
    fun entireUiDirectoryContainsZeroBlurCallsAndUsesSeamlessDockedPanels() {
        val uiRoot = listOf(
            File("src/main/java/com/example/ui"),
            File("app/src/main/java/com/example/ui")
        ).firstOrNull { it.exists() && it.isDirectory }
        assertNotNull("UI source directory must exist for static audit", uiRoot)

        val ktFiles = uiRoot!!.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue("Expected UI Kotlin files to audit", ktFiles.size >= 10)

        for (file in ktFiles) {
            val text = file.readText()
            assertFalse(
                "${file.name} must NEVER call .blur() to preserve 60 FPS on low-RAM devices",
                text.contains(".blur(")
            )
            assertFalse(
                "${file.name} must NEVER import androidx.compose.ui.draw.blur",
                text.contains("androidx.compose.ui.draw.blur")
            )
        }

        // Verify docked edge panels use RectangleShape + showBorder = false (zero rounded corner seam artifacts)
        val dockedPanelNames = listOf("InspectorPanel.kt", "SceneOutlinerPanel.kt", "TimelinePanel.kt")
        for (name in dockedPanelNames) {
            val file = ktFiles.firstOrNull { it.name == name }
            assertNotNull("Expected $name in UI directory", file)
            val src = file!!.readText()
            assertTrue("$name must dock edge-to-edge using RectangleShape", src.contains("shape = RectangleShape"))
            assertTrue("$name must disable 4-side outer border via showBorder = false", src.contains("showBorder = false"))
        }

        // Verify EditorScreen applies StudioGlassSheetContainer across modal sheets
        val editorFile = ktFiles.first { it.name == "EditorScreen.kt" }
        val editorSrc = editorFile.readText()
        assertTrue(
            "EditorScreen.kt must wrap modal sheets in StudioGlassSheetContainer",
            editorSrc.contains("StudioGlassSheetContainer(")
        )
    }
}
