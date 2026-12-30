package com.rajdipdhar.frontlit

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.request.crossfade
import coil3.video.VideoFrameDecoder
import com.rajdipdhar.frontlit.capture.PhotoSaver
import com.rajdipdhar.frontlit.data.MediaLibrary
import com.rajdipdhar.frontlit.data.SettingsStore
import com.rajdipdhar.frontlit.film.FilmLooks
import com.rajdipdhar.frontlit.gl.BakedLuts
import com.rajdipdhar.frontlit.gl.PhotoDeveloper
import com.rajdipdhar.frontlit.video.ClipFinisher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Holds what must outlive the screen: photos and clips keep saving after the app is closed. */
class FrontlitApp : Application(), SingletonImageLoader.Factory {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val library by lazy { MediaLibrary(this) }
    val settings by lazy { SettingsStore(this) }
    val photoSaver by lazy { PhotoSaver(this, PhotoDeveloper(this), library) }
    val clips by lazy { ClipFinisher(this, library) }

    override fun onCreate() {
        super.onCreate()
        val leftovers = clips.leftovers()
        scope.launch {
            // Worked out ahead of time so that the first swipe through the looks is smooth.
            FilmLooks.all.forEach(BakedLuts::get)
            clips.recover(leftovers)
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.crossfade(true).build()
}
