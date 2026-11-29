package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.animation.FullBodyAnimationCatalog
import com.example.engine.animation.FullBodyAnimationSpec
import com.example.engine.animation.FullBodyCategory
import com.example.engine.animation.FullBodySilhouetteProjector
import com.example.engine.animation.PreviewAngleTab
import com.example.ui.components.SilhouettePalette
import com.example.ui.components.SilhouettePathPool
import com.example.ui.components.drawSculptedFullBodySilhouette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private val SheetBg = Color(0xFF0E1015)
private val CardBg = SilhouettePalette.CardSurface
private val CardBorder = SilhouettePalette.CardBorder
private val AccentBlue = SilhouettePalette.CardActiveBorder
private val AccentCyan = Color(0xFF22D3EE)
private val SurfacePill = Color(0xFF171B24)
private val TextWhite = Color(0xFFF8FAFC)
private val TextMutedStudio = Color(0xFF94A3B8)

/**
 * 100% Offline 100+ Full-Body 3D Animation Library with 5-Angle Live-Animated White Silhouette Cards,
 * instant search, category chips, Auto-Face Angle Y-alignment, Live 3D Split Preview, and 1-Tap Apply.
 */
@Composable
fun FullBodyAnimationLibrarySheet(
    targetCharacterName: String?,
    initialActiveAnimId: String?,
    livePreviewEnabled: Boolean,
    onLivePreviewToggle: (Boolean) -> Unit,
    onPreviewAnimation: (animId: String, autoFaceAngleDeg: Float?) -> Unit,
    onApplyAnimation: (animId: String, autoFaceAngleDeg: Float?) -> Unit,
    onDismiss: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var activeAngle by remember { mutableStateOf(PreviewAngleTab.FRONT) }
    var activeCategory by remember { mutableStateOf(FullBodyCategory.ALL) }
    var autoFaceEnabled by remember { mutableStateOf(true) }
    var selectedAnimId by remember(initialActiveAnimId) {
        mutableStateOf(initialActiveAnimId ?: FullBodyAnimationCatalog.allAnimations.first().id)
    }

    // Smooth yaw interpolation when user switches between FRONT / 3/4 FRONT / 3/4 BACK / BACK / SIDE
    val animatedYawDeg by animateFloatAsState(
        targetValue = activeAngle.yawDeg,
        animationSpec = tween(durationMillis = 220),
        label = "fullbody_angle_yaw"
    )

    // Single shared ~20fps clock for ONLY visible cards (passed as lambda to Canvas draw phase)
    var clockSec by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(50L)
            clockSec += 0.05f
        }
    }

    val filteredAnimations = remember(searchQuery, activeCategory) {
        FullBodyAnimationCatalog.search(searchQuery, activeCategory)
    }

    // Sync Live 3D Viewport Preview whenever Live 3D mode, selection, angle, or Auto-Face changes
    LaunchedEffect(livePreviewEnabled, selectedAnimId, activeAngle, autoFaceEnabled) {
        if (livePreviewEnabled) {
            onPreviewAnimation(selectedAnimId, if (autoFaceEnabled) activeAngle.yawDeg else null)
        }
    }

    val selectedSpec = remember(selectedAnimId) {
        FullBodyAnimationCatalog.byId(selectedAnimId) ?: FullBodyAnimationCatalog.allAnimations.first()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SheetBg)
            .testTag("fullbody_animation_library_sheet")
    ) {
        // 1. Header: Character Badge + Name + Auto-Face Toggle + Live 3D Toggle + Close
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Character Avatar Badge
            Surface(
                shape = CircleShape,
                color = AccentBlue.copy(alpha = 0.2f),
                border = BorderStroke(1.5.dp, AccentBlue),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.AccessibilityNew,
                        contentDescription = "Selected Character",
                        tint = TextWhite,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = targetCharacterName ?: "3D Character",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = TextWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${FullBodyAnimationCatalog.allAnimations.size} Full-Body 3D Animations",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMutedStudio,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Close Button (48dp touch target)
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("fullbody_close_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Close Animations Library",
                    tint = TextMutedStudio
                )
            }
        }

        // 1b. Compact Preview Controls Row (spacious on 360dp phones without crowding title)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Auto-Face Angle Toggle (ON by default)
            Surface(
                onClick = { autoFaceEnabled = !autoFaceEnabled },
                shape = RoundedCornerShape(10.dp),
                color = if (autoFaceEnabled) AccentBlue.copy(alpha = 0.22f) else SurfacePill,
                border = BorderStroke(1.dp, if (autoFaceEnabled) AccentBlue else CardBorder),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("fullbody_auto_face_toggle")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Explore,
                        contentDescription = "Auto-Face Angle",
                        tint = if (autoFaceEnabled) AccentCyan else TextMutedStudio,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (autoFaceEnabled) "Face ${activeAngle.yawDeg.toInt()}°" else "Auto-Face Off",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (autoFaceEnabled) TextWhite else TextMutedStudio,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Live 3D Split Preview Toggle
            Surface(
                onClick = { onLivePreviewToggle(!livePreviewEnabled) },
                shape = RoundedCornerShape(10.dp),
                color = if (livePreviewEnabled) AccentCyan.copy(alpha = 0.2f) else SurfacePill,
                border = BorderStroke(1.dp, if (livePreviewEnabled) AccentCyan else CardBorder),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("fullbody_live_preview_toggle")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = "Live 3D Preview",
                        tint = if (livePreviewEnabled) AccentCyan else TextMutedStudio,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (livePreviewEnabled) "Live 3D On" else "Live 3D",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (livePreviewEnabled) TextWhite else TextMutedStudio,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            Text(
                text = "${filteredAnimations.size} clips",
                style = MaterialTheme.typography.labelSmall,
                color = TextMutedStudio,
                maxLines = 1,
                softWrap = false
            )
        }

        // 2. Search Bar
        Surface(
            color = CardBg,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(1.dp, CardBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp)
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
                    contentDescription = "Search Animations",
                    tint = TextMutedStudio,
                    modifier = Modifier.size(18.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search Animations...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextMutedStudio
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = TextWhite),
                        cursorBrush = SolidColor(AccentBlue),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("fullbody_search_input")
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
                            tint = TextMutedStudio,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // 3. 5 Viewing Angle Preview Tabs: FRONT | 3/4 FRONT | 3/4 BACK | BACK | SIDE
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PreviewAngleTab.entries.forEach { tab ->
                val isSelected = tab == activeAngle
                Surface(
                    onClick = { activeAngle = tab },
                    shape = RoundedCornerShape(9.dp),
                    color = if (isSelected) AccentBlue else SurfacePill,
                    border = BorderStroke(1.dp, if (isSelected) AccentBlue else CardBorder),
                    modifier = Modifier
                        .height(34.dp)
                        .testTag("fullbody_angle_${tab.name}")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                letterSpacing = 0.4.sp
                            ),
                            color = if (isSelected) TextWhite else TextMutedStudio,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // 4. Quick Category Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FullBodyCategory.entries.forEach { cat ->
                val isSelected = cat == activeCategory
                Surface(
                    onClick = { activeCategory = cat },
                    shape = RoundedCornerShape(16.dp),
                    color = if (isSelected) TextWhite else CardBg,
                    border = BorderStroke(1.dp, if (isSelected) TextWhite else CardBorder),
                    modifier = Modifier
                        .height(30.dp)
                        .testTag("fullbody_category_${cat.name}")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 11.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isSelected) SheetBg else TextMutedStudio,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color = CardBorder)

        // 5. 2-Column Live-Animated White Full-Body Silhouette Grid
        if (filteredAnimations.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "No animations match \"$searchQuery\"",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextMutedStudio
                    )
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        onClick = {
                            searchQuery = ""
                            activeCategory = FullBodyCategory.ALL
                        },
                        shape = RoundedCornerShape(8.dp),
                        color = SurfacePill,
                        border = BorderStroke(1.dp, CardBorder)
                    ) {
                        Text(
                            text = "Reset Filters",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextWhite,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .testTag("fullbody_animation_grid")
            ) {
                items(
                    items = filteredAnimations,
                    key = { it.id }
                ) { spec ->
                    val isSelected = spec.id == selectedAnimId
                    FullBodySilhouetteCard(
                        spec = spec,
                        isSelected = isSelected,
                        yawDegProvider = { animatedYawDeg },
                        timeSecProvider = { clockSec },
                        onClick = {
                            val faceAngle = if (autoFaceEnabled) activeAngle.yawDeg else null
                            if (!livePreviewEnabled) {
                                // True 1-Tap Apply directly onto the 3D character timeline
                                selectedAnimId = spec.id
                                onApplyAnimation(spec.id, faceAngle)
                            } else if (isSelected) {
                                // Second tap while previewing commits cleanly
                                onApplyAnimation(spec.id, faceAngle)
                            } else {
                                // Select & live-preview in 3D viewport above
                                selectedAnimId = spec.id
                            }
                        }
                    )
                }
            }
        }

        // 6. Sticky Bottom Action Bar (Commit CTA when Live Preview is ON, or clear 1-Tap hint + Apply when OFF)
        HorizontalDivider(color = CardBorder)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SheetBg)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = selectedSpec.name,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = TextWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (livePreviewEnabled) {
                        "Previewing live in 3D • ${activeAngle.label}"
                    } else {
                        "Tap any card for instant 1-tap apply"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMutedStudio,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = {
                    val faceAngle = if (autoFaceEnabled) activeAngle.yawDeg else null
                    onApplyAnimation(selectedSpec.id, faceAngle)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = TextWhite,
                    contentColor = SheetBg
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                modifier = Modifier
                    .height(44.dp)
                    .testTag("fullbody_apply_button")
            ) {
                Text(
                    text = "Apply",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FullBodySilhouetteCard(
    spec: FullBodyAnimationSpec,
    isSelected: Boolean,
    yawDegProvider: () -> Float,
    timeSecProvider: () -> Float,
    onClick: () -> Unit
) {
    // Reusable zero-allocation scratch buffers & Path pool scoped to this visible grid item
    val buffer = remember { FullBodySilhouetteProjector.SilhouetteBuffer() }
    val pathPool = remember { SilhouettePathPool() }
    val cycleDurationSec = remember(spec.defaultDurationFrames) {
        (spec.defaultDurationFrames.coerceAtLeast(24) / 30f)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardBg,
        border = BorderStroke(
            width = if (isSelected) 1.75.dp else 1.dp,
            color = if (isSelected) AccentBlue else CardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(154.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("fullbody_card_${spec.id}")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    val t = timeSecProvider()
                    val phase = if (spec.isLooping) {
                        (t / cycleDurationSec) % 1f
                    } else {
                        val totalCycle = cycleDurationSec + 0.60f
                        ((t % totalCycle) / cycleDurationSec).coerceIn(0f, 1f)
                    }
                    val yaw = yawDegProvider()
                    FullBodySilhouetteProjector.project(
                        animId = spec.id,
                        phase = phase,
                        timeSec = t,
                        viewYawDeg = yaw,
                        out = buffer
                    )
                    drawSculptedFullBodySilhouette(buffer, spec, pathPool)
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    text = spec.name,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                    ),
                    color = if (isSelected) TextWhite else Color(0xFFDDE3EC),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!spec.isLooping) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xAA0F172A),
                    border = BorderStroke(0.75.dp, AccentCyan.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "1-SHOT",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = AccentCyan,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.5.dp)
                    )
                }
            }

            if (isSelected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(AccentBlue),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected animation",
                        tint = TextWhite,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}
