package com.rajdipdhar.frontlit.face

import android.content.Context
import android.graphics.Bitmap
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import androidx.core.graphics.get
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.tan

/** Finds faces in pictures, entirely on the phone. Not safe to share between threads. */
class FaceFinder(context: Context, private val live: Boolean) {
    private val finder: FaceLandmarker = FaceLandmarker.createFromOptions(
        context,
        FaceLandmarker.FaceLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetBuffer(model(context)).setDelegate(Delegate.CPU).build())
            .setRunningMode(if (live) RunningMode.VIDEO else RunningMode.IMAGE)
            .setNumFaces(MAX_FACES)
            .setMinFaceDetectionConfidence(0.5f)
            .setMinFacePresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .setOutputFacialTransformationMatrixes(true)
            .build(),
    )
    private var clockMs = 0L

    /** [turns] is how many clockwise quarter turns take [picture] back to the way the result is wanted. */
    fun find(picture: Bitmap, turns: Int = 0): List<Face> {
        val image = BitmapImageBuilder(picture).build()
        val result = if (live) {
            clockMs = maxOf(clockMs + 1, System.nanoTime() / 1_000_000)
            finder.detectForVideo(image, clockMs)
        } else {
            finder.detect(image)
        }
        return read(result, picture, turns)
    }

    private fun read(result: FaceLandmarkerResult, picture: Bitmap, turns: Int): List<Face> {
        val poses = result.facialTransformationMatrixes().orElse(emptyList())
        val lens = lens(picture.width / picture.height.toFloat())
        val turned = FloatArray(16)
        Matrix.multiplyMM(turned, 0, quarterTurns(turns), 0, lens, 0)
        return result.faceLandmarks().zip(poses) { marks, pose ->
            val points = FloatArray(Face.POINTS * 2)
            for (i in 0 until minOf(marks.size, Face.POINTS)) {
                val (x, y) = turn(marks[i].x() - 0.5f, 0.5f - marks[i].y(), turns)
                points[i * 2] = x + 0.5f
                points[i * 2 + 1] = y + 0.5f
            }
            val view = FloatArray(16)
            Matrix.multiplyMM(view, 0, turned, 0, pose, 0)
            Face(points, view, brightness(picture, marks[Face.NOSE].x(), marks[Face.NOSE].y()))
        }
    }

    /** Average brightness around the nose; a few dozen pixels say enough. */
    private fun brightness(picture: Bitmap, x: Float, y: Float): Float {
        var sum = 0f
        val reach = picture.width * 0.12f
        for (row in -3..3) for (column in -3..3) {
            val px = (x * picture.width + column * reach / 3).toInt().coerceIn(0, picture.width - 1)
            val py = (y * picture.height + row * reach / 3).toInt().coerceIn(0, picture.height - 1)
            val c = picture[px, py]
            sum += (c shr 16 and 255) * 0.3f + (c shr 8 and 255) * 0.59f + (c and 255) * 0.11f
        }
        return sum / 49f / 255f
    }

    fun close() = finder.close()

    companion object {
        const val MAX_FACES = 3

        @Volatile private var loaded: ByteBuffer? = null

        /**
         * The tracker's model, held in memory. Given a file name instead, the library unpacks it to a
         * shared file each time, and a second finder pulls that file out from under the first: a crash.
         */
        private fun model(context: Context): ByteBuffer = loaded ?: synchronized(this) {
            loaded ?: context.assets.open("face_landmarker.task").use { it.readBytes() }.let { bytes ->
                ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).put(bytes).apply { rewind() }
            }.also { loaded = it }
        }

        /** The lens the tracker assumes when it works out where a face is: 63 degrees from top to bottom. */
        private fun lens(aspect: Float): FloatArray = FloatArray(16).also {
            val top = NEAR * tan(Math.toRadians(31.5)).toFloat()
            Matrix.frustumM(it, 0, -top * aspect, top * aspect, -top, top, NEAR, 400f)
        }

        private const val NEAR = 4f

        /** Turns a point around the middle of the picture, clockwise as seen with y up. */
        fun turn(x: Float, y: Float, turns: Int): Pair<Float, Float> = when (turns and 3) {
            1 -> y to -x
            2 -> -x to -y
            3 -> -y to x
            else -> x to y
        }

        fun quarterTurns(turns: Int): FloatArray = FloatArray(16).also { m ->
            Matrix.setIdentityM(m, 0)
            val (xx, xy) = turn(1f, 0f, turns)
            val (yx, yy) = turn(0f, 1f, turns)
            m[0] = xx
            m[1] = xy
            m[4] = yx
            m[5] = yy
        }
    }
}

/** Follows faces in the live view on a thread of its own, one picture at a time. */
class LiveFaces(private val context: Context) {
    private val thread = HandlerThread("frontlit-faces").apply { start() }
    private val handler = Handler(thread.looper)
    private var finder: FaceFinder? = null
    private var broken = false
    val track = FaceTrack()

    @Volatile var isBusy = false
        private set

    /** Looks for faces in [picture]; do not touch it again until [isBusy] is false. */
    fun look(picture: Bitmap, timeNs: Long, turns: Int) {
        if (broken) return
        isBusy = true
        val queued = handler.post {
            try {
                val finder = finder ?: FaceFinder(context, live = true).also { finder = it }
                track.add(FaceSighting(timeNs, finder.find(picture, turns)))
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

    /** The camera is still useful without filters, so a failure here must never take it down. */
    private fun giveUp(cause: Throwable) {
        Log.e("LiveFaces", "Face tracking stopped", cause)
        broken = true
        track.clear()
    }

    /** Frees the model while no filter is in use. */
    fun rest() {
        track.clear()
        handler.post {
            finder?.close()
            finder = null
            broken = false
            track.clear()
        }
    }

    fun release() {
        rest()
        thread.quitSafely()
    }
}
