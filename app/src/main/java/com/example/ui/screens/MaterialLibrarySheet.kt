package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.SavedMaterialEntity
import com.example.ui.components.StudioFilterChip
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
import java.util.Locale

private val MaterialLibraryCategories = listOf(
    "All", "Custom", "Skin", "Metals", "Fabrics", "Organic", "Sci-Fi", "Glass & FX"
)

private val SaveMaterialCategories = listOf(
    "Custom", "Skin", "Metals", "Fabrics", "Organic", "Sci-Fi", "Glass & FX"
)

@Composable
fun MaterialLibrarySheet(
    materials: List<SavedMaterialEntity>,
    selectedNodeName: String?,
    onApplyMaterial: (SavedMaterialEntity) -> Unit,
    onSaveCurrentMaterial: (name: String, category: String) -> Unit,
    onDeleteMaterial: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showSaveForm by remember { mutableStateOf(false) }
    var newMatName by remember { mutableStateOf("") }
    var newMatCategory by remember { mutableStateOf("Custom") }

    val filtered = remember(materials, searchQuery, selectedCategory) {
        materials.filter { mat ->
            val catOk = selectedCategory == "All" ||
                (selectedCategory == "Custom" && !mat.isBuiltIn) ||
                mat.category.equals(selectedCategory, ignoreCase = true)
            val queryOk = searchQuery.isBlank() ||
                mat.name.contains(searchQuery.trim(), ignoreCase = true) ||
                mat.category.contains(searchQuery.trim(), ignoreCase = true) ||
                mat.shaderStyle.contains(searchQuery.trim(), ignoreCase = true)
            catOk && queryOk
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(560.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("material_library_sheet"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Palette, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(22.dp))
                Column {
                    Text("PBR Material & Shader Library", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        text = if (selectedNodeName != null) "Target: $selectedNodeName • ${materials.size} shaders"
                        else "Select a 3D object to apply materials",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            OutlinedButton(
                onClick = { showSaveForm = !showSaveForm },
                border = BorderStroke(1.dp, StudioCyan),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(36.dp).testTag("material_library_toggle_save_button")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(if (showSaveForm) "Hide" else "Save Mat", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
        }

        // Collapsible Save Current Material Form
        if (showSaveForm) {
            Surface(
                color = SurfaceCard,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, ElectricIndigo.copy(alpha = 0.65f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Save Current PBR Material (Albedo, Metallic, Roughness, Normal & Shader)",
                        style = MaterialTheme.typography.labelMedium,
                        color = StudioCyan
                    )
                    OutlinedTextField(
                        value = newMatName,
                        onValueChange = { newMatName = it },
                        singleLine = true,
                        label = { Text("Material Name") },
                        placeholder = { Text(selectedNodeName?.let { "$it Shader" } ?: "My Custom PBR") },
                        modifier = Modifier.fillMaxWidth().testTag("save_material_name_input")
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(SaveMaterialCategories) { cat ->
                            StudioFilterChip(
                                label = cat,
                                selected = newMatCategory == cat,
                                onClick = { newMatCategory = cat },
                                accentColor = ElectricIndigo
                            )
                        }
                    }
                    Button(
                        onClick = {
                            onSaveCurrentMaterial(newMatName, newMatCategory)
                            newMatName = ""
                            showSaveForm = false
                        },
                        modifier = Modifier.fillMaxWidth().height(40.dp).testTag("confirm_save_material_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save to Offline Library")
                    }
                }
            }
        }

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = "Search materials", tint = TextMuted) },
            placeholder = { Text("Search shaders, metals, skin, glass...") },
            modifier = Modifier.fillMaxWidth().testTag("material_library_search_input")
        )

        // Category Filter Row
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(MaterialLibraryCategories) { cat ->
                StudioFilterChip(
                    label = cat,
                    selected = selectedCategory == cat,
                    onClick = { selectedCategory = cat },
                    accentColor = if (cat == "Custom") KeyframeAmber else StudioCyan,
                    modifier = Modifier.testTag("mat_cat_$cat")
                )
            }
        }

        HorizontalDivider(color = HairlineBorder)

        // 2-Column PBR Material Cards Grid
        if (filtered.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "No materials match \"$searchQuery\". Save your own PBR material above!",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 12.dp)
            ) {
                items(filtered.chunked(2)) { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { entity ->
                            MaterialLibraryCard(
                                entity = entity,
                                onApply = { onApplyMaterial(entity) },
                                onDelete = if (!entity.isBuiltIn) {
                                    { onDeleteMaterial(entity.id) }
                                } else null,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (pair.size == 1) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialLibraryCard(
    entity: SavedMaterialEntity,
    onApply: () -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SurfaceCard,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier.testTag("material_card_${entity.id}")
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PbrSphereSwatch(entity = entity, modifier = Modifier.size(44.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Surface(
                        color = when (entity.shaderStyle) {
                            "TOON" -> KeyframeAmber.copy(alpha = 0.2f)
                            "SKIN_SSS" -> Color(0xFFF97316).copy(alpha = 0.2f)
                            "EMISSIVE" -> StudioCyan.copy(alpha = 0.2f)
                            else -> ElectricIndigo.copy(alpha = 0.22f)
                        },
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = entity.shaderStyle,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = when (entity.shaderStyle) {
                                "TOON" -> KeyframeAmber
                                "SKIN_SSS" -> Color(0xFFFDBA74)
                                "EMISSIVE" -> StudioCyan
                                else -> TextPrimary
                            },
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                    if (onDelete != null) {
                        IconButton(onClick = onDelete, modifier = Modifier.size(24.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete material", tint = DangerRed, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Text(
                text = entity.name,
                style = MaterialTheme.typography.labelLarge,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Text(
                text = String.format(
                    Locale.US,
                    "%s • R:%.2f M:%.2f",
                    entity.category,
                    entity.roughness,
                    entity.metallic
                ),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            // Active PBR map channel indicators
            val mapBadges = buildList {
                if (entity.albedoMapPath != null || entity.skinPreset != null) add("ALB")
                if (entity.metallicMapPath != null) add("MET")
                if (entity.roughnessMapPath != null) add("RGH")
                if (entity.normalMapPath != null || entity.skinPreset != null) add("NRM")
                if (entity.opacity < 0.99f) add("OP:${(entity.opacity * 100).toInt()}%")
            }
            if (mapBadges.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    mapBadges.take(4).forEach { badge ->
                        Surface(
                            color = CharcoalCanvas,
                            shape = RoundedCornerShape(4.dp),
                            border = BorderStroke(0.5.dp, HairlineBorder)
                        ) {
                            Text(
                                text = badge,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = StudioCyan,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
            }

            Button(
                onClick = onApply,
                modifier = Modifier.fillMaxWidth().height(34.dp).testTag("apply_material_${entity.id}"),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
            ) {
                Text("Apply", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun PbrSphereSwatch(
    entity: SavedMaterialEntity,
    modifier: Modifier = Modifier
) {
    val base = Color(entity.baseColorHex)
    val emission = Color(entity.emissionColorHex)
    val specTint = Color(
        red = base.red * entity.metallic + (1f - entity.metallic),
        green = base.green * entity.metallic + (1f - entity.metallic),
        blue = base.blue * entity.metallic + (1f - entity.metallic),
        alpha = (1f - entity.roughness * 0.72f).coerceIn(0.18f, 0.95f)
    )
    val darkShadow = Color(
        red = (base.red * 0.16f + entity.subsurface * 0.16f).coerceIn(0f, 1f),
        green = (base.green * 0.14f + entity.subsurface * 0.06f).coerceIn(0f, 1f),
        blue = (base.blue * 0.18f + entity.subsurface * 0.04f).coerceIn(0f, 1f),
        alpha = entity.opacity.coerceIn(0.28f, 1f)
    )

    Box(
        modifier = modifier.drawWithCache {
            val radius = size.minDimension * 0.48f
            val center = Offset(size.width / 2f, size.height / 2f)
            val highlightCenter = Offset(center.x - radius * 0.34f, center.y - radius * 0.34f)
            val sphereBrush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to specTint,
                    (0.22f + entity.roughness * 0.25f).coerceIn(0.18f, 0.55f) to base.copy(alpha = entity.opacity.coerceIn(0.32f, 1f)),
                    1.0f to darkShadow
                ),
                center = highlightCenter,
                radius = radius * 1.45f
            )
            val emissionStroke = Stroke(width = 3f)
            val subtleRimStroke = Stroke(width = 1.2f)
            val emissionColor = emission.copy(alpha = (entity.emissionStrength * 0.55f).coerceIn(0.25f, 0.85f))
            val subtleRimColor = Color.White.copy(alpha = 0.14f)

            onDrawBehind {
                // Subtle dark backdrop ring so transparent glass materials show cleanly
                if (entity.opacity < 0.98f) {
                    drawCircle(color = PanelNearBlack, radius = radius, center = center)
                    drawLine(
                        color = HairlineBorder,
                        start = Offset(center.x - radius * 0.6f, center.y - radius * 0.6f),
                        end = Offset(center.x + radius * 0.6f, center.y + radius * 0.6f),
                        strokeWidth = 2f
                    )
                    drawLine(
                        color = HairlineBorder,
                        start = Offset(center.x + radius * 0.6f, center.y - radius * 0.6f),
                        end = Offset(center.x - radius * 0.6f, center.y + radius * 0.6f),
                        strokeWidth = 2f
                    )
                }

                // Lit sphere gradient
                drawCircle(
                    brush = sphereBrush,
                    radius = radius,
                    center = center
                )

                // Emission rim glow
                if (entity.emissionStrength > 0.05f) {
                    drawCircle(
                        color = emissionColor,
                        radius = radius,
                        center = center,
                        style = emissionStroke
                    )
                } else {
                    drawCircle(
                        color = subtleRimColor,
                        radius = radius,
                        center = center,
                        style = subtleRimStroke
                    )
                }
            }
        }
    )
}
