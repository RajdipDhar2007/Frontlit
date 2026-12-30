package com.rajdipdhar.frontlit.gl

import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import androidx.camera.core.SurfaceRequest
import androidx.core.graphics.createBitmap
import com.rajdipdhar.frontlit.face.FaceFilter
import com.rajdipdhar.frontlit.film.FilmLook
import com.rajdipdhar.frontlit.film.FilmLooks
import com.rajdipdhar.frontlit.video.ClipEncoder
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Where the viewfinder sits inside the display surface, in pixels, and its corner radius. */
data class Viewfinder(val left: Float, val top: Float, val width: Float, val height: Float, val radius: Float)

/**
 * Takes camera frames, develops them live, and shows them. While recording it also feeds the same
 * frames to a [ClipEncoder]. Everything GL happens on one thread; public methods can be called from
 * any thread.
 */
class PreviewPipeline(private val context: Context) {
    private val thread = HandlerThread("frontlit-gl", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)

    private var egl: Egl? = null
    private lateinit var renderer: FilmRenderer
    private lateinit var copy: Program
    private val faceStage = FaceStage(context)
    private val portraitStage = PortraitStage(context)
    private var window: Egl.Window? = null
    private var windowWidth = 0
    private var windowHeight = 0

    private class Feed(val texture: SurfaceTexture, val textureId: Int, val width: Int, val height: Int) {
        var info: SurfaceRequest.TransformationInfo? = null
    }

    private var feed: Feed? = null
    private var frame: Target? = null
    private var frameAspect = 0f
    private val textureMatrix = FloatArray(16)

    private class Recording(
        val encoder: ClipEncoder,
        val window: Egl.Window,
        val development: Development,
        val mirrored: Boolean,
    ) {
        var firstNs = -1L
    }

    private var recording: Recording? = null

    @Volatile private var development = Development(FilmLooks.original)
    @Volatile private var filter: FaceFilter? = null
    @Volatile private var portrait: Float? = null

    /** Clockwise quarter turns from upright to how the phone is held; faces are only found the right way up. */
    @Volatile var heldTurns = 0

    /** Seconds on the clock that moving filters follow, so a photo catches them where the viewfinder shows them. */
    val filterTime: Float get() = faceStage.time

    @Volatile private var viewfinder: Viewfinder? = null

    /** How the screen is turned; the camera describes its frames relative to this. */
    @Volatile var displayRotation = Surface.ROTATION_0

    /** True when the upright picture is wider than it is tall, as on a tablet held sideways. */
    @Volatile var isLandscape = false
        private set

    @Volatile private var redrawQueued = false
    @Volatile private var swatchesWanted = false
    private var swatchTarget: Target? = null
    private var swatchBuffer = 0
    private var swatchPending = false
    private var lastSwatchAt = 0L
    private var frameCount = 0

    private val _liveFeed = MutableStateFlow(0)

    /** Goes up by one each time a new camera starts delivering pictures; 0 while there is none. */
    val liveFeed: StateFlow<Int> = _liveFeed.asStateFlow()

    private val _swatches = MutableStateFlow<Bitmap?>(null)

    /** All looks applied to the current view, side by side in [FilmLooks.all] order. */
    val swatches: StateFlow<Bitmap?> = _swatches.asStateFlow()

    private val _searching = MutableStateFlow(false)

    /** True when a face filter or portrait is on but there is nobody in view. */
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    /** Called if the GPU cannot run the pipeline at all. */
    @Volatile var onFatal: ((Throwable) -> Unit)? = null

    private fun onGl(block: () -> Unit) {
        handler.post {
            try {
                if (egl == null) {
                    egl = Egl()
                    renderer = FilmRenderer()
                    copy = Program(Shaders.QUAD, Shaders.COPY_EXTERNAL)
                }
                block()
            } catch (e: GlException) {
                Log.e(TAG, "GL failure", e)
                onFatal?.invoke(e)
            }
        }
    }

    fun setDevelopment(value: Development) {
        if (value == development) return
        development = value
        redraw()
    }

    /** How strongly to blur the background, 0..1, or null to leave it alone. */
    fun setPortrait(strength: Float?) {
        portrait = strength
    }

    fun setFilter(value: FaceFilter?) {
        filter = value
    }

    fun setViewfinder(value: Viewfinder) {
        if (value == viewfinder) return
        viewfinder = value
        redraw()
    }

    fun setSwatchesWanted(wanted: Boolean) {
        swatchesWanted = wanted
    }

    fun attachWindow(surface: Surface, width: Int, height: Int) = onGl {
        window?.release()
        window = egl!!.createWindow(surface)
        windowWidth = width
        windowHeight = height
        show()
    }

    fun resizeWindow(width: Int, height: Int) = onGl {
        windowWidth = width
        windowHeight = height
        show()
    }

    /** Returns only once the surface is no longer in use, as `surfaceDestroyed` requires. */
    fun detachWindow() {
        val done = CountDownLatch(1)
        val queued = handler.post {
            window?.release()
            window = null
            done.countDown()
        }
        if (queued) done.await(1, TimeUnit.SECONDS)
    }

