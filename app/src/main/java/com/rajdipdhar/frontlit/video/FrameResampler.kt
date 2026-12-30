package com.rajdipdhar.frontlit.video

/**
 * Works out which output frames fall between two captured frames once time is stretched.
 *
 * Captured frames arrive on their own uneven clock. Output frames sit on an exact [outputFps] grid,
 * each described by how far it lies between its two neighbours.
 */
class FrameResampler(private val slowdown: Int, private val outputFps: Int = 30) {
    /** Output frame number [index]; [blend] is 0 at the earlier capture and 1 at the later one. */
    data class Slot(val index: Long, val blend: Float)

    private var originNs = -1L
    private var previousNs = -1L
    private var next = 0L

    /** Feeds the next capture timestamp and returns the output frames that lie up to it. */
    fun advance(captureNs: Long): List<Slot> {
        if (originNs < 0) {
            originNs = captureNs
            previousNs = captureNs
            next = 1
            return listOf(Slot(0, 1f))
        }
        if (captureNs <= previousNs) return emptyList()
        val start = (previousNs - originNs) * slowdown
        val end = (captureNs - originNs) * slowdown
        val slots = ArrayList<Slot>()
        while (true) {
            val at = next * NS_PER_SECOND / outputFps
            // Timestamps are whole nanoseconds, so a frame due exactly now can look a hair late.
            if (at > end + ROUNDING_NS) break
            val blend = ((at - start).toDouble() / (end - start)).toFloat().coerceIn(0f, 1f)
            // A frame that nearly coincides with a real one should be the real one.
            slots += Slot(next, if (blend < SNAP) 0f else if (blend > 1f - SNAP) 1f else blend)
            next++
        }
        previousNs = captureNs
        return slots
    }

    fun presentationUs(slot: Slot): Long = slot.index * 1_000_000L / outputFps

    private companion object {
        const val NS_PER_SECOND = 1_000_000_000L
        const val SNAP = 0.06f
        const val ROUNDING_NS = 100_000L
    }
}

/** How a slow motion clip is captured. */
data class SlowMotionFormat(val width: Int, val height: Int, val fps: Int) {
    /** Slowdowns this capture rate can support without inventing most of the frames. */
    val speeds: List<Int> get() = if (fps >= 60) listOf(2, 4, 8) else listOf(2, 4)

    /** True when stretching captured frames already gives smooth playback on its own. */
    fun isSmoothAt(slowdown: Int, outputFps: Int = 30): Boolean = fps * 1.05f >= slowdown * outputFps

    companion object {
        /**
         * Picks the best capture mode: a high real frame rate first, then resolution.
         * [minFrameNs] gives the fastest frame time for a landscape size at a rate, or null if unsupported.
         */
        fun choose(fpsRanges: List<Pair<Int, Int>>, minFrameNs: (Int, Int, Int) -> Long?): SlowMotionFormat {
            val sizes = listOf(1920 to 1080, 1280 to 720)
            for (fps in listOf(60, 30)) {
                if (fpsRanges.none { it.second == fps }) continue
                for ((w, h) in sizes) {
                    val fastest = minFrameNs(w, h, fps) ?: continue
                    if (fastest <= 1_000_000_000L / fps * 102 / 100) return SlowMotionFormat(w, h, fps)
                }
            }
            return SlowMotionFormat(1280, 720, 30)
        }
    }
}
