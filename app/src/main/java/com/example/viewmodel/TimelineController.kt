package com.example.viewmodel

import com.example.engine.model.AudioTrackData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Manages timeline playback stepping, 360-degree turntable showcase orbit loop,
 * scrubbing/stepping, and synchronized timeline audio hooks for [StudioAppViewModel].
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

    val isPlaybackActive: Boolean
        get() = playbackJob?.isActive == true

    val isTurntableActive: Boolean
        get() = turntableJob?.isActive == true

    fun togglePlayback() {
        if (uiState.value.scene.timeline.isPlaying) {
            stopPlayback()
        } else {
            startPlayback()
        }
    }

    fun startPlayback() {
        playbackJob?.cancel()
        uiState.update { s ->
            val tl = s.scene.timeline
            val startFrame = if (!tl.isLooping && tl.currentFrame >= tl.totalFrames.toFloat()) 0f else tl.currentFrame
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
                var nextF = tl.currentFrame + dtSec * tl.fps
                if (nextF >= tl.totalFrames) {
                    if (tl.isLooping) {
                        nextF = 0f
                    } else {
                        uiState.update { s ->
                            s.copy(scene = s.scene.copy(timeline = s.scene.timeline.copy(currentFrame = tl.totalFrames.toFloat())))
                        }
                        stopPlayback()
                        break
                    }
                }
                uiState.update { s ->
                    s.copy(scene = s.scene.copy(timeline = s.scene.timeline.copy(currentFrame = nextF)))
                }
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
        uiState.update { s -> s.copy(scene = s.scene.copy(timeline = s.scene.timeline.copy(isPlaying = false))) }
    }

    fun scrubToFrame(frame: Float) {
        val clamped = frame.coerceIn(0f, uiState.value.scene.timeline.totalFrames.toFloat())
        uiState.update { s ->
            s.copy(scene = s.scene.copy(timeline = s.scene.timeline.copy(currentFrame = clamped)))
        }
        val tl = uiState.value.scene.timeline
        val ms = ((clamped / tl.fps.coerceAtLeast(1).toFloat()) * 1000f).toLong()
        onSyncAudio(uiState.value.scene.audioTrack, ms, tl.isPlaying)
    }

    fun stepFrame(delta: Int) {
        stopPlayback()
        scrubToFrame(uiState.value.scene.timeline.currentFrame + delta)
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
