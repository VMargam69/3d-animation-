package com.example.engine.model

import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class LathePreset(val label: String, val defaultColorHex: Long, val profile: List<Pair<Float, Float>>) {
    KALASH(
        label = "Kalash",
        defaultColorHex = 0xFFD97706L,
        profile = listOf(
            0.00f to 0.00f,
            0.34f to 0.00f,
            0.38f to 0.08f,
            0.62f to 0.36f,
            0.70f to 0.68f,
            0.58f to 0.98f,
            0.30f to 1.18f,
            0.28f to 1.32f,
            0.44f to 1.46f,
            0.36f to 1.50f,
            0.22f to 1.44f,
            0.14f to 1.62f,
            0.00f to 1.72f
        )
    ),
    CLAY_POT(
        label = "Clay Pot",
        defaultColorHex = 0xFFB45309L,
        profile = listOf(
            0.00f to 0.00f,
            0.36f to 0.00f,
            0.58f to 0.24f,
            0.72f to 0.58f,
            0.68f to 0.92f,
            0.42f to 1.18f,
            0.34f to 1.30f,
            0.46f to 1.42f,
            0.40f to 1.46f,
            0.30f to 1.36f
        )
    ),
    DIYA(
        label = "Diya Lamp",
        defaultColorHex = 0xFFC2410CL,
        profile = listOf(
            0.00f to 0.00f,
            0.32f to 0.00f,
            0.26f to 0.08f,
            0.54f to 0.22f,
            0.64f to 0.36f,
            0.58f to 0.40f,
            0.46f to 0.26f,
            0.20f to 0.16f,
            0.00f to 0.14f
        )
    ),
    TEMPLE_DOME(
        label = "Temple Dome",
        defaultColorHex = 0xFFD4AF37L,
        profile = listOf(
            0.00f to 0.00f,
            1.10f to 0.00f,
            1.05f to 0.35f,
            0.94f to 0.75f,
            0.78f to 1.15f,
            0.58f to 1.50f,
            0.36f to 1.78f,
            0.44f to 1.92f,
            0.38f to 2.04f,
            0.16f to 2.16f,
            0.20f to 2.30f,
            0.08f to 2.48f,
            0.00f to 2.66f
        )
    ),
    VASE(
        label = "Studio Vase",
        defaultColorHex = 0xFF38BDF8L,
        profile = listOf(
            0.00f to 0.00f,
            0.34f to 0.00f,
            0.44f to 0.26f,
            0.54f to 0.65f,
            0.42f to 1.05f,
            0.24f to 1.38f,
            0.30f to 1.62f,
            0.26f to 1.66f,
            0.20f to 1.48f
        )
    )
}

enum class TreeStyle(val label: String) {
    MANGO("Mango Tree"),
    PINE("Pine Tree"),
    PALM("Palm Tree"),
    BANYAN("Banyan Tree")
}

enum class OrganicKind(val label: String, val defaultColorHex: Long) {
    CLOUD("Cloud", 0xFFF1F5F9L),
    ROCK("Rock", 0xFF64748BL)
}

enum class ParticlePreset(val label: String, val defaultColorHex: Long) {
    RAIN("Rain", 0xFF7DD3FCL),
    FLOWER_PETALS("Flower Petals", 0xFFF43F5EL),
    FIREFLIES("Fireflies", 0xFFFACC15L),
    SNOW("Snow", 0xFFF8FAFCL)
}

data class ParticleBakeResult(
    val nodes: List<SceneNode>,
    val keyframes: List<Keyframe>
)

/**
 * Deterministic Geometry-Nodes procedural generators & spline Follow-Path animation
 * for DraftRig 3D. Zero external dependencies, 100% offline-first.
 */
object ProceduralGeometryNodes {

    /**
     * 1. Lathe / Revolve Generator: revolves a 2D `(radius, y)` profile 360° around the Y-axis.
     */
    fun createLathe(
        name: String,
        profilePoints: List<Pair<Float, Float>>,
        segments: Int = 24,
        colorHex: Long = 0xFFD97706L
    ): SceneNode {
        val safeProfile = if (profilePoints.size >= 2) profilePoints else LathePreset.KALASH.profile
        val safeSegs = segments.coerceIn(6, 72)
        val mesh = VertexAoBaker.bakeCreviceAo(buildLatheMesh(safeProfile, safeSegs), strength = 0.32f, baseColorHex = colorHex)
        return SceneNode(
            name = name.ifBlank { "Lathe" },
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            mesh = mesh,
            material = MaterialData(
                name = "${name.ifBlank { "Lathe" }} Mat",
                baseColor = colorHex,
                metallic = 0.28f,
                roughness = 0.36f,
                cullMode = CullMode.NONE
            )
        )
    }

