package com.example.engine.animation

import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.EasingCurve
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.Math3D
import com.example.engine.model.ProceduralMotionConfig
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3

data class EvaluatedNodeState(
    val nodeId: String,
    val visible: Boolean,
    val transform: Transform3D,
    val worldMatrix: FloatArray,
    val boneRotations: Map<String, Vec3>,
    val cameraFov: Float,
    val facialState: FacialAnimationState = FacialAnimationState.NEUTRAL,
    val lightIntensityMultiplier: Float = 1.0f
)

data class EvaluatedScene(
    val frame: Float,
    val nodeStates: Map<String, EvaluatedNodeState>
)

object AnimationEvaluator {

    private const val MODULAR_CROSSFADE_FRAMES = 6f

    /**
     * Pre-grouped and pre-sorted immutable keyframe & clip index for a given
     * `(TimelineState.keyframes, TimelineState.clips)` pair.
     * Keyed by reference identity (`===`) so 60 FPS playback / scrubbing hits in O(1)
     * with ZERO filtering, sorting, or ArrayList allocations per frame.
     */
    private class NodeTrackIndex(
        val posKfs: List<Keyframe>,
        val rotKfs: List<Keyframe>,
        val scaleKfs: List<Keyframe>,
        val fovKfs: List<Keyframe>,
        val visKfs: List<Keyframe>,
        val boneRotKfs: Map<String, List<Keyframe>>,
        val hasAnyKeyframes: Boolean
    )

    private class NodeClipIndex(
        val legacyClips: List<AnimationClipTrack>,
        val fullBodyClips: List<AnimationClipTrack>,
        val modularClips: List<AnimationClipTrack>
    )

    private class TimelineTrackIndex(
        val keyframesRef: List<Keyframe>,
        val clipsRef: List<AnimationClipTrack>,
        val tracksByNode: Map<String, NodeTrackIndex>,
        val clipsByNode: Map<String, NodeClipIndex>
    )

    @Volatile
    private var cachedIndexPrimary: TimelineTrackIndex? = null

    @Volatile
    private var cachedIndexSecondary: TimelineTrackIndex? = null

    private fun getOrBuildTimelineIndex(timeline: com.example.engine.model.TimelineState): TimelineTrackIndex {
        val kfsRef = timeline.keyframes
        val clipsRef = timeline.clips
        cachedIndexPrimary?.let { c ->
            if (c.keyframesRef === kfsRef && c.clipsRef === clipsRef) return c
        }
        cachedIndexSecondary?.let { c ->
            if (c.keyframesRef === kfsRef && c.clipsRef === clipsRef) return c
        }
        val built = buildTimelineIndex(kfsRef, clipsRef)
        cachedIndexSecondary = cachedIndexPrimary
        cachedIndexPrimary = built
        return built
    }

    private fun buildTimelineIndex(
        keyframes: List<Keyframe>,
        clips: List<AnimationClipTrack>
    ): TimelineTrackIndex {
        val tracksByNode: Map<String, NodeTrackIndex> = if (keyframes.isEmpty()) {
            emptyMap()
        } else {
            val rawByNode = HashMap<String, ArrayList<Keyframe>>()
            for (i in 0 until keyframes.size) {
                val kf = keyframes[i]
                rawByNode.getOrPut(kf.targetNodeId) { ArrayList(4) }.add(kf)
            }
            val map = HashMap<String, NodeTrackIndex>(rawByNode.size * 2)
            for ((nodeId, list) in rawByNode) {
                var pos: ArrayList<Keyframe>? = null
                var rot: ArrayList<Keyframe>? = null
                var scl: ArrayList<Keyframe>? = null
                var fov: ArrayList<Keyframe>? = null
                var vis: ArrayList<Keyframe>? = null
                var boneMap: HashMap<String, ArrayList<Keyframe>>? = null
                for (i in 0 until list.size) {
                    val kf = list[i]
                    when (kf.property) {
                        KeyframeProperty.POSITION -> if (kf.targetBoneId == null) {
                            (pos ?: ArrayList<Keyframe>(4).also { pos = it }).add(kf)
                        }
                        KeyframeProperty.ROTATION -> if (kf.targetBoneId == null) {
                            (rot ?: ArrayList<Keyframe>(4).also { rot = it }).add(kf)
                        }
                        KeyframeProperty.SCALE -> if (kf.targetBoneId == null) {
                            (scl ?: ArrayList<Keyframe>(4).also { scl = it }).add(kf)
                        }
                        KeyframeProperty.CAMERA_FOV -> {
                            (fov ?: ArrayList<Keyframe>(4).also { fov = it }).add(kf)
                        }
                        KeyframeProperty.VISIBILITY -> {
                            (vis ?: ArrayList<Keyframe>(4).also { vis = it }).add(kf)
                        }
                        KeyframeProperty.BONE_ROTATION -> {
                            val bId = kf.targetBoneId
                            if (bId != null) {
                                val bm = boneMap ?: HashMap<String, ArrayList<Keyframe>>(8).also { boneMap = it }
                                bm.getOrPut(bId) { ArrayList(4) }.add(kf)
                            }
                        }
                    }
                }
                fun sortIfNeeded(a: ArrayList<Keyframe>?): List<Keyframe> {
                    if (a == null || a.isEmpty()) return emptyList()
                    if (a.size > 1) a.sortBy { it.frame }
                    return a
                }
                val sortedBones: Map<String, List<Keyframe>> = boneMap?.let { bm ->
                    val out = HashMap<String, List<Keyframe>>(bm.size * 2)
                    for ((bId, bList) in bm) {
                        if (bList.size > 1) bList.sortBy { it.frame }
                        out[bId] = bList
                    }
                    out
                } ?: emptyMap()
                map[nodeId] = NodeTrackIndex(
                    posKfs = sortIfNeeded(pos),
                    rotKfs = sortIfNeeded(rot),
                    scaleKfs = sortIfNeeded(scl),
                    fovKfs = sortIfNeeded(fov),
                    visKfs = sortIfNeeded(vis),
                    boneRotKfs = sortedBones,
                    hasAnyKeyframes = true
                )
            }
            map
        }

        val clipsByNode: Map<String, NodeClipIndex> = if (clips.isEmpty()) {
            emptyMap()
        } else {
            val rawByNode = HashMap<String, ArrayList<AnimationClipTrack>>()
            for (i in 0 until clips.size) {
                val c = clips[i]
                if (c.enabled) {
                    rawByNode.getOrPut(c.targetNodeId) { ArrayList(2) }.add(c)
                }
            }
            val map = HashMap<String, NodeClipIndex>(rawByNode.size * 2)
            for ((nodeId, list) in rawByNode) {
                var legacy: ArrayList<AnimationClipTrack>? = null
                var fullBody: ArrayList<AnimationClipTrack>? = null
                var modular: ArrayList<AnimationClipTrack>? = null
                for (i in 0 until list.size) {
                    val clip = list[i]
                    when {
                        FullBodyAnimationCatalog.isFullBodyClipPresetId(clip.presetId) -> {
                            (fullBody ?: ArrayList<AnimationClipTrack>(2).also { fullBody = it }).add(clip)
                        }
                        ModularActionEngine.isModularClipPresetId(clip.presetId) -> {
                            (modular ?: ArrayList<AnimationClipTrack>(2).also { modular = it }).add(clip)
                        }
                        else -> {
                            (legacy ?: ArrayList<AnimationClipTrack>(2).also { legacy = it }).add(clip)
                        }
                    }
                }
                fullBody?.let { if (it.size > 1) it.sortBy { c -> c.startFrame } }
                modular?.let { if (it.size > 1) it.sortBy { c -> c.startFrame } }
                map[nodeId] = NodeClipIndex(
                    legacyClips = legacy ?: emptyList(),
                    fullBodyClips = fullBody ?: emptyList(),
                    modularClips = modular ?: emptyList()
                )
            }
            map
        }

        return TimelineTrackIndex(keyframes, clips, tracksByNode, clipsByNode)
    }

