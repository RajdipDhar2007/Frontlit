package com.rajdipdhar.frontlit.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.os.SystemClock
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

/** A round icon button that stays upright when the phone is turned. */
@Composable
fun RoundButton(
    icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier,
    size: Dp = 48.dp, active: Boolean = false, plain: Boolean = false, turn: Float = 0f, enabled: Boolean = true,
) {
    val fill = if (plain) Color.Transparent else if (active) Palette.Lamp else Color(0x8C1C1C1F)
    Box(
        modifier.size(size).clip(CircleShape).background(fill)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, null, Modifier.size(24.dp).graphicsLayer { rotationZ = turn },
            tint = if (active && !plain) Palette.Ink else if (active) Palette.Lamp else Palette.Paper,
        )
    }
}

/** What the shutter button is showing. */
sealed interface ShutterFace {
    /** Ready to take [count] photos. */
    data class Photo(val count: Int) : ShutterFace

    /** Photo [done] of [count] done; filling towards the next between two moments in time. */
    data class Series(val done: Int, val count: Int, val from: Long, val until: Long) : ShutterFace
    data object Record : ShutterFace
    data class Recording(val since: Long, val limitMs: Long) : ShutterFace
}

/**
 * The shutter. Its ring has one segment per photo, so a series is visible before it starts and
 * fills in as it runs.
 */
@Composable
fun ShutterButton(face: ShutterFace, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, onLight: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press by animateFloatAsState(if (pressed) 0.92f else 1f, spring(dampingRatio = 0.6f, stiffness = 700f), label = "press")
    val running = face is ShutterFace.Series || face is ShutterFace.Recording
    val stop by animateFloatAsState(if (running) 1f else 0f, spring(dampingRatio = 0.8f, stiffness = 380f), label = "stop")
    val haptic = LocalHapticFeedback.current

    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(running) {
        while (running) withFrameNanos { now = SystemClock.elapsedRealtime() }
    }

    val ink = if (onLight) Palette.Ink else Palette.Paper
    val core = if (face is ShutterFace.Record || face is ShutterFace.Recording) Palette.Record else ink
    Canvas(
        modifier.size(84.dp).scale(press).clip(CircleShape)
            .clickable(interaction, indication = null, role = Role.Button, onClickLabel = label) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onClick()
            }
            .semantics { contentDescription = label },
    ) {
        val stroke = 4.dp.toPx()
        val inset = stroke / 2 + 1.dp.toPx()
        val arc = Size(size.width - inset * 2, size.height - inset * 2)
        val corner = Offset(inset, inset)
        fun ring(start: Float, sweep: Float, color: Color, cap: StrokeCap = StrokeCap.Butt) =
            drawArc(color, start - 90f, sweep, false, corner, arc, style = Stroke(stroke, cap = cap))

        val lamp = if (onLight) Palette.Ink else Palette.Lamp
        when (face) {
            is ShutterFace.Photo, is ShutterFace.Series -> {
                val count = if (face is ShutterFace.Photo) face.count else (face as ShutterFace.Series).count
                val filled = if (face is ShutterFace.Series) {
                    val span = (face.until - face.from).coerceAtLeast(1)
                    val part = ((now - face.from) / span.toFloat()).coerceIn(0f, 1f)
                    face.done + part
                } else {
                    0f
                }
                val each = 360f / count
                val gap = when {
                    count == 1 -> 0f
                    count <= 24 -> 5f
                    else -> 0f
                }
                val idle = if (running) ink.copy(alpha = 0.28f) else ink
                if (gap == 0f) {
                    ring(0f, 360f, idle)
                    if (filled > 0f) ring(0f, 360f * (filled / count).coerceAtMost(1f), lamp)
                } else {
                    repeat(count) { i ->
                        val start = i * each + gap / 2
                        ring(start, each - gap, idle)
                        val part = (filled - i).coerceIn(0f, 1f)
                        if (part > 0f) ring(start, (each - gap) * part, lamp)
                    }
                }
            }
            ShutterFace.Record -> ring(0f, 360f, ink)
            is ShutterFace.Recording -> {
                ring(0f, 360f, ink.copy(alpha = 0.28f))
                ring(0f, 360f * ((now - face.since) / face.limitMs.toFloat()).coerceIn(0f, 1f), Palette.Record, StrokeCap.Round)
            }
        }
        // A disc that tightens into a stop square.
        val full = size.width - (stroke + 5.dp.toPx()) * 2
        val square = 28.dp.toPx()
        val side = full + (square - full) * stop
        val radius = side / 2 + (7.dp.toPx() - side / 2) * stop
        drawRoundRect(
            core, Offset((size.width - side) / 2, (size.height - side) / 2), Size(side, side),
            androidx.compose.ui.geometry.CornerRadius(radius, radius),
        )
    }
}

