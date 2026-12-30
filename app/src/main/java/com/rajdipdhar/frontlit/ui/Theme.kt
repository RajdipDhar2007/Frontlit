package com.rajdipdhar.frontlit.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.rajdipdhar.frontlit.R

object Palette {
    val Black = Color(0xFF000000)
    val Panel = Color(0xFF161618)
    val Raised = Color(0xFF252528)
    val Line = Color(0xFF3A3A3E)
    val Paper = Color(0xFFF6F2EA)
    val Muted = Color(0xFFABA79F)

    /** The colour of a lamp being on: anything active or selected. */
    val Lamp = Color(0xFFFFCF87)
    val Ink = Color(0xFF1B1710)
    val Record = Color(0xFFFF5D4C)
}

@OptIn(ExperimentalTextApi::class)
private fun cut(weight: FontWeight) = Font(
    R.font.instrument_sans, weight,
    variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight), FontVariation.width(100f)),
)

val Sans = FontFamily(cut(FontWeight.Normal), cut(FontWeight.Medium), cut(FontWeight.SemiBold), cut(FontWeight.Bold))

/** Digits of equal width, so changing numbers do not shift sideways. */
const val TABULAR = "tnum"

private fun style(size: Int, line: Int, weight: FontWeight) =
    TextStyle(fontFamily = Sans, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

private val Type = Typography(
    headlineSmall = style(26, 32, FontWeight.SemiBold),
    titleLarge = style(20, 26, FontWeight.SemiBold),
    titleMedium = style(16, 22, FontWeight.SemiBold),
    bodyLarge = style(16, 24, FontWeight.Normal),
    bodyMedium = style(14, 20, FontWeight.Normal),
    labelLarge = style(15, 20, FontWeight.SemiBold),
    labelMedium = style(13, 18, FontWeight.Medium),
    labelSmall = style(12, 16, FontWeight.Medium),
)

private val Colors = darkColorScheme(
    primary = Palette.Lamp, onPrimary = Palette.Ink,
    background = Palette.Black, onBackground = Palette.Paper,
    surface = Palette.Panel, onSurface = Palette.Paper,
    surfaceContainerLow = Palette.Panel, surfaceContainer = Palette.Panel, surfaceContainerHigh = Palette.Raised,
    surfaceContainerHighest = Palette.Raised, surfaceVariant = Palette.Raised, onSurfaceVariant = Palette.Muted,
    outline = Palette.Line, outlineVariant = Palette.Line, error = Palette.Record,
)


private object NoHaptics : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = Unit
}

@Composable
fun FrontlitTheme(haptics: Boolean = true, content: @Composable () -> Unit) {
    val feedback = LocalHapticFeedback.current
    MaterialTheme(colorScheme = Colors, typography = Type) {
        CompositionLocalProvider(LocalHapticFeedback provides if (haptics) feedback else NoHaptics, content = content)
    }
}
