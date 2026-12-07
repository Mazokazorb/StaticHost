package com.homestatic.server.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.homestatic.server.MainActivity
import com.homestatic.server.model.RequestLogEntry
import com.homestatic.server.model.ServerRuntimeInfo
import com.homestatic.server.model.ServerStats
import com.homestatic.server.model.ServerStatus
import com.homestatic.server.server.LocalHttpServer
import com.homestatic.server.util.NetworkUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.ConcurrentHashMap

data class ServiceRuntimeState(
    val runtimes: Map<String, ServerRuntimeInfo> = emptyMap(),
    val localIp: String = "0.0.0.0",
    val stats: ServerStats = ServerStats(),
    val logs: List<RequestLogEntry> = emptyList()
)

class StaticServerService : Service() {

    companion object {
        const val ACTION_START_SERVER = "com.homestatic.server.ACTION_START_SERVER"
        const val ACTION_STOP_SERVER = "com.homestatic.server.ACTION_STOP_SERVER"
        const val ACTION_STOP_ALL = "com.homestatic.server.ACTION_STOP_ALL"

        const val EXTRA_SERVER_ID = "extra_server_id"
        const val EXTRA_SERVER_NAME = "extra_server_name"
        const val EXTRA_FOLDER_URI = "extra_folder_uri"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_ALLOW_LISTING = "extra_allow_listing"
        const val EXTRA_ENABLE_CORS = "extra_enable_cors"
        const val EXTRA_KEEP_AWAKE = "extra_keep_awake"

        private const val CHANNEL_ID = "static_server_channel"
        private const val NOTIFICATION_ID = 1001
        private const val MAX_LOGS = 200

        private val _runtimeState = MutableStateFlow(ServiceRuntimeState())
        val runtimeState: StateFlow<ServiceRuntimeState> = _runtimeState.asStateFlow()

        fun clearLogs() {
            _runtimeState.update { it.copy(logs = emptyList()) }
        }
    }

