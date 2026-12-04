package com.example.engine.scripting

import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.CullMode
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.PhysicsBodyType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.physics.ClothPhysicsSolver
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import org.json.JSONObject
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

data class ScriptCommand(
    val op: String,
    val json: JSONObject
)

data class ScriptApplyResult(
    val ok: Boolean,
    val scene: SceneDocument,
    val appliedOps: Int = 0,
    val createdNodes: Int = 0,
    val logs: List<String> = emptyList(),
    val error: String = "",
    val elapsedMs: Long = 0L,
    val usedNativePocketPy: Boolean = false
)

data class ScriptTemplate(
    val id: String,
    val title: String,
    val badge: String,
    val description: String,
    val code: String
)

object DraftRigScriptTemplates {

    val ALL: List<ScriptTemplate> = listOf(
        ScriptTemplate(
            id = "mountain_terrain",
            title = "Mountain Terrain",
            badge = "Noise",
            description = "Procedural fBm mountain landscape + summit flag + pines",
            code = """
import dpy

dpy.add_terrain("Alpine_Ridge", size=18.0, height=3.8, seed=42, resolution=26, color="#4D7C52")
dpy.scatter("cone", "Pine", count=18, radius=7.5, seed=11, minScale=0.55, maxScale=1.15, color="#1B5E20")
dpy.add_cloth("flag", "Summit_Flag", x=0.0, y=3.6, z=0.0, wind=5.5)
print("Generated procedural mountain + 18 pines + summit flag")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "temple_pillar_ring",
            title = "Temple Pillar Ring",
            badge = "Arch",
            description = "Radial temple colonnade with golden roof ring and banner",
            code = """
import dpy

dpy.add_primitive("cylinder", "Temple_Plinth", x=0.0, y=0.25, z=0.0, sx=6.2, sy=0.35, sz=6.2, color="#B08D57")
dpy.array_radial("cylinder", "Pillar", count=12, radius=4.6, centerX=0.0, centerY=1.75, centerZ=0.0, sx=0.42, sy=2.1, sz=0.42, color="#D4B483")
dpy.add_primitive("torus", "Crown_Ring", x=0.0, y=3.3, z=0.0, rx=90.0, sx=7.1, sy=7.1, sz=1.2, color="#D4AF37")
dpy.add_primitive("pyramid", "Sanctum_Spire", x=0.0, y=1.35, z=0.0, sx=1.5, sy=2.0, sz=1.5, color="#F59E0B")
dpy.set_material("Sanctum_Spire", color="#F59E0B", metallic=0.82, roughness=0.22)
dpy.add_cloth("flag", "Temple_Banner", x=0.0, y=2.9, z=0.0, wind=4.2)
print("Built 12-pillar temple colonnade")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "domino_chain",
            title = "Domino Physics Chain",
            badge = "Jolt",
            description = "Linear domino lineup with Jolt rigid-body physics + striker ball",
            code = """
import dpy

dpy.add_primitive("plane", "Domino_Floor", x=0.0, y=0.0, z=0.0, sx=6.0, sy=1.0, sz=4.0, color="#334155")
dpy.set_physics("Domino_Floor", dynamic=False, mass=0.0, bounciness=0.2)

for i in range(10):
    name = f"Domino_{i + 1}"
    dpy.add_primitive("cube", name, x=-4.5 + i * 1.0, y=0.9, z=0.0, sx=0.22, sy=1.8, sz=0.85, color="#F97316")
    dpy.set_physics(name, dynamic=True, mass=1.2, bounciness=0.25)

dpy.add_primitive("sphere", "Striker_Ball", x=-6.0, y=1.5, z=0.0, sx=0.75, sy=0.75, sz=0.75, color="#38BDF8")
dpy.set_physics("Striker_Ball", dynamic=True, mass=3.5, bounciness=0.6)
print("Ready! Tap Physics -> Bake Jolt to simulate dominoes")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "spiral_staircase",
            title = "Spiral Staircase",
            badge = "Math",
            description = "Helical procedural steps using sin/cos + custom crystal mesh",
            code = """
import dpy
import math

dpy.add_primitive("cylinder", "Central_Axis", x=0.0, y=2.8, z=0.0, sx=0.5, sy=4.2, sz=0.5, color="#64748B")
for i in range(20):
    angle = i * 0.35
    x = math.cos(angle) * 2.1
    z = math.sin(angle) * 2.1
    y = 0.25 + i * 0.26
    deg = -angle * 57.2958
    dpy.add_primitive("cube", f"Step_{i + 1}", x=x, y=y, z=z, ry=deg, sx=1.6, sy=0.16, sz=0.65, color="#CBD5E1")

verts = [[0.0, 6.9, 0.0], [0.6, 5.9, 0.0], [0.0, 5.9, 0.6], [-0.6, 5.9, 0.0], [0.0, 5.9, -0.6], [0.0, 5.2, 0.0]]
faces = [[0, 1, 2], [0, 2, 3], [0, 3, 4], [0, 4, 1], [5, 2, 1], [5, 3, 2], [5, 4, 3], [5, 1, 4]]
dpy.create_mesh("Apex_Crystal", verts, faces, color="#38BDF8")
print("Built 20-step spiral staircase + custom diamond crystal")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "orbit_cinema_shot",
            title = "Orbit Cinema Shot",
            badge = "Director",
            description = "Hero monolith + orbiting director camera with Look-At & shake",
            code = """
import dpy

dpy.add_primitive("torus", "Hero_Artifact", x=0.0, y=1.6, z=0.0, rx=30.0, sx=1.5, sy=1.5, sz=1.5, color="#F59E0B")
dpy.set_material("Hero_Artifact", color="#F59E0B", metallic=0.88, roughness=0.18)
dpy.array_radial("cube", "Accent", count=8, radius=3.8, centerX=0.0, centerY=0.5, centerZ=0.0, sx=0.45, sy=1.0, sz=0.45, color="#6366F1")

dpy.add_camera("Orbit_Cam", x=6.5, y=2.6, z=0.0, fov=40.0)
dpy.animate_orbit("Orbit_Cam", centerX=0.0, centerY=2.4, centerZ=0.0, radius=6.5, startFrame=0, endFrame=120, loops=1.0)
dpy.camera_look_at("Orbit_Cam", "Hero_Artifact", follow=False)
dpy.camera_shake("Orbit_Cam", preset="handheld", intensity=0.22)
dpy.camera_cut(frame=0, camName="Orbit_Cam", blendFrames=0)
print("Orbit cinema camera rigged for 120 frames")
            """.trimIndent()
        ),
        ScriptTemplate(
            id = "forest_prop_scatter",
            title = "Forest Prop Scatter",
            badge = "Instanced",
            description = "GPU-instancing friendly seeded forest canopy + boulders",
            code = """
import dpy

dpy.add_terrain("Forest_Floor", size=22.0, height=1.2, seed=9, resolution=20, color="#3F6212")
dpy.scatter("cone", "Canopy", count=32, radius=9.5, seed=7, minScale=0.75, maxScale=1.75, color="#15803D")
dpy.scatter("sphere", "Boulder", count=14, radius=9.0, seed=19, minScale=0.35, maxScale=0.85, color="#64748B")
print("Scattered 32 instanced trees + 14 boulders")
            """.trimIndent()
        )
    )
}

