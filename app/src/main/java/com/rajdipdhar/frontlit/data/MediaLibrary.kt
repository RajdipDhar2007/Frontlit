package com.rajdipdhar.frontlit.data

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext

data class Shot(val uri: Uri, val takenAt: Long, val isVideo: Boolean)

/** Saves to, and reads back from, the phone's shared gallery. Only this app's own files are visible to it. */
class MediaLibrary(context: Context) {
    private val resolver: ContentResolver = context.contentResolver

    suspend fun savePhoto(file: File, takenAt: Long, index: Int): Uri =
        save(file, takenAt, "${stamp(takenAt)}_${String.format(Locale.ROOT, "%03d", index)}.jpg", video = false)

    suspend fun saveVideo(file: File, takenAt: Long, slowdown: Int): Uri =
        save(file, takenAt, "${stamp(takenAt)}_SLOW${slowdown}X.mp4", video = true)

    private suspend fun save(file: File, takenAt: Long, name: String, video: Boolean): Uri = withContext(Dispatchers.IO) {
        val collection = if (video) VIDEOS else IMAGES
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "Frontlit_$name")
            put(MediaStore.MediaColumns.MIME_TYPE, if (video) "video/mp4" else "image/jpeg")
            put(
                MediaStore.MediaColumns.RELATIVE_PATH,
                "${if (video) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES}/$FOLDER",
            )
            put(MediaStore.MediaColumns.DATE_TAKEN, takenAt)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: throw IOException("The gallery refused a new file")
        try {
            resolver.openFileDescriptor(uri, "w")?.use { opened ->
                val out = FileOutputStream(opened.fileDescriptor)
                file.inputStream().use { it.copyTo(out, 1 shl 16) }
                // The original is deleted next, so this copy has to be safe even if the battery dies now.
                opened.fileDescriptor.sync()
            } ?: throw IOException("The new gallery file could not be opened")
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            // Never leave a half-written file behind.
            resolver.delete(uri, null, null)
            throw e
        }
        uri
    }

    /** Everything taken with the app, newest first. */
    suspend fun load(): List<Shot> = withContext(Dispatchers.IO) {
        (query(IMAGES, false) + query(VIDEOS, true)).sortedByDescending { it.takenAt }
    }

    private fun query(collection: Uri, video: Boolean): List<Shot> {
        val columns = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DATE_ADDED,
        )
        val shots = ArrayList<Shot>()
        resolver.query(
            collection, columns, "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?", arrayOf("%/$FOLDER/%"), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val taken = if (c.isNull(1)) c.getLong(2) * 1000 else c.getLong(1)
                shots += Shot(ContentUris.withAppendedId(collection, c.getLong(0)), taken, video)
            }
        }
        return shots
    }

    suspend fun delete(uris: Collection<Uri>): Boolean = withContext(Dispatchers.IO) {
        uris.map { runCatching { resolver.delete(it, null, null) }.isSuccess }.all { it }
    }

    /** Emits whenever the gallery changes, including changes made by other apps. */
    fun changes(): Flow<Unit> = callbackFlow {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        resolver.registerContentObserver(IMAGES, true, observer)
        resolver.registerContentObserver(VIDEOS, true, observer)
        trySend(Unit)
        awaitClose { resolver.unregisterContentObserver(observer) }
    }.conflate()

    companion object {
        const val FOLDER = "Frontlit"
        private val IMAGES: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        private val VIDEOS: Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT)

        private fun stamp(at: Long): String = STAMP.format(Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()))
    }
}
