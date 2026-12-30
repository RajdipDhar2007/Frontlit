package com.rajdipdhar.frontlit.video

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.opengl.GLES11Ext
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import com.rajdipdhar.frontlit.R
import com.rajdipdhar.frontlit.film.FilmLook
import com.rajdipdhar.frontlit.gl.Development
import com.rajdipdhar.frontlit.gl.Egl
import com.rajdipdhar.frontlit.gl.FilmRenderer
import com.rajdipdhar.frontlit.gl.GlException
import com.rajdipdhar.frontlit.gl.MotionInterpolator
import com.rajdipdhar.frontlit.gl.Program
import com.rajdipdhar.frontlit.gl.Region
import com.rajdipdhar.frontlit.gl.Shaders
import com.rajdipdhar.frontlit.gl.Target
import com.rajdipdhar.frontlit.gl.bindWindow
import com.rajdipdhar.frontlit.gl.deleteTexture
import com.rajdipdhar.frontlit.gl.newCameraTexture
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/** Turns a clip filmed at normal speed into slow motion. */
object SlowMotion {
    private const val TAG = "SlowMotion"
    private const val OUTPUT_FPS = 30

    /**
     * Writes [output] as [input] slowed down [slowdown] times.
     *
     * When the camera captured enough frames they are simply shown for longer, with no quality loss.
     * Otherwise the missing frames are drawn from the motion between the real ones. If that fails on
     * this phone, the clip is still slowed down, just less smoothly.
     */
    fun create(
        input: File, output: File, slowdown: Int, needsNewFrames: Boolean, grain: Float,
        onProgress: (Float) -> Unit = {},
    ) {
        if (needsNewFrames) {
            try {
                interpolate(input, output, slowdown, grain, onProgress)
                return
            } catch (e: GlException) {
                Log.w(TAG, "Falling back to stretching frames", e)
            } catch (e: IOException) {
                Log.w(TAG, "Falling back to stretching frames", e)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Falling back to stretching frames", e)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Falling back to stretching frames", e)
            }
            output.delete()
        }
        stretch(input, output, slowdown)
        onProgress(1f)
    }

    /** Rewrites timestamps only; the pictures are copied untouched. */
    fun stretch(input: File, output: File, slowdown: Int) {
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            extractor.setDataSource(input.path)
            val track = extractor.selectVideo()
            val format = extractor.getTrackFormat(track)
            // These describe the original speed and would mislead players.
            format.removeKeyIfPresent(MediaFormat.KEY_FRAME_RATE)
            muxer = MediaMuxer(output.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer.setOrientationHint(rotationOf(input))
            val target = muxer.addTrack(format)
            muxer.start()
            val buffer = ByteBuffer.allocateDirect(
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                    format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(4 shl 20)
                } else {
                    4 shl 20
                },
            )
            val info = MediaCodec.BufferInfo()
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                val key = extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
                info.set(0, size, extractor.sampleTime * slowdown, if (key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
                muxer.writeSampleData(target, buffer, info)
                extractor.advance()
            }
            muxer.stop()
        } finally {
            extractor.release()
            muxer?.release()
        }
    }

    fun rotationOf(file: File): Int = MediaMetadataRetriever().use { retriever ->
        retriever.setDataSource(file.path)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
    }

    /** True when [file] holds a complete, playable clip. */
    fun isPlayable(file: File): Boolean = runCatching {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(file.path)
            (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) > 0
        }
    }.getOrDefault(false)

    private fun interpolate(input: File, output: File, slowdown: Int, grain: Float, onProgress: (Float) -> Unit) {
        val extractor = MediaExtractor()
        val signals = HandlerThread("frontlit-decoder").apply { start() }
        var stage: Stage? = null
        var decoder: MediaCodec? = null
        var encoder: ClipEncoder? = null
        var complete = false
        try {
            extractor.setDataSource(input.path)
            val format = extractor.getTrackFormat(extractor.selectVideo())
            val width = format.getInteger(MediaFormat.KEY_WIDTH)
            val height = format.getInteger(MediaFormat.KEY_HEIGHT)
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L

            encoder = ClipEncoder(output, width, height, OUTPUT_FPS, rotationOf(input))
            stage = Stage(width, height, encoder, FrameResampler(slowdown, OUTPUT_FPS), grain, Handler(signals.looper))
            // The turn is passed on as a note to the player; the decoder must not apply it as well.
            format.setInteger(MediaFormat.KEY_ROTATION, 0)
            decoder = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder.configure(format, stage.decoderSurface, null, 0)
            decoder.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var idle = 0
            while (true) {
                if (!inputDone) {
                    val index = decoder.dequeueInputBuffer(5_000)
                    if (index >= 0) {
                        val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val index = decoder.dequeueOutputBuffer(info, 5_000)
                if (index < 0) {
                    if (++idle > 1_000) throw IOException("The decoder stopped responding")
                    continue
                }
                idle = 0
                val hasFrame = info.size > 0
                decoder.releaseOutputBuffer(index, hasFrame)
                if (hasFrame) {
                    stage.accept(info.presentationTimeUs * 1000)
                    if (durationUs > 0) onProgress((info.presentationTimeUs / durationUs.toFloat()).coerceIn(0f, 1f))
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
            }
            complete = true
        } finally {
            runCatching { decoder?.stop() }
            decoder?.release()
            stage?.release()
            extractor.release()
            signals.quitSafely()
            if (!complete) encoder?.abandon()
        }
        if (!encoder.finish()) throw IOException("The slow motion clip could not be written")
    }

    private fun MediaExtractor.selectVideo(): Int {
        for (i in 0 until trackCount) {
            if (getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true) {
                selectTrack(i)
                return i
            }
        }
        throw IOException("No video in clip")
    }

    private fun MediaFormat.removeKeyIfPresent(key: String) {
        if (containsKey(key)) removeKey(key)
    }

    /** The GPU side: receives decoded frames and draws every output frame between them. */
    private class Stage(
        width: Int, height: Int,
        private val encoder: ClipEncoder,
        private val resampler: FrameResampler,
        grain: Float,
        handler: Handler,
    ) {
        private val egl = Egl()
        private val window = egl.createWindow(encoder.inputSurface)
        private val copy = Program(Shaders.QUAD, Shaders.COPY_EXTERNAL)
        private val renderer = FilmRenderer()
        private val interpolator = MotionInterpolator(width, height)
        private val textureId = newCameraTexture()
        private val texture = SurfaceTexture(textureId)
        val decoderSurface = Surface(texture)
        private val arrived = Semaphore(0)
        private val matrix = FloatArray(16)
        private var earlier = Target(width, height)
        private var later = Target(width, height)
        private val between = Target(width, height)

        // The look was applied while filming. Grain comes last, so that it is not dragged around
        // by the motion between frames.
        private val finish = Development(FilmLook("grain", R.string.look_original, grain = grain), if (grain > 0f) 1f else 0f)
        private val whole = Region().matrix()
        private val aspect = width / height.toFloat()

        init {
            texture.setDefaultBufferSize(width, height)
            texture.setOnFrameAvailableListener({ arrived.release() }, handler)
        }

        fun accept(timestampNs: Long) {
            if (!arrived.tryAcquire(3, TimeUnit.SECONDS)) throw IOException("A decoded frame never arrived")
            texture.updateTexImage()
            texture.getTransformMatrix(matrix)
            earlier = later.also { later = earlier }
            later.bind()
            copy.use().apply {
                texture("source", 0, textureId, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
                set("matrix", matrix)
                draw()
            }
            var prepared = false
            for (slot in resampler.advance(timestampNs)) {
                val picture = when (slot.blend) {
                    0f -> earlier
                    1f -> later
                    else -> {
                        if (!prepared) interpolator.setFrames(earlier.texture, later.texture)
                        prepared = true
                        interpolator.draw(earlier.texture, later.texture, slot.blend, between)
                        between
                    }
                }
                if (!window.makeCurrent()) throw GlException("The encoder surface went away")
                bindWindow(encoder.width, encoder.height)
                renderer.draw(picture.texture, finish, whole, aspect, seed = slot.index.toInt())
                window.setTime(resampler.presentationUs(slot) * 1000)
                if (!window.swap()) throw GlException("The encoder stopped accepting frames")
                egl.makeIdleCurrent()
            }
        }

        fun release() {
            decoderSurface.release()
            texture.release()
            deleteTexture(textureId)
            listOf(earlier, later, between).forEach(Target::release)
            interpolator.release()
            renderer.release()
            copy.release()
            window.release()
            egl.release()
        }
    }
}
