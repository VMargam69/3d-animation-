package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items as lazyRowItems
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VoiceOverOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.animation.EyeblinkMode
import com.example.engine.animation.FacialExpressionProfile
import com.example.engine.animation.ModularActionEngine
import com.example.engine.animation.ModularChannel
import com.example.engine.animation.ModularControlSelection
import com.example.engine.animation.ModularPreset
import com.example.engine.animation.ModularPresetCatalog
import com.example.engine.animation.ModularPresetCategory
import com.example.engine.animation.SpeakingMode
import com.example.engine.model.Vec3
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val ControlBg = Color(0xFF111317)
private val ControlSurface = Color(0xFF181B21)
private val ControlCardBg = Color(0xFF16191F)
private val ControlBorder = Color(0xFF262B35)
private val ControlAccent = Color(0xFF3B82F6)
private val ControlTextPrimary = Color(0xFFF3F4F6)
private val ControlTextSecondary = Color(0xFF9CA3AF)
private val ControlTextMuted = Color(0xFF6B7280)

/**
 * Offline 5-Channel Mix-and-Match Character "Control" Modal Sheet for DraftRig 3D.
 * Combines Speaking + Eyeblink + Expressions (45) + Hand Parts (83) + Leg Parts (31) = 159 presets,
 * rendered with lightweight ~18 FPS live-animated white silhouettes strictly inside visible grid cards.
 */
