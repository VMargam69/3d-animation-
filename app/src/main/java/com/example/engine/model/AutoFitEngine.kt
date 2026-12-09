package com.example.engine.model

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Semantic real-world scale categories for 1-Click Smart Auto-Fit.
 */
enum class AutoFitCategory(
    val displayName: String,
    val targetHeightMeters: Float
) {
    AUTO("Auto", 0f),
    HUMAN("Human (1.75m)", 1.75f),
    VEHICLE("Vehicle (1.80m)", 1.80f),
    HOUSE("House (3.50m)", 3.50f),
    TREE("Tree (4.50m)", 4.50f),
    PROP("Prop (0.65m)", 0.65f);

    companion object {
        fun fromName(raw: String?): AutoFitCategory {
            val clean = raw?.trim()?.uppercase()?.replace('-', '_')?.replace(' ', '_') ?: return AUTO
            return entries.firstOrNull { it.name == clean } ?: when (clean) {
                "CHARACTER", "PERSON", "AVATAR", "HERO" -> HUMAN
                "CAR", "TRUCK", "BIKE", "BUS" -> VEHICLE
                "BUILDING", "COTTAGE", "HUT", "ROOM", "ARCHITECTURE" -> HOUSE
                "PLANT", "BUSH", "PINE", "OAK", "FOLIAGE" -> TREE
                "OBJECT", "ASSET", "FURNITURE" -> PROP
                else -> AUTO
            }
        }
    }
}

data class AutoFitResult(
    val scene: SceneDocument,
    val resolvedCategory: AutoFitCategory,
    val appliedScaleFactor: Float,
    val groundedY: Float,
    val shiftedForOverlap: Boolean,
    val newPosition: Vec3,
    val newScale: Vec3,
    val texelScaleApplied: Float?,
    val summary: String
)

/**
 * 1-Click Smart 4-Step Auto-Fit Engine:
 * 1. Real-World Scale Calibration (by semantic category or auto-inferred from node metadata).
 * 2. Ground & Terrain Surface Snap (Y=0 floor or landscape terrain surface heightfield).
 * 3. Non-Overlap Clearance Placement (>= 0.5m clearance via deterministic golden-angle outward spiral).
 * 4. Procedural Triplanar Texel-Density Calibration (when procedural PBR texture is active).
 */
object AutoFitEngine {

    const val MIN_CLEARANCE_METERS = 0.50f

    private data class WorldAabb(
        val minX: Float,
        val maxX: Float,
        val minY: Float,
        val maxY: Float,
        val minZ: Float,
        val maxZ: Float
    ) {
        val sizeX: Float get() = max(0f, maxX - minX)
        val sizeY: Float get() = max(0f, maxY - minY)
        val sizeZ: Float get() = max(0f, maxZ - minZ)
        val centerX: Float get() = (minX + maxX) * 0.5f
        val centerZ: Float get() = (minZ + maxZ) * 0.5f
    }

    fun inferCategory(node: SceneNode): AutoFitCategory {
        if (node.skeleton != null) return AutoFitCategory.HUMAN
        val lower = node.name.lowercase()
        return when {
            lower.contains("human") || lower.contains("hero") || lower.contains("char") ||
                lower.contains("person") || lower.contains("girl") || lower.contains("boy") ||
                lower.contains("man") || lower.contains("woman") || lower.contains("avatar") -> AutoFitCategory.HUMAN
            lower.contains("car") || lower.contains("truck") || lower.contains("vehicle") ||
                lower.contains("bus") || lower.contains("bike") || lower.contains("van") -> AutoFitCategory.VEHICLE
            lower.contains("house") || lower.contains("building") || lower.contains("cottage") ||
                lower.contains("hut") || lower.contains("castle") || lower.contains("cabin") -> AutoFitCategory.HOUSE
            lower.contains("tree") || lower.contains("pine") || lower.contains("oak") ||
                lower.contains("palm") || lower.contains("bush") -> AutoFitCategory.TREE
            else -> AutoFitCategory.PROP
        }
    }

