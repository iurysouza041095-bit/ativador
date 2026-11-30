package com.example.ativador_unitvfree.ui.components

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.ativador_unitvfree.R
import com.example.ativador_unitvfree.RemoteManagerState
import com.example.ativador_unitvfree.RemoteServerService

/** Janela apenas informativa: endereço e senha do Remote Manager. */
@Composable
fun RemoteManagerDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val urlPlaceholder = stringResource(R.string.remote_manager_url_placeholder)

    var running by remember { mutableStateOf(RemoteServerService.isRunning) }
    var serverUrl by remember { mutableStateOf(RemoteManagerState.lastUrl ?: urlPlaceholder) }
    var error by remember { mutableStateOf(RemoteManagerState.lastError) }
    val code = remember { RemoteManagerState.auth(context).pairingCode ?: "000000" }

    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                when (intent.action) {
                    RemoteServerService.ACTION_STARTED -> {
                        running = true
                        serverUrl = intent.getStringExtra(RemoteServerService.EXTRA_URL)
                            ?: RemoteManagerState.lastUrl ?: serverUrl
                        error = null
                    }
                    RemoteServerService.ACTION_STOPPED -> {
                        running = false
                        error = null
                    }
                    RemoteServerService.ACTION_FAILED -> {
                        running = false
                        error = intent.getStringExtra(RemoteServerService.EXTRA_MESSAGE)
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(RemoteServerService.ACTION_STARTED)
            addAction(RemoteServerService.ACTION_STOPPED)
            addAction(RemoteServerService.ACTION_FAILED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            context.registerReceiver(receiver, filter)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    fun stopServer() {
        runCatching {
            context.startService(
                Intent(context, RemoteServerService::class.java)
                    .setAction(RemoteServerService.ACTION_STOP)
            )
        }.onFailure { error = it.message }
    }

    fun copyLink() {
        val link = RemoteManagerState.lastUrl ?: serverUrl
        if (link == urlPlaceholder) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("remote_manager_url", link))
        Toast.makeText(context, R.string.remote_manager_link_copied, Toast.LENGTH_SHORT).show()
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().padding(20.dp)
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    stringResource(R.string.remote_manager_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(
                        if (running) R.string.remote_manager_status_active
                        else R.string.remote_manager_status_inactive
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    serverUrl,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { copyLink() }
                )
                Text(
                    stringResource(R.string.remote_manager_code, code),
                    style = MaterialTheme.typography.bodyMedium
                )
                error?.let {
                    Text(it, color = androidx.compose.ui.graphics.Color(0xFFDC2626))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = { stopServer() }) {
                        Text(stringResource(R.string.remote_manager_stop))
                    }
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.remote_manager_close))
                    }
                }
            }
        }
    }
}
