package com.rajdipdhar.frontlit.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.opengl.GLES30
import android.opengl.GLUtils
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Averages photos taken one after another. Noise is different in each and cancels out, while everything
 * real is the same in all of them and stays sharp. Whatever moved is taken from the first photo alone.
 */
class Merger {
    private val blend = Program(Shaders.QUAD, BLEND)
    private val tile = Target(TILE, TILE)
    private val pixels = ByteBuffer.allocateDirect(TILE * TILE * 4)

    /**
     * Returns [base] with [other] averaged in, as photo number [count]. Neither is changed.
     * [gain] matches the brightness of [other] to [base]; [spread] is the noise in one photo, as a share of full brightness.
     */
    fun add(base: Bitmap, other: Bitmap, shifts: Shifts, count: Int, gain: Float, spread: Float): Bitmap {
        val out = createBitmap(base.width, base.height)
        val canvas = Canvas(out)
        val replace = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        val baseTexture = upload(base)
        val otherTexture = upload(other)
        val shiftTexture = newTexture()
        try {
            val field = ByteBuffer.allocateDirect(shifts.x.size * 8).order(ByteOrder.nativeOrder()).asFloatBuffer()
            // Found on half-size copies.
            for (i in shifts.x.indices) field.put(shifts.x[i] * 2f / base.width).put(shifts.y[i] * 2f / base.height)
            field.position(0)
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RG16F, shifts.columns, shifts.rows, 0, GLES30.GL_RG, GLES30.GL_FLOAT, field,
            )
            checkGl("upload shifts")
            for (y in 0 until base.height step TILE) for (x in 0 until base.width step TILE) {
                val w = minOf(TILE, base.width - x)
                val h = minOf(TILE, base.height - y)
                tile.bind()
                GLES30.glViewport(0, 0, w, h)
                blend.use().apply {
                    texture("base", 0, baseTexture)
                    texture("other", 1, otherTexture)
                    texture("shifts", 2, shiftTexture)
                    set("corner", x, y)
                    // The size of the grid of blocks in the photo; the last ones may hang over its edge.
                    set("grid", shifts.columns * Aligner.BLOCK * 2f, shifts.rows * Aligner.BLOCK * 2f)
                    set("share", 1f / count)
                    set("gain", gain)
                    set("spread", spread.coerceAtLeast(0.008f))
                    draw()
                }
                pixels.clear()
                GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
                checkGl("merge photos")
                val done = createBitmap(w, h)
                done.copyPixelsFromBuffer(pixels)
                canvas.drawBitmap(done, x.toFloat(), y.toFloat(), replace)
                done.recycle()
            }
        } finally {
            listOf(baseTexture, otherTexture, shiftTexture).forEach(::deleteTexture)
        }
        return out
    }

    private fun upload(picture: Bitmap): Int = newTexture().also {
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, picture, 0)
        checkGl("upload photo to merge")
    }

    fun release() {
        blend.release()
        tile.release()
    }

    companion object {
        private const val TILE = 2048

        /** A grey copy of [picture] at half its size. */
        fun grey(picture: Bitmap): Grey {
            val w = picture.width / 2
            val h = picture.height / 2
            val small = picture.scale(w, h)
            val colors = IntArray(w * h)
            small.getPixels(colors, 0, w, 0, 0, w, h)
            small.recycle()
            return Grey(w, h, FloatArray(colors.size) {
                val c = colors[it]
                (c shr 16 and 255) * 0.299f + (c shr 8 and 255) * 0.587f + (c and 255) * 0.114f
            })
        }

        private const val BLEND = """#version 300 es
precision highp float;
out vec4 color;
uniform sampler2D base;
uniform sampler2D other;
uniform sampler2D shifts;
uniform ivec2 corner;
uniform vec2 grid;
uniform float share;
uniform float gain;
uniform float spread;
void main() {
    vec2 size = vec2(textureSize(base, 0));
    vec2 p = gl_FragCoord.xy + vec2(corner);
    vec2 moved = texture(shifts, p / grid).rg;
    vec2 here = p / size;
    vec2 there = here + moved;
    vec3 a = texture(base, here).rgb;
    vec3 b = min(texture(other, there).rgb * gain, 1.0);

    // Compare a patch rather than a pixel, so that noise does not pass for movement.
    vec3 gap = vec3(0.0);
    for (int y = -2; y <= 2; y++) for (int x = -2; x <= 2; x++) {
        vec2 d = vec2(x, y) * 1.5 / size;
        gap += texture(base, here + d).rgb - min(texture(other, there + d).rgb * gain, 1.0);
    }
    gap = abs(gap) / 25.0;
    float worst = max(gap.r, max(gap.g, gap.b));
    float trust = 1.0 - smoothstep(spread * 0.7, spread * 1.5, worst);
    if (any(lessThan(there, vec2(0.0))) || any(greaterThan(there, vec2(1.0)))) trust = 0.0;
    color = vec4(mix(a, b, share * trust), 1.0);
}"""
    }
}
