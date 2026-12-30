package com.rajdipdhar.frontlit.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.opengl.GLES30
import android.opengl.GLUtils
import androidx.core.graphics.createBitmap
import java.nio.ByteBuffer

/**
 * Cleans the speckle out of photos taken in dim light, before a look can exaggerate it.
 *
 * The picture is split into five layers from fine to coarse. In each, places where the detail is no
 * stronger than the camera's own noise are faded out, and places with real detail are left alone. How
 * strong the noise is gets measured from the photo itself, so a clean photo is not touched at all.
 */
class Denoiser {
    private val copy = Program(Shaders.QUAD, DenoiseShaders.SPLIT)
    private val blur = Program(Shaders.QUAD, DenoiseShaders.BLUR)
    private val energy = Program(Shaders.QUAD, DenoiseShaders.ENERGY)
    private val keep = Program(Shaders.QUAD, DenoiseShaders.KEEP)
    private val join = Program(Shaders.QUAD, DenoiseShaders.JOIN)
    private val layers = List(6) { Target(SIZE, SIZE, GLES30.GL_RGBA16F) }
    private val result = Target(SIZE, SIZE)
    private val pixels = ByteBuffer.allocateDirect(SIZE * SIZE * 4)

    /** Returns a clean copy of [source], which is left as it is. */
    fun clean(source: Bitmap, noise: Noise): Bitmap {
        val out = createBitmap(source.width, source.height)
        val canvas = Canvas(out)
        val replace = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        val texture = newTexture(filter = GLES30.GL_NEAREST)
        val inner = SIZE - 2 * MARGIN
        try {
            for (y in 0 until source.height step inner) for (x in 0 until source.width step inner) {
                // Every tile is read with a margin, so that no seam can show where two meet.
                val left = (x - MARGIN).coerceAtLeast(0)
                val top = (y - MARGIN).coerceAtLeast(0)
                val w = minOf(source.width, x + inner + MARGIN) - left
                val h = minOf(source.height, y + inner + MARGIN) - top
                val piece = Bitmap.createBitmap(source, left, top, w, h)
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, piece, 0)
                if (piece !== source) piece.recycle()
                cleanTile(texture, w, h, noise)

                pixels.clear()
                GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, pixels)
                checkGl("clean photo")
                val done = createBitmap(w, h)
                done.copyPixelsFromBuffer(pixels)
                val wide = minOf(inner, source.width - x)
                val high = minOf(inner, source.height - y)
                val from = android.graphics.Rect(x - left, y - top, x - left + wide, y - top + high)
                canvas.drawBitmap(done, from, android.graphics.Rect(x, y, x + wide, y + high), replace)
                done.recycle()
            }
        } finally {
            deleteTexture(texture)
        }
        return out
    }

    private fun cleanTile(texture: Int, w: Int, h: Int, noise: Noise) {
        var (current, coarse) = layers
        val spare = layers[2]
        val power = layers[3]
        var sum = layers[4]
        var nextSum = layers[5]
        pass(copy, current, w, h) { texture("source", 0, texture) }
        sum.bind()
        GLES30.glClearColor(0f, 0f, 0f, 0f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        for (level in 0 until Noise.LEVELS) {
            val step = 1 shl level
            pass(blur, spare, w, h) { texture("source", 0, current.texture); set("stride", step, 0) }
            pass(blur, coarse, w, h) { texture("source", 0, spare.texture); set("stride", 0, step) }
            pass(energy, power, w, h) {
                texture("fine", 0, current.texture)
                texture("coarse", 1, coarse.texture)
                set("stride", step, 0)
            }
            pass(keep, nextSum, w, h) {
                texture("fine", 0, current.texture)
                texture("coarse", 1, coarse.texture)
                texture("power", 2, power.texture)
                texture("sum", 3, sum.texture)
                set("stride", 0, step)
                set("limit", noise.lightLimit(level), noise.colorLimit(level))
                set("leave", LEFT_IN.getOrElse(level) { 0f })
            }
            sum = nextSum.also { nextSum = sum }
            current = coarse.also { coarse = current }
        }
        pass(join, result, w, h) {
            texture("sum", 0, sum.texture)
            texture("rest", 1, current.texture)
        }
    }

    private fun pass(program: Program, into: Target, w: Int, h: Int, setUp: Program.() -> Unit) {
        into.bind()
        GLES30.glViewport(0, 0, w, h)
        program.use().apply {
            set("last", w - 1, h - 1)
            setUp()
            draw()
        }
    }

    fun release() {
        listOf(copy, blur, energy, keep, join).forEach(Program::release)
        layers.forEach(Target::release)
        result.release()
    }

    private companion object {
        const val SIZE = 1536

        /** As far as the coarsest layer can see. */
        const val MARGIN = 112

        /** A trace of fine noise stays, because skin with none at all looks painted. */
        val LEFT_IN = floatArrayOf(0.22f, 0.12f)
    }
}

