package com.mannuluss.nikoncameasy.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mannuluss.nikoncameasy.App
import com.mannuluss.nikoncameasy.camera.ConnState
import com.mannuluss.nikoncameasy.ptp.CameraObject
import com.mannuluss.nikoncameasy.ptp.MediaKind
import com.mannuluss.nikoncameasy.service.DownloadQueue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Handle of the grid item under [pos] (grid-local px), or null if none / header / footer. */
private fun gridHandleAt(state: LazyGridState, pos: Offset): Int? {
    val x = pos.x.toInt()
    val y = pos.y.toInt()
    return state.layoutInfo.visibleItemsInfo.firstOrNull {
        it.key is Int && x >= it.offset.x && x < it.offset.x + it.size.width &&
            y >= it.offset.y && y < it.offset.y + it.size.height
    }?.key as? Int
}

enum class GalleryFilter(val label: String) {
    ALL("Todas"), JPG("JPG"), RAW("RAW"), VIDEO("Video"), NEW("No descargadas")
}

class GalleryUiState {
    var filter by mutableStateOf(GalleryFilter.ALL)
    var minRating by mutableIntStateOf(0)
    var selectMode by mutableStateOf(false)
    var selected by mutableStateOf(setOf<Int>())

    /** True in explicit select mode or while something is selected (the nav bar is hidden then). */
    val selecting: Boolean get() = selectMode || selected.isNotEmpty()

    fun exitSelection() {
        selectMode = false
        selected = emptySet()
    }
}

/** Filtered list shared by the gallery grid and the full-screen preview. */
@Composable
fun rememberFilteredObjects(gs: GalleryUiState): List<CameraObject> {
    val c = App.container
    val objects by c.camera.objects.collectAsStateWithLifecycle()
    val downloaded by c.downloadIndex.downloaded.collectAsStateWithLifecycle()
    val ratings by c.camera.ratings.collectAsStateWithLifecycle()
    val filter = gs.filter
    val min = gs.minRating
    return remember(objects, filter, downloaded, min, ratings) {
        objects.filter {
            val typeOk = when (filter) {
                GalleryFilter.ALL -> true
                GalleryFilter.JPG -> it.kind == MediaKind.JPEG
                GalleryFilter.RAW -> it.kind == MediaKind.RAW
                GalleryFilter.VIDEO -> it.kind == MediaKind.VIDEO
                GalleryFilter.NEW -> it.dedupKey !in downloaded
            }
            typeOk && (min == 0 || (ratings[it.dedupKey] ?: 0) >= min)
        }
    }
}

// ---- Date grouping and cells shared with the Descargas screen ----

internal val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

internal sealed interface GridRow<out T> {
    data class Header(val key: String, val label: String, val count: Int) : GridRow<Nothing>
    data class Item<T>(val value: T) : GridRow<T>
}

/** "20261220" -> "Hoy" / "Ayer" / "18 dic 2026"; anything else -> "Sin fecha". */
internal fun dayLabel(day: String, today: LocalDate): String {
    if (day.length != 8) return "Sin fecha"
    return try {
        val d = LocalDate.of(day.substring(0, 4).toInt(), day.substring(4, 6).toInt(), day.substring(6, 8).toInt())
        when (d) {
            today -> "Hoy"
            today.minusDays(1) -> "Ayer"
            else -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}"
        }
    } catch (_: Exception) {
        "Sin fecha"
    }
}

/** "20261220T153012" -> "20261220"; blank/invalid -> "". */
internal fun ptpDay(s: String): String = if (s.length >= 8 && (0 until 8).all { s[it].isDigit() }) s.substring(0, 8) else ""

internal fun millisDay(ms: Long): String {
    if (ms <= 0) return ""
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault())
    return "%04d%02d%02d".format(d.year, d.monthValue, d.dayOfMonth)
}

