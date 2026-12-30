package com.rajdipdhar.frontlit.video

import android.content.Context
import android.util.Log
import com.rajdipdhar.frontlit.data.MediaLibrary
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** What to do with a filmed clip. Stored in the file name so it survives the app being closed. */
data class ClipJob(val takenAt: Long, val slowdown: Int, val needsNewFrames: Boolean, val grainPercent: Int) {
    val fileName: String get() = "clip_${takenAt}_${slowdown}_${if (needsNewFrames) 1 else 0}_$grainPercent.mp4"

    companion object {
        /** Marks a clip that is already being given its second chance. */
        const val RETRY = "retry_"

        fun parse(name: String): ClipJob? {
            val parts = name.removePrefix(RETRY).removeSuffix(".mp4").split('_')
            if (parts.size != 5 || parts[0] != "clip") return null
            return ClipJob(
                takenAt = parts[1].toLongOrNull() ?: return null,
                slowdown = parts[2].toIntOrNull()?.takeIf { it in 1..16 } ?: return null,
                needsNewFrames = parts[3] == "1",
                grainPercent = parts[4].toIntOrNull() ?: return null,
            )
        }
    }
}

/** Turns filmed clips into slow motion one at a time and files them in the gallery. */
class ClipFinisher(context: Context, private val library: MediaLibrary) {
    private val folder = File(context.noBackupFilesDir, "clips")
    private val turn = Mutex()

    private val _progress = MutableStateFlow<Float?>(null)

    /** How far the current clip is, or null when there is nothing to do. */
    val progress: StateFlow<Float?> = _progress.asStateFlow()

    fun fileFor(job: ClipJob): File = File(folder.apply { mkdirs() }, job.fileName)

    /**
     * Finishes and saves the clip for [job]. Returns false if it could not be saved; the film is then
     * kept, and tried again the next time the app starts.
     */
    suspend fun finish(job: ClipJob, source: File = fileFor(job)): Boolean = turn.withLock {
        withContext(Dispatchers.IO) {
            val result = File(folder, "slow_${job.takenAt}.mp4")
            _progress.value = 0f
            try {
                SlowMotion.create(source, result, job.slowdown, job.needsNewFrames, job.grainPercent / 100f) {
                    _progress.value = it
                }
                library.saveVideo(result, job.takenAt, job.slowdown)
                source.delete()
                true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Codecs, the GPU and the gallery each fail with exception types of their own.
                Log.e(TAG, "Clip could not be finished", e)
                false
            } finally {
                result.delete()
                _progress.value = null
            }
        }
    }

    /** What an earlier run of the app left unfinished. Ask before anything new can be filmed. */
    fun leftovers(): List<File> = folder.listFiles().orEmpty().toList()

    /**
     * Finishes [files] from [leftovers]. A clip that has already failed here once is slowed down the
     * simplest way instead, and then let go, so a bad clip cannot trouble every start of the app.
     */
    suspend fun recover(files: List<File>) {
        for (file in files) {
            val job = ClipJob.parse(file.name)
            if (job == null || !SlowMotion.isPlayable(file)) {
                file.delete()
            } else if (file.name.startsWith(ClipJob.RETRY)) {
                finish(job.copy(needsNewFrames = false), file)
                file.delete()
            } else {
                val marked = File(folder, ClipJob.RETRY + file.name)
                if (file.renameTo(marked)) finish(job, marked)
            }
        }
    }

    private companion object {
        const val TAG = "ClipFinisher"
    }
}
