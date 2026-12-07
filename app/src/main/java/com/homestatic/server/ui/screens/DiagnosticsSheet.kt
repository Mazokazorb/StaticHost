package com.homestatic.server.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.homestatic.server.model.RequestLogEntry
import com.homestatic.server.model.ServerStatus
import com.homestatic.server.model.ServerUiState
import com.homestatic.server.util.QrCodeGenerator
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsSheet(
    state: ServerUiState,
    onDismiss: () -> Unit,
    onAllowListingChange: (Boolean) -> Unit,
    onEnableCorsChange: (Boolean) -> Unit,
    onKeepAwakeChange: (Boolean) -> Unit,
    onClearLogs: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedTab by remember { mutableIntStateOf(0) }
    val anyActive = state.activeServerCount > 0

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Painel Técnico",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(12.dp))

            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("Resumo") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("Logs (${state.logs.size})") })
                Tab(selected = selectedTab == 2, onClick = { selectedTab = 2 }, text = { Text("Opções") })
            }

            Spacer(Modifier.height(16.dp))

            when (selectedTab) {
                0 -> SummaryTab(state)
                1 -> LogsTab(state.logs, onClearLogs)
                2 -> OptionsTab(
                    state = state,
                    locked = anyActive,
                    onAllowListingChange = onAllowListingChange,
                    onEnableCorsChange = onEnableCorsChange,
                    onKeepAwakeChange = onKeepAwakeChange
                )
            }
        }
    }
}

@Composable
private fun SummaryTab(state: ServerUiState) {
    val activeServers = state.servers.filter { state.runtimes[it.id]?.status == ServerStatus.RUNNING }
    var selectedQrId by remember(activeServers) { mutableStateOf(activeServers.firstOrNull()?.id) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        InfoRow("Servidores ativos", "${state.activeServerCount} de ${state.servers.size}")
        InfoRow("IP Local", state.localIp)
        InfoRow("Conexões ativas", state.totalActiveConnections.toString())
        InfoRow("Requisições totais", state.stats.totalRequests.toString())
        InfoRow("Erros (4xx/5xx)", state.stats.errorCount.toString())
        InfoRow("Tráfego enviado", formatBytes(state.stats.totalBytesServed))

        if (activeServers.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            if (activeServers.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    activeServers.forEach { s ->
                        FilterChip(
                            selected = selectedQrId == s.id,
                            onClick = { selectedQrId = s.id },
                            label = { Text(s.name) }
                        )
                    }
                }
            }

            val qrUrl = selectedQrId?.let { state.urlFor(it) }
            val qrBitmap = remember(qrUrl) { qrUrl?.let { QrCodeGenerator.generate(it, 360) } }
            if (qrBitmap != null && qrUrl != null) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = qrUrl,
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .background(androidx.compose.ui.graphics.Color.White, RoundedCornerShape(12.dp))
                            .padding(10.dp)
                    ) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR Code do servidor",
                            modifier = Modifier.size(150.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LogsTab(logs: List<RequestLogEntry>, onClearLogs: () -> Unit) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Requisições recentes",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            IconButton(onClick = onClearLogs, enabled = logs.isNotEmpty()) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Limpar logs")
            }
        }

        if (logs.isEmpty()) {
            Text(
                text = "Nenhuma requisição registrada ainda.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(logs, key = { it.id }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${entry.method} ${entry.path}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = entry.statusCode.toString(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (entry.statusCode >= 400) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "${entry.serverName} (:${entry.port}) • ${entry.timestamp} • ${entry.clientIp} • ${formatBytes(entry.bytesSent)} • ${entry.durationMs}ms",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionsTab(
    state: ServerUiState,
    locked: Boolean,
    onAllowListingChange: (Boolean) -> Unit,
    onEnableCorsChange: (Boolean) -> Unit,
    onKeepAwakeChange: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (locked) {
            Text(
                text = "Desative os servidores para alterar estas opções.",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error
            )
        }
        OptionSwitchRow(
            title = "Listar arquivos da pasta",
            subtitle = "Exibe índice HTML quando não houver index.html",
            checked = state.options.allowDirectoryListing,
            enabled = !locked,
            onCheckedChange = onAllowListingChange
        )
        HorizontalDivider()
        OptionSwitchRow(
            title = "Cabeçalhos CORS (*)",
            subtitle = "Permite acesso via fetch/XHR de outras origens na rede",
            checked = state.options.enableCors,
            enabled = !locked,
            onCheckedChange = onEnableCorsChange
        )
        HorizontalDivider()
        OptionSwitchRow(
            title = "Manter Wi-Fi ativo",
            subtitle = "Evita hibernação da rede enquanto houver servidor ligado",
            checked = state.options.keepWifiAwake,
            enabled = !locked,
            onCheckedChange = onKeepAwakeChange
        )
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun OptionSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}
