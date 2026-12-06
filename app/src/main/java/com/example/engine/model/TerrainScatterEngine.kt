package com.example.engine.model

import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Deterministic PCG (Procedural Content Generation) Biome Scatter, Snap-to-Terrain,
 * and Terrain-Follow Path Motion engine.
 *
 * - Strictly caps scattered count at [MAX_SCATTER_COUNT] (300) per call to protect 3-4 GB RAM phones.
 * - Uses Linked Instancing (`sharedMeshId`) so GPU instancing renders entire forests/grass fields
 *   in minimal draw calls.
 * - Uses seeded blue-noise minimum-spacing rejection so objects distribute organically without stacking.
 */
object TerrainScatterEngine {

    const val MAX_SCATTER_COUNT = 300

    data class ScatterConfig(
        val count: Int = 60,
        val minHeight: Float = 0.05f,
        val maxHeight: Float = 0.65f,
        val maxSlopeDeg: Float = 28f,
        val minScale: Float = 0.8f,
        val maxScale: Float = 1.35f,
        val alignToNormal: Boolean = false,
        val seed: Int = 42,
        val layerName: String = "Scatter",
        val cullDistance: Float = 0f
    )

    data class ScatterResult(
        val updatedSourceNode: SceneNode,
        val scatteredNodes: List<SceneNode>
    )

    private class SeededRng(seed: Int) {
        private var state: Long = (seed.toLong() xor -7046029254386353131L)
        fun nextFloat(): Float {
            state += -7046029254386353131L
            var z = state
            z = (z xor (z ushr 30)) * -4658895280553007687L
            z = (z xor (z ushr 27)) * -7723592293110705685L
            z = z xor (z ushr 31)
            return ((z ushr 40).toInt() and 0xFFFFFF).toFloat() / 16777216f
        }
    }

    /**
     * Computes local bottom Y relative to the node's origin so snapping to `heightY`
     * sits the mesh flush on the terrain surface without sinking or floating.
     */
    fun computeLocalBottomOffsetY(node: SceneNode): Float {
        val mesh = node.mesh ?: return 0f
        if (mesh.vertexCount == 0) return 0f
        val bounds = mesh.computeLocalBounds()
        return bounds.min.y - node.pivotOffset.y
    }

    /**
     * Converts a world-space surface normal `(nx, ny, nz)` and desired Y heading (`yawDeg`)
     * into Euler XYZ degrees `(pitchX, yawY, rollZ)` aligning local +Y with the terrain slope.
     */
    fun slopeEulerForNormal(
        nx: Float,
        ny: Float,
        nz: Float,
        yawDeg: Float
    ): Vec3 {
        val yawRad = yawDeg * (PI.toFloat() / 180f)
        val cy = cos(yawRad)
        val sy = sin(yawRad)
        // Rotate normal into heading-aligned local frame
        val localNx = nx * cy - nz * sy
        val localNz = nx * sy + nz * cy
        val clampedNy = ny.coerceIn(0.05f, 1f)
        val pitchDeg = (atan2(localNz, clampedNy) * (180.0 / PI)).toFloat().coerceIn(-65f, 65f)
        val rollDeg = (-atan2(localNx, clampedNy) * (180.0 / PI)).toFloat().coerceIn(-65f, 65f)
        return Vec3(pitchDeg, yawDeg, rollDeg)
    }

