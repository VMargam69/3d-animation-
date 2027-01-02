package com.example.engine.filament

import android.util.Log
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.AmbientParticleSystem
import com.example.engine.model.SceneDocument
import com.example.engine.model.Vec3
import com.example.engine.model.WeatherPreset
import com.google.android.filament.Box
import com.google.android.filament.Engine
import com.google.android.filament.EntityManager
import com.google.android.filament.IndexBuffer
import com.google.android.filament.MaterialInstance
import com.google.android.filament.RenderableManager
import com.google.android.filament.Scene
import com.google.android.filament.VertexBuffer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * Lightweight, zero-leak batched Ambient Particles & Weather VFX Renderer for Google Filament 1.82.0.
 *
 * Evaluates active scene `ambientParticles` nodes and `scene.skyConfig.activeWeatherPreset`
 * deterministically via [AmbientParticleSystem] so live preview and offscreen MP4 exports match
 * frame-for-frame. Renders up to [MAX_TOTAL_PARTICLES] camera-facing quads / rain streaks in a
 * single draw call using `OVERLAY_UNLIT_DEPTH` (depth-tested, zero shadow casting).
 *
 * Automatically hidden whenever `scene.skyConfig.greenScreenEnabled == true` to preserve `#00FF00`
 * chroma-key purity.
 */
class FilamentParticleRenderer {

