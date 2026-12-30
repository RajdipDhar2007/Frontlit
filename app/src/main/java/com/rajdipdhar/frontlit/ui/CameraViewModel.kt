package com.rajdipdhar.frontlit.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.camera.core.ImageCaptureException
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.rajdipdhar.frontlit.FrontlitApp
import com.rajdipdhar.frontlit.R
import com.rajdipdhar.frontlit.camera.CameraEngine
import com.rajdipdhar.frontlit.camera.CaptureMode
import com.rajdipdhar.frontlit.camera.LightPhase
import com.rajdipdhar.frontlit.camera.RawPhoto
import com.rajdipdhar.frontlit.camera.ScreenLight
import com.rajdipdhar.frontlit.capture.RunState
import com.rajdipdhar.frontlit.capture.ShotPlan
import com.rajdipdhar.frontlit.capture.ShotRunner
import com.rajdipdhar.frontlit.capture.Sounds
import com.rajdipdhar.frontlit.data.FlashMode
import com.rajdipdhar.frontlit.data.Settings
import com.rajdipdhar.frontlit.data.Shape
import com.rajdipdhar.frontlit.data.Shot
import com.rajdipdhar.frontlit.face.FaceFilter
import com.rajdipdhar.frontlit.face.FaceFilters
import com.rajdipdhar.frontlit.film.FilmLook
import com.rajdipdhar.frontlit.film.FilmLooks
import com.rajdipdhar.frontlit.gl.Development
import com.rajdipdhar.frontlit.gl.PhotoRecipe
import com.rajdipdhar.frontlit.gl.PreviewPipeline
import com.rajdipdhar.frontlit.video.ClipEncoder
import com.rajdipdhar.frontlit.video.ClipJob
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A short notice shown over the viewfinder. */
data class Notice(@StringRes val text: Int = 0, @PluralsRes val plural: Int = 0, val count: Int = 0, val id: Long = SystemClock.elapsedRealtime())

class CameraViewModel(app: Application) : AndroidViewModel(app) {
    private val frontlit = app as FrontlitApp
    private val library = frontlit.library
    private val sounds = Sounds(app)
    val pipeline = PreviewPipeline(app)
    val light = ScreenLight()
    val engine = CameraEngine(app, pipeline, light)

    /** Null until stored settings have loaded, so the UI never flashes the defaults. */
    private val _settings = MutableStateFlow<Settings?>(null)
    val settings: StateFlow<Settings?> = _settings.asStateFlow()

    private val _mode = MutableStateFlow(CaptureMode.Photo)
    val mode: StateFlow<CaptureMode> = _mode.asStateFlow()

    /** The camera feed that was showing when the mode last changed; a later one means the new mode is live. */
    private val _staleFeed = MutableStateFlow(0)
    val staleFeed: StateFlow<Int> = _staleFeed.asStateFlow()

    private val _run = MutableStateFlow<RunState>(RunState.Idle)
    val run: StateFlow<RunState> = _run.asStateFlow()

    /** When the current recording began, or null. */
    private val _recordingSince = MutableStateFlow<Long?>(null)
    val recordingSince: StateFlow<Long?> = _recordingSince.asStateFlow()

    private val _shutterCount = MutableStateFlow(0)

    /** Goes up with every photo, for the shutter blink. */
    val shutterCount: StateFlow<Int> = _shutterCount.asStateFlow()

    private val _saving = MutableStateFlow(0)
    val saving: StateFlow<Int> = _saving.asStateFlow()

    private val _notice = MutableStateFlow<Notice?>(null)
    val notice: StateFlow<Notice?> = _notice.asStateFlow()

    /** The look shown for a moment while the user presses to compare with the original. */
    private val comparing = MutableStateFlow(false)

    val clipProgress = frontlit.clips.progress

    /** Null until first loaded. */
    val shots: StateFlow<List<Shot>?> =
        library.changes().map<Unit, List<Shot>?> { library.load() }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private var runJob: Job? = null
    private var recordJob: Job? = null
    private var stopRequested = MutableStateFlow(false)
    private val slots = Semaphore(MAX_UNSAVED)
    private var displayRotation = Surface.ROTATION_0
    private var active = false

