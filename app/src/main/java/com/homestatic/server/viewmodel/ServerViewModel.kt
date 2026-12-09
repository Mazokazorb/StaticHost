package com.homestatic.server.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.homestatic.server.model.GlobalServerOptions
import com.homestatic.server.model.PortMode
import com.homestatic.server.model.SavedServerConfig
import com.homestatic.server.model.ServerStatus
import com.homestatic.server.model.ServerUiState
import com.homestatic.server.service.StaticServerService
import com.homestatic.server.util.BuildTriggerResult
import com.homestatic.server.util.NetworkUtils
import com.homestatic.server.util.TermuxBuildRunner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject

class ServerViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("statichost_prefs_v2", Context.MODE_PRIVATE)

    private val _servers = MutableStateFlow(loadServers())
    private val _options = MutableStateFlow(loadOptions())

    val uiState: StateFlow<ServerUiState> = combine(
        _servers,
        _options,
        StaticServerService.runtimeState
    ) { servers, options, runtime ->
        val ip = if (runtime.runtimes.values.any { it.status == ServerStatus.RUNNING }) {
            runtime.localIp
        } else {
            NetworkUtils.getLocalIpAddress()
        }
        ServerUiState(
            servers = servers,
            runtimes = runtime.runtimes,
            localIp = ip,
            options = options,
            stats = runtime.stats,
            logs = runtime.logs
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ServerUiState(
            servers = _servers.value,
            options = _options.value,
            localIp = NetworkUtils.getLocalIpAddress()
        )
    )

    private fun loadServers(): List<SavedServerConfig> {
        val raw = prefs.getString("saved_servers", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val mode = runCatching {
                        PortMode.valueOf(obj.optString("portMode", PortMode.AUTOMATIC.name))
                    }.getOrDefault(PortMode.AUTOMATIC)
                    add(
                        SavedServerConfig(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            folderUriString = obj.getString("folderUriString"),
                            folderName = obj.getString("folderName"),
                            portMode = mode,
                            manualPort = obj.optString("manualPort", "8080"),
                            isNodeProject = obj.optBoolean("isNodeProject", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveServers(list: List<SavedServerConfig>) {
        val arr = JSONArray()
        list.forEach { s ->
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("folderUriString", s.folderUriString)
                    put("folderName", s.folderName)
                    put("portMode", s.portMode.name)
                    put("manualPort", s.manualPort)
                    put("isNodeProject", s.isNodeProject)
                }
            )
        }
        prefs.edit().putString("saved_servers", arr.toString()).apply()
    }

    private fun loadOptions(): GlobalServerOptions {
        return GlobalServerOptions(
            allowDirectoryListing = prefs.getBoolean("allow_listing", true),
            enableCors = prefs.getBoolean("enable_cors", true),
            keepWifiAwake = prefs.getBoolean("keep_awake", true)
        )
    }

    private fun saveOptions(options: GlobalServerOptions) {
        prefs.edit()
            .putBoolean("allow_listing", options.allowDirectoryListing)
            .putBoolean("enable_cors", options.enableCors)
            .putBoolean("keep_awake", options.keepWifiAwake)
            .apply()
    }

    fun resolveFolderName(uri: Uri): String {
        val ctx = getApplication<Application>()
        try {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        return DocumentFile.fromTreeUri(ctx, uri)?.name ?: uri.lastPathSegment ?: "Pasta"
    }

    fun addOrUpdateServer(
        existingId: String?,
        name: String,
        folderUri: Uri,
        folderName: String,
        portMode: PortMode,
        manualPort: String
    ) {
        val ctx = getApplication<Application>()
        val isNode = TermuxBuildRunner.hasPackageJson(ctx, folderUri)
        val cleanName = name.trim().ifEmpty { folderName }
        _servers.update { current ->
            val updated = if (existingId == null) {
                current + SavedServerConfig(
                    name = cleanName,
                    folderUriString = folderUri.toString(),
                    folderName = folderName,
                    portMode = portMode,
                    manualPort = manualPort,
                    isNodeProject = isNode
                )
            } else {
                current.map { item ->
                    if (item.id == existingId) {
                        item.copy(
                            name = cleanName,
                            folderUriString = folderUri.toString(),
                            folderName = folderName,
                            portMode = portMode,
                            manualPort = manualPort,
                            isNodeProject = isNode
                        )
                    } else {
                        item
                    }
                }
            }
            updated.also(::saveServers)
        }
    }

    fun deleteServer(serverId: String) {
        val status = uiState.value.runtimes[serverId]?.status
        if (status == ServerStatus.RUNNING || status == ServerStatus.STARTING) {
            stopServer(serverId)
        }
        _servers.update { current ->
            current.filterNot { it.id == serverId }.also(::saveServers)
        }
    }

    fun buildProject(serverId: String): BuildTriggerResult {
        val server = _servers.value.firstOrNull { it.id == serverId }
            ?: return BuildTriggerResult.Error("Servidor não encontrado.")
        return TermuxBuildRunner.launchNpmBuild(
            getApplication(),
            Uri.parse(server.folderUriString)
        )
    }

    fun toggleServer(serverId: String) {
        val status = uiState.value.runtimes[serverId]?.status
        if (status == ServerStatus.RUNNING || status == ServerStatus.STARTING) {
            stopServer(serverId)
            return
        }

        val server = _servers.value.firstOrNull { it.id == serverId } ?: return
        val port = if (server.portMode == PortMode.AUTOMATIC) {
            0
        } else {
            val parsed = server.manualPort.toIntOrNull()
            if (parsed == null || parsed !in 1024..65535) return
            parsed
        }

        val ctx = getApplication<Application>()
        val opts = _options.value
        val intent = Intent(ctx, StaticServerService::class.java).apply {
            action = StaticServerService.ACTION_START_SERVER
            putExtra(StaticServerService.EXTRA_SERVER_ID, server.id)
            putExtra(StaticServerService.EXTRA_SERVER_NAME, server.name)
            putExtra(StaticServerService.EXTRA_FOLDER_URI, server.folderUriString)
            putExtra(StaticServerService.EXTRA_PORT, port)
            putExtra(StaticServerService.EXTRA_ALLOW_LISTING, opts.allowDirectoryListing)
            putExtra(StaticServerService.EXTRA_ENABLE_CORS, opts.enableCors)
            putExtra(StaticServerService.EXTRA_KEEP_AWAKE, opts.keepWifiAwake)
        }
        ContextCompat.startForegroundService(ctx, intent)
    }

    private fun stopServer(serverId: String) {
        val ctx = getApplication<Application>()
        val intent = Intent(ctx, StaticServerService::class.java).apply {
            action = StaticServerService.ACTION_STOP_SERVER
            putExtra(StaticServerService.EXTRA_SERVER_ID, serverId)
        }
        ctx.startService(intent)
    }

    fun onAllowListingChanged(enabled: Boolean) {
        _options.update { it.copy(allowDirectoryListing = enabled).also(::saveOptions) }
    }

    fun onEnableCorsChanged(enabled: Boolean) {
        _options.update { it.copy(enableCors = enabled).also(::saveOptions) }
    }

    fun onKeepAwakeChanged(enabled: Boolean) {
        _options.update { it.copy(keepWifiAwake = enabled).also(::saveOptions) }
    }

    fun clearLogs() {
        StaticServerService.clearLogs()
    }
}
