package com.rajdipdhar.frontlit.capture

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaActionSound
import android.media.SoundPool
import android.os.Build
import com.rajdipdhar.frontlit.R

/** Countdown ticks and camera sounds. Follows the phone's media volume. */
class Sounds(context: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(3).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val tick = pool.load(context, R.raw.tick, 1)
    private val lastTick = pool.load(context, R.raw.tick_last, 1)
    private val done = pool.load(context, R.raw.done, 1)
    private val camera = MediaActionSound().apply {
        load(MediaActionSound.SHUTTER_CLICK)
        load(MediaActionSound.START_VIDEO_RECORDING)
        load(MediaActionSound.STOP_VIDEO_RECORDING)
    }

    var enabled = true

    /** Some countries require cameras to be audible whatever the user chooses. */
    private val shutterRequired: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && MediaActionSound.mustPlayShutterSound()

    fun tick(isLast: Boolean) = play(if (isLast) lastTick else tick)
    fun seriesDone() = play(done)
    fun shutter() = act(MediaActionSound.SHUTTER_CLICK)
    fun recordStart() = act(MediaActionSound.START_VIDEO_RECORDING)
    fun recordStop() = act(MediaActionSound.STOP_VIDEO_RECORDING)

    private fun play(id: Int) {
        if (enabled) pool.play(id, 0.7f, 0.7f, 1, 0, 1f)
    }

    private fun act(sound: Int) {
        if (enabled || shutterRequired) camera.play(sound)
    }

    fun release() {
        pool.release()
        camera.release()
    }
}
