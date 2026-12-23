package com.example.engine.scripting

import com.example.engine.model.ImpactFrameEvent
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.MaterialData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.model.VfxEmitterConfig
import com.example.engine.model.VfxErosionConfig
import com.example.engine.model.VfxParticlePreset
import org.json.JSONObject
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Phase 7A: Compositional AAA Stylized VFX & 2-Effect Fusion Engine.
 *
 * Every effect is built as a clean Auto-Parented `GROUP` root with deterministic multi-layer
 * 3D geometry (bright core + counter-rotating spiral wraps/rings/shards with gaps + ground
 * reaction decal), 3-tone hard-edge dual-mask erosion shader settings (`VfxErosionConfig`),
 * staggered 5-stage keyframes (`Charge -> Launch -> Hit -> Hold/Release -> Clear`), and
 * deterministic C++17 GPU particles (`0` extra hardware lights, 100% offline-first, trademark-free).
 */
object Phase7AaaVfxAndFusionRecipes {

    enum class Archetype(val key: String) {
        ENERGY_WAVE("energy_wave"),
        BIG_SKY_ORB("big_sky_orb"),
        GRAND_BLAST("grand_blast"),
        NUKE("nuke"),
        VIOLET_VOID("violet_void"),
        SPACE_ROCK_RAIN("space_rock_rain"),
        FROST_BURST("frost_burst"),
        GOLDEN_AURA("golden_aura"),
        SKY_ZAPPER("sky_zapper"),
        MOON_SLASH("moon_slash"),
        WATER_SERPENT("water_serpent"),
        TORNADO_VORTEX("tornado_vortex");

        companion object {
            fun fromString(raw: String): Archetype {
                val n = raw.trim().lowercase().replace('-', '_').replace(' ', '_')
                return entries.firstOrNull { it.key == n } ?: ENERGY_WAVE
            }
        }
    }

    enum class FusionMode(val key: String) {
        HYBRID_CORE_SHELL("HYBRID_CORE_SHELL"),
        CHAIN_SEQUENCE("CHAIN_SEQUENCE"),
        CLASH_COLLISION("CLASH_COLLISION"),
        ELEMENT_SWAP("ELEMENT_SWAP");

        companion object {
            fun fromString(raw: String): FusionMode {
                val n = raw.trim().uppercase().replace('-', '_').replace(' ', '_')
                return entries.firstOrNull { it.key == n } ?: HYBRID_CORE_SHELL
            }
        }
    }

    data class AaaVfxSpec(
        val prefix: String = "Vfx",
        val kind: Archetype = Archetype.ENERGY_WAVE,
        val pos: Vec3 = Vec3(0f, 1f, 0f),
        val target: Vec3 = Vec3(0f, 1f, -8f),
        val scale: Float = 1.0f,
        val primaryHex: Long = 0xFF38BDF8L,
        val deepHex: Long = 0xFF0C4A6EL,
        val startFrame: Int = 0,
        val endFrame: Int = 60,
        val erosion: Float = 0.45f,
        val ground: Boolean = true,
        val impactFrames: Boolean = false
    )

    val ALL_ARCHETYPE_KEYS: List<String> = Archetype.entries.map { it.key }
    val ALL_FUSION_MODES: List<String> = FusionMode.entries.map { it.key }

    fun handleAddAaaVfx(
        cmd: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        vfxEmitters: MutableList<VfxEmitterConfig>,
        impactFrameList: MutableList<ImpactFrameEvent>,
        uniqueName: (String) -> String,
        addKf: (String, Int, KeyframeProperty, Vec3, Float, InterpolationType) -> Unit,
        onNodeCreated: () -> Unit,
        log: (String) -> Unit
    ): String {
        val rawKind = cmd.optString("kind", "energy_wave")
        val kind = Archetype.fromString(rawKind)
        val prefix = cmd.optString("prefix", "Vfx").ifBlank { "Vfx" }
        val pos = optVec3(cmd, "pos", Vec3(0f, 1f, 0f))
        val target = optVec3(cmd, "target", Vec3(pos.x, pos.y, pos.z - 8f))
        val scale = cmd.optDouble("scale", 1.0).toFloat().coerceIn(0.2f, 6.0f)
        val primaryHex = Phase4WorldAndCharacterRecipes.parseHex(cmd.optString("color", "#38BDF8"), 0xFF38BDF8L)
        val deepHex = Phase4WorldAndCharacterRecipes.parseHex(cmd.optString("deep_color", "#0C4A6E"), 0xFF0C4A6EL)
        val startFrame = cmd.optInt("start_frame", 0).coerceAtLeast(0)
        val endFrame = max(startFrame + 12, cmd.optInt("end_frame", startFrame + 60))
        val erosion = cmd.optDouble("erosion", 0.45).toFloat().coerceIn(0f, 1f)
        val ground = cmd.optBoolean("ground", true)
        val addImpact = cmd.optBoolean("impact_frames", false)

        val spec = AaaVfxSpec(
            prefix = prefix,
            kind = kind,
            pos = pos,
            target = target,
            scale = scale,
            primaryHex = primaryHex,
            deepHex = deepHex,
            startFrame = startFrame,
            endFrame = endFrame,
            erosion = erosion,
            ground = ground,
            impactFrames = addImpact
        )
        return buildAaaVfx(spec, nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log)
    }

