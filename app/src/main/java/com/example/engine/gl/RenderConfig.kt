package com.example.engine.gl

import com.example.engine.model.CameraPipCorner
import com.example.engine.model.EditSubMode
import com.example.engine.model.EditorMode
import com.example.engine.model.IkLimb
import com.example.engine.model.ProportionalEditConfig
import com.example.engine.model.SceneDocument
import com.example.engine.model.ShadingMode
import com.example.engine.model.TransformAxis
import com.example.engine.model.TransformTool

/**
 * Pure Kotlin viewport & offscreen render configuration shared across the Google Filament 1.82.0
 * engine, editor overlays, Camera PiP, and headless offscreen exporters.
 */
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
    val sculptBrushRadius: Float = 0.25f,
    val sculptSubtract: Boolean = false,
    val cameraPipEnabled: Boolean = false,
    val cameraPipCorner: CameraPipCorner = CameraPipCorner.TOP_RIGHT,
    val proportionalEdit: ProportionalEditConfig = ProportionalEditConfig(),
    val onFpsSample: ((Int) -> Unit)? = null,
    val onGizmoLabelsUpdated: ((GizmoScreenLabels) -> Unit)? = null,
    val liveFrameProvider: (() -> Float)? = null
)
