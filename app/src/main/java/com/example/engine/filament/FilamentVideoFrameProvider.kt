package com.example.engine.filament

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.MediaPlaneData
import com.google.android.filament.Engine
import com.google.android.filament.Texture
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor

/**
 * Lightweight, bounded, zero-leak timeline-synced video frame provider for `NodeType.MEDIA_PLANE`
 * nodes with `isVideo == true`.
 *
 * Uses `MediaMetadataRetriever` strictly on zero-permission SAF/app-private URIs (zero storage
 * permissions), decodes at max 512 px, optionally applies chroma-key alpha via
 * [FilamentMaterialLibrary.applyChromaKeyToArgbPixels], and reuses a single Filament [Texture]
 * per node in-place. Falls back gracefully to static preview PNG on JVM tests or missing URIs.
 */
class FilamentVideoFrameProvider(
    private val context: Context? = null
) {

    companion object {
        private const val TAG = "FilamentVideoPlane"
        private const val MAX_DECODE_DIM = 512
        private const val QUANTIZE_STEP_US = 33_333L // ~30 FPS quantization step
        private const val MAX_ACTIVE_DECODERS = 6

        /**
         * Pure deterministic mapper from timeline `(frame, fps)` to a quantized microsecond
         * timestamp, looping cleanly modulo [durationMs] when `durationMs > 0`.
         */
        fun computeVideoSampleTimeUs(
            frame: Float,
            fps: Int,
            durationMs: Long
        ): Long {
            val safeFps = fps.coerceAtLeast(1).toDouble()
            val safeFrame = if (frame.isFinite()) maxOf(0.0, frame.toDouble()) else 0.0
            val rawUs = (safeFrame / safeFps) * 1_000_000.0
            val wrappedUs = if (durationMs > 0L) {
                val durUs = durationMs.toDouble() * 1_000.0
                rawUs - floor(rawUs / durUs) * durUs
            } else {
                rawUs
            }
            val q = (wrappedUs / QUANTIZE_STEP_US.toDouble()).toLong()
            return (q * QUANTIZE_STEP_US).coerceAtLeast(0L)
        }
    }

    private class VideoNodeState(
        val uriKey: String,
        val retriever: MediaMetadataRetriever,
        val durationMs: Long
    ) {
        var texture: Texture? = null
        var texWidth: Int = 0
        var texHeight: Int = 0
        var lastSampleTimeUs: Long = -1L
        var lastChromaKeyMode: ChromaKeyMode = ChromaKeyMode.NONE
        var lastChromaThresholdInt: Int = -1
        var argbScratch: IntArray? = null
        var uploadBuffer: ByteBuffer? = null
    }

    private val states = LinkedHashMap<String, VideoNodeState>(MAX_ACTIVE_DECODERS, 0.75f, true)
    private val failedUris = HashSet<String>()

    /**
     * Returns an updated Filament [Texture] for a video `MEDIA_PLANE` node at timeline [frame],
     * or `null` if the clip is unavailable (caller should keep static `localCachePath` preview).
     */
    fun getVideoTexture(
        engine: Engine?,
        nodeId: String,
        mediaPlane: MediaPlaneData,
        frame: Float,
        fps: Int
    ): Texture? {
        if (!mediaPlane.isVideo) return null
        val uriStr = mediaPlane.mediaUri?.takeIf { it.isNotBlank() } ?: return null
        val ctx = context ?: return null
        val eng = engine ?: return null
        if (failedUris.contains(uriStr)) return null

        val existing = states[nodeId]
        val state = if (existing != null && existing.uriKey == uriStr) {
            existing
        } else {
            if (existing != null) {
                releaseState(eng, existing)
                states.remove(nodeId)
            }
            val opened = openDecoder(ctx, uriStr) ?: run {
                failedUris.add(uriStr)
                return null
            }
            evictIfFull(eng)
            states[nodeId] = opened
            opened
        }

        val sampleTimeUs = computeVideoSampleTimeUs(frame, fps, state.durationMs)
        val threshInt = (mediaPlane.chromaThreshold * 100f).toInt()
        if (state.texture != null &&
            state.lastSampleTimeUs == sampleTimeUs &&
            state.lastChromaKeyMode == mediaPlane.chromaKeyMode &&
            state.lastChromaThresholdInt == threshInt
        ) {
            return state.texture
        }

        return try {
            val rawBmp = state.retriever.getFrameAtTime(sampleTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return state.texture
            val scaledBmp = downscaleIfNeeded(rawBmp, MAX_DECODE_DIM)
            if (scaledBmp !== rawBmp) rawBmp.recycle()
            val rgbaBmp = if (scaledBmp.config == Bitmap.Config.ARGB_8888) {
                scaledBmp
            } else {
                scaledBmp.copy(Bitmap.Config.ARGB_8888, false).also { scaledBmp.recycle() }
            }

            val w = rgbaBmp.width.coerceAtLeast(1)
            val h = rgbaBmp.height.coerceAtLeast(1)
            val pxCount = w * h
            val byteLen = pxCount * 4

            var argb = state.argbScratch
            if (argb == null || argb.size != pxCount) {
                argb = IntArray(pxCount)
                state.argbScratch = argb
            }
            rgbaBmp.getPixels(argb, 0, w, 0, 0, w, h)
            rgbaBmp.recycle()

            if (mediaPlane.chromaKeyMode != ChromaKeyMode.NONE) {
                FilamentMaterialLibrary.applyChromaKeyToArgbPixels(argb, mediaPlane.chromaKeyMode, mediaPlane.chromaThreshold)
            }

            var buf = state.uploadBuffer
            if (buf == null || buf.capacity() != byteLen) {
                buf = ByteBuffer.allocateDirect(byteLen).order(ByteOrder.nativeOrder())
                state.uploadBuffer = buf
            }
            buf.clear()
            for (i in 0 until pxCount) {
                val p = argb[i]
                val a = (p ushr 24) and 0xFF
                val r = (p ushr 16) and 0xFF
                val g = (p ushr 8) and 0xFF
                val b = p and 0xFF
                buf.put(r.toByte())
                buf.put(g.toByte())
                buf.put(b.toByte())
                buf.put(a.toByte())
            }
            buf.position(0)
            buf.limit(byteLen)

            var tex = state.texture
            if (tex == null || state.texWidth != w || state.texHeight != h) {
                tex?.let { try { eng.destroyTexture(it) } catch (_: Throwable) {} }
                tex = Texture.Builder()
                    .width(w)
                    .height(h)
                    .levels(1)
                    .sampler(Texture.Sampler.SAMPLER_2D)
                    .format(Texture.InternalFormat.SRGB8_A8)
                    .build(eng)
                state.texture = tex
                state.texWidth = w
                state.texHeight = h
            }
            uploadRgba8(tex, eng, buf)
            state.lastSampleTimeUs = sampleTimeUs
            state.lastChromaKeyMode = mediaPlane.chromaKeyMode
            state.lastChromaThresholdInt = threshInt
            tex
        } catch (t: Throwable) {
            Log.w(TAG, "Video frame decode skipped ($nodeId): ${t.message}")
            state.texture
        }
    }

    private fun openDecoder(ctx: Context, uriStr: String): VideoNodeState? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(ctx, Uri.parse(uriStr))
            val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val durMs = durStr?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            VideoNodeState(uriKey = uriStr, retriever = retriever, durationMs = durMs)
        } catch (t: Throwable) {
            try { retriever.release() } catch (_: Throwable) {}
            Log.w(TAG, "Could not open media URI for video plane: ${t.message}")
            null
        }
    }

    private fun downscaleIfNeeded(bmp: Bitmap, maxDim: Int): Bitmap {
        val maxSide = maxOf(bmp.width, bmp.height)
        if (maxSide <= maxDim) return bmp
        val scale = maxDim.toFloat() / maxSide.toFloat()
        val w = (bmp.width * scale).toInt().coerceAtLeast(1)
        val h = (bmp.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bmp, w, h, true)
    }

    @Suppress("DEPRECATION")
    private fun uploadRgba8(texture: Texture, engine: Engine, buffer: ByteBuffer) {
        texture.setImage(
            engine,
            0,
            Texture.PixelBufferDescriptor(buffer, Texture.Format.RGBA, Texture.Type.UBYTE)
        )
    }

    private fun evictIfFull(engine: Engine) {
        while (states.size >= MAX_ACTIVE_DECODERS) {
            val eldestKey = states.keys.firstOrNull() ?: break
            states.remove(eldestKey)?.let { releaseState(engine, it) }
        }
    }

    private fun releaseState(engine: Engine, state: VideoNodeState) {
        state.texture?.let {
            try { engine.destroyTexture(it) } catch (_: Throwable) {}
            state.texture = null
        }
        try { state.retriever.release() } catch (_: Throwable) {}
        state.argbScratch = null
        state.uploadBuffer = null
    }

    fun pruneInactive(engine: Engine, activeNodeIds: Set<String>) {
        val stale = states.keys.filter { it !in activeNodeIds }
        for (id in stale) {
            states.remove(id)?.let { releaseState(engine, it) }
        }
    }

    fun destroy(engine: Engine) {
        for (state in states.values) {
            releaseState(engine, state)
        }
        states.clear()
        failedUris.clear()
    }
}