    fun handleFuseAaaVfx(
        cmd: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        vfxEmitters: MutableList<VfxEmitterConfig>,
        impactFrameList: MutableList<ImpactFrameEvent>,
        uniqueName: (String) -> String,
        addKf: (String, Int, KeyframeProperty, Vec3, Float, InterpolationType) -> Unit,
        onNodeCreated: () -> Unit,
        log: (String) -> Unit
    ): String {
        val prefix = cmd.optString("prefix", "FusionVfx").ifBlank { "FusionVfx" }
        val kindA = Archetype.fromString(cmd.optString("kind_a", "energy_wave"))
        val kindB = Archetype.fromString(cmd.optString("kind_b", "violet_void"))
        val mode = FusionMode.fromString(cmd.optString("mode", "HYBRID_CORE_SHELL"))
        val pos = optVec3(cmd, "pos", Vec3(0f, 1f, 0f))
        val target = optVec3(cmd, "target", Vec3(pos.x, pos.y, pos.z - 8f))
        val scale = cmd.optDouble("scale", 1.0).toFloat().coerceIn(0.2f, 6.0f)
        val colorA = Phase4WorldAndCharacterRecipes.parseHex(cmd.optString("color_a", "#38BDF8"), 0xFF38BDF8L)
        val colorB = Phase4WorldAndCharacterRecipes.parseHex(cmd.optString("color_b", "#A855F7"), 0xFFA855F7L)
        val startFrame = cmd.optInt("start_frame", 0).coerceAtLeast(0)
        val endFrame = max(startFrame + 24, cmd.optInt("end_frame", startFrame + 90))
        val addImpact = cmd.optBoolean("impact_frames", true)
        val deepA = Phase4WorldAndCharacterRecipes.blendColor(colorA, 0xFF090D18L, 0.70f)
        val deepB = Phase4WorldAndCharacterRecipes.blendColor(colorB, 0xFF090D18L, 0.70f)

        val fusionRoot = Phase4WorldAndCharacterRecipes.createGroupRootNode(
            name = prefix,
            pos = Vec3.ZERO,
            rotY = 0f,
            nodes = nodes,
            uniqueName = uniqueName,
            onNodeCreated = onNodeCreated
        )

        val span = max(12, endFrame - startFrame)
        val midFrame = startFrame + (span * 0.45f).roundToInt()

        when (mode) {
            FusionMode.HYBRID_CORE_SHELL -> {
                val innerRoot = buildAaaVfx(
                    AaaVfxSpec(
                        prefix = "${prefix}_Core_${kindA.key}",
                        kind = kindA, pos = pos, target = target, scale = scale * 0.85f,
                        primaryHex = colorA, deepHex = deepA,
                        startFrame = startFrame, endFrame = endFrame, erosion = 0.35f, ground = true, impactFrames = false
                    ),
                    nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log
                )
                val shellRoot = buildAaaVfx(
                    AaaVfxSpec(
                        prefix = "${prefix}_Shell_${kindB.key}",
                        kind = kindB, pos = pos, target = target, scale = scale * 1.18f,
                        primaryHex = colorB, deepHex = deepB,
                        startFrame = startFrame + (span * 0.08f).roundToInt(), endFrame = endFrame,
                        erosion = 0.58f, ground = false, impactFrames = false
                    ),
                    nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log
                )
                reparentByName(nodes, innerRoot, fusionRoot.id)
                reparentByName(nodes, shellRoot, fusionRoot.id)
            }
            FusionMode.CHAIN_SEQUENCE -> {
                val rootA = buildAaaVfx(
                    AaaVfxSpec(
                        prefix = "${prefix}_Phase1_${kindA.key}",
                        kind = kindA, pos = pos, target = target, scale = scale,
                        primaryHex = colorA, deepHex = deepA,
                        startFrame = startFrame, endFrame = midFrame, erosion = 0.42f, ground = true, impactFrames = false
                    ),
                    nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log
                )
                val rootB = buildAaaVfx(
                    AaaVfxSpec(
                        prefix = "${prefix}_Phase2_${kindB.key}",
                        kind = kindB, pos = target, target = target, scale = scale * 1.15f,
                        primaryHex = colorB, deepHex = deepB,
                        startFrame = max(startFrame + 6, midFrame - 4), endFrame = endFrame,
                        erosion = 0.48f, ground = true, impactFrames = false
                    ),
                    nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log
                )
                reparentByName(nodes, rootA, fusionRoot.id)
                reparentByName(nodes, rootB, fusionRoot.id)
            }
            FusionMode.CLASH_COLLISION -> {
                val clashPoint = Vec3(
                    (pos.x + target.x) * 0.5f,
                    (pos.y + target.y) * 0.5f,
                    (pos.z + target.z) * 0.5f
                )
                val rootA = buildAaaVfx(
                    AaaVfxSpec(
                        prefix = "${prefix}_BeamA_${kindA.key}",
                        kind = kindA, pos = pos, target = clashPoint, scale = scale,
                        primaryHex = colorA, deepHex = deepA,
                        startFrame = startFrame, endFrame = endFrame, erosion = 0.40f, ground = true, impactFrames = false
                    ),
                    nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log
                )
                val rootB = buildAaaVfx(
                    AaaVfxSpec(
                        prefix = "${prefix}_BeamB_${kindB.key}",
                        kind = kindB, pos = target, target = clashPoint, scale = scale,
                        primaryHex = colorB, deepHex = deepB,
                        startFrame = startFrame, endFrame = endFrame, erosion = 0.40f, ground = true, impactFrames = false
                    ),
                    nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log
                )
                val burstHex = Phase4WorldAndCharacterRecipes.blendColor(colorA, colorB, 0.5f)
                val clashBurst = buildAaaVfx(
                    AaaVfxSpec(
                        prefix = "${prefix}_ClashBurst",
                        kind = Archetype.GRAND_BLAST, pos = clashPoint, target = clashPoint, scale = scale * 0.9f,
                        primaryHex = burstHex, deepHex = deepB,
                        startFrame = midFrame - 2, endFrame = endFrame, erosion = 0.52f, ground = false, impactFrames = false
                    ),
                    nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log
                )
                reparentByName(nodes, rootA, fusionRoot.id)
                reparentByName(nodes, rootB, fusionRoot.id)
                reparentByName(nodes, clashBurst, fusionRoot.id)
            }
            FusionMode.ELEMENT_SWAP -> {
                val blendedDeep = Phase4WorldAndCharacterRecipes.blendColor(deepB, deepA, 0.25f)
                val swapped = buildAaaVfx(
                    AaaVfxSpec(
                        prefix = "${prefix}_${kindA.key}_as_${kindB.key}",
                        kind = kindA, pos = pos, target = target, scale = scale * 1.05f,
                        primaryHex = colorB, deepHex = blendedDeep,
                        startFrame = startFrame, endFrame = endFrame, erosion = 0.50f, ground = true, impactFrames = false
                    ),
                    nodes, vfxEmitters, impactFrameList, uniqueName, addKf, onNodeCreated, log
                )
                reparentByName(nodes, swapped, fusionRoot.id)
            }
        }

        if (addImpact) {
            impactFrameList += ImpactFrameEvent(
                triggerFrame = midFrame,
                dimFrames = 1,
                flashFrames = 3,
                hitScreenX = 0.5f,
                hitScreenY = 0.5f,
                radialLines = true,
                safeMode = false
            ).clamped()
            addImpactCameraShake(nodes, keyframes, midFrame, scale * 0.22f, addKf)
        }

        log("Fused AAA VFX '${fusionRoot.name}' (${kindA.key} + ${kindB.key}, mode=${mode.key}, impact=$addImpact)")
        return fusionRoot.name
    }

