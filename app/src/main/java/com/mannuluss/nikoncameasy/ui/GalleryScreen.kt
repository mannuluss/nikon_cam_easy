@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.mannuluss.nikoncameasy.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
    val total by c.camera.totalCount.collectAsStateWithLifecycle()
    val hasMore by c.camera.hasMore.collectAsStateWithLifecycle()
    val loading by c.camera.loadingObjects.collectAsStateWithLifecycle()
    val downloaded by c.downloadIndex.downloaded.collectAsStateWithLifecycle()
    var filter by rememberSaveable { mutableStateOf(GalleryFilter.ALL) }
    var selected by remember { mutableStateOf(setOf<Int>()) }
    var preview by remember { mutableStateOf<CameraObject?>(null) }
    val gridState = rememberLazyGridState()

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

    // Infinite scroll: near the end (or too few items to scroll) -> load the next page.
    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - 12
        }
    }
    LaunchedEffect(nearEnd, objects.size, filtered.size, hasMore, loading) {
        if (nearEnd && hasMore && !loading) c.camera.loadMore()
    }

    val shimmer = rememberInfiniteTransition(label = "shimmer")
        .animateFloat(0.25f, 0.6f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "shimmerAlpha")

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(if (selected.isEmpty()) "Galería" else "${selected.size} seleccionadas")
                        if (selected.isEmpty() && total > 0) {
                            Text(
                                "${formatCount(objects.size)} de ${formatCount(total)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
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
                        Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GalleryFilter.entries.forEach { f ->
                            FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label) })
                        }
                    }
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(110.dp),
                        contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 100.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(filtered, key = { it.handle }) { obj ->
                            val sel = obj.handle in selected
                            GalleryCell(
                                obj = obj,
                                shimmer = shimmer,
                                isDownloaded = obj.dedupKey in downloaded,
                                isSelected = sel,
                                onClick = {
                                    if (selected.isNotEmpty()) selected = if (sel) selected - obj.handle else selected + obj.handle
                                    else preview = obj
                                },
                                onLongClick = { if (!sel) selected = selected + obj.handle },
                            )
                        }
                        if (hasMore || loading) {
                            item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                                Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
                                }
                            }
                        }
                    }
                }
            }

            if (selected.isNotEmpty()) {
                Surface(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp),
                    shape = RoundedCornerShape(28.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 8.dp,
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { selected = emptySet() }) { Text("Cancelar") }
                        OutlinedButton(onClick = { selected = filtered.map { it.handle }.toSet() }) { Text("Todo (cargadas)") }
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

    preview?.let { obj ->
        PreviewDialog(
            obj = obj,
            onDismiss = { preview = null },
            onDownload = {
                DownloadQueue.enqueue(ctx, listOf(obj))
                Toast.makeText(ctx, "1 en cola", Toast.LENGTH_SHORT).show()
                preview = null
            },
        )
    }
}

@Composable
private fun PreviewDialog(obj: CameraObject, onDismiss: () -> Unit, onDownload: () -> Unit) {
    val camera = App.container.camera
    val bmp by produceState<Bitmap?>(null, obj.dedupKey) { value = camera.thumbnail(obj) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val b = bmp
                    if (b != null) {
                        Image(b.asImageBitmap(), obj.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    } else {
                        CircularProgressIndicator()
                    }
                }
                Text(obj.fileName, style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(
                    listOf(formatBytes(obj.sizeBytes), formatPtpDate(obj.captureDate)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.7f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onDismiss, Modifier.weight(1f)) { Text("Cerrar") }
                    Button(onClick = onDownload, Modifier.weight(1f)) { Text("Descargar") }
                }
            }
        }
    }
}

@Composable
private fun GalleryCell(
    obj: CameraObject,
    shimmer: State<Float>,
    isDownloaded: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val camera = App.container.camera
    val bmp by produceState<Bitmap?>(null, obj.dedupKey) { value = camera.thumbnail(obj) }
    val scale by animateFloatAsState(if (isSelected) 0.88f else 1f, tween(150), label = "cellScale")
    val base = MaterialTheme.colorScheme.surfaceVariant
    val b = bmp
    Box(
        Modifier.aspectRatio(1f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(16.dp))
            .background(if (b == null) base.copy(alpha = shimmer.value + 0.3f) else base)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        if (b != null) {
            Image(b.asImageBitmap(), obj.fileName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Surface(
            Modifier.align(Alignment.TopStart).padding(6.dp),
            shape = CircleShape,
            color = Color.Black.copy(alpha = 0.6f),
        ) {
            Text(
                when (obj.kind) {
                    MediaKind.JPEG -> "JPG"
                    MediaKind.RAW -> "RAW"
                    MediaKind.VIDEO -> "VIDEO"
                    else -> "?"
                },
                Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        if (isDownloaded) {
            Icon(
                Icons.Default.CheckCircle, "Descargada",
                Modifier.align(Alignment.BottomEnd).padding(6.dp).size(20.dp),
                tint = SuccessGreen,
            )
        }
        if (isSelected) {
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
            Box(
                Modifier.align(Alignment.Center).size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Default.Check, null, Modifier.size(24.dp), tint = MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}
