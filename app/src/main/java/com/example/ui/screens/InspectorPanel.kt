package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.AutoRigTemplate
import com.example.engine.animation.DuelStyle
import com.example.engine.animation.IkChainKind
import com.example.engine.animation.InbetweenStyle
import com.example.engine.animation.InteractionAction
import com.example.engine.animation.ModularRigPreset
import com.example.engine.model.AutoFitCategory
import com.example.engine.model.ModularLimbType
import com.example.engine.model.BackdropPreset
import com.example.engine.model.CameraData
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.HairPreset
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.ProceduralHdriConfig
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.Environment3DFactory
import com.example.engine.model.IkLimb
import com.example.engine.model.SculptBrush
import com.example.engine.model.LightData
import com.example.engine.model.LightMasks
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.NodeType
import com.example.engine.model.PbrChannelSlot
import com.example.engine.model.PivotMode
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.SkinPreset
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.CloudClusterConfig
import com.example.engine.model.LandscapeConfig
import com.example.engine.model.LightBeamData
import com.example.engine.model.ProceduralMotionConfig
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SurfaceScatterMode
import com.example.data.PanelStyle
import com.example.engine.model.Transform3D
import com.example.engine.model.Vec3
import com.example.engine.model.WeatherPreset
import com.example.viewmodel.ReferencePinMode
import com.example.ui.components.AxisSliderRow
import com.example.ui.components.ColorSwatchGrid
import com.example.ui.components.StudioControlCard
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioGlassSurface
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.InspectorTab
import com.example.viewmodel.StudioUiState

