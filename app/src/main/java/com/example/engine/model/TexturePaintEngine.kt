package com.example.engine.model

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class DirtyRect(
    val minX: Int,
    val minY: Int,
    val maxX: Int,
    val maxY: Int
) {
    val width: Int get() = (maxX - minX + 1).coerceAtLeast(1)
    val height: Int get() = (maxY - minY + 1).coerceAtLeast(1)
}

/**
 * Editable RGBA paint canvas attached to a 3D node with a lightweight protect-mask channel
 * and dirty-rect tracking for sub-millisecond OpenGL ES `glTexSubImage2D` live streaming.
 */
class PaintCanvasBuffer(
    val nodeId: String,
    val size: Int,
    val pixels: IntArray,
    val mask: ByteArray = ByteArray(size * size),
    @Volatile var version: Long = System.nanoTime(),
    @Volatile var dirtyRect: DirtyRect? = DirtyRect(0, 0, size - 1, size - 1),
    @Volatile var fullUploadRequired: Boolean = true
) {
    fun markDirty(x0: Int, y0: Int, x1: Int, y1: Int) {
        val cx0 = x0.coerceIn(0, size - 1)
        val cy0 = y0.coerceIn(0, size - 1)
        val cx1 = x1.coerceIn(cx0, size - 1)
        val cy1 = y1.coerceIn(cy0, size - 1)
        val cur = dirtyRect
        dirtyRect = if (cur == null) {
            DirtyRect(cx0, cy0, cx1, cy1)
        } else {
            DirtyRect(
                minX = min(cur.minX, cx0),
                minY = min(cur.minY, cy0),
                maxX = max(cur.maxX, cx1),
                maxY = max(cur.maxY, cy1)
            )
        }
        version = System.nanoTime()
    }

    fun consumeDirtyRect(): DirtyRect? {
        val r = dirtyRect
        dirtyRect = null
        fullUploadRequired = false
        return r
    }
}

data class PaintStrokeOutcome(
    val paintedPixels: Int,
    val usedAutoUv: Boolean,
    val updatedMesh: MeshData?,
    val canvasVersion: Long,
    val hitUv: Pair<Float, Float>
)

/**
 * Direct 3D Viewport Texture Painting Engine supporting 6 interactive brushes:
 * BRUSH, BLUR, SMEAR, CLONE, FILL, MASK + X-Symmetry, Mask Protection, 1-Tap Undo per stroke,
 * and app-private PNG persistence in `context.filesDir`.
 */
object TexturePaintEngine {

    private const val MAX_CANVASES = 16
    private const val MAX_UNDO_PER_NODE = 8

    private val canvases = ConcurrentHashMap<String, PaintCanvasBuffer>()
    private val undoStacks = ConcurrentHashMap<String, ArrayDeque<Pair<IntArray, ByteArray>>>()

    fun getCanvas(nodeId: String): PaintCanvasBuffer? = canvases[nodeId]

    fun clearAll() {
        canvases.clear()
        undoStacks.clear()
    }

    fun removeCanvas(nodeId: String) {
        canvases.remove(nodeId)
        undoStacks.remove(nodeId)
    }

    fun ensureCanvasForNode(
        node: SceneNode,
        requestedResolution: Int = 512
    ): Pair<PaintCanvasBuffer, MeshData?> {
        val existing = canvases[node.id]
        if (existing != null) {
            return existing to null
        }

        // Auto-UV if mesh lacks valid UVs
        var updatedMesh: MeshData? = null
        val mesh = node.mesh
        if (mesh != null && !NativeUvBakerBridge.hasValidUvs(mesh)) {
            val packed = NativeUvBakerBridge.autoUvUnwrapAndPack(
                mesh = mesh,
                resolution = requestedResolution.coerceIn(256, 1024),
                paddingPx = 6,
                preRotateDeg = 90
            )
            updatedMesh = packed.mesh
        }

        val size = if (requestedResolution >= 1024) 1024 else 512
        val loadedPixels = node.paintedTexturePath?.let { loadPngPixels(it, size) }
        val baseArgb = node.material.baseColor.toInt() or (0xFF shl 24)
        val pixels = loadedPixels ?: IntArray(size * size) { baseArgb }

        if (canvases.size >= MAX_CANVASES) {
            val oldest = canvases.keys.firstOrNull { it != node.id }
            if (oldest != null) {
                canvases.remove(oldest)
                undoStacks.remove(oldest)
            }
        }

        val buf = PaintCanvasBuffer(
            nodeId = node.id,
            size = size,
            pixels = pixels
        )
        canvases[node.id] = buf
        return buf to updatedMesh
    }

