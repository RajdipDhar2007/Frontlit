package com.rajdipdhar.frontlit.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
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
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.rajdipdhar.frontlit.gl.PreviewPipeline
import com.rajdipdhar.frontlit.video.ClipEncoder
import com.rajdipdhar.frontlit.video.SlowMotionFormat
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

enum class CaptureMode {
    Photo,

    /** Photos with the background blurred. To the camera it is the same as [Photo]. */
    Portrait,
    SlowMotion;

    val takesPhotos: Boolean get() = this != SlowMotion
}

enum class CameraProblem { NoFrontCamera, InUse, Disabled, Failed }

data class CameraStatus(
    val problem: CameraProblem? = null,
    val zoom: Float = 1f,
    val minZoom: Float = 1f,
    val maxZoom: Float = 1f,
    val exposureRange: IntRange = 0..0,
    val exposureStep: Float = 0f,
    val slowMotion: SlowMotionFormat? = null,
    /** Exposure the camera could not apply itself, still to be added to the picture. */
    val addedStops: Float = 0f,
)

/** A picture straight from the camera, before the look is applied. */
class RawPhoto(
    val jpeg: ByteArray,
    val rotationDegrees: Int,
    /** Further photos of the same moment, for cleaning up noise. */
    val more: List<ByteArray> = emptyList(),
    /** True when the phone maker's own low-light processing has already been over it. */
    val isFinished: Boolean = false,
) {
    /** The sensitivity the camera wrote into the photo, or 0. */
    val iso: Int by lazy { isoOf(jpeg) }
}