@Composable
fun StudioInspectorPanel(
    state: StudioUiState,
    onSelectTab: (InspectorTab) -> Unit,
    onClose: () -> Unit,
    onSelectNode: (String) -> Unit,
    onSetParent: (String, String?) -> Unit,
    onFocusSelected: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onDeleteSelected: () -> Unit,
    onApplyBackdrop: (BackdropPreset, Boolean) -> Unit,
    onToggleOnionSkin: () -> Unit,
    onToggleSafeFrame: () -> Unit,
    onToggleTurntable: () -> Unit,
    onUpdateTransform: (Transform3D) -> Unit,
    onAddPrimitive: (PrimitiveKind) -> Unit,
    onSetEditorMode: (EditorMode) -> Unit,
    onSetEditSubMode: (EditSubMode) -> Unit,
    onCycleEditElement: (Int) -> Unit,
    onEditSubDelta: (Vec3) -> Unit,
    onExtrudeFace: () -> Unit,
    onInsetFace: () -> Unit,
    onBevelMesh: () -> Unit,
    onSubdivideMesh: () -> Unit,
    onUpdateMaterial: (MaterialData) -> Unit,
    onApplySkinPreset: (SkinPreset) -> Unit,
    onPickPbrTexture: (PbrChannelSlot) -> Unit,
    onClearPbrTexture: (PbrChannelSlot) -> Unit,
    onOpenMaterialLibrary: () -> Unit,
    onAddLight: (LightType) -> Unit,
    onUpdateLight: (LightData) -> Unit,
    onAddCamera: () -> Unit,
    onUpdateCamera: (CameraData) -> Unit,
    onAttachHumanoidRig: () -> Unit,
    onSelectBone: (String) -> Unit,
    onAddChildBone: (String) -> Unit,
    onRenameBone: (String) -> Unit,
    onDeleteBone: () -> Unit,
    onUpdateBonePose: (Vec3, Float?) -> Unit,
    onResetPose: () -> Unit,
    onAutoBindWeights: () -> Unit,
    onToggleIkMode: () -> Unit,
    onSelectIkLimb: (IkLimb) -> Unit,
    onNudgeIkTarget: (Vec3) -> Unit,
    onSetIkPoleAngle: (Float) -> Unit,
    onToggleFootPin: () -> Unit,
    onKeyIkLimb: () -> Unit,
    onMirrorPose: () -> Unit,
    onOpenPoseLibrary: () -> Unit,
    onUpdateCameraCinematic: (
        nodeId: String,
        lookAtTargetNodeId: String?,
        clearLookAtTarget: Boolean,
        lookAtHeightOffset: Float?,
        followTargetOffset: Boolean?,
        shakePreset: CameraShakePreset?,
        shakeIntensity: Float?,
        dutchRollDeg: Float?
    ) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onAddCameraCutAtCurrentFrame: (cameraNodeId: String, blendFrames: Int) -> Unit = { _, _ -> },
    onRemoveCameraCut: (cutId: String) -> Unit = {},
    onAddCinematicCamera: () -> Unit = onAddCamera,
    onBeginTransformUndo: () -> Unit = {},
    onUpdateSkyConfig: (SkyEnvironmentConfig) -> Unit = {},
    onPickSkyPanorama: () -> Unit = {},
    onClearSkyPanorama: () -> Unit = {},
    onSetCastShadow: (Boolean) -> Unit = {},
    onSetWetness: (Float) -> Unit = {},
    onSetLightMask: (Int) -> Unit = {},
    onSetPivot: (PivotMode) -> Unit = {},
    onDuplicateLinked: () -> Unit = {},
    onUpdateLandscape: (LandscapeConfig) -> Unit = {},
    onPaintTerrainBiomes: (Float, Float, Float) -> Unit = { _, _, _ -> },
    onUpdateCloudCluster: (CloudClusterConfig) -> Unit = {},
    onUpdateLightBeam: (LightBeamData) -> Unit = {},
    onUpdateAmbientParticles: (AmbientParticleData) -> Unit = {},
    onUpdateProceduralMotion: (ProceduralMotionConfig) -> Unit = {},
    onApplyWeatherPreset: (WeatherPreset) -> Unit = {},
    onUpdateWeatherIntensity: (Float) -> Unit = {},
    onImportHeightmap: () -> Unit = {},
    onCarveTerrainPath: (width: Float, depth: Float, valleySmooth: Float, seed: Int) -> Unit = { _, _, _, _ -> },
    onScatterOnTerrain: (
        sourceNodeId: String,
        count: Int,
        minHeight: Float,
        maxHeight: Float,
        maxSlopeDeg: Float,
        alignToNormal: Boolean
    ) -> Unit = { _, _, _, _, _, _ -> },
    onSnapToTerrain: () -> Unit = {},
    onSetCullDistance: (Float) -> Unit = {},
    onFitAutoRig: (AutoRigTemplate) -> Unit = {},
    onBindSkinGvb: () -> Unit = {},
    onToggleDualQuaternion: (Boolean) -> Unit = {},
    onAttachToBone: (targetCharNodeId: String, boneName: String, offsetPos: Vec3, offsetRot: Vec3, recordUndo: Boolean) -> Unit = { _, _, _, _, _ -> },
    onDetachFromBone: () -> Unit = {},
    onApplyBoneWave: (bonePrefix: String, axis: String, amplitudeDeg: Float, speed: Float, phaseLag: Float) -> Unit = { _, _, _, _, _ -> },
    onApplyWingFlap: (amplitudeDeg: Float, speed: Float) -> Unit = { _, _ -> },
    onApplyQuadrupedWalk: (speed: Float, strideDeg: Float, bodyWeight: Float) -> Unit = { _, _, _ -> },
    onMatchRealHeight: (Float) -> Unit = {},
    onScatterFoliageOnMesh: (sourceNodeId: String, count: Int, mode: SurfaceScatterMode) -> Unit = { _, _, _ -> },
    onAddHangingVines: (count: Int) -> Unit = {},
    onUpdateWater: (waveSpeed: Float, waveHeight: Float) -> Unit = { _, _ -> },
    onLoadReferenceImage: () -> Unit = {},
    onSetReferenceMode: (ReferencePinMode) -> Unit = {},
    onSetReferenceOpacity: (Float) -> Unit = {},
    onToggleReferenceVisible: () -> Unit = {},
    onClearReferenceImage: () -> Unit = {},
    onSetLocomotionStyle: (style: LocomotionStyle, speed: Float, blendFrames: Int, enabled: Boolean, recordUndo: Boolean) -> Unit = { _, _, _, _, _ -> },
    onWalkToTarget: (targetX: Float, targetZ: Float, style: LocomotionStyle, durationFrames: Int) -> Unit = { _, _, _, _ -> },
    onInteractWithObject: (propNodeId: String?, action: InteractionAction) -> Unit = { _, _ -> },
    onChoreographDuel: (opponentNodeId: String, style: DuelStyle, slowmoImpact: Boolean) -> Unit = { _, _, _ -> },
    onChoreographCrowdSurround: (attackerIds: List<String>, radius: Float) -> Unit = { _, _ -> },
    onUpdateToonShader: (enabled: Boolean, steps: Int, outlineWidth: Float, rimStrength: Float, smoothFaceNormals: Boolean, recordUndo: Boolean) -> Unit = { _, _, _, _, _, _ -> },
    onCreateHairStrand: (style: HairPreset, count: Int, length: Float, taper: Float, colorHex: Long) -> Unit = { _, _, _, _, _ -> },
    onFitAndTransferOutfit: (bodyNodeId: String, offset: Float, thickness: Float) -> Unit = { _, _, _ -> },
    onAddSpringBone: (boneName: String, stiffness: Float, damping: Float, gravity: Float) -> Unit = { _, _, _, _ -> },
    onRemoveSpringBone: (boneName: String) -> Unit = {},
    onSetFacialExpression: (preset: FacialExpressionPreset, weight: Float, autoBlink: Boolean, recordUndo: Boolean) -> Unit = { _, _, _, _ -> },
    onApplySculptStroke: (brush: SculptBrush, radius: Float, strength: Float, mirrorX: Boolean) -> Unit = { _, _, _, _ -> },
    onUpdateColorGrading: (ColorGradingConfig) -> Unit = {},
    onSolveIkTarget: (chain: IkChainKind, targetWorld: Vec3) -> Unit = { _, _ -> },
    onLiveSolveIkTarget: (chain: IkChainKind, targetWorld: Vec3) -> Unit = onSolveIkTarget,
    onPinLimb: (chain: IkChainKind, pinWorld: Vec3) -> Unit = { _, _ -> },
    onClearLimbPin: (chain: IkChainKind) -> Unit = {},
    onGenerateInbetween: (style: InbetweenStyle, arcHeight: Float) -> Unit = { _, _ -> },
    onVerifyRig: () -> Unit = {},
    onUpdateProceduralHdri: (ProceduralHdriConfig) -> Unit = {},
    onApplyStudioLookdev: (ProceduralHdriPreset) -> Unit = {},
    onAutoFitNode: (category: AutoFitCategory, avoidOverlap: Boolean) -> Unit = { _, _ -> },
    onApplyModularPreset: (ModularRigPreset) -> Unit = {},
    onPlaceRigLandmarks: (chinY: Float, neckY: Float, hipY: Float, ankleY: Float, mirror: Boolean) -> Unit = { _, _, _, _, _ -> },
    onToggleReferenceEdit: (Boolean) -> Unit = {},
    onNudgeReferenceBone: (Vec3, Boolean) -> Unit = { _, _ -> },
    onMatchRebuildRig: (keepAnimation: Boolean) -> Unit = {},
    onAddModularLimb: (limbType: ModularLimbType, parentBone: String, boneCount: Int, mirror: Boolean) -> Unit = { _, _, _, _ -> },
    onSetThreeBoneIkInfluence: (Float) -> Unit = {},
    onSolveThreeBoneIk: (limbName: String, targetWorld: Vec3, influence: Float) -> Unit = { _, _, _ -> },
    onSmartBindRig: (splitParts: Boolean, lockEyeballs: Boolean, smoothPasses: Int) -> Unit = { _, _, _ -> },
    onSmoothWeights: (Int) -> Unit = {},
    onToggleFacialRig: (enabled: Boolean, blinkValue: Float, recordUndo: Boolean) -> Unit = { _, _, _ -> },
    onSelectBoneFromPicker: (boneId: String, ikLimb: IkLimb?) -> Unit = { _, _ -> },
    onSelectRigWizardStep: (com.example.engine.model.RigWizardStep) -> Unit = {},
    onSetRigJointPlacementMode: (com.example.engine.model.JointPlacementMode) -> Unit = {},
    onSetRigWizardSymmetry: (Boolean) -> Unit = {},
    onSnapRigJoint: (jointName: String?, placement: com.example.engine.model.JointPlacementMode, snapToCenter: Boolean, mirror: Boolean) -> Unit = { _, _, _, _ -> },
    onMirrorRigBodyJoints: (leftToRight: Boolean) -> Unit = {},
    onRigHandFingers: (fingerCount: Int, mirror: Boolean, thumbAngleDeg: Float) -> Unit = { _, _, _ -> },
    onApplyCalibratePreviewMotion: (com.example.engine.model.CalibratePreviewMotion) -> Unit = {},
    onSetPoseOffsetBodyPart: (com.example.engine.model.PoseOffsetBodyPart) -> Unit = {},
    onSetPoseOffsetMirror: (Boolean) -> Unit = {},
    onCalibratePoseOffset: (bodyPart: com.example.engine.model.PoseOffsetBodyPart, x: Float, y: Float, z: Float, mirror: Boolean, recordUndo: Boolean) -> Unit = { _, _, _, _, _, _ -> },
    onResetPoseOffset: (bodyPart: com.example.engine.model.PoseOffsetBodyPart, mirror: Boolean) -> Unit = { _, _ -> },
    onResetAllPoseOffsets: () -> Unit = {},
    onUpdateWeightPaintConfig: ((com.example.engine.model.WeightPaintConfig) -> com.example.engine.model.WeightPaintConfig) -> Unit = {},
    onSetWeightHeatmapEnabled: (Boolean, String?) -> Unit = { _, _ -> },
    onApplyWeightBrushAtActiveJoint: () -> Unit = {},
    phaseD2Actions: PhaseD2WorkshopActions = PhaseD2WorkshopActions(),
    phaseEActions: PhaseEModelingActions = PhaseEModelingActions(),
    stagePbrKitActions: StagePbrKitActions? = null,
    panelStyle: PanelStyle = PanelStyle.SOLID,
    isPortraitDocked: Boolean = false,
    isCompactHeight: Boolean = false,
    onToggleCompactHeight: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val selectedNode = state.scene.nodes.firstOrNull { it.id == state.selectedNodeId }
    val evaluatedTransform = remember(state.scene, selectedNode?.id) {
        if (selectedNode == null) {
            null
        } else {
            AnimationEvaluator.evaluate(state.scene, state.scene.timeline.currentFrame)
                .nodeStates[selectedNode.id]?.transform ?: selectedNode.transform
        }
    }

    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RectangleShape,
        showBorder = false,
        modifier = modifier
            .fillMaxHeight()
            .testTag("studio_inspector_panel")
    ) {
        Row(modifier = Modifier.fillMaxHeight().fillMaxWidth()) {
            if (!isPortraitDocked) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(HairlineBorder)
                )
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (isPortraitDocked) {
                    HorizontalDivider(color = HairlineBorder, thickness = 1.dp)
                }
            if (isPortraitDocked) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.24f))
                    )
                }
            }
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.04f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = selectedNode?.name ?: "Scene Inspector",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = state.inspectorTab.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                if (isPortraitDocked && onToggleCompactHeight != null) {
                    Surface(
                        onClick = onToggleCompactHeight,
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .height(36.dp)
                            .testTag("inspector_height_toggle_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = if (isCompactHeight) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = if (isCompactHeight) "Expand to Half height" else "Shrink to Compact height",
                                tint = StudioCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isCompactHeight) "Half" else "Compact",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp).testTag("inspector_close_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Inspector", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
            }

            // Inspector Tabs (single clean studio accent)
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(InspectorTab.entries) { tab ->
                    StudioFilterChip(
                        label = tab.label,
                        selected = state.inspectorTab == tab,
                        onClick = { onSelectTab(tab) },
                        accentColor = ElectricIndigo
                    )
                }
            }

            HorizontalDivider(color = HairlineBorder)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (state.inspectorTab) {
                    InspectorTab.OUTLINER -> OutlinerInspectorContent(
                        scene = state.scene,
                        selectedNode = selectedNode,
                        onSelectNode = onSelectNode,
                        onSetParent = onSetParent,
                        onFocusSelected = onFocusSelected,
                        onDuplicateSelected = onDuplicateSelected,
                        onDeleteSelected = onDeleteSelected
                    )
                    InspectorTab.WORLD -> World3DInspectorContent(
                        currentBackdrop = state.scene.backdropPreset,
                        skyConfig = state.scene.skyConfig,
                        showOnionSkin = state.showOnionSkin,
                        showSafeFrame = state.showSafeFrame,
                        turntableMode = state.turntableMode,
                        referenceImagePath = state.referenceImagePath,
                        referenceImageVisible = state.referenceImageVisible,
                        referenceImageMode = state.referenceImageMode,
                        referenceImageOpacity = state.referenceImageOpacity,
                        onApplyBackdrop = onApplyBackdrop,
                        onUpdateSkyConfig = onUpdateSkyConfig,
                        onApplyWeatherPreset = onApplyWeatherPreset,
                        onUpdateWeatherIntensity = onUpdateWeatherIntensity,
                        onPickSkyPanorama = onPickSkyPanorama,
                        onClearSkyPanorama = onClearSkyPanorama,
                        onToggleOnionSkin = onToggleOnionSkin,
                        onToggleSafeFrame = onToggleSafeFrame,
                        onToggleTurntable = onToggleTurntable,
                        onLoadReferenceImage = onLoadReferenceImage,
                        onSetReferenceMode = onSetReferenceMode,
                        onSetReferenceOpacity = onSetReferenceOpacity,
                        onToggleReferenceVisible = onToggleReferenceVisible,
                        onClearReferenceImage = onClearReferenceImage,
                        onUpdateColorGrading = onUpdateColorGrading,
                        onUpdateProceduralHdri = onUpdateProceduralHdri,
                        onApplyStudioLookdev = onApplyStudioLookdev,
                        turnaroundPlanes = state.scene.turnaroundPlanes,
                        stagePbrKitActions = stagePbrKitActions
                    )
                    InspectorTab.TRANSFORM -> TransformInspectorContent(
                        node = selectedNode,
                        allNodes = state.scene.nodes,
                        evaluatedTransform = evaluatedTransform,
                        onBeginTransformUndo = onBeginTransformUndo,
                        onUpdateTransform = onUpdateTransform,
                        onDuplicate = onDuplicateSelected,
                        onDelete = onDeleteSelected,
                        onUpdateLandscape = onUpdateLandscape,
                        onPaintTerrainBiomes = onPaintTerrainBiomes,
                        onImportHeightmap = onImportHeightmap,
                        onCarveTerrainPath = onCarveTerrainPath,
                        onScatterOnTerrain = onScatterOnTerrain,
                        onSnapToTerrain = onSnapToTerrain,
                        onSetCullDistance = onSetCullDistance,
                        onUpdateCloudCluster = onUpdateCloudCluster,
                        onUpdateLightBeam = onUpdateLightBeam,
                        onUpdateAmbientParticles = onUpdateAmbientParticles,
                        onUpdateProceduralMotion = onUpdateProceduralMotion,
                        onUpdateWater = onUpdateWater,
                        proportionalConfig = state.scene.proportionalEdit,
                        precisionOrientation = state.precisionTransformOrientation,
                        precisionRotateAxis = state.precisionRotateAxis,
                        onUpdateProportional = phaseD2Actions.onUpdateProportionalEdit,
                        onSetPrecisionOrientation = phaseD2Actions.onSetPrecisionOrientation,
                        onSetPrecisionRotateAxis = phaseD2Actions.onSetPrecisionRotateAxis,
                        onApplyPrecisionTransform = phaseD2Actions.onApplyPrecisionTransform
                    )
                    InspectorTab.MODEL -> ModelingInspectorContent(
                        node = selectedNode,
                        allNodes = state.scene.nodes,
                        editorMode = state.editorMode,
                        editSubMode = state.editSubMode,
                        selectedElementIndex = state.selectedElementIndex,
                        onAddPrimitive = onAddPrimitive,
                        onSetEditorMode = onSetEditorMode,
                        onSetEditSubMode = onSetEditSubMode,
                        onCycleEditElement = onCycleEditElement,
                        onEditSubDelta = onEditSubDelta,
                        onExtrudeFace = onExtrudeFace,
                        onInsetFace = onInsetFace,
                        onBevelMesh = onBevelMesh,
                        onSubdivideMesh = onSubdivideMesh,
                        onSetPivot = onSetPivot,
                        onDuplicateLinked = onDuplicateLinked,
                        onMatchRealHeight = onMatchRealHeight,
                        onScatterFoliageOnMesh = onScatterFoliageOnMesh,
                        onAddHangingVines = onAddHangingVines,
                        onUpdateWater = onUpdateWater,
                        onApplySculptStroke = onApplySculptStroke,
                        onAutoFitNode = onAutoFitNode,
                        lastUvStats = state.lastUvPackStats,
                        bakeInProgress = state.bakeInProgress,
                        lastBakeSummary = state.lastBakeSummary,
                        onAutoUvPack = phaseD2Actions.onAutoUvPack,
                        onApplyMeshEditOp = phaseD2Actions.onApplyMeshEditOp,
                        onBakeHighToLow = phaseD2Actions.onBakeHighToLow,
                        phaseEActions = phaseEActions,
                        stagePbrKitActions = stagePbrKitActions
                    )
                    InspectorTab.MATERIAL -> MaterialInspectorContent(
                        node = selectedNode,
                        onUpdateMaterial = onUpdateMaterial,
                        onApplySkinPreset = onApplySkinPreset,
                        onPickPbrTexture = onPickPbrTexture,
                        onClearPbrTexture = onClearPbrTexture,
                        onOpenMaterialLibrary = onOpenMaterialLibrary,
                        onSetCastShadow = onSetCastShadow,
                        onSetWetness = onSetWetness,
                        onSetLightMask = onSetLightMask,
                        onUpdateToonShader = onUpdateToonShader,
                        texturePaintConfig = state.texturePaintConfig,
                        onToggleTexturePaint = phaseD2Actions.onToggleTexturePaint,
                        onUpdateTexturePaintConfig = phaseD2Actions.onUpdateTexturePaintConfig,
                        onUndoTexturePaintStroke = phaseD2Actions.onUndoTexturePaintStroke,
                        onClearTexturePaintMask = phaseD2Actions.onClearTexturePaintMask,
                        stagePbrKitActions = stagePbrKitActions
                    )
                    InspectorTab.LIGHT_CAM -> LightCameraInspectorContent(
                        node = selectedNode,
                        scene = state.scene,
                        onAddLight = onAddLight,
                        onUpdateLight = onUpdateLight,
                        onSetLightMask = onSetLightMask,
                        onAddCamera = onAddCamera,
                        onUpdateCamera = onUpdateCamera,
                        onUpdateCameraCinematic = onUpdateCameraCinematic,
                        onAddCameraCutAtCurrentFrame = onAddCameraCutAtCurrentFrame,
                        onRemoveCameraCut = onRemoveCameraCut,
                        onAddCinematicCamera = onAddCinematicCamera
                    )
                    InspectorTab.RIG -> RiggingInspectorContent(
                        node = selectedNode,
                        allNodes = state.scene.nodes,
                        selectedBoneId = state.selectedBoneId,
                        ikEnabled = state.ikEnabled,
                        selectedIkLimb = state.selectedIkLimb,
                        ikPoleAngle = state.ikPoleAngle,
                        footPinEnabled = state.footPinEnabled,
                        onAttachHumanoidRig = onAttachHumanoidRig,
                        onSelectBone = onSelectBone,
                        onAddChildBone = onAddChildBone,
                        onRenameBone = onRenameBone,
                        onDeleteBone = onDeleteBone,
                        onUpdateBonePose = onUpdateBonePose,
                        onResetPose = onResetPose,
                        onAutoBindWeights = onAutoBindWeights,
                        onToggleIkMode = onToggleIkMode,
                        onSelectIkLimb = onSelectIkLimb,
                        onNudgeIkTarget = onNudgeIkTarget,
                        onSetIkPoleAngle = onSetIkPoleAngle,
                        onToggleFootPin = onToggleFootPin,
                        onKeyIkLimb = onKeyIkLimb,
                        onMirrorPose = onMirrorPose,
                        onOpenPoseLibrary = onOpenPoseLibrary,
                        onFitAutoRig = onFitAutoRig,
                        onBindSkinGvb = onBindSkinGvb,
                        onToggleDualQuaternion = onToggleDualQuaternion,
                        onAttachToBone = onAttachToBone,
                        onDetachFromBone = onDetachFromBone,
                        onApplyBoneWave = onApplyBoneWave,
                        onApplyWingFlap = onApplyWingFlap,
                        onApplyQuadrupedWalk = onApplyQuadrupedWalk,
                        onSetLocomotionStyle = onSetLocomotionStyle,
                        onWalkToTarget = onWalkToTarget,
                        onInteractWithObject = onInteractWithObject,
                        onChoreographDuel = onChoreographDuel,
                        onChoreographCrowdSurround = onChoreographCrowdSurround,
                        onCreateHairStrand = onCreateHairStrand,
                        onFitAndTransferOutfit = onFitAndTransferOutfit,
                        onAddSpringBone = onAddSpringBone,
                        onRemoveSpringBone = onRemoveSpringBone,
                        onSetFacialExpression = onSetFacialExpression,
                        onSolveIkTarget = onSolveIkTarget,
                        onLiveSolveIkTarget = onLiveSolveIkTarget,
                        onPinLimb = onPinLimb,
                        onClearLimbPin = onClearLimbPin,
                        onGenerateInbetween = onGenerateInbetween,
                        onVerifyRig = onVerifyRig,
                        onApplyModularPreset = onApplyModularPreset,
                        onPlaceRigLandmarks = onPlaceRigLandmarks,
                        onToggleReferenceEdit = onToggleReferenceEdit,
                        onNudgeReferenceBone = onNudgeReferenceBone,
                        onMatchRebuildRig = onMatchRebuildRig,
                        onAddModularLimb = onAddModularLimb,
                        onSetThreeBoneIkInfluence = onSetThreeBoneIkInfluence,
                        onSolveThreeBoneIk = onSolveThreeBoneIk,
                        onSmartBindRig = onSmartBindRig,
                        onSmoothWeights = onSmoothWeights,
                        onToggleFacialRig = onToggleFacialRig,
                        onSelectBoneFromPicker = onSelectBoneFromPicker,
                        rigWizardStep = state.rigWizardStep,
                        rigJointPlacementMode = state.rigJointPlacementMode,
                        rigWizardSymmetry = state.rigWizardSymmetry,
                        poseOffsetBodyPart = state.poseOffsetBodyPart,
                        poseOffsetMirror = state.poseOffsetMirror,
                        weightPaintConfig = state.weightPaintConfig,
                        onSelectRigWizardStep = onSelectRigWizardStep,
                        onSetRigJointPlacementMode = onSetRigJointPlacementMode,
                        onSetRigWizardSymmetry = onSetRigWizardSymmetry,
                        onSnapRigJoint = onSnapRigJoint,
                        onMirrorRigBodyJoints = onMirrorRigBodyJoints,
                        onRigHandFingers = onRigHandFingers,
                        onApplyCalibratePreviewMotion = onApplyCalibratePreviewMotion,
                        onSetPoseOffsetBodyPart = onSetPoseOffsetBodyPart,
                        onSetPoseOffsetMirror = onSetPoseOffsetMirror,
                        onCalibratePoseOffset = onCalibratePoseOffset,
                        onResetPoseOffset = onResetPoseOffset,
                        onResetAllPoseOffsets = onResetAllPoseOffsets,
                        onUpdateWeightPaintConfig = onUpdateWeightPaintConfig,
                        onSetWeightHeatmapEnabled = onSetWeightHeatmapEnabled,
                        onApplyWeightBrushAtActiveJoint = onApplyWeightBrushAtActiveJoint
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun World3DInspectorContent(
    currentBackdrop: BackdropPreset,
    skyConfig: SkyEnvironmentConfig,
    showOnionSkin: Boolean,
    showSafeFrame: Boolean,
    turntableMode: Boolean,
    referenceImagePath: String?,
    referenceImageVisible: Boolean,
    referenceImageMode: ReferencePinMode,
    referenceImageOpacity: Float,
    onApplyBackdrop: (BackdropPreset, Boolean) -> Unit,
    onUpdateSkyConfig: (SkyEnvironmentConfig) -> Unit,
    onApplyWeatherPreset: (WeatherPreset) -> Unit,
    onUpdateWeatherIntensity: (Float) -> Unit,
    onPickSkyPanorama: () -> Unit,
    onClearSkyPanorama: () -> Unit,
    onToggleOnionSkin: () -> Unit,
    onToggleSafeFrame: () -> Unit,
    onToggleTurntable: () -> Unit,
    onLoadReferenceImage: () -> Unit,
    onSetReferenceMode: (ReferencePinMode) -> Unit,
    onSetReferenceOpacity: (Float) -> Unit,
    onToggleReferenceVisible: () -> Unit,
    onClearReferenceImage: () -> Unit,
    onUpdateColorGrading: (ColorGradingConfig) -> Unit = {},
    onUpdateProceduralHdri: (ProceduralHdriConfig) -> Unit = {},
    onApplyStudioLookdev: (ProceduralHdriPreset) -> Unit = {},
    turnaroundPlanes: List<com.example.engine.model.TurnaroundPlaneConfig> = emptyList(),
    stagePbrKitActions: StagePbrKitActions? = null
) {
    var include3DProps by remember { mutableStateOf(true) }

    // 1-Click Dynamic Weather Controller
    StudioControlCard(
        title = "1-Click Dynamic Weather",
        accentColor = StudioSliderAccents.WorldLandscape,
        modifier = Modifier.testTag("world_dynamic_weather_card")
    ) {
        WeatherPreset.entries.chunked(3).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                row.forEach { preset ->
                    val isActive = skyConfig.activeWeatherPreset.equals(preset.name, ignoreCase = true)
                    Surface(
                        onClick = { onApplyWeatherPreset(preset) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (isActive) StudioSliderAccents.WorldLandscape.copy(alpha = 0.22f) else SurfaceCard,
                        border = BorderStroke(
                            if (isActive) 1.4.dp else 1.dp,
                            if (isActive) StudioSliderAccents.WorldLandscape else HairlineBorder
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(36.dp)
                            .testTag("world_weather_${preset.name}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = preset.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isActive) TextPrimary else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
        StudioProSlider(
            label = "Intensity",
            value = skyConfig.weatherIntensity,
            valueRange = 0f..1f,
            onValueChange = onUpdateWeatherIntensity,
            defaultValue = 0.75f,
            valueText = "${(skyConfig.weatherIntensity * 100).toInt()}%",
            accentColor = StudioSliderAccents.WorldLandscape,
            modifier = Modifier.testTag("world_weather_intensity_slider")
        )
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(Icons.Rounded.Landscape, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(18.dp))
        Text("3D Background Worlds", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Load 3D Set & Stage Lights", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Switch(checked = include3DProps, onCheckedChange = { include3DProps = it })
    }

    BackdropPreset.entries.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            pair.forEach { preset ->
                val isSel = preset == currentBackdrop
                Surface(
                    onClick = { onApplyBackdrop(preset, include3DProps) },
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceCard,
                    border = BorderStroke(if (isSel) 1.6.dp else 1.dp, if (isSel) StudioCyan else HairlineBorder),
                    modifier = Modifier.weight(1f).testTag("world_preset_${preset.name}")
                ) {
                    Column {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(preset.zenithHex), Color(preset.horizonHex), Color(preset.groundHex))
                                    )
                                )
                        )
                        Text(
                            text = preset.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSel) StudioCyan else TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }

    HorizontalDivider(color = HairlineBorder)
    Text("World Atmosphere & 360° Sky", style = MaterialTheme.typography.titleSmall, color = StudioCyan)

    // 360 Equirectangular Sky Image Picker (Zero Storage Permission Photo Picker)
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, if (skyConfig.skyPanoramaPath != null) StudioCyan.copy(alpha = 0.6f) else HairlineBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("360° Sky Image", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                Text(
                    skyConfig.skyPanoramaPath?.substringAfterLast('/') ?: "Procedural Sky Dome",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = if (skyConfig.skyPanoramaPath != null) StudioCyan else TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onPickSkyPanorama,
                border = BorderStroke(1.dp, ElectricIndigo),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(32.dp).testTag("world_pick_sky_panorama_button")
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("Load", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
            }
            if (skyConfig.skyPanoramaPath != null) {
                IconButton(
                    onClick = onClearSkyPanorama,
                    modifier = Modifier.size(30.dp).testTag("world_clear_sky_panorama_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear 360 Sky Image", tint = DangerRed, modifier = Modifier.size(16.dp))
                }
            }
        }
    }

    if (skyConfig.skyPanoramaPath != null) {
        AxisSliderRow(
            axisLabel = "Rt",
            value = skyConfig.skyPanoramaRotationDeg,
            valueRange = 0f..360f,
            onValueChange = { onUpdateSkyConfig(skyConfig.copy(skyPanoramaRotationDeg = it)) },
            unit = "°",
            axisColor = StudioCyan,
            defaultValue = 0f
        )
        AxisSliderRow(
            axisLabel = "Ex",
            value = skyConfig.skyPanoramaExposure,
            valueRange = 0.2f..2.5f,
            onValueChange = { onUpdateSkyConfig(skyConfig.copy(skyPanoramaExposure = it)) },
            axisColor = KeyframeAmber,
            defaultValue = 1.0f
        )
    }

    Text("Sun Direction (Azimuth / Elevation)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
    AxisSliderRow(
        axisLabel = "Az",
        value = skyConfig.sunAzimuthDeg,
        valueRange = -180f..180f,
        onValueChange = { onUpdateSkyConfig(skyConfig.copy(sunAzimuthDeg = it)) },
        unit = "°",
        axisColor = KeyframeAmber,
        defaultValue = skyConfig.preset.sunAzimuthDeg
    )
    AxisSliderRow(
        axisLabel = "El",
        value = skyConfig.sunElevationDeg,
        valueRange = 4f..88f,
        onValueChange = { onUpdateSkyConfig(skyConfig.copy(sunElevationDeg = it)) },
        unit = "°",
        axisColor = KeyframeAmber,
        defaultValue = skyConfig.preset.sunElevationDeg
    )

    Text("Clouds, Height Fog & Soft Bloom", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
    AxisSliderRow(
        axisLabel = "Cl",
        value = skyConfig.cloudDensity,
        valueRange = 0f..1f,
        onValueChange = { onUpdateSkyConfig(skyConfig.copy(cloudDensity = it)) },
        axisColor = StudioCyan,
        defaultValue = 0.35f
    )
    AxisSliderRow(
        axisLabel = "Fg",
        value = skyConfig.heightFogDensity,
        valueRange = 0f..1f,
        onValueChange = { onUpdateSkyConfig(skyConfig.copy(heightFogDensity = it)) },
        axisColor = ElectricIndigo,
        defaultValue = 0f
    )
    AxisSliderRow(
        axisLabel = "Fh",
        value = skyConfig.heightFogHeight,
        valueRange = 0.5f..25f,
        onValueChange = { onUpdateSkyConfig(skyConfig.copy(heightFogHeight = it)) },
        unit = "m",
        axisColor = ElectricIndigo,
        defaultValue = 4.0f
    )
    AxisSliderRow(
        axisLabel = "Bl",
        value = skyConfig.bloomIntensity,
        valueRange = 0f..1f,
        onValueChange = { onUpdateSkyConfig(skyConfig.copy(bloomIntensity = it)) },
        axisColor = KeyframeAmber,
        defaultValue = 0f
    )

    StudioProSlider(
        label = "Cinematic Vignette",
        value = skyConfig.vignetteStrength,
        valueRange = 0f..1f,
        onValueChange = { onUpdateSkyConfig(skyConfig.copy(vignetteStrength = it)) },
        defaultValue = 0f,
        valueText = if (skyConfig.greenScreenEnabled) "Off (Green)" else "${(skyConfig.vignetteStrength * 100f).toInt()}%",
        accentColor = KeyframeAmber,
        modifier = Modifier.testTag("world_cinematic_vignette_slider")
    )

    Phase6ProceduralHdriCard(
        skyConfig = skyConfig,
        onUpdateProceduralHdri = onUpdateProceduralHdri,
        onApplyStudioLookdev = onApplyStudioLookdev
    )

    Phase4DColorGradingCard(
        skyConfig = skyConfig,
        onUpdateColorGrading = onUpdateColorGrading
    )

    Phase4BReferencePinCard(
        referenceImagePath = referenceImagePath,
        referenceImageVisible = referenceImageVisible,
        referenceImageMode = referenceImageMode,
        referenceImageOpacity = referenceImageOpacity,
        onLoadReferenceImage = onLoadReferenceImage,
        onSetReferenceMode = onSetReferenceMode,
        onSetReferenceOpacity = onSetReferenceOpacity,
        onToggleReferenceVisible = onToggleReferenceVisible,
        onClearReferenceImage = onClearReferenceImage,
        turnaroundPlanes = turnaroundPlanes,
        stagePbrKitActions = stagePbrKitActions
    )

    HorizontalDivider(color = HairlineBorder)
    Text("Pro Viewport Tools", style = MaterialTheme.typography.titleSmall, color = KeyframeAmber)

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Onion Skinning Ghosts", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
            Text("Shows -6F cyan & +6F amber pose silhouettes", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
        Switch(checked = showOnionSkin, onCheckedChange = { onToggleOnionSkin() })
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text("Safe Frame & Rule of Thirds", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
            Text("Camera framing guides for 16:9 / reels", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
        Switch(checked = showSafeFrame, onCheckedChange = { onToggleSafeFrame() })
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.weight(1f)) {
            Text("360° Turntable Showcase", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
            Text("Smooth auto-orbit around subject", style = MaterialTheme.typography.labelSmall, color = TextMuted)
        }
        Switch(checked = turntableMode, onCheckedChange = { onToggleTurntable() })
    }
}

@Composable
private fun OutlinerInspectorContent(
    scene: SceneDocument,
    selectedNode: SceneNode?,
    onSelectNode: (String) -> Unit,
    onSetParent: (String, String?) -> Unit,
    onFocusSelected: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onDeleteSelected: () -> Unit
) {
    Text("Scene Hierarchy (${scene.nodes.size})", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
    scene.nodes.forEach { node ->
        val isSel = node.id == selectedNode?.id
        Surface(
            color = if (isSel) ElectricIndigo.copy(alpha = 0.22f) else SurfaceCard,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, if (isSel) ElectricIndigo else HairlineBorder),
            modifier = Modifier.fillMaxWidth().clickable { onSelectNode(node.id) }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = when (node.nodeType) {
                        NodeType.CHARACTER -> Icons.Rounded.AccessibilityNew
                        NodeType.LIGHT -> Icons.Rounded.Lightbulb
                        NodeType.CAMERA -> Icons.Rounded.Videocam
                        NodeType.MESH, NodeType.TEXT_3D, NodeType.MEDIA_PLANE, NodeType.GROUP -> Icons.Rounded.ViewInAr
                    },
                    contentDescription = null,
                    tint = if (isSel) StudioCyan else TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(node.name, style = MaterialTheme.typography.labelLarge, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val info = buildString {
                        append(node.nodeType.name)
                        node.mesh?.let { append(" • ${it.vertexCount}v/${it.triangleCount}t") }
                        node.skeleton?.let { append(" • ${it.bones.size}b") }
                    }
                    Text(info, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = TextMuted)
                }
            }
        }
    }

    if (selectedNode != null) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onFocusSelected, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, HairlineBorder)) {
                Icon(Icons.Rounded.CenterFocusStrong, null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Focus", color = TextPrimary)
            }
            OutlinedButton(onClick = onDuplicateSelected, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, HairlineBorder)) {
                Icon(Icons.Rounded.ContentCopy, null, tint = TextPrimary, modifier = Modifier.size(16.dp))
            }
            OutlinedButton(onClick = onDeleteSelected, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f))) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = DangerRed, modifier = Modifier.size(16.dp))
            }
        }
        Text("Parent Object", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                StudioFilterChip("None (Root)", selectedNode.parentId == null, { onSetParent(selectedNode.id, null) })
            }
            items(scene.nodes.filter { it.id != selectedNode.id }) { cand ->
                StudioFilterChip(cand.name, selectedNode.parentId == cand.id, { onSetParent(selectedNode.id, cand.id) }, accentColor = StudioCyan)
            }
        }
    }
}