@Composable
fun ActionControlSheet(
    targetCharacterName: String?,
    initialSelection: ModularControlSelection,
    onApplyChanges: (ModularControlSelection) -> Unit,
    onDismiss: () -> Unit,
    livePreviewEnabled: Boolean = false,
    onLivePreviewToggle: (Boolean) -> Unit = {},
    onPreviewSelection: (ModularControlSelection) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var speakingMode by remember(initialSelection) { mutableStateOf(initialSelection.speakingMode) }
    var eyeblinkMode by remember(initialSelection) { mutableStateOf(initialSelection.eyeblinkMode) }
    var selectedExprId by remember(initialSelection) { mutableStateOf(initialSelection.expressionId) }
    var selectedHandId by remember(initialSelection) { mutableStateOf(initialSelection.handPartId) }
    var selectedLegId by remember(initialSelection) { mutableStateOf(initialSelection.legPartId) }
    var speed by remember(initialSelection) { mutableFloatStateOf(initialSelection.speed.coerceIn(0.5f, 2.0f)) }
    var intensity by remember(initialSelection) { mutableFloatStateOf(initialSelection.intensity.coerceIn(0.5f, 1.5f)) }
    var crossFadeSec by remember(initialSelection) { mutableFloatStateOf(initialSelection.crossFadeSec.coerceIn(0.0f, 0.5f)) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(ModularPresetCategory.ALL) }
    var expandFineTune by remember { mutableStateOf(false) }
    var expandExpressions by remember { mutableStateOf(true) }
    var expandHands by remember { mutableStateOf(true) }
    var expandLegs by remember { mutableStateOf(true) }

    // Single shared ~18 FPS clock for the entire sheet. Passed as a lambda into Canvas draw blocks
    // so only currently visible Canvas nodes redraw (zero card recompositions during scrolling!).
    val animClockState = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(55L)
            animClockState.floatValue = (animClockState.floatValue + 0.055f) % 120f
        }
    }

    val filteredExpressions = remember(searchQuery, selectedCategory) {
        ModularPresetCatalog.search(searchQuery, ModularChannel.EXPRESSION, selectedCategory)
    }
    val filteredHands = remember(searchQuery, selectedCategory) {
        ModularPresetCatalog.search(searchQuery, ModularChannel.HAND_PART, selectedCategory)
    }
    val filteredLegs = remember(searchQuery, selectedCategory) {
        ModularPresetCatalog.search(searchQuery, ModularChannel.LEG_PART, selectedCategory)
    }

    val currentSelection = remember(
        speakingMode, eyeblinkMode, selectedExprId, selectedHandId, selectedLegId,
        speed, intensity, crossFadeSec
    ) {
        ModularControlSelection(
            speakingMode = speakingMode,
            eyeblinkMode = eyeblinkMode,
            expressionId = selectedExprId,
            handPartId = selectedHandId,
            legPartId = selectedLegId,
            durationFrames = initialSelection.durationFrames.coerceAtLeast(15),
            speed = speed,
            intensity = intensity,
            crossFadeSec = crossFadeSec
        )
    }

    LaunchedEffect(livePreviewEnabled, currentSelection) {
        if (livePreviewEnabled) {
            onPreviewSelection(currentSelection)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(ControlBg)
            .navigationBarsPadding()
            .testTag("action_control_sheet")
    ) {
        // 1. Header: "Control" left, "Live 3D" + "Reset" + Close (X) right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 6.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Control",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = ControlTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!targetCharacterName.isNullOrBlank()) {
                    Text(
                        text = targetCharacterName,
                        style = MaterialTheme.typography.labelSmall,
                        color = ControlTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Surface(
                onClick = { onLivePreviewToggle(!livePreviewEnabled) },
                color = if (livePreviewEnabled) ControlAccent.copy(alpha = 0.22f) else ControlSurface,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, if (livePreviewEnabled) ControlAccent else ControlBorder),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("control_live_preview_toggle")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = "Toggle live 3D preview",
                        tint = if (livePreviewEnabled) ControlAccent else ControlTextSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Live 3D",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (livePreviewEnabled) ControlTextPrimary else ControlTextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
            TextButton(
                onClick = {
                    speakingMode = SpeakingMode.NO
                    eyeblinkMode = EyeblinkMode.ENABLE
                    selectedExprId = null
                    selectedHandId = null
                    selectedLegId = null
                    speed = 1.0f
                    intensity = 1.0f
                    crossFadeSec = 0.2f
                    selectedCategory = ModularPresetCategory.ALL
                },
                modifier = Modifier.testTag("control_reset_button")
            ) {
                Text(
                    text = "Reset",
                    style = MaterialTheme.typography.labelLarge,
                    color = ControlTextSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("control_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close control panel",
                    tint = ControlTextPrimary
                )
            }
        }

        // 2. Live Search Bar across Expressions, Hand Parts & Leg Parts
        Surface(
            color = ControlSurface,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, ControlBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .height(44.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = "Search actions",
                    tint = ControlTextMuted,
                    modifier = Modifier.size(18.dp)
                )
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search 159 presets (namaskar, fear, walk...)",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ControlTextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = ControlTextPrimary),
                        cursorBrush = SolidColor(ControlAccent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("control_search_input")
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { searchQuery = "" },
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = ControlTextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        // 2b. Category Filter Chips
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 2.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            lazyRowItems(ModularPresetCategory.entries, key = { it.name }) { category ->
                val active = selectedCategory == category
                Surface(
                    onClick = { selectedCategory = category },
                    color = if (active) ControlAccent else ControlSurface,
                    shape = RoundedCornerShape(999.dp),
                    border = BorderStroke(1.dp, if (active) ControlAccent else ControlBorder),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("control_category_${category.name}")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = category.label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            color = if (active) Color.White else ControlTextSecondary,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // 2c. Active Mix Summary Chips (quick visibility + single-tap clear per channel)
        val activeMixChips = remember(currentSelection) {
            buildList<Triple<String, String, () -> Unit>> {
                selectedExprId?.let { id ->
                    ModularPresetCatalog.byId(id)?.let { p ->
                        add(Triple("expr", "Expr: ${p.name}", { selectedExprId = null }))
                    }
                }
                selectedHandId?.let { id ->
                    ModularPresetCatalog.byId(id)?.let { p ->
                        add(Triple("hand", "Hands: ${p.name}", { selectedHandId = null }))
                    }
                }
                selectedLegId?.let { id ->
                    ModularPresetCatalog.byId(id)?.let { p ->
                        add(Triple("leg", "Legs: ${p.name}", { selectedLegId = null }))
                    }
                }
                if (speakingMode != SpeakingMode.NO) {
                    add(Triple("speak", "Speak: ${speakingMode.label}", { speakingMode = SpeakingMode.NO }))
                }
                if (eyeblinkMode != EyeblinkMode.ENABLE) {
                    add(Triple("blink", "Blink: ${eyeblinkMode.label}", { eyeblinkMode = EyeblinkMode.ENABLE }))
                }
            }
        }
        if (activeMixChips.isNotEmpty()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp, bottom = 2.dp)
                    .testTag("control_active_mix_bar"),
                contentPadding = PaddingValues(horizontal = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                lazyRowItems(activeMixChips, key = { it.first }) { (chipKey, label, onClear) ->
                    Surface(
                        onClick = onClear,
                        color = ControlAccent.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, ControlAccent.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .height(30.dp)
                            .testTag("active_mix_chip_$chipKey")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = ControlTextPrimary,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Clear $label",
                                tint = ControlTextSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. Scrollable 2-Column Mix-and-Match Grid (Speaking, Eyeblink, Fine-Tune, Expressions, Hand Parts, Leg Parts)
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Speaking + Eyeblink + Fine-Tune (shown when search is blank)
            if (searchQuery.isBlank() && selectedCategory == ModularPresetCategory.ALL) {
                item(key = "speaking_section", span = { GridItemSpan(2) }) {
                    SpeakingToggleSection(
                        selected = speakingMode,
                        onSelect = { speakingMode = it }
                    )
                }
                item(key = "eyeblink_section", span = { GridItemSpan(2) }) {
                    EyeblinkToggleSection(
                        selected = eyeblinkMode,
                        onSelect = { eyeblinkMode = it }
                    )
                }
                item(key = "fine_tune_section", span = { GridItemSpan(2) }) {
                    FineTuneSection(
                        expanded = expandFineTune,
                        onToggleExpand = { expandFineTune = !expandFineTune },
                        speed = speed,
                        onSpeedChange = { speed = it },
                        intensity = intensity,
                        onIntensityChange = { intensity = it },
                        crossFadeSec = crossFadeSec,
                        onCrossFadeChange = { crossFadeSec = it }
                    )
                }
            }

            // Section 1: Expressions
            item(key = "header_expressions", span = { GridItemSpan(2) }) {
                CollapsibleChannelHeader(
                    title = "Expressions",
                    count = filteredExpressions.size,
                    selectedLabel = selectedExprId?.let { ModularPresetCatalog.byId(it)?.name },
                    expanded = expandExpressions,
                    onToggleExpand = { expandExpressions = !expandExpressions },
                    onClearSelection = { selectedExprId = null }
                )
            }
            if (expandExpressions) {
                items(
                    items = filteredExpressions,
                    key = { it.id },
                    contentType = { "expression_card" }
                ) { preset ->
                    ModularSilhouetteCard(
                        preset = preset,
                        selected = selectedExprId == preset.id,
                        speakingMode = speakingMode,
                        eyeblinkMode = eyeblinkMode,
                        timeSecProvider = { animClockState.floatValue },
                        onClick = {
                            selectedExprId = if (selectedExprId == preset.id) null else preset.id
                        }
                    )
                }
            }

            // Section 2: Hand Parts
            item(key = "header_hands", span = { GridItemSpan(2) }) {
                CollapsibleChannelHeader(
                    title = "Hand Parts",
                    count = filteredHands.size,
                    selectedLabel = selectedHandId?.let { ModularPresetCatalog.byId(it)?.name },
                    expanded = expandHands,
                    onToggleExpand = { expandHands = !expandHands },
                    onClearSelection = { selectedHandId = null }
                )
            }
            if (expandHands) {
                items(
                    items = filteredHands,
                    key = { it.id },
                    contentType = { "hand_card" }
                ) { preset ->
                    ModularSilhouetteCard(
                        preset = preset,
                        selected = selectedHandId == preset.id,
                        speakingMode = speakingMode,
                        eyeblinkMode = eyeblinkMode,
                        timeSecProvider = { animClockState.floatValue },
                        onClick = {
                            selectedHandId = if (selectedHandId == preset.id) null else preset.id
                        }
                    )
                }
            }

            // Section 3: Leg Parts
            item(key = "header_legs", span = { GridItemSpan(2) }) {
                CollapsibleChannelHeader(
                    title = "Leg Parts",
                    count = filteredLegs.size,
                    selectedLabel = selectedLegId?.let { ModularPresetCatalog.byId(it)?.name },
                    expanded = expandLegs,
                    onToggleExpand = { expandLegs = !expandLegs },
                    onClearSelection = { selectedLegId = null }
                )
            }
            if (expandLegs) {
                items(
                    items = filteredLegs,
                    key = { it.id },
                    contentType = { "leg_card" }
                ) { preset ->
                    ModularSilhouetteCard(
                        preset = preset,
                        selected = selectedLegId == preset.id,
                        speakingMode = speakingMode,
                        eyeblinkMode = eyeblinkMode,
                        timeSecProvider = { animClockState.floatValue },
                        onClick = {
                            selectedLegId = if (selectedLegId == preset.id) null else preset.id
                        }
                    )
                }
            }

            if (filteredExpressions.isEmpty() && filteredHands.isEmpty() && filteredLegs.isEmpty()) {
                item(key = "empty_search", span = { GridItemSpan(2) }) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No matching actions for \"$searchQuery\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ControlTextMuted
                        )
                    }
                }
            }
        }

        // 4. Sticky Full-Width High-Contrast White "Apply Changes" Bottom Bar
        HorizontalDivider(color = ControlBorder, thickness = 1.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(ControlBg)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val summaryText = remember(currentSelection) {
                val base = if (!currentSelection.hasAnySelection()) {
                    "Default idle • Speaking: No • Blink: Enable"
                } else {
                    buildList {
                        selectedExprId?.let { ModularPresetCatalog.byId(it)?.name }?.let { add(it) }
                        selectedHandId?.let { ModularPresetCatalog.byId(it)?.name }?.let { add(it) }
                        selectedLegId?.let { ModularPresetCatalog.byId(it)?.name }?.let { add(it) }
                        if (speakingMode != SpeakingMode.NO) add("Speak: ${speakingMode.label}")
                        if (eyeblinkMode != EyeblinkMode.ENABLE) add("Blink: ${eyeblinkMode.label}")
                    }.joinToString(" • ")
                }
                val tuneParts = buildList {
                    if (abs(speed - 1.0f) > 0.02f) add(String.format(Locale.US, "%.2fx", speed))
                    if (abs(intensity - 1.0f) > 0.02f) add("${(intensity * 100f).roundToInt()}%")
                    if (abs(crossFadeSec - 0.2f) > 0.02f) add(String.format(Locale.US, "%.2fs fade", crossFadeSec))
                }
                if (tuneParts.isEmpty()) base else "$base • ${tuneParts.joinToString(" • ")}"
            }
            Text(
                text = summaryText,
                style = MaterialTheme.typography.labelSmall,
                color = ControlTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Button(
                onClick = { onApplyChanges(currentSelection) },
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF101216)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("control_apply_changes_button")
            ) {
                Text(
                    text = "Apply Changes",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                )
            }
        }
    }
}

@Composable
private fun SpeakingToggleSection(
    selected: SpeakingMode,
    onSelect: (SpeakingMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Speaking",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = ControlTextPrimary
        )
        Surface(
            color = ControlSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ControlBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                val rows: List<Triple<SpeakingMode, ImageVector, String>> = listOf(
                    Triple(SpeakingMode.AUTO_LIP_SYNC, Icons.Rounded.RecordVoiceOver, SpeakingMode.AUTO_LIP_SYNC.label),
                    Triple(SpeakingMode.YES, Icons.Rounded.GraphicEq, SpeakingMode.YES.label),
                    Triple(SpeakingMode.NO, Icons.Rounded.VoiceOverOff, SpeakingMode.NO.label)
                )
                rows.forEachIndexed { idx, (mode, icon, label) ->
                    val isSel = selected == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clickable { onSelect(mode) }
                            .padding(horizontal = 12.dp)
                            .testTag("speaking_option_${mode.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RadioButton(
                            selected = isSel,
                            onClick = { onSelect(mode) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = ControlAccent,
                                unselectedColor = ControlTextMuted
                            ),
                            modifier = Modifier.size(22.dp)
                        )
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (isSel) ControlTextPrimary else ControlTextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isSel) ControlTextPrimary else ControlTextSecondary
                        )
                    }
                    if (idx < rows.lastIndex) {
                        HorizontalDivider(color = ControlBorder.copy(alpha = 0.65f))
                    }
                }
            }
        }
    }
}

