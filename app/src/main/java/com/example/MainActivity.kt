package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.DraftRigProjectPackager
import com.example.data.OrientationPreference
import com.example.engine.model.PbrChannelSlot
import java.io.File
import com.example.ui.components.BlenderWorkflowGuideDialog
import com.example.ui.components.ImportInspectionDialog
import com.example.ui.screens.AssetBrowserScreen
import com.example.ui.screens.CharacterCreatorScreen
import com.example.ui.screens.CharacterLibraryScreen
import com.example.ui.screens.EditorScreen
import com.example.ui.screens.ProjectsHubScreen
import com.example.ui.screens.StudioSettingsSheet
import com.example.ui.theme.CharcoalCanvas
import com.example.ui.theme.DraftRigTheme
import com.example.ui.theme.ElectricIndigo
import com.example.ui.theme.ElectricIndigoContainer
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.PanelNearBlack
import com.example.ui.theme.StudioCyan
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.viewmodel.AppDestination
import com.example.viewmodel.HubTab
import com.example.viewmodel.StudioAppViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

object ExternalModelUriValidator {
    val SUPPORTED_EXTENSIONS: Set<String> = setOf(
        "glb", "vrm", "gltf", "obj", "fbx", "3mf", "stl", "ply", "dae", "off", "blend", "zip"
    )
    const val UNSUPPORTED_FORMAT_MESSAGE: String =
        "Unsupported file format. Supported 3D formats: .glb, .vrm, .gltf, .obj, .fbx, .3mf, .stl, .ply, .dae, .off, .blend, .zip"

    fun extractExtension(fileName: String?): String? {
        val clean = fileName
            ?.trim()
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        val dotIndex = clean.lastIndexOf('.')
        if (dotIndex < 0 || dotIndex >= clean.lastIndex) return null
        return clean.substring(dotIndex + 1).lowercase()
    }

    /**
     * Validates an external filename before handing the URI to [com.example.engine.io.ModelImporter]:
     * - Clearly supported 3D extensions are accepted.
     * - Opaque / extensionless `content://` URIs (no dot/extension) are allowed through so
     *   [com.example.engine.io.ModelImporter] can perform magic-header and content sniffing.
     * - Clearly non-3D extensions (`.pdf`, `.jpg`, `.mp4`, `.apk`, etc.) are rejected immediately.
     */
    fun isSupportedExternalModelFileName(fileName: String?): Boolean {
        val ext = extractExtension(fileName) ?: return true
        return ext in SUPPORTED_EXTENSIONS
    }

    /**
     * Extracts the incoming model [Uri] from either [Intent.ACTION_VIEW] (`intent.data`) or
     * [Intent.ACTION_SEND] (`Intent.EXTRA_STREAM`, falling back to `clipData`).
     */
    fun extractExternalUri(intent: Intent?): Uri? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            else -> null
        }
    }

    fun resolveDisplayName(context: Context, uri: Uri): String? {
        val queried = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val colIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (colIdx >= 0) cursor.getString(colIdx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
        return queried?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment
    }

    fun isDraftRigFileName(fileName: String?): Boolean =
        extractExtension(fileName) == DraftRigProjectPackager.FILE_EXTENSION

    /**
     * Detects `.draftrig` project archives by extension or by peeking the 8-byte proprietary
     * `"DR3D0001"` magic header from opaque `content://` URIs.
     */
    fun isDraftRigUri(context: Context, uri: Uri, displayName: String?): Boolean {
        if (isDraftRigFileName(displayName)) return true
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArray(DraftRigProjectPackager.MAGIC_HEADER.size)
                var offset = 0
                while (offset < buf.size) {
                    val n = stream.read(buf, offset, buf.size - offset)
                    if (n <= 0) break
                    offset += n
                }
                offset == buf.size && DraftRigProjectPackager.isDraftRigHeader(buf)
            } ?: false
        }.getOrDefault(false)
    }
}

