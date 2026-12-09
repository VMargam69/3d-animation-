package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.SavedMaterialEntity
import com.example.engine.gl.MaterialThumbnailRenderer
import com.example.engine.gl.PbrChannelPreview
import com.example.engine.model.MaterialCondition
import com.example.engine.model.MaterialData
import com.example.engine.model.MaterialUsage
import com.example.engine.model.NodeType
import com.example.engine.model.PbrChannelSlot
import com.example.engine.model.SceneNode
import com.example.engine.model.StudioMaterialCategory
import com.example.engine.model.StudioMaterialVaultCatalog
import com.example.engine.model.StudioVaultMaterial
import com.example.engine.model.ThumbnailStyle
import com.example.engine.model.VaultPbrParams
import com.example.ui.components.StudioFilterChip
import com.example.ui.components.StudioProSlider
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

private enum class VaultTopTab { VAULT, SAVED }

private val VaultQuickTintSwatches = listOf(
    0xFFE5E7EBL,
    0xFFD4A373L,
    0xFF8D5B4CL,
    0xFF475569L,
    0xFF1F2937L,
    0xFF991B1BL,
    0xFF1E3A8AL,
    0xFF166534L,
    0xFFD97706L
)

private val InspectorChannelSwatches = listOf(
    PbrChannelPreview.ALBEDO,
    PbrChannelPreview.NORMAL,
    PbrChannelPreview.ROUGHNESS,
    PbrChannelPreview.HEIGHT,
    PbrChannelPreview.AO
)

/**
 * Resolves a valid renderable 3D mesh target for Studio Material Vault.
 * Never targets LIGHT or CAMERA nodes; falls back to the first renderable mesh in the scene.
 */
fun resolveVaultTargetMeshNode(selectedNode: SceneNode?, allNodes: List<SceneNode>): SceneNode? {
    fun isRenderableMesh(n: SceneNode): Boolean =
        n.mesh != null && n.nodeType != NodeType.LIGHT && n.nodeType != NodeType.CAMERA

    if (selectedNode != null && isRenderableMesh(selectedNode)) return selectedNode
    return allNodes.firstOrNull(::isRenderableMesh)
}

/**
 * Lag-free Full-Page Offline Studio Material Vault (64 seamless procedural PBR materials
 * with cached 3D Draped Cloth & 3D Lit Sphere thumbnails, 5-channel PBR Detail Inspector,
 * Custom Offline Texture Import via zero-permission Android Photo Picker, and Saved Library).
 */