@Composable
private fun TransformInspectorContent(
    node: SceneNode?,
    allNodes: List<SceneNode> = emptyList(),
    evaluatedTransform: Transform3D?,
    onBeginTransformUndo: () -> Unit,
    onUpdateTransform: (Transform3D) -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onUpdateLandscape: (LandscapeConfig) -> Unit = {},
    onPaintTerrainBiomes: (Float, Float, Float) -> Unit = { _, _, _ -> },
    onImportHeightmap: () -> Unit = {},
    onCarveTerrainPath: (width: Float, depth: Float, valleySmooth: Float, seed: Int) -> Unit = { _, _, _, _ -> },
    onScatterOnTerrain: (
        sourceNodeId: String,
        count: Int,
        minHeight: Float,
        maxHeight: Float,
        maxSlopeDeg: Float,
        alignToNormal: Boolean
    ) -> Unit = { _, _, _, _, _, _ -> },
    onSnapToTerrain: () -> Unit = {},
    onSetCullDistance: (Float) -> Unit = {},
    onUpdateCloudCluster: (CloudClusterConfig) -> Unit = {},
    onUpdateLightBeam: (LightBeamData) -> Unit = {},
    onUpdateAmbientParticles: (AmbientParticleData) -> Unit = {},
    onUpdateProceduralMotion: (ProceduralMotionConfig) -> Unit = {},
    onUpdateWater: (waveSpeed: Float, waveHeight: Float) -> Unit = { _, _ -> },
    proportionalConfig: com.example.engine.model.ProportionalEditConfig = com.example.engine.model.ProportionalEditConfig(),
    precisionOrientation: com.example.engine.model.TransformOrientation = com.example.engine.model.TransformOrientation.GLOBAL,
    precisionRotateAxis: com.example.engine.model.TransformAxis = com.example.engine.model.TransformAxis.Y,
    onUpdateProportional: ((com.example.engine.model.ProportionalEditConfig) -> com.example.engine.model.ProportionalEditConfig) -> Unit = {},
    onSetPrecisionOrientation: (com.example.engine.model.TransformOrientation) -> Unit = {},
    onSetPrecisionRotateAxis: (com.example.engine.model.TransformAxis) -> Unit = {},
    onApplyPrecisionTransform: (Vec3, com.example.engine.model.TransformAxis, Float, com.example.engine.model.TransformOrientation) -> Unit = { _, _, _, _ -> }
) {
    if (node == null) {
        Text("Tap any 3D object in the viewport to edit its X, Y, Z transform.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        return
    }
    val tr = evaluatedTransform ?: node.transform
    var sliderUndoStarted by remember(node.id) { mutableStateOf(false) }
    fun applySliderChange(next: Transform3D) {
        if (!sliderUndoStarted) {
            onBeginTransformUndo()
            sliderUndoStarted = true
        }
        onUpdateTransform(next)
    }
    val finishSliderGesture: () -> Unit = { sliderUndoStarted = false }

    Text("Position (Meters)", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
    AxisSliderRow("X", tr.position.x, -8f..8f, { applySliderChange(tr.copy(position = tr.position.copy(x = it))) }, defaultValue = 0f, onValueChangeFinished = finishSliderGesture)
    AxisSliderRow("Y", tr.position.y, -4f..8f, { applySliderChange(tr.copy(position = tr.position.copy(y = it))) }, defaultValue = 0f, onValueChangeFinished = finishSliderGesture)
    AxisSliderRow("Z", tr.position.z, -8f..8f, { applySliderChange(tr.copy(position = tr.position.copy(z = it))) }, defaultValue = 0f, onValueChangeFinished = finishSliderGesture)

    Text("Rotation (Degrees)", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
    AxisSliderRow("X", tr.rotation.x, -180f..180f, { applySliderChange(tr.copy(rotation = tr.rotation.copy(x = it))) }, unit = "°", defaultValue = 0f, onValueChangeFinished = finishSliderGesture)
    AxisSliderRow("Y", tr.rotation.y, -180f..180f, { applySliderChange(tr.copy(rotation = tr.rotation.copy(y = it))) }, unit = "°", defaultValue = 0f, onValueChangeFinished = finishSliderGesture)
    AxisSliderRow("Z", tr.rotation.z, -180f..180f, { applySliderChange(tr.copy(rotation = tr.rotation.copy(z = it))) }, unit = "°", defaultValue = 0f, onValueChangeFinished = finishSliderGesture)

    Text("Scale", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
    val avgScale = ((tr.scale.x + tr.scale.y + tr.scale.z) / 3f).coerceIn(0.05f, 25f)
    AxisSliderRow(
        "All",
        avgScale,
        0.05f..25f,
        { nextUniform ->
            val ratio = (nextUniform / avgScale.coerceAtLeast(0.01f)).coerceIn(0.02f, 50f)
            applySliderChange(
                tr.copy(
                    scale = Vec3(
                        (tr.scale.x * ratio).coerceIn(0.01f, 100f),
                        (tr.scale.y * ratio).coerceAtLeast(0.01f).coerceIn(0.01f, 100f),
                        (tr.scale.z * ratio).coerceIn(0.01f, 100f)
                    )
                )
            )
        },
        axisColor = ElectricIndigo,
        defaultValue = 1f,
        onValueChangeFinished = finishSliderGesture
    )
    AxisSliderRow("X", tr.scale.x, 0.05f..25f, { applySliderChange(tr.copy(scale = tr.scale.copy(x = it))) }, defaultValue = 1f, onValueChangeFinished = finishSliderGesture)
    AxisSliderRow("Y", tr.scale.y, 0.05f..25f, { applySliderChange(tr.copy(scale = tr.scale.copy(y = it))) }, defaultValue = 1f, onValueChangeFinished = finishSliderGesture)
    AxisSliderRow("Z", tr.scale.z, 0.05f..25f, { applySliderChange(tr.copy(scale = tr.scale.copy(z = it))) }, defaultValue = 1f, onValueChangeFinished = finishSliderGesture)

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = {
                onBeginTransformUndo()
                onUpdateTransform(Transform3D())
            },
            modifier = Modifier.weight(1f),
            border = BorderStroke(1.dp, HairlineBorder)
        ) { Text("Reset", color = StudioCyan) }
        OutlinedButton(onClick = onDuplicate, border = BorderStroke(1.dp, HairlineBorder)) {
            Icon(Icons.Rounded.ContentCopy, "Duplicate", tint = TextPrimary, modifier = Modifier.size(16.dp))
        }
        OutlinedButton(onClick = onDelete, border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f))) {
            Icon(Icons.Rounded.DeleteOutline, "Delete", tint = DangerRed, modifier = Modifier.size(16.dp))
        }
    }

    // Terrain Placement & Smart Draw-Distance Culling (60 FPS Guard)
    StudioControlCard(
        title = "Placement & Draw Distance",
        accentColor = StudioSliderAccents.TransformCamera,
        modifier = Modifier.testTag("transform_placement_cull_card")
    ) {
        if (node.landscapeConfig == null) {
            OutlinedButton(
                onClick = onSnapToTerrain,
                border = BorderStroke(1.dp, StudioSliderAccents.WorldLandscape),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(38.dp)
                    .testTag("transform_snap_to_terrain_button")
            ) {
                Text("Snap to Terrain Surface", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
        }
        StudioProSlider(
            label = "Cull Dist",
            value = node.cullDistance,
            valueRange = 0f..120f,
            onValueChange = onSetCullDistance,
            defaultValue = 0f,
            valueText = if (node.cullDistance <= 0.5f) "Always On" else "${node.cullDistance.toInt()}m",
            accentColor = StudioSliderAccents.TransformCamera,
            modifier = Modifier.testTag("transform_cull_distance_slider")
        )
    }

    Spacer(Modifier.height(4.dp))
    Phase2NodeInspectorCards(
        node = node,
        allNodes = allNodes,
        onBeginUndo = onBeginTransformUndo,
        onUpdateLandscape = onUpdateLandscape,
        onPaintTerrainBiomes = onPaintTerrainBiomes,
        onImportHeightmap = onImportHeightmap,
        onCarveTerrainPath = onCarveTerrainPath,
        onScatterOnTerrain = onScatterOnTerrain,
        onUpdateCloudCluster = onUpdateCloudCluster,
        onUpdateLightBeam = onUpdateLightBeam,
        onUpdateAmbientParticles = onUpdateAmbientParticles,
        onUpdateProceduralMotion = onUpdateProceduralMotion
    )
    if (node.isWaterSurface) {
        Phase4BWaterControlsCard(
            node = node,
            onUpdateWater = onUpdateWater
        )
    }
    PhaseD2ProportionalAndPrecisionCard(
        node = node,
        proportionalConfig = proportionalConfig,
        orientation = precisionOrientation,
        rotateAxis = precisionRotateAxis,
        onUpdateProportional = onUpdateProportional,
        onSetOrientation = onSetPrecisionOrientation,
        onSetRotateAxis = onSetPrecisionRotateAxis,
        onApplyPrecisionTransform = onApplyPrecisionTransform
    )
}

@Composable
private fun ModelingInspectorContent(
    node: SceneNode?,
    allNodes: List<SceneNode>,
    editorMode: EditorMode,
    editSubMode: EditSubMode,
    selectedElementIndex: Int,
    onAddPrimitive: (PrimitiveKind) -> Unit,
    onSetEditorMode: (EditorMode) -> Unit,
    onSetEditSubMode: (EditSubMode) -> Unit,
    onCycleEditElement: (Int) -> Unit,
    onEditSubDelta: (Vec3) -> Unit,
    onExtrudeFace: () -> Unit,
    onInsetFace: () -> Unit,
    onBevelMesh: () -> Unit,
    onSubdivideMesh: () -> Unit,
    onSetPivot: (PivotMode) -> Unit = {},
    onDuplicateLinked: () -> Unit = {},
    onMatchRealHeight: (Float) -> Unit = {},
    onScatterFoliageOnMesh: (sourceNodeId: String, count: Int, mode: SurfaceScatterMode) -> Unit = { _, _, _ -> },
    onAddHangingVines: (count: Int) -> Unit = {},
    onUpdateWater: (waveSpeed: Float, waveHeight: Float) -> Unit = { _, _ -> },
    onApplySculptStroke: (brush: SculptBrush, radius: Float, strength: Float, mirrorX: Boolean) -> Unit = { _, _, _, _ -> },
    onAutoFitNode: (category: AutoFitCategory, avoidOverlap: Boolean) -> Unit = { _, _ -> },
    lastUvStats: com.example.engine.model.UvPackStats? = null,
    bakeInProgress: Boolean = false,
    lastBakeSummary: String? = null,
    onAutoUvPack: (Int, Int, Int) -> Unit = { _, _, _ -> },
    onApplyMeshEditOp: (com.example.engine.model.MeshEditOpKind, Float) -> Unit = { _, _ -> },
    onBakeHighToLow: (String, String, Int, Boolean, Boolean, Boolean) -> Unit = { _, _, _, _, _, _ -> },
    phaseEActions: PhaseEModelingActions = PhaseEModelingActions(),
    stagePbrKitActions: StagePbrKitActions? = null
) {
    Text("Add 3D Primitive", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
    val prims = PrimitiveKind.entries.filter { it != PrimitiveKind.CUSTOM }
    prims.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            row.forEach { kind ->
                Surface(
                    onClick = { onAddPrimitive(kind) },
                    shape = RoundedCornerShape(8.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(kind.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    HorizontalDivider(color = HairlineBorder)
    Text("Mesh Topology Editing", style = MaterialTheme.typography.titleSmall, color = StudioCyan)

    if (node?.mesh == null) {
        Text("Select a 3D mesh object to enter Edit Mode and modify vertices, edges, and faces.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        return
    }

    if (editorMode != EditorMode.EDIT) {
        Button(
            onClick = { onSetEditorMode(EditorMode.EDIT) },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) { Text("Enter Edit Mode (${node.mesh.vertexCount}v / ${node.mesh.triangleCount}f)") }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            EditSubMode.entries.forEach { sub ->
                StudioFilterChip(sub.label, editSubMode == sub, { onSetEditSubMode(sub) }, modifier = Modifier.weight(1f), accentColor = StudioCyan)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(onClick = { onCycleEditElement(-1) }, border = BorderStroke(1.dp, HairlineBorder)) { Text("Prev", color = TextPrimary) }
            Text("${editSubMode.label} #$selectedElementIndex", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = KeyframeAmber)
            OutlinedButton(onClick = { onCycleEditElement(1) }, border = BorderStroke(1.dp, HairlineBorder)) { Text("Next", color = TextPrimary) }
        }
        Text("Move Selected ${editSubMode.label}", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = { onEditSubDelta(Vec3(0.12f, 0f, 0f)) }, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, HairlineBorder)) { Text("+X", color = TextPrimary) }
            OutlinedButton(onClick = { onEditSubDelta(Vec3(0f, 0.12f, 0f)) }, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, HairlineBorder)) { Text("+Y", color = TextPrimary) }
            OutlinedButton(onClick = { onEditSubDelta(Vec3(0f, 0f, 0.12f)) }, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, HairlineBorder)) { Text("+Z", color = TextPrimary) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onExtrudeFace, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)) { Text("Extrude") }
            Button(onClick = onInsetFace, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)) { Text("Inset") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(onClick = onBevelMesh, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, StudioCyan)) { Text("Bevel", color = StudioCyan) }
            OutlinedButton(onClick = onSubdivideMesh, modifier = Modifier.weight(1f), border = BorderStroke(1.dp, StudioCyan)) { Text("Subdivide", color = StudioCyan) }
        }
    }

    HorizontalDivider(color = HairlineBorder)
    Text("Origin / Pivot & Instancing", style = MaterialTheme.typography.titleSmall, color = KeyframeAmber)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { onSetPivot(PivotMode.CENTER) },
            modifier = Modifier.weight(1f).testTag("model_pivot_center_button"),
            border = BorderStroke(1.dp, StudioCyan)
        ) { Text("Pivot Center", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
        OutlinedButton(
            onClick = { onSetPivot(PivotMode.BOTTOM) },
            modifier = Modifier.weight(1f).testTag("model_pivot_bottom_button"),
            border = BorderStroke(1.dp, StudioCyan)
        ) { Text("Pivot Bottom", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
    }
    OutlinedButton(
        onClick = onDuplicateLinked,
        modifier = Modifier.fillMaxWidth().testTag("model_duplicate_linked_button"),
        border = BorderStroke(1.dp, ElectricIndigo)
    ) {
        Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text("Duplicate Linked Instance (Shared Mesh)", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
    }

    HorizontalDivider(color = HairlineBorder)
    Phase6SmartAutoFitCard(
        node = node,
        onAutoFitNode = onAutoFitNode
    )
    Phase4BRealWorldScaleCard(
        node = node,
        onMatchRealHeight = onMatchRealHeight
    )
    Phase4BSurfaceFoliageCard(
        node = node,
        allNodes = allNodes,
        onScatterOnMesh = onScatterFoliageOnMesh,
        onAddHangingVines = onAddHangingVines
    )
    if (node.isWaterSurface) {
        Phase4BWaterControlsCard(
            node = node,
            onUpdateWater = onUpdateWater
        )
    }
    Phase4DSymmetrySculptCard(
        node = node,
        onApplySculptStroke = onApplySculptStroke
    )
    PhaseD2AutoUvAndMeshEditCard(
        node = node,
        allNodes = allNodes,
        lastUvStats = lastUvStats,
        bakeInProgress = bakeInProgress,
        lastBakeSummary = lastBakeSummary,
        onAutoUvPack = onAutoUvPack,
        onApplyMeshEditOp = onApplyMeshEditOp,
        onBakeHighToLow = onBakeHighToLow,
        stagePbrKitActions = stagePbrKitActions
    )
    PhaseEProModifiersCard(
        node = node,
        allNodes = allNodes,
        onSubdivideSmooth = phaseEActions.onSubdivideSmooth,
        onSolidify = phaseEActions.onSolidify,
        onMirrorWeld = phaseEActions.onMirrorWeld,
        onSkinFromBones = phaseEActions.onSkinFromBones,
        onShrinkwrap = phaseEActions.onShrinkwrap,
        onAddCurveTube = phaseEActions.onAddCurveTube,
        onBooleanRemesh = phaseEActions.onBooleanRemesh,
        onDeformAndClean = phaseEActions.onDeformAndClean
    )
}

@Composable
private fun MaterialInspectorContent(
    node: SceneNode?,
    onUpdateMaterial: (MaterialData) -> Unit,
    onApplySkinPreset: (SkinPreset) -> Unit,
    onPickPbrTexture: (PbrChannelSlot) -> Unit,
    onClearPbrTexture: (PbrChannelSlot) -> Unit,
    onOpenMaterialLibrary: () -> Unit,
    onSetCastShadow: (Boolean) -> Unit = {},
    onSetWetness: (Float) -> Unit = {},
    onSetLightMask: (Int) -> Unit = {},
    onUpdateToonShader: (enabled: Boolean, steps: Int, outlineWidth: Float, rimStrength: Float, smoothFaceNormals: Boolean, recordUndo: Boolean) -> Unit = { _, _, _, _, _, _ -> },
    texturePaintConfig: com.example.engine.model.TexturePaintConfig = com.example.engine.model.TexturePaintConfig(),
    onToggleTexturePaint: (Boolean) -> Unit = {},
    onUpdateTexturePaintConfig: ((com.example.engine.model.TexturePaintConfig) -> com.example.engine.model.TexturePaintConfig) -> Unit = {},
    onUndoTexturePaintStroke: () -> Unit = {},
    onClearTexturePaintMask: () -> Unit = {},
    stagePbrKitActions: StagePbrKitActions? = null
) {
    Button(
        onClick = onOpenMaterialLibrary,
        modifier = Modifier.fillMaxWidth().height(40.dp).testTag("inspector_open_material_library_button"),
        colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
    ) {
        Icon(Icons.Rounded.Palette, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Studio Material Vault (64+ PBR)", style = MaterialTheme.typography.labelMedium)
    }

    if (node == null) {
        Text("Select a 3D mesh or character to edit its Skin shader, PBR material, and texture maps.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        return
    }
    val mat = node.material

    // Shader Style Selector
    Text("Shader Model", style = MaterialTheme.typography.titleSmall, color = StudioCyan)
    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
        listOf("PBR", "SKIN_SSS", "TOON", "EMISSIVE").forEach { style ->
            StudioFilterChip(
                label = if (style == "SKIN_SSS") "Skin" else style,
                selected = mat.shaderStyle.equals(style, ignoreCase = true),
                onClick = {
                    val updated = when (style) {
                        "SKIN_SSS" -> mat.copy(shaderStyle = style, subsurface = mat.subsurface.coerceAtLeast(0.45f))
                        "EMISSIVE" -> mat.copy(
                            shaderStyle = style,
                            emissionStrength = mat.emissionStrength.coerceAtLeast(0.85f),
                            emissionColor = if (mat.emissionColor == 0xFF000000L) mat.baseColor else mat.emissionColor
                        )
                        else -> mat.copy(shaderStyle = style)
                    }
                    onUpdateMaterial(updated)
                },
                accentColor = if (style == "TOON") KeyframeAmber else StudioCyan,
                modifier = Modifier.weight(1f).height(28.dp)
            )
        }
    }

    // Phase 4D: Anime / Toon Cel Shader Pro Card
    Phase4DToonShaderCard(
        material = mat,
        onUpdateToonShader = onUpdateToonShader
    )

    // Phase 6: 64+ Offline Studio Material Vault & 13 Quick Triplanar PBR Textures
    Phase6ProceduralPbrCard(
        material = mat,
        onUpdateMaterial = onUpdateMaterial,
        onOpenMaterialVault = onOpenMaterialLibrary
    )
    Phase6AdvancedSkinCoatCard(
        material = mat,
        onUpdateMaterial = onUpdateMaterial
    )

    // Pro Skin & Surface Shaders
    Text("Procedural Surface Presets (GPU)", style = MaterialTheme.typography.titleSmall, color = StudioCyan)
    SkinPreset.entries.chunked(2).forEach { pair ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            pair.forEach { preset ->
                val active = (mat.skinPreset == null && preset == SkinPreset.NONE) || mat.skinPreset == preset.name
                StudioFilterChip(
                    label = preset.label,
                    selected = active,
                    onClick = { onApplySkinPreset(preset) },
                    accentColor = StudioCyan,
                    modifier = Modifier.weight(1f).height(30.dp)
                )
            }
        }
    }

    HorizontalDivider(color = HairlineBorder)
    Text("Base Color & PBR Shading", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
    ColorSwatchGrid(selectedHex = mat.baseColor, onSelect = { onUpdateMaterial(mat.copy(baseColor = it)) })

    AxisSliderRow("SS", mat.subsurface, 0f..1f, { onUpdateMaterial(mat.copy(subsurface = it)) }, axisColor = KeyframeAmber, defaultValue = 0f)
    AxisSliderRow("Rg", mat.roughness, 0.04f..1f, { onUpdateMaterial(mat.copy(roughness = it)) }, defaultValue = 0.45f)
    AxisSliderRow("Mt", mat.metallic, 0f..1f, { onUpdateMaterial(mat.copy(metallic = it)) }, defaultValue = 0f)
    AxisSliderRow("Op", mat.opacity, 0.0f..1f, { onUpdateMaterial(mat.copy(opacity = it)) }, defaultValue = 1f)
    AxisSliderRow("Nm", mat.normalStrength, 0f..2.5f, { onUpdateMaterial(mat.copy(normalStrength = it)) }, axisColor = ElectricIndigo, defaultValue = 1f)
    AxisSliderRow("Em", mat.emissionStrength, 0f..3.0f, {
        val emCol = if (mat.emissionColor == 0xFF000000L && it > 0.01f) mat.baseColor else mat.emissionColor
        onUpdateMaterial(mat.copy(emissionStrength = it, emissionColor = emCol))
    }, defaultValue = 0f)
    AxisSliderRow("Wt", mat.wetness, 0f..1f, { onSetWetness(it) }, axisColor = StudioCyan, defaultValue = 0f)
    AxisSliderRow("UV", mat.uvScale, 0.25f..6f, { onUpdateMaterial(mat.copy(uvScale = it)) }, defaultValue = 1f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("Cast Ground Shadow", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
        Switch(
            checked = node.castShadow,
            onCheckedChange = onSetCastShadow,
            modifier = Modifier.testTag("material_cast_shadow_switch")
        )
    }

    Text("Light Layer Mask", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        listOf(
            "All" to LightMasks.ALL,
            "Scene" to LightMasks.SCENE,
            "Sky/Backdrop" to LightMasks.SKY_BACKDROP
        ).forEach { (label, maskVal) ->
            StudioFilterChip(
                label = label,
                selected = (node.lightMask and LightMasks.ALL) == maskVal,
                onClick = { onSetLightMask(maskVal) },
                accentColor = ElectricIndigo,
                modifier = Modifier.weight(1f).testTag("material_light_mask_$maskVal")
            )
        }
    }

    HorizontalDivider(color = HairlineBorder)
    Text("PBR Texture Maps (Albedo / Metal / Rough / Normal)", style = MaterialTheme.typography.titleSmall, color = StudioCyan)

    PbrChannelSlot.entries.forEach { slot ->
        val activePath = when (slot) {
            PbrChannelSlot.ALBEDO -> mat.texturePath
            PbrChannelSlot.METALLIC -> mat.metallicMapPath
            PbrChannelSlot.ROUGHNESS -> mat.roughnessMapPath
            PbrChannelSlot.NORMAL -> mat.normalMapPath
            PbrChannelSlot.REFLECTION -> mat.reflectionMapPath
        }
        val hasProcedural = (slot == PbrChannelSlot.ALBEDO || slot == PbrChannelSlot.NORMAL) && mat.skinPreset != null
        val statusText = when {
            activePath != null -> activePath.substringAfterLast('/')
            hasProcedural -> "Procedural (${mat.skinPreset})"
            else -> "None"
        }

        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, if (activePath != null) StudioCyan.copy(alpha = 0.55f) else HairlineBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(slot.label, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    Text(
                        statusText,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (activePath != null) StudioCyan else TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { onPickPbrTexture(slot) },
                    border = BorderStroke(1.dp, ElectricIndigo),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp).testTag("pbr_pick_${slot.name.lowercase()}")
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Load", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
                if (activePath != null || (slot == PbrChannelSlot.ALBEDO && mat.skinPreset != null)) {
                    IconButton(
                        onClick = { onClearPbrTexture(slot) },
                        modifier = Modifier.size(28.dp).testTag("pbr_clear_${slot.name.lowercase()}")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear ${slot.label} map", tint = DangerRed, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
    PhaseD2TexturePaintCard(
        node = node,
        config = texturePaintConfig,
        onTogglePaint = onToggleTexturePaint,
        onUpdateConfig = onUpdateTexturePaintConfig,
        onUndoStroke = onUndoTexturePaintStroke,
        onClearMask = onClearTexturePaintMask
    )
    if (stagePbrKitActions != null) {
        AutoPbrFlipbookCutoutCard(
            material = node.material,
            onUpdateMaterial = onUpdateMaterial,
            actions = stagePbrKitActions
        )
    }
}

@Composable
private fun LightCameraInspectorContent(
    node: SceneNode?,
    scene: SceneDocument,
    onAddLight: (LightType) -> Unit,
    onUpdateLight: (LightData) -> Unit,
    onSetLightMask: (Int) -> Unit = {},
    onAddCamera: () -> Unit,
    onUpdateCamera: (CameraData) -> Unit,
    onUpdateCameraCinematic: (
        nodeId: String,
        lookAtTargetNodeId: String?,
        clearLookAtTarget: Boolean,
        lookAtHeightOffset: Float?,
        followTargetOffset: Boolean?,
        shakePreset: CameraShakePreset?,
        shakeIntensity: Float?,
        dutchRollDeg: Float?
    ) -> Unit,
    onAddCameraCutAtCurrentFrame: (cameraNodeId: String, blendFrames: Int) -> Unit,
    onRemoveCameraCut: (cutId: String) -> Unit,
    onAddCinematicCamera: () -> Unit
) {
    Text("Add Lights & Cameras", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        LightType.entries.forEach { lt ->
            Surface(
                onClick = { onAddLight(lt) },
                shape = RoundedCornerShape(8.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.weight(1f).height(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("+ ${lt.label}", style = MaterialTheme.typography.labelSmall, color = KeyframeAmber)
                }
            }
        }
    }
    OutlinedButton(
        onClick = onAddCamera,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        border = BorderStroke(1.dp, StudioCyan)
    ) {
        Icon(Icons.Rounded.Videocam, null, tint = StudioCyan, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Add Scene Camera", color = TextPrimary)
    }

    HorizontalDivider(color = HairlineBorder)
    if (node?.light != null) {
        val l = node.light
        Text("Light Settings (${l.lightType.label})", style = MaterialTheme.typography.titleSmall, color = KeyframeAmber)
        if (l.lightType == LightType.DIRECTIONAL || l.lightType == LightType.SPOT) {
            Text(
                "Tip: Rotate this light in the Transform tab to aim its beam and shadow angle.",
                style = MaterialTheme.typography.labelSmall,
                color = StudioCyan
            )
        }
        ColorSwatchGrid(selectedHex = l.color, onSelect = { onUpdateLight(l.copy(color = it)) })
        AxisSliderRow("In", l.intensity, 0.1f..5.0f, { onUpdateLight(l.copy(intensity = it)) }, defaultValue = 1.4f)
        AxisSliderRow("Rn", l.range, 2f..36f, { onUpdateLight(l.copy(range = it)) }, defaultValue = 16f)
        if (l.lightType == LightType.SPOT) {
            AxisSliderRow(
                "Ic",
                l.spotInnerDeg,
                5f..70f,
                { inner -> onUpdateLight(l.copy(spotInnerDeg = inner, spotOuterDeg = l.spotOuterDeg.coerceAtLeast(inner + 3f))) },
                axisColor = ElectricIndigo,
                unit = "°",
                defaultValue = 22f
            )
            AxisSliderRow(
                "Oc",
                l.spotOuterDeg,
                10f..85f,
                { outer -> onUpdateLight(l.copy(spotOuterDeg = outer, spotInnerDeg = l.spotInnerDeg.coerceAtMost(outer - 3f))) },
                axisColor = KeyframeAmber,
                unit = "°",
                defaultValue = 38f
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Cast Shadows", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(checked = l.castShadows, onCheckedChange = { onUpdateLight(l.copy(castShadows = it)) })
        }
        Text("Light Layer Mask", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                "All" to LightMasks.ALL,
                "Scene" to LightMasks.SCENE,
                "Sky/Backdrop" to LightMasks.SKY_BACKDROP
            ).forEach { (label, maskVal) ->
                StudioFilterChip(
                    label = label,
                    selected = (l.lightMask and LightMasks.ALL) == maskVal,
                    onClick = {
                        onUpdateLight(l.copy(lightMask = maskVal))
                        onSetLightMask(maskVal)
                    },
                    accentColor = KeyframeAmber,
                    modifier = Modifier.weight(1f).testTag("light_mask_$maskVal")
                )
            }
        }
    } else if (node?.camera != null) {
        val c = node.camera
        Text("Camera Settings", style = MaterialTheme.typography.titleSmall, color = ElectricIndigo)
        Text(
            "Camera view follows this object's Transform Position and Rotation.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
        AxisSliderRow("FV", c.fov, 20f..95f, { onUpdateCamera(c.copy(fov = it)) }, unit = "°", defaultValue = 45f)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Text("Active Render Camera", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(checked = c.isActive, onCheckedChange = { onUpdateCamera(c.copy(isActive = it)) })
        }

        HorizontalDivider(color = HairlineBorder)

        // --- Cinematic Camera Director Controls ---
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Rounded.Movie, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(18.dp))
            Text("Cinematic Camera", style = MaterialTheme.typography.titleSmall, color = StudioCyan)
        }

        val trackableTargets = remember(scene.nodes, node.id) {
            scene.nodes.filter {
                it.id != node.id &&
                    (it.nodeType == NodeType.CHARACTER || it.nodeType == NodeType.MESH) &&
                    it.categoryTag != Environment3DFactory.ENV_NODE_TAG
            }
        }
        val chipColors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = ElectricIndigo,
            selectedLabelColor = TextPrimary,
            containerColor = SurfaceCard,
            labelColor = TextSecondary
        )

        // Look-At Target chips
        Text("Look-At Target", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilterChip(
                selected = c.lookAtTargetNodeId == null,
                onClick = {
                    onUpdateCameraCinematic(node.id, null, true, null, null, null, null, null)
                },
                label = { Text("None", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = chipColors,
                modifier = Modifier.heightIn(min = 48.dp).testTag("cam_lookat_none")
            )
            trackableTargets.forEach { target ->
                FilterChip(
                    selected = c.lookAtTargetNodeId == target.id,
                    onClick = {
                        onUpdateCameraCinematic(node.id, target.id, false, null, null, null, null, null)
                    },
                    label = { Text(target.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = chipColors,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("cam_lookat_${target.id}")
                )
            }
        }

        if (c.lookAtTargetNodeId != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            ) {
                Text("Follow Character Motion", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Switch(
                    checked = c.followTargetOffset,
                    onCheckedChange = {
                        onUpdateCameraCinematic(node.id, null, false, null, it, null, null, null)
                    },
                    modifier = Modifier.testTag("cam_follow_switch")
                )
            }
            com.example.ui.components.StudioProSlider(
                label = "Aim Height",
                value = c.lookAtHeightOffset.coerceIn(0f, 2.5f),
                valueRange = 0f..2.5f,
                onValueChange = {
                    onUpdateCameraCinematic(node.id, null, false, it, null, null, null, null)
                },
                accentColor = com.example.ui.components.StudioSliderAccents.TransformCamera,
                unit = "m",
                defaultValue = 1.2f,
                modifier = Modifier.testTag("cam_aim_height_slider")
            )
        }

        // Camera Shake presets + intensity
        Text("Camera Shake", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CameraShakePreset.entries.forEach { preset ->
                FilterChip(
                    selected = c.shakePreset == preset,
                    onClick = {
                        onUpdateCameraCinematic(node.id, null, false, null, null, preset, null, null)
                    },
                    label = { Text(preset.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = chipColors,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("cam_shake_${preset.name.lowercase()}")
                )
            }
        }
        if (c.shakePreset != CameraShakePreset.NONE) {
            com.example.ui.components.StudioProSlider(
                label = "Shake",
                value = c.shakeIntensity.coerceIn(0f, 1f),
                valueRange = 0f..1f,
                onValueChange = {
                    onUpdateCameraCinematic(node.id, null, false, null, null, null, it, null)
                },
                accentColor = com.example.ui.components.StudioSliderAccents.LightingRig,
                valueText = "${(c.shakeIntensity * 100).toInt()}%",
                defaultValue = 0.35f,
                modifier = Modifier.testTag("cam_shake_intensity_slider")
            )
        }

        // Dutch Roll slider (-35° to +35° — center-origin bipolar fill)
        com.example.ui.components.StudioProSlider(
            label = "Dutch Roll",
            value = c.dutchRollDeg.coerceIn(-35f, 35f),
            valueRange = -35f..35f,
            onValueChange = {
                onUpdateCameraCinematic(node.id, null, false, null, null, null, null, it)
            },
            accentColor = com.example.ui.components.StudioSliderAccents.TransformCamera,
            valueText = String.format(java.util.Locale.US, "%+.0f°", c.dutchRollDeg),
            defaultValue = 0f,
            modifier = Modifier.testTag("cam_dutch_roll_slider")
        )

        HorizontalDivider(color = HairlineBorder)

        // Multi-Cam Director Cuts
        var smoothBlendCut by remember { mutableStateOf(false) }
        Text("Multi-Cam Director Cuts", style = MaterialTheme.typography.titleSmall, color = KeyframeAmber)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Text("Smooth Blend (15f)", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            Switch(
                checked = smoothBlendCut,
                onCheckedChange = { smoothBlendCut = it },
                modifier = Modifier.testTag("cam_cut_blend_switch")
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = { onAddCameraCutAtCurrentFrame(node.id, if (smoothBlendCut) 15 else 0) },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cam_add_cut_button")
            ) {
                Text("+ Cut Here", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
            }
            OutlinedButton(
                onClick = onAddCinematicCamera,
                border = BorderStroke(1.dp, StudioCyan),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("cam_add_second_button")
            ) {
                Text("+ Add 2nd Cam", maxLines = 1, overflow = TextOverflow.Ellipsis, color = TextPrimary, style = MaterialTheme.typography.labelMedium)
            }
        }

        val sortedCuts = remember(scene.timeline.cameraCuts) {
            scene.timeline.cameraCuts.sortedBy { it.frame }
        }
        if (sortedCuts.isEmpty()) {
            Text(
                "No director cuts yet. Move playhead and tap \"+ Cut Here\" to switch cameras automatically.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        } else {
            val camNameById = remember(scene.nodes) {
                scene.nodes.filter { it.nodeType == NodeType.CAMERA }.associate { it.id to it.name }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                sortedCuts.forEach { cut ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 10.dp, end = 4.dp)
                        ) {
                            Text(
                                text = "F${cut.frame}",
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = MonoFontFamily,
                                color = KeyframeAmber
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = camNameById[cut.cameraNodeId] ?: cut.label.ifBlank { "Camera" },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (cut.blendFrames > 0) {
                                    Text(
                                        text = "Smooth blend ${cut.blendFrames}f",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioCyan
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onRemoveCameraCut(cut.id) },
                                modifier = Modifier.size(48.dp).testTag("cam_delete_cut_${cut.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete camera cut",
                                    tint = DangerRed
                                )
                            }
                        }
                    }
                }
            }
        }
    } else {
        Text("Select a Light or Camera in the viewport or Outliner to customize it.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
    }
}

@Composable
private fun RiggingInspectorContent(
    node: SceneNode?,
    allNodes: List<SceneNode>,
    selectedBoneId: String?,
    ikEnabled: Boolean,
    selectedIkLimb: IkLimb?,
    ikPoleAngle: Float,
    footPinEnabled: Boolean,
    onAttachHumanoidRig: () -> Unit,
    onSelectBone: (String) -> Unit,
    onAddChildBone: (String) -> Unit,
    onRenameBone: (String) -> Unit,
    onDeleteBone: () -> Unit,
    onUpdateBonePose: (Vec3, Float?) -> Unit,
    onResetPose: () -> Unit,
    onAutoBindWeights: () -> Unit,
    onToggleIkMode: () -> Unit,
    onSelectIkLimb: (IkLimb) -> Unit,
    onNudgeIkTarget: (Vec3) -> Unit,
    onSetIkPoleAngle: (Float) -> Unit,
    onToggleFootPin: () -> Unit,
    onKeyIkLimb: () -> Unit,
    onMirrorPose: () -> Unit,
    onOpenPoseLibrary: () -> Unit,
    onFitAutoRig: (AutoRigTemplate) -> Unit,
    onBindSkinGvb: () -> Unit,
    onToggleDualQuaternion: (Boolean) -> Unit,
    onAttachToBone: (targetCharNodeId: String, boneName: String, offsetPos: Vec3, offsetRot: Vec3, recordUndo: Boolean) -> Unit,
    onDetachFromBone: () -> Unit,
    onApplyBoneWave: (bonePrefix: String, axis: String, amplitudeDeg: Float, speed: Float, phaseLag: Float) -> Unit,
    onApplyWingFlap: (amplitudeDeg: Float, speed: Float) -> Unit,
    onApplyQuadrupedWalk: (speed: Float, strideDeg: Float, bodyWeight: Float) -> Unit,
    onSetLocomotionStyle: (style: LocomotionStyle, speed: Float, blendFrames: Int, enabled: Boolean, recordUndo: Boolean) -> Unit,
    onWalkToTarget: (targetX: Float, targetZ: Float, style: LocomotionStyle, durationFrames: Int) -> Unit,
    onInteractWithObject: (propNodeId: String?, action: InteractionAction) -> Unit,
    onChoreographDuel: (opponentNodeId: String, style: DuelStyle, slowmoImpact: Boolean) -> Unit,
    onChoreographCrowdSurround: (attackerIds: List<String>, radius: Float) -> Unit,
    onCreateHairStrand: (style: HairPreset, count: Int, length: Float, taper: Float, colorHex: Long) -> Unit = { _, _, _, _, _ -> },
    onFitAndTransferOutfit: (bodyNodeId: String, offset: Float, thickness: Float) -> Unit = { _, _, _ -> },
    onAddSpringBone: (boneName: String, stiffness: Float, damping: Float, gravity: Float) -> Unit = { _, _, _, _ -> },
    onRemoveSpringBone: (boneName: String) -> Unit = {},
    onSetFacialExpression: (preset: FacialExpressionPreset, weight: Float, autoBlink: Boolean, recordUndo: Boolean) -> Unit = { _, _, _, _ -> },
    onSolveIkTarget: (chain: IkChainKind, targetWorld: Vec3) -> Unit = { _, _ -> },
    onLiveSolveIkTarget: (chain: IkChainKind, targetWorld: Vec3) -> Unit = onSolveIkTarget,
    onPinLimb: (chain: IkChainKind, pinWorld: Vec3) -> Unit = { _, _ -> },
    onClearLimbPin: (chain: IkChainKind) -> Unit = {},
    onGenerateInbetween: (style: InbetweenStyle, arcHeight: Float) -> Unit = { _, _ -> },
    onVerifyRig: () -> Unit = {},
    onApplyModularPreset: (ModularRigPreset) -> Unit = {},
    onPlaceRigLandmarks: (chinY: Float, neckY: Float, hipY: Float, ankleY: Float, mirror: Boolean) -> Unit = { _, _, _, _, _ -> },
    onToggleReferenceEdit: (Boolean) -> Unit = {},
    onNudgeReferenceBone: (Vec3, Boolean) -> Unit = { _, _ -> },
    onMatchRebuildRig: (keepAnimation: Boolean) -> Unit = {},
    onAddModularLimb: (limbType: ModularLimbType, parentBone: String, boneCount: Int, mirror: Boolean) -> Unit = { _, _, _, _ -> },
    onSetThreeBoneIkInfluence: (Float) -> Unit = {},
    onSolveThreeBoneIk: (limbName: String, targetWorld: Vec3, influence: Float) -> Unit = { _, _, _ -> },
    onSmartBindRig: (splitParts: Boolean, lockEyeballs: Boolean, smoothPasses: Int) -> Unit = { _, _, _ -> },
    onSmoothWeights: (Int) -> Unit = {},
    onToggleFacialRig: (enabled: Boolean, blinkValue: Float, recordUndo: Boolean) -> Unit = { _, _, _ -> },
    onSelectBoneFromPicker: (boneId: String, ikLimb: IkLimb?) -> Unit = { _, _ -> },
    rigWizardStep: com.example.engine.model.RigWizardStep = com.example.engine.model.RigWizardStep.SELECT,
    rigJointPlacementMode: com.example.engine.model.JointPlacementMode = com.example.engine.model.JointPlacementMode.MIDPOINT,
    rigWizardSymmetry: Boolean = true,
    poseOffsetBodyPart: com.example.engine.model.PoseOffsetBodyPart = com.example.engine.model.PoseOffsetBodyPart.UPPER_ARMS,
    poseOffsetMirror: Boolean = true,
    weightPaintConfig: com.example.engine.model.WeightPaintConfig = com.example.engine.model.WeightPaintConfig(),
    onSelectRigWizardStep: (com.example.engine.model.RigWizardStep) -> Unit = {},
    onSetRigJointPlacementMode: (com.example.engine.model.JointPlacementMode) -> Unit = {},
    onSetRigWizardSymmetry: (Boolean) -> Unit = {},
    onSnapRigJoint: (String?, com.example.engine.model.JointPlacementMode, Boolean, Boolean) -> Unit = { _, _, _, _ -> },
    onMirrorRigBodyJoints: (Boolean) -> Unit = {},
    onRigHandFingers: (Int, Boolean, Float) -> Unit = { _, _, _ -> },
    onApplyCalibratePreviewMotion: (com.example.engine.model.CalibratePreviewMotion) -> Unit = {},
    onSetPoseOffsetBodyPart: (com.example.engine.model.PoseOffsetBodyPart) -> Unit = {},
    onSetPoseOffsetMirror: (Boolean) -> Unit = {},
    onCalibratePoseOffset: (com.example.engine.model.PoseOffsetBodyPart, Float, Float, Float, Boolean, Boolean) -> Unit = { _, _, _, _, _, _ -> },
    onResetPoseOffset: (com.example.engine.model.PoseOffsetBodyPart, Boolean) -> Unit = { _, _ -> },
    onResetAllPoseOffsets: () -> Unit = {},
    onUpdateWeightPaintConfig: ((com.example.engine.model.WeightPaintConfig) -> com.example.engine.model.WeightPaintConfig) -> Unit = {},
    onSetWeightHeatmapEnabled: (Boolean, String?) -> Unit = { _, _ -> },
    onApplyWeightBrushAtActiveJoint: () -> Unit = {}
) {
    val activeRiggedNode = if (node?.skeleton?.bones?.isNotEmpty() == true) {
        node
    } else {
        allNodes.firstOrNull { it.skeleton?.bones?.isNotEmpty() == true }
    }
    if (node == null && activeRiggedNode == null) {
        Text("Select a 3D character or mesh to auto-rig, attach props, drag IK handles, and pose its skeleton.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        return
    }

    val isSelectedUnriggedMesh = node != null &&
        node.mesh != null &&
        node.nodeType != NodeType.LIGHT &&
        node.nodeType != NodeType.CAMERA &&
        node.skeleton?.bones.isNullOrEmpty()

    if (activeRiggedNode != null && node?.id != activeRiggedNode.id) {
        Surface(
            color = StudioCyan.copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().testTag("rig_active_target_banner")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.AccessibilityNew, null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                Text(
                    text = "Live Rig / IK Target: ${activeRiggedNode.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    val unriggedNode = if (isSelectedUnriggedMesh) node else null
    if (unriggedNode != null) {
        Button(
            onClick = onAttachHumanoidRig,
            modifier = Modifier.fillMaxWidth().testTag("rig_auto_rig_selected_mesh_button"),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) {
            Text("Auto-Rig Selected Mesh (${unriggedNode.name})")
        }
    }

    val characterCardNode = activeRiggedNode ?: node ?: return
    val meshCardNode = unriggedNode ?: characterCardNode

    // Phase D1: Guided 6-Step Body + 5-Finger Hand Rig Wizard, Visual Joint Guide, Calibrate Pose Offset & 3D Weight Paint
    PhaseD1GuidedRigWizardCard(
        node = meshCardNode,
        selectedBoneId = selectedBoneId,
        currentStep = rigWizardStep,
        jointPlacementMode = rigJointPlacementMode,
        symmetryEnabled = rigWizardSymmetry,
        poseOffsetBodyPart = poseOffsetBodyPart,
        poseOffsetMirror = poseOffsetMirror,
        weightPaintConfig = weightPaintConfig,
        onSelectStep = onSelectRigWizardStep,
        onAttachHumanoidRig = onAttachHumanoidRig,
        onSelectBone = onSelectBone,
        onSetJointPlacementMode = onSetRigJointPlacementMode,
        onSetSymmetry = onSetRigWizardSymmetry,
        onSnapJoint = onSnapRigJoint,
        onMirrorBodyJoints = onMirrorRigBodyJoints,
        onRigHandFingers = onRigHandFingers,
        onApplyPreviewMotion = onApplyCalibratePreviewMotion,
        onSetPoseOffsetBodyPart = onSetPoseOffsetBodyPart,
        onSetPoseOffsetMirror = onSetPoseOffsetMirror,
        onCalibratePoseOffset = onCalibratePoseOffset,
        onResetPoseOffset = onResetPoseOffset,
        onResetAllPoseOffsets = onResetAllPoseOffsets,
        onUpdateWeightPaintConfig = onUpdateWeightPaintConfig,
        onSetWeightHeatmapEnabled = onSetWeightHeatmapEnabled,
        onApplyBrushAtActiveJoint = onApplyWeightBrushAtActiveJoint,
        onOpenPoseLibrary = onOpenPoseLibrary
    )

    // Phase C: Interactive 2D Silhouette Touch Bone Picker (mobile ergonomic posing)
    if (activeRiggedNode != null) {
        PhaseCTouchBonePickerCard(
            node = activeRiggedNode,
            selectedBoneId = selectedBoneId,
            onSelectBoneFromPicker = onSelectBoneFromPicker
        )
    }

    // Phase C: Modular Pro Auto-Rig (6-Pin Landmarks, Edit Reference, Match & Rebuild, Modular Limbs, 3-Bone Animal IK, Smart Bind & Facial Sub-Rig)
    PhaseCModularProRigCard(
        node = meshCardNode,
        onApplyModularPreset = onApplyModularPreset,
        onPlaceRigLandmarks = onPlaceRigLandmarks,
        onToggleReferenceEdit = onToggleReferenceEdit,
        onNudgeReferenceBone = onNudgeReferenceBone,
        onMatchRebuildRig = onMatchRebuildRig,
        onAddModularLimb = onAddModularLimb,
        onSetThreeBoneIkInfluence = onSetThreeBoneIkInfluence,
        onSolveThreeBoneIk = onSolveThreeBoneIk,
        onSmartBindRig = onSmartBindRig,
        onSmoothWeights = onSmoothWeights,
        onToggleFacialRig = onToggleFacialRig
    )

    // Phase 4D: Stylized Character Pro (Hair Builder, Outfit Fit & Weight Transfer, Spring Bones, Facial Expressions)
    Phase4DStylizedCharacterCard(
        node = characterCardNode,
        allNodes = allNodes,
        onCreateHairStrand = onCreateHairStrand,
        onFitAndTransferOutfit = onFitAndTransferOutfit,
        onAddSpringBone = onAddSpringBone,
        onRemoveSpringBone = onRemoveSpringBone,
        onSetFacialExpression = onSetFacialExpression
    )

    // Phase 4C: 10-Style Locomotion Director, Walk-to-Target, Smart Interactions, Action Duel & Crowd Surround
    Phase4CActionDirectorCard(
        node = characterCardNode,
        allNodes = allNodes,
        onSetLocomotionStyle = onSetLocomotionStyle,
        onWalkToTarget = onWalkToTarget,
        onInteractWithObject = onInteractWithObject,
        onChoreographDuel = onChoreographDuel,
        onChoreographCrowdSurround = onChoreographCrowdSurround
    )

    // Phase 4A: Offline Auto-Rig (6 Species + GVB + Dual Quaternion Skin)
    Phase4AutoRigCard(
        node = meshCardNode,
        onFitAutoRig = onFitAutoRig,
        onBindSkinGvb = onBindSkinGvb,
        onToggleDualQuaternion = onToggleDualQuaternion
    )

    // Phase 4A: Bone Socket Attachment (Prop -> Character Moving Bone)
    Phase4BoneSocketCard(
        node = meshCardNode,
        allNodes = allNodes,
        onAttachToBone = onAttachToBone,
        onDetachFromBone = onDetachFromBone
    )

    val skel = activeRiggedNode?.skeleton
    if (skel == null || skel.bones.isEmpty()) {
        val targetLabel = node?.name ?: "Scene"
        Text("No skeleton attached to \"$targetLabel\" yet. Fit a species template above or add a quick rig below.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Button(
            onClick = onAttachHumanoidRig,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) { Text("Attach 11-Bone Humanoid IK Rig") }
        OutlinedButton(
            onClick = { onAddChildBone("RootBone") },
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, StudioCyan)
        ) { Text("Create Custom Root Bone", color = StudioCyan) }
        return
    }

    // Scriptable IK Target, Limb Pinning / Foot-Lock, Smart In-Between & Rig Audit
    Phase5IkAndPinCard(
        node = activeRiggedNode,
        onSolveIkTarget = onSolveIkTarget,
        onLiveSolveIkTarget = onLiveSolveIkTarget,
        onPinLimb = onPinLimb,
        onClearLimbPin = onClearLimbPin,
        onResetPose = onResetPose,
        onGenerateInbetween = onGenerateInbetween,
        onVerifyRig = onVerifyRig
    )

    // Phase 4A: Procedural Creature Motion Generators (Bone Wave, Wing Flap, Quadruped Walk)
    Phase4CreatureMotionCard(
        onApplyBoneWave = onApplyBoneWave,
        onApplyWingFlap = onApplyWingFlap,
        onApplyQuadrupedWalk = onApplyQuadrupedWalk
    )

    // Pro Inverse Kinematics (IK) Handles Control Card
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth().testTag("ik_control_card")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("IK Handles", style = MaterialTheme.typography.titleSmall, color = StudioCyan)
                    Surface(
                        color = KeyframeAmber.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(5.dp),
                        border = BorderStroke(1.dp, KeyframeAmber.copy(alpha = 0.5f))
                    ) {
                        Text("PRO", style = MaterialTheme.typography.labelSmall, color = KeyframeAmber, modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                    }
                }
                Switch(checked = ikEnabled, onCheckedChange = { onToggleIkMode() })
            }

            if (ikEnabled) {
                Text(
                    "Drag cyan (hand) or gold (foot) diamonds directly in the 3D viewport, or nudge target below:",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )

                // 4 Limb Selector Buttons
                IkLimb.entries.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { limb ->
                            val active = selectedIkLimb == limb
                            val dotColor = Color(limb.handleColorHex)
                            Surface(
                                onClick = { onSelectIkLimb(limb) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) dotColor.copy(alpha = 0.24f) else CharcoalCanvas,
                                border = BorderStroke(1.dp, if (active) dotColor else HairlineBorder),
                                modifier = Modifier.weight(1f).height(34.dp).testTag("ik_limb_${limb.name}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                                    Text(limb.shortLabel, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // Precision 3D IK Target Nudge Pad
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { onNudgeIkTarget(Vec3(-0.14f, 0f, 0f)) }, modifier = Modifier.weight(1f).height(34.dp), contentPadding = PaddingValues(0.dp), border = BorderStroke(1.dp, HairlineBorder)) {
                        Text("-X", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    OutlinedButton(onClick = { onNudgeIkTarget(Vec3(0.14f, 0f, 0f)) }, modifier = Modifier.weight(1f).height(34.dp), contentPadding = PaddingValues(0.dp), border = BorderStroke(1.dp, HairlineBorder)) {
                        Text("+X", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    OutlinedButton(onClick = { onNudgeIkTarget(Vec3(0f, -0.14f, 0f)) }, modifier = Modifier.weight(1f).height(34.dp), contentPadding = PaddingValues(0.dp), border = BorderStroke(1.dp, HairlineBorder)) {
                        Text("-Y", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    OutlinedButton(onClick = { onNudgeIkTarget(Vec3(0f, 0.14f, 0f)) }, modifier = Modifier.weight(1f).height(34.dp), contentPadding = PaddingValues(0.dp), border = BorderStroke(1.dp, HairlineBorder)) {
                        Text("+Y", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    OutlinedButton(onClick = { onNudgeIkTarget(Vec3(0f, 0f, -0.14f)) }, modifier = Modifier.weight(1f).height(34.dp), contentPadding = PaddingValues(0.dp), border = BorderStroke(1.dp, HairlineBorder)) {
                        Text("-Z", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                    OutlinedButton(onClick = { onNudgeIkTarget(Vec3(0f, 0f, 0.14f)) }, modifier = Modifier.weight(1f).height(34.dp), contentPadding = PaddingValues(0.dp), border = BorderStroke(1.dp, HairlineBorder)) {
                        Text("+Z", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                }

                AxisSliderRow("Pl", ikPoleAngle, -90f..90f, onSetIkPoleAngle, axisColor = ElectricIndigo, unit = "°", defaultValue = 0f)

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Pin Feet Above Floor", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Switch(checked = footPinEnabled, onCheckedChange = { onToggleFootPin() })
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(
                        onClick = onKeyIkLimb,
                        modifier = Modifier.weight(1f).height(40.dp).testTag("ik_key_limb_button"),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                    ) {
                        Icon(Icons.Rounded.Key, null, tint = KeyframeAmber, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Key IK Limb", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = onMirrorPose,
                        modifier = Modifier.weight(1f).height(40.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        border = BorderStroke(1.dp, ElectricIndigo)
                    ) {
                        Icon(Icons.Rounded.Flip, null, tint = StudioCyan, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Mirror", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                }
            }

            Button(
                onClick = onOpenPoseLibrary,
                modifier = Modifier.fillMaxWidth().height(42.dp).testTag("rig_open_pose_library_button"),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Icon(Icons.Rounded.AccessibilityNew, null, tint = TextPrimary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Open Pose Library (Save & Reuse)", style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    HorizontalDivider(color = HairlineBorder)
    Text("FK Armature Hierarchy (${skel.bones.size} Bones)", style = MaterialTheme.typography.titleSmall, color = StudioCyan)
    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(skel.bones, key = { it.id }) { b ->
            StudioFilterChip(b.name, b.id == selectedBoneId, { onSelectBone(b.id) }, accentColor = ElectricIndigo)
        }
    }

    val selBone = skel.bones.firstOrNull { it.id == selectedBoneId } ?: skel.bones.first()
    var boneNameInput by remember(selBone.id) { mutableStateOf(selBone.name) }

    OutlinedTextField(
        value = boneNameInput,
        onValueChange = {
            boneNameInput = it
            onRenameBone(it)
        },
        label = { Text("Selected Bone Name") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth()
    )

    Text("FK Bone Rotation", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
    AxisSliderRow("X", selBone.poseRotation.x, -160f..160f, { onUpdateBonePose(selBone.poseRotation.copy(x = it), null) }, unit = "°", defaultValue = 0f)
    AxisSliderRow("Y", selBone.poseRotation.y, -160f..160f, { onUpdateBonePose(selBone.poseRotation.copy(y = it), null) }, unit = "°", defaultValue = 0f)
    AxisSliderRow("Z", selBone.poseRotation.z, -160f..160f, { onUpdateBonePose(selBone.poseRotation.copy(z = it), null) }, unit = "°", defaultValue = 0f)
    AxisSliderRow("Ln", selBone.length, 0.15f..1.2f, { onUpdateBonePose(selBone.poseRotation, it) })

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = { onAddChildBone("Bone ${skel.bones.size + 1}") },
            modifier = Modifier.weight(1f),
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
        ) {
            Icon(Icons.Rounded.Add, null, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text("Add Bone")
        }
        OutlinedButton(
            onClick = onDeleteBone,
            border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.6f))
        ) { Icon(Icons.Rounded.DeleteOutline, "Delete bone", tint = DangerRed, modifier = Modifier.size(16.dp)) }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = onResetPose,
            modifier = Modifier.weight(1f).testTag("rig_reset_pose_button"),
            border = BorderStroke(1.dp, HairlineBorder)
        ) { Text("Reset Pose", color = TextPrimary) }
        OutlinedButton(
            onClick = onAutoBindWeights,
            modifier = Modifier.weight(1f),
            border = BorderStroke(1.dp, StudioCyan)
        ) { Text("Auto-Bind", color = StudioCyan) }
    }
}
