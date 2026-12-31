package de.optibooth.ui.attract

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import de.optibooth.core.DispatcherProvider
import de.optibooth.render.BitmapCodec
import de.optibooth.ui.LocalDispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

/** A photo ready to be shown as a print. Kept as the same object while the photo exists. */
@Immutable
internal class AttractPrint(
    /** null: a sample, not a guest photo. */
    val file: File?,
    val sharp: ImageBitmap,
    /** Out of focus. */
    val soft: ImageBitmap,
    val aspect: Float,
    val colors: PhotoColors
)

/** The prints of the attract mode, newest first. */
@Stable
internal class AttractPrints(private val dispatchers: DispatcherProvider) {
    var all by mutableStateOf<List<AttractPrint>>(emptyList())
        private set

    /** null: not known yet. */
    var hasGuestPhotos by mutableStateOf<Boolean?>(null)
        private set

    private var samples: List<AttractPrint> = emptyList()

    /** What the view flies to: photos of guests if there are any. */
    val favorites: List<AttractPrint> get() = all.filter { it.file != null }.ifEmpty { all }

    suspend fun update(files: List<File>, loadSamples: suspend () -> List<Bitmap>) {
        hasGuestPhotos = files.isNotEmpty()
        // Deleted photos go at once, before anything is loaded.
        val wanted = files.take(MAX_PRINTS)
        if (all.any { it.file != null && it.file !in wanted }) all = all.filter { it.file == null || it.file in wanted }
        val known = all.mapNotNull { p -> p.file?.let { it to p } }.toMap()
        val guests = mutableListOf<AttractPrint>()
        for (file in wanted) {
            val print = known[file] ?: load(file) ?: continue
            guests += print
            // The first ones do not wait for the last.
            if (guests.size == FIRST_PRINTS && known.isEmpty()) all = guests.toList()
        }
        if (guests.size < ENOUGH_PRINTS && samples.isEmpty()) {
            samples = loadSamples().map { bmp -> withContext(dispatchers.default) { printOf(null, bmp) } }
        }
        val next = guests + samples.take((ENOUGH_PRINTS - guests.size).coerceAtLeast(0))
        if (next != all) all = next
    }

    /** [print] large enough to fill the screen; null if it cannot be read any more. */
    suspend fun large(print: AttractPrint): ImageBitmap? {
        val file = print.file ?: return print.sharp
        return withContext(dispatchers.default) {
            runCatching {
                BitmapCodec.decodeSampledBitmap(file, LARGE_DECODE_PX)?.let { photo -> PrintArt.bake(photo, LARGE_PX).also { photo.recycle() } }
            }.getOrNull()
        }
    }

    private suspend fun load(file: File): AttractPrint? = withContext(dispatchers.default) {
        runCatching {
            BitmapCodec.decodeSampledBitmap(file, PRINT_DECODE_PX)?.let { photo -> printOf(file, photo).also { photo.recycle() } }
        }.getOrNull()
    }

    private fun printOf(file: File?, photo: Bitmap): AttractPrint {
        val sharp = PrintArt.bake(photo, PRINT_PX)
        return AttractPrint(file, sharp, PrintArt.soften(sharp.asAndroidBitmap()), photo.width / photo.height.coerceAtLeast(1).toFloat(), PrintArt.colorsOf(photo))
    }

    private companion object {
        const val MAX_PRINTS = 24
        const val FIRST_PRINTS = 6

        /** Fewer guest photos are filled up with samples: the wall would repeat itself too soon. */
        const val ENOUGH_PRINTS = 6
        const val PRINT_PX = 800
        const val PRINT_DECODE_PX = 1_600
        const val LARGE_PX = 1_500
        const val LARGE_DECODE_PX = 3_000
    }
}

/** Keeps the prints up to date while it is on screen; [active] false: loads nothing. */
@Composable
internal fun rememberAttractPrints(
    active: Boolean,
    showPhotos: Boolean,
    loadPhotos: suspend () -> List<File>,
    loadSamples: suspend () -> List<Bitmap>
): AttractPrints {
    val dispatchers = LocalDispatchers.current
    val prints = remember { AttractPrints(dispatchers) }
    val photos by rememberUpdatedState(loadPhotos)
    val samples by rememberUpdatedState(loadSamples)
    LaunchedEffect(active, showPhotos) {
        while (active) {
            val files = if (showPhotos) runCatching { photos() }.getOrDefault(emptyList()) else emptyList()
            prints.update(files) { samples() }
            delay(RELOAD_MS)
        }
    }
    return prints
}

private const val RELOAD_MS = 10_000L
