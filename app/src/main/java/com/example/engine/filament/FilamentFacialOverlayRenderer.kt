package com.example.engine.filament

import android.util.Log
import com.example.engine.animation.EvaluatedNodeState
import com.example.engine.animation.EvaluatedScene
import com.example.engine.animation.FacialAnimationState
import com.example.engine.model.Math3D
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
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
import kotlin.math.abs

/**
 * Lightweight, zero-leak batched Facial Expression & 4-Band Lip-Sync Overlay Renderer
 * for Google Filament 1.82.0.
 *
 * Reads [EvaluatedNodeState.facialState] (blink, eye squint/wide, pupil lookX/lookY,
 * eyebrow raise/tilt, mouth open/width/smile) and renders clean stylized Pixar/anime facial
 * quads positioned just proud of each character's evaluated head anchor (`+Z` offset).
 * Runs in a single draw call using `OVERLAY_UNLIT_DEPTH` with zero shadow casting.
 */
class FilamentFacialOverlayRenderer {

    companion object {
        private const val TAG = "FilamentFacial"
        const val MAX_FACIAL_QUADS = 256
        private const val VERTS_PER_QUAD = 4
        private const val INDICES_PER_QUAD = 6
        private const val MAX_VERTS = MAX_FACIAL_QUADS * VERTS_PER_QUAD
        private const val MAX_INDICES = MAX_FACIAL_QUADS * INDICES_PER_QUAD

        /**
         * Returns `true` when [facial] is active and at least one expression/lip-sync channel
         * deviates from its neutral resting value.
         */
        fun hasActiveFacialFeature(facial: FacialAnimationState): Boolean {
            if (!facial.active) return false
            return facial.blinkAmount > 0.02f ||
                facial.mouthOpen > 0.02f ||
                abs(facial.mouthSmile) > 0.04f ||
                abs(facial.mouthWidth - 1f) > 0.04f ||
                abs(facial.browTilt) > 0.04f ||
                abs(facial.browRaise) > 0.04f ||
                abs(facial.eyeLookX) > 0.04f ||
                abs(facial.eyeLookY) > 0.04f ||
                facial.eyeSquint > 0.04f ||
                facial.eyeWide > 0.04f
        }

        /**
         * Resolves a character's evaluated head anchor `(headWorldMatrix, headHalfExtents)`.
         * Uses the evaluated skeleton head bone (`"head"`, `"neck_head"`, or highest bone)
         * when available so facial features track head turns & nods 1:1; otherwise falls back
         * cleanly to the upper-front bounds of `node.mesh`.
         */
        fun resolveHeadAnchorWorldMatrix(
            node: SceneNode,
            evalState: EvaluatedNodeState
        ): Pair<FloatArray, Vec3> {
            val skel = node.skeleton
            if (skel != null && skel.bones.isNotEmpty()) {
                val boneWorlds = skel.computeBoneWorldMatrices(evalState.boneRotations)
                val headBone = skel.bones.firstOrNull { b ->
                    val name = b.name.lowercase()
                    val id = b.id.lowercase()
                    name == "head" || id == "head" || name.contains("neck_head") || id.contains("neck_head")
                } ?: skel.bones.firstOrNull { b ->
                    b.name.lowercase().contains("head") || b.id.lowercase().contains("head")
                } ?: skel.bones.maxByOrNull { b ->
                    boneWorlds[b.id]?.get(13) ?: Float.NEGATIVE_INFINITY
                }

                val localBoneMat = headBone?.let { boneWorlds[it.id] }
                if (localBoneMat != null) {
                    val worldHead = Math3D.multiply(evalState.worldMatrix, localBoneMat)
                    val boneLen = (headBone.length).coerceIn(0.14f, 0.45f)
                    val half = Vec3(boneLen * 0.48f, boneLen * 0.56f, boneLen * 0.48f)
                    // Shift slightly upward from neck pivot toward face center along local +Y
                    val fx = worldHead[4] * (half.y * 0.55f)
                    val fy = worldHead[5] * (half.y * 0.55f)
                    val fz = worldHead[6] * (half.y * 0.55f)
                    worldHead[12] += fx
                    worldHead[13] += fy
                    worldHead[14] += fz
                    return worldHead to half
                }
            }

            // Fallback: upper-front face anchor from mesh local bounds
            val bounds = node.mesh?.computeLocalBounds()
            val halfH = if (bounds != null) ((bounds.max.y - bounds.min.y) * 0.5f).coerceAtLeast(0.25f) else 0.85f
            val halfW = if (bounds != null) ((bounds.max.x - bounds.min.x) * 0.5f).coerceAtLeast(0.18f) else 0.35f
            val halfD = if (bounds != null) ((bounds.max.z - bounds.min.z) * 0.5f).coerceAtLeast(0.14f) else 0.25f
            val cx = if (bounds != null) (bounds.min.x + bounds.max.x) * 0.5f else 0f
            val headY = if (bounds != null) bounds.max.y - halfH * 0.22f else 1.5f
            val cz = if (bounds != null) (bounds.min.z + bounds.max.z) * 0.5f else 0f

            val anchorLocal = Math3D.identity()
            anchorLocal[12] = cx
            anchorLocal[13] = headY
            anchorLocal[14] = cz
            val worldHead = Math3D.multiply(evalState.worldMatrix, anchorLocal)
            val headRadius = minOf(halfW * 0.55f, halfH * 0.24f, 0.24f).coerceAtLeast(0.10f)
            return worldHead to Vec3(headRadius, headRadius * 1.12f, minOf(halfD * 0.65f, headRadius * 1.05f))
        }

        /**
         * Emits stylized Pixar/anime facial overlay quads (left/right eyelids, pupils, eyebrows,
         * animated mouth opening + lip highlight) in world space from [headWorldMatrix].
         *
         * Returns the new total quad count (`<= maxQuads`).
         */
        fun buildFacialFeatureQuads(
            facial: FacialAnimationState,
            headWorldMatrix: FloatArray,
            headHalfExtents: Vec3,
            outPositions: FloatArray,
            outColorsRgba: ByteArray,
            startQuad: Int = 0,
            maxQuads: Int = MAX_FACIAL_QUADS
        ): Int {
            if (!hasActiveFacialFeature(facial)) return startQuad
            val cap = minOf(maxQuads, outPositions.size / 12, outColorsRgba.size / 16)
            var q = startQuad.coerceAtLeast(0)
            if (q >= cap) return q

            val hw = headHalfExtents.x.coerceIn(0.08f, 0.6f)
            val hh = headHalfExtents.y.coerceIn(0.08f, 0.7f)
            val frontZ = headHalfExtents.z.coerceIn(0.08f, 0.6f) + 0.014f

            fun emitQuad(
                cx: Float,
                cy: Float,
                halfW: Float,
                halfH: Float,
                zOffset: Float,
                tiltZ: Float,
                r: Float,
                g: Float,
                b: Float,
                a: Float
            ) {
                if (q >= cap) return
                val c = kotlin.math.cos(tiltZ)
                val s = kotlin.math.sin(tiltZ)
                val cornersX = floatArrayOf(-halfW, halfW, halfW, -halfW)
                val cornersY = floatArrayOf(-halfH, -halfH, halfH, halfH)
                val pBase = q * 12
                val cBase = q * 16
                val rB = (r.coerceIn(0f, 1f) * 255f).toInt().toByte()
                val gB = (g.coerceIn(0f, 1f) * 255f).toInt().toByte()
                val bB = (b.coerceIn(0f, 1f) * 255f).toInt().toByte()
                val aB = (a.coerceIn(0f, 1f) * 255f).toInt().toByte()

                for (i in 0 until 4) {
                    val lx = cx + cornersX[i] * c - cornersY[i] * s
                    val ly = cy + cornersX[i] * s + cornersY[i] * c
                    val lz = frontZ + zOffset
                    val wx = headWorldMatrix[0] * lx + headWorldMatrix[4] * ly + headWorldMatrix[8] * lz + headWorldMatrix[12]
                    val wy = headWorldMatrix[1] * lx + headWorldMatrix[5] * ly + headWorldMatrix[9] * lz + headWorldMatrix[13]
                    val wz = headWorldMatrix[2] * lx + headWorldMatrix[6] * ly + headWorldMatrix[10] * lz + headWorldMatrix[14]
                    if (!wx.isFinite() || !wy.isFinite() || !wz.isFinite()) return
                    outPositions[pBase + i * 3 + 0] = wx
                    outPositions[pBase + i * 3 + 1] = wy
                    outPositions[pBase + i * 3 + 2] = wz
                    outColorsRgba[cBase + i * 4 + 0] = rB
                    outColorsRgba[cBase + i * 4 + 1] = gB
                    outColorsRgba[cBase + i * 4 + 2] = bB
                    outColorsRgba[cBase + i * 4 + 3] = aB
                }
                q++
            }

            val eyeX = hw * 0.42f
            val eyeY = hh * 0.14f
            val eyeW = hw * 0.21f
            val eyeOpenBaseH = hh * 0.18f

            val blink = facial.blinkAmount.coerceIn(0f, 1f)
            val squint = facial.eyeSquint.coerceIn(0f, 1f)
            val wide = facial.eyeWide.coerceIn(0f, 1f)
            val closedFrac = maxOf(blink, squint * 0.65f).coerceIn(0f, 1f)
            val openScale = (1f - closedFrac + wide * 0.28f).coerceIn(0.12f, 1.35f)

            // 1. Left & Right Eyelids (skin/lash bars scaling with blinkAmount & eyeSquint)
            if (closedFrac > 0.04f || wide > 0.04f) {
                val lidHalfH = (eyeOpenBaseH * (0.22f + closedFrac * 0.85f)).coerceIn(0.008f, eyeOpenBaseH * 1.15f)
                val lidCenterY = eyeY + (1f - closedFrac) * eyeOpenBaseH * 0.65f
                emitQuad(-eyeX, lidCenterY, eyeW * 1.12f, lidHalfH, 0.006f, 0f, 0.18f, 0.13f, 0.12f, 0.96f)
                emitQuad(eyeX, lidCenterY, eyeW * 1.12f, lidHalfH, 0.006f, 0f, 0.18f, 0.13f, 0.12f, 0.96f)
            }

            // 2. Left & Right Pupils (shift with eyeLookX/Y; hide when blinkAmount > 0.85f)
            if (blink <= 0.85f) {
                val lookX = facial.eyeLookX.coerceIn(-1f, 1f) * eyeW * 0.38f
                val lookY = facial.eyeLookY.coerceIn(-1f, 1f) * eyeOpenBaseH * 0.30f
                val pupilW = eyeW * 0.44f
                val pupilH = eyeOpenBaseH * 0.56f * openScale.coerceIn(0.25f, 1.1f)
                emitQuad(-eyeX + lookX, eyeY + lookY, pupilW, pupilH, 0.003f, 0f, 0.08f, 0.09f, 0.14f, 0.98f)
                emitQuad(eyeX + lookX, eyeY + lookY, pupilW, pupilH, 0.003f, 0f, 0.08f, 0.09f, 0.14f, 0.98f)
            }

            // 3. Left & Right Eyebrows (raise/lower + tilt angle)
            val browRaise = facial.browRaise.coerceIn(-1f, 1f) * hh * 0.12f
            val browTiltRad = facial.browTilt.coerceIn(-1f, 1f) * 0.42f
            val browY = eyeY + eyeOpenBaseH * 1.48f + browRaise
            val browW = eyeW * 1.05f
            val browH = hh * 0.055f
            // Left brow: negative tilt (-1 angry) slants down toward nose (+X)
            emitQuad(-eyeX, browY, browW, browH, 0.008f, browTiltRad, 0.14f, 0.10f, 0.09f, 0.96f)
            // Right brow: mirrored tilt
            emitQuad(eyeX, browY, browW, browH, 0.008f, -browTiltRad, 0.14f, 0.10f, 0.09f, 0.96f)

            // 4. Animated Mouth (dark interior cavity + subtle lip highlight scaling with open/width/smile)
            val mouthOpen = facial.mouthOpen.coerceIn(0f, 1f)
            val mouthWidthScale = facial.mouthWidth.coerceIn(0.45f, 1.45f)
            val smile = facial.mouthSmile.coerceIn(-1f, 1f)
            val mouthY = -hh * 0.34f + smile * hh * 0.05f
            val mouthHalfW = hw * 0.34f * mouthWidthScale
            val mouthHalfH = (hh * (0.045f + mouthOpen * 0.22f)).coerceIn(0.010f, hh * 0.28f)
            val cornerTilt = smile * 0.16f

            // Dark mouth cavity / closed lip line
            emitQuad(0f, mouthY, mouthHalfW, mouthHalfH, 0.004f, 0f, 0.22f, 0.06f, 0.08f, 0.96f)
            // Subtle smile/frown lip highlight corners
            emitQuad(-mouthHalfW * 0.72f, mouthY + smile * hh * 0.035f, mouthHalfW * 0.32f, hh * 0.028f, 0.007f, -cornerTilt, 0.92f, 0.48f, 0.46f, 0.85f)
            emitQuad(mouthHalfW * 0.72f, mouthY + smile * hh * 0.035f, mouthHalfW * 0.32f, hh * 0.028f, 0.007f, cornerTilt, 0.92f, 0.48f, 0.46f, 0.85f)

            return q
        }
    }