class MainActivity : ComponentActivity() {
    private var studioViewModel: StudioAppViewModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val vm = ViewModelProvider(this)[StudioAppViewModel::class.java]
        studioViewModel = vm
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        setContent {
            val settings by remember(vm) {
                vm.uiState.map { it.studioSettings }.distinctUntilChanged()
            }.collectAsStateWithLifecycle(initialValue = vm.uiState.value.studioSettings)

            LaunchedEffect(settings.orientation) {
                requestedOrientation = when (settings.orientation) {
                    OrientationPreference.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    OrientationPreference.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    OrientationPreference.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            }

            LaunchedEffect(settings.hideStatusBar) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                if (settings.hideStatusBar) {
                    controller.systemBarsBehavior =
                        WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(WindowInsetsCompat.Type.statusBars())
                } else {
                    controller.show(WindowInsetsCompat.Type.statusBars())
                }
            }

            DraftRigTheme {
                val baseDensity = LocalDensity.current
                val scale = settings.uiScale.scale
                CompositionLocalProvider(
                    LocalDensity provides Density(
                        density = baseDensity.density * scale,
                        fontScale = baseDensity.fontScale * scale
                    )
                ) {
                    DraftRigStudioRoot(viewModel = vm)
                }
            }
        }
        if (savedInstanceState == null) {
            handleExternalModelIntent(intent, vm)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val vm = studioViewModel ?: ViewModelProvider(this)[StudioAppViewModel::class.java].also {
            studioViewModel = it
        }
        handleExternalModelIntent(intent, vm)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        studioViewModel?.onSystemTrimMemory(level)
    }

    private fun handleExternalModelIntent(incomingIntent: Intent?, vm: StudioAppViewModel) {
        if (incomingIntent == null) return
        if (incomingIntent.getBooleanExtra(EXTRA_EXTERNAL_URI_HANDLED, false)) return
        val uri = ExternalModelUriValidator.extractExternalUri(incomingIntent) ?: return
        incomingIntent.putExtra(EXTRA_EXTERNAL_URI_HANDLED, true)

        val displayName = ExternalModelUriValidator.resolveDisplayName(this, uri)
        if (ExternalModelUriValidator.isDraftRigUri(this, uri, displayName)) {
            vm.importDraftRigProject(uri)
        } else if (ExternalModelUriValidator.isSupportedExternalModelFileName(displayName)) {
            val addToScene = vm.uiState.value.destination == AppDestination.EDITOR
            vm.importExternalModel(uri, addToCurrentScene = addToScene)
        } else {
            vm.showToastMessage(ExternalModelUriValidator.UNSUPPORTED_FORMAT_MESSAGE)
        }
    }

