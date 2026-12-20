package com.example.viewmodel

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.example.data.StudioSettingsState
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.ExportFormat
import com.example.engine.model.ExportResolution
import com.example.engine.model.IkLimb
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.ImportInspectionReport
import com.example.engine.model.JointPlacementMode
import com.example.engine.model.Keyframe
import com.example.engine.model.PbrChannelSlot
import com.example.engine.model.PoseOffsetBodyPart
import com.example.engine.model.RenderAlgorithmMode
import com.example.engine.model.RenderQuality
import com.example.engine.model.RigWizardStep
import androidx.compose.ui.geometry.Offset
import com.example.engine.model.SceneDocument
import com.example.engine.model.SculptBrush
import com.example.engine.model.ShadingMode
import com.example.engine.model.TexturePaintConfig
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformOrientation
import com.example.engine.model.TransformTool
import com.example.engine.model.UvPackStats
import com.example.engine.model.VideoCodec
import com.example.engine.model.WeightPaintConfig

enum class AppDestination {
    HUB,
    EDITOR
}

enum class HubTab(val label: String) {
    PROJECTS("Projects"),
    CHARACTERS("Characters"),
    ASSETS("Assets"),
    CREATOR("Creator")
}

enum class InspectorTab(val label: String) {
    OUTLINER("Scene"),
    WORLD("World 3D"),
    TRANSFORM("Transform"),
    MODEL("Model"),
    MATERIAL("Skin / Mat"),
    LIGHT_CAM("Light/Cam"),
    RIG("Rig / IK")
}

enum class EditorModalSheet {
    NONE,
    ACTION_CONTROL,
    CHARACTER_LIBRARY,
    ANIMATION_LIBRARY,
    POSE_LIBRARY,
    MATERIAL_LIBRARY,
    ADD_PRIMITIVE,
    SKY_ENVIRONMENT,
    TEXT_3D,
    MEDIA_VFX,
    AUDIO_TRACK,
    GROUP_PIVOT,
    PHYSICS,
    MODIFIERS_GEO,
    PYTHON_SCRIPT,
    EXPORT,
    BLENDER_GUIDE
}

@Immutable
sealed interface MeshModifierAction {
    val label: String

    data class Mirror(val axis: com.example.engine.model.ModifierAxis) : MeshModifierAction {
        override val label: String = "Mirror ${axis.label}"
    }

    data class SubdivideSmooth(val iterations: Int = 1, val smoothFactor: Float = 0.45f) : MeshModifierAction {
        override val label: String = "Subdivide Smooth"
    }

    data class SimpleDeform(
        val mode: com.example.engine.model.DeformMode,
        val factor: Float = 1.0f,
        val axis: com.example.engine.model.ModifierAxis = com.example.engine.model.ModifierAxis.Y
    ) : MeshModifierAction {
        override val label: String = mode.label
    }

    data class Solidify(val thickness: Float = 0.12f) : MeshModifierAction {
        override val label: String = "Solidify"
    }

    data class Decimate(val targetRatio: Float = 0.5f) : MeshModifierAction {
        override val label: String = "Decimate"
    }

    data class Bevel(val amount: Float = 0.08f) : MeshModifierAction {
        override val label: String = "Bevel"
    }

    data class NoiseDisplace(
        val strength: Float = 0.15f,
        val frequency: Float = 2.5f,
        val seed: Int = 42
    ) : MeshModifierAction {
        override val label: String = "Noise Displace"
    }

    data class AutoUv(val mode: com.example.engine.model.UvProjectionMode) : MeshModifierAction {
        override val label: String = mode.label
    }

    data class Wireframe(val thickness: Float = 0.04f) : MeshModifierAction {
        override val label: String = "Wireframe"
    }

    data class VoxelRemesh(val voxelSize: Float = 0.22f) : MeshModifierAction {
        override val label: String = "Voxel Remesh"
    }

    data class LowPolyFacet(val jitter: Float = 0.04f) : MeshModifierAction {
        override val label: String = "Low-Poly Facet"
    }

    data class CastSphere(val factor: Float = 0.8f) : MeshModifierAction {
        override val label: String = "Cast Sphere"
    }

    data class Inflate(val amount: Float = 0.12f) : MeshModifierAction {
        override val label: String = "Inflate"
    }

    data object GroundSnap : MeshModifierAction {
        override val label: String = "Ground Snap"
    }