    private val servers = ConcurrentHashMap<String, LocalHttpServer>()
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALL -> {
                stopAllServers()
                stopSelf()
            }
            ACTION_STOP_SERVER -> {
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID)
                if (!serverId.isNullOrBlank()) {
                    stopSingleServer(serverId)
                }
                if (servers.isEmpty()) {
                    stopForegroundService()
                } else {
                    updateForegroundNotification()
                }
            }
            ACTION_START_SERVER -> {
                val serverId = intent.getStringExtra(EXTRA_SERVER_ID) ?: return START_NOT_STICKY
                val serverName = intent.getStringExtra(EXTRA_SERVER_NAME) ?: "Servidor"
                val uriStr = intent.getStringExtra(EXTRA_FOLDER_URI) ?: return START_NOT_STICKY
                val port = intent.getIntExtra(EXTRA_PORT, 0)
                val allowListing = intent.getBooleanExtra(EXTRA_ALLOW_LISTING, true)
                val enableCors = intent.getBooleanExtra(EXTRA_ENABLE_CORS, true)
                val keepAwake = intent.getBooleanExtra(EXTRA_KEEP_AWAKE, true)

                startSingleServer(
                    serverId = serverId,
                    serverName = serverName,
                    folderUri = Uri.parse(uriStr),
                    requestedPort = port,
                    allowListing = allowListing,
                    enableCors = enableCors,
                    keepAwake = keepAwake
                )
            }
        }
        return START_NOT_STICKY
    }

    private fun startSingleServer(
        serverId: String,
        serverName: String,
        folderUri: Uri,
        requestedPort: Int,
        allowListing: Boolean,
        enableCors: Boolean,
        keepAwake: Boolean
    ) {
        stopSingleServer(serverId)

        updateRuntime(serverId) {
            ServerRuntimeInfo(serverId = serverId, status = ServerStatus.STARTING)
        }

        if (keepAwake) {
            acquireLocks()
        }

        try {
            val httpServer = LocalHttpServer(
                context = applicationContext,
                serverId = serverId,
                serverName = serverName,
                rootUri = folderUri,
                requestedPort = requestedPort,
                allowDirectoryListing = allowListing,
                enableCors = enableCors,
                onRequestLogged = { entry ->
                    _runtimeState.update { current ->
                        val updatedLogs = (listOf(entry) + current.logs).take(MAX_LOGS)
                        val isError = entry.statusCode >= 400
                        current.copy(
                            stats = current.stats.copy(
                                totalRequests = current.stats.totalRequests + 1,
                                totalBytesServed = current.stats.totalBytesServed + entry.bytesSent,
                                errorCount = current.stats.errorCount + if (isError) 1 else 0
                            ),
                            logs = updatedLogs
                        )
                    }
                },
                onActiveConnectionsChanged = { count ->
                    updateRuntime(serverId) { info ->
                        info.copy(activeConnections = count)
                    }
                }
            )

            val boundPort = httpServer.start()
            val ip = NetworkUtils.getLocalIpAddress()
            servers[serverId] = httpServer

            _runtimeState.update { current ->
                val map = current.runtimes.toMutableMap()
                map[serverId] = ServerRuntimeInfo(
                    serverId = serverId,
                    status = ServerStatus.RUNNING,
                    activePort = boundPort,
                    errorMessage = null,
                    activeConnections = 0
                )
                current.copy(runtimes = map, localIp = ip)
            }

            updateForegroundNotification()
        } catch (e: Exception) {
            updateRuntime(serverId) {
                ServerRuntimeInfo(
                    serverId = serverId,
                    status = ServerStatus.ERROR,
                    activePort = null,
                    errorMessage = e.localizedMessage ?: "Falha ao iniciar na porta escolhida."
                )
            }
            if (servers.isEmpty()) {
                releaseLocks()
                stopForegroundService()
            }
        }
    }

    private fun stopSingleServer(serverId: String) {
        servers.remove(serverId)?.stop()
        updateRuntime(serverId) {
            ServerRuntimeInfo(serverId = serverId, status = ServerStatus.STOPPED)
        }
        if (servers.isEmpty()) {
            releaseLocks()
        }
    }

    private fun stopAllServers() {
        val ids = servers.keys.toList()
        ids.forEach { id ->
            servers.remove(id)?.stop()
        }
        releaseLocks()
        stopForegroundService()
        _runtimeState.update { current ->
            current.copy(
                runtimes = current.runtimes.mapValues { (id, _) ->
                    ServerRuntimeInfo(serverId = id, status = ServerStatus.STOPPED)
                }
            )
        }
    }

    private fun updateRuntime(serverId: String, transform: (ServerRuntimeInfo) -> ServerRuntimeInfo) {
        _runtimeState.update { current ->
            val map = current.runtimes.toMutableMap()
            val prev = map[serverId] ?: ServerRuntimeInfo(serverId = serverId)
            map[serverId] = transform(prev)
            current.copy(runtimes = map)
        }
    }

    private fun updateForegroundNotification() {
        val count = servers.size
        if (count == 0) return
        val ip = _runtimeState.value.localIp
        val text = if (count == 1) {
            val port = servers.values.firstOrNull()?.boundPort ?: 0
            "1 servidor ativo em http://$ip:$port"
        } else {
            "$count servidores ativos na rede ($ip)"
        }
        startForeground(NOTIFICATION_ID, buildNotification(text))
    }

    private fun stopForegroundService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun acquireLocks() {
        try {
            if (wifiLock == null) {
                val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "StaticHost:WifiLock").apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }
            if (wakeLock == null) {
                val powerManager = applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StaticHost:WakeLock").apply {
                    setReferenceCounted(false)
                    acquire(12 * 60 * 60 * 1000L)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseLocks() {
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
            wifiLock = null
            if (wakeLock?.isHeld == true) wakeLock?.release()
            wakeLock = null
        } catch (_: Exception) {
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Servidores Estáticos",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Mantém os servidores locais ativos em segundo plano"
            setShowBadge(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(contentText: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, StaticServerService::class.java).apply { action = ACTION_STOP_ALL },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("StaticHost ativo")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Parar todos", stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopAllServers()
        super.onDestroy()
    }
}
