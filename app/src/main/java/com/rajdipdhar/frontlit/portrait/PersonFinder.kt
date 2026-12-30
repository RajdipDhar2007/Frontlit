package com.rajdipdhar.frontlit.portrait

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.ByteBufferExtractor
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imagesegmenter.ImageSegmenter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt

/** Tells people from background, entirely on the phone. Not safe to share between threads. */
class PersonFinder(context: Context) {
    private val segmenter: ImageSegmenter = ImageSegmenter.createFromOptions(
        context,
        ImageSegmenter.ImageSegmenterOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(model(context)).setDelegate(Delegate.CPU).build())
            .setRunningMode(RunningMode.IMAGE)
            .setOutputConfidenceMasks(true)
            .setOutputCategoryMask(false)
            .build(),
    )
    private var maker: MatteMaker? = null
    private var makerSize = 0 to 0
    private var last: FloatArray? = null

    /** [picture] has to show people the right way up. With [steady], the outline is kept from flickering between frames. */
    fun find(picture: Bitmap, steady: Boolean = false): Matte {
        val w = picture.width
        val h = picture.height
        val image = BitmapImageBuilder(picture).build()
        val result = segmenter.segment(image)
        val found = result.confidenceMasks().get().first()
        val mask = FloatArray(w * h)
        ByteBufferExtractor.extract(found).order(ByteOrder.nativeOrder()).asFloatBuffer().get(mask)
        found.close()
        val before = last
        if (steady && before != null && before.size == mask.size) {
            // Small changes are mostly doubt; large ones are movement and must not lag.
            for (i in mask.indices) if (abs(mask[i] - before[i]) < 0.35f) mask[i] = (mask[i] + before[i]) / 2
        }
        last = if (steady) mask else null
        if (makerSize != w to h) {
            maker = MatteMaker(w, h, radius = (maxOf(w, h) / 96f).roundToInt().coerceAtLeast(2))
            makerSize = w to h
        }
        val colors = IntArray(w * h)
        picture.getPixels(colors, 0, w, 0, 0, w, h)
        return maker!!.make(colors, mask)
    }

    fun close() = segmenter.close()

    private companion object {
        @Volatile private var loaded: ByteBuffer? = null

        /** Held in memory for the reason given in [com.rajdipdhar.frontlit.face.FaceFinder]. */
        fun model(context: Context): ByteBuffer = loaded ?: synchronized(this) {
            loaded ?: context.assets.open("person_segmenter.tflite").use { it.readBytes() }.let { bytes ->
                ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).apply { rewind() }
            }.also { loaded = it }
        }
    }
}

/** Follows people in the live view on a thread of its own, one picture at a time. */
class LivePeople(private val context: Context) {
    /** A matte, and how the picture it was made from was turned. */
    class Sighting(val matte: Matte, val turns: Int)

    private val thread = HandlerThread("frontlit-people").apply { start() }
    private val handler = Handler(thread.looper)
    private var finder: PersonFinder? = null
    @Volatile private var generation = 0

    @Volatile var latest: Sighting? = null
        private set

    @Volatile var isBusy = false
        private set

    /** True if this phone cannot tell people from background. */
    @Volatile var isBroken = false
        private set

    /** Looks for people in [picture]; do not touch it again until [isBusy] is false. */
    fun look(picture: Bitmap, turns: Int) {
        if (isBroken) return
        isBusy = true
        val asked = generation
        val queued = handler.post {
            try {
                val finder = finder ?: PersonFinder(context).also { finder = it }
                val matte = finder.find(picture, steady = true)
                if (asked == generation) latest = Sighting(matte, turns)
            } catch (e: RuntimeException) {
                giveUp(e)
            } catch (e: LinkageError) {
                giveUp(e)
            } finally {
                isBusy = false
            }
        }
        if (!queued) isBusy = false
    }

    private fun giveUp(cause: Throwable) {
        Log.e("LivePeople", "Portrait stopped", cause)
        isBroken = true
        latest = null
    }

    fun forget() {
        generation++
        latest = null
    }

    /** Frees the model while portrait is not in use. */
    fun rest() {
        forget()
        handler.post {
            finder?.close()
            finder = null
            isBroken = false
        }
    }

    fun release() {
        rest()
        thread.quitSafely()
    }
}
