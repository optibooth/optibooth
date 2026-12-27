package de.optibooth.render

import de.optibooth.render.OverlayRenderer.SlotRect
import de.optibooth.settings.mosaicColumns
import de.optibooth.settings.mosaicPhotosForGrid
import kotlin.math.max
import kotlin.math.min

/** Places the photos of a template. Photos are 3:2 unless a layout says otherwise. */
internal sealed interface SlotLayout {

    /** The canvas without the footer; [reserves] stay free of photos. */
    class Area(val w: Int, val h: Int, val reserves: CollageLayout.DecorationReserves, val mosaicGrid: Int) {
        val short = min(w, h)
        val pad = (short * 0.032f).toInt()
        val gap = (short * 0.020f).toInt()
        val top = max(pad, reserves.top)
        val usableH = max(1, h - top - max(pad, reserves.bottom))
    }

    fun place(area: Area): List<SlotRect>

    /** Equal cells; [cells] may span several of them. [columnGaps]: distance between the columns in gaps. */
    data class Grid(val columns: Int, val rows: Int, val cells: List<Cell> = rowByRow(columns, rows), val columnGaps: Int = 1) : SlotLayout {
        data class Cell(val column: Int, val row: Int, val shot: Int, val columnSpan: Int = 1, val rowSpan: Int = 1)

        override fun place(area: Area): List<SlotRect> = with(area) {
            val columnGap = gap * columnGaps
            val cellW = (w - 2 * pad - (columns - 1) * columnGap) / columns
            val cellH = (usableH - (rows - 1) * gap) / rows
            cells.map {
                fit3by2(
                    pad + it.column * (cellW + columnGap), top + it.row * (cellH + gap),
                    cellW * it.columnSpan + columnGap * (it.columnSpan - 1), cellH * it.rowSpan + gap * (it.rowSpan - 1), it.shot
                )
            }
        }

        private companion object {
            fun rowByRow(columns: Int, rows: Int) = List(columns * rows) { Cell(it % columns, it / columns, it) }
        }
    }

    /** One large photo on the left ([heroWidth] of the canvas), a grid of small ones on the right. */
    data class HeroAndGrid(val heroWidth: Float, val columns: Int, val rows: Int) : SlotLayout {
        override fun place(area: Area): List<SlotRect> = with(area) {
            val heroW = (w * heroWidth).toInt()
            val right = pad + heroW + gap
            val cellW = (w - right - pad - (columns - 1) * gap) / columns
            val cellH = (usableH - (rows - 1) * gap) / rows
            listOf(fit3by2(pad, top, heroW, usableH, 0)) + List(columns * rows) {
                fit3by2(right + it % columns * (cellW + gap), top + it / columns * (cellH + gap), cellW, cellH, it + 1)
            }
        }
    }

    /** One large photo on the left, a column of tilted polaroids on the right. */
    data class HeroAndCards(val heroWidth: Float, val rotations: List<Float>) : SlotLayout {
        override fun place(area: Area): List<SlotRect> = with(area) {
            val heroW = (w * heroWidth).toInt()
            val right = pad + heroW + gap * 2
            val rightW = w - right - pad
            val cellH = (usableH - gap * (rotations.size - 1)) / rotations.size
            val cardW = (rightW * 0.86f).toInt()
            val cardH = (cellH * 0.80f).toInt()
            listOf(fit3by2(pad, top, heroW, usableH, 0)) + rotations.mapIndexed { i, rotation ->
                fit3by2(right + (rightW - cardW) / 2, top + i * (cellH + gap) + (cellH - cardH) / 3, cardW, cardH, i + 1, rotation, polaroid = true)
            }
        }
    }

    /** Large photo with a narrow one next to it, a row of [tiles] below. */
    data class HeroAndRow(val heroWidth: Float, val heroHeight: Float, val tiles: Int) : SlotLayout {
        override fun place(area: Area): List<SlotRect> = with(area) {
            val heroH = (usableH * heroHeight).toInt()
            val heroW = (w * heroWidth).toInt() - pad / 2
            val sideX = pad + heroW + gap
            val tileW = (w - 2 * pad - (tiles - 1) * gap) / tiles
            listOf(fit3by2(pad, top, heroW, heroH, 0), fit3by2(sideX, top, w - sideX - pad, heroH, 1)) + List(tiles) {
                fit3by2(pad + it * (tileW + gap), top + heroH + gap, tileW, usableH - heroH - gap, it + 2)
            }
        }
    }

