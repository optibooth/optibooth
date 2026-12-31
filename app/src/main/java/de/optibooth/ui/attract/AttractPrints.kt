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
import androidx.compose.ui.platform.LocalWindowInfo
import de.optibooth.core.DispatcherProvider
import de.optibooth.render.BitmapCodec
import de.optibooth.render.CollageShot
import de.optibooth.render.GpuEffectsRenderer
import de.optibooth.ui.LocalDispatchers
import kotlinx.coroutines.CancellationException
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

/** The prints of the attract mode, newest first; [shortSide] of the screen in px decides how large they are kept. */
@Stable
internal class AttractPrints(private val dispatchers: DispatcherProvider, shortSide: Int, private val shotsOf: suspend (File) -> List<CollageShot> = { emptyList() }) : WallPhotos {
    private val printPx = (shortSide * 0.42f).toInt().coerceIn(320, 800)
    private val largePx = (shortSide * 0.78f).toInt().coerceIn(560, 1_500)

    override var all by mutableStateOf<List<AttractPrint>>(emptyList())
        private set

    /** null: not known yet. */
    var hasGuestPhotos by mutableStateOf<Boolean?>(null)
        private set

    /** All photos are loaded that will be; before that [all] holds the first few. */
    override var isComplete by mutableStateOf(false)
        private set

    /** Photos that exist, also those too old to be in [all]. */
    private var existing by mutableStateOf<Set<File>>(emptySet())

    /** Must leave the screen at once. Others that are not in [all] any more may go when nobody sees it. */
    override fun isDeleted(print: AttractPrint): Boolean = print.file != null && print.file !in existing

    private var samples: List<AttractPrint> = emptyList()

    /** What the view flies to: photos of guests if there are any. */
    override val favorites: List<AttractPrint> get() = all.filter { it.file != null }.ifEmpty { all }

    suspend fun update(files: List<File>, loadSamples: suspend () -> List<Bitmap>) {
        existing = files.toSet()
        hasGuestPhotos = files.isNotEmpty()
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
        isComplete = true
    }

    /** [print] large enough to fill the screen; null if it cannot be read any more. */
    suspend fun large(print: AttractPrint): ImageBitmap? {
        val file = print.file ?: return print.sharp
        return withContext(dispatchers.default) {
            runCatching {
                BitmapCodec.decodeSampledBitmap(file, 2 * largePx)?.let { photo -> PrintArt.bake(photo, largePx).also { photo.recycle() } }
            }.getOrNull()
        }
    }

    /** Only as large as the photo itself, and only in the memory of the GPU: on a tablet one takes up to 25 MB. */
    override suspend fun closeUp(print: AttractPrint, longSide: Int): ImageBitmap? {
        val file = print.file ?: return print.sharp
        val side = longSide.coerceAtMost(MAX_CLOSE_UP_PX)
        return withContext(dispatchers.default) {
            runCatching {
                BitmapCodec.decodeSampledBitmap(file, 2 * side)?.let { photo ->
                    PrintArt.bake(photo, minOf(side, maxOf(photo.width, photo.height)), forGpu = true).also { photo.recycle() }
                }
            }.getOrNull()
        }
    }

    override suspend fun inside(print: AttractPrint): List<CollageShot> {
        val file = print.file ?: return emptyList()
        return runCatching { shotsOf(file) }.onFailure { if (it is CancellationException) throw it }.getOrDefault(emptyList())
    }

    override suspend fun closeUp(shot: CollageShot, longSide: (aspect: Float) -> Int): LargePhoto? = withContext(dispatchers.default) {
        runCatching {
            BitmapCodec.decodeSampledBitmap(shot.file, 2 * MAX_CLOSE_UP_PX)?.let { photo ->
                val aspect = photo.width / photo.height.coerceAtLeast(1).toFloat()
                val side = longSide(aspect).coerceAtMost(MAX_CLOSE_UP_PX).coerceAtMost(maxOf(photo.width, photo.height))
                // The look of the collage, or the photo would change its colors when it comes out of it.
                val looked = GpuEffectsRenderer.applyPhotoLook(photo, shot.look)
                val image = PrintArt.bake(looked, side, forGpu = true, mirrored = shot.mirrored)
                if (looked !== photo) looked.recycle()
                photo.recycle()
                LargePhoto(image, aspect)
            }
        }.getOrNull()
    }

    private suspend fun load(file: File): AttractPrint? = withContext(dispatchers.default) {
        runCatching {
            BitmapCodec.decodeSampledBitmap(file, 2 * printPx)?.let { photo -> printOf(file, photo).also { photo.recycle() } }
        }.getOrNull()
    }

    private fun printOf(file: File?, photo: Bitmap): AttractPrint {
        // Samples have no file to be read again for their close-up.
        val sharp = PrintArt.bake(photo, if (file == null) maxOf(photo.width, photo.height) else printPx)
        return AttractPrint(file, sharp, PrintArt.soften(sharp.asAndroidBitmap()), photo.width / photo.height.coerceAtLeast(1).toFloat(), PrintArt.colorsOf(photo))
    }

    private companion object {
        const val MAX_PRINTS = 24
        const val FIRST_PRINTS = 6

        /** Fewer guest photos are filled up with samples: the wall would repeat itself too soon. */
        const val ENOUGH_PRINTS = 6

        /** Bounds the memory on screens with very many pixels. */
        const val MAX_CLOSE_UP_PX = 2_800
    }
}

/** Keeps the prints up to date while it is on screen; [active] false: loads nothing. */
@Composable
internal fun rememberAttractPrints(
    active: Boolean,
    showPhotos: Boolean,
    loadPhotos: suspend () -> List<File>,
    shotsOf: suspend (File) -> List<CollageShot>,
    loadSamples: suspend () -> List<Bitmap>
): AttractPrints {
    val dispatchers = LocalDispatchers.current
    val screen = LocalWindowInfo.current.containerSize
    val shots by rememberUpdatedState(shotsOf)
    val prints = remember { AttractPrints(dispatchers, minOf(screen.width, screen.height)) { shots(it) } }
    val photos by rememberUpdatedState(loadPhotos)
    val samples by rememberUpdatedState(loadSamples)
    LaunchedEffect(active, showPhotos) {
        while (active) {
            // A list that cannot be read is no empty list: the next try decides.
            val files = if (!showPhotos) emptyList() else runCatching { photos() }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (files != null || prints.hasGuestPhotos == null) prints.update(files.orEmpty()) { samples() }
            delay(RELOAD_MS)
        }
    }
    return prints
}

private const val RELOAD_MS = 10_000L
