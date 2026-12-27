package com.example.engine.render

import android.graphics.Bitmap
import com.example.engine.model.NodeType
import com.example.engine.model.SceneNode
import com.example.engine.model.Vec3
import com.example.engine.scripting.StudioLookdevDirector
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * JNI bridge + pure-JVM fallback for DraftRig 3D's offline C++17 multi-threaded
 * binned SAH-BVH CPU PBR path tracer (`pathtracer_engine.cpp`).
 */
object NativePathTracerBridge {

    val isNativeAvailable: Boolean = try {
        System.loadLibrary("draftrig_native")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }

    private external fun nativeRenderPathTrace(
        positions: FloatArray,
        normals: FloatArray,
        triMatIdx: IntArray,
        materials: FloatArray,
        lights: FloatArray,
        camParams: FloatArray,
        width: Int,
        height: Int,
        samples: Int,
        bounces: Int,
        denoise: Boolean,
        exposure: Float
    ): IntArray

    data class PathTraceRenderResult(
        val ok: Boolean,
        val width: Int,
        val height: Int,
        val samples: Int,
        val bounces: Int,
        val denoised: Boolean,
        val triangleCount: Int,
        val elapsedMs: Long,
        val usedNative: Boolean,
        val pixelsArgb: IntArray,
        val meanLuminance: Float,
        val savedPath: String?
    )

    private const val MAX_LIGHTS = 8

