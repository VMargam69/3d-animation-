package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.model.AudioTrackData
import com.example.engine.model.ChromaKeyMode
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.NodeType
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.PhysicsBodyType
import com.example.engine.model.PivotMode
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.Text3DData
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun SkyEnvironmentSheet(
    config: SkyEnvironmentConfig,
    onSelectPreset: (SkyEnvironmentPreset) -> Unit,
    onUpdateConfig: (SkyEnvironmentConfig) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("sky_environment_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.WbSunny, null, tint = KeyframeAmber)
            Text("Sky, Sun & Atmospheric IBL", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        }
        SkyEnvironmentPreset.entries.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { preset ->
                    val active = config.preset == preset
                    Surface(
                        onClick = { onSelectPreset(preset) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (active) ElectricIndigo.copy(alpha = 0.28f) else SurfaceCard,
                        border = BorderStroke(1.dp, if (active) StudioCyan else HairlineBorder),
                        modifier = Modifier.weight(1f).height(52.dp).testTag("sky_preset_${preset.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .background(Color(preset.backdrop.horizonHex), RoundedCornerShape(6.dp))
                            )
                            Text(preset.label, style = MaterialTheme.typography.labelMedium, color = TextPrimary, maxLines = 1)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = HairlineBorder)
        Text("Sun Elevation: ${config.sunElevationDeg.toInt()}°", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Slider(
            value = config.sunElevationDeg,
            onValueChange = { onUpdateConfig(config.copy(sunElevationDeg = it)) },
            valueRange = 6f..85f,
            colors = SliderDefaults.colors(thumbColor = KeyframeAmber, activeTrackColor = ElectricIndigo)
        )
        Text("Sun Azimuth: ${config.sunAzimuthDeg.toInt()}°", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Slider(
            value = config.sunAzimuthDeg,
            onValueChange = { onUpdateConfig(config.copy(sunAzimuthDeg = it)) },
            valueRange = -180f..180f,
            colors = SliderDefaults.colors(thumbColor = KeyframeAmber, activeTrackColor = ElectricIndigo)
        )
        Text("Sun Bloom: ${(config.bloomStrength * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Slider(
            value = config.bloomStrength,
            onValueChange = { onUpdateConfig(config.copy(bloomStrength = it)) },
            valueRange = 0f..0.5f,
            colors = SliderDefaults.colors(thumbColor = StudioCyan, activeTrackColor = ElectricIndigo)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Atmospheric Horizon Fog", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(checked = config.fogEnabled, onCheckedChange = { onUpdateConfig(config.copy(fogEnabled = it)) })
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
fun Text3DToolSheet(
    selectedNode: SceneNode?,
    onAddText3D: (text: String, colorHex: Long, depth: Float, fontSize: Float, bold: Boolean) -> Unit,
    onUpdateSelectedText3D: (Text3DData, Long) -> Unit
) {
    val existing = selectedNode?.textData
    var textInput by remember(selectedNode?.id) { mutableStateOf(existing?.text ?: "YOUR TEXT") }
    var depth by remember(selectedNode?.id) { mutableFloatStateOf(existing?.depth ?: 0.24f) }
    var fontSize by remember(selectedNode?.id) { mutableFloatStateOf(existing?.fontSize ?: 0.65f) }
    var bold by remember(selectedNode?.id) { mutableStateOf(existing?.bold ?: true) }
    var colorHex by remember(selectedNode?.id) { mutableLongStateOf(selectedNode?.material?.baseColor ?: 0xFFF8FAFC) }

    val colors = listOf(0xFFF8FAFC, 0xFFFACC15, 0xFF38BDF8, 0xFFEF4444, 0xFF22C55E, 0xFFA855F7)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("text_3d_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            if (existing != null) "Edit Extruded 3D Text" else "Spawn Extruded 3D Text",
            style = MaterialTheme.typography.titleMedium,
            color = TextPrimary
        )
        OutlinedTextField(
            value = textInput,
            onValueChange = { textInput = it.take(28) },
            label = { Text("3D Text String") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("text_3d_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            colors.forEach { hex ->
                Surface(
                    onClick = { colorHex = hex },
                    shape = RoundedCornerShape(8.dp),
                    color = Color(hex),
                    border = BorderStroke(if (colorHex == hex) 2.dp else 1.dp, if (colorHex == hex) StudioCyan else HairlineBorder),
                    modifier = Modifier.size(34.dp)
                ) {}
            }
        }
        Text("Extrusion Depth: ${"%.2f".format(depth)}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Slider(value = depth, onValueChange = { depth = it }, valueRange = 0.06f..0.8f)
        Text("Font Size: ${"%.2f".format(fontSize)}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 0.3f..1.4f)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Bold Extrusion Weight", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(checked = bold, onCheckedChange = { bold = it })
        }
        Button(
            onClick = {
                if (existing != null) {
                    onUpdateSelectedText3D(Text3DData(textInput, depth, fontSize, 0.03f, bold), colorHex)
                } else {
                    onAddText3D(textInput, colorHex, depth, fontSize, bold)
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("text_3d_confirm_button")
        ) {
            Text(if (existing != null) "Update 3D Text" else "Spawn 3D Text in Scene")
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun MediaVfxSheet(
    selectedNode: SceneNode?,
    onPickImageOrVideo: () -> Unit,
    onAddProceduralVfx: (name: String, colorHex: Long) -> Unit,
    onUpdateMediaPlane: (MediaPlaneData) -> Unit
) {
    val activeMedia = selectedNode?.mediaPlane
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("media_vfx_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.MovieFilter, null, tint = StudioCyan)
            Text("Media / 3D VFX Planes", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        }
        Button(
            onClick = onPickImageOrVideo,
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("media_vfx_pick_button")
        ) {
            Text("Import Image or MP4 VFX Clip (Photo Picker)")
        }
        Text("Quick Offline Procedural VFX Planes", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(
                "Fire Aura" to 0xFFF97316,
                "Energy Glow" to 0xFF22D3EE,
                "Magic Ring" to 0xFFA855F7
            ).forEach { (label, hex) ->
                Surface(
                    onClick = { onAddProceduralVfx(label, hex) },
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, Color(hex).copy(alpha = 0.6f)),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(label, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                    }
                }
            }
        }
        if (activeMedia != null) {
            HorizontalDivider(color = HairlineBorder)
            Text("Selected Media Plane Settings", style = MaterialTheme.typography.labelMedium, color = StudioCyan)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                ChromaKeyMode.entries.forEach { mode ->
                    val sel = activeMedia.chromaKeyMode == mode
                    Surface(
                        onClick = { onUpdateMediaPlane(activeMedia.copy(chromaKeyMode = mode)) },
                        shape = RoundedCornerShape(8.dp),
                        color = if (sel) ElectricIndigo else SurfaceCard,
                        border = BorderStroke(1.dp, if (sel) StudioCyan else HairlineBorder),
                        modifier = Modifier.weight(1f).height(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(mode.label, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Billboard (Always Face Camera)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                Switch(
                    checked = activeMedia.billboard,
                    onCheckedChange = { onUpdateMediaPlane(activeMedia.copy(billboard = it)) }
                )
            }
            Text("Emissive Glow Boost: ${"%.1f".format(activeMedia.emissiveBoost)}x", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Slider(
                value = activeMedia.emissiveBoost,
                onValueChange = { onUpdateMediaPlane(activeMedia.copy(emissiveBoost = it)) },
                valueRange = 0.5f..2.5f
            )
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun AudioTrackSheet(
    audioTrack: AudioTrackData?,
    onImportAudio: () -> Unit,
    onUpdateAudio: (volume: Float?, muted: Boolean?, autoLipSync: Boolean?) -> Unit,
    onRemoveAudio: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("audio_track_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.AudioFile, null, tint = StudioCyan)
            Text("Timeline Audio & Lip-Sync", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        }
        Button(
            onClick = onImportAudio,
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("audio_import_button")
        ) {
            Text(if (audioTrack == null) "Import Offline MP3 / WAV / M4A" else "Replace Audio Track")
        }
        if (audioTrack != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceCard,
                border = BorderStroke(1.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "${audioTrack.displayName} (${audioTrack.durationMs / 1000}s)",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onUpdateAudio(null, !audioTrack.muted, null) }, modifier = Modifier.size(36.dp)) {
                            Icon(
                                if (audioTrack.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Mute audio",
                                tint = if (audioTrack.muted) DangerRed else StudioCyan
                            )
                        }
                        IconButton(onClick = onRemoveAudio, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Remove audio", tint = DangerRed)
                        }
                    }
                    // Waveform Peak Preview
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .background(CharcoalCanvas, RoundedCornerShape(8.dp))
                    ) {
                        val peaks = audioTrack.waveformPeaks
                        if (peaks.isNotEmpty()) {
                            val step = size.width / peaks.size.toFloat()
                            val midY = size.height * 0.5f
                            peaks.forEachIndexed { idx, amp ->
                                val x = idx * step + step * 0.5f
                                val h = (amp * size.height * 0.44f).coerceAtLeast(2f)
                                drawLine(
                                    color = if (audioTrack.muted) TextMuted else StudioCyan,
                                    start = Offset(x, midY - h),
                                    end = Offset(x, midY + h),
                                    strokeWidth = (step * 0.65f).coerceAtLeast(2f)
                                )
                            }
                        }
                    }
                    Text("Volume: ${(audioTrack.volume * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Slider(
                        value = audioTrack.volume,
                        onValueChange = { onUpdateAudio(it, null, null) }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Drive Character Auto Lip-Sync", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Switch(
                            checked = audioTrack.driveAutoLipSync,
                            onCheckedChange = { onUpdateAudio(null, null, it) }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun GroupAndPivotSheet(
    selectedNode: SceneNode?,
    multiSelectedCount: Int,
    onGroupSelected: (String) -> Unit,
    onUngroupSelected: () -> Unit,
    onRecenterPivot: (PivotMode) -> Unit
) {
    var groupName by remember { mutableStateOf("Scene Group") }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag("group_pivot_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Object Grouping & Pivot Point", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        OutlinedTextField(
            value = groupName,
            onValueChange = { groupName = it },
            label = { Text("New Group Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = { onGroupSelected(groupName) },
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                modifier = Modifier.weight(1f).height(46.dp)
            ) {
                Text("Group ($multiSelectedCount checked)")
            }
            if (selectedNode?.nodeType == NodeType.GROUP) {
                OutlinedButton(
                    onClick = onUngroupSelected,
                    modifier = Modifier.height(46.dp)
                ) {
                    Text("Ungroup", color = KeyframeAmber)
                }
            }
        }
        HorizontalDivider(color = HairlineBorder)
        Text("Recenter Pivot Point (${selectedNode?.name ?: "Select Object"})", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(PivotMode.CENTER, PivotMode.BOTTOM).forEach { mode ->
                Surface(
                    onClick = { onRecenterPivot(mode) },
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceElevated,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.weight(1f).height(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("Pivot: ${mode.label}", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun PhysicsToolSheet(
    selectedNode: SceneNode?,
    onUpdatePhysics: (PhysicsBodyData) -> Unit,
    onBakePhysics: () -> Unit
) {
    val cur = selectedNode?.physics ?: PhysicsBodyData()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("physics_tool_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.AutoFixHigh, null, tint = KeyframeAmber)
            Text("Rigid-Body Physics (${selectedNode?.name ?: "None"})", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Enable Physics Body", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Switch(
                checked = cur.enabled,
                onCheckedChange = { onUpdatePhysics(cur.copy(enabled = it)) }
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            PhysicsBodyType.entries.forEach { bType ->
                val sel = cur.bodyType == bType
                Surface(
                    onClick = { onUpdatePhysics(cur.copy(enabled = true, bodyType = bType)) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (sel) ElectricIndigo else SurfaceCard,
                    border = BorderStroke(1.dp, if (sel) StudioCyan else HairlineBorder),
                    modifier = Modifier.weight(1f).height(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(bType.label, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
        }
        Text("Mass: ${"%.1f".format(cur.mass)} kg", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Slider(value = cur.mass, onValueChange = { onUpdatePhysics(cur.copy(mass = it)) }, valueRange = 0.2f..20f)
        Text("Bounciness: ${(cur.bounciness * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Slider(value = cur.bounciness, onValueChange = { onUpdatePhysics(cur.copy(bounciness = it)) }, valueRange = 0f..0.95f)
        Text("Gravity Scale: ${"%.1f".format(cur.gravityScale)}x", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Slider(value = cur.gravityScale, onValueChange = { onUpdatePhysics(cur.copy(gravityScale = it)) }, valueRange = 0f..3f)

        Button(
            onClick = onBakePhysics,
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("physics_bake_button")
        ) {
            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Simulate & Bake to Timeline Keyframes")
        }
        Spacer(Modifier.height(10.dp))
    }
}