@Composable
fun StudioMaterialVaultScreen(
    selectedNodeName: String?,
    selectedNodeMaterial: MaterialData?,
    savedMaterials: List<SavedMaterialEntity>,
    hideStatusBar: Boolean,
    onApplyVaultMaterial: (MaterialData, String) -> Unit,
    onApplySavedMaterial: (SavedMaterialEntity) -> Unit,
    onSaveCurrentMaterial: (name: String, category: String) -> Unit,
    onDeleteSavedMaterial: (String) -> Unit,
    onPickPbrTexture: (PbrChannelSlot) -> Unit,
    onDismiss: () -> Unit,
    meshNodes: List<SceneNode> = emptyList(),
    onSelectTargetNode: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf(VaultTopTab.VAULT) }
    var inspectedMaterial by remember { mutableStateOf<StudioVaultMaterial?>(null) }
    var showImportPbrDialog by remember { mutableStateOf(false) }
    var showTargetPickerDialog by remember { mutableStateOf(false) }

    val renderableMeshes = remember(meshNodes) {
        meshNodes.filter { it.mesh != null && it.nodeType != NodeType.LIGHT && it.nodeType != NodeType.CAMERA }
    }
    val resolvedTargetNode = remember(selectedNodeName, renderableMeshes) {
        resolveVaultTargetMeshNode(
            selectedNode = renderableMeshes.firstOrNull { it.name == selectedNodeName },
            allNodes = renderableMeshes
        )
    }
    val effectiveTargetName = resolvedTargetNode?.name ?: selectedNodeName
    val effectiveTargetMaterial = resolvedTargetNode?.material ?: selectedNodeMaterial

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<StudioMaterialCategory?>(null) }
    var selectedCondition by remember { mutableStateOf<MaterialCondition?>(null) }
    var selectedUsage by remember { mutableStateOf<MaterialUsage?>(null) }
    var showExtraFilters by remember { mutableStateOf(false) }

    BackHandler {
        when {
            showImportPbrDialog -> showImportPbrDialog = false
            inspectedMaterial != null -> inspectedMaterial = null
            else -> onDismiss()
        }
    }

    val filteredMaterials = remember(searchQuery, selectedCategory, selectedCondition, selectedUsage) {
        StudioMaterialVaultCatalog.filter(
            category = selectedCategory,
            condition = selectedCondition,
            usedFor = selectedUsage,
            search = searchQuery
        )
    }

    val topInsetMod = if (hideStatusBar) {
        Modifier.displayCutoutPadding()
    } else {
        Modifier.statusBarsPadding()
    }

    Surface(
        color = CharcoalCanvas,
        modifier = modifier
            .fillMaxSize()
            .testTag("studio_material_vault_full_page")
    ) {
        Scaffold(
            containerColor = CharcoalCanvas,
            topBar = {
                Surface(
                    color = PanelNearBlack,
                    border = BorderStroke(0.5.dp, HairlineBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(topInsetMod)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    if (inspectedMaterial != null) {
                                        inspectedMaterial = null
                                    } else {
                                        onDismiss()
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("studio_material_vault_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = if (inspectedMaterial != null) "Back to Material Vault" else "Back to Studio",
                                    tint = TextPrimary
                                )
                            }

                            Surface(
                                color = SurfaceCard,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.55f)),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Palette,
                                        contentDescription = null,
                                        tint = StudioCyan,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = inspectedMaterial?.displayName ?: "Studio Material Vault",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (renderableMeshes.isNotEmpty() && effectiveTargetName != null) {
                                        Surface(
                                            onClick = { showTargetPickerDialog = true },
                                            color = StudioCyan.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(0.75.dp, StudioCyan.copy(alpha = 0.5f)),
                                            modifier = Modifier.testTag("vault_target_mesh_selector")
                                        ) {
                                            Text(
                                                text = "Target: $effectiveTargetName ▾",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = StudioCyan,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    } else {
                                        Text(
                                            text = if (effectiveTargetName != null) {
                                                "Target: $effectiveTargetName"
                                            } else {
                                                "Add a 3D mesh to apply PBR"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = { showImportPbrDialog = true },
                                border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.7f)),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .heightIn(min = 40.dp)
                                    .testTag("studio_material_vault_import_pbr_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ImageSearch,
                                    contentDescription = "Import Custom PBR Texture",
                                    tint = StudioCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Import PBR",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = TextPrimary
                                )
                            }
                        }

                        if (inspectedMaterial == null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                StudioFilterChip(
                                    label = "Vault (${StudioMaterialVaultCatalog.materials.size})",
                                    selected = activeTab == VaultTopTab.VAULT,
                                    onClick = { activeTab = VaultTopTab.VAULT },
                                    accentColor = StudioCyan,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .testTag("vault_tab_browse")
                                )
                                StudioFilterChip(
                                    label = "Saved (${savedMaterials.size})",
                                    selected = activeTab == VaultTopTab.SAVED,
                                    onClick = { activeTab = VaultTopTab.SAVED },
                                    accentColor = KeyframeAmber,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .testTag("vault_tab_saved")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .navigationBarsPadding(),
                contentAlignment = Alignment.TopCenter
            ) {
                val activeDetail = inspectedMaterial
                when {
                    activeDetail != null -> {
                        MaterialVaultDetailInspector(
                            material = activeDetail,
                            selectedNodeName = effectiveTargetName,
                            existingMaterial = effectiveTargetMaterial ?: MaterialData(),
                            onSelectSimilar = { inspectedMaterial = it },
                            onApply = { builtMat, label ->
                                resolvedTargetNode?.let { onSelectTargetNode(it.id) }
                                onApplyVaultMaterial(builtMat, label)
                                onDismiss()
                            },
                            onSaveCopy = { builtMat, label ->
                                resolvedTargetNode?.let { onSelectTargetNode(it.id) }
                                onApplyVaultMaterial(builtMat, label)
                                onSaveCurrentMaterial(label, activeDetail.category.shortName)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 760.dp)
                        )
                    }
                    activeTab == VaultTopTab.SAVED -> {
                        MaterialLibrarySheet(
                            materials = savedMaterials,
                            selectedNodeName = effectiveTargetName,
                            onApplyMaterial = { entity ->
                                resolvedTargetNode?.let { onSelectTargetNode(it.id) }
                                onApplySavedMaterial(entity)
                                onDismiss()
                            },
                            onSaveCurrentMaterial = onSaveCurrentMaterial,
                            onDeleteMaterial = onDeleteSavedMaterial,
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 760.dp)
                        )
                    }
                    else -> {
                        MaterialVaultBrowseView(
                            materials = filteredMaterials,
                            searchQuery = searchQuery,
                            selectedCategory = selectedCategory,
                            selectedCondition = selectedCondition,
                            selectedUsage = selectedUsage,
                            showExtraFilters = showExtraFilters,
                            onSearchChange = { searchQuery = it },
                            onSelectCategory = { selectedCategory = it },
                            onSelectCondition = { selectedCondition = it },
                            onSelectUsage = { selectedUsage = it },
                            onToggleExtraFilters = { showExtraFilters = !showExtraFilters },
                            onResetFilters = {
                                searchQuery = ""
                                selectedCategory = null
                                selectedCondition = null
                                selectedUsage = null
                            },
                            onInspect = { inspectedMaterial = it },
                            onQuickApply = { item ->
                                resolvedTargetNode?.let { onSelectTargetNode(it.id) }
                                val built = item.toMaterialData(existing = effectiveTargetMaterial ?: MaterialData())
                                onApplyVaultMaterial(built, item.displayName)
                                onDismiss()
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .widthIn(max = 900.dp)
                        )
                    }
                }
            }
        }
    }

    if (showImportPbrDialog) {
        CustomOfflinePbrImportDialog(
            selectedNodeName = effectiveTargetName,
            onPickSlot = { slot ->
                showImportPbrDialog = false
                onPickPbrTexture(slot)
            },
            onDismiss = { showImportPbrDialog = false }
        )
    }

    if (showTargetPickerDialog && renderableMeshes.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { showTargetPickerDialog = false },
            containerColor = PanelNearBlack,
            title = {
                Text("Select Target 3D Mesh", color = TextPrimary, style = MaterialTheme.typography.titleMedium)
            },
            text = {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.heightIn(max = 280.dp)
                ) {
                    items(renderableMeshes, key = { it.id }) { meshNode ->
                        val isActive = meshNode.id == resolvedTargetNode?.id
                        Surface(
                            onClick = {
                                onSelectTargetNode(meshNode.id)
                                showTargetPickerDialog = false
                            },
                            color = if (isActive) ElectricIndigo.copy(alpha = 0.25f) else SurfaceCard,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (isActive) StudioCyan else HairlineBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("vault_pick_mesh_${meshNode.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = meshNode.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isActive) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = "Active target",
                                        tint = StudioCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTargetPickerDialog = false }) {
                    Text("Close", color = StudioCyan)
                }
            }
        )
    }
}

@Composable
private fun MaterialVaultBrowseView(
    materials: List<StudioVaultMaterial>,
    searchQuery: String,
    selectedCategory: StudioMaterialCategory?,
    selectedCondition: MaterialCondition?,
    selectedUsage: MaterialUsage?,
    showExtraFilters: Boolean,
    onSearchChange: (String) -> Unit,
    onSelectCategory: (StudioMaterialCategory?) -> Unit,
    onSelectCondition: (MaterialCondition?) -> Unit,
    onSelectUsage: (MaterialUsage?) -> Unit,
    onToggleExtraFilters: () -> Unit,
    onResetFilters: () -> Unit,
    onInspect: (StudioVaultMaterial) -> Unit,
    onQuickApply: (StudioVaultMaterial) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeFilterCount = listOfNotNull(selectedCategory, selectedCondition, selectedUsage).size

    Column(
        modifier = modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Search Row + Filter Toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchChange,
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = "Search Vault", tint = TextMuted)
                },
                trailingIcon = if (searchQuery.isNotEmpty()) {
                    {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = TextMuted)
                        }
                    }
                } else null,
                placeholder = { Text("Search 64+ PBR materials (linen, brick, oak, gold...)") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("vault_search_input")
            )

            Surface(
                onClick = onToggleExtraFilters,
                color = if (showExtraFilters || selectedCondition != null || selectedUsage != null) {
                    ElectricIndigo.copy(alpha = 0.25f)
                } else {
                    SurfaceCard
                },
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(
                    1.dp,
                    if (showExtraFilters || selectedCondition != null || selectedUsage != null) StudioCyan else HairlineBorder
                ),
                modifier = Modifier
                    .size(48.dp)
                    .testTag("vault_toggle_filters_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.FilterList,
                        contentDescription = "Condition and usage filters",
                        tint = if (showExtraFilters || selectedCondition != null || selectedUsage != null) StudioCyan else TextPrimary
                    )
                }
            }
        }

        // 13 Universal Categories Strip + All (64)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "cat_all") {
                StudioFilterChip(
                    label = "All (${StudioMaterialVaultCatalog.countByCategory(null)})",
                    selected = selectedCategory == null,
                    onClick = { onSelectCategory(null) },
                    accentColor = StudioCyan,
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("vault_cat_all")
                )
            }
            items(StudioMaterialCategory.entries, key = { it.name }) { cat ->
                val count = remember(cat) { StudioMaterialVaultCatalog.countByCategory(cat) }
                StudioFilterChip(
                    label = "${cat.shortName} ($count)",
                    selected = selectedCategory == cat,
                    onClick = { onSelectCategory(if (selectedCategory == cat) null else cat) },
                    accentColor = if (cat == StudioMaterialCategory.TEXTILES_LEATHER) KeyframeAmber else StudioCyan,
                    modifier = Modifier
                        .height(32.dp)
                        .testTag("vault_cat_${cat.name.lowercase()}")
                )
            }
        }

        // Expandable Condition & Used-For Filter Chips
        if (showExtraFilters || selectedCondition != null || selectedUsage != null) {
            Surface(
                color = PanelNearBlack,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(0.5.dp, HairlineBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Condition & Surface Target",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        if (activeFilterCount > 0 || searchQuery.isNotBlank()) {
                            TextButton(
                                onClick = onResetFilters,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(28.dp).testTag("vault_reset_filters_button")
                            ) {
                                Text("Reset", style = MaterialTheme.typography.labelSmall, color = StudioCyan)
                            }
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MaterialCondition.entries, key = { it.name }) { cond ->
                            StudioFilterChip(
                                label = cond.displayName,
                                selected = selectedCondition == cond,
                                onClick = { onSelectCondition(if (selectedCondition == cond) null else cond) },
                                accentColor = KeyframeAmber,
                                modifier = Modifier
                                    .height(28.dp)
                                    .testTag("vault_cond_${cond.name.lowercase()}")
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MaterialUsage.entries, key = { it.name }) { usage ->
                            StudioFilterChip(
                                label = "For ${usage.displayName}",
                                selected = selectedUsage == usage,
                                onClick = { onSelectUsage(if (selectedUsage == usage) null else usage) },
                                accentColor = SuccessGreen,
                                modifier = Modifier
                                    .height(28.dp)
                                    .testTag("vault_usage_${usage.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }

        // Result Summary Line (strictly non-overlapping across compact mobile widths)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "${materials.size} / ${StudioMaterialVaultCatalog.materials.size} PBR materials",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "Tap to inspect • 1-Tap Apply",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        // Responsive 60 FPS Material Grid
        if (materials.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "No materials match your active filters.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    OutlinedButton(
                        onClick = onResetFilters,
                        border = BorderStroke(1.dp, StudioCyan)
                    ) {
                        Text("Show All 64 Materials", color = StudioCyan)
                    }
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 148.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("vault_materials_grid"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(materials, key = { it.id }) { item ->
                    VaultMaterialGridCard(
                        material = item,
                        onInspect = { onInspect(item) },
                        onQuickApply = { onQuickApply(item) }
                    )
                }
            }
        }
    }
}

@Composable
private fun VaultMaterialGridCard(
    material: StudioVaultMaterial,
    onInspect: () -> Unit,
    onQuickApply: () -> Unit
) {
    val context = LocalContext.current
    var thumbBitmap by remember(material.id) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(material.id) {
        thumbBitmap = MaterialThumbnailRenderer.getOrRenderThumbnail(
            material = material,
            channel = PbrChannelPreview.SWATCH_3D,
            sizePx = 160,
            context = context,
            useDiskCache = true
        )
    }

    Surface(
        onClick = onInspect,
        color = SurfaceCard,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("vault_card_${material.id}")
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(PanelNearBlack),
                contentAlignment = Alignment.Center
            ) {
                val bmp = thumbBitmap
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "${material.displayName} ${material.thumbnailStyle.displayName} preview",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(Color(material.pbrParams.baseColor).copy(alpha = 0.45f))
                    )
                }

                // Style Micro-Badge (Cloth vs Sphere)
                Surface(
                    color = PanelNearBlack.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(0.5.dp, HairlineBorder),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(5.dp)
                ) {
                    Text(
                        text = if (material.thumbnailStyle == ThumbnailStyle.DRAPED_CLOTH) "Cloth" else "3D",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                        color = if (material.thumbnailStyle == ThumbnailStyle.DRAPED_CLOTH) KeyframeAmber else StudioCyan,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }

                // Condition Micro-Badge
                Surface(
                    color = PanelNearBlack.copy(alpha = 0.82f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                ) {
                    Text(
                        text = material.condition.displayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = material.displayName,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${material.category.shortName} • ${material.subCategory}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = onQuickApply,
                colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
                    .testTag("vault_quick_apply_${material.id}")
            ) {
                Text("Apply", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
            }
        }
    }
}

@Composable
private fun MaterialVaultDetailInspector(
    material: StudioVaultMaterial,
    selectedNodeName: String?,
    existingMaterial: MaterialData,
    onSelectSimilar: (StudioVaultMaterial) -> Unit,
    onApply: (MaterialData, String) -> Unit,
    onSaveCopy: (MaterialData, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    var previewChannel by remember(material.id) { mutableStateOf(PbrChannelPreview.SWATCH_3D) }
    var scaleMultiplier by remember(material.id) { mutableFloatStateOf(1.0f) }
    var roughness by remember(material.id) { mutableFloatStateOf(material.pbrParams.roughness) }
    var metallic by remember(material.id) { mutableFloatStateOf(material.pbrParams.metallic) }
    var bumpScale by remember(material.id) { mutableFloatStateOf(material.pbrParams.bumpScale) }
    var wearAmount by remember(material.id) { mutableFloatStateOf(material.pbrParams.wearAmount) }
    var clearcoat by remember(material.id) { mutableFloatStateOf(material.pbrParams.clearcoat) }
    var sssStrength by remember(material.id) { mutableFloatStateOf(material.pbrParams.sssStrength) }
    var tintColor by remember(material.id) { mutableLongStateOf(material.pbrParams.baseColor) }

    val liveParams = remember(
        material.id, scaleMultiplier, roughness, metallic, bumpScale, wearAmount, clearcoat, sssStrength, tintColor
    ) {
        material.pbrParams.copy(
            baseColor = tintColor,
            roughness = roughness,
            metallic = metallic,
            bumpScale = bumpScale,
            triplanarScale = (material.pbrParams.triplanarScale * scaleMultiplier).coerceIn(0.2f, 18.0f),
            wearAmount = wearAmount,
            clearcoat = clearcoat,
            sssStrength = sssStrength
        )
    }

    var heroBitmap by remember(material.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(material.id, previewChannel, liveParams) {
        heroBitmap = MaterialThumbnailRenderer.getOrRenderThumbnail(
            material = material,
            paramsOverride = liveParams,
            channel = previewChannel,
            sizePx = 160,
            context = context,
            useDiskCache = false
        )
    }

    val similarList = remember(material.id) { StudioMaterialVaultCatalog.similarMaterialsFor(material) }

    val buildFinalMaterial: () -> MaterialData = {
        material.toMaterialData(
            existing = existingMaterial,
            scaleMultiplier = scaleMultiplier,
            wearOverride = wearAmount,
            tintColorOverride = tintColor,
            roughnessOverride = roughness,
            metallicOverride = metallic,
            bumpOverride = bumpScale,
            clearcoatOverride = clearcoat,
            sssOverride = sssStrength
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("vault_detail_inspector")
    ) {
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Hero Preview + Metadata Card
            item(key = "hero") {
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StudioFilterChip(
                                label = material.thumbnailStyle.displayName,
                                selected = previewChannel == PbrChannelPreview.SWATCH_3D,
                                onClick = { previewChannel = PbrChannelPreview.SWATCH_3D },
                                accentColor = StudioCyan,
                                modifier = Modifier.weight(1f).height(32.dp).testTag("inspector_toggle_3d")
                            )
                            StudioFilterChip(
                                label = "Flat Tile",
                                selected = previewChannel == PbrChannelPreview.FLAT_TILE,
                                onClick = { previewChannel = PbrChannelPreview.FLAT_TILE },
                                accentColor = KeyframeAmber,
                                modifier = Modifier.weight(1f).height(32.dp).testTag("inspector_toggle_flat")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(164.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(PanelNearBlack)
                                    .border(1.dp, HairlineBorder, RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                val bmp = heroBitmap
                                if (bmp != null && !bmp.isRecycled) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "${material.displayName} ${previewChannel.label}",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Surface(
                                    color = PanelNearBlack.copy(alpha = 0.85f),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                ) {
                                    Text(
                                        text = previewChannel.label,
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = StudioCyan,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = material.category.displayName,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = StudioCyan
                                )
                                MetadataBadgeRow("Type", material.subCategory)
                                MetadataBadgeRow("Origin", material.origin.displayName)
                                MetadataBadgeRow("Condition", material.condition.displayName)
                                MetadataBadgeRow(
                                    "Used For",
                                    material.usedFor.joinToString(", ") { it.displayName }
                                )
                                MetadataBadgeRow("ID", material.id)
                            }
                        }
                    }
                }
            }

            // 5 Clickable PBR Channel Mini-Swatches
            item(key = "channels") {
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "PBR Channel Maps (Tap to Inspect)",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            InspectorChannelSwatches.forEach { channel ->
                                PbrChannelMiniSwatchCard(
                                    material = material,
                                    params = liveParams,
                                    channel = channel,
                                    selected = previewChannel == channel,
                                    onClick = { previewChannel = channel },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Live PBR Parameter Sliders + Color Tint
            item(key = "tuning") {
                Surface(
                    color = SurfaceCard,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Live PBR Tuning",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = TextPrimary
                            )
                            TextButton(
                                onClick = {
                                    scaleMultiplier = 1.0f
                                    roughness = material.pbrParams.roughness
                                    metallic = material.pbrParams.metallic
                                    bumpScale = material.pbrParams.bumpScale
                                    wearAmount = material.pbrParams.wearAmount
                                    clearcoat = material.pbrParams.clearcoat
                                    sssStrength = material.pbrParams.sssStrength
                                    tintColor = material.pbrParams.baseColor
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.testTag("vault_inspector_reset_tuning")
                            ) {
                                Icon(Icons.Rounded.RestartAlt, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Reset", style = MaterialTheme.typography.labelSmall, color = StudioCyan)
                            }
                        }

                        // Color Tint Swatches (Default + 9 Studio Tints)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val tintChoices = listOf(material.pbrParams.baseColor) +
                                VaultQuickTintSwatches.filter { it != material.pbrParams.baseColor }
                            items(tintChoices) { hex ->
                                val isSelected = tintColor == hex
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(Color(hex))
                                        .border(
                                            width = if (isSelected) 2.5.dp else 1.dp,
                                            color = if (isSelected) StudioCyan else HairlineBorder,
                                            shape = CircleShape
                                        )
                                        .clickable { tintColor = hex },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (isSelected) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = "Selected tint",
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }
                        }

                        StudioProSlider(
                            label = "Tiling Scale",
                            value = scaleMultiplier,
                            valueRange = 0.25f..4.0f,
                            onValueChange = { scaleMultiplier = it },
                            defaultValue = 1.0f,
                            valueText = String.format(Locale.US, "%.2fx", scaleMultiplier),
                            accentColor = StudioCyan,
                            modifier = Modifier.testTag("vault_slider_scale")
                        )
                        StudioProSlider(
                            label = "Bump / Relief",
                            value = bumpScale,
                            valueRange = 0f..1.5f,
                            onValueChange = { bumpScale = it },
                            defaultValue = material.pbrParams.bumpScale,
                            valueText = "${(bumpScale * 100f).toInt()}%",
                            accentColor = KeyframeAmber,
                            modifier = Modifier.testTag("vault_slider_bump")
                        )
                        StudioProSlider(
                            label = "Roughness",
                            value = roughness,
                            valueRange = 0.04f..1.0f,
                            onValueChange = { roughness = it },
                            defaultValue = material.pbrParams.roughness,
                            valueText = String.format(Locale.US, "%.2f", roughness),
                            accentColor = StudioCyan,
                            modifier = Modifier.testTag("vault_slider_roughness")
                        )
                        StudioProSlider(
                            label = "Metallic",
                            value = metallic,
                            valueRange = 0f..1.0f,
                            onValueChange = { metallic = it },
                            defaultValue = material.pbrParams.metallic,
                            valueText = "${(metallic * 100f).toInt()}%",
                            accentColor = StudioCyan,
                            modifier = Modifier.testTag("vault_slider_metallic")
                        )
                        StudioProSlider(
                            label = "Weathering / Wear",
                            value = wearAmount,
                            valueRange = 0f..1.0f,
                            onValueChange = { wearAmount = it },
                            defaultValue = material.pbrParams.wearAmount,
                            valueText = "${(wearAmount * 100f).toInt()}%",
                            accentColor = KeyframeAmber,
                            modifier = Modifier.testTag("vault_slider_wear")
                        )
                        StudioProSlider(
                            label = "Clearcoat Gloss",
                            value = clearcoat,
                            valueRange = 0f..1.0f,
                            onValueChange = { clearcoat = it },
                            defaultValue = material.pbrParams.clearcoat,
                            valueText = "${(clearcoat * 100f).toInt()}%",
                            accentColor = StudioCyan,
                            modifier = Modifier.testTag("vault_slider_clearcoat")
                        )
                        StudioProSlider(
                            label = "SSS / Soft Sheen",
                            value = sssStrength,
                            valueRange = 0f..1.0f,
                            onValueChange = { sssStrength = it },
                            defaultValue = material.pbrParams.sssStrength,
                            valueText = "${(sssStrength * 100f).toInt()}%",
                            accentColor = KeyframeAmber,
                            modifier = Modifier.testTag("vault_slider_sss")
                        )
                    }
                }
            }

            // Similar Materials Carousel
            if (similarList.isNotEmpty()) {
                item(key = "similar") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Similar Materials",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = TextPrimary
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(similarList, key = { it.id }) { sim ->
                                SimilarMaterialChipCard(
                                    material = sim,
                                    onClick = { onSelectSimilar(sim) }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Sticky Bottom CTA Bar
        HorizontalDivider(color = HairlineBorder)
        Surface(
            color = PanelNearBlack,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedButton(
                    onClick = { onSaveCopy(buildFinalMaterial(), material.displayName) },
                    border = BorderStroke(1.dp, StudioCyan),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("vault_inspector_save_button")
                ) {
                    Icon(Icons.Rounded.BookmarkAdd, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save", color = TextPrimary)
                }

                Button(
                    onClick = { onApply(buildFinalMaterial(), material.displayName) },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricIndigo),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("vault_inspector_apply_button")
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = KeyframeAmber, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = if (selectedNodeName != null) "Apply to $selectedNodeName" else "Apply to Selected",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PbrChannelMiniSwatchCard(
    material: StudioVaultMaterial,
    params: VaultPbrParams,
    channel: PbrChannelPreview,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var bmp by remember(material.id, channel) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(material.id, channel, params) {
        bmp = MaterialThumbnailRenderer.getOrRenderThumbnail(
            material = material,
            paramsOverride = params,
            channel = channel,
            sizePx = 64,
            useDiskCache = false
        )
    }

    val shortLabel = when (channel) {
        PbrChannelPreview.ALBEDO -> "Albedo"
        PbrChannelPreview.NORMAL -> "Normal"
        PbrChannelPreview.ROUGHNESS -> "Rough"
        PbrChannelPreview.HEIGHT -> "Bump"
        PbrChannelPreview.AO -> "AO"
        else -> channel.label
    }

    Surface(
        onClick = onClick,
        color = PanelNearBlack,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(
            width = if (selected) 1.5.dp else 0.75.dp,
            color = if (selected) StudioCyan else HairlineBorder
        ),
        modifier = modifier.testTag("vault_channel_${channel.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier.padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(CharcoalCanvas),
                contentAlignment = Alignment.Center
            ) {
                val rendered = bmp
                if (rendered != null && !rendered.isRecycled) {
                    Image(
                        bitmap = rendered.asImageBitmap(),
                        contentDescription = "$shortLabel channel map",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Text(
                text = shortLabel,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = if (selected) StudioCyan else TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SimilarMaterialChipCard(
    material: StudioVaultMaterial,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    var bmp by remember(material.id) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(material.id) {
        bmp = MaterialThumbnailRenderer.getOrRenderThumbnail(
            material = material,
            channel = PbrChannelPreview.SWATCH_3D,
            sizePx = 96,
            context = context,
            useDiskCache = true
        )
    }

    Surface(
        onClick = onClick,
        color = SurfaceCard,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder),
        modifier = Modifier
            .width(116.dp)
            .testTag("vault_similar_${material.id}")
    ) {
        Column(
            modifier = Modifier.padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(PanelNearBlack),
                contentAlignment = Alignment.Center
            ) {
                val rendered = bmp
                if (rendered != null && !rendered.isRecycled) {
                    Image(
                        bitmap = rendered.asImageBitmap(),
                        contentDescription = material.displayName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
            Text(
                text = material.displayName,
                style = MaterialTheme.typography.labelSmall,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MetadataBadgeRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

@Composable
private fun CustomOfflinePbrImportDialog(
    selectedNodeName: String?,
    onPickSlot: (PbrChannelSlot) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SurfaceCard,
        title = {
            Text(
                text = "Import Custom Offline PBR Map",
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (selectedNodeName != null) {
                        "Pick an image from your device using the zero-permission Android Photo Picker to bind to \"$selectedNodeName\"."
                    } else {
                        "Select a 3D object first, then pick Albedo, Normal, Roughness, or Metallic maps via Android Photo Picker."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                listOf(
                    PbrChannelSlot.ALBEDO to "Base Color / Albedo Map",
                    PbrChannelSlot.NORMAL to "Tangent Normal / Bump Map",
                    PbrChannelSlot.ROUGHNESS to "Surface Roughness Map",
                    PbrChannelSlot.METALLIC to "Metallic Reflectivity Map"
                ).forEach { (slot, desc) ->
                    OutlinedButton(
                        onClick = { onPickSlot(slot) },
                        border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.6f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp)
                            .testTag("vault_import_slot_${slot.name.lowercase()}")
                    ) {
                        Text(desc, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = StudioCyan)
            }
        }
    )
}
