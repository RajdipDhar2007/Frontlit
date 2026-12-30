package com.rajdipdhar.frontlit.ui

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.rajdipdhar.frontlit.R
import com.rajdipdhar.frontlit.camera.CameraStatus
import com.rajdipdhar.frontlit.camera.CaptureMode
import com.rajdipdhar.frontlit.capture.RunState
import com.rajdipdhar.frontlit.data.FlashMode
import com.rajdipdhar.frontlit.data.Settings
import com.rajdipdhar.frontlit.data.Shape
import com.rajdipdhar.frontlit.face.FaceFilter
import com.rajdipdhar.frontlit.face.FaceFilters
import com.rajdipdhar.frontlit.film.FilmLook
import com.rajdipdhar.frontlit.film.FilmLooks
import com.rajdipdhar.frontlit.gl.PreviewPipeline
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun CameraControls(
    model: CameraViewModel, settings: Settings, mode: CaptureMode, status: CameraStatus, run: RunState,
    recordingSince: Long?, turn: Float, lit: Boolean, layout: ScreenLayout, insetTop: Dp,
    looksOpen: Boolean, onLooksOpen: (Boolean) -> Unit,
    exposure: Int, onExposure: (Int) -> Unit, metered: Metered?, onMetered: (Metered?) -> Unit,
    onOpenPlan: () -> Unit, onOpenSettings: () -> Unit, onOpenGallery: () -> Unit,
) {
    val busy = run != RunState.Idle || recordingSince != null
    // On a lit screen the light must not be broken up by controls; only the ones in use stay.
    val quiet = busy || lit
    val density = LocalDensity.current
    var tray by rememberSaveable { mutableStateOf(Tray.Film) }

    val bar = if (layout.sideBySide) {
        Rect(layout.controls.left, layout.controls.top, layout.controls.right, layout.controls.top + with(density) { 72.dp.toPx() })
    } else {
        with(density) { Rect(0f, insetTop.toPx(), layout.controls.right, insetTop.toPx() + 60.dp.toPx()) }
    }
    PlacedBox(bar) {
        AnimatedVisibility(!busy && (!lit || mode == CaptureMode.SlowMotion), enter = fadeIn(), exit = fadeOut()) {
            TopBar(settings, mode, turn, lit, model::change, onOpenSettings)
        }
        if (busy) RunStatus(run, recordingSince, lit, Modifier.align(Alignment.Center))
    }

    PlacedBox(layout.controls) {
        Column(
            Modifier.fillMaxSize().padding(bottom = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (layout.sideBySide) Arrangement.spacedBy(20.dp, Alignment.CenterVertically) else Arrangement.Bottom,
        ) {
            // Upper row: whatever the shutter is about to do, or the looks.
            Box(Modifier.fillMaxWidth().height(76.dp), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    if (busy) Upper.Nothing else if (looksOpen) Upper.Looks else if (mode.takesPhotos && !lit) Upper.Plan else if (mode.takesPhotos) Upper.Nothing else Upper.Speed,
                    transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(120)) }, label = "upper", contentAlignment = Alignment.Center,
                ) { upper ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when (upper) {
                            Upper.Nothing -> Unit
                            Upper.Plan -> PlanButton(settings, onOpenPlan)
                            Upper.Speed -> Choices(
                                status.slowMotion?.speeds ?: listOf(2, 4), settings.slowdown.coerceAtMost(status.slowMotion?.speeds?.last() ?: 4),
                                { v -> model.change { it.copy(slowdown = v) } },
                                describe = { pluralStringResource(R.plurals.speed_description, it, it) },
                            ) { stringResource(R.string.speed, it) }
                            Upper.Looks -> if (tray == Tray.Faces) FaceTray(settings.filterId, model::chooseFilter) else {
                                val swatches by model.pipeline.swatches.collectAsStateWithLifecycle()
                                LookTray(settings.lookId, swatches, model::chooseLook)
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().widthIn(max = 460.dp).padding(horizontal = 28.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(Modifier.size(60.dp)) {
                    androidx.compose.animation.AnimatedVisibility(!quiet || (lit && !busy), enter = fadeIn(), exit = fadeOut()) {
                        LatestShot(model, turn, onOpenGallery)
                    }
                }
                ShutterButton(
                    shutterFace(settings, mode, run, recordingSince),
                    stringResource(
                        when {
                            busy -> R.string.shutter_stop
                            mode == CaptureMode.SlowMotion -> R.string.shutter_record
                            settings.plan.isSeries -> R.string.shutter_series
                            else -> R.string.shutter_photo
                        },
                    ),
                    model::pressShutter, onLight = lit,
                )
                Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
                    androidx.compose.animation.AnimatedVisibility(!quiet || (lit && !busy), enter = fadeIn(), exit = fadeOut()) {
                        RoundButton(
                            if (looksOpen) Icons.Close else Icons.Looks,
                            stringResource(if (looksOpen) R.string.looks_close else R.string.looks),
                            { onLooksOpen(!looksOpen) }, size = 56.dp, active = !looksOpen && (settings.lookId != FilmLooks.ORIGINAL_ID || settings.filterId != null), turn = turn,
                        )
                    }
                }
            }
            Box(Modifier.height(52.dp), contentAlignment = Alignment.Center) {
                androidx.compose.animation.AnimatedVisibility(!busy, enter = fadeIn(), exit = fadeOut()) {
                    if (looksOpen) {
                        Choices(Tray.entries, tray, { tray = it }) { stringResource(if (it == Tray.Film) R.string.tray_film else R.string.tray_faces) }
                    } else {
                        Choices(CaptureMode.entries, mode, model::setMode) {
                            stringResource(
                                when (it) {
                                    CaptureMode.Photo -> R.string.mode_photo
                                    CaptureMode.Portrait -> R.string.mode_portrait
                                    CaptureMode.SlowMotion -> R.string.mode_slow
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // One slider at the foot of the picture: look strength, background blur, or exposure after a tap.
    val foot = with(density) {
        val limit = if (layout.sideBySide) layout.viewfinder.bottom else minOf(layout.viewfinder.bottom, layout.controls.top)
        Rect(layout.viewfinder.left, limit - 60.dp.toPx(), layout.viewfinder.right, limit - 8.dp.toPx())
    }
    var exposing by remember { mutableStateOf(false) }
    LaunchedEffect(metered, exposure) {
        exposing = metered != null
        delay(3500)
        exposing = false
        onMetered(null)
    }
    PlacedBox(foot) {
        val range = status.exposureRange
        val strength = looksOpen && tray == Tray.Film && settings.lookId != FilmLooks.ORIGINAL_ID
        val center = Modifier.align(Alignment.Center)
        AnimatedVisibility(!quiet && strength, center, enter = fadeIn(), exit = fadeOut()) {
            FootSlider(
                settings.lookAmount, { v -> model.change { it.copy(lookAmount = v) } }, 0f..1f, stringResource(R.string.strength),
                stringResource(R.string.percent, (settings.lookAmount * 100).roundToInt()),
            ) { Icon(Icons.Looks, null, Modifier.size(20.dp), tint = Palette.Paper) }
        }
        val holdStill by model.holdStill.collectAsStateWithLifecycle()
        AnimatedVisibility(holdStill, center, enter = fadeIn(), exit = fadeOut()) {
            Text(
                stringResource(R.string.hold_still), Modifier.clip(CircleShape).background(Color(0xA61C1C1F)).padding(horizontal = 18.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge, color = Palette.Paper,
            )
        }
        val searching by model.pipeline.searching.collectAsStateWithLifecycle()
        val adjusting = exposing && range.first < range.last
        val portrait = mode == CaptureMode.Portrait
        val missing = searching && (settings.filterId != null || portrait)
        AnimatedVisibility(!quiet && !strength && !adjusting && !missing && portrait, center, enter = fadeIn(), exit = fadeOut()) {
            FootSlider(
                settings.blur, { v -> model.change { it.copy(blur = v) } }, 0f..1f, stringResource(R.string.blur),
                stringResource(R.string.percent, (settings.blur * 100).roundToInt()),
            ) { Icon(Icons.Portrait, null, Modifier.size(20.dp), tint = Palette.Paper) }
        }
        AnimatedVisibility(!quiet && !strength && !adjusting && missing, center, enter = fadeIn(), exit = fadeOut()) {
            Text(
                stringResource(R.string.face_missing), Modifier.clip(CircleShape).background(Color(0xA61C1C1F)).padding(horizontal = 18.dp, vertical = 10.dp),
                style = MaterialTheme.typography.labelLarge, color = Palette.Paper,
            )
        }
        AnimatedVisibility(!quiet && !strength && adjusting, center, enter = fadeIn(), exit = fadeOut()) {
            val stops = exposure * status.exposureStep
            FootSlider(
                exposure.toFloat(), { onExposure(it.roundToInt()) }, range.first.toFloat()..range.last.toFloat(), stringResource(R.string.exposure),
                String.format(LocalConfiguration.current.locales[0], "%+.1f", stops).let { if (exposure == 0) "0" else it },
            ) { Icon(Icons.Sun, null, Modifier.size(20.dp), tint = Palette.Paper) }
        }
    }
}

private enum class Upper { Nothing, Plan, Speed, Looks }

private enum class Tray { Film, Faces }

private fun shutterFace(settings: Settings, mode: CaptureMode, run: RunState, recordingSince: Long?): ShutterFace = when {
    recordingSince != null -> ShutterFace.Recording(recordingSince, CameraViewModel.MAX_CLIP_MS)
    mode == CaptureMode.SlowMotion -> ShutterFace.Record
    run is RunState.Waiting -> ShutterFace.Series(run.next - 1, run.total, run.startedAt, run.firesAt)
    run is RunState.Shooting -> ShutterFace.Series(run.next, run.total, Long.MAX_VALUE - 1, Long.MAX_VALUE)
    else -> ShutterFace.Photo(settings.plan.count)
}

@Composable
private fun TopBar(
    settings: Settings, mode: CaptureMode, turn: Float, lit: Boolean, change: ((Settings) -> Settings) -> Unit, onOpenSettings: () -> Unit,
) {
    Row(
        Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        val flash = settings.flash
        RoundButton(
            when (flash) {
                FlashMode.Off -> Icons.FlashOff
                FlashMode.Auto -> Icons.FlashAuto
                FlashMode.On -> Icons.FlashOn
            },
            stringResource(
                when (flash) {
                    FlashMode.Off -> R.string.flash_off
                    FlashMode.Auto -> R.string.flash_auto
                    FlashMode.On -> R.string.flash_on
                },
            ),
            { change { it.copy(flash = FlashMode.entries[(it.flash.ordinal + 1) % FlashMode.entries.size]) } },
            active = flash != FlashMode.Off, turn = turn,
        )
        if (mode.takesPhotos) {
            val description = stringResource(R.string.shape_description, settings.shape.label)
            Box(
                Modifier.heightIn(min = 48.dp).widthIn(min = 68.dp).clip(CircleShape).background(Color(0x8C1C1C1F))
                    .clickable(role = Role.Button) { change { it.copy(shape = Shape.entries[(it.shape.ordinal + 1) % Shape.entries.size]) } }
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center,
            ) {
                Text(settings.shape.label, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR), color = Palette.Paper)
            }
        }
        RoundButton(Icons.Sliders, stringResource(R.string.settings), onOpenSettings, turn = turn)
    }
}

@Composable
private fun RunStatus(run: RunState, recordingSince: Long?, lit: Boolean, modifier: Modifier) {
    val text = when {
        recordingSince != null -> {
            var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
            LaunchedEffect(recordingSince) {
                while (true) {
                    now = SystemClock.elapsedRealtime()
                    delay(100)
                }
            }
            String.format(LocalConfiguration.current.locales[0], "0:%02d", ((now - recordingSince) / 1000).coerceIn(0, 59))
        }
        run is RunState.Waiting && run.total > 1 -> stringResource(R.string.run_count, run.next, run.total)
        run is RunState.Shooting && run.total > 1 -> stringResource(R.string.run_count, run.next, run.total)
        else -> return
    }
    Text(
        text, modifier.background(if (lit) Color.Transparent else Color(0x8C1C1C1F), CircleShape).padding(horizontal = 18.dp, vertical = 9.dp),
        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = TABULAR), color = if (lit) Palette.Ink else Palette.Paper,
    )
}

@Composable
private fun PlanButton(settings: Settings, onOpen: () -> Unit) {
    val action = stringResource(R.string.plan_edit)
    val timed = settings.plan.isSeries || settings.plan.delaySeconds > 0
    Row(
        Modifier.padding(horizontal = 16.dp).heightIn(min = 48.dp).clip(CircleShape).background(Color(0x8C1C1C1F))
            .clickable(role = Role.Button, onClickLabel = action, onClick = onOpen).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Timer, null, Modifier.size(20.dp), tint = if (timed) Palette.Lamp else Palette.Paper)
        Text(planSentence(settings.plan), style = MaterialTheme.typography.labelLarge, color = Palette.Paper, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Every look, shown on the live picture. */
@Composable
private fun LookTray(selected: String, swatches: Bitmap?, onChoose: (FilmLook) -> Unit) {
    val image: ImageBitmap? = remember(swatches) { swatches?.asImageBitmap() }
    val list = rememberLazyListState((FilmLooks.all.indexOfFirst { it.id == selected } - 2).coerceAtLeast(0))
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup(), state = list,
        contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(FilmLooks.all, key = { _, look -> look.id }) { index, look ->
            val on = look.id == selected
            Column(
                Modifier.width(60.dp).clip(RoundedCornerShape(14.dp)).selectable(on, role = Role.RadioButton) { onChoose(look) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Canvas(
                    Modifier.size(56.dp).clip(RoundedCornerShape(14.dp)).background(Palette.Raised)
                        .border(2.5.dp, if (on) Palette.Lamp else Color.Transparent, RoundedCornerShape(14.dp)),
                ) {
                    val w = PreviewPipeline.SWATCH_WIDTH
                    if (image != null) {
                        drawImage(
                            image, IntOffset(index * w, (PreviewPipeline.SWATCH_HEIGHT - w) / 3), IntSize(w, w),
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                        )
                    }
                }
                Text(
                    stringResource(look.label), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    color = if (on) Palette.Lamp else Palette.Paper, textAlign = TextAlign.Center, softWrap = false,
                )
            }
        }
    }
    LaunchedEffect(selected) {
        val index = FilmLooks.all.indexOfFirst { it.id == selected }
        val visible = list.layoutInfo.visibleItemsInfo
        if (visible.isNotEmpty() && (index <= visible.first().index || index >= visible.last().index)) {
            list.animateScrollToItem((index - 2).coerceAtLeast(0))
        }
    }
}

/** Every face filter, with a picture of what it does. The first tile takes the filter off. */
@Composable
private fun FaceTray(selected: String?, onChoose: (FaceFilter?) -> Unit) {
    val choices = remember { listOf(null) + FaceFilters.all }
    val list = rememberLazyListState((choices.indexOfFirst { it?.id == selected } - 2).coerceAtLeast(0))
    LazyRow(
        Modifier.fillMaxWidth().selectableGroup(), state = list,
        contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(choices, key = { it?.id ?: "none" }) { filter ->
            val on = filter?.id == selected
            Column(
                Modifier.width(60.dp).clip(RoundedCornerShape(14.dp)).selectable(on, role = Role.RadioButton) { onChoose(filter) },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(Palette.Raised)
                        .border(2.5.dp, if (on) Palette.Lamp else Color.Transparent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (filter == null) {
                        Icon(Icons.None, null, Modifier.size(26.dp), tint = Palette.Paper)
                    } else {
                        Image(painterResource(filter.icon), null, Modifier.fillMaxSize().padding(2.5.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    }
                }
                Text(
                    stringResource(filter?.label ?: R.string.face_none), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                    color = if (on) Palette.Lamp else Palette.Paper, textAlign = TextAlign.Center, softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun FootSlider(
    value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, label: String, reading: String, icon: @Composable () -> Unit,
) {
    Row(
        Modifier.padding(horizontal = 16.dp).widthIn(max = 420.dp).height(48.dp).clip(CircleShape).background(Color(0xA61C1C1F)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        icon()
        Slider(
            value, onChange, Modifier.weight(1f).semantics { contentDescription = label; stateDescription = reading }, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Palette.Paper, activeTrackColor = Palette.Lamp, inactiveTrackColor = Color(0x66FFFFFF)),
        )
        Text(
            reading, Modifier.width(46.dp), style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR),
            color = Palette.Paper, textAlign = TextAlign.End, maxLines = 1,
        )
    }
}

@Composable
private fun LatestShot(model: CameraViewModel, turn: Float, onOpen: () -> Unit) {
    val shots by model.shots.collectAsStateWithLifecycle()
    val saving by model.saving.collectAsStateWithLifecycle()
    val clip by model.clipProgress.collectAsStateWithLifecycle()
    val label = stringResource(R.string.open_gallery)
    val making = clip?.let { stringResource(R.string.making_clip, (it * 100).roundToInt()) }
    Box(
        Modifier.size(60.dp).clip(CircleShape).background(Color(0x8C1C1C1F)).clickable(role = Role.Button, onClickLabel = label, onClick = onOpen)
            .semantics { contentDescription = label; if (making != null) stateDescription = making },
        contentAlignment = Alignment.Center,
    ) {
        val latest = shots?.firstOrNull()
        if (latest != null) {
            AsyncImage(latest.uri, null, Modifier.size(52.dp).clip(CircleShape).graphicsLayer { rotationZ = turn }, contentScale = ContentScale.Crop)
        }
        val progress = clip
        if (progress != null) {
            CircularProgressIndicator({ progress }, Modifier.size(60.dp), color = Palette.Lamp, trackColor = Palette.Line, strokeWidth = 3.dp)
        } else if (saving > 0) {
            CircularProgressIndicator(Modifier.size(60.dp), color = Palette.Lamp, trackColor = Color.Transparent, strokeWidth = 3.dp)
        }
    }
}
