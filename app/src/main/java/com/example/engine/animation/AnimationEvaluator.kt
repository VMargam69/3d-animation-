package com.example.engine.animation

import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.Math3D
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
    val facialState: FacialAnimationState = FacialAnimationState.NEUTRAL
)

data class EvaluatedScene(
    val frame: Float,
    val nodeStates: Map<String, EvaluatedNodeState>
)

object AnimationEvaluator {

    private const val MODULAR_CROSSFADE_FRAMES = 6f

    fun evaluate(scene: SceneDocument, frame: Float = scene.timeline.currentFrame): EvaluatedScene {
        val timeline = scene.timeline
        val nodeMap = scene.nodes.associateBy { it.id }
        val localTransforms = HashMap<String, Transform3D>()
        val visibilities = HashMap<String, Boolean>()
        val bonePoseMaps = HashMap<String, Map<String, Vec3>>()
        val fovs = HashMap<String, Float>()
        val facialStates = HashMap<String, FacialAnimationState>()

        val keyframesByNode = timeline.keyframes.groupBy { it.targetNodeId }
        val clipsByNode = timeline.clips.filter { it.enabled }.groupBy { it.targetNodeId }
        val timeSec = frame / timeline.fps.coerceAtLeast(1).toFloat()

        for (node in scene.nodes) {
            val layerHidden = timeline.hiddenTrackNodeIds.contains(node.id)
            val nodeKfs = keyframesByNode[node.id].orEmpty()

            var pos = interpolateVec3(nodeKfs, KeyframeProperty.POSITION, null, frame, node.transform.position)
            var rot = interpolateVec3(nodeKfs, KeyframeProperty.ROTATION, null, frame, node.transform.rotation)
            val scl = interpolateVec3(nodeKfs, KeyframeProperty.SCALE, null, frame, node.transform.scale)
            val kfVisible = interpolateBool(nodeKfs, frame, node.visible)
            val fov = interpolateFloat(nodeKfs, frame, node.camera?.fov ?: 45f)

            val boneRotations = LinkedHashMap<String, Vec3>()
            node.skeleton?.bones?.forEach { bone ->
                boneRotations[bone.id] = bone.poseRotation
            }

            // Apply active skeletal animation clips on this node
            val nodeClips = clipsByNode[node.id].orEmpty()
            val (modularClips, legacyClips) = nodeClips.partition {
                ModularActionEngine.isModularClipPresetId(it.presetId)
            }

            for (clip in legacyClips) {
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
                    if (skel != null && skel.bones.isNotEmpty()) {
                        val remapped = UniversalBoneMapper.remapBoneRotations(skel, presetBones)
                        remapped.forEach { (bId, bRot) ->
                            val existing = boneRotations[bId] ?: Vec3.ZERO
                            boneRotations[bId] = existing + bRot
                        }
                    } else {
                        presetBones.forEach { (bId, bRot) ->
                            val existing = boneRotations[bId] ?: Vec3.ZERO
                            boneRotations[bId] = existing + bRot
                        }
                    }
                }
            }

            // Evaluate 5-channel Modular Control clips with smooth cross-fade transitions & universal rig mapping
            var nodeFacialState = FacialAnimationState.NEUTRAL
            val sortedModular = modularClips.sortedBy { it.startFrame }
            val activeModularIdx = sortedModular.indexOfLast { clip ->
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
                        pos += modularRes.hipDelta
                        val remapped = UniversalBoneMapper.remapBoneRotations(skel, modularRes.boneRotations)
                        remapped.forEach { (bId, bRot) ->
                            val existing = boneRotations[bId] ?: Vec3.ZERO
                            boneRotations[bId] = existing + bRot
                        }
                    } else {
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

            // Override with explicit per-bone keyframes if authored
            node.skeleton?.bones?.forEach { bone ->
                val boneKfs = nodeKfs.filter { it.property == KeyframeProperty.BONE_ROTATION && it.targetBoneId == bone.id }
                if (boneKfs.isNotEmpty()) {
                    boneRotations[bone.id] = interpolateVec3(
                        boneKfs,
                        KeyframeProperty.BONE_ROTATION,
                        bone.id,
                        frame,
                        boneRotations[bone.id] ?: bone.poseRotation
                    )
                }
            }

            localTransforms[node.id] = Transform3D(pos, rot, scl)
            visibilities[node.id] = !layerHidden && kfVisible
            bonePoseMaps[node.id] = boneRotations
            fovs[node.id] = fov
            facialStates[node.id] = nodeFacialState
        }

        // Compute world matrices respecting parent-child hierarchy (with cycle guard)
        val worldCache = HashMap<String, FloatArray>()
        val visiting = HashSet<String>()
        fun worldMatrixOf(node: SceneNode): FloatArray {
            worldCache[node.id]?.let { return it }
            val local = (localTransforms[node.id] ?: node.transform).toMatrix()
            if (!visiting.add(node.id)) return local
            val parent = node.parentId?.let { nodeMap[it] }
            val world = if (parent != null && parent.id != node.id) {
                Math3D.multiply(worldMatrixOf(parent), local)
            } else {
                local
            }
            visiting.remove(node.id)
            worldCache[node.id] = world
            return world
        }

        val result = LinkedHashMap<String, EvaluatedNodeState>()
        for (node in scene.nodes) {
            result[node.id] = EvaluatedNodeState(
                nodeId = node.id,
                visible = visibilities[node.id] ?: node.visible,
                transform = localTransforms[node.id] ?: node.transform,
                worldMatrix = worldMatrixOf(node),
                boneRotations = bonePoseMaps[node.id].orEmpty(),
                cameraFov = fovs[node.id] ?: 45f,
                facialState = facialStates[node.id] ?: FacialAnimationState.NEUTRAL
            )
        }
        return EvaluatedScene(frame, result)
    }

