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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.animation.EyeblinkMode
import com.example.engine.animation.FacialExpressionProfile
import com.example.engine.animation.ModularChannel
import com.example.engine.animation.ModularControlSelection
import com.example.engine.animation.ModularPreset
import com.example.engine.animation.ModularPresetCatalog
import com.example.engine.animation.ModularPresetCategory
import com.example.engine.animation.SpeakingMode
import com.example.ui.components.SilhouettePalette
import com.example.ui.components.SilhouettePathPool
import com.example.ui.components.drawSculptedExpressionHead
import com.example.ui.components.drawSculptedHandPart
import com.example.ui.components.drawSculptedLegPart
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val ControlBg = Color(0xFF0E1015)
private val ControlSurface = Color(0xFF171B24)
private val ControlCardBg = SilhouettePalette.CardSurface
private val ControlBorder = SilhouettePalette.CardBorder
private val ControlAccent = SilhouettePalette.CardActiveBorder
private val ControlTextPrimary = Color(0xFFF8FAFC)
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
    // Pre-allocated zero-GC Path pool scoped to this visible card
    val pathPool = remember { SilhouettePathPool() }

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) Color(0xFF161D2B) else ControlCardBg,
        border = BorderStroke(
            width = if (selected) 1.75.dp else 1.dp,
            color = if (selected) ControlAccent else ControlBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(110.dp)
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
                // Live Sculpted White Silhouette Preview Canvas (lazy: only draws when visible on screen)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(62.dp)
                ) {
                    val tSec = timeSecProvider()
                    val phase = (tSec / 2.2f) % 1f
                    when (preset.channel) {
                        ModularChannel.EXPRESSION -> drawSculptedExpressionHead(
                            profile = preset.facial ?: FacialExpressionProfile(),
                            phase = phase,
                            timeSec = tSec,
                            speakingMode = speakingMode,
                            eyeblinkMode = eyeblinkMode,
                            pool = pathPool
                        )
                        ModularChannel.HAND_PART -> drawSculptedHandPart(preset, phase, pathPool)
                        ModularChannel.LEG_PART -> drawSculptedLegPart(preset, phase, pathPool)
                    }
                }

                // Clean Preset Title ("<Name> Expression" / "<Name> Hand Part" / "<Name> Leg Part")
                val cardTitle = remember(preset.id) {
                    val suffix = preset.channel.cardSuffix
                    if (preset.name.endsWith(suffix, ignoreCase = true)) preset.name
                    else "${preset.name} $suffix"
                }
                Text(
                    text = cardTitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = if (selected) ControlTextPrimary else ControlTextSecondary,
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
