package com.mannuluss.nikoncameasy.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.service.DlItem
import com.mannuluss.nikoncameasy.service.DlState
import com.mannuluss.nikoncameasy.service.DownloadQueue
import com.mannuluss.nikoncameasy.storage.LocalMedia
import java.util.Locale

/** The phone gallery of downloaded files, with the current batch progress on top. */
@Composable
fun DownloadsScreen(onOpenLocal: (List<LocalMedia>, Int) -> Unit) {
    val lib = App.container.localLibrary
    val ctx = LocalContext.current
    val queue by DownloadQueue.items.collectAsStateWithLifecycle()
    val media by lib.items.collectAsStateWithLifecycle()
    val loaded by lib.loaded.collectAsStateWithLifecycle()
    val shimmer = rememberShimmer()

    val active = queue.any { it.state is DlState.Pending || it.state is DlState.Running }
    val failed = queue.count { it.state is DlState.Failed }
    // On entry and whenever the queue goes idle: reload the list and drop finished items.
    LaunchedEffect(active) {
        if (!active) {
            lib.refresh()
            DownloadQueue.clearSettled()
        }
    }

    val rows = remember(media) { groupByDay(media) { millisDay(it.dateMillis) } }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 12.dp
    val bottom = DockClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyVerticalGrid(
        columns = GridCells.Adaptive(110.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = top, bottom = bottom),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.padding(start = 6.dp, end = 6.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Descargas", color = Color.White, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp)
                Text("${formatCount(media.size)} en este teléfono", color = Pal.Muted, fontSize = 15.sp)
            }
        }
        if (active) {
            item(key = "progress", span = { GridItemSpan(maxLineSpan) }) {
                ProgressCard(queue, Modifier.padding(bottom = 16.dp))
            }
        }
        if (failed > 0) {
            item(key = "failed", span = { GridItemSpan(maxLineSpan) }) {
                FailedCard(failed, onRetry = { DownloadQueue.retryFailed(ctx) }, modifier = Modifier.padding(bottom = 16.dp))
            }
        }
        if (media.isEmpty()) {
            if (loaded && !active) {
                item(key = "empty", span = { GridItemSpan(maxLineSpan) }) { EmptyState() }
            }
        } else {
            groupedItems(rows, key = { it.uri.toString() }) { m ->
                LocalCell(m, shimmer) { onOpenLocal(media, media.indexOf(m)) }
            }
        }
    }
}

@Composable
private fun ProgressCard(queue: List<DlItem>, modifier: Modifier = Modifier) {
    val camera = App.container.camera
    val batch = queue.filter { it.state is DlState.Pending || it.state is DlState.Running || it.state is DlState.Done }
    val total = batch.size.coerceAtLeast(1)
    val doneN = batch.count { it.state is DlState.Done }
    val running = queue.firstOrNull { it.state is DlState.Running }
    val current = running ?: queue.firstOrNull { it.state is DlState.Pending }
    val st = running?.state as? DlState.Running
    val frac = if (st != null && st.total > 0) st.done.toFloat() / st.total else 0f
    val overall by animateFloatAsState(((doneN + frac) / total).coerceIn(0f, 1f), label = "batchProgress")
    val thumb by produceState<Bitmap?>(null, current?.obj?.dedupKey) {
        value = current?.let { camera.thumbnail(it.obj) }
    }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Pal.Sun).padding(12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(68.dp).clip(RoundedCornerShape(18.dp)).background(Pal.SunTrack)) {
            thumb?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Descargando ${minOf(doneN + 1, total)} de $total", color = Pal.Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Pal.SunTrack)) {
                Box(Modifier.fillMaxWidth(overall).fillMaxHeight().background(Pal.Ink))
            }
            Text(
                if (st != null && current != null) {
                    "${current.obj.fileName}, ${String.format(Locale.forLanguageTag("es-CO"), "%.1f", st.mbPerSec)} MB/s"
                } else {
                    current?.obj?.fileName?.let { "$it, en espera" } ?: "En espera"
                },
                color = Pal.Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        CircleButton(Icons.Default.Close, "Cancelar descargas", { DownloadQueue.cancelAll() }, bg = Pal.Ink, size = 44.dp)
    }
}

@Composable
private fun FailedCard(count: Int, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Pal.Card).padding(start = 18.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (count == 1) "1 no se pudo descargar" else "$count no se pudieron descargar",
            Modifier.weight(1f), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
        )
        Box(
            Modifier.height(40.dp).clip(CircleShape).background(Pal.Sun).clickable(onClick = onRetry).padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) { Text("Reintentar", color = Pal.Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
        CircleButton(Icons.Default.Close, "Descartar", { DownloadQueue.dismissFailed() }, bg = Pal.Sheet, size = 40.dp)
    }
}

@Composable
private fun EmptyState() {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Outlined.FileDownload, null, Modifier.size(56.dp), tint = Pal.CardLine)
        Text("Aún no hay fotos descargadas", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("Elige fotos en la pestaña Fotos y aparecerán aquí.", color = Pal.Muted, fontSize = 15.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun LocalCell(m: LocalMedia, shimmer: State<Float>, onClick: () -> Unit) {
    val lib = App.container.localLibrary
    val bmp by produceState<Bitmap?>(null, m.uri) { value = lib.thumbnail(m, 360) }
    val tag = when {
        m.isVideo -> "VIDEO"
        m.name.endsWith(".NEF", true) || m.name.endsWith(".NRW", true) -> "RAW"
        else -> null
    }
    MediaCell(bmp, shimmer, tag, 0, false, false, m.name, Modifier.clickable(onClick = onClick))
}