    fun renderScene(
        nodes: List<SceneNode>,
        width: Int = 640,
        height: Int = 360,
        samples: Int = 24,
        bounces: Int = 4,
        denoise: Boolean = true,
        exposure: Float = 1.0f,
        outputFile: File? = null
    ): PathTraceRenderResult {
        val startNs = System.nanoTime()
        val w = width.coerceIn(64, 1280)
        val h = height.coerceIn(64, 1280)
        val spp = samples.coerceIn(1, 64)
        val bnc = bounces.coerceIn(1, 6)
        val expVal = (if (exposure.isFinite()) exposure else 1.0f).coerceIn(0.1f, 8.0f)

        val meshNodes = nodes.filter { it.visible && it.nodeType == NodeType.MESH && it.mesh != null }
        var totalTris = 0
        for (mn in meshNodes) {
            totalTris += mn.mesh!!.triangleCount
        }

        val positions = FloatArray(totalTris * 9)
        val normals = FloatArray(totalTris * 9)
        val triMatIdx = IntArray(totalTris)
        val materials = FloatArray(max(1, meshNodes.size) * 9)

        var triCursor = 0
        for ((matIdx, node) in meshNodes.withIndex()) {
            val mesh = node.mesh!!
            val mat = node.material
            val mBase = matIdx * 9
            materials[mBase] = ((mat.baseColor shr 16) and 0xFFL).toFloat() / 255f
            materials[mBase + 1] = ((mat.baseColor shr 8) and 0xFFL).toFloat() / 255f
            materials[mBase + 2] = (mat.baseColor and 0xFFL).toFloat() / 255f
            materials[mBase + 3] = mat.roughness.coerceIn(0.04f, 1.0f)
            materials[mBase + 4] = mat.metallic.coerceIn(0f, 1f)
            materials[mBase + 5] = mat.clearcoat.coerceIn(0f, 1f)
            val inferredTrans = inferTransmission(
                roughness = mat.roughness,
                clearcoat = mat.clearcoat,
                metallic = mat.metallic,
                opacity = mat.opacity
            )
            materials[mBase + 6] = inferredTrans
            materials[mBase + 7] = max(mat.emissionStrength, mat.emissiveIntensity).coerceAtLeast(0f)
            materials[mBase + 8] = mat.ior.coerceIn(1.05f, 2.5f)

            val t = node.transform
            val sx = t.scale.x; val sy = t.scale.y; val sz = t.scale.z
            val rx = Math.toRadians(t.rotation.x.toDouble())
            val ry = Math.toRadians(t.rotation.y.toDouble())
            val rz = Math.toRadians(t.rotation.z.toDouble())
            val cx = cos(rx).toFloat(); val sxr = sin(rx).toFloat()
            val cy = cos(ry).toFloat(); val syr = sin(ry).toFloat()
            val cz = cos(rz).toFloat(); val szr = sin(rz).toFloat()
            val px = t.position.x; val py = t.position.y; val pz = t.position.z

            val verts = mesh.vertices
            val norms = mesh.normals
            val idxs = mesh.indices
            val invSx = if (abs(sx) > 1e-6f) 1f / sx else 1f
            val invSy = if (abs(sy) > 1e-6f) 1f / sy else 1f
            val invSz = if (abs(sz) > 1e-6f) 1f / sz else 1f
            val vCount = mesh.vertexCount
            val hasNorms = norms.size >= vCount * 3

            val fCount = idxs.size / 3
            for (fi in 0 until fCount) {
                val pBase = triCursor * 9
                val i0 = idxs[fi * 3]
                val i1 = idxs[fi * 3 + 1]
                val i2 = idxs[fi * 3 + 2]
                if (i0 < 0 || i1 < 0 || i2 < 0 || i0 >= vCount || i1 >= vCount || i2 >= vCount) {
                    continue
                }
                val vIds = intArrayOf(i0, i1, i2)
                for (c in 0 until 3) {
                    val vi = vIds[c] * 3
                    var vx = verts[vi] * sx
                    var vy = verts[vi + 1] * sy
                    var vz = verts[vi + 2] * sz
                    if (rx != 0.0) {
                        val ny = vy * cx - vz * sxr
                        val nz = vy * sxr + vz * cx
                        vy = ny; vz = nz
                    }
                    if (ry != 0.0) {
                        val nx = vx * cy + vz * syr
                        val nz = -vx * syr + vz * cy
                        vx = nx; vz = nz
                    }
                    if (rz != 0.0) {
                        val nx = vx * cz - vy * szr
                        val ny = vx * szr + vy * cz
                        vx = nx; vy = ny
                    }
                    positions[pBase + c * 3] = vx + px
                    positions[pBase + c * 3 + 1] = vy + py
                    positions[pBase + c * 3 + 2] = vz + pz

                    if (hasNorms) {
                        var nx = norms[vi] * invSx
                        var ny = norms[vi + 1] * invSy
                        var nz = norms[vi + 2] * invSz
                        if (rx != 0.0) {
                            val rny = ny * cx - nz * sxr
                            val rnz = ny * sxr + nz * cx
                            ny = rny; nz = rnz
                        }
                        if (ry != 0.0) {
                            val rnx = nx * cy + nz * syr
                            val rnz = -nx * syr + nz * cy
                            nx = rnx; nz = rnz
                        }
                        if (rz != 0.0) {
                            val rnx = nx * cz - ny * szr
                            val rny = nx * szr + ny * cz
                            nx = rnx; ny = rny
                        }
                        val nLen = sqrt(nx * nx + ny * ny + nz * nz)
                        if (nLen > 1e-6f && nLen.isFinite()) {
                            normals[pBase + c * 3] = nx / nLen
                            normals[pBase + c * 3 + 1] = ny / nLen
                            normals[pBase + c * 3 + 2] = nz / nLen
                        } else {
                            normals[pBase + c * 3 + 1] = 1f
                        }
                    } else {
                        normals[pBase + c * 3 + 1] = 1f
                    }
                }
                triMatIdx[triCursor] = matIdx
                triCursor++
            }
        }

        val finalPositions = if (triCursor == totalTris) positions else positions.copyOf(triCursor * 9)
        val finalNormals = if (triCursor == totalTris) normals else normals.copyOf(triCursor * 9)
        val finalTriMatIdx = if (triCursor == totalTris) triMatIdx else triMatIdx.copyOf(triCursor)

        if (meshNodes.isEmpty()) {
            materials[0] = 0.8f; materials[1] = 0.8f; materials[2] = 0.8f
            materials[3] = 0.45f; materials[4] = 0f; materials[5] = 0f
            materials[6] = 0f; materials[7] = 0f; materials[8] = 1.45f
        }

        val bounds = StudioLookdevDirector.computeWorldBounds(nodes)
        val lightNodes = nodes.filter { it.visible && it.nodeType == NodeType.LIGHT && it.light != null }.take(MAX_LIGHTS)
        val lights = if (lightNodes.isNotEmpty()) {
            FloatArray(lightNodes.size * 8).also { arr ->
                for ((i, lnNode) in lightNodes.withIndex()) {
                    val ld = lnNode.light!!
                    val b = i * 8
                    arr[b] = lnNode.transform.position.x
                    arr[b + 1] = lnNode.transform.position.y
                    arr[b + 2] = lnNode.transform.position.z
                    arr[b + 3] = ((ld.color shr 16) and 0xFFL).toFloat() / 255f
                    arr[b + 4] = ((ld.color shr 8) and 0xFFL).toFloat() / 255f
                    arr[b + 5] = (ld.color and 0xFFL).toFloat() / 255f
                    arr[b + 6] = ld.intensity.coerceAtLeast(0f)
                    arr[b + 7] = (max(0.18f, bounds.radius * 0.22f)).coerceIn(0.05f, 2.5f)
                }
            }
        } else {
            val r = max(0.6f, bounds.radius)
            floatArrayOf(
                bounds.center.x + r * 2.1f,
                bounds.center.y + r * 2.6f,
                bounds.center.z + r * 2.4f,
                1.0f, 0.96f, 0.90f,
                2.4f,
                (r * 0.25f).coerceIn(0.15f, 2.0f)
            )
        }

        val camParams = resolveCameraParams(nodes, bounds)

        val usedNative: Boolean
        val pixels: IntArray
        if (isNativeAvailable) {
            val nativeRes = try {
                nativeRenderPathTrace(
                    positions = finalPositions,
                    normals = finalNormals,
                    triMatIdx = finalTriMatIdx,
                    materials = materials,
                    lights = lights,
                    camParams = camParams,
                    width = w,
                    height = h,
                    samples = spp,
                    bounces = bnc,
                    denoise = denoise,
                    exposure = expVal
                )
            } catch (_: UnsatisfiedLinkError) {
                null
            }
            if (nativeRes != null && nativeRes.size == w * h) {
                usedNative = true
                pixels = nativeRes
            } else {
                usedNative = false
                pixels = renderJvmFallback(finalPositions, finalNormals, finalTriMatIdx, materials, lights, camParams, w, h, spp, bnc, denoise, expVal)
            }
        } else {
            usedNative = false
            pixels = renderJvmFallback(finalPositions, finalNormals, finalTriMatIdx, materials, lights, camParams, w, h, spp, bnc, denoise, expVal)
        }

        var lumaSum = 0.0
        for (px in pixels) {
            val r = ((px shr 16) and 0xFF) / 255.0
            val g = ((px shr 8) and 0xFF) / 255.0
            val b = (px and 0xFF) / 255.0
            lumaSum += 0.2126 * r + 0.7152 * g + 0.0722 * b
        }
        val meanLuma = if (pixels.isNotEmpty()) (lumaSum / pixels.size).toFloat() else 0f

        var savedPath: String? = null
        if (outputFile != null) {
            savedPath = try {
                outputFile.parentFile?.mkdirs()
                val bmp = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
                FileOutputStream(outputFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
                }
                bmp.recycle()
                outputFile.absolutePath
            } catch (_: Throwable) {
                null
            }
        }

        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(0L)
        return PathTraceRenderResult(
            ok = pixels.size == w * h,
            width = w,
            height = h,
            samples = spp,
            bounces = bnc,
            denoised = denoise,
            triangleCount = triCursor,
            elapsedMs = elapsedMs,
            usedNative = usedNative,
            pixelsArgb = pixels,
            meanLuminance = meanLuma,
            savedPath = savedPath
        )
    }

