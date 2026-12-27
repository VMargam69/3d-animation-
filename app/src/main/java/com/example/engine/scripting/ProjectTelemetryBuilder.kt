package com.example.engine.scripting

import com.example.data.LibraryAssetEntity
import com.example.engine.animation.AutoRigEngine
import com.example.engine.model.Aabb3D
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class AiPromptMode(val id: String, val label: String, val zipFileName: String) {
    NEW_PROJECT("new_project", "New Project AI", "draftrig-new-project-skill.zip"),
    EXISTING_PROJECT("existing_project", "Edit Current AI", "draftrig-existing-project-skill.zip"),
    CHARACTER_BUILDER("character_builder", "Character AI", "draftrig-character-builder-skill.zip")
}

data class VaultAssetSummary(
    val id: String,
    val name: String,
    val sourceFormat: String,
    val assetCategory: String,
    val vertexCount: Int = 0,
    val boneCount: Int = 0,
    val serializedNodePath: String? = null
) {
    companion object {
        fun fromEntity(entity: LibraryAssetEntity): VaultAssetSummary = VaultAssetSummary(
            id = entity.id,
            name = entity.name,
            sourceFormat = entity.sourceFormat,
            assetCategory = entity.assetCategory,
            vertexCount = entity.vertexCount,
            boneCount = entity.boneCount,
            serializedNodePath = entity.serializedNodePath
        )
    }
}

data class FoldedInstanceGroup(
    val prefix: String,
    val count: Int,
    val sampleName: String,
    val source: String,
    val layer: String,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val minZ: Float,
    val maxZ: Float,
    val avgHeight: Float
)

data class SceneMapBounds(
    val min: Vec3,
    val max: Vec3,
    val width: Float,
    val height: Float,
    val depth: Float,
    val center: Vec3
)

/**
 * Single-Source-of-Truth A-to-Z Project Telemetry & 3-Mode AI Prompt Builder.
 * Shared identically by Quick Copy Prompts, `.md`/`.txt` Prompt Exports, and Agent Skill (.zip) packages.
 * Pure, fast (< 5 ms), strictly Locale.US formatted, with Smart Instance Folding (>= 4).
 */
object ProjectTelemetryBuilder {

    const val MAX_CLIPBOARD_BYTES: Int = 512 * 1024
    const val INSTANCE_FOLD_THRESHOLD: Int = 4

    fun fmt(v: Float): String {
        val safe = if (v.isFinite()) v else 0f
        return String.format(Locale.US, "%.2f", safe)
    }

    fun fmtHex(color: Long): String = String.format(Locale.US, "#%06X", (color and 0xFFFFFFL))

    fun inferNodeSource(node: SceneNode): String = when {
        !node.sourceFormat.isNullOrBlank() && node.sourceFormat.contains("vault", ignoreCase = true) -> "VAULT"
        !node.sourceFormat.isNullOrBlank() -> "IMPORTED"
        else -> "BUILTIN"
    }

    fun computeNodeWorldBounds(node: SceneNode): Aabb3D {
        val pos = node.transform.position
        val sc = node.transform.scale
        val mesh = node.mesh
        if (mesh != null && mesh.vertexCount > 0) {
            val local = mesh.computeLocalBounds()
            val sx = abs(sc.x).coerceAtLeast(0.001f)
            val sy = abs(sc.y).coerceAtLeast(0.001f)
            val sz = abs(sc.z).coerceAtLeast(0.001f)
            return Aabb3D(
                min = Vec3(pos.x + local.min.x * sx, pos.y + local.min.y * sy, pos.z + local.min.z * sz),
                max = Vec3(pos.x + local.max.x * sx, pos.y + local.max.y * sy, pos.z + local.max.z * sz)
            )
        }
        val half = 0.25f
        return Aabb3D(
            min = Vec3(pos.x - half, pos.y - half, pos.z - half),
            max = Vec3(pos.x + half, pos.y + half, pos.z + half)
        )
    }

    fun computeNodeHeightMeters(node: SceneNode): Float {
        val b = computeNodeWorldBounds(node)
        return (b.max.y - b.min.y).coerceAtLeast(0f)
    }

    fun computeSceneMapBounds(scene: SceneDocument): SceneMapBounds {
        val spatialNodes = scene.nodes.filter {
            it.visible && it.nodeType != NodeType.CAMERA && it.nodeType != NodeType.LIGHT
        }
        if (spatialNodes.isEmpty()) {
            return SceneMapBounds(
                min = Vec3(-5f, 0f, -5f),
                max = Vec3(5f, 3f, 5f),
                width = 10f,
                height = 3f,
                depth = 10f,
                center = Vec3(0f, 1.5f, 0f)
            )
        }
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (n in spatialNodes) {
            val b = computeNodeWorldBounds(n)
            minX = min(minX, b.min.x)
            minY = min(minY, b.min.y)
            minZ = min(minZ, b.min.z)
            maxX = max(maxX, b.max.x)
            maxY = max(maxY, b.max.y)
            maxZ = max(maxZ, b.max.z)
        }
        val w = (maxX - minX).coerceAtLeast(1f)
        val h = (maxY - minY).coerceAtLeast(1f)
        val d = (maxZ - minZ).coerceAtLeast(1f)
        return SceneMapBounds(
            min = Vec3(minX, minY, minZ),
            max = Vec3(maxX, maxY, maxZ),
            width = w,
            height = h,
            depth = d,
            center = Vec3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
        )
    }

