package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CropSquare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.filament.FilamentEngineController
import com.example.engine.filament.FilamentHdriPreset
import com.example.engine.filament.FilamentQualityPreset
import com.example.engine.filament.FilamentViewportPreferences
import com.example.engine.filament.FilamentViewportSurface
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.example.ui.components.FloatingSculptDock
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.Handler
import android.os.Looper
import androidx.compose.ui.text.font.FontWeight
import com.example.data.LibraryAssetEntity
import com.example.data.PanelStyle
import com.example.data.SavedMaterialEntity
import com.example.data.SavedPoseEntity
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.GizmoScreenLabels
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.ViewportSurface
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.CameraPreset
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.LightType
import com.example.engine.model.PbrChannelSlot
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.ShadingMode
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.ui.components.AdaptiveViewportLayoutSpec
import com.example.ui.components.FloatingGizmoAxisLabelsOverlay
import com.example.ui.components.FloatingTransformCoordinatePill
import com.example.ui.components.InlineSkyQuickBar
import com.example.ui.components.InlineSmoothnessSliderBar
import com.example.ui.components.ModelingBottomActionStrip
import com.example.ui.components.StudioGlassSheetContainer
import com.example.ui.components.StudioGlassSurface
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.engine.io.ModelImporter
import com.example.engine.model.MaterialData
import com.example.engine.model.SceneNode
import com.example.viewmodel.EditorModalSheet
import com.example.viewmodel.HubTab
import com.example.viewmodel.InspectorTab
import com.example.viewmodel.ReferencePinMode
import com.example.viewmodel.StudioAppViewModel
import com.example.viewmodel.StudioUiState
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    state: StudioUiState,
    libraryAssets: List<LibraryAssetEntity>,
    savedPoses: List<SavedPoseEntity>,
    savedMaterials: List<SavedMaterialEntity>,
    viewModel: StudioAppViewModel,
    onImportBlenderModel: () -> Unit,
    onPickPbrTexture: (PbrChannelSlot) -> Unit,
    onPickMediaVfx: () -> Unit = {},
    onImportAudioTrack: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var addMenuExpanded by remember { mutableStateOf(false) }
    var viewportMenuExpanded by remember { mutableStateOf(false) }
    var smoothnessBarOpen by remember { mutableStateOf(false) }
    var skyBarOpen by remember { mutableStateOf(false) }
    var zenMode by remember { mutableStateOf(false) }
    var dismissedHighPolyNodeId by remember { mutableStateOf<String?>(null) }
    var compactPortraitPanel by remember { mutableStateOf(false) }
    val skyPanoramaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importSkyPanoramaFromUri(uri)
        }
    }
    val launchSkyPanoramaPicker: () -> Unit = {
        skyPanoramaPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }
    val heightmapPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importHeightmapFromUri(uri)
        }
    }
    val launchHeightmapPicker: () -> Unit = {
        heightmapPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }
    val referenceImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadReferenceImageFromUri(uri)
        }
    }
    val launchReferenceImagePicker: () -> Unit = {
        referenceImagePickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }
    val context = LocalContext.current
    var pendingTurnaroundSlot by remember {
        mutableStateOf(com.example.engine.model.TurnaroundPlaneSlot.FRONT)
    }
    val paintedUvSheetPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importPaintedUvSheetForSelected(uri)
        }
    }
    val emissiveMaskPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importEmissiveMaskForSelected(uri)
        }
    }
    val turnaroundPlanePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.loadTurnaroundPlaneFromUri(pendingTurnaroundSlot, uri)
        }
    }
    val stagePbrKitActions = remember(viewModel, context) {
        StagePbrKitActions(
            onExportUvPaintKit = { resolution ->
                viewModel.exportUvPaintKitForSelected(resolution = resolution) { files ->
                    runCatching {
                        val authority = "${context.packageName}.fileprovider"
                        val uris = ArrayList(
                            files.map { f -> FileProvider.getUriForFile(context, authority, f) }
                        )
                        val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                            type = "image/png"
                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(
                            Intent.createChooser(shareIntent, "Share UV Paint Kit PNGs")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }.onFailure {
                        viewModel.showToastMessage("UV Paint Kit saved to app cache")
                    }
                }
            },
            onImportPaintedUvSheet = {
                paintedUvSheetPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onGeneratePbrFromAlbedo = { bumpStrength, roughnessBias ->
                viewModel.generatePbrMapsFromAlbedoForSelected(
                    bumpStrength = bumpStrength,
                    roughnessBias = roughnessBias
                )
            },
            onPickEmissiveMask = {
                emissiveMaskPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onClearEmissiveMask = viewModel::clearEmissiveMaskForSelected,
            onLoadTurnaroundPlane = { slot ->
                pendingTurnaroundSlot = slot
                turnaroundPlanePickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onUpdateTurnaroundPlane = viewModel::updateTurnaroundPlane,
            onClearTurnaroundPlane = viewModel::clearTurnaroundPlane
        )
    }
    val settings = state.studioSettings
    val panelStyle = settings.panelStyle
    val gizmoLabelsState = remember { mutableStateOf(GizmoScreenLabels()) }
    val pendingGizmoLabels = remember { AtomicReference<GizmoScreenLabels?>(null) }
    val viewportFpsState = remember { mutableIntStateOf(state.viewportFps) }
    val gestureHintState = remember { mutableStateOf<String?>(null) }
    var activeDragAxis by remember { mutableStateOf(GizmoAxisHit.NONE) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val applyPendingGizmoLabels = remember {
        Runnable {
            val next = pendingGizmoLabels.getAndSet(null)
            if (next != null) {
                gizmoLabelsState.value = next
            }
        }
    }
    val phaseD2Actions = remember(viewModel) {
        PhaseD2WorkshopActions(
            onToggleTexturePaint = viewModel::toggleTexturePaint,
            onUpdateTexturePaintConfig = viewModel::updateTexturePaintConfig,
            onUndoTexturePaintStroke = viewModel::undoTexturePaintStrokeOnSelected,
            onClearTexturePaintMask = viewModel::clearTexturePaintMaskOnSelected,
            onUpdateProportionalEdit = viewModel::updateProportionalEditConfig,
            onSetPrecisionOrientation = viewModel::setPrecisionTransformOrientation,
            onSetPrecisionRotateAxis = viewModel::setPrecisionRotateAxis,
            onApplyPrecisionTransform = viewModel::applyPrecisionTransformOnSelected,
            onAutoUvPack = viewModel::autoUvPackSelected,
            onApplyMeshEditOp = viewModel::applyMeshEditOpOnSelected,
            onBakeHighToLow = viewModel::bakeHighToLowOnSelected
        )
    }
    val phaseEActions = remember(viewModel) {
        PhaseEModelingActions(
            onSubdivideSmooth = viewModel::applySubdivideSmoothOnSelected,
            onSolidify = viewModel::applySolidifyOnSelected,
            onMirrorWeld = viewModel::applyMirrorWeldOnSelected,
            onSkinFromBones = viewModel::generateSkinFromBonesNode,
            onShrinkwrap = viewModel::applyShrinkwrapOnSelected,
            onAddCurveTube = viewModel::addCurveTubeNode,
            onBooleanRemesh = viewModel::applyBooleanRemeshOnSelected,
            onDeformAndClean = viewModel::applyDeformAndCleanOnSelected
        )
    }

    LaunchedEffect(state.selectedNodeId, state.transformTool) {
        if (state.selectedNodeId == null) smoothnessBarOpen = false
        if (state.selectedNodeId == null || state.transformTool == TransformTool.SELECT) {
            gizmoLabelsState.value = GizmoScreenLabels()
            activeDragAxis = GizmoAxisHit.NONE
        }
    }

    BackHandler {
        when {
            state.showStudioSettings -> viewModel.setStudioSettingsOpen(false)
            zenMode -> zenMode = false
            state.activeModal != EditorModalSheet.NONE -> viewModel.closeModal()
            smoothnessBarOpen -> smoothnessBarOpen = false
            skyBarOpen -> skyBarOpen = false
            state.materialStripOpen -> viewModel.toggleMaterialStrip(false)
            state.outlinerOpen -> viewModel.toggleOutliner(false)
            state.inspectorOpen -> viewModel.closeInspector()
            state.selectedNodeId != null -> viewModel.deselectAll()
            else -> viewModel.exitEditorToHub()
        }
    }

    val renderConfig = remember(
        state.scene,
        state.selectedNodeId,
        state.selectedBoneId,
        state.editorMode,
        state.editSubMode,
        state.selectedElementIndex,
        state.shadingMode,
        state.transformTool,
        state.transformAxis,
        state.showGrid,
        state.showSkeleton,
        state.ikEnabled,
        state.selectedIkLimb,
        state.showOnionSkin,
        state.showBodyColliders,
        state.rigWizardStep,
        state.weightPaintConfig.enabled,
        state.texturePaintConfig.enabled,
        state.isSculptMode,
        state.cameraPipEnabled,
        state.cameraPipCorner,
        state.scene.proportionalEdit
    ) {
        val colorCodedPinsActive = state.inspectorOpen &&
            state.inspectorTab == InspectorTab.RIG &&
            (state.rigWizardStep == com.example.engine.model.RigWizardStep.RIG_BODY ||
                state.rigWizardStep == com.example.engine.model.RigWizardStep.RIG_HAND)
        RenderConfig(
            scene = state.scene,
            selectedNodeId = state.selectedNodeId,
            selectedBoneId = state.selectedBoneId,
            editorMode = state.editorMode,
            editSubMode = state.editSubMode,
            selectedElementIndex = state.selectedElementIndex,
            shadingMode = state.shadingMode,
            transformTool = state.transformTool,
            transformAxis = state.transformAxis,
            showGrid = state.showGrid,
            showSkeleton = state.showSkeleton,
            showGizmo = !state.weightPaintConfig.enabled && !state.texturePaintConfig.enabled && !state.isSculptMode,
            ikEnabled = state.ikEnabled,
            selectedIkLimb = state.selectedIkLimb,
            showOnionSkin = state.showOnionSkin,
            showBodyColliders = state.showBodyColliders,
            colorCodedPins = colorCodedPinsActive,
            weightPaintEnabled = state.weightPaintConfig.enabled,
            texturePaintEnabled = state.texturePaintConfig.enabled,
            sculptModeEnabled = state.isSculptMode,
            cameraPipEnabled = state.cameraPipEnabled,
            cameraPipCorner = state.cameraPipCorner,
            proportionalEdit = state.scene.proportionalEdit,
            onFpsSample = { fps ->
                mainHandler.post {
                    if (viewportFpsState.intValue != fps) {
                        viewportFpsState.intValue = fps
                    }
                }
            },
            onGizmoLabelsUpdated = { next ->
                val wasIdle = pendingGizmoLabels.getAndSet(next) == null
                if (wasIdle) {
                    mainHandler.post(applyPendingGizmoLabels)
                }
            },
            liveFrameProvider = { viewModel.playbackFrameFlow.value }
        )
    }

    val selectedNode = state.scene.nodes.firstOrNull { it.id == state.selectedNodeId }
    val isPlaying = state.scene.timeline.isPlaying
    val sceneTexturePaths = remember(state.scene.nodes) {
        state.scene.nodes.mapNotNull { it.material.texturePath }.distinct()
    }
    val hasBottomDrawer = (state.materialStripOpen && selectedNode != null) ||
        (smoothnessBarOpen && selectedNode != null) ||
        (state.isSculptMode && selectedNode?.mesh != null) ||
        skyBarOpen ||
        state.editorMode == EditorMode.EDIT

    val tl = state.scene.timeline
    val hideStatusBar = settings.hideStatusBar
    val needsSelectedTransformReadout = selectedNode != null &&
        ((!hasBottomDrawer && state.transformTool != TransformTool.SELECT) || activeDragAxis != GizmoAxisHit.NONE)
    val evaluatedSelectedTransform = remember(
        state.scene,
        selectedNode?.id,
        needsSelectedTransformReadout
    ) {
        if (!needsSelectedTransformReadout) {
            null
        } else {
            AnimationEvaluator.evaluateSingleNodeTransform(
                scene = state.scene,
                nodeId = selectedNode.id,
                frame = state.scene.timeline.currentFrame
            ) ?: selectedNode.transform
        }
    }

    val viewportPane: @Composable (Modifier) -> Unit = { paneModifier ->
        // Full-Bleed Unobstructed 3D Viewport with minimal floating top/bottom HUD
        BoxWithConstraints(modifier = paneModifier) {
            val isNarrow = maxWidth < 340.dp
            val isWideViewport = maxWidth >= 460.dp
            val isWideBottomHud = maxWidth >= 520.dp
            val compactRightStack = maxHeight < 280.dp
            val topInsetModifier = if (hideStatusBar) Modifier else Modifier.statusBarsPadding()

            // Google Filament 1.82.0 Pro Viewport (strictly ONE SurfaceView attached at any time;
            // falls back to legacy OpenGL ES 3.0 ViewportSurface only on JVM/unsupported environments)
            if (FilamentEngineController.hasFilamentNative) {
                FilamentViewportSurface(
                    renderConfig = renderConfig,
                    isPlaying = isPlaying || state.turntableMode,
                    onOrbit = { dy, dp -> viewModel.orbitCamera(dy, dp) },
                    onPan = { dx, dy -> viewModel.panCamera(dx, dy) },
                    onZoom = { z -> viewModel.zoomCamera(z) },
                    onCommitCamera = viewModel::commitViewportCamera,
                    onSelectNodeOrBone = { nId, bId -> viewModel.selectNode(nId, bId) },
                    onSelectIkLimb = { nId, limb -> viewModel.selectIkLimb(nId, limb) },
                    onDragIkHandle = { nId, limb, worldPos -> viewModel.solveIkHandleTarget(nId, limb, worldPos) },
                    onDragGizmo = viewModel::applyGizmoDrag,
                    onActiveDragAxisChanged = { activeDragAxis = it },
                    onBeginGestureUndo = viewModel::beginGestureUndoSnapshot,
                    onPaintWeightStroke = { hitLocal, dragDir, strokeStart ->
                        viewModel.paintBoneWeightOnSelected(
                            centerLocal = hitLocal,
                            dragDir = dragDir,
                            strokeStartLocal = strokeStart,
                            recordUndo = false
                        )
                    },
                    onPaintTextureStroke = { hitLocal, triIdx, u, v, isStart ->
                        viewModel.paintTextureStrokeOnSelected(
                            localPos = hitLocal,
                            triIndex = triIdx,
                            u = u,
                            v = v,
                            isStrokeStart = isStart
                        )
                    },
                    onBeginSculptStroke = viewModel::beginSculptStroke,
                    onSculptDrag = viewModel::applyViewportSculptDrag,
                    onEndSculptStroke = viewModel::endSculptStroke,
                    onSculptRingScreenPos = { sx, sy, visible ->
                        viewModel.updateSculptBrushRingScreenPos(if (visible) Offset(sx, sy) else null)
                    },
                    onDoubleTapFocus = viewModel::focusSelectedObject,
                    onGestureHintChanged = { hint -> gestureHintState.value = hint },
                    playbackFrameFlow = viewModel.playbackFrameFlow
                )
            } else {
                ViewportSurface(
                    renderConfig = renderConfig,
                    isPlaying = isPlaying || state.turntableMode,
                    onOrbit = { dy, dp -> viewModel.orbitCamera(dy, dp) },
                    onPan = { dx, dy -> viewModel.panCamera(dx, dy) },
                    onZoom = { z -> viewModel.zoomCamera(z) },
                    onCommitCamera = viewModel::commitViewportCamera,
                    onSelectNodeOrBone = { nId, bId -> viewModel.selectNode(nId, bId) },
                    onSelectIkLimb = { nId, limb -> viewModel.selectIkLimb(nId, limb) },
                    onDragIkHandle = { nId, limb, worldPos -> viewModel.solveIkHandleTarget(nId, limb, worldPos) },
                    onDragGizmo = viewModel::applyGizmoDrag,
                    onActiveDragAxisChanged = { activeDragAxis = it },
                    onBeginGestureUndo = viewModel::beginGestureUndoSnapshot,
                    onPaintWeightStroke = { hitLocal, dragDir, strokeStart ->
                        viewModel.paintBoneWeightOnSelected(
                            centerLocal = hitLocal,
                            dragDir = dragDir,
                            strokeStartLocal = strokeStart,
                            recordUndo = false
                        )
                    },
                    onPaintTextureStroke = { hitLocal, triIdx, u, v, isStart ->
                        viewModel.paintTextureStrokeOnSelected(
                            localPos = hitLocal,
                            triIndex = triIdx,
                            u = u,
                            v = v,
                            isStrokeStart = isStart
                        )
                    },
                    onBeginSculptStroke = viewModel::beginSculptStroke,
                    onSculptDrag = viewModel::applyViewportSculptDrag,
                    onEndSculptStroke = viewModel::endSculptStroke,
                    onSculptRingScreenPos = { sx, sy, visible ->
                        viewModel.updateSculptBrushRingScreenPos(if (visible) Offset(sx, sy) else null)
                    },
                    onDoubleTapFocus = viewModel::focusSelectedObject,
                    onGestureHintChanged = { hint -> gestureHintState.value = hint },
                    playbackFrameFlow = viewModel.playbackFrameFlow
                )
            }

            // Live Touch Sculpt Brush Ring (cyan = Add, coral = Subtract; zero blur, touch pass-through)
            val sculptRingPos = state.sculptBrushRingScreenPos
            if (state.isSculptMode && sculptRingPos != null) {
                val ringColor = if (state.sculptSubtract) Color(0xFFFB7185) else StudioCyan
                val ringRadiusDp = (state.sculptRadius * 96f).coerceIn(22f, 96f).dp
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("sculpt_brush_ring_overlay")
                ) {
                    val rPx = ringRadiusDp.toPx()
                    drawCircle(
                        color = ringColor.copy(alpha = 0.12f),
                        radius = rPx,
                        center = sculptRingPos
                    )
                    drawCircle(
                        color = ringColor.copy(alpha = 0.92f),
                        radius = rPx,
                        center = sculptRingPos,
                        style = Stroke(width = 2.dp.toPx())
                    )
                    drawCircle(
                        color = ringColor,
                        radius = 3.dp.toPx(),
                        center = sculptRingPos
                    )
                }
            }

            // Crisp 3D-Projected Floating X / Y / Z Gizmo Axis Badges
            if (selectedNode != null &&
                state.transformTool != TransformTool.SELECT &&
                !hasBottomDrawer
            ) {
                FloatingGizmoAxisLabelsOverlay(
                    labelsProvider = { gizmoLabelsState.value },
                    activeAxis = activeDragAxis,
                    tool = state.transformTool,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Optional Safe-Frame Crop Guide & Rule-of-Thirds Overlay (16:9 / 9:16 / 1:1)
            val aspectPreset = state.scene.aspectRatioPreset
            if (state.showSafeFrame || aspectPreset != AspectRatioPreset.RATIO_16_9) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val targetRatio = aspectPreset.ratio.coerceAtLeast(0.1f)
                    val viewRatio = if (size.height > 1f) size.width / size.height else targetRatio
                    val frameW: Float
                    val frameH: Float
                    if (viewRatio > targetRatio) {
                        frameH = size.height
                        frameW = frameH * targetRatio
                    } else {
                        frameW = size.width
                        frameH = frameW / targetRatio
                    }
                    val left = (size.width - frameW) * 0.5f
                    val top = (size.height - frameH) * 0.5f
                    val right = left + frameW
                    val bottom = top + frameH
                    val dimColor = Color.Black.copy(alpha = 0.44f)

                    // Subtle letterbox / pillarbox dim bars outside the active aspect crop
                    if (left > 1f) {
                        drawRect(color = dimColor, topLeft = Offset.Zero, size = Size(left, size.height))
                        drawRect(color = dimColor, topLeft = Offset(right, 0f), size = Size(size.width - right, size.height))
                    }
                    if (top > 1f) {
                        drawRect(color = dimColor, topLeft = Offset(left, 0f), size = Size(frameW, top))
                        drawRect(color = dimColor, topLeft = Offset(left, bottom), size = Size(frameW, size.height - bottom))
                    }

                    // Active aspect-ratio frame border
                    drawRect(
                        color = StudioCyan.copy(alpha = 0.72f),
                        topLeft = Offset(left, top),
                        size = Size(frameW, frameH),
                        style = Stroke(width = 1.6f)
                    )

                    // Corner L-brackets
                    val cornerLen = minOf(frameW, frameH) * 0.06f
                    val bracketColor = StudioCyan
                    drawLine(bracketColor, Offset(left, top), Offset(left + cornerLen, top), strokeWidth = 3f)
                    drawLine(bracketColor, Offset(left, top), Offset(left, top + cornerLen), strokeWidth = 3f)
                    drawLine(bracketColor, Offset(right, top), Offset(right - cornerLen, top), strokeWidth = 3f)
                    drawLine(bracketColor, Offset(right, top), Offset(right, top + cornerLen), strokeWidth = 3f)
                    drawLine(bracketColor, Offset(left, bottom), Offset(left + cornerLen, bottom), strokeWidth = 3f)
                    drawLine(bracketColor, Offset(left, bottom), Offset(left, bottom - cornerLen), strokeWidth = 3f)
                    drawLine(bracketColor, Offset(right, bottom), Offset(right - cornerLen, bottom), strokeWidth = 3f)
                    drawLine(bracketColor, Offset(right, bottom), Offset(right, bottom - cornerLen), strokeWidth = 3f)

                    // Inner action-safe border & rule-of-thirds inside the crop frame
                    if (state.showSafeFrame) {
                        val padX = frameW * 0.06f
                        val padY = frameH * 0.06f
                        drawRect(
                            color = ElectricIndigo.copy(alpha = 0.42f),
                            topLeft = Offset(left + padX, top + padY),
                            size = Size(frameW - padX * 2f, frameH - padY * 2f),
                            style = Stroke(width = 1.2f)
                        )
                        val thirdW = frameW / 3f
                        val thirdH = frameH / 3f
                        for (i in 1..2) {
                            drawLine(Color.White.copy(alpha = 0.22f), Offset(left + thirdW * i, top), Offset(left + thirdW * i, bottom), strokeWidth = 1f)
                            drawLine(Color.White.copy(alpha = 0.22f), Offset(left, top + thirdH * i), Offset(right, top + thirdH * i), strokeWidth = 1f)
                        }
                    }
                }
            }

            // Phase 4B: Viewport-Only Reference Image Pin (strictly Compose overlay; NEVER baked into VideoExporter MP4)
            if (state.referenceImageVisible && !state.referenceImagePath.isNullOrBlank()) {
                val refPath = state.referenceImagePath
                val refBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = refPath) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { BitmapFactory.decodeFile(refPath)?.asImageBitmap() }.getOrNull()
                    }
                }
                val bmp = refBitmap
                if (bmp != null) {
                    when (state.referenceImageMode) {
                        ReferencePinMode.FULL_GHOST -> {
                            Image(
                                bitmap = bmp,
                                contentDescription = "Viewport Reference Ghost Overlay",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(state.referenceImageOpacity.coerceIn(0f, 1f))
                                    .testTag("viewport_reference_ghost_overlay")
                            )
                        }
                        ReferencePinMode.CORNER_PIP -> {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = PanelNearBlack.copy(alpha = 0.85f),
                                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.72f)),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .then(topInsetModifier)
                                    .padding(top = 60.dp, end = 64.dp)
                                    .size(width = 132.dp, height = 92.dp)
                                    .alpha(state.referenceImageOpacity.coerceIn(0.15f, 1f))
                                    .testTag("viewport_reference_pip_card")
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = "Viewport Reference Pin Thumbnail",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Surface(
                                        color = PanelNearBlack.copy(alpha = 0.75f),
                                        shape = RoundedCornerShape(bottomEnd = 6.dp),
                                        modifier = Modifier.align(Alignment.TopStart)
                                    ) {
                                        Text(
                                            text = "REF",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold),
                                            color = StudioCyan,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (zenMode) {
                // 1-Tap Zen Fullscreen Mode: 100% unobstructed 3D viewport with a single floating Exit pill
                StudioGlassSurface(
                    panelStyle = panelStyle,
                    shape = RoundedCornerShape(999.dp),
                    accentBorderColor = StudioCyan,
                    onClick = { zenMode = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .then(topInsetModifier)
                        .padding(top = 8.dp, end = 10.dp)
                        .height(48.dp)
                        .testTag("editor_exit_zen_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FullscreenExit,
                            contentDescription = "Exit Zen Fullscreen",
                            tint = StudioCyan,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Exit Zen",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                // Optional non-blocking High-Poly Mobile LOD Banner (shown when selected mesh > 80K tris)
                val selMeshTris = selectedNode?.mesh?.triangleCount ?: 0
                if (selectedNode != null &&
                    selMeshTris > ModelImporter.HIGH_POLY_ADVISORY_TRIANGLES &&
                    dismissedHighPolyNodeId != selectedNode.id &&
                    !hasBottomDrawer
                ) {
                    val trisK = (selMeshTris / 1000f).roundToInt()
                    StudioGlassSurface(
                        panelStyle = panelStyle,
                        shape = RoundedCornerShape(999.dp),
                        accentBorderColor = KeyframeAmber.copy(alpha = 0.75f),
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .then(topInsetModifier)
                            .padding(top = 52.dp, start = 12.dp, end = 12.dp)
                            .testTag("high_poly_optimize_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoFixHigh,
                                contentDescription = "High-poly mesh advisory",
                                tint = KeyframeAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "${trisK}K tris • Optimize to 60K (60 FPS)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clickable {
                                        viewModel.optimizeSelectedMeshLod(ModelImporter.RECOMMENDED_MOBILE_LOD_TRIANGLES)
                                    }
                                    .testTag("high_poly_optimize_action_button")
                            )
                            Text(
                                text = "✕",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                modifier = Modifier
                                    .clickable { dismissedHighPolyNodeId = selectedNode.id }
                                    .padding(horizontal = 4.dp)
                                    .testTag("high_poly_optimize_dismiss_button")
                            )
                        }
                    }
                }

                // Minimal Floating Top HUD Row (Left: Back + Project + FPS | Right: Shading, Export, Settings, Outliner)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .then(topInsetModifier)
                        .padding(horizontal = if (isNarrow) 6.dp else 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 4.dp else 6.dp)
                ) {
                    // Top-Left Compact Back & Project Pill (compact on Landscape/wide screens, flexible on narrow Portrait)
                    StudioGlassSurface(
                        panelStyle = panelStyle,
                        shape = RoundedCornerShape(12.dp),
                        modifier = if (isWideViewport) {
                            Modifier
                                .height(38.dp)
                                .wrapContentWidth()
                                .widthIn(min = 128.dp, max = 215.dp)
                                .testTag("editor_scene_title_pill")
                        } else {
                            Modifier
                                .height(38.dp)
                                .weight(1f)
                                .testTag("editor_scene_title_pill")
                        }
                    ) {
                        Row(
                            modifier = if (isWideViewport) {
                                Modifier
                                    .wrapContentWidth()
                                    .fillMaxHeight()
                                    .padding(end = 8.dp)
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .padding(end = 6.dp)
                            },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { viewModel.exitEditorToHub() }
                                    .testTag("editor_back_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Back to projects",
                                    tint = TextPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Text(
                                text = state.scene.projectName,
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = if (isWideViewport) {
                                    Modifier.widthIn(max = 110.dp)
                                } else {
                                    Modifier.weight(1f)
                                }
                            )
                            if (state.isDirty) {
                                Spacer(Modifier.width(3.dp))
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(KeyframeAmber)
                                )
                            }
                            if (!isNarrow) {
                                Spacer(Modifier.width(5.dp))
                                ViewportFpsBadge(fpsProvider = { viewportFpsState.intValue })
                            }
                        }
                    }

                    if (isWideViewport) {
                        Spacer(Modifier.weight(1f))
                    }

                    // Shading Mode Quick Pill
                    StudioGlassSurface(
                        panelStyle = panelStyle,
                        shape = RoundedCornerShape(10.dp),
                        accentBorderColor = if (state.shadingMode == ShadingMode.TOON) KeyframeAmber else null,
                        onClick = {
                            val next = ShadingMode.entries[(state.shadingMode.ordinal + 1) % ShadingMode.entries.size]
                            viewModel.setShadingMode(next)
                        },
                        modifier = Modifier.height(38.dp).testTag("shading_toggle_button")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = if (isNarrow) 6.dp else 9.dp).fillMaxHeight(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = state.shadingMode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.shadingMode == ShadingMode.TOON) KeyframeAmber else TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Export / Share Primary Pill
                    Surface(
                        onClick = { viewModel.openModal(EditorModalSheet.EXPORT) },
                        shape = RoundedCornerShape(10.dp),
                        color = ElectricIndigo,
                        modifier = Modifier.height(38.dp).testTag("editor_export_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (isNarrow) 8.dp else 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MovieCreation,
                                contentDescription = "Export Video or 3D Model",
                                tint = TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            if (!isNarrow) {
                                Text("Export", style = MaterialTheme.typography.labelMedium, color = TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    // Studio Workspace Settings Gear Pill
                    FloatingTopIconPill(
                        icon = Icons.Rounded.Settings,
                        contentDescription = "Studio Workspace Settings",
                        active = state.showStudioSettings,
                        activeColor = StudioCyan,
                        panelStyle = panelStyle,
                        onClick = { viewModel.setStudioSettingsOpen(true) },
                        testTag = "editor_settings_button"
                    )

                    // Scene Outliner Toggle
                    FloatingTopIconPill(
                        icon = Icons.Rounded.AccountTree,
                        contentDescription = "Toggle Scene Outliner",
                        active = state.outlinerOpen,
                        activeColor = StudioCyan,
                        panelStyle = panelStyle,
                        onClick = { viewModel.toggleOutliner() },
                        testTag = "editor_outliner_toggle"
                    )
                }

                // Phase 4A: Compact 1-Tap Multi-Angle Camera Chips (Front • Side • Top • Persp) — zero overlap with Top HUD / Right Stack / Bottom Pill
                StudioGlassSurface(
                    panelStyle = panelStyle,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .then(topInsetModifier)
                        .padding(
                            top = if (compactRightStack) 46.dp else 52.dp,
                            start = 8.dp
                        )
                        .testTag("editor_multi_angle_camera_chips")
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val quickAngles = listOf(
                            Triple("Front", CameraPreset.FRONT, "camera_chip_front"),
                            Triple("Side", CameraPreset.RIGHT, "camera_chip_side"),
                            Triple("Top", CameraPreset.TOP, "camera_chip_top"),
                            Triple("Persp", CameraPreset.FREE, "camera_chip_persp")
                        )
                        quickAngles.forEach { (label, preset, tag) ->
                            val isActive = state.scene.viewportCamera.preset == preset
                            Surface(
                                onClick = { viewModel.setCameraPreset(preset) },
                                shape = RoundedCornerShape(7.dp),
                                color = if (isActive) StudioCyan.copy(alpha = 0.24f) else Color.Transparent,
                                border = if (isActive) BorderStroke(1.dp, StudioCyan.copy(alpha = 0.7f)) else null,
                                modifier = Modifier
                                    .height(26.dp)
                                    .testTag(tag)
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isActive) StudioCyan else TextSecondary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        Surface(
                            onClick = viewModel::toggleDirectorBar,
                            shape = RoundedCornerShape(7.dp),
                            color = if (state.directorBarOpen || state.cameraPipEnabled) KeyframeAmber.copy(alpha = 0.24f) else Color.Transparent,
                            border = if (state.directorBarOpen || state.cameraPipEnabled) BorderStroke(1.dp, KeyframeAmber.copy(alpha = 0.78f)) else null,
                            modifier = Modifier
                                .height(26.dp)
                                .testTag("editor_director_reel_toggle")
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Director",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (state.directorBarOpen || state.cameraPipEnabled) KeyframeAmber else TextSecondary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (FilamentEngineController.hasFilamentNative) {
                            val qualityPreset by FilamentViewportPreferences.qualityPreset.collectAsStateWithLifecycle()
                            val hdriPreset by FilamentViewportPreferences.hdriPreset.collectAsStateWithLifecycle()
                            Surface(
                                onClick = {
                                    val next = FilamentQualityPreset.entries[
                                        (qualityPreset.ordinal + 1) % FilamentQualityPreset.entries.size
                                    ]
                                    FilamentViewportPreferences.setQualityPreset(next)
                                },
                                shape = RoundedCornerShape(7.dp),
                                color = if (qualityPreset == FilamentQualityPreset.CINEMA) ElectricIndigo.copy(alpha = 0.30f) else Color.Transparent,
                                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .height(26.dp)
                                    .semantics { contentDescription = "Render quality preset: ${qualityPreset.label}" }
                                    .testTag("filament_quality_preset_chip")
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = qualityPreset.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioCyan,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Surface(
                                onClick = {
                                    val next = FilamentHdriPreset.entries[
                                        (hdriPreset.ordinal + 1) % FilamentHdriPreset.entries.size
                                    ]
                                    FilamentViewportPreferences.setHdriPreset(next)
                                },
                                shape = RoundedCornerShape(7.dp),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, KeyframeAmber.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .height(26.dp)
                                    .semantics { contentDescription = "HDRI environment: ${hdriPreset.label}" }
                                    .testTag("filament_hdri_preset_chip")
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = hdriPreset.shortLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = KeyframeAmber,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // Phase 6A: Collapsible Social Reel Director & Pro Realism Bar
                if (state.directorBarOpen) {
                    com.example.ui.components.DirectorReelControlsBar(
                        aspectRatioPreset = state.scene.aspectRatioPreset,
                        realismPass = state.scene.realismPass,
                        cameraPipEnabled = state.cameraPipEnabled,
                        cameraPipCorner = state.cameraPipCorner,
                        showCameraCutTrack = state.showCameraCutTrack,
                        panelStyle = panelStyle,
                        onSelectAspectPreset = viewModel::applySocialReelPreset,
                        onToggleCameraPip = viewModel::toggleCameraPip,
                        onCyclePipCorner = viewModel::cycleCameraPipCorner,
                        onToggleCameraCutTrack = viewModel::toggleCameraCutTrack,
                        onToggleSsao = { viewModel.updateRealismPass { it.copy(ssaoEnabled = !it.ssaoEnabled) } },
                        onSsaoStrengthChange = { v -> viewModel.updateRealismPass { it.copy(ssaoStrength = v) } },
                        onToggleSoftShadows = { viewModel.updateRealismPass { it.copy(softShadows = !it.softShadows) } },
                        onToggleGlassRefraction = { viewModel.updateRealismPass { it.copy(glassRefractionEnabled = !it.glassRefractionEnabled) } },
                        onClose = { viewModel.setDirectorBarOpen(false) },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .then(topInsetModifier)
                            .padding(
                                top = if (compactRightStack) 80.dp else 88.dp,
                                start = 8.dp,
                                end = 56.dp
                            )
                    )
                }

                // Clean Right-Edge Utility Mini-Stack (Zen Fullscreen, Inspector, Quick Add +, Camera Views)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .then(topInsetModifier)
                        .padding(
                            top = if (compactRightStack) 46.dp else 52.dp,
                            end = 8.dp,
                            bottom = 8.dp
                        )
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(if (compactRightStack) 4.dp else 6.dp)
                ) {
                    FloatingTopIconPill(
                        icon = Icons.Rounded.Fullscreen,
                        contentDescription = "Enter Zen Fullscreen Preview",
                        active = false,
                        activeColor = StudioCyan,
                        panelStyle = panelStyle,
                        onClick = { zenMode = true },
                        testTag = "editor_zen_toggle"
                    )

                    FloatingTopIconPill(
                        icon = Icons.Rounded.Tune,
                        contentDescription = "Toggle Inspector",
                        active = state.inspectorOpen,
                        activeColor = ElectricIndigo,
                        panelStyle = panelStyle,
                        onClick = {
                            if (state.inspectorOpen) {
                                viewModel.closeInspector()
                            } else {
                                viewModel.openInspector(state.inspectorTab)
                            }
                        },
                        testTag = "editor_inspector_toggle"
                    )

                    if (selectedNode?.mesh != null) {
                        FloatingTopIconPill(
                            icon = Icons.Rounded.AutoFixHigh,
                            contentDescription = if (state.isSculptMode) "Exit Sculpt Mode" else "Enter Sculpt Mode",
                            active = state.isSculptMode,
                            activeColor = if (state.sculptSubtract) Color(0xFFFB7185) else StudioCyan,
                            panelStyle = panelStyle,
                            onClick = { viewModel.toggleSculptMode(!state.isSculptMode) },
                            testTag = "editor_sculpt_mode_toggle"
                        )
                    }

                    // Quick Add & Studio Tools Menu (+)
                    Box {
                        FloatingTopIconPill(
                            icon = Icons.Rounded.Add,
                            contentDescription = "Add assets and studio tools",
                            active = false,
                            panelStyle = panelStyle,
                            onClick = { addMenuExpanded = true },
                            testTag = "editor_quick_add_menu"
                        )
                        DropdownMenu(
                            expanded = addMenuExpanded,
                            onDismissRequest = { addMenuExpanded = false },
                            containerColor = SurfaceElevated
                        ) {
                            DropdownMenuItem(
                                text = { Text("Choose Model / Shape", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Groups, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.CHARACTER_LIBRARY)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Full-Body Animations (166)", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Animation, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.ANIMATION_LIBRARY)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Character Control (159)", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.FaceRetouchingNatural, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.ACTION_CONTROL)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Pose Library", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Bookmarks, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.POSE_LIBRARY)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Material Library", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Palette, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.MATERIAL_LIBRARY)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Add 3D Primitive", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.AddBox, null, tint = TextPrimary) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.ADD_PRIMITIVE)
                                }
                            )
                            HorizontalDivider(color = HairlineBorder)
                            DropdownMenuItem(
                                text = { Text("Sky & Time of Day", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.WbSunny, null, tint = KeyframeAmber) },
                                onClick = {
                                    addMenuExpanded = false
                                    skyBarOpen = true
                                    smoothnessBarOpen = false
                                    viewModel.toggleMaterialStrip(false)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Extruded 3D Text", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Title, null, tint = TextPrimary) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.TEXT_3D)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Media / 3D VFX Plane", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.MovieFilter, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.MEDIA_VFX)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Timeline Audio & Lip-Sync", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.AudioFile, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.AUDIO_TRACK)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Rigid-Body Physics", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null, tint = KeyframeAmber) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.PHYSICS)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Python Script (dpy)", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Code, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openModal(EditorModalSheet.PYTHON_SCRIPT)
                                },
                                modifier = Modifier.testTag("menu_python_script")
                            )
                            DropdownMenuItem(
                                text = { Text("3D Background World", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Landscape, null, tint = TextSecondary) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openInspector(InspectorTab.WORLD)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Backdrop Plane", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Image, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.addBackdropPlane()
                                },
                                modifier = Modifier.testTag("menu_add_backdrop_plane")
                            )
                            DropdownMenuItem(
                                text = { Text("Parametric Landscape", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Landscape, null, tint = Color(0xFF10B981)) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.addParametricLandscape()
                                },
                                modifier = Modifier.testTag("add_landscape_item")
                            )
                            DropdownMenuItem(
                                text = { Text("Water Lake", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Waves, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.addWaterLake()
                                },
                                modifier = Modifier.testTag("add_water_lake_item")
                            )
                            DropdownMenuItem(
                                text = { Text("3D Cloud Cluster", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Cloud, null, tint = Color(0xFF10B981)) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.addCloudCluster()
                                },
                                modifier = Modifier.testTag("add_cloud_cluster_item")
                            )
                            DropdownMenuItem(
                                text = { Text("Volumetric Light Beam", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.WbSunny, null, tint = KeyframeAmber) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.addLightBeam()
                                },
                                modifier = Modifier.testTag("add_light_beam_item")
                            )
                            DropdownMenuItem(
                                text = { Text("Ambient Particles", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Grain, null, tint = Color(0xFFEC4899)) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.addAmbientParticles()
                                },
                                modifier = Modifier.testTag("add_particles_item")
                            )
                            DropdownMenuItem(
                                text = { Text("Lights & Cameras", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Lightbulb, null, tint = KeyframeAmber) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.openInspector(InspectorTab.LIGHT_CAM)
                                }
                            )
                            HorizontalDivider(color = HairlineBorder)
                            DropdownMenuItem(
                                text = { Text("Import 3D Model", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.FileUpload, null, tint = ElectricIndigo) },
                                onClick = {
                                    addMenuExpanded = false
                                    onImportBlenderModel()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Save Project", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Save, null, tint = StudioCyan) },
                                onClick = {
                                    addMenuExpanded = false
                                    viewModel.saveCurrentProject()
                                }
                            )
                        }
                    }

                    // Viewport Camera Presets & Overlays Pill
                    Box {
                        FloatingTopIconPill(
                            icon = Icons.Rounded.Videocam,
                            contentDescription = "Camera views and viewport overlays",
                            active = false,
                            panelStyle = panelStyle,
                            onClick = { viewportMenuExpanded = true },
                            testTag = "editor_viewport_menu"
                        )
                        DropdownMenu(
                            expanded = viewportMenuExpanded,
                            onDismissRequest = { viewportMenuExpanded = false },
                            containerColor = SurfaceElevated
                        ) {
                            listOf(
                                CameraPreset.FRONT,
                                CameraPreset.RIGHT,
                                CameraPreset.TOP,
                                CameraPreset.CAMERA_VIEW,
                                CameraPreset.FREE
                            ).forEach { preset ->
                                val active = state.scene.viewportCamera.preset == preset
                                DropdownMenuItem(
                                    text = { Text("View: ${preset.label}", color = if (active) ElectricIndigo else TextPrimary) },
                                    onClick = {
                                        viewportMenuExpanded = false
                                        viewModel.setCameraPreset(preset)
                                    }
                                )
                            }
                            HorizontalDivider(color = HairlineBorder)
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (state.scene.viewportCamera.orthographic) "Projection: Orthographic" else "Projection: Perspective",
                                        color = TextPrimary
                                    )
                                },
                                onClick = {
                                    viewportMenuExpanded = false
                                    viewModel.toggleOrthographic()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (state.showGrid) "Hide Floor Grid" else "Show Floor Grid", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.GridOn, null, tint = if (state.showGrid) ElectricIndigo else TextMuted) },
                                onClick = {
                                    viewportMenuExpanded = false
                                    viewModel.toggleGrid()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (state.showOnionSkin) "Disable Onion Skin" else "Enable Onion Skin", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Rounded.Layers, null, tint = if (state.showOnionSkin) ElectricIndigo else TextMuted) },
                                onClick = {
                                    viewportMenuExpanded = false
                                    viewModel.toggleOnionSkin()
                                }
                            )
                        }
                    }
                }

            // Phase E: Clean 4-Icon Vertical Left Selection Mode Rail (Object / Face / Edge / Vertex)
            val activeSelectionMode = when {
                state.editorMode != EditorMode.EDIT -> com.example.viewmodel.ViewportSelectionMode.OBJECT
                state.editSubMode == EditSubMode.FACE -> com.example.viewmodel.ViewportSelectionMode.FACE
                state.editSubMode == EditSubMode.EDGE -> com.example.viewmodel.ViewportSelectionMode.EDGE
                else -> com.example.viewmodel.ViewportSelectionMode.VERTEX
            }
            if (!zenMode && selectedNode?.mesh != null) {
                ViewportLeftSelectionModeRail(
                    activeMode = activeSelectionMode,
                    onSelectMode = viewModel::setViewportSelectionMode,
                    panelStyle = panelStyle,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                )
            }

            // Floating Undo / Redo tucked cleanly at viewport bottom-left (right of docked rail, above timeline)
            if (!hasBottomDrawer) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 10.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    StudioGlassSurface(
                        panelStyle = panelStyle,
                        shape = RoundedCornerShape(10.dp),
                        onClick = { if (state.canUndo) viewModel.undo() },
                        modifier = Modifier.size(36.dp).testTag("floating_undo_button")
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Undo",
                                tint = if (state.canUndo) TextPrimary else TextMuted.copy(alpha = 0.4f),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                    StudioGlassSurface(
                        panelStyle = panelStyle,
                        shape = RoundedCornerShape(10.dp),
                        onClick = { if (state.canRedo) viewModel.redo() },
                        modifier = Modifier.size(36.dp).testTag("floating_redo_button")
                    ) {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Redo,
                                contentDescription = "Redo",
                                tint = if (state.canRedo) TextPrimary else TextMuted.copy(alpha = 0.4f),
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }

            // Non-overlapping Bottom-Right / Bottom-Center Selected Node Name Pill + X / Y / Z Coordinate Pill
            val showCoordPill = selectedNode != null && !hasBottomDrawer && state.transformTool != TransformTool.SELECT
            if (selectedNode != null && !hasBottomDrawer) {
                var renameDialogOpen by remember(selectedNode.id) { mutableStateOf(false) }
                var draftName by remember(selectedNode.id, selectedNode.name) { mutableStateOf(selectedNode.name) }
                val liveTransform = evaluatedSelectedTransform ?: selectedNode.transform

                val selectedNamePill: @Composable (Modifier) -> Unit = { pillModifier ->
                    StudioGlassSurface(
                        panelStyle = panelStyle,
                        shape = RoundedCornerShape(999.dp),
                        onClick = {
                            draftName = selectedNode.name
                            renameDialogOpen = true
                        },
                        modifier = pillModifier.testTag("viewport_selected_name_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Edit,
                                contentDescription = "Rename ${selectedNode.name}",
                                tint = TextSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = selectedNode.name,
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 150.dp)
                            )
                        }
                    }
                }

                if (isWideBottomHud) {
                    // Wide Landscape/Tablet: plenty of horizontal space for BottomCenter name pill + BottomEnd coordinate pill
                    selectedNamePill(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                    )
                    if (showCoordPill) {
                        FloatingTransformCoordinatePill(
                            transform = liveTransform,
                            tool = state.transformTool,
                            onUpdateTransform = viewModel::updateSelectedTransform,
                            activeDragAxis = activeDragAxis,
                            panelStyle = panelStyle,
                            compact = false,
                            onBeginTransformUndo = viewModel::beginGestureUndoSnapshot,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(
                                    end = if (compactRightStack) 52.dp else 8.dp,
                                    bottom = 8.dp
                                )
                        )
                    }
                } else {
                    // Portrait / Compact width: stack selected name pill cleanly 6dp ABOVE the MOV/ROT/SCL readout so ZERO overlap occurs!
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(
                                end = if (compactRightStack) 52.dp else 8.dp,
                                bottom = 8.dp
                            ),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        selectedNamePill(Modifier)
                        if (showCoordPill) {
                            FloatingTransformCoordinatePill(
                                transform = liveTransform,
                                tool = state.transformTool,
                                onUpdateTransform = viewModel::updateSelectedTransform,
                                activeDragAxis = activeDragAxis,
                                panelStyle = panelStyle,
                                compact = isNarrow,
                                onBeginTransformUndo = viewModel::beginGestureUndoSnapshot
                            )
                        }
                    }
                }

                if (renameDialogOpen) {
                    AlertDialog(
                        onDismissRequest = { renameDialogOpen = false },
                        containerColor = PanelNearBlack,
                        title = { Text("Rename Object", color = TextPrimary) },
                        text = {
                            OutlinedTextField(
                                value = draftName,
                                onValueChange = { draftName = it },
                                singleLine = true,
                                label = { Text("Object Name") }
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                val cleaned = draftName.trim()
                                if (cleaned.isNotEmpty()) viewModel.renameNode(selectedNode.id, cleaned)
                                renameDialogOpen = false
                            }) { Text("Rename") }
                        },
                        dismissButton = {
                            TextButton(onClick = { renameDialogOpen = false }) { Text("Cancel") }
                        }
                    )
                }
            }

            // Pro-Studio Gesture Hint & Live Axis Readout Pill (isolated leaf composable — zero EditorScreen recomposition)
            ViewportGestureHintOverlay(
                hintProvider = { gestureHintState.value },
                hasBottomDrawer = hasBottomDrawer,
                evaluatedTransform = evaluatedSelectedTransform,
                activeDragAxis = activeDragAxis,
                transformTool = state.transformTool,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (!isWideBottomHud && showCoordPill) 96.dp else 52.dp)
            )

            // Floating Sculpt Dock (zero blur, StudioProSlider, 8 brushes, XYZ symmetry, Subdivide)
            if (state.isSculptMode && selectedNode?.mesh != null && !zenMode) {
                FloatingSculptDock(
                    activeBrush = state.activeSculptBrush,
                    radius = state.sculptRadius,
                    strength = state.sculptStrength,
                    subtract = state.sculptSubtract,
                    mirrorX = state.sculptMirrorX,
                    mirrorY = state.sculptMirrorY,
                    mirrorZ = state.sculptMirrorZ,
                    vertexCount = selectedNode.mesh.vertexCount,
                    onSelectBrush = viewModel::setSculptBrush,
                    onRadiusChange = viewModel::setSculptRadius,
                    onStrengthChange = viewModel::setSculptStrength,
                    onToggleSubtract = viewModel::setSculptSubtract,
                    onToggleSymmetry = viewModel::setSculptSymmetry,
                    onSubdivide = viewModel::subdivideSelectedForSculpt,
                    onClose = { viewModel.toggleSculptMode(false) },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }

            // Non-Blocking Bottom Modeling Strip with inline rename pill + contextual Object/Face/Edge/Vertex actions
            if (state.editorMode == EditorMode.EDIT && !state.materialStripOpen && !smoothnessBarOpen && !skyBarOpen && !state.isSculptMode) {
                ModelingBottomActionStrip(
                    activeTool = state.transformTool,
                    selectionMode = activeSelectionMode,
                    nodeName = selectedNode?.name,
                    nodeVisible = selectedNode?.visible ?: true,
                    onRenameNode = { newName ->
                        state.selectedNodeId?.let { id -> viewModel.renameNode(id, newName) }
                    },
                    onSelectTool = viewModel::setTransformTool,
                    onOpenSmoothness = { smoothnessBarOpen = true },
                    onExtrude = { viewModel.extrudeSelectedFace() },
                    onInset = { viewModel.insetSelectedFace() },
                    onBevel = viewModel::bevelSelectedMesh,
                    onMirrorX = { viewModel.applyMirrorWeldOnSelected("X", 0.002f) },
                    onSubdivide = { viewModel.applySubdivideSmoothOnSelected(1) },
                    onSolidify = { viewModel.applySolidifyOnSelected(0.025f, 0f) },
                    onLoopCut = { viewModel.applyMeshEditOpOnSelected(com.example.engine.model.MeshEditOpKind.LOOP_CUT, 0f) },
                    onDissolve = {
                        viewModel.applyDeformAndCleanOnSelected(
                            op = com.example.engine.model.ModelingSubOp.DISSOLVE
                        )
                    },
                    onLineCut = {
                        viewModel.applyDeformAndCleanOnSelected(
                            axis = "Y",
                            op = com.example.engine.model.ModelingSubOp.LINE_CUT
                        )
                    },
                    onOpenModifiers = { viewModel.openInspector(InspectorTab.MODEL) },
                    onOpenMaterial = {
                        skyBarOpen = false
                        smoothnessBarOpen = false
                        viewModel.toggleMaterialStrip(true)
                    },
                    onCopyNode = { viewModel.duplicateSelectedNode() },
                    onToggleVisibility = {
                        selectedNode?.let { viewModel.toggleNodeVisibility(it.id) }
                    },
                    onDeleteNode = { viewModel.deleteSelectedNode() },
                    onOpenGroup = { viewModel.openModal(EditorModalSheet.GROUP_PIVOT) },
                    onOpenRigging = {
                        viewModel.setEditorMode(EditorMode.POSE)
                        if (!state.ikEnabled) viewModel.toggleIkMode()
                        viewModel.openInspector(InspectorTab.RIG)
                    },
                    onOpenExport = { viewModel.openModal(EditorModalSheet.EXPORT) },
                    onExitEditMode = { viewModel.setEditorMode(EditorMode.OBJECT) },
                    panelStyle = panelStyle,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }

            // Non-Blocking Bottom Smoothness Crease Slider Bar
            if (smoothnessBarOpen && selectedNode != null) {
                InlineSmoothnessSliderBar(
                    smoothnessAngle = selectedNode.material.smoothnessAngle,
                    nodeName = selectedNode.name,
                    onChangeSmoothness = viewModel::applyMeshSmoothnessToSelected,
                    onClose = { smoothnessBarOpen = false },
                    panelStyle = panelStyle,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }

            // Non-Blocking Bottom Live Sky Time-of-Day & Sun Angle Quick Bar
            if (skyBarOpen) {
                InlineSkyQuickBar(
                    config = state.scene.skyConfig,
                    onSelectPreset = viewModel::applySkyEnvironmentPreset,
                    onUpdateTimeOfDay = viewModel::updateSkyTimeOfDay,
                    onUpdateConfig = viewModel::updateSkyEnvironmentConfig,
                    onOpenFullSkySheet = {
                        skyBarOpen = false
                        viewModel.openModal(EditorModalSheet.SKY_ENVIRONMENT)
                    },
                    onClose = { skyBarOpen = false },
                    panelStyle = panelStyle,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }

            // Floating Bottom Material Swatch & PBR Strip
            if (state.materialStripOpen && selectedNode != null) {
                MaterialStripPanel(
                    material = selectedNode.material,
                    nodeName = selectedNode.name,
                    savedMaterials = savedMaterials,
                    sceneTexturePaths = sceneTexturePaths,
                    onUpdateMaterial = viewModel::updateSelectedMaterial,
                    onPickTextureSlot = onPickPbrTexture,
                    onApplyTexturePath = viewModel::applySceneTexturePathToSelected,
                    onApplySavedMaterial = viewModel::applySavedMaterial,
                    onSaveNewMaterial = { name -> viewModel.saveCurrentMaterialToLibrary(name) },
                    onDeleteSavedMaterial = viewModel::deleteSavedMaterial,
                    onOpenMaterialLibrary = { viewModel.openModal(EditorModalSheet.MATERIAL_LIBRARY) },
                    onClose = { viewModel.toggleMaterialStrip(false) },
                    panelStyle = panelStyle,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                )
            }

            }
        }
    }

    val outlinerDockPane: @Composable (Boolean) -> Unit = { isPortraitDocked ->
        SceneOutlinerPanel(
            scene = state.scene,
            selectedNodeId = state.selectedNodeId,
            multiSelectedNodeIds = state.multiSelectedNodeIds,
            onSelectNode = { nId, bId -> viewModel.selectNode(nId, bId) },
            onToggleMultiSelect = viewModel::toggleNodeMultiSelect,
            onToggleVisibility = viewModel::toggleNodeVisibility,
            onRenameNode = viewModel::renameNode,
            onAttachToBone = viewModel::attachNodeToBone,
            onDetachFromParent = viewModel::detachNodeFromParent,
            onGroupSelected = { viewModel.openModal(EditorModalSheet.GROUP_PIVOT) },
            onBatchToggleVisibility = viewModel::toggleMultiSelectedVisibility,
            onBatchDeleteSelected = viewModel::deleteMultiSelectedNodes,
            onToggleLayerVisibility = viewModel::toggleLayerVisibility,
            onToggleLayerRender = viewModel::toggleCollectionRenderEnabled,
            onToggleNodeRender = viewModel::toggleNodeRenderEnabled,
            onMoveNodeToCollection = viewModel::moveNodeToCollection,
            onCreateCollection = viewModel::createNamedCollection,
            customCollections = state.customCollections,
            onClearLayer = viewModel::clearLayer,
            onDuplicateSelectedLinked = { viewModel.duplicateSelectedNodeLinked() },
            onClose = { viewModel.toggleOutliner(false) },
            panelStyle = panelStyle,
            isPortraitDocked = isPortraitDocked,
            isCompactHeight = compactPortraitPanel,
            onToggleCompactHeight = if (isPortraitDocked) {
                { compactPortraitPanel = !compactPortraitPanel }
            } else {
                null
            }
        )
    }

    val inspectorDockPane: @Composable (Boolean) -> Unit = { isPortraitDocked ->
        StudioInspectorPanel(
            state = state,
            onSelectTab = viewModel::openInspector,
            onClose = viewModel::closeInspector,
            onSelectNode = { viewModel.selectNode(it) },
            onSetParent = viewModel::setNodeParent,
            onFocusSelected = viewModel::focusSelectedObject,
            onDuplicateSelected = viewModel::duplicateSelectedNode,
            onDeleteSelected = viewModel::deleteSelectedNode,
            onApplyBackdrop = viewModel::applyBackdropAnd3DSet,
            onToggleOnionSkin = viewModel::toggleOnionSkin,
            onToggleSafeFrame = viewModel::toggleSafeFrame,
            onToggleTurntable = viewModel::toggleTurntable,
            onUpdateTransform = viewModel::updateSelectedTransform,
            onAddPrimitive = viewModel::addPrimitive,
            onSetEditorMode = viewModel::setEditorMode,
            onSetEditSubMode = viewModel::setEditSubMode,
            onCycleEditElement = viewModel::cycleSelectedEditElement,
            onEditSubDelta = viewModel::applyEditSubElementDelta,
            onExtrudeFace = { viewModel.extrudeSelectedFace() },
            onInsetFace = { viewModel.insetSelectedFace() },
            onBevelMesh = viewModel::bevelSelectedMesh,
            onSubdivideMesh = viewModel::subdivideSelectedMesh,
            onUpdateMaterial = viewModel::updateSelectedMaterial,
            onApplySkinPreset = viewModel::applySkinPresetToSelected,
            onPickPbrTexture = onPickPbrTexture,
            onClearPbrTexture = viewModel::clearPbrTextureSlot,
            onOpenMaterialLibrary = { viewModel.openModal(EditorModalSheet.MATERIAL_LIBRARY) },
            onAddLight = viewModel::addLight,
            onUpdateLight = viewModel::updateSelectedLight,
            onAddCamera = viewModel::addCamera,
            onUpdateCamera = viewModel::updateSelectedCamera,
            onAttachHumanoidRig = viewModel::attachHumanoidRigToSelected,
            onSelectBone = viewModel::selectBone,
            onAddChildBone = viewModel::addChildBone,
            onRenameBone = viewModel::renameSelectedBone,
            onDeleteBone = viewModel::deleteSelectedBone,
            onUpdateBonePose = viewModel::updateSelectedBonePose,
            onResetPose = viewModel::resetSelectedSkeletonPose,
            onAutoBindWeights = viewModel::autoBindSelectedMesh,
            onToggleIkMode = viewModel::toggleIkMode,
            onSelectIkLimb = { limb -> viewModel.selectIkLimb(state.selectedNodeId, limb) },
            onNudgeIkTarget = viewModel::nudgeSelectedIkTarget,
            onSetIkPoleAngle = viewModel::setIkPoleAngle,
            onToggleFootPin = viewModel::toggleFootPin,
            onKeyIkLimb = viewModel::keyframeSelectedIkLimb,
            onMirrorPose = { viewModel.mirrorSelectedPose(insertKeyframes = false) },
            onOpenPoseLibrary = { viewModel.openModal(EditorModalSheet.POSE_LIBRARY) },
            onUpdateCameraCinematic = { nodeId, targetId, clearTarget, aimHeight, follow, shakePreset, shakeIntensity, dutchRoll ->
                viewModel.updateCameraCinematicSettings(
                    nodeId = nodeId,
                    lookAtTargetNodeId = targetId,
                    clearLookAtTarget = clearTarget,
                    lookAtHeightOffset = aimHeight,
                    followTargetOffset = follow,
                    shakePreset = shakePreset,
                    shakeIntensity = shakeIntensity,
                    dutchRollDeg = dutchRoll
                )
            },
            onAddCameraCutAtCurrentFrame = viewModel::addCameraCutAtCurrentFrame,
            onRemoveCameraCut = viewModel::removeCameraCut,
            onAddCinematicCamera = viewModel::addCinematicCameraNode,
            onBeginTransformUndo = viewModel::beginGestureUndoSnapshot,
            onUpdateSkyConfig = viewModel::updateSkyEnvironmentConfig,
            onPickSkyPanorama = launchSkyPanoramaPicker,
            onClearSkyPanorama = viewModel::clearSkyPanorama,
            onSetCastShadow = viewModel::setSelectedCastShadow,
            onSetWetness = viewModel::setSelectedWetness,
            onSetLightMask = viewModel::setSelectedLightMask,
            onSetPivot = { mode -> viewModel.recenterSelectedPivot(mode) },
            onDuplicateLinked = { viewModel.duplicateSelectedNodeLinked() },
            onUpdateLandscape = { cfg -> viewModel.updateSelectedLandscape(cfg) },
            onPaintTerrainBiomes = { snow, cliff, sea -> viewModel.paintSelectedTerrainBiomes(snow, cliff, sea) },
            onUpdateCloudCluster = { cfg -> viewModel.updateSelectedCloudCluster(cfg) },
            onUpdateLightBeam = { beam -> viewModel.updateSelectedLightBeam(beam) },
            onUpdateAmbientParticles = { data -> viewModel.updateSelectedAmbientParticles(data) },
            onUpdateProceduralMotion = { cfg -> viewModel.updateSelectedProceduralMotion(cfg) },
            onApplyWeatherPreset = { preset -> viewModel.applyWeatherPreset(preset) },
            onUpdateWeatherIntensity = { intensity -> viewModel.updateWeatherIntensity(intensity) },
            onImportHeightmap = launchHeightmapPicker,
            onCarveTerrainPath = { w, d, smooth, seed -> viewModel.carveSelectedTerrainPath(w, d, smooth, seed) },
            onScatterOnTerrain = { srcId, cnt, minH, maxH, maxSlope, align ->
                viewModel.scatterOnSelectedTerrain(
                    sourceNodeId = srcId,
                    count = cnt,
                    minHeight = minH,
                    maxHeight = maxH,
                    maxSlopeDeg = maxSlope,
                    alignToNormal = align
                )
            },
            onSnapToTerrain = { viewModel.snapSelectedNodeToTerrain(alignSlope = false) },
            onSetCullDistance = { dist -> viewModel.setSelectedNodeCullDistance(dist) },
            onFitAutoRig = viewModel::fitAutoRigSkeleton,
            onBindSkinGvb = { viewModel.bindSelectedSkinGvb() },
            onToggleDualQuaternion = viewModel::setSelectedDualQuaternionSkinning,
            onAttachToBone = viewModel::attachSelectedToBone,
            onDetachFromBone = viewModel::detachSelectedFromBone,
            onApplyBoneWave = viewModel::applyCreatureBoneWave,
            onApplyWingFlap = viewModel::applyCreatureWingFlap,
            onApplyQuadrupedWalk = viewModel::applyCreatureQuadrupedWalk,
            onMatchRealHeight = viewModel::setSelectedRealHeight,
            onScatterFoliageOnMesh = { srcId, cnt, mode ->
                viewModel.scatterFoliageOnSelectedMesh(sourceNodeId = srcId, count = cnt, mode = mode)
            },
            onAddHangingVines = { cnt -> viewModel.addHangingVinesToSelected(count = cnt) },
            onUpdateWater = viewModel::updateSelectedWaterProperties,
            onLoadReferenceImage = launchReferenceImagePicker,
            onSetReferenceMode = viewModel::setReferenceImageMode,
            onSetReferenceOpacity = viewModel::setReferenceImageOpacity,
            onToggleReferenceVisible = viewModel::toggleReferenceImageVisible,
            onClearReferenceImage = viewModel::clearReferenceImage,
            onSetLocomotionStyle = viewModel::setSelectedLocomotionStyle,
            onWalkToTarget = viewModel::walkSelectedToTarget,
            onInteractWithObject = viewModel::interactSelectedWithProp,
            onChoreographDuel = viewModel::choreographDuelWithSelected,
            onChoreographCrowdSurround = viewModel::choreographCrowdSurroundSelected,
            onUpdateToonShader = viewModel::updateSelectedToonShader,
            onCreateHairStrand = viewModel::createHairOnSelected,
            onFitAndTransferOutfit = viewModel::fitAndTransferSelectedOutfit,
            onAddSpringBone = viewModel::addSpringBoneToSelected,
            onRemoveSpringBone = viewModel::removeSpringBoneFromSelected,
            onSetFacialExpression = viewModel::setSelectedFacialExpression,
            onApplySculptStroke = viewModel::applySymmetrySculptOnSelected,
            onUpdateColorGrading = viewModel::updateColorGrading,
            onSolveIkTarget = { chain, target -> viewModel.applyScriptableIk(chain, target, recordUndo = true) },
            onLiveSolveIkTarget = { chain, target -> viewModel.applyScriptableIk(chain, target, recordUndo = false) },
            onPinLimb = { chain, pinWorld -> viewModel.applyLimbPin(chain, pinWorld) },
            onClearLimbPin = viewModel::clearLimbPin,
            onGenerateInbetween = { style, arc -> viewModel.applyMotionInbetween(style = style, arcHeight = arc) },
            onVerifyRig = viewModel::verifySelectedRig,
            onUpdateProceduralHdri = viewModel::updateProceduralHdri,
            onApplyStudioLookdev = viewModel::applyStudioLookdevPreset,
            onAutoFitNode = viewModel::autoFitSelectedNode,
            onApplyModularPreset = viewModel::applyModularPresetRig,
            onPlaceRigLandmarks = { chinY, neckY, hipY, ankleY, mirror ->
                viewModel.placeRigLandmarksOnSelected(
                    chinY = chinY,
                    neckY = neckY,
                    hipY = hipY,
                    ankleY = ankleY,
                    mirror = mirror
                )
            },
            onToggleReferenceEdit = viewModel::toggleReferenceEditMode,
            onNudgeReferenceBone = viewModel::nudgeSelectedReferenceBone,
            onMatchRebuildRig = viewModel::matchAndRebuildSelectedRig,
            onAddModularLimb = viewModel::addModularLimbOnSelected,
            onSetThreeBoneIkInfluence = viewModel::setThreeBoneIkInfluence,
            onSolveThreeBoneIk = { limbName, targetWorld, influence ->
                viewModel.solve3BoneIkOnSelected(
                    limbName = limbName,
                    targetWorld = targetWorld,
                    influence = influence,
                    recordUndo = true
                )
            },
            onSmartBindRig = viewModel::smartBindSelectedRig,
            onSmoothWeights = viewModel::smoothSelectedSkinWeights,
            onToggleFacialRig = viewModel::toggleSelectedFacialRig,
            onSelectBoneFromPicker = viewModel::selectBoneFromTouchPicker,
            onSelectRigWizardStep = viewModel::setRigWizardStep,
            onSetRigJointPlacementMode = viewModel::setRigJointPlacementMode,
            onSetRigWizardSymmetry = viewModel::setRigWizardSymmetry,
            onSnapRigJoint = viewModel::snapRigJointOnSelected,
            onMirrorRigBodyJoints = viewModel::mirrorRigBodyJointsOnSelected,
            onRigHandFingers = viewModel::rigHandFingersOnSelected,
            onApplyCalibratePreviewMotion = viewModel::applyCalibratePreviewMotion,
            onSetPoseOffsetBodyPart = viewModel::setPoseOffsetBodyPart,
            onSetPoseOffsetMirror = viewModel::setPoseOffsetMirror,
            onCalibratePoseOffset = viewModel::calibratePoseOffsetOnSelected,
            onResetPoseOffset = viewModel::resetPoseOffsetOnSelected,
            onResetAllPoseOffsets = viewModel::resetAllPoseOffsetsOnSelected,
            onUpdateWeightPaintConfig = viewModel::updateWeightPaintConfig,
            onSetWeightHeatmapEnabled = viewModel::setWeightHeatmapModeOnSelected,
            onApplyWeightBrushAtActiveJoint = {
                val target = selectedNode ?: state.scene.nodes.firstOrNull { it.skeleton != null }
                val skel = target?.skeleton
                val bId = state.weightPaintConfig.activeBoneId ?: state.selectedBoneId ?: skel?.bones?.firstOrNull()?.id
                val jointCenter = if (skel != null && bId != null) {
                    skel.computeWorldJointPositions()[bId]?.let { (h, t) -> (h + t) * 0.5f } ?: Vec3.ZERO
                } else Vec3.ZERO
                viewModel.paintBoneWeightOnSelected(
                    centerLocal = jointCenter,
                    dragDir = Vec3(0f, 1f, 0f),
                    strokeStartLocal = jointCenter - Vec3(0f, state.weightPaintConfig.radius, 0f),
                    recordUndo = true
                )
            },
            phaseD2Actions = phaseD2Actions,
            phaseEActions = phaseEActions,
            stagePbrKitActions = stagePbrKitActions,
            panelStyle = panelStyle,
            isPortraitDocked = isPortraitDocked,
            isCompactHeight = compactPortraitPanel,
            onToggleCompactHeight = if (isPortraitDocked) {
                { compactPortraitPanel = !compactPortraitPanel }
            } else {
                null
            }
        )
    }

    val timelinePane: @Composable (Boolean) -> Unit = { hidePlay ->
        BottomTimelinePanel(
            scene = state.scene,
            selectedNodeId = state.selectedNodeId,
            selectedKeyframeId = state.selectedKeyframeId,
            hasCopiedKeyframe = state.copiedKeyframe != null,
            onTogglePlay = viewModel::togglePlayback,
            onScrubFrame = viewModel::scrubToFrame,
            onStepFrame = viewModel::stepFrame,
            onToggleLoop = viewModel::toggleLoop,
            onToggleAutoKey = viewModel::toggleAutoKey,
            onInsertKeyframe = viewModel::insertKeyframeAtCurrentFrame,
            onSelectKeyframe = viewModel::selectKeyframe,
            onDuplicateKeyframe = { viewModel.duplicateSelectedKeyframe() },
            onCopyKeyframe = viewModel::copySelectedKeyframe,
            onPasteKeyframe = viewModel::pasteKeyframeAtPlayhead,
            onDeleteKeyframe = viewModel::deleteSelectedKeyframe,
            onMoveSelectedKeyframe = viewModel::moveSelectedKeyframe,
            onUpdateKeyframeInterpolation = viewModel::updateSelectedKeyframeInterpolation,
            onSetKeyframeEasing = viewModel::setSelectedKeyframeEasing,
            onSetKeyframeBezier = viewModel::setSelectedKeyframeBezier,
            onUpdateOnionSkin = viewModel::updateOnionSkin,
            onOpenPoseLibrary = { viewModel.openModal(EditorModalSheet.POSE_LIBRARY) },
            onOpenControl = { viewModel.openModal(EditorModalSheet.ACTION_CONTROL) },
            onOpenAnimations = { viewModel.openModal(EditorModalSheet.ANIMATION_LIBRARY) },
            onToggleTrackVisibility = viewModel::toggleTrackVisibility,
            onToggleTrackLock = viewModel::toggleTrackLock,
            onSelectNode = { viewModel.selectNode(it) },
            onUpdateClip = viewModel::updateClip,
            onDeleteClip = viewModel::deleteClip,
            onZoomTimeline = viewModel::adjustTimelineZoom,
            onSetTimelineDurationSeconds = { sec -> viewModel.setTimelineDurationSeconds(sec) },
            onRenameSelectedNode = { newName ->
                state.selectedNodeId?.let { id -> viewModel.renameNode(id, newName) }
            },
            hidePlayButton = hidePlay,
            panelStyle = panelStyle,
            playbackFrameFlow = viewModel.playbackFrameFlow,
            onScrubPreviewFrame = viewModel::scrubPreviewFrame,
            onCommitScrubFrame = viewModel::commitPlaybackFrame,
            showCameraCutTrack = state.showCameraCutTrack,
            onJumpToCameraCut = viewModel::jumpToCameraCut
        )
    }

    // Adaptive Non-Blocking Pro Studio Shell:
    // - Zen Fullscreen Mode: 100% pure live 3D Viewport + floating Exit pill
    // - Landscape (Studio Pro): Left Slim/Labeled Rail + Center 68% LIVE Viewport + Right 32% Docked Inspector + Bottom Timeline
    // - Portrait (1-Hand Split): Top 56% (or 64% Compact) LIVE Viewport + Bottom 44% (or 36% Compact) Docked Inspector (0% overlap!)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(CharcoalCanvas)
    ) {
        val activeSidePanel = state.inspectorOpen || state.outlinerOpen
        val layoutSpec = AdaptiveViewportLayoutSpec.compute(
            widthDp = maxWidth.value,
            heightDp = maxHeight.value,
            panelOpen = activeSidePanel,
            compactPortraitPanel = compactPortraitPanel,
            zenMode = zenMode,
            railStyle = settings.railStyle
        )
        val railWidth = layoutSpec.railWidthDp.dp

        val dockedRail: @Composable () -> Unit = {
            DockedLeftStudioRail(
                state = state,
                selectedNode = selectedNode,
                skyBarOpen = skyBarOpen,
                smoothnessBarOpen = smoothnessBarOpen,
                railWidth = railWidth,
                showLabels = layoutSpec.showRailLabels,
                panelStyle = panelStyle,
                hideStatusBar = hideStatusBar,
                showBottomPlayCorner = layoutSpec.isLandscape,
                playbackFrameFlow = viewModel.playbackFrameFlow,
                timelineFps = tl.fps,
                isPlaying = isPlaying,
                onTogglePlay = viewModel::togglePlayback,
                onExitToHub = viewModel::exitEditorToHub,
                onDeselect = {
                    smoothnessBarOpen = false
                    viewModel.deselectAll()
                },
                onOpenModal = viewModel::openModal,
                onToggleSkyBar = {
                    skyBarOpen = !skyBarOpen
                    smoothnessBarOpen = false
                    viewModel.toggleMaterialStrip(false)
                },
                onAddCamera = viewModel::addCamera,
                onAddPointLight = { viewModel.addLight(LightType.POINT) },
                onSelectTool = { tool ->
                    viewModel.setEditorMode(EditorMode.OBJECT)
                    viewModel.setTransformTool(tool)
                },
                onToggleMaterial = {
                    skyBarOpen = false
                    smoothnessBarOpen = false
                    viewModel.toggleMaterialStrip()
                },
                onToggleSmoothness = {
                    smoothnessBarOpen = !smoothnessBarOpen
                    skyBarOpen = false
                    viewModel.toggleMaterialStrip(false)
                },
                onDuplicate = viewModel::duplicateSelectedNode,
                onToggleVisibility = { selectedNode?.let { viewModel.toggleNodeVisibility(it.id) } },
                onDelete = viewModel::deleteSelectedNode,
                onToggleModelingMode = {
                    smoothnessBarOpen = false
                    skyBarOpen = false
                    viewModel.toggleMaterialStrip(false)
                    viewModel.setEditorMode(
                        if (state.editorMode == EditorMode.EDIT) EditorMode.OBJECT else EditorMode.EDIT
                    )
                },
                onExitModelingMode = { viewModel.setEditorMode(EditorMode.OBJECT) },
                onSelectEditSubMode = viewModel::setEditSubMode,
                onToggleRigIk = {
                    if (state.editorMode != EditorMode.POSE) {
                        viewModel.setEditorMode(EditorMode.POSE)
                        if (!state.ikEnabled) viewModel.toggleIkMode()
                        viewModel.openInspector(InspectorTab.RIG)
                    } else {
                        viewModel.toggleIkMode()
                    }
                },
                onFocusCamera = {
                    viewModel.setCameraPreset(CameraPreset.FREE)
                    viewModel.focusSelectedObject()
                }
            )
        }

        when {
            layoutSpec.isZenMode -> {
                viewportPane(Modifier.fillMaxSize())
            }
            layoutSpec.isLandscape -> {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .displayCutoutPadding()
                ) {
                    dockedRail()
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(HairlineBorder)
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            viewportPane(
                                Modifier
                                    .weight(layoutSpec.viewportFraction)
                                    .fillMaxHeight()
                            )
                            if (layoutSpec.isPanelOpen) {
                                Box(
                                    modifier = Modifier
                                        .weight(layoutSpec.panelFraction)
                                        .fillMaxHeight()
                                        .then(if (hideStatusBar) Modifier else Modifier.statusBarsPadding())
                                ) {
                                    if (state.inspectorOpen) {
                                        inspectorDockPane(false)
                                    } else if (state.outlinerOpen) {
                                        outlinerDockPane(false)
                                    }
                                }
                            }
                        }
                        timelinePane(true)
                    }
                }
            }
            else -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .weight(if (layoutSpec.isPanelOpen) layoutSpec.viewportFraction else 1f)
                            .fillMaxWidth()
                    ) {
                        dockedRail()
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(HairlineBorder)
                        )
                        viewportPane(Modifier.weight(1f).fillMaxHeight())
                    }
                    if (layoutSpec.isPanelOpen) {
                        Box(
                            modifier = Modifier
                                .weight(layoutSpec.panelFraction)
                                .fillMaxWidth()
                                .navigationBarsPadding()
                        ) {
                            if (state.inspectorOpen) {
                                inspectorDockPane(true)
                            } else if (state.outlinerOpen) {
                                outlinerDockPane(true)
                            }
                        }
                    } else {
                        timelinePane(false)
                    }
                }
            }
        }

        // Full-Page Render Setup & 3D Export overlay (covers viewport cleanly without destroying GL state)
        if (state.activeModal == EditorModalSheet.EXPORT) {
            ExportStudioDialog(
                state = state.exportState,
                totalFrames = state.scene.timeline.totalFrames,
                onUpdateConfig = viewModel::updateExportConfig,
                onUpdateProSettings = viewModel::updateExportProSettings,
                onStartExport = viewModel::startExport,
                onCancelExport = viewModel::cancelExport,
                onDismiss = viewModel::closeModal,
                panelStyle = panelStyle,
                aspectRatioPreset = state.scene.aspectRatioPreset,
                onSelectAspectRatio = viewModel::setAspectRatioPreset,
                onSetTimelineDurationSeconds = { sec -> viewModel.setTimelineDurationSeconds(sec) },
                hideStatusBar = hideStatusBar
            )
        }

        // Full-Page Offline Studio Material Vault (64+ Procedural PBR + Saved Library + Detail Inspector)
        if (state.activeModal == EditorModalSheet.MATERIAL_LIBRARY) {
            val vaultTargetNode = resolveVaultTargetMeshNode(selectedNode, state.scene.nodes)
            StudioMaterialVaultScreen(
                selectedNodeName = vaultTargetNode?.name,
                selectedNodeMaterial = vaultTargetNode?.material,
                meshNodes = state.scene.nodes,
                onSelectTargetNode = viewModel::selectNode,
                savedMaterials = savedMaterials,
                hideStatusBar = hideStatusBar,
                onApplyVaultMaterial = { mat, label -> viewModel.applyVaultMaterialToSelected(mat, label) },
                onApplySavedMaterial = viewModel::applySavedMaterial,
                onSaveCurrentMaterial = viewModel::saveCurrentMaterialToLibrary,
                onDeleteSavedMaterial = viewModel::deleteSavedMaterial,
                onPickPbrTexture = onPickPbrTexture,
                onDismiss = viewModel::closeModal
            )
        }
    }

    // Editor Modal Sheets
    when (state.activeModal) {
        EditorModalSheet.ACTION_CONTROL -> {
            LaunchedEffect(Unit) { viewModel.beginModularControlPreview() }
            val initialControl = remember(state.selectedNodeId) {
                viewModel.getActiveModularSelectionForSelected()
            }
            var livePreviewEnabled by remember { mutableStateOf(false) }
            val targetName = selectedNode?.name
                ?: state.scene.nodes.firstOrNull { it.skeleton != null }?.name
                ?: state.scene.nodes.firstOrNull { it.mesh != null }?.name
            ModalBottomSheet(
                onDismissRequest = { viewModel.cancelModularControlPreview() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                scrimColor = if (livePreviewEnabled) Color.Transparent else Color(0x99000000),
                dragHandle = null
            ) {
                StudioGlassSheetContainer(
                    panelStyle = panelStyle,
                    showDragHandle = false,
                    modifier = Modifier.fillMaxHeight(if (livePreviewEnabled) 0.54f else 0.92f)
                ) {
                    ActionControlSheet(
                        targetCharacterName = targetName,
                        initialSelection = initialControl,
                        onApplyChanges = viewModel::applyModularControlSelection,
                        onDismiss = viewModel::cancelModularControlPreview,
                        livePreviewEnabled = livePreviewEnabled,
                        onLivePreviewToggle = { enabled ->
                            livePreviewEnabled = enabled
                            if (!enabled) viewModel.revertModularControlPreview()
                        },
                        onPreviewSelection = viewModel::updateModularControlPreview
                    )
                }
            }
        }
        EditorModalSheet.CHARACTER_LIBRARY -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    Box(modifier = Modifier.height(560.dp)) {
                        CharacterLibraryScreen(
                            assets = libraryAssets,
                            onAddAssetToScene = viewModel::addLibraryAssetToScene,
                            onTogglePin = viewModel::togglePinAsset,
                            onRenameAsset = viewModel::renameAsset,
                            onDeleteAsset = viewModel::deleteAsset,
                            onImportBlenderModel = onImportBlenderModel,
                            onOpenCreator = {
                                viewModel.closeModal()
                                viewModel.exitEditorToHub()
                                viewModel.selectHubTab(HubTab.CREATOR)
                            },
                            onAddPrimitive = viewModel::addPrimitive,
                            embeddedInSheet = true
                        )
                    }
                }
            }
        }
        EditorModalSheet.ANIMATION_LIBRARY -> {
            LaunchedEffect(Unit) { viewModel.beginFullBodyPreview() }
            val initialActiveAnimId = remember(state.selectedNodeId) {
                viewModel.getActiveFullBodyAnimIdForSelected()
            }
            var livePreviewEnabled by remember { mutableStateOf(false) }
            val targetName = selectedNode?.name
                ?: state.scene.nodes.firstOrNull { it.skeleton != null }?.name
                ?: state.scene.nodes.firstOrNull { it.mesh != null }?.name
            ModalBottomSheet(
                onDismissRequest = { viewModel.cancelFullBodyPreview() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                scrimColor = if (livePreviewEnabled) Color.Transparent else Color(0x99000000),
                dragHandle = null
            ) {
                StudioGlassSheetContainer(
                    panelStyle = panelStyle,
                    showDragHandle = false,
                    modifier = Modifier.fillMaxHeight(if (livePreviewEnabled) 0.54f else 0.92f)
                ) {
                    FullBodyAnimationLibrarySheet(
                        targetCharacterName = targetName,
                        initialActiveAnimId = initialActiveAnimId,
                        livePreviewEnabled = livePreviewEnabled,
                        onLivePreviewToggle = { enabled ->
                            livePreviewEnabled = enabled
                            if (!enabled) viewModel.revertFullBodyPreview()
                        },
                        onPreviewAnimation = viewModel::updateFullBodyPreview,
                        onApplyAnimation = viewModel::applyFullBodyAnimation,
                        onDismiss = viewModel::cancelFullBodyPreview
                    )
                }
            }
        }
        EditorModalSheet.POSE_LIBRARY -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    PoseLibrarySheet(
                        poses = savedPoses,
                        currentFrame = viewModel.playbackFrameFlow.value.toInt(),
                        poseBlendWeight = state.poseBlendWeight,
                        onChangeBlendWeight = viewModel::setPoseBlendWeight,
                        onSaveCurrentPose = viewModel::saveCurrentPoseToLibrary,
                        onApplyPose = { pose, weight, insertKey ->
                            viewModel.applySavedPose(pose, weight, insertKey)
                        },
                        onMirrorPose = { viewModel.mirrorSelectedPose(insertKeyframes = false) },
                        onDeletePose = viewModel::deleteSavedPose
                    )
                }
            }
        }
        EditorModalSheet.ADD_PRIMITIVE -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Add 3D Primitive Mesh", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        val prims = PrimitiveKind.entries.filter { it != PrimitiveKind.CUSTOM }
                        prims.chunked(3).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                row.forEach { kind ->
                                    Surface(
                                        onClick = { viewModel.addPrimitive(kind) },
                                        shape = RoundedCornerShape(10.dp),
                                        color = SurfaceCard,
                                        border = BorderStroke(1.dp, HairlineBorder),
                                        modifier = Modifier.weight(1f).height(48.dp).testTag("add_primitive_${kind.name}")
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(kind.label, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }
            }
        }
        EditorModalSheet.SKY_ENVIRONMENT -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    SkyEnvironmentSheet(
                        config = state.scene.skyConfig,
                        onSelectPreset = viewModel::applySkyEnvironmentPreset,
                        onUpdateConfig = viewModel::updateSkyEnvironmentConfig,
                        onPickSkyPanorama = launchSkyPanoramaPicker,
                        onClearSkyPanorama = viewModel::clearSkyPanorama
                    )
                }
            }
        }
        EditorModalSheet.TEXT_3D -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    Text3DToolSheet(
                        selectedNode = selectedNode,
                        onAddText3D = viewModel::add3DTextNode,
                        onUpdateSelectedText3D = viewModel::updateSelectedText3D
                    )
                }
            }
        }
        EditorModalSheet.MEDIA_VFX -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    MediaVfxSheet(
                        selectedNode = selectedNode,
                        onPickImageOrVideo = onPickMediaVfx,
                        onAddProceduralVfx = viewModel::addProceduralVfxPlane,
                        onUpdateMediaPlane = viewModel::updateSelectedMediaPlane
                    )
                }
            }
        }
        EditorModalSheet.AUDIO_TRACK -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    val riggedCharacters = remember(state.scene.nodes) {
                        state.scene.nodes.filter { it.skeleton?.bones?.isNotEmpty() == true }
                    }
                    AudioTrackSheet(
                        audioTrack = state.scene.audioTrack,
                        onImportAudio = onImportAudioTrack,
                        onUpdateAudio = { vol, muted, auto ->
                            viewModel.updateAudioTrack(
                                volume = vol,
                                muted = muted,
                                driveAutoLipSync = auto
                            )
                        },
                        onRemoveAudio = viewModel::removeAudioTrack,
                        characterNodes = riggedCharacters,
                        onUpdateLipSync = { sens, gate, targetId, clearTarget, headMotion ->
                            viewModel.updateAudioTrack(
                                lipSyncSensitivity = sens,
                                lipSyncNoiseGate = gate,
                                lipSyncTargetNodeId = targetId,
                                clearLipSyncTarget = clearTarget,
                                lipSyncSpeechHeadMotion = headMotion
                            )
                        }
                    )
                }
            }
        }
        EditorModalSheet.GROUP_PIVOT -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    GroupAndPivotSheet(
                        selectedNode = selectedNode,
                        multiSelectedCount = state.multiSelectedNodeIds.size,
                        onGroupSelected = viewModel::groupSelectedNodes,
                        onUngroupSelected = viewModel::ungroupSelectedNode,
                        onRecenterPivot = viewModel::recenterSelectedPivot
                    )
                }
            }
        }
        EditorModalSheet.PHYSICS -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    val activeRiggedCharacter = selectedNode?.takeIf { it.skeleton?.bones?.isNotEmpty() == true }
                        ?: state.scene.nodes.firstOrNull { it.skeleton?.bones?.isNotEmpty() == true }
                    PhysicsToolSheet(
                        selectedNode = selectedNode,
                        activeRiggedCharacter = activeRiggedCharacter,
                        showBodyColliders = state.showBodyColliders,
                        onUpdatePhysics = viewModel::updateSelectedPhysics,
                        onBakePhysics = viewModel::bakePhysicsSimulationToTimeline,
                        onBakeRagdoll = { viewModel.bakeRagdollForSelectedCharacter() },
                        onAddCloth = viewModel::addClothPresetNode,
                        onUpdateClothWind = viewModel::updateSelectedClothWind,
                        onToggleShowBodyColliders = viewModel::toggleShowBodyColliders,
                        onBuildBodyColliders = viewModel::buildBodyCollidersForSelected,
                        onUpdateColliderPadding = viewModel::updateBodyColliderPadding,
                        onAttachCharacterCloth = viewModel::attachCharacterCloth,
                        onUpdateCharacterCloth = { recordUndo, fn ->
                            viewModel.updateCharacterClothConfig(recordUndo = recordUndo, transform = fn)
                        },
                        onExtrudePhysicsChain = viewModel::extrudePhysicsChainOnSelected,
                        onTunePhysicsChain = { chainName, swing, twist, rootM, tipM, damp, ret ->
                            viewModel.tunePhysicsChainOnSelected(
                                chainName = chainName,
                                swingLimitDeg = swing,
                                twistLimitDeg = twist,
                                rootMass = rootM,
                                tipMass = tipM,
                                damping = damp,
                                returnStrength = ret
                            )
                        },
                        onBakeCharacterPhysics = {
                            viewModel.bakeCharacterPhysicsToTimeline(
                                startFrame = 0,
                                endFrame = state.scene.timeline.totalFrames.coerceIn(30, 180)
                            )
                        }
                    )
                }
            }
        }
        EditorModalSheet.MODIFIERS_GEO -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    ModifiersAndGeoNodesSheet(
                        selectedNode = selectedNode,
                        onApplyModifier = viewModel::applyMeshModifierToSelected,
                        onJoinMeshes = viewModel::joinSelectedStaticMeshes,
                        onSpawnLathe = viewModel::spawnProceduralLathe,
                        onSpawnTree = viewModel::spawnProceduralTree,
                        onSpawnOrganic = viewModel::spawnOrganicBlob,
                        onSpawnTube = viewModel::spawnCurveTubePreset,
                        onSpawnParticles = { preset -> viewModel.spawnParticleEffect(preset) },
                        onSpawnStoryGenerator = viewModel::spawnStoryGenerator
                    )
                }
            }
        }
        EditorModalSheet.PYTHON_SCRIPT -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = Color.Transparent,
                dragHandle = null
            ) {
                StudioGlassSheetContainer(panelStyle = panelStyle) {
                    PythonScriptStudioSheet(
                        isRunning = state.isScriptRunning,
                        logs = state.lastScriptLogs,
                        error = state.lastScriptError,
                        stats = state.lastScriptStats,
                        onRunScript = viewModel::runDraftRigScript,
                        onClearConsole = viewModel::clearScriptConsole,
                        onShowMessage = viewModel::showToastMessage,
                        selectedNode = state.scene.nodes.firstOrNull { it.id == state.selectedNodeId },
                        isExportingSkillZip = state.isExportingSkillZip,
                        skillExportProgress = state.skillExportProgress,
                        canUndo = state.canUndo,
                        onUndoLastScript = viewModel::undo,
                        onCopyAiPromptMode = viewModel::buildAiPromptForMode,
                        onExportSkillZip = viewModel::exportAgentSkillZip
                    )
                }
            }
        }
        EditorModalSheet.EXPORT, EditorModalSheet.MATERIAL_LIBRARY, EditorModalSheet.BLENDER_GUIDE, EditorModalSheet.NONE -> Unit
    }
}

