package com.homestatic.server.model

import android.net.Uri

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

data class RequestLogEntry(
    val id: Long,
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
    val errorCount: Long = 0L,
    val activeConnections: Int = 0,
    val startedAtMillis: Long? = null
)

data class ServerConfig(
    val folderUri: Uri? = null,
    val folderName: String = "",
    val portMode: PortMode = PortMode.AUTOMATIC,
    val manualPort: String = "8080",
    val allowDirectoryListing: Boolean = true,
    val enableCors: Boolean = true,
    val keepWifiAwake: Boolean = true
)

data class ServerUiState(
    val config: ServerConfig = ServerConfig(),
    val status: ServerStatus = ServerStatus.STOPPED,
    val activePort: Int? = null,
    val localIp: String = "0.0.0.0",
    val errorMessage: String? = null,
    val stats: ServerStats = ServerStats(),
    val logs: List<RequestLogEntry> = emptyList()
) {
    val serverUrl: String?
        get() = if (status == ServerStatus.RUNNING && activePort != null) {
            "http://$localIp:$activePort"
        } else {
            null
        }
}
