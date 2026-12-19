package com.example.engine.model

import androidx.compose.runtime.Immutable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Immutable
data class CharacterBuildSpec(
    val name: String,
    val category: CharacterCategory = CharacterCategory.CUSTOM,
    val costume: CostumePreset = CostumePreset.ORIGINAL_HERO,
    val bodyType: CharacterArchetype = CharacterArchetype.HUMANOID,
    val heightScale: Float = 1.0f,
    val headScale: Float = 1.0f,
    val torsoWidth: Float = 1.0f,
    val limbThickness: Float = 1.0f,
    val primaryColor: Long = costume.primaryColor,
    val secondaryColor: Long = costume.secondaryColor,
    val accessory: AccessoryKind = costume.accessory,
    val roughness: Float = 0.84f,
    val metallic: Float = 0.0f,
    val styleId: String? = null,
    val skinColorOverride: Long? = null
)

enum class CharacterArchetype {
    HUMANOID,
    BIRD,
    QUADRUPED,
    VEHICLE,
    FLOATING_SPIRIT,
    PROP_SHRINE
}

object PrimitiveMeshFactory {

    fun createPrimitive(kind: PrimitiveKind): MeshData = when (kind) {
        PrimitiveKind.CUBE -> createCube(1.0f)
        PrimitiveKind.SPHERE -> createUvSphere(0.65f, 16, 12)
        PrimitiveKind.UV_SPHERE -> createUvSphere(0.65f, 24, 18)
        PrimitiveKind.CYLINDER -> createCylinder(0.5f, 0.5f, 1.4f, 20)
        PrimitiveKind.CONE -> createCylinder(0.02f, 0.65f, 1.4f, 20)
        PrimitiveKind.PYRAMID -> createPyramid(1.1f, 1.35f)
        PrimitiveKind.PLANE -> createPlane(3.0f, 3.0f, 4)
        PrimitiveKind.TORUS -> createTorus(0.65f, 0.22f, 24, 14)
        PrimitiveKind.CAPSULE -> createCapsule(0.35f, 0.9f, 16)
        PrimitiveKind.CIRCLE -> createCircle(0.75f, 24)
        PrimitiveKind.CUSTOM -> createCube(1.0f)
    }

    fun createPyramid(baseSize: Float = 1.1f, height: Float = 1.35f): MeshData {
        val h = baseSize * 0.5f
        val hy = height * 0.5f
        val apex = Vec3(0f, hy, 0f)
        val fl = Vec3(-h, -hy, h)
        val fr = Vec3(h, -hy, h)
        val br = Vec3(h, -hy, -h)
        val bl = Vec3(-h, -hy, -h)

        val vList = ArrayList<Float>()
        val nList = ArrayList<Float>()
        val uvList = ArrayList<Float>()
        val iList = ArrayList<Int>()

        fun addTri(a: Vec3, b: Vec3, c: Vec3, ua: Pair<Float, Float>, ub: Pair<Float, Float>, uc: Pair<Float, Float>) {
            val base = vList.size / 3
            val n = (b - a).cross(c - a).normalized()
            for ((p, uv) in listOf(a to ua, b to ub, c to uc)) {
                vList.add(p.x); vList.add(p.y); vList.add(p.z)
                nList.add(n.x); nList.add(n.y); nList.add(n.z)
                uvList.add(uv.first); uvList.add(uv.second)
            }
            iList.add(base); iList.add(base + 1); iList.add(base + 2)
        }

        // 4 sloped faces
        addTri(fl, fr, apex, 0f to 1f, 1f to 1f, 0.5f to 0f)
        addTri(fr, br, apex, 0f to 1f, 1f to 1f, 0.5f to 0f)
        addTri(br, bl, apex, 0f to 1f, 1f to 1f, 0.5f to 0f)
        addTri(bl, fl, apex, 0f to 1f, 1f to 1f, 0.5f to 0f)
        // Base quad (2 triangles facing -Y)
        addTri(bl, br, fr, 0f to 0f, 1f to 0f, 1f to 1f)
        addTri(bl, fr, fl, 0f to 0f, 1f to 1f, 0f to 1f)

        return MeshData(
            vertices = vList.toFloatArray(),
            normals = nList.toFloatArray(),
            uvs = uvList.toFloatArray(),
            indices = iList.toIntArray()
        )
    }

    fun createCube(size: Float = 1f, sx: Float = size, sy: Float = size, sz: Float = size): MeshData {
        val hx = sx * 0.5f; val hy = sy * 0.5f; val hz = sz * 0.5f
        val verts = floatArrayOf(
            // Front (+Z)
            -hx, -hy, hz,  hx, -hy, hz,  hx, hy, hz,  -hx, hy, hz,
            // Back (-Z)
            hx, -hy, -hz, -hx, -hy, -hz, -hx, hy, -hz, hx, hy, -hz,
            // Right (+X)
            hx, -hy, hz,   hx, -hy, -hz,  hx, hy, -hz,  hx, hy, hz,
            // Left (-X)
            -hx, -hy, -hz, -hx, -hy, hz, -hx, hy, hz, -hx, hy, -hz,
            // Top (+Y)
            -hx, hy, hz,   hx, hy, hz,   hx, hy, -hz, -hx, hy, -hz,
            // Bottom (-Y)
            -hx, -hy, -hz, hx, -hy, -hz, hx, -hy, hz, -hx, -hy, hz,
        )
        val norms = floatArrayOf(
            0f, 0f, 1f,  0f, 0f, 1f,  0f, 0f, 1f,  0f, 0f, 1f,
            0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f,
            1f, 0f, 0f,  1f, 0f, 0f,  1f, 0f, 0f,  1f, 0f, 0f,
            -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f,
            0f, 1f, 0f,  0f, 1f, 0f,  0f, 1f, 0f,  0f, 1f, 0f,
            0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f, 0f, -1f, 0f
        )
        val uvs = FloatArray(24 * 2)
        for (f in 0 until 6) {
            val b = f * 8
            uvs[b] = 0f; uvs[b + 1] = 1f
            uvs[b + 2] = 1f; uvs[b + 3] = 1f
            uvs[b + 4] = 1f; uvs[b + 5] = 0f
            uvs[b + 6] = 0f; uvs[b + 7] = 0f
        }
        val idx = IntArray(36)
        for (f in 0 until 6) {
            val vb = f * 4
            val ib = f * 6
            idx[ib] = vb; idx[ib + 1] = vb + 1; idx[ib + 2] = vb + 2
            idx[ib + 3] = vb; idx[ib + 4] = vb + 2; idx[ib + 5] = vb + 3
        }
        return MeshData(verts, norms, uvs, idx)
    }

    fun createSphere(radius: Float, slices: Int = 14, stacks: Int = 10): MeshData =
        createUvSphere(radius, slices, stacks)

    fun createCone(radius: Float, height: Float, segments: Int = 16): MeshData =
        createCylinder(0f, radius, height, segments)

    fun createUvSphere(radius: Float, slices: Int, stacks: Int): MeshData {
        val vList = ArrayList<Float>()
        val nList = ArrayList<Float>()
        val uvList = ArrayList<Float>()
        val iList = ArrayList<Int>()

        for (st in 0..stacks) {
            val v = st.toFloat() / stacks
            val phi = v * PI.toFloat()
            val y = cos(phi)
            val r = sin(phi)
            for (sl in 0..slices) {
                val u = sl.toFloat() / slices
                val theta = u * 2f * PI.toFloat()
                val x = r * cos(theta)
                val z = r * sin(theta)
                vList.add(x * radius); vList.add(y * radius); vList.add(z * radius)
                nList.add(x); nList.add(y); nList.add(z)
                uvList.add(u); uvList.add(v)
            }
        }
        val row = slices + 1
        for (st in 0 until stacks) {
            for (sl in 0 until slices) {
                val a = st * row + sl
                val b = a + row
                val c = b + 1
                val d = a + 1
                // Counter-clockwise outward winding
                iList.add(a); iList.add(d); iList.add(b)
                iList.add(b); iList.add(d); iList.add(c)
            }
        }
        return MeshData(vList.toFloatArray(), nList.toFloatArray(), uvList.toFloatArray(), iList.toIntArray())
    }

    /**
     * Cross-section ring for continuous organic lofts (torso, neck, limbs, sculpted head, wings, tails).
     */
    data class LoftRing(
        val y: Float,
        val rx: Float,
        val rz: Float,
        val offsetX: Float = 0f,
        val offsetZ: Float = 0f,
        val frontBulge: Float = 0f,
        val backBulge: Float = 0f
    )

    /**
     * Generates a smooth continuous multi-ring organic mesh with exact outward-facing smoothed vertex normals.
     * Perfect for tapered torsos, sculpted heads/jawlines, and continuous limbs with bend loops at joints.
     */
    fun createSculptedLoft(
        rings: List<LoftRing>,
        radialSegments: Int = 16,
        capBottom: Boolean = true,
        capTop: Boolean = true
    ): MeshData {
        require(rings.size >= 2)
        val segs = radialSegments.coerceAtLeast(6)
        val ringCount = rings.size
        val row = segs + 1
        val vList = ArrayList<Float>((ringCount * row + 2) * 3)
        val uvList = ArrayList<Float>((ringCount * row + 2) * 2)
        val iList = ArrayList<Int>(ringCount * segs * 6)

        for (rIdx in 0 until ringCount) {
            val ring = rings[rIdx]
            val vCoord = rIdx.toFloat() / (ringCount - 1).coerceAtLeast(1)
            for (s in 0..segs) {
                val uCoord = s.toFloat() / segs
                val theta = uCoord * 2f * PI.toFloat()
                val ct = cos(theta)
                val st = sin(theta)
                // Optional subtle front (+Z) / back (-Z) organic contour sculpting (e.g. chest, jaw, calf, chin)
                val zExtra = if (st > 0f) ring.frontBulge * st * st else -ring.backBulge * st * st
                val x = ring.offsetX + ct * ring.rx
                val z = ring.offsetZ + st * ring.rz + zExtra
                vList.add(x); vList.add(ring.y); vList.add(z)
                uvList.add(uCoord); uvList.add(vCoord)
            }
        }

        // Winding: ring r -> r+1 goes upward (+Y), theta goes +X -> +Z, so (a, b, d) produces outward normals
        for (rIdx in 0 until ringCount - 1) {
            for (s in 0 until segs) {
                val a = rIdx * row + s
                val b = (rIdx + 1) * row + s
                val c = b + 1
                val d = a + 1
                iList.add(a); iList.add(b); iList.add(d)
                iList.add(b); iList.add(c); iList.add(d)
            }
        }

        if (capBottom) {
            val first = rings.first()
            val centerIdx = vList.size / 3
            vList.add(first.offsetX); vList.add(first.y); vList.add(first.offsetZ)
            uvList.add(0.5f); uvList.add(0.5f)
            for (s in 0 until segs) {
                iList.add(centerIdx); iList.add(s); iList.add(s + 1)
            }
        }
        if (capTop) {
            val last = rings.last()
            val topBase = (ringCount - 1) * row
            val centerIdx = vList.size / 3
            vList.add(last.offsetX); vList.add(last.y); vList.add(last.offsetZ)
            uvList.add(0.5f); uvList.add(0.5f)
            for (s in 0 until segs) {
                iList.add(centerIdx); iList.add(topBase + s + 1); iList.add(topBase + s)
            }
        }

        val verts = vList.toFloatArray()
        val uvs = uvList.toFloatArray()
        val indices = iList.toIntArray()
        val norms = computeSmoothOutwardNormals(verts, indices, ringCount, row, capBottom, capTop)
        return MeshData(verts, norms, uvs, indices)
    }

