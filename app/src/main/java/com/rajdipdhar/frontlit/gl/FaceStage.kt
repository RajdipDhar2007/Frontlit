package com.rajdipdhar.frontlit.gl

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30
import android.os.SystemClock
import androidx.core.graphics.createBitmap
import com.rajdipdhar.frontlit.face.Face
import com.rajdipdhar.frontlit.face.FaceFilter
import com.rajdipdhar.frontlit.face.FaceFinder
import com.rajdipdhar.frontlit.face.LiveFaces
import java.nio.ByteBuffer

/**
 * Puts face filters on the live picture. Frames are held back by one, which is about as long as it
 * takes to find the faces in them; without that, a filter would trail behind a moving head.
 */
class FaceStage(private val context: Context) {
    private var renderer: FaceRenderer? = null
    private var copy: Program? = null
    private var live: LiveFaces? = null

    private class Held(val target: Target) {
        var timeNs = 0L
        var filled = false
    }

    private var held = arrayOfNulls<Held>(2)
    private var turn = 0
    private var small: Target? = null
    private var pixels: ByteBuffer? = null
    private var picture: Bitmap? = null
    private var inUse = false
    private var lastFaceMs = 0L

    /** True when a filter has had no face to sit on for a while. */
    var isSearching = false
        private set

    val time: Float get() = SystemClock.elapsedRealtime() % CLOCK_MS / 1000f

    /** Where to put the next camera frame. */
    fun next(width: Int, height: Int): Target {
        inUse = true
        if (held[0]?.target?.width != width || held[0]?.target?.height != height) {
            held.forEach { it?.target?.release() }
            held = arrayOf(Held(Target(width, height)), Held(Target(width, height)))
        }
        return held[turn]!!.target
    }

    /** Takes in [raw], just filled by [next], and draws the frame before it into [into]. Returns that frame's time. */
    fun compose(raw: Target, timeNs: Long, filter: FaceFilter, into: Target, heldTurns: Int): Long {
        val now = held[turn]!!
        now.timeNs = timeNs
        now.filled = true
        turn = 1 - turn
        val live = live ?: LiveFaces(context).also { live = it }
        if (!live.isBusy) look(raw, live, timeNs, heldTurns)

        val shown = held[turn]!!.takeIf { it.filled && it.timeNs < timeNs } ?: now
        val renderer = renderer ?: FaceRenderer(context).also { renderer = it }
        val ready = renderer.prepare(filter, wait = false)
        val faces: List<Face> = if (ready) live.track.at(shown.timeNs) else emptyList()
        val nowMs = SystemClock.elapsedRealtime()
        if (faces.isNotEmpty() || !ready || lastFaceMs == 0L) lastFaceMs = nowMs
        isSearching = nowMs - lastFaceMs > SEARCH_MS
        renderer.draw(shown.target.texture, FaceRenderer.IDENTITY, into, filter.takeIf { ready }, faces, time)
        return shown.timeNs
    }

    private fun look(raw: Target, live: LiveFaces, timeNs: Long, heldTurns: Int) {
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
        val copy = copy ?: Program(Shaders.QUAD, FaceShaders.COPY).also { copy = it }
        small!!.bind()
        copy.use().apply {
            texture("source", 0, raw.texture)
            set("matrix", lookMatrix(heldTurns))
            draw()
        }
        val buffer = pixels!!
        buffer.clear()
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer)
        picture!!.copyPixelsFromBuffer(buffer)
        live.look(picture!!, timeNs, heldTurns)
    }

    /** Lets go of everything heavy while no filter is chosen. */
    fun rest() {
        if (!inUse) return
        inUse = false
        isSearching = false
        lastFaceMs = 0L
        live?.rest()
        renderer?.release()
        renderer = null
        held.forEach { it?.target?.release() }
        held = arrayOfNulls(2)
    }

    /** The camera changed, so what is held back no longer follows on. */
    fun forget() {
        held.forEach { it?.filled = false }
        lastFaceMs = 0L
        live?.track?.clear()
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
        const val LOOK_LONG_EDGE = 512f
        const val SEARCH_MS = 1_500L
        const val CLOCK_MS = 3_600_000L
    }
}

/** From the tracker's picture, first row at the top and face upright, to the frame. */
internal fun lookMatrix(turns: Int): FloatArray {
    val m = FaceFinder.quarterTurns(turns)
    val out = FloatArray(16)
    out[10] = 1f
    out[15] = 1f
    // x across and y down, each 0..1, become -0.5..0.5 with y up, are turned, and moved back.
    out[0] = m[0]
    out[1] = m[1]
    out[4] = -m[4]
    out[5] = -m[5]
    out[12] = 0.5f - 0.5f * out[0] - 0.5f * out[4]
    out[13] = 0.5f - 0.5f * out[1] - 0.5f * out[5]
    return out
}
