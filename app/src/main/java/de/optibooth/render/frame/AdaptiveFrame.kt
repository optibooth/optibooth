package de.optibooth.render.frame

import de.optibooth.R
import androidx.annotation.StringRes
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * "Anchored layers" frame model: a frame is a set of parts, each anchored to a corner, an edge
 * or the center, sized relative to the short side of the target. Layout never distorts motifs;
 * only pure bands may stretch (±[FrameLayout.MAX_STRETCH]); otherwise they repeat / distribute /
 * keep their ends and tile the middle.
 */
@Serializable
enum class FrameAnchor(@param:StringRes val labelRes: Int) {
    TOP_LEFT(R.string.anchor_top_left), TOP(R.string.anchor_top), TOP_RIGHT(R.string.anchor_top_right),
    LEFT(R.string.anchor_left), CENTER(R.string.anchor_center), RIGHT(R.string.anchor_right),
    BOTTOM_LEFT(R.string.anchor_bottom_left), BOTTOM(R.string.anchor_bottom), BOTTOM_RIGHT(R.string.anchor_bottom_right);

    /** Language-neutral name for part labels in stored frame manifests ("top left"). */
    val slug: String get() = name.lowercase().replace('_', ' ')

    val isLeft get() = this == TOP_LEFT || this == LEFT || this == BOTTOM_LEFT
    val isRight get() = this == TOP_RIGHT || this == RIGHT || this == BOTTOM_RIGHT
    val isTop get() = this == TOP_LEFT || this == TOP || this == TOP_RIGHT
    val isBottom get() = this == BOTTOM_LEFT || this == BOTTOM || this == BOTTOM_RIGHT

    /** Edge anchors carry bands/rows; corners and center only hold fixed motifs. */
    val isEdge get() = this == TOP || this == BOTTOM || this == LEFT || this == RIGHT
    val isHorizontalEdge get() = this == TOP || this == BOTTOM
}

@Serializable
enum class FrameFit(@param:StringRes val labelRes: Int) {
    FIXED(R.string.fit_fixed),
    STRETCH(R.string.fit_stretch),
    REPEAT(R.string.fit_repeat),
    DISTRIBUTE(R.string.fit_distribute),
    ENDS_TILE(R.string.fit_ends_tile)
}

/** One image of a part. [srcL]..[srcB] = crop in source pixels (also the size of the part file). */
@Serializable
data class FramePiece(
    val file: String,
    val srcL: Int,
    val srcT: Int,
    val srcR: Int,
    val srcB: Int
) {
    val w: Int get() = srcR - srcL
    val h: Int get() = srcB - srcT
}

@Serializable
data class FramePart(
    val id: String,
    val label: String,
    val anchor: FrameAnchor,
    val fit: FrameFit,
    /** Region the part occupies in the source frame (source px); drives insets and edge span. */
    val boundsL: Int,
    val boundsT: Int,
    val boundsR: Int,
    val boundsB: Int,
    /** FIXED/STRETCH/REPEAT/ENDS_TILE use the first piece; DISTRIBUTE cycles through all. */
    val pieces: List<FramePiece>,
    /** ENDS_TILE: fraction of the piece length kept fixed at each end. */
    val endCap: Float = 0.25f,
    /** Side of a frame closed all around: it reaches from corner to corner, which keep their size. */
    val betweenCorners: Boolean = false
)

@Serializable
data class AdaptiveFrame(
    val version: Int = 1,
    val sourceW: Int,
    val sourceH: Int,
    val parts: List<FramePart>,
    /** Hash of the inputs the decomposition was built from (source file / SVG text). */
    val sourceKey: String = "",
    /** Opening for the photo, if the frame closes around it; see [OpeningFinder]. */
    val opening: FrameWindow? = null
) {
    /** False: one piece goes all around the photo and cannot be taken apart for another format. */
    val adapts: Boolean get() = parts.none { p -> p.pieces.any { it.w >= sourceW * 0.97f && it.h >= sourceH * 0.97f } }
}

