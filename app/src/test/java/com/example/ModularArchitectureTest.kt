package com.example

import android.content.ComponentCallbacks2
import com.example.engine.model.SceneDocument
import com.example.viewmodel.HistoryController
import com.example.viewmodel.StudioUiState
import com.example.viewmodel.TimelineController
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests verifying the modularized ViewModel controllers:
 * - [HistoryController]: bounded 25-step Undo/Redo stacks, redo invalidation, and memory-trim policies.
 * - [TimelineController]: playback & turntable lifecycle, scrubbing/stepping, and leak-free cancellation.
 */
class ModularArchitectureTest {

    private fun snapshot(index: Int): SceneDocument =
        SceneDocument(projectId = "scene_$index", projectName = "Snapshot $index")

    @Test
    fun historyControllerCapsUndoAt50AndPreservesLifoOrder() {
        val history = HistoryController()
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        for (i in 0 until 65) {
            history.pushUndo(snapshot(i))
        }

        assertEquals(HistoryController.MAX_UNDO_STEPS, history.undoStackSize)
        assertEquals(50, history.undoStackSize)
        assertEquals(0, history.redoStackSize)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)

        // Most recent snapshot (64) must pop first; oldest 15 (0..14) were evicted.
        val firstPopped = history.undo(snapshot(99))
        assertNotNull(firstPopped)
        assertEquals("scene_64", firstPopped!!.projectId)
        assertEquals(49, history.undoStackSize)
        assertEquals(1, history.redoStackSize)