    /**
     * Compact, token-efficient spatial & grounding audit paired with `00_quad_contact_sheet.jpg`
     * so Vision AIs can spot floating gaps, scale mismatches, and non-parent clipping in one pass.
     */
    fun buildCompactSpatialAudit(scene: SceneDocument): String {
        val meshNodes = scene.nodes.filter { node ->
            if (!node.visible || node.nodeType == NodeType.CAMERA || node.nodeType == NodeType.LIGHT) return@filter false
            if (node.mesh == null) return@filter false
            val b = computeNodeWorldBounds(node)
            val sx = (b.max.x - b.min.x).coerceAtLeast(0f)
            val sy = (b.max.y - b.min.y).coerceAtLeast(0f)
            val sz = (b.max.z - b.min.z).coerceAtLeast(0f)
            // Skip wide flat ground planes so scene bounds and grounding focus on actual props/characters
            !(sy < 0.05f && (sx >= 10f || sz >= 10f))
        }

        val sb = StringBuilder(1024)
        sb.appendLine("=== COMPACT SPATIAL & GROUNDING AUDIT ===")
        if (meshNodes.isEmpty()) {
            sb.appendLine("Meshes: 0 | Tris: 0 | Grounding: EMPTY")
            return sb.toString().trimEnd()
        }

        var totalTris = 0
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        val boundsByNode = ArrayList<Pair<SceneNode, Aabb3D>>(meshNodes.size)

        for (n in meshNodes) {
            val b = computeNodeWorldBounds(n)
            boundsByNode.add(n to b)
            totalTris += n.mesh?.triangleCount ?: 0
            minX = min(minX, b.min.x)
            minY = min(minY, b.min.y)
            minZ = min(minZ, b.min.z)
            maxX = max(maxX, b.max.x)
            maxY = max(maxY, b.max.y)
            maxZ = max(maxZ, b.max.z)
        }

        val width = (maxX - minX).coerceAtLeast(0f)
        val height = (maxY - minY).coerceAtLeast(0f)
        val depth = (maxZ - minZ).coerceAtLeast(0f)
        val grounding = if (minY in -0.05f..0.06f) "GROUNDED" else "ELEVATED (minY=${fmt(minY)}m)"

        sb.appendLine(
            "Meshes: ${meshNodes.size} | Tris: $totalTris | " +
                "Overall: ${fmt(width)}x${fmt(height)}x${fmt(depth)}m | " +
                "Y=[${fmt(minY)}..${fmt(maxY)}] | Status: $grounding"
        )

        val keyNodes = boundsByNode
            .sortedByDescending { (node, b) ->
                val vol = ((b.max.x - b.min.x) * (b.max.y - b.min.y) * (b.max.z - b.min.z)).coerceAtLeast(0f)
                vol + (node.mesh?.triangleCount ?: 0) * 1e-4f
            }
            .take(8)
        sb.appendLine("Key Mesh Bounds (${keyNodes.size}/${meshNodes.size}):")
        for ((node, b) in keyNodes) {
            val w = (b.max.x - b.min.x).coerceAtLeast(0f)
            val h = (b.max.y - b.min.y).coerceAtLeast(0f)
            val d = (b.max.z - b.min.z).coerceAtLeast(0f)
            sb.appendLine(
                "- ${node.name}: size=(${fmt(w)},${fmt(h)},${fmt(d)})m " +
                    "y=[${fmt(b.min.y)}..${fmt(b.max.y)}] z=[${fmt(b.min.z)}..${fmt(b.max.z)}]"
            )
        }

        val overlapMargin = 0.02f
        val overlaps = ArrayList<String>(6)
        outer@ for (i in 0 until boundsByNode.size) {
            val (na, ba) = boundsByNode[i]
            for (j in i + 1 until boundsByNode.size) {
                val (nb, bb) = boundsByNode[j]
                if (na.parentId == nb.id || nb.parentId == na.id) continue
                val ox = min(ba.max.x, bb.max.x) - max(ba.min.x, bb.min.x)
                val oy = min(ba.max.y, bb.max.y) - max(ba.min.y, bb.min.y)
                val oz = min(ba.max.z, bb.max.z) - max(ba.min.z, bb.min.z)
                if (ox > overlapMargin && oy > overlapMargin && oz > overlapMargin) {
                    overlaps.add("${na.name} <-> ${nb.name} (d=${fmt(min(ox, min(oy, oz)))}m)")
                    if (overlaps.size >= 6) break@outer
                }
            }
        }
        if (overlaps.isNotEmpty()) {
            sb.appendLine("Overlap/Protrusion Alerts (${overlaps.size}):")
            for (alert in overlaps) {
                sb.appendLine("  ! $alert")
            }
        } else {
            sb.appendLine("Overlap/Protrusion Alerts: NONE")
        }

        val critique = SceneCraftsmanshipLinter.lint(scene, LintProfile.VISUAL).critiqueText()
        if (critique.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine(critique)
        }

        return sb.toString().trimEnd()
    }

    private val instanceSuffixRegex = Regex("""^(.+?)[_\-\s]#?(\d+)$""")

    private val coreEnvironmentKeywords = listOf(
        "ground", "road", "bank", "river", "terrain", "lake", "pond", "floor", "highway", "street"
    )

    internal fun isCoreEnvironmentNode(node: SceneNode): Boolean {
        if (node.isWaterSurface || node.landscapeConfig != null) return true
        val lower = node.name.trim().lowercase(Locale.US)
        return coreEnvironmentKeywords.any { kw ->
            lower == kw ||
                lower.startsWith("${kw}_") ||
                lower.startsWith("$kw ") ||
                lower.endsWith("_$kw") ||
                lower.contains("_${kw}_")
        }
    }

    internal fun extractFoldPrefix(node: SceneNode): String? {
        if (node.nodeType == NodeType.CAMERA || node.nodeType == NodeType.LIGHT) return null
        if (node.skeleton != null && node.skeleton.bones.isNotEmpty()) return null
        if (isCoreEnvironmentNode(node)) return null
        val m = instanceSuffixRegex.matchEntire(node.name.trim()) ?: return null
        val prefix = m.groupValues[1].trim()
        return if (prefix.length >= 2) prefix else null
    }

    internal fun extractAssemblyPrefix(node: SceneNode): String? {
        if (node.nodeType == NodeType.CAMERA || node.nodeType == NodeType.LIGHT) return null
        if (node.skeleton != null && node.skeleton.bones.isNotEmpty()) return null
        if (isCoreEnvironmentNode(node)) return null
        val trimmed = node.name.trim()
        val sepIdx = trimmed.indexOf('_')
        if (sepIdx < 2 || sepIdx >= trimmed.length - 1) return null
        val prefix = trimmed.substring(0, sepIdx).trim()
        return if (prefix.length >= 2 && prefix.any { it.isLetter() }) prefix else null
    }