@Composable
private fun EyeblinkToggleSection(
    selected: EyeblinkMode,
    onSelect: (EyeblinkMode) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Eyeblink",
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = ControlTextPrimary
        )
        Surface(
            color = ControlSurface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, ControlBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                EyeblinkMode.entries.forEachIndexed { idx, mode ->
                    val isSel = selected == mode
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .clickable { onSelect(mode) }
                            .padding(horizontal = 12.dp)
                            .testTag("eyeblink_option_${mode.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        RadioButton(
                            selected = isSel,
                            onClick = { onSelect(mode) },
                            colors = RadioButtonDefaults.colors(
                                selectedColor = ControlAccent,
                                unselectedColor = ControlTextMuted
                            ),
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isSel) ControlTextPrimary else ControlTextSecondary
                        )
                    }
                    if (idx < EyeblinkMode.entries.lastIndex) {
                        HorizontalDivider(color = ControlBorder.copy(alpha = 0.65f))
                    }
                }
            }
        }
    }
}

@Composable
private fun FineTuneSection(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    intensity: Float,
    onIntensityChange: (Float) -> Unit,
    crossFadeSec: Float,
    onCrossFadeChange: (Float) -> Unit
) {
    Surface(
        color = ControlSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, ControlBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable { onToggleExpand() }
                    .padding(horizontal = 12.dp)
                    .testTag("control_fine_tune_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = "Fine-tune motion",
                    tint = ControlAccent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "Fine-Tune",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = ControlTextPrimary
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = String.format(
                        Locale.US,
                        "%.1fx • %d%% • %.2fs",
                        speed,
                        (intensity * 100f).roundToInt(),
                        crossFadeSec
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = ControlTextSecondary
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = if (expanded) "Collapse fine-tune" else "Expand fine-tune",
                    tint = ControlTextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
            if (expanded) {
                HorizontalDivider(color = ControlBorder.copy(alpha = 0.65f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FineTuneSliderRow(
                        label = "Speed",
                        valueText = String.format(Locale.US, "%.2fx", speed),
                        value = speed,
                        valueRange = 0.5f..2.0f,
                        onValueChange = onSpeedChange,
                        tag = "control_speed_slider"
                    )
                    FineTuneSliderRow(
                        label = "Intensity",
                        valueText = "${(intensity * 100f).roundToInt()}%",
                        value = intensity,
                        valueRange = 0.5f..1.5f,
                        onValueChange = onIntensityChange,
                        tag = "control_intensity_slider"
                    )
                    FineTuneSliderRow(
                        label = "Cross-Fade",
                        valueText = String.format(Locale.US, "%.2fs", crossFadeSec),
                        value = crossFadeSec,
                        valueRange = 0.0f..0.5f,
                        onValueChange = onCrossFadeChange,
                        tag = "control_crossfade_slider"
                    )
                }
            }
        }
    }
}

@Composable
private fun FineTuneSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    tag: String
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = ControlTextSecondary
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = ControlTextPrimary
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = ControlAccent,
                inactiveTrackColor = ControlBorder
            ),
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .testTag(tag)
        )
    }
}