/** Draw instruction: copy [src] (piece-local px) of [file] into [dst] (target px). */
data class FrameDrawOp(
    val partId: String,
    val file: String,
    val srcL: Float,
    val srcT: Float,
    val srcR: Float,
    val srcB: Float,
    val dstL: Float,
    val dstT: Float,
    val dstR: Float,
    val dstB: Float
) {
    /** Horizontal / vertical scale factors (equal ⇒ undistorted). */
    val scaleX: Float get() = (dstR - dstL) / (srcR - srcL)
    val scaleY: Float get() = (dstB - dstT) / (srcB - srcT)
}

/**
 * Single source of truth for frame geometry. Used by single photos, collage slots, the live
 * viewfinder, frame tiles and the import preview — so every surface shows identical framing.
 */
object FrameLayout {

    /** Max. along-axis stretch for pure bands before falling back to "ends fixed, tile middle". */
    const val MAX_STRETCH = 0.15f

    fun layout(frame: AdaptiveFrame, targetW: Float, targetH: Float): List<FrameDrawOp> {
        if (targetW <= 0f || targetH <= 0f || frame.sourceW <= 0 || frame.sourceH <= 0) return emptyList()
        val k = min(targetW, targetH) / min(frame.sourceW, frame.sourceH).toFloat()
        val ops = ArrayList<FrameDrawOp>()
        for (part in frame.parts) {
            if (part.pieces.isEmpty()) continue
            val fit = if (!part.anchor.isEdge && part.fit != FrameFit.FIXED) FrameFit.FIXED else part.fit
            when (fit) {
                FrameFit.FIXED -> fixed(frame, part, k, targetW, targetH, ops)
                else -> edge(frame, part, fit, k, targetW, targetH, ops)
            }
        }
        return ops
    }

    // ------------------------------------------------------------------ fixed motifs

    private fun fixed(frame: AdaptiveFrame, part: FramePart, k: Float, tw: Float, th: Float, ops: MutableList<FrameDrawOp>) {
        val p = part.pieces.first()
        var w = p.w * k
        var h = p.h * k
        // a motif may never be larger than the target; shrink uniformly if needed
        val fitScale = min(1f, min(tw / w, th / h))
        w *= fitScale
        h *= fitScale
        val sw = frame.sourceW.toFloat()
        val sh = frame.sourceH.toFloat()
        // offset of the piece inside the part bounds (normally 0)
        val x = when {
            part.anchor.isLeft -> p.srcL * k
            part.anchor.isRight -> tw - (sw - p.srcR) * k - w
            else -> ((p.srcL + p.srcR) / 2f) / sw * tw - w / 2f
        }
        val y = when {
            part.anchor.isTop -> p.srcT * k
            part.anchor.isBottom -> th - (sh - p.srcB) * k - h
            else -> ((p.srcT + p.srcB) / 2f) / sh * th - h / 2f
        }
        val cx = x.coerceIn(min(0f, tw - w), max(0f, tw - w))
        val cy = y.coerceIn(min(0f, th - h), max(0f, th - h))
        ops += FrameDrawOp(part.id, p.file, 0f, 0f, p.w.toFloat(), p.h.toFloat(), cx, cy, cx + w, cy + h)
    }

    // ------------------------------------------------------------------ edge bands & rows

    /** Edge-local placement: u = along the edge, v = inward from the edge. */
    private class Edge(val frame: AdaptiveFrame, val anchor: FrameAnchor, val tw: Float, val th: Float) {
        val horizontal = anchor.isHorizontalEdge
        val length = if (horizontal) tw else th
        val srcLength = (if (horizontal) frame.sourceW else frame.sourceH).toFloat()

        fun along(p: FramePiece): Float = (if (horizontal) p.w else p.h).toFloat()
        fun across(p: FramePiece): Float = (if (horizontal) p.h else p.w).toFloat()
        fun srcAlongStart(p: FramePiece): Int = if (horizontal) p.srcL else p.srcT