    internal fun inferTransmission(
        roughness: Float,
        clearcoat: Float,
        metallic: Float,
        opacity: Float
    ): Float {
        if (opacity < 0.95f) {
            return (1f - opacity).coerceIn(0f, 0.95f)
        }
        if (roughness <= 0.08f && clearcoat >= 0.85f && metallic <= 0.05f) {
            return 0.85f
        }
        return 0f
    }

    private fun resolveCameraParams(
        nodes: List<SceneNode>,
        bounds: StudioLookdevDirector.BoundsResult
    ): FloatArray {
        val activeCam = nodes.firstOrNull {
            it.nodeType == NodeType.CAMERA && it.name.equals(StudioLookdevDirector.HERO_CAMERA_NAME, ignoreCase = true) && it.camera?.isActive == true
        } ?: nodes.firstOrNull { it.nodeType == NodeType.CAMERA && it.camera?.isActive == true }

        if (activeCam != null && activeCam.camera != null) {
            val eye = activeCam.transform.position
            val pitch = Math.toRadians(activeCam.transform.rotation.x.toDouble())
            val yaw = Math.toRadians(activeCam.transform.rotation.y.toDouble())
            val cp = cos(pitch).toFloat()
            val fwd = Vec3((sin(yaw) * cp).toFloat(), sin(pitch).toFloat(), (-cos(yaw) * cp).toFloat())
            val lookAt = Vec3(eye.x + fwd.x * 4f, eye.y + fwd.y * 4f, eye.z + fwd.z * 4f)
            return floatArrayOf(
                eye.x, eye.y, eye.z,
                lookAt.x, lookAt.y, lookAt.z,
                0f, 1f, 0f,
                activeCam.camera.fov.coerceIn(18f, 95f)
            )
        }

        val fovDeg = 38f
        val r = max(0.35f, bounds.radius)
        val halfFov = Math.toRadians(fovDeg * 0.5)
        val dist = max(0.7f, (r / max(0.1f, sin(halfFov).toFloat())) / 0.72f)
        val dirLen = sqrt(0.62f * 0.62f + 0.34f * 0.34f + 0.71f * 0.71f)
        val eye = Vec3(
            bounds.center.x + (0.62f / dirLen) * dist,
            max(bounds.minY + 0.12f, bounds.center.y + (0.34f / dirLen) * dist),
            bounds.center.z + (0.71f / dirLen) * dist
        )
        return floatArrayOf(
            eye.x, eye.y, eye.z,
            bounds.center.x, bounds.center.y, bounds.center.z,
            0f, 1f, 0f,
            fovDeg
        )
    }

