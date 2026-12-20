@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CardDefaults
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.service.DlItem
import com.mannuluss.nikoncameasy.service.DlState
import com.mannuluss.nikoncameasy.service.DownloadQueue

@Composable
fun DownloadsScreen(onOpenSettings: () -> Unit) {
    val items by DownloadQueue.items.collectAsStateWithLifecycle()
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text("Descargas") },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Default.Settings, "Ajustes") }
                },
            )
        },
    ) { inner ->
        Column(Modifier.padding(inner).fillMaxSize()) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { DownloadQueue.cancelAll() }) { Text("Cancelar todo") }
                OutlinedButton(onClick = { DownloadQueue.clearFinished() }) { Text("Limpiar terminadas") }
            }
            if (items.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Download, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.outline)
                    Text("No hay descargas", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
                    Text(
                        "Selecciona fotos en la galería o usa «Descargar nuevas».",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(items.asReversed(), key = { it.id }) { DownloadRow(it) }
                }
            }
        }
    }
}

@Composable
private fun DownloadRow(item: DlItem) {
    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(item.obj.fileName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (item.state is DlState.Pending || item.state is DlState.Running) {
                    IconButton(onClick = { DownloadQueue.cancel(item.id) }) { Icon(Icons.Default.Close, "Cancelar") }
                }
            }
            when (val s = item.state) {
                DlState.Pending -> Text("En espera · ${formatBytes(item.obj.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                is DlState.Running -> {
                    LinearProgressIndicator(
                        progress = { if (s.total > 0) (s.done.toFloat() / s.total).coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "${formatBytes(s.done)} / ${formatBytes(s.total)} · %.1f MB/s".format(s.mbPerSec),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                DlState.Done -> Text("Completada · ${formatBytes(item.obj.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                is DlState.Failed -> Text("Error: ${s.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                DlState.Cancelled -> Text("Cancelada", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