    private fun buildFoldedGroup(prefix: String, group: List<SceneNode>): FoldedInstanceGroup {
        var minX = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var sumH = 0f
        for (n in group) {
            val p = n.transform.position
            minX = min(minX, p.x); maxX = max(maxX, p.x)
            minY = min(minY, p.y); maxY = max(maxY, p.y)
            minZ = min(minZ, p.z); maxZ = max(maxZ, p.z)
            sumH += computeNodeHeightMeters(n)
        }
        val first = group.first()
        return FoldedInstanceGroup(
            prefix = prefix,
            count = group.size,
            sampleName = first.name,
            source = inferNodeSource(first),
            layer = first.layerName,
            minX = minX,
            maxX = maxX,
            minY = minY,
            maxY = maxY,
            minZ = minZ,
            maxZ = maxZ,
            avgHeight = sumH / group.size.toFloat()
        )
    }

    /**
     * Separates hero/individual nodes from folded groups (>= 4 instances sharing a numeric suffix
     * OR >= 4 parts sharing a modular assembly `Prefix_*` such as `SUV_*`, `Bridge_*`, `Gas_*`).
     * Never folds the currently selected node, rigged characters, cameras/lights, or core
     * environment surfaces (`Ground*`, `Road*`, `Bank*`, `River*`, `Terrain*`).
     */
    fun partitionWithSmartFolding(
        nodes: List<SceneNode>,
        selectedNodeId: String? = null
    ): Pair<List<SceneNode>, List<FoldedInstanceGroup>> {
        val foldedIds = HashSet<String>()
        val foldedGroups = ArrayList<FoldedInstanceGroup>()

        // Pass 1: Numeric instance suffix folding (e.g., PineTree_01..PineTree_05)
        val numericBuckets = LinkedHashMap<String, MutableList<SceneNode>>()
        for (n in nodes) {
            if (n.id == selectedNodeId) continue
            val prefix = extractFoldPrefix(n) ?: continue
            numericBuckets.getOrPut(prefix) { ArrayList() }.add(n)
        }
        for ((prefix, group) in numericBuckets) {
            if (group.size >= INSTANCE_FOLD_THRESHOLD) {
                group.forEach { foldedIds.add(it.id) }
                foldedGroups.add(buildFoldedGroup(prefix, group))
            }
        }

        // Pass 2: Smart Assembly Prefix Grouping (e.g., SUV_* x22, Bridge_* x13, Gas_* x9)
        val assemblyBuckets = LinkedHashMap<String, MutableList<SceneNode>>()
        for (n in nodes) {
            if (n.id == selectedNodeId || n.id in foldedIds) continue
            val prefix = extractAssemblyPrefix(n) ?: continue
            assemblyBuckets.getOrPut(prefix) { ArrayList() }.add(n)
        }
        for ((prefix, group) in assemblyBuckets) {
            if (group.size >= INSTANCE_FOLD_THRESHOLD) {
                group.forEach { foldedIds.add(it.id) }
                foldedGroups.add(buildFoldedGroup(prefix, group))
            }
        }

        val individual = nodes.filter { it.id !in foldedIds }
        return individual to foldedGroups
    }

    fun inferSpecies(node: SceneNode): String {
        val bones = node.skeleton?.bones ?: return "NONE"
        if (bones.isEmpty()) return "NONE"
        val joined = bones.joinToString(" ") { "${it.id} ${it.name}" }.lowercase(Locale.US)
        return when {
            joined.contains("wing") && joined.contains("tail") -> "DRAGON"
            joined.contains("wing") -> "BIRD"
            joined.contains("front_l") || joined.contains("back_l") || joined.contains("hind") -> "QUADRUPED"
            joined.contains("fin") -> "FISH"
            joined.contains("segment") || (joined.contains("tail") && !joined.contains("arm")) -> "SNAKE"
            else -> "HUMANOID"
        }
    }

