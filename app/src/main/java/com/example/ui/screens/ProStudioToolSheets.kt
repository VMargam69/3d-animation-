package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Air
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Code
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material.icons.automirrored.rounded.MergeType
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Grain
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Download
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.engine.io.SkillPackageExportResult
import com.example.engine.scripting.AiPromptMode
import com.example.engine.scripting.DpyApiRegistry
import com.example.engine.scripting.DraftRigScriptTemplates
import com.example.engine.model.AudioTrackData
import com.example.engine.model.ChromaKeyMode
import com.example.engine.animation.AutoRigEngine
import com.example.engine.model.DeformMode
import com.example.engine.model.LathePreset
import com.example.engine.model.MediaPlaneData
import com.example.engine.model.ModifierAxis
import com.example.engine.model.NodeType
import com.example.engine.model.OrganicKind
import com.example.engine.model.ParticlePreset
import com.example.engine.model.PhysicsBodyData
import com.example.engine.model.PhysicsBodyType
import com.example.engine.model.PivotMode
import com.example.engine.model.SceneNode
import com.example.engine.model.SkyEnvironmentConfig
import com.example.engine.model.SkyEnvironmentPreset
import com.example.engine.model.StoryGeneratorCategory
import com.example.engine.model.StoryGeneratorPreset
import com.example.engine.model.Text3DData
import com.example.engine.model.TreeStyle
import com.example.engine.model.UvProjectionMode
import com.example.engine.physics.ClothMaterialPreset
import com.example.engine.physics.ClothPreset
import com.example.engine.physics.ClothSimConfig
import com.example.ui.components.StudioProSlider
import com.example.ui.components.StudioSliderAccents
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
import com.example.viewmodel.MeshModifierAction