        /** Distance of the piece from its edge in source px. */
        fun srcInset(p: FramePiece): Float = when (anchor) {
            FrameAnchor.TOP -> p.srcT.toFloat()
            FrameAnchor.BOTTOM -> (frame.sourceH - p.srcB).toFloat()
            FrameAnchor.LEFT -> p.srcL.toFloat()
            else -> (frame.sourceW - p.srcR).toFloat()
        }

        /** Piece-local src rect for an along-axis slice [a0, a1) (piece px). */
        fun srcSlice(p: FramePiece, a0: Float, a1: Float): FloatArray =
            if (horizontal) floatArrayOf(a0, 0f, a1, p.h.toFloat()) else floatArrayOf(0f, a0, p.w.toFloat(), a1)

        fun op(partId: String, p: FramePiece, src: FloatArray, u0: Float, u1: Float, v: Float, thickness: Float): FrameDrawOp {
            val (l, t, r, b) = when (anchor) {
                FrameAnchor.TOP -> listOf(u0, v, u1, v + thickness)
                FrameAnchor.BOTTOM -> listOf(u0, th - v - thickness, u1, th - v)
                FrameAnchor.LEFT -> listOf(v, u0, v + thickness, u1)
                else -> listOf(tw - v - thickness, u0, tw - v, u1)
            }
            return FrameDrawOp(partId, p.file, src[0], src[1], src[2], src[3], l, t, r, b)
        }
    }

    private fun edge(frame: AdaptiveFrame, part: FramePart, fit: FrameFit, k: Float, tw: Float, th: Float, ops: MutableList<FrameDrawOp>) {
        val e = Edge(frame, part.anchor, tw, th)
        val (b0, b1) = if (e.horizontal) part.boundsL to part.boundsR else part.boundsT to part.boundsB
        val spanStart = if (part.betweenCorners) b0 * k else b0 / e.srcLength * e.length
        val spanEnd = if (part.betweenCorners) e.length - (e.srcLength - b1) * k else b1 / e.srcLength * e.length
        val span = max(1f, spanEnd - spanStart)
        val p = part.pieces.first()
        val natural = e.along(p) * k
        when (fit) {
            FrameFit.DISTRIBUTE -> distribute(e, part, k, spanStart, span, ops)
            FrameFit.REPEAT -> repeat(e, part.id, p, k, spanStart, span, ops)
            FrameFit.STRETCH -> {
                val f = span / natural
                if (abs(f - 1f) <= MAX_STRETCH) {
                    val src = e.srcSlice(p, 0f, e.along(p))
                    ops += e.op(part.id, p, src, spanStart, spanStart + span, e.srcInset(p) * k, e.across(p) * k)
                } else if (part.betweenCorners) {
                    fromTheMiddle(e, part.id, p, k, spanStart, span, ops)
                } else {
                    endsTile(e, part, p, k, spanStart, span, ops)
                }
            }
            else -> endsTile(e, part, p, k, spanStart, span, ops)
        }
    }

    /**
     * Side of a closed frame in another format: what is printed on it, mostly in the middle, stays whole.
     * A shorter side loses its ends, a longer one goes on with them.
     */
    private fun fromTheMiddle(e: Edge, partId: String, p: FramePiece, k: Float, start: Float, span: Float, ops: MutableList<FrameDrawOp>) {
        val len = e.along(p)
        val inset = e.srcInset(p) * k
        val thickness = e.across(p) * k
        fun draw(a0: Float, a1: Float, u0: Float) {
            ops += e.op(partId, p, e.srcSlice(p, a0, a1), u0, u0 + (a1 - a0) * k, inset, thickness)
        }
        val natural = len * k
        if (span <= natural) {
            val lost = (len - span / k) / 2f
            draw(lost, len - lost, start)
            return
        }
        val side = (span - natural) / 2f
        draw(0f, len, start + side)
        val end = max(1f, len * SIDE_END)
        var done = 0f
        while (side - done > 0.01f) {
            val a = min(end, (side - done) / k)
            draw(end - a, end, start + side - done - a * k)
            draw(len - end, len - end + a, start + side + natural + done)
            done += a * k
        }
    }

