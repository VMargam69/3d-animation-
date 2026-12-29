package com.example.engine.gl

import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.CinematicCameraEngine
import com.example.engine.animation.EvaluatedNodeState
import com.example.engine.animation.EvaluatedScene
import com.example.engine.animation.GuidedRigAndWeightPaintEngine
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.AmbientParticleSystem
import com.example.engine.model.BackdropPreset
import com.example.engine.model.CameraPipCorner
import com.example.engine.model.CameraPreset
import com.example.engine.model.CharacterCategory
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.CullMode
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.IkLimb
import com.example.engine.model.ImpactFrameEvent
import com.example.engine.model.LightMasks
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.Math3D
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.MeshData
import com.example.engine.model.NativeMathBridge
import com.example.engine.model.NativeTurboBatchBridge
import com.example.engine.model.NodeType
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProceduralLandscapeEngine
import com.example.engine.model.RealismPassConfig
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.TimelineState
import com.example.engine.model.ToneMapMode
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformTool
import com.example.engine.model.TurnaroundPlaneConfig
import com.example.engine.model.TurnaroundPlaneSlot
import com.example.engine.model.Vec3
import com.example.engine.model.ViewportCameraState
import com.example.engine.physics.CharacterBodyColliderBuilder
import com.example.engine.vfx.NativeVfxBridge
import com.example.engine.physics.CharacterClothVbdEngine
import com.example.engine.physics.ClothPhysicsSolver
import com.example.engine.physics.ClothSimConfig
import com.example.engine.physics.WorldBodyCapsule
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class RenderConfig(
    val scene: SceneDocument = SceneDocument(),
    val selectedNodeId: String? = null,
    val selectedBoneId: String? = null,
    val editorMode: EditorMode = EditorMode.OBJECT,
    val editSubMode: EditSubMode = EditSubMode.FACE,
    val selectedElementIndex: Int = 0,
    val shadingMode: ShadingMode = ShadingMode.MATERIAL,
    val transformTool: TransformTool = TransformTool.MOVE,
    val transformAxis: TransformAxis = TransformAxis.ALL,
    val showGrid: Boolean = true,
    val showSkeleton: Boolean = true,
    val showGizmo: Boolean = true,
    val ikEnabled: Boolean = true,
    val selectedIkLimb: IkLimb? = null,
    val showOnionSkin: Boolean = false,
    val showBodyColliders: Boolean = false,
    val colorCodedPins: Boolean = false,
    val weightPaintEnabled: Boolean = false,
    val texturePaintEnabled: Boolean = false,
    val sculptModeEnabled: Boolean = false,
    val cameraPipEnabled: Boolean = false,
    val cameraPipCorner: CameraPipCorner = CameraPipCorner.TOP_RIGHT,
    val proportionalEdit: com.example.engine.model.ProportionalEditConfig = com.example.engine.model.ProportionalEditConfig(),
    val onFpsSample: ((Int) -> Unit)? = null,
    val onGizmoLabelsUpdated: ((GizmoScreenLabels) -> Unit)? = null,
    val liveFrameProvider: (() -> Float)? = null
)

internal class GpuMeshHandle(
    val version: Long,
    val vertexCount: Int,
    var indexCount: Int,
    val vaoId: Int,
    val vboIds: IntArray, // 0=pos,1=norm,2=uv,3=jIdx,4=jWgt,5=col,6=smoothNorm,7=ibo
    var lastUsedFrame: Long
) {
    fun release() {
        GLES30.glDeleteBuffers(vboIds.size, vboIds, 0)
        GLES30.glDeleteVertexArrays(1, intArrayOf(vaoId), 0)
    }
}

internal class MeshDrawEntry(
    var node: SceneNode,
    var state: EvaluatedNodeState,
    var mesh: MeshData,
    var distSq: Float,
    var lodState: Byte = com.example.engine.model.NativeTurboV2Bridge.LOD_FULL
) {
    fun reset(node: SceneNode, state: EvaluatedNodeState, mesh: MeshData, distSq: Float) {
        this.node = node
        this.state = state
        this.mesh = mesh
        this.distSq = distSq
        this.lodState = com.example.engine.model.NativeTurboV2Bridge.LOD_FULL
    }
}

/**
 * Cached uniform locations for the hardware-instanced PBR/Toon/Solid shader program
 * (INSTANCED_MESH_VERTEX_SHADER + MESH_FRAGMENT_SHADER).
 */
private class InstancedMeshUniforms(program: Int) {
    val uView = GLES30.glGetUniformLocation(program, "uView")
    val uProjection = GLES30.glGetUniformLocation(program, "uProjection")
    val uLightSpaceMatrix = GLES30.glGetUniformLocation(program, "uLightSpaceMatrix")
    val uCameraPos = GLES30.glGetUniformLocation(program, "uCameraPos")
    val uBaseColor = GLES30.glGetUniformLocation(program, "uBaseColor")
    val uRoughness = GLES30.glGetUniformLocation(program, "uRoughness")
    val uMetallic = GLES30.glGetUniformLocation(program, "uMetallic")
    val uOpacity = GLES30.glGetUniformLocation(program, "uOpacity")
    val uSubsurface = GLES30.glGetUniformLocation(program, "uSubsurface")
    val uEmissionColor = GLES30.glGetUniformLocation(program, "uEmissionColor")
    val uEmissionStrength = GLES30.glGetUniformLocation(program, "uEmissionStrength")
    val uUvScale = GLES30.glGetUniformLocation(program, "uUvScale")
    val uNormalStrength = GLES30.glGetUniformLocation(program, "uNormalStrength")
    val uHasTexture = GLES30.glGetUniformLocation(program, "uHasTexture")
    val uTexture = GLES30.glGetUniformLocation(program, "uTexture")
    val uHasMetallicMap = GLES30.glGetUniformLocation(program, "uHasMetallicMap")
    val uMetallicMap = GLES30.glGetUniformLocation(program, "uMetallicMap")
    val uHasRoughnessMap = GLES30.glGetUniformLocation(program, "uHasRoughnessMap")
    val uRoughnessMap = GLES30.glGetUniformLocation(program, "uRoughnessMap")
    val uHasNormalMap = GLES30.glGetUniformLocation(program, "uHasNormalMap")
    val uNormalMap = GLES30.glGetUniformLocation(program, "uNormalMap")
    val uHasReflectionMap = GLES30.glGetUniformLocation(program, "uHasReflectionMap")
    val uReflectionMap = GLES30.glGetUniformLocation(program, "uReflectionMap")
    val uFlipbookUvRect = GLES30.glGetUniformLocation(program, "uFlipbookUvRect")
    val uHasEmissiveMask = GLES30.glGetUniformLocation(program, "uHasEmissiveMask")
    val uEmissiveMaskTex = GLES30.glGetUniformLocation(program, "uEmissiveMaskTex")
    val uEmissiveIntensity = GLES30.glGetUniformLocation(program, "uEmissiveIntensity")
    val uAlphaCutoutEnabled = GLES30.glGetUniformLocation(program, "uAlphaCutoutEnabled")
    val uAlphaCutoff = GLES30.glGetUniformLocation(program, "uAlphaCutoff")
    val uHasShadowMap = GLES30.glGetUniformLocation(program, "uHasShadowMap")
    val uShadowMap = GLES30.glGetUniformLocation(program, "uShadowMap")
    val uShadowLightDir = GLES30.glGetUniformLocation(program, "uShadowLightDir")
    val uShadowTexelSize = GLES30.glGetUniformLocation(program, "uShadowTexelSize")
    val uSoftShadows = GLES30.glGetUniformLocation(program, "uSoftShadows")
    val uShadowSoftness = GLES30.glGetUniformLocation(program, "uShadowSoftness")
    val uHighQualityExport = GLES30.glGetUniformLocation(program, "uHighQualityExport")
    val uTextureLodBias = GLES30.glGetUniformLocation(program, "uTextureLodBias")
    val uShadingMode = GLES30.glGetUniformLocation(program, "uShadingMode")
    val uUnlit = GLES30.glGetUniformLocation(program, "uUnlit")
    val uIsSelected = GLES30.glGetUniformLocation(program, "uIsSelected")
    val uUseVertexColors = GLES30.glGetUniformLocation(program, "uUseVertexColors")
    val uGhostColor = GLES30.glGetUniformLocation(program, "uGhostColor")
    val uGhostAlpha = GLES30.glGetUniformLocation(program, "uGhostAlpha")
    val uChromaKeyMode = GLES30.glGetUniformLocation(program, "uChromaKeyMode")
    val uChromaThreshold = GLES30.glGetUniformLocation(program, "uChromaThreshold")
    val uEmissiveBoost = GLES30.glGetUniformLocation(program, "uEmissiveBoost")
    val uFogEnabled = GLES30.glGetUniformLocation(program, "uFogEnabled")
    val uFogDistance = GLES30.glGetUniformLocation(program, "uFogDistance")
    val uFogOpacity = GLES30.glGetUniformLocation(program, "uFogOpacity")
    val uFogColor = GLES30.glGetUniformLocation(program, "uFogColor")
    val uExposure = GLES30.glGetUniformLocation(program, "uExposure")
    val uSkyZenithLinear = GLES30.glGetUniformLocation(program, "uSkyZenithLinear")
    val uSkyGroundLinear = GLES30.glGetUniformLocation(program, "uSkyGroundLinear")
    val uRimWarmColor = GLES30.glGetUniformLocation(program, "uRimWarmColor")
    val uRimWarmStrength = GLES30.glGetUniformLocation(program, "uRimWarmStrength")
    val uWetness = GLES30.glGetUniformLocation(program, "uWetness")
    val uObjectLightMask = GLES30.glGetUniformLocation(program, "uObjectLightMask")
    val uHeightFogDensity = GLES30.glGetUniformLocation(program, "uHeightFogDensity")
    val uHeightFogHeight = GLES30.glGetUniformLocation(program, "uHeightFogHeight")
    val uHeightFogColor = GLES30.glGetUniformLocation(program, "uHeightFogColor")
    val uBloomIntensity = GLES30.glGetUniformLocation(program, "uBloomIntensity")
    val uToonSteps = GLES30.glGetUniformLocation(program, "uToonSteps")
    val uToonOutlineWidth = GLES30.glGetUniformLocation(program, "uToonOutlineWidth")
    val uToonRimStrength = GLES30.glGetUniformLocation(program, "uToonRimStrength")
    val uToonSmoothFace = GLES30.glGetUniformLocation(program, "uToonSmoothFace")
    val uGradeEnabled = GLES30.glGetUniformLocation(program, "uGradeEnabled")
    val uGradeExposure = GLES30.glGetUniformLocation(program, "uGradeExposure")
    val uGradeContrast = GLES30.glGetUniformLocation(program, "uGradeContrast")
    val uGradeSaturation = GLES30.glGetUniformLocation(program, "uGradeSaturation")
    val uGradeTemperature = GLES30.glGetUniformLocation(program, "uGradeTemperature")
    val uLightCount = GLES30.glGetUniformLocation(program, "uLightCount")
    val uLightPos = GLES30.glGetUniformLocation(program, "uLightPos")
    val uLightDir = GLES30.glGetUniformLocation(program, "uLightDir")
    val uLightColor = GLES30.glGetUniformLocation(program, "uLightColor")
    val uLightIntensity = GLES30.glGetUniformLocation(program, "uLightIntensity")
    val uLightRange = GLES30.glGetUniformLocation(program, "uLightRange")
    val uLightSpotCos = GLES30.glGetUniformLocation(program, "uLightSpotCos")
    val uLightType = GLES30.glGetUniformLocation(program, "uLightType")
    val uLightMask = GLES30.glGetUniformLocation(program, "uLightMask")
    val uProcPbrParams = GLES30.glGetUniformLocation(program, "uProcPbrParams")
    val uProcPbrTint = GLES30.glGetUniformLocation(program, "uProcPbrTint")
    val uProcPbrSecondary = GLES30.glGetUniformLocation(program, "uProcPbrSecondary")
    val uSkinCoatParams = GLES30.glGetUniformLocation(program, "uSkinCoatParams")
    val uSssColorAndFlag = GLES30.glGetUniformLocation(program, "uSssColorAndFlag")
    val uHdriIblParams = GLES30.glGetUniformLocation(program, "uHdriIblParams")
    val uSkyHorizonLinear = GLES30.glGetUniformLocation(program, "uSkyHorizonLinear")
    val uGlassParams = GLES30.glGetUniformLocation(program, "uGlassParams")
    val uRefractionTint = GLES30.glGetUniformLocation(program, "uRefractionTint")
    val uFoliageWind = GLES30.glGetUniformLocation(program, "uFoliageWind")
    val uFoliageTranslucency = GLES30.glGetUniformLocation(program, "uFoliageTranslucency")
}

/**
 * High-performance OpenGL ES 3.0 Scene Renderer featuring:
 * - Linear PBR workflow with sRGB decoding, Cook-Torrance GGX specular, ACES tone mapping, and sRGB gamma encoding
 * - Real-time 1024x1024 Directional Shadow Map FBO with 3x3 PCF soft filtering + ground contact occlusion
 * - Inverse-transpose normal matrix for accurate non-uniform scale lighting
 * - Full PBR texture channel support (Albedo, Metallic, Roughness, Tangent-free Normal maps)
 * - Back-to-front alpha transparency sorting (opacity down to 0.0)
 * - Persistent VAO + VBO + IBO GPU mesh caching & live procedural 3D Sky Dome
 * - Real-time 3D IK diamond handles, onion skinning ghosts, and accurate Scene Camera orientation
 */
class GlSceneRenderer : GLSurfaceView.Renderer {

    data class ImpactFrameEval(
        val mode: Int,
        val hitX: Float,
        val hitY: Float,
        val radialLines: Boolean,
        val safeMode: Boolean
    ) {
        companion object {
            val NONE = ImpactFrameEval(0, 0.5f, 0.5f, true, false)
        }
    }

    companion object {
        private const val MAX_EXPORT_FBO_DIM = 4096

        private val FOLIAGE_EXCLUDE_KEYWORDS = listOf(
            "trunk", "bark", "log", "stump", "wood", "branch_base", "ground", "terrain", "floor", "road", "path"
        )
        private val FOLIAGE_GRASS_KEYWORDS = listOf(
            "grass", "tuft", "blade", "fern", "reed", "weed", "flower", "vine", "crop", "wheat", "meadow"
        )
        private val FOLIAGE_CANOPY_KEYWORDS = listOf(
            "canopy", "leaf", "leaves", "foliage", "crown", "bush", "shrub", "hedge", "bough", "frond", "palm", "tree_top", "treetop", "tree_leaf"
        )

        private val FACE_OVERLAY_BLOCKLIST = listOf(
            "knight", "mannequin", "peacock", "tiger", "elephant", "dog", "cub"
        )

        internal data class ProceduralFaceAnchor(
            val centerX: Float,
            val eyeY: Float,
            val browY: Float,
            val mouthY: Float,
            val faceZ: Float,
            val scale: Float
        )

        /**
         * Determines whether a rigged node should receive the legacy procedural cube-primitive face overlay.
         * Custom/assembled and imported characters keep their sculpted 3D faces untouched by default and
         * only opt in when the user explicitly sets a persistent [SceneNode.facialExpression].
         */
        internal fun shouldDrawProceduralFaceOverlay(node: SceneNode): Boolean {
            val skel = node.skeleton ?: return false
            if (skel.bones.none { it.id == "head" && it.length >= 0.16f }) return false

            val cat = node.categoryTag.trim()
            if (cat.equals(CharacterCategory.BIRDS.name, ignoreCase = true) ||
                cat.equals(CharacterCategory.ANIMALS.name, ignoreCase = true) ||
                cat.equals(CharacterCategory.VEHICLES.name, ignoreCase = true)
            ) {
                return false
            }

            val lowerName = node.name.lowercase()
            if (FACE_OVERLAY_BLOCKLIST.any { lowerName.contains(it) }) return false

            val isCustomOrImported =
                cat.equals(CharacterCategory.CUSTOM.name, ignoreCase = true) ||
                    cat.equals(CharacterCategory.BLENDER.name, ignoreCase = true) ||
                    !node.sourceFormat.isNullOrBlank()
            if (isCustomOrImported) {
                return node.facialExpression != null
            }
            return true
        }

        /**
         * Anchors procedural facial features directly to the character's rest-pose head bone and
         * (when available) refines front Z from actual head mesh surface vertices near the midline.
         */
        internal fun computeProceduralFaceAnchor(
            node: SceneNode,
            restHeadMatrix: FloatArray,
            headBoneLength: Float
        ): ProceduralFaceAnchor {
            val headBaseX = restHeadMatrix[12]
            val headBaseY = restHeadMatrix[13]
            val headBaseZ = restHeadMatrix[14]
            val s = (headBoneLength / 0.34f).coerceIn(0.35f, 1.85f)

            val eyeY = headBaseY + headBoneLength * 0.48f
            val browY = headBaseY + headBoneLength * 0.63f
            val mouthY = headBaseY + headBoneLength * 0.17f
            var faceZ = headBaseZ + 0.191f * s

            val mesh = node.mesh
            if (mesh != null && mesh.vertexCount > 0) {
                val bandMinY = headBaseY + headBoneLength * 0.12f
                val bandMaxY = headBaseY + headBoneLength * 0.68f
                val maxDx = 0.14f * s
                val verts = mesh.vertices
                val vCount = mesh.vertexCount
                val frontZSamples = ArrayList<Float>()
                var i = 0
                while (i < vCount) {
                    val vx = verts[i * 3]
                    val vy = verts[i * 3 + 1]
                    val vz = verts[i * 3 + 2]
                    if (vx.isFinite() && vy.isFinite() && vz.isFinite() &&
                        vy in bandMinY..bandMaxY && kotlin.math.abs(vx - headBaseX) <= maxDx
                    ) {
                        frontZSamples.add(vz)
                    }
                    i++
                }
                if (frontZSamples.size >= 4) {
                    frontZSamples.sort()
                    val p90Idx = ((frontZSamples.size - 1) * 0.9f).toInt().coerceIn(0, frontZSamples.lastIndex)
                    val measuredFrontZ = frontZSamples[p90Idx].coerceIn(headBaseZ + 0.04f * s, headBaseZ + 0.45f * s)
                    faceZ = measuredFrontZ + 0.008f * s
                }
            }

            return ProceduralFaceAnchor(
                centerX = headBaseX,
                eyeY = eyeY,
                browY = browY,
                mouthY = mouthY,
                faceZ = faceZ,
                scale = s
            )
        }

        /**
         * Classifies whether a scene node should receive procedural wind sway and stylized canopy translucency:
         * `0` = none (merged 3D sets, trunks, rigid/metal/unlit/transparent meshes),
         * `1` = ground grass/fern/flower sway, `2` = tree canopy/bush/frond sway.
         */
        internal fun detectFoliageWindMode(nodeName: String, material: MaterialData): Int {
            if (nodeName.startsWith("3D Set:", ignoreCase = true)) return 0
            if (material.metallic >= 0.25f || material.unlit || (material.opacity < 0.99f && !material.alphaCutoutEnabled)) {
                return 0
            }
            val combined = "$nodeName ${material.name}".lowercase()
            if (FOLIAGE_EXCLUDE_KEYWORDS.any { combined.contains(it) }) return 0
            if (FOLIAGE_GRASS_KEYWORDS.any { combined.contains(it) }) return 1
            if (FOLIAGE_CANOPY_KEYWORDS.any { combined.contains(it) }) return 2
            return 0
        }

        /**
         * Evaluates active Anime Impact Frame mode (`0=off, 1=dim, 2=flash`) at timeline [frame].
         * Strictly forced to [ImpactFrameEval.NONE] when [greenScreenEnabled] is true to preserve `#00FF00`.
         */
        internal fun evaluateImpactFrameState(
            events: List<ImpactFrameEvent>,
            frame: Float,
            greenScreenEnabled: Boolean
        ): ImpactFrameEval {
            if (greenScreenEnabled || events.isEmpty()) return ImpactFrameEval.NONE
            val f = frame.toInt()
            for (i in events.indices) {
                val ev = events[i].clamped()
                val dimStart = ev.triggerFrame - ev.dimFrames
                val flashEnd = ev.triggerFrame + ev.flashFrames
                if (f in dimStart until ev.triggerFrame) {
                    return ImpactFrameEval(1, ev.hitScreenX, ev.hitScreenY, ev.radialLines, ev.safeMode)
                }
                if (f in ev.triggerFrame until flashEnd) {
                    return ImpactFrameEval(2, ev.hitScreenX, ev.hitScreenY, ev.radialLines, ev.safeMode)
                }
            }
            return ImpactFrameEval.NONE
        }

        /**
         * Determines whether a node should be rendered in the current pass.
         * Viewport Eye (`visible` / `hiddenLayers`) controls viewport visibility;
         * Render Camera (`renderEnabled` / `renderDisabledLayers`) strictly controls MP4 export (`forExport == true`).
         */
        fun shouldRenderNodeInPass(node: SceneNode, scene: SceneDocument, forExport: Boolean): Boolean {
            if (!node.visible || node.layerName in scene.hiddenLayers) return false
            if (forExport && (!node.renderEnabled || node.layerName in scene.renderDisabledLayers)) return false
            return true
        }

        /**
         * Returns true ONLY when Proportional Editing Falloff Circle overlay should be drawn
         * (strictly false during video export `forExport == true`).
         */
        fun shouldDrawProportionalFalloffCircle(cfg: RenderConfig, forExport: Boolean): Boolean =
            !forExport && cfg.editorMode == EditorMode.EDIT && cfg.proportionalEdit.enabled

        /**
         * Returns true ONLY when the glowing Orange Selection Outline should be drawn
         * (strictly false during MP4/PNG/Green Screen export `forExport == true`).
         */
        fun shouldDrawSelectionOutline(cfg: RenderConfig, forExport: Boolean): Boolean =
            !forExport && cfg.shadingMode != ShadingMode.WIREFRAME && cfg.selectedNodeId != null

        /**
         * Returns true ONLY when Orthographic Turnaround Reference Planes (Front/Side/Back/Top)
         * should be rendered in the interactive viewport (strictly false during MP4/PNG export).
         */
        fun shouldDrawTurnaroundPlanes(cfg: RenderConfig, forExport: Boolean): Boolean =
            !forExport && cfg.scene.turnaroundPlanes.any { it.visible && !it.imagePath.isNullOrBlank() }

        /**
         * Computes the internal supersampled offscreen render resolution (up to 4K 3840x2160 / 4096px)
         * preserving exact aspect ratio and even dimensions.
         * - 720p @ 2.0x -> 2560x1440 (2.5K internal)
         * - 1080p @ 2.0x -> 3840x2160 (4K internal)
         * - 2K @ 1.5x -> 3840x2160 (4K internal)
         * - 4K @ 1.0x..2.0x -> 3840x2160 (Native 4K)
         */
        internal fun computeExportInternalResolution(
            outWidth: Int,
            outHeight: Int,
            requestedScale: Float,
            maxGpuDim: Int = MAX_EXPORT_FBO_DIM
        ): Pair<Int, Int> {
            val safeOutW = outWidth.coerceAtLeast(64)
            val safeOutH = outHeight.coerceAtLeast(64)
            val hwCap = maxGpuDim.coerceIn(1024, MAX_EXPORT_FBO_DIM)
            val outMax = maxOf(safeOutW, safeOutH)
            // Keep native 4K (3840px+) pixel-aligned 1:1 with 4x MSAA + CAS instead of fractional 1.067x resampling
            val ssaaCap = if (outMax >= 3840) outMax.coerceAtMost(hwCap) else minOf(hwCap, 3840)
            val scale = requestedScale.coerceIn(1.0f, 2.0f)
            var targetW = ((safeOutW * scale) + 0.5f).toInt().coerceAtLeast(safeOutW)
            var targetH = ((safeOutH * scale) + 0.5f).toInt().coerceAtLeast(safeOutH)
            if (targetW > ssaaCap || targetH > ssaaCap) {
                val down = minOf(ssaaCap.toFloat() / targetW.toFloat(), ssaaCap.toFloat() / targetH.toFloat())
                targetW = ((targetW * down) + 0.5f).toInt().coerceAtLeast(safeOutW.coerceAtMost(hwCap))
                targetH = ((targetH * down) + 0.5f).toInt().coerceAtLeast(safeOutH.coerceAtMost(hwCap))
            }
            targetW = ((targetW / 2) * 2).coerceAtLeast(64)
            targetH = ((targetH / 2) * 2).coerceAtLeast(64)
            return targetW to targetH
        }

        /**
         * Computes watertight position-averaged smooth normals per vertex so back-face/clip-space
         * silhouette outlines wrap sharp-edged cubes, cylinders, 3D text, and characters seamlessly
         * with zero corner gaps.
         */
        internal fun computePositionAveragedSmoothNormals(
            vertices: FloatArray,
            normals: FloatArray,
            vertexCount: Int
        ): FloatArray {
            val vc = vertexCount.coerceAtLeast(0)
            val out = FloatArray(vc * 3)
            if (vc == 0) return out
            val accMap = HashMap<Long, FloatArray>(vc)
            val keys = LongArray(vc)
            for (i in 0 until vc) {
                val base = i * 3
                val px = if (base < vertices.size) vertices[base] else 0f
                val py = if (base + 1 < vertices.size) vertices[base + 1] else 0f
                val pz = if (base + 2 < vertices.size) vertices[base + 2] else 0f
                val kx = (kotlin.math.round(px * 1000f).toLong() + 500_000L) and 0xFFFFFL
                val ky = (kotlin.math.round(py * 1000f).toLong() + 500_000L) and 0xFFFFFL
                val kz = (kotlin.math.round(pz * 1000f).toLong() + 500_000L) and 0xFFFFFL
                val key = (kx shl 40) or (ky shl 20) or kz
                keys[i] = key
                val nx = if (base < normals.size) normals[base] else 0f
                val ny = if (base + 1 < normals.size) normals[base + 1] else 1f
                val nz = if (base + 2 < normals.size) normals[base + 2] else 0f
                val acc = accMap.getOrPut(key) { FloatArray(3) }
                acc[0] += nx
                acc[1] += ny
                acc[2] += nz
            }
            for (i in 0 until vc) {
                val base = i * 3
                val acc = accMap[keys[i]]
                val sx = acc?.get(0) ?: 0f
                val sy = acc?.get(1) ?: 1f
                val sz = acc?.get(2) ?: 0f
                val len = sqrt(sx * sx + sy * sy + sz * sz)
                if (len > 1e-5f) {
                    out[base] = sx / len
                    out[base + 1] = sy / len
                    out[base + 2] = sz / len
                } else {
                    out[base] = if (base < normals.size) normals[base] else 0f
                    out[base + 1] = if (base + 1 < normals.size) normals[base + 1] else 1f
                    out[base + 2] = if (base + 2 < normals.size) normals[base + 2] else 0f
                }
            }
            return out
        }
    }

    @Volatile
    var config: RenderConfig = RenderConfig()

    /**
     * Zero-lag real-time camera override written directly from [ViewportSurface] during active
     * pinch-to-zoom, pan, and orbit gestures so the GL thread renders at full 60-120fps without
     * waiting for Compose recomposition or ViewModel StateFlow round-trips.
     */
    @Volatile
    var liveCameraOverride: ViewportCameraState? = null

    /**
     * Enable Pro 4K-Grade offline render pipeline (4x MSAA + up to 2.0x 4K Supersampled FBO +
     * 16-tap rotated Poisson 2K/4K shadows + 16x Anisotropic 4K textures + Lanczos-2 + FXAA-lite +
     * Dual-Frequency CAS + Micro-Detail Clarity + Cinema Polish + IGN dithering).
     */
    @Volatile
    var exportHighQuality: Boolean = false

    @Volatile
    var exportSupersampleScale: Float = 2.0f

    @Volatile
    var exportSharpness: Float = 0.62f

    @Volatile
    var exportDetailClarity: Float = 0.48f

    @Volatile
    var exportCinemaTone: Boolean = true

    @Volatile
    var exportShadowMapTarget: Int = GlShadowPass.EXPORT_SHADOW_MAP_SIZE

    @Volatile
    var isLowRamDevice: Boolean = false

    private var skyProgram = 0
    private var infiniteGridProgram = 0
    private var outlineProgram = 0
    private var shadowProgram = 0
    private var instancedShadowProgram = 0
    private var meshProgram = 0
    private var instancedMeshProgram = 0
    private var lineProgram = 0
    private var lightBeamProgram = 0
    private var waterLakeProgram = 0
    private var vfxParticleProgram = 0
    private var stylizedVfxProgram = 0
    private var vignetteOverlayProgram = 0
    private var postClarityProgram = 0
    private var viewportW = 1
    private var viewportH = 1
    private var frameCounter = 0L

    // Modular GL subsystems (allocated once — zero per-frame allocations)
    private val textureManager = GlTextureManager()
    private val shadowPass = GlShadowPass()
    private val ssaoPass = GlSsaoPass()
    private val cameraPipPass = GlCameraPipPass()
    private var activeRealismPass: RealismPassConfig = RealismPassConfig()
    private val shadowDrawCallbacks = object : ShadowDrawCallbacks {
        override fun getCachedMeshSignature(mesh: MeshData): String =
            this@GlSceneRenderer.getCachedMeshSignature(mesh)
        override fun uploadInstanceMatrices(matrices: List<FloatArray>): Int =
            this@GlSceneRenderer.uploadInstanceMatrices(matrices)
        override fun getOrUploadGpuMesh(cacheKey: String, mesh: MeshData): GpuMeshHandle =
            this@GlSceneRenderer.getOrUploadGpuMesh(cacheKey, mesh)
        override fun drawVaoInstanced(gpuMesh: GpuMeshHandle, instanceCount: Int) =
            this@GlSceneRenderer.drawVaoInstanced(gpuMesh, instanceCount)
        override fun getOrComputeSkinningPalette(
            cacheKey: String,
            skeleton: SkeletonData,
            bonePose: Map<String, Vec3>,
            useDualQuaternion: Boolean
        ): FloatArray = this@GlSceneRenderer.getOrComputeSkinningPalette(cacheKey, skeleton, bonePose, useDualQuaternion)
        override fun uploadBonePalette(palette: FloatArray) =
            this@GlSceneRenderer.uploadBonePalette(palette)
    }
    private val gizmoOverlayRenderer = GlGizmoOverlayRenderer(
        object : DynamicOverlayLineSink {
            override fun ensureDynamicBuffer(floatCapacity: Int): FloatBuffer =
                this@GlSceneRenderer.ensureDynamicBuffer(floatCapacity)
            override fun drawDynamicLines(
                interleavedBuffer: FloatBuffer,
                vertexCount: Int,
                viewProj: FloatArray,
                mode: Int,
                widthOrPointSize: Float
            ) = this@GlSceneRenderer.drawDynamicLines(interleavedBuffer, vertexCount, viewProj, mode, widthOrPointSize)
        }
    )

    // Offscreen 4x MSAA + Supersampled Export FBO + Resolve Texture for CAS Clarity Pass
    private var exportMsaaFbo = 0
    private var exportMsaaColorRb = 0
    private var exportMsaaDepthRb = 0
    private var exportResolveFbo = 0
    private var exportResolveTex = 0
    private var exportResolveDepthRb = 0
    private var exportRenderW = 0
    private var exportRenderH = 0
    private var exportUseMsaa = false
    private var exportFboReady = false

    // FPS tracking & 60 FPS adaptive lag-free controllers (zero per-frame heap allocation)
    private var fpsWindowStartNs = 0L
    private var lastFrameDrawNs = 0L
    private var fpsFrameAcc = 0
    private val frustumCuller = FrustumCuller()
    private val adaptivePerf = AdaptivePerformanceController()
    private val visibleOpaqueDraws = ArrayList<MeshDrawEntry>(64)
    private val localSphereCache = HashMap<Long, FloatArray>(64)
    private var lastCulledCount = 0