    /**
     * Builds the complete structured `scene_manifest.json` covering all 8 A-to-Z project domains.
     */
    fun buildSceneManifestJson(
        scene: SceneDocument,
        selectedNodeId: String? = null,
        activeTool: TransformTool = TransformTool.MOVE,
        vaultAssets: List<VaultAssetSummary> = emptyList()
    ): JSONObject {
        val root = JSONObject()
        val mapBounds = computeSceneMapBounds(scene)
        val selectedNode = scene.nodes.firstOrNull { it.id == selectedNodeId }
        val (individualNodes, foldedGroups) = partitionWithSmartFolding(scene.nodes, selectedNodeId)
        val kfByNode = scene.timeline.keyframes.groupBy { it.targetNodeId }
        val clipsByNode = scene.timeline.clips.groupBy { it.targetNodeId }

        root.put("schema", "draftrig3d.scene_manifest.v1")
        root.put("projectName", scene.projectName)
        root.put("aspectRatio", scene.aspectRatioPreset.shortLabel)
        root.put("totalNodes", scene.nodes.size)

        // 1. Transform Control & Selection
        val transformCtrl = JSONObject().apply {
            put("selectedNode", selectedNode?.name ?: "")
            put("selectedMarker", if (selectedNode != null) "★ SELECTED: ${selectedNode.name}" else "NONE")
            put("activeGizmo", activeTool.label)
            put("hiddenLayers", JSONArray(scene.hiddenLayers.toList()))
            val allLayers = scene.nodes.map { it.layerName }.distinct()
            put("layers", JSONArray(allLayers))
        }
        root.put("transformControl", transformCtrl)

        // 2. Timeline & Keyframes
        val timelineJson = JSONObject().apply {
            put("fps", scene.timeline.fps)
            put("totalFrames", scene.timeline.totalFrames)
            put("currentFrame", fmt(scene.timeline.currentFrame).toDouble())
            put("keyframeCount", scene.timeline.keyframes.size)
            put("clipCount", scene.timeline.clips.size)
            val audio = scene.audioTrack
            put("lipSyncActive", audio != null && !audio.muted && audio.driveAutoLipSync)
            if (audio != null) {
                put("audioTrack", audio.displayName)
                put("lipSyncTargetNodeId", audio.lipSyncTargetNodeId ?: "")
            }
            val camCutsArr = JSONArray()
            scene.timeline.cameraCuts.forEach { cut ->
                val camName = scene.nodes.firstOrNull { it.id == cut.cameraNodeId }?.name ?: cut.cameraNodeId
                camCutsArr.put(
                    JSONObject()
                        .put("frame", cut.frame)
                        .put("camera", camName)
                        .put("blendFrames", cut.blendFrames)
                )
            }
            put("cameraCuts", camCutsArr)
        }
        root.put("timeline", timelineJson)

        // 3. 3D Map Scale
        root.put(
            "mapScale",
            JSONObject()
                .put("widthMeters", fmt(mapBounds.width).toDouble())
                .put("depthMeters", fmt(mapBounds.depth).toDouble())
                .put("heightMeters", fmt(mapBounds.height).toDouble())
                .put("min", vec3Json(mapBounds.min))
                .put("max", vec3Json(mapBounds.max))
                .put("center", vec3Json(mapBounds.center))
        )

        // 4. Individual Nodes (Assets + Rig + Material + Motion + Keyframes)
        val nodesArr = JSONArray()
        for (node in individualNodes) {
            val nObj = JSONObject()
            nObj.put("name", node.name)
            nObj.put("selected", node.id == selectedNodeId)
            nObj.put("type", node.nodeType.name)
            nObj.put("source", inferNodeSource(node))
            nObj.put("layer", node.layerName)
            nObj.put("visible", node.visible)
            nObj.put("pos", vec3Json(node.transform.position))
            nObj.put("rot", vec3Json(node.transform.rotation))
            nObj.put("scale", vec3Json(node.transform.scale))
            nObj.put("heightMeters", fmt(computeNodeHeightMeters(node)).toDouble())
            if (node.isWaterSurface) nObj.put("isWaterLake", true)

            // Skin / Material
            val mat = node.material
            nObj.put(
                "material",
                JSONObject()
                    .put("color", fmtHex(mat.baseColor))
                    .put("metallic", fmt(mat.metallic).toDouble())
                    .put("roughness", fmt(mat.roughness).toDouble())
                    .put("emission", fmt(mat.emissionStrength).toDouble())
                    .put("wetness", fmt(mat.wetness).toDouble())
                    .put("castShadow", node.castShadow)
                    .put("shaderStyle", mat.shaderStyle)
                    .put("toonSteps", mat.toonSteps)
                    .put("toonOutlineWidth", fmt(mat.toonOutlineWidth).toDouble())
                    .put("toonRimStrength", fmt(mat.toonRimStrength).toDouble())
                    .put("smoothFaceNormals", mat.smoothFaceNormals)
                    .put("proceduralPbr", mat.proceduralPbrType.name)
                    .put("proceduralPbrScale", fmt(mat.proceduralPbrScale).toDouble())
                    .put("proceduralBump", fmt(mat.proceduralBumpStrength).toDouble())
                    .put("proceduralWear", fmt(mat.proceduralWear).toDouble())
                    .put("sssStrength", fmt(mat.subsurface).toDouble())
                    .put("sssColor", fmtHex(mat.sssColor))
                    .put("clearcoat", fmt(mat.clearcoat).toDouble())
                    .put("clearcoatRoughness", fmt(mat.clearcoatRoughness).toDouble())
                    .put("aoStrength", fmt(mat.aoStrength).toDouble())
                    .put("vaultMaterialId", mat.vaultMaterialId ?: "")
            )

            // Rig / Skeleton / Socket / Spring / Facial
            val skel = node.skeleton
            if (skel != null && skel.bones.isNotEmpty()) {
                val rigObj = JSONObject()
                rigObj.put("species", inferSpecies(node))
                rigObj.put("boneCount", skel.bones.size)
                rigObj.put("dqsEnabled", node.useDualQuaternionSkinning)
                val bonesArr = JSONArray()
                for (b in skel.bones) {
                    bonesArr.put(
                        JSONObject()
                            .put("name", b.name)
                            .put("parent", b.parentId ?: "")
                            .put("pos", vec3Json(b.localOffset))
                            .put("rot", vec3Json(b.poseRotation))
                    )
                }
                rigObj.put("bones", bonesArr)
                nObj.put("rig", rigObj)
            }
            if (node.attachedToNodeId != null && node.attachedBoneName != null) {
                val hostName = scene.nodes.firstOrNull { it.id == node.attachedToNodeId }?.name ?: node.attachedToNodeId
                nObj.put(
                    "socketAttachment",
                    JSONObject()
                        .put("targetNode", hostName)
                        .put("boneName", node.attachedBoneName)
                        .put("offset", vec3Json(node.socketOffsetPos))
                )
            }
            if (node.springBones.isNotEmpty()) {
                val sbArr = JSONArray()
                node.springBones.forEach { sb ->
                    sbArr.put(
                        JSONObject()
                            .put("bone", sb.boneName)
                            .put("stiffness", fmt(sb.stiffness).toDouble())
                            .put("damping", fmt(sb.damping).toDouble())
                            .put("gravity", fmt(sb.gravity).toDouble())
                    )
                }
                nObj.put("springBones", sbArr)
            }
            node.facialExpression?.let { fe ->
                nObj.put(
                    "facialExpression",
                    JSONObject()
                        .put("preset", fe.preset.name)
                        .put("weight", fmt(fe.weight).toDouble())
                        .put("autoBlink", fe.autoBlink)
                )
            }
            node.locomotionConfig?.takeIf { it.enabled }?.let { lc ->
                nObj.put(
                    "locomotion",
                    JSONObject()
                        .put("style", lc.style.name)
                        .put("speed", fmt(lc.speed).toDouble())
                        .put("blendFrames", lc.blendFrames)
                )
            }
            if (node.proceduralMotion.isAnyEnabled) {
                val pm = node.proceduralMotion
                nObj.put(
                    "proceduralMotion",
                    JSONObject()
                        .put("sway", pm.swayEnabled)
                        .put("spin", pm.spinEnabled)
                        .put("flicker", pm.flickerEnabled)
                )
            }
            val nodeKfs = kfByNode[node.id].orEmpty()
            if (nodeKfs.isNotEmpty()) {
                val kfArr = JSONArray()
                nodeKfs.sortedBy { it.frame }.take(24).forEach { kf ->
                    kfArr.put(
                        JSONObject()
                            .put("frame", kf.frame)
                            .put("prop", kf.property.name)
                            .put("val", vec3Json(kf.vec3Value))
                            .put("easing", kf.resolvedEasingCurve().name)
                    )
                }
                nObj.put("keyframes", kfArr)
            }
            val nodeClips = clipsByNode[node.id].orEmpty()
            if (nodeClips.isNotEmpty()) {
                val cArr = JSONArray()
                nodeClips.forEach { cl ->
                    cArr.put(
                        JSONObject()
                            .put("presetId", cl.presetId)
                            .put("start", cl.startFrame)
                            .put("duration", cl.durationFrames)
                            .put("loop", cl.loop)
                    )
                }
                nObj.put("clips", cArr)
            }
            node.light?.let { lt ->
                nObj.put(
                    "light",
                    JSONObject()
                        .put("type", lt.lightType.name)
                        .put("color", fmtHex(lt.color))
                        .put("intensity", fmt(lt.intensity).toDouble())
                        .put("lightMask", lt.lightMask)
                )
            }
            node.camera?.let { cam ->
                nObj.put(
                    "camera",
                    JSONObject()
                        .put("fov", fmt(cam.fov).toDouble())
                        .put("active", cam.isActive)
                        .put("lookAtNodeId", cam.lookAtTargetNodeId ?: "")
                )
            }
            nodesArr.put(nObj)
        }
        root.put("objects", nodesArr)

        // 5. Smart Folded Instance Groups
        val foldedArr = JSONArray()
        for (g in foldedGroups) {
            foldedArr.put(
                JSONObject()
                    .put("prefix", g.prefix)
                    .put("count", g.count)
                    .put("source", g.source)
                    .put("layer", g.layer)
                    .put("xRange", JSONArray(listOf(fmt(g.minX).toDouble(), fmt(g.maxX).toDouble())))
                    .put("zRange", JSONArray(listOf(fmt(g.minZ).toDouble(), fmt(g.maxZ).toDouble())))
                    .put("avgHeightMeters", fmt(g.avgHeight).toDouble())
            )
        }
        root.put("foldedInstances", foldedArr)

        // 6. Light / Cam / World Environment
        val sky = scene.skyConfig
        val envObj = JSONObject().apply {
            put("skyPreset", sky.preset.name)
            put("sunAzimuthDeg", fmt(sky.sunAzimuthDeg).toDouble())
            put("sunElevationDeg", fmt(sky.sunElevationDeg).toDouble())
            put("weather", sky.activeWeatherPreset ?: "CLEAR")
            put("fogOpacity", fmt(sky.fogOpacity).toDouble())
            put("fogDistance", fmt(sky.fogDistance).toDouble())
            put("bloomIntensity", fmt(sky.effectiveBloomIntensity()).toDouble())
            put("vignetteStrength", fmt(sky.effectiveVignetteStrength()).toDouble())
            put("greenScreen", sky.greenScreenEnabled)
            put("skyPanoramaPath", sky.skyPanoramaPath ?: "")
            put("hasWaterLake", scene.nodes.any { it.isWaterSurface })
            val cg = sky.effectiveColorGrading()
            put(
                "colorGrading",
                JSONObject()
                    .put("preset", cg.preset.name)
                    .put("exposure", fmt(cg.exposure).toDouble())
                    .put("contrast", fmt(cg.contrast).toDouble())
                    .put("saturation", fmt(cg.saturation).toDouble())
                    .put("temperature", fmt(cg.temperature).toDouble())
            )
            val hdri = sky.effectiveProceduralHdri()
            put("tonemap", sky.effectiveToneMapMode().name)
            put(
                "proceduralHdri",
                JSONObject()
                    .put("enabled", hdri.enabled)
                    .put("preset", hdri.preset.name)
                    .put("sunElevationDeg", fmt(hdri.sunElevationDeg).toDouble())
                    .put("turbidity", fmt(hdri.turbidity).toDouble())
                    .put("ozone", fmt(hdri.ozone).toDouble())
                    .put("exposure", fmt(hdri.exposure).toDouble())
                    .put("tonemap", hdri.tonemap.name)
            )
            val vpCam = scene.viewportCamera
            put(
                "viewportCamera",
                JSONObject()
                    .put("target", vec3Json(vpCam.target))
                    .put("yawDeg", fmt(vpCam.yawDeg).toDouble())
                    .put("pitchDeg", fmt(vpCam.pitchDeg).toDouble())
                    .put("distance", fmt(vpCam.distance).toDouble())
                    .put("preset", vpCam.preset.name)
            )
        }
        root.put("environment", envObj)

        // 7. Local Asset Vault Index
        val vaultArr = JSONArray()
        for (a in vaultAssets.take(64)) {
            vaultArr.put(
                JSONObject()
                    .put("name", a.name)
                    .put("format", a.sourceFormat)
                    .put("category", a.assetCategory)
                    .put("vertices", a.vertexCount)
                    .put("bones", a.boneCount)
            )
        }
        root.put("localAssetVault", vaultArr)

        return root
    }