    /** Share of a side that is repeated where it has to grow. */
    private const val SIDE_END = 0.1f

    /** Tile the piece along the span; uniform scale so an integer number of tiles fits exactly. */
    private fun repeat(e: Edge, partId: String, p: FramePiece, k: Float, start: Float, span: Float, ops: MutableList<FrameDrawOp>) {
        val natural = e.along(p) * k
        val n = max(1, (span / natural).roundToInt())
        val s = span / (n * natural)
        val tile = span / n
        val thickness = e.across(p) * k * s
        val src = e.srcSlice(p, 0f, e.along(p))
        for (i in 0 until n) ops += e.op(partId, p, src, start + i * tile, start + (i + 1) * tile, e.srcInset(p) * k, thickness)
    }

    /** Keep both ends at natural scale, tile the middle (last tile cropped, never scaled). */
    private fun endsTile(e: Edge, part: FramePart, p: FramePiece, k: Float, start: Float, span: Float, ops: MutableList<FrameDrawOp>) {
        val len = e.along(p)
        val cap = (part.endCap.coerceIn(0.05f, 0.45f) * len)
        val capPx = cap * k
        val inset = e.srcInset(p) * k
        if (span < 2f * capPx + 1f) {
            // shorter than both ends: show the whole piece uniformly scaled (no distortion)
            val s = span / (len * k)
            ops += e.op(part.id, p, e.srcSlice(p, 0f, len), start, start + span, inset * s, e.across(p) * k * s)
            return
        }
        val thickness = e.across(p) * k
        ops += e.op(part.id, p, e.srcSlice(p, 0f, cap), start, start + capPx, inset, thickness)
        ops += e.op(part.id, p, e.srcSlice(p, len - cap, len), start + span - capPx, start + span, inset, thickness)
        val midSrc = len - 2f * cap
        if (midSrc <= 0.5f) return
        val midPx = midSrc * k
        val remaining = span - 2f * capPx
        val n = ceil(remaining / midPx).toInt()
        var u = start + capPx
        for (i in 0 until n) {
            val drawPx = min(midPx, start + span - capPx - u)
            if (drawPx <= 0.01f) break
            val srcLen = drawPx / k
            ops += e.op(part.id, p, e.srcSlice(p, cap, cap + srcLen), u, u + drawPx, inset, thickness)
            u += drawPx
        }
    }

    /** Motif row: keep source spacing, cycle motifs, shrink uniformly instead of overlapping more. */
    private fun distribute(e: Edge, part: FramePart, k: Float, start: Float, span: Float, ops: MutableList<FrameDrawOp>) {
        val pieces = part.pieces.sortedBy { e.srcAlongStart(it) }
        val centers = pieces.map { e.srcAlongStart(it) + e.along(it) / 2f }
        val srcSpacing = if (pieces.size >= 2) (centers.last() - centers.first()) / (pieces.size - 1) else e.along(pieces.first())
        val spacing = max(1f, srcSpacing * k)
        val n = max(1, (span / spacing).roundToInt())
        val slot = span / n
        val s = min(1f, slot / spacing)
        for (i in 0 until n) {
            val p = pieces[i % pieces.size]
            val len = e.along(p) * k * s
            val thickness = e.across(p) * k * s
            val cu = start + (i + 0.5f) * slot
            ops += e.op(part.id, p, e.srcSlice(p, 0f, e.along(p)), cu - len / 2f, cu + len / 2f, e.srcInset(p) * k, thickness)
        }
    }
}

/** One manual correction: the part's region (normalized 0..1 of the source) and the user's choice. */
@Serializable
data class PartCorrection(
    val l: Float,
    val t: Float,
    val r: Float,
    val b: Float,
    val anchor: FrameAnchor,
    val fit: FrameFit
)

/** Persisted separately from the (rebuildable) decomposition, so rebuilds never lose them. */
@Serializable
data class FrameCorrectionsFile(
    val version: Int = 1,
    val parts: List<PartCorrection> = emptyList()
)

