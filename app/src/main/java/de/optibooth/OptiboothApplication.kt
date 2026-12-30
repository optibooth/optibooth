package de.optibooth

import coil3.request.addLastModifiedToFileCacheKey
import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class OptiboothApplication : Application(), SingletonImageLoader.Factory {
    override fun onCreate() {
        super.onCreate()
        de.optibooth.diagnostics.EventLog.install(this)
        de.optibooth.diagnostics.CrashLog.install(this)
    }

    /** Coil also decodes the first frame of boomerang clips (gallery tiles, attract slideshow). */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(VideoFrameDecoder.Factory()) }
            // A photo may be saved again under its name (new look, edited).
            .addLastModifiedToFileCacheKey(true)
            .build()
}