    /**
     * Computes area-weighted smooth vertex normals and welds the UV seam column (s == 0 and s == segs)
     * so organic lofts have zero visible shading seams and strictly outward-facing unit normals.
     */
    private fun computeSmoothOutwardNormals(
        verts: FloatArray,
        indices: IntArray,
        ringCount: Int,
        row: Int,
        capBottom: Boolean,
        capTop: Boolean
    ): FloatArray {
        val vc = verts.size / 3
        val norms = FloatArray(verts.size)
        var t = 0
        while (t + 2 < indices.size) {
            val i0 = indices[t] * 3
            val i1 = indices[t + 1] * 3
            val i2 = indices[t + 2] * 3
            val e1x = verts[i1] - verts[i0]
            val e1y = verts[i1 + 1] - verts[i0 + 1]
            val e1z = verts[i1 + 2] - verts[i0 + 2]
            val e2x = verts[i2] - verts[i0]
            val e2y = verts[i2 + 1] - verts[i0 + 1]
            val e2z = verts[i2 + 2] - verts[i0 + 2]
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            norms[i0] += nx; norms[i0 + 1] += ny; norms[i0 + 2] += nz
            norms[i1] += nx; norms[i1 + 1] += ny; norms[i1 + 2] += nz
            norms[i2] += nx; norms[i2 + 1] += ny; norms[i2 + 2] += nz
            t += 3
        }
        // Weld seam normals across s = 0 and s = segs on every ring
        val segs = row - 1
        for (r in 0 until ringCount) {
            val a = (r * row) * 3
            val b = (r * row + segs) * 3
            val sx = norms[a] + norms[b]
            val sy = norms[a + 1] + norms[b + 1]
            val sz = norms[a + 2] + norms[b + 2]
            norms[a] = sx; norms[a + 1] = sy; norms[a + 2] = sz
            norms[b] = sx; norms[b + 1] = sy; norms[b + 2] = sz
        }
        // Check overall outward orientation relative to mesh centroid and normalize
        var cx = 0f; var cy = 0f; var cz = 0f
        for (i in 0 until vc) {
            cx += verts[i * 3]; cy += verts[i * 3 + 1]; cz += verts[i * 3 + 2]
        }
        if (vc > 0) { cx /= vc; cy /= vc; cz /= vc }
        var outwardDotSum = 0f
        for (i in 0 until vc) {
            val px = verts[i * 3] - cx
            val py = verts[i * 3 + 1] - cy
            val pz = verts[i * 3 + 2] - cz
            outwardDotSum += px * norms[i * 3] + py * norms[i * 3 + 1] + pz * norms[i * 3 + 2]
        }
        val flip = if (outwardDotSum < 0f) -1f else 1f
        for (i in 0 until vc) {
            val nx = norms[i * 3] * flip
            val ny = norms[i * 3 + 1] * flip
            val nz = norms[i * 3 + 2] * flip
            val len = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f) {
                norms[i * 3] = nx / len
                norms[i * 3 + 1] = ny / len
                norms[i * 3 + 2] = nz / len
            } else {
                norms[i * 3] = 0f; norms[i * 3 + 1] = 1f; norms[i * 3 + 2] = 0f
            }
        }
        // Ensure bottom/top cap centers point cleanly down/up
        var capIdx = ringCount * row
        if (capBottom && capIdx < vc) {
            norms[capIdx * 3] = 0f; norms[capIdx * 3 + 1] = -1f; norms[capIdx * 3 + 2] = 0f
            capIdx++
        }
        if (capTop && capIdx < vc) {
            norms[capIdx * 3] = 0f; norms[capIdx * 3 + 1] = 1f; norms[capIdx * 3 + 2] = 0f
        }
        return norms
    }

    fun createCylinder(topRadius: Float, bottomRadius: Float, height: Float, segments: Int): MeshData {
        val vList = ArrayList<Float>()
        val nList = ArrayList<Float>()
        val uvList = ArrayList<Float>()
        val iList = ArrayList<Int>()
        val halfH = height * 0.5f

        for (i in 0..segments) {
            val u = i.toFloat() / segments
            val angle = u * 2f * PI.toFloat()
            val cx = cos(angle)
            val sz = sin(angle)
            val slope = (bottomRadius - topRadius) / height
            val n = Vec3(cx, slope, sz).normalized()

            vList.add(cx * topRadius); vList.add(halfH); vList.add(sz * topRadius)
            nList.add(n.x); nList.add(n.y); nList.add(n.z)
            uvList.add(u); uvList.add(0f)

            vList.add(cx * bottomRadius); vList.add(-halfH); vList.add(sz * bottomRadius)
            nList.add(n.x); nList.add(n.y); nList.add(n.z)
            uvList.add(u); uvList.add(1f)
        }
        for (i in 0 until segments) {
            val base = i * 2
            iList.add(base); iList.add(base + 1); iList.add(base + 2)
            iList.add(base + 1); iList.add(base + 3); iList.add(base + 2)
        }

        // Top & bottom caps
        val topCenter = vList.size / 3
        vList.add(0f); vList.add(halfH); vList.add(0f)
        nList.add(0f); nList.add(1f); nList.add(0f)
        uvList.add(0.5f); uvList.add(0.5f)
        for (i in 0..segments) {
            val angle = (i.toFloat() / segments) * 2f * PI.toFloat()
            vList.add(cos(angle) * topRadius); vList.add(halfH); vList.add(sin(angle) * topRadius)
            nList.add(0f); nList.add(1f); nList.add(0f)
            uvList.add(0.5f + 0.5f * cos(angle)); uvList.add(0.5f + 0.5f * sin(angle))
        }
        for (i in 0 until segments) {
            iList.add(topCenter); iList.add(topCenter + 1 + i + 1); iList.add(topCenter + 1 + i)
        }

        val botCenter = vList.size / 3
        vList.add(0f); vList.add(-halfH); vList.add(0f)
        nList.add(0f); nList.add(-1f); nList.add(0f)
        uvList.add(0.5f); uvList.add(0.5f)
        for (i in 0..segments) {
            val angle = (i.toFloat() / segments) * 2f * PI.toFloat()
            vList.add(cos(angle) * bottomRadius); vList.add(-halfH); vList.add(sin(angle) * bottomRadius)
            nList.add(0f); nList.add(-1f); nList.add(0f)
            uvList.add(0.5f + 0.5f * cos(angle)); uvList.add(0.5f + 0.5f * sin(angle))
        }
        for (i in 0 until segments) {
            iList.add(botCenter); iList.add(botCenter + 1 + i); iList.add(botCenter + 1 + i + 1)
        }

        return MeshData(vList.toFloatArray(), nList.toFloatArray(), uvList.toFloatArray(), iList.toIntArray())
    }

    fun createPlane(width: Float, depth: Float, subdivisions: Int = 2): MeshData {
        val vList = ArrayList<Float>()
        val nList = ArrayList<Float>()
        val uvList = ArrayList<Float>()
        val iList = ArrayList<Int>()
        for (z in 0..subdivisions) {
            val v = z.toFloat() / subdivisions
            for (x in 0..subdivisions) {
                val u = x.toFloat() / subdivisions
                vList.add((u - 0.5f) * width); vList.add(0f); vList.add((v - 0.5f) * depth)
                nList.add(0f); nList.add(1f); nList.add(0f)
                uvList.add(u); uvList.add(v)
            }
        }
        val row = subdivisions + 1
        for (z in 0 until subdivisions) {
            for (x in 0 until subdivisions) {
                val a = z * row + x
                val b = a + row
                val c = b + 1
                val d = a + 1
                iList.add(a); iList.add(b); iList.add(d)
                iList.add(b); iList.add(c); iList.add(d)
            }
        }
        return MeshData(vList.toFloatArray(), nList.toFloatArray(), uvList.toFloatArray(), iList.toIntArray())
    }

    fun createTorus(majorRadius: Float, minorRadius: Float, majorSegs: Int, minorSegs: Int): MeshData {
        val vList = ArrayList<Float>()
        val nList = ArrayList<Float>()
        val uvList = ArrayList<Float>()
        val iList = ArrayList<Int>()

        for (i in 0..majorSegs) {
            val u = i.toFloat() / majorSegs
            val theta = u * 2f * PI.toFloat()
            val ct = cos(theta); val st = sin(theta)
            for (j in 0..minorSegs) {
                val v = j.toFloat() / minorSegs
                val phi = v * 2f * PI.toFloat()
                val cp = cos(phi); val sp = sin(phi)
                val r = majorRadius + minorRadius * cp
                vList.add(r * ct); vList.add(minorRadius * sp); vList.add(r * st)
                nList.add(cp * ct); nList.add(sp); nList.add(cp * st)
                uvList.add(u); uvList.add(v)
            }
        }
        val row = minorSegs + 1
        for (i in 0 until majorSegs) {
            for (j in 0 until minorSegs) {
                val a = i * row + j
                val b = (i + 1) * row + j
                val c = b + 1
                val d = a + 1
                iList.add(a); iList.add(b); iList.add(d)
                iList.add(b); iList.add(c); iList.add(d)
            }
        }
        return MeshData(vList.toFloatArray(), nList.toFloatArray(), uvList.toFloatArray(), iList.toIntArray())
    }

    fun createCapsule(radius: Float, cylinderHeight: Float, segments: Int): MeshData {
        val halfH = cylinderHeight * 0.5f
        val body = createCylinder(radius, radius, cylinderHeight, segments)
        val topSphere = translateMesh(createUvSphere(radius, segments, 6), Vec3(0f, halfH, 0f))
        val botSphere = translateMesh(createUvSphere(radius, segments, 6), Vec3(0f, -halfH, 0f))
        return mergeMeshes(listOf(body to 0, topSphere to 0, botSphere to 0))
    }

    fun createCircle(radius: Float, segments: Int): MeshData {
        val vList = ArrayList<Float>()
        val nList = ArrayList<Float>()
        val uvList = ArrayList<Float>()
        val iList = ArrayList<Int>()
        vList.add(0f); vList.add(0f); vList.add(0f)
        nList.add(0f); nList.add(1f); nList.add(0f)
        uvList.add(0.5f); uvList.add(0.5f)
        for (i in 0..segments) {
            val angle = (i.toFloat() / segments) * 2f * PI.toFloat()
            val x = cos(angle) * radius
            val z = sin(angle) * radius
            vList.add(x); vList.add(0f); vList.add(z)
            nList.add(0f); nList.add(1f); nList.add(0f)
            uvList.add(0.5f + 0.5f * cos(angle)); uvList.add(0.5f + 0.5f * sin(angle))
        }
        for (i in 0 until segments) {
            iList.add(0); iList.add(i + 2); iList.add(i + 1)
        }
        return MeshData(vList.toFloatArray(), nList.toFloatArray(), uvList.toFloatArray(), iList.toIntArray())
    }

    fun translateMesh(mesh: MeshData, offset: Vec3): MeshData {
        val outVerts = mesh.vertices.copyOf()
        for (i in 0 until mesh.vertexCount) {
            outVerts[i * 3] += offset.x
            outVerts[i * 3 + 1] += offset.y
            outVerts[i * 3 + 2] += offset.z
        }
        return mesh.copy(vertices = outVerts).bumpVersion()
    }

    fun scaleMesh(mesh: MeshData, scale: Vec3): MeshData {
        val outVerts = mesh.vertices.copyOf()
        val outNorms = mesh.normals.copyOf()
        val ix = if (scale.x != 0f) 1f / scale.x else 1f
        val iy = if (scale.y != 0f) 1f / scale.y else 1f
        val iz = if (scale.z != 0f) 1f / scale.z else 1f
        for (i in 0 until mesh.vertexCount) {
            outVerts[i * 3] *= scale.x
            outVerts[i * 3 + 1] *= scale.y
            outVerts[i * 3 + 2] *= scale.z
            val n = Vec3(outNorms[i * 3] * ix, outNorms[i * 3 + 1] * iy, outNorms[i * 3 + 2] * iz).normalized()
            outNorms[i * 3] = n.x
            outNorms[i * 3 + 1] = n.y
            outNorms[i * 3 + 2] = n.z
        }
        return mesh.copy(vertices = outVerts, normals = outNorms).bumpVersion()
    }

    fun rotateMesh(mesh: MeshData, rotDeg: Vec3): MeshData {
        val rx = rotDeg.x * PI.toFloat() / 180f
        val ry = rotDeg.y * PI.toFloat() / 180f
        val rz = rotDeg.z * PI.toFloat() / 180f
        val cx = cos(rx); val sx = sin(rx)
        val cy = cos(ry); val sy = sin(ry)
        val cz = cos(rz); val sz = sin(rz)

        fun rotVec(x: Float, y: Float, z: Float): Vec3 {
            // Apply Z, then X, then Y (matching TRS Y * X * Z)
            val x1 = x * cz - y * sz
            val y1 = x * sz + y * cz
            val z1 = z
            val y2 = y1 * cx - z1 * sx
            val z2 = y1 * sx + z1 * cx
            val x2 = x1
            val x3 = x2 * cy + z2 * sy
            val z3 = -x2 * sy + z2 * cy
            return Vec3(x3, y2, z3)
        }

        val outVerts = mesh.vertices.copyOf()
        val outNorms = mesh.normals.copyOf()
        for (i in 0 until mesh.vertexCount) {
            val v = rotVec(outVerts[i * 3], outVerts[i * 3 + 1], outVerts[i * 3 + 2])
            outVerts[i * 3] = v.x
            outVerts[i * 3 + 1] = v.y
            outVerts[i * 3 + 2] = v.z
            val n = rotVec(outNorms[i * 3], outNorms[i * 3 + 1], outNorms[i * 3 + 2]).normalized()
            outNorms[i * 3] = n.x
            outNorms[i * 3 + 1] = n.y
            outNorms[i * 3 + 2] = n.z
        }
        return mesh.copy(vertices = outVerts, normals = outNorms).bumpVersion()
    }

    fun mergeMeshes(partsWithBoneIndex: List<Pair<MeshData, Int>>): MeshData {
        var totalVerts = 0
        var totalIndices = 0
        for ((m, _) in partsWithBoneIndex) {
            totalVerts += m.vertexCount
            totalIndices += m.indices.size
        }
        val verts = FloatArray(totalVerts * 3)
        val norms = FloatArray(totalVerts * 3)
        val uvs = FloatArray(totalVerts * 2)
        val indices = IntArray(totalIndices)
        val jIdx = IntArray(totalVerts * 4)
        val jWgt = FloatArray(totalVerts * 4)

        var vOffset = 0
        var iOffset = 0
        for ((m, boneIdx) in partsWithBoneIndex) {
            val vc = m.vertexCount
            System.arraycopy(m.vertices, 0, verts, vOffset * 3, vc * 3)
            System.arraycopy(m.normals, 0, norms, vOffset * 3, vc * 3)
            System.arraycopy(m.uvs, 0, uvs, vOffset * 2, vc * 2)
            for (k in m.indices.indices) {
                indices[iOffset + k] = m.indices[k] + vOffset
            }
            val safeBone = boneIdx.coerceIn(0, SkeletonData.MAX_BONES - 1)
            for (v in 0 until vc) {
                val base = (vOffset + v) * 4
                jIdx[base] = safeBone
                jWgt[base] = 1f
            }
            vOffset += vc
            iOffset += m.indices.size
        }
        return MeshData(verts, norms, uvs, indices, jIdx, jWgt)
    }

    /**
     * Merges sculpted sub-meshes with per-part skeletal bone indices AND per-vertex RGB colors
     * so 3D characters render with distinct skin tones, faces, hair, layered costumes, and accessories.
     */
    fun mergeColoredMeshes(parts: List<Triple<MeshData, Int, Long>>): MeshData {
        var totalVerts = 0
        var totalIndices = 0
        for ((m, _, _) in parts) {
            totalVerts += m.vertexCount
            totalIndices += m.indices.size
        }
        val verts = FloatArray(totalVerts * 3)
        val norms = FloatArray(totalVerts * 3)
        val uvs = FloatArray(totalVerts * 2)
        val indices = IntArray(totalIndices)
        val jIdx = IntArray(totalVerts * 4)
        val jWgt = FloatArray(totalVerts * 4)
        val cols = FloatArray(totalVerts * 3)

        var vOffset = 0
        var iOffset = 0
        for ((m, boneIdx, colorHex) in parts) {
            val vc = m.vertexCount
            System.arraycopy(m.vertices, 0, verts, vOffset * 3, vc * 3)
            System.arraycopy(m.normals, 0, norms, vOffset * 3, vc * 3)
            System.arraycopy(m.uvs, 0, uvs, vOffset * 2, vc * 2)
            for (k in m.indices.indices) {
                indices[iOffset + k] = m.indices[k] + vOffset
            }
            val safeBone = boneIdx.coerceIn(0, SkeletonData.MAX_BONES - 1)
            val r = ((colorHex shr 16) and 0xFF) / 255f
            val g = ((colorHex shr 8) and 0xFF) / 255f
            val b = (colorHex and 0xFF) / 255f
            for (v in 0 until vc) {
                val jBase = (vOffset + v) * 4
                jIdx[jBase] = safeBone
                jWgt[jBase] = 1f
                val cBase = (vOffset + v) * 3
                cols[cBase] = r
                cols[cBase + 1] = g
                cols[cBase + 2] = b
            }
            vOffset += vc
            iOffset += m.indices.size
        }
        return MeshData(
            vertices = verts,
            normals = norms,
            uvs = uvs,
            indices = indices,
            jointIndices = jIdx,
            jointWeights = jWgt,
            colors = cols,
            useVertexColors = true
        )
    }

    /**
     * Sub-mesh descriptor supporting both organic smooth multi-bone skinning (2 to 4 bone influences
     * across connected joints) and rigid attachment (for eyes, weapons, glasses, or accessories).
     */
    data class ColoredSkinnedPart(
        val mesh: MeshData,
        val primaryBone: Int,
        val colorHex: Long,
        val smoothBones: IntArray? = null, // Explicit candidate bones for smooth LBS, or null for auto parent/child
        val rigid: Boolean = false,
        val followLegsDrape: Boolean = false, // Lower kurta / skirt drape smoothly tracks left/right thigh swing without clipping
        val excludeFromAo: Boolean = false // Eyes, catchlights & emissive visors stay 100% pure un-darkened brightness
    )

    /**
     * Merges sculpted colored sub-meshes and computes smooth Linear Blend Skinning weights
     * (2 to 4 normalized bone influences per vertex) across organic skeleton joints using
     * distance-to-bone-capsule falloff so limbs, waist, shoulders, elbows, knees, and neck bend smoothly
     * without splitting apart or harsh clipping.
     */
    fun mergeColoredSkinnedMeshes(
        parts: List<ColoredSkinnedPart>,
        skeleton: SkeletonData
    ): MeshData {
        var totalVerts = 0
        var totalIndices = 0
        for (part in parts) {
            totalVerts += part.mesh.vertexCount
            totalIndices += part.mesh.indices.size
        }
        val verts = FloatArray(totalVerts * 3)
        val norms = FloatArray(totalVerts * 3)
        val uvs = FloatArray(totalVerts * 2)
        val indices = IntArray(totalIndices)
        val jIdx = IntArray(totalVerts * 4)
        val jWgt = FloatArray(totalVerts * 4)
        val cols = FloatArray(totalVerts * 3)
        val skipAoMask = BooleanArray(totalVerts)

        val boneCount = skeleton.bones.size.coerceAtMost(SkeletonData.MAX_BONES)
        val idToIndex = HashMap<String, Int>(boneCount)
        skeleton.bones.forEachIndexed { idx, b -> idToIndex[b.id] = idx }
        val bindJoints = skeleton.computeWorldJointPositions(emptyMap())
        val boneHeads = Array(boneCount) { i -> bindJoints[skeleton.bones[i].id]?.first ?: Vec3.ZERO }
        val boneTails = Array(boneCount) { i -> bindJoints[skeleton.bones[i].id]?.second ?: Vec3.ZERO }

        // Build adjacency map (parent + direct children) for each bone so smooth skinning never bleeds across unrelated limbs
        val boneNeighbors = Array(boneCount) { bIdx ->
            val set = LinkedHashSet<Int>()
            set.add(bIdx)
            val b = skeleton.bones[bIdx]
            b.parentId?.let { idToIndex[it] }?.let { set.add(it) }
            skeleton.bones.forEachIndexed { childIdx, child ->
                if (child.parentId == b.id) set.add(childIdx)
            }
            set.toIntArray()
        }

        val topBones = IntArray(4)
        val topWeights = FloatArray(4)

        var vOffset = 0
        var iOffset = 0
        for (part in parts) {
            val m = part.mesh
            val vc = m.vertexCount
            System.arraycopy(m.vertices, 0, verts, vOffset * 3, vc * 3)
            System.arraycopy(m.normals, 0, norms, vOffset * 3, vc * 3)
            System.arraycopy(m.uvs, 0, uvs, vOffset * 2, vc * 2)
            for (k in m.indices.indices) {
                indices[iOffset + k] = m.indices[k] + vOffset
            }

            val safePrimary = part.primaryBone.coerceIn(0, (boneCount - 1).coerceAtLeast(0))
            val candidates = if (part.rigid || boneCount <= 1) {
                intArrayOf(safePrimary)
            } else {
                part.smoothBones ?: boneNeighbors[safePrimary]
            }

            val r = ((part.colorHex shr 16) and 0xFF) / 255f
            val g = ((part.colorHex shr 8) and 0xFF) / 255f
            val b = (part.colorHex and 0xFF) / 255f

            for (v in 0 until vc) {
                val gIdx = vOffset + v
                val cBase = gIdx * 3
                cols[cBase] = r; cols[cBase + 1] = g; cols[cBase + 2] = b
                if (part.excludeFromAo) skipAoMask[gIdx] = true

                val jBase = gIdx * 4
                if (candidates.size <= 1) {
                    jIdx[jBase] = safePrimary
                    jWgt[jBase] = 1f
                    continue
                }

                val px = verts[cBase]
                val py = verts[cBase + 1]
                val pz = verts[cBase + 2]
                val pos = Vec3(px, py, pz)

                // Dedicated side-following drape skinning for long kurta/tunic & skirts:
                // smoothly transitions from hips at waist down to left_thigh (7) / right_thigh (9)
                // so raised/swinging thighs glide underneath the cloth without ever clipping through.
                if (part.followLegsDrape && boneCount > 9) {
                    val leftThighIdx = idToIndex["l_thigh"] ?: 7
                    val rightThighIdx = idToIndex["r_thigh"] ?: 9
                    val waistY = boneHeads[safePrimary].y + 0.08f
                    val hemY = (boneHeads[leftThighIdx].y - 0.30f).coerceAtLeast(0.45f)
                    val downFactor = ((waistY - py) / (waistY - hemY).coerceAtLeast(0.15f)).coerceIn(0f, 1f)
                    val thighTotal = (downFactor * 0.88f).coerceIn(0f, 0.88f)
                    val hipWeight = 1f - thighTotal
                    val sideBlend = ((px / 0.09f) * 0.5f + 0.5f).coerceIn(0f, 1f)
                    val rightW = thighTotal * sideBlend
                    val leftW = thighTotal * (1f - sideBlend)
                    val normSum = (hipWeight + leftW + rightW).coerceAtLeast(1e-5f)
                    jIdx[jBase] = safePrimary;     jWgt[jBase] = hipWeight / normSum
                    jIdx[jBase + 1] = leftThighIdx;  jWgt[jBase + 1] = leftW / normSum
                    jIdx[jBase + 2] = rightThighIdx; jWgt[jBase + 2] = rightW / normSum
                    jIdx[jBase + 3] = 0;           jWgt[jBase + 3] = 0f
                    continue
                }

                for (k in 0 until 4) {
                    topBones[k] = safePrimary
                    topWeights[k] = 0f
                }

                // Evaluate smooth inverse-Gaussian weight for each candidate bone segment
                for (candBone in candidates) {
                    val safeCand = candBone.coerceIn(0, boneCount - 1)
                    val head = boneHeads[safeCand]
                    val tail = boneTails[safeCand]
                    val dist = pointToSegmentDistance(pos, head, tail)
                    val segLen = (tail - head).length().coerceAtLeast(0.14f)
                    // Wider softness on torso/hips/neck, tighter crisp falloff on elbows/knees
                    val sigma = (segLen * 0.42f).coerceIn(0.085f, 0.21f)
                    val primaryBias = if (safeCand == safePrimary) 1.35f else 1.0f
                    val rawW = primaryBias * kotlin.math.exp(-((dist * dist) / (2f * sigma * sigma)))
                    if (rawW > 0.008f) {
                        // Insert into top-4 sorted descending
                        var insertAt = -1
                        for (k in 0 until 4) {
                            if (rawW > topWeights[k]) {
                                insertAt = k
                                break
                            }
                        }
                        if (insertAt >= 0) {
                            for (shift in 3 downTo insertAt + 1) {
                                topWeights[shift] = topWeights[shift - 1]
                                topBones[shift] = topBones[shift - 1]
                            }
                            topWeights[insertAt] = rawW
                            topBones[insertAt] = safeCand
                        }
                    }
                }

                // Prune tiny weights (< 3%) and normalize so weights strictly sum to 1.0
                var sum = 0f
                for (k in 0 until 4) {
                    if (topWeights[k] < 0.03f && k > 0) topWeights[k] = 0f
                    sum += topWeights[k]
                }
                if (sum <= 1e-5f) {
                    jIdx[jBase] = safePrimary
                    jWgt[jBase] = 1f
                } else {
                    for (k in 0 until 4) {
                        jIdx[jBase + k] = topBones[k]
                        jWgt[jBase + k] = topWeights[k] / sum
                    }
                }
            }
            vOffset += vc
            iOffset += m.indices.size
        }

        val rawMesh = MeshData(
            vertices = verts,
            normals = norms,
            uvs = uvs,
            indices = indices,
            jointIndices = jIdx,
            jointWeights = jWgt,
            colors = cols,
            useVertexColors = true
        )
        return VertexAoBaker.bakeCreviceAo(rawMesh, strength = 0.30f, skipMask = skipAoMask)
    }

    private fun pointToSegmentDistance(p: Vec3, a: Vec3, b: Vec3): Float {
        val ab = b - a
        val lenSq = ab.dot(ab)
        if (lenSq < 1e-6f) return (p - a).length()
        val t = ((p - a).dot(ab) / lenSq).coerceIn(0f, 1f)
        val closest = a + ab * t
        return (p - closest).length()
    }
}