    /** How the phone is held, which can differ from how the screen is drawn. */
    private val _heldRotation = MutableStateFlow(Surface.ROTATION_0)
    val heldRotation: StateFlow<Int> = _heldRotation.asStateFlow()

    init {
        pipeline.onFatal = { show(R.string.notice_gpu_failed) }
        viewModelScope.launch {
            _settings.value = frontlit.settings.settings.first()
            applyLook()
            // The camera may have been opened before the saved plan was known.
            if (needsQuickPhotos() && active && _mode.value.takesPhotos) openCamera(displayRotation)
        }
        viewModelScope.launch { engine.status.map { it.addedStops }.distinctUntilChanged().collect { applyLook() } }
        saveSettingsAsTheyChange()
    }

    @OptIn(FlowPreview::class)
    private fun saveSettingsAsTheyChange() = viewModelScope.launch {
        settings.filterNotNull().debounce(400).collect { frontlit.settings.save(it) }
    }

    /** The phone's own night mode takes a few seconds for each photo, too slow for a fast series. */
    private fun needsQuickPhotos(): Boolean = current().plan.let { it.isSeries && it.gapSeconds < 3 }

    fun change(edit: (Settings) -> Settings) {
        val wasQuick = needsQuickPhotos()
        _settings.update { it?.let(edit) }
        sounds.enabled = _settings.value?.sounds ?: true
        applyLook()
        updateRestingLight()
        if (needsQuickPhotos() != wasQuick && active && _mode.value.takesPhotos) openCamera(displayRotation)
    }

    private fun current(): Settings = _settings.value ?: Settings()

    private fun applyLook() {
        val s = current()
        sounds.enabled = s.sounds
        pipeline.setDevelopment(
            Development(FilmLooks.byId(s.lookId), if (comparing.value) 0f else s.lookAmount, stops = engine.status.value.addedStops),
        )
        pipeline.setPortrait(if (_mode.value == CaptureMode.Portrait && !comparing.value) s.blur else null)
        pipeline.setFilter(if (comparing.value) null else FaceFilters.byId(s.filterId))
    }

    fun chooseLook(look: FilmLook) = change {
        if (it.lookId == look.id) it else it.copy(lookId = look.id, lookAmount = 1f)
    }

    fun chooseFilter(filter: FaceFilter?) = change { it.copy(filterId = filter?.id) }

    fun compare(on: Boolean) {
        comparing.value = on
        applyLook()
    }

    // Camera lifecycle

    fun setActive(value: Boolean) {
        if (active == value) return
        active = value
        engine.setActive(value)
        if (!value) {
            runJob?.cancel()
            requestStopRecording()
            light.rest(LightPhase.Off)
        } else {
            updateRestingLight()
        }
    }

    fun openCamera(displayRotation: Int, force: Boolean = false) {
        this.displayRotation = displayRotation
        turnFilter()
        viewModelScope.launch { engine.bind(_mode.value, displayRotation, needsQuickPhotos(), force) }
    }

    fun setHeldRotation(rotation: Int) {
        _heldRotation.value = rotation
        turnFilter()
    }

    private fun turnFilter() {
        pipeline.heldTurns = (_heldRotation.value - displayRotation + 4) % 4
    }

    fun setMode(mode: CaptureMode) {
        if (_mode.value == mode || isBusy()) return
        // Portrait uses the camera exactly as it is, so the picture never goes away.
        if (_mode.value.takesPhotos != mode.takesPhotos) _staleFeed.value = pipeline.liveFeed.value
        _mode.value = mode
        applyLook()
        updateRestingLight()
        viewModelScope.launch { engine.bind(mode, displayRotation, needsQuickPhotos()) }
    }

    /** A stopped series still counts until its last photo is in, so a new one cannot overlap it. */
    private fun isShooting() = runJob?.isCompleted == false
    private fun isRecording() = recordJob?.isCompleted == false
    private fun isBusy() = isShooting() || isRecording()

    // Light

    private fun wantsLight(): Boolean = when (current().flash) {
        FlashMode.Off -> false
        FlashMode.On -> true
        FlashMode.Auto -> engine.ambient.isDark
    }

