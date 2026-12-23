package de.optibooth.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.optibooth.camera.FocusArea
import de.optibooth.render.ViewfinderCrop
import de.optibooth.ui.AfStatus
import de.optibooth.ui.StatusGreen
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.flow.StateFlow

/**
 * Corner marks on the live image. White: the face the camera follows, or where it searches.
 * Green: this is sharp.
 */
@Stable
internal class FocusMarks(
    private val shown: State<ImmutableList<FocusArea>>,
    private val color: State<Color>,
    private val alpha: State<Float>,
    private val faces: State<List<FocusArea>>,
    private val faceColor: State<Color>
) {
    /**
     * Autofocus of the running shot.
     * @param imageRect the whole camera image in drawing coordinates (left, top, right, bottom)
     * @param px drawing units per screen pixel, so the marks keep their size in a zoomed view
     */
    fun drawFocus(scope: DrawScope, imageRect: FloatArray, mirrored: Boolean, px: Float = 1f) {
        if (alpha.value <= 0f) return
        for (area in shown.value) scope.drawMark(area.rectOn(imageRect, mirrored), color.value, alpha.value, px)
    }

    /** Faces in the running live image; they give way to the marks of [drawFocus]. */
    fun drawFaces(scope: DrawScope, imageRect: FloatArray, mirrored: Boolean, px: Float = 1f, visibility: Float = 1f) {
        val a = (1f - alpha.value) * visibility
        if (a <= 0f) return
        for (face in faces.value) scope.drawMark(face.rectOn(imageRect, mirrored), faceColor.value, a, px)
    }
}

/** Without a known position, or once the camera gave up, there is nothing to mark. */
internal fun focusMarksVisible(status: AfStatus?, areas: List<FocusArea>): Boolean =
    areas.isNotEmpty() && (status == AfStatus.FOCUSING || status == AfStatus.SUCCESS)

@Composable
internal fun rememberFocusMarks(status: AfStatus?, areas: ImmutableList<FocusArea>, facesFlow: StateFlow<List<FocusArea>>): FocusMarks {
    val visible = focusMarksVisible(status, areas)
    // the last marks stay while they fade out
    val shown = remember { mutableStateOf(areas) }
    var sharp by remember { mutableStateOf(false) }
    if (visible) {
        shown.value = areas
        sharp = status == AfStatus.SUCCESS
    }
    val color = animateColorAsState(if (sharp) StatusGreen else Color.White, tween(120), label = "focusMarkColor")
    val alpha = animateFloatAsState(if (visible) 1f else 0f, tween(if (visible) 120 else 220), label = "focusMarkAlpha")
    // read while drawing only: faces move with every live frame
    val faces = facesFlow.collectAsStateWithLifecycle()
    val faceColor = animateColorAsState(if (status == AfStatus.SUCCESS) StatusGreen else Color.White, tween(120), label = "faceMarkColor")
    return remember(shown, color, alpha, faces, faceColor) { FocusMarks(shown, color, alpha, faces, faceColor) }
}

/** This area on the camera image drawn at [imageRect]. */
internal fun FocusArea.rectOn(imageRect: FloatArray, mirrored: Boolean): Rect {
    val (cx, cy) = ViewfinderCrop.imageToStage(if (mirrored) 1f - x else x, y, imageRect)
    val halfW = width * (imageRect[2] - imageRect[0]) / 2f
    val halfH = height * (imageRect[3] - imageRect[1]) / 2f
    return Rect(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
}

private fun DrawScope.drawMark(area: Rect, color: Color, alpha: Float, px: Float) {
    val min = 44.dp.toPx() * px // an eye far away is a dot
    val halfW = maxOf(area.width, min) / 2f
    val halfH = maxOf(area.height, min) / 2f
    val arm = minOf(16.dp.toPx() * px, minOf(halfW, halfH) * 0.6f)
    val c = area.center
    val corners = Path().apply {
        for ((sx, sy) in listOf(-1f to -1f, 1f to -1f, 1f to 1f, -1f to 1f)) {
            val corner = Offset(c.x + sx * halfW, c.y + sy * halfH)
            moveTo(corner.x - sx * arm, corner.y)
            lineTo(corner.x, corner.y)
            lineTo(corner.x, corner.y - sy * arm)
        }
    }
    fun stroke(widthDp: Float) = Stroke(widthDp.dp.toPx() * px, cap = StrokeCap.Round, join = StrokeJoin.Round)
    drawPath(corners, Color.Black.copy(alpha = 0.35f * alpha), style = stroke(5f)) // readable on bright pictures
    drawPath(corners, color.copy(alpha = 0.9f * alpha), style = stroke(3f))
}
