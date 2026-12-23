package com.mannuluss.nikoncameasy.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mannuluss.nikoncameasy.App
import kotlinx.coroutines.launch

private val Divider = Color(0xFF2B4B6D)

@Composable
fun SettingsScreen(onBack: () -> Unit, onOpenDiagnostics: () -> Unit) {
    val c = App.container
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ssid by remember { mutableStateOf(c.settings.ssid) }
    var pass by remember { mutableStateOf(c.settings.password) }
    var dest by remember { mutableStateOf(c.settings.destination) }
    var quality by remember { mutableStateOf(c.settings.previewQuality) }
    var auto by remember { mutableStateOf(c.settings.autoReconnect) }
    var wifiOpen by remember { mutableStateOf(false) }
    var cacheSize by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { cacheSize = c.thumbCache.sizeBytes() }
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?" } catch (_: Exception) { "?" }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        Row(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 26.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Atrás", onBack)
            Text("Ajustes", fontSize = 34.sp, lineHeight = 37.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
        }

        Column(Modifier.padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Section("Conexión") {
                Column(Modifier.animateContentSize()) {
                    Item(
                        "Wi-Fi de la cámara", "Nombre de red y contraseña",
                        Modifier.clickable { wifiOpen = !wifiOpen },
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                            Modifier.size(22.dp).rotate(if (wifiOpen) 90f else 0f),
                        )
                    }
                    AnimatedVisibility(wifiOpen) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                ssid, { ssid = it; c.settings.ssid = it }, Modifier.fillMaxWidth(),
                                label = { Text("Nombre de red (SSID)") }, singleLine = true,
                            )
                            OutlinedTextField(
                                pass, { pass = it; c.settings.password = it }, Modifier.fillMaxWidth(),
                                label = { Text("Contraseña") }, singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                            )
                        }
                    }
                }
                Rule()
                Item("Reconectar sola", "Si se pierde la señal") {
                    Switch(
                        auto, { auto = it; c.settings.autoReconnect = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Pal.Ink, checkedTrackColor = Pal.Sun, checkedBorderColor = Pal.Sun,
                            uncheckedThumbColor = Pal.Muted, uncheckedTrackColor = Pal.Bg, uncheckedBorderColor = Pal.CardLine,
                        ),
                    )
                }
            }

            Section("Vista previa") {
                Segmented(listOf("MEDIUM" to "Rápida", "HIGH" to "Alta calidad"), quality) {
                    quality = it; c.settings.previewQuality = it
                }
                Caption("Alta calidad descarga el JPG completo y es más lenta")
            }

            Section("Guardar en") {
                Segmented(listOf("DCIM" to "DCIM", "Pictures" to "Pictures"), dest) {
                    dest = it; c.settings.destination = it
                }
                Caption("Carpeta: $dest/NikonD5600")
            }

            Section("Datos guardados") {
                Item("Miniaturas", formatBytes(cacheSize)) {
                    TextAction("Borrar") { scope.launch { c.thumbCache.clear(); cacheSize = c.thumbCache.sizeBytes() } }
                }
                Rule()
                Item("Historial de descargas") { TextAction("Borrar") { c.downloadIndex.clear() } }
                Rule()
                Item("Valoraciones", "Si cambiaste estrellas en la cámara") {
                    TextAction("Borrar") { c.camera.clearRatings() }
                }
            }

            Section("Ayuda") {
                Item("Diagnóstico", "Registros de lo ocurrido", Modifier.clickable(onClick = onOpenDiagnostics)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(22.dp))
                }
            }

            Text(
                "Versión $version",
                Modifier.fillMaxWidth(), color = Pal.Muted, fontSize = 13.sp, textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.navigationBarsPadding().height(24.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, Modifier.padding(horizontal = 6.dp), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Pal.Card).padding(vertical = 6.dp)) {
            content()
        }
    }
}

@Composable
private fun Item(title: String, subtitle: String? = null, modifier: Modifier = Modifier, trailing: @Composable () -> Unit) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (subtitle != null) Text(subtitle, fontSize = 14.sp, color = Pal.Muted)
        }
        trailing()
    }
}

@Composable
private fun Rule() {
    Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(Divider))
}

@Composable
private fun Caption(text: String) {
    Text(text, Modifier.padding(horizontal = 18.dp, vertical = 6.dp), fontSize = 13.sp, color = Pal.Muted)
}

@Composable
private fun TextAction(text: String, onClick: () -> Unit) {
    TextButton(onClick, Modifier.height(44.dp), colors = ButtonDefaults.textButtonColors(contentColor = Pal.Sun)) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun Segmented(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(26.dp)).background(Pal.Bg).padding(4.dp),
    ) {
        options.forEach { (key, label) ->
            val on = key == selected
            Box(
                Modifier.weight(1f).height(44.dp).clip(CircleShape)
                    .background(if (on) Pal.Sun else Color.Transparent)
                    .clickable { onSelect(key) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label, color = if (on) Pal.Ink else Color.White, fontSize = 15.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold,
                )
            }
        }
    }
}