    private fun renderJvmFallback(
        positions: FloatArray,
        normals: FloatArray,
        triMatIdx: IntArray,
        materials: FloatArray,
        lights: FloatArray,
        camParams: FloatArray,
        width: Int,
        height: Int,
        samples: Int,
        bounces: Int,
        denoise: Boolean,
        exposure: Float
    ): IntArray {
        val triCount = positions.size / 9
        val matCount = max(1, materials.size / 9)
        val lightCount = min(MAX_LIGHTS, lights.size / 8)

        val ex = camParams[0]; val ey = camParams[1]; val ez = camParams[2]
        val lx = camParams[3]; val ly = camParams[4]; val lz = camParams[5]
        val ux = camParams[6]; val uy = camParams[7]; val uz = camParams[8]
        val fovDeg = camParams[9].coerceIn(12f, 110f)

        val fLen = max(1e-6f, sqrt((lx - ex) * (lx - ex) + (ly - ey) * (ly - ey) + (lz - ez) * (lz - ez)))
        val fx = (lx - ex) / fLen; val fy = (ly - ey) / fLen; val fz = (lz - ez) / fLen
        var rx = fy * uz - fz * uy
        var ry = fz * ux - fx * uz
        var rz = fx * uy - fy * ux
        val rLen = max(1e-6f, sqrt(rx * rx + ry * ry + rz * rz))
        rx /= rLen; ry /= rLen; rz /= rLen
        val tx = ry * fz - rz * fy
        val ty = rz * fx - rx * fz
        val tz = rx * fy - ry * fx

        val halfH = tan(Math.toRadians(fovDeg * 0.5)).toFloat()
        val halfW = halfH * (width.toFloat() / height.toFloat())

        // Precompute scene AABB for quick miss rejection
        var sMinX = Float.POSITIVE_INFINITY; var sMinY = Float.POSITIVE_INFINITY; var sMinZ = Float.POSITIVE_INFINITY
        var sMaxX = Float.NEGATIVE_INFINITY; var sMaxY = Float.NEGATIVE_INFINITY; var sMaxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until triCount) {
            val b = i * 9
            for (c in 0 until 3) {
                val vx = positions[b + c * 3]; val vy = positions[b + c * 3 + 1]; val vz = positions[b + c * 3 + 2]
                if (vx < sMinX) sMinX = vx; if (vx > sMaxX) sMaxX = vx
                if (vy < sMinY) sMinY = vy; if (vy > sMaxY) sMaxY = vy
                if (vz < sMinZ) sMinZ = vz; if (vz > sMaxZ) sMaxZ = vz
            }
        }

        val total = width * height
        val beautyR = FloatArray(total)
        val beautyG = FloatArray(total)
        val beautyB = FloatArray(total)
        val albR = FloatArray(total)
        val albG = FloatArray(total)
        val albB = FloatArray(total)
        val nrmX = FloatArray(total)
        val nrmY = FloatArray(total)
        val nrmZ = FloatArray(total)
        val depth = FloatArray(total) { 1000f }

        val sppEff = samples.coerceIn(1, 8)
        val maxB = bounces.coerceIn(1, 3)