    fun beginStrokeUndoSnapshot(nodeId: String) {
        val buf = canvases[nodeId] ?: return
        val stack = undoStacks.getOrPut(nodeId) { ArrayDeque() }
        if (stack.size >= MAX_UNDO_PER_NODE) {
            stack.removeFirst()
        }
        stack.addLast(buf.pixels.copyOf() to buf.mask.copyOf())
    }

    fun undoLastStroke(nodeId: String): Boolean {
        val buf = canvases[nodeId] ?: return false
        val stack = undoStacks[nodeId] ?: return false
        if (stack.isEmpty()) return false
        val (prevPixels, prevMask) = stack.removeLast()
        if (prevPixels.size == buf.pixels.size && prevMask.size == buf.mask.size) {
            System.arraycopy(prevPixels, 0, buf.pixels, 0, prevPixels.size)
            System.arraycopy(prevMask, 0, buf.mask, 0, prevMask.size)
            buf.fullUploadRequired = true
            buf.markDirty(0, 0, buf.size - 1, buf.size - 1)
            return true
        }
        return false
    }

    fun clearMask(nodeId: String): Boolean {
        val buf = canvases[nodeId] ?: return false
        buf.mask.fill(0)
        buf.version = System.nanoTime()
        return true
    }

    fun maskCoverageCount(nodeId: String): Int {
        val buf = canvases[nodeId] ?: return 0
        var c = 0
        for (b in buf.mask) if ((b.toInt() and 0xFF) > 127) c++
        return c
    }

    /**
     * Paints a brush dab directly from a 3D mesh-local point (used by both live 3D raycast painting
     * and `dpy.paint_texture_3d`). Automatically projects the 3D point onto the nearest mesh triangle
     * barycentric `(u, v)` and applies optional X-Symmetry!
     */
    fun paintAtLocalPosition(
        node: SceneNode,
        localPos: Vec3,
        config: TexturePaintConfig,
        prevUv: Pair<Float, Float>? = null,
        pushUndo: Boolean = false
    ): PaintStrokeOutcome? {
        val (buf, autoUvMesh) = ensureCanvasForNode(node, config.resolution)
        val mesh = autoUvMesh ?: node.mesh ?: return null
        if (pushUndo) beginStrokeUndoSnapshot(node.id)

        val primaryHit = projectLocalPointToUv(mesh, localPos)
        val bounds = mesh.computeLocalBounds()
        val meshSpan = max(0.25f, (bounds.max - bounds.min).length())
        // Convert 3D brush radius into texel radius proportional to mesh size
        val uvRadius = (config.radius / meshSpan).coerceIn(0.008f, 0.45f)
        val radiusPx = max(2f, uvRadius * buf.size)

        var painted = applyBrushDab(
            buf = buf,
            mesh = mesh,
            centerU = primaryHit.u,
            centerV = primaryHit.v,
            hitTriIndex = primaryHit.triIndex,
            radiusPx = radiusPx,
            config = config,
            prevUv = prevUv
        )

        if (config.mirrorX && config.brush != TexturePaintBrush.FILL) {
            val mirroredPos = Vec3(-localPos.x, localPos.y, localPos.z)
            val mirrorHit = projectLocalPointToUv(mesh, mirroredPos)
            if (abs(mirrorHit.u - primaryHit.u) > 0.002f || abs(mirrorHit.v - primaryHit.v) > 0.002f) {
                val mirrorPrev = prevUv?.let { (pu, pv) -> (1f - pu).coerceIn(0f, 1f) to pv }
                painted += applyBrushDab(
                    buf = buf,
                    mesh = mesh,
                    centerU = mirrorHit.u,
                    centerV = mirrorHit.v,
                    hitTriIndex = mirrorHit.triIndex,
                    radiusPx = radiusPx,
                    config = config,
                    prevUv = mirrorPrev
                )
            }
        }

        return PaintStrokeOutcome(
            paintedPixels = painted,
            usedAutoUv = autoUvMesh != null,
            updatedMesh = autoUvMesh,
            canvasVersion = buf.version,
            hitUv = primaryHit.u to primaryHit.v
        )
    }