@Composable
private fun CollapsibleChannelHeader(
    title: String,
    count: Int,
    selectedLabel: String?,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onClearSelection: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onToggleExpand() }
            .padding(vertical = 6.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = ControlTextPrimary
        )
        Surface(
            color = ControlSurface,
            shape = RoundedCornerShape(999.dp),
            border = BorderStroke(1.dp, ControlBorder)
        ) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelSmall,
                color = ControlTextSecondary,
                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
            )
        }
        if (selectedLabel != null) {
            Surface(
                onClick = onClearSelection,
                color = ControlAccent.copy(alpha = 0.18f),
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, ControlAccent.copy(alpha = 0.65f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = selectedLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = ControlTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Clear $title",
                        tint = ControlTextPrimary,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Icon(
            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = if (expanded) "Collapse $title" else "Expand $title",
            tint = ControlTextSecondary,
            modifier = Modifier.size(20.dp)
        )
    }
}

@Composable
private fun ModularSilhouetteCard(
    preset: ModularPreset,
    selected: Boolean,
    speakingMode: SpeakingMode,
    eyeblinkMode: EyeblinkMode,
    timeSecProvider: () -> Float,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) ControlAccent.copy(alpha = 0.14f) else ControlCardBg,
        border = BorderStroke(
            width = if (selected) 1.75.dp else 1.dp,
            color = if (selected) ControlAccent else ControlBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(106.dp)
            .testTag("control_card_${preset.id}")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Live White Silhouette Preview Canvas (lazy: only draws when composed on screen)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                ) {
                    val tSec = timeSecProvider()
                    val phase = (tSec / 2.2f) % 1f
                    when (preset.channel) {
                        ModularChannel.EXPRESSION -> drawExpressionSilhouette(
                            profile = preset.facial ?: FacialExpressionProfile(),
                            phase = phase,
                            timeSec = tSec,
                            speakingMode = speakingMode,
                            eyeblinkMode = eyeblinkMode
                        )
                        ModularChannel.HAND_PART -> drawHandPartSilhouette(preset, phase)
                        ModularChannel.LEG_PART -> drawLegPartSilhouette(preset, phase)
                    }
                }

                // Clean Preset Title matching reference cards ("<Name> Expression" / "<Name> Hand Part" / "<Name> Leg Part")
                val cardTitle = remember(preset.id) {
                    val suffix = preset.channel.cardSuffix
                    if (preset.name.endsWith(suffix, ignoreCase = true)) preset.name
                    else "${preset.name} $suffix"
                }
                Text(
                    text = cardTitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = if (selected) Color.White else ControlTextSecondary,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 13.sp
                )
            }

            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(ControlAccent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = Color.White,
                        modifier = Modifier.size(12.dp)
                    )
                }
            }
        }
    }
}

