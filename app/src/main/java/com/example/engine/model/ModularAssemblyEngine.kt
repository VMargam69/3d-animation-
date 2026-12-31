package com.example.engine.model

import java.util.Locale
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class AssemblyPartGap(
    val partName: String,
    val nearestNeighbor: String,
    val gapMeters: Float
)

data class AssemblyVerificationReport(
    val prefix: String,
    val partCount: Int,
    val totalWidth: Float,
    val totalHeight: Float,
    val totalDepth: Float,
    val floatingGaps: List<AssemblyPartGap>,
    val warnings: List<String>
) {
    val isClean: Boolean get() = partCount > 0 && floatingGaps.isEmpty() && warnings.isEmpty()

    fun formatLog(): String {
        val sb = StringBuilder()
        sb.append(
            String.format(
                Locale.US,
                "verify_assembly('%s'): %d parts | W=%.2fm H=%.2fm D=%.2fm | gaps=%d",
                prefix, partCount, totalWidth, totalHeight, totalDepth, floatingGaps.size
            )
        )
        if (floatingGaps.isNotEmpty()) {
            val topGaps = floatingGaps.take(4).joinToString("; ") { g ->
                String.format(Locale.US, "%s->%s (%.3fm)", g.partName, g.nearestNeighbor, g.gapMeters)
            }
            sb.append(" | Floating: ").append(topGaps)
        }
        if (warnings.isNotEmpty()) {
            sb.append(" | Warnings: ").append(warnings.take(3).joinToString("; "))
        }
        return sb.toString()
    }
}

/**
 * Clean-room offline 3D Modular Character & Prop Assembly Engine.
 * Provides lofted elliptical limbs, 2-point joint connectors (`add_limb_between`),
 * exact symmetry part mirroring (`mirror_part`), AABB inspection (`get_bounds`),
 * floating-gap assembly verification (`verify_assembly`), and exploded-view assembly animation.
 */
object ModularAssemblyEngine {

    private const val FLOATING_GAP_THRESHOLD_M = 0.08f

    data class LoftRing(val y: Float, val rx: Float, val rz: Float)

    fun parseRingsCsv(ringsCsv: String): List<LoftRing> {
        val out = ArrayList<LoftRing>()
        for (rawToken in ringsCsv.split(';')) {
            val t = rawToken.trim()
            if (t.isEmpty()) continue
            val parts = t.split(',').map { it.trim() }
            if (parts.size >= 2) {
                val y = parts[0].toFloatOrNull()?.takeIf { it.isFinite() } ?: continue
                val rx = (parts[1].toFloatOrNull()?.takeIf { it.isFinite() } ?: 0.1f).coerceIn(0.005f, 20f)
                val rz = (parts.getOrNull(2)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: rx).coerceIn(0.005f, 20f)
                out.add(LoftRing(y = y, rx = rx, rz = rz))
            }
        }
        if (out.size < 2) {
            return listOf(LoftRing(0f, 0.12f, 0.10f), LoftRing(0.5f, 0.08f, 0.07f))
        }
        return out
    }