/**
 * Atomic procedural 3D command executor for DraftRig 3D's offline Python (`dpy`) sandbox.
 * Applies validated JSON commands emitted by PocketPy (or JVM fallback) to a [SceneDocument]
 * in a single atomic pass so 1-tap Undo reverts the entire script cleanly.
 */
object DraftRigScriptEngine {

    private const val MAX_ARRAY_COUNT = 128
    private const val MAX_SCATTER_COUNT = 200
    private const val MAX_TERRAIN_RES = 48
    private const val MIN_TERRAIN_RES = 4
    private const val MAX_ORBIT_SAMPLES = 96

    fun runScript(
        scene: SceneDocument,
        sourceCode: String,
        maxCommands: Int = NativePythonBridge.MAX_SCRIPT_COMMANDS,
        timeoutMs: Long = NativePythonBridge.DEFAULT_TIMEOUT_MS
    ): ScriptApplyResult {
        val exec = NativePythonBridge.execute(
            sourceCode = sourceCode,
            maxCommands = maxCommands,
            timeoutMs = timeoutMs
        )
        if (!exec.ok) {
            return ScriptApplyResult(
                ok = false,
                scene = scene,
                appliedOps = 0,
                createdNodes = 0,
                logs = exec.logs,
                error = exec.error.ifBlank { "Python script execution failed." },
                elapsedMs = exec.elapsedMs,
                usedNativePocketPy = exec.usedNativePocketPy
            )
        }

        val parsed = exec.commands.map { json ->
            ScriptCommand(op = json.optString("op", ""), json = json)
        }
        val applied = applyCommands(scene, parsed)
        return applied.copy(
            logs = exec.logs,
            elapsedMs = exec.elapsedMs,
            usedNativePocketPy = exec.usedNativePocketPy
        )
    }