    /**
     * Thread-local reusable scratch buffers for per-frame evaluation temporaries.
     * Every container is cleared at the start of [evaluate] so stale state from a previous
     * frame or deleted node can never leak across evaluations.
     */
    private class EvaluationScratch {
        val nodeMap = HashMap<String, SceneNode>(32)
        val localTransforms = HashMap<String, Transform3D>(32)
        val visibilities = HashMap<String, Boolean>(32)
        val bonePoseMaps = HashMap<String, Map<String, Vec3>>(32)
        val fovs = HashMap<String, Float>(32)
        val facialStates = HashMap<String, FacialAnimationState>(32)
        val lightMultipliers = HashMap<String, Float>(16)
        val worldCache = HashMap<String, FloatArray>(32)
        val boneWorldCache = HashMap<String, Map<String, FloatArray>>(16)
        val visiting = HashSet<String>(16)
        val matPoolA = FloatArray(16)
        val matPoolB = FloatArray(16)
        val matPoolC = FloatArray(16)

        fun clearAll() {
            nodeMap.clear()
            localTransforms.clear()
            visibilities.clear()
            bonePoseMaps.clear()
            fovs.clear()
            facialStates.clear()
            lightMultipliers.clear()
            worldCache.clear()
            boneWorldCache.clear()
            visiting.clear()
        }
    }

    private val scratchPool = object : ThreadLocal<EvaluationScratch>() {
        override fun initialValue(): EvaluationScratch = EvaluationScratch()
    }

    private fun writeTranslationMat(out: FloatArray, tx: Float, ty: Float, tz: Float) {
        out[0] = 1f; out[1] = 0f; out[2] = 0f; out[3] = 0f
        out[4] = 0f; out[5] = 1f; out[6] = 0f; out[7] = 0f
        out[8] = 0f; out[9] = 0f; out[10] = 1f; out[11] = 0f
        out[12] = tx; out[13] = ty; out[14] = tz; out[15] = 1f
    }

    private fun multiplyMat4Into(a: FloatArray, b: FloatArray, out: FloatArray) {
        for (col in 0..3) {
            val c4 = col * 4
            val b0 = b[c4]
            val b1 = b[c4 + 1]
            val b2 = b[c4 + 2]
            val b3 = b[c4 + 3]
            out[c4]     = a[0] * b0 + a[4] * b1 + a[8]  * b2 + a[12] * b3
            out[c4 + 1] = a[1] * b0 + a[5] * b1 + a[9]  * b2 + a[13] * b3
            out[c4 + 2] = a[2] * b0 + a[6] * b1 + a[10] * b2 + a[14] * b3
            out[c4 + 3] = a[3] * b0 + a[7] * b1 + a[11] * b2 + a[15] * b3
        }
    }

