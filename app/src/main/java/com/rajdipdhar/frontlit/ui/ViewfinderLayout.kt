package com.rajdipdhar.frontlit.ui

import androidx.compose.ui.geometry.Rect

/** Where the viewfinder and the controls go, in pixels. */
data class ScreenLayout(val viewfinder: Rect, val controls: Rect, val sideBySide: Boolean) {
    companion object {
        /**
         * Portrait screens put controls under the picture, letting a tall picture run beneath them.
         * Wide screens put them beside it.
         *
         * @param ratio short edge / long edge of the picture.
         * @param top space taken by the status bar and the top buttons.
         * @param controlsSize height of the controls in portrait, or their width when side by side.
         */
        fun of(
            width: Float, height: Float, ratio: Float,
            insetTop: Float, insetBottom: Float, topBar: Float, controlsSize: Float, gap: Float,
        ): ScreenLayout {
            if (width > height) {
                val areaW = width - controlsSize - gap * 2
                val areaH = height - insetTop - insetBottom - gap * 2
                val h = minOf(areaH, areaW * ratio)
                val w = h / ratio
                val left = gap + (areaW - w) / 2
                val top = insetTop + gap + (areaH - h) / 2
                return ScreenLayout(
                    Rect(left, top, left + w, top + h),
                    Rect(width - controlsSize, insetTop, width, height - insetBottom), true,
                )
            }
            val controls = Rect(0f, height - insetBottom - controlsSize, width, height - insetBottom)
            val headroom = insetTop + topBar
            if (ratio < 0.7f) {
                // Tall pictures use the screen's full width and sit behind the controls if they must.
                val h = minOf(width / ratio, height)
                val w = h * ratio
                val top = minOf(headroom, height - h).coerceAtLeast(0f)
                val left = (width - w) / 2
                return ScreenLayout(Rect(left, top, left + w, top + h), controls, false)
            }
            val areaH = (controls.top - gap - headroom).coerceAtLeast(1f)
            // Squares sit where a 3:4 picture would be, so switching shape does not move the centre.
            val slotH = minOf(areaH, width * 4f / 3f)
            val h = minOf(slotH, width / ratio)
            val w = h * ratio
            val top = headroom + (slotH - h) / 2 + (areaH - slotH) / 2
            val left = (width - w) / 2
            return ScreenLayout(Rect(left, top, left + w, top + h), controls, false)
        }
    }
}
