package com.example.engine.model

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt

data class SubdivCreaseResult(
    val mesh: MeshData,
    val usedNative: Boolean,
    val inputTris: Int,
    val outputTris: Int,
    val creasedEdges: Int
)

/**
 * 2026 OpenSubdiv 3.8 / OpenUSD standard creased Catmull-Clark subdivision bridge.
 * Implements auto-quadification, TRI_SUB_SMOOTH (0.470), CREASE_CHAIKIN semi-sharp decay,
 * semantic region creasing, and exact mathematical limit-surface stencil projection.
 */
object NativeSubdivCreaseBridge {

    private const val DSUB_MAGIC = 0x44535542
    private const val MAX_OUTPUT_TRIS = 120_000
    private const val WELD_EPS = 1e-5f
    private const val INFINITE_SHARP = 100f
    private const val DEG_TO_RAD = (Math.PI / 180.0).toFloat()

    val isNativeAvailable: Boolean by lazy {
        try {
            System.loadLibrary("draftrig_native")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private external fun nativeSubdivCrease(
        vertices: FloatArray,
        uvs: FloatArray,
        indices: IntArray,
        levels: Int,
        crease: Float,
        angleDeg: Float,
        regionCode: Int,
        limitSurface: Boolean
    ): ByteArray?

    fun regionToCode(region: String): Int = when (region.trim().lowercase()) {
        "top" -> 1
        "bottom" -> 2
        "sides", "vertical", "side" -> 3
        "rim" -> 4
        else -> 0
    }

    fun subdivideWithCrease(
        mesh: MeshData,
        levels: Int = 2,
        crease: Float = 0.75f,
        angleDeg: Float = 35f,
        region: String = "",
        limitSurface: Boolean = true
    ): SubdivCreaseResult {
        val inTris = mesh.triangleCount
        if (mesh.vertexCount < 3 || inTris < 1) {
            return SubdivCreaseResult(
                mesh = mesh,
                usedNative = false,
                inputTris = inTris,
                outputTris = inTris,
                creasedEdges = 0
            )
        }

        val safeLevels = levels.coerceIn(1, 3)
        val safeCrease = crease.coerceIn(0f, 1f)
        val safeAngle = angleDeg.coerceIn(5f, 175f)
        val regionCode = regionToCode(region)

        if (isNativeAvailable) {
            val raw = try {
                nativeSubdivCrease(
                    vertices = mesh.vertices,
                    uvs = mesh.uvs,
                    indices = mesh.indices,
                    levels = safeLevels,
                    crease = safeCrease,
                    angleDeg = safeAngle,
                    regionCode = regionCode,
                    limitSurface = limitSurface
                )
            } catch (_: UnsatisfiedLinkError) {
                null
            } catch (_: RuntimeException) {
                null
            }
            if (raw != null) {
                val decoded = decodeDsub(raw)
                if (decoded != null) {
                    return SubdivCreaseResult(
                        mesh = decoded,
                        usedNative = true,
                        inputTris = inTris,
                        outputTris = decoded.triangleCount,
                        creasedEdges = countCreasedEdgesHint(mesh, safeLevels, safeCrease, safeAngle, regionCode)
                    )
                }
            }
        }

        return subdivideJvmFallback(mesh, safeLevels, safeCrease, safeAngle, regionCode, limitSurface)
    }

    private fun decodeDsub(bytes: ByteArray): MeshData? {
        if (bytes.size < 12) return null
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = bb.int
        if (magic != DSUB_MAGIC) return null
        val vCount = bb.int
        val tCount = bb.int
        if (vCount <= 0 || tCount <= 0) return null
        val expectedBytes = 12L + vCount.toLong() * 32L + tCount.toLong() * 12L
        if (bytes.size.toLong() != expectedBytes) return null

        val positions = FloatArray(vCount * 3) { bb.float }
        val normals = FloatArray(vCount * 3) { bb.float }
        val uvs = FloatArray(vCount * 2) { bb.float }
        val indices = IntArray(tCount * 3) { bb.int }
        return MeshData(
            vertices = positions,
            normals = normals,
            uvs = uvs,
            indices = indices
        )
    }

    private fun countCreasedEdgesHint(
        mesh: MeshData,
        levels: Int,
        crease: Float,
        angleDeg: Float,
        regionCode: Int
    ): Int {
        val poly = weldAndQuadify(mesh)
        if (poly.pos.isEmpty() || poly.faces.isEmpty()) return 0
        assignInitialSharpness(poly, levels, crease, angleDeg, regionCode)
        return poly.edgeSharpness.values.count { it > 0f && it < 99f } +
            poly.edgeSharpness.values.count { it >= 99f }
    }

    // ---- 1:1 Pure-Kotlin JVM Fallback ----

    private data class V3(var x: Float, var y: Float, var z: Float) {
        operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
        operator fun times(s: Float) = V3(x * s, y * s, z * s)
        fun dot(o: V3) = x * o.x + y * o.y + z * o.z
        fun cross(o: V3) = V3(
            y * o.z - z * o.y,
            z * o.x - x * o.z,
            x * o.y - y * o.x
        )
        fun lengthSq() = x * x + y * y + z * z
        fun normalized(fallback: V3 = V3(0f, 1f, 0f)): V3 {
            val lsq = lengthSq()
            if (lsq < 1e-24f || !lsq.isFinite()) return fallback
            val inv = 1f / sqrt(lsq)
            return V3(x * inv, y * inv, z * inv)
        }
    }

    private data class V2(var u: Float, var v: Float) {
        operator fun plus(o: V2) = V2(u + o.u, v + o.v)
        operator fun times(s: Float) = V2(u * s, v * s)
    }

    private data class CellKey(val x: Long, val y: Long, val z: Long)

    private data class EdgeRec(
        val a: Int,
        val b: Int,
        val f0: Int,
        var f1: Int = -1,
        val sharpness: Float = 0f
    )

    private class PolyMesh(
        val pos: MutableList<V3> = mutableListOf(),
        val uv: MutableList<V2> = mutableListOf(),
        val faces: MutableList<IntArray> = mutableListOf(),
        val edgeSharpness: MutableMap<Long, Float> = HashMap()
    )

    private fun edgeKey(a: Int, b: Int): Long {
        val lo = min(a, b).toLong() and 0xFFFFFFFFL
        val hi = max(a, b).toLong() and 0xFFFFFFFFL
        return (lo shl 32) or hi
    }

    private fun lerp(a: V3, b: V3, t: Float) = a * (1f - t) + b * t

    private fun computeFaceNormalUnit(pos: List<V3>, face: IntArray): V3 {
        var nx = 0f
        var ny = 0f
        var nz = 0f
        val m = face.size
        for (i in 0 until m) {
            val a = pos[face[i]]
            val b = pos[face[(i + 1) % m]]
            nx += (a.y - b.y) * (a.z + b.z)
            ny += (a.z - b.z) * (a.x + b.x)
            nz += (a.x - b.x) * (a.y + b.y)
        }
        return V3(nx, ny, nz).normalized()
    }

    private fun buildEdges(mesh: PolyMesh): List<EdgeRec> {
        val edges = ArrayList<EdgeRec>(mesh.faces.size * 2)
        val map = HashMap<Long, Int>(mesh.faces.size * 2)
        for (fi in mesh.faces.indices) {
            val f = mesh.faces[fi]
            val m = f.size
            for (j in 0 until m) {
                val u = f[j]
                val v = f[(j + 1) % m]
                if (u == v) continue
                val key = edgeKey(u, v)
                val existing = map[key]
                if (existing == null) {
                    val rec = EdgeRec(
                        a = min(u, v),
                        b = max(u, v),
                        f0 = fi,
                        f1 = -1,
                        sharpness = mesh.edgeSharpness[key] ?: 0f
                    )
                    map[key] = edges.size
                    edges.add(rec)
                } else if (edges[existing].f1 < 0) {
                    edges[existing].f1 = fi
                }
            }
        }
        return edges
    }

    private fun weldAndQuadify(mesh: MeshData): PolyMesh {
        val out = PolyMesh()
        val inV = mesh.vertexCount
        val inT = mesh.triangleCount
        val inUv = mesh.uvs.size / 2
        if (inV < 3 || inT < 1) return out

        val invEps = 1f / WELD_EPS
        val epsSq = WELD_EPS * WELD_EPS
        val grid = HashMap<CellKey, MutableList<Int>>(inV)
        val remap = IntArray(inV) { -1 }

        for (i in 0 until inV) {
            val p = V3(mesh.vertices[i * 3], mesh.vertices[i * 3 + 1], mesh.vertices[i * 3 + 2])
            if (!p.x.isFinite() || !p.y.isFinite() || !p.z.isFinite()) continue
            val t = if (i < inUv) V2(mesh.uvs[i * 2], mesh.uvs[i * 2 + 1]) else V2(0f, 0f)
            val bx = (p.x.toDouble() * invEps).roundToLong()
            val by = (p.y.toDouble() * invEps).roundToLong()
            val bz = (p.z.toDouble() * invEps).roundToLong()

            var found = -1
            for (dx in -1L..1L) {
                if (found >= 0) break
                for (dy in -1L..1L) {
                    if (found >= 0) break
                    for (dz in -1L..1L) {
                        val bucket = grid[CellKey(bx + dx, by + dy, bz + dz)] ?: continue
                        for (cand in bucket) {
                            if ((out.pos[cand] - p).lengthSq() <= epsSq) {
                                found = cand
                                break
                            }
                        }
                        if (found >= 0) break
                    }
                }
            }
            if (found >= 0) {
                remap[i] = found
            } else {
                val nid = out.pos.size
                out.pos.add(p)
                out.uv.add(t)
                grid.getOrPut(CellKey(bx, by, bz)) { mutableListOf() }.add(nid)
                remap[i] = nid
            }
        }

        class TriRec(val i0: Int, val i1: Int, val i2: Int, val normal: V3, var merged: Boolean = false) {
            fun edge(k: Int): Triple<Int, Int, Int> = when (k) {
                0 -> Triple(i0, i1, i2)
                1 -> Triple(i1, i2, i0)
                else -> Triple(i2, i0, i1)
            }
        }

        val tris = ArrayList<TriRec>(inT)
        val edgeToTris = HashMap<Long, MutableList<Int>>(inT * 2)
        for (ti in 0 until inT) {
            val r0 = mesh.indices[ti * 3]
            val r1 = mesh.indices[ti * 3 + 1]
            val r2 = mesh.indices[ti * 3 + 2]
            if (r0 !in 0 until inV || r1 !in 0 until inV || r2 !in 0 until inV) continue
            val a = remap[r0]
            val b = remap[r1]
            val c = remap[r2]
            if (a < 0 || b < 0 || c < 0 || a == b || b == c || c == a) continue
            val cr = (out.pos[b] - out.pos[a]).cross(out.pos[c] - out.pos[a])
            if (cr.lengthSq() < 1e-16f) continue
            val tid = tris.size
            tris.add(TriRec(a, b, c, cr.normalized()))
            edgeToTris.getOrPut(edgeKey(a, b)) { mutableListOf() }.add(tid)
            edgeToTris.getOrPut(edgeKey(b, c)) { mutableListOf() }.add(tid)
            edgeToTris.getOrPut(edgeKey(c, a)) { mutableListOf() }.add(tid)
        }

        fun isStrictlyConvex(q0: Int, q1: Int, q2: Int, q3: Int, refN: V3): Boolean {
            val q = intArrayOf(q0, q1, q2, q3)
            for (i in 0 until 4) {
                val pPrev = out.pos[q[i]]
                val pCurr = out.pos[q[(i + 1) % 4]]
                val pNext = out.pos[q[(i + 2) % 4]]
                if ((pCurr - pPrev).cross(pNext - pCurr).dot(refN) <= 1e-6f) return false
            }
            return true
        }

        for (ti in tris.indices) {
            val t = tris[ti]
            if (t.merged) continue
            var didMerge = false
            for (k in 0 until 3) {
                if (didMerge) break
                val (u, v, a) = t.edge(k)
                val pair = edgeToTris[edgeKey(u, v)] ?: continue
                if (pair.size != 2) continue
                val otherId = if (pair[0] == ti) pair[1] else pair[0]
                if (otherId <= ti) continue
                val o = tris[otherId]
                if (o.merged || t.normal.dot(o.normal) <= 0.999f) continue

                var b = -1
                for (ok in 0 until 3) {
                    val (ou, ov, oopp) = o.edge(ok)
                    if (ou == v && ov == u) {
                        b = oopp
                        break
                    }
                }
                if (b < 0 || b == a) continue
                val avgN = (t.normal + o.normal).normalized(t.normal)
                if (!isStrictlyConvex(a, u, b, v, avgN)) continue

                t.merged = true
                o.merged = true
                out.faces.add(intArrayOf(a, u, b, v))
                didMerge = true
            }
            if (!didMerge) {
                t.merged = true
                out.faces.add(intArrayOf(t.i0, t.i1, t.i2))
            }
        }
        return out
    }

    private fun assignInitialSharpness(
        mesh: PolyMesh,
        levels: Int,
        crease: Float,
        angleDeg: Float,
        regionCode: Int
    ) {
        mesh.edgeSharpness.clear()
        if (mesh.pos.isEmpty() || mesh.faces.isEmpty()) return

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in mesh.pos) {
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val spanY = max(1e-6f, maxY - minY)
        val baseS = if (crease >= 0.995f) INFINITE_SHARP else crease * levels.toFloat()

        val faceNormals = Array(mesh.faces.size) { fi -> computeFaceNormalUnit(mesh.pos, mesh.faces[fi]) }
        val edges = buildEdges(mesh)
        for (e in edges) {
            val key = edgeKey(e.a, e.b)
            if (e.f1 < 0) {
                mesh.edgeSharpness[key] = INFINITE_SHARP
                continue
            }
            if (baseS <= 0f) continue
            val n0 = faceNormals[e.f0]
            val n1 = faceNormals[e.f1]
            val d = n0.dot(n1).coerceIn(-1f, 1f)
            val dihedralDeg = acos(d) / DEG_TO_RAD
            val midY = 0.5f * (mesh.pos[e.a].y + mesh.pos[e.b].y)

            val shouldCrease = when (regionCode) {
                1 -> (n0.y > 0.65f || n1.y > 0.65f || midY >= minY + 0.88f * spanY) && dihedralDeg >= 20f
                2 -> (n0.y < -0.65f || n1.y < -0.65f || midY <= minY + 0.12f * spanY) && dihedralDeg >= 20f
                3 -> abs(n0.y) < 0.45f && abs(n1.y) < 0.45f && dihedralDeg >= 20f
                4 -> (abs(n0.y) > 0.65f && abs(n1.y) < 0.45f) || (abs(n1.y) > 0.65f && abs(n0.y) < 0.45f)
                else -> dihedralDeg >= angleDeg
            }
            if (shouldCrease) {
                mesh.edgeSharpness[key] = baseS
            }
        }
    }

    private fun subdivideOnce(input: PolyMesh): PolyMesh {
        val nv = input.pos.size
        val nf = input.faces.size
        val edges = buildEdges(input)
        val ne = edges.size
        val edgeIdxMap = HashMap<Long, Int>(ne)
        for (ei in 0 until ne) {
            edgeIdxMap[edgeKey(edges[ei].a, edges[ei].b)] = ei
        }

        val facePos = Array(nf) { V3(0f, 0f, 0f) }
        val faceUv = Array(nf) { V2(0f, 0f) }
        val vertFaces = Array(nv) { mutableListOf<Int>() }
        for (fi in 0 until nf) {
            val f = input.faces[fi]
            val invM = 1f / f.size.toFloat()
            var sx = 0f; var sy = 0f; var sz = 0f
            var su = 0f; var sv = 0f
            for (vi in f) {
                val p = input.pos[vi]; val uv = input.uv[vi]
                sx += p.x; sy += p.y; sz += p.z
                su += uv.u; sv += uv.v
                vertFaces[vi].add(fi)
            }
            facePos[fi] = V3(sx * invM, sy * invM, sz * invM)
            faceUv[fi] = V2(su * invM, sv * invM)
        }

        val edgePos = Array(ne) { V3(0f, 0f, 0f) }
        val edgeUv = Array(ne) { V2(0f, 0f) }
        val vertEdges = Array(nv) { mutableListOf<Int>() }
        for (ei in 0 until ne) {
            val e = edges[ei]
            vertEdges[e.a].add(ei)
            vertEdges[e.b].add(ei)
            val pa = input.pos[e.a]
            val pb = input.pos[e.b]
            val eSharp = (pa + pb) * 0.5f
            edgeUv[ei] = (input.uv[e.a] + input.uv[e.b]) * 0.5f

            if (e.f1 < 0) {
                edgePos[ei] = eSharp
                continue
            }
            val w0 = if (input.faces[e.f0].size == 3) 0.470f else 0.25f
            val w1 = if (input.faces[e.f1].size == 3) 0.470f else 0.25f
            val wFace = 0.5f * (w0 + w1)
            val wVert = 0.5f - wFace
            val eSmooth = (pa + pb) * wVert + (facePos[e.f0] + facePos[e.f1]) * wFace
            val s = e.sharpness
            edgePos[ei] = when {
                s >= 1f -> eSharp
                s <= 0f -> eSmooth
                else -> lerp(eSmooth, eSharp, s)
            }
        }

        val newVertPos = Array(nv) { V3(0f, 0f, 0f) }
        val vertSharpCount = IntArray(nv)
        val vertOtherE0 = IntArray(nv) { -1 }
        val vertOtherE1 = IntArray(nv) { -1 }
        for (vi in 0 until nv) {
            val p = input.pos[vi]
            val incE = vertEdges[vi]
            val incF = vertFaces[vi]
            val n = incE.size

            val vSmooth = if (n >= 3 && incF.isNotEmpty()) {
                var qx = 0f; var qy = 0f; var qz = 0f
                for (fi in incF) {
                    val fp = facePos[fi]; qx += fp.x; qy += fp.y; qz += fp.z
                }
                val invF = 1f / incF.size.toFloat()
                val q = V3(qx * invF, qy * invF, qz * invF)

                var rx = 0f; var ry = 0f; var rz = 0f
                for (ei in incE) {
                    val e = edges[ei]
                    val nb = input.pos[if (e.a == vi) e.b else e.a]
                    rx += 0.5f * (p.x + nb.x)
                    ry += 0.5f * (p.y + nb.y)
                    rz += 0.5f * (p.z + nb.z)
                }
                val invN = 1f / n.toFloat()
                val r = V3(rx * invN, ry * invN, rz * invN)
                (q + r * 2f + p * (n - 3).toFloat()) * invN
            } else p

            var k = 0
            var sSum = 0f
            var sn0 = p
            var sn1 = p
            for (ei in incE) {
                val e = edges[ei]
                if (e.sharpness > 0f) {
                    val nb = input.pos[if (e.a == vi) e.b else e.a]
                    if (k == 0) {
                        sn0 = nb
                        vertOtherE0[vi] = ei
                    } else if (k == 1) {
                        sn1 = nb
                        vertOtherE1[vi] = ei
                    }
                    sSum += e.sharpness
                    k++
                }
            }
            vertSharpCount[vi] = k
            newVertPos[vi] = when {
                k < 2 -> vSmooth
                k == 2 -> lerp(vSmooth, (sn0 + p * 6f + sn1) * 0.125f, (sSum * 0.5f).coerceIn(0f, 1f))
                else -> lerp(vSmooth, p, (sSum / k.toFloat()).coerceIn(0f, 1f))
            }
        }

        val out = PolyMesh()
        for (vi in 0 until nv) {
            out.pos.add(newVertPos[vi])
            out.uv.add(input.uv[vi])
        }
        val edgeBase = nv
        for (ei in 0 until ne) {
            out.pos.add(edgePos[ei])
            out.uv.add(edgeUv[ei])
        }
        val faceBase = nv + ne
        for (fi in 0 until nf) {
            out.pos.add(facePos[fi])
            out.uv.add(faceUv[fi])
        }

        fun childSharpness(parentEi: Int, vEnd: Int): Float {
            val se = edges[parentEi].sharpness
            if (se <= 0f) return 0f
            if (se >= 99f) return INFINITE_SHARP
            if (vertSharpCount[vEnd] == 2) {
                val otherEi = if (vertOtherE0[vEnd] == parentEi) vertOtherE1[vEnd] else vertOtherE0[vEnd]
                if (otherEi >= 0) {
                    var sOther = edges[otherEi].sharpness
                    if (sOther >= 99f) sOther = se
                    return max(0f, (3f * se + sOther) * 0.25f - 1f)
                }
            }
            return max(0f, se - 1f)
        }

        for (ei in 0 until ne) {
            val e = edges[ei]
            if (e.sharpness <= 0f) continue
            val ev = edgeBase + ei
            val sa = childSharpness(ei, e.a)
            val sb = childSharpness(ei, e.b)
            if (sa > 0f) out.edgeSharpness[edgeKey(e.a, ev)] = sa
            if (sb > 0f) out.edgeSharpness[edgeKey(e.b, ev)] = sb
        }

        for (fi in 0 until nf) {
            val f = input.faces[fi]
            val m = f.size
            val fv = faceBase + fi
            for (j in 0 until m) {
                val vj = f[j]
                val vNext = f[(j + 1) % m]
                val vPrev = f[(j + m - 1) % m]
                val eNext = edgeBase + (edgeIdxMap[edgeKey(vj, vNext)] ?: continue)
                val ePrev = edgeBase + (edgeIdxMap[edgeKey(vPrev, vj)] ?: continue)
                out.faces.add(intArrayOf(vj, eNext, fv, ePrev))
            }
        }
        return out
    }

    private fun projectToLimitSurface(mesh: PolyMesh) {
        val nv = mesh.pos.size
        if (nv == 0 || mesh.faces.isEmpty()) return
        val edges = buildEdges(mesh)
        val vertEdges = Array(nv) { mutableListOf<Int>() }
        for (ei in edges.indices) {
            vertEdges[edges[ei].a].add(ei)
            vertEdges[edges[ei].b].add(ei)
        }
        val vertFaces = Array(nv) { mutableListOf<Int>() }
        for (fi in mesh.faces.indices) {
            for (vi in mesh.faces[fi]) vertFaces[vi].add(fi)
        }

        val projected = Array(nv) { mesh.pos[it] }
        for (vi in 0 until nv) {
            val incE = vertEdges[vi]
            val incF = vertFaces[vi]
            val n = incE.size
            if (n < 3) continue

            var kRem = 0
            var sharpA = mesh.pos[vi]
            var sharpB = mesh.pos[vi]
            for (ei in incE) {
                val e = edges[ei]
                if (e.f1 < 0 || e.sharpness > 0f) {
                    val nb = mesh.pos[if (e.a == vi) e.b else e.a]
                    if (kRem == 0) sharpA = nb
                    else if (kRem == 1) sharpB = nb
                    kRem++
                }
            }

            if (kRem >= 3) {
                projected[vi] = mesh.pos[vi]
            } else if (kRem == 2) {
                projected[vi] = (sharpA + mesh.pos[vi] * 4f + sharpB) * (1f / 6f)
            } else {
                var sumE = V3(0f, 0f, 0f)
                for (ei in incE) {
                    val e = edges[ei]
                    sumE = sumE + mesh.pos[if (e.a == vi) e.b else e.a]
                }
                var sumD = V3(0f, 0f, 0f)
                var allQuads = incF.size == n
                if (allQuads) {
                    for (fi in incF) {
                        val f = mesh.faces[fi]
                        if (f.size != 4) { allQuads = false; break }
                        val idx = f.indexOf(vi)
                        if (idx < 0) { allQuads = false; break }
                        sumD = sumD + mesh.pos[f[(idx + 2) % 4]]
                    }
                }
                if (allQuads) {
                    val nfF = n.toFloat()
                    val denom = nfF * (nfF + 5f)
                    projected[vi] = (mesh.pos[vi] * (nfF * nfF) + sumE * 4f + sumD) * (1f / denom)
                }
            }
        }
        for (vi in 0 until nv) mesh.pos[vi] = projected[vi]
    }

    private fun packTriangulatedMesh(mesh: PolyMesh): MeshData {
        val tris = ArrayList<IntArray>(mesh.faces.size * 2)
        val triWN = ArrayList<V3>(mesh.faces.size * 2)
        val triUN = ArrayList<V3>(mesh.faces.size * 2)
        val triPoly = ArrayList<Int>(mesh.faces.size * 2)

        for (fi in mesh.faces.indices) {
            val f = mesh.faces[fi]
            if (f.size < 3) continue
            for (j in 1 until f.size - 1) {
                val a = f[0]; val b = f[j]; val c = f[j + 1]
                val wn = (mesh.pos[b] - mesh.pos[a]).cross(mesh.pos[c] - mesh.pos[a])
                tris.add(intArrayOf(a, b, c))
                triWN.add(wn)
                triUN.add(wn.normalized())
                triPoly.add(fi)
            }
        }

        val cosSplit = cos(40f * DEG_TO_RAD)
        val nv = mesh.pos.size
        val vertTris = Array(nv) { mutableListOf<Int>() }
        for (ti in tris.indices) {
            val t = tris[ti]
            vertTris[t[0]].add(ti)
            vertTris[t[1]].add(ti)
            vertTris[t[2]].add(ti)
        }

        val sharpMap = HashMap<Long, Float>(mesh.edgeSharpness.size)
        sharpMap.putAll(mesh.edgeSharpness)

        val outPos = mutableListOf<V3>()
        val outNrm = mutableListOf<V3>()
        val outUv = mutableListOf<V2>()
        val outIdx = IntArray(tris.size * 3)

        for (vi in 0 until nv) {
            val inc = vertTris[vi]
            if (inc.isEmpty()) continue
            val groupIdx = mutableListOf<Int>()
            val groupN = mutableListOf<V3>()
            for (ci in inc.indices) {
                val ti = inc[ci]
                val refN = triUN[ti]
                val tri = tris[ti]
                var hasSharpEdge = false
                for (u in tri) {
                    if (u != vi && (sharpMap[edgeKey(vi, u)] ?: 0f) > 0.5f) {
                        hasSharpEdge = true
                        break
                    }
                }
                var acc = triWN[ti]
                for (cj in inc.indices) {
                    if (ci == cj) continue
                    val tj = inc[cj]
                    val samePoly = triPoly[ti] == triPoly[tj]
                    if (samePoly || !hasSharpEdge || refN.dot(triUN[tj]) >= cosSplit) {
                        acc = acc + triWN[tj]
                    }
                }
                val cn = acc.normalized(refN)
                var chosen = -1
                for (gi in groupIdx.indices) {
                    if (groupN[gi].dot(cn) > 0.9998f) {
                        chosen = groupIdx[gi]
                        break
                    }
                }
                if (chosen < 0) {
                    chosen = outPos.size
                    outPos.add(mesh.pos[vi])
                    outNrm.add(cn)
                    outUv.add(mesh.uv[vi])
                    groupIdx.add(chosen)
                    groupN.add(cn)
                }
                for (k in 0 until 3) {
                    if (tri[k] == vi) outIdx[ti * 3 + k] = chosen
                }
            }
        }

        val vCount = outPos.size
        val vertsArr = FloatArray(vCount * 3)
        val nrmsArr = FloatArray(vCount * 3)
        val uvsArr = FloatArray(vCount * 2)
        for (i in 0 until vCount) {
            val p = outPos[i]; val n = outNrm[i]; val u = outUv[i]
            vertsArr[i * 3] = p.x; vertsArr[i * 3 + 1] = p.y; vertsArr[i * 3 + 2] = p.z
            nrmsArr[i * 3] = n.x; nrmsArr[i * 3 + 1] = n.y; nrmsArr[i * 3 + 2] = n.z
            uvsArr[i * 2] = u.u; uvsArr[i * 2 + 1] = u.v
        }
        return MeshData(
            vertices = vertsArr,
            normals = nrmsArr,
            uvs = uvsArr,
            indices = outIdx
        )
    }

    private fun subdivideJvmFallback(
        mesh: MeshData,
        levels: Int,
        crease: Float,
        angleDeg: Float,
        regionCode: Int,
        limitSurface: Boolean
    ): SubdivCreaseResult {
        var poly = weldAndQuadify(mesh)
        if (poly.pos.isEmpty() || poly.faces.isEmpty()) {
            return SubdivCreaseResult(mesh, false, mesh.triangleCount, mesh.triangleCount, 0)
        }
        assignInitialSharpness(poly, levels, crease, angleDeg, regionCode)
        val initialCreased = poly.edgeSharpness.size

        for (lv in 0 until levels) {
            var projectedTris = 0L
            for (f in poly.faces) projectedTris += f.size.toLong() * 2L
            if (projectedTris > MAX_OUTPUT_TRIS) break
            poly = subdivideOnce(poly)
        }
        if (limitSurface) {
            projectToLimitSurface(poly)
        }

        val outMesh = packTriangulatedMesh(poly)
        return SubdivCreaseResult(
            mesh = outMesh,
            usedNative = false,
            inputTris = mesh.triangleCount,
            outputTris = outMesh.triangleCount,
            creasedEdges = initialCreased
        )
    }
}