    /**
     * Fast single-node local transform evaluation for UI HUD readouts (eliminates evaluating
     * all N scene nodes on the UI main thread when only the selected node's transform is shown).
     * Bit-for-bit identical to `evaluate(scene, frame).nodeStates[nodeId]?.transform`.
     */
    fun evaluateSingleNodeTransform(
        scene: SceneDocument,
        nodeId: String,
        frame: Float = scene.timeline.currentFrame
    ): Transform3D? {
        val node = scene.nodes.firstOrNull { it.id == nodeId } ?: return null
        val timeline = scene.timeline
        val index = getOrBuildTimelineIndex(timeline)
        val timeSec = frame / timeline.fps.coerceAtLeast(1).toFloat()
        val trackIdx = index.tracksByNode[node.id]
        val clipIdx = index.clipsByNode[node.id]

        var pos = if (trackIdx != null && trackIdx.posKfs.isNotEmpty()) {
            interpolateVec3Sorted(trackIdx.posKfs, KeyframeProperty.POSITION, null, frame, node.transform.position)
        } else {
            node.transform.position
        }
        var rot = if (trackIdx != null && trackIdx.rotKfs.isNotEmpty()) {
            interpolateVec3Sorted(trackIdx.rotKfs, KeyframeProperty.ROTATION, null, frame, node.transform.rotation)
        } else {
            node.transform.rotation
        }
        val scl = if (trackIdx != null && trackIdx.scaleKfs.isNotEmpty()) {
            interpolateVec3Sorted(trackIdx.scaleKfs, KeyframeProperty.SCALE, null, frame, node.transform.scale)
        } else {
            node.transform.scale
        }

        // Fast zero-allocation return when no clips, locomotion, spring bones, or procedural motion affect root transform
        val locoCfg = node.locomotionConfig
        val pm = node.proceduralMotion
        if (clipIdx == null &&
            (locoCfg == null || !locoCfg.enabled) &&
            (node.springBones.isEmpty() || node.skeleton?.bones?.isNotEmpty() == true) &&
            (!pm.swayEnabled && !pm.spinEnabled)
        ) {
            return Transform3D(pos, rot, scl)
        }

        // Full root-transform parity when clips / locomotion / unrigged spring / procedural motion apply
        val legacyClips = clipIdx?.legacyClips ?: emptyList()
        for (i in 0 until legacyClips.size) {
            val clip = legacyClips[i]
            val endFrame = clip.startFrame + clip.durationFrames
            if (frame >= clip.startFrame && (clip.loop || frame <= endFrame)) {
                val localF = (frame - clip.startFrame) * clip.speed
                val cycleLen = clip.durationFrames.coerceAtLeast(1).toFloat()
                val phase = if (clip.loop) {
                    ((localF % cycleLen) + cycleLen) % cycleLen / cycleLen
                } else {
                    (localF / cycleLen).coerceIn(0f, 1f)
                }
                val (hipDelta, _) = AnimationPresets.evaluatePreset(clip.presetId, phase)
                pos += hipDelta
            }
        }

        var hasActiveFullBody = false
        var activeFullBodySpec: FullBodyAnimationSpec? = null
        var fullBodyRootPosApplied = Vec3.ZERO

        val sortedFullBody = clipIdx?.fullBodyClips ?: emptyList()
        if (sortedFullBody.isNotEmpty()) {
            val activeFullBodyIdx = sortedFullBody.indexOfLast { clip ->
                val spec = FullBodyAnimationCatalog.decodeClipId(clip.presetId)?.let { FullBodyAnimationCatalog.byId(it) }
                val holdsAfterEnd = !clip.loop && spec?.motionShape == FullBodyMotionShape.ONE_SHOT_HOLD
                val endFrame = clip.startFrame + clip.durationFrames
                frame >= clip.startFrame && (clip.loop || holdsAfterEnd || frame <= endFrame)
            }
            if (activeFullBodyIdx >= 0) {
                val activeClip = sortedFullBody[activeFullBodyIdx]
                val animId = FullBodyAnimationCatalog.decodeClipId(activeClip.presetId)
                if (animId != null) {
                    val spec = FullBodyAnimationCatalog.byId(animId)
                    fun evalFullBodyPhase(clip: AnimationClipTrack): Float {
                        val effectiveSpeed = clip.speed.coerceIn(0.25f, 4.0f)
                        val localF = (frame - clip.startFrame) * effectiveSpeed
                        val cycleLen = clip.durationFrames.coerceAtLeast(1).toFloat()
                        return if (clip.loop) {
                            ((localF % cycleLen) + cycleLen) % cycleLen / cycleLen
                        } else {
                            (localF / cycleLen).coerceIn(0f, 1f)
                        }
                    }
                    val activePhase = evalFullBodyPhase(activeClip)
                    var fullBodyRes = FullBodyAnimationCatalog.evaluate(animId, activePhase, timeSec, skeleton = node.skeleton)
                    val framesSinceStart = frame - activeClip.startFrame
                    if (activeFullBodyIdx > 0 && framesSinceStart in 0f..MODULAR_CROSSFADE_FRAMES) {
                        val prevClip = sortedFullBody[activeFullBodyIdx - 1]
                        val prevId = FullBodyAnimationCatalog.decodeClipId(prevClip.presetId)
                        if (prevId != null) {
                            val prevRes = FullBodyAnimationCatalog.evaluate(prevId, evalFullBodyPhase(prevClip), timeSec, skeleton = node.skeleton)
                            val blendWeight = (framesSinceStart / MODULAR_CROSSFADE_FRAMES).coerceIn(0f, 1f)
                            fullBodyRes = FullBodyAnimationCatalog.blendResults(prevRes, fullBodyRes, blendWeight)
                        }
                    }
                    val skel = node.skeleton
                    if (skel != null && skel.bones.isNotEmpty()) {
                        pos += fullBodyRes.rootPositionDelta
                        rot += fullBodyRes.rootRotationDelta
                        fullBodyRootPosApplied = fullBodyRes.rootPositionDelta
                    } else {
                        val linkedSel = FullBodyAnimationCatalog.toLinkedModularSelection(animId, activeClip.durationFrames)
                        val fallback = UniversalBoneMapper.evaluateUnriggedFallbackMotion(linkedSel, activePhase, timeSec)
                        pos += fullBodyRes.rootPositionDelta + fallback.positionDelta
                        rot += fullBodyRes.rootRotationDelta + fallback.rotationDeltaDeg
                        fullBodyRootPosApplied = fullBodyRes.rootPositionDelta + fallback.positionDelta
                    }
                    hasActiveFullBody = true
                    activeFullBodySpec = spec
                }
            }
        }

        val sortedModular = clipIdx?.modularClips ?: emptyList()
        if (sortedModular.isNotEmpty()) {
            val activeModularIdx = sortedModular.indexOfLast { clip ->
                val endFrame = clip.startFrame + clip.durationFrames
                frame >= clip.startFrame && (clip.loop || frame <= endFrame)
            }
            if (activeModularIdx >= 0) {
                val activeClip = sortedModular[activeModularIdx]
                val activeSel = ModularActionEngine.decodeSelection(activeClip.presetId, activeClip.durationFrames)
                if (activeSel != null) {
                    fun evalPhase(clip: AnimationClipTrack, sel: ModularControlSelection): Float {
                        val effectiveSpeed = (clip.speed * sel.speed).coerceIn(0.25f, 4.0f)
                        val localF = (frame - clip.startFrame) * effectiveSpeed
                        val cycleLen = clip.durationFrames.coerceAtLeast(1).toFloat()
                        return if (clip.loop) {
                            ((localF % cycleLen) + cycleLen) % cycleLen / cycleLen
                        } else {
                            (localF / cycleLen).coerceIn(0f, 1f)
                        }
                    }
                    fun evalClip(clip: AnimationClipTrack, sel: ModularControlSelection): ModularEvaluationResult =
                        ModularActionEngine.evaluate(sel, evalPhase(clip, sel), timeSec)
                    var modularRes = evalClip(activeClip, activeSel)
                    val crossFadeFrames = (activeSel.crossFadeSec * timeline.fps.coerceAtLeast(1)).coerceIn(0f, 30f)
                    val framesSinceStart = frame - activeClip.startFrame
                    if (activeModularIdx > 0 && crossFadeFrames > 0.01f && framesSinceStart in 0f..crossFadeFrames) {
                        val prevClip = sortedModular[activeModularIdx - 1]
                        val prevSel = ModularActionEngine.decodeSelection(prevClip.presetId, prevClip.durationFrames)
                        if (prevSel != null) {
                            val prevRes = evalClip(prevClip, prevSel)
                            val blendWeight = (framesSinceStart / crossFadeFrames).coerceIn(0f, 1f)
                            modularRes = ModularActionEngine.blendResults(prevRes, modularRes, blendWeight)
                        }
                    }
                    val skel = node.skeleton
                    if (skel != null && skel.bones.isNotEmpty()) {
                        if (hasActiveFullBody) {
                            val overrideLegs = activeSel.legPartId != null && activeSel.legPartId != activeFullBodySpec?.legPartId
                            if (overrideLegs) {
                                pos = pos - fullBodyRootPosApplied + modularRes.hipDelta
                            }
                        } else {
                            pos += modularRes.hipDelta
                        }
                    } else if (!hasActiveFullBody) {
                        val fallback = UniversalBoneMapper.evaluateUnriggedFallbackMotion(
                            activeSel,
                            evalPhase(activeClip, activeSel),
                            timeSec
                        )
                        pos += fallback.positionDelta
                        rot += fallback.rotationDeltaDeg
                    }
                }
            }
        }

        if (locoCfg != null && locoCfg.enabled && !hasActiveFullBody) {
            val locoPose = ActionLocomotionEngine.evaluateBlended(locoCfg, frame, timeline.fps)
            val skel = node.skeleton
            val hasExplicitPos = trackIdx?.posKfs?.isNotEmpty() == true
            if (!hasExplicitPos) {
                pos += locoPose.rootPosDelta
            }
            if ((skel == null || skel.bones.isEmpty()) && trackIdx?.rotKfs?.isNotEmpty() != true) {
                rot += locoPose.rootRotDeltaDeg
            }
        }

        if (node.springBones.isNotEmpty() && (node.skeleton == null || node.skeleton.bones.isEmpty())) {
            val motionAmp = if (hasActiveFullBody || (locoCfg != null && locoCfg.enabled) || trackIdx?.hasAnyKeyframes == true) 1.0f else 0.35f
            for (sIdx in 0 until node.springBones.size) {
                val sb = node.springBones[sIdx]
                val seed = ((node.id.hashCode() * 31 + sb.boneName.hashCode() + sIdx * 17) and 0xFF) * 0.05f
                val bounceDeg = SpringBoneEngine.evaluateSpringRotationDeg(
                    config = sb,
                    timeSec = timeSec,
                    parentMotionAmp = motionAmp,
                    phaseSeed = seed
                )
                rot = Vec3(rot.x + bounceDeg.x * 0.45f, rot.y + bounceDeg.y * 0.35f, rot.z + bounceDeg.z * 0.45f)
            }
        }

        if (pm.swayEnabled || pm.spinEnabled) {
            var rx = rot.x
            var ry = rot.y
            var rz = rot.z
            if (pm.swayEnabled) {
                val deltaDeg = kotlin.math.sin(timeSec * pm.swaySpeed + pm.swayPhase) * pm.swayAmplitudeDeg
                when (pm.swayAxis.uppercase()) {
                    "X" -> rx += deltaDeg
                    "Y" -> ry += deltaDeg
                    else -> rz += deltaDeg
                }
            }
            if (pm.spinEnabled) {
                val deltaDeg = timeSec * pm.spinDegPerSec
                when (pm.spinAxis.uppercase()) {
                    "X" -> rx += deltaDeg
                    "Z" -> rz += deltaDeg
                    else -> ry += deltaDeg
                }
            }
            rot = Vec3(rx, ry, rz)
        }

        return Transform3D(pos, rot, scl)
    }