    /**
     * Generates a closed smooth elliptical loft mesh from ring slices (`y,rx,rz;...`).
     */
    fun buildLoftLimbMesh(
        ringsCsv: String,
        segments: Int = 12,
        mirrorX: Boolean = false,
        smooth: Boolean = true
    ): MeshData {
        val rings = parseRingsCsv(ringsCsv)
        val seg = segments.coerceIn(6, 36)
        val ringCount = rings.size

        val verts = ArrayList<Float>()
        val uvs = ArrayList<Float>()
        val indices = ArrayList<Int>()

        val minY = rings.minOf { it.y }
        val maxY = rings.maxOf { it.y }
        val spanY = (maxY - minY).coerceAtLeast(0.001f)

        // Side rings
        for (rIdx in 0 until ringCount) {
            val ring = rings[rIdx]
            val vCoord = ((ring.y - minY) / spanY).coerceIn(0f, 1f)
            for (s in 0 until seg) {
                val theta = (s.toFloat() / seg.toFloat()) * (2.0 * PI)
                val x = (cos(theta) * ring.rx).toFloat()
                val z = (sin(theta) * ring.rz).toFloat()
                verts.add(x); verts.add(ring.y); verts.add(z)
                uvs.add(s.toFloat() / seg.toFloat()); uvs.add(vCoord)
            }
        }

        // Side quads -> triangles
        for (rIdx in 0 until ringCount - 1) {
            val row0 = rIdx * seg
            val row1 = (rIdx + 1) * seg
            for (s in 0 until seg) {
                val next = (s + 1) % seg
                val a = row0 + s
                val b = row0 + next
                val c = row1 + next
                val d = row1 + s
                indices.add(a); indices.add(d); indices.add(c)
                indices.add(a); indices.add(c); indices.add(b)
            }
        }

        // Bottom cap
        val botCenterIdx = verts.size / 3
        verts.add(0f); verts.add(rings.first().y); verts.add(0f)
        uvs.add(0.5f); uvs.add(0f)
        for (s in 0 until seg) {
            val next = (s + 1) % seg
            indices.add(botCenterIdx); indices.add(s); indices.add(next)
        }

        // Top cap
        val topRingStart = (ringCount - 1) * seg
        val topCenterIdx = verts.size / 3
        verts.add(0f); verts.add(rings.last().y); verts.add(0f)
        uvs.add(0.5f); uvs.add(1f)
        for (s in 0 until seg) {
            val next = (s + 1) % seg
            indices.add(topCenterIdx); indices.add(topRingStart + next); indices.add(topRingStart + s)
        }

        val vArr = verts.toFloatArray()
        val uvArr = uvs.toFloatArray()
        val iArr = indices.toIntArray()
        val nArr = recomputeUnitNormals(vArr, iArr, smooth = smooth)
        var mesh = MeshData(vertices = vArr, normals = nArr, uvs = uvArr, indices = iArr)
        if (mirrorX) {
            mesh = MeshModifiersEngine.applyMirror(mesh, ModifierAxis.X)
        }
        return mesh
    }