/** Keeps the list order and inserts a header each time the day changes (single pass). */
internal fun <T> groupByDay(list: List<T>, dayOf: (T) -> String): List<GridRow<T>> {
    val rows = ArrayList<GridRow<T>>(list.size + 16)
    val seen = HashMap<String, Int>()
    val today = LocalDate.now()
    var cur: String? = null
    var headerAt = -1
    var n = 0
    fun closeGroup() {
        if (headerAt >= 0) rows[headerAt] = (rows[headerAt] as GridRow.Header).copy(count = n)
    }
    for (item in list) {
        val day = dayOf(item)
        if (day != cur) {
            closeGroup()
            cur = day
            val occurrence = (seen[day] ?: 0) + 1
            seen[day] = occurrence
            headerAt = rows.size
            rows.add(GridRow.Header("h$day#$occurrence", dayLabel(day, today), 0))
            n = 0
        }
        rows.add(GridRow.Item(item))
        n++
    }
    closeGroup()
    return rows
}

@Composable
internal fun DayHeader(label: String, count: Int) {
    Row(
        Modifier.fillMaxWidth().padding(start = 6.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom,
    ) {
        Text(label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(formatCount(count), color = Pal.Muted, fontSize = 14.sp)
    }
}

/** Adds date headers (full line, String keys) and cells to a grid. */
internal fun <T> LazyGridScope.groupedItems(rows: List<GridRow<T>>, key: (T) -> Any, cell: @Composable (T) -> Unit) {
    items(
        rows,
        key = { r ->
            when (r) {
                is GridRow.Header -> r.key
                is GridRow.Item -> key(r.value)
            }
        },
        span = { r -> GridItemSpan(if (r is GridRow.Header) maxLineSpan else 1) },
        contentType = { r -> r is GridRow.Header },
    ) { r ->
        when (r) {
            is GridRow.Header -> DayHeader(r.label, r.count)
            is GridRow.Item -> cell(r.value)
        }
    }
}

@Composable
internal fun rememberShimmer(): State<Float> =
    rememberInfiniteTransition(label = "shimmer")
        .animateFloat(0.25f, 0.6f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "shimmerAlpha")

@Composable
private fun Badge(modifier: Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.height(22.dp).clip(RoundedCornerShape(11.dp)).background(Pal.Ink).padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Square thumbnail cell: 14dp corners, RAW/VIDEO tag, star badge, downloaded mark, selection border. */
@Composable
internal fun MediaCell(
    bitmap: Bitmap?,
    shimmer: State<Float>,
    tag: String?,
    rating: Int,
    downloaded: Boolean,
    selected: Boolean,
    desc: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.aspectRatio(1f).clip(shape)
            .drawBehind { drawRect(Pal.Card.copy(alpha = if (bitmap == null) shimmer.value + 0.3f else 1f)) }
            .then(modifier),
    ) {
        if (bitmap != null) Image(bitmap.asImageBitmap(), desc, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (tag != null) {
            Badge(Modifier.align(Alignment.TopEnd).padding(7.dp)) {
                Text(tag, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (rating >= 1) {
            Badge(Modifier.align(Alignment.BottomStart).padding(7.dp)) {
                Icon(Icons.Default.Star, null, Modifier.size(12.dp), tint = Pal.Sun)
                Text("$rating", Modifier.padding(start = 3.dp), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (downloaded) {
            Box(
                Modifier.align(Alignment.BottomEnd).padding(7.dp).size(22.dp).clip(CircleShape).background(Pal.Ink),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Check, "Descargada", Modifier.size(14.dp), tint = SuccessGreen) }
        }
        if (selected) {
            Box(Modifier.fillMaxSize().border(4.dp, Pal.Sun, shape))
            Box(
                Modifier.align(Alignment.TopStart).padding(9.dp).size(28.dp).clip(CircleShape).background(Pal.Sun),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Default.Check, null, Modifier.size(18.dp), tint = Pal.Ink) }
        }
    }
}

// ---- Screen ----

@Composable
fun GalleryScreen(gs: GalleryUiState, filtered: List<CameraObject>, onConnect: () -> Unit, onOpenPreview: (Int) -> Unit) {
    val c = App.container
    val ctx = LocalContext.current
    val state by c.camera.state.collectAsStateWithLifecycle()
    val objects by c.camera.objects.collectAsStateWithLifecycle()
    val total by c.camera.totalCount.collectAsStateWithLifecycle()
    val hasMore by c.camera.hasMore.collectAsStateWithLifecycle()
    val loading by c.camera.loadingObjects.collectAsStateWithLifecycle()
    val downloaded by c.downloadIndex.downloaded.collectAsStateWithLifecycle()
    val ratings by c.camera.ratings.collectAsStateWithLifecycle()
    val scan by c.camera.ratingScan.collectAsStateWithLifecycle()
    val filter = gs.filter
    val minRating = gs.minRating
    val gridState = rememberLazyGridState()
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    val shimmer = rememberShimmer()

    BackHandler(enabled = gs.selecting) { gs.exitSelection() }

    LaunchedEffect(minRating) {
        if (minRating > 0) c.camera.startRatingScan() else c.camera.stopRatingScan()
    }
    // Leaving the tab must never leave the app in selection mode (nav bar hidden).
    DisposableEffect(Unit) {
        onDispose {
            c.camera.stopRatingScan()
            gs.exitSelection()
        }
    }

    val filteredState = rememberUpdatedState(filtered)
    val rows = remember(filtered) { groupByDay(filtered) { ptpDay(it.captureDate) } }

    // Infinite scroll: near the end (or too few items to scroll) -> load the next page.
    val nearEnd by remember {
        derivedStateOf {
            val info = gridState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            last >= info.totalItemsCount - 12
        }
    }
    LaunchedEffect(nearEnd, objects.size, filtered.size, hasMore, loading) {
        if (nearEnd && hasMore && !loading && minRating == 0) c.camera.loadMore()
    }

    val noConnection = state !is ConnState.Connected && objects.isEmpty()
    val bottomPad = DockClearance + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // Header: title, subtitle, refresh + Elegir/Cancelar
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (gs.selecting) if (gs.selected.size == 1) "1 elegida" else "${formatCount(gs.selected.size)} elegidas" else "Fotos",
                        color = Color.White, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.8).sp,
                    )
                    Text(
                        when {
                            gs.selecting -> "Arrastra para elegir varias"
                            total > 0 -> "${formatCount(total)} en la cámara"
                            objects.isNotEmpty() -> "${formatCount(objects.size)} en la cámara"
                            else -> "Sin conexión"
                        },
                        color = Pal.Muted, fontSize = 15.sp,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!gs.selecting && state is ConnState.Connected) {
                        CircleButton(Icons.Default.Refresh, "Actualizar", { c.camera.refreshObjects() }, size = 44.dp)
                    }
                    if (!noConnection || gs.selecting) {
                        Box(
                            Modifier.height(44.dp).clip(CircleShape).background(Pal.Card)
                                .clickable { if (gs.selecting) gs.exitSelection() else gs.selectMode = true }
                                .padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(if (gs.selecting) "Cancelar" else "Elegir", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            if (noConnection) {
                Column(
                    Modifier.fillMaxSize().padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("No hay conexión con la cámara", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    SunButton("Ir a conectar", onConnect, Modifier.padding(top = 20.dp), height = 56.dp)
                }
            } else {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GalleryFilter.entries.forEach { f ->
                        PillChip(f.label, filter == f, { gs.filter = f })
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        PillChip(
                            text = when (minRating) { 0 -> "Valoración"; 5 -> "5"; else -> "$minRating o más" },
                            selected = minRating > 0,
                            onClick = { menu = true },
                            leading = { Icon(Icons.Default.Star, null, Modifier.size(15.dp), tint = if (minRating > 0) Pal.Ink else Pal.Sun) },
                        )
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            listOf("Cualquiera", "1 o más", "2 o más", "3 o más", "4 o más", "5").forEachIndexed { n, t ->
                                DropdownMenuItem(text = { Text(t) }, onClick = { gs.minRating = n; menu = false })
                            }
                        }
                    }
                }
                if (minRating > 0) {
                    scan?.let { sp ->
                        Column(Modifier.padding(start = 20.dp, end = 12.dp, bottom = 8.dp)) {
                            if (sp.total > 0) {
                                LinearProgressIndicator(
                                    progress = { (sp.done.toFloat() / sp.total).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(), color = Pal.Sun, trackColor = Pal.Card,
                                )
                            } else {
                                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Pal.Sun, trackColor = Pal.Card)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Revisando valoraciones ${formatCount(sp.done)} / ${formatCount(sp.total)}",
                                    Modifier.weight(1f), color = Pal.Muted, fontSize = 13.sp,
                                )
                                Box(
                                    Modifier.height(40.dp).clip(CircleShape).clickable { c.camera.stopRatingScan() }.padding(horizontal = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) { Text("Detener", color = Pal.Sun, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                    if (filtered.isEmpty()) {
                        Text(
                            if (scan != null) "Buscando fotos con $minRating estrellas o más…" else "No hay fotos con $minRating estrellas o más",
                            Modifier.fillMaxWidth().padding(24.dp), color = Pal.Muted, fontSize = 15.sp,
                        )
                    }
                }
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(110.dp),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = bottomPad),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    userScrollEnabled = !dragging,
                    modifier = Modifier.fillMaxSize()
                        // Taps (outer) — long-press/drag below is the inner modifier and sees events first.
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = { pos ->
                                val h = gridHandleAt(gridState, pos) ?: return@detectTapGestures
                                if (gs.selecting) {
                                    gs.selected = if (h in gs.selected) gs.selected - h else gs.selected + h
                                } else {
                                    val i = filteredState.value.indexOfFirst { it.handle == h }
                                    if (i >= 0) onOpenPreview(i)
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
                                gs.selected = base + list.subList(lo, hi + 1).map { it.handle }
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
                                        base = gs.selected
                                        gs.selected = base + h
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
                    groupedItems(rows, key = { it.handle }) { obj ->
                        GalleryCell(obj, shimmer, obj.dedupKey in downloaded, obj.handle in gs.selected, ratings[obj.dedupKey] ?: 0)
                    }
                    if (hasMore || loading) {
                        item(key = "footer", span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp, color = Pal.Sun)
                            }
                        }
                    }
                }
            }
        }

        if (gs.selecting) {
            val n = gs.selected.size
            DockSurface(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            ) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier.width(96.dp).fillMaxHeight().clip(CircleShape)
                            .clickable { gs.selected = filtered.map { it.handle }.toSet() },
                        contentAlignment = Alignment.Center,
                    ) { Text("Todas", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                    Row(
                        Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                            .background(if (n > 0) Pal.Sun else Pal.Sheet)
                            .clickable(enabled = n > 0) {
                                val list = filtered.filter { it.handle in gs.selected }
                                DownloadQueue.enqueue(ctx, list)
                                Toast.makeText(ctx, "${list.size} en cola", Toast.LENGTH_SHORT).show()
                                gs.exitSelection()
                            },
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val fg = if (n > 0) Pal.Ink else Pal.Muted
                        Icon(Icons.Outlined.FileDownload, null, Modifier.size(21.dp), tint = fg)
                        Text("Descargar $n", color = fg, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryCell(obj: CameraObject, shimmer: State<Float>, isDownloaded: Boolean, isSelected: Boolean, rating: Int) {
    val camera = App.container.camera
    val bmp by produceState<Bitmap?>(null, obj.dedupKey) { value = camera.thumbnail(obj) }
    val tag = when (obj.kind) {
        MediaKind.RAW -> "RAW"
        MediaKind.VIDEO -> "VIDEO"
        else -> null
    }
    MediaCell(bmp, shimmer, tag, rating, isDownloaded, isSelected, obj.fileName)
}
