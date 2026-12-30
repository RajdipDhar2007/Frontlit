package com.rajdipdhar.frontlit.camera

import kotlin.math.log2

/** Decides from the camera's own exposure whether the scene is dark enough to need the screen light. */
class AmbientLight {
    @Volatile
    var isDark: Boolean = false
        private set

    /** The sensitivity the camera last needed; high means noise. */
    @Volatile
    var iso: Int = 0
        private set

    fun update(iso: Int, exposureNs: Long, aperture: Float) {
        this.iso = iso
        if (iso <= 0 || exposureNs <= 0 || aperture <= 0f) return
        val ev = sceneEv(iso, exposureNs, aperture)
        // Two thresholds, so light hovering near one of them does not make the decision flicker.
        if (ev < DARK_BELOW) isDark = true else if (ev > BRIGHT_ABOVE) isDark = false
    }

    /**
     * For night modes, which report how long they expose but not how sensitively. They lengthen the
     * exposure as the light goes, from about 1/60 s in a bright room to 1/10 s in a dim one.
     */
    fun updateAtNight(exposureNs: Long) {
        if (exposureNs > DARK_EXPOSURE_NS) isDark = true else if (exposureNs < BRIGHT_EXPOSURE_NS) isDark = false
    }

    companion object {
        private const val DARK_EXPOSURE_NS = 45_000_000L
        private const val BRIGHT_EXPOSURE_NS = 30_000_000L
        const val DARK_BELOW = 5.0f
        const val BRIGHT_ABOVE = 5.8f

        /** Scene brightness in EV at ISO 100: about 5 for a dim room, 8 for an office, 15 for full sun. */
        fun sceneEv(iso: Int, exposureNs: Long, aperture: Float): Float {
            val seconds = exposureNs / 1e9f
            return log2(aperture * aperture / seconds) - log2(iso / 100f)
        }
    }
}
