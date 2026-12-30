package com.rajdipdhar.frontlit.gl

import android.opengl.GLES30
import com.rajdipdhar.frontlit.portrait.Matte
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Blurs what is behind people the way a wide lens does. The live view and saved photos share it. */
class PortraitRenderer {
    private val shrink = Program(Shaders.QUAD, SHRINK)
    private val disc = Program(Shaders.QUAD, DISC)
    private val fill = Program(Shaders.QUAD, FILL)
    private val compose = Program(Shaders.QUAD, COMPOSE)
    private var a: Target? = null
    private var b: Target? = null
    private var matteTexture = 0
    private var shown: Matte? = null

    /**
     * Draws [source] into [into] with its background blurred.
     *
     * @param toMatte maps [source] coordinates onto the matte.
     * @param strength how far out of focus, 0..1.
     * @param presence 0..1, to fade the effect in and out.
     * @param samples more look smoother and take longer.
     */
    fun draw(
        source: Int, into: Target, matte: Matte, toMatte: FloatArray, strength: Float, presence: Float, samples: Int,
    ) {
        upload(matte)
        val scale = BLUR_LONG_EDGE / maxOf(into.width, into.height).toFloat()
        val w = (into.width * scale).roundToInt()
        val h = (into.height * scale).roundToInt()
        if (a?.width != w || a?.height != h) {
            a?.release()
            b?.release()
            a = Target(w, h, GLES30.GL_RGBA16F)
            b = Target(w, h, GLES30.GL_RGBA16F)
        }
        val a = a!!
        val b = b!!
        a.bind()
        shrink.use().apply {
            texture("source", 0, source)
            texture("matte", 1, matteTexture)
            set("toMatte", toMatte)
            set("texel", 0.25f / w, 0.25f / h)
            draw()
        }
        val radius = strength * WIDEST
        b.bind()
        disc.use().apply {
            texture("source", 0, a.texture)
            set("reach", radius / w, radius / h)
            set("samples", samples)
            draw()
        }
        // The samples leave small gaps between them; a much smaller blur closes those.
        val gap = radius * 1.3f / sqrt(samples.toFloat())
        a.bind()
        fill.use().apply {
            texture("source", 0, b.texture)
            set("reach", gap / w, gap / h)
            draw()
        }
        into.bind()
        compose.use().apply {
            texture("source", 0, source)
            texture("matte", 1, matteTexture)
            texture("blurred", 2, a.texture)
            set("toMatte", toMatte)
            // The blurred copy is small, so the weakest settings blend in some of the sharp picture.
            set("effect", presence * (strength / 0.12f).coerceAtMost(1f))
            draw()
        }
        checkGl("portrait")
    }

    private fun upload(matte: Matte) {
        if (matte === shown) return
        if (matteTexture == 0) matteTexture = newTexture()
        val data = ByteBuffer.allocateDirect(matte.weights.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        data.put(matte.weights).position(0)
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, matteTexture)
        GLES30.glTexImage2D(
            GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F, matte.width, matte.height, 0, GLES30.GL_RGBA, GLES30.GL_FLOAT, data,
        )
        checkGl("upload matte")
        shown = matte
    }

    fun release() {
        listOf(shrink, disc, fill, compose).forEach(Program::release)
        a?.release()
        b?.release()
        if (matteTexture != 0) deleteTexture(matteTexture)
    }

    private companion object {
        const val BLUR_LONG_EDGE = 768

        /** Blur radius at full strength, on the small copy. */
        const val WIDEST = 34f

        const val MATTE = """
uniform sampler2D matte;
uniform mat4 toMatte;
float person(vec3 c, vec2 at) {
    vec4 w = texture(matte, (toMatte * vec4(at, 0.0, 1.0)).xy);
    return smoothstep(0.15, 0.85, dot(w.rgb, c) + w.a);
}
"""

        // People are left out of the blur, or they would glow into the background around them. Light is
        // added up in linear terms, which is what makes bright spots open into discs.
        const val SHRINK = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform vec2 texel;
$MATTE
void main() {
    vec4 sum = vec4(0.0);
    for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
        vec2 at = uv + (vec2(x, y) - 1.5) * texel;
        vec3 c = texture(source, at).rgb;
        float back = 1.0 - person(c, at);
        float weight = back * back + 1e-4;
        sum += vec4(pow(c, vec3(2.2)) * weight, weight);
    }
    color = sum / 16.0;
}"""

        const val DISC = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform vec2 reach;
uniform int samples;
void main() {
    vec4 sum = vec4(0.0);
    for (int i = 0; i < samples; i++) {
        float r = sqrt((float(i) + 0.5) / float(samples));
        float angle = float(i) * 2.39996323;
        sum += texture(source, uv + vec2(cos(angle), sin(angle)) * r * reach);
    }
    color = sum / float(samples);
}"""

        const val FILL = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform vec2 reach;
void main() {
    vec4 sum = texture(source, uv);
    for (int i = 0; i < 8; i++) {
        float angle = float(i) * 0.78539816;
        sum += texture(source, uv + vec2(cos(angle), sin(angle)) * reach * (i % 2 == 0 ? 1.0 : 0.55));
    }
    color = sum / 9.0;
}"""

        const val COMPOSE = """#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D source;
uniform sampler2D blurred;
uniform float effect;
$MATTE
void main() {
    vec3 c = texture(source, uv).rgb;
    vec4 b = texture(blurred, uv);
    vec3 back = pow(b.rgb / max(b.a, 1e-6), vec3(1.0 / 2.2));
    color = vec4(mix(c, back, (1.0 - person(c, uv)) * effect), 1.0);
}"""
    }
}
