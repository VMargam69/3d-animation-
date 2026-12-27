package com.example.engine.scripting

import com.example.engine.model.CameraData
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Universal, zero-hardcoding Studio Lookdev, Auto Hero Framing & Deterministic Lookdev QA Director.
 * Dynamically scales lighting rigs and camera framing to any world-space subject size
 * (from miniature props to full architectural scenes).
 */
object StudioLookdevDirector {

    data class BoundsResult(
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
        val minZ: Float,
        val maxZ: Float,
        val center: Vec3,
        val radius: Float,
        val height: Float,
        val hasGeometry: Boolean
    )

    data class LookdevResult(
        val preset: String,
        val lightsAdded: Int,
        val totalLights: Int,
        val radius: Float,
        val center: Vec3,
        val summary: String
    )

    data class AutoFrameResult(
        val cameraName: String,
        val angle: String,
        val lensMm: Float,
        val fovDeg: Float,
        val distance: Float,
        val position: Vec3,
        val target: Vec3,
        val summary: String
    )

    data class LookdevAuditReport(
        val status: String,
        val lightCount: Int,
        val hasActiveCamera: Boolean,
        val nearClipOk: Boolean,
        val issues: List<String>,
        val summary: String
    )

    private data class LightSpec(
        val name: String,
        val type: LightType,
        val colorHex: Long,
        val intensity: Float,
        val castShadows: Boolean,
        val offsetDir: Vec3
    )

    private const val MAX_LIGHTS = 8
    private const val STUDIO_LIGHT_PREFIX = "Studio_"
    const val HERO_CAMERA_NAME = "Studio_Hero_Cam"

    fun computeWorldBounds(nodes: List<SceneNode>, targetName: String? = null): BoundsResult {
        val wanted = targetName?.trim()?.takeIf { it.isNotEmpty() }
        val candidates = if (wanted != null) {
            val exact = nodes.filter { it.nodeType == NodeType.MESH && it.mesh != null && it.name.equals(wanted, ignoreCase = true) }
            if (exact.isNotEmpty()) exact else nodes.filter { it.visible && it.nodeType == NodeType.MESH && it.mesh != null }
        } else {
            nodes.filter { it.visible && it.nodeType == NodeType.MESH && it.mesh != null }
        }

        if (candidates.isEmpty()) {
            return defaultBounds()
        }

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var anyFinite = false

        for (node in candidates) {
            val mesh = node.mesh ?: continue
            val v = mesh.vertices
            val vc = mesh.vertexCount
            if (vc <= 0) continue
            val t = node.transform
            val sx = t.scale.x
            val sy = t.scale.y
            val sz = t.scale.z
            val rx = Math.toRadians(t.rotation.x.toDouble())
            val ry = Math.toRadians(t.rotation.y.toDouble())
            val rz = Math.toRadians(t.rotation.z.toDouble())
            val cx = cos(rx).toFloat(); val sxr = sin(rx).toFloat()
            val cy = cos(ry).toFloat(); val syr = sin(ry).toFloat()
            val cz = cos(rz).toFloat(); val szr = sin(rz).toFloat()
            val px = t.position.x
            val py = t.position.y
            val pz = t.position.z

            for (i in 0 until vc) {
                var x = v[i * 3] * sx
                var y = v[i * 3 + 1] * sy
                var z = v[i * 3 + 2] * sz
                if (!x.isFinite() || !y.isFinite() || !z.isFinite()) continue
                // Apply XYZ Euler rotation matching Transform3D
                if (rx != 0.0) {
                    val ny = y * cx - z * sxr
                    val nz = y * sxr + z * cx
                    y = ny; z = nz
                }
                if (ry != 0.0) {
                    val nx = x * cy + z * syr
                    val nz = -x * syr + z * cy
                    x = nx; z = nz
                }
                if (rz != 0.0) {
                    val nx = x * cz - y * szr
                    val ny = x * szr + y * cz
                    x = nx; y = ny
                }
                val wx = x + px
                val wy = y + py
                val wz = z + pz
                if (!wx.isFinite() || !wy.isFinite() || !wz.isFinite()) continue
                anyFinite = true
                if (wx < minX) minX = wx
                if (wx > maxX) maxX = wx
                if (wy < minY) minY = wy
                if (wy > maxY) maxY = wy
                if (wz < minZ) minZ = wz
                if (wz > maxZ) maxZ = wz
            }
        }

        if (!anyFinite) return defaultBounds()
        val center = Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
        val dx = (maxX - minX) * 0.5f
        val dy = (maxY - minY) * 0.5f
        val dz = (maxZ - minZ) * 0.5f
        val radius = max(0.05f, sqrt(dx * dx + dy * dy + dz * dz))
        val height = max(0.01f, maxY - minY)
        return BoundsResult(minX, maxX, minY, maxY, minZ, maxZ, center, radius, height, true)
    }