        fun evalEnvR(dy: Float, dx: Float, dz: Float): FloatArray {
            val t = (0.5f * (dy + 1f)).coerceIn(0f, 1f)
            var r: Float; var g: Float; var b: Float
            if (t < 0.5f) {
                val k = t * 2f
                r = 0.04f * (1f - k) + 0.14f * k
                g = 0.045f * (1f - k) + 0.16f * k
                b = 0.055f * (1f - k) + 0.20f * k
            } else {
                val k = ((t - 0.5f) * 2f).pow(0.8f)
                r = 0.14f * (1f - k) + 0.28f * k
                g = 0.16f * (1f - k) + 0.35f * k
                b = 0.20f * (1f - k) + 0.46f * k
            }
            val kp = (dx * 0.52f + dy * 0.74f + dz * 0.43f)
            if (kp > 0.82f) {
                val p = (kp - 0.82f) / 0.18f
                r += 2.6f * p * p; g += 2.35f * p * p; b += 2.0f * p * p
            }
            val rp = (-dx * 0.62f + dy * 0.52f - dz * 0.58f)
            if (rp > 0.84f) {
                val p = (rp - 0.84f) / 0.16f
                r += 1.4f * p * p; g += 1.7f * p * p; b += 2.2f * p * p
            }
            return floatArrayOf(r, g, b)
        }

        fun hitSceneAabb(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float): Boolean {
            if (triCount == 0) return false
            val ix = 1f / (if (abs(dx) > 1e-8f) dx else if (dx >= 0f) 1e-8f else -1e-8f)
            val iy = 1f / (if (abs(dy) > 1e-8f) dy else if (dy >= 0f) 1e-8f else -1e-8f)
            val iz = 1f / (if (abs(dz) > 1e-8f) dz else if (dz >= 0f) 1e-8f else -1e-8f)
            var t0 = (sMinX - ox) * ix; var t1 = (sMaxX - ox) * ix; if (t0 > t1) { val tmp = t0; t0 = t1; t1 = tmp }
            var tmin = t0; var tmax = t1
            t0 = (sMinY - oy) * iy; t1 = (sMaxY - oy) * iy; if (t0 > t1) { val tmp = t0; t0 = t1; t1 = tmp }
            if (t0 > tmin) tmin = t0; if (t1 < tmax) tmax = t1
            t0 = (sMinZ - oz) * iz; t1 = (sMaxZ - oz) * iz; if (t0 > t1) { val tmp = t0; t0 = t1; t1 = tmp }
            if (t0 > tmin) tmin = t0; if (t1 < tmax) tmax = t1
            return tmax >= max(tmin, 0f)
        }

        fun intersectClosest(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float): FloatArray? {
            if (!hitSceneAabb(ox, oy, oz, dx, dy, dz)) return null
            var bestT = Float.POSITIVE_INFINITY
            var bestIdx = -1
            var bestU = 0f; var bestV = 0f
            for (i in 0 until triCount) {
                val b = i * 9
                val v0x = positions[b]; val v0y = positions[b + 1]; val v0z = positions[b + 2]
                val e1x = positions[b + 3] - v0x; val e1y = positions[b + 4] - v0y; val e1z = positions[b + 5] - v0z
                val e2x = positions[b + 6] - v0x; val e2y = positions[b + 7] - v0y; val e2z = positions[b + 8] - v0z
                val px = dy * e2z - dz * e2y; val py = dz * e2x - dx * e2z; val pz = dx * e2y - dy * e2x
                val det = e1x * px + e1y * py + e1z * pz
                if (abs(det) < 1e-8f) continue
                val invD = 1f / det
                val tvx = ox - v0x; val tvy = oy - v0y; val tvz = oz - v0z
                val u = (tvx * px + tvy * py + tvz * pz) * invD
                if (u < 0f || u > 1f) continue
                val qx = tvy * e1z - tvz * e1y; val qy = tvz * e1x - tvx * e1z; val qz = tvx * e1y - tvy * e1x
                val v = (dx * qx + dy * qy + dz * qz) * invD
                if (v < 0f || u + v > 1f) continue
                val tHit = (e2x * qx + e2y * qy + e2z * qz) * invD
                if (tHit > 1e-4f && tHit < bestT) {
                    bestT = tHit; bestIdx = i; bestU = u; bestV = v
                }
            }
            return if (bestIdx >= 0) floatArrayOf(bestT, bestIdx.toFloat(), bestU, bestV) else null
        }

