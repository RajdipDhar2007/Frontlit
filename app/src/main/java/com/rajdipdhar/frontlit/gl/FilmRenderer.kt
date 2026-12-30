package com.rajdipdhar.frontlit.gl

import android.opengl.GLES30
import android.opengl.Matrix
import com.rajdipdhar.frontlit.film.FilmLook
import kotlin.math.pow

/** A look plus how strongly to apply it. */
data class Development(val look: FilmLook, val amount: Float = 1f, val grain: Float = 1f, val stops: Float = 0f) {
    val isPlain: Boolean get() = look.isIdentity || amount <= 0f
}

/** A rectangle in 0..1 picture coordinates. */
data class Region(val left: Float = 0f, val top: Float = 0f, val width: Float = 1f, val height: Float = 1f) {
    /** Maps 0..1 onto this rectangle, optionally flipped left to right. */
    fun matrix(mirror: Boolean = false): FloatArray = FloatArray(16).also { m ->
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, if (mirror) left + width else left, top, 0f)
        Matrix.scaleM(m, 0, if (mirror) -width else width, height, 1f)
    }

    companion object {
        /** The largest centred part of a [sourceAspect] picture that has [aspect]; both width / height. */
        fun centered(sourceAspect: Float, aspect: Float): Region =
            if (aspect < sourceAspect) {
                val w = aspect / sourceAspect
                Region((1f - w) / 2f, 0f, w, 1f)
            } else {
                val h = sourceAspect / aspect
                Region(0f, (1f - h) / 2f, 1f, h)
            }
    }
}

/**
 * Draws pictures through a film look. The live view, saved photos and recorded clips all go through
 * this one class, which is what makes the photo match the viewfinder.
 */
class FilmRenderer {
    private val film = Program(Shaders.QUAD, Shaders.FILM)
    private val highlights = Program(Shaders.QUAD, Shaders.HIGHLIGHTS)
    private val blur = Program(Shaders.QUAD, Shaders.BLUR)
    private val luts = LutTextures()
    private var glowA: Target? = null
    private var glowB: Target? = null

    /** Builds the glow map for [source]; needed before drawing a look with bloom or halation. */
    fun prepareGlow(source: Int, width: Int, height: Int) {
        val scale = GLOW_LONG_EDGE / maxOf(width, height).toFloat()
        val w = (width * scale).toInt().coerceAtLeast(1)
        val h = (height * scale).toInt().coerceAtLeast(1)
        if (glowA?.width != w || glowA?.height != h) {
            glowA?.release()
            glowB?.release()
            glowA = Target(w, h)
            glowB = Target(w, h)
        }
        val a = glowA!!
        val b = glowB!!
        a.bind()
        highlights.use().apply {
            texture("source", 0, source)
            set("texel", 0.25f / w, 0.25f / h)
            draw()
        }
        blur.use()
        for (spread in floatArrayOf(1f, 2.2f)) {
            b.bind()
            blur.texture("source", 0, a.texture)
            blur.set("step_", spread / w, 0f)
            blur.draw()
            a.bind()
            blur.texture("source", 0, b.texture)
            blur.set("step_", 0f, spread / h)
            blur.draw()
        }
    }

    /**
     * Draws into whatever target is bound.
     *
     * @param crop maps the output onto [source].
     * @param glowCrop maps the whole picture onto the glow map.
     * @param region which part of the whole picture this draw covers.
     * @param aspect width / height of the whole picture.
     */
    fun draw(
        source: Int,
        development: Development,
        crop: FloatArray,
        aspect: Float,
        glowCrop: FloatArray = crop,
        region: Region = FULL,
        seed: Int = 0,
        cornerWidth: Float = 0f,
        cornerHeight: Float = 0f,
        cornerRadius: Float = 0f,
    ) {
        val look = development.look
        film.use().apply {
            texture("source", 0, source)
            texture("glow", 1, glowA?.texture ?: 0)
            texture("lut", 2, luts.get(look), GLES30.GL_TEXTURE_3D)
            set("crop", crop)
            set("glowCrop", glowCrop)
            set("region", region.left, region.top, region.width, region.height)
            set("aspect", aspect)
            set("amount", if (development.isPlain) 0f else development.amount)
            set("gain", 2f.pow(development.stops))
            set("grain", look.grain * development.grain)
            set("halation", if (glowA == null) 0f else look.halation)
            set("bloom", if (glowA == null) 0f else look.bloom)
            set("vignette", look.vignette)
            set("seed", (seed and 0xFFFF).toFloat())
            set("cornerSize", cornerWidth, cornerHeight)
            set("cornerRadius", cornerRadius)
            draw()
        }
    }

    fun release() {
        listOf(film, highlights, blur).forEach(Program::release)
        luts.release()
        glowA?.release()
        glowB?.release()
    }

    companion object {
        val FULL = Region()
        private const val GLOW_LONG_EDGE = 320f
    }
}

val FilmLook.hasGlow: Boolean get() = bloom > 0f || halation > 0f