    private fun defaultBounds(): BoundsResult = BoundsResult(
        minX = -1f, maxX = 1f,
        minY = 0f, maxY = 1f,
        minZ = -1f, maxZ = 1f,
        center = Vec3(0f, 0.5f, 0f),
        radius = 1.5f,
        height = 1.0f,
        hasGeometry = false
    )

    fun applyStudioLighting(
        preset: String,
        nodes: MutableList<SceneNode>,
        intensityScale: Float = 1.0f,
        replaceAllLights: Boolean = false
    ): LookdevResult {
        val normPreset = normalizePreset(preset)
        val s = (if (intensityScale.isFinite()) intensityScale else 1.0f).coerceIn(0.2f, 3.0f)

        nodes.removeAll { node ->
            node.nodeType == NodeType.LIGHT &&
                (replaceAllLights || node.name.startsWith(STUDIO_LIGHT_PREFIX, ignoreCase = true))
        }

        val bounds = computeWorldBounds(nodes)
        val r = max(0.35f, bounds.radius)
        val c = bounds.center
        val d = r * 2.8f
        val lightRange = max(8f, r * 10f)

        val specs = buildLightSpecs(normPreset, s)
        val existingLights = nodes.count { it.nodeType == NodeType.LIGHT }
        val budget = (MAX_LIGHTS - existingLights).coerceAtLeast(0)
        var added = 0

        for (spec in specs) {
            if (added >= budget) break
            val pos = Vec3(
                c.x + spec.offsetDir.x * d,
                c.y + spec.offsetDir.y * d,
                c.z + spec.offsetDir.z * d
            )
            val rot = lookAtEulerDeg(pos, c)
            nodes.add(
                SceneNode(
                    name = spec.name,
                    nodeType = NodeType.LIGHT,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(position = pos, rotation = rot),
                    light = LightData(
                        lightType = spec.type,
                        color = spec.colorHex,
                        intensity = spec.intensity,
                        range = lightRange,
                        castShadows = spec.castShadows
                    )
                )
            )
            added++
        }

        val totalLights = nodes.count { it.nodeType == NodeType.LIGHT }
        val summary = "STUDIO_LIGHTING[$normPreset]: added=$added total=$totalLights radius=${"%.2f".format(r)} dist=${"%.2f".format(d)}"
        return LookdevResult(normPreset, added, totalLights, r, c, summary)
    }

    private fun normalizePreset(raw: String): String = when (raw.trim().lowercase()) {
        "product_softbox", "softbox", "product" -> "product_softbox"
        "dramatic_rim", "dramatic", "rim" -> "dramatic_rim"
        "outdoor_sun", "outdoor", "sun", "daylight" -> "outdoor_sun"
        "architectural", "arch", "exterior" -> "architectural"
        "clay_inspect", "clay", "inspect" -> "clay_inspect"
        else -> "three_point"
    }