@Composable
fun SkyEnvironmentSheet(
    config: SkyEnvironmentConfig,
    onSelectPreset: (SkyEnvironmentPreset) -> Unit,
    onUpdateConfig: (SkyEnvironmentConfig) -> Unit,
    onPickSkyPanorama: () -> Unit = {},
    onClearSkyPanorama: () -> Unit = {}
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
            Text("Sky, Sun & World Atmosphere", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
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

        // 360 Sky Image Panorama Loader
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = onPickSkyPanorama,
                border = BorderStroke(1.dp, StudioCyan),
                modifier = Modifier.weight(1f).height(44.dp).testTag("sky_sheet_pick_panorama_button")
            ) {
                Icon(Icons.Rounded.Image, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    if (config.skyPanoramaPath != null) "Change 360° Sky Image" else "Load 360° Sky Image",
                    style = MaterialTheme.typography.labelMedium,
                    color = TextPrimary
                )
            }
            if (config.skyPanoramaPath != null) {
                IconButton(
                    onClick = onClearSkyPanorama,
                    modifier = Modifier.size(44.dp).testTag("sky_sheet_clear_panorama_button")
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Clear 360 Sky", tint = DangerRed)
                }
            }
        }
        if (config.skyPanoramaPath != null) {
            StudioProSlider(
                label = "Sky Rot",
                value = config.skyPanoramaRotationDeg,
                valueRange = 0f..360f,
                onValueChange = { onUpdateConfig(config.copy(skyPanoramaRotationDeg = it)) },
                accentColor = StudioSliderAccents.WorldLandscape,
                unit = "°",
                defaultValue = 0f
            )
            StudioProSlider(
                label = "Sky Exp",
                value = config.skyPanoramaExposure,
                valueRange = 0.2f..2.5f,
                onValueChange = { onUpdateConfig(config.copy(skyPanoramaExposure = it)) },
                accentColor = StudioSliderAccents.LightingRig,
                defaultValue = 1.0f
            )
        }

        StudioProSlider(
            label = "Sun Elev",
            value = config.sunElevationDeg,
            valueRange = 4f..88f,
            onValueChange = { onUpdateConfig(config.copy(sunElevationDeg = it)) },
            accentColor = StudioSliderAccents.LightingRig,
            unit = "°",
            defaultValue = 38f
        )
        StudioProSlider(
            label = "Sun Azim",
            value = config.sunAzimuthDeg,
            valueRange = -180f..180f,
            onValueChange = { onUpdateConfig(config.copy(sunAzimuthDeg = it)) },
            accentColor = StudioSliderAccents.LightingRig,
            unit = "°",
            defaultValue = 45f
        )
        StudioProSlider(
            label = "Clouds",
            value = config.cloudDensity,
            valueRange = 0f..1f,
            onValueChange = { onUpdateConfig(config.copy(cloudDensity = it)) },
            accentColor = StudioSliderAccents.WorldLandscape,
            valueText = "${(config.cloudDensity * 100).toInt()}%",
            defaultValue = 0.35f
        )
        StudioProSlider(
            label = "Fog Dens",
            value = config.heightFogDensity,
            valueRange = 0f..1f,
            onValueChange = { onUpdateConfig(config.copy(heightFogDensity = it)) },
            accentColor = StudioSliderAccents.WorldLandscape,
            valueText = "${(config.heightFogDensity * 100).toInt()}%",
            defaultValue = 0f
        )
        StudioProSlider(
            label = "Fog Ceil",
            value = config.heightFogHeight,
            valueRange = 0.5f..25f,
            onValueChange = { onUpdateConfig(config.copy(heightFogHeight = it)) },
            accentColor = StudioSliderAccents.WorldLandscape,
            unit = "m",
            defaultValue = 6f
        )
        StudioProSlider(
            label = "Bloom",
            value = config.bloomIntensity,
            valueRange = 0f..1f,
            onValueChange = { onUpdateConfig(config.copy(bloomIntensity = it)) },
            accentColor = StudioSliderAccents.LightingRig,
            valueText = "${(config.bloomIntensity * 100).toInt()}%",
            defaultValue = 0.25f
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
        StudioProSlider(
            label = "Extrude",
            value = depth,
            valueRange = 0.06f..0.8f,
            onValueChange = { depth = it },
            accentColor = StudioSliderAccents.TransformCamera,
            defaultValue = 0.24f
        )
        StudioProSlider(
            label = "Font Size",
            value = fontSize,
            valueRange = 0.3f..1.4f,
            onValueChange = { fontSize = it },
            accentColor = StudioSliderAccents.TransformCamera,
            defaultValue = 0.65f
        )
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
            StudioProSlider(
                label = "Glow",
                value = activeMedia.emissiveBoost,
                valueRange = 0.5f..2.5f,
                onValueChange = { onUpdateMediaPlane(activeMedia.copy(emissiveBoost = it)) },
                accentColor = StudioSliderAccents.MaterialVfx,
                unit = "x",
                defaultValue = 1.0f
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
    onRemoveAudio: () -> Unit,
    characterNodes: List<SceneNode> = emptyList(),
    onUpdateLipSync: (
        sensitivity: Float?,
        noiseGate: Float?,
        targetNodeId: String?,
        clearTarget: Boolean,
        speechHeadMotion: Boolean?
    ) -> Unit = { _, _, _, _, _ -> }
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${audioTrack.displayName} (${audioTrack.durationMs / 1000}s)",
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary
                            )
                            if (audioTrack.lipSyncFrames.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.GraphicEq,
                                        contentDescription = null,
                                        tint = StudioCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Pro Viseme DSP · ${audioTrack.lipSyncFrames.size} frames @ ${audioTrack.lipSyncSampleRateHz} Hz",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioCyan
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { onUpdateAudio(null, !audioTrack.muted, null) },
                            modifier = Modifier.size(48.dp).testTag("audio_mute_button")
                        ) {
                            Icon(
                                if (audioTrack.muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = "Mute audio",
                                tint = if (audioTrack.muted) DangerRed else StudioCyan
                            )
                        }
                        IconButton(
                            onClick = onRemoveAudio,
                            modifier = Modifier.size(48.dp).testTag("audio_remove_button")
                        ) {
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
                    StudioProSlider(
                        label = "Volume",
                        value = audioTrack.volume,
                        valueRange = 0f..1f,
                        onValueChange = { onUpdateAudio(it, null, null) },
                        accentColor = StudioSliderAccents.MaterialVfx,
                        valueText = "${(audioTrack.volume * 100).toInt()}%",
                        defaultValue = 1.0f,
                        modifier = Modifier.testTag("audio_volume_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Drive Character Auto Lip-Sync", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Switch(
                            checked = audioTrack.driveAutoLipSync,
                            onCheckedChange = { onUpdateAudio(null, null, it) },
                            modifier = Modifier.testTag("audio_lipsync_switch")
                        )
                    }

                    if (audioTrack.driveAutoLipSync) {
                        HorizontalDivider(color = HairlineBorder)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Rounded.RecordVoiceOver,
                                contentDescription = null,
                                tint = StudioCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                "Pro Lip-Sync Controls",
                                style = MaterialTheme.typography.labelLarge,
                                color = TextPrimary
                            )
                        }

                        // Target Speaker chip row
                        Text("Target Speaker", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val chipColors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = ElectricIndigo,
                                selectedLabelColor = TextPrimary,
                                containerColor = SurfaceElevated,
                                labelColor = TextSecondary
                            )
                            FilterChip(
                                selected = audioTrack.lipSyncTargetNodeId == null,
                                onClick = { onUpdateLipSync(null, null, null, true, null) },
                                label = { Text("All Characters") },
                                colors = chipColors,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("lipsync_target_all")
                            )
                            characterNodes.forEach { node ->
                                FilterChip(
                                    selected = audioTrack.lipSyncTargetNodeId == node.id,
                                    onClick = { onUpdateLipSync(null, null, node.id, false, null) },
                                    label = { Text(node.name) },
                                    colors = chipColors,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("lipsync_target_${node.id}")
                                )
                            }
                        }

                        StudioProSlider(
                            label = "Sensitivity",
                            value = audioTrack.lipSyncSensitivity.coerceIn(0.4f, 1.8f),
                            valueRange = 0.4f..1.8f,
                            onValueChange = { onUpdateLipSync(it, null, null, false, null) },
                            accentColor = StudioSliderAccents.MaterialVfx,
                            valueText = "${(audioTrack.lipSyncSensitivity * 100).toInt()}%",
                            defaultValue = 1.0f,
                            modifier = Modifier.testTag("lipsync_sensitivity_slider")
                        )

                        StudioProSlider(
                            label = "Noise Gate",
                            value = audioTrack.lipSyncNoiseGate.coerceIn(0f, 0.30f),
                            valueRange = 0f..0.30f,
                            onValueChange = { onUpdateLipSync(null, it, null, false, null) },
                            accentColor = StudioSliderAccents.MaterialVfx,
                            valueText = "${(audioTrack.lipSyncNoiseGate * 100).toInt()}%",
                            defaultValue = 0.08f,
                            modifier = Modifier.testTag("lipsync_noise_gate_slider")
                        )

                        // Speech Head & Brow Motion switch
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "Speech Head & Brow Motion",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    "Subtle head nods and brow raises on loud syllables",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            Switch(
                                checked = audioTrack.lipSyncSpeechHeadMotion,
                                onCheckedChange = { onUpdateLipSync(null, null, null, false, it) },
                                modifier = Modifier.testTag("lipsync_head_motion_switch")
                            )
                        }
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
    activeRiggedCharacter: SceneNode? = selectedNode?.takeIf { it.skeleton?.bones?.isNotEmpty() == true },
    showBodyColliders: Boolean = false,
    onUpdatePhysics: (PhysicsBodyData) -> Unit,
    onBakePhysics: () -> Unit,
    onBakeRagdoll: () -> Unit = {},
    onAddCloth: (ClothPreset) -> Unit = {},
    onUpdateClothWind: (Float) -> Unit = {},
    onToggleShowBodyColliders: () -> Unit = {},
    onBuildBodyColliders: (Float) -> Unit = {},
    onUpdateColliderPadding: (Float) -> Unit = {},
    onAttachCharacterCloth: (ClothMaterialPreset, Float, Int) -> Unit = { _, _, _ -> },
    onUpdateCharacterCloth: (Boolean, (ClothSimConfig) -> ClothSimConfig) -> Unit = { _, _ -> },
    onExtrudePhysicsChain: (String, String, Int, Boolean, Boolean) -> Unit = { _, _, _, _, _ -> },
    onTunePhysicsChain: (String, Float, Float, Float, Float, Float, Float) -> Unit = { _, _, _, _, _, _, _ -> },
    onBakeCharacterPhysics: () -> Unit = {}
) {
    val cur = selectedNode?.physics ?: PhysicsBodyData()
    val hasRiggedCharacter = selectedNode?.skeleton?.bones?.isNotEmpty() == true
    val selectedCloth = selectedNode?.cloth

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
            .testTag("physics_tool_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = KeyframeAmber)
            Text("Jolt 3D Physics (${selectedNode?.name ?: "None"})", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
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
                    modifier = Modifier.weight(1f).height(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(bType.label, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
        }
        StudioProSlider(
            label = "Mass",
            value = cur.mass,
            valueRange = 0.2f..20f,
            onValueChange = { onUpdatePhysics(cur.copy(mass = it)) },
            accentColor = StudioSliderAccents.WorldLandscape,
            unit = "kg",
            defaultValue = 1.0f
        )
        StudioProSlider(
            label = "Bounce",
            value = cur.bounciness,
            valueRange = 0f..0.95f,
            onValueChange = { onUpdatePhysics(cur.copy(bounciness = it)) },
            accentColor = StudioSliderAccents.WorldLandscape,
            valueText = "${(cur.bounciness * 100).toInt()}%",
            defaultValue = 0.25f
        )
        StudioProSlider(
            label = "Gravity",
            value = cur.gravityScale,
            valueRange = 0f..3f,
            onValueChange = { onUpdatePhysics(cur.copy(gravityScale = it)) },
            accentColor = StudioSliderAccents.WorldLandscape,
            unit = "x",
            defaultValue = 1.0f
        )

        Button(
            onClick = onBakePhysics,
            colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("physics_bake_button")
        ) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("Bake 3D Physics (Jolt)")
        }

        OutlinedButton(
            onClick = onBakeRagdoll,
            enabled = hasRiggedCharacter,
            border = BorderStroke(1.dp, if (hasRiggedCharacter) KeyframeAmber else HairlineBorder),
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("physics_ragdoll_bake_button")
        ) {
            Icon(
                Icons.Rounded.AccessibilityNew,
                contentDescription = null,
                tint = if (hasRiggedCharacter) KeyframeAmber else TextMuted,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                if (hasRiggedCharacter) "Bake Ragdoll Fall" else "Bake Ragdoll Fall (Select Rigged Character)",
                color = if (hasRiggedCharacter) KeyframeAmber else TextMuted
            )
        }

        HorizontalDivider(color = HairlineBorder)

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Air, contentDescription = null, tint = StudioCyan)
            Text("Add Cloth & Wind Simulation", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            ClothPreset.entries.forEach { preset ->
                val isSelectedPreset = selectedCloth?.preset == preset
                Surface(
                    onClick = { onAddCloth(preset) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelectedPreset) ElectricIndigo.copy(alpha = 0.35f) else SurfaceCard,
                    border = BorderStroke(
                        1.dp,
                        if (isSelectedPreset) StudioCyan else Color(preset.defaultColorHex).copy(alpha = 0.65f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("cloth_preset_${preset.name.lowercase()}")
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(preset.label, style = MaterialTheme.typography.labelMedium, color = TextPrimary, maxLines = 1)
                    }
                }
            }
        }

        if (selectedCloth != null) {
            StudioProSlider(
                label = "Wind",
                value = selectedCloth.windStrength,
                valueRange = 0f..15f,
                onValueChange = onUpdateClothWind,
                accentColor = StudioSliderAccents.WorldLandscape,
                unit = "m/s",
                defaultValue = 4.0f,
                modifier = Modifier.testTag("cloth_wind_slider")
            )
        }

        HorizontalDivider(color = HairlineBorder)

        CharacterClothAndChainsSection(
            selectedNode = selectedNode,
            activeRiggedCharacter = activeRiggedCharacter,
            showBodyColliders = showBodyColliders,
            onToggleShowBodyColliders = onToggleShowBodyColliders,
            onBuildBodyColliders = onBuildBodyColliders,
            onUpdateColliderPadding = onUpdateColliderPadding,
            onAttachCharacterCloth = onAttachCharacterCloth,
            onUpdateCharacterCloth = onUpdateCharacterCloth,
            onExtrudePhysicsChain = onExtrudePhysicsChain,
            onTunePhysicsChain = onTunePhysicsChain,
            onBakeCharacterPhysics = onBakeCharacterPhysics
        )
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun PythonScriptStudioSheet(
    isRunning: Boolean,
    logs: List<String>,
    error: String?,
    stats: String?,
    onRunScript: (String) -> Unit,
    onClearConsole: () -> Unit,
    onShowMessage: (String) -> Unit = {},
    selectedNode: SceneNode? = null,
    isExportingSkillZip: Boolean = false,
    skillExportProgress: String? = null,
    canUndo: Boolean = false,
    onUndoLastScript: () -> Unit = {},
    onCopyAiPromptMode: (AiPromptMode) -> String = { DpyApiRegistry.buildDynamicAiStoryPrompt() },
    onExportSkillZip: (AiPromptMode, (SkillPackageExportResult) -> Unit) -> Unit = { _, _ -> }
) {
    var scriptCode by remember { mutableStateOf(DraftRigScriptTemplates.ALL.first().code) }
    var activeTemplateId by remember { mutableStateOf<String?>(DraftRigScriptTemplates.ALL.first().id) }
    var promptFormatExt by remember { mutableStateOf("md") }
    var pendingDownloadText by remember { mutableStateOf<String?>(null) }
    var pendingDownloadFileName by remember { mutableStateOf("draftrig_new_project_prompt.md") }
    val context = LocalContext.current

    fun writePromptToUri(uri: android.net.Uri?) {
        val text = pendingDownloadText ?: return
        val fileName = pendingDownloadFileName
        if (uri == null) return
        val bytes = text.toByteArray(Charsets.UTF_8)
        runCatching {
            val stream = context.contentResolver.openOutputStream(uri)
                ?: error("Could not open destination file.")
            stream.use { it.write(bytes) }
        }.onSuccess {
            val kb = ((bytes.size + 1023) / 1024).coerceAtLeast(1)
            onShowMessage("Saved $fileName ($kb KB)!")
        }.onFailure { err ->
            onShowMessage("Could not save $fileName: ${err.message ?: "Write failed"}")
        }
    }

    val saveMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri -> writePromptToUri(uri) }

    val savePlainTextLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> writePromptToUri(uri) }

    fun triggerPromptDownload(mode: AiPromptMode) {
        val prompt = onCopyAiPromptMode(mode)
        val base = when (mode) {
            AiPromptMode.NEW_PROJECT -> "draftrig_new_project_prompt"
            AiPromptMode.EXISTING_PROJECT -> "draftrig_edit_project_prompt"
            AiPromptMode.CHARACTER_BUILDER -> "draftrig_character_prompt"
        }
        val fileName = "$base.$promptFormatExt"
        pendingDownloadText = prompt
        pendingDownloadFileName = fileName
        if (promptFormatExt == "md") {
            saveMarkdownLauncher.launch(fileName)
        } else {
            savePlainTextLauncher.launch(fileName)
        }
    }

    fun copyToClipboard(label: String, text: String, toast: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        runCatching {
            cm?.setPrimaryClip(ClipData.newPlainText(label, text))
        }.onSuccess {
            onShowMessage(toast)
        }.onFailure {
            onShowMessage("Prompt too large for Android Clipboard — use Download (.md / .txt) or Skill .zip instead.")
        }
    }

    fun triggerSkillExport(mode: AiPromptMode) {
        onExportSkillZip(mode) { res ->
            val shareUri = res.shareUri
            if (res.ok && shareUri != null) {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    putExtra(Intent.EXTRA_SUBJECT, mode.zipFileName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(sendIntent, "Save or Share ${mode.zipFileName}")
                runCatching { context.startActivity(chooser) }
                    .onFailure { onShowMessage("Saved ZIP in cache: ${res.zipFile?.name ?: mode.zipFileName}") }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp)
            .testTag("python_script_studio_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Code, contentDescription = null, tint = StudioCyan)
                Text("Python Script Studio (dpy)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = SurfaceElevated,
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Text(
                    "PocketPy 2.2.0 (MIT) • ${DpyApiRegistry.allCommands.size} APIs",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioCyan,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        Text(
            "Quick Copy AI Prompts (Paste into any AI Assistant)",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val prompt = onCopyAiPromptMode(AiPromptMode.NEW_PROJECT)
                    copyToClipboard(
                        label = "DraftRig New Project AI Prompt",
                        text = prompt,
                        toast = "Copied New Project AI Prompt (${DpyApiRegistry.allCommands.size} dpy APIs)!"
                    )
                },
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.55f)),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("python_copy_ai_prompt_button")
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy New Project AI Prompt", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Project AI", color = StudioCyan, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            OutlinedButton(
                onClick = {
                    val prompt = onCopyAiPromptMode(AiPromptMode.EXISTING_PROJECT)
                    copyToClipboard(
                        label = "DraftRig Edit Current AI Prompt",
                        text = prompt,
                        toast = "Copied Edit Current AI Prompt (live A-to-Z telemetry)!"
                    )
                },
                border = BorderStroke(1.dp, ElectricIndigo.copy(alpha = 0.7f)),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("python_copy_edit_prompt_button")
            ) {
                Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Copy Edit Current AI Prompt", tint = ElectricIndigo, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Edit Current AI", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = {
                    val prompt = onCopyAiPromptMode(AiPromptMode.CHARACTER_BUILDER)
                    copyToClipboard(
                        label = "DraftRig Character Builder AI Prompt",
                        text = prompt,
                        toast = "Copied Character & Asset Builder AI Prompt!"
                    )
                },
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f)),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("python_copy_character_prompt_button")
            ) {
                Icon(Icons.Rounded.Build, contentDescription = "Copy Character Builder AI Prompt", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Character AI", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            OutlinedButton(
                onClick = {
                    val boneMapText = if (selectedNode != null) {
                        AutoRigEngine.buildBoneMapForAi(selectedNode)
                    } else {
                        "No object selected. Select a rigged character or mesh in DraftRig 3D first, then copy its bone map."
                    }
                    val boneCount = selectedNode?.skeleton?.bones?.size ?: 0
                    val toast = if (selectedNode != null && boneCount > 0) {
                        "Copied Bone Map for '${selectedNode.name}' ($boneCount bones)!"
                    } else {
                        "Copied Bone Map note — select a rigged character for full bone list"
                    }
                    copyToClipboard("DraftRig Bone Map for AI", boneMapText, toast)
                },
                border = BorderStroke(1.dp, ElectricIndigo.copy(alpha = 0.55f)),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("python_copy_bone_map_button")
            ) {
                Icon(Icons.Rounded.AccessibilityNew, contentDescription = "Copy Bone Map for AI", tint = ElectricIndigo, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                val boneBadge = selectedNode?.skeleton?.bones?.size?.takeIf { it > 0 }?.let { " ($it)" } ?: ""
                Text("Bone Map$boneBadge", color = TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Download Full Prompt File",
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = promptFormatExt == "md",
                    onClick = { promptFormatExt = "md" },
                    label = { Text(".md", maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = StudioCyan.copy(alpha = 0.22f),
                        selectedLabelColor = StudioCyan
                    ),
                    modifier = Modifier.testTag("python_download_format_md_chip")
                )
                FilterChip(
                    selected = promptFormatExt == "txt",
                    onClick = { promptFormatExt = "txt" },
                    label = { Text(".txt", maxLines = 1) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = StudioCyan.copy(alpha = 0.22f),
                        selectedLabelColor = StudioCyan
                    ),
                    modifier = Modifier.testTag("python_download_format_txt_chip")
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { triggerPromptDownload(AiPromptMode.NEW_PROJECT) },
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.55f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("python_download_new_prompt_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = "Download New Project Prompt", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Project", color = StudioCyan, maxLines = 1)
            }

            OutlinedButton(
                onClick = { triggerPromptDownload(AiPromptMode.EXISTING_PROJECT) },
                border = BorderStroke(1.dp, ElectricIndigo.copy(alpha = 0.7f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("python_download_edit_prompt_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = "Download Edit Current Prompt", tint = ElectricIndigo, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Edit Current", color = TextPrimary, maxLines = 1)
            }

            OutlinedButton(
                onClick = { triggerPromptDownload(AiPromptMode.CHARACTER_BUILDER) },
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("python_download_character_prompt_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = "Download Character Prompt", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Character", color = TextPrimary, maxLines = 1)
            }
        }

        Text(
            "Download Agent Skill (.zip) — Works in any AI",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { triggerSkillExport(AiPromptMode.NEW_PROJECT) },
                enabled = !isExportingSkillZip,
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.55f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("python_export_skill_new_button")
            ) {
                Icon(Icons.Rounded.Archive, contentDescription = "Export New Project Skill ZIP", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("New Skill .zip", color = StudioCyan, maxLines = 1)
            }

            OutlinedButton(
                onClick = { triggerSkillExport(AiPromptMode.EXISTING_PROJECT) },
                enabled = !isExportingSkillZip,
                border = BorderStroke(1.dp, ElectricIndigo.copy(alpha = 0.7f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("python_export_skill_edit_button")
            ) {
                Icon(Icons.Rounded.Archive, contentDescription = "Export Edit Current Skill ZIP", tint = ElectricIndigo, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Edit Skill .zip", color = TextPrimary, maxLines = 1)
            }

            OutlinedButton(
                onClick = { triggerSkillExport(AiPromptMode.CHARACTER_BUILDER) },
                enabled = !isExportingSkillZip,
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("python_export_skill_char_button")
            ) {
                Icon(Icons.Rounded.Archive, contentDescription = "Export Character Skill ZIP", tint = StudioCyan, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Character Skill .zip", color = TextPrimary, maxLines = 1)
            }
        }

        if (isExportingSkillZip && skillExportProgress != null) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = SurfaceElevated,
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("python_skill_export_progress")
            ) {
                Text(
                    text = skillExportProgress,
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioCyan,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }

        Text(
            "1-Tap Pro Templates (${DraftRigScriptTemplates.ALL.size})",
            style = MaterialTheme.typography.labelMedium,
            color = TextSecondary
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DraftRigScriptTemplates.ALL.forEach { tpl ->
                val selected = activeTemplateId == tpl.id
                FilterChip(
                    selected = selected,
                    onClick = {
                        scriptCode = tpl.code
                        activeTemplateId = tpl.id
                        onClearConsole()
                    },
                    label = { Text("${tpl.title} • ${tpl.badge}") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = ElectricIndigo.copy(alpha = 0.35f),
                        selectedLabelColor = TextPrimary,
                        containerColor = SurfaceCard,
                        labelColor = TextSecondary
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("python_template_${tpl.id}")
                )
            }
        }

        OutlinedTextField(
            value = scriptCode,
            onValueChange = {
                scriptCode = it
                activeTemplateId = null
            },
            label = { Text("DraftRig Python (dpy)", color = TextSecondary) },
            textStyle = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = TextPrimary
            ),
            minLines = 7,
            maxLines = 12,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("python_script_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { onRunScript(scriptCode) },
                enabled = !isRunning && scriptCode.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("python_run_script_button")
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(if (isRunning) "Running..." else "Run Script")
            }
            OutlinedButton(
                onClick = onUndoLastScript,
                enabled = !isRunning && canUndo,
                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.5f)),
                modifier = Modifier
                    .height(48.dp)
                    .testTag("python_undo_script_button")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo Last Script", tint = StudioCyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Undo", color = TextPrimary)
            }
            OutlinedButton(
                onClick = {
                    scriptCode = ""
                    activeTemplateId = null
                    onClearConsole()
                },
                enabled = !isRunning,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("python_clear_script_button")
            ) {
                Text("Clear", color = TextPrimary)
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = CharcoalCanvas,
            border = BorderStroke(1.dp, if (error != null) DangerRed.copy(alpha = 0.65f) else HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("python_output_console")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stats ?: "Output Console • 1-tap Undo reverts entire script",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (error != null) DangerRed else StudioCyan
                )
                if (error != null) {
                    Text(
                        text = error,
                        style = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            color = DangerRed
                        ),
                        modifier = Modifier.testTag("python_console_error")
                    )
                } else if (logs.isNotEmpty()) {
                    logs.take(12).forEach { line ->
                        Text(
                            text = "> $line",
                            style = TextStyle(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                lineHeight = 15.sp,
                                color = TextPrimary
                            ),
                            modifier = Modifier.testTag("python_console_log")
                        )
                    }
                } else {
                    Text(
                        text = "API: mirror, subdivide, deform, solidify, bevel, decimate, create_lathe, create_tube, add_tree, add_cloud, add_rock, emit_particles, animate_along_path",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
    }
}

@Composable
fun ModifiersAndGeoNodesSheet(
    selectedNode: SceneNode?,
    onApplyModifier: (MeshModifierAction) -> Unit,
    onJoinMeshes: () -> Unit,
    onSpawnLathe: (LathePreset) -> Unit,
    onSpawnTree: (TreeStyle) -> Unit,
    onSpawnOrganic: (OrganicKind) -> Unit,
    onSpawnTube: () -> Unit,
    onSpawnParticles: (ParticlePreset) -> Unit,
    onSpawnStoryGenerator: (StoryGeneratorPreset) -> Unit = {}
) {
    var activeTab by remember(selectedNode?.id) {
        mutableIntStateOf(if (selectedNode?.mesh != null) 0 else 1)
    }
    val hasMesh = selectedNode?.mesh != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(16.dp)
            .testTag("modifiers_geo_nodes_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Build, contentDescription = null, tint = StudioCyan)
                Text("Modifiers & Geo Nodes", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            }
            val meshNode = selectedNode?.takeIf { it.mesh != null }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = SurfaceElevated,
                border = BorderStroke(1.dp, HairlineBorder)
            ) {
                Text(
                    text = if (meshNode != null) "${meshNode.name} • ${meshNode.mesh?.triangleCount ?: 0} tris" else "1-Tap Undo • 60K Cap",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (meshNode != null) KeyframeAmber else StudioCyan,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        var modifierCategory by remember { mutableIntStateOf(0) } // 0=Deform, 1=Surface, 2=Utility

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ModifierTabChip(
                label = "Modifiers (27)",
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                modifier = Modifier.weight(1f).testTag("tab_mesh_modifiers")
            )
            ModifierTabChip(
                label = "Geo & Story Packs",
                selected = activeTab == 1,
                onClick = { activeTab = 1 },
                modifier = Modifier.weight(1f).testTag("tab_geo_nodes")
            )
        }

        if (activeTab == 0) {
            if (!hasMesh) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SurfaceCard,
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Select any 3D mesh in the viewport to apply modifiers, or use Join Meshes in Utility.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ModifierTabChip(
                    label = "Deform",
                    selected = modifierCategory == 0,
                    onClick = { modifierCategory = 0 },
                    modifier = Modifier.weight(1f).testTag("mod_cat_deform")
                )
                ModifierTabChip(
                    label = "Surface",
                    selected = modifierCategory == 1,
                    onClick = { modifierCategory = 1 },
                    modifier = Modifier.weight(1f).testTag("mod_cat_surface")
                )
                ModifierTabChip(
                    label = "Utility",
                    selected = modifierCategory == 2,
                    onClick = { modifierCategory = 2 },
                    modifier = Modifier.weight(1f).testTag("mod_cat_utility")
                )
            }

            when (modifierCategory) {
                0 -> {
                    Text("Simple Deform (Y-Axis)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DeformMode.entries.forEach { mode ->
                            val factor = when (mode) {
                                DeformMode.TWIST -> 1.57f
                                DeformMode.BEND -> 0.85f
                                DeformMode.TAPER -> 0.45f
                                DeformMode.WAVE -> 0.22f
                            }
                            ModifierActionCard(
                                label = mode.label,
                                enabled = hasMesh,
                                accent = KeyframeAmber,
                                onClick = { onApplyModifier(MeshModifierAction.SimpleDeform(mode, factor)) },
                                modifier = Modifier.weight(1f).testTag("mod_deform_${mode.name.lowercase()}")
                            )
                        }
                    }

                    Text("Elastic, Sculpt & Spiral Deform", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Squash",
                            enabled = hasMesh,
                            accent = KeyframeAmber,
                            onClick = { onApplyModifier(MeshModifierAction.SquashStretch(0.35f)) },
                            modifier = Modifier.weight(1f).testTag("mod_squash_stretch")
                        )
                        ModifierActionCard(
                            label = "Bulge",
                            enabled = hasMesh,
                            accent = KeyframeAmber,
                            onClick = { onApplyModifier(MeshModifierAction.Bulge(0.35f)) },
                            modifier = Modifier.weight(1f).testTag("mod_bulge")
                        )
                        ModifierActionCard(
                            label = "Shear",
                            enabled = hasMesh,
                            accent = KeyframeAmber,
                            onClick = { onApplyModifier(MeshModifierAction.Shear(0.4f)) },
                            modifier = Modifier.weight(1f).testTag("mod_shear")
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Cast Sphere",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.CastSphere(0.8f)) },
                            modifier = Modifier.weight(1f).testTag("mod_cast_sphere")
                        )
                        ModifierActionCard(
                            label = "Inflate",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.Inflate(0.12f)) },
                            modifier = Modifier.weight(1f).testTag("mod_inflate")
                        )
                        ModifierActionCard(
                            label = "Screw Helix",
                            enabled = hasMesh,
                            accent = ElectricIndigo,
                            onClick = { onApplyModifier(MeshModifierAction.ScrewHelix()) },
                            modifier = Modifier.weight(1f).testTag("mod_screw_helix")
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Noise Displace",
                            enabled = hasMesh,
                            accent = KeyframeAmber,
                            onClick = { onApplyModifier(MeshModifierAction.NoiseDisplace()) },
                            modifier = Modifier.weight(1f).testTag("mod_noise_displace")
                        )
                        ModifierActionCard(
                            label = "Explode (8)",
                            enabled = hasMesh,
                            accent = KeyframeAmber,
                            onClick = { onApplyModifier(MeshModifierAction.ExplodePieces(8, 1.2f)) },
                            modifier = Modifier.weight(1f).testTag("mod_explode_pieces")
                        )
                    }
                }

                1 -> {
                    Text("Mirror Symmetry", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModifierAxis.entries.forEach { axis ->
                            ModifierActionCard(
                                label = "Mirror ${axis.label}",
                                enabled = hasMesh,
                                accent = StudioCyan,
                                onClick = { onApplyModifier(MeshModifierAction.Mirror(axis)) },
                                modifier = Modifier.weight(1f).testTag("mod_mirror_${axis.name.lowercase()}")
                            )
                        }
                    }

                    Text("Subdivide, Remesh & Faceting", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Subdivide",
                            enabled = hasMesh,
                            accent = ElectricIndigo,
                            onClick = { onApplyModifier(MeshModifierAction.SubdivideSmooth()) },
                            modifier = Modifier.weight(1f).testTag("mod_subdivide_smooth")
                        )
                        ModifierActionCard(
                            label = "Solidify",
                            enabled = hasMesh,
                            accent = ElectricIndigo,
                            onClick = { onApplyModifier(MeshModifierAction.Solidify()) },
                            modifier = Modifier.weight(1f).testTag("mod_solidify")
                        )
                        ModifierActionCard(
                            label = "Bevel",
                            enabled = hasMesh,
                            accent = ElectricIndigo,
                            onClick = { onApplyModifier(MeshModifierAction.Bevel()) },
                            modifier = Modifier.weight(1f).testTag("mod_bevel")
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Wireframe",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.Wireframe()) },
                            modifier = Modifier.weight(1f).testTag("mod_wireframe")
                        )
                        ModifierActionCard(
                            label = "Voxel",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.VoxelRemesh()) },
                            modifier = Modifier.weight(1f).testTag("mod_voxel_remesh")
                        )
                        ModifierActionCard(
                            label = "Low-Poly",
                            enabled = hasMesh,
                            accent = KeyframeAmber,
                            onClick = { onApplyModifier(MeshModifierAction.LowPolyFacet()) },
                            modifier = Modifier.weight(1f).testTag("mod_low_poly_facet")
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Auto Smooth",
                            enabled = hasMesh,
                            accent = ElectricIndigo,
                            onClick = { onApplyModifier(MeshModifierAction.AutoSmooth()) },
                            modifier = Modifier.weight(1f).testTag("mod_auto_smooth")
                        )
                        ModifierActionCard(
                            label = "Paint Gradient",
                            enabled = hasMesh,
                            accent = KeyframeAmber,
                            onClick = { onApplyModifier(MeshModifierAction.PaintGradient()) },
                            modifier = Modifier.weight(1f).testTag("mod_paint_gradient")
                        )
                    }
                }

                else -> {
                    Text("Snap, Clean & Normals", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Ground Snap",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.GroundSnap) },
                            modifier = Modifier.weight(1f).testTag("mod_ground_snap")
                        )
                        ModifierActionCard(
                            label = "Snap Terrain",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.SnapToTerrain) },
                            modifier = Modifier.weight(1f).testTag("mod_snap_to_terrain")
                        )
                        ModifierActionCard(
                            label = "Normalize",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.NormalizeScale()) },
                            modifier = Modifier.weight(1f).testTag("mod_normalize_scale")
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Clean Mesh",
                            enabled = hasMesh,
                            accent = ElectricIndigo,
                            onClick = { onApplyModifier(MeshModifierAction.CleanMesh()) },
                            modifier = Modifier.weight(1f).testTag("mod_clean_mesh")
                        )
                        ModifierActionCard(
                            label = "Flip Normals",
                            enabled = hasMesh,
                            accent = ElectricIndigo,
                            onClick = { onApplyModifier(MeshModifierAction.FlipNormals) },
                            modifier = Modifier.weight(1f).testTag("mod_flip_normals")
                        )
                        ModifierActionCard(
                            label = "Decimate 50%",
                            enabled = hasMesh,
                            accent = KeyframeAmber,
                            onClick = { onApplyModifier(MeshModifierAction.Decimate(0.5f)) },
                            modifier = Modifier.weight(1f).testTag("mod_decimate")
                        )
                    }

                    Text("UV Projection & Tiling", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        ModifierActionCard(
                            label = "Box UV",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.AutoUv(UvProjectionMode.BOX)) },
                            modifier = Modifier.weight(1f).testTag("mod_uv_box")
                        )
                        ModifierActionCard(
                            label = "Cyl UV",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.AutoUv(UvProjectionMode.CYLINDRICAL)) },
                            modifier = Modifier.weight(1f).testTag("mod_uv_cyl")
                        )
                        ModifierActionCard(
                            label = "Tile UV 2x",
                            enabled = hasMesh,
                            accent = StudioCyan,
                            onClick = { onApplyModifier(MeshModifierAction.UvTransform(2f, 2f)) },
                            modifier = Modifier.weight(1f).testTag("mod_uv_transform")
                        )
                    }

                    OutlinedButton(
                        onClick = onJoinMeshes,
                        border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("mod_join_meshes")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.MergeType, contentDescription = null, tint = StudioCyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Join / Merge Static Meshes", color = TextPrimary)
                    }
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                Text("Lathe / Revolve Assets (5 Presets)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LathePreset.entries.forEach { preset ->
                    Surface(
                        onClick = { onSpawnLathe(preset) },
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, Color(preset.defaultColorHex).copy(alpha = 0.65f)),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("geo_lathe_${preset.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                            Text(preset.label, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Park, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                Text("Procedural Trees (Vertex-Colored)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TreeStyle.entries.forEach { style ->
                    ModifierActionCard(
                        label = style.label.removeSuffix(" Tree"),
                        enabled = true,
                        accent = StudioCyan,
                        onClick = { onSpawnTree(style) },
                        modifier = Modifier.weight(1f).testTag("geo_tree_${style.name.lowercase()}")
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Cloud, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                Text("Organic Blobs & Spline Curve Tube", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModifierActionCard(
                    label = "Cloud",
                    enabled = true,
                    accent = StudioCyan,
                    onClick = { onSpawnOrganic(OrganicKind.CLOUD) },
                    modifier = Modifier.weight(1f).testTag("geo_organic_cloud")
                )
                ModifierActionCard(
                    label = "Rock",
                    enabled = true,
                    accent = KeyframeAmber,
                    onClick = { onSpawnOrganic(OrganicKind.ROCK) },
                    modifier = Modifier.weight(1f).testTag("geo_organic_rock")
                )
                ModifierActionCard(
                    label = "Curve Tube",
                    enabled = true,
                    accent = ElectricIndigo,
                    onClick = onSpawnTube,
                    modifier = Modifier.weight(1f).testTag("geo_curve_tube")
                )
            }

            HorizontalDivider(color = HairlineBorder)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Rounded.Grain, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                Text("GPU-Instanced Particle Baker (1 Draw Call)", style = MaterialTheme.typography.labelMedium, color = TextSecondary)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ParticlePreset.entries.forEach { preset ->
                    Surface(
                        onClick = { onSpawnParticles(preset) },
                        shape = RoundedCornerShape(10.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, Color(preset.defaultColorHex).copy(alpha = 0.65f)),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("geo_particle_${preset.name.lowercase()}")
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                text = preset.label.replace("Flower ", ""),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = HairlineBorder)

            var storyCategory by remember { mutableStateOf(StoryGeneratorCategory.VILLAGE) }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(16.dp))
                    Text("Indian Story & World Packs (37)", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                }
                Text(
                    text = "${StoryGeneratorPreset.entries.count { it.category == storyCategory }} assets",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioCyan
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StoryGeneratorCategory.entries.forEach { cat ->
                    ModifierTabChip(
                        label = cat.label,
                        selected = storyCategory == cat,
                        onClick = { storyCategory = cat },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("story_cat_${cat.name.lowercase()}")
                    )
                }
            }
            val categoryPresets = remember(storyCategory) {
                StoryGeneratorPreset.entries.filter { it.category == storyCategory }
            }
            categoryPresets.chunked(3).forEach { rowPresets ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowPresets.forEach { preset ->
                        ModifierActionCard(
                            label = preset.label,
                            enabled = true,
                            accent = Color(preset.accentHex),
                            onClick = { onSpawnStoryGenerator(preset) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("story_gen_${preset.name.lowercase()}")
                        )
                    }
                    repeat(3 - rowPresets.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
    }
}

@Composable
private fun ModifierTabChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) ElectricIndigo.copy(alpha = 0.35f) else SurfaceCard,
        border = BorderStroke(1.dp, if (selected) StudioCyan else HairlineBorder),
        modifier = modifier.height(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) TextPrimary else TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ModifierActionCard(
    label: String,
    enabled: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        color = if (enabled) SurfaceCard else SurfaceCard.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, if (enabled) accent.copy(alpha = 0.55f) else HairlineBorder),
        modifier = modifier.height(48.dp)
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (enabled) TextPrimary else TextMuted,
                maxLines = 1
            )
        }
    }
}