        var lastPopped: SceneDocument? = firstPopped
        while (history.canUndo) {
            lastPopped = history.undo(snapshot(100))
        }
        assertEquals("scene_15", lastPopped?.projectId)
        assertEquals(0, history.undoStackSize)
        assertEquals(50, history.redoStackSize)
        assertNull(history.undo(snapshot(101)))
    }

    @Test
    fun historyControllerUndoRedoRoundTripAndClearsRedoOnNewPush() {
        val history = HistoryController()
        history.pushUndo(snapshot(1))
        history.pushUndo(snapshot(2))

        // Undo from state 3 -> restores 2, pushes 3 to redo
        val afterUndo1 = history.undo(snapshot(3))
        assertEquals("scene_2", afterUndo1?.projectId)
        assertEquals(1, history.undoStackSize)
        assertEquals(1, history.redoStackSize)

        // Undo from state 2 -> restores 1, pushes 2 to redo
        val afterUndo2 = history.undo(afterUndo1!!)
        assertEquals("scene_1", afterUndo2?.projectId)
        assertEquals(0, history.undoStackSize)
        assertEquals(2, history.redoStackSize)

        // Redo from state 1 -> restores 2, pushes 1 to undo without clearing redo
        val afterRedo1 = history.redo(afterUndo2!!)
        assertEquals("scene_2", afterRedo1?.projectId)
        assertEquals(1, history.undoStackSize)
        assertEquals(1, history.redoStackSize)

        // New edit push must clear remaining redo stack
        history.pushUndo(afterRedo1!!)
        assertEquals(2, history.undoStackSize)
        assertEquals(0, history.redoStackSize)
        assertFalse(history.canRedo)
        assertNull(history.redo(snapshot(999)))

        // Redo stack is also bounded to MAX_UNDO_STEPS
        for (i in 0 until 60) {
            history.pushRedo(snapshot(i))
        }
        assertEquals(HistoryController.MAX_UNDO_STEPS, history.redoStackSize)

        history.clear()
        assertEquals(0, history.undoStackSize)
        assertEquals(0, history.redoStackSize)
    }

    @Test
    @Suppress("DEPRECATION")
    fun historyControllerOnSystemTrimMemoryAppliesModerateAndCriticalLimits() {
        val history = HistoryController()

        // Unrelated trim level should be ignored
        for (i in 0 until 15) history.pushUndo(snapshot(i))
        history.pushRedo(snapshot(99))
        assertFalse(history.onSystemTrimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertEquals(15, history.undoStackSize)
        assertEquals(1, history.redoStackSize)

        // Moderate pressure: TRIM_MEMORY_RUNNING_LOW -> redo cleared, undo capped at 8
        assertTrue(history.onSystemTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(8, history.undoStackSize)
        assertEquals(0, history.redoStackSize)

        // Moderate pressure: TRIM_MEMORY_BACKGROUND -> redo cleared, undo capped at 8
        for (i in 15 until 25) history.pushUndo(snapshot(i))
        history.pushRedo(snapshot(100))
        assertTrue(history.onSystemTrimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertEquals(8, history.undoStackSize)
        assertEquals(0, history.redoStackSize)

        // Critical pressure: TRIM_MEMORY_RUNNING_CRITICAL -> redo cleared, undo capped at 3
        history.pushRedo(snapshot(101))
        assertTrue(history.onSystemTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
        assertEquals(3, history.undoStackSize)
        assertEquals(0, history.redoStackSize)

        // Critical pressure: TRIM_MEMORY_COMPLETE -> redo cleared, undo capped at 3
        for (i in 25 until 40) history.pushUndo(snapshot(i))
        history.pushRedo(snapshot(102))
        assertTrue(history.onSystemTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
        assertEquals(3, history.undoStackSize)
        assertEquals(0, history.redoStackSize)
    }

    @Test
    fun timelineControllerStartsAndStopsPlaybackCleanly() = runBlocking {
        val parentJob = SupervisorJob()
        val scope = CoroutineScope(parentJob + Dispatchers.Default)
        try {
            val state = MutableStateFlow(StudioUiState())
            val pauseCalls = AtomicInteger(0)
            val syncCalls = AtomicInteger(0)

            val controller = TimelineController(
                scope = scope,
                uiState = state,
                onOrbitTurntable = { _, _ -> },
                onSyncAudio = { _, _, _ -> syncCalls.incrementAndGet() },
                onPauseAudio = { pauseCalls.incrementAndGet() }
            )

            assertFalse(controller.isPlaybackActive)
            controller.togglePlayback()
            assertTrue(controller.isPlaybackActive)
            assertTrue(state.value.scene.timeline.isPlaying)

            // Let at least one frame tick execute
            delay(55L)
            assertTrue(syncCalls.get() >= 1)

            // Stopping playback cancels the job cleanly and pauses audio
            controller.stopPlayback()
            delay(30L)
            assertFalse(controller.isPlaybackActive)
            assertFalse(state.value.scene.timeline.isPlaying)
            assertTrue(pauseCalls.get() >= 1)
            assertTrue(parentJob.children.none { it.isActive })

            // Step frame clamps cleanly to timeline bounds
            controller.scrubToFrame(10f)
            assertEquals(10f, state.value.scene.timeline.currentFrame, 0.001f)
            controller.stepFrame(5)
            assertEquals(15f, state.value.scene.timeline.currentFrame, 0.001f)
            controller.stepFrame(-100)
            assertEquals(0f, state.value.scene.timeline.currentFrame, 0.001f)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun timelineControllerStartsAndStopsTurntableCleanly() = runBlocking {
        val parentJob = SupervisorJob()
        val scope = CoroutineScope(parentJob + Dispatchers.Default)
        try {
            val state = MutableStateFlow(StudioUiState())
            val orbitTicks = AtomicInteger(0)
            var lastNotification: String? = null

            val controller = TimelineController(
                scope = scope,
                uiState = state,
                onOrbitTurntable = { yaw, pitch ->
                    if (yaw > 0f && pitch == 0f) orbitTicks.incrementAndGet()
                },
                onNotify = { lastNotification = it }
            )

            assertFalse(controller.isTurntableActive)
            controller.toggleTurntable()
            assertTrue(controller.isTurntableActive)
            assertTrue(state.value.turntableMode)
            assertEquals("360° Turntable Showcase ON", lastNotification)

            delay(65L)
            assertTrue(orbitTicks.get() >= 1)

            controller.stopTurntable()
            delay(30L)
            assertFalse(controller.isTurntableActive)
            assertFalse(state.value.turntableMode)
            assertTrue(parentJob.children.none { it.isActive })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun timelineControllerStopAllCancelsPlaybackAndTurntableWithoutLeaks() = runBlocking {
        val parentJob = SupervisorJob()
        val scope = CoroutineScope(parentJob + Dispatchers.Default)
        try {
            val state = MutableStateFlow(StudioUiState())
            val controller = TimelineController(
                scope = scope,
                uiState = state,
                onOrbitTurntable = { _, _ -> }
            )

            controller.startPlayback()
            controller.toggleTurntable()
            assertTrue(controller.isPlaybackActive)
            assertTrue(controller.isTurntableActive)

            delay(40L)
            controller.stopAll()
            delay(30L)

            assertFalse(controller.isPlaybackActive)
            assertFalse(controller.isTurntableActive)
            assertFalse(state.value.scene.timeline.isPlaying)
            assertFalse(state.value.turntableMode)
            assertTrue(parentJob.children.none { it.isActive })
        } finally {
            scope.cancel()
        }
    }
}