    /**
     * Connects two exact 3D points `(x1,y1,z1)` -> `(x2,y2,z2)` with a smooth tapered limb mesh.
     * Guards against zero-length vectors so geometry is guaranteed NaN-free.
     */
    fun buildLimbBetweenNode(
        name: String,
        p1: Vec3,
        p2: Vec3,
        r1: Float = 0.08f,
        r2: Float = 0.06f,
        colorHex: Long = 0xFFE0AC69L,
        segments: Int = 12
    ): SceneNode {
        val safeR1 = (if (r1.isFinite()) r1 else 0.08f).coerceIn(0.005f, 10f)
        val safeR2 = (if (r2.isFinite()) r2 else 0.06f).coerceIn(0.005f, 10f)
        val seg = segments.coerceIn(8, 32)

        val diff = p2 - p1
        val rawLen = diff.length()
        val safeMid: Vec3
        val dir: Vec3
        val halfLen: Float
        if (!rawLen.isFinite() || rawLen < 1e-4f) {
            safeMid = p1
            dir = Vec3(0f, 1f, 0f)
            halfLen = 0.05f
        } else {
            safeMid = Vec3((p1.x + p2.x) * 0.5f, (p1.y + p2.y) * 0.5f, (p1.z + p2.z) * 0.5f)
            dir = diff * (1f / rawLen)
            halfLen = rawLen * 0.5f
        }

        // Build clean right-handed orthonormal frame (u, v, dir): u x v = dir
        val ref = if (abs(dir.y) < 0.92f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
        val u = dir.cross(ref).normalized()
        val v = dir.cross(u).normalized()

        val localStart = dir * (-halfLen)
        val localEnd = dir * halfLen

        // Smooth capsule profile: 4 start-hemisphere rings + start equator + 3 shaft rings
        // + end equator + 4 end-hemisphere rings (13 rings + 2 hemisphere poles).
        val hemiAnglesRad = floatArrayOf(
            Math.toRadians(18.0).toFloat(),
            Math.toRadians(38.0).toFloat(),
            Math.toRadians(60.0).toFloat(),
            Math.toRadians(82.0).toFloat()
        )
        val totalMinAxial = -halfLen - safeR1
        val totalMaxAxial = halfLen + safeR2
        val totalSpan = (totalMaxAxial - totalMinAxial).coerceAtLeast(1e-4f)

        val ringAxials = ArrayList<Float>(13)
        val ringRadii = ArrayList<Float>(13)
        for (phi in hemiAnglesRad) {
            ringAxials.add(-halfLen - safeR1 * cos(phi))
            ringRadii.add(safeR1 * sin(phi))
        }
        ringAxials.add(-halfLen)
        ringRadii.add(safeR1)
        for (t in floatArrayOf(0.25f, 0.50f, 0.75f)) {
            ringAxials.add(-halfLen + (2f * halfLen) * t)
            ringRadii.add(safeR1 + (safeR2 - safeR1) * t)
        }
        ringAxials.add(halfLen)
        ringRadii.add(safeR2)
        for (idx in hemiAnglesRad.lastIndex downTo 0) {
            val phi = hemiAnglesRad[idx]
            ringAxials.add(halfLen + safeR2 * cos(phi))
            ringRadii.add(safeR2 * sin(phi))
        }

        val verts = ArrayList<Float>((ringAxials.size * seg + 2) * 3)
        val uvs = ArrayList<Float>((ringAxials.size * seg + 2) * 2)
        val indices = ArrayList<Int>(((ringAxials.size - 1) * seg * 2 + seg * 2) * 3)

        for (ri in ringAxials.indices) {
            val axial = ringAxials[ri]
            val rad = ringRadii[ri]
            val center = dir * axial
            val vCoord = ((axial - totalMinAxial) / totalSpan).coerceIn(0f, 1f)
            for (s in 0 until seg) {
                val theta = (s.toFloat() / seg.toFloat()) * (2.0 * PI)
                val ct = cos(theta).toFloat()
                val st = sin(theta).toFloat()
                val px = center.x + (u.x * ct + v.x * st) * rad
                val py = center.y + (u.y * ct + v.y * st) * rad
                val pz = center.z + (u.z * ct + v.z * st) * rad
                verts.add(px); verts.add(py); verts.add(pz)
                uvs.add(s.toFloat() / seg.toFloat()); uvs.add(vCoord)
            }
        }

        // CCW outward winding for right-handed (u, v, dir): e1 = c - a, e2 = d - a => outward
        for (ri in 0 until ringAxials.size - 1) {
            val row0 = ri * seg
            val row1 = (ri + 1) * seg
            for (s in 0 until seg) {
                val next = (s + 1) % seg
                val a = row0 + s
                val b = row0 + next
                val c = row1 + next
                val d = row1 + s
                indices.add(a); indices.add(c); indices.add(d)
                indices.add(a); indices.add(b); indices.add(c)
            }
        }

        // Start & end hemisphere poles (CCW outward winding)
        val startTipIdx = verts.size / 3
        val startTip = localStart - dir * safeR1
        verts.add(startTip.x); verts.add(startTip.y); verts.add(startTip.z)
        uvs.add(0.5f); uvs.add(0f)
        for (s in 0 until seg) {
            val next = (s + 1) % seg
            indices.add(startTipIdx); indices.add(next); indices.add(s)
        }

        val endRingStart = (ringAxials.size - 1) * seg
        val endTipIdx = verts.size / 3
        val endTip = localEnd + dir * safeR2
        verts.add(endTip.x); verts.add(endTip.y); verts.add(endTip.z)
        uvs.add(0.5f); uvs.add(1f)
        for (s in 0 until seg) {
            val next = (s + 1) % seg
            indices.add(endTipIdx); indices.add(endRingStart + s); indices.add(endRingStart + next)
        }

        val vArr = verts.toFloatArray()
        val iArr = indices.toIntArray()
        val nArr = recomputeUnitNormals(vArr, iArr, smooth = true)

        return SceneNode(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Limb" },
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = safeMid),
            mesh = MeshData(vertices = vArr, normals = nArr, uvs = uvs.toFloatArray(), indices = iArr),
            material = MaterialData(name = "${name.ifBlank { "Limb" }} Mat", baseColor = colorHex)
        )
    }

    /**
     * Duplicates and mirrors a 3D part across X, Y, or Z with reversed triangle winding
     * so outward unit normals remain strictly valid.
     */
    fun mirrorPartNode(source: SceneNode, newName: String, axisRaw: String = "X"): SceneNode {
        val axis = axisRaw.trim().uppercase(Locale.US)
        val sx = if (axis == "X") -1f else 1f
        val sy = if (axis == "Y") -1f else 1f
        val sz = if (axis == "Z") -1f else 1f

        val mirroredMesh = source.mesh?.let { m ->
            val v = m.vertices.copyOf()
            for (i in 0 until m.vertexCount) {
                v[i * 3] *= sx
                v[i * 3 + 1] *= sy
                v[i * 3 + 2] *= sz
            }
            val idx = m.indices.copyOf()
            // Flip winding order to keep outward faces positive after negative-determinant reflection
            for (t in idx.indices step 3) {
                if (t + 2 < idx.size) {
                    val tmp = idx[t + 1]
                    idx[t + 1] = idx[t + 2]
                    idx[t + 2] = tmp
                }
            }
            val norms = recomputeUnitNormals(v, idx, smooth = true)
            m.copy(
                vertices = v,
                normals = norms,
                indices = idx,
                version = System.nanoTime()
            )
        }

        val p = source.transform.position
        val r = source.transform.rotation
        val mirroredPos = Vec3(p.x * sx, p.y * sy, p.z * sz)
        val mirroredRot = when (axis) {
            "X" -> Vec3(r.x, -r.y, -r.z)
            "Y" -> Vec3(-r.x, r.y, -r.z)
            "Z" -> Vec3(-r.x, -r.y, r.z)
            else -> r
        }

        return source.copy(
            id = UUID.randomUUID().toString(),
            name = newName.ifBlank { "${source.name}_Mirror$axis" },
            transform = source.transform.copy(position = mirroredPos, rotation = mirroredRot),
            mesh = mirroredMesh
        )
    }

