package com.rajdipdhar.frontlit.gl

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.core.graphics.createBitmap
import com.rajdipdhar.frontlit.portrait.LivePeople
import java.nio.ByteBuffer

/** Blurs the background of the live picture. Like [FaceStage] it shows each frame one late, once its people are found. */
class PortraitStage(private val context: Context) {
    private var renderer: PortraitRenderer? = null
    private var copy: Program? = null
    private var live: LivePeople? = null
    private var held = arrayOfNulls<Target>(2)
    private val times = LongArray(2)
    private val filled = BooleanArray(2)
    private var turn = 0
    private var small: Target? = null
    private var pixels: ByteBuffer? = null
    private var picture: Bitmap? = null
    private var inUse = false
    private var cannotDraw = false
    private var presence = 0f
    private var last: LivePeople.Sighting? = null
    private var lastPersonMs = 0L

    /** True when there has been nobody in view for a while. */
    var isSearching = false
        private set

    /** Where to put the next camera frame. */
    fun next(width: Int, height: Int): Target {
        inUse = true
        if (held[0]?.width != width || held[0]?.height != height) {
            held.forEach { it?.release() }
            held = arrayOf(Target(width, height), Target(width, height))
            filled.fill(false)
        }
        return held[turn]!!
    }

    /** Takes in the frame just drawn into [next] and draws the one before it into [into]. Returns that frame's time. */
    fun compose(timeNs: Long, strength: Float, into: Target, heldTurns: Int): Long {
        val now = turn
        times[now] = timeNs
        filled[now] = true
        turn = 1 - turn
        val live = live ?: LivePeople(context).also { live = it }
        if (!live.isBusy) look(held[now]!!, live, heldTurns)

        val shown = if (filled[turn] && times[turn] < timeNs) turn else now
        val sighting = live.latest
        val nowMs = SystemClock.elapsedRealtime()
        val isSeen = sighting != null && sighting.matte.hasPerson
        if (isSeen || live.isBroken || lastPersonMs == 0L) lastPersonMs = nowMs
        isSearching = nowMs - lastPersonMs > SEARCH_MS
        if (isSeen) last = sighting
        // Fading hides the moment someone comes into view or leaves it.
        presence = (presence + if (isSeen) FADE else -FADE).coerceIn(0f, 1f)
        val use = last
        val source = held[shown]!!
        if (use != null && presence > 0f && !cannotDraw) {
            try {
                val renderer = renderer ?: PortraitRenderer().also { renderer = it }
                val toMatte = FloatArray(16)
                Matrix.invertM(toMatte, 0, lookMatrix(use.turns), 0)
                renderer.draw(source.texture, into, use.matte, toMatte, strength, presence, LIVE_SAMPLES)
                return times[shown]
            } catch (e: GlException) {
                Log.e("PortraitStage", "This GPU cannot blur the background", e)
                cannotDraw = true
            }
        }
        plain(source, into, STILL)
        return times[shown]
    }

    private fun plain(source: Target, into: Target, matrix: FloatArray) {
        val copy = copy ?: Program(Shaders.QUAD, FaceShaders.COPY).also { copy = it }
        into.bind()
        copy.use().apply {
            texture("source", 0, source.texture)
            set("matrix", matrix)
            draw()
        }
    }

    private fun look(raw: Target, live: LivePeople, heldTurns: Int) {
        val upright = heldTurns % 2 == 0
        val scale = LOOK_LONG_EDGE / maxOf(raw.width, raw.height).toFloat()
        val w = ((if (upright) raw.width else raw.height) * scale).toInt()
        val h = ((if (upright) raw.height else raw.width) * scale).toInt()
        if (small?.width != w || small?.height != h) {
            small?.release()
            small = Target(w, h)
            pixels = ByteBuffer.allocateDirect(w * h * 4)
            picture = createBitmap(w, h)
        }
        plain(raw, small!!, lookMatrix(heldTurns))
        val buffer = pixels!!
        buffer.clear()
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer)
        picture!!.copyPixelsFromBuffer(buffer)
        live.look(picture!!, heldTurns)
    }

    /** Lets go of everything heavy while portrait is off. */
    fun rest() {
        if (!inUse) return
        inUse = false
        forget()
        live?.rest()
        renderer?.release()
        renderer = null
        held.forEach { it?.release() }
        held = arrayOfNulls(2)
    }

    /** The camera changed, so what is held back no longer follows on. */
    fun forget() {
        filled.fill(false)
        presence = 0f
        last = null
        lastPersonMs = 0L
        isSearching = false
        live?.forget()
    }

    fun release() {
        rest()
        live?.release()
        live = null
        small?.release()
        small = null
        copy?.release()
        copy = null
    }

    private companion object {
        const val LOOK_LONG_EDGE = 256f
        const val LIVE_SAMPLES = 48
        const val SEARCH_MS = 1_500L
        const val FADE = 0.12f
        val STILL = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    }
}