    /**
     * Compact, human- & LLM-readable A-to-Z telemetry summary block.
     */
    fun buildCompactTelemetryText(
        scene: SceneDocument,
        selectedNodeId: String? = null,
        activeTool: TransformTool = TransformTool.MOVE,
        vaultAssets: List<VaultAssetSummary> = emptyList(),
        maxChars: Int = 18_000
    ): String {
        val sb = StringBuilder(4096)
        val mapBounds = computeSceneMapBounds(scene)
        val selectedNode = scene.nodes.firstOrNull { it.id == selectedNodeId }
        val (individualNodes, foldedGroups) = partitionWithSmartFolding(scene.nodes, selectedNodeId)
        val kfByNode = scene.timeline.keyframes.groupBy { it.targetNodeId }
        val clipsByNode = scene.timeline.clips.groupBy { it.targetNodeId }
        val sky = scene.skyConfig
        val cg = sky.effectiveColorGrading()

        sb.appendLine("=== A-TO-Z PROJECT TELEMETRY ===")
        sb.appendLine("Project: ${scene.projectName} | Aspect: ${scene.aspectRatioPreset.shortLabel} | Total Objects: ${scene.nodes.size}")
        sb.appendLine(
            "Transform Control: " +
                (if (selectedNode != null) "★ SELECTED: ${selectedNode.name}" else "No selection") +
                " | Active Gizmo: ${activeTool.label} | Hidden Layers: " +
                (if (scene.hiddenLayers.isEmpty()) "None" else scene.hiddenLayers.joinToString(", "))
        )
        val audio = scene.audioTrack
        val lipStr = if (audio != null && !audio.muted && audio.driveAutoLipSync) "ON (${audio.displayName})" else "OFF"
        sb.appendLine(
            "Timeline: ${scene.timeline.fps} FPS | ${scene.timeline.totalFrames} frames | Current: ${fmt(scene.timeline.currentFrame)} | " +
                "Keyframes: ${scene.timeline.keyframes.size} | Clips: ${scene.timeline.clips.size} | Lip-Sync: $lipStr"
        )
        sb.appendLine(
            "3D Map Bounds: ${fmt(mapBounds.width)}m(W) x ${fmt(mapBounds.depth)}m(D) x ${fmt(mapBounds.height)}m(H) " +
                "| Min(${fmt(mapBounds.min.x)},${fmt(mapBounds.min.y)},${fmt(mapBounds.min.z)}) " +
                "Max(${fmt(mapBounds.max.x)},${fmt(mapBounds.max.y)},${fmt(mapBounds.max.z)})"
        )
        val hdri = sky.effectiveProceduralHdri()
        sb.appendLine(
            "World/Light/Cam: Sky=${sky.preset.name} | HDRI=${if (hdri.enabled) hdri.preset.name else "OFF"} | ToneMap=${sky.effectiveToneMapMode().name} | " +
                "Sun(az=${fmt(sky.sunAzimuthDeg)}, el=${fmt(sky.sunElevationDeg)}) | " +
                "Weather=${sky.activeWeatherPreset ?: "CLEAR"} | Fog=${fmt(sky.fogOpacity)}@${fmt(sky.fogDistance)}m | " +
                "Bloom=${fmt(sky.effectiveBloomIntensity())} | Vignette=${fmt(sky.effectiveVignetteStrength())} | " +
                "ColorGrade=${cg.preset.name}(exp=${fmt(cg.exposure)},con=${fmt(cg.contrast)},sat=${fmt(cg.saturation)},tmp=${fmt(cg.temperature)}) | " +
                "GreenScreen=${sky.greenScreenEnabled} | WaterLake=${scene.nodes.any { it.isWaterSurface }}"
        )
        val activeCam = scene.nodes.firstOrNull { it.nodeType == NodeType.CAMERA && it.camera?.isActive == true }
            ?: scene.nodes.firstOrNull { it.nodeType == NodeType.CAMERA }
        if (activeCam != null) {
            val cp = activeCam.transform.position
            sb.appendLine("Active Camera: ${activeCam.name} pos=(${fmt(cp.x)},${fmt(cp.y)},${fmt(cp.z)}) fov=${fmt(activeCam.camera?.fov ?: 45f)} cuts=${scene.timeline.cameraCuts.size}")
        }

        // Prioritize selected node first, then rigged characters, then core environment (Ground/Road/Bank/River/Terrain), then remaining objects
        val prioritized = individualNodes.sortedWith(
            compareByDescending<SceneNode> { it.id == selectedNodeId }
                .thenByDescending { it.skeleton != null && it.skeleton.bones.isNotEmpty() }
                .thenByDescending { isCoreEnvironmentNode(it) }
                .thenBy { it.nodeType == NodeType.LIGHT }
        )

        sb.appendLine("Objects (${prioritized.size} shown, ${foldedGroups.size} folded groups):")
        for (node in prioritized) {
            if (sb.length > maxChars - 1200) {
                sb.appendLine("  ... (additional objects omitted for clipboard safety)")
                break
            }
            val selTag = if (node.id == selectedNodeId) "★ SELECTED: " else ""
            val p = node.transform.position
            val r = node.transform.rotation
            val s = node.transform.scale
            val h = computeNodeHeightMeters(node)
            val mat = node.material
            val toonInfo = if (mat.shaderStyle.equals("TOON", ignoreCase = true)) {
                " TOON(steps=${mat.toonSteps},out=${fmt(mat.toonOutlineWidth)},rim=${fmt(mat.toonRimStrength)})"
            } else {
                " PBR"
            }
            val rigInfo = node.skeleton?.takeIf { it.bones.isNotEmpty() }?.let { sk ->
                " Rig=${inferSpecies(node)}(${sk.bones.size}b,DQS=${node.useDualQuaternionSkinning})"
            } ?: ""
            val socketInfo = if (node.attachedToNodeId != null && node.attachedBoneName != null) {
                val host = scene.nodes.firstOrNull { it.id == node.attachedToNodeId }?.name ?: "Host"
                " Socket=$host.${node.attachedBoneName}"
            } else ""
            val springInfo = if (node.springBones.isNotEmpty()) " Spring=${node.springBones.joinToString(",") { it.boneName }}" else ""
            val faceInfo = node.facialExpression?.let { " Face=${it.preset.name}(w=${fmt(it.weight)},blink=${it.autoBlink})" } ?: ""
            val locoInfo = node.locomotionConfig?.takeIf { it.enabled }?.let { " Loco=${it.style.name}@${fmt(it.speed)}" } ?: ""
            val motionInfo = if (node.proceduralMotion.isAnyEnabled) {
                " Motion(sway=${node.proceduralMotion.swayEnabled},spin=${node.proceduralMotion.spinEnabled},flicker=${node.proceduralMotion.flickerEnabled})"
            } else ""
            val kfs = kfByNode[node.id].orEmpty()
            val kfInfo = if (kfs.isNotEmpty()) {
                val sampleFrames = kfs.map { it.frame }.distinct().sorted().take(8).joinToString(",")
                val ease = kfs.first().resolvedEasingCurve().name
                " KFs=${kfs.size}[$sampleFrames]($ease)"
            } else ""
            val clips = clipsByNode[node.id].orEmpty()
            val clipInfo = if (clips.isNotEmpty()) " Clips=${clips.joinToString(",") { it.presetId }}" else ""
            val lightInfo = node.light?.let { " Light=${it.lightType.name}(int=${fmt(it.intensity)},mask=${it.lightMask})" } ?: ""

            sb.appendLine(
                "- $selTag${node.name} [${inferNodeSource(node)}/${node.layerName}] " +
                    "pos=(${fmt(p.x)},${fmt(p.y)},${fmt(p.z)}) rot=(${fmt(r.x)},${fmt(r.y)},${fmt(r.z)}) " +
                    "scale=(${fmt(s.x)},${fmt(s.y)},${fmt(s.z)}) H=${fmt(h)}m | " +
                    "Mat=${fmtHex(mat.baseColor)} met=${fmt(mat.metallic)} rgh=${fmt(mat.roughness)} " +
                    "em=${fmt(mat.emissionStrength)} wet=${fmt(mat.wetness)} shdw=${node.castShadow}$toonInfo" +
                    "$rigInfo$socketInfo$springInfo$faceInfo$locoInfo$motionInfo$kfInfo$clipInfo$lightInfo"
            )
        }

        if (foldedGroups.isNotEmpty()) {
            sb.appendLine("Folded Assembly & Instance Groups (>= $INSTANCE_FOLD_THRESHOLD parts):")
            for (g in foldedGroups) {
                sb.appendLine(
                    "- ${g.prefix}_* x${g.count} [${g.source}/${g.layer}] " +
                        "X=[${fmt(g.minX)}..${fmt(g.maxX)}] Y=[${fmt(g.minY)}..${fmt(g.maxY)}] Z=[${fmt(g.minZ)}..${fmt(g.maxZ)}] avgH=${fmt(g.avgHeight)}m"
                )
            }
        }

        // Auto-include Bone Map of currently selected rigged character
        if (selectedNode != null && selectedNode.skeleton != null && selectedNode.skeleton.bones.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("SELECTED CHARACTER BONE HIERARCHY:")
            sb.appendLine(AutoRigEngine.buildBoneMapForAi(selectedNode))
        }

        if (vaultAssets.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("LOCAL ASSET VAULT (ready for dpy.spawn_vault_asset):")
            for (a in vaultAssets.take(30)) {
                sb.appendLine("- '${a.name}' (${a.sourceFormat}, ${a.assetCategory}, ${a.vertexCount}v, ${a.boneCount}b)")
            }
        }

        val spatialAudit = buildCompactSpatialAudit(scene)
        if (sb.length + spatialAudit.length + 2 <= maxChars) {
            sb.appendLine()
            sb.appendLine(spatialAudit)
        }

        return sb.toString()
    }

