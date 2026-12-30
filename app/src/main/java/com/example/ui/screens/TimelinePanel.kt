package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FaceRetouchingNatural
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.PanelStyle
import com.example.engine.io.VideoExporter
import com.example.engine.model.AnimationClipTrack
import com.example.engine.model.EasingCurve
import com.example.engine.model.InterpolationType
import com.example.engine.model.Keyframe
import com.example.engine.model.KeyframeEasingPreset
import com.example.engine.model.OnionSkinConfig
import com.example.engine.model.SceneDocument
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
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt

/**
 * Pre-cached zero-`String.format` timecode & ruler label lookup tables for 60 FPS playback,
 * scrubbing, and virtualized ruler Canvas drawing across 0..18,000 frames (up to 5 minutes).
 */
internal object TimelineTimecodeCache {
    private const val MAX_CACHED_SECONDS = 360
    private val mmssPadded: Array<String> = Array(MAX_CACHED_SECONDS + 1) { sec ->
        val m = sec / 60
        val s = sec % 60
        buildString(5) {
            append(('0'.code + (m / 10)).toChar())
            append(('0'.code + (m % 10)).toChar())
            append(':')
            append(('0'.code + (s / 10)).toChar())
            append(('0'.code + (s % 10)).toChar())
        }
    }
    private val mColonSs: Array<String> = Array(MAX_CACHED_SECONDS + 1) { sec ->
        val m = sec / 60
        val s = sec % 60
        buildString(5) {
            append(m)
            append(':')
            append(('0'.code + (s / 10)).toChar())
            append(('0'.code + (s % 10)).toChar())
        }
    }
    private val shortSeconds: Array<String> = Array(MAX_CACHED_SECONDS + 1) { sec -> "${sec}s" }

    fun formatMmSs(totalSeconds: Int): String {
        val clamped = totalSeconds.coerceAtLeast(0)
        if (clamped <= MAX_CACHED_SECONDS) return mmssPadded[clamped]
        val m = clamped / 60
        val s = clamped % 60
        return buildString(6) {
            if (m < 10) append('0')
            append(m)
            append(':')
            append(('0'.code + (s / 10)).toChar())
            append(('0'.code + (s % 10)).toChar())
        }
    }

    fun formatRulerSecond(sec: Int, minuteStyle: Boolean): String {
        val clamped = sec.coerceAtLeast(0)
        if (minuteStyle) {
            if (clamped <= MAX_CACHED_SECONDS) return mColonSs[clamped]
            val m = clamped / 60
            val s = clamped % 60
            return buildString(6) {
                append(m)
                append(':')
                append(('0'.code + (s / 10)).toChar())
                append(('0'.code + (s % 10)).toChar())
            }
        }
        return if (clamped <= MAX_CACHED_SECONDS) shortSeconds[clamped] else "${clamped}s"
    }

    fun formatCompactClock(frame: Float, fps: Int, ultraCompact: Boolean): String {
        val safeFps = fps.coerceAtLeast(1)
        val totalSec = (frame / safeFps).toInt().coerceAtLeast(0)
        val clock = formatMmSs(totalSec)
        if (ultraCompact) return clock
        val fInt = frame.roundToInt().coerceAtLeast(0)
        return buildString(14) {
            append(clock)
            append(" • F")
            if (fInt < 100) append('0')
            if (fInt < 10) append('0')
            append(fInt)
        }
    }

    fun formatFullTimecode(frame: Float, fps: Int, totalFrames: Int): String {
        val safeFps = fps.coerceAtLeast(1)
        val totalTenths = ((frame / safeFps).coerceAtLeast(0f) * 10f).roundToInt()
        val mins = totalTenths / 600
        val wholeSec = (totalTenths / 10) % 60
        val fracDigit = totalTenths % 10
        val fInt = frame.roundToInt().coerceAtLeast(0)
        return buildString(22) {
            if (mins < 10) append('0')
            append(mins)
            append(':')
            append(('0'.code + (wholeSec / 10)).toChar())
            append(('0'.code + (wholeSec % 10)).toChar())
            append('.')
            append(('0'.code + fracDigit).toChar())
            append(" • F")
            if (fInt < 100) append('0')
            if (fInt < 10) append('0')
            append(fInt)
            append('/')
            append(totalFrames)
        }
    }
}