    fun handleSetVfxErosion(
        cmd: JSONObject,
        nodes: MutableList<SceneNode>,
        log: (String) -> Unit
    ): String {
        val targetName = cmd.optString("name", "").trim()
        if (targetName.isEmpty()) return ""
        val targetNode = nodes.firstOrNull { it.name.equals(targetName, ignoreCase = true) } ?: run {
            log("set_vfx_erosion: node '$targetName' not found")
            return ""
        }
        val affectedIds = collectSubtreeIds(nodes, targetNode.id)
        val coreHex = Phase4WorldAndCharacterRecipes.parseHex(cmd.optString("core_color", "#FFFFFF"), 0xFFFFFFFFL)
        val midHex = Phase4WorldAndCharacterRecipes.parseHex(cmd.optString("mid_color", "#38BDF8"), 0xFF38BDF8L)
        val deepHex = Phase4WorldAndCharacterRecipes.parseHex(cmd.optString("deep_color", "#0C4A6E"), 0xFF0C4A6EL)
        val cfg = VfxErosionConfig(
            enabled = cmd.optBoolean("enabled", true),
            bands = cmd.optInt("bands", 3),
            erosion = cmd.optDouble("erosion", 0.45).toFloat(),
            scrollSpeed = cmd.optDouble("scroll_speed", 1.8).toFloat(),
            edgeHardness = cmd.optDouble("edge_hardness", 0.85).toFloat(),
            coreColorHex = coreHex,
            midColorHex = midHex,
            deepColorHex = deepHex,
            dissolveStart = cmd.optDouble("dissolve_start", 0.65).toFloat(),
            phaseStartFrame = cmd.optInt("start_frame", 0),
            phaseEndFrame = cmd.optInt("end_frame", 60)
        ).clamped()

        var updated = 0
        for (i in nodes.indices) {
            val n = nodes[i]
            if (n.id in affectedIds && n.nodeType != NodeType.GROUP && n.mesh != null) {
                nodes[i] = n.copy(
                    material = n.material.copy(
                        vfxErosion = cfg,
                        baseColor = midHex,
                        emissionColor = midHex,
                        emissionStrength = max(n.material.emissionStrength, 1.4f),
                        unlit = true
                    )
                )
                updated++
            }
        }
        log("Updated vfxErosion on $updated mesh(es) under '${targetNode.name}' (bands=${cfg.bands}, erosion=${cfg.erosion})")
        return targetNode.name
    }

    fun handleAddImpactFrames(
        cmd: JSONObject,
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        impactFrameList: MutableList<ImpactFrameEvent>,
        addKf: (String, Int, KeyframeProperty, Vec3, Float, InterpolationType) -> Unit,
        log: (String) -> Unit
    ): String {
        val triggerFrame = cmd.optInt("frame", 24).coerceAtLeast(0)
        val ev = ImpactFrameEvent(
            triggerFrame = triggerFrame,
            dimFrames = cmd.optInt("dim_frames", 1),
            flashFrames = cmd.optInt("flash_frames", 2),
            hitScreenX = cmd.optDouble("hit_x", 0.5).toFloat(),
            hitScreenY = cmd.optDouble("hit_y", 0.5).toFloat(),
            radialLines = cmd.optBoolean("radial_lines", true),
            safeMode = cmd.optBoolean("safe_mode", false)
        ).clamped()
        impactFrameList += ev
        val shake = cmd.optDouble("shake_amp", 0.18).toFloat().coerceIn(0f, 1.5f)
        if (shake > 0.01f) {
            addImpactCameraShake(nodes, keyframes, triggerFrame, shake, addKf)
        }
        log("Added impact frame @f$triggerFrame (dim=${ev.dimFrames}, flash=${ev.flashFrames}, safe=${ev.safeMode})")
        return "impact_$triggerFrame"
    }