    /** Gives the camera somewhere to put its frames. */
    fun connect(request: SurfaceRequest) = onGl {
        closeFeed()
        val id = newCameraTexture()
        val texture = SurfaceTexture(id)
        val size = request.resolution
        texture.setDefaultBufferSize(size.width, size.height)
        val next = Feed(texture, id, size.width, size.height)
        feed = next
        val surface = Surface(texture)
        request.setTransformationInfoListener(handler::post) { next.info = it }
        texture.setOnFrameAvailableListener({ onFrame(next) }, handler)
        request.provideSurface(surface, handler::post) {
            surface.release()
            texture.release()
            deleteTexture(id)
            if (feed === next) feed = null
        }
    }

    private fun closeFeed() {
        // CameraX releases the old texture through its own callback once the camera lets go of it.
        feed?.texture?.setOnFrameAvailableListener(null)
        feed = null
        frameCount = 0
        faceStage.forget()
        portraitStage.forget()
    }

    private fun onFrame(source: Feed) {
        try {
            if (source !== feed) return
            egl?.makeIdleCurrent()
            source.texture.updateTexImage()
            val info = source.info ?: return
            source.texture.getTransformMatrix(textureMatrix)
            val captured = source.texture.timestamp
            val active = filter
            // A filter needs to know where the face was, so its picture is shown one frame later.
            val now = if (active == null) {
                faceStage.rest()
                take(source, info, frameFor(source, info, withDepth = false), captured)
            } else {
                val raw = faceStage.next(source, info)
                val taken = take(source, info, raw, captured)
                faceStage.compose(raw, taken, active, frameFor(source, info, withDepth = true), heldTurns)
            }
            _searching.value = faceStage.isSearching || portraitStage.isSearching
            // The first frames of a new session are often still settling, so they are not announced.
            if (++frameCount == WARM_UP_FRAMES) _liveFeed.value++
            recording?.let { record(it, now) }
            show()
            if (swatchesWanted) updateSwatches()
        } catch (e: GlException) {
            Log.e(TAG, "Frame dropped", e)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Frame arrived after its source closed", e)
        }
    }

    /** Puts the camera's frame, or in portrait the finished one before it, into [into]. Returns its time. */
    private fun take(source: Feed, info: SurfaceRequest.TransformationInfo, into: Target, captured: Long): Long {
        val strength = portrait
        if (strength == null) {
            portraitStage.rest()
            copyUpright(source, info, into)
            return captured
        }
        copyUpright(source, info, portraitStage.next(into.width, into.height))
        return portraitStage.compose(captured, strength, into, heldTurns)
    }

    private fun FaceStage.next(source: Feed, info: SurfaceRequest.TransformationInfo): Target {
        val sideways = info.rotationDegrees % 180 != 0
        return next(if (sideways) source.height else source.width, if (sideways) source.width else source.height)
    }

    /** The picture everything downstream uses, at the size of the upright camera frame. */
    private fun frameFor(source: Feed, info: SurfaceRequest.TransformationInfo, withDepth: Boolean): Target {
        val sideways = info.rotationDegrees % 180 != 0
        val w = if (sideways) source.height else source.width
        val h = if (sideways) source.width else source.height
        frameAspect = w / h.toFloat()
        isLandscape = w > h
        frame?.takeIf { it.width == w && it.height == h && it.hasDepth == withDepth }?.let { return it }
        frame?.release()
        return Target(w, h, hasDepth = withDepth).also { frame = it }
    }