    /**
     * Direct UV dab overload when the viewport raycaster already computed the exact hit triangle and UV.
     */
    fun paintAtSurfaceHit(
        node: SceneNode,
        localPos: Vec3,
        hitTriIndex: Int,
        hitU: Float,
        hitV: Float,
        config: TexturePaintConfig,
        prevUv: Pair<Float, Float>? = null,
        pushUndo: Boolean = false
    ): PaintStrokeOutcome? {
        val (buf, autoUvMesh) = ensureCanvasForNode(node, config.resolution)
        val mesh = autoUvMesh ?: node.mesh ?: return null
        if (pushUndo) beginStrokeUndoSnapshot(node.id)

        val bounds = mesh.computeLocalBounds()
        val meshSpan = max(0.25f, (bounds.max - bounds.min).length())
        val uvRadius = (config.radius / meshSpan).coerceIn(0.008f, 0.45f)
        val radiusPx = max(2f, uvRadius * buf.size)

        val u = if (autoUvMesh != null) projectLocalPointToUv(mesh, localPos).u else hitU.coerceIn(0f, 1f)
        val v = if (autoUvMesh != null) projectLocalPointToUv(mesh, localPos).v else hitV.coerceIn(0f, 1f)
        val triIdx = if (autoUvMesh != null) projectLocalPointToUv(mesh, localPos).triIndex else hitTriIndex

        var painted = applyBrushDab(buf, mesh, u, v, triIdx, radiusPx, config, prevUv)

        if (config.mirrorX && config.brush != TexturePaintBrush.FILL) {
            val mirroredPos = Vec3(-localPos.x, localPos.y, localPos.z)
            val mHit = projectLocalPointToUv(mesh, mirroredPos)
            if (abs(mHit.u - u) > 0.002f || abs(mHit.v - v) > 0.002f) {
                painted += applyBrushDab(buf, mesh, mHit.u, mHit.v, mHit.triIndex, radiusPx, config, null)
            }
        }

        return PaintStrokeOutcome(
            paintedPixels = painted,
            usedAutoUv = autoUvMesh != null,
            updatedMesh = autoUvMesh,
            canvasVersion = buf.version,
            hitUv = u to v
        )
    }

