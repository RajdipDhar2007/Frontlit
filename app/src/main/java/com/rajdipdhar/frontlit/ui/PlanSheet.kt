package com.rajdipdhar.frontlit.ui

import android.content.res.Resources
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.rajdipdhar.frontlit.R
import com.rajdipdhar.frontlit.capture.ShotPlan
import kotlinx.coroutines.launch

/** The plan said as a sentence, for the button that opens the timer. */
@Composable
fun planSentence(plan: ShotPlan): String = when {
    !plan.isSeries && plan.delaySeconds == 0 -> stringResource(R.string.plan_single_now)
    !plan.isSeries -> stringResource(R.string.plan_single_delay, plan.delaySeconds)
    plan.delaySeconds == 0 -> pluralStringResource(R.plurals.plan_series_now, plan.count, plan.count, plan.gapSeconds)
    else -> pluralStringResource(R.plurals.plan_series_delay, plan.count, plan.count, plan.gapSeconds, plan.delaySeconds)
}

private fun Resources.duration(seconds: Int): String = when {
    seconds < 60 -> getString(R.string.duration_seconds, seconds)
    seconds % 60 == 0 -> getString(R.string.duration_minutes, seconds / 60)
    else -> getString(R.string.duration_minutes_seconds, seconds / 60, seconds % 60)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlanSheet(plan: ShotPlan, onChange: ((ShotPlan) -> ShotPlan) -> Unit, onDismiss: () -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismiss, sheetState = state, containerColor = Palette.Panel) {
        Column(
            Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(stringResource(R.string.plan_title), style = MaterialTheme.typography.titleLarge, color = Palette.Paper)
            Timeline(plan, Modifier.fillMaxWidth().height(44.dp).clearAndSetSemantics { })
            Text(
                if (plan.totalSeconds == 0) {
                    stringResource(R.string.plan_total_instant)
                } else {
                    stringResource(R.string.plan_total, LocalResources.current.duration(plan.totalSeconds))
                },
                style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
            )
            Labelled(stringResource(R.string.plan_photos)) {
                Dial(ShotPlan.COUNTS, plan.count, { v -> onChange { it.copy(count = v) } }, it, Modifier.fillMaxWidth())
            }
            Labelled(stringResource(R.string.plan_gap), dimmed = !plan.isSeries) {
                Dial(ShotPlan.GAPS, plan.gapSeconds, { v -> onChange { it.copy(gapSeconds = v) } }, it, Modifier.fillMaxWidth(), enabled = plan.isSeries)
            }
            Labelled(stringResource(R.string.plan_delay)) {
                Dial(ShotPlan.DELAYS, plan.delaySeconds, { v -> onChange { it.copy(delaySeconds = v) } }, it, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { scope.launch { state.hide() }.invokeOnCompletion { onDismiss() } },
                Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) { Text(stringResource(R.string.done), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

@Composable
private fun Labelled(label: String, dimmed: Boolean = false, content: @Composable (String) -> Unit) {
    Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (dimmed) Palette.Line else Palette.Paper)
        content(label)
    }
}

/** The plan drawn to scale: the wait, then a mark for every photo. */
@Composable
private fun Timeline(plan: ShotPlan, modifier: Modifier) = Canvas(modifier) {
    val y = size.height / 2
    val pad = 6.dp.toPx()
    val span = size.width - pad * 2
    val total = plan.totalSeconds.coerceAtLeast(1).toFloat()
    fun x(seconds: Int) = pad + span * (seconds / total)
    val first = x(plan.delaySeconds)
    if (plan.totalSeconds > 0) {
        drawLine(Palette.Line, Offset(pad, y), Offset(first, y), 2.dp.toPx(), StrokeCap.Round)
        if (plan.isSeries) drawLine(Palette.Lamp.copy(alpha = 0.35f), Offset(first, y), Offset(size.width - pad, y), 2.dp.toPx())
        drawLine(Palette.Muted, Offset(pad, y - 7.dp.toPx()), Offset(pad, y + 7.dp.toPx()), 2.dp.toPx(), StrokeCap.Round)
    }
    // Marks shrink so that a hundred of them still read as separate.
    val spacing = if (plan.isSeries) span * plan.gapSeconds / total else span
    val radius = (spacing * 0.36f).coerceIn(1.dp.toPx(), 6.dp.toPx())
    repeat(plan.count) { drawCircle(Palette.Lamp, radius, Offset(x(plan.delaySeconds + it * plan.gapSeconds), y)) }
}
