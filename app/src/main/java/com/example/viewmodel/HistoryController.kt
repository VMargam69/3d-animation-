package com.example.viewmodel

import android.content.ComponentCallbacks2
import com.example.engine.model.SceneDocument

/**
 * Manages bounded Undo/Redo scene history stacks and Android memory-pressure trimming
 * for [StudioAppViewModel].
 */
class HistoryController {

    companion object {
        const val MAX_UNDO_STEPS = 25
        private const val MODERATE_TRIM_UNDO_LIMIT = 8
        private const val CRITICAL_TRIM_UNDO_LIMIT = 3
    }

    private val undoStack = ArrayDeque<SceneDocument>()
    private val redoStack = ArrayDeque<SceneDocument>()

    val undoStackSize: Int
        get() = undoStack.size

    val redoStackSize: Int
        get() = redoStack.size

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    /**
     * Pushes a scene snapshot onto the undo stack (capped at [MAX_UNDO_STEPS]).
     * When [clearRedo] is true (default for new user edits), clears the redo history.
     */
    fun pushUndo(snapshot: SceneDocument, clearRedo: Boolean = true) {
        undoStack.addLast(snapshot)
        while (undoStack.size > MAX_UNDO_STEPS) {
            undoStack.removeFirst()
        }
        if (clearRedo) {
            redoStack.clear()
        }
    }

    /**
     * Pushes a scene snapshot onto the redo stack (capped at [MAX_UNDO_STEPS]).
     */
    fun pushRedo(snapshot: SceneDocument) {
        redoStack.addLast(snapshot)
        while (redoStack.size > MAX_UNDO_STEPS) {
            redoStack.removeFirst()
        }
    }

    /**
     * Pops and returns the previous snapshot from the undo stack, pushing [current]
     * onto the redo stack. Returns `null` if the undo stack is empty.
     */
    fun undo(current: SceneDocument): SceneDocument? {
        if (undoStack.isEmpty()) return null
        pushRedo(current)
        return undoStack.removeLast()
    }

    /**
     * Pops and returns the next snapshot from the redo stack, pushing [current]
     * onto the undo stack without clearing remaining redo entries.
     * Returns `null` if the redo stack is empty.
     */
    fun redo(current: SceneDocument): SceneDocument? {
        if (redoStack.isEmpty()) return null
        pushUndo(current, clearRedo = false)
        return redoStack.removeLast()
    }

    /**
     * Clears both undo and redo stacks (e.g., when opening a different scene).
     */
    fun clear() {
        undoStack.clear()
        redoStack.clear()
    }

    /**
     * Trims undo/redo stacks in response to Android [ComponentCallbacks2] memory pressure.
     * Returns `true` if a trim policy applied, or `false` if [level] did not require trimming.
     */
    @Suppress("DEPRECATION")
    fun onSystemTrimMemory(level: Int): Boolean {
        val targetUndoLimit = when {
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> CRITICAL_TRIM_UNDO_LIMIT
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> MODERATE_TRIM_UNDO_LIMIT
            else -> return false
        }
        redoStack.clear()
        while (undoStack.size > targetUndoLimit) {
            undoStack.removeFirst()
        }
        return true
    }
}