/**
 * Draws a crisp live-animated pure-white stylized cartoon head silhouette with dark facial features,
 * faithfully matching the reference Control sheet expression thumbnails.
 */
private fun DrawScope.drawExpressionSilhouette(
    profile: FacialExpressionProfile,
    phase: Float,
    timeSec: Float,
    speakingMode: SpeakingMode,
    eyeblinkMode: EyeblinkMode
) {
    val tau = (2.0 * PI).toFloat()
    val cycleF = ModularActionEngine.harmonicFreq(profile.cycleFreq)
    val shakeF = ModularActionEngine.harmonicFreq(profile.cycleFreq * 0.5f)
    val rollF = ModularActionEngine.harmonicFreq(profile.cycleFreq * 0.7f)
    val nod = profile.headPitchX + sin(phase * tau * cycleF) * profile.headNodAmp
    val yaw = profile.headYawY + sin(phase * tau * shakeF) * profile.headShakeAmp
    val roll = profile.headTiltZ + cos(phase * tau * rollF) * profile.headRollAmp

    val cx = size.width * 0.5f
    val cy = size.height * 0.52f
    val r = minOf(size.width, size.height) * 0.36f
    val shiftX = (yaw / 45f).coerceIn(-0.45f, 0.45f) * r * 0.42f
    val shiftY = (nod / 35f).coerceIn(-0.45f, 0.45f) * r * 0.34f
    val faceInk = Color(0xFF171A21)

    val blink = ModularActionEngine.evaluateEyeblink(eyeblinkMode, timeSec)
    val (spkOpen, spkWidth) = ModularActionEngine.evaluateSpeaking(speakingMode, timeSec, phase)
    val exprPulse = if (profile.talkingPulse > 0.01f) (0.5f + 0.5f * sin(phase * tau * 3f)) * profile.talkingPulse else 0f
    val mouthOpen = when (speakingMode) {
        SpeakingMode.NO -> (profile.mouthOpenBase + exprPulse).coerceIn(0f, 1f)
        SpeakingMode.YES -> (profile.mouthOpenBase * 0.25f + spkOpen * 0.85f).coerceIn(0f, 1f)
        SpeakingMode.AUTO_LIP_SYNC -> (profile.mouthOpenBase * 0.3f + spkOpen * 0.78f).coerceIn(0f, 1f)
    }
    val mouthW = (profile.mouthWidth * spkWidth).coerceIn(0.5f, 1.35f)

    translate(left = shiftX * 0.35f, top = shiftY * 0.45f) {
        rotate(degrees = roll.coerceIn(-22f, 22f), pivot = Offset(cx, cy)) {
            // Stylized white head + sculpted hair crown silhouette
            drawOval(
                color = Color(0xFFF5F6F8),
                topLeft = Offset(cx - r * 0.90f, cy - r * 0.88f),
                size = Size(r * 1.80f, r * 1.90f)
            )
            // Soft hair wave top silhouette
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(cx - r * 0.96f, cy - r * 1.06f),
                size = Size(r * 1.92f, r * 0.62f),
                cornerRadius = CornerRadius(r * 0.42f, r * 0.42f)
            )
            // Subtle ear nubs
            drawCircle(Color(0xFFF2F4F7), radius = r * 0.22f, center = Offset(cx - r * 0.90f, cy + r * 0.08f))
            drawCircle(Color(0xFFF2F4F7), radius = r * 0.22f, center = Offset(cx + r * 0.90f, cy + r * 0.08f))

            val fx = cx + shiftX * 0.7f
            val fy = cy + shiftY * 0.6f
            val eyeSpacing = r * 0.34f
            val eyeY = fy + r * 0.04f

            // Eyebrows
            val browY = eyeY - r * (0.28f + profile.browRaise * 0.11f)
            val browHalf = r * 0.18f
            val browTiltDy = profile.browTilt * r * 0.10f
            // Left brow (inner end at right side)
            drawLine(
                color = faceInk,
                start = Offset(fx - eyeSpacing - browHalf, browY + browTiltDy),
                end = Offset(fx - eyeSpacing + browHalf, browY - browTiltDy),
                strokeWidth = (r * 0.11f).coerceAtLeast(2f),
                cap = StrokeCap.Round
            )
            // Right brow (inner end at left side)
            drawLine(
                color = faceInk,
                start = Offset(fx + eyeSpacing - browHalf, browY - browTiltDy),
                end = Offset(fx + eyeSpacing + browHalf, browY + browTiltDy),
                strokeWidth = (r * 0.11f).coerceAtLeast(2f),
                cap = StrokeCap.Round
            )

            // Eyes (respecting blink, squint, wide, glance)
            val glanceX = profile.eyeLookX * r * 0.09f
            val glanceY = -profile.eyeLookY * r * 0.06f
            val eyeRadius = r * (0.11f + profile.eyeWide * 0.045f)
            val closedFactor = maxOf(blink, profile.eyeSquint * 0.72f).coerceIn(0f, 1f)

            for (side in listOf(-1f, 1f)) {
                val ex = fx + side * eyeSpacing + glanceX
                val ey = eyeY + glanceY
                if (closedFactor > 0.62f) {
                    // Closed / happy squinted arc
                    val arcDir = if (profile.mouthSmile > 0.25f) -1f else 1f
                    val p = Path().apply {
                        moveTo(ex - eyeRadius * 1.25f, ey)
                        quadraticTo(ex, ey + arcDir * eyeRadius * 0.8f, ex + eyeRadius * 1.25f, ey)
                    }
                    drawPath(p, color = faceInk, style = Stroke(width = (r * 0.10f).coerceAtLeast(1.8f), cap = StrokeCap.Round))
                } else {
                    val squashY = (1f - closedFactor * 0.75f).coerceIn(0.25f, 1f)
                    drawOval(
                        color = faceInk,
                        topLeft = Offset(ex - eyeRadius, ey - eyeRadius * squashY),
                        size = Size(eyeRadius * 2f, eyeRadius * 2f * squashY)
                    )
                }
            }

            // Animated Mouth (smile, frown, open speaking/laughing)
            val my = fy + r * 0.48f
            val mHalfW = r * 0.26f * mouthW
            if (mouthOpen > 0.12f) {
                val mh = r * (0.12f + mouthOpen * 0.34f)
                drawOval(
                    color = faceInk,
                    topLeft = Offset(fx - mHalfW, my - mh * 0.45f),
                    size = Size(mHalfW * 2f, mh)
                )
                if (mouthOpen > 0.30f && profile.mouthSmile > 0.15f) {
                    // Warm tongue/smile accent inside laughing/open mouth
                    drawOval(
                        color = Color(0xFFE06D7A),
                        topLeft = Offset(fx - mHalfW * 0.55f, my + mh * 0.08f),
                        size = Size(mHalfW * 1.1f, mh * 0.36f)
                    )
                }
            } else {
                val curveOffset = profile.mouthSmile * r * 0.24f
                val mouthPath = Path().apply {
                    moveTo(fx - mHalfW, my - curveOffset * 0.2f)
                    quadraticTo(fx, my + curveOffset, fx + mHalfW, my - curveOffset * 0.2f)
                }
                drawPath(
                    path = mouthPath,
                    color = faceInk,
                    style = Stroke(width = (r * 0.11f).coerceAtLeast(2f), cap = StrokeCap.Round)
                )
            }
        }
    }
}

