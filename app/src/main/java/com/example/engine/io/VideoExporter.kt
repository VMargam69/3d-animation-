package com.example.engine.io

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import com.example.engine.audio.TimelineAudioManager
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentOffscreenRenderer
import com.example.engine.filament.FilamentOffscreenSession
import com.example.engine.filament.FilamentViewportPreferences
import com.example.engine.gl.RenderConfig
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.ExportResolution
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.RenderAlgorithmMode
import com.example.engine.model.RenderQuality
import com.example.engine.model.SceneDocument
import com.example.engine.model.ShadingMode
import com.example.engine.model.VideoCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.pow
import kotlin.math.roundToInt

data class VideoExportRequest(
    val resolution: ExportResolution = ExportResolution.FHD_1080,
    val fps: Int = 30,
    val startFrame: Int = 0,
    val endFrame: Int = 120,
    val quality: RenderQuality = RenderQuality.HIGH,
    val shadingMode: ShadingMode = ShadingMode.MATERIAL,
    val imageCodec: ImageSequenceCodec = ImageSequenceCodec.JPEG,
    val videoCodec: VideoCodec = VideoCodec.AUTO,
    val algorithmMode: RenderAlgorithmMode = RenderAlgorithmMode.CINEMA_PRO,
    val sharpness: Float = RenderAlgorithmMode.CINEMA_PRO.defaultSharpness,
    val detailClarity: Float = RenderAlgorithmMode.CINEMA_PRO.defaultDetailClarity,
    val cinemaTone: Boolean = RenderAlgorithmMode.CINEMA_PRO.cinemaToneDefault,
    val aspectRatioPreset: AspectRatioPreset? = null
)

internal data class EncoderAttemptSpec(
    val tier: Int,
    val label: String,
    val mimeType: String,
    val explicitCodecName: String?,
    val targetWidth: Int,
    val targetHeight: Int,
    val fps: Int,
    val require16Aligned: Boolean,
    val conservativeFlagsOnly: Boolean,
    val maxBitrateCap: Int? = null
)

data class ExportProgressInfo(
    val currentFrame: Int,
    val totalFrames: Int,
    val fraction: Float,
    val etaSeconds: Int
) {
    fun formatSummary(): String = VideoExporter.formatExportProgressLine(
        currentFrame = currentFrame,
        totalFrames = totalFrames,
        fraction = fraction,
        etaSeconds = etaSeconds
    )
}

/**
 * Zero-allocation-per-frame progress and ETA estimator for long-form (up to 5-minute / 18,000-frame)
 * streaming MediaCodec exports. Uses an exponential moving average of frame render duration to
 * produce smooth, non-jittery ETA estimates without retaining any frame buffers in RAM.
 */
