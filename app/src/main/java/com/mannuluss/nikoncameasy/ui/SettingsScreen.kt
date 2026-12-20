@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.mannuluss.nikoncameasy.App
import kotlinx.coroutines.launch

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
    var cacheSize by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { cacheSize = c.thumbCache.sizeBytes() }
    val version = remember {
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?" } catch (_: Exception) { "?" }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Ajustes") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") } },
            )
        },
    ) { inner ->
        Column(
            Modifier.padding(inner).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Cámara", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                ssid, { ssid = it; c.settings.ssid = it }, Modifier.fillMaxWidth(),
                label = { Text("Wi-Fi de la cámara (SSID)") }, singleLine = true,
            )
            OutlinedTextField(
                pass, { pass = it; c.settings.password = it }, Modifier.fillMaxWidth(),
                label = { Text("Contraseña") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Reconectar automáticamente", Modifier.weight(1f))
                Switch(auto, { auto = it; c.settings.autoReconnect = it })
            }
            HorizontalDivider()

            Text("Calidad de vista previa", style = MaterialTheme.typography.titleMedium)
            listOf("MEDIUM" to "Media (rápida)", "HIGH" to "Alta (JPG completo, más lenta)").forEach { (key, label) ->
                Row(
                    Modifier.fillMaxWidth().clickable { quality = key; c.settings.previewQuality = key },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(quality == key, { quality = key; c.settings.previewQuality = key })
                    Text(label)
                }
            }
            HorizontalDivider()

            Text("Carpeta de destino", style = MaterialTheme.typography.titleMedium)
            listOf("DCIM" to "DCIM/NikonD5600", "Pictures" to "Pictures/NikonD5600").forEach { (key, label) ->
                Row(
                    Modifier.fillMaxWidth().clickable { dest = key; c.settings.destination = key },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(dest == key, { dest = key; c.settings.destination = key })
                    Text(label)
                }
            }
            HorizontalDivider()

            Text("Datos", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = { scope.launch { c.thumbCache.clear(); cacheSize = c.thumbCache.sizeBytes() } },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Borrar caché de miniaturas (${formatBytes(cacheSize)})") }
            OutlinedButton(onClick = { c.downloadIndex.clear() }, modifier = Modifier.fillMaxWidth()) {
                Text("Olvidar historial de descargas")
            }
            OutlinedButton(onClick = { c.camera.clearRatings() }, modifier = Modifier.fillMaxWidth()) {
                Text("Olvidar valoraciones guardadas")
            }
            Text(
                "Úsalo si cambiaste valoraciones en la cámara",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider()

            Row(
                Modifier.fillMaxWidth().clickable(onClick = onOpenDiagnostics).padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.BugReport, null)
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text("Diagnóstico", style = MaterialTheme.typography.titleSmall)
                    Text("Ver registros de lo ocurrido", style = MaterialTheme.typography.bodySmall)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
            HorizontalDivider()
            Text("Versión $version", style = MaterialTheme.typography.bodySmall)
        }
    }
}
