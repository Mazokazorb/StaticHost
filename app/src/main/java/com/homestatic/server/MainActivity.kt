package com.homestatic.server

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.homestatic.server.model.PortMode
import com.homestatic.server.ui.screens.AddEditServerDialog
import com.homestatic.server.ui.screens.DiagnosticsSheet
import com.homestatic.server.ui.screens.MainScreen
import com.homestatic.server.ui.theme.HomeStaticServerTheme
import com.homestatic.server.viewmodel.ServerViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            HomeStaticServerTheme {
                val vm: ServerViewModel = viewModel()
                val state by vm.uiState.collectAsState()

                var showDiagnostics by remember { mutableStateOf(false) }
                var pendingToggleId by remember { mutableStateOf<String?>(null) }

                var showDialog by remember { mutableStateOf(false) }
                var editingId by remember { mutableStateOf<String?>(null) }
                var draftName by remember { mutableStateOf("") }
                var draftFolderUri by remember { mutableStateOf<Uri?>(null) }
                var draftFolderName by remember { mutableStateOf("") }
                var draftPortMode by remember { mutableStateOf(PortMode.AUTOMATIC) }
                var draftManualPort by remember { mutableStateOf("8080") }

                val folderPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null) {
                        val resolvedName = vm.resolveFolderName(uri)
                        draftFolderUri = uri
                        draftFolderName = resolvedName
                        if (draftName.isBlank()) {
                            draftName = resolvedName
                        }
                    }
                }

                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { _ ->
                    pendingToggleId?.let { id ->
                        pendingToggleId = null
                        vm.toggleServer(id)
                    }
                }

                MainScreen(
                    state = state,
                    onAddServer = {
                        editingId = null
                        draftName = ""
                        draftFolderUri = null
                        draftFolderName = ""
                        draftPortMode = PortMode.AUTOMATIC
                        draftManualPort = "8080"
                        showDialog = true
                    },
                    onEditServer = { server ->
                        editingId = server.id
                        draftName = server.name
                        draftFolderUri = Uri.parse(server.folderUriString)
                        draftFolderName = server.folderName
                        draftPortMode = server.portMode
                        draftManualPort = server.manualPort
                        showDialog = true
                    },
                    onDeleteServer = vm::deleteServer,
                    onBuildProject = vm::buildProject,
                    onToggleServer = { serverId ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                pendingToggleId = serverId
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                return@MainScreen
                            }
                        }
                        vm.toggleServer(serverId)
                    },
                    onOpenDiagnostics = { showDiagnostics = true }
                )

                if (showDialog) {
                    AddEditServerDialog(
                        isEditing = editingId != null,
                        name = draftName,
                        folderUri = draftFolderUri,
                        folderName = draftFolderName,
                        portMode = draftPortMode,
                        manualPort = draftManualPort,
                        onNameChange = { draftName = it },
                        onPickFolder = { folderPicker.launch(null) },
                        onPortModeChange = { draftPortMode = it },
                        onManualPortChange = { draftManualPort = it.filter { c -> c.isDigit() }.take(5) },
                        onDismiss = { showDialog = false },
                        onSave = {
                            val uri = draftFolderUri ?: return@AddEditServerDialog
                            vm.addOrUpdateServer(
                                existingId = editingId,
                                name = draftName,
                                folderUri = uri,
                                folderName = draftFolderName,
                                portMode = draftPortMode,
                                manualPort = draftManualPort
                            )
                            showDialog = false
                        }
                    )
                }

                if (showDiagnostics) {
                    DiagnosticsSheet(
                        state = state,
                        onDismiss = { showDiagnostics = false },
                        onAllowListingChange = vm::onAllowListingChanged,
                        onEnableCorsChange = vm::onEnableCorsChanged,
                        onKeepAwakeChange = vm::onKeepAwakeChanged,
                        onClearLogs = vm::clearLogs
                    )
                }
            }
        }
    }
}