    fun applyCommands(
        scene: SceneDocument,
        commands: List<ScriptCommand>
    ): ScriptApplyResult {
        if (commands.size > NativePythonBridge.MAX_SCRIPT_COMMANDS) {
            return ScriptApplyResult(
                ok = false,
                scene = scene,
                error = "Command limit exceeded (max ${NativePythonBridge.MAX_SCRIPT_COMMANDS} ops)."
            )
        }

        val nodes = scene.nodes.toMutableList()
        val keyframes = scene.timeline.keyframes.toMutableList()
        val cameraCuts = scene.timeline.cameraCuts.toMutableList()
        var totalFrames = scene.timeline.totalFrames
        var createdNodes = 0

        fun findNodeIndex(nameOrId: String): Int {
            val trimmed = nameOrId.trim()
            if (trimmed.isEmpty()) return -1
            val exact = nodes.indexOfLast { it.name == trimmed || it.id == trimmed }
            if (exact >= 0) return exact
            return nodes.indexOfLast { it.name.equals(trimmed, ignoreCase = true) }
        }

        fun findCameraIndex(camName: String): Int {
            val trimmed = camName.trim()
            if (trimmed.isNotEmpty()) {
                val exact = nodes.indexOfLast {
                    it.nodeType == NodeType.CAMERA && (it.name == trimmed || it.id == trimmed)
                }
                if (exact >= 0) return exact
                val ci = nodes.indexOfLast {
                    it.nodeType == NodeType.CAMERA && it.name.equals(trimmed, ignoreCase = true)
                }
                if (ci >= 0) return ci
            }
            return nodes.indexOfFirst { it.nodeType == NodeType.CAMERA && it.camera?.isActive == true }
                .takeIf { it >= 0 }
                ?: nodes.indexOfFirst { it.nodeType == NodeType.CAMERA }
        }

        fun uniqueName(base: String): String {
            val clean = base.trim().ifBlank { "ScriptObject" }
            if (nodes.none { it.name == clean }) return clean
            var suffix = 2
            while (nodes.any { it.name == "${clean}_$suffix" }) suffix++
            return "${clean}_$suffix"
        }

        fun upsertPositionKeyframe(nodeId: String, frame: Int, pos: Vec3, interp: InterpolationType) {
            val safeFrame = frame.coerceIn(0, 6000)
            if (safeFrame > totalFrames) totalFrames = safeFrame
            keyframes.removeAll {
                it.targetNodeId == nodeId &&
                    it.targetBoneId == null &&
                    it.frame == safeFrame &&
                    it.property == KeyframeProperty.POSITION
            }
            keyframes.add(
                Keyframe(
                    targetNodeId = nodeId,
                    frame = safeFrame,
                    property = KeyframeProperty.POSITION,
                    vec3Value = pos,
                    interpolation = interp
                )
            )
        }

        return try {
            for (cmd in commands) {
                val j = cmd.json
                when (cmd.op) {
                    "add_primitive" -> {
                        val kind = parsePrimitiveKind(j.optString("kind", "cube"))
                        val rawName = j.optString("name", "")
                        val nodeName = if (rawName.isBlank()) uniqueName(kind.label) else rawName.trim()
                        val color = parseColorHex(j.optString("color", "#38BDF8"))
                        val mesh = PrimitiveMeshFactory.createPrimitive(kind)
                        val node = SceneNode(
                            name = nodeName,
                            nodeType = NodeType.MESH,
                            primitiveKind = kind,
                            transform = Transform3D(
                                position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f)),
                                rotation = Vec3(j.optFloat("rx", 0f), j.optFloat("ry", 0f), j.optFloat("rz", 0f)),
                                scale = Vec3(
                                    j.optFloat("sx", 1f).coerceIn(0.01f, 200f),
                                    j.optFloat("sy", 1f).coerceIn(0.01f, 200f),
                                    j.optFloat("sz", 1f).coerceIn(0.01f, 200f)
                                )
                            ),
                            mesh = mesh,
                            material = MaterialData(name = "$nodeName Mat", baseColor = color)
                        )
                        nodes.add(node)
                        createdNodes++
                    }

                    "add_camera" -> {
                        val rawName = j.optString("name", "Script Cam")
                        val camName = rawName.trim().ifBlank { uniqueName("Camera") }
                        val fov = j.optFloat("fov", 45f).coerceIn(15f, 120f)
                        val camNode = SceneNode(
                            name = camName,
                            nodeType = NodeType.CAMERA,
                            primitiveKind = PrimitiveKind.CUSTOM,
                            transform = Transform3D(
                                position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 2f), j.optFloat("z", 6f))
                            ),
                            camera = CameraData(fov = fov, isActive = true)
                        )
                        nodes.add(camNode)
                        createdNodes++
                    }

