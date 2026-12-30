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

/** Kind of event: colors of [CollageStyle.FESTIVE] and the motifs on offer. Names are persisted. */
@Serializable
enum class Occasion(
    /** Templates made for this event; they lead the choice. */
    val motifs: List<CaptureMode>
) {
    PARTY(listOf(CaptureMode.SHAPE_STAR, CaptureMode.SHAPE_HEART)),
    CHRISTMAS(listOf(CaptureMode.SHAPE_TREE, CaptureMode.SHAPE_BAUBLE, CaptureMode.SHAPE_STAR)),
    NEW_YEAR(listOf(CaptureMode.COUNTDOWN_3, CaptureMode.SHAPE_STAR)),
    WEDDING(listOf(CaptureMode.SHAPE_RINGS, CaptureMode.SHAPE_HEART)),
    BIRTHDAY(listOf(CaptureMode.SHAPE_BALLOONS, CaptureMode.SHAPE_STAR))
}

/** Everything about the look of a collage that is not its template. */
data class CollageLook(val style: CollageStyle = CollageStyle.MAGAZINE, val occasion: Occasion = Occasion.PARTY)

/** Which templates can be chosen where. */
object CollageChoice {
    private val SINGLE = listOf(CaptureMode.SINGLE, CaptureMode.BOOMERANG)
    private val ANY_EVENT = listOf(
        CaptureMode.POLAROID_FAN_3, CaptureMode.STRIP_3, CaptureMode.HERO_POLAROIDS_4, CaptureMode.POLAROID_4, CaptureMode.STORY_3
    )

    /** For guests, in picker order. [current] is always among them, so that the choice is visible. */
    fun forGuests(occasion: Occasion, current: CaptureMode? = null): List<CaptureMode> =
        (SINGLE + occasion.motifs + ANY_EVENT).let { if (current == null || current in it) it else it + current }

    /** For photos that exist already: every motif, whatever the event. */
    fun forEditor(occasion: Occasion, current: CaptureMode? = null): List<CaptureMode> =
        (listOf(CaptureMode.SINGLE) + occasion.motifs + ANY_EVENT + Occasion.entries.flatMap { it.motifs } + listOfNotNull(current)).distinct()
}
