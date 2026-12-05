package com.example.data

import com.example.engine.audio.LipSyncFrame
import com.example.engine.audio.LipSyncViseme
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.AudioTrackData
import com.example.engine.model.BackdropPreset
import com.example.engine.model.BoneNode
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraPreset
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.CullMode
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LightData
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.PhysicsBodyType
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Text3DData
import com.example.engine.model.TimelineState
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

object SceneSerializer {

    fun serializeScene(doc: SceneDocument): String {
        val root = JSONObject().apply {
            put("projectId", doc.projectId)
            put("projectName", doc.projectName)
            put("backdropPreset", doc.backdropPreset.name)
            put("skyConfig", JSONObject().apply {
                put("preset", doc.skyConfig.preset.name)
                put("sunElevationDeg", safeDouble(doc.skyConfig.sunElevationDeg, 35.0))
                put("sunAzimuthDeg", safeDouble(doc.skyConfig.sunAzimuthDeg, 45.0))
                put("sunIntensity", safeDouble(doc.skyConfig.sunIntensity, 1.0))
                put("iblIntensity", safeDouble(doc.skyConfig.iblIntensity, 1.0))
                put("fogEnabled", doc.skyConfig.fogEnabled)
                put("fogDistance", safeDouble(doc.skyConfig.fogDistance, 40.0))
                put("fogOpacity", safeDouble(doc.skyConfig.fogOpacity, 0.35))
                put("bloomStrength", safeDouble(doc.skyConfig.bloomStrength, 0.14))
                put("exposure", safeDouble(doc.skyConfig.exposure, 1.0))
                put("greenScreenEnabled", doc.skyConfig.greenScreenEnabled)
            })
            doc.audioTrack?.let { audio ->
                put("audioTrack", JSONObject().apply {
                    if (audio.uri != null) put("uri", audio.uri)
                    if (audio.localCachePath != null) put("localCachePath", audio.localCachePath)
                    put("displayName", audio.displayName)
                    put("durationMs", audio.durationMs)
                    put("volume", safeDouble(audio.volume, 1.0))
                    put("muted", audio.muted)
                    put("driveAutoLipSync", audio.driveAutoLipSync)
                    put("waveformPeaks", JSONArray(audio.waveformPeaks.map { safeDouble(it) }))
                    put("lipSyncSampleRateHz", audio.lipSyncSampleRateHz)
                    put("lipSyncSensitivity", safeDouble(audio.lipSyncSensitivity, 1.0))
                    put("lipSyncNoiseGate", safeDouble(audio.lipSyncNoiseGate, 0.08))
                    if (audio.lipSyncTargetNodeId != null) put("lipSyncTargetNodeId", audio.lipSyncTargetNodeId)
                    put("lipSyncSpeechHeadMotion", audio.lipSyncSpeechHeadMotion)
                    if (audio.lipSyncFrames.isNotEmpty()) {
                        val packed = FloatArray(audio.lipSyncFrames.size * 6)
                        audio.lipSyncFrames.forEachIndexed { idx, lf ->
                            val base = idx * 6
                            packed[base] = lf.viseme.ordinal.toFloat()
                            packed[base + 1] = lf.energy
                            packed[base + 2] = lf.mouthOpen
                            packed[base + 3] = lf.mouthWidth
                            packed[base + 4] = lf.mouthSmile
                            packed[base + 5] = lf.emphasis
                        }
                        put("lipSyncPacked", encodeFloats(packed))
                    }
                })
            }
            put("ambientColor", doc.ambientColor)
            put("ambientIntensity", safeDouble(doc.ambientIntensity, 0.35))
            put("updatedAt", doc.updatedAt)
            put("viewportCamera", JSONObject().apply {
                put("target", vec3ToJson(doc.viewportCamera.target))
                put("yawDeg", safeDouble(doc.viewportCamera.yawDeg, 32.0))
                put("pitchDeg", safeDouble(doc.viewportCamera.pitchDeg, 20.0))
                put("distance", safeDouble(doc.viewportCamera.distance, 6.2))
                put("orthographic", doc.viewportCamera.orthographic)
                put("preset", doc.viewportCamera.preset.name)
            })
            put("nodes", JSONArray().apply {
                doc.nodes.forEach { put(serializeNode(it)) }
            })
            put("timeline", JSONObject().apply {
                put("fps", doc.timeline.fps)
                put("totalFrames", doc.timeline.totalFrames)
                put("currentFrame", safeDouble(doc.timeline.currentFrame))
                put("isLooping", doc.timeline.isLooping)
                put("autoKey", doc.timeline.autoKey)
                put("zoom", safeDouble(doc.timeline.zoom, 1.0))
                put("hiddenTrackNodeIds", JSONArray(doc.timeline.hiddenTrackNodeIds.toList()))
                put("lockedTrackNodeIds", JSONArray(doc.timeline.lockedTrackNodeIds.toList()))
                put("keyframes", JSONArray().apply {
                    doc.timeline.keyframes.forEach { kf ->
                        put(JSONObject().apply {
                            put("id", kf.id)
                            put("targetNodeId", kf.targetNodeId)
                            if (kf.targetBoneId != null) put("targetBoneId", kf.targetBoneId)
                            put("frame", kf.frame)
                            put("property", kf.property.name)
                            put("vec3Value", vec3ToJson(kf.vec3Value))
                            put("floatValue", safeDouble(kf.floatValue, 45.0))
                            put("boolValue", kf.boolValue)
                            put("interpolation", kf.interpolation.name)
                        })
                    }
                })
                put("clips", JSONArray().apply {
                    doc.timeline.clips.forEach { clip ->
                        put(JSONObject().apply {
                            put("id", clip.id)
                            put("targetNodeId", clip.targetNodeId)
                            put("clipName", clip.clipName)
                            put("presetId", clip.presetId)
                            put("startFrame", clip.startFrame)
                            put("durationFrames", clip.durationFrames)
                            put("speed", safeDouble(clip.speed, 1.0))
                            put("loop", clip.loop)
                            put("enabled", clip.enabled)
                            put("colorHex", clip.colorHex)
                        })
                    }
                })
                put("cameraCuts", JSONArray().apply {
                    doc.timeline.cameraCuts.forEach { cut ->
                        put(JSONObject().apply {
                            put("id", cut.id)
                            put("frame", cut.frame)
                            put("cameraNodeId", cut.cameraNodeId)
                            put("blendFrames", cut.blendFrames)
                            put("label", cut.label)
                        })
                    }
                })
            })
        }
        return root.toString()
    }