                    "create_mesh" -> {
                        val name = j.optString("name", "CustomMesh").trim().ifBlank { uniqueName("CustomMesh") }
                        val color = parseColorHex(j.optString("color", "#38BDF8"))
                        val vertsJson = j.optJSONArray("vertices")
                            ?: throw IllegalArgumentException("create_mesh requires a 'vertices' array.")
                        val facesJson = j.optJSONArray("faces")
                            ?: throw IllegalArgumentException("create_mesh requires a 'faces' array.")

                        val verts = ArrayList<Vec3>(vertsJson.length())
                        for (i in 0 until vertsJson.length()) {
                            val v = vertsJson.optJSONArray(i)
                                ?: throw IllegalArgumentException("Vertex $i must be [x, y, z].")
                            if (v.length() < 3) throw IllegalArgumentException("Vertex $i needs 3 coordinates.")
                            verts.add(
                                Vec3(
                                    safeFinite(v.optDouble(0, 0.0)),
                                    safeFinite(v.optDouble(1, 0.0)),
                                    safeFinite(v.optDouble(2, 0.0))
                                )
                            )
                        }

                        val faces = ArrayList<IntArray>(facesJson.length())
                        for (i in 0 until facesJson.length()) {
                            val f = facesJson.optJSONArray(i)
                                ?: throw IllegalArgumentException("Face $i must be an index array.")
                            if (f.length() < 3) throw IllegalArgumentException("Face $i needs at least 3 indices.")
                            val poly = IntArray(f.length()) { k -> f.optInt(k, -1) }
                            faces.add(poly)
                        }

                        val mesh = buildCustomMesh(verts, faces)
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                mesh = mesh,
                                material = MaterialData(
                                    name = "$name Mat",
                                    baseColor = color,
                                    cullMode = CullMode.NONE
                                )
                            )
                        )
                        createdNodes++
                    }

                    "add_terrain" -> {
                        val name = j.optString("name", "Terrain").trim().ifBlank { uniqueName("Terrain") }
                        val size = j.optFloat("size", 16f).coerceIn(2f, 120f)
                        val height = j.optFloat("height", 3.5f).coerceIn(0.05f, 40f)
                        val seed = j.optInt("seed", 42)
                        val resolution = j.optInt("resolution", 24).coerceIn(MIN_TERRAIN_RES, MAX_TERRAIN_RES)
                        val color = parseColorHex(j.optString("color", "#4D7C52"))

                        val terrainMesh = generateProceduralTerrainMesh(
                            size = size,
                            height = height,
                            seed = seed,
                            resolution = resolution,
                            baseColorHex = color
                        )
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.CUSTOM,
                                mesh = terrainMesh,
                                material = MaterialData(
                                    name = "$name Terrain",
                                    baseColor = color,
                                    roughness = 0.82f,
                                    metallic = 0.02f,
                                    cullMode = CullMode.NONE
                                )
                            )
                        )
                        createdNodes++
                    }

                    "array_linear" -> {
                        val kind = parsePrimitiveKind(j.optString("kind", "cube"))
                        val prefix = j.optString("prefix", "Item").trim().ifBlank { "Item" }
                        val count = j.optInt("count", 5).coerceIn(1, MAX_ARRAY_COUNT)
                        val startX = j.optFloat("startX", 0f)
                        val startY = j.optFloat("startY", 0.5f)
                        val startZ = j.optFloat("startZ", 0f)
                        val stepX = j.optFloat("stepX", 1.5f)
                        val stepY = j.optFloat("stepY", 0f)
                        val stepZ = j.optFloat("stepZ", 0f)
                        val rotStepY = j.optFloat("rotStepY", 0f)
                        val sx = j.optFloat("sx", 1f).coerceIn(0.01f, 100f)
                        val sy = j.optFloat("sy", 1f).coerceIn(0.01f, 100f)
                        val sz = j.optFloat("sz", 1f).coerceIn(0.01f, 100f)
                        val color = parseColorHex(j.optString("color", "#38BDF8"))

                        // Share one MeshData across all array nodes for GPU instancing batching
                        val sharedMesh = PrimitiveMeshFactory.createPrimitive(kind)
                        val sharedMat = MaterialData(name = "$prefix Mat", baseColor = color)
                        for (i in 0 until count) {
                            nodes.add(
                                SceneNode(
                                    name = "${prefix}_${i + 1}",
                                    nodeType = NodeType.MESH,
                                    primitiveKind = kind,
                                    transform = Transform3D(
                                        position = Vec3(startX + i * stepX, startY + i * stepY, startZ + i * stepZ),
                                        rotation = Vec3(0f, i * rotStepY, 0f),
                                        scale = Vec3(sx, sy, sz)
                                    ),
                                    mesh = sharedMesh,
                                    material = sharedMat
                                )
                            )
                            createdNodes++
                        }
                    }

                    "array_radial" -> {
                        val kind = parsePrimitiveKind(j.optString("kind", "cylinder"))
                        val prefix = j.optString("prefix", "Pillar").trim().ifBlank { "Pillar" }
                        val count = j.optInt("count", 8).coerceIn(1, MAX_ARRAY_COUNT)
                        val radius = j.optFloat("radius", 5f).coerceIn(0.1f, 100f)
                        val centerX = j.optFloat("centerX", 0f)
                        val centerY = j.optFloat("centerY", 0f)
                        val centerZ = j.optFloat("centerZ", 0f)
                        val sx = j.optFloat("sx", 0.5f).coerceIn(0.01f, 100f)
                        val sy = j.optFloat("sy", 2.5f).coerceIn(0.01f, 100f)
                        val sz = j.optFloat("sz", 0.5f).coerceIn(0.01f, 100f)
                        val color = parseColorHex(j.optString("color", "#D4AF37"))

                        val sharedMesh = PrimitiveMeshFactory.createPrimitive(kind)
                        val sharedMat = MaterialData(name = "$prefix Mat", baseColor = color)
                        for (i in 0 until count) {
                            val angle = (2.0 * PI * i) / count.toDouble()
                            val px = centerX + (cos(angle) * radius).toFloat()
                            val pz = centerZ + (sin(angle) * radius).toFloat()
                            val rotY = (-angle * 180.0 / PI).toFloat()
                            nodes.add(
                                SceneNode(
                                    name = "${prefix}_${i + 1}",
                                    nodeType = NodeType.MESH,
                                    primitiveKind = kind,
                                    transform = Transform3D(
                                        position = Vec3(px, centerY, pz),
                                        rotation = Vec3(0f, rotY, 0f),
                                        scale = Vec3(sx, sy, sz)
                                    ),
                                    mesh = sharedMesh,
                                    material = sharedMat
                                )
                            )
                            createdNodes++
                        }
                    }

                    "scatter" -> {
                        val kind = parsePrimitiveKind(j.optString("kind", "cone"))
                        val prefix = j.optString("prefix", "Prop").trim().ifBlank { "Prop" }
                        val count = j.optInt("count", 20).coerceIn(1, MAX_SCATTER_COUNT)
                        val radius = j.optFloat("radius", 10f).coerceIn(0.2f, 120f)
                        val seed = j.optInt("seed", 7)
                        val minScale = j.optFloat("minScale", 0.7f).coerceIn(0.05f, 50f)
                        val maxScale = j.optFloat("maxScale", 1.6f).coerceIn(minScale, 50f)
                        val color = parseColorHex(j.optString("color", "#2E7D32"))

                        val sharedMesh = PrimitiveMeshFactory.createPrimitive(kind)
                        val sharedMat = MaterialData(name = "$prefix Mat", baseColor = color)
                        val rng = DeterministicRng(seed.toLong())

                        for (i in 0 until count) {
                            val dist = sqrt(rng.nextFloat()) * radius
                            val theta = rng.nextFloat() * (2f * PI.toFloat())
                            val px = cos(theta) * dist
                            val pz = sin(theta) * dist
                            val sc = minScale + rng.nextFloat() * (maxScale - minScale)
                            val yaw = rng.nextFloat() * 360f
                            val yOffset = sc * 0.55f
                            nodes.add(
                                SceneNode(
                                    name = "${prefix}_${i + 1}",
                                    nodeType = NodeType.MESH,
                                    primitiveKind = kind,
                                    transform = Transform3D(
                                        position = Vec3(px, yOffset, pz),
                                        rotation = Vec3(0f, yaw, 0f),
                                        scale = Vec3(sc, sc, sc)
                                    ),
                                    mesh = sharedMesh,
                                    material = sharedMat
                                )
                            )
                            createdNodes++
                        }
                    }

                    "move" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            nodes[idx] = n.copy(
                                transform = n.transform.copy(
                                    position = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                                )
                            )
                        }
                    }

                    "rotate" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            nodes[idx] = n.copy(
                                transform = n.transform.copy(
                                    rotation = Vec3(j.optFloat("rx", 0f), j.optFloat("ry", 0f), j.optFloat("rz", 0f))
                                )
                            )
                        }
                    }

                    "scale" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            nodes[idx] = n.copy(
                                transform = n.transform.copy(
                                    scale = Vec3(
                                        j.optFloat("sx", 1f).coerceIn(0.01f, 200f),
                                        j.optFloat("sy", 1f).coerceIn(0.01f, 200f),
                                        j.optFloat("sz", 1f).coerceIn(0.01f, 200f)
                                    )
                                )
                            )
                        }
                    }

                    "delete" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val removedId = nodes.removeAt(idx).id
                            keyframes.removeAll { it.targetNodeId == removedId }
                            cameraCuts.removeAll { it.cameraNodeId == removedId }
                        }
                    }

                    "set_material" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val color = parseColorHex(j.optString("color", "#38BDF8"))
                            val metallic = j.optFloat("metallic", n.material.metallic).coerceIn(0f, 1f)
                            val roughness = j.optFloat("roughness", n.material.roughness).coerceIn(0.04f, 1f)
                            nodes[idx] = n.copy(
                                material = n.material.copy(
                                    baseColor = color,
                                    metallic = metallic,
                                    roughness = roughness
                                )
                            )
                        }
                    }

                    "set_physics" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val n = nodes[idx]
                            val dynamic = j.optBoolean("dynamic", true)
                            val mass = j.optFloat("mass", 1f).coerceIn(0.05f, 500f)
                            val bounciness = j.optFloat("bounciness", 0.45f).coerceIn(0f, 1f)
                            nodes[idx] = n.copy(
                                physics = (n.physics ?: PhysicsBodyData()).copy(
                                    enabled = true,
                                    bodyType = if (dynamic) PhysicsBodyType.DYNAMIC else PhysicsBodyType.STATIC,
                                    mass = mass,
                                    bounciness = bounciness
                                )
                            )
                        }
                    }

                    "add_cloth" -> {
                        val preset = parseClothPreset(j.optString("preset", "flag"))
                        val name = j.optString("name", preset.label).trim().ifBlank { uniqueName(preset.label) }
                        val x = j.optFloat("x", 0f)
                        val y = j.optFloat("y", 2.5f)
                        val z = j.optFloat("z", 0f)
                        val wind = j.optFloat("wind", preset.defaultWind).coerceIn(0f, 25f)

                        val clothMesh = ClothPhysicsSolver.createClothMesh(
                            preset = preset,
                            width = preset.defaultWidth,
                            height = preset.defaultHeight
                        )
                        nodes.add(
                            SceneNode(
                                name = name,
                                nodeType = NodeType.MESH,
                                primitiveKind = PrimitiveKind.PLANE,
                                transform = Transform3D(position = Vec3(x, y, z)),
                                mesh = clothMesh,
                                material = MaterialData(
                                    name = "$name Cloth",
                                    baseColor = preset.defaultColorHex,
                                    roughness = 0.72f,
                                    metallic = 0.04f,
                                    cullMode = CullMode.NONE
                                ),
                                cloth = ClothSimConfig(
                                    preset = preset,
                                    windStrength = wind
                                )
                            )
                        )
                        createdNodes++
                    }

                    "keyframe" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val nodeId = nodes[idx].id
                            val frame = j.optInt("frame", 0)
                            val pos = Vec3(j.optFloat("x", 0f), j.optFloat("y", 0f), j.optFloat("z", 0f))
                            upsertPositionKeyframe(nodeId, frame, pos, InterpolationType.EASE_IN_OUT)
                        }
                    }

                    "animate_orbit" -> {
                        val idx = findNodeIndex(j.optString("name", ""))
                        if (idx >= 0) {
                            val nodeId = nodes[idx].id
                            val cx = j.optFloat("centerX", 0f)
                            val cy = j.optFloat("centerY", 1.5f)
                            val cz = j.optFloat("centerZ", 0f)
                            val radius = j.optFloat("radius", 6f).coerceIn(0.1f, 200f)
                            val startFrame = j.optInt("startFrame", 0).coerceIn(0, 5990)
                            val endFrame = j.optInt("endFrame", 120).coerceIn(startFrame + 2, 6000)
                            val loops = j.optFloat("loops", 1f).coerceIn(-10f, 10f)

                            val span = endFrame - startFrame
                            val desiredSegments = max(8, min(MAX_ORBIT_SAMPLES, (kotlin.math.abs(loops) * 24f).toInt().coerceAtLeast(12)))
                            val segments = min(span, desiredSegments).coerceAtLeast(4)

                            for (s in 0..segments) {
                                val t = s.toFloat() / segments.toFloat()
                                val frame = startFrame + kotlin.math.round(t * span).toInt()
                                val angle = (2.0 * PI * loops.toDouble() * t.toDouble())
                                val ox = cx + (cos(angle) * radius).toFloat()
                                val oz = cz + (sin(angle) * radius).toFloat()
                                upsertPositionKeyframe(nodeId, frame, Vec3(ox, cy, oz), InterpolationType.LINEAR)
                            }
                            // Sync rest position to start of orbit
                            nodes[idx] = nodes[idx].copy(
                                transform = nodes[idx].transform.copy(
                                    position = Vec3(cx + radius, cy, cz)
                                )
                            )
                        }
                    }

                    "camera_look_at" -> {
                        val camIdx = findCameraIndex(j.optString("camName", ""))
                        val targetIdx = findNodeIndex(j.optString("targetName", ""))
                        if (camIdx >= 0 && targetIdx >= 0) {
                            val camNode = nodes[camIdx]
                            val camData = camNode.camera ?: CameraData()
                            val follow = j.optBoolean("follow", false)
                            nodes[camIdx] = camNode.copy(
                                camera = camData.copy(
                                    lookAtTargetNodeId = nodes[targetIdx].id,
                                    followTargetOffset = follow
                                )
                            )
                        }
                    }

                    "camera_shake" -> {
                        val camIdx = findCameraIndex(j.optString("camName", ""))
                        if (camIdx >= 0) {
                            val camNode = nodes[camIdx]
                            val camData = camNode.camera ?: CameraData()
                            val preset = parseCameraShakePreset(j.optString("preset", "handheld"))
                            val intensity = j.optFloat("intensity", 0.5f).coerceIn(0f, 2f)
                            nodes[camIdx] = camNode.copy(
                                camera = camData.copy(
                                    shakePreset = preset,
                                    shakeIntensity = intensity
                                )
                            )
                        }
                    }

                    "camera_cut" -> {
                        val camIdx = findCameraIndex(j.optString("camName", ""))
                        if (camIdx >= 0) {
                            val camNode = nodes[camIdx]
                            val frame = j.optInt("frame", 0).coerceIn(0, 6000)
                            val blend = j.optInt("blendFrames", 0).coerceIn(0, 120)
                            if (frame > totalFrames) totalFrames = frame
                            cameraCuts.removeAll { it.frame == frame }
                            cameraCuts.add(
                                CameraCutMarker(
                                    id = UUID.randomUUID().toString(),
                                    frame = frame,
                                    cameraNodeId = camNode.id,
                                    blendFrames = blend,
                                    label = camNode.name
                                )
                            )
                            cameraCuts.sortBy { it.frame }
                        }
                    }

                    else -> {
                        throw IllegalArgumentException("Unsupported dpy command: '${cmd.op}'")
                    }
                }
            }

            val updatedScene = scene.copy(
                nodes = nodes,
                timeline = scene.timeline.copy(
                    totalFrames = totalFrames,
                    keyframes = keyframes,
                    cameraCuts = cameraCuts
                ),
                updatedAt = System.currentTimeMillis()
            )
            ScriptApplyResult(
                ok = true,
                scene = updatedScene,
                appliedOps = commands.size,
                createdNodes = createdNodes
            )
        } catch (t: Throwable) {
            ScriptApplyResult(
                ok = false,
                scene = scene,
                appliedOps = 0,
                createdNodes = 0,
                error = t.message ?: "Failed to apply script commands."
            )
        }
    }

    /**
     * Builds a custom indexed triangle mesh from arbitrary polygon faces (triangles, quads, or n-gons)
     * with polygon fan triangulation and smooth area-weighted vertex normals.
     */
    fun buildCustomMesh(vertices: List<Vec3>, faces: List<IntArray>): MeshData {
        require(vertices.isNotEmpty()) { "Custom mesh must contain at least 1 vertex." }
        require(faces.isNotEmpty()) { "Custom mesh must contain at least 1 face." }

        val vCount = vertices.size
        val triList = ArrayList<Int>(faces.size * 3)
        for (face in faces) {
            require(face.size >= 3) { "Each face must have at least 3 vertex indices." }
            for (idx in face) {
                require(idx in 0 until vCount) { "Face vertex index $idx out of bounds (0..${vCount - 1})." }
            }
            val i0 = face[0]
            for (k in 1 until face.size - 1) {
                triList.add(i0)
                triList.add(face[k])
                triList.add(face[k + 1])
            }
        }
        require(triList.size >= 3) { "Custom mesh produced zero triangles." }

        val vertArr = FloatArray(vCount * 3)
        val normArr = FloatArray(vCount * 3)
        val uvArr = FloatArray(vCount * 2)

        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (i in 0 until vCount) {
            val v = vertices[i]
            vertArr[i * 3] = v.x
            vertArr[i * 3 + 1] = v.y
            vertArr[i * 3 + 2] = v.z
            if (v.x < minX) minX = v.x
            if (v.x > maxX) maxX = v.x
            if (v.z < minZ) minZ = v.z
            if (v.z > maxZ) maxZ = v.z
        }

        val spanX = (maxX - minX).takeIf { it > 1e-4f } ?: 1f
        val spanZ = (maxZ - minZ).takeIf { it > 1e-4f } ?: 1f
        for (i in 0 until vCount) {
            uvArr[i * 2] = (vertices[i].x - minX) / spanX
            uvArr[i * 2 + 1] = (vertices[i].z - minZ) / spanZ
        }

        val indices = IntArray(triList.size) { triList[it] }
        accumulateSmoothNormals(vertArr, indices, normArr)

        return MeshData(
            vertices = vertArr,
            normals = normArr,
            uvs = uvArr,
            indices = indices
        )
    }

    /**
     * Generates a deterministic 2D multi-octave fBm value-noise procedural terrain [MeshData]
     * with smooth area-weighted normals and subtle elevation-tinted vertex colors.
     */
    fun generateProceduralTerrainMesh(
        size: Float,
        height: Float,
        seed: Int,
        resolution: Int,
        baseColorHex: Long = 0xFF4D7C52
    ): MeshData {
        val safeRes = resolution.coerceIn(MIN_TERRAIN_RES, MAX_TERRAIN_RES)
        val gridCols = safeRes + 1
        val vCount = gridCols * gridCols
        val vertices = FloatArray(vCount * 3)
        val normals = FloatArray(vCount * 3)
        val uvs = FloatArray(vCount * 2)
        val colors = FloatArray(vCount * 3)

        val baseR = ((baseColorHex shr 16) and 0xFF) / 255f
        val baseG = ((baseColorHex shr 8) and 0xFF) / 255f
        val baseB = (baseColorHex and 0xFF) / 255f

        val halfSize = size * 0.5f
        val invRes = 1f / safeRes.toFloat()

        for (rz in 0..safeRes) {
            val v = rz * invRes
            val wz = -halfSize + v * size
            for (rx in 0..safeRes) {
                val u = rx * invRes
                val wx = -halfSize + u * size

                val nx = u * 3.4f + (seed % 97) * 0.13f
                val nz = v * 3.4f + (seed % 53) * 0.19f
                val fbm = sampleFbm2D(nx, nz, seed)

                // Soft central ridge shaping so edges blend cleanly toward studio ground
                val dx = (u - 0.5f) * 2f
                val dz = (v - 0.5f) * 2f
                val radial = (1f - (dx * dx + dz * dz) * 0.35f).coerceIn(0.25f, 1f)
                val wy = (fbm * radial * height).coerceAtLeast(0f)

                val idx = rz * gridCols + rx
                vertices[idx * 3] = wx
                vertices[idx * 3 + 1] = wy
                vertices[idx * 3 + 2] = wz
                uvs[idx * 2] = u
                uvs[idx * 2 + 1] = v

                val elevNorm = (wy / height.coerceAtLeast(0.01f)).coerceIn(0f, 1f)
                val shade = 0.72f + elevNorm * 0.45f
                val snow = ((elevNorm - 0.72f) / 0.28f).coerceIn(0f, 1f)
                colors[idx * 3] = (baseR * shade * (1f - snow) + 0.94f * snow).coerceIn(0f, 1f)
                colors[idx * 3 + 1] = (baseG * shade * (1f - snow) + 0.96f * snow).coerceIn(0f, 1f)
                colors[idx * 3 + 2] = (baseB * shade * (1f - snow) + 0.98f * snow).coerceIn(0f, 1f)
            }
        }

        val triCount = safeRes * safeRes * 2
        val indices = IntArray(triCount * 3)
        var ptr = 0
        for (rz in 0 until safeRes) {
            for (rx in 0 until safeRes) {
                val i00 = rz * gridCols + rx
                val i10 = i00 + 1
                val i01 = i00 + gridCols
                val i11 = i01 + 1

                indices[ptr++] = i00
                indices[ptr++] = i01
                indices[ptr++] = i10

                indices[ptr++] = i10
                indices[ptr++] = i01
                indices[ptr++] = i11
            }
        }

        accumulateSmoothNormals(vertices, indices, normals)

        return MeshData(
            vertices = vertices,
            normals = normals,
            uvs = uvs,
            indices = indices,
            colors = colors,
            useVertexColors = true
        )
    }

    private fun accumulateSmoothNormals(
        vertices: FloatArray,
        indices: IntArray,
        outNormals: FloatArray
    ) {
        outNormals.fill(0f)
        var i = 0
        while (i + 2 < indices.size) {
            val a = indices[i] * 3
            val b = indices[i + 1] * 3
            val c = indices[i + 2] * 3
            val abx = vertices[b] - vertices[a]
            val aby = vertices[b + 1] - vertices[a + 1]
            val abz = vertices[b + 2] - vertices[a + 2]
            val acx = vertices[c] - vertices[a]
            val acy = vertices[c + 1] - vertices[a + 1]
            val acz = vertices[c + 2] - vertices[a + 2]

            val nx = aby * acz - abz * acy
            val ny = abz * acx - abx * acz
            val nz = abx * acy - aby * acx

            outNormals[a] += nx; outNormals[a + 1] += ny; outNormals[a + 2] += nz
            outNormals[b] += nx; outNormals[b + 1] += ny; outNormals[b + 2] += nz
            outNormals[c] += nx; outNormals[c + 1] += ny; outNormals[c + 2] += nz
            i += 3
        }

        val vCount = vertices.size / 3
        for (v in 0 until vCount) {
            val base = v * 3
            val nx = outNormals[base]
            val ny = outNormals[base + 1]
            val nz = outNormals[base + 2]
            val len = sqrt(nx * nx + ny * ny + nz * nz)
            if (len > 1e-6f && len.isFinite()) {
                val inv = 1f / len
                outNormals[base] = nx * inv
                outNormals[base + 1] = ny * inv
                outNormals[base + 2] = nz * inv
            } else {
                outNormals[base] = 0f
                outNormals[base + 1] = 1f
                outNormals[base + 2] = 0f
            }
        }
    }

    private fun sampleFbm2D(x: Float, z: Float, seed: Int): Float {
        var freq = 1f
        var amp = 0.55f
        var sum = 0f
        var norm = 0f
        for (oct in 0 until 4) {
            sum += valueNoise2D(x * freq, z * freq, seed + oct * 1013) * amp
            norm += amp
            freq *= 2.05f
            amp *= 0.48f
        }
        return if (norm > 0f) sum / norm else 0f
    }

    private fun valueNoise2D(x: Float, z: Float, seed: Int): Float {
        val ix = floor(x).toInt()
        val iz = floor(z).toInt()
        val fx = x - ix
        val fz = z - iz
        val sx = fx * fx * (3f - 2f * fx)
        val sz = fz * fz * (3f - 2f * fz)

        val v00 = hash2D(ix, iz, seed)
        val v10 = hash2D(ix + 1, iz, seed)
        val v01 = hash2D(ix, iz + 1, seed)
        val v11 = hash2D(ix + 1, iz + 1, seed)

        val nx0 = v00 + (v10 - v00) * sx
        val nx1 = v01 + (v11 - v01) * sx
        return nx0 + (nx1 - nx0) * sz
    }

    private fun hash2D(ix: Int, iz: Int, seed: Int): Float {
        var h = ix * 374761393 + iz * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return (h and 0x7FFFFFFF).toFloat() / Int.MAX_VALUE.toFloat()
    }

    private class DeterministicRng(seed: Long) {
        private var state: Long = (seed xor 0x5DEECE66DL) and ((1L shl 48) - 1L)
        fun nextFloat(): Float {
            state = (state * 0x5DEECE66DL + 0xBL) and ((1L shl 48) - 1L)
            return ((state ushr 24).toInt()).toFloat() / (1 shl 24).toFloat()
        }
    }

    private fun parsePrimitiveKind(raw: String): PrimitiveKind = when (raw.trim().lowercase()) {
        "cube", "box" -> PrimitiveKind.CUBE
        "sphere" -> PrimitiveKind.SPHERE
        "uv_sphere", "uvsphere" -> PrimitiveKind.UV_SPHERE
        "cylinder", "pillar" -> PrimitiveKind.CYLINDER
        "cone" -> PrimitiveKind.CONE
        "pyramid" -> PrimitiveKind.PYRAMID
        "plane", "floor", "quad" -> PrimitiveKind.PLANE
        "torus", "ring" -> PrimitiveKind.TORUS
        "capsule" -> PrimitiveKind.CAPSULE
        "circle", "disc" -> PrimitiveKind.CIRCLE
        else -> PrimitiveKind.CUBE
    }

    private fun parseClothPreset(raw: String): ClothPreset = when (raw.trim().lowercase()) {
        "flag" -> ClothPreset.FLAG
        "curtain" -> ClothPreset.CURTAIN
        "cape" -> ClothPreset.CAPE
        "dupatta", "scarf" -> ClothPreset.DUPATTA
        else -> ClothPreset.FLAG
    }

    private fun parseCameraShakePreset(raw: String): CameraShakePreset = when (raw.trim().lowercase()) {
        "none", "off" -> CameraShakePreset.NONE
        "handheld" -> CameraShakePreset.HANDHELD
        "impact" -> CameraShakePreset.IMPACT
        "earthquake", "quake" -> CameraShakePreset.EARTHQUAKE
        else -> CameraShakePreset.HANDHELD
    }

    private fun parseColorHex(raw: String): Long {
        val trimmed = raw.trim()
        when (trimmed.lowercase()) {
            "red" -> return 0xFFEF4444
            "green" -> return 0xFF22C55E
            "blue" -> return 0xFF3B82F6
            "cyan" -> return 0xFF38BDF8
            "gold" -> return 0xFFD4AF37
            "orange" -> return 0xFFF97316
            "purple" -> return 0xFF8B5CF6
            "white" -> return 0xFFF8FAFC
            "gray", "grey" -> return 0xFF64748B
            "brown" -> return 0xFF92400E
        }
        val hex = trimmed.removePrefix("#").removePrefix("0x").removePrefix("0X")
        val parsed = hex.toLongOrNull(16) ?: return 0xFF38BDF8
        return if (hex.length <= 6) (0xFF000000L or parsed) else parsed
    }

    private fun safeFinite(d: Double): Float =
        if (d.isFinite()) d.toFloat() else 0f

    private fun JSONObject.optFloat(key: String, default: Float): Float {
        val d = optDouble(key, default.toDouble())
        return if (d.isFinite()) d.toFloat() else default
    }
}
