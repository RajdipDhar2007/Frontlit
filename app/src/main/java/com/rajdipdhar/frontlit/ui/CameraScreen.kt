package com.rajdipdhar.frontlit.ui

import android.os.SystemClock
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateRectAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.AndroidExternalSurface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rajdipdhar.frontlit.R
import com.rajdipdhar.frontlit.camera.CameraProblem
import com.rajdipdhar.frontlit.camera.CaptureMode
import com.rajdipdhar.frontlit.camera.LightPhase
import com.rajdipdhar.frontlit.capture.RunState
import com.rajdipdhar.frontlit.data.Settings
import com.rajdipdhar.frontlit.data.Shape
import com.rajdipdhar.frontlit.film.FilmLooks
import com.rajdipdhar.frontlit.gl.Viewfinder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun CameraScreen(model: CameraViewModel, settings: Settings, onOpenGallery: () -> Unit) {
    val mode by model.mode.collectAsStateWithLifecycle()
    val run by model.run.collectAsStateWithLifecycle()
    val recordingSince by model.recordingSince.collectAsStateWithLifecycle()
    val status by model.engine.status.collectAsStateWithLifecycle()
    val phase by model.light.phase.collectAsStateWithLifecycle()
    val feed by model.pipeline.liveFeed.collectAsStateWithLifecycle()
    val staleFeed by model.staleFeed.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val shutterCount by model.shutterCount.collectAsStateWithLifecycle()
    val held by model.heldRotation.collectAsStateWithLifecycle()

    var looksOpen by rememberSaveable { mutableStateOf(false) }
    var sheet by rememberSaveable { mutableStateOf<Sheet?>(null) }
    var exposure by remember(mode.takesPhotos) { mutableIntStateOf(0) }
    var metered by remember { mutableStateOf<Metered?>(null) }
    val busy = run != RunState.Idle || recordingSince != null

    // The screen can be redrawn sideways on tablets, which ignore a request to stay in portrait.
    val configuration = LocalConfiguration.current
    val view = LocalView.current
    val displayRotation = remember(configuration) { view.display?.rotation ?: Surface.ROTATION_0 }
    LaunchedEffect(displayRotation) { model.openCamera(displayRotation) }
    LaunchedEffect(looksOpen) { model.pipeline.setSwatchesWanted(looksOpen) }
    LaunchedEffect(busy) { if (busy) looksOpen = false }

    BackHandler(busy) { model.pressShutter() }
    BackHandler(looksOpen && !busy) { looksOpen = false }

    val turn by animateFloatAsState(shortestTurn(held, displayRotation), tween(280), label = "turn")

    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.Black)) {
        val density = LocalDensity.current
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val direction = LocalLayoutDirection.current
        val insetTop = insets.calculateTopPadding()
        val insetBottom = insets.calculateBottomPadding()
        val insetRight = insets.calculateRightPadding(direction)
        val wide = maxWidth > maxHeight
        val ratio = if (mode == CaptureMode.SlowMotion) Shape.Tall.ratio else settings.shape.ratio
        val layout = remember(maxWidth, maxHeight, ratio, insetTop, insetBottom, insetRight, density) {
            with(density) {
                ScreenLayout.of(
                    maxWidth.toPx() - insetRight.toPx(), maxHeight.toPx(), ratio,
                    insetTop = insetTop.toPx(), insetBottom = insetBottom.toPx(),
                    topBar = 60.dp.toPx(), controlsSize = (if (wide) 380.dp else CONTROLS_HEIGHT).toPx(), gap = 10.dp.toPx(),
                )
            }
        }
        val frame by animateRectAsState(layout.viewfinder, spring(dampingRatio = 0.9f, stiffness = 420f), label = "frame")
        val corner = with(density) { 26.dp.toPx() }

        LaunchedEffect(corner) {
            snapshotFlow { frame }.collect {
                model.pipeline.setViewfinder(Viewfinder(it.left, it.top, it.width, it.height, corner))
            }
        }
        AndroidExternalSurface(Modifier.fillMaxSize()) {
            onSurface { surface, w, h ->
                model.pipeline.attachWindow(surface, w, h)
                surface.onChanged { newW, newH -> model.pipeline.resizeWindow(newW, newH) }
                surface.onDestroyed { model.pipeline.detachWindow() }
            }
        }

        // Covers the gap while the camera restarts for another mode.
        val covered = feed == staleFeed && status.problem == null
        val cover by animateFloatAsState(if (covered) 1f else 0f, tween(if (covered) 90 else 260), label = "cover")
        val blink = rememberBlink(if (phase == LightPhase.Off) shutterCount else 0)

        PlacedBox(frame) {
            val zoom by rememberUpdatedState(status.zoom)
            val haptic = LocalHapticFeedback.current
            val look by rememberUpdatedState(settings.lookId)
            Viewfinder(
                enabled = status.problem == null && !covered,
                onTap = { x, y ->
                    model.engine.meterAt(x, y)
                    metered = Metered(x, y, SystemClock.elapsedRealtime())
                },
                onHold = model::compare,
                onZoom = { model.engine.setZoom(zoom * it) },
                onSwipe = { step ->
                    if (!busy) {
                        val all = FilmLooks.all
                        val next = (all.indexOfFirst { it.id == look } + step + all.size) % all.size
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        model.chooseLook(all[next])
                    }
                },
            )
            if (settings.grid) Thirds()
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = maxOf(cover, blink) }.background(Palette.Black))
            Reticle(metered)
        }

        // Screen light: a lit frame first, then the whole screen.
        val tone = Color(settings.lightTone.argb)
        val glow by animateFloatAsState(if (phase == LightPhase.Glow) 1f else 0f, tween(if (phase == LightPhase.Glow) 420 else 240), label = "glow")
        val flash by animateFloatAsState(if (phase == LightPhase.Flash) 1f else 0f, tween(if (phase == LightPhase.Flash) 90 else 260), label = "flash")
        if (glow > 0f) Glow(frame, tone, glow)
        val lit = phase != LightPhase.Off

        PlacedBox(frame) {
            Countdown(run, turn)
            LookName(settings, visible = !busy)
            status.problem?.let { Problem(it, onRetry = { model.openCamera(displayRotation, force = true) }) }
        }
        NoticePill(notice, model::noticeShown, Modifier.align(Alignment.TopCenter).padding(top = insetTop + 72.dp))

        CameraControls(
            model, settings, mode, status, run, recordingSince, turn, lit,
            layout = layout, insetTop = insetTop,
            looksOpen = looksOpen, onLooksOpen = { looksOpen = it },
            exposure = exposure, onExposure = { exposure = it; model.engine.setExposure(it) },
            metered = metered, onMetered = { metered = it },
            onOpenPlan = { sheet = Sheet.Plan }, onOpenSettings = { sheet = Sheet.Settings }, onOpenGallery = onOpenGallery,
        )

        if (flash > 0f) Box(Modifier.fillMaxSize().graphicsLayer { alpha = flash }.background(tone))
    }

    when (sheet) {
        Sheet.Plan -> PlanSheet(settings.plan, onChange = { edit -> model.change { it.copy(plan = edit(it.plan)) } }, onDismiss = { sheet = null })
        Sheet.Settings -> SettingsSheet(settings, model::change, onDismiss = { sheet = null })
        null -> Unit
    }
}

