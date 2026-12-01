package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.model.CullMode
import com.example.engine.model.MaterialData
import com.example.engine.model.PbrChannelSlot
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private data class QuickMaterialSwatch(
    val label: String,
    val baseColor: Long,
    val metallic: Float,
    val roughness: Float,
    val opacity: Float = 1f
)

private val DEFAULT_SWATCHES = listOf(
    QuickMaterialSwatch("Body", 0xFFD99F78, 0.02f, 0.52f),
    QuickMaterialSwatch("Hair", 0xFF1F1713, 0.08f, 0.42f),
    QuickMaterialSwatch("Eyes", 0xFF2B6CB0, 0.12f, 0.14f),
    QuickMaterialSwatch("Clothing", 0xFFDC2626, 0.04f, 0.72f),
    QuickMaterialSwatch("Gold", 0xFFF59E0B, 0.92f, 0.22f),
    QuickMaterialSwatch("Chrome", 0xFFE2E8F0, 0.96f, 0.10f),
    QuickMaterialSwatch("Glass", 0xFF67E8F9, 0.05f, 0.08f, opacity = 0.42f),
    QuickMaterialSwatch("Default", 0xFF6366F1, 0.15f, 0.45f)
)

private val COLOR_SWATCH_PALETTE = listOf(
    0xFFF8FAFC, 0xFF1E293B, 0xFFEF4444, 0xFFF59E0B, 0xFF22C55E,
    0xFF06B6D4, 0xFF6366F1, 0xFFA855F7, 0xFFEC4899, 0xFFD99F78
)

private enum class MatPropTab(val label: String) {
    COLOR("Color"),
    TEXTURE("Texture"),
    REFLECTION("Reflect"),
    TRANSPARENCY("Alpha"),
    MAPS("Norm/Refl"),
    ADVANCED("Blend/Cull")
}

