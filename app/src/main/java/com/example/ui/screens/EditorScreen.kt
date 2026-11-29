package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Landscape
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LibraryAssetEntity
import com.example.data.SavedMaterialEntity
import com.example.data.SavedPoseEntity
import com.example.engine.gl.RenderConfig
import com.example.engine.gl.ViewportSurface
import com.example.engine.model.CameraPreset
import com.example.engine.model.EditorMode
import com.example.engine.model.PbrChannelSlot
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.ShadingMode
import com.example.engine.model.TransformTool
import com.example.ui.theme.CharcoalCanvas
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
import com.example.viewmodel.EditorModalSheet
import com.example.viewmodel.HubTab
import com.example.viewmodel.InspectorTab
import com.example.viewmodel.StudioAppViewModel
import com.example.viewmodel.StudioUiState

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
    modifier: Modifier = Modifier
) {
    BackHandler {
        when {
            state.activeModal != EditorModalSheet.NONE -> viewModel.closeModal()
            state.inspectorOpen -> viewModel.closeInspector()
            else -> viewModel.exitEditorToHub()
        }
    }

    var addMenuExpanded by remember { mutableStateOf(false) }
    var viewportMenuExpanded by remember { mutableStateOf(false) }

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
        state.showOnionSkin
    ) {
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
            showGizmo = true,
            ikEnabled = state.ikEnabled,
            selectedIkLimb = state.selectedIkLimb,
            showOnionSkin = state.showOnionSkin,
            onFpsSample = viewModel::updateViewportFps
        )
    }

    val selectedNode = state.scene.nodes.firstOrNull { it.id == state.selectedNodeId }
    val isPlaying = state.scene.timeline.isPlaying

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(CharcoalCanvas)
    ) {
        // 1. Slim Pro Studio Top Bar (Back, Project Name, Undo/Redo, Shading, Play/Pause, Export)
        Surface(
            color = PanelNearBlack,
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isNarrow = maxWidth < 390.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(
                        onClick = { viewModel.exitEditorToHub() },
                        modifier = Modifier.size(44.dp).testTag("editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to projects",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Project Title + unsaved dot
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = state.scene.projectName,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (state.isDirty) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(KeyframeAmber)
                            )
                        }
                    }

                    IconButton(
                        onClick = { viewModel.undo() },
                        enabled = state.canUndo,
                        modifier = Modifier.size(40.dp).testTag("editor_undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = "Undo",
                            tint = if (state.canUndo) TextPrimary else TextMuted.copy(alpha = 0.45f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = { viewModel.redo() },
                        enabled = state.canRedo,
                        modifier = Modifier.size(40.dp).testTag("editor_redo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Redo,
                            contentDescription = "Redo",
                            tint = if (state.canRedo) TextPrimary else TextMuted.copy(alpha = 0.45f),
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    // Shading Mode Quick-Toggle Pill (Solid -> Material -> Toon -> Wire)
                    Surface(
                        onClick = {
                            val next = ShadingMode.entries[(state.shadingMode.ordinal + 1) % ShadingMode.entries.size]
                            viewModel.setShadingMode(next)
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = SurfaceElevated,
                        border = BorderStroke(
                            1.dp,
                            if (state.shadingMode == ShadingMode.TOON) KeyframeAmber else HairlineBorder
                        ),
                        modifier = Modifier.height(34.dp).testTag("shading_toggle_button")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = if (isNarrow) 7.dp else 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = state.shadingMode.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.shadingMode == ShadingMode.TOON) KeyframeAmber else TextPrimary,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    // Quick Play/Pause in Top Bar
                    IconButton(
                        onClick = viewModel::togglePlayback,
                        modifier = Modifier.size(40.dp).testTag("editor_top_play_button")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause animation" else "Play animation",
                            tint = if (isPlaying) ElectricIndigo else TextPrimary,
                            modifier = Modifier.size(21.dp)
                        )
                    }

                    // Primary Export CTA (compact icon-only on narrow phones < 390dp so project title stays legible)
                    Surface(
                        onClick = { viewModel.openModal(EditorModalSheet.EXPORT) },
                        shape = RoundedCornerShape(9.dp),
                        color = ElectricIndigo,
                        modifier = Modifier.height(36.dp).testTag("editor_export_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (isNarrow) 9.dp else 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MovieCreation,
                                contentDescription = "Export",
                                tint = TextPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            if (!isNarrow) {
                                Text(
                                    text = "Export",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Viewport-First Unobstructed 3D Workspace (75%+ screen real estate)
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val isWide = maxWidth >= 720.dp

            // Full-bleed OpenGL ES 3.0 Viewport
            ViewportSurface(
                renderConfig = renderConfig,
                isPlaying = isPlaying || state.turntableMode,
                onOrbit = { dy, dp -> viewModel.orbitCamera(dy, dp) },
                onPan = { dx, dy -> viewModel.panCamera(dx, dy) },
                onZoom = { z -> viewModel.zoomCamera(z) },
                onSelectNodeOrBone = { nId, bId -> viewModel.selectNode(nId, bId) },
                onSelectIkLimb = { nId, limb -> viewModel.selectIkLimb(nId, limb) },
                onDragIkHandle = { nId, limb, worldPos -> viewModel.solveIkHandleTarget(nId, limb, worldPos) },
                onDoubleTapFocus = viewModel::focusSelectedObject,
                onGestureHintChanged = viewModel::setActiveGestureHint
            )

            // Optional Safe-Frame & Rule-of-Thirds Overlay
            if (state.showSafeFrame) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val padX = size.width * 0.08f
                    val padY = size.height * 0.08f
                    drawRect(
                        color = ElectricIndigo.copy(alpha = 0.45f),
                        topLeft = Offset(padX, padY),
                        size = Size(size.width - padX * 2f, size.height - padY * 2f),
                        style = Stroke(width = 1.5f)
                    )
                    val thirdW = size.width / 3f
                    val thirdH = size.height / 3f
                    for (i in 1..2) {
                        drawLine(Color.White.copy(alpha = 0.22f), Offset(thirdW * i, 0f), Offset(thirdW * i, size.height), strokeWidth = 1f)
                        drawLine(Color.White.copy(alpha = 0.22f), Offset(0f, thirdH * i), Offset(size.width, thirdH * i), strokeWidth = 1f)
                    }
                }
            }

            // Compact Floating Top-Left HUD Badge (Selection + FPS + Tris)
            Surface(
                color = PanelNearBlack.copy(alpha = 0.84f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, top = 10.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = selectedNode?.name ?: "Scene",
                        style = MaterialTheme.typography.labelMedium,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append("${state.viewportFps} FPS")
                            selectedNode?.mesh?.let { append(" • ${it.triangleCount}t") }
                            if (state.ikEnabled && selectedNode?.skeleton != null) {
                                append(" • IK")
                            }
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = TextSecondary
                    )
                }
            }

            // Floating Left Vertical Tool Rail (Select, Move, Rotate, Scale, IK/Bone, Reset Camera)
            Surface(
                color = PanelNearBlack.copy(alpha = 0.90f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 10.dp)
                    .testTag("floating_left_tool_rail")
            ) {
                Column(
                    modifier = Modifier.padding(5.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    FloatingRailToolButton(
                        icon = Icons.Rounded.NearMe,
                        contentDescription = "Select tool",
                        selected = state.editorMode == EditorMode.OBJECT && state.transformTool == TransformTool.SELECT,
                        onClick = {
                            viewModel.setEditorMode(EditorMode.OBJECT)
                            viewModel.setTransformTool(TransformTool.SELECT)
                        },
                        testTag = "rail_tool_select"
                    )
                    FloatingRailToolButton(
                        icon = Icons.Rounded.OpenWith,
                        contentDescription = "Move tool",
                        selected = state.editorMode == EditorMode.OBJECT && state.transformTool == TransformTool.MOVE,
                        onClick = {
                            viewModel.setEditorMode(EditorMode.OBJECT)
                            viewModel.setTransformTool(TransformTool.MOVE)
                        },
                        testTag = "rail_tool_move"
                    )
                    FloatingRailToolButton(
                        icon = Icons.AutoMirrored.Rounded.RotateRight,
                        contentDescription = "Rotate tool",
                        selected = state.editorMode == EditorMode.OBJECT && state.transformTool == TransformTool.ROTATE,
                        onClick = {
                            viewModel.setEditorMode(EditorMode.OBJECT)
                            viewModel.setTransformTool(TransformTool.ROTATE)
                        },
                        testTag = "rail_tool_rotate"
                    )
                    FloatingRailToolButton(
                        icon = Icons.Rounded.AspectRatio,
                        contentDescription = "Scale tool",
                        selected = state.editorMode == EditorMode.OBJECT && state.transformTool == TransformTool.SCALE,
                        onClick = {
                            viewModel.setEditorMode(EditorMode.OBJECT)
                            viewModel.setTransformTool(TransformTool.SCALE)
                        },
                        testTag = "rail_tool_scale"
                    )

                    HorizontalDivider(
                        color = HairlineBorder,
                        modifier = Modifier.width(28.dp).padding(vertical = 2.dp)
                    )

                    FloatingRailToolButton(
                        icon = Icons.Rounded.AccessibilityNew,
                        contentDescription = "IK and Bone Pose mode",
                        selected = state.editorMode == EditorMode.POSE || state.ikEnabled,
                        accentColor = if (state.ikEnabled) KeyframeAmber else ElectricIndigo,
                        onClick = {
                            if (state.editorMode != EditorMode.POSE) {
                                viewModel.setEditorMode(EditorMode.POSE)
                                if (!state.ikEnabled) viewModel.toggleIkMode()
                                viewModel.openInspector(InspectorTab.RIG)
                            } else {
                                viewModel.toggleIkMode()
                            }
                        },
                        testTag = "rail_tool_ik_bone"
                    )

                    FloatingRailToolButton(
                        icon = Icons.Rounded.Animation,
                        contentDescription = "Full-Body 3D Animations Library",
                        selected = state.activeModal == EditorModalSheet.ANIMATION_LIBRARY,
                        accentColor = StudioCyan,
                        onClick = { viewModel.openModal(EditorModalSheet.ANIMATION_LIBRARY) },
                        testTag = "rail_tool_animations"
                    )

                    FloatingRailToolButton(
                        icon = Icons.Rounded.FaceRetouchingNatural,
                        contentDescription = "Character Control Actions",
                        selected = state.activeModal == EditorModalSheet.ACTION_CONTROL,
                        accentColor = StudioCyan,
                        onClick = { viewModel.openModal(EditorModalSheet.ACTION_CONTROL) },
                        testTag = "rail_tool_control"
                    )

                    FloatingRailToolButton(
                        icon = Icons.Rounded.CenterFocusStrong,
                        contentDescription = "Reset Camera",
                        selected = false,
                        onClick = {
                            viewModel.setCameraPreset(CameraPreset.FREE)
                            viewModel.focusSelectedObject()
                        },
                        testTag = "rail_tool_reset_camera"
                    )
                }
            }

            // Floating Top-Right Studio Controls (Inspector Drawer Toggle, Add/Studio Menu, Camera & Viewports Menu)
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = 10.dp, top = 10.dp),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Inspector Toggle Button (opens collapsible Inspector drawer)
                Surface(
                    onClick = {
                        if (state.inspectorOpen) viewModel.closeInspector()
                        else viewModel.openInspector(state.inspectorTab)
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = if (state.inspectorOpen) ElectricIndigo else PanelNearBlack.copy(alpha = 0.90f),
                    border = BorderStroke(1.dp, if (state.inspectorOpen) ElectricIndigo else HairlineBorder),
                    modifier = Modifier.size(44.dp).testTag("editor_inspector_toggle")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = "Toggle Inspector",
                            tint = TextPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Quick Add & Studio Libraries Menu (+)
                Box {
                    Surface(
                        onClick = { addMenuExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        color = PanelNearBlack.copy(alpha = 0.90f),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.size(44.dp).testTag("editor_quick_add_menu")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = "Add assets and studio tools",
                                tint = TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = addMenuExpanded,
                        onDismissRequest = { addMenuExpanded = false },
                        containerColor = SurfaceElevated
                    ) {
                        DropdownMenuItem(
                            text = { Text("Character Control (Actions)", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.FaceRetouchingNatural, null, tint = StudioCyan) },
                            onClick = {
                                addMenuExpanded = false
                                viewModel.openModal(EditorModalSheet.ACTION_CONTROL)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Characters Library", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Groups, null, tint = StudioCyan) },
                            onClick = {
                                addMenuExpanded = false
                                viewModel.openModal(EditorModalSheet.CHARACTER_LIBRARY)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Animations Library", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Animation, null, tint = StudioCyan) },
                            onClick = {
                                addMenuExpanded = false
                                viewModel.openModal(EditorModalSheet.ANIMATION_LIBRARY)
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
                            text = { Text("3D Background World", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Landscape, null, tint = TextSecondary) },
                            onClick = {
                                addMenuExpanded = false
                                viewModel.openInspector(InspectorTab.WORLD)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Edit Mesh Topology", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.ViewInAr, null, tint = TextSecondary) },
                            onClick = {
                                addMenuExpanded = false
                                viewModel.setEditorMode(EditorMode.EDIT)
                                viewModel.openInspector(InspectorTab.MODEL)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Lights & Cameras", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Lightbulb, null, tint = KeyframeAmber) },
                            onClick = {
                                addMenuExpanded = false
                                viewModel.openInspector(InspectorTab.LIGHT_CAM)
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Scene Outliner", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.AccountTree, null, tint = TextSecondary) },
                            onClick = {
                                addMenuExpanded = false
                                viewModel.openInspector(InspectorTab.OUTLINER)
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

                // Viewport Camera Presets & Overlays Menu
                Box {
                    Surface(
                        onClick = { viewportMenuExpanded = true },
                        shape = RoundedCornerShape(12.dp),
                        color = PanelNearBlack.copy(alpha = 0.90f),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.size(44.dp).testTag("editor_viewport_menu")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Videocam,
                                contentDescription = "Camera views and viewport overlays",
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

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
                                text = {
                                    Text(
                                        text = "View: ${preset.label}",
                                        color = if (active) ElectricIndigo else TextPrimary
                                    )
                                },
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

            // Subtle Gesture Hint Pill (only shown prominently during active multi-touch gestures)
            androidx.compose.animation.AnimatedVisibility(
                visible = state.activeGestureHint != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp)
            ) {
                Surface(
                    color = PanelNearBlack.copy(alpha = 0.90f),
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, ElectricIndigo),
                    modifier = Modifier.testTag("viewport_gesture_hint_pill")
                ) {
                    Text(
                        text = state.activeGestureHint.orEmpty(),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = TextPrimary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                }
            }

            // Scrim for dismissing overlay Inspector on compact screens
            if (!isWide && state.inspectorOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.35f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = viewModel::closeInspector
                        )
                )
            }

            // Collapsible Inspector Overlay Drawer (opens ONLY when toggled)
            androidx.compose.animation.AnimatedVisibility(
                visible = state.inspectorOpen,
                enter = slideInHorizontally { it },
                exit = slideOutHorizontally { it },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(if (isWide) 340.dp else 308.dp)
                    .fillMaxHeight()
            ) {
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
                    onOpenPoseLibrary = { viewModel.openModal(EditorModalSheet.POSE_LIBRARY) }
                )
            }
        }

        // 3. Collapsible Touch-Friendly Bottom Timeline (defaults to compact scrub bar)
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
            onOpenPoseLibrary = { viewModel.openModal(EditorModalSheet.POSE_LIBRARY) },
            onOpenControl = { viewModel.openModal(EditorModalSheet.ACTION_CONTROL) },
            onOpenAnimations = { viewModel.openModal(EditorModalSheet.ANIMATION_LIBRARY) },
            onToggleTrackVisibility = viewModel::toggleTrackVisibility,
            onToggleTrackLock = viewModel::toggleTrackLock,
            onSelectNode = { viewModel.selectNode(it) },
            onUpdateClip = viewModel::updateClip,
            onDeleteClip = viewModel::deleteClip,
            onZoomTimeline = viewModel::adjustTimelineZoom
        )
    }

    // Editor Modal Sheets
    when (state.activeModal) {
        EditorModalSheet.ACTION_CONTROL -> {
            LaunchedEffect(Unit) {
                viewModel.beginModularControlPreview()
            }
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
                containerColor = Color(0xFF111317),
                scrimColor = if (livePreviewEnabled) Color.Transparent else Color(0x99000000),
                dragHandle = null
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(if (livePreviewEnabled) 0.54f else 0.92f)
                ) {
                    ActionControlSheet(
                        targetCharacterName = targetName,
                        initialSelection = initialControl,
                        onApplyChanges = viewModel::applyModularControlSelection,
                        onDismiss = viewModel::cancelModularControlPreview,
                        livePreviewEnabled = livePreviewEnabled,
                        onLivePreviewToggle = { enabled ->
                            livePreviewEnabled = enabled
                            if (!enabled) {
                                viewModel.revertModularControlPreview()
                            }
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
                containerColor = CharcoalCanvas
            ) {
                Box(modifier = Modifier.height(540.dp)) {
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
                        }
                    )
                }
            }
        }
        EditorModalSheet.ANIMATION_LIBRARY -> {
            LaunchedEffect(Unit) {
                viewModel.beginFullBodyPreview()
            }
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
                containerColor = Color(0xFF111317),
                scrimColor = if (livePreviewEnabled) Color.Transparent else Color(0x99000000),
                dragHandle = null
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(if (livePreviewEnabled) 0.54f else 0.92f)
                ) {
                    FullBodyAnimationLibrarySheet(
                        targetCharacterName = targetName,
                        initialActiveAnimId = initialActiveAnimId,
                        livePreviewEnabled = livePreviewEnabled,
                        onLivePreviewToggle = { enabled ->
                            livePreviewEnabled = enabled
                            if (!enabled) {
                                viewModel.revertFullBodyPreview()
                            }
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
                containerColor = CharcoalCanvas
            ) {
                PoseLibrarySheet(
                    poses = savedPoses,
                    currentFrame = state.scene.timeline.currentFrame.toInt(),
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
        EditorModalSheet.MATERIAL_LIBRARY -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = CharcoalCanvas
            ) {
                MaterialLibrarySheet(
                    materials = savedMaterials,
                    selectedNodeName = selectedNode?.name,
                    onApplyMaterial = viewModel::applySavedMaterial,
                    onSaveCurrentMaterial = viewModel::saveCurrentMaterialToLibrary,
                    onDeleteMaterial = viewModel::deleteSavedMaterial
                )
            }
        }
        EditorModalSheet.ADD_PRIMITIVE -> {
            ModalBottomSheet(
                onDismissRequest = { viewModel.closeModal() },
                containerColor = PanelNearBlack
            ) {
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
        EditorModalSheet.EXPORT -> {
            ExportStudioDialog(
                state = state.exportState,
                totalFrames = state.scene.timeline.totalFrames,
                onUpdateConfig = viewModel::updateExportConfig,
                onStartExport = viewModel::startExport,
                onCancelExport = viewModel::cancelExport,
                onDismiss = viewModel::closeModal
            )
        }
        EditorModalSheet.BLENDER_GUIDE, EditorModalSheet.NONE -> Unit
    }
}

@Composable
private fun FloatingRailToolButton(
    icon: ImageVector,
    contentDescription: String,
    selected: Boolean,
    accentColor: Color = ElectricIndigo,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accentColor else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, accentColor) else null,
        modifier = Modifier.size(44.dp).testTag(testTag)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (selected) TextPrimary else TextSecondary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