private object DenoiseShaders {
    /** Brightness and colour are treated apart: eyes forgive speckle in the first far more than in the second. */
    const val SPLIT = """#version 300 es
precision highp float;
out vec4 color;
uniform sampler2D source;
uniform ivec2 last;
void main() {
    vec3 c = texelFetch(source, min(ivec2(gl_FragCoord.xy), last), 0).rgb;
    float y = dot(c, vec3(0.299, 0.587, 0.114));
    color = vec4(y, (c.b - y) * 0.564, (c.r - y) * 0.713, 1.0);
}"""

    private const val MIRROR = """
ivec2 inside(ivec2 p) { p = abs(p); return clamp(last - abs(last - p), ivec2(0), last); }
"""

    const val BLUR = """#version 300 es
precision highp float;
out vec4 color;
uniform sampler2D source;
uniform ivec2 stride;
uniform ivec2 last;
$MIRROR
vec3 at(int i) { return texelFetch(source, inside(ivec2(gl_FragCoord.xy) + stride * i), 0).rgb; }
void main() {
    color = vec4(at(0) * 0.375 + (at(-1) + at(1)) * 0.25 + (at(-2) + at(2)) * 0.0625, 1.0);
}"""

    /** Scaled up, because squares of small numbers do not survive in half precision. */
    const val ENERGY = """#version 300 es
precision highp float;
out vec4 color;
uniform sampler2D fine;
uniform sampler2D coarse;
uniform ivec2 stride;
uniform ivec2 last;
$MIRROR
void main() {
    vec3 sum = vec3(0.0);
    for (int i = -3; i <= 3; i++) {
        ivec2 p = inside(ivec2(gl_FragCoord.xy) + stride * i);
        vec3 d = (texelFetch(fine, p, 0).rgb - texelFetch(coarse, p, 0).rgb) * 32.0;
        sum += d * d;
    }
    color = vec4(sum / 7.0, 1.0);
}"""

    const val KEEP = """#version 300 es
precision highp float;
out vec4 color;
uniform sampler2D fine;
uniform sampler2D coarse;
uniform sampler2D power;
uniform sampler2D sum;
uniform ivec2 stride;
uniform ivec2 last;
uniform vec2 limit;
uniform float leave;
$MIRROR
void main() {
    ivec2 here = ivec2(gl_FragCoord.xy);
    vec3 strength = vec3(0.0);
    for (int i = -3; i <= 3; i++) strength += texelFetch(power, inside(here + stride * i), 0).rgb;
    strength /= 7.0;
    vec3 gain = clamp((strength - limit.xyy) / (strength + 1e-5), 0.0, 1.0);
    gain.x = max(gain.x, leave);
    vec3 d = texelFetch(fine, here, 0).rgb - texelFetch(coarse, here, 0).rgb;
    color = vec4(texelFetch(sum, here, 0).rgb + d * gain, 1.0);
}"""

    const val JOIN = """#version 300 es
precision highp float;
out vec4 color;
uniform sampler2D sum;
uniform sampler2D rest;
uniform ivec2 last;
void main() {
    ivec2 here = min(ivec2(gl_FragCoord.xy), last);
    vec3 c = texelFetch(sum, here, 0).rgb + texelFetch(rest, here, 0).rgb;
    float r = c.x + c.z / 0.713;
    float b = c.x + c.y / 0.564;
    color = vec4(clamp(vec3(r, (c.x - 0.299 * r - 0.114 * b) / 0.587, b), 0.0, 1.0), 1.0);
}"""
}
