@file:OptIn(ExperimentalMaterial3Api::class)

package com.mannuluss.nikoncameasy.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.mannuluss.nikoncameasy.camera.PhotoMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

/** Top bar of both viewers: round back button, centered name + position, info toggle. */
@Composable
internal fun ViewerTopBar(name: String, subtitle: String, infoOn: Boolean, onBack: () -> Unit, onInfo: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleButton(Icons.AutoMirrored.Filled.ArrowBack, "Volver", onBack, bg = Pal.BlackCard)
        Column(Modifier.weight(1f).padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = Pal.Muted, fontSize = 14.sp, maxLines = 1)
        }
        CircleButton(
            Icons.Outlined.Info, "Datos de la foto", onInfo,
            bg = if (infoOn) Pal.Sun else Pal.BlackCard, fg = if (infoOn) Pal.Ink else Color.White,
        )
    }
}

/** Pinch / double-tap zoomable image; resets when its page stops being the current one. */
@Composable
internal fun ZoomableImage(bitmap: Bitmap, key: Any, isCurrent: Boolean, desc: String) {
    var zoom by remember(key) { mutableFloatStateOf(1f) }
    var offset by remember(key) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(isCurrent) { if (!isCurrent) { zoom = 1f; offset = Offset.Zero } }
    Crossfade(targetState = bitmap, animationSpec = tween(300), label = "viewerFade") { b ->
        Image(
            b.asImageBitmap(), desc,
            Modifier.fillMaxSize()
                .pointerInput(key) {
                    detectTapGestures(onDoubleTap = {
                        if (zoom > 1f) { zoom = 1f; offset = Offset.Zero } else zoom = 2.5f
                    })
                }
                .pointerInput(key) {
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
}

/** VideoView with controls; [bind] sets the source and may keep the view to stop it later. */
@Composable
internal fun VideoPlayer(bind: (VideoView) -> Unit) {
    AndroidView(
        factory = { c ->
            VideoView(c).also { v ->
                val mc = MediaController(c)
                mc.setAnchorView(v)
                v.setMediaController(mc)
                bind(v)
                v.setOnPreparedListener { it.start() }
            }
        },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
internal fun PlayButton(onClick: () -> Unit) {
    Box(
        Modifier.size(80.dp).clip(CircleShape).background(Pal.Sun).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(Icons.Default.PlayArrow, "Reproducir", Modifier.size(46.dp), tint = Pal.Ink) }
}

/** Thumbnail strip synced with [pager]; the current one is bigger with a yellow outline. */
@Composable
internal fun Filmstrip(pager: PagerState, count: Int, key: (Int) -> Any, thumb: suspend (Int) -> Bitmap?) {
    val strip = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val edge = (LocalConfiguration.current.screenWidthDp / 2 - 22).coerceAtLeast(0).dp
    LaunchedEffect(pager.currentPage, count) {
        if (count > 0) strip.animateScrollToItem(pager.currentPage.coerceIn(0, count - 1))
    }
    LazyRow(
        state = strip,
        modifier = Modifier.fillMaxWidth().height(68.dp),
        contentPadding = PaddingValues(horizontal = edge),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(count, key = { key(it) }) { i ->
            val on = i == pager.currentPage
            val w by animateDpAsState(if (on) 58.dp else 44.dp, label = "thumbWidth")
            val bmp by produceState<Bitmap?>(null, key(i)) { value = thumb(i) }
            Box(
                Modifier.width(w + if (on) 10.dp else 8.dp).height(68.dp)
                    .then(if (on) Modifier.border(3.dp, Pal.Sun, RoundedCornerShape(15.dp)) else Modifier)
                    .padding(horizontal = if (on) 5.dp else 4.dp, vertical = 5.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Pal.BlackCard)
                    .clickable { scope.launch { pager.animateScrollToPage(i) } },
            ) {
                bmp?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            }
        }
    }
}

private val TileLabels = listOf("Apertura" to "Apertura", "Velocidad" to "Velocidad", "ISO" to "ISO", "Distancia focal" to "Focal")

/** Bottom sheet with stars, date, the four main exposure values and the remaining fields. */
@Composable
internal fun InfoSheet(title: String, dateText: String, load: suspend () -> PhotoMeta, onDismiss: () -> Unit) {
    var meta by remember(title) { mutableStateOf<PhotoMeta?>(null) }
    var failed by remember(title) { mutableStateOf(false) }
    LaunchedEffect(title) {
        try {
            meta = load()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Pal.Sheet,
        contentColor = Color.White,
        shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            val m = meta
            if (m == null) {
                if (failed) Text("No se pudo leer la información", color = MaterialTheme.colorScheme.error)
                else LinearProgressIndicator(Modifier.fillMaxWidth(), color = Pal.Sun, trackColor = Pal.Card)
                return@Column
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                val r = m.rating ?: 0
                if (r < 0) {
                    Text("Marcada para borrar", color = MaterialTheme.colorScheme.error, fontSize = 15.sp)
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        repeat(5) { i ->
                            Icon(Icons.Default.Star, null, Modifier.size(27.dp), tint = if (i < r) Pal.Sun else Pal.CardLine)
                        }
                    }
                }
                Text(dateText, color = Pal.Muted, fontSize = 15.sp)
            }
            val byLabel = m.fields.toMap()
            val tiles = TileLabels.mapNotNull { (k, label) -> byLabel[k]?.let { it.substringBefore(" (") to label } }
            if (tiles.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tiles.forEach { (value, label) ->
                        Column(
                            Modifier.weight(1f).clip(RoundedCornerShape(20.dp)).background(Pal.Bg).padding(horizontal = 2.dp, vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center)
                            Text(label, color = Pal.Muted, fontSize = 13.sp, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                }
            }
            val shown = TileLabels.map { it.first }.toSet() + "Fecha de captura"
            val rest = m.fields.filter { it.first !in shown }
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                rest.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { (k, v) ->
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(k, color = Pal.Muted, fontSize = 14.sp)
                                Text(v, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 1766233812000 -> "20 dic 2026, 15:30" (device time zone). */
internal fun formatMillisDate(ms: Long): String {
    if (ms <= 0) return ""
    val t = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return "%d %s %d, %02d:%02d".format(t.dayOfMonth, MONTHS[t.monthValue - 1], t.year, t.hour, t.minute)
}

/** Opens [uri] in another app; false if none can handle it. */
internal fun openExternal(ctx: Context, uri: Uri, name: String): Boolean {
    val mime = when {
        name.endsWith(".NEF", true) || name.endsWith(".NRW", true) -> "image/x-nikon-nef"
        name.endsWith(".MOV", true) -> "video/quicktime"
        name.endsWith(".MP4", true) -> "video/mp4"
        else -> "image/jpeg"
    }
    val fallback = if (mime.startsWith("video")) "video/*" else "image/*"
    for (m in listOf(mime, fallback).distinct()) {
        try {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, m)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return true
        } catch (_: ActivityNotFoundException) {
        }
    }
    return false
}