    private fun applyBrushDab(
        buf: PaintCanvasBuffer,
        mesh: MeshData,
        centerU: Float,
        centerV: Float,
        hitTriIndex: Int,
        radiusPx: Float,
        config: TexturePaintConfig,
        prevUv: Pair<Float, Float>?
    ): Int {
        val size = buf.size
        val cx = (centerU.coerceIn(0f, 1f) * (size - 1))
        val cy = (centerV.coerceIn(0f, 1f) * (size - 1))
        val strength = config.strength.coerceIn(0.05f, 1f)
        val hardness = config.hardness.coerceIn(0.05f, 1f)

        val targetRgb = config.colorHex.toInt()
        val tr = (targetRgb ushr 16) and 0xFF
        val tg = (targetRgb ushr 8) and 0xFF
        val tb = targetRgb and 0xFF

        if (config.brush == TexturePaintBrush.FILL) {
            return applyUvIslandFill(buf, mesh, hitTriIndex, tr, tg, tb, strength)
        }

        val rInt = ceil(radiusPx).toInt().coerceAtLeast(1)
        val minX = (floor(cx).toInt() - rInt).coerceIn(0, size - 1)
        val maxX = (ceil(cx).toInt() + rInt).coerceIn(0, size - 1)
        val minY = (floor(cy).toInt() - rInt).coerceIn(0, size - 1)
        val maxY = (ceil(cy).toInt() + rInt).coerceIn(0, size - 1)

        // Snapshot patch for BLUR / SMEAR / CLONE so reading neighbors isn't contaminated mid-dab
        val needsSrcCopy = config.brush == TexturePaintBrush.BLUR ||
            config.brush == TexturePaintBrush.SMEAR ||
            config.brush == TexturePaintBrush.CLONE
        val srcPixels = if (needsSrcCopy) buf.pixels.copyOf() else buf.pixels

        val smearDx = if (prevUv != null) (centerU - prevUv.first) * (size - 1) else 0f
        val smearDy = if (prevUv != null) (centerV - prevUv.second) * (size - 1) else 0f
        val cloneOffX = ((config.cloneAnchorU - centerU) * (size - 1)).roundToInt()
        val cloneOffY = ((config.cloneAnchorV - centerV) * (size - 1)).roundToInt()

        var modified = 0
        for (py in minY..maxY) {
            val dy = py - cy
            for (px in minX..maxX) {
                val dx = px - cx
                val dist = sqrt(dx * dx + dy * dy)
                if (dist > radiusPx) continue
                val normD = dist / radiusPx
                val falloff = if (normD <= hardness) {
                    1f
                } else {
                    val t = ((normD - hardness) / max(1e-4f, 1f - hardness)).coerceIn(0f, 1f)
                    1f - t * t * (3f - 2f * t)
                }
                val alpha = (falloff * strength).coerceIn(0f, 1f)
                if (alpha <= 0.002f) continue

                val idx = py * size + px
                if (config.brush == TexturePaintBrush.MASK) {
                    val curM = buf.mask[idx].toInt() and 0xFF
                    val nextM = (curM + (alpha * 255f).roundToInt()).coerceIn(0, 255)
                    buf.mask[idx] = nextM.toByte()
                    // Subtle visual tint on masked pixels so user sees mask feedback cleanly
                    val orig = buf.pixels[idx]
                    val or = (orig ushr 16) and 0xFF
                    val og = (orig ushr 8) and 0xFF
                    val ob = orig and 0xFF
                    val tintA = alpha * 0.28f
                    buf.pixels[idx] = packArgb(
                        (or * (1f - tintA) + 45f * tintA).roundToInt(),
                        (og * (1f - tintA) + 40f * tintA).roundToInt(),
                        (ob * (1f - tintA) + 75f * tintA).roundToInt()
                    )
                    modified++
                    continue
                }

                // Respect mask protection channel for all paint brushes!
                val maskVal = (buf.mask[idx].toInt() and 0xFF) / 255f
                val effAlpha = alpha * (1f - maskVal)
                if (effAlpha <= 0.002f) continue

                val dst = buf.pixels[idx]
                val dr = (dst ushr 16) and 0xFF
                val dg = (dst ushr 8) and 0xFF
                val db = dst and 0xFF

                val (sr, sg, sb) = when (config.brush) {
                    TexturePaintBrush.BRUSH -> Triple(tr, tg, tb)
                    TexturePaintBrush.BLUR -> {
                        var sumR = 0; var sumG = 0; var sumB = 0; var cnt = 0
                        for (oy in -1..1) for (ox in -1..1) {
                            val sx = (px + ox).coerceIn(0, size - 1)
                            val sy = (py + oy).coerceIn(0, size - 1)
                            val sp = srcPixels[sy * size + sx]
                            sumR += (sp ushr 16) and 0xFF
                            sumG += (sp ushr 8) and 0xFF
                            sumB += sp and 0xFF
                            cnt++
                        }
                        Triple(sumR / cnt, sumG / cnt, sumB / cnt)
                    }
                    TexturePaintBrush.SMEAR -> {
                        val stepX = if (abs(smearDx) > 0.1f) smearDx.coerceIn(-radiusPx * 0.5f, radiusPx * 0.5f) else 2f
                        val stepY = if (abs(smearDy) > 0.1f) smearDy.coerceIn(-radiusPx * 0.5f, radiusPx * 0.5f) else 0f
                        val sx = (px - stepX).roundToInt().coerceIn(0, size - 1)
                        val sy = (py - stepY).roundToInt().coerceIn(0, size - 1)
                        val sp = srcPixels[sy * size + sx]
                        Triple((sp ushr 16) and 0xFF, (sp ushr 8) and 0xFF, sp and 0xFF)
                    }
                    TexturePaintBrush.CLONE -> {
                        val sx = (px + cloneOffX).coerceIn(0, size - 1)
                        val sy = (py + cloneOffY).coerceIn(0, size - 1)
                        val sp = srcPixels[sy * size + sx]
                        Triple((sp ushr 16) and 0xFF, (sp ushr 8) and 0xFF, sp and 0xFF)
                    }
                }

                val nr = (dr * (1f - effAlpha) + sr * effAlpha).roundToInt()
                val ng = (dg * (1f - effAlpha) + sg * effAlpha).roundToInt()
                val nb = (db * (1f - effAlpha) + sb * effAlpha).roundToInt()
                buf.pixels[idx] = packArgb(nr, ng, nb)
                modified++
            }
        }

        if (modified > 0) {
            buf.markDirty(minX, minY, maxX, maxY)
        }
        return modified
    }

