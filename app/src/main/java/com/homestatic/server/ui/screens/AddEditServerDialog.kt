package com.homestatic.server.ui.screens

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.homestatic.server.model.PortMode

@Composable
fun AddEditServerDialog(
    isEditing: Boolean,
    name: String,
    folderUri: Uri?,
    folderName: String,
    portMode: PortMode,
    manualPort: String,
    onNameChange: (String) -> Unit,
    onPickFolder: () -> Unit,
    onPortModeChange: (PortMode) -> Unit,
    onManualPortChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val manualPortValid = manualPort.toIntOrNull()?.let { it in 1024..65535 } == true
    val canSave = folderUri != null && (portMode == PortMode.AUTOMATIC || manualPortValid)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isEditing) "Editar servidor" else "Novo servidor")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedButton(
                    onClick = onPickFolder,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (folderUri != null) folderName else "Escolher pasta",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    singleLine = true,
                    label = { Text("Nome (opcional)") },
                    placeholder = { Text(folderName.ifEmpty { "Ex: Site local" }) },
                    modifier = Modifier.fillMaxWidth()
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Porta",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = portMode == PortMode.AUTOMATIC,
                            onClick = { onPortModeChange(PortMode.AUTOMATIC) },
                            label = { Text("Automática") }
                        )
                        FilterChip(
                            selected = portMode == PortMode.MANUAL,
                            onClick = { onPortModeChange(PortMode.MANUAL) },
                            label = { Text("Manual") }
                        )
                    }

                    AnimatedVisibility(visible = portMode == PortMode.MANUAL) {
                        OutlinedTextField(
                            value = manualPort,
                            onValueChange = onManualPortChange,
                            singleLine = true,
                            label = { Text("Porta (1024–65535)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = manualPort.isNotEmpty() && !manualPortValid,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onSave, enabled = canSave) {
                Text("Salvar")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar")
            }
        }
    )
}
