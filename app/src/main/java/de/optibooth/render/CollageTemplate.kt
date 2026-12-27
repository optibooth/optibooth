package de.optibooth.render

import de.optibooth.settings.PhotoQuality

/**
 * A collage template as plain data: [CollageLayout] places the photos, [CollageRenderer] draws the
 * layers. Neither asks which template it is. A new collage is a [CollageTemplate] in
 * [CollageTemplates]; only a look no block can draw yet is new code: a further [SlotLayout] or [Layer].
 */
internal data class CollageTemplate(
    val look: TemplateLook,
    val slots: SlotLayout,
    val canvas: CanvasShape = CanvasShape(),
    /** Kept free of photos at the top and bottom, for decoration and headlines. */
    val bands: Bands = Bands.NONE,
    /** Drawn before the photos, in this order. */
    val behind: List<Layer> = emptyList(),
    /** Drawn over the photos, in this order. */
    val front: List<Layer> = listOf(Layer.Footer),
    /** Edge of the photos that are not on a polaroid card. */
    val edge: PhotoEdge = PhotoEdge.SOFT,
    /** Holly on the corner of each polaroid card. */
    val cardSticker: Boolean = look.festive,
    /** Index of the slot that overlaps its neighbours; null = the later one is on top. */
    val topSlot: Int? = null,
    /** An empty slot is tilted like the photo that will fill it. */
    val tiltsEmptySlots: Boolean = false
) {
    /** The title has a band of its own below the photos. */
    val hasFooter: Boolean get() = Layer.Footer in front
}

/** Shares of the canvas height. */
internal data class Bands(val top: Float, val bottom: Float) {
    companion object {
        val NONE = Bands(0f, 0f)
    }
}

/** Width from the long or short side of the photo quality; height from [ratio], or the quality's own. */
internal data class CanvasShape(
    val side: Side = Side.LONG,
    val scale: Float = 1f,
    val minWidth: Int = 0,
    val ratio: Ratio? = null
) {
    enum class Side { LONG, SHORT }

    data class Ratio(val width: Int, val height: Int)

    fun size(quality: PhotoQuality): Pair<Int, Int> {
        val base = if (side == Side.LONG) quality.collageW else quality.collageH
        val w = (base * scale).toInt().coerceAtLeast(minWidth)
        return w to (ratio?.let { w * it.height / it.width } ?: quality.collageH)
    }
}

internal enum class PhotoEdge {
    /** Shadow, inner vignette and a thin border. */
    SOFT,

    /** Photo next to photo. */
    NONE,

    /** White mat of [CollageLayout.MAT_SHARE]. */
    MAT
}

/** One step of drawing a template. Positions are shares of the canvas. */
internal sealed interface Layer {
    /** Fills the [CollageTemplate.bands]. */
    data class Decoration(val deco: Deco) : Layer

    /** Foil sparkles between stacked photos. */
    data object Dividers : Layer
    data class Headline(val kind: HeadlineKind) : Layer

    /** Title below the photos. */
    data object Footer : Layer
    data class Title(
        val left: Float, val top: Float, val right: Float, val bottom: Float,
        val size: Float, val overPhoto: Boolean = false
    ) : Layer

    data class StringLights(val height: Float) : Layer

    /** Rust stripes with white sparkles along the top and bottom edge. */
    data object SparkleBands : Layer
    data class Sparkles(val gold: Boolean = false, val alpha: Float = 1f, val below: Float = 0f, val yieldsToFrames: Boolean = false) : Layer
    data class Stickers(
        val sticker: Sticker,
        val spots: List<Spot>,
        val sizeOf: SizeOf = SizeOf.WIDTH,
        val shadow: Shadow = Shadow.NONE,
        val alpha: Float = 1f,
        val yieldsToFrames: Boolean = false
    ) : Layer

    data class Forest(val scene: ForestScene.Scene, val front: Boolean = false) : Layer

    /** Darkens the center, so that a title is readable on any photo. */
    data object Scrim : Layer

    /** Gold star on the top of the mosaic shape. */
    data object ShapeStar : Layer

    /** Cap and bow of a bauble. */
    data object ShapeCap : Layer

    data class Spot(val x: Float, val y: Float, val size: Float, val rotation: Float = 0f)
    enum class SizeOf { WIDTH, SHORT_SIDE }
    enum class Shadow { NONE, SOFT, DEEP }
    enum class Sticker { HOLLY, BOW, WHITE_SNOWFLAKE, GOLD_SNOWFLAKE, RUST_SNOWFLAKE, ICE_SNOWFLAKE, GOLD_FIREWORK, ROSE_FIREWORK, ICE_FIREWORK }
}

/** Decoration set that fills the bands. */
internal enum class Deco(val bands: Bands) {
    PINE_GARLAND(Bands(0.11f, 0.075f)),
    STRING_LIGHTS(Bands(0.07f, 0.07f)),
    SNOWFLAKES(Bands(0.07f, 0.07f))
}

/** Texts of the year recaps, see [RecapHeadline]. */
internal enum class HeadlineKind { BADGE, ISSUE, YEAR }