        fun occluded(ox: Float, oy: Float, oz: Float, dx: Float, dy: Float, dz: Float, maxT: Float): Boolean {
            if (!hitSceneAabb(ox, oy, oz, dx, dy, dz)) return false
            for (i in 0 until triCount) {
                val b = i * 9
                val v0x = positions[b]; val v0y = positions[b + 1]; val v0z = positions[b + 2]
                val e1x = positions[b + 3] - v0x; val e1y = positions[b + 4] - v0y; val e1z = positions[b + 5] - v0z
                val e2x = positions[b + 6] - v0x; val e2y = positions[b + 7] - v0y; val e2z = positions[b + 8] - v0z
                val px = dy * e2z - dz * e2y; val py = dz * e2x - dx * e2z; val pz = dx * e2y - dy * e2x
                val det = e1x * px + e1y * py + e1z * pz
                if (abs(det) < 1e-8f) continue
                val invD = 1f / det
                val tvx = ox - v0x; val tvy = oy - v0y; val tvz = oz - v0z
                val u = (tvx * px + tvy * py + tvz * pz) * invD
                if (u < 0f || u > 1f) continue
                val qx = tvy * e1z - tvz * e1y; val qy = tvz * e1x - tvx * e1z; val qz = tvx * e1y - tvy * e1x
                val v = (dx * qx + dy * qy + dz * qz) * invD
                if (v < 0f || u + v > 1f) continue
                val tHit = (e2x * qx + e2y * qy + e2z * qz) * invD
                if (tHit > 1e-4f && tHit < maxT) return true
            }
            return false
        }

