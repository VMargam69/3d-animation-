package com.example.engine.io

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.CullMode
import com.example.engine.model.MaterialData
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * Offline Media & 3D VFX Image/Video Plane manager.
 * Imports user-selected local images or MP4 VFX clips via zero-permission Android Photo Picker / SAF
 * (never requests READ_EXTERNAL_STORAGE / READ_MEDIA_*), caches a texture preview locally, supports
 * Black-Key / Green-Screen chroma keying, emissive glow, billboard-face-camera, and bone attachment.
 */
object MediaPlaneManager {

    fun createMediaPlaneMesh(aspectRatio: Float = 16f / 9f, height: Float = 1.6f): MeshData {
        val safeAspect = aspectRatio.coerceIn(0.25f, 4.0f)
        val halfH = height * 0.5f
        val halfW = halfH * safeAspect
        val verts = floatArrayOf(
            -halfW, -halfH, 0f,
             halfW, -halfH, 0f,
             halfW,  halfH, 0f,
            -halfW,  halfH, 0f
        )
        val norms = floatArrayOf(
            0f, 0f, 1f,
            0f, 0f, 1f,
            0f, 0f, 1f,
            0f, 0f, 1f
        )
        val uvs = floatArrayOf(
            0f, 1f,
            1f, 1f,
            1f, 0f,
            0f, 0f
        )
        val indices = intArrayOf(0, 1, 2, 0, 2, 3)
        return MeshData(
            vertices = verts,
            normals = norms,
            uvs = uvs,
            indices = indices,
            colors = FloatArray(12) { 1f },
            useVertexColors = false
        )
    }

    /**
     * Pure-Kotlin pixel chroma-key alpha calculator used for both unit testing and offline PNG
     * baking so Black-Key (fire/sparks/smoke) and Green-Screen VFX planes stay crisp everywhere.
     */
    fun computeChromaKeyAlpha(r: Float, g: Float, b: Float, mode: ChromaKeyMode, threshold: Float): Float {
        val t = threshold.coerceIn(0.02f, 0.85f)
        return when (mode) {
            ChromaKeyMode.NONE -> 1f
            ChromaKeyMode.BLACK -> {
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                smoothstep(t * 0.5f, t * 1.4f + 0.02f, luma)
            }
            ChromaKeyMode.GREEN -> {
                val greenDom = g - max(r, b)
                1f - smoothstep(t * 0.4f, t * 1.3f + 0.03f, greenDom)
            }
        }
    }

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val denom = (edge1 - edge0).coerceAtLeast(1e-5f)
        val u = ((x - edge0) / denom).coerceIn(0f, 1f)
        return u * u * (3f - 2f * u)
    }

    /**
     * Copies a Photo Picker / SAF image or MP4 VFX frame into app-private cache and builds a
     * ready-to-place [SceneNode] with [NodeType.MEDIA_PLANE].
     */
    fun importMediaPlaneFromUri(
        context: Context,
        uri: Uri,
        chromaKeyMode: ChromaKeyMode = ChromaKeyMode.NONE,
        billboard: Boolean = false
    ): Result<SceneNode> = runCatching {
        val mime = context.contentResolver.getType(uri).orEmpty()
        val isVideo = mime.startsWith("video/", ignoreCase = true) || uri.toString().endsWith(".mp4", ignoreCase = true)

        val dir = File(context.filesDir, "media_planes").apply { mkdirs() }
        val outFile = File(dir, "media_${System.currentTimeMillis()}.png")

        val rawBitmap: Bitmap = if (isVideo) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: error("Could not extract preview frame from video clip")
            } finally {
                runCatching { retriever.release() }
            }
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            } ?: error("Could not decode selected image")
        }

        val aspect = (rawBitmap.width.toFloat() / rawBitmap.height.coerceAtLeast(1).toFloat()).coerceIn(0.3f, 3.5f)
        val maxDim = 1024
        val scaled = if (rawBitmap.width > maxDim || rawBitmap.height > maxDim) {
            val scale = maxDim.toFloat() / max(rawBitmap.width, rawBitmap.height).toFloat()
            Bitmap.createScaledBitmap(
                rawBitmap,
                (rawBitmap.width * scale).toInt().coerceAtLeast(16),
                (rawBitmap.height * scale).toInt().coerceAtLeast(16),
                true
            ).also { if (it !== rawBitmap) rawBitmap.recycle() }
        } else rawBitmap

        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        scaled.recycle()

        val mediaData = MediaPlaneData(
            mediaUri = uri.toString(),
            localCachePath = outFile.absolutePath,
            isVideo = isVideo,
            chromaKeyMode = chromaKeyMode,
            chromaThreshold = 0.20f,
            billboard = billboard,
            emissiveBoost = if (chromaKeyMode == ChromaKeyMode.BLACK) 1.35f else 1.0f,
            aspectRatio = aspect
        )

        SceneNode(
            name = if (isVideo) "VFX Video Plane" else "Image VFX Plane",
            nodeType = NodeType.MEDIA_PLANE,
            primitiveKind = PrimitiveKind.PLANE,
            transform = Transform3D(position = Vec3(0f, 1.35f, 0.4f)),
            mesh = createMediaPlaneMesh(aspectRatio = aspect),
            material = MaterialData(
                name = "Media VFX Material",
                baseColor = 0xFFFFFFFF,
                roughness = 0.5f,
                metallic = 0.0f,
                opacity = 1.0f,
                emissionColor = 0xFFFFFFFF,
                emissionStrength = if (chromaKeyMode == ChromaKeyMode.BLACK) 0.45f else 0.15f,
                texturePath = outFile.absolutePath,
                cullMode = CullMode.NONE,
                unlit = true
            ),
            mediaPlane = mediaData,
            categoryTag = "MEDIA_VFX"
        )
    }

    /**
     * Creates a built-in offline procedural VFX Energy Burst plane (so users can test Media VFX
     * chroma-keying, glowing sprites, and bone attachment even without picking a gallery file).
     */
    fun createProceduralVfxPlaneNode(
        name: String = "Energy Glow VFX",
        colorHex: Long = 0xFF22D3EE,
        billboard: Boolean = true
    ): SceneNode {
        val mediaData = MediaPlaneData(
            isVideo = false,
            chromaKeyMode = ChromaKeyMode.BLACK,
            chromaThreshold = 0.18f,
            billboard = billboard,
            emissiveBoost = 1.45f,
            aspectRatio = 1.0f
        )
        return SceneNode(
            name = name,
            nodeType = NodeType.MEDIA_PLANE,
            primitiveKind = PrimitiveKind.PLANE,
            transform = Transform3D(position = Vec3(0f, 1.4f, 0.35f)),
            mesh = createMediaPlaneMesh(aspectRatio = 1.0f, height = 1.1f),
            material = MaterialData(
                name = "$name Mat",
                baseColor = colorHex,
                roughness = 0.2f,
                metallic = 0.0f,
                opacity = 0.85f,
                emissionColor = colorHex,
                emissionStrength = 1.2f,
                cullMode = CullMode.NONE,
                unlit = true
            ),
            mediaPlane = mediaData,
            categoryTag = "MEDIA_VFX"
        )
    }
}
