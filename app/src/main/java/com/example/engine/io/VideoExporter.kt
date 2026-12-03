package com.example.engine.io

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.audio.TimelineAudioManager
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.RenderConfig
import com.example.engine.model.ExportResolution
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.RenderAlgorithmMode
import com.example.engine.model.RenderQuality
import com.example.engine.model.SceneDocument
import com.example.engine.model.ShadingMode
import com.example.engine.model.VideoCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
    val cinemaTone: Boolean = RenderAlgorithmMode.CINEMA_PRO.cinemaToneDefault
)

object VideoExporter {

    private const val EGL_RECORDABLE_ANDROID = 0x3142
    private const val EGL_OPENGL_ES3_BIT_KHR = 0x0040
    private const val EOS_DRAIN_TIMEOUT_MS = 5_500L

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
     * Computes a razor-sharp, macroblock-free target bitrate tuned per resolution (480p/720p/1080p/2K/4K),
     * frame rate (24/30/60 FPS), quality tier, and codec (H.264 High vs H.265 HEVC), clamped to hardware limits.
     */
    internal fun computeTargetExportBitrate(
        width: Int,
        height: Int,
        fps: Int,
        quality: RenderQuality,
        maxSupportedBitrate: Int = 100_000_000,
        isHevc: Boolean = false
    ): Int {
        val baseBps = quality.bitrateMbps.toDouble() * 1_000_000.0
        val pixelRatio = (width.toDouble() * height.toDouble()) / (1920.0 * 1080.0)
        // Sub-linear perceptual curve keeps 720p crisp & generous while scaling cleanly up to 4K UHD
        val pixelFactor = pixelRatio.coerceAtLeast(0.1).pow(0.82).coerceIn(0.42, 2.85)
        val fpsFactor = (fps / 30.0).pow(0.75).coerceIn(0.84, 1.68)
        val codecFactor = if (isHevc) 0.80 else 1.0
        val scaled = (baseBps * pixelFactor * fpsFactor * codecFactor).roundToInt()
        val safeMax = maxSupportedBitrate.coerceIn(6_000_000, 100_000_000)
        return scaled.coerceIn(6_000_000, safeMax)
    }

