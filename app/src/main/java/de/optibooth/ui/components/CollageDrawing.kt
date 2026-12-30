package de.optibooth.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import de.optibooth.render.OverlayRenderer
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * [bmp] fill-cropped into slot [s] (its rotation, mirrored like the viewfinder), cut to [area], the
 * outline of the photo on the canvas. [zoom] ≥ 1 pops it.
 */
internal fun DrawScope.drawCover(bmp: Bitmap, s: OverlayRenderer.SlotRect, area: Path, mirrored: Boolean, alpha: Float = 1f, zoom: Float = 1f) {
    val bw = bmp.width.toFloat()
    val bh = bmp.height.toFloat()
    if (bw < 1f || bh < 1f || s.width < 1 || s.height < 1) return
    val cover = max(s.width / bw, s.height / bh)
    val srcW = (s.width / cover).roundToInt().coerceIn(1, bmp.width)
    val srcH = (s.height / cover).roundToInt().coerceIn(1, bmp.height)
    val pivot = Offset((s.left + s.right) / 2f, (s.top + s.bottom) / 2f)
    clipPath(area) {
        rotate(s.rotationDeg, pivot = pivot) {
            scale(if (mirrored) -zoom else zoom, zoom, pivot = pivot) {
                drawImage(
                    image = bmp.asImageBitmap(),
                    srcOffset = IntOffset(((bmp.width - srcW) / 2).coerceAtLeast(0), ((bmp.height - srcH) / 2).coerceAtLeast(0)),
                    srcSize = IntSize(srcW, srcH),
                    dstOffset = IntOffset(s.left, s.top),
                    dstSize = IntSize(s.width, s.height),
                    alpha = alpha,
                    filterQuality = FilterQuality.Low
                )
            }
        }
    }
}
