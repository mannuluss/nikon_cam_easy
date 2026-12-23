package com.mannuluss.nikoncameasy.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.storage.LocalMedia

/** Viewer for photos already on the phone; works without the camera. */
@Composable
fun LocalPreviewOverlay(list: List<LocalMedia>, startIndex: Int, onClose: () -> Unit) {
    val lib = App.container.localLibrary
    val ctx = LocalContext.current
    val pagerState = rememberPagerState(initialPage = startIndex.coerceIn(0, (list.size - 1).coerceAtLeast(0))) { list.size }
    var showInfo by remember { mutableStateOf(false) }

    BackHandler { onClose() }
    LaunchedEffect(list.isEmpty()) { if (list.isEmpty()) onClose() }

    val current = list.getOrNull(pagerState.currentPage)

    Column(Modifier.fillMaxSize().background(Pal.Black).pointerInput(Unit) { detectTapGestures { } }.statusBarsPadding()) {
        ViewerTopBar(
            name = current?.name ?: "",
            subtitle = "${pagerState.currentPage + 1} de ${formatCount(list.size)}",
            infoOn = showInfo,
            onBack = onClose,
            onInfo = { if (current != null) showInfo = !showInfo },
        )
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            key = { list[it].uri.toString() },
        ) { page ->
            LocalPage(list[page], isCurrent = pagerState.settledPage == page && pagerState.currentPage == page)
        }
        Filmstrip(
            pager = pagerState,
            count = list.size,
            key = { list[it].uri.toString() },
            thumb = { i -> lib.thumbnail(list[i], 160) },
        )
        if (current != null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().padding(top = 8.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SunButton("Compartir", { share(ctx, current) }, Modifier.weight(1f), icon = Icons.Outlined.Share)
                Box(
                    Modifier.height(64.dp).clip(CircleShape).background(Pal.BlackCard)
                        .clickable {
                            if (!openExternal(ctx, current.uri, current.name)) {
                                Toast.makeText(ctx, "No hay app para abrir este archivo", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(horizontal = 22.dp),
                    contentAlignment = Alignment.Center,
                ) { Text("Abrir en…", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1) }
            }
        }
    }

    if (showInfo && current != null) {
        InfoSheet(
            title = current.name,
            dateText = formatMillisDate(current.dateMillis),
            load = { lib.metadata(current) },
            onDismiss = { showInfo = false },
        )
    }
}

private fun share(ctx: Context, m: LocalMedia) {
    val send = Intent(Intent.ACTION_SEND)
        .setType(m.mime)
        .putExtra(Intent.EXTRA_STREAM, m.uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        ctx.startActivity(Intent.createChooser(send, "Compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(ctx, "No hay app para compartir", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun LocalPage(m: LocalMedia, isCurrent: Boolean) {
    val lib = App.container.localLibrary
    val thumb by produceState<Bitmap?>(null, m.uri) { value = lib.thumbnail(m, 512) }
    var full by remember(m.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(m.uri, isCurrent) {
        if (isCurrent && full == null) full = lib.full(m)
    }

    var playing by remember(m.uri) { mutableStateOf(false) }
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    DisposableEffect(Unit) { onDispose { videoView?.stopPlayback() } }
    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            videoView?.stopPlayback()
            videoView = null
            playing = false
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (m.isVideo && playing && isCurrent) {
            VideoPlayer { v ->
                v.setVideoURI(m.uri)
                videoView = v
            }
        } else {
            val shown = full ?: thumb
            if (shown != null) ZoomableImage(shown, m.uri, isCurrent, m.name)
            else CircularProgressIndicator(color = Pal.Sun)
            if (m.isVideo && isCurrent) PlayButton { playing = true }
        }
    }
}