@Composable
fun MaterialStripPanel(
    material: MaterialData,
    nodeName: String,
    onUpdateMaterial: (MaterialData) -> Unit,
    onPickTextureSlot: (PbrChannelSlot) -> Unit,
    onOpenMaterialLibrary: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf(MatPropTab.COLOR) }

    Surface(
        color = PanelNearBlack.copy(alpha = 0.95f),
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("material_strip_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // 1. Header + Spherical Material Preview Swatch Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Material • $nodeName",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp).testTag("material_strip_close")) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close Material Bar", tint = TextSecondary, modifier = Modifier.size(18.dp))
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // + New Material / Library Button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clickable(onClick = onOpenMaterialLibrary).testTag("material_swatch_new")
                ) {
                    Surface(
                        shape = CircleShape,
                        color = SurfaceElevated,
                        border = BorderStroke(1.dp, StudioCyan),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Add, contentDescription = "New Material", tint = StudioCyan, modifier = Modifier.size(22.dp))
                        }
                    }
                    Text("New", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }

                // Live Spherical PBR Swatch Previews
                DEFAULT_SWATCHES.forEach { sw ->
                    val isActive = material.baseColor == sw.baseColor &&
                        kotlin.math.abs(material.metallic - sw.metallic) < 0.08f
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .clickable {
                                onUpdateMaterial(
                                    material.copy(
                                        name = sw.label,
                                        baseColor = sw.baseColor,
                                        metallic = sw.metallic,
                                        roughness = sw.roughness,
                                        opacity = sw.opacity
                                    )
                                )
                            }
                            .testTag("material_swatch_${sw.label.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            SphericalPbrSwatch(
                                color = Color(sw.baseColor),
                                metallic = sw.metallic,
                                roughness = sw.roughness,
                                opacity = sw.opacity,
                                selected = isActive
                            )
                            if (isActive) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Active material",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = sw.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isActive) StudioCyan else TextSecondary
                        )
                    }
                }
            }

            HorizontalDivider(color = HairlineBorder)

            // 2. Property Selector Tabs (Color, Texture, Reflect, Alpha, Norm/Refl, Blend/Cull)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MatPropTab.entries.forEach { tab ->
                    val sel = activeTab == tab
                    Surface(
                        onClick = { activeTab = tab },
                        shape = RoundedCornerShape(8.dp),
                        color = if (sel) ElectricIndigo else SurfaceCard,
                        border = BorderStroke(1.dp, if (sel) StudioCyan else HairlineBorder),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(tab.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                        }
                    }
                }
            }

            // 3. Live OpenGL ES 3.0 PBR Property Controls
            when (activeTab) {
                MatPropTab.COLOR -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        COLOR_SWATCH_PALETTE.forEach { hex ->
                            val picked = material.baseColor == hex
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(hex))
                                    .clickable { onUpdateMaterial(material.copy(baseColor = hex)) },
                                contentAlignment = Alignment.Center
                            ) {
                                if (picked) {
                                    Icon(Icons.Rounded.Check, null, tint = if (hex == 0xFFF8FAFC) Color.Black else Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }

                MatPropTab.TEXTURE -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = { onPickTextureSlot(PbrChannelSlot.ALBEDO) },
                            shape = RoundedCornerShape(10.dp),
                            color = ElectricIndigo,
                            modifier = Modifier.height(40.dp).weight(1f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(Icons.Rounded.Image, null, tint = TextPrimary, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Pick Albedo Texture", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                            }
                        }
                        if (material.texturePath != null) {
                            Surface(
                                onClick = { onUpdateMaterial(material.copy(texturePath = null)) },
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceElevated,
                                border = BorderStroke(1.dp, HairlineBorder),
                                modifier = Modifier.height(40.dp)
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                    Text("Clear", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                }
                            }
                        }
                    }
                }

                MatPropTab.REFLECTION -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Metallic ${(material.metallic * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Slider(
                                value = material.metallic,
                                onValueChange = { onUpdateMaterial(material.copy(metallic = it)) },
                                colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = ElectricIndigo)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Roughness ${(material.roughness * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Slider(
                                value = material.roughness,
                                onValueChange = { onUpdateMaterial(material.copy(roughness = it.coerceAtLeast(0.04f))) },
                                colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = ElectricIndigo)
                            )
                        }
                    }
                }

                MatPropTab.TRANSPARENCY -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Opacity ${(material.opacity * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Slider(
                            value = material.opacity,
                            onValueChange = { onUpdateMaterial(material.copy(opacity = it)) },
                            modifier = Modifier.weight(1f),
                            colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = ElectricIndigo)
                        )
                    }
                }

                MatPropTab.MAPS -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            onClick = { onPickTextureSlot(PbrChannelSlot.NORMAL) },
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceElevated,
                            border = BorderStroke(1.dp, if (material.normalMapPath != null) StudioCyan else HairlineBorder),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    if (material.normalMapPath != null) "Normal ✓" else "Normal Map",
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
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    if (material.reflectionMapPath != null) "Reflection ✓" else "Reflection Map",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextPrimary
                                )
                            }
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
                            modifier = Modifier.height(36.dp).testTag("material_pixel_blend_toggle")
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
                                modifier = Modifier.height(36.dp).testTag("material_cull_${mode.name.lowercase()}")
                            ) {
                                Box(modifier = Modifier.padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                                    Text("Cull: ${mode.label}", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SphericalPbrSwatch(
    color: Color,
    metallic: Float,
    roughness: Float,
    opacity: Float,
    selected: Boolean
) {
    Canvas(modifier = Modifier.size(44.dp)) {
        val r = size.minDimension * 0.44f
        val center = Offset(size.width * 0.5f, size.height * 0.5f)
        val highlight = Offset(center.x - r * 0.34f, center.y - r * 0.36f)
        val specBoost = ((1f - roughness) * 0.7f + metallic * 0.3f).coerceIn(0.15f, 0.95f)
        val bright = Color(
            red = (color.red + (1f - color.red) * specBoost).coerceIn(0f, 1f),
            green = (color.green + (1f - color.green) * specBoost).coerceIn(0f, 1f),
            blue = (color.blue + (1f - color.blue) * specBoost).coerceIn(0f, 1f),
            alpha = opacity.coerceIn(0.35f, 1f)
        )
        val dark = Color(
            red = (color.red * 0.28f).coerceIn(0f, 1f),
            green = (color.green * 0.28f).coerceIn(0f, 1f),
            blue = (color.blue * 0.32f).coerceIn(0f, 1f),
            alpha = opacity.coerceIn(0.45f, 1f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(bright, color.copy(alpha = opacity.coerceIn(0.4f, 1f)), dark),
                center = highlight,
                radius = r * 1.65f
            ),
            radius = r,
            center = center
        )
        if (selected) {
            drawCircle(
                color = StudioCyan,
                radius = r + 3.5f,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f)
            )
        }
    }
}
