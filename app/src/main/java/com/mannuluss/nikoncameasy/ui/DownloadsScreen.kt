@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.mannuluss.nikoncameasy.App
import kotlinx.coroutines.launch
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
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val open: (DlItem) -> Unit = { item ->
        val uri = item.uri
        if (uri != null && !openExternal(ctx, uri, item.obj.fileName)) {
            scope.launch { snackbar.showSnackbar("No hay app para abrir este archivo") }
        }
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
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
                    items(items.asReversed(), key = { it.id }) { DownloadRow(it, open) }
                }
            }
        }
    }
}

private fun openExternal(ctx: android.content.Context, uri: Uri, name: String): Boolean {
    val mime = when {
        name.endsWith(".NEF", true) || name.endsWith(".NRW", true) -> "image/x-nikon-nef"
        name.endsWith(".MOV", true) -> "video/quicktime"
        name.endsWith(".MP4", true) -> "video/mp4"
        else -> "image/jpeg"
    }
    val fallback = if (mime.startsWith("video")) "video/*" else "image/*"
    for (m in listOf(mime, fallback).distinct()) {
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, m)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return true
        } catch (_: ActivityNotFoundException) {
        }
    }
    return false
}

@Composable
private fun DownloadRow(item: DlItem, onOpen: (DlItem) -> Unit) {
    val camera = App.container.camera
    val thumb by produceState<Bitmap?>(null, item.obj.dedupKey) { value = camera.thumbnail(item.obj) }
    val done = item.state is DlState.Done && item.uri != null
    Card(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(enabled = done) { onOpen(item) },
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(64.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surface),
                contentAlignment = Alignment.Center,
            ) {
                val b = thumb
                if (b != null) Image(b.asImageBitmap(), null, Modifier.size(64.dp), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.obj.fileName, style = MaterialTheme.typography.titleSmall)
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
                    DlState.Done -> Text("Completada · ${formatBytes(item.obj.sizeBytes)}", style = MaterialTheme.typography.bodySmall, color = SuccessGreen)
                    is DlState.Failed -> Text("Error: ${s.message}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    DlState.Cancelled -> Text("Cancelada", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (item.state is DlState.Pending || item.state is DlState.Running) {
                IconButton(onClick = { DownloadQueue.cancel(item.id) }) { Icon(Icons.Default.Close, "Cancelar") }
            } else if (done) {
                IconButton(onClick = { onOpen(item) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Abrir") }
            }
        }
    }
}
