package com.example.viewmodel

import android.app.Application
import com.example.engine.io.GlbExporter
import com.example.engine.io.VideoExportRequest
import com.example.engine.io.VideoExporter
import com.example.engine.model.ExportFormat
import com.example.engine.model.ExportResolution
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.RenderAlgorithmMode
import com.example.engine.model.RenderQuality
import com.example.engine.model.VideoCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Orchestrates offline MP4 video, Image Sequence, and 3D mesh (GLB/OBJ/FBX/STL/PLY/DAE)
 * export configuration, background coroutine execution, progress reporting, and cancellation.
 */
class ExportController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<StudioUiState>,
    private val onStopPlayback: () -> Unit,
    private val onNotify: (String) -> Unit
) {

    private var exportJob: Job? = null

    fun updateExportConfig(
        format: ExportFormat,
        resolution: ExportResolution,
        fps: Int,
        startFrame: Int,
        endFrame: Int,
        quality: RenderQuality,
        imageCodec: ImageSequenceCodec
    ) {
        uiState.update {
            val safeStart = startFrame.coerceAtLeast(0)
            val safeEnd = endFrame.coerceAtLeast(safeStart + 1)
            it.copy(
                exportState = it.exportState.copy(
                    format = format,
                    resolution = resolution,
                    fps = fps,
                    startFrame = safeStart,
                    endFrame = safeEnd,
                    quality = quality,
                    imageCodec = imageCodec,
                    errorMessage = null
                )
            )
        }
    }

    fun updateExportProSettings(
        videoCodec: VideoCodec,
        algorithmMode: RenderAlgorithmMode,
        sharpness: Float,
        detailClarity: Float,
        cinemaTone: Boolean
    ) {
        uiState.update {
            it.copy(
                exportState = it.exportState.copy(
                    videoCodec = videoCodec,
                    algorithmMode = algorithmMode,
                    sharpness = sharpness.coerceIn(0f, 1f),
                    detailClarity = detailClarity.coerceIn(0f, 1f),
                    cinemaTone = cinemaTone,
                    errorMessage = null
                )
            )
        }
    }

    fun startExport() {
        if (uiState.value.exportState.isExporting) return
        onStopPlayback()
        val cfg = uiState.value.exportState
        val doc = uiState.value.scene
        val currentShading = uiState.value.shadingMode

        val expectedFrames = (cfg.endFrame.coerceAtLeast(cfg.startFrame + 1) - cfg.startFrame.coerceAtLeast(0) + 1)
            .coerceIn(1, VideoExporter.MAX_TIMELINE_FRAMES)

        uiState.update {
            it.copy(
                exportState = cfg.copy(
                    isExporting = true,
                    progress = 0f,
                    currentExportFrame = 0,
                    totalExportFrames = expectedFrames,
                    etaSeconds = -1,
                    completedUri = null,
                    completedFileName = null,
                    errorMessage = null
                )
            )
        }

        exportJob = scope.launch {
            val result = try {
                val exportReq = VideoExportRequest(
                    resolution = cfg.resolution,
                    fps = cfg.fps,
                    startFrame = cfg.startFrame,
                    endFrame = cfg.endFrame,
                    quality = cfg.quality,
                    shadingMode = currentShading,
                    imageCodec = cfg.imageCodec,
                    videoCodec = cfg.videoCodec,
                    algorithmMode = cfg.algorithmMode,
                    sharpness = cfg.sharpness,
                    detailClarity = cfg.detailClarity,
                    cinemaTone = cfg.cinemaTone,
                    aspectRatioPreset = doc.aspectRatioPreset
                )
                when (cfg.format) {
                    ExportFormat.MP4 -> VideoExporter.exportToMp4(
                        context = application,
                        scene = doc,
                        request = exportReq,
                        onProgress = { pct ->
                            uiState.update { s -> s.copy(exportState = s.exportState.copy(progress = pct)) }
                        },
                        onProgressInfo = { info ->
                            uiState.update { s ->
                                s.copy(
                                    exportState = s.exportState.copy(
                                        progress = info.fraction,
                                        currentExportFrame = info.currentFrame,
                                        totalExportFrames = info.totalFrames,
                                        etaSeconds = info.etaSeconds
                                    )
                                )
                            }
                        }
                    )
                    ExportFormat.IMAGE_SEQUENCE -> VideoExporter.exportToImageSequence(
                        context = application,
                        scene = doc,
                        request = exportReq,
                        onProgress = { pct ->
                            uiState.update { s -> s.copy(exportState = s.exportState.copy(progress = pct)) }
                        },
                        onProgressInfo = { info ->
                            uiState.update { s ->
                                s.copy(
                                    exportState = s.exportState.copy(
                                        progress = info.fraction,
                                        currentExportFrame = info.currentFrame,
                                        totalExportFrames = info.totalFrames,
                                        etaSeconds = info.etaSeconds
                                    )
                                )
                            }
                        }
                    )
                    ExportFormat.GLB,
                    ExportFormat.OBJ,
                    ExportFormat.FBX,
                    ExportFormat.STL,
                    ExportFormat.PLY,
                    ExportFormat.DAE -> withContext(Dispatchers.IO) {
                        uiState.update { s -> s.copy(exportState = s.exportState.copy(progress = 0.5f)) }
                        GlbExporter.exportScene(application, doc, cfg.format)
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Result.failure(t)
            }
            result.fold(
                onSuccess = { (uri, name) ->
                    uiState.update {
                        it.copy(
                            exportState = it.exportState.copy(
                                isExporting = false,
                                progress = 1f,
                                currentExportFrame = it.exportState.totalExportFrames,
                                etaSeconds = 0,
                                completedUri = uri,
                                completedFileName = name
                            )
                        )
                    }
                    onNotify("Exported $name offline")
                },
                onFailure = { err ->
                    uiState.update {
                        it.copy(
                            exportState = it.exportState.copy(
                                isExporting = false,
                                etaSeconds = -1,
                                errorMessage = err.message ?: "Export failed on this device"
                            )
                        )
                    }
                }
            )
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        exportJob = null
        uiState.update {
            it.copy(
                exportState = it.exportState.copy(
                    isExporting = false,
                    progress = 0f,
                    currentExportFrame = 0,
                    etaSeconds = -1
                )
            )
        }
        onNotify("Render cancelled — temp files cleaned up")
    }

    fun release() {
        exportJob?.cancel()
        exportJob = null
    }
}
