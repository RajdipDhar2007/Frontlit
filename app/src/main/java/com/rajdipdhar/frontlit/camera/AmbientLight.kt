package com.rajdipdhar.frontlit.camera

import kotlin.math.log2

/** Decides from the camera's own exposure whether the scene is dark enough to need the screen light. */
class AmbientLight {
    @Volatile
    var isDark: Boolean = false
        private set

    fun update(iso: Int, exposureNs: Long, aperture: Float) {
        if (iso <= 0 || exposureNs <= 0 || aperture <= 0f) return
        val ev = sceneEv(iso, exposureNs, aperture)
        // Two thresholds, so light hovering near one of them does not make the decision flicker.
        if (ev < DARK_BELOW) isDark = true else if (ev > BRIGHT_ABOVE) isDark = false
    }

    companion object {
        const val DARK_BELOW = 5.0f
        const val BRIGHT_ABOVE = 5.8f

        /** Scene brightness in EV at ISO 100: about 5 for a dim room, 8 for an office, 15 for full sun. */
        fun sceneEv(iso: Int, exposureNs: Long, aperture: Float): Float {
            val seconds = exposureNs / 1e9f
            return log2(aperture * aperture / seconds) - log2(iso / 100f)
        }
    }
}
