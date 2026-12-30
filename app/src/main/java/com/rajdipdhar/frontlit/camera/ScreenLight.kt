package com.rajdipdhar.frontlit.camera

import android.os.Handler
import android.os.Looper
import androidx.camera.core.ImageCapture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the display is doing to light the face. */
enum class LightPhase {
    Off,

    /** Full brightness with a lit frame around the viewfinder, so eyes and exposure can adjust. */
    Glow,

    /** The whole screen lit, for the moment of capture. */
    Flash,
}

/**
 * The screen used as a flash. CameraX drives [flash]: it asks for light, waits until the screen is
 * really lit, lets exposure and white balance settle on it, takes the photo, then clears it.
 */
class ScreenLight {
    private val main = Handler(Looper.getMainLooper())
    private val _phase = MutableStateFlow(LightPhase.Off)
    val phase: StateFlow<LightPhase> = _phase.asStateFlow()

    /** What to fall back to between flashes; stays at Glow during a fast series. */
    private var resting = LightPhase.Off

    fun rest(at: LightPhase) {
        main.post {
            resting = at
            if (_phase.value != LightPhase.Flash) _phase.value = at
        }
    }

    private var isHeld = false

    /** Keeps the flash lit after its photo, for more photos in the same light, until [release]. */
    fun hold() {
        isHeld = true
    }

    fun release() {
        isHeld = false
        flash.clear()
    }

    val flash = object : ImageCapture.ScreenFlash {
        override fun apply(expirationTimeMillis: Long, listener: ImageCapture.ScreenFlashListener) {
            val wasLit = _phase.value != LightPhase.Off
            _phase.value = LightPhase.Flash
            // The backlight takes a moment to climb, longer when starting from a dim screen.
            main.postDelayed(listener::onCompleted, if (wasLit) 160L else 380L)
        }

        override fun clear() {
            if (!isHeld) _phase.value = resting
        }
    }
}