    /**
     * Checks an assembly of parts (matching [prefix], or all visible mesh nodes if blank)
     * for floating gaps (> 8 cm) and abnormal bounding dimensions.
     */
    fun verifyAssembly(nodes: List<SceneNode>, prefix: String = ""): AssemblyVerificationReport {
        val trimmed = prefix.trim()
        val parts = nodes.filter { n ->
            n.visible && n.nodeType == NodeType.MESH &&
                (trimmed.isEmpty() || n.name.startsWith(trimmed, ignoreCase = true))
        }
        if (parts.isEmpty()) {
            return AssemblyVerificationReport(
                prefix = trimmed,
                partCount = 0,
                totalWidth = 0f,
                totalHeight = 0f,
                totalDepth = 0f,
                floatingGaps = emptyList(),
                warnings = listOf("No visible mesh parts matched prefix '$trimmed'")
            )
        }

        val boundsList = parts.map { it to computeWorldBounds(it) }
        var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for ((_, b) in boundsList) {
            minX = min(minX, b.min.x); minY = min(minY, b.min.y); minZ = min(minZ, b.min.z)
            maxX = max(maxX, b.max.x); maxY = max(maxY, b.max.y); maxZ = max(maxZ, b.max.z)
        }

        val gaps = ArrayList<AssemblyPartGap>()
        val warnings = ArrayList<String>()
        if (boundsList.size >= 2) {
            for (i in boundsList.indices) {
                val (partA, bA) = boundsList[i]
                var nearestName = ""
                var nearestDist = Float.POSITIVE_INFINITY
                for (j in boundsList.indices) {
                    if (i == j) continue
                    val (partB, bB) = boundsList[j]
                    val d = aabbGapDistance(bA, bB)
                    if (d < nearestDist) {
                        nearestDist = d
                        nearestName = partB.name
                    }
                }
                if (nearestDist > FLOATING_GAP_THRESHOLD_M && nearestDist.isFinite()) {
                    gaps.add(AssemblyPartGap(partA.name, nearestName, nearestDist))
                }
            }
        }
        for ((part, b) in boundsList) {
            val maxDim = max(b.max.x - b.min.x, max(b.max.y - b.min.y, b.max.z - b.min.z))
            if (maxDim < 0.01f) {
                warnings.add("${part.name} is degenerate (<1cm)")
            }
        }

        return AssemblyVerificationReport(
            prefix = trimmed,
            partCount = parts.size,
            totalWidth = (maxX - minX).coerceAtLeast(0f),
            totalHeight = (maxY - minY).coerceAtLeast(0f),
            totalDepth = (maxZ - minZ).coerceAtLeast(0f),
            floatingGaps = gaps,
            warnings = warnings
        )
    }

    /**
     * Generates exploded-to-assembled POSITION keyframes for all parts matching [prefix].
     */
    fun buildAssemblyExplosionKeyframes(
        nodes: List<SceneNode>,
        prefix: String = "",
        startFrame: Int = 0,
        endFrame: Int = 90,
        explodeDist: Float = 2.5f
    ): List<Keyframe> {
        val trimmed = prefix.trim()
        val parts = nodes.filter { n ->
            n.nodeType == NodeType.MESH &&
                (trimmed.isEmpty() || n.name.startsWith(trimmed, ignoreCase = true))
        }
        if (parts.isEmpty()) return emptyList()

        val sFrame = startFrame.coerceAtLeast(0)
        val eFrame = endFrame.coerceAtLeast(sFrame + 2)
        val dist = explodeDist.coerceIn(0.1f, 25f)

        var cx = 0f; var cy = 0f; var cz = 0f
        for (p in parts) {
            cx += p.transform.position.x
            cy += p.transform.position.y
            cz += p.transform.position.z
        }
        val inv = 1f / parts.size.toFloat()
        val centroid = Vec3(cx * inv, cy * inv, cz * inv)

        val out = ArrayList<Keyframe>(parts.size * 2)
        for ((idx, part) in parts.withIndex()) {
            val restPos = part.transform.position
            val away = restPos - centroid
            val dir = if (away.length() > 0.02f) {
                away.normalized()
            } else {
                val angle = idx * 2.39996f
                Vec3(cos(angle), 0.35f, sin(angle)).normalized()
            }
            val explodedPos = restPos + dir * dist
            out.add(
                Keyframe(
                    targetNodeId = part.id,
                    frame = sFrame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = explodedPos,
                    interpolation = InterpolationType.EASE_IN_OUT,
                    easing = EasingCurve.OVERSHOOT
                )
            )
            out.add(
                Keyframe(
                    targetNodeId = part.id,
                    frame = eFrame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = restPos,
                    interpolation = InterpolationType.EASE_IN_OUT,
                    easing = EasingCurve.EASE_IN_OUT
                )
            )
        }
        return out
    }