/** A row of choices with one picked, like the mode and speed switches. */
@Composable
fun <T> Choices(
    options: List<T>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier,
    describe: @Composable (T) -> String? = { null }, enabled: Boolean = true, label: @Composable (T) -> String,
) {
    Row(
        modifier.clip(CircleShape).background(Color(0x8C1C1C1F)).padding(4.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        for (option in options) {
            val on = option == selected
            val fill by androidx.compose.animation.animateColorAsState(if (on) Palette.Paper else Color.Transparent, tween(160), label = "fill")
            val description = describe(option)
            Box(
                Modifier.heightIn(min = 40.dp).clip(CircleShape).background(fill)
                    .selectable(on, enabled = enabled, role = Role.RadioButton) { onSelect(option) }
                    .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier)
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), style = MaterialTheme.typography.labelLarge, color = if (on) Palette.Ink else Palette.Paper, maxLines = 1)
            }
        }
    }
}

/**
 * A dial that turns sideways under a fixed mark, with a tap for each number that goes by. Numbers
 * can also be tapped, and accessibility services can step it.
 */
@Composable
fun Dial(values: List<Int>, selected: Int, onSelect: (Int) -> Unit, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val start = values.indexOf(selected).coerceAtLeast(0)
    val list = rememberLazyListState(start)
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val pick by rememberUpdatedState(onSelect)
    val currentValue by rememberUpdatedState(selected)
    val centered by remember {
        derivedStateOf {
            val info = list.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index ?: start
        }
    }
    LaunchedEffect(list, values) {
        snapshotFlow { centered }.distinctUntilChanged().drop(1).collect {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            pick(values[it])
        }
    }
    // Follow changes made elsewhere, such as a preset, but never fight the user's own finger.
    LaunchedEffect(selected) {
        val target = values.indexOf(selected)
        if (target >= 0 && target != centered && !list.isScrollInProgress) list.animateScrollToItem(target)
    }

    BoxWithConstraints(
        modifier.height(56.dp).clip(RoundedCornerShape(16.dp)).background(Palette.Raised)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = selected.toString()
                progressBarRangeInfo = ProgressBarRangeInfo(start.toFloat(), 0f..(values.size - 1f), values.size - 2)
                if (enabled) {
                    setProgress { target ->
                        val index = target.roundToInt().coerceIn(values.indices)
                        if (values[index] == currentValue) return@setProgress false
                        pick(values[index])
                        true
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val item = 54.dp
        val side = (maxWidth - item) / 2
        LazyRow(
            Modifier.fillMaxSize().clearAndSetSemantics { }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.horizontalGradient(0f to Color.Transparent, 0.28f to Color.Black, 0.72f to Color.Black, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                },
            state = list, contentPadding = PaddingValues(horizontal = side), userScrollEnabled = enabled,
            flingBehavior = rememberSnapFlingBehavior(list), verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(values) { index, value ->
                val on = index == centered
                Box(
                    Modifier.width(item).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null, enabled = enabled) {
                        scope.launch { list.animateScrollToItem(index) }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        value.toString(), maxLines = 1,
                        style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = TABULAR),
                        color = if (!enabled) Palette.Line else if (on) Palette.Lamp else Palette.Muted,
                        modifier = Modifier.scale(animateFloatAsState(if (on) 1.12f else 0.86f, label = "size").value),
                    )
                }
            }
        }
        val mark by animateDpAsState(if (enabled) 18.dp else 8.dp, label = "mark")
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).size(mark, 3.dp).clip(CircleShape).background(if (enabled) Palette.Lamp else Palette.Line))
    }
}

/** Fades a value out and back when [key] changes, for the shutter blink. */
@Composable
fun rememberBlink(key: Int): Float {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(key) {
        if (key == 0) return@LaunchedEffect
        alpha.snapTo(0.85f)
        alpha.animateTo(0f, tween(220))
    }
    return alpha.value
}