fun isoOf(jpeg: ByteArray): Int = try {
    ExifInterface(ByteArrayInputStream(jpeg)).getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0)
} catch (_: IOException) {
    0
}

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
    private var extensions: ExtensionsManager? = null

    /** Whether photos currently go through the phone maker's own night mode. */
    private var usesNight = false
    private var hasNight = false

    /** Set when the maker's night mode let us down; it is not tried again until the app restarts. */
    private var nightFailed = false
    private var exposureIndex = 0
    private var canFocus = false
    @Volatile private var isFocused = true

    /** The middle of the largest face, as a share of the sensor's width and height. */
    @Volatile private var facePoint: Pair<Float, Float>? = null

    private val _status = MutableStateFlow(CameraStatus())
    val status: StateFlow<CameraStatus> = _status.asStateFlow()

    fun setActive(active: Boolean) {
        owner.registry.currentState = if (active) Lifecycle.State.RESUMED else Lifecycle.State.CREATED
    }

    /**
     * Opens the camera in [mode]; does nothing if it is already set up that way. Photos use the phone
     * maker's own night mode where there is one, unless they have to be [quick].
     */
    suspend fun bind(mode: CaptureMode, displayRotation: Int, quick: Boolean, force: Boolean = false) {
        val feed = pipeline.liveFeed.value
        if (!open(mode, displayRotation, quick, force) || !usesNight) return
        // A maker's mode that opens but never shows a picture would leave the app useless.
        val isLive = withTimeoutOrNull(NIGHT_START_MS) { pipeline.liveFeed.first { it != feed && it != 0 } } != null
        val isWatched = owner.registry.currentState == Lifecycle.State.RESUMED && _status.value.problem == null
        if (!isLive && isWatched && usesNight && boundMode?.takesPhotos == true) {
            Log.w(TAG, "The phone's night mode shows no picture")
            nightFailed = true
            open(mode, displayRotation, quick, force = true)
        }
    }

    /** Returns true if the camera was opened anew. */
    private suspend fun open(mode: CaptureMode, displayRotation: Int, quick: Boolean, force: Boolean): Boolean = binding.withLock {
        val wantsNight = mode.takesPhotos && !quick && !nightFailed
        if (boundMode?.takesPhotos == mode.takesPhotos && !force && (usesNight == wantsNight || !hasNight)) {
            boundMode = mode
            setDisplayRotation(displayRotation)
            return@withLock false
        }
        try {
            val provider = provider ?: ProcessCameraProvider.awaitInstance(context).also { provider = it }
            if (!provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA)) {
                _status.value = CameraStatus(problem = CameraProblem.NoFrontCamera)
                return@withLock false
            }
            val night = nightSelector(provider)
            hasNight = night != null
            if (boundMode?.takesPhotos != mode.takesPhotos) exposureIndex = 0
            boundMode = null
            capture = null
            pipeline.displayRotation = displayRotation
            provider.unbindAll()
            val opened = when (mode) {
                CaptureMode.Photo, CaptureMode.Portrait -> bindPhoto(provider, displayRotation, night.takeIf { wantsNight })
                CaptureMode.SlowMotion -> bindSlowMotion(provider, displayRotation)
            }
            boundMode = mode
            observe(opened)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // CameraX reports device trouble with several unrelated exception types.
            Log.e(TAG, "Could not open the camera", e)
            if (usesNight) nightFailed = true
            _status.update { it.copy(problem = CameraProblem.Failed) }
            false
        }
    }

    private suspend fun loadExtensions(provider: ProcessCameraProvider): ExtensionsManager {
        val loading = ExtensionsManager.getInstanceAsync(context, provider)
        suspendCancellableCoroutine { continuation -> loading.addListener({ continuation.resume(Unit) }, Runnable::run) }
        return loading.get()
    }

    /** The selfie camera with the phone maker's night mode switched on, or null if it has none. */
    private suspend fun nightSelector(provider: ProcessCameraProvider): CameraSelector? = try {
        val front = CameraSelector.DEFAULT_FRONT_CAMERA
        val manager = extensions ?: loadExtensions(provider).also { extensions = it }
        if (manager.isExtensionAvailable(front, ExtensionMode.NIGHT)) manager.getExtensionEnabledCameraSelector(front, ExtensionMode.NIGHT) else null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // This runs code written by each phone maker, which can fail in any way at all.
        Log.w(TAG, "No night mode", e)
        null
    } catch (e: LinkageError) {
        Log.w(TAG, "No night mode", e)
        null
    }

    private fun bindPhoto(provider: ProcessCameraProvider, rotation: Int, night: CameraSelector?): Camera {
        usesNight = night != null
        // Always the full 4:3 sensor. Other shapes are cropped from it, so switching is instant.
        val sensorShape = AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO)
        val info = provider.getCameraInfo(CameraSelector.DEFAULT_FRONT_CAMERA)
        val newPreview = previewBuilder(rotation, info, isNight = night != null)
            .apply { if (night == null) photoFrameRate(info)?.let(::setTargetFrameRate) }
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(sensorShape)
                    .setResolutionStrategy(
                        ResolutionStrategy(Size(1440, 1080), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER),
                    ).build(),
            ).build()
        val newCapture = ImageCapture.Builder()
            // Only skips measuring the light again before each photo, which the preview keeps doing anyway.
            // Focus and the best processing are asked for separately, and bursts need the speed.
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setJpegQuality(100)
            .setTargetRotation(rotation)
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setAspectRatioStrategy(sensorShape)
                    .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                    .build(),
            )
            .setScreenFlash(light.flash)
            .also { if (night == null) askForBestProcessing(it, info) }
            .build()
        newPreview.setSurfaceProvider(pipeline::connect)
        val opened = provider.bindToLifecycle(owner, night ?: CameraSelector.DEFAULT_FRONT_CAMERA, newPreview, newCapture)
        preview = newPreview
        capture = newCapture
        return opened
    }

    private fun bindSlowMotion(provider: ProcessCameraProvider, rotation: Int): Camera {
        usesNight = false
        val info = provider.getCameraInfo(CameraSelector.DEFAULT_FRONT_CAMERA)
        val format = slowMotionFormat(info)
        // Fall back a step at a time: some cameras list modes they then refuse to run.
        val attempts = listOf(format, SlowMotionFormat(1280, 720, 30)).distinct()
        var failure: Exception? = null
        for (attempt in attempts) {
            val size = Size(attempt.width, attempt.height)
            val newPreview = previewBuilder(rotation, info)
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
    private fun photoFrameRate(info: CameraInfo): Range<Int>? {
        val offered = Camera2CameraInfo.from(info).getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
        return flexibleFrameRate(offered.orEmpty().map { it.lower to it.upper })?.let { Range(it.first, it.second) }
    }

    /** Asks for the camera's own slower, better clean-up. Many phones only use it when told to. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun askForBestProcessing(builder: ImageCapture.Builder, info: CameraInfo) {
        val camera2 = Camera2CameraInfo.from(info)
        val extender = Camera2Interop.Extender(builder)
        val noise = camera2.getCameraCharacteristic(CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES)
        if (noise != null && CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY in noise) {
            extender.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
        }
        val edges = camera2.getCameraCharacteristic(CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES)
        if (edges != null && CameraMetadata.EDGE_MODE_HIGH_QUALITY in edges) {
            extender.setCaptureRequestOption(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY)
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun previewBuilder(rotation: Int, info: CameraInfo, isNight: Boolean = false): Preview.Builder {
        val builder = Preview.Builder().setTargetRotation(rotation)
        val camera2 = Camera2CameraInfo.from(info)
        val faces = camera2.getCameraCharacteristic(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES)
        val sensor = camera2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
        // Most selfie cameras have a fixed lens; the rest can lose a face against a busy wall.
        canFocus = (camera2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f) > 0f
        isFocused = true
        facePoint = null
        val extender = Camera2Interop.Extender(builder)
        if (!isNight && faces != null && CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE in faces) {
            extender.setCaptureRequestOption(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE)
        }
        extender.setSessionCaptureCallback(
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(
                    session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult,
                ) {
                    result.get(CaptureResult.CONTROL_AF_STATE)?.let {
                        isFocused = it == CameraMetadata.CONTROL_AF_STATE_PASSIVE_FOCUSED || it == CameraMetadata.CONTROL_AF_STATE_FOCUSED_LOCKED
                    }
                    if (sensor != null) {
                        facePoint = result.get(CaptureResult.STATISTICS_FACES)?.maxByOrNull { it.bounds.width() }?.bounds?.let {
                            (it.exactCenterX() - sensor.left) / sensor.width() to (it.exactCenterY() - sensor.top) / sensor.height()
                        }
                    }
                    // While our own light is on, exposure says nothing about the room.
                    if (light.phase.value != LightPhase.Off) return
                    val time = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
                    if (isNight) {
                        ambient.updateAtNight(time)
                        return
                    }
                    val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return
                    val aperture = result.get(CaptureResult.LENS_APERTURE) ?: 2.2f
                    ambient.update(iso, time, aperture)
                }
            },
        )
        return builder
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun slowMotionFormat(info: CameraInfo): SlowMotionFormat {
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
        // Night modes have no exposure control, so there the picture is brightened afterwards instead.
        val exposure = if (usesNight) {
            provider!!.getCameraInfo(CameraSelector.DEFAULT_FRONT_CAMERA).exposureState
        } else {
            opened.cameraInfo.exposureState
        }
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
            val problem = state.error?.let(::problemFor)
            if (usesNight && problem == CameraProblem.Failed) nightFailed = true
            _status.update { it.copy(problem = problem) }
        }
        setExposure(exposureIndex)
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
        if (canFocus && !isFocused) focusOnFace()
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

    /** Focuses on the face, or the middle if there is none. Gives up rather than hold a photo back for long. */
    private suspend fun focusOnFace() {
        val camera = camera ?: return
        val preview = preview ?: return
        val (x, y) = facePoint?.takeIf { _status.value.zoom < 1.05f } ?: (0.5f to 0.5f)
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f, preview).createPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF).setAutoCancelDuration(4, TimeUnit.SECONDS).build()
        if (!camera.cameraInfo.isFocusMeteringSupported(action)) return
        val done = camera.cameraControl.startFocusAndMetering(action)
        withTimeoutOrNull(FOCUS_WAIT_MS) {
            suspendCancellableCoroutine { continuation -> done.addListener({ continuation.resume(Unit) }, Runnable::run) }
        }
    }

    /**
     * Takes a photo and, if the light is poor, several more straight after it to be merged into one.
     * Stops adding to it after [patienceMs]. [onMore] is called if there will be more than one.
     */
    suspend fun takeSteadyPhoto(useLight: Boolean, rotation: Int, patienceMs: Long, onMore: () -> Unit): RawPhoto {
        if (usesNight) {
            if (ambient.isDark) onMore()
            val startedAt = SystemClock.elapsedRealtime()
            val photo = withTimeoutOrNull(NIGHT_PHOTO_MS) { takeNightPhoto(useLight, rotation) }
            if (photo == null) {
                nightFailed = true
                open(boundMode ?: CaptureMode.Photo, preview?.targetRotation ?: rotation, quick = true, force = true)
                throw ImageCaptureException(ImageCapture.ERROR_CAPTURE_FAILED, "The phone's night mode did not answer", null)
            }
            Log.i(TAG, "Night photo at ISO ${photo.iso} took ${SystemClock.elapsedRealtime() - startedAt} ms")
            return RawPhoto(photo.jpeg, photo.rotationDegrees, isFinished = true)
        }
        if (!useLight) return takeBurst(false, rotation, patienceMs, onMore)
        light.hold()
        try {
            return takeBurst(true, rotation, patienceMs, onMore)
        } finally {
            light.release()
        }
    }

    /**
     * The flash lights the face but hardly reaches the room, and a camera that averages the two burns
     * the face out. Measures where the face is, or the middle, for the next few seconds.
     */
    private fun measureLightOnFace() {
        val camera = camera ?: return
        val preview = preview ?: return
        val (x, y) = facePoint?.takeIf { _status.value.zoom < 1.05f } ?: (0.5f to 0.5f)
        val point = SurfaceOrientedMeteringPointFactory(1f, 1f, preview).createPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), FACE_SHARE)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AE).setAutoCancelDuration(5, TimeUnit.SECONDS).build()
        if (camera.cameraInfo.isFocusMeteringSupported(action)) camera.cameraControl.startFocusAndMetering(action)
    }

    /**
     * Night modes set their exposure from the preview and take no notice of a flash, so the screen has
     * to be lit long enough beforehand for the preview to get used to it. Otherwise faces burn out.
     */
    private suspend fun takeNightPhoto(useLight: Boolean, rotation: Int): RawPhoto {
        if (!useLight) return takePhoto(useLight = false, rotation)
        // Coming from the glow between photos of a series there is less to get used to.
        val settle = if (light.phase.value == LightPhase.Glow) NIGHT_SETTLE_MS / 2 else NIGHT_SETTLE_MS
        light.flash.apply(0) {}
        measureLightOnFace()
        try {
            delay(settle)
            return takePhoto(useLight = false, rotation)
        } finally {
            light.flash.clear()
        }
    }

    private suspend fun takeBurst(useLight: Boolean, rotation: Int, patienceMs: Long, onMore: () -> Unit): RawPhoto {
        if (useLight) measureLightOnFace()
        val startedAt = SystemClock.elapsedRealtime()
        fun spent() = SystemClock.elapsedRealtime() - startedAt
        val first = takePhoto(useLight, rotation)
        // With the flash, most of the first photo's time goes on lighting up and measuring.
        var each = if (useLight) minOf(spent(), LIT_PHOTO_MS) else spent()
        val iso = first.iso.takeIf { it > 0 } ?: if (useLight) 0 else ambient.iso
        Log.i(TAG, "First photo at ISO $iso took ${spent()} ms of $patienceMs")
        if (iso < MERGE_FROM_ISO || spent() + each > patienceMs) return first
        onMore()
        val more = ArrayList<ByteArray>()
        while (more.size < MERGE_COUNT - 1 && spent() + each <= patienceMs) {
            val before = spent()
            // The first photo is safe; the rest are only a bonus.
            val next = try {
                takePhoto(useLight = false, rotation)
            } catch (e: ImageCaptureException) {
                Log.w(TAG, "Burst cut short", e)
                break
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Burst cut short", e)
                break
            }
            each = spent() - before
            if (next.rotationDegrees != first.rotationDegrees) break
            more += next.jpeg
        }
        Log.i(TAG, "Took ${more.size + 1} photos at ISO $iso in ${spent()} ms")
        return RawPhoto(first.jpeg, first.rotationDegrees, more)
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
        val stops = if (usesNight && range.first < range.last) index.coerceIn(range) * _status.value.exposureStep else 0f
        _status.update { it.copy(addedStops = stops) }
        if (!usesNight && range.first < range.last) camera?.cameraControl?.setExposureCompensationIndex(index.coerceIn(range))
    }

    fun release() {
        provider?.unbindAll()
        owner.registry.currentState = Lifecycle.State.DESTROYED
        delivery.shutdown()
    }

    companion object {
        private const val TAG = "CameraEngine"
        private const val FOCUS_WAIT_MS = 800L
        private const val NIGHT_START_MS = 7_000L
        private const val NIGHT_SETTLE_MS = 1_100L
        private const val FACE_SHARE = 0.3f
        private const val NIGHT_PHOTO_MS = 15_000L
        private const val MERGE_FROM_ISO = 400
        private const val MERGE_COUNT = 5
        private const val LIT_PHOTO_MS = 400L

        /**
         * The frame rate range to preview photos with. Exposures can be no longer than a frame, so a
         * camera held to 30 a second makes up for dim light with noise. Down to about 15 is still
         * short enough for someone sitting still.
         */
        fun flexibleFrameRate(offered: List<Pair<Int, Int>>): Pair<Int, Int>? = offered
            .filter { it.second == 30 && it.first < 30 }
            .minByOrNull { if (it.first >= 12) it.first - 12 else 100 - it.first }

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