    data class ExplodePieces(val pieces: Int = 8, val spread: Float = 1.2f) : MeshModifierAction {
        override val label: String = "Explode Pieces"
    }

    data class SquashStretch(
        val amount: Float = 0.35f,
        val axis: com.example.engine.model.ModifierAxis = com.example.engine.model.ModifierAxis.Y
    ) : MeshModifierAction {
        override val label: String = "Squash & Stretch"
    }

    data object SnapToTerrain : MeshModifierAction {
        override val label: String = "Snap to Terrain"
    }

    data class AutoSmooth(val angleDeg: Float = 35f) : MeshModifierAction {
        override val label: String = "Auto Smooth"
    }

    data class CleanMesh(val mergeDist: Float = 0.001f) : MeshModifierAction {
        override val label: String = "Clean Mesh"
    }

    data class ScrewHelix(val turns: Float = 2.0f, val height: Float = 2.5f, val steps: Int = 24) : MeshModifierAction {
        override val label: String = "Screw / Helix"
    }

    data class Shear(
        val amount: Float = 0.4f,
        val axis: com.example.engine.model.ModifierAxis = com.example.engine.model.ModifierAxis.X,
        val along: com.example.engine.model.ModifierAxis = com.example.engine.model.ModifierAxis.Y
    ) : MeshModifierAction {
        override val label: String = "Shear"
    }

    data object FlipNormals : MeshModifierAction {
        override val label: String = "Flip Normals"
    }

    data class Bulge(
        val strength: Float = 0.35f,
        val axis: com.example.engine.model.ModifierAxis = com.example.engine.model.ModifierAxis.Y
    ) : MeshModifierAction {
        override val label: String = "Bulge"
    }

    data class PaintGradient(
        val bottomColorHex: Long = 0xFF1E3A8A,
        val topColorHex: Long = 0xFFF59E0B,
        val axis: com.example.engine.model.ModifierAxis = com.example.engine.model.ModifierAxis.Y
    ) : MeshModifierAction {
        override val label: String = "Paint Gradient"
    }

    data class UvTransform(
        val scaleU: Float = 2.0f,
        val scaleV: Float = 2.0f,
        val offsetU: Float = 0.0f,
        val offsetV: Float = 0.0f,
        val rotateDeg: Float = 0.0f
    ) : MeshModifierAction {
        override val label: String = "Tile UV 2x"
    }

    data class NormalizeScale(val targetSize: Float = 2.0f) : MeshModifierAction {
        override val label: String = "Normalize Scale"
    }
}

@Immutable
data class ExportUiState(
    val format: ExportFormat = ExportFormat.MP4,
    val resolution: ExportResolution = ExportResolution.FHD_1080,
    val fps: Int = 30,
    val startFrame: Int = 0,
    val endFrame: Int = 150,
    val quality: RenderQuality = RenderQuality.HIGH,
    val imageCodec: ImageSequenceCodec = ImageSequenceCodec.JPEG,
    val videoCodec: VideoCodec = VideoCodec.AUTO,
    val algorithmMode: RenderAlgorithmMode = RenderAlgorithmMode.CINEMA_PRO,
    val sharpness: Float = RenderAlgorithmMode.CINEMA_PRO.defaultSharpness,
    val detailClarity: Float = RenderAlgorithmMode.CINEMA_PRO.defaultDetailClarity,
    val cinemaTone: Boolean = RenderAlgorithmMode.CINEMA_PRO.cinemaToneDefault,
    val isExporting: Boolean = false,
    val progress: Float = 0f,
    val currentExportFrame: Int = 0,
    val totalExportFrames: Int = 0,
    val etaSeconds: Int = -1,
    val completedUri: Uri? = null,
    val completedFileName: String? = null,
    val errorMessage: String? = null
)

enum class ReferencePinMode(val label: String) {
    CORNER_PIP("Corner PiP"),
    FULL_GHOST("Full Ghost")
}

enum class ViewportSelectionMode(val label: String) {
    OBJECT("Object"),
    FACE("Face"),
    EDGE("Edge"),
    VERTEX("Vertex")
}