    // Reusable Verlet cloth simulation scratch buffers (zero per-frame heap allocation)
    private var clothPosBuffer = FloatArray(512 * 3)
    private var clothNormBuffer = FloatArray(512 * 3)
    private var clothUploadFloatBuffer: FloatBuffer = allocateDirectFloatBuffer(512 * 3)
    private var clothUploadIntBuffer: IntBuffer = ByteBuffer.allocateDirect(512 * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
    private var clothLiveClockOriginNs = 0L

    // Reusable unit cube mesh for lightweight 3D procedural facial animation parts
    private val faceUnitCubeMesh: MeshData by lazy { PrimitiveMeshFactory.createCube(1f) }
    private val faceEyelidMat = MaterialData(baseColor = 0xFFD99F78, roughness = 0.65f, metallic = 0.0f)
    private val faceBrowMat = MaterialData(baseColor = 0xFF1E1410, roughness = 0.72f, metallic = 0.0f)
    private val faceMouthCavityMat = MaterialData(baseColor = 0xFF280E14, roughness = 0.85f, metallic = 0.0f)
    private val faceTeethMat = MaterialData(baseColor = 0xFFF8FAFC, roughness = 0.35f, metallic = 0.0f)
    private val faceLipMat = MaterialData(baseColor = 0xFF8C4646, roughness = 0.60f, metallic = 0.0f)
    private val faceWideScleraMat = MaterialData(baseColor = 0xFFF8FAFC, roughness = 0.22f, metallic = 0.0f)
    private val faceWidePupilMat = MaterialData(baseColor = 0xFF0C1018, roughness = 0.06f, metallic = 0.0f)
    private val faceCatchlightPrimaryMat = MaterialData(
        baseColor = 0xFFFFFFFF,
        roughness = 0.05f,
        metallic = 0.0f,
        emissionColor = 0xFFFFFFFF,
        emissionStrength = 0.90f,
        unlit = true
    )
    private val faceCatchlightSecondaryMat = MaterialData(
        baseColor = 0xFFE2E8F0,
        roughness = 0.08f,
        metallic = 0.0f,
        emissionColor = 0xFFE2E8F0,
        emissionStrength = 0.48f,
        unlit = true
    )
    private val faceUpperEyelidRimMat = MaterialData(baseColor = 0xFF1A1412, roughness = 0.62f, metallic = 0.0f)

    // Cached uniform locations for skyProgram
    private var uSkyZenith = -1
    private var uSkyHorizon = -1
    private var uSkyGround = -1
    private var uSkySun = -1
    private var uSkyShift = -1
    private var uSkySunAzimuthShift = -1
    private var uSkySunElevShift = -1
    private var uSkySunStrength = -1
    private var uSkyAspect = -1
    private var uSkyMode = -1
    private var uSkyHasPanorama = -1
    private var uSkyPanoramaTex = -1
    private var uSkyPanoramaRotRad = -1
    private var uSkyPanoramaExposure = -1
    private var uSkyCloudDensity = -1
    private var uSkyCamRight = -1
    private var uSkyCamUp = -1
    private var uSkyCamForward = -1
    private var uSkyTanHalfFov = -1
    private var uSkyHdriParams = -1
    private var uSkyHdriSunAndTone = -1
    private var uSkyHdriToneMap = -1

    // Cached uniform locations for infiniteGridProgram
    private var uGridSnapOriginXZ = -1
    private var uGridPlaneExtent = -1
    private var uGridViewProj = -1
    private var uGridLightSpace = -1
    private var uGridCameraPos = -1
    private var uGridScaleDist = -1
    private var uGridLodCells = -1
    private var uGridLodWeights = -1
    private var uGridBgColor = -1
    private var uGridHasShadowMap = -1
    private var uGridShadowMap = -1
    private var uGridShadowTexelSize = -1
    private var uGridSoftShadows = -1
    private var uGridShadowSoftness = -1
    private var uGridGroundMode = -1
    private var uGridShowGridLines = -1
    private var uGridFogEnabled = -1
    private var uGridFogColor = -1
    private var uGridSunColor = -1
    private var uGridShadowLightDir = -1
    private var uGridHeightFogDensity = -1
    private var uGridHeightFogHeight = -1
    private var uGridHeightFogColor = -1

    // Cached uniform locations for outlineProgram
    private var uOutlineModel = -1
    private var uOutlineNormalMat = -1
    private var uOutlineView = -1
    private var uOutlineProj = -1
    private var uOutlineUseSkinning = -1
    private var uOutlineViewportSize = -1
    private var uOutlinePx = -1
    private var uOutlineColor = -1

    // Cached uniform locations for shadowProgram & instanced programs
    private var uShadowModel = -1
    private var uShadowLightSpace = -1
    private var uShadowUseSkinning = -1
    private var uInstShadowLightSpace = -1
    private var instMeshUniforms: InstancedMeshUniforms? = null

    // Cached uniform locations for meshProgram
    private var uModel = -1
    private var uNormalMatrix = -1
    private var uView = -1
    private var uProjection = -1
    private var uLightSpaceMatrix = -1
    private var uCameraPos = -1
    private var uBaseColor = -1
    private var uRoughness = -1
    private var uMetallic = -1
    private var uOpacity = -1
    private var uSubsurface = -1
    private var uEmissionColor = -1
    private var uEmissionStrength = -1
    private var uUvScale = -1
    private var uNormalStrength = -1
    private var uHasTexture = -1
    private var uTexture = -1
    private var uHasMetallicMap = -1
    private var uMetallicMap = -1
    private var uHasRoughnessMap = -1
    private var uRoughnessMap = -1
    private var uHasNormalMap = -1
    private var uNormalMap = -1
    private var uHasReflectionMap = -1
    private var uReflectionMap = -1
    private var uFlipbookUvRect = -1
    private var uHasEmissiveMask = -1
    private var uEmissiveMaskTex = -1
    private var uEmissiveIntensity = -1
    private var uAlphaCutoutEnabled = -1
    private var uAlphaCutoff = -1
    private var currentTimelineTimeSec = 0f
    private val turnaroundQuadMesh: MeshData by lazy { PrimitiveMeshFactory.createPlane(1f, 1f) }
    private var uHasShadowMap = -1
    private var uShadowMap = -1
    private var uShadowLightDir = -1
    private var uShadowTexelSize = -1
    private var uSoftShadows = -1
    private var uShadowSoftness = -1
    private var uGlassParams = -1
    private var uRefractionTint = -1
    private var uFoliageWind = -1
    private var uFoliageTranslucency = -1
    private var uHighQualityExport = -1
    private var uTextureLodBias = -1
    private var uShadingMode = -1
    private var uUnlit = -1
    private var uIsSelected = -1
    private var uUseVertexColors = -1
    private var uGhostColor = -1
    private var uGhostAlpha = -1
    private var uChromaKeyMode = -1
    private var uChromaThreshold = -1
    private var uEmissiveBoost = -1
    private var uFogEnabled = -1
    private var uFogDistance = -1
    private var uFogOpacity = -1
    private var uFogColor = -1
    private var uExposure = -1
    private var uSkyZenithLinear = -1
    private var uSkyGroundLinear = -1
    private var uRimWarmColor = -1
    private var uRimWarmStrength = -1
    private var uWetness = -1
    private var uObjectLightMask = -1
    private var uHeightFogDensity = -1
    private var uHeightFogHeight = -1
    private var uHeightFogColor = -1
    private var uBloomIntensity = -1
    private var uToonSteps = -1
    private var uToonOutlineWidth = -1
    private var uToonRimStrength = -1
    private var uToonSmoothFace = -1
    private var uGradeEnabled = -1
    private var uGradeExposure = -1
    private var uGradeContrast = -1
    private var uGradeSaturation = -1
    private var uGradeTemperature = -1
    private var uUseSkinning = -1
    private var uWeightHeatmapBone = -1
    private var bonePaletteUbo = 0
    private val bonePaletteUploadBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(SkeletonData.MAX_BONES * 16 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
    private var uLightCount = -1
    private var uLightPos = -1
    private var uLightDir = -1
    private var uLightColor = -1
    private var uLightIntensity = -1
    private var uLightRange = -1
    private var uLightSpotCos = -1
    private var uLightType = -1
    private var uLightMask = -1
    private var uProcPbrParams = -1
    private var uProcPbrTint = -1
    private var uProcPbrSecondary = -1
    private var uSkinCoatParams = -1
    private var uSssColorAndFlag = -1
    private var uHdriIblParams = -1
    private var uSkyHorizonLinear = -1

    // Cached uniform locations for lineProgram
    private var uLineViewProj = -1
    private var uLinePointSize = -1
    private var uLineIsPoint = -1

    // Cached uniform locations for lightBeamProgram (Fresnel volumetric additive god-rays)
    private var uBeamModel = -1
    private var uBeamNormalMat = -1
    private var uBeamView = -1
    private var uBeamProj = -1
    private var uBeamCameraPos = -1
    private var uBeamColor = -1
    private var uBeamIntensity = -1
    private var uBeamSoftness = -1
    private var uBeamTime = -1

    // Cached uniform locations for postClarityProgram (export Lanczos-2 + FXAA + CAS + Cinema + IGN dither)
    private var uPostSceneTex = -1
    private var uPostTexelSize = -1
    private var uPostOutTexelSize = -1
    private var uPostScaleRatio = -1
    private var uPostSharpness = -1
    private var uPostDetailClarity = -1
    private var uPostCinemaTone = -1
    private var uPostGreenScreen = -1
    private var uPostBloomIntensity = -1
    private var uPostVignetteStrength = -1
    private var uPostGradeExposure = -1
    private var uPostGradeContrast = -1
    private var uPostGradeSaturation = -1
    private var uPostGradeTemperature = -1
    private var uPostToneMapMode = -1
    private var uPostImpactMode = -1
    private var uPostImpactHitUv = -1
    private var uPostImpactRadialLines = -1
    private var uPostImpactSafeMode = -1
    private var activeViewportGradeEnabled = false
    private var activeEffectiveColorGrading = ColorGradingConfig()
    private var activeHdriIblEnabled = false
    private var activeHdriPresetId = 0
    private var activeToneMapMode = ToneMapMode.AGX
    private var activeGreenScreenEnabled = false
    private var activeSkyHorizonR = 0.25f
    private var activeSkyHorizonG = 0.26f
    private var activeSkyHorizonB = 0.30f

    // Cached uniform locations for vignetteOverlayProgram (live viewport cinematic vignette + impact frames)
    private var uVigOverlayStrength = -1
    private var uVigImpactMode = -1
    private var uVigImpactHitUv = -1
    private var uVigImpactRadialLines = -1
    private var uVigImpactSafeMode = -1

    // Cached uniform locations for stylizedVfxProgram (Phase 7A 3-tone dual-mask erosion shader)
    private var uSvfxModel = -1
    private var uSvfxNormalMatrix = -1
    private var uSvfxView = -1
    private var uSvfxProj = -1
    private var uSvfxCameraPos = -1
    private var uSvfxCoreColor = -1
    private var uSvfxMidColor = -1
    private var uSvfxDeepColor = -1
    private var uSvfxOpacity = -1
    private var uSvfxTime = -1
    private var uSvfxErosion = -1
    private var uSvfxScrollSpeed = -1
    private var uSvfxEdgeHardness = -1
    private var uSvfxDissolveProgress = -1
    private var uSvfxDissolveStart = -1
    private var uSvfxBands = -1
    private var uSvfxSelected = -1
    private var uSvfxGreenScreen = -1

    // Cached uniform locations for waterLakeProgram (Phase 4B procedural animated water lake)
    private var uWaterModel = -1
    private var uWaterView = -1
    private var uWaterProj = -1
    private var uWaterTime = -1
    private var uWaterWaveSpeed = -1
    private var uWaterWaveHeight = -1
    private var uWaterCameraPos = -1
    private var uWaterDeepColor = -1
    private var uWaterShallowColor = -1
    private var uWaterSkyZenith = -1
    private var uWaterSkyHorizon = -1
    private var uWaterSunColor = -1
    private var uWaterSunDir = -1
    private var uWaterFogEnabled = -1
    private var uWaterFogColor = -1
    private var uWaterFogDistance = -1
    private var uWaterFogOpacity = -1
    private var uWaterSelected = -1

    // Phase F: Instanced GPU VFX particle pipeline (<= 2,000 deterministic particles)
    private var uVfxViewProj = -1
    private var uVfxCamRight = -1
    private var uVfxCamUp = -1
    private var vfxVao = 0
    private var vfxQuadVbo = 0
    private var vfxInstanceVbo = 0
    private val vfxDirectBuffer = NativeVfxBridge.createInstanceDirectBuffer()
    private val onionSkinTargets = ArrayList<SceneNode>(8)

    // Shared pure-Kotlin 3D viewport picker (gizmo axes, IK handles, bones, objects)
    private val picker = SceneViewportPicker()
    private val horizonHillsCache = HashMap<SkyEnvironmentPreset, MeshData>()
    private val horizonHillsMatrix = Math3D.identity()
    private val horizonHillsMaterial = MaterialData(
        baseColor = 0xFFFFFFFF,
        roughness = 1.0f,
        metallic = 0.0f,
        unlit = true,
        cullMode = CullMode.NONE
    )
    private val tempBillboardMat = FloatArray(16)

    // Persistent GPU VAO/VBO cache
    private val gpuMeshCache = HashMap<String, GpuMeshHandle>()
    private var skyVao = 0
    private var skyVbo = 0
    private var gridVao = 0
    private var gridVbo = 0
    private var gridVertexCount = 0

    // Reusable dynamic buffers & scratch arrays to prevent GC churn during 60-120fps playback
    private var dynamicLineVbo = 0
    private var dynamicLineVboCapacityBytes = 0
    private var dynamicLineBuffer: FloatBuffer = allocateDirectFloatBuffer(4096)
    private var wireframeWorldVertsBuffer: FloatArray = FloatArray(1024 * 3)
    private var instanceMatrixVbo = 0
    private var instanceMatrixVboCapacityBytes = 0
    private var instanceMatrixFloatBuffer: FloatBuffer = allocateDirectFloatBuffer(64 * 16)
    private val meshSignatureCache = HashMap<Long, String>(64)

    private data class CachedEvalSnapshot(
        val nodes: List<SceneNode>,
        val timeline: TimelineState,
        val audioTrack: com.example.engine.model.AudioTrackData?,
        val hiddenLayers: Set<String>,
        val frameBits: Int,
        val evaluated: EvaluatedScene
    )

    // Zero-lag frame caches (skip redundant AnimationEvaluator and Skinning Palette recomputations)
    @Volatile
    private var cachedEvalSnapshot: CachedEvalSnapshot? = null

    private val frameSkinPaletteCache = HashMap<String, FloatArray>(16)
    private val skinScratchBuffer = NativeTurboBatchBridge.SkeletonScratchBuffer()
    private val skinPalettePool = ArrayList<FloatArray>(8)
    private var skinPalettePoolCursor = 0
    private var lastEmittedGizmoLabels: GizmoScreenLabels? = null

    @Volatile
    var activeDragAxisOverride: GizmoAxisHit = GizmoAxisHit.NONE

    private val lightNodesScratch = ArrayList<SceneNode>(16)
    private val lightPosArr = FloatArray(24)
    private val lightDirArr = FloatArray(24)
    private val lightColorArr = FloatArray(24)
    private val lightIntArr = FloatArray(8)
    private val lightRangeArr = FloatArray(8)
    private val lightSpotCosArr = FloatArray(16)
    private val lightTypeArr = IntArray(8)
    private val lightMaskArr = IntArray(8) { LightMasks.ALL }
    private val tempViewMat = FloatArray(16)
    private val tempProjMat = FloatArray(16)
    private val tempViewProj = FloatArray(16)
    private val tempNormalMat = FloatArray(9)
    private val opaqueDraws = ArrayList<MeshDrawEntry>(32)
    private val transparentDraws = ArrayList<MeshDrawEntry>(8)
    private val waterDraws = ArrayList<MeshDrawEntry>(4)
    private val stylizedVfxDraws = ArrayList<MeshDrawEntry>(8)
    private val lightBeamDraws = ArrayList<MeshDrawEntry>(4)
    private val particleDraws = ArrayList<Pair<SceneNode, EvaluatedNodeState>>(4)
    private val particleLocalMatrices = FloatArray(AmbientParticleSystem.MAX_AMBIENT_PARTICLES * 16)
    private val particleWorldMatrices = FloatArray(AmbientParticleSystem.MAX_AMBIENT_PARTICLES * 16)
    private val particleMeshCache = HashMap<AmbientParticlePreset, MeshData>(6)

    // Batch Perf-B Zero-GC Reusable Render Pools (cleared in releaseGl(), onSurfaceCreated(), & scene swap)
    private val meshDrawEntryPool = ArrayList<MeshDrawEntry>(128)
    private var meshDrawEntryPoolCursor = 0
    private var lastPoolSceneNodesRef: List<SceneNode>? = null
    private val allClothDraws = ArrayList<MeshDrawEntry>(8)
    private val charGarmentsScratch = ArrayList<MeshDrawEntry>(8)
    private val charGarmentsByChar = LinkedHashMap<String, ArrayList<MeshDrawEntry>>(4)
    private val charGarmentGroupPool = ArrayList<ArrayList<MeshDrawEntry>>(4)
    private val clothCapsuleCache = HashMap<String, List<WorldBodyCapsule>>(4)
    private var clothLayerWorldPosBuffer = FloatArray(0)
    private val emptyFloatArray = FloatArray(0)

    // Reusable Instanced Batch Planner pool + cross-frame cache
    private val instancedCandidatePool = ArrayList<InstancedDrawCandidate<MeshDrawEntry>>(128)
    private val instancedActiveCandidates = ArrayList<InstancedDrawCandidate<MeshDrawEntry>>(128)
    private val instancedPlanWorkspace = InstancedBatchPlanner.ReusableSolidPlanWorkspace<MeshDrawEntry>()
    private val materialSignatureCache = java.util.IdentityHashMap<MaterialData, MaterialRenderSignature>(64)
    private var cachedSolidPlan: InstancedRenderPlan<MeshDrawEntry>? = null
    private var cachedSolidPlanNodesRef: List<SceneNode>? = null
    private var cachedSolidPlanEvalRef: EvaluatedScene? = null
    private var cachedSolidPlanSelectedId: String? = null
    private var cachedSolidPlanShadingInt: Int = -1
    private var cachedSolidPlanForExport: Boolean = false
    private var cachedSolidPlanVisibleIdsHash: Int = 0
    private var cachedSolidPlanVisibleCount: Int = -1

    // Reusable C++17 NativeTurboV2Bridge batch frustum cull + 80m/400m Distance-LOD scratch arrays
    private var batchCullCap = 0
    private var batchCullCandidateIdx = IntArray(0)
    private var batchCullPos = FloatArray(0)
    private var batchCullRot = FloatArray(0)
    private var batchCullScale = FloatArray(0)
    private var batchCullBounds = FloatArray(0)
    private var batchCullWorldMats = FloatArray(0)
    private var batchCullLodState = ByteArray(0)
    private val batchCullPlanes24 = FloatArray(24)
    private var lastBatchCullUsedNativePath = false

    private val lastViewMatrix = Math3D.identity()
    private val lastProjMatrix = Math3D.identity()
    @Volatile
    private var lastCameraPos = Vec3(0f, 1.8f, 5.5f)

    private var initialized = false

    fun initGl() {
        if (initialized) return
        skyProgram = ShaderLibrary.compileProgram(ShaderLibrary.SKY_VERTEX_SHADER, ShaderLibrary.SKY_FRAGMENT_SHADER)
        infiniteGridProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.INFINITE_GRID_VERTEX_SHADER,
            ShaderLibrary.INFINITE_GRID_FRAGMENT_SHADER
        )
        outlineProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.OUTLINE_VERTEX_SHADER,
            ShaderLibrary.OUTLINE_FRAGMENT_SHADER
        )
        shadowProgram = ShaderLibrary.compileProgram(ShaderLibrary.SHADOW_VERTEX_SHADER, ShaderLibrary.SHADOW_FRAGMENT_SHADER)
        instancedShadowProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.INSTANCED_SHADOW_VERTEX_SHADER,
            ShaderLibrary.SHADOW_FRAGMENT_SHADER
        )
        meshProgram = ShaderLibrary.compileProgram(ShaderLibrary.MESH_VERTEX_SHADER, ShaderLibrary.MESH_FRAGMENT_SHADER)
        instancedMeshProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.INSTANCED_MESH_VERTEX_SHADER,
            ShaderLibrary.MESH_FRAGMENT_SHADER
        )
        lineProgram = ShaderLibrary.compileProgram(ShaderLibrary.LINE_VERTEX_SHADER, ShaderLibrary.LINE_FRAGMENT_SHADER)
        lightBeamProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.LIGHT_BEAM_VERTEX_SHADER,
            ShaderLibrary.LIGHT_BEAM_FRAGMENT_SHADER
        )
        waterLakeProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.WATER_LAKE_VERTEX_SHADER,
            ShaderLibrary.WATER_LAKE_FRAGMENT_SHADER
        )
        vfxParticleProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.VFX_PARTICLE_VERTEX_SHADER,
            ShaderLibrary.VFX_PARTICLE_FRAGMENT_SHADER
        )
        stylizedVfxProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.STYLIZED_VFX_VERTEX_SHADER,
            ShaderLibrary.STYLIZED_VFX_FRAGMENT_SHADER
        )
        vignetteOverlayProgram = ShaderLibrary.compileProgram(
            ShaderLibrary.POST_CLARITY_VERTEX_SHADER,
            ShaderLibrary.VIGNETTE_OVERLAY_FRAGMENT_SHADER
        )
        if (exportHighQuality) {
            postClarityProgram = ShaderLibrary.compileProgram(
                ShaderLibrary.POST_CLARITY_VERTEX_SHADER,
                ShaderLibrary.POST_CLARITY_FRAGMENT_SHADER
            )
        }

        // Cache sky uniforms
        uSkyZenith = GLES30.glGetUniformLocation(skyProgram, "uZenithColor")
        uSkyHorizon = GLES30.glGetUniformLocation(skyProgram, "uHorizonColor")
        uSkyGround = GLES30.glGetUniformLocation(skyProgram, "uGroundColor")
        uSkySun = GLES30.glGetUniformLocation(skyProgram, "uSunColor")
        uSkyShift = GLES30.glGetUniformLocation(skyProgram, "uHorizonShift")
        uSkySunAzimuthShift = GLES30.glGetUniformLocation(skyProgram, "uSunAzimuthShift")
        uSkySunElevShift = GLES30.glGetUniformLocation(skyProgram, "uSunElevShift")
        uSkySunStrength = GLES30.glGetUniformLocation(skyProgram, "uSunStrength")
        uSkyAspect = GLES30.glGetUniformLocation(skyProgram, "uAspect")
        uSkyMode = GLES30.glGetUniformLocation(skyProgram, "uSkyMode")
        uSkyHasPanorama = GLES30.glGetUniformLocation(skyProgram, "uHasPanorama")
        uSkyPanoramaTex = GLES30.glGetUniformLocation(skyProgram, "uPanoramaTex")
        uSkyPanoramaRotRad = GLES30.glGetUniformLocation(skyProgram, "uPanoramaRotRad")
        uSkyPanoramaExposure = GLES30.glGetUniformLocation(skyProgram, "uPanoramaExposure")
        uSkyCloudDensity = GLES30.glGetUniformLocation(skyProgram, "uCloudDensity")
        uSkyCamRight = GLES30.glGetUniformLocation(skyProgram, "uCamRight")
        uSkyCamUp = GLES30.glGetUniformLocation(skyProgram, "uCamUp")
        uSkyCamForward = GLES30.glGetUniformLocation(skyProgram, "uCamForward")
        uSkyTanHalfFov = GLES30.glGetUniformLocation(skyProgram, "uTanHalfFov")
        uSkyHdriParams = GLES30.glGetUniformLocation(skyProgram, "uHdriParams")
        uSkyHdriSunAndTone = GLES30.glGetUniformLocation(skyProgram, "uHdriSunAndTone")
        uSkyHdriToneMap = GLES30.glGetUniformLocation(skyProgram, "uHdriToneMap")

        // Cache infinite studio floor grid uniforms
        uGridSnapOriginXZ = GLES30.glGetUniformLocation(infiniteGridProgram, "uSnapOriginXZ")
        uGridPlaneExtent = GLES30.glGetUniformLocation(infiniteGridProgram, "uPlaneExtent")
        uGridViewProj = GLES30.glGetUniformLocation(infiniteGridProgram, "uViewProj")
        uGridLightSpace = GLES30.glGetUniformLocation(infiniteGridProgram, "uLightSpaceMatrix")
        uGridCameraPos = GLES30.glGetUniformLocation(infiniteGridProgram, "uCameraPos")
        uGridScaleDist = GLES30.glGetUniformLocation(infiniteGridProgram, "uGridScaleDist")
        uGridLodCells = GLES30.glGetUniformLocation(infiniteGridProgram, "uGridLodCells")
        uGridLodWeights = GLES30.glGetUniformLocation(infiniteGridProgram, "uGridLodWeights")
        uGridBgColor = GLES30.glGetUniformLocation(infiniteGridProgram, "uBgColor")
        uGridHasShadowMap = GLES30.glGetUniformLocation(infiniteGridProgram, "uHasShadowMap")
        uGridShadowMap = GLES30.glGetUniformLocation(infiniteGridProgram, "uShadowMap")
        uGridShadowTexelSize = GLES30.glGetUniformLocation(infiniteGridProgram, "uShadowTexelSize")
        uGridSoftShadows = GLES30.glGetUniformLocation(infiniteGridProgram, "uSoftShadows")
        uGridShadowSoftness = GLES30.glGetUniformLocation(infiniteGridProgram, "uShadowSoftness")
        uGridGroundMode = GLES30.glGetUniformLocation(infiniteGridProgram, "uGroundMode")
        uGridShowGridLines = GLES30.glGetUniformLocation(infiniteGridProgram, "uShowGridLines")
        uGridFogEnabled = GLES30.glGetUniformLocation(infiniteGridProgram, "uFogEnabled")
        uGridFogColor = GLES30.glGetUniformLocation(infiniteGridProgram, "uFogColor")
        uGridSunColor = GLES30.glGetUniformLocation(infiniteGridProgram, "uSunColor")
        uGridShadowLightDir = GLES30.glGetUniformLocation(infiniteGridProgram, "uShadowLightDir")
        uGridHeightFogDensity = GLES30.glGetUniformLocation(infiniteGridProgram, "uHeightFogDensity")
        uGridHeightFogHeight = GLES30.glGetUniformLocation(infiniteGridProgram, "uHeightFogHeight")
        uGridHeightFogColor = GLES30.glGetUniformLocation(infiniteGridProgram, "uHeightFogColor")

        // Cache silhouette selection outline uniforms
        uOutlineModel = GLES30.glGetUniformLocation(outlineProgram, "uModel")
        uOutlineNormalMat = GLES30.glGetUniformLocation(outlineProgram, "uNormalMatrix")
        uOutlineView = GLES30.glGetUniformLocation(outlineProgram, "uView")
        uOutlineProj = GLES30.glGetUniformLocation(outlineProgram, "uProjection")
        uOutlineUseSkinning = GLES30.glGetUniformLocation(outlineProgram, "uUseSkinning")
        uOutlineViewportSize = GLES30.glGetUniformLocation(outlineProgram, "uViewportSize")
        uOutlinePx = GLES30.glGetUniformLocation(outlineProgram, "uOutlinePx")
        uOutlineColor = GLES30.glGetUniformLocation(outlineProgram, "uOutlineColor")

        // Cache shadow pass & instanced uniforms
        uShadowModel = GLES30.glGetUniformLocation(shadowProgram, "uModel")
        uShadowLightSpace = GLES30.glGetUniformLocation(shadowProgram, "uLightSpaceMatrix")
        uShadowUseSkinning = GLES30.glGetUniformLocation(shadowProgram, "uUseSkinning")
        uInstShadowLightSpace = if (instancedShadowProgram != 0) {
            GLES30.glGetUniformLocation(instancedShadowProgram, "uLightSpaceMatrix")
        } else {
            -1
        }
        instMeshUniforms = if (instancedMeshProgram != 0) InstancedMeshUniforms(instancedMeshProgram) else null

        // Cache mesh uniforms
        uModel = GLES30.glGetUniformLocation(meshProgram, "uModel")
        uNormalMatrix = GLES30.glGetUniformLocation(meshProgram, "uNormalMatrix")
        uView = GLES30.glGetUniformLocation(meshProgram, "uView")
        uProjection = GLES30.glGetUniformLocation(meshProgram, "uProjection")
        uLightSpaceMatrix = GLES30.glGetUniformLocation(meshProgram, "uLightSpaceMatrix")
        uCameraPos = GLES30.glGetUniformLocation(meshProgram, "uCameraPos")
        uBaseColor = GLES30.glGetUniformLocation(meshProgram, "uBaseColor")
        uRoughness = GLES30.glGetUniformLocation(meshProgram, "uRoughness")
        uMetallic = GLES30.glGetUniformLocation(meshProgram, "uMetallic")
        uOpacity = GLES30.glGetUniformLocation(meshProgram, "uOpacity")
        uSubsurface = GLES30.glGetUniformLocation(meshProgram, "uSubsurface")
        uEmissionColor = GLES30.glGetUniformLocation(meshProgram, "uEmissionColor")
        uEmissionStrength = GLES30.glGetUniformLocation(meshProgram, "uEmissionStrength")
        uUvScale = GLES30.glGetUniformLocation(meshProgram, "uUvScale")
        uNormalStrength = GLES30.glGetUniformLocation(meshProgram, "uNormalStrength")
        uHasTexture = GLES30.glGetUniformLocation(meshProgram, "uHasTexture")
        uTexture = GLES30.glGetUniformLocation(meshProgram, "uTexture")
        uHasMetallicMap = GLES30.glGetUniformLocation(meshProgram, "uHasMetallicMap")
        uMetallicMap = GLES30.glGetUniformLocation(meshProgram, "uMetallicMap")
        uHasRoughnessMap = GLES30.glGetUniformLocation(meshProgram, "uHasRoughnessMap")
        uRoughnessMap = GLES30.glGetUniformLocation(meshProgram, "uRoughnessMap")
        uHasNormalMap = GLES30.glGetUniformLocation(meshProgram, "uHasNormalMap")
        uNormalMap = GLES30.glGetUniformLocation(meshProgram, "uNormalMap")
        uHasReflectionMap = GLES30.glGetUniformLocation(meshProgram, "uHasReflectionMap")
        uReflectionMap = GLES30.glGetUniformLocation(meshProgram, "uReflectionMap")
        uFlipbookUvRect = GLES30.glGetUniformLocation(meshProgram, "uFlipbookUvRect")
        uHasEmissiveMask = GLES30.glGetUniformLocation(meshProgram, "uHasEmissiveMask")
        uEmissiveMaskTex = GLES30.glGetUniformLocation(meshProgram, "uEmissiveMaskTex")
        uEmissiveIntensity = GLES30.glGetUniformLocation(meshProgram, "uEmissiveIntensity")
        uAlphaCutoutEnabled = GLES30.glGetUniformLocation(meshProgram, "uAlphaCutoutEnabled")
        uAlphaCutoff = GLES30.glGetUniformLocation(meshProgram, "uAlphaCutoff")
        uHasShadowMap = GLES30.glGetUniformLocation(meshProgram, "uHasShadowMap")
        uShadowMap = GLES30.glGetUniformLocation(meshProgram, "uShadowMap")
        uShadowLightDir = GLES30.glGetUniformLocation(meshProgram, "uShadowLightDir")
        uShadowTexelSize = GLES30.glGetUniformLocation(meshProgram, "uShadowTexelSize")
        uSoftShadows = GLES30.glGetUniformLocation(meshProgram, "uSoftShadows")
        uShadowSoftness = GLES30.glGetUniformLocation(meshProgram, "uShadowSoftness")
        uGlassParams = GLES30.glGetUniformLocation(meshProgram, "uGlassParams")
        uRefractionTint = GLES30.glGetUniformLocation(meshProgram, "uRefractionTint")
        uFoliageWind = GLES30.glGetUniformLocation(meshProgram, "uFoliageWind")
        uFoliageTranslucency = GLES30.glGetUniformLocation(meshProgram, "uFoliageTranslucency")
        uHighQualityExport = GLES30.glGetUniformLocation(meshProgram, "uHighQualityExport")
        uTextureLodBias = GLES30.glGetUniformLocation(meshProgram, "uTextureLodBias")
        uShadingMode = GLES30.glGetUniformLocation(meshProgram, "uShadingMode")
        uUnlit = GLES30.glGetUniformLocation(meshProgram, "uUnlit")
        uIsSelected = GLES30.glGetUniformLocation(meshProgram, "uIsSelected")
        uUseVertexColors = GLES30.glGetUniformLocation(meshProgram, "uUseVertexColors")
        uGhostColor = GLES30.glGetUniformLocation(meshProgram, "uGhostColor")
        uGhostAlpha = GLES30.glGetUniformLocation(meshProgram, "uGhostAlpha")
        uChromaKeyMode = GLES30.glGetUniformLocation(meshProgram, "uChromaKeyMode")
        uChromaThreshold = GLES30.glGetUniformLocation(meshProgram, "uChromaThreshold")
        uEmissiveBoost = GLES30.glGetUniformLocation(meshProgram, "uEmissiveBoost")
        uFogEnabled = GLES30.glGetUniformLocation(meshProgram, "uFogEnabled")
        uFogDistance = GLES30.glGetUniformLocation(meshProgram, "uFogDistance")
        uFogOpacity = GLES30.glGetUniformLocation(meshProgram, "uFogOpacity")
        uFogColor = GLES30.glGetUniformLocation(meshProgram, "uFogColor")
        uExposure = GLES30.glGetUniformLocation(meshProgram, "uExposure")
        uSkyZenithLinear = GLES30.glGetUniformLocation(meshProgram, "uSkyZenithLinear")
        uSkyGroundLinear = GLES30.glGetUniformLocation(meshProgram, "uSkyGroundLinear")
        uRimWarmColor = GLES30.glGetUniformLocation(meshProgram, "uRimWarmColor")
        uRimWarmStrength = GLES30.glGetUniformLocation(meshProgram, "uRimWarmStrength")
        uWetness = GLES30.glGetUniformLocation(meshProgram, "uWetness")
        uObjectLightMask = GLES30.glGetUniformLocation(meshProgram, "uObjectLightMask")
        uHeightFogDensity = GLES30.glGetUniformLocation(meshProgram, "uHeightFogDensity")
        uHeightFogHeight = GLES30.glGetUniformLocation(meshProgram, "uHeightFogHeight")
        uHeightFogColor = GLES30.glGetUniformLocation(meshProgram, "uHeightFogColor")
        uBloomIntensity = GLES30.glGetUniformLocation(meshProgram, "uBloomIntensity")
        uToonSteps = GLES30.glGetUniformLocation(meshProgram, "uToonSteps")
        uToonOutlineWidth = GLES30.glGetUniformLocation(meshProgram, "uToonOutlineWidth")
        uToonRimStrength = GLES30.glGetUniformLocation(meshProgram, "uToonRimStrength")
        uToonSmoothFace = GLES30.glGetUniformLocation(meshProgram, "uToonSmoothFace")
        uGradeEnabled = GLES30.glGetUniformLocation(meshProgram, "uGradeEnabled")
        uGradeExposure = GLES30.glGetUniformLocation(meshProgram, "uGradeExposure")
        uGradeContrast = GLES30.glGetUniformLocation(meshProgram, "uGradeContrast")
        uGradeSaturation = GLES30.glGetUniformLocation(meshProgram, "uGradeSaturation")
        uGradeTemperature = GLES30.glGetUniformLocation(meshProgram, "uGradeTemperature")
        uUseSkinning = GLES30.glGetUniformLocation(meshProgram, "uUseSkinning")
        uWeightHeatmapBone = GLES30.glGetUniformLocation(meshProgram, "uWeightHeatmapBone")
        uLightCount = GLES30.glGetUniformLocation(meshProgram, "uLightCount")
        uLightPos = GLES30.glGetUniformLocation(meshProgram, "uLightPos")
        uLightDir = GLES30.glGetUniformLocation(meshProgram, "uLightDir")
        uLightColor = GLES30.glGetUniformLocation(meshProgram, "uLightColor")
        uLightIntensity = GLES30.glGetUniformLocation(meshProgram, "uLightIntensity")
        uLightRange = GLES30.glGetUniformLocation(meshProgram, "uLightRange")
        uLightSpotCos = GLES30.glGetUniformLocation(meshProgram, "uLightSpotCos")
        uLightType = GLES30.glGetUniformLocation(meshProgram, "uLightType")
        uLightMask = GLES30.glGetUniformLocation(meshProgram, "uLightMask")
        uProcPbrParams = GLES30.glGetUniformLocation(meshProgram, "uProcPbrParams")
        uProcPbrTint = GLES30.glGetUniformLocation(meshProgram, "uProcPbrTint")
        uProcPbrSecondary = GLES30.glGetUniformLocation(meshProgram, "uProcPbrSecondary")
        uSkinCoatParams = GLES30.glGetUniformLocation(meshProgram, "uSkinCoatParams")
        uSssColorAndFlag = GLES30.glGetUniformLocation(meshProgram, "uSssColorAndFlag")
        uHdriIblParams = GLES30.glGetUniformLocation(meshProgram, "uHdriIblParams")
        uSkyHorizonLinear = GLES30.glGetUniformLocation(meshProgram, "uSkyHorizonLinear")

        uLineViewProj = GLES30.glGetUniformLocation(lineProgram, "uViewProj")
        uLinePointSize = GLES30.glGetUniformLocation(lineProgram, "uPointSize")
        uLineIsPoint = GLES30.glGetUniformLocation(lineProgram, "uIsPoint")
        if (lightBeamProgram != 0) {
            uBeamModel = GLES30.glGetUniformLocation(lightBeamProgram, "uModel")
            uBeamNormalMat = GLES30.glGetUniformLocation(lightBeamProgram, "uNormalMatrix")
            uBeamView = GLES30.glGetUniformLocation(lightBeamProgram, "uView")
            uBeamProj = GLES30.glGetUniformLocation(lightBeamProgram, "uProjection")
            uBeamCameraPos = GLES30.glGetUniformLocation(lightBeamProgram, "uCameraPos")
            uBeamColor = GLES30.glGetUniformLocation(lightBeamProgram, "uBeamColor")
            uBeamIntensity = GLES30.glGetUniformLocation(lightBeamProgram, "uBeamIntensity")
            uBeamSoftness = GLES30.glGetUniformLocation(lightBeamProgram, "uBeamSoftness")
            uBeamTime = GLES30.glGetUniformLocation(lightBeamProgram, "uTime")
        }
        if (postClarityProgram != 0) {
            uPostSceneTex = GLES30.glGetUniformLocation(postClarityProgram, "uSceneTex")
            uPostTexelSize = GLES30.glGetUniformLocation(postClarityProgram, "uTexelSize")
            uPostOutTexelSize = GLES30.glGetUniformLocation(postClarityProgram, "uOutTexelSize")
            uPostScaleRatio = GLES30.glGetUniformLocation(postClarityProgram, "uScaleRatio")
            uPostSharpness = GLES30.glGetUniformLocation(postClarityProgram, "uSharpness")
            uPostDetailClarity = GLES30.glGetUniformLocation(postClarityProgram, "uDetailClarity")
            uPostCinemaTone = GLES30.glGetUniformLocation(postClarityProgram, "uCinemaTone")
            uPostGreenScreen = GLES30.glGetUniformLocation(postClarityProgram, "uGreenScreen")
            uPostBloomIntensity = GLES30.glGetUniformLocation(postClarityProgram, "uBloomIntensity")
            uPostVignetteStrength = GLES30.glGetUniformLocation(postClarityProgram, "uVignetteStrength")
            uPostGradeExposure = GLES30.glGetUniformLocation(postClarityProgram, "uGradeExposure")
            uPostGradeContrast = GLES30.glGetUniformLocation(postClarityProgram, "uGradeContrast")
            uPostGradeSaturation = GLES30.glGetUniformLocation(postClarityProgram, "uGradeSaturation")
            uPostGradeTemperature = GLES30.glGetUniformLocation(postClarityProgram, "uGradeTemperature")
            uPostToneMapMode = GLES30.glGetUniformLocation(postClarityProgram, "uToneMapMode")
            uPostImpactMode = GLES30.glGetUniformLocation(postClarityProgram, "uImpactMode")
            uPostImpactHitUv = GLES30.glGetUniformLocation(postClarityProgram, "uImpactHitUv")
            uPostImpactRadialLines = GLES30.glGetUniformLocation(postClarityProgram, "uImpactRadialLines")
            uPostImpactSafeMode = GLES30.glGetUniformLocation(postClarityProgram, "uImpactSafeMode")
        }
        if (vignetteOverlayProgram != 0) {
            uVigOverlayStrength = GLES30.glGetUniformLocation(vignetteOverlayProgram, "uVignetteStrength")
            uVigImpactMode = GLES30.glGetUniformLocation(vignetteOverlayProgram, "uImpactMode")
            uVigImpactHitUv = GLES30.glGetUniformLocation(vignetteOverlayProgram, "uImpactHitUv")
            uVigImpactRadialLines = GLES30.glGetUniformLocation(vignetteOverlayProgram, "uImpactRadialLines")
            uVigImpactSafeMode = GLES30.glGetUniformLocation(vignetteOverlayProgram, "uImpactSafeMode")
        }
        if (stylizedVfxProgram != 0) {
            uSvfxModel = GLES30.glGetUniformLocation(stylizedVfxProgram, "uModel")
            uSvfxNormalMatrix = GLES30.glGetUniformLocation(stylizedVfxProgram, "uNormalMatrix")
            uSvfxView = GLES30.glGetUniformLocation(stylizedVfxProgram, "uView")
            uSvfxProj = GLES30.glGetUniformLocation(stylizedVfxProgram, "uProjection")
            uSvfxCameraPos = GLES30.glGetUniformLocation(stylizedVfxProgram, "uCameraPos")
            uSvfxCoreColor = GLES30.glGetUniformLocation(stylizedVfxProgram, "uCoreColor")
            uSvfxMidColor = GLES30.glGetUniformLocation(stylizedVfxProgram, "uMidColor")
            uSvfxDeepColor = GLES30.glGetUniformLocation(stylizedVfxProgram, "uDeepColor")
            uSvfxOpacity = GLES30.glGetUniformLocation(stylizedVfxProgram, "uOpacity")
            uSvfxTime = GLES30.glGetUniformLocation(stylizedVfxProgram, "uTimeSeconds")
            uSvfxErosion = GLES30.glGetUniformLocation(stylizedVfxProgram, "uErosion")
            uSvfxScrollSpeed = GLES30.glGetUniformLocation(stylizedVfxProgram, "uScrollSpeed")
            uSvfxEdgeHardness = GLES30.glGetUniformLocation(stylizedVfxProgram, "uEdgeHardness")
            uSvfxDissolveProgress = GLES30.glGetUniformLocation(stylizedVfxProgram, "uDissolveProgress")
            uSvfxDissolveStart = GLES30.glGetUniformLocation(stylizedVfxProgram, "uDissolveStart")
            uSvfxBands = GLES30.glGetUniformLocation(stylizedVfxProgram, "uBands")
            uSvfxSelected = GLES30.glGetUniformLocation(stylizedVfxProgram, "uSelected")
            uSvfxGreenScreen = GLES30.glGetUniformLocation(stylizedVfxProgram, "uGreenScreen")
        }
        if (waterLakeProgram != 0) {
            uWaterModel = GLES30.glGetUniformLocation(waterLakeProgram, "uModel")
            uWaterView = GLES30.glGetUniformLocation(waterLakeProgram, "uView")
            uWaterProj = GLES30.glGetUniformLocation(waterLakeProgram, "uProjection")
            uWaterTime = GLES30.glGetUniformLocation(waterLakeProgram, "uTimeSeconds")
            uWaterWaveSpeed = GLES30.glGetUniformLocation(waterLakeProgram, "uWaveSpeed")
            uWaterWaveHeight = GLES30.glGetUniformLocation(waterLakeProgram, "uWaveHeight")
            uWaterCameraPos = GLES30.glGetUniformLocation(waterLakeProgram, "uCameraPos")
            uWaterDeepColor = GLES30.glGetUniformLocation(waterLakeProgram, "uDeepColor")
            uWaterShallowColor = GLES30.glGetUniformLocation(waterLakeProgram, "uShallowColor")
            uWaterSkyZenith = GLES30.glGetUniformLocation(waterLakeProgram, "uSkyZenithColor")
            uWaterSkyHorizon = GLES30.glGetUniformLocation(waterLakeProgram, "uSkyHorizonColor")
            uWaterSunColor = GLES30.glGetUniformLocation(waterLakeProgram, "uSunColor")
            uWaterSunDir = GLES30.glGetUniformLocation(waterLakeProgram, "uSunDir")
            uWaterFogEnabled = GLES30.glGetUniformLocation(waterLakeProgram, "uFogEnabled")
            uWaterFogColor = GLES30.glGetUniformLocation(waterLakeProgram, "uFogColor")
            uWaterFogDistance = GLES30.glGetUniformLocation(waterLakeProgram, "uFogDistance")
            uWaterFogOpacity = GLES30.glGetUniformLocation(waterLakeProgram, "uFogOpacity")
            uWaterSelected = GLES30.glGetUniformLocation(waterLakeProgram, "uSelected")
        }
        if (vfxParticleProgram != 0) {
            uVfxViewProj = GLES30.glGetUniformLocation(vfxParticleProgram, "uViewProj")
            uVfxCamRight = GLES30.glGetUniformLocation(vfxParticleProgram, "uCameraRight")
            uVfxCamUp = GLES30.glGetUniformLocation(vfxParticleProgram, "uCameraUp")
        }

        // Bind every PBR & shadow sampler uniform upfront to its own dedicated texture unit (0..5)
        if (meshProgram != 0) {
            GLES30.glUseProgram(meshProgram)
            GLES30.glUniform1i(uTexture, 0)
            GLES30.glUniform1i(uMetallicMap, 1)
            GLES30.glUniform1i(uRoughnessMap, 2)
            GLES30.glUniform1i(uNormalMap, 3)
            GLES30.glUniform1i(uShadowMap, 4)
            GLES30.glUniform1i(uReflectionMap, 5)
            if (uEmissiveMaskTex >= 0) GLES30.glUniform1i(uEmissiveMaskTex, 6)
            GLES30.glUseProgram(0)
        }
        val instU = instMeshUniforms
        if (instancedMeshProgram != 0 && instU != null) {
            GLES30.glUseProgram(instancedMeshProgram)
            GLES30.glUniform1i(instU.uTexture, 0)
            GLES30.glUniform1i(instU.uMetallicMap, 1)
            GLES30.glUniform1i(instU.uRoughnessMap, 2)
            GLES30.glUniform1i(instU.uNormalMap, 3)
            GLES30.glUniform1i(instU.uShadowMap, 4)
            GLES30.glUniform1i(instU.uReflectionMap, 5)
            if (instU.uEmissiveMaskTex >= 0) GLES30.glUniform1i(instU.uEmissiveMaskTex, 6)
            GLES30.glUseProgram(0)
        }

        textureManager.initGl()
        initSkyVao()
        initStaticGridVao()
        initVfxParticleBuffers()
        shadowPass.initShadowMapFbo(exportHighQuality, exportShadowMapTarget, isLowRamDevice)
        ssaoPass.initPrograms()
        cameraPipPass.initPrograms()

        val dynBuf = IntArray(3)
        GLES30.glGenBuffers(3, dynBuf, 0)
        dynamicLineVbo = dynBuf[0]
        instanceMatrixVbo = dynBuf[1]
        bonePaletteUbo = dynBuf[2]
        instanceMatrixVboCapacityBytes = 0

        // Bind 128-bone std140 UBO block ("BonePalette") to binding point 0 across all skinned shaders
        if (bonePaletteUbo != 0) {
            GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, bonePaletteUbo)
            GLES30.glBufferData(
                GLES30.GL_UNIFORM_BUFFER,
                SkeletonData.MAX_BONES * 16 * 4,
                null,
                GLES30.GL_DYNAMIC_DRAW
            )
            GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, 0, bonePaletteUbo)
            GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, 0)
        }
        for (prog in intArrayOf(meshProgram, shadowProgram, outlineProgram)) {
            if (prog != 0) {
                val blockIdx = GLES30.glGetUniformBlockIndex(prog, "BonePalette")
                if (blockIdx != GLES30.GL_INVALID_INDEX) {
                    GLES30.glUniformBlockBinding(prog, blockIdx, 0)
                }
            }
        }

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthFunc(GLES30.GL_LEQUAL)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        initialized = true
    }

    private fun initSkyVao() {
        val skyTri = floatArrayOf(
            -1.0f, -1.0f,
             3.0f, -1.0f,
            -1.0f,  3.0f
        )
        val buf = allocateDirectFloatBuffer(skyTri.size).apply { put(skyTri); position(0) }
        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        skyVao = vaoArr[0]
        skyVbo = vboArr[0]
        GLES30.glBindVertexArray(skyVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, skyVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, skyTri.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun initVfxParticleBuffers() {
        val quad = floatArrayOf(
            -1f, -1f,  1f, -1f,  1f,  1f,
            -1f, -1f,  1f,  1f, -1f,  1f
        )
        val quadBuf = allocateDirectFloatBuffer(quad.size).apply { put(quad); position(0) }
        val vaoArr = IntArray(1)
        val vboArr = IntArray(2)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(2, vboArr, 0)
        vfxVao = vaoArr[0]
        vfxQuadVbo = vboArr[0]
        vfxInstanceVbo = vboArr[1]

        GLES30.glBindVertexArray(vfxVao)
        // Location 0: billboard corner vec2
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vfxQuadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, quadBuf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)

        // Pre-allocate dynamic instance VBO for max 2,000 particles * 32 bytes = 64 KB
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vfxInstanceVbo)
        GLES30.glBufferData(
            GLES30.GL_ARRAY_BUFFER,
            NativeVfxBridge.MAX_TOTAL_PARTICLES * NativeVfxBridge.BYTES_PER_PARTICLE,
            null,
            GLES30.GL_DYNAMIC_DRAW
        )
        val stride = NativeVfxBridge.BYTES_PER_PARTICLE
        // Location 1: vec4 (px, py, pz, size)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glVertexAttribDivisor(1, 1)
        // Location 2: vec4 (r, g, b, a)
        GLES30.glEnableVertexAttribArray(2)
        GLES30.glVertexAttribPointer(2, 4, GLES30.GL_FLOAT, false, stride, 16)
        GLES30.glVertexAttribDivisor(2, 1)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun releaseExportFbos() {
        if (exportMsaaFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(exportMsaaFbo), 0)
        if (exportMsaaColorRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(exportMsaaColorRb), 0)
        if (exportMsaaDepthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(exportMsaaDepthRb), 0)
        if (exportResolveFbo != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(exportResolveFbo), 0)
        if (exportResolveTex != 0) GLES30.glDeleteTextures(1, intArrayOf(exportResolveTex), 0)
        if (exportResolveDepthRb != 0) GLES30.glDeleteRenderbuffers(1, intArrayOf(exportResolveDepthRb), 0)
        exportMsaaFbo = 0
        exportMsaaColorRb = 0
        exportMsaaDepthRb = 0
        exportResolveFbo = 0
        exportResolveTex = 0
        exportResolveDepthRb = 0
        exportRenderW = 0
        exportRenderH = 0
        exportUseMsaa = false
        exportFboReady = false
    }

    /**
     * Allocates (or reuses) a 4K-capable offscreen 4x MSAA + up to 2.0x Supersampled FBO and resolve texture
     * for razor-sharp 720p (2.5K internal), 1080p (4K internal), 2K (4K internal), and native 4K UHD export.
     */
    private fun ensureExportFbos(outWidth: Int, outHeight: Int): Boolean {
        if (!exportHighQuality || postClarityProgram == 0 || skyVao == 0) return false
        val maxTexArr = IntArray(1)
        val maxRbArr = IntArray(1)
        val maxSamplesArr = IntArray(1)
        GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maxTexArr, 0)
        GLES30.glGetIntegerv(GLES30.GL_MAX_RENDERBUFFER_SIZE, maxRbArr, 0)
        GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, maxSamplesArr, 0)

        val gpuCap = minOf(
            maxTexArr[0].coerceAtLeast(1024),
            maxRbArr[0].coerceAtLeast(1024),
            MAX_EXPORT_FBO_DIM
        )
        val (primaryW, primaryH) = computeExportInternalResolution(outWidth, outHeight, exportSupersampleScale, gpuCap)
        if (exportFboReady && exportRenderW == primaryW && exportRenderH == primaryH) {
            return true
        }

        val fallbackW = ((outWidth.coerceAtMost(gpuCap) / 2) * 2).coerceAtLeast(64)
        val fallbackH = ((outHeight.coerceAtMost(gpuCap) / 2) * 2).coerceAtLeast(64)
        val sizeCandidates = buildList {
            add(primaryW to primaryH)
            if (fallbackW != primaryW || fallbackH != primaryH) {
                add(fallbackW to fallbackH)
            }
        }

        for ((targetW, targetH) in sizeCandidates) {
            releaseExportFbos()

            // 1. Resolve texture FBO (receives MSAA blit or direct supersampled draw)
            val resolveFboArr = IntArray(1)
            val resolveTexArr = IntArray(1)
            GLES30.glGenFramebuffers(1, resolveFboArr, 0)
            GLES30.glGenTextures(1, resolveTexArr, 0)
            exportResolveFbo = resolveFboArr[0]
            exportResolveTex = resolveTexArr[0]
            if (exportResolveFbo == 0 || exportResolveTex == 0) {
                releaseExportFbos()
                continue
            }

            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, exportResolveTex)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                targetW, targetH, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, exportResolveFbo)
            GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, exportResolveTex, 0
            )
            if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                releaseExportFbos()
                continue
            }

            // 2. Try 4x MSAA (with automatic 2x MSAA step-down for very large 4K tile memory budgets)
            val desiredSamples = minOf(4, maxSamplesArr[0].coerceAtLeast(0))
            if (desiredSamples >= 2) {
                val msaaFboArr = IntArray(1)
                val msaaRbs = IntArray(2)
                GLES30.glGenFramebuffers(1, msaaFboArr, 0)
                GLES30.glGenRenderbuffers(2, msaaRbs, 0)
                exportMsaaFbo = msaaFboArr[0]
                exportMsaaColorRb = msaaRbs[0]
                exportMsaaDepthRb = msaaRbs[1]

                fun tryMsaa(samples: Int, depthFormat: Int): Boolean {
                    // Drain any prior GL error before checking allocation status
                    while (GLES30.glGetError() != GLES30.GL_NO_ERROR) {}
                    GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, exportMsaaColorRb)
                    GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, GLES30.GL_RGBA8, targetW, targetH)
                    if (GLES30.glGetError() != GLES30.GL_NO_ERROR) return false
                    GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, exportMsaaDepthRb)
                    GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, samples, depthFormat, targetW, targetH)
                    if (GLES30.glGetError() != GLES30.GL_NO_ERROR) return false
                    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, exportMsaaFbo)
                    GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, exportMsaaColorRb)
                    GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, exportMsaaDepthRb)
                    return GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE
                }

                exportUseMsaa = tryMsaa(desiredSamples, GLES30.GL_DEPTH_COMPONENT24) ||
                    tryMsaa(desiredSamples, GLES30.GL_DEPTH_COMPONENT16) ||
                    (desiredSamples > 2 && tryMsaa(2, GLES30.GL_DEPTH_COMPONENT24)) ||
                    (desiredSamples > 2 && tryMsaa(2, GLES30.GL_DEPTH_COMPONENT16))

                if (!exportUseMsaa) {
                    GLES30.glDeleteFramebuffers(1, intArrayOf(exportMsaaFbo), 0)
                    GLES30.glDeleteRenderbuffers(2, intArrayOf(exportMsaaColorRb, exportMsaaDepthRb), 0)
                    exportMsaaFbo = 0
                    exportMsaaColorRb = 0
                    exportMsaaDepthRb = 0
                }
            }

            // 3. Single-sample SSAA + FXAA-lite + Lanczos depth RBO fallback if GPU rejected MSAA
            if (!exportUseMsaa) {
                val depthRbArr = IntArray(1)
                GLES30.glGenRenderbuffers(1, depthRbArr, 0)
                exportResolveDepthRb = depthRbArr[0]
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, exportResolveFbo)
                GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, exportResolveDepthRb)
                GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, targetW, targetH)
                GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, exportResolveDepthRb)
                if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                    GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT16, targetW, targetH)
                    if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                        releaseExportFbos()
                        continue
                    }
                }
            }

            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, 0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            exportRenderW = targetW
            exportRenderH = targetH
            exportFboReady = true
            return true
        }
        return false
    }

    private fun resolveAndApplyClarityPostPass(
        outWidth: Int,
        outHeight: Int,
        greenScreenEnabled: Boolean,
        bloomIntensity: Float,
        vignetteStrength: Float,
        colorGrading: ColorGradingConfig = ColorGradingConfig(),
        toneMapMode: ToneMapMode = ToneMapMode.AGX,
        skipMsaaBlit: Boolean = false,
        impactMode: Int = 0,
        impactHitX: Float = 0.5f,
        impactHitY: Float = 0.5f,
        impactRadialLines: Boolean = true,
        impactSafeMode: Boolean = false
    ) {
        if (exportUseMsaa && !skipMsaaBlit) {
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, exportMsaaFbo)
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, exportResolveFbo)
            GLES30.glBlitFramebuffer(
                0, 0, exportRenderW, exportRenderH,
                0, 0, exportRenderW, exportRenderH,
                GLES30.GL_COLOR_BUFFER_BIT,
                GLES30.GL_LINEAR
            )
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        GLES30.glViewport(0, 0, outWidth, outHeight)
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(false)

        val scaleRatio = (exportRenderW.toFloat() / outWidth.coerceAtLeast(1).toFloat()).coerceIn(1.0f, 2.5f)
        val effGrade = colorGrading.effective(greenScreenEnabled)
        GLES30.glUseProgram(postClarityProgram)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, exportResolveTex)
        GLES30.glUniform1i(uPostSceneTex, 0)
        GLES30.glUniform2f(uPostTexelSize, 1f / exportRenderW.toFloat(), 1f / exportRenderH.toFloat())
        GLES30.glUniform2f(uPostOutTexelSize, 1f / outWidth.coerceAtLeast(1).toFloat(), 1f / outHeight.coerceAtLeast(1).toFloat())
        GLES30.glUniform1f(uPostScaleRatio, scaleRatio)
        GLES30.glUniform1f(uPostSharpness, exportSharpness.coerceIn(0f, 1.0f))
        GLES30.glUniform1f(uPostDetailClarity, exportDetailClarity.coerceIn(0f, 1.0f))
        GLES30.glUniform1i(uPostCinemaTone, 0)
        GLES30.glUniform1i(uPostGreenScreen, if (greenScreenEnabled) 1 else 0)
        GLES30.glUniform1f(uPostBloomIntensity, if (greenScreenEnabled) 0f else bloomIntensity.coerceIn(0f, 1f))
        GLES30.glUniform1f(uPostVignetteStrength, if (greenScreenEnabled) 0f else vignetteStrength.coerceIn(0f, 1f))
        GLES30.glUniform1f(uPostGradeExposure, effGrade.exposure)
        GLES30.glUniform1f(uPostGradeContrast, effGrade.contrast)
        GLES30.glUniform1f(uPostGradeSaturation, effGrade.saturation)
        GLES30.glUniform1f(uPostGradeTemperature, effGrade.temperature)
        GLES30.glUniform1i(uPostToneMapMode, if (greenScreenEnabled) ToneMapMode.NEUTRAL.shaderId else toneMapMode.shaderId)
        val effImpact = if (greenScreenEnabled) 0 else impactMode
        if (uPostImpactMode >= 0) GLES30.glUniform1i(uPostImpactMode, effImpact)
        if (uPostImpactHitUv >= 0) GLES30.glUniform2f(uPostImpactHitUv, impactHitX, impactHitY)
        if (uPostImpactRadialLines >= 0) GLES30.glUniform1i(uPostImpactRadialLines, if (impactRadialLines) 1 else 0)
        if (uPostImpactSafeMode >= 0) GLES30.glUniform1i(uPostImpactSafeMode, if (impactSafeMode) 1 else 0)

        GLES30.glBindVertexArray(skyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)

        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
    }

    fun releaseGl() {
        if (!initialized) return
        releaseExportFbos()
        gpuMeshCache.values.forEach { it.release() }
        gpuMeshCache.clear()
        if (skyVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(skyVbo), 0)
        if (skyVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(skyVao), 0)
        if (gridVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(gridVbo), 0)
        if (gridVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(gridVao), 0)
        if (vfxQuadVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vfxQuadVbo), 0)
        if (vfxInstanceVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(vfxInstanceVbo), 0)
        if (vfxVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(vfxVao), 0)
        if (dynamicLineVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(dynamicLineVbo), 0)
        if (instanceMatrixVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(instanceMatrixVbo), 0)
        if (bonePaletteUbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(bonePaletteUbo), 0)
        shadowPass.release()
        ssaoPass.release()
        cameraPipPass.release()
        textureManager.release()
        if (skyProgram != 0) GLES30.glDeleteProgram(skyProgram)
        if (infiniteGridProgram != 0) GLES30.glDeleteProgram(infiniteGridProgram)
        if (outlineProgram != 0) GLES30.glDeleteProgram(outlineProgram)
        if (shadowProgram != 0) GLES30.glDeleteProgram(shadowProgram)
        if (instancedShadowProgram != 0) GLES30.glDeleteProgram(instancedShadowProgram)
        if (meshProgram != 0) GLES30.glDeleteProgram(meshProgram)
        if (instancedMeshProgram != 0) GLES30.glDeleteProgram(instancedMeshProgram)
        if (lineProgram != 0) GLES30.glDeleteProgram(lineProgram)
        if (lightBeamProgram != 0) GLES30.glDeleteProgram(lightBeamProgram)
        if (waterLakeProgram != 0) GLES30.glDeleteProgram(waterLakeProgram)
        if (vfxParticleProgram != 0) GLES30.glDeleteProgram(vfxParticleProgram)
        if (stylizedVfxProgram != 0) GLES30.glDeleteProgram(stylizedVfxProgram)
        if (vignetteOverlayProgram != 0) GLES30.glDeleteProgram(vignetteOverlayProgram)
        if (postClarityProgram != 0) GLES30.glDeleteProgram(postClarityProgram)
        skyVao = 0
        skyVbo = 0
        gridVao = 0
        gridVbo = 0
        vfxVao = 0
        vfxQuadVbo = 0
        vfxInstanceVbo = 0
        dynamicLineVbo = 0
        dynamicLineVboCapacityBytes = 0
        instanceMatrixVbo = 0
        instanceMatrixVboCapacityBytes = 0
        bonePaletteUbo = 0
        meshSignatureCache.clear()
        localSphereCache.clear()
        cachedEvalSnapshot = null
        frameSkinPaletteCache.clear()
        skinPalettePoolCursor = 0
        lastEmittedGizmoLabels = null
        onionSkinTargets.clear()
        resetCpuRenderPools()
        skyProgram = 0
        infiniteGridProgram = 0
        outlineProgram = 0
        shadowProgram = 0
        instancedShadowProgram = 0
        meshProgram = 0
        instancedMeshProgram = 0
        uInstShadowLightSpace = -1
        instMeshUniforms = null
        lineProgram = 0
        lightBeamProgram = 0
        waterLakeProgram = 0
        vfxParticleProgram = 0
        stylizedVfxProgram = 0
        vignetteOverlayProgram = 0
        postClarityProgram = 0
        initialized = false
    }

    /**
     * Releases all CPU-side reusable object pools, cached instancing plans, and scratch arrays
     * so scene swaps and [releaseGl] retain zero stale [SceneNode]/[MeshData] references.
     */
    internal fun resetCpuRenderPools() {
        opaqueDraws.clear()
        transparentDraws.clear()
        waterDraws.clear()
        stylizedVfxDraws.clear()
        lightBeamDraws.clear()
        particleDraws.clear()
        visibleOpaqueDraws.clear()
        meshDrawEntryPool.clear()
        meshDrawEntryPoolCursor = 0
        lastPoolSceneNodesRef = null
        allClothDraws.clear()
        charGarmentsScratch.clear()
        charGarmentsByChar.clear()
        for (i in 0 until charGarmentGroupPool.size) charGarmentGroupPool[i].clear()
        charGarmentGroupPool.clear()
        clothCapsuleCache.clear()
        clothLayerWorldPosBuffer = emptyFloatArray
        instancedActiveCandidates.clear()
        instancedCandidatePool.clear()
        instancedPlanWorkspace.clear()
        materialSignatureCache.clear()
        cachedSolidPlan = null
        cachedSolidPlanNodesRef = null
        cachedSolidPlanEvalRef = null
        cachedSolidPlanSelectedId = null
        cachedSolidPlanVisibleCount = -1
        cachedSolidPlanVisibleIdsHash = 0
        batchCullCap = 0
        batchCullCandidateIdx = IntArray(0)
        batchCullPos = emptyFloatArray
        batchCullRot = emptyFloatArray
        batchCullScale = emptyFloatArray
        batchCullBounds = emptyFloatArray
        batchCullWorldMats = emptyFloatArray
        batchCullLodState = ByteArray(0)
        lastBatchCullUsedNativePath = false
    }

    internal fun acquireDrawEntryForPool(
        node: SceneNode,
        state: EvaluatedNodeState,
        mesh: MeshData,
        distSq: Float
    ): MeshDrawEntry {
        val idx = meshDrawEntryPoolCursor++
        return if (idx < meshDrawEntryPool.size) {
            val recycled = meshDrawEntryPool[idx]
            recycled.reset(node, state, mesh, distSq)
            recycled
        } else {
            MeshDrawEntry(node, state, mesh, distSq).also { meshDrawEntryPool.add(it) }
        }
    }

    internal fun beginFramePoolReset(sceneNodes: List<SceneNode>) {
        if (lastPoolSceneNodesRef !== sceneNodes) {
            // Scene changed: drop stale references in pooled entries before reusing slots
            meshDrawEntryPool.clear()
            instancedCandidatePool.clear()
            instancedActiveCandidates.clear()
            materialSignatureCache.clear()
            cachedSolidPlan = null
            cachedSolidPlanNodesRef = null
            cachedSolidPlanEvalRef = null
            lastPoolSceneNodesRef = sceneNodes
        }
        meshDrawEntryPoolCursor = 0
    }

    internal fun getMeshDrawEntryPoolSizeForTest(): Int = meshDrawEntryPool.size
    internal fun getClothWorldPosBufferSizeForTest(): Int = clothLayerWorldPosBuffer.size
    internal fun getInstancedCandidatePoolSizeForTest(): Int = instancedCandidatePool.size
    internal fun getLastBatchCullUsedFastPathForTest(): Boolean = lastBatchCullUsedNativePath
    internal fun setFrustumForTest(viewProj: FloatArray) {
        frustumCuller.updateFromViewProj(viewProj)
    }

    private fun ensureBatchCullScratch(needed: Int) {
        if (batchCullCap >= needed) return
        val newCap = maxOf(needed, batchCullCap * 2, 64)
        batchCullCap = newCap
        batchCullCandidateIdx = IntArray(newCap)
        batchCullPos = FloatArray(newCap * 3)
        batchCullRot = FloatArray(newCap * 3)
        batchCullScale = FloatArray(newCap * 3)
        batchCullBounds = FloatArray(newCap * 6)
        batchCullWorldMats = FloatArray(newCap * 16)
        batchCullLodState = ByteArray(newCap)
    }

    private fun getOrComputeLocalBounds10(mesh: MeshData): FloatArray {
        var bounds = localSphereCache[mesh.version]
        if (bounds == null) {
            val verts = mesh.vertices
            var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY; var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY; var maxZ = Float.NEGATIVE_INFINITY
            var i = 0
            while (i + 2 < verts.size) {
                val x = verts[i]; val y = verts[i + 1]; val z = verts[i + 2]
                if (x < minX) minX = x; if (x > maxX) maxX = x
                if (y < minY) minY = y; if (y > maxY) maxY = y
                if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
                i += 3
            }
            if (!minX.isFinite()) {
                minX = -1f; minY = -1f; minZ = -1f; maxX = 1f; maxY = 1f; maxZ = 1f
            }
            val cx = (minX + maxX) * 0.5f
            val cy = (minY + maxY) * 0.5f
            val cz = (minZ + maxZ) * 0.5f
            val dx = (maxX - minX) * 0.5f
            val dy = (maxY - minY) * 0.5f
            val dz = (maxZ - minZ) * 0.5f
            val radius = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(0.25f)
            bounds = floatArrayOf(cx, cy, cz, radius, minX, minY, minZ, maxX, maxY, maxZ)
            localSphereCache[mesh.version] = bounds
        }
        return bounds
    }

    /**
     * Reusable zero-GC world-space cloth shell transform for multi-layer garments.
     * Skips completely for single-layer cloth; writes inline into [clothLayerWorldPosBuffer] with zero Vec3 allocations.
     */
    internal fun transformClothPositionsToWorldReusable(
        worldMatrix: FloatArray,
        localPositions: FloatArray,
        vertexCount: Int
    ): FloatArray {
        val needed = vertexCount * 3
        if (clothLayerWorldPosBuffer.size < needed) {
            clothLayerWorldPosBuffer = FloatArray(needed)
        }
        val dst = clothLayerWorldPosBuffer
        val m0 = worldMatrix[0]; val m1 = worldMatrix[1]; val m2 = worldMatrix[2]
        val m4 = worldMatrix[4]; val m5 = worldMatrix[5]; val m6 = worldMatrix[6]
        val m8 = worldMatrix[8]; val m9 = worldMatrix[9]; val m10 = worldMatrix[10]
        val m12 = worldMatrix[12]; val m13 = worldMatrix[13]; val m14 = worldMatrix[14]
        var o = 0
        for (v in 0 until vertexCount) {
            val lx = localPositions[o]
            val ly = localPositions[o + 1]
            val lz = localPositions[o + 2]
            dst[o] = m0 * lx + m4 * ly + m8 * lz + m12
            dst[o + 1] = m1 * lx + m5 * ly + m9 * lz + m13
            dst[o + 2] = m2 * lx + m6 * ly + m10 * lz + m14
            o += 3
        }
        return dst
    }

    /**
     * Batch frustum culling + 80m/400m Distance-LOD pass used by [renderSceneFrame] (and testable on JVM).
     * When `>= 32` root static candidates are present, dispatches a single C++17 NEON
     * [com.example.engine.model.NativeTurboV2Bridge.transformBoundsAndLod] call (with exact Kotlin fallback).
     */
    internal fun cullOpaqueDrawsIntoVisible(
        sourceOpaque: List<MeshDrawEntry>,
        outVisible: ArrayList<MeshDrawEntry>,
        camPos: Vec3,
        selectedNodeId: String?,
        forExport: Boolean
    ): Int {
        outVisible.clear()
        val n = sourceOpaque.size
        if (n == 0) {
            lastBatchCullUsedNativePath = false
            return 0
        }
        var culledThisFrame = 0
        if (!forExport && n >= 32 && frustumCuller.isValid()) {
            ensureBatchCullScratch(n)
            var batchCount = 0
            var batchUniformFarCull = -1f
            var batchMixedFarCull = false
            for (i in 0 until n) {
                val entry = sourceOpaque[i]
                val node = entry.node
                val isSelected = node.id == selectedNodeId
                val isRootStaticBatchCandidate = !isSelected &&
                    node.parentId == null &&
                    node.skeleton == null &&
                    node.cloth == null &&
                    node.mediaPlane == null &&
                    (node.lodDistance <= 0f || node.lodDistance == 80f)
                if (isRootStaticBatchCandidate) {
                    val fc = if (node.cullDistance > 0f) node.cullDistance else 0f
                    if (batchCount == 0) {
                        batchUniformFarCull = fc
                    } else if (fc != batchUniformFarCull) {
                        batchMixedFarCull = true
                    }
                    if (!batchMixedFarCull) {
                        batchCullCandidateIdx[batchCount] = i
                        val p3 = batchCount * 3
                        val tf = entry.state.transform
                        batchCullPos[p3] = tf.position.x
                        batchCullPos[p3 + 1] = tf.position.y
                        batchCullPos[p3 + 2] = tf.position.z
                        batchCullRot[p3] = tf.rotation.x
                        batchCullRot[p3 + 1] = tf.rotation.y
                        batchCullRot[p3 + 2] = tf.rotation.z
                        batchCullScale[p3] = tf.scale.x
                        batchCullScale[p3 + 1] = tf.scale.y
                        batchCullScale[p3 + 2] = tf.scale.z
                        val b10 = getOrComputeLocalBounds10(entry.mesh)
                        val b6 = batchCount * 6
                        batchCullBounds[b6] = b10[4] - 0.05f
                        batchCullBounds[b6 + 1] = b10[5] - 0.05f
                        batchCullBounds[b6 + 2] = b10[6] - 0.05f
                        batchCullBounds[b6 + 3] = b10[7] + 0.05f
                        batchCullBounds[b6 + 4] = b10[8] + 0.05f
                        batchCullBounds[b6 + 5] = b10[9] + 0.05f
                        batchCount++
                    }
                }
            }
            if (!batchMixedFarCull && batchCount >= 32) {
                frustumCuller.copyAllPlanes(batchCullPlanes24)
                com.example.engine.model.NativeTurboV2Bridge.transformBoundsAndLod(
                    count = batchCount,
                    positions = batchCullPos,
                    rotationsDeg = batchCullRot,
                    scales = batchCullScale,
                    localBoundsMinMax = batchCullBounds,
                    frustumPlanes24 = batchCullPlanes24,
                    camX = camPos.x,
                    camY = camPos.y,
                    camZ = camPos.z,
                    lodDistanceM = 80f,
                    farCullDistanceM = batchUniformFarCull,
                    outWorldMats = batchCullWorldMats,
                    outLodState = batchCullLodState
                )
                lastBatchCullUsedNativePath = true
                var batchCursor = 0
                for (i in 0 until n) {
                    val entry = sourceOpaque[i]
                    if (batchCursor < batchCount && batchCullCandidateIdx[batchCursor] == i) {
                        val lod = batchCullLodState[batchCursor++]
                        entry.lodState = lod
                        if (lod == com.example.engine.model.NativeTurboV2Bridge.LOD_CULLED) {
                            culledThisFrame++
                        } else {
                            outVisible.add(entry)
                        }
                    } else {
                        val isSelected = entry.node.id == selectedNodeId
                        if (!isSelected && entry.node.cullDistance > 0f && !isEntryWithinDistance(entry, camPos)) {
                            culledThisFrame++
                            continue
                        }
                        val isCullCandidate = !isSelected &&
                            entry.node.skeleton == null &&
                            entry.node.cloth == null &&
                            entry.node.mediaPlane == null
                        if (isCullCandidate && !isEntryInFrustum(entry)) {
                            culledThisFrame++
                            continue
                        }
                        outVisible.add(entry)
                    }
                }
                return culledThisFrame
            }
        }
        lastBatchCullUsedNativePath = false
        for (i in 0 until n) {
            val entry = sourceOpaque[i]
            val isSelected = !forExport && entry.node.id == selectedNodeId
            if (!isSelected && entry.node.cullDistance > 0f && !isEntryWithinDistance(entry, camPos)) {
                culledThisFrame++
                continue
            }
            val isCullCandidate = !forExport &&
                !isSelected &&
                entry.node.skeleton == null &&
                entry.node.cloth == null &&
                entry.node.mediaPlane == null
            if (isCullCandidate && !isEntryInFrustum(entry)) {
                culledThisFrame++
                continue
            }
            outVisible.add(entry)
        }
        return culledThisFrame
    }

    override fun onSurfaceCreated(gl: GL10?, eglConfig: EGLConfig?) {
        gpuMeshCache.clear()
        textureManager.resetOnContextLost()
        shadowPass.resetOnContextLost()
        ssaoPass.resetOnContextLost()
        cameraPipPass.resetOnContextLost()
        exportMsaaFbo = 0
        exportMsaaColorRb = 0
        exportMsaaDepthRb = 0
        exportResolveFbo = 0
        exportResolveTex = 0
        exportResolveDepthRb = 0
        exportRenderW = 0
        exportRenderH = 0
        exportUseMsaa = false
        exportFboReady = false
        skyVao = 0
        skyVbo = 0
        gridVao = 0
        gridVbo = 0
        dynamicLineVbo = 0
        dynamicLineVboCapacityBytes = 0
        instanceMatrixVbo = 0
        instanceMatrixVboCapacityBytes = 0
        meshSignatureCache.clear()
        cachedEvalSnapshot = null
        frameSkinPaletteCache.clear()
        skinPalettePoolCursor = 0
        lastEmittedGizmoLabels = null
        skyProgram = 0
        infiniteGridProgram = 0
        outlineProgram = 0
        shadowProgram = 0
        instancedShadowProgram = 0
        meshProgram = 0
        instancedMeshProgram = 0
        uInstShadowLightSpace = -1
        instMeshUniforms = null
        lineProgram = 0
        stylizedVfxProgram = 0
        postClarityProgram = 0
        fpsWindowStartNs = 0L
        lastFrameDrawNs = 0L
        fpsFrameAcc = 0
        localSphereCache.clear()
        resetCpuRenderPools()
        adaptivePerf.reset()
        lastCulledCount = 0
        initialized = false
        initGl()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        picker.viewportW = viewportW
        picker.viewportH = viewportH
        GLES30.glViewport(0, 0, viewportW, viewportH)
    }

    override fun onDrawFrame(gl: GL10?) {
        val cfg = config
        val activeFrame = cfg.liveFrameProvider?.invoke() ?: cfg.scene.timeline.currentFrame
        val frameBits = activeFrame.toRawBits()
        val snap = cachedEvalSnapshot
        val evaluated = if (snap != null &&
            snap.nodes === cfg.scene.nodes &&
            snap.timeline === cfg.scene.timeline &&
            snap.audioTrack === cfg.scene.audioTrack &&
            snap.hiddenLayers === cfg.scene.hiddenLayers &&
            snap.frameBits == frameBits
        ) {
            snap.evaluated
        } else {
            val fresh = AnimationEvaluator.evaluate(cfg.scene, activeFrame)
            cachedEvalSnapshot = CachedEvalSnapshot(
                nodes = cfg.scene.nodes,
                timeline = cfg.scene.timeline,
                audioTrack = cfg.scene.audioTrack,
                hiddenLayers = cfg.scene.hiddenLayers,
                frameBits = frameBits,
                evaluated = fresh
            )
            fresh
        }
        val frameStartNs = System.nanoTime()
        renderSceneFrame(
            width = viewportW,
            height = viewportH,
            cfg = cfg,
            evaluated = evaluated,
            forExport = false,
            activeFrame = activeFrame
        )
        val frameElapsedMs = (System.nanoTime() - frameStartNs) / 1_000_000.0f
        adaptivePerf.recordFrameTimeMs(frameElapsedMs, forExport = false)
        sampleFps(cfg)
    }

    val currentAdaptiveRenderScale: Float
        get() = adaptivePerf.effectiveRenderScale(forExport = false)

    val lastFrameCulledMeshCount: Int
        get() = lastCulledCount

    private fun sampleFps(cfg: RenderConfig) {
        val cb = cfg.onFpsSample ?: return
        val now = System.nanoTime()
        val frameGapNs = if (lastFrameDrawNs == 0L) 0L else (now - lastFrameDrawNs)
        lastFrameDrawNs = now
        if (frameGapNs > 250_000_000L) {
            fpsWindowStartNs = now
            fpsFrameAcc = 0
            return
        }
        if (fpsWindowStartNs == 0L) {
            fpsWindowStartNs = now
            fpsFrameAcc = 0
            return
        }
        fpsFrameAcc++
        val elapsedNs = now - fpsWindowStartNs
        if (elapsedNs >= 600_000_000L && fpsFrameAcc >= 4) {
            val fps = ((fpsFrameAcc * 1_000_000_000.0) / elapsedNs.toDouble()).toInt().coerceIn(1, 120)
            fpsWindowStartNs = now
            fpsFrameAcc = 0
            cb(fps)
        }
    }

    /**
     * Core frame draw routine shared by live GLSurfaceView, MP4 VideoExporter, and Image Sequence exporter.
     */
    fun renderSceneFrame(
        width: Int,
        height: Int,
        cfg: RenderConfig,
        evaluated: EvaluatedScene,
        forExport: Boolean,
        activeFrame: Float = cfg.scene.timeline.currentFrame,
        isPipPass: Boolean = false,
        pipRectOverride: PipViewportRect? = null
    ) {
        if (!initialized) initGl()
        if (!isPipPass) {
            frameCounter++
            frameSkinPaletteCache.clear()
            skinPalettePoolCursor = 0
            beginFramePoolReset(cfg.scene.nodes)
        }

        val safeW = (pipRectOverride?.width ?: width).coerceAtLeast(1)
        val safeH = (pipRectOverride?.height ?: height).coerceAtLeast(1)
        val aspect = safeW.toFloat() / safeH.toFloat()
        val activeCam = when {
            isPipPass -> cfg.scene.viewportCamera.copy(preset = CameraPreset.CAMERA_VIEW)
            !forExport -> liveCameraOverride ?: cfg.scene.viewportCamera
            else -> cfg.scene.viewportCamera
        }
        val camPos = computeCameraMatricesInto(cfg.scene, activeCam, evaluated, aspect, forExport || isPipPass, tempViewMat, tempProjMat)
        if (!isPipPass) {
            lastCameraPos = camPos
            System.arraycopy(tempViewMat, 0, lastViewMatrix, 0, 16)
            System.arraycopy(tempProjMat, 0, lastProjMatrix, 0, 16)
            if (!forExport) {
                picker.updateCameraSnapshot(tempViewMat, tempProjMat, camPos, safeW, safeH)
            }
        }
        Matrix.multiplyMM(tempViewProj, 0, tempProjMat, 0, tempViewMat, 0)
        frustumCuller.updateFromViewProj(tempViewProj)
        val activeRenderScale = adaptivePerf.effectiveRenderScale(forExport)
        val skipShadowForAdaptiveBudget = !forExport &&
            activeRenderScale <= AdaptivePerformanceController.SCALE_LOW &&
            (frameCounter and 1L) == 1L

        // Resolve procedural Sky Environment (sun direction, fog, exposure, horizon hills, warm rim)
        val effectiveSky = SkyEnvironmentManager.resolveEffectiveSkyConfig(cfg.scene.skyConfig, cfg.scene.backdropPreset)
        val litSky = SkyEnvironmentManager.evaluateLighting(effectiveSky)
        val skyToSunDir = Vec3(-litSky.sunDirection.x, -litSky.sunDirection.y, -litSky.sunDirection.z).normalized()

        // Collect visible lights (up to 8): DIRECTIONAL first, then nearest Point/Spot lights to camPos (zero-GC insertion sort)
        lightNodesScratch.clear()
        for (ln in cfg.scene.nodes) {
            if (ln.nodeType != NodeType.LIGHT) continue
            val st = evaluated.nodeStates[ln.id]
            if (st?.visible != true) continue
            if (ln.light == null) continue
            lightNodesScratch.add(ln)
        }
        for (i in 1 until lightNodesScratch.size) {
            val keyNode = lightNodesScratch[i]
            val keyIsDir = keyNode.light?.lightType == LightType.DIRECTIONAL
            val keyWm = evaluated.nodeStates[keyNode.id]?.worldMatrix
            val kdx = (keyWm?.get(12) ?: 0f) - camPos.x
            val kdy = (keyWm?.get(13) ?: 0f) - camPos.y
            val kdz = (keyWm?.get(14) ?: 0f) - camPos.z
            val keyDistSq = kdx * kdx + kdy * kdy + kdz * kdz
            var j = i - 1
            while (j >= 0) {
                val candNode = lightNodesScratch[j]
                val candIsDir = candNode.light?.lightType == LightType.DIRECTIONAL
                val swap = if (keyIsDir != candIsDir) {
                    keyIsDir
                } else {
                    val cWm = evaluated.nodeStates[candNode.id]?.worldMatrix
                    val cdx = (cWm?.get(12) ?: 0f) - camPos.x
                    val cdy = (cWm?.get(13) ?: 0f) - camPos.y
                    val cdz = (cWm?.get(14) ?: 0f) - camPos.z
                    keyDistSq < (cdx * cdx + cdy * cdy + cdz * cdz)
                }
                if (!swap) break
                lightNodesScratch[j + 1] = candNode
                j--
            }
            lightNodesScratch[j + 1] = keyNode
        }

        var lightCount = 0
        var shadowDirToLight: Vec3? = null
        var anyShadowLight = false

        for (i in 0 until lightNodesScratch.size) {
            if (lightCount >= 8) break
            val ln = lightNodesScratch[i]
            val st = evaluated.nodeStates[ln.id] ?: continue
            val ld = ln.light ?: continue

            val wm = st.worldMatrix
            val wx = wm[12]
            val wy = wm[13]
            val wz = wm[14]
            lightPosArr[lightCount * 3] = wx
            lightPosArr[lightCount * 3 + 1] = wy
            lightPosArr[lightCount * 3 + 2] = wz

            val emissionDir = extractForwardFromMatrix(wm)
            lightDirArr[lightCount * 3] = emissionDir.x
            lightDirArr[lightCount * 3 + 1] = emissionDir.y
            lightDirArr[lightCount * 3 + 2] = emissionDir.z

            val colHex = ld.color
            lightColorArr[lightCount * 3] = ((colHex shr 16) and 0xFF) / 255f
            lightColorArr[lightCount * 3 + 1] = ((colHex shr 8) and 0xFF) / 255f
            lightColorArr[lightCount * 3 + 2] = (colHex and 0xFF) / 255f
            lightIntArr[lightCount] = (ld.intensity * st.lightIntensityMultiplier).coerceAtLeast(0f)
            lightRangeArr[lightCount] = ld.range.coerceAtLeast(1f)

            val innerDeg = ld.spotInnerDeg.coerceIn(2f, 80f)
            val outerDeg = ld.spotOuterDeg.coerceIn(innerDeg + 1f, 89f)
            lightSpotCosArr[lightCount * 2] = cos(innerDeg * Math3D.DEG_TO_RAD)
            lightSpotCosArr[lightCount * 2 + 1] = cos(outerDeg * Math3D.DEG_TO_RAD)

            lightTypeArr[lightCount] = when (ld.lightType) {
                LightType.POINT -> 0
                LightType.DIRECTIONAL -> 1
                LightType.SPOT -> 2
            }
            lightMaskArr[lightCount] = ld.lightMask

            if (ld.castShadows && (!anyShadowLight || ld.lightType == LightType.DIRECTIONAL)) {
                anyShadowLight = true
                shadowDirToLight = when (ld.lightType) {
                    LightType.DIRECTIONAL -> Vec3(-emissionDir.x, -emissionDir.y, -emissionDir.z).normalized()
                    LightType.SPOT -> Vec3(-emissionDir.x, -emissionDir.y, -emissionDir.z).normalized()
                    LightType.POINT -> Vec3(wx, wy.coerceAtLeast(1.5f), wz).normalized()
                }
            }
            lightCount++
        }

        // Inject procedural Sky Sun directional light when no explicit scene lights are active
        if (lightCount == 0) {
            val sunHex = effectiveSky.preset.backdrop.sunColorHex
            lightPosArr[0] = skyToSunDir.x * 20f
            lightPosArr[1] = skyToSunDir.y * 20f
            lightPosArr[2] = skyToSunDir.z * 20f
            lightDirArr[0] = litSky.sunDirection.x
            lightDirArr[1] = litSky.sunDirection.y
            lightDirArr[2] = litSky.sunDirection.z
            lightColorArr[0] = ((sunHex shr 16) and 0xFF) / 255f
            lightColorArr[1] = ((sunHex shr 8) and 0xFF) / 255f
            lightColorArr[2] = (sunHex and 0xFF) / 255f
            lightIntArr[0] = (effectiveSky.sunIntensity / 62_000f).coerceIn(0.65f, 2.25f)
            lightRangeArr[0] = 200f
            lightSpotCosArr[0] = 0.8f
            lightSpotCosArr[1] = 0.7f
            lightTypeArr[0] = 1
            lightMaskArr[0] = LightMasks.ALL
            lightCount = 1
        }

        val effectiveShadowDir = (shadowDirToLight ?: skyToSunDir).let { d ->
            if (d.y < 0.22f) Vec3(d.x, 0.45f, d.z).normalized() else d.normalized()
        }

        // Partition visible meshes into opaque, transparent, animated water, volumetric light beams & ambient particles
        opaqueDraws.clear()
        transparentDraws.clear()
        waterDraws.clear()
        stylizedVfxDraws.clear()
        lightBeamDraws.clear()
        particleDraws.clear()
        for (node in cfg.scene.nodes) {
            val state = evaluated.nodeStates[node.id] ?: continue
            if (!state.visible) continue
            if (!shouldRenderNodeInPass(node, cfg.scene, forExport)) continue
            if (node.ambientParticles != null) {
                particleDraws.add(node to state)
                continue
            }
            if (node.lightBeam != null) {
                val beamMesh = node.mesh ?: ProceduralLandscapeEngine.generateLightBeamMesh(node.lightBeam)
                val wx = state.worldMatrix[12] - camPos.x
                val wy = state.worldMatrix[13] - camPos.y
                val wz = state.worldMatrix[14] - camPos.z
                lightBeamDraws.add(acquireDrawEntryForPool(node, state, beamMesh, wx * wx + wy * wy + wz * wz))
                continue
            }
            val mesh = node.mesh ?: continue
            if (mesh.vertexCount == 0 || mesh.indices.isEmpty()) continue
            val wx = state.worldMatrix[12] - camPos.x
            val wy = state.worldMatrix[13] - camPos.y
            val wz = state.worldMatrix[14] - camPos.z
            val distSq = wx * wx + wy * wy + wz * wz
            val entry = acquireDrawEntryForPool(node, state, mesh, distSq)
            if (node.isWaterSurface) {
                waterDraws.add(entry)
                continue
            }
            if (node.material.vfxErosion.enabled) {
                stylizedVfxDraws.add(entry)
                continue
            }
            val hasChroma = node.nodeType == NodeType.MEDIA_PLANE &&
                (node.mediaPlane?.chromaKeyMode ?: ChromaKeyMode.NONE) != ChromaKeyMode.NONE
            if (node.material.opacity < 0.995f || hasChroma) {
                transparentDraws.add(entry)
            } else {
                opaqueDraws.add(entry)
            }
        }
        if (transparentDraws.size > 1) {
            transparentDraws.sortByDescending { it.distSq }
        }
        if (stylizedVfxDraws.size > 1) {
            stylizedVfxDraws.sortByDescending { it.distSq }
        }
        if (waterDraws.size > 1) {
            waterDraws.sortByDescending { it.distSq }
        }
        if (lightBeamDraws.size > 1) {
            lightBeamDraws.sortByDescending { it.distSq }
        }

        // Step active cloth-simulated meshes deterministically and update their GPU VBOs in-place
        val effectiveFrame = if (forExport) cfg.scene.timeline.currentFrame else activeFrame
        val timelineFps = cfg.scene.timeline.fps.coerceAtLeast(1).toFloat()
        currentTimelineTimeSec = effectiveFrame / timelineFps
        val clothTimeSec = if (forExport || effectiveFrame > 0.001f) {
            currentTimelineTimeSec
        } else {
            val nowNs = System.nanoTime()
            if (clothLiveClockOriginNs == 0L) clothLiveClockOriginNs = nowNs
            ((nowNs - clothLiveClockOriginNs) / 1_000_000_000.0).toFloat()
        }
        val frameInt = kotlin.math.round(effectiveFrame).toInt()
        allClothDraws.clear()
        for (i in 0 until opaqueDraws.size) {
            val entry = opaqueDraws[i]
            if (entry.node.cloth != null) allClothDraws.add(entry)
        }
        for (i in 0 until transparentDraws.size) {
            val entry = transparentDraws[i]
            if (entry.node.cloth != null) allClothDraws.add(entry)
        }
        if (allClothDraws.isNotEmpty()) {
            // Standalone wind/banner cloth + partition character-attached garments without per-frame collections
            charGarmentsScratch.clear()
            for (i in 0 until allClothDraws.size) {
                val entry = allClothDraws[i]
                val clothCfg = entry.node.cloth ?: continue
                if (!clothCfg.isCharacterGarment) {
                    updateClothGpuMesh(entry.node.id, entry.mesh, clothCfg, clothTimeSec)
                } else if (clothCfg.attachedCharacterNodeId != null) {
                    charGarmentsScratch.add(entry)
                }
            }
            // Character-attached VBD + DAT garments ordered strictly inner -> outer (layer 0 -> 1 -> 2)
            if (charGarmentsScratch.isNotEmpty()) {
                charGarmentsByChar.clear()
                clothCapsuleCache.clear()
                var groupPoolCursor = 0
                for (i in 0 until charGarmentsScratch.size) {
                    val entry = charGarmentsScratch[i]
                    val charId = entry.node.cloth?.attachedCharacterNodeId ?: continue
                    var list = charGarmentsByChar[charId]
                    if (list == null) {
                        list = if (groupPoolCursor < charGarmentGroupPool.size) {
                            charGarmentGroupPool[groupPoolCursor].apply { clear() }
                        } else {
                            ArrayList<MeshDrawEntry>(4).also { charGarmentGroupPool.add(it) }
                        }
                        groupPoolCursor++
                        charGarmentsByChar[charId] = list
                    }
                    list.add(entry)
                }
                for ((charId, entries) in charGarmentsByChar) {
                    val charNode = cfg.scene.nodes.firstOrNull { it.id == charId }
                    val charState = evaluated.nodeStates[charId]
                    val worldCapsules = if (charNode != null && charState != null) {
                        clothCapsuleCache.getOrPut(charId) {
                            CharacterBodyColliderBuilder.evaluateWorldCapsules(charNode, charState.worldMatrix, charState.boneRotations)
                        }
                    } else {
                        emptyList()
                    }
                    var prevLayerWorldPos = emptyFloatArray
                    var prevLayerWorldNorm = emptyFloatArray
                    var prevLayerIdx = -1
                    if (entries.size > 1) {
                        entries.sortBy { it.node.cloth?.layerIndex ?: 0 }
                    }
                    val lastIdx = entries.size - 1
                    for (entryIdx in 0 until entries.size) {
                        val entry = entries[entryIdx]
                        val clothCfg = entry.node.cloth ?: continue
                        val useInner = clothCfg.layerIndex > prevLayerIdx && prevLayerIdx >= 0
                        val stepRes = CharacterClothVbdEngine.stepGarmentMesh(
                            garmentNode = entry.node,
                            garmentMesh = entry.mesh,
                            garmentWorldMatrix = entry.state.worldMatrix,
                            config = clothCfg,
                            worldCapsules = worldCapsules,
                            innerLayerWorldPos = if (useInner) prevLayerWorldPos else emptyFloatArray,
                            innerLayerWorldNorm = if (useInner) prevLayerWorldNorm else emptyFloatArray,
                            timeSec = clothTimeSec,
                            frameIndex = if (forExport || effectiveFrame > 0.001f) frameInt else null
                        )
                        uploadSimulatedClothBuffers(
                            cacheKey = entry.node.id,
                            baseMesh = entry.mesh,
                            positions = stepRes.positions,
                            normals = stepRes.normals,
                            activeIndices = stepRes.activeIndices
                        )
                        // Skip world-transform wPos completely for single-layer cloth or the outermost garment;
                        // for multi-layer cloth, transform directly into reusable FloatArray (zero Vec3 allocations).
                        if (entryIdx < lastIdx) {
                            prevLayerWorldPos = transformClothPositionsToWorldReusable(
                                worldMatrix = entry.state.worldMatrix,
                                localPositions = stepRes.positions,
                                vertexCount = entry.mesh.vertexCount
                            )
                            prevLayerWorldNorm = stepRes.normals
                            prevLayerIdx = clothCfg.layerIndex
                        }
                    }
                }
                for (k in 0 until groupPoolCursor) {
                    charGarmentGroupPool[k].clear()
                }
                charGarmentsByChar.clear()
                clothCapsuleCache.clear()
                charGarmentsScratch.clear()
            }
            allClothDraws.clear()
        }

        val effectiveMode = if (forExport) {
            if (cfg.shadingMode == ShadingMode.TOON) ShadingMode.TOON else ShadingMode.MATERIAL
        } else {
            cfg.shadingMode
        }
        val shadingInt = when (effectiveMode) {
            ShadingMode.SOLID -> 0
            ShadingMode.MATERIAL -> 1
            ShadingMode.WIREFRAME -> 2
            ShadingMode.TOON -> 3
        }

        // Pass 0: Render Directional Shadow Map FBO for grounded soft shadows (reused by PiP pass)
        val useShadows = if (skipShadowForAdaptiveBudget || isPipPass) {
            shadowPass.shadowDepthTex != 0
        } else {
            shadowPass.executeIfNeeded(
                nodes = cfg.scene.nodes,
                timeline = cfg.scene.timeline,
                shadingInt = shadingInt,
                forExport = forExport,
                effectiveShadowDir = effectiveShadowDir,
                opaqueDraws = opaqueDraws,
                shadowProgram = shadowProgram,
                uShadowModel = uShadowModel,
                uShadowLightSpace = uShadowLightSpace,
                uShadowUseSkinning = uShadowUseSkinning,
                instancedShadowProgram = instancedShadowProgram,
                uInstShadowLightSpace = uInstShadowLightSpace,
                instanceMatrixVbo = instanceMatrixVbo,
                callbacks = shadowDrawCallbacks
            )
        }

        // Pass 1: Bind Ultra-Clarity 4x MSAA + Supersampled FBO for export, or default FBO 0 for live viewport / PiP inset
        val useExportPostPipeline = forExport && !isPipPass && ensureExportFbos(safeW, safeH)
        if (useExportPostPipeline) {
            GLES30.glBindFramebuffer(
                GLES30.GL_FRAMEBUFFER,
                if (exportUseMsaa) exportMsaaFbo else exportResolveFbo
            )
            GLES30.glViewport(0, 0, exportRenderW, exportRenderH)
        } else if (pipRectOverride != null) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glEnable(GLES30.GL_SCISSOR_TEST)
            GLES30.glScissor(pipRectOverride.x, pipRectOverride.y, pipRectOverride.width, pipRectOverride.height)
            GLES30.glViewport(pipRectOverride.x, pipRectOverride.y, pipRectOverride.width, pipRectOverride.height)
        } else {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, safeW, safeH)
        }
        if (effectiveSky.greenScreenEnabled) {
            GLES30.glClearColor(0.0f, 1.0f, 0.0f, 1.0f)
        } else {
            GLES30.glClearColor(0.055f, 0.063f, 0.086f, 1.0f)
        }
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT or GLES30.GL_DEPTH_BUFFER_BIT)

        // 0. Live 3D Sky Dome / Neutral Matte Studio Canvas Backdrop (skipped in Chroma-Key Green Screen mode)
        val skyMode = when (effectiveSky.preset) {
            SkyEnvironmentPreset.STUDIO_DARK_GRID -> 0
            SkyEnvironmentPreset.VILLAGE_SUNSET -> 1
            SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> 2
            SkyEnvironmentPreset.NIGHT_MOON -> 3
            SkyEnvironmentPreset.OCEAN_HORIZON -> 4
        }
        val evalHdri = ProceduralHdriEngine.evaluate(effectiveSky)
        activeHdriIblEnabled = evalHdri.enabled
        activeHdriPresetId = evalHdri.preset.shaderId
        activeToneMapMode = evalHdri.toneMapMode
        activeGreenScreenEnabled = effectiveSky.greenScreenEnabled
        if (!effectiveSky.greenScreenEnabled) {
            drawSkyBackdrop(
                preset = effectiveSky.preset.backdrop,
                skyMode = skyMode,
                cameraPitchDeg = activeCam.pitchDeg,
                sunAzimuthDeg = effectiveSky.sunAzimuthDeg,
                sunElevationDeg = evalHdri.sunElevationDeg,
                aspect = aspect,
                litSky = litSky,
                evalHdri = evalHdri
            )
        }

        if (meshProgram == 0) return

        // 2. Bind shared PBR lighting, shadow, sky IBL, warm rim, and horizon fog uniforms
        GLES30.glUseProgram(meshProgram)
        GLES30.glUniformMatrix4fv(uView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uProjection, 1, false, tempProjMat, 0)
        GLES30.glUniformMatrix4fv(uLightSpaceMatrix, 1, false, shadowPass.shadowLightSpace, 0)
        GLES30.glUniform3f(uCameraPos, camPos.x, camPos.y, camPos.z)
        GLES30.glUniform1i(uLightCount, lightCount)
        GLES30.glUniform3fv(uLightPos, 8, lightPosArr, 0)
        GLES30.glUniform3fv(uLightDir, 8, lightDirArr, 0)
        GLES30.glUniform3fv(uLightColor, 8, lightColorArr, 0)
        GLES30.glUniform1fv(uLightIntensity, 8, lightIntArr, 0)
        GLES30.glUniform1fv(uLightRange, 8, lightRangeArr, 0)
        GLES30.glUniform2fv(uLightSpotCos, 8, lightSpotCosArr, 0)
        GLES30.glUniform1iv(uLightType, 8, lightTypeArr, 0)
        GLES30.glUniform1iv(uLightMask, 8, lightMaskArr, 0)
        val clampedRealism = cfg.scene.realismPass.clamped()
        activeRealismPass = clampedRealism
        GLES30.glUniform3f(uShadowLightDir, effectiveShadowDir.x, effectiveShadowDir.y, effectiveShadowDir.z)
        GLES30.glUniform1f(uShadowTexelSize, 1f / shadowPass.activeShadowMapSize.toFloat())
        if (uSoftShadows >= 0) GLES30.glUniform1i(uSoftShadows, if (clampedRealism.softShadows) 1 else 0)
        if (uShadowSoftness >= 0) GLES30.glUniform1f(uShadowSoftness, clampedRealism.shadowSoftness)
        val isProExportPass = forExport && exportHighQuality
        GLES30.glUniform1i(uHighQualityExport, if (isProExportPass) 1 else 0)
        GLES30.glUniform1f(uTextureLodBias, if (isProExportPass) -0.40f else 0.0f)

        // Sky Environment: Atmospheric Horizon Fog, Height Fog, Soft Bloom, Exposure, Procedural IBL & Warm Sunset Rim
        GLES30.glUniform1i(uFogEnabled, if (litSky.fogEnabled) 1 else 0)
        GLES30.glUniform1f(uFogDistance, litSky.fogDistance)
        GLES30.glUniform1f(uFogOpacity, litSky.fogOpacity)
        GLES30.glUniform3f(uFogColor, litSky.fogColorLinear[0], litSky.fogColorLinear[1], litSky.fogColorLinear[2])
        GLES30.glUniform1f(uHeightFogDensity, litSky.heightFogDensity)
        GLES30.glUniform1f(uHeightFogHeight, litSky.heightFogHeight)
        GLES30.glUniform3f(
            uHeightFogColor,
            litSky.heightFogColorLinear[0],
            litSky.heightFogColorLinear[1],
            litSky.heightFogColorLinear[2]
        )
        val effBloom = effectiveSky.effectiveBloomIntensity()
        val effGrade = effectiveSky.effectiveColorGrading()
        activeEffectiveColorGrading = effGrade
        activeViewportGradeEnabled = !useExportPostPipeline && !effectiveSky.greenScreenEnabled && !effGrade.isNeutral()
        GLES30.glUniform1f(uBloomIntensity, if (effectiveSky.greenScreenEnabled) 0f else effBloom)
        GLES30.glUniform1i(uGradeEnabled, if (activeViewportGradeEnabled) 1 else 0)
        GLES30.glUniform1f(uGradeExposure, effGrade.exposure)
        GLES30.glUniform1f(uGradeContrast, effGrade.contrast)
        GLES30.glUniform1f(uGradeSaturation, effGrade.saturation)
        GLES30.glUniform1f(uGradeTemperature, effGrade.temperature)
        val effectiveExposure = if (evalHdri.enabled) evalHdri.exposure else litSky.exposure
        GLES30.glUniform1f(uExposure, effectiveExposure)
        val iblScale = (effectiveSky.iblIntensity / 26_000f).coerceIn(0.45f, 2.0f)
        val zenithLin = if (evalHdri.enabled) evalHdri.zenithLinear else SkyEnvironmentManager.hexToLinearRgb(effectiveSky.preset.backdrop.zenithHex)
        val horizonLin = if (evalHdri.enabled) evalHdri.horizonLinear else SkyEnvironmentManager.hexToLinearRgb(effectiveSky.preset.backdrop.horizonHex)
        val groundLin = if (evalHdri.enabled) evalHdri.groundLinear else SkyEnvironmentManager.hexToLinearRgb(effectiveSky.preset.backdrop.groundHex)
        val isNeutralStudio = !evalHdri.enabled && effectiveSky.preset == SkyEnvironmentPreset.STUDIO_DARK_GRID
        val isNightSky = !evalHdri.enabled && effectiveSky.preset == SkyEnvironmentPreset.NIGHT_MOON
        val isVillageSunset = !evalHdri.enabled && effectiveSky.preset == SkyEnvironmentPreset.VILLAGE_SUNSET
        val chromaKeep = if (isVillageSunset) 0.35f else 0.55f
        val neutralMix = 1f - chromaKeep
        val zenithIbl = if (!evalHdri.enabled && !isNightSky) {
            val luma = 0.2126f * zenithLin[0] + 0.7152f * zenithLin[1] + 0.0722f * zenithLin[2]
            floatArrayOf(
                zenithLin[0] * 0.50f + luma * 0.50f,
                zenithLin[1] * 0.50f + luma * 0.50f,
                zenithLin[2] * 0.50f + luma * 0.50f
            )
        } else {
            zenithLin
        }
        val horizonIbl = if (!evalHdri.enabled && !isNightSky) {
            val luma = 0.2126f * horizonLin[0] + 0.7152f * horizonLin[1] + 0.0722f * horizonLin[2]
            floatArrayOf(
                horizonLin[0] * chromaKeep + luma * neutralMix,
                horizonLin[1] * chromaKeep + luma * neutralMix,
                horizonLin[2] * chromaKeep + luma * neutralMix
            )
        } else {
            horizonLin
        }
        val groundIbl = if (!evalHdri.enabled && !isNightSky) {
            val luma = 0.2126f * groundLin[0] + 0.7152f * groundLin[1] + 0.0722f * groundLin[2]
            floatArrayOf(
                groundLin[0] * chromaKeep + luma * neutralMix,
                groundLin[1] * chromaKeep + luma * neutralMix,
                groundLin[2] * chromaKeep + luma * neutralMix
            )
        } else {
            groundLin
        }
        val zenithFloorR = when {
            isNightSky -> 0.025f
            isNeutralStudio -> 0.14f
            else -> 0.08f
        }
        val zenithFloorG = when {
            isNightSky -> 0.032f
            isNeutralStudio -> 0.14f
            else -> 0.09f
        }
        val zenithFloorB = when {
            isNightSky -> 0.055f
            isNeutralStudio -> 0.145f
            else -> 0.11f
        }
        val horizonFloor = if (isNightSky) 0.020f else 0.06f
        val horizonFloorB = if (isNightSky) 0.032f else 0.075f
        val groundFloor = if (isNightSky) 0.012f else 0.04f
        val groundFloorB = if (isNightSky) 0.018f else 0.05f
        val skyZenithR = (zenithIbl[0] * 0.48f + zenithFloorR) * iblScale
        val skyZenithG = (zenithIbl[1] * 0.48f + zenithFloorG) * iblScale
        val skyZenithB = (zenithIbl[2] * 0.48f + zenithFloorB) * iblScale
        val skyHorizonR = (horizonIbl[0] * 0.56f + horizonFloor) * iblScale
        val skyHorizonG = (horizonIbl[1] * 0.56f + horizonFloor) * iblScale
        val skyHorizonB = (horizonIbl[2] * 0.56f + horizonFloorB) * iblScale
        val skyGroundR = (groundIbl[0] * 0.40f + groundFloor) * iblScale
        val skyGroundG = (groundIbl[1] * 0.40f + groundFloor) * iblScale
        val skyGroundB = (groundIbl[2] * 0.40f + groundFloorB) * iblScale
        activeSkyHorizonR = skyHorizonR
        activeSkyHorizonG = skyHorizonG
        activeSkyHorizonB = skyHorizonB
        GLES30.glUniform3f(uSkyZenithLinear, skyZenithR, skyZenithG, skyZenithB)
        GLES30.glUniform3f(uSkyHorizonLinear, skyHorizonR, skyHorizonG, skyHorizonB)
        GLES30.glUniform3f(uSkyGroundLinear, skyGroundR, skyGroundG, skyGroundB)
        GLES30.glUniform4f(
            uHdriIblParams,
            if (evalHdri.enabled) 1.0f else 0.0f,
            evalHdri.preset.shaderId.toFloat(),
            evalHdri.toneMapMode.shaderId.toFloat(),
            if (effectiveSky.greenScreenEnabled) 1.0f else 0.0f
        )
        val rimStrength = 0.0f
        val activeSunRgb = if (evalHdri.enabled) evalHdri.sunColorLinear else litSky.sunColorLinear
        GLES30.glUniform3f(
            uRimWarmColor,
            activeSunRgb[0],
            activeSunRgb[1],
            activeSunRgb[2]
        )
        GLES30.glUniform1f(uRimWarmStrength, rimStrength)

        if (useShadows) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowPass.shadowDepthTex)
            GLES30.glUniform1i(uShadowMap, 4)
            GLES30.glUniform1i(uHasShadowMap, 1)
        } else {
            val whiteTex = textureManager.defaultWhiteTex
            if (whiteTex != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, whiteTex)
            }
            GLES30.glUniform1i(uShadowMap, 4)
            GLES30.glUniform1i(uHasShadowMap, 0)
        }
        GLES30.glUniform1f(uGhostAlpha, 0f)

        // 2b. Distant Silhouetted Horizon Hills Ring (outdoor Sky presets)
        if (litSky.showHorizonHills && shadingInt != 2) {
            val hillsMesh = getOrBuildHorizonHills(effectiveSky.preset)
            var activeSceneRadius = 0f
            for (i in 0 until opaqueDraws.size) {
                val entry = opaqueDraws[i]
                val wm = entry.state.worldMatrix
                val b = getOrComputeLocalBounds10(entry.mesh)
                val sx = sqrt(wm[0] * wm[0] + wm[1] * wm[1] + wm[2] * wm[2])
                val sz = sqrt(wm[8] * wm[8] + wm[9] * wm[9] + wm[10] * wm[10])
                val r = sqrt(wm[12] * wm[12] + wm[14] * wm[14]) + b[3] * maxOf(sx, sz)
                if (r > activeSceneRadius) activeSceneRadius = r
            }
            for (i in 0 until transparentDraws.size) {
                val entry = transparentDraws[i]
                val wm = entry.state.worldMatrix
                val b = getOrComputeLocalBounds10(entry.mesh)
                val sx = sqrt(wm[0] * wm[0] + wm[1] * wm[1] + wm[2] * wm[2])
                val sz = sqrt(wm[8] * wm[8] + wm[9] * wm[9] + wm[10] * wm[10])
                val r = sqrt(wm[12] * wm[12] + wm[14] * wm[14]) + b[3] * maxOf(sx, sz)
                if (r > activeSceneRadius) activeSceneRadius = r
            }
            for (i in 0 until waterDraws.size) {
                val entry = waterDraws[i]
                val wm = entry.state.worldMatrix
                val b = getOrComputeLocalBounds10(entry.mesh)
                val sx = sqrt(wm[0] * wm[0] + wm[1] * wm[1] + wm[2] * wm[2])
                val sz = sqrt(wm[8] * wm[8] + wm[9] * wm[9] + wm[10] * wm[10])
                val r = sqrt(wm[12] * wm[12] + wm[14] * wm[14]) + b[3] * maxOf(sx, sz)
                if (r > activeSceneRadius) activeSceneRadius = r
            }
            val hillScale = maxOf(1.0f, (activeSceneRadius * 1.8f) / 80f)
            Matrix.setIdentityM(horizonHillsMatrix, 0)
            horizonHillsMatrix[0] = hillScale
            horizonHillsMatrix[10] = hillScale
            GLES30.glDepthMask(true)
            GLES30.glUniform1i(uShadingMode, 1)
            drawMeshSolidCached(
                cacheKey = "__horizon_hills_${effectiveSky.preset.name}",
                mesh = hillsMesh,
                worldMatrix = horizonHillsMatrix,
                material = horizonHillsMaterial,
                skeleton = null,
                bonePose = emptyMap(),
                selectionLevel = 0,
                ghostAlpha = 0f,
                ghostR = 0f,
                ghostG = 0f,
                ghostB = 0f,
                mediaPlane = null
            )
        }

        // 3a. Draw Opaque Meshes first with depth writes enabled.
        // Zero-allocation C++17 NEON batch frustum culling + 80m/400m Distance-LOD for >= 32 static meshes,
        // falling back seamlessly to per-entry Gribb-Hartmann culling (selected/skinned/cloth/export never culled).
        GLES30.glDepthMask(true)
        lastCulledCount = cullOpaqueDrawsIntoVisible(
            sourceOpaque = opaqueDraws,
            outVisible = visibleOpaqueDraws,
            camPos = camPos,
            selectedNodeId = cfg.selectedNodeId,
            forExport = forExport
        )

        val isEditOrWireframe = shadingInt == 2 || (!forExport && cfg.editorMode == EditorMode.EDIT)
        val activeInstUniforms = instMeshUniforms
        val singleOpaqueEntries: List<MeshDrawEntry> = if (
            !isEditOrWireframe &&
            instancedMeshProgram != 0 &&
            activeInstUniforms != null &&
            instanceMatrixVbo != 0 &&
            visibleOpaqueDraws.size >= InstancedBatchPlanner.MIN_INSTANCED_BATCH_SIZE
        ) {
            var visHash = 1
            for (i in 0 until visibleOpaqueDraws.size) {
                visHash = 31 * visHash + visibleOpaqueDraws[i].node.id.hashCode()
            }
            val canReusePlan = cachedSolidPlan != null &&
                cachedSolidPlanNodesRef === cfg.scene.nodes &&
                cachedSolidPlanEvalRef === evaluated &&
                cachedSolidPlanSelectedId == cfg.selectedNodeId &&
                cachedSolidPlanShadingInt == shadingInt &&
                cachedSolidPlanForExport == forExport &&
                cachedSolidPlanVisibleCount == visibleOpaqueDraws.size &&
                cachedSolidPlanVisibleIdsHash == visHash

            val plan = if (canReusePlan) {
                cachedSolidPlan!!
            } else {
                instancedActiveCandidates.clear()
                for (i in 0 until visibleOpaqueDraws.size) {
                    val entry = visibleOpaqueDraws[i]
                    val isSelected = !forExport && entry.node.id == cfg.selectedNodeId
                    val matSig = materialSignatureCache.getOrPut(entry.node.material) {
                        MaterialRenderSignature.from(entry.node.material)
                    }
                    val meshKey = getCachedMeshSignature(entry.mesh)
                    val isStatic = entry.node.skeleton == null &&
                        entry.node.cloth == null &&
                        !entry.node.weightHeatmapEnabled &&
                        com.example.engine.model.TexturePaintEngine.getCanvas(entry.node.id) == null
                    val cand = if (i < instancedCandidatePool.size) {
                        instancedCandidatePool[i].also {
                            it.reset(
                                payload = entry,
                                meshCacheKey = meshKey,
                                materialSignature = matSig,
                                worldMatrix = entry.state.worldMatrix,
                                isStaticNonSkinned = isStatic,
                                isSelected = isSelected,
                                isOpaque = entry.node.material.opacity >= 0.995f,
                                isMediaPlane = entry.node.mediaPlane != null,
                                hasActiveFacialOverlay = entry.state.facialState.active && shouldDrawProceduralFaceOverlay(entry.node),
                                lightMask = entry.node.lightMask
                            )
                        }
                    } else {
                        InstancedDrawCandidate(
                            payload = entry,
                            meshCacheKey = meshKey,
                            materialSignature = matSig,
                            worldMatrix = entry.state.worldMatrix,
                            isStaticNonSkinned = isStatic,
                            isSelected = isSelected,
                            isOpaque = entry.node.material.opacity >= 0.995f,
                            isMediaPlane = entry.node.mediaPlane != null,
                            hasActiveFacialOverlay = entry.state.facialState.active && shouldDrawProceduralFaceOverlay(entry.node),
                            lightMask = entry.node.lightMask
                        ).also { instancedCandidatePool.add(it) }
                    }
                    instancedActiveCandidates.add(cand)
                }
                val freshPlan = instancedPlanWorkspace.planInto(instancedActiveCandidates, isEditOrWireframeMode = false)
                cachedSolidPlan = freshPlan
                cachedSolidPlanNodesRef = cfg.scene.nodes
                cachedSolidPlanEvalRef = evaluated
                cachedSolidPlanSelectedId = cfg.selectedNodeId
                cachedSolidPlanShadingInt = shadingInt
                cachedSolidPlanForExport = forExport
                cachedSolidPlanVisibleCount = visibleOpaqueDraws.size
                cachedSolidPlanVisibleIdsHash = visHash
                freshPlan
            }
            if (plan.batches.isNotEmpty()) {
                uploadInstancedSceneUniforms(
                    u = activeInstUniforms,
                    camPos = camPos,
                    lightCount = lightCount,
                    effectiveShadowDir = effectiveShadowDir,
                    isProExportPass = isProExportPass,
                    litSky = litSky,
                    skyZenithR = skyZenithR,
                    skyZenithG = skyZenithG,
                    skyZenithB = skyZenithB,
                    skyGroundR = skyGroundR,
                    skyGroundG = skyGroundG,
                    skyGroundB = skyGroundB,
                    rimStrength = rimStrength,
                    useShadows = useShadows
                )
                for (i in 0 until plan.batches.size) {
                    drawInstancedMeshBatch(activeInstUniforms, plan.batches[i], shadingInt)
                }
                GLES30.glUseProgram(meshProgram)
            }
            plan.singles
        } else {
            visibleOpaqueDraws
        }

        for (entry in singleOpaqueEntries) {
            val isSelected = !forExport && !effectiveSky.greenScreenEnabled && entry.node.id == cfg.selectedNodeId
            val selLevel = if (!isSelected) 0 else if (cfg.editorMode == EditorMode.EDIT) 2 else 1
            val drawWorld = resolveBillboardWorldMatrix(entry.node, entry.state.worldMatrix, camPos)
            if (shadingInt != 2) {
                val nodeShading = resolveNodeShadingMode(shadingInt, entry.node.material)
                GLES30.glUniform1i(uShadingMode, nodeShading)
                val heatmapBoneIdx = GuidedRigAndWeightPaintEngine.resolveHeatmapBoneIndex(
                    node = entry.node,
                    selectedBoneId = cfg.selectedBoneId,
                    globalWeightPaintEnabled = cfg.weightPaintEnabled,
                    isSelectedNode = isSelected,
                    isExporting = forExport
                )
                val activeDrawMesh = resolveDrawMeshForDistance(entry, camPos, isSelected || forExport)
                val activeCacheKey = if (activeDrawMesh !== entry.mesh) {
                    "${entry.node.sharedMeshId ?: entry.node.id}__lod_proxy"
                } else {
                    entry.node.sharedMeshId ?: entry.node.id
                }
                drawMeshSolidCached(
                    cacheKey = activeCacheKey,
                    mesh = activeDrawMesh,
                    worldMatrix = drawWorld,
                    material = entry.node.material,
                    skeleton = entry.node.skeleton,
                    bonePose = entry.state.boneRotations,
                    selectionLevel = selLevel,
                    ghostAlpha = 0f,
                    ghostR = 0f,
                    ghostG = 0f,
                    ghostB = 0f,
                    mediaPlane = entry.node.mediaPlane,
                    objectLightMask = entry.node.lightMask,
                    useDualQuaternion = entry.node.useDualQuaternionSkinning,
                    weightHeatmapBoneIndex = heatmapBoneIdx,
                    nodeName = entry.node.name
                )
            }
            if (shadingInt == 2 || (!forExport && isSelected && cfg.editorMode == EditorMode.EDIT)) {
                drawMeshWireframeOverlay(
                    mesh = entry.mesh,
                    worldMatrix = drawWorld,
                    skeleton = entry.node.skeleton,
                    bonePose = entry.state.boneRotations,
                    viewProj = tempViewProj,
                    isEditMode = !forExport && isSelected && cfg.editorMode == EditorMode.EDIT,
                    editSubMode = cfg.editSubMode,
                    selectedElementIndex = cfg.selectedElementIndex,
                    useDualQuaternion = entry.node.useDualQuaternionSkinning
                )
                GLES30.glUseProgram(meshProgram)
            }
            if (shadingInt != 2 && entry.state.facialState.active && shouldDrawProceduralFaceOverlay(entry.node)) {
                drawProceduralFaceOverlay(entry.node, entry.state, resolveNodeShadingMode(shadingInt, entry.node.material))
            }
        }

        // 3a-outline. Crisp Silhouette Outline for Low/Mid-Poly Selected Objects;
        // High-poly meshes (> 24K tris) use the sleek 1-Pass Fresnel Silhouette Rim Glow in MESH_FRAGMENT_SHADER
        // to stay 60 FPS with zero extruded edge/dot artifacts. Strictly skipped in export & Green Screen!
        if (shouldDrawSelectionOutline(cfg, forExport) && !effectiveSky.greenScreenEnabled && outlineProgram != 0) {
            val selectedOpaque = opaqueDraws.firstOrNull { it.node.id == cfg.selectedNodeId }
            if (selectedOpaque != null && selectedOpaque.mesh.triangleCount <= 24_000) {
                val drawWorld = resolveBillboardWorldMatrix(selectedOpaque.node, selectedOpaque.state.worldMatrix, camPos)
                drawSelectionOutlinePass(
                    cacheKey = selectedOpaque.node.sharedMeshId ?: selectedOpaque.node.id,
                    mesh = selectedOpaque.mesh,
                    worldMatrix = drawWorld,
                    skeleton = selectedOpaque.node.skeleton,
                    bonePose = selectedOpaque.state.boneRotations,
                    viewportWidth = safeW,
                    viewportHeight = safeH,
                    isEditMode = cfg.editorMode == EditorMode.EDIT,
                    useDualQuaternion = selectedOpaque.node.useDualQuaternionSkinning
                )
            }
        }

        // 3a-bis. Grounded Outdoor Procedural Earth/Grass Floor OR Infinite 3D Studio Grid + 3x3 PCF Shadows
        // Strictly skipped in #00FF00 Green Screen mode so external video chroma keying stays 100% pure green.
        val groundMode = when (effectiveSky.preset) {
            SkyEnvironmentPreset.STUDIO_DARK_GRID -> 0
            SkyEnvironmentPreset.VILLAGE_SUNSET -> 1
            SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> 2
            SkyEnvironmentPreset.NIGHT_MOON -> 3
            SkyEnvironmentPreset.OCEAN_HORIZON -> 4
        }
        val shouldDrawGround = !effectiveSky.greenScreenEnabled && (
            groundMode != 0 ||
                (cfg.showGrid && !forExport && litSky.showStudioGrid) ||
                (forExport && useShadows)
            )
        if (shouldDrawGround) {
            val effectiveGridCamDist = if (activeCam.preset == CameraPreset.CAMERA_VIEW) {
                maxOf(abs(camPos.y) * 1.8f, 4.5f)
            } else {
                activeCam.distance
            }
            val showLines = groundMode == 0 && cfg.showGrid && !forExport && litSky.showStudioGrid
            drawInfiniteStudioGrid(
                camPos = camPos,
                camDistance = effectiveGridCamDist,
                bgHex = effectiveSky.preset.backdrop.groundHex,
                useShadows = useShadows,
                groundMode = groundMode,
                showGridLines = showLines,
                fogEnabled = litSky.fogEnabled,
                fogColorLinear = litSky.fogColorLinear,
                sunColorLinear = litSky.sunColorLinear,
                shadowLightDir = effectiveShadowDir,
                heightFogDensity = litSky.heightFogDensity,
                heightFogHeight = litSky.heightFogHeight,
                heightFogColorLinear = litSky.heightFogColorLinear
            )
            if (transparentDraws.isNotEmpty()) {
                GLES30.glUseProgram(meshProgram)
            }
        }
        if (shouldDrawTurnaroundPlanes(cfg, forExport) && !effectiveSky.greenScreenEnabled) {
            drawTurnaroundReferencePlanes(cfg.scene.turnaroundPlanes)
            if (transparentDraws.isNotEmpty()) {
                GLES30.glUseProgram(meshProgram)
            }
        }

        // 3b. Draw Transparent & Chroma-Keyed VFX Meshes sorted back-to-front
        if (transparentDraws.isNotEmpty()) {
            GLES30.glUseProgram(meshProgram)
            GLES30.glDepthMask(false)
            for (entry in transparentDraws) {
                val isSelected = !forExport && entry.node.id == cfg.selectedNodeId
                if (!isSelected && entry.node.cullDistance > 0f && !isEntryWithinDistance(entry, camPos)) {
                    lastCulledCount++
                    continue
                }
                val selLevel = if (!isSelected) 0 else if (cfg.editorMode == EditorMode.EDIT) 2 else 1
                val drawWorld = resolveBillboardWorldMatrix(entry.node, entry.state.worldMatrix, camPos)
                if (shadingInt != 2) {
                    val nodeShading = resolveNodeShadingMode(shadingInt, entry.node.material)
                    GLES30.glUniform1i(uShadingMode, nodeShading)
                    val heatmapBoneIdx = GuidedRigAndWeightPaintEngine.resolveHeatmapBoneIndex(
                        node = entry.node,
                        selectedBoneId = cfg.selectedBoneId,
                        globalWeightPaintEnabled = cfg.weightPaintEnabled,
                        isSelectedNode = isSelected,
                        isExporting = forExport
                    )
                    drawMeshSolidCached(
                        cacheKey = entry.node.sharedMeshId ?: entry.node.id,
                        mesh = entry.mesh,
                        worldMatrix = drawWorld,
                        material = entry.node.material,
                        skeleton = entry.node.skeleton,
                        bonePose = entry.state.boneRotations,
                        selectionLevel = selLevel,
                        ghostAlpha = 0f,
                        ghostR = 0f,
                        ghostG = 0f,
                        ghostB = 0f,
                        mediaPlane = entry.node.mediaPlane,
                        objectLightMask = entry.node.lightMask,
                        useDualQuaternion = entry.node.useDualQuaternionSkinning,
                        weightHeatmapBoneIndex = heatmapBoneIdx,
                        nodeName = entry.node.name
                    )
                }
                if (shadingInt == 2 || (!forExport && isSelected && cfg.editorMode == EditorMode.EDIT)) {
                    drawMeshWireframeOverlay(
                        mesh = entry.mesh,
                        worldMatrix = drawWorld,
                        skeleton = entry.node.skeleton,
                        bonePose = entry.state.boneRotations,
                        viewProj = tempViewProj,
                        isEditMode = !forExport && isSelected && cfg.editorMode == EditorMode.EDIT,
                        editSubMode = cfg.editSubMode,
                        selectedElementIndex = cfg.selectedElementIndex,
                        useDualQuaternion = entry.node.useDualQuaternionSkinning
                    )
                    GLES30.glUseProgram(meshProgram)
                }
            }
            GLES30.glDepthMask(true)
        }

        // 3b-particles. Deterministic Hardware-Instanced Ambient Particles (Dust, Rain, Snow, Fireflies, Birds <= 250)
        if (particleDraws.isNotEmpty() && shadingInt != 2 && instancedMeshProgram != 0 && activeInstUniforms != null && instanceMatrixVbo != 0) {
            val skyZenithR = (zenithLin[0] * 0.48f + zenithFloorR) * iblScale
            val skyZenithG = (zenithLin[1] * 0.48f + zenithFloorG) * iblScale
            val skyZenithB = (zenithLin[2] * 0.48f + zenithFloorB) * iblScale
            val skyGroundR = (groundLin[0] * 0.40f + groundFloor) * iblScale
            val skyGroundG = (groundLin[1] * 0.40f + groundFloor) * iblScale
            val skyGroundB = (groundLin[2] * 0.40f + groundFloorB) * iblScale
            drawAmbientParticlesPass(
                u = activeInstUniforms,
                camPos = camPos,
                lightCount = lightCount,
                effectiveShadowDir = effectiveShadowDir,
                isProExportPass = isProExportPass,
                litSky = litSky,
                skyZenithR = skyZenithR,
                skyZenithG = skyZenithG,
                skyZenithB = skyZenithB,
                skyGroundR = skyGroundR,
                skyGroundG = skyGroundG,
                skyGroundB = skyGroundB,
                rimStrength = rimStrength,
                useShadows = false,
                timeSec = clothTimeSec
            )
            GLES30.glUseProgram(meshProgram)
        }

        // 3b-water. Phase 4B 60 FPS Procedural Animated Water Lakes (dual-octave Gerstner ripples + Fresnel reflection + sun sparkle)
        if (waterDraws.isNotEmpty() && shadingInt != 2 && waterLakeProgram != 0) {
            drawWaterLakePass(
                camPos = camPos,
                timeSec = clothTimeSec,
                litSky = litSky,
                sunDir = effectiveShadowDir,
                selectedNodeId = if (forExport) null else cfg.selectedNodeId
            )
            GLES30.glUseProgram(meshProgram)
        } else if (waterDraws.isNotEmpty() && shadingInt == 2) {
            for (entry in waterDraws) {
                drawMeshWireframeOverlay(
                    mesh = entry.mesh,
                    worldMatrix = entry.state.worldMatrix,
                    skeleton = null,
                    bonePose = emptyMap(),
                    viewProj = tempViewProj,
                    isEditMode = false,
                    editSubMode = cfg.editSubMode,
                    selectedElementIndex = -1,
                    useDualQuaternion = false
                )
            }
            GLES30.glUseProgram(meshProgram)
        }

        // 3b-beams. 60 FPS Fresnel-Faded Additive Volumetric God-Ray Light Beams
        // Strictly skipped when Green Screen mode is enabled to preserve pure #00FF00 chroma-key background.
        if (lightBeamDraws.isNotEmpty() && !effectiveSky.greenScreenEnabled && shadingInt != 2 && lightBeamProgram != 0) {
            drawLightBeamsPass(camPos = camPos, timeSec = clothTimeSec)
            GLES30.glUseProgram(meshProgram)
        }

        // 3c. Crisp Silhouette Outline for Low/Mid-Poly Selected Transparent Object
        if (shouldDrawSelectionOutline(cfg, forExport) && !effectiveSky.greenScreenEnabled && outlineProgram != 0) {
            val selectedTransparent = transparentDraws.firstOrNull { it.node.id == cfg.selectedNodeId }
            if (selectedTransparent != null && selectedTransparent.mesh.triangleCount <= 24_000) {
                val drawWorld = resolveBillboardWorldMatrix(selectedTransparent.node, selectedTransparent.state.worldMatrix, camPos)
                drawSelectionOutlinePass(
                    cacheKey = selectedTransparent.node.id,
                    mesh = selectedTransparent.mesh,
                    worldMatrix = drawWorld,
                    skeleton = selectedTransparent.node.skeleton,
                    bonePose = selectedTransparent.state.boneRotations,
                    viewportWidth = safeW,
                    viewportHeight = safeH,
                    isEditMode = cfg.editorMode == EditorMode.EDIT,
                    useDualQuaternion = selectedTransparent.node.useDualQuaternionSkinning
                )
            }
        }

        // 3c-svfx. Phase 7A 3-Tone Hard-Edge Stylized VFX + Dual-Mask Erosion (1:1 viewport == MP4 export, #00FF00 safe)
        if (stylizedVfxDraws.isNotEmpty() && shadingInt != 2 && stylizedVfxProgram != 0) {
            drawStylizedVfxPass(
                camPos = camPos,
                activeFrame = effectiveFrame,
                timeSec = currentTimelineTimeSec,
                greenScreenEnabled = effectiveSky.greenScreenEnabled,
                selectedNodeId = if (forExport) null else cfg.selectedNodeId
            )
            GLES30.glUseProgram(meshProgram)
        }

        // 3c-vfx. Deterministic Instanced GPU VFX Particles (<= 2,000, viewport + MP4 export)
        if (cfg.scene.vfxEmitters.isNotEmpty() && shadingInt != 2 && vfxParticleProgram != 0 && vfxVao != 0) {
            drawVfxParticlesPass(cfg, currentTimelineTimeSec)
            GLES30.glUseProgram(meshProgram)
        }

        // 3d. Pro Multi-Frame Onion Skinning Ghost Pass (Cool Cyan prev / Warm Orange next)
        // Strictly hidden in MP4/PNG export and pure #00FF00 Green Screen mode.
        if (!forExport && !effectiveSky.greenScreenEnabled &&
            (cfg.showOnionSkin || cfg.scene.onionSkin.enabled) && shadingInt != 2
        ) {
            drawOnionSkinGhosts(cfg, effectiveFrame)
        }

        // Periodically prune GPU VAOs for deleted nodes (every 120 frames)
        if (frameCounter % 120L == 0L && gpuMeshCache.size > 24) {
            val it = gpuMeshCache.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                if (frameCounter - entry.value.lastUsedFrame > 120L) {
                    entry.value.release()
                    it.remove()
                }
            }
        }

        // Phase 6A: Half-res SSAO contact shadows (live viewport FBO 0 only here; export applies on exportResolveFbo right before clarity post pass)
        if (!isPipPass && !useExportPostPipeline &&
            GlSsaoPass.shouldRunSsao(clampedRealism, effectiveSky.greenScreenEnabled)
        ) {
            ssaoPass.executeAndComposite(
                fullWidth = safeW,
                fullHeight = safeH,
                targetFbo = 0,
                viewMat = tempViewMat,
                projMat = tempProjMat,
                nearPlane = 0.05f,
                farPlane = 360f,
                config = clampedRealism,
                greenScreenEnabled = effectiveSky.greenScreenEnabled,
                opaqueDraws = opaqueDraws,
                fullscreenVao = skyVao,
                depthProgram = shadowProgram,
                uDepthModel = uShadowModel,
                uDepthViewProj = uShadowLightSpace,
                uDepthUseSkinning = uShadowUseSkinning,
                callbacks = shadowDrawCallbacks
            )
        }

        val effectiveVignette = effectiveSky.effectiveVignetteStrength()
        val impactResult = evaluateImpactFrameState(cfg.scene.impactFrames, effectiveFrame, effectiveSky.greenScreenEnabled)
        if (isPipPass) {
            GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
            return
        }
        if (!forExport) {
            // Phase 4B + 7A: Live Viewport Cinematic Vignette + Impact Frames (bypassed strictly in #00FF00 Green Screen mode)
            if ((effectiveVignette > 0.004f || impactResult.mode != 0) && vignetteOverlayProgram != 0) {
                drawVignetteOverlayPass(effectiveVignette, impactResult)
            }
            // 4. Light & Camera Viewport Markers
            gizmoOverlayRenderer.drawHelpersForLightsAndCameras(cfg.scene, evaluated, cfg.selectedNodeId, tempViewProj)

            // 5. Skeleton Armatures, White IK Joint Dots, Ground Root Ring, Eye Look-At Target & 3D IK Handles
            GLES30.glDisable(GLES30.GL_DEPTH_TEST)
            GLES30.glDisable(GLES30.GL_CULL_FACE)
            for (node in cfg.scene.nodes) {
                val skel = node.skeleton ?: continue
                val state = evaluated.nodeStates[node.id] ?: continue
                if (!state.visible) continue
                val highlightAll = node.id == cfg.selectedNodeId
                if (highlightAll && node.nodeType == NodeType.CHARACTER && cfg.editorMode != EditorMode.EDIT) {
                    gizmoOverlayRenderer.drawCharacterStudioHandles(
                        skeleton = skel,
                        worldMatrix = state.worldMatrix,
                        bonePose = state.boneRotations,
                        camPos = camPos,
                        orthographic = activeCam.orthographic,
                        orthoDistance = activeCam.distance,
                        viewportAspect = safeW.toFloat() / safeH.coerceAtLeast(1).toFloat(),
                        viewProj = tempViewProj
                    )
                }
                val showXraySkel = cfg.editorMode == EditorMode.POSE ||
                    (cfg.ikEnabled && highlightAll) ||
                    (highlightAll && (cfg.colorCodedPins || cfg.weightPaintEnabled || node.weightHeatmapEnabled))
                if (showXraySkel) {
                    gizmoOverlayRenderer.drawSkeletonOverlay(
                        skeleton = skel,
                        worldMatrix = state.worldMatrix,
                        bonePose = state.boneRotations,
                        selectedBoneId = cfg.selectedBoneId,
                        isNodeSelected = highlightAll,
                        viewProj = tempViewProj,
                        colorCodedPins = highlightAll && cfg.colorCodedPins
                    )
                    if (cfg.ikEnabled && highlightAll && !cfg.weightPaintEnabled) {
                        gizmoOverlayRenderer.drawIkHandlesOverlay(
                            skeleton = skel,
                            worldMatrix = state.worldMatrix,
                            bonePose = state.boneRotations,
                            selectedLimb = cfg.selectedIkLimb,
                            viewProj = tempViewProj
                        )
                    }
                }
                // Optional wireframe Skeleton Capsule Body Colliders (strictly live viewport only, never exported!)
                if (cfg.showBodyColliders) {
                    val capsules = CharacterBodyColliderBuilder.evaluateWorldCapsules(node, state.worldMatrix, state.boneRotations)
                    if (capsules.isNotEmpty()) {
                        gizmoOverlayRenderer.drawBodyCollidersOverlay(capsules, tempViewProj)
                    }
                }
            }

            // 5b. 3D Motion Trajectory Spline Curve + Keyframe Waypoint Dots for selected animated object
            if (cfg.selectedNodeId != null && cfg.scene.timeline.keyframes.isNotEmpty()) {
                gizmoOverlayRenderer.drawMotionTrajectoryPath(cfg.scene, cfg.selectedNodeId, tempViewProj)
            }

            // 5c. Proportional Editing Falloff Radius Circle (strictly live viewport only, NEVER rendered on export!)
            if (shouldDrawProportionalFalloffCircle(cfg, forExport = false) && cfg.selectedNodeId != null) {
                val selState = evaluated.nodeStates[cfg.selectedNodeId]
                if (selState != null && selState.visible) {
                    val pivotW = Vec3(selState.worldMatrix[12], selState.worldMatrix[13], selState.worldMatrix[14])
                    gizmoOverlayRenderer.drawProportionalFalloffCircle(
                        centerWorld = pivotW,
                        radius = cfg.proportionalEdit.radius,
                        camPos = camPos,
                        viewProj = tempViewProj
                    )
                }
            }

            // 6. Interactive 3D Transform Gizmo (Move cones / Rotate character-synced double-arcs / Scale solid cubes)
            var nextLabels = GizmoScreenLabels(viewportW = safeW, viewportH = safeH)
            if (cfg.showGizmo && cfg.selectedNodeId != null && cfg.transformTool != TransformTool.SELECT) {
                val selNode = cfg.scene.nodes.firstOrNull { it.id == cfg.selectedNodeId }
                val selState = evaluated.nodeStates[cfg.selectedNodeId]
                if (selNode != null && selState != null && selState.visible) {
                    val basis = SceneViewportPicker.computeGizmoBasis(selNode, selState, cfg.transformTool)
                    val gizmoScale = SceneViewportPicker.computeGizmoScale(
                        gizmoOrigin = basis.origin,
                        cameraPos = camPos,
                        orthographic = activeCam.orthographic,
                        orthoDistance = activeCam.distance,
                        viewportAspect = safeW.toFloat() / safeH.coerceAtLeast(1).toFloat()
                    )
                    val effectiveAxis = when (activeDragAxisOverride) {
                        GizmoAxisHit.X -> TransformAxis.X
                        GizmoAxisHit.Y -> TransformAxis.Y
                        GizmoAxisHit.Z -> TransformAxis.Z
                        else -> cfg.transformAxis
                    }
                    gizmoOverlayRenderer.drawTransformGizmo(basis, camPos, cfg.transformTool, effectiveAxis, gizmoScale, tempViewProj)
                    nextLabels = picker.computeGizmoScreenLabels(basis, cfg.transformTool, gizmoScale, tempViewMat, tempProjMat)
                }
            }
            emitGizmoLabelsIfChanged(cfg, nextLabels)
            GLES30.glEnable(GLES30.GL_DEPTH_TEST)

            // Phase 6A: Live Cinema Camera PiP Inset (strictly viewport-only; NEVER rendered during MP4/PNG export)
            if (GlCameraPipPass.shouldRenderPip(cameraPipEnabled = cfg.cameraPipEnabled, isExporting = false, viewportWidth = safeW, viewportHeight = safeH)) {
                val pipRect = GlCameraPipPass.computePipRect(
                    viewportW = safeW,
                    viewportH = safeH,
                    aspectPreset = cfg.scene.aspectRatioPreset,
                    corner = cfg.cameraPipCorner
                )
                renderSceneFrame(
                    width = pipRect.width,
                    height = pipRect.height,
                    cfg = cfg.copy(showGrid = false, showGizmo = false, showSkeleton = false, showOnionSkin = false),
                    evaluated = evaluated,
                    forExport = false,
                    activeFrame = activeFrame,
                    isPipPass = true,
                    pipRectOverride = pipRect
                )
                GLES30.glDisable(GLES30.GL_SCISSOR_TEST)
                GLES30.glViewport(0, 0, safeW, safeH)
                cameraPipPass.drawBorder(pipRect, skyVao, thicknessPx = 2.0f)
            }
        } else if (useExportPostPipeline) {
            // Pass 2 (Export Only): Resolve 4x MSAA -> Supersample Texture -> Optional SSAO -> Soft Bloom + CAS Clarity + AgX/ACES + Color Grading + Vignette + IGN Dither
            if (exportUseMsaa) {
                GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, exportMsaaFbo)
                GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, exportResolveFbo)
                GLES30.glBlitFramebuffer(
                    0, 0, exportRenderW, exportRenderH,
                    0, 0, exportRenderW, exportRenderH,
                    GLES30.GL_COLOR_BUFFER_BIT,
                    GLES30.GL_LINEAR
                )
            }
            if (GlSsaoPass.shouldRunSsao(clampedRealism, effectiveSky.greenScreenEnabled)) {
                ssaoPass.executeAndComposite(
                    fullWidth = exportRenderW,
                    fullHeight = exportRenderH,
                    targetFbo = exportResolveFbo,
                    viewMat = tempViewMat,
                    projMat = tempProjMat,
                    nearPlane = 0.05f,
                    farPlane = 360f,
                    config = clampedRealism,
                    greenScreenEnabled = effectiveSky.greenScreenEnabled,
                    opaqueDraws = opaqueDraws,
                    fullscreenVao = skyVao,
                    depthProgram = shadowProgram,
                    uDepthModel = uShadowModel,
                    uDepthViewProj = uShadowLightSpace,
                    uDepthUseSkinning = uShadowUseSkinning,
                    callbacks = shadowDrawCallbacks
                )
            }
            resolveAndApplyClarityPostPass(
                outWidth = safeW,
                outHeight = safeH,
                greenScreenEnabled = effectiveSky.greenScreenEnabled,
                bloomIntensity = if (effectiveSky.greenScreenEnabled) 0f else effectiveSky.effectiveBloomIntensity(),
                vignetteStrength = effectiveVignette,
                colorGrading = effectiveSky.colorGrading,
                toneMapMode = evalHdri.toneMapMode,
                skipMsaaBlit = true,
                impactMode = impactResult.mode,
                impactHitX = impactResult.hitX,
                impactHitY = impactResult.hitY,
                impactRadialLines = impactResult.radialLines,
                impactSafeMode = impactResult.safeMode
            )
        } else if ((effectiveVignette > 0.004f || impactResult.mode != 0) && vignetteOverlayProgram != 0) {
            drawVignetteOverlayPass(effectiveVignette, impactResult)
        }
    }

    private fun getOrBuildHorizonHills(preset: SkyEnvironmentPreset): MeshData {
        return horizonHillsCache.getOrPut(preset) {
            val hillColor = when (preset) {
                SkyEnvironmentPreset.VILLAGE_SUNSET -> 0xFF341E36
                SkyEnvironmentPreset.BRIGHT_DAYLIGHT -> 0xFF3E6359
                SkyEnvironmentPreset.NIGHT_MOON -> 0xFF101933
                else -> 0xFF28192E
            }
            SkyEnvironmentManager.buildHorizonHillsMesh(
                radius = 80f,
                segments = 72,
                baseHeight = -0.35f,
                maxPeakHeight = 8.5f,
                colorHex = hillColor
            )
        }
    }

    private fun resolveBillboardWorldMatrix(node: SceneNode, worldMatrix: FloatArray, camPos: Vec3): FloatArray {
        val mp = node.mediaPlane ?: return worldMatrix
        if (node.nodeType != NodeType.MEDIA_PLANE || !mp.billboard) return worldMatrix
        val px = worldMatrix[12]
        val py = worldMatrix[13]
        val pz = worldMatrix[14]
        val sx = sqrt(worldMatrix[0] * worldMatrix[0] + worldMatrix[1] * worldMatrix[1] + worldMatrix[2] * worldMatrix[2]).coerceAtLeast(0.01f)
        val sy = sqrt(worldMatrix[4] * worldMatrix[4] + worldMatrix[5] * worldMatrix[5] + worldMatrix[6] * worldMatrix[6]).coerceAtLeast(0.01f)
        val sz = sqrt(worldMatrix[8] * worldMatrix[8] + worldMatrix[9] * worldMatrix[9] + worldMatrix[10] * worldMatrix[10]).coerceAtLeast(0.01f)
        val forward = Vec3(camPos.x - px, camPos.y - py, camPos.z - pz).normalized()
        val worldUp = if (abs(forward.y) > 0.96f) Vec3(0f, 0f, 1f) else Vec3(0f, 1f, 0f)
        val right = worldUp.cross(forward).normalized()
        val up = forward.cross(right).normalized()
        tempBillboardMat[0] = right.x * sx;   tempBillboardMat[4] = up.x * sy;   tempBillboardMat[8] = forward.x * sz;   tempBillboardMat[12] = px
        tempBillboardMat[1] = right.y * sx;   tempBillboardMat[5] = up.y * sy;   tempBillboardMat[9] = forward.y * sz;   tempBillboardMat[13] = py
        tempBillboardMat[2] = right.z * sx;   tempBillboardMat[6] = up.z * sy;   tempBillboardMat[10] = forward.z * sz;  tempBillboardMat[14] = pz
        tempBillboardMat[3] = 0f;             tempBillboardMat[7] = 0f;          tempBillboardMat[11] = 0f;              tempBillboardMat[15] = 1f
        return tempBillboardMat
    }

    private fun resolveNodeShadingMode(globalShading: Int, mat: MaterialData): Int {
        if (globalShading == 0 || globalShading == 2 || globalShading == 3) return globalShading
        return if (mat.shaderStyle.equals("TOON", ignoreCase = true)) 3 else 1
    }

    private fun extractForwardFromMatrix(m: FloatArray): Vec3 {
        val fx = -m[8]
        val fy = -m[9]
        val fz = -m[10]
        val lenSq = fx * fx + fy * fy + fz * fz
        return if (lenSq > 1e-6f) Vec3(fx, fy, fz).normalized() else Vec3(0f, 0f, -1f)
    }

    /**
     * Computes exact 3x3 inverse-transpose of the upper-left 3x3 of column-major 4x4 [m]
     * into [out3x3] so normals remain perpendicular to surfaces under non-uniform scaling.
     */
    private fun computeNormalMatrix3x3(m: FloatArray, out3x3: FloatArray) {
        val a00 = m[0]; val a01 = m[4]; val a02 = m[8]
        val a10 = m[1]; val a11 = m[5]; val a12 = m[9]
        val a20 = m[2]; val a21 = m[6]; val a22 = m[10]

        val c00 = a11 * a22 - a12 * a21
        val c01 = -(a10 * a22 - a12 * a20)
        val c02 = a10 * a21 - a11 * a20

        val c10 = -(a01 * a22 - a02 * a21)
        val c11 = a00 * a22 - a02 * a20
        val c12 = -(a00 * a21 - a01 * a20)

        val c20 = a01 * a12 - a02 * a11
        val c21 = -(a00 * a12 - a02 * a10)
        val c22 = a00 * a11 - a01 * a10

        val det = a00 * c00 + a01 * c01 + a02 * c02
        if (abs(det) < 1e-7f) {
            out3x3[0] = 1f; out3x3[1] = 0f; out3x3[2] = 0f
            out3x3[3] = 0f; out3x3[4] = 1f; out3x3[5] = 0f
            out3x3[6] = 0f; out3x3[7] = 0f; out3x3[8] = 1f
            return
        }
        val invDet = 1f / det
        // Inverse-transpose in column-major order = cofactor matrix / det
        out3x3[0] = c00 * invDet; out3x3[1] = c10 * invDet; out3x3[2] = c20 * invDet
        out3x3[3] = c01 * invDet; out3x3[4] = c11 * invDet; out3x3[5] = c21 * invDet
        out3x3[6] = c02 * invDet; out3x3[7] = c12 * invDet; out3x3[8] = c22 * invDet
    }

    private fun drawSkyBackdrop(
        preset: BackdropPreset,
        skyMode: Int,
        cameraPitchDeg: Float,
        sunAzimuthDeg: Float,
        sunElevationDeg: Float,
        aspect: Float,
        litSky: EvaluatedSkyLighting,
        evalHdri: EvaluatedProceduralHdri
    ) {
        if (skyProgram == 0 || skyVao == 0) return
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(false)
        GLES30.glUseProgram(skyProgram)
        setColorUniform(uSkyZenith, preset.zenithHex)
        setColorUniform(uSkyHorizon, preset.horizonHex)
        setColorUniform(uSkyGround, preset.groundHex)
        setColorUniform(uSkySun, preset.sunColorHex)
        val pitchShift = (cameraPitchDeg / 180f).coerceIn(-0.35f, 0.35f)
        val azimShift = (sin(Math.toRadians(sunAzimuthDeg.toDouble())).toFloat() * 0.38f).coerceIn(-0.42f, 0.42f)
        val elevShift = ((sunElevationDeg.coerceIn(4f, 88f) / 90f) * 0.44f).coerceIn(0.04f, 0.44f)
        val sunStrength = if (skyMode == 0 || preset == BackdropPreset.STUDIO_DARK) 0.0f else 1.0f
        GLES30.glUniform1f(uSkyShift, pitchShift)
        GLES30.glUniform1f(uSkySunAzimuthShift, azimShift)
        GLES30.glUniform1f(uSkySunElevShift, elevShift)
        GLES30.glUniform1f(uSkySunStrength, sunStrength)
        GLES30.glUniform1f(uSkyAspect, aspect.coerceIn(0.45f, 3.2f))
        GLES30.glUniform1i(uSkyMode, skyMode)
        GLES30.glUniform1f(uSkyCloudDensity, litSky.cloudDensity.coerceIn(0f, 1f))
        GLES30.glUniform4f(
            uSkyHdriParams,
            if (evalHdri.enabled) 1.0f else 0.0f,
            evalHdri.preset.shaderId.toFloat(),
            evalHdri.turbidity,
            evalHdri.ozone
        )
        val skyToSunX = if (evalHdri.enabled) evalHdri.toSunDir.x else -litSky.sunDirection.x
        val skyToSunY = if (evalHdri.enabled) evalHdri.toSunDir.y else -litSky.sunDirection.y
        val skyToSunZ = if (evalHdri.enabled) evalHdri.toSunDir.z else -litSky.sunDirection.z
        GLES30.glUniform4f(
            uSkyHdriSunAndTone,
            skyToSunX,
            skyToSunY,
            skyToSunZ,
            evalHdri.exposure
        )
        GLES30.glUniform1i(uSkyHdriToneMap, evalHdri.toneMapMode.shaderId)

        // Camera world-space basis from column-major view matrix for accurate 360° equirectangular panorama sampling
        GLES30.glUniform3f(uSkyCamRight, tempViewMat[0], tempViewMat[4], tempViewMat[8])
        GLES30.glUniform3f(uSkyCamUp, tempViewMat[1], tempViewMat[5], tempViewMat[9])
        GLES30.glUniform3f(uSkyCamForward, -tempViewMat[2], -tempViewMat[6], -tempViewMat[10])
        val tanHalfFov = (1f / abs(tempProjMat[5]).coerceAtLeast(0.15f)).coerceIn(0.15f, 2.5f)
        GLES30.glUniform1f(uSkyTanHalfFov, tanHalfFov)

        val panoTexId = litSky.skyPanoramaPath?.let { textureManager.getOrLoadSkyPanoramaTexture(it) } ?: 0
        if (panoTexId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, panoTexId)
            GLES30.glUniform1i(uSkyPanoramaTex, 0)
            GLES30.glUniform1i(uSkyHasPanorama, 1)
            GLES30.glUniform1f(uSkyPanoramaRotRad, Math.toRadians(litSky.skyPanoramaRotationDeg.toDouble()).toFloat())
            GLES30.glUniform1f(uSkyPanoramaExposure, litSky.skyPanoramaExposure.coerceIn(0.1f, 4.0f))
        } else {
            GLES30.glUniform1i(uSkyHasPanorama, 0)
        }

        GLES30.glBindVertexArray(skyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun drawInfiniteStudioGrid(
        camPos: Vec3,
        camDistance: Float,
        bgHex: Long,
        useShadows: Boolean,
        groundMode: Int,
        showGridLines: Boolean,
        fogEnabled: Boolean,
        fogColorLinear: FloatArray,
        sunColorLinear: FloatArray,
        shadowLightDir: Vec3,
        heightFogDensity: Float = 0f,
        heightFogHeight: Float = 4f,
        heightFogColorLinear: FloatArray = floatArrayOf(0.48f, 0.58f, 0.72f)
    ) {
        if (infiniteGridProgram == 0 || gridVao == 0) return
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        // Slight positive depth offset prevents Z-fighting with object bottom faces resting flush on Y=0
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(1.0f, 1.0f)

        GLES30.glUseProgram(infiniteGridProgram)
        val lodScaleDist = maxOf(camDistance, abs(camPos.y) * 1.15f).coerceIn(0.20f, 260f)
        val planeExtent = if (groundMode != 0) {
            maxOf(lodScaleDist * 6.8f, 64f).coerceIn(64f, 1850f)
        } else {
            (lodScaleDist * 6.8f).coerceIn(56f, 1850f)
        }

        // Precompute standard base-10 logarithmic decade LOD once on CPU (0.001m .. 1000m)
        val logScale = log10(maxOf(lodScaleDist * 0.175, 0.0005))
        val lodFloor = floor(logScale)
        val lodFrac = (logScale - lodFloor).toFloat().coerceIn(0f, 1f)
        val cellSub = 10.0.pow(lodFloor - 1.0)
        val cellMid = 10.0.pow(lodFloor)
        val cellMajor = 10.0.pow(lodFloor + 1.0)
        fun smoothstep(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
        val wSub = 0.13f * (1f - smoothstep(0.0f, 0.90f, lodFrac))
        val wMid = 0.36f + (0.13f - 0.36f) * smoothstep(0.05f, 0.95f, lodFrac)
        val wMajor = 0.36f

        // Snap the quad origin to the current major grid step to eliminate far-zoom vertex jitter
        val snapStep = maxOf(1.0, cellMajor)
        val snapX = (floor(camPos.x.toDouble() / snapStep) * snapStep).toFloat()
        val snapZ = (floor(camPos.z.toDouble() / snapStep) * snapStep).toFloat()

        GLES30.glUniform2f(uGridSnapOriginXZ, snapX, snapZ)
        GLES30.glUniform1f(uGridPlaneExtent, planeExtent)
        GLES30.glUniformMatrix4fv(uGridViewProj, 1, false, tempViewProj, 0)
        GLES30.glUniformMatrix4fv(uGridLightSpace, 1, false, shadowPass.shadowLightSpace, 0)
        GLES30.glUniform3f(uGridCameraPos, camPos.x, camPos.y, camPos.z)
        GLES30.glUniform1f(uGridScaleDist, lodScaleDist)
        GLES30.glUniform4f(
            uGridLodCells,
            (1.0 / cellSub).toFloat(),
            (1.0 / cellMid).toFloat(),
            (1.0 / cellMajor).toFloat(),
            lodFrac
        )
        GLES30.glUniform4f(uGridLodWeights, wSub, wMid, wMajor, 0f)
        setColorUniform(uGridBgColor, bgHex)
        GLES30.glUniform1f(uGridShadowTexelSize, 1f / shadowPass.activeShadowMapSize.toFloat())
        GLES30.glUniform1i(uGridGroundMode, groundMode)
        GLES30.glUniform1i(uGridShowGridLines, if (showGridLines) 1 else 0)
        GLES30.glUniform1i(uGridFogEnabled, if (fogEnabled) 1 else 0)
        GLES30.glUniform3f(uGridFogColor, fogColorLinear[0], fogColorLinear[1], fogColorLinear[2])
        GLES30.glUniform3f(uGridSunColor, sunColorLinear[0], sunColorLinear[1], sunColorLinear[2])
        GLES30.glUniform3f(uGridShadowLightDir, shadowLightDir.x, shadowLightDir.y, shadowLightDir.z)
        GLES30.glUniform1f(uGridHeightFogDensity, heightFogDensity)
        GLES30.glUniform1f(uGridHeightFogHeight, heightFogHeight)
        GLES30.glUniform3f(
            uGridHeightFogColor,
            heightFogColorLinear[0],
            heightFogColorLinear[1],
            heightFogColorLinear[2]
        )
        if (uGridSoftShadows >= 0) GLES30.glUniform1i(uGridSoftShadows, if (activeRealismPass.softShadows) 1 else 0)
        if (uGridShadowSoftness >= 0) GLES30.glUniform1f(uGridShadowSoftness, activeRealismPass.shadowSoftness)
        if (useShadows) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, shadowPass.shadowDepthTex)
            GLES30.glUniform1i(uGridShadowMap, 4)
            GLES30.glUniform1i(uGridHasShadowMap, 1)
        } else {
            val whiteTex = textureManager.defaultWhiteTex
            if (whiteTex != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE4)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, whiteTex)
            }
            GLES30.glUniform1i(uGridShadowMap, 4)
            GLES30.glUniform1i(uGridHasShadowMap, 0)
        }

        GLES30.glBindVertexArray(gridVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, gridVertexCount)
        GLES30.glBindVertexArray(0)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glDepthMask(true)
    }

    /**
     * Renders a crisp, watertight 2-pass glowing orange silhouette contour around low/mid-poly
     * selected 3D objects. High-poly meshes (> 24K tris) use the 1-Pass Fresnel Silhouette Rim Glow.
     */
    private fun drawSelectionOutlinePass(
        cacheKey: String,
        mesh: MeshData,
        worldMatrix: FloatArray,
        skeleton: SkeletonData?,
        bonePose: Map<String, Vec3>,
        viewportWidth: Int,
        viewportHeight: Int,
        isEditMode: Boolean,
        useDualQuaternion: Boolean = true
    ) {
        if (outlineProgram == 0) return
        val gpuMesh = getOrUploadGpuMesh(cacheKey, mesh)
        GLES30.glUseProgram(outlineProgram)
        GLES30.glUniformMatrix4fv(uOutlineModel, 1, false, worldMatrix, 0)
        computeNormalMatrix3x3(worldMatrix, tempNormalMat)
        GLES30.glUniformMatrix3fv(uOutlineNormalMat, 1, false, tempNormalMat, 0)
        GLES30.glUniformMatrix4fv(uOutlineView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uOutlineProj, 1, false, tempProjMat, 0)
        GLES30.glUniform2f(uOutlineViewportSize, viewportWidth.toFloat(), viewportHeight.toFloat())

        val useSkinning = skeleton != null && skeleton.bones.isNotEmpty()
        val useDqs = useSkinning && useDualQuaternion
        GLES30.glUniform1i(uOutlineUseSkinning, if (!useSkinning) 0 else if (useDqs) 2 else 1)
        if (useSkinning) {
            val palette = getOrComputeSkinningPalette(cacheKey, skeleton, bonePose, useDqs)
            uploadBonePalette(palette)
        }

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
        GLES30.glCullFace(GLES30.GL_FRONT)

        GLES30.glBindVertexArray(gpuMesh.vaoId)
        val dpiScale = (minOf(viewportWidth, viewportHeight) / 420f).coerceIn(1.0f, 3.4f)
        val auraScale = (if (isEditMode) 1.15f else 1.0f) * dpiScale

        // 2-Pass Feathered Warm-Orange Silhouette Contour (outer glow + crisp core rim)
        GLES30.glUniform1f(uOutlinePx, 3.0f * auraScale)
        GLES30.glUniform4f(uOutlineColor, 1.0f, 0.56f, 0.12f, 0.30f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)

        GLES30.glUniform1f(uOutlinePx, 1.35f * auraScale)
        GLES30.glUniform4f(uOutlineColor, 1.0f, 0.68f, 0.22f, 0.92f)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)

        GLES30.glBindVertexArray(0)
        GLES30.glCullFace(GLES30.GL_BACK)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glDepthMask(true)
    }

    private fun drawVfxParticlesPass(cfg: RenderConfig, timeSec: Float) {
        val count = NativeVfxBridge.simulateIntoBuffer(cfg.scene.vfxEmitters, timeSec, vfxDirectBuffer)
        if (count <= 0) return

        // Extract camera right & up vectors directly from column-major view matrix
        val rx = tempViewMat[0]
        val ry = tempViewMat[4]
        val rz = tempViewMat[8]
        val ux = tempViewMat[1]
        val uy = tempViewMat[5]
        val uz = tempViewMat[9]

        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        GLES30.glUseProgram(vfxParticleProgram)
        GLES30.glUniformMatrix4fv(uVfxViewProj, 1, false, tempViewProj, 0)
        GLES30.glUniform3f(uVfxCamRight, rx, ry, rz)
        GLES30.glUniform3f(uVfxCamUp, ux, uy, uz)

        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vfxInstanceVbo)
        GLES30.glBufferSubData(
            GLES30.GL_ARRAY_BUFFER,
            0,
            count * NativeVfxBridge.BYTES_PER_PARTICLE,
            vfxDirectBuffer
        )

        GLES30.glBindVertexArray(vfxVao)
        GLES30.glDrawArraysInstanced(GLES30.GL_TRIANGLES, 0, 6, count)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glDepthMask(true)
    }

    private fun drawOnionSkinGhosts(cfg: RenderConfig, curFrame: Float) {
        val osCfg = cfg.scene.onionSkin.clamped()
        val total = cfg.scene.timeline.totalFrames.toFloat().coerceAtLeast(1f)
        val prevSteps = if (osCfg.enabled) osCfg.prevFrames else 1
        val nextSteps = if (osCfg.enabled) osCfg.nextFrames else 1
        val stepFrames = if (osCfg.enabled) osCfg.frameStep.toFloat() else 6f
        val baseOpacity = if (osCfg.enabled) osCfg.opacity else 0.28f

        // Reusable target list (zero per-frame heap allocation): prefer selected rigged/animated node
        onionSkinTargets.clear()
        val selNode = cfg.selectedNodeId?.let { id -> cfg.scene.nodes.firstOrNull { it.id == id } }
        if (selNode != null && selNode.mesh != null &&
            (selNode.skeleton != null || cfg.scene.timeline.keyframes.any { it.targetNodeId == selNode.id })
        ) {
            onionSkinTargets.add(selNode)
        } else {
            for (node in cfg.scene.nodes) {
                if (node.skeleton != null && node.mesh != null) {
                    onionSkinTargets.add(node)
                }
            }
        }
        if (onionSkinTargets.isEmpty()) return

        GLES30.glDepthMask(false)
        GLES30.glUseProgram(meshProgram)
        GLES30.glUniformMatrix4fv(uView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uProjection, 1, false, tempProjMat, 0)

        fun renderGhostAt(frame: Float, alpha: Float, r: Float, g: Float, b: Float) {
            if (abs(frame - curFrame) < 0.4f || alpha < 0.02f) return
            val eval = AnimationEvaluator.evaluate(cfg.scene, frame)
            for (node in onionSkinTargets) {
                val mesh = node.mesh ?: continue
                val st = eval.nodeStates[node.id] ?: continue
                if (!st.visible) continue
                drawMeshSolidCached(
                    cacheKey = node.id,
                    mesh = mesh,
                    worldMatrix = st.worldMatrix,
                    material = node.material,
                    skeleton = node.skeleton,
                    bonePose = st.boneRotations,
                    selectionLevel = 0,
                    ghostAlpha = alpha,
                    ghostR = r,
                    ghostG = g,
                    ghostB = b
                )
            }
        }

        // Past ghosts (-prevSteps..-1) = Cool Cyan with distance fade
        for (i in prevSteps downTo 1) {
            val falloff = 1f - (i - 1f) / (prevSteps + 0.5f)
            val f = (curFrame - i * stepFrames).coerceIn(0f, total)
            renderGhostAt(f, baseOpacity * falloff, 0.13f, 0.83f, 0.93f)
        }
        // Future ghosts (+1..+nextSteps) = Warm Orange with distance fade
        for (i in 1..nextSteps) {
            val falloff = 1f - (i - 1f) / (nextSteps + 0.5f)
            val f = (curFrame + i * stepFrames).coerceIn(0f, total)
            renderGhostAt(f, baseOpacity * falloff, 0.96f, 0.55f, 0.08f)
        }

        GLES30.glUniform1f(uGhostAlpha, 0f)
        GLES30.glDepthMask(true)
    }

    /**
     * Lightweight procedural 3D facial animation overlay attached to a rigged humanoid's head bone.
     * Renders dynamic eyelid blinks, brow expressions, and speaking mouth shapes in both viewport and MP4 export.
     */
    private fun drawProceduralFaceOverlay(
        node: SceneNode,
        state: EvaluatedNodeState,
        nodeShading: Int
    ) {
        val facial = state.facialState
        if (!facial.active) return
        if (!shouldDrawProceduralFaceOverlay(node)) return
        val skel = node.skeleton ?: return
        val headBone = skel.bones.firstOrNull { it.id == "head" } ?: return

        val restWorlds = skel.computeBoneWorldMatrices(skel.bones.associate { it.id to Vec3.ZERO })
        val restHead = restWorlds["head"] ?: return
        if (restHead[13] < 0.25f) return // Quadruped / non-standing rig guard
        val poseWorlds = skel.computeBoneWorldMatrices(state.boneRotations)
        val poseHead = poseWorlds["head"] ?: return

        val headSkinMat = Math3D.multiply(poseHead, Math3D.invert(restHead))
        val worldHeadSkin = Math3D.multiply(state.worldMatrix, headSkinMat)
        val anchor = computeProceduralFaceAnchor(node, restHead, headBone.length)
        val cx = anchor.centerX
        val fz = anchor.faceZ
        val s = anchor.scale

        GLES30.glUseProgram(meshProgram)
        GLES30.glUniform1i(uShadingMode, nodeShading)

        fun drawFaceBox(pos: Vec3, rotDeg: Vec3, scale: Vec3, mat: MaterialData) {
            val local = Math3D.createTrsMatrix(pos, rotDeg, scale)
            val world = Math3D.multiply(worldHeadSkin, local)
            drawMeshSolidCached(
                cacheKey = "__face_unit_cube__",
                mesh = faceUnitCubeMesh,
                worldMatrix = world,
                material = mat,
                skeleton = null,
                bonePose = emptyMap(),
                selectionLevel = 0,
                ghostAlpha = 0f,
                ghostR = 0f,
                ghostG = 0f,
                ghostB = 0f
            )
        }

        // 1. Dynamic 3D Eyelids, Glossy Pupils & Dual Eye Catchlight Sparkles
        val lidCover = maxOf(facial.blinkAmount, facial.eyeSquint * 0.45f).coerceIn(0f, 1f)
        val eyeY = anchor.eyeY + facial.eyeLookY * 0.008f * s
        val glanceX = facial.eyeLookX * 0.012f * s
        val wideBoost = if (facial.eyeWide > 0.08f && lidCover < 0.45f) {
            facial.eyeWide.coerceIn(0f, 1f) * (1f - lidCover)
        } else {
            0f
        }
        val eyeW = (0.064f + 0.024f * wideBoost) * s
        val eyeH = (0.048f + 0.028f * wideBoost) * s

        if (wideBoost > 0.01f) {
            val scleraScale = Vec3(eyeW, eyeH, 0.014f * s)
            val pupilScale = Vec3(eyeW * 0.44f, eyeH * 0.48f, 0.016f * s)
            drawFaceBox(Vec3(cx - 0.062f * s, eyeY, fz), Vec3.ZERO, scleraScale, faceWideScleraMat)
            drawFaceBox(Vec3(cx + 0.062f * s, eyeY, fz), Vec3.ZERO, scleraScale, faceWideScleraMat)
            drawFaceBox(Vec3(cx - 0.062f * s + glanceX, eyeY, fz + 0.004f * s), Vec3.ZERO, pupilScale, faceWidePupilMat)
            drawFaceBox(Vec3(cx + 0.062f * s + glanceX, eyeY, fz + 0.004f * s), Vec3.ZERO, pupilScale, faceWidePupilMat)
        }
        // Crisp dual eye catchlights (primary bright upper-right + soft secondary lower-left) + subtle upper lash rim
        if (lidCover < 0.68f) {
            val sparklePrimary = Vec3(0.0115f * s, 0.0115f * s, 0.007f * s)
            val sparkleSecondary = Vec3(0.0068f * s, 0.0068f * s, 0.006f * s)
            val rimScale = Vec3(eyeW * 1.06f, 0.0075f * s, 0.014f * s)
            val glintZ = if (wideBoost > 0.01f) fz + 0.012f * s else fz + 0.003f * s
            val rimY = eyeY + eyeH * 0.50f
            for (ex in listOf(cx - 0.062f * s, cx + 0.062f * s)) {
                val px = ex + glanceX
                // Primary bright upper-right glint
                drawFaceBox(Vec3(px + 0.0085f * s, eyeY + 0.0075f * s, glintZ), Vec3.ZERO, sparklePrimary, faceCatchlightPrimaryMat)
                // Secondary soft lower-left glint
                drawFaceBox(Vec3(px - 0.0075f * s, eyeY - 0.0065f * s, glintZ), Vec3.ZERO, sparkleSecondary, faceCatchlightSecondaryMat)
                // Subtle upper eyelid lash rim
                drawFaceBox(Vec3(ex, rimY, fz + 0.001f * s), Vec3.ZERO, rimScale, faceUpperEyelidRimMat)
            }
        }
        if (lidCover > 0.04f) {
            val lidH = (0.066f * s * lidCover).coerceAtLeast(0.004f * s)
            val lidY = anchor.eyeY + 0.033f * s - lidH * 0.5f
            val lidScale = Vec3(0.072f * s, lidH, 0.018f * s)
            drawFaceBox(Vec3(cx - 0.062f * s, lidY, fz + 0.002f * s), Vec3.ZERO, lidScale, faceEyelidMat)
            drawFaceBox(Vec3(cx + 0.062f * s, lidY, fz + 0.002f * s), Vec3.ZERO, lidScale, faceEyelidMat)
        }

        // 2. Dynamic 3D Eyebrows (angry V / sad / surprised raise + wide-eye lift)
        val effectiveBrowRaise = (facial.browRaise + facial.eyeWide * 0.35f).coerceIn(-1f, 1.25f)
        if (abs(facial.browTilt) > 0.05f || abs(effectiveBrowRaise) > 0.05f) {
            val browY = anchor.browY + effectiveBrowRaise * 0.022f * s
            val tiltDeg = facial.browTilt * 22f
            val browScale = Vec3(0.068f * s, 0.017f * s, 0.020f * s)
            // Negative browTilt = angry V (inner ends down), Positive = sad /\ (inner ends up)
            drawFaceBox(Vec3(cx - 0.064f * s, browY, fz + 0.003f * s), Vec3(0f, 0f, tiltDeg), browScale, faceBrowMat)
            drawFaceBox(Vec3(cx + 0.064f * s, browY, fz + 0.003f * s), Vec3(0f, 0f, -tiltDeg), browScale, faceBrowMat)
        }

        // 3. Dynamic 3D Speaking Mouth & Smile/Frown Shape
        val mouthW = (0.070f * s * facial.mouthWidth).coerceIn(0.032f * s, 0.115f * s)
        if (facial.mouthOpen > 0.04f) {
            val mouthH = (0.010f + facial.mouthOpen * 0.046f) * s
            val mouthY = anchor.mouthY - facial.mouthOpen * 0.008f * s
            drawFaceBox(
                pos = Vec3(cx, mouthY, fz - 0.003f * s),
                rotDeg = Vec3.ZERO,
                scale = Vec3(mouthW, mouthH, 0.020f * s),
                mat = faceMouthCavityMat
            )
            if (facial.mouthOpen > 0.22f && facial.mouthSmile > 0.12f) {
                drawFaceBox(
                    pos = Vec3(cx, mouthY + mouthH * 0.28f, fz + 0.003f * s),
                    rotDeg = Vec3.ZERO,
                    scale = Vec3(mouthW * 0.78f, mouthH * 0.22f, 0.012f * s),
                    mat = faceTeethMat
                )
            }
        } else if (abs(facial.mouthSmile) > 0.15f) {
            val lipTilt = facial.mouthSmile * 14f
            val halfW = mouthW * 0.52f
            val lipScale = Vec3(halfW, 0.012f * s, 0.016f * s)
            val lipY = anchor.mouthY + 0.002f * s + facial.mouthSmile * 0.004f * s
            drawFaceBox(Vec3(cx - halfW * 0.45f, lipY, fz - 0.004f * s), Vec3(0f, 0f, -lipTilt), lipScale, faceLipMat)
            drawFaceBox(Vec3(cx + halfW * 0.45f, lipY, fz - 0.004f * s), Vec3(0f, 0f, lipTilt), lipScale, faceLipMat)
        }
    }

    private fun setColorUniform(loc: Int, hex: Long) {
        GLES30.glUniform3f(
            loc,
            ((hex shr 16) and 0xFF) / 255f,
            ((hex shr 8) and 0xFF) / 255f,
            (hex and 0xFF) / 255f
        )
    }

    private fun effectiveConfigForPicking(): RenderConfig {
        val cfg = config
        val override = liveCameraOverride ?: return cfg
        return cfg.copy(scene = cfg.scene.copy(viewportCamera = override))
    }

    /**
     * Picks a 3D Transform Gizmo axis, Eye Look-At target diamond, or Ground Root Ring.
     */
    fun pickGizmoAxisAtScreenPoint(touchX: Float, touchY: Float): GizmoAxisHit =
        picker.pickGizmoAxisAtScreenPoint(effectiveConfigForPicking(), touchX, touchY)

    /**
     * Projects a 2D drag delta along the picked 3D Gizmo axis or ground plane.
     */
    fun projectAxisDragDelta(anchorWorld: Vec3, axis: GizmoAxisHit, deltaX: Float, deltaY: Float): Vec3 =
        picker.projectAxisDragDelta(anchorWorld, axis, deltaX, deltaY)

    /**
     * Computes exact 1:1 circular rotation angle delta in degrees around the active rotated gizmo axis.
     */
    fun computeRotateAxisAngleDeltaDeg(
        basis: GizmoBasis,
        axis: GizmoAxisHit,
        prevX: Float,
        prevY: Float,
        curX: Float,
        curY: Float
    ): Float = picker.computeRotateAxisAngleDeltaDeg(basis, axis, prevX, prevY, curX, curY)

    /**
     * Returns the live character/object-synced [GizmoBasis] for the currently selected node.
     */
    fun computeSelectedGizmoBasis(): GizmoBasis? {
        val cfg = config
        val selId = cfg.selectedNodeId ?: return null
        val node = cfg.scene.nodes.firstOrNull { it.id == selId } ?: return null
        val activeFrame = cfg.liveFrameProvider?.invoke() ?: cfg.scene.timeline.currentFrame
        val snap = cachedEvalSnapshot
        val evaluated = snap?.takeIf {
            it.nodes === cfg.scene.nodes &&
                it.timeline === cfg.scene.timeline &&
                it.audioTrack === cfg.scene.audioTrack &&
                it.frameBits == activeFrame.toRawBits()
        }?.evaluated ?: AnimationEvaluator.evaluate(cfg.scene, activeFrame)
        val state = evaluated.nodeStates[selId] ?: return null
        return SceneViewportPicker.computeGizmoBasis(node, state, cfg.transformTool)
    }

    private fun acquirePooledSkinPalette(): FloatArray {
        val idx = skinPalettePoolCursor++
        if (idx < skinPalettePool.size) return skinPalettePool[idx]
        val arr = FloatArray(SkeletonData.MAX_BONES * 16)
        skinPalettePool.add(arr)
        return arr
    }

    private fun getOrComputeSkinningPalette(
        cacheKey: String,
        skeleton: SkeletonData,
        bonePose: Map<String, Vec3>,
        useDualQuaternion: Boolean = false
    ): FloatArray {
        val fullKey = if (useDualQuaternion) "${cacheKey}__dqs" else cacheKey
        val existing = frameSkinPaletteCache[fullKey]
        if (existing != null) return existing
        val outSlot = acquirePooledSkinPalette()
        NativeTurboBatchBridge.evaluateSkeletonBatch(
            skeleton = skeleton,
            poseOverrides = bonePose,
            packDualQuat = useDualQuaternion,
            outSkinPalette = outSlot,
            scratch = skinScratchBuffer
        )
        frameSkinPaletteCache[fullKey] = outSlot
        return outSlot
    }

    private fun emitGizmoLabelsIfChanged(cfg: RenderConfig, next: GizmoScreenLabels) {
        val cb = cfg.onGizmoLabelsUpdated ?: return
        val prev = lastEmittedGizmoLabels
        fun pairChanged(a: Pair<Float, Float>?, b: Pair<Float, Float>?): Boolean {
            if ((a == null) != (b == null)) return true
            if (a == null || b == null) return false
            return abs(a.first - b.first) >= 1.25f || abs(a.second - b.second) >= 1.25f
        }
        val changed = prev == null ||
            prev.viewportW != next.viewportW ||
            prev.viewportH != next.viewportH ||
            pairChanged(prev.xPos, next.xPos) ||
            pairChanged(prev.yPos, next.yPos) ||
            pairChanged(prev.zPos, next.zPos)
        if (changed) {
            lastEmittedGizmoLabels = next
            cb(next)
        }
    }

    /**
     * Picks an interactive 3D IK handle (diamond) if touch lands within generous touch radius.
     */
    fun pickIkHandleAtScreenPoint(touchX: Float, touchY: Float): Pair<String, IkLimb>? =
        picker.pickIkHandleAtScreenPoint(effectiveConfigForPicking(), touchX, touchY)

    fun getIkHandleWorldPos(nodeId: String, limb: IkLimb): Vec3? =
        picker.getIkHandleWorldPos(config, nodeId, limb)

    /**
     * Maps a 2D screen drag offset onto the camera-facing 3D plane passing through [anchorWorld],
     * giving natural 1:1 finger-to-limb IK manipulation from any orbit angle.
     */
    fun projectScreenDragToWorldPoint(anchorWorld: Vec3, deltaX: Float, deltaY: Float): Vec3 =
        picker.projectScreenDragToWorldPoint(anchorWorld, deltaX, deltaY)

    /**
     * Unprojects a screen touch (x, y) into a 3D world ray and picks the nearest visible object or bone.
     */
    fun pickAtScreenPoint(touchX: Float, touchY: Float): Pair<String?, String?> =
        picker.pickAtScreenPoint(effectiveConfigForPicking(), touchX, touchY)

    /**
     * Raycasts a 2D viewport touch against the currently selected node's 3D triangle mesh
     * and returns the local-space surface hit point for live 3D Weight Paint strokes.
     */
    fun raycastSelectedMeshLocalPoint(touchX: Float, touchY: Float): Vec3? {
        val cfg = effectiveConfigForPicking()
        val selId = cfg.selectedNodeId ?: return null
        return picker.raycastMeshLocalHit(cfg, touchX, touchY, selId)
    }

    /**
     * Raycasts a 2D viewport touch against the currently selected node's 3D triangle mesh
     * and returns local hit position + triangle index + barycentric UV for live 3D Texture Painting.
     */
    fun raycastSelectedMeshSurfaceHit(touchX: Float, touchY: Float): SceneViewportPicker.MeshSurfaceHit? {
        val cfg = effectiveConfigForPicking()
        val selId = cfg.selectedNodeId ?: return null
        return picker.raycastMeshSurfaceHit(cfg, touchX, touchY, selId)
    }

    private fun uploadBonePalette(palette: FloatArray) {
        if (bonePaletteUbo == 0) return
        val count = minOf(palette.size, SkeletonData.MAX_BONES * 16)
        bonePaletteUploadBuffer.clear()
        bonePaletteUploadBuffer.put(palette, 0, count)
        bonePaletteUploadBuffer.flip()
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, bonePaletteUbo)
        GLES30.glBufferSubData(GLES30.GL_UNIFORM_BUFFER, 0, count * 4, bonePaletteUploadBuffer)
        GLES30.glBindBufferBase(GLES30.GL_UNIFORM_BUFFER, 0, bonePaletteUbo)
        GLES30.glBindBuffer(GLES30.GL_UNIFORM_BUFFER, 0)
    }

    /**
     * Computes view and projection matrices.
     * For an active Scene Camera (CAMERA_VIEW or export), uses the camera's own world position and
     * rotation (looking along local -Z with local +Y up) rather than forcing it to stare at orbit cam.target.
     */
    private fun computeCameraMatricesInto(
        scene: SceneDocument,
        cam: ViewportCameraState,
        evaluated: EvaluatedScene,
        aspect: Float,
        forExport: Boolean,
        viewMat: FloatArray,
        projMat: FloatArray
    ): Vec3 {
        if (cam.preset == CameraPreset.CAMERA_VIEW || forExport) {
            val directorPose = CinematicCameraEngine.resolveDirectorCamera(
                scene = scene,
                evaluated = evaluated,
                frame = evaluated.frame,
                fps = scene.timeline.fps
            )
            if (directorPose != null) {
                Matrix.setLookAtM(
                    viewMat, 0,
                    directorPose.eye.x, directorPose.eye.y, directorPose.eye.z,
                    directorPose.target.x, directorPose.target.y, directorPose.target.z,
                    directorPose.up.x, directorPose.up.y, directorPose.up.z
                )
                Matrix.perspectiveM(
                    projMat, 0,
                    directorPose.fovDeg, aspect, directorPose.nearClip, directorPose.farClip
                )
                return directorPose.eye
            }
        }

        val (yaw, pitch) = SceneViewportPicker.resolveOrbitAngles(cam.preset, cam.yawDeg, cam.pitchDeg)
        val dist = cam.distance.coerceIn(SceneViewportPicker.MIN_CAMERA_DISTANCE, SceneViewportPicker.MAX_CAMERA_DISTANCE)
        val eye = Math3D.orbitCameraPosition(cam.target, yaw, pitch, dist)
        Matrix.setLookAtM(viewMat, 0, eye.x, eye.y, eye.z, cam.target.x, cam.target.y, cam.target.z, 0f, 1f, 0f)

        val dynamicNear = (dist * 0.008f).coerceIn(0.015f, 0.5f)
        val dynamicFar = maxOf(SceneViewportPicker.CAMERA_FAR, dist * 8f).coerceIn(360f, 2400f)
        if (cam.orthographic) {
            val halfH = (dist * SceneViewportPicker.ORTHO_HALF_HEIGHT_FACTOR).coerceAtLeast(0.06f)
            val halfW = halfH * aspect
            Matrix.orthoM(projMat, 0, -halfW, halfW, -halfH, halfH, dynamicNear, dynamicFar)
        } else {
            Matrix.perspectiveM(projMat, 0, SceneViewportPicker.CAMERA_FOV_DEG, aspect, dynamicNear, dynamicFar)
        }
        return eye
    }

    private fun getOrUploadGpuMesh(cacheKey: String, mesh: MeshData): GpuMeshHandle {
        val existing = gpuMeshCache[cacheKey]
        if (existing != null &&
            existing.version == mesh.version &&
            existing.vertexCount == mesh.vertexCount &&
            existing.indexCount == mesh.indices.size
        ) {
            existing.lastUsedFrame = frameCounter
            return existing
        }
        existing?.release()

        val vaoArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        val vao = vaoArr[0]
        val vbos = IntArray(8)
        GLES30.glGenBuffers(8, vbos, 0)

        GLES30.glBindVertexArray(vao)

        fun uploadFloatAttr(vbo: Int, loc: Int, comps: Int, data: FloatArray) {
            val buf = allocateDirectFloatBuffer(data.size).apply { put(data); position(0) }
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, data.size * 4, buf, GLES30.GL_STATIC_DRAW)
            GLES30.glEnableVertexAttribArray(loc)
            GLES30.glVertexAttribPointer(loc, comps, GLES30.GL_FLOAT, false, 0, 0)
        }

        val vc = mesh.vertexCount.coerceAtLeast(1)
        val posArr = if (mesh.vertices.size >= vc * 3) mesh.vertices else FloatArray(vc * 3)
        val normArr = if (mesh.normals.size >= vc * 3) {
            mesh.normals
        } else {
            FloatArray(vc * 3) { idx -> if (idx % 3 == 1) 1f else 0f }.also { out ->
                mesh.normals.copyInto(out, 0, 0, minOf(mesh.normals.size, out.size))
            }
        }
        val uvArr = if (mesh.uvs.size >= vc * 2) {
            mesh.uvs
        } else {
            FloatArray(vc * 2).also { out ->
                mesh.uvs.copyInto(out, 0, 0, minOf(mesh.uvs.size, out.size))
            }
        }
        val jIdxFloats = FloatArray(vc * 4) { idx ->
            if (idx < mesh.jointIndices.size) mesh.jointIndices[idx].toFloat() else 0f
        }
        val jWgtArr = if (mesh.jointWeights.size >= vc * 4) {
            mesh.jointWeights
        } else {
            FloatArray(vc * 4) { idx -> if (idx % 4 == 0) 1f else 0f }.also { out ->
                mesh.jointWeights.copyInto(out, 0, 0, minOf(mesh.jointWeights.size, out.size))
            }
        }
        val cArr = if (mesh.colors.size >= vc * 3) {
            mesh.colors
        } else {
            FloatArray(vc * 3) { 1f }.also { out ->
                mesh.colors.copyInto(out, 0, 0, minOf(mesh.colors.size, out.size))
            }
        }

        // High-poly meshes (>32K verts) already carry smooth normals and use 1-Pass Fresnel Rim Glow,
        // so bypass the HashMap smooth-normal pass to avoid a 40+ MB GL-thread allocation spike on 60 MB imports.
        val smoothNormArr = if (vc <= 32_000) {
            computePositionAveragedSmoothNormals(posArr, normArr, vc)
        } else {
            normArr
        }

        uploadFloatAttr(vbos[0], 0, 3, posArr)
        uploadFloatAttr(vbos[1], 1, 3, normArr)
        uploadFloatAttr(vbos[2], 2, 2, uvArr)
        uploadFloatAttr(vbos[3], 3, 4, jIdxFloats)
        uploadFloatAttr(vbos[4], 4, 4, jWgtArr)
        uploadFloatAttr(vbos[5], 5, 3, cArr)
        uploadFloatAttr(vbos[6], 6, 3, smoothNormArr)

        val safeIndices = IntArray(mesh.indices.size) { i ->
            mesh.indices[i].coerceIn(0, vc - 1)
        }
        val iBuf = ByteBuffer.allocateDirect(safeIndices.size * 4).order(ByteOrder.nativeOrder()).asIntBuffer().apply {
            put(safeIndices)
            position(0)
        }
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, vbos[7])
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, safeIndices.size * 4, iBuf, GLES30.GL_STATIC_DRAW)

        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        val handle = GpuMeshHandle(
            version = mesh.version,
            vertexCount = mesh.vertexCount,
            indexCount = mesh.indices.size,
            vaoId = vao,
            vboIds = vbos,
            lastUsedFrame = frameCounter
        )
        gpuMeshCache[cacheKey] = handle
        return handle
    }

    /**
     * Simulates Verlet cloth vertices & smooth normals into reusable buffers and updates
     * the existing GPU VBOs (positions + normals + smooth normals) in-place with zero heap churn.
     */
    private fun updateClothGpuMesh(
        cacheKey: String,
        baseMesh: MeshData,
        config: ClothSimConfig,
        timeSec: Float
    ) {
        val vc = baseMesh.vertexCount
        if (vc <= 0) return
        val neededFloats = vc * 3
        if (clothPosBuffer.size < neededFloats) {
            clothPosBuffer = FloatArray(neededFloats)
            clothNormBuffer = FloatArray(neededFloats)
        }
        if (clothUploadFloatBuffer.capacity() < neededFloats) {
            clothUploadFloatBuffer = allocateDirectFloatBuffer(neededFloats)
        }

        ClothPhysicsSolver.simulateClothVertexPositions(
            baseMesh = baseMesh,
            config = config,
            timeSec = timeSec,
            outPositions = clothPosBuffer,
            outNormals = clothNormBuffer
        )

        val gpuMesh = getOrUploadGpuMesh(cacheKey, baseMesh)
        if (gpuMesh.vboIds.size < 7) return

        // Update position VBO (slot 0)
        clothUploadFloatBuffer.clear()
        clothUploadFloatBuffer.put(clothPosBuffer, 0, neededFloats)
        clothUploadFloatBuffer.flip()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gpuMesh.vboIds[0])
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, neededFloats * 4, clothUploadFloatBuffer)

        // Update vertex normal VBO (slot 1) and smooth normal VBO (slot 6)
        clothUploadFloatBuffer.clear()
        clothUploadFloatBuffer.put(clothNormBuffer, 0, neededFloats)
        clothUploadFloatBuffer.flip()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gpuMesh.vboIds[1])
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, neededFloats * 4, clothUploadFloatBuffer)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gpuMesh.vboIds[6])
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, neededFloats * 4, clothUploadFloatBuffer)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    /**
     * Uploads simulated VBD+DAT character cloth vertex positions, smooth normals, and (if torn or restored)
     * active triangle index buffer into the cached GPU mesh handle without allocating new VAOs/VBOs.
     */
    private fun uploadSimulatedClothBuffers(
        cacheKey: String,
        baseMesh: MeshData,
        positions: FloatArray,
        normals: FloatArray,
        activeIndices: IntArray
    ) {
        val vc = baseMesh.vertexCount
        if (vc <= 0) return
        val neededFloats = vc * 3
        if (positions.size < neededFloats || normals.size < neededFloats) return
        if (clothUploadFloatBuffer.capacity() < neededFloats) {
            clothUploadFloatBuffer = allocateDirectFloatBuffer(neededFloats)
        }
        val gpuMesh = getOrUploadGpuMesh(cacheKey, baseMesh)
        if (gpuMesh.vboIds.size < 8) return

        clothUploadFloatBuffer.clear()
        clothUploadFloatBuffer.put(positions, 0, neededFloats)
        clothUploadFloatBuffer.flip()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gpuMesh.vboIds[0])
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, neededFloats * 4, clothUploadFloatBuffer)

        clothUploadFloatBuffer.clear()
        clothUploadFloatBuffer.put(normals, 0, neededFloats)
        clothUploadFloatBuffer.flip()
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gpuMesh.vboIds[1])
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, neededFloats * 4, clothUploadFloatBuffer)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gpuMesh.vboIds[6])
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, neededFloats * 4, clothUploadFloatBuffer)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)

        // Update element index buffer whenever tearing removes or Undo restores triangles
        if (gpuMesh.indexCount != activeIndices.size) {
            val idxCount = activeIndices.size
            if (clothUploadIntBuffer.capacity() < idxCount.coerceAtLeast(1)) {
                clothUploadIntBuffer = ByteBuffer.allocateDirect(idxCount.coerceAtLeast(1) * 4)
                    .order(ByteOrder.nativeOrder())
                    .asIntBuffer()
            }
            clothUploadIntBuffer.clear()
            if (idxCount > 0) {
                clothUploadIntBuffer.put(activeIndices, 0, idxCount)
            }
            clothUploadIntBuffer.flip()
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, gpuMesh.vboIds[7])
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, idxCount * 4, clothUploadIntBuffer, GLES30.GL_DYNAMIC_DRAW)
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, 0)
            gpuMesh.indexCount = idxCount
        }
    }

    private fun drawMeshSolidCached(
        cacheKey: String,
        mesh: MeshData,
        worldMatrix: FloatArray,
        material: MaterialData,
        skeleton: SkeletonData?,
        bonePose: Map<String, Vec3>,
        selectionLevel: Int,
        ghostAlpha: Float,
        ghostR: Float,
        ghostG: Float,
        ghostB: Float,
        mediaPlane: MediaPlaneData? = null,
        objectLightMask: Int = LightMasks.ALL,
        useDualQuaternion: Boolean = true,
        weightHeatmapBoneIndex: Int = -1,
        nodeName: String = ""
    ) {
        GLES30.glUseProgram(meshProgram)
        GLES30.glUniformMatrix4fv(uModel, 1, false, worldMatrix, 0)
        computeNormalMatrix3x3(worldMatrix, tempNormalMat)
        GLES30.glUniformMatrix3fv(uNormalMatrix, 1, false, tempNormalMat, 0)

        val baseHex = material.baseColor
        val emHex = material.emissionColor
        GLES30.glUniform3f(
            uBaseColor,
            ((baseHex shr 16) and 0xFF) / 255f,
            ((baseHex shr 8) and 0xFF) / 255f,
            (baseHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(uRoughness, material.roughness.coerceIn(0.04f, 1f))
        GLES30.glUniform1f(uMetallic, material.metallic.coerceIn(0f, 1f))
        GLES30.glUniform1f(uOpacity, material.opacity.coerceIn(0f, 1f))
        GLES30.glUniform1f(uSubsurface, material.subsurface.coerceIn(0f, 1f))
        GLES30.glUniform1f(uWetness, material.wetness.coerceIn(0f, 1f))
        GLES30.glUniform1i(uToonSteps, material.toonSteps.coerceIn(2, 4))
        GLES30.glUniform1f(uToonOutlineWidth, material.toonOutlineWidth.coerceIn(0f, 0.08f))
        GLES30.glUniform1f(uToonRimStrength, material.toonRimStrength.coerceIn(0f, 1.5f))
        GLES30.glUniform1i(uToonSmoothFace, if (material.smoothFaceNormals) 1 else 0)
        GLES30.glUniform1i(uObjectLightMask, objectLightMask)
        val tintHex = material.proceduralTintColor
        val secHex = material.proceduralSecondaryColor
        val sssHex = material.sssColor
        val tmUniform = if (activeGreenScreenEnabled) -1.0f else activeToneMapMode.shaderId.toFloat()
        GLES30.glUniform4f(uProcPbrParams, 0f, 1f, 0f, 0f)
        GLES30.glUniform4f(
            uProcPbrTint,
            ((tintHex shr 16) and 0xFF) / 255f,
            ((tintHex shr 8) and 0xFF) / 255f,
            (tintHex and 0xFF) / 255f,
            if (material.vaultMaterialId != null) 1.0f else 0.0f
        )
        GLES30.glUniform4f(
            uProcPbrSecondary,
            ((secHex shr 16) and 0xFF) / 255f,
            ((secHex shr 8) and 0xFF) / 255f,
            (secHex and 0xFF) / 255f,
            material.proceduralWeaveFreq.coerceIn(0.25f, 8f)
        )
        GLES30.glUniform4f(
            uSkinCoatParams,
            material.clearcoat.coerceIn(0f, 1f),
            material.clearcoatRoughness.coerceIn(0.03f, 0.85f),
            material.aoStrength.coerceIn(0f, 1f),
            tmUniform
        )
        GLES30.glUniform4f(
            uSssColorAndFlag,
            ((sssHex shr 16) and 0xFF) / 255f,
            ((sssHex shr 8) and 0xFF) / 255f,
            (sssHex and 0xFF) / 255f,
            1.0f
        )
        val rTint = material.refractionTintColor
        if (uGlassParams >= 0) {
            GLES30.glUniform4f(
                uGlassParams,
                material.ior.coerceIn(1.0f, 2.5f),
                material.reflectionStrength.coerceIn(0f, 1f),
                material.rippleStrength.coerceIn(0f, 1f),
                if (activeRealismPass.glassRefractionEnabled) 1.0f else 0.0f
            )
        }
        if (uRefractionTint >= 0) {
            GLES30.glUniform3f(
                uRefractionTint,
                ((rTint shr 16) and 0xFF) / 255f,
                ((rTint shr 8) and 0xFF) / 255f,
                (rTint and 0xFF) / 255f
            )
        }
        val foliageMode = detectFoliageWindMode(nodeName, material)
        if (uFoliageWind >= 0) {
            when (foliageMode) {
                1 -> GLES30.glUniform4f(uFoliageWind, currentTimelineTimeSec, 0.11f, 2.2f, 1.0f)
                2 -> GLES30.glUniform4f(uFoliageWind, currentTimelineTimeSec, 0.065f, 1.65f, 2.0f)
                else -> GLES30.glUniform4f(uFoliageWind, 0f, 0f, 0f, 0f)
            }
        }
        if (uFoliageTranslucency >= 0) {
            GLES30.glUniform1f(
                uFoliageTranslucency,
                when (foliageMode) {
                    1 -> 0.55f
                    2 -> 0.62f
                    else -> 0f
                }
            )
        }
        GLES30.glUniform3f(
            uEmissionColor,
            ((emHex shr 16) and 0xFF) / 255f,
            ((emHex shr 8) and 0xFF) / 255f,
            (emHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(uEmissionStrength, material.emissionStrength.coerceAtLeast(0f))
        GLES30.glUniform1f(uUvScale, material.uvScale.coerceIn(0.1f, 16f))
        GLES30.glUniform1f(uNormalStrength, material.normalStrength)
        val isUnlit = material.unlit || material.shaderStyle.equals("UNLIT", ignoreCase = true) || mediaPlane != null
        GLES30.glUniform1i(uUnlit, if (isUnlit) 1 else 0)
        GLES30.glUniform1i(uIsSelected, selectionLevel)
        GLES30.glUniform1i(uUseVertexColors, if (mesh.useVertexColors) 1 else 0)
        GLES30.glUniform3f(uGhostColor, ghostR, ghostG, ghostB)
        GLES30.glUniform1f(uGhostAlpha, ghostAlpha)

        // Media / 3D VFX Plane chroma-key & emissive boost uniforms
        val chromaInt = when (mediaPlane?.chromaKeyMode) {
            ChromaKeyMode.BLACK -> 1
            ChromaKeyMode.GREEN -> 2
            else -> 0
        }
        GLES30.glUniform1i(uChromaKeyMode, chromaInt)
        GLES30.glUniform1f(uChromaThreshold, (mediaPlane?.chromaThreshold ?: 0.18f).coerceIn(0.02f, 0.85f))
        GLES30.glUniform1f(uEmissiveBoost, (mediaPlane?.emissiveBoost ?: 1.0f).coerceIn(0.5f, 4.0f))

        // Face Culling (AUTO/NONE or doubleSided/alphaCutout = double-sided)
        val effectiveCull = if (mediaPlane != null || material.doubleSided || material.alphaCutoutEnabled) CullMode.NONE else material.cullMode
        when (effectiveCull) {
            CullMode.BACK -> {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_BACK)
            }
            CullMode.FRONT -> {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_FRONT)
            }
            CullMode.AUTO, CullMode.NONE -> {
                GLES30.glDisable(GLES30.GL_CULL_FACE)
            }
        }

        val defaultTex = textureManager.defaultWhiteTex
        GLES30.glUniform1i(uHasTexture, 0)
        GLES30.glUniform1i(uHasMetallicMap, 0)
        GLES30.glUniform1i(uHasRoughnessMap, 0)
        GLES30.glUniform1i(uHasNormalMap, 0)
        GLES30.glUniform1i(uHasReflectionMap, 0)
        if (uHasEmissiveMask >= 0) GLES30.glUniform1i(uHasEmissiveMask, 0)
        val fbRect = if (material.hasFlipbookAnimation) {
            NativePbrUvKitBridge.computeFlipbookUvRect(
                rows = material.flipbookRows,
                cols = material.flipbookCols,
                fps = material.flipbookFps,
                loopMode = material.flipbookLoopMode,
                timeSec = currentTimelineTimeSec
            )
        } else {
            FlipbookUvRect(0f, 0f, 1f, 1f, 0)
        }
        if (uFlipbookUvRect >= 0) GLES30.glUniform4f(uFlipbookUvRect, fbRect.uOffset, fbRect.vOffset, fbRect.uScale, fbRect.vScale)
        if (uEmissiveIntensity >= 0) GLES30.glUniform1f(uEmissiveIntensity, material.emissiveIntensity.coerceIn(0f, 5f))
        if (uAlphaCutoutEnabled >= 0) GLES30.glUniform1i(uAlphaCutoutEnabled, if (material.alphaCutoutEnabled) 1 else 0)
        if (uAlphaCutoff >= 0) GLES30.glUniform1f(uAlphaCutoff, material.alphaCutoff.coerceIn(0.05f, 0.95f))

        if (ghostAlpha <= 0.001f) {
            val livePaintCanvas = com.example.engine.model.TexturePaintEngine.getCanvas(cacheKey)
            val livePaintTexId = if (livePaintCanvas != null) {
                textureManager.getOrUpdatePaintCanvasTexture(livePaintCanvas)
            } else {
                0
            }
            val mediaTexId = mediaPlane?.localCachePath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
            val bakedTriplet = if (
                livePaintTexId == 0 &&
                mediaTexId == 0 &&
                material.usesBakedPbrMaps &&
                material.texturePath.isNullOrBlank() &&
                material.skinPreset.isNullOrBlank()
            ) {
                textureManager.getOrUploadBakedVaultMaps(material)
            } else {
                null
            }

            if (bakedTriplet != null) {
                // 1:1 C++-baked 512x512 seamless world-space triplanar PBR maps
                val worldTileRate = (material.proceduralPbrScale * 0.34f).coerceIn(0.15f, 8.0f)
                val bumpStrength = material.proceduralBumpStrength.coerceIn(0f, 1.5f)
                GLES30.glUniform4f(
                    uProcPbrParams,
                    1.0f,
                    worldTileRate,
                    bumpStrength,
                    material.proceduralWear.coerceIn(0f, 1f)
                )
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bakedTriplet.albedoTex)
                GLES30.glUniform1i(uTexture, 0)
                GLES30.glUniform1i(uHasTexture, 1)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bakedTriplet.roughAoHeightTex)
                GLES30.glUniform1i(uRoughnessMap, 2)
                GLES30.glUniform1i(uHasRoughnessMap, 1)

                GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bakedTriplet.normalTex)
                GLES30.glUniform1i(uNormalMap, 3)
                GLES30.glUniform1i(uHasNormalMap, 1)
            } else {
                // Standard UV Albedo / Live 3D Texture Paint / Media / Skin Preset texture path
                val texId = when {
                    livePaintTexId != 0 -> livePaintTexId
                    mediaTexId != 0 -> mediaTexId
                    else -> textureManager.getOrLoadMaterialTexture(material, exportHighQuality)
                }
                if (texId != 0) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                    val minFilter = if (material.pixelBlend) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_NEAREST
                    val magFilter = if (material.pixelBlend) GLES30.GL_LINEAR else GLES30.GL_NEAREST
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, minFilter)
                    GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, magFilter)
                    GLES30.glUniform1i(uTexture, 0)
                    GLES30.glUniform1i(uHasTexture, 1)
                } else {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
                }

                val metalTexId = material.metallicMapPath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
                if (metalTexId != 0) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, metalTexId)
                    GLES30.glUniform1i(uMetallicMap, 1)
                    GLES30.glUniform1i(uHasMetallicMap, 1)
                } else {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
                }

                val roughTexId = material.roughnessMapPath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
                if (roughTexId != 0) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roughTexId)
                    GLES30.glUniform1i(uRoughnessMap, 2)
                    GLES30.glUniform1i(uHasRoughnessMap, 1)
                } else {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
                }

                val normalTexId = textureManager.getOrLoadMaterialNormalTexture(material, exportHighQuality)
                if (normalTexId != 0) {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, normalTexId)
                    GLES30.glUniform1i(uNormalMap, 3)
                    GLES30.glUniform1i(uHasNormalMap, 1)
                } else {
                    GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                    GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
                }
            }

            // Texture unit 5: Reflection Map (equirectangular environment reflection)
            val reflTexId = material.reflectionMapPath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
            if (reflTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, reflTexId)
                GLES30.glUniform1i(uReflectionMap, 5)
                GLES30.glUniform1i(uHasReflectionMap, 1)
            } else {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
            }

            // Texture unit 6: Emissive Glow Mask Map
            val emMaskTexId = material.emissiveMaskPath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
            if (emMaskTexId != 0 && uEmissiveMaskTex >= 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE6)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, emMaskTexId)
                GLES30.glUniform1i(uEmissiveMaskTex, 6)
                if (uHasEmissiveMask >= 0) GLES30.glUniform1i(uHasEmissiveMask, 1)
            } else {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE6)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
            }
        }

        val useSkinning = skeleton != null && skeleton.bones.isNotEmpty()
        val useDqs = useSkinning && useDualQuaternion
        GLES30.glUniform1i(uUseSkinning, if (!useSkinning) 0 else if (useDqs) 2 else 1)
        if (uWeightHeatmapBone >= 0) {
            GLES30.glUniform1i(uWeightHeatmapBone, if (useSkinning) weightHeatmapBoneIndex else -1)
        }
        if (useSkinning) {
            val palette = getOrComputeSkinningPalette(cacheKey, skeleton, bonePose, useDqs)
            uploadBonePalette(palette)
        }

        val gpuMesh = getOrUploadGpuMesh(cacheKey, mesh)
        GLES30.glBindVertexArray(gpuMesh.vaoId)
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        GLES30.glBindVertexArray(0)
        if (effectiveCull == CullMode.BACK || effectiveCull == CullMode.FRONT) {
            GLES30.glDisable(GLES30.GL_CULL_FACE)
        }
    }

    private fun getCachedMeshSignature(mesh: MeshData): String {
        val existing = meshSignatureCache[mesh.version]
        if (existing != null) return existing
        if (meshSignatureCache.size >= 512) {
            meshSignatureCache.clear()
        }
        val sig = InstancedBatchPlanner.computeMeshSignature(mesh)
        meshSignatureCache[mesh.version] = sig
        return sig
    }

    /**
     * Zero-allocation per-frame world bounding-sphere frustum visibility test.
     * Local bounding sphere `[cx, cy, cz, radius]` is computed once per `mesh.version`
     * and cached in `localSphereCache`.
     */
    private fun isEntryInFrustum(entry: MeshDrawEntry): Boolean {
        val mesh = entry.mesh
        val verts = mesh.vertices
        if (verts.isEmpty()) return false
        var bounds = localSphereCache[mesh.version]
        if (bounds == null || bounds.size < 10) {
            if (localSphereCache.size >= 1024) {
                localSphereCache.clear()
            }
            var minX = Float.POSITIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var minZ = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            var maxZ = Float.NEGATIVE_INFINITY
            var i = 0
            while (i + 2 < verts.size) {
                val vx = verts[i]
                val vy = verts[i + 1]
                val vz = verts[i + 2]
                if (vx < minX) minX = vx
                if (vy < minY) minY = vy
                if (vz < minZ) minZ = vz
                if (vx > maxX) maxX = vx
                if (vy > maxY) maxY = vy
                if (vz > maxZ) maxZ = vz
                i += 3
            }
            val cx = (minX + maxX) * 0.5f
            val cy = (minY + maxY) * 0.5f
            val cz = (minZ + maxZ) * 0.5f
            val hx = (maxX - minX) * 0.5f
            val hy = (maxY - minY) * 0.5f
            val hz = (maxZ - minZ) * 0.5f
            val radius = kotlin.math.sqrt(hx * hx + hy * hy + hz * hz).coerceAtLeast(0.05f)
            bounds = floatArrayOf(cx, cy, cz, radius, minX, minY, minZ, maxX, maxY, maxZ)
            localSphereCache[mesh.version] = bounds
        }

        val lcx = bounds[0]
        val lcy = bounds[1]
        val lcz = bounds[2]
        val wm = entry.state.worldMatrix

        // Skinned meshes can deform outside their rest AABB -> pad generously via conservative bounding sphere
        if (entry.node.skeleton != null) {
            val wx = wm[0] * lcx + wm[4] * lcy + wm[8] * lcz + wm[12]
            val wy = wm[1] * lcx + wm[5] * lcy + wm[9] * lcz + wm[13]
            val wz = wm[2] * lcx + wm[6] * lcy + wm[10] * lcz + wm[14]
            val sxSq = wm[0] * wm[0] + wm[1] * wm[1] + wm[2] * wm[2]
            val sySq = wm[4] * wm[4] + wm[5] * wm[5] + wm[6] * wm[6]
            val szSq = wm[8] * wm[8] + wm[9] * wm[9] + wm[10] * wm[10]
            val maxScale = kotlin.math.sqrt(maxOf(sxSq, sySq, szSq)).coerceAtLeast(0.01f)
            return frustumCuller.isSphereVisible(wx, wy, wz, bounds[3] * maxScale * 1.25f)
        }

        // Arvo's zero-allocation world-space AABB transform + tight 6-plane AABB frustum cull
        val hx = (bounds[7] - bounds[4]) * 0.5f
        val hy = (bounds[8] - bounds[5]) * 0.5f
        val hz = (bounds[9] - bounds[6]) * 0.5f
        val wcx = wm[0] * lcx + wm[4] * lcy + wm[8] * lcz + wm[12]
        val wcy = wm[1] * lcx + wm[5] * lcy + wm[9] * lcz + wm[13]
        val wcz = wm[2] * lcx + wm[6] * lcy + wm[10] * lcz + wm[14]
        val ex = kotlin.math.abs(wm[0]) * hx + kotlin.math.abs(wm[4]) * hy + kotlin.math.abs(wm[8]) * hz + 0.05f
        val ey = kotlin.math.abs(wm[1]) * hx + kotlin.math.abs(wm[5]) * hy + kotlin.math.abs(wm[9]) * hz + 0.05f
        val ez = kotlin.math.abs(wm[2]) * hx + kotlin.math.abs(wm[6]) * hy + kotlin.math.abs(wm[10]) * hz + 0.05f

        return frustumCuller.isAabbVisible(wcx - ex, wcy - ey, wcz - ez, wcx + ex, wcy + ey, wcz + ez)
    }

    /**
     * Zero-allocation per-frame draw-distance cull test for nodes with `cullDistance > 0f`.
     */
    private fun isEntryWithinDistance(entry: MeshDrawEntry, camPos: Vec3): Boolean {
        val maxDist = entry.node.cullDistance
        if (maxDist <= 0f) return true
        val wm = entry.state.worldMatrix
        val sphere = localSphereCache[entry.mesh.version]
        val lcx = sphere?.get(0) ?: 0f
        val lcy = sphere?.get(1) ?: 0f
        val lcz = sphere?.get(2) ?: 0f
        val localRadius = sphere?.get(3) ?: 1f
        val wx = wm[0] * lcx + wm[4] * lcy + wm[8] * lcz + wm[12]
        val wy = wm[1] * lcx + wm[5] * lcy + wm[9] * lcz + wm[13]
        val wz = wm[2] * lcx + wm[6] * lcy + wm[10] * lcz + wm[14]
        val sxSq = wm[0] * wm[0] + wm[1] * wm[1] + wm[2] * wm[2]
        val sySq = wm[4] * wm[4] + wm[5] * wm[5] + wm[6] * wm[6]
        val szSq = wm[8] * wm[8] + wm[9] * wm[9] + wm[10] * wm[10]
        val maxScale = kotlin.math.sqrt(maxOf(sxSq, sySq, szSq)).coerceAtLeast(0.01f)
        return frustumCuller.isWithinDistance(
            cx = wx,
            cy = wy,
            cz = wz,
            radius = localRadius * maxScale,
            camX = camPos.x,
            camY = camPos.y,
            camZ = camPos.z,
            cullDistance = maxDist
        )
    }

    /**
     * Zero-allocation Distance-LOD selector: swaps to `node.proxyMesh` when camera distance
     * exceeds `node.lodDistance` (default 80m for Smart City chunks), keeping full detail for
     * selected nodes and export passes.
     */
    private fun resolveDrawMeshForDistance(
        entry: MeshDrawEntry,
        camPos: Vec3,
        forceFullDetail: Boolean
    ): MeshData {
        val proxy = entry.node.proxyMesh
        val lodDist = entry.node.lodDistance
        if (forceFullDetail || proxy == null || lodDist <= 0f) return entry.mesh
        if (lastBatchCullUsedNativePath && lodDist == 80f && entry.node.parentId == null) {
            return if (entry.lodState == com.example.engine.model.NativeTurboV2Bridge.LOD_PROXY) proxy else entry.mesh
        }
        val wm = entry.state.worldMatrix
        val sphere = localSphereCache[entry.mesh.version]
        val lcx = sphere?.get(0) ?: 0f
        val lcy = sphere?.get(1) ?: 0f
        val lcz = sphere?.get(2) ?: 0f
        val localRadius = sphere?.get(3) ?: 1f
        val wx = wm[0] * lcx + wm[4] * lcy + wm[8] * lcz + wm[12]
        val wy = wm[1] * lcx + wm[5] * lcy + wm[9] * lcz + wm[13]
        val wz = wm[2] * lcx + wm[6] * lcy + wm[10] * lcz + wm[14]
        val sxSq = wm[0] * wm[0] + wm[1] * wm[1] + wm[2] * wm[2]
        val sySq = wm[4] * wm[4] + wm[5] * wm[5] + wm[6] * wm[6]
        val szSq = wm[8] * wm[8] + wm[9] * wm[9] + wm[10] * wm[10]
        val maxScale = kotlin.math.sqrt(maxOf(sxSq, sySq, szSq)).coerceAtLeast(0.01f)
        val lodState = frustumCuller.classifyDistanceLod(
            cx = wx,
            cy = wy,
            cz = wz,
            radius = localRadius * maxScale,
            camX = camPos.x,
            camY = camPos.y,
            camZ = camPos.z,
            lodDistance = lodDist,
            farCullDistance = if (entry.node.cullDistance > 0f) entry.node.cullDistance else 0f
        )
        return if (lodState == com.example.engine.model.NativeTurboV2Bridge.LOD_PROXY) proxy else entry.mesh
    }

    private fun uploadInstanceMatrices(matrices: List<FloatArray>): Int {
        val count = matrices.size
        if (count <= 0 || instanceMatrixVbo == 0) return 0
        val neededFloats = count * 16
        if (instanceMatrixFloatBuffer.capacity() < neededFloats) {
            val newCap = maxOf(neededFloats, instanceMatrixFloatBuffer.capacity() * 2)
            instanceMatrixFloatBuffer = allocateDirectFloatBuffer(newCap)
        }
        instanceMatrixFloatBuffer.clear()
        for (i in 0 until count) {
            instanceMatrixFloatBuffer.put(matrices[i], 0, 16)
        }
        instanceMatrixFloatBuffer.flip()

        val byteSize = neededFloats * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceMatrixVbo)
        if (byteSize > instanceMatrixVboCapacityBytes) {
            val allocBytes = maxOf(byteSize, instanceMatrixVboCapacityBytes * 2, 64 * 64)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, allocBytes, null, GLES30.GL_DYNAMIC_DRAW)
            instanceMatrixVboCapacityBytes = allocBytes
        }
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, byteSize, instanceMatrixFloatBuffer)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return count
    }

    /**
     * Binds per-instance mat4 columns to attribute locations 7..10 with divisor 1,
     * invokes `glDrawElementsInstanced`, and immediately restores divisor 0 & disables
     * attributes 7..10 so shared VAOs remain pristine for subsequent non-instanced draws.
     */
    private fun drawVaoInstanced(gpuMesh: GpuMeshHandle, instanceCount: Int) {
        GLES30.glBindVertexArray(gpuMesh.vaoId)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceMatrixVbo)
        for (col in 0..3) {
            val loc = 7 + col
            GLES30.glEnableVertexAttribArray(loc)
            GLES30.glVertexAttribPointer(loc, 4, GLES30.GL_FLOAT, false, 64, col * 16)
            GLES30.glVertexAttribDivisor(loc, 1)
        }
        GLES30.glDrawElementsInstanced(
            GLES30.GL_TRIANGLES,
            gpuMesh.indexCount,
            GLES30.GL_UNSIGNED_INT,
            0,
            instanceCount
        )
        for (col in 0..3) {
            val loc = 7 + col
            GLES30.glVertexAttribDivisor(loc, 0)
            GLES30.glDisableVertexAttribArray(loc)
        }
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glBindVertexArray(0)
    }

    private fun uploadFlatInstanceMatrices(flatMatrices: FloatArray, instanceCount: Int): Int {
        if (instanceCount <= 0 || instanceMatrixVbo == 0) return 0
        val neededFloats = instanceCount * 16
        if (instanceMatrixFloatBuffer.capacity() < neededFloats) {
            val newCap = maxOf(neededFloats, instanceMatrixFloatBuffer.capacity() * 2)
            instanceMatrixFloatBuffer = allocateDirectFloatBuffer(newCap)
        }
        instanceMatrixFloatBuffer.clear()
        instanceMatrixFloatBuffer.put(flatMatrices, 0, neededFloats)
        instanceMatrixFloatBuffer.flip()

        val byteSize = neededFloats * 4
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, instanceMatrixVbo)
        if (byteSize > instanceMatrixVboCapacityBytes) {
            val allocBytes = maxOf(byteSize, instanceMatrixVboCapacityBytes * 2, 64 * 64)
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, allocBytes, null, GLES30.GL_DYNAMIC_DRAW)
            instanceMatrixVboCapacityBytes = allocBytes
        }
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, byteSize, instanceMatrixFloatBuffer)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        return instanceCount
    }

    private fun drawAmbientParticlesPass(
        u: InstancedMeshUniforms,
        camPos: Vec3,
        lightCount: Int,
        effectiveShadowDir: Vec3,
        isProExportPass: Boolean,
        litSky: EvaluatedSkyLighting,
        skyZenithR: Float,
        skyZenithG: Float,
        skyZenithB: Float,
        skyGroundR: Float,
        skyGroundG: Float,
        skyGroundB: Float,
        rimStrength: Float,
        useShadows: Boolean,
        timeSec: Float
    ) {
        uploadInstancedSceneUniforms(
            u = u,
            camPos = camPos,
            lightCount = lightCount,
            effectiveShadowDir = effectiveShadowDir,
            isProExportPass = isProExportPass,
            litSky = litSky,
            skyZenithR = skyZenithR,
            skyZenithG = skyZenithG,
            skyZenithB = skyZenithB,
            skyGroundR = skyGroundR,
            skyGroundG = skyGroundG,
            skyGroundB = skyGroundB,
            rimStrength = rimStrength,
            useShadows = useShadows
        )
        GLES30.glUniform1i(u.uHasTexture, 0)
        GLES30.glUniform1i(u.uHasMetallicMap, 0)
        GLES30.glUniform1i(u.uHasRoughnessMap, 0)
        GLES30.glUniform1i(u.uHasNormalMap, 0)
        GLES30.glUniform1i(u.uHasReflectionMap, 0)
        GLES30.glUniform1i(u.uUseVertexColors, 0)
        GLES30.glUniform1f(u.uUvScale, 1f)
        GLES30.glUniform1f(u.uNormalStrength, 1f)
        GLES30.glUniform1f(u.uSubsurface, 0f)
        GLES30.glUniform1f(u.uWetness, 0f)
        GLES30.glUniform1f(u.uMetallic, 0f)
        GLES30.glUniform1f(u.uRoughness, 0.72f)
        GLES30.glUniform4f(u.uProcPbrParams, 0f, 1f, 0f, 0f)
        GLES30.glUniform4f(u.uProcPbrTint, 1f, 1f, 1f, 0f)
        GLES30.glUniform4f(u.uProcPbrSecondary, 0.5f, 0.5f, 0.5f, 1f)
        GLES30.glUniform4f(u.uSkinCoatParams, 0f, 0.1f, 0f, if (activeGreenScreenEnabled) -1f else activeToneMapMode.shaderId.toFloat())
        GLES30.glUniform4f(u.uSssColorAndFlag, 1f, 0.42f, 0.29f, 1f)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        for (pIdx in 0 until particleDraws.size) {
            val (node, state) = particleDraws[pIdx]
            val ap = node.ambientParticles ?: continue
            val count = AmbientParticleSystem.evaluateParticles(ap, timeSec, particleLocalMatrices)
            if (count <= 0) continue

            // Compose parent node worldMatrix * per-particle localMatrix without heap allocations
            val nodeWm = state.worldMatrix
            for (i in 0 until count) {
                val off = i * 16
                Matrix.multiplyMM(particleWorldMatrices, off, nodeWm, 0, particleLocalMatrices, off)
            }
            val uploaded = uploadFlatInstanceMatrices(particleWorldMatrices, count)
            if (uploaded <= 0) continue

            val mesh = particleMeshCache.getOrPut(ap.preset) {
                AmbientParticleSystem.createParticleMesh(ap.preset)
            }
            val gpuMesh = getOrUploadGpuMesh("__ambient_particle_${ap.preset.name}", mesh)

            val colHex = ap.color
            val cr = ((colHex shr 16) and 0xFF) / 255f
            val cg = ((colHex shr 8) and 0xFF) / 255f
            val cb = (colHex and 0xFF) / 255f
            val isGlowing = ap.preset == AmbientParticlePreset.FIREFLIES || ap.preset == AmbientParticlePreset.DUST
            val isUnlit = ap.preset != AmbientParticlePreset.BIRDS
            GLES30.glUniform1i(u.uShadingMode, 1)
            GLES30.glUniform1i(u.uUnlit, if (isUnlit) 1 else 0)
            GLES30.glUniform1i(u.uObjectLightMask, node.lightMask)
            GLES30.glUniform3f(u.uBaseColor, cr, cg, cb)
            GLES30.glUniform3f(u.uEmissionColor, cr, cg, cb)
            GLES30.glUniform1f(u.uEmissionStrength, if (ap.preset == AmbientParticlePreset.FIREFLIES) 1.65f else if (isGlowing) 0.45f else 0f)
            GLES30.glUniform1f(u.uOpacity, if (ap.preset == AmbientParticlePreset.RAIN) 0.58f else if (ap.preset == AmbientParticlePreset.DUST) 0.65f else 0.92f)

            drawVaoInstanced(gpuMesh, uploaded)
        }
    }

    private fun drawLightBeamsPass(camPos: Vec3, timeSec: Float) {
        GLES30.glUseProgram(lightBeamProgram)
        GLES30.glUniformMatrix4fv(uBeamView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uBeamProj, 1, false, tempProjMat, 0)
        GLES30.glUniform3f(uBeamCameraPos, camPos.x, camPos.y, camPos.z)
        GLES30.glUniform1f(uBeamTime, timeSec)

        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)

        for (i in 0 until lightBeamDraws.size) {
            val entry = lightBeamDraws[i]
            val beam = entry.node.lightBeam ?: continue
            val gpuMesh = getOrUploadGpuMesh(entry.node.sharedMeshId ?: entry.node.id, entry.mesh)
            computeNormalMatrix3x3(entry.state.worldMatrix, tempNormalMat)
            GLES30.glUniformMatrix4fv(uBeamModel, 1, false, entry.state.worldMatrix, 0)
            GLES30.glUniformMatrix3fv(uBeamNormalMat, 1, false, tempNormalMat, 0)

            val hex = beam.color
            val r = ((hex shr 16) and 0xFF) / 255f
            val g = ((hex shr 8) and 0xFF) / 255f
            val b = (hex and 0xFF) / 255f
            GLES30.glUniform3f(uBeamColor, r, g, b)
            GLES30.glUniform1f(uBeamIntensity, (beam.intensity * entry.state.lightIntensityMultiplier).coerceIn(0f, 2.5f))
            GLES30.glUniform1f(uBeamSoftness, beam.softness.coerceIn(0.35f, 5f))

            GLES30.glBindVertexArray(gpuMesh.vaoId)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        }
        GLES30.glBindVertexArray(0)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(true)
    }

    private fun drawWaterLakePass(
        camPos: Vec3,
        timeSec: Float,
        litSky: EvaluatedSkyLighting,
        sunDir: Vec3,
        selectedNodeId: String?
    ) {
        GLES30.glUseProgram(waterLakeProgram)
        GLES30.glUniformMatrix4fv(uWaterView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uWaterProj, 1, false, tempProjMat, 0)
        GLES30.glUniform1f(uWaterTime, timeSec)
        GLES30.glUniform3f(uWaterCameraPos, camPos.x, camPos.y, camPos.z)
        val zenHex = litSky.preset.backdrop.zenithHex
        val horHex = litSky.preset.backdrop.horizonHex
        GLES30.glUniform3f(
            uWaterSkyZenith,
            ((zenHex shr 16) and 0xFF) / 255f,
            ((zenHex shr 8) and 0xFF) / 255f,
            (zenHex and 0xFF) / 255f
        )
        GLES30.glUniform3f(
            uWaterSkyHorizon,
            ((horHex shr 16) and 0xFF) / 255f,
            ((horHex shr 8) and 0xFF) / 255f,
            (horHex and 0xFF) / 255f
        )
        GLES30.glUniform3f(uWaterSunColor, litSky.sunColorLinear[0], litSky.sunColorLinear[1], litSky.sunColorLinear[2])
        GLES30.glUniform3f(uWaterSunDir, sunDir.x, sunDir.y, sunDir.z)
        GLES30.glUniform1i(uWaterFogEnabled, if (litSky.fogEnabled) 1 else 0)
        GLES30.glUniform3f(uWaterFogColor, litSky.fogColorLinear[0], litSky.fogColorLinear[1], litSky.fogColorLinear[2])
        GLES30.glUniform1f(uWaterFogDistance, litSky.fogDistance)
        GLES30.glUniform1f(uWaterFogOpacity, litSky.fogOpacity)

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)

        for (i in 0 until waterDraws.size) {
            val entry = waterDraws[i]
            val node = entry.node
            val gpuMesh = getOrUploadGpuMesh(node.sharedMeshId ?: node.id, entry.mesh)
            GLES30.glUniformMatrix4fv(uWaterModel, 1, false, entry.state.worldMatrix, 0)
            GLES30.glUniform1f(uWaterWaveSpeed, node.waterWaveSpeed.coerceIn(0f, 6f))
            GLES30.glUniform1f(uWaterWaveHeight, node.waterWaveHeight.coerceIn(0f, 0.5f))

            val deep = node.waterDeepColor
            val shallow = node.waterShallowColor
            GLES30.glUniform3f(
                uWaterDeepColor,
                ((deep shr 16) and 0xFF) / 255f,
                ((deep shr 8) and 0xFF) / 255f,
                (deep and 0xFF) / 255f
            )
            GLES30.glUniform3f(
                uWaterShallowColor,
                ((shallow shr 16) and 0xFF) / 255f,
                ((shallow shr 8) and 0xFF) / 255f,
                (shallow and 0xFF) / 255f
            )
            GLES30.glUniform1i(uWaterSelected, if (selectedNodeId != null && node.id == selectedNodeId) 1 else 0)

            GLES30.glBindVertexArray(gpuMesh.vaoId)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        }
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
    }

    private fun drawStylizedVfxPass(
        camPos: Vec3,
        activeFrame: Float,
        timeSec: Float,
        greenScreenEnabled: Boolean,
        selectedNodeId: String?
    ) {
        GLES30.glUseProgram(stylizedVfxProgram)
        GLES30.glUniformMatrix4fv(uSvfxView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(uSvfxProj, 1, false, tempProjMat, 0)
        GLES30.glUniform3f(uSvfxCameraPos, camPos.x, camPos.y, camPos.z)
        GLES30.glUniform1f(uSvfxTime, timeSec)
        GLES30.glUniform1i(uSvfxGreenScreen, if (greenScreenEnabled) 1 else 0)

        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        if (greenScreenEnabled) {
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        } else {
            GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE)
        }

        for (i in 0 until stylizedVfxDraws.size) {
            val entry = stylizedVfxDraws[i]
            val node = entry.node
            val er = node.material.vfxErosion.clamped()
            val gpuMesh = getOrUploadGpuMesh(node.sharedMeshId ?: node.id, entry.mesh)
            computeNormalMatrix3x3(entry.state.worldMatrix, tempNormalMat)
            GLES30.glUniformMatrix4fv(uSvfxModel, 1, false, entry.state.worldMatrix, 0)
            GLES30.glUniformMatrix3fv(uSvfxNormalMatrix, 1, false, tempNormalMat, 0)

            val c = er.coreColorHex
            val m = er.midColorHex
            val d = er.deepColorHex
            GLES30.glUniform3f(uSvfxCoreColor, ((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f)
            GLES30.glUniform3f(uSvfxMidColor, ((m shr 16) and 0xFF) / 255f, ((m shr 8) and 0xFF) / 255f, (m and 0xFF) / 255f)
            GLES30.glUniform3f(uSvfxDeepColor, ((d shr 16) and 0xFF) / 255f, ((d shr 8) and 0xFF) / 255f, (d and 0xFF) / 255f)
            GLES30.glUniform1f(uSvfxOpacity, node.material.opacity.coerceIn(0f, 1f))
            GLES30.glUniform1f(uSvfxErosion, er.erosion)
            GLES30.glUniform1f(uSvfxScrollSpeed, er.scrollSpeed)
            GLES30.glUniform1f(uSvfxEdgeHardness, er.edgeHardness)
            val span = (er.phaseEndFrame - er.phaseStartFrame).coerceAtLeast(1).toFloat()
            val dissolveProg = ((activeFrame - er.phaseStartFrame.toFloat()) / span).coerceIn(0f, 1f)
            GLES30.glUniform1f(uSvfxDissolveProgress, dissolveProg)
            GLES30.glUniform1f(uSvfxDissolveStart, er.dissolveStart)
            GLES30.glUniform1i(uSvfxBands, er.bands)
            GLES30.glUniform1i(uSvfxSelected, if (selectedNodeId != null && node.id == selectedNodeId) 1 else 0)

            GLES30.glBindVertexArray(gpuMesh.vaoId)
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, gpuMesh.indexCount, GLES30.GL_UNSIGNED_INT, 0)
        }
        GLES30.glBindVertexArray(0)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(true)
    }

    private fun drawVignetteOverlayPass(strength: Float, impact: ImpactFrameEval = ImpactFrameEval.NONE) {
        GLES30.glDisable(GLES30.GL_DEPTH_TEST)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glUseProgram(vignetteOverlayProgram)
        GLES30.glUniform1f(uVigOverlayStrength, strength.coerceIn(0f, 1f))
        if (uVigImpactMode >= 0) GLES30.glUniform1i(uVigImpactMode, impact.mode)
        if (uVigImpactHitUv >= 0) GLES30.glUniform2f(uVigImpactHitUv, impact.hitX, impact.hitY)
        if (uVigImpactRadialLines >= 0) GLES30.glUniform1i(uVigImpactRadialLines, if (impact.radialLines) 1 else 0)
        if (uVigImpactSafeMode >= 0) GLES30.glUniform1i(uVigImpactSafeMode, if (impact.safeMode) 1 else 0)
        GLES30.glBindVertexArray(skyVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3)
        GLES30.glBindVertexArray(0)
        GLES30.glDepthMask(true)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
    }

    private fun uploadInstancedSceneUniforms(
        u: InstancedMeshUniforms,
        camPos: Vec3,
        lightCount: Int,
        effectiveShadowDir: Vec3,
        isProExportPass: Boolean,
        litSky: EvaluatedSkyLighting,
        skyZenithR: Float,
        skyZenithG: Float,
        skyZenithB: Float,
        skyGroundR: Float,
        skyGroundG: Float,
        skyGroundB: Float,
        rimStrength: Float,
        useShadows: Boolean
    ) {
        GLES30.glUseProgram(instancedMeshProgram)
        GLES30.glUniformMatrix4fv(u.uView, 1, false, tempViewMat, 0)
        GLES30.glUniformMatrix4fv(u.uProjection, 1, false, tempProjMat, 0)
        GLES30.glUniformMatrix4fv(u.uLightSpaceMatrix, 1, false, shadowPass.shadowLightSpace, 0)
        GLES30.glUniform3f(u.uCameraPos, camPos.x, camPos.y, camPos.z)
        GLES30.glUniform1i(u.uLightCount, lightCount)
        GLES30.glUniform3fv(u.uLightPos, 8, lightPosArr, 0)
        GLES30.glUniform3fv(u.uLightDir, 8, lightDirArr, 0)
        GLES30.glUniform3fv(u.uLightColor, 8, lightColorArr, 0)
        GLES30.glUniform1fv(u.uLightIntensity, 8, lightIntArr, 0)
        GLES30.glUniform1fv(u.uLightRange, 8, lightRangeArr, 0)
        GLES30.glUniform2fv(u.uLightSpotCos, 8, lightSpotCosArr, 0)
        GLES30.glUniform1iv(u.uLightType, 8, lightTypeArr, 0)
        GLES30.glUniform1iv(u.uLightMask, 8, lightMaskArr, 0)
        GLES30.glUniform3f(u.uShadowLightDir, effectiveShadowDir.x, effectiveShadowDir.y, effectiveShadowDir.z)
        GLES30.glUniform1f(u.uShadowTexelSize, 1f / shadowPass.activeShadowMapSize.toFloat())
        if (u.uSoftShadows >= 0) GLES30.glUniform1i(u.uSoftShadows, if (activeRealismPass.softShadows) 1 else 0)
        if (u.uShadowSoftness >= 0) GLES30.glUniform1f(u.uShadowSoftness, activeRealismPass.shadowSoftness)
        GLES30.glUniform1i(u.uHighQualityExport, if (isProExportPass) 1 else 0)
        GLES30.glUniform1f(u.uTextureLodBias, if (isProExportPass) -0.40f else 0.0f)

        GLES30.glUniform1i(u.uFogEnabled, if (litSky.fogEnabled) 1 else 0)
        GLES30.glUniform1f(u.uFogDistance, litSky.fogDistance)
        GLES30.glUniform1f(u.uFogOpacity, litSky.fogOpacity)
        GLES30.glUniform3f(u.uFogColor, litSky.fogColorLinear[0], litSky.fogColorLinear[1], litSky.fogColorLinear[2])
        GLES30.glUniform1f(u.uHeightFogDensity, litSky.heightFogDensity)
        GLES30.glUniform1f(u.uHeightFogHeight, litSky.heightFogHeight)
        GLES30.glUniform3f(
            u.uHeightFogColor,
            litSky.heightFogColorLinear[0],
            litSky.heightFogColorLinear[1],
            litSky.heightFogColorLinear[2]
        )
        GLES30.glUniform1f(u.uBloomIntensity, litSky.bloomIntensity)
        GLES30.glUniform1i(u.uGradeEnabled, if (activeViewportGradeEnabled) 1 else 0)
        GLES30.glUniform1f(u.uGradeExposure, activeEffectiveColorGrading.exposure)
        GLES30.glUniform1f(u.uGradeContrast, activeEffectiveColorGrading.contrast)
        GLES30.glUniform1f(u.uGradeSaturation, activeEffectiveColorGrading.saturation)
        GLES30.glUniform1f(u.uGradeTemperature, activeEffectiveColorGrading.temperature)
        GLES30.glUniform1f(u.uExposure, litSky.exposure)
        GLES30.glUniform3f(u.uSkyZenithLinear, skyZenithR, skyZenithG, skyZenithB)
        GLES30.glUniform3f(u.uSkyHorizonLinear, activeSkyHorizonR, activeSkyHorizonG, activeSkyHorizonB)
        GLES30.glUniform3f(u.uSkyGroundLinear, skyGroundR, skyGroundG, skyGroundB)
        GLES30.glUniform4f(
            u.uHdriIblParams,
            if (activeHdriIblEnabled) 1.0f else 0.0f,
            activeHdriPresetId.toFloat(),
            activeToneMapMode.shaderId.toFloat(),
            if (activeGreenScreenEnabled) 1.0f else 0.0f
        )
        GLES30.glUniform3f(u.uRimWarmColor, litSky.sunColorLinear[0], litSky.sunColorLinear[1], litSky.sunColorLinear[2])
        GLES30.glUniform1f(u.uRimWarmStrength, rimStrength)

        GLES30.glUniform1i(u.uShadowMap, 4)
        GLES30.glUniform1i(u.uHasShadowMap, if (useShadows) 1 else 0)
        GLES30.glUniform1i(u.uIsSelected, 0)
        GLES30.glUniform3f(u.uGhostColor, 0f, 0f, 0f)
        GLES30.glUniform1f(u.uGhostAlpha, 0f)
        GLES30.glUniform1i(u.uChromaKeyMode, 0)
        GLES30.glUniform1f(u.uChromaThreshold, 0.18f)
        GLES30.glUniform1f(u.uEmissiveBoost, 1.0f)
    }

    private fun drawInstancedMeshBatch(
        u: InstancedMeshUniforms,
        batch: InstancedBatch<MeshDrawEntry>,
        globalShadingInt: Int
    ) {
        val rep = batch.items[0]
        val material = rep.node.material
        val mesh = rep.mesh
        val instanceCount = uploadInstanceMatrices(batch.worldMatrices)
        if (instanceCount <= 0) return

        val nodeShading = resolveNodeShadingMode(globalShadingInt, material)
        GLES30.glUniform1i(u.uShadingMode, nodeShading)

        val baseHex = material.baseColor
        val emHex = material.emissionColor
        GLES30.glUniform3f(
            u.uBaseColor,
            ((baseHex shr 16) and 0xFF) / 255f,
            ((baseHex shr 8) and 0xFF) / 255f,
            (baseHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(u.uRoughness, material.roughness.coerceIn(0.04f, 1f))
        GLES30.glUniform1f(u.uMetallic, material.metallic.coerceIn(0f, 1f))
        GLES30.glUniform1f(u.uOpacity, material.opacity.coerceIn(0f, 1f))
        GLES30.glUniform1f(u.uSubsurface, material.subsurface.coerceIn(0f, 1f))
        GLES30.glUniform1f(u.uWetness, material.wetness.coerceIn(0f, 1f))
        GLES30.glUniform1i(u.uToonSteps, material.toonSteps.coerceIn(2, 4))
        GLES30.glUniform1f(u.uToonOutlineWidth, material.toonOutlineWidth.coerceIn(0f, 0.08f))
        GLES30.glUniform1f(u.uToonRimStrength, material.toonRimStrength.coerceIn(0f, 1.5f))
        GLES30.glUniform1i(u.uToonSmoothFace, if (material.smoothFaceNormals) 1 else 0)
        GLES30.glUniform1i(u.uObjectLightMask, rep.node.lightMask)
        val tintHex = material.proceduralTintColor
        val secHex = material.proceduralSecondaryColor
        val sssHex = material.sssColor
        val instTmUniform = if (activeGreenScreenEnabled) -1.0f else activeToneMapMode.shaderId.toFloat()
        GLES30.glUniform4f(u.uProcPbrParams, 0f, 1f, 0f, 0f)
        GLES30.glUniform4f(
            u.uProcPbrTint,
            ((tintHex shr 16) and 0xFF) / 255f,
            ((tintHex shr 8) and 0xFF) / 255f,
            (tintHex and 0xFF) / 255f,
            if (material.vaultMaterialId != null) 1.0f else 0.0f
        )
        GLES30.glUniform4f(
            u.uProcPbrSecondary,
            ((secHex shr 16) and 0xFF) / 255f,
            ((secHex shr 8) and 0xFF) / 255f,
            (secHex and 0xFF) / 255f,
            material.proceduralWeaveFreq.coerceIn(0.25f, 8f)
        )
        GLES30.glUniform4f(
            u.uSkinCoatParams,
            material.clearcoat.coerceIn(0f, 1f),
            material.clearcoatRoughness.coerceIn(0.03f, 0.85f),
            material.aoStrength.coerceIn(0f, 1f),
            instTmUniform
        )
        GLES30.glUniform4f(
            u.uSssColorAndFlag,
            ((sssHex shr 16) and 0xFF) / 255f,
            ((sssHex shr 8) and 0xFF) / 255f,
            (sssHex and 0xFF) / 255f,
            1.0f
        )
        val instRtint = material.refractionTintColor
        if (u.uGlassParams >= 0) {
            GLES30.glUniform4f(
                u.uGlassParams,
                material.ior.coerceIn(1.0f, 2.5f),
                material.reflectionStrength.coerceIn(0f, 1f),
                material.rippleStrength.coerceIn(0f, 1f),
                if (activeRealismPass.glassRefractionEnabled) 1.0f else 0.0f
            )
        }
        if (u.uRefractionTint >= 0) {
            GLES30.glUniform3f(
                u.uRefractionTint,
                ((instRtint shr 16) and 0xFF) / 255f,
                ((instRtint shr 8) and 0xFF) / 255f,
                (instRtint and 0xFF) / 255f
            )
        }
        val instFoliageMode = detectFoliageWindMode(rep.node.name, material)
        if (u.uFoliageWind >= 0) {
            when (instFoliageMode) {
                1 -> GLES30.glUniform4f(u.uFoliageWind, currentTimelineTimeSec, 0.11f, 2.2f, 1.0f)
                2 -> GLES30.glUniform4f(u.uFoliageWind, currentTimelineTimeSec, 0.065f, 1.65f, 2.0f)
                else -> GLES30.glUniform4f(u.uFoliageWind, 0f, 0f, 0f, 0f)
            }
        }
        if (u.uFoliageTranslucency >= 0) {
            GLES30.glUniform1f(
                u.uFoliageTranslucency,
                when (instFoliageMode) {
                    1 -> 0.55f
                    2 -> 0.62f
                    else -> 0f
                }
            )
        }
        GLES30.glUniform3f(
            u.uEmissionColor,
            ((emHex shr 16) and 0xFF) / 255f,
            ((emHex shr 8) and 0xFF) / 255f,
            (emHex and 0xFF) / 255f
        )
        GLES30.glUniform1f(u.uEmissionStrength, material.emissionStrength.coerceAtLeast(0f))
        GLES30.glUniform1f(u.uUvScale, material.uvScale.coerceIn(0.1f, 16f))
        GLES30.glUniform1f(u.uNormalStrength, material.normalStrength)
        val isUnlit = material.unlit || material.shaderStyle.equals("UNLIT", ignoreCase = true)
        GLES30.glUniform1i(u.uUnlit, if (isUnlit) 1 else 0)
        GLES30.glUniform1i(u.uUseVertexColors, if (mesh.useVertexColors) 1 else 0)

        val instCull = if (material.doubleSided || material.alphaCutoutEnabled) CullMode.NONE else material.cullMode
        when (instCull) {
            CullMode.BACK -> {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_BACK)
            }
            CullMode.FRONT -> {
                GLES30.glEnable(GLES30.GL_CULL_FACE)
                GLES30.glCullFace(GLES30.GL_FRONT)
            }
            CullMode.AUTO, CullMode.NONE -> {
                GLES30.glDisable(GLES30.GL_CULL_FACE)
            }
        }

        val defaultTex = textureManager.defaultWhiteTex
        GLES30.glUniform1i(u.uHasTexture, 0)
        GLES30.glUniform1i(u.uHasMetallicMap, 0)
        GLES30.glUniform1i(u.uHasRoughnessMap, 0)
        GLES30.glUniform1i(u.uHasNormalMap, 0)
        GLES30.glUniform1i(u.uHasReflectionMap, 0)
        if (u.uHasEmissiveMask >= 0) GLES30.glUniform1i(u.uHasEmissiveMask, 0)
        val instFb = if (material.hasFlipbookAnimation) {
            NativePbrUvKitBridge.computeFlipbookUvRect(
                rows = material.flipbookRows,
                cols = material.flipbookCols,
                fps = material.flipbookFps,
                loopMode = material.flipbookLoopMode,
                timeSec = currentTimelineTimeSec
            )
        } else {
            FlipbookUvRect(0f, 0f, 1f, 1f, 0)
        }
        if (u.uFlipbookUvRect >= 0) GLES30.glUniform4f(u.uFlipbookUvRect, instFb.uOffset, instFb.vOffset, instFb.uScale, instFb.vScale)
        if (u.uEmissiveIntensity >= 0) GLES30.glUniform1f(u.uEmissiveIntensity, material.emissiveIntensity.coerceIn(0f, 5f))
        if (u.uAlphaCutoutEnabled >= 0) GLES30.glUniform1i(u.uAlphaCutoutEnabled, if (material.alphaCutoutEnabled) 1 else 0)
        if (u.uAlphaCutoff >= 0) GLES30.glUniform1f(u.uAlphaCutoff, material.alphaCutoff.coerceIn(0.05f, 0.95f))

        val bakedTriplet = if (
            material.usesBakedPbrMaps &&
            material.texturePath.isNullOrBlank() &&
            material.skinPreset.isNullOrBlank()
        ) {
            textureManager.getOrUploadBakedVaultMaps(material)
        } else {
            null
        }

        if (bakedTriplet != null) {
            val worldTileRate = (material.proceduralPbrScale * 0.34f).coerceIn(0.15f, 8.0f)
            val bumpStrength = material.proceduralBumpStrength.coerceIn(0f, 1.5f)
            GLES30.glUniform4f(
                u.uProcPbrParams,
                1.0f,
                worldTileRate,
                bumpStrength,
                material.proceduralWear.coerceIn(0f, 1f)
            )
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bakedTriplet.albedoTex)
            GLES30.glUniform1i(u.uTexture, 0)
            GLES30.glUniform1i(u.uHasTexture, 1)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bakedTriplet.roughAoHeightTex)
            GLES30.glUniform1i(u.uRoughnessMap, 2)
            GLES30.glUniform1i(u.uHasRoughnessMap, 1)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, bakedTriplet.normalTex)
            GLES30.glUniform1i(u.uNormalMap, 3)
            GLES30.glUniform1i(u.uHasNormalMap, 1)
        } else {
            val texId = textureManager.getOrLoadMaterialTexture(material, exportHighQuality)
            if (texId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
                val minFilter = if (material.pixelBlend) GLES30.GL_LINEAR_MIPMAP_LINEAR else GLES30.GL_NEAREST
                val magFilter = if (material.pixelBlend) GLES30.GL_LINEAR else GLES30.GL_NEAREST
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, minFilter)
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, magFilter)
                GLES30.glUniform1i(u.uTexture, 0)
                GLES30.glUniform1i(u.uHasTexture, 1)
            } else {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
            }

            val metalTexId = material.metallicMapPath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
            if (metalTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, metalTexId)
                GLES30.glUniform1i(u.uMetallicMap, 1)
                GLES30.glUniform1i(u.uHasMetallicMap, 1)
            } else {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
            }

            val roughTexId = material.roughnessMapPath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
            if (roughTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, roughTexId)
                GLES30.glUniform1i(u.uRoughnessMap, 2)
                GLES30.glUniform1i(u.uHasRoughnessMap, 1)
            } else {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
            }

            val normalTexId = textureManager.getOrLoadMaterialNormalTexture(material, exportHighQuality)
            if (normalTexId != 0) {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, normalTexId)
                GLES30.glUniform1i(u.uNormalMap, 3)
                GLES30.glUniform1i(u.uHasNormalMap, 1)
            } else {
                GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
            }
        }

        // Texture unit 5: Reflection Map
        val reflTexId = material.reflectionMapPath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
        if (reflTexId != 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, reflTexId)
            GLES30.glUniform1i(u.uReflectionMap, 5)
            GLES30.glUniform1i(u.uHasReflectionMap, 1)
        } else {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE5)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
        }

        // Texture unit 6: Emissive Glow Mask Map
        val instEmMaskId = material.emissiveMaskPath?.takeIf { it.isNotBlank() }?.let { textureManager.getOrLoadTextureFile(it, exportHighQuality) } ?: 0
        if (instEmMaskId != 0 && u.uEmissiveMaskTex >= 0) {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE6)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, instEmMaskId)
            GLES30.glUniform1i(u.uEmissiveMaskTex, 6)
            if (u.uHasEmissiveMask >= 0) GLES30.glUniform1i(u.uHasEmissiveMask, 1)
        } else {
            GLES30.glActiveTexture(GLES30.GL_TEXTURE6)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, defaultTex)
        }

        val gpuMesh = getOrUploadGpuMesh(rep.node.sharedMeshId ?: rep.node.id, mesh)
        drawVaoInstanced(gpuMesh, instanceCount)

        if (instCull == CullMode.BACK || instCull == CullMode.FRONT) {
            GLES30.glDisable(GLES30.GL_CULL_FACE)
        }
    }

    /**
     * Renders Orthographic Turnaround Reference Planes (Front, Side, Back, Top)
     * as unlit translucent double-sided backdrop quads in the live viewport ONLY
     * (guaranteed bypassed when `forExport == true`).
     */
    private fun drawTurnaroundReferencePlanes(planes: List<TurnaroundPlaneConfig>) {
        val visiblePlanes = planes.filter { it.visible && !it.imagePath.isNullOrBlank() }
        if (visiblePlanes.isEmpty() || meshProgram == 0) return

        GLES30.glUseProgram(meshProgram)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)

        for (plane in visiblePlanes) {
            val path = plane.imagePath ?: continue
            val s = plane.scale.coerceIn(0.5f, 12.0f)
            val halfS = s * 0.5f
            val offsetDist = (s * 0.85f).coerceAtLeast(1.8f)
            val pos = when (plane.slot) {
                TurnaroundPlaneSlot.FRONT -> Vec3(0f, halfS, -offsetDist)
                TurnaroundPlaneSlot.BACK -> Vec3(0f, halfS, offsetDist)
                TurnaroundPlaneSlot.SIDE -> Vec3(-offsetDist, halfS, 0f)
                TurnaroundPlaneSlot.TOP -> Vec3(0f, 0.01f, 0f)
            }
            val rot = when (plane.slot) {
                TurnaroundPlaneSlot.FRONT -> Vec3(0f, 0f, 0f)
                TurnaroundPlaneSlot.BACK -> Vec3(0f, 180f, 0f)
                TurnaroundPlaneSlot.SIDE -> Vec3(0f, 90f, 0f)
                TurnaroundPlaneSlot.TOP -> Vec3(-90f, 0f, 0f)
            }
            val worldMat = Math3D.createTrsMatrix(pos, rot, Vec3(s, s, 1f))
            val refMat = MaterialData(
                name = "Turnaround_${plane.slot.name}",
                baseColor = 0xFFFFFFFFL,
                opacity = plane.opacity.coerceIn(0.1f, 1.0f),
                texturePath = path,
                unlit = true,
                doubleSided = true,
                cullMode = CullMode.NONE
            )
            drawMeshSolidCached(
                cacheKey = "__turnaround_ref_quad__",
                mesh = turnaroundQuadMesh,
                worldMatrix = worldMat,
                material = refMat,
                skeleton = null,
                bonePose = emptyMap(),
                selectionLevel = 0,
                ghostAlpha = 0f,
                ghostR = 0f,
                ghostG = 0f,
                ghostB = 0f,
                mediaPlane = null,
                objectLightMask = LightMasks.ALL,
                useDualQuaternion = false,
                weightHeatmapBoneIndex = -1
            )
        }

        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
    }

    private fun drawMeshWireframeOverlay(
        mesh: MeshData,
        worldMatrix: FloatArray,
        skeleton: SkeletonData?,
        bonePose: Map<String, Vec3>,
        viewProj: FloatArray,
        isEditMode: Boolean,
        editSubMode: EditSubMode,
        selectedElementIndex: Int,
        useDualQuaternion: Boolean = true
    ) {
        val vertexCount = mesh.vertexCount
        if (vertexCount <= 0) return

        val skinPalette = if (skeleton != null && skeleton.bones.isNotEmpty()) {
            skeleton.computeSkinningPalette(bonePose)
        } else null

        val requiredFloats = vertexCount * 3
        if (wireframeWorldVertsBuffer.size < requiredFloats) {
            wireframeWorldVertsBuffer = FloatArray(maxOf(requiredFloats, wireframeWorldVertsBuffer.size * 2))
        }
        val worldVerts = wireframeWorldVertsBuffer
        NativeMathBridge.skinAndTransformVertices(
            vertices = mesh.vertices,
            jointIndices = mesh.jointIndices,
            jointWeights = mesh.jointWeights,
            skinPalette = skinPalette,
            modelMatrix = worldMatrix,
            vertexCount = vertexCount,
            maxBones = SkeletonData.MAX_BONES,
            outWorldVerts = worldVerts,
            useDualQuaternion = useDualQuaternion
        )

        val maxTris = mesh.triangleCount.coerceAtMost(2400)
        val floatCount = maxTris * 6 * 7
        val buf = ensureDynamicBuffer(floatCount)
        var drawnVerts = 0
        for (t in 0 until maxTris) {
            val i0 = mesh.indices[t * 3]
            val i1 = mesh.indices[t * 3 + 1]
            val i2 = mesh.indices[t * 3 + 2]
            if (i0 !in 0 until vertexCount || i1 !in 0 until vertexCount || i2 !in 0 until vertexCount) continue
            val highlightFace = isEditMode && editSubMode == EditSubMode.FACE && t == (selectedElementIndex % maxTris.coerceAtLeast(1))
            val r = if (highlightFace) 0.13f else 0.39f
            val g = if (highlightFace) 0.83f else 0.40f
            val b = if (highlightFace) 0.93f else 0.95f
            val a = if (highlightFace) 1.0f else 0.65f
            putSegFlat(buf, worldVerts, i0, i1, r, g, b, a)
            putSegFlat(buf, worldVerts, i1, i2, r, g, b, a)
            putSegFlat(buf, worldVerts, i2, i0, r, g, b, a)
            drawnVerts += 6
        }
        buf.position(0)
        if (drawnVerts > 0) {
            drawDynamicLines(buf, drawnVerts, viewProj, GLES30.GL_LINES, 1.5f)
        }

        // Only draw per-vertex Edit Mode dots on Vertex sub-mode for lightweight meshes (<= 4,000 verts)
        // so high-poly characters never render as a noisy orange point cloud.
        if (isEditMode && editSubMode == EditSubMode.VERTEX && vertexCount <= 4_000) {
            val vc = vertexCount.coerceAtMost(1500)
            val ptBuf = ensureDynamicBuffer(vc * 7)
            val selV = selectedElementIndex % vc.coerceAtLeast(1)
            for (i in 0 until vc) {
                val base = i * 3
                val isSel = i == selV
                ptBuf.put(worldVerts[base]).put(worldVerts[base + 1]).put(worldVerts[base + 2])
                ptBuf.put(if (isSel) 0.13f else 0.96f)
                ptBuf.put(if (isSel) 0.83f else 0.62f)
                ptBuf.put(if (isSel) 0.93f else 0.04f)
                ptBuf.put(1.0f)
            }
            ptBuf.position(0)
            drawDynamicLines(ptBuf, vc, viewProj, GLES30.GL_POINTS, 9.0f)
        }
    }

    private fun drawDynamicLines(
        interleavedBuffer: FloatBuffer,
        vertexCount: Int,
        viewProj: FloatArray,
        mode: Int,
        widthOrPointSize: Float
    ) {
        if (vertexCount <= 0 || lineProgram == 0 || dynamicLineVbo == 0) return
        GLES30.glBindVertexArray(0)
        GLES30.glUseProgram(lineProgram)
        GLES30.glUniformMatrix4fv(uLineViewProj, 1, false, viewProj, 0)
        GLES30.glUniform1f(uLinePointSize, widthOrPointSize)
        GLES30.glUniform1i(uLineIsPoint, if (mode == GLES30.GL_POINTS) 1 else 0)
        if (mode == GLES30.GL_LINES) GLES30.glLineWidth(widthOrPointSize)

        val stride = 7 * 4
        val byteSize = vertexCount * stride
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, dynamicLineVbo)
        if (byteSize > dynamicLineVboCapacityBytes) {
            val nextCap = maxOf(byteSize, (dynamicLineVboCapacityBytes * 2).coerceAtLeast(32_768))
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, nextCap, null, GLES30.GL_STREAM_DRAW)
            dynamicLineVboCapacityBytes = nextCap
        }
        GLES30.glBufferSubData(GLES30.GL_ARRAY_BUFFER, 0, byteSize, interleavedBuffer)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, stride, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 4, GLES30.GL_FLOAT, false, stride, 3 * 4)

        GLES30.glDrawArrays(mode, 0, vertexCount)

        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun initStaticGridVao() {
        // Unit XZ plane quad scaled dynamically in the vertex shader by uPlaneExtent for true infinite zoom range
        val quadXZ = floatArrayOf(
            -1f, -1f,
             1f, -1f,
             1f,  1f,
            -1f, -1f,
             1f,  1f,
            -1f,  1f
        )
        gridVertexCount = 6
        val buf = allocateDirectFloatBuffer(quadXZ.size).apply { put(quadXZ); position(0) }

        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        gridVao = vaoArr[0]
        gridVbo = vboArr[0]

        GLES30.glBindVertexArray(gridVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, gridVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quadXZ.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, 0)
        GLES30.glBindVertexArray(0)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    private fun putSegFlat(
        buf: FloatBuffer,
        verts: FloatArray,
        i0: Int,
        i1: Int,
        r: Float,
        g: Float,
        bl: Float,
        al: Float
    ) {
        val a = i0 * 3
        val b = i1 * 3
        buf.put(verts[a]).put(verts[a + 1]).put(verts[a + 2]).put(r).put(g).put(bl).put(al)
        buf.put(verts[b]).put(verts[b + 1]).put(verts[b + 2]).put(r).put(g).put(bl).put(al)
    }

    private fun ensureDynamicBuffer(floatCapacity: Int): FloatBuffer {
        if (dynamicLineBuffer.capacity() < floatCapacity) {
            dynamicLineBuffer = allocateDirectFloatBuffer(maxOf(floatCapacity, dynamicLineBuffer.capacity() * 2))
        }
        dynamicLineBuffer.clear()
        return dynamicLineBuffer
    }

    private fun allocateDirectFloatBuffer(floatCount: Int): FloatBuffer =
        ByteBuffer.allocateDirect(floatCount.coerceAtLeast(16) * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
}