    companion object {
        private const val TAG = "FilamentParticles"
        const val MAX_TOTAL_PARTICLES = 500
        private const val VERTS_PER_QUAD = 4
        private const val INDICES_PER_QUAD = 6
        private const val MAX_VERTS = MAX_TOTAL_PARTICLES * VERTS_PER_QUAD
        private const val MAX_INDICES = MAX_TOTAL_PARTICLES * INDICES_PER_QUAD

        data class ParticleEmitterBatch(
            val data: AmbientParticleData,
            val offsetWorld: Vec3 = Vec3.ZERO
        )

        /**
         * Pure collector returning active particle emitters for [scene].
         * Immediately returns an empty list when [greenScreenEnabled] is `true`.
         */
        fun collectActiveParticleEmitters(
            scene: SceneDocument,
            greenScreenEnabled: Boolean = scene.skyConfig.greenScreenEnabled
        ): List<ParticleEmitterBatch> {
            if (greenScreenEnabled) return emptyList()
            val result = ArrayList<ParticleEmitterBatch>(4)
            var hasWeatherNode = false
            for (node in scene.nodes) {
                if (!node.visible || node.layerName in scene.hiddenLayers) continue
                val ap = node.ambientParticles ?: continue
                if (node.layerName.equals(WeatherPreset.WEATHER_LAYER_NAME, ignoreCase = true)) {
                    hasWeatherNode = true
                }
                result.add(ParticleEmitterBatch(data = ap, offsetWorld = node.transform.position))
            }
            val rawWeather = scene.skyConfig.activeWeatherPreset
            if (!hasWeatherNode && !rawWeather.isNullOrBlank()) {
                val wp = WeatherPreset.fromString(rawWeather)
                val pPreset = wp.particlePreset
                if (pPreset != null && wp.baseParticleCount > 0) {
                    val scale = scene.skyConfig.weatherIntensity.coerceIn(0.15f, 1.5f)
                    val count = (wp.baseParticleCount * scale).toInt()
                        .coerceIn(1, AmbientParticleSystem.MAX_AMBIENT_PARTICLES)
                    result.add(
                        ParticleEmitterBatch(
                            data = AmbientParticleData(
                                preset = pPreset,
                                count = count,
                                area = wp.particleArea,
                                speed = wp.particleSpeed,
                                seed = 77 + wp.ordinal * 19
                            ),
                            offsetWorld = Vec3.ZERO
                        )
                    )
                }
            }
            return result
        }

        /**
         * Resolves sRGB particle color + alpha `(r, g, b, a)` for each [AmbientParticlePreset].
         */
        fun particleColorRgba(preset: AmbientParticlePreset): FloatArray = when (preset) {
            AmbientParticlePreset.DUST -> floatArrayOf(0.95f, 0.88f, 0.72f, 0.55f)
            AmbientParticlePreset.RAIN -> floatArrayOf(0.76f, 0.88f, 1.0f, 0.62f)
            AmbientParticlePreset.SNOW -> floatArrayOf(0.96f, 0.98f, 1.0f, 0.92f)
            AmbientParticlePreset.FIREFLIES -> floatArrayOf(1.0f, 0.92f, 0.42f, 0.95f)
            AmbientParticlePreset.BIRDS -> floatArrayOf(0.16f, 0.18f, 0.24f, 0.95f)
        }

        /**
         * Writes camera-facing billboard quads / rain streaks into flat position & RGBA8 arrays.
         * Returns the exact particle quad count written (strictly capped at [MAX_TOTAL_PARTICLES]).
         */
        fun buildParticleQuads(
            emitters: List<ParticleEmitterBatch>,
            timeSeconds: Float,
            cameraPos: Vec3,
            outPositions: FloatArray,
            outColorsRgba: ByteArray,
            matrixScratch: FloatArray = FloatArray(AmbientParticleSystem.MAX_AMBIENT_PARTICLES * 16),
            maxParticles: Int = MAX_TOTAL_PARTICLES
        ): Int {
            if (emitters.isEmpty()) return 0
            val cap = maxParticles.coerceIn(0, minOf(outPositions.size / 12, outColorsRgba.size / 16))
            if (cap == 0) return 0
            var written = 0

            for (emitter in emitters) {
                if (written >= cap) break
                val count = AmbientParticleSystem.evaluateParticles(emitter.data, timeSeconds, matrixScratch)
                val rgba = particleColorRgba(emitter.data.preset)
                val rB = (rgba[0].coerceIn(0f, 1f) * 255f).toInt().toByte()
                val gB = (rgba[1].coerceIn(0f, 1f) * 255f).toInt().toByte()
                val bB = (rgba[2].coerceIn(0f, 1f) * 255f).toInt().toByte()
                val aB = (rgba[3].coerceIn(0f, 1f) * 255f).toInt().toByte()
                val isRain = emitter.data.preset == AmbientParticlePreset.RAIN
                val isBird = emitter.data.preset == AmbientParticlePreset.BIRDS

                for (i in 0 until count) {
                    if (written >= cap) break
                    val m = i * 16
                    val px = matrixScratch[m + 12] + emitter.offsetWorld.x
                    val py = matrixScratch[m + 13] + emitter.offsetWorld.y
                    val pz = matrixScratch[m + 14] + emitter.offsetWorld.z
                    if (!px.isFinite() || !py.isFinite() || !pz.isFinite()) continue

                    // Column lengths recover TRS scale without allocating
                    val sx = sqrt(
                        matrixScratch[m + 0] * matrixScratch[m + 0] +
                            matrixScratch[m + 1] * matrixScratch[m + 1] +
                            matrixScratch[m + 2] * matrixScratch[m + 2]
                    ).coerceIn(0.01f, 0.8f)
                    val sy = sqrt(
                        matrixScratch[m + 4] * matrixScratch[m + 4] +
                            matrixScratch[m + 5] * matrixScratch[m + 5] +
                            matrixScratch[m + 6] * matrixScratch[m + 6]
                    ).coerceIn(0.01f, 1.2f)

                    // Horizontal billboard right axis facing the active camera
                    var rx = cameraPos.z - pz
                    var rz = -(cameraPos.x - px)
                    val rLen = sqrt(rx * rx + rz * rz)
                    if (rLen > 1e-4f) {
                        rx /= rLen
                        rz /= rLen
                    } else {
                        rx = 1f
                        rz = 0f
                    }

                    val halfW: Float
                    val halfH: Float
                    val skewX: Float
                    when {
                        isRain -> {
                            halfW = (sx * 0.85f).coerceIn(0.008f, 0.03f)
                            halfH = (sy * 0.65f).coerceIn(0.14f, 0.45f)
                            skewX = -halfH * 0.14f
                        }
                        isBird -> {
                            halfW = (sx * 1.15f).coerceIn(0.10f, 0.45f)
                            halfH = (sy * 0.42f).coerceIn(0.04f, 0.25f)
                            skewX = 0f
                        }
                        else -> {
                            val size = maxOf(sx, sy).coerceIn(0.025f, 0.16f)
                            halfW = size
                            halfH = size
                            skewX = 0f
                        }
                    }

                    val pBase = written * 12
                    val cBase = written * 16
                    // Bottom-left
                    outPositions[pBase + 0] = px - rx * halfW - skewX
                    outPositions[pBase + 1] = py - halfH
                    outPositions[pBase + 2] = pz - rz * halfW
                    // Bottom-right
                    outPositions[pBase + 3] = px + rx * halfW - skewX
                    outPositions[pBase + 4] = py - halfH
                    outPositions[pBase + 5] = pz + rz * halfW
                    // Top-right
                    outPositions[pBase + 6] = px + rx * halfW + skewX
                    outPositions[pBase + 7] = py + halfH
                    outPositions[pBase + 8] = pz + rz * halfW
                    // Top-left
                    outPositions[pBase + 9] = px - rx * halfW + skewX
                    outPositions[pBase + 10] = py + halfH
                    outPositions[pBase + 11] = pz - rz * halfW

                    for (v in 0 until 4) {
                        outColorsRgba[cBase + v * 4 + 0] = rB
                        outColorsRgba[cBase + v * 4 + 1] = gB
                        outColorsRgba[cBase + v * 4 + 2] = bB
                        outColorsRgba[cBase + v * 4 + 3] = aB
                    }
                    written++
                }
            }
            return written
        }
    }

