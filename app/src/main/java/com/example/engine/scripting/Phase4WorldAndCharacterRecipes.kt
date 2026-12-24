package com.example.engine.scripting

import com.example.engine.model.InterpolationType
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Shared Phase 4A recipe handlers: Auto-Parent Root Grouping + 6 world, prop,
 * vehicle, character choreography, palette harmonization, and nature cluster helpers.
 *
 * Extracted from DraftRigScriptEngine.kt to stay clean and well below JVM 64 KB
 * bytecode method limits. 100% offline-first & trademark-free.
 */
object Phase4WorldAndCharacterRecipes {

    /**
     * Creates a non-rendering transform root (`NodeType.GROUP`) at world [pos] with Y-rotation [rotY].
     * All child parts created with `parentId = root.id` transform cleanly as one unit when the root
     * is moved, rotated, scaled, or keyframed.
     */
    fun createGroupRootNode(
        name: String,
        pos: Vec3,
        rotY: Float,
        nodes: MutableList<SceneNode>,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit
    ): SceneNode {
        val safeBase = name.trim().ifBlank { "Group" }
        val rootName = uniqueName(safeBase)
        val root = SceneNode(
            name = rootName,
            nodeType = NodeType.GROUP,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = pos, rotation = Vec3(0f, rotY, 0f), scale = Vec3.ONE)
        )
        nodes.add(root)
        onNodeCreated()
        return root
    }

    internal fun parseHex(raw: String, fallback: Long = 0xFF94A3B8L): Long {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return fallback
        when (trimmed.lowercase()) {
            "red" -> return 0xFFEF4444L
            "green" -> return 0xFF22C55EL
            "blue" -> return 0xFF3B82F6L
            "cyan" -> return 0xFF38BDF8L
            "gold" -> return 0xFFD4AF37L
            "orange" -> return 0xFFF97316L
            "purple" -> return 0xFF8B5CF6L
            "white" -> return 0xFFF8FAFCL
            "black" -> return 0xFF0F172AL
            "gray", "grey" -> return 0xFF64748BL
            "brown" -> return 0xFF8B5A2BL
            "yellow" -> return 0xFFFDE68AL
        }
        val hex = trimmed.removePrefix("#").removePrefix("0x").removePrefix("0X")
        val parsed = hex.toLongOrNull(16) ?: return fallback
        return if (hex.length <= 6) (0xFF000000L or parsed) else parsed
    }

    internal fun blendColor(a: Long, b: Long, t: Float): Long {
        val k = t.coerceIn(0f, 1f)
        val ar = ((a shr 16) and 0xFF).toFloat()
        val ag = ((a shr 8) and 0xFF).toFloat()
        val ab = (a and 0xFF).toFloat()
        val br = ((b shr 16) and 0xFF).toFloat()
        val bg = ((b shr 8) and 0xFF).toFloat()
        val bb = (b and 0xFF).toFloat()
        val r = (ar + (br - ar) * k).roundToInt().coerceIn(0, 255)
        val g = (ag + (bg - ag) * k).roundToInt().coerceIn(0, 255)
        val bl = (ab + (bb - ab) * k).roundToInt().coerceIn(0, 255)
        return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or bl.toLong()
    }

    internal fun addChildMesh(
        nodes: MutableList<SceneNode>,
        parentId: String?,
        name: String,
        kind: PrimitiveKind,
        mesh: MeshData,
        localPos: Vec3,
        localRot: Vec3 = Vec3.ZERO,
        localScale: Vec3 = Vec3.ONE,
        material: MaterialData,
        castShadow: Boolean = true,
        onNodeCreated: () -> Unit
    ): SceneNode {
        val node = SceneNode(
            parentId = parentId,
            name = name,
            nodeType = NodeType.MESH,
            primitiveKind = kind,
            transform = Transform3D(position = localPos, rotation = localRot, scale = localScale),
            mesh = mesh,
            material = material,
            castShadow = castShadow
        )
        nodes.add(node)
        onNodeCreated()
        return node
    }

    fun handle(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        fps: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        onNodeCreated: () -> Unit,
        findNodeIndex: (String) -> Int,
        uniqueName: (String) -> String,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ): Boolean {
        when (op) {
            "add_room_shell" -> handleAddRoomShell(j, nodes, uniqueName, onNodeCreated, commandLogs)
            "add_furniture_prop" -> handleAddFurnitureProp(j, nodes, uniqueName, onNodeCreated, commandLogs)
            "add_vehicle" -> handleAddVehicle(j, nodes, fps, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
            "choreograph_character" -> handleChoreographCharacter(j, nodes, onUpdateTotalFrames, findNodeIndex, upsertVec3Keyframe, commandLogs)
            "apply_palette_theme" -> handleApplyPaletteTheme(j, nodes, commandLogs)
            "add_nature_cluster" -> handleAddNatureCluster(j, nodes, uniqueName, onNodeCreated, commandLogs)
            else -> return false
        }
        return true
    }

    private fun handleAddRoomShell(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Room").trim().ifBlank { "Room" }
        val w = j.optDouble("width", 6.0).toFloat().coerceIn(2.0f, 40.0f)
        val d = j.optDouble("depth", 5.0).toFloat().coerceIn(2.0f, 40.0f)
        val h = j.optDouble("height", 3.0).toFloat().coerceIn(2.2f, 15.0f)
        val t = j.optDouble("wall_thick", 0.2).toFloat().coerceIn(0.06f, 0.8f)
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 0.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val rotY = j.optDouble("rot_y", 0.0).toFloat()
        val doorWall = j.optString("door_wall", "front").trim().lowercase()
        val windowWall = j.optString("window_wall", "right").trim().lowercase()
        val wallColor = parseHex(j.optString("wall_color", "#E2E8F0"), 0xFFE2E8F0L)
        val floorColor = parseHex(j.optString("floor_color", "#8B5A2B"), 0xFF8B5A2BL)

        val root = createGroupRootNode(prefix, Vec3(px, py, pz), rotY, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val wallMat = MaterialData(name = "${rp}_WallMat", baseColor = wallColor, metallic = 0.02f, roughness = 0.82f)
        val floorMat = MaterialData(name = "${rp}_FloorMat", baseColor = floorColor, metallic = 0.04f, roughness = 0.68f)
        val ceilMat = MaterialData(name = "${rp}_CeilMat", baseColor = blendColor(wallColor, 0xFFFFFFFFL, 0.25f), metallic = 0f, roughness = 0.88f)
        val glassMat = MaterialData(
            name = "${rp}_GlassMat",
            baseColor = 0xFF93C5FDL,
            metallic = 0.1f,
            roughness = 0.08f,
            opacity = 0.35f,
            emissionStrength = 0.25f,
            emissionColor = 0xFFBFDBFEL
        )

        // Floor grounded at localY = 0 (thickness = t)
        addChildMesh(nodes, root.id, "${rp}_Floor", PrimitiveKind.CUBE, cube, Vec3(0f, t * 0.5f, 0f), Vec3.ZERO, Vec3(w, t, d), floorMat, true, onNodeCreated)
        // Ceiling sitting cleanly on top of walls
        addChildMesh(nodes, root.id, "${rp}_Ceiling", PrimitiveKind.CUBE, cube, Vec3(0f, h + t * 0.5f, 0f), Vec3.ZERO, Vec3(w, t, d), ceilMat, true, onNodeCreated)

        val wallNames = listOf("front", "back", "left", "right")
        val doorW = 1.1f.coerceAtMost((minOf(w, d) - 0.8f).coerceAtLeast(0.7f))
        val doorH = 2.2f.coerceAtMost(h - 0.35f)
        val winW = 1.6f.coerceAtMost((minOf(w, d) - 1.0f).coerceAtLeast(0.6f))
        val winH = 1.1f.coerceAtMost(h - 1.2f)
        val winSill = 0.95f.coerceAtMost((h - winH - 0.25f).coerceAtLeast(0.4f))

        for (side in wallNames) {
            val isAlongX = side == "front" || side == "back"
            val span = if (isAlongX) w else d
            val sign = if (side == "front" || side == "right") 1f else -1f
            val baseX = if (isAlongX) 0f else sign * (w * 0.5f - t * 0.5f)
            val baseZ = if (isAlongX) sign * (d * 0.5f - t * 0.5f) else 0f
            val label = side.replaceFirstChar { it.uppercase() }

            fun placeWallSeg(suffix: String, alongOffset: Float, cy: Float, segLen: Float, segH: Float, thick: Float = t, mat: MaterialData = wallMat, shadow: Boolean = true) {
                if (segLen <= 0.02f || segH <= 0.02f) return
                val lx = if (isAlongX) alongOffset else baseX
                val lz = if (isAlongX) baseZ else alongOffset
                val sc = if (isAlongX) Vec3(segLen, segH, thick) else Vec3(thick, segH, segLen)
                addChildMesh(nodes, root.id, "${rp}_Wall_${label}$suffix", PrimitiveKind.CUBE, cube, Vec3(lx, cy, lz), Vec3.ZERO, sc, mat, shadow, onNodeCreated)
            }

            when {
                side == doorWall -> {
                    val sideLen = (span - doorW) * 0.5f
                    placeWallSeg("_L", -(doorW * 0.5f + sideLen * 0.5f), h * 0.5f, sideLen, h)
                    placeWallSeg("_R", doorW * 0.5f + sideLen * 0.5f, h * 0.5f, sideLen, h)
                    placeWallSeg("_Lintel", 0f, doorH + (h - doorH) * 0.5f, doorW, h - doorH)
                }
                side == windowWall -> {
                    val sideLen = (span - winW) * 0.5f
                    placeWallSeg("_L", -(winW * 0.5f + sideLen * 0.5f), h * 0.5f, sideLen, h)
                    placeWallSeg("_R", winW * 0.5f + sideLen * 0.5f, h * 0.5f, sideLen, h)
                    placeWallSeg("_Sill", 0f, winSill * 0.5f, winW, winSill)
                    val topH = (h - (winSill + winH)).coerceAtLeast(0.05f)
                    placeWallSeg("_Header", 0f, winSill + winH + topH * 0.5f, winW, topH)
                    placeWallSeg("_Glass", 0f, winSill + winH * 0.5f, winW, winH, thick = (t * 0.2f).coerceAtLeast(0.02f), mat = glassMat, shadow = false)
                }
                else -> {
                    placeWallSeg("", 0f, h * 0.5f, span, h)
                }
            }
        }
        commandLogs.add("ADD_ROOM_SHELL[$rp]: ${w}x${d}x${h}m door=$doorWall win=$windowWall (grouped)")
    }

    private fun handleAddFurnitureProp(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        commandLogs: MutableList<String>
    ) {
        val baseName = j.optString("name", "Prop").trim().ifBlank { "Prop" }
        val kind = j.optString("kind", "sofa").trim().lowercase()
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 0.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val rotY = j.optDouble("rot_y", 0.0).toFloat()
        val s = j.optDouble("scale", 1.0).toFloat().coerceIn(0.2f, 5.0f)
        val primary = parseHex(j.optString("color", "#475569"), 0xFF475569L)
        val accent = parseHex(j.optString("accent_color", "#94A3B8"), 0xFF94A3B8L)
        val rough = j.optDouble("roughness", 0.65).toFloat().coerceIn(0.05f, 1.0f)

        val root = createGroupRootNode(baseName, Vec3(px, py, pz), rotY, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val cyl = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
        val cone = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CONE)

        val matMain = MaterialData(name = "${rp}_Mat", baseColor = primary, metallic = 0.05f, roughness = rough)
        val matAcc = MaterialData(name = "${rp}_AccentMat", baseColor = accent, metallic = 0.12f, roughness = (rough * 0.85f).coerceIn(0.08f, 1f))
        val matLeg = MaterialData(name = "${rp}_LegMat", baseColor = 0xFF334155L, metallic = 0.55f, roughness = 0.35f)

        fun box(suffix: String, lx: Float, ly: Float, lz: Float, sx: Float, sy: Float, sz: Float, mat: MaterialData = matMain) {
            addChildMesh(nodes, root.id, "${rp}_$suffix", PrimitiveKind.CUBE, cube, Vec3(lx * s, ly * s, lz * s), Vec3.ZERO, Vec3(sx * s, sy * s, sz * s), mat, true, onNodeCreated)
        }

        when (kind) {
            "table" -> {
                box("Top", 0f, 0.74f, 0f, 1.8f, 0.08f, 1.0f, matMain)
                for ((tag, lx, lz) in listOf(Triple("LegFL", -0.78f, 0.38f), Triple("LegFR", 0.78f, 0.38f), Triple("LegBL", -0.78f, -0.38f), Triple("LegBR", 0.78f, -0.38f))) {
                    box(tag, lx, 0.35f, lz, 0.09f, 0.70f, 0.09f, matLeg)
                }
            }
            "chair" -> {
                box("Seat", 0f, 0.45f, 0f, 0.52f, 0.08f, 0.50f, matMain)
                box("Back", 0f, 0.76f, -0.22f, 0.52f, 0.58f, 0.07f, matAcc)
                for ((tag, lx, lz) in listOf(Triple("LegFL", -0.21f, 0.19f), Triple("LegFR", 0.21f, 0.19f), Triple("LegBL", -0.21f, -0.19f), Triple("LegBR", 0.21f, -0.19f))) {
                    box(tag, lx, 0.21f, lz, 0.06f, 0.42f, 0.06f, matLeg)
                }
            }
            "bed" -> {
                box("Frame", 0f, 0.18f, 0f, 1.7f, 0.36f, 2.1f, matLeg)
                box("Mattress", 0f, 0.44f, 0.03f, 1.6f, 0.24f, 1.98f, matMain)
                box("Headboard", 0f, 0.65f, -1.0f, 1.72f, 1.30f, 0.10f, matLeg)
                box("Pillow_L", -0.42f, 0.61f, -0.70f, 0.62f, 0.14f, 0.36f, matAcc)
                box("Pillow_R", 0.42f, 0.61f, -0.70f, 0.62f, 0.14f, 0.36f, matAcc)
            }
            "desk" -> {
                box("Top", 0f, 0.74f, 0f, 1.6f, 0.07f, 0.78f, matMain)
                box("Side_L", -0.74f, 0.36f, 0f, 0.08f, 0.72f, 0.72f, matLeg)
                box("Side_R", 0.74f, 0.36f, 0f, 0.08f, 0.72f, 0.72f, matLeg)
                box("MonitorStand", 0f, 0.87f, -0.22f, 0.16f, 0.20f, 0.12f, matLeg)
                box("Monitor", 0f, 1.12f, -0.20f, 0.72f, 0.42f, 0.05f, matAcc)
            }
            "bookshelf" -> {
                box("Side_L", -0.58f, 0.95f, 0f, 0.06f, 1.90f, 0.36f, matMain)
                box("Side_R", 0.58f, 0.95f, 0f, 0.06f, 1.90f, 0.36f, matMain)
                box("Back", 0f, 0.95f, -0.16f, 1.16f, 1.90f, 0.04f, matMain)
                for (i in 0..3) {
                    val sy = 0.12f + i * 0.48f
                    box("Shelf_$i", 0f, sy, 0f, 1.12f, 0.05f, 0.34f, matMain)
                    if (i < 3) {
                        box("Books_$i", (-0.2f + i * 0.18f), sy + 0.17f, 0.02f, 0.34f, 0.28f, 0.22f, matAcc)
                    }
                }
            }
            "lamp" -> {
                // Zero extra hardware point lights — pure emissive shade!
                addChildMesh(nodes, root.id, "${rp}_Base", PrimitiveKind.CYLINDER, cyl, Vec3(0f, 0.04f * s, 0f), Vec3.ZERO, Vec3(0.38f * s, 0.08f * s, 0.38f * s), matLeg, true, onNodeCreated)
                addChildMesh(nodes, root.id, "${rp}_Pole", PrimitiveKind.CYLINDER, cyl, Vec3(0f, 0.78f * s, 0f), Vec3.ZERO, Vec3(0.05f * s, 1.48f * s, 0.05f * s), matLeg, true, onNodeCreated)
                val shadeMat = MaterialData(name = "${rp}_ShadeMat", baseColor = accent, metallic = 0f, roughness = 0.3f, emissionStrength = 1.6f, emissionColor = accent)
                addChildMesh(nodes, root.id, "${rp}_Shade", PrimitiveKind.CONE, cone, Vec3(0f, 1.56f * s, 0f), Vec3.ZERO, Vec3(0.48f * s, 0.34f * s, 0.48f * s), shadeMat, false, onNodeCreated)
            }
            else -> { // sofa (default)
                box("Base", 0f, 0.20f, 0f, 2.1f, 0.24f, 0.88f, matMain)
                box("Backrest", 0f, 0.58f, -0.34f, 2.1f, 0.62f, 0.20f, matMain)
                box("Arm_L", -0.96f, 0.42f, 0.02f, 0.18f, 0.44f, 0.82f, matMain)
                box("Arm_R", 0.96f, 0.42f, 0.02f, 0.18f, 0.44f, 0.82f, matMain)
                box("Cushion_L", -0.44f, 0.37f, 0.06f, 0.82f, 0.14f, 0.70f, matAcc)
                box("Cushion_R", 0.44f, 0.37f, 0.06f, 0.82f, 0.14f, 0.70f, matAcc)
                for ((tag, lx, lz) in listOf(Triple("LegFL", -0.92f, 0.34f), Triple("LegFR", 0.92f, 0.34f), Triple("LegBL", -0.92f, -0.34f), Triple("LegBR", 0.92f, -0.34f))) {
                    box(tag, lx, 0.04f, lz, 0.08f, 0.08f, 0.08f, matLeg)
                }
            }
        }
        commandLogs.add("ADD_FURNITURE_PROP[$rp]: kind=$kind scale=$s (grouped)")
    }

    private fun handleAddVehicle(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        fps: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val baseName = j.optString("name", "Car").trim().ifBlank { "Car" }
        val kind = j.optString("kind", "sedan").trim().lowercase()
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 0.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val rotY = j.optDouble("rot_y", 0.0).toFloat()
        val s = j.optDouble("scale", 1.0).toFloat().coerceIn(0.25f, 5.0f)
        val bodyColor = parseHex(j.optString("color", "#DC2626"), 0xFFDC2626L)
        val glassColor = parseHex(j.optString("glass_color", "#1E293B"), 0xFF1E293BL)
        val wheelSpinFps = j.optDouble("wheel_spin_fps", 0.0).toFloat()

        val root = createGroupRootNode(baseName, Vec3(px, py, pz), rotY, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val cyl = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)

        data class VehicleSpec(
            val bodyW: Float, val bodyH: Float, val bodyL: Float,
            val cabW: Float, val cabH: Float, val cabL: Float,
            val cabZ: Float, val wheelR: Float
        )
        val spec = when (kind) {
            "suv" -> VehicleSpec(1.95f, 0.72f, 4.4f, 1.75f, 0.72f, 2.7f, -0.3f, 0.38f)
            "truck" -> VehicleSpec(2.1f, 0.75f, 5.4f, 1.88f, 0.85f, 1.7f, 1.0f, 0.42f)
            "van" -> VehicleSpec(2.0f, 0.82f, 4.8f, 1.92f, 0.96f, 3.9f, -0.15f, 0.36f)
            "sci_fi_rover" -> VehicleSpec(2.15f, 0.62f, 4.2f, 1.65f, 0.56f, 2.0f, 0.1f, 0.48f)
            else -> VehicleSpec(1.85f, 0.58f, 4.2f, 1.62f, 0.56f, 2.0f, -0.15f, 0.34f)
        }
        val (bodyW, bodyH, bodyL, cabW, cabH, cabL, cabZ, wheelR) = spec
        val bodyMat = MaterialData(name = "${rp}_BodyMat", baseColor = bodyColor, metallic = if (kind == "sci_fi_rover") 0.65f else 0.45f, roughness = 0.24f, clearcoat = 0.85f, clearcoatRoughness = 0.08f)
        val glassMat = MaterialData(name = "${rp}_GlassMat", baseColor = glassColor, metallic = 0.3f, roughness = 0.08f, clearcoat = 0.9f)
        val tireMat = MaterialData(name = "${rp}_TireMat", baseColor = 0xFF18181BL, metallic = 0.05f, roughness = 0.88f)
        val headLightMat = MaterialData(name = "${rp}_HeadlightMat", baseColor = 0xFFF8FAFCL, metallic = 0f, roughness = 0.2f, emissionStrength = 2.2f, emissionColor = 0xFFE0F2FEL)
        val tailLightMat = MaterialData(name = "${rp}_TaillightMat", baseColor = 0xFFEF4444L, metallic = 0f, roughness = 0.25f, emissionStrength = 1.8f, emissionColor = 0xFFEF4444L)

        val clearance = wheelR * 0.85f
        val bodyCY = clearance + bodyH * 0.5f
        addChildMesh(nodes, root.id, "${rp}_Chassis", PrimitiveKind.CUBE, cube, Vec3(0f, bodyCY * s, 0f), Vec3.ZERO, Vec3(bodyW * s, bodyH * s, bodyL * s), bodyMat, true, onNodeCreated)
        addChildMesh(nodes, root.id, "${rp}_Cabin", PrimitiveKind.CUBE, cube, Vec3(0f, (clearance + bodyH + cabH * 0.48f) * s, cabZ * s), Vec3.ZERO, Vec3(cabW * s, cabH * s, cabL * s), bodyMat, true, onNodeCreated)
        addChildMesh(nodes, root.id, "${rp}_Windshield", PrimitiveKind.CUBE, cube, Vec3(0f, (clearance + bodyH + cabH * 0.5f) * s, (cabZ + cabL * 0.5f + 0.02f) * s), Vec3(0f, 0f, 0f), Vec3(cabW * 0.88f * s, cabH * 0.68f * s, 0.06f * s), glassMat, false, onNodeCreated)
        addChildMesh(nodes, root.id, "${rp}_SideGlass", PrimitiveKind.CUBE, cube, Vec3(0f, (clearance + bodyH + cabH * 0.52f) * s, cabZ * s), Vec3.ZERO, Vec3((cabW + 0.04f) * s, cabH * 0.54f * s, cabL * 0.72f * s), glassMat, false, onNodeCreated)

        if (kind == "truck") {
            addChildMesh(nodes, root.id, "${rp}_CargoBed", PrimitiveKind.CUBE, cube, Vec3(0f, (clearance + bodyH + 0.45f) * s, -1.35f * s), Vec3.ZERO, Vec3(bodyW * 0.94f * s, 0.85f * s, 2.5f * s), MaterialData(name = "${rp}_CargoMat", baseColor = blendColor(bodyColor, 0xFF334155L, 0.45f), metallic = 0.25f, roughness = 0.65f), true, onNodeCreated)
        }

        // Headlights & Taillights (emissive only, 0 extra hardware point lights)
        for (side in listOf(-1f, 1f)) {
            val tag = if (side < 0f) "L" else "R"
            addChildMesh(nodes, root.id, "${rp}_Headlight_$tag", PrimitiveKind.CUBE, cube, Vec3(side * bodyW * 0.36f * s, bodyCY * s, (bodyL * 0.5f + 0.03f) * s), Vec3.ZERO, Vec3(0.32f * s, 0.14f * s, 0.06f * s), headLightMat, false, onNodeCreated)
            addChildMesh(nodes, root.id, "${rp}_Taillight_$tag", PrimitiveKind.CUBE, cube, Vec3(side * bodyW * 0.36f * s, bodyCY * s, -(bodyL * 0.5f + 0.03f) * s), Vec3.ZERO, Vec3(0.34f * s, 0.12f * s, 0.06f * s), tailLightMat, false, onNodeCreated)
        }

        // 4 Wheels grounded strictly at localY = 0 (center Y == wheelR * s, cylinder rotated 90 deg on Z)
        val wx = bodyW * 0.50f
        val wzFront = bodyL * 0.32f
        val wzRear = -bodyL * 0.32f
        val wheelCoords = listOf(
            "Wheel_FL" to Vec3(-wx * s, wheelR * s, wzFront * s),
            "Wheel_FR" to Vec3(wx * s, wheelR * s, wzFront * s),
            "Wheel_RL" to Vec3(-wx * s, wheelR * s, wzRear * s),
            "Wheel_RR" to Vec3(wx * s, wheelR * s, wzRear * s)
        )
        val safeFps = fps.coerceAtLeast(1)
        val endFrame = (safeFps * 2).coerceAtLeast(30)
        for ((wSuffix, wPos) in wheelCoords) {
            val wheelNode = addChildMesh(
                nodes, root.id, "${rp}_$wSuffix", PrimitiveKind.CYLINDER, cyl,
                wPos, Vec3(0f, 0f, 90f), Vec3(wheelR * 2f * s, 0.28f * s, wheelR * 2f * s),
                tireMat, true, onNodeCreated
            )
            if (wheelSpinFps != 0f) {
                val turnsDeg = wheelSpinFps * 360f * (endFrame.toFloat() / safeFps.toFloat())
                upsertVec3Keyframe(wheelNode.id, 0, KeyframeProperty.ROTATION, Vec3(0f, 0f, 90f), InterpolationType.LINEAR)
                upsertVec3Keyframe(wheelNode.id, endFrame, KeyframeProperty.ROTATION, Vec3(turnsDeg, 0f, 90f), InterpolationType.LINEAR)
            }
        }
        if (wheelSpinFps != 0f) onUpdateTotalFrames(endFrame)
        commandLogs.add("ADD_VEHICLE[$rp]: kind=$kind scale=$s wheelSpin=$wheelSpinFps (grouped)")
    }

    private fun handleChoreographCharacter(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onUpdateTotalFrames: (Int) -> Unit,
        findNodeIndex: (String) -> Int,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val targetName = j.optString("name", "").trim()
        val idx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else nodes.indexOfFirst { it.skeleton != null || it.nodeType == NodeType.MESH }
        if (idx < 0) throw IllegalArgumentException("choreograph_character: target node '$targetName' not found.")
        val node = nodes[idx]
        val action = j.optString("action", "walk").trim().lowercase()
        val pointsRaw = j.optString("points", "").trim()
        val startFrame = j.optInt("start_frame", 0).coerceAtLeast(0)
        val endFrame = j.optInt("end_frame", 60).coerceAtLeast(startFrame + 6)
        val speed = j.optDouble("speed", 1.0).toFloat().coerceIn(0.2f, 4.0f)
        val loop = j.optBoolean("loop", false)

        val waypoints = mutableListOf<Vec3>()
        if (pointsRaw.isNotEmpty()) {
            for (seg in pointsRaw.split(';')) {
                val parts = seg.split(',').mapNotNull { it.trim().toFloatOrNull() }
                if (parts.size >= 3) waypoints.add(Vec3(parts[0], parts[1], parts[2]))
            }
        }
        if (waypoints.isEmpty()) waypoints.add(node.transform.position)

        val duration = (endFrame - startFrame).coerceAtLeast(6)
        val interp = if (action == "walk" || action == "run") InterpolationType.LINEAR else InterpolationType.EASE_IN_OUT
        val bobAmp = when (action) {
            "run" -> 0.14f
            "walk" -> 0.06f
            "jump" -> 0.85f
            "idle" -> 0.025f
            "sit" -> -0.35f
            else -> 0.03f
        }
        val basePos = waypoints.first()
        val steps = if (waypoints.size >= 2) waypoints.size - 1 else 4
        if (waypoints.size >= 2) {
            for (i in 0..steps) {
                val t = i.toFloat() / steps.toFloat()
                val frame = startFrame + (duration * t).roundToInt()
                val p = waypoints[i.coerceAtMost(waypoints.lastIndex)]
                val nextP = waypoints[(i + 1).coerceAtMost(waypoints.lastIndex)]
                val prevP = waypoints[(i - 1).coerceAtLeast(0)]
                val dir = if (i < waypoints.lastIndex) nextP - p else p - prevP
                val yaw = if (dir.x * dir.x + dir.z * dir.z > 0.0001f) {
                    (atan2(dir.x.toDouble(), dir.z.toDouble()) * 180.0 / PI).toFloat()
                } else node.transform.rotation.y
                val yOff = if (action == "jump") sin(t * PI).toFloat() * bobAmp else 0f
                upsertVec3Keyframe(node.id, frame, KeyframeProperty.POSITION, Vec3(p.x, p.y + yOff, p.z), interp)
                upsertVec3Keyframe(node.id, frame, KeyframeProperty.ROTATION, Vec3(0f, yaw, 0f), InterpolationType.EASE_IN_OUT)
            }
            // Add subtle vertical stride bob at segment midpoints for walk/run
            if (action == "walk" || action == "run") {
                val strideCount = ((duration / 12f) * speed).roundToInt().coerceIn(2, 16)
                for (sIdx in 1 until strideCount) {
                    val f = startFrame + (duration * sIdx / strideCount)
                    val u = sIdx.toFloat() / strideCount.toFloat()
                    val segF = u * (waypoints.size - 1)
                    val segI = segF.toInt().coerceIn(0, waypoints.size - 2)
                    val localT = segF - segI
                    val a = waypoints[segI]
                    val b = waypoints[segI + 1]
                    val mx = a.x + (b.x - a.x) * localT
                    val my = a.y + (b.y - a.y) * localT + if (sIdx % 2 == 1) bobAmp else 0f
                    val mz = a.z + (b.z - a.z) * localT
                    upsertVec3Keyframe(node.id, f, KeyframeProperty.POSITION, Vec3(mx, my, mz), InterpolationType.EASE_IN_OUT)
                }
            }
            nodes[idx] = node.copy(transform = node.transform.copy(position = basePos))
        } else {
            val baseRot = node.transform.rotation
            val cycles = (2f * speed).roundToInt().coerceIn(1, 8)
            for (i in 0..cycles * 2) {
                val t = i.toFloat() / (cycles * 2f)
                val f = startFrame + (duration * t).roundToInt()
                val wave = sin(t * cycles * 2.0 * PI).toFloat()
                val posY = when (action) {
                    "jump" -> basePos.y + kotlin.math.abs(wave) * bobAmp
                    "sit" -> basePos.y + bobAmp
                    else -> basePos.y + wave * bobAmp
                }
                val rotZ = if (action == "wave") wave * 12f else baseRot.z
                val rotX = if (action == "walk" || action == "run") wave * 4f else baseRot.x
                upsertVec3Keyframe(node.id, f, KeyframeProperty.POSITION, Vec3(basePos.x, posY, basePos.z), InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(node.id, f, KeyframeProperty.ROTATION, Vec3(rotX, baseRot.y, rotZ), InterpolationType.EASE_IN_OUT)
            }
        }
        if (loop) {
            upsertVec3Keyframe(node.id, endFrame, KeyframeProperty.POSITION, basePos, InterpolationType.EASE_IN_OUT)
        }
        onUpdateTotalFrames(endFrame)
        commandLogs.add("CHOREOGRAPH_CHARACTER[${node.name}]: action=$action waypoints=${waypoints.size} frames=$startFrame..$endFrame loop=$loop")
    }

    private fun handleApplyPaletteTheme(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        commandLogs: MutableList<String>
    ) {
        val theme = j.optString("theme", "cyberpunk").trim().lowercase()
        val prefixFilter = j.optString("prefix_filter", "").trim()
        val strength = j.optDouble("strength", 1.0).toFloat().coerceIn(0f, 1f)

        data class Palette(val colors: List<Long>, val roughnessBias: Float, val emissiveAccent: Long?)
        val palette = when (theme) {
            "ghibli_warm" -> Palette(listOf(0xFFF6D6ADL, 0xFF7CB342L, 0xFF5D8AA8L, 0xFFC27B58L), 0.12f, null)
            "noir" -> Palette(listOf(0xFF1E293BL, 0xFF475569L, 0xFF94A3B8L, 0xFFE2E8F0L), -0.05f, null)
            "desert_dusk" -> Palette(listOf(0xFFD97706L, 0xFF9A3412L, 0xFFFB923CL, 0xFF451A03L), 0.1f, 0xFFF59E0BL)
            "arctic" -> Palette(listOf(0xFFE0F2FEL, 0xFF7DD3FCL, 0xFF38BDF8L, 0xFF1E3A5FL), -0.15f, 0xFF7DD3FCL)
            "pastel_studio" -> Palette(listOf(0xFFFBCFE8L, 0xFFDDD6FEL, 0xFFBFDBFEL, 0xFFBBF7D0L), 0.08f, null)
            "forest_moss" -> Palette(listOf(0xFF14532DL, 0xFF166534L, 0xFF4D7C0FL, 0xFF78350FL), 0.15f, null)
            else -> Palette(listOf(0xFF0F172AL, 0xFF06B6D4L, 0xFFA855F7L, 0xFFEC4899L), -0.12f, 0xFF22D3EEL) // cyberpunk
        }
        var updated = 0
        for (i in nodes.indices) {
            val n = nodes[i]
            if (n.nodeType != NodeType.MESH || n.mesh == null) continue
            if (prefixFilter.isNotEmpty() && !n.name.startsWith(prefixFilter, ignoreCase = true)) continue
            val targetColor = palette.colors[(i and 0x7FFFFFFF) % palette.colors.size]
            val newBase = blendColor(n.material.baseColor, targetColor, strength)
            val newRough = (n.material.roughness + palette.roughnessBias * strength).coerceIn(0.05f, 1.0f)
            val newEmStr = if (palette.emissiveAccent != null && n.material.emissionStrength > 0f) {
                n.material.emissionStrength
            } else n.material.emissionStrength
            val newEmCol = if (palette.emissiveAccent != null && n.material.emissionStrength > 0f) {
                blendColor(n.material.emissionColor, palette.emissiveAccent, strength)
            } else n.material.emissionColor
            nodes[i] = n.copy(
                material = n.material.copy(
                    baseColor = newBase,
                    roughness = newRough,
                    emissionStrength = newEmStr,
                    emissionColor = newEmCol
                )
            )
            updated++
        }
        commandLogs.add("APPLY_PALETTE_THEME[$theme]: updated=$updated filter='${prefixFilter.ifEmpty { "ALL" }}' strength=$strength")
    }

    private fun handleAddNatureCluster(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Nature").trim().ifBlank { "Nature" }
        val kind = j.optString("kind", "pine").trim().lowercase()
        val count = j.optInt("count", 5).coerceIn(1, 24)
        val cx = j.optDouble("cx", 0.0).toFloat()
        val cy = j.optDouble("cy", 0.0).toFloat()
        val cz = j.optDouble("cz", 0.0).toFloat()
        val radius = j.optDouble("radius", 4.0).toFloat().coerceIn(0.5f, 60f)
        val minS = j.optDouble("min_scale", 0.7).toFloat().coerceIn(0.2f, 4f)
        val maxS = j.optDouble("max_scale", 1.3).toFloat().coerceIn(minS, 5f)
        val rng = Random(j.optInt("seed", 42))
        val leafHex = parseHex(j.optString("color", "#2F6F4E"), 0xFF2F6F4EL)

        val root = createGroupRootNode(prefix, Vec3(cx, cy, cz), 0f, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val taperedTrunk = PrimitiveMeshFactory.createCylinder(0.32f, 0.52f, 1.4f, 14)
        val rootCollar = PrimitiveMeshFactory.createCylinder(0.45f, 0.72f, 0.35f, 12)
        val cone = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CONE)
        val sphere = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.SPHERE)
        val trunkMat = MaterialData(name = "${rp}_TrunkMat", baseColor = 0xFF6B4423L, metallic = 0f, roughness = 0.9f)
        val leafMatDark = MaterialData(name = "${rp}_LeafShadeMat", baseColor = blendColor(leafHex, 0xFF143314L, 0.32f), metallic = 0f, roughness = 0.80f)
        val leafMat = MaterialData(name = "${rp}_LeafMat", baseColor = leafHex, metallic = 0f, roughness = 0.78f)
        val leafMatSun = MaterialData(name = "${rp}_LeafSunMat", baseColor = blendColor(leafHex, 0xFFA3E635L, 0.28f), metallic = 0f, roughness = 0.74f)
        val rockMat = MaterialData(name = "${rp}_RockMat", baseColor = blendColor(leafHex, 0xFF64748BL, 0.75f), metallic = 0.04f, roughness = 0.88f)

        for (i in 0 until count) {
            val angle = (i.toDouble() / count.toDouble()) * 2.0 * PI + (rng.nextDouble() - 0.5) * 0.6
            val dist = if (count == 1) 0f else radius * kotlin.math.sqrt(rng.nextFloat()).coerceIn(0.15f, 1.0f)
            val lx = (cos(angle) * dist).toFloat()
            val lz = (sin(angle) * dist).toFloat()
            val sc = minS + rng.nextFloat() * (maxS - minS)
            val rotY = rng.nextFloat() * 360f

            when (kind) {
                "oak" -> {
                    addChildMesh(nodes, root.id, "${rp}_TrunkRoot_$i", PrimitiveKind.CYLINDER, rootCollar, Vec3(lx, 0.14f * sc, lz), Vec3(0f, rotY, 0f), Vec3(0.46f * sc, 0.85f * sc, 0.46f * sc), trunkMat, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_Trunk_$i", PrimitiveKind.CYLINDER, taperedTrunk, Vec3(lx, 0.90f * sc, lz), Vec3(0f, rotY, 0f), Vec3(0.34f * sc, 1.32f * sc, 0.34f * sc), trunkMat, true, onNodeCreated)
                    // 5-cluster layered Ghibli tonal canopy
                    addChildMesh(nodes, root.id, "${rp}_CanopyBaseA_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx - 0.56f * sc, 1.82f * sc, lz - 0.22f * sc), Vec3.ZERO, Vec3(1.12f * sc, 0.94f * sc, 1.12f * sc), leafMatDark, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_CanopyBaseB_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx + 0.54f * sc, 1.86f * sc, lz - 0.24f * sc), Vec3.ZERO, Vec3(1.06f * sc, 0.92f * sc, 1.06f * sc), leafMatDark, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_CanopyCore_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx, 2.15f * sc, lz), Vec3.ZERO, Vec3(1.48f * sc, 1.24f * sc, 1.48f * sc), leafMat, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_CanopyMid_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx + 0.48f * sc, 2.12f * sc, lz + 0.34f * sc), Vec3.ZERO, Vec3(1.04f * sc, 0.90f * sc, 1.04f * sc), leafMatSun, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_CanopyTop_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx - 0.14f * sc, 2.62f * sc, lz + 0.14f * sc), Vec3.ZERO, Vec3(0.96f * sc, 0.86f * sc, 0.96f * sc), leafMatSun, true, onNodeCreated)
                }
                "palm" -> {
                    addChildMesh(nodes, root.id, "${rp}_TrunkRoot_$i", PrimitiveKind.CYLINDER, rootCollar, Vec3(lx, 0.12f * sc, lz), Vec3(0f, rotY, 0f), Vec3(0.36f * sc, 0.8f * sc, 0.36f * sc), trunkMat, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_Trunk_$i", PrimitiveKind.CYLINDER, taperedTrunk, Vec3(lx, 1.4f * sc, lz), Vec3(6f, rotY, 0f), Vec3(0.24f * sc, 2.0f * sc, 0.24f * sc), trunkMat, true, onNodeCreated)
                    for (f in 0 until 5) {
                        val fa = (f * 72f) + rotY
                        val fr = fa * PI / 180.0
                        addChildMesh(nodes, root.id, "${rp}_Frond_${i}_$f", PrimitiveKind.CONE, cone, Vec3(lx + (sin(fr) * 0.7f * sc).toFloat(), 2.65f * sc, lz + (cos(fr) * 0.7f * sc).toFloat()), Vec3(68f, fa, 0f), Vec3(0.36f * sc, 1.5f * sc, 0.16f * sc), if (f % 2 == 0) leafMat else leafMatSun, true, onNodeCreated)
                    }
                }
                "boulder_pile" -> {
                    val ry = 0.28f * sc
                    addChildMesh(nodes, root.id, "${rp}_RockA_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx, ry, lz), Vec3(rng.nextFloat() * 30f, rotY, 0f), Vec3(0.9f * sc, 0.56f * sc, 0.75f * sc), rockMat, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_RockB_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx + 0.42f * sc, 0.18f * sc, lz + 0.2f * sc), Vec3(0f, rotY + 45f, 0f), Vec3(0.55f * sc, 0.36f * sc, 0.48f * sc), rockMat, true, onNodeCreated)
                }
                "bush_clump" -> {
                    addChildMesh(nodes, root.id, "${rp}_BushBase_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx, 0.36f * sc, lz), Vec3.ZERO, Vec3(1.1f * sc, 0.76f * sc, 1.0f * sc), leafMatDark, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_BushCrownA_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx - 0.35f * sc, 0.32f * sc, lz + 0.22f * sc), Vec3.ZERO, Vec3(0.76f * sc, 0.58f * sc, 0.72f * sc), leafMat, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_BushCrownB_$i", PrimitiveKind.SPHERE, sphere, Vec3(lx + 0.28f * sc, 0.44f * sc, lz - 0.16f * sc), Vec3.ZERO, Vec3(0.68f * sc, 0.54f * sc, 0.64f * sc), leafMatSun, true, onNodeCreated)
                }
                "grass", "meadow", "grass_tuft" -> {
                    // Fanned multi-blade grass tuft (5 angled tapered blades per tuft for automatic wind sway)
                    for (b in 0 until 5) {
                        val ba = b * 72f + rotY
                        val br = ba * PI / 180.0
                        val tilt = 16f + (b % 3) * 7f
                        val bh = (0.44f + (b % 2) * 0.14f) * sc
                        val bladeMat = if (b % 2 == 0) leafMat else leafMatSun
                        addChildMesh(
                            nodes, root.id, "${rp}_GrassBlade_${i}_$b", PrimitiveKind.CONE, cone,
                            Vec3(lx + (sin(br) * 0.08f * sc).toFloat(), bh * 0.42f, lz + (cos(br) * 0.08f * sc).toFloat()),
                            Vec3(tilt, ba, 0f),
                            Vec3(0.085f * sc, bh, 0.045f * sc),
                            bladeMat, true, onNodeCreated
                        )
                    }
                }
                else -> { // pine (root-flared tapered trunk + 3 stacked tonal boughs)
                    addChildMesh(nodes, root.id, "${rp}_TrunkRoot_$i", PrimitiveKind.CYLINDER, rootCollar, Vec3(lx, 0.12f * sc, lz), Vec3(0f, rotY, 0f), Vec3(0.36f * sc, 0.8f * sc, 0.36f * sc), trunkMat, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_Trunk_$i", PrimitiveKind.CYLINDER, taperedTrunk, Vec3(lx, 0.68f * sc, lz), Vec3(0f, rotY, 0f), Vec3(0.24f * sc, 1.0f * sc, 0.24f * sc), trunkMat, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_Bough0_$i", PrimitiveKind.CONE, cone, Vec3(lx, 1.42f * sc, lz), Vec3(0f, rotY, 0f), Vec3(1.68f * sc, 1.25f * sc, 1.68f * sc), leafMatDark, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_Bough1_$i", PrimitiveKind.CONE, cone, Vec3(lx, 2.18f * sc, lz), Vec3(0f, rotY + 22f, 0f), Vec3(1.28f * sc, 1.15f * sc, 1.28f * sc), leafMat, true, onNodeCreated)
                    addChildMesh(nodes, root.id, "${rp}_Bough2_$i", PrimitiveKind.CONE, cone, Vec3(lx, 2.86f * sc, lz), Vec3(0f, rotY + 44f, 0f), Vec3(0.86f * sc, 0.96f * sc, 0.86f * sc), leafMatSun, true, onNodeCreated)
                }
            }
        }
        commandLogs.add("ADD_NATURE_CLUSTER[$rp]: kind=$kind count=$count radius=$radius (grouped)")
    }
}
