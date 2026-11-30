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
import com.example.engine.filament.FilamentSceneRenderer
import com.example.engine.gl.GlSceneRenderer
import com.example.engine.gl.RenderConfig
import com.example.engine.model.ExportResolution
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.RenderQuality
import com.example.engine.model.SceneDocument
import com.example.engine.model.ShadingMode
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
import kotlin.math.roundToInt

data class VideoExportRequest(
    val resolution: ExportResolution = ExportResolution.FHD_1080,
    val fps: Int = 30,
    val startFrame: Int = 0,
    val endFrame: Int = 120,
    val quality: RenderQuality = RenderQuality.HIGH,
    val shadingMode: ShadingMode = ShadingMode.MATERIAL,
    val imageCodec: ImageSequenceCodec = ImageSequenceCodec.JPEG
)

object VideoExporter {

    private const val EGL_RECORDABLE_ANDROID = 0x3142
    private const val EGL_OPENGL_ES3_BIT_KHR = 0x0040
    private const val EOS_DRAIN_TIMEOUT_MS = 4_500L

    /**
     * Computes codec-safe even dimensions that preserve exact 1080p (1920x1080) and other aspect ratios
     * without cropping 1080 down to 1072.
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
     * Genuine offline hardware-accelerated MP4 (H.264) exporter using offscreen EGL14 + OpenGL ES 3.0
     * with 24-bit depth buffer, 4x MSAA (with graceful fallback), BT.709 color metadata, High Profile
     * encoding, aspect-preserving 1080p dimensions, and a safe EOS drain timeout guard.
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
                val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
                var inputSurface: Surface? = null
                var muxer: MediaMuxer? = null
                var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
                var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
                var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE
                val glFallbackRenderer = GlSceneRenderer()
                var filamentExporter: FilamentSceneRenderer? = null
                var filamentSwapChain: com.google.android.filament.SwapChain? = null
                var usingFilament = false

                try {
                    val caps = runCatching {
                        encoder.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)?.videoCapabilities
                    }.getOrNull()
                    val wAlign = caps?.widthAlignment?.coerceIn(2, 16) ?: 2
                    val hAlign = caps?.heightAlignment?.coerceIn(2, 16) ?: 2
                    val (width, height) = computeAspectPreservingDimensions(
                        request.resolution.width,
                        request.resolution.height,
                        wAlign,
                        hAlign
                    )

                    val pixelFactor = ((width.toLong() * height.toLong()).toDouble() / (1280.0 * 720.0)).coerceIn(0.65, 2.2)
                    val fpsFactor = (fps / 30.0).coerceIn(0.8, 1.55)
                    val targetBitrate = (request.quality.bitrateMbps * 1_000_000.0 * pixelFactor * fpsFactor)
                        .roundToInt()
                        .coerceIn(3_000_000, 36_000_000)

                    val configuredFormat = configureEncoderWithProfileFallback(encoder, width, height, fps, targetBitrate)
                    val encWidth = configuredFormat.getInteger(MediaFormat.KEY_WIDTH)
                    val encHeight = configuredFormat.getInteger(MediaFormat.KEY_HEIGHT)

                    inputSurface = encoder.createInputSurface()
                    encoder.start()

                    // Try Google Filament offscreen SwapChain directly onto MediaCodec Surface first
                    if (FilamentSceneRenderer.isNativeFilamentAvailable()) {
                        val fRen = FilamentSceneRenderer()
                        if (fRen.initEngine()) {
                            val fSwap = fRen.createExportSwapChain(inputSurface)
                            if (fSwap != null) {
                                filamentExporter = fRen
                                filamentSwapChain = fSwap
                                usingFilament = true
                            } else {
                                fRen.release()
                            }
                        } else {
                            fRen.release()
                        }
                    }

                    // Fallback to proven EGL14 + OpenGL ES 3.0 if Filament unavailable
                    if (!usingFilament) {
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
                        glFallbackRenderer.initGl()
                    }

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
                        if (usingFilament && filamentExporter != null && filamentSwapChain != null) {
                            filamentExporter.renderExportFrame(
                                exportSwapChain = filamentSwapChain,
                                width = encWidth,
                                height = encHeight,
                                cfg = baseConfig,
                                evaluated = evaluated,
                                timestampNanos = ptsNs
                            )
                        } else {
                            glFallbackRenderer.renderSceneFrame(encWidth, encHeight, baseConfig, evaluated, forExport = true)
                            EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, ptsNs)
                            EGL14.eglSwapBuffers(eglDisplay, eglSurface)
                        }
                        drainEncoder(false)
                        onProgress((i + 1).toFloat() / totalFrames.toFloat())
                    }
                    drainEncoder(true)
                } finally {
                    if (usingFilament) {
                        filamentExporter?.destroyExportSwapChain(filamentSwapChain)
                        filamentExporter?.release()
                    } else {
                        glFallbackRenderer.releaseGl()
                        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
                            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                            if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
                            if (eglContext != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
                            EGL14.eglTerminate(eglDisplay)
                        }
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
            val width = request.resolution.width.coerceIn(256, 1920)
            val height = request.resolution.height.coerceIn(256, 1920)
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

    private fun configureEncoderWithProfileFallback(
        encoder: MediaCodec,
        width: Int,
        height: Int,
        fps: Int,
        bitrate: Int
    ): MediaFormat {
        fun buildFormat(w: Int, h: Int, includeHighProfile: Boolean): MediaFormat =
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                    setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                }
                if (includeHighProfile) {
                    setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
                    val level = if (w >= 1920 && fps >= 50) {
                        MediaCodecInfo.CodecProfileLevel.AVCLevel42
                    } else {
                        MediaCodecInfo.CodecProfileLevel.AVCLevel41
                    }
                    setInteger(MediaFormat.KEY_LEVEL, level)
                }
            }

        // Attempt 1: Exact aspect-preserving dimensions + High Profile + BT.709 color metadata
        val highFmt = buildFormat(width, height, includeHighProfile = true)
        try {
            encoder.configure(highFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            return highFmt
        } catch (_: Exception) {
            runCatching { encoder.reset() }
        }

        // Attempt 2: Exact aspect-preserving dimensions + default AVC profile + BT.709 color metadata
        val stdFmt = buildFormat(width, height, includeHighProfile = false)
        try {
            encoder.configure(stdFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            return stdFmt
        } catch (_: Exception) {
            runCatching { encoder.reset() }
        }

        // Attempt 3: 16-aligned aspect-preserving fallback for strict legacy hardware encoders
        val (safeW, safeH) = computeAspectPreservingDimensions(width, height, 16, 16)
        val fallbackFmt = buildFormat(safeW, safeH, includeHighProfile = false)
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
            return Uri.fromFile(dest)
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
            return Uri.fromFile(dest)
        }
    }
}
