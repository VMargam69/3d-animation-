package com.example.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt
import com.example.data.DraftRigProjectPackager
import com.example.data.LibraryAssetEntity
import com.example.data.ProjectEntity
import com.example.data.SavedMaterialEntity
import com.example.data.SavedPoseEntity
import com.example.data.SceneSerializer
import com.example.data.StudioRepository
import com.example.data.StudioSettingsRepository
import com.example.data.StudioSettingsState
import com.example.engine.animation.ActionChoreographyEngine
import com.example.engine.animation.ActionLocomotionEngine
import com.example.engine.animation.AnimationEvaluator
import com.example.engine.animation.AnimationPresetInfo
import com.example.engine.animation.AutoRigEngine
import com.example.engine.animation.AutoRigTemplate
import com.example.engine.animation.CreatureMotionEngine
import com.example.engine.animation.DuelStyle
import com.example.engine.animation.FacialExpressionEngine
import com.example.engine.animation.IkChainKind
import com.example.engine.animation.IkSolver
import com.example.engine.animation.IkSolverEngine
import com.example.engine.animation.InbetweenStyle
import com.example.engine.animation.InteractionAction
import com.example.engine.animation.LimbPinEngine
import com.example.engine.animation.ModularAutoRigEngine
import com.example.engine.animation.ModularRigPreset
import com.example.engine.animation.MotionInbetweenEngine
import com.example.engine.animation.OutfitWeightTransferEngine
import com.example.engine.audio.TimelineAudioManager
import com.example.engine.gl.GizmoAxisHit
import com.example.engine.gl.ProceduralHdriEngine
import com.example.engine.gl.SceneViewportPicker
import com.example.engine.gl.SkyEnvironmentManager
import com.example.engine.gl.ViewportCameraMath
import com.example.engine.io.MediaPlaneManager
import com.example.engine.io.ModelImporter
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.AspectRatioPreset
import com.example.engine.model.KeyframeEasingPreset
import com.example.engine.model.OnionSkinConfig
import com.example.engine.model.VfxEmitterConfig
import com.example.engine.model.VfxParticlePreset
import com.example.engine.model.AssetCategory
import com.example.engine.model.AutoFitCategory
import com.example.engine.model.AutoFitEngine
import com.example.engine.model.BackdropPreset
import com.example.engine.model.ProceduralHdriConfig
import com.example.engine.model.ProceduralHdriPreset
import com.example.engine.model.BoneNode
import com.example.engine.model.CameraCutMarker
import com.example.engine.model.CameraData
import com.example.engine.model.CameraPreset
import com.example.engine.model.CameraShakePreset
import com.example.engine.model.CharacterBuildSpec
import com.example.engine.model.CharacterCategory
import com.example.engine.model.CharacterMeshBuilder
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.ColorGradingConfig
import com.example.engine.model.CullMode
import com.example.engine.model.DeformMode
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.Environment3DFactory
import com.example.engine.model.ExportFormat
import com.example.engine.model.ExportResolution
import com.example.engine.model.FacialExpressionConfig
import com.example.engine.model.FacialExpressionPreset
import com.example.engine.model.HairBuilderEngine
import com.example.engine.model.HairPreset
import com.example.engine.model.IkLimb
import com.example.engine.model.SculptBrush
import com.example.engine.model.SpringBoneConfig
import com.example.engine.model.SymmetrySculptEngine
import com.example.engine.model.ImageSequenceCodec
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeProperty
import com.example.engine.model.LathePreset
import com.example.engine.model.LightData
import com.example.engine.model.LocomotionConfig
import com.example.engine.model.LocomotionStyle
import com.example.engine.model.LightMasks
import com.example.engine.model.LightType
import com.example.engine.model.MaterialData
import com.example.engine.model.SurfaceFoliageEngine
import com.example.engine.model.SurfaceScatterMode
import com.example.engine.model.TerrainScatterEngine
import com.example.engine.model.WeatherController
import com.example.engine.model.WeatherPreset
import com.example.engine.model.Math3D
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.MeshEditingOps
import com.example.engine.model.MeshModifiersEngine
import com.example.engine.model.ModifierAxis
import com.example.engine.model.ModularLimbType
import com.example.engine.model.NodeType
import com.example.engine.model.OrganicKind
import com.example.engine.model.ParticlePreset
import com.example.engine.model.PbrChannelSlot
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.PivotMode
import com.example.engine.model.PrimitiveKind
import com.example.engine.model.PrimitiveMeshFactory
import com.example.engine.model.ProceduralGeometryNodes
import com.example.engine.model.AmbientParticleData
import com.example.engine.model.AmbientParticlePreset
import com.example.engine.model.CloudClusterConfig
import com.example.engine.model.EasingCurve
import com.example.engine.model.LandscapeConfig
import com.example.engine.model.LandscapeNoiseType
import com.example.engine.model.LandscapePreset
import com.example.engine.model.LightBeamData
import com.example.engine.model.ProceduralLandscapeEngine
import com.example.engine.model.ProceduralMotionConfig
import com.example.engine.model.RenderAlgorithmMode
import com.example.engine.model.RenderQuality
import com.example.engine.model.TimelineState
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.engine.model.ShadingMode
import com.example.engine.model.SkeletonData
import com.example.engine.model.SkinPreset
import com.example.engine.model.TreeStyle
import com.example.engine.model.MeshEditOpKind
import com.example.engine.model.NativeModelingBridge
import com.example.engine.model.NativeUvBakerBridge
import com.example.engine.io.VideoExporter
import com.example.engine.model.ProportionalAndMeshEditEngine
import com.example.engine.model.ProportionalEditConfig
import com.example.engine.model.TexturePaintBrush
import com.example.engine.model.TexturePaintConfig
import com.example.engine.model.TexturePaintEngine
import com.example.engine.model.TransformOrientation
import com.example.engine.model.UvPackStats
import com.example.engine.model.UvProjectionMode
import com.example.engine.io.SkillPackageExportResult
import com.example.engine.io.SkillPackageExporter
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DraftRigScriptEngine
import com.example.engine.scripting.NativePythonBridge
import com.example.engine.scripting.ProjectTelemetryBuilder
import com.example.engine.scripting.VaultAssetSummary
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Text3DData
import com.example.engine.model.Text3DMeshFactory
import com.example.engine.model.Transform3D
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformTool
import com.example.engine.model.Vec3
import com.example.engine.model.VideoCodec
import com.example.engine.model.ViewportCameraState
import com.example.engine.physics.CharacterBodyColliderBuilder
import com.example.engine.physics.CharacterClothVbdEngine
import com.example.engine.physics.ClothMaterialPreset
import com.example.engine.physics.ClothPhysicsSolver
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import com.example.engine.physics.HelperBoneChainExtruder
import com.example.engine.physics.RigidBodyPhysicsEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class StudioAppViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = StudioRepository(application)
    private val settingsRepository = StudioSettingsRepository(application)

    val projects: StateFlow<List<ProjectEntity>> = repository.projectsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val libraryAssets: StateFlow<List<LibraryAssetEntity>> = repository.libraryAssetsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedPoses: StateFlow<List<SavedPoseEntity>> = repository.savedPosesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val savedMaterials: StateFlow<List<SavedMaterialEntity>> = repository.savedMaterialsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _uiState = MutableStateFlow(
        StudioUiState(studioSettings = settingsRepository.load())
    )
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    companion object {
        const val MAX_UNDO_STEPS = HistoryController.MAX_UNDO_STEPS
    }

    private val historyController = HistoryController()

    internal val undoStackSize: Int
        get() = historyController.undoStackSize

    internal val redoStackSize: Int
        get() = historyController.redoStackSize

    private var autosaveJob: Job? = null
    private var modularPreviewSnapshot: SceneDocument? = null
    private var fullBodyPreviewSnapshot: SceneDocument? = null
    private var sculptPreStrokeSnapshot: SceneDocument? = null
    private var sculptStrokeAffectedAny: Boolean = false
    private val audioManager = TimelineAudioManager()

    private val timelineController = TimelineController(
        scope = viewModelScope,
        uiState = _uiState,
        onOrbitTurntable = { dy, dp -> orbitCamera(dy, dp) },
        onSyncAudio = { track, ms, playing -> audioManager.prepareAndSync(track, ms, isPlaying = playing) },
        onPauseAudio = { audioManager.pause() },
        onNotify = { msg -> notify(msg) }
    )

    val playbackFrameFlow: StateFlow<Float>
        get() = timelineController.playbackFrameFlow

    private val exportController = ExportController(
        application = application,
        scope = viewModelScope,
        uiState = _uiState,
        onStopPlayback = { stopPlayback() },
        onNotify = { msg -> notify(msg) }
    )

    init {
        safeLaunch("Database initialization failed") {
            repository.ensureSeeded()
        }
    }

    override fun onCleared() {
        timelineController.stopAll()
        autosaveJob?.cancel()
        exportController.release()
        audioManager.release()
        super.onCleared()
    }

    private fun safeLaunch(errorMessage: String, block: suspend () -> Unit): Job {
        return viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                notify("$errorMessage: ${t.message ?: "unexpected error"}")
            }
        }
    }

    // --- Navigation & Hub ---

    fun selectHubTab(tab: HubTab) {
        _uiState.update { it.copy(hubTab = tab) }
    }

    fun updateStudioSettings(transform: (StudioSettingsState) -> StudioSettingsState) {
        val updated = transform(_uiState.value.studioSettings)
        settingsRepository.save(updated)
        _uiState.update { it.copy(studioSettings = updated) }
    }

    fun setStudioSettingsOpen(open: Boolean) {
        _uiState.update { it.copy(showStudioSettings = open) }
    }

    fun openQuickStartScene() {
        safeLaunch("Could not create Quick-Start scene") {
            val doc = repository.createQuickStartProject()
            openSceneInEditor(doc)
            notify("Quick-Start Rigged Studio Scene created")
        }
    }

    fun openTemplateProject(templateId: String) {
        safeLaunch("Could not load template") {
            val doc = repository.createProjectFromTemplate(templateId)
            openSceneInEditor(doc)
            notify("Loaded template \"${doc.projectName}\"")
        }
    }

    fun createNewBlankProject(name: String) {
        safeLaunch("Could not create project") {
            val doc = repository.createBlankProject(name)
            openSceneInEditor(doc)
            notify("Created \"$name\"")
        }
    }

    fun openProject(projectId: String, useRecovery: Boolean = false) {
        safeLaunch("Could not open project") {
            val doc = repository.loadProject(projectId, useRecovery)
            if (doc != null) {
                openSceneInEditor(doc)
                if (useRecovery) notify("Recovered autosave snapshot")
            } else {
                notify("Could not open project file")
            }
        }
    }

    fun renameProject(projectId: String, newName: String) {
        safeLaunch("Could not rename project") {
            repository.renameProject(projectId, newName)
            if (_uiState.value.scene.projectId == projectId) {
                _uiState.update { it.copy(scene = it.scene.copy(projectName = newName.trim())) }
            }
            notify("Renamed project")
        }
    }

    fun duplicateProject(projectId: String) {
        safeLaunch("Could not duplicate project") {
            repository.duplicateProject(projectId)
            notify("Duplicated project")
        }
    }

    fun deleteProject(projectId: String) {
        safeLaunch("Could not delete project") {
            repository.deleteProject(projectId)
            notify("Project deleted")
        }
    }

    fun exportProjectAsDraftRig(projectId: String, onReadyToShare: (File) -> Unit) {
        safeLaunch("Could not export .draftrig project") {
            val doc = repository.loadProject(projectId)
            if (doc == null) {
                notify("Could not load project for export")
                return@safeLaunch
            }
            val safeName = doc.projectName
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('_')
                .take(50)
                .ifBlank { "draftrig_scene" }
            val exportDir = File(getApplication<Application>().cacheDir, "exports").apply { mkdirs() }
            val outFile = File(exportDir, "$safeName.${DraftRigProjectPackager.FILE_EXTENSION}")
            val result = withContext(Dispatchers.IO) {
                DraftRigProjectPackager.exportProjectToFile(doc, outFile)
            }
            result.fold(
                onSuccess = { exportedFile ->
                    notify("Exported '${doc.projectName}.draftrig'")
                    onReadyToShare(exportedFile)
                },
                onFailure = { err ->
                    notify("Export failed: ${err.message ?: "Unknown error"}")
                }
            )
        }
    }

    fun importDraftRigProject(uri: Uri) {
        safeLaunch("Could not import .draftrig project") {
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                val extractRoot = File(app.filesDir, "draftrig_projects").apply { mkdirs() }
                app.contentResolver.openInputStream(uri)?.use { stream ->
                    DraftRigProjectPackager.importProjectFromStream(stream, extractRoot)
                } ?: Result.failure(IllegalArgumentException("Unable to read selected .draftrig file."))
            }
            result.fold(
                onSuccess = { restored ->
                    repository.saveProject(restored, isRecovery = false)
                    openSceneInEditor(restored)
                    notify("Imported '${restored.projectName}' (.draftrig)")
                },
                onFailure = { err ->
                    notify(err.message ?: "Not a valid .draftrig project file.")
                }
            )
        }
    }

    fun exitEditorToHub() {
        timelineController.stopAll()
        val snap = modularPreviewSnapshot ?: fullBodyPreviewSnapshot
        modularPreviewSnapshot = null
        fullBodyPreviewSnapshot = null
        if (snap != null) {
            _uiState.update { it.copy(scene = snap) }
        }
        saveCurrentProject(silent = true)
        _uiState.update { it.copy(destination = AppDestination.HUB, activeModal = EditorModalSheet.NONE) }
    }

    private fun openSceneInEditor(doc: SceneDocument) {
        timelineController.stopAll()
        audioManager.release()
        modularPreviewSnapshot = null
        fullBodyPreviewSnapshot = null
        historyController.clear()
        val firstNode = doc.nodes.firstOrNull { it.nodeType == NodeType.CHARACTER } ?: doc.nodes.firstOrNull()
        _uiState.update {
            it.copy(
                destination = AppDestination.EDITOR,
                scene = doc,
                selectedNodeId = firstNode?.id,
                multiSelectedNodeIds = emptySet(),
                selectedBoneId = firstNode?.skeleton?.bones?.firstOrNull()?.id,
                selectedKeyframeId = null,
                copiedKeyframe = null,
                editorMode = EditorMode.OBJECT,
                transformTool = TransformTool.MOVE,
                inspectorOpen = false,
                outlinerOpen = false,
                materialStripOpen = false,
                canUndo = false,
                canRedo = false,
                isDirty = false,
                lastSavedTime = doc.updatedAt,
                activeModal = EditorModalSheet.NONE,
                exportState = it.exportState.copy(
                    fps = doc.timeline.fps,
                    startFrame = 0,
                    endFrame = doc.timeline.totalFrames,
                    completedUri = null,
                    errorMessage = null
                )
            )
        }
        timelineController.syncFrameFromScene(doc.timeline.currentFrame)
    }

    // --- Persistence & Undo/Redo ---

    fun saveCurrentProject(silent: Boolean = false) {
        timelineController.commitPlaybackFrameToScene()
        val doc = _uiState.value.scene
        if (doc.nodes.isEmpty() && _uiState.value.destination != AppDestination.EDITOR) return
        safeLaunch("Could not save project") {
            repository.saveProject(doc, isRecovery = false)
            _uiState.update { it.copy(isDirty = false, lastSavedTime = System.currentTimeMillis()) }
            if (!silent) notify("Project saved locally")
        }
    }

    private fun scheduleRecoveryAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(3500)
            if (_uiState.value.destination == AppDestination.EDITOR && _uiState.value.isDirty) {
                timelineController.commitPlaybackFrameToScene()
                runCatching { repository.saveProject(_uiState.value.scene, isRecovery = true) }
            }
        }
    }

    fun onSystemTrimMemory(level: Int) {
        _uiState.update { state ->
            if (!historyController.onSystemTrimMemory(level)) return@update state
            state.copy(
                canUndo = historyController.canUndo,
                canRedo = historyController.canRedo
            )
        }
    }

    private fun mutateScene(recordUndo: Boolean = true, transform: (SceneDocument) -> SceneDocument) {
        val liveFrame = timelineController.currentFrame
        var resultingFrame = liveFrame
        _uiState.update { state ->
            val syncedScene = if (state.scene.timeline.currentFrame != liveFrame) {
                val clamped = liveFrame.coerceIn(0f, state.scene.timeline.totalFrames.coerceAtLeast(1).toFloat())
                state.scene.copy(timeline = state.scene.timeline.copy(currentFrame = clamped))
            } else {
                state.scene
            }
            if (recordUndo) {
                historyController.pushUndo(syncedScene)
            }
            val next = transform(syncedScene)
            resultingFrame = next.timeline.currentFrame
            state.copy(
                scene = next,
                canUndo = historyController.canUndo,
                canRedo = historyController.canRedo,
                isDirty = true
            )
        }
        timelineController.syncFrameFromScene(resultingFrame)
        if (recordUndo) scheduleRecoveryAutosave()
    }

    /**
     * Records a single undo checkpoint at the start of a continuous 3D viewport drag
     * (gizmo move/rotate/scale, IK handle drag, or Edit-Mode sub-element drag) so Undo
     * cleanly reverts the entire drag gesture in one tap.
     */
    fun beginGestureUndoSnapshot() {
        timelineController.commitPlaybackFrameToScene()
        _uiState.update { state ->
            historyController.pushUndo(state.scene)
            state.copy(
                canUndo = historyController.canUndo,
                canRedo = false,
                isDirty = true
            )
        }
        scheduleRecoveryAutosave()
    }

    fun undo() {
        if (!historyController.canUndo) return
        timelineController.commitPlaybackFrameToScene()
        _uiState.update { state ->
            val prev = historyController.undo(state.scene) ?: return@update state
            state.copy(
                scene = prev,
                canUndo = historyController.canUndo,
                canRedo = historyController.canRedo,
                isDirty = true
            )
        }
        timelineController.syncFrameFromScene(_uiState.value.scene.timeline.currentFrame)
    }

    fun redo() {
        if (!historyController.canRedo) return
        timelineController.commitPlaybackFrameToScene()
        _uiState.update { state ->
            val next = historyController.redo(state.scene) ?: return@update state
            state.copy(
                scene = next,
                canUndo = historyController.canUndo,
                canRedo = historyController.canRedo,
                isDirty = true
            )
        }
        timelineController.syncFrameFromScene(_uiState.value.scene.timeline.currentFrame)
    }

    // --- Viewport & Camera Navigation ---

    fun orbitCamera(deltaYaw: Float, deltaPitch: Float) {
        if (!deltaYaw.isFinite() || !deltaPitch.isFinite()) return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(viewportCamera = ViewportCameraMath.applyOrbit(doc.viewportCamera, deltaYaw, deltaPitch))
        }
    }

    /**
     * Pans the viewport camera along the true screen plane (camera right & pitch-aware camera up).
     * [normDeltaX] and [normDeltaY] are normalized screen-height fractions from [com.example.engine.filament.FilamentViewportSurface]
     * so dragging across the viewport moves the scene 1:1 under the user's fingers at every zoom level.
     */
    fun panCamera(normDeltaX: Float, normDeltaY: Float) {
        if (!normDeltaX.isFinite() || !normDeltaY.isFinite()) return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(viewportCamera = ViewportCameraMath.applyPan(doc.viewportCamera, normDeltaX, normDeltaY))
        }
    }

    fun zoomCamera(factor: Float) {
        if (!factor.isFinite() || factor <= 0.05f) return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(viewportCamera = ViewportCameraMath.applyZoom(doc.viewportCamera, factor))
        }
    }

    /**
     * Commits the final camera state once when a direct zero-lag GL touch gesture finishes
     * (pinch-to-zoom, 2/3-finger pan, or 1-finger orbit), eliminating 60-120Hz Compose recompositions.
     */
    fun commitViewportCamera(camera: ViewportCameraState) {
        _uiState.update { state ->
            if (state.scene.viewportCamera == camera) {
                state
            } else {
                state.copy(scene = state.scene.copy(viewportCamera = camera))
            }
        }
    }

    fun setCameraPreset(preset: CameraPreset) {
        mutateScene(recordUndo = false) { doc ->
            val cam = doc.viewportCamera
            val updated = when (preset) {
                CameraPreset.FRONT -> cam.copy(yawDeg = 0f, pitchDeg = 0f, preset = preset)
                CameraPreset.BACK -> cam.copy(yawDeg = 180f, pitchDeg = 0f, preset = preset)
                CameraPreset.LEFT -> cam.copy(yawDeg = -90f, pitchDeg = 0f, preset = preset)
                CameraPreset.RIGHT -> cam.copy(yawDeg = 90f, pitchDeg = 0f, preset = preset)
                CameraPreset.TOP -> cam.copy(yawDeg = 0f, pitchDeg = 86f, preset = preset)
                CameraPreset.BOTTOM -> cam.copy(yawDeg = 0f, pitchDeg = -86f, preset = preset)
                CameraPreset.FREE -> cam.copy(yawDeg = 32f, pitchDeg = 20f, preset = preset)
                CameraPreset.CAMERA_VIEW -> cam.copy(preset = preset)
            }
            doc.copy(viewportCamera = updated)
        }
    }

    fun toggleOrthographic() {
        mutateScene(recordUndo = false) { doc ->
            doc.copy(viewportCamera = doc.viewportCamera.copy(orthographic = !doc.viewportCamera.orthographic))
        }
    }

    fun focusSelectedObject() {
        val sel = selectedNode() ?: return
        mutateScene(recordUndo = false) { doc ->
            val evaluated = AnimationEvaluator.evaluate(doc, doc.timeline.currentFrame)
            val st = evaluated.nodeStates[sel.id]
            val localBounds = sel.mesh?.computeLocalBounds()
            val (targetCenter, focusDist) = if (localBounds != null && st != null) {
                val worldAabb = SceneViewportPicker.computeWorldAabbFrom8Corners(localBounds, st.worldMatrix)
                worldAabb.center to (worldAabb.radius * 2.85f).coerceIn(0.35f, 200f)
            } else {
                val origin = st?.let { Vec3(it.worldMatrix[12], it.worldMatrix[13], it.worldMatrix[14]) }
                    ?: sel.transform.position
                val center = origin + (localBounds?.center ?: Vec3.ZERO)
                val dist = if (sel.nodeType == NodeType.CHARACTER) 4.4f else 3.8f
                center to dist
            }
            doc.copy(
                viewportCamera = doc.viewportCamera.copy(
                    target = targetCenter,
                    distance = focusDist,
                    preset = CameraPreset.FREE
                )
            )
        }
    }

    // --- Modes, Selection & Inspector ---

    fun setEditorMode(mode: EditorMode) = _uiState.update { it.copy(editorMode = mode) }
    fun setEditSubMode(sub: EditSubMode) = _uiState.update { it.copy(editSubMode = sub, selectedElementIndex = 0) }
    fun cycleSelectedEditElement(step: Int) = _uiState.update { state ->
        val mesh = state.scene.nodes.firstOrNull { it.id == state.selectedNodeId }?.mesh
        val limit = when (state.editSubMode) {
            EditSubMode.VERTEX -> (mesh?.vertexCount ?: 1).coerceAtLeast(1)
            EditSubMode.EDGE -> ((mesh?.triangleCount ?: 1) * 3).coerceAtLeast(1)
            EditSubMode.FACE -> (mesh?.triangleCount ?: 1).coerceAtLeast(1)
        }
        val next = ((state.selectedElementIndex + step) % limit + limit) % limit
        state.copy(selectedElementIndex = next)
    }

    fun setShadingMode(mode: ShadingMode) = _uiState.update { it.copy(shadingMode = mode) }
    fun setTransformTool(tool: TransformTool) = _uiState.update { it.copy(transformTool = tool) }
    fun setTransformAxis(axis: TransformAxis) = _uiState.update { it.copy(transformAxis = axis) }
    fun toggleGrid() = _uiState.update { it.copy(showGrid = !it.showGrid) }
    fun toggleSkeletonOverlay() = _uiState.update { it.copy(showSkeleton = !it.showSkeleton) }
    fun toggleOnionSkin() = _uiState.update { it.copy(showOnionSkin = !it.showOnionSkin) }

    fun toggleShowBodyColliders() = _uiState.update { it.copy(showBodyColliders = !it.showBodyColliders) }
    fun toggleSafeFrame() = _uiState.update { it.copy(showSafeFrame = !it.showSafeFrame) }
    fun updateViewportFps(fps: Int) = _uiState.update { if (it.viewportFps == fps) it else it.copy(viewportFps = fps) }
    fun setActiveGestureHint(hint: String?) = _uiState.update { if (it.activeGestureHint == hint) it else it.copy(activeGestureHint = hint) }
    fun setPendingPbrSlot(slot: PbrChannelSlot) = _uiState.update { it.copy(pendingPbrSlot = slot) }
    fun openInspector(tab: InspectorTab) = _uiState.update { it.copy(inspectorOpen = true, inspectorTab = tab) }
    fun closeInspector() = _uiState.update { it.copy(inspectorOpen = false) }
    fun openModal(modal: EditorModalSheet) = _uiState.update { it.copy(activeModal = modal) }
    fun closeModal() {
        val snap = modularPreviewSnapshot ?: fullBodyPreviewSnapshot
        modularPreviewSnapshot = null
        fullBodyPreviewSnapshot = null
        _uiState.update { state ->
            state.copy(
                scene = snap ?: state.scene,
                activeModal = EditorModalSheet.NONE
            )
        }
    }
    fun dismissImportReport() = _uiState.update { it.copy(importReport = null) }
    fun clearToast() = _uiState.update { it.copy(toastMessage = null) }

    fun toggleTurntable() = timelineController.toggleTurntable()

    private fun stopTurntable() = timelineController.stopTurntable()

    // --- 3D World Backgrounds & Skin Presets ---

    fun applyBackdropAnd3DSet(preset: BackdropPreset, include3DSetAndLights: Boolean = true) {
        mutateScene { doc ->
            var nodes = doc.nodes
            if (include3DSetAndLights) {
                nodes = nodes.filterNot { it.categoryTag == Environment3DFactory.ENV_NODE_TAG }
                val envNode = Environment3DFactory.buildEnvironmentSetNode(preset)
                if (envNode != null) {
                    nodes = listOf(envNode) + nodes
                }
                val nonLightNodes = nodes.filterNot { it.nodeType == NodeType.LIGHT }
                nodes = nonLightNodes + Environment3DFactory.buildLightsForBackdrop(preset)
            }
            val syncedSky = SkyEnvironmentManager.resolveEffectiveSkyConfig(SkyEnvironmentConfig(), preset)
            doc.copy(backdropPreset = preset, skyConfig = syncedSky, nodes = nodes)
        }
        notify("3D World: ${preset.label}")
    }

    fun applySkinPresetToSelected(preset: SkinPreset) {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) {
                    n.copy(
                        material = n.material.copy(
                            skinPreset = if (preset == SkinPreset.NONE) null else preset.name,
                            texturePath = if (preset == SkinPreset.NONE) n.material.texturePath else null,
                            roughness = preset.defaultRoughness,
                            metallic = preset.defaultMetallic,
                            subsurface = preset.defaultSubsurface
                        )
                    )
                } else n
            })
        }
        notify("Applied ${preset.label} shader")
    }

    fun selectNode(nodeId: String?, boneId: String? = null) {
        _uiState.update { state ->
            val node = state.scene.nodes.firstOrNull { it.id == nodeId }
            val nextMode = when {
                node == null -> EditorMode.OBJECT
                state.editorMode == EditorMode.EDIT && node.mesh == null -> EditorMode.OBJECT
                state.editorMode == EditorMode.POSE && node.skeleton == null -> EditorMode.OBJECT
                else -> state.editorMode
            }
            state.copy(
                selectedNodeId = nodeId,
                selectedBoneId = boneId ?: node?.skeleton?.bones?.firstOrNull()?.id,
                selectedElementIndex = 0,
                editorMode = nextMode,
                materialStripOpen = if (node == null) false else state.materialStripOpen,
                selectedIkLimb = if (node == null || node.skeleton == null) null else state.selectedIkLimb
            )
        }
    }

    fun selectBone(boneId: String) = _uiState.update { it.copy(selectedBoneId = boneId) }

    // --- Primitive Modeling & Object Operations ---

    fun addPrimitive(kind: PrimitiveKind) {
        val count = _uiState.value.scene.nodes.count { it.primitiveKind == kind } + 1
        val mesh = PrimitiveMeshFactory.createPrimitive(kind)
        val yOffset = if (kind == PrimitiveKind.PLANE || kind == PrimitiveKind.CIRCLE) 0.02f else 0.7f
        val node = SceneNode(
            name = "${kind.label} $count",
            nodeType = NodeType.MESH,
            primitiveKind = kind,
            transform = Transform3D(position = Vec3(0f, yOffset, 0f)),
            mesh = mesh,
            material = MaterialData(name = "${kind.label} Mat", baseColor = 0xFFDCDCDC, roughness = 0.72f, metallic = 0.0f)
        )
        mutateScene { it.copy(nodes = it.nodes + node) }
        selectNode(node.id)
        closeModal()
        notify("Added ${node.name}")
    }

    fun addLight(type: LightType) {
        val count = _uiState.value.scene.nodes.count { it.nodeType == NodeType.LIGHT } + 1
        val defaultRot = when (type) {
            LightType.DIRECTIONAL -> Vec3(-48f, 34f, 0f)
            LightType.SPOT -> Vec3(-42f, 28f, 0f)
            LightType.POINT -> Vec3.ZERO
        }
        val node = SceneNode(
            name = "${type.label} Light $count",
            nodeType = NodeType.LIGHT,
            transform = Transform3D(position = Vec3(2.4f, 3.8f, 2.6f), rotation = defaultRot),
            light = LightData(lightType = type, color = 0xFFFFF8E7, intensity = 1.6f)
        )
        mutateScene { it.copy(nodes = it.nodes + node) }
        selectNode(node.id)
        notify("Added ${node.name}")
    }

    fun addCamera() {
        val count = _uiState.value.scene.nodes.count { it.nodeType == NodeType.CAMERA } + 1
        val node = SceneNode(
            name = "Camera $count",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = Vec3(0f, 1.8f, 5.5f)),
            camera = CameraData(fov = 45f, isActive = true)
        )
        mutateScene { doc ->
            val updated = doc.nodes.map { n ->
                if (n.nodeType == NodeType.CAMERA && n.camera != null) n.copy(camera = n.camera.copy(isActive = false)) else n
            } + node
            doc.copy(nodes = updated)
        }
        selectNode(node.id)
        notify("Added ${node.name}")
    }

    fun duplicateSelectedNode() {
        val sel = selectedNode() ?: return
        val copy = sel.copy(
            id = UUID.randomUUID().toString(),
            name = "${sel.name} Copy",
            sharedMeshId = null,
            transform = sel.transform.copy(position = sel.transform.position + Vec3(0.75f, 0f, 0f))
        )
        mutateScene { it.copy(nodes = it.nodes + copy) }
        selectNode(copy.id)
        notify("Duplicated ${sel.name}")
    }

    fun duplicateSelectedNodeLinked(offset: Vec3 = Vec3(0.95f, 0f, 0f)) {
        val sel = selectedNode() ?: return
        duplicateNodeLinked(sel.id, newName = "${sel.name} Instance", offset = offset)
    }

    fun duplicateNodeLinked(
        sourceId: String,
        newName: String? = null,
        offset: Vec3 = Vec3(0.95f, 0f, 0f)
    ): String? {
        val source = _uiState.value.scene.nodes.firstOrNull { it.id == sourceId } ?: return null
        val sharedKey = source.sharedMeshId ?: "shared_${source.id}"
        val cloneId = UUID.randomUUID().toString()
        val resolvedName = newName?.trim()?.takeIf { it.isNotEmpty() } ?: "${source.name} Instance"
        mutateScene { doc ->
            val updatedNodes = doc.nodes.map { n ->
                if (n.id == source.id && n.sharedMeshId == null) n.copy(sharedMeshId = sharedKey) else n
            }
            val linkedClone = source.copy(
                id = cloneId,
                name = resolvedName,
                sharedMeshId = sharedKey,
                mesh = source.mesh, // Exact shared MeshData reference (0 extra vertex RAM)
                transform = source.transform.copy(position = source.transform.position + offset)
            )
            doc.copy(nodes = updatedNodes + linkedClone)
        }
        selectNode(cloneId)
        notify("Linked instance \"$resolvedName\" created")
        return cloneId
    }

    // --- Scene Layers / Collections ---

    fun createOrAssignLayer(nodeId: String, layerName: String) {
        val clean = layerName.trim().ifEmpty { "Default" }
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == nodeId) n.copy(layerName = clean) else n
            })
        }
        notify("Assigned to layer \"$clean\"")
    }

    fun toggleLayerVisibility(layerName: String) {
        val clean = layerName.trim().ifEmpty { "Default" }
        var nowHidden = false
        mutateScene { doc ->
            val next = if (clean in doc.hiddenLayers) {
                nowHidden = false
                doc.hiddenLayers - clean
            } else {
                nowHidden = true
                doc.hiddenLayers + clean
            }
            doc.copy(hiddenLayers = next)
        }
        notify(if (nowHidden) "Layer \"$clean\" hidden" else "Layer \"$clean\" shown")
    }

    fun setLayerVisible(layerName: String, visible: Boolean) {
        val clean = layerName.trim().ifEmpty { "Default" }
        mutateScene { doc ->
            val next = if (visible) doc.hiddenLayers - clean else doc.hiddenLayers + clean
            doc.copy(hiddenLayers = next)
        }
    }

    fun clearLayer(layerName: String) {
        val clean = layerName.trim().ifEmpty { "Default" }
        val removedIds = _uiState.value.scene.nodes.filter { it.layerName == clean }.map { it.id }.toSet()
        if (removedIds.isEmpty()) {
            notify("Layer \"$clean\" is already empty")
            return
        }
        mutateScene { doc ->
            doc.copy(
                nodes = doc.nodes.filterNot { it.id in removedIds }.map { n ->
                    if (n.parentId in removedIds) n.copy(parentId = null, parentBoneId = null) else n
                },
                hiddenLayers = doc.hiddenLayers - clean,
                timeline = doc.timeline.copy(
                    keyframes = doc.timeline.keyframes.filterNot { it.targetNodeId in removedIds },
                    clips = doc.timeline.clips.filterNot { it.targetNodeId in removedIds },
                    hiddenTrackNodeIds = doc.timeline.hiddenTrackNodeIds - removedIds,
                    lockedTrackNodeIds = doc.timeline.lockedTrackNodeIds - removedIds
                )
            )
        }
        _uiState.update { state ->
            val nextSel = if (state.selectedNodeId in removedIds) state.scene.nodes.firstOrNull()?.id else state.selectedNodeId
            state.copy(
                selectedNodeId = nextSel,
                multiSelectedNodeIds = state.multiSelectedNodeIds - removedIds
            )
        }
        notify("Cleared ${removedIds.size} object(s) in layer \"$clean\"")
    }

    // --- Per-Object Render Controls (Cast Shadow, Light Mask, Wetness) ---

    fun setSelectedCastShadow(enabled: Boolean) {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == selId) it.copy(castShadow = enabled) else it })
        }
    }

    fun setSelectedLightMask(mask: Int) {
        val selId = _uiState.value.selectedNodeId ?: return
        val safeMask = (mask and LightMasks.ALL).let { if (it == 0) LightMasks.ALL else it }
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) {
                    if (n.nodeType == NodeType.LIGHT && n.light != null) {
                        n.copy(lightMask = safeMask, light = n.light.copy(lightMask = safeMask))
                    } else {
                        n.copy(lightMask = safeMask)
                    }
                } else n
            })
        }
    }

    fun setSelectedWetness(wetness: Float) {
        val selId = _uiState.value.selectedNodeId ?: return
        val clamped = wetness.coerceIn(0f, 1f)
        mutateScene(recordUndo = false) { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) n.copy(material = n.material.copy(wetness = clamped)) else n
            })
        }
    }

    // --- Export Aspect Ratio Preset & Backdrop Image Plane ---

    fun setAspectRatioPreset(preset: AspectRatioPreset) {
        mutateScene(recordUndo = false) { doc ->
            doc.copy(aspectRatioPreset = preset)
        }
        _uiState.update { state ->
            state.copy(showSafeFrame = preset != AspectRatioPreset.RATIO_16_9)
        }
        notify("Frame aspect: ${preset.label}")
    }

    // --- Phase 6A: Social Reel Director, Live Camera PiP & Pro Realism ---

    fun applySocialReelPreset(preset: AspectRatioPreset) {
        mutateScene(recordUndo = false) { doc ->
            doc.copy(aspectRatioPreset = preset)
        }
        _uiState.update { state ->
            state.copy(showSafeFrame = true)
        }
        notify("Director Reel: ${preset.label}")
    }

    fun toggleDirectorBar() = _uiState.update { it.copy(directorBarOpen = !it.directorBarOpen) }

    fun setDirectorBarOpen(open: Boolean) = _uiState.update { it.copy(directorBarOpen = open) }

    fun toggleCameraPip() = _uiState.update { state ->
        val next = !state.cameraPipEnabled
        state.copy(cameraPipEnabled = next)
    }

    fun cycleCameraPipCorner() = _uiState.update { state ->
        state.copy(cameraPipCorner = state.cameraPipCorner.next())
    }

    fun toggleCameraCutTrack() = _uiState.update { it.copy(showCameraCutTrack = !it.showCameraCutTrack) }

    fun updateRealismPass(transform: (com.example.engine.model.RealismPassConfig) -> com.example.engine.model.RealismPassConfig) {
        mutateScene(recordUndo = false) { doc ->
            doc.copy(realismPass = transform(doc.realismPass).clamped())
        }
    }

    fun jumpToCameraCut(cut: com.example.engine.model.CameraCutMarker) {
        scrubToFrame(cut.frame.toFloat())
        val label = cut.label.ifBlank { "Frame ${cut.frame}" }
        notify("Jumped to $label")
    }

    fun addBackdropPlane(
        name: String = "Backdrop Plane",
        imagePath: String? = null,
        width: Float = 16f,
        height: Float = 9f,
        emission: Float = 1.0f
    ): String {
        val safeW = width.coerceIn(0.5f, 80f)
        val safeH = height.coerceIn(0.5f, 80f)
        val aspect = (safeW / safeH).coerceIn(0.25f, 4.0f)
        val mesh = MediaPlaneManager.createMediaPlaneMesh(aspectRatio = aspect, height = safeH)
        val count = _uiState.value.scene.nodes.count { it.name.startsWith("Backdrop") } + 1
        val finalName = if (name == "Backdrop Plane" && count > 1) "Backdrop Plane $count" else name
        val node = SceneNode(
            name = finalName,
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.PLANE,
            transform = Transform3D(position = Vec3(0f, safeH * 0.5f, -6.5f)),
            mesh = mesh,
            material = MaterialData(
                name = "$finalName Mat",
                baseColor = if (imagePath != null) 0xFFFFFFFF else 0xFF334155,
                roughness = 0.85f,
                metallic = 0.0f,
                emissionColor = if (imagePath != null) 0xFFFFFFFF else 0xFF475569,
                emissionStrength = emission.coerceIn(0f, 3f),
                texturePath = imagePath,
                cullMode = CullMode.NONE,
                unlit = emission >= 0.85f
            ),
            layerName = "Backdrop",
            castShadow = false,
            lightMask = LightMasks.SKY_BACKDROP
        )
        mutateScene { doc -> doc.copy(nodes = doc.nodes + node) }
        selectNode(node.id)
        closeModal()
        notify("Added $finalName")
        return node.id
    }

    fun deleteSelectedNode() {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene { doc ->
            doc.copy(
                nodes = doc.nodes.filterNot { it.id == selId }.map { n ->
                    if (n.parentId == selId) n.copy(parentId = null, parentBoneId = null) else n
                },
                timeline = doc.timeline.copy(
                    keyframes = doc.timeline.keyframes.filterNot { it.targetNodeId == selId },
                    clips = doc.timeline.clips.filterNot { it.targetNodeId == selId },
                    hiddenTrackNodeIds = doc.timeline.hiddenTrackNodeIds - selId,
                    lockedTrackNodeIds = doc.timeline.lockedTrackNodeIds - selId
                )
            )
        }
        _uiState.update { state ->
            val validKf = state.selectedKeyframeId?.takeIf { id -> state.scene.timeline.keyframes.any { it.id == id } }
            state.copy(
                multiSelectedNodeIds = state.multiSelectedNodeIds - selId,
                selectedKeyframeId = validKf
            )
        }
        selectNode(_uiState.value.scene.nodes.firstOrNull()?.id)
        notify("Deleted object")
    }

    fun setNodeParent(nodeId: String, parentId: String?) {
        if (nodeId == parentId) return
        if (parentId != null && wouldCreateHierarchyCycle(nodeId, parentId)) {
            notify("Cannot parent object to its own descendant")
            return
        }
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map {
                if (it.id == nodeId) it.copy(parentId = parentId, parentBoneId = null) else it
            })
        }
    }

    private fun wouldCreateHierarchyCycle(nodeId: String, candidateParentId: String): Boolean {
        val nodeMap = _uiState.value.scene.nodes.associateBy { it.id }
        var cursor: String? = candidateParentId
        val visited = HashSet<String>()
        while (cursor != null && visited.add(cursor)) {
            if (cursor == nodeId) return true
            cursor = nodeMap[cursor]?.parentId
        }
        return false
    }

    private fun isNodeLocked(nodeId: String): Boolean =
        _uiState.value.scene.timeline.lockedTrackNodeIds.contains(nodeId)

    fun updateSelectedTransform(transform: Transform3D) {
        applySelectedTransform(transform, editedProperty = null, recordUndo = false)
    }

    fun updateSelectedTransform(
        transform: Transform3D,
        editedProperty: KeyframeProperty?,
        recordUndo: Boolean = false
    ) {
        applySelectedTransform(transform, editedProperty = editedProperty, recordUndo = recordUndo)
    }

    private fun vec3Changed(a: Vec3, b: Vec3): Boolean =
        kotlin.math.abs(a.x - b.x) > 1e-4f ||
            kotlin.math.abs(a.y - b.y) > 1e-4f ||
            kotlin.math.abs(a.z - b.z) > 1e-4f

    private fun applySelectedTransform(
        transform: Transform3D,
        editedProperty: KeyframeProperty?,
        recordUndo: Boolean
    ) {
        val selId = _uiState.value.selectedNodeId ?: return
        if (isNodeLocked(selId)) {
            notify("Layer is locked on timeline")
            return
        }
        mutateScene(recordUndo = recordUndo) { doc ->
            val node = doc.nodes.firstOrNull { it.id == selId } ?: return@mutateScene doc
            var tl = doc.timeline
            val frame = tl.currentFrame.roundToInt()
            val evaluatedBefore = AnimationEvaluator.evaluate(doc, tl.currentFrame)
                .nodeStates[selId]?.transform ?: node.transform

            val hasPosKfs = tl.keyframes.any {
                it.targetNodeId == selId && it.targetBoneId == null && it.property == KeyframeProperty.POSITION
            }
            val hasRotKfs = tl.keyframes.any {
                it.targetNodeId == selId && it.targetBoneId == null && it.property == KeyframeProperty.ROTATION
            }
            val hasScaleKfs = tl.keyframes.any {
                it.targetNodeId == selId && it.targetBoneId == null && it.property == KeyframeProperty.SCALE
            }

            val posChanged = editedProperty == KeyframeProperty.POSITION || vec3Changed(transform.position, evaluatedBefore.position)
            val rotChanged = editedProperty == KeyframeProperty.ROTATION || vec3Changed(transform.rotation, evaluatedBefore.rotation)
            val scaleChanged = editedProperty == KeyframeProperty.SCALE || vec3Changed(transform.scale, evaluatedBefore.scale)

            val shouldKeyPos = (hasPosKfs || tl.autoKey) && posChanged
            val shouldKeyRot = (hasRotKfs || tl.autoKey) && rotChanged
            val shouldKeyScale = (hasScaleKfs || tl.autoKey) && scaleChanged

            if (shouldKeyPos) {
                tl = upsertKeyframeInTimeline(tl, selId, null, frame, KeyframeProperty.POSITION, transform.position)
            }
            if (shouldKeyRot) {
                tl = upsertKeyframeInTimeline(tl, selId, null, frame, KeyframeProperty.ROTATION, transform.rotation)
            }
            if (shouldKeyScale) {
                tl = upsertKeyframeInTimeline(tl, selId, null, frame, KeyframeProperty.SCALE, transform.scale)
            }

            val nextNodeTransform = Transform3D(
                position = if ((!hasPosKfs && !shouldKeyPos) || frame == 0) transform.position else node.transform.position,
                rotation = if ((!hasRotKfs && !shouldKeyRot) || frame == 0) transform.rotation else node.transform.rotation,
                scale = if ((!hasScaleKfs && !shouldKeyScale) || frame == 0) transform.scale else node.transform.scale
            )
            val updatedNodes = doc.nodes.map {
                if (it.id == selId) it.copy(transform = nextNodeTransform) else it
            }
            doc.copy(nodes = updatedNodes, timeline = tl)
        }
    }

    fun updateSelectedMaterial(material: MaterialData) {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == selId) it.copy(material = material) else it })
        }
    }

    fun importTextureForSelectedNode(uri: Uri, slot: PbrChannelSlot = _uiState.value.pendingPbrSlot) {
        val selId = _uiState.value.selectedNodeId ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val texDir = File(ctx.filesDir, "textures").apply { mkdirs() }
            val outFile = File(texDir, "mat_${slot.name.lowercase()}_${System.currentTimeMillis()}.png")
            val ok = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { input.copyTo(it) }
                }
                outFile.exists() && outFile.length() > 0
            }.getOrDefault(false)
            if (ok) {
                mutateScene { doc ->
                    doc.copy(nodes = doc.nodes.map { n ->
                        if (n.id == selId) {
                            val updatedMat = when (slot) {
                                PbrChannelSlot.ALBEDO -> n.material.copy(texturePath = outFile.absolutePath)
                                PbrChannelSlot.METALLIC -> n.material.copy(metallicMapPath = outFile.absolutePath, metallic = n.material.metallic.coerceAtLeast(0.5f))
                                PbrChannelSlot.ROUGHNESS -> n.material.copy(roughnessMapPath = outFile.absolutePath)
                                PbrChannelSlot.NORMAL -> n.material.copy(normalMapPath = outFile.absolutePath, normalStrength = n.material.normalStrength.coerceAtLeast(1.0f))
                                PbrChannelSlot.REFLECTION -> n.material.copy(reflectionMapPath = outFile.absolutePath, metallic = n.material.metallic.coerceAtLeast(0.45f))
                            }
                            n.copy(material = updatedMat)
                        } else n
                    })
                }
                notify("Applied ${slot.label} map to material")
            } else {
                notify("Unable to import ${slot.label.lowercase()} map")
            }
        }
    }

    fun clearPbrTextureSlot(slot: PbrChannelSlot) {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) {
                    val updated = when (slot) {
                        PbrChannelSlot.ALBEDO -> n.material.copy(texturePath = null, skinPreset = null)
                        PbrChannelSlot.METALLIC -> n.material.copy(metallicMapPath = null)
                        PbrChannelSlot.ROUGHNESS -> n.material.copy(roughnessMapPath = null)
                        PbrChannelSlot.NORMAL -> n.material.copy(normalMapPath = null)
                        PbrChannelSlot.REFLECTION -> n.material.copy(reflectionMapPath = null)
                    }
                    n.copy(material = updated)
                } else n
            })
        }
        notify("Cleared ${slot.label} map")
    }

    fun applySavedMaterial(entity: SavedMaterialEntity) {
        val selId = _uiState.value.selectedNodeId ?: run {
            notify("Select a 3D object to apply material")
            return
        }
        val matData = entity.toMaterialData()
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) n.copy(material = matData) else n
            })
        }
        notify("Applied material \"${entity.name}\"")
    }

    /**
     * Resolves a valid renderable 3D mesh node ID for Studio Material Vault / Material actions.
     * Never targets a LIGHT or CAMERA node; automatically falls back to the active/first mesh.
     */
    fun resolveMaterialTargetNodeId(preferredNodeId: String? = null): String? {
        val nodes = _uiState.value.scene.nodes
        fun isRenderableMesh(n: SceneNode): Boolean =
            n.mesh != null && n.nodeType != NodeType.LIGHT && n.nodeType != NodeType.CAMERA

        val preferred = preferredNodeId?.let { id -> nodes.firstOrNull { it.id == id } }
        if (preferred != null && isRenderableMesh(preferred)) return preferred.id

        val selected = _uiState.value.selectedNodeId?.let { id -> nodes.firstOrNull { it.id == id } }
        if (selected != null && isRenderableMesh(selected)) return selected.id

        return nodes.firstOrNull(::isRenderableMesh)?.id
    }

    fun applyVaultMaterialToSelected(
        material: MaterialData,
        label: String,
        targetNodeId: String? = null
    ) {
        val resolvedId = resolveMaterialTargetNodeId(targetNodeId) ?: run {
            notify("Add or select a 3D mesh object to apply material")
            return
        }
        val targetName = _uiState.value.scene.nodes.firstOrNull { it.id == resolvedId }?.name ?: "Mesh"
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == resolvedId) n.copy(material = material) else n
            })
        }
        if (_uiState.value.selectedNodeId != resolvedId) {
            _uiState.update { it.copy(selectedNodeId = resolvedId) }
        }
        notify("Applied \"$label\" to $targetName")
    }

    fun saveCurrentMaterialToLibrary(name: String, category: String = "Custom") {
        val node = selectedNode() ?: run {
            notify("Select a 3D object first")
            return
        }
        val cleanName = name.trim().ifBlank { "${node.name} Mat" }
        viewModelScope.launch {
            repository.saveCustomMaterial(cleanName, category, node.material)
            notify("Saved \"$cleanName\" to Material Library")
        }
    }

    fun deleteSavedMaterial(materialId: String) {
        viewModelScope.launch {
            repository.deleteSavedMaterial(materialId)
            notify("Deleted material from library")
        }
    }

    fun updateSelectedLight(light: LightData) {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == selId) it.copy(light = light) else it })
        }
    }

    fun updateSelectedCamera(camera: CameraData) {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                when {
                    n.id == selId -> n.copy(camera = camera)
                    camera.isActive && n.nodeType == NodeType.CAMERA && n.camera != null ->
                        n.copy(camera = n.camera.copy(isActive = false))
                    else -> n
                }
            })
        }
    }

    fun updateCameraCinematicSettings(
        nodeId: String,
        lookAtTargetNodeId: String? = null,
        clearLookAtTarget: Boolean = false,
        lookAtHeightOffset: Float? = null,
        followTargetOffset: Boolean? = null,
        shakePreset: CameraShakePreset? = null,
        shakeIntensity: Float? = null,
        dutchRollDeg: Float? = null
    ) {
        mutateScene { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == nodeId && n.nodeType == NodeType.CAMERA) {
                        val cur = n.camera ?: CameraData()
                        val resolvedTarget = when {
                            clearLookAtTarget -> null
                            lookAtTargetNodeId != null -> lookAtTargetNodeId
                            else -> cur.lookAtTargetNodeId
                        }
                        val resolvedPreset = shakePreset ?: cur.shakePreset
                        val resolvedIntensity = when {
                            shakeIntensity != null -> shakeIntensity.coerceIn(0f, 1f)
                            shakePreset == CameraShakePreset.NONE -> 0f
                            shakePreset != null && cur.shakeIntensity < 0.05f -> 0.35f
                            else -> cur.shakeIntensity
                        }
                        n.copy(
                            camera = cur.copy(
                                lookAtTargetNodeId = resolvedTarget,
                                lookAtHeightOffset = lookAtHeightOffset?.coerceIn(0f, 2.5f) ?: cur.lookAtHeightOffset,
                                followTargetOffset = followTargetOffset ?: cur.followTargetOffset,
                                shakePreset = resolvedPreset,
                                shakeIntensity = resolvedIntensity,
                                dutchRollDeg = dutchRollDeg?.coerceIn(-35f, 35f) ?: cur.dutchRollDeg
                            )
                        )
                    } else {
                        n
                    }
                }
            )
        }
    }

    fun addCameraCutAtCurrentFrame(cameraNodeId: String, blendFrames: Int = 0) {
        val docNow = _uiState.value.scene
        val camNode = docNow.nodes.firstOrNull { it.id == cameraNodeId && it.nodeType == NodeType.CAMERA } ?: return
        val cutFrame = docNow.timeline.currentFrame.toInt().coerceAtLeast(0)
        val safeBlend = blendFrames.coerceIn(0, 120)
        val marker = CameraCutMarker(
            frame = cutFrame,
            cameraNodeId = camNode.id,
            blendFrames = safeBlend,
            label = camNode.name
        )
        mutateScene { doc ->
            val updatedCuts = (doc.timeline.cameraCuts.filterNot { it.frame == cutFrame } + marker)
                .sortedBy { it.frame }
            doc.copy(timeline = doc.timeline.copy(cameraCuts = updatedCuts))
        }
        val blendNote = if (safeBlend > 0) " (${safeBlend}f smooth blend)" else ""
        notify("Camera cut → ${camNode.name} at F$cutFrame$blendNote")
    }

    fun removeCameraCut(cutId: String) {
        mutateScene { doc ->
            val updated = doc.timeline.cameraCuts.filterNot { it.id == cutId }
            doc.copy(timeline = doc.timeline.copy(cameraCuts = updated))
        }
        notify("Removed camera cut")
    }

    fun addCinematicCameraNode() {
        val docNow = _uiState.value.scene
        val existingCount = docNow.nodes.count { it.nodeType == NodeType.CAMERA }
        val nextNum = existingCount + 1
        val spawnPos = when (existingCount % 4) {
            0 -> Vec3(0f, 1.8f, 5.5f)
            1 -> Vec3(2.8f, 1.65f, 3.6f)
            2 -> Vec3(-3.0f, 1.85f, 3.8f)
            else -> Vec3(0.4f, 3.3f, 5.0f)
        }
        val defaultFov = if (existingCount == 1) 35f else 45f
        val heroTargetId = docNow.nodes.firstOrNull {
            it.nodeType == NodeType.CHARACTER ||
                (it.nodeType == NodeType.MESH && it.categoryTag != Environment3DFactory.ENV_NODE_TAG)
        }?.id

        val node = SceneNode(
            name = "Camera $nextNum",
            nodeType = NodeType.CAMERA,
            transform = Transform3D(position = spawnPos),
            camera = CameraData(
                fov = defaultFov,
                isActive = true,
                lookAtTargetNodeId = heroTargetId
            )
        )
        mutateScene { doc ->
            val updated = doc.nodes.map { n ->
                if (n.nodeType == NodeType.CAMERA && n.camera != null) {
                    n.copy(camera = n.camera.copy(isActive = false))
                } else {
                    n
                }
            } + node
            doc.copy(nodes = updated)
        }
        selectNode(node.id)
        notify("Added ${node.name} (Cinematic Angle)")
    }

    // --- Real Edit Mode Mesh Operations ---

    fun applyEditSubElementDelta(delta: Vec3) {
        val selId = _uiState.value.selectedNodeId ?: return
        if (isNodeLocked(selId)) {
            notify("Layer is locked on timeline")
            return
        }
        val sub = _uiState.value.editSubMode
        val elemIdx = _uiState.value.selectedElementIndex
        mutateScene { doc ->
            val propCfg = doc.proportionalEdit
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId && n.mesh != null) {
                    val updatedMesh = if (propCfg.enabled) {
                        val seeds = resolveSubElementSeedVertices(n.mesh, sub, elemIdx)
                        ProportionalAndMeshEditEngine.translateWithProportionalEdit(
                            mesh = n.mesh,
                            seedVertexIndices = seeds,
                            delta = delta,
                            config = propCfg
                        )
                    } else {
                        MeshEditingOps.translateSubElement(n.mesh, sub, elemIdx, delta)
                    }
                    n.copy(mesh = updatedMesh)
                } else n
            })
        }
    }

    private fun resolveSubElementSeedVertices(
        mesh: com.example.engine.model.MeshData,
        sub: EditSubMode,
        elemIdx: Int
    ): Set<Int> {
        val vCount = mesh.vertexCount
        if (vCount <= 0) return emptySet()
        return when (sub) {
            EditSubMode.VERTEX -> setOf(elemIdx.coerceIn(0, vCount - 1))
            EditSubMode.EDGE -> {
                if (mesh.triangleCount <= 0) setOf(0)
                else {
                    val t = (elemIdx / 3).coerceIn(0, mesh.triangleCount - 1)
                    val e = elemIdx.mod(3)
                    val a = mesh.indices[t * 3 + e]
                    val b = mesh.indices[t * 3 + ((e + 1) % 3)]
                    setOf(a, b)
                }
            }
            EditSubMode.FACE -> {
                if (mesh.triangleCount <= 0) setOf(0)
                else {
                    val t = elemIdx.coerceIn(0, mesh.triangleCount - 1)
                    setOf(mesh.indices[t * 3], mesh.indices[t * 3 + 1], mesh.indices[t * 3 + 2])
                }
            }
        }
    }

    fun extrudeSelectedFace(distance: Float = 0.28f) {
        val selId = _uiState.value.selectedNodeId ?: return
        val elemIdx = _uiState.value.selectedElementIndex
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId && n.mesh != null) {
                    n.copy(mesh = MeshEditingOps.extrudeFace(n.mesh, elemIdx, distance))
                } else n
            })
        }
        notify("Extruded face #$elemIdx")
    }

    fun insetSelectedFace(factor: Float = 0.28f) {
        val selId = _uiState.value.selectedNodeId ?: return
        val elemIdx = _uiState.value.selectedElementIndex
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId && n.mesh != null) {
                    n.copy(mesh = MeshEditingOps.insetFace(n.mesh, elemIdx, factor))
                } else n
            })
        }
        notify("Inset face #$elemIdx")
    }

    fun bevelSelectedMesh() {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId && n.mesh != null) {
                    n.copy(mesh = MeshEditingOps.bevelMesh(n.mesh))
                } else n
            })
        }
        notify("Beveled mesh geometry")
    }

    fun subdivideSelectedMesh() {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId && n.mesh != null) {
                    n.copy(mesh = MeshEditingOps.subdivideMesh(n.mesh))
                } else n
            })
        }
        notify("Subdivided mesh topology")
    }

    // --- Skeleton & Rigging ---

    fun attachHumanoidRigToSelected() {
        val selId = _uiState.value.selectedNodeId ?: return
        val skel = CharacterMeshBuilder.createDefaultHumanoidSkeleton(1.0f)
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) {
                    val boundMesh = n.mesh?.let { MeshEditingOps.autoBindMeshToSkeleton(it, skel) }
                    n.copy(skeleton = skel, mesh = boundMesh, nodeType = NodeType.CHARACTER)
                } else n
            })
        }
        _uiState.update { it.copy(selectedBoneId = skel.bones.first().id, editorMode = EditorMode.POSE) }
        notify("Attached 11-bone Humanoid Rig & bound skin weights")
    }

    fun addChildBone(name: String) {
        val selId = _uiState.value.selectedNodeId ?: return
        val parentBoneId = _uiState.value.selectedBoneId
        val newBone = BoneNode(
            name = name.ifBlank { "Bone" },
            parentId = parentBoneId,
            localOffset = Vec3(0f, 0.35f, 0f),
            length = 0.38f
        )
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) {
                    val bones = (n.skeleton?.bones ?: emptyList()) + newBone
                    val nextSkel = SkeletonData(bones)
                    val boundMesh = n.mesh?.let { MeshEditingOps.autoBindMeshToSkeleton(it, nextSkel) }
                    n.copy(skeleton = nextSkel, mesh = boundMesh)
                } else n
            })
        }
        selectBone(newBone.id)
        notify("Added bone ${newBone.name}")
    }

    fun renameSelectedBone(newName: String) {
        val selId = _uiState.value.selectedNodeId ?: return
        val bId = _uiState.value.selectedBoneId ?: return
        val clean = newName.trim().ifBlank { return }
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId && n.skeleton != null) {
                    n.copy(skeleton = SkeletonData(n.skeleton.bones.map { if (it.id == bId) it.copy(name = clean) else it }))
                } else n
            })
        }
    }

    fun deleteSelectedBone() {
        val selId = _uiState.value.selectedNodeId ?: return
        val bId = _uiState.value.selectedBoneId ?: return
        mutateScene { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    when {
                        n.id == selId && n.skeleton != null -> {
                            val rem = n.skeleton.bones.filterNot { it.id == bId }.map { b ->
                                if (b.parentId == bId) b.copy(parentId = null) else b
                            }
                            val nextSkel = SkeletonData(rem)
                            val reboundMesh = if (n.mesh != null && rem.isNotEmpty()) {
                                MeshEditingOps.autoBindMeshToSkeleton(n.mesh, nextSkel)
                            } else {
                                n.mesh
                            }
                            n.copy(skeleton = nextSkel, mesh = reboundMesh)
                        }
                        n.parentId == selId && n.parentBoneId == bId -> n.copy(parentBoneId = null)
                        else -> n
                    }
                },
                timeline = doc.timeline.copy(
                    keyframes = doc.timeline.keyframes.filterNot { it.targetNodeId == selId && it.targetBoneId == bId }
                )
            )
        }
        _uiState.update { state ->
            val validKf = state.selectedKeyframeId?.takeIf { id -> state.scene.timeline.keyframes.any { it.id == id } }
            state.copy(
                selectedBoneId = selectedNode()?.skeleton?.bones?.firstOrNull()?.id,
                selectedKeyframeId = validKf
            )
        }
    }

    private fun shouldUpsertBoneKeyframe(tl: TimelineState, nodeId: String, boneId: String): Boolean {
        if (tl.autoKey) return true
        return tl.keyframes.any {
            it.targetNodeId == nodeId &&
                it.targetBoneId == boneId &&
                it.property == KeyframeProperty.BONE_ROTATION
        }
    }

    fun updateSelectedBonePose(rotation: Vec3, length: Float? = null) {
        val targetNode = selectedRiggedNode() ?: return
        val selId = targetNode.id
        val bId = _uiState.value.selectedBoneId ?: targetNode.skeleton?.bones?.firstOrNull()?.id ?: return
        if (isNodeLocked(selId)) {
            notify("Layer is locked on timeline")
            return
        }
        mutateScene(recordUndo = false) { doc ->
            val updatedNodes = doc.nodes.map { n ->
                if (n.id == selId && n.skeleton != null) {
                    n.copy(skeleton = SkeletonData(n.skeleton.bones.map { b ->
                        if (b.id == bId) b.copy(poseRotation = rotation, length = length ?: b.length) else b
                    }))
                } else n
            }
            var tl = doc.timeline
            if (shouldUpsertBoneKeyframe(tl, selId, bId)) {
                tl = upsertKeyframeInTimeline(tl, selId, bId, tl.currentFrame.toInt(), KeyframeProperty.BONE_ROTATION, rotation)
            }
            doc.copy(nodes = updatedNodes, timeline = tl)
        }
    }

    fun resetSelectedSkeletonPose() {
        val targetNode = selectedRiggedNode() ?: run {
            notify("Select a rigged character first")
            return
        }
        val selId = targetNode.id
        if (isNodeLocked(selId)) {
            notify("Layer is locked on timeline")
            return
        }
        mutateScene { doc ->
            val cleanedKeys = doc.timeline.keyframes.filterNot {
                it.targetNodeId == selId && it.property == KeyframeProperty.BONE_ROTATION
            }
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == selId && n.skeleton != null) {
                        n.copy(skeleton = SkeletonData(n.skeleton.bones.map { b -> b.copy(poseRotation = Vec3.ZERO) }))
                    } else n
                },
                timeline = doc.timeline.copy(keyframes = cleanedKeys)
            )
        }
        notify("Reset \"${targetNode.name}\" armature to rest pose")
    }

    fun autoBindSelectedMesh() {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId && n.mesh != null && n.skeleton != null) {
                    n.copy(mesh = MeshEditingOps.autoBindMeshToSkeleton(n.mesh, n.skeleton))
                } else n
            })
        }
        notify("Recomputed smooth proximity bone weights")
    }

    // --- Pro Inverse Kinematics (IK) Handles ---

    fun toggleIkMode() = _uiState.update { state ->
        val nextIk = !state.ikEnabled
        val rigged = selectedRiggedNode()
        state.copy(
            ikEnabled = nextIk,
            selectedNodeId = if (nextIk && rigged != null) rigged.id else state.selectedNodeId,
            editorMode = if (nextIk && rigged != null) EditorMode.POSE else state.editorMode
        )
    }

    fun selectIkLimb(nodeId: String?, limb: IkLimb) {
        val resolvedId = nodeId ?: selectedRiggedNode()?.id
        _uiState.update { state ->
            state.copy(
                selectedNodeId = resolvedId ?: state.selectedNodeId,
                selectedIkLimb = limb,
                selectedBoneId = limb.lowerBoneId,
                editorMode = EditorMode.POSE,
                ikEnabled = true
            )
        }
    }

    fun setIkPoleAngle(deg: Float) {
        val clamped = deg.coerceIn(-90f, 90f)
        _uiState.update { it.copy(ikPoleAngle = clamped, ikEnabled = true) }
        val node = selectedRiggedNode() ?: return
        val skel = node.skeleton ?: return
        val limb = _uiState.value.selectedIkLimb ?: IkLimb.RIGHT_HAND
        val evaluated = AnimationEvaluator.evaluate(_uiState.value.scene, _uiState.value.scene.timeline.currentFrame)
        val nodeState = evaluated.nodeStates[node.id] ?: return
        val handles = IkSolver.computeIkHandleWorldPositions(skel, nodeState.worldMatrix, nodeState.boneRotations)
        val curTarget = handles[limb] ?: return
        solveIkHandleTarget(node.id, limb, curTarget)
    }

    fun toggleFootPin() {
        val next = !_uiState.value.footPinEnabled
        _uiState.update { it.copy(footPinEnabled = next, ikEnabled = if (next) true else it.ikEnabled) }
        notify(if (next) "Foot IK Ground Pin ON" else "Foot IK Ground Pin OFF")
    }

    fun solveIkHandleTarget(nodeId: String, limb: IkLimb, targetWorldPos: Vec3) {
        if (isNodeLocked(nodeId)) return
        val state = _uiState.value
        val node = state.scene.nodes.firstOrNull { it.id == nodeId } ?: return
        val skel = node.skeleton ?: return
        val evaluated = AnimationEvaluator.evaluate(state.scene, state.scene.timeline.currentFrame)
        val nodeState = evaluated.nodeStates[nodeId] ?: return

        val clampedTarget = if (state.footPinEnabled && (limb == IkLimb.LEFT_FOOT || limb == IkLimb.RIGHT_FOOT)) {
            targetWorldPos.copy(y = targetWorldPos.y.coerceAtLeast(0.02f))
        } else {
            targetWorldPos
        }

        val currentPose = skel.bones.associate { b ->
            b.id to (nodeState.boneRotations[b.id] ?: b.poseRotation)
        }
        val solved = IkSolver.solveLimbIk(
            skeleton = skel,
            nodeWorldMatrix = nodeState.worldMatrix,
            currentPose = currentPose,
            limb = limb,
            targetWorldPos = clampedTarget,
            poleAngleDeg = state.ikPoleAngle
        ) ?: return

        if (state.selectedNodeId != nodeId || !state.ikEnabled || state.editorMode != EditorMode.POSE) {
            _uiState.update {
                it.copy(
                    selectedNodeId = nodeId,
                    selectedIkLimb = limb,
                    selectedBoneId = solved.lowerBoneId,
                    ikEnabled = true,
                    editorMode = EditorMode.POSE
                )
            }
        }

        mutateScene(recordUndo = false) { doc ->
            val updatedNodes = doc.nodes.map { n ->
                if (n.id == nodeId && n.skeleton != null) {
                    val updatedBones = n.skeleton.bones.map { b ->
                        when (b.id) {
                            solved.upperBoneId -> b.copy(poseRotation = solved.upperRotation)
                            solved.lowerBoneId -> b.copy(poseRotation = solved.lowerRotation)
                            else -> b
                        }
                    }
                    n.copy(skeleton = SkeletonData(updatedBones))
                } else n
            }
            var tl = doc.timeline
            val frame = tl.currentFrame.toInt()
            if (shouldUpsertBoneKeyframe(tl, nodeId, solved.upperBoneId)) {
                tl = upsertKeyframeInTimeline(tl, nodeId, solved.upperBoneId, frame, KeyframeProperty.BONE_ROTATION, solved.upperRotation)
            }
            if (shouldUpsertBoneKeyframe(tl, nodeId, solved.lowerBoneId)) {
                tl = upsertKeyframeInTimeline(tl, nodeId, solved.lowerBoneId, frame, KeyframeProperty.BONE_ROTATION, solved.lowerRotation)
            }
            doc.copy(nodes = updatedNodes, timeline = tl)
        }
    }

    fun nudgeSelectedIkTarget(delta: Vec3) {
        val state = _uiState.value
        val node = selectedRiggedNode() ?: run {
            notify("Select a rigged character first")
            return
        }
        val limb = state.selectedIkLimb ?: IkLimb.RIGHT_HAND
        val skel = node.skeleton ?: return
        val evaluated = AnimationEvaluator.evaluate(state.scene, state.scene.timeline.currentFrame)
        val nodeState = evaluated.nodeStates[node.id] ?: return
        val handles = IkSolver.computeIkHandleWorldPositions(skel, nodeState.worldMatrix, nodeState.boneRotations)
        val cur = handles[limb] ?: return
        solveIkHandleTarget(node.id, limb, cur + delta)
    }

    fun keyframeSelectedIkLimb() {
        val node = selectedRiggedNode() ?: run {
            notify("Select a rigged character first")
            return
        }
        if (isNodeLocked(node.id)) {
            notify("Layer is locked on timeline")
            return
        }
        val limb = _uiState.value.selectedIkLimb ?: IkLimb.RIGHT_HAND
        val skel = node.skeleton ?: return
        val frame = _uiState.value.scene.timeline.currentFrame.toInt()
        val upper = skel.bones.firstOrNull { it.id == limb.upperBoneId } ?: return
        val lower = skel.bones.firstOrNull { it.id == limb.lowerBoneId } ?: return
        mutateScene { doc ->
            var tl = doc.timeline
            tl = upsertKeyframeInTimeline(tl, node.id, upper.id, frame, KeyframeProperty.BONE_ROTATION, upper.poseRotation)
            tl = upsertKeyframeInTimeline(tl, node.id, lower.id, frame, KeyframeProperty.BONE_ROTATION, lower.poseRotation)
            doc.copy(timeline = tl)
        }
        notify("Keyed ${limb.label} at F$frame")
    }

    // --- Scriptable 2-Bone & FABRIK IK, Limb Pinning, Smart In-Between & Rig Quality Audit ---

    fun applyScriptableIk(chain: IkChainKind, targetWorld: Vec3, recordUndo: Boolean = true) {
        val node = selectedRiggedNode() ?: run {
            if (recordUndo) notify("Select a rigged character first")
            return
        }
        if (isNodeLocked(node.id)) {
            if (recordUndo) notify("Layer is locked on timeline")
            return
        }
        val mappedLimb = when (chain) {
            IkChainKind.L_ARM -> IkLimb.LEFT_HAND
            IkChainKind.R_ARM -> IkLimb.RIGHT_HAND
            IkChainKind.L_LEG -> IkLimb.LEFT_FOOT
            IkChainKind.R_LEG -> IkLimb.RIGHT_FOOT
            else -> _uiState.value.selectedIkLimb
        }
        _uiState.update {
            it.copy(
                selectedNodeId = node.id,
                selectedIkLimb = mappedLimb ?: it.selectedIkLimb,
                ikEnabled = true,
                editorMode = EditorMode.POSE
            )
        }
        val frame = _uiState.value.scene.timeline.currentFrame.toInt()
        var summary = "Chain ${chain.shortLabel} not found on '${node.name}'"
        mutateScene(recordUndo = recordUndo) { doc ->
            val (updated, res) = IkSolverEngine.applySolveIkToScene(
                scene = doc,
                nodeId = node.id,
                chainRaw = chain.name,
                targetWorld = targetWorld,
                frame = frame
            )
            if (res != null) {
                summary = "${res.solverType} IK (${chain.shortLabel} @F$frame) • err ${"%.2f".format(res.errorMeters)}m"
            }
            updated
        }
        if (recordUndo) notify(summary)
    }

    fun applyLimbPin(chain: IkChainKind, pinWorld: Vec3, durationFrames: Int = 30) {
        val node = selectedRiggedNode() ?: run {
            notify("Select a rigged character first")
            return
        }
        if (isNodeLocked(node.id)) {
            notify("Layer is locked on timeline")
            return
        }
        _uiState.update {
            it.copy(
                selectedNodeId = node.id,
                ikEnabled = true,
                editorMode = EditorMode.POSE,
                footPinEnabled = if (chain == IkChainKind.L_LEG || chain == IkChainKind.R_LEG) true else it.footPinEnabled
            )
        }
        val startFrame = _uiState.value.scene.timeline.currentFrame.toInt()
        val endFrame = (startFrame + durationFrames.coerceIn(6, 240)).coerceAtMost(VideoExporter.MAX_TIMELINE_FRAMES)
        var summary = "Chain ${chain.shortLabel} not found on '${node.name}'"
        mutateScene { doc ->
            val (updated, res) = LimbPinEngine.pinLimbAcrossRange(
                scene = doc,
                nodeId = node.id,
                chainRaw = chain.name,
                pinWorld = pinWorld,
                startFrame = startFrame,
                endFrame = endFrame
            )
            if (res != null) {
                summary = "Pinned ${chain.shortLabel} F${res.startFrame}..F${res.endFrame} (${res.keyframesWritten} keys)"
            }
            updated
        }
        notify(summary)
    }

    fun clearLimbPin(chain: IkChainKind) {
        val node = selectedRiggedNode() ?: run {
            notify("Select a rigged character first")
            return
        }
        val skel = node.skeleton ?: return
        if (isNodeLocked(node.id)) {
            notify("Layer is locked on timeline")
            return
        }
        val chainBoneIds = IkSolverEngine.resolveBoneChain(skel, chain.name).map { it.id }.toSet()
        mutateScene { doc ->
            val cleanedKeys = doc.timeline.keyframes.filterNot { kf ->
                kf.targetNodeId == node.id &&
                    kf.property == KeyframeProperty.BONE_ROTATION &&
                    kf.targetBoneId in chainBoneIds
            }
            doc.copy(timeline = doc.timeline.copy(keyframes = cleanedKeys))
        }
        if (chain == IkChainKind.L_LEG || chain == IkChainKind.R_LEG) {
            _uiState.update { it.copy(footPinEnabled = false) }
        }
        notify("Cleared ${chain.shortLabel} pin on \"${node.name}\"")
    }

    fun applyMotionInbetween(style: InbetweenStyle, spanFrames: Int = 30, arcHeight: Float = 0.15f) {
        val node = selectedNode() ?: run {
            notify("Select a character or object first")
            return
        }
        if (isNodeLocked(node.id)) {
            notify("Layer is locked on timeline")
            return
        }
        val curFrame = _uiState.value.scene.timeline.currentFrame.toInt()
        val nodeKeyFrames = _uiState.value.scene.timeline.keyframes
            .filter { it.targetNodeId == node.id }
            .map { it.frame }
            .distinct()
            .sorted()
        val nextKey = nodeKeyFrames.firstOrNull { it > curFrame + 1 }
        val startFrame = curFrame
        val endFrame = (nextKey ?: (curFrame + spanFrames.coerceIn(6, 180))).coerceAtLeast(startFrame + 2)
        var summary = "In-Between applied (${style.label})"
        mutateScene { doc ->
            val (updated, res) = MotionInbetweenEngine.generateInbetween(
                scene = doc,
                nodeId = node.id,
                startFrame = startFrame,
                endFrame = endFrame,
                style = style,
                arcHeight = arcHeight
            )
            if (res != null) {
                summary = "In-Between ${res.style.label} F${res.startFrame}..F${res.endFrame} (${res.keyframesWritten} keys)"
            }
            updated
        }
        notify(summary)
    }

    fun verifySelectedRig() {
        val node = selectedNode() ?: run {
            notify("Select a rigged character first")
            return
        }
        val report = AutoRigEngine.verifyRig(node)
        notify(report.summary)
    }

    // --- Pro Pose Library (Save, Reuse, Blend, Mirror, Keyframe on Timeline) ---

    fun setPoseBlendWeight(weight: Float) =
        _uiState.update { it.copy(poseBlendWeight = weight.coerceIn(0.05f, 1.0f)) }

    fun saveCurrentPoseToLibrary(name: String, category: String = "Custom") {
        val node = selectedRiggedNode() ?: run {
            notify("Select a rigged character to save its pose")
            return
        }
        val skel = node.skeleton ?: return
        val evaluated = AnimationEvaluator.evaluate(_uiState.value.scene, _uiState.value.scene.timeline.currentFrame)
        val evalPose = evaluated.nodeStates[node.id]?.boneRotations ?: emptyMap()
        val poseMap = skel.bones.associate { b -> b.id to (evalPose[b.id] ?: b.poseRotation) }
        val cleanName = name.trim().ifBlank { "Pose ${savedPoses.value.size + 1}" }
        viewModelScope.launch {
            repository.saveCustomPose(cleanName, category, poseMap)
            notify("Saved pose \"$cleanName\" to Pose Library")
        }
    }

    fun applySavedPose(pose: SavedPoseEntity, blendWeight: Float = _uiState.value.poseBlendWeight, insertKeyframes: Boolean = false) {
        val node = selectedRiggedNode() ?: run {
            notify("Select a rigged character to apply pose")
            return
        }
        if (isNodeLocked(node.id)) {
            notify("Layer is locked on timeline")
            return
        }
        val skel = node.skeleton ?: return
        val targetMap = SceneSerializer.deserializePoseMap(pose.poseJson)
        val currentMap = skel.bones.associate { it.id to it.poseRotation }
        val blended = IkSolver.blendPoses(currentMap, targetMap, blendWeight)
        val frame = _uiState.value.scene.timeline.currentFrame.toInt()

        mutateScene { doc ->
            val updatedNodes = doc.nodes.map { n ->
                if (n.id == node.id && n.skeleton != null) {
                    n.copy(skeleton = SkeletonData(n.skeleton.bones.map { b ->
                        b.copy(poseRotation = blended[b.id] ?: b.poseRotation)
                    }))
                } else n
            }
            var tl = doc.timeline
            if (insertKeyframes || tl.autoKey) {
                for (b in skel.bones) {
                    val rot = blended[b.id] ?: b.poseRotation
                    tl = upsertKeyframeInTimeline(tl, node.id, b.id, frame, KeyframeProperty.BONE_ROTATION, rot)
                }
            }
            doc.copy(nodes = updatedNodes, timeline = tl)
        }
        selectNode(node.id)
        notify(if (insertKeyframes) "Applied & Keyed \"${pose.name}\" at F$frame" else "Applied pose \"${pose.name}\"")
    }

    fun mirrorSelectedPose(insertKeyframes: Boolean = false) {
        val node = selectedRiggedNode() ?: run {
            notify("Select a rigged character to mirror pose")
            return
        }
        if (isNodeLocked(node.id)) {
            notify("Layer is locked on timeline")
            return
        }
        val skel = node.skeleton ?: return
        val curMap = skel.bones.associate { it.id to it.poseRotation }
        val mirrored = IkSolver.mirrorPose(curMap)
        val frame = _uiState.value.scene.timeline.currentFrame.toInt()

        mutateScene { doc ->
            val updatedNodes = doc.nodes.map { n ->
                if (n.id == node.id && n.skeleton != null) {
                    n.copy(skeleton = SkeletonData(n.skeleton.bones.map { b ->
                        b.copy(poseRotation = mirrored[b.id] ?: b.poseRotation)
                    }))
                } else n
            }
            var tl = doc.timeline
            if (insertKeyframes || tl.autoKey) {
                for (b in skel.bones) {
                    val rot = mirrored[b.id] ?: b.poseRotation
                    tl = upsertKeyframeInTimeline(tl, node.id, b.id, frame, KeyframeProperty.BONE_ROTATION, rot)
                }
            }
            doc.copy(nodes = updatedNodes, timeline = tl)
        }
        notify("Mirrored pose Left ↔ Right")
    }

    fun deleteSavedPose(poseId: String) {
        viewModelScope.launch {
            repository.deleteSavedPose(poseId)
            notify("Deleted saved pose")
        }
    }

    private fun selectedRiggedNode(): SceneNode? {
        val sel = selectedNode()
        if (sel?.skeleton != null) return sel
        return _uiState.value.scene.nodes.firstOrNull { it.skeleton != null }
    }

    // --- Timeline, Keyframes & Animation Clips ---

    fun togglePlayback() = timelineController.togglePlayback()

    fun stopPlayback() = timelineController.stopPlayback()

    fun scrubPreviewFrame(frame: Float) = timelineController.scrubPreviewFrame(frame)

    fun commitPlaybackFrame() = timelineController.commitPlaybackFrameToScene()

    fun scrubToFrame(frame: Float) = timelineController.scrubToFrame(frame)

    fun stepFrame(delta: Int) = timelineController.stepFrame(delta)

    fun toggleLoop() = mutateScene(recordUndo = false) { doc ->
        doc.copy(timeline = doc.timeline.copy(isLooping = !doc.timeline.isLooping))
    }

    fun toggleAutoKey() = mutateScene(recordUndo = false) { doc ->
        doc.copy(timeline = doc.timeline.copy(autoKey = !doc.timeline.autoKey))
    }

    fun adjustTimelineZoom(factor: Float) = mutateScene(recordUndo = false) { doc ->
        doc.copy(timeline = doc.timeline.copy(zoom = (doc.timeline.zoom * factor).coerceIn(0.5f, 8.0f)))
    }

    fun setTimelineDuration(totalFrames: Int, fps: Int) {
        val safeFps = fps.coerceIn(15, 60)
        val safeFrames = totalFrames.coerceIn(30, VideoExporter.MAX_TIMELINE_FRAMES)
        mutateScene { doc ->
            val clampedCurrent = doc.timeline.currentFrame.coerceIn(0f, safeFrames.toFloat())
            doc.copy(
                timeline = doc.timeline.copy(
                    totalFrames = safeFrames,
                    fps = safeFps,
                    currentFrame = clampedCurrent
                )
            )
        }
        _uiState.update { s ->
            val exp = s.exportState
            s.copy(
                exportState = exp.copy(
                    fps = safeFps,
                    startFrame = exp.startFrame.coerceIn(0, (safeFrames - 1).coerceAtLeast(0)),
                    endFrame = safeFrames
                )
            )
        }
    }

    fun setTimelineDurationSeconds(seconds: Float, fps: Int = _uiState.value.scene.timeline.fps) {
        val safeFps = fps.coerceIn(15, 60)
        val clampedSec = seconds.coerceIn(1f, VideoExporter.MAX_TIMELINE_SECONDS.toFloat())
        val frames = (clampedSec * safeFps).roundToInt().coerceIn(30, VideoExporter.MAX_TIMELINE_FRAMES)
        setTimelineDuration(frames, safeFps)
        val label = VideoExporter.formatDurationPresetLabel(clampedSec.roundToInt())
        notify("Timeline set to $label ($frames frames @ ${safeFps} FPS)")
    }

    fun optimizeSelectedMeshLod(targetTris: Int = ModelImporter.RECOMMENDED_MOBILE_LOD_TRIANGLES) {
        val node = selectedNode() ?: run {
            notify("Select a 3D mesh object first")
            return
        }
        val mesh = node.mesh ?: run {
            notify("Selected node has no mesh geometry")
            return
        }
        val beforeTris = mesh.triangleCount
        val safeTarget = targetTris.coerceIn(500, 120_000)
        if (beforeTris <= safeTarget) {
            notify("${node.name} is already mobile-ready ($beforeTris tris)")
            return
        }
        val optimized = NativeModelingBridge.optimizeMeshLod(mesh, safeTarget)
        mutateScene { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == node.id) n.copy(mesh = optimized) else n
                }
            )
        }
        notify("Optimized ${node.name}: $beforeTris → ${optimized.triangleCount} tris (UVs & Rig preserved • 1-Tap Undo)")
    }

    fun toggleTrackVisibility(nodeId: String) = mutateScene { doc ->
        val set = doc.timeline.hiddenTrackNodeIds.toMutableSet()
        if (!set.add(nodeId)) set.remove(nodeId)
        doc.copy(timeline = doc.timeline.copy(hiddenTrackNodeIds = set))
    }

    fun toggleTrackLock(nodeId: String) = mutateScene { doc ->
        val set = doc.timeline.lockedTrackNodeIds.toMutableSet()
        if (!set.add(nodeId)) set.remove(nodeId)
        doc.copy(timeline = doc.timeline.copy(lockedTrackNodeIds = set))
    }

    fun insertKeyframeAtCurrentFrame() {
        timelineController.commitPlaybackFrameToScene()
        val node = selectedNode() ?: run {
            notify("Select an object or bone first")
            return
        }
        if (isNodeLocked(node.id)) {
            notify("Layer is locked on timeline")
            return
        }
        val frame = _uiState.value.scene.timeline.currentFrame.roundToInt()
        val mode = _uiState.value.editorMode
        val boneId = _uiState.value.selectedBoneId

        mutateScene { doc ->
            var tl = doc.timeline
            val evaluated = AnimationEvaluator.evaluate(doc, tl.currentFrame).nodeStates[node.id]
            if (mode == EditorMode.POSE && boneId != null) {
                val bone = node.skeleton?.bones?.firstOrNull { it.id == boneId }
                if (bone != null) {
                    val evalRot = evaluated?.boneRotations?.get(boneId) ?: bone.poseRotation
                    tl = upsertKeyframeInTimeline(tl, node.id, boneId, frame, KeyframeProperty.BONE_ROTATION, evalRot)
                }
            } else {
                val evalTr = evaluated?.transform ?: node.transform
                tl = upsertKeyframeInTimeline(tl, node.id, null, frame, KeyframeProperty.POSITION, evalTr.position)
                tl = upsertKeyframeInTimeline(tl, node.id, null, frame, KeyframeProperty.ROTATION, evalTr.rotation)
                tl = upsertKeyframeInTimeline(tl, node.id, null, frame, KeyframeProperty.SCALE, evalTr.scale)
            }
            doc.copy(timeline = tl)
        }
        notify("Inserted keyframe at F$frame")
    }

    fun selectKeyframe(kfId: String?) = _uiState.update { it.copy(selectedKeyframeId = kfId) }

    fun deleteSelectedKeyframe() {
        timelineController.commitPlaybackFrameToScene()
        val kfId = _uiState.value.selectedKeyframeId ?: return
        mutateScene { doc ->
            doc.copy(timeline = doc.timeline.copy(keyframes = doc.timeline.keyframes.filterNot { it.id == kfId }))
        }
        selectKeyframe(null)
        notify("Deleted keyframe")
    }

    fun duplicateSelectedKeyframe(offsetFrames: Int = 10) {
        val kf = _uiState.value.scene.timeline.keyframes.firstOrNull { it.id == _uiState.value.selectedKeyframeId } ?: return
        val targetF = (kf.frame + offsetFrames).coerceIn(0, _uiState.value.scene.timeline.totalFrames)
        val dup = kf.copy(id = UUID.randomUUID().toString(), frame = targetF)
        mutateScene { doc ->
            val filtered = doc.timeline.keyframes.filterNot {
                it.targetNodeId == dup.targetNodeId &&
                    it.targetBoneId == dup.targetBoneId &&
                    it.frame == targetF &&
                    it.property == dup.property
            }
            doc.copy(timeline = doc.timeline.copy(keyframes = filtered + dup))
        }
        selectKeyframe(dup.id)
        notify("Duplicated keyframe to F$targetF")
    }

    fun copySelectedKeyframe() {
        val kf = _uiState.value.scene.timeline.keyframes.firstOrNull { it.id == _uiState.value.selectedKeyframeId } ?: return
        _uiState.update { it.copy(copiedKeyframe = kf) }
        notify("Copied keyframe")
    }

    fun pasteKeyframeAtPlayhead() {
        timelineController.commitPlaybackFrameToScene()
        val clipKf = _uiState.value.copiedKeyframe ?: return
        val frame = _uiState.value.scene.timeline.currentFrame.toInt()
        val pasted = clipKf.copy(id = UUID.randomUUID().toString(), frame = frame)
        mutateScene { doc ->
            val filtered = doc.timeline.keyframes.filterNot {
                it.targetNodeId == pasted.targetNodeId &&
                    it.targetBoneId == pasted.targetBoneId &&
                    it.frame == frame &&
                    it.property == pasted.property
            }
            doc.copy(timeline = doc.timeline.copy(keyframes = filtered + pasted))
        }
        selectKeyframe(pasted.id)
        notify("Pasted keyframe at F$frame")
    }

    fun moveSelectedKeyframe(newFrame: Int) {
        val kfId = _uiState.value.selectedKeyframeId ?: return
        val existing = _uiState.value.scene.timeline.keyframes.firstOrNull { it.id == kfId } ?: return
        val clamped = newFrame.coerceIn(0, _uiState.value.scene.timeline.totalFrames)
        mutateScene { doc ->
            val updated = doc.timeline.keyframes.filterNot {
                it.id != kfId &&
                    it.targetNodeId == existing.targetNodeId &&
                    it.targetBoneId == existing.targetBoneId &&
                    it.frame == clamped &&
                    it.property == existing.property
            }.map {
                if (it.id == kfId) it.copy(frame = clamped) else it
            }
            doc.copy(timeline = doc.timeline.copy(keyframes = updated))
        }
    }

    fun updateSelectedKeyframeInterpolation(type: InterpolationType) {
        val kfId = _uiState.value.selectedKeyframeId ?: return
        mutateScene { doc ->
            doc.copy(timeline = doc.timeline.copy(keyframes = doc.timeline.keyframes.map {
                if (it.id == kfId) it.copy(interpolation = type) else it
            }))
        }
        notify("Easing curve: ${type.label}")
    }

    fun applyAnimationPresetToSelected(preset: AnimationPresetInfo) {
        val node = selectedNode() ?: _uiState.value.scene.nodes.firstOrNull { it.skeleton != null }
        if (node == null) {
            notify("Add a rigged character to apply skeletal animation")
            return
        }
        val start = _uiState.value.scene.timeline.currentFrame.toInt()
        val clip = AnimationClipTrack(
            targetNodeId = node.id,
            clipName = preset.name,
            presetId = preset.id,
            startFrame = start,
            durationFrames = preset.defaultDurationFrames,
            speed = 1.0f,
            loop = true,
            colorHex = preset.accentHex
        )
        mutateScene { doc ->
            // Ensure character has a skeleton if applying to a plain mesh
            val ensuredNodes = doc.nodes.map { n ->
                if (n.id == node.id && n.skeleton == null) {
                    val sk = CharacterMeshBuilder.createDefaultHumanoidSkeleton(1.0f)
                    n.copy(skeleton = sk, mesh = n.mesh?.let { MeshEditingOps.autoBindMeshToSkeleton(it, sk) })
                } else n
            }
            doc.copy(
                nodes = ensuredNodes,
                timeline = doc.timeline.copy(clips = doc.timeline.clips + clip)
            )
        }
        selectNode(node.id)
        closeModal()
        notify("Applied ${preset.name} to ${node.name}")
    }

    private fun resolveModularTargetNode(doc: SceneDocument, preferredNodeId: String?): SceneNode? {
        val preferred = preferredNodeId?.let { id -> doc.nodes.firstOrNull { it.id == id } }
        if (preferred != null && (preferred.skeleton != null || preferred.mesh != null)) return preferred
        return doc.nodes.firstOrNull { it.skeleton != null }
            ?: doc.nodes.firstOrNull { it.mesh != null }
    }

    private fun buildSceneWithModularSelection(
        doc: SceneDocument,
        node: SceneNode,
        selection: com.example.engine.animation.ModularControlSelection,
        start: Int
    ): SceneDocument {
        val encoded = com.example.engine.animation.ModularActionEngine.encodeSelection(selection)
        val existingCovering = doc.timeline.clips.lastOrNull { clip ->
            clip.targetNodeId == node.id &&
                com.example.engine.animation.ModularActionEngine.isModularClipPresetId(clip.presetId) &&
                clip.startFrame == start
        }

        val updatedClips = if (!selection.hasAnySelection()) {
            val activeAtPlayhead = doc.timeline.clips.lastOrNull { clip ->
                clip.targetNodeId == node.id &&
                    com.example.engine.animation.ModularActionEngine.isModularClipPresetId(clip.presetId) &&
                    start >= clip.startFrame && (clip.loop || start <= clip.startFrame + clip.durationFrames)
            }
            if (activeAtPlayhead != null) doc.timeline.clips.filterNot { it.id == activeAtPlayhead.id }
            else doc.timeline.clips
        } else if (existingCovering != null) {
            doc.timeline.clips.map { clip ->
                if (clip.id == existingCovering.id) {
                    clip.copy(
                        clipName = selection.buildDisplayName(),
                        presetId = encoded,
                        durationFrames = selection.durationFrames.coerceAtLeast(15),
                        speed = 1.0f
                    )
                } else clip
            }
        } else {
            val newClip = AnimationClipTrack(
                targetNodeId = node.id,
                clipName = selection.buildDisplayName(),
                presetId = encoded,
                startFrame = start,
                durationFrames = selection.durationFrames.coerceAtLeast(15),
                speed = 1.0f,
                loop = true,
                colorHex = 0xFF3B82F6
            )
            doc.timeline.clips + newClip
        }

        return doc.copy(timeline = doc.timeline.copy(clips = updatedClips))
    }

    fun getActiveModularSelectionForSelected(): com.example.engine.animation.ModularControlSelection {
        val state = _uiState.value
        val baseDoc = modularPreviewSnapshot ?: state.scene
        val node = resolveModularTargetNode(baseDoc, state.selectedNodeId)
            ?: return com.example.engine.animation.ModularControlSelection()
        val frame = baseDoc.timeline.currentFrame
        val modularClips = baseDoc.timeline.clips
            .filter {
                it.enabled && it.targetNodeId == node.id &&
                    com.example.engine.animation.ModularActionEngine.isModularClipPresetId(it.presetId)
            }
            .sortedBy { it.startFrame }
        val covering = modularClips.lastOrNull { clip ->
            val endFrame = clip.startFrame + clip.durationFrames
            frame >= clip.startFrame && (clip.loop || frame <= endFrame)
        } ?: modularClips.lastOrNull()
        covering?.let {
            com.example.engine.animation.ModularActionEngine.decodeSelection(it.presetId, it.durationFrames)
        }?.let { return it }

        // If a Full-Body animation clip is active on this character, pre-populate its linked channels
        val fullBodyClips = baseDoc.timeline.clips
            .filter {
                it.enabled && it.targetNodeId == node.id &&
                    com.example.engine.animation.FullBodyAnimationCatalog.isFullBodyClipPresetId(it.presetId)
            }
            .sortedBy { it.startFrame }
        val activeFullBody = fullBodyClips.lastOrNull { clip ->
            val endFrame = clip.startFrame + clip.durationFrames
            frame >= clip.startFrame && (clip.loop || frame <= endFrame)
        } ?: fullBodyClips.lastOrNull()
        val animId = activeFullBody?.let {
            com.example.engine.animation.FullBodyAnimationCatalog.decodeClipId(it.presetId)
        }
        return if (animId != null) {
            com.example.engine.animation.FullBodyAnimationCatalog.toLinkedModularSelection(
                animId = animId,
                durationFrames = activeFullBody.durationFrames
            )
        } else {
            com.example.engine.animation.ModularControlSelection()
        }
    }

    fun beginModularControlPreview() {
        if (modularPreviewSnapshot == null) {
            val cur = _uiState.value.scene
            modularPreviewSnapshot = cur.copy(timeline = cur.timeline.copy(isPlaying = false))
        }
    }

    fun updateModularControlPreview(selection: com.example.engine.animation.ModularControlSelection) {
        val baseDoc = modularPreviewSnapshot ?: _uiState.value.scene.let { cur ->
            cur.copy(timeline = cur.timeline.copy(isPlaying = false)).also { modularPreviewSnapshot = it }
        }
        val node = resolveModularTargetNode(baseDoc, _uiState.value.selectedNodeId) ?: return
        val start = baseDoc.timeline.currentFrame.toInt()
        val rawPreview = buildSceneWithModularSelection(baseDoc, node, selection, start)
        val previewDoc = rawPreview.copy(
            timeline = rawPreview.timeline.copy(
                currentFrame = start.toFloat(),
                isLooping = true,
                isPlaying = true
            )
        )
        _uiState.update { it.copy(scene = previewDoc, selectedNodeId = node.id) }
        if (!timelineController.isPlaybackActive) {
            timelineController.startPlayback()
        }
    }

    fun revertModularControlPreview() {
        timelineController.stopPlayback()
        val snap = modularPreviewSnapshot ?: return
        _uiState.update { it.copy(scene = snap.copy(timeline = snap.timeline.copy(isPlaying = false))) }
    }

    fun cancelModularControlPreview() {
        timelineController.stopPlayback()
        val snap = modularPreviewSnapshot
        modularPreviewSnapshot = null
        _uiState.update { state ->
            val restored = snap ?: state.scene
            state.copy(
                scene = restored.copy(timeline = restored.timeline.copy(isPlaying = false)),
                activeModal = EditorModalSheet.NONE
            )
        }
    }

    fun applyModularControlSelection(selection: com.example.engine.animation.ModularControlSelection) {
        timelineController.stopPlayback()
        val baseDoc = modularPreviewSnapshot ?: _uiState.value.scene
        modularPreviewSnapshot = null
        val node = resolveModularTargetNode(baseDoc, _uiState.value.selectedNodeId)
        if (node == null) {
            _uiState.update { it.copy(scene = baseDoc, activeModal = EditorModalSheet.NONE) }
            notify("Add a character or 3D mesh to apply Action Controls")
            return
        }
        val start = baseDoc.timeline.currentFrame.toInt()
        val finalDoc = buildSceneWithModularSelection(baseDoc, node, selection, start)

        _uiState.update { state ->
            historyController.pushUndo(baseDoc)
            state.copy(
                scene = finalDoc,
                selectedNodeId = node.id,
                activeModal = EditorModalSheet.NONE,
                canUndo = historyController.canUndo,
                canRedo = false,
                isDirty = true
            )
        }
        scheduleRecoveryAutosave()
        val msg = if (selection.hasAnySelection()) {
            "Applied ${selection.buildDisplayName()} to ${node.name}"
        } else {
            "Reset modular controls on ${node.name}"
        }
        notify(msg)
    }

    // --- 100+ Full-Body 3D Animation Library (5-Angle Preview, Auto-Face & 1-Tap Apply) ---

    private fun buildSceneWithFullBodyAnimation(
        doc: SceneDocument,
        node: SceneNode,
        animId: String,
        start: Int,
        autoFaceAngleDeg: Float?
    ): SceneDocument {
        val spec = com.example.engine.animation.FullBodyAnimationCatalog.byId(animId) ?: return doc
        val encoded = com.example.engine.animation.FullBodyAnimationCatalog.encodeClipId(spec.id)

        // Remove any previous modular override at the exact same start frame so the newly chosen full-body clip plays cleanly
        val cleanedClips = doc.timeline.clips.filterNot { clip ->
            clip.targetNodeId == node.id &&
                com.example.engine.animation.ModularActionEngine.isModularClipPresetId(clip.presetId) &&
                clip.startFrame == start
        }

        val existingCovering = cleanedClips.lastOrNull { clip ->
            clip.targetNodeId == node.id &&
                com.example.engine.animation.FullBodyAnimationCatalog.isFullBodyClipPresetId(clip.presetId) &&
                clip.startFrame == start
        }

        val updatedClips = if (existingCovering != null) {
            cleanedClips.map { clip ->
                if (clip.id == existingCovering.id) {
                    clip.copy(
                        clipName = spec.name,
                        presetId = encoded,
                        durationFrames = spec.defaultDurationFrames.coerceAtLeast(15),
                        speed = 1.0f,
                        loop = spec.isLooping
                    )
                } else clip
            }
        } else {
            val newClip = AnimationClipTrack(
                targetNodeId = node.id,
                clipName = spec.name,
                presetId = encoded,
                startFrame = start,
                durationFrames = spec.defaultDurationFrames.coerceAtLeast(15),
                speed = 1.0f,
                loop = spec.isLooping,
                colorHex = if (spec.isLooping) 0xFF3B82F6 else 0xFF06B6D4
            )
            cleanedClips + newClip
        }

        val updatedNodes = if (autoFaceAngleDeg != null && autoFaceAngleDeg.isFinite()) {
            doc.nodes.map { n ->
                if (n.id == node.id) {
                    n.copy(
                        transform = n.transform.copy(
                            rotation = n.transform.rotation.copy(y = autoFaceAngleDeg)
                        )
                    )
                } else n
            }
        } else {
            doc.nodes
        }

        return doc.copy(
            nodes = updatedNodes,
            timeline = doc.timeline.copy(clips = updatedClips)
        )
    }

    fun getActiveFullBodyAnimIdForSelected(): String? {
        val state = _uiState.value
        val baseDoc = fullBodyPreviewSnapshot ?: state.scene
        val node = resolveModularTargetNode(baseDoc, state.selectedNodeId) ?: return null
        val frame = baseDoc.timeline.currentFrame
        val fullBodyClips = baseDoc.timeline.clips
            .filter {
                it.enabled && it.targetNodeId == node.id &&
                    com.example.engine.animation.FullBodyAnimationCatalog.isFullBodyClipPresetId(it.presetId)
            }
            .sortedBy { it.startFrame }
        val covering = fullBodyClips.lastOrNull { clip ->
            val endFrame = clip.startFrame + clip.durationFrames
            frame >= clip.startFrame && (clip.loop || frame <= endFrame)
        } ?: fullBodyClips.lastOrNull()
        return covering?.let {
            com.example.engine.animation.FullBodyAnimationCatalog.decodeClipId(it.presetId)
        }
    }

    fun beginFullBodyPreview() {
        if (fullBodyPreviewSnapshot == null) {
            val cur = _uiState.value.scene
            fullBodyPreviewSnapshot = cur.copy(timeline = cur.timeline.copy(isPlaying = false))
        }
    }

    fun updateFullBodyPreview(animId: String, autoFaceAngleDeg: Float?) {
        val baseDoc = fullBodyPreviewSnapshot ?: _uiState.value.scene.let { cur ->
            cur.copy(timeline = cur.timeline.copy(isPlaying = false)).also { fullBodyPreviewSnapshot = it }
        }
        val node = resolveModularTargetNode(baseDoc, _uiState.value.selectedNodeId) ?: return
        val start = baseDoc.timeline.currentFrame.toInt()
        val rawPreview = buildSceneWithFullBodyAnimation(baseDoc, node, animId, start, autoFaceAngleDeg)
        val previewDoc = rawPreview.copy(
            timeline = rawPreview.timeline.copy(
                currentFrame = start.toFloat(),
                isLooping = true,
                isPlaying = true
            )
        )
        _uiState.update { it.copy(scene = previewDoc, selectedNodeId = node.id) }
        if (!timelineController.isPlaybackActive) {
            timelineController.startPlayback()
        }
    }

    fun revertFullBodyPreview() {
        timelineController.stopPlayback()
        val snap = fullBodyPreviewSnapshot ?: return
        _uiState.update { it.copy(scene = snap.copy(timeline = snap.timeline.copy(isPlaying = false))) }
    }

    fun cancelFullBodyPreview() {
        timelineController.stopPlayback()
        val snap = fullBodyPreviewSnapshot
        fullBodyPreviewSnapshot = null
        _uiState.update { state ->
            val restored = snap ?: state.scene
            state.copy(
                scene = restored.copy(timeline = restored.timeline.copy(isPlaying = false)),
                activeModal = EditorModalSheet.NONE
            )
        }
    }

    fun applyFullBodyAnimation(animId: String, autoFaceAngleDeg: Float?) {
        timelineController.stopPlayback()
        val baseDoc = fullBodyPreviewSnapshot ?: _uiState.value.scene
        fullBodyPreviewSnapshot = null
        val node = resolveModularTargetNode(baseDoc, _uiState.value.selectedNodeId)
        if (node == null) {
            _uiState.update { it.copy(scene = baseDoc, activeModal = EditorModalSheet.NONE) }
            notify("Add a character or 3D mesh to apply Animations")
            return
        }
        val spec = com.example.engine.animation.FullBodyAnimationCatalog.byId(animId) ?: return
        val start = baseDoc.timeline.currentFrame.toInt()
        val finalDoc = buildSceneWithFullBodyAnimation(baseDoc, node, spec.id, start, autoFaceAngleDeg)

        _uiState.update { state ->
            historyController.pushUndo(baseDoc)
            state.copy(
                scene = finalDoc,
                selectedNodeId = node.id,
                activeModal = EditorModalSheet.NONE,
                canUndo = historyController.canUndo,
                canRedo = false,
                isDirty = true
            )
        }
        scheduleRecoveryAutosave()
        val angleSuffix = if (autoFaceAngleDeg != null) " (${autoFaceAngleDeg.toInt()}°)" else ""
        notify("Applied ${spec.name}$angleSuffix to ${node.name}")
    }

    fun updateClip(clip: AnimationClipTrack) = mutateScene { doc ->
        doc.copy(timeline = doc.timeline.copy(clips = doc.timeline.clips.map { if (it.id == clip.id) clip else it }))
    }

    fun deleteClip(clipId: String) = mutateScene { doc ->
        doc.copy(timeline = doc.timeline.copy(clips = doc.timeline.clips.filterNot { it.id == clipId }))
    }

    // --- Library, Custom Character Creator & Blender Model Import ---

    fun addLibraryAssetToScene(asset: LibraryAssetEntity) {
        safeLaunch("Could not add asset") {
            val node = repository.instantiateAssetNode(asset)
            if (_uiState.value.destination == AppDestination.HUB) {
                val doc = repository.createBlankProject("${asset.name} Scene")
                val updated = doc.copy(nodes = doc.nodes.filterNot { it.primitiveKind == PrimitiveKind.CUBE } + node)
                repository.saveProject(updated)
                openSceneInEditor(updated)
            } else {
                val offsetX = (_uiState.value.scene.nodes.count { it.nodeType == NodeType.CHARACTER } * 1.15f)
                val placed = node.copy(transform = node.transform.copy(position = Vec3(offsetX, 0f, 0f)))
                mutateScene { it.copy(nodes = it.nodes + placed) }
                selectNode(placed.id)
                closeModal()
            }
            notify("Added ${asset.name} to scene")
        }
    }

    fun togglePinAsset(asset: LibraryAssetEntity) {
        safeLaunch("Could not update pin") { repository.togglePinAsset(asset) }
    }

    fun renameAsset(assetId: String, newName: String) {
        safeLaunch("Could not rename asset") { repository.renameAsset(assetId, newName) }
    }

    fun deleteAsset(asset: LibraryAssetEntity) {
        safeLaunch("Could not delete asset") {
            repository.deleteAsset(asset)
            notify("Removed ${asset.name}")
        }
    }

    fun importExternalModel(uri: Uri, addToCurrentScene: Boolean) {
        safeLaunch("Import failed") {
            val preInfo = withContext(Dispatchers.IO) {
                com.example.engine.io.CityStreamingEngine.inspectUriForSmartCityGuard(
                    context = getApplication(),
                    uri = uri,
                    addToCurrentScene = addToCurrentScene
                )
            }
            if (preInfo != null && preInfo.requiresGuardSheet) {
                _uiState.update { it.copy(pendingSmartCityImport = preInfo) }
                return@safeLaunch
            }
            val report = withContext(Dispatchers.IO) {
                try {
                    ModelImporter.importFromUri(getApplication(), uri)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    com.example.engine.model.ImportInspectionReport(
                        fileName = uri.lastPathSegment ?: "model",
                        format = "UNKNOWN",
                        supported = false,
                        notes = listOf("Could not import model: ${t.message ?: "unsupported or corrupted file"}")
                    )
                }
            }
            finalizeImportedReport(report, addToCurrentScene)
        }
    }

    fun dismissSmartCityImport() {
        _uiState.update { it.copy(pendingSmartCityImport = null) }
    }

    fun confirmSmartCityImport(
        preset: com.example.engine.io.SmartCityImportPreset,
        lodDistanceM: Float,
        farCullDistanceM: Float,
        dedupTextures: Boolean
    ) {
        val pending = _uiState.value.pendingSmartCityImport ?: return
        _uiState.update { it.copy(pendingSmartCityImport = null) }
        safeLaunch("Smart City import failed") {
            val report = withContext(Dispatchers.IO) {
                try {
                    com.example.engine.io.CityStreamingEngine.streamImportLargeScene(
                        context = getApplication(),
                        uri = pending.uri,
                        preset = preset,
                        lodDistanceM = lodDistanceM,
                        farCullDistanceM = farCullDistanceM,
                        dedupTextures = dedupTextures
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    com.example.engine.model.ImportInspectionReport(
                        fileName = pending.fileName,
                        format = pending.format,
                        supported = false,
                        notes = listOf("Smart City streaming failed: ${t.message ?: "corrupted or unsupported file"}")
                    )
                }
            }
            finalizeImportedReport(report, pending.addToCurrentScene)
        }
    }

    private suspend fun finalizeImportedReport(
        report: com.example.engine.model.ImportInspectionReport,
        addToCurrentScene: Boolean
    ) {
        if (report.supported && report.importedNode != null) {
            repository.saveCustomNodeToLibrary(
                node = report.importedNode,
                assetCategory = if (report.boneCount > 0) AssetCategory.CHARACTERS else AssetCategory.MODELS,
                characterCategory = CharacterCategory.BLENDER
            )
            if (addToCurrentScene && _uiState.value.destination == AppDestination.EDITOR) {
                mutateScene { it.copy(nodes = it.nodes + report.importedNode) }
                selectNode(report.importedNode.id)
            }
        }
        _uiState.update { it.copy(importReport = report) }
    }

    fun updateCreatorSpec(transform: (CharacterBuildSpec) -> CharacterBuildSpec) {
        _uiState.update { it.copy(creatorSpec = transform(it.creatorSpec)) }
    }

    fun saveCustomCharacterFromCreator(openInScene: Boolean) {
        safeLaunch("Could not save character") {
            val spec = _uiState.value.creatorSpec
            val node = withContext(Dispatchers.Default) {
                CharacterMeshBuilder.buildRiggedCharacterNode(spec)
            }
            repository.saveCustomNodeToLibrary(
                node = node,
                assetCategory = AssetCategory.CHARACTERS,
                characterCategory = spec.category,
                costumePreset = spec.costume,
                secondaryColorHex = spec.secondaryColor,
                archetype = spec.bodyType
            )
            if (openInScene) {
                if (_uiState.value.destination == AppDestination.EDITOR) {
                    mutateScene { it.copy(nodes = it.nodes + node) }
                    selectNode(node.id)
                } else {
                    val doc = repository.createBlankProject("${spec.name} Stage")
                    val updated = doc.copy(nodes = doc.nodes.filterNot { it.primitiveKind == PrimitiveKind.CUBE } + node)
                    repository.saveProject(updated)
                    openSceneInEditor(updated)
                }
            }
            notify("Saved \"${spec.name}\" to local Character Library")
        }
    }

    // --- Offline Rendering & Export (MP4 & GLB) ---

    fun updateExportConfig(
        format: ExportFormat = _uiState.value.exportState.format,
        resolution: ExportResolution = _uiState.value.exportState.resolution,
        fps: Int = _uiState.value.exportState.fps,
        startFrame: Int = _uiState.value.exportState.startFrame,
        endFrame: Int = _uiState.value.exportState.endFrame,
        quality: RenderQuality = _uiState.value.exportState.quality,
        imageCodec: ImageSequenceCodec = _uiState.value.exportState.imageCodec
    ) = exportController.updateExportConfig(
        format = format,
        resolution = resolution,
        fps = fps,
        startFrame = startFrame,
        endFrame = endFrame,
        quality = quality,
        imageCodec = imageCodec
    )

    fun updateExportProSettings(
        videoCodec: VideoCodec = _uiState.value.exportState.videoCodec,
        algorithmMode: RenderAlgorithmMode = _uiState.value.exportState.algorithmMode,
        sharpness: Float = _uiState.value.exportState.sharpness,
        detailClarity: Float = _uiState.value.exportState.detailClarity,
        cinemaTone: Boolean = _uiState.value.exportState.cinemaTone
    ) = exportController.updateExportProSettings(
        videoCodec = videoCodec,
        algorithmMode = algorithmMode,
        sharpness = sharpness,
        detailClarity = detailClarity,
        cinemaTone = cinemaTone
    )

    fun startExport() = exportController.startExport()

    fun cancelExport() = exportController.cancelExport()

    // --- Phase B & C Pro 3D Studio Actions ---

    fun toggleOutliner(open: Boolean = !_uiState.value.outlinerOpen) {
        _uiState.update { it.copy(outlinerOpen = open) }
    }

    fun toggleMaterialStrip(open: Boolean = !_uiState.value.materialStripOpen) {
        _uiState.update { it.copy(materialStripOpen = open) }
    }

    fun deselectAll() {
        _uiState.update {
            it.copy(
                selectedNodeId = null,
                selectedBoneId = null,
                materialStripOpen = false,
                editorMode = EditorMode.OBJECT
            )
        }
    }

    fun toggleNodeMultiSelect(nodeId: String) {
        _uiState.update { s ->
            val next = s.multiSelectedNodeIds.toMutableSet()
            if (!next.add(nodeId)) next.remove(nodeId)
            s.copy(multiSelectedNodeIds = next)
        }
    }

    fun renameNode(nodeId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == nodeId) it.copy(name = clean) else it })
        }
        notify("Renamed to \"$clean\"")
    }

    fun toggleNodeVisibility(nodeId: String) {
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == nodeId) it.copy(visible = !it.visible) else it })
        }
    }

    fun attachNodeToBone(nodeId: String, targetCharId: String, boneId: String) {
        if (nodeId == targetCharId) return
        if (wouldCreateHierarchyCycle(nodeId, targetCharId)) {
            notify("Cannot attach object to its own descendant")
            return
        }
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == nodeId) {
                    n.copy(
                        parentId = targetCharId,
                        parentBoneId = boneId,
                        transform = Transform3D(position = Vec3(0f, 0.12f, 0.08f), rotation = Vec3.ZERO, scale = n.transform.scale)
                    )
                } else n
            })
        }
        notify("Attached to bone \"$boneId\"")
    }

    fun detachNodeFromParent(nodeId: String) {
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == nodeId) n.copy(parentId = null, parentBoneId = null) else n
            })
        }
        notify("Detached from parent")
    }

    fun applyGizmoDrag(
        axis: GizmoAxisHit,
        tool: TransformTool,
        worldDelta: Vec3,
        dpDx: Float,
        dpDy: Float,
        rotateAngleDeg: Float = 0f
    ) {
        val sel = selectedNode() ?: return
        if (isNodeLocked(sel.id)) return
        if (axis == GizmoAxisHit.EYE_LOOK_AT && sel.skeleton != null) {
            // Intuitive Eye Look-At drag rotates the character's head toward the dragged target
            val headBone = sel.skeleton.bones.firstOrNull { it.id.contains("head", ignoreCase = true) } ?: return
            val curRot = headBone.poseRotation
            val nextRot = Vec3(
                (curRot.x + dpDy * 0.45f).coerceIn(-35f, 35f),
                (curRot.y + dpDx * 0.65f).coerceIn(-65f, 65f),
                curRot.z
            )
            mutateScene(recordUndo = false) { doc ->
                doc.copy(nodes = doc.nodes.map { n ->
                    if (n.id == sel.id && n.skeleton != null) {
                        n.copy(skeleton = n.skeleton.copy(bones = n.skeleton.bones.map { b ->
                            if (b.id == headBone.id) b.copy(poseRotation = nextRot) else b
                        }))
                    } else n
                })
            }
            return
        }

        // In Modeling Edit Mode, dragging the Move gizmo directly translates the active Vertex/Edge/Face
        val ui = _uiState.value
        if (ui.editorMode == EditorMode.EDIT && tool == TransformTool.MOVE && axis != GizmoAxisHit.ROOT_RING && sel.mesh != null) {
            val sx = sel.transform.scale.x.let { if (kotlin.math.abs(it) < 0.05f) 1f else it }
            val sy = sel.transform.scale.y.let { if (kotlin.math.abs(it) < 0.05f) 1f else it }
            val sz = sel.transform.scale.z.let { if (kotlin.math.abs(it) < 0.05f) 1f else it }
            val localDelta = Vec3(worldDelta.x / sx, worldDelta.y / sy, worldDelta.z / sz)
            val sub = ui.editSubMode
            val elemIdx = ui.selectedElementIndex
            mutateScene(recordUndo = false) { doc ->
                doc.copy(nodes = doc.nodes.map { n ->
                    if (n.id == sel.id && n.mesh != null) {
                        n.copy(mesh = MeshEditingOps.translateSubElement(n.mesh, sub, elemIdx, localDelta))
                    } else n
                })
            }
            return
        }

        val evaluated = AnimationEvaluator.evaluate(ui.scene, ui.scene.timeline.currentFrame)
        val cur = evaluated.nodeStates[sel.id]?.transform ?: sel.transform
        val editedProperty: KeyframeProperty?
        val next = when {
            axis == GizmoAxisHit.ROOT_RING || tool == TransformTool.MOVE -> {
                editedProperty = KeyframeProperty.POSITION
                val localMoveDelta = if (sel.parentId != null) {
                    val parentMat = evaluated.nodeStates[sel.parentId]?.worldMatrix
                    if (parentMat != null) {
                        val invParent = Math3D.invert(parentMat)
                        Vec3(
                            invParent[0] * worldDelta.x + invParent[4] * worldDelta.y + invParent[8] * worldDelta.z,
                            invParent[1] * worldDelta.x + invParent[5] * worldDelta.y + invParent[9] * worldDelta.z,
                            invParent[2] * worldDelta.x + invParent[6] * worldDelta.y + invParent[10] * worldDelta.z
                        )
                    } else worldDelta
                } else {
                    worldDelta
                }
                cur.copy(position = cur.position + localMoveDelta)
            }
            tool == TransformTool.ROTATE -> {
                editedProperty = KeyframeProperty.ROTATION
                val rawDeg = if (rotateAngleDeg != 0f && rotateAngleDeg.isFinite()) {
                    rotateAngleDeg
                } else {
                    (dpDx - dpDy) * 1.15f
                }
                val degDelta = rawDeg.coerceIn(-45f, 45f)
                val axisIdx = when (axis) {
                    GizmoAxisHit.X -> 0
                    GizmoAxisHit.Y -> 1
                    GizmoAxisHit.Z -> 2
                    else -> 1
                }
                val nextRot = Math3D.rotateEulerAroundLocalAxis(cur.rotation, axisIdx, degDelta)
                cur.copy(rotation = nextRot)
            }
            tool == TransformTool.SCALE -> {
                editedProperty = KeyframeProperty.SCALE
                // Proportional (exponential) scaling normalized by camera distance so scaling feels
                // silky and predictable from 0.01x miniature props up to 100x giant characters!
                val axisDelta = when (axis) {
                    GizmoAxisHit.X -> worldDelta.x
                    GizmoAxisHit.Y -> worldDelta.y
                    GizmoAxisHit.Z -> worldDelta.z
                    else -> (dpDx - dpDy) * 0.015f
                }
                val camDist = ui.scene.viewportCamera.distance.coerceIn(
                    SceneViewportPicker.MIN_CAMERA_DISTANCE,
                    SceneViewportPicker.MAX_CAMERA_DISTANCE
                )
                val refSpan = (camDist * 0.22f).coerceAtLeast(0.18f)
                val logStep = (axisDelta / refSpan).coerceIn(-0.45f, 0.45f)
                val mult = kotlin.math.exp(logStep)
                val minS = SceneViewportPicker.MIN_NODE_SCALE
                val maxS = SceneViewportPicker.MAX_NODE_SCALE
                val nextScale = when (axis) {
                    GizmoAxisHit.X -> Vec3((cur.scale.x * mult).coerceIn(minS, maxS), cur.scale.y, cur.scale.z)
                    GizmoAxisHit.Y -> Vec3(cur.scale.x, (cur.scale.y * mult).coerceIn(minS, maxS), cur.scale.z)
                    GizmoAxisHit.Z -> Vec3(cur.scale.x, cur.scale.y, (cur.scale.z * mult).coerceIn(minS, maxS))
                    else -> Vec3(
                        (cur.scale.x * mult).coerceIn(minS, maxS),
                        (cur.scale.y * mult).coerceIn(minS, maxS),
                        (cur.scale.z * mult).coerceIn(minS, maxS)
                    )
                }
                cur.copy(scale = nextScale)
            }
            else -> {
                editedProperty = null
                cur
            }
        }
        applySelectedTransform(next, editedProperty = editedProperty, recordUndo = false)
    }

    fun applySkyEnvironmentPreset(preset: SkyEnvironmentPreset) {
        val cfg = SkyEnvironmentManager.presetConfig(preset)
        mutateScene { doc ->
            doc.copy(backdropPreset = preset.backdrop, skyConfig = cfg)
        }
        _uiState.update { it.copy(showGrid = preset.showStudioGrid) }
        notify("Sky environment: ${preset.label}")
    }

    fun updateSkyEnvironmentConfig(config: SkyEnvironmentConfig) {
        mutateScene(recordUndo = false) { doc ->
            doc.copy(backdropPreset = config.preset.backdrop, skyConfig = config)
        }
    }

    fun updateSkyTimeOfDay(hour24: Float) {
        mutateScene(recordUndo = false) { doc ->
            val updatedSky = SkyEnvironmentManager.applyTimeOfDay(doc.skyConfig, hour24)
            doc.copy(backdropPreset = updatedSky.preset.backdrop, skyConfig = updatedSky)
        }
    }

    fun importSkyPanoramaFromUri(uri: Uri) {
        safeLaunch("Could not load 360° sky image") {
            val savedPath = withContext(Dispatchers.IO) {
                val ctx = getApplication<Application>()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val srcW = bounds.outWidth.coerceAtLeast(1)
                val srcH = bounds.outHeight.coerceAtLeast(1)
                var sample = 1
                while ((srcW / sample) > 2048 || (srcH / sample) > 1024) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val raw = ctx.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                } ?: error("Unsupported image format")
                val scale = minOf(2048f / raw.width.coerceAtLeast(1), 1024f / raw.height.coerceAtLeast(1), 1f)
                val finalBmp = if (scale < 0.999f) {
                    val tw = (raw.width * scale).roundToInt().coerceAtLeast(16)
                    val th = (raw.height * scale).roundToInt().coerceAtLeast(16)
                    Bitmap.createScaledBitmap(raw, tw, th, true).also {
                        if (it !== raw) raw.recycle()
                    }
                } else raw
                val dir = File(ctx.filesDir, "sky_panoramas").apply { mkdirs() }
                val outFile = File(dir, "sky_${System.currentTimeMillis()}.jpg")
                FileOutputStream(outFile).use { fos ->
                    finalBmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                }
                finalBmp.recycle()
                outFile.absolutePath
            }
            mutateScene { doc ->
                doc.copy(
                    skyConfig = doc.skyConfig.copy(
                        skyPanoramaPath = savedPath,
                        greenScreenEnabled = false
                    )
                )
            }
            notify("Loaded 360° Sky Panorama")
        }
    }

    fun clearSkyPanorama() {
        mutateScene { doc ->
            doc.copy(skyConfig = doc.skyConfig.copy(skyPanoramaPath = null))
        }
        notify("Cleared 360° Sky Panorama")
    }

    fun applyMeshSmoothnessToSelected(angleDeg: Float) {
        val selId = _uiState.value.selectedNodeId ?: return
        val clamped = angleDeg.coerceIn(0f, 100f)
        mutateScene(recordUndo = false) { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) {
                    val updatedMesh = n.mesh?.let { MeshEditingOps.applySmoothnessAngle(it, clamped) }
                    n.copy(
                        mesh = updatedMesh,
                        material = n.material.copy(smoothnessAngle = clamped)
                    )
                } else n
            })
        }
    }

    fun mirrorSelectedMesh() {
        val selId = _uiState.value.selectedNodeId ?: return
        val node = selectedNode() ?: return
        if (node.mesh == null) {
            notify("Select a 3D mesh to mirror")
            return
        }
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId && n.mesh != null) {
                    n.copy(mesh = MeshEditingOps.mirrorMeshX(n.mesh))
                } else n
            })
        }
        notify("Mirrored ${node.name} across X-axis")
    }

    fun applySceneTexturePathToSelected(path: String?) {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == selId) n.copy(material = n.material.copy(texturePath = path)) else n
            })
        }
        notify(if (path != null) "Applied scene texture" else "Cleared texture")
    }

    fun deleteMultiSelectedNodes() {
        val targets = _uiState.value.multiSelectedNodeIds
        if (targets.isEmpty()) return
        mutateScene { doc ->
            doc.copy(
                nodes = doc.nodes
                    .filterNot { it.id in targets }
                    .map { n -> if (n.parentId in targets) n.copy(parentId = null, parentBoneId = null) else n },
                timeline = doc.timeline.copy(
                    keyframes = doc.timeline.keyframes.filterNot { it.targetNodeId in targets },
                    clips = doc.timeline.clips.filterNot { it.targetNodeId in targets },
                    hiddenTrackNodeIds = doc.timeline.hiddenTrackNodeIds - targets,
                    lockedTrackNodeIds = doc.timeline.lockedTrackNodeIds - targets
                )
            )
        }
        _uiState.update { state ->
            val nextSel = if (state.selectedNodeId in targets) state.scene.nodes.firstOrNull()?.id else state.selectedNodeId
            val validKf = state.selectedKeyframeId?.takeIf { id -> state.scene.timeline.keyframes.any { it.id == id } }
            state.copy(selectedNodeId = nextSel, multiSelectedNodeIds = emptySet(), selectedKeyframeId = validKf)
        }
        notify("Deleted ${targets.size} objects")
    }

    fun toggleMultiSelectedVisibility() {
        val targets = _uiState.value.multiSelectedNodeIds
        if (targets.isEmpty()) return
        val anyVisible = _uiState.value.scene.nodes.any { it.id in targets && it.visible }
        val nextVisible = !anyVisible
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id in targets) n.copy(visible = nextVisible) else n
            })
        }
        notify(if (nextVisible) "Shown ${targets.size} objects" else "Hidden ${targets.size} objects")
    }

    fun add3DTextNode(
        text: String = "YOUR TEXT",
        colorHex: Long = 0xFFF8FAFC,
        depth: Float = 0.24f,
        fontSize: Float = 0.65f,
        bold: Boolean = true
    ) {
        val node = Text3DMeshFactory.createText3DNode(
            text = text,
            colorHex = colorHex,
            depth = depth,
            fontSize = fontSize,
            bold = bold
        )
        mutateScene { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id, activeModal = EditorModalSheet.NONE) }
        notify("Added 3D Text \"${node.textData?.text}\"")
    }

    fun updateSelectedText3D(data: Text3DData, colorHex: Long? = null) {
        val sel = selectedNode() ?: return
        val rebuiltMesh = Text3DMeshFactory.buildTextMesh(data)
        mutateScene(recordUndo = false) { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == sel.id) {
                    n.copy(
                        name = "3D Text: ${data.text.take(14)}",
                        mesh = rebuiltMesh,
                        textData = data,
                        material = if (colorHex != null) n.material.copy(baseColor = colorHex, emissionColor = colorHex) else n.material
                    )
                } else n
            })
        }
    }

    fun importMediaVfxPlane(uri: Uri, chromaKeyMode: ChromaKeyMode = ChromaKeyMode.NONE, billboard: Boolean = false) {
        safeLaunch("Could not import media plane") {
            val res = withContext(Dispatchers.IO) {
                MediaPlaneManager.importMediaPlaneFromUri(getApplication(), uri, chromaKeyMode, billboard)
            }
            res.fold(
                onSuccess = { node ->
                    mutateScene { doc -> doc.copy(nodes = doc.nodes + node) }
                    _uiState.update { it.copy(selectedNodeId = node.id, activeModal = EditorModalSheet.NONE) }
                    notify("Added ${node.name} to 3D viewport")
                },
                onFailure = { err -> notify("Media import failed: ${err.message}") }
            )
        }
    }

    fun addProceduralVfxPlane(name: String, colorHex: Long, billboard: Boolean = true) {
        val node = MediaPlaneManager.createProceduralVfxPlaneNode(name = name, colorHex = colorHex, billboard = billboard)
        mutateScene { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id, activeModal = EditorModalSheet.NONE) }
        notify("Added VFX plane \"$name\"")
    }

    fun updateSelectedMediaPlane(mediaData: MediaPlaneData) {
        val sel = selectedNode() ?: return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == sel.id) {
                    n.copy(
                        mediaPlane = mediaData,
                        material = n.material.copy(emissionStrength = (mediaData.emissiveBoost - 0.5f).coerceIn(0f, 2f))
                    )
                } else n
            })
        }
    }

    fun importAudioTrack(uri: Uri) {
        safeLaunch("Could not import audio track") {
            val res = withContext(Dispatchers.IO) {
                TimelineAudioManager.importAudioFromUri(getApplication(), uri)
            }
            res.fold(
                onSuccess = { track ->
                    mutateScene { doc -> doc.copy(audioTrack = track) }
                    val modeLabel = if (track.lipSyncFrames.isNotEmpty()) {
                        "Pro Viseme Lip-Sync ready"
                    } else {
                        "Auto Lip-Sync ready"
                    }
                    notify("Loaded audio \"${track.displayName}\" ($modeLabel)")
                },
                onFailure = { err -> notify("Audio import failed: ${err.message}") }
            )
        }
    }

    fun updateAudioTrack(
        volume: Float? = null,
        muted: Boolean? = null,
        driveAutoLipSync: Boolean? = null,
        lipSyncSensitivity: Float? = null,
        lipSyncNoiseGate: Float? = null,
        lipSyncTargetNodeId: String? = null,
        clearLipSyncTarget: Boolean = false,
        lipSyncSpeechHeadMotion: Boolean? = null
    ) {
        mutateScene(recordUndo = false) { doc ->
            val cur = doc.audioTrack ?: return@mutateScene doc
            val resolvedTarget = when {
                clearLipSyncTarget -> null
                lipSyncTargetNodeId != null -> lipSyncTargetNodeId
                else -> cur.lipSyncTargetNodeId
            }
            doc.copy(
                audioTrack = cur.copy(
                    volume = volume?.coerceIn(0f, 1f) ?: cur.volume,
                    muted = muted ?: cur.muted,
                    driveAutoLipSync = driveAutoLipSync ?: cur.driveAutoLipSync,
                    lipSyncSensitivity = lipSyncSensitivity?.coerceIn(0.4f, 1.8f) ?: cur.lipSyncSensitivity,
                    lipSyncNoiseGate = lipSyncNoiseGate?.coerceIn(0f, 0.30f) ?: cur.lipSyncNoiseGate,
                    lipSyncTargetNodeId = resolvedTarget,
                    lipSyncSpeechHeadMotion = lipSyncSpeechHeadMotion ?: cur.lipSyncSpeechHeadMotion
                )
            )
        }
    }

    fun removeAudioTrack() {
        audioManager.release()
        mutateScene { doc -> doc.copy(audioTrack = null) }
        notify("Removed timeline audio track")
    }

    fun groupSelectedNodes(groupName: String = "Object Group") {
        val s = _uiState.value
        val targets = (s.multiSelectedNodeIds + listOfNotNull(s.selectedNodeId))
            .filter { id -> s.scene.nodes.any { it.id == id && it.categoryTag != Environment3DFactory.ENV_NODE_TAG } }
            .toSet()
        if (targets.size < 2) {
            notify("Select 2+ objects in Outliner checkboxes to group")
            return
        }
        val targetNodes = s.scene.nodes.filter { it.id in targets }
        val center = targetNodes.fold(Vec3.ZERO) { acc, n -> acc + n.transform.position } * (1f / targetNodes.size.toFloat())
        val groupNode = SceneNode(
            name = groupName.trim().ifEmpty { "Object Group" },
            nodeType = NodeType.GROUP,
            transform = Transform3D(position = center),
            categoryTag = "GROUP"
        )
        mutateScene { doc ->
            val updatedNodes = doc.nodes.map { n ->
                if (n.id in targets) {
                    n.copy(
                        parentId = groupNode.id,
                        parentBoneId = null,
                        transform = n.transform.copy(position = n.transform.position - center)
                    )
                } else n
            }
            doc.copy(nodes = updatedNodes + groupNode)
        }
        _uiState.update { it.copy(selectedNodeId = groupNode.id, multiSelectedNodeIds = emptySet()) }
        notify("Grouped ${targets.size} objects into \"${groupNode.name}\"")
    }

    fun ungroupSelectedNode() {
        val sel = selectedNode() ?: return
        if (sel.nodeType != NodeType.GROUP) {
            notify("Select a Group node to ungroup")
            return
        }
        mutateScene { doc ->
            val updated = doc.nodes
                .filterNot { it.id == sel.id }
                .map { n ->
                    if (n.parentId == sel.id) {
                        n.copy(
                            parentId = sel.parentId,
                            transform = n.transform.copy(position = n.transform.position + sel.transform.position)
                        )
                    } else n
                }
            doc.copy(nodes = updated)
        }
        _uiState.update { it.copy(selectedNodeId = null) }
        notify("Ungrouped \"${sel.name}\"")
    }

    fun recenterSelectedPivot(mode: PivotMode, customOffset: Vec3 = Vec3.ZERO) {
        val sel = selectedNode() ?: return
        setNodePivot(sel.id, mode, customOffset)
    }

    /**
     * Universal Pivot / Origin Tool:
     * Shifts local mesh vertices by `-delta` and adds the node's rotated+scaled `delta`
     * to `transform.position` so all vertices stay at the EXACT same world-space position
     * while the object's local origin moves to Center, Bottom-Center, or Custom.
     * Supports full Undo/Redo and detaches `sharedMeshId` to protect other linked instances.
     */
    fun setNodePivot(nodeId: String, mode: PivotMode, customOffset: Vec3 = Vec3.ZERO): Boolean {
        val target = _uiState.value.scene.nodes.firstOrNull { it.id == nodeId } ?: return false
        val mesh = target.mesh
        if (mesh == null) {
            mutateScene { doc ->
                doc.copy(nodes = doc.nodes.map {
                    if (it.id == target.id) it.copy(pivotOffset = if (mode == PivotMode.CUSTOM) customOffset else Vec3.ZERO) else it
                })
            }
            notify("Pivot set to ${mode.label}")
            return true
        }
        val bounds = mesh.computeLocalBounds()
        val delta = when (mode) {
            PivotMode.CENTER -> Vec3(
                (bounds.min.x + bounds.max.x) * 0.5f,
                (bounds.min.y + bounds.max.y) * 0.5f,
                (bounds.min.z + bounds.max.z) * 0.5f
            )
            PivotMode.BOTTOM -> Vec3(
                (bounds.min.x + bounds.max.x) * 0.5f,
                bounds.min.y,
                (bounds.min.z + bounds.max.z) * 0.5f
            )
            PivotMode.CUSTOM -> customOffset
        }
        val shiftedMesh = MeshEditingOps.shiftMeshOrigin(mesh, delta)
        val rotScaleMatrix = Math3D.createTrsMatrix(Vec3.ZERO, target.transform.rotation, target.transform.scale)
        val worldDelta = Math3D.transformPoint(rotScaleMatrix, delta)
        mutateScene { doc ->
            doc.copy(nodes = doc.nodes.map { n ->
                if (n.id == target.id) {
                    n.copy(
                        mesh = shiftedMesh,
                        sharedMeshId = null, // Detach linked mesh before mutating local origin
                        pivotOffset = Vec3.ZERO,
                        transform = n.transform.copy(position = n.transform.position + worldDelta)
                    )
                } else n
            })
        }
        notify("Origin set to ${mode.label}")
        return true
    }

    fun updateSelectedPhysics(data: PhysicsBodyData) {
        val sel = selectedNode() ?: return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(physics = data) else it })
        }
    }

    fun bakePhysicsSimulationToTimeline() {
        val doc = _uiState.value.scene
        val res = RigidBodyPhysicsEngine.simulateAndBake(doc, startFrame = 0, endFrame = doc.timeline.totalFrames)
        if (res.bakedKeyframes.isEmpty()) {
            notify("Enable Dynamic Physics on at least one object first")
            return
        }
        mutateScene { cur ->
            val kept = cur.timeline.keyframes.filterNot {
                it.targetNodeId in res.simulatedNodeIds &&
                    (it.property == KeyframeProperty.POSITION || it.property == KeyframeProperty.ROTATION)
            }
            cur.copy(timeline = cur.timeline.copy(keyframes = kept + res.bakedKeyframes))
        }
        val engineTag = if (res.usedNativeJolt) "Jolt 3D" else "3D"
        notify("Baked ${res.bakedKeyframes.size} $engineTag physics keyframes")
    }

    fun bakeRagdollForSelectedCharacter(impulseStrength: Float = 3.5f) {
        val sel = selectedNode()
        if (sel == null || sel.skeleton == null || sel.skeleton.bones.isEmpty()) {
            notify("Select a rigged character to bake Ragdoll physics")
            return
        }
        val doc = _uiState.value.scene
        val impulse = Vec3(0f, 1.5f, -impulseStrength.coerceIn(0.5f, 12f))
        val res = RigidBodyPhysicsEngine.simulateAndBakeRagdoll(
            scene = doc,
            targetNodeId = sel.id,
            impulse = impulse,
            startFrame = 0,
            endFrame = doc.timeline.totalFrames
        )
        if (res.bakedKeyframes.isEmpty()) {
            notify("Ragdoll simulation produced no keyframes")
            return
        }
        mutateScene { cur ->
            val kept = cur.timeline.keyframes.filterNot {
                it.targetNodeId == sel.id &&
                    (it.property == KeyframeProperty.POSITION || it.property == KeyframeProperty.BONE_ROTATION)
            }
            cur.copy(timeline = cur.timeline.copy(keyframes = kept + res.bakedKeyframes))
        }
        val engineTag = if (res.usedNativeJolt) "Jolt Ragdoll" else "Ragdoll"
        notify("Baked ${res.bakedKeyframes.size} $engineTag keyframes for ${sel.name}")
    }

    fun addClothPresetNode(preset: ClothPreset) {
        val clothMesh = ClothPhysicsSolver.createClothMesh(
            preset = preset,
            width = preset.defaultWidth,
            height = preset.defaultHeight
        )
        val clothConfig = ClothSimConfig(
            preset = preset,
            windStrength = preset.defaultWind
        )
        val existingCount = _uiState.value.scene.nodes.count { it.cloth != null }
        val offsetX = (existingCount % 3) * 1.4f
        val node = SceneNode(
            name = "${preset.label} Cloth",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.PLANE,
            transform = Transform3D(position = Vec3(offsetX, 0f, 0f)),
            mesh = clothMesh,
            material = MaterialData(
                name = "${preset.label} Fabric",
                baseColor = preset.defaultColorHex,
                roughness = 0.72f,
                metallic = 0.04f,
                cullMode = CullMode.NONE
            ),
            cloth = clothConfig
        )
        mutateScene { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Added ${preset.label} cloth with live wind simulation")
    }

    fun updateSelectedClothWind(windStrength: Float) {
        val sel = selectedNode() ?: return
        val curCloth = sel.cloth ?: return
        val clamped = windStrength.coerceIn(0f, 20f)
        mutateScene(recordUndo = false) { doc ->
            doc.copy(
                nodes = doc.nodes.map {
                    if (it.id == sel.id) it.copy(cloth = curCloth.copy(windStrength = clamped)) else it
                }
            )
        }
    }

    // --- Phase B: Next-Gen C++ VBD + DAT Character Cloth, Body Colliders & Helper Bone Chains ---

    fun buildBodyCollidersForSelected(padding: Float = 0.015f) {
        val charNode = selectedRiggedNode() ?: run {
            notify("Add or select a rigged character first")
            return
        }
        val safePad = padding.coerceIn(CharacterBodyColliderBuilder.MIN_PADDING, CharacterBodyColliderBuilder.MAX_PADDING)
        val capsules = CharacterBodyColliderBuilder.buildBodyColliders(charNode, safePad)
        if (capsules.isEmpty()) {
            notify("Character skeleton has no bones for body colliders")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == charNode.id) n.copy(bodyColliders = capsules, bodyColliderPadding = safePad) else n
                }
            )
        }
        _uiState.update { it.copy(showBodyColliders = true) }
        notify("Built ${capsules.size} Skeleton Body Colliders for ${charNode.name}")
    }

    fun updateBodyColliderPadding(padding: Float) {
        val charNode = selectedRiggedNode() ?: return
        val safePad = padding.coerceIn(CharacterBodyColliderBuilder.MIN_PADDING, CharacterBodyColliderBuilder.MAX_PADDING)
        val capsules = CharacterBodyColliderBuilder.buildBodyColliders(charNode, safePad)
        mutateScene(recordUndo = false) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == charNode.id) n.copy(bodyColliders = capsules, bodyColliderPadding = safePad) else n
                }
            )
        }
    }

    fun attachCharacterCloth(
        preset: ClothMaterialPreset = ClothMaterialPreset.COTTON,
        pinTopRatio: Float = 0.25f,
        layerIndex: Int = 0
    ) {
        val charNode = selectedRiggedNode() ?: run {
            notify("Add a rigged character to attach garment cloth")
            return
        }
        val sel = selectedNode()
        val safePin = pinTopRatio.coerceIn(0.05f, 0.85f)
        val safeLayer = layerIndex.coerceIn(0, 2)
        val autoCapsules = if (charNode.bodyColliders.isNotEmpty()) {
            charNode.bodyColliders
        } else {
            CharacterBodyColliderBuilder.buildBodyColliders(charNode, charNode.bodyColliderPadding)
        }

        if (sel != null && sel.id != charNode.id && sel.mesh != null) {
            val newCfg = (sel.cloth ?: ClothSimConfig()).copy(
                attachedCharacterNodeId = charNode.id,
                materialPreset = preset,
                pinTopRatio = safePin,
                layerIndex = safeLayer,
                windStrength = sel.cloth?.windStrength ?: 2.8f,
                selfCollision = true,
                bakedStartFrame = -1,
                bakedEndFrame = -1
            )
            CharacterClothVbdEngine.clearGarmentState(sel.id)
            mutateScene(recordUndo = true) { doc ->
                doc.copy(
                    nodes = doc.nodes.map { n ->
                        when (n.id) {
                            charNode.id -> n.copy(bodyColliders = autoCapsules)
                            sel.id -> n.copy(
                                cloth = newCfg,
                                material = n.material.copy(cullMode = CullMode.NONE)
                            )
                            else -> n
                        }
                    }
                )
            }
            notify("Attached ${sel.name} to ${charNode.name} (${preset.label}, Layer $safeLayer)")
        } else {
            // 1-Click: Spawn a fitted flowing character cape/garment positioned at character shoulders
            val capeMesh = ClothPhysicsSolver.createClothMesh(
                preset = ClothPreset.CAPE,
                width = 0.92f,
                height = 1.22f,
                cols = 14,
                rows = 16
            )
            val charPos = charNode.transform.position
            val layerOffsetZ = -0.22f - safeLayer * 0.03f
            val garmentNode = SceneNode(
                name = "${charNode.name} ${preset.label} Cape",
                nodeType = NodeType.MESH,
                primitiveKind = PrimitiveKind.PLANE,
                transform = Transform3D(position = Vec3(charPos.x, charPos.y + 0.16f, charPos.z + layerOffsetZ)),
                mesh = capeMesh,
                material = MaterialData(
                    name = "${preset.label} Garment",
                    baseColor = preset.defaultColorHex,
                    roughness = when (preset) {
                        ClothMaterialPreset.SILK -> 0.32f
                        ClothMaterialPreset.COTTON -> 0.78f
                        ClothMaterialPreset.HEAVY_LEATHER -> 0.48f
                        ClothMaterialPreset.RUBBER -> 0.28f
                    },
                    metallic = 0.04f,
                    cullMode = CullMode.NONE
                ),
                cloth = ClothSimConfig(
                    preset = ClothPreset.CAPE,
                    attachedCharacterNodeId = charNode.id,
                    materialPreset = preset,
                    pinTopRatio = safePin,
                    layerIndex = safeLayer,
                    windStrength = 2.8f,
                    selfCollision = true
                )
            )
            mutateScene(recordUndo = true) { doc ->
                val updatedNodes = doc.nodes.map { n ->
                    if (n.id == charNode.id) n.copy(bodyColliders = autoCapsules) else n
                } + garmentNode
                doc.copy(nodes = updatedNodes)
            }
            _uiState.update { it.copy(selectedNodeId = garmentNode.id) }
            notify("Created & attached ${preset.label} Cape to ${charNode.name} (VBD+DAT)")
        }
    }

    fun updateCharacterClothConfig(
        recordUndo: Boolean = false,
        transform: (ClothSimConfig) -> ClothSimConfig
    ) {
        val sel = selectedNode() ?: return
        val cur = sel.cloth ?: return
        val next = transform(cur).copy(bakedStartFrame = -1, bakedEndFrame = -1)
        if (next.tearThreshold != cur.tearThreshold || next.materialPreset != cur.materialPreset) {
            CharacterClothVbdEngine.clearGarmentState(sel.id)
        }
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) n.copy(cloth = next) else n
                }
            )
        }
    }

    fun extrudePhysicsChainOnSelected(
        parentBone: String,
        chainName: String = "HairRibbon",
        boneCount: Int = 3,
        mirror: Boolean = true,
        stripParentWeights: Boolean = true
    ) {
        val charNode = selectedRiggedNode() ?: run {
            notify("Select a rigged character to extrude helper physics bones")
            return
        }
        val res = HelperBoneChainExtruder.extrudePhysicsChain(
            characterNode = charNode,
            parentBoneNameOrId = parentBone,
            chainNameRaw = chainName,
            boneCount = boneCount,
            mirror = mirror,
            stripParentWeights = stripParentWeights
        )
        if (res == null) {
            notify("Max 32 skeleton bones reached — cannot extrude more helper bones")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == charNode.id) res.updatedNode else n
                }
            )
        }
        notify(res.summary)
    }

    fun tunePhysicsChainOnSelected(
        chainName: String,
        swingLimitDeg: Float,
        twistLimitDeg: Float,
        rootMass: Float,
        tipMass: Float,
        damping: Float,
        returnStrength: Float,
        recordUndo: Boolean = false
    ) {
        val charNode = selectedRiggedNode() ?: return
        val matchPrefix = chainName.trim().lowercase()
        val updatedChains = charNode.physicsChains.map { c ->
            val cname = c.chainName.lowercase()
            if (cname == matchPrefix || cname == "${matchPrefix}_l" || cname == "${matchPrefix}_r" || matchPrefix.isEmpty()) {
                c.copy(
                    swingLimitDeg = swingLimitDeg.coerceIn(5f, 150f),
                    twistLimitDeg = twistLimitDeg.coerceIn(0f, 120f),
                    rootMass = rootMass.coerceIn(0.2f, 20f),
                    tipMass = tipMass.coerceIn(0.1f, 20f),
                    damping = damping.coerceIn(0.01f, 0.98f),
                    returnStrength = returnStrength.coerceIn(0.0f, 1.0f)
                )
            } else c
        }
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == charNode.id) n.copy(physicsChains = updatedChains) else n
                }
            )
        }
    }

    fun bakeCharacterPhysicsToTimeline(startFrame: Int = 0, endFrame: Int = 60) {
        val charNode = selectedRiggedNode() ?: run {
            notify("Select a rigged character to bake cloth & bone chains")
            return
        }
        val doc = _uiState.value.scene
        val bakeRes = CharacterClothVbdEngine.bakeCharacterPhysics(
            scene = doc,
            characterNodeId = charNode.id,
            startFrame = startFrame,
            endFrame = endFrame.coerceAtLeast(startFrame + 1)
        )
        if (bakeRes.bakedClothGarmentCount == 0 && bakeRes.bakedChainKeyframeCount == 0) {
            notify("Attach cloth or extrude a helper bone chain on ${charNode.name} first")
            return
        }
        mutateScene(recordUndo = true) { bakeRes.updatedScene }
        notify(bakeRes.summary)
    }

    // --- Sandboxed Offline Python Script Studio (dpy) ---

    fun runDraftRigScript(code: String) {
        if (_uiState.value.isScriptRunning) return
        val baseScene = _uiState.value.scene
        val currentSelectedId = _uiState.value.selectedNodeId
        val vaultIndex = libraryAssets.value.map { VaultAssetSummary.fromEntity(it) }
        _uiState.update {
            it.copy(
                isScriptRunning = true,
                lastScriptError = null
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                DraftRigScriptEngine.runScript(
                    scene = baseScene,
                    sourceCode = code,
                    selectedNodeId = currentSelectedId,
                    vaultAssets = vaultIndex
                )
            }
            val engineLabel = if (result.usedNativePocketPy) "PocketPy 2.2.0 (MIT)" else "Sandbox"
            if (result.ok) {
                val stats = "${result.appliedOps} / ${NativePythonBridge.MAX_SCRIPT_COMMANDS} ops • ${result.elapsedMs} ms • $engineLabel"
                _uiState.update { state ->
                    historyController.pushUndo(baseScene)
                    val newestNodeId = result.scene.nodes.lastOrNull()?.id
                    state.copy(
                        scene = result.scene,
                        selectedNodeId = if (result.createdNodes > 0 && newestNodeId != null) newestNodeId else state.selectedNodeId,
                        canUndo = historyController.canUndo,
                        canRedo = historyController.canRedo,
                        isDirty = true,
                        isScriptRunning = false,
                        lastScriptLogs = result.logs,
                        lastScriptError = null,
                        lastScriptStats = stats,
                        cameraPipEnabled = result.directorCameraPip ?: state.cameraPipEnabled,
                        cameraPipCorner = result.directorPipCorner ?: state.cameraPipCorner,
                        showSafeFrame = result.directorShowSafeFrame ?: state.showSafeFrame,
                        showCameraCutTrack = result.directorShowCutTrack ?: state.showCameraCutTrack
                    )
                }
                notify("Python script applied (${result.appliedOps} ops) • 1-Tap Undo ready")
            } else {
                val stats = "0 / ${NativePythonBridge.MAX_SCRIPT_COMMANDS} ops • ${result.elapsedMs} ms • $engineLabel"
                _uiState.update { state ->
                    state.copy(
                        isScriptRunning = false,
                        lastScriptLogs = result.logs,
                        lastScriptError = result.error,
                        lastScriptStats = stats
                    )
                }
            }
        }
    }

    fun buildAiPromptForMode(mode: AiPromptMode): String {
        val state = _uiState.value
        val vaultIndex = libraryAssets.value.map { VaultAssetSummary.fromEntity(it) }
        return when (mode) {
            AiPromptMode.NEW_PROJECT -> ProjectTelemetryBuilder.buildNewProjectPrompt(vaultIndex)
            AiPromptMode.EXISTING_PROJECT -> ProjectTelemetryBuilder.buildExistingProjectEditPrompt(
                scene = state.scene,
                selectedNodeId = state.selectedNodeId,
                activeTool = state.transformTool,
                vaultAssets = vaultIndex
            )
            AiPromptMode.CHARACTER_BUILDER -> ProjectTelemetryBuilder.buildCharacterBuilderPrompt(
                scene = state.scene,
                selectedNodeId = state.selectedNodeId,
                vaultAssets = vaultIndex
            )
        }
    }

    fun exportAgentSkillZip(
        mode: AiPromptMode,
        onReadyToShare: (SkillPackageExportResult) -> Unit
    ) {
        if (_uiState.value.isExportingSkillZip) return
        val state = _uiState.value
        val vaultIndex = libraryAssets.value.map { VaultAssetSummary.fromEntity(it) }
        _uiState.update {
            it.copy(
                isExportingSkillZip = true,
                skillExportProgress = "Preparing ${mode.zipFileName}..."
            )
        }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    SkillPackageExporter.exportSkillZip(
                        context = getApplication(),
                        scene = state.scene,
                        mode = mode,
                        selectedNodeId = state.selectedNodeId,
                        activeTool = state.transformTool,
                        vaultAssets = vaultIndex,
                        onProgress = { msg ->
                            _uiState.update { st ->
                                st.copy(skillExportProgress = msg)
                            }
                        }
                    )
                }.getOrElse { t ->
                    SkillPackageExportResult(
                        ok = false,
                        mode = mode,
                        error = t.message ?: "Skill ZIP export failed"
                    )
                }
            }
            _uiState.update {
                it.copy(
                    isExportingSkillZip = false,
                    skillExportProgress = null
                )
            }
            if (result.ok) {
                val kb = (result.totalBytes / 1024L).coerceAtLeast(1L)
                val viewSuffix = if (result.capturedViews.isNotEmpty()) "${result.capturedViews.size} views • " else "Clean Core • "
                notify("Skill ZIP ready: ${result.zipFile?.name ?: mode.zipFileName} (${viewSuffix}${kb} KB)")
                onReadyToShare(result)
            } else {
                notify("Skill ZIP error: ${result.error ?: "unknown error"}")
            }
        }
    }

    fun clearScriptConsole() {
        _uiState.update {
            it.copy(
                lastScriptLogs = emptyList(),
                lastScriptError = null,
                lastScriptStats = null
            )
        }
    }

    // --- Blender-Style Mesh Modifiers & Procedural Geo Nodes (1-Tap Undo) ---

    fun applyMeshModifierToSelected(action: MeshModifierAction) {
        val sel = selectedNode()
        val mesh = sel?.mesh
        if (sel == null || mesh == null) {
            notify("Select a 3D mesh object first")
            return
        }

        if (action is MeshModifierAction.ExplodePieces) {
            val shards = com.example.engine.model.MeshModifiersAdvanced.applyExplodePieces(
                mesh,
                pieces = action.pieces,
                spread = action.spread
            )
            if (shards.isEmpty()) {
                notify("Explode skipped (no geometry)")
                return
            }
            val basePos = sel.transform.position
            val baseScale = sel.transform.scale
            val shardNodes = shards.mapIndexed { idx, sh ->
                SceneNode(
                    name = "${sel.name}_Shard_${idx + 1}",
                    nodeType = NodeType.MESH,
                    primitiveKind = PrimitiveKind.CUSTOM,
                    transform = Transform3D(
                        position = Vec3(
                            basePos.x + sh.offset.x * baseScale.x,
                            basePos.y + sh.offset.y * baseScale.y,
                            basePos.z + sh.offset.z * baseScale.z
                        ),
                        rotation = sel.transform.rotation,
                        scale = baseScale
                    ),
                    mesh = sh.mesh,
                    material = sel.material.copy(cullMode = CullMode.NONE)
                )
            }
            mutateScene(recordUndo = true) { doc ->
                doc.copy(nodes = doc.nodes.filterNot { it.id == sel.id } + shardNodes)
            }
            _uiState.update { it.copy(selectedNodeId = shardNodes.first().id) }
            notify("Exploded ${sel.name} into ${shardNodes.size} shards")
            return
        }

        if (action is MeshModifierAction.SnapToTerrain) {
            val allNodes = _uiState.value.scene.nodes
            val terrain = allNodes.firstOrNull { cand ->
                cand.id != sel.id && cand.mesh != null &&
                    (cand.name.contains("terrain", ignoreCase = true) ||
                        cand.name.contains("ground", ignoreCase = true) ||
                        cand.name.contains("floor", ignoreCase = true))
            } ?: allNodes.firstOrNull { cand ->
                cand.id != sel.id && cand.mesh != null && cand.skeleton == null
            }
            if (terrain == null) {
                notify("Add a Terrain or Ground mesh first to snap onto")
                return
            }
            val snapped = com.example.engine.model.MeshModifiersAdvanced.snapNodeToTerrain(sel, terrain)
            mutateScene(recordUndo = true) { doc ->
                doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) snapped else it })
            }
            notify("Snapped ${sel.name} onto ${terrain.name}")
            return
        }

        val resultMesh = when (action) {
            is MeshModifierAction.Mirror -> MeshModifiersEngine.applyMirror(mesh, action.axis)
            is MeshModifierAction.SubdivideSmooth -> MeshModifiersEngine.applySubdivideSmooth(
                mesh,
                iterations = action.iterations,
                smoothFactor = action.smoothFactor
            )
            is MeshModifierAction.SimpleDeform -> MeshModifiersEngine.applySimpleDeform(
                mesh,
                mode = action.mode,
                factor = action.factor,
                axis = action.axis
            )
            is MeshModifierAction.Solidify -> MeshModifiersEngine.applySolidify(mesh, action.thickness)
            is MeshModifierAction.Decimate -> MeshModifiersEngine.applyDecimate(mesh, action.targetRatio)
            is MeshModifierAction.Bevel -> MeshModifiersEngine.applyBevel(mesh, action.amount)
            is MeshModifierAction.NoiseDisplace -> MeshModifiersEngine.applyNoiseDisplace(
                mesh,
                strength = action.strength,
                frequency = action.frequency,
                seed = action.seed
            )
            is MeshModifierAction.AutoUv -> MeshModifiersEngine.applyAutoUv(mesh, action.mode)
            is MeshModifierAction.Wireframe -> com.example.engine.model.MeshModifiersAdvanced.applyWireframe(mesh, action.thickness)
            is MeshModifierAction.VoxelRemesh -> com.example.engine.model.MeshModifiersAdvanced.applyVoxelRemesh(mesh, action.voxelSize)
            is MeshModifierAction.LowPolyFacet -> com.example.engine.model.MeshModifiersAdvanced.applyLowPolyFacet(mesh, action.jitter)
            is MeshModifierAction.CastSphere -> com.example.engine.model.MeshModifiersAdvanced.applyCastSphere(mesh, action.factor)
            is MeshModifierAction.Inflate -> com.example.engine.model.MeshModifiersAdvanced.applyInflate(mesh, action.amount)
            is MeshModifierAction.GroundSnap -> com.example.engine.model.MeshModifiersAdvanced.applyGroundSnap(mesh)
            is MeshModifierAction.SquashStretch -> com.example.engine.model.MeshModifiersAdvanced.applySquashStretch(mesh, action.amount, action.axis)
            is MeshModifierAction.AutoSmooth -> com.example.engine.model.MeshModifiersAdvanced.applyAutoSmooth(mesh, action.angleDeg)
            is MeshModifierAction.CleanMesh -> com.example.engine.model.MeshModifiersAdvanced.applyCleanMesh(mesh, action.mergeDist)
            is MeshModifierAction.ScrewHelix -> com.example.engine.model.MeshModifiersAdvanced.applyScrewHelix(mesh, action.turns, action.height, action.steps)
            is MeshModifierAction.Shear -> com.example.engine.model.MeshModifiersAdvanced.applyShear(mesh, action.amount, action.axis, action.along)
            is MeshModifierAction.FlipNormals -> com.example.engine.model.MeshModifiersAdvanced.applyFlipNormals(mesh)
            is MeshModifierAction.Bulge -> com.example.engine.model.MeshModifiersAdvanced.applyBulge(mesh, action.strength, action.axis)
            is MeshModifierAction.PaintGradient -> com.example.engine.model.MeshModifiersAdvanced.applyPaintGradient(mesh, action.bottomColorHex, action.topColorHex, action.axis)
            is MeshModifierAction.UvTransform -> com.example.engine.model.MeshModifiersAdvanced.applyUvTransform(mesh, action.scaleU, action.scaleV, action.offsetU, action.offsetV, action.rotateDeg)
            is MeshModifierAction.NormalizeScale -> com.example.engine.model.MeshModifiersAdvanced.applyNormalizeScale(mesh, action.targetSize)
            is MeshModifierAction.ExplodePieces, is MeshModifierAction.SnapToTerrain -> mesh
        }
        if (resultMesh === mesh) {
            notify("${action.label} skipped (60K triangle safety limit reached)")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { node ->
                    if (node.id == sel.id) {
                        val keepPrimitiveKind = action is MeshModifierAction.AutoUv || action is MeshModifierAction.UvTransform
                        node.copy(
                            primitiveKind = if (keepPrimitiveKind) node.primitiveKind else PrimitiveKind.CUSTOM,
                            mesh = resultMesh
                        )
                    } else {
                        node
                    }
                }
            )
        }
        notify("Applied ${action.label} to ${sel.name} (${resultMesh.triangleCount} tris)")
    }

    fun joinSelectedStaticMeshes() {
        val state = _uiState.value
        val staticMeshes = state.scene.nodes.filter {
            it.nodeType == NodeType.MESH && it.mesh != null && it.skeleton == null
        }
        val multiSelected = staticMeshes.filter { it.id in state.multiSelectedNodeIds }
        val targets = if (multiSelected.size >= 2) multiSelected else staticMeshes
        if (targets.size < 2) {
            notify("Need at least 2 static mesh objects to Join")
            return
        }
        val mergedMesh = MeshModifiersEngine.mergeMeshes(targets)
        if (mergedMesh == null) {
            notify("Join skipped (exceeds 60K triangle safety limit)")
            return
        }
        val targetIds = targets.map { it.id }.toSet()
        val lead = targets.first()
        val joinedNode = SceneNode(
            name = "${lead.name}_Joined",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(),
            mesh = mergedMesh,
            material = lead.material.copy(name = "${lead.name} Joined Mat")
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.filterNot { it.id in targetIds } + joinedNode)
        }
        _uiState.update {
            it.copy(
                selectedNodeId = joinedNode.id,
                multiSelectedNodeIds = emptySet()
            )
        }
        notify("Joined ${targets.size} meshes (${mergedMesh.triangleCount} tris)")
    }

    fun spawnProceduralLathe(preset: LathePreset) {
        val offsetX = (_uiState.value.scene.nodes.size % 4) * 1.4f - 2.1f
        val node = ProceduralGeometryNodes.createLathe(
            name = preset.label,
            profilePoints = preset.profile,
            segments = 24,
            colorHex = preset.defaultColorHex
        ).let { created ->
            created.copy(transform = created.transform.copy(position = Vec3(offsetX, 0f, 0f)))
        }
        mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Created ${preset.label} Lathe (${node.mesh?.triangleCount ?: 0} tris)")
    }

    fun spawnProceduralTree(style: TreeStyle) {
        val existingCount = _uiState.value.scene.nodes.size
        val offsetX = (existingCount % 5) * 1.8f - 3.6f
        val node = ProceduralGeometryNodes.createProceduralTree(
            name = style.label,
            style = style,
            seed = 7 + existingCount * 13,
            height = 3.2f,
            position = Vec3(offsetX, 0f, -1.2f)
        )
        mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Spawned ${style.label} (${node.mesh?.triangleCount ?: 0} tris)")
    }

    fun spawnOrganicBlob(kind: OrganicKind) {
        val existingCount = _uiState.value.scene.nodes.size
        val offsetX = (existingCount % 4) * 1.6f - 2.4f
        val pos = if (kind == OrganicKind.CLOUD) Vec3(offsetX, 4.2f, -2.5f) else Vec3(offsetX, 0f, 0.8f)
        val node = ProceduralGeometryNodes.createOrganicBlob(
            name = kind.label,
            kind = kind,
            seed = 11 + existingCount * 17,
            radius = if (kind == OrganicKind.CLOUD) 1.35f else 0.95f,
            position = pos
        )
        mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Spawned procedural ${kind.label}")
    }

    fun spawnStoryGenerator(preset: com.example.engine.model.StoryGeneratorPreset) {
        val existingCount = _uiState.value.scene.nodes.size
        val offsetX = (existingCount % 5) * 1.9f - 3.8f
        val offsetZ = ((existingCount / 5) % 3) * 1.6f - 1.6f
        val generated = com.example.engine.model.IndianStoryGenerators.createFromPreset(
            preset = preset,
            position = Vec3(offsetX, 0f, offsetZ)
        )
        mutateScene(recordUndo = true) { doc ->
            val addedNodes = listOf(generated.primaryNode) + generated.extraNodes
            val updatedTimeline = if (generated.keyframes.isNotEmpty()) {
                val maxKf = generated.keyframes.maxOf { it.frame }
                doc.timeline.copy(
                    totalFrames = maxOf(doc.timeline.totalFrames, maxKf),
                    keyframes = doc.timeline.keyframes + generated.keyframes
                )
            } else {
                doc.timeline
            }
            doc.copy(
                nodes = doc.nodes + addedNodes,
                timeline = updatedTimeline
            )
        }
        _uiState.update { it.copy(selectedNodeId = generated.primaryNode.id) }
        val tris = generated.primaryNode.mesh?.triangleCount ?: 0
        notify("Spawned ${preset.label} ($tris tris)")
    }

    fun spawnCurveTubePreset() {
        val existingCount = _uiState.value.scene.nodes.size
        val offsetZ = (existingCount % 3) * 1.4f - 1.4f
        val archPoints = listOf(
            Vec3(-2.0f, 0.1f, offsetZ),
            Vec3(-1.3f, 2.2f, offsetZ),
            Vec3(0.0f, 2.9f, offsetZ),
            Vec3(1.3f, 2.2f, offsetZ),
            Vec3(2.0f, 0.1f, offsetZ)
        )
        val node = ProceduralGeometryNodes.createTubeAlongCurve(
            name = "Curve Arch Tube",
            controlPoints = archPoints,
            radius = 0.18f,
            radialSegments = 12,
            pathSteps = 26,
            colorHex = 0xFF38BDF8L
        )
        mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Created Curve Tube (${node.mesh?.triangleCount ?: 0} tris)")
    }

    fun spawnParticleEffect(preset: ParticlePreset, count: Int = 24) {
        val totalFrames = _uiState.value.scene.timeline.totalFrames.coerceAtLeast(60)
        val bake = ProceduralGeometryNodes.createParticleEffectNodes(
            preset = preset,
            count = count,
            areaRadius = 4.2f,
            startFrame = 0,
            endFrame = totalFrames,
            seed = 13 + _uiState.value.scene.nodes.size * 7
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes + bake.nodes,
                timeline = doc.timeline.copy(keyframes = doc.timeline.keyframes + bake.keyframes)
            )
        }
        bake.nodes.firstOrNull()?.let { first ->
            _uiState.update { it.copy(selectedNodeId = first.id) }
        }
        notify("Baked ${bake.nodes.size} GPU-instanced ${preset.label} particles")
    }

    // --- Phase 2: Parametric Landscapes, 3D Clouds, God Rays, Ambient Particles & Pro Motion ---

    fun addParametricLandscape(
        preset: LandscapePreset = LandscapePreset.ALPINE,
        noiseType: LandscapeNoiseType = LandscapeNoiseType.RIDGED,
        size: Float = 24f,
        heightScale: Float = 6f,
        seed: Int = 42,
        seaLevel: Float = 0f,
        erosion: Float = 0.35f
    ) {
        val cfg = LandscapeConfig(
            preset = preset,
            noiseType = noiseType,
            gridSize = 40,
            size = size.coerceIn(6f, 80f),
            heightScale = heightScale.coerceIn(0.5f, 30f),
            seed = seed,
            seaLevel = seaLevel,
            erosion = erosion.coerceIn(0f, 1f)
        )
        val mesh = ProceduralLandscapeEngine.generateLandscapeMesh(cfg)
        val node = SceneNode(
            name = "${preset.label} Landscape",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = Vec3(0f, 0f, -4f)),
            mesh = mesh,
            material = MaterialData(
                name = "${preset.label} Terrain",
                baseColor = 0xFFFFFFFF,
                roughness = 0.86f,
                metallic = 0.02f
            ),
            landscapeConfig = cfg
        )
        mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Added ${preset.label} Landscape (${mesh.triangleCount} tris)")
    }

    fun updateSelectedLandscape(config: LandscapeConfig, recordUndo: Boolean = false) {
        val targetId = _uiState.value.selectedNodeId ?: return
        val clamped = config.copy(
            gridSize = config.gridSize.coerceIn(ProceduralLandscapeEngine.MIN_GRID_SIZE, ProceduralLandscapeEngine.MAX_GRID_SIZE),
            size = config.size.coerceIn(6f, 80f),
            heightScale = config.heightScale.coerceIn(0.5f, 30f),
            edgeFalloff = config.edgeFalloff.coerceIn(0f, 1f),
            erosion = config.erosion.coerceIn(0f, 1f),
            snowLine = config.snowLine.coerceIn(0.20f, 0.98f),
            cliffSlope = config.cliffSlope.coerceIn(0.25f, 0.96f)
        )
        val rebuiltMesh = ProceduralLandscapeEngine.generateLandscapeMesh(clamped)
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == targetId) {
                        n.copy(mesh = rebuiltMesh, landscapeConfig = clamped, sharedMeshId = null)
                    } else n
                }
            )
        }
    }

    fun paintSelectedTerrainBiomes(snowLine: Float, cliffSlope: Float, seaLevel: Float) {
        val target = selectedNode() ?: return
        val mesh = target.mesh ?: return
        val cfg = (target.landscapeConfig ?: LandscapeConfig()).copy(
            snowLine = snowLine.coerceIn(0.20f, 0.98f),
            cliffSlope = cliffSlope.coerceIn(0.25f, 0.96f),
            seaLevel = seaLevel
        )
        val painted = ProceduralLandscapeEngine.paintTerrainBiomes(
            mesh = mesh,
            snowLine = cfg.snowLine,
            cliffSlope = cfg.cliffSlope,
            seaLevel = cfg.seaLevel,
            preset = cfg.preset
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == target.id) {
                        n.copy(mesh = painted, landscapeConfig = cfg, sharedMeshId = null)
                    } else n
                }
            )
        }
        notify("Auto-painted terrain biomes (Snow ${(cfg.snowLine * 100).roundToInt()}%)")
    }

    fun addCloudCluster(
        puffs: Int = 10,
        scale: Float = 4f,
        roughness: Float = 0.45f,
        storminess: Float = 0.4f,
        seed: Int = 7
    ) {
        val cfg = CloudClusterConfig(
            puffs = puffs.coerceIn(5, 18),
            scale = scale.coerceIn(1f, 20f),
            roughness = roughness.coerceIn(0f, 1f),
            storminess = storminess.coerceIn(0f, 1f),
            seed = seed
        )
        val mesh = ProceduralLandscapeEngine.generateCloudClusterMesh(cfg)
        val node = SceneNode(
            name = "3D Cloud Cluster",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = Vec3(0f, 5.5f, -4f)),
            mesh = mesh,
            material = MaterialData(
                name = "Cloud Puff",
                baseColor = 0xFFFFFFFF,
                roughness = 0.92f,
                metallic = 0.0f
            ),
            castShadow = false,
            cloudConfig = cfg
        )
        mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Added 3D Cloud Cluster (${cfg.puffs} puffs)")
    }

    fun updateSelectedCloudCluster(config: CloudClusterConfig, recordUndo: Boolean = false) {
        val targetId = _uiState.value.selectedNodeId ?: return
        val clamped = config.copy(
            puffs = config.puffs.coerceIn(5, 18),
            scale = config.scale.coerceIn(1f, 20f),
            roughness = config.roughness.coerceIn(0f, 1f),
            storminess = config.storminess.coerceIn(0f, 1f)
        )
        val rebuilt = ProceduralLandscapeEngine.generateCloudClusterMesh(clamped)
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == targetId) {
                        n.copy(mesh = rebuilt, cloudConfig = clamped, sharedMeshId = null)
                    } else n
                }
            )
        }
    }

    fun addLightBeam(
        length: Float = 12f,
        radius: Float = 2.5f,
        colorHex: Long = 0xFFFFE8B0,
        intensity: Float = 0.55f,
        softness: Float = 1.6f
    ) {
        val beam = LightBeamData(
            length = length.coerceIn(1f, 60f),
            radius = radius.coerceIn(0.3f, 20f),
            color = colorHex,
            intensity = intensity.coerceIn(0f, 2f),
            softness = softness.coerceIn(0.4f, 4f)
        )
        val mesh = ProceduralLandscapeEngine.generateLightBeamMesh(beam)
        val node = SceneNode(
            name = "Volumetric Light Beam",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(
                position = Vec3(0f, 8.5f, 0f),
                rotation = Vec3(0f, 0f, -18f)
            ),
            mesh = mesh,
            material = MaterialData(
                name = "God Ray",
                baseColor = colorHex,
                roughness = 1f,
                metallic = 0f,
                unlit = true,
                cullMode = CullMode.NONE
            ),
            castShadow = false,
            lightBeam = beam
        )
        mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Added Volumetric Light Beam")
    }

    fun updateSelectedLightBeam(data: LightBeamData, recordUndo: Boolean = false) {
        val targetId = _uiState.value.selectedNodeId ?: return
        val clamped = data.copy(
            length = data.length.coerceIn(1f, 60f),
            radius = data.radius.coerceIn(0.3f, 20f),
            intensity = data.intensity.coerceIn(0f, 2f),
            softness = data.softness.coerceIn(0.4f, 4f)
        )
        val rebuilt = ProceduralLandscapeEngine.generateLightBeamMesh(clamped)
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == targetId) {
                        n.copy(
                            mesh = rebuilt,
                            lightBeam = clamped,
                            material = n.material.copy(baseColor = clamped.color),
                            sharedMeshId = null
                        )
                    } else n
                }
            )
        }
    }

    fun addAmbientParticles(
        preset: AmbientParticlePreset = AmbientParticlePreset.DUST,
        count: Int = 80,
        area: Float = 12f,
        speed: Float = 1.0f,
        seed: Int = 11
    ) {
        val data = AmbientParticleData(
            preset = preset,
            count = count.coerceIn(1, com.example.engine.model.AmbientParticleSystem.MAX_AMBIENT_PARTICLES),
            area = area.coerceIn(2f, 50f),
            speed = speed.coerceIn(0.1f, 5f),
            seed = seed,
            color = preset.defaultColorHex
        )
        val node = SceneNode(
            name = "${preset.label} Particles",
            nodeType = NodeType.MESH,
            primitiveKind = PrimitiveKind.CUSTOM,
            transform = Transform3D(position = Vec3(0f, 0f, 0f)),
            material = MaterialData(
                name = "${preset.label} Particle Mat",
                baseColor = data.color,
                roughness = 0.65f,
                metallic = 0f,
                emissionColor = data.color,
                emissionStrength = if (preset == AmbientParticlePreset.FIREFLIES) 1.6f else 0.15f
            ),
            castShadow = false,
            ambientParticles = data
        )
        mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
        _uiState.update { it.copy(selectedNodeId = node.id) }
        notify("Added ${data.count} GPU-instanced ${preset.label} particles")
    }

    fun updateSelectedAmbientParticles(data: AmbientParticleData, recordUndo: Boolean = false) {
        val targetId = _uiState.value.selectedNodeId ?: return
        val clamped = data.copy(
            count = data.count.coerceIn(1, com.example.engine.model.AmbientParticleSystem.MAX_AMBIENT_PARTICLES),
            area = data.area.coerceIn(2f, 50f),
            speed = data.speed.coerceIn(0.1f, 5f)
        )
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == targetId) {
                        n.copy(
                            ambientParticles = clamped,
                            material = n.material.copy(
                                baseColor = clamped.color,
                                emissionColor = clamped.color,
                                emissionStrength = if (clamped.preset == AmbientParticlePreset.FIREFLIES) 1.6f else 0.15f
                            )
                        )
                    } else n
                }
            )
        }
    }

    fun updateSelectedProceduralMotion(config: ProceduralMotionConfig, recordUndo: Boolean = false) {
        val targetId = _uiState.value.selectedNodeId ?: return
        val clamped = config.copy(
            swayAmplitudeDeg = config.swayAmplitudeDeg.coerceIn(0f, 60f),
            swaySpeed = config.swaySpeed.coerceIn(0.1f, 12f),
            spinDegPerSec = config.spinDegPerSec.coerceIn(-720f, 720f),
            flickerMinIntensity = config.flickerMinIntensity.coerceIn(0.05f, 3f),
            flickerMaxIntensity = config.flickerMaxIntensity.coerceIn(0.05f, 3f),
            flickerSpeed = config.flickerSpeed.coerceIn(0.5f, 24f)
        )
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == targetId) n.copy(proceduralMotion = clamped) else n
                }
            )
        }
    }

    fun setSelectedKeyframeEasing(curve: EasingCurve) {
        val targetId = _uiState.value.selectedNodeId ?: return
        val selectedKfId = _uiState.value.selectedKeyframeId
        val curFrame = _uiState.value.scene.timeline.currentFrame.roundToInt()
        val legacyInterp = when (curve) {
            EasingCurve.LINEAR -> InterpolationType.LINEAR
            EasingCurve.BOUNCE -> InterpolationType.BOUNCE
            EasingCurve.ELASTIC -> InterpolationType.ELASTIC
            else -> InterpolationType.EASE_IN_OUT
        }
        var updatedCount = 0
        mutateScene(recordUndo = true) { doc ->
            val nodeKfs = doc.timeline.keyframes.filter { it.targetNodeId == targetId }
            val exactFrameHasKf = nodeKfs.any { it.frame == curFrame }
            val fallbackFrame = if (!exactFrameHasKf && selectedKfId == null) {
                nodeKfs.minByOrNull { kotlin.math.abs(it.frame - curFrame) }?.frame
            } else null

            val nextKeyframes = doc.timeline.keyframes.map { kf ->
                val matchesSelected = selectedKfId != null && kf.id == selectedKfId
                val matchesFrame = selectedKfId == null && kf.targetNodeId == targetId &&
                    (kf.frame == curFrame || (fallbackFrame != null && kf.frame == fallbackFrame))
                if (matchesSelected || matchesFrame) {
                    updatedCount++
                    kf.copy(easing = curve, interpolation = legacyInterp)
                } else kf
            }
            doc.copy(timeline = doc.timeline.copy(keyframes = nextKeyframes))
        }
        if (updatedCount > 0) {
            notify("Applied ${curve.label} easing to $updatedCount keyframe(s)")
        } else {
            notify("Insert a keyframe first to set ${curve.label} easing")
        }
    }

    fun setSelectedKeyframeBezier(
        preset: KeyframeEasingPreset,
        outX: Float = preset.outX,
        outY: Float = preset.outY,
        inX: Float = preset.inX,
        inY: Float = preset.inY
    ) {
        val targetId = _uiState.value.selectedNodeId
        val selectedKfId = _uiState.value.selectedKeyframeId
        val curFrame = _uiState.value.scene.timeline.currentFrame.roundToInt()
        val ox = outX.coerceIn(0f, 1f)
        val oy = outY.coerceIn(-0.6f, 1.6f)
        val ix = inX.coerceIn(0f, 1f)
        val iy = inY.coerceIn(-0.6f, 1.6f)
        val legacyInterp = when (preset) {
            KeyframeEasingPreset.LINEAR -> InterpolationType.LINEAR
            KeyframeEasingPreset.STEP -> InterpolationType.STEP
            KeyframeEasingPreset.BOUNCE -> InterpolationType.BOUNCE
            else -> InterpolationType.EASE_IN_OUT
        }
        var updatedCount = 0
        mutateScene(recordUndo = true) { doc ->
            val nextKeyframes = doc.timeline.keyframes.map { kf ->
                val matchesSelected = selectedKfId != null && kf.id == selectedKfId
                val matchesFrame = selectedKfId == null && targetId != null &&
                    kf.targetNodeId == targetId && kf.frame == curFrame
                if (matchesSelected || matchesFrame) {
                    updatedCount++
                    kf.copy(
                        easingPreset = preset,
                        outX = ox,
                        outY = oy,
                        inX = ix,
                        inY = iy,
                        interpolation = legacyInterp
                    )
                } else kf
            }
            doc.copy(timeline = doc.timeline.copy(keyframes = nextKeyframes))
        }
        if (updatedCount > 0) {
            notify("Applied ${preset.label} F-Curve to $updatedCount keyframe(s)")
        }
    }

    fun updateOnionSkin(config: OnionSkinConfig) {
        val clamped = config.clamped()
        mutateScene(recordUndo = false) { doc -> doc.copy(onionSkin = clamped) }
        _uiState.update { it.copy(showOnionSkin = clamped.enabled) }
    }

    fun addVfxEmitter(
        name: String,
        preset: VfxParticlePreset = VfxParticlePreset.FIRE,
        position: Vec3 = Vec3.ZERO,
        maxParticles: Int = 400,
        scale: Float = 1.0f
    ): VfxEmitterConfig {
        val clamped = VfxEmitterConfig(
            id = "vfx_${System.nanoTime().toString(16)}",
            name = name.ifBlank { "${preset.label} Emitter" },
            preset = preset,
            position = position,
            count = maxParticles,
            scale = scale
        ).clamped()
        mutateScene(recordUndo = true) { doc ->
            val replaced = doc.vfxEmitters.filterNot { it.name.equals(clamped.name, ignoreCase = true) }
            doc.copy(vfxEmitters = replaced + clamped)
        }
        notify("Added ${clamped.preset.label} VFX emitter (${clamped.count} particles)")
        return clamped
    }

    fun removeVfxEmitter(emitterId: String) {
        mutateScene(recordUndo = true) { doc ->
            doc.copy(vfxEmitters = doc.vfxEmitters.filterNot { it.id == emitterId })
        }
    }

    // --- Phase 3: Dynamic Weather, Heightmap Terrain, Carve Path, PCG Scatter, Cull Distance & Snap-to-Terrain ---

    fun applyWeatherPreset(
        preset: WeatherPreset,
        intensity: Float = _uiState.value.scene.skyConfig.weatherIntensity
    ) {
        val clamped = intensity.coerceIn(0f, 1f)
        mutateScene(recordUndo = true) { doc ->
            WeatherController.applyWeatherPreset(doc, preset, clamped)
        }
        notify("Applied ${preset.label} weather (${(clamped * 100).roundToInt()}%)")
    }

    fun updateWeatherIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        val activeName = _uiState.value.scene.skyConfig.activeWeatherPreset
        if (activeName != null) {
            val preset = WeatherPreset.fromString(activeName)
            mutateScene(recordUndo = false) { doc ->
                WeatherController.applyWeatherPreset(doc, preset, clamped)
            }
        } else {
            mutateScene(recordUndo = false) { doc ->
                doc.copy(skyConfig = doc.skyConfig.copy(weatherIntensity = clamped))
            }
        }
    }

    fun importHeightmapFromUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    ctx.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                    val srcW = bounds.outWidth.coerceAtLeast(1)
                    val srcH = bounds.outHeight.coerceAtLeast(1)
                    var sample = 1
                    while (maxOf(srcW, srcH) / (sample * 2) >= 256) {
                        sample *= 2
                    }
                    val decodeOpts = BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    }
                    val raw = ctx.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, decodeOpts)
                    } ?: error("Unsupported heightmap image")

                    val dir = File(ctx.filesDir, "heightmaps").apply { mkdirs() }
                    val outFile = File(dir, "hm_${System.currentTimeMillis()}.png")
                    FileOutputStream(outFile).use { fos ->
                        raw.compress(Bitmap.CompressFormat.PNG, 100, fos)
                    }
                    val mesh = try {
                        ProceduralLandscapeEngine.generateFromHeightmapBitmap(
                            bitmap = raw,
                            size = 30f,
                            heightScale = 8f,
                            gridSize = 48
                        )
                    } finally {
                        raw.recycle()
                    }
                    outFile.absolutePath to mesh
                }
            }
            result.onFailure {
                notify("Heightmap load failed: ${it.message ?: "invalid image"}")
            }.onSuccess { (savedPath, mesh) ->
                val sel = selectedNode()
                if (sel != null && sel.landscapeConfig != null) {
                    val cfg = sel.landscapeConfig.copy(
                        gridSize = 48,
                        size = 30f,
                        heightScale = 8f,
                        heightmapPath = savedPath
                    )
                    mutateScene(recordUndo = true) { doc ->
                        doc.copy(
                            nodes = doc.nodes.map { n ->
                                if (n.id == sel.id) n.copy(mesh = mesh, landscapeConfig = cfg, sharedMeshId = null) else n
                            }
                        )
                    }
                    notify("Applied Heightmap image to ${sel.name}")
                } else {
                    val cfg = LandscapeConfig(
                        preset = LandscapePreset.ALPINE,
                        gridSize = 48,
                        size = 30f,
                        heightScale = 8f,
                        heightmapPath = savedPath
                    )
                    val node = SceneNode(
                        name = "Heightmap Terrain",
                        nodeType = NodeType.MESH,
                        primitiveKind = PrimitiveKind.CUSTOM,
                        mesh = mesh,
                        material = MaterialData(
                            name = "Terrain Material",
                            baseColor = 0xFFFFFFFF,
                            roughness = 0.88f,
                            metallic = 0.02f
                        ),
                        landscapeConfig = cfg
                    )
                    mutateScene(recordUndo = true) { doc -> doc.copy(nodes = doc.nodes + node) }
                    _uiState.update { it.copy(selectedNodeId = node.id) }
                    notify("Created 3D Terrain from Heightmap image")
                }
            }
        }
    }

    fun carveSelectedTerrainPath(
        width: Float,
        depth: Float,
        valleySmooth: Float,
        seed: Int
    ) {
        val sel = selectedNode() ?: return
        val mesh = sel.mesh ?: return
        val cfg = (sel.landscapeConfig ?: LandscapeConfig()).copy(
            pathWidth = width.coerceIn(0.4f, 20f),
            pathDepth = depth.coerceIn(0f, 12f),
            valleySmooth = valleySmooth.coerceIn(0f, 1f),
            pathSeed = seed
        )
        val carved = ProceduralLandscapeEngine.carveTerrainPath(
            mesh = mesh,
            width = cfg.pathWidth,
            depth = cfg.pathDepth,
            valleySmooth = cfg.valleySmooth,
            seed = cfg.pathSeed,
            snowLine = cfg.snowLine,
            cliffSlope = cfg.cliffSlope,
            seaLevel = cfg.seaLevel,
            preset = cfg.preset
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) n.copy(mesh = carved, landscapeConfig = cfg, sharedMeshId = null) else n
                }
            )
        }
        notify("Carved valley/path on ${sel.name}")
    }

    fun scatterOnSelectedTerrain(
        sourceNodeId: String,
        count: Int,
        minHeight: Float,
        maxHeight: Float,
        maxSlopeDeg: Float,
        minScale: Float = 0.8f,
        maxScale: Float = 1.35f,
        alignToNormal: Boolean = false,
        seed: Int = 42,
        layerName: String = "Scatter"
    ) {
        val terrain = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val source = docNow.nodes.firstOrNull { it.id == sourceNodeId && it.id != terrain.id }
        if (source == null) {
            notify("Select a source 3D object to scatter")
            return
        }
        val result = TerrainScatterEngine.scatterOnTerrain(
            terrainNode = terrain,
            sourceNode = source,
            config = TerrainScatterEngine.ScatterConfig(
                count = count.coerceIn(1, TerrainScatterEngine.MAX_SCATTER_COUNT),
                minHeight = minHeight,
                maxHeight = maxHeight,
                maxSlopeDeg = maxSlopeDeg,
                minScale = minScale,
                maxScale = maxScale,
                alignToNormal = alignToNormal,
                seed = seed,
                layerName = layerName.ifBlank { "Scatter_${source.name}" }
            )
        )
        if (result.scatteredNodes.isEmpty()) {
            notify("No terrain spots matched height/slope rules — widen range")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            val updated = doc.nodes.map { n ->
                if (n.id == source.id) result.updatedSourceNode else n
            }
            doc.copy(nodes = updated + result.scatteredNodes)
        }
        notify("Scattered ${result.scatteredNodes.size} instanced ${source.name} onto ${terrain.name}")
    }

    fun setSelectedNodeCullDistance(cullDistance: Float, recordUndo: Boolean = false) {
        val targetId = _uiState.value.selectedNodeId ?: return
        val clamped = cullDistance.coerceIn(0f, 200f)
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == targetId) n.copy(cullDistance = clamped) else n
                }
            )
        }
    }

    fun setLayerCullDistance(layerName: String, maxDistance: Float) {
        val clean = layerName.trim()
        if (clean.isEmpty()) return
        val clamped = maxDistance.coerceIn(0f, 200f)
        var count = 0
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.layerName.equals(clean, ignoreCase = true)) {
                        count++
                        n.copy(cullDistance = clamped)
                    } else n
                }
            )
        }
        notify("Set cull distance ${clamped.roundToInt()}m on $count object(s) in '$clean'")
    }

    fun snapSelectedNodeToTerrain(alignSlope: Boolean = false) {
        val sel = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val terrain = docNow.nodes.firstOrNull {
            it.id != sel.id && (it.landscapeConfig != null || it.name.contains("terrain", ignoreCase = true) || it.name.contains("landscape", ignoreCase = true))
        }
        if (terrain == null) {
            notify("Add a Landscape terrain first to snap onto")
            return
        }
        val snapped = TerrainScatterEngine.snapNodeToTerrain(sel, terrain, alignSlope = alignSlope)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) snapped else n
                }
            )
        }
        notify("Snapped ${sel.name} onto ${terrain.name}")
    }

    // --- Phase 4A: Offline Auto-Rig (6 Species), Async GVB Bind, DQS, Bone Sockets & Creature Motion ---

    fun fitAutoRigSkeleton(template: AutoRigTemplate) {
        val sel = selectedNode() ?: return
        val mesh = sel.mesh
        if (mesh == null || mesh.vertices.isEmpty()) {
            notify("Select a 3D mesh to fit an Auto-Rig skeleton")
            return
        }
        val fitted = AutoRigEngine.fitSkeletonToMesh(mesh, template)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(
                            skeleton = fitted,
                            useDualQuaternionSkinning = true
                        )
                    } else n
                }
            )
        }
        _uiState.update { it.copy(selectedBoneId = fitted.bones.firstOrNull()?.id) }
        notify("Fitted ${template.label} skeleton (${fitted.bones.size} bones) — tap Bind Skin (GVB)")
    }

    fun bindSelectedSkinGvb(voxelRes: Int = 44) {
        val sel = selectedNode() ?: return
        val mesh = sel.mesh
        val skel = sel.skeleton
        if (mesh == null || mesh.vertices.isEmpty()) {
            notify("Select a 3D mesh to bind skin weights")
            return
        }
        if (skel == null || skel.bones.isEmpty()) {
            notify("Fit a skeleton template first before binding skin")
            return
        }
        val targetId = sel.id
        val targetName = sel.name
        notify("Computing Geodesic Voxel skin weights for $targetName...")
        viewModelScope.launch {
            val boundMesh = withContext(Dispatchers.Default) {
                AutoRigEngine.bindSkinGvb(mesh, skel, voxelRes = voxelRes)
            }
            mutateScene(recordUndo = true) { doc ->
                doc.copy(
                    nodes = doc.nodes.map { n ->
                        if (n.id == targetId) {
                            n.copy(
                                mesh = boundMesh,
                                useDualQuaternionSkinning = true
                            )
                        } else n
                    }
                )
            }
            notify("Bound $targetName with Geodesic Voxel Weights + Dual Quaternion Skin")
        }
    }

    fun setSelectedDualQuaternionSkinning(enabled: Boolean) {
        val selId = _uiState.value.selectedNodeId ?: return
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == selId) n.copy(useDualQuaternionSkinning = enabled) else n
                }
            )
        }
        notify(if (enabled) "Dual Quaternion Skinning enabled" else "Linear Blend Skinning enabled")
    }

    fun attachSelectedToBone(
        targetCharNodeId: String,
        boneName: String,
        offsetPos: Vec3 = Vec3.ZERO,
        offsetRot: Vec3 = Vec3.ZERO,
        recordUndo: Boolean = true
    ) {
        val sel = selectedNode() ?: return
        if (sel.id == targetCharNodeId) {
            notify("Cannot attach an object to itself")
            return
        }
        val targetNode = _uiState.value.scene.nodes.firstOrNull { it.id == targetCharNodeId } ?: return
        val resolvedBone = targetNode.skeleton?.findBone(boneName)?.name ?: boneName
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(
                            attachedToNodeId = targetNode.id,
                            attachedBoneName = resolvedBone,
                            socketOffsetPos = offsetPos,
                            socketOffsetRot = offsetRot
                        )
                    } else n
                }
            )
        }
        if (recordUndo) {
            notify("Attached ${sel.name} to ${targetNode.name} -> $resolvedBone")
        }
    }

    fun detachSelectedFromBone() {
        val sel = selectedNode() ?: return
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(
                            attachedToNodeId = null,
                            attachedBoneName = null,
                            socketOffsetPos = Vec3.ZERO,
                            socketOffsetRot = Vec3.ZERO
                        )
                    } else n
                }
            )
        }
        notify("Detached ${sel.name} from bone socket")
    }

    fun applyCreatureBoneWave(
        bonePrefix: String = "Spine",
        axis: String = "Y",
        amplitudeDeg: Float = 18f,
        speed: Float = 1.5f,
        phaseLag: Float = 0.6f
    ) {
        val sel = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val endFrame = docNow.timeline.totalFrames.coerceAtLeast(90)
        val generated = CreatureMotionEngine.animateBoneWave(
            node = sel,
            bonePrefix = bonePrefix,
            axis = axis,
            amplitudeDeg = amplitudeDeg,
            speed = speed,
            phaseLag = phaseLag,
            startFrame = 0,
            endFrame = endFrame,
            fps = docNow.timeline.fps
        )
        if (generated.isEmpty()) {
            notify("No bones matching '$bonePrefix' found on ${sel.name}")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                timeline = doc.timeline.copy(
                    keyframes = CreatureMotionEngine.mergeBoneKeyframes(doc.timeline.keyframes, generated)
                )
            )
        }
        notify("Applied Bone Wave ($bonePrefix) across 0..$endFrame frames")
    }

    fun applyCreatureWingFlap(
        amplitudeDeg: Float = 35f,
        speed: Float = 2.0f
    ) {
        val sel = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val endFrame = docNow.timeline.totalFrames.coerceAtLeast(90)
        val generated = CreatureMotionEngine.animateWingFlap(
            node = sel,
            amplitudeDeg = amplitudeDeg,
            speed = speed,
            startFrame = 0,
            endFrame = endFrame,
            fps = docNow.timeline.fps
        )
        if (generated.isEmpty()) {
            notify("Fit a Bird or Dragon skeleton first to animate wing flap")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                timeline = doc.timeline.copy(
                    keyframes = CreatureMotionEngine.mergeBoneKeyframes(doc.timeline.keyframes, generated)
                )
            )
        }
        notify("Applied Wing Flap animation across 0..$endFrame frames")
    }

    fun applyCreatureQuadrupedWalk(
        speed: Float = 1.0f,
        strideDeg: Float = 24f,
        bodyWeight: Float = 0.5f
    ) {
        val sel = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val endFrame = docNow.timeline.totalFrames.coerceAtLeast(90)
        val generated = CreatureMotionEngine.animateQuadrupedWalk(
            node = sel,
            speed = speed,
            strideDeg = strideDeg,
            bodyWeight = bodyWeight,
            startFrame = 0,
            endFrame = endFrame,
            fps = docNow.timeline.fps
        )
        if (generated.isEmpty()) {
            notify("Fit a Quadruped or Dragon skeleton first to animate 4-leg walk")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                timeline = doc.timeline.copy(
                    keyframes = CreatureMotionEngine.mergeBoneKeyframes(doc.timeline.keyframes, generated)
                )
            )
        }
        notify("Applied Quadruped Walk cycle across 0..$endFrame frames")
    }

    // --- Phase 4B: Animated Water Lake, Surface Foliage/Vines, Real-World Scale & Viewport Reference Pin ---

    fun addWaterLake(name: String = "Water Lake") {
        val lake = SurfaceFoliageEngine.createWaterLakeNode(name = name)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes + lake)
        }
        _uiState.update { it.copy(selectedNodeId = lake.id, selectedBoneId = null) }
        notify("Added Animated Water Lake")
    }

    fun updateSelectedWaterProperties(waveSpeed: Float, waveHeight: Float) {
        val sel = selectedNode() ?: return
        if (!sel.isWaterSurface) return
        val clampedSpeed = waveSpeed.coerceIn(0f, 6f)
        val clampedHeight = waveHeight.coerceIn(0f, 0.5f)
        mutateScene(recordUndo = false) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(waterWaveSpeed = clampedSpeed, waterWaveHeight = clampedHeight)
                    } else n
                }
            )
        }
    }

    fun setSelectedRealHeight(targetHeightMeters: Float) {
        val sel = selectedNode() ?: return
        val beforeH = SurfaceFoliageEngine.measureWorldHeightMeters(sel)
        if (beforeH <= 1e-4f) {
            notify("Cannot measure height on flat or empty object")
            return
        }
        val resized = SurfaceFoliageEngine.setRealHeight(sel, targetHeightMeters)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) resized else it })
        }
        val afterH = SurfaceFoliageEngine.measureWorldHeightMeters(resized)
        notify(String.format(java.util.Locale.US, "Matched ${sel.name} height to %.2fm", afterH))
    }

    fun scatterFoliageOnSelectedMesh(
        sourceNodeId: String,
        count: Int = 36,
        mode: SurfaceScatterMode = SurfaceScatterMode.TOP_MOSS,
        minScale: Float = 0.6f,
        maxScale: Float = 1.2f,
        seed: Int = 42
    ) {
        val target = selectedNode() ?: return
        val source = _uiState.value.scene.nodes.firstOrNull { it.id == sourceNodeId } ?: run {
            notify("Select a valid source prop to scatter")
            return
        }
        val spawned = SurfaceFoliageEngine.scatterOnMesh(
            targetNode = target,
            sourcePropNode = source,
            count = count,
            mode = mode,
            minScale = minScale,
            maxScale = maxScale,
            seed = seed
        )
        if (spawned.isEmpty()) {
            notify("No matching surface faces found on ${target.name} for ${mode.label}")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes + spawned)
        }
        notify("Scattered ${spawned.size} linked ${source.name} (${mode.label}) on ${target.name}")
    }

    fun addHangingVinesToSelected(
        count: Int = 24,
        minLength: Float = 0.8f,
        maxLength: Float = 2.4f,
        seed: Int = 17
    ) {
        val target = selectedNode() ?: return
        val vineNode = SurfaceFoliageEngine.addHangingVines(
            targetNode = target,
            count = count,
            minLength = minLength,
            maxLength = maxLength,
            seed = seed
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes + vineNode)
        }
        notify("Added hanging vines to ${target.name}")
    }

    /**
     * Loads a local Reference Image via Zero-Permission Android Photo Picker and downscales
     * safely to max 1280px inside app-private storage. Strictly UI-only (never exported in MP4).
     */
    fun loadReferenceImageFromUri(uri: Uri) {
        safeLaunch("Could not load reference image") {
            val savedPath = withContext(Dispatchers.IO) {
                val ctx = getApplication<Application>()
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val srcW = bounds.outWidth.coerceAtLeast(1)
                val srcH = bounds.outHeight.coerceAtLeast(1)
                var sample = 1
                while ((srcW / sample) > 1280 || (srcH / sample) > 1280) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val raw = ctx.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                } ?: error("Unsupported image format")
                val scale = minOf(1280f / raw.width.coerceAtLeast(1), 1280f / raw.height.coerceAtLeast(1), 1f)
                val finalBmp = if (scale < 0.999f) {
                    val tw = (raw.width * scale).roundToInt().coerceAtLeast(16)
                    val th = (raw.height * scale).roundToInt().coerceAtLeast(16)
                    Bitmap.createScaledBitmap(raw, tw, th, true).also {
                        if (it !== raw) raw.recycle()
                    }
                } else raw
                val dir = File(ctx.filesDir, "reference_pins").apply { mkdirs() }
                val outFile = File(dir, "ref_${System.currentTimeMillis()}.jpg")
                FileOutputStream(outFile).use { fos ->
                    finalBmp.compress(Bitmap.CompressFormat.JPEG, 90, fos)
                }
                finalBmp.recycle()
                outFile.absolutePath
            }
            _uiState.update {
                it.copy(
                    referenceImagePath = savedPath,
                    referenceImageVisible = true
                )
            }
            notify("Pinned reference image (viewport only)")
        }
    }

    fun setReferenceImageMode(mode: ReferencePinMode) {
        _uiState.update { it.copy(referenceImageMode = mode) }
    }

    fun setReferenceImageOpacity(opacity: Float) {
        _uiState.update { it.copy(referenceImageOpacity = opacity.coerceIn(0f, 1f)) }
    }

    fun toggleReferenceImageVisible() {
        _uiState.update { it.copy(referenceImageVisible = !it.referenceImageVisible) }
    }

    fun clearReferenceImage() {
        _uiState.update { it.copy(referenceImagePath = null, referenceImageVisible = true) }
        notify("Cleared reference image pin")
    }

    // --- Phase 4C: 10-Style Locomotion Director, Walk-to-Target, Smart Interactions, Action Duel & Crowd Surround ---

    fun setSelectedLocomotionStyle(
        style: LocomotionStyle,
        speed: Float = 1.0f,
        blendFrames: Int = 10,
        enabled: Boolean = true,
        recordUndo: Boolean = true
    ) {
        val sel = selectedNode() ?: return
        val clampedSpeed = speed.coerceIn(ActionLocomotionEngine.MIN_SPEED, ActionLocomotionEngine.MAX_SPEED)
        val clampedBlend = blendFrames.coerceIn(ActionLocomotionEngine.MIN_BLEND_FRAMES, ActionLocomotionEngine.MAX_BLEND_FRAMES)
        val curFrame = _uiState.value.scene.timeline.currentFrame.roundToInt().coerceAtLeast(0)
        val prevCfg = sel.locomotionConfig
        val prevStyle = if (prevCfg != null && prevCfg.enabled && prevCfg.style != style) {
            prevCfg.style
        } else {
            prevCfg?.previousStyle
        }
        val nextCfg = LocomotionConfig(
            style = style,
            speed = clampedSpeed,
            blendFrames = clampedBlend,
            startFrame = if (prevCfg?.style != style) curFrame else prevCfg.startFrame,
            previousStyle = prevStyle,
            enabled = enabled
        )
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(locomotionConfig = nextCfg) else it })
        }
        if (recordUndo) {
            notify(if (enabled) "${sel.name}: ${style.label} gait (${String.format(java.util.Locale.US, "%.2fx", clampedSpeed)})" else "${sel.name}: Live gait turned off")
        }
    }

    fun walkSelectedToTarget(
        targetX: Float,
        targetZ: Float,
        style: LocomotionStyle = LocomotionStyle.NORMAL,
        durationFrames: Int = 72
    ) {
        val sel = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val fStart = docNow.timeline.currentFrame.roundToInt().coerceAtLeast(0)
        val fEnd = (fStart + durationFrames.coerceIn(12, 360)).coerceAtMost(VideoExporter.MAX_TIMELINE_FRAMES)
        val walkRes = ActionLocomotionEngine.generateWalkToTarget(
            node = sel,
            targetX = targetX,
            targetZ = targetZ,
            style = style,
            startFrame = fStart,
            endFrame = fEnd,
            scene = docNow,
            fps = docNow.timeline.fps
        )
        mutateScene(recordUndo = true) { doc ->
            val merged = ActionLocomotionEngine.mergeKeyframes(doc.timeline.keyframes, walkRes.keyframes)
            doc.copy(
                timeline = doc.timeline.copy(
                    totalFrames = maxOf(doc.timeline.totalFrames, fEnd),
                    keyframes = merged
                )
            )
        }
        notify("${sel.name} walks (${style.label}) to (${String.format(java.util.Locale.US, "%.1f", targetX)}, ${String.format(java.util.Locale.US, "%.1f", targetZ)}) f$fStart..f$fEnd")
    }

    fun interactSelectedWithProp(propNodeId: String?, action: InteractionAction) {
        val sel = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val prop = propNodeId?.let { pid -> docNow.nodes.firstOrNull { it.id == pid && it.id != sel.id } }
        val fStart = docNow.timeline.currentFrame.roundToInt().coerceAtLeast(0)
        val res = ActionChoreographyEngine.choreographInteraction(
            character = sel,
            prop = prop,
            action = action,
            startFrame = fStart,
            scene = docNow,
            fps = docNow.timeline.fps
        )
        mutateScene(recordUndo = true) { doc ->
            val nextNodes = if (res.updatedNodes.isEmpty()) doc.nodes else doc.nodes.map { res.updatedNodes[it.id] ?: it }
            val merged = ActionLocomotionEngine.mergeKeyframes(doc.timeline.keyframes, res.keyframes)
            doc.copy(
                nodes = nextNodes,
                timeline = doc.timeline.copy(
                    totalFrames = maxOf(doc.timeline.totalFrames, res.endFrame),
                    keyframes = merged
                )
            )
        }
        notify(res.summary)
    }

    fun choreographDuelWithSelected(
        opponentNodeId: String,
        style: DuelStyle = DuelStyle.SINGLE_SWORD,
        slowmoImpact: Boolean = true
    ) {
        val sel = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val opp = docNow.nodes.firstOrNull { it.id == opponentNodeId && it.id != sel.id } ?: run {
            notify("Select an opponent to choreograph a duel")
            return
        }
        val fStart = docNow.timeline.currentFrame.roundToInt().coerceAtLeast(0)
        val res = ActionChoreographyEngine.choreographDuel(
            fighterA = sel,
            fighterB = opp,
            style = style,
            startFrame = fStart,
            slowmoImpact = slowmoImpact,
            scene = docNow,
            fps = docNow.timeline.fps
        )
        mutateScene(recordUndo = true) { doc ->
            val merged = ActionLocomotionEngine.mergeKeyframes(doc.timeline.keyframes, res.keyframes)
            doc.copy(
                timeline = doc.timeline.copy(
                    totalFrames = maxOf(doc.timeline.totalFrames, res.endFrame),
                    keyframes = merged
                )
            )
        }
        notify(res.summary)
    }

    fun choreographCrowdSurroundSelected(
        attackerIds: List<String>,
        radius: Float = 3.0f
    ) {
        val hero = selectedNode() ?: return
        val docNow = _uiState.value.scene
        val attackers = attackerIds.mapNotNull { aid ->
            docNow.nodes.firstOrNull { it.id == aid && it.id != hero.id }
        }
        if (attackers.isEmpty()) {
            notify("Add 1 or more nearby characters to surround ${hero.name}")
            return
        }
        val fStart = docNow.timeline.currentFrame.roundToInt().coerceAtLeast(0)
        val res = ActionChoreographyEngine.choreographCrowdSurround(
            hero = hero,
            attackers = attackers,
            radius = radius,
            startFrame = fStart,
            scene = docNow,
            fps = docNow.timeline.fps
        )
        mutateScene(recordUndo = true) { doc ->
            val merged = ActionLocomotionEngine.mergeKeyframes(doc.timeline.keyframes, res.keyframes)
            doc.copy(
                timeline = doc.timeline.copy(
                    totalFrames = maxOf(doc.timeline.totalFrames, res.endFrame),
                    keyframes = merged
                )
            )
        }
        notify(res.summary)
    }

    // --- Phase 4D: Stylized Character Pro, Anime Toon Shader, Hair, Outfit Transfer, Spring Bones, Facial Expressions, Sculpt & Color Grading ---

    fun updateSelectedToonShader(
        enabled: Boolean,
        steps: Int,
        outlineWidth: Float,
        rimStrength: Float,
        smoothFaceNormals: Boolean,
        recordUndo: Boolean = true
    ) {
        val sel = selectedNode() ?: return
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id != sel.id) {
                        n
                    } else {
                        val applySmoothNow = enabled && smoothFaceNormals && !n.material.smoothFaceNormals
                        val updatedMesh = if (applySmoothNow && n.mesh != null) {
                            FacialExpressionEngine.applySmoothFaceNormals(n.mesh)
                        } else {
                            n.mesh
                        }
                        n.copy(
                            mesh = updatedMesh,
                            material = n.material.copy(
                                shaderStyle = if (enabled) "TOON" else "PBR",
                                toonSteps = steps.coerceIn(2, 4),
                                toonOutlineWidth = outlineWidth.coerceIn(0f, 0.08f),
                                toonRimStrength = rimStrength.coerceIn(0f, 1.5f),
                                smoothFaceNormals = enabled && smoothFaceNormals
                            )
                        )
                    }
                }
            )
        }
    }

    fun createHairOnSelected(
        style: HairPreset,
        count: Int = 8,
        length: Float = 0.45f,
        taper: Float = 0.15f,
        colorHex: Long = 0xFF2B1D14L
    ) {
        val target = selectedNode()
        val hairNode = HairBuilderEngine.createHairStrandNode(
            targetHead = target,
            style = style,
            count = count,
            length = length,
            taper = taper,
            colorHex = colorHex
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes + hairNode)
        }
        selectNode(hairNode.id)
        notify("Built ${style.label} (${hairNode.mesh?.triangleCount ?: 0} tris)")
    }

    fun fitAndTransferSelectedOutfit(
        bodyNodeId: String,
        offset: Float = 0.012f,
        thickness: Float = 0.008f
    ) {
        val outfit = selectedNode() ?: return
        val body = _uiState.value.scene.nodes.firstOrNull { it.id == bodyNodeId } ?: return
        if (outfit.id == body.id || outfit.mesh == null || body.mesh == null || body.skeleton == null) {
            notify("Select an outfit mesh and a rigged character body.")
            return
        }
        val transferred = OutfitWeightTransferEngine.fitAndTransferWeights(
            outfit = outfit,
            body = body,
            offset = offset,
            thickness = thickness
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == outfit.id) transferred else it })
        }
        notify("Fitted ${outfit.name} & transferred weights from ${body.name}")
    }

    fun addSpringBoneToSelected(
        boneName: String,
        stiffness: Float = 0.45f,
        damping: Float = 0.25f,
        gravity: Float = 0.30f
    ) {
        val sel = selectedNode() ?: return
        val cleanName = boneName.trim().ifEmpty { "Hair_Root" }
        val cfg = SpringBoneConfig(
            boneName = cleanName,
            stiffness = stiffness.coerceIn(0.05f, 1.0f),
            damping = damping.coerceIn(0.05f, 1.0f),
            gravity = gravity.coerceIn(0f, 1.5f)
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id != sel.id) n
                    else n.copy(springBones = n.springBones.filterNot { it.boneName.equals(cleanName, ignoreCase = true) } + cfg)
                }
            )
        }
        notify("Spring bone attached to $cleanName")
    }

    fun removeSpringBoneFromSelected(boneName: String) {
        val sel = selectedNode() ?: return
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id != sel.id) n
                    else n.copy(springBones = n.springBones.filterNot { it.boneName.equals(boneName, ignoreCase = true) })
                }
            )
        }
        notify("Removed spring bone $boneName")
    }

    fun setSelectedFacialExpression(
        preset: FacialExpressionPreset,
        weight: Float = 1.0f,
        autoBlink: Boolean = true,
        recordUndo: Boolean = true
    ) {
        val sel = selectedNode() ?: return
        val cfg = FacialExpressionConfig(
            preset = preset,
            weight = weight.coerceIn(0f, 1f),
            autoBlink = autoBlink
        )
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(facialExpression = cfg) else it })
        }
    }

    fun applySymmetrySculptOnSelected(
        brush: SculptBrush,
        radius: Float = 0.40f,
        strength: Float = 0.45f,
        mirrorX: Boolean = true
    ) {
        val sel = selectedNode() ?: return
        val mesh = sel.mesh ?: return
        val bounds = mesh.computeLocalBounds()
        // Sculpt upper-front cheek/crown region symmetrically around +X and -X
        val spanX = (bounds.max.x - bounds.min.x).coerceAtLeast(0.2f)
        val spanY = (bounds.max.y - bounds.min.y).coerceAtLeast(0.2f)
        val center = Vec3(
            x = spanX * 0.22f,
            y = bounds.min.y + spanY * 0.72f,
            z = bounds.max.z * 0.65f
        )
        val delta = Vec3(0.035f, 0.025f, 0.045f)
        val res = SymmetrySculptEngine.applyBrush(
            mesh = mesh,
            brush = brush,
            centerLocal = center,
            deltaLocal = delta,
            radius = radius,
            strength = strength,
            mirrorX = mirrorX
        )
        if (!res.ok) {
            notify(res.message)
            return
        }
        if (res.affectedVertices > 0) {
            mutateScene(recordUndo = true) { doc ->
                doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(mesh = res.mesh) else it })
            }
        }
        notify(res.message)
    }

    fun toggleSculptMode(enabled: Boolean) {
        if (enabled && selectedNode()?.mesh == null) {
            notify("Select a 3D mesh first to enter Sculpt Mode")
            return
        }
        if (!enabled && sculptPreStrokeSnapshot != null) {
            endSculptStroke()
        }
        _uiState.update { state ->
            state.copy(
                isSculptMode = enabled,
                sculptBrushRingScreenPos = if (enabled) state.sculptBrushRingScreenPos else null,
                weightPaintConfig = if (enabled) state.weightPaintConfig.copy(enabled = false) else state.weightPaintConfig,
                texturePaintConfig = if (enabled) state.texturePaintConfig.copy(enabled = false) else state.texturePaintConfig
            )
        }
    }

    fun setSculptBrush(brush: SculptBrush) {
        _uiState.update { it.copy(activeSculptBrush = brush) }
    }

    fun setSculptRadius(radius: Float) {
        _uiState.update { it.copy(sculptRadius = radius.coerceIn(0.05f, 2.0f)) }
    }

    fun setSculptStrength(strength: Float) {
        _uiState.update { it.copy(sculptStrength = strength.coerceIn(0.05f, 1.0f)) }
    }

    fun setSculptSubtract(subtract: Boolean) {
        _uiState.update { it.copy(sculptSubtract = subtract) }
    }

    fun setSculptSymmetry(x: Boolean, y: Boolean, z: Boolean) {
        _uiState.update { it.copy(sculptMirrorX = x, sculptMirrorY = y, sculptMirrorZ = z) }
    }

    fun updateSculptBrushRingScreenPos(pos: androidx.compose.ui.geometry.Offset?) {
        _uiState.update { it.copy(sculptBrushRingScreenPos = pos) }
    }

    fun beginSculptStroke() {
        val sel = selectedNode() ?: return
        if (sel.mesh == null) return
        timelineController.commitPlaybackFrameToScene()
        sculptPreStrokeSnapshot = _uiState.value.scene
        sculptStrokeAffectedAny = false
    }

    fun applyViewportSculptDrag(hitLocalPos: Vec3, deltaLocal: Vec3) {
        val stateNow = _uiState.value
        val selId = stateNow.selectedNodeId ?: return
        val sel = stateNow.scene.nodes.firstOrNull { it.id == selId } ?: return
        val mesh = sel.mesh ?: return
        val res = com.example.engine.model.NativeSculptBridge.applyStroke(
            mesh = mesh,
            brush = stateNow.activeSculptBrush,
            centerLocal = hitLocalPos,
            deltaLocal = deltaLocal,
            radius = stateNow.sculptRadius,
            strength = stateNow.sculptStrength,
            subtract = stateNow.sculptSubtract,
            mirrorX = stateNow.sculptMirrorX,
            mirrorY = stateNow.sculptMirrorY,
            mirrorZ = stateNow.sculptMirrorZ
        )
        if (!res.ok) {
            notify(res.message)
            return
        }
        if (res.affectedVertices > 0) {
            sculptStrokeAffectedAny = true
            mutateScene(recordUndo = false) { doc ->
                doc.copy(nodes = doc.nodes.map { if (it.id == selId) it.copy(mesh = res.mesh) else it })
            }
        }
    }

    fun endSculptStroke() {
        val snap = sculptPreStrokeSnapshot
        val changed = sculptStrokeAffectedAny
        sculptPreStrokeSnapshot = null
        sculptStrokeAffectedAny = false
        if (snap != null && changed) {
            historyController.pushUndo(snap)
            _uiState.update { state ->
                state.copy(
                    canUndo = historyController.canUndo,
                    canRedo = false,
                    isDirty = true,
                    sculptBrushRingScreenPos = null
                )
            }
            scheduleRecoveryAutosave()
        } else {
            _uiState.update { it.copy(sculptBrushRingScreenPos = null) }
        }
    }

    fun subdivideSelectedForSculpt() {
        val sel = selectedNode() ?: return
        val mesh = sel.mesh ?: return
        val projectedVerts = mesh.vertexCount * 4
        if (projectedVerts > com.example.engine.model.NativeSculptBridge.MAX_SCULPT_VERTICES) {
            notify("Cannot subdivide further (sculpt cap is ${com.example.engine.model.NativeSculptBridge.MAX_SCULPT_VERTICES} vertices)")
            return
        }
        val nextMesh = NativeModelingBridge.subdivideSmooth(mesh, 1)
        if (nextMesh.vertexCount > com.example.engine.model.NativeSculptBridge.MAX_SCULPT_VERTICES) {
            notify("Subdivided mesh exceeds sculpt cap (${nextMesh.vertexCount}v)")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(mesh = nextMesh) else it })
        }
        notify("Subdivided ${sel.name} to ${nextMesh.vertexCount} vertices")
    }

    fun updateColorGrading(config: ColorGradingConfig) {
        mutateScene(recordUndo = false) { doc ->
            doc.copy(skyConfig = doc.skyConfig.copy(colorGrading = config.clamped()))
        }
    }

    fun updateProceduralHdri(config: ProceduralHdriConfig) {
        val safe = config.clamped()
        mutateScene(recordUndo = false) { doc ->
            doc.copy(
                skyConfig = doc.skyConfig.copy(
                    sunElevationDeg = if (safe.enabled) safe.sunElevationDeg else doc.skyConfig.sunElevationDeg,
                    exposure = if (safe.enabled) safe.exposure else doc.skyConfig.exposure,
                    proceduralHdri = safe
                )
            )
        }
    }

    fun applyStudioLookdevPreset(preset: ProceduralHdriPreset) {
        mutateScene(recordUndo = true) { doc ->
            ProceduralHdriEngine.applyStudioLookdev(doc, preset)
        }
        notify("Applied Studio Lookdev: ${preset.displayName} (${_uiState.value.scene.skyConfig.proceduralHdri.tonemap.displayName})")
    }

    fun autoFitSelectedNode(
        category: AutoFitCategory = AutoFitCategory.AUTO,
        avoidOverlap: Boolean = true
    ) {
        val sel = selectedNode() ?: run {
            notify("Select a 3D object first to run Smart Auto-Fit")
            return
        }
        var summary = ""
        mutateScene(recordUndo = true) { doc ->
            val res = AutoFitEngine.autoFitNode(
                scene = doc,
                nodeId = sel.id,
                category = category,
                targetSurface = "AUTO",
                avoidOverlap = avoidOverlap
            )
            summary = res.summary
            res.scene
        }
        if (summary.isNotBlank()) notify(summary)
    }

    // --- Phase C: Modular Pro Auto-Rig, 6-Pin Smart Landmarks, 3-Bone Animal IK, Smart Bind & Facial Sub-Rig ---

    fun applyModularPresetRig(preset: ModularRigPreset) {
        val sel = selectedNode() ?: return
        val mesh = sel.mesh
        if (mesh == null || mesh.vertices.isEmpty()) {
            notify("Select a 3D mesh first to create a ${preset.label} rig")
            return
        }
        val fitted = ModularAutoRigEngine.createPresetRig(mesh, preset)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(skeleton = fitted, useDualQuaternionSkinning = true, referenceEditMode = false)
                    } else n
                }
            )
        }
        _uiState.update { it.copy(selectedBoneId = fitted.bones.firstOrNull()?.id) }
        notify("Built ${preset.label} (${fitted.bones.size} bones)")
    }

    fun placeRigLandmarksOnSelected(
        chinY: Float = 0f,
        neckY: Float = 0f,
        shoulderXyz: String = "",
        wristXyz: String = "",
        hipY: Float = 0f,
        ankleY: Float = 0f,
        mirror: Boolean = true
    ) {
        val sel = selectedNode() ?: return
        val mesh = sel.mesh
        if (mesh == null || mesh.vertices.isEmpty()) {
            notify("Select a 3D character mesh to place 6-Pin landmarks")
            return
        }
        val (skeleton, landmarks) = ModularAutoRigEngine.fitSkeletonFromLandmarks(
            mesh = mesh,
            chinY = chinY,
            neckY = neckY,
            shoulderXyz = shoulderXyz,
            wristXyz = wristXyz,
            hipY = hipY,
            ankleY = ankleY,
            mirror = mirror,
            existingLandmarks = sel.rigLandmarks
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(
                            skeleton = skeleton,
                            rigLandmarks = landmarks,
                            useDualQuaternionSkinning = true
                        )
                    } else n
                }
            )
        }
        _uiState.update { it.copy(selectedBoneId = skeleton.bones.firstOrNull()?.id) }
        notify("6-Pin Smart Landmarks fitted (${skeleton.bones.size} bones, X-Mirror=${if (mirror) "ON" else "OFF"})")
    }

    fun toggleReferenceEditMode(enabled: Boolean) {
        val sel = resolveActiveRigTarget() ?: return
        mutateScene(recordUndo = false) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) n.copy(referenceEditMode = enabled) else n
                }
            )
        }
        notify(if (enabled) "Reference Edit Mode ON — nudge joints, then tap Match & Rebuild Rig" else "Reference Edit Mode OFF")
    }

    fun nudgeSelectedReferenceBone(deltaLocal: Vec3, mirror: Boolean = true) {
        val sel = resolveActiveRigTarget() ?: return
        val skel = sel.skeleton ?: return
        val boneId = _uiState.value.selectedBoneId ?: skel.bones.firstOrNull()?.id ?: return
        val updatedSkel = ModularAutoRigEngine.nudgeReferenceBone(skel, boneId, deltaLocal, mirror = mirror)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) n.copy(skeleton = updatedSkel, referenceEditMode = true) else n
                }
            )
        }
    }

    fun matchAndRebuildSelectedRig(keepAnimation: Boolean = true) {
        val sel = resolveActiveRigTarget() ?: return
        val skel = sel.skeleton
        if (skel == null || skel.bones.isEmpty()) {
            notify("Fit a skeleton before running Match & Rebuild Rig")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            val (updatedNode, updatedTimeline) = ModularAutoRigEngine.matchAndRebuildRig(
                node = sel,
                timeline = doc.timeline,
                keepAnimation = keepAnimation,
                rebindSmart = true
            )
            doc.copy(
                nodes = doc.nodes.map { n -> if (n.id == sel.id) updatedNode else n },
                timeline = updatedTimeline
            )
        }
        notify("Matched & Rebuilt Rig (${sel.skeleton.bones.size} bones, animation ${if (keepAnimation) "preserved" else "reset"})")
    }

    fun addModularLimbOnSelected(
        limbType: ModularLimbType,
        parentBone: String = "Spine",
        boneCount: Int = 3,
        mirror: Boolean = true
    ) {
        val sel = resolveActiveRigTarget() ?: selectedNode() ?: return
        val baseSkel = sel.skeleton ?: SkeletonData(emptyList())
        val (updatedSkel, addedIds) = ModularAutoRigEngine.addRigLimb(
            skeleton = baseSkel,
            mesh = sel.mesh,
            limbType = limbType,
            parentBoneName = parentBone,
            boneCount = boneCount,
            mirror = mirror
        )
        if (addedIds.isEmpty()) {
            notify("Bone limit reached (${SkeletonData.MAX_BONES} max bones for 60 FPS GPU skinning)")
            return
        }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(skeleton = updatedSkel, useDualQuaternionSkinning = true)
                    } else n
                }
            )
        }
        _uiState.update { it.copy(selectedBoneId = addedIds.first()) }
        notify("Added ${limbType.label} (+${addedIds.size} bones, total ${updatedSkel.bones.size}/${SkeletonData.MAX_BONES})")
    }

    fun solve3BoneIkOnSelected(
        limbName: String,
        targetWorld: Vec3,
        influence: Float = 0.75f,
        recordUndo: Boolean = true
    ) {
        val sel = resolveActiveRigTarget() ?: return
        val frame = _uiState.value.scene.timeline.currentFrame.roundToInt()
        var errCm = 0f
        var solved = false
        mutateScene(recordUndo = recordUndo) { doc ->
            val (nextDoc, res) = IkSolverEngine.applySolve3BoneIkToScene(
                scene = doc,
                nodeId = sel.id,
                limbName = limbName,
                targetWorld = targetWorld,
                influence = influence,
                frame = if (recordUndo) frame else -1
            )
            if (res != null) {
                solved = true
                errCm = res.errorMeters * 100f
            }
            nextDoc
        }
        if (solved && recordUndo) {
            notify("3-Bone Animal IK solved ($limbName • influence=${String.format(java.util.Locale.US, "%.2f", influence)} • err=${String.format(java.util.Locale.US, "%.1f", errCm)}cm)")
        } else if (!solved) {
            notify("Add a 3-Bone Leg or Quadruped rig first to use 3-Bone Animal IK")
        }
    }

    fun setThreeBoneIkInfluence(influence: Float) {
        val sel = resolveActiveRigTarget() ?: return
        val clamped = influence.coerceIn(0f, 1f)
        mutateScene(recordUndo = false) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) n.copy(threeBoneIkInfluence = clamped) else n
                }
            )
        }
    }

    fun smartBindSelectedRig(
        splitParts: Boolean = true,
        lockEyeballs: Boolean = true,
        smoothPasses: Int = 2
    ) {
        val sel = resolveActiveRigTarget() ?: selectedNode() ?: return
        val mesh = sel.mesh
        val skel = sel.skeleton
        if (mesh == null || mesh.vertices.isEmpty() || skel == null || skel.bones.isEmpty()) {
            notify("Select a mesh with a skeleton first to run Smart Bind")
            return
        }
        val targetId = sel.id
        val targetName = sel.name
        notify("Running C++ Split-Part Smart Bind for $targetName...")
        viewModelScope.launch {
            val boundMesh = withContext(Dispatchers.Default) {
                ModularAutoRigEngine.smartBindSkin(
                    mesh = mesh,
                    skeleton = skel,
                    splitParts = splitParts,
                    lockEyeballs = lockEyeballs,
                    smoothPasses = smoothPasses
                )
            }
            mutateScene(recordUndo = true) { doc ->
                doc.copy(
                    nodes = doc.nodes.map { n ->
                        if (n.id == targetId) {
                            n.copy(mesh = boundMesh, useDualQuaternionSkinning = true)
                        } else n
                    }
                )
            }
            notify("Smart Bound $targetName (Split=${if (splitParts) "ON" else "OFF"}, EyeLock=${if (lockEyeballs) "ON" else "OFF"}, Smooth=${smoothPasses}x)")
        }
    }

    fun smoothSelectedSkinWeights(smoothPasses: Int = 2) {
        val sel = resolveActiveRigTarget() ?: return
        val mesh = sel.mesh ?: return
        val skel = sel.skeleton ?: return
        val targetId = sel.id
        val targetName = sel.name
        viewModelScope.launch {
            val smoothed = withContext(Dispatchers.Default) {
                ModularAutoRigEngine.smoothMeshWeights(mesh, skel, smoothPasses = smoothPasses)
            }
            mutateScene(recordUndo = true) { doc ->
                doc.copy(
                    nodes = doc.nodes.map { n ->
                        if (n.id == targetId) n.copy(mesh = smoothed) else n
                    }
                )
            }
            notify("Smoothed skin weights on $targetName (${smoothPasses}x Laplacian passes)")
        }
    }

    fun toggleSelectedFacialRig(
        enabled: Boolean,
        blinkValue: Float = 0f,
        recordUndo: Boolean = true
    ) {
        val sel = resolveActiveRigTarget() ?: return
        if (sel.skeleton == null || sel.skeleton.bones.isEmpty()) {
            notify("Attach or fit a skeleton before toggling Facial Sub-Rig")
            return
        }
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        ModularAutoRigEngine.toggleFacialRig(n, enabled = enabled, blinkValue = blinkValue)
                    } else n
                }
            )
        }
        if (recordUndo) {
            notify(if (enabled) "Facial Sub-Rig enabled (Smart Blink ready)" else "Facial Sub-Rig removed")
        }
    }

    fun selectBoneFromTouchPicker(boneId: String, ikLimb: IkLimb?) {
        val sel = resolveActiveRigTarget() ?: return
        val matched = sel.skeleton?.findBone(boneId)
        _uiState.update { state ->
            state.copy(
                selectedNodeId = sel.id,
                selectedBoneId = matched?.id ?: boneId,
                selectedIkLimb = ikLimb ?: state.selectedIkLimb,
                editorMode = EditorMode.POSE,
                showSkeleton = true
            )
        }
    }

    // =========================================================================================
    // PHASE D1 — GUIDED BODY + 5-FINGER HAND RIG WIZARD, CALIBRATE POSE OFFSET & WEIGHT PAINT
    // =========================================================================================

    fun setRigWizardStep(step: com.example.engine.model.RigWizardStep) {
        val sel = resolveActiveRigTarget() ?: selectedNode()
        val enteringWeightPaint = (step == com.example.engine.model.RigWizardStep.WEIGHT_PAINT)
        val enteringBodyOrHand = (step == com.example.engine.model.RigWizardStep.RIG_BODY || step == com.example.engine.model.RigWizardStep.RIG_HAND)
        val defaultBoneId = _uiState.value.selectedBoneId ?: sel?.skeleton?.bones?.firstOrNull()?.id
        _uiState.update { st ->
            st.copy(
                rigWizardStep = step,
                showSkeleton = if (enteringBodyOrHand || enteringWeightPaint) true else st.showSkeleton,
                editorMode = if (step == com.example.engine.model.RigWizardStep.ANIMATE || enteringWeightPaint) EditorMode.POSE else st.editorMode,
                selectedBoneId = defaultBoneId,
                weightPaintConfig = st.weightPaintConfig.copy(
                    enabled = enteringWeightPaint,
                    activeBoneId = defaultBoneId ?: st.weightPaintConfig.activeBoneId
                )
            )
        }
        if (sel != null && sel.skeleton != null) {
            mutateScene(recordUndo = false) { doc ->
                doc.copy(
                    nodes = doc.nodes.map { n ->
                        if (n.id == sel.id) {
                            n.copy(
                                weightHeatmapEnabled = enteringWeightPaint,
                                weightHeatmapBoneId = if (enteringWeightPaint) (defaultBoneId ?: n.weightHeatmapBoneId) else n.weightHeatmapBoneId
                            )
                        } else n
                    }
                )
            }
        }
    }

    fun setRigJointPlacementMode(mode: com.example.engine.model.JointPlacementMode) {
        _uiState.update { it.copy(rigJointPlacementMode = mode) }
    }

    fun setRigWizardSymmetry(enabled: Boolean) {
        _uiState.update { it.copy(rigWizardSymmetry = enabled) }
    }

    fun rigHandFingersOnSelected(
        fingerCount: Int = 5,
        mirror: Boolean = _uiState.value.rigWizardSymmetry,
        thumbAngleDeg: Float = 35f
    ) {
        val sel = resolveActiveRigTarget() ?: selectedNode() ?: return
        val res = com.example.engine.animation.GuidedRigAndWeightPaintEngine.rigHandFingers(
            node = sel,
            fingerCount = fingerCount,
            mirror = mirror,
            thumbAngleDeg = thumbAngleDeg
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n -> if (n.id == sel.id) res.node else n }
            )
        }
        notify("Rigged ${res.fingerCountPerHand}-finger hand (+${res.addedFingerBones} finger bones, total ${res.totalBones}/${SkeletonData.MAX_BONES})")
    }

    fun snapRigJointOnSelected(
        jointName: String? = _uiState.value.selectedBoneId,
        placement: com.example.engine.model.JointPlacementMode = _uiState.value.rigJointPlacementMode,
        snapToCenter: Boolean = false,
        mirror: Boolean = _uiState.value.rigWizardSymmetry
    ) {
        val sel = resolveActiveRigTarget() ?: return
        val targetJoint = jointName?.takeIf { it.isNotBlank() } ?: sel.skeleton?.bones?.firstOrNull()?.id ?: return
        val updated = com.example.engine.animation.GuidedRigAndWeightPaintEngine.snapRigJoint(
            node = sel,
            jointName = targetJoint,
            placement = placement,
            snapToCenter = snapToCenter,
            mirror = mirror
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) updated else n })
        }
        val modeLabel = if (snapToCenter) "Center X=0" else placement.label
        notify("Snapped $targetJoint ($modeLabel${if (mirror && !snapToCenter) " • Mirrored" else ""})")
    }

    fun mirrorRigBodyJointsOnSelected(leftToRight: Boolean) {
        val sel = resolveActiveRigTarget() ?: return
        val updated = com.example.engine.animation.GuidedRigAndWeightPaintEngine.mirrorBodyJoints(sel, leftToRight)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) updated else n })
        }
        notify(if (leftToRight) "Mirrored Left joints → Right" else "Mirrored Right joints → Left")
    }

    fun setPoseOffsetBodyPart(part: com.example.engine.model.PoseOffsetBodyPart) {
        _uiState.update { it.copy(poseOffsetBodyPart = part) }
    }

    fun setPoseOffsetMirror(mirror: Boolean) {
        _uiState.update { it.copy(poseOffsetMirror = mirror) }
    }

    fun calibratePoseOffsetOnSelected(
        bodyPart: com.example.engine.model.PoseOffsetBodyPart = _uiState.value.poseOffsetBodyPart,
        offsetX: Float,
        offsetY: Float,
        offsetZ: Float,
        mirror: Boolean = _uiState.value.poseOffsetMirror,
        recordUndo: Boolean = false
    ) {
        val sel = resolveActiveRigTarget() ?: return
        val updated = com.example.engine.animation.GuidedRigAndWeightPaintEngine.calibratePoseOffset(
            node = sel,
            bodyPart = bodyPart,
            offsetX = offsetX,
            offsetY = offsetY,
            offsetZ = offsetZ,
            mirror = mirror
        )
        mutateScene(recordUndo = recordUndo) { doc ->
            doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) updated else n })
        }
    }

    fun resetPoseOffsetOnSelected(
        bodyPart: com.example.engine.model.PoseOffsetBodyPart = _uiState.value.poseOffsetBodyPart,
        mirror: Boolean = _uiState.value.poseOffsetMirror
    ) {
        val sel = resolveActiveRigTarget() ?: return
        val updated = com.example.engine.animation.GuidedRigAndWeightPaintEngine.resetPoseOffset(sel, bodyPart, mirror)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) updated else n })
        }
        notify("Reset ${bodyPart.label} Pose Offset")
    }

    fun resetAllPoseOffsetsOnSelected() {
        val sel = resolveActiveRigTarget() ?: return
        val updated = com.example.engine.animation.GuidedRigAndWeightPaintEngine.resetAllPoseOffsets(sel)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) updated else n })
        }
        notify("Reset all Pose Offsets on ${sel.name}")
    }

    fun applyCalibratePreviewMotion(motion: com.example.engine.model.CalibratePreviewMotion) {
        val sel = resolveActiveRigTarget() ?: return
        val updated = com.example.engine.animation.GuidedRigAndWeightPaintEngine.applyPreviewPoseToSkeleton(sel, motion)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) updated else n })
        }
        notify("Calibration preview: ${motion.label}")
    }

    fun updateWeightPaintConfig(transform: (com.example.engine.model.WeightPaintConfig) -> com.example.engine.model.WeightPaintConfig) {
        val prev = _uiState.value.weightPaintConfig
        val next = transform(prev)
        _uiState.update { st ->
            st.copy(
                weightPaintConfig = next,
                selectedBoneId = next.activeBoneId ?: st.selectedBoneId
            )
        }
        if (prev.enabled != next.enabled || prev.activeBoneId != next.activeBoneId) {
            val sel = resolveActiveRigTarget() ?: return
            mutateScene(recordUndo = false) { doc ->
                doc.copy(
                    nodes = doc.nodes.map { n ->
                        if (n.id == sel.id) {
                            n.copy(
                                weightHeatmapEnabled = next.enabled,
                                weightHeatmapBoneId = next.activeBoneId ?: n.weightHeatmapBoneId
                            )
                        } else n
                    }
                )
            }
        }
    }

    fun setWeightHeatmapModeOnSelected(enabled: Boolean, boneName: String? = null) {
        val sel = resolveActiveRigTarget() ?: return
        val targetBoneId = boneName?.takeIf { it.isNotBlank() }?.let { sel.skeleton?.findBone(it)?.id }
            ?: _uiState.value.selectedBoneId
            ?: sel.skeleton?.bones?.firstOrNull()?.id
        _uiState.update { st ->
            st.copy(
                selectedBoneId = targetBoneId ?: st.selectedBoneId,
                showSkeleton = if (enabled) true else st.showSkeleton,
                weightPaintConfig = st.weightPaintConfig.copy(
                    enabled = enabled,
                    activeBoneId = targetBoneId ?: st.weightPaintConfig.activeBoneId
                )
            )
        }
        mutateScene(recordUndo = false) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(
                            weightHeatmapEnabled = enabled,
                            weightHeatmapBoneId = targetBoneId ?: n.weightHeatmapBoneId
                        )
                    } else n
                }
            )
        }
        notify(if (enabled) "Weight Heatmap ON (${targetBoneId ?: "Active Bone"})" else "Weight Heatmap OFF")
    }

    fun paintBoneWeightOnSelected(
        centerLocal: Vec3,
        dragDir: Vec3 = Vec3(0f, 1f, 0f),
        strokeStartLocal: Vec3? = null,
        recordUndo: Boolean = false
    ) {
        val sel = resolveActiveRigTarget() ?: return
        val mesh = sel.mesh ?: return
        val skel = sel.skeleton ?: return
        val cfg = _uiState.value.weightPaintConfig
        val boneId = cfg.activeBoneId ?: _uiState.value.selectedBoneId ?: skel.bones.firstOrNull()?.id ?: return
        val res = com.example.engine.animation.GuidedRigAndWeightPaintEngine.paintBoneWeight(
            mesh = mesh,
            skeleton = skel,
            boneName = boneId,
            brush = cfg.brush,
            centerLocal = centerLocal,
            radius = cfg.radius,
            strength = cfg.strength,
            targetWeight = cfg.targetWeight,
            autoNormalize = cfg.autoNormalize,
            mirror = cfg.symmetry,
            dragDir = dragDir,
            strokeStartLocal = strokeStartLocal
        )
        if (res.affectedVertices > 0 || res.mirroredVertices > 0) {
            mutateScene(recordUndo = recordUndo) { doc ->
                doc.copy(
                    nodes = doc.nodes.map { n ->
                        if (n.id == sel.id) {
                            n.copy(
                                mesh = res.mesh,
                                weightHeatmapEnabled = true,
                                weightHeatmapBoneId = boneId
                            )
                        } else n
                    }
                )
            }
        }
    }

    private fun resolveActiveRigTarget(): SceneNode? {
        val sel = selectedNode()
        if (sel?.skeleton?.bones?.isNotEmpty() == true) return sel
        return _uiState.value.scene.nodes.firstOrNull { it.skeleton?.bones?.isNotEmpty() == true }
    }

    // --- Phase D2: Direct 3D Texture Paint, Proportional/Mesh Edit, Auto-UV, Map Baker & Collection Outliner ---

    private var lastPaintStrokeUv: Pair<Float, Float>? = null
    private var paintSaveJob: kotlinx.coroutines.Job? = null

    fun toggleTexturePaint(enabled: Boolean) {
        val sel = selectedNode()
        if (enabled && sel?.mesh == null) {
            notify("Select a 3D mesh first to enable 3D Texture Paint")
            return
        }
        _uiState.update { st ->
            st.copy(
                texturePaintConfig = st.texturePaintConfig.copy(enabled = enabled),
                weightPaintConfig = if (enabled) st.weightPaintConfig.copy(enabled = false) else st.weightPaintConfig
            )
        }
        if (enabled && sel != null) {
            val (_, autoUvMesh) = TexturePaintEngine.ensureCanvasForNode(sel, _uiState.value.texturePaintConfig.resolution)
            if (autoUvMesh != null) {
                mutateScene(recordUndo = true) { doc ->
                    doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) n.copy(mesh = autoUvMesh) else n })
                }
                notify("3D Texture Paint ON (Auto-UV generated)")
            } else {
                notify("3D Texture Paint ON — drag on mesh to paint")
            }
        } else {
            lastPaintStrokeUv = null
            notify("3D Texture Paint OFF")
        }
    }

    fun updateTexturePaintConfig(transform: (TexturePaintConfig) -> TexturePaintConfig) {
        _uiState.update { st ->
            st.copy(texturePaintConfig = transform(st.texturePaintConfig))
        }
    }

    fun paintTextureStrokeOnSelected(
        localPos: Vec3,
        triIndex: Int,
        u: Float,
        v: Float,
        isStrokeStart: Boolean
    ) {
        val sel = selectedNode() ?: return
        if (sel.mesh == null) return
        var cfg = _uiState.value.texturePaintConfig
        if (!cfg.enabled) return

        if (isStrokeStart) {
            lastPaintStrokeUv = null
            if (cfg.brush == TexturePaintBrush.CLONE && !cfg.hasCloneAnchor) {
                cfg = cfg.copy(cloneAnchorU = u.coerceIn(0f, 1f), cloneAnchorV = v.coerceIn(0f, 1f), hasCloneAnchor = true)
                _uiState.update { it.copy(texturePaintConfig = cfg) }
                notify("Clone source anchor set — drag on mesh to stamp")
                return
            }
        }

        val outcome = TexturePaintEngine.paintAtSurfaceHit(
            node = sel,
            localPos = localPos,
            hitTriIndex = triIndex,
            hitU = u,
            hitV = v,
            config = cfg,
            prevUv = lastPaintStrokeUv,
            pushUndo = isStrokeStart
        ) ?: return
        lastPaintStrokeUv = outcome.hitUv

        if (outcome.usedAutoUv && outcome.updatedMesh != null) {
            mutateScene(recordUndo = false) { doc ->
                doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) n.copy(mesh = outcome.updatedMesh) else n })
            }
        }

        // Debounced app-private PNG persistence in filesDir (zero storage permission needed)
        val nodeId = sel.id
        paintSaveJob?.cancel()
        paintSaveJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(240L)
            val savedPath = TexturePaintEngine.saveCanvasToPrivatePng(getApplication(), nodeId)
            if (savedPath != null) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    mutateScene(recordUndo = false) { doc ->
                        doc.copy(
                            nodes = doc.nodes.map { n ->
                                if (n.id == nodeId) {
                                    n.copy(
                                        paintedTexturePath = savedPath,
                                        material = n.material.copy(texturePath = savedPath)
                                    )
                                } else n
                            }
                        )
                    }
                }
            }
        }
    }

    fun undoTexturePaintStrokeOnSelected() {
        val sel = selectedNode() ?: return
        val ok = TexturePaintEngine.undoLastStroke(sel.id)
        if (ok) {
            viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                TexturePaintEngine.saveCanvasToPrivatePng(getApplication(), sel.id)
            }
            notify("Undid last 3D paint stroke")
        } else {
            notify("No paint stroke to undo")
        }
    }

    fun clearTexturePaintMaskOnSelected() {
        val sel = selectedNode() ?: return
        if (TexturePaintEngine.clearMask(sel.id)) {
            notify("Cleared 3D paint mask")
        } else {
            notify("No active paint mask on selected object")
        }
    }

    fun autoUvPackSelected(resolution: Int = 1024, paddingPx: Int = 8, preRotateDeg: Int = 90) {
        val sel = selectedNode()
        val mesh = sel?.mesh
        if (sel == null || mesh == null) {
            notify("Select a 3D mesh to run Auto-UV Pack")
            return
        }
        val res = NativeUvBakerBridge.autoUvUnwrapAndPack(
            mesh = mesh,
            resolution = resolution,
            paddingPx = paddingPx,
            preRotateDeg = preRotateDeg
        )
        val stats = UvPackStats(
            resolution = resolution,
            paddingPx = paddingPx,
            preRotateDeg = preRotateDeg,
            coveragePercent = res.coveragePercent,
            chartCount = res.chartCount,
            elapsedMs = res.elapsedMs
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) n.copy(mesh = res.mesh, uvPackStats = stats) else n
                }
            )
        }
        _uiState.update { it.copy(lastUvPackStats = stats) }
        notify(
            "Auto-UV Packed: ${res.chartCount} charts · ${String.format(java.util.Locale.US, "%.1f%%", res.coveragePercent)} coverage (${res.elapsedMs}ms)"
        )
    }

    fun updateProportionalEditConfig(transform: (ProportionalEditConfig) -> ProportionalEditConfig) {
        mutateScene(recordUndo = false) { doc ->
            doc.copy(proportionalEdit = transform(doc.proportionalEdit))
        }
        val next = _uiState.value.scene.proportionalEdit
        if (next.enabled && _uiState.value.editorMode != EditorMode.EDIT && selectedNode()?.mesh != null) {
            _uiState.update { it.copy(editorMode = EditorMode.EDIT) }
        }
    }

    fun setPrecisionTransformOrientation(orientation: TransformOrientation) {
        _uiState.update { it.copy(precisionTransformOrientation = orientation) }
    }

    fun setPrecisionRotateAxis(axis: TransformAxis) {
        _uiState.update { it.copy(precisionRotateAxis = axis) }
    }

    fun applyPrecisionTransformOnSelected(
        moveDelta: Vec3,
        rotateAxis: TransformAxis,
        rotateAngleDeg: Float,
        orientation: TransformOrientation
    ) {
        val sel = selectedNode() ?: return
        if (isNodeLocked(sel.id)) {
            notify("Layer is locked on timeline")
            return
        }
        val cam = _uiState.value.scene.viewportCamera
        val updatedTransform = ProportionalAndMeshEditEngine.applyPrecisionTransform(
            node = sel,
            moveDelta = moveDelta,
            rotateAxis = rotateAxis,
            rotateAngleDeg = rotateAngleDeg,
            orientation = orientation,
            cameraYawDeg = cam.yawDeg,
            cameraPitchDeg = cam.pitchDeg
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) n.copy(transform = updatedTransform) else n })
        }
        notify("Applied precision transform (${orientation.label})")
    }

    fun applyMeshEditOpOnSelected(op: MeshEditOpKind, amount: Float = 0.14f) {
        val sel = selectedNode()
        val mesh = sel?.mesh
        if (sel == null || mesh == null) {
            notify("Select a 3D mesh to apply ${op.label}")
            return
        }
        if (isNodeLocked(sel.id)) {
            notify("Layer is locked on timeline")
            return
        }
        val faceIdx = _uiState.value.selectedElementIndex
        val prop = _uiState.value.scene.proportionalEdit
        val updated = ProportionalAndMeshEditEngine.applyMeshEditOp(
            mesh = mesh,
            op = op,
            amount = amount,
            selectedFaceIndex = faceIdx,
            proportionalRadius = if (prop.enabled) prop.radius else 0f,
            falloff = prop.falloff,
            connectedOnly = prop.connectedOnly,
            mirrorX = prop.mirrorX
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { n -> if (n.id == sel.id) n.copy(mesh = updated) else n })
        }
        notify("${op.label} applied (${updated.vertexCount}v / ${updated.triangleCount}f)")
    }

    fun bakeHighToLowOnSelected(
        highNodeId: String,
        lowNodeId: String,
        resolution: Int = 512,
        bakeNormal: Boolean = true,
        bakeAo: Boolean = true,
        bakeAlbedo: Boolean = true
    ) {
        val docNow = _uiState.value.scene
        val highNode = docNow.nodes.firstOrNull { it.id == highNodeId }
        val lowNode = docNow.nodes.firstOrNull { it.id == lowNodeId }
        val highMesh = highNode?.mesh
        val lowMesh = lowNode?.mesh
        if (highNode == null || lowNode == null || highMesh == null || lowMesh == null) {
            notify("Select valid High-Poly and Low-Poly meshes to bake")
            return
        }
        _uiState.update { it.copy(bakeInProgress = true, lastBakeSummary = null) }
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val safeLowMesh = if (NativeUvBakerBridge.hasValidUvs(lowMesh)) {
                lowMesh
            } else {
                NativeUvBakerBridge.autoUvUnwrapAndPack(lowMesh, resolution = resolution, paddingPx = 6).mesh
            }
            val bake = NativeUvBakerBridge.bakeHighToLow(
                highMesh = highMesh,
                lowMesh = safeLowMesh,
                highBaseColorArgb = highNode.material.baseColor.toInt() or (0xFF shl 24),
                resolution = resolution,
                bakeNormal = bakeNormal,
                bakeAo = bakeAo,
                bakeAlbedo = bakeAlbedo
            )
            val app = getApplication<Application>()
            val normalPx = bake.normalPixels
            val aoPx = bake.aoPixels
            val albedoPx = bake.albedoPixels
            val normalPath = if (bakeNormal && normalPx != null && normalPx.isNotEmpty()) {
                TexturePaintEngine.savePixelsToPrivatePng(app, "baked_maps", "${lowNode.id}_normal_${resolution}", normalPx, bake.resolution)
            } else null
            val aoPath = if (bakeAo && aoPx != null && aoPx.isNotEmpty()) {
                TexturePaintEngine.savePixelsToPrivatePng(app, "baked_maps", "${lowNode.id}_ao_${resolution}", aoPx, bake.resolution)
            } else null
            val albedoPath = if (bakeAlbedo && albedoPx != null && albedoPx.isNotEmpty()) {
                TexturePaintEngine.savePixelsToPrivatePng(app, "baked_maps", "${lowNode.id}_albedo_${resolution}", albedoPx, bake.resolution)
            } else null

            val summary = "Baked ${bake.resolution}×${bake.resolution} (${bake.elapsedMs.toInt()}ms)"
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                mutateScene(recordUndo = true) { doc ->
                    doc.copy(
                        nodes = doc.nodes.map { n ->
                            if (n.id == lowNode.id) {
                                n.copy(
                                    mesh = safeLowMesh,
                                    bakedNormalMapPath = normalPath ?: n.bakedNormalMapPath,
                                    bakedAoMapPath = aoPath ?: n.bakedAoMapPath,
                                    bakedAlbedoMapPath = albedoPath ?: n.bakedAlbedoMapPath,
                                    material = n.material.copy(
                                        normalMapPath = normalPath ?: n.material.normalMapPath,
                                        texturePath = albedoPath ?: n.material.texturePath
                                    )
                                )
                            } else n
                        }
                    )
                }
                _uiState.update { it.copy(bakeInProgress = false, lastBakeSummary = summary) }
                notify(summary)
            }
        }
    }

    fun toggleNodeRenderEnabled(nodeId: String) {
        mutateScene(recordUndo = false) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == nodeId) n.copy(renderEnabled = !n.renderEnabled) else n
                }
            )
        }
    }

    fun toggleCollectionRenderEnabled(collectionName: String) {
        mutateScene(recordUndo = false) { doc ->
            val next = doc.renderDisabledLayers.toMutableSet()
            if (!next.add(collectionName)) next.remove(collectionName)
            doc.copy(renderDisabledLayers = next)
        }
    }

    fun moveNodeToCollection(nodeId: String, collectionName: String) {
        val clean = collectionName.trim().ifBlank { "Default" }
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == nodeId) n.copy(layerName = clean) else n
                }
            )
        }
        _uiState.update { st ->
            if (clean in st.customCollections) st else st.copy(customCollections = st.customCollections + clean)
        }
        notify("Moved object to collection '$clean'")
    }

    fun createNamedCollection(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        _uiState.update { st ->
            if (clean in st.customCollections) st else st.copy(customCollections = st.customCollections + clean)
        }
        notify("Collection '$clean' created")
    }

    // --- Phase E: Pro Character Modeling, Modifiers & 4-Icon Selection Mode Rail ---

    fun setViewportSelectionMode(mode: ViewportSelectionMode) {
        _uiState.update { st ->
            when (mode) {
                ViewportSelectionMode.OBJECT -> st.copy(editorMode = EditorMode.OBJECT)
                ViewportSelectionMode.FACE -> st.copy(editorMode = EditorMode.EDIT, editSubMode = EditSubMode.FACE, selectedElementIndex = 0)
                ViewportSelectionMode.EDGE -> st.copy(editorMode = EditorMode.EDIT, editSubMode = EditSubMode.EDGE, selectedElementIndex = 0)
                ViewportSelectionMode.VERTEX -> st.copy(editorMode = EditorMode.EDIT, editSubMode = EditSubMode.VERTEX, selectedElementIndex = 0)
            }
        }
    }

    fun applySubdivideSmoothOnSelected(levels: Int = 1) {
        val sel = selectedNode() ?: return notify("Select a mesh first")
        val mesh = sel.mesh ?: return notify("Selected object has no mesh")
        val nextMesh = com.example.engine.model.NativeModelingBridge.subdivideSmooth(mesh, levels)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(mesh = nextMesh) else it })
        }
        notify("Subdivided ${sel.name} (L${levels.coerceIn(1, 3)} · ${nextMesh.triangleCount} tris)")
    }

    fun applySolidifyOnSelected(thickness: Float = 0.025f, offset: Float = 0f) {
        val sel = selectedNode() ?: return notify("Select a mesh first")
        val mesh = sel.mesh ?: return notify("Selected object has no mesh")
        val nextMesh = com.example.engine.model.NativeModelingBridge.solidify(mesh, thickness, offset)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(mesh = nextMesh) else it })
        }
        notify("Solidified ${sel.name} (${"%.3f".format(thickness)}m · ${nextMesh.triangleCount} tris)")
    }

    fun applyMirrorWeldOnSelected(axis: String = "X", mergeThreshold: Float = 0.002f) {
        val sel = selectedNode() ?: return notify("Select a mesh first")
        val mesh = sel.mesh ?: return notify("Selected object has no mesh")
        val nextMesh = com.example.engine.model.NativeModelingBridge.mirrorWeld(mesh, axis, mergeThreshold)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(mesh = nextMesh) else it })
        }
        notify("Mirror-Welded ${sel.name} across $axis (${nextMesh.triangleCount} tris)")
    }

    fun generateSkinFromBonesNode(
        pointsCsv: String,
        smoothness: Float = 0.12f,
        resolution: Int = 36,
        useSelectedSkeleton: Boolean = false
    ) {
        val sel = selectedNode()
        val pts = if (useSelectedSkeleton && sel?.skeleton != null) {
            com.example.engine.model.NativeModelingBridge.extractSkeletonBonePoints(sel.skeleton)
        } else {
            com.example.engine.model.NativeModelingBridge.parsePointsCsv(pointsCsv)
        }
        val mesh = com.example.engine.model.NativeModelingBridge.skinFromBones(pts, smoothness, resolution)
        val newId = "skin_${java.util.UUID.randomUUID().toString().take(8)}"
        val node = SceneNode(
            id = newId,
            name = if (useSelectedSkeleton && sel != null) "${sel.name}_Skin" else "OrganicCharacter",
            nodeType = NodeType.MESH,
            mesh = mesh,
            material = MaterialData(baseColor = 0xFFE6C2A8L, roughness = 0.55f),
            layerName = "Character"
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes + node)
        }
        selectNode(newId)
        notify("Generated organic mesh (${mesh.triangleCount} tris)")
    }

    fun applyShrinkwrapOnSelected(targetNodeId: String, offset: Float = 0.008f) {
        val sel = selectedNode() ?: return notify("Select a clothing/armor mesh first")
        val tgt = _uiState.value.scene.nodes.firstOrNull { it.id == targetNodeId } ?: return notify("Target mesh not found")
        if (sel.mesh == null || tgt.mesh == null) return notify("Both objects need valid meshes")
        val snapped = com.example.engine.model.NativeModelingBridge.shrinkwrapNodeToTarget(sel, tgt, offset)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(mesh = snapped) else it })
        }
        notify("Shrinkwrapped ${sel.name} onto ${tgt.name}")
    }

    fun addCurveTubeNode(
        name: String,
        pointsCsv: String,
        segments: Int = 18,
        radialSides: Int = 10,
        taper: Boolean = true,
        profile: com.example.engine.model.CurveTubeProfile = com.example.engine.model.CurveTubeProfile.ROUND
    ) {
        val pts = com.example.engine.model.NativeModelingBridge.parsePointsCsv(pointsCsv, defaultRadius = 0.06f)
        val mesh = com.example.engine.model.NativeModelingBridge.buildCurveTube(pts, segments, radialSides, taper, profile)
        val newId = "curve_${java.util.UUID.randomUUID().toString().take(8)}"
        val node = SceneNode(
            id = newId,
            name = name.ifBlank { "CurveTube" },
            nodeType = NodeType.MESH,
            mesh = mesh,
            material = MaterialData(baseColor = 0xFF3B2F2FL, roughness = 0.48f),
            layerName = "Character"
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes + node)
        }
        selectNode(newId)
        notify("Created ${node.name} (${mesh.triangleCount} tris)")
    }

    fun applyBooleanRemeshOnSelected(
        cutterNodeId: String?,
        mode: com.example.engine.model.BooleanRemeshMode,
        smoothK: Float = 0.05f,
        resolution: Int = 36
    ) {
        val sel = selectedNode() ?: return notify("Select a target mesh first")
        if (sel.mesh == null) return notify("Selected object has no mesh")
        val cutter = cutterNodeId?.let { cid -> _uiState.value.scene.nodes.firstOrNull { it.id == cid } }
        if (mode != com.example.engine.model.BooleanRemeshMode.REMESH && cutter?.mesh == null) {
            return notify("Select a cutter mesh for SDF ${mode.label}")
        }
        val nextMesh = com.example.engine.model.NativeModelingBridge.booleanRemeshNodes(sel, cutter, mode, smoothK, resolution)
        mutateScene(recordUndo = true) { doc ->
            doc.copy(nodes = doc.nodes.map { if (it.id == sel.id) it.copy(mesh = nextMesh) else it })
        }
        notify("SDF ${mode.label} complete (${nextMesh.triangleCount} tris)")
    }

    fun applyDeformAndCleanOnSelected(
        deformType: com.example.engine.model.ModelingDeformType = com.example.engine.model.ModelingDeformType.NONE,
        amount: Float = 0f,
        axis: String = "Y",
        smoothingAngleDeg: Float = 60f,
        op: com.example.engine.model.ModelingSubOp = com.example.engine.model.ModelingSubOp.NONE
    ) {
        val sel = selectedNode() ?: return notify("Select a mesh first")
        val mesh = sel.mesh ?: return notify("Selected object has no mesh")
        val nextMesh = com.example.engine.model.NativeModelingBridge.deformAndClean(
            mesh = mesh,
            deformType = deformType,
            amount = amount,
            axis = axis,
            smoothingAngleDeg = smoothingAngleDeg,
            op = op
        )
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == sel.id) {
                        n.copy(
                            mesh = nextMesh,
                            material = n.material.copy(smoothnessAngle = smoothingAngleDeg.coerceIn(0f, 180f))
                        )
                    } else n
                }
            )
        }
        val desc = when {
            op != com.example.engine.model.ModelingSubOp.NONE -> op.label
            deformType != com.example.engine.model.ModelingDeformType.NONE -> "${deformType.label} ($axis)"
            else -> "Smooth ${smoothingAngleDeg.toInt()}°"
        }
        notify("$desc applied (${nextMesh.triangleCount} tris)")
    }

    // --- Stage 1-3: UV Paint Kit Bridge, 1-Tap Color-to-PBR, Emissive Mask & Orthographic Turnaround Planes ---

    fun exportUvPaintKitForSelected(
        resolution: Int = 1024,
        onReady: (List<File>) -> Unit
    ) {
        val targetId = resolveMaterialTargetNodeId() ?: run {
            notify("Select a 3D mesh to export its UV Paint Kit")
            return
        }
        val targetNode = _uiState.value.scene.nodes.firstOrNull { it.id == targetId } ?: return
        val mesh = targetNode.mesh ?: run {
            notify("Selected object has no mesh geometry")
            return
        }
        val clampedRes = resolution.coerceIn(256, 2048)
        viewModelScope.launch(Dispatchers.Default) {
            val ctx = getApplication<Application>()
            val result = com.example.engine.gl.NativePbrUvKitBridge.exportUvPaintKitFiles(
                context = ctx,
                mesh = mesh,
                material = targetNode.material,
                nodeName = targetNode.name,
                resolution = clampedRes,
                gutterPx = 4
            )
            withContext(Dispatchers.Main) {
                if (result != null) {
                    notify("UV Paint Kit ready (${clampedRes}px, 2 PNGs)")
                    onReady(listOf(result.targetColorFile, result.edgeGuideFile))
                } else {
                    notify("Unable to export UV Paint Kit for ${targetNode.name}")
                }
            }
        }
    }

    fun importPaintedUvSheetForSelected(uri: Uri) {
        val targetId = resolveMaterialTargetNodeId() ?: run {
            notify("Select a 3D mesh to apply the painted UV sheet")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val texDir = File(ctx.filesDir, "textures").apply { mkdirs() }
            val outFile = File(texDir, "uv_painted_${System.currentTimeMillis()}.png")
            val ok = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { input.copyTo(it) }
                }
                outFile.exists() && outFile.length() > 0L
            }.getOrDefault(false)
            if (ok) {
                mutateScene(recordUndo = true) { doc ->
                    doc.copy(
                        nodes = doc.nodes.map { n ->
                            if (n.id == targetId) {
                                n.copy(
                                    material = n.material.copy(
                                        texturePath = outFile.absolutePath,
                                        skinPreset = null
                                    )
                                )
                            } else n
                        }
                    )
                }
                notify("Applied painted UV sheet to Albedo slot")
            } else {
                notify("Unable to import painted UV sheet")
            }
        }
    }

    fun generatePbrMapsFromAlbedoForSelected(
        bumpStrength: Float = 1.2f,
        roughnessBias: Float = 0.5f
    ) {
        val targetId = resolveMaterialTargetNodeId() ?: run {
            notify("Select a 3D mesh to auto-generate PBR maps")
            return
        }
        val targetNode = _uiState.value.scene.nodes.firstOrNull { it.id == targetId } ?: return
        val mat = targetNode.material
        viewModelScope.launch(Dispatchers.Default) {
            val ctx = getApplication<Application>()
            val result = com.example.engine.gl.NativePbrUvKitBridge.generatePbrMapsForMaterial(
                context = ctx,
                material = mat,
                fileStem = targetNode.name,
                bumpStrength = bumpStrength,
                roughnessBias = roughnessBias
            )
            withContext(Dispatchers.Main) {
                if (result != null) {
                    mutateScene(recordUndo = true) { doc ->
                        doc.copy(
                            nodes = doc.nodes.map { n ->
                                if (n.id == targetId) {
                                    n.copy(
                                        material = n.material.copy(
                                            heightMapPath = result.heightMapPath,
                                            normalMapPath = result.normalMapPath,
                                            roughnessMapPath = result.roughnessMapPath,
                                            normalStrength = bumpStrength.coerceIn(0.1f, 3.0f),
                                            roughness = roughnessBias.coerceIn(0.05f, 1.0f)
                                        )
                                    )
                                } else n
                            }
                        )
                    }
                    notify("Auto-PBR ready (${result.width}x${result.height} in ${result.elapsedMs.toInt()}ms)")
                } else {
                    notify("Unable to generate PBR maps from albedo")
                }
            }
        }
    }

    fun importEmissiveMaskForSelected(uri: Uri) {
        val targetId = resolveMaterialTargetNodeId() ?: run {
            notify("Select a 3D mesh to assign a glow mask")
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val texDir = File(ctx.filesDir, "textures").apply { mkdirs() }
            val outFile = File(texDir, "emissive_mask_${System.currentTimeMillis()}.png")
            val ok = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { input.copyTo(it) }
                }
                outFile.exists() && outFile.length() > 0L
            }.getOrDefault(false)
            if (ok) {
                mutateScene(recordUndo = true) { doc ->
                    doc.copy(
                        nodes = doc.nodes.map { n ->
                            if (n.id == targetId) {
                                n.copy(
                                    material = n.material.copy(
                                        emissiveMaskPath = outFile.absolutePath,
                                        emissiveIntensity = n.material.emissiveIntensity.coerceAtLeast(1.25f)
                                    )
                                )
                            } else n
                        }
                    )
                }
                notify("Applied Emissive Glow Mask")
            } else {
                notify("Unable to import emissive mask")
            }
        }
    }

    fun clearEmissiveMaskForSelected() {
        val targetId = resolveMaterialTargetNodeId() ?: return
        mutateScene(recordUndo = true) { doc ->
            doc.copy(
                nodes = doc.nodes.map { n ->
                    if (n.id == targetId) {
                        n.copy(material = n.material.copy(emissiveMaskPath = null))
                    } else n
                }
            )
        }
        notify("Cleared Emissive Glow Mask")
    }

    fun loadTurnaroundPlaneFromUri(
        slot: com.example.engine.model.TurnaroundPlaneSlot,
        uri: Uri
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val refDir = File(ctx.filesDir, "turnaround_planes").apply { mkdirs() }
            val outFile = File(refDir, "turnaround_${slot.name.lowercase()}_${System.currentTimeMillis()}.png")
            val ok = runCatching {
                ctx.contentResolver.openInputStream(uri)?.use { input ->
                    outFile.outputStream().use { input.copyTo(it) }
                }
                outFile.exists() && outFile.length() > 0L
            }.getOrDefault(false)
            if (ok) {
                mutateScene(recordUndo = true) { doc ->
                    val existing = doc.turnaroundPlanes.firstOrNull { it.slot == slot }
                    val updated = existing?.copy(imagePath = outFile.absolutePath, visible = true)
                        ?: com.example.engine.model.TurnaroundPlaneConfig(
                            slot = slot,
                            imagePath = outFile.absolutePath,
                            opacity = 0.55f,
                            scale = 2.4f,
                            visible = true
                        )
                    doc.copy(
                        turnaroundPlanes = doc.turnaroundPlanes.filterNot { it.slot == slot } + updated
                    )
                }
                notify("Loaded ${slot.label} turnaround reference plane")
            } else {
                notify("Unable to load ${slot.label} turnaround sheet")
            }
        }
    }

    fun updateTurnaroundPlane(
        slot: com.example.engine.model.TurnaroundPlaneSlot,
        transform: (com.example.engine.model.TurnaroundPlaneConfig) -> com.example.engine.model.TurnaroundPlaneConfig
    ) {
        mutateScene(recordUndo = false) { doc ->
            val current = doc.turnaroundPlanes.firstOrNull { it.slot == slot } ?: return@mutateScene doc
            val next = transform(current)
            doc.copy(
                turnaroundPlanes = doc.turnaroundPlanes.map { if (it.slot == slot) next else it }
            )
        }
    }

    fun clearTurnaroundPlane(slot: com.example.engine.model.TurnaroundPlaneSlot) {
        mutateScene(recordUndo = true) { doc ->
            doc.copy(turnaroundPlanes = doc.turnaroundPlanes.filterNot { it.slot == slot })
        }
        notify("Removed ${slot.label} turnaround reference plane")
    }

    // --- Helpers ---

    private fun selectedNode(): SceneNode? =
        _uiState.value.scene.nodes.firstOrNull { it.id == _uiState.value.selectedNodeId }

    private fun upsertKeyframeInTimeline(
        tl: com.example.engine.model.TimelineState,
        nodeId: String,
        boneId: String?,
        frame: Int,
        prop: KeyframeProperty,
        value: Vec3
    ): com.example.engine.model.TimelineState {
        val existing = tl.keyframes.firstOrNull {
            it.targetNodeId == nodeId && it.targetBoneId == boneId && it.frame == frame && it.property == prop
        }
        val filtered = tl.keyframes.filterNot {
            it.targetNodeId == nodeId && it.targetBoneId == boneId && it.frame == frame && it.property == prop
        }
        val nextKf = existing?.copy(vec3Value = value) ?: Keyframe(
            targetNodeId = nodeId,
            targetBoneId = boneId,
            frame = frame,
            property = prop,
            vec3Value = value
        )
        return tl.copy(keyframes = filtered + nextKf)
    }

    fun showToastMessage(msg: String) = notify(msg)

    private fun notify(msg: String) {
        _uiState.update { it.copy(toastMessage = msg) }
    }
}