/**
 * Carries manual anchor/fit corrections across re-decompositions. Parts are matched by region
 * overlap (IoU), not by index, so corrections survive when the part count or order changes.
 */
object FrameCorrections {

    /** Minimum intersection-over-union for a correction to apply to a rebuilt part. */
    const val MIN_IOU = 0.5f

    fun fromFrame(frame: AdaptiveFrame): List<PartCorrection> {
        val sw = frame.sourceW.toFloat().coerceAtLeast(1f)
        val sh = frame.sourceH.toFloat().coerceAtLeast(1f)
        return frame.parts.map {
            PartCorrection(it.boundsL / sw, it.boundsT / sh, it.boundsR / sw, it.boundsB / sh, it.anchor, it.fit)
        }
    }

    /**
     * Only the parts of [edited] whose anchor/fit differ from the automatic result [auto]
     * (matched by overlap), so later rule changes still reach parts the user never touched.
     */
    fun diff(auto: AdaptiveFrame?, edited: AdaptiveFrame): List<PartCorrection> {
        val all = fromFrame(edited)
        if (auto == null) return all
        val autoNorm = fromFrame(auto)
        return all.filter { e ->
            val match = autoNorm.maxByOrNull { iou(e.l, e.t, e.r, e.b, it.l, it.t, it.r, it.b) }
                ?.takeIf { iou(e.l, e.t, e.r, e.b, it.l, it.t, it.r, it.b) >= MIN_IOU }
            match == null || match.anchor != e.anchor || match.fit != e.fit
        }
    }

    /** Corrections from [old] that belong to none of [frame]'s parts (e.g. other SVG text variants). */
    fun unrelated(old: List<PartCorrection>, frame: AdaptiveFrame): List<PartCorrection> {
        val parts = fromFrame(frame)
        return old.filter { c -> parts.none { iou(c.l, c.t, c.r, c.b, it.l, it.t, it.r, it.b) >= MIN_IOU } }
    }

    fun apply(frame: AdaptiveFrame, corrections: List<PartCorrection>): AdaptiveFrame {
        if (corrections.isEmpty() || frame.parts.isEmpty()) return frame
        val sw = frame.sourceW.toFloat().coerceAtLeast(1f)
        val sh = frame.sourceH.toFloat().coerceAtLeast(1f)
        val candidates = ArrayList<Triple<Int, Int, Float>>()
        frame.parts.forEachIndexed { pi, p ->
            val pl = p.boundsL / sw
            val pt = p.boundsT / sh
            val pr = p.boundsR / sw
            val pb = p.boundsB / sh
            corrections.forEachIndexed { ci, c ->
                val v = iou(pl, pt, pr, pb, c.l, c.t, c.r, c.b)
                if (v >= MIN_IOU) candidates += Triple(pi, ci, v)
            }
        }
        if (candidates.isEmpty()) return frame
        val partTaken = BooleanArray(frame.parts.size)
        val corrTaken = BooleanArray(corrections.size)
        val chosen = arrayOfNulls<PartCorrection>(frame.parts.size)
        for ((pi, ci, _) in candidates.sortedByDescending { it.third }) {
            if (partTaken[pi] || corrTaken[ci]) continue
            partTaken[pi] = true
            corrTaken[ci] = true
            chosen[pi] = corrections[ci]
        }
        return frame.copy(parts = frame.parts.mapIndexed { i, p ->
            chosen[i]?.let { p.copy(anchor = it.anchor, fit = it.fit) } ?: p
        })
    }

    fun iou(al: Float, at: Float, ar: Float, ab: Float, bl: Float, bt: Float, br: Float, bb: Float): Float {
        val iw = min(ar, br) - max(al, bl)
        val ih = min(ab, bb) - max(at, bt)
        if (iw <= 0f || ih <= 0f) return 0f
        val inter = iw * ih
        val union = (ar - al) * (ab - at) + (br - bl) * (bb - bt) - inter
        return if (union > 0f) inter / union else 0f
    }
}
