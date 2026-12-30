package com.rajdipdhar.frontlit

import android.view.Surface
import com.rajdipdhar.frontlit.camera.AmbientLight
import com.rajdipdhar.frontlit.camera.CameraEngine
import com.rajdipdhar.frontlit.gl.PhotoDeveloper
import com.rajdipdhar.frontlit.ui.ScreenLayout
import com.rajdipdhar.frontlit.video.ClipJob
import com.rajdipdhar.frontlit.video.FrameResampler
import com.rajdipdhar.frontlit.video.SlowMotionFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    // Slow motion timing

    private fun slots(fps: Int, slowdown: Int, frames: Int, jitterNs: Long = 0): List<FrameResampler.Slot> {
        val r = FrameResampler(slowdown)
        return (0 until frames).flatMap { r.advance(5_000_000_000L + it * 1_000_000_000L / fps + if (it % 2 == 1) jitterNs else 0) }
    }

    @Test fun `output frames are gapless and in order`() {
        for (fps in listOf(24, 30, 60)) for (slowdown in listOf(2, 4, 8)) {
            val out = slots(fps, slowdown, 40, jitterNs = 3_000_000)
            assertEquals(out.indices.map(Int::toLong), out.map { it.index })
            val expected = 39 * slowdown * 30 / fps
            assertTrue("$fps $slowdown: ${out.size} vs $expected", kotlin.math.abs(out.size - 1 - expected) <= 1)
        }
    }

    @Test fun `sixty frames at half speed needs no new frames`() = assertTrue(slots(60, 2, 60).all { it.blend == 0f || it.blend == 1f })

    @Test fun `thirty frames at quarter speed adds three between each pair`() {
        assertEquals(listOf(0.25f, 0.5f, 0.75f, 1f), slots(30, 4, 2).drop(1).map { it.blend })
    }

    @Test fun `repeated or backward timestamps are ignored`() {
        val r = FrameResampler(2)
        r.advance(100_000_000)
        assertTrue(r.advance(100_000_000).isEmpty())
        assertTrue(r.advance(90_000_000).isEmpty())
        assertEquals(2, r.advance(133_400_000).size)
    }

    @Test fun `prefers real frame rate over resolution`() {
        val fast720 = SlowMotionFormat.choose(listOf(30 to 30, 60 to 60)) { w, _, _ -> if (w == 1920) 33_333_333 else 16_666_666 }
        assertEquals(SlowMotionFormat(1280, 720, 60), fast720)
        assertEquals(SlowMotionFormat(1920, 1080, 30), SlowMotionFormat.choose(listOf(30 to 30)) { _, _, _ -> 16_666_666 })
        assertEquals(SlowMotionFormat(1280, 720, 30), SlowMotionFormat.choose(emptyList()) { _, _, _ -> null })
    }

    @Test fun `knows when frames must be invented`() {
        assertTrue(SlowMotionFormat(1920, 1080, 60).isSmoothAt(2))
        assertFalse(SlowMotionFormat(1920, 1080, 60).isSmoothAt(4))
        assertFalse(SlowMotionFormat(1920, 1080, 30).isSmoothAt(2))
    }

    @Test fun `clip jobs survive a round trip through the file name`() {
        val job = ClipJob(1_767_000_000_000, 4, true, 38)
        assertEquals(job, ClipJob.parse(job.fileName))
        for (bad in listOf("clip.mp4", "clip_x_4_1_3.mp4", "clip_1_99_1_3.mp4", "slow_1.mp4", "")) assertNull(bad, ClipJob.parse(bad))
    }

    // Photo geometry

    @Test fun `crops are centred, even and keep orientation`() {
        assertEquals(PhotoDeveloper.Crop(0, 0, 3000, 4000), PhotoDeveloper.cropFor(3000, 4000, 0.75f))
        assertEquals(PhotoDeveloper.Crop(375, 0, 2250, 4000), PhotoDeveloper.cropFor(3000, 4000, 9f / 16f))
        assertEquals(PhotoDeveloper.Crop(0, 375, 4000, 2250), PhotoDeveloper.cropFor(4000, 3000, 9f / 16f))
        assertEquals(PhotoDeveloper.Crop(0, 500, 3000, 3000), PhotoDeveloper.cropFor(3000, 4000, 1f))
    }

    @Test fun `crops never leave the picture`() {
        for (w in listOf(1080, 2736, 3001, 4000)) for (h in listOf(1080, 3648, 3999)) for (a in listOf(1f, 0.75f, 0.5625f)) {
            val c = PhotoDeveloper.cropFor(w, h, a)
            assertTrue("$w $h $a $c", c.left >= 0 && c.top >= 0 && c.left + c.width <= w && c.top + c.height <= h && c.width > 0 && c.height > 0)
        }
    }

    // Light and touch

    @Test fun `scene brightness matches known exposures`() {
        assertEquals(15f, AmbientLight.sceneEv(100, 8_000_000, 16f), 0.1f)
        assertEquals(3.3f, AmbientLight.sceneEv(1600, 33_333_333, 2.2f), 0.2f)
    }

    @Test fun `flash decision holds steady near the threshold`() {
        val light = AmbientLight()
        light.update(3200, 66_000_000, 2.2f)
        assertTrue(light.isDark)
        light.update(560, 33_333_333, 2.2f) // between the two thresholds
        assertTrue(light.isDark)
        light.update(100, 8_000_000, 2.2f)
        assertFalse(light.isDark)
        light.update(0, 0, 0f) // nonsense is ignored
        assertFalse(light.isDark)
    }

    @Test fun `taps map to the right corner of a mirrored sensor`() {
        assertEquals(0.5f to 0.5f, CameraEngine.viewToSensor(0.5f, 0.5f, 270))
        // Top left of a mirrored view is the top right of the real picture.
        assertEquals(1f to 0f, CameraEngine.viewToSensor(0f, 0f, 0))
        assertEquals(1f to 1f, CameraEngine.viewToSensor(0f, 0f, 270))
        assertEquals(0f to 0f, CameraEngine.viewToSensor(0f, 0f, 90))
    }

    @Test fun `controls turn with a margin so they do not flicker`() {
        assertNull(MainActivity.nextRotation(Surface.ROTATION_0, 50))
        assertEquals(Surface.ROTATION_270, MainActivity.nextRotation(Surface.ROTATION_0, 75))
        assertNull(MainActivity.nextRotation(Surface.ROTATION_270, 40))
        assertEquals(Surface.ROTATION_90, MainActivity.nextRotation(Surface.ROTATION_0, 275))
        assertNull(MainActivity.nextRotation(Surface.ROTATION_0, 350))
        assertEquals(Surface.ROTATION_180, MainActivity.nextRotation(Surface.ROTATION_270, 170))
    }

    // Layout

    @Test fun `the viewfinder always fits and keeps its shape`() {
        val screens = listOf(1080f to 2400f, 1080f to 1920f, 720f to 1280f, 1440f to 3200f, 1840f to 2208f, 2208f to 1840f, 1920f to 1200f, 1080f to 1080f)
        for ((w, h) in screens) for (ratio in listOf(0.75f, 0.5625f, 1f)) {
            val l = ScreenLayout.of(w, h, ratio, 80f, 60f, 120f, if (w > h) 700f else 500f, 20f)
            val v = l.viewfinder
            val at = "$w x $h at $ratio: $v"
            assertTrue(at, v.left >= -0.5f && v.top >= -0.5f && v.right <= w + 0.5f && v.bottom <= h + 0.5f)
            val shape = minOf(v.width, v.height) / maxOf(v.width, v.height)
            assertEquals(at, ratio, shape, 0.01f)
            if (l.sideBySide) assertTrue(at, v.right <= l.controls.left) else if (ratio >= 0.7f) assertTrue(at, v.bottom <= l.controls.top)
        }
    }
}