private data class HumanoidStyleProfile(
    val skin: Long,
    val hair: Long,
    val shirt: Long,
    val accent: Long,
    val pants: Long,
    val shoes: Long,
    val belt: Long = 0xFF2B211B,
    val eyeColor: Long = 0xFF1A1E2B,
    val isMannequin: Boolean = false,
    val isCyberBot: Boolean = false,
    val isKnight: Boolean = false,
    val isFemale: Boolean = false,
    val hasMustache: Boolean = false,
    val hasBeard: Boolean = false,
    val hasLongTunic: Boolean = false,
    val hasSkirt: Boolean = false,
    val hasLabCoat: Boolean = false,
    val hasJacketOpen: Boolean = false,
    val hasChestArmor: Boolean = false,
    val hasPoliceBelt: Boolean = false,
    val hasSash: Boolean = false,
    val hasTie: Boolean = false,
    val hasStethoscope: Boolean = false,
    val hasPearlMala: Boolean = false,
    val shortSleeves: Boolean = false
)

object CharacterMeshBuilder {

    fun buildRiggedCharacterNode(spec: CharacterBuildSpec): SceneNode {
        return when (spec.bodyType) {
            CharacterArchetype.HUMANOID -> buildHumanoid(spec)
            CharacterArchetype.BIRD -> buildBird(spec)
            CharacterArchetype.QUADRUPED -> buildQuadruped(spec)
            CharacterArchetype.VEHICLE -> buildVehicle(spec)
            CharacterArchetype.FLOATING_SPIRIT -> buildSpirit(spec)
            CharacterArchetype.PROP_SHRINE -> buildShrineProp(spec)
        }
    }

    fun createDefaultHumanoidSkeleton(h: Float = 1.0f): SkeletonData {
        val bones = listOf(
            BoneNode(id = "hips", name = "Hips", parentId = null, localOffset = Vec3(0f, 0.92f * h, 0f), length = 0.25f * h),
            BoneNode(id = "spine", name = "Spine", parentId = "hips", localOffset = Vec3(0f, 0.22f * h, 0f), length = 0.42f * h),
            BoneNode(id = "head", name = "Head", parentId = "spine", localOffset = Vec3(0f, 0.46f * h, 0f), length = 0.34f * h),
            BoneNode(id = "l_upper_arm", name = "Left Upper Arm", parentId = "spine", localOffset = Vec3(-0.34f, 0.36f * h, 0f), length = 0.34f * h),
            BoneNode(id = "l_forearm", name = "Left Forearm", parentId = "l_upper_arm", localOffset = Vec3(0f, -0.34f * h, 0f), length = 0.30f * h),
            BoneNode(id = "r_upper_arm", name = "Right Upper Arm", parentId = "spine", localOffset = Vec3(0.34f, 0.36f * h, 0f), length = 0.34f * h),
            BoneNode(id = "r_forearm", name = "Right Forearm", parentId = "r_upper_arm", localOffset = Vec3(0f, -0.34f * h, 0f), length = 0.30f * h),
            BoneNode(id = "l_thigh", name = "Left Thigh", parentId = "hips", localOffset = Vec3(-0.15f, -0.05f * h, 0f), length = 0.44f * h),
            BoneNode(id = "l_shin", name = "Left Shin", parentId = "l_thigh", localOffset = Vec3(0f, -0.44f * h, 0f), length = 0.43f * h),
            BoneNode(id = "r_thigh", name = "Right Thigh", parentId = "hips", localOffset = Vec3(0.15f, -0.05f * h, 0f), length = 0.44f * h),
            BoneNode(id = "r_shin", name = "Right Shin", parentId = "r_thigh", localOffset = Vec3(0f, -0.44f * h, 0f), length = 0.43f * h)
        )
        return SkeletonData(bones)
    }

    private fun resolveProfile(spec: CharacterBuildSpec): HumanoidStyleProfile {
        val base = when (spec.styleId) {
            "char_desi_hero" -> HumanoidStyleProfile(
                skin = 0xFFD99B6E, hair = 0xFF1C1614, shirt = spec.primaryColor, accent = spec.secondaryColor,
                pants = 0xFFF5EFE0, shoes = 0xFFB45309, belt = 0xFFF59E0B,
                hasMustache = true, hasLongTunic = true, hasSash = true, hasPearlMala = true
            )
            "char_cyber_bot" -> HumanoidStyleProfile(
                skin = 0xFFE2E8F0, hair = 0xFF22D3EE, shirt = spec.primaryColor, accent = spec.secondaryColor,
                pants = 0xFF334155, shoes = 0xFF1E293B, belt = 0xFF6366F1,
                eyeColor = 0xFF22D3EE, isMannequin = true, isCyberBot = true, hasChestArmor = true
            )
            "char_royal_knight" -> HumanoidStyleProfile(
                skin = 0xFFCBD5E1, hair = 0xFF6366F1, shirt = spec.primaryColor, accent = spec.secondaryColor,
                pants = 0xFF334155, shoes = 0xFF475569, belt = 0xFFF59E0B,
                eyeColor = 0xFF38BDF8, isKnight = true, hasChestArmor = true
            )
            "char_desi_police" -> HumanoidStyleProfile(
                skin = 0xFFCC8D5E, hair = 0xFF1A1512, shirt = 0xFFA6814C, accent = 0xFFFACC15,
                pants = 0xFF8C6B3D, shoes = 0xFF2E1B0E, belt = 0xFF3E2212,
                hasMustache = true, hasPoliceBelt = true, shortSleeves = true
            )
            "char_western_ranger" -> HumanoidStyleProfile(
                skin = 0xFFEBC1A4, hair = 0xFF52331E, shirt = spec.primaryColor, accent = spec.secondaryColor,
                pants = 0xFF7B6B54, shoes = 0xFF3A2418, belt = 0xFF4A2E1B,
                hasJacketOpen = true
            )
            "char_indo_dancer" -> HumanoidStyleProfile(
                skin = 0xFFCC8C5A, hair = 0xFF1B1615, shirt = spec.primaryColor, accent = spec.secondaryColor,
                pants = 0xFF1E293B, shoes = 0xFFD97706, belt = 0xFFFACC15,
                hasChestArmor = true, hasSash = true, hasPearlMala = true, shortSleeves = true
            )
            "char_village_farmer" -> HumanoidStyleProfile(
                skin = 0xFFC28254, hair = 0xFFD1D5DB, shirt = spec.primaryColor, accent = 0xFFDC2626,
                pants = 0xFFFDF3D7, shoes = 0xFF5C3A21, belt = 0xFFB45309,
                hasMustache = true, hasBeard = true, hasLongTunic = true, hasSash = true, shortSleeves = true
            )
            "char_school_student" -> HumanoidStyleProfile(
                skin = 0xFFF1C6AA, hair = 0xFF2B1A14, shirt = spec.primaryColor, accent = 0xFFEF4444,
                pants = 0xFF1E3A8A, shoes = 0xFF1E2430, belt = 0xFF1E3A8A,
                isFemale = true, hasSkirt = true, hasTie = true
            )
            "char_doctor" -> HumanoidStyleProfile(
                skin = 0xFFF2C8AF, hair = 0xFF5C2D1B, shirt = 0xFFF1F5F9, accent = spec.secondaryColor,
                pants = 0xFF0284C7, shoes = 0xFFE2E8F0, belt = 0xFF0EA5E9,
                isFemale = true, hasLabCoat = true, hasStethoscope = true
            )
            "char_streetwear_maya" -> HumanoidStyleProfile(
                skin = 0xFFF3C9B2, hair = 0xFF6B4C38, shirt = 0xFF1E222A, accent = 0xFFE2E8F0,
                pants = 0xFF232730, shoes = 0xFFF8FAFC, belt = 0xFF11141A,
                eyeColor = 0xFF2C3E50, isFemale = true, hasJacketOpen = true
            )
            "char_blender_mannequin" -> HumanoidStyleProfile(
                skin = 0xFF283044, hair = 0xFF22D3EE, shirt = spec.primaryColor, accent = spec.secondaryColor,
                pants = 0xFF1E2436, shoes = 0xFF312E81, belt = 0xFF22D3EE,
                eyeColor = 0xFF22D3EE, isMannequin = true, hasChestArmor = true
            )
            else -> when (spec.costume) {
                CostumePreset.INDIAN_TRADITIONAL -> HumanoidStyleProfile(
                    skin = 0xFFD99B6E, hair = 0xFF1E1815, shirt = spec.primaryColor, accent = spec.secondaryColor,
                    pants = 0xFFF5EFE0, shoes = 0xFFB45309, hasMustache = true, hasLongTunic = true, hasSash = true, hasPearlMala = true
                )
                CostumePreset.POLICE -> HumanoidStyleProfile(
                    skin = 0xFFCC8D5E, hair = 0xFF1A1512, shirt = spec.primaryColor, accent = spec.secondaryColor,
                    pants = darkenColor(spec.primaryColor, 0.82f), shoes = 0xFF2E1B0E, hasMustache = true, hasPoliceBelt = true, shortSleeves = true
                )
                CostumePreset.DOCTOR -> HumanoidStyleProfile(
                    skin = 0xFFF2C8AF, hair = 0xFF5A2D1C, shirt = 0xFFF1F5F9, accent = spec.secondaryColor,
                    pants = 0xFF0284C7, shoes = 0xFFE2E8F0, isFemale = true, hasLabCoat = true, hasStethoscope = true
                )
                CostumePreset.SCHOOL_UNIFORM -> HumanoidStyleProfile(
                    skin = 0xFFF1C6AA, hair = 0xFF2B1A14, shirt = spec.primaryColor, accent = 0xFFEF4444,
                    pants = 0xFF1E3A8A, shoes = 0xFF1E2430, isFemale = true, hasSkirt = true, hasTie = true
                )
                CostumePreset.VILLAGE -> HumanoidStyleProfile(
                    skin = 0xFFC28254, hair = 0xFF3B281E, shirt = spec.primaryColor, accent = spec.secondaryColor,
                    pants = 0xFFFDF3D7, shoes = 0xFF5C3A21, hasMustache = true, hasLongTunic = true, hasSash = true, shortSleeves = true
                )
                CostumePreset.MYTHOLOGICAL -> HumanoidStyleProfile(
                    skin = 0xFFCC8C5A, hair = 0xFF1B1615, shirt = spec.primaryColor, accent = spec.secondaryColor,
                    pants = 0xFF1E293B, shoes = 0xFFD97706, hasChestArmor = true, hasSash = true, hasPearlMala = true, shortSleeves = true
                )
                CostumePreset.FANTASY, CostumePreset.HISTORICAL -> HumanoidStyleProfile(
                    skin = 0xFFEAC0A2, hair = 0xFF3A2418, shirt = spec.primaryColor, accent = spec.secondaryColor,
                    pants = 0xFF282E3D, shoes = 0xFF3B2416, hasChestArmor = true
                )
                CostumePreset.FORMAL -> HumanoidStyleProfile(
                    skin = 0xFFEBC1A4, hair = 0xFF4A2E1B, shirt = spec.primaryColor, accent = spec.secondaryColor,
                    pants = 0xFF1F2937, shoes = 0xFF1E1B18, hasJacketOpen = true, hasTie = true
                )
                CostumePreset.ORIGINAL_HERO -> HumanoidStyleProfile(
                    skin = 0xFFE8BC9E, hair = 0xFF1E2230, shirt = spec.primaryColor, accent = spec.secondaryColor,
                    pants = 0xFF1E2436, shoes = 0xFF312E81, belt = spec.secondaryColor, hasChestArmor = true
                )
            }
        }
        return if (spec.skinColorOverride != null && !base.isMannequin && !base.isKnight) {
            base.copy(skin = spec.skinColorOverride)
        } else base
    }

