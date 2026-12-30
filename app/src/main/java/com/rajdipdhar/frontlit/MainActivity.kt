package com.rajdipdhar.frontlit

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.rajdipdhar.frontlit.camera.LightPhase
import com.rajdipdhar.frontlit.capture.RunState
import com.rajdipdhar.frontlit.ui.CameraViewModel
import com.rajdipdhar.frontlit.ui.FrontlitRoot
import com.rajdipdhar.frontlit.ui.FrontlitTheme
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: CameraViewModel by viewModels()

    /** Set by the UI while the viewfinder is what the user sees, so volume keys act as a shutter only there. */
    var volumeShutter = false

    private lateinit var tilt: OrientationEventListener

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { model.settings.value == null }
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))

        tilt = object : OrientationEventListener(this) {
            override fun onOrientationChanged(degrees: Int) {
                if (degrees == ORIENTATION_UNKNOWN) return
                nextRotation(model.heldRotation.value, degrees)?.let(model::setHeldRotation)
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { model.light.phase.collect(::setBrightness) }
                launch {
                    combine(model.run, model.recordingSince) { run, recording -> run != RunState.Idle || recording != null }
                        .distinctUntilChanged().collect(::keepAwake)
                }
            }
        }

        setContent {
            val settings by model.settings.collectAsStateWithLifecycle()
            FrontlitTheme(haptics = settings?.haptics ?: true) {
                settings?.let { FrontlitRoot(model, it, onViewfinderVisible = { visible -> volumeShutter = visible }) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (tilt.canDetectOrientation()) tilt.enable()
    }

    override fun onStop() {
        tilt.disable()
        super.onStop()
    }

    private fun setBrightness(phase: LightPhase) {
        window.attributes = window.attributes.apply {
            screenBrightness = if (phase == LightPhase.Off) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
            }
        }
    }

    private fun keepAwake(on: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (on) window.addFlags(flag) else window.clearFlags(flag)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (volumeShutter && isShutterKey(keyCode)) {
            if (event.repeatCount == 0) model.pressShutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        (volumeShutter && isShutterKey(keyCode)) || super.onKeyUp(keyCode, event)

    private fun isShutterKey(code: Int) =
        code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN || code == KeyEvent.KEYCODE_CAMERA

    companion object {
        /**
         * The rotation for a phone tilted by [degrees], or null to leave it alone. Past the halfway
         * point there is a margin before switching, so holding it at 45 degrees does not flicker.
         */
        fun nextRotation(current: Int, degrees: Int): Int? {
            val center = when (current) {
                Surface.ROTATION_90 -> 270
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 90
                else -> 0
            }
            val away = kotlin.math.abs((degrees - center + 540) % 360 - 180)
            if (away < 60) return null
            return when (((degrees + 45) / 90) % 4) {
                1 -> Surface.ROTATION_270
                2 -> Surface.ROTATION_180
                3 -> Surface.ROTATION_90
                else -> Surface.ROTATION_0
            }
        }
    }
}