    /**
     * Genuine offline hardware-accelerated MP4 (H.264) exporter using offscreen EGL14 + OpenGL ES 3.0
     * with true offscreen 4x MSAA + Supersampled FBO rendering, 2048px soft shadows, Contrast-Adaptive
     * Sharpening (CAS), anti-banding dithering, BT.709 full-range color metadata, and High Profile VBR encoding.
     */
    suspend fun exportToMp4(
        context: Context,
        scene: SceneDocument,
        request: VideoExportRequest,
        onProgress: (Float) -> Unit
    ): Result<Pair<Uri, String>> = withContext(Dispatchers.Default) {
        runCatching {
            val fps = request.fps.coerceIn(15, 60)
            val startF = request.startFrame.coerceAtLeast(0)
            val endF = request.endFrame.coerceAtLeast(startF + 1)
            val totalFrames = (endF - startF + 1).coerceAtLeast(1)

            val tempFile = File(context.cacheDir, "export_${System.currentTimeMillis()}.mp4")
            val muxedTempFile = File(context.cacheDir, "export_mux_${System.currentTimeMillis()}.mp4")
            try {
                val (encoder, configuredFormat) = createAndConfigureBestEncoder(request, fps)
                var inputSurface: Surface? = null
                var muxer: MediaMuxer? = null
                var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
                var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
                var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
                val glRenderer = GlSceneRenderer()

                try {
                    val encWidth = configuredFormat.getInteger(MediaFormat.KEY_WIDTH)
                    val encHeight = configuredFormat.getInteger(MediaFormat.KEY_HEIGHT)

                    inputSurface = encoder.createInputSurface()
                    encoder.start()

                    // Native offscreen EGL14 + OpenGL ES 3.0 hardware-accelerated rendering onto MediaCodec Surface
                    eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                    val version = IntArray(2)
                    if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                        error("Failed to initialize offscreen EGL14 display")
                    }
                    val eglConfig = chooseBestOffscreenEglConfig(eglDisplay, forRecordableWindow = true)
                        ?: error("Unable to find recordable EGL config for video export")
                    val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                    eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
                    if (eglContext == EGL14.EGL_NO_CONTEXT) error("Failed to create OpenGL ES 3.0 export context")
                    eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, eglConfig, inputSurface, intArrayOf(EGL14.EGL_NONE), 0)
                    if (eglSurface == EGL14.EGL_NO_SURFACE) error("Failed to create encoder EGL window surface")
                    if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                        error("Failed to bind offscreen EGL surface")
                    }
                    glRenderer.exportHighQuality = true
                    glRenderer.exportSupersampleScale = resolveExportSupersampleScale(request.quality, request.algorithmMode)
                    glRenderer.exportSharpness = request.sharpness.coerceIn(0f, 1.0f)
                    glRenderer.exportDetailClarity = request.detailClarity.coerceIn(0f, 1.0f)
                    glRenderer.exportCinemaTone = request.cinemaTone
                    glRenderer.exportShadowMapTarget = request.algorithmMode.shadowMapTarget
                    glRenderer.initGl()

                    val activeMuxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    muxer = activeMuxer
                    var trackIndex = -1
                    var muxerStarted = false
                    val bufferInfo = MediaCodec.BufferInfo()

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
                    val nsPerFrame = 1_000_000_000L / fps

                    for (i in 0 until totalFrames) {
                        coroutineContext.ensureActive()
                        val frameNum = (startF + i).toFloat()
                        val evaluated = AnimationEvaluator.evaluate(scene, frameNum)
                        val ptsNs = i * nsPerFrame
                        glRenderer.renderSceneFrame(encWidth, encHeight, baseConfig, evaluated, forExport = true)
                        EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsNs)
                        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                        drainEncoder(false)
                        onProgress((i + 1).toFloat() / totalFrames.toFloat())
                    }
                    drainEncoder(true)
                } finally {
                    glRenderer.releaseGl()
                    if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                        EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                        if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                        if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                        EGL14.eglTerminate(eglDisplay)
                    }
                    runCatching { encoder.stop() }
                    runCatching { encoder.release() }
                    runCatching { inputSurface?.release() }
                    runCatching { muxer?.stop() }
                    runCatching { muxer?.release() }
                }

                // Optionally mux AAC audio track into exported MP4 when Timeline Audio is active
                val totalDurationUs = (totalFrames.toLong() * 1_000_000L) / fps.coerceAtLeast(1)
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
        }
    }

    /**
     * Renders every frame in the requested range via offscreen EGL Pbuffer (24-bit depth + 4x MSAA fallback)
     * and packages numbered high-quality images (JPEG / WebP / PNG) into an offline ZIP archive.
     */
    suspend fun exportToImageSequence(
        context: Context,
        scene: SceneDocument,
        request: VideoExportRequest,
        onProgress: (Float) -> Unit
    ): Result<Pair<Uri, String>> = withContext(Dispatchers.Default) {
        runCatching {
            val width = request.resolution.width.coerceIn(256, 3840)
            val height = request.resolution.height.coerceIn(256, 3840)
            val startF = request.startFrame.coerceAtLeast(0)
            val endF = request.endFrame.coerceAtLeast(startF)
            val totalFrames = (endF - startF + 1).coerceAtLeast(1)

            val tempZip = File(context.cacheDir, "seq_${System.currentTimeMillis()}.zip")
            try {
                var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
                var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
                var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
                val renderer = GlSceneRenderer()

                try {
                eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
                val version = IntArray(2)
                if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) {
                    error("Failed to initialize offscreen EGL14 display")
                }

                val eglConfig = chooseBestOffscreenEglConfig(eglDisplay, forRecordableWindow = false)
                    ?: error("Unable to find Pbuffer EGL config for image sequence export")

                val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
                eglContext = EGL14.eglCreateContext(eglDisplay, eglConfig, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
                val pbufferAttribs = intArrayOf(
                    EGL14.EGL_WIDTH, width,
                    EGL14.EGL_HEIGHT, height,
                    EGL14.EGL_NONE
                )
                eglSurface = EGL14.eglCreatePbufferSurface(eglDisplay, eglConfig, pbufferAttribs, 0)
                if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
                    error("Failed to bind offscreen Pbuffer surface")
                }

                renderer.exportHighQuality = true
                renderer.exportSupersampleScale = resolveExportSupersampleScale(request.quality, request.algorithmMode)
                renderer.exportSharpness = request.sharpness.coerceIn(0f, 1.0f)
                renderer.exportDetailClarity = request.detailClarity.coerceIn(0f, 1.0f)
                renderer.exportCinemaTone = request.cinemaTone
                renderer.exportShadowMapTarget = request.algorithmMode.shadowMapTarget
                renderer.initGl()

                val baseConfig = RenderConfig(
                    scene = scene,
                    shadingMode = request.shadingMode,
                    showGrid = false,
                    showSkeleton = false,
                    showGizmo = false
                )
                val pixelBuf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
                val rawRowBytes = ByteArray(width * 4)
                val flippedPixels = IntArray(width * height)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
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
                val imgBytesOut = ByteArrayOutputStream(width * height / 2)

                try {
                    ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZip))).use { zos ->
                        for (i in 0 until totalFrames) {
                            coroutineContext.ensureActive()
                            val frameNum = (startF + i).toFloat()
                            val evaluated = AnimationEvaluator.evaluate(scene, frameNum)
                            renderer.renderSceneFrame(width, height, baseConfig, evaluated, forExport = true)
                            GLES30.glFinish()

                            pixelBuf.rewind()
                            GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixelBuf)
                            pixelBuf.rewind()

                            // Vertical flip RGBA -> ARGB packed ints
                            for (y in 0 until height) {
                                pixelBuf.get(rawRowBytes)
                                val dstRow = (height - 1 - y) * width
                                var p = 0
                                for (x in 0 until width) {
                                    val r = rawRowBytes[p].toInt() and 0xFF
                                    val g = rawRowBytes[p + 1].toInt() and 0xFF
                                    val b = rawRowBytes[p + 2].toInt() and 0xFF
                                    val a = rawRowBytes[p + 3].toInt() and 0xFF
                                    flippedPixels[dstRow + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
                                    p += 4
                                }
                            }
                            bitmap.setPixels(flippedPixels, 0, width, 0, 0, width, height)

                            imgBytesOut.reset()
                            bitmap.compress(compressFormat, imgQuality, imgBytesOut)
                            val entryName = String.format(Locale.US, "frame_%04d.%s", startF + i, request.imageCodec.extension)
                            zos.putNextEntry(ZipEntry(entryName))
                            zos.write(imgBytesOut.toByteArray())
                            zos.closeEntry()

                            onProgress((i + 1).toFloat() / totalFrames.toFloat())
                        }
                    }
                } finally {
                    bitmap.recycle()
                }
            } finally {
                renderer.releaseGl()
                if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                    if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                    if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                    EGL14.eglTerminate(eglDisplay)
                }
            }

                val safeTitle = scene.projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "draftrig_seq" }
                val fileName = "${safeTitle}_frames_${System.currentTimeMillis()}.zip"
                val outUri = publishZipToDownloads(context, tempZip, fileName)
                outUri to fileName
            } finally {
                runCatching { if (tempZip.exists()) tempZip.delete() }
            }
        }
    }

    /**
     * Selects the highest-quality EGLConfig available, preferring 24-bit depth + 4x MSAA
     * with clean fallbacks down to 2x MSAA / no MSAA / 16-bit depth.
     */
    private fun chooseBestOffscreenEglConfig(display: EGLDisplay, forRecordableWindow: Boolean): EGLConfig? {
        val surfaceType = if (forRecordableWindow) EGL14.EGL_WINDOW_BIT else EGL14.EGL_PBUFFER_BIT
        val attempts = listOf(
            Triple(24, 1, 4), // Ideal: 24-bit depth + 4x MSAA
            Triple(24, 1, 2), // Fallback 1: 24-bit depth + 2x MSAA
            Triple(24, 0, 0), // Fallback 2: 24-bit depth, no MSAA
            Triple(16, 1, 4), // Fallback 3: 16-bit depth + 4x MSAA
            Triple(16, 0, 0)  // Fallback 4: universal 16-bit depth
        )
        val renderableFlags = listOf(EGL_OPENGL_ES3_BIT_KHR, EGL14.EGL_OPENGL_ES2_BIT)

        for (renderable in renderableFlags) {
            for ((depthBits, sampleBuffers, samples) in attempts) {
                val list = ArrayList<Int>(24).apply {
                    add(EGL14.EGL_RED_SIZE); add(8)
                    add(EGL14.EGL_GREEN_SIZE); add(8)
                    add(EGL14.EGL_BLUE_SIZE); add(8)
                    add(EGL14.EGL_ALPHA_SIZE); add(8)
                    add(EGL14.EGL_DEPTH_SIZE); add(depthBits)
                    add(EGL14.EGL_SURFACE_TYPE); add(surfaceType)
                    add(EGL14.EGL_RENDERABLE_TYPE); add(renderable)
                    if (sampleBuffers > 0) {
                        add(EGL14.EGL_SAMPLE_BUFFERS); add(sampleBuffers)
                        add(EGL14.EGL_SAMPLES); add(samples)
                    }
                    if (forRecordableWindow) {
                        add(EGL_RECORDABLE_ANDROID); add(1)
                    }
                    add(EGL14.EGL_NONE)
                }
                val configs = arrayOfNulls<EGLConfig>(1)
                val numConfigs = IntArray(1)
                if (EGL14.eglChooseConfig(display, list.toIntArray(), 0, configs, 0, 1, numConfigs, 0) &&
                    numConfigs[0] > 0 && configs[0] != null
                ) {
                    return configs[0]
                }
            }
        }
        return null
    }

    /**
     * Selects the optimal hardware video encoder (H.265 HEVC Main Profile or H.264 High Profile)
     * for the requested resolution (720p / 1080p / 2K / 4K UHD) with graceful multi-tier fallback.
     */
    private fun createAndConfigureBestEncoder(
        request: VideoExportRequest,
        fps: Int
    ): Pair<MediaCodec, MediaFormat> {
        val isHighRes = request.resolution.width >= 2560 || request.resolution.height >= 2560
        val preferredMimes = when (request.videoCodec) {
            VideoCodec.HEVC_H265 -> listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_AVC)
            VideoCodec.H264_HIGH -> listOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC)
            VideoCodec.AUTO -> if (isHighRes) {
                listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_AVC)
            } else {
                listOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_HEVC)
            }
        }

        var lastError: Throwable? = null
        for (mime in preferredMimes) {
            var encoder: MediaCodec? = null
            try {
                encoder = MediaCodec.createEncoderByType(mime)
                val isHevc = mime == MediaFormat.MIMETYPE_VIDEO_HEVC
                val codecCaps = runCatching { encoder.codecInfo.getCapabilitiesForType(mime) }.getOrNull()
                val videoCaps = codecCaps?.videoCapabilities
                val encCaps = codecCaps?.encoderCapabilities

                // If user asked for 4K/2K in H.264 but this device's H.264 encoder caps below target while HEVC is next, skip to HEVC
                if (!isHevc && isHighRes && preferredMimes.size > 1 && videoCaps != null &&
                    !videoCaps.isSizeSupported(request.resolution.width, request.resolution.height) &&
                    request.videoCodec == VideoCodec.AUTO
                ) {
                    runCatching { encoder.release() }
                    continue
                }

                val wAlign = videoCaps?.widthAlignment?.coerceIn(2, 16) ?: 2
                val hAlign = videoCaps?.heightAlignment?.coerceIn(2, 16) ?: 2
                val maxCodecW = videoCaps?.supportedWidths?.upper ?: 3840
                val maxCodecH = videoCaps?.supportedHeights?.upper ?: 2160
                val (width, height) = computeClampedAspectDimensions(
                    reqWidth = request.resolution.width,
                    reqHeight = request.resolution.height,
                    maxCodecW = maxCodecW,
                    maxCodecH = maxCodecH,
                    widthAlignment = wAlign,
                    heightAlignment = hAlign
                )

                val maxSupportedBitrate = videoCaps?.bitrateRange?.upper ?: 100_000_000
                val targetBitrate = computeTargetExportBitrate(
                    width = width,
                    height = height,
                    fps = fps,
                    quality = request.quality,
                    maxSupportedBitrate = maxSupportedBitrate,
                    isHevc = isHevc
                )
                val maxComplexity = encCaps?.complexityRange?.upper
                val configuredFormat = configureEncoderWithProfileFallback(
                    encoder = encoder,
                    mime = mime,
                    width = width,
                    height = height,
                    fps = fps,
                    bitrate = targetBitrate,
                    maxComplexity = maxComplexity
                )
                return encoder to configuredFormat
            } catch (t: Throwable) {
                lastError = t
                runCatching { encoder?.release() }
            }
        }
        throw lastError ?: IllegalStateException("Unable to configure hardware video encoder on this device")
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