    fun deserializeScene(json: String): SceneDocument {
        val root = JSONObject(json)
        val camObj = root.optJSONObject("viewportCamera")
        val cam = if (camObj != null) {
            ViewportCameraState(
                target = jsonToVec3(camObj.optJSONArray("target"), Vec3(0f, 1f, 0f)),
                yawDeg = camObj.optDouble("yawDeg", 32.0).toFloat(),
                pitchDeg = camObj.optDouble("pitchDeg", 20.0).toFloat(),
                distance = camObj.optDouble("distance", 6.2).toFloat(),
                orthographic = camObj.optBoolean("orthographic", false),
                preset = runCatching { CameraPreset.valueOf(camObj.optString("preset", "FREE")) }.getOrDefault(CameraPreset.FREE)
            )
        } else ViewportCameraState()

        val nodes = mutableListOf<SceneNode>()
        val nodesArr = root.optJSONArray("nodes")
        if (nodesArr != null) {
            for (i in 0 until nodesArr.length()) {
                nodes += deserializeNode(nodesArr.getJSONObject(i))
            }
        }

        val tlObj = root.optJSONObject("timeline")
        val timeline = if (tlObj != null) {
            val hiddenSet = mutableSetOf<String>()
            tlObj.optJSONArray("hiddenTrackNodeIds")?.let { arr ->
                for (i in 0 until arr.length()) hiddenSet.add(arr.getString(i))
            }
            val lockedSet = mutableSetOf<String>()
            tlObj.optJSONArray("lockedTrackNodeIds")?.let { arr ->
                for (i in 0 until arr.length()) lockedSet.add(arr.getString(i))
            }
            val kfs = mutableListOf<Keyframe>()
            tlObj.optJSONArray("keyframes")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    kfs += Keyframe(
                        id = o.optString("id"),
                        targetNodeId = o.optString("targetNodeId"),
                        targetBoneId = optNullableString(o, "targetBoneId"),
                        frame = o.optInt("frame", 0),
                        property = runCatching { KeyframeProperty.valueOf(o.optString("property")) }.getOrDefault(KeyframeProperty.POSITION),
                        vec3Value = jsonToVec3(o.optJSONArray("vec3Value"), Vec3.ZERO),
                        floatValue = o.optDouble("floatValue", 45.0).toFloat(),
                        boolValue = o.optBoolean("boolValue", true),
                        interpolation = runCatching { InterpolationType.valueOf(o.optString("interpolation")) }.getOrDefault(InterpolationType.EASE_IN_OUT)
                    )
                }
            }
            val clips = mutableListOf<AnimationClipTrack>()
            tlObj.optJSONArray("clips")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    clips += AnimationClipTrack(
                        id = o.optString("id"),
                        targetNodeId = o.optString("targetNodeId"),
                        clipName = o.optString("clipName", "Idle"),
                        presetId = o.optString("presetId", "idle"),
                        startFrame = o.optInt("startFrame", 0),
                        durationFrames = o.optInt("durationFrames", 60),
                        speed = o.optDouble("speed", 1.0).toFloat(),
                        loop = o.optBoolean("loop", true),
                        enabled = o.optBoolean("enabled", true),
                        colorHex = o.optLong("colorHex", 0xFF6366F1)
                    )
                }
            }
            val cameraCuts = mutableListOf<CameraCutMarker>()
            tlObj.optJSONArray("cameraCuts")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val camId = o.optString("cameraNodeId")
                    if (camId.isNotEmpty()) {
                        cameraCuts += CameraCutMarker(
                            id = o.optString("id").takeIf { it.isNotEmpty() } ?: java.util.UUID.randomUUID().toString(),
                            frame = o.optInt("frame", 0).coerceAtLeast(0),
                            cameraNodeId = camId,
                            blendFrames = o.optInt("blendFrames", 0).coerceIn(0, 120),
                            label = o.optString("label", "")
                        )
                    }
                }
            }
            TimelineState(
                fps = tlObj.optInt("fps", 30),
                totalFrames = tlObj.optInt("totalFrames", 150),
                currentFrame = tlObj.optDouble("currentFrame", 0.0).toFloat(),
                isPlaying = false,
                isLooping = tlObj.optBoolean("isLooping", true),
                autoKey = tlObj.optBoolean("autoKey", false),
                zoom = tlObj.optDouble("zoom", 1.0).toFloat(),
                keyframes = kfs,
                clips = clips,
                hiddenTrackNodeIds = hiddenSet,
                lockedTrackNodeIds = lockedSet,
                cameraCuts = cameraCuts
            )
        } else TimelineState()

        val backdropPreset = runCatching {
            BackdropPreset.valueOf(root.optString("backdropPreset", "STUDIO_DARK"))
        }.getOrDefault(BackdropPreset.STUDIO_DARK)

        val skyObj = root.optJSONObject("skyConfig")
        val skyConfig = if (skyObj != null) {
            val preset = runCatching {
                SkyEnvironmentPreset.valueOf(skyObj.optString("preset", SkyEnvironmentPreset.STUDIO_DARK_GRID.name))
            }.getOrDefault(SkyEnvironmentPreset.STUDIO_DARK_GRID)
            SkyEnvironmentConfig(
                preset = preset,
                sunElevationDeg = skyObj.optDouble("sunElevationDeg", preset.sunElevationDeg.toDouble()).toFloat(),
                sunAzimuthDeg = skyObj.optDouble("sunAzimuthDeg", preset.sunAzimuthDeg.toDouble()).toFloat(),
                sunIntensity = skyObj.optDouble("sunIntensity", preset.sunIntensity.toDouble()).toFloat(),
                iblIntensity = skyObj.optDouble("iblIntensity", preset.iblIntensity.toDouble()).toFloat(),
                fogEnabled = skyObj.optBoolean("fogEnabled", true),
                fogDistance = skyObj.optDouble("fogDistance", preset.fogDistance.toDouble()).toFloat(),
                fogOpacity = skyObj.optDouble("fogOpacity", preset.fogOpacity.toDouble()).toFloat(),
                bloomStrength = skyObj.optDouble("bloomStrength", 0.14).toFloat(),
                exposure = skyObj.optDouble("exposure", 1.0).toFloat(),
                greenScreenEnabled = skyObj.optBoolean("greenScreenEnabled", false)
            )
        } else SkyEnvironmentConfig()

        val audioObj = root.optJSONObject("audioTrack")
        val audioTrack = if (audioObj != null) {
            val peaks = mutableListOf<Float>()
            audioObj.optJSONArray("waveformPeaks")?.let { arr ->
                for (i in 0 until arr.length()) peaks += arr.optDouble(i, 0.0).toFloat()
            }
            val lipSyncFrames = mutableListOf<LipSyncFrame>()
            val packedStr = optNullableString(audioObj, "lipSyncPacked")
            if (packedStr != null) {
                val packed = decodeFloats(packedStr)
                val visemes = LipSyncViseme.entries
                val count = packed.size / 6
                for (i in 0 until count) {
                    val base = i * 6
                    val vOrd = packed[base].toInt().coerceIn(0, visemes.lastIndex)
                    lipSyncFrames += LipSyncFrame(
                        viseme = visemes[vOrd],
                        energy = packed[base + 1].coerceIn(0f, 1f),
                        mouthOpen = packed[base + 2].coerceIn(0f, 1f),
                        mouthWidth = packed[base + 3].coerceIn(0.45f, 1.45f),
                        mouthSmile = packed[base + 4].coerceIn(-1f, 1f),
                        emphasis = packed[base + 5].coerceIn(0f, 1f)
                    )
                }
            }
            AudioTrackData(
                uri = optNullableString(audioObj, "uri"),
                localCachePath = optNullableString(audioObj, "localCachePath"),
                displayName = audioObj.optString("displayName", "Audio Track"),
                durationMs = audioObj.optLong("durationMs", 0L),
                volume = audioObj.optDouble("volume", 1.0).toFloat(),
                muted = audioObj.optBoolean("muted", false),
                driveAutoLipSync = audioObj.optBoolean("driveAutoLipSync", true),
                waveformPeaks = peaks,
                lipSyncFrames = lipSyncFrames,
                lipSyncSampleRateHz = audioObj.optInt("lipSyncSampleRateHz", 30).coerceIn(10, 60),
                lipSyncSensitivity = audioObj.optDouble("lipSyncSensitivity", 1.0).toFloat().coerceIn(0.2f, 2.5f),
                lipSyncNoiseGate = audioObj.optDouble("lipSyncNoiseGate", 0.08).toFloat().coerceIn(0f, 0.5f),
                lipSyncTargetNodeId = optNullableString(audioObj, "lipSyncTargetNodeId"),
                lipSyncSpeechHeadMotion = audioObj.optBoolean("lipSyncSpeechHeadMotion", true)
            )
        } else null

        return SceneDocument(
            projectId = root.optString("projectId"),
            projectName = root.optString("projectName", "Untitled Scene"),
            nodes = nodes,
            timeline = timeline,
            viewportCamera = cam,
            backdropPreset = backdropPreset,
            skyConfig = skyConfig,
            audioTrack = audioTrack,
            ambientColor = root.optLong("ambientColor", 0xFF1A2035),
            ambientIntensity = root.optDouble("ambientIntensity", 0.35).toFloat(),
            updatedAt = root.optLong("updatedAt", System.currentTimeMillis())
        )
    }

    fun serializeNode(node: SceneNode): JSONObject = JSONObject().apply {
        put("id", node.id)
        if (node.parentId != null) put("parentId", node.parentId)
        if (node.parentBoneId != null) put("parentBoneId", node.parentBoneId)
        put("name", node.name)
        put("nodeType", node.nodeType.name)
        put("primitiveKind", node.primitiveKind.name)
        put("visible", node.visible)
        put("locked", node.locked)
        put("categoryTag", node.categoryTag)
        if (node.sourceFormat != null) put("sourceFormat", node.sourceFormat)
        if (node.pivotOffset != Vec3.ZERO) put("pivotOffset", vec3ToJson(node.pivotOffset))
        put("transform", JSONObject().apply {
            put("position", vec3ToJson(node.transform.position))
            put("rotation", vec3ToJson(node.transform.rotation))
            put("scale", vec3ToJson(node.transform.scale))
        })
        put("material", JSONObject().apply {
            put("name", node.material.name)
            put("baseColor", node.material.baseColor)
            put("roughness", safeDouble(node.material.roughness, 0.45))
            put("metallic", safeDouble(node.material.metallic, 0.15))
            put("opacity", safeDouble(node.material.opacity, 1.0))
            put("emissionColor", node.material.emissionColor)
            put("emissionStrength", safeDouble(node.material.emissionStrength, 0.0))
            if (node.material.texturePath != null) put("texturePath", node.material.texturePath)
            if (node.material.metallicMapPath != null) put("metallicMapPath", node.material.metallicMapPath)
            if (node.material.roughnessMapPath != null) put("roughnessMapPath", node.material.roughnessMapPath)
            if (node.material.normalMapPath != null) put("normalMapPath", node.material.normalMapPath)
            if (node.material.reflectionMapPath != null) put("reflectionMapPath", node.material.reflectionMapPath)
            put("normalStrength", safeDouble(node.material.normalStrength, 1.0))
            put("uvScale", safeDouble(node.material.uvScale, 1.0))
            put("subsurface", safeDouble(node.material.subsurface, 0.0))
            if (node.material.skinPreset != null) put("skinPreset", node.material.skinPreset)
            put("shaderStyle", node.material.shaderStyle)
            put("pixelBlend", node.material.pixelBlend)
            put("cullMode", node.material.cullMode.name)
            put("unlit", node.material.unlit)
            put("smoothnessAngle", safeDouble(node.material.smoothnessAngle, 50.0))
        })
        node.mesh?.let { m ->
            put("mesh", JSONObject().apply {
                put("v", encodeFloats(m.vertices))
                put("n", encodeFloats(m.normals))
                put("uv", encodeFloats(m.uvs))
                put("i", encodeInts(m.indices))
                put("ji", encodeInts(m.jointIndices))
                put("jw", encodeFloats(m.jointWeights))
                if (m.useVertexColors) {
                    put("c", encodeFloats(m.colors))
                    put("vc", true)
                }
            })
        }
        node.skeleton?.let { sk ->
            put("skeleton", JSONArray().apply {
                sk.bones.forEach { b ->
                    put(JSONObject().apply {
                        put("id", b.id)
                        put("name", b.name)
                        if (b.parentId != null) put("parentId", b.parentId)
                        put("localOffset", vec3ToJson(b.localOffset))
                        put("length", safeDouble(b.length, 0.4))
                        put("poseRotation", vec3ToJson(b.poseRotation))
                    })
                }
            })
        }
        node.light?.let { l ->
            put("light", JSONObject().apply {
                put("lightType", l.lightType.name)
                put("color", l.color)
                put("intensity", safeDouble(l.intensity, 1.4))
                put("range", safeDouble(l.range, 16.0))
                put("castShadows", l.castShadows)
                put("spotInnerDeg", safeDouble(l.spotInnerDeg, 22.0))
                put("spotOuterDeg", safeDouble(l.spotOuterDeg, 38.0))
            })
        }
        node.camera?.let { c ->
            put("camera", JSONObject().apply {
                put("fov", safeDouble(c.fov, 45.0))
                put("nearClip", safeDouble(c.nearClip, 0.1))
                put("farClip", safeDouble(c.farClip, 120.0))
                put("isActive", c.isActive)
                if (c.lookAtTargetNodeId != null) put("lookAtTargetNodeId", c.lookAtTargetNodeId)
                put("lookAtHeightOffset", safeDouble(c.lookAtHeightOffset, 1.15))
                put("followTargetOffset", c.followTargetOffset)
                put("shakePreset", c.shakePreset.name)
                put("shakeIntensity", safeDouble(c.shakeIntensity, 0.0))
                put("shakeFrequency", safeDouble(c.shakeFrequency, 6.0))
                put("dutchRollDeg", safeDouble(c.dutchRollDeg, 0.0))
            })
        }
        node.textData?.let { td ->
            put("textData", JSONObject().apply {
                put("text", td.text)
                put("depth", safeDouble(td.depth, 0.24))
                put("fontSize", safeDouble(td.fontSize, 0.65))
                put("bevel", safeDouble(td.bevel, 0.03))
                put("bold", td.bold)
            })
        }
        node.mediaPlane?.let { mp ->
            put("mediaPlane", JSONObject().apply {
                if (mp.mediaUri != null) put("mediaUri", mp.mediaUri)
                if (mp.localCachePath != null) put("localCachePath", mp.localCachePath)
                put("isVideo", mp.isVideo)
                put("chromaKeyMode", mp.chromaKeyMode.name)
                put("chromaThreshold", safeDouble(mp.chromaThreshold, 0.18))
                put("billboard", mp.billboard)
                put("emissiveBoost", safeDouble(mp.emissiveBoost, 1.0))
                put("aspectRatio", safeDouble(mp.aspectRatio, 16.0 / 9.0))
            })
        }
        node.physics?.let { ph ->
            put("physics", JSONObject().apply {
                put("enabled", ph.enabled)
                put("bodyType", ph.bodyType.name)
                put("mass", safeDouble(ph.mass, 1.0))
                put("bounciness", safeDouble(ph.bounciness, 0.45))
                put("friction", safeDouble(ph.friction, 0.35))
                put("gravityScale", safeDouble(ph.gravityScale, 1.0))
                put("initialVelocity", vec3ToJson(ph.initialVelocity))
            })
        }
        node.cloth?.let { cl ->
            put("cloth", JSONObject().apply {
                put("preset", cl.preset.name)
                put("windDirection", vec3ToJson(cl.windDirection))
                put("windStrength", safeDouble(cl.windStrength, 3.5))
                put("gustFrequency", safeDouble(cl.gustFrequency, 2.2))
                put("gravityY", safeDouble(cl.gravityY, -9.81))
                put("damping", safeDouble(cl.damping, 0.985))
                put("iterations", cl.iterations)
                put("cols", cl.cols)
                put("rows", cl.rows)
            })
        }
    }

    fun deserializeNode(o: JSONObject): SceneNode {
        val trObj = o.optJSONObject("transform")
        val transform = if (trObj != null) {
            Transform3D(
                position = jsonToVec3(trObj.optJSONArray("position"), Vec3.ZERO),
                rotation = jsonToVec3(trObj.optJSONArray("rotation"), Vec3.ZERO),
                scale = jsonToVec3(trObj.optJSONArray("scale"), Vec3.ONE)
            )
        } else Transform3D()

        val matObj = o.optJSONObject("material")
        val mat = if (matObj != null) {
            MaterialData(
                name = matObj.optString("name", "Studio Material"),
                baseColor = matObj.optLong("baseColor", 0xFF6366F1),
                roughness = matObj.optDouble("roughness", 0.45).toFloat(),
                metallic = matObj.optDouble("metallic", 0.15).toFloat(),
                opacity = matObj.optDouble("opacity", 1.0).toFloat(),
                emissionColor = matObj.optLong("emissionColor", 0xFF000000),
                emissionStrength = matObj.optDouble("emissionStrength", 0.0).toFloat(),
                texturePath = optNullableString(matObj, "texturePath"),
                metallicMapPath = optNullableString(matObj, "metallicMapPath"),
                roughnessMapPath = optNullableString(matObj, "roughnessMapPath"),
                normalMapPath = optNullableString(matObj, "normalMapPath"),
                reflectionMapPath = optNullableString(matObj, "reflectionMapPath"),
                normalStrength = matObj.optDouble("normalStrength", 1.0).toFloat(),
                uvScale = matObj.optDouble("uvScale", 1.0).toFloat(),
                subsurface = matObj.optDouble("subsurface", 0.0).toFloat(),
                skinPreset = optNullableString(matObj, "skinPreset"),
                shaderStyle = matObj.optString("shaderStyle", "PBR"),
                pixelBlend = matObj.optBoolean("pixelBlend", true),
                cullMode = runCatching { CullMode.valueOf(matObj.optString("cullMode", "AUTO")) }.getOrDefault(CullMode.AUTO),
                unlit = matObj.optBoolean("unlit", false),
                smoothnessAngle = matObj.optDouble("smoothnessAngle", 50.0).toFloat()
            )
        } else MaterialData()

        val meshObj = o.optJSONObject("mesh")
        val mesh = if (meshObj != null) {
            val verts = decodeFloats(meshObj.optString("v"))
            val hasVc = meshObj.optBoolean("vc", false)
            val cols = if (hasVc && meshObj.has("c")) decodeFloats(meshObj.optString("c")) else FloatArray(verts.size) { 1f }
            MeshData(
                vertices = verts,
                normals = decodeFloats(meshObj.optString("n")),
                uvs = decodeFloats(meshObj.optString("uv")),
                indices = decodeInts(meshObj.optString("i")),
                jointIndices = decodeInts(meshObj.optString("ji")),
                jointWeights = decodeFloats(meshObj.optString("jw")),
                colors = if (cols.size == verts.size) cols else FloatArray(verts.size) { 1f },
                useVertexColors = hasVc && cols.size == verts.size
            )
        } else null

        val skelArr = o.optJSONArray("skeleton")
        val skeleton = if (skelArr != null) {
            val bones = mutableListOf<BoneNode>()
            for (i in 0 until skelArr.length()) {
                val bo = skelArr.getJSONObject(i)
                bones += BoneNode(
                    id = bo.optString("id"),
                    name = bo.optString("name"),
                    parentId = optNullableString(bo, "parentId"),
                    localOffset = jsonToVec3(bo.optJSONArray("localOffset"), Vec3.ZERO),
                    length = bo.optDouble("length", 0.4).toFloat(),
                    poseRotation = jsonToVec3(bo.optJSONArray("poseRotation"), Vec3.ZERO)
                )
            }
            SkeletonData(bones)
        } else null

        val lightObj = o.optJSONObject("light")
        val light = if (lightObj != null) {
            LightData(
                lightType = runCatching { LightType.valueOf(lightObj.optString("lightType")) }.getOrDefault(LightType.POINT),
                color = lightObj.optLong("color", 0xFFFFFFFF),
                intensity = lightObj.optDouble("intensity", 1.4).toFloat(),
                range = lightObj.optDouble("range", 16.0).toFloat(),
                castShadows = lightObj.optBoolean("castShadows", true),
                spotInnerDeg = lightObj.optDouble("spotInnerDeg", 22.0).toFloat(),
                spotOuterDeg = lightObj.optDouble("spotOuterDeg", 38.0).toFloat()
            )
        } else null

        val camObj = o.optJSONObject("camera")
        val camera = if (camObj != null) {
            CameraData(
                fov = camObj.optDouble("fov", 45.0).toFloat(),
                nearClip = camObj.optDouble("nearClip", 0.1).toFloat(),
                farClip = camObj.optDouble("farClip", 120.0).toFloat(),
                isActive = camObj.optBoolean("isActive", true),
                lookAtTargetNodeId = optNullableString(camObj, "lookAtTargetNodeId"),
                lookAtHeightOffset = camObj.optDouble("lookAtHeightOffset", 1.15).toFloat().coerceIn(-5f, 10f),
                followTargetOffset = camObj.optBoolean("followTargetOffset", false),
                shakePreset = runCatching {
                    CameraShakePreset.valueOf(camObj.optString("shakePreset", CameraShakePreset.NONE.name))
                }.getOrDefault(CameraShakePreset.NONE),
                shakeIntensity = camObj.optDouble("shakeIntensity", 0.0).toFloat().coerceIn(0f, 1f),
                shakeFrequency = camObj.optDouble("shakeFrequency", 6.0).toFloat().coerceIn(1f, 20f),
                dutchRollDeg = camObj.optDouble("dutchRollDeg", 0.0).toFloat().coerceIn(-35f, 35f)
            )
        } else null

        val textObj = o.optJSONObject("textData")
        val textData = if (textObj != null) {
            Text3DData(
                text = textObj.optString("text", "YOUR TEXT"),
                depth = textObj.optDouble("depth", 0.24).toFloat(),
                fontSize = textObj.optDouble("fontSize", 0.65).toFloat(),
                bevel = textObj.optDouble("bevel", 0.03).toFloat(),
                bold = textObj.optBoolean("bold", true)
            )
        } else null

        val mediaObj = o.optJSONObject("mediaPlane")
        val mediaPlane = if (mediaObj != null) {
            MediaPlaneData(
                mediaUri = optNullableString(mediaObj, "mediaUri"),
                localCachePath = optNullableString(mediaObj, "localCachePath"),
                isVideo = mediaObj.optBoolean("isVideo", false),
                chromaKeyMode = runCatching { ChromaKeyMode.valueOf(mediaObj.optString("chromaKeyMode", "NONE")) }.getOrDefault(ChromaKeyMode.NONE),
                chromaThreshold = mediaObj.optDouble("chromaThreshold", 0.18).toFloat(),
                billboard = mediaObj.optBoolean("billboard", false),
                emissiveBoost = mediaObj.optDouble("emissiveBoost", 1.0).toFloat(),
                aspectRatio = mediaObj.optDouble("aspectRatio", 16.0 / 9.0).toFloat()
            )
        } else null

        val physObj = o.optJSONObject("physics")
        val physics = if (physObj != null) {
            PhysicsBodyData(
                enabled = physObj.optBoolean("enabled", false),
                bodyType = runCatching { PhysicsBodyType.valueOf(physObj.optString("bodyType", "DYNAMIC")) }.getOrDefault(PhysicsBodyType.DYNAMIC),
                mass = physObj.optDouble("mass", 1.0).toFloat(),
                bounciness = physObj.optDouble("bounciness", 0.45).toFloat(),
                friction = physObj.optDouble("friction", 0.35).toFloat(),
                gravityScale = physObj.optDouble("gravityScale", 1.0).toFloat(),
                initialVelocity = jsonToVec3(physObj.optJSONArray("initialVelocity"), Vec3.ZERO)
            )
        } else null

        val clothObj = o.optJSONObject("cloth")
        val cloth = if (clothObj != null) {
            ClothSimConfig(
                preset = runCatching { ClothPreset.valueOf(clothObj.optString("preset", "FLAG")) }.getOrDefault(ClothPreset.FLAG),
                windDirection = jsonToVec3(clothObj.optJSONArray("windDirection"), Vec3(1f, 0.1f, 0.25f)),
                windStrength = clothObj.optDouble("windStrength", 3.5).toFloat(),
                gustFrequency = clothObj.optDouble("gustFrequency", 2.2).toFloat(),
                gravityY = clothObj.optDouble("gravityY", -9.81).toFloat(),
                damping = clothObj.optDouble("damping", 0.985).toFloat(),
                iterations = clothObj.optInt("iterations", 4),
                cols = clothObj.optInt("cols", 12),
                rows = clothObj.optInt("rows", 10)
            )
        } else null

        return SceneNode(
            id = o.optString("id"),
            parentId = optNullableString(o, "parentId"),
            parentBoneId = optNullableString(o, "parentBoneId"),
            name = o.optString("name", "Object"),
            nodeType = runCatching { NodeType.valueOf(o.optString("nodeType")) }.getOrDefault(NodeType.MESH),
            primitiveKind = runCatching { PrimitiveKind.valueOf(o.optString("primitiveKind")) }.getOrDefault(PrimitiveKind.CUSTOM),
            transform = transform,
            pivotOffset = jsonToVec3(o.optJSONArray("pivotOffset"), Vec3.ZERO),
            visible = o.optBoolean("visible", true),
            locked = o.optBoolean("locked", false),
            mesh = mesh,
            material = mat,
            skeleton = skeleton,
            light = light,
            camera = camera,
            textData = textData,
            mediaPlane = mediaPlane,
            physics = physics,
            cloth = cloth,
            categoryTag = o.optString("categoryTag", "CUSTOM"),
            sourceFormat = optNullableString(o, "sourceFormat")
        )
    }

    private fun safeDouble(v: Float, fallback: Double = 0.0): Double =
        if (v.isFinite()) v.toDouble() else fallback

    private fun optNullableString(o: JSONObject, key: String): String? =
        if (!o.isNull(key)) o.optString(key).takeIf { it.isNotEmpty() } else null

    private fun vec3ToJson(v: Vec3) = JSONArray(listOf(safeDouble(v.x), safeDouble(v.y), safeDouble(v.z)))

    private fun jsonToVec3(arr: JSONArray?, fallback: Vec3): Vec3 {
        if (arr == null || arr.length() < 3) return fallback
        val x = arr.optDouble(0, fallback.x.toDouble()).toFloat()
        val y = arr.optDouble(1, fallback.y.toDouble()).toFloat()
        val z = arr.optDouble(2, fallback.z.toDouble()).toFloat()
        return Vec3(
            if (x.isFinite()) x else fallback.x,
            if (y.isFinite()) y else fallback.y,
            if (z.isFinite()) z else fallback.z
        )
    }

    private val b64Alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val b64DecodeTable = IntArray(128) { -1 }.apply {
        for (i in b64Alphabet.indices) this[b64Alphabet[i].code] = i
    }

    private fun base64Encode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val has1 = i + 1 < bytes.size
            val has2 = i + 2 < bytes.size
            val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(b64Alphabet[(triple shr 18) and 0x3F])
            out.append(b64Alphabet[(triple shr 12) and 0x3F])
            out.append(if (has1) b64Alphabet[(triple shr 6) and 0x3F] else '=')
            out.append(if (has2) b64Alphabet[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    private fun base64Decode(input: String): ByteArray {
        if (input.isEmpty()) return ByteArray(0)
        val out = ByteArray((input.length * 3) / 4 + 3)
        var outLen = 0
        var acc = 0
        var bits = 0
        for (ch in input) {
            if (ch == '=' ) break
            val code = ch.code
            if (code >= 128) continue
            val v = b64DecodeTable[code]
            if (v < 0) continue
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outLen++] = ((acc shr bits) and 0xFF).toByte()
            }
        }
        return out.copyOf(outLen)
    }

    private fun encodeFloats(arr: FloatArray): String {
        if (arr.isEmpty()) return ""
        val bb = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        arr.forEach { bb.putFloat(if (it.isFinite()) it else 0f) }
        return base64Encode(bb.array())
    }

    private fun decodeFloats(b64: String): FloatArray {
        if (b64.isEmpty()) return FloatArray(0)
        return runCatching {
            val raw = base64Decode(b64)
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            FloatArray(raw.size / 4) {
                val f = bb.float
                if (f.isFinite()) f else 0f
            }
        }.getOrElse { FloatArray(0) }
    }

    private fun encodeInts(arr: IntArray): String {
        if (arr.isEmpty()) return ""
        val bb = ByteBuffer.allocate(arr.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        arr.forEach { bb.putInt(it) }
        return base64Encode(bb.array())
    }

    private fun decodeInts(b64: String): IntArray {
        if (b64.isEmpty()) return IntArray(0)
        return runCatching {
            val raw = base64Decode(b64)
            val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
            IntArray(raw.size / 4) { bb.int }
        }.getOrElse { IntArray(0) }
    }

    fun serializePoseMap(pose: Map<String, Vec3>): String {
        val sb = StringBuilder("{")
        var first = true
        pose.forEach { (boneId, rot) ->
            if (!first) sb.append(',')
            first = false
            val safeKey = boneId.replace("\"", "")
            val sx = if (rot.x.isFinite()) rot.x else 0f
            val sy = if (rot.y.isFinite()) rot.y else 0f
            val sz = if (rot.z.isFinite()) rot.z else 0f
            sb.append('"').append(safeKey).append("\":[")
                .append(sx).append(',').append(sy).append(',').append(sz)
                .append(']')
        }
        sb.append('}')
        return sb.toString()
    }

    private val POSE_ENTRY_REGEX = Regex("\"([^\"]+)\"\\s*:\\s*\\[\\s*([-+0-9.eE]+)\\s*,\\s*([-+0-9.eE]+)\\s*,\\s*([-+0-9.eE]+)\\s*\\]")

    fun deserializePoseMap(json: String): Map<String, Vec3> {
        val out = LinkedHashMap<String, Vec3>()
        if (json.isBlank()) return out
        POSE_ENTRY_REGEX.findAll(json).forEach { m ->
            val key = m.groupValues[1]
            val x = m.groupValues[2].toFloatOrNull() ?: 0f
            val y = m.groupValues[3].toFloatOrNull() ?: 0f
            val z = m.groupValues[4].toFloatOrNull() ?: 0f
            out[key] = Vec3(x, y, z)
        }
        return out
    }
}
