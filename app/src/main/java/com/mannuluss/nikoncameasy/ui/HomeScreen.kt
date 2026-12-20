@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.delay
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Battery2Bar
import androidx.compose.material.icons.filled.Battery3Bar
import androidx.compose.material.icons.filled.Battery5Bar
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.camera.ConnState
import com.mannuluss.nikoncameasy.service.DownloadQueue
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(onConnect: () -> Unit, onOpenGallery: () -> Unit) {
    val onConnectRaw = onConnect
    val c = App.container
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val state by c.camera.state.collectAsStateWithLifecycle()
    val objects by c.camera.objects.collectAsStateWithLifecycle()
    val total by c.camera.totalCount.collectAsStateWithLifecycle()
    val loading by c.camera.loadingObjects.collectAsStateWithLifecycle()
    val downloaded by c.downloadIndex.downloaded.collectAsStateWithLifecycle()
    var showDialog by remember { mutableStateOf(false) }
    var searchingNew by remember { mutableStateOf(false) }

    val wifiOffMsg = "Activa el Wi-Fi para conectar con la cámara"
    val wifiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        scope.launch {
            var n = 0
            while (!c.camera.wifiEnabled() && n < 16) { delay(250); n++ }
            if (c.camera.wifiEnabled()) onConnectRaw() else snackbar.showSnackbar(wifiOffMsg)
        }
    }
    val onConnect: () -> Unit = {
        if (c.camera.wifiEnabled()) onConnectRaw()
        else {
            try {
                wifiLauncher.launch(android.content.Intent(android.provider.Settings.Panel.ACTION_WIFI))
            } catch (e: Exception) {
                scope.launch { snackbar.showSnackbar(wifiOffMsg) }
            }
        }
    }

    val busy = state is ConnState.SearchingWifi || state is ConnState.Connecting || state is ConnState.Reconnecting
    val connected = state as? ConnState.Connected

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Nikon Cam Easy") }) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { inner ->
        Column(
            Modifier.padding(inner).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            HeroCard(state, objects.size, total, loading, c.settings.ssid)

            // Main button
            when {
                busy -> OutlinedButton(onClick = { c.camera.disconnect() }, Modifier.fillMaxWidth().height(60.dp)) {
                    Text("Cancelar", style = MaterialTheme.typography.titleMedium)
                }
                connected != null -> FilledTonalButton(onClick = { c.camera.disconnect() }, Modifier.fillMaxWidth().height(60.dp)) {
                    Text("Desconectar", style = MaterialTheme.typography.titleMedium)
                }
                else -> Button(
                    onClick = { if (c.settings.ssid.isBlank()) showDialog = true else onConnect() },
                    Modifier.fillMaxWidth().height(60.dp),
                ) {
                    Icon(Icons.Default.Wifi, null)
                    Text(
                        if (state is ConnState.Error) "  Reintentar" else "  Buscar y conectar",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }

            if (connected != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    QuickAction(
                        icon = Icons.Default.PhotoLibrary,
                        title = "Ver galería",
                        subtitle = if (total > 0) "${formatCount(total)} archivos" else "Tu tarjeta",
                        enabled = true,
                        loading = false,
                        modifier = Modifier.weight(1f),
                        onClick = onOpenGallery,
                    )
                    QuickAction(
                        icon = Icons.Default.Download,
                        title = "Descargar nuevas",
                        subtitle = if (searchingNew) "Buscando…" else "Solo las que faltan",
                        enabled = !searchingNew,
                        loading = searchingNew,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            searchingNew = true
                            scope.launch {
                                try {
                                    val list = c.camera.findNewObjects { it.dedupKey in c.downloadIndex.downloaded.value }
                                    if (list.isEmpty()) {
                                        snackbar.showSnackbar("No hay fotos nuevas")
                                    } else {
                                        DownloadQueue.enqueue(ctx, list)
                                        snackbar.showSnackbar("${list.size} fotos nuevas en cola")
                                    }
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    snackbar.showSnackbar("No se pudo buscar: ${e.message ?: "error"}")
                                } finally {
                                    searchingNew = false
                                }
                            }
                        },
                    )
                }
            }

            if (connected == null && !busy) {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(Icons.Default.Info, null, tint = MaterialTheme.colorScheme.primary)
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Activa el Wi-Fi en la cámara", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Menú Configuración → Wi-Fi → Establecer conexión Wi-Fi. " +
                                    "Luego pulsa «Buscar y conectar».",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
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

private fun stateKey(s: ConnState): Int = when (s) {
    ConnState.Idle -> 0
    ConnState.SearchingWifi -> 1
    ConnState.Connecting -> 2
    is ConnState.Connected -> 3
    is ConnState.Reconnecting -> 4
    is ConnState.Error -> 5
}

@Composable
private fun HeroCard(state: ConnState, loaded: Int, total: Int, loading: Boolean, ssid: String) {
    val cs = MaterialTheme.colorScheme
    val isOk = state is ConnState.Connected
    val isErr = state is ConnState.Error
    val isBusy = state is ConnState.SearchingWifi || state is ConnState.Connecting || state is ConnState.Reconnecting

    val container by animateColorAsState(
        when {
            isOk -> SuccessGreen.copy(alpha = 0.16f).compositeOver(cs.surface)
            isErr -> cs.errorContainer
            isBusy -> cs.primaryContainer
            else -> cs.surfaceVariant
        },
        tween(400), label = "heroContainer",
    )
    val accent by animateColorAsState(
        when {
            isOk -> SuccessGreen
            isErr -> cs.error
            isBusy -> cs.primary
            else -> cs.outline
        },
        tween(400), label = "heroAccent",
    )

    Card(
        Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(96.dp).clip(CircleShape).background(accent.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center,
            ) {
                if (isBusy) CircularProgressIndicator(Modifier.size(96.dp), color = accent, strokeWidth = 3.dp)
                Icon(
                    when {
                        isOk -> Icons.Default.CheckCircle
                        isErr -> Icons.Default.Warning
                        else -> Icons.Default.PhotoCamera
                    },
                    null, Modifier.size(48.dp), tint = accent,
                )
            }

            AnimatedContent(
                targetState = stateKey(state),
                transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) },
                label = "heroText",
            ) { _ ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        statusTitle(state),
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (isOk) SuccessGreen else MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        statusSubtitle(state),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (state is ConnState.Connected) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    InfoChip(batteryIcon(state.battery), state.battery?.let { "$it %" } ?: "—")
                    InfoChip(Icons.Default.PhotoLibrary, if (total > 0) "${formatCount(total)} archivos" else "—")
                }
                if (ssid.isNotBlank()) InfoChip(Icons.Default.Wifi, ssid)
                if (loading) {
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Sync, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "  Sincronizando… (${formatCount(loaded)} de ${formatCount(total)})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (total > 0) {
                            LinearProgressIndicator(
                                progress = { (loaded.toFloat() / total).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                                color = SuccessGreen,
                            )
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape), color = SuccessGreen)
                        }
                    }
                }
            }
        }
    }
}

