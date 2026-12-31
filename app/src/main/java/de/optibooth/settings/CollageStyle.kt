package de.optibooth.settings

import androidx.annotation.StringRes
import de.optibooth.R
import kotlinx.serialization.Serializable

/**
 * How a collage looks: paper, edges of the photos, lettering, decoration. Independent of the template,
 * which only says where the photos go. Names are persisted.
 */
@Serializable
enum class CollageStyle(@param:StringRes val labelRes: Int) {
    /** Paper and large photos, nothing else: the choice without decoration. */
    MAGAZINE(R.string.style_magazine),
    ANALOG(R.string.style_analog),
    FESTIVE(R.string.style_festive),
    FOREST(R.string.style_forest)
}

/** Colors of a collage; every style can wear every one of them. Names are persisted. */
@Serializable
enum class CollageColor(@param:StringRes val labelRes: Int) {
    CREAM(R.string.color_cream), SAND(R.string.color_sand), BLUSH(R.string.color_blush), RED(R.string.color_red), PLUM(R.string.color_plum),
    NIGHT(R.string.color_night), PETROL(R.string.color_petrol), GREEN(R.string.color_green), BLACK(R.string.color_black)
}

/** Kind of event: colors of [CollageStyle.FESTIVE] and the motifs on offer. Names are persisted. */
@Serializable
enum class Occasion(
    /** Templates made for this event; they lead the choice. */
    val motifs: List<CaptureMode>,
    /** What the festive style wears unless another color is chosen. */
    val color: CollageColor
) {
    PARTY(listOf(CaptureMode.SHAPE_STAR, CaptureMode.SHAPE_HEART, CaptureMode.MOSAIC_HEART), CollageColor.PLUM),
    CHRISTMAS(
        listOf(CaptureMode.SHAPE_TREE, CaptureMode.SHAPE_BAUBLE, CaptureMode.SHAPE_STAR, CaptureMode.MOSAIC_TREE, CaptureMode.MOSAIC_BAUBLE),
        CollageColor.RED
    ),
    NEW_YEAR(listOf(CaptureMode.COUNTDOWN_3, CaptureMode.SHAPE_STAR), CollageColor.NIGHT),
    WEDDING(listOf(CaptureMode.SHAPE_RINGS, CaptureMode.SHAPE_HEART, CaptureMode.MOSAIC_HEART), CollageColor.BLUSH),
    BIRTHDAY(listOf(CaptureMode.SHAPE_BALLOONS, CaptureMode.SHAPE_STAR), CollageColor.PETROL)
}

/** Tiles across a mosaic unless somebody chooses: few, so that faces stay large. */
const val MOSAIC_COLUMNS = 3

/** On offer: with fewer the outline cuts whole faces away, with more nobody recognizes one. */
val MOSAIC_COLUMNS_RANGE = 3..5

/** Everything about the look of a collage that is not its template. */
data class CollageLook(
    val style: CollageStyle = CollageStyle.MAGAZINE,
    val occasion: Occasion = Occasion.PARTY,
    /** null: the color the style brings along. */
    val color: CollageColor? = null,
    /** Tiles across a mosaic; other templates ignore it. */
    val mosaicColumns: Int = MOSAIC_COLUMNS
) {
    /** What of this shows on [mode]: looks that make no difference there are equal. */
    fun on(mode: CaptureMode): CollageLook = if (mode.isMosaic) this else copy(mosaicColumns = MOSAIC_COLUMNS)

    private val ownColor: CollageColor
        get() = when (style) {
            CollageStyle.MAGAZINE -> CollageColor.CREAM
            CollageStyle.ANALOG -> CollageColor.SAND
            CollageStyle.FESTIVE -> occasion.color
            CollageStyle.FOREST -> CollageColor.GREEN
        }

    val shownColor: CollageColor get() = color ?: ownColor

    /** What to store for [chosen]: the own color of the style follows it when the style changes. */
    fun colorFor(chosen: CollageColor): CollageColor? = chosen.takeIf { it != ownColor }
}

/** Which templates can be chosen where. */
object CollageChoice {
    private val SINGLE = listOf(CaptureMode.SINGLE, CaptureMode.BOOMERANG)
    private val ANY_EVENT = listOf(
        CaptureMode.POLAROID_FAN_3, CaptureMode.STRIP_3, CaptureMode.HERO_POLAROIDS_4, CaptureMode.POLAROID_4, CaptureMode.STORY_3
    )

    /** For guests, in picker order. [current] is always among them, so that the choice is visible. */
    fun forGuests(occasion: Occasion, current: CaptureMode? = null): List<CaptureMode> =
        (SINGLE + occasion.motifs + ANY_EVENT).let { if (current == null || current in it) it else it + current }

    /** The most photos one template takes. */
    val MAX_PHOTOS = CaptureMode.entries.maxOf { it.photoCount }

    /** For [photos] chosen in the gallery: the template of the event with the fewest gaps, preferably the one in use. */
    fun templateFor(photos: Int, settings: OptiboothSettings): CaptureMode {
        val offered = forGuests(settings.collageLook.occasion).filter { it.isComposite && it.photoCount >= photos }
        val inUse = settings.captureMode.takeIf { it.isComposite && it.photoCount >= photos }
        val gaps = { mode: CaptureMode -> mode.photoCount - photos }
        return (listOfNotNull(inUse) + offered).minByOrNull(gaps) ?: settings.captureMode
    }

    /** For photos that exist already: every motif, whatever the event. */
    fun forEditor(occasion: Occasion, current: CaptureMode? = null): List<CaptureMode> =
        (listOf(CaptureMode.SINGLE) + occasion.motifs + ANY_EVENT + Occasion.entries.flatMap { it.motifs } + listOfNotNull(current)).distinct()
}