@Composable
private fun DockedLeftStudioRail(
    state: StudioUiState,
    selectedNode: SceneNode?,
    skyBarOpen: Boolean,
    smoothnessBarOpen: Boolean,
    railWidth: androidx.compose.ui.unit.Dp,
    showLabels: Boolean,
    panelStyle: PanelStyle,
    hideStatusBar: Boolean,
    showBottomPlayCorner: Boolean,
    playbackFrameFlow: StateFlow<Float>,
    timelineFps: Int,
    isPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onExitToHub: () -> Unit,
    onDeselect: () -> Unit,
    onOpenModal: (EditorModalSheet) -> Unit,
    onToggleSkyBar: () -> Unit,
    onAddCamera: () -> Unit,
    onAddPointLight: () -> Unit,
    onSelectTool: (TransformTool) -> Unit,
    onToggleMaterial: () -> Unit,
    onToggleSmoothness: () -> Unit,
    onDuplicate: () -> Unit,
    onToggleVisibility: () -> Unit,
    onDelete: () -> Unit,
    onToggleModelingMode: () -> Unit,
    onExitModelingMode: () -> Unit,
    onSelectEditSubMode: (EditSubMode) -> Unit,
    onToggleRigIk: () -> Unit,
    onFocusCamera: () -> Unit
) {
    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RectangleShape,
        showBorder = false,
        modifier = Modifier
            .width(railWidth)
            .fillMaxHeight()
            .testTag("floating_left_tool_rail")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (hideStatusBar) Modifier else Modifier.statusBarsPadding()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            when {
                state.editorMode == EditorMode.EDIT -> {
                    // MODELING MODE LEFT RAIL: Pinned < Done + 4-Icon Vertical Sub-Mode Rail (Object / Face / Edge / Vertex)
                    DockedRailToolButton(
                        icon = Icons.Rounded.ChevronLeft,
                        label = "Done",
                        contentDescription = "Exit Modeling Mode",
                        selected = false,
                        showLabel = showLabels,
                        onClick = onExitModelingMode,
                        testTag = "rail_tool_deselect"
                    )
                    HorizontalDivider(color = HairlineBorder, thickness = 1.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 16.dp)
                            .testTag("modeling_submode_rail"),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        DockedSubModeButton(
                            icon = Icons.Rounded.ViewInAr,
                            label = "Object",
                            selected = false,
                            showLabel = showLabels,
                            onClick = onExitModelingMode,
                            testTag = "submode_object"
                        )
                        DockedSubModeButton(
                            icon = Icons.Rounded.CropSquare,
                            label = "Face",
                            selected = state.editSubMode == EditSubMode.FACE,
                            showLabel = showLabels,
                            onClick = { onSelectEditSubMode(EditSubMode.FACE) },
                            testTag = "submode_face"
                        )
                        DockedSubModeButton(
                            icon = Icons.Rounded.LinearScale,
                            label = "Edge",
                            selected = state.editSubMode == EditSubMode.EDGE,
                            showLabel = showLabels,
                            onClick = { onSelectEditSubMode(EditSubMode.EDGE) },
                            testTag = "submode_edge"
                        )
                        DockedSubModeButton(
                            icon = Icons.Rounded.Grain,
                            label = "Vertex",
                            selected = state.editSubMode == EditSubMode.VERTEX,
                            showLabel = showLabels,
                            onClick = { onSelectEditSubMode(EditSubMode.VERTEX) },
                            testTag = "submode_vertex"
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }
                selectedNode == null -> {
                    // SCENE MODE LEFT RAIL: Pinned Home + Scrollable Scene Tools
                    DockedRailToolButton(
                        icon = Icons.Rounded.Home,
                        label = "Home",
                        contentDescription = "Projects Home",
                        selected = false,
                        showLabel = showLabels,
                        onClick = onExitToHub,
                        testTag = "rail_scene_home"
                    )
                    HorizontalDivider(color = HairlineBorder, thickness = 1.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 4.dp, bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        DockedRailToolButton(
                            icon = Icons.Rounded.Groups,
                            label = "Models",
                            contentDescription = "Models & Shapes",
                            selected = state.activeModal == EditorModalSheet.CHARACTER_LIBRARY,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.CHARACTER_LIBRARY) },
                            testTag = "rail_scene_models"
                        )
                        RailSectionDivider()
                        DockedRailToolButton(
                            icon = Icons.Rounded.WbSunny,
                            label = "Sky",
                            contentDescription = "Sky & Time of Day",
                            selected = skyBarOpen || state.activeModal == EditorModalSheet.SKY_ENVIRONMENT,
                            accentColor = KeyframeAmber,
                            showLabel = showLabels,
                            onClick = onToggleSkyBar,
                            testTag = "rail_scene_sky"
                        )
                        RailSectionDivider()
                        DockedRailToolButton(
                            icon = Icons.Rounded.Videocam,
                            label = "Camera",
                            contentDescription = "Add Camera",
                            selected = false,
                            showLabel = showLabels,
                            onClick = onAddCamera,
                            testTag = "rail_scene_camera"
                        )
                        RailSectionDivider()
                        DockedRailToolButton(
                            icon = Icons.Rounded.Lightbulb,
                            label = "Light",
                            contentDescription = "Add Light",
                            selected = false,
                            accentColor = KeyframeAmber,
                            showLabel = showLabels,
                            onClick = onAddPointLight,
                            testTag = "rail_scene_light"
                        )
                        RailSectionDivider()
                        DockedRailToolButton(
                            icon = Icons.Rounded.MovieFilter,
                            label = "Media",
                            contentDescription = "Media & 3D VFX Planes",
                            selected = state.activeModal == EditorModalSheet.MEDIA_VFX,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.MEDIA_VFX) },
                            testTag = "rail_scene_media"
                        )
                        RailSectionDivider()
                        DockedRailToolButton(
                            icon = Icons.Rounded.Title,
                            label = "Text",
                            contentDescription = "Extruded 3D Text",
                            selected = state.activeModal == EditorModalSheet.TEXT_3D,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.TEXT_3D) },
                            testTag = "rail_scene_text3d"
                        )
                        RailSectionDivider()
                        DockedRailToolButton(
                            icon = Icons.Rounded.AudioFile,
                            label = "Audio",
                            contentDescription = "Timeline Audio Track",
                            selected = state.activeModal == EditorModalSheet.AUDIO_TRACK,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.AUDIO_TRACK) },
                            testTag = "rail_scene_audio"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.Build,
                            label = "Geo/Mod",
                            contentDescription = "Modifiers & Procedural Geo Nodes",
                            selected = state.activeModal == EditorModalSheet.MODIFIERS_GEO,
                            accentColor = KeyframeAmber,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.MODIFIERS_GEO) },
                            testTag = "rail_scene_modifiers_geo"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.Code,
                            label = "Python",
                            contentDescription = "Python Script Studio (dpy)",
                            selected = state.activeModal == EditorModalSheet.PYTHON_SCRIPT,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.PYTHON_SCRIPT) },
                            testTag = "rail_scene_python"
                        )
                        HorizontalDivider(color = HairlineBorder, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        DockedRailToolButton(
                            icon = Icons.Rounded.Animation,
                            label = "Anims",
                            contentDescription = "Full-Body 3D Animations (166)",
                            selected = state.activeModal == EditorModalSheet.ANIMATION_LIBRARY,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.ANIMATION_LIBRARY) },
                            testTag = "rail_tool_animations"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.FaceRetouchingNatural,
                            label = "Control",
                            contentDescription = "Character Control (159)",
                            selected = state.activeModal == EditorModalSheet.ACTION_CONTROL,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.ACTION_CONTROL) },
                            testTag = "rail_tool_control"
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }
                else -> {
                    // OBJECT SELECTED MODE LEFT RAIL: Pinned < Scene + Scrollable Transform, Live Material Sphere & Pro Tools
                    DockedRailToolButton(
                        icon = Icons.Rounded.ChevronLeft,
                        label = "Scene",
                        contentDescription = "Deselect object (Scene Mode)",
                        selected = false,
                        showLabel = showLabels,
                        onClick = onDeselect,
                        testTag = "rail_tool_deselect"
                    )
                    HorizontalDivider(color = HairlineBorder, thickness = 1.dp)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(top = 4.dp, bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        DockedRailToolButton(
                            icon = Icons.Rounded.OpenWith,
                            label = "Move",
                            contentDescription = "Move tool",
                            selected = state.editorMode == EditorMode.OBJECT && state.transformTool == TransformTool.MOVE,
                            showLabel = showLabels,
                            onClick = { onSelectTool(TransformTool.MOVE) },
                            testTag = "rail_tool_move"
                        )
                        DockedRailToolButton(
                            icon = Icons.AutoMirrored.Rounded.RotateRight,
                            label = "Rotate",
                            contentDescription = "Rotate tool",
                            selected = state.editorMode == EditorMode.OBJECT && state.transformTool == TransformTool.ROTATE,
                            showLabel = showLabels,
                            onClick = { onSelectTool(TransformTool.ROTATE) },
                            testTag = "rail_tool_rotate"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.AspectRatio,
                            label = "Scale",
                            contentDescription = "Scale tool",
                            selected = state.editorMode == EditorMode.OBJECT && state.transformTool == TransformTool.SCALE,
                            showLabel = showLabels,
                            onClick = { onSelectTool(TransformTool.SCALE) },
                            testTag = "rail_tool_scale"
                        )
                        RailSectionDivider()
                        // Signature Live 3D Material Sphere Tool Button
                        DockedMaterialSphereRailButton(
                            material = selectedNode.material,
                            selected = state.materialStripOpen,
                            showLabel = showLabels,
                            onClick = onToggleMaterial,
                            testTag = "rail_tool_material"
                        )
                        if (selectedNode.mesh != null) {
                            DockedRailToolButton(
                                icon = Icons.Rounded.BlurOn,
                                label = "${selectedNode.material.smoothnessAngle.roundToInt()}°",
                                contentDescription = "Mesh Smoothness Angle",
                                selected = smoothnessBarOpen,
                                accentColor = StudioCyan,
                                showLabel = showLabels,
                                onClick = onToggleSmoothness,
                                testTag = "rail_tool_smoothness"
                            )
                        }
                        RailSectionDivider()
                        DockedRailToolButton(
                            icon = Icons.Rounded.ContentCopy,
                            label = "Copy",
                            contentDescription = "Duplicate selected",
                            selected = false,
                            showLabel = showLabels,
                            onClick = onDuplicate,
                            testTag = "rail_tool_copy"
                        )
                        DockedRailToolButton(
                            icon = if (selectedNode.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            label = if (selectedNode.visible) "Hide" else "Show",
                            contentDescription = "Toggle visibility",
                            selected = !selectedNode.visible,
                            accentColor = KeyframeAmber,
                            showLabel = showLabels,
                            onClick = onToggleVisibility,
                            testTag = "rail_tool_hide"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.DeleteOutline,
                            label = "Delete",
                            contentDescription = "Delete selected",
                            selected = false,
                            accentColor = DangerRed,
                            showLabel = showLabels,
                            onClick = onDelete,
                            testTag = "rail_tool_delete"
                        )
                        HorizontalDivider(color = HairlineBorder, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                        DockedRailToolButton(
                            icon = Icons.Rounded.ViewInAr,
                            label = "Model",
                            contentDescription = "Modeling Edit Mode",
                            selected = state.editorMode == EditorMode.EDIT,
                            accentColor = KeyframeAmber,
                            showLabel = showLabels,
                            onClick = onToggleModelingMode,
                            testTag = "rail_tool_modeling"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.FolderOpen,
                            label = "Group",
                            contentDescription = "Group & Pivot",
                            selected = state.activeModal == EditorModalSheet.GROUP_PIVOT,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.GROUP_PIVOT) },
                            testTag = "rail_tool_group"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.Build,
                            label = "Modify",
                            contentDescription = "Mesh Modifiers & Geo Nodes",
                            selected = state.activeModal == EditorModalSheet.MODIFIERS_GEO,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.MODIFIERS_GEO) },
                            testTag = "rail_tool_modifiers_geo"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.AutoFixHigh,
                            label = "Physics",
                            contentDescription = "Rigid-Body Physics",
                            selected = state.activeModal == EditorModalSheet.PHYSICS || selectedNode.physics?.enabled == true,
                            accentColor = KeyframeAmber,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.PHYSICS) },
                            testTag = "rail_tool_physics"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.AccessibilityNew,
                            label = "Rig/IK",
                            contentDescription = "IK and Bone Pose mode",
                            selected = state.editorMode == EditorMode.POSE || state.ikEnabled,
                            accentColor = if (state.ikEnabled) KeyframeAmber else ElectricIndigo,
                            showLabel = showLabels,
                            onClick = onToggleRigIk,
                            testTag = "rail_tool_ik_bone"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.Animation,
                            label = "Anims",
                            contentDescription = "Full-Body 3D Animations (166)",
                            selected = state.activeModal == EditorModalSheet.ANIMATION_LIBRARY,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.ANIMATION_LIBRARY) },
                            testTag = "rail_tool_animations"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.FaceRetouchingNatural,
                            label = "Control",
                            contentDescription = "Character Control (159)",
                            selected = state.activeModal == EditorModalSheet.ACTION_CONTROL,
                            accentColor = StudioCyan,
                            showLabel = showLabels,
                            onClick = { onOpenModal(EditorModalSheet.ACTION_CONTROL) },
                            testTag = "rail_tool_control"
                        )
                        DockedRailToolButton(
                            icon = Icons.Rounded.CenterFocusStrong,
                            label = "Focus",
                            contentDescription = "Focus & Reset Camera",
                            selected = false,
                            showLabel = showLabels,
                            onClick = onFocusCamera,
                            testTag = "rail_tool_reset_camera"
                        )
                        Spacer(Modifier.height(16.dp))
                    }
                }
            }

            // Wide / Landscape Docked L-Corner: MM:SS Monospace Timer + Play/Pause Button
            if (showBottomPlayCorner) {
                HorizontalDivider(color = HairlineBorder, thickness = 1.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.03f))
                        .navigationBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RailPlayheadClockText(
                        playbackFrameFlow = playbackFrameFlow,
                        fps = timelineFps
                    )
                    Surface(
                        onClick = onTogglePlay,
                        shape = RoundedCornerShape(10.dp),
                        color = if (isPlaying) ElectricIndigo else SurfaceElevated,
                        border = BorderStroke(1.dp, if (isPlaying) StudioCyan else HairlineBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .testTag("timeline_play_pause_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = "Play or pause",
                                tint = TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RailPlayheadClockText(
    playbackFrameFlow: StateFlow<Float>,
    fps: Int
) {
    val liveFrame by playbackFrameFlow.collectAsStateWithLifecycle()
    val secNow = (liveFrame / fps.coerceAtLeast(1)).toInt().coerceAtLeast(0)
    Text(
        text = TimelineTimecodeCache.formatMmSs(secNow),
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily, fontSize = 10.sp),
        color = TextPrimary,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun RailSectionDivider() {
    HorizontalDivider(
        color = HairlineBorder.copy(alpha = 0.45f),
        thickness = 1.dp,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
    )
}

@Composable
private fun FloatingTopIconPill(
    icon: ImageVector,
    contentDescription: String,
    active: Boolean,
    activeColor: Color = ElectricIndigo,
    panelStyle: PanelStyle = PanelStyle.SOLID,
    onClick: () -> Unit,
    testTag: String
) {
    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RoundedCornerShape(10.dp),
        accentBorderColor = if (active) activeColor else null,
        fillOverride = if (active) activeColor.copy(alpha = 0.28f) else null,
        onClick = onClick,
        modifier = Modifier.size(38.dp).testTag(testTag)
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (active) activeColor else TextPrimary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun DockedSubModeButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    showLabel: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) KeyframeAmber.copy(alpha = 0.22f) else SurfaceCard.copy(alpha = 0.7f),
        border = BorderStroke(1.2.dp, if (selected) KeyframeAmber else HairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .height(if (showLabel) 50.dp else 44.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 4.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = "$label Mode",
                tint = if (selected) KeyframeAmber else TextPrimary,
                modifier = Modifier.size(20.dp)
            )
            if (showLabel) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                    color = if (selected) KeyframeAmber else TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DockedMaterialSphereRailButton(
    material: MaterialData,
    selected: Boolean,
    showLabel: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) ElectricIndigo.copy(alpha = 0.28f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, StudioCyan.copy(alpha = 0.8f)) else null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .height(if (showLabel) 52.dp else 44.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 3.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            SphericalPbrSwatch(
                color = Color(material.baseColor),
                metallic = material.metallic,
                roughness = material.roughness,
                opacity = material.opacity,
                selected = selected,
                sizeDp = 24
            )
            if (showLabel) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Material",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                    color = if (selected) TextPrimary else TextSecondary,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DockedRailToolButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    selected: Boolean,
    accentColor: Color = ElectricIndigo,
    showLabel: Boolean = true,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accentColor.copy(alpha = 0.88f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, StudioCyan.copy(alpha = 0.78f)) else null,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .height(if (showLabel) 50.dp else 44.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 3.dp, horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (selected) TextPrimary else TextSecondary,
                modifier = Modifier.size(if (showLabel) 20.dp else 21.dp)
            )
            if (showLabel) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 10.sp),
                    color = if (selected) TextPrimary else TextMuted,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun ViewportFpsBadge(fpsProvider: () -> Int) {
    Text(
        text = "${fpsProvider()} FPS",
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily, fontSize = 10.sp),
        color = TextMuted,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun ViewportGestureHintOverlay(
    hintProvider: () -> String?,
    hasBottomDrawer: Boolean,
    evaluatedTransform: Transform3D?,
    activeDragAxis: GizmoAxisHit,
    transformTool: TransformTool,
    modifier: Modifier = Modifier
) {
    val activeHint = hintProvider()
    androidx.compose.animation.AnimatedVisibility(
        visible = activeHint != null && !hasBottomDrawer,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        val hintAccent = when (activeDragAxis) {
            GizmoAxisHit.X -> Color(0xFFFF4D57)
            GizmoAxisHit.Y -> Color(0xFF2EE87A)
            GizmoAxisHit.Z -> Color(0xFF4D94FF)
            GizmoAxisHit.ROOT_RING, GizmoAxisHit.EYE_LOOK_AT -> KeyframeAmber
            GizmoAxisHit.NONE -> ElectricIndigo
        }
        val liveReadout: String? = if (evaluatedTransform != null && activeDragAxis != GizmoAxisHit.NONE) {
            val tr = evaluatedTransform
            when (transformTool) {
                TransformTool.MOVE -> when (activeDragAxis) {
                    GizmoAxisHit.X -> String.format(Locale.US, "%+.2f m", tr.position.x)
                    GizmoAxisHit.Y -> String.format(Locale.US, "%+.2f m", tr.position.y)
                    GizmoAxisHit.Z -> String.format(Locale.US, "%+.2f m", tr.position.z)
                    GizmoAxisHit.ROOT_RING -> String.format(Locale.US, "%.2f, %.2f", tr.position.x, tr.position.z)
                    else -> null
                }
                TransformTool.ROTATE -> when (activeDragAxis) {
                    GizmoAxisHit.X -> String.format(Locale.US, "%.1f°", tr.rotation.x)
                    GizmoAxisHit.Y -> String.format(Locale.US, "%.1f°", tr.rotation.y)
                    GizmoAxisHit.Z -> String.format(Locale.US, "%.1f°", tr.rotation.z)
                    else -> null
                }
                TransformTool.SCALE -> when (activeDragAxis) {
                    GizmoAxisHit.X -> String.format(Locale.US, "%.2f×", tr.scale.x)
                    GizmoAxisHit.Y -> String.format(Locale.US, "%.2f×", tr.scale.y)
                    GizmoAxisHit.Z -> String.format(Locale.US, "%.2f×", tr.scale.z)
                    else -> null
                }
                TransformTool.SELECT -> null
            }
        } else null

        Surface(
            color = Color(0xEB13161E),
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.2.dp, hintAccent.copy(alpha = 0.85f)),
            shadowElevation = 6.dp,
            modifier = Modifier.testTag("viewport_gesture_hint_pill")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(hintAccent)
                )
                Text(
                    text = activeHint.orEmpty(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 0.3.sp
                    ),
                    color = TextPrimary
                )
                if (liveReadout != null) {
                    Text(
                        text = liveReadout,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        color = hintAccent
                    )
                }
            }
        }
    }
}
