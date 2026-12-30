package com.rajdipdhar.frontlit

import android.content.Intent
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.rajdipdhar.frontlit.capture.ShotPlan
import com.rajdipdhar.frontlit.data.FlashMode
import com.rajdipdhar.frontlit.data.MediaLibrary
import com.rajdipdhar.frontlit.data.Settings
import com.rajdipdhar.frontlit.data.SettingsStore
import com.rajdipdhar.frontlit.data.Shape
import com.rajdipdhar.frontlit.data.Shot
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the app the way a person would, with a real camera, and checks what lands in the gallery. */
@RunWith(AndroidJUnit4::class)
class AppTest {
    @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.CAMERA)

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val library = MediaLibrary(context)
    private var before = emptySet<android.net.Uri>()

    private fun launch(settings: Settings) {
        // The app has one settings store per process, so it is changed through the running app.
        runBlocking { (context.applicationContext as FrontlitApp).settings.save(settings) }
        before = runBlocking { library.load() }.mapTo(HashSet()) { it.uri }
        context.startActivity(
            context.packageManager.getLaunchIntentForPackage(context.packageName)!!
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        assertNotNull("camera did not start", device.wait(Until.findObject(By.desc("Viewfinder")), 15_000))
        SystemClock.sleep(600)
    }

    private fun added(): List<Shot> = runBlocking { library.load() }.filter { it.uri !in before }

    private fun waitForShots(count: Int, timeoutMs: Long): List<Shot> {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (added().size < count && SystemClock.elapsedRealtime() < end) SystemClock.sleep(150)
        return added()
    }

    private fun press(label: String) = device.wait(Until.findObject(By.desc(label)), 5_000).click()

    @After fun tidy() {
        runBlocking { library.delete(added().map { it.uri }) }
        device.pressHome()
        SystemClock.sleep(400)
    }

    private fun size(shot: Shot): Pair<Int, Int> {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(shot.uri).use { BitmapFactory.decodeStream(it, null, o) }
        return o.outWidth to o.outHeight
    }

    @Test fun aSinglePhotoIsSavedWithItsDetails() {
        launch(Settings())
        press("Take photo")
        val shot = waitForShots(1, 15_000).single()
        val (w, h) = size(shot)
        assertEquals(0.75f, w / h.toFloat(), 0.01f)
        context.contentResolver.openInputStream(shot.uri)!!.use {
            val exif = ExifInterface(it)
            assertEquals("Frontlit", exif.getAttribute(ExifInterface.TAG_SOFTWARE))
            assertNotNull(exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
            assertEquals(1, exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 0))
        }
    }

    @Test fun aSeriesWithAFaceFilterIsSaved() {
        launch(Settings(plan = ShotPlan(3, 1, 0), filterId = "puppy", lookId = "honey"))
        press("Looks and face filters")
        press("Close looks")
        SystemClock.sleep(1_500)
        press("Start photo series")
        assertEquals(3, waitForShots(3, 25_000).size)
        assertNotNull("still running", device.wait(Until.findObject(By.desc("Start photo series")), 5_000))
    }

    @Test fun aSeriesTakesExactlyTheAskedPhotosOnTheBeat() {
        launch(Settings(plan = ShotPlan(4, 2, 2), lookId = "matinee", shape = Shape.Square))
        press("Start photo series")
        val shots = waitForShots(4, 25_000).sortedBy { it.takenAt }
        SystemClock.sleep(2_500)
        assertEquals("no extra photos", 4, added().size)
        val gaps = shots.zipWithNext { a, b -> b.takenAt - a.takenAt }
        assertTrue("$gaps", gaps.all { it in 1_850..2_400 })
        for (shot in shots) size(shot).let { (w, h) -> assertEquals(w, h) }
    }

    @Test fun theScreenFlashLightsAndClears() {
        launch(Settings(plan = ShotPlan(2, 3, 1), flash = FlashMode.On, shape = Shape.Tall))
        press("Start photo series")
        val shots = waitForShots(2, 30_000)
        assertEquals(2, shots.size)
        val (w, h) = size(shots[0])
        assertEquals(9 / 16f, w / h.toFloat(), 0.01f)
        assertNotNull("controls return after the flash", device.wait(Until.findObject(By.desc("Settings")), 5_000))
    }

    @Test fun portraitPhotosAreSavedAndTheModeSwitchesBothWays() {
        launch(Settings(blur = 0.8f))
        fun choose(mode: String) = device.wait(Until.findObject(By.text(mode)), 5_000).click()
        choose("Portrait")
        SystemClock.sleep(1_500)
        press("Take photo")
        assertEquals(1, waitForShots(1, 20_000).size)
        choose("Slow motion")
        assertNotNull(device.wait(Until.findObject(By.desc("Record slow motion")), 5_000))
        SystemClock.sleep(1_500)
        choose("Portrait")
        SystemClock.sleep(2_500)
        press("Take photo")
        assertEquals(2, waitForShots(2, 20_000).size)
    }

    @Test fun aFlashSeriesKeepsItsBeat() {
        launch(Settings(plan = ShotPlan(4, 3, 1), flash = FlashMode.On))
        press("Start photo series")
        val shots = waitForShots(4, 40_000).sortedBy { it.takenAt }
        assertEquals(4, shots.size)
        // Some phones only keep whole seconds, so look at the series as a whole.
        val total = shots.last().takenAt - shots.first().takenAt
        println("CLIP beat $total")
        assertTrue("$total", total in 8_900..10_100)
    }

    @Test fun stoppingASeriesKeepsWhatWasTaken() {
        launch(Settings(plan = ShotPlan(50, 1, 0)))
        press("Start photo series")
        waitForShots(2, 20_000)
        press("Stop")
        assertNotNull(device.wait(Until.findObject(By.desc("Start photo series")), 5_000))
        SystemClock.sleep(2_500)
        val kept = added().size
        SystemClock.sleep(2_500)
        assertTrue("$kept", kept in 2..12)
        assertEquals("nothing more after stopping", kept, added().size)
    }

    @Test fun leavingTheAppEndsASeriesCleanly() {
        launch(Settings(plan = ShotPlan(50, 1, 0)))
        press("Start photo series")
        waitForShots(1, 15_000)
        device.pressHome()
        SystemClock.sleep(3_000)
        val kept = added().size
        SystemClock.sleep(2_500)
        assertEquals(kept, added().size)
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName))
        assertNotNull(device.wait(Until.findObject(By.desc("Start photo series")), 10_000))
    }

    @Test fun slowMotionIsSlowerThanItWasFilmed() {
        launch(Settings(slowdown = 4, lookId = "neon"))
        device.findObject(By.text("Slow motion")).click()
        val record = device.wait(Until.findObject(By.desc("Record slow motion")), 8_000)
        SystemClock.sleep(2_500)
        record.click()
        SystemClock.sleep(2_000)
        press("Stop")
        val clip = waitForShots(1, 60_000).single()
        assertTrue(clip.isVideo)
        MediaMetadataRetriever().use {
            it.setDataSource(context, clip.uri)
            val ms = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            val frames = it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toInt()
            println("APPCLIP $ms ms, $frames frames")
            assertTrue("$ms", ms in 6_000..16_000)
            assertEquals("smooth 30 fps", 30.0, frames * 1000.0 / ms, 1.5)
        }
    }

    /** Android rebuilds the screen when the text size or language changes. */
    @Test fun thePictureComesBackWhenTheScreenIsRebuilt() {
        launch(Settings())
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single().recreate()
        }
        SystemClock.sleep(2_500)
        // This is only on screen while the live picture is uncovered.
        assertNotNull(device.wait(Until.findObject(By.desc("Viewfinder")), 5_000))
        press("Take photo")
        assertEquals(1, waitForShots(1, 15_000).size)
    }

    @Test fun aPhotoCanBeOpenedAndZoomed() {
        launch(Settings())
        press("Take photo")
        waitForShots(1, 15_000)
        press("Open gallery")
        device.wait(Until.findObject(By.descStartsWith("Photo taken")), 5_000).click()
        assertNotNull(device.wait(Until.findObject(By.descStartsWith("Photo taken").pkg(context.packageName)), 5_000))
        SystemClock.sleep(800)
        device.findObject(By.descStartsWith("Photo taken")).pinchOpen(0.6f)
        SystemClock.sleep(1_500)
        device.takeScreenshot(java.io.File(context.externalCacheDir, "zoomed.png"))
        press("Back")
        press("Back")
        assertNotNull(device.wait(Until.findObject(By.desc("Take photo")), 5_000))
    }
}