    /** In slow motion the screen light is a steady lamp, so it shows as soon as it is turned on. */
    private fun updateRestingLight() {
        if (isShooting()) return
        val steady = active && _mode.value == CaptureMode.SlowMotion &&
            (current().flash == FlashMode.On || (isRecording() && wantsLight()))
        light.rest(if (steady) LightPhase.Glow else LightPhase.Off)
    }

    private val _holdStill = MutableStateFlow(false)

    /** True while several photos are being taken for one, which only works if nobody moves. */
    val holdStill: StateFlow<Boolean> = _holdStill.asStateFlow()

    // Shutter

    fun pressShutter() {
        if (_settings.value == null || !active) return
        when (_mode.value) {
            CaptureMode.Photo, CaptureMode.Portrait -> if (isShooting()) runJob?.cancel() else startPhotos()
            CaptureMode.SlowMotion -> if (isRecording()) requestStopRecording() else startRecording()
        }
    }

    private fun startPhotos() {
        if (engine.status.value.problem != null || pipeline.liveFeed.value == 0) return
        val settings = current()
        val plan = settings.plan
        runJob = viewModelScope.launch {
            val lit = wantsLight()
            val keepLit = plan.isSeries && plan.gapSeconds <= 3
            var taken = 0
            val runner = ShotRunner(
                now = SystemClock::elapsedRealtime,
                onState = { _run.value = it },
                onSecond = { left, isFirst ->
                    // A long wait between photos only needs its last moments announced.
                    if (isFirst || (left <= 3 && plan.gapSeconds > 3)) sounds.tick(isLast = left == 1)
                },
                onLead = { if (lit) light.rest(LightPhase.Glow) },
                shoot = { index ->
                    slots.acquire()
                    // Once the shutter has gone the photo is kept, even if the series is stopped.
                    val ok = withContext(NonCancellable) { shoot(index, settings, lit) }
                    if (ok) taken++
                    if (lit && !keepLit) light.rest(LightPhase.Off)
                    ok
                },
            )
            try {
                runner.run(plan)
                if (plan.isSeries && taken > 0) {
                    sounds.seriesDone()
                    _notice.value = Notice(plural = R.plurals.notice_series_done, count = taken)
                }
            } finally {
                light.rest(LightPhase.Off)
            }
        }
    }

    /** Takes one photo and hands it over for saving. Releases its slot in every case. */
    private suspend fun shoot(index: Int, settings: Settings, lit: Boolean): Boolean {
        val takenAt = System.currentTimeMillis()
        val filterTime = pipeline.filterTime
        val raw = try {
            // A series has to be ready again in time for its next photo.
            val spare = when {
                !settings.plan.isSeries -> if (lit) STEADY_LIT_MS else STEADY_MS
                // Merging takes longer to save, so a phone that has fallen behind goes back to single photos.
                _saving.value > 0 -> 0L
                else -> settings.plan.gapSeconds * 1000L - 1_000L
            }
            engine.takeSteadyPhoto(lit, _heldRotation.value, minOf(spare, STEADY_MS)) { _holdStill.value = true }
        } catch (e: ImageCaptureException) {
            slots.release()
            Log.e(TAG, "Capture failed", e)
            if (active) show(R.string.notice_capture_failed)
            return false
        } catch (e: IllegalStateException) {
            slots.release()
            Log.e(TAG, "Capture failed", e)
            return false
        } finally {
            _holdStill.value = false
            // Normally done already; a camera that closed mid-photo must not leave the screen lit.
            if (lit) light.flash.clear()
        }
        sounds.shutter()
        _shutterCount.value++
        save(raw, settings, takenAt, index, filterTime)
        return true
    }

    private fun save(raw: RawPhoto, settings: Settings, takenAt: Long, index: Int, filterTime: Float) {
        val recipe = PhotoRecipe(
            rotationDegrees = raw.rotationDegrees,
            mirror = settings.mirror,
            aspect = settings.shape.ratio,
            development = Development(FilmLooks.byId(settings.lookId), settings.lookAmount, stops = engine.status.value.addedStops),
            isFinished = raw.isFinished,
            seed = (takenAt and 0xFFFF).toInt(),
            filter = FaceFilters.byId(settings.filterId),
            filterTime = filterTime,
            portrait = settings.blur.takeIf { _mode.value == CaptureMode.Portrait },
        )
        _saving.update { it + 1 }
        frontlit.scope.launch {
            try {
                frontlit.photoSaver.save(raw, recipe, takenAt, index)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Storage, the GPU and the gallery each fail with exception types of their own.
                Log.e(TAG, "Photo not saved", e)
                show(R.string.notice_save_failed)
            } catch (e: OutOfMemoryError) {
                Log.e(TAG, "Photo not developed", e)
                show(R.string.notice_save_failed)
            } finally {
                _saving.update { it - 1 }
                slots.release()
            }
        }
    }

