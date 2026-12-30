package com.rajdipdhar.frontlit.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.rajdipdhar.frontlit.BuildConfig
import com.rajdipdhar.frontlit.R
import com.rajdipdhar.frontlit.data.LightTone
import com.rajdipdhar.frontlit.data.Settings

private val LightTone.label: Int
    get() = when (this) {
        LightTone.White -> R.string.light_white
        LightTone.Warm -> R.string.light_warm
        LightTone.Rose -> R.string.light_rose
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(settings: Settings, onChange: ((Settings) -> Settings) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Palette.Panel) {
        Column(Modifier.widthIn(max = 560.dp).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.settings), Modifier.padding(horizontal = 24.dp),
                style = MaterialTheme.typography.titleLarge, color = Palette.Paper,
            )
            Text(
                stringResource(R.string.setting_light), Modifier.padding(start = 24.dp, top = 20.dp, bottom = 10.dp),
                style = MaterialTheme.typography.titleMedium, color = Palette.Paper,
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                for (tone in LightTone.entries) {
                    val on = tone == settings.lightTone
                    Row(
                        Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).background(Palette.Raised)
                            .border(2.dp, if (on) Palette.Lamp else Color.Transparent, RoundedCornerShape(16.dp))
                            .selectable(on, role = Role.RadioButton) { onChange { it.copy(lightTone = tone) } }
                            .padding(horizontal = 12.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(Modifier.size(20.dp).clip(CircleShape).background(Color(tone.argb)))
                        Text(stringResource(tone.label), style = MaterialTheme.typography.labelLarge, color = Palette.Paper, maxLines = 1)
                    }
                }
            }
            Toggle(R.string.setting_mirror, R.string.setting_mirror_detail, settings.mirror) { v -> onChange { it.copy(mirror = v) } }
            Toggle(R.string.setting_grid, R.string.setting_grid_detail, settings.grid) { v -> onChange { it.copy(grid = v) } }
            Toggle(R.string.setting_sounds, R.string.setting_sounds_detail, settings.sounds) { v -> onChange { it.copy(sounds = v) } }
            Toggle(R.string.setting_haptics, R.string.setting_haptics_detail, settings.haptics) { v -> onChange { it.copy(haptics = v) } }
            Text(
                stringResource(R.string.setting_volume_hint) + "\n" + stringResource(R.string.setting_version, BuildConfig.VERSION_NAME),
                Modifier.padding(horizontal = 24.dp, vertical = 14.dp), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted,
            )
        }
    }
}

@Composable
private fun Toggle(title: Int, detail: Int, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium, color = Palette.Paper)
            Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium, color = Palette.Muted)
        }
        Switch(on, onCheckedChange = null)
    }
}
