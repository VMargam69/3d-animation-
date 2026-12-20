package com.example.engine.scripting

import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProceduralPbrType
import com.example.engine.model.SceneNode
import com.example.engine.model.Text3DData
import com.example.engine.model.Text3DMeshFactory
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Phase 4B modular recipe handlers: 9 universal shape builders, PBR surface recipes,
 * secondary overlap motion, cyclorama product studio, 3D title cards, animated VFX
 * setpieces (0 extra hardware lights), and grounded stairs/bridges.
 *
 * Extracted from DraftRigScriptEngine.kt to stay clean and well below JVM 64 KB
 * bytecode method limits. 100% offline-first & trademark-free.
 */
object Phase4GeometryAndCinemaRecipes {

    fun handle(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        onUpdateTotalFrames: (Int) -> Unit,
        onNodeCreated: () -> Unit,
        findNodeIndex: (String) -> Int,
        uniqueName: (String) -> String,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        applyLightingRig: (preset: String, target: String) -> Unit,
        frameCamera: (name: String, target: String, angleDeg: Double, elevDeg: Double, fill: Float, fov: Float) -> Unit,
        commandLogs: MutableList<String>
    ): Boolean {
        when (op) {
            "add_loft_profile" -> handleAddLoftProfile(j, nodes, uniqueName, onNodeCreated, commandLogs)
            "connect_points_beam" -> handleConnectPointsBeam(j, nodes, findNodeIndex, uniqueName, onNodeCreated, commandLogs)
            "add_grid_surface" -> handleAddGridSurface(j, nodes, uniqueName, onNodeCreated, commandLogs)
            "apply_surface_recipe" -> handleApplySurfaceRecipe(j, nodes, findNodeIndex, commandLogs)
            "add_secondary_overlap" -> handleAddSecondaryOverlap(j, nodes, keyframes, onUpdateTotalFrames, findNodeIndex, upsertVec3Keyframe, commandLogs)
            "add_product_studio" -> handleAddProductStudio(j, nodes, uniqueName, onNodeCreated, applyLightingRig, frameCamera, commandLogs)
            "add_title_card_3d" -> handleAddTitleCard3d(j, nodes, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
            "add_vfx_setpiece" -> handleAddVfxSetpiece(j, nodes, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
            "add_stairs_or_bridge" -> handleAddStairsOrBridge(j, nodes, uniqueName, onNodeCreated, commandLogs)
            else -> return false
        }
        return true
    }

    private fun handleAddLoftProfile(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        commandLogs: MutableList<String>
    ) {
        val baseName = j.optString("name", "Loft").trim().ifBlank { "Loft" }
        val profileRaw = j.optString("profile", "0.5,0;0.7,0.6;0.3,1.4;0.45,1.8")
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 0.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val segments = j.optInt("segments", 20).coerceIn(6, 48)
        val twistDeg = j.optDouble("twist_deg", 0.0).toFloat()
        val taperX = j.optDouble("taper_x", 1.0).toFloat().coerceIn(0.05f, 10f)
        val taperZ = j.optDouble("taper_z", 1.0).toFloat().coerceIn(0.05f, 10f)
        val capBottom = j.optBoolean("cap_bottom", true)
        val capTop = j.optBoolean("cap_top", true)
        val color = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#CBD5E1"), 0xFFCBD5E1L)
        val roughness = j.optDouble("roughness", 0.4).toFloat().coerceIn(0.05f, 1f)

        val rings = mutableListOf<Pair<Float, Float>>()
        for (tok in profileRaw.split(';')) {
            val pair = tok.split(',').mapNotNull { it.trim().toFloatOrNull() }
            if (pair.size >= 2) {
                rings.add(pair[0].coerceAtLeast(0.005f) to pair[1])
            }
            if (rings.size >= 64) break
        }
        if (rings.size < 2) {
            rings.clear()
            rings.add(0.5f to 0f)
            rings.add(0.7f to 0.6f)
            rings.add(0.3f to 1.4f)
            rings.add(0.45f to 1.8f)
        }

        val mesh = buildLoftMesh(rings, segments, twistDeg, taperX, taperZ, capBottom, capTop)
        val name = uniqueName(baseName)
        nodes.add(
            SceneNode(
                name = name,
                nodeType = NodeType.MESH,
                primitiveKind = PrimitiveKind.CUSTOM,
                transform = Transform3D(position = Vec3(px, py, pz)),
                mesh = mesh,
                material = MaterialData(name = "${name}_Mat", baseColor = color, metallic = 0.1f, roughness = roughness)
            )
        )
        onNodeCreated()
        commandLogs.add("ADD_LOFT_PROFILE[$name]: rings=${rings.size} segs=$segments verts=${mesh.vertexCount} tris=${mesh.triangleCount}")
    }

    internal fun buildLoftMesh(
        rings: List<Pair<Float, Float>>,
        segments: Int,
        twistDeg: Float,
        taperX: Float,
        taperZ: Float,
        capBottom: Boolean,
        capTop: Boolean
    ): MeshData {
        val verts = ArrayList<Float>()
        val norms = ArrayList<Float>()
        val uvs = ArrayList<Float>()
        val indices = ArrayList<Int>()
        val cols = segments + 1
        val minY = rings.minOf { it.second }
        val spanY = (rings.maxOf { it.second } - minY).coerceAtLeast(0.001f)
        val twistRad = twistDeg * PI / 180.0

        for (r in rings.indices) {
            val (radius, y) = rings[r]
            val v = (y - minY) / spanY
            val ringTwist = twistRad * v
            for (s in 0..segments) {
                val u = s.toFloat() / segments.toFloat()
                val theta = u * 2.0 * PI + ringTwist
                val x = (cos(theta) * radius * taperX).toFloat()
                val z = (sin(theta) * radius * taperZ).toFloat()
                verts.add(x); verts.add(y); verts.add(z)
                norms.add(0f); norms.add(0f); norms.add(0f)
                uvs.add(u); uvs.add(v)
            }
        }
        // Side quads with outward CCW winding: (v00, v01, v10), (v10, v01, v11)
        for (r in 0 until rings.size - 1) {
            for (s in 0 until segments) {
                val v00 = r * cols + s
                val v10 = v00 + 1
                val v01 = (r + 1) * cols + s
                val v11 = v01 + 1
                indices.add(v00); indices.add(v01); indices.add(v10)
                indices.add(v10); indices.add(v01); indices.add(v11)
            }
        }
        // Optional bottom cap (normal -Y)
        if (capBottom) {
            val cIdx = verts.size / 3
            val by = rings.first().second
            verts.add(0f); verts.add(by); verts.add(0f)
            norms.add(0f); norms.add(-1f); norms.add(0f)
            uvs.add(0.5f); uvs.add(0.5f)
            for (s in 0 until segments) {
                indices.add(cIdx); indices.add(s); indices.add(s + 1)
            }
        }
        // Optional top cap (normal +Y)
        if (capTop) {
            val cIdx = verts.size / 3
            val lastRow = (rings.size - 1) * cols
            val ty = rings.last().second
            verts.add(0f); verts.add(ty); verts.add(0f)
            norms.add(0f); norms.add(1f); norms.add(0f)
            uvs.add(0.5f); uvs.add(0.5f)
            for (s in 0 until segments) {
                indices.add(cIdx); indices.add(lastRow + s + 1); indices.add(lastRow + s)
            }
        }
        return recomputeSmoothNormals(verts.toFloatArray(), norms.toFloatArray(), uvs.toFloatArray(), indices.toIntArray())
    }

    private fun handleConnectPointsBeam(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        commandLogs: MutableList<String>
    ) {
        val baseName = j.optString("name", "Beam").trim().ifBlank { "Beam" }
        val p1 = Vec3(j.optDouble("x1", 0.0).toFloat(), j.optDouble("y1", 0.0).toFloat(), j.optDouble("z1", 0.0).toFloat())
        val p2 = Vec3(j.optDouble("x2", 0.0).toFloat(), j.optDouble("y2", 2.0).toFloat(), j.optDouble("z2", 0.0).toFloat())
        val thickness = j.optDouble("thickness", 0.12).toFloat().coerceIn(0.01f, 4.0f)
        val shape = j.optString("shape", "cylinder").trim().lowercase()
        val sag = j.optDouble("sag", 0.0).toFloat()
        val segments = j.optInt("segments", 1).coerceIn(1, 24)
        val color = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#94A3B8"), 0xFF94A3B8L)
        val roughness = j.optDouble("roughness", 0.45).toFloat().coerceIn(0.05f, 1f)
        val metallic = j.optDouble("metallic", 0.3).toFloat().coerceIn(0f, 1f)
        val emissive = j.optDouble("emissive", 0.0).toFloat().coerceAtLeast(0f)
        val parentName = j.optString("parent", "").trim()
        val parentId = if (parentName.isNotEmpty()) findNodeIndex(parentName).takeIf { it >= 0 }?.let { nodes[it].id } else null

        val mat = MaterialData(
            name = "${baseName}_Mat",
            baseColor = color,
            metallic = metallic,
            roughness = roughness,
            emissionStrength = emissive,
            emissionColor = if (emissive > 0f) color else 0xFF000000L
        )
        val name = uniqueName(baseName)
        if (abs(sag) > 0.001f) {
            val segs = segments.coerceIn(4, 24)
            val sides = when (shape) { "box" -> 4; "hex" -> 6; else -> 10 }
            val mesh = buildSagTubeMesh(p1, p2, thickness * 0.5f, sag, segs, sides)
            nodes.add(
                SceneNode(
                    parentId = parentId,
                    name = name,
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(),
                    mesh = mesh,
                    material = mat
                )
            )
            onNodeCreated()
            commandLogs.add("CONNECT_POINTS_BEAM[$name]: cable sag=$sag segs=$segs sides=$sides")
            return
        }

        val delta = p2 - p1
        val len = delta.length().coerceAtLeast(0.01f)
        val mid = Vec3((p1.x + p2.x) * 0.5f, (p1.y + p2.y) * 0.5f, (p1.z + p2.z) * 0.5f)
        val horiz = hypot(delta.x.toDouble(), delta.z.toDouble()).toFloat()
        val yawDeg = (atan2(delta.x.toDouble(), delta.z.toDouble()) * 180.0 / PI).toFloat()
        val pitchFromUpDeg = (atan2(horiz.toDouble(), delta.y.toDouble()) * 180.0 / PI).toFloat()
        val primKind = if (shape == "box") PrimitiveKind.CUBE else PrimitiveKind.CYLINDER
        val mesh = PrimitiveMeshFactory.createPrimitive(primKind)
        nodes.add(
            SceneNode(
                parentId = parentId,
                name = name,
                nodeType = NodeType.MESH,
                primitiveKind = primKind,
                transform = Transform3D(position = mid, rotation = Vec3(pitchFromUpDeg, yawDeg, 0f), scale = Vec3(thickness, len, thickness)),
                mesh = mesh,
                material = mat
            )
        )
        onNodeCreated()
        commandLogs.add("CONNECT_POINTS_BEAM[$name]: len=${"%.2f".format(len)} shape=$shape parent=${parentName.ifEmpty { "none" }}")
    }

    private fun buildSagTubeMesh(p1: Vec3, p2: Vec3, radius: Float, sag: Float, segments: Int, sides: Int): MeshData {
        val verts = ArrayList<Float>()
        val norms = ArrayList<Float>()
        val uvs = ArrayList<Float>()
        val indices = ArrayList<Int>()
        val centers = (0..segments).map { i ->
            val t = i.toFloat() / segments.toFloat()
            val drop = 4f * sag * t * (1f - t)
            Vec3(
                p1.x + (p2.x - p1.x) * t,
                p1.y + (p2.y - p1.y) * t - drop,
                p1.z + (p2.z - p1.z) * t
            )
        }
        val cols = sides + 1
        for (i in 0..segments) {
            val c = centers[i]
            val tangent = (centers[(i + 1).coerceAtMost(segments)] - centers[(i - 1).coerceAtLeast(0)]).normalized()
            val refUp = if (abs(tangent.y) > 0.92f) Vec3(1f, 0f, 0f) else Vec3(0f, 1f, 0f)
            val right = Vec3(
                tangent.y * refUp.z - tangent.z * refUp.y,
                tangent.z * refUp.x - tangent.x * refUp.z,
                tangent.x * refUp.y - tangent.y * refUp.x
            ).normalized()
            val up = Vec3(
                right.y * tangent.z - right.z * tangent.y,
                right.z * tangent.x - right.x * tangent.z,
                right.x * tangent.y - right.y * tangent.x
            ).normalized()
            val v = i.toFloat() / segments.toFloat()
            for (s in 0..sides) {
                val u = s.toFloat() / sides.toFloat()
                val ang = u * 2.0 * PI
                val cx = cos(ang).toFloat()
                val cy = sin(ang).toFloat()
                val nx = right.x * cx + up.x * cy
                val ny = right.y * cx + up.y * cy
                val nz = right.z * cx + up.z * cy
                verts.add(c.x + nx * radius); verts.add(c.y + ny * radius); verts.add(c.z + nz * radius)
                norms.add(nx); norms.add(ny); norms.add(nz)
                uvs.add(u); uvs.add(v)
            }
        }
        for (i in 0 until segments) {
            for (s in 0 until sides) {
                val v00 = i * cols + s
                val v10 = v00 + 1
                val v01 = (i + 1) * cols + s
                val v11 = v01 + 1
                indices.add(v00); indices.add(v10); indices.add(v01)
                indices.add(v10); indices.add(v11); indices.add(v01)
            }
        }
        return recomputeSmoothNormals(verts.toFloatArray(), norms.toFloatArray(), uvs.toFloatArray(), indices.toIntArray())
    }

    private fun handleAddGridSurface(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        commandLogs: MutableList<String>
    ) {
        val baseName = j.optString("name", "Surface").trim().ifBlank { "Surface" }
        val kind = j.optString("kind", "wave").trim().lowercase()
        val width = j.optDouble("width", 8.0).toFloat().coerceIn(0.5f, 120f)
        val depth = j.optDouble("depth", 8.0).toFloat().coerceIn(0.5f, 120f)
        val amp = j.optDouble("amplitude", 0.6).toFloat()
        val freq = j.optDouble("freq", 1.5).toFloat().coerceIn(0.1f, 16f)
        val nx = j.optInt("nx", 20).coerceIn(2, 48)
        val nz = j.optInt("nz", 20).coerceIn(2, 48)
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 0.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val color = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#38BDF8"), 0xFF38BDF8L)
        val rough = j.optDouble("roughness", 0.5).toFloat().coerceIn(0.05f, 1f)
        val seed = j.optInt("seed", 42)
        val phaseOff = (Random(seed).nextFloat() * 2f * PI.toFloat())

        val mesh = buildGridSurfaceMesh(kind, width, depth, amp, freq, nx, nz, phaseOff)
        val name = uniqueName(baseName)
        nodes.add(
            SceneNode(
                name = name,
                nodeType = NodeType.MESH,
                primitiveKind = PrimitiveKind.CUSTOM,
                transform = Transform3D(position = Vec3(px, py, pz)),
                mesh = mesh,
                material = MaterialData(name = "${name}_Mat", baseColor = color, metallic = 0.05f, roughness = rough, doubleSided = true)
            )
        )
        onNodeCreated()
        commandLogs.add("ADD_GRID_SURFACE[$name]: kind=$kind ${nx}x${nz} verts=${mesh.vertexCount} tris=${mesh.triangleCount}")
    }

    internal fun buildGridSurfaceMesh(
        kind: String,
        width: Float,
        depth: Float,
        amp: Float,
        freq: Float,
        nx: Int,
        nz: Int,
        phaseOff: Float
    ): MeshData {
        val cols = nx + 1
        val verts = FloatArray(cols * (nz + 1) * 3)
        val norms = FloatArray(cols * (nz + 1) * 3)
        val uvs = FloatArray(cols * (nz + 1) * 2)
        val indices = IntArray(nx * nz * 6)
        var vPtr = 0
        var uPtr = 0
        for (iz in 0..nz) {
            val vz = iz.toFloat() / nz.toFloat()
            val nzCoord = vz * 2f - 1f
            val z = nzCoord * depth * 0.5f
            for (ix in 0..nx) {
                val ux = ix.toFloat() / nx.toFloat()
                val nxCoord = ux * 2f - 1f
                val x = nxCoord * width * 0.5f
                val r = sqrt(nxCoord * nxCoord + nzCoord * nzCoord)
                val y = when (kind) {
                    "dome" -> (cos((r.coerceAtMost(1f)) * PI * 0.5).toFloat() * amp).coerceAtLeast(0f)
                    "valley" -> -(cos((r.coerceAtMost(1f)) * PI * 0.5).toFloat() * amp)
                    "saddle" -> (nxCoord * nxCoord - nzCoord * nzCoord) * amp * 0.5f
                    "cloth_canopy" -> -((1f - nxCoord * nxCoord * 0.9f) * (1f - nzCoord * nzCoord * 0.9f)) * abs(amp)
                    "terrace" -> {
                        val raw = ((cos((r.coerceAtMost(1.2f)) * PI * 0.45) + 1.0) * 0.5).toFloat()
                        (floor(raw * 5f) / 5f) * amp
                    }
                    "ripple" -> sin(r * freq * 2.0 * PI + phaseOff).toFloat() * amp * (1f / (1f + r * 0.8f))
                    else -> (sin(nxCoord * freq * PI + phaseOff) * cos(nzCoord * freq * PI + phaseOff * 0.5f)).toFloat() * amp
                }
                verts[vPtr] = x; verts[vPtr + 1] = y; verts[vPtr + 2] = z
                vPtr += 3
                uvs[uPtr] = ux; uvs[uPtr + 1] = vz
                uPtr += 2
            }
        }
        var iPtr = 0
        for (iz in 0 until nz) {
            for (ix in 0 until nx) {
                val v00 = iz * cols + ix
                val v10 = v00 + 1
                val v01 = (iz + 1) * cols + ix
                val v11 = v01 + 1
                // Upward CCW (+Y normal)
                indices[iPtr++] = v00; indices[iPtr++] = v01; indices[iPtr++] = v10
                indices[iPtr++] = v10; indices[iPtr++] = v01; indices[iPtr++] = v11
            }
        }
        return recomputeSmoothNormals(verts, norms, uvs, indices)
    }

    private fun handleApplySurfaceRecipe(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ) {
        val targetName = j.optString("name", "").trim()
        val idx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else nodes.indexOfFirst { it.mesh != null }
        if (idx < 0) throw IllegalArgumentException("apply_surface_recipe: node '$targetName' not found.")
        val recipe = j.optString("recipe", "brick_weathered").trim().lowercase()
        val tintRaw = j.optString("tint", "").trim()
        val roughBias = j.optDouble("roughness_bias", 0.0).toFloat().coerceIn(-0.5f, 0.5f)
        val wear = j.optDouble("wear", 0.35).toFloat().coerceIn(0f, 1f)

        data class SurfPreset(val color: Long, val rough: Float, val metal: Float, val pbr: ProceduralPbrType, val bump: Float, val scale: Float, val clearcoat: Float = 0f, val opacity: Float = 1f)
        val sp = when (recipe) {
            "wood_planks" -> SurfPreset(0xFF8B5A2BL, 0.68f, 0.02f, ProceduralPbrType.WOOD_PLANK, 0.45f, 2.2f)
            "wet_asphalt" -> SurfPreset(0xFF1E293BL, 0.22f, 0.08f, ProceduralPbrType.ASPHALT_ROAD, 0.35f, 2.8f, clearcoat = 0.45f)
            "brushed_metal" -> SurfPreset(0xFFCBD5E1L, 0.28f, 0.92f, ProceduralPbrType.BRUSHED_METAL, 0.28f, 3.0f)
            "frosted_glass" -> SurfPreset(0xFFE0F2FEL, 0.32f, 0.05f, ProceduralPbrType.CONCRETE_WORN, 0.12f, 4.0f, opacity = 0.45f)
            "mossy_stone" -> SurfPreset(0xFF5A6E58L, 0.85f, 0.02f, ProceduralPbrType.STONE_COBBLE, 0.7f, 2.0f)
            "car_paint" -> SurfPreset(0xFFDC2626L, 0.18f, 0.55f, ProceduralPbrType.NONE, 0f, 1.0f, clearcoat = 0.9f)
            "rusted_iron" -> SurfPreset(0xFF7C3F2CL, 0.78f, 0.65f, ProceduralPbrType.RUSTED_IRON, 0.55f, 2.2f)
            "marble_polished" -> SurfPreset(0xFFF1F5F9L, 0.14f, 0.04f, ProceduralPbrType.MARBLE_VEIN, 0.22f, 1.5f, clearcoat = 0.6f)
            "fabric_matte" -> SurfPreset(0xFF64748BL, 0.92f, 0f, ProceduralPbrType.FABRIC_WEAVE, 0.32f, 5.5f)
            else -> SurfPreset(0xFF9A3412L, 0.82f, 0.02f, ProceduralPbrType.BRICK_WALL, 0.65f, 1.8f) // brick_weathered
        }
        val base = if (tintRaw.isNotEmpty()) Phase4WorldAndCharacterRecipes.parseHex(tintRaw, sp.color) else sp.color
        val node = nodes[idx]
        nodes[idx] = node.copy(
            material = node.material.copy(
                baseColor = base,
                roughness = (sp.rough + roughBias).coerceIn(0.04f, 1.0f),
                metallic = sp.metal,
                opacity = sp.opacity,
                clearcoat = sp.clearcoat,
                proceduralPbrType = sp.pbr,
                proceduralPbrScale = sp.scale,
                proceduralBumpStrength = sp.bump,
                proceduralWear = wear,
                proceduralTintColor = base
            )
        )
        commandLogs.add("APPLY_SURFACE_RECIPE[${node.name}]: recipe=$recipe pbr=${sp.pbr.name} wear=$wear")
    }

    private fun handleAddSecondaryOverlap(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        onUpdateTotalFrames: (Int) -> Unit,
        findNodeIndex: (String) -> Int,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val childName = j.optString("name", "").trim()
        val parentName = j.optString("parent_name", "").trim()
        val cIdx = findNodeIndex(childName)
        if (cIdx < 0) throw IllegalArgumentException("add_secondary_overlap: child node '$childName' not found.")
        val pIdx = if (parentName.isNotEmpty()) findNodeIndex(parentName) else -1
        val lagFrames = j.optInt("lag_frames", 3).coerceIn(0, 30)
        val damping = j.optDouble("damping", 0.65).toFloat().coerceIn(0.05f, 0.99f)
        val amp = j.optDouble("amplitude", 12.0).toFloat().coerceIn(0.1f, 90f)
        val axis = j.optString("axis", "x").trim().lowercase()
        val startF = j.optInt("start_frame", 0).coerceAtLeast(0)
        val endF = j.optInt("end_frame", 90).coerceAtLeast(startF + 10)

        val child = nodes[cIdx]
        val baseRot = child.transform.rotation
        val parentHasMotion = if (pIdx >= 0) keyframes.any { it.targetNodeId == nodes[pIdx].id && it.property == KeyframeProperty.POSITION } else false
        val step = ((endF - startF) / 10).coerceAtLeast(3)
        var f = startF
        var peakIdx = 0
        while (f <= endF) {
            val t = (f - startF).toFloat() / (endF - startF).toFloat().coerceAtLeast(0.001f)
            val env = if (parentHasMotion) (1f - (1f - damping) * t).coerceIn(0.15f, 1f) else 1f
            val phase = ((f - lagFrames).toFloat() / 12f) * PI.toFloat()
            val angle = sin(phase) * amp * env
            val nextRot = when (axis) {
                "y" -> Vec3(baseRot.x, baseRot.y + angle, baseRot.z)
                "z" -> Vec3(baseRot.x, baseRot.y, baseRot.z + angle)
                else -> Vec3(baseRot.x + angle, baseRot.y, baseRot.z)
            }
            upsertVec3Keyframe(child.id, f, KeyframeProperty.ROTATION, nextRot, InterpolationType.EASE_IN_OUT)
            peakIdx++
            if (f == endF) break
            f = (f + step).coerceAtMost(endF)
        }
        onUpdateTotalFrames(endF)
        commandLogs.add("ADD_SECONDARY_OVERLAP[${child.name}]: lag=$lagFrames axis=$axis keys=$peakIdx parent=${parentName.ifEmpty { "idle" }}")
    }

    private fun handleAddProductStudio(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        applyLightingRig: (preset: String, target: String) -> Unit,
        frameCamera: (name: String, target: String, angleDeg: Double, elevDeg: Double, fill: Float, fov: Float) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Studio").trim().ifBlank { "Studio" }
        val target = j.optString("target", "").trim()
        val bgHex = Phase4WorldAndCharacterRecipes.parseHex(j.optString("backdrop_color", "#0F172A"), 0xFF0F172AL)
        val pedHex = Phase4WorldAndCharacterRecipes.parseHex(j.optString("pedestal_color", "#1E293B"), 0xFF1E293BL)
        val width = j.optDouble("width", 10.0).toFloat().coerceIn(3f, 60f)
        val height = j.optDouble("height", 5.0).toFloat().coerceIn(2f, 30f)
        val preset = j.optString("preset", "PRODUCT_SOFT").trim().uppercase()
        val frameHero = j.optBoolean("frame_hero", true)

        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3.ZERO, 0f, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        // Smooth curved L-cove cyclorama backdrop
        val coveMesh = buildCycloramaMesh(width, width * 0.7f, height)
        Phase4WorldAndCharacterRecipes.addChildMesh(
            nodes, root.id, "${rp}_Backdrop", PrimitiveKind.CUSTOM, coveMesh, Vec3.ZERO, Vec3.ZERO, Vec3.ONE,
            MaterialData(name = "${rp}_BackdropMat", baseColor = bgHex, metallic = 0.02f, roughness = 0.88f, doubleSided = true),
            false, onNodeCreated
        )
        // Grounded display pedestal at Y=0
        val cyl = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
        Phase4WorldAndCharacterRecipes.addChildMesh(
            nodes, root.id, "${rp}_Pedestal", PrimitiveKind.CYLINDER, cyl, Vec3(0f, 0.25f, 0f), Vec3.ZERO, Vec3(2.4f, 0.5f, 2.4f),
            MaterialData(name = "${rp}_PedestalMat", baseColor = pedHex, metallic = 0.25f, roughness = 0.35f),
            true, onNodeCreated
        )
        // Reuse existing 3-point lighting rig (keeps total lights <= 8)
        applyLightingRig(preset, target)
        if (frameHero) {
            frameCamera("${rp}_Cam", target.ifEmpty { "${rp}_Pedestal" }, 28.0, 16.0, 0.65f, 42f)
        }
        commandLogs.add("ADD_PRODUCT_STUDIO[$rp]: preset=$preset width=$width height=$height frameHero=$frameHero (grouped)")
    }

    private fun buildCycloramaMesh(width: Float, depth: Float, height: Float): MeshData {
        val curveSegs = 8
        val profile = ArrayList<Pair<Float, Float>>()
        // Floor runs from +depth*0.5 to -depth*0.15
        val r = (minOf(depth * 0.45f, height * 0.45f)).coerceAtLeast(0.6f)
        val curveZ = -depth * 0.5f + r
        profile.add(0f to (depth * 0.5f))
        for (i in 0..curveSegs) {
            val a = i.toFloat() / curveSegs.toFloat() * (PI * 0.5).toFloat()
            val y = r - cos(a) * r
            val z = curveZ - sin(a) * r
            profile.add(y to z)
        }
        profile.add(height to (-depth * 0.5f))
        val cols = 2
        val verts = FloatArray(profile.size * cols * 3)
        val norms = FloatArray(profile.size * cols * 3)
        val uvs = FloatArray(profile.size * cols * 2)
        val indices = IntArray((profile.size - 1) * 6)
        for (i in profile.indices) {
            val (y, z) = profile[i]
            val v = i.toFloat() / (profile.size - 1).toFloat()
            val p0 = i * cols
            verts[p0 * 3] = -width * 0.5f; verts[p0 * 3 + 1] = y; verts[p0 * 3 + 2] = z
            verts[(p0 + 1) * 3] = width * 0.5f; verts[(p0 + 1) * 3 + 1] = y; verts[(p0 + 1) * 3 + 2] = z
            uvs[p0 * 2] = 0f; uvs[p0 * 2 + 1] = v
            uvs[(p0 + 1) * 2] = 1f; uvs[(p0 + 1) * 2 + 1] = v
        }
        var ip = 0
        for (i in 0 until profile.size - 1) {
            val a = i * cols
            val b = a + 1
            val c = (i + 1) * cols
            val d = c + 1
            indices[ip++] = a; indices[ip++] = b; indices[ip++] = c
            indices[ip++] = b; indices[ip++] = d; indices[ip++] = c
        }
        return recomputeSmoothNormals(verts, norms, uvs, indices)
    }

    private fun handleAddTitleCard3d(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onUpdateTotalFrames: (Int) -> Unit,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Title").trim().ifBlank { "Title" }
        val text = j.optString("text", "DRAFTRIG").trim().ifBlank { "DRAFTRIG" }.take(24)
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 2.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val w = j.optDouble("width", 4.5).toFloat().coerceIn(1.2f, 20f)
        val h = j.optDouble("height", 1.4).toFloat().coerceIn(0.4f, 10f)
        val plateColor = Phase4WorldAndCharacterRecipes.parseHex(j.optString("plate_color", "#0F172A"), 0xFF0F172AL)
        val accentColor = Phase4WorldAndCharacterRecipes.parseHex(j.optString("accent_color", "#38BDF8"), 0xFF38BDF8L)
        val animateIn = j.optBoolean("animate_in", true)
        val startF = j.optInt("start_frame", 0).coerceAtLeast(0)
        val endF = j.optInt("end_frame", 36).coerceAtLeast(startF + 6)

        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3(px, py, pz), 0f, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val plateMat = MaterialData(name = "${rp}_PlateMat", baseColor = plateColor, metallic = 0.35f, roughness = 0.32f, clearcoat = 0.5f)
        val trimMat = MaterialData(name = "${rp}_TrimMat", baseColor = accentColor, metallic = 0.1f, roughness = 0.2f, emissionStrength = 1.6f, emissionColor = accentColor)

        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Plate", PrimitiveKind.CUBE, cube, Vec3.ZERO, Vec3.ZERO, Vec3(w, h, 0.14f), plateMat, true, onNodeCreated)
        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Trim_Top", PrimitiveKind.CUBE, cube, Vec3(0f, h * 0.5f + 0.04f, 0.02f), Vec3.ZERO, Vec3(w * 1.02f, 0.07f, 0.18f), trimMat, false, onNodeCreated)
        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Trim_Bot", PrimitiveKind.CUBE, cube, Vec3(0f, -(h * 0.5f + 0.04f), 0.02f), Vec3.ZERO, Vec3(w * 1.02f, 0.07f, 0.18f), trimMat, false, onNodeCreated)

        val textData = Text3DData(text = text, depth = 0.14f, fontSize = (h * 0.44f).coerceIn(0.2f, 2.0f), bevel = 0.02f, bold = true)
        val textMesh = runCatching { Text3DMeshFactory.buildTextMesh(textData) }.getOrNull()
        if (textMesh != null && textMesh.vertexCount > 0) {
            val textMat = MaterialData(name = "${rp}_TextMat", baseColor = 0xFFF8FAFCL, metallic = 0.25f, roughness = 0.22f, emissionStrength = 0.65f, emissionColor = accentColor)
            val txtNode = SceneNode(
                parentId = root.id,
                name = "${rp}_Text",
                nodeType = NodeType.TEXT_3D,
                primitiveKind = PrimitiveKind.CUSTOM,
                transform = Transform3D(position = Vec3(0f, 0f, 0.10f)),
                mesh = textMesh,
                material = textMat,
                textData = textData
            )
            nodes.add(txtNode)
            onNodeCreated()
        } else {
            // Geometric fallback bar if glyph generation returns empty
            Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_TextBar", PrimitiveKind.CUBE, cube, Vec3(0f, 0f, 0.10f), Vec3.ZERO, Vec3(w * 0.72f, h * 0.24f, 0.08f), trimMat, false, onNodeCreated)
        }

        if (animateIn) {
            upsertVec3Keyframe(root.id, startF, KeyframeProperty.SCALE, Vec3(0.05f, 0.05f, 0.05f), InterpolationType.EASE_IN_OUT)
            upsertVec3Keyframe(root.id, endF, KeyframeProperty.SCALE, Vec3.ONE, InterpolationType.EASE_IN_OUT)
            upsertVec3Keyframe(root.id, startF, KeyframeProperty.POSITION, Vec3(px, py - 0.5f, pz), InterpolationType.EASE_IN_OUT)
            upsertVec3Keyframe(root.id, endF, KeyframeProperty.POSITION, Vec3(px, py, pz), InterpolationType.EASE_IN_OUT)
            onUpdateTotalFrames(endF)
        }
        commandLogs.add("ADD_TITLE_CARD_3D[$rp]: text='$text' animateIn=$animateIn (grouped)")
    }

    private fun handleAddVfxSetpiece(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onUpdateTotalFrames: (Int) -> Unit,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Vfx").trim().ifBlank { "Vfx" }
        val kind = j.optString("kind", "portal_ring").trim().lowercase()
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 0.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val s = j.optDouble("scale", 1.0).toFloat().coerceIn(0.2f, 8f)
        val c1 = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#38BDF8"), 0xFF38BDF8L)
        val c2 = Phase4WorldAndCharacterRecipes.parseHex(j.optString("secondary_color", "#A855F7"), 0xFFA855F7L)
        val startF = j.optInt("start_frame", 0).coerceAtLeast(0)
        val endF = j.optInt("end_frame", 90).coerceAtLeast(startF + 12)

        // Strictly ZERO extra hardware point lights — pure emissive animated geometry!
        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3(px, py, pz), 0f, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val torus = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.TORUS)
        val cyl = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
        val cone = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CONE)
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val matA = MaterialData(name = "${rp}_MatA", baseColor = c1, metallic = 0f, roughness = 0.2f, emissionStrength = 2.4f, emissionColor = c1)
        val matB = MaterialData(name = "${rp}_MatB", baseColor = c2, metallic = 0f, roughness = 0.2f, emissionStrength = 2.0f, emissionColor = c2)

        when (kind) {
            "tornado" -> {
                for (i in 0 until 6) {
                    val h = (0.3f + i * 0.55f) * s
                    val r = (0.4f + i * 0.26f) * s
                    val ring = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Ring_$i", PrimitiveKind.TORUS, torus, Vec3(0f, h, 0f), Vec3.ZERO, Vec3(r, 0.22f * s, r), if (i % 2 == 0) matA else matB, false, onNodeCreated)
                    upsertVec3Keyframe(ring.id, startF, KeyframeProperty.ROTATION, Vec3(0f, 0f, 0f), InterpolationType.LINEAR)
                    upsertVec3Keyframe(ring.id, endF, KeyframeProperty.ROTATION, Vec3(0f, 720f * (if (i % 2 == 0) 1f else -1f), 0f), InterpolationType.LINEAR)
                }
            }
            "lightning_bolt" -> {
                val rng = Random(42)
                for (i in 0 until 5) {
                    val offX = (if (i % 2 == 0) 0.25f else -0.25f) * s
                    val bolt = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Bolt_$i", PrimitiveKind.CUBE, cube, Vec3(offX, (0.5f + i * 0.9f) * s, 0f), Vec3(0f, 0f, (rng.nextFloat() * 36f - 18f)), Vec3(0.14f * s, 1.05f * s, 0.14f * s), matA, false, onNodeCreated)
                    val midF = (startF + endF) / 2
                    upsertVec3Keyframe(bolt.id, startF, KeyframeProperty.SCALE, Vec3(0.05f * s, 1.05f * s, 0.05f * s), InterpolationType.STEP)
                    upsertVec3Keyframe(bolt.id, midF, KeyframeProperty.SCALE, Vec3(0.22f * s, 1.05f * s, 0.22f * s), InterpolationType.STEP)
                    upsertVec3Keyframe(bolt.id, endF, KeyframeProperty.SCALE, Vec3(0.05f * s, 1.05f * s, 0.05f * s), InterpolationType.STEP)
                }
            }
            "campfire" -> {
                val logMat = MaterialData(name = "${rp}_LogMat", baseColor = 0xFF5C3A21L, metallic = 0f, roughness = 0.92f)
                for (i in 0 until 3) {
                    Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Log_$i", PrimitiveKind.CYLINDER, cyl, Vec3(0f, 0.12f * s, 0f), Vec3(75f, i * 60f, 0f), Vec3(0.16f * s, 1.1f * s, 0.16f * s), logMat, true, onNodeCreated)
                }
                val flameOuter = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_FlameOuter", PrimitiveKind.CONE, cone, Vec3(0f, 0.45f * s, 0f), Vec3.ZERO, Vec3(0.55f * s, 0.85f * s, 0.55f * s), matA, false, onNodeCreated)
                val flameCore = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_FlameCore", PrimitiveKind.CONE, cone, Vec3(0f, 0.35f * s, 0f), Vec3.ZERO, Vec3(0.32f * s, 0.55f * s, 0.32f * s), matB, false, onNodeCreated)
                val midF = (startF + endF) / 2
                upsertVec3Keyframe(flameOuter.id, startF, KeyframeProperty.SCALE, Vec3(0.55f * s, 0.8f * s, 0.55f * s), InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(flameOuter.id, midF, KeyframeProperty.SCALE, Vec3(0.62f * s, 1.05f * s, 0.62f * s), InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(flameOuter.id, endF, KeyframeProperty.SCALE, Vec3(0.55f * s, 0.8f * s, 0.55f * s), InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(flameCore.id, startF, KeyframeProperty.ROTATION, Vec3.ZERO, InterpolationType.LINEAR)
                upsertVec3Keyframe(flameCore.id, endF, KeyframeProperty.ROTATION, Vec3(0f, 360f, 0f), InterpolationType.LINEAR)
            }
            "rain_curtain" -> {
                val rng = Random(7)
                val dropMat = MaterialData(name = "${rp}_DropMat", baseColor = c1, metallic = 0f, roughness = 0.1f, opacity = 0.45f, emissionStrength = 0.8f, emissionColor = c1)
                for (i in 0 until 12) {
                    val rx = (rng.nextFloat() * 4f - 2f) * s
                    val rz = (rng.nextFloat() * 2f - 1f) * s
                    val topY = (2.8f + rng.nextFloat() * 1.4f) * s
                    val streak = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Drop_$i", PrimitiveKind.CYLINDER, cyl, Vec3(rx, topY, rz), Vec3.ZERO, Vec3(0.03f * s, 0.7f * s, 0.03f * s), dropMat, false, onNodeCreated)
                    upsertVec3Keyframe(streak.id, startF, KeyframeProperty.POSITION, Vec3(rx, topY, rz), InterpolationType.LINEAR)
                    upsertVec3Keyframe(streak.id, endF, KeyframeProperty.POSITION, Vec3(rx, 0.35f * s, rz), InterpolationType.LINEAR)
                }
            }
            "energy_beam" -> {
                val core = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Core", PrimitiveKind.CYLINDER, cyl, Vec3(0f, 2.0f * s, 0f), Vec3.ZERO, Vec3(0.28f * s, 4.0f * s, 0.28f * s), matA, false, onNodeCreated)
                val midF = (startF + endF) / 2
                upsertVec3Keyframe(core.id, startF, KeyframeProperty.SCALE, Vec3(0.24f * s, 4.0f * s, 0.24f * s), InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(core.id, midF, KeyframeProperty.SCALE, Vec3(0.38f * s, 4.0f * s, 0.38f * s), InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(core.id, endF, KeyframeProperty.SCALE, Vec3(0.24f * s, 4.0f * s, 0.24f * s), InterpolationType.EASE_IN_OUT)
                for (i in 0 until 4) {
                    val h = (0.6f + i * 0.9f) * s
                    val ring = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Helix_$i", PrimitiveKind.TORUS, torus, Vec3(0f, h, 0f), Vec3(15f, i * 45f, 0f), Vec3(0.7f * s, 0.14f * s, 0.7f * s), matB, false, onNodeCreated)
                    upsertVec3Keyframe(ring.id, startF, KeyframeProperty.ROTATION, Vec3(15f, i * 45f, 0f), InterpolationType.LINEAR)
                    upsertVec3Keyframe(ring.id, endF, KeyframeProperty.ROTATION, Vec3(15f, i * 45f + 360f, 0f), InterpolationType.LINEAR)
                }
            }
            else -> { // portal_ring
                val outer = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_OuterRing", PrimitiveKind.TORUS, torus, Vec3(0f, 1.5f * s, 0f), Vec3(90f, 0f, 0f), Vec3(1.5f * s, 0.32f * s, 1.5f * s), matA, false, onNodeCreated)
                val inner = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_InnerRing", PrimitiveKind.TORUS, torus, Vec3(0f, 1.5f * s, 0f), Vec3(90f, 0f, 0f), Vec3(1.1f * s, 0.24f * s, 1.1f * s), matB, false, onNodeCreated)
                val coreMat = MaterialData(name = "${rp}_CoreMat", baseColor = c2, metallic = 0f, roughness = 0.15f, opacity = 0.55f, emissionStrength = 1.6f, emissionColor = c1)
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Core", PrimitiveKind.CYLINDER, cyl, Vec3(0f, 1.5f * s, 0f), Vec3(90f, 0f, 0f), Vec3(1.8f * s, 0.06f * s, 1.8f * s), coreMat, false, onNodeCreated)
                upsertVec3Keyframe(outer.id, startF, KeyframeProperty.ROTATION, Vec3(90f, 0f, 0f), InterpolationType.LINEAR)
                upsertVec3Keyframe(outer.id, endF, KeyframeProperty.ROTATION, Vec3(90f, 0f, 360f), InterpolationType.LINEAR)
                upsertVec3Keyframe(inner.id, startF, KeyframeProperty.ROTATION, Vec3(90f, 0f, 0f), InterpolationType.LINEAR)
                upsertVec3Keyframe(inner.id, endF, KeyframeProperty.ROTATION, Vec3(90f, 0f, -540f), InterpolationType.LINEAR)
            }
        }
        onUpdateTotalFrames(endF)
        commandLogs.add("ADD_VFX_SETPIECE[$rp]: kind=$kind (0 extra hardware lights, grouped)")
    }

    private fun handleAddStairsOrBridge(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Struct").trim().ifBlank { "Struct" }
        val kind = j.optString("kind", "straight_stairs").trim().lowercase()
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 0.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val rotY = j.optDouble("rot_y", 0.0).toFloat()
        val length = j.optDouble("length", 5.0).toFloat().coerceIn(1.5f, 60f)
        val width = j.optDouble("width", 1.8).toFloat().coerceIn(0.6f, 20f)
        val height = j.optDouble("height", 2.6).toFloat().coerceIn(0.5f, 25f)
        val steps = j.optInt("steps", 12).coerceIn(3, 40)
        val handrails = j.optBoolean("handrails", true)
        val color = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#94A3B8"), 0xFF94A3B8L)

        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3(px, py, pz), rotY, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val cyl = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
        val mainMat = MaterialData(name = "${rp}_Mat", baseColor = color, metallic = 0.15f, roughness = 0.58f)
        val railMat = MaterialData(name = "${rp}_RailMat", baseColor = Phase4WorldAndCharacterRecipes.blendColor(color, 0xFF1E293BL, 0.4f), metallic = 0.65f, roughness = 0.35f)

        when (kind) {
            "spiral_stairs" -> {
                val r = width * 0.65f
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Pole", PrimitiveKind.CYLINDER, cyl, Vec3(0f, height * 0.5f, 0f), Vec3.ZERO, Vec3(0.24f, height, 0.24f), railMat, true, onNodeCreated)
                val stepH = height / steps
                for (i in 0 until steps) {
                    val ang = i * (2.0 * PI / steps.coerceAtLeast(8))
                    val deg = (-ang * 180.0 / PI).toFloat()
                    val cy = (i + 0.5f) * stepH
                    Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Step_$i", PrimitiveKind.CUBE, cube, Vec3((cos(ang) * r * 0.55f).toFloat(), cy, (sin(ang) * r * 0.55f).toFloat()), Vec3(0f, deg, 0f), Vec3(r, stepH * 0.35f, 0.55f), mainMat, true, onNodeCreated)
                    if (handrails) {
                        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Post_$i", PrimitiveKind.CYLINDER, cyl, Vec3((cos(ang) * r).toFloat(), cy + 0.45f, (sin(ang) * r).toFloat()), Vec3.ZERO, Vec3(0.05f, 0.9f, 0.05f), railMat, false, onNodeCreated)
                    }
                }
            }
            "arch_bridge" -> {
                val segs = steps.coerceIn(6, 20)
                val pierH = (height * 0.55f).coerceAtLeast(0.6f)
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Pier_L", PrimitiveKind.CUBE, cube, Vec3(0f, pierH * 0.5f, -length * 0.48f), Vec3.ZERO, Vec3(width * 1.05f, pierH, 0.65f), mainMat, true, onNodeCreated)
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Pier_R", PrimitiveKind.CUBE, cube, Vec3(0f, pierH * 0.5f, length * 0.48f), Vec3.ZERO, Vec3(width * 1.05f, pierH, 0.65f), mainMat, true, onNodeCreated)
                for (i in 0 until segs) {
                    val t = (i + 0.5f) / segs.toFloat()
                    val lz = -length * 0.5f + t * length
                    val arch = 4f * t * (1f - t) * (height * 0.45f)
                    val deckY = pierH + arch
                    Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Deck_$i", PrimitiveKind.CUBE, cube, Vec3(0f, deckY, lz), Vec3.ZERO, Vec3(width, 0.18f, length / segs + 0.04f), mainMat, true, onNodeCreated)
                    if (handrails) {
                        for (side in listOf(-1f, 1f)) {
                            Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Rail_${i}_${if (side < 0) "L" else "R"}", PrimitiveKind.CUBE, cube, Vec3(side * (width * 0.5f - 0.06f), deckY + 0.48f, lz), Vec3.ZERO, Vec3(0.08f, 0.85f, length / segs + 0.02f), railMat, false, onNodeCreated)
                        }
                    }
                }
            }
            "truss_bridge" -> {
                val deckY = height.coerceAtLeast(1.2f)
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Pier_L", PrimitiveKind.CUBE, cube, Vec3(0f, deckY * 0.5f, -length * 0.48f), Vec3.ZERO, Vec3(width, deckY, 0.55f), mainMat, true, onNodeCreated)
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Pier_R", PrimitiveKind.CUBE, cube, Vec3(0f, deckY * 0.5f, length * 0.48f), Vec3.ZERO, Vec3(width, deckY, 0.55f), mainMat, true, onNodeCreated)
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Deck", PrimitiveKind.CUBE, cube, Vec3(0f, deckY, 0f), Vec3.ZERO, Vec3(width, 0.22f, length), mainMat, true, onNodeCreated)
                val bays = (steps / 2).coerceIn(3, 12)
                for (side in listOf(-1f, 1f)) {
                    val sx = side * (width * 0.5f - 0.08f)
                    val tag = if (side < 0f) "L" else "R"
                    if (handrails) {
                        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_TopChord_$tag", PrimitiveKind.CUBE, cube, Vec3(sx, deckY + 1.3f, 0f), Vec3.ZERO, Vec3(0.12f, 0.12f, length), railMat, true, onNodeCreated)
                    }
                    for (b in 0..bays) {
                        val bz = -length * 0.5f + b * (length / bays)
                        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Post_${tag}_$b", PrimitiveKind.CUBE, cube, Vec3(sx, deckY + 0.65f, bz), Vec3.ZERO, Vec3(0.12f, 1.3f, 0.12f), railMat, false, onNodeCreated)
                        if (b < bays) {
                            val midZ = bz + (length / bays) * 0.5f
                            Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Diag_${tag}_$b", PrimitiveKind.CUBE, cube, Vec3(sx, deckY + 0.65f, midZ), Vec3(if (b % 2 == 0) 42f else -42f, 0f, 0f), Vec3(0.08f, 1.75f, 0.08f), railMat, false, onNodeCreated)
                        }
                    }
                }
            }
            else -> { // straight_stairs grounded at localY = 0
                val stepH = height / steps
                val stepD = length / steps
                for (i in 0 until steps) {
                    val sy = (i + 0.5f) * stepH
                    val sz = -length * 0.5f + (i + 0.5f) * stepD
                    Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Step_$i", PrimitiveKind.CUBE, cube, Vec3(0f, sy, sz), Vec3.ZERO, Vec3(width, stepH, stepD + 0.02f), mainMat, true, onNodeCreated)
                }
                if (handrails) {
                    val slopeLen = sqrt(length * length + height * height)
                    val slopeAngle = (atan2(height.toDouble(), length.toDouble()) * 180.0 / PI).toFloat()
                    for (side in listOf(-1f, 1f)) {
                        val sx = side * (width * 0.5f - 0.06f)
                        val tag = if (side < 0f) "L" else "R"
                        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Rail_$tag", PrimitiveKind.CUBE, cube, Vec3(sx, height * 0.5f + 0.85f, 0f), Vec3(-slopeAngle, 0f, 0f), Vec3(0.08f, 0.08f, slopeLen), railMat, false, onNodeCreated)
                        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_PostBot_$tag", PrimitiveKind.CYLINDER, cyl, Vec3(sx, 0.45f, -length * 0.46f), Vec3.ZERO, Vec3(0.07f, 0.9f, 0.07f), railMat, false, onNodeCreated)
                        Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_PostTop_$tag", PrimitiveKind.CYLINDER, cyl, Vec3(sx, height + 0.45f, length * 0.46f), Vec3.ZERO, Vec3(0.07f, 0.9f, 0.07f), railMat, false, onNodeCreated)
                    }
                }
            }
        }
        commandLogs.add("ADD_STAIRS_OR_BRIDGE[$rp]: kind=$kind steps=$steps handrails=$handrails (grouped)")
    }

    internal fun recomputeSmoothNormals(
        verts: FloatArray,
        initialNorms: FloatArray,
        uvs: FloatArray,
        indices: IntArray
    ): MeshData {
        val acc = FloatArray(verts.size)
        var i = 0
        while (i + 2 < indices.size) {
            val a = indices[i] * 3
            val b = indices[i + 1] * 3
            val c = indices[i + 2] * 3
            if (a + 2 < verts.size && b + 2 < verts.size && c + 2 < verts.size) {
                val abx = verts[b] - verts[a]
                val aby = verts[b + 1] - verts[a + 1]
                val abz = verts[b + 2] - verts[a + 2]
                val acx = verts[c] - verts[a]
                val acy = verts[c + 1] - verts[a + 1]
                val acz = verts[c + 2] - verts[a + 2]
                val nx = aby * acz - abz * acy
                val ny = abz * acx - abx * acz
                val nz = abx * acy - aby * acx
                acc[a] += nx; acc[a + 1] += ny; acc[a + 2] += nz
                acc[b] += nx; acc[b + 1] += ny; acc[b + 2] += nz
                acc[c] += nx; acc[c + 1] += ny; acc[c + 2] += nz
            }
            i += 3
        }
        val out = FloatArray(verts.size)
        var v = 0
        while (v + 2 < verts.size) {
            val x = acc[v]; val y = acc[v + 1]; val z = acc[v + 2]
            val len = sqrt(x * x + y * y + z * z)
            if (len > 1e-6f) {
                out[v] = x / len; out[v + 1] = y / len; out[v + 2] = z / len
            } else {
                out[v] = initialNorms[v]; out[v + 1] = initialNorms[v + 1]; out[v + 2] = initialNorms[v + 2]
                if (out[v] == 0f && out[v + 1] == 0f && out[v + 2] == 0f) out[v + 1] = 1f
            }
            v += 3
        }
        return MeshData(vertices = verts, normals = out, uvs = uvs, indices = indices)
    }
}
