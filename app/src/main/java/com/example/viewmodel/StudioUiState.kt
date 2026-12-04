package com.example.viewmodel

import android.net.Uri
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.ExportFormat
import com.example.engine.model.ExportResolution
import com.example.engine.model.IkLimb
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.ImportInspectionReport
import com.example.engine.model.Keyframe
import com.example.engine.model.PbrChannelSlot
import com.example.engine.model.RenderAlgorithmMode
import com.example.engine.model.RenderQuality
import com.example.engine.model.SceneDocument
import com.example.engine.model.ShadingMode
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformTool
import com.example.engine.model.VideoCodec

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
    PYTHON_SCRIPT,
    EXPORT,
    BLENDER_GUIDE
}

data class ExportUiState(
    val format: ExportFormat = ExportFormat.MP4,
    val resolution: ExportResolution = ExportResolution.FHD_1080,
    val fps: Int = 30,
    val startFrame: Int = 0,
    val endFrame: Int = 120,
    val quality: RenderQuality = RenderQuality.HIGH,
    val imageCodec: ImageSequenceCodec = ImageSequenceCodec.JPEG,
    val videoCodec: VideoCodec = VideoCodec.AUTO,
    val algorithmMode: RenderAlgorithmMode = RenderAlgorithmMode.CINEMA_PRO,
    val sharpness: Float = RenderAlgorithmMode.CINEMA_PRO.defaultSharpness,
    val detailClarity: Float = RenderAlgorithmMode.CINEMA_PRO.defaultDetailClarity,
    val cinemaTone: Boolean = RenderAlgorithmMode.CINEMA_PRO.cinemaToneDefault,
    val isExporting: Boolean = false,
    val progress: Float = 0f,
    val completedUri: Uri? = null,
    val completedFileName: String? = null,
    val errorMessage: String? = null
)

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
    val showSafeFrame: Boolean = false,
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
    val creatorSpec: CharacterBuildSpec = CharacterBuildSpec(name = "Custom Hero 01"),
    val exportState: ExportUiState = ExportUiState(),
    val isScriptRunning: Boolean = false,
    val lastScriptLogs: List<String> = emptyList(),
    val lastScriptError: String? = null,
    val lastScriptStats: String? = null,
    val toastMessage: String? = null
)