@Composable
fun BottomTimelinePanel(
    scene: SceneDocument,
    selectedNodeId: String?,
    selectedKeyframeId: String?,
    hasCopiedKeyframe: Boolean,
    onTogglePlay: () -> Unit,
    onScrubFrame: (Float) -> Unit,
    onStepFrame: (Int) -> Unit,
    onToggleLoop: () -> Unit,
    onToggleAutoKey: () -> Unit,
    onInsertKeyframe: () -> Unit,
    onSelectKeyframe: (String?) -> Unit,
    onDuplicateKeyframe: () -> Unit,
    onCopyKeyframe: () -> Unit,
    onPasteKeyframe: () -> Unit,
    onDeleteKeyframe: () -> Unit,
    onMoveSelectedKeyframe: (Int) -> Unit,
    onUpdateKeyframeInterpolation: (InterpolationType) -> Unit,
    onSetKeyframeEasing: (EasingCurve) -> Unit = {},
    onSetKeyframeBezier: (KeyframeEasingPreset, Float, Float, Float, Float) -> Unit = { _, _, _, _, _ -> },
    onUpdateOnionSkin: (OnionSkinConfig) -> Unit = {},
    onOpenPoseLibrary: () -> Unit,
    onOpenControl: () -> Unit = {},
    onOpenAnimations: () -> Unit = {},
    onToggleTrackVisibility: (String) -> Unit,
    onToggleTrackLock: (String) -> Unit,
    onSelectNode: (String) -> Unit,
    onUpdateClip: (AnimationClipTrack) -> Unit,
    onDeleteClip: (String) -> Unit,
    onZoomTimeline: (Float) -> Unit,
    onSetTimelineDurationSeconds: (Float) -> Unit = {},
    onRenameSelectedNode: (String) -> Unit = {},
    hidePlayButton: Boolean = false,
    panelStyle: PanelStyle = PanelStyle.SOLID,
    playbackFrameFlow: StateFlow<Float>? = null,
    onScrubPreviewFrame: ((Float) -> Unit)? = null,
    onCommitScrubFrame: (() -> Unit)? = null,
    showCameraCutTrack: Boolean = true,
    onJumpToCameraCut: ((com.example.engine.model.CameraCutMarker) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val tl = scene.timeline
    var isExpanded by remember { mutableStateOf(false) }
    var durationCustomOpen by remember { mutableStateOf(false) }
    var renameDialogOpen by remember { mutableStateOf(false) }
    var renameDraft by remember { mutableStateOf("") }
    var graphEditorOpen by remember { mutableStateOf(false) }
    var onionPanelOpen by remember { mutableStateOf(false) }
    val selectedNodeObj = remember(scene.nodes, selectedNodeId) {
        scene.nodes.firstOrNull { it.id == selectedNodeId }
    }
    val horizontalScrollState = rememberScrollState()
    val verticalScrollState = rememberScrollState()
    var selectedClipId by remember { mutableStateOf<String?>(null) }
    val selectedClip = tl.clips.firstOrNull { it.id == selectedClipId }
    val density = LocalDensity.current
    // Adaptive base scale keeps 5-minute (9,000f / 18,000f) timelines within smooth GPU Canvas bounds
    val baseDpPerFrame = if (tl.totalFrames <= 480) {
        7.5f
    } else {
        (3600f / tl.totalFrames.coerceAtLeast(1)).coerceIn(0.24f, 7.5f)
    }
    val maxDpPerFrame = (12000f / (tl.totalFrames + 12).coerceAtLeast(1)).coerceIn(0.18f, 22f)
    val dpPerFrame = (baseDpPerFrame * tl.zoom).coerceIn(0.18f, maxDpPerFrame)
    val pxPerFrame = with(density) { dpPerFrame.dp.toPx() }
    val trackWidthDp = ((tl.totalFrames + 12) * dpPerFrame).coerceIn(320f, 12000f).dp

    val diamondPath = remember { androidx.compose.ui.graphics.Path() }
    val rulerLabelPx = with(density) { 9.5.sp.toPx() }
    val rulerTextPaint = remember(rulerLabelPx) {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(210, 180, 188, 200)
            textSize = rulerLabelPx
            textAlign = android.graphics.Paint.Align.CENTER
            typeface = android.graphics.Typeface.MONOSPACE
        }
    }
    val audioTrack = scene.audioTrack
    val keyframesByNode = remember(tl.keyframes) {
        tl.keyframes.groupBy { it.targetNodeId }
    }
    val clipsByNode = remember(tl.clips) {
        tl.clips.groupBy { it.targetNodeId }
    }
    val liveScrubCallback = onScrubPreviewFrame ?: onScrubFrame

    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RectangleShape,
        showBorder = false,
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .testTag("bottom_timeline_panel")
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = HairlineBorder, thickness = 1.dp)
            if (showCameraCutTrack && tl.cameraCuts.isNotEmpty()) {
                val activeFrameValue = playbackFrameFlow?.value ?: tl.currentFrame
                com.example.ui.components.VisualCameraCutTrack(
                    cameraCuts = tl.cameraCuts,
                    currentFrame = activeFrameValue,
                    fps = tl.fps,
                    onJumpToCut = { cut ->
                        if (onJumpToCameraCut != null) {
                            onJumpToCameraCut(cut)
                        } else {
                            onScrubFrame(cut.frame.toFloat())
                        }
                    }
                )
            }
            if (!isExpanded) {
            // COLLAPSED STATE: Compact pro mobile scrub bar (~56dp) keeping 75%+ viewport unobstructed
            val nodeKeyFrames = remember(tl.keyframes, selectedNodeId) {
                if (selectedNodeId != null) {
                    tl.keyframes.filter { it.targetNodeId == selectedNodeId }.map { it.frame }.distinct()
                } else {
                    tl.keyframes.map { it.frame }.distinct()
                }
            }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isCompactWidth = maxWidth < 400.dp
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Slim Object Name + Inline Rename + Timecode + Auto-Key Header Strip
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.White.copy(alpha = 0.04f))
                            .padding(horizontal = 10.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (selectedNodeObj != null) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        renameDraft = selectedNodeObj.name
                                        renameDialogOpen = true
                                    }
                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                    .testTag("timeline_inline_rename_button"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = "Rename selected object",
                                    tint = StudioCyan,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = selectedNodeObj.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Text(
                                text = "Scene Timeline",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        TimelineLiveCompactClockBadge(
                            playbackFrameFlow = playbackFrameFlow,
                            fallbackFrame = tl.currentFrame,
                            fps = tl.fps,
                            ultraCompact = isCompactWidth
                        )
                        // Compact Auto-Key indicator toggle
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(onClick = onToggleAutoKey)
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                .testTag("timeline_collapsed_autokey"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FiberManualRecord,
                                contentDescription = "Toggle Auto-Key",
                                tint = if (tl.autoKey) DangerRed else TextMuted,
                                modifier = Modifier.size(11.dp)
                            )
                            Text(
                                text = "Auto",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (tl.autoKey) DangerRed else TextMuted
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (isCompactWidth) 5.dp else 6.dp)
                    ) {
                        if (!hidePlayButton) {
                            Surface(
                                onClick = onTogglePlay,
                                shape = RoundedCornerShape(10.dp),
                                color = if (tl.isPlaying) ElectricIndigo else SurfaceElevated,
                                border = BorderStroke(1.dp, if (tl.isPlaying) ElectricIndigo else HairlineBorder),
                                modifier = Modifier.size(42.dp).testTag("timeline_play_pause_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (tl.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = "Play or pause",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }

                        // Touch-friendly scrub track with dot-spaced second ruler (• • • 1s • • • 2s), waveform, keyframes & crisp white playhead
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(CharcoalCanvas)
                                .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                                .pointerInput(tl.totalFrames) {
                                    detectTapGestures { offset ->
                                        val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        onScrubFrame(frac * tl.totalFrames.toFloat())
                                    }
                                }
                                .pointerInput(tl.totalFrames, liveScrubCallback, onCommitScrubFrame) {
                                    detectDragGestures(
                                        onDragEnd = { onCommitScrubFrame?.invoke() },
                                        onDragCancel = { onCommitScrubFrame?.invoke() }
                                    ) { change, _ ->
                                        change.consume()
                                        val frac = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                        liveScrubCallback(frac * tl.totalFrames.toFloat())
                                    }
                                }
                                .padding(horizontal = 8.dp)
                                .testTag("timeline_collapsed_scrubber"),
                            contentAlignment = Alignment.Center
                        ) {
                            TimelineCollapsedScrubCanvas(
                                playbackFrameFlow = playbackFrameFlow,
                                fallbackFrame = tl.currentFrame,
                                totalFrames = tl.totalFrames,
                                fps = tl.fps,
                                audioTrack = audioTrack,
                                nodeKeyFrames = nodeKeyFrames,
                                diamondPath = diamondPath,
                                rulerTextPaint = rulerTextPaint
                            )
                        }

                    // Quick 100+ Full-Body 3D Animations trigger (right next to Control, 44dp touch target)
                    Surface(
                        onClick = onOpenAnimations,
                        shape = RoundedCornerShape(10.dp),
                        color = StudioCyan.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.78f)),
                        modifier = Modifier.height(44.dp).testTag("timeline_animations_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (isCompactWidth) 6.dp else 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Animation,
                                contentDescription = "Full-Body 3D Animations",
                                tint = StudioCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isCompactWidth) "Anims" else "Animations",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Quick Modular Character Control trigger (44dp touch target)
                    Surface(
                        onClick = onOpenControl,
                        shape = RoundedCornerShape(10.dp),
                        color = ElectricIndigo.copy(alpha = 0.22f),
                        border = BorderStroke(1.dp, ElectricIndigo.copy(alpha = 0.85f)),
                        modifier = Modifier.height(44.dp).testTag("timeline_control_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (isCompactWidth) 6.dp else 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FaceRetouchingNatural,
                                contentDescription = "Character Control",
                                tint = StudioCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Control",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Prominent Blue (+) Add Keyframe button (44dp touch target)
                    Surface(
                        onClick = onInsertKeyframe,
                        shape = RoundedCornerShape(10.dp),
                        color = ElectricIndigo,
                        border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.65f)),
                        modifier = Modifier.height(44.dp).testTag("timeline_add_keyframe_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (isCompactWidth) 10.dp else 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Add,
                                contentDescription = "Add Keyframe",
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            if (!isCompactWidth) {
                                Text(
                                    text = "Key",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Expand Timeline Drawer button (42dp touch target)
                    Surface(
                        onClick = { isExpanded = true },
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceElevated,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.size(42.dp).testTag("timeline_expand_toggle")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "Expand timeline",
                                tint = TextPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    }
                }
            }
        } else {
            // EXPANDED STATE: Full multi-track keyframe editor
            Column(modifier = Modifier.fillMaxWidth()) {
                // 1. Playback & Keyframe Control Strip (horizontally scrollable controls + pinned trailing Collapse button)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(CharcoalCanvas)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState())
                            .testTag("timeline_expanded_controls_scroll_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = { onScrubFrame(0f) },
                            modifier = Modifier.size(38.dp).testTag("timeline_jump_start")
                        ) {
                            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Jump to start", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        if (!hidePlayButton) {
                            Surface(
                                onClick = onTogglePlay,
                                shape = RoundedCornerShape(9.dp),
                                color = ElectricIndigo,
                                modifier = Modifier.size(40.dp).testTag("timeline_play_pause_button")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (tl.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = "Play or pause",
                                        tint = TextPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { onStepFrame(-1) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.ChevronLeft, contentDescription = "Previous frame", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onStepFrame(1) }, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.ChevronRight, contentDescription = "Next frame", tint = TextSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = onToggleLoop,
                            modifier = Modifier.size(36.dp).testTag("timeline_loop_toggle")
                        ) {
                            Icon(
                                Icons.Rounded.Repeat,
                                contentDescription = "Toggle loop",
                                tint = if (tl.isLooping) ElectricIndigo else TextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        // Isolated Tabular Timecode pill
                        TimelineLiveTimecodePill(
                            playbackFrameFlow = playbackFrameFlow,
                            fallbackFrame = tl.currentFrame,
                            fps = tl.fps,
                            totalFrames = tl.totalFrames
                        )

                        // Auto-Key record button
                        IconButton(
                            onClick = onToggleAutoKey,
                            modifier = Modifier.size(36.dp).testTag("timeline_autokey_toggle")
                        ) {
                            Icon(
                                Icons.Rounded.FiberManualRecord,
                                contentDescription = "Toggle auto keyframe",
                                tint = if (tl.autoKey) DangerRed else TextMuted,
                                modifier = Modifier.size(17.dp)
                            )
                        }

                        // 100+ Full-Body 3D Animations quick trigger
                        Surface(
                            onClick = onOpenAnimations,
                            shape = RoundedCornerShape(8.dp),
                            color = StudioCyan.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.72f)),
                            modifier = Modifier.height(34.dp).testTag("timeline_expanded_animations_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Rounded.Animation, contentDescription = "Full-Body Animations", tint = StudioCyan, modifier = Modifier.size(15.dp))
                                Text("Animations", style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        // Modular Action Control quick trigger
                        Surface(
                            onClick = onOpenControl,
                            shape = RoundedCornerShape(8.dp),
                            color = ElectricIndigo.copy(alpha = 0.25f),
                            border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.65f)),
                            modifier = Modifier.height(34.dp).testTag("timeline_expanded_control_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Rounded.FaceRetouchingNatural, contentDescription = "Character Control", tint = StudioCyan, modifier = Modifier.size(15.dp))
                                Text("Control", style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        // Pose Library quick trigger
                        Surface(
                            onClick = onOpenPoseLibrary,
                            shape = RoundedCornerShape(8.dp),
                            color = ElectricIndigo.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, ElectricIndigo.copy(alpha = 0.6f)),
                            modifier = Modifier.height(34.dp).testTag("timeline_pose_library_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(Icons.Rounded.AccessibilityNew, contentDescription = "Pose Library", tint = StudioCyan, modifier = Modifier.size(15.dp))
                                Text("Poses", style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        // Insert Keyframe button
                        Surface(
                            onClick = onInsertKeyframe,
                            shape = RoundedCornerShape(8.dp),
                            color = KeyframeAmber.copy(alpha = 0.18f),
                            border = BorderStroke(1.dp, KeyframeAmber),
                            modifier = Modifier.height(34.dp).testTag("timeline_add_keyframe_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "Add Keyframe", tint = KeyframeAmber, modifier = Modifier.size(15.dp))
                                Text("Key", style = MaterialTheme.typography.labelSmall, color = KeyframeAmber, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                            }
                        }

                        IconButton(onClick = { onZoomTimeline(0.8f) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out timeline", tint = TextSecondary, modifier = Modifier.size(17.dp))
                        }
                        IconButton(onClick = { onZoomTimeline(1.25f) }, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in timeline", tint = TextSecondary, modifier = Modifier.size(17.dp))
                        }
                    }

                    // Pinned trailing Collapse button — always reachable in Portrait & Landscape
                    Surface(
                        onClick = { isExpanded = false },
                        shape = RoundedCornerShape(8.dp),
                        color = SurfaceElevated,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.size(36.dp).testTag("timeline_collapse_toggle")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Collapse timeline", tint = TextPrimary, modifier = Modifier.size(20.dp))
                        }
                    }
                }

            // 5-Minute Studio Duration Strip (10s / 30s / 1m / 3m / 5m + Custom 1s..300s slider)
            val currentDurationSec = (tl.totalFrames.toFloat() / tl.fps.coerceAtLeast(1).toFloat())
                .coerceIn(1f, VideoExporter.MAX_TIMELINE_SECONDS.toFloat())
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.03f))
                    .padding(horizontal = 10.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = "Len ${VideoExporter.formatEtaClock(currentDurationSec.roundToInt())}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = StudioCyan
                    )
                    VideoExporter.DURATION_PRESET_SECONDS.forEach { presetSec ->
                        val active = kotlin.math.abs(currentDurationSec - presetSec.toFloat()) < 0.75f
                        val lbl = VideoExporter.formatDurationPresetLabel(presetSec)
                        Surface(
                            onClick = { onSetTimelineDurationSeconds(presetSec.toFloat()) },
                            shape = RoundedCornerShape(6.dp),
                            color = if (active) ElectricIndigo else SurfaceCard,
                            border = BorderStroke(1.dp, if (active) StudioCyan else HairlineBorder),
                            modifier = Modifier.testTag("timeline_duration_preset_${presetSec}s")
                        ) {
                            Text(
                                text = lbl,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = if (active) TextPrimary else TextSecondary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { durationCustomOpen = !durationCustomOpen },
                        shape = RoundedCornerShape(6.dp),
                        color = if (durationCustomOpen) StudioCyan.copy(alpha = 0.22f) else SurfaceCard,
                        border = BorderStroke(1.dp, if (durationCustomOpen) StudioCyan else HairlineBorder),
                        modifier = Modifier.testTag("timeline_duration_custom_toggle")
                    ) {
                        Text(
                            text = if (durationCustomOpen) "Hide" else "Custom",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (durationCustomOpen) StudioCyan else TextSecondary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                if (durationCustomOpen) {
                    StudioProSlider(
                        label = "Duration",
                        value = currentDurationSec,
                        valueRange = 1f..VideoExporter.MAX_TIMELINE_SECONDS.toFloat(),
                        onValueChange = { onSetTimelineDurationSeconds(it.roundToInt().toFloat()) },
                        accentColor = StudioSliderAccents.LightingRig,
                        valueText = "${VideoExporter.formatEtaClock(currentDurationSec.roundToInt())} (${tl.totalFrames}f)",
                        defaultValue = 30f,
                        labelWidth = 62.dp,
                        modifier = Modifier.testTag("timeline_duration_slider")
                    )
                }
            }

            // Contextual Selected Keyframe Edit Bar + Pro Easing Curves
            if (selectedKeyframeId != null || hasCopiedKeyframe) {
                val selKf = tl.keyframes.firstOrNull { it.id == selectedKeyframeId }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceElevated)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (selKf != null) "Key F${selKf.frame} (${selKf.property.label})" else "Clipboard ready",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = KeyframeAmber,
                            modifier = Modifier.weight(1f)
                        )
                        if (selKf != null) {
                            Surface(
                                onClick = { onMoveSelectedKeyframe(selKf.frame - 5) },
                                shape = RoundedCornerShape(6.dp),
                                color = SurfaceCard
                            ) { Text("-5F", style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) }
                            Surface(
                                onClick = { onMoveSelectedKeyframe(selKf.frame + 5) },
                                shape = RoundedCornerShape(6.dp),
                                color = SurfaceCard
                            ) { Text("+5F", style = MaterialTheme.typography.labelSmall, color = TextPrimary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)) }
                            IconButton(onClick = onDuplicateKeyframe, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.Add, contentDescription = "Duplicate keyframe", tint = StudioCyan, modifier = Modifier.size(15.dp))
                            }
                            IconButton(onClick = onCopyKeyframe, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy keyframe", tint = TextPrimary, modifier = Modifier.size(15.dp))
                            }
                            IconButton(onClick = onDeleteKeyframe, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete keyframe", tint = DangerRed, modifier = Modifier.size(15.dp))
                            }
                        }
                        if (hasCopiedKeyframe) {
                            IconButton(onClick = onPasteKeyframe, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste keyframe at playhead", tint = StudioCyan, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                    if (selKf != null) {
                        val activeEasing = selKf.resolvedEasingCurve()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = { graphEditorOpen = true },
                                shape = RoundedCornerShape(6.dp),
                                color = ElectricIndigo.copy(alpha = 0.25f),
                                border = BorderStroke(1.dp, StudioCyan),
                                modifier = Modifier.testTag("timeline_open_graph_editor_button")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoGraph,
                                        contentDescription = "Open F-Curve Graph Editor",
                                        tint = StudioCyan,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Graph",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioCyan
                                    )
                                }
                            }
                            Surface(
                                onClick = { onionPanelOpen = !onionPanelOpen },
                                shape = RoundedCornerShape(6.dp),
                                color = if (scene.onionSkin.enabled || onionPanelOpen) StudioCyan.copy(alpha = 0.2f) else SurfaceCard,
                                border = BorderStroke(1.dp, if (scene.onionSkin.enabled) StudioCyan else HairlineBorder),
                                modifier = Modifier.testTag("timeline_onion_skin_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Layers,
                                        contentDescription = "Toggle Onion Skinning",
                                        tint = if (scene.onionSkin.enabled) StudioCyan else TextMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Onion",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (scene.onionSkin.enabled) StudioCyan else TextSecondary
                                    )
                                }
                            }
                            Text("Easing:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            EasingCurve.entries.forEach { curve ->
                                val active = activeEasing == curve
                                Surface(
                                    onClick = { onSetKeyframeEasing(curve) },
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (active) ElectricIndigo else SurfaceCard,
                                    border = BorderStroke(1.dp, if (active) StudioCyan else HairlineBorder),
                                    modifier = Modifier.testTag("timeline_easing_${curve.name.lowercase()}")
                                ) {
                                    Text(
                                        curve.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (active) TextPrimary else TextSecondary,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        if (onionPanelOpen) {
                            val os = scene.onionSkin.clamped()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(SurfaceElevated)
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    onClick = { onUpdateOnionSkin(os.copy(enabled = !os.enabled)) },
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (os.enabled) StudioCyan.copy(alpha = 0.25f) else SurfaceCard,
                                    border = BorderStroke(1.dp, if (os.enabled) StudioCyan else HairlineBorder),
                                    modifier = Modifier.testTag("onion_skin_enable_pill")
                                ) {
                                    Text(
                                        text = if (os.enabled) "ON" else "OFF",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (os.enabled) StudioCyan else TextMuted,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    StudioProSlider(
                                        label = "Prev",
                                        value = os.prevFrames.toFloat(),
                                        valueRange = 0f..5f,
                                        steps = 4,
                                        defaultValue = 2f,
                                        accentColor = StudioCyan,
                                        onValueChange = { onUpdateOnionSkin(os.copy(enabled = true, prevFrames = it.roundToInt())) },
                                        valueText = "${os.prevFrames}f",
                                        labelWidth = 34.dp,
                                        badgeWidth = 34.dp
                                    )
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    StudioProSlider(
                                        label = "Next",
                                        value = os.nextFrames.toFloat(),
                                        valueRange = 0f..5f,
                                        steps = 4,
                                        defaultValue = 2f,
                                        accentColor = KeyframeAmber,
                                        onValueChange = { onUpdateOnionSkin(os.copy(enabled = true, nextFrames = it.roundToInt())) },
                                        valueText = "${os.nextFrames}f",
                                        labelWidth = 34.dp,
                                        badgeWidth = 34.dp
                                    )
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    StudioProSlider(
                                        label = "Alpha",
                                        value = os.opacity,
                                        valueRange = 0.08f..0.75f,
                                        defaultValue = 0.30f,
                                        onValueChange = { onUpdateOnionSkin(os.copy(enabled = true, opacity = it)) },
                                        valueText = "${(os.opacity * 100f).roundToInt()}%",
                                        labelWidth = 38.dp,
                                        badgeWidth = 40.dp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Contextual Selected Animation Clip Inspector Bar (Speed / Loop / Delete)
            if (selectedClip != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceElevated)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = selectedClip.clipName,
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    listOf(0.5f, 1.0f, 1.5f, 2.0f).forEach { spd ->
                        val active = kotlin.math.abs(selectedClip.speed - spd) < 0.05f
                        Surface(
                            onClick = { onUpdateClip(selectedClip.copy(speed = spd)) },
                            shape = RoundedCornerShape(6.dp),
                            color = if (active) ElectricIndigo else SurfaceCard,
                            border = BorderStroke(1.dp, if (active) StudioCyan else HairlineBorder)
                        ) {
                            Text(
                                text = "${spd}x",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = TextPrimary,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Surface(
                        onClick = { onUpdateClip(selectedClip.copy(loop = !selectedClip.loop)) },
                        shape = RoundedCornerShape(6.dp),
                        color = if (selectedClip.loop) StudioCyan.copy(alpha = 0.22f) else SurfaceCard,
                        border = BorderStroke(1.dp, if (selectedClip.loop) StudioCyan else HairlineBorder)
                    ) {
                        Text(
                            text = if (selectedClip.loop) "Loop" else "Once",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selectedClip.loop) StudioCyan else TextMuted,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            onDeleteClip(selectedClip.id)
                            selectedClipId = null
                        },
                        modifier = Modifier.size(28.dp).testTag("timeline_delete_clip_button")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete clip", tint = DangerRed, modifier = Modifier.size(16.dp))
                    }
                }
            }

            HorizontalDivider(color = HairlineBorder, thickness = 1.dp)

            // 2A. Pinned Header Row: LAYERS Header + Horizontally-Synced Frame Ruler
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .background(CharcoalCanvas)
            ) {
                Box(
                    modifier = Modifier
                        .width(126.dp)
                        .fillMaxHeight()
                        .border(0.5.dp, HairlineBorder)
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text("LAYERS (${scene.nodes.size})", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    val rulerViewportPx = with(density) { maxWidth.toPx() }.coerceAtLeast(120f)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .horizontalScroll(horizontalScrollState)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(trackWidthDp)
                                .fillMaxHeight()
                                .pointerInput(tl.totalFrames, pxPerFrame) {
                                    detectTapGestures { offset ->
                                        onScrubFrame((offset.x / pxPerFrame).coerceIn(0f, tl.totalFrames.toFloat()))
                                    }
                                }
                                .pointerInput(tl.totalFrames, pxPerFrame, liveScrubCallback, onCommitScrubFrame) {
                                    detectDragGestures(
                                        onDragEnd = { onCommitScrubFrame?.invoke() },
                                        onDragCancel = { onCommitScrubFrame?.invoke() }
                                    ) { change, _ ->
                                        change.consume()
                                        liveScrubCallback((change.position.x / pxPerFrame).coerceIn(0f, tl.totalFrames.toFloat()))
                                    }
                                }
                        ) {
                            // Virtualized 60 FPS Culled Ruler: draws ONLY visible ticks & pre-cached MM:SS labels (00:00 -> 05:00)
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val scrollPx = horizontalScrollState.value.toFloat()
                                val visLeftPx = (scrollPx - 96f).coerceAtLeast(0f)
                                val visRightPx = (scrollPx + rulerViewportPx + 96f).coerceAtMost(size.width)
                                val safePxPerF = pxPerFrame.coerceAtLeast(0.05f)
                                val minLabelPx = 64f
                                val rawStep = kotlin.math.ceil(minLabelPx / safePxPerF).toInt().coerceAtLeast(1)
                                val fpsVal = tl.fps.coerceAtLeast(15)
                                val majorStep = when {
                                    rawStep <= 10 -> 10
                                    rawStep <= 30 -> 30
                                    rawStep <= 60 -> 60
                                    rawStep <= 150 -> 150
                                    rawStep <= 300 -> 300
                                    rawStep <= 600 -> 600
                                    else -> 900
                                }
                                val minorStep = (majorStep / 2).coerceAtLeast(5)
                                val firstVisibleFrame = ((visLeftPx / safePxPerF).toInt() / minorStep) * minorStep
                                val lastVisibleFrame = kotlin.math.min(
                                    tl.totalFrames,
                                    ((visRightPx / safePxPerF).toInt() + minorStep)
                                )
                                val useTimeLabels = tl.totalFrames >= fpsVal * 30
                                var f = firstVisibleFrame.coerceAtLeast(0)
                                while (f <= lastVisibleFrame) {
                                    val x = f * safePxPerF
                                    val isMajor = f % majorStep == 0
                                    drawLine(
                                        color = if (isMajor) TextSecondary else HairlineBorder,
                                        start = Offset(x, if (isMajor) 8f else 16f),
                                        end = Offset(x, size.height),
                                        strokeWidth = if (isMajor) 1.5f else 1f
                                    )
                                    if (isMajor) {
                                        val label = if (useTimeLabels) {
                                            TimelineTimecodeCache.formatMmSs(f / fpsVal)
                                        } else {
                                            "F$f"
                                        }
                                        drawContext.canvas.nativeCanvas.drawText(
                                            label,
                                            x + 18f,
                                            13f,
                                            rulerTextPaint
                                        )
                                    }
                                    f += minorStep
                                }
                            }
                            // Playhead handle cap on ruler (isolated 60 FPS leaf)
                            TimelineRulerPlayheadCap(
                                playbackFrameFlow = playbackFrameFlow,
                                fallbackFrame = tl.currentFrame,
                                pxPerFrame = pxPerFrame
                            )
                        }
                    }
                }
            }

            // 2B. Synchronized Vertically-Scrollable Split Layer Headers + Track Lanes
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(126.dp)
                    .verticalScroll(verticalScrollState)
            ) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    // Left Layer Headers (always aligned 1:1 with right tracks!)
                    Column(
                        modifier = Modifier
                            .width(126.dp)
                            .background(PanelNearBlack)
                            .border(0.5.dp, HairlineBorder)
                    ) {
                        if (audioTrack != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(30.dp)
                                    .background(StudioCyan.copy(alpha = 0.10f))
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Audio: ${audioTrack.displayName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = StudioCyan,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
                        }
                        scene.nodes.forEach { node ->
                            val isSel = node.id == selectedNodeId
                            val isHidden = tl.hiddenTrackNodeIds.contains(node.id)
                            val isLocked = tl.lockedTrackNodeIds.contains(node.id)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(34.dp)
                                    .background(if (isSel) ElectricIndigo.copy(alpha = 0.20f) else Color.Transparent)
                                    .clickable { onSelectNode(node.id) }
                                    .padding(horizontal = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = node.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isHidden) TextMuted else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { onToggleTrackVisibility(node.id) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Toggle layer visibility",
                                        tint = if (isHidden) TextMuted else StudioCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onToggleTrackLock(node.id) },
                                    modifier = Modifier.size(24.dp)
                                ) {
                                    Icon(
                                        imageVector = if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                                        contentDescription = "Toggle layer lock",
                                        tint = if (isLocked) KeyframeAmber else TextMuted,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                        }
                    }

                    // Right Horizontally-Synced Multi-Track Lanes + Continuous Cyan Playhead Line
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(horizontalScrollState)
                    ) {
                        Column(modifier = Modifier.width(trackWidthDp)) {
                            if (audioTrack != null) {
                                val waveColor = if (audioTrack.muted) TextMuted else StudioCyan
                                val peakList = audioTrack.waveformPeaks
                                val audioDurMs = audioTrack.durationMs
                                val laneFps = tl.fps
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(30.dp)
                                        .background(StudioCyan.copy(alpha = 0.06f))
                                        .testTag("timeline_audio_waveform_lane")
                                        .drawWithCache {
                                            val count = peakList.size
                                            val audioFrames = ((audioDurMs / 1000f) * laneFps).coerceAtLeast(15f)
                                            val audioPx = (audioFrames * pxPerFrame).coerceAtMost(size.width)
                                            val step = if (count > 0) audioPx / count.toFloat() else 1f
                                            val strokeW = (step * 0.6f).coerceAtLeast(1.5f)
                                            val midY = size.height * 0.5f
                                            // Pre-compute waveform bar coords once per zoom/audio change (zero per-frame alloc)
                                            val barXs = FloatArray(count)
                                            val barHalfH = FloatArray(count)
                                            for (idx in 0 until count) {
                                                barXs[idx] = idx * step + step * 0.5f
                                                barHalfH[idx] = (peakList[idx] * size.height * 0.42f).coerceAtLeast(2f)
                                            }
                                            onDrawBehind {
                                                for (idx in 0 until count) {
                                                    val x = barXs[idx]
                                                    val h = barHalfH[idx]
                                                    drawLine(
                                                        color = waveColor,
                                                        start = Offset(x, midY - h),
                                                        end = Offset(x, midY + h),
                                                        strokeWidth = strokeW,
                                                        cap = StrokeCap.Round
                                                    )
                                                }
                                            }
                                        }
                                )
                                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))
                            }
                            scene.nodes.forEach { node ->
                                TimelineTrackRow(
                                    keyframes = keyframesByNode[node.id] ?: emptyList(),
                                    clips = clipsByNode[node.id] ?: emptyList(),
                                    selectedKeyframeId = selectedKeyframeId,
                                    selectedClipId = selectedClipId,
                                    pxPerFrame = pxPerFrame,
                                    isSelectedNode = node.id == selectedNodeId,
                                    onSelectKeyframe = { kf ->
                                        selectedClipId = null
                                        onSelectKeyframe(kf.id)
                                        onScrubFrame(kf.frame.toFloat())
                                    },
                                    onSelectClip = { clipId ->
                                        onSelectKeyframe(null)
                                        selectedClipId = if (selectedClipId == clipId) null else clipId
                                    }
                                )
                                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                            }
                        }

                        // Continuous Vertical Studio Cyan Playhead Needle across all tracks (isolated 60 FPS leaf)
                        val contentHeightDp = ((scene.nodes.size * 35) + if (audioTrack != null) 31 else 0).coerceAtLeast(126).dp
                        TimelineTrackPlayheadNeedle(
                            playbackFrameFlow = playbackFrameFlow,
                            fallbackFrame = tl.currentFrame,
                            pxPerFrame = pxPerFrame,
                            contentHeightDp = contentHeightDp
                        )
                    }
                }
            }
            }
        }
        }
    }

    if (renameDialogOpen && selectedNodeObj != null) {
        AlertDialog(
            onDismissRequest = { renameDialogOpen = false },
            containerColor = SurfaceElevated,
            title = { Text("Rename Object", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    label = { Text("Object name") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val clean = renameDraft.trim()
                        if (clean.isNotEmpty()) {
                            onRenameSelectedNode(clean)
                        }
                        renameDialogOpen = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameDialogOpen = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    val activeGraphKf = if (graphEditorOpen && selectedKeyframeId != null) {
        tl.keyframes.firstOrNull { it.id == selectedKeyframeId }
    } else null
    if (activeGraphKf != null) {
        GraphEditorSheet(
            keyframe = activeGraphKf,
            onDismiss = { graphEditorOpen = false },
            onApplyCurve = { preset, ox, oy, ix, iy ->
                onSetKeyframeBezier(preset, ox, oy, ix, iy)
            }
        )
    }
}

@Composable
private fun TimelineTrackRow(
    keyframes: List<Keyframe>,
    clips: List<AnimationClipTrack>,
    selectedKeyframeId: String?,
    selectedClipId: String?,
    pxPerFrame: Float,
    isSelectedNode: Boolean,
    onSelectKeyframe: (Keyframe) -> Unit,
    onSelectClip: (String) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(34.dp)
            .background(if (isSelectedNode) ElectricIndigo.copy(alpha = 0.08f) else Color.Transparent)
    ) {
        // Animation Clip Blocks (tap to select and adjust speed/loop/delete safely)
        clips.forEach { clip ->
            val startPx = (clip.startFrame * pxPerFrame).roundToInt()
            val widthDp = ((clip.durationFrames * pxPerFrame) / LocalDensity.current.density).dp.coerceAtLeast(52.dp)
            val isClipSel = clip.id == selectedClipId
            Surface(
                onClick = { onSelectClip(clip.id) },
                shape = RoundedCornerShape(6.dp),
                color = Color(clip.colorHex).copy(alpha = if (isClipSel) 0.52f else 0.32f),
                border = BorderStroke(if (isClipSel) 1.5.dp else 1.dp, if (isClipSel) StudioCyan else Color(clip.colorHex)),
                modifier = Modifier
                    .offset { IntOffset(startPx, 4) }
                    .width(widthDp)
                    .height(26.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (kotlin.math.abs(clip.speed - 1f) > 0.05f) "${clip.clipName} (${clip.speed}x)" else clip.clipName,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Keyframe Amber Diamond Nodes
        keyframes.forEach { kf ->
            val xPx = (kf.frame * pxPerFrame).roundToInt()
            val isSel = kf.id == selectedKeyframeId
            Box(
                modifier = Modifier
                    .offset { IntOffset(xPx - 7, 10) }
                    .size(14.dp)
                    .rotate(45f)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (isSel) StudioCyan else KeyframeAmber)
                    .border(1.dp, CharcoalCanvas, RoundedCornerShape(2.dp))
                    .clickable { onSelectKeyframe(kf) }
            )
        }
    }
}

@Composable
private fun TimelineLiveCompactClockBadge(
    playbackFrameFlow: StateFlow<Float>?,
    fallbackFrame: Float,
    fps: Int,
    ultraCompact: Boolean
) {
    val frame = if (playbackFrameFlow != null) {
        playbackFrameFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackFrame
    }
    TimelineCompactClockBadge(
        text = TimelineTimecodeCache.formatCompactClock(frame, fps, ultraCompact)
    )
}

@Composable
private fun TimelineLiveTimecodePill(
    playbackFrameFlow: StateFlow<Float>?,
    fallbackFrame: Float,
    fps: Int,
    totalFrames: Int
) {
    val frame = if (playbackFrameFlow != null) {
        playbackFrameFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackFrame
    }
    TimelineTimecodePill(
        timecode = TimelineTimecodeCache.formatFullTimecode(frame, fps, totalFrames)
    )
}

@Composable
private fun TimelineCollapsedScrubCanvas(
    playbackFrameFlow: StateFlow<Float>?,
    fallbackFrame: Float,
    totalFrames: Int,
    fps: Int,
    audioTrack: com.example.engine.model.AudioTrackData?,
    nodeKeyFrames: List<Int>,
    diamondPath: androidx.compose.ui.graphics.Path,
    rulerTextPaint: android.graphics.Paint
) {
    val liveFrameState = playbackFrameFlow?.collectAsStateWithLifecycle()
    Canvas(modifier = Modifier.fillMaxSize()) {
        val liveFrame = liveFrameState?.value ?: fallbackFrame
        val rulerY = 12f
        val trackY = size.height * 0.68f
        val total = totalFrames.coerceAtLeast(1).toFloat()
        val playX = (liveFrame / total).coerceIn(0f, 1f) * size.width

        // Optional live audio waveform backdrop when an audio track is imported
        val peaks = audioTrack?.waveformPeaks
        if (peaks != null && peaks.isNotEmpty()) {
            val step = size.width / peaks.size.toFloat()
            val barColor = if (audioTrack.muted) TextMuted.copy(alpha = 0.25f) else StudioCyan.copy(alpha = 0.34f)
            peaks.forEachIndexed { idx, amp ->
                val bx = idx * step + step * 0.5f
                val bh = (amp * size.height * 0.26f).coerceAtLeast(1.5f)
                drawLine(
                    color = barColor,
                    start = Offset(bx, trackY - bh),
                    end = Offset(bx, trackY + bh),
                    strokeWidth = (step * 0.55f).coerceAtLeast(1.5f)
                )
            }
        }

        // Top dot-spaced second/minute ruler (auto-strides cleanly from 4s up to 5:00)
        val fpsVal = fps.coerceAtLeast(10)
        val totalSeconds = (totalFrames / fpsVal).coerceAtLeast(1)
        val pxPerSec = size.width / (total / fpsVal.toFloat()).coerceAtLeast(0.5f)
        val rawStride = kotlin.math.ceil(48f / pxPerSec.coerceAtLeast(0.5f)).toInt().coerceAtLeast(1)
        val labelStride = when {
            rawStride <= 1 -> 1
            rawStride <= 2 -> 2
            rawStride <= 5 -> 5
            rawStride <= 10 -> 10
            rawStride <= 15 -> 15
            rawStride <= 30 -> 30
            else -> 60
        }
        val dotStride = kotlin.math.max(1, labelStride / 2)
        val subDots = if (pxPerSec >= 56f) 4 else if (pxPerSec >= 28f) 2 else 1

        var s = 0
        while (s <= totalSeconds) {
            val sx = ((s * fpsVal) / total).coerceIn(0f, 1f) * size.width
            if (s > 0 && s % labelStride == 0 && sx > 14f && sx < size.width - 14f) {
                val lbl = TimelineTimecodeCache.formatRulerSecond(s, minuteStyle = totalSeconds >= 60)
                drawContext.canvas.nativeCanvas.drawText(
                    lbl,
                    sx,
                    rulerY + 3f,
                    rulerTextPaint
                )
            } else if (sx > 4f && sx < size.width - 4f) {
                drawCircle(
                    color = TextMuted.copy(alpha = 0.65f),
                    radius = 1.6f,
                    center = Offset(sx, rulerY)
                )
            }
            if (dotStride == 1 && s < totalSeconds && subDots > 1) {
                for (dIdx in 1 until subDots) {
                    val df = s * fpsVal + (fpsVal * dIdx.toFloat() / subDots.toFloat())
                    val dx = (df / total) * size.width
                    if (dx in 6f..(size.width - 6f)) {
                        drawCircle(
                            color = TextMuted.copy(alpha = 0.42f),
                            radius = 1.35f,
                            center = Offset(dx, rulerY)
                        )
                    }
                }
            }
            s += dotStride
        }

        // Subtle separator below ruler
        drawLine(
            color = HairlineBorder.copy(alpha = 0.55f),
            start = Offset(0f, size.height * 0.43f),
            end = Offset(size.width, size.height * 0.43f),
            strokeWidth = 1f
        )

        // Base rail
        drawLine(
            color = HairlineBorder,
            start = Offset(0f, trackY),
            end = Offset(size.width, trackY),
            strokeWidth = 4f
        )
        // Active studio blue progress rail
        drawLine(
            color = ElectricIndigo,
            start = Offset(0f, trackY),
            end = Offset(playX, trackY),
            strokeWidth = 4f
        )
        // Amber diamond keyframe indicators (reusing single Path to avoid GC churn)
        nodeKeyFrames.forEach { kfFrame ->
            val kx = (kfFrame / total).coerceIn(0f, 1f) * size.width
            val d = 5.5f
            diamondPath.reset()
            diamondPath.moveTo(kx, trackY - d)
            diamondPath.lineTo(kx + d, trackY)
            diamondPath.lineTo(kx, trackY + d)
            diamondPath.lineTo(kx - d, trackY)
            diamondPath.close()
            drawPath(diamondPath, color = KeyframeAmber)
        }
        // Crisp full-height white playhead needle + subtle cyan collar
        drawLine(
            color = Color.White,
            start = Offset(playX, 2f),
            end = Offset(playX, size.height - 2f),
            strokeWidth = 2.2f
        )
        drawCircle(
            color = Color.White,
            radius = 4f,
            center = Offset(playX, trackY)
        )
        drawCircle(
            color = ElectricIndigo,
            radius = 1.8f,
            center = Offset(playX, trackY)
        )
    }
}

@Composable
private fun TimelineRulerPlayheadCap(
    playbackFrameFlow: StateFlow<Float>?,
    fallbackFrame: Float,
    pxPerFrame: Float
) {
    val liveFrameState = playbackFrameFlow?.collectAsStateWithLifecycle()
    Box(
        modifier = Modifier
            .offset {
                val frame = liveFrameState?.value ?: fallbackFrame
                IntOffset((frame * pxPerFrame).roundToInt() - 6, 0)
            }
            .size(12.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(StudioCyan)
    )
    Box(
        modifier = Modifier
            .offset {
                val frame = liveFrameState?.value ?: fallbackFrame
                IntOffset((frame * pxPerFrame).roundToInt() - 1, 0)
            }
            .width(2.dp)
            .fillMaxHeight()
            .background(StudioCyan)
    )
}

@Composable
private fun TimelineTrackPlayheadNeedle(
    playbackFrameFlow: StateFlow<Float>?,
    fallbackFrame: Float,
    pxPerFrame: Float,
    contentHeightDp: androidx.compose.ui.unit.Dp
) {
    val liveFrameState = playbackFrameFlow?.collectAsStateWithLifecycle()
    Box(
        modifier = Modifier
            .offset {
                val frame = liveFrameState?.value ?: fallbackFrame
                IntOffset((frame * pxPerFrame).roundToInt() - 1, 0)
            }
            .width(2.dp)
            .height(contentHeightDp)
            .background(StudioCyan)
    )
}

@Composable
private fun TimelineCompactClockBadge(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
        color = StudioCyan,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun TimelineTimecodePill(timecode: String) {
    Surface(
        color = SurfaceElevated,
        shape = RoundedCornerShape(7.dp),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Text(
            text = timecode,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
            color = TextPrimary,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

