package com.rajdipdhar.frontlit.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Size
import com.rajdipdhar.frontlit.R
import com.rajdipdhar.frontlit.data.Shot
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import kotlinx.coroutines.delay

@Composable
fun GalleryScreen(model: CameraViewModel, onClose: () -> Unit) {
    val shots by model.shots.collectAsStateWithLifecycle()
    var viewing by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selected by remember { mutableStateOf(emptySet<Uri>()) }
    var deleting by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    val context = LocalContext.current
    val grid = rememberLazyGridState()

    val all = shots.orEmpty()
    // Anything deleted elsewhere drops out of the selection too.
    LaunchedEffect(all) {
        if (shots != null) selected = selected intersect all.mapTo(HashSet()) { it.uri }
    }

    BackHandler { if (selected.isNotEmpty()) selected = emptySet() else onClose() }

    // Takes every touch, so none reaches the camera controls behind it.
    Box(Modifier.fillMaxSize().background(Palette.Black).pointerInput(Unit) { detectTapGestures { } }) {
        AnimatedContent(viewing != null, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "gallery") { open ->
            if (open && all.isNotEmpty()) {
                Viewer(
                    all, start = viewing, onClose = { viewing = null }, onMoved = { viewing = it },
                    onShare = { context.share(listOf(it)) }, onDelete = { deleting = setOf(it.uri) },
                )
            } else {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    GridBar(
                        selected.size, onBack = { if (selected.isNotEmpty()) selected = emptySet() else onClose() },
                        onShare = { context.share(all.filter { it.uri in selected }) }, onDelete = { deleting = selected },
                    )
                    if (shots != null && all.isEmpty()) {
                        Empty()
                    } else {
                        ShotGrid(
                            all, selected, grid,
                            onOpen = { viewing = it.uri },
                            onToggle = { selected = if (it.uri in selected) selected - it.uri else selected + it.uri },
                        )
                    }
                }
            }
        }
    }
    LaunchedEffect(all.isEmpty(), shots) { if (shots != null && all.isEmpty()) viewing = null }

    if (deleting.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { deleting = emptySet() }, containerColor = Palette.Raised,
            title = { Text(pluralStringResource(R.plurals.delete_title, deleting.size, deleting.size), style = MaterialTheme.typography.titleLarge) },
            text = { Text(stringResource(R.string.delete_body), style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton({
                    model.delete(deleting)
                    selected = selected - deleting
                    deleting = emptySet()
                }) { Text(stringResource(R.string.delete), style = MaterialTheme.typography.labelLarge, color = Palette.Record) }
            },
            dismissButton = {
                TextButton({ deleting = emptySet() }) { Text(stringResource(R.string.cancel), style = MaterialTheme.typography.labelLarge, color = Palette.Paper) }
            },
        )
    }
}

private fun Context.share(shots: List<Shot>) {
    if (shots.isEmpty()) return
    val uris = ArrayList(shots.map { it.uri })
    val type = when {
        shots.all { it.isVideo } -> "video/mp4"
        shots.none { it.isVideo } -> "image/jpeg"
        else -> "*/*"
    }
    val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        this.type = type
        if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        // The clip data is what carries read permission to the receiving app and the share preview.
        clipData = ClipData.newUri(contentResolver, null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(intent, null))
}

@Composable
private fun GridBar(count: Int, onBack: () -> Unit, onShare: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RoundButton(if (count > 0) Icons.Close else Icons.Back, stringResource(if (count > 0) R.string.clear_selection else R.string.back), onBack, plain = true)
        Text(
            if (count > 0) pluralStringResource(R.plurals.selected_count, count, count) else stringResource(R.string.gallery),
            Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, color = Palette.Paper,
        )
        if (count > 0) {
            RoundButton(Icons.Share, stringResource(R.string.share), onShare, plain = true)
            RoundButton(Icons.Trash, stringResource(R.string.delete), onDelete, plain = true)
        }
    }
}