    fun buildLatheMesh(profilePoints: List<Pair<Float, Float>>, segments: Int = 24): MeshData {
        val pts = if (profilePoints.size >= 2) profilePoints else LathePreset.KALASH.profile
        val maxSegsForCap = max(6, MeshModifiersEngine.MAX_MODIFIER_TRIANGLES / max(1, (pts.size - 1) * 2))
        val segs = segments.coerceIn(6, min(72, maxSegsForCap))
        val ringStride = segs + 1
        val rows = pts.size

        // Compute arc length along profile for distortion-free V coordinates
        val arcLen = FloatArray(rows)
        var totalArc = 0f
        for (r in 1 until rows) {
            val dr = pts[r].first - pts[r - 1].first
            val dy = pts[r].second - pts[r - 1].second
            totalArc += sqrt(dr * dr + dy * dy)
            arcLen[r] = totalArc
        }
        val invArc = if (totalArc > 1e-4f) 1f / totalArc else 1f

        val vCount = rows * ringStride
        val vertices = FloatArray(vCount * 3)
        val uvs = FloatArray(vCount * 2)

        for (r in 0 until rows) {
            val rad = pts[r].first.coerceAtLeast(0f).let { if (it.isFinite()) it else 0f }
            val y = pts[r].second.let { if (it.isFinite()) it else 0f }
            val vCoord = arcLen[r] * invArc
            for (s in 0..segs) {
                val uCoord = s.toFloat() / segs.toFloat()
                val angle = uCoord * (2f * PI.toFloat())
                val idx = r * ringStride + s
                vertices[idx * 3] = cos(angle) * rad
                vertices[idx * 3 + 1] = y
                vertices[idx * 3 + 2] = sin(angle) * rad
                uvs[idx * 2] = uCoord
                uvs[idx * 2 + 1] = vCoord
            }
        }

        val triList = ArrayList<Int>((rows - 1) * segs * 6)
        for (r in 0 until rows - 1) {
            for (s in 0 until segs) {
                val a = r * ringStride + s
                val b = a + 1
                val c = (r + 1) * ringStride + s
                val d = c + 1
                // Outward-facing CCW winding around Y-axis
                triList.add(a); triList.add(c); triList.add(b)
                triList.add(b); triList.add(c); triList.add(d)
            }
        }

        val indices = triList.toIntArray()
        val normals = MeshModifiersEngine.computeSmoothNormals(vertices, indices)
        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices
        )
    }

    /**
     * 2. Curve-to-Tube Sweep Generator: Catmull-Rom spline tube with parallel-transport (Bishop)
     * frames so curved roads, ropes, rivers, pipes, and snakes sweep cleanly without twisting kinks.
     */
    fun createTubeAlongCurve(
        name: String,
        controlPoints: List<Vec3>,
        radius: Float = 0.12f,
        radialSegments: Int = 12,
        pathSteps: Int = 24,
        colorHex: Long = 0xFF38BDF8L
    ): SceneNode {
        val mesh = buildTubeMesh(controlPoints, radius, radialSegments, pathSteps)
        return SceneNode(
            name = name.ifBlank { "Curve Tube" },
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            mesh = mesh,
            material = MaterialData(
                name = "${name.ifBlank { "Curve Tube" }} Mat",
                baseColor = colorHex,
                roughness = 0.45f,
                metallic = 0.15f
            )
        )
    }

    fun buildTubeMesh(
        controlPoints: List<Vec3>,
        radius: Float = 0.12f,
        radialSegments: Int = 12,
        pathSteps: Int = 24
    ): MeshData {
        val pts = if (controlPoints.size >= 2) controlPoints else listOf(Vec3(0f, 0f, 0f), Vec3(0f, 2f, 0f))
        val safeRadius = if (radius.isFinite()) radius.coerceIn(0.01f, 8f) else 0.12f
        val safeRadial = radialSegments.coerceIn(5, 36)
        val maxSteps = max(4, (MeshModifiersEngine.MAX_MODIFIER_TRIANGLES - safeRadial * 2) / (safeRadial * 2))
        val safeSteps = pathSteps.coerceIn(4, min(160, maxSteps))

        val centers = Array(safeSteps + 1) { step ->
            val t = step.toFloat() / safeSteps.toFloat()
            sampleCatmullRom(pts, t)
        }
        val tangents = Array(safeSteps + 1) { step ->
            val prev = centers[max(0, step - 1)]
            val next = centers[min(safeSteps, step + 1)]
            val dir = next - prev
            if (dir.length() > 1e-5f) dir.normalized() else Vec3(0f, 1f, 0f)
        }

        // Parallel-transport frame initialization
        val unitX = Vec3(1f, 0f, 0f)
        val unitY = Vec3(0f, 1f, 0f)
        val unitZ = Vec3(0f, 0f, 1f)
        val normalsFrame = Array(safeSteps + 1) { unitX }
        val binormalsFrame = Array(safeSteps + 1) { unitZ }
        val t0 = tangents[0]
        val upHint = if (kotlin.math.abs(t0.y) < 0.9f) unitY else unitX
        normalsFrame[0] = t0.cross(upHint).normalized()
        binormalsFrame[0] = t0.cross(normalsFrame[0]).normalized()

        for (i in 1..safeSteps) {
            val curT = tangents[i]
            val prevN = normalsFrame[i - 1]
            // Project previous normal perpendicular to new tangent for smooth parallel transport
            val proj = prevN - curT * prevN.dot(curT)
            val newN = if (proj.length() > 1e-4f) {
                proj.normalized()
            } else {
                val fallback = if (kotlin.math.abs(curT.y) < 0.9f) unitY else unitX
                curT.cross(fallback).normalized()
            }
            normalsFrame[i] = newN
            binormalsFrame[i] = curT.cross(newN).normalized()
        }

        val ringStride = safeRadial + 1
        val bodyVerts = (safeSteps + 1) * ringStride
        val startCapCenterIdx = bodyVerts
        val endCapCenterIdx = bodyVerts + 1
        val totalVerts = bodyVerts + 2

        val vertices = FloatArray(totalVerts * 3)
        val uvs = FloatArray(totalVerts * 2)

        for (i in 0..safeSteps) {
            val c = centers[i]
            val n = normalsFrame[i]
            val b = binormalsFrame[i]
            val vCoord = i.toFloat() / safeSteps.toFloat()
            for (s in 0..safeRadial) {
                val uCoord = s.toFloat() / safeRadial.toFloat()
                val angle = uCoord * (2f * PI.toFloat())
                val ca = cos(angle)
                val sa = sin(angle)
                val px = c.x + (n.x * ca + b.x * sa) * safeRadius
                val py = c.y + (n.y * ca + b.y * sa) * safeRadius
                val pz = c.z + (n.z * ca + b.z * sa) * safeRadius
                val idx = i * ringStride + s
                vertices[idx * 3] = px
                vertices[idx * 3 + 1] = py
                vertices[idx * 3 + 2] = pz
                uvs[idx * 2] = uCoord
                uvs[idx * 2 + 1] = vCoord
            }
        }

        // Start & end cap centers
        vertices[startCapCenterIdx * 3] = centers[0].x
        vertices[startCapCenterIdx * 3 + 1] = centers[0].y
        vertices[startCapCenterIdx * 3 + 2] = centers[0].z
        uvs[startCapCenterIdx * 2] = 0.5f; uvs[startCapCenterIdx * 2 + 1] = 0f

        vertices[endCapCenterIdx * 3] = centers[safeSteps].x
        vertices[endCapCenterIdx * 3 + 1] = centers[safeSteps].y
        vertices[endCapCenterIdx * 3 + 2] = centers[safeSteps].z
        uvs[endCapCenterIdx * 2] = 0.5f; uvs[endCapCenterIdx * 2 + 1] = 1f

        val triList = ArrayList<Int>(safeSteps * safeRadial * 6 + safeRadial * 6)
        for (i in 0 until safeSteps) {
            for (s in 0 until safeRadial) {
                val a = i * ringStride + s
                val b = a + 1
                val c = (i + 1) * ringStride + s
                val d = c + 1
                triList.add(a); triList.add(b); triList.add(c)
                triList.add(b); triList.add(d); triList.add(c)
            }
        }
        // Start cap
        for (s in 0 until safeRadial) {
            triList.add(startCapCenterIdx); triList.add(s + 1); triList.add(s)
        }
        // End cap
        val lastRow = safeSteps * ringStride
        for (s in 0 until safeRadial) {
            triList.add(endCapCenterIdx); triList.add(lastRow + s); triList.add(lastRow + s + 1)
        }

        val indices = triList.toIntArray()
        val normals = MeshModifiersEngine.computeSmoothNormals(vertices, indices)
        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices
        )
    }

    /**
     * 3. L-System / Branching Procedural Tree Generator (MANGO, PINE, PALM, BANYAN)
     * with per-vertex bark & foliage RGB colors (`MeshData.colors`).
     */
    fun createProceduralTree(
        name: String,
        style: TreeStyle,
        seed: Int = 7,
        height: Float = 3.2f,
        position: Vec3 = Vec3.ZERO
    ): SceneNode {
        val mesh = buildProceduralTreeMesh(style, seed, height)
        return SceneNode(
            name = name.ifBlank { style.label },
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = position),
            mesh = mesh,
            material = MaterialData(
                name = "${name.ifBlank { style.label }} Mat",
                baseColor = 0xFFFFFFFFL,
                roughness = 0.84f,
                metallic = 0.0f,
                cullMode = CullMode.NONE
            )
        )
    }

    fun buildProceduralTreeMesh(
        style: TreeStyle,
        seed: Int = 7,
        height: Float = 3.2f
    ): MeshData {
        val h = if (height.isFinite()) height.coerceIn(0.8f, 18f) else 3.2f
        val rng = DeterministicGeoRng(seed.toLong() * 31L + style.ordinal * 997L)
        val builder = ColoredMeshBuilder()

        val barkDark = floatArrayOf(0.34f, 0.21f, 0.12f)
        val barkLight = floatArrayOf(0.45f, 0.29f, 0.16f)

        when (style) {
            TreeStyle.MANGO -> {
                // 2-segment organic tapered bark trunk
                val trunkMid = Vec3(rng.signed(0.05f), h * 0.24f, rng.signed(0.05f))
                val trunkH = h * 0.47f
                val trunkTop = Vec3(trunkMid.x + rng.signed(0.06f), trunkH, trunkMid.z + rng.signed(0.06f))
                builder.addTaperedCylinder(Vec3.ZERO, trunkMid, h * 0.095f, h * 0.072f, 7, barkDark)
                builder.addTaperedCylinder(trunkMid, trunkTop, h * 0.072f, h * 0.050f, 7, barkLight)

                // 4 flared surface roots gripping Y = 0
                val rootCount = 4
                for (rIdx in 0 until rootCount) {
                    val rAng = (2f * PI.toFloat() * rIdx / rootCount) + rng.signed(0.24f)
                    val rootStart = Vec3(cos(rAng) * h * 0.045f, h * 0.13f, sin(rAng) * h * 0.045f)
                    val rootEnd = Vec3(cos(rAng) * h * 0.175f, 0f, sin(rAng) * h * 0.175f)
                    builder.addTaperedCylinder(rootStart, rootEnd, h * 0.036f, h * 0.014f, 5, barkDark)
                }

                // 3 layered green shades for organic canopy depth (shaded underside, lush mid, sunlit crown)
                val leafDeep = floatArrayOf(0.10f, 0.34f, 0.12f)
                val leafMid = floatArrayOf(0.17f, 0.46f, 0.16f)
                val leafSunlit = floatArrayOf(0.28f, 0.58f, 0.20f)

                // 4 Y-forked upper primary branches + secondary twigs + 12 varied-size foliage clusters (< 800 tris total)
                val branchCount = 4
                for (b in 0 until branchCount) {
                    val ang = (2f * PI.toFloat() * b / branchCount) + rng.signed(0.22f)
                    val forkSpread = h * (0.18f + rng.nextFloat() * 0.07f)
                    val forkY = trunkH + h * (0.16f + rng.nextFloat() * 0.06f)
                    val forkPt = Vec3(trunkTop.x + cos(ang) * forkSpread, forkY, trunkTop.z + sin(ang) * forkSpread)
                    builder.addTaperedCylinder(trunkTop, forkPt, h * 0.042f, h * 0.026f, 5, barkLight)

                    // Secondary forked sub-branch extending outward & upward
                    val twigAng = ang + (if (b % 2 == 0) 0.48f else -0.48f)
                    val twigTip = Vec3(
                        forkPt.x + cos(twigAng) * h * 0.15f,
                        forkY + h * (0.14f + rng.nextFloat() * 0.06f),
                        forkPt.z + sin(twigAng) * h * 0.15f
                    )
                    builder.addTaperedCylinder(forkPt, twigTip, h * 0.024f, h * 0.012f, 5, barkDark)

                    // Lower shaded cluster near outer fork
                    builder.addDisplacedSphere(
                        center = forkPt + Vec3(cos(ang) * h * 0.07f, h * 0.04f, sin(ang) * h * 0.07f),
                        radius = h * (0.17f + rng.nextFloat() * 0.04f),
                        lonSegs = 6,
                        latSegs = 4,
                        seed = seed + b * 17,
                        noiseAmount = 0.22f,
                        colorRgb = leafDeep,
                        flattenY = 0.80f
                    )
                    // Mid-canopy cluster at forked twig tip
                    builder.addDisplacedSphere(
                        center = twigTip + Vec3(0f, h * 0.05f, 0f),
                        radius = h * (0.19f + rng.nextFloat() * 0.045f),
                        lonSegs = 6,
                        latSegs = 4,
                        seed = seed + 41 + b * 23,
                        noiseAmount = 0.22f,
                        colorRgb = if (b % 2 == 0) leafMid else leafSunlit,
                        flattenY = 0.84f
                    )
                }

                // 4 layered upper crown clusters (mid + sunlit peaks) for natural organic silhouette
                builder.addDisplacedSphere(Vec3(trunkTop.x + h * 0.08f, h * 0.78f, trunkTop.z - h * 0.06f), h * 0.22f, 6, 4, seed + 101, 0.21f, leafMid, flattenY = 0.84f)
                builder.addDisplacedSphere(Vec3(trunkTop.x - h * 0.09f, h * 0.80f, trunkTop.z + h * 0.07f), h * 0.21f, 6, 4, seed + 137, 0.21f, leafMid, flattenY = 0.84f)
                builder.addDisplacedSphere(Vec3(trunkTop.x, h * 0.86f, trunkTop.z), h * 0.23f, 6, 4, seed + 173, 0.20f, leafSunlit, flattenY = 0.82f)
                builder.addDisplacedSphere(Vec3(trunkTop.x + h * 0.04f, h * 0.72f, trunkTop.z + h * 0.11f), h * 0.16f, 6, 4, seed + 211, 0.22f, leafSunlit, flattenY = 0.78f)
            }

            TreeStyle.PINE -> {
                val trunkTop = Vec3(0f, h * 0.86f, 0f)
                builder.addTaperedCylinder(Vec3.ZERO, trunkTop, h * 0.065f, h * 0.015f, 7, barkDark)

                val tiers = 5
                for (tier in 0 until tiers) {
                    val t = tier.toFloat() / (tiers - 1).toFloat()
                    val baseY = h * (0.24f + t * 0.56f)
                    val tierH = h * (0.34f - t * 0.12f)
                    val tierR = h * (0.34f - t * 0.22f)
                    val green = floatArrayOf(
                        0.09f + t * 0.08f,
                        0.32f + t * 0.14f,
                        0.15f + t * 0.05f
                    )
                    builder.addCone(Vec3(0f, baseY, 0f), tierR, tierH, 9, green)
                }
            }

            TreeStyle.PALM -> {
                val segs = 7
                val bendDir = rng.nextFloat() * 2f * PI.toFloat()
                val bendMag = h * (0.14f + rng.nextFloat() * 0.08f)
                var prev = Vec3.ZERO
                for (i in 1..segs) {
                    val t = i.toFloat() / segs.toFloat()
                    val next = Vec3(
                        cos(bendDir) * bendMag * t * t,
                        h * 0.84f * t,
                        sin(bendDir) * bendMag * t * t
                    )
                    val r0 = h * (0.068f - t * 0.028f)
                    val r1 = h * (0.064f - t * 0.030f)
                    val col = if (i % 2 == 0) barkLight else barkDark
                    builder.addTaperedCylinder(prev, next, r0, r1, 7, col)
                    prev = next
                }
                // 7 arching palm fronds radiating from crown
                val crown = prev
                val frondCol = floatArrayOf(0.20f, 0.52f, 0.18f)
                val fronds = 7
                for (f in 0 until fronds) {
                    val ang = (2f * PI.toFloat() * f / fronds) + rng.signed(0.18f)
                    val mid = crown + Vec3(cos(ang) * h * 0.22f, h * 0.14f, sin(ang) * h * 0.22f)
                    val tip = crown + Vec3(cos(ang) * h * 0.44f, -h * 0.04f, sin(ang) * h * 0.44f)
                    builder.addTaperedCylinder(crown, mid, h * 0.035f, h * 0.055f, 5, frondCol)
                    builder.addTaperedCylinder(mid, tip, h * 0.055f, h * 0.008f, 5, frondCol)
                }
            }

            TreeStyle.BANYAN -> {
                val trunkH = h * 0.44f
                val trunkTop = Vec3(0f, trunkH, 0f)
                builder.addTaperedCylinder(Vec3.ZERO, trunkTop, h * 0.14f, h * 0.095f, 9, barkDark)

                val canopyDark = floatArrayOf(0.12f, 0.38f, 0.14f)
                val canopyBright = floatArrayOf(0.20f, 0.49f, 0.18f)
                val rootCol = floatArrayOf(0.42f, 0.28f, 0.16f)

                val boughs = 6
                for (b in 0 until boughs) {
                    val ang = (2f * PI.toFloat() * b / boughs) + rng.signed(0.2f)
                    val reach = h * (0.38f + rng.nextFloat() * 0.14f)
                    val tipY = trunkH + h * (0.18f + rng.nextFloat() * 0.10f)
                    val tip = Vec3(cos(ang) * reach, tipY, sin(ang) * reach)
                    builder.addTaperedCylinder(trunkTop, tip, h * 0.055f, h * 0.025f, 6, barkLight)

                    // Hanging aerial prop root down to ground
                    val rootTop = Vec3(cos(ang) * reach * 0.72f, tipY - h * 0.04f, sin(ang) * reach * 0.72f)
                    val rootBot = Vec3(rootTop.x + rng.signed(0.05f), 0f, rootTop.z + rng.signed(0.05f))
                    builder.addTaperedCylinder(rootBot, rootTop, h * 0.018f, h * 0.014f, 5, rootCol)

                    // Broad canopy puff
                    val col = if (b % 2 == 0) canopyDark else canopyBright
                    builder.addDisplacedSphere(tip + Vec3(0f, h * 0.12f, 0f), h * 0.28f, 8, 6, seed + b * 23, 0.18f, col)
                }
                builder.addDisplacedSphere(Vec3(0f, h * 0.74f, 0f), h * 0.36f, 10, 7, seed + 211, 0.16f, canopyBright)
            }
        }

        return VertexAoBaker.bakeCreviceAo(builder.build(useVertexColors = true), strength = 0.32f)
    }

    /**
     * 4. Organic Cloud / Rock Generator: multi-lobe puffy 3D clouds or angular noise-sculpted rocks.
     */
    fun createOrganicBlob(
        name: String,
        kind: OrganicKind,
        seed: Int = 11,
        radius: Float = 1.0f,
        colorHex: Long = kind.defaultColorHex,
        position: Vec3 = Vec3.ZERO
    ): SceneNode {
        val mesh = buildOrganicBlobMesh(kind, seed, radius, colorHex)
        return SceneNode(
            name = name.ifBlank { kind.label },
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = position),
            mesh = mesh,
            material = MaterialData(
                name = "${name.ifBlank { kind.label }} Mat",
                baseColor = colorHex,
                roughness = if (kind == OrganicKind.CLOUD) 0.92f else 0.84f,
                metallic = 0.02f
            )
        )
    }

    fun buildOrganicBlobMesh(
        kind: OrganicKind,
        seed: Int = 11,
        radius: Float = 1.0f,
        colorHex: Long = kind.defaultColorHex
    ): MeshData {
        val r = if (radius.isFinite()) radius.coerceIn(0.15f, 20f) else 1.0f
        val rng = DeterministicGeoRng(seed.toLong() * 53L + kind.ordinal * 409L)
        val baseR = ((colorHex shr 16) and 0xFF) / 255f
        val baseG = ((colorHex shr 8) and 0xFF) / 255f
        val baseB = (colorHex and 0xFF) / 255f
        val builder = ColoredMeshBuilder()

        when (kind) {
            OrganicKind.CLOUD -> {
                val mainCol = floatArrayOf(baseR, baseG, baseB)
                val shadeCol = floatArrayOf((baseR * 0.92f).coerceIn(0f, 1f), (baseG * 0.93f).coerceIn(0f, 1f), (baseB * 0.97f).coerceIn(0f, 1f))
                // Central puff + 5 surrounding soft lobes
                builder.addDisplacedSphere(Vec3(0f, r * 0.20f, 0f), r * 0.72f, 12, 8, seed, 0.10f, mainCol)
                val lobeOffsets = listOf(
                    Vec3(-r * 0.72f, 0f, rng.signed(r * 0.14f)) to (r * 0.52f),
                    Vec3(r * 0.74f, r * 0.04f, rng.signed(r * 0.14f)) to (r * 0.54f),
                    Vec3(-r * 0.30f, r * 0.34f, r * 0.28f) to (r * 0.48f),
                    Vec3(r * 0.34f, r * 0.28f, -r * 0.26f) to (r * 0.46f),
                    Vec3(0f, -r * 0.05f, -r * 0.38f) to (r * 0.42f)
                )
                lobeOffsets.forEachIndexed { idx, (pos, rad) ->
                    builder.addDisplacedSphere(pos, rad, 10, 7, seed + (idx + 1) * 37, 0.11f, if (idx % 2 == 0) mainCol else shadeCol)
                }
            }

            OrganicKind.ROCK -> {
                val col = floatArrayOf(baseR, baseG, baseB)
                builder.addDisplacedSphere(
                    center = Vec3(0f, r * 0.45f, 0f),
                    radius = r,
                    lonSegs = 14,
                    latSegs = 10,
                    seed = seed,
                    noiseAmount = 0.34f,
                    colorRgb = col,
                    flattenY = 0.72f
                )
            }
        }
        return builder.build(useVertexColors = true)
    }

    /**
     * 5. GPU-Instanced Particle Effect Baker (RAIN, FLOWER_PETALS, FIREFLIES, SNOW):
     * All particle nodes share ONE identical [MeshData] & [MaterialData] instance so
     * [InstancedBatchPlanner] batches them into a single GPU instanced draw call!
     */
    fun createParticleEffectNodes(
        preset: ParticlePreset,
        count: Int = 24,
        areaRadius: Float = 4.0f,
        startFrame: Int = 0,
        endFrame: Int = 90,
        seed: Int = 13
    ): ParticleBakeResult {
        val safeCount = count.coerceIn(2, 120)
        val safeRadius = if (areaRadius.isFinite()) areaRadius.coerceIn(0.5f, 40f) else 4.0f
        val safeStart = startFrame.coerceIn(0, 17_990)
        val safeEnd = endFrame.coerceIn(safeStart + 4, 18_000)
        val rng = DeterministicGeoRng(seed.toLong() * 79L + preset.ordinal * 613L)

        // Single shared MeshData & MaterialData for 100% GPU instancing eligibility!
        val sharedMesh = when (preset) {
            ParticlePreset.RAIN -> PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
            ParticlePreset.FLOWER_PETALS -> PrimitiveMeshFactory.createPrimitive(PrimitiveKind.PLANE)
            ParticlePreset.FIREFLIES -> PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE)
            ParticlePreset.SNOW -> PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE)
        }
        val sharedMaterial = MaterialData(
            name = "${preset.label} Particle Mat",
            baseColor = preset.defaultColorHex,
            roughness = if (preset == ParticlePreset.FIREFLIES) 0.15f else 0.42f,
            metallic = if (preset == ParticlePreset.RAIN) 0.25f else 0.05f,
            opacity = 1.0f,
            unlit = preset == ParticlePreset.FIREFLIES,
            cullMode = if (preset == ParticlePreset.FLOWER_PETALS) CullMode.NONE else CullMode.AUTO
        )

        val nodes = ArrayList<SceneNode>(safeCount)
        val keyframes = ArrayList<Keyframe>(safeCount * 10)
        val sampleSteps = min(10, max(4, (safeEnd - safeStart) / 9))

        for (i in 0 until safeCount) {
            val angle = rng.nextFloat() * 2f * PI.toFloat()
            val dist = sqrt(rng.nextFloat()) * safeRadius
            val baseX = cos(angle) * dist
            val baseZ = sin(angle) * dist
            val phase = rng.nextFloat() * 2f * PI.toFloat()

            val scaleVec = when (preset) {
                ParticlePreset.RAIN -> Vec3(0.025f, 0.28f, 0.025f)
                ParticlePreset.FLOWER_PETALS -> Vec3(0.14f, 0.02f, 0.10f)
                ParticlePreset.FIREFLIES -> Vec3(0.075f, 0.075f, 0.075f)
                ParticlePreset.SNOW -> Vec3(0.07f, 0.07f, 0.07f)
            }
            val startY = when (preset) {
                ParticlePreset.RAIN -> 4.5f + rng.nextFloat() * 3.5f
                ParticlePreset.FLOWER_PETALS -> 3.6f + rng.nextFloat() * 2.8f
                ParticlePreset.FIREFLIES -> 0.5f + rng.nextFloat() * 2.4f
                ParticlePreset.SNOW -> 4.2f + rng.nextFloat() * 3.0f
            }

            val node = SceneNode(
                name = "${preset.label}_${i + 1}",
                nodeType = NodeType.MESH,
                primitiveKind = when (preset) {
                    ParticlePreset.RAIN -> PrimitiveKind.CYLINDER
                    ParticlePreset.FLOWER_PETALS -> PrimitiveKind.PLANE
                    else -> PrimitiveKind.SPHERE
                },
                transform = Transform3D(
                    position = Vec3(baseX, startY, baseZ),
                    scale = scaleVec
                ),
                mesh = sharedMesh,
                material = sharedMaterial
            )
            nodes.add(node)

            for (s in 0..sampleSteps) {
                val u = s.toFloat() / sampleSteps.toFloat()
                val frame = safeStart + ((safeEnd - safeStart) * u).roundToInt()
                val pos = when (preset) {
                    ParticlePreset.RAIN -> Vec3(
                        baseX + u * 0.45f,
                        startY - u * (startY + 0.4f),
                        baseZ
                    )
                    ParticlePreset.FLOWER_PETALS -> Vec3(
                        baseX + sin(phase + u * 5.2f) * 0.65f,
                        (startY * (1f - u)).coerceAtLeast(0.05f),
                        baseZ + cos(phase + u * 4.4f) * 0.65f
                    )
                    ParticlePreset.FIREFLIES -> Vec3(
                        baseX + sin(phase + u * 6.28f) * 0.85f,
                        (startY + sin(phase * 1.7f + u * 9.42f) * 0.55f).coerceAtLeast(0.25f),
                        baseZ + cos(phase + u * 5.0f) * 0.85f
                    )
                    ParticlePreset.SNOW -> Vec3(
                        baseX + sin(phase + u * 4.0f) * 0.5f,
                        (startY * (1f - u)).coerceAtLeast(0.05f),
                        baseZ + cos(phase + u * 3.2f) * 0.5f
                    )
                }
                keyframes.add(
                    Keyframe(
                        targetNodeId = node.id,
                        frame = frame,
                        property = KeyframeProperty.POSITION,
                        vec3Value = pos,
                        interpolation = InterpolationType.LINEAR
                    )
                )
                if (preset == ParticlePreset.FLOWER_PETALS) {
                    keyframes.add(
                        Keyframe(
                            targetNodeId = node.id,
                            frame = frame,
                            property = KeyframeProperty.ROTATION,
                            vec3Value = Vec3(
                                sin(phase + u * 6f) * 45f,
                                (phase * 57.3f + u * 360f) % 360f,
                                cos(phase + u * 5f) * 35f
                            ),
                            interpolation = InterpolationType.LINEAR
                        )
                    )
                }
            }
        }

        return ParticleBakeResult(nodes = nodes, keyframes = keyframes)
    }

    /**
     * 6. Follow-Path Spline Animation: samples Catmull-Rom spline through [pathPoints]
     * generating smooth `POSITION` keyframes and optional tangent-aligned `ROTATION` keyframes.
     */
    fun generateFollowPathKeyframes(
        nodeId: String,
        pathPoints: List<Vec3>,
        startFrame: Int = 0,
        endFrame: Int = 90,
        autoOrient: Boolean = true
    ): List<Keyframe> {
        if (pathPoints.size < 2) return emptyList()
        val safeStart = startFrame.coerceIn(0, 17_990)
        val safeEnd = endFrame.coerceIn(safeStart + 2, 18_000)
        val span = safeEnd - safeStart
        val segments = min(span, max(8, min(64, pathPoints.size * 8)))

        val keyframes = ArrayList<Keyframe>((segments + 1) * (if (autoOrient) 2 else 1))
        var prevYawDeg = 0f
        var hasPrevYaw = false

        for (s in 0..segments) {
            val t = s.toFloat() / segments.toFloat()
            val frame = safeStart + (span * t).roundToInt()
            val pos = sampleCatmullRom(pathPoints, t)
            keyframes.add(
                Keyframe(
                    targetNodeId = nodeId,
                    frame = frame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = pos,
                    interpolation = InterpolationType.LINEAR
                )
            )
            if (autoOrient) {
                val tPrev = (t - 0.01f).coerceAtLeast(0f)
                val tNext = (t + 0.01f).coerceAtMost(1f)
                val tangent = (sampleCatmullRom(pathPoints, tNext) - sampleCatmullRom(pathPoints, tPrev)).let {
                    if (it.length() > 1e-5f) it.normalized() else Vec3(0f, 0f, 1f)
                }
                val rawYawDeg = atan2(tangent.x, tangent.z) * (180f / PI.toFloat())
                val yawDeg = if (!hasPrevYaw) {
                    hasPrevYaw = true
                    rawYawDeg
                } else {
                    var delta = (rawYawDeg - prevYawDeg) % 360f
                    if (delta > 180f) delta -= 360f
                    if (delta < -180f) delta += 360f
                    prevYawDeg + delta
                }
                prevYawDeg = yawDeg
                val pitchDeg = -asin(tangent.y.coerceIn(-0.999f, 0.999f)) * (180f / PI.toFloat())
                keyframes.add(
                    Keyframe(
                        targetNodeId = nodeId,
                        frame = frame,
                        property = KeyframeProperty.ROTATION,
                        vec3Value = Vec3(pitchDeg, yawDeg, 0f),
                        interpolation = InterpolationType.LINEAR
                    )
                )
            }
        }
        return keyframes
    }

    /**
     * Evaluates a smooth Catmull-Rom spline across [points] at normalized parameter [t] in `[0, 1]`.
     */
    fun sampleCatmullRom(points: List<Vec3>, t: Float): Vec3 {
        if (points.isEmpty()) return Vec3.ZERO
        if (points.size == 1) return points[0]
        val clampedT = t.coerceIn(0f, 1f)
        val segCount = points.size - 1
        val scaled = clampedT * segCount
        val segIdx = min(segCount - 1, scaled.toInt())
        val u = scaled - segIdx

        val p0 = points[max(0, segIdx - 1)]
        val p1 = points[segIdx]
        val p2 = points[min(points.size - 1, segIdx + 1)]
        val p3 = points[min(points.size - 1, segIdx + 2)]

        val u2 = u * u
        val u3 = u2 * u

        fun evalComp(c0: Float, c1: Float, c2: Float, c3: Float): Float = 0.5f * (
            (2f * c1) +
            (-c0 + c2) * u +
            (2f * c0 - 5f * c1 + 4f * c2 - c3) * u2 +
            (-c0 + 3f * c1 - 3f * c2 + c3) * u3
        )

        return Vec3(
            evalComp(p0.x, p1.x, p2.x, p3.x),
            evalComp(p0.y, p1.y, p2.y, p3.y),
            evalComp(p0.z, p1.z, p2.z, p3.z)
        )
    }

    // ---------- Internal Builder & Deterministic RNG ----------

    private class DeterministicGeoRng(seed: Long) {
        private var state: Long = (seed xor 0x5DEECE66DL) and ((1L shl 48) - 1)
        fun nextFloat(): Float {
            state = (state * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1)
            return ((state ushr 24).toInt().toFloat() / (1 shl 24).toFloat()).coerceIn(0f, 0.999999f)
        }
        fun signed(amplitude: Float): Float = (nextFloat() * 2f - 1f) * amplitude
    }

    private class ColoredMeshBuilder {
        private val verts = ArrayList<Float>(1024)
        private val uvs = ArrayList<Float>(768)
        private val cols = ArrayList<Float>(1024)
        private val indices = ArrayList<Int>(2048)

        private fun addVertex(x: Float, y: Float, z: Float, u: Float, v: Float, rgb: FloatArray): Int {
            val id = verts.size / 3
            verts.add(x); verts.add(y); verts.add(z)
            uvs.add(u); uvs.add(v)
            cols.add(rgb[0]); cols.add(rgb[1]); cols.add(rgb[2])
            return id
        }

        fun addTaperedCylinder(
            start: Vec3,
            end: Vec3,
            rStart: Float,
            rEnd: Float,
            segs: Int,
            rgb: FloatArray
        ) {
            val axis = end - start
            if (axis.length() < 1e-4f) return
            val dir = axis.normalized()
            val upHint = if (kotlin.math.abs(dir.y) < 0.9f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
            val right = dir.cross(upHint).normalized()
            val fwd = dir.cross(right).normalized()

            val baseIdx = verts.size / 3
            for (s in 0..segs) {
                val u = s.toFloat() / segs.toFloat()
                val ang = u * 2f * PI.toFloat()
                val ca = cos(ang); val sa = sin(ang)
                val ox = right.x * ca + fwd.x * sa
                val oy = right.y * ca + fwd.y * sa
                val oz = right.z * ca + fwd.z * sa
                addVertex(start.x + ox * rStart, start.y + oy * rStart, start.z + oz * rStart, u, 0f, rgb)
                addVertex(end.x + ox * rEnd, end.y + oy * rEnd, end.z + oz * rEnd, u, 1f, rgb)
            }
            for (s in 0 until segs) {
                val a = baseIdx + s * 2
                val b = a + 1
                val c = a + 2
                val d = a + 3
                indices.add(a); indices.add(c); indices.add(b)
                indices.add(b); indices.add(c); indices.add(d)
            }
        }

        fun addCone(baseCenter: Vec3, radius: Float, height: Float, segs: Int, rgb: FloatArray) {
            val apexIdx = addVertex(baseCenter.x, baseCenter.y + height, baseCenter.z, 0.5f, 1f, rgb)
            val centerIdx = addVertex(baseCenter.x, baseCenter.y, baseCenter.z, 0.5f, 0f, rgb)
            val ringBase = verts.size / 3
            for (s in 0..segs) {
                val u = s.toFloat() / segs.toFloat()
                val ang = u * 2f * PI.toFloat()
                addVertex(baseCenter.x + cos(ang) * radius, baseCenter.y, baseCenter.z + sin(ang) * radius, u, 0f, rgb)
            }
            for (s in 0 until segs) {
                val a = ringBase + s
                val b = a + 1
                indices.add(a); indices.add(apexIdx); indices.add(b)
                indices.add(centerIdx); indices.add(a); indices.add(b)
            }
        }

        fun addDisplacedSphere(
            center: Vec3,
            radius: Float,
            lonSegs: Int,
            latSegs: Int,
            seed: Int,
            noiseAmount: Float,
            colorRgb: FloatArray,
            flattenY: Float = 1.0f
        ) {
            val baseIdx = verts.size / 3
            val stride = lonSegs + 1
            for (lat in 0..latSegs) {
                val v = lat.toFloat() / latSegs.toFloat()
                val phi = v * PI.toFloat()
                val sp = sin(phi)
                val cp = cos(phi)
                for (lon in 0..lonSegs) {
                    val u = lon.toFloat() / lonSegs.toFloat()
                    val theta = u * 2f * PI.toFloat()
                    val dx = sp * cos(theta)
                    val dy = cp
                    val dz = sp * sin(theta)
                    val n = MeshModifiersEngine.sampleFbm3D(dx * 2.1f, dy * 2.1f, dz * 2.1f, seed)
                    val r = radius * (1f + n * noiseAmount).coerceAtLeast(0.25f)
                    val shade = (0.86f + dy * 0.14f).coerceIn(0.65f, 1.08f)
                    val c = floatArrayOf(
                        (colorRgb[0] * shade).coerceIn(0f, 1f),
                        (colorRgb[1] * shade).coerceIn(0f, 1f),
                        (colorRgb[2] * shade).coerceIn(0f, 1f)
                    )
                    addVertex(center.x + dx * r, center.y + dy * r * flattenY, center.z + dz * r, u, v, c)
                }
            }
            for (lat in 0 until latSegs) {
                for (lon in 0 until lonSegs) {
                    val a = baseIdx + lat * stride + lon
                    val b = a + 1
                    val c = baseIdx + (lat + 1) * stride + lon
                    val d = c + 1
                    indices.add(a); indices.add(b); indices.add(c)
                    indices.add(b); indices.add(d); indices.add(c)
                }
            }
        }

        fun build(useVertexColors: Boolean): MeshData {
            val vArr = verts.toFloatArray()
            val iArr = indices.toIntArray()
            val nArr = MeshModifiersEngine.computeSmoothNormals(vArr, iArr)
            return MeshData(
                vertices = vArr,
                normals = nArr,
                uvs = uvs.toFloatArray(),
                indices = iArr,
                colors = cols.toFloatArray(),
                useVertexColors = useVertexColors
            )
        }
    }
}
