package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlipToFront
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Texture
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PanelStyle
import com.example.data.SavedMaterialEntity
import com.example.engine.model.CullMode
import com.example.engine.model.MaterialData
import com.example.engine.model.PbrChannelSlot
import com.example.ui.components.StudioGlassSurface
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.io.File
import java.util.Locale

private data class QuickMaterialSwatch(
    val label: String,
    val baseColor: Long,
    val metallic: Float,
    val roughness: Float,
    val opacity: Float = 1f
)

private val DEFAULT_SWATCHES = listOf(
    QuickMaterialSwatch("Trousers", 0xFF4B2E2B, 0.03f, 0.74f),
    QuickMaterialSwatch("T-shirt", 0xFFE8ECF2, 0.02f, 0.68f),
    QuickMaterialSwatch("Sneakers", 0xFF3F3D66, 0.06f, 0.56f),
    QuickMaterialSwatch("Hoodie", 0xFFC8A165, 0.03f, 0.72f),
    QuickMaterialSwatch("Hair", 0xFF231814, 0.08f, 0.42f),
    QuickMaterialSwatch("Eyes", 0xFF2B6CB0, 0.12f, 0.14f),
    QuickMaterialSwatch("Body", 0xFFD99F78, 0.02f, 0.52f),
    QuickMaterialSwatch("Gold", 0xFFF59E0B, 0.92f, 0.22f),
    QuickMaterialSwatch("Chrome", 0xFFE2E8F0, 0.96f, 0.10f),
    QuickMaterialSwatch("Glass", 0xFF67E8F9, 0.05f, 0.08f, opacity = 0.42f),
    QuickMaterialSwatch("Default", 0xFF8B93A6, 0.08f, 0.48f)
)

private val COLOR_SWATCH_PALETTE = listOf(
    0xFFF8FAFC, 0xFFCBD5E1, 0xFF64748B, 0xFF1E293B, 0xFF090D16,
    0xFFEF4444, 0xFFF97316, 0xFFF59E0B, 0xFFEAB308, 0xFF84CC16,
    0xFF22C55E, 0xFF10B981, 0xFF06B6D4, 0xFF3B82F6, 0xFF6366F1,
    0xFFA855F7, 0xFFEC4899, 0xFFD99F78
)

private enum class MatPropTab(val label: String, val icon: ImageVector) {
    COLOR("Color", Icons.Rounded.ColorLens),
    TEXTURE("Texture", Icons.Rounded.Image),
    REFLECTION("Reflect", Icons.Rounded.AutoAwesome),
    TRANSPARENCY("Alpha", Icons.Rounded.Opacity),
    MAPS("Norm/Refl", Icons.Rounded.Texture),
    ADVANCED("Blend/Cull", Icons.Rounded.FlipToFront)
}