@Composable
private fun Empty() {
    Column(
        Modifier.fillMaxSize().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Text(stringResource(R.string.gallery_empty_title), style = MaterialTheme.typography.titleLarge, color = Palette.Paper)
        Text(stringResource(R.string.gallery_empty_body), style = MaterialTheme.typography.bodyLarge, color = Palette.Muted, textAlign = TextAlign.Center)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ShotGrid(
    shots: List<Shot>, selected: Set<Uri>, state: androidx.compose.foundation.lazy.grid.LazyGridState,
    onOpen: (Shot) -> Unit, onToggle: (Shot) -> Unit,
) {
    val zone = ZoneId.systemDefault()
    val days = remember(shots) { shots.groupBy { Instant.ofEpochMilli(it.takenAt).atZone(zone).toLocalDate() } }
    val haptic = LocalHapticFeedback.current
    LazyVerticalGrid(
        GridCells.Adaptive(112.dp), Modifier.fillMaxSize(), state,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        days.forEach { (day, items) ->
            item(key = day.toString(), span = { GridItemSpan(maxLineSpan) }) {
                Text(dayName(day), Modifier.padding(start = 4.dp, top = 16.dp, bottom = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = Palette.Paper)
            }
            items(items, key = { it.uri.toString() }) { shot ->
                val on = shot.uri in selected
                val label = describe(shot)
                Box(
                    Modifier.animateItem().aspectRatio(0.8f).clip(RoundedCornerShape(10.dp)).background(Palette.Raised)
                        .combinedClickable(
                            onLongClick = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                onToggle(shot)
                            },
                            onClick = { if (selected.isEmpty()) onOpen(shot) else onToggle(shot) },
                        )
                        .semantics { contentDescription = label; this.selected = on },
                ) {
                    AsyncImage(shot.uri, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    if (shot.isVideo) {
                        Icon(
                            Icons.Play, null, Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color(0x99000000), CircleShape).padding(5.dp).size(14.dp),
                            tint = Palette.Paper,
                        )
                    }
                    if (on) {
                        Box(Modifier.fillMaxSize().background(Color(0x66000000)))
                        Icon(
                            Icons.Check, null, Modifier.align(Alignment.TopEnd).padding(8.dp).background(Palette.Lamp, CircleShape).padding(4.dp).size(18.dp),
                            tint = Palette.Ink,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun dayName(day: LocalDate): String {
    val today = LocalDate.now()
    return when (day) {
        today -> stringResource(R.string.today)
        today.minusDays(1) -> stringResource(R.string.yesterday)
        else -> day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    }
}

@Composable
private fun describe(shot: Shot): String {
    val context = LocalContext.current
    val time = remember(shot) { DateFormat.getTimeFormat(context).format(Date(shot.takenAt)) }
    return stringResource(if (shot.isVideo) R.string.video_item else R.string.photo_item, time)
}

@Composable
private fun Viewer(
    shots: List<Shot>, start: Uri?, onClose: () -> Unit, onMoved: (Uri) -> Unit, onShare: (Shot) -> Unit, onDelete: (Shot) -> Unit,
) {
    val pager = rememberPagerState(remember { shots.indexOfFirst { it.uri == start }.coerceAtLeast(0) }) { shots.size }
    var zoomed by remember { mutableStateOf(false) }
    val current = shots.getOrNull(pager.currentPage)
    BackHandler(onBack = onClose)
    LaunchedEffect(current?.uri) {
        zoomed = false
        current?.let { onMoved(it.uri) }
    }

    Box(Modifier.fillMaxSize()) {
        HorizontalPager(pager, Modifier.fillMaxSize(), key = { shots.getOrNull(it)?.uri?.toString() ?: it }, userScrollEnabled = !zoomed, pageSpacing = 16.dp) { page ->
            val shot = shots.getOrNull(page) ?: return@HorizontalPager
            if (shot.isVideo) {
                Clip(shot, playing = page == pager.settledPage)
            } else {
                ZoomablePhoto(shot, isCurrent = page == pager.settledPage) { if (page == pager.currentPage) zoomed = it }
            }
        }
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoundButton(Icons.Back, stringResource(R.string.back), onClose)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.position, pager.currentPage + 1, shots.size),
                    Modifier.background(Color(0x8C1C1C1F), CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR), color = Palette.Paper,
                )
            }
            RoundButton(Icons.Share, stringResource(R.string.share), { current?.let(onShare) })
            RoundButton(Icons.Trash, stringResource(R.string.delete), { current?.let(onDelete) })
        }
    }
}

@Composable
private fun ZoomablePhoto(shot: Shot, isCurrent: Boolean, onZoomed: (Boolean) -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(isCurrent) {
        if (!isCurrent) {
            scale = 1f
            pan = Offset.Zero
        }
    }
    // The picture is first loaded to fit the screen, then in full once someone looks closer.
    var close by remember { mutableStateOf(false) }
    if (scale > 1f) close = true
    val context = LocalContext.current
    Box(
        Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { at ->
                    if (scale > 1f) {
                        scale = 1f
                        pan = Offset.Zero
                    } else {
                        scale = 2.5f
                        pan = (Offset(size.width / 2f, size.height / 2f) - at) * 1.5f
                    }
                    onZoomed(scale > 1f)
                })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        // One finger on an unzoomed photo belongs to the pager.
                        if (event.changes.count { it.pressed } > 1 || scale > 1f) {
                            val before = scale
                            scale = (scale * event.calculateZoom()).coerceIn(1f, 6f)
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val centroid = event.calculateCentroid(useCurrent = false)
                            val focus = if (centroid == Offset.Unspecified) Offset.Zero else centroid - center
                            val moved = (pan - focus) * (scale / before) + focus + event.calculatePan()
                            val limitX = size.width * (scale - 1f) / 2
                            val limitY = size.height * (scale - 1f) / 2
                            pan = Offset(moved.x.coerceIn(-limitX, limitX), moved.y.coerceIn(-limitY, limitY))
                            onZoomed(scale > 1f)
                            event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = pan.x
                translationY = pan.y
            },
    ) {
        AsyncImage(shot.uri, describe(shot), Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        if (close && isCurrent) {
            val full = remember(shot.uri) { ImageRequest.Builder(context).data(shot.uri).size(Size.ORIGINAL).build() }
            AsyncImage(full, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit, filterQuality = FilterQuality.Medium)
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun Clip(shot: Shot, playing: Boolean) {
    if (!playing) {
        AsyncImage(shot.uri, describe(shot), Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        return
    }
    val context = LocalContext.current
    val player = remember(shot.uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(shot.uri))
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = true
            prepare()
        }
    }
    var ratio by remember { mutableFloatStateOf(0f) }
    var isPlaying by remember { mutableStateOf(true) }
    var position by remember { mutableFloatStateOf(0f) }
    var length by remember { mutableFloatStateOf(0f) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                if (size.height > 0) ratio = size.width * size.pixelWidthHeightRatio / size.height
            }

            override fun onPlayWhenReadyChanged(ready: Boolean, reason: Int) {
                isPlaying = ready
            }
        }
        player.addListener(listener)
        onDispose { player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { player.pause() }
    LaunchedEffect(player, isPlaying) {
        while (true) {
            length = player.duration.coerceAtLeast(0).toFloat()
            position = player.currentPosition.toFloat()
            if (!isPlaying) break
            delay(50)
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        PlayerSurface(player, if (ratio > 0f) Modifier.aspectRatio(ratio) else Modifier.size(1.dp), SURFACE_TYPE_TEXTURE_VIEW)
        Row(
            Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(16.dp).widthIn(max = 480.dp).clip(CircleShape)
                .background(Color(0xA61C1C1F)).padding(start = 4.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(
                if (isPlaying) Icons.Pause else Icons.Play, stringResource(if (isPlaying) R.string.pause else R.string.play),
                { if (isPlaying) player.pause() else player.play() }, plain = true,
            )
            Slider(
                position.coerceIn(0f, length.coerceAtLeast(1f)),
                { position = it; player.seekTo(it.toLong()) }, valueRange = 0f..length.coerceAtLeast(1f),
                colors = SliderDefaults.colors(thumbColor = Palette.Paper, activeTrackColor = Palette.Lamp, inactiveTrackColor = Color(0x66FFFFFF)),
            )
        }
    }
}