    private fun applyUvIslandFill(
        buf: PaintCanvasBuffer,
        mesh: MeshData,
        hitTriIndex: Int,
        tr: Int,
        tg: Int,
        tb: Int,
        strength: Float
    ): Int {
        val size = buf.size
        val triCount = mesh.triangleCount
        val vCount = mesh.vertexCount
        if (triCount <= 0 || vCount < 3) return 0

        // Find UV-connected triangle island via BFS (fallback to entire mesh if single island)
        val islandTris = if (hitTriIndex in 0 until triCount) {
            collectUvIslandTriangles(mesh, hitTriIndex)
        } else {
            (0 until triCount).toList()
        }

        var modified = 0
        var dirtyMinX = size - 1; var dirtyMinY = size - 1
        var dirtyMaxX = 0; var dirtyMaxY = 0

        for (ti in islandTris) {
            val i0 = mesh.indices[ti * 3].coerceIn(0, vCount - 1)
            val i1 = mesh.indices[ti * 3 + 1].coerceIn(0, vCount - 1)
            val i2 = mesh.indices[ti * 3 + 2].coerceIn(0, vCount - 1)
            val u0 = mesh.uvs[i0 * 2] * (size - 1); val v0 = mesh.uvs[i0 * 2 + 1] * (size - 1)
            val u1 = mesh.uvs[i1 * 2] * (size - 1); val v1 = mesh.uvs[i1 * 2 + 1] * (size - 1)
            val u2 = mesh.uvs[i2 * 2] * (size - 1); val v2 = mesh.uvs[i2 * 2 + 1] * (size - 1)
            val denom = (v1 - v2) * (u0 - u2) + (u2 - u1) * (v0 - v2)
            if (abs(denom) < 1e-4f) continue
            val invD = 1f / denom

            val x0 = floor(min(u0, min(u1, u2))).toInt().coerceIn(0, size - 1)
            val x1 = ceil(max(u0, max(u1, u2))).toInt().coerceIn(0, size - 1)
            val y0 = floor(min(v0, min(v1, v2))).toInt().coerceIn(0, size - 1)
            val y1 = ceil(max(v0, max(v1, v2))).toInt().coerceIn(0, size - 1)

            for (py in y0..y1) {
                for (px in x0..x1) {
                    val w0 = ((v1 - v2) * (px - u2) + (u2 - u1) * (py - v2)) * invD
                    val w1 = ((v2 - v0) * (px - u2) + (u0 - u2) * (py - v2)) * invD
                    val w2 = 1f - w0 - w1
                    if (w0 < -0.02f || w1 < -0.02f || w2 < -0.02f) continue
                    val idx = py * size + px
                    val maskVal = (buf.mask[idx].toInt() and 0xFF) / 255f
                    val effA = strength * (1f - maskVal)
                    if (effA <= 0.002f) continue
                    val dst = buf.pixels[idx]
                    val dr = (dst ushr 16) and 0xFF
                    val dg = (dst ushr 8) and 0xFF
                    val db = dst and 0xFF
                    buf.pixels[idx] = packArgb(
                        (dr * (1f - effA) + tr * effA).roundToInt(),
                        (dg * (1f - effA) + tg * effA).roundToInt(),
                        (db * (1f - effA) + tb * effA).roundToInt()
                    )
                    modified++
                    if (px < dirtyMinX) dirtyMinX = px; if (px > dirtyMaxX) dirtyMaxX = px
                    if (py < dirtyMinY) dirtyMinY = py; if (py > dirtyMaxY) dirtyMaxY = py
                }
            }
        }

        if (modified > 0) {
            buf.markDirty(dirtyMinX, dirtyMinY, dirtyMaxX, dirtyMaxY)
        }
        return modified
    }

