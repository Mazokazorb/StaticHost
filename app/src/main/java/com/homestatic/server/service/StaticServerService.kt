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
import com.homestatic.server.model.ServerStats
import com.homestatic.server.model.ServerStatus
import com.homestatic.server.server.LocalHttpServer
import com.homestatic.server.util.NetworkUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class ServiceRuntimeState(
    val status: ServerStatus = ServerStatus.STOPPED,
    val boundPort: Int? = null,
    val localIp: String = "0.0.0.0",
    val errorMessage: String? = null,
    val stats: ServerStats = ServerStats(),
    val logs: List<RequestLogEntry> = emptyList()
)

class StaticServerService : Service() {

    companion object {
        const val ACTION_START = "com.homestatic.server.ACTION_START"
        const val ACTION_STOP = "com.homestatic.server.ACTION_STOP"
        const val EXTRA_FOLDER_URI = "extra_folder_uri"
        const val EXTRA_PORT = "extra_port"
        const val EXTRA_ALLOW_LISTING = "extra_allow_listing"
        const val EXTRA_ENABLE_CORS = "extra_enable_cors"
        const val EXTRA_KEEP_AWAKE = "extra_keep_awake"

        private const val CHANNEL_ID = "static_server_channel"
        private const val NOTIFICATION_ID = 1001
        private const val MAX_LOGS = 150

        private val _runtimeState = MutableStateFlow(ServiceRuntimeState())
        val runtimeState: StateFlow<ServiceRuntimeState> = _runtimeState.asStateFlow()

        fun clearLogs() {
            _runtimeState.update { it.copy(logs = emptyList()) }
        }
    }

    private var httpServer: LocalHttpServer? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopServer()
                stopSelf()
            }
            ACTION_START -> {
                val uriStr = intent.getStringExtra(EXTRA_FOLDER_URI)
                val port = intent.getIntExtra(EXTRA_PORT, 0)
                val allowListing = intent.getBooleanExtra(EXTRA_ALLOW_LISTING, true)
                val enableCors = intent.getBooleanExtra(EXTRA_ENABLE_CORS, true)
                val keepAwake = intent.getBooleanExtra(EXTRA_KEEP_AWAKE, true)

                if (uriStr.isNullOrBlank()) {
                    _runtimeState.update {
                        it.copy(
                            status = ServerStatus.ERROR,
                            errorMessage = "Nenhuma pasta selecionada."
                        )
                    }
                    stopSelf()
                    return START_NOT_STICKY
                }

                startServer(Uri.parse(uriStr), port, allowListing, enableCors, keepAwake)
            }
        }
        return START_NOT_STICKY
    }

    private fun startServer(
        folderUri: Uri,
        requestedPort: Int,
        allowListing: Boolean,
        enableCors: Boolean,
        keepAwake: Boolean
    ) {
        stopServer()

        _runtimeState.update {
            it.copy(
                status = ServerStatus.STARTING,
                errorMessage = null,
                stats = ServerStats(startedAtMillis = System.currentTimeMillis())
            )
        }

        if (keepAwake) {
            acquireLocks()
        }

        try {
            val server = LocalHttpServer(
                context = applicationContext,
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
                    _runtimeState.update { current ->
                        current.copy(stats = current.stats.copy(activeConnections = count))
                    }
                }
            )
            val boundPort = server.start()
            val ip = NetworkUtils.getLocalIpAddress()
            httpServer = server

            val notification = buildNotification("Ativo em http://$ip:$boundPort")
            startForeground(NOTIFICATION_ID, notification)

            _runtimeState.update {
                it.copy(
                    status = ServerStatus.RUNNING,
                    boundPort = boundPort,
                    localIp = ip,
                    errorMessage = null
                )
            }
        } catch (e: Exception) {
            releaseLocks()
            _runtimeState.update {
                it.copy(
                    status = ServerStatus.ERROR,
                    boundPort = null,
                    errorMessage = e.localizedMessage ?: "Falha ao iniciar servidor na porta escolhida."
                )
            }
            stopSelf()
        }
    }

    private fun stopServer() {
        httpServer?.stop()
        httpServer = null
        releaseLocks()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        _runtimeState.update {
            it.copy(
                status = ServerStatus.STOPPED,
                boundPort = null,
                stats = it.stats.copy(activeConnections = 0, startedAtMillis = null)
            )
        }
    }

    private fun acquireLocks() {
        try {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "StaticHost:WifiLock").apply {
                setReferenceCounted(false)
                acquire()
            }
            val powerManager = applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "StaticHost:WakeLock").apply {
                setReferenceCounted(false)
                acquire(12 * 60 * 60 * 1000L)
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
            "Servidor Estático",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Mantém o servidor local ativo em segundo plano"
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
            Intent(this, StaticServerService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("StaticHost ativo")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(android.R.drawable.ic_media_pause, "Parar", stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }
}