    fun autoFitNode(
        scene: SceneDocument,
        nodeId: String,
        category: AutoFitCategory = AutoFitCategory.AUTO,
        targetSurface: String = "AUTO",
        avoidOverlap: Boolean = true
    ): AutoFitResult {
        val node = scene.nodes.firstOrNull { it.id == nodeId }
            ?: return AutoFitResult(
                scene = scene,
                resolvedCategory = category,
                appliedScaleFactor = 1f,
                groundedY = 0f,
                shiftedForOverlap = false,
                newPosition = Vec3.ZERO,
                newScale = Vec3.ONE,
                texelScaleApplied = null,
                summary = "Node not found"
            )

        val resolvedCat = if (category == AutoFitCategory.AUTO) inferCategory(node) else category
        val localBounds = computeLocalMeshBounds(node.mesh)

        // Step 1: Real-World Scale Calibration (guarding against zero-height degenerate meshes)
        val currentScaleX = abs(node.transform.scale.x).coerceAtLeast(1e-4f)
        val currentScaleY = abs(node.transform.scale.y).coerceAtLeast(1e-4f)
        val currentScaleZ = abs(node.transform.scale.z).coerceAtLeast(1e-4f)
        val currentWorldHeight = localBounds.sizeY * currentScaleY
        val targetHeight = resolvedCat.targetHeightMeters.coerceAtLeast(0.10f)
        val scaleFactor = if (currentWorldHeight > 1e-4f) {
            (targetHeight / currentWorldHeight).coerceIn(0.01f, 200f)
        } else {
            1.0f
        }
        val newScale = Vec3(
            (currentScaleX * scaleFactor).coerceIn(0.005f, 500f),
            (currentScaleY * scaleFactor).coerceIn(0.005f, 500f),
            (currentScaleZ * scaleFactor).coerceIn(0.005f, 500f)
        )

        // Scaled half-extents for XZ placement & bottom Y offset
        val halfX = (localBounds.sizeX * newScale.x * 0.5f).coerceAtLeast(0.15f)
        val halfZ = (localBounds.sizeZ * newScale.z * 0.5f).coerceAtLeast(0.15f)
        val localMinY = localBounds.minY * newScale.y

        // Step 2: Determine target XZ and avoid overlap with other visible spatial nodes (>= 0.5m clearance)
        var targetX = node.transform.position.x
        var targetZ = node.transform.position.z
        var shifted = false

        val terrainNode = findTerrainNode(scene, nodeId, targetSurface)
        if (avoidOverlap) {
            val obstacles = collectObstacleAabbs(scene, excludeNodeId = nodeId, terrainNodeId = terrainNode?.id)
            if (overlapsAny(targetX, targetZ, halfX, halfZ, obstacles)) {
                val baseRadius = max(halfX, halfZ) + MIN_CLEARANCE_METERS
                val goldenAngle = 2.3999632f // ~137.508 deg
                var foundX = targetX
                var foundZ = targetZ
                for (step in 1..64) {
                    val radius = baseRadius + step * 0.55f
                    val angle = step * goldenAngle
                    val candX = targetX + cos(angle) * radius
                    val candZ = targetZ + sin(angle) * radius
                    if (!overlapsAny(candX, candZ, halfX, halfZ, obstacles)) {
                        foundX = candX
                        foundZ = candZ
                        break
                    }
                }
                targetX = foundX
                targetZ = foundZ
                shifted = true
            }
        }

        // Step 3: Ground / Terrain Surface Snap
        val surfaceY = when (targetSurface.trim().uppercase()) {
            "GROUND", "FLOOR", "Y0" -> 0f
            else -> sampleSurfaceHeight(terrainNode, targetX, targetZ)
        }
        // Align node's scaled minY flush on surfaceY (no sinking or floating)
        val groundedPosY = surfaceY - localMinY
        val newPos = Vec3(targetX, groundedPosY, targetZ)

        // Step 4: Triplanar Texel-Density Calibration for Procedural PBR
        val avgScale = ((newScale.x + newScale.y + newScale.z) / 3f).coerceAtLeast(0.05f)
        val updatedMaterial = if (node.material.proceduralPbrType != ProceduralPbrType.NONE) {
            val calibratedScale = (1.25f / sqrt(avgScale)).coerceIn(0.35f, 8.0f)
            node.material.copy(proceduralPbrScale = calibratedScale)
        } else {
            node.material
        }
        val texelScaleApplied = if (node.material.proceduralPbrType != ProceduralPbrType.NONE) {
            updatedMaterial.proceduralPbrScale
        } else {
            null
        }

        val updatedNode = node.copy(
            transform = node.transform.copy(
                position = newPos,
                scale = newScale
            ),
            material = updatedMaterial
        )
        val updatedScene = scene.copy(
            nodes = scene.nodes.map { if (it.id == nodeId) updatedNode else it }
        )

        val summary = buildString {
            append("Auto-Fit (${resolvedCat.name}): height=")
            append(String.format(java.util.Locale.US, "%.2fm", targetHeight))
            append(", groundY=")
            append(String.format(java.util.Locale.US, "%.2f", surfaceY))
            if (shifted) {
                append(", clearPos=(${String.format(java.util.Locale.US, "%.2f", targetX)}, ${String.format(java.util.Locale.US, "%.2f", targetZ)})")
            }
            if (texelScaleApplied != null) {
                append(", pbrScale=${String.format(java.util.Locale.US, "%.2f", texelScaleApplied)}")
            }
        }
        return AutoFitResult(
            scene = updatedScene,
            resolvedCategory = resolvedCat,
            appliedScaleFactor = scaleFactor,
            groundedY = surfaceY,
            shiftedForOverlap = shifted,
            newPosition = newPos,
            newScale = newScale,
            texelScaleApplied = texelScaleApplied,
            summary = summary
        )
    }