    internal companion object {
        const val EXTRA_EXTERNAL_URI_HANDLED = "com.example.EXTRA_EXTERNAL_URI_HANDLED"

        fun shareDraftRigFile(context: Context, file: File) {
            runCatching {
                val shareUri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    file
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "application/octet-stream"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    putExtra(Intent.EXTRA_SUBJECT, file.name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share DraftRig 3D Project"))
            }
        }
    }
}

@Composable
private fun DraftRigStudioRoot(
    viewModel: StudioAppViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val assets by viewModel.libraryAssets.collectAsStateWithLifecycle()
    val savedPoses by viewModel.savedPoses.collectAsStateWithLifecycle()
    val savedMaterials by viewModel.savedMaterials.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showBlenderGuide by remember { mutableStateOf(false) }

    val context = LocalContext.current

    // Zero-permission SAF OpenDocument launcher for Blender 3D models (.glb, .gltf, .obj, .stl)
    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importExternalModel(uri, addToCurrentScene = state.destination == AppDestination.EDITOR)
        }
    }

    // Zero-permission SAF OpenDocument launcher for proprietary .draftrig project archives
    val draftRigPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importDraftRigProject(uri)
        }
    }

    // Zero-permission Android Photo Picker for local material textures (Play-policy compliant)
    val texturePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importTextureForSelectedNode(uri)
        }
    }

    // Zero-permission Android Photo Picker for Media / 3D VFX planes (Images & MP4 clips)
    val mediaVfxPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.importMediaVfxPlane(uri)
        }
    }

    // Zero-permission SAF OpenDocument launcher for offline Timeline Audio tracks (MP3/WAV/M4A)
    val audioPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.importAudioTrack(uri)
        }
    }

    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    val launchModelImport = {
        modelPickerLauncher.launch(arrayOf("*/*"))
    }
    val launchDraftRigImport = {
        draftRigPickerLauncher.launch(arrayOf("*/*"))
    }
    val launchPbrTexturePicker: (PbrChannelSlot) -> Unit = { slot ->
        viewModel.setPendingPbrSlot(slot)
        texturePickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val launchMediaVfxPicker = {
        mediaVfxPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
    }
    val launchAudioPicker = {
        audioPickerLauncher.launch(arrayOf("audio/*"))
    }

    Box(modifier = Modifier.fillMaxSize().background(CharcoalCanvas)) {
        when (state.destination) {
            AppDestination.HUB -> {
                StudioHubShell(
                    selectedTab = state.hubTab,
                    hideStatusBar = state.studioSettings.hideStatusBar,
                    onSelectTab = viewModel::selectHubTab,
                    onOpenSettings = { viewModel.setStudioSettingsOpen(true) },
                    snackbarHostState = snackbarHostState
                ) {
                    when (state.hubTab) {
                        HubTab.PROJECTS -> ProjectsHubScreen(
                            projects = projects,
                            onQuickStart = viewModel::openQuickStartScene,
                            onOpenTemplate = viewModel::openTemplateProject,
                            onCreateBlank = viewModel::createNewBlankProject,
                            onOpenProject = viewModel::openProject,
                            onRenameProject = viewModel::renameProject,
                            onDuplicateProject = viewModel::duplicateProject,
                            onDeleteProject = viewModel::deleteProject,
                            onImportBlenderFile = launchModelImport,
                            onOpenBlenderGuide = { showBlenderGuide = true },
                            onImportDraftRigProject = launchDraftRigImport,
                            onExportDraftRigProject = { projectId ->
                                viewModel.exportProjectAsDraftRig(projectId) { exportedFile ->
                                    MainActivity.shareDraftRigFile(context, exportedFile)
                                }
                            }
                        )
                        HubTab.CHARACTERS -> CharacterLibraryScreen(
                            assets = assets,
                            onAddAssetToScene = viewModel::addLibraryAssetToScene,
                            onTogglePin = viewModel::togglePinAsset,
                            onRenameAsset = viewModel::renameAsset,
                            onDeleteAsset = viewModel::deleteAsset,
                            onImportBlenderModel = launchModelImport,
                            onOpenCreator = { viewModel.selectHubTab(HubTab.CREATOR) }
                        )
                        HubTab.ASSETS -> AssetBrowserScreen(
                            assets = assets,
                            onAddAssetToScene = viewModel::addLibraryAssetToScene,
                            onTogglePin = viewModel::togglePinAsset,
                            onDeleteAsset = viewModel::deleteAsset,
                            onImportBlenderFile = launchModelImport,
                            onOpenBlenderGuide = { showBlenderGuide = true }
                        )
                        HubTab.CREATOR -> CharacterCreatorScreen(
                            spec = state.creatorSpec,
                            onUpdateSpec = viewModel::updateCreatorSpec,
                            onSaveToLibrary = viewModel::saveCustomCharacterFromCreator
                        )
                    }
                }
            }

            AppDestination.EDITOR -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    EditorScreen(
                        state = state,
                        libraryAssets = assets,
                        savedPoses = savedPoses,
                        savedMaterials = savedMaterials,
                        viewModel = viewModel,
                        onImportBlenderModel = launchModelImport,
                        onPickPbrTexture = launchPbrTexturePicker,
                        onPickMediaVfx = launchMediaVfxPicker,
                        onImportAudioTrack = launchAudioPicker
                    )
                    val snackbarTopMod = if (state.studioSettings.hideStatusBar) {
                        Modifier.padding(top = 54.dp)
                    } else {
                        Modifier.statusBarsPadding().padding(top = 86.dp)
                    }
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .then(snackbarTopMod)
                    )
                }
            }
        }

        if (state.showStudioSettings) {
            StudioSettingsSheet(
                settings = state.studioSettings,
                onUpdateSettings = viewModel::updateStudioSettings,
                onDismiss = { viewModel.setStudioSettingsOpen(false) }
            )
        }
    }

    state.pendingSmartCityImport?.let { preInfo ->
        com.example.ui.screens.SmartCityImportSheet(
            info = preInfo,
            onConfirm = viewModel::confirmSmartCityImport,
            onDismiss = viewModel::dismissSmartCityImport
        )
    }

    state.importReport?.let { report ->
        ImportInspectionDialog(
            report = report,
            onDismiss = viewModel::dismissImportReport
        )
    }

    if (showBlenderGuide) {
        BlenderWorkflowGuideDialog(onDismiss = { showBlenderGuide = false })
    }
}

