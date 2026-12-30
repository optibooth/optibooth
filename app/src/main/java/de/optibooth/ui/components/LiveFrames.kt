package de.optibooth.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import de.optibooth.render.frame.FrameDesigns
import de.optibooth.render.frame.FramePlan
import de.optibooth.settings.EventDate
import de.optibooth.settings.OptiboothSettings
import de.optibooth.settings.isComposite
import de.optibooth.ui.BoothMotion
import kotlinx.coroutines.delay
import java.time.LocalDate
import kotlin.math.roundToInt

/** The frames as the live image needs them, made by the renderer of the result. */
interface LiveFrames {
    suspend fun plan(frameId: String, photoAspect: Float, text: String): FramePlan

    /** [text]: see [textOnFrame]. */
    suspend fun overlay(frameId: String, width: Int, height: Int, text: String): Bitmap?

    object None : LiveFrames {
        override suspend fun plan(frameId: String, photoAspect: Float, text: String) = FramePlan.over(photoAspect)
        override suspend fun overlay(frameId: String, width: Int, height: Int, text: String): Bitmap? = null
    }
}

/** What [frameId] prints on a photo, as the renderer does it: a collage with a title does not repeat it on every photo. */
internal fun OptiboothSettings.textOnFrame(frameId: String?): String =
    if (captureMode.isComposite && collageTitle.isNotEmpty() && frameId?.startsWith(FrameDesigns.PREFIX) == true) "" else frameText

/** What a frame is asked for: the photo has [photoAspect]; [single]: it is the whole result, not one photo of a collage. */
@Immutable
internal data class FrameRequest(
    val frameId: String,
    val photoAspect: Float,
    val text: String,
    val revision: Int,
    val single: Boolean = true,
    /** Frames may print it. */
    val day: LocalDate = EventDate.today()
)

/** The day, also for a booth that runs past midnight. */
@Composable
internal fun rememberToday(): LocalDate {
    var today by remember { mutableStateOf(EventDate.today()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(DAY_CHECK_MS)
            today = EventDate.today()
        }
    }
    return today
}

private const val DAY_CHECK_MS = 20_000L

/** A frame that is ready to be shown. Where the photo goes and what is drawn over it change only together. */
@Immutable
internal class FramePicture(val request: FrameRequest, val plan: FramePlan, val overlay: Bitmap?) {
    /** All of the picture is on the stage; else the frame lies on the part of the live image that the collage takes. */
    val whole: Boolean = request.single || plan != FramePlan.over(request.photoAspect)
}

/** Keeps the frame on show until the next one is complete: nothing jumps while it is being drawn. */
internal class FramePictureState {
    var current by mutableStateOf<FramePicture?>(null)
        private set

    /** [size]: how large the frame will be seen, in px. */
    suspend fun show(frames: LiveFrames, request: FrameRequest?, size: (FramePicture) -> Pair<Float, Float>) {
        if (request == null) {
            current = null
            return
        }
        if (current.let { it != null && it.request.text != request.text }) delay(TYPING_MS)
        val plan = frames.plan(request.frameId, request.photoAspect, request.text)
        val (w, h) = size(FramePicture(request, plan, null))
        val scale = minOf(1f, MAX_PX / maxOf(w, h, 1f))
        val overlayW = (w * scale).roundToInt()
        val overlayH = (h * scale).roundToInt()
        if (overlayW <= MIN_PX || overlayH <= MIN_PX) return // not laid out yet
        current = FramePicture(request, plan, frames.overlay(request.frameId, overlayW, overlayH, request.text))
    }

    private companion object {
        const val TYPING_MS = 300L
        const val MAX_PX = 1600f
        const val MIN_PX = 8
    }
}

/** The frame for [request], see [FramePictureState]. [place]: whatever [size] depends on. */
@Composable
internal fun rememberFramePicture(frames: LiveFrames, request: FrameRequest?, place: Any?, size: (FramePicture) -> Pair<Float, Float>): FramePicture? {
    val state = remember { FramePictureState() }
    LaunchedEffect(request, place) { state.show(frames, request, size) }
    return state.current
}

/** Wrapped, since "no frame" is a value too. */
internal class Leaving<T>(val value: T)

/**
 * One value melts into the next. What both have in common does not change at all, not even in brightness:
 * the shares add up to one. A dissolve that has begun is finished before the next.
 */
internal class Dissolve<T>(initial: T) {
    var shown by mutableStateOf(initial)
        private set
    private var leaving by mutableStateOf<Leaving<T>?>(null)
    private val progress = Animatable(1f)

    /** Of the layer that is drawn with [each]. */
    val compositing: CompositingStrategy get() = if (leaving == null) CompositingStrategy.Auto else CompositingStrategy.Offscreen

    suspend fun to(next: T) {
        if (next == shown) return
        progress.snapTo(0f)
        leaving = Leaving(shown)
        shown = next
        try {
            progress.animateTo(1f, BoothMotion.standard())
        } finally {
            leaving = null
        }
    }

    inline fun each(draw: (value: T, alpha: Float, blend: BlendMode) -> Unit) {
        val old = leaving ?: return draw(shown, 1f, BlendMode.SrcOver)
        draw(old.value, 1f - progress.value, BlendMode.SrcOver)
        draw(shown, progress.value, BlendMode.Plus)
    }
}

@Composable
internal fun <T> rememberDissolve(target: T): Dissolve<T> {
    val dissolve = remember { Dissolve(target) }
    val latest by rememberUpdatedState(target)
    LaunchedEffect(dissolve) { snapshotFlow { latest }.collect { dissolve.to(it) } }
    return dissolve
}
