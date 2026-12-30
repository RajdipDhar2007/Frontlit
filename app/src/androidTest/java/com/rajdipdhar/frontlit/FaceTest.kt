package com.rajdipdhar.frontlit

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.core.graphics.get
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rajdipdhar.frontlit.face.FaceFilters
import com.rajdipdhar.frontlit.face.FaceFinder
import com.rajdipdhar.frontlit.face.FaceMesh
import com.rajdipdhar.frontlit.film.FilmLooks
import com.rajdipdhar.frontlit.gl.Development
import com.rajdipdhar.frontlit.gl.PhotoDeveloper
import com.rajdipdhar.frontlit.gl.PhotoRecipe
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the real face tracker and filters on a painted portrait. */
@RunWith(AndroidJUnit4::class)
class FaceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val portrait: Bitmap = instrumentation.context.assets.open("portrait.jpg").use(BitmapFactory::decodeStream)
    private val plain = Development(FilmLooks.original)

    private fun jpeg(bitmap: Bitmap) = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it) }.toByteArray()

    private fun turned(bitmap: Bitmap, degrees: Float) =
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees) }, true)

    private fun difference(a: Bitmap, b: Bitmap): Double {
        assertEquals(a.width to a.height, b.width to b.height)
        var sum = 0.0
        var count = 0
        for (y in 0 until a.height step 7) for (x in 0 until a.width step 7) {
            val p = a[x, y]
            val q = b[x, y]
            for (shift in listOf(0, 8, 16)) sum += abs((p shr shift and 255) - (q shr shift and 255))
            count += 3
        }
        return sum / count
    }

    @Test fun theFaceIsWhereTheTrackerSaysInBothTwoAndThreeDimensions() {
        val finder = FaceFinder(context, live = false)
        val mesh = FaceMesh.get(context)
        for (turns in 0..3) {
            val face = finder.find(portrait, turns).single()
            for (i in listOf(1, 10, 152, 33, 263, 61, 291)) {
                val p = FloatArray(4)
                android.opengl.Matrix.multiplyMV(p, 0, face.view, 0, floatArrayOf(mesh.points[i * 3], mesh.points[i * 3 + 1], mesh.points[i * 3 + 2], 1f), 0)
                val off = hypot(p[0] / p[3] * 0.5f + 0.5f - face.x(i), p[1] / p[3] * 0.5f + 0.5f - face.y(i))
                assertTrue("turned $turns, landmark $i is off by $off", off < 0.045f)
            }
        }
        finder.close()
    }

    @Test fun everyFilterChangesThePhotoAndOnlyWhereItShould() = runBlocking {
        val developer = PhotoDeveloper(context)
        val source = jpeg(portrait)
        val recipe = PhotoRecipe(0, false, portrait.width / portrait.height.toFloat(), plain, filterTime = 7.3f)
        val without = developer.develop(source, recipe)
        val folder = File(context.externalCacheDir, "faces").apply { mkdirs() }
        for (filter in FaceFilters.all) {
            val out = developer.develop(source, recipe.copy(filter = filter))
            File(folder, "${filter.id}.jpg").outputStream().use { out.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            val change = difference(without, out)
            assertTrue("${filter.id} changed $change", change > 0.12)
            val corner = Bitmap.createBitmap(out, 0, out.height * 9 / 10, out.width / 10, out.height / 10)
            assertTrue(filter.id, difference(Bitmap.createBitmap(without, 0, out.height * 9 / 10, out.width / 10, out.height / 10), corner) < 2.5)
            out.recycle()
        }
        developer.release()
    }

    @Test fun aFilteredPhotoIsTheRightWayUpHoweverTheCameraDeliversIt() = runBlocking {
        val developer = PhotoDeveloper(context)
        val filter = FaceFilters.byId("kitten")
        val aspect = portrait.width / portrait.height.toFloat()
        val expected = developer.develop(jpeg(portrait), PhotoRecipe(0, false, aspect, plain, filter = filter))
        for (degrees in listOf(90, 180, 270)) {
            val out = developer.develop(jpeg(turned(portrait, -degrees.toFloat())), PhotoRecipe(degrees, false, aspect, plain, filter = filter))
            val change = difference(expected, out)
            assertTrue("$degrees: $change", change < 2.5)
        }
        developer.release()
    }

    @Test fun takingPhotosDoesNotDisturbTheLiveTracker() {
        val live = FaceFinder(context, live = true)
        var running = true
        var seen = 0
        val viewfinder = kotlin.concurrent.thread {
            while (running) if (live.find(portrait).size == 1) seen++
        }
        repeat(8) {
            val finder = FaceFinder(context, live = false)
            assertEquals(1, finder.find(portrait).size)
            finder.close()
        }
        running = false
        viewfinder.join()
        live.close()
        assertTrue("$seen", seen > 8)
    }

    @Test fun noLibraryHasBroughtInInternetAccess() {
        val info = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
        val asked = info.requestedPermissions.orEmpty().filter { it.startsWith("android.permission.") }.toSet()
        assertEquals(setOf("android.permission.CAMERA", "android.permission.WAKE_LOCK"), asked)
    }

    @Test fun aPhotoWithNoFaceIsSavedUnchanged() = runBlocking {
        val developer = PhotoDeveloper(context)
        val empty = Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.rgb(90, 110, 130)) }
        val recipe = PhotoRecipe(90, true, 0.75f, plain)
        assertEquals(0.0, difference(developer.develop(jpeg(empty), recipe), developer.develop(jpeg(empty), recipe.copy(filter = FaceFilters.all.first()))), 0.01)
        developer.release()
    }

    /** The background softens, the face does not, and it works however the camera's picture is turned. */
    @Test fun portraitBlursOnlyTheBackground() = kotlinx.coroutines.runBlocking {
        val instrumentation = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
        val painting = instrumentation.context.assets.open("portrait.jpg").use(android.graphics.BitmapFactory::decodeStream)
            .copy(android.graphics.Bitmap.Config.ARGB_8888, true)
        val w = painting.width
        val h = painting.height
        // The painting's background is plain, so give it stripes to lose.
        val stripes = android.graphics.Paint().apply { color = android.graphics.Color.rgb(200, 190, 120) }
        for (x in 0 until (w * 0.2f).toInt() step 24) android.graphics.Canvas(painting).drawRect(x.toFloat(), 0f, x + 12f, h * 0.45f, stripes)
        val developer = com.rajdipdhar.frontlit.gl.PhotoDeveloper(instrumentation.targetContext)
        fun detail(b: android.graphics.Bitmap, left: Float, top: Float): Double {
            var sum = 0.0
            for (y in 0 until 60) for (x in 0 until 60) {
                val px = (w * left).toInt() + x
                val py = (h * top).toInt() + y
                sum += kotlin.math.abs(android.graphics.Color.green(b.getPixel(px + 3, py)) - android.graphics.Color.green(b.getPixel(px, py)))
            }
            return sum / 3600
        }
        for (degrees in listOf(0, 90, 180, 270)) {
            val turned = android.graphics.Bitmap.createBitmap(painting, 0, 0, w, h, android.graphics.Matrix().apply { postRotate(-degrees.toFloat()) }, true)
            val jpeg = java.io.ByteArrayOutputStream().also { turned.compress(android.graphics.Bitmap.CompressFormat.JPEG, 98, it) }.toByteArray()
            suspend fun shot(blur: Float?) = developer.develop(
                jpeg,
                com.rajdipdhar.frontlit.gl.PhotoRecipe(
                    degrees, false, w / h.toFloat(), com.rajdipdhar.frontlit.gl.Development(com.rajdipdhar.frontlit.film.FilmLooks.original),
                    isFinished = true, portrait = blur,
                ),
            )
            val plain = shot(null)
            val soft = shot(0.3f)
            val softer = shot(1f)
            assertEquals(plain.width to plain.height, softer.width to softer.height)
            val back = listOf(plain, soft, softer).map { detail(it, 0.04f, 0.1f) }
            val eyes = listOf(plain, softer).map { detail(it, 0.4f, 0.36f) }
            println("CLIP portrait $degrees back $back eyes $eyes")
            assertTrue("$degrees: $back", back[1] < back[0] * 0.5 && back[2] <= back[1] + 0.3)
            assertTrue("$degrees: $eyes", eyes[1] > eyes[0] * 0.95)
        }
        developer.release()
    }
}
