package com.example.engine.model

import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class HairPreset(val label: String) {
    PONYTAIL("Ponytail"),
    ANIME_BANGS("Anime Bangs"),
    BOB_CUT("Bob Cut"),
    SPIKY("Spiky"),
    LONG_FLOW("Long Flow");

    companion object {
        fun fromString(raw: String): HairPreset = when (
            raw.trim().uppercase().replace('-', '_').replace(' ', '_')
        ) {
            "PONYTAIL", "PONY" -> PONYTAIL
            "ANIME_BANGS", "BANGS", "FRINGE" -> ANIME_BANGS
            "BOB_CUT", "BOB" -> BOB_CUT
            "SPIKY", "SPIKE", "SHONEN" -> SPIKY
            "LONG_FLOW", "LONG", "FLOWING" -> LONG_FLOW
            else -> PONYTAIL
        }
    }
}

/**
 * 100% offline Curve-to-Mesh low-poly Hair Builder Engine.
 * Generates tapered stylized hair strand meshes strictly capped at <= 1,500 triangles total,
 * with automatic BoneSocketAttachment snapping to rigged characters' Head bone or unrigged head-top anchors.
 */
object HairBuilderEngine {

    const val MAX_HAIR_TRIANGLES = 1500
    private const val CROSS_SIDES = 4

