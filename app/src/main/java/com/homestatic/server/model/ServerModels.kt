package com.homestatic.server.model

import java.util.UUID

enum class PortMode {
    AUTOMATIC,
    MANUAL
}

enum class ServerStatus {
    STOPPED,
    STARTING,
    RUNNING,
    ERROR
}

data class SavedServerConfig(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val folderUriString: String,
    val folderName: String,
    val portMode: PortMode = PortMode.AUTOMATIC,
    val manualPort: String = "8080",
    val isNodeProject: Boolean = false
)

data class ServerRuntimeInfo(
    val serverId: String,
    val status: ServerStatus = ServerStatus.STOPPED,
    val activePort: Int? = null,
    val errorMessage: String? = null,
    val activeConnections: Int = 0
)

data class RequestLogEntry(
    val id: Long,
    val serverId: String,
    val serverName: String,
    val port: Int,
    val timestamp: String,
    val method: String,
    val path: String,
    val statusCode: Int,
    val clientIp: String,
    val bytesSent: Long,
    val durationMs: Long
)

data class ServerStats(
    val totalRequests: Long = 0L,
    val totalBytesServed: Long = 0L,
    val errorCount: Long = 0L
)

data class GlobalServerOptions(
    val allowDirectoryListing: Boolean = true,
    val enableCors: Boolean = true,
    val keepWifiAwake: Boolean = true
)

data class ServerUiState(
    val servers: List<SavedServerConfig> = emptyList(),
    val runtimes: Map<String, ServerRuntimeInfo> = emptyMap(),
    val localIp: String = "0.0.0.0",
    val options: GlobalServerOptions = GlobalServerOptions(),
    val stats: ServerStats = ServerStats(),
    val logs: List<RequestLogEntry> = emptyList()
) {
    val activeServerCount: Int
        get() = runtimes.values.count { it.status == ServerStatus.RUNNING }

    val totalActiveConnections: Int
        get() = runtimes.values.sumOf { it.activeConnections }

    fun urlFor(serverId: String): String? {
        val rt = runtimes[serverId] ?: return null
        return if (rt.status == ServerStatus.RUNNING && rt.activePort != null) {
            "http://$localIp:${rt.activePort}"
        } else {
            null
        }
    }
}
