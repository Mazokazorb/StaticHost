package com.homestatic.server.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.homestatic.server.model.PortMode
import com.homestatic.server.model.ServerConfig
import com.homestatic.server.model.ServerStatus
import com.homestatic.server.model.ServerUiState
import com.homestatic.server.service.StaticServerService
import com.homestatic.server.util.NetworkUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class ServerViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("statichost_prefs", Context.MODE_PRIVATE)

    private val _config = MutableStateFlow(loadSavedConfig())

    val uiState: StateFlow<ServerUiState> = combine(
        _config,
        StaticServerService.runtimeState
    ) { config, runtime ->
        val ip = if (runtime.status == ServerStatus.RUNNING) {
            runtime.localIp
        } else {
            NetworkUtils.getLocalIpAddress()
        }
        ServerUiState(
            config = config,
            status = runtime.status,
            activePort = runtime.boundPort,
            localIp = ip,
            errorMessage = runtime.errorMessage,
            stats = runtime.stats,
            logs = runtime.logs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ServerUiState(config = _config.value, localIp = NetworkUtils.getLocalIpAddress())
    )

    private fun loadSavedConfig(): ServerConfig {
        val uriStr = prefs.getString("folder_uri", null)
        val folderUri = uriStr?.let { Uri.parse(it) }
        val folderName = prefs.getString("folder_name", "") ?: ""
        val portModeName = prefs.getString("port_mode", PortMode.AUTOMATIC.name) ?: PortMode.AUTOMATIC.name
        val portMode = runCatching { PortMode.valueOf(portModeName) }.getOrDefault(PortMode.AUTOMATIC)
        val manualPort = prefs.getString("manual_port", "8080") ?: "8080"
        val allowListing = prefs.getBoolean("allow_listing", true)
        val enableCors = prefs.getBoolean("enable_cors", true)
        val keepAwake = prefs.getBoolean("keep_awake", true)

        return ServerConfig(
            folderUri = folderUri,
            folderName = folderName,
            portMode = portMode,
            manualPort = manualPort,
            allowDirectoryListing = allowListing,
            enableCors = enableCors,
            keepWifiAwake = keepAwake
        )
    }

    private fun saveConfig(config: ServerConfig) {
        prefs.edit()
            .putString("folder_uri", config.folderUri?.toString())
            .putString("folder_name", config.folderName)
            .putString("port_mode", config.portMode.name)
            .putString("manual_port", config.manualPort)
            .putBoolean("allow_listing", config.allowDirectoryListing)
            .putBoolean("enable_cors", config.enableCors)
            .putBoolean("keep_awake", config.keepWifiAwake)
            .apply()
    }

    fun onFolderSelected(uri: Uri) {
        val ctx = getApplication<Application>()
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            ctx.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: Exception) {
        }
        val name = DocumentFile.fromTreeUri(ctx, uri)?.name ?: uri.lastPathSegment ?: "Pasta selecionada"
        _config.update { current ->
            current.copy(folderUri = uri, folderName = name).also(::saveConfig)
        }
    }

    fun onPortModeChanged(mode: PortMode) {
        _config.update { it.copy(portMode = mode).also(::saveConfig) }
    }

    fun onManualPortChanged(portText: String) {
        val digits = portText.filter { it.isDigit() }.take(5)
        _config.update { it.copy(manualPort = digits).also(::saveConfig) }
    }

    fun onAllowListingChanged(enabled: Boolean) {
        _config.update { it.copy(allowDirectoryListing = enabled).also(::saveConfig) }
    }

    fun onEnableCorsChanged(enabled: Boolean) {
        _config.update { it.copy(enableCors = enabled).also(::saveConfig) }
    }

    fun onKeepAwakeChanged(enabled: Boolean) {
        _config.update { it.copy(keepWifiAwake = enabled).also(::saveConfig) }
    }

    fun toggleServer() {
        val currentStatus = uiState.value.status
        val ctx = getApplication<Application>()

        if (currentStatus == ServerStatus.RUNNING || currentStatus == ServerStatus.STARTING) {
            val stopIntent = Intent(ctx, StaticServerService::class.java).apply {
                action = StaticServerService.ACTION_STOP
            }
            ctx.startService(stopIntent)
            return
        }

        val cfg = _config.value
        val uri = cfg.folderUri ?: return
        val port = if (cfg.portMode == PortMode.AUTOMATIC) {
            0
        } else {
            val parsed = cfg.manualPort.toIntOrNull()
            if (parsed == null || parsed !in 1024..65535) return
            parsed
        }

        val startIntent = Intent(ctx, StaticServerService::class.java).apply {
            action = StaticServerService.ACTION_START
            putExtra(StaticServerService.EXTRA_FOLDER_URI, uri.toString())
            putExtra(StaticServerService.EXTRA_PORT, port)
            putExtra(StaticServerService.EXTRA_ALLOW_LISTING, cfg.allowDirectoryListing)
            putExtra(StaticServerService.EXTRA_ENABLE_CORS, cfg.enableCors)
            putExtra(StaticServerService.EXTRA_KEEP_AWAKE, cfg.keepWifiAwake)
        }
        ContextCompat.startForegroundService(ctx, startIntent)
    }

    fun clearLogs() {
        StaticServerService.clearLogs()
    }
}