    fun computeWorldBounds(node: SceneNode): Aabb3D {
        val pos = node.transform.position
        val sc = node.transform.scale
        val mesh = node.mesh
        if (mesh != null && mesh.vertexCount > 0) {
            val local = mesh.computeLocalBounds()
            val sx = abs(sc.x).coerceAtLeast(0.001f)
            val sy = abs(sc.y).coerceAtLeast(0.001f)
            val sz = abs(sc.z).coerceAtLeast(0.001f)
            return Aabb3D(
                min = Vec3(pos.x + local.min.x * sx, pos.y + local.min.y * sy, pos.z + local.min.z * sz),
                max = Vec3(pos.x + local.max.x * sx, pos.y + local.max.y * sy, pos.z + local.max.z * sz)
            )
        }
        return Aabb3D(pos - Vec3(0.25f, 0.25f, 0.25f), pos + Vec3(0.25f, 0.25f, 0.25f))
    }

    private fun aabbGapDistance(a: Aabb3D, b: Aabb3D): Float {
        val dx = max(0f, max(a.min.x - b.max.x, b.min.x - a.max.x))
        val dy = max(0f, max(a.min.y - b.max.y, b.min.y - a.max.y))
        val dz = max(0f, max(a.min.z - b.max.z, b.min.z - a.max.z))
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun recomputeUnitNormals(vertices: FloatArray, indices: IntArray, smooth: Boolean): FloatArray {
        val vc = vertices.size / 3
        val normals = FloatArray(vertices.size)
        for (t in indices.indices step 3) {
            if (t + 2 >= indices.size) break
            val i0 = indices[t]
            val i1 = indices[t + 1]
            val i2 = indices[t + 2]
            if (i0 !in 0 until vc || i1 !in 0 until vc || i2 !in 0 until vc) continue
            val ax = vertices[i0 * 3]; val ay = vertices[i0 * 3 + 1]; val az = vertices[i0 * 3 + 2]
            val bx = vertices[i1 * 3]; val by = vertices[i1 * 3 + 1]; val bz = vertices[i1 * 3 + 2]
            val cx = vertices[i2 * 3]; val cy = vertices[i2 * 3 + 1]; val cz = vertices[i2 * 3 + 2]
            val e1x = bx - ax; val e1y = by - ay; val e1z = bz - az
            val e2x = cx - ax; val e2y = cy - ay; val e2z = cz - az
            var nx = e1y * e2z - e1z * e2y
            var ny = e1z * e2x - e1x * e2z
            var nz = e1x * e2y - e1y * e2x
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                if (!smooth) {
                    nx /= len; ny /= len; nz /= len
                }
                normals[i0 * 3] += nx; normals[i0 * 3 + 1] += ny; normals[i0 * 3 + 2] += nz
                normals[i1 * 3] += nx; normals[i1 * 3 + 1] += ny; normals[i1 * 3 + 2] += nz
                normals[i2 * 3] += nx; normals[i2 * 3 + 1] += ny; normals[i2 * 3 + 2] += nz
            }
        }
        for (i in 0 until vc) {
            val nx = normals[i * 3]; val ny = normals[i * 3 + 1]; val nz = normals[i * 3 + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                normals[i * 3] = nx / len
                normals[i * 3 + 1] = ny / len
                normals[i * 3 + 2] = nz / len
            } else {
                normals[i * 3] = 0f; normals[i * 3 + 1] = 1f; normals[i * 3 + 2] = 0f
            }
        }
        return normals
    }
}