    /**
     * Mode 1: New Project Full Prompt (permits `dpy.clear_scene()`, untruncated full knowledge core).
     */
    fun buildNewProjectPrompt(
        vaultAssets: List<VaultAssetSummary> = emptyList()
    ): String {
        val sb = StringBuilder(64_000)
        sb.appendLine("=== DRAFTRIG 3D — NEW PROJECT AI DIRECTOR PROMPT ===")
        sb.appendLine("MODE: NEW PROJECT — You MAY call `dpy.clear_scene()` at the top to start from a clean stage.")
        sb.appendLine()
        sb.append(
            DraftRigAiKnowledgeCore.buildKnowledgeCore(
                vaultAssets = vaultAssets,
                compactForClipboard = false,
                includePromptFooter = true
            )
        )
        return sb.toString()
    }

    /**
     * Mode 2: Existing Project Edit Full Prompt (strictly FORBIDS `dpy.clear_scene()`, untruncated full knowledge core).
     */
    fun buildExistingProjectEditPrompt(
        scene: SceneDocument,
        selectedNodeId: String? = null,
        activeTool: TransformTool = TransformTool.MOVE,
        vaultAssets: List<VaultAssetSummary> = emptyList()
    ): String {
        val sb = StringBuilder(72_000)
        sb.appendLine("=== DRAFTRIG 3D — EXISTING PROJECT EDIT PROMPT ===")
        sb.appendLine("CRITICAL: This is an EXISTING 3D project. DO NOT call dpy.clear_scene(). Modify, animate, or improve using the EXACT object names below.")
        sb.appendLine("Every run executes atomically under 1-Tap Undo. Prefer `dpy.get('ExactName')` or exact `name='ExactName'` arguments.")
        sb.appendLine()
        sb.appendLine("<SCENE_TELEMETRY>")
        sb.appendLine(buildCompactTelemetryText(scene, selectedNodeId, activeTool, vaultAssets, maxChars = 12_000))
        sb.appendLine("</SCENE_TELEMETRY>")
        sb.appendLine()
        sb.append(
            DraftRigAiKnowledgeCore.buildKnowledgeCore(
                vaultAssets = emptyList(), // Already included in telemetry above
                compactForClipboard = false,
                includePromptFooter = true
            )
        )
        return sb.toString()
    }