    fun createHairStrandNode(
        targetHead: SceneNode? = null,
        style: HairPreset = HairPreset.PONYTAIL,
        count: Int = 8,
        length: Float = 0.45f,
        taper: Float = 0.15f,
        colorHex: Long = 0xFF2B1D14L,
        nodeName: String? = null
    ): SceneNode {
        val safeCount = count.coerceIn(3, 24)
        val safeLength = length.coerceIn(0.12f, 1.40f)
        val safeTaper = taper.coerceIn(0.02f, 0.85f)

        val mesh = buildHairMesh(
            style = style,
            strandCount = safeCount,
            length = safeLength,
            taper = safeTaper
        )

        // Resolve attachment to targetHead (BoneSocketAttachment if rigged, head-top anchor if unrigged)
        var attachedNodeId: String? = null
        var attachedBoneName: String? = null
        var socketOffsetPos = Vec3.ZERO
        var worldPos = Vec3(0f, 1.62f, 0f)
        var parentId: String? = null

        if (targetHead != null) {
            val skel = targetHead.skeleton
            if (skel != null && skel.bones.isNotEmpty()) {
                val headBone = resolveHeadBone(skel)
                attachedNodeId = targetHead.id
                attachedBoneName = headBone.name
                val headRadius = (headBone.length * 0.48f).coerceIn(0.08f, 0.24f)
                socketOffsetPos = when (style) {
                    HairPreset.PONYTAIL -> Vec3(0f, headRadius * 0.75f, -headRadius * 0.72f)
                    HairPreset.ANIME_BANGS -> Vec3(0f, headRadius * 0.85f, headRadius * 0.48f)
                    HairPreset.BOB_CUT -> Vec3(0f, headRadius * 0.88f, 0f)
                    HairPreset.SPIKY -> Vec3(0f, headRadius * 0.92f, 0f)
                    HairPreset.LONG_FLOW -> Vec3(0f, headRadius * 0.86f, -headRadius * 0.12f)
                }
                worldPos = targetHead.transform.position + Vec3(0f, headBone.localOffset.y + headRadius, 0f)
            } else {
                val bounds = targetHead.mesh?.computeLocalBounds()
                val topY = bounds?.max?.y ?: 0.5f
                val depthZ = ((bounds?.max?.z ?: 0.25f) - (bounds?.min?.z ?: -0.25f)) * 0.5f
                val localOffset = when (style) {
                    HairPreset.PONYTAIL -> Vec3(0f, topY * 0.88f, -depthZ * 0.75f)
                    HairPreset.ANIME_BANGS -> Vec3(0f, topY * 0.94f, depthZ * 0.45f)
                    else -> Vec3(0f, topY * 0.95f, 0f)
                }
                parentId = targetHead.id
                worldPos = localOffset
            }
        }

        val resolvedName = nodeName?.takeIf { it.isNotBlank() } ?: buildString {
            append(style.label)
            if (targetHead != null) {
                append(" (")
                append(targetHead.name.take(18))
                append(")")
            }
        }

        // Attach a default ponytail/long-flow spring bone config for instant secondary bounce when rigged
        val defaultSpring = if (style == HairPreset.PONYTAIL || style == HairPreset.LONG_FLOW) {
            listOf(SpringBoneConfig(boneName = "Hair_Root", stiffness = 0.42f, damping = 0.26f, gravity = 0.34f))
        } else {
            emptyList()
        }

        return SceneNode(
            id = UUID.randomUUID().toString(),
            parentId = parentId,
            name = resolvedName,
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = worldPos),
            mesh = mesh,
            material = MaterialData(
                name = "${style.label} Hair",
                baseColor = colorHex,
                roughness = 0.38f,
                metallic = 0.04f,
                shaderStyle = "TOON",
                toonSteps = 3,
                toonOutlineWidth = 0.014f,
                toonRimStrength = 0.45f,
                cullMode = CullMode.NONE
            ),
            categoryTag = CharacterCategory.CUSTOM.name,
            attachedToNodeId = attachedNodeId,
            attachedBoneName = attachedBoneName,
            socketOffsetPos = socketOffsetPos,
            springBones = defaultSpring
        )
    }

    /**
     * Generates a pure tapered low-poly hair mesh guaranteed to stay <= [MAX_HAIR_TRIANGLES] triangles.
     */
    fun buildHairMesh(
        style: HairPreset,
        strandCount: Int = 8,
        length: Float = 0.45f,
        taper: Float = 0.15f
    ): MeshData {
        val safeCount = strandCount.coerceIn(3, 24)
        val safeLength = length.coerceIn(0.12f, 1.40f)
        val safeTaper = taper.coerceIn(0.02f, 0.85f)

        // Each strand uses (segments * CROSS_SIDES * 2 + CROSS_SIDES) triangles.
        // Solve segments dynamically so total triangles are strictly <= MAX_HAIR_TRIANGLES.
        val maxTrisPerStrand = (MAX_HAIR_TRIANGLES / safeCount).coerceAtLeast(12)
        val maxSegs = ((maxTrisPerStrand - CROSS_SIDES) / (CROSS_SIDES * 2)).coerceIn(3, 8)
        val segments = when (style) {
            HairPreset.SPIKY -> min(maxSegs, 4)
            HairPreset.ANIME_BANGS -> min(maxSegs, 5)
            HairPreset.BOB_CUT -> min(maxSegs, 5)
            HairPreset.PONYTAIL -> min(maxSegs, 6)
            HairPreset.LONG_FLOW -> min(maxSegs, 7)
        }.coerceAtLeast(3)

        val verts = ArrayList<Float>(safeCount * (segments + 2) * CROSS_SIDES * 3)
        val norms = ArrayList<Float>(safeCount * (segments + 2) * CROSS_SIDES * 3)
        val uvs = ArrayList<Float>(safeCount * (segments + 2) * CROSS_SIDES * 2)
        val indices = ArrayList<Int>(safeCount * (segments * CROSS_SIDES * 2 + CROSS_SIDES) * 3)

        for (sIdx in 0 until safeCount) {
            val frac = if (safeCount == 1) 0.5f else sIdx.toFloat() / (safeCount - 1).toFloat()
            val angle = (sIdx.toFloat() / safeCount.toFloat()) * (2f * PI.toFloat())
            val jitter = sin(sIdx * 3.17f + 0.7f) * 0.14f

            val (p0, p1, p2, p3, baseRadius) = strandControlPoints(
                style = style,
                sIdx = sIdx,
                count = safeCount,
                frac = frac,
                angle = angle,
                length = safeLength,
                jitter = jitter
            )

            appendTaperedStrand(
                p0 = p0,
                p1 = p1,
                p2 = p2,
                p3 = p3,
                baseRadius = baseRadius,
                tipScale = safeTaper,
                segments = segments,
                verts = verts,
                norms = norms,
                uvs = uvs,
                indices = indices
            )
        }

        val vArr = FloatArray(verts.size) { verts[it] }
        val nArr = FloatArray(norms.size) { norms[it] }
        val uvArr = FloatArray(uvs.size) { uvs[it] }
        val iArr = IntArray(indices.size) { indices[it] }
        return MeshData(vertices = vArr, normals = nArr, uvs = uvArr, indices = iArr)
    }

    private data class StrandCurve(
        val p0: Vec3,
        val p1: Vec3,
        val p2: Vec3,
        val p3: Vec3,
        val baseRadius: Float
    )

    private fun strandControlPoints(
        style: HairPreset,
        sIdx: Int,
        count: Int,
        frac: Float,
        angle: Float,
        length: Float,
        jitter: Float
    ): StrandCurve {
        return when (style) {
            HairPreset.PONYTAIL -> {
                val ringR = 0.032f
                val ox = cos(angle) * ringR
                val oy = sin(angle) * ringR * 0.75f
                val spread = 0.055f + (sIdx % 3) * 0.015f
                val p0 = Vec3(ox, oy, 0f)
                val p1 = Vec3(ox * 1.4f, oy + 0.06f, -length * 0.34f)
                val p2 = Vec3(ox * 2.1f + cos(angle) * spread, oy - length * 0.42f, -length * 0.56f)
                val p3 = Vec3(ox * 1.5f + cos(angle) * (spread * 0.8f), oy - length * 0.96f, -length * 0.44f + jitter * 0.08f)
                StrandCurve(p0, p1, p2, p3, baseRadius = 0.044f)
            }
            HairPreset.ANIME_BANGS -> {
                val fanAngle = (frac - 0.5f) * 1.45f // ~83 deg across forehead
                val headR = 0.13f
                val sx = sin(fanAngle) * headR
                val sz = cos(fanAngle) * headR * 0.42f
                val dropLen = length * (0.62f + 0.28f * (1f - kotlin.math.abs(frac - 0.5f) * 1.4f))
                val curlX = (frac - 0.5f) * 0.05f
                val p0 = Vec3(sx * 0.55f, 0.035f, -0.02f)
                val p1 = Vec3(sx * 0.95f, 0.01f, sz + 0.05f)
                val p2 = Vec3(sx * 1.05f + curlX, -dropLen * 0.55f, sz + 0.075f)
                val p3 = Vec3(sx * 0.92f + curlX * 1.3f, -dropLen, sz + 0.03f + jitter * 0.03f)
                StrandCurve(p0, p1, p2, p3, baseRadius = 0.034f)
            }
            HairPreset.BOB_CUT -> {
                val crownR = 0.135f
                val sx = cos(angle) * crownR
                val sz = sin(angle) * crownR
                val dropLen = length * (0.72f + jitter * 0.12f)
                val p0 = Vec3(sx * 0.25f, 0.045f, sz * 0.25f)
                val p1 = Vec3(sx * 0.95f, 0.01f, sz * 0.95f)
                val p2 = Vec3(sx * 1.18f, -dropLen * 0.52f, sz * 1.18f)
                val p3 = Vec3(sx * 0.88f, -dropLen, sz * 0.88f)
                StrandCurve(p0, p1, p2, p3, baseRadius = 0.046f)
            }
            HairPreset.SPIKY -> {
                val layer = if (sIdx % 2 == 0) 0.11f else 0.07f
                val dirX = cos(angle)
                val dirZ = sin(angle)
                val elev = 0.45f + (sIdx % 3) * 0.28f
                val spikeLen = length * (0.55f + (sIdx % 3) * 0.18f)
                val p0 = Vec3(dirX * layer * 0.5f, 0.02f, dirZ * layer * 0.5f)
                val p1 = Vec3(dirX * (layer + spikeLen * 0.30f), 0.05f + spikeLen * elev * 0.45f, dirZ * (layer + spikeLen * 0.30f))
                val p2 = Vec3(dirX * (layer + spikeLen * 0.65f), 0.05f + spikeLen * elev * 0.78f, dirZ * (layer + spikeLen * 0.65f))
                val p3 = Vec3(dirX * (layer + spikeLen), spikeLen * elev * 0.65f + jitter * 0.06f, dirZ * (layer + spikeLen))
                StrandCurve(p0, p1, p2, p3, baseRadius = 0.042f)
            }
            HairPreset.LONG_FLOW -> {
                // Sweep mostly around back & sides so face stays visible
                val arc = -PI.toFloat() * 0.15f + frac * (PI.toFloat() * 1.30f)
                val crownR = 0.138f
                val sx = cos(arc) * crownR
                val sz = -kotlin.math.abs(sin(arc)) * crownR - 0.01f
                val wave = sin(frac * 6.28f) * 0.045f
                val flowLen = length * (1.05f + jitter * 0.15f)
                val p0 = Vec3(sx * 0.25f, 0.045f, sz * 0.25f)
                val p1 = Vec3(sx * 1.05f, -0.02f, sz * 1.05f)
                val p2 = Vec3(sx * 1.24f + wave, -flowLen * 0.54f, sz * 1.22f - 0.05f)
                val p3 = Vec3(sx * 1.12f - wave * 0.6f, -flowLen, sz * 1.10f - 0.03f)
                StrandCurve(p0, p1, p2, p3, baseRadius = 0.048f)
            }
        }
    }

    private fun evalBezier(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, t: Float): Vec3 {
        val u = 1f - t
        val u2 = u * u
        val u3 = u2 * u
        val t2 = t * t
        val t3 = t2 * t
        return Vec3(
            u3 * p0.x + 3f * u2 * t * p1.x + 3f * u * t2 * p2.x + t3 * p3.x,
            u3 * p0.y + 3f * u2 * t * p1.y + 3f * u * t2 * p2.y + t3 * p3.y,
            u3 * p0.z + 3f * u2 * t * p1.z + 3f * u * t2 * p2.z + t3 * p3.z
        )
    }

    private fun evalBezierTangent(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, t: Float): Vec3 {
        val u = 1f - t
        val tx = 3f * u * u * (p1.x - p0.x) + 6f * u * t * (p2.x - p1.x) + 3f * t * t * (p3.x - p2.x)
        val ty = 3f * u * u * (p1.y - p0.y) + 6f * u * t * (p2.y - p1.y) + 3f * t * t * (p3.y - p2.y)
        val tz = 3f * u * u * (p1.z - p0.z) + 6f * u * t * (p2.z - p1.z) + 3f * t * t * (p3.z - p2.z)
        val len = sqrt(tx * tx + ty * ty + tz * tz)
        return if (len > 1e-5f) Vec3(tx / len, ty / len, tz / len) else Vec3(0f, -1f, 0f)
    }

    private fun appendTaperedStrand(
        p0: Vec3,
        p1: Vec3,
        p2: Vec3,
        p3: Vec3,
        baseRadius: Float,
        tipScale: Float,
        segments: Int,
        verts: ArrayList<Float>,
        norms: ArrayList<Float>,
        uvs: ArrayList<Float>,
        indices: ArrayList<Int>
    ) {
        val baseVertexStart = verts.size / 3

        for (seg in 0..segments) {
            val t = seg.toFloat() / segments.toFloat()
            val center = evalBezier(p0, p1, p2, p3, t)
            val tangent = evalBezierTangent(p0, p1, p2, p3, t)

            val refUp = if (kotlin.math.abs(tangent.y) < 0.92f) Vec3(0f, 1f, 0f) else Vec3(1f, 0f, 0f)
            val side = tangent.cross(refUp).normalized()
            val binorm = side.cross(tangent).normalized()

            // Smooth anime ribbon profile: slightly wider than thick, tapering cleanly to tip
            val profile = (1f - t * t * (1f - tipScale)).coerceAtLeast(0.02f)
            val rx = baseRadius * profile * 1.35f
            val ry = baseRadius * profile * 0.65f

            for (c in 0 until CROSS_SIDES) {
                val theta = (c.toFloat() / CROSS_SIDES.toFloat()) * (2f * PI.toFloat())
                val cs = cos(theta)
                val sn = sin(theta)
                val ox = side.x * (cs * rx) + binorm.x * (sn * ry)
                val oy = side.y * (cs * rx) + binorm.y * (sn * ry)
                val oz = side.z * (cs * rx) + binorm.z * (sn * ry)

                verts.add(center.x + ox)
                verts.add(center.y + oy)
                verts.add(center.z + oz)

                val nLen = sqrt(ox * ox + oy * oy + oz * oz).coerceAtLeast(1e-5f)
                norms.add(ox / nLen)
                norms.add(oy / nLen)
                norms.add(oz / nLen)

                uvs.add(c.toFloat() / CROSS_SIDES.toFloat())
                uvs.add(t)
            }
        }

        // Sharp tip vertex so every hair lock finishes in a crisp anime point
        val tipCenter = evalBezier(p0, p1, p2, p3, 1.0f)
        val tipTangent = evalBezierTangent(p0, p1, p2, p3, 1.0f)
        val tipIdx = verts.size / 3
        verts.add(tipCenter.x + tipTangent.x * baseRadius * 0.65f)
        verts.add(tipCenter.y + tipTangent.y * baseRadius * 0.65f)
        verts.add(tipCenter.z + tipTangent.z * baseRadius * 0.65f)
        norms.add(tipTangent.x)
        norms.add(tipTangent.y)
        norms.add(tipTangent.z)
        uvs.add(0.5f)
        uvs.add(1.0f)

        // Side quads between rings
        for (seg in 0 until segments) {
            val r0 = baseVertexStart + seg * CROSS_SIDES
            val r1 = baseVertexStart + (seg + 1) * CROSS_SIDES
            for (c in 0 until CROSS_SIDES) {
                val cNext = (c + 1) % CROSS_SIDES
                val i00 = r0 + c
                val i01 = r0 + cNext
                val i10 = r1 + c
                val i11 = r1 + cNext
                indices.add(i00); indices.add(i10); indices.add(i01)
                indices.add(i01); indices.add(i10); indices.add(i11)
            }
        }

        // Tip cone cap
        val lastRing = baseVertexStart + segments * CROSS_SIDES
        for (c in 0 until CROSS_SIDES) {
            val cNext = (c + 1) % CROSS_SIDES
            indices.add(lastRing + c)
            indices.add(tipIdx)
            indices.add(lastRing + cNext)
        }
    }

    private fun resolveHeadBone(skeleton: SkeletonData): BoneNode {
        skeleton.bones.firstOrNull { it.id.equals("head", ignoreCase = true) || it.name.equals("Head", ignoreCase = true) }
            ?.let { return it }
        skeleton.bones.firstOrNull { it.name.contains("head", ignoreCase = true) || it.id.contains("head", ignoreCase = true) }
            ?.let { return it }
        skeleton.bones.firstOrNull { it.name.contains("neck", ignoreCase = true) }
            ?.let { return it }
        return skeleton.bones.maxByOrNull { it.localOffset.y } ?: skeleton.bones.first()
    }
}