    /**
     * Deterministically scatters up to [MAX_SCATTER_COUNT] linked instanced copies of [sourceNode]
     * across [terrainNode] filtered by normalized altitude `[minHeight, maxHeight]` and
     * `slopeDeg <= maxSlopeDeg`.
     */
    fun scatterOnTerrain(
        terrainNode: SceneNode,
        sourceNode: SceneNode,
        config: ScatterConfig
    ): ScatterResult {
        val targetCount = config.count.coerceIn(1, MAX_SCATTER_COUNT)
        val minH = config.minHeight.coerceIn(0f, 1f)
        val maxH = config.maxHeight.coerceIn(minH, 1f)
        val maxSlope = config.maxSlopeDeg.coerceIn(0f, 89f)
        val minS = config.minScale.coerceIn(0.05f, 20f)
        val maxS = config.maxScale.coerceIn(minS, 20f)
        val cleanLayer = config.layerName.trim().ifEmpty { "Scatter" }
        val sharedKey = sourceNode.sharedMeshId ?: "shared_${sourceNode.id}"
        val updatedSource = if (sourceNode.sharedMeshId == null) {
            sourceNode.copy(sharedMeshId = sharedKey)
        } else {
            sourceNode
        }

        val terrainMesh = terrainNode.mesh
            ?: return ScatterResult(updatedSource, emptyList())
        if (terrainMesh.vertexCount < 3) {
            return ScatterResult(updatedSource, emptyList())
        }

        // Measure terrain world XZ & Y bounds
        val worldMat = terrainNode.transform.toMatrix()
        var minX = Float.POSITIVE_INFINITY; var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until terrainMesh.vertexCount) {
            val pt = Math3D.transformPoint(
                worldMat,
                Vec3(
                    terrainMesh.vertices[i * 3],
                    terrainMesh.vertices[i * 3 + 1],
                    terrainMesh.vertices[i * 3 + 2]
                )
            )
            if (pt.x < minX) minX = pt.x; if (pt.x > maxX) maxX = pt.x
            if (pt.y < minY) minY = pt.y; if (pt.y > maxY) maxY = pt.y
            if (pt.z < minZ) minZ = pt.z; if (pt.z > maxZ) maxZ = pt.z
        }
        val spanX = (maxX - minX).coerceAtLeast(0.5f)
        val spanZ = (maxZ - minZ).coerceAtLeast(0.5f)
        val spanY = (maxY - minY).coerceAtLeast(1e-4f)
        val isFlatTerrain = (maxY - minY) < 1e-3f

        // Margin inward slightly so scattered props stay well inside the terrain edge
        val padX = spanX * 0.03f
        val padZ = spanZ * 0.03f
        val x0 = minX + padX; val x1 = maxX - padX
        val z0 = minZ + padZ; val z1 = maxZ - padZ

        val baseBottomY = computeLocalBottomOffsetY(sourceNode)
        val baseScale = sourceNode.transform.scale

        // Blue-noise minimum spacing scales naturally with terrain area & target count
        val area = spanX * spanZ
        val baseSpacing = (sqrt(area / (targetCount * 2.8f))).coerceIn(0.25f, 4.5f)
        val rng = SeededRng(config.seed)

        val placedX = FloatArray(targetCount)
        val placedZ = FloatArray(targetCount)
        var placedCount = 0
        val scattered = ArrayList<SceneNode>(targetCount)

        val maxAttempts = (targetCount * 26).coerceAtLeast(400)
        for (attempt in 0 until maxAttempts) {
            if (placedCount >= targetCount) break

            val wx = x0 + rng.nextFloat() * (x1 - x0)
            val wz = z0 + rng.nextFloat() * (z1 - z0)
            val sample = ProceduralLandscapeEngine.sampleTerrainSurface(terrainNode, wx, wz)
            if (!sample.inBounds) continue

            // Filter by slope
            if (sample.slopeDeg > maxSlope + 1e-3f) continue

            // Filter by normalized elevation (flat terrains map to normH = 0.0f if minH <= 0, else pass when range spans 0)
            val normH = if (isFlatTerrain) 0f else ((sample.heightY - minY) / spanY).coerceIn(0f, 1f)
            if (normH < minH - 1e-4f || normH > maxH + 1e-4f) continue

            // Relax spacing slightly in later half of attempts if valid biome area is small
            val spacingFactor = if (attempt > maxAttempts / 2) 0.55f else 1.0f
            val minDist = baseSpacing * spacingFactor
            val minDistSq = minDist * minDist

            var overlaps = false
            for (p in 0 until placedCount) {
                val dx = placedX[p] - wx
                val dz = placedZ[p] - wz
                if (dx * dx + dz * dz < minDistSq) {
                    overlaps = true
                    break
                }
            }
            if (overlaps) continue

            placedX[placedCount] = wx
            placedZ[placedCount] = wz
            placedCount++

            val scaleMul = minS + rng.nextFloat() * (maxS - minS)
            val yawDeg = rng.nextFloat() * 360f
            val sx = baseScale.x * scaleMul
            val sy = baseScale.y * scaleMul
            val sz = baseScale.z * scaleMul
            val posY = sample.heightY - baseBottomY * sy

            val rotation = if (config.alignToNormal) {
                slopeEulerForNormal(sample.normalX, sample.normalY, sample.normalZ, yawDeg)
            } else {
                Vec3(sourceNode.transform.rotation.x, yawDeg, sourceNode.transform.rotation.z)
            }

            scattered.add(
                sourceNode.copy(
                    id = UUID.randomUUID().toString(),
                    parentId = null,
                    parentBoneId = null,
                    name = "${sourceNode.name} #$placedCount",
                    transform = Transform3D(
                        position = Vec3(wx, posY, wz),
                        rotation = rotation,
                        scale = Vec3(sx, sy, sz)
                    ),
                    layerName = cleanLayer,
                    sharedMeshId = sharedKey,
                    cullDistance = config.cullDistance.coerceAtLeast(0f),
                    landscapeConfig = null,
                    cloudConfig = null,
                    lightBeam = null,
                    ambientParticles = null
                )
            )
        }