    /**
     * Mode 3: Character & Model Builder Full Prompt (untruncated full knowledge core).
     */
    fun buildCharacterBuilderPrompt(
        scene: SceneDocument? = null,
        selectedNodeId: String? = null,
        vaultAssets: List<VaultAssetSummary> = emptyList()
    ): String {
        val sb = StringBuilder(72_000)
        sb.appendLine("=== DRAFTRIG 3D — CHARACTER & 3D MODEL BUILDER PROMPT ===")
        sb.appendLine("MODE: MODULAR 3D CHARACTER & PROP BUILDER (Clean-Room Offline PocketPy Studio)")
        sb.appendLine()
        sb.appendLine(ANATOMY_PROPORTIONS_MD)
        sb.appendLine()
        sb.appendLine(ASSEMBLY_RULES_MD)
        if (scene != null && scene.nodes.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("<SCENE_TELEMETRY>")
            sb.appendLine("CURRENT SCENE CONTEXT (DO NOT call dpy.clear_scene() unless user asked to reset):")
            sb.appendLine(buildCompactTelemetryText(scene, selectedNodeId, TransformTool.MOVE, vaultAssets, maxChars = 6_000))
            sb.appendLine("</SCENE_TELEMETRY>")
        }
        sb.appendLine()
        sb.append(
            DraftRigAiKnowledgeCore.buildKnowledgeCore(
                vaultAssets = if (scene != null && scene.nodes.isNotEmpty()) emptyList() else vaultAssets,
                compactForClipboard = false,
                includePromptFooter = true
            )
        )
        return sb.toString()
    }