    private var entity: Int = 0
    private var inScene: Boolean = false
    private var vertexBuffer: VertexBuffer? = null
    private var indexBuffer: IndexBuffer? = null
    private var materialInstance: MaterialInstance? = null

    private val positions = FloatArray(MAX_VERTS * 3)
    private val colorsRgba = ByteArray(MAX_VERTS * 4)
    private var posDirectBuf: ByteBuffer? = null
    private var colDirectBuf: ByteBuffer? = null

    fun syncAndRender(
        engine: Engine,
        scene: Scene,
        materialLibrary: FilamentMaterialLibrary,
        doc: SceneDocument,
        evaluated: EvaluatedScene
    ) {
        var quadCount = 0
        for (node in doc.nodes) {
            if (!node.visible || node.layerName in doc.hiddenLayers) continue
            if (node.nodeType != NodeType.CHARACTER && node.skeleton == null) continue
            val evalState = evaluated.nodeStates[node.id] ?: continue
            val facial = evalState.facialState
            if (!hasActiveFacialFeature(facial)) continue
            val (headMat, headHalf) = resolveHeadAnchorWorldMatrix(node, evalState)
            quadCount = buildFacialFeatureQuads(
                facial = facial,
                headWorldMatrix = headMat,
                headHalfExtents = headHalf,
                outPositions = positions,
                outColorsRgba = colorsRgba,
                startQuad = quadCount,
                maxQuads = MAX_FACIAL_QUADS
            )
            if (quadCount >= MAX_FACIAL_QUADS) break
        }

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
            rm.setAxisAlignedBoundingBox(rmInst, Box(0f, 1.5f, 0f, 32f, 16f, 32f))
        }
        if (!inScene) {
            try {
                scene.addEntity(entity)
                inScene = true
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to attach facial overlay entity: ${t.message}")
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
            for (q in 0 until MAX_FACIAL_QUADS) {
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
                .boundingBox(Box(0f, 1.5f, 0f, 32f, 16f, 32f))
                .geometry(0, RenderableManager.PrimitiveType.TRIANGLES, vb, ib, 0, 6)
                .material(0, matInst)
                .castShadows(false)
                .receiveShadows(false)
                .culling(false)
                .priority(6)
                .build(engine, ent)

            materialInstance = matInst
            vertexBuffer = vb
            indexBuffer = ib
            entity = ent
            inScene = false
            true
        } catch (t: Throwable) {
            Log.w(TAG, "FilamentFacialOverlayRenderer init warning: ${t.message}")
            false
        }
    }

    private fun hideFromScene(scene: Scene) {
        if (inScene && entity != 0) {
            try { scene.remove(entity) } catch (_: Throwable) {}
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
