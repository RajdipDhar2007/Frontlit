package com.rajdipdhar.frontlit.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The app's icons, drawn as one set: 24 dp grid, 1.75 dp round strokes. */
object Icons {
    private fun icon(name: String, vararg strokes: String, fills: List<String> = emptyList()): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            for (path in strokes) {
                addPath(
                    addPathNodes(path), stroke = SolidColor(Color.White), strokeLineWidth = 1.75f,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
            for (path in fills) addPath(addPathNodes(path), fill = SolidColor(Color.White))
        }.build()

    private const val BOLT = "M12.5,3 L5.5,13.5 H11 L10,21 L17.5,10.2 H12 Z"

    val FlashOn = icon("FlashOn", fills = listOf(BOLT))
    val FlashOff = icon("FlashOff", BOLT, "M4,4 L20,20")
    val FlashAuto = icon("FlashAuto", "M9.5,3 L3.5,12.5 H8.2 L7.4,20 L13.8,10 H9.2 Z", "M15,20 L18,12.5 L21,20 M16,17.6 H20")
    val Sliders = icon(
        "Sliders", "M4,8 H11 M17,8 H20 M4,16 H7 M13,16 H20",
        "M14,5.2 A2.8,2.8 0 1 1 14,10.8 A2.8,2.8 0 1 1 14,5.2 Z", "M10,13.2 A2.8,2.8 0 1 1 10,18.8 A2.8,2.8 0 1 1 10,13.2 Z",
    )
    val Looks = icon(
        "Looks", "M12,3.6 A5.2,5.2 0 1 1 12,14 A5.2,5.2 0 1 1 12,3.6 Z",
        "M8.4,9.6 A5.2,5.2 0 1 1 8.4,20 A5.2,5.2 0 1 1 8.4,9.6 Z", "M15.6,9.6 A5.2,5.2 0 1 1 15.6,20 A5.2,5.2 0 1 1 15.6,9.6 Z",
    )
    val Portrait = icon("Portrait", "M12,5 A3.6,3.6 0 1 1 12,12.2 A3.6,3.6 0 1 1 12,5 Z", "M5.2,20 A6.8,5.4 0 0 1 18.8,20", "M4,4 V4.1 M20,4 V4.1 M3.5,10 V10.1 M20.5,10 V10.1")
    val Timer = icon("Timer", "M12,6 A7.5,7.5 0 1 1 12,21 A7.5,7.5 0 1 1 12,6 Z", "M12,10 V13.5 L14.3,15.4", "M9.8,3 H14.2")
    val Back = icon("Back", "M19.5,12 H5 M11,5.8 L4.8,12 L11,18.2")
    val None = icon("None", "M12,4 A8,8 0 1 1 12,20 A8,8 0 1 1 12,4 Z", "M6.4,6.4 L17.6,17.6")
    val Close = icon("Close", "M6,6 L18,18 M18,6 L6,18")
    val Check = icon("Check", "M5,12.5 L10,17.5 L19,7")
    val Share = icon("Share", "M12,15 V3.5 M7.8,7.5 L12,3.3 L16.2,7.5", "M7,11 H5.5 V20.5 H18.5 V11 H17")
    val Trash = icon("Trash", "M4.5,6.5 H19.5 M9,6.5 V3.8 H15 V6.5", "M6.3,6.5 L7.2,20.3 H16.8 L17.7,6.5 M10.2,10.5 V16.5 M13.8,10.5 V16.5")
    val Play = icon("Play", fills = listOf("M8,4.8 V19.2 A0.8,0.8 0 0 0 9.2,19.9 L20.2,12.7 A0.8,0.8 0 0 0 20.2,11.3 L9.2,4.1 A0.8,0.8 0 0 0 8,4.8 Z"))
    val Pause = icon("Pause", fills = listOf("M7,5 H10 V19 H7 Z M14,5 H17 V19 H14 Z"))
    val Sun = icon(
        "Sun", "M12,8.2 A3.8,3.8 0 1 1 12,15.8 A3.8,3.8 0 1 1 12,8.2 Z",
        "M12,2.8 V4.6 M12,19.4 V21.2 M2.8,12 H4.6 M19.4,12 H21.2 M5.5,5.5 L6.8,6.8 M17.2,17.2 L18.5,18.5 M5.5,18.5 L6.8,17.2 M17.2,6.8 L18.5,5.5",
    )
}