    fun enforceClipboardLimit(text: String, maxBytes: Int = MAX_CLIPBOARD_BYTES): String {
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size <= maxBytes) return text
        val suffix = "\n# [Truncated safely to <= 48 KB clipboard cap — export Skill .zip for full unfiltered telemetry]"
        val suffixBytes = suffix.toByteArray(Charsets.UTF_8).size
        val budget = (maxBytes - suffixBytes).coerceAtLeast(256)
        var cut = min(text.length, budget)
        while (cut > 0 && text.substring(0, cut).toByteArray(Charsets.UTF_8).size > budget) {
            cut -= 64
        }
        return text.substring(0, cut.coerceAtLeast(0)) + suffix
    }

    private fun vec3Json(v: Vec3): JSONArray = JSONArray().apply {
        put(fmt(v.x).toDouble())
        put(fmt(v.y).toDouble())
        put(fmt(v.z).toDouble())
    }

    val ANATOMY_PROPORTIONS_MD: String = """
        # Anatomy & Real-World Proportion Reference (Height-Band Ratios)
        - **Realistic Human (1.75m):** Feet 0.00-0.08m | Shin 0.08-0.48m | Thigh 0.48-0.90m | Pelvis 0.88-0.98m | Torso/Chest 0.96-1.44m | Neck 1.44-1.52m | Head 1.50-1.75m (7.5 heads tall) | Shoulder width ~0.44m | Arm span ~1.72m.
        - **Stylized Anime / Hero (1.65m):** Feet 0.00-0.07m | Legs 0.07-0.84m | Torso 0.82-1.30m | Neck 1.30-1.37m | Head 1.35-1.65m (5.5-6 heads tall, expressive large eyes) | Shoulder width ~0.38m.
        - **Chibi / Cute (1.00m):** Feet 0.00-0.06m | Legs 0.06-0.34m | Torso 0.32-0.60m | Head 0.56-1.00m (2.2-2.5 heads tall, big rounded head).
        - **Quadruped (Dog/Horse/Tiger, length 1.4-2.2m):** Shoulder height 0.7-1.5m | 4 legs with upper/lower joint overlap | Ribcage deeper than waist | Forward neck + head + tail chain.
        - **Bird / Eagle (body 0.5-0.9m):** Aerodynamic teardrop torso | Left/Right wings spanning 2.2x body length | Tail fan + beak + clawed feet.
        - **Dragon (2.5-6.0m):** Powerful chest, long S-curve neck (4-6 segments), horned head, 2 wide bat-wings, 4 sturdy legs, tapered multi-segment tail.
    """.trimIndent()

    val ASSEMBLY_RULES_MD: String = """
        # Modular 3D Character & Model Assembly Rules
        1. **Pre-Modeling Blueprint First:** Decide exact target height (`1.75m`, `1.65m`, `1.0m`), part prefix (e.g., `Hero_`), and contact coordinates before creating any primitive.
        2. **Build Assembly-by-Assembly:** Torso -> Pelvis -> Head/Neck -> Right Arm -> Mirror Left Arm -> Right Leg -> Mirror Left Leg -> Hair/Outfit/Accessories.
        3. **2-Point Limb Rule (`dpy.add_limb_between`):** Always connect joints directly with `dpy.add_limb_between(name, x1, y1, z1, x2, y2, z2, r1, r2, color)` instead of manually guessing Euler angles.
        4. **Smooth Organic Limbs (`dpy.add_loft_limb`):** Use `rings_csv="y,rx,rz;y,rx,rz;..."` (e.g., `"0.0,0.14,0.10;0.25,0.18,0.12;0.5,0.12,0.09"`) for sculpted torsos, boots, helmets, armor, and tapered tails.
        5. **Exact Symmetry (`dpy.mirror_part`):** Build the `+X` side carefully, then mirror with `dpy.mirror_part(source_name='Hero_Arm_R', new_name='Hero_Arm_L', axis='X')`.
        6. **Joint-Overlap Rule:** Overlap connected parts by `2–4 cm` (`0.02–0.04m`) at shoulders, elbows, hips, knees, and neck so there are ZERO floating gaps during bending.
        7. **T-Pose / A-Pose Before Rigging:** Place arms outward (`30°–45°` A-Pose or `90°` T-Pose) and legs slightly apart before calling `dpy.auto_rig_mesh(...)`.
        8. **Mandatory Verification (`dpy.verify_assembly` & `dpy.get_bounds`):** Always finish a custom character/prop script with `dpy.verify_assembly(prefix='Hero_')` to detect floating gaps or oversized parts!
    """.trimIndent()
}