    private fun computeLocalMeshBounds(mesh: MeshData?): WorldAabb {
        val verts = mesh?.vertices
        if (verts == null || verts.size < 3) {
            return WorldAabb(-0.5f, 0.5f, 0f, 1.0f, -0.5f, 0.5f)
        }
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var i = 0
        while (i + 2 < verts.size) {
            val x = verts[i]
            val y = verts[i + 1]
            val z = verts[i + 2]
            if (x.isFinite() && y.isFinite() && z.isFinite()) {
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (z < minZ) minZ = z
                if (z > maxZ) maxZ = z
            }
            i += 3
        }
        if (!minX.isFinite() || !maxY.isFinite()) {
            return WorldAabb(-0.5f, 0.5f, 0f, 1.0f, -0.5f, 0.5f)
        }
        return WorldAabb(minX, maxX, minY, maxY, minZ, maxZ)
    }

    private fun isTerrainLike(node: SceneNode): Boolean {
        if (node.nodeType != NodeType.MESH) return false
        val lower = node.name.lowercase()
        if (lower.contains("terrain") || lower.contains("landscape") || lower.contains("ground") || lower.contains("floor")) {
            return true
        }
        val b = computeLocalMeshBounds(node.mesh)
        val wx = b.sizeX * abs(node.transform.scale.x)
        val wz = b.sizeZ * abs(node.transform.scale.z)
        return wx >= 16f && wz >= 16f
    }

    private fun findTerrainNode(scene: SceneDocument, excludeNodeId: String, targetSurface: String): SceneNode? {
        val upper = targetSurface.trim().uppercase()
        if (upper == "GROUND" || upper == "FLOOR" || upper == "Y0") return null
        if (upper != "AUTO" && upper != "TERRAIN" && upper.isNotEmpty()) {
            scene.nodes.firstOrNull {
                it.id != excludeNodeId && it.name.equals(targetSurface.trim(), ignoreCase = true)
            }?.let { return it }
        }
        return scene.nodes.firstOrNull { it.id != excludeNodeId && it.visible && isTerrainLike(it) }
    }

    private fun sampleSurfaceHeight(terrainNode: SceneNode?, worldX: Float, worldZ: Float): Float {
        if (terrainNode == null) return 0f
        val verts = terrainNode.mesh?.vertices ?: return 0f
        if (verts.size < 3) return 0f
        val px = terrainNode.transform.position.x
        val py = terrainNode.transform.position.y
        val pz = terrainNode.transform.position.z
        val sx = terrainNode.transform.scale.x
        val sy = terrainNode.transform.scale.y
        val sz = terrainNode.transform.scale.z

        // Inverse-distance weighted average of nearest terrain vertices for smooth height sampling
        var bestDistSq = Float.POSITIVE_INFINITY
        var bestY = 0f
        var weightSum = 0f
        var weightedY = 0f
        var i = 0
        while (i + 2 < verts.size) {
            val vx = px + verts[i] * sx
            val vy = py + verts[i + 1] * sy
            val vz = pz + verts[i + 2] * sz
            val dx = vx - worldX
            val dz = vz - worldZ
            val d2 = dx * dx + dz * dz
            if (d2 < bestDistSq) {
                bestDistSq = d2
                bestY = vy
            }
            if (d2 < 4.0f) {
                val w = 1.0f / (d2 + 0.04f)
                weightSum += w
                weightedY += vy * w
            }
            i += 3
        }
        return if (weightSum > 0f) weightedY / weightSum else if (bestDistSq < 100f) bestY else 0f
    }

    private fun collectObstacleAabbs(
        scene: SceneDocument,
        excludeNodeId: String,
        terrainNodeId: String?
    ): List<WorldAabb> {
        val list = ArrayList<WorldAabb>()
        for (other in scene.nodes) {
            if (!other.visible || other.id == excludeNodeId || other.id == terrainNodeId) continue
            if (other.nodeType != NodeType.MESH && other.nodeType != NodeType.CHARACTER) continue
            if (isTerrainLike(other)) continue
            val lb = computeLocalMeshBounds(other.mesh)
            val sx = abs(other.transform.scale.x).coerceAtLeast(0.01f)
            val sy = abs(other.transform.scale.y).coerceAtLeast(0.01f)
            val sz = abs(other.transform.scale.z).coerceAtLeast(0.01f)
            val pos = other.transform.position
            list.add(
                WorldAabb(
                    minX = pos.x + lb.minX * sx,
                    maxX = pos.x + lb.maxX * sx,
                    minY = pos.y + lb.minY * sy,
                    maxY = pos.y + lb.maxY * sy,
                    minZ = pos.z + lb.minZ * sz,
                    maxZ = pos.z + lb.maxZ * sz
                )
            )
        }
        return list
    }

    private fun overlapsAny(
        cx: Float,
        cz: Float,
        halfX: Float,
        halfZ: Float,
        obstacles: List<WorldAabb>
    ): Boolean {
        val pad = MIN_CLEARANCE_METERS
        val minX = cx - halfX - pad
        val maxX = cx + halfX + pad
        val minZ = cz - halfZ - pad
        val maxZ = cz + halfZ + pad
        for (o in obstacles) {
            val overlapX = minX < o.maxX && maxX > o.minX
            val overlapZ = minZ < o.maxZ && maxZ > o.minZ
            if (overlapX && overlapZ) return true
        }
        return false
    }
}
