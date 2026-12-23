package com.mannuluss.nikoncameasy.ui

import android.graphics.Bitmap
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.App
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

    Column(Modifier.fillMaxSize().background(Pal.Black).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding()) {
        ViewerTopBar(
            name = current?.fileName ?: "",
            subtitle = "${pagerState.currentPage + 1} de ${formatCount(list.size)}",
            infoOn = showInfo,
            onBack = onClose,
            onInfo = { if (current != null) showInfo = !showInfo },
        )
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            key = { listState.value.getOrNull(it)?.handle ?: it },
        ) { page ->
            val obj = listState.value.getOrNull(page)
            if (obj != null) PreviewPage(obj, isCurrent = pagerState.settledPage == page && pagerState.currentPage == page)
        }
        // Only camera thumbnails here, so the camera is not flooded with requests.
        Filmstrip(
            pager = pagerState,
            count = list.size,
            key = { listState.value.getOrNull(it)?.handle ?: it },
            thumb = { i -> listState.value.getOrNull(i)?.let { camera.thumbnail(it) } },
        )
        if (current != null) {
            val isDownloaded = current.dedupKey in downloaded
            SunButton(
                text = if (isDownloaded) "Descargada" else "Descargar, ${formatBytes(current.sizeBytes)}",
                onClick = {
                    DownloadQueue.enqueue(ctx, listOf(current))
                    Toast.makeText(ctx, "1 en cola", Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(top = 8.dp, bottom = 16.dp),
                icon = if (isDownloaded) null else Icons.Outlined.FileDownload,
                enabled = !isDownloaded,
            )
        }
    }

    if (showInfo && current != null) {
        InfoSheet(
            title = current.fileName,
            dateText = formatPtpDate(current.captureDate),
            load = { camera.metadata(current) },
            onDismiss = { showInfo = false },
        )
    }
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

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val file = videoFile
        if (isVideo && file != null && isCurrent) {
            VideoPlayer { v ->
                v.setVideoPath(file.absolutePath)
                videoView = v
            }
        } else {
            val shown = full ?: thumb
            if (shown != null) ZoomableImage(shown, obj.handle, isCurrent, obj.fileName)
            else CircularProgressIndicator(color = Pal.Sun)
            if (isVideo && isCurrent && !preparing) {
                PlayButton {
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
                }
            }
            if (isVideo && preparing) {
                val (d, t) = vidProgress
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(24.dp)
                        .background(Pal.BlackCard, RoundedCornerShape(20.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        if (t > 0) "Preparando video… ${(d * 100 / t).coerceIn(0, 100)}%" else "Preparando video…",
                        color = Color.White,
                    )
                    if (t > 0) {
                        LinearProgressIndicator(
                            progress = { (d.toFloat() / t).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(), color = Pal.Sun, trackColor = Pal.Card,
                        )
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = Pal.Sun, trackColor = Pal.Card)
                    }
                    TextButton(onClick = { vidJob?.cancel() }) { Text("Cancelar", color = Pal.Sun) }
                }
            }
        }
        if (loadingPreview) {
            val (d, t) = prevProgress
            Row(
                Modifier.align(Alignment.BottomCenter).padding(8.dp)
                    .background(Pal.BlackCard, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Pal.Sun)
                Text(
                    if (t > 0) "Cargando vista previa… ${(d * 100 / t).coerceIn(0, 100)}%" else "Cargando vista previa…",
                    style = MaterialTheme.typography.bodySmall, color = Pal.Muted,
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