private enum class Sheet { Plan, Settings }

/** The last point the user tapped, in 0..1 viewfinder coordinates. */
data class Metered(val x: Float, val y: Float, val at: Long)

val CONTROLS_HEIGHT: Dp = 236.dp

private fun shortestTurn(held: Int, display: Int): Float = when ((held - display + 4) % 4) {
    1 -> 90f
    2 -> 180f
    3 -> -90f
    else -> 0f
}

@Composable
fun PlacedBox(rect: Rect, content: @Composable BoxScope.() -> Unit) {
    val density = LocalDensity.current
    Box(
        Modifier.offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
            .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() }),
        content = content,
    )
}

/** The touch layer: tap to expose, hold to compare, pinch to zoom, swipe to change look. */
@Composable
private fun Viewfinder(
    enabled: Boolean, onTap: (Float, Float) -> Unit, onHold: (Boolean) -> Unit, onZoom: (Float) -> Unit, onSwipe: (Int) -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val zoom by rememberUpdatedState(onZoom)
    val swipe by rememberUpdatedState(onSwipe)
    val label = stringResource(R.string.viewfinder)
    DisposableEffect(Unit) { onDispose { hold(false) } }
    if (!enabled) return
    Box(
        Modifier.fillMaxSize().semantics { contentDescription = label }
            .pointerInput(Unit) {
                val threshold = 56.dp.toPx()
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var across = 0f
                    var down = 0f
                    var swiped = false
                    var pinched = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val touching = event.changes.filter(PointerInputChange::pressed)
                        if (touching.isEmpty()) break
                        if (touching.size > 1) {
                            pinched = true
                            val change = event.calculateZoom()
                            if (change != 1f) zoom(change)
                            event.changes.forEach { it.consume() }
                        } else if (!pinched && !swiped) {
                            across += touching[0].positionChange().x
                            down += touching[0].positionChange().y
                            if (abs(across) > threshold && abs(across) > abs(down) * 1.5f) {
                                swiped = true
                                swipe(if (across < 0) 1 else -1)
                            }
                            if (abs(across) > viewConfiguration.touchSlop) touching[0].consume()
                        }
                    }
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        tryAwaitRelease()
                        hold(false)
                    },
                    onLongPress = { hold(true) },
                    onTap = { tap(it.x / size.width, it.y / size.height) },
                )
            },
    )
}

@Composable
private fun Thirds() = Canvas(Modifier.fillMaxSize()) {
    val line = Color.White.copy(alpha = 0.34f)
    for (i in 1..2) {
        drawLine(line, Offset(size.width * i / 3, 0f), Offset(size.width * i / 3, size.height), 1.dp.toPx())
        drawLine(line, Offset(0f, size.height * i / 3), Offset(size.width, size.height * i / 3), 1.dp.toPx())
    }
}

