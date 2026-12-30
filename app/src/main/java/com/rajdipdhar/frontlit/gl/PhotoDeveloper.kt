package com.rajdipdhar.frontlit.gl

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

/** Everything needed to turn a raw camera JPEG into the finished picture. */
data class PhotoRecipe(
    /** Clockwise turn that makes the camera's picture upright. */
    val rotationDegrees: Int,
    val mirror: Boolean,
    /** Shape of the finished photo as short edge / long edge. */
    val aspect: Float,
    val development: Development,
    val seed: Int = 0,
)

/**
 * Develops photos at full resolution on their own GPU context, so the viewfinder keeps running
 * smoothly while a photo is being finished. Works tile by tile, which keeps memory low and avoids
 * the GPU's texture size limit.
 */
class PhotoDeveloper {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "frontlit-photo") }
    private val dispatcher = executor.asCoroutineDispatcher()
    private var egl: Egl? = null
    private lateinit var renderer: FilmRenderer
    private var tile: Target? = null
    private var pixels: ByteBuffer? = null

    suspend fun develop(jpeg: ByteArray, recipe: PhotoRecipe): Bitmap = withContext(dispatcher) {
        try {
            develop(decode(jpeg, 1), recipe)
        } catch (_: OutOfMemoryError) {
            // A slightly smaller photo is better than a lost one.
            develop(decode(jpeg, 2), recipe)
        } catch (e: GlException) {
            // The system can take the GPU away from an app in the background; start again with a new one.
            Log.w("PhotoDeveloper", "Trying again on a fresh GPU context", e)
            closeGpu()
            develop(decode(jpeg, 1), recipe)
        }
    }

    private fun decode(jpeg: ByteArray, sample: Int): Bitmap {
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPreferredColorSpace = ColorSpace.get(ColorSpace.Named.SRGB)
        }
        return BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, options)
            ?: throw GlException("The camera returned a picture that could not be read")
    }

    /** Develops [source], which is recycled. */
    private fun develop(source: Bitmap, recipe: PhotoRecipe): Bitmap {
        if (egl == null) {
            val opened = Egl()
            try {
                renderer = FilmRenderer()
                tile = Target(TILE, TILE)
            } catch (e: GlException) {
                opened.release()
                throw e
            }
            egl = opened
            if (pixels == null) pixels = ByteBuffer.allocateDirect(TILE * TILE * 4)
        }
        val sideways = recipe.rotationDegrees % 180 != 0
        val uprightW = if (sideways) source.height else source.width
        val uprightH = if (sideways) source.width else source.height
        val frame = cropFor(uprightW, uprightH, recipe.aspect)
        val out = createBitmap(frame.width, frame.height)

        // From the finished picture (top row first) back to the camera's own pixels.
        val toSource = FloatArray(16)
        val cropRegion = Region(
            frame.left / uprightW.toFloat(), frame.top / uprightH.toFloat(),
            frame.width / uprightW.toFloat(), frame.height / uprightH.toFloat(),
        )
        Matrix.multiplyMM(toSource, 0, turnBack(recipe.rotationDegrees), 0, cropRegion.matrix(recipe.mirror), 0)
        val withinTile = FloatArray(16)
        Matrix.multiplyMM(withinTile, 0, turnBack(recipe.rotationDegrees), 0, Region().matrix(recipe.mirror), 0)

        val development = recipe.development
        val glows = !development.isPlain && development.look.hasGlow
        if (glows) {
            val scale = 640f / maxOf(source.width, source.height)
            val small = source.scale(
                (source.width * scale).roundToInt().coerceAtLeast(1), (source.height * scale).roundToInt().coerceAtLeast(1),
            )
            val id = newTexture()
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, small, 0)
            renderer.prepareGlow(id, small.width, small.height)
            deleteTexture(id)
            if (small !== source) small.recycle()
        }

        val canvas = Canvas(out)
        val replace = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        val target = tile!!
        val buffer = pixels!!
        val aspect = frame.width / frame.height.toFloat()
        val texture = newTexture(filter = GLES30.GL_NEAREST)
        try {
            for (y in 0 until frame.height step TILE) for (x in 0 until frame.width step TILE) {
                val w = minOf(TILE, frame.width - x)
                val h = minOf(TILE, frame.height - y)
                val part = sourceRect(toSource, x, y, w, h, frame, source)
                val piece = Bitmap.createBitmap(source, part[0], part[1], part[2], part[3])
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture)
                GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, piece, 0)
                if (piece !== source) piece.recycle()

                target.bind()
                GLES30.glViewport(0, 0, w, h)
                renderer.draw(
                    texture, development, withinTile, aspect, glowCrop = toSource,
                    region = Region(
                        x / frame.width.toFloat(), y / frame.height.toFloat(),
                        w / frame.width.toFloat(), h / frame.height.toFloat(),
                    ),
                    seed = recipe.seed,
                )
                buffer.clear()
                GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer)
                checkGl("develop photo")
                val done = createBitmap(w, h)
                done.copyPixelsFromBuffer(buffer)
                canvas.drawBitmap(done, x.toFloat(), y.toFloat(), replace)
                done.recycle()
            }
        } finally {
            deleteTexture(texture)
            source.recycle()
        }
        return out
    }

    private fun sourceRect(
        matrix: FloatArray, x: Int, y: Int, w: Int, h: Int, frame: Crop, source: Bitmap,
    ): IntArray {
        fun map(px: Int, py: Int): Pair<Int, Int> {
            val v = floatArrayOf(px / frame.width.toFloat(), py / frame.height.toFloat(), 0f, 1f)
            val r = FloatArray(4)
            Matrix.multiplyMV(r, 0, matrix, 0, v, 0)
            return (r[0] * source.width).roundToInt() to (r[1] * source.height).roundToInt()
        }
        val (x0, y0) = map(x, y)
        val (x1, y1) = map(x + w, y + h)
        return intArrayOf(minOf(x0, x1), minOf(y0, y1), kotlin.math.abs(x1 - x0), kotlin.math.abs(y1 - y0))
    }

    fun release() {
        executor.execute(::closeGpu)
        executor.shutdown()
    }

    private fun closeGpu() {
        val open = egl ?: return
        egl = null
        // Losing the whole context frees everything that belongs to it.
        open.release()
        tile = null
    }

    data class Crop(val left: Int, val top: Int, val width: Int, val height: Int)

    companion object {
        private const val TILE = 2048

        /** The largest centred crop with the given short / long edge ratio, keeping the orientation. */
        fun cropFor(width: Int, height: Int, aspect: Float): Crop {
            val short = minOf(width, height)
            val long = maxOf(width, height)
            var s = short
            var l = (short / aspect).roundToInt()
            // A pixel of rounding is not worth cropping for.
            if (kotlin.math.abs(l - long) <= 2) return Crop(0, 0, width, height)
            if (l > long) {
                l = long
                s = (long * aspect).roundToInt()
            }
            s -= s % 2
            l -= l % 2
            val w = if (width <= height) s else l
            val h = if (width <= height) l else s
            return Crop((width - w) / 2, (height - h) / 2, w, h)
        }

        /** Maps an upright picture back onto one that still needs turning clockwise by [degrees]. */
        private fun turnBack(degrees: Int): FloatArray = FloatArray(16).also { m ->
            Matrix.setIdentityM(m, 0)
            Matrix.translateM(m, 0, 0.5f, 0.5f, 0f)
            Matrix.rotateM(m, 0, -degrees.toFloat(), 0f, 0f, 1f)
            Matrix.translateM(m, 0, -0.5f, -0.5f, 0f)
        }
    }
}