        for (y in 0 until height) {
            for (x in 0 until width) {
                val pi = y * width + x
                val uBase = ((x + 0.5f) / width) * 2f - 1f
                val vBase = 1f - ((y + 0.5f) / height) * 2f
                val rawDx = fx + rx * (uBase * halfW) + tx * (vBase * halfH)
                val rawDy = fy + ry * (uBase * halfW) + ty * (vBase * halfH)
                val rawDz = fz + rz * (uBase * halfW) + tz * (vBase * halfH)
                val dLen = max(1e-6f, sqrt(rawDx * rawDx + rawDy * rawDy + rawDz * rawDz))
                val d0x = rawDx / dLen; val d0y = rawDy / dLen; val d0z = rawDz / dLen

                var accR = 0f; var accG = 0f; var accB = 0f
                for (s in 0 until sppEff) {
                    var ox = ex; var oy = ey; var oz = ez
                    var dx = d0x; var dy = d0y; var dz = d0z
                    var thrR = 1f; var thrG = 1f; var thrB = 1f
                    var radR = 0f; var radG = 0f; var radB = 0f
                    for (bnc in 0 until maxB) {
                        val hit = intersectClosest(ox, oy, oz, dx, dy, dz)
                        if (hit == null) {
                            val env = evalEnvR(dy, dx, dz)
                            radR += thrR * env[0]
                            radG += thrG * env[1]
                            radB += thrB * env[2]
                            if (s == 0 && bnc == 0) {
                                albR[pi] = env[0]; albG[pi] = env[1]; albB[pi] = env[2]
                            }
                            break
                        }
                        val tHit = hit[0]
                        val ti = hit[1].toInt()
                        val u = hit[2]; val v = hit[3]; val w = 1f - u - v
                        val nb = ti * 9
                        var nx = normals[nb] * w + normals[nb + 3] * u + normals[nb + 6] * v
                        var ny = normals[nb + 1] * w + normals[nb + 4] * u + normals[nb + 7] * v
                        var nz = normals[nb + 2] * w + normals[nb + 5] * u + normals[nb + 8] * v
                        val nl = max(1e-6f, sqrt(nx * nx + ny * ny + nz * nz))
                        nx /= nl; ny /= nl; nz /= nl
                        val front = (dx * nx + dy * ny + dz * nz) < 0f
                        if (!front) { nx = -nx; ny = -ny; nz = -nz }

                        val hx = ox + dx * tHit; val hy = oy + dy * tHit; val hz = oz + dz * tHit
                        val mi = triMatIdx[ti].coerceIn(0, matCount - 1) * 9
                        val br = materials[mi]; val bg = materials[mi + 1]; val bb = materials[mi + 2]
                        val rough = materials[mi + 3].coerceIn(0.04f, 1f)
                        val metal = materials[mi + 4].coerceIn(0f, 1f)
                        val coat = materials[mi + 5].coerceIn(0f, 1f)
                        val trans = materials[mi + 6].coerceIn(0f, 1f)
                        val emiss = materials[mi + 7]

                        if (s == 0 && bnc == 0) {
                            albR[pi] = br; albG[pi] = bg; albB[pi] = bb
                            nrmX[pi] = nx; nrmY[pi] = ny; nrmZ[pi] = nz
                            depth[pi] = tHit
                        }

                        if (emiss > 0.001f) {
                            radR += thrR * br * emiss
                            radG += thrG * bg * emiss
                            radB += thrB * bb * emiss
                        }

                        // Soft direct light evaluation
                        val vx = -dx; val vy = -dy; val vz = -dz
                        val ndotv = max(1e-4f, nx * vx + ny * vy + nz * vz)
                        for (li in 0 until lightCount) {
                            val lb = li * 8
                            val ldx = lights[lb] - hx
                            val ldy = lights[lb + 1] - hy
                            val ldz = lights[lb + 2] - hz
                            val distSq = max(0.04f, ldx * ldx + ldy * ldy + ldz * ldz)
                            val dist = sqrt(distSq)
                            val llx = ldx / dist; val lly = ldy / dist; val llz = ldz / dist
                            val ndotl = nx * llx + ny * lly + nz * llz
                            if (ndotl <= 0f) continue
                            if (occluded(hx + nx * 0.002f, hy + ny * 0.002f, hz + nz * 0.002f, llx, lly, llz, dist - 0.004f)) continue
                            val atten = lights[lb + 6] / (1f + 0.14f * distSq) * ndotl
                            val hx2 = vx + llx; val hy2 = vy + lly; val hz2 = vz + llz
                            val hl = max(1e-6f, sqrt(hx2 * hx2 + hy2 * hy2 + hz2 * hz2))
                            val ndoth = max(0f, (nx * hx2 + ny * hy2 + nz * hz2) / hl)
                            val a = rough * rough
                            val a2 = a * a
                            val den = ndoth * ndoth * (a2 - 1f) + 1f
                            val dTerm = a2 / max(1e-6f, PI.toFloat() * den * den)
                            val specScalar = min(8f, dTerm * 0.25f / max(0.05f, ndotv))
                            val diffScale = (1f - metal) * (1f - trans) / PI.toFloat()
                            val f0r = 0.04f * (1f - metal) + br * metal
                            val f0g = 0.04f * (1f - metal) + bg * metal
                            val f0b = 0.04f * (1f - metal) + bb * metal
                            val cSpec = coat * 0.35f * (ndoth.pow(32f))
                            radR += thrR * lights[lb + 3] * atten * (br * diffScale + f0r * specScalar + cSpec)
                            radG += thrG * lights[lb + 4] * atten * (bg * diffScale + f0g * specScalar + cSpec)
                            radB += thrB * lights[lb + 5] * atten * (bb * diffScale + f0b * specScalar + cSpec)
                        }

                        if (trans > 0.05f) {
                            // Deterministic Fresnel tint pass-through for glass on JVM fallback
                            thrR *= (br * 0.25f + 0.75f)
                            thrG *= (bg * 0.25f + 0.75f)
                            thrB *= (bb * 0.25f + 0.75f)
                            ox = hx - nx * 0.002f; oy = hy - ny * 0.002f; oz = hz - nz * 0.002f
                            continue
                        }
                        if (metal > 0.1f || coat > 0.2f) {
                            val dn = 2f * (dx * nx + dy * ny + dz * nz)
                            dx -= nx * dn; dy -= ny * dn; dz -= nz * dn
                            ox = hx + nx * 0.002f; oy = hy + ny * 0.002f; oz = hz + nz * 0.002f
                            thrR *= (br * metal + (1f - metal) * 0.3f)
                            thrG *= (bg * metal + (1f - metal) * 0.3f)
                            thrB *= (bb * metal + (1f - metal) * 0.3f)
                        } else {
                            // Ambient sky bounce contribution on diffuse surfaces
                            val env = evalEnvR(ny, nx, nz)
                            radR += thrR * br * env[0] * 0.25f
                            radG += thrG * bg * env[1] * 0.25f
                            radB += thrB * bb * env[2] * 0.25f
                            break
                        }
                    }
                    accR += radR.coerceIn(0f, 24f)
                    accG += radG.coerceIn(0f, 24f)
                    accB += radB.coerceIn(0f, 24f)
                }
                val invS = 1f / sppEff
                beautyR[pi] = accR * invS
                beautyG[pi] = accG * invS
                beautyB[pi] = accB * invS
            }
        }

