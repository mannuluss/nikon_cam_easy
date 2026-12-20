@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.camera.ConnState
import com.mannuluss.nikoncameasy.ptp.CameraObject
import com.mannuluss.nikoncameasy.ptp.MediaKind
import com.mannuluss.nikoncameasy.service.DownloadQueue

private enum class GalleryFilter(val label: String) {
    ALL("Todas"), JPG("JPG"), RAW("RAW"), VIDEO("Video"), NEW("No descargadas")
}

@Composable
fun GalleryScreen(onConnect: () -> Unit) {
    val c = App.container
    val ctx = LocalContext.current
    val state by c.camera.state.collectAsStateWithLifecycle()
    val objects by c.camera.objects.collectAsStateWithLifecycle()
    val loading by c.camera.loadingObjects.collectAsStateWithLifecycle()
    val downloaded by c.downloadIndex.downloaded.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(GalleryFilter.ALL) }
    var selected by remember { mutableStateOf(setOf<Int>()) }

    BackHandler(enabled = selected.isNotEmpty()) { selected = emptySet() }

    val filtered = remember(objects, filter, downloaded) {
        objects.filter {
            when (filter) {
                GalleryFilter.ALL -> true
                GalleryFilter.JPG -> it.kind == MediaKind.JPEG
                GalleryFilter.RAW -> it.kind == MediaKind.RAW
                GalleryFilter.VIDEO -> it.kind == MediaKind.VIDEO
                GalleryFilter.NEW -> it.dedupKey !in downloaded
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(if (selected.isEmpty()) "Galería" else "${selected.size} seleccionadas") },
                actions = {
                    IconButton(onClick = { c.camera.refreshObjects() }, enabled = state is ConnState.Connected) {
                        Icon(Icons.Default.Refresh, "Actualizar")
                    }
                },
            )
        },
    ) { inner ->
        Box(Modifier.padding(inner).fillMaxSize()) {
            if (state !is ConnState.Connected && objects.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("No hay conexión con la cámara", style = MaterialTheme.typography.titleMedium)
                    Button(onClick = onConnect, Modifier.padding(top = 16.dp)) { Text("Ir a conectar") }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GalleryFilter.entries.forEach { f ->
                            FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                        }
                    }
                    if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(110.dp),
                        contentPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 90.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.handle }) { obj ->
                            val sel = obj.handle in selected
                            GalleryCell(
                                obj = obj,
                                isDownloaded = obj.dedupKey in downloaded,
                                isSelected = sel,
                                onClick = { selected = if (sel) selected - obj.handle else selected + obj.handle },
                            )
                        }
                    }
                }
            }

            if (selected.isNotEmpty()) {
                Surface(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                    shape = RoundedCornerShape(20.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp,
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(onClick = { selected = filtered.map { it.handle }.toSet() }) { Text("Seleccionar todo") }
                        Button(
                            onClick = {
                                val list = filtered.filter { it.handle in selected }
                                DownloadQueue.enqueue(ctx, list)
                                Toast.makeText(ctx, "${list.size} en cola", Toast.LENGTH_SHORT).show()
                                selected = emptySet()
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Descargar (${selected.size})") }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryCell(obj: CameraObject, isDownloaded: Boolean, isSelected: Boolean, onClick: () -> Unit) {
    val camera = App.container.camera
    val bmp by produceState<Bitmap?>(null, obj.dedupKey) { value = camera.thumbnail(obj) }
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
    ) {
        val b = bmp
        if (b != null) {
            Image(b.asImageBitmap(), obj.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(Icons.Default.PhotoCamera, null, Modifier.align(Alignment.Center).size(32.dp), tint = MaterialTheme.colorScheme.outline)
        }
        Surface(
            Modifier.align(Alignment.TopStart).padding(4.dp),
            shape = RoundedCornerShape(4.dp),
            color = Color.Black.copy(alpha = 0.6f),
        ) {
            Text(
                when (obj.kind) {
                    MediaKind.JPEG -> "JPG"
                    MediaKind.RAW -> "RAW"
                    MediaKind.VIDEO -> "VIDEO"
                    else -> "?"
                },
                Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (isDownloaded) {
            Icon(
                Icons.Default.CheckCircle, "Descargada",
                Modifier.align(Alignment.BottomEnd).padding(4.dp).size(20.dp),
                tint = Color(0xFF4CAF50),
            )
        }
        if (isSelected) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)))
            Icon(
                Icons.Default.Check, null,
                Modifier.align(Alignment.Center).size(36.dp),
                tint = Color.White,
            )
        }
    }
}
