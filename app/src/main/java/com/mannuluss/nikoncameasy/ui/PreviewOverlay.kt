@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import android.graphics.Bitmap
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.camera.PhotoMeta
import com.mannuluss.nikoncameasy.ptp.CameraObject
import com.mannuluss.nikoncameasy.ptp.MediaKind
import com.mannuluss.nikoncameasy.service.DownloadQueue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/** Full-screen preview drawn inside the activity (above the nav bar), swipeable between photos. */
@Composable
fun PreviewOverlay(list: List<CameraObject>, startIndex: Int, downloaded: Set<String>, onClose: () -> Unit) {
    val camera = App.container.camera
    val ctx = LocalContext.current
    val listState = rememberUpdatedState(list)
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0))) { listState.value.size }
    var showInfo by remember { mutableStateOf(false) }
    val hasMore by camera.hasMore.collectAsStateWithLifecycle()

    BackHandler { onClose() }

    LaunchedEffect(list.isEmpty()) { if (list.isEmpty()) onClose() }

    LaunchedEffect(pagerState.currentPage, list.size, hasMore) {
        if (hasMore && pagerState.currentPage >= list.size - 5) camera.loadMore()
    }

    val current = list.getOrNull(pagerState.currentPage)

    Column(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, "Cerrar", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text(current?.fileName ?: "", color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                Text(
                    "${pagerState.currentPage + 1} / ${list.size}",
                    color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall,
                )
            }
            IconButton(onClick = { showInfo = true }, enabled = current != null) {
                Icon(Icons.Default.Info, "Información", tint = Color.White)
            }
        }
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            key = { listState.value.getOrNull(it)?.handle ?: it },
        ) { page ->
            val obj = listState.value.getOrNull(page)
            if (obj != null) PreviewPage(obj, isCurrent = pagerState.settledPage == page && pagerState.currentPage == page)
        }
        if (current != null) {
            val isDownloaded = current.dedupKey in downloaded
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    listOf(formatBytes(current.sizeBytes), formatPtpDate(current.captureDate)).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.7f),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onClose, Modifier.weight(1f)) { Text("Cerrar") }
                    Button(
                        onClick = {
                            DownloadQueue.enqueue(ctx, listOf(current))
                            Toast.makeText(ctx, "1 en cola", Toast.LENGTH_SHORT).show()
                        },
                        Modifier.weight(1f), enabled = !isDownloaded,
                    ) { Text(if (isDownloaded) "Descargada ✓" else "Descargar") }
                }
            }
        }
    }

    if (showInfo && current != null) MetadataSheet(current) { showInfo = false }
}

@Composable
private fun PreviewPage(obj: CameraObject, isCurrent: Boolean) {
    val camera = App.container.camera
    val scope = rememberCoroutineScope()
    val isVideo = obj.kind == MediaKind.VIDEO
    val thumb by produceState<Bitmap?>(null, obj.dedupKey) { value = camera.thumbnail(obj) }
    var full by remember(obj.handle) { mutableStateOf<Bitmap?>(null) }
    var loadingPreview by remember(obj.handle) { mutableStateOf(false) }
    var prevProgress by remember(obj.handle) { mutableStateOf(0L to 0L) }

    LaunchedEffect(obj.handle, isCurrent) {
        if (isVideo || !isCurrent || full != null) return@LaunchedEffect
        loadingPreview = true
        try {
            full = camera.preview(obj) { d, t -> prevProgress = d to t }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
        } finally {
            loadingPreview = false
        }
    }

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
    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            vidJob?.cancel()
            videoView?.stopPlayback()
            videoView = null
            videoFile = null
            preparing = false
        }
    }

    var zoom by remember(obj.handle) { mutableFloatStateOf(1f) }
    var offset by remember(obj.handle) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(isCurrent) { if (!isCurrent) { zoom = 1f; offset = Offset.Zero } }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val file = videoFile
        if (isVideo && file != null && isCurrent) {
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
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val ev = awaitPointerEvent()
                                        if (ev.changes.count { it.pressed } >= 2 || zoom > 1f) {
                                            val z = ev.calculateZoom()
                                            val p = ev.calculatePan()
                                            zoom = (zoom * z).coerceIn(1f, 5f)
                                            offset = if (zoom <= 1f) Offset.Zero else offset + p
                                            ev.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } while (ev.changes.any { it.pressed })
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
            if (isVideo && isCurrent && !preparing) {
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
        if (loadingPreview) {
            val (d, t) = prevProgress
            Row(
                Modifier.align(Alignment.BottomCenter).padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 4.dp),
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
            Text(
                it, Modifier.align(Alignment.TopCenter).padding(16.dp),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun MetadataSheet(obj: CameraObject, onDismiss: () -> Unit) {
    val camera = App.container.camera
    var meta by remember(obj.handle) { mutableStateOf<PhotoMeta?>(null) }
    var failed by remember(obj.handle) { mutableStateOf(false) }
    LaunchedEffect(obj.handle) {
        try {
            meta = camera.metadata(obj)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp)
                .then(Modifier.navigationBarsPadding()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(obj.fileName, style = MaterialTheme.typography.titleMedium)
            val m = meta
            if (m == null) {
                if (failed) Text("No se pudo leer la información", color = MaterialTheme.colorScheme.error)
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    val r = m.rating ?: 0
                    if (r < 0) {
                        Text("Marcada para borrar", color = MaterialTheme.colorScheme.error)
                    } else {
                        repeat(5) { i ->
                            Icon(
                                Icons.Default.Star, null, Modifier.size(28.dp),
                                tint = if (i < r) StarYellow else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f),
                            )
                        }
                        if (r == 0) Text("  Sin valoración", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                m.fields.forEach { (k, v) ->
                    Row(Modifier.fillMaxWidth()) {
                        Text(k, Modifier.weight(0.4f), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        Text(v, Modifier.weight(0.6f), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