    private var entity: Int = 0
    private var inScene: Boolean = false
    private var vertexBuffer: VertexBuffer? = null
    private var indexBuffer: IndexBuffer? = null
    private var materialInstance: MaterialInstance? = null

    private val positions = FloatArray(MAX_VERTS * 3)
    private val colorsRgba = ByteArray(MAX_VERTS * 4)
    private val matrixScratch = FloatArray(AmbientParticleSystem.MAX_AMBIENT_PARTICLES * 16)
    private var posDirectBuf: ByteBuffer? = null
    private var colDirectBuf: ByteBuffer? = null

    fun syncAndRender(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary,
        doc: SceneDocument,
        frame: Float,
        cameraPos: Vec3
    ) {
        val emitters = collectActiveParticleEmitters(doc, doc.skyConfig.greenScreenEnabled)
        if (emitters.isEmpty()) {
            hideFromScene(scene)
            return
        }
        val fps = doc.timeline.fps.coerceAtLeast(1).toFloat()
        val timeSeconds = frame / fps
        val quadCount = buildParticleQuads(
            emitters = emitters,
            timeSeconds = timeSeconds,
            cameraPos = cameraPos,
            outPositions = positions,
            outColorsRgba = colorsRgba,
            matrixScratch = matrixScratch,
            maxParticles = MAX_TOTAL_PARTICLES
        )
        if (quadCount <= 0) {
            hideFromScene(scene)
            return
        }

        if (!ensureGpuBuffers(engine, materialLibrary)) {
            hideFromScene(scene)
            return
        }

        val vb = vertexBuffer ?: return
        val ib = indexBuffer ?: return
        val pBuf = posDirectBuf ?: return
        val cBuf = colDirectBuf ?: return

        val vertCount = quadCount * VERTS_PER_QUAD
        val idxCount = quadCount * INDICES_PER_QUAD
        pBuf.clear()
        pBuf.asFloatBuffer().put(positions, 0, vertCount * 3)
        pBuf.position(0)
        pBuf.limit(vertCount * 3 * 4)
        vb.setBufferAt(engine, 0, pBuf)

        cBuf.clear()
        cBuf.put(colorsRgba, 0, vertCount * 4)
        cBuf.position(0)
        cBuf.limit(vertCount * 4)
        vb.setBufferAt(engine, 1, cBuf)

        val rm = engine.renderableManager
        val rmInst = rm.getInstance(entity)
        if (rmInst != 0) {
            rm.setGeometryAt(rmInst, 0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, idxCount)
            rm.setAxisAlignedBoundingBox(rmInst, Box(0f, 4f, 0f, 64f, 32f, 64f))
        }
        if (!inScene) {
            try {
                scene.addEntity(entity)
                inScene = true
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to attach particle entity: ${t.message}")
            }
        }
    }

