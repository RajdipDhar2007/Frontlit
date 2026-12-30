package com.rajdipdhar.frontlit.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.rajdipdhar.frontlit.gl.PreviewPipeline
import com.rajdipdhar.frontlit.video.ClipEncoder
import com.rajdipdhar.frontlit.video.SlowMotionFormat
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class CaptureMode { Photo, SlowMotion }

enum class CameraProblem { NoFrontCamera, InUse, Disabled, Failed }

data class CameraStatus(
    val problem: CameraProblem? = null,
    val zoom: Float = 1f,
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val exposureRange: IntRange = 0..0,
    val exposureStep: Float = 0f,
    val slowMotion: SlowMotionFormat? = null,
)

/** A picture straight from the camera, before the look is applied. */
class RawPhoto(val jpeg: ByteArray, val rotationDegrees: Int)

/** Owns the selfie camera. No other camera is ever opened. Call from the main thread. */
class CameraEngine(private val context: Context, private val pipeline: PreviewPipeline, private val light: ScreenLight) {
    /** Lets the camera stop while another screen covers it, separately from the activity. */
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.CREATED }
        override val lifecycle: Lifecycle get() = registry
    }

    val ambient = AmbientLight()
    private val delivery = Executors.newSingleThreadExecutor { Thread(it, "frontlit-capture") }
    private val binding = Mutex()
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var capture: ImageCapture? = null
    private var boundMode: CaptureMode? = null
    private var exposureIndex = 0

    private val _status = MutableStateFlow(CameraStatus())
    val status: StateFlow<CameraStatus> = _status.asStateFlow()

    fun setActive(active: Boolean) {
        owner.registry.currentState = if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
    }

    /** Opens the camera in [mode]; does nothing if it is already set up that way. */
    suspend fun bind(mode: CaptureMode, displayRotation: Int, force: Boolean = false) = binding.withLock {
        if (boundMode == mode && !force) {
            setDisplayRotation(displayRotation)
            return@withLock
        }
        try {
            val provider = provider ?: ProcessCameraProvider.awaitInstance(context).also { provider = it }
            if (!provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                _status.value = CameraStatus(problem = CameraProblem.NoFrontCamera)
                return@withLock
            }
            if (boundMode != mode) exposureIndex = 0
            boundMode = null
            capture = null
            pipeline.displayRotation = displayRotation
            provider.unbindAll()
            val opened = when (mode) {
                CaptureMode.Photo -> bindPhoto(provider, displayRotation)
                CaptureMode.SlowMotion -> bindSlowMotion(provider, displayRotation)
            }
            boundMode = mode
            observe(opened)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // CameraX reports device trouble with several unrelated exception types.
            Log.e(TAG, "Could not open the camera", e)
            _status.update { it.copy(problem = CameraProblem.Failed) }
        }
    }

    private fun bindPhoto(provider: ProcessCameraProvider, rotation: Int): Camera {
        // Always the full 4:3 sensor. Other shapes are cropped from it, so switching is instant.
        val sensorShape = AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)
        val newPreview = previewBuilder(rotation)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(sensorShape)
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1440, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                    ).build(),
            ).build()
        val newCapture = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setJpegQuality(100)
            .setTargetRotation(rotation)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(sensorShape)
                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    .build(),
            )
            .setScreenFlash(light.flash)
            .build()
        newPreview.setSurfaceProvider(pipeline::connect)
        val opened = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, newPreview, newCapture)
        preview = newPreview
        capture = newCapture
        return opened
    }

    private fun bindSlowMotion(provider: ProcessCameraProvider, rotation: Int): Camera {
        val info = provider.getCameraInfo(CameraSelector.DEFAULT_FRONT_CAMERA)
        val format = slowMotionFormat(info)
        // Fall back a step at a time: some cameras list modes they then refuse to run.
        val attempts = listOf(format, SlowMotionFormat(1280, 720, 30)).distinct()
        var failure: Exception? = null
        for (attempt in attempts) {
            val size = Size(attempt.width, attempt.height)
            val newPreview = previewBuilder(rotation)
                .setTargetFrameRate(Range(attempt.fps, attempt.fps))
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(
                            AspectRatioStrategy(AspectRatio.RATIO_16_9, AspectRatioStrategy.FALLBACK_RULE_AUTO),
                        )
                        .setResolutionStrategy(
                            ResolutionStrategy(size, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                        ).build(),
                ).build()
            newPreview.setSurfaceProvider(pipeline::connect)
            try {
                val opened = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, newPreview)
                preview = newPreview
                _status.update { it.copy(slowMotion = attempt) }
                return opened
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Slow motion at $attempt was refused", e)
                failure = e
                provider.unbindAll()
            }
        }
        throw failure ?: IllegalStateException("No slow motion mode")
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun previewBuilder(rotation: Int): Preview.Builder {
        val builder = Preview.Builder().setTargetRotation(rotation)
        Camera2Interop.Extender(builder).setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult,
                ) {
                    // While our own light is on, exposure says nothing about the room.
                    if (light.phase.value != LightPhase.Off) return
                    val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return
                    val time = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
                    val aperture = result.get(CaptureResult.LENS_APERTURE) ?: 2.2f
                    ambient.update(iso, time, aperture)
                }
            },
        )
        return builder
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun slowMotionFormat(info: androidx.camera.core.CameraInfo): SlowMotionFormat {
        val camera2 = Camera2CameraInfo.from(info)
        val ranges = camera2.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            .orEmpty().map { it.lower to it.upper }
        val map = camera2.getCameraCharacteristic(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = map?.getOutputSizes(SurfaceTexture::class.java).orEmpty().toSet()
        // Only a fixed range holds its rate in dim light; a variable one drops to longer exposures.
        val steady = ranges.filter { it.first == it.second }.ifEmpty { ranges }
        return SlowMotionFormat.choose(steady) { w, h, fps ->
            if (Size(w, h) in sizes && ClipEncoder.supports(h, w, fps)) {
                map?.getOutputMinFrameDuration(SurfaceTexture::class.java, Size(w, h))
            } else {
                null
            }
        }
    }

    private fun observe(opened: Camera) {
        camera?.cameraInfo?.let {
            it.cameraState.removeObservers(owner)
            it.zoomState.removeObservers(owner)
        }
        camera = opened
        val exposure = opened.cameraInfo.exposureState
        _status.update {
            it.copy(
                problem = null,
                exposureRange = if (exposure.isExposureCompensationSupported) {
                    exposure.exposureCompensationRange.lower..exposure.exposureCompensationRange.upper
                } else {
                    0..0
                },
                exposureStep = exposure.exposureCompensationStep.toFloat(),
            )
        }
        opened.cameraInfo.zoomState.observe(owner) { zoom ->
            _status.update { it.copy(zoom = zoom.zoomRatio, minZoom = zoom.minZoomRatio, maxZoom = zoom.maxZoomRatio) }
        }
        opened.cameraInfo.cameraState.observe(owner) { state ->
            // The camera forgets this whenever it closes, but the slider still shows it.
            if (state.type == CameraState.Type.OPEN && exposureIndex != 0) setExposure(exposureIndex)
            _status.update { it.copy(problem = state.error?.let(::problemFor)) }
        }
    }

    @SuppressLint("SwitchIntDef")
    private fun problemFor(error: CameraState.StateError): CameraProblem? = when (error.code) {
        CameraState.ERROR_CAMERA_IN_USE, CameraState.ERROR_MAX_CAMERAS_IN_USE -> CameraProblem.InUse
        CameraState.ERROR_CAMERA_DISABLED, CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> CameraProblem.Disabled
        // CameraX retries this one by itself.
        CameraState.ERROR_OTHER_RECOVERABLE_ERROR -> null
        else -> CameraProblem.Failed
    }

    fun setDisplayRotation(rotation: Int) {
        pipeline.displayRotation = rotation
        preview?.targetRotation = rotation
    }

    /** Takes one full-resolution photo. [rotation] is how the phone is being held. */
    suspend fun takePhoto(useLight: Boolean, rotation: Int): RawPhoto {
        val capture = capture ?: throw IllegalStateException("The camera is not ready")
        capture.targetRotation = rotation
        capture.flashMode = if (useLight) ImageCapture.FLASH_MODE_SCREEN else ImageCapture.FLASH_MODE_OFF
        return suspendCancellableCoroutine { continuation ->
            capture.takePicture(
                delivery,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val photo = image.use {
                            val buffer = it.planes[0].buffer
                            RawPhoto(ByteArray(buffer.remaining()).also(buffer::get), it.imageInfo.rotationDegrees)
                        }
                        continuation.resume(photo)
                    }

                    override fun onError(exception: ImageCaptureException) = continuation.resumeWithException(exception)
                },
            )
        }
    }

    fun setZoom(ratio: Float) {
        val s = _status.value
        camera?.cameraControl?.setZoomRatio(ratio.coerceIn(s.minZoom, s.maxZoom))
    }

    /** Sets focus and exposure for a point in the upright, mirrored view; both 0..1. */
    fun meterAt(x: Float, y: Float) {
        val camera = camera ?: return
        val preview = preview ?: return
        // The metering plane is the sensor's; undo the turn and the mirror the viewer sees.
        val turn = camera.cameraInfo.getSensorRotationDegrees(preview.targetRotation)
        val (sx, sy) = viewToSensor(x, y, turn)
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f, preview).createPoint(sx, sy)
        val action = FocusMeteringAction.Builder(point).setAutoCancelDuration(6, TimeUnit.SECONDS).build()
        if (camera.cameraInfo.isFocusMeteringSupported(action)) camera.cameraControl.startFocusAndMetering(action)
    }

    fun setExposure(index: Int) {
        exposureIndex = index
        val range = _status.value.exposureRange
        if (range.first < range.last) camera?.cameraControl?.setExposureCompensationIndex(index.coerceIn(range))
    }

    fun release() {
        provider?.unbindAll()
        owner.registry.currentState = Lifecycle.State.DESTROYED
        delivery.shutdown()
    }

    companion object {
        private const val TAG = "CameraEngine"

        /** Maps a point in the mirrored upright view to the sensor's own unrotated picture. */
        fun viewToSensor(x: Float, y: Float, rotationDegrees: Int): Pair<Float, Float> {
            val u = 1f - x
            return when (((rotationDegrees % 360) + 360) % 360) {
                90 -> y to 1f - u
                180 -> 1f - u to 1f - y
                270 -> 1f - y to u
                else -> u to y
            }
        }
    }
}
