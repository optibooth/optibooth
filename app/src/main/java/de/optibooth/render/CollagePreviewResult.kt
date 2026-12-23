package de.optibooth.render

import android.graphics.Bitmap

/** Editable collage preview: the bitmap plus where each slot landed (tap hit-testing). */
data class CollagePreviewResult(
    val bitmap: Bitmap?,
    val canvasWidth: Int,
    val canvasHeight: Int,
    val slotRects: List<OverlayRenderer.SlotRect>
)
