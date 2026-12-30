package com.rajdipdhar.frontlit.gl

import android.opengl.GLES11Ext
import android.opengl.GLES30
import com.rajdipdhar.frontlit.film.FilmLook
import com.rajdipdhar.frontlit.film.LutBaker
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/** A compiled vertex and fragment shader pair with cached uniform locations. */
class Program(vertex: String, fragment: String) {
    private val id: Int = GLES30.glCreateProgram()
    private val locations = HashMap<String, Int>()

    init {
        val shaders = listOf(compile(GLES30.GL_VERTEX_SHADER, vertex), compile(GLES30.GL_FRAGMENT_SHADER, fragment))
        shaders.forEach { GLES30.glAttachShader(id, it) }
        GLES30.glLinkProgram(id)
        val status = IntArray(1)
        GLES30.glGetProgramiv(id, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) throw GlException("Link failed: ${GLES30.glGetProgramInfoLog(id)}")
        shaders.forEach(GLES30::glDeleteShader)
    }

    fun use(): Program = apply { GLES30.glUseProgram(id) }

    private fun at(name: String) = locations.getOrPut(name) { GLES30.glGetUniformLocation(id, name) }

    fun set(name: String, x: Float) = GLES30.glUniform1f(at(name), x)
    fun set(name: String, x: Float, y: Float) = GLES30.glUniform2f(at(name), x, y)
    fun set(name: String, x: Float, y: Float, z: Float, w: Float) = GLES30.glUniform4f(at(name), x, y, z, w)
    fun set(name: String, x: Int) = GLES30.glUniform1i(at(name), x)
    fun set(name: String, x: Int, y: Int) = GLES30.glUniform2i(at(name), x, y)
    fun setAll(name: String, fours: FloatArray) = GLES30.glUniform4fv(at(name), fours.size / 4, fours, 0)
    fun set(name: String, matrix: FloatArray) = GLES30.glUniformMatrix4fv(at(name), 1, false, matrix, 0)

    fun texture(name: String, unit: Int, texture: Int, target: Int = GLES30.GL_TEXTURE_2D) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + unit)
        GLES30.glBindTexture(target, texture)
        GLES30.glUniform1i(at(name), unit)
    }

    /** Draws a full-target quad; the vertex shader makes the corners from the vertex index. */
    fun draw() = GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)

    fun release() = GLES30.glDeleteProgram(id)

    private fun compile(type: Int, source: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, source)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) throw GlException("Compile failed: ${GLES30.glGetShaderInfoLog(shader)}")
        return shader
    }
}

fun newTexture(target: Int = GLES30.GL_TEXTURE_2D, filter: Int = GLES30.GL_LINEAR): Int {
    val id = IntArray(1)
    GLES30.glGenTextures(1, id, 0)
    GLES30.glBindTexture(target, id[0])
    GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MIN_FILTER, filter)
    GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_MAG_FILTER, filter)
    GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
    GLES30.glTexParameteri(target, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
    return id[0]
}

fun newCameraTexture(): Int = newTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)

fun deleteTexture(id: Int) = GLES30.glDeleteTextures(1, intArrayOf(id), 0)

/** An off-screen picture that can be drawn into and then sampled. */
class Target(val width: Int, val height: Int, internalFormat: Int = GLES30.GL_RGBA8, val hasDepth: Boolean = false) {
    val texture: Int = newTexture()
    private val framebuffer: Int
    private val depth = IntArray(1)

    init {
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, internalFormat, width, height)
        val id = IntArray(1)
        GLES30.glGenFramebuffers(1, id, 0)
        framebuffer = id[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, texture, 0,
        )
        if (hasDepth) {
            GLES30.glGenRenderbuffers(1, depth, 0)
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, depth[0])
            GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, width, height)
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, depth[0])
        }
        val status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            release()
            throw GlException("Framebuffer ${width}x$height incomplete: 0x${Integer.toHexString(status)}")
        }
    }

    fun bind() {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer)
        GLES30.glViewport(0, 0, width, height)
    }

    fun release() {
        GLES30.glDeleteFramebuffers(1, intArrayOf(framebuffer), 0)
        if (hasDepth) GLES30.glDeleteRenderbuffers(1, depth, 0)
        deleteTexture(texture)
    }
}

fun bindWindow(width: Int, height: Int) {
    GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
    GLES30.glViewport(0, 0, width, height)
}

/** Lookup tables on the GPU, uploaded the first time each look is used in this context. */
class LutTextures(private val bake: (FilmLook) -> FloatArray = BakedLuts::get) {
    private val textures = HashMap<String, Int>()

    fun get(look: FilmLook): Int = textures.getOrPut(look.id) {
        val size = LutBaker.SIZE
        val table = bake(look)
        val data: FloatBuffer = ByteBuffer.allocateDirect(table.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        data.put(table).position(0)
        val id = newTexture(GLES30.GL_TEXTURE_3D)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_3D, GLES30.GL_TEXTURE_WRAP_R, GLES30.GL_CLAMP_TO_EDGE)
        // Half floats: an 8-bit table would show as banding in smooth skin and sky.
        GLES30.glTexImage3D(
            GLES30.GL_TEXTURE_3D, 0, GLES30.GL_RGB16F, size, size, size, 0,
            GLES30.GL_RGB, GLES30.GL_FLOAT, data,
        )
        checkGl("upload ${look.id}")
        id
    }

    fun release() {
        textures.values.forEach(::deleteTexture)
        textures.clear()
    }
}

/** Baked tables shared by every GL context in the process. */
object BakedLuts {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, FloatArray>()

    fun get(look: FilmLook): FloatArray = cache.getOrPut(look.id) { LutBaker.bake(look) }
}
