package de.optibooth.render

import de.optibooth.settings.CollageStyle
import de.optibooth.settings.PhotoQuality

/**
 * Where the photos and the text of a collage go, as plain data: [CollageLayout] places them, a
 * [StyleSpec] gives them their look. A new template is an [Arrangement] in [CollageTemplates].
 *
 * Lengths are units of a canvas that is [width] x [height] units large.
 */
internal data class Arrangement(
    val width: Float,
    val height: Float,
    val canvas: CanvasShape,
    val title: TitlePlace,
    /** In paint order: later ones lie on top. */
    val photos: List<Place>,
    /** Drawing that belongs to the arrangement in every style. */
    val motif: Motif = Motif.NONE,
    /** Area of [motif] around the photos, kept free of decoration. */
    val motifBox: Box? = null,
    /** White edge around photos without a card, at most. */
    val printEdge: Float = 0f,
    /** Trees in front of the winter forest. */
    val trees: List<ForestScene.Tree> = emptyList(),
    /** Styles that arrange this one differently. */
    val variants: Map<CollageStyle, Variant> = emptyMap()
) {
    data class Variant(val photos: List<Place>, val film: Boolean = false, val titleWidth: Float? = null)

    fun photosIn(style: CollageStyle): List<Place> = variants[style]?.photos ?: photos
    fun titleIn(style: CollageStyle): TitlePlace = variants[style]?.titleWidth?.let { title.copy(maxWidth = it) } ?: title
    fun isFilm(style: CollageStyle): Boolean = variants[style]?.film == true
}

/** Middle and baseline of the first text line; longer texts shrink to [maxWidth]. */
internal data class TitlePlace(val x: Float, val baseline: Float, val size: Float, val maxWidth: Float)

internal data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** One photo of [w] x [h] around ([x], [y]). */
internal data class Place(
    val shot: Int,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val rotation: Float = 0f,
    val kind: Kind = Kind.PRINT,
    val shape: PhotoShape = PhotoShape.RECT,
    val tilt: Float = 0f,
    /** The photo is a tile of this larger [shape]. */
    val mosaic: Box? = null
) {
    enum class Kind {
        /** Lies on the paper. */
        PRINT,

        /** On a card of its own, like a polaroid. */
        CARD,

        /** In the outline of [shape]. */
        MOTIF
    }

    companion object {
        fun print(shot: Int, left: Float, top: Float, w: Float, h: Float) = Place(shot, left + w / 2f, top + h / 2f, w, h)
        fun card(shot: Int, x: Float, y: Float, w: Float, h: Float, rotation: Float) = Place(shot, x, y, w, h, rotation, Kind.CARD)
        fun motif(shot: Int, x: Float, y: Float, w: Float, h: Float, shape: PhotoShape, tilt: Float = 0f) =
            Place(shot, x, y, w, h, 0f, Kind.MOTIF, shape, tilt)
    }
}

/** Tiles across a mosaic; few, so that faces stay large. */
const val MOSAIC_COLUMNS = 3

internal enum class Motif { NONE, MOSAIC, TREE, BAUBLES, RINGS, BALLOONS, COUNTDOWN }

/** Width from the long or short side of the photo quality; height from [ratio]. */
internal data class CanvasShape(val side: Side, val ratio: Ratio, val scale: Float = 1f) {
    enum class Side { LONG, SHORT }

    data class Ratio(val width: Int, val height: Int)

    fun size(quality: PhotoQuality): Pair<Int, Int> {
        val w = ((if (side == Side.LONG) quality.collageW else quality.collageH) * scale).toInt()
        return w to w * ratio.height / ratio.width
    }
}
