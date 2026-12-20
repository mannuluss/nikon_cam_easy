@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.mannuluss.nikoncameasy.ui

import android.graphics.Bitmap
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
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
import androidx.compose.foundation.gestures.scrollBy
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

/** Handle of the grid item under [pos] (grid-local px), or null if none / footer. */
private fun gridHandleAt(state: androidx.compose.foundation.lazy.grid.LazyGridState, pos: Offset): Int? {
    val x = pos.x.toInt()
    val y = pos.y.toInt()
    return state.layoutInfo.visibleItemsInfo.firstOrNull {
        it.key is Int && x >= it.offset.x && x < it.offset.x + it.size.width &&
            y >= it.offset.y && y < it.offset.y + it.size.height
    }?.key as? Int
}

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
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }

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

    val filteredState = rememberUpdatedState(filtered)
    val selectedState = rememberUpdatedState(selected)
    val downloadedState = rememberUpdatedState(downloaded)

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
                        contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 2.dp, bottom = 100.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        userScrollEnabled = !dragging,
                        modifier = Modifier.fillMaxSize()
                            // Taps (outer) — long-press/drag below is the inner modifier and sees events first.
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = { pos ->
                                    val h = gridHandleAt(gridState, pos) ?: return@detectTapGestures
                                    if (selectedState.value.isNotEmpty()) {
                                        selected = if (h in selectedState.value) selectedState.value - h else selectedState.value + h
                                    } else {
                                        preview = filteredState.value.firstOrNull { it.handle == h }
                                    }
                                })
                            }
                            .pointerInput(Unit) {
                                var anchor = -1
                                var base = emptySet<Int>()
                                var pos = Offset.Zero
                                var scrollJob: Job? = null
                                fun applyRange() {
                                    if (anchor < 0) return
                                    val h = gridHandleAt(gridState, pos) ?: return
                                    val list = filteredState.value
                                    val i = list.indexOfFirst { it.handle == h }
                                    if (i < 0) return
                                    val lo = minOf(anchor, i)
                                    val hi = maxOf(anchor, i)
                                    selected = base + list.subList(lo, hi + 1).map { it.handle }
                                }
                                fun stop() {
                                    scrollJob?.cancel()
                                    scrollJob = null
                                    anchor = -1
                                    dragging = false
                                }
                                detectDragGesturesAfterLongPress(
                                    onDragStart = { off ->
                                        pos = off
                                        val h = gridHandleAt(gridState, off)
                                        if (h != null) {
                                            anchor = filteredState.value.indexOfFirst { it.handle == h }
                                            base = selectedState.value
                                            selected = base + h
                                            dragging = true
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val edge = 80.dp.toPx()
                                            scrollJob = scope.launch {
                                                while (isActive) {
                                                    val hgt = size.height.toFloat()
                                                    val dy = when {
                                                        pos.y < edge -> -(edge - pos.y) / edge * 36f
                                                        pos.y > hgt - edge -> (pos.y - (hgt - edge)) / edge * 36f
                                                        else -> 0f
                                                    }
                                                    if (dy != 0f) {
                                                        gridState.scrollBy(dy)
                                                        applyRange()
                                                    }
                                                    delay(16)
                                                }
                                            }
                                        }
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        pos = change.position
                                        applyRange()
                                    },
                                    onDragEnd = { stop() },
                                    onDragCancel = { stop() },
                                )
                            },
                    ) {
                        items(filtered, key = { it.handle }) { obj ->
                            GalleryCell(
                                obj = obj,
                                shimmer = shimmer,
                                isDownloaded = obj.dedupKey in downloaded,
                                isSelected = obj.handle in selected,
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
            isDownloaded = obj.dedupKey in downloaded,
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
private fun PreviewDialog(obj: CameraObject, isDownloaded: Boolean, onDismiss: () -> Unit, onDownload: () -> Unit) {
    val camera = App.container.camera
    val scope = rememberCoroutineScope()
    val isVideo = obj.kind == MediaKind.VIDEO
    val thumb by produceState<Bitmap?>(null, obj.dedupKey) { value = camera.thumbnail(obj) }
    var full by remember(obj.handle) { mutableStateOf<Bitmap?>(null) }
    var loadingPreview by remember(obj.handle) { mutableStateOf(!isVideo) }
    var prevProgress by remember(obj.handle) { mutableStateOf(0L to 0L) }

    LaunchedEffect(obj.handle) {
        if (isVideo) return@LaunchedEffect
        try {
            full = camera.preview(obj) { d, t -> prevProgress = d to t }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            loadingPreview = false
        }
    }

    // Video playback state
    var videoFile by remember(obj.handle) { mutableStateOf<File?>(null) }
    var preparing by remember(obj.handle) { mutableStateOf(false) }
    var vidProgress by remember(obj.handle) { mutableStateOf(0L to 0L) }
    var vidError by remember(obj.handle) { mutableStateOf<String?>(null) }
    var vidJob by remember(obj.handle) { mutableStateOf<Job?>(null) }
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(Unit) {
        onDispose {
            vidJob?.cancel()
            videoView?.stopPlayback()
        }
    }

    // Zoom state
    var zoom by remember(obj.handle) { mutableFloatStateOf(1f) }
    var offset by remember(obj.handle) { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().systemBarsPadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(Icons.Default.Close, "Cerrar", tint = Color.White) }
                    Text(
                        obj.fileName, Modifier.weight(1f), color = Color.White,
                        style = MaterialTheme.typography.titleMedium, maxLines = 1,
                    )
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val file = videoFile
                    if (isVideo && file != null) {
                        AndroidView(
                            factory = { c ->
                                VideoView(c).also { v ->
                                    val mc = MediaController(c)
                                    mc.setAnchorView(v)
                                    v.setMediaController(mc)
                                    v.setVideoPath(file.absolutePath)
                                    v.setOnPreparedListener { it.start() }
                                    videoView = v
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        val shown = full ?: thumb
                        if (shown != null) {
                            Crossfade(targetState = shown, animationSpec = tween(300), label = "previewFade") { b ->
                                Image(
                                    b.asImageBitmap(), obj.fileName,
                                    Modifier.fillMaxSize()
                                        .pointerInput(obj.handle) {
                                            detectTapGestures(onDoubleTap = {
                                                if (zoom > 1f) { zoom = 1f; offset = Offset.Zero } else zoom = 2.5f
                                            })
                                        }
                                        .pointerInput(obj.handle) {
                                            detectTransformGestures { _, pan, z, _ ->
                                                zoom = (zoom * z).coerceIn(1f, 5f)
                                                offset = if (zoom <= 1f) Offset.Zero else offset + pan
                                            }
                                        }
                                        .graphicsLayer {
                                            scaleX = zoom; scaleY = zoom
                                            translationX = offset.x; translationY = offset.y
                                        },
                                    contentScale = ContentScale.Fit,
                                )
                            }
                        } else {
                            CircularProgressIndicator()
                        }
                        if (isVideo && !preparing) {
                            IconButton(
                                onClick = {
                                    vidError = null
                                    preparing = true
                                    vidProgress = 0L to 0L
                                    vidJob = scope.launch {
                                        try {
                                            videoFile = camera.videoForPlayback(obj) { d, t -> vidProgress = d to t }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (e: Exception) {
                                            vidError = e.message ?: "No se pudo preparar el video"
                                        } finally {
                                            preparing = false
                                        }
                                    }
                                },
                                modifier = Modifier.size(80.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                            ) {
                                Icon(Icons.Default.PlayArrow, "Reproducir", Modifier.size(52.dp), tint = Color.White)
                            }
                        }
                        if (isVideo && preparing) {
                            val (d, t) = vidProgress
                            Column(
                                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(24.dp)
                                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(8.dp)).padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    if (t > 0) "Preparando video… ${(d * 100 / t).coerceIn(0, 100)}%" else "Preparando video…",
                                    color = Color.White,
                                )
                                if (t > 0) LinearProgressIndicator(progress = { (d.toFloat() / t).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                else LinearProgressIndicator(Modifier.fillMaxWidth())
                                TextButton(onClick = { vidJob?.cancel() }) { Text("Cancelar") }
                            }
                        }
                    }
                }
                if (loadingPreview) {
                    val (d, t) = prevProgress
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.White)
                        Text(
                            if (t > 0) "Cargando vista previa… ${(d * 100 / t).coerceIn(0, 100)}%" else "Cargando vista previa…",
                            style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f),
                        )
                    }
                }
                vidError?.let {
                    Text(it, Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        listOf(formatBytes(obj.sizeBytes), formatPtpDate(obj.captureDate)).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onDismiss, Modifier.weight(1f)) { Text("Cerrar") }
                        Button(onClick = onDownload, Modifier.weight(1f), enabled = !isDownloaded) {
                            Text(if (isDownloaded) "Descargada ✓" else "Descargar")
                        }
                    }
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
) {
    val camera = App.container.camera
    val bmp by produceState<Bitmap?>(null, obj.dedupKey) { value = camera.thumbnail(obj) }
    val scale by animateFloatAsState(if (isSelected) 0.88f else 1f, tween(150), label = "cellScale")
    val base = MaterialTheme.colorScheme.surfaceVariant
    val b = bmp
    Box(
        Modifier.aspectRatio(1f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(2.dp))
            .background(if (b == null) base.copy(alpha = shimmer.value + 0.3f) else base)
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