private fun Color.compositeOver(background: Color): Color {
    val a = alpha
    return Color(
        red = red * a + background.red * (1 - a),
        green = green * a + background.green * (1 - a),
        blue = blue * a + background.blue * (1 - a),
        alpha = 1f,
    )
}

@Composable
private fun InfoChip(icon: ImageVector, text: String) {
    AssistChip(
        onClick = {},
        label = { Text(text) },
        leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) },
    )
}

@Composable
private fun QuickAction(
    icon: ImageVector,
    title: String,
    subtitle: String,
    enabled: Boolean,
    loading: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Card(
        modifier.clip(MaterialTheme.shapes.medium).clickable(enabled = enabled, onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (loading) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            else Icon(icon, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f))
        }
    }
}

private fun batteryIcon(level: Int?): ImageVector = when {
    level == null -> Icons.Default.BatteryFull
    level >= 90 -> Icons.Default.BatteryFull
    level >= 60 -> Icons.Default.Battery5Bar
    level >= 35 -> Icons.Default.Battery3Bar
    level >= 15 -> Icons.Default.Battery2Bar
    else -> Icons.Default.BatteryAlert
}

private fun statusTitle(s: ConnState): String = when (s) {
    ConnState.Idle -> "Desconectada"
    ConnState.SearchingWifi -> "Buscando Wi-Fi de la cámara…"
    ConnState.Connecting -> "Conectando con la cámara…"
    is ConnState.Connected -> "Conectada"
    is ConnState.Reconnecting -> "Reconectando (${s.attempt}/3)"
    is ConnState.Error -> if (isWifiOff(s)) "Wi-Fi apagado" else "Error de conexión"
}

private fun statusSubtitle(s: ConnState): String = when (s) {
    ConnState.Idle -> "Nikon D5600 · toca «Buscar y conectar»"
    ConnState.SearchingWifi -> "Asegúrate de que el Wi-Fi de la cámara esté activo"
    ConnState.Connecting -> "Abriendo sesión PTP/IP"
    is ConnState.Connected -> {
        val model = s.info.model.ifBlank { "D5600" }
        val name = if (model.startsWith("Nikon", true)) model else "Nikon $model"
        if (s.info.deviceVersion.isBlank()) name else "$name · fw ${s.info.deviceVersion}"
    }
    is ConnState.Reconnecting -> "Se perdió la conexión, reintentando…"
    is ConnState.Error -> if (isWifiOff(s)) "Toca Reintentar para activarlo" else s.message
}

private fun isWifiOff(s: ConnState.Error): Boolean = s.message.contains("apagado", ignoreCase = true)
