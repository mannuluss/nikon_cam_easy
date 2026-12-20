@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.mannuluss.nikoncameasy.App

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { NikonTheme { AppRoot() } }
    }
}

@Composable
fun AppRoot() {
    val c = App.container
    val ctx = LocalContext.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var overlay by rememberSaveable { mutableIntStateOf(0) } // 0 none, 1 Ajustes, 2 Diagnóstico

    val gs = remember { GalleryUiState() }
    val filtered = rememberFilteredObjects(gs)
    val downloaded by c.downloadIndex.downloaded.collectAsStateWithLifecycle()
    var previewStart by remember { mutableStateOf<Int?>(null) }

    BackHandler(enabled = overlay != 0) { overlay = if (overlay == 2) 1 else 0 }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        c.camera.connect()
    }
    val startConnect: () -> Unit = {
        val missing = listOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.POST_NOTIFICATIONS)
            .filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) c.camera.connect() else permLauncher.launch(missing.toTypedArray())
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("Inicio") })
                    NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.PhotoLibrary, null) }, label = { Text("Galería") })
                    NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.Download, null) }, label = { Text("Descargas") })
                }
            },
        ) { inner ->
            Box(Modifier.padding(inner)) {
                when (tab) {
                    0 -> HomeScreen(onConnect = startConnect, onOpenGallery = { tab = 1 })
                    1 -> GalleryScreen(gs, filtered, onConnect = { tab = 0 }, onOpenPreview = { previewStart = it })
                    else -> DownloadsScreen(onOpenSettings = { overlay = 1 })
                }
            }
        }
        if (overlay != 0) {
            Surface(Modifier.fillMaxSize()) {
                if (overlay == 1) SettingsScreen(onBack = { overlay = 0 }, onOpenDiagnostics = { overlay = 2 })
                else DiagnosticsScreen(onBack = { overlay = 1 })
            }
        }
        previewStart?.let { start ->
            PreviewOverlay(filtered, start, downloaded) { previewStart = null }
        }
    }
}