@Composable
fun MaterialStripPanel(
    material: MaterialData,
    nodeName: String,
    savedMaterials: List<SavedMaterialEntity> = emptyList(),
    sceneTexturePaths: List<String> = emptyList(),
    onUpdateMaterial: (MaterialData) -> Unit,
    onPickTextureSlot: (PbrChannelSlot) -> Unit,
    onApplyTexturePath: (String?) -> Unit = {},
    onApplySavedMaterial: (SavedMaterialEntity) -> Unit = {},
    onSaveNewMaterial: (String) -> Unit = {},
    onDeleteSavedMaterial: (String) -> Unit = {},
    onOpenMaterialLibrary: () -> Unit,
    onClose: () -> Unit,
    panelStyle: PanelStyle = PanelStyle.SOLID,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf<MatPropTab?>(null) }
    var showAdvancedColorPicker by remember { mutableStateOf(false) }
    var showReflectionGrid by remember { mutableStateOf(true) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf(material.name) }

    val reflectScore = remember(material.metallic, material.roughness) {
        ((1f - material.roughness) * 0.5f + material.metallic * 0.5f).coerceIn(0f, 1f)
    }

    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("material_strip_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            // 1. Compact Header Row (Material Name + Inline Rename + Library + Close)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${material.name} • $nodeName",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = {
                        nameDraft = material.name
                        showRenameDialog = true
                    },
                    shape = RoundedCornerShape(7.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.height(26.dp).testTag("material_rename_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = "Rename material", tint = TextSecondary, modifier = Modifier.size(12.dp))
                        Text("Rename", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextSecondary)
                    }
                }
                Surface(
                    onClick = onOpenMaterialLibrary,
                    shape = RoundedCornerShape(7.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.height(26.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(Icons.Rounded.Palette, contentDescription = "Material Library", tint = StudioCyan, modifier = Modifier.size(12.dp))
                        Text("Library", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = StudioCyan)
                    }
                }
            }

            // 2. Spherical Material Preview Swatch Strip (+ New square tile, Saved Room swatches, Built-in swatches with top-right checkbox)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Large Square (+) Save Current Material Tile
                Surface(
                    onClick = {
                        nameDraft = "Mat ${savedMaterials.size + 1}"
                        showSaveDialog = true
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier
                        .size(width = 56.dp, height = 64.dp)
                        .testTag("material_swatch_new")
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = "Save new material swatch", tint = TextPrimary, modifier = Modifier.size(26.dp))
                        Text("New", style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp), color = TextMuted)
                    }
                }

                // Saved Custom Room Materials
                savedMaterials.take(10).forEach { saved ->
                    val isActive = material.baseColor == saved.baseColorHex &&
                        kotlin.math.abs(material.metallic - saved.metallic) < 0.06f &&
                        kotlin.math.abs(material.roughness - saved.roughness) < 0.06f
                    MaterialSwatchCard(
                        label = saved.name,
                        color = Color(saved.baseColorHex),
                        metallic = saved.metallic,
                        roughness = saved.roughness,
                        opacity = saved.opacity,
                        isActive = isActive,
                        onClick = { onApplySavedMaterial(saved) },
                        testTag = "material_saved_swatch_${saved.id}"
                    )
                }

                // Built-in Spherical PBR Swatch Cards
                DEFAULT_SWATCHES.forEach { sw ->
                    val isActive = material.baseColor == sw.baseColor &&
                        kotlin.math.abs(material.metallic - sw.metallic) < 0.08f
                    MaterialSwatchCard(
                        label = sw.label,
                        color = Color(sw.baseColor),
                        metallic = sw.metallic,
                        roughness = sw.roughness,
                        opacity = sw.opacity,
                        isActive = isActive,
                        onClick = {
                            onUpdateMaterial(
                                material.copy(
                                    name = sw.label,
                                    baseColor = sw.baseColor,
                                    metallic = sw.metallic,
                                    roughness = sw.roughness,
                                    opacity = sw.opacity
                                )
                            )
                        },
                        testTag = "material_swatch_${sw.label.lowercase()}"
                    )
                }
            }

            // 3. Expandable Active Property Sub-Tray (opens on tap of Color/Texture/Reflect/Alpha/Maps, stays sleek when collapsed)
            if (activeTab != null) {
                HorizontalDivider(color = HairlineBorder)
                when (activeTab) {
                MatPropTab.COLOR -> {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Surface(
                                onClick = { showAdvancedColorPicker = !showAdvancedColorPicker },
                                shape = RoundedCornerShape(8.dp),
                                color = if (showAdvancedColorPicker) ElectricIndigo else SurfaceCard,
                                border = BorderStroke(1.dp, if (showAdvancedColorPicker) StudioCyan else HairlineBorder),
                                modifier = Modifier.height(34.dp).testTag("material_hsv_picker_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.Gradient, contentDescription = "HSV Picker", tint = TextPrimary, modifier = Modifier.size(15.dp))
                                    Text(if (showAdvancedColorPicker) "Hide HSV" else "HSV / Hex", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                }
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                COLOR_SWATCH_PALETTE.forEach { hex ->
                                    val picked = material.baseColor == hex
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(Color(hex))
                                            .border(
                                                width = if (picked) 2.dp else 1.dp,
                                                color = if (picked) StudioCyan else HairlineBorder,
                                                shape = CircleShape
                                            )
                                            .clickable { onUpdateMaterial(material.copy(baseColor = hex)) },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (picked) {
                                            Icon(
                                                Icons.Rounded.Check,
                                                null,
                                                tint = if (hex == 0xFFF8FAFC || hex == 0xFFCBD5E1 || hex == 0xFFEAB308) Color.Black else Color.White,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (showAdvancedColorPicker) {
                            HsvColorWheelBox(
                                currentHex = material.baseColor,
                                onColorPicked = { newHex -> onUpdateMaterial(material.copy(baseColor = newHex)) }
                            )
                        }
                    }
                }

                MatPropTab.TEXTURE -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                onClick = { onPickTextureSlot(PbrChannelSlot.ALBEDO) },
                                shape = RoundedCornerShape(10.dp),
                                color = ElectricIndigo,
                                modifier = Modifier.height(38.dp).weight(1f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(Icons.Rounded.Add, null, tint = TextPrimary, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Pick Texture", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                                }
                            }
                            Surface(
                                onClick = { onApplyTexturePath(null) },
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceElevated,
                                border = BorderStroke(1.dp, HairlineBorder),
                                modifier = Modifier.height(38.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Rounded.Block, null, tint = TextSecondary, modifier = Modifier.size(15.dp))
                                    Text("None", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                            }
                        }

                        // 1-tap reuse of textures already used in the scene
                        if (sceneTexturePaths.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Scene:", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                sceneTexturePaths.forEach { path ->
                                    val active = material.texturePath == path
                                    val fileName = remember(path) { File(path).name.take(14) }
                                    Surface(
                                        onClick = { onApplyTexturePath(path) },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (active) StudioCyan.copy(alpha = 0.2f) else SurfaceCard,
                                        border = BorderStroke(1.dp, if (active) StudioCyan else HairlineBorder),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(Icons.Rounded.Image, null, tint = if (active) StudioCyan else TextSecondary, modifier = Modifier.size(13.dp))
                                            Text(fileName, style = MaterialTheme.typography.labelSmall, color = TextPrimary, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                MatPropTab.REFLECTION -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Metal ${(material.metallic * 100).toInt()}% • Rough ${(material.roughness * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = StudioCyan
                            )
                            Surface(
                                onClick = { showReflectionGrid = !showReflectionGrid },
                                shape = RoundedCornerShape(7.dp),
                                color = SurfaceCard,
                                border = BorderStroke(1.dp, HairlineBorder),
                                modifier = Modifier.height(26.dp).testTag("material_reflection_grid_toggle")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        if (showReflectionGrid) Icons.Rounded.Tune else Icons.Rounded.GridOn,
                                        null,
                                        tint = TextSecondary,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(if (showReflectionGrid) "Sliders" else "5×5 Grid", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextSecondary)
                                }
                            }
                        }

                        if (showReflectionGrid) {
                            // Interactive 5x5 Visual Material Sphere Grid (Metallic rows × Roughness columns)
                            ReflectionSphereMatrix(
                                baseColor = Color(material.baseColor),
                                currentMetallic = material.metallic,
                                currentRoughness = material.roughness,
                                onSelect = { m, r ->
                                    onUpdateMaterial(material.copy(metallic = m, roughness = r))
                                }
                            )
                        } else {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                StudioProSlider(
                                    label = "Metallic",
                                    value = material.metallic,
                                    valueRange = 0f..1f,
                                    onValueChange = { onUpdateMaterial(material.copy(metallic = it)) },
                                    accentColor = StudioSliderAccents.MaterialVfx,
                                    valueText = "${(material.metallic * 100).toInt()}%",
                                    defaultValue = 0f
                                )
                                StudioProSlider(
                                    label = "Roughness",
                                    value = material.roughness,
                                    valueRange = 0.04f..1f,
                                    onValueChange = { onUpdateMaterial(material.copy(roughness = it.coerceAtLeast(0.04f))) },
                                    accentColor = StudioSliderAccents.MaterialVfx,
                                    valueText = "${(material.roughness * 100).toInt()}%",
                                    defaultValue = 0.45f
                                )
                            }
                        }
                    }
                }

                MatPropTab.TRANSPARENCY -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StudioProSlider(
                            label = "Opacity",
                            value = material.opacity,
                            valueRange = 0f..1f,
                            onValueChange = { onUpdateMaterial(material.copy(opacity = it)) },
                            accentColor = StudioSliderAccents.MaterialVfx,
                            valueText = "${(material.opacity * 100).toInt()}%",
                            defaultValue = 1f
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1f to "100%", 0.75f to "75%", 0.5f to "50%", 0.25f to "25%").forEach { (op, lbl) ->
                                Surface(
                                    onClick = { onUpdateMaterial(material.copy(opacity = op)) },
                                    shape = RoundedCornerShape(7.dp),
                                    color = if (kotlin.math.abs(material.opacity - op) < 0.05f) ElectricIndigo else SurfaceCard,
                                    border = BorderStroke(1.dp, HairlineBorder),
                                    modifier = Modifier.weight(1f).height(28.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(lbl, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                    }
                                }
                            }
                        }
                    }
                }

                MatPropTab.MAPS -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                onClick = { onPickTextureSlot(PbrChannelSlot.NORMAL) },
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceElevated,
                                border = BorderStroke(1.dp, if (material.normalMapPath != null) StudioCyan else HairlineBorder),
                                modifier = Modifier.weight(1f).height(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        if (material.normalMapPath != null) "Normal ✓" else "+ Normal Map",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary
                                    )
                                }
                            }
                            Surface(
                                onClick = { onPickTextureSlot(PbrChannelSlot.REFLECTION) },
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceElevated,
                                border = BorderStroke(1.dp, if (material.reflectionMapPath != null) StudioCyan else HairlineBorder),
                                modifier = Modifier.weight(1f).height(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        if (material.reflectionMapPath != null) "Refl Map ✓" else "+ Reflection Map",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                        if (material.normalMapPath != null) {
                            StudioProSlider(
                                label = "Normal",
                                value = material.normalStrength,
                                valueRange = 0f..2f,
                                onValueChange = { onUpdateMaterial(material.copy(normalStrength = it)) },
                                accentColor = StudioSliderAccents.MaterialVfx,
                                defaultValue = 1f
                            )
                        }
                    }
                }

                MatPropTab.ADVANCED -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { onUpdateMaterial(material.copy(pixelBlend = !material.pixelBlend)) },
                            shape = RoundedCornerShape(8.dp),
                            color = if (material.pixelBlend) ElectricIndigo else SurfaceCard,
                            border = BorderStroke(1.dp, if (material.pixelBlend) StudioCyan else HairlineBorder),
                            modifier = Modifier.height(34.dp).testTag("material_pixel_blend_toggle")
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Pixel Blend: ${if (material.pixelBlend) "True" else "False"}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary
                                )
                            }
                        }
                        CullMode.entries.forEach { mode ->
                            val sel = material.cullMode == mode
                            Surface(
                                onClick = { onUpdateMaterial(material.copy(cullMode = mode)) },
                                shape = RoundedCornerShape(8.dp),
                                color = if (sel) ElectricIndigo else SurfaceCard,
                                border = BorderStroke(1.dp, if (sel) StudioCyan else HairlineBorder),
                                modifier = Modifier.height(34.dp).testTag("material_cull_${mode.name.lowercase()}")
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                                    Text("Cull: ${mode.label}", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                }
                            }
                        }
                    }
                }
                else -> Unit
                }
            }

            HorizontalDivider(color = HairlineBorder)

            // 4. Bottom Live-Value Property Dock (< Back, Color, Texture, Reflection, Transparency, Normal, Refl Map, Pixel Blend, Cull)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // < Back / Exit Material Strip button
                Surface(
                    onClick = onClose,
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.size(width = 44.dp, height = 48.dp).testTag("material_strip_close")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.ChevronLeft, contentDescription = "Close Material Bar", tint = TextPrimary, modifier = Modifier.size(22.dp))
                    }
                }

                // Color live swatch tile
                MaterialLivePropTile(
                    label = "Color",
                    active = activeTab == MatPropTab.COLOR,
                    onClick = { activeTab = if (activeTab == MatPropTab.COLOR) null else MatPropTab.COLOR },
                    testTag = "material_tab_color"
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color(material.baseColor))
                            .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape)
                    )
                }

                // Texture live indicator tile
                MaterialLivePropTile(
                    label = "Texture",
                    active = activeTab == MatPropTab.TEXTURE,
                    onClick = { activeTab = if (activeTab == MatPropTab.TEXTURE) null else MatPropTab.TEXTURE },
                    testTag = "material_tab_texture"
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (material.texturePath != null) StudioCyan.copy(alpha = 0.35f) else SurfaceElevated)
                            .border(1.dp, if (material.texturePath != null) StudioCyan else HairlineBorder, RoundedCornerShape(5.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Image,
                            contentDescription = null,
                            tint = if (material.texturePath != null) StudioCyan else TextMuted,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }

                // Reflection live numeric value tile
                MaterialLivePropTile(
                    label = "Reflection",
                    active = activeTab == MatPropTab.REFLECTION,
                    onClick = { activeTab = if (activeTab == MatPropTab.REFLECTION) null else MatPropTab.REFLECTION },
                    testTag = "material_tab_reflection"
                ) {
                    Text(
                        text = if (reflectScore < 0.05f) "0" else String.format(Locale.US, "%.1f", reflectScore),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily, fontSize = 13.sp),
                        color = if (activeTab == MatPropTab.REFLECTION) TextPrimary else StudioCyan
                    )
                }

                // Transparency / Opacity live numeric value tile
                MaterialLivePropTile(
                    label = "Alpha",
                    active = activeTab == MatPropTab.TRANSPARENCY,
                    onClick = { activeTab = if (activeTab == MatPropTab.TRANSPARENCY) null else MatPropTab.TRANSPARENCY },
                    testTag = "material_tab_transparency"
                ) {
                    Text(
                        text = if (material.opacity >= 0.99f) "1" else String.format(Locale.US, "%.1f", material.opacity),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily, fontSize = 13.sp),
                        color = if (activeTab == MatPropTab.TRANSPARENCY) TextPrimary else TextPrimary
                    )
                }

                // Normal & Reflection Maps tile
                MaterialLivePropTile(
                    label = "Norm/Refl",
                    active = activeTab == MatPropTab.MAPS,
                    onClick = { activeTab = if (activeTab == MatPropTab.MAPS) null else MatPropTab.MAPS },
                    testTag = "material_tab_maps"
                ) {
                    val hasMaps = material.normalMapPath != null || material.reflectionMapPath != null
                    Icon(
                        Icons.Rounded.Texture,
                        contentDescription = null,
                        tint = if (hasMaps) StudioCyan else TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Pixel Blend direct 1-tap toggle (shows live True / False like reference)
                MaterialLivePropTile(
                    label = "Pixel Blend",
                    active = activeTab == MatPropTab.ADVANCED,
                    onClick = { onUpdateMaterial(material.copy(pixelBlend = !material.pixelBlend)) },
                    testTag = "material_pixel_blend_toggle"
                ) {
                    Text(
                        text = if (material.pixelBlend) "True" else "False",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        color = if (material.pixelBlend) StudioCyan else TextMuted
                    )
                }

                // Face Cull direct 1-tap cycle (shows live Auto / Back / Front / None like reference)
                MaterialLivePropTile(
                    label = "Cull",
                    active = false,
                    onClick = {
                        val next = CullMode.entries[(material.cullMode.ordinal + 1) % CullMode.entries.size]
                        onUpdateMaterial(material.copy(cullMode = next))
                    },
                    testTag = "material_cull_cycle_tile"
                ) {
                    Text(
                        text = material.cullMode.label,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                        color = TextPrimary
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            containerColor = SurfaceElevated,
            title = { Text("Save Material Swatch", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    singleLine = true,
                    label = { Text("Material name") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = nameDraft.isNotBlank(),
                    onClick = {
                        val clean = nameDraft.trim()
                        if (clean.isNotEmpty()) {
                            onSaveNewMaterial(clean)
                        }
                        showSaveDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }

    if (showRenameDialog) {
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            containerColor = SurfaceElevated,
            title = { Text("Rename Material", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = nameDraft,
                    onValueChange = { nameDraft = it },
                    singleLine = true,
                    label = { Text("Material name") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = nameDraft.isNotBlank(),
                    onClick = {
                        val clean = nameDraft.trim()
                        if (clean.isNotEmpty()) {
                            onUpdateMaterial(material.copy(name = clean))
                        }
                        showRenameDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo)
                ) { Text("Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}

/**
 * Interactive 2D Saturation-Value gradient picker + rainbow Hue slider + editable Hex field.
 */
@Composable
private fun HsvColorWheelBox(
    currentHex: Long,
    onColorPicked: (Long) -> Unit
) {
    val hsvInit = remember(currentHex) {
        val arr = FloatArray(3)
        android.graphics.Color.colorToHSV(Color(currentHex).toArgb(), arr)
        arr
    }
    var hue by remember { mutableFloatStateOf(hsvInit[0]) }
    var sat by remember { mutableFloatStateOf(hsvInit[1]) }
    var value by remember { mutableFloatStateOf(hsvInit[2]) }
    var hexText by remember(currentHex) {
        mutableStateOf(String.format(Locale.US, "#%06X", (currentHex and 0xFFFFFFL)))
    }

    LaunchedEffect(currentHex) {
        val arr = FloatArray(3)
        android.graphics.Color.colorToHSV(Color(currentHex).toArgb(), arr)
        hue = arr[0]
        sat = arr[1]
        value = arr[2]
    }

    fun emitHsv(h: Float, s: Float, v: Float) {
        hue = h.coerceIn(0f, 360f)
        sat = s.coerceIn(0f, 1f)
        value = v.coerceIn(0f, 1f)
        val argb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
        val hexLong = (0xFF000000L or (argb.toLong() and 0xFFFFFFL))
        onColorPicked(hexLong)
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // 2D Saturation (X) x Value (Y) Gradient Box
        val pureHueColor = remember(hue) {
            Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(92.dp)
                .clip(RoundedCornerShape(10.dp))
                .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val s = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = (1f - offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        emitHsv(hue, s, v)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val s = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        val v = (1f - change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                        emitHsv(hue, s, v)
                    }
                }
                .testTag("hsv_sv_gradient_box")
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .drawWithCache {
                        val hBrush = Brush.horizontalGradient(listOf(Color.White, pureHueColor))
                        val vBrush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black))
                        val outerStroke = Stroke(width = 3f)
                        val innerStroke = Stroke(width = 1.5f)
                        onDrawBehind {
                            drawRect(brush = hBrush)
                            drawRect(brush = vBrush)
                            val cx = sat * size.width
                            val cy = (1f - value) * size.height
                            drawCircle(color = Color.White, radius = 9f, center = Offset(cx, cy), style = outerStroke)
                            drawCircle(color = Color.Black, radius = 6f, center = Offset(cx, cy), style = innerStroke)
                        }
                    }
            )
        }

        // Rainbow Hue Bar + Hex Input
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(26.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .border(1.dp, HairlineBorder, RoundedCornerShape(999.dp))
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val h = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * 360f
                            emitHsv(h, sat, value)
                        }
                    }
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ ->
                            change.consume()
                            val h = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * 360f
                            emitHsv(h, sat, value)
                        }
                    }
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .drawWithCache {
                            val rainbowBrush = Brush.horizontalGradient(
                                listOf(
                                    Color(0xFFFF0000),
                                    Color(0xFFFFFF00),
                                    Color(0xFF00FF00),
                                    Color(0xFF00FFFF),
                                    Color(0xFF0000FF),
                                    Color(0xFFFF00FF),
                                    Color(0xFFFF0000)
                                )
                            )
                            val ringStroke = Stroke(width = 3f)
                            onDrawBehind {
                                drawRect(brush = rainbowBrush)
                                val hx = (hue / 360f).coerceIn(0f, 1f) * size.width
                                drawCircle(color = Color.White, radius = 10f, center = Offset(hx, size.height * 0.5f), style = ringStroke)
                            }
                        }
                )
            }

            OutlinedTextField(
                value = hexText,
                onValueChange = { raw ->
                    hexText = raw.take(7)
                    val clean = raw.removePrefix("#").trim()
                    if (clean.length == 6) {
                        clean.toLongOrNull(16)?.let { rgb ->
                            onColorPicked(0xFF000000L or rgb)
                        }
                    }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily, color = TextPrimary),
                modifier = Modifier.width(96.dp).height(46.dp)
            )
        }
    }
}

/**
 * Interactive 5x5 Visual Material Sphere Grid mapping Metallic (rows) x Roughness (cols).
 */
@Composable
private fun ReflectionSphereMatrix(
    baseColor: Color,
    currentMetallic: Float,
    currentRoughness: Float,
    onSelect: (metallic: Float, roughness: Float) -> Unit
) {
    val metallicLevels = remember { listOf(0.0f, 0.25f, 0.5f, 0.78f, 1.0f) }
    val roughnessLevels = remember { listOf(0.08f, 0.25f, 0.45f, 0.70f, 0.95f) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("material_reflection_sphere_grid"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        metallicLevels.forEachIndexed { rIdx, metal ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                roughnessLevels.forEachIndexed { cIdx, rough ->
                    val isNear = kotlin.math.abs(currentMetallic - metal) < 0.14f &&
                        kotlin.math.abs(currentRoughness - rough) < 0.14f
                    Box(
                        modifier = Modifier
                            .clickable { onSelect(metal, rough) }
                            .padding(2.dp)
                            .testTag("refl_cell_${rIdx}_$cIdx"),
                        contentAlignment = Alignment.Center
                    ) {
                        SphericalPbrSwatch(
                            color = baseColor,
                            metallic = metal,
                            roughness = rough,
                            opacity = 1f,
                            selected = isNear,
                            sizeDp = 30
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MaterialSwatchCard(
    label: String,
    color: Color,
    metallic: Float,
    roughness: Float,
    opacity: Float,
    isActive: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (isActive) ElectricIndigo.copy(alpha = 0.22f) else SurfaceCard,
        border = BorderStroke(1.dp, if (isActive) StudioCyan else HairlineBorder),
        modifier = Modifier
            .width(62.dp)
            .height(64.dp)
            .testTag(testTag)
    ) {
        Box(modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) {
            // Top-right mini checkbox indicator matching pro studio material bar
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(13.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (isActive) StudioCyan else Color.Transparent)
                    .border(1.dp, if (isActive) StudioCyan else TextMuted.copy(alpha = 0.7f), RoundedCornerShape(3.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (isActive) {
                    Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.Black, modifier = Modifier.size(10.dp))
                }
            }
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                SphericalPbrSwatch(
                    color = color,
                    metallic = metallic,
                    roughness = roughness,
                    opacity = opacity,
                    selected = false,
                    sizeDp = 36
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                    color = if (isActive) StudioCyan else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun MaterialLivePropTile(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
    valueContent: @Composable () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) ElectricIndigo else SurfaceCard,
        border = BorderStroke(1.dp, if (active) StudioCyan else HairlineBorder),
        modifier = Modifier
            .height(48.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(modifier = Modifier.height(21.dp), contentAlignment = Alignment.Center) {
                valueContent()
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                color = if (active) TextPrimary else TextSecondary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
internal fun SphericalPbrSwatch(
    color: Color,
    metallic: Float,
    roughness: Float,
    opacity: Float,
    selected: Boolean,
    sizeDp: Int = 42
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .drawWithCache {
                val r = size.minDimension * 0.44f
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val highlight = Offset(center.x - r * 0.34f, center.y - r * 0.36f)
                val specBoost = ((1f - roughness) * 0.72f + metallic * 0.28f).coerceIn(0.12f, 0.96f)
                val bright = Color(
                    red = (color.red + (1f - color.red) * specBoost).coerceIn(0f, 1f),
                    green = (color.green + (1f - color.green) * specBoost).coerceIn(0f, 1f),
                    blue = (color.blue + (1f - color.blue) * specBoost).coerceIn(0f, 1f),
                    alpha = opacity.coerceIn(0.35f, 1f)
                )
                val dark = Color(
                    red = (color.red * (0.34f - metallic * 0.14f)).coerceIn(0f, 1f),
                    green = (color.green * (0.34f - metallic * 0.14f)).coerceIn(0f, 1f),
                    blue = (color.blue * (0.38f - metallic * 0.12f)).coerceIn(0f, 1f),
                    alpha = opacity.coerceIn(0.45f, 1f)
                )
                val sphereBrush = Brush.radialGradient(
                    colors = listOf(bright, color.copy(alpha = opacity.coerceIn(0.4f, 1f)), dark),
                    center = highlight,
                    radius = r * (1.25f + roughness * 0.75f)
                )
                val specColor = if (roughness < 0.38f) {
                    Color.White.copy(alpha = ((0.42f - roughness) * 2.0f).coerceIn(0.15f, 0.85f))
                } else {
                    Color.Transparent
                }
                val specRadius = r * (0.14f + roughness * 0.16f)
                val selectedStroke = Stroke(width = 2.8f)
                onDrawBehind {
                    drawCircle(
                        brush = sphereBrush,
                        radius = r,
                        center = center
                    )
                    // Sharp specular pinpoint on glossy/metallic materials
                    if (roughness < 0.38f) {
                        drawCircle(
                            color = specColor,
                            radius = specRadius,
                            center = highlight
                        )
                    }
                    if (selected) {
                        drawCircle(
                            color = StudioCyan,
                            radius = r + 3.2f,
                            center = center,
                            style = selectedStroke
                        )
                    }
                }
            }
    )
}