    /** Two columns of tilted polaroids, one per entry of [rotations]. */
    data class CardGrid(val rotations: List<Float>) : SlotLayout {
        override fun place(area: Area): List<SlotRect> = with(area) {
            val rows = (rotations.size + 1) / 2
            val outer = (short * 0.065f).toInt()
            val outerV = max(outer, reserves.vertical / 2 + outer / 2)
            val cellW = (w - 2 * outer - gap * 2) / 2
            val cellH = max(1, h - 2 * outerV - gap * 2 * (rows - 1)) / rows
            val cardW = (cellW * 0.84f).toInt()
            val cardH = (cellH * 0.78f).toInt()
            rotations.mapIndexed { i, rotation ->
                fit3by2(
                    outer + i % 2 * (cellW + gap * 2) + (cellW - cardW) / 2, outerV + i / 2 * (cellH + gap * 2) + (cellH - cardH) / 3,
                    cardW, cardH, i, rotation, polaroid = true
                )
            }
        }
    }

    /** 2x2 photos that fill the canvas up to a hairline, in the ratio of the canvas. */
    data object FullBleed : SlotLayout {
        override fun place(area: Area): List<SlotRect> = with(area) {
            val seam = max(1, (short * 0.003f).toInt())
            val cellW = (w - seam) / 2
            val cellH = (h - seam) / 2
            listOf(
                SlotRect(0, 0, cellW, cellH, 0), SlotRect(cellW + seam, 0, w, cellH, 1),
                SlotRect(0, cellH + seam, cellW, h, 2), SlotRect(cellW + seam, cellH + seam, w, h, 3)
            )
        }
    }

    /** Free positions as shares of the canvas, one photo each. */
    data class Placed(val places: List<Place>) : SlotLayout {
        sealed interface Place

        /** Outer edge including the mat. */
        data class Matted(val left: Float, val top: Float, val right: Float, val bottom: Float) : Place

        /** Square polaroid, [width] of the canvas width. ([x], [y]) is its center, or with [hangs] the middle of its top edge. */
        data class Card(val x: Float, val y: Float, val width: Float, val rotation: Float = 0f, val hangs: Boolean = false) : Place

        override fun place(area: Area): List<SlotRect> = with(area) {
            places.mapIndexed { i, place ->
                when (place) {
                    is Matted -> {
                        val mat = (w * CollageLayout.MAT_SHARE).toInt()
                        SlotRect(
                            (w * place.left).toInt() + mat, (h * place.top).toInt() + mat,
                            (w * place.right).toInt() - mat, (h * place.bottom).toInt() - mat, i
                        )
                    }
                    is Card -> {
                        val size = (w * place.width).toInt()
                        val left = (w * place.x).toInt() - size / 2
                        val top = (h * place.y).toInt() - if (place.hangs) 0 else size / 2
                        SlotRect(left, top, left + size, top + size, i, place.rotation, polaroidStyle = true)
                    }
                }
            }
        }
    }

    /** Three photos on a film strip; the renderer tilts the strip as a whole by [TILT_DEG]. */
    data object Filmstrip : SlotLayout {
        const val TILT_DEG = -2.5f

        /** Inner margins (fraction of the strip width) between sprockets and photos. */
        const val INNER_LEFT = 0.125f
        const val INNER_RIGHT = 0.14f

        /** Left, top, right, bottom of the strip before the tilt. */
        fun strip(w: Int, h: Int): FloatArray {
            val stripW = w * 0.66f
            val stripH = h * 0.90f
            val left = (w - stripW) / 2f
            val top = (h - stripH) / 2f
            return floatArrayOf(left, top, left + stripW, top + stripH)
        }

        override fun place(area: Area): List<SlotRect> {
            val (left, top, right, bottom) = strip(area.w, area.h)
            val stripW = right - left
            val stripH = bottom - top
            val innerLeft = left + stripW * INNER_LEFT
            val innerW = (right - stripW * INNER_RIGHT - innerLeft).toInt()
            val gap = (stripH * 0.022f).toInt()
            val padV = (stripH * 0.035f).toInt()
            val cellH = ((stripH - 2 * padV - 2 * gap) / 3f).toInt()
            return List(3) { fit3by2(innerLeft.toInt(), (top + padV + it * (cellH + gap)).toInt(), innerW, cellH, it) }
        }
    }

    /** Square tiles in the outline of [shape]; the mosaic setting gives their size. */
    data class Mosaic(val shape: ShapeGeometry.Shape) : SlotLayout {
        override fun place(area: Area): List<SlotRect> =
            ShapeGeometry.tiles(shape, area.w, area.h, mosaicColumns(area.mosaicGrid), mosaicPhotosForGrid(area.mosaicGrid))
    }

    companion object {
        /** Largest 3:2 rectangle in the middle of the box. */
        private fun fit3by2(x: Int, y: Int, boxW: Int, boxH: Int, shot: Int, rotation: Float = 0f, polaroid: Boolean = false): SlotRect {
            val ratio = 1.5f
            val wide = boxW.toFloat() / boxH.coerceAtLeast(1) > ratio
            val w = if (wide) (boxH * ratio).toInt() else boxW
            val h = if (wide) boxH else (boxW / ratio).toInt()
            val left = x + (boxW - w) / 2
            val top = y + (boxH - h) / 2
            return SlotRect(left, top, left + w, top + h, shot, rotation, polaroid)
        }
    }
}