@Composable
private fun StudioHubShell(
    selectedTab: HubTab,
    hideStatusBar: Boolean,
    onSelectTab: (HubTab) -> Unit,
    onOpenSettings: () -> Unit,
    snackbarHostState: SnackbarHostState,
    content: @Composable () -> Unit
) {
    fun tabIcon(tab: HubTab) = when (tab) {
        HubTab.PROJECTS -> Icons.Rounded.Folder
        HubTab.CHARACTERS -> Icons.Rounded.Groups
        HubTab.ASSETS -> Icons.Rounded.Inventory2
        HubTab.CREATOR -> Icons.Rounded.AccessibilityNew
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(CharcoalCanvas)) {
        val useRail = maxWidth >= 680.dp

        Scaffold(
            containerColor = CharcoalCanvas,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                val topInsetMod = if (hideStatusBar) {
                    Modifier.displayCutoutPadding()
                } else {
                    Modifier.statusBarsPadding()
                }
                Surface(
                    color = PanelNearBlack,
                    border = BorderStroke(0.5.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth().then(topInsetMod)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = ElectricIndigoContainer,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ElectricIndigo),
                            modifier = Modifier.size(34.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.ViewInAr, contentDescription = null, tint = StudioCyan, modifier = Modifier.size(20.dp))
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("DraftRig 3D", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text("Offline 3D Studio • ${selectedTab.label}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        Surface(
                            color = Color(0xFF102A33),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, StudioCyan.copy(alpha = 0.45f))
                        ) {
                            Text(
                                text = "OFFLINE",
                                style = MaterialTheme.typography.labelSmall,
                                color = StudioCyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                        IconButton(
                            onClick = onOpenSettings,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("hub_settings_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Studio Workspace Settings",
                                tint = TextPrimary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = PanelNearBlack,
                        contentColor = TextPrimary
                    ) {
                        HubTab.entries.forEach { tab ->
                            NavigationBarItem(
                                selected = selectedTab == tab,
                                onClick = { onSelectTab(tab) },
                                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = StudioCyan,
                                    selectedTextColor = TextPrimary,
                                    indicatorColor = ElectricIndigoContainer,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
                                modifier = Modifier.testTag("hub_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            if (useRail) {
                Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    NavigationRail(
                        containerColor = PanelNearBlack,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Spacer(Modifier.height(12.dp))
                        HubTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = selectedTab == tab,
                                onClick = { onSelectTab(tab) },
                                icon = { Icon(tabIcon(tab), contentDescription = tab.label) },
                                label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = StudioCyan,
                                    selectedTextColor = TextPrimary,
                                    indicatorColor = ElectricIndigoContainer,
                                    unselectedIconColor = TextMuted,
                                    unselectedTextColor = TextMuted
                                ),
                                modifier = Modifier.testTag("hub_tab_${tab.name.lowercase()}")
                            )
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        content()
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                    content()
                }
            }
        }
    }
}
