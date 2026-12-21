package com.example.data

import com.example.engine.audio.LipSyncFrame
import com.example.engine.audio.LipSyncViseme
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.AudioTrackData
import com.example.engine.model.BackdropPreset
import com.example.engine.model.BoneNode
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraPreset
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.CloudClusterConfig
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.ColorGradingPreset
import com.example.engine.model.CullMode
import com.example.engine.model.EasingCurve
import com.example.engine.model.FacialExpressionConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.FacialRigState
import com.example.engine.model.FlipbookLoopMode
import com.example.engine.model.RigLandmarkSet
import com.example.engine.model.TurnaroundPlaneConfig
import com.example.engine.model.TurnaroundPlaneSlot
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeEasingPreset
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.OnionSkinConfig
import com.example.engine.model.VfxEmitterConfig
import com.example.engine.model.VfxParticlePreset
import com.example.engine.model.LandscapeConfig
import com.example.engine.model.LandscapeNoiseType
import com.example.engine.model.LandscapePreset
import com.example.engine.model.LightBeamData
import com.example.engine.model.LightData
import com.example.engine.model.LightMasks
import com.example.engine.model.LightType
import com.example.engine.model.LocomotionConfig
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.MaterialData
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.MeshData
import com.example.engine.model.NodeType
import com.example.engine.model.BodyColliderCapsule
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.PhysicsBodyType
import com.example.engine.model.PhysicsBoneChainConfig
import com.example.engine.physics.ClothMaterialPreset
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.ProceduralHdriConfig
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.ProceduralMotionConfig
import com.example.engine.model.ProceduralPbrType
import com.example.engine.model.ProportionalEditConfig
import com.example.engine.model.ProportionalFalloff
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.SpringBoneConfig
import com.example.engine.model.Text3DData
import com.example.engine.model.TimelineState
import com.example.engine.model.ToneMapMode
import com.example.engine.model.Transform3D
import com.example.engine.model.UvPackStats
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
                if (doc.skyConfig.skyPanoramaPath != null) put("skyPanoramaPath", doc.skyConfig.skyPanoramaPath)
                put("skyPanoramaRotationDeg", safeDouble(doc.skyConfig.skyPanoramaRotationDeg, 0.0))
                put("skyPanoramaExposure", safeDouble(doc.skyConfig.skyPanoramaExposure, 1.0))
                put("heightFogDensity", safeDouble(doc.skyConfig.heightFogDensity, 0.0))
                put("heightFogHeight", safeDouble(doc.skyConfig.heightFogHeight, 4.0))
                put("heightFogColor", doc.skyConfig.heightFogColor)
                put("cloudDensity", safeDouble(doc.skyConfig.cloudDensity, 0.35))
                put("bloomIntensity", safeDouble(doc.skyConfig.bloomIntensity, 0.0))
                if (doc.skyConfig.activeWeatherPreset != null) put("activeWeatherPreset", doc.skyConfig.activeWeatherPreset)
                put("weatherIntensity", safeDouble(doc.skyConfig.weatherIntensity, 0.75))
                if (doc.skyConfig.vignetteStrength > 0f) {
                    put("vignetteStrength", safeDouble(doc.skyConfig.vignetteStrength, 0.0))
                }
                val cg = doc.skyConfig.colorGrading
                if (!cg.isNeutral() || cg.preset != ColorGradingPreset.NEUTRAL) {
                    put("colorGrading", JSONObject().apply {
                        put("preset", cg.preset.name)
                        put("exposure", safeDouble(cg.exposure, 0.0))
                        put("contrast", safeDouble(cg.contrast, 1.0))
                        put("saturation", safeDouble(cg.saturation, 1.0))
                        put("temperature", safeDouble(cg.temperature, 0.0))
                    })
                }
                val hdri = doc.skyConfig.proceduralHdri
                put("proceduralHdri", JSONObject().apply {
                    put("enabled", hdri.enabled)
                    put("preset", hdri.preset.name)
                    put("sunElevationDeg", safeDouble(hdri.sunElevationDeg, 18.0))
                    put("turbidity", safeDouble(hdri.turbidity, 2.5))
                    put("ozone", safeDouble(hdri.ozone, 1.0))
                    put("exposure", safeDouble(hdri.exposure, 1.0))
                    put("tonemap", hdri.tonemap.name)
                })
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
            if (doc.hiddenLayers.isNotEmpty()) {
                put("hiddenLayers", JSONArray(doc.hiddenLayers.toList()))
            }
            if (doc.renderDisabledLayers.isNotEmpty()) {
                put("renderDisabledLayers", JSONArray(doc.renderDisabledLayers.toList()))
            }
            val pe = doc.proportionalEdit
            if (pe.enabled || pe.connectedOnly || pe.mirrorX || pe.falloff != ProportionalFalloff.SMOOTH) {
                put("proportionalEdit", JSONObject().apply {
                    put("enabled", pe.enabled)
                    put("radius", safeDouble(pe.radius, 0.35))
                    put("falloff", pe.falloff.name)
                    put("connectedOnly", pe.connectedOnly)
                    put("mirrorX", pe.mirrorX)
                })
            }
            put("aspectRatioPreset", doc.aspectRatioPreset.name)
            put("realismPass", JSONObject().apply {
                val rp = doc.realismPass.clamped()
                put("ssaoEnabled", rp.ssaoEnabled)
                put("ssaoStrength", safeDouble(rp.ssaoStrength, 0.45))
                put("ssaoRadius", safeDouble(rp.ssaoRadius, 0.6))
                put("softShadows", rp.softShadows)
                put("shadowSoftness", safeDouble(rp.shadowSoftness, 1.2))
                put("glassRefractionEnabled", rp.glassRefractionEnabled)
            })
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
                            if (kf.easing != null) put("easing", kf.easing.name)
                            if (kf.easingPreset != null) {
                                put("easingPreset", kf.easingPreset.name)
                                put("outX", safeDouble(kf.outX, 0.42))
                                put("outY", safeDouble(kf.outY, 0.0))
                                put("inX", safeDouble(kf.inX, 0.58))
                                put("inY", safeDouble(kf.inY, 1.0))
                            }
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
            if (doc.turnaroundPlanes.isNotEmpty()) {
                put("turnaroundPlanes", JSONArray().apply {
                    doc.turnaroundPlanes.forEach { tp ->
                        put(JSONObject().apply {
                            put("slot", tp.slot.name)
                            if (tp.imagePath != null) put("imagePath", tp.imagePath)
                            put("opacity", safeDouble(tp.opacity, 0.55))
                            put("scale", safeDouble(tp.scale, 2.4))
                            put("visible", tp.visible)
                        })
                    }
                })
            }
            if (doc.onionSkin.enabled || doc.onionSkin != OnionSkinConfig()) {
                put("onionSkin", JSONObject().apply {
                    put("enabled", doc.onionSkin.enabled)
                    put("prevFrames", doc.onionSkin.prevFrames.coerceIn(0, 6))
                    put("nextFrames", doc.onionSkin.nextFrames.coerceIn(0, 6))
                    put("opacity", safeDouble(doc.onionSkin.opacity.coerceIn(0.05f, 0.85f), 0.30))
                    put("frameStep", doc.onionSkin.frameStep.coerceIn(1, 12))
                })
            }
            if (doc.vfxEmitters.isNotEmpty()) {
                put("vfxEmitters", JSONArray().apply {
                    doc.vfxEmitters.forEach { em ->
                        put(JSONObject().apply {
                            put("id", em.id)
                            put("name", em.name)
                            put("preset", em.preset.name)
                            put("position", vec3ToJson(em.position))
                            put("radius", safeDouble(em.radius, 0.45))
                            put("count", em.count.coerceIn(1, VfxEmitterConfig.MAX_PARTICLES))
                            put("scale", safeDouble(em.scale, 1.0))
                            put("seed", em.seed)
                            put("enabled", em.enabled)
                        })
                    }
                })
            }
            if (doc.impactFrames.isNotEmpty()) {
                put("impactFrames", JSONArray().apply {
                    doc.impactFrames.forEach { ev ->
                        val c = ev.clamped()
                        put(JSONObject().apply {
                            put("triggerFrame", c.triggerFrame)
                            put("dimFrames", c.dimFrames)
                            put("flashFrames", c.flashFrames)
                            put("hitScreenX", safeDouble(c.hitScreenX, 0.5))
                            put("hitScreenY", safeDouble(c.hitScreenY, 0.5))
                            put("radialLines", c.radialLines)
                            put("safeMode", c.safeMode)
                        })
                    }
                })
            }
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
        val sharedMeshes = LinkedHashMap<String, MeshData>()
        val nodesArr = root.optJSONArray("nodes")
        if (nodesArr != null) {
            for (i in 0 until nodesArr.length()) {
                val parsed = deserializeNode(nodesArr.getJSONObject(i))
                val sid = parsed.sharedMeshId
                if (sid != null) {
                    val canonical = sharedMeshes[sid]
                    if (canonical != null) {
                        nodes += parsed.copy(mesh = canonical)
                    } else {
                        parsed.mesh?.let { sharedMeshes[sid] = it }
                        nodes += parsed
                    }
                } else {
                    nodes += parsed
                }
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
                        interpolation = runCatching { InterpolationType.valueOf(o.optString("interpolation")) }.getOrDefault(InterpolationType.EASE_IN_OUT),
                        easing = optNullableString(o, "easing")?.let { raw ->
                            runCatching { EasingCurve.valueOf(raw) }.getOrNull()
                        },
                        easingPreset = optNullableString(o, "easingPreset")?.let { raw ->
                            KeyframeEasingPreset.fromString(raw)
                        },
                        outX = o.optDouble("outX", 0.42).toFloat().coerceIn(0f, 1f),
                        outY = o.optDouble("outY", 0.0).toFloat().coerceIn(-0.6f, 1.6f),
                        inX = o.optDouble("inX", 0.58).toFloat().coerceIn(0f, 1f),
                        inY = o.optDouble("inY", 1.0).toFloat().coerceIn(-0.6f, 1.6f)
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
                greenScreenEnabled = skyObj.optBoolean("greenScreenEnabled", false),
                skyPanoramaPath = optNullableString(skyObj, "skyPanoramaPath"),
                skyPanoramaRotationDeg = skyObj.optDouble("skyPanoramaRotationDeg", 0.0).toFloat(),
                skyPanoramaExposure = skyObj.optDouble("skyPanoramaExposure", 1.0).toFloat().coerceIn(0.1f, 4.0f),
                heightFogDensity = skyObj.optDouble("heightFogDensity", 0.0).toFloat().coerceIn(0f, 1f),
                heightFogHeight = skyObj.optDouble("heightFogHeight", 4.0).toFloat().coerceIn(0.5f, 30f),
                heightFogColor = skyObj.optLong("heightFogColor", 0xFFB8C9DC),
                cloudDensity = skyObj.optDouble("cloudDensity", 0.35).toFloat().coerceIn(0f, 1f),
                bloomIntensity = skyObj.optDouble("bloomIntensity", 0.0).toFloat().coerceIn(0f, 1f),
                activeWeatherPreset = optNullableString(skyObj, "activeWeatherPreset"),
                weatherIntensity = skyObj.optDouble("weatherIntensity", 0.75).toFloat().coerceIn(0f, 1f),
                vignetteStrength = skyObj.optDouble("vignetteStrength", 0.0).toFloat().coerceIn(0f, 1f),
                colorGrading = skyObj.optJSONObject("colorGrading")?.let { cgObj ->
                    ColorGradingConfig(
                        preset = ColorGradingPreset.fromString(cgObj.optString("preset", "NEUTRAL")),
                        exposure = cgObj.optDouble("exposure", 0.0).toFloat(),
                        contrast = cgObj.optDouble("contrast", 1.0).toFloat(),
                        saturation = cgObj.optDouble("saturation", 1.0).toFloat(),
                        temperature = cgObj.optDouble("temperature", 0.0).toFloat()
                    ).clamped()
                } ?: ColorGradingConfig(),
                proceduralHdri = skyObj.optJSONObject("proceduralHdri")?.let { hdriObj ->
                    ProceduralHdriConfig(
                        enabled = hdriObj.optBoolean("enabled", false),
                        preset = ProceduralHdriPreset.fromName(hdriObj.optString("preset", "STUDIO_SOFTBOX")),
                        sunElevationDeg = hdriObj.optDouble("sunElevationDeg", 18.0).toFloat(),
                        turbidity = hdriObj.optDouble("turbidity", 2.5).toFloat(),
                        ozone = hdriObj.optDouble("ozone", 1.0).toFloat(),
                        exposure = hdriObj.optDouble("exposure", 1.0).toFloat(),
                        tonemap = ToneMapMode.fromName(hdriObj.optString("tonemap", "AGX"))
                    ).clamped()
                } ?: ProceduralHdriConfig()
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

        val hiddenLayers = mutableSetOf<String>()
        root.optJSONArray("hiddenLayers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val l = arr.optString(i)
                if (l.isNotEmpty()) hiddenLayers.add(l)
            }
        }
        val renderDisabledLayers = mutableSetOf<String>()
        root.optJSONArray("renderDisabledLayers")?.let { arr ->
            for (i in 0 until arr.length()) {
                val l = arr.optString(i)
                if (l.isNotEmpty()) renderDisabledLayers.add(l)
            }
        }
        val proportionalEdit = root.optJSONObject("proportionalEdit")?.let { peObj ->
            ProportionalEditConfig(
                enabled = peObj.optBoolean("enabled", false),
                radius = peObj.optDouble("radius", 0.35).toFloat().coerceIn(0.02f, 5f),
                falloff = ProportionalFalloff.fromString(peObj.optString("falloff", "SMOOTH")),
                connectedOnly = peObj.optBoolean("connectedOnly", false),
                mirrorX = peObj.optBoolean("mirrorX", false)
            )
        } ?: ProportionalEditConfig()
        val aspectRatioPreset = runCatching {
            AspectRatioPreset.valueOf(root.optString("aspectRatioPreset", AspectRatioPreset.RATIO_16_9.name))
        }.getOrDefault(AspectRatioPreset.RATIO_16_9)

        val turnaroundPlanes = mutableListOf<TurnaroundPlaneConfig>()
        val tpArr = root.optJSONArray("turnaroundPlanes")
        if (tpArr != null) {
            for (i in 0 until tpArr.length()) {
                val tpObj = tpArr.optJSONObject(i) ?: continue
                val slot = runCatching {
                    TurnaroundPlaneSlot.valueOf(tpObj.optString("slot", "FRONT"))
                }.getOrNull() ?: continue
                turnaroundPlanes += TurnaroundPlaneConfig(
                    slot = slot,
                    imagePath = optNullableString(tpObj, "imagePath"),
                    opacity = tpObj.optDouble("opacity", 0.55).toFloat().coerceIn(0.1f, 1.0f),
                    scale = tpObj.optDouble("scale", 2.4).toFloat().coerceIn(0.5f, 12.0f),
                    visible = tpObj.optBoolean("visible", true)
                )
            }
        }

        val onionSkin = root.optJSONObject("onionSkin")?.let { osObj ->
            OnionSkinConfig(
                enabled = osObj.optBoolean("enabled", false),
                prevFrames = osObj.optInt("prevFrames", 2).coerceIn(0, 6),
                nextFrames = osObj.optInt("nextFrames", 2).coerceIn(0, 6),
                opacity = osObj.optDouble("opacity", 0.30).toFloat().coerceIn(0.05f, 0.85f),
                frameStep = osObj.optInt("frameStep", 1).coerceIn(1, 12)
            )
        } ?: OnionSkinConfig()

        val vfxEmitters = mutableListOf<VfxEmitterConfig>()
        root.optJSONArray("vfxEmitters")?.let { emArr ->
            for (i in 0 until emArr.length()) {
                val emObj = emArr.optJSONObject(i) ?: continue
                vfxEmitters += VfxEmitterConfig(
                    id = emObj.optString("id").takeIf { it.isNotEmpty() } ?: java.util.UUID.randomUUID().toString(),
                    name = emObj.optString("name", "VFX Emitter"),
                    preset = VfxParticlePreset.fromString(emObj.optString("preset", "FIRE")),
                    position = jsonToVec3(emObj.optJSONArray("position"), Vec3.ZERO),
                    radius = emObj.optDouble("radius", 0.45).toFloat().coerceIn(0.05f, 20f),
                    count = emObj.optInt("count", 400).coerceIn(1, VfxEmitterConfig.MAX_PARTICLES),
                    scale = emObj.optDouble("scale", 1.0).toFloat().coerceIn(0.1f, 5f),
                    seed = emObj.optInt("seed", 42),
                    enabled = emObj.optBoolean("enabled", true)
                )
            }
        }

        val impactFrames = mutableListOf<com.example.engine.model.ImpactFrameEvent>()
        root.optJSONArray("impactFrames")?.let { ifArr ->
            for (i in 0 until ifArr.length()) {
                val obj = ifArr.optJSONObject(i) ?: continue
                impactFrames += com.example.engine.model.ImpactFrameEvent(
                    triggerFrame = obj.optInt("triggerFrame", 0),
                    dimFrames = obj.optInt("dimFrames", 1),
                    flashFrames = obj.optInt("flashFrames", 2),
                    hitScreenX = obj.optDouble("hitScreenX", 0.5).toFloat(),
                    hitScreenY = obj.optDouble("hitScreenY", 0.5).toFloat(),
                    radialLines = obj.optBoolean("radialLines", true),
                    safeMode = obj.optBoolean("safeMode", false)
                ).clamped()
            }
        }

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
            updatedAt = root.optLong("updatedAt", System.currentTimeMillis()),
            hiddenLayers = hiddenLayers,
            aspectRatioPreset = aspectRatioPreset,
            realismPass = root.optJSONObject("realismPass")?.let { rp ->
                com.example.engine.model.RealismPassConfig(
                    ssaoEnabled = rp.optBoolean("ssaoEnabled", false),
                    ssaoStrength = rp.optDouble("ssaoStrength", 0.45).toFloat(),
                    ssaoRadius = rp.optDouble("ssaoRadius", 0.6).toFloat(),
                    softShadows = rp.optBoolean("softShadows", true),
                    shadowSoftness = rp.optDouble("shadowSoftness", 1.2).toFloat(),
                    glassRefractionEnabled = rp.optBoolean("glassRefractionEnabled", true)
                ).clamped()
            } ?: com.example.engine.model.RealismPassConfig(),
            renderDisabledLayers = renderDisabledLayers,
            proportionalEdit = proportionalEdit,
            turnaroundPlanes = turnaroundPlanes,
            onionSkin = onionSkin,
            vfxEmitters = vfxEmitters,
            impactFrames = impactFrames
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
        if (node.layerName != "Default") put("layerName", node.layerName)
        if (node.sharedMeshId != null) put("sharedMeshId", node.sharedMeshId)
        put("castShadow", node.castShadow)
        put("lightMask", node.lightMask)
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
            if (node.material.heightMapPath != null) put("heightMapPath", node.material.heightMapPath)
            if (node.material.emissiveMaskPath != null) put("emissiveMaskPath", node.material.emissiveMaskPath)
            put("emissiveIntensity", safeDouble(node.material.emissiveIntensity, 0.0))
            put("flipbookRows", node.material.flipbookRows.coerceIn(1, 16))
            put("flipbookCols", node.material.flipbookCols.coerceIn(1, 16))
            put("flipbookFps", safeDouble(node.material.flipbookFps, 12.0))
            put("flipbookLoopMode", node.material.flipbookLoopMode.name)
            put("alphaCutoutEnabled", node.material.alphaCutoutEnabled)
            put("alphaCutoff", safeDouble(node.material.alphaCutoff, 0.5))
            put("doubleSided", node.material.doubleSided)
            put("normalStrength", safeDouble(node.material.normalStrength, 1.0))
            put("uvScale", safeDouble(node.material.uvScale, 1.0))
            put("subsurface", safeDouble(node.material.subsurface, 0.0))
            if (node.material.skinPreset != null) put("skinPreset", node.material.skinPreset)
            put("shaderStyle", node.material.shaderStyle)
            put("pixelBlend", node.material.pixelBlend)
            put("cullMode", node.material.cullMode.name)
            put("unlit", node.material.unlit)
            put("smoothnessAngle", safeDouble(node.material.smoothnessAngle, 50.0))
            put("wetness", safeDouble(node.material.wetness, 0.0))
            put("toonSteps", node.material.toonSteps.coerceIn(2, 4))
            put("toonOutlineWidth", safeDouble(node.material.toonOutlineWidth, 0.015))
            put("toonRimStrength", safeDouble(node.material.toonRimStrength, 0.4))
            put("smoothFaceNormals", node.material.smoothFaceNormals)
            put("proceduralPbrType", node.material.proceduralPbrType.name)
            put("proceduralPbrScale", safeDouble(node.material.proceduralPbrScale, 1.0))
            put("proceduralBumpStrength", safeDouble(node.material.proceduralBumpStrength, 0.45))
            put("proceduralWear", safeDouble(node.material.proceduralWear, 0.0))
            put("proceduralTintColor", node.material.proceduralTintColor)
            put("sssColor", node.material.sssColor)
            put("clearcoat", safeDouble(node.material.clearcoat, 0.0))
            put("clearcoatRoughness", safeDouble(node.material.clearcoatRoughness, 0.10))
            put("aoStrength", safeDouble(node.material.aoStrength, 0.35))
            put("ior", safeDouble(node.material.ior, 1.45))
            put("reflectionStrength", safeDouble(node.material.reflectionStrength, 0.0))
            put("refractionTintColor", node.material.refractionTintColor)
            put("rippleStrength", safeDouble(node.material.rippleStrength, 0.0))
            if (node.material.vaultMaterialId != null) put("vaultMaterialId", node.material.vaultMaterialId)
            put("proceduralSecondaryColor", node.material.proceduralSecondaryColor)
            put("proceduralPatternId", node.material.proceduralPatternId)
            put("proceduralWeaveFreq", safeDouble(node.material.proceduralWeaveFreq, 1.0))
            put("proceduralAnisotropy", safeDouble(node.material.proceduralAnisotropy, 0.0))
            val er = node.material.vfxErosion.clamped()
            if (er.enabled) {
                put("vfxErosion", JSONObject().apply {
                    put("enabled", er.enabled)
                    put("bands", er.bands)
                    put("erosion", safeDouble(er.erosion, 0.45))
                    put("scrollSpeed", safeDouble(er.scrollSpeed, 1.8))
                    put("edgeHardness", safeDouble(er.edgeHardness, 0.85))
                    put("coreColorHex", er.coreColorHex)
                    put("midColorHex", er.midColorHex)
                    put("deepColorHex", er.deepColorHex)
                    put("dissolveStart", safeDouble(er.dissolveStart, 0.65))
                    put("phaseStartFrame", er.phaseStartFrame)
                    put("phaseEndFrame", er.phaseEndFrame)
                })
            }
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
                        b.tailOffset?.let { put("tailOffset", vec3ToJson(it)) }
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
                put("lightMask", l.lightMask)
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
                if (cl.attachedCharacterNodeId != null) put("attachedCharacterNodeId", cl.attachedCharacterNodeId)
                put("materialPreset", cl.materialPreset.name)
                put("pinTopRatio", safeDouble(cl.pinTopRatio, 0.25))
                put("collisionThickness", safeDouble(cl.collisionThickness, 0.012))
                put("layerIndex", cl.layerIndex)
                put("selfCollision", cl.selfCollision)
                put("tearThreshold", safeDouble(cl.tearThreshold, 0.0))
                put("subSteps", cl.subSteps)
                put("vbdIterations", cl.vbdIterations)
                put("bakedStartFrame", cl.bakedStartFrame)
                put("bakedEndFrame", cl.bakedEndFrame)
                put("ccdFilterEnabled", cl.ccdFilterEnabled)
                put("andersonAccelEnabled", cl.andersonAccelEnabled)
                put("adaptiveItersEnabled", cl.adaptiveItersEnabled)
                put("minVbdIterations", cl.minVbdIterations)
                put("maxVbdIterations", cl.maxVbdIterations)
                put("v2ModePreset", cl.v2ModePreset.name)
                put("softBodyStiffness", safeDouble(cl.softBodyStiffness, 0.0))
                put("plasticity", safeDouble(cl.plasticity, 0.0))
                put("seamWarmupFrames", cl.seamWarmupFrames)
                if (cl.seamPairs.isNotEmpty()) {
                    put("seamPairs", JSONArray().apply { cl.seamPairs.forEach { put(it) } })
                }
            })
        }
        node.landscapeConfig?.let { lc ->
            put("landscapeConfig", JSONObject().apply {
                put("preset", lc.preset.name)
                put("noiseType", lc.noiseType.name)
                put("gridSize", lc.gridSize)
                put("size", safeDouble(lc.size, 24.0))
                put("heightScale", safeDouble(lc.heightScale, 6.0))
                put("seed", lc.seed)
                put("seaLevel", safeDouble(lc.seaLevel, 0.0))
                put("edgeFalloff", safeDouble(lc.edgeFalloff, 0.25))
                put("erosion", safeDouble(lc.erosion, 0.35))
                put("snowLine", safeDouble(lc.snowLine, 0.72))
                put("cliffSlope", safeDouble(lc.cliffSlope, 0.68))
                if (lc.heightmapPath != null) put("heightmapPath", lc.heightmapPath)
                put("valleySmooth", safeDouble(lc.valleySmooth, 0.0))
                put("pathWidth", safeDouble(lc.pathWidth, 3.0))
                put("pathDepth", safeDouble(lc.pathDepth, 0.0))
                put("pathSeed", lc.pathSeed)
            })
        }
        node.cloudConfig?.let { cc ->
            put("cloudConfig", JSONObject().apply {
                put("puffs", cc.puffs)
                put("scale", safeDouble(cc.scale, 4.0))
                put("roughness", safeDouble(cc.roughness, 0.45))
                put("storminess", safeDouble(cc.storminess, 0.4))
                put("seed", cc.seed)
            })
        }
        node.lightBeam?.let { lb ->
            put("lightBeam", JSONObject().apply {
                put("length", safeDouble(lb.length, 12.0))
                put("radius", safeDouble(lb.radius, 2.5))
                put("color", lb.color)
                put("intensity", safeDouble(lb.intensity, 0.55))
                put("softness", safeDouble(lb.softness, 1.6))
            })
        }
        node.ambientParticles?.let { ap ->
            put("ambientParticles", JSONObject().apply {
                put("preset", ap.preset.name)
                put("count", ap.count)
                put("area", safeDouble(ap.area, 12.0))
                put("speed", safeDouble(ap.speed, 1.0))
                put("seed", ap.seed)
                put("color", ap.color)
            })
        }
        if (node.proceduralMotion.isAnyEnabled) {
            val pm = node.proceduralMotion
            put("proceduralMotion", JSONObject().apply {
                put("swayEnabled", pm.swayEnabled)
                put("swayAxis", pm.swayAxis)
                put("swayAmplitudeDeg", safeDouble(pm.swayAmplitudeDeg, 6.0))
                put("swaySpeed", safeDouble(pm.swaySpeed, 1.5))
                put("swayPhase", safeDouble(pm.swayPhase, 0.0))
                put("spinEnabled", pm.spinEnabled)
                put("spinAxis", pm.spinAxis)
                put("spinDegPerSec", safeDouble(pm.spinDegPerSec, 45.0))
                put("flickerEnabled", pm.flickerEnabled)
                put("flickerMinIntensity", safeDouble(pm.flickerMinIntensity, 0.6))
                put("flickerMaxIntensity", safeDouble(pm.flickerMaxIntensity, 1.2))
                put("flickerSpeed", safeDouble(pm.flickerSpeed, 6.0))
                put("flickerSeed", pm.flickerSeed)
            })
        }
        if (node.cullDistance > 0f) {
            put("cullDistance", safeDouble(node.cullDistance, 0.0))
        }
        if (node.lodDistance > 0f) {
            put("lodDistance", safeDouble(node.lodDistance, 0.0))
        }
        if (node.attachedToNodeId != null) put("attachedToNodeId", node.attachedToNodeId)
        if (node.attachedBoneName != null) put("attachedBoneName", node.attachedBoneName)
        if (node.socketOffsetPos != Vec3.ZERO) put("socketOffsetPos", vec3ToJson(node.socketOffsetPos))
        if (node.socketOffsetRot != Vec3.ZERO) put("socketOffsetRot", vec3ToJson(node.socketOffsetRot))
        if (!node.useDualQuaternionSkinning) put("useDualQuaternionSkinning", false)
        if (node.isWaterSurface) {
            put("isWaterSurface", true)
            put("waterWaveSpeed", safeDouble(node.waterWaveSpeed, 1.0))
            put("waterWaveHeight", safeDouble(node.waterWaveHeight, 0.08))
            put("waterDeepColor", node.waterDeepColor)
            put("waterShallowColor", node.waterShallowColor)
        }
        node.locomotionConfig?.let { lc ->
            put("locomotionConfig", JSONObject().apply {
                put("style", lc.style.name)
                put("speed", safeDouble(lc.speed, 1.0))
                put("blendFrames", lc.blendFrames.coerceIn(0, 30))
                put("startFrame", lc.startFrame)
                if (lc.previousStyle != null) put("previousStyle", lc.previousStyle.name)
                put("enabled", lc.enabled)
            })
        }
        if (node.springBones.isNotEmpty()) {
            put("springBones", JSONArray().apply {
                node.springBones.forEach { sb ->
                    put(JSONObject().apply {
                        put("boneName", sb.boneName)
                        put("stiffness", safeDouble(sb.stiffness, 0.45))
                        put("damping", safeDouble(sb.damping, 0.25))
                        put("gravity", safeDouble(sb.gravity, 0.3))
                    })
                }
            })
        }
        node.facialExpression?.let { fe ->
            put("facialExpression", JSONObject().apply {
                put("preset", fe.preset.name)
                put("weight", safeDouble(fe.weight, 1.0))
                put("autoBlink", fe.autoBlink)
            })
        }
        put("bodyColliderPadding", safeDouble(node.bodyColliderPadding, 0.015))
        if (node.bodyColliders.isNotEmpty()) {
            put("bodyColliders", JSONArray().apply {
                node.bodyColliders.forEach { cap ->
                    put(JSONObject().apply {
                        put("boneId", cap.boneId)
                        put("localStart", vec3ToJson(cap.localStart))
                        put("localEnd", vec3ToJson(cap.localEnd))
                        put("radius", safeDouble(cap.radius, 0.08))
                        put("padding", safeDouble(cap.padding, 0.015))
                    })
                }
            })
        }
        if (node.physicsChains.isNotEmpty()) {
            put("physicsChains", JSONArray().apply {
                node.physicsChains.forEach { ch ->
                    put(JSONObject().apply {
                        put("chainName", ch.chainName)
                        put("parentBoneId", ch.parentBoneId)
                        put("boneIds", JSONArray().apply { ch.boneIds.forEach { put(it) } })
                        put("swingLimitDeg", safeDouble(ch.swingLimitDeg, 45.0))
                        put("twistLimitDeg", safeDouble(ch.twistLimitDeg, 25.0))
                        put("rootMass", safeDouble(ch.rootMass, 3.0))
                        put("tipMass", safeDouble(ch.tipMass, 1.0))
                        put("damping", safeDouble(ch.damping, 0.35))
                        put("returnStrength", safeDouble(ch.returnStrength, 0.45))
                        put("gravityScale", safeDouble(ch.gravityScale, 1.0))
                        put("enabled", ch.enabled)
                    })
                }
            })
        }
        node.rigLandmarks?.let { lm ->
            put("rigLandmarks", JSONObject().apply {
                put("chin", vec3ToJson(lm.chin))
                put("neck", vec3ToJson(lm.neck))
                put("shoulder", vec3ToJson(lm.shoulder))
                put("wrist", vec3ToJson(lm.wrist))
                put("hip", vec3ToJson(lm.hip))
                put("ankle", vec3ToJson(lm.ankle))
                put("mirror", lm.mirror)
                put("active", lm.active)
            })
        }
        if (node.facialRig.enabled || node.facialRig.blinkValue > 0f) {
            put("facialRig", JSONObject().apply {
                put("enabled", node.facialRig.enabled)
                put("blinkValue", safeDouble(node.facialRig.blinkValue, 0.0))
            })
        }
        if (node.referenceEditMode) put("referenceEditMode", true)
        if (node.threeBoneIkInfluence != 0.75f) {
            put("threeBoneIkInfluence", safeDouble(node.threeBoneIkInfluence, 0.75))
        }
        if (node.handFingerCount > 0) put("handFingerCount", node.handFingerCount)
        if (node.thumbAngleDeg != 35f) put("thumbAngleDeg", safeDouble(node.thumbAngleDeg, 35.0))
        if (node.poseOffsets.isNotEmpty()) {
            put("poseOffsets", JSONObject().apply {
                node.poseOffsets.forEach { (k, v) -> put(k, vec3ToJson(v)) }
            })
        }
        if (node.weightHeatmapEnabled) put("weightHeatmapEnabled", true)
        if (node.weightHeatmapBoneId != null) put("weightHeatmapBoneId", node.weightHeatmapBoneId)
        if (!node.renderEnabled) put("renderEnabled", false)
        if (node.paintedTexturePath != null) put("paintedTexturePath", node.paintedTexturePath)
        if (node.bakedNormalMapPath != null) put("bakedNormalMapPath", node.bakedNormalMapPath)
        if (node.bakedAoMapPath != null) put("bakedAoMapPath", node.bakedAoMapPath)
        if (node.bakedAlbedoMapPath != null) put("bakedAlbedoMapPath", node.bakedAlbedoMapPath)
        node.uvPackStats?.let { uvs ->
            put("uvPackStats", JSONObject().apply {
                put("coveragePercent", safeDouble(uvs.coveragePercent, 0.0))
                put("chartCount", uvs.chartCount)
                put("resolution", uvs.resolution)
                put("paddingPx", uvs.paddingPx)
                put("preRotateDeg", uvs.preRotateDeg)
                put("elapsedMs", safeDouble(uvs.elapsedMs, 0.0))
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
                heightMapPath = optNullableString(matObj, "heightMapPath"),
                emissiveMaskPath = optNullableString(matObj, "emissiveMaskPath"),
                emissiveIntensity = matObj.optDouble("emissiveIntensity", 0.0).toFloat().coerceIn(0f, 5f),
                flipbookRows = matObj.optInt("flipbookRows", 1).coerceIn(1, 16),
                flipbookCols = matObj.optInt("flipbookCols", 1).coerceIn(1, 16),
                flipbookFps = matObj.optDouble("flipbookFps", 12.0).toFloat().coerceIn(0.25f, 60f),
                flipbookLoopMode = FlipbookLoopMode.fromString(matObj.optString("flipbookLoopMode", "LOOP")),
                alphaCutoutEnabled = matObj.optBoolean("alphaCutoutEnabled", false),
                alphaCutoff = matObj.optDouble("alphaCutoff", 0.5).toFloat().coerceIn(0.05f, 0.95f),
                doubleSided = matObj.optBoolean("doubleSided", false),
                normalStrength = matObj.optDouble("normalStrength", 1.0).toFloat(),
                uvScale = matObj.optDouble("uvScale", 1.0).toFloat(),
                subsurface = matObj.optDouble("subsurface", 0.0).toFloat(),
                skinPreset = optNullableString(matObj, "skinPreset"),
                shaderStyle = matObj.optString("shaderStyle", "PBR"),
                pixelBlend = matObj.optBoolean("pixelBlend", true),
                cullMode = runCatching { CullMode.valueOf(matObj.optString("cullMode", "AUTO")) }.getOrDefault(CullMode.AUTO),
                unlit = matObj.optBoolean("unlit", false),
                smoothnessAngle = matObj.optDouble("smoothnessAngle", 50.0).toFloat(),
                wetness = matObj.optDouble("wetness", 0.0).toFloat().coerceIn(0f, 1f),
                toonSteps = matObj.optInt("toonSteps", 3).coerceIn(2, 4),
                toonOutlineWidth = matObj.optDouble("toonOutlineWidth", 0.015).toFloat().coerceIn(0f, 0.08f),
                toonRimStrength = matObj.optDouble("toonRimStrength", 0.4).toFloat().coerceIn(0f, 1.5f),
                smoothFaceNormals = matObj.optBoolean("smoothFaceNormals", false),
                proceduralPbrType = ProceduralPbrType.fromName(matObj.optString("proceduralPbrType", "NONE")),
                proceduralPbrScale = matObj.optDouble("proceduralPbrScale", 1.0).toFloat().coerceIn(0.1f, 20f),
                proceduralBumpStrength = matObj.optDouble("proceduralBumpStrength", 0.45).toFloat().coerceIn(0f, 1.5f),
                proceduralWear = matObj.optDouble("proceduralWear", 0.0).toFloat().coerceIn(0f, 1f),
                proceduralTintColor = matObj.optLong("proceduralTintColor", 0xFFFFFFFFL),
                sssColor = matObj.optLong("sssColor", 0xFFFF6B4AL),
                clearcoat = matObj.optDouble("clearcoat", 0.0).toFloat().coerceIn(0f, 1f),
                clearcoatRoughness = matObj.optDouble("clearcoatRoughness", 0.10).toFloat().coerceIn(0.03f, 0.85f),
                aoStrength = matObj.optDouble("aoStrength", 0.35).toFloat().coerceIn(0f, 1f),
                ior = matObj.optDouble("ior", 1.45).toFloat().coerceIn(1.0f, 2.5f),
                reflectionStrength = matObj.optDouble("reflectionStrength", 0.0).toFloat().coerceIn(0f, 1f),
                refractionTintColor = matObj.optLong("refractionTintColor", 0xFFBAE6FD),
                rippleStrength = matObj.optDouble("rippleStrength", 0.0).toFloat().coerceIn(0f, 1f),
                vaultMaterialId = optNullableString(matObj, "vaultMaterialId"),
                proceduralSecondaryColor = matObj.optLong("proceduralSecondaryColor", 0xFF888888L),
                proceduralPatternId = matObj.optInt("proceduralPatternId", 0).coerceIn(0, 21),
                proceduralWeaveFreq = matObj.optDouble("proceduralWeaveFreq", 1.0).toFloat().coerceIn(0.25f, 8f),
                proceduralAnisotropy = matObj.optDouble("proceduralAnisotropy", 0.0).toFloat().coerceIn(0f, 1f),
                vfxErosion = matObj.optJSONObject("vfxErosion")?.let { er ->
                    com.example.engine.model.VfxErosionConfig(
                        enabled = er.optBoolean("enabled", false),
                        bands = er.optInt("bands", 3),
                        erosion = er.optDouble("erosion", 0.45).toFloat(),
                        scrollSpeed = er.optDouble("scrollSpeed", 1.8).toFloat(),
                        edgeHardness = er.optDouble("edgeHardness", 0.85).toFloat(),
                        coreColorHex = er.optLong("coreColorHex", 0xFFFFFFFFL),
                        midColorHex = er.optLong("midColorHex", 0xFF38BDF8L),
                        deepColorHex = er.optLong("deepColorHex", 0xFF0C4A6EL),
                        dissolveStart = er.optDouble("dissolveStart", 0.65).toFloat(),
                        phaseStartFrame = er.optInt("phaseStartFrame", 0),
                        phaseEndFrame = er.optInt("phaseEndFrame", 60)
                    ).clamped()
                } ?: com.example.engine.model.VfxErosionConfig()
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
                    poseRotation = jsonToVec3(bo.optJSONArray("poseRotation"), Vec3.ZERO),
                    tailOffset = bo.optJSONArray("tailOffset")?.let { jsonToVec3(it, Vec3.ZERO) }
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
                spotOuterDeg = lightObj.optDouble("spotOuterDeg", 38.0).toFloat(),
                lightMask = lightObj.optInt("lightMask", LightMasks.ALL)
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
                rows = clothObj.optInt("rows", 10),
                attachedCharacterNodeId = optNullableString(clothObj, "attachedCharacterNodeId"),
                materialPreset = ClothMaterialPreset.fromString(clothObj.optString("materialPreset", "COTTON")),
                pinTopRatio = clothObj.optDouble("pinTopRatio", 0.25).toFloat().coerceIn(0f, 0.85f),
                collisionThickness = clothObj.optDouble("collisionThickness", 0.012).toFloat().coerceIn(0.004f, 0.06f),
                layerIndex = clothObj.optInt("layerIndex", 0).coerceIn(0, 2),
                selfCollision = clothObj.optBoolean("selfCollision", true),
                tearThreshold = clothObj.optDouble("tearThreshold", 0.0).toFloat().coerceIn(0f, 4.0f),
                subSteps = clothObj.optInt("subSteps", 3).coerceIn(1, 6),
                vbdIterations = clothObj.optInt("vbdIterations", 4).coerceIn(1, 8),
                bakedStartFrame = clothObj.optInt("bakedStartFrame", -1),
                bakedEndFrame = clothObj.optInt("bakedEndFrame", -1),
                ccdFilterEnabled = clothObj.optBoolean("ccdFilterEnabled", true),
                andersonAccelEnabled = clothObj.optBoolean("andersonAccelEnabled", true),
                adaptiveItersEnabled = clothObj.optBoolean("adaptiveItersEnabled", true),
                minVbdIterations = clothObj.optInt("minVbdIterations", 5).coerceIn(2, 20),
                maxVbdIterations = clothObj.optInt("maxVbdIterations", 20).coerceIn(5, 24),
                v2ModePreset = com.example.engine.physics.ClothV2ModePreset.fromString(
                    clothObj.optString("v2ModePreset", "CLOTH")
                ),
                softBodyStiffness = clothObj.optDouble("softBodyStiffness", 0.0).toFloat().coerceIn(0f, 1f),
                plasticity = clothObj.optDouble("plasticity", 0.0).toFloat().coerceIn(0f, 1f),
                seamWarmupFrames = clothObj.optInt("seamWarmupFrames", 18).coerceIn(1, 120),
                seamPairs = buildList {
                    val arr = clothObj.optJSONArray("seamPairs")
                    if (arr != null) {
                        for (idx in 0 until arr.length()) {
                            add(arr.optInt(idx, 0))
                        }
                    }
                }
            )
        } else null

        val landObj = o.optJSONObject("landscapeConfig")
        val landscapeConfig = if (landObj != null) {
            LandscapeConfig(
                preset = runCatching { LandscapePreset.valueOf(landObj.optString("preset", "ALPINE")) }.getOrDefault(LandscapePreset.ALPINE),
                noiseType = runCatching { LandscapeNoiseType.valueOf(landObj.optString("noiseType", "RIDGED")) }.getOrDefault(LandscapeNoiseType.RIDGED),
                gridSize = landObj.optInt("gridSize", 40).coerceIn(16, 64),
                size = landObj.optDouble("size", 24.0).toFloat().coerceIn(6f, 80f),
                heightScale = landObj.optDouble("heightScale", 6.0).toFloat().coerceIn(0.5f, 30f),
                seed = landObj.optInt("seed", 42),
                seaLevel = landObj.optDouble("seaLevel", 0.0).toFloat(),
                edgeFalloff = landObj.optDouble("edgeFalloff", 0.25).toFloat().coerceIn(0f, 1f),
                erosion = landObj.optDouble("erosion", 0.35).toFloat().coerceIn(0f, 1f),
                snowLine = landObj.optDouble("snowLine", 0.72).toFloat().coerceIn(0.2f, 0.98f),
                cliffSlope = landObj.optDouble("cliffSlope", 0.68).toFloat().coerceIn(0.25f, 0.96f),
                heightmapPath = optNullableString(landObj, "heightmapPath"),
                valleySmooth = landObj.optDouble("valleySmooth", 0.0).toFloat().coerceIn(0f, 1f),
                pathWidth = landObj.optDouble("pathWidth", 3.0).toFloat().coerceIn(0.4f, 20f),
                pathDepth = landObj.optDouble("pathDepth", 0.0).toFloat().coerceIn(0f, 12f),
                pathSeed = landObj.optInt("pathSeed", 7)
            )
        } else null

        val cloudObj = o.optJSONObject("cloudConfig")
        val cloudConfig = if (cloudObj != null) {
            CloudClusterConfig(
                puffs = cloudObj.optInt("puffs", 10).coerceIn(5, 18),
                scale = cloudObj.optDouble("scale", 4.0).toFloat().coerceIn(1f, 20f),
                roughness = cloudObj.optDouble("roughness", 0.45).toFloat().coerceIn(0f, 1f),
                storminess = cloudObj.optDouble("storminess", 0.4).toFloat().coerceIn(0f, 1f),
                seed = cloudObj.optInt("seed", 7)
            )
        } else null

        val beamObj = o.optJSONObject("lightBeam")
        val lightBeam = if (beamObj != null) {
            LightBeamData(
                length = beamObj.optDouble("length", 12.0).toFloat().coerceIn(1f, 60f),
                radius = beamObj.optDouble("radius", 2.5).toFloat().coerceIn(0.3f, 20f),
                color = beamObj.optLong("color", 0xFFFFE8B0),
                intensity = beamObj.optDouble("intensity", 0.55).toFloat().coerceIn(0f, 2.5f),
                softness = beamObj.optDouble("softness", 1.6).toFloat().coerceIn(0.35f, 5f)
            )
        } else null

        val partObj = o.optJSONObject("ambientParticles")
        val ambientParticles = if (partObj != null) {
            val preset = runCatching {
                AmbientParticlePreset.valueOf(partObj.optString("preset", "DUST"))
            }.getOrDefault(AmbientParticlePreset.DUST)
            AmbientParticleData(
                preset = preset,
                count = partObj.optInt("count", 80).coerceIn(1, 250),
                area = partObj.optDouble("area", 12.0).toFloat().coerceIn(2f, 60f),
                speed = partObj.optDouble("speed", 1.0).toFloat().coerceIn(0.05f, 5f),
                seed = partObj.optInt("seed", 11),
                color = partObj.optLong("color", preset.defaultColorHex)
            )
        } else null

        val pmObj = o.optJSONObject("proceduralMotion")
        val proceduralMotion = if (pmObj != null) {
            ProceduralMotionConfig(
                swayEnabled = pmObj.optBoolean("swayEnabled", false),
                swayAxis = pmObj.optString("swayAxis", "Z"),
                swayAmplitudeDeg = pmObj.optDouble("swayAmplitudeDeg", 6.0).toFloat(),
                swaySpeed = pmObj.optDouble("swaySpeed", 1.5).toFloat(),
                swayPhase = pmObj.optDouble("swayPhase", 0.0).toFloat(),
                spinEnabled = pmObj.optBoolean("spinEnabled", false),
                spinAxis = pmObj.optString("spinAxis", "Y"),
                spinDegPerSec = pmObj.optDouble("spinDegPerSec", 45.0).toFloat(),
                flickerEnabled = pmObj.optBoolean("flickerEnabled", false),
                flickerMinIntensity = pmObj.optDouble("flickerMinIntensity", 0.6).toFloat(),
                flickerMaxIntensity = pmObj.optDouble("flickerMaxIntensity", 1.2).toFloat(),
                flickerSpeed = pmObj.optDouble("flickerSpeed", 6.0).toFloat(),
                flickerSeed = pmObj.optInt("flickerSeed", 3)
            )
        } else ProceduralMotionConfig()

        val locoObj = o.optJSONObject("locomotionConfig")
        val locomotionConfig = if (locoObj != null) {
            LocomotionConfig(
                style = LocomotionStyle.fromString(locoObj.optString("style", "NORMAL")),
                speed = locoObj.optDouble("speed", 1.0).toFloat().coerceIn(0.25f, 2.5f),
                blendFrames = locoObj.optInt("blendFrames", 10).coerceIn(0, 30),
                startFrame = locoObj.optInt("startFrame", 0).coerceAtLeast(0),
                previousStyle = optNullableString(locoObj, "previousStyle")?.let { LocomotionStyle.fromString(it) },
                enabled = locoObj.optBoolean("enabled", true)
            )
        } else null

        val springBones = mutableListOf<SpringBoneConfig>()
        o.optJSONArray("springBones")?.let { sbArr ->
            for (i in 0 until sbArr.length()) {
                val sbObj = sbArr.optJSONObject(i) ?: continue
                val bName = sbObj.optString("boneName", "").trim()
                if (bName.isNotEmpty()) {
                    springBones += SpringBoneConfig(
                        boneName = bName,
                        stiffness = sbObj.optDouble("stiffness", 0.45).toFloat().coerceIn(0.05f, 1.0f),
                        damping = sbObj.optDouble("damping", 0.25).toFloat().coerceIn(0.05f, 1.0f),
                        gravity = sbObj.optDouble("gravity", 0.3).toFloat().coerceIn(0f, 1.5f)
                    )
                }
            }
        }
        val feObj = o.optJSONObject("facialExpression")
        val facialExpression = if (feObj != null) {
            FacialExpressionConfig(
                preset = FacialExpressionPreset.fromString(feObj.optString("preset", "NEUTRAL")),
                weight = feObj.optDouble("weight", 1.0).toFloat().coerceIn(0f, 1f),
                autoBlink = feObj.optBoolean("autoBlink", true)
            )
        } else null

        val bodyColliders = mutableListOf<BodyColliderCapsule>()
        o.optJSONArray("bodyColliders")?.let { capArr ->
            for (i in 0 until capArr.length()) {
                val cObj = capArr.optJSONObject(i) ?: continue
                val bId = cObj.optString("boneId", "").trim()
                if (bId.isNotEmpty()) {
                    bodyColliders += BodyColliderCapsule(
                        boneId = bId,
                        localStart = jsonToVec3(cObj.optJSONArray("localStart"), Vec3.ZERO),
                        localEnd = jsonToVec3(cObj.optJSONArray("localEnd"), Vec3(0f, 0.3f, 0f)),
                        radius = cObj.optDouble("radius", 0.08).toFloat().coerceIn(0.015f, 1.5f),
                        padding = cObj.optDouble("padding", 0.015).toFloat().coerceIn(0.002f, 0.1f)
                    )
                }
            }
        }
        val bodyColliderPadding = o.optDouble("bodyColliderPadding", 0.015).toFloat().coerceIn(0.005f, 0.05f)

        val physicsChains = mutableListOf<PhysicsBoneChainConfig>()
        o.optJSONArray("physicsChains")?.let { pcArr ->
            for (i in 0 until pcArr.length()) {
                val chObj = pcArr.optJSONObject(i) ?: continue
                val cName = chObj.optString("chainName", "").trim()
                val pBone = chObj.optString("parentBoneId", "").trim()
                if (cName.isNotEmpty() && pBone.isNotEmpty()) {
                    val bIds = mutableListOf<String>()
                    chObj.optJSONArray("boneIds")?.let { arr ->
                        for (k in 0 until arr.length()) {
                            val id = arr.optString(k, "").trim()
                            if (id.isNotEmpty()) bIds += id
                        }
                    }
                    physicsChains += PhysicsBoneChainConfig(
                        chainName = cName,
                        parentBoneId = pBone,
                        boneIds = bIds,
                        swingLimitDeg = chObj.optDouble("swingLimitDeg", 45.0).toFloat().coerceIn(5f, 120f),
                        twistLimitDeg = chObj.optDouble("twistLimitDeg", 25.0).toFloat().coerceIn(0f, 90f),
                        rootMass = chObj.optDouble("rootMass", 3.0).toFloat().coerceIn(0.2f, 20f),
                        tipMass = chObj.optDouble("tipMass", 1.0).toFloat().coerceIn(0.1f, 20f),
                        damping = chObj.optDouble("damping", 0.35).toFloat().coerceIn(0.02f, 0.95f),
                        returnStrength = chObj.optDouble("returnStrength", 0.45).toFloat().coerceIn(0f, 1f),
                        gravityScale = chObj.optDouble("gravityScale", 1.0).toFloat().coerceIn(0f, 3f),
                        enabled = chObj.optBoolean("enabled", true)
                    )
                }
            }
        }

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
            sourceFormat = optNullableString(o, "sourceFormat"),
            layerName = o.optString("layerName", "Default").ifBlank { "Default" },
            sharedMeshId = optNullableString(o, "sharedMeshId"),
            castShadow = o.optBoolean("castShadow", true),
            lightMask = o.optInt("lightMask", LightMasks.ALL),
            landscapeConfig = landscapeConfig,
            cloudConfig = cloudConfig,
            lightBeam = lightBeam,
            ambientParticles = ambientParticles,
            proceduralMotion = proceduralMotion,
            cullDistance = o.optDouble("cullDistance", 0.0).toFloat().coerceAtLeast(0f),
            lodDistance = o.optDouble("lodDistance", 0.0).toFloat().coerceAtLeast(0f),
            attachedToNodeId = optNullableString(o, "attachedToNodeId"),
            attachedBoneName = optNullableString(o, "attachedBoneName"),
            socketOffsetPos = jsonToVec3(o.optJSONArray("socketOffsetPos"), Vec3.ZERO),
            socketOffsetRot = jsonToVec3(o.optJSONArray("socketOffsetRot"), Vec3.ZERO),
            useDualQuaternionSkinning = o.optBoolean("useDualQuaternionSkinning", true),
            isWaterSurface = o.optBoolean("isWaterSurface", false),
            waterWaveSpeed = o.optDouble("waterWaveSpeed", 1.0).toFloat().coerceIn(0f, 6f),
            waterWaveHeight = o.optDouble("waterWaveHeight", 0.08).toFloat().coerceIn(0f, 0.5f),
            waterDeepColor = o.optInt("waterDeepColor", 0xFF0E4D64.toInt()),
            waterShallowColor = o.optInt("waterShallowColor", 0xFF2FA4B8.toInt()),
            locomotionConfig = locomotionConfig,
            springBones = springBones,
            facialExpression = facialExpression,
            bodyColliders = bodyColliders,
            bodyColliderPadding = bodyColliderPadding,
            physicsChains = physicsChains,
            rigLandmarks = o.optJSONObject("rigLandmarks")?.let { lmObj ->
                RigLandmarkSet(
                    chin = jsonToVec3(lmObj.optJSONArray("chin"), Vec3(0f, 1.50f, 0f)),
                    neck = jsonToVec3(lmObj.optJSONArray("neck"), Vec3(0f, 1.42f, 0f)),
                    shoulder = jsonToVec3(lmObj.optJSONArray("shoulder"), Vec3(-0.22f, 1.38f, 0f)),
                    wrist = jsonToVec3(lmObj.optJSONArray("wrist"), Vec3(-0.62f, 0.96f, 0f)),
                    hip = jsonToVec3(lmObj.optJSONArray("hip"), Vec3(0f, 0.90f, 0f)),
                    ankle = jsonToVec3(lmObj.optJSONArray("ankle"), Vec3(-0.14f, 0.10f, 0f)),
                    mirror = lmObj.optBoolean("mirror", true),
                    active = lmObj.optBoolean("active", false)
                )
            },
            facialRig = o.optJSONObject("facialRig")?.let { frObj ->
                FacialRigState(
                    enabled = frObj.optBoolean("enabled", false),
                    blinkValue = frObj.optDouble("blinkValue", 0.0).toFloat().coerceIn(0f, 1f)
                )
            } ?: FacialRigState(),
            referenceEditMode = o.optBoolean("referenceEditMode", false),
            threeBoneIkInfluence = o.optDouble("threeBoneIkInfluence", 0.75).toFloat().coerceIn(0f, 1f),
            handFingerCount = o.optInt("handFingerCount", 0).coerceIn(0, 5),
            thumbAngleDeg = o.optDouble("thumbAngleDeg", 35.0).toFloat().coerceIn(-75f, 75f),
            poseOffsets = o.optJSONObject("poseOffsets")?.let { poObj ->
                val map = LinkedHashMap<String, Vec3>()
                val keys = poObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    map[k] = jsonToVec3(poObj.optJSONArray(k), Vec3.ZERO)
                }
                map
            } ?: emptyMap(),
            weightHeatmapEnabled = o.optBoolean("weightHeatmapEnabled", false),
            weightHeatmapBoneId = optNullableString(o, "weightHeatmapBoneId"),
            renderEnabled = o.optBoolean("renderEnabled", true),
            paintedTexturePath = optNullableString(o, "paintedTexturePath"),
            bakedNormalMapPath = optNullableString(o, "bakedNormalMapPath"),
            bakedAoMapPath = optNullableString(o, "bakedAoMapPath"),
            bakedAlbedoMapPath = optNullableString(o, "bakedAlbedoMapPath"),
            uvPackStats = o.optJSONObject("uvPackStats")?.let { uObj ->
                UvPackStats(
                    coveragePercent = uObj.optDouble("coveragePercent", 0.0).toFloat(),
                    chartCount = uObj.optInt("chartCount", 0),
                    resolution = uObj.optInt("resolution", 1024),
                    paddingPx = uObj.optInt("paddingPx", 8),
                    preRotateDeg = uObj.optInt("preRotateDeg", 90),
                    elapsedMs = uObj.optDouble("elapsedMs", 0.0).toFloat()
                )
            }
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
