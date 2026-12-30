package de.optibooth.ui.components

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import de.optibooth.render.frame.FramePlan

/** The frames as the live image needs them, made by the renderer of the result. */
interface LiveFrames {
    suspend fun plan(frameId: String, photoAspect: Float): FramePlan
    suspend fun overlay(frameId: String, width: Int, height: Int): Bitmap?

    object None : LiveFrames {
        override suspend fun plan(frameId: String, photoAspect: Float) = FramePlan.over(photoAspect)
        override suspend fun overlay(frameId: String, width: Int, height: Int): Bitmap? = null
    }
}

/** How [frameId] and a photo of [photoAspect] become one picture; null: the frame just lies on the photo. */
@Composable
internal fun rememberFramePlan(frames: LiveFrames, frameId: String?, photoAspect: Float, revision: Int): FramePlan? {
    var plan by remember { mutableStateOf<Pair<String, FramePlan>?>(null) }
    LaunchedEffect(frameId, photoAspect, revision) {
        plan = frameId?.let { it to frames.plan(it, photoAspect) }
    }
    return plan?.takeIf { it.first == frameId }?.second?.takeIf { it != FramePlan.over(photoAspect) }
}