    private fun copyUpright(source: Feed, info: SurfaceRequest.TransformationInfo, into: Target) {
        val turn = FloatArray(16)
        Matrix.setIdentityM(turn, 0)
        Matrix.translateM(turn, 0, 0.5f, 0.5f, 0f)
        if (info.hasCameraTransform()) {
            // The camera already turned the picture for the device's natural orientation.
            Matrix.rotateM(turn, 0, -90f * displayRotation, 0f, 0f, 1f)
        } else {
            Matrix.rotateM(turn, 0, info.rotationDegrees.toFloat(), 0f, 0f, 1f)
            Matrix.scaleM(turn, 0, -1f, 1f, 1f)
        }
        Matrix.translateM(turn, 0, -0.5f, -0.5f, 0f)
        val matrix = FloatArray(16)
        Matrix.multiplyMM(matrix, 0, textureMatrix, 0, turn, 0)

        into.bind()
        copy.use().apply {
            texture("source", 0, source.textureId, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
            set("matrix", matrix)
            draw()
        }
    }

    private fun redraw() {
        if (redrawQueued) return
        redrawQueued = true
        onGl {
            redrawQueued = false
            show()
        }
    }

    private fun show() {
        val window = window ?: return
        val view = viewfinder ?: return
        if (!window.makeCurrent()) return
        bindWindow(windowWidth, windowHeight)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        val picture = frame
        if (picture != null && view.width >= 1f && view.height >= 1f) {
            val current = development
            if (!current.isPlain && current.look.hasGlow) {
                renderer.prepareGlow(picture.texture, picture.width, picture.height)
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(
                view.left.toInt(), (windowHeight - view.top - view.height).toInt(),
                view.width.toInt(), view.height.toInt(),
            )
            val aspect = view.width / view.height
            renderer.draw(
                picture.texture, current, Region.centered(frameAspect, aspect).matrix(), aspect,
                seed = frameCount, cornerWidth = view.width, cornerHeight = view.height, cornerRadius = view.radius,
            )
        }
        window.swap()
        egl?.makeIdleCurrent()
    }

    // Recording

    /**
     * Starts writing frames to [encoder]. The look is fixed for the whole clip. [mirrored] keeps the
     * clip the way the viewfinder shows it.
     */
    fun startRecording(encoder: ClipEncoder, look: Development, mirrored: Boolean, onFailed: () -> Unit) = onGl {
        try {
            recording = Recording(encoder, egl!!.createWindow(encoder.inputSurface), look, mirrored)
        } catch (e: GlException) {
            Log.e(TAG, "Recording could not start", e)
            onFailed()
        }
    }

    /** Runs [then] on the GL thread after the last frame has been handed to the encoder. */
    fun stopRecording(then: () -> Unit) {
        val queued = handler.post {
            recording?.window?.release()
            recording = null
            then()
        }
        // The app is closing and has already let go of the encoder.
        if (!queued) then()
    }

    private fun record(target: Recording, timestampNs: Long) {
        val picture = frame ?: return
        if (!target.window.makeCurrent()) return
        if (target.firstNs < 0) target.firstNs = timestampNs
        val look = target.development
        if (!look.isPlain && look.look.hasGlow) renderer.prepareGlow(picture.texture, picture.width, picture.height)
        bindWindow(target.encoder.width, target.encoder.height)
        val aspect = target.encoder.width / target.encoder.height.toFloat()
        renderer.draw(
            picture.texture, look,
            Region.centered(frameAspect, aspect).matrix(mirror = !target.mirrored), aspect, seed = frameCount,
        )
        target.window.setTime(timestampNs - target.firstNs)
        target.window.swap()
    }

    // Look swatches

    private fun updateSwatches() {
        val picture = frame ?: return
        val looks: List<FilmLook> = FilmLooks.all
        val width = SWATCH_WIDTH * looks.size
        val bytes = width * SWATCH_HEIGHT * 4
        if (swatchPending) {
            // Collected a frame after it was requested, so the GPU never has to be waited for.
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, swatchBuffer)
            val mapped = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, bytes, GLES30.GL_MAP_READ_BIT)
            if (mapped is ByteBuffer) {
                val bitmap = createBitmap(width, SWATCH_HEIGHT)
                bitmap.copyPixelsFromBuffer(mapped)
                _swatches.value = bitmap
            }
            GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
            swatchPending = false
            return
        }
        val now = System.nanoTime()
        if (now - lastSwatchAt < SWATCH_INTERVAL_NS) return
        lastSwatchAt = now
        val target = swatchTarget ?: Target(width, SWATCH_HEIGHT).also {
            swatchTarget = it
            val id = IntArray(1)
            GLES30.glGenBuffers(1, id, 0)
            swatchBuffer = id[0]
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, swatchBuffer)
            GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, bytes, null, GLES30.GL_STREAM_READ)
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        }
        renderer.prepareGlow(picture.texture, picture.width, picture.height)
        target.bind()
        val aspect = SWATCH_WIDTH / SWATCH_HEIGHT.toFloat()
        val fit = Region.centered(frameAspect, aspect)
        // Zoomed in on the middle, where the face is, and flipped so rows read out top first.
        val zoom = 0.72f
        val crop = Region(
            fit.left + fit.width * (1 - zoom) / 2, fit.top + fit.height * (1 + zoom) / 2,
            fit.width * zoom, -fit.height * zoom,
        ).matrix()
        looks.forEachIndexed { i, look ->
            GLES30.glViewport(i * SWATCH_WIDTH, 0, SWATCH_WIDTH, SWATCH_HEIGHT)
            renderer.draw(picture.texture, Development(look, grain = 0f), crop, aspect)
        }
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, swatchBuffer)
        GLES30.glReadPixels(0, 0, width, SWATCH_HEIGHT, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, 0)
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0)
        swatchPending = true
    }

    fun release() {
        handler.post {
            recording?.window?.release()
            recording = null
            window?.release()
            window = null
            closeFeed()
            frame?.release()
            swatchTarget?.release()
            faceStage.release()
            portraitStage.release()
            if (egl != null) {
                renderer.release()
                copy.release()
                egl?.release()
            }
            egl = null
            thread.quitSafely()
        }
    }

    companion object {
        const val SWATCH_WIDTH = 120
        const val SWATCH_HEIGHT = 150
        private const val SWATCH_INTERVAL_NS = 160_000_000L
        private const val WARM_UP_FRAMES = 3
        private const val TAG = "PreviewPipeline"
    }
}