    private fun buildHumanoid(spec: CharacterBuildSpec): SceneNode {
        val h = spec.heightScale.coerceIn(0.7f, 1.45f)
        val tw = spec.torsoWidth.coerceIn(0.75f, 1.35f)
        val hs = spec.headScale.coerceIn(0.75f, 1.35f)
        val lt = spec.limbThickness.coerceIn(0.75f, 1.35f)
        val skeleton = createDefaultHumanoidSkeleton(h)
        val p = resolveProfile(spec)

        val parts = mutableListOf<PrimitiveMeshFactory.ColoredSkinnedPart>()
        fun addPart(
            mesh: MeshData,
            bone: Int,
            color: Long,
            pos: Vec3 = Vec3.ZERO,
            rot: Vec3 = Vec3.ZERO,
            scale: Vec3 = Vec3.ONE,
            smoothBones: IntArray? = null,
            rigid: Boolean = false,
            excludeFromAo: Boolean = false
        ) {
            var m = mesh
            if (scale != Vec3.ONE) m = PrimitiveMeshFactory.scaleMesh(m, scale)
            if (rot != Vec3.ZERO) m = PrimitiveMeshFactory.rotateMesh(m, rot)
            if (pos != Vec3.ZERO) m = PrimitiveMeshFactory.translateMesh(m, pos)
            parts += PrimitiveMeshFactory.ColoredSkinnedPart(
                mesh = m,
                primaryBone = bone,
                colorHex = color,
                smoothBones = smoothBones,
                rigid = rigid,
                excludeFromAo = excludeFromAo
            )
        }

        val torsoSmooth = intArrayOf(0, 1, 2, 3, 5)
        val hipSmooth = intArrayOf(0, 1, 7, 9)
        val neckSmooth = intArrayOf(1, 2)
        val leftArmSmooth = intArrayOf(1, 3, 4)
        val rightArmSmooth = intArrayOf(1, 5, 6)
        val leftLegSmooth = intArrayOf(0, 7, 8)
        val rightLegSmooth = intArrayOf(0, 9, 10)

        // === 0: SCULPTED PELVIS / HIPS / BELT / TUNIC OR SKIRT ===
        val hipRx = (if (p.isFemale) 0.215f else 0.210f) * tw
        val hipRz = (if (p.isFemale) 0.145f else 0.140f) * tw
        val waistRx = (if (p.isFemale) 0.152f else 0.178f) * tw
        val waistRz = (if (p.isFemale) 0.112f else 0.125f) * tw
        val pelvisLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(0.80f * h, hipRx * 0.86f, hipRz * 0.85f),
                PrimitiveMeshFactory.LoftRing(0.88f * h, hipRx * 1.03f, hipRz * 1.02f, backBulge = 0.018f * tw),
                PrimitiveMeshFactory.LoftRing(0.96f * h, hipRx * 0.96f, hipRz * 0.96f, backBulge = 0.010f * tw),
                PrimitiveMeshFactory.LoftRing(1.04f * h, waistRx * 1.02f, waistRz * 1.02f)
            ),
            radialSegments = 16
        )
        addPart(pelvisLoft, bone = 0, color = p.pants, smoothBones = hipSmooth)

        // Sculpted belt band + metallic buckle
        val beltLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(0.995f * h, waistRx * 1.09f, waistRz * 1.10f),
                PrimitiveMeshFactory.LoftRing(1.025f * h, waistRx * 1.11f, waistRz * 1.12f),
                PrimitiveMeshFactory.LoftRing(1.055f * h, waistRx * 1.08f, waistRz * 1.09f)
            ),
            radialSegments = 16
        )
        addPart(beltLoft, bone = 0, color = p.belt, smoothBones = intArrayOf(0, 1))
        addPart(
            PrimitiveMeshFactory.createCube(1f, 0.078f * tw, 0.056f * h, 0.036f),
            bone = 0, color = p.accent, pos = Vec3(0f, 1.025f * h, waistRz * 1.12f), rigid = true
        )

        if (p.hasLongTunic) {
            // Flowing flared Kurta / Sherwani lower hem with generous thigh clearance + leg-following drape skinning
            val tunicLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.65f * h, hipRx * 1.34f, hipRz * 1.38f, frontBulge = 0.022f * tw, backBulge = 0.018f * tw),
                    PrimitiveMeshFactory.LoftRing(0.76f * h, hipRx * 1.25f, hipRz * 1.28f, frontBulge = 0.016f * tw, backBulge = 0.014f * tw),
                    PrimitiveMeshFactory.LoftRing(0.88f * h, hipRx * 1.15f, hipRz * 1.16f, frontBulge = 0.010f * tw, backBulge = 0.010f * tw),
                    PrimitiveMeshFactory.LoftRing(1.02f * h, waistRx * 1.10f, waistRz * 1.10f)
                ),
                radialSegments = 18,
                capBottom = false
            )
            parts += PrimitiveMeshFactory.ColoredSkinnedPart(
                mesh = tunicLoft,
                primaryBone = 0,
                colorHex = p.shirt,
                smoothBones = hipSmooth,
                followLegsDrape = true
            )
            val hemTrim = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.63f * h, hipRx * 1.36f, hipRz * 1.40f, frontBulge = 0.024f * tw, backBulge = 0.019f * tw),
                    PrimitiveMeshFactory.LoftRing(0.67f * h, hipRx * 1.35f, hipRz * 1.39f, frontBulge = 0.022f * tw, backBulge = 0.018f * tw)
                ),
                radialSegments = 18,
                capBottom = false,
                capTop = false
            )
            parts += PrimitiveMeshFactory.ColoredSkinnedPart(
                mesh = hemTrim,
                primaryBone = 0,
                colorHex = p.accent,
                smoothBones = hipSmooth,
                followLegsDrape = true
            )
        } else if (p.hasSkirt) {
            val skirtLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.63f * h, hipRx * 1.44f, hipRz * 1.48f, frontBulge = 0.020f * tw, backBulge = 0.018f * tw),
                    PrimitiveMeshFactory.LoftRing(0.75f * h, hipRx * 1.30f, hipRz * 1.34f, frontBulge = 0.014f * tw, backBulge = 0.014f * tw),
                    PrimitiveMeshFactory.LoftRing(0.89f * h, hipRx * 1.15f, hipRz * 1.18f),
                    PrimitiveMeshFactory.LoftRing(1.02f * h, waistRx * 1.08f, waistRz * 1.10f)
                ),
                radialSegments = 18,
                capBottom = false
            )
            parts += PrimitiveMeshFactory.ColoredSkinnedPart(
                mesh = skirtLoft,
                primaryBone = 0,
                colorHex = p.pants,
                smoothBones = hipSmooth,
                followLegsDrape = true
            )
        }

        // === 1: CONTINUOUS SCULPTED TORSO (WAIST -> RIBCAGE -> CHEST -> SHOULDERS -> COLLAR) ===
        val chestRx = (if (p.isFemale) 0.215f else 0.258f) * tw
        val chestRz = (if (p.isFemale) 0.145f else 0.160f) * tw
        val shoulderRx = (if (p.isFemale) 0.275f else 0.315f) * tw
        val chestBulge = if (p.isFemale) 0.032f * tw else 0.022f * tw

        val torsoLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(1.01f * h, waistRx * 1.00f, waistRz * 1.00f),
                PrimitiveMeshFactory.LoftRing(1.10f * h, waistRx * 0.96f, waistRz * 0.96f, backBulge = -0.008f * tw),
                PrimitiveMeshFactory.LoftRing(1.22f * h, chestRx * 0.88f, chestRz * 0.92f, frontBulge = chestBulge * 0.5f),
                PrimitiveMeshFactory.LoftRing(1.36f * h, chestRx * 1.02f, chestRz * 1.02f, frontBulge = chestBulge, backBulge = 0.014f * tw),
                PrimitiveMeshFactory.LoftRing(1.48f * h, shoulderRx, chestRz * 0.88f, frontBulge = 0.012f * tw, backBulge = 0.012f * tw),
                PrimitiveMeshFactory.LoftRing(1.55f * h, 0.155f * tw, 0.105f * tw),
                PrimitiveMeshFactory.LoftRing(1.58f * h, 0.095f * tw, 0.088f * tw)
            ),
            radialSegments = 18
        )
        addPart(torsoLoft, bone = 1, color = p.shirt, smoothBones = torsoSmooth)

        // Sculpted collar rim
        val collarLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(1.545f * h, 0.125f * tw, 0.105f * tw),
                PrimitiveMeshFactory.LoftRing(1.585f * h, 0.102f * tw, 0.094f * tw),
                PrimitiveMeshFactory.LoftRing(1.605f * h, 0.096f * tw, 0.090f * tw)
            ),
            radialSegments = 14
        )
        addPart(
            collarLoft,
            bone = 1,
            color = if (p.hasLabCoat || p.hasTie) 0xFFF8FAFC else p.accent,
            smoothBones = neckSmooth
        )

        // Costume-specific torso details
        if (p.hasLongTunic) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.056f * tw, 0.44f * h, 0.032f), 1, p.accent, Vec3(0f, 1.32f * h, chestRz * 1.06f), smoothBones = intArrayOf(0, 1))
            for (k in 0..2) {
                addPart(PrimitiveMeshFactory.createUvSphere(0.017f * tw, 8, 6), 1, 0xFFFDE68A, Vec3(0f, (1.44f - k * 0.10f) * h, chestRz * 1.15f), rigid = true)
            }
        }
        if (p.hasSash) {
            addPart(
                PrimitiveMeshFactory.createCube(1f, 0.105f * tw, 0.60f * h, 0.042f),
                bone = 1, color = p.accent, pos = Vec3(0.02f * tw, 1.32f * h, chestRz * 1.04f), rot = Vec3(0f, 0f, 34f),
                smoothBones = intArrayOf(0, 1)
            )
            addPart(
                PrimitiveMeshFactory.createCube(1f, 0.095f * tw, 0.44f * h, 0.042f),
                bone = 1, color = p.accent, pos = Vec3(-0.18f * tw, 1.18f * h, chestRz * 0.85f), rot = Vec3(0f, 0f, 4f),
                smoothBones = intArrayOf(0, 1)
            )
        }
        if (p.hasPoliceBelt) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.052f * tw, 0.56f * h, 0.035f), 1, p.belt, Vec3(0f, 1.29f * h, chestRz * 1.08f), rot = Vec3(0f, 0f, -35f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createCube(1f, 0.095f * tw, 0.095f * h, 0.028f), 1, darkenColor(p.shirt, 0.88f), Vec3(-0.11f * tw, 1.37f * h, chestRz * 1.08f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.095f * tw, 0.095f * h, 0.028f), 1, darkenColor(p.shirt, 0.88f), Vec3(0.11f * tw, 1.37f * h, chestRz * 1.08f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.025f * tw, 8, 6), 1, p.accent, Vec3(-0.11f * tw, 1.44f * h, chestRz * 1.15f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.11f * tw, 0.028f * h, 0.068f), 1, 0xFFDC2626, Vec3(-0.22f * tw, 1.54f * h, 0f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.11f * tw, 0.028f * h, 0.068f), 1, 0xFFDC2626, Vec3(0.22f * tw, 1.54f * h, 0f), rigid = true)
        }
        if (p.hasJacketOpen) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.145f * tw, 0.44f * h, 0.042f), 1, p.accent, Vec3(0f, 1.30f * h, chestRz * 1.02f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createCube(1f, 0.068f * tw, 0.28f * h, 0.036f), 1, lightenColor(p.shirt, 1.15f), Vec3(-0.10f * tw, 1.38f * h, chestRz * 1.09f), rot = Vec3(0f, 0f, 12f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createCube(1f, 0.068f * tw, 0.28f * h, 0.036f), 1, lightenColor(p.shirt, 1.15f), Vec3(0.10f * tw, 1.38f * h, chestRz * 1.09f), rot = Vec3(0f, 0f, -12f), smoothBones = intArrayOf(0, 1))
        }
        if (p.hasLabCoat) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.145f * tw, 0.44f * h, 0.042f), 1, p.accent, Vec3(0f, 1.30f * h, chestRz * 1.00f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createCube(1f, 0.14f * tw, 0.36f * h, 0.18f * tw), 0, 0xFFF1F5F9, Vec3(-0.12f * tw, 0.85f * h, 0.02f), smoothBones = hipSmooth)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.14f * tw, 0.36f * h, 0.18f * tw), 0, 0xFFF1F5F9, Vec3(0.12f * tw, 0.85f * h, 0.02f), smoothBones = hipSmooth)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.06f * tw, 0.08f * h, 0.02f), 1, 0xFF38BDF8, Vec3(-0.12f * tw, 1.38f * h, chestRz * 1.14f), rigid = true)
        }
        if (p.hasStethoscope) {
            addPart(PrimitiveMeshFactory.createTorus(0.115f * tw, 0.015f, 14, 8), 1, 0xFF1E293B, Vec3(0f, 1.50f * h, 0.04f), rot = Vec3(58f, 0f, 0f), smoothBones = neckSmooth)
            addPart(PrimitiveMeshFactory.createCylinder(0.012f, 0.012f, 0.18f * h, 8), 1, 0xFF1E293B, Vec3(0.08f * tw, 1.36f * h, chestRz * 1.12f), rigid = true)
            addPart(PrimitiveMeshFactory.createCylinder(0.032f, 0.032f, 0.018f, 10), 1, 0xFFCBD5E1, Vec3(0.08f * tw, 1.26f * h, chestRz * 1.16f), rot = Vec3(90f, 0f, 0f), rigid = true)
        }
        if (p.hasTie) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.125f * tw, 0.42f * h, 0.040f), 1, 0xFFF8FAFC, Vec3(0f, 1.32f * h, chestRz * 1.01f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createCylinder(0.022f, 0.042f, 0.26f * h, 6), 1, p.accent, Vec3(0f, 1.34f * h, chestRz * 1.12f), smoothBones = intArrayOf(0, 1))
        }
        if (p.hasChestArmor) {
            val armorLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(1.24f * h, chestRx * 0.94f, chestRz * 1.06f, frontBulge = 0.022f * tw),
                    PrimitiveMeshFactory.LoftRing(1.38f * h, chestRx * 1.06f, chestRz * 1.12f, frontBulge = 0.030f * tw),
                    PrimitiveMeshFactory.LoftRing(1.49f * h, chestRx * 0.98f, chestRz * 1.02f, frontBulge = 0.016f * tw)
                ),
                radialSegments = 14
            )
            addPart(armorLoft, bone = 1, color = lightenColor(p.shirt, 1.12f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createUvSphere(0.054f * tw, 10, 8), 1, p.accent, Vec3(0f, 1.39f * h, chestRz * 1.24f), scale = Vec3(1.1f, 1.1f, 0.52f), rigid = true)
            // Contoured shoulder pauldrons
            addPart(PrimitiveMeshFactory.createUvSphere(0.115f * lt, 12, 8), 3, p.accent, Vec3(-0.33f * tw, 1.49f * h, 0f), scale = Vec3(1.15f, 0.78f, 1.05f), smoothBones = intArrayOf(1, 3))
            addPart(PrimitiveMeshFactory.createUvSphere(0.115f * lt, 12, 8), 5, p.accent, Vec3(0.33f * tw, 1.49f * h, 0f), scale = Vec3(1.15f, 0.78f, 1.05f), smoothBones = intArrayOf(1, 5))
        }
        if (p.hasPearlMala) {
            for (k in -3..3) {
                val angle = k * 0.28f
                addPart(
                    PrimitiveMeshFactory.createUvSphere(0.016f * tw, 6, 6),
                    bone = 1,
                    color = if (k == 0) 0xFF22D3EE else 0xFFFFFBEB,
                    pos = Vec3(sin(angle) * 0.145f * tw, (1.50f - cos(angle) * 0.11f) * h, chestRz * 1.04f + cos(angle) * 0.025f),
                    rigid = true
                )
            }
        }
        if (p.isCyberBot) {
            addPart(PrimitiveMeshFactory.createTorus(0.066f * tw, 0.016f, 14, 8), 1, 0xFF22D3EE, Vec3(0f, 1.39f * h, chestRz * 1.28f), rot = Vec3(90f, 0f, 0f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.28f * tw, 0.34f * h, 0.12f), 1, 0xFF1E293B, Vec3(0f, 1.36f * h, -0.20f * tw), rigid = true)
            for (sign in listOf(-1f, 1f)) {
                addPart(PrimitiveMeshFactory.createCylinder(0.052f * tw, 0.068f * tw, 0.16f * h, 10), 1, 0xFF475569, Vec3(sign * 0.085f * tw, 1.24f * h, -0.25f * tw), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.042f * tw, 8, 6), 1, 0xFF22D3EE, Vec3(sign * 0.085f * tw, 1.15f * h, -0.25f * tw), rigid = true)
            }
        }
        if (p.isKnight) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.044f * tw, 0.20f * h, 0.03f), 1, 0xFFFACC15, Vec3(0f, 1.39f * h, chestRz * 1.28f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.16f * tw, 0.044f * h, 0.03f), 1, 0xFFFACC15, Vec3(0f, 1.42f * h, chestRz * 1.28f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.14f * tw, 0.22f * h, 0.05f), 0, p.shirt, Vec3(-0.15f * tw, 0.80f * h, 0.12f * tw), rot = Vec3(0f, 0f, 6f), smoothBones = hipSmooth)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.14f * tw, 0.22f * h, 0.05f), 0, p.shirt, Vec3(0.15f * tw, 0.80f * h, 0.12f * tw), rot = Vec3(0f, 0f, -6f), smoothBones = hipSmooth)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.54f * tw, 0.92f * h, 0.04f), 1, 0xFF991B1B, Vec3(0f, 1.07f * h, -0.20f * tw), rot = Vec3(9f, 0f, 0f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createCube(1f, 0.56f * tw, 0.055f * h, 0.045f), 1, 0xFFFACC15, Vec3(0f, 0.62f * h, -0.27f * tw), rot = Vec3(9f, 0f, 0f), smoothBones = intArrayOf(0, 1))
        }

        // === 2: DISTINCT TAPERED NECK & SCULPTED HEAD (JAWLINE, CHEEKS, BROW, CRANIUM) ===
        val neckCol = if (p.isCyberBot) 0xFF334155 else p.skin
        val neckLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(1.53f * h, 0.090f * hs, 0.086f * hs),
                PrimitiveMeshFactory.LoftRing(1.59f * h, 0.072f * hs, 0.070f * hs),
                PrimitiveMeshFactory.LoftRing(1.65f * h, 0.068f * hs, 0.068f * hs),
                PrimitiveMeshFactory.LoftRing(1.70f * h, 0.076f * hs, 0.076f * hs)
            ),
            radialSegments = 14
        )
        addPart(neckLoft, bone = 2, color = neckCol, smoothBones = neckSmooth)

        // Stylized sculpted head loft: tapered chin/jawline -> full cheeks -> brow -> rounded cranium
        val jawFactor = if (p.isFemale) 0.88f else 0.96f
        val headLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(1.645f * h, 0.055f * hs * jawFactor, 0.062f * hs, offsetZ = 0.032f * hs, frontBulge = 0.018f * hs),
                PrimitiveMeshFactory.LoftRing(1.685f * h, 0.112f * hs * jawFactor, 0.118f * hs, offsetZ = 0.022f * hs, frontBulge = 0.024f * hs),
                PrimitiveMeshFactory.LoftRing(1.745f * h, 0.158f * hs, 0.160f * hs, offsetZ = 0.010f * hs, frontBulge = 0.016f * hs),
                PrimitiveMeshFactory.LoftRing(1.815f * h, 0.178f * hs, 0.180f * hs, offsetZ = 0.002f * hs, frontBulge = 0.008f * hs, backBulge = 0.010f * hs),
                PrimitiveMeshFactory.LoftRing(1.890f * h, 0.174f * hs, 0.178f * hs, offsetZ = -0.004f * hs, backBulge = 0.014f * hs),
                PrimitiveMeshFactory.LoftRing(1.955f * h, 0.136f * hs, 0.144f * hs, offsetZ = -0.006f * hs),
                PrimitiveMeshFactory.LoftRing(2.005f * h, 0.068f * hs, 0.076f * hs, offsetZ = -0.006f * hs)
            ),
            radialSegments = 18
        )
        addPart(headLoft, bone = 2, color = p.skin, smoothBones = neckSmooth)

        // Sculpted ears
        if (!p.isMannequin && !p.isKnight) {
            addPart(PrimitiveMeshFactory.createUvSphere(0.040f * hs, 10, 8), 2, p.skin, Vec3(-0.176f * hs, 1.80f * h, -0.006f * hs), scale = Vec3(0.42f, 1.05f, 0.72f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.040f * hs, 10, 8), 2, p.skin, Vec3(0.176f * hs, 1.80f * h, -0.006f * hs), scale = Vec3(0.42f, 1.05f, 0.72f), rigid = true)
        }

        if (p.isCyberBot) {
            addPart(PrimitiveMeshFactory.createUvSphere(0.205f * hs, 16, 12), 2, 0xFFF8FAFC, Vec3(0f, 1.83f * h, -0.015f * hs), scale = Vec3(1.06f, 0.98f, 1.02f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.165f * hs, 16, 12), 2, 0xFF0B1120, Vec3(0f, 1.82f * h, 0.065f * hs), scale = Vec3(1.02f, 0.76f, 0.85f), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.036f * hs, 10, 8), 2, 0xFF22D3EE, Vec3(-0.066f * hs, 1.835f * h, 0.188f * hs), scale = Vec3(1.05f, 1.25f, 0.45f), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.036f * hs, 10, 8), 2, 0xFF22D3EE, Vec3(0.066f * hs, 1.835f * h, 0.188f * hs), scale = Vec3(1.05f, 1.25f, 0.45f), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.012f * hs, 6, 6), 2, 0xFFFFFFFF, Vec3(-0.056f * hs, 1.850f * h, 0.204f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.012f * hs, 6, 6), 2, 0xFFFFFFFF, Vec3(0.076f * hs, 1.850f * h, 0.204f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.065f * hs, 0.014f * hs, 0.02f * hs), 2, 0xFF38BDF8, Vec3(0f, 1.76f * h, 0.190f * hs), rigid = true, excludeFromAo = true)
            for (sign in listOf(-1f, 1f)) {
                addPart(PrimitiveMeshFactory.createCylinder(0.052f * hs, 0.052f * hs, 0.06f * hs, 10), 2, 0xFF6366F1, Vec3(sign * 0.205f * hs, 1.83f * h, 0f), rot = Vec3(0f, 0f, 90f), rigid = true)
                addPart(PrimitiveMeshFactory.createCylinder(0.012f * hs, 0.016f * hs, 0.18f * hs, 8), 2, 0xFF94A3B8, Vec3(sign * 0.13f * hs, 2.04f * h, -0.02f * hs), rot = Vec3(0f, 0f, sign * -22f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.028f * hs, 8, 6), 2, 0xFF22D3EE, Vec3(sign * 0.165f * hs, 2.13f * h, -0.02f * hs), rigid = true, excludeFromAo = true)
            }
        } else if (p.isKnight) {
            addPart(PrimitiveMeshFactory.createUvSphere(0.21f * hs, 16, 12), 2, 0xFFCBD5E1, Vec3(0f, 1.84f * h, -0.01f * hs), scale = Vec3(0.98f, 1.08f, 1.06f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.22f * hs, 0.042f * hs, 0.08f * hs), 2, 0xFF0F172A, Vec3(0f, 1.84f * h, 0.175f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.036f * hs, 0.13f * hs, 0.08f * hs), 2, 0xFF0F172A, Vec3(0f, 1.78f * h, 0.175f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.018f * hs, 6, 6), 2, 0xFF38BDF8, Vec3(-0.055f * hs, 1.84f * h, 0.198f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.018f * hs, 6, 6), 2, 0xFF38BDF8, Vec3(0.055f * hs, 1.84f * h, 0.198f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createTorus(0.185f * hs, 0.022f * hs, 14, 8), 2, 0xFFFACC15, Vec3(0f, 1.91f * h, 0f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.05f * hs, 0.16f * hs, 0.34f * hs), 2, p.accent, Vec3(0f, 2.04f * h, -0.03f * hs), rot = Vec3(-12f, 0f, 0f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.075f * hs, 10, 8), 2, p.accent, Vec3(0f, 2.02f * h, -0.22f * hs), scale = Vec3(0.65f, 1.15f, 1.45f), rigid = true)
        } else if (p.isMannequin) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.25f * hs, 0.072f * hs, 0.08f * hs), 2, 0xFF0F172A, Vec3(0f, 1.83f * h, 0.155f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.21f * hs, 0.036f * hs, 0.04f * hs), 2, 0xFF22D3EE, Vec3(0f, 1.83f * h, 0.182f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.045f * hs, 0.14f * hs, 0.28f * hs), 2, p.shirt, Vec3(0f, 1.98f * h, -0.01f * hs), rigid = true)
            addPart(PrimitiveMeshFactory.createCylinder(0.042f * hs, 0.042f * hs, 0.05f * hs, 10), 2, 0xFF22D3EE, Vec3(-0.18f * hs, 1.82f * h, 0f), rot = Vec3(0f, 0f, 90f), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createCylinder(0.042f * hs, 0.042f * hs, 0.05f * hs, 10), 2, 0xFF22D3EE, Vec3(0.18f * hs, 1.82f * h, 0f), rot = Vec3(0f, 0f, 90f), rigid = true, excludeFromAo = true)
        } else {
            // Expressive stylized Pixar eyes (excluded from Vertex AO so sclera & dual catchlights sparkle cleanly)
            addPart(PrimitiveMeshFactory.createUvSphere(0.032f * hs, 10, 8), 2, 0xFFF8FAFC, Vec3(-0.062f * hs, 1.825f * h, 0.162f * hs), scale = Vec3(1.08f, 0.92f, 0.55f), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.032f * hs, 10, 8), 2, 0xFFF8FAFC, Vec3(0.062f * hs, 1.825f * h, 0.162f * hs), scale = Vec3(1.08f, 0.92f, 0.55f), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.019f * hs, 8, 6), 2, p.eyeColor, Vec3(-0.062f * hs, 1.825f * h, 0.178f * hs), scale = Vec3(1f, 1.05f, 0.6f), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.019f * hs, 8, 6), 2, p.eyeColor, Vec3(0.062f * hs, 1.825f * h, 0.178f * hs), scale = Vec3(1f, 1.05f, 0.6f), rigid = true, excludeFromAo = true)
            // Primary upper-right & secondary lower-left Pixar catchlight sparkles
            addPart(PrimitiveMeshFactory.createUvSphere(0.0075f * hs, 6, 4), 2, 0xFFFFFFFF, Vec3(-0.0535f * hs, 1.8345f * h, 0.190f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.0075f * hs, 6, 4), 2, 0xFFFFFFFF, Vec3(0.0705f * hs, 1.8345f * h, 0.190f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.0042f * hs, 6, 4), 2, 0xFFE2E8F0, Vec3(-0.0695f * hs, 1.8185f * h, 0.190f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.0042f * hs, 6, 4), 2, 0xFFE2E8F0, Vec3(0.0545f * hs, 1.8185f * h, 0.190f * hs), rigid = true, excludeFromAo = true)
            // Subtle upper lash rim + eyebrows & sculpted nose bridge
            addPart(PrimitiveMeshFactory.createCube(1f, 0.066f * hs, 0.008f * hs, 0.014f * hs), 2, 0xFF1A1412, Vec3(-0.062f * hs, 1.852f * h, 0.176f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.066f * hs, 0.008f * hs, 0.014f * hs), 2, 0xFF1A1412, Vec3(0.062f * hs, 1.852f * h, 0.176f * hs), rigid = true, excludeFromAo = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.062f * hs, 0.015f * hs, 0.022f * hs), 2, p.hair, Vec3(-0.064f * hs, 1.874f * h, 0.170f * hs), rot = Vec3(0f, 0f, 6f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.062f * hs, 0.015f * hs, 0.022f * hs), 2, p.hair, Vec3(0.064f * hs, 1.874f * h, 0.170f * hs), rot = Vec3(0f, 0f, -6f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.022f * hs, 10, 8), 2, darkenColor(p.skin, 0.94f), Vec3(0f, 1.785f * h, 0.186f * hs), scale = Vec3(0.82f, 1.25f, 1.15f), rigid = true)
            if (p.isFemale) {
                addPart(PrimitiveMeshFactory.createUvSphere(0.026f * hs, 6, 6), 2, 0xFFE58A8A, Vec3(-0.102f * hs, 1.770f * h, 0.148f * hs), scale = Vec3(1.1f, 0.58f, 0.42f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.026f * hs, 6, 6), 2, 0xFFE58A8A, Vec3(0.102f * hs, 1.770f * h, 0.148f * hs), scale = Vec3(1.1f, 0.58f, 0.42f), rigid = true)
            }
            addPart(
                PrimitiveMeshFactory.createUvSphere(0.028f * hs, 8, 6),
                bone = 2,
                color = if (p.isFemale) 0xFFD96B78 else darkenColor(p.skin, 0.74f),
                pos = Vec3(0f, 1.720f * h, 0.168f * hs),
                scale = Vec3(1.45f, 0.36f, 0.45f),
                rigid = true
            )
            if (p.hasMustache) {
                addPart(PrimitiveMeshFactory.createCube(1f, 0.056f * hs, 0.021f * hs, 0.026f * hs), 2, p.hair, Vec3(-0.030f * hs, 1.748f * h, 0.180f * hs), rot = Vec3(0f, 0f, 12f), rigid = true)
                addPart(PrimitiveMeshFactory.createCube(1f, 0.056f * hs, 0.021f * hs, 0.026f * hs), 2, p.hair, Vec3(0.030f * hs, 1.748f * h, 0.180f * hs), rot = Vec3(0f, 0f, -12f), rigid = true)
            }
            if (p.hasBeard) {
                addPart(PrimitiveMeshFactory.createUvSphere(0.112f * hs, 12, 8), 2, p.hair, Vec3(0f, 1.688f * h, 0.098f * hs), scale = Vec3(1.06f, 0.84f, 0.82f), rigid = true)
            }

            // Sculpted Hairstyles
            if (p.isFemale) {
                addPart(PrimitiveMeshFactory.createUvSphere(0.194f * hs, 16, 12), 2, p.hair, Vec3(0f, 1.858f * h, -0.022f * hs), scale = Vec3(1.01f, 1.02f, 1.02f), rigid = true)
                addPart(PrimitiveMeshFactory.createCapsule(0.052f * hs, 0.18f * h, 10), 2, p.hair, Vec3(-0.156f * hs, 1.76f * h, -0.02f * hs), rigid = true)
                addPart(PrimitiveMeshFactory.createCapsule(0.052f * hs, 0.18f * h, 10), 2, p.hair, Vec3(0.156f * hs, 1.76f * h, -0.02f * hs), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.092f * hs, 12, 8), 2, p.hair, Vec3(0f, 1.83f * h, -0.196f * hs), rigid = true)
                addPart(PrimitiveMeshFactory.createTorus(0.066f * hs, 0.017f * hs, 12, 6), 2, p.accent, Vec3(0f, 1.83f * h, -0.154f * hs), rot = Vec3(90f, 0f, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createCube(1f, 0.195f * hs, 0.062f * hs, 0.088f * hs), 2, p.hair, Vec3(-0.02f * hs, 1.942f * h, 0.115f * hs), rot = Vec3(0f, 0f, 8f), rigid = true)
            } else {
                addPart(PrimitiveMeshFactory.createUvSphere(0.190f * hs, 16, 12), 2, p.hair, Vec3(0f, 1.865f * h, -0.026f * hs), scale = Vec3(1.0f, 0.96f, 0.98f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.144f * hs, 12, 8), 2, p.hair, Vec3(0.02f * hs, 1.948f * h, 0.028f * hs), scale = Vec3(1.14f, 0.54f, 1.04f), rigid = true)
            }
        }

        // === 3..6: CONTINUOUS TAPERED ARMS WITH SMOOTH SHOULDER/ELBOW/WRIST SKINNING + SHAPED HANDS ===
        val upperSleeveCol = p.shirt
        val forearmCol = if (p.shortSleeves) p.skin else if (p.isMannequin && !p.isCyberBot) 0xFF1E293B else if (p.isKnight) 0xFFCBD5E1 else p.shirt
        val handCol = if (p.isMannequin) p.accent else if (p.isKnight) 0xFF94A3B8 else p.skin

        for ((xSign, upperBone, foreBone, armSmooth) in listOf(
            Quad4(-1f, 3, 4, leftArmSmooth),
            Quad4(1f, 5, 6, rightArmSmooth)
        )) {
            val ax = xSign * 0.34f * tw
            val shoulderIn = xSign * 0.285f * tw
            if (upperSleeveCol == forearmCol) {
                // Single seamless arm mesh from deltoid through 3-ring elbow bend down to wrist
                val fullArm = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(0.86f * h, 0.044f * lt, 0.038f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(0.95f * h, 0.054f * lt, 0.050f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.06f * h, 0.062f * lt, 0.058f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.13f * h, 0.060f * lt, 0.058f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.16f * h, 0.062f * lt, 0.060f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.19f * h, 0.063f * lt, 0.061f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.31f * h, 0.072f * lt, 0.070f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.44f * h, 0.080f * lt, 0.078f * lt, offsetX = ax * 0.96f),
                        PrimitiveMeshFactory.LoftRing(1.50f * h, 0.076f * lt, 0.074f * lt, offsetX = shoulderIn),
                        PrimitiveMeshFactory.LoftRing(1.53f * h, 0.048f * lt, 0.048f * lt, offsetX = shoulderIn)
                    ),
                    radialSegments = 14
                )
                addPart(fullArm, bone = upperBone, color = upperSleeveCol, smoothBones = armSmooth)
            } else {
                // Two-tone sleeve + forearm meeting seamlessly at the elbow with shared smooth skinning
                val upperArmLoft = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(1.17f * h, 0.064f * lt, 0.062f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.22f * h, 0.068f * lt, 0.066f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.33f * h, 0.074f * lt, 0.072f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.45f * h, 0.082f * lt, 0.078f * lt, offsetX = ax * 0.96f),
                        PrimitiveMeshFactory.LoftRing(1.51f * h, 0.074f * lt, 0.072f * lt, offsetX = shoulderIn),
                        PrimitiveMeshFactory.LoftRing(1.53f * h, 0.046f * lt, 0.046f * lt, offsetX = shoulderIn)
                    ),
                    radialSegments = 14
                )
                val forearmLoft = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(0.86f * h, 0.044f * lt, 0.038f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(0.96f * h, 0.055f * lt, 0.050f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.07f * h, 0.061f * lt, 0.057f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.14f * h, 0.060f * lt, 0.058f * lt, offsetX = ax),
                        PrimitiveMeshFactory.LoftRing(1.18f * h, 0.061f * lt, 0.059f * lt, offsetX = ax)
                    ),
                    radialSegments = 14
                )
                addPart(upperArmLoft, bone = upperBone, color = upperSleeveCol, smoothBones = armSmooth)
                addPart(forearmLoft, bone = foreBone, color = forearmCol, smoothBones = armSmooth)
            }

            // Sculpted Hand (tapered wrist -> palm -> rounded fingertip block + opposable thumb)
            val handLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.735f * h, 0.022f * lt, 0.038f * lt, offsetX = ax, offsetZ = 0.018f),
                    PrimitiveMeshFactory.LoftRing(0.775f * h, 0.030f * lt, 0.048f * lt, offsetX = ax, offsetZ = 0.014f),
                    PrimitiveMeshFactory.LoftRing(0.825f * h, 0.036f * lt, 0.052f * lt, offsetX = ax, offsetZ = 0.008f),
                    PrimitiveMeshFactory.LoftRing(0.865f * h, 0.042f * lt, 0.038f * lt, offsetX = ax, offsetZ = 0.002f)
                ),
                radialSegments = 12
            )
            addPart(handLoft, bone = foreBone, color = handCol, smoothBones = intArrayOf(upperBone, foreBone))
            addPart(
                PrimitiveMeshFactory.createCapsule(0.016f * lt, 0.044f * h, 8),
                bone = foreBone,
                color = handCol,
                pos = Vec3(ax - xSign * 0.032f * lt, 0.815f * h, 0.042f),
                rot = Vec3(24f, 0f, xSign * 24f),
                rigid = true
            )
        }

        if (p.isMannequin) {
            addPart(PrimitiveMeshFactory.createTorus(0.066f * lt, 0.015f, 12, 8), 4, 0xFF22D3EE, Vec3(-0.34f * tw, 1.15f * h, 0f), smoothBones = leftArmSmooth)
            addPart(PrimitiveMeshFactory.createTorus(0.066f * lt, 0.015f, 12, 8), 6, 0xFF22D3EE, Vec3(0.34f * tw, 1.15f * h, 0f), smoothBones = rightArmSmooth)
            addPart(PrimitiveMeshFactory.createTorus(0.054f * lt, 0.013f, 10, 6), 4, 0xFF22D3EE, Vec3(-0.34f * tw, 0.88f * h, 0f), rigid = true)
            addPart(PrimitiveMeshFactory.createTorus(0.054f * lt, 0.013f, 10, 6), 6, 0xFF22D3EE, Vec3(0.34f * tw, 0.88f * h, 0f), rigid = true)
        } else if (p.hasChestArmor) {
            addPart(PrimitiveMeshFactory.createCylinder(0.062f * lt, 0.064f * lt, 0.075f * h, 12), 4, p.accent, Vec3(-0.34f * tw, 0.90f * h, 0f), smoothBones = intArrayOf(3, 4))
            addPart(PrimitiveMeshFactory.createCylinder(0.062f * lt, 0.064f * lt, 0.075f * h, 12), 6, p.accent, Vec3(0.34f * tw, 0.90f * h, 0f), smoothBones = intArrayOf(5, 6))
        }
        if (p.isKnight) {
            addPart(PrimitiveMeshFactory.createCylinder(0.018f, 0.018f, 0.22f * h, 8), 6, 0xFF451A03, Vec3(0.36f * tw, 0.78f * h, 0.14f), rot = Vec3(85f, 0f, 0f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.032f, 8, 6), 6, 0xFFFACC15, Vec3(0.36f * tw, 0.77f * h, 0.03f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.22f, 0.032f, 0.04f), 6, 0xFFFACC15, Vec3(0.36f * tw, 0.79f * h, 0.24f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.058f, 0.022f, 0.72f * h), 6, 0xFFE2E8F0, Vec3(0.36f * tw, 0.81f * h, 0.62f), rigid = true)
            addPart(PrimitiveMeshFactory.createCylinder(0.006f, 0.036f, 0.16f * h, 6), 6, 0xFFF8FAFC, Vec3(0.36f * tw, 0.82f * h, 1.04f), rot = Vec3(90f, 0f, 0f), rigid = true)
        }

        // === 7..10: CONTINUOUS SCULPTED LEGS (THIGH -> 3-RING KNEE -> CALF -> ANKLE) + SHAPED SHOES ===
        val thighCol = if (p.hasSkirt) p.skin else p.pants
        val shinCol = if (p.hasSkirt) 0xFFF8FAFC else if (p.isKnight) 0xFF94A3B8 else p.pants

        for ((xSign, thighBone, shinBone, legSmooth) in listOf(
            Quad4(-1f, 7, 8, leftLegSmooth),
            Quad4(1f, 9, 10, rightLegSmooth)
        )) {
            val lx = xSign * 0.145f * tw
            if (thighCol == shinCol) {
                val fullLeg = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(0.08f * h, 0.056f * lt, 0.060f * lt, offsetX = lx),
                        PrimitiveMeshFactory.LoftRing(0.18f * h, 0.064f * lt, 0.068f * lt, offsetX = lx, backBulge = 0.012f * lt),
                        PrimitiveMeshFactory.LoftRing(0.30f * h, 0.074f * lt, 0.078f * lt, offsetX = lx, backBulge = 0.020f * lt),
                        PrimitiveMeshFactory.LoftRing(0.41f * h, 0.072f * lt, 0.075f * lt, offsetX = lx, frontBulge = 0.012f * lt),
                        PrimitiveMeshFactory.LoftRing(0.44f * h, 0.074f * lt, 0.076f * lt, offsetX = lx, frontBulge = 0.015f * lt),
                        PrimitiveMeshFactory.LoftRing(0.48f * h, 0.076f * lt, 0.078f * lt, offsetX = lx, frontBulge = 0.010f * lt),
                        PrimitiveMeshFactory.LoftRing(0.64f * h, 0.092f * lt, 0.095f * lt, offsetX = lx, frontBulge = 0.010f * lt, backBulge = 0.012f * lt),
                        PrimitiveMeshFactory.LoftRing(0.80f * h, 0.104f * lt, 0.105f * lt, offsetX = lx * 0.96f, backBulge = 0.014f * lt),
                        PrimitiveMeshFactory.LoftRing(0.88f * h, 0.098f * lt, 0.098f * lt, offsetX = lx * 0.90f)
                    ),
                    radialSegments = 14
                )
                addPart(fullLeg, bone = thighBone, color = thighCol, smoothBones = legSmooth)
            } else {
                val thighLoft = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(0.43f * h, 0.074f * lt, 0.076f * lt, offsetX = lx, frontBulge = 0.014f * lt),
                        PrimitiveMeshFactory.LoftRing(0.48f * h, 0.078f * lt, 0.080f * lt, offsetX = lx),
                        PrimitiveMeshFactory.LoftRing(0.65f * h, 0.092f * lt, 0.094f * lt, offsetX = lx, frontBulge = 0.008f * lt),
                        PrimitiveMeshFactory.LoftRing(0.80f * h, 0.102f * lt, 0.102f * lt, offsetX = lx * 0.96f),
                        PrimitiveMeshFactory.LoftRing(0.88f * h, 0.096f * lt, 0.096f * lt, offsetX = lx * 0.90f)
                    ),
                    radialSegments = 14
                )
                val shinLoft = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(0.08f * h, 0.056f * lt, 0.060f * lt, offsetX = lx),
                        PrimitiveMeshFactory.LoftRing(0.18f * h, 0.064f * lt, 0.068f * lt, offsetX = lx, backBulge = 0.012f * lt),
                        PrimitiveMeshFactory.LoftRing(0.30f * h, 0.074f * lt, 0.078f * lt, offsetX = lx, backBulge = 0.020f * lt),
                        PrimitiveMeshFactory.LoftRing(0.40f * h, 0.072f * lt, 0.074f * lt, offsetX = lx, frontBulge = 0.010f * lt),
                        PrimitiveMeshFactory.LoftRing(0.45f * h, 0.075f * lt, 0.077f * lt, offsetX = lx, frontBulge = 0.014f * lt)
                    ),
                    radialSegments = 14
                )
                addPart(thighLoft, bone = thighBone, color = thighCol, smoothBones = legSmooth)
                addPart(shinLoft, bone = shinBone, color = shinCol, smoothBones = legSmooth)
            }

            // Sculpted shoe / boot with contoured ankle collar, rounded vamp & dark outsole
            val shoeUpper = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.024f * h, 0.068f * lt, 0.118f * lt, offsetX = lx, offsetZ = 0.048f, frontBulge = 0.028f * lt),
                    PrimitiveMeshFactory.LoftRing(0.062f * h, 0.064f * lt, 0.106f * lt, offsetX = lx, offsetZ = 0.036f, frontBulge = 0.016f * lt),
                    PrimitiveMeshFactory.LoftRing(0.100f * h, 0.060f * lt, 0.066f * lt, offsetX = lx, offsetZ = 0.004f)
                ),
                radialSegments = 14
            )
            addPart(shoeUpper, bone = shinBone, color = p.shoes, rigid = true)
            val soleLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.002f * h, 0.072f * lt, 0.126f * lt, offsetX = lx, offsetZ = 0.050f, frontBulge = 0.030f * lt),
                    PrimitiveMeshFactory.LoftRing(0.026f * h, 0.071f * lt, 0.123f * lt, offsetX = lx, offsetZ = 0.050f, frontBulge = 0.028f * lt)
                ),
                radialSegments = 14
            )
            addPart(soleLoft, bone = shinBone, color = 0xFF11141C, rigid = true)
        }

        if (p.isMannequin) {
            addPart(PrimitiveMeshFactory.createTorus(0.080f * lt, 0.016f, 12, 8), 8, 0xFF22D3EE, Vec3(-0.145f * tw, 0.44f * h, 0f), smoothBones = leftLegSmooth)
            addPart(PrimitiveMeshFactory.createTorus(0.080f * lt, 0.016f, 12, 8), 10, 0xFF22D3EE, Vec3(0.145f * tw, 0.44f * h, 0f), smoothBones = rightLegSmooth)
        } else if (p.isKnight) {
            addPart(PrimitiveMeshFactory.createUvSphere(0.084f * lt, 10, 8), 8, 0xFFFACC15, Vec3(-0.145f * tw, 0.45f * h, 0.04f), scale = Vec3(0.85f, 0.85f, 0.55f), smoothBones = leftLegSmooth)
            addPart(PrimitiveMeshFactory.createUvSphere(0.084f * lt, 10, 8), 10, 0xFFFACC15, Vec3(0.145f * tw, 0.45f * h, 0.04f), scale = Vec3(0.85f, 0.85f, 0.55f), smoothBones = rightLegSmooth)
        }

        // === ACCESSORIES ATTACHED TO REAL SKELETON BONES ===
        if (!p.isCyberBot && !p.isKnight) when (spec.accessory) {
            AccessoryKind.TURBAN -> {
                addPart(PrimitiveMeshFactory.createTorus(0.165f * hs, 0.072f * hs, 16, 10), 2, p.shirt, Vec3(0f, 1.94f * h, -0.01f), rot = Vec3(-8f, 0f, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createTorus(0.145f * hs, 0.055f * hs, 14, 8), 2, p.accent, Vec3(0f, 1.985f * h, -0.01f), rot = Vec3(10f, 0f, 14f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.155f * hs, 12, 8), 2, p.shirt, Vec3(0f, 2.00f * h, -0.01f), scale = Vec3(1.04f, 0.72f, 1.04f), rigid = true)
                addPart(PrimitiveMeshFactory.createCylinder(0.012f, 0.045f * hs, 0.14f * h, 8), 2, 0xFFFACC15, Vec3(0f, 2.09f * h, 0.13f * hs), rot = Vec3(15f, 0f, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.034f * hs, 8, 6), 2, 0xFF22D3EE, Vec3(0f, 2.01f * h, 0.165f * hs), rigid = true)
            }
            AccessoryKind.CAP -> {
                addPart(PrimitiveMeshFactory.createCylinder(0.20f * hs, 0.18f * hs, 0.11f * h, 14), 2, p.shirt, Vec3(0f, 1.97f * h, -0.01f), rigid = true)
                addPart(PrimitiveMeshFactory.createCylinder(0.185f * hs, 0.185f * hs, 0.035f * h, 14), 2, 0xFFB91C1C, Vec3(0f, 1.925f * h, -0.01f), rigid = true)
                addPart(PrimitiveMeshFactory.createCube(1f, 0.27f * hs, 0.025f * h, 0.17f * hs), 2, 0xFF181A22, Vec3(0f, 1.91f * h, 0.155f * hs), rot = Vec3(10f, 0f, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.032f * hs, 8, 6), 2, 0xFFFACC15, Vec3(0f, 1.975f * h, 0.185f * hs), rigid = true)
                if (p.hasPoliceBelt) {
                    addPart(PrimitiveMeshFactory.createCube(1f, 0.082f * hs, 0.048f * hs, 0.025f * hs), 2, 0xFF0F172A, Vec3(-0.062f * hs, 1.825f * h, 0.186f * hs), rigid = true)
                    addPart(PrimitiveMeshFactory.createCube(1f, 0.082f * hs, 0.048f * hs, 0.025f * hs), 2, 0xFF0F172A, Vec3(0.062f * hs, 1.825f * h, 0.186f * hs), rigid = true)
                    addPart(PrimitiveMeshFactory.createCube(1f, 0.22f * hs, 0.012f * hs, 0.02f * hs), 2, 0xFFFACC15, Vec3(0f, 1.848f * h, 0.187f * hs), rigid = true)
                }
            }
            AccessoryKind.CROWN -> {
                addPart(PrimitiveMeshFactory.createCylinder(0.205f * hs, 0.185f * hs, 0.11f * h, 12), 2, 0xFFF59E0B, Vec3(0f, 1.97f * h, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createCylinder(0.145f * hs, 0.19f * hs, 0.11f * h, 10), 2, 0xFFD97706, Vec3(0f, 2.07f * h, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createCylinder(0.015f, 0.09f * hs, 0.14f * h, 8), 2, 0xFFFACC15, Vec3(0f, 2.18f * h, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.042f * hs, 8, 6), 2, p.accent, Vec3(0f, 1.98f * h, 0.195f * hs), rigid = true)
                addPart(PrimitiveMeshFactory.createCube(1f, 0.10f * hs, 0.15f * h, 0.03f), 2, 0xFFFACC15, Vec3(-0.21f * hs, 1.94f * h, -0.02f), rot = Vec3(0f, 0f, 24f), rigid = true)
                addPart(PrimitiveMeshFactory.createCube(1f, 0.10f * hs, 0.15f * h, 0.03f), 2, 0xFFFACC15, Vec3(0.21f * hs, 1.94f * h, -0.02f), rot = Vec3(0f, 0f, -24f), rigid = true)
            }
            AccessoryKind.CAPE -> {
                addPart(PrimitiveMeshFactory.createCube(1f, 0.56f * tw, 0.94f * h, 0.04f), 1, darkenColor(p.shirt, 0.78f), Vec3(0f, 1.08f * h, -0.20f * tw), rot = Vec3(8f, 0f, 0f), smoothBones = intArrayOf(0, 1))
                addPart(PrimitiveMeshFactory.createCube(1f, 0.58f * tw, 0.06f * h, 0.045f), 1, p.accent, Vec3(0f, 0.62f * h, -0.27f * tw), rot = Vec3(8f, 0f, 0f), smoothBones = intArrayOf(0, 1))
                addPart(PrimitiveMeshFactory.createUvSphere(0.038f * tw, 8, 6), 1, p.accent, Vec3(-0.18f * tw, 1.52f * h, 0.12f * tw), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.038f * tw, 8, 6), 1, p.accent, Vec3(0.18f * tw, 1.52f * h, 0.12f * tw), rigid = true)
            }
            AccessoryKind.BACKPACK -> {
                addPart(PrimitiveMeshFactory.createCube(1f, 0.34f * tw, 0.42f * h, 0.18f), 1, p.accent, Vec3(0f, 1.32f * h, -0.21f * tw), rigid = true)
                addPart(PrimitiveMeshFactory.createCube(1f, 0.26f * tw, 0.18f * h, 0.08f), 1, lightenColor(p.accent, 1.18f), Vec3(0f, 1.24f * h, -0.31f * tw), rigid = true)
                addPart(PrimitiveMeshFactory.createCube(1f, 0.045f * tw, 0.38f * h, 0.24f * tw), 1, 0xFF1E293B, Vec3(-0.15f * tw, 1.38f * h, -0.02f), smoothBones = intArrayOf(0, 1))
                addPart(PrimitiveMeshFactory.createCube(1f, 0.045f * tw, 0.38f * h, 0.24f * tw), 1, 0xFF1E293B, Vec3(0.15f * tw, 1.38f * h, -0.02f), smoothBones = intArrayOf(0, 1))
            }
            AccessoryKind.STAFF -> {
                addPart(PrimitiveMeshFactory.createCylinder(0.028f, 0.032f, 1.72f * h, 10), 6, 0xFF6B3E1E, Vec3(0.41f * tw, 0.88f * h, 0.12f), rigid = true)
                addPart(PrimitiveMeshFactory.createCylinder(0.038f, 0.038f, 0.08f * h, 10), 6, 0xFFF59E0B, Vec3(0.41f * tw, 1.66f * h, 0.12f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.075f, 10, 8), 6, 0xFFFACC15, Vec3(0.41f * tw, 1.78f * h, 0.12f), rigid = true)
            }
            AccessoryKind.GLASSES -> {
                addPart(PrimitiveMeshFactory.createTorus(0.040f * hs, 0.008f * hs, 12, 6), 2, 0xFF1E293B, Vec3(-0.062f * hs, 1.825f * h, 0.188f * hs), rot = Vec3(90f, 0f, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createTorus(0.040f * hs, 0.008f * hs, 12, 6), 2, 0xFF1E293B, Vec3(0.062f * hs, 1.825f * h, 0.188f * hs), rot = Vec3(90f, 0f, 0f), rigid = true)
                addPart(PrimitiveMeshFactory.createCube(1f, 0.042f * hs, 0.010f * hs, 0.014f * hs), 2, 0xFF1E293B, Vec3(0f, 1.830f * h, 0.189f * hs), rigid = true)
            }
            AccessoryKind.NONE -> Unit
        }

        val mesh = PrimitiveMeshFactory.mergeColoredSkinnedMeshes(parts, skeleton)
        return SceneNode(
            name = spec.name,
            nodeType = NodeType.CHARACTER,
            primitiveKind = PrimitiveKind.CUSTOM,
            mesh = mesh,
            material = MaterialData(
                name = "${spec.costume.label} Mat",
                baseColor = spec.primaryColor,
                roughness = when {
                    p.isCyberBot -> 0.18f
                    p.isKnight -> 0.24f
                    p.isMannequin -> 0.28f
                    else -> spec.roughness
                },
                metallic = when {
                    p.isCyberBot -> 0.45f
                    p.isKnight -> 0.78f
                    p.isMannequin -> 0.55f
                    else -> spec.metallic
                },
                subsurface = when {
                    p.isCyberBot || p.isKnight || p.isMannequin -> 0.0f
                    else -> 0.28f
                }
            ),
            skeleton = skeleton,
            categoryTag = spec.category.name
        )
    }

    private data class Quad4<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    private fun buildBird(spec: CharacterBuildSpec): SceneNode {
        val skeleton = SkeletonData(
            listOf(
                BoneNode("hips", "Body", null, Vec3(0f, 0.72f, 0f), 0.35f),
                BoneNode("head", "Head", "hips", Vec3(0f, 0.24f, 0.38f), 0.26f),
                BoneNode("l_upper_arm", "Left Wing", "hips", Vec3(-0.22f, 0.10f, 0f), 0.65f),
                BoneNode("r_upper_arm", "Right Wing", "hips", Vec3(0.22f, 0.10f, 0f), 0.65f)
            )
        )
        val featherMain = spec.primaryColor
        val featherDark = darkenColor(featherMain, 0.58f)
        val beakGold = spec.secondaryColor
        val headWhite = 0xFFF8FAFC

        val parts = mutableListOf<PrimitiveMeshFactory.ColoredSkinnedPart>()
        fun addPart(
            mesh: MeshData,
            bone: Int,
            color: Long,
            pos: Vec3 = Vec3.ZERO,
            rot: Vec3 = Vec3.ZERO,
            scale: Vec3 = Vec3.ONE,
            smoothBones: IntArray? = null,
            rigid: Boolean = false
        ) {
            var m = mesh
            if (scale != Vec3.ONE) m = PrimitiveMeshFactory.scaleMesh(m, scale)
            if (rot != Vec3.ZERO) m = PrimitiveMeshFactory.rotateMesh(m, rot)
            if (pos != Vec3.ZERO) m = PrimitiveMeshFactory.translateMesh(m, pos)
            parts += PrimitiveMeshFactory.ColoredSkinnedPart(m, bone, color, smoothBones, rigid)
        }

        // Aerodynamic sculpted avian torso loft (built along +Y then rotated forward)
        val bodyLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(-0.42f, 0.08f, 0.07f),
                PrimitiveMeshFactory.LoftRing(-0.26f, 0.19f, 0.17f),
                PrimitiveMeshFactory.LoftRing(-0.04f, 0.26f, 0.25f, frontBulge = 0.03f),
                PrimitiveMeshFactory.LoftRing(0.18f, 0.25f, 0.24f, frontBulge = 0.04f),
                PrimitiveMeshFactory.LoftRing(0.36f, 0.18f, 0.17f),
                PrimitiveMeshFactory.LoftRing(0.45f, 0.10f, 0.10f)
            ),
            radialSegments = 16
        )
        addPart(bodyLoft, 0, featherMain, Vec3(0f, 0.72f, 0.02f), rot = Vec3(76f, 0f, 0f), smoothBones = intArrayOf(0, 1, 2, 3))

        // White feathered neck ruff loft smoothly blending body (0) and head (1)
        val neckLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(0.78f, 0.175f, 0.165f, offsetZ = 0.22f),
                PrimitiveMeshFactory.LoftRing(0.88f, 0.148f, 0.145f, offsetZ = 0.29f),
                PrimitiveMeshFactory.LoftRing(0.97f, 0.135f, 0.142f, offsetZ = 0.34f),
                PrimitiveMeshFactory.LoftRing(1.06f, 0.142f, 0.165f, offsetZ = 0.37f, frontBulge = 0.02f),
                PrimitiveMeshFactory.LoftRing(1.13f, 0.105f, 0.120f, offsetZ = 0.36f),
                PrimitiveMeshFactory.LoftRing(1.17f, 0.048f, 0.056f, offsetZ = 0.35f)
            ),
            radialSegments = 16
        )
        addPart(neckLoft, 1, headWhite, smoothBones = intArrayOf(0, 1))

        // Fierce eyes & hooked golden eagle beak (rigid to head bone)
        addPart(PrimitiveMeshFactory.createUvSphere(0.028f, 8, 6), 1, 0xFFFACC15, Vec3(-0.11f, 1.04f, 0.44f), rigid = true)
        addPart(PrimitiveMeshFactory.createUvSphere(0.028f, 8, 6), 1, 0xFFFACC15, Vec3(0.11f, 1.04f, 0.44f), rigid = true)
        addPart(PrimitiveMeshFactory.createUvSphere(0.016f, 6, 6), 1, 0xFF0F172A, Vec3(-0.12f, 1.04f, 0.46f), rigid = true)
        addPart(PrimitiveMeshFactory.createUvSphere(0.016f, 6, 6), 1, 0xFF0F172A, Vec3(0.12f, 1.04f, 0.46f), rigid = true)
        val beakLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(0.00f, 0.064f, 0.056f),
                PrimitiveMeshFactory.LoftRing(0.10f, 0.046f, 0.042f, offsetZ = -0.01f),
                PrimitiveMeshFactory.LoftRing(0.19f, 0.022f, 0.026f, offsetZ = -0.045f),
                PrimitiveMeshFactory.LoftRing(0.24f, 0.006f, 0.008f, offsetZ = -0.088f)
            ),
            radialSegments = 10
        )
        addPart(beakLoft, 1, beakGold, Vec3(0f, 1.01f, 0.49f), rot = Vec3(88f, 0f, 0f), rigid = true)

        // Sculpted airfoil wings smoothly skinned at shoulder joints (left = 2, right = 3)
        val wingLoftBase = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(0.00f, 0.068f, 0.21f),
                PrimitiveMeshFactory.LoftRing(0.28f, 0.054f, 0.22f, offsetZ = 0.02f),
                PrimitiveMeshFactory.LoftRing(0.60f, 0.040f, 0.19f, offsetZ = -0.02f),
                PrimitiveMeshFactory.LoftRing(0.92f, 0.026f, 0.14f, offsetZ = -0.09f),
                PrimitiveMeshFactory.LoftRing(1.12f, 0.014f, 0.07f, offsetZ = -0.16f)
            ),
            radialSegments = 12
        )
        for ((sign, bone) in listOf(-1f to 2, 1f to 3)) {
            val wingSmooth = intArrayOf(0, bone)
            addPart(
                wingLoftBase,
                bone = bone,
                color = featherMain,
                pos = Vec3(sign * 0.19f, 0.80f, 0.04f),
                rot = Vec3(6f, sign * -10f, sign * -76f),
                smoothBones = wingSmooth
            )
            for (f in 0..2) {
                addPart(
                    PrimitiveMeshFactory.createCube(1f, 0.28f, 0.028f, 0.072f),
                    bone, if (f == 1) beakGold else featherDark,
                    Vec3(sign * (1.20f + f * 0.04f), 0.98f - f * 0.04f, -0.06f - f * 0.085f),
                    rot = Vec3(0f, sign * (-26f - f * 10f), sign * 6f),
                    rigid = true
                )
            }
        }

        // Fanned white-tipped tail feathers
        for (t in -2..2) {
            addPart(
                PrimitiveMeshFactory.createCube(1f, 0.095f, 0.032f, 0.44f),
                0, if (t == 0) headWhite else featherMain,
                Vec3(t * 0.075f, 0.67f, -0.52f), rot = Vec3(-8f, t * 11f, 0f), rigid = true
            )
        }

        // Golden legs & talons
        for (sign in listOf(-1f, 1f)) {
            addPart(PrimitiveMeshFactory.createCylinder(0.036f, 0.028f, 0.24f, 10), 0, beakGold, Vec3(sign * 0.11f, 0.40f, 0.02f), rigid = true)
            addPart(PrimitiveMeshFactory.createCube(1f, 0.09f, 0.032f, 0.14f), 0, beakGold, Vec3(sign * 0.11f, 0.27f, 0.06f), rigid = true)
        }

        return SceneNode(
            name = spec.name,
            nodeType = NodeType.CHARACTER,
            mesh = PrimitiveMeshFactory.mergeColoredSkinnedMeshes(parts, skeleton),
            material = MaterialData(name = "${spec.name} Feather", baseColor = spec.primaryColor, roughness = 0.78f, metallic = 0.0f),
            skeleton = skeleton,
            categoryTag = spec.category.name
        )
    }

    private fun buildQuadruped(spec: CharacterBuildSpec): SceneNode {
        val skeleton = SkeletonData(
            listOf(
                BoneNode("hips", "Torso", null, Vec3(0f, 0.68f, 0f), 0.45f),
                BoneNode("head", "Head", "hips", Vec3(0f, 0.24f, 0.55f), 0.30f),
                BoneNode("l_thigh", "Front Left Leg", "hips", Vec3(-0.18f, -0.08f, 0.34f), 0.56f),
                BoneNode("r_thigh", "Front Right Leg", "hips", Vec3(0.18f, -0.08f, 0.34f), 0.56f),
                BoneNode("l_shin", "Back Left Leg", "hips", Vec3(-0.18f, -0.08f, -0.34f), 0.56f),
                BoneNode("r_shin", "Back Right Leg", "hips", Vec3(0.18f, -0.08f, -0.34f), 0.56f)
            )
        )
        val isRedPanda = spec.styleId == "char_red_panda"
        val coatMain = spec.primaryColor
        val coatLight = spec.secondaryColor
        val coatDark = if (isRedPanda) 0xFF291711 else darkenColor(coatMain, 0.60f)

        val parts = mutableListOf<PrimitiveMeshFactory.ColoredSkinnedPart>()
        fun addPart(
            mesh: MeshData,
            bone: Int,
            color: Long,
            pos: Vec3 = Vec3.ZERO,
            rot: Vec3 = Vec3.ZERO,
            scale: Vec3 = Vec3.ONE,
            smoothBones: IntArray? = null,
            rigid: Boolean = false
        ) {
            var m = mesh
            if (scale != Vec3.ONE) m = PrimitiveMeshFactory.scaleMesh(m, scale)
            if (rot != Vec3.ZERO) m = PrimitiveMeshFactory.rotateMesh(m, rot)
            if (pos != Vec3.ZERO) m = PrimitiveMeshFactory.translateMesh(m, pos)
            parts += PrimitiveMeshFactory.ColoredSkinnedPart(m, bone, color, smoothBones, rigid)
        }

        if (isRedPanda) {
            // Momo Red Panda — sculpted plush torso loft smoothly blending into head & legs
            val bodyLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(-0.42f, 0.10f, 0.10f),
                    PrimitiveMeshFactory.LoftRing(-0.28f, 0.22f, 0.20f),
                    PrimitiveMeshFactory.LoftRing(0.00f, 0.23f, 0.21f),
                    PrimitiveMeshFactory.LoftRing(0.26f, 0.22f, 0.20f),
                    PrimitiveMeshFactory.LoftRing(0.40f, 0.14f, 0.14f)
                ),
                radialSegments = 16
            )
            addPart(bodyLoft, 0, coatMain, Vec3(0f, 0.62f, 0f), rot = Vec3(90f, 0f, 0f), smoothBones = intArrayOf(0, 1, 2, 3, 4, 5))
            addPart(PrimitiveMeshFactory.createUvSphere(0.18f, 12, 8), 0, coatDark, Vec3(0f, 0.52f, 0.04f), scale = Vec3(0.95f, 0.58f, 1.80f), smoothBones = intArrayOf(0, 2, 3, 4, 5))

            // Rounded adorable head with cream cheeks, eyebrow dots & snout
            addPart(PrimitiveMeshFactory.createUvSphere(0.22f, 16, 12), 1, coatMain, Vec3(0f, 0.88f, 0.48f), scale = Vec3(1.12f, 0.96f, 1.02f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createUvSphere(0.11f, 10, 8), 1, coatLight, Vec3(-0.13f, 0.82f, 0.56f), scale = Vec3(0.95f, 0.78f, 0.85f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.11f, 10, 8), 1, coatLight, Vec3(0.13f, 0.82f, 0.56f), scale = Vec3(0.95f, 0.78f, 0.85f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.095f, 10, 8), 1, coatLight, Vec3(0f, 0.81f, 0.66f), scale = Vec3(1.05f, 0.78f, 0.92f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.042f, 8, 6), 1, 0xFF0F172A, Vec3(0f, 0.84f, 0.75f), rigid = true)
            for (sign in listOf(-1f, 1f)) {
                addPart(PrimitiveMeshFactory.createUvSphere(0.032f, 8, 6), 1, 0xFF0F172A, Vec3(sign * 0.088f, 0.90f, 0.655f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.011f, 6, 4), 1, 0xFFFFFFFF, Vec3(sign * 0.080f, 0.912f, 0.682f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.032f, 6, 6), 1, coatLight, Vec3(sign * 0.086f, 0.965f, 0.64f), scale = Vec3(1.1f, 0.68f, 0.5f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.082f, 10, 8), 1, coatLight, Vec3(sign * 0.17f, 1.07f, 0.45f), scale = Vec3(1.0f, 1.05f, 0.48f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.056f, 8, 6), 1, coatMain, Vec3(sign * 0.165f, 1.06f, 0.47f), scale = Vec3(0.95f, 0.95f, 0.42f), rigid = true)
            }
            val legSpecs = listOf(
                Triple(-0.16f, 0.28f, 2), Triple(0.16f, 0.28f, 3),
                Triple(-0.16f, -0.28f, 4), Triple(0.16f, -0.28f, 5)
            )
            for ((lx, lz, bone) in legSpecs) {
                val legLoft = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(0.08f, 0.058f, 0.062f, offsetX = lx, offsetZ = lz),
                        PrimitiveMeshFactory.LoftRing(0.24f, 0.066f, 0.070f, offsetX = lx, offsetZ = lz),
                        PrimitiveMeshFactory.LoftRing(0.42f, 0.078f, 0.082f, offsetX = lx, offsetZ = lz),
                        PrimitiveMeshFactory.LoftRing(0.56f, 0.086f, 0.088f, offsetX = lx, offsetZ = lz)
                    ),
                    radialSegments = 12
                )
                addPart(legLoft, bone, coatDark, smoothBones = intArrayOf(0, bone))
                addPart(PrimitiveMeshFactory.createUvSphere(0.074f, 10, 8), bone, coatDark, Vec3(lx, 0.065f, lz + 0.04f), scale = Vec3(1.0f, 0.65f, 1.3f), rigid = true)
            }
            for (ring in 0..5) {
                val rColor = if (ring % 2 == 0) coatMain else coatDark
                val rad = 0.115f - ring * 0.008f
                addPart(
                    PrimitiveMeshFactory.createUvSphere(rad, 12, 8),
                    bone = 0,
                    color = rColor,
                    pos = Vec3(0f, 0.62f + ring * 0.032f, -0.46f - ring * 0.125f),
                    scale = Vec3(1.0f, 0.95f, 1.15f),
                    rigid = true
                )
            }
        } else {
            // Muscular Timber Wolf sculpted torso loft (haunches -> tucked waist -> broad chest)
            val wolfBody = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(-0.48f, 0.11f, 0.12f),
                    PrimitiveMeshFactory.LoftRing(-0.34f, 0.19f, 0.21f),
                    PrimitiveMeshFactory.LoftRing(-0.08f, 0.17f, 0.18f),
                    PrimitiveMeshFactory.LoftRing(0.18f, 0.22f, 0.24f),
                    PrimitiveMeshFactory.LoftRing(0.38f, 0.23f, 0.24f),
                    PrimitiveMeshFactory.LoftRing(0.50f, 0.15f, 0.16f)
                ),
                radialSegments = 16
            )
            addPart(wolfBody, 0, coatMain, Vec3(0f, 0.72f, 0f), rot = Vec3(90f, 0f, 0f), smoothBones = intArrayOf(0, 1, 2, 3, 4, 5))
            addPart(PrimitiveMeshFactory.createUvSphere(0.23f, 14, 10), 0, coatLight, Vec3(0f, 0.74f, 0.34f), scale = Vec3(1.02f, 1.04f, 0.92f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createUvSphere(0.15f, 10, 8), 0, coatLight, Vec3(0f, 0.59f, 0.02f), scale = Vec3(0.95f, 0.58f, 2.15f), smoothBones = intArrayOf(0, 2, 3, 4, 5))

            // Sculpted wolf neck & head smoothly skinned to torso
            val neckLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.75f, 0.175f, 0.175f, offsetZ = 0.38f),
                    PrimitiveMeshFactory.LoftRing(0.88f, 0.145f, 0.150f, offsetZ = 0.45f),
                    PrimitiveMeshFactory.LoftRing(0.98f, 0.135f, 0.140f, offsetZ = 0.52f)
                ),
                radialSegments = 14
            )
            addPart(neckLoft, 1, coatMain, smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createUvSphere(0.175f, 16, 12), 1, coatMain, Vec3(0f, 0.99f, 0.56f), scale = Vec3(0.95f, 0.92f, 1.10f), smoothBones = intArrayOf(0, 1))
            addPart(PrimitiveMeshFactory.createUvSphere(0.095f, 10, 8), 1, coatLight, Vec3(-0.12f, 0.94f, 0.55f), scale = Vec3(0.85f, 0.75f, 1.0f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.095f, 10, 8), 1, coatLight, Vec3(0.12f, 0.94f, 0.55f), scale = Vec3(0.85f, 0.75f, 1.0f), rigid = true)
            addPart(PrimitiveMeshFactory.createCylinder(0.064f, 0.105f, 0.24f, 12), 1, coatLight, Vec3(0f, 0.95f, 0.76f), rot = Vec3(92f, 0f, 0f), rigid = true)
            addPart(PrimitiveMeshFactory.createUvSphere(0.044f, 8, 6), 1, 0xFF0F172A, Vec3(0f, 0.97f, 0.88f), rigid = true)
            for (sign in listOf(-1f, 1f)) {
                addPart(PrimitiveMeshFactory.createUvSphere(0.028f, 8, 6), 1, 0xFFF59E0B, Vec3(sign * 0.088f, 1.03f, 0.68f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.015f, 6, 6), 1, 0xFF0F172A, Vec3(sign * 0.092f, 1.03f, 0.70f), rigid = true)
                addPart(PrimitiveMeshFactory.createUvSphere(0.007f, 6, 4), 1, 0xFFFFFFFF, Vec3(sign * 0.086f, 1.04f, 0.712f), rigid = true)
                addPart(PrimitiveMeshFactory.createCylinder(0.01f, 0.065f, 0.19f, 8), 1, coatDark, Vec3(sign * 0.11f, 1.18f, 0.52f), rot = Vec3(-8f, 0f, sign * -12f), rigid = true)
                addPart(PrimitiveMeshFactory.createCylinder(0.008f, 0.038f, 0.12f, 6), 1, coatLight, Vec3(sign * 0.11f, 1.16f, 0.54f), rot = Vec3(-8f, 0f, sign * -12f), rigid = true)
            }

            // Four tapered athletic wolf legs + paws
            val legSpecs = listOf(
                Triple(-0.16f, 0.34f, 2),
                Triple(0.16f, 0.34f, 3),
                Triple(-0.16f, -0.34f, 4),
                Triple(0.16f, -0.34f, 5)
            )
            for ((lx, lz, bone) in legSpecs) {
                val upperLeg = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(0.32f, 0.056f, 0.058f, offsetX = lx, offsetZ = lz),
                        PrimitiveMeshFactory.LoftRing(0.48f, 0.070f, 0.074f, offsetX = lx, offsetZ = lz),
                        PrimitiveMeshFactory.LoftRing(0.62f, 0.084f, 0.088f, offsetX = lx, offsetZ = lz)
                    ),
                    radialSegments = 12
                )
                val lowerLeg = PrimitiveMeshFactory.createSculptedLoft(
                    rings = listOf(
                        PrimitiveMeshFactory.LoftRing(0.06f, 0.044f, 0.048f, offsetX = lx, offsetZ = lz),
                        PrimitiveMeshFactory.LoftRing(0.20f, 0.048f, 0.052f, offsetX = lx, offsetZ = lz),
                        PrimitiveMeshFactory.LoftRing(0.34f, 0.055f, 0.058f, offsetX = lx, offsetZ = lz)
                    ),
                    radialSegments = 12
                )
                addPart(upperLeg, bone, coatMain, smoothBones = intArrayOf(0, bone))
                addPart(lowerLeg, bone, coatLight, smoothBones = intArrayOf(0, bone))
                addPart(PrimitiveMeshFactory.createUvSphere(0.062f, 10, 8), bone, coatLight, Vec3(lx, 0.045f, lz + 0.045f), scale = Vec3(0.95f, 0.65f, 1.35f), rigid = true)
            }

            // Sculpted curved bushy wolf tail loft
            val tailLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.00f, 0.062f, 0.062f),
                    PrimitiveMeshFactory.LoftRing(0.16f, 0.086f, 0.086f),
                    PrimitiveMeshFactory.LoftRing(0.34f, 0.072f, 0.072f, offsetZ = -0.04f),
                    PrimitiveMeshFactory.LoftRing(0.48f, 0.022f, 0.022f, offsetZ = -0.10f)
                ),
                radialSegments = 12
            )
            addPart(tailLoft, 0, coatDark, Vec3(0f, 0.74f, -0.45f), rot = Vec3(-124f, 0f, 0f), rigid = true)
        }

        return SceneNode(
            name = spec.name,
            nodeType = NodeType.CHARACTER,
            mesh = PrimitiveMeshFactory.mergeColoredSkinnedMeshes(parts, skeleton),
            material = MaterialData(name = "${spec.name} Fur", baseColor = spec.primaryColor, roughness = 0.82f, metallic = 0.0f),
            skeleton = skeleton,
            categoryTag = spec.category.name
        )
    }

    private fun buildVehicle(spec: CharacterBuildSpec): SceneNode {
        val skeleton = SkeletonData(
            listOf(
                BoneNode("hips", "Chassis", null, Vec3(0f, 0.50f, 0f), 0.5f),
                BoneNode("l_thigh", "Front Wheels", "hips", Vec3(0f, -0.22f, 0.64f), 0.3f),
                BoneNode("r_thigh", "Rear Wheels", "hips", Vec3(0f, -0.22f, -0.64f), 0.3f)
            )
        )
        val bodyPaint = spec.primaryColor
        val darkTrim = spec.secondaryColor
        val glassCyan = 0xFF38BDF8
        val alloySilver = 0xFFCBD5E1
        val tireBlack = 0xFF111827

        val parts = mutableListOf<PrimitiveMeshFactory.ColoredSkinnedPart>()
        fun addPart(mesh: MeshData, bone: Int, color: Long, pos: Vec3, rot: Vec3 = Vec3.ZERO, scale: Vec3 = Vec3.ONE) {
            var m = mesh
            if (scale != Vec3.ONE) m = PrimitiveMeshFactory.scaleMesh(m, scale)
            if (rot != Vec3.ZERO) m = PrimitiveMeshFactory.rotateMesh(m, rot)
            m = PrimitiveMeshFactory.translateMesh(m, pos)
            parts += PrimitiveMeshFactory.ColoredSkinnedPart(m, bone, color, rigid = true)
        }

        // Main lower body tub & raised contoured hood
        addPart(PrimitiveMeshFactory.createCube(1f, 1.12f, 0.42f, 1.98f), 0, bodyPaint, Vec3(0f, 0.56f, 0f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.96f, 0.14f, 0.78f), 0, lightenColor(bodyPaint, 1.08f), Vec3(0f, 0.80f, 0.55f))
        // Heavy bumpers, front bull bar & grille
        addPart(PrimitiveMeshFactory.createCube(1f, 1.24f, 0.15f, 0.20f), 0, darkTrim, Vec3(0f, 0.40f, 1.04f))
        addPart(PrimitiveMeshFactory.createCube(1f, 1.22f, 0.14f, 0.16f), 0, darkTrim, Vec3(0f, 0.40f, -1.03f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.72f, 0.26f, 0.06f), 0, 0xFF111827, Vec3(0f, 0.64f, 0.99f))
        // Glowing warm headlights & red taillights
        addPart(PrimitiveMeshFactory.createCylinder(0.08f, 0.08f, 0.06f, 14), 0, 0xFFFEF08A, Vec3(-0.38f, 0.66f, 1.00f), rot = Vec3(90f, 0f, 0f))
        addPart(PrimitiveMeshFactory.createCylinder(0.08f, 0.08f, 0.06f, 14), 0, 0xFFFEF08A, Vec3(0.38f, 0.66f, 1.00f), rot = Vec3(90f, 0f, 0f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.18f, 0.10f, 0.05f), 0, 0xFFEF4444, Vec3(-0.40f, 0.62f, -1.00f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.18f, 0.10f, 0.05f), 0, 0xFFEF4444, Vec3(0.40f, 0.62f, -1.00f))

        // Cabin frame, roof rack, LED lightbar & tinted cyan windshield
        addPart(PrimitiveMeshFactory.createCube(1f, 0.98f, 0.08f, 1.02f), 0, darkTrim, Vec3(0f, 1.24f, -0.26f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.82f, 0.06f, 0.07f), 0, 0xFF22D3EE, Vec3(0f, 1.31f, 0.20f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.90f, 0.36f, 0.07f), 0, glassCyan, Vec3(0f, 1.00f, 0.24f), rot = Vec3(-18f, 0f, 0f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.11f, 0.08f, 0.06f), 0, darkTrim, Vec3(-0.62f, 0.92f, 0.22f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.11f, 0.08f, 0.06f), 0, darkTrim, Vec3(0.62f, 0.92f, 0.22f))
        addPart(PrimitiveMeshFactory.createTorus(0.09f, 0.018f, 12, 6), 0, 0xFF0F172A, Vec3(-0.24f, 0.92f, 0.08f), rot = Vec3(68f, 0f, 0f))
        for ((px, pz) in listOf(-0.46f to 0.20f, 0.46f to 0.20f, -0.46f to -0.72f, 0.46f to -0.72f)) {
            addPart(PrimitiveMeshFactory.createCylinder(0.036f, 0.036f, 0.48f, 10), 0, darkTrim, Vec3(px, 1.00f, pz))
        }
        addPart(PrimitiveMeshFactory.createCube(1f, 0.34f, 0.32f, 0.24f), 0, 0xFF334155, Vec3(-0.24f, 0.88f, -0.18f))
        addPart(PrimitiveMeshFactory.createCube(1f, 0.34f, 0.32f, 0.24f), 0, 0xFF334155, Vec3(0.24f, 0.88f, -0.18f))

        for ((fx, fz) in listOf(-0.56f to 0.64f, 0.56f to 0.64f, -0.56f to -0.64f, 0.56f to -0.64f)) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.18f, 0.10f, 0.58f), 0, darkTrim, Vec3(fx, 0.64f, fz))
        }

        val tire = PrimitiveMeshFactory.rotateMesh(PrimitiveMeshFactory.createTorus(0.20f, 0.095f, 18, 12), Vec3(0f, 0f, 90f))
        val rim = PrimitiveMeshFactory.rotateMesh(PrimitiveMeshFactory.createCylinder(0.14f, 0.14f, 0.17f, 14), Vec3(0f, 0f, 90f))
        val wheelSpots = listOf(
            Triple(-0.58f, 0.64f, 1), Triple(0.58f, 0.64f, 1),
            Triple(-0.58f, -0.64f, 2), Triple(0.58f, -0.64f, 2)
        )
        for ((wx, wz, bone) in wheelSpots) {
            addPart(tire, bone, tireBlack, Vec3(wx, 0.29f, wz))
            addPart(rim, bone, alloySilver, Vec3(wx, 0.29f, wz))
        }
        addPart(PrimitiveMeshFactory.createTorus(0.19f, 0.085f, 16, 10), 0, tireBlack, Vec3(0f, 0.72f, -1.08f), rot = Vec3(90f, 0f, 0f))
        addPart(PrimitiveMeshFactory.createCylinder(0.12f, 0.12f, 0.12f, 12), 0, alloySilver, Vec3(0f, 0.72f, -1.08f), rot = Vec3(90f, 0f, 0f))

        return SceneNode(
            name = spec.name,
            nodeType = NodeType.CHARACTER,
            mesh = PrimitiveMeshFactory.mergeColoredSkinnedMeshes(parts, skeleton),
            material = MaterialData(name = "Vehicle Paint", baseColor = spec.primaryColor, roughness = 0.25f, metallic = 0.65f),
            skeleton = skeleton,
            categoryTag = spec.category.name
        )
    }

    private fun buildSpirit(spec: CharacterBuildSpec): SceneNode {
        val skeleton = createDefaultHumanoidSkeleton(1.05f)
        val cloakMain = spec.primaryColor
        val cloakDark = darkenColor(cloakMain, 0.55f)
        val spectralGlow = spec.secondaryColor
        val voidBlack = 0xFF07090F

        val parts = mutableListOf<PrimitiveMeshFactory.ColoredSkinnedPart>()
        fun addPart(
            mesh: MeshData,
            bone: Int,
            color: Long,
            pos: Vec3 = Vec3.ZERO,
            rot: Vec3 = Vec3.ZERO,
            scale: Vec3 = Vec3.ONE,
            smoothBones: IntArray? = null,
            rigid: Boolean = false
        ) {
            var m = mesh
            if (scale != Vec3.ONE) m = PrimitiveMeshFactory.scaleMesh(m, scale)
            if (rot != Vec3.ZERO) m = PrimitiveMeshFactory.rotateMesh(m, rot)
            if (pos != Vec3.ZERO) m = PrimitiveMeshFactory.translateMesh(m, pos)
            parts += PrimitiveMeshFactory.ColoredSkinnedPart(m, bone, color, smoothBones, rigid)
        }

        // Continuous flowing multi-ring sculpted spectral shroud smoothly skinned across hips -> spine -> shoulders
        val shroudLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(0.24f, 0.48f, 0.44f, backBulge = 0.08f),
                PrimitiveMeshFactory.LoftRing(0.54f, 0.40f, 0.36f, backBulge = 0.05f),
                PrimitiveMeshFactory.LoftRing(0.88f, 0.31f, 0.26f),
                PrimitiveMeshFactory.LoftRing(1.22f, 0.27f, 0.21f),
                PrimitiveMeshFactory.LoftRing(1.50f, 0.30f, 0.22f),
                PrimitiveMeshFactory.LoftRing(1.64f, 0.16f, 0.15f)
            ),
            radialSegments = 18,
            capBottom = false
        )
        addPart(shroudLoft, 1, cloakMain, smoothBones = intArrayOf(0, 1, 2, 3, 5))

        // Tattered spectral ribbons around lower hem
        for (i in 0..5) {
            val rad = i * 60f * PI.toFloat() / 180f
            addPart(
                PrimitiveMeshFactory.createCylinder(0.08f, 0.01f, 0.34f, 8),
                0, if (i % 2 == 0) spectralGlow else cloakDark,
                Vec3(cos(rad) * 0.38f, 0.20f, sin(rad) * 0.36f),
                smoothBones = intArrayOf(0, 1)
            )
        }
        // Glowing spectral chest core & shoulder mantle
        addPart(PrimitiveMeshFactory.createUvSphere(0.10f, 12, 8), 1, spectralGlow, Vec3(0f, 1.36f, 0.22f), scale = Vec3(0.95f, 1.25f, 0.55f), rigid = true)
        addPart(PrimitiveMeshFactory.createTorus(0.27f, 0.062f, 16, 10), 1, cloakDark, Vec3(0f, 1.56f, 0f), scale = Vec3(1.22f, 0.72f, 0.92f), smoothBones = intArrayOf(1, 2))

        // Deep shadowy sculpted cowl hood + void face + piercing cyan eyes
        val hoodLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(1.62f, 0.20f, 0.20f, offsetZ = -0.02f),
                PrimitiveMeshFactory.LoftRing(1.78f, 0.26f, 0.28f, offsetZ = -0.01f),
                PrimitiveMeshFactory.LoftRing(1.94f, 0.24f, 0.27f, offsetZ = -0.04f),
                PrimitiveMeshFactory.LoftRing(2.08f, 0.14f, 0.18f, offsetZ = -0.14f),
                PrimitiveMeshFactory.LoftRing(2.16f, 0.03f, 0.04f, offsetZ = -0.26f)
            ),
            radialSegments = 16
        )
        addPart(hoodLoft, 2, cloakMain, smoothBones = intArrayOf(1, 2))
        addPart(PrimitiveMeshFactory.createUvSphere(0.185f, 14, 10), 2, voidBlack, Vec3(0f, 1.82f, 0.07f), rigid = true)
        addPart(PrimitiveMeshFactory.createUvSphere(0.036f, 8, 6), 2, spectralGlow, Vec3(-0.072f, 1.85f, 0.220f), scale = Vec3(1.25f, 0.65f, 0.7f), rigid = true)
        addPart(PrimitiveMeshFactory.createUvSphere(0.036f, 8, 6), 2, spectralGlow, Vec3(0.072f, 1.85f, 0.220f), scale = Vec3(1.25f, 0.65f, 0.7f), rigid = true)

        // Continuous flowing ghostly sleeved arms smoothly skinned across shoulder & elbow
        for ((sign, bUpper, bFore) in listOf(Triple(-1f, 3, 4), Triple(1f, 5, 6))) {
            val armSmooth = intArrayOf(1, bUpper, bFore)
            val sleeveLoft = PrimitiveMeshFactory.createSculptedLoft(
                rings = listOf(
                    PrimitiveMeshFactory.LoftRing(0.96f, 0.115f, 0.115f, offsetX = sign * 0.36f, offsetZ = 0.08f),
                    PrimitiveMeshFactory.LoftRing(1.16f, 0.095f, 0.095f, offsetX = sign * 0.35f, offsetZ = 0.04f),
                    PrimitiveMeshFactory.LoftRing(1.36f, 0.088f, 0.088f, offsetX = sign * 0.34f, offsetZ = 0.01f),
                    PrimitiveMeshFactory.LoftRing(1.54f, 0.082f, 0.082f, offsetX = sign * 0.28f)
                ),
                radialSegments = 14
            )
            addPart(sleeveLoft, bUpper, cloakDark, smoothBones = armSmooth)
            addPart(PrimitiveMeshFactory.createUvSphere(0.062f, 10, 8), bFore, spectralGlow, Vec3(sign * 0.36f, 0.90f, 0.10f), rigid = true)
        }

        return SceneNode(
            name = spec.name,
            nodeType = NodeType.CHARACTER,
            mesh = PrimitiveMeshFactory.mergeColoredSkinnedMeshes(parts, skeleton),
            material = MaterialData(
                name = "Ethereal Shroud",
                baseColor = spec.primaryColor,
                roughness = 0.32f,
                opacity = 0.90f,
                emissionColor = 0xFF22D3EE,
                emissionStrength = 0.25f
            ),
            skeleton = skeleton,
            categoryTag = spec.category.name
        )
    }

    private fun buildShrineProp(spec: CharacterBuildSpec): SceneNode {
        val goldMain = spec.primaryColor
        val stoneLight = 0xFFE5CFA7
        val stoneWarm = 0xFFC29E6B
        val terracotta = 0xFFB45309
        val brassBright = 0xFFFACC15

        val parts = mutableListOf<Triple<MeshData, Int, Long>>()
        fun addPart(mesh: MeshData, color: Long, pos: Vec3 = Vec3.ZERO) {
            parts += Triple(if (pos == Vec3.ZERO) mesh else PrimitiveMeshFactory.translateMesh(mesh, pos), 0, color)
        }

        // Stepped stone sanctuary base plinth
        addPart(PrimitiveMeshFactory.createCube(1f, 1.38f, 0.14f, 1.38f), stoneWarm, Vec3(0f, 0.07f, 0f))
        addPart(PrimitiveMeshFactory.createCube(1f, 1.18f, 0.12f, 1.18f), stoneLight, Vec3(0f, 0.20f, 0f))
        // Four carved tapered pillars with bases & lotus capitals
        val pillarLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(0.36f, 0.105f, 0.105f),
                PrimitiveMeshFactory.LoftRing(0.44f, 0.092f, 0.092f),
                PrimitiveMeshFactory.LoftRing(0.84f, 0.086f, 0.086f),
                PrimitiveMeshFactory.LoftRing(1.18f, 0.082f, 0.082f),
                PrimitiveMeshFactory.LoftRing(1.25f, 0.104f, 0.104f)
            ),
            radialSegments = 14
        )
        for ((px, pz) in listOf(-0.42f to -0.42f, 0.42f to -0.42f, -0.42f to 0.42f, 0.42f to 0.42f)) {
            addPart(PrimitiveMeshFactory.createCube(1f, 0.22f, 0.10f, 0.22f), terracotta, Vec3(px, 0.31f, pz))
            addPart(pillarLoft, stoneLight, Vec3(px, 0f, pz))
            addPart(PrimitiveMeshFactory.createCube(1f, 0.24f, 0.10f, 0.24f), goldMain, Vec3(px, 1.30f, pz))
        }
        // Cornice beam & sculpted curved Shikhara temple spire loft
        addPart(PrimitiveMeshFactory.createCube(1f, 1.24f, 0.12f, 1.24f), terracotta, Vec3(0f, 1.40f, 0f))
        val shikharaLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(1.46f, 0.80f, 0.80f),
                PrimitiveMeshFactory.LoftRing(1.66f, 0.68f, 0.68f),
                PrimitiveMeshFactory.LoftRing(1.86f, 0.52f, 0.52f),
                PrimitiveMeshFactory.LoftRing(2.04f, 0.34f, 0.34f),
                PrimitiveMeshFactory.LoftRing(2.18f, 0.18f, 0.18f)
            ),
            radialSegments = 8
        )
        addPart(shikharaLoft, goldMain)
        addPart(PrimitiveMeshFactory.createTorus(0.46f, 0.045f, 16, 8), terracotta, Vec3(0f, 1.78f, 0f))
        // Golden Kalasha spire finial
        addPart(PrimitiveMeshFactory.createUvSphere(0.11f, 12, 8), brassBright, Vec3(0f, 2.26f, 0f))
        addPart(PrimitiveMeshFactory.createCylinder(0.01f, 0.052f, 0.22f, 10), brassBright, Vec3(0f, 2.42f, 0f))
        // Suspended ornate flared brass temple bell loft + chain + clapper + glowing corner Diya lotus lamps
        addPart(PrimitiveMeshFactory.createCylinder(0.02f, 0.02f, 0.34f, 8), stoneWarm, Vec3(0f, 1.18f, 0f))
        val bellLoft = PrimitiveMeshFactory.createSculptedLoft(
            rings = listOf(
                PrimitiveMeshFactory.LoftRing(0.75f, 0.23f, 0.23f),
                PrimitiveMeshFactory.LoftRing(0.82f, 0.17f, 0.17f),
                PrimitiveMeshFactory.LoftRing(0.96f, 0.14f, 0.14f),
                PrimitiveMeshFactory.LoftRing(1.06f, 0.09f, 0.09f)
            ),
            radialSegments = 16
        )
        addPart(bellLoft, brassBright)
        addPart(PrimitiveMeshFactory.createUvSphere(0.055f, 8, 6), terracotta, Vec3(0f, 0.73f, 0f))
        for ((dx, dz) in listOf(-0.56f to 0.56f, 0.56f to 0.56f)) {
            addPart(PrimitiveMeshFactory.createCylinder(0.08f, 0.05f, 0.06f, 12), terracotta, Vec3(dx, 0.29f, dz))
            addPart(PrimitiveMeshFactory.createUvSphere(0.045f, 10, 8), 0xFFFEF08A, Vec3(dx, 0.35f, dz))
        }

        return SceneNode(
            name = spec.name,
            nodeType = NodeType.MESH,
            mesh = PrimitiveMeshFactory.mergeColoredMeshes(parts),
            material = MaterialData(name = "Sacred Brass", baseColor = spec.primaryColor, roughness = 0.32f, metallic = 0.68f),
            categoryTag = spec.category.name
        )
    }

    private fun darkenColor(hex: Long, factor: Float): Long {
        val r = (((hex shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((hex shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((hex and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }

    private fun lightenColor(hex: Long, factor: Float): Long {
        val r = (((hex shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((hex shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((hex and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
    }
}
