package com.rajdipdhar.frontlit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaMetadataRetriever
import android.opengl.GLES30
import android.opengl.GLUtils
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rajdipdhar.frontlit.film.FilmLook
import com.rajdipdhar.frontlit.film.FilmLooks
import com.rajdipdhar.frontlit.gl.Development
import com.rajdipdhar.frontlit.gl.Egl
import com.rajdipdhar.frontlit.gl.FilmRenderer
import com.rajdipdhar.frontlit.gl.MotionInterpolator
import com.rajdipdhar.frontlit.gl.PhotoDeveloper
import com.rajdipdhar.frontlit.gl.PhotoRecipe
import com.rajdipdhar.frontlit.gl.Region
import com.rajdipdhar.frontlit.gl.Target
import com.rajdipdhar.frontlit.gl.bindWindow
import com.rajdipdhar.frontlit.gl.newTexture
import com.rajdipdhar.frontlit.video.ClipEncoder
import com.rajdipdhar.frontlit.video.SlowMotion
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GpuTest {
    private val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    private fun jpeg(bitmap: Bitmap) = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 100, it) }.toByteArray()

    /** Red top left, green top right, blue bottom left, white bottom right. */
    private fun corners(w: Int, h: Int) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        val p = Paint()
        fun quad(x: Int, y: Int, color: Int) {
            p.color = color
            c.drawRect(x * w / 2f, y * h / 2f, (x + 1) * w / 2f, (y + 1) * h / 2f, p)
        }
        quad(0, 0, Color.RED); quad(1, 0, Color.GREEN); quad(0, 1, Color.BLUE); quad(1, 1, Color.WHITE)
    }

    private fun name(c: Int) = when {
        Color.red(c) > 200 && Color.green(c) > 200 -> 'W'
        Color.red(c) > 200 -> 'R'
        Color.green(c) > 200 -> 'G'
        Color.blue(c) > 200 -> 'B'
        else -> '?'
    }

    private fun read(b: Bitmap): String {
        val x = b.width / 8
        val y = b.height / 8
        return "${name(b.getPixel(x, y))}${name(b.getPixel(b.width - x, y))}${name(b.getPixel(x, b.height - y))}${name(b.getPixel(b.width - x, b.height - y))}"
    }

    @Test fun photosAreTurnedMirroredAndCroppedCorrectly() = runBlocking {
        val developer = PhotoDeveloper()
        val source = jpeg(corners(800, 600))
        val plain = Development(FilmLooks.original)
        // Corners read top left, top right, bottom left, bottom right.
        val expected = mapOf(0 to "RGBW", 90 to "BRWG", 180 to "WBGR", 270 to "GWRB")
        for ((turn, upright) in expected) for (mirror in listOf(false, true)) for (aspect in listOf(0.75f, 0.5625f, 1f)) {
            val out = developer.develop(source, PhotoRecipe(turn, mirror, aspect, plain))
            val want = if (mirror) "${upright[1]}${upright[0]}${upright[3]}${upright[2]}" else upright
            assertEquals("$turn $mirror $aspect", want, read(out))
            assertEquals("$turn", turn % 180 != 0 && aspect != 1f, out.height > out.width)
            assertEquals(aspect, minOf(out.width, out.height) / maxOf(out.width, out.height).toFloat(), 0.01f)
        }
        developer.release()
    }

    @Test fun largePhotosKeepEveryPixelAndShowNoSeams() = runBlocking {
        val w = 4000
        val h = 3000
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val row = IntArray(w)
        for (y in 0 until h) {
            for (x in 0 until w) row[x] = Color.rgb(x * 255 / w, y * 255 / h, (x + y) * 255 / (w + h))
            source.setPixels(row, 0, w, 0, y, w, 1)
        }
        val bytes = jpeg(source)
        val developer = PhotoDeveloper()
        val out = developer.develop(bytes, PhotoRecipe(0, false, 0.75f, Development(FilmLooks.original)))
        assertEquals(w to h, out.width to out.height)
        for (y in 5 until h step 97) for (x in 5 until w step 89) {
            val a = source.getPixel(x, y)
            val b = out.getPixel(x, y)
            assertTrue("$x,$y", abs(Color.red(a) - Color.red(b)) <= 3 && abs(Color.green(a) - Color.green(b)) <= 3 && abs(Color.blue(a) - Color.blue(b)) <= 6)
        }
        // A look with every effect but grain must stay smooth across tile edges at 2048.
        val look = FilmLooks.byId("instant").copy(id = "seam", grain = 0f)
        val soft = developer.develop(bytes, PhotoRecipe(0, true, 0.75f, Development(look)))
        for (y in 100 until h - 100 step 211) for (c in listOf<(Int) -> Int>(Color::red, Color::green, Color::blue)) {
            assertTrue("seam at row $y", abs(c(soft.getPixel(2047, y)) - c(soft.getPixel(2048, y))) <= 4)
        }
        developer.release()
    }

    @Test fun everyLookDevelopsWithoutError() = runBlocking {
        val developer = PhotoDeveloper()
        val source = jpeg(corners(640, 480))
        for (look in FilmLooks.all) for (amount in listOf(0f, 0.5f, 1f)) {
            val out = developer.develop(source, PhotoRecipe(270, true, 0.75f, Development(look, amount), seed = 7))
            assertEquals(480 to 640, out.width to out.height)
        }
        developer.release()
    }

    // Motion

    private fun texture(w: Int, h: Int, shiftX: Float, shiftY: Float): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
        val c = Canvas(it)
        c.drawColor(Color.rgb(90, 110, 120))
        c.translate(shiftX, shiftY)
        val r = java.util.Random(4)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(420) {
            p.color = Color.rgb(r.nextInt(256), r.nextInt(256), r.nextInt(256))
            c.drawCircle(r.nextFloat() * (w + 200) - 100, r.nextFloat() * (h + 200) - 100, 6f + r.nextFloat() * 34, p)
        }
    }

    private fun upload(b: Bitmap): Int = newTexture().also { GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, b, 0) }

    private fun psnr(a: Bitmap, b: Bitmap, margin: Int = 80): Double {
        var sum = 0.0
        var n = 0
        for (y in margin until a.height - margin step 3) for (x in margin until a.width - margin step 3) {
            val p = a.getPixel(x, y)
            val q = b.getPixel(x, y)
            for (d in intArrayOf(Color.red(p) - Color.red(q), Color.green(p) - Color.green(q), Color.blue(p) - Color.blue(q))) sum += d * d
            n += 3
        }
        return 10 * log10(255.0 * 255.0 / (sum / n).coerceAtLeast(1e-6))
    }

    private fun Target.read(): Bitmap {
        bind()
        val data = ByteBuffer.allocateDirect(width * height * 4)
        GLES30.glReadPixels(0, 0, width, height, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, data)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(data) }
    }

    @Test fun inBetweenFramesFollowTheMotion() {
        val w = 720
        val h = 1280
        val egl = Egl()
        val interpolator = MotionInterpolator(w, h)
        val target = Target(w, h)
        for ((dx, dy) in listOf(0f to 0f, 6f to -4f, 24f to 10f, -52f to 30f)) {
            val a = upload(texture(w, h, 0f, 0f))
            val b = upload(texture(w, h, dx, dy))
            interpolator.setFrames(a, b)
            for (t in listOf(0.25f, 0.5f, 0.75f)) {
                interpolator.draw(a, b, t, target)
                val truth = texture(w, h, dx * t, dy * t)
                val moved = psnr(truth, target.read())
                val dissolve = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    val c = Canvas(it)
                    c.drawBitmap(texture(w, h, 0f, 0f), 0f, 0f, null)
                    c.drawBitmap(texture(w, h, dx, dy), 0f, 0f, Paint().apply { alpha = (t * 255).toInt() })
                }
                val plain = psnr(truth, dissolve)
                println("MOTION dx=$dx dy=$dy t=$t moved=%.1f dissolve=%.1f".format(moved, plain))
                if (dx != 0f) assertTrue("$dx,$dy at $t: $moved vs dissolve $plain", moved > 24 && moved > plain + 4) else assertTrue("still: $moved", moved > 45)
            }
        }
        interpolator.release()
        egl.release()
    }

    // Clips

    private fun film(file: File, w: Int, h: Int, fps: Int, frames: Int, turn: Int = 0) {
        val encoder = ClipEncoder(file, w, h, fps, turn)
        val egl = Egl()
        val window = egl.createWindow(encoder.inputSurface)
        val renderer = FilmRenderer()
        for (i in 0 until frames) {
            window.makeCurrent()
            val t = upload(texture(w, h, i * 5f, 0f))
            bindWindow(w, h)
            renderer.draw(t, Development(FilmLooks.original), Region().matrix(), w / h.toFloat())
            window.setTime(i * 1_000_000_000L / fps)
            window.swap()
            GLES30.glDeleteTextures(1, intArrayOf(t), 0)
        }
        renderer.release()
        window.release()
        egl.release()
        assertTrue(encoder.finish())
    }

    private data class Facts(val frames: Int, val durationMs: Long, val rotation: Int, val largestGapUs: Long)

    private fun facts(file: File): Facts {
        val extractor = MediaExtractor().apply { setDataSource(file.path); selectTrack(0) }
        val times = ArrayList<Long>()
        while (extractor.sampleTime >= 0) {
            times += extractor.sampleTime
            extractor.advance()
        }
        extractor.release()
        times.sort()
        val duration = MediaMetadataRetriever().use {
            it.setDataSource(file.path)
            it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        }
        return Facts(times.size, duration, SlowMotion.rotationOf(file), times.zipWithNext { a, b -> b - a }.max())
    }

    private fun firstFrame(file: File): Bitmap = MediaMetadataRetriever().use {
        it.setDataSource(file.path)
        it.getFrameAtTime(0)!!.copy(Bitmap.Config.ARGB_8888, false)
    }

    @Test fun slowMotionInventsTheMissingFrames() {
        val source = File(cache, "s1.mp4")
        val out = File(cache, "o1.mp4")
        film(source, 720, 1280, 30, 20, turn = 90)
        var progress = 0f
        SlowMotion.create(source, out, 4, needsNewFrames = true, grain = 0.3f) { progress = it }
        val f = facts(out)
        println("CLIP $f")
        assertEquals(19 * 4 + 1, f.frames)
        assertTrue("$f", f.largestGapUs < 34_000)
        assertEquals(90, f.rotation)
        // Turned once, not twice: the first picture is the same way up as the one that was filmed.
        assertTrue(psnr(firstFrame(source), firstFrame(out)) > 20)
        assertTrue(progress > 0.9f)
    }

    @Test fun slowMotionStretchesWhenThereAreEnoughFrames() {
        val source = File(cache, "s2.mp4")
        val out = File(cache, "o2.mp4")
        film(source, 720, 1280, 60, 30, turn = 270)
        SlowMotion.create(source, out, 2, needsNewFrames = false, grain = 0f)
        val f = facts(out)
        println("CLIP $f")
        assertEquals(30, f.frames)
        assertTrue("$f", f.durationMs in 960..1040)
        assertEquals(270, f.rotation)
    }

    @Test fun aBrokenClipIsReportedNotPlayed() {
        val broken = File(cache, "broken.mp4").apply { writeBytes(ByteArray(5000) { 7 }) }
        assertTrue(!SlowMotion.isPlayable(broken))
    }

    @Test fun grainIsVisibleButDoesNotShiftBrightness() = runBlocking {
        val grey = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(120, 120, 120)) }
        val developer = PhotoDeveloper()
        val out = developer.develop(jpeg(grey), PhotoRecipe(0, false, 0.75f, Development(FilmLook("g", 0, grain = 0.7f))))
        val values = (0 until 40_000).map { Color.green(out.getPixel(it % 1200, 100 + it / 1200)) }
        val mean = values.average()
        val spread = kotlin.math.sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
        println("GRAIN mean=$mean spread=$spread")
        assertEquals(120.0, mean, 2.0)
        assertTrue("$spread", spread in 3.0..14.0)
        developer.release()
    }
}
