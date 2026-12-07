package com.homestatic.server

import android.Manifest
import android.content.pm.PackageManager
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

                val folderPicker = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null) {
                        vm.onFolderSelected(uri)
                    }
                }

                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { _ ->
                    vm.toggleServer()
                }

                MainScreen(
                    state = state,
                    onPickFolder = { folderPicker.launch(null) },
                    onPortModeChange = vm::onPortModeChanged,
                    onManualPortChange = vm::onManualPortChanged,
                    onToggleServer = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                this,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                return@MainScreen
                            }
                        }
                        vm.toggleServer()
                    },
                    onOpenDiagnostics = { showDiagnostics = true }
                )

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