@Immutable
data class StudioUiState(
    val destination: AppDestination = AppDestination.HUB,
    val hubTab: HubTab = HubTab.PROJECTS,
    val scene: SceneDocument = SceneDocument(),
    val selectedNodeId: String? = null,
    val selectedBoneId: String? = null,
    val selectedKeyframeId: String? = null,
    val copiedKeyframe: Keyframe? = null,
    val editorMode: EditorMode = EditorMode.OBJECT,
    val editSubMode: EditSubMode = EditSubMode.FACE,
    val selectedElementIndex: Int = 0,
    val shadingMode: ShadingMode = ShadingMode.MATERIAL,
    val transformTool: TransformTool = TransformTool.MOVE,
    val transformAxis: TransformAxis = TransformAxis.ALL,
    val showGrid: Boolean = true,
    val showSkeleton: Boolean = true,
    val ikEnabled: Boolean = true,
    val selectedIkLimb: IkLimb? = IkLimb.RIGHT_HAND,
    val ikPoleAngle: Float = 0f,
    val footPinEnabled: Boolean = false,
    val showOnionSkin: Boolean = false,
    val showBodyColliders: Boolean = false,
    val showSafeFrame: Boolean = false,
    val cameraPipEnabled: Boolean = false,
    val cameraPipCorner: com.example.engine.model.CameraPipCorner = com.example.engine.model.CameraPipCorner.TOP_RIGHT,
    val showCameraCutTrack: Boolean = true,
    val directorBarOpen: Boolean = false,
    val turntableMode: Boolean = false,
    val viewportFps: Int = 60,
    val activeGestureHint: String? = null,
    val poseBlendWeight: Float = 1.0f,
    val pendingPbrSlot: PbrChannelSlot = PbrChannelSlot.ALBEDO,
    val inspectorOpen: Boolean = false,
    val inspectorTab: InspectorTab = InspectorTab.TRANSFORM,
    val outlinerOpen: Boolean = false,
    val materialStripOpen: Boolean = false,
    val multiSelectedNodeIds: Set<String> = emptySet(),
    val activeModal: EditorModalSheet = EditorModalSheet.NONE,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isDirty: Boolean = false,
    val lastSavedTime: Long = 0L,
    val importReport: ImportInspectionReport? = null,
    val pendingSmartCityImport: com.example.engine.io.LargeScenePreImportInfo? = null,
    val creatorSpec: CharacterBuildSpec = CharacterBuildSpec(name = "Custom Hero 01"),
    val exportState: ExportUiState = ExportUiState(),
    val isScriptRunning: Boolean = false,
    val lastScriptLogs: List<String> = emptyList(),
    val lastScriptError: String? = null,
    val lastScriptStats: String? = null,
    val isExportingSkillZip: Boolean = false,
    val skillExportProgress: String? = null,
    val studioSettings: StudioSettingsState = StudioSettingsState(),
    val showStudioSettings: Boolean = false,
    val referenceImagePath: String? = null,
    val referenceImageVisible: Boolean = true,
    val referenceImageMode: ReferencePinMode = ReferencePinMode.CORNER_PIP,
    val referenceImageOpacity: Float = 0.55f,
    val rigWizardStep: RigWizardStep = RigWizardStep.SELECT,
    val rigJointPlacementMode: JointPlacementMode = JointPlacementMode.MIDPOINT,
    val rigWizardSymmetry: Boolean = true,
    val poseOffsetBodyPart: PoseOffsetBodyPart = PoseOffsetBodyPart.UPPER_ARMS,
    val poseOffsetMirror: Boolean = true,
    val weightPaintConfig: WeightPaintConfig = WeightPaintConfig(),
    val texturePaintConfig: TexturePaintConfig = TexturePaintConfig(),
    val precisionTransformOrientation: TransformOrientation = TransformOrientation.GLOBAL,
    val precisionRotateAxis: TransformAxis = TransformAxis.Y,
    val bakeInProgress: Boolean = false,
    val lastBakeSummary: String? = null,
    val lastUvPackStats: UvPackStats? = null,
    val customCollections: List<String> = listOf("Character", "Armor", "Weapons", "Props", "Environment"),
    val isSculptMode: Boolean = false,
    val activeSculptBrush: SculptBrush = SculptBrush.CLAY,
    val sculptRadius: Float = 0.35f,
    val sculptStrength: Float = 0.40f,
    val sculptSubtract: Boolean = false,
    val sculptMirrorX: Boolean = true,
    val sculptMirrorY: Boolean = false,
    val sculptMirrorZ: Boolean = false,
    val sculptBrushRingScreenPos: Offset? = null,
    val toastMessage: String? = null
)
