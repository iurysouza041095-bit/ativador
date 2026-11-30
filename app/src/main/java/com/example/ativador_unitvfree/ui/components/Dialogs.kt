package com.example.ativador_unitvfree.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.focusable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ativador_unitvfree.R
import com.example.ativador_unitvfree.data.AppConfig
import com.example.ativador_unitvfree.data.BackupEntry
import com.example.ativador_unitvfree.data.UpdateInfo
import kotlinx.serialization.json.jsonPrimitive

@Composable
fun UpdateDialog(updateInfo: UpdateInfo, onDismiss: () -> Unit, onUpdate: () -> Unit) {
    val versionName = try { updateInfo.latestVersionName.jsonPrimitive.content } catch (_: Exception) { updateInfo.latestVersionName.toString() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.update_available)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.new_version_available, versionName))
                Text(stringResource(R.string.whats_new))
                Text(updateInfo.changelog, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = onUpdate) { Text(stringResource(R.string.update_now)) } },
        dismissButton = { Button(onClick = onDismiss) { Text(stringResource(R.string.later)) } }
    )
}

@Composable
fun SuccessDialog(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.9f),
            shape = MaterialTheme.shapes.medium,
            shadowElevation = 8.dp
        ) {
            Column(
                modifier = Modifier.padding(vertical = 48.dp, horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.success_dialog_title),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(24.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(0.8f)
                ) { Text(stringResource(R.string.back), color = Color.White) }
            }
        }
    }
}

@Composable
fun HelpDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.help_dialog_title)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                HelpTextItem(stringResource(R.string.help_line_1))
                Spacer(modifier = Modifier.height(8.dp))
                HelpTextItem(stringResource(R.string.help_line_2))
                Spacer(modifier = Modifier.height(8.dp))
                HelpTextItem(stringResource(R.string.help_line_3))
                Spacer(modifier = Modifier.height(8.dp))
                HelpTextItem(stringResource(R.string.help_line_4))
                Spacer(modifier = Modifier.height(8.dp))
                HelpTextItem(stringResource(R.string.help_line_5))
                Spacer(modifier = Modifier.height(8.dp))
                HelpTextItem(stringResource(R.string.help_line_6))
                Spacer(modifier = Modifier.height(8.dp))
                HelpTextItem(stringResource(R.string.help_line_7))
                Spacer(modifier = Modifier.height(8.dp))
                HelpTextItem(stringResource(R.string.help_line_8))
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
    )
}

@Composable
fun HelpTextItem(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.focusable()
    )
}

@Composable
fun CleanupConfirmDialog(onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.cleanup_confirm_title)) },
        text = { Text(stringResource(R.string.cleanup_confirm_text)) },
        confirmButton = { Button(onClick = onConfirm) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { Button(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
fun ConfigSourceDialog(onDismiss: () -> Unit, onDownload: () -> Unit, onSelect: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.config_source_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onDownload, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.config_source_download))
                }
                Button(onClick = onSelect, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.config_source_select))
                }
            }
        },
        confirmButton = {},
        dismissButton = { Button(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

@Composable
fun BackupMenuDialog(
    onDismiss: () -> Unit,
    onCreate: () -> Unit,
    onRestore: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_menu_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onCreate, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.backup_create))
                }
                Button(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.backup_restore))
                }
            }
        },
        confirmButton = {},
        dismissButton = { Button(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
    )
}

@Composable
fun RestoreBackupDialog(
    backups: List<BackupEntry>,
    onDismiss: () -> Unit,
    onRestore: (BackupEntry) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.backup_restore_title)) },
        text = {
            Column {
                Text(stringResource(R.string.backup_select))
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(backups) { backup ->
                        Button(
                            onClick = { onRestore(backup) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Text(backup.name, fontWeight = FontWeight.Bold)
                                Text(
                                    "${backup.dateLabel} · ${backup.sizeLabel}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { Button(onClick = onDismiss) { Text(stringResource(R.string.close)) } }
    )
}

@Composable
fun InstallDialog(onDismiss: () -> Unit, onInstallRequest: (AppConfig.UnitvVersion) -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(modifier = Modifier.fillMaxWidth(0.95f), shape = MaterialTheme.shapes.large) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.install_unitv_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                AppConfig.UNITV_VERSIONS.forEach { version ->
                    Button(
                        onClick = { onInstallRequest(version) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(version.versionName) }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
fun RenameConfigDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_config_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.rename_config_text))
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it },
                    label = { Text(stringResource(R.string.rename_config_label)) },
                    suffix = { Text(".config") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = { Button(onClick = { onConfirm(pin) }) { Text(stringResource(R.string.confirm)) } },
        dismissButton = { Button(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } }
    )
}

