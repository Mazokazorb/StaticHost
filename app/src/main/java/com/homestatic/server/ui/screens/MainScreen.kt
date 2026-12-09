package com.homestatic.server.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.homestatic.server.model.PortMode
import com.homestatic.server.model.SavedServerConfig
import com.homestatic.server.model.ServerRuntimeInfo
import com.homestatic.server.model.ServerStatus
import com.homestatic.server.model.ServerUiState
import com.homestatic.server.util.BuildTriggerResult
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    state: ServerUiState,
    onAddServer: () -> Unit,
    onEditServer: (SavedServerConfig) -> Unit,
    onDeleteServer: (String) -> Unit,
    onBuildProject: (String) -> BuildTriggerResult,
    onToggleServer: (String) -> Unit,
    onOpenDiagnostics: () -> Unit
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "StaticHost",
                            fontWeight = FontWeight.SemiBold
                        )
                        if (state.servers.isNotEmpty()) {
                            val active = state.activeServerCount
                            Text(
                                text = if (active == 0) {
                                    "${state.servers.size} salvo(s)"
                                } else {
                                    "$active ativo(s) de ${state.servers.size}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onOpenDiagnostics) {
                        Icon(
                            imageVector = Icons.Outlined.Tune,
                            contentDescription = "Painel técnico"
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            if (state.servers.isNotEmpty()) {
                FloatingActionButton(onClick = onAddServer) {
                    Icon(Icons.Outlined.Add, contentDescription = "Adicionar servidor")
                }
            }
        }
    ) { padding ->
        if (state.servers.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(52.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Nenhum servidor configurado",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Adicione uma pasta (ou projeto Node/Web) e escolha a porta para deixar pronta e ligar quando quiser.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = onAddServer,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Outlined.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Adicionar servidor")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 88.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(state.servers, key = { it.id }) { server ->
                    val runtime = state.runtimes[server.id] ?: ServerRuntimeInfo(server.id)
                    val activeUrl = state.urlFor(server.id)
                    ServerCard(
                        server = server,
                        runtime = runtime,
                        activeUrl = activeUrl,
                        onToggle = { onToggleServer(server.id) },
                        onBuild = {
                            val res = onBuildProject(server.id)
                            if (res is BuildTriggerResult.Error) {
                                scope.launch {
                                    snackbarHostState.showSnackbar(res.message)
                                }
                            }
                        },
                        onEdit = { onEditServer(server) },
                        onDelete = { onDeleteServer(server.id) },
                        onCopyUrl = { url ->
                            clipboard.setText(AnnotatedString(url))
                            scope.launch {
                                snackbarHostState.showSnackbar("Endereço copiado")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ServerCard(
    server: SavedServerConfig,
    runtime: ServerRuntimeInfo,
    activeUrl: String?,
    onToggle: () -> Unit,
    onBuild: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onCopyUrl: (String) -> Unit
) {
    val isRunning = runtime.status == ServerStatus.RUNNING
    val isStarting = runtime.status == ServerStatus.STARTING
    val isBusy = isRunning || isStarting

    val portLabel = when {
        isRunning && runtime.activePort != null -> "Porta ${runtime.activePort}"
        server.portMode == PortMode.AUTOMATIC -> "Porta automática"
        else -> "Porta ${server.manualPort}"
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = server.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${server.folderName} • $portLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Switch(
                    checked = isBusy,
                    onCheckedChange = { onToggle() }
                )
            }

            AnimatedVisibility(visible = activeUrl != null) {
                activeUrl?.let { url ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = url,
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            IconButton(
                                onClick = { onCopyUrl(url) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = "Copiar URL",
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            runtime.errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (server.isNodeProject) {
                    TextButton(onClick = onBuild) {
                        Icon(
                            imageVector = Icons.Outlined.Build,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Compilar (npm)")
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                Row {
                    IconButton(
                        onClick = onEdit,
                        enabled = !isBusy,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = "Editar",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = "Remover",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
