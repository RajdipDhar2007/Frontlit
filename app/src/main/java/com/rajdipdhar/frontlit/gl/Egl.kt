package com.rajdipdhar.frontlit.gl

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.view.Surface

/** Thrown when the GPU refuses to do something the app needs. */
class GlException(message: String) : RuntimeException(message)

/**
 * An OpenGL ES 3 context of its own, current on whichever thread uses it. Holds a 1x1 off-screen
 * surface so it can be current with no window attached.
 */
class Egl {
    private val display: EGLDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    private val config: EGLConfig
    private val context: EGLContext
    private val idle: EGLSurface

    init {
        if (!EGL14.eglInitialize(display, IntArray(1), 0, IntArray(1), 0)) fail("eglInitialize")
        val attributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
            EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val found = IntArray(1)
        EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, found, 0)
        config = configs[0].takeIf { found[0] > 0 } ?: fail("eglChooseConfig")
        context = EGL14.eglCreateContext(
            display, config, EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE), 0,
        )
        if (context == EGL14.EGL_NO_CONTEXT) fail("eglCreateContext")
        idle = EGL14.eglCreatePbufferSurface(
            display, config, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0,
        )
        makeIdleCurrent()
    }

    fun makeIdleCurrent() {
        if (!EGL14.eglMakeCurrent(display, idle, idle, context)) fail("eglMakeCurrent")
    }

    fun createWindow(surface: Surface): Window {
        val eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        if (eglSurface == null || eglSurface == EGL14.EGL_NO_SURFACE) fail("eglCreateWindowSurface")
        return Window(eglSurface)
    }

    fun release() {
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, idle)
        EGL14.eglDestroyContext(display, context)
        EGL14.eglReleaseThread()
    }

    private fun fail(step: String): Nothing =
        throw GlException("$step failed: 0x${Integer.toHexString(EGL14.eglGetError())}")

    inner class Window internal constructor(private val surface: EGLSurface) {
        fun makeCurrent(): Boolean = EGL14.eglMakeCurrent(display, surface, surface, context)

        /** False once the surface behind this window has gone away. */
        fun swap(): Boolean = EGL14.eglSwapBuffers(display, surface)

        fun setTime(ns: Long) {
            EGLExt.eglPresentationTimeANDROID(display, surface, ns)
        }

        fun release() {
            makeIdleCurrent()
            EGL14.eglDestroySurface(display, surface)
        }
    }

    private companion object {
        const val EGL_RECORDABLE_ANDROID = 0x3142
    }
}

fun checkGl(step: String) {
    val error = GLES30.glGetError()
    if (error != GLES30.GL_NO_ERROR) throw GlException("$step: GL error 0x${Integer.toHexString(error)}")
}
