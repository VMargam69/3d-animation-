package com.example.engine.scripting

import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.RealismPassConfig
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneNode
import com.example.engine.mesh.ManifoldBoolMode
import com.example.engine.mesh.NativeMeshUvProBridge
import com.example.engine.model.Transform3D
import com.example.engine.model.UvPackStats
import com.example.engine.model.Vec3
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Phase 5 modular recipe handlers: 9 ultra-high-leverage token-efficiency & pro animation
 * helpers (`261 -> 270 dpy`). Reuses [Phase4WorldAndCharacterRecipes.createGroupRootNode]
 * so multi-part builders stay cleanly Auto-Parented (`parentId = root.id`) and
 * `DraftRigScriptEngine.kt` stays lean below JVM 64 KB method bytecode limits.
 *
 * 100% offline-first, zero storage permissions, zero trademarks.
 */
object Phase5TokenEfficiencyAndProRecipes {

    fun handle(
        op: String,
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        cameraCuts: MutableList<CameraCutMarker>,
        fps: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        onNodeCreated: () -> Unit,
        findNodeIndex: (String) -> Int,
        uniqueName: (String) -> String,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        delegateOp: (String, JSONObject) -> Unit,
        commandLogs: MutableList<String>
    ): Boolean {
        when (op) {
            "spawn_preset_scene" -> handleSpawnPresetScene(j, nodes, fps, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, delegateOp, commandLogs)
            "add_camera_shake_rig" -> handleAddCameraShakeRig(j, nodes, onUpdateTotalFrames, findNodeIndex, upsertVec3Keyframe, commandLogs)
            "animate_exploded_view" -> handleAnimateExplodedView(j, nodes, onUpdateTotalFrames, findNodeIndex, upsertVec3Keyframe, commandLogs)
            "add_data_chart_3d" -> handleAddDataChart3d(j, nodes, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
            "animate_beat_sync" -> handleAnimateBeatSync(j, nodes, fps, onUpdateTotalFrames, upsertVec3Keyframe, commandLogs)
            "add_flock_formation" -> handleAddFlockFormation(j, nodes, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
            "add_gear_mechanism" -> handleAddGearMechanism(j, nodes, fps, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
            "add_neon_sign" -> handleAddNeonSign(j, nodes, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
            "add_dialogue_cameras" -> handleAddDialogueCameras(j, nodes, cameraCuts, fps, onUpdateTotalFrames, findNodeIndex, uniqueName, onNodeCreated, commandLogs)
            else -> return false
        }
        return true
    }

    // -------------------------------------------------------------------------
    // 1. dpy.spawn_preset_scene(preset, seed, seconds, fps)
    // -------------------------------------------------------------------------
    private fun handleSpawnPresetScene(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        currentFps: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        delegateOp: (String, JSONObject) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val preset = j.optString("preset", "cyberpunk_street").trim().lowercase()
        val seed = j.optInt("seed", 42)
        val seconds = j.optDouble("seconds", 6.0).coerceIn(1.0, 300.0)
        val fps = j.optInt("fps", currentFps).coerceIn(12, 60)
        val totalFrames = (seconds * fps).roundToInt().coerceAtLeast(fps)
        onUpdateTotalFrames(totalFrames)

        when (preset) {
            "cozy_room" -> {
                delegateOp("setup_stage", JSONObject().put("sky", "GOLDEN_HOUR").put("seconds", seconds).put("fps", fps).put("bloom", 0.0).put("vignette", 0.16).put("clear", true))
                delegateOp("add_room_shell", JSONObject().put("prefix", "CozyRoom").put("width", 7.0).put("depth", 6.0).put("height", 3.2).put("door_wall", "front").put("window_wall", "right").put("wall_color", "#EAE0D5").put("floor_color", "#7F5539"))
                delegateOp("add_furniture_prop", JSONObject().put("name", "Sofa").put("kind", "sofa").put("px", -1.2).put("py", 0.0).put("pz", -0.8).put("color", "#4A5568").put("accent_color", "#D97706"))
                delegateOp("add_furniture_prop", JSONObject().put("name", "CoffeeTable").put("kind", "table").put("px", -1.2).put("py", 0.0).put("pz", 1.0).put("scale", 0.75).put("color", "#9C6644"))
                delegateOp("add_furniture_prop", JSONObject().put("name", "ReadingLamp").put("kind", "lamp").put("px", 1.5).put("py", 0.0).put("pz", -1.4).put("color", "#B45309").put("accent_color", "#FDE68A"))
                delegateOp("add_furniture_prop", JSONObject().put("name", "Shelf").put("kind", "bookshelf").put("px", 2.4).put("py", 0.0).put("pz", -2.2).put("rot_y", -90.0))
                delegateOp("add_lighting_rig", JSONObject().put("preset", "SUNSET_WARM").put("target", "Sofa").put("radius", 5.0).put("height", 2.6))
                delegateOp("add_camera_move", JSONObject().put("name", "Room_Reveal").put("sx", 2.6).put("sy", 1.7).put("sz", 4.6).put("ex", -0.6).put("ey", 1.5).put("ez", 2.9).put("target", "Sofa").put("start_frame", 0).put("end_frame", totalFrames).put("fov", 46.0).put("easing", "EASE_IN_OUT").put("make_active", true))
            }
            "product_ad" -> {
                delegateOp("setup_stage", JSONObject().put("sky", "STUDIO_DARK_GRID").put("seconds", seconds).put("fps", fps).put("bloom", 0.0).put("vignette", 0.2).put("clear", true))
                delegateOp("add_loft_profile", JSONObject().put("name", "Hero_Bottle").put("profile", "0.48,0;0.54,0.6;0.50,1.25;0.24,1.65;0.26,2.0").put("px", 0.0).put("py", 0.35).put("pz", 0.0).put("segments", 24).put("color", "#38BDF8").put("roughness", 0.14))
                delegateOp("add_product_studio", JSONObject().put("prefix", "AdStudio").put("target", "Hero_Bottle").put("backdrop_color", "#0F172A").put("pedestal_color", "#1E293B").put("preset", "PRODUCT_SOFT").put("frame_hero", true))
                delegateOp("add_title_card_3d", JSONObject().put("prefix", "AdTitle").put("text", "AURA").put("px", 0.0).put("py", 3.1).put("pz", -2.2).put("animate_in", true).put("start_frame", 0).put("end_frame", (fps * 1.2).roundToInt()))
                delegateOp("setup_turntable", JSONObject().put("name", "Ad_Orbit").put("target", "Hero_Bottle").put("radius", 5.2).put("height", 1.9).put("start_frame", 0).put("end_frame", totalFrames).put("sweep_deg", 180.0).put("fov", 40.0).put("make_active", true))
            }
            "sunset_island" -> {
                delegateOp("setup_stage", JSONObject().put("sky", "GOLDEN_HOUR").put("seconds", seconds).put("fps", fps).put("fog_density", 0.012).put("fog_height", 8.0).put("bloom", 0.0).put("vignette", 0.15).put("clear", true))
                delegateOp("add_grid_surface", JSONObject().put("name", "Ocean_Wave").put("kind", "ripple").put("width", 36.0).put("depth", 36.0).put("amplitude", 0.35).put("freq", 1.6).put("nx", 22).put("nz", 22).put("px", 0.0).put("py", -0.15).put("pz", 0.0).put("color", "#0284C7").put("roughness", 0.18).put("seed", seed))
                delegateOp("add_grid_surface", JSONObject().put("name", "Island_Mound").put("kind", "dome").put("width", 14.0).put("depth", 14.0).put("amplitude", 1.4).put("nx", 18).put("nz", 18).put("px", 0.0).put("py", 0.0).put("pz", 0.0).put("color", "#D6B27E").put("roughness", 0.88).put("seed", seed))
                delegateOp("add_nature_cluster", JSONObject().put("prefix", "Palms").put("kind", "palm").put("count", 5).put("cx", 0.0).put("cy", 0.6).put("cz", -1.0).put("radius", 3.6).put("seed", seed))
                delegateOp("add_nature_cluster", JSONObject().put("prefix", "Rocks").put("kind", "boulder_pile").put("count", 4).put("cx", -2.5).put("cy", 0.25).put("cz", 1.2).put("radius", 2.0).put("seed", seed + 7))
                delegateOp("add_lighting_rig", JSONObject().put("preset", "SUNSET_WARM").put("target", "Island_Mound").put("radius", 9.0).put("height", 5.0))
                handleAddFlockFormation(JSONObject().put("prefix", "Gulls").put("kind", "birds").put("formation", "v_wedge").put("count", 7).put("points", "-8,5,-4;0,6,-2;10,5.5,1").put("start_frame", 0).put("end_frame", totalFrames).put("color", "#F8FAFC"), nodes, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
                delegateOp("setup_turntable", JSONObject().put("name", "Island_Cam").put("target", "Island_Mound").put("radius", 14.0).put("height", 4.5).put("start_frame", 0).put("end_frame", totalFrames).put("sweep_deg", 120.0).put("fov", 46.0).put("make_active", true))
            }
            "sci_fi_hangar" -> {
                delegateOp("setup_stage", JSONObject().put("sky", "NIGHT_MOON").put("seconds", seconds).put("fps", fps).put("bloom", 0.0).put("vignette", 0.22).put("clear", true))
                delegateOp("add_room_shell", JSONObject().put("prefix", "Hangar").put("width", 14.0).put("depth", 16.0).put("height", 6.0).put("door_wall", "front").put("window_wall", "none").put("wall_color", "#1E293B").put("floor_color", "#0F172A"))
                delegateOp("add_vehicle", JSONObject().put("name", "Rover").put("kind", "sci_fi_rover").put("px", 0.0).put("py", 0.0).put("pz", -1.5).put("scale", 1.15).put("color", "#334155").put("glass_color", "#38BDF8"))
                delegateOp("add_vfx_setpiece", JSONObject().put("prefix", "WarpGate").put("kind", "portal_ring").put("px", 0.0).put("py", 0.0).put("pz", -5.5).put("scale", 1.35).put("color", "#38BDF8").put("secondary_color", "#A855F7").put("start_frame", 0).put("end_frame", totalFrames))
                handleAddNeonSign(JSONObject().put("prefix", "BaySign").put("style", "cyber_arch").put("px", 0.0).put("py", 3.9).put("pz", -7.4).put("width", 5.5).put("height", 1.4).put("color", "#38BDF8").put("accent_color", "#F43F5E").put("flicker", true).put("start_frame", 0).put("end_frame", totalFrames), nodes, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
                delegateOp("add_lighting_rig", JSONObject().put("preset", "NEON_CYBER").put("target", "Rover").put("radius", 6.0).put("height", 4.0))
                delegateOp("add_storyboard_shots", JSONObject().put("target", "Rover").put("shots", "wide,hero_push,low_angle").put("seconds_per_shot", (seconds / 3.0).coerceAtLeast(1.0)).put("radius", 7.0).put("height", 2.1).put("fov", 44.0).put("tracking_mode", "STATIC"))
            }
            else -> { // cyberpunk_street
                delegateOp("setup_stage", JSONObject().put("sky", "NIGHT_MOON").put("seconds", seconds).put("fps", fps).put("fog_density", 0.014).put("fog_height", 7.0).put("fog_color", "#0A1024").put("bloom", 0.0).put("vignette", 0.22).put("clear", true))
                delegateOp("add_street_segment", JSONObject().put("prefix", "CyberAve").put("px", 0.0).put("py", 0.0).put("pz", 0.0).put("length", 30.0).put("road_width", 6.4).put("sidewalk_width", 2.0).put("lamp_count", 4).put("wet_roughness", 0.20).put("grouped", true))
                delegateOp("add_building_block", JSONObject().put("prefix", "TowerL").put("px", -8.5).put("py", 0.0).put("pz", -5.0).put("width", 6.5).put("depth", 6.0).put("floors", 5).put("style", "cyber").put("roof", "spire").put("seed", seed).put("grouped", true))
                delegateOp("add_building_block", JSONObject().put("prefix", "TowerR").put("px", 8.5).put("py", 0.0).put("pz", -4.0).put("width", 6.5).put("depth", 6.0).put("floors", 4).put("style", "cyber").put("roof", "flat").put("seed", seed + 13).put("grouped", true))
                delegateOp("add_vehicle", JSONObject().put("name", "NeonCar").put("kind", "sedan").put("px", 0.0).put("py", 0.0).put("pz", 6.0).put("rot_y", 180.0).put("color", "#E11D48").put("wheel_spin_fps", 3.0))
                handleAddNeonSign(JSONObject().put("prefix", "DistrictSign").put("style", "frame_bar").put("px", -4.8).put("py", 4.2).put("pz", -3.0).put("rot_y", 25.0).put("color", "#F43F5E").put("accent_color", "#38BDF8").put("flicker", true).put("start_frame", 0).put("end_frame", totalFrames), nodes, onUpdateTotalFrames, uniqueName, onNodeCreated, upsertVec3Keyframe, commandLogs)
                delegateOp("add_lighting_rig", JSONObject().put("preset", "NEON_CYBER").put("target", "NeonCar").put("radius", 7.0).put("height", 4.5))
                delegateOp("add_camera_move", JSONObject().put("name", "Cyber_HeroCam").put("sx", 4.5).put("sy", 2.1).put("sz", 11.5).put("ex", -2.2).put("ey", 1.7).put("ez", 6.8).put("target", "NeonCar").put("start_frame", 0).put("end_frame", totalFrames).put("fov", 44.0).put("easing", "EASE_IN_OUT").put("make_active", true))
            }
        }
        commandLogs.add("SPAWN_PRESET_SCENE[$preset]: seed=$seed duration=${seconds}s fps=$fps")
    }

    // -------------------------------------------------------------------------
    // 2. dpy.add_camera_shake_rig(...)
    // -------------------------------------------------------------------------
    private fun handleAddCameraShakeRig(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onUpdateTotalFrames: (Int) -> Unit,
        findNodeIndex: (String) -> Int,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val reqName = j.optString("camera", "").trim()
        val camIdx = when {
            reqName.isNotEmpty() -> findNodeIndex(reqName)
            else -> nodes.indexOfFirst { it.nodeType == NodeType.CAMERA && (it.camera?.isActive == true) }
                .takeIf { it >= 0 } ?: nodes.indexOfFirst { it.nodeType == NodeType.CAMERA }
        }
        if (camIdx < 0) {
            commandLogs.add("ADD_CAMERA_SHAKE_RIG: warning - camera '${reqName.ifBlank { "active" }}' not found.")
            return
        }
        val cam = nodes[camIdx]
        val preset = j.optString("preset", "handheld").trim().lowercase()
        val intensity = j.optDouble("intensity", 0.5).toFloat().coerceIn(0.0f, 3.0f)
        val speed = j.optDouble("speed", 1.0).toFloat().coerceIn(0.1f, 5.0f)
        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
        val endFrame = j.optInt("end_frame", 90).coerceIn(startFrame + 2, 18_000)
        val blendIn = j.optInt("blend_in", 8).coerceIn(0, (endFrame - startFrame) / 2)
        val blendOut = j.optInt("blend_out", 8).coerceIn(0, (endFrame - startFrame) / 2)
        onUpdateTotalFrames(endFrame)

        // (posAmp, rotAmpDeg, lowFreq, highFreq)
        val (posAmp, rotAmp, fLow, fHigh) = when (preset) {
            "vehicle" -> floatArrayOf(0.06f, 1.3f, 0.22f, 0.95f)
            "impact" -> floatArrayOf(0.24f, 4.2f, 0.45f, 1.85f)
            "earthquake" -> floatArrayOf(0.28f, 3.5f, 0.30f, 1.40f)
            "idle_breathing" -> floatArrayOf(0.03f, 0.6f, 0.08f, 0.24f)
            else -> floatArrayOf(0.08f, 1.6f, 0.16f, 0.62f) // handheld
        }

        fun smooth01(x: Float): Float {
            val t = x.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        val basePos = cam.transform.position
        val baseRot = cam.transform.rotation
        val span = (endFrame - startFrame).coerceAtLeast(1)
        val step = max(1, span / 32)
        var f = startFrame
        var samples = 0
        while (true) {
            val dt = (f - startFrame).toFloat() * speed
            val envIn = if (blendIn > 0) smooth01((f - startFrame).toFloat() / blendIn.toFloat()) else 1f
            val envOut = if (blendOut > 0) smooth01((endFrame - f).toFloat() / blendOut.toFloat()) else 1f
            val decay = if (preset == "impact") {
                val u = (f - startFrame).toFloat() / span.toFloat()
                (1f - u * 0.85f).coerceIn(0.15f, 1f)
            } else 1f
            val env = envIn * envOut * decay * intensity

            // Dual-frequency organic sway + micro-tremor with independent XYZ phase offsets
            val dx = (0.65f * sin(dt * fLow + 0.3f) + 0.35f * sin(dt * fHigh + 1.9f)) * posAmp * env
            val dy = (0.65f * sin(dt * fLow * 1.13f + 2.1f) + 0.35f * cos(dt * fHigh * 1.07f + 0.7f)) * posAmp * env
            val dz = (0.65f * cos(dt * fLow * 0.89f + 4.2f) + 0.35f * sin(dt * fHigh * 0.91f + 3.1f)) * posAmp * 0.5f * env
            val rx = (0.6f * sin(dt * fLow * 1.05f + 1.2f) + 0.4f * sin(dt * fHigh * 1.15f + 2.6f)) * rotAmp * env
            val ry = (0.6f * cos(dt * fLow * 0.92f + 3.4f) + 0.4f * sin(dt * fHigh * 0.97f + 0.4f)) * rotAmp * env
            val rz = (0.5f * sin(dt * fLow * 0.77f + 5.0f) + 0.5f * cos(dt * fHigh * 1.23f + 1.5f)) * rotAmp * 0.6f * env

            upsertVec3Keyframe(cam.id, f, KeyframeProperty.POSITION, Vec3(basePos.x + dx, basePos.y + dy, basePos.z + dz), InterpolationType.LINEAR)
            upsertVec3Keyframe(cam.id, f, KeyframeProperty.ROTATION, Vec3(baseRot.x + rx, baseRot.y + ry, baseRot.z + rz), InterpolationType.LINEAR)
            samples++
            if (f >= endFrame) break
            f = (f + step).coerceAtMost(endFrame)
        }
        commandLogs.add("ADD_CAMERA_SHAKE_RIG[${cam.name}]: preset=$preset samples=$samples f$startFrame->$endFrame")
    }

    // -------------------------------------------------------------------------
    // 3. dpy.animate_exploded_view(...)
    // -------------------------------------------------------------------------
    private fun handleAnimateExplodedView(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onUpdateTotalFrames: (Int) -> Unit,
        findNodeIndex: (String) -> Int,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val rootName = j.optString("root_name", "").trim()
        val rootIdx = findNodeIndex(rootName)
        val children: List<SceneNode> = if (rootIdx >= 0) {
            val root = nodes[rootIdx]
            nodes.filter { it.parentId == root.id && it.nodeType == NodeType.MESH }
                .ifEmpty { nodes.filter { it.id != root.id && it.nodeType == NodeType.MESH && it.name.startsWith("${root.name}_") } }
        } else {
            nodes.filter { it.nodeType == NodeType.MESH && rootName.isNotEmpty() && it.name.startsWith(rootName, ignoreCase = true) }
        }
        if (children.isEmpty()) {
            commandLogs.add("ANIMATE_EXPLODED_VIEW[$rootName]: warning - no child meshes found.")
            return
        }

        val mode = j.optString("mode", "spherical").trim().lowercase()
        val distance = j.optDouble("distance", 1.5).toFloat().coerceIn(0.1f, 20.0f)
        val spinDeg = j.optDouble("spin_deg", 35.0).toFloat().coerceIn(-720f, 720f)
        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
        val holdFrame = j.optInt("hold_frame", 30).coerceIn(startFrame + 1, 18_000)
        val endFrame = j.optInt("end_frame", 60).coerceIn(holdFrame + 1, 18_000)
        val reverse = j.optBoolean("reverse", false)
        onUpdateTotalFrames(endFrame)

        val cx = children.map { it.transform.position.x }.average().toFloat()
        val cy = children.map { it.transform.position.y }.average().toFloat()
        val cz = children.map { it.transform.position.z }.average().toFloat()

        children.forEachIndexed { idx, child ->
            val basePos = child.transform.position
            val baseRot = child.transform.rotation
            val rx = basePos.x - cx
            val ry = basePos.y - cy
            val rz = basePos.z - cz
            val offset = when (mode) {
                "y_axis" -> {
                    val norm = if (children.size > 1) idx.toFloat() / (children.size - 1).toFloat() else 0.5f
                    Vec3(0f, norm * distance * 1.4f, 0f)
                }
                "axial" -> {
                    val lenXZ = sqrt(rx * rx + rz * rz)
                    if (lenXZ > 0.001f) Vec3(rx / lenXZ * distance, 0f, rz / lenXZ * distance)
                    else {
                        val a = (idx.toFloat() / children.size.toFloat()) * (2f * PI.toFloat())
                        Vec3(cos(a) * distance, 0f, sin(a) * distance)
                    }
                }
                else -> { // spherical
                    val len = sqrt(rx * rx + ry * ry + rz * rz)
                    if (len > 0.001f) Vec3(rx / len * distance, ry / len * distance, rz / len * distance)
                    else {
                        val a = (idx.toFloat() / children.size.toFloat()) * (2f * PI.toFloat())
                        Vec3(cos(a) * distance, 0.35f * distance, sin(a) * distance)
                    }
                }
            }
            val explodedPos = Vec3(basePos.x + offset.x, basePos.y + offset.y, basePos.z + offset.z)
            val sign = if (idx % 2 == 0) 1f else -1f
            val explodedRot = Vec3(baseRot.x, baseRot.y + spinDeg * sign, baseRot.z)

            if (reverse) {
                upsertVec3Keyframe(child.id, startFrame, KeyframeProperty.POSITION, explodedPos, InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(child.id, startFrame, KeyframeProperty.ROTATION, explodedRot, InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(child.id, holdFrame, KeyframeProperty.POSITION, basePos, InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(child.id, holdFrame, KeyframeProperty.ROTATION, baseRot, InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(child.id, endFrame, KeyframeProperty.POSITION, basePos, InterpolationType.LINEAR)
                upsertVec3Keyframe(child.id, endFrame, KeyframeProperty.ROTATION, baseRot, InterpolationType.LINEAR)
            } else {
                val holdEnd = (holdFrame + ((endFrame - holdFrame) * 0.35f).roundToInt()).coerceIn(holdFrame, endFrame - 1)
                upsertVec3Keyframe(child.id, startFrame, KeyframeProperty.POSITION, basePos, InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(child.id, startFrame, KeyframeProperty.ROTATION, baseRot, InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(child.id, holdFrame, KeyframeProperty.POSITION, explodedPos, InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(child.id, holdFrame, KeyframeProperty.ROTATION, explodedRot, InterpolationType.EASE_IN_OUT)
                if (holdEnd > holdFrame) {
                    upsertVec3Keyframe(child.id, holdEnd, KeyframeProperty.POSITION, explodedPos, InterpolationType.LINEAR)
                    upsertVec3Keyframe(child.id, holdEnd, KeyframeProperty.ROTATION, explodedRot, InterpolationType.LINEAR)
                }
                upsertVec3Keyframe(child.id, endFrame, KeyframeProperty.POSITION, basePos, InterpolationType.EASE_IN_OUT)
                upsertVec3Keyframe(child.id, endFrame, KeyframeProperty.ROTATION, baseRot, InterpolationType.EASE_IN_OUT)
            }
        }
        commandLogs.add("ANIMATE_EXPLODED_VIEW[$rootName]: mode=$mode parts=${children.size} reverse=$reverse")
    }

    // -------------------------------------------------------------------------
    // 4. dpy.add_data_chart_3d(...)
    // -------------------------------------------------------------------------
    private fun handleAddDataChart3d(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onUpdateTotalFrames: (Int) -> Unit,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Chart").trim().ifBlank { "Chart" }
        val kind = j.optString("kind", "bar").trim().lowercase()
        val rawVals = j.optString("values", "12,28,19,42,35")
        val values = rawVals.split(",", ";")
            .mapNotNull { it.trim().toFloatOrNull() }
            .map { max(0.01f, abs(it)) }
            .take(16)
            .let { if (it.size >= 2) it else listOf(12f, 28f, 19f, 42f, 35f) }
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 0.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val width = j.optDouble("width", 6.0).toFloat().coerceIn(1.0f, 30.0f)
        val maxHeight = j.optDouble("max_height", 3.5).toFloat().coerceIn(0.5f, 18.0f)
        val baseColor = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#38BDF8"), 0xFF38BDF8L)
        val animateGrow = j.optBoolean("animate_grow", true)
        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
        val endFrame = j.optInt("end_frame", 45).coerceIn(startFrame + 2, 18_000)
        if (animateGrow) onUpdateTotalFrames(endFrame)

        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3(px, py, pz), 0f, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val cyl = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
        val baseMat = MaterialData(name = "${rp}_BaseMat", baseColor = 0xFF1E293BL, metallic = 0.35f, roughness = 0.45f)
        val baseH = 0.14f
        val maxVal = values.maxOrNull()?.coerceAtLeast(0.01f) ?: 1f

        val palette = listOf(baseColor, 0xFF818CF8L, 0xFF2DD4BFL, 0xFFF472B6L, 0xFFFBBF24L, 0xFF34D399L)
        fun matFor(i: Int): MaterialData {
            val col = Phase4WorldAndCharacterRecipes.blendColor(baseColor, palette[i % palette.size], 0.55f)
            return MaterialData(name = "${rp}_Mat_$i", baseColor = col, metallic = 0.2f, roughness = 0.32f, emissionColor = col, emissionStrength = 0.25f)
        }

        when (kind) {
            "pie_ring" -> {
                val radius = width * 0.38f
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Base", PrimitiveKind.CYLINDER, cyl, Vec3(0f, baseH * 0.5f, 0f), Vec3.ZERO, Vec3(radius * 2.3f, baseH, radius * 2.3f), baseMat, true, onNodeCreated)
                val total = values.sum().coerceAtLeast(0.01f)
                var angleAccum = 0f
                values.forEachIndexed { i, v ->
                    val frac = v / total
                    val segAngle = frac * 360f
                    val midRad = Math.toRadians((angleAccum + segAngle * 0.5f).toDouble())
                    val segW = (2f * PI.toFloat() * radius * frac * 0.88f).coerceAtLeast(0.18f)
                    val h = (0.35f + frac * maxHeight * 0.8f)
                    val node = Phase4WorldAndCharacterRecipes.addChildMesh(
                        nodes, root.id, "${rp}_Slice_$i", PrimitiveKind.CUBE, cube,
                        Vec3((cos(midRad) * radius).toFloat(), baseH + h * 0.5f, (sin(midRad) * radius).toFloat()),
                        Vec3(0f, -(angleAccum + segAngle * 0.5f), 0f),
                        Vec3(0.45f, h, segW), matFor(i), true, onNodeCreated
                    )
                    if (animateGrow) {
                        val f0 = startFrame + ((endFrame - startFrame) * i * 0.04f).roundToInt()
                        upsertVec3Keyframe(node.id, f0, KeyframeProperty.SCALE, Vec3(0.45f, 0.05f, segW), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, endFrame, KeyframeProperty.SCALE, Vec3(0.45f, h, segW), InterpolationType.EASE_IN_OUT)
                    }
                    angleAccum += segAngle
                }
            }
            "radial_equalizer" -> {
                val radius = width * 0.36f
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Base", PrimitiveKind.CYLINDER, cyl, Vec3(0f, baseH * 0.5f, 0f), Vec3.ZERO, Vec3(radius * 2.4f, baseH, radius * 2.4f), baseMat, true, onNodeCreated)
                values.forEachIndexed { i, v ->
                    val ang = (i.toFloat() / values.size.toFloat()) * (2f * PI.toFloat())
                    val h = (v / maxVal) * maxHeight
                    val node = Phase4WorldAndCharacterRecipes.addChildMesh(
                        nodes, root.id, "${rp}_EqBar_$i", PrimitiveKind.CYLINDER, cyl,
                        Vec3(cos(ang) * radius, baseH + h * 0.5f, sin(ang) * radius),
                        Vec3.ZERO, Vec3(0.32f, h, 0.32f), matFor(i), true, onNodeCreated
                    )
                    if (animateGrow) {
                        val f0 = startFrame + (i * 2).coerceAtMost((endFrame - startFrame) / 2)
                        upsertVec3Keyframe(node.id, f0, KeyframeProperty.SCALE, Vec3(0.32f, 0.05f, 0.32f), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, endFrame, KeyframeProperty.SCALE, Vec3(0.32f, h, 0.32f), InterpolationType.EASE_IN_OUT)
                    }
                }
            }
            "line_ribbon" -> {
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Base", PrimitiveKind.CUBE, cube, Vec3(0f, baseH * 0.5f, 0f), Vec3.ZERO, Vec3(width + 0.6f, baseH, 1.4f), baseMat, true, onNodeCreated)
                val stepX = width / (values.size - 1).coerceAtLeast(1)
                val startX = -width * 0.5f
                values.forEachIndexed { i, v ->
                    val h = (v / maxVal) * maxHeight
                    val x = startX + i * stepX
                    val node = Phase4WorldAndCharacterRecipes.addChildMesh(
                        nodes, root.id, "${rp}_Node_$i", PrimitiveKind.CYLINDER, cyl,
                        Vec3(x, baseH + h, 0f), Vec3.ZERO, Vec3(0.28f, 0.28f, 0.28f), matFor(i), true, onNodeCreated
                    )
                    if (animateGrow) {
                        val f0 = startFrame + (i * 2).coerceAtMost((endFrame - startFrame) / 2)
                        upsertVec3Keyframe(node.id, f0, KeyframeProperty.POSITION, Vec3(x, baseH + 0.1f, 0f), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, endFrame, KeyframeProperty.POSITION, Vec3(x, baseH + h, 0f), InterpolationType.EASE_IN_OUT)
                    }
                    if (i < values.size - 1) {
                        val nh = (values[i + 1] / maxVal) * maxHeight
                        val nx = startX + (i + 1) * stepX
                        val mx = (x + nx) * 0.5f
                        val my = baseH + (h + nh) * 0.5f
                        val segLen = sqrt((nx - x) * (nx - x) + (nh - h) * (nh - h))
                        val pitchDeg = Math.toDegrees(atan2((nh - h).toDouble(), (nx - x).toDouble())).toFloat()
                        Phase4WorldAndCharacterRecipes.addChildMesh(
                            nodes, root.id, "${rp}_Seg_$i", PrimitiveKind.CUBE, cube,
                            Vec3(mx, my, 0f), Vec3(0f, 0f, pitchDeg), Vec3(segLen, 0.12f, 0.35f), matFor(i), true, onNodeCreated
                        )
                    }
                }
            }
            else -> { // bar
                Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Base", PrimitiveKind.CUBE, cube, Vec3(0f, baseH * 0.5f, 0f), Vec3.ZERO, Vec3(width + 0.6f, baseH, 1.4f), baseMat, true, onNodeCreated)
                val slotW = width / values.size.toFloat()
                val barW = slotW * 0.68f
                val startX = -width * 0.5f + slotW * 0.5f
                values.forEachIndexed { i, v ->
                    val h = (v / maxVal) * maxHeight
                    val x = startX + i * slotW
                    val node = Phase4WorldAndCharacterRecipes.addChildMesh(
                        nodes, root.id, "${rp}_Bar_$i", PrimitiveKind.CUBE, cube,
                        Vec3(x, baseH + h * 0.5f, 0f), Vec3.ZERO, Vec3(barW, h, 0.65f), matFor(i), true, onNodeCreated
                    )
                    if (animateGrow) {
                        val f0 = startFrame + (i * 2).coerceAtMost((endFrame - startFrame) / 2)
                        upsertVec3Keyframe(node.id, f0, KeyframeProperty.SCALE, Vec3(barW, 0.04f, 0.65f), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, f0, KeyframeProperty.POSITION, Vec3(x, baseH + 0.02f, 0f), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, endFrame, KeyframeProperty.SCALE, Vec3(barW, h, 0.65f), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, endFrame, KeyframeProperty.POSITION, Vec3(x, baseH + h * 0.5f, 0f), InterpolationType.EASE_IN_OUT)
                    }
                }
            }
        }
        commandLogs.add("ADD_DATA_CHART_3D[$rp]: kind=$kind values=${values.size} animate_grow=$animateGrow")
    }

    // -------------------------------------------------------------------------
    // 5. dpy.animate_beat_sync(...)
    // -------------------------------------------------------------------------
    private fun handleAnimateBeatSync(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        fps: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val filter = j.optString("prefix_filter", "").trim()
        val bpm = j.optDouble("bpm", 120.0).toFloat().coerceIn(60f, 200f)
        val mode = j.optString("mode", "pulse_scale").trim().lowercase()
        val amp = j.optDouble("amplitude", 0.25).toFloat().coerceIn(0.02f, 2.0f)
        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
        val endFrame = j.optInt("end_frame", 120).coerceIn(startFrame + 2, 18_000)
        val stagger = j.optInt("stagger_frames", 2).coerceIn(0, 24)
        onUpdateTotalFrames(endFrame)

        val targets = nodes.filter { n ->
            n.visible && n.nodeType == NodeType.MESH &&
                if (filter.isNotEmpty()) n.name.contains(filter, ignoreCase = true)
                else !n.name.lowercase().contains("ground") && !n.name.lowercase().contains("floor")
        }
        if (targets.isEmpty()) {
            commandLogs.add("ANIMATE_BEAT_SYNC: warning - no matching mesh nodes for filter='$filter'.")
            return
        }

        val beatFrames = ((60f / bpm) * fps.toFloat()).roundToInt().coerceAtLeast(4)
        targets.forEachIndexed { idx, node ->
            val basePos = node.transform.position
            val baseScale = node.transform.scale
            if (mode == "emissive_flash") {
                val nIdx = nodes.indexOfFirst { it.id == node.id }
                if (nIdx >= 0) {
                    val m = nodes[nIdx].material
                    nodes[nIdx] = nodes[nIdx].copy(
                        material = m.copy(
                            emissionColor = if (m.emissionStrength > 0f) m.emissionColor else m.baseColor,
                            emissionStrength = (m.emissionStrength + 1.2f * amp.coerceAtLeast(0.3f)).coerceIn(0.2f, 4.0f)
                        )
                    )
                }
            }
            var beatStart = startFrame + idx * stagger
            while (beatStart <= endFrame) {
                val peakF = (beatStart + (beatFrames * 0.25f).roundToInt()).coerceAtMost(endFrame)
                val settleF = (beatStart + (beatFrames * 0.8f).roundToInt()).coerceAtMost(endFrame)
                when (mode) {
                    "bounce" -> {
                        upsertVec3Keyframe(node.id, beatStart, KeyframeProperty.POSITION, basePos, InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, peakF, KeyframeProperty.POSITION, Vec3(basePos.x, basePos.y + amp, basePos.z), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, settleF, KeyframeProperty.POSITION, basePos, InterpolationType.EASE_IN_OUT)
                    }
                    else -> { // pulse_scale or emissive_flash visual beat cue
                        val factor = if (mode == "emissive_flash") 1f + amp * 0.35f else 1f + amp
                        upsertVec3Keyframe(node.id, beatStart, KeyframeProperty.SCALE, baseScale, InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, peakF, KeyframeProperty.SCALE, Vec3(baseScale.x * factor, baseScale.y * factor, baseScale.z * factor), InterpolationType.EASE_IN_OUT)
                        upsertVec3Keyframe(node.id, settleF, KeyframeProperty.SCALE, baseScale, InterpolationType.EASE_IN_OUT)
                    }
                }
                beatStart += beatFrames
            }
        }
        commandLogs.add("ANIMATE_BEAT_SYNC: bpm=$bpm mode=$mode nodes=${targets.size} beatFrames=$beatFrames")
    }

    // -------------------------------------------------------------------------
    // 6. dpy.add_flock_formation(...)
    // -------------------------------------------------------------------------
    private fun handleAddFlockFormation(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onUpdateTotalFrames: (Int) -> Unit,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Flock").trim().ifBlank { "Flock" }
        val kind = j.optString("kind", "birds").trim().lowercase()
        val formation = j.optString("formation", "v_wedge").trim().lowercase()
        val count = j.optInt("count", 9).coerceIn(2, 24)
        val rawPts = j.optString("points", "0,4,0;8,6,-4;16,5,2")
        val waypoints = rawPts.split(";")
            .mapNotNull { seg ->
                val parts = seg.split(",").mapNotNull { it.trim().toFloatOrNull() }
                if (parts.size >= 3) Vec3(parts[0], parts[1], parts[2]) else null
            }
            .let { if (it.size >= 2) it else listOf(Vec3(0f, 4f, 0f), Vec3(10f, 5f, -3f)) }
        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
        val endFrame = j.optInt("end_frame", 120).coerceIn(startFrame + 2, 18_000)
        val color = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#F8FAFC"), 0xFFF8FAFCL)
        onUpdateTotalFrames(endFrame)

        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3.ZERO, 0f, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val primKind = when (kind) {
            "drones" -> PrimitiveKind.CUBE
            "fish" -> PrimitiveKind.SPHERE
            "fireflies" -> PrimitiveKind.SPHERE
            else -> PrimitiveKind.CONE // birds
        }
        val mesh = PrimitiveMeshFactory.createPrimitive(primKind)
        val isEmissive = kind == "fireflies" || kind == "drones"
        val agentMat = MaterialData(
            name = "${rp}_Mat",
            baseColor = color,
            metallic = if (kind == "drones") 0.65f else 0.1f,
            roughness = if (kind == "drones") 0.25f else 0.55f,
            emissionColor = if (isEmissive) color else 0xFF000000L,
            emissionStrength = if (kind == "fireflies") 2.2f else if (kind == "drones") 0.8f else 0.0f
        )
        val baseScale = when (kind) {
            "fireflies" -> Vec3(0.14f, 0.14f, 0.14f)
            "drones" -> Vec3(0.45f, 0.16f, 0.45f)
            "fish" -> Vec3(0.22f, 0.20f, 0.55f)
            else -> Vec3(0.55f, 0.14f, 0.32f)
        }
        val rng = Random(prefix.hashCode() + count * 31)

        fun samplePath(t: Float): Pair<Vec3, Vec3> {
            val u = t.coerceIn(0f, 1f) * (waypoints.size - 1)
            val i = u.toInt().coerceIn(0, waypoints.size - 2)
            val frac = u - i
            val a = waypoints[i]
            val b = waypoints[i + 1]
            val p = Vec3(a.x + (b.x - a.x) * frac, a.y + (b.y - a.y) * frac, a.z + (b.z - a.z) * frac)
            val dir = Vec3(b.x - a.x, b.y - a.y, b.z - a.z)
            return p to dir
        }

        val samples = 7
        for (i in 0 until count) {
            val formOffset = when (formation) {
                "column" -> Vec3((i % 2 - 0.5f) * 0.8f, 0f, -i * 1.15f)
                "cloud" -> Vec3((rng.nextFloat() - 0.5f) * 4.5f, (rng.nextFloat() - 0.5f) * 2.2f, (rng.nextFloat() - 0.5f) * 4.5f)
                else -> { // v_wedge
                    if (i == 0) Vec3.ZERO
                    else {
                        val rank = (i + 1) / 2
                        val side = if (i % 2 == 1) 1f else -1f
                        Vec3(side * rank * 0.95f, rank * 0.12f, -rank * 1.05f)
                    }
                }
            }
            val (p0, d0) = samplePath(0f)
            val yaw0 = Math.toDegrees(atan2(d0.x.toDouble(), d0.z.toDouble())).toFloat()
            val agent = Phase4WorldAndCharacterRecipes.addChildMesh(
                nodes, root.id, "${rp}_${kind}_$i", primKind, mesh,
                Vec3(p0.x + formOffset.x, p0.y + formOffset.y, p0.z + formOffset.z),
                Vec3(0f, yaw0, 0f), baseScale, agentMat, castShadow = kind != "fireflies", onNodeCreated
            )
            for (s in 0 until samples) {
                val t = s.toFloat() / (samples - 1).toFloat()
                val f = startFrame + ((endFrame - startFrame) * t).roundToInt()
                val (pt, dir) = samplePath(t)
                val yaw = Math.toDegrees(atan2(dir.x.toDouble(), dir.z.toDouble())).toFloat()
                val phase = i * 0.9f + t * 12f
                val bobY = sin(phase) * if (kind == "fireflies") 0.35f else 0.18f
                val bankZ = cos(phase) * if (kind == "birds") 18f else 6f
                upsertVec3Keyframe(agent.id, f, KeyframeProperty.POSITION, Vec3(pt.x + formOffset.x, pt.y + formOffset.y + bobY, pt.z + formOffset.z), InterpolationType.LINEAR)
                upsertVec3Keyframe(agent.id, f, KeyframeProperty.ROTATION, Vec3(0f, yaw, bankZ), InterpolationType.LINEAR)
            }
        }
        commandLogs.add("ADD_FLOCK_FORMATION[$rp]: kind=$kind formation=$formation count=$count")
    }

    // -------------------------------------------------------------------------
    // 7. dpy.add_gear_mechanism(...)
    // -------------------------------------------------------------------------
    private fun handleAddGearMechanism(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        fps: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Gears").trim().ifBlank { "Gears" }
        val teethA = j.optInt("teeth_a", 12).coerceIn(6, 36)
        val teethB = j.optInt("teeth_b", 18).coerceIn(6, 36)
        val module = j.optDouble("module", 0.12).toFloat().coerceIn(0.03f, 0.8f)
        val thickness = j.optDouble("thickness", 0.25).toFloat().coerceIn(0.05f, 2.0f)
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 1.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val rpm = j.optDouble("rpm", 20.0).toFloat().coerceIn(-360f, 360f)
        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
        val endFrame = j.optInt("end_frame", 120).coerceIn(startFrame + 2, 18_000)
        val color = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#94A3B8"), 0xFF94A3B8L)
        onUpdateTotalFrames(endFrame)

        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3(px, py, pz), 0f, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val meshA = buildGearMesh(teethA, module, thickness)
        val meshB = buildGearMesh(teethB, module, thickness)
        val matA = MaterialData(name = "${rp}_MatA", baseColor = color, metallic = 0.78f, roughness = 0.28f)
        val matB = MaterialData(name = "${rp}_MatB", baseColor = Phase4WorldAndCharacterRecipes.blendColor(color, 0xFFD4AF37L, 0.35f), metallic = 0.82f, roughness = 0.26f)

        val centerDist = ((teethA + teethB) * module) * 0.5f
        val halfToothOffsetB = 180f / teethB.toFloat()

        val gearA = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_GearA", PrimitiveKind.CUSTOM, meshA, Vec3.ZERO, Vec3.ZERO, Vec3.ONE, matA, true, onNodeCreated)
        val gearB = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_GearB", PrimitiveKind.CUSTOM, meshB, Vec3(centerDist, 0f, 0f), Vec3(0f, 0f, halfToothOffsetB), Vec3.ONE, matB, true, onNodeCreated)

        val durationSec = (endFrame - startFrame).toFloat() / fps.toFloat().coerceAtLeast(1f)
        val deltaDegA = rpm * 6f * durationSec // 360/60 = 6 deg/s per rpm
        val deltaDegB = -deltaDegA * (teethA.toFloat() / teethB.toFloat())

        upsertVec3Keyframe(gearA.id, startFrame, KeyframeProperty.ROTATION, Vec3.ZERO, InterpolationType.LINEAR)
        upsertVec3Keyframe(gearA.id, endFrame, KeyframeProperty.ROTATION, Vec3(0f, 0f, deltaDegA), InterpolationType.LINEAR)
        upsertVec3Keyframe(gearB.id, startFrame, KeyframeProperty.ROTATION, Vec3(0f, 0f, halfToothOffsetB), InterpolationType.LINEAR)
        upsertVec3Keyframe(gearB.id, endFrame, KeyframeProperty.ROTATION, Vec3(0f, 0f, halfToothOffsetB + deltaDegB), InterpolationType.LINEAR)

        commandLogs.add("ADD_GEAR_MECHANISM[$rp]: teeth=${teethA}:${teethB} dist=$centerDist rpm=$rpm ratio=${-teethA.toFloat() / teethB.toFloat()}")
    }

    private fun buildGearMesh(teeth: Int, module: Float, thickness: Float): MeshData {
        val pitchR = (teeth * module) * 0.5f
        val outerR = pitchR + module * 0.85f
        val rootR = (pitchR - module * 1.05f).coerceAtLeast(module * 0.6f)
        val halfT = thickness * 0.5f
        val ringSteps = teeth * 4

        val verts = ArrayList<Float>()
        val norms = ArrayList<Float>()
        val uvs = ArrayList<Float>()
        val indices = ArrayList<Int>()

        fun radiusAt(s: Int): Float = when (s % 4) {
            1, 2 -> outerR
            else -> rootR
        }

        // Front cap (+Z) & Back cap (-Z)
        val frontCenter = 0
        verts.addAll(listOf(0f, 0f, halfT)); norms.addAll(listOf(0f, 0f, 1f)); uvs.addAll(listOf(0.5f, 0.5f))
        val backCenter = 1
        verts.addAll(listOf(0f, 0f, -halfT)); norms.addAll(listOf(0f, 0f, -1f)); uvs.addAll(listOf(0.5f, 0.5f))

        val frontStart = verts.size / 3
        for (s in 0 until ringSteps) {
            val a = (s.toFloat() / ringSteps.toFloat()) * (2f * PI.toFloat())
            val r = radiusAt(s)
            val x = cos(a) * r
            val y = sin(a) * r
            verts.addAll(listOf(x, y, halfT)); norms.addAll(listOf(0f, 0f, 1f))
            uvs.addAll(listOf(0.5f + x / (outerR * 2f), 0.5f + y / (outerR * 2f)))
        }
        val backStart = verts.size / 3
        for (s in 0 until ringSteps) {
            val a = (s.toFloat() / ringSteps.toFloat()) * (2f * PI.toFloat())
            val r = radiusAt(s)
            val x = cos(a) * r
            val y = sin(a) * r
            verts.addAll(listOf(x, y, -halfT)); norms.addAll(listOf(0f, 0f, -1f))
            uvs.addAll(listOf(0.5f + x / (outerR * 2f), 0.5f + y / (outerR * 2f)))
        }
        for (s in 0 until ringSteps) {
            val next = (s + 1) % ringSteps
            indices.addAll(listOf(frontCenter, frontStart + s, frontStart + next))
            indices.addAll(listOf(backCenter, backStart + next, backStart + s))
        }

        // Outer rim quads with outward flat normals
        for (s in 0 until ringSteps) {
            val next = (s + 1) % ringSteps
            val a0 = (s.toFloat() / ringSteps.toFloat()) * (2f * PI.toFloat())
            val a1 = (next.toFloat() / ringSteps.toFloat()) * (2f * PI.toFloat())
            val r0 = radiusAt(s)
            val r1 = radiusAt(next)
            val x0 = cos(a0) * r0; val y0 = sin(a0) * r0
            val x1 = cos(a1) * r1; val y1 = sin(a1) * r1
            val ex = x1 - x0; val ey = y1 - y0
            val len = sqrt(ex * ex + ey * ey).coerceAtLeast(1e-5f)
            val nx = ey / len; val ny = -ex / len // outward CCW normal in XY
            val base = verts.size / 3
            verts.addAll(listOf(x0, y0, halfT, x1, y1, halfT, x1, y1, -halfT, x0, y0, -halfT))
            repeat(4) { norms.addAll(listOf(nx, ny, 0f)) }
            uvs.addAll(listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f))
            indices.addAll(listOf(base, base + 2, base + 1, base, base + 3, base + 2))
        }

        return MeshData(
            vertices = verts.toFloatArray(),
            normals = norms.toFloatArray(),
            uvs = uvs.toFloatArray(),
            indices = indices.toIntArray()
        )
    }

    // -------------------------------------------------------------------------
    // 8. dpy.add_neon_sign(...) — STRICTLY 0 extra hardware point lights!
    // -------------------------------------------------------------------------
    private fun handleAddNeonSign(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        onUpdateTotalFrames: (Int) -> Unit,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        upsertVec3Keyframe: (String, Int, KeyframeProperty, Vec3, InterpolationType) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val prefix = j.optString("prefix", "Neon").trim().ifBlank { "Neon" }
        val style = j.optString("style", "frame_bar").trim().lowercase()
        val px = j.optDouble("px", 0.0).toFloat()
        val py = j.optDouble("py", 3.0).toFloat()
        val pz = j.optDouble("pz", 0.0).toFloat()
        val rotY = j.optDouble("rot_y", 0.0).toFloat()
        val w = j.optDouble("width", 3.2).toFloat().coerceIn(0.6f, 16.0f)
        val h = j.optDouble("height", 1.2).toFloat().coerceIn(0.4f, 8.0f)
        val primary = Phase4WorldAndCharacterRecipes.parseHex(j.optString("color", "#F43F5E"), 0xFFF43F5EL)
        val accent = Phase4WorldAndCharacterRecipes.parseHex(j.optString("accent_color", "#38BDF8"), 0xFF38BDF8L)
        val flicker = j.optBoolean("flicker", true)
        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
        val endFrame = j.optInt("end_frame", 120).coerceIn(startFrame + 2, 18_000)
        if (flicker) onUpdateTotalFrames(endFrame)

        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(prefix, Vec3(px, py, pz), rotY, nodes, uniqueName, onNodeCreated)
        val rp = root.name
        val cube = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CUBE)
        val cyl = PrimitiveMeshFactory.createPrimitive(PrimitiveKind.CYLINDER)
        val backMat = MaterialData(name = "${rp}_BackMat", baseColor = 0xFF0F172AL, metallic = 0.65f, roughness = 0.42f)
        val tubeMatA = MaterialData(name = "${rp}_NeonA", baseColor = primary, metallic = 0.05f, roughness = 0.15f, emissionColor = primary, emissionStrength = 2.6f)
        val tubeMatB = MaterialData(name = "${rp}_NeonB", baseColor = accent, metallic = 0.05f, roughness = 0.15f, emissionColor = accent, emissionStrength = 2.4f)

        val backNode = Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Backing", PrimitiveKind.CUBE, cube, Vec3(0f, 0f, -0.06f), Vec3.ZERO, Vec3(w, h, 0.08f), backMat, false, onNodeCreated)
        val tube = 0.08f
        val neonNodes = ArrayList<SceneNode>()

        when (style) {
            "arrow" -> {
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Shaft", PrimitiveKind.CUBE, cube, Vec3(-w * 0.1f, 0f, 0.04f), Vec3.ZERO, Vec3(w * 0.68f, tube * 1.4f, tube), tubeMatA, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_HeadTop", PrimitiveKind.CUBE, cube, Vec3(w * 0.25f, h * 0.22f, 0.04f), Vec3(0f, 0f, -38f), Vec3(w * 0.28f, tube * 1.2f, tube), tubeMatB, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_HeadBot", PrimitiveKind.CUBE, cube, Vec3(w * 0.25f, -h * 0.22f, 0.04f), Vec3(0f, 0f, 38f), Vec3(w * 0.28f, tube * 1.2f, tube), tubeMatB, false, onNodeCreated))
            }
            "open_box" -> {
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_TopBar", PrimitiveKind.CUBE, cube, Vec3(0f, h * 0.45f, 0.04f), Vec3.ZERO, Vec3(w * 0.94f, tube, tube), tubeMatA, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_LeftBar", PrimitiveKind.CUBE, cube, Vec3(-w * 0.45f, 0f, 0.04f), Vec3.ZERO, Vec3(tube, h * 0.94f, tube), tubeMatA, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_RightBar", PrimitiveKind.CUBE, cube, Vec3(w * 0.45f, 0f, 0.04f), Vec3.ZERO, Vec3(tube, h * 0.94f, tube), tubeMatA, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_GlowStrip", PrimitiveKind.CUBE, cube, Vec3(0f, 0f, 0.05f), Vec3.ZERO, Vec3(w * 0.56f, h * 0.22f, tube * 0.8f), tubeMatB, false, onNodeCreated))
            }
            "cyber_arch" -> {
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_PillarL", PrimitiveKind.CYLINDER, cyl, Vec3(-w * 0.46f, 0f, 0.04f), Vec3.ZERO, Vec3(tube * 1.3f, h, tube * 1.3f), tubeMatA, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_PillarR", PrimitiveKind.CYLINDER, cyl, Vec3(w * 0.46f, 0f, 0.04f), Vec3.ZERO, Vec3(tube * 1.3f, h, tube * 1.3f), tubeMatA, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_Crown", PrimitiveKind.CUBE, cube, Vec3(0f, h * 0.48f, 0.04f), Vec3.ZERO, Vec3(w * 0.98f, tube * 1.4f, tube * 1.2f), tubeMatB, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_AccentBar", PrimitiveKind.CUBE, cube, Vec3(0f, h * 0.16f, 0.05f), Vec3.ZERO, Vec3(w * 0.65f, tube * 0.9f, tube * 0.9f), tubeMatA, false, onNodeCreated))
            }
            else -> { // frame_bar
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_TopBar", PrimitiveKind.CUBE, cube, Vec3(0f, h * 0.44f, 0.04f), Vec3.ZERO, Vec3(w * 0.94f, tube, tube), tubeMatA, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_BotBar", PrimitiveKind.CUBE, cube, Vec3(0f, -h * 0.44f, 0.04f), Vec3.ZERO, Vec3(w * 0.94f, tube, tube), tubeMatA, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_CoreL", PrimitiveKind.CUBE, cube, Vec3(-w * 0.22f, 0f, 0.05f), Vec3.ZERO, Vec3(w * 0.36f, h * 0.24f, tube * 0.9f), tubeMatB, false, onNodeCreated))
                neonNodes.add(Phase4WorldAndCharacterRecipes.addChildMesh(nodes, root.id, "${rp}_CoreR", PrimitiveKind.CUBE, cube, Vec3(w * 0.22f, 0f, 0.05f), Vec3.ZERO, Vec3(w * 0.32f, h * 0.24f, tube * 0.9f), tubeMatA, false, onNodeCreated))
            }
        }
        // Subtle deterministic flicker animation on accent tube (zero hardware lights!)
        if (flicker && neonNodes.isNotEmpty()) {
            val targetTube = neonNodes.last()
            val bs = targetTube.transform.scale
            val rng = Random(rp.hashCode() + 97)
            var f = startFrame
            while (f <= endFrame) {
                val dip = if (rng.nextFloat() < 0.28f) 0.52f else 1.0f
                upsertVec3Keyframe(targetTube.id, f, KeyframeProperty.SCALE, Vec3(bs.x, bs.y * dip, bs.z), InterpolationType.STEP)
                f += 6 + rng.nextInt(9)
            }
            upsertVec3Keyframe(targetTube.id, endFrame, KeyframeProperty.SCALE, bs, InterpolationType.STEP)
        }
        @Suppress("UNUSED_VARIABLE") val keepBack = backNode
        commandLogs.add("ADD_NEON_SIGN[$rp]: style=$style parts=${neonNodes.size + 1} lights_added=0 flicker=$flicker")
    }

    // -------------------------------------------------------------------------
    // 9. dpy.add_dialogue_cameras(...) — 180-degree rule shot / reverse-shot
    // -------------------------------------------------------------------------
    private fun handleAddDialogueCameras(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        cameraCuts: MutableList<CameraCutMarker>,
        fps: Int,
        onUpdateTotalFrames: (Int) -> Unit,
        findNodeIndex: (String) -> Int,
        uniqueName: (String) -> String,
        onNodeCreated: () -> Unit,
        commandLogs: MutableList<String>
    ) {
        val spAName = j.optString("speaker_a", "").trim()
        val spBName = j.optString("speaker_b", "").trim()
        val idxA = findNodeIndex(spAName)
        val idxB = findNodeIndex(spBName)
        if (idxA < 0 || idxB < 0) {
            commandLogs.add("ADD_DIALOGUE_CAMERAS: warning - speakers '$spAName' / '$spBName' not found.")
            return
        }
        val a = nodes[idxA]
        val b = nodes[idxB]
        val startFrame = j.optInt("start_frame", 0).coerceIn(0, 18_000)
        val secPerCut = j.optDouble("seconds_per_cut", 2.5).coerceIn(0.5, 30.0)
        val cuts = j.optInt("cuts", 4).coerceIn(2, 12)
        val fov = j.optDouble("fov", 42.0).toFloat().coerceIn(18f, 90f)
        val framesPerCut = (secPerCut * fps).roundToInt().coerceAtLeast(10)
        onUpdateTotalFrames(startFrame + cuts * framesPerCut)

        val ax = a.transform.position.x; val ay = a.transform.position.y + 1.45f; val az = a.transform.position.z
        val bx = b.transform.position.x; val by = b.transform.position.y + 1.45f; val bz = b.transform.position.z
        val dx = bx - ax; val dz = bz - az
        val len = sqrt(dx * dx + dz * dz).coerceAtLeast(0.5f)
        val fx = dx / len; val fz = dz / len
        // Consistent side normal keeps both OTS cameras strictly on the same side (180-degree rule!)
        val nx = -fz; val nz = fx

        val camAPos = Vec3(ax - fx * 1.4f + nx * 1.35f, ay + 0.15f, az - fz * 1.4f + nz * 1.35f) // OTS A looking at B
        val camBPos = Vec3(bx + fx * 1.4f + nx * 1.35f, by + 0.15f, bz + fz * 1.4f + nz * 1.35f) // OTS B looking at A

        // Clear active flags on previous cameras cleanly
        for (i in nodes.indices) {
            val c = nodes[i].camera
            if (nodes[i].nodeType == NodeType.CAMERA && c != null && c.isActive) {
                nodes[i] = nodes[i].copy(camera = c.copy(isActive = false))
            }
        }

        val camAName = uniqueName("Dlg_OTS_${a.name}")
        val camBName = uniqueName("Dlg_OTS_${b.name}")
        val camA = SceneNode(
            name = camAName,
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = camAPos, rotation = Vec3.ZERO, scale = Vec3.ONE),
            camera = CameraData(fov = fov, isActive = true, lookAtTargetNodeId = b.id, lookAtHeightOffset = 1.45f)
        )
        val camB = SceneNode(
            name = camBName,
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = camBPos, rotation = Vec3.ZERO, scale = Vec3.ONE),
            camera = CameraData(fov = fov, isActive = false, lookAtTargetNodeId = a.id, lookAtHeightOffset = 1.45f)
        )
        nodes.add(camA); onNodeCreated()
        nodes.add(camB); onNodeCreated()

        for (c in 0 until cuts) {
            val f = startFrame + c * framesPerCut
            val activeCam = if (c % 2 == 0) camA else camB
            cameraCuts.removeAll { it.frame == f }
            cameraCuts.add(CameraCutMarker(frame = f, cameraNodeId = activeCam.id, label = "Cut_${c + 1}"))
        }
        cameraCuts.sortBy { it.frame }
        commandLogs.add("ADD_DIALOGUE_CAMERAS: $camAName <-> $camBName cuts=$cuts rule=180deg")
    }

    // -------------------------------------------------------------------------
    // Phase 6A handlers (non-recursive, R8 safe; 270 -> 273 dpy)
    // -------------------------------------------------------------------------

    fun handlePhase6ASetRealismPass(
        j: JSONObject,
        current: RealismPassConfig,
        onUpdate: (RealismPassConfig) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val next = current.copy(
            ssaoEnabled = j.optBoolean("ssao", current.ssaoEnabled),
            ssaoStrength = j.optDouble("ssao_strength", current.ssaoStrength.toDouble()).toFloat(),
            ssaoRadius = j.optDouble("ssao_radius", current.ssaoRadius.toDouble()).toFloat(),
            softShadows = j.optBoolean("soft_shadows", current.softShadows),
            shadowSoftness = j.optDouble("shadow_softness", current.shadowSoftness.toDouble()).toFloat(),
            glassRefractionEnabled = j.optBoolean("glass_refraction", current.glassRefractionEnabled)
        ).clamped()
        onUpdate(next)
        commandLogs.add(
            "SET_REALISM_PASS: ssao=${next.ssaoEnabled}(${next.ssaoStrength}, r=${next.ssaoRadius}) " +
                "softShadows=${next.softShadows}(${next.shadowSoftness}) glassRefraction=${next.glassRefractionEnabled}"
        )
    }

    fun handlePhase6ASetGlassWaterMaterial(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ) {
        val targetName = j.optString("name", "").trim()
        val idx = findNodeIndex(targetName)
        if (idx < 0) {
            commandLogs.add("SET_GLASS_WATER_MATERIAL: warning - node '${targetName.ifBlank { "<empty>" }}' not found.")
            return
        }
        val kind = j.optString("kind", "glass").trim().lowercase()
        val preset = when (kind) {
            "clear_water" -> GlassWaterPreset(1.33f, 0.42f, 0.04f, 0.0f, 0.85f, 0.35f, "#7DD3FC")
            "frosted_glass" -> GlassWaterPreset(1.48f, 0.62f, 0.42f, 0.0f, 0.45f, 0.0f, "#E2E8F0")
            "ocean" -> GlassWaterPreset(1.34f, 0.72f, 0.08f, 0.05f, 0.90f, 0.65f, "#0369A1")
            "crystal" -> GlassWaterPreset(2.10f, 0.36f, 0.02f, 0.12f, 0.95f, 0.0f, "#C4B5FD")
            else -> GlassWaterPreset(1.45f, 0.32f, 0.05f, 0.0f, 0.75f, 0.0f, "#BAE6FD") // glass
        }
        val ior = (if (j.has("ior")) j.optDouble("ior", preset.ior.toDouble()).toFloat() else preset.ior).coerceIn(1.0f, 2.5f)
        val opacity = (if (j.has("opacity")) j.optDouble("opacity", preset.opacity.toDouble()).toFloat() else preset.opacity).coerceIn(0.05f, 1.0f)
        val reflection = (if (j.has("reflection")) j.optDouble("reflection", preset.reflection.toDouble()).toFloat() else preset.reflection).coerceIn(0.0f, 1.0f)
        val ripple = (if (j.has("ripple")) j.optDouble("ripple", preset.ripple.toDouble()).toFloat() else preset.ripple).coerceIn(0.0f, 1.0f)
        val tintStr = j.optString("tint", preset.tintHex).trim().ifBlank { preset.tintHex }
        val tintColor = Phase4WorldAndCharacterRecipes.parseHex(tintStr, Phase4WorldAndCharacterRecipes.parseHex(preset.tintHex, 0xFFBAE6FDL))

        val node = nodes[idx]
        val updatedMat = node.material.copy(
            baseColor = tintColor,
            metallic = preset.metallic,
            roughness = preset.roughness,
            opacity = opacity,
            ior = ior,
            reflectionStrength = reflection,
            refractionTintColor = tintColor,
            rippleStrength = ripple
        )
        nodes[idx] = node.copy(material = updatedMat)
        commandLogs.add(
            "SET_GLASS_WATER_MATERIAL[${node.name}]: kind=$kind ior=$ior opacity=$opacity reflection=$reflection ripple=$ripple tint=$tintStr"
        )
    }

    fun handlePhase6ADirectorReelMode(
        j: JSONObject,
        onUpdateAspect: (AspectRatioPreset) -> Unit,
        onUpdateDirector: (cameraPip: Boolean, corner: CameraPipCorner, showSafeFrame: Boolean, showCutTrack: Boolean) -> Unit,
        commandLogs: MutableList<String>
    ) {
        val rawPreset = j.optString("preset", "9:16_REELS").trim()
        val aspectPreset = AspectRatioPreset.fromString(rawPreset)
        val cameraPip = j.optBoolean("camera_pip", true)
        val corner = CameraPipCorner.fromString(j.optString("pip_corner", "TOP_RIGHT"))
        val showSafeFrame = j.optBoolean("show_safe_frame", true)
        val showCutTrack = j.optBoolean("show_cut_track", true)
        onUpdateAspect(aspectPreset)
        onUpdateDirector(cameraPip, corner, showSafeFrame, showCutTrack)
        commandLogs.add(
            "SET_DIRECTOR_REEL_MODE: preset=${aspectPreset.label} camera_pip=$cameraPip corner=${corner.name} " +
                "safe_frame=$showSafeFrame cut_track=$showCutTrack"
        )
    }

    private data class GlassWaterPreset(
        val ior: Float,
        val opacity: Float,
        val roughness: Float,
        val metallic: Float,
        val reflection: Float,
        val ripple: Float,
        val tintHex: String
    )

    // -------------------------------------------------------------------------
    // Phase 6B handlers (Pro C++17 Mesh & UV Engine; 273 -> 276 dpy)
    // -------------------------------------------------------------------------

    fun handlePhase6BOptimizeMeshPro(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ) {
        val targetName = j.optString("name", "").trim()
        val idx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else nodes.indexOfLast { it.mesh != null }
        if (idx < 0 || nodes[idx].mesh == null) {
            commandLogs.add("OPTIMIZE_MESH_PRO: warning - mesh '${targetName.ifBlank { "<last>" }}' not found.")
            return
        }
        val node = nodes[idx]
        val mesh = node.mesh ?: return
        val targetTris = j.optInt("target_tris", 0)
        val targetError = j.optDouble("target_error", 0.01).toFloat()
        val cacheOpt = j.optBoolean("cache_optimize", true)
        val overdrawOpt = j.optBoolean("overdraw_optimize", true)
        val weldEps = j.optDouble("weld_eps", 0.0001).toFloat()

        val res = NativeMeshUvProBridge.optimizeMeshPro(
            mesh = mesh,
            targetTris = targetTris,
            targetError = targetError,
            cacheOptimize = cacheOpt,
            overdrawOptimize = overdrawOpt,
            weldEps = weldEps
        )
        if (res.ok) {
            nodes[idx] = node.copy(mesh = res.mesh)
        }
        commandLogs.add("OPTIMIZE_MESH_PRO[${node.name}]: ${res.message} (native=${res.usedNative})")
    }

    fun handlePhase6BUnwrapUvXatlas(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ) {
        val targetName = j.optString("name", "").trim()
        val idx = if (targetName.isNotEmpty()) findNodeIndex(targetName) else nodes.indexOfLast { it.mesh != null }
        if (idx < 0 || nodes[idx].mesh == null) {
            commandLogs.add("UNWRAP_UV_XATLAS: warning - mesh '${targetName.ifBlank { "<last>" }}' not found.")
            return
        }
        val node = nodes[idx]
        val mesh = node.mesh ?: return
        val resolution = j.optInt("resolution", 1024).coerceIn(256, 4096)
        val padding = j.optInt("padding", 4).coerceIn(0, 32)
        val maxChartArea = j.optDouble("max_chart_area", 0.0).toFloat()
        val normalSeamWeight = j.optDouble("normal_seam_weight", 4.0).toFloat()

        val res = NativeMeshUvProBridge.unwrapUvXatlas(
            mesh = mesh,
            resolution = resolution,
            padding = padding,
            maxChartArea = maxChartArea,
            normalSeamWeight = normalSeamWeight
        )
        if (res.ok) {
            val stats = UvPackStats(
                resolution = res.atlasWidth.coerceAtLeast(resolution),
                paddingPx = padding,
                preRotateDeg = 0,
                coveragePercent = res.utilizationPercent,
                chartCount = res.chartCount,
                elapsedMs = res.elapsedMs
            )
            nodes[idx] = node.copy(mesh = res.mesh, uvPackStats = stats)
        }
        commandLogs.add("UNWRAP_UV_XATLAS[${node.name}]: ${res.message} (native=${res.usedNative})")
    }

    fun handlePhase6BBooleanManifold(
        j: JSONObject,
        nodes: MutableList<SceneNode>,
        findNodeIndex: (String) -> Int,
        commandLogs: MutableList<String>
    ) {
        val targetName = j.optString("target_name", "").trim()
        val cutterName = j.optString("cutter_name", "").trim()
        val mode = ManifoldBoolMode.fromString(j.optString("mode", "DIFFERENCE"))
        val deleteCutter = j.optBoolean("delete_cutter", false)

        val tIdx = findNodeIndex(targetName)
        val cIdx = findNodeIndex(cutterName)
        if (tIdx < 0 || nodes[tIdx].mesh == null) {
            commandLogs.add("BOOLEAN_MANIFOLD: warning - target '${targetName.ifBlank { "<empty>" }}' not found.")
            return
        }
        if (cIdx < 0 || nodes[cIdx].mesh == null) {
            commandLogs.add("BOOLEAN_MANIFOLD: warning - cutter '${cutterName.ifBlank { "<empty>" }}' not found.")
            return
        }
        if (tIdx == cIdx) {
            commandLogs.add("BOOLEAN_MANIFOLD: warning - target and cutter cannot be the same node.")
            return
        }

        val targetNode = nodes[tIdx]
        val cutterNode = nodes[cIdx]
        val res = NativeMeshUvProBridge.booleanManifold(targetNode, cutterNode, mode)
        if (res.ok) {
            nodes[tIdx] = targetNode.copy(mesh = res.mesh)
            if (deleteCutter) {
                nodes.removeAll { it.id == cutterNode.id }
            }
        }
        commandLogs.add(
            "BOOLEAN_MANIFOLD[${targetNode.name} ${mode.name} ${cutterNode.name}]: " +
                "${res.message} delete_cutter=${deleteCutter && res.ok} (native=${res.usedNative})"
        )
    }
}