        if (denoise && triCount > 0) {
            val k = floatArrayOf(1f / 16f, 4f / 16f, 6f / 16f, 4f / 16f, 1f / 16f)
            val tmpR = FloatArray(total); val tmpG = FloatArray(total); val tmpB = FloatArray(total)
            for (pass in 0 until 2) {
                val step = 1 shl pass
                for (y in 0 until height) {
                    for (x in 0 until width) {
                        val pi = y * width + x
                        val dp = depth[pi]
                        if (dp >= 999f) {
                            tmpR[pi] = beautyR[pi]; tmpG[pi] = beautyG[pi]; tmpB[pi] = beautyB[pi]
                            continue
                        }
                        var sr = 0f; var sg = 0f; var sb = 0f; var ws = 0f
                        val lP = 0.2126f * beautyR[pi] + 0.7152f * beautyG[pi] + 0.0722f * beautyB[pi]
                        for (ky in -2..2) {
                            val sy = (y + ky * step).coerceIn(0, height - 1)
                            for (kx in -2..2) {
                                val sx = (x + kx * step).coerceIn(0, width - 1)
                                val qi = sy * width + sx
                                val dq = depth[qi]
                                if (dq >= 999f) continue
                                val lQ = 0.2126f * beautyR[qi] + 0.7152f * beautyG[qi] + 0.0722f * beautyB[qi]
                                val nd = max(0f, nrmX[pi] * nrmX[qi] + nrmY[pi] * nrmY[qi] + nrmZ[pi] * nrmZ[qi])
                                val w = k[ky + 2] * k[kx + 2] *
                                    exp(-abs(lP - lQ) / 0.55f) *
                                    nd.pow(12f) *
                                    exp(-abs(dp - dq) / max(0.25f, dp) / 0.35f)
                                sr += beautyR[qi] * w; sg += beautyG[qi] * w; sb += beautyB[qi] * w; ws += w
                            }
                        }
                        if (ws > 1e-6f) {
                            tmpR[pi] = sr / ws; tmpG[pi] = sg / ws; tmpB[pi] = sb / ws
                        } else {
                            tmpR[pi] = beautyR[pi]; tmpG[pi] = beautyG[pi]; tmpB[pi] = beautyB[pi]
                        }
                    }
                }
                System.arraycopy(tmpR, 0, beautyR, 0, total)
                System.arraycopy(tmpG, 0, beautyG, 0, total)
                System.arraycopy(tmpB, 0, beautyB, 0, total)
            }
        }

        val pixels = IntArray(total)
        val invGamma = 1.0 / 2.2
        for (i in 0 until total) {
            val rIn = max(0f, beautyR[i] * exposure)
            val gIn = max(0f, beautyG[i] * exposure)
            val bIn = max(0f, beautyB[i] * exposure)
            val ri = 0.842479f * rIn + 0.078434f * gIn + 0.079224f * bIn
            val gi = 0.042328f * rIn + 0.878469f * gIn + 0.079166f * bIn
            val bi = 0.042376f * rIn + 0.078434f * gIn + 0.879143f * bIn
            val ro = agxCurveJvm(ri).pow(2.2f); val go = agxCurveJvm(gi).pow(2.2f); val bo = agxCurveJvm(bi).pow(2.2f)
            val rs = (1.14f * ro - 0.07f * go - 0.07f * bo).coerceIn(0f, 1f)
            val gs = (-0.04f * ro + 1.09f * go - 0.05f * bo).coerceIn(0f, 1f)
            val bs = (-0.04f * ro - 0.07f * go + 1.11f * bo).coerceIn(0f, 1f)
            val rb = (rs.toDouble().pow(invGamma) * 255.0 + 0.5).toInt().coerceIn(0, 255)
            val gb = (gs.toDouble().pow(invGamma) * 255.0 + 0.5).toInt().coerceIn(0, 255)
            val bb = (bs.toDouble().pow(invGamma) * 255.0 + 0.5).toInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (rb shl 16) or (gb shl 8) or bb
        }
        return pixels
    }

    private fun agxCurveJvm(x: Float): Float {
        val l = (ln(max(1e-6f, x).toDouble()) / ln(2.0)).toFloat()
        val n = ((l + 12.47393f) / 16.5f).coerceIn(0f, 1f)
        val n2 = n * n; val n3 = n2 * n; val n4 = n2 * n2; val n5 = n4 * n; val n6 = n4 * n2
        return (15.5f * n6 - 40.14f * n5 + 31.96f * n4 - 6.868f * n3 + 0.4298f * n2 + 0.1191f * n - 0.00232f).coerceIn(0f, 1f)
    }
}
