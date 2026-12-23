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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.core.view.WindowCompat
import com.mannuluss.nikoncameasy.storage.LocalMedia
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
    var localPreview by remember { mutableStateOf<Pair<List<LocalMedia>, Int>?>(null) }

    BackHandler(enabled = overlay != 0) { overlay = if (overlay == 2) 1 else 0 }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        c.camera.connect()
    }
    val startConnect: () -> Unit = {
        val missing = listOf(Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.POST_NOTIFICATIONS)
            .filter { ContextCompat.checkSelfPermission(ctx, it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isEmpty()) c.camera.connect() else permLauncher.launch(missing.toTypedArray())
    }

    // Dark status bar icons only over the light hero of the camera tab.
    val view = LocalView.current
    val lightHero = tab == 0 && overlay == 0
    SideEffect {
        WindowCompat.getInsetsController((ctx as ComponentActivity).window, view).isAppearanceLightStatusBars = lightHero
    }

    Box(Modifier.fillMaxSize().background(Pal.Bg)) {
        when (tab) {
            0 -> HomeScreen(onConnect = startConnect, onOpenGallery = { tab = 1 }, onOpenSettings = { overlay = 1 })
            1 -> GalleryScreen(gs, filtered, onConnect = { tab = 0 }, onOpenPreview = { previewStart = it })
            else -> DownloadsScreen(onOpenLocal = { list, i -> localPreview = list to i })
        }
        if (!(tab == 1 && gs.selecting)) {
            FloatingNav(tab, { tab = it }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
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
        localPreview?.let { (list, start) ->
            LocalPreviewOverlay(list, start) { localPreview = null }
        }
    }
}