@Composable
private fun Reticle(metered: Metered?) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(metered) {
        visible = metered != null
        delay(1300)
        visible = false
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, tween(200), label = "reticle")
    val scale by animateFloatAsState(if (visible) 1f else 1.35f, spring(0.7f, 500f), label = "reticle size")
    if (metered != null && alpha > 0f) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                Palette.Lamp.copy(alpha = alpha), 32.dp.toPx() * scale,
                Offset(metered.x * size.width, metered.y * size.height), style = Stroke(1.75.dp.toPx()),
            )
        }
    }
}

/** Fills the screen around an opening in the viewfinder, so the face is lit but still visible. */
@Composable
private fun Glow(frame: Rect, tone: Color, amount: Float) = Canvas(Modifier.fillMaxSize()) {
    val inset = frame.width * 0.11f
    val hole = Rect(frame.left + inset, frame.top + inset, frame.right - inset, frame.bottom - inset * 1.6f)
    val radius = CornerRadius(hole.width * 0.36f)
    val path = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(Rect(Offset.Zero, Size(size.width, size.height)))
        addRoundRect(RoundRect(hole, radius))
    }
    drawPath(path, tone, alpha = amount)
}

@Composable
private fun BoxScope.Countdown(run: RunState, turn: Float) {
    val waiting = run as? RunState.Waiting
    var left by remember { mutableIntStateOf(0) }
    LaunchedEffect(waiting) {
        if (waiting == null) {
            left = 0
            return@LaunchedEffect
        }
        while (true) {
            val ms = waiting.firesAt - SystemClock.elapsedRealtime()
            left = ((ms + 999) / 1000).toInt().coerceAtLeast(0)
            withFrameNanos { }
        }
    }
    AnimatedContent(
        left, Modifier.align(Alignment.Center).graphicsLayer { rotationZ = turn },
        transitionSpec = {
            (fadeIn(tween(140)) + scaleIn(tween(260, easing = FastOutSlowInEasing), 1.28f)) togetherWith fadeOut(tween(120))
        },
        label = "countdown",
    ) { number ->
        if (number > 0) {
            Text(
                number.toString(),
                style = TextStyle(
                    fontFamily = Sans, fontSize = 136.sp, fontWeight = FontWeight.Medium, color = Color.White,
                    textAlign = TextAlign.Center,
                    shadow = Shadow(Color.Black.copy(alpha = 0.45f), blurRadius = 36f),
                ),
            )
        }
    }
}

/** Names the look for a moment after it changes. */
@Composable
private fun BoxScope.LookName(settings: Settings, visible: Boolean) {
    var shown by remember { mutableStateOf(false) }
    var last by remember { mutableStateOf(settings.lookId) }
    LaunchedEffect(settings.lookId) {
        if (settings.lookId == last) return@LaunchedEffect
        last = settings.lookId
        shown = true
        delay(900)
        shown = false
    }
    // Low in the picture, clear of the face and of the slider beneath it.
    AnimatedVisibility(shown && visible, Modifier.align(Alignment.BottomCenter).padding(bottom = 76.dp), enter = fadeIn(tween(120)), exit = fadeOut(tween(300))) {
        Text(
            stringResource(FilmLooks.byId(settings.lookId).label),
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 32.sp, shadow = Shadow(Color.Black.copy(alpha = 0.5f), blurRadius = 24f)),
            color = Color.White,
        )
    }
}

@Composable
private fun BoxScope.Problem(problem: CameraProblem, onRetry: () -> Unit) {
    androidx.compose.foundation.layout.Column(
        Modifier.align(Alignment.Center).widthIn(max = 320.dp).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp),
    ) {
        Text(
            stringResource(
                when (problem) {
                    CameraProblem.NoFrontCamera -> R.string.problem_no_camera
                    CameraProblem.InUse -> R.string.problem_in_use
                    CameraProblem.Disabled -> R.string.problem_disabled
                    CameraProblem.Failed -> R.string.problem_failed
                },
            ),
            style = MaterialTheme.typography.titleMedium, color = Palette.Paper, textAlign = TextAlign.Center,
        )
        if (problem != CameraProblem.NoFrontCamera) {
            Button(onRetry) { Text(stringResource(R.string.retry), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun NoticePill(notice: Notice?, onShown: (Notice) -> Unit, modifier: Modifier) {
    var last by remember { mutableStateOf(notice) }
    if (notice != null) last = notice
    LaunchedEffect(notice) {
        if (notice != null) {
            delay(2600)
            onShown(notice)
        }
    }
    Box(modifier.fillMaxWidth().padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
        AnimatedVisibility(notice != null, enter = fadeIn(), exit = fadeOut()) {
            last?.let {
                Text(
                    if (it.plural != 0) pluralStringResource(it.plural, it.count, it.count) else stringResource(it.text),
                    Modifier.background(Palette.Panel.copy(alpha = 0.92f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelLarge, color = Palette.Paper, textAlign = TextAlign.Center,
                )
            }
        }
    }
}
