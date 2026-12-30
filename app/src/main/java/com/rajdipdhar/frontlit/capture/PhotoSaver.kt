package com.rajdipdhar.frontlit.capture

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import com.rajdipdhar.frontlit.camera.RawPhoto
import com.rajdipdhar.frontlit.data.MediaLibrary
import com.rajdipdhar.frontlit.gl.PhotoDeveloper
import com.rajdipdhar.frontlit.gl.PhotoRecipe
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Develops a raw photo, keeps its camera details, and files it in the gallery. */
class PhotoSaver(private val context: Context, private val developer: PhotoDeveloper, private val library: MediaLibrary) {

    suspend fun save(raw: RawPhoto, recipe: PhotoRecipe, takenAt: Long, index: Int): Uri {
        val file = withContext(Dispatchers.IO) { File.createTempFile("photo", ".jpg", context.cacheDir) }
        try {
            val picture = developer.develop(listOf(raw.jpeg) + raw.more, recipe)
            withContext(Dispatchers.IO) {
                val written = file.outputStream().buffered().use { picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
                picture.recycle()
                if (!written) throw IOException("The photo could not be written")
                copyDetails(raw.jpeg, file, takenAt)
            }
            return library.savePhoto(file, takenAt, index)
        } finally {
            withContext(Dispatchers.IO) { file.delete() }
        }
    }

    private fun copyDetails(original: ByteArray, file: File, takenAt: Long) {
        val from = ExifInterface(ByteArrayInputStream(original))
        ExifInterface(file).apply {
            for (tag in KEPT) from.getAttribute(tag)?.let { setAttribute(tag, it) }
            val at = Instant.ofEpochMilli(takenAt).atZone(ZoneId.systemDefault())
            val time = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT).format(at)
            val offset = DateTimeFormatter.ofPattern("xxx", Locale.ROOT).format(at)
            for (tag in listOf(ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED)) {
                setAttribute(tag, time)
            }
            for (tag in listOf(ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL)) setAttribute(tag, offset)
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            setAttribute(ExifInterface.TAG_SOFTWARE, "Frontlit")
            saveAttributes()
        }
    }

    private companion object {
        const val QUALITY = 97
        val KEPT = listOf(
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FOCAL_LENGTH,
            ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_APERTURE_VALUE,
            ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_BRIGHTNESS_VALUE,
            ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_METERING_MODE,
        )
    }
}
