package de.optibooth.io

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File
import kotlin.math.max
import kotlin.math.min

/** Media helpers: which booth files are clips, and stills of them for previews/thumbnails. */
object MediaFiles {
    const val VIDEO_EXTENSION = "mp4"
    const val VIDEO_MIME = "video/mp4"

    fun isVideo(file: File): Boolean = file.extension.equals(VIDEO_EXTENSION, ignoreCase = true)

    fun isVideoName(name: String): Boolean = name.endsWith(".$VIDEO_EXTENSION", ignoreCase = true)

    fun mimeOf(file: File): String = when (file.extension.lowercase()) {
        VIDEO_EXTENSION -> VIDEO_MIME
        "webp" -> "image/webp"
        else -> "image/jpeg"
    }

    /** First frame of a clip, scaled to fit [maxDim]. */
    fun posterFrame(file: File, maxDim: Int): Bitmap? = runCatching {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.absolutePath)
            val w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val scale = if (w > 0 && h > 0) min(1f, maxDim.toFloat() / max(w, h)) else 1f
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1 && w > 0 && h > 0 && scale < 1f) {
                r.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, (w * scale).toInt(), (h * scale).toInt())
            } else {
                r.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
        } finally {
            r.release()
        }
    }.getOrNull()
}