class StreamingExportProgressTracker(
    val totalFrames: Int,
    private val startTimeMs: Long = System.currentTimeMillis()
) {
    private val safeTotal = totalFrames.coerceAtLeast(1)
    private var lastFrameIdx = 0
    private var lastReportMs = startTimeMs
    private var smoothedMsPerFrame = 0.0

    fun recordFrame(completedFrames: Int, nowMs: Long = System.currentTimeMillis()): ExportProgressInfo {
        val clampedDone = completedFrames.coerceIn(0, safeTotal)
        val elapsedTotalMs = (nowMs - startTimeMs).coerceAtLeast(1L)
        val deltaFrames = (clampedDone - lastFrameIdx).coerceAtLeast(1)
        val deltaMs = (nowMs - lastReportMs).coerceAtLeast(1L)
        val instantMsPerFrame = deltaMs.toDouble() / deltaFrames.toDouble()
        val avgMsPerFrame = if (clampedDone > 0) elapsedTotalMs.toDouble() / clampedDone.toDouble() else instantMsPerFrame
        smoothedMsPerFrame = if (smoothedMsPerFrame <= 0.0) {
            avgMsPerFrame
        } else {
            smoothedMsPerFrame * 0.72 + instantMsPerFrame * 0.28
        }
        lastFrameIdx = clampedDone
        lastReportMs = nowMs

        val remainingFrames = (safeTotal - clampedDone).coerceAtLeast(0)
        val blendedMsPerFrame = (smoothedMsPerFrame * 0.65 + avgMsPerFrame * 0.35).coerceAtLeast(1.0)
        val etaSec = if (remainingFrames <= 0) {
            0
        } else {
            ((remainingFrames * blendedMsPerFrame) / 1000.0).roundToInt().coerceAtLeast(1)
        }
        val fraction = (clampedDone.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
        return ExportProgressInfo(
            currentFrame = clampedDone,
            totalFrames = safeTotal,
            fraction = fraction,
            etaSeconds = etaSec
        )
    }
}

object VideoExporter {

    const val MAX_TIMELINE_SECONDS = 300
    const val MAX_TIMELINE_FRAMES = 18_000
    val DURATION_PRESET_SECONDS = listOf(10, 30, 60, 180, 300)

    private const val MAX_EXPORT_DIM = 4096
    private const val EOS_DRAIN_TIMEOUT_MS = 5_500L
    internal const val SOFTWARE_AVC_CODEC_C2 = "c2.android.avc.encoder"
    internal const val SOFTWARE_AVC_CODEC_OMX = "OMX.google.h264.encoder"

    fun formatDurationPresetLabel(seconds: Int): String = when {
        seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60}m"
        seconds >= 60 -> String.format(Locale.US, "%d:%02d", seconds / 60, seconds % 60)
        else -> "${seconds}s"
    }

    fun formatEtaClock(etaSeconds: Int): String {
        if (etaSeconds < 0) return "--:--"
        val mins = etaSeconds / 60
        val secs = etaSeconds % 60
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun formatExportProgressLine(
        currentFrame: Int,
        totalFrames: Int,
        fraction: Float,
        etaSeconds: Int
    ): String {
        val pct = (fraction.coerceIn(0f, 1f) * 100f).roundToInt()
        val safeTotal = totalFrames.coerceAtLeast(1)
        val safeCurr = currentFrame.coerceIn(0, safeTotal)
        val formattedCurr = String.format(Locale.US, "%,d", safeCurr)
        val formattedTotal = String.format(Locale.US, "%,d", safeTotal)
        return "Frame $formattedCurr / $formattedTotal • $pct% • ETA ${formatEtaClock(etaSeconds)}"
    }

    /**
     * Resolves the internal SSAA supersampling multiplier from the chosen Render Algorithm and Quality tier.
     * - CINEMA_PRO / ULTRA_MASTER render 720p internally at 2.5K (2560x1440) and 1080p internally at 4K (3840x2160).
     */
    internal fun resolveExportSupersampleScale(
        quality: RenderQuality,
        algorithmMode: RenderAlgorithmMode
    ): Float = when (algorithmMode) {
        RenderAlgorithmMode.BALANCED -> minOf(quality.supersampleScale, algorithmMode.maxSupersample).coerceIn(1.0f, 1.5f)
        RenderAlgorithmMode.CINEMA_PRO -> maxOf(quality.supersampleScale, 1.75f).coerceIn(1.5f, 2.0f)
        RenderAlgorithmMode.ULTRA_MASTER -> 2.0f
    }

    /**
     * Pure internal export resolution calculator (preserved from legacy renderer removal).
     */
    internal fun computeExportInternalResolution(
        outWidth: Int,
        outHeight: Int,
        requestedScale: Float,
        maxGpuDim: Int = MAX_EXPORT_DIM
    ): Pair<Int, Int> {
        val safeOutW = outWidth.coerceAtLeast(64)
        val safeOutH = outHeight.coerceAtLeast(64)
        val hwCap = maxGpuDim.coerceIn(1024, MAX_EXPORT_DIM)
        val outMax = maxOf(safeOutW, safeOutH)
        val ssaaCap = if (outMax >= 3840) outMax.coerceAtMost(hwCap) else minOf(hwCap, 3840)
        val scale = requestedScale.coerceIn(1.0f, 2.0f)
        var targetW = ((safeOutW * scale) + 0.5f).toInt().coerceAtLeast(safeOutW)
        var targetH = ((safeOutH * scale) + 0.5f).toInt().coerceAtLeast(safeOutH)
        if (targetW > ssaaCap || targetH > ssaaCap) {
            val down = minOf(ssaaCap.toFloat() / targetW.toFloat(), ssaaCap.toFloat() / targetH.toFloat())
            targetW = ((targetW * down) + 0.5f).toInt().coerceAtLeast(safeOutW.coerceAtMost(hwCap))
            targetH = ((targetH * down) + 0.5f).toInt().coerceAtLeast(safeOutH.coerceAtMost(hwCap))
        }
        targetW = ((targetW / 2) * 2).coerceAtLeast(64)
        targetH = ((targetH / 2) * 2).coerceAtLeast(64)
        return targetW to targetH
    }

    /**
     * Computes codec-safe even dimensions that preserve exact 720p, 1080p, 2K, and 4K UHD aspect ratios
     * without cropping 1080 down to 1072 or distorting 4K when a device caps encoder resolution.
     */
    internal fun computeAspectPreservingDimensions(
        targetWidth: Int,
        targetHeight: Int,
        widthAlignment: Int = 2,
        heightAlignment: Int = 2
    ): Pair<Int, Int> {
        val wAlign = widthAlignment.coerceAtLeast(2)
        val hAlign = heightAlignment.coerceAtLeast(2)
        val safeW = ((targetWidth + wAlign / 2) / wAlign * wAlign).coerceAtLeast(wAlign)
        val safeH = ((targetHeight + hAlign / 2) / hAlign * hAlign).coerceAtLeast(hAlign)
        // If alignment forced a slight rounding drift (>1.5%), scale proportionally around the exact ratio
        val targetAspect = targetWidth.toDouble() / targetHeight.coerceAtLeast(1).toDouble()
        val actualAspect = safeW.toDouble() / safeH.toDouble()
        if (kotlin.math.abs(actualAspect - targetAspect) / targetAspect > 0.015) {
            val adjH = ((safeW / targetAspect) / hAlign).roundToInt().coerceAtLeast(1) * hAlign
            return safeW to adjH
        }
        return safeW to safeH
    }

    /**
     * Proportionally fits a requested export resolution inside a hardware codec's supported bounds
     * without squashing or distorting the aspect ratio.
     */
    internal fun computeClampedAspectDimensions(
        reqWidth: Int,
        reqHeight: Int,
        maxCodecW: Int,
        maxCodecH: Int,
        widthAlignment: Int = 2,
        heightAlignment: Int = 2
    ): Pair<Int, Int> {
        val safeMaxW = maxCodecW.coerceAtLeast(256)
        val safeMaxH = maxCodecH.coerceAtLeast(256)
        val scale = minOf(
            1.0,
            safeMaxW.toDouble() / reqWidth.coerceAtLeast(1).toDouble(),
            safeMaxH.toDouble() / reqHeight.coerceAtLeast(1).toDouble()
        )
        val fittedW = (reqWidth * scale).roundToInt().coerceAtLeast(64)
        val fittedH = (reqHeight * scale).roundToInt().coerceAtLeast(64)
        val (alignedW, alignedH) = computeAspectPreservingDimensions(fittedW, fittedH, widthAlignment, heightAlignment)
        return alignedW.coerceAtMost(safeMaxW) to alignedH.coerceAtMost(safeMaxH)
    }

    /**
     * Builds the deterministic 4-tier Hardware -> Software H.264 encoder fallback plan:
     * - Tier 1: Default hardware encoder at requested codec/resolution (aspect-preserving alignment).
     * - Tier 2: Default hardware H.264 (`video/avc`) with strict 16-aligned dimensions & conservative CBR/baseline-safe flags.
     * - Tier 3: Explicit Android Software H.264 (`c2.android.avc.encoder`) with strict 16-aligned dimensions & safe bitrate.
     * - Tier 4 (Emergency Guarantee): Explicit Software H.264 (`c2.android.avc.encoder` -> `OMX.google.h264.encoder`)
     *   clamped to 16-aligned 720p @ 30fps so budget MediaTek/Unisoc phones always finish exporting a valid MP4.
     */
    /**
     * Resolves target export pixel dimensions from the requested resolution and optional [AspectRatioPreset].
     * When an explicit [AspectRatioPreset] is supplied, dimensions are 16-pixel aligned for hardware codec safety.
     */
    internal fun resolveTargetDimensions(request: VideoExportRequest): Pair<Int, Int> {
        val (w, h) = request.aspectRatioPreset?.resolveAlignedDimensions(request.resolution)
            ?: (request.resolution.width to request.resolution.height)
        return w.coerceIn(256, 3840) to h.coerceIn(256, 3840)
    }

    internal fun buildEncoderFallbackPlan(
        request: VideoExportRequest,
        fps: Int
    ): List<EncoderAttemptSpec> {
        val safeFps = fps.coerceIn(15, 60)
        val (reqW, reqH) = resolveTargetDimensions(request)
        val isHighRes = reqW >= 2560 || reqH >= 2560

        val primaryMime = when (request.videoCodec) {
            VideoCodec.HEVC_H265 -> MediaFormat.MIMETYPE_VIDEO_HEVC
            VideoCodec.H264_HIGH -> MediaFormat.MIMETYPE_VIDEO_AVC
            VideoCodec.AUTO -> if (isHighRes) MediaFormat.MIMETYPE_VIDEO_HEVC else MediaFormat.MIMETYPE_VIDEO_AVC
        }

        val (aligned16W, aligned16H) = computeAspectPreservingDimensions(reqW, reqH, 16, 16)
        val (emergMaxW, emergMaxH) = when {
            reqW == reqH -> 720 to 720
            reqW > reqH -> 1280 to 720
            else -> 720 to 1280
        }
        val (emergW, emergH) = computeClampedAspectDimensions(reqW, reqH, emergMaxW, emergMaxH, 16, 16)
        val emergFps = safeFps.coerceAtMost(30)

        return listOf(
            EncoderAttemptSpec(
                tier = 1,
                label = "Tier 1: Hardware Default ($primaryMime)",
                mimeType = primaryMime,
                explicitCodecName = null,
                targetWidth = reqW,
                targetHeight = reqH,
                fps = safeFps,
                require16Aligned = false,
                conservativeFlagsOnly = false
            ),
            EncoderAttemptSpec(
                tier = 2,
                label = "Tier 2: Hardware H.264 16-Aligned Conservative",
                mimeType = MediaFormat.MIMETYPE_VIDEO_AVC,
                explicitCodecName = null,
                targetWidth = aligned16W,
                targetHeight = aligned16H,
                fps = safeFps,
                require16Aligned = true,
                conservativeFlagsOnly = true,
                maxBitrateCap = 24_000_000
            ),
            EncoderAttemptSpec(
                tier = 3,
                label = "Tier 3: Software H.264 ($SOFTWARE_AVC_CODEC_C2) 16-Aligned",
                mimeType = MediaFormat.MIMETYPE_VIDEO_AVC,
                explicitCodecName = SOFTWARE_AVC_CODEC_C2,
                targetWidth = aligned16W,
                targetHeight = aligned16H,
                fps = safeFps,
                require16Aligned = true,
                conservativeFlagsOnly = true,
                maxBitrateCap = 12_000_000
            ),
            EncoderAttemptSpec(
                tier = 4,
                label = "Tier 4: Emergency Software H.264 ($SOFTWARE_AVC_CODEC_C2) 720p/30fps",
                mimeType = MediaFormat.MIMETYPE_VIDEO_AVC,
                explicitCodecName = SOFTWARE_AVC_CODEC_C2,
                targetWidth = emergW,
                targetHeight = emergH,
                fps = emergFps,
                require16Aligned = true,
                conservativeFlagsOnly = true,
                maxBitrateCap = 6_000_000
            ),
            EncoderAttemptSpec(
                tier = 4,
                label = "Tier 4: Emergency Legacy Software H.264 ($SOFTWARE_AVC_CODEC_OMX) 720p/30fps",
                mimeType = MediaFormat.MIMETYPE_VIDEO_AVC,
                explicitCodecName = SOFTWARE_AVC_CODEC_OMX,
                targetWidth = emergW,
                targetHeight = emergH,
                fps = emergFps,
                require16Aligned = true,
                conservativeFlagsOnly = true,
                maxBitrateCap = 6_000_000
            )
        )
    }

    /**
     * Computes a razor-sharp, macroblock-free target bitrate tuned per resolution (480p/720p/1080p/2K/4K),
     * frame rate (24/30/60 FPS), quality tier, and codec (H.264 High vs H.265 HEVC), clamped to hardware limits.
     */
    internal fun computeDeterministicPtsUs(frameIndex: Long, fps: Int): Long {
        val safeFps = fps.coerceIn(1, 120).toLong()
        return (frameIndex.coerceAtLeast(0L) * 1_000_000L) / safeFps
    }

    internal fun computeTargetExportBitrate(
        width: Int,
        height: Int,
        fps: Int,
        quality: RenderQuality,
        maxSupportedBitrate: Int = 100_000_000,
        isHevc: Boolean = false
    ): Int {
        val baseBps = quality.bitrateMbps.toDouble() * 1_000_000.0
        val pixels = width.toLong().coerceAtLeast(1L) * height.toLong().coerceAtLeast(1L)
        val pixelRatio = pixels.toDouble() / (1920.0 * 1080.0)
        // Sub-linear perceptual curve keeps 720p crisp & generous while scaling cleanly up to 4K UHD
        val pixelFactor = pixelRatio.coerceAtLeast(0.1).pow(0.82).coerceIn(0.42, 2.85)
        val fpsFactor = (fps / 30.0).pow(0.75).coerceIn(0.84, 1.68)
        val codecFactor = if (isHevc) 0.80 else 1.0
        val scaled = (baseBps * pixelFactor * fpsFactor * codecFactor).roundToInt()
        val safeMax = maxSupportedBitrate.coerceIn(6_000_000, 100_000_000)
        val minClarityBps = when {
            pixels >= 1920L * 1080L -> 14_000_000
            pixels >= 1280L * 720L -> 8_000_000
            else -> 6_000_000
        }.coerceAtMost(safeMax)
        return scaled.coerceIn(minClarityBps, safeMax)
    }

    /**
     * Offline hardware-accelerated MP4 exporter powered by Google Filament 1.82.0 headless
     * readable SwapChain (`SwapChainFlags.CONFIG_READABLE`, avoiding `google/filament#10698`)
     * + `MediaCodec` High Profile VBR encoding with automatic 4-tier hardware->software fallback.
     */
    suspend fun exportToMp4(
        context: Context,
        scene: SceneDocument,
        request: VideoExportRequest,
        onProgress: (Float) -> Unit,
        onProgressInfo: ((ExportProgressInfo) -> Unit)? = null
    ): Result<Pair<Uri, String>> = withContext(Dispatchers.Default) {
        try {
            Result.success(run {
                val fps = request.fps.coerceIn(15, 60)
                val startF = request.startFrame.coerceIn(0, MAX_TIMELINE_FRAMES - 1)
                val endF = request.endFrame.coerceIn(startF + 1, MAX_TIMELINE_FRAMES)
                val totalFrames = (endF - startF + 1).coerceAtLeast(1)
                val progressTracker = StreamingExportProgressTracker(totalFrames)

                val tempFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
                val muxedTempFile = File(context.cacheDir, "export_mux_${System.currentTimeMillis()}.mp4")
                try {
                    val (encoder, configuredFormat) = createAndConfigureBestEncoder(request, fps)
                    val effectiveFps = if (configuredFormat.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        configuredFormat.getInteger(MediaFormat.KEY_FRAME_RATE).coerceIn(15, 60)
                    } else {
                        fps
                    }
                    var inputSurface: Surface? = null
                    var muxer: MediaMuxer? = null
                    var filamentSession: FilamentOffscreenSession? = null
                    var filamentBitmap: Bitmap? = null

                    try {
                        val encWidth = configuredFormat.getInteger(MediaFormat.KEY_WIDTH)
                        val encHeight = configuredFormat.getInteger(MediaFormat.KEY_HEIGHT)

                        if (!FilamentEngineController.hasFilamentNative) {
                            error("Google Filament native renderer is unavailable on this runtime")
                        }

                        inputSurface = encoder.createInputSurface()
                        encoder.start()

                        // Crash-proof headless Filament 1.82.0 SwapChainFlags.CONFIG_READABLE
                        // (avoids google/filament#10698 SIGABRT from passing MediaCodec Surface to createSwapChain).
                        val session = FilamentOffscreenSession(
                            context = context,
                            requestedWidth = encWidth,
                            requestedHeight = encHeight,
                            qualityPreset = FilamentOffscreenRenderer.mapExportQualityPreset(request.quality),
                            hdriPreset = FilamentViewportPreferences.hdriPreset.value
                        )
                        if (!session.initialize()) {
                            session.close()
                            error("Failed to initialize Google Filament offscreen export session")
                        }
                        filamentSession = session
                        filamentBitmap = Bitmap.createBitmap(session.width, session.height, Bitmap.Config.ARGB_8888)

                        val activeMuxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                        muxer = activeMuxer
                        var trackIndex = -1
                        var muxerStarted = false
                        val bufferInfo = MediaCodec.BufferInfo()
                        var muxedFrameIndex = 0L

                        fun drainEncoder(endOfStream: Boolean) {
                            if (endOfStream) encoder.signalEndOfInputStream()
                            val drainStartMs = System.currentTimeMillis()
                            var emptyRetries = 0

                            while (true) {
                                val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
                                when {
                                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                                        if (!endOfStream) break
                                        emptyRetries++
                                        if (System.currentTimeMillis() - drainStartMs > EOS_DRAIN_TIMEOUT_MS || emptyRetries > 300) {
                                            break
                                        }
                                    }
                                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                        if (!muxerStarted) {
                                            trackIndex = activeMuxer.addTrack(encoder.outputFormat)
                                            activeMuxer.start()
                                            muxerStarted = true
                                        }
                                    }
                                    outIdx >= 0 -> {
                                        emptyRetries = 0
                                        val encodedData = encoder.getOutputBuffer(outIdx)
                                        if (encodedData != null && bufferInfo.size > 0 && muxerStarted &&
                                            (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                                        ) {
                                            encodedData.position(bufferInfo.offset)
                                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                                            bufferInfo.presentationTimeUs = computeDeterministicPtsUs(muxedFrameIndex, effectiveFps)
                                            muxedFrameIndex++
                                            activeMuxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                                        }
                                        encoder.releaseOutputBuffer(outIdx, false)
                                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                                    }
                                }
                            }
                        }

                        val baseConfig = RenderConfig(
                            scene = scene,
                            shadingMode = request.shadingMode,
                            showGrid = false,
                            showSkeleton = false,
                            showGizmo = false
                        )
                        val dstRect = android.graphics.Rect(0, 0, encWidth, encHeight)
                        val drawPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

                        for (i in 0 until totalFrames) {
                            coroutineContext.ensureActive()
                            val frameNum = (startF + i).toFloat()
                            val rendered = session.renderFrameToBitmap(
                                config = baseConfig,
                                frame = frameNum,
                                outBitmap = filamentBitmap
                            ) ?: error("Filament offscreen frame $i returned null")
                            val canvas = try {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    inputSurface.lockHardwareCanvas()
                                } else {
                                    inputSurface.lockCanvas(null)
                                }
                            } catch (_: Throwable) {
                                inputSurface.lockCanvas(null)
                            }
                            try {
                                if (rendered.width == encWidth && rendered.height == encHeight) {
                                    canvas.drawBitmap(rendered, 0f, 0f, null)
                                } else {
                                    canvas.drawBitmap(rendered, null, dstRect, drawPaint)
                                }
                            } finally {
                                inputSurface.unlockCanvasAndPost(canvas)
                            }
                            drainEncoder(false)
                            val info = progressTracker.recordFrame(i + 1)
                            onProgress(info.fraction)
                            onProgressInfo?.invoke(info)
                        }
                        drainEncoder(true)
                    } finally {
                        runCatching { filamentBitmap?.recycle() }
                        runCatching { filamentSession?.close() }
                        runCatching { encoder.stop() }
                        runCatching { encoder.release() }
                        runCatching { inputSurface?.release() }
                        runCatching { muxer?.stop() }
                        runCatching { muxer?.release() }
                    }

                    val totalDurationUs = (totalFrames.toLong() * 1_000_000L) / effectiveFps.coerceAtLeast(1)
                    val finalFile = if (TimelineAudioManager.tryMuxAudioIntoMp4(tempFile, scene.audioTrack, muxedTempFile, totalDurationUs)) {
                        muxedTempFile
                    } else {
                        tempFile
                    }

                    val safeTitle = scene.projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "draftrig_anim" }
                    val fileName = "${safeTitle}_${System.currentTimeMillis()}.mp4"
                    val outUri = publishVideoToMediaStore(context, finalFile, fileName)
                    outUri to fileName
                } finally {
                    runCatching { if (tempFile.exists()) tempFile.delete() }
                    runCatching { if (muxedTempFile.exists()) muxedTempFile.delete() }
                }
            })
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Renders every frame in the requested range via Google Filament 1.82.0 headless readable
     * SwapChain and packages numbered high-quality images (JPEG / WebP / PNG) into a ZIP archive.
     */
    suspend fun exportToImageSequence(
        context: Context,
        scene: SceneDocument,
        request: VideoExportRequest,
        onProgress: (Float) -> Unit,
        onProgressInfo: ((ExportProgressInfo) -> Unit)? = null
    ): Result<Pair<Uri, String>> = withContext(Dispatchers.Default) {
        try {
            Result.success(run {
                val (width, height) = resolveTargetDimensions(request)
                val startF = request.startFrame.coerceIn(0, MAX_TIMELINE_FRAMES - 1)
                val endF = request.endFrame.coerceIn(startF, MAX_TIMELINE_FRAMES)
                val totalFrames = (endF - startF + 1).coerceAtLeast(1)
                val progressTracker = StreamingExportProgressTracker(totalFrames)

                val tempZip = File(context.cacheDir, "seq_${System.currentTimeMillis()}.zip")
                try {
                    var filamentSession: FilamentOffscreenSession? = null
                    try {
                        if (!FilamentEngineController.hasFilamentNative) {
                            error("Google Filament native renderer is unavailable on this runtime")
                        }
                        val session = FilamentOffscreenSession(
                            context = context,
                            requestedWidth = width,
                            requestedHeight = height,
                            qualityPreset = FilamentOffscreenRenderer.mapExportQualityPreset(request.quality),
                            hdriPreset = FilamentViewportPreferences.hdriPreset.value
                        )
                        if (!session.initialize()) {
                            session.close()
                            error("Failed to initialize Google Filament offscreen sequence session")
                        }
                        filamentSession = session

                        val baseConfig = RenderConfig(
                            scene = scene,
                            shadingMode = request.shadingMode,
                            showGrid = false,
                            showSkeleton = false,
                            showGizmo = false
                        )
                        val renderW = session.width
                        val renderH = session.height
                        val bitmap = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                        val compressFormat = when (request.imageCodec) {
                            ImageSequenceCodec.JPEG -> Bitmap.CompressFormat.JPEG
                            ImageSequenceCodec.WEBP -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                Bitmap.CompressFormat.WEBP_LOSSY
                            } else {
                                @Suppress("DEPRECATION")
                                Bitmap.CompressFormat.WEBP
                            }
                            ImageSequenceCodec.PNG -> Bitmap.CompressFormat.PNG
                        }
                        val imgQuality = request.quality.jpegQuality.coerceIn(60, 100)
                        val imgBytesOut = ByteArrayOutputStream(renderW * renderH / 2)

                        try {
                            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                                for (i in 0 until totalFrames) {
                                    coroutineContext.ensureActive()
                                    val frameNum = (startF + i).toFloat()
                                    session.renderFrameToBitmap(
                                        config = baseConfig,
                                        frame = frameNum,
                                        outBitmap = bitmap
                                    ) ?: error("Filament offscreen sequence frame $i returned null")

                                    imgBytesOut.reset()
                                    bitmap.compress(compressFormat, imgQuality, imgBytesOut)
                                    val entryName = String.format(Locale.US, "frame_%05d.%s", startF + i, request.imageCodec.extension)
                                    zos.putNextEntry(ZipEntry(entryName))
                                    zos.write(imgBytesOut.toByteArray())
                                    zos.closeEntry()

                                    val info = progressTracker.recordFrame(i + 1)
                                    onProgress(info.fraction)
                                    onProgressInfo?.invoke(info)
                                }
                            }
                        } finally {
                            bitmap.recycle()
                        }
                    } finally {
                        runCatching { filamentSession?.close() }
                    }

                    val safeTitle = scene.projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "draftrig_seq" }
                    val fileName = "${safeTitle}_frames_${System.currentTimeMillis()}.zip"
                    val outUri = publishZipToDownloads(context, tempZip, fileName)
                    outUri to fileName
                } finally {
                    runCatching { if (tempZip.exists()) tempZip.delete() }
                }
            })
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    /**
     * Queries `MediaCodecList(REGULAR_CODECS)` for available encoder names supporting the given MIME type.
     * Returns `null` if the platform codec list cannot be queried (allowing callers to still attempt creation).
     */
    private fun queryAvailableEncoderNames(mimeType: String): Set<String>? = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
            .asSequence()
            .filter { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(mimeType, ignoreCase = true) }
            }
            .map { it.name.lowercase(Locale.US) }
            .toSet()
    }.getOrNull()

    /**
     * Selects the optimal video encoder using the deterministic 4-tier Hardware -> Software H.264 fallback plan
     * (`buildEncoderFallbackPlan`), releasing any failed [MediaCodec] immediately so native codec slots never leak.
     */
    private fun createAndConfigureBestEncoder(
        request: VideoExportRequest,
        fps: Int
    ): Pair<MediaCodec, MediaFormat> {
        val plan = buildEncoderFallbackPlan(request, fps)
        val availableAvcEncoders = queryAvailableEncoderNames(MediaFormat.MIMETYPE_VIDEO_AVC)
        var lastError: Throwable? = null

        for (attempt in plan) {
            if (attempt.explicitCodecName != null &&
                availableAvcEncoders != null &&
                attempt.explicitCodecName.lowercase(Locale.US) !in availableAvcEncoders
            ) {
                continue
            }

            var encoder: MediaCodec? = null
            try {
                encoder = if (attempt.explicitCodecName != null) {
                    MediaCodec.createByCodecName(attempt.explicitCodecName)
                } else {
                    MediaCodec.createEncoderByType(attempt.mimeType)
                }
                val isHevc = attempt.mimeType == MediaFormat.MIMETYPE_VIDEO_HEVC
                val codecCaps = runCatching { encoder.codecInfo.getCapabilitiesForType(attempt.mimeType) }.getOrNull()
                val videoCaps = codecCaps?.videoCapabilities
                val encCaps = codecCaps?.encoderCapabilities

                val wAlign = if (attempt.require16Aligned) {
                    16
                } else {
                    videoCaps?.widthAlignment?.coerceIn(2, 16) ?: 2
                }
                val hAlign = if (attempt.require16Aligned) {
                    16
                } else {
                    videoCaps?.heightAlignment?.coerceIn(2, 16) ?: 2
                }
                val maxCodecW = videoCaps?.supportedWidths?.upper ?: 3840
                val maxCodecH = videoCaps?.supportedHeights?.upper ?: 2160
                val (width, height) = computeClampedAspectDimensions(
                    reqWidth = attempt.targetWidth,
                    reqHeight = attempt.targetHeight,
                    maxCodecW = maxCodecW,
                    maxCodecH = maxCodecH,
                    widthAlignment = wAlign,
                    heightAlignment = hAlign
                )

                val codecMaxBitrate = videoCaps?.bitrateRange?.upper ?: 100_000_000
                val effectiveMaxBitrate = attempt.maxBitrateCap?.let { minOf(it, codecMaxBitrate) } ?: codecMaxBitrate
                val targetBitrate = computeTargetExportBitrate(
                    width = width,
                    height = height,
                    fps = attempt.fps,
                    quality = request.quality,
                    maxSupportedBitrate = effectiveMaxBitrate,
                    isHevc = isHevc
                )

                val configuredFormat = if (attempt.conservativeFlagsOnly) {
                    configureConservativeEncoder(
                        encoder = encoder,
                        mime = attempt.mimeType,
                        width = width,
                        height = height,
                        fps = attempt.fps,
                        bitrate = targetBitrate
                    )
                } else {
                    configureEncoderWithProfileFallback(
                        encoder = encoder,
                        mime = attempt.mimeType,
                        width = width,
                        height = height,
                        fps = attempt.fps,
                        bitrate = targetBitrate,
                        maxComplexity = encCaps?.complexityRange?.upper
                    )
                }
                return encoder to configuredFormat
            } catch (t: Throwable) {
                lastError = t
                runCatching { encoder?.release() }
            }
        }
        throw lastError ?: IllegalStateException("Unable to configure hardware or software video encoder on this device")
    }

    /**
     * Conservative baseline-safe H.264 configuration (no `KEY_COMPLEXITY`, no `KEY_PROFILE`/`KEY_LEVEL` override)
     * with strict 16-aligned dimensions for budget hardware and software encoders (`c2.android.avc.encoder`,
     * `OMX.google.h264.encoder`).
     */
    private fun configureConservativeEncoder(
        encoder: MediaCodec,
        mime: String,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int
    ): MediaFormat {
        val (safeW, safeH) = computeAspectPreservingDimensions(width, height, 16, 16)

        fun buildConservativeFormat(useCbr: Boolean): MediaFormat =
            MediaFormat.createVideoFormat(mime, safeW, safeH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (useCbr) {
                    setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
            }

        val attempts = listOf(true, false)
        var lastErr: Exception? = null
        for (useCbr in attempts) {
            val fmt = buildConservativeFormat(useCbr)
            try {
                encoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return fmt
            } catch (e: Exception) {
                lastErr = e
                runCatching { encoder.reset() }
            }
        }
        throw lastErr ?: IllegalStateException("Conservative H.264 encoder configuration failed")
    }

    private fun configureEncoderWithProfileFallback(
        encoder: MediaCodec,
        mime: String,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int,
        maxComplexity: Int?
    ): MediaFormat {
        val isHevc = mime == MediaFormat.MIMETYPE_VIDEO_HEVC
        val pixels = width.toLong() * height.toLong()
        val targetLevel = if (isHevc) {
            when {
                pixels >= 7_000_000L && fps >= 50 -> MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel51
                pixels >= 3_500_000L -> MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel5
                pixels >= 1_900_000L && fps >= 50 -> MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel41
                else -> MediaCodecInfo.CodecProfileLevel.HEVCMainTierLevel4
            }
        } else {
            when {
                pixels >= 7_000_000L && fps >= 50 -> MediaCodecInfo.CodecProfileLevel.AVCLevel52
                width >= 2560 || height >= 2560 || pixels > 2_200_000L -> MediaCodecInfo.CodecProfileLevel.AVCLevel51
                pixels >= 1_900_000L && fps >= 50 -> MediaCodecInfo.CodecProfileLevel.AVCLevel42
                else -> MediaCodecInfo.CodecProfileLevel.AVCLevel41
            }
        }

        fun buildFormat(w: Int, h: Int, profile: Int?, useVbr: Boolean, useComplexity: Boolean): MediaFormat =
            MediaFormat.createVideoFormat(mime, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (useVbr) {
                    setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                }
                if (useComplexity && maxComplexity != null) {
                    setInteger(MediaFormat.KEY_COMPLEXITY, maxComplexity)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    // Zero B-frame reordering prevents MediaMuxer PTS glitches on strict hardware encoders
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                    // OpenGL ES renders full-range [0..255] sRGB pixels into the encoder surface
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL)
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                }
                if (profile != null) {
                    setInteger(MediaFormat.KEY_PROFILE, profile)
                    setInteger(MediaFormat.KEY_LEVEL, targetLevel)
                }
            }

        data class ConfigAttempt(val profile: Int?, val useVbr: Boolean, val useComplexity: Boolean)
        val primaryProfile = if (isHevc) {
            MediaCodecInfo.CodecProfileLevel.HEVCProfileMain
        } else {
            MediaCodecInfo.CodecProfileLevel.AVCProfileHigh
        }
        val secondaryProfile = if (isHevc) null else MediaCodecInfo.CodecProfileLevel.AVCProfileMain

        val attempts = buildList {
            add(ConfigAttempt(primaryProfile, useVbr = true, useComplexity = true))
            add(ConfigAttempt(primaryProfile, useVbr = true, useComplexity = false))
            add(ConfigAttempt(primaryProfile, useVbr = false, useComplexity = false))
            if (secondaryProfile != null) {
                add(ConfigAttempt(secondaryProfile, useVbr = true, useComplexity = false))
            }
            add(ConfigAttempt(null, useVbr = true, useComplexity = false))
            add(ConfigAttempt(null, useVbr = false, useComplexity = false))
        }

        for (attempt in attempts) {
            val fmt = buildFormat(width, height, attempt.profile, attempt.useVbr, attempt.useComplexity)
            try {
                encoder.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                return fmt
            } catch (_: Exception) {
                runCatching { encoder.reset() }
            }
        }

        // Final Fallback: 16-aligned aspect-preserving dimensions for strict legacy hardware encoders
        val (safeW, safeH) = computeAspectPreservingDimensions(width, height, 16, 16)
        val fallbackFmt = buildFormat(safeW, safeH, profile = null, useVbr = false, useComplexity = false)
        encoder.configure(fallbackFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        return fallbackFmt
    }

    private fun publishVideoToMediaStore(context: Context, source: File, fileName: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/DraftRig3D")
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create MediaStore video entry")
            context.contentResolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            }
            return uri
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "DraftRig3D").apply { mkdirs() }
            val dest = File(dir, fileName)
            source.copyTo(dest, overwrite = true)
            return runCatching {
                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            }.getOrElse { Uri.fromFile(dest) }
        }
    }

    private fun publishZipToDownloads(context: Context, source: File, fileName: String): Uri {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/DraftRig3D")
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Failed to create MediaStore Downloads entry")
            context.contentResolver.openOutputStream(uri)?.use { out ->
                source.inputStream().use { it.copyTo(out) }
            }
            return uri
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "DraftRig3D").apply { mkdirs() }
            val dest = File(dir, fileName)
            source.copyTo(dest, overwrite = true)
            return runCatching {
                androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            }.getOrElse { Uri.fromFile(dest) }
        }
    }
}
