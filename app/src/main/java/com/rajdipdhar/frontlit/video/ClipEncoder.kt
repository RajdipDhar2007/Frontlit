package com.rajdipdhar.frontlit.video

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Encodes whatever is drawn on [inputSurface] into an MP4 file. */
class ClipEncoder(
    file: File,
    val width: Int,
    val height: Int,
    fps: Int,
    /** Clockwise turn players should apply, for clips filmed with the phone held sideways. */
    rotationDegrees: Int = 0,
) {
    private val thread = HandlerThread("frontlit-encoder").apply { start() }
    private val codec: MediaCodec
    private val muxer: MediaMuxer
    val inputSurface: Surface
    private val finished = CountDownLatch(1)
    private var track = -1

    @Volatile private var samples = 0
    @Volatile private var failed = false

    init {
        var openedCodec: MediaCodec? = null
        var openedMuxer: MediaMuxer? = null
        try {
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (width * height * fps * BITS_PER_PIXEL).toInt().coerceAtMost(50_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
                setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
                setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }
            openedCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            openedMuxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            openedMuxer.setOrientationHint(rotationDegrees)
            codec = openedCodec
            muxer = openedMuxer
            codec.setCallback(Callback(), Handler(thread.looper))
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = codec.createInputSurface()
            codec.start()
        } catch (e: Exception) {
            openedCodec?.release()
            openedMuxer?.release()
            thread.quitSafely()
            throw e
        }
    }

    private inner class Callback : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = Unit

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) {
            try {
                val added = muxer.addTrack(format)
                muxer.start()
                track = added
            } catch (e: IllegalStateException) {
                fail(e)
            } catch (e: IllegalArgumentException) {
                fail(e)
            }
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            try {
                val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (info.size > 0 && !isConfig && track >= 0 && !failed) {
                    muxer.writeSampleData(track, codec.getOutputBuffer(index)!!, info)
                    samples++
                }
                codec.releaseOutputBuffer(index, false)
            } catch (e: IllegalStateException) {
                fail(e)
            } catch (e: IllegalArgumentException) {
                fail(e)
            }
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) finished.countDown()
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) = fail(e)

        private fun fail(e: Exception) {
            Log.e(TAG, "Encoding failed", e)
            failed = true
            finished.countDown()
        }
    }

    /** Finishes the file and frees everything. Returns false if there is no usable clip. Blocks. */
    fun finish(): Boolean {
        var ok = false
        try {
            codec.signalEndOfInputStream()
            ok = finished.await(10, TimeUnit.SECONDS) && !failed && samples > 0
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Encoder was already stopped", e)
        }
        ok = close(ok)
        return ok
    }

    /** Stops without keeping the result. */
    fun abandon() {
        close(false)
    }

    private fun close(keep: Boolean): Boolean {
        var ok = keep
        runCatching { codec.stop() }
        codec.release()
        inputSurface.release()
        thread.quitSafely()
        thread.join(1000)
        runCatching { if (track >= 0) muxer.stop() }.onFailure { ok = false }
        runCatching { muxer.release() }
        return ok
    }

    companion object {
        private const val TAG = "ClipEncoder"

        // Generous: slow motion holds each frame longer, so compression is easier to see.
        private const val BITS_PER_PIXEL = 0.24f

        /** Whether this phone can encode the given size. */
        fun supports(width: Int, height: Int, fps: Int): Boolean =
            android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) } &&
                    info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
                        ?.areSizeAndRateSupported(width, height, fps.toDouble()) == true
            }
    }
}
