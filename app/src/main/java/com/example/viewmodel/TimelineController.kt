package com.example.viewmodel

import com.example.engine.model.AudioTrackData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Manages timeline playback stepping, 360-degree turntable showcase orbit loop,
 * scrubbing/stepping, and synchronized timeline audio hooks for [StudioAppViewModel].
 *
 * High-frequency 60 FPS frame ticks emit exclusively on [playbackFrameFlow] so only the
 * timeline playhead leaf and OpenGL renderer react per frame—avoiding whole-app Compose
 * recomposition storms. [commitPlaybackFrameToScene] and [syncFrameFromScene] guarantee
 * exact synchronization with `SceneDocument.timeline.currentFrame` on every pause, scrub,
 * keyframe edit, undo/redo, and save/load.
 */
class TimelineController(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val onOrbitTurntable: (Float, Float) -> Unit,
    private val onSyncAudio: (AudioTrackData?, Long, Boolean) -> Unit = { _, _, _ -> },
    private val onPauseAudio: () -> Unit = {},
    private val onNotify: (String) -> Unit = {}
) {

    private var playbackJob: Job? = null
    private var turntableJob: Job? = null

    private val _playbackFrameFlow = MutableStateFlow(uiState.value.scene.timeline.currentFrame)
    val playbackFrameFlow: StateFlow<Float> = _playbackFrameFlow.asStateFlow()

    val currentFrame: Float
        get() = _playbackFrameFlow.value

    val isPlaybackActive: Boolean
        get() = playbackJob?.isActive == true

    val isTurntableActive: Boolean
        get() = turntableJob?.isActive == true

    /**
     * Synchronizes [playbackFrameFlow] whenever `SceneDocument.timeline.currentFrame` changes
     * externally (project load, undo/redo, duration clamp, or script execution).
     */
    fun syncFrameFromScene(frame: Float) {
        val total = uiState.value.scene.timeline.totalFrames.coerceAtLeast(1).toFloat()
        val clamped = frame.coerceIn(0f, total)
        if (_playbackFrameFlow.value != clamped) {
            _playbackFrameFlow.value = clamped
        }
    }

    /**
     * Flushes the live [playbackFrameFlow] value into `uiState.value.scene.timeline.currentFrame`
     * if they differ. Called before keyframe edits, undo/redo, save, and playback stop.
     */
    fun commitPlaybackFrameToScene() {
        val live = _playbackFrameFlow.value
        val tlNow = uiState.value.scene.timeline
        val clamped = live.coerceIn(0f, tlNow.totalFrames.coerceAtLeast(1).toFloat())
        if (_playbackFrameFlow.value != clamped) {
            _playbackFrameFlow.value = clamped
        }
        if (tlNow.currentFrame != clamped) {
            uiState.update { s ->
                val curTl = s.scene.timeline
                if (curTl.currentFrame == clamped) s
                else s.copy(scene = s.scene.copy(timeline = curTl.copy(currentFrame = clamped)))
            }
        }
    }

    fun togglePlayback() {
        if (uiState.value.scene.timeline.isPlaying) {
            stopPlayback()
        } else {
            startPlayback()
        }
    }

    fun startPlayback() {
        playbackJob?.cancel()
        val initialTl = uiState.value.scene.timeline
        val baseFrame = _playbackFrameFlow.value.coerceIn(0f, initialTl.totalFrames.coerceAtLeast(1).toFloat())
        val startFrame = if (!initialTl.isLooping && baseFrame >= initialTl.totalFrames.toFloat()) 0f else baseFrame
        _playbackFrameFlow.value = startFrame
        uiState.update { s ->
            val tl = s.scene.timeline
            s.copy(scene = s.scene.copy(timeline = tl.copy(currentFrame = startFrame, isPlaying = true)))
        }
        playbackJob = scope.launch {
            var lastNs = System.nanoTime()
            while (isActive) {
                val tl = uiState.value.scene.timeline
                if (!tl.isPlaying) break
                val nowNs = System.nanoTime()
                val dtSec = ((nowNs - lastNs) / 1_000_000_000.0).toFloat().coerceIn(0f, 0.1f)
                lastNs = nowNs
                var nextF = _playbackFrameFlow.value + dtSec * tl.fps
                if (nextF >= tl.totalFrames) {
                    if (tl.isLooping) {
                        nextF = 0f
                    } else {
                        val endF = tl.totalFrames.toFloat()
                        _playbackFrameFlow.value = endF
                        stopPlayback()
                        break
                    }
                }
                // High-frequency 60 FPS update goes ONLY to playbackFrameFlow (zero StudioUiState copy!)
                _playbackFrameFlow.value = nextF
                val ms = ((nextF / tl.fps.coerceAtLeast(1).toFloat()) * 1000f).toLong()
                onSyncAudio(uiState.value.scene.audioTrack, ms, true)
                delay((1000L / tl.fps.coerceIn(15, 60)).coerceAtLeast(16L))
            }
        }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        onPauseAudio()
        val finalFrame = _playbackFrameFlow.value
            .coerceIn(0f, uiState.value.scene.timeline.totalFrames.coerceAtLeast(1).toFloat())
        _playbackFrameFlow.value = finalFrame
        uiState.update { s ->
            val tl = s.scene.timeline
            if (!tl.isPlaying && tl.currentFrame == finalFrame) s
            else s.copy(scene = s.scene.copy(timeline = tl.copy(currentFrame = finalFrame, isPlaying = false)))
        }
    }

    /**
     * Lightweight live-scrub preview during continuous finger drag on the timeline ruler:
     * updates [playbackFrameFlow] and audio without recomposing the entire editor tree.
     */
    fun scrubPreviewFrame(frame: Float) {
        val tl = uiState.value.scene.timeline
        val clamped = frame.coerceIn(0f, tl.totalFrames.toFloat())
        _playbackFrameFlow.value = clamped
        val ms = ((clamped / tl.fps.coerceAtLeast(1).toFloat()) * 1000f).toLong()
        onSyncAudio(uiState.value.scene.audioTrack, ms, tl.isPlaying)
    }

    fun scrubToFrame(frame: Float) {
        val clamped = frame.coerceIn(0f, uiState.value.scene.timeline.totalFrames.toFloat())
        _playbackFrameFlow.value = clamped
        uiState.update { s ->
            val tl = s.scene.timeline
            if (tl.currentFrame == clamped) s
            else s.copy(scene = s.scene.copy(timeline = tl.copy(currentFrame = clamped)))
        }
        val tl = uiState.value.scene.timeline
        val ms = ((clamped / tl.fps.coerceAtLeast(1).toFloat()) * 1000f).toLong()
        onSyncAudio(uiState.value.scene.audioTrack, ms, tl.isPlaying)
    }

    fun stepFrame(delta: Int) {
        stopPlayback()
        scrubToFrame(_playbackFrameFlow.value + delta)
    }

    fun toggleTurntable() {
        if (uiState.value.turntableMode) {
            stopTurntable()
        } else {
            uiState.update { it.copy(turntableMode = true) }
            turntableJob?.cancel()
            turntableJob = scope.launch {
                while (isActive && uiState.value.turntableMode) {
                    onOrbitTurntable(0.85f, 0f)
                    delay(24L)
                }
            }
            onNotify("360° Turntable Showcase ON")
        }
    }

    fun stopTurntable() {
        turntableJob?.cancel()
        turntableJob = null
        uiState.update { it.copy(turntableMode = false) }
    }

    /**
     * Cancels both playback and turntable coroutines and pauses timeline audio.
     */
    fun stopAll() {
        stopPlayback()
        stopTurntable()
    }
}
