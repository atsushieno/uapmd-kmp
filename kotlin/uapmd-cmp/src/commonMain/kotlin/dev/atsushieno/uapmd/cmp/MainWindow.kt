package dev.atsushieno.uapmd.cmp

import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.atsushieno.uapmd.cmp.ui.FloatingWindowLayer
import dev.atsushieno.uapmd.cmp.ui.MetalButton
import dev.atsushieno.uapmd.cmp.ui.UapmdTheme
import dev.atsushieno.uapmd.cmp.ui.closeDetailsWindowsExcept
import dev.atsushieno.uapmd.cmp.ui.AddinManagerWindow
import dev.atsushieno.uapmd.cmp.ui.JsfxSettingsWindow
import dev.atsushieno.uapmd.cmp.ui.AppSettingsWindow
import dev.atsushieno.uapmd.cmp.ui.ScriptEditorWindow
import dev.atsushieno.uapmd.cmp.ui.AudioImportWindow
import dev.atsushieno.uapmd.cmp.ui.DeviceSettings
import dev.atsushieno.uapmd.cmp.ui.ExporterWindow
import dev.atsushieno.uapmd.cmp.ui.InstanceDetails
import dev.atsushieno.uapmd.cmp.ui.MasterMarkersWindow
import dev.atsushieno.uapmd.cmp.ui.Mixer
import dev.atsushieno.uapmd.cmp.ui.MixerWindowKey
import dev.atsushieno.uapmd.cmp.ui.MixerWindowSize
import dev.atsushieno.uapmd.cmp.ui.Augene2Window
import dev.atsushieno.uapmd.cmp.ui.VirtualMidiDevicesWindow
import dev.atsushieno.uapmd.cmp.ui.PluginSelector
import dev.atsushieno.uapmd.cmp.ui.PluginSelectorWindowSize
import dev.atsushieno.uapmd.cmp.ui.Timeline
import dev.atsushieno.uapmd.cmp.ui.Toolbar
import dev.atsushieno.uapmd.cmp.ui.rememberFloatingWindowManager

/**
 * Root of the uapmd-cmp UI. Phase 1: toolbar, bottom bar and the floating
 * window manager are real; the timeline is still a placeholder track list.
 */
