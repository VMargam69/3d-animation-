package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.PanelStyle
import com.example.engine.model.Environment3DFactory
import com.example.engine.model.NodeType
import com.example.engine.model.SceneDocument
import com.example.engine.model.SceneNode
import com.example.ui.components.StudioGlassSurface
import com.example.ui.theme.DangerRed
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.KeyframeAmber
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.SurfaceCard
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

private val CHARACTER_VIRTUAL_SUBPARTS = listOf(
    "Body" to "spine",
    "Eyebrow" to "head",
    "Eyes" to "head",
    "Hair" to "head",
    "Clothing" to "hips",
    "Sneakers" to "r_shin"
)

@Composable
fun SceneOutlinerPanel(
    scene: SceneDocument,
    selectedNodeId: String?,
    multiSelectedNodeIds: Set<String>,
    onSelectNode: (String, String?) -> Unit,
    onToggleMultiSelect: (String) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onRenameNode: (String, String) -> Unit,
    onAttachToBone: (nodeId: String, targetCharId: String, boneId: String) -> Unit,
    onDetachFromParent: (String) -> Unit,
    onGroupSelected: () -> Unit,
    onBatchToggleVisibility: () -> Unit = {},
    onBatchDeleteSelected: () -> Unit = {},
    onToggleLayerVisibility: (String) -> Unit = {},
    onToggleLayerRender: (String) -> Unit = {},
    onToggleNodeRender: (String) -> Unit = {},
    onMoveNodeToCollection: (nodeId: String, collectionName: String) -> Unit = { _, _ -> },
    onCreateCollection: (String) -> Unit = {},
    customCollections: List<String> = emptyList(),
    onClearLayer: (String) -> Unit = {},
    onDuplicateSelectedLinked: () -> Unit = {},
    onClose: () -> Unit,
    panelStyle: PanelStyle = PanelStyle.SOLID,
    isPortraitDocked: Boolean = false,
    isCompactHeight: Boolean = false,
    onToggleCompactHeight: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val allVisibleNodes = remember(scene.nodes) {
        scene.nodes.filter { it.categoryTag != Environment3DFactory.ENV_NODE_TAG }
    }
    var searchQuery by remember { mutableStateOf("") }
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var newGroupNameDraft by remember { mutableStateOf("") }

    val layerNames = remember(allVisibleNodes, customCollections) {
        (allVisibleNodes.map { it.layerName.ifBlank { "Default" } } + customCollections)
            .distinct()
    }
    val allAssignableCollections = remember(layerNames) {
        (listOf("Character", "Armor", "Weapons", "Props", "Environment", "Default") + layerNames).distinct()
    }
    var activeLayerFilter by remember { mutableStateOf<String?>(null) }
    val effectiveLayerFilter = activeLayerFilter?.takeIf { it in layerNames }
    val visibleNodes = remember(allVisibleNodes, effectiveLayerFilter, searchQuery) {
        val q = searchQuery.trim().lowercase()
        allVisibleNodes.filter { n ->
            val layerOk = effectiveLayerFilter == null || n.layerName.ifBlank { "Default" } == effectiveLayerFilter
            val searchOk = q.isEmpty() || n.name.lowercase().contains(q) || n.layerName.lowercase().contains(q)
            layerOk && searchOk
        }
    }
    val selectedNode = remember(allVisibleNodes, selectedNodeId) {
        allVisibleNodes.firstOrNull { it.id == selectedNodeId }
    }
    val characters = remember(allVisibleNodes) {
        allVisibleNodes.filter { it.skeleton != null && it.skeleton.bones.isNotEmpty() }
    }
    val childrenByParent = remember(visibleNodes) {
        visibleNodes.groupBy { it.parentId }
    }
    val expandedMap = remember { mutableStateMapOf<String, Boolean>() }
    val collectionExpandedMap = remember { mutableStateMapOf<String, Boolean>() }
    var renameTarget by remember { mutableStateOf<SceneNode?>(null) }
    var renameDraft by remember { mutableStateOf("") }

    StudioGlassSurface(
        panelStyle = panelStyle,
        shape = RectangleShape,
        showBorder = false,
        modifier = modifier
            .fillMaxHeight()
            .fillMaxWidth()
            .testTag("scene_outliner_panel")
    ) {
        Row(modifier = Modifier.fillMaxHeight().fillMaxWidth()) {
            if (!isPortraitDocked) {
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(HairlineBorder)
                )
            }
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (isPortraitDocked) {
                    HorizontalDivider(color = HairlineBorder, thickness = 1.dp)
                }
            if (isPortraitDocked) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.24f))
                    )
                }
            }
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.White.copy(alpha = 0.04f))
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Scene (${visibleNodes.size})",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                if (isPortraitDocked && onToggleCompactHeight != null) {
                    Surface(
                        onClick = onToggleCompactHeight,
                        shape = RoundedCornerShape(10.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier
                            .height(36.dp)
                            .testTag("outliner_height_toggle_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = if (isCompactHeight) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                contentDescription = if (isCompactHeight) "Expand to Half height" else "Shrink to Compact height",
                                tint = StudioCyan,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = if (isCompactHeight) "Half" else "Compact",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.size(48.dp).testTag("outliner_close_button")
                ) {
                    Icon(
                        imageVector = if (isPortraitDocked) Icons.Rounded.Close else Icons.Rounded.ChevronRight,
                        contentDescription = "Collapse Outliner",
                        tint = TextSecondary
                    )
                }
            }

            // Multi-Select Batch Action Bar (Group / Hide / Delete when 2+ items checked)
            if (multiSelectedNodeIds.size >= 2) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ElectricIndigo.copy(alpha = 0.14f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onGroupSelected,
                        shape = RoundedCornerShape(8.dp),
                        color = ElectricIndigo,
                        modifier = Modifier.weight(1f).height(30.dp).testTag("outliner_group_selected_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Group (${multiSelectedNodeIds.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        onClick = onBatchToggleVisibility,
                        shape = RoundedCornerShape(8.dp),
                        color = SurfaceCard,
                        border = BorderStroke(1.dp, HairlineBorder),
                        modifier = Modifier.height(30.dp).testTag("outliner_batch_hide_button")
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.VisibilityOff, contentDescription = "Hide selected", tint = StudioCyan, modifier = Modifier.size(15.dp))
                        }
                    }
                    Surface(
                        onClick = onBatchDeleteSelected,
                        shape = RoundedCornerShape(8.dp),
                        color = DangerRed.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.7f)),
                        modifier = Modifier.height(30.dp).testTag("outliner_batch_delete_button")
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete selected", tint = DangerRed, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            HorizontalDivider(color = HairlineBorder)

            // Scene Layers Bar (Filter + Visibility Eye + Clear Layer)
            if (layerNames.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = StudioCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Surface(
                        onClick = { activeLayerFilter = null },
                        shape = RoundedCornerShape(8.dp),
                        color = if (effectiveLayerFilter == null) ElectricIndigo.copy(alpha = 0.28f) else SurfaceCard,
                        border = BorderStroke(1.dp, if (effectiveLayerFilter == null) ElectricIndigo else HairlineBorder),
                        modifier = Modifier.height(28.dp).testTag("outliner_layer_all")
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                            Text("All", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                        }
                    }
                    layerNames.forEach { layer ->
                        val isHidden = layer in scene.hiddenLayers
                        val isActive = effectiveLayerFilter == layer
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                isHidden -> SurfaceCard.copy(alpha = 0.45f)
                                isActive -> StudioCyan.copy(alpha = 0.22f)
                                else -> SurfaceCard
                            },
                            border = BorderStroke(
                                1.dp,
                                when {
                                    isActive -> StudioCyan
                                    isHidden -> HairlineBorder.copy(alpha = 0.5f)
                                    else -> HairlineBorder
                                }
                            ),
                            modifier = Modifier.height(28.dp).testTag("outliner_layer_${layer.lowercase().replace(' ', '_')}")
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 8.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = layer,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isHidden) TextMuted else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.clickable {
                                        activeLayerFilter = if (isActive) null else layer
                                    }
                                )
                                IconButton(
                                    onClick = { onToggleLayerVisibility(layer) },
                                    modifier = Modifier.size(24.dp).testTag("outliner_layer_vis_${layer.lowercase().replace(' ', '_')}")
                                ) {
                                    Icon(
                                        imageVector = if (isHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = if (isHidden) "Show layer $layer" else "Hide layer $layer",
                                        tint = if (isHidden) TextMuted else StudioCyan,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }
                        }
                    }
                    if (effectiveLayerFilter != null) {
                        Surface(
                            onClick = {
                                onClearLayer(effectiveLayerFilter)
                                activeLayerFilter = null
                            },
                            shape = RoundedCornerShape(8.dp),
                            color = DangerRed.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.55f)),
                            modifier = Modifier.height(28.dp).testTag("outliner_clear_layer_button")
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                Text("Clear Layer", style = MaterialTheme.typography.labelSmall, color = DangerRed)
                            }
                        }
                    }
                }
            }

            // Quick Duplicate Linked action for selected mesh node
            if (selectedNode?.mesh != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onDuplicateSelectedLinked,
                        shape = RoundedCornerShape(8.dp),
                        color = StudioCyan.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth().height(30.dp).testTag("outliner_duplicate_linked_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(13.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Duplicate Linked (${selectedNode.name})",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Search filter + New Collection Group button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search objects or groups…", style = MaterialTheme.typography.labelSmall, color = TextMuted) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextMuted, modifier = Modifier.size(16.dp)) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.labelSmall,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StudioCyan,
                        unfocusedBorderColor = HairlineBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = SurfaceElevated,
                        unfocusedContainerColor = SurfaceElevated
                    ),
                    modifier = Modifier.weight(1f).height(44.dp).testTag("outliner_search_input")
                )
                IconButton(
                    onClick = {
                        newGroupNameDraft = ""
                        showCreateGroupDialog = true
                    },
                    modifier = Modifier.size(44.dp).testTag("outliner_add_collection_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CreateNewFolder,
                        contentDescription = "New collection group",
                        tint = StudioCyan,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            HorizontalDivider(color = HairlineBorder)

            // Hierarchical Grouped Collection Tree List
            val visibleIds = remember(visibleNodes) { visibleNodes.map { it.id }.toSet() }
            val rootNodes = remember(visibleNodes, visibleIds) {
                visibleNodes.filter { it.parentId == null || it.parentId !in visibleIds }
            }
            val groupedRoots = remember(rootNodes, layerNames, effectiveLayerFilter) {
                val map = linkedMapOf<String, MutableList<SceneNode>>()
                val targetCollections = if (effectiveLayerFilter != null) listOf(effectiveLayerFilter) else layerNames
                targetCollections.forEach { col -> map[col] = mutableListOf() }
                rootNodes.forEach { n ->
                    val col = n.layerName.ifBlank { "Default" }
                    map.getOrPut(col) { mutableListOf() }.add(n)
                }
                map
            }
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                fun emitTree(nodes: List<SceneNode>, depth: Int, visited: MutableSet<String>) {
                    nodes.forEach { node ->
                        if (!visited.add(node.id)) return@forEach
                        val childNodes = childrenByParent[node.id].orEmpty()
                        val hasVirtualParts = node.nodeType == NodeType.CHARACTER && node.skeleton != null
                        val hasChildren = childNodes.isNotEmpty() || hasVirtualParts
                        val isExpanded = expandedMap[node.id] ?: (depth == 0 && node.nodeType == NodeType.GROUP)

                        item(key = "node_${node.id}") {
                            OutlinerNodeRow(
                                node = node,
                                depth = depth,
                                isSelected = node.id == selectedNodeId,
                                isMultiChecked = node.id in multiSelectedNodeIds,
                                hasChildren = hasChildren,
                                isExpanded = isExpanded,
                                characters = characters,
                                collections = allAssignableCollections,
                                onToggleExpand = { expandedMap[node.id] = !isExpanded },
                                onSelect = { onSelectNode(node.id, null) },
                                onToggleMulti = { onToggleMultiSelect(node.id) },
                                onToggleVisibility = { onToggleVisibility(node.id) },
                                onToggleRender = { onToggleNodeRender(node.id) },
                                onMoveToCollection = { col -> onMoveNodeToCollection(node.id, col) },
                                onStartRename = {
                                    renameTarget = node
                                    renameDraft = node.name
                                },
                                onAttachToBone = { charId, boneId -> onAttachToBone(node.id, charId, boneId) },
                                onDetach = { onDetachFromParent(node.id) }
                            )
                        }

                        if (isExpanded) {
                            if (hasVirtualParts) {
                                CHARACTER_VIRTUAL_SUBPARTS.forEach { (partLabel, boneId) ->
                                    item(key = "sub_${node.id}_$partLabel") {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(34.dp)
                                                .clickable { onSelectNode(node.id, boneId) }
                                                .padding(start = ((depth + 1) * 16 + 24).dp, end = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ViewInAr,
                                                contentDescription = null,
                                                tint = TextMuted,
                                                modifier = Modifier.size(13.dp)
                                            )
                                            Text(
                                                text = partLabel,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = TextSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            emitTree(childNodes, depth + 1, visited)
                        }
                    }
                }

                val visited = HashSet<String>()
                groupedRoots.forEach { (collectionName, colNodes) ->
                    val colExpanded = collectionExpandedMap[collectionName] ?: true
                    val colHidden = collectionName in scene.hiddenLayers
                    val colRenderOff = collectionName in scene.renderDisabledLayers
                    item(key = "collection_$collectionName") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(36.dp)
                                .background(Color.White.copy(alpha = 0.04f))
                                .clickable { collectionExpandedMap[collectionName] = !colExpanded }
                                .padding(horizontal = 8.dp)
                                .testTag("outliner_collection_${collectionName.lowercase().replace(' ', '_')}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (colExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.ChevronRight,
                                contentDescription = "Toggle collection $collectionName",
                                tint = TextSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = if (colHidden) TextMuted else KeyframeAmber,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "$collectionName (${colNodes.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (colHidden) TextMuted else TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onToggleLayerVisibility(collectionName) },
                                modifier = Modifier.size(28.dp).testTag("outliner_col_eye_${collectionName.lowercase().replace(' ', '_')}")
                            ) {
                                Icon(
                                    imageVector = if (colHidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Toggle viewport visibility for $collectionName",
                                    tint = if (colHidden) TextMuted else StudioCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            IconButton(
                                onClick = { onToggleLayerRender(collectionName) },
                                modifier = Modifier.size(28.dp).testTag("outliner_col_render_${collectionName.lowercase().replace(' ', '_')}")
                            ) {
                                Icon(
                                    imageVector = if (colRenderOff) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam,
                                    contentDescription = "Toggle render export visibility for $collectionName",
                                    tint = if (colRenderOff) DangerRed else KeyframeAmber,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }
                    if (colExpanded) {
                        emitTree(colNodes, 1, visited)
                    }
                }
            }
        }
        }
    }

    if (showCreateGroupDialog) {
        AlertDialog(
            onDismissRequest = { showCreateGroupDialog = false },
            containerColor = SurfaceElevated,
            title = { Text("New Collection Group", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = newGroupNameDraft,
                    onValueChange = { newGroupNameDraft = it },
                    singleLine = true,
                    label = { Text("Group name (e.g., Armor, Weapons)") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreateCollection(newGroupNameDraft)
                        showCreateGroupDialog = false
                    }
                ) { Text("Create", color = StudioCyan) }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroupDialog = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = SurfaceElevated,
            title = { Text("Rename Object", color = TextPrimary) },
            text = {
                OutlinedTextField(
                    value = renameDraft,
                    onValueChange = { renameDraft = it },
                    singleLine = true,
                    label = { Text("Object name") }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameNode(target.id, renameDraft)
                        renameTarget = null
                    }
                ) { Text("Save", color = StudioCyan) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel", color = TextSecondary) }
            }
        )
    }
}

@Composable
private fun OutlinerNodeRow(
    node: SceneNode,
    depth: Int,
    isSelected: Boolean,
    isMultiChecked: Boolean,
    hasChildren: Boolean,
    isExpanded: Boolean,
    characters: List<SceneNode>,
    collections: List<String>,
    onToggleExpand: () -> Unit,
    onSelect: () -> Unit,
    onToggleMulti: () -> Unit,
    onToggleVisibility: () -> Unit,
    onToggleRender: () -> Unit,
    onMoveToCollection: (String) -> Unit,
    onStartRename: () -> Unit,
    onAttachToBone: (charId: String, boneId: String) -> Unit,
    onDetach: () -> Unit
) {
    var attachMenuOpen by remember { mutableStateOf(false) }
    var collectionMenuOpen by remember { mutableStateOf(false) }

    val icon = when (node.nodeType) {
        NodeType.CHARACTER -> Icons.Rounded.AccessibilityNew
        NodeType.LIGHT -> Icons.Rounded.Lightbulb
        NodeType.CAMERA -> Icons.Rounded.Videocam
        NodeType.TEXT_3D -> Icons.Rounded.Title
        NodeType.MEDIA_PLANE -> Icons.Rounded.MovieFilter
        NodeType.GROUP -> Icons.Rounded.FolderOpen
        NodeType.MESH -> Icons.Rounded.ViewInAr
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .background(if (isSelected) ElectricIndigo.copy(alpha = 0.24f) else Color.Transparent)
            .clickable(onClick = onSelect)
            .padding(start = (depth * 12 + 4).dp, end = 4.dp)
            .testTag("outliner_row_${node.id}"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasChildren) {
            IconButton(onClick = onToggleExpand, modifier = Modifier.size(26.dp)) {
                Icon(
                    imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.ChevronRight,
                    contentDescription = "Expand or collapse",
                    tint = TextSecondary,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else {
            Spacer(Modifier.width(20.dp))
        }

        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isSelected) StudioCyan else TextSecondary,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(5.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = node.name,
                style = MaterialTheme.typography.bodySmall,
                color = if (node.visible) TextPrimary else TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!node.parentBoneId.isNullOrBlank()) {
                Text(
                    text = "↳ ${node.parentBoneId}",
                    style = MaterialTheme.typography.labelSmall,
                    color = KeyframeAmber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Move to Collection menu
        Box {
            IconButton(
                onClick = { collectionMenuOpen = true },
                modifier = Modifier.size(26.dp).testTag("outliner_move_col_${node.id}")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                    contentDescription = "Move to collection",
                    tint = TextMuted,
                    modifier = Modifier.size(14.dp)
                )
            }
            DropdownMenu(
                expanded = collectionMenuOpen,
                onDismissRequest = { collectionMenuOpen = false },
                containerColor = SurfaceCard
            ) {
                collections.forEach { col ->
                    DropdownMenuItem(
                        text = { Text("Move to $col", color = TextPrimary) },
                        onClick = {
                            collectionMenuOpen = false
                            onMoveToCollection(col)
                        }
                    )
                }
            }
        }

        // Attach / Detach to Character Bone
        val attachTargets = characters.filter { it.id != node.id }
        val canAttach = node.nodeType != NodeType.CHARACTER && attachTargets.isNotEmpty()
        if (canAttach) {
            Box {
                IconButton(
                    onClick = {
                        if (node.parentBoneId != null) onDetach() else attachMenuOpen = true
                    },
                    modifier = Modifier.size(26.dp).testTag("outliner_attach_${node.id}")
                ) {
                    Icon(
                        imageVector = if (node.parentBoneId != null) Icons.Rounded.LinkOff else Icons.Rounded.Link,
                        contentDescription = if (node.parentBoneId != null) "Detach from bone" else "Attach to character bone",
                        tint = if (node.parentBoneId != null) KeyframeAmber else TextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                }
                DropdownMenu(
                    expanded = attachMenuOpen,
                    onDismissRequest = { attachMenuOpen = false },
                    containerColor = SurfaceCard
                ) {
                    attachTargets.forEach { ch ->
                        val quickBones = listOf(
                            "Right Hand" to "r_forearm",
                            "Left Hand" to "l_forearm",
                            "Head" to "head",
                            "Spine / Back" to "spine"
                        )
                        quickBones.forEach { (bLabel, bId) ->
                            DropdownMenuItem(
                                text = { Text("${ch.name} → $bLabel", color = TextPrimary) },
                                onClick = {
                                    attachMenuOpen = false
                                    onAttachToBone(ch.id, bId)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Inline Rename
        IconButton(onClick = onStartRename, modifier = Modifier.size(26.dp)) {
            Icon(Icons.Rounded.Edit, contentDescription = "Rename", tint = TextMuted, modifier = Modifier.size(14.dp))
        }

        // Viewport Visibility Eye
        IconButton(onClick = onToggleVisibility, modifier = Modifier.size(26.dp).testTag("outliner_vis_${node.id}")) {
            Icon(
                imageVector = if (node.visible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                contentDescription = "Toggle viewport visibility",
                tint = if (node.visible) StudioCyan else TextMuted,
                modifier = Modifier.size(14.dp)
            )
        }

        // Export Render Camera Toggle
        IconButton(onClick = onToggleRender, modifier = Modifier.size(26.dp).testTag("outliner_render_${node.id}")) {
            Icon(
                imageVector = if (node.renderEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                contentDescription = "Toggle render export visibility",
                tint = if (node.renderEnabled) KeyframeAmber else DangerRed,
                modifier = Modifier.size(14.dp)
            )
        }

        // Multi-Select Checkbox
        Checkbox(
            checked = isMultiChecked,
            onCheckedChange = { onToggleMulti() },
            colors = CheckboxDefaults.colors(
                checkedColor = ElectricIndigo,
                uncheckedColor = TextMuted
            ),
            modifier = Modifier.size(28.dp)
        )
    }
}
