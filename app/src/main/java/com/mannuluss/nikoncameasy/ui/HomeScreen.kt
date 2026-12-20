@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.camera.ConnState
import com.mannuluss.nikoncameasy.service.DownloadQueue

@Composable
fun HomeScreen(onConnect: () -> Unit, onOpenGallery: () -> Unit) {
    val c = App.container
    val ctx = LocalContext.current
    val state by c.camera.state.collectAsStateWithLifecycle()
    val objects by c.camera.objects.collectAsStateWithLifecycle()
    val downloaded by c.downloadIndex.downloaded.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }

    val busy = state is ConnState.SearchingWifi || state is ConnState.Connecting || state is ConnState.Reconnecting
    val connected = state as? ConnState.Connected
    val newOnes = objects.filter { it.dedupKey !in downloaded }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Nikon Cam Easy") }) },
    ) { inner ->
        Column(
            Modifier.padding(inner).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (state is ConnState.Error) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.secondaryContainer,
                ),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.PhotoCamera, null, Modifier.size(32.dp))
                        Text(
                            statusLabel(state),
                            style = MaterialTheme.typography.headlineSmall,
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                    (state as? ConnState.Error)?.let { Text(it.message, style = MaterialTheme.typography.bodyMedium) }
                    connected?.let {
                        Text(it.info.model.ifBlank { "Nikon" }, style = MaterialTheme.typography.titleMedium)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.BatteryFull, null, Modifier.size(20.dp))
                            Text(
                                " ${it.battery?.let { b -> "$b %" } ?: "—"}",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            Text("   •   ${objects.size} archivos en la tarjeta", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }

            if (busy) {
                Button(onClick = { c.camera.disconnect() }, Modifier.fillMaxWidth().height(60.dp)) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Text("  Cancelar", style = MaterialTheme.typography.titleMedium)
                }
            } else if (connected != null) {
                OutlinedButton(onClick = { c.camera.disconnect() }, Modifier.fillMaxWidth().height(60.dp)) {
                    Text("Desconectar", style = MaterialTheme.typography.titleMedium)
                }
            } else {
                Button(
                    onClick = { if (c.settings.ssid.isBlank()) showDialog = true else onConnect() },
                    Modifier.fillMaxWidth().height(60.dp),
                ) { Text("Buscar y conectar", style = MaterialTheme.typography.titleMedium) }
            }

            if (connected != null) {
                Button(onClick = onOpenGallery, Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PhotoLibrary, null)
                    Spacer(8)
                    Text("Ver fotos")
                }
                Button(
                    onClick = { DownloadQueue.enqueue(ctx, newOnes) },
                    enabled = newOnes.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Default.Download, null)
                    Spacer(8)
                    Text("Descargar nuevas (${newOnes.size})")
                }
            }
        }
    }

    if (showDialog) {
        var ssid by remember { mutableStateOf(c.settings.ssid) }
        var pass by remember { mutableStateOf(c.settings.password) }
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Wi-Fi de la cámara") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "En la cámara: Menú Configuración → Wi-Fi → Establecer conexión Wi-Fi",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(ssid, { ssid = it }, label = { Text("Nombre de red (SSID)") }, singleLine = true)
                    OutlinedTextField(
                        pass, { pass = it }, label = { Text("Contraseña") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = ssid.isNotBlank(),
                    onClick = {
                        c.settings.ssid = ssid
                        c.settings.password = pass
                        showDialog = false
                        onConnect()
                    },
                ) { Text("Guardar y conectar") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun Spacer(w: Int) = androidx.compose.foundation.layout.Spacer(Modifier.width(w.dp))

private fun statusLabel(s: ConnState): String = when (s) {
    ConnState.Idle -> "Desconectada"
    ConnState.SearchingWifi -> "Buscando Wi-Fi…"
    ConnState.Connecting -> "Conectando…"
    is ConnState.Connected -> "Conectada"
    is ConnState.Reconnecting -> "Reconectando (${s.attempt}/3)"
    is ConnState.Error -> "Error"
}