@Composable
fun MainWindow() {
    val host = rememberUapmdHost()
    val windows = rememberFloatingWindowManager()
    var uiScale by remember { mutableStateOf(1f) }
    var darkTheme by remember { mutableStateOf(true) }
    var showUnsavedDialog by remember { mutableStateOf(false) }
    // "New Project" always replaces; asking first is the host's job, and only
    // worth doing when there is something to lose.
    var confirmNewProject by remember { mutableStateOf(false) }
    // uapmd-app's "Load from autosave" confirmation, for a project with unsaved changes.
    var confirmAutosaveLoad by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val dialogScope = rememberCoroutineScope()

    UapmdTheme(darkTheme) {
        // uapmd-app's Scale combo rescales the whole UI; overriding the density
        // is the Compose equivalent.
        CompositionLocalProvider(
            LocalDensity provides Density(LocalDensity.current.density * uiScale, LocalDensity.current.fontScale)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .focusRequester(focus)
                    .focusable()
                    // Ctrl/Cmd+Z, Shift+Ctrl+Z and Ctrl+Y, as uapmd-app binds them.
                    .onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val primary = event.isCtrlPressed || event.isMetaPressed
                        val h = host.history
                        when {
                            primary && event.isShiftPressed && event.key == Key.Z -> {
                                if (h.canRedo && !h.busy) host.redo(); true
                            }
                            primary && event.key == Key.Z -> {
                                if (h.canUndo && !h.busy) host.undo(); true
                            }
                            primary && event.key == Key.Y -> {
                                if (h.canRedo && !h.busy) host.redo(); true
                            }
                            // Clipboard over the clip selection. Paste lands on
                            // the track the selection came from, at the
                            // playhead, which is where uapmd-app puts it when
                            // the gesture carries no position of its own.
                            primary && event.key == Key.C -> {
                                if (host.selectedClips().isNotEmpty()) host.copySelectedClips()
                                true
                            }
                            primary && event.key == Key.X -> {
                                if (host.selectedClips().isNotEmpty()) host.deleteSelectedClips(cut = true)
                                true
                            }
                            primary && event.key == Key.V -> {
                                val track = host.selectedClips().firstOrNull()?.trackIndex ?: 0
                                if (host.canPasteOnto(track))
                                    host.pasteClips(track, host.playheadSeconds)
                                true
                            }
                            event.key == Key.Delete || event.key == Key.Backspace -> {
                                if (host.selectedClips().isNotEmpty()) { host.deleteSelectedClips(); true } else false
                            }
                            event.key == Key.Escape -> {
                                if (host.selectedClips().isNotEmpty()) { host.clearClipSelection(); true } else false
                            }
                            else -> false
                        }
                    }
            ) {
                // A deleted instance must take its Details window with it, whichever
                // path deleted it: the track menu, the master track menu, or the
                // window's own Delete button. Closing it by hand in each path
                // missed some, so this prunes against the live instance list
                // instead — which also
                // catches the removals no button performed at all, such as a
                // project load replacing every instance at once.
                //
                // uapmd-app does the same thing from one place, in its
                // `instanceRemoved` handler (MainWindow.cpp).
                val liveInstanceIds = remember(host.trackInstances, host.masterInstances) {
                    (host.trackInstances.flatten() + host.masterInstances)
                        .mapTo(mutableSetOf()) { it.instanceId }
                }
                LaunchedEffect(liveInstanceIds) {
                    windows.closeDetailsWindowsExcept(liveInstanceIds)
                }

                // Opens and closes a window per drawn plug-in editor; draws nothing here.
                FramebufferPluginUiLayer(host, windows)
                // The same for editors the platform hosts (Android AAP): their content
                // is a live surface, but the window around it is an ordinary one.
                PlatformHostedPluginUiLayer(host, windows)

                // Windows owned by addins: their commands (System menu) open
                // them, and disabling the addin closes them, so they follow the
                // host's state rather than a button of their own.
                LaunchedEffect(host.isVirtualMidiDevicesOpen) {
                    val key = "virtualMidiDevices"
                    if (host.isVirtualMidiDevicesOpen)
                        windows.open(key, "Virtual MIDI Devices", DpSize(620.dp, 420.dp),
                            onClose = { host.isVirtualMidiDevicesOpen = false }) {
                            VirtualMidiDevicesWindow(host, windows)
                        }
                    else windows.close(key)
                }
                // JSFX Settings is uapmd-app's own command rather than an
                // addin's, but it opens its window the same way.
                LaunchedEffect(host.isJsfxSettingsOpen) {
                    val key = "jsfxSettings"
                    val resources = host.jsfxResources
                    if (host.isJsfxSettingsOpen && resources != null)
                        windows.open(key, "JSFX Effects", DpSize(660.dp, 460.dp),
                            onClose = { host.isJsfxSettingsOpen = false }) {
                            JsfxSettingsWindow(resources)
                        }
                    else windows.close(key)
                }
                LaunchedEffect(host.isAugene2Open) {
                    val key = "augene2"
                    val integration = host.augene2
                    if (host.isAugene2Open && integration != null)
                        windows.open(key, "Augene2 Integration", DpSize(720.dp, 480.dp),
                            onClose = { host.openAugene2(false) }) {
                            Augene2Window(integration)
                        }
                    else windows.close(key)
                }

                FloatingWindowLayer(windows) {
                    Column(Modifier.fillMaxSize()) {
                        Toolbar(
                            host = host,
                            uiScale = uiScale,
                            onUiScaleChange = { uiScale = it },
                            darkTheme = darkTheme,
                            onToggleTheme = { darkTheme = !darkTheme },
                            isDeviceSettingsOpen = windows.isOpen("devices"),
                            isAddinsOpen = windows.isOpen("addins"),
                            isScriptOpen = windows.isOpen("script"),
                            isAppSettingsOpen = windows.isOpen("appSettings"),
                            onToggleExporter = {
                                windows.toggle("exporter", "Render To File", DpSize(560.dp, 280.dp)) {
                                    ExporterWindow(host)
                                }
                            },
                            onToggleScript = {
                                windows.toggle("script", "Script", DpSize(620.dp, 520.dp)) {
                                    ScriptEditorWindow(host)
                                }
                            },
                            onToggleAppSettings = {
                                windows.toggle("appSettings", "App Settings", DpSize(460.dp, 380.dp)) {
                                    AppSettingsWindow(host)
                                }
                            },
                            onToggleAddins = {
                                windows.toggle("addins", "Addins", DpSize(500.dp, 340.dp)) {
                                    AddinManagerWindow(host)
                                }
                            },
                            onToggleDeviceSettings = {
                                windows.toggle("devices", "Device Settings", DpSize(460.dp, 440.dp)) {
                                    DeviceSettings(host)
                                }
                            },
                            onTogglePlugins = {
                                host.targetPluginDestination(-1)
                                windows.toggle("plugins", "Plugin Selector", PluginSelectorWindowSize) {
                                    PluginSelector(host) { windows.close("plugins") }
                                }
                            },
                            onToggleAudioImport = {
                                windows.toggle("audioImport", "Import Split Audio Tracks", DpSize(560.dp, 400.dp)) {
                                    AudioImportWindow(host) { windows.close("audioImport") }
                                }
                            },
                            onNewProject = {
                                if (host.history.dirty) confirmNewProject = true else host.newProject()
                            },
                            // MainWindow::handleLoadAutosave: no snapshot while asking or loading.
                            onLoadAutosave = {
                                host.pauseAutosave(true)
                                if (host.history.dirty) confirmAutosaveLoad = true else host.startLoadAutosave()
                            }
                        )
                        HorizontalDivider()
                        Timeline(host, windows, Modifier.weight(1f))
                        HorizontalDivider()
                        BottomBar(host, windows)
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) { focus.requestFocus() }

    if (confirmNewProject) {
        AlertDialog(
            onDismissRequest = { confirmNewProject = false },
            title = { Text("New Project") },
            text = { Text("This project has unsaved changes. Starting a new project discards them.") },
            confirmButton = {
                TextButton(onClick = { confirmNewProject = false; host.newProject() }) { Text("Discard and Continue") }
            },
            dismissButton = { TextButton(onClick = { confirmNewProject = false }) { Text("Cancel") } }
        )
    }

    // uapmd-app's renderLoadAutosaveDialog(): the confirmation, the progress, the failure.
    if (confirmAutosaveLoad) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Load from autosave") },
            text = { Text("The current project has unsaved changes.\nLoading the autosave replaces it.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmAutosaveLoad = false
                    dialogScope.launch {
                        val handle = host.pickDocumentToSave("project.uapmdz", DocumentFilters.projectToSave)
                        if (handle == null)
                            host.pauseAutosave(false)
                        else
                            host.saveProjectToDocument(handle) { result ->
                                if (result.success) host.startLoadAutosave() else host.pauseAutosave(false)
                            }
                    }
                }) { Text("Save Project") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { confirmAutosaveLoad = false; host.startLoadAutosave() }) { Text("Discard") }
                    TextButton(onClick = { confirmAutosaveLoad = false; host.pauseAutosave(false) }) { Text("Cancel") }
                }
            }
        )
    }
    if (host.isLoadingAutosave) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Loading autosave") },
            text = { Text("Restoring project and plug-ins…") },
            confirmButton = {}
        )
    }
    if (host.autosaveLoadError.isNotEmpty() && !host.isLoadingAutosave) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Load Autosave Failed") },
            text = { Text(host.autosaveLoadError) },
            confirmButton = { TextButton(onClick = { host.dismissAutosaveLoadError() }) { Text("OK") } }
        )
    }

    // uapmd-app's "Project Saved with Warnings" dialog.
    host.saveWarning?.let { warning ->
        AlertDialog(
            onDismissRequest = { host.dismissSaveWarning() },
            title = { Text("Project Saved with Warnings") },
            text = { Text(warning) },
            confirmButton = { TextButton(onClick = { host.dismissSaveWarning() }) { Text("OK") } }
        )
    }

    // uapmd-app's "Reload plugins" modal: up while the reload runs, then only if it
    // reported something, until dismissed.
    if (host.isPluginReloadInProgress || host.reloadPluginsMessage.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Reload plugins") },
            text = {
                Text(if (host.isPluginReloadInProgress) "Reloading plugins..." else host.reloadPluginsMessage)
            },
            confirmButton = {
                if (!host.isPluginReloadInProgress)
                    TextButton(onClick = { host.dismissReloadPluginsMessage() }) { Text("OK") }
            }
        )
    }

    // uapmd-app asks before discarding an unsaved project on quit.
    if (showUnsavedDialog) {
        UnsavedProjectDialog(
            onSave = { showUnsavedDialog = false },
            onDiscard = { showUnsavedDialog = false },
            onCancel = { showUnsavedDialog = false }
        )
    }
}

@Composable
private fun UnsavedProjectDialog(onSave: () -> Unit, onDiscard: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Unsaved Project") },
        text = { Text("This project has unsaved changes.") },
        confirmButton = { TextButton(onClick = onSave) { Text("Save Project") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDiscard) { Text("Discard") }
                TextButton(onClick = onCancel) { Text("Cancel") }
            }
        }
    )
}

@Composable
private fun BottomBar(host: UapmdHost, windows: dev.atsushieno.uapmd.cmp.ui.FloatingWindowManager) {
    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        MetalButton(onClick = { host.addTrack() }) { Text("+") }
        Text("  ")
        MetalButton(onClick = {
            windows.toggle(MixerWindowKey, "Mixer", MixerWindowSize) { Mixer(host, windows) }
        }) { Text("Mixer") }
    }
}
