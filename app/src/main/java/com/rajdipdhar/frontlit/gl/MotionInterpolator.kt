package com.rajdipdhar.frontlit.gl

import android.opengl.GLES30

/** Draws the frame that would have been captured part-way between two real ones. */
class MotionInterpolator(private val width: Int, private val height: Int) {
    private val shrink = Program(Shaders.QUAD, Shaders.SHRINK)
    private val search = Program(Shaders.QUAD, Shaders.MOTION)
    private val settle = Program(Shaders.QUAD, Shaders.SETTLE)
    private val compose = Program(Shaders.QUAD, Shaders.COMPOSE)

    private class Level(val w: Int, val h: Int) {
        val earlier = Target(w, h)
        val later = Target(w, h)
        val found = Target(w, h, GLES30.GL_RGBA16F)
        val settled = Target(w, h, GLES30.GL_RGBA16F)
        fun release() = listOf(earlier, later, found, settled).forEach(Target::release)
    }

    private val half = Target(width / 2, height / 2)
    private val quarter = Target(width / 4, height / 4)

    // Eighth size down to 1/64, so the coarsest search sees large, fast movement.
    private val levels = listOf(8, 16, 32, 64).map { Level((width / it).coerceAtLeast(4), (height / it).coerceAtLeast(4)) }

    /** Call once per pair of frames, before any [draw] between them. */
    fun setFrames(earlier: Int, later: Int) {
        buildPyramid(earlier) { it.earlier }
        buildPyramid(later) { it.later }
    }

    fun draw(earlier: Int, later: Int, blend: Float, into: Target) {
        var coarse: Level? = null
        for (level in levels.asReversed()) {
            level.found.bind()
            search.use().apply {
                texture("earlier", 0, level.earlier.texture)
                texture("later", 1, level.later.texture)
                texture("coarse", 2, coarse?.settled?.texture ?: 0)
                set("hasCoarse", if (coarse == null) 0f else 1f)
                set("coarseTexel", 1f / (coarse?.w ?: 1), 1f / (coarse?.h ?: 1))
                set("texel", 1f / level.w, 1f / level.h)
                set("blend", blend)
                set("reach", if (coarse == null) 3 else 1)
                draw()
            }
            level.settled.bind()
            settle.use().apply {
                texture("source", 0, level.found.texture)
                set("texel", 1f / level.w, 1f / level.h)
                draw()
            }
            coarse = level
        }
        into.bind()
        compose.use().apply {
            texture("earlier", 0, earlier)
            texture("later", 1, later)
            texture("motion", 2, levels.first().settled.texture)
            set("blend", blend)
            draw()
        }
    }

    private fun buildPyramid(frame: Int, pick: (Level) -> Target) {
        var source = frame
        var w = width
        var h = height
        for (target in listOf(half, quarter) + levels.map(pick)) {
            target.bind()
            shrink.use().apply {
                texture("source", 0, source)
                set("texel", 0.5f / w, 0.5f / h)
                draw()
            }
            source = target.texture
            w = target.width
            h = target.height
        }
    }

    fun release() {
        listOf(shrink, search, settle, compose).forEach(Program::release)
        half.release()
        quarter.release()
        levels.forEach(Level::release)
    }
}