    // Slow motion

    private fun requestStopRecording() {
        stopRequested.value = true
    }

    private fun startRecording() {
        val format = engine.status.value.slowMotion ?: return
        if (engine.status.value.problem != null || pipeline.liveFeed.value == 0) return
        val settings = current()
        val slowdown = settings.slowdown.takeIf { it in format.speeds } ?: format.speeds.last()
        val look = FilmLooks.byId(settings.lookId)
        val smooth = format.isSmoothAt(slowdown)
        val job = ClipJob(
            takenAt = System.currentTimeMillis(),
            slowdown = slowdown,
            needsNewFrames = !smooth,
            grainPercent = (look.grain * settings.lookAmount * 100).toInt(),
        )
        stopRequested.value = false
        recordJob = viewModelScope.launch {
            val turned = (_heldRotation.value - displayRotation + 4) % 4
            // Mirrored pictures lean the other way when the phone is turned.
            val hint = if (settings.mirror) (360 - 90 * turned) % 360 else 90 * turned
            val landscape = pipeline.isLandscape
            val encoder = try {
                withContext(Dispatchers.IO) {
                    ClipEncoder(
                        frontlit.clips.fileFor(job),
                        width = if (landscape) format.width else format.height,
                        height = if (landscape) format.height else format.width,
                        fps = format.fps,
                        rotationDegrees = hint,
                    )
                }
            } catch (e: Exception) {
                // Codecs fail with a mix of checked, state and argument exceptions.
                Log.e(TAG, "Encoder unavailable", e)
                show(R.string.notice_record_failed)
                return@launch
            }
            sounds.recordStart()
            if (wantsLight()) light.rest(LightPhase.Glow)
            pipeline.startRecording(
                encoder, Development(look, settings.lookAmount, grain = if (smooth) 1f else 0f), settings.mirror,
                onFailed = ::requestStopRecording,
            )
            _recordingSince.value = SystemClock.elapsedRealtime()
            withContext(NonCancellable) {
                delay(MIN_CLIP_MS)
                withTimeoutOrNull(MAX_CLIP_MS - MIN_CLIP_MS) { stopRequested.first { it } }
                suspendCancellableCoroutine { done -> pipeline.stopRecording { done.resume(Unit) } }
                _recordingSince.value = null
                sounds.recordStop()
                val ok = withContext(Dispatchers.IO) { encoder.finish() }
                if (ok) finishClip(job) else {
                    frontlit.clips.fileFor(job).delete()
                    show(R.string.notice_record_failed)
                }
            }
        }
        recordJob?.invokeOnCompletion { viewModelScope.launch { updateRestingLight() } }
    }

    private fun finishClip(job: ClipJob) {
        frontlit.scope.launch {
            show(if (frontlit.clips.finish(job)) R.string.notice_clip_saved else R.string.notice_save_failed)
        }
    }

    // Gallery

    fun delete(uris: Collection<Uri>) {
        viewModelScope.launch {
            if (!library.delete(uris)) show(R.string.notice_delete_failed)
        }
    }

    // Notices

    private fun show(@StringRes text: Int) {
        _notice.value = Notice(text)
    }

    fun noticeShown(notice: Notice) {
        _notice.update { if (it == notice) null else it }
    }

    override fun onCleared() {
        engine.release()
        pipeline.release()
        sounds.release()
    }

    companion object {
        private const val TAG = "CameraViewModel"
        private const val MAX_UNSAVED = 4
        private const val MIN_CLIP_MS = 700L
        private const val STEADY_MS = 3_000L
        private const val STEADY_LIT_MS = 3_800L
        const val MAX_CLIP_MS = 30_000L
    }
}