    private fun buildAaaVfx(
        spec: AaaVfxSpec,
        nodes: MutableList<SceneNode>,
        vfxEmitters: MutableList<VfxEmitterConfig>,
        impactFrameList: MutableList<ImpactFrameEvent>,
        uniqueName: (String) -> String,
        addKf: (String, Int, KeyframeProperty, Vec3, Float, InterpolationType) -> Unit,
        onNodeCreated: () -> Unit,
        log: (String) -> Unit
    ): String {
        val dx = spec.target.x - spec.pos.x
        val dz = spec.target.z - spec.pos.z
        val horizLen = sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
        val fullLen = sqrt(dx * dx + (spec.target.y - spec.pos.y) * (spec.target.y - spec.pos.y) + dz * dz)
        val yawDeg = Math.toDegrees(atan2(dx.toDouble(), dz.toDouble())).toFloat()
        val s = spec.scale

        val root = Phase4WorldAndCharacterRecipes.createGroupRootNode(
            name = spec.prefix,
            pos = spec.pos,
            rotY = yawDeg,
            nodes = nodes,
            uniqueName = uniqueName,
            onNodeCreated = onNodeCreated
        )

        val coreHex = Phase4WorldAndCharacterRecipes.blendColor(spec.primaryHex, 0xFFFFFFFFL, 0.72f)
        val span = max(12, spec.endFrame - spec.startFrame)
        val fCharge = spec.startFrame
        val fLaunch = spec.startFrame + (span * 0.18f).roundToInt()
        val fHit = spec.startFrame + (span * 0.42f).roundToInt()
        val fHold = spec.startFrame + (span * 0.74f).roundToInt()
        val fClear = spec.endFrame

        fun makeMat(
            name: String,
            mid: Long,
            deep: Long,
            core: Long = coreHex,
            opacity: Float = 0.96f,
            erosionOverride: Float = spec.erosion,
            scrollSpeed: Float = 2.2f,
            dissolveStart: Float = 0.62f,
            bands: Int = 3
        ): MaterialData = MaterialData(
            name = name,
            baseColor = mid,
            roughness = 0.25f,
            metallic = 0.0f,
            opacity = opacity,
            emissionColor = mid,
            emissionStrength = 2.1f,
            unlit = true,
            doubleSided = true,
            vfxErosion = VfxErosionConfig(
                enabled = true,
                bands = bands,
                erosion = erosionOverride,
                scrollSpeed = scrollSpeed,
                edgeHardness = 0.86f,
                coreColorHex = core,
                midColorHex = mid,
                deepColorHex = deep,
                dissolveStart = dissolveStart,
                phaseStartFrame = spec.startFrame,
                phaseEndFrame = spec.endFrame
            ).clamped()
        )

        fun addLayer(
            suffix: String,
            mesh: MeshData,
            localPos: Vec3,
            localRot: Vec3,
            localScale: Vec3,
            mat: MaterialData
        ): SceneNode {
            val n = SceneNode(
                name = uniqueName("${spec.prefix}_$suffix"),
                parentId = root.id,
                nodeType = NodeType.MESH,
                primitiveKind = PrimitiveKind.CUSTOM,
                mesh = mesh,
                material = mat,
                transform = Transform3D(position = localPos, rotation = localRot, scale = localScale)
            )
            nodes.add(n)
            onNodeCreated()
            return n
        }

        fun keyScale5(nodeId: String, chargeS: Vec3, launchS: Vec3, hitS: Vec3, holdS: Vec3, clearS: Vec3) {
            addKf(nodeId, fCharge, KeyframeProperty.SCALE, chargeS, 0f, InterpolationType.EASE_IN)
            addKf(nodeId, fLaunch, KeyframeProperty.SCALE, launchS, 0f, InterpolationType.EASE_OUT)
            addKf(nodeId, fHit, KeyframeProperty.SCALE, hitS, 0f, InterpolationType.EASE_IN_OUT)
            addKf(nodeId, fHold, KeyframeProperty.SCALE, holdS, 0f, InterpolationType.EASE_IN_OUT)
            addKf(nodeId, fClear, KeyframeProperty.SCALE, clearS, 0f, InterpolationType.EASE_IN)
        }

        when (spec.kind) {
            Archetype.ENERGY_WAVE -> {
                val beamLen = max(2.5f * s, fullLen)
                val core = addLayer(
                    "Core", PrimitiveMeshFactory.createCylinder(topRadius = 0.28f * s, bottomRadius = 0.28f * s, height = beamLen, segments = 18),
                    Vec3(0f, 0f, beamLen * 0.5f), Vec3(90f, 0f, 0f), Vec3.ONE,
                    makeMat("WaveCore", spec.primaryHex, spec.deepHex, 0xFFFFFFFFL, 1.0f, spec.erosion * 0.3f, 3.2f)
                )
                val wrapA = addLayer(
                    "SpiralA", PrimitiveMeshFactory.createCylinder(topRadius = 0.48f * s, bottomRadius = 0.48f * s, height = beamLen * 0.96f, segments = 14),
                    Vec3(0f, 0f, beamLen * 0.48f), Vec3(90f, 0f, 0f), Vec3.ONE,
                    makeMat("WaveSpiralA", spec.primaryHex, spec.deepHex, coreHex, 0.90f, max(0.45f, spec.erosion), 3.6f)
                )
                val wrapB = addLayer(
                    "SpiralB", PrimitiveMeshFactory.createCylinder(topRadius = 0.68f * s, bottomRadius = 0.68f * s, height = beamLen * 0.90f, segments = 12),
                    Vec3(0f, 0f, beamLen * 0.45f), Vec3(90f, 45f, 0f), Vec3.ONE,
                    makeMat("WaveSpiralB", spec.deepHex, 0xFF061020L, spec.primaryHex, 0.80f, max(0.55f, spec.erosion), 2.8f)
                )
                val flare = addLayer(
                    "LaunchFlare", PrimitiveMeshFactory.createSphere(radius = 0.62f * s, slices = 32, stacks = 22),
                    Vec3(0f, 0f, 0.15f * s), Vec3.ZERO, Vec3.ONE,
                    makeMat("WaveFlare", coreHex, spec.primaryHex, 0xFFFFFFFFL, 0.98f, 0.25f, 4.0f)
                )
                val backFold = addLayer(
                    "ImpactBackFold", PrimitiveMeshFactory.createTorus(majorRadius = 0.85f * s, minorRadius = 0.18f * s, majorSegs = 32, minorSegs = 12),
                    Vec3(0f, 0f, beamLen * 0.95f), Vec3(90f, 0f, 0f), Vec3.ONE,
                    makeMat("WaveImpact", spec.primaryHex, spec.deepHex, 0xFFFFFFFFL, 0.92f, 0.48f, 2.5f)
                )
                keyScale5(core.id, Vec3(0.05f, 0.05f, 0.05f), Vec3(1.1f, 0.9f, 1.1f), Vec3(1.25f, 1.0f, 1.25f), Vec3(0.95f, 1.0f, 0.95f), Vec3(0.02f, 1.0f, 0.02f))
                keyScale5(wrapA.id, Vec3(0.05f, 0.05f, 0.05f), Vec3(1.2f, 1.0f, 1.2f), Vec3(1.45f, 1.05f, 1.45f), Vec3(1.1f, 1.0f, 1.1f), Vec3(0.02f, 1.0f, 0.02f))
                addKf(wrapA.id, fCharge, KeyframeProperty.ROTATION, Vec3(90f, 0f, 0f), 0f, InterpolationType.LINEAR)
                addKf(wrapA.id, fClear, KeyframeProperty.ROTATION, Vec3(90f, 720f, 0f), 0f, InterpolationType.LINEAR)
                addKf(wrapB.id, fCharge, KeyframeProperty.ROTATION, Vec3(90f, 45f, 0f), 0f, InterpolationType.LINEAR)
                addKf(wrapB.id, fClear, KeyframeProperty.ROTATION, Vec3(90f, -540f, 0f), 0f, InterpolationType.LINEAR)
                keyScale5(flare.id, Vec3(0.3f, 0.3f, 0.3f), Vec3(1.35f, 1.35f, 1.35f), Vec3(1.1f, 1.1f, 1.1f), Vec3(0.75f, 0.75f, 0.75f), Vec3(0.02f, 0.02f, 0.02f))
                keyScale5(backFold.id, Vec3(0.02f, 0.02f, 0.02f), Vec3(0.1f, 0.1f, 0.1f), Vec3(1.4f, 1.4f, 1.4f), Vec3(1.8f, 1.8f, 1.8f), Vec3(2.3f, 2.3f, 2.3f))
                addEmitter(vfxEmitters, "${spec.prefix}_Streaks", VfxParticlePreset.STREAKS, spec.pos, 0.7f * s, 90, s)
            }
            Archetype.BIG_SKY_ORB, Archetype.VIOLET_VOID -> {
                val isVoid = spec.kind == Archetype.VIOLET_VOID
                val mid = if (isVoid && spec.primaryHex == 0xFF38BDF8L) 0xFF8B5CF6L else spec.primaryHex
                val deep = if (isVoid && spec.deepHex == 0xFF0C4A6EL) 0xFF1E0A3CL else spec.deepHex
                val orbCore = addLayer(
                    "Core", PrimitiveMeshFactory.createSphere(radius = 1.15f * s, slices = 32, stacks = 22),
                    Vec3(0f, 1.2f * s, 0f), Vec3.ZERO, Vec3.ONE,
                    makeMat("OrbCore", if (isVoid) 0xFF090414L else mid, deep, if (isVoid) mid else 0xFFFFFFFFL, 1.0f, 0.28f, 2.0f)
                )
                val shell = addLayer(
                    "OuterFold", PrimitiveMeshFactory.createSphere(radius = 1.65f * s, slices = 32, stacks = 22),
                    Vec3(0f, 1.2f * s, 0f), Vec3.ZERO, Vec3.ONE,
                    makeMat("OrbShell", mid, deep, coreHex, 0.85f, max(0.50f, spec.erosion), 3.0f)
                )
                val ring = addLayer(
                    "OrbitRing", PrimitiveMeshFactory.createTorus(majorRadius = 2.0f * s, minorRadius = 0.14f * s, majorSegs = 32, minorSegs = 12),
                    Vec3(0f, 1.2f * s, 0f), Vec3(32f, 0f, 18f), Vec3.ONE,
                    makeMat("OrbRing", coreHex, mid, 0xFFFFFFFFL, 0.92f, 0.35f, 3.4f)
                )
                keyScale5(orbCore.id, Vec3(0.25f, 0.25f, 0.25f), Vec3(0.9f, 0.9f, 0.9f), Vec3(1.25f, 1.25f, 1.25f), Vec3(1.4f, 1.4f, 1.4f), Vec3(0.05f, 0.05f, 0.05f))
                keyScale5(shell.id, Vec3(0.3f, 0.3f, 0.3f), Vec3(1.0f, 1.0f, 1.0f), Vec3(1.38f, 1.38f, 1.38f), Vec3(1.55f, 1.55f, 1.55f), Vec3(0.08f, 0.08f, 0.08f))
                addKf(ring.id, fCharge, KeyframeProperty.ROTATION, Vec3(32f, 0f, 18f), 0f, InterpolationType.LINEAR)
                addKf(ring.id, fClear, KeyframeProperty.ROTATION, Vec3(32f, 540f, 198f), 0f, InterpolationType.LINEAR)
                addEmitter(vfxEmitters, "${spec.prefix}_Wisps", VfxParticlePreset.LOOSE_WISPS, Vec3(spec.pos.x, spec.pos.y + 1.2f * s, spec.pos.z), 1.4f * s, 80, s)
            }
            Archetype.GRAND_BLAST, Archetype.NUKE -> {
                val isNuke = spec.kind == Archetype.NUKE
                val mul = if (isNuke) 1.55f else 1.0f
                val dome = addLayer(
                    "DomeCore", PrimitiveMeshFactory.createSphere(radius = 1.4f * s * mul, slices = 32, stacks = 22),
                    Vec3(0f, 0.9f * s * mul, 0f), Vec3.ZERO, Vec3.ONE,
                    makeMat("BlastDome", spec.primaryHex, spec.deepHex, 0xFFFFFFFFL, 0.98f, 0.38f, 2.6f)
                )
                val collar = addLayer(
                    "ShockCollar", PrimitiveMeshFactory.createTorus(majorRadius = 2.0f * s * mul, minorRadius = 0.28f * s * mul, majorSegs = 32, minorSegs = 12),
                    Vec3(0f, 0.35f * s, 0f), Vec3(90f, 0f, 0f), Vec3.ONE,
                    makeMat("BlastCollar", coreHex, spec.primaryHex, 0xFFFFFFFFL, 0.92f, 0.50f, 2.8f)
                )
                if (isNuke) {
                    val pillar = addLayer(
                        "MushroomPillar", PrimitiveMeshFactory.createCylinder(topRadius = 0.48f * s * mul, bottomRadius = 0.62f * s * mul, height = 3.2f * s * mul, segments = 16),
                        Vec3(0f, 1.6f * s * mul, 0f), Vec3.ZERO, Vec3.ONE,
                        makeMat("NukeStem", spec.deepHex, 0xFF1F0A06L, spec.primaryHex, 0.92f, 0.52f, 2.1f)
                    )
                    keyScale5(pillar.id, Vec3(0.15f, 0.1f, 0.15f), Vec3(0.8f, 0.9f, 0.8f), Vec3(1.1f, 1.15f, 1.1f), Vec3(1.25f, 1.25f, 1.25f), Vec3(1.4f, 0.8f, 1.4f))
                }
                keyScale5(dome.id, Vec3(0.08f, 0.08f, 0.08f), Vec3(0.95f, 0.95f, 0.95f), Vec3(1.45f, 1.35f, 1.45f), Vec3(1.7f, 1.55f, 1.7f), Vec3(0.05f, 0.05f, 0.05f))
                keyScale5(collar.id, Vec3(0.15f, 0.15f, 0.15f), Vec3(0.7f, 0.7f, 0.7f), Vec3(1.45f, 1.45f, 1.0f), Vec3(2.2f, 2.2f, 0.7f), Vec3(2.8f, 2.8f, 0.2f))
                addEmitter(vfxEmitters, "${spec.prefix}_Shock", VfxParticlePreset.SHOCKWAVE_RING, spec.pos, 1.1f * s * mul, 90, s)
                if (isNuke) {
                    addEmitter(vfxEmitters, "${spec.prefix}_Debris", VfxParticlePreset.DEBRIS_ROCKS, spec.pos, 1.0f * s * mul, 60, s)
                } else {
                    addEmitter(vfxEmitters, "${spec.prefix}_Streaks", VfxParticlePreset.STREAKS, spec.pos, 1.0f * s * mul, 70, s)
                    addEmitter(vfxEmitters, "${spec.prefix}_Wisps", VfxParticlePreset.LOOSE_WISPS, spec.pos, 1.2f * s * mul, 55, s)
                }
            }
            Archetype.SPACE_ROCK_RAIN -> {
                val shardCount = 5
                for (i in 0 until shardCount) {
                    val ox = ((i - 2) * 0.95f) * s
                    val oz = ((i % 2) * 0.8f - 0.4f) * s
                    val rock = addLayer(
                        "Meteor_$i", PrimitiveMeshFactory.createSphere(radius = (0.38f + (i % 3) * 0.12f) * s, slices = 7, stacks = 5),
                        Vec3(ox, (4.2f + i * 0.7f) * s, oz), Vec3(i * 35f, i * 50f, 0f), Vec3.ONE,
                        makeMat("MeteorMat_$i", spec.primaryHex, spec.deepHex, 0xFFFDE68AL, 1.0f, 0.30f, 2.8f)
                    )
                    val dropStart = spec.startFrame + i * 3
                    val dropEnd = minOf(spec.endFrame, dropStart + max(10, span / 2))
                    addKf(rock.id, dropStart, KeyframeProperty.POSITION, Vec3(ox, (4.8f + i * 0.5f) * s, oz), 0f, InterpolationType.EASE_IN)
                    addKf(rock.id, dropEnd, KeyframeProperty.POSITION, Vec3(ox, 0.2f * s, oz), 0f, InterpolationType.EASE_IN)
                }
                addEmitter(vfxEmitters, "${spec.prefix}_Debris", VfxParticlePreset.DEBRIS_ROCKS, spec.pos, 1.8f * s, 90, s)
            }
            Archetype.FROST_BURST -> {
                for (i in 0 until 8) {
                    val ang = (i.toFloat() / 8f) * (PI * 2.0).toFloat()
                    val spike = addLayer(
                        "IceSpike_$i", PrimitiveMeshFactory.createCone(radius = 0.22f * s, height = 1.65f * s, segments = 6),
                        Vec3(cos(ang) * 0.85f * s, 0.55f * s, sin(ang) * 0.85f * s),
                        Vec3(cos(ang) * 28f, 0f, -sin(ang) * 28f), Vec3.ONE,
                        makeMat("FrostMat_$i", spec.primaryHex, spec.deepHex, 0xFFFFFFFFL, 0.94f, 0.22f, 1.4f, 0.72f)
                    )
                    keyScale5(spike.id, Vec3(0.05f, 0.05f, 0.05f), Vec3(1.1f, 1.2f, 1.1f), Vec3(1.0f, 1.0f, 1.0f), Vec3(0.95f, 0.95f, 0.95f), Vec3(0.02f, 0.02f, 0.02f))
                }
                addEmitter(vfxEmitters, "${spec.prefix}_Shards", VfxParticlePreset.SPARKS, spec.pos, 1.2f * s, 70, s)
            }
            Archetype.GOLDEN_AURA -> {
                val auraHex = if (spec.primaryHex == 0xFF38BDF8L) 0xFFFACC15L else spec.primaryHex
                val auraDeep = if (spec.deepHex == 0xFF0C4A6EL) 0xFF92400EL else spec.deepHex
                val shell = addLayer(
                    "AuraColumn", PrimitiveMeshFactory.createCylinder(topRadius = 0.65f * s, bottomRadius = 0.82f * s, height = 2.4f * s, segments = 16),
                    Vec3(0f, 1.2f * s, 0f), Vec3.ZERO, Vec3.ONE,
                    makeMat("AuraMat", auraHex, auraDeep, 0xFFFFFFFFL, 0.82f, 0.58f, 3.8f, 0.82f)
                )
                keyScale5(shell.id, Vec3(0.3f, 0.4f, 0.3f), Vec3(1.05f, 1.05f, 1.05f), Vec3(1.22f, 1.12f, 1.22f), Vec3(1.0f, 1.0f, 1.0f), Vec3(0.15f, 0.8f, 0.15f))
                addEmitter(vfxEmitters, "${spec.prefix}_Wisps", VfxParticlePreset.LOOSE_WISPS, spec.pos, 0.85f * s, 80, s)
            }
            Archetype.SKY_ZAPPER -> {
                val bolt = addLayer(
                    "MainBolt", PrimitiveMeshFactory.createCylinder(topRadius = 0.16f * s, bottomRadius = 0.20f * s, height = 6.5f * s, segments = 10),
                    Vec3(0f, 3.25f * s, 0f), Vec3(0f, 0f, 4f), Vec3.ONE,
                    makeMat("BoltCore", 0xFFF8FAFCL, spec.primaryHex, 0xFFFFFFFFL, 1.0f, 0.34f, 6.0f)
                )
                val halo = addLayer(
                    "ArcHalo", PrimitiveMeshFactory.createCylinder(topRadius = 0.40f * s, bottomRadius = 0.48f * s, height = 6.5f * s, segments = 10),
                    Vec3(0f, 3.25f * s, 0f), Vec3(0f, 0f, -4f), Vec3.ONE,
                    makeMat("BoltHalo", spec.primaryHex, spec.deepHex, 0xFFFFFFFFL, 0.84f, 0.62f, 5.2f)
                )
                keyScale5(bolt.id, Vec3(0.02f, 1.0f, 0.02f), Vec3(1.5f, 1.0f, 1.5f), Vec3(1.1f, 1.0f, 1.1f), Vec3(0.6f, 1.0f, 0.6f), Vec3(0.02f, 1.0f, 0.02f))
                keyScale5(halo.id, Vec3(0.02f, 1.0f, 0.02f), Vec3(1.7f, 1.0f, 1.7f), Vec3(1.3f, 1.0f, 1.3f), Vec3(0.8f, 1.0f, 0.8f), Vec3(0.02f, 1.0f, 0.02f))
                addEmitter(vfxEmitters, "${spec.prefix}_Streaks", VfxParticlePreset.STREAKS, spec.pos, 0.9f * s, 85, s)
            }
            Archetype.MOON_SLASH -> {
                val arc = addLayer(
                    "SlashArc", PrimitiveMeshFactory.createTorus(majorRadius = 1.65f * s, minorRadius = 0.14f * s, majorSegs = 32, minorSegs = 12),
                    Vec3(0f, 0.9f * s, 0.4f * s), Vec3(18f, 0f, 35f), Vec3(1.35f, 0.35f, 1.0f),
                    makeMat("SlashMat", spec.primaryHex, spec.deepHex, 0xFFFFFFFFL, 0.96f, 0.44f, 4.5f)
                )
                addKf(arc.id, fCharge, KeyframeProperty.ROTATION, Vec3(18f, -120f, 35f), 0f, InterpolationType.EASE_OUT)
                addKf(arc.id, fHit, KeyframeProperty.ROTATION, Vec3(18f, 65f, 35f), 0f, InterpolationType.EASE_OUT)
                addKf(arc.id, fClear, KeyframeProperty.ROTATION, Vec3(18f, 190f, 35f), 0f, InterpolationType.EASE_IN)
                keyScale5(arc.id, Vec3(0.15f, 0.15f, 0.15f), Vec3(1.45f, 0.38f, 1.1f), Vec3(1.65f, 0.42f, 1.25f), Vec3(1.8f, 0.28f, 1.3f), Vec3(0.05f, 0.05f, 0.05f))
                addEmitter(vfxEmitters, "${spec.prefix}_Sparks", VfxParticlePreset.SPARKS, spec.pos, 1.1f * s, 70, s)
            }
            Archetype.WATER_SERPENT, Archetype.TORNADO_VORTEX -> {
                val rings = 5
                for (i in 0 until rings) {
                    val t = i.toFloat() / (rings - 1).coerceAtLeast(1)
                    val rad = (0.45f + t * 1.15f) * s
                    val y = (0.35f + i * 0.62f) * s
                    val coil = addLayer(
                        "Coil_$i", PrimitiveMeshFactory.createTorus(majorRadius = rad, minorRadius = (0.14f + t * 0.04f) * s, majorSegs = 32, minorSegs = 12),
                        Vec3(0f, y, 0f), Vec3(90f + (if (i % 2 == 0) 10f else -10f), i * 35f, 0f), Vec3.ONE,
                        makeMat("Vortex_$i", spec.primaryHex, spec.deepHex, coreHex, 0.90f, 0.48f + t * 0.15f, 3.2f + i * 0.3f)
                    )
                    val dir = if (i % 2 == 0) 1f else -1f
                    addKf(coil.id, fCharge, KeyframeProperty.ROTATION, Vec3(90f, i * 35f, 0f), 0f, InterpolationType.LINEAR)
                    addKf(coil.id, fClear, KeyframeProperty.ROTATION, Vec3(90f, i * 35f + dir * 720f, 0f), 0f, InterpolationType.LINEAR)
                }
                addEmitter(vfxEmitters, "${spec.prefix}_Wisps", VfxParticlePreset.LOOSE_WISPS, spec.pos, 1.0f * s, 85, s)
            }
        }

        if (spec.ground) {
            val groundRing = addLayer(
                "GroundRing",
                PrimitiveMeshFactory.createTorus(majorRadius = 1.35f * s, minorRadius = 0.08f * s, majorSegs = 32, minorSegs = 12),
                Vec3(0f, -spec.pos.y + 0.04f, 0f), Vec3.ZERO, Vec3.ONE,
                makeMat("GroundRingMat", spec.primaryHex, spec.deepHex, coreHex, 0.85f, 0.56f, 2.0f)
            )
            keyScale5(groundRing.id, Vec3(0.25f, 0.35f, 0.25f), Vec3(1.15f, 0.45f, 1.15f), Vec3(1.85f, 0.35f, 1.85f), Vec3(2.35f, 0.20f, 2.35f), Vec3(2.80f, 0.05f, 2.80f))
        }

        if (spec.impactFrames) {
            impactFrameList += ImpactFrameEvent(
                triggerFrame = fHit,
                dimFrames = 1,
                flashFrames = 3,
                hitScreenX = 0.5f,
                hitScreenY = 0.5f,
                radialLines = true,
                safeMode = false
            ).clamped()
        }

        // Preserve target horizontal reach info on root metadata log
        log("Added AAA VFX '${root.name}' (${spec.kind.key}, reach=${"%.1f".format(horizLen)}m, impact=${spec.impactFrames})")
        return root.name
    }