    private fun buildLightSpecs(preset: String, s: Float): List<LightSpec> = when (preset) {
        "product_softbox" -> listOf(
            LightSpec("Studio_Key", LightType.POINT, 0xFFFFFFFF, 2.4f * s, true, Vec3(0.65f, 1.10f, 0.85f)),
            LightSpec("Studio_Fill", LightType.POINT, 0xFFF5F7FA, 1.35f * s, false, Vec3(-0.85f, 0.65f, 0.80f)),
            LightSpec("Studio_Rim", LightType.POINT, 0xFFFFFFFF, 1.55f * s, false, Vec3(0.0f, 1.35f, -0.85f)),
            LightSpec("Studio_Bounce", LightType.POINT, 0xFFFFF7ED, 0.45f * s, false, Vec3(0.0f, -0.35f, 0.60f))
        )
        "dramatic_rim" -> listOf(
            LightSpec("Studio_Rim", LightType.POINT, 0xFFDCEBFF, 2.8f * s, true, Vec3(-0.45f, 0.90f, -1.00f)),
            LightSpec("Studio_Key", LightType.POINT, 0xFFFFE5C4, 1.9f * s, true, Vec3(0.95f, 0.65f, 0.45f)),
            LightSpec("Studio_Fill", LightType.POINT, 0xFF6B8BB8, 0.35f * s, false, Vec3(-0.90f, 0.25f, 0.85f))
        )
        "outdoor_sun" -> listOf(
            LightSpec("Studio_Sun", LightType.DIRECTIONAL, 0xFFFFF6E0, 2.6f * s, true, Vec3(0.80f, 1.40f, 0.60f)),
            LightSpec("Studio_SkyFill", LightType.POINT, 0xFFB8D8FF, 0.95f * s, false, Vec3(-0.70f, 1.10f, -0.50f)),
            LightSpec("Studio_GroundBounce", LightType.POINT, 0xFFE8D5B7, 0.40f * s, false, Vec3(0.0f, -0.25f, 0.75f))
        )
        "architectural" -> listOf(
            LightSpec("Studio_Sun", LightType.DIRECTIONAL, 0xFFFFF9EE, 2.3f * s, true, Vec3(1.05f, 1.20f, 0.75f)),
            LightSpec("Studio_SkyFill", LightType.POINT, 0xFFDCE8F8, 1.05f * s, false, Vec3(-0.95f, 0.85f, 0.60f)),
            LightSpec("Studio_RearSep", LightType.POINT, 0xFFEEF4FF, 0.70f * s, false, Vec3(0.20f, 0.70f, -1.10f))
        )
        "clay_inspect" -> listOf(
            LightSpec("Studio_Key", LightType.POINT, 0xFFFFFFFF, 1.6f * s, true, Vec3(0.75f, 0.95f, 0.85f)),
            LightSpec("Studio_Fill", LightType.POINT, 0xFFFFFFFF, 1.2f * s, false, Vec3(-0.85f, 0.55f, 0.75f)),
            LightSpec("Studio_BackTop", LightType.POINT, 0xFFFFFFFF, 1.1f * s, false, Vec3(0.0f, 1.20f, -0.95f))
        )
        else -> listOf(
            LightSpec("Studio_Key", LightType.POINT, 0xFFFFF4E6, 2.2f * s, true, Vec3(0.75f, 0.95f, 0.85f)),
            LightSpec("Studio_Fill", LightType.POINT, 0xFFCFE2FF, 0.85f * s, false, Vec3(-0.95f, 0.45f, 0.70f)),
            LightSpec("Studio_Rim", LightType.POINT, 0xFFE6F0FF, 1.45f * s, false, Vec3(-0.30f, 0.85f, -1.05f))
        )
    }

    fun applyAutoFrame(
        targetName: String?,
        angle: String,
        lensMm: Float,
        fillRatio: Float,
        nodes: MutableList<SceneNode>
    ): AutoFrameResult {
        val normAngle = normalizeAngle(angle)
        val clampedLens = (if (lensMm.isFinite()) lensMm else 50f).coerceIn(18f, 135f)
        val clampedFill = (if (fillRatio.isFinite()) fillRatio else 0.72f).coerceIn(0.45f, 0.90f)
        val fovDeg = (2.0 * atan(12.0 / clampedLens.toDouble()) * 180.0 / PI).toFloat().coerceIn(15f, 95f)

        val bounds = computeWorldBounds(nodes, targetName)
        val r = max(0.05f, bounds.radius)
        val c = bounds.center
        val halfFovRad = Math.toRadians(fovDeg * 0.5)
        val sinHalf = max(0.05f, sin(halfFovRad).toFloat())
        val dist = max(0.35f, (r / sinHalf) / clampedFill)

        val dir = angleDirection(normAngle)
        var camPos = Vec3(
            c.x + dir.x * dist,
            c.y + dir.y * dist,
            c.z + dir.z * dist
        )
        if (normAngle == "low_hero" || camPos.y < bounds.minY + 0.08f) {
            camPos = camPos.copy(y = max(camPos.y, bounds.minY + 0.08f))
        }
        val lookRot = lookAtEulerDeg(camPos, c)
        val nearClip = max(0.02f, dist * 0.01f)
        val farClip = max(120f, dist * 12f)

        var existingIdx = -1
        for (i in nodes.indices) {
            val n = nodes[i]
            if (n.nodeType == NodeType.CAMERA) {
                if (n.name.equals(HERO_CAMERA_NAME, ignoreCase = true)) {
                    existingIdx = i
                }
                val cam = n.camera
                if (cam != null && cam.isActive) {
                    nodes[i] = n.copy(camera = cam.copy(isActive = false))
                }
            }
        }

        val camData = CameraData(
            fov = fovDeg,
            nearClip = nearClip,
            farClip = farClip,
            isActive = true
        )
        if (existingIdx >= 0) {
            val prev = nodes[existingIdx]
            nodes[existingIdx] = prev.copy(
                name = HERO_CAMERA_NAME,
                transform = Transform3D(position = camPos, rotation = lookRot),
                camera = camData
            )
        } else {
            nodes.add(
                SceneNode(
                    name = HERO_CAMERA_NAME,
                    nodeType = NodeType.CAMERA,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(position = camPos, rotation = lookRot),
                    camera = camData
                )
            )
        }

        val summary = "AUTO_FRAME[$normAngle]: cam=$HERO_CAMERA_NAME lens=${"%.0f".format(clampedLens)}mm fov=${"%.2f".format(fovDeg)} dist=${"%.2f".format(dist)}"
        return AutoFrameResult(HERO_CAMERA_NAME, normAngle, clampedLens, fovDeg, dist, camPos, c, summary)
    }