/**
 * Draws crisp pure-white paired stylized 2.5D arms/hands projected directly from the preset's
 * 3D bone curves (l_upper_arm, l_forearm, r_upper_arm, r_forearm) so every Hand Part silhouette
 * accurately previews its exact 3D animation!
 */
private fun DrawScope.drawHandPartSilhouette(
    preset: ModularPreset,
    phase: Float
) {
    val lUpper = preset.boneCurves["l_upper_arm"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val lFore = preset.boneCurves["l_forearm"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val rUpper = preset.boneCurves["r_upper_arm"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val rFore = preset.boneCurves["r_forearm"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO

    val cx = size.width * 0.5f
    val cy = size.height * 0.44f
    val unit = minOf(size.width, size.height) * 0.32f
    val shoulderSpan = unit * 0.62f
    val upperLen = unit * 0.96f
    val foreLen = unit * 0.88f
    val armStroke = (unit * 0.32f).coerceIn(4.5f, 8.5f)
    val foreStroke = armStroke * 0.84f

    fun drawArm(side: Float, upperRot: Vec3, foreRot: Vec3) {
        val shoulder = Offset(cx + side * shoulderSpan, cy - unit * 0.12f)
        // Project 3D bone local downward vector (0, -1, 0) rotated by Euler XYZ into clean 3/4 silhouette view
        val uDir = rotateDownVector(upperRot)
        val fDir = rotateDownVector(upperRot + foreRot)

        // Subtle 3/4 perspective factor (0.58 on Z gives clear forward reach without overlapping)
        val elbow = Offset(
            x = shoulder.x + (uDir.x * 0.92f + uDir.z * 0.42f * -side) * upperLen,
            y = shoulder.y - (uDir.y * 0.95f - uDir.z * 0.14f) * upperLen
        )
        val wrist = Offset(
            x = elbow.x + (fDir.x * 0.92f + fDir.z * 0.46f * -side) * foreLen,
            y = elbow.y - (fDir.y * 0.95f - fDir.z * 0.16f) * foreLen
        )

        // Soft ambient contrast shadow behind white arm
        drawLine(Color(0xFF0B0D11), shoulder, elbow, strokeWidth = armStroke + 2.5f, cap = StrokeCap.Round)
        drawLine(Color(0xFF0B0D11), elbow, wrist, strokeWidth = foreStroke + 2.5f, cap = StrokeCap.Round)

        // Pure white upper arm + forearm + rounded palm/hand tip
        drawLine(Color(0xFFE9ECF2), shoulder, elbow, strokeWidth = armStroke, cap = StrokeCap.Round)
        drawLine(Color.White, elbow, wrist, strokeWidth = foreStroke, cap = StrokeCap.Round)
        drawCircle(Color.White, radius = foreStroke * 0.62f, center = wrist)
    }

    drawArm(-1f, lUpper, lFore)
    drawArm(1f, rUpper, rFore)
}

/**
 * Draws crisp pure-white paired stylized 2.5D legs/feet projected directly from the preset's
 * 3D bone curves (l_thigh, l_shin, r_thigh, r_shin + hip bob/offset) with subtle ground reference line.
 */
private fun DrawScope.drawLegPartSilhouette(
    preset: ModularPreset,
    phase: Float
) {
    val lThigh = preset.boneCurves["l_thigh"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val lShin = preset.boneCurves["l_shin"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val rThigh = preset.boneCurves["r_thigh"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO
    val rShin = preset.boneCurves["r_shin"]?.let { ModularActionEngine.evaluateCurve(it, phase) } ?: Vec3.ZERO

    val tau = (2.0 * PI).toFloat()
    val bobHalfFreq = ModularActionEngine.harmonicFreq(preset.hipBobFreq * 0.5f)
    val bob = preset.hipOffsetY + abs(sin(phase * tau * bobHalfFreq)) * preset.hipBobAmp
    val sway = sin(phase * tau) * preset.hipSwayX

    val cx = size.width * 0.5f + sway * size.width * 0.35f
    val unit = minOf(size.width, size.height) * 0.30f
    val hipY = size.height * 0.22f - (bob.coerceIn(-0.42f, 0.42f)) * unit * 1.1f
    val hipSpan = unit * 0.34f
    val thighLen = unit * 1.05f
    val shinLen = unit * 1.00f
    val legStroke = (unit * 0.34f).coerceIn(4.8f, 8.8f)

    // Subtle ground reference rail
    drawLine(
        color = Color(0xFF2B313E),
        start = Offset(size.width * 0.24f, size.height * 0.90f),
        end = Offset(size.width * 0.76f, size.height * 0.90f),
        strokeWidth = 1.5f,
        cap = StrokeCap.Round
    )

    fun drawLeg(side: Float, thighRot: Vec3, shinRot: Vec3, tint: Color) {
        val hip = Offset(cx + side * hipSpan, hipY)
        val tDir = rotateDownVector(thighRot)
        val sDir = rotateDownVector(thighRot + shinRot)

        // Side-3/4 stride projection so forward/back leg swing reads crisply
        val knee = Offset(
            x = hip.x + (tDir.z * 0.85f + tDir.x * 0.45f) * thighLen,
            y = hip.y - tDir.y * thighLen
        )
        val ankle = Offset(
            x = knee.x + (sDir.z * 0.85f + sDir.x * 0.45f) * shinLen,
            y = knee.y - sDir.y * shinLen
        )
        val toe = Offset(x = ankle.x + unit * 0.34f, y = ankle.y + unit * 0.06f)

        drawLine(Color(0xFF0B0D11), hip, knee, strokeWidth = legStroke + 2.4f, cap = StrokeCap.Round)
        drawLine(Color(0xFF0B0D11), knee, ankle, strokeWidth = legStroke * 0.86f + 2.4f, cap = StrokeCap.Round)

        drawLine(tint, hip, knee, strokeWidth = legStroke, cap = StrokeCap.Round)
        drawLine(tint, knee, ankle, strokeWidth = legStroke * 0.84f, cap = StrokeCap.Round)
        drawLine(tint, ankle, toe, strokeWidth = legStroke * 0.72f, cap = StrokeCap.Round)
    }

    // Back leg slightly softer gray-white for instant depth separation, front leg pure white
    drawLeg(-1f, lThigh, lShin, Color(0xFFD5DAE3))
    drawLeg(1f, rThigh, rShin, Color.White)
}

/**
 * Rotates a bone's rest downward direction (0, -1, 0) by Euler XYZ degrees to project 3D limb motion cleanly.
 */
private fun rotateDownVector(eulerDeg: Vec3): Vec3 {
    val rx = Math.toRadians(eulerDeg.x.toDouble()).toFloat()
    val ry = Math.toRadians(eulerDeg.y.toDouble()).toFloat()
    val rz = Math.toRadians(eulerDeg.z.toDouble()).toFloat()

    // Start with downward bone vector (0, -1, 0)
    var x = 0f
    var y = -1f
    var z = 0f

    // Rotate X
    val cx = cos(rx); val sx = sin(rx)
    val y1 = y * cx - z * sx
    val z1 = y * sx + z * cx
    y = y1; z = z1

    // Rotate Y
    val cy = cos(ry); val sy = sin(ry)
    val x2 = x * cy + z * sy
    val z2 = -x * sy + z * cy
    x = x2; z = z2

    // Rotate Z
    val cz = cos(rz); val sz = sin(rz)
    val x3 = x * cz - y * sz
    val y3 = x * sz + y * cz
    return Vec3(x3, y3, z)
}