    private fun collectUvIslandTriangles(mesh: MeshData, seedTri: Int): List<Int> {
        val triCount = mesh.triangleCount
        val vCount = mesh.vertexCount
        val uvKeyToTris = HashMap<Long, MutableList<Int>>(vCount)
        for (t in 0 until triCount) {
            for (c in 0 until 3) {
                val vi = mesh.indices[t * 3 + c].coerceIn(0, vCount - 1)
                val qu = (mesh.uvs[vi * 2] * 1024f).roundToInt().toLong() and 0xFFFFL
                val qv = (mesh.uvs[vi * 2 + 1] * 1024f).roundToInt().toLong() and 0xFFFFL
                uvKeyToTris.getOrPut((qu shl 16) or qv) { mutableListOf() }.add(t)
            }
        }
        val visited = BooleanArray(triCount)
        val result = ArrayList<Int>()
        val queue = ArrayDeque<Int>()
        visited[seedTri] = true
        queue.addLast(seedTri)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            result.add(cur)
            for (c in 0 until 3) {
                val vi = mesh.indices[cur * 3 + c].coerceIn(0, vCount - 1)
                val qu = (mesh.uvs[vi * 2] * 1024f).roundToInt().toLong() and 0xFFFFL
                val qv = (mesh.uvs[vi * 2 + 1] * 1024f).roundToInt().toLong() and 0xFFFFL
                val nbs = uvKeyToTris[(qu shl 16) or qv] ?: continue
                for (nb in nbs) {
                    if (!visited[nb]) {
                        visited[nb] = true
                        queue.addLast(nb)
                    }
                }
            }
        }
        return result
    }

    private data class ProjectedUvHit(val triIndex: Int, val u: Float, val v: Float)

    private fun projectLocalPointToUv(mesh: MeshData, localPos: Vec3): ProjectedUvHit {
        val triCount = mesh.triangleCount
        val vCount = mesh.vertexCount
        if (triCount <= 0 || vCount < 3 || mesh.uvs.size < vCount * 2) {
            return ProjectedUvHit(0, 0.5f, 0.5f)
        }
        var bestDistSq = Float.POSITIVE_INFINITY
        var bestTri = 0
        var bestU = 0.5f
        var bestV = 0.5f

        for (t in 0 until triCount) {
            val i0 = mesh.indices[t * 3].coerceIn(0, vCount - 1)
            val i1 = mesh.indices[t * 3 + 1].coerceIn(0, vCount - 1)
            val i2 = mesh.indices[t * 3 + 2].coerceIn(0, vCount - 1)
            val a = Vec3(mesh.vertices[i0 * 3], mesh.vertices[i0 * 3 + 1], mesh.vertices[i0 * 3 + 2])
            val b = Vec3(mesh.vertices[i1 * 3], mesh.vertices[i1 * 3 + 1], mesh.vertices[i1 * 3 + 2])
            val c = Vec3(mesh.vertices[i2 * 3], mesh.vertices[i2 * 3 + 1], mesh.vertices[i2 * 3 + 2])
            val (w0, w1, w2, closest) = closestPointOnTriangleBary(localPos, a, b, c)
            val d = closest - localPos
            val distSq = d.x * d.x + d.y * d.y + d.z * d.z
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestTri = t
                bestU = (mesh.uvs[i0 * 2] * w0 + mesh.uvs[i1 * 2] * w1 + mesh.uvs[i2 * 2] * w2).coerceIn(0f, 1f)
                bestV = (mesh.uvs[i0 * 2 + 1] * w0 + mesh.uvs[i1 * 2 + 1] * w1 + mesh.uvs[i2 * 2 + 1] * w2).coerceIn(0f, 1f)
            }
        }
        return ProjectedUvHit(bestTri, bestU, bestV)
    }

    private data class TriBaryClosest(val w0: Float, val w1: Float, val w2: Float, val point: Vec3)

    private fun closestPointOnTriangleBary(p: Vec3, a: Vec3, b: Vec3, c: Vec3): TriBaryClosest {
        val ab = b - a
        val ac = c - a
        val ap = p - a
        val d1 = ab.dot(ap)
        val d2 = ac.dot(ap)
        if (d1 <= 0f && d2 <= 0f) return TriBaryClosest(1f, 0f, 0f, a)

        val bp = p - b
        val d3 = ab.dot(bp)
        val d4 = ac.dot(bp)
        if (d3 >= 0f && d4 <= d3) return TriBaryClosest(0f, 1f, 0f, b)

        val vc = d1 * d4 - d3 * d2
        if (vc <= 0f && d1 >= 0f && d3 <= 0f) {
            val v = d1 / max(1e-8f, d1 - d3)
            return TriBaryClosest(1f - v, v, 0f, a + ab * v)
        }

        val cp = p - c
        val d5 = ab.dot(cp)
        val d6 = ac.dot(cp)
        if (d6 >= 0f && d5 <= d6) return TriBaryClosest(0f, 0f, 1f, c)

        val vb = d5 * d2 - d1 * d6
        if (vb <= 0f && d2 >= 0f && d6 <= 0f) {
            val w = d2 / max(1e-8f, d2 - d6)
            return TriBaryClosest(1f - w, 0f, w, a + ac * w)
        }

        val va = d3 * d6 - d5 * d4
        if (va <= 0f && (d4 - d3) >= 0f && (d5 - d6) >= 0f) {
            val w = (d4 - d3) / max(1e-8f, (d4 - d3) + (d5 - d6))
            return TriBaryClosest(0f, 1f - w, w, b + (c - b) * w)
        }

        val denom = 1f / max(1e-8f, va + vb + vc)
        val v = vb * denom
        val w = vc * denom
        val u = (1f - v - w).coerceIn(0f, 1f)
        return TriBaryClosest(u, v, w, a * u + b * v + c * w)
    }

    /**
     * Persists a node's paint canvas to app-private `context.filesDir/paint_textures/` (zero storage permissions).
     */
    fun saveCanvasToPrivatePng(context: Context, nodeId: String): String? {
        val buf = canvases[nodeId] ?: return null
        return savePixelsToPrivatePng(context, "paint_textures", "paint_${nodeId.take(18)}.png", buf.pixels, buf.size)
    }

    fun savePixelsToPrivatePng(
        context: Context,
        subDir: String,
        fileName: String,
        pixels: IntArray,
        size: Int
    ): String? {
        return try {
            val dir = File(context.filesDir, subDir)
            if (!dir.exists()) dir.mkdirs()
            val outFile = File(dir, fileName)
            val bmp = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
            FileOutputStream(outFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            bmp.recycle()
            outFile.absolutePath
        } catch (_: Throwable) {
            null
        }
    }

    private fun loadPngPixels(path: String, targetSize: Int): IntArray? {
        return try {
            val file = File(path)
            if (!file.exists()) return null
            val raw = BitmapFactory.decodeFile(path) ?: return null
            val bmp = if (raw.width != targetSize || raw.height != targetSize) {
                Bitmap.createScaledBitmap(raw, targetSize, targetSize, true).also { raw.recycle() }
            } else {
                raw
            }
            val out = IntArray(targetSize * targetSize)
            bmp.getPixels(out, 0, targetSize, 0, 0, targetSize, targetSize)
            bmp.recycle()
            out
        } catch (_: Throwable) {
            null
        }
    }

    private fun packArgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
}