    private fun interpolateVec3(
        kfs: List<Keyframe>,
        prop: KeyframeProperty,
        boneId: String?,
        frame: Float,
        defaultVal: Vec3
    ): Vec3 {
        val list = kfs.filter { it.property == prop && it.targetBoneId == boneId }.sortedBy { it.frame }
        if (list.isEmpty()) return defaultVal
        if (frame <= list.first().frame) return list.first().vec3Value
        if (frame >= list.last().frame) return list.last().vec3Value

        for (i in 0 until list.size - 1) {
            val a = list[i]
            val b = list[i + 1]
            if (frame >= a.frame && frame <= b.frame) {
                val span = (b.frame - a.frame).coerceAtLeast(1).toFloat()
                val rawT = ((frame - a.frame) / span).coerceIn(0f, 1f)
                val eased = ease(rawT, a.interpolation)
                return Vec3.lerp(a.vec3Value, b.vec3Value, eased)
            }
        }
        return defaultVal
    }

    private fun interpolateFloat(kfs: List<Keyframe>, frame: Float, defaultVal: Float): Float {
        val list = kfs.filter { it.property == KeyframeProperty.CAMERA_FOV }.sortedBy { it.frame }
        if (list.isEmpty()) return defaultVal
        if (frame <= list.first().frame) return list.first().floatValue
        if (frame >= list.last().frame) return list.last().floatValue
        for (i in 0 until list.size - 1) {
            val a = list[i]; val b = list[i + 1]
            if (frame >= a.frame && frame <= b.frame) {
                val rawT = ((frame - a.frame) / (b.frame - a.frame).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
                val eased = ease(rawT, a.interpolation)
                return a.floatValue + (b.floatValue - a.floatValue) * eased
            }
        }
        return defaultVal
    }

    private fun interpolateBool(kfs: List<Keyframe>, frame: Float, defaultVal: Boolean): Boolean {
        val list = kfs.filter { it.property == KeyframeProperty.VISIBILITY }.sortedBy { it.frame }
        if (list.isEmpty()) return defaultVal
        var current = defaultVal
        for (kf in list) {
            if (frame >= kf.frame) current = kf.boolValue else break
        }
        return current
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