    private fun ensureGpuBuffers(
        engine: Engine,
        materialLibrary: FilamentMaterialLibrary
    ): Boolean {
        if (entity != 0 && vertexBuffer != null && indexBuffer != null && materialInstance != null) {
            return true
        }
        return try {
            val matInst = materialLibrary.createOverlayMaterialInstance(
                FilamentShaderKind.OVERLAY_UNLIT_DEPTH,
                tintR = 1f, tintG = 1f, tintB = 1f, tintA = 1f
            ) ?: return false

            val vb = VertexBuffer.Builder()
                .vertexCount(MAX_VERTS)
                .bufferCount(2)
                .attribute(VertexBuffer.VertexAttribute.POSITION, 0, VertexBuffer.AttributeType.FLOAT3)
                .attribute(VertexBuffer.VertexAttribute.COLOR, 1, VertexBuffer.AttributeType.UBYTE4)
                .normalized(VertexBuffer.VertexAttribute.COLOR)
                .build(engine)

            val indices = IntArray(MAX_INDICES)
            for (q in 0 until MAX_TOTAL_PARTICLES) {
                val vbOff = q * VERTS_PER_QUAD
                val ibOff = q * INDICES_PER_QUAD
                indices[ibOff + 0] = vbOff + 0
                indices[ibOff + 1] = vbOff + 1
                indices[ibOff + 2] = vbOff + 2
                indices[ibOff + 3] = vbOff + 0
                indices[ibOff + 4] = vbOff + 2
                indices[ibOff + 5] = vbOff + 3
            }
            val iBuf = ByteBuffer.allocateDirect(indices.size * 4).order(ByteOrder.nativeOrder()).apply {
                asIntBuffer().put(indices)
                position(0)
            }
            val ib = IndexBuffer.Builder()
                .indexCount(MAX_INDICES)
                .bufferType(IndexBuffer.Builder.IndexType.UINT)
                .build(engine)
            ib.setBuffer(engine, iBuf)

            posDirectBuf = ByteBuffer.allocateDirect(MAX_VERTS * 3 * 4).order(ByteOrder.nativeOrder())
            colDirectBuf = ByteBuffer.allocateDirect(MAX_VERTS * 4).order(ByteOrder.nativeOrder())

            val ent = EntityManager.get().create()
            RenderableManager.Builder(1)
                .boundingBox(Box(0f, 4f, 0f, 64f, 32f, 64f))
                .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, 6)
                .material(0, matInst)
                .castShadows(false)
                .receiveShadows(false)
                .culling(false)
                .priority(5)
                .build(engine, ent)

            materialInstance = matInst
            vertexBuffer = vb
            indexBuffer = ib
            entity = ent
            inScene = false
            true
        } catch (t: Throwable) {
            Log.w(TAG, "FilamentParticleRenderer init warning: ${t.message}")
            false
        }
    }

    private fun hideFromScene(scene: Scene) {
        if (inScene && entity != 0) {
            try {
                scene.remove(entity)
            } catch (_: Throwable) {}
            inScene = false
        }
    }

    fun destroy(engine: Engine, scene: Scene, materialLibrary: FilamentMaterialLibrary?) {
        hideFromScene(scene)
        if (entity != 0) {
            try { engine.destroyEntity(entity) } catch (_: Throwable) {}
            try { EntityManager.get().destroy(entity) } catch (_: Throwable) {}
            entity = 0
        }
        vertexBuffer?.let {
            try { engine.destroyVertexBuffer(it) } catch (_: Throwable) {}
            vertexBuffer = null
        }
        indexBuffer?.let {
            try { engine.destroyIndexBuffer(it) } catch (_: Throwable) {}
            indexBuffer = null
        }
        materialInstance?.let { mi ->
            if (materialLibrary != null) {
                materialLibrary.releaseMaterialInstance(engine, mi)
            } else {
                try { engine.destroyMaterialInstance(mi) } catch (_: Throwable) {}
            }
            materialInstance = null
        }
        posDirectBuf = null
        colDirectBuf = null
    }
}
