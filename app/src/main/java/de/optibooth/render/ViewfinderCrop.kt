package de.optibooth.render

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Maps a collage slot's aspect ratio onto the live viewfinder.
 *
 * The live image is shown with "center crop" (fills the stage). The final collage crops each
 * photo to its slot ratio around the center (smart crop may shift towards faces). This returns the
 * stage-space rectangle that survives that crop, clipped to the visible stage.
 */
internal object ViewfinderCrop {

    /** Ratios closer than this are treated as "no visible crop". */
    const val TOLERANCE = 0.02f

    /** Displayed camera image letterboxed (ContentScale.Fit) in stage px — fully visible. */
    fun fitRect(stageW: Float, stageH: Float, imageAspect: Float): FloatArray {
        val scale = minOf(stageW / imageAspect, stageH)
        val dispW = imageAspect * scale
        val dispH = scale
        return floatArrayOf((stageW - dispW) / 2f, (stageH - dispH) / 2f, (stageW + dispW) / 2f, (stageH + dispH) / 2f)
    }

    /**
     * Stage point → normalized position inside the displayed image [rect] (0..1, clamped).
     * Taps must go through this: with Crop the image extends past the stage, so dividing by the
     * stage size would aim the AF point next to where the guest tapped.
     */
    fun stageToImage(x: Float, y: Float, rect: FloatArray): Pair<Float, Float> {
        val w = (rect[2] - rect[0]).coerceAtLeast(1e-3f)
        val h = (rect[3] - rect[1]).coerceAtLeast(1e-3f)
        return ((x - rect[0]) / w).coerceIn(0f, 1f) to ((y - rect[1]) / h).coerceIn(0f, 1f)
    }

    /** Inverse of [stageToImage]. */
    fun imageToStage(xNorm: Float, yNorm: Float, rect: FloatArray): Pair<Float, Float> =
        (rect[0] + xNorm * (rect[2] - rect[0])) to (rect[1] + yNorm * (rect[3] - rect[1]))

    /** Displayed camera image (ContentScale.Crop) in stage px — may extend beyond the stage. */
    fun imageRect(stageW: Float, stageH: Float, imageAspect: Float): FloatArray {
        val scale = max(stageW / imageAspect, stageH)
        val dispW = imageAspect * scale
        val dispH = scale
        return floatArrayOf((stageW - dispW) / 2f, (stageH - dispH) / 2f, (stageW + dispW) / 2f, (stageH + dispH) / 2f)
    }

    /** Camera image that fills the opening [area] of a frame, in the same px; reaches beyond it. */
    fun coverRect(area: FloatArray, imageAspect: Float): FloatArray {
        val r = imageRect(area[2] - area[0], area[3] - area[1], imageAspect)
        return floatArrayOf(area[0] + r[0], area[1] + r[1], area[0] + r[2], area[1] + r[3])
    }

    /**
     * Area of the camera image that ends up in a slot of [slotAspect] (centered crop), in stage
     * px, NOT clipped to the stage. Frames are composed for exactly this rect.
     */
    fun slotRect(stageW: Float, stageH: Float, imageAspect: Float, slotAspect: Float): FloatArray {
        val img = imageRect(stageW, stageH, imageAspect)
        val dispW = img[2] - img[0]
        val dispH = img[3] - img[1]
        val (cropW, cropH) = if (slotAspect < imageAspect) dispH * slotAspect to dispH else dispW to dispW / slotAspect
        val cx = stageW / 2f
        val cy = stageH / 2f
        return floatArrayOf(cx - cropW / 2f, cy - cropH / 2f, cx + cropW / 2f, cy + cropH / 2f)
    }

    /** @return [left, top, right, bottom] in stage px, or null if the slot shows the whole frame. */
    fun keepRect(stageW: Float, stageH: Float, imageAspect: Float, slotAspect: Float): FloatArray? {
        if (stageW <= 0f || stageH <= 0f || imageAspect <= 0f || slotAspect <= 0f) return null
        if (abs(slotAspect / imageAspect - 1f) < TOLERANCE) return null
        val r = slotRect(stageW, stageH, imageAspect, slotAspect)
        val left = r[0].coerceAtLeast(0f)
        val top = r[1].coerceAtLeast(0f)
        val right = r[2].coerceAtMost(stageW)
        val bottom = r[3].coerceAtMost(stageH)
        // crop wider/taller than what's visible on this screen → nothing extra is cut on-screen
        if (left <= 0.5f && top <= 0.5f && right >= stageW - 0.5f && bottom >= stageH - 0.5f) return null
        return floatArrayOf(left, top, right, bottom)
    }

    /** Human label for a ratio: 1:1, 3:4, 3:2, 16:9 … */
    fun ratioLabel(aspect: Float): String {
        val known = listOf(1f to "1:1", 4f / 3f to "4:3", 3f / 4f to "3:4", 3f / 2f to "3:2", 2f / 3f to "2:3", 16f / 9f to "16:9", 9f / 16f to "9:16", 5f / 4f to "5:4", 4f / 5f to "4:5")
        known.firstOrNull { abs(it.first / aspect - 1f) < 0.03f }?.let { return it.second }
        return if (aspect >= 1f) "${(aspect * 10).roundToInt() / 10f}:1" else "1:${((1f / aspect) * 10).roundToInt() / 10f}"
    }
}
