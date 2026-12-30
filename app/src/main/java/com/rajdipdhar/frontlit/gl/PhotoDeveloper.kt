package com.rajdipdhar.frontlit.gl

import android.content.Context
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
import com.rajdipdhar.frontlit.camera.isoOf
import com.rajdipdhar.frontlit.face.FaceFilter
import com.rajdipdhar.frontlit.face.FaceFinder
import com.rajdipdhar.frontlit.portrait.PersonFinder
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
    val filter: FaceFilter? = null,
    /** Where moving filters were when the photo was taken; see [PreviewPipeline.filterTime]. */
    val filterTime: Float = 0f,
    /** The camera has already cleaned the picture up; doing it again would only cost detail. */
    val isFinished: Boolean = false,
    /** How strongly to blur the background, 0..1, or null to leave it alone. */
    val portrait: Float? = null,
)

/**
 * Develops photos at full resolution on their own GPU context, so the viewfinder keeps running
 * smoothly while a photo is being finished. Works tile by tile, which keeps memory low and avoids
 * the GPU's texture size limit.
 */
class PhotoDeveloper(private val context: Context) {
    private var finder: FaceFinder? = null
    private var faceRenderer: FaceRenderer? = null
    private var denoiser: Denoiser? = null
    private var merger: Merger? = null
    private var people: PersonFinder? = null
    private var portraitRenderer: PortraitRenderer? = null
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "frontlit-photo") }
    private val dispatcher = executor.asCoroutineDispatcher()
    private var egl: Egl? = null
    private lateinit var renderer: FilmRenderer
    private var tile: Target? = null
    private var pixels: ByteBuffer? = null

    /** Develops the best of [burst], photos of the same moment, made cleaner with the help of the others. */
    suspend fun develop(burst: List<ByteArray>, recipe: PhotoRecipe): Bitmap {
        if (burst.size == 1) return develop(burst.first(), recipe)
        val best = withContext(dispatcher) { bySharpness(burst) }
        val merged = withContext(dispatcher) {
            try {
                merge(best)
            } catch (e: OutOfMemoryError) {
                Log.w(TAG, "Not enough memory to merge", e)
                null
            } catch (e: GlException) {
                Log.w(TAG, "Could not merge", e)
                closeGpu()
                null
            }
        } ?: return develop(best.first(), recipe)
        return withContext(dispatcher) { start(merged, recipe, isoOf(best.first())) }
    }

    /** Sharpest first, without any that are clearly more blurred by movement than it. */
    private fun bySharpness(burst: List<ByteArray>): List<ByteArray> {
        val sharpness = burst.associateWith { jpeg ->
            val small = decode(jpeg, 4)
            Merger.grey(small).sharpness().also { small.recycle() }
        }
        val best = sharpness.values.max()
        return burst.sortedByDescending(sharpness::getValue).filter { sharpness.getValue(it) > best * 0.7f }
    }

    /** Returns null when merging would gain nothing or the photos are too large for it. */
    private fun merge(burst: List<ByteArray>): Bitmap? {
        if (burst.size < 2) return null
        var result = decode(burst.first(), 1)
        val noise = measure(result).at(isoOf(burst.first()))
        openGpu()
        val limit = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0]
        if (noise.severity <= 0f || maxOf(result.width, result.height) > limit || result.width * result.height > MERGE_PIXELS) {
            result.recycle()
            return null
        }
        val merger = merger ?: Merger().also { merger = it }
        val base = Merger.grey(result)
        burst.drop(1).forEachIndexed { index, jpeg ->
            val other = decode(jpeg, 1)
            if (other.width == result.width && other.height == result.height) {
                val grey = Merger.grey(other)
                // Exposure can creep between photos.
                val gain = (base.mean() / grey.mean().coerceAtLeast(1f)).coerceIn(0.8f, 1.25f)
                val shifts = Aligner.align(base, grey.times(gain))
                val next = merger.add(result, other, shifts, count = index + 2, gain, spread = noise.total / 255f)
                result.recycle()
                result = next
            }
            other.recycle()
        }
        return result
    }

    suspend fun develop(jpeg: ByteArray, recipe: PhotoRecipe): Bitmap = withContext(dispatcher) {
        try {
            start(decode(jpeg, 1), recipe, isoOf(jpeg))
        } catch (_: OutOfMemoryError) {
            // A slightly smaller photo is better than a lost one.
            start(decode(jpeg, 2), recipe, isoOf(jpeg))
        } catch (e: GlException) {
            // The system can take the GPU away from an app in the background; start again with a new one.
            Log.w(TAG, "Trying again on a fresh GPU context", e)
            closeGpu()
            start(decode(jpeg, 1), recipe, isoOf(jpeg))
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

    /** Cleans the picture if it needs it, then does everything else. */
    private fun start(source: Bitmap, recipe: PhotoRecipe, iso: Int): Bitmap {
        val noise = if (recipe.isFinished) Noise.none else measure(source).at(iso)
        if (noise.severity <= 0f) return finish(source, recipe)
        openGpu()
        val clean = try {
            (denoiser ?: Denoiser().also { denoiser = it }).clean(source, noise)
        } catch (e: GlException) {
            // A few GPUs cannot draw to the kind of texture this needs.
            Log.w(TAG, "Saving without cleaning up the noise", e)
            closeGpu()
            return finish(source, recipe)
        }
        source.recycle()
        // The photo has had enough speckle; a look should not put much of its own back.
        val film = recipe.development.copy(grain = recipe.development.grain * (1f - 0.75f * noise.severity))
        return finish(clean, recipe.copy(development = film))
    }

    private fun measure(source: Bitmap): Noise {
        val n = Noise.PATCH
        if (source.width < n || source.height < n) return Noise.none
        val patches = ArrayList<IntArray>()
        for (row in 0 until 5) for (column in 0 until 4) {
            val patch = IntArray(n * n)
            source.getPixels(patch, 0, n, (source.width - n) * column / 3, (source.height - n) * row / 4, n, n)
            patches += patch
        }
        return Noise.measure(patches)
    }

    private fun finish(taken: Bitmap, recipe: PhotoRecipe): Bitmap {
        val source = recipe.portrait?.takeIf { it > 0f }?.let { withPortrait(taken, recipe, it) } ?: taken
        val filter = recipe.filter ?: return develop(source, recipe)
        val filtered = withFilter(source, recipe, filter) ?: return develop(source, recipe)
        // Already upright and mirrored like the viewfinder.
        return develop(filtered, recipe.copy(rotationDegrees = 0, mirror = !recipe.mirror))
    }

    /** Puts [filter] on [source] and recycles it, or returns null with [source] untouched if there is no face. */
    private fun withFilter(source: Bitmap, recipe: PhotoRecipe, filter: FaceFilter): Bitmap? {
        openGpu()
        val sideways = recipe.rotationDegrees % 180 != 0
        val limit = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0].coerceAtMost(FILTER_LONG_EDGE)
        val shrink = minOf(1f, limit / maxOf(source.width, source.height).toFloat())
        val fullW = ((if (sideways) source.height else source.width) * shrink).roundToInt()
        val fullH = ((if (sideways) source.width else source.height) * shrink).roundToInt()

        val faces = try {
            val finder = finder ?: FaceFinder(context, live = false).also { finder = it }
            val scale = LOOK_LONG_EDGE / maxOf(source.width, source.height).toFloat()
            val turn = android.graphics.Matrix().apply {
                postScale(scale, scale)
                postRotate(recipe.rotationDegrees.toFloat())
                postScale(-1f, 1f)
            }
            val look = Bitmap.createBitmap(source, 0, 0, source.width, source.height, turn, true)
            finder.find(look).also { if (look !== source) look.recycle() }
        } catch (e: RuntimeException) {
            Log.e(TAG, "Saving without the face filter", e)
            emptyList()
        } catch (e: LinkageError) {
            Log.e(TAG, "Saving without the face filter", e)
            emptyList()
        }
        if (faces.isEmpty()) return null

        val input = if (shrink < 1f) source.scale((source.width * shrink).roundToInt(), (source.height * shrink).roundToInt()) else source
        val texture = newTexture()
        var target: Target? = null
        try {
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, input, 0)
            checkGl("upload photo")
            target = Target(fullW, fullH, hasDepth = true)
            val renderer = faceRenderer ?: FaceRenderer(context).also { faceRenderer = it }
            renderer.prepare(filter, wait = true)
            // From the mirrored picture with y up, to the camera's own pixels with the first row on top.
            val toSource = FloatArray(16)
            Matrix.multiplyMM(toSource, 0, turnBack(recipe.rotationDegrees), 0, Region(top = 1f, height = -1f).matrix(mirror = true), 0)
            val topFirst = FloatArray(16).also { Matrix.setIdentityM(it, 0); it[5] = -1f }
            renderer.draw(texture, toSource, target, filter, faces, recipe.filterTime, topFirst)

            if (input !== source) input.recycle()
            source.recycle()
            return read(fullW, fullH)
        } finally {
            target?.release()
            deleteTexture(texture)
        }
    }

    /** Copies the picture in the bound target, top row first. */
    private fun read(width: Int, height: Int): Bitmap {
        val out = createBitmap(width, height)
        val buffer = ByteBuffer.allocateDirect(width * STRIP * 4)
        val canvas = Canvas(out)
        val replace = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        for (y in 0 until height step STRIP) {
            val rows = minOf(STRIP, height - y)
            buffer.clear()
            GLES30.glReadPixels(0, y, width, rows, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, buffer)
            val strip = createBitmap(width, rows)
            strip.copyPixelsFromBuffer(buffer)
            canvas.drawBitmap(strip, 0f, y.toFloat(), replace)
            strip.recycle()
        }
        checkGl("read photo")
        return out
    }

    /**
     * Blurs the background of [source], still turned the way the camera delivered it, and recycles it.
     * Returns null with [source] untouched if there is nobody in it or this phone cannot do it.
     */
    private fun withPortrait(source: Bitmap, recipe: PhotoRecipe, strength: Float): Bitmap? {
        openGpu()
        val matte = try {
            val scale = MATTE_LONG_EDGE / maxOf(source.width, source.height).toFloat()
            // Shrunk on its own first: turning and shrinking at once would skip pixels and leave the edges rough.
            val small = source.scale((source.width * scale).roundToInt(), (source.height * scale).roundToInt())
            val turn = android.graphics.Matrix().apply { postRotate(recipe.rotationDegrees.toFloat()) }
            val upright = Bitmap.createBitmap(small, 0, 0, small.width, small.height, turn, true)
            (people ?: PersonFinder(context).also { people = it }).find(upright)
        } catch (e: RuntimeException) {
            Log.e(TAG, "Saving without the background blur", e)
            return null
        } catch (e: LinkageError) {
            Log.e(TAG, "Saving without the background blur", e)
            return null
        }
        if (!matte.hasPerson) return null

        val limit = IntArray(1).also { GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, it, 0) }[0].coerceAtMost(FILTER_LONG_EDGE)
        val shrink = minOf(1f, limit / maxOf(source.width, source.height).toFloat())
        val input = if (shrink < 1f) source.scale((source.width * shrink).roundToInt(), (source.height * shrink).roundToInt()) else source
        val texture = newTexture()
        var target: Target? = null
        try {
            GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, input, 0)
            checkGl("upload photo")
            target = Target(input.width, input.height)
            val renderer = portraitRenderer ?: PortraitRenderer().also { portraitRenderer = it }
            renderer.draw(texture, target, matte, turnBetween(recipe.rotationDegrees), strength, presence = 1f, samples = PHOTO_SAMPLES)
            target.bind()
            val out = read(input.width, input.height)
            source.recycle()
            return out
        } catch (e: GlException) {
            Log.e(TAG, "Saving without the background blur", e)
            return null
        } finally {
            if (input !== source) input.recycle()
            target?.release()
            deleteTexture(texture)
        }
    }

    private fun openGpu() {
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
    }

    /** Develops [source], which is recycled. */
    private fun develop(source: Bitmap, recipe: PhotoRecipe): Bitmap {
        openGpu()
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
        executor.execute {
            closeGpu()
            finder?.close()
            finder = null
            people?.close()
            people = null
        }
        executor.shutdown()
    }

    private fun closeGpu() {
        val open = egl ?: return
        egl = null
        // Losing the whole context frees everything that belongs to it.
        open.release()
        tile = null
        faceRenderer = null
        denoiser = null
        merger = null
        portraitRenderer = null
    }

    data class Crop(val left: Int, val top: Int, val width: Int, val height: Int)

    companion object {
        private const val TAG = "PhotoDeveloper"
        private const val TILE = 2048
        private const val STRIP = 512

        /** Three photos are in memory at once while merging, so there has to be a limit. */
        private const val MERGE_PIXELS = 17_000_000
        private const val LOOK_LONG_EDGE = 1024f

        /** Filters are drawn on the whole photo at once, so very large photos are brought down to this. */
        private const val MATTE_LONG_EDGE = 768
        private const val PHOTO_SAMPLES = 220

        /** From a point in the camera's picture to the same point once turned clockwise by [degrees]; both have the first row on top. */
        fun turnBetween(degrees: Int): FloatArray = FloatArray(16).also { m ->
            Matrix.setIdentityM(m, 0)
            Matrix.translateM(m, 0, 0.5f, 0.5f, 0f)
            Matrix.rotateM(m, 0, degrees.toFloat(), 0f, 0f, 1f)
            Matrix.translateM(m, 0, -0.5f, -0.5f, 0f)
        }

        private const val FILTER_LONG_EDGE = 6144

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