        return ScatterResult(
            updatedSourceNode = updatedSource,
            scatteredNodes = scattered
        )
    }

    /**
     * Snaps [node] vertically onto [terrainNode]'s surface at the node's current `(x, z)`,
     * honoring bottom pivot offset and optionally tilting pitch/roll to match terrain slope.
     */
    fun snapNodeToTerrain(
        node: SceneNode,
        terrainNode: SceneNode,
        alignSlope: Boolean = false
    ): SceneNode {
        val pos = node.transform.position
        val sample = ProceduralLandscapeEngine.sampleTerrainSurface(terrainNode, pos.x, pos.z)
        val bottomY = computeLocalBottomOffsetY(node)
        val newY = sample.heightY - bottomY * node.transform.scale.y
        val newRot = if (alignSlope) {
            slopeEulerForNormal(sample.normalX, sample.normalY, sample.normalZ, node.transform.rotation.y)
        } else {
            node.transform.rotation
        }
        return node.copy(
            transform = node.transform.copy(
                position = Vec3(pos.x, newY, pos.z),
                rotation = newRot
            )
        )
    }

    /**
     * Generates clean sampled `POSITION` and `ROTATION` keyframes along a path across [terrainNode]
     * from `(startX, startZ)` to `(endX, endZ)` over `[startFrame, endFrame]`, hugging the exact
     * terrain surface height and optionally aligning pitch/roll to hills.
     */
    fun buildTerrainFollowKeyframes(
        node: SceneNode,
        terrainNode: SceneNode,
        startX: Float,
        startZ: Float,
        endX: Float,
        endZ: Float,
        startFrame: Int,
        endFrame: Int,
        alignSlope: Boolean = true
    ): List<Keyframe> {
        val f0 = min(startFrame, endFrame).coerceAtLeast(0)
        val f1 = max(startFrame, endFrame).coerceAtLeast(f0 + 1)
        val frameSpan = f1 - f0
        // Choose 8..24 samples along the path for smooth hill hugging without bloating timeline
        val segments = (frameSpan / 4).coerceIn(6, 24)

        val dx = endX - startX
        val dz = endZ - startZ
        val headingYawDeg = if (abs(dx) > 1e-4f || abs(dz) > 1e-4f) {
            (atan2(dx, dz) * (180.0 / PI)).toFloat()
        } else {
            node.transform.rotation.y
        }
        val bottomY = computeLocalBottomOffsetY(node)
        val scaleY = node.transform.scale.y

        val out = ArrayList<Keyframe>((segments + 1) * 2)
        var lastFrame = -1
        for (i in 0..segments) {
            val t = i.toFloat() / segments.toFloat()
            val frame = if (i == segments) f1 else (f0 + (frameSpan * t).roundToInt())
            if (frame == lastFrame) continue
            lastFrame = frame

            val wx = startX + dx * t
            val wz = startZ + dz * t
            val sample = ProceduralLandscapeEngine.sampleTerrainSurface(terrainNode, wx, wz)
            val wy = sample.heightY - bottomY * scaleY

            out.add(
                Keyframe(
                    targetNodeId = node.id,
                    frame = frame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = Vec3(wx, wy, wz),
                    interpolation = InterpolationType.LINEAR,
                    easing = EasingCurve.LINEAR
                )
            )
            val rot = if (alignSlope) {
                slopeEulerForNormal(sample.normalX, sample.normalY, sample.normalZ, headingYawDeg)
            } else {
                Vec3(node.transform.rotation.x, headingYawDeg, node.transform.rotation.z)
            }
            out.add(
                Keyframe(
                    targetNodeId = node.id,
                    frame = frame,
                    property = KeyframeProperty.ROTATION,
                    vec3Value = rot,
                    interpolation = InterpolationType.LINEAR,
                    easing = EasingCurve.LINEAR
                )
            )
        }
        return out
    }
}