    private fun addEmitter(
        list: MutableList<VfxEmitterConfig>,
        name: String,
        preset: VfxParticlePreset,
        pos: Vec3,
        radius: Float,
        count: Int,
        scale: Float
    ) {
        val existingTotal = list.sumOf { if (it.enabled) it.count else 0 }
        val room = (VfxEmitterConfig.MAX_PARTICLES - existingTotal).coerceAtLeast(0)
        if (room < 16) return
        list += VfxEmitterConfig(
            name = name,
            preset = preset,
            position = pos,
            radius = radius.coerceIn(0.05f, 20f),
            count = count.coerceIn(16, room),
            scale = scale.coerceIn(0.1f, 5f),
            seed = (name.hashCode() and 0x7FFF) + 17,
            enabled = true
        ).clamped()
    }

    private fun addImpactCameraShake(
        nodes: MutableList<SceneNode>,
        keyframes: MutableList<Keyframe>,
        triggerFrame: Int,
        amp: Float,
        addKf: (String, Int, KeyframeProperty, Vec3, Float, InterpolationType) -> Unit
    ) {
        val cam = nodes.firstOrNull { it.nodeType == NodeType.CAMERA } ?: return
        val basePos = cam.transform.position
        val hasBase = keyframes.any { it.targetNodeId == cam.id && it.frame == triggerFrame && it.property == KeyframeProperty.POSITION }
        if (!hasBase) {
            addKf(cam.id, (triggerFrame - 1).coerceAtLeast(0), KeyframeProperty.POSITION, basePos, 0f, InterpolationType.LINEAR)
        }
        addKf(cam.id, triggerFrame, KeyframeProperty.POSITION, Vec3(basePos.x + amp, basePos.y - amp * 0.6f, basePos.z), 0f, InterpolationType.LINEAR)
        addKf(cam.id, triggerFrame + 1, KeyframeProperty.POSITION, Vec3(basePos.x - amp * 0.8f, basePos.y + amp * 0.5f, basePos.z), 0f, InterpolationType.LINEAR)
        addKf(cam.id, triggerFrame + 3, KeyframeProperty.POSITION, Vec3(basePos.x + amp * 0.3f, basePos.y - amp * 0.2f, basePos.z), 0f, InterpolationType.LINEAR)
        addKf(cam.id, triggerFrame + 6, KeyframeProperty.POSITION, basePos, 0f, InterpolationType.EASE_OUT)
    }

    private fun reparentByName(nodes: MutableList<SceneNode>, childName: String, newParentId: String) {
        val idx = nodes.indexOfFirst { it.name == childName }
        if (idx >= 0) {
            nodes[idx] = nodes[idx].copy(parentId = newParentId)
        }
    }

    private fun collectSubtreeIds(nodes: List<SceneNode>, rootId: String): Set<String> {
        val out = mutableSetOf(rootId)
        val queue = ArrayDeque<String>()
        queue.add(rootId)
        while (queue.isNotEmpty()) {
            val pid = queue.removeFirst()
            for (n in nodes) {
                if (n.parentId == pid && out.add(n.id)) {
                    queue.add(n.id)
                }
            }
        }
        return out
    }

    private fun optVec3(cmd: JSONObject, key: String, fallback: Vec3): Vec3 {
        val arr = cmd.optJSONArray(key) ?: return fallback
        if (arr.length() < 3) return fallback
        return Vec3(
            arr.optDouble(0, fallback.x.toDouble()).toFloat(),
            arr.optDouble(1, fallback.y.toDouble()).toFloat(),
            arr.optDouble(2, fallback.z.toDouble()).toFloat()
        )
    }
}