    fun evaluate(scene: SceneDocument, frame: Float = scene.timeline.currentFrame): EvaluatedScene {
        val timeline = scene.timeline
        val scratch = scratchPool.get() ?: EvaluationScratch().also { scratchPool.set(it) }
        scratch.clearAll()

        val nodeMap = scratch.nodeMap
        for (i in 0 until scene.nodes.size) {
            val n = scene.nodes[i]
            nodeMap[n.id] = n
        }
        val localTransforms = scratch.localTransforms
        val visibilities = scratch.visibilities
        val bonePoseMaps = scratch.bonePoseMaps
        val fovs = scratch.fovs
        val facialStates = scratch.facialStates
        val lightMultipliers = scratch.lightMultipliers

        val index = getOrBuildTimelineIndex(timeline)
        val timeSec = frame / timeline.fps.coerceAtLeast(1).toFloat()

        for (nodeIdx in 0 until scene.nodes.size) {
            val node = scene.nodes[nodeIdx]
            val layerHidden = timeline.hiddenTrackNodeIds.contains(node.id) ||
                scene.hiddenLayers.contains(node.layerName)
            val trackIdx = index.tracksByNode[node.id]
            val clipIdx = index.clipsByNode[node.id]

            var pos = if (trackIdx != null && trackIdx.posKfs.isNotEmpty()) {
                interpolateVec3Sorted(trackIdx.posKfs, KeyframeProperty.POSITION, null, frame, node.transform.position)
            } else {
                node.transform.position
            }
            var rot = if (trackIdx != null && trackIdx.rotKfs.isNotEmpty()) {
                interpolateVec3Sorted(trackIdx.rotKfs, KeyframeProperty.ROTATION, null, frame, node.transform.rotation)
            } else {
                node.transform.rotation
            }
            val scl = if (trackIdx != null && trackIdx.scaleKfs.isNotEmpty()) {
                interpolateVec3Sorted(trackIdx.scaleKfs, KeyframeProperty.SCALE, null, frame, node.transform.scale)
            } else {
                node.transform.scale
            }
            val kfVisible = if (trackIdx != null && trackIdx.visKfs.isNotEmpty()) {
                interpolateBoolSorted(trackIdx.visKfs, frame, node.visible)
            } else {
                node.visible
            }
            val defaultFov = node.camera?.fov ?: 45f
            val fov = if (trackIdx != null && trackIdx.fovKfs.isNotEmpty()) {
                interpolateFloatSorted(trackIdx.fovKfs, frame, defaultFov)
            } else {
                defaultFov
            }

            // Zero-allocation fast path when a node has no skeleton, no clips, no locomotion, and no spring bones
            val skelBones = node.skeleton?.bones
            val hasSkeleton = skelBones != null && skelBones.isNotEmpty()
            val needsBoneMap = hasSkeleton || clipIdx != null ||
                (node.locomotionConfig?.enabled == true) ||
                node.springBones.isNotEmpty()
            val boneRotations: MutableMap<String, Vec3>? = if (needsBoneMap) {
                val cap = if (skelBones != null && skelBones.isNotEmpty()) (skelBones.size * 2).coerceAtLeast(16) else 8
                LinkedHashMap<String, Vec3>(cap).also { map ->
                    if (skelBones != null) {
                        for (bIdx in 0 until skelBones.size) {
                            val bone = skelBones[bIdx]
                            map[bone.id] = bone.poseRotation
                        }
                    }
                }
            } else {
                null
            }

            // Apply active skeletal animation clips on this node (zero allocations when clipIdx == null)
            val legacyClips = clipIdx?.legacyClips ?: emptyList()
            for (cIdx in 0 until legacyClips.size) {
                val clip = legacyClips[cIdx]
                val endFrame = clip.startFrame + clip.durationFrames
                if (frame >= clip.startFrame && (clip.loop || frame <= endFrame)) {
                    val localF = (frame - clip.startFrame) * clip.speed
                    val cycleLen = clip.durationFrames.coerceAtLeast(1).toFloat()
                    val phase = if (clip.loop) {
                        ((localF % cycleLen) + cycleLen) % cycleLen / cycleLen
                    } else {
                        (localF / cycleLen).coerceIn(0f, 1f)
                    }
                    val (hipDelta, presetBones) = AnimationPresets.evaluatePreset(clip.presetId, phase)
                    pos += hipDelta
                    val skel = node.skeleton
                    val bMap = boneRotations!!
                    if (skel != null && skel.bones.isNotEmpty()) {
                        val remapped = UniversalBoneMapper.remapBoneRotations(skel, presetBones)
                        remapped.forEach { (bId, bRot) ->
                            val existing = bMap[bId] ?: Vec3.ZERO
                            bMap[bId] = existing + bRot
                        }
                    } else {
                        presetBones.forEach { (bId, bRot) ->
                            val existing = bMap[bId] ?: Vec3.ZERO
                            bMap[bId] = existing + bRot
                        }
                    }
                }
            }

            var nodeFacialState = FacialAnimationState.NEUTRAL
            var hasActiveFullBody = false
            var activeFullBodySpec: FullBodyAnimationSpec? = null
            var fullBodyRootPosApplied = Vec3.ZERO

            // Evaluate 166+ Full-Body 3D Animation clips with smooth cross-fade, one-shot hold & UniversalBoneMapper
            val sortedFullBody = clipIdx?.fullBodyClips ?: emptyList()
            val activeFullBodyIdx = if (sortedFullBody.isEmpty()) -1 else sortedFullBody.indexOfLast { clip ->
                val spec = FullBodyAnimationCatalog.decodeClipId(clip.presetId)?.let { FullBodyAnimationCatalog.byId(it) }
                val holdsAfterEnd = !clip.loop && spec?.motionShape == FullBodyMotionShape.ONE_SHOT_HOLD
                val endFrame = clip.startFrame + clip.durationFrames
                frame >= clip.startFrame && (clip.loop || holdsAfterEnd || frame <= endFrame)
            }
            if (activeFullBodyIdx >= 0) {
                val activeClip = sortedFullBody[activeFullBodyIdx]
                val animId = FullBodyAnimationCatalog.decodeClipId(activeClip.presetId)
                if (animId != null) {
                    val spec = FullBodyAnimationCatalog.byId(animId)
                    fun evalFullBodyPhase(clip: com.example.engine.model.AnimationClipTrack): Float {
                        val effectiveSpeed = clip.speed.coerceIn(0.25f, 4.0f)
                        val localF = (frame - clip.startFrame) * effectiveSpeed
                        val cycleLen = clip.durationFrames.coerceAtLeast(1).toFloat()
                        return if (clip.loop) {
                            ((localF % cycleLen) + cycleLen) % cycleLen / cycleLen
                        } else {
                            (localF / cycleLen).coerceIn(0f, 1f)
                        }
                    }

                    val activePhase = evalFullBodyPhase(activeClip)
                    var fullBodyRes = FullBodyAnimationCatalog.evaluate(animId, activePhase, timeSec, skeleton = node.skeleton)

                    val framesSinceStart = frame - activeClip.startFrame
                    if (activeFullBodyIdx > 0 && framesSinceStart in 0f..MODULAR_CROSSFADE_FRAMES) {
                        val prevClip = sortedFullBody[activeFullBodyIdx - 1]
                        val prevId = FullBodyAnimationCatalog.decodeClipId(prevClip.presetId)
                        if (prevId != null) {
                            val prevRes = FullBodyAnimationCatalog.evaluate(prevId, evalFullBodyPhase(prevClip), timeSec, skeleton = node.skeleton)
                            val blendWeight = (framesSinceStart / MODULAR_CROSSFADE_FRAMES).coerceIn(0f, 1f)
                            fullBodyRes = FullBodyAnimationCatalog.blendResults(prevRes, fullBodyRes, blendWeight)
                        }
                    }

                    val skel = node.skeleton
                    val bMap = boneRotations!!
                    if (skel != null && skel.bones.isNotEmpty()) {
                        pos += fullBodyRes.rootPositionDelta
                        rot += fullBodyRes.rootRotationDelta
                        fullBodyRootPosApplied = fullBodyRes.rootPositionDelta
                        val remapped = UniversalBoneMapper.remapBoneRotations(skel, fullBodyRes.boneRotations)
                        remapped.forEach { (bId, bRot) ->
                            val existing = bMap[bId] ?: Vec3.ZERO
                            bMap[bId] = existing + bRot
                        }
                    } else {
                        val linkedSel = FullBodyAnimationCatalog.toLinkedModularSelection(animId, activeClip.durationFrames)
                        val fallback = UniversalBoneMapper.evaluateUnriggedFallbackMotion(linkedSel, activePhase, timeSec)
                        pos += fullBodyRes.rootPositionDelta + fallback.positionDelta
                        rot += fullBodyRes.rootRotationDelta + fallback.rotationDeltaDeg
                        fullBodyRootPosApplied = fullBodyRes.rootPositionDelta + fallback.positionDelta
                    }
                    nodeFacialState = fullBodyRes.facialState
                    hasActiveFullBody = true
                    activeFullBodySpec = spec
                }
            }

            // Evaluate 5-channel Modular Control clips with smooth cross-fade transitions & universal rig mapping
            val sortedModular = clipIdx?.modularClips ?: emptyList()
            val activeModularIdx = if (sortedModular.isEmpty()) -1 else sortedModular.indexOfLast { clip ->
                val endFrame = clip.startFrame + clip.durationFrames
                frame >= clip.startFrame && (clip.loop || frame <= endFrame)
            }
            if (activeModularIdx >= 0) {
                val activeClip = sortedModular[activeModularIdx]
                val activeSel = ModularActionEngine.decodeSelection(activeClip.presetId, activeClip.durationFrames)
                if (activeSel != null) {
                    fun evalPhase(clip: com.example.engine.model.AnimationClipTrack, sel: ModularControlSelection): Float {
                        val effectiveSpeed = (clip.speed * sel.speed).coerceIn(0.25f, 4.0f)
                        val localF = (frame - clip.startFrame) * effectiveSpeed
                        val cycleLen = clip.durationFrames.coerceAtLeast(1).toFloat()
                        return if (clip.loop) {
                            ((localF % cycleLen) + cycleLen) % cycleLen / cycleLen
                        } else {
                            (localF / cycleLen).coerceIn(0f, 1f)
                        }
                    }

                    fun evalClip(clip: com.example.engine.model.AnimationClipTrack, sel: ModularControlSelection): ModularEvaluationResult {
                        val phase = evalPhase(clip, sel)
                        return ModularActionEngine.evaluate(sel, phase, timeSec)
                    }

                    var modularRes = evalClip(activeClip, activeSel)

                    // Smooth cross-fade from immediately preceding modular clip using user-configured crossFadeSec
                    val crossFadeFrames = (activeSel.crossFadeSec * timeline.fps.coerceAtLeast(1))
                        .coerceIn(0f, 30f)
                    val framesSinceStart = frame - activeClip.startFrame
                    if (activeModularIdx > 0 && crossFadeFrames > 0.01f && framesSinceStart in 0f..crossFadeFrames) {
                        val prevClip = sortedModular[activeModularIdx - 1]
                        val prevSel = ModularActionEngine.decodeSelection(prevClip.presetId, prevClip.durationFrames)
                        if (prevSel != null) {
                            val prevRes = evalClip(prevClip, prevSel)
                            val blendWeight = (framesSinceStart / crossFadeFrames).coerceIn(0f, 1f)
                            modularRes = ModularActionEngine.blendResults(prevRes, modularRes, blendWeight)
                        }
                    }

                    val skel = node.skeleton
                    if (skel != null && skel.bones.isNotEmpty()) {
                        if (hasActiveFullBody) {
                            // Non-destructive channel-selective override on top of active Full-Body clip:
                            // Only replace leg/root channels if user explicitly switched to a different Leg Part.
                            val overrideLegs = activeSel.legPartId != null && activeSel.legPartId != activeFullBodySpec?.legPartId
                            val overrideHands = activeSel.handPartId != null && activeSel.handPartId != activeFullBodySpec?.handPartId
                            val overrideExpr = activeSel.expressionId != null && activeSel.expressionId != activeFullBodySpec?.expressionId

                            val filteredBones = LinkedHashMap<String, Vec3>()
                            for ((canonId, bRot) in modularRes.boneRotations) {
                                val allow = when (canonId) {
                                    in ModularActionEngine.LEG_MASK -> overrideLegs
                                    in ModularActionEngine.HAND_MASK -> overrideHands
                                    in ModularActionEngine.EXPRESSION_MASK -> overrideExpr
                                    else -> false
                                }
                                if (allow) filteredBones[canonId] = bRot
                            }
                            if (overrideLegs) {
                                pos = pos - fullBodyRootPosApplied + modularRes.hipDelta
                            }
                            val bMap = boneRotations!!
                            val remapped = UniversalBoneMapper.remapBoneRotations(skel, filteredBones)
                            remapped.forEach { (bId, bRot) ->
                                val restPose = skel.bones.firstOrNull { it.id == bId }?.poseRotation ?: Vec3.ZERO
                                bMap[bId] = restPose + bRot
                            }
                        } else {
                            pos += modularRes.hipDelta
                            val bMap = boneRotations!!
                            val remapped = UniversalBoneMapper.remapBoneRotations(skel, modularRes.boneRotations)
                            remapped.forEach { (bId, bRot) ->
                                val existing = bMap[bId] ?: Vec3.ZERO
                                bMap[bId] = existing + bRot
                            }
                        }
                    } else if (!hasActiveFullBody) {
                        // Graceful procedural root-transform fallback for unrigged static meshes (OBJ/STL/PLY)
                        val fallback = UniversalBoneMapper.evaluateUnriggedFallbackMotion(
                            activeSel,
                            evalPhase(activeClip, activeSel),
                            timeSec
                        )
                        pos += fallback.positionDelta
                        rot += fallback.rotationDeltaDeg
                    }
                    nodeFacialState = modularRes.facialState
                }
            }

            // Phase 4C: 10-Style Procedural Locomotion Director with smooth cubic crossfade
            val locoCfg = node.locomotionConfig
            if (locoCfg != null && locoCfg.enabled && !hasActiveFullBody) {
                val locoPose = ActionLocomotionEngine.evaluateBlended(locoCfg, frame, timeline.fps)
                val skel = node.skeleton
                val hasExplicitPos = trackIdx?.posKfs?.isNotEmpty() == true
                if (skel != null && skel.bones.isNotEmpty()) {
                    if (!hasExplicitPos) {
                        pos += locoPose.rootPosDelta
                    }
                    val bMap = boneRotations!!
                    val remapped = UniversalBoneMapper.remapBoneRotations(skel, locoPose.boneRotations)
                    remapped.forEach { (bId, bRot) ->
                        val existing = bMap[bId] ?: Vec3.ZERO
                        bMap[bId] = existing + bRot
                    }
                } else {
                    if (!hasExplicitPos) {
                        pos += locoPose.rootPosDelta
                    }
                    if (trackIdx?.rotKfs?.isNotEmpty() != true) {
                        rot += locoPose.rootRotDeltaDeg
                    }
                }
            }

            // Override with explicit per-bone keyframes if authored (O(log K) binary search on pre-sorted tracks)
            val boneRotTrackMap = trackIdx?.boneRotKfs
            if (boneRotTrackMap != null && boneRotTrackMap.isNotEmpty() && skelBones != null && boneRotations != null) {
                for (bIdx in 0 until skelBones.size) {
                    val bone = skelBones[bIdx]
                    val boneKfs = boneRotTrackMap[bone.id]
                    if (boneKfs != null && boneKfs.isNotEmpty()) {
                        boneRotations[bone.id] = interpolateVec3Sorted(
                            boneKfs,
                            KeyframeProperty.BONE_ROTATION,
                            bone.id,
                            frame,
                            boneRotations[bone.id] ?: bone.poseRotation
                        )
                    }
                }
            }

            // Phase 4D: Deterministic 60 FPS Spring / Jiggle Bone secondary bounce
            if (node.springBones.isNotEmpty()) {
                val motionAmp = if (hasActiveFullBody || (locoCfg != null && locoCfg.enabled) || trackIdx?.hasAnyKeyframes == true) 1.0f else 0.35f
                val skel = node.skeleton
                for (sIdx in 0 until node.springBones.size) {
                    val sb = node.springBones[sIdx]
                    val seed = ((node.id.hashCode() * 31 + sb.boneName.hashCode() + sIdx * 17) and 0xFF) * 0.05f
                    val bounceDeg = SpringBoneEngine.evaluateSpringRotationDeg(
                        config = sb,
                        timeSec = timeSec,
                        parentMotionAmp = motionAmp,
                        phaseSeed = seed
                    )
                    if (skel != null && skel.bones.isNotEmpty() && boneRotations != null) {
                        val matchedBone = skel.bones.firstOrNull {
                            it.id.equals(sb.boneName, ignoreCase = true) ||
                                it.name.equals(sb.boneName, ignoreCase = true)
                        }
                        if (matchedBone != null) {
                            val existing = boneRotations[matchedBone.id] ?: Vec3.ZERO
                            boneRotations[matchedBone.id] = existing + bounceDeg
                        }
                    } else {
                        // Unrigged hair/cape mesh with spring bone gets smooth secondary root bounce
                        rot = Vec3(rot.x + bounceDeg.x * 0.45f, rot.y + bounceDeg.y * 0.35f, rot.z + bounceDeg.z * 0.45f)
                    }
                }
            }

            // Drive Pro Viseme AUTO_LIP_SYNC (with legacy waveformPeaks fallback) when a timeline audio track is active
            var lipSyncActiveForNode = false
            val audio = scene.audioTrack
            if (audio != null && !audio.muted && audio.driveAutoLipSync) {
                val targetId = audio.lipSyncTargetNodeId
                val isTargeted = targetId == null || targetId == node.id
                if (isTargeted && (audio.lipSyncFrames.isNotEmpty() || (audio.waveformPeaks.isNotEmpty() && audio.durationMs > 0L))) {
                    var activeModular: AnimationClipTrack? = null
                    for (cIdx in sortedModular.lastIndex downTo 0) {
                        val clip = sortedModular[cIdx]
                        val endFrame = clip.startFrame + clip.durationFrames
                        if (frame >= clip.startFrame && (clip.loop || frame <= endFrame)) {
                            activeModular = clip
                            break
                        }
                    }
                    val sel = activeModular?.let { ModularActionEngine.decodeSelection(it.presetId, it.durationFrames) }
                    if (sel == null || sel.speakingMode == SpeakingMode.AUTO_LIP_SYNC) {
                        val frames = audio.lipSyncFrames
                        if (frames.isNotEmpty()) {
                            val fps = audio.lipSyncSampleRateHz.coerceAtLeast(1)
                            val audioSec = if (audio.durationMs > 0L) {
                                (audio.durationMs / 1000f).coerceAtLeast(0.05f)
                            } else {
                                (frames.size.toFloat() / fps.toFloat()).coerceAtLeast(0.05f)
                            }
                            val fIdx = timeSec * fps.toFloat()
                            if (timeSec >= 0f && timeSec <= audioSec && fIdx <= frames.lastIndex + 0.5f) {
                                val i0 = fIdx.toInt().coerceIn(0, frames.lastIndex)
                                val i1 = (i0 + 1).coerceAtMost(frames.lastIndex)
                                val frac = (fIdx - i0).coerceIn(0f, 1f)
                                val f0 = frames[i0]
                                val f1 = frames[i1]

                                val energy = f0.energy + (f1.energy - f0.energy) * frac
                                val rawOpen = f0.mouthOpen + (f1.mouthOpen - f0.mouthOpen) * frac
                                val rawWidth = f0.mouthWidth + (f1.mouthWidth - f0.mouthWidth) * frac
                                val rawSmile = f0.mouthSmile + (f1.mouthSmile - f0.mouthSmile) * frac
                                val emphasis = f0.emphasis + (f1.emphasis - f0.emphasis) * frac

                                val vol = audio.volume.coerceIn(0f, 1f)
                                val gatedEnergy = energy * vol
                                val noiseGate = audio.lipSyncNoiseGate.coerceIn(0f, 0.5f)
                                if (gatedEnergy >= noiseGate && rawOpen > 0.005f) {
                                    lipSyncActiveForNode = true
                                    val gateFade = ((gatedEnergy - noiseGate) / 0.06f).coerceIn(0f, 1f)
                                    val sens = audio.lipSyncSensitivity.coerceIn(0.2f, 2.5f)
                                    val scaledOpen = (rawOpen * vol * sens * gateFade).coerceIn(0f, 1f)
                                    val finalWidth = (0.96f + (rawWidth - 0.96f) * gateFade).coerceIn(0.45f, 1.45f)
                                    val finalSmile = (nodeFacialState.mouthSmile + rawSmile * gateFade * 0.7f).coerceIn(-1f, 1f)
                                    val speechMotionAmp = if (audio.lipSyncSpeechHeadMotion) {
                                        (emphasis * vol * gateFade).coerceIn(0f, 1f)
                                    } else {
                                        0f
                                    }
                                    val finalBrowRaise = (nodeFacialState.browRaise + speechMotionAmp * 0.28f).coerceIn(-1f, 1f)

                                    nodeFacialState = nodeFacialState.copy(
                                        active = true,
                                        mouthOpen = maxOf(nodeFacialState.mouthOpen, scaledOpen),
                                        mouthWidth = finalWidth,
                                        mouthSmile = finalSmile,
                                        browRaise = finalBrowRaise
                                    )

                                    if (speechMotionAmp > 0.02f) {
                                        val bones = node.skeleton?.bones
                                        if (bones != null) {
                                            var headBoneId: String? = null
                                            for (bIdx in bones.indices) {
                                                val bId = bones[bIdx].id
                                                if (bId == "head") {
                                                    headBoneId = bId
                                                    break
                                                } else if (headBoneId == null && bId == "neck") {
                                                    headBoneId = bId
                                                }
                                            }
                                            if (headBoneId != null && boneRotations != null) {
                                                val pitchDeg = (kotlin.math.sin(timeSec * 5.2f) * 3.0f + 1.2f) * speechMotionAmp
                                                val yawDeg = kotlin.math.cos(timeSec * 3.1f) * 1.8f * speechMotionAmp
                                                val existing = boneRotations[headBoneId] ?: Vec3.ZERO
                                                boneRotations[headBoneId] = Vec3(
                                                    existing.x + pitchDeg,
                                                    existing.y + yawDeg,
                                                    existing.z
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (audio.waveformPeaks.isNotEmpty() && audio.durationMs > 0L) {
                            // Legacy waveformPeaks-only fallback for older saved scenes & backward compatibility
                            val audioSec = (audio.durationMs / 1000f).coerceAtLeast(0.05f)
                            val normT = (timeSec / audioSec).coerceIn(0f, 1f)
                            val peakIdx = (normT * (audio.waveformPeaks.size - 1)).toInt().coerceIn(0, audio.waveformPeaks.lastIndex)
                            val amp = (audio.waveformPeaks[peakIdx] * audio.volume).coerceIn(0f, 1f)
                            if (timeSec <= audioSec && amp > 0.04f) {
                                lipSyncActiveForNode = true
                                nodeFacialState = nodeFacialState.copy(
                                    active = true,
                                    mouthOpen = maxOf(nodeFacialState.mouthOpen, (amp * 1.15f).coerceIn(0f, 1f)),
                                    mouthWidth = (0.35f + amp * 0.45f).coerceIn(0f, 1f)
                                )
                            }
                        }
                    }
                }
            }

            // Phase 4D: Facial Expression Presets + Auto Natural Eye Blink (strictly preserves Lip-Sync mouth jaw!)
            val facialCfg = node.facialExpression
            if (facialCfg != null) {
                nodeFacialState = FacialExpressionEngine.blendExpression(
                    base = nodeFacialState,
                    config = facialCfg,
                    timeSec = timeSec,
                    nodeSeed = node.id.hashCode(),
                    preserveLipSyncMouth = lipSyncActiveForNode
                )
            }

            // Deterministic Procedural Motion Modifiers (Sway, Spin, Flicker — 0 per-frame allocations)
            val pm = node.proceduralMotion
            var lightMult = 1.0f
            if (pm.isAnyEnabled) {
                var rx = rot.x
                var ry = rot.y
                var rz = rot.z
                if (pm.swayEnabled) {
                    val deltaDeg = kotlin.math.sin(timeSec * pm.swaySpeed + pm.swayPhase) * pm.swayAmplitudeDeg
                    when (pm.swayAxis.uppercase()) {
                        "X" -> rx += deltaDeg
                        "Y" -> ry += deltaDeg
                        else -> rz += deltaDeg
                    }
                }
                if (pm.spinEnabled) {
                    val deltaDeg = timeSec * pm.spinDegPerSec
                    when (pm.spinAxis.uppercase()) {
                        "X" -> rx += deltaDeg
                        "Z" -> rz += deltaDeg
                        else -> ry += deltaDeg
                    }
                }
                if (pm.swayEnabled || pm.spinEnabled) {
                    rot = Vec3(rx, ry, rz)
                }
                if (pm.flickerEnabled) {
                    lightMult = evaluateDeterministicFlicker(pm, timeSec)
                }
            }

            // Phase D1: Additive Calibrate Pose Offsets (rest/animation calibration for Shoulders, Arms, Hands, Hips, Legs, Feet)
            val skelForOffset = node.skeleton
            if (skelForOffset != null && boneRotations != null && node.poseOffsets.isNotEmpty()) {
                for ((boneKey, offsetDeg) in node.poseOffsets) {
                    if (offsetDeg.x == 0f && offsetDeg.y == 0f && offsetDeg.z == 0f) continue
                    val targetBone = skelForOffset.findBone(boneKey) ?: continue
                    val cur = boneRotations[targetBone.id] ?: targetBone.poseRotation
                    boneRotations[targetBone.id] = Vec3(
                        cur.x + offsetDeg.x,
                        cur.y + offsetDeg.y,
                        cur.z + offsetDeg.z
                    )
                }
            }

            localTransforms[node.id] = Transform3D(pos, rot, scl)
            visibilities[node.id] = !layerHidden && kfVisible
            bonePoseMaps[node.id] = boneRotations ?: emptyMap()
            fovs[node.id] = fov
            facialStates[node.id] = nodeFacialState
            lightMultipliers[node.id] = lightMult
        }

        // Compute world matrices respecting parent-child hierarchy, pivotOffset, and parentBoneId attachments (with cycle guard)
        val worldCache = scratch.worldCache
        val boneWorldCache = scratch.boneWorldCache
        val visiting = scratch.visiting
        val matA = scratch.matPoolA
        val matB = scratch.matPoolB
        val matC = scratch.matPoolC
        fun localMatrixWithPivot(node: SceneNode): FloatArray {
            val tr = (localTransforms[node.id] ?: node.transform)
            val base = tr.toMatrix()
            val pv = node.pivotOffset
            if (pv.x == 0f && pv.y == 0f && pv.z == 0f) return base
            writeTranslationMat(matA, pv.x, pv.y, pv.z)
            multiplyMat4Into(matA, base, matB)
            writeTranslationMat(matC, -pv.x, -pv.y, -pv.z)
            val out = FloatArray(16)
            multiplyMat4Into(matB, matC, out)
            return out
        }
        fun worldMatrixOf(node: SceneNode): FloatArray {
            worldCache[node.id]?.let { return it }
            val local = localMatrixWithPivot(node)
            if (!visiting.add(node.id)) return local
            val socketTarget = node.attachedToNodeId?.let { nodeMap[it] }
            val socketBoneName = node.attachedBoneName
            val parent = node.parentId?.let { nodeMap[it] }
            val world = if (socketTarget != null && socketTarget.id != node.id && !socketBoneName.isNullOrBlank()) {
                val targetWorld = worldMatrixOf(socketTarget)
                val tr = (localTransforms[node.id] ?: node.transform)
                val socketLocal = Transform3D(
                    node.socketOffsetPos,
                    node.socketOffsetRot,
                    tr.scale
                ).toMatrix()
                val skel = socketTarget.skeleton
                val matchedBone = skel?.findBone(socketBoneName)
                if (skel != null && matchedBone != null) {
                    val targetBones = boneWorldCache.getOrPut(socketTarget.id) {
                        skel.computeBoneWorldMatrices(bonePoseMaps[socketTarget.id].orEmpty())
                    }
                    val boneMat = targetBones[matchedBone.id]
                    if (boneMat != null) {
                        multiplyMat4Into(targetWorld, boneMat, matA)
                        val out = FloatArray(16)
                        multiplyMat4Into(matA, socketLocal, out)
                        out
                    } else {
                        val out = FloatArray(16)
                        multiplyMat4Into(targetWorld, socketLocal, out)
                        out
                    }
                } else {
                    val out = FloatArray(16)
                    multiplyMat4Into(targetWorld, socketLocal, out)
                    out
                }
            } else if (parent != null && parent.id != node.id) {
                val parentWorld = worldMatrixOf(parent)
                val attachBoneId = node.parentBoneId
                val skel = parent.skeleton
                if (!attachBoneId.isNullOrBlank() && skel != null) {
                    val parentBones = boneWorldCache.getOrPut(parent.id) {
                        skel.computeBoneWorldMatrices(bonePoseMaps[parent.id].orEmpty())
                    }
                    val matchedParentBone = skel.findBone(attachBoneId)
                    val boneMat = parentBones[attachBoneId] ?: matchedParentBone?.let { parentBones[it.id] }
                    if (boneMat != null) {
                        multiplyMat4Into(parentWorld, boneMat, matA)
                        val out = FloatArray(16)
                        multiplyMat4Into(matA, local, out)
                        out
                    } else {
                        val out = FloatArray(16)
                        multiplyMat4Into(parentWorld, local, out)
                        out
                    }
                } else {
                    val out = FloatArray(16)
                    multiplyMat4Into(parentWorld, local, out)
                    out
                }
            } else {
                local
            }
            visiting.remove(node.id)
            worldCache[node.id] = world
            return world
        }

        val result = LinkedHashMap<String, EvaluatedNodeState>(scene.nodes.size)
        for (node in scene.nodes) {
            result[node.id] = EvaluatedNodeState(
                nodeId = node.id,
                visible = visibilities[node.id] ?: node.visible,
                transform = localTransforms[node.id] ?: node.transform,
                worldMatrix = worldMatrixOf(node),
                boneRotations = bonePoseMaps[node.id].orEmpty(),
                cameraFov = fovs[node.id] ?: 45f,
                facialState = facialStates[node.id] ?: FacialAnimationState.NEUTRAL,
                lightIntensityMultiplier = lightMultipliers[node.id] ?: 1.0f
            )
        }
        return EvaluatedScene(frame, result)
    }

    /**
     * Deterministic organic fire/torch/neon light flicker multiplier using layered incommensurate waves.
     * Guaranteed identical output for identical `(config, timeSeconds)` during live scrub and MP4 export.
     */
    fun evaluateDeterministicFlicker(config: ProceduralMotionConfig, timeSeconds: Float): Float {
        if (!config.flickerEnabled) return 1.0f
        val lo = minOf(config.flickerMinIntensity, config.flickerMaxIntensity).coerceAtLeast(0f)
        val hi = maxOf(config.flickerMinIntensity, config.flickerMaxIntensity).coerceAtLeast(lo)
        val seedPhase = config.flickerSeed * 1.73205f
        val t = timeSeconds * config.flickerSpeed.coerceAtLeast(0.1f)
        val w1 = kotlin.math.sin(t + seedPhase) * 0.50f
        val w2 = kotlin.math.sin(t * 2.31f + seedPhase * 1.9f) * 0.30f
        val w3 = kotlin.math.cos(t * 4.17f + seedPhase * 0.7f) * 0.20f
        val n = ((w1 + w2 + w3) * 0.5f + 0.5f).coerceIn(0f, 1f)
        return lo + (hi - lo) * n
    }

    /**
     * Samples the 3D position trajectory curve + exact keyframe waypoint positions for viewport rendering.
     * Returns empty lists when the node has fewer than 2 position keyframes.
     */
    fun samplePositionMotionPath(
        scene: SceneDocument,
        nodeId: String,
        samplesPerSegment: Int = 14
    ): Pair<List<Vec3>, List<Vec3>> {
        val node = scene.nodes.firstOrNull { it.id == nodeId } ?: return emptyList<Vec3>() to emptyList()
        val posKfs = scene.timeline.keyframes
            .filter { it.targetNodeId == nodeId && it.property == KeyframeProperty.POSITION && it.targetBoneId == null }
            .sortedBy { it.frame }
        if (posKfs.size < 2) return emptyList<Vec3>() to emptyList()

        // If node has a parent, transform path points into world space using parent's current world matrix
        val parentMatrix = node.parentId?.let { pid ->
            evaluate(scene, scene.timeline.currentFrame).nodeStates[pid]?.worldMatrix
        }
        fun toWorld(local: Vec3): Vec3 =
            if (parentMatrix != null) Math3D.transformPoint(parentMatrix, local) else local

        val keyPoints = posKfs.map { toWorld(it.vec3Value) }
        val curvePoints = ArrayList<Vec3>((posKfs.size - 1) * samplesPerSegment + 1)
        val steps = samplesPerSegment.coerceIn(4, 32)
        for (i in 0 until posKfs.size - 1) {
            val f0 = posKfs[i].frame.toFloat()
            val f1 = posKfs[i + 1].frame.toFloat()
            val endStep = if (i == posKfs.size - 2) steps else steps - 1
            for (s in 0..endStep) {
                val frac = s.toFloat() / steps.toFloat()
                val sampleFrame = f0 + (f1 - f0) * frac
                val localPos = interpolateVec3Sorted(posKfs, KeyframeProperty.POSITION, null, sampleFrame, node.transform.position)
                curvePoints.add(toWorld(localPos))
            }
        }
        return curvePoints to keyPoints
    }

    private fun catmullRom(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, t: Float): Vec3 {
        val t2 = t * t
        val t3 = t2 * t
        val x = 0.5f * ((2f * p1.x) + (-p0.x + p2.x) * t + (2f * p0.x - 5f * p1.x + 4f * p2.x - p3.x) * t2 + (-p0.x + 3f * p1.x - 3f * p2.x + p3.x) * t3)
        val y = 0.5f * ((2f * p1.y) + (-p0.y + p2.y) * t + (2f * p0.y - 5f * p1.y + 4f * p2.y - p3.y) * t2 + (-p0.y + 3f * p1.y - 3f * p2.y + p3.y) * t3)
        val z = 0.5f * ((2f * p1.z) + (-p0.z + p2.z) * t + (2f * p0.z - 5f * p1.z + 4f * p2.z - p3.z) * t2 + (-p0.z + 3f * p1.z - 3f * p2.z + p3.z) * t3)
        return Vec3(x, y, z)
    }

    /**
     * O(log K) binary search for the first segment index `i` in `0..(list.size - 2)` where
     * `list[i].frame <= frame <= list[i + 1].frame` (exact parity with linear scan even on duplicate frames).
     */
    private fun findSegmentIndexBinary(list: List<Keyframe>, frame: Float): Int {
        var lo = 0
        var hi = list.size - 2
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid + 1].frame.toFloat() < frame) {
                lo = mid + 1
            } else {
                hi = mid
            }
        }
        return lo
    }

    private fun interpolateVec3Sorted(
        list: List<Keyframe>,
        prop: KeyframeProperty,
        boneId: String?,
        frame: Float,
        defaultVal: Vec3
    ): Vec3 {
        if (list.isEmpty()) return defaultVal
        val first = list[0]
        if (frame <= first.frame) return first.vec3Value
        val lastIdx = list.size - 1
        val last = list[lastIdx]
        if (frame >= last.frame) return last.vec3Value

        val i = findSegmentIndexBinary(list, frame)
        val a = list[i]
        val b = list[i + 1]
        val span = (b.frame - a.frame).coerceAtLeast(1).toFloat()
        val rawT = ((frame - a.frame) / span).coerceIn(0f, 1f)
        val eased = easeKeyframe(rawT, a)
        val isSmoothCurve = (a.easing == EasingCurve.EASE_IN_OUT) ||
            (a.easing == null && a.interpolation == InterpolationType.EASE_IN_OUT)
        // Smooth 3D Catmull-Rom curve for multi-keyframe position paths (smooth bends in 3D space)
        if (prop == KeyframeProperty.POSITION && boneId == null && list.size >= 3 && isSmoothCurve) {
            val p0 = list[(i - 1).coerceAtLeast(0)].vec3Value
            val p1 = a.vec3Value
            val p2 = b.vec3Value
            val p3 = list[(i + 2).coerceAtMost(lastIdx)].vec3Value
            return catmullRom(p0, p1, p2, p3, eased)
        }
        return Vec3.lerp(a.vec3Value, b.vec3Value, eased)
    }

    private fun interpolateFloatSorted(list: List<Keyframe>, frame: Float, defaultVal: Float): Float {
        if (list.isEmpty()) return defaultVal
        val first = list[0]
        if (frame <= first.frame) return first.floatValue
        val last = list[list.size - 1]
        if (frame >= last.frame) return last.floatValue

        val i = findSegmentIndexBinary(list, frame)
        val a = list[i]
        val b = list[i + 1]
        val rawT = ((frame - a.frame) / (b.frame - a.frame).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        val eased = easeKeyframe(rawT, a)
        return a.floatValue + (b.floatValue - a.floatValue) * eased
    }

    private fun easeKeyframe(t: Float, kf: Keyframe): Float {
        val preset = kf.easingPreset
        if (preset != null) {
            return CubicBezierLutEvaluator.evaluate(
                t = t,
                preset = preset,
                outX = kf.outX,
                outY = kf.outY,
                inX = kf.inX,
                inY = kf.inY
            )
        }
        return kf.easing?.evaluate(t) ?: ease(t, kf.interpolation)
    }

    private fun interpolateBoolSorted(list: List<Keyframe>, frame: Float, defaultVal: Boolean): Boolean {
        if (list.isEmpty()) return defaultVal
        if (frame < list[0].frame) return defaultVal
        // Binary search for largest index with list[idx].frame <= frame
        var lo = 0
        var hi = list.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (list[mid].frame.toFloat() <= frame) {
                lo = mid
            } else {
                hi = mid - 1
            }
        }
        return list[lo].boolValue
    }

    private fun ease(t: Float, type: InterpolationType): Float = when (type) {
        InterpolationType.LINEAR -> t
        InterpolationType.EASE_IN_OUT -> t * t * (3f - 2f * t)
        InterpolationType.EASE_IN -> t * t * t
        InterpolationType.EASE_OUT -> {
            val inv = 1f - t
            1f - inv * inv * inv
        }
        InterpolationType.BOUNCE -> {
            val n1 = 7.5625f
            val d1 = 2.75f
            when {
                t < 1f / d1 -> n1 * t * t
                t < 2f / d1 -> {
                    val u = t - 1.5f / d1
                    n1 * u * u + 0.75f
                }
                t < 2.5f / d1 -> {
                    val u = t - 2.25f / d1
                    n1 * u * u + 0.9375f
                }
                else -> {
                    val u = t - 2.625f / d1
                    n1 * u * u + 0.984375f
                }
            }
        }
        InterpolationType.ELASTIC -> {
            if (t <= 0f) 0f
            else if (t >= 1f) 1f
            else {
                val p = 0.35f
                (Math.pow(2.0, (-10.0 * t)).toFloat() *
                    kotlin.math.sin(((t - p / 4f) * (2.0 * Math.PI) / p)).toFloat() + 1f)
            }
        }
        InterpolationType.STEP -> if (t < 1f) 0f else 1f
    }
}