    private fun normalizeAngle(raw: String): String = when (raw.trim().lowercase()) {
        "front" -> "front"
        "side", "profile" -> "side"
        "back", "rear" -> "back"
        "top_iso", "iso", "top", "overhead" -> "top_iso"
        "low_hero", "low", "hero_low" -> "low_hero"
        else -> "three_quarter"
    }

    private fun angleDirection(angle: String): Vec3 = normalizeVec(
        when (angle) {
            "front" -> Vec3(0.0f, 0.14f, 1.0f)
            "side" -> Vec3(1.0f, 0.14f, 0.0f)
            "back" -> Vec3(0.0f, 0.16f, -1.0f)
            "top_iso" -> Vec3(0.58f, 0.72f, 0.58f)
            "low_hero" -> Vec3(0.52f, -0.06f, 0.85f)
            else -> Vec3(0.62f, 0.34f, 0.71f)
        }
    )

    fun buildLookdevAuditSummary(nodes: List<SceneNode>): LookdevAuditReport {
        val lights = nodes.filter { it.nodeType == NodeType.LIGHT && it.visible }
        val activeCam = nodes.firstOrNull { it.nodeType == NodeType.CAMERA && it.camera?.isActive == true }
        val issues = ArrayList<String>()

        if (lights.isEmpty()) {
            issues.add("NO_LIGHTS")
        } else if (lights.size > MAX_LIGHTS) {
            issues.add("TOO_MANY_LIGHTS")
        }

        val hasActiveCam = activeCam != null
        var nearClipOk = false
        if (!hasActiveCam) {
            issues.add("NO_ACTIVE_CAMERA")
        } else {
            val cam = activeCam.camera!!
            val bounds = computeWorldBounds(nodes)
            val dx = activeCam.transform.position.x - bounds.center.x
            val dy = activeCam.transform.position.y - bounds.center.y
            val dz = activeCam.transform.position.z - bounds.center.z
            val dist = sqrt(dx * dx + dy * dy + dz * dz)
            nearClipOk = dist > 0.01f && cam.nearClip > 0f && cam.nearClip < dist && cam.farClip > dist
            if (!nearClipOk) {
                issues.add("CLIP_OR_INSIDE_BOUNDS")
            }
        }

        val status = if (issues.isEmpty()) "PASS" else "WARN"
        val summary = "LOOKDEV_AUDIT[$status]: lights=${lights.size} activeCam=$hasActiveCam nearClipOk=$nearClipOk issues=${if (issues.isEmpty()) "none" else issues.joinToString(",")}"
        return LookdevAuditReport(status, lights.size, hasActiveCam, nearClipOk, issues, summary)
    }

    private fun lookAtEulerDeg(from: Vec3, to: Vec3): Vec3 {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val dz = to.z - from.z
        val horiz = hypot(dx.toDouble(), dz.toDouble())
        if (horiz < 1e-6 && kotlin.math.abs(dy.toDouble()) < 1e-6) return Vec3.ZERO
        val yawDeg = (atan2(dx.toDouble(), -dz.toDouble()) * 180.0 / PI).toFloat()
        val pitchDeg = (atan2(dy.toDouble(), horiz) * 180.0 / PI).toFloat()
        return Vec3(pitchDeg, yawDeg, 0f)
    }

    private fun normalizeVec(v: Vec3): Vec3 {
        val len = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
        return if (len > 1e-6f && len.isFinite()) Vec3(v.x / len, v.y / len, v.z / len) else Vec3(0f, 0f, 1f)
    }
}
