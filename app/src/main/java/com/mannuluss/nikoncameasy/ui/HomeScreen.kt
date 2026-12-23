package com.mannuluss.nikoncameasy.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Battery2Bar
import androidx.compose.material.icons.filled.Battery3Bar
import androidx.compose.material.icons.filled.Battery5Bar
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.camera.ConnState
import com.mannuluss.nikoncameasy.service.DownloadQueue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val DotIdle = Color(0xFF77879A)
private val DotBusy = Color(0xFFC96500)
private val DotOn = Color(0xFF137A43)
private val DotError = Color(0xFFD64545)
private val GhostBusy = Color(0xFFFFD25A)
private val CancelBg = Color(0xFF234465)

@Composable
fun HomeScreen(onConnect: () -> Unit, onOpenGallery: () -> Unit, onOpenSettings: () -> Unit) {
    val onConnectRaw = onConnect
    val c = App.container
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val state by c.camera.state.collectAsStateWithLifecycle()
    val objects by c.camera.objects.collectAsStateWithLifecycle()
    val total by c.camera.totalCount.collectAsStateWithLifecycle()
    val loading by c.camera.loadingObjects.collectAsStateWithLifecycle()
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
    val error = state as? ConnState.Error

    // Newest photo of the card as the "Ver fotos" background.
    val newest = objects.firstOrNull()
    val newestThumb by produceState<Bitmap?>(null, newest?.dedupKey) {
        value = newest?.let { c.camera.thumbnail(it) }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Hero(
                state = state,
                busy = busy,
                connected = connected != null,
                loaded = objects.size,
                total = total,
                loading = loading,
                onSettings = onOpenSettings,
            )
            Column(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when {
                    busy -> {
                        InfoBlock(busyTitle(state), busySubtitle(state), titleSize = 20, topPad = 6)
                        Box(
                            Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(CancelBg)
                                .clickable { c.camera.disconnect() },
                            contentAlignment = Alignment.Center,
                        ) { Text("Cancelar", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                    }
                    connected != null -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            PhotosTile(newestThumb, Modifier.weight(1f), onOpenGallery)
                            DownloadTile(
                                searching = searchingNew,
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
                        Row(
                            Modifier.fillMaxWidth().height(48.dp).clip(CircleShape).clickable { c.camera.disconnect() },
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.PowerSettingsNew, null, Modifier.size(19.dp), tint = Pal.Muted)
                            Text("Desconectar", color = Pal.Muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    else -> {
                        SunButton(
                            text = if (error != null) "Reintentar" else "Conectar",
                            onClick = { if (c.settings.ssid.isBlank()) showDialog = true else onConnect() },
                            modifier = Modifier.fillMaxWidth(),
                            icon = Icons.Default.Wifi,
                        )
                        if (error != null) {
                            val wifiOff = isWifiOff(error)
                            InfoBlock(
                                if (wifiOff) "Wi-Fi apagado" else "Error de conexión",
                                if (wifiOff) "Toca Reintentar para activarlo" else error.message,
                                titleSize = 16, topPad = 10,
                            )
                        } else {
                            InfoBlock(
                                "Activa el Wi-Fi en la cámara",
                                "Menú Configuración, Wi-Fi,\nEstablecer conexión Wi-Fi",
                                titleSize = 16, topPad = 10,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(DockClearance))
        }

        SnackbarHost(
            snackbar,
            Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 100.dp),
        )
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
                        fontSize = 13.sp, color = Pal.Muted,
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
private fun Hero(
    state: ConnState,
    busy: Boolean,
    connected: Boolean,
    loaded: Int,
    total: Int,
    loading: Boolean,
    onSettings: () -> Unit,
) {
    val isError = state is ConnState.Error
    val hero by animateColorAsState(
        when { connected -> Pal.Sun; busy -> Pal.SunSoft; else -> Pal.IdleHero }, tween(400), label = "hero",
    )
    val ghost by animateColorAsState(
        when { connected -> Pal.SunDeep; busy -> GhostBusy; else -> Pal.IdleGhost }, tween(400), label = "ghost",
    )
    val dot by animateColorAsState(
        when { connected -> DotOn; busy -> DotBusy; isError -> DotError; else -> DotIdle }, tween(400), label = "dot",
    )
    val mood = when { connected -> CamMood.ON; busy -> CamMood.SEARCHING; else -> CamMood.IDLE }
    val battery = (state as? ConnState.Connected)?.battery

    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(bottomStart = 44.dp, bottomEnd = 44.dp)).background(hero)) {
        Box(Modifier.statusBarsPadding().fillMaxWidth().height(442.dp)) {
            // Giant ghost model name, scaled to the width.
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 90.dp)) {
                val fs = minOf(126f, maxWidth.value / 3.1f)
                Text(
                    "D5600",
                    Modifier.fillMaxWidth(),
                    color = ghost,
                    fontSize = with(LocalDensity.current) { fs.dp.toSp() },
                    lineHeight = with(LocalDensity.current) { fs.dp.toSp() },
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-fs / 25f).sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            if (busy) PulseRings(Modifier.fillMaxSize())
            Camera3D(mood, Modifier.padding(top = 84.dp).fillMaxWidth().height(310.dp))

            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        deviceName(state), color = Pal.Ink, fontSize = 30.sp, lineHeight = 33.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
                        Text(statusLabel(state), color = Pal.Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
                CircleButton(Icons.Default.Tune, "Ajustes", onSettings, bg = Color.White, fg = Pal.Ink)
            }

            if (connected) {
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (loading) {
                        val bar = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                        if (total > 0) {
                            LinearProgressIndicator(
                                progress = { (loaded.toFloat() / total).coerceIn(0f, 1f) },
                                modifier = bar, color = Pal.Ink, trackColor = Pal.SunTrack,
                            )
                        } else {
                            LinearProgressIndicator(bar, color = Pal.Ink, trackColor = Pal.SunTrack)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (loading) "Sincronizando… (${formatCount(loaded)} de ${formatCount(total)})"
                            else if (total > 0) "${formatCount(total)} archivos" else "",
                            color = Pal.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                        )
                        if (battery != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(batteryIcon(battery), null, Modifier.size(22.dp).rotate(90f), tint = Pal.Ink)
                                Text("$battery %", color = Pal.Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** White concentric rings gently pulsing around the camera. */
@Composable
private fun PulseRings(modifier: Modifier) {
    val t = rememberInfiniteTransition(label = "rings")
    val k by t.animateFloat(
        0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Reverse), label = "k",
    )
    Canvas(modifier) {
        val center = androidx.compose.ui.geometry.Offset(size.width / 2f, 230.dp.toPx())
        listOf(130f to 0.8f, 176f to 0.5f, 222f to 0.28f).forEachIndexed { i, (r, a) ->
            val phase = if (i % 2 == 0) k else 1f - k
            drawCircle(
                Color.White.copy(alpha = a * (0.65f + 0.35f * phase)),
                radius = (r + 5f * phase).dp.toPx(), center = center, style = Stroke(3.dp.toPx()),
            )
        }
    }
}

@Composable
private fun InfoBlock(title: String, subtitle: String, titleSize: Int, topPad: Int) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = topPad.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(title, fontSize = titleSize.sp, fontWeight = if (titleSize > 16) FontWeight.Bold else FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(subtitle, fontSize = 15.sp, lineHeight = 22.sp, color = Pal.Muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun PhotosTile(thumb: Bitmap?, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.height(164.dp).clip(RoundedCornerShape(28.dp)).background(Pal.Card).clickable(onClick = onClick)) {
        if (thumb != null) {
            Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Default.Image, null, Modifier.align(Alignment.Center).size(40.dp), tint = Pal.CardLine)
        }
        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Pal.Card)
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Ver fotos", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp), tint = Color.White)
        }
    }
}

@Composable
private fun DownloadTile(searching: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(164.dp).clip(RoundedCornerShape(28.dp)).background(Pal.Sun)
            .clickable(enabled = !searching, onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.size(48.dp).clip(CircleShape).background(Pal.Ink), contentAlignment = Alignment.Center) {
            if (searching) CircularProgressIndicator(Modifier.size(24.dp), color = Pal.Sun, strokeWidth = 2.5.dp)
            else Icon(Icons.Default.Download, null, Modifier.size(24.dp), tint = Pal.Sun)
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Descargar nuevas", color = Pal.Ink, fontSize = 16.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold)
            Text(
                if (searching) "Buscando…" else "Solo las que faltan",
                color = Pal.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
            )
        }
    }
}

private fun batteryIcon(level: Int) = when {
    level >= 90 -> Icons.Default.BatteryFull
    level >= 60 -> Icons.Default.Battery5Bar
    level >= 35 -> Icons.Default.Battery3Bar
    level >= 15 -> Icons.Default.Battery2Bar
    else -> Icons.Default.BatteryAlert
}

private fun deviceName(s: ConnState): String {
    if (s !is ConnState.Connected) return "Nikon D5600"
    val model = s.info.model.ifBlank { "D5600" }
    return if (model.startsWith("Nikon", true)) model else "Nikon $model"
}

private fun statusLabel(s: ConnState): String = when (s) {
    ConnState.Idle -> "Sin conexión"
    ConnState.SearchingWifi -> "Buscando"
    ConnState.Connecting -> "Conectando"
    is ConnState.Connected -> "Conectada"
    is ConnState.Reconnecting -> "Reconectando (${s.attempt}/3)"
    is ConnState.Error -> if (isWifiOff(s)) "Wi-Fi apagado" else "Error de conexión"
}

private fun busyTitle(s: ConnState): String = when (s) {
    ConnState.Connecting -> "Conectando con la cámara"
    is ConnState.Reconnecting -> "Reconectando (${s.attempt}/3)"
    else -> "Buscando tu cámara"
}

private fun busySubtitle(s: ConnState): String = when (s) {
    ConnState.Connecting -> "Abriendo sesión PTP/IP"
    is ConnState.Reconnecting -> "Se perdió la conexión, reintentando…"
    else -> "Deja encendido el Wi-Fi de la D5600"
}

private fun isWifiOff(s: ConnState.Error): Boolean = s.message.contains("apagado", ignoreCase = true)
