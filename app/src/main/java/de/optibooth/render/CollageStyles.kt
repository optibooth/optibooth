package de.optibooth.render

import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.Occasion

internal fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

private fun rgb(hex: Int): Int = hex or (0xFF shl 24)

/** Look of a collage as plain data. Colors are packed ARGB, lengths units of the [Arrangement]. */
internal data class StyleSpec(
    val paper: Int,
    /** Visible fibers of the paper, 0..255. */
    val grain: Int = 0,
    val scene: Scene = Scene.NONE,
    val title: Lettering,
    val date: DateLine?,
    /** Edge of photos that lie on the paper, on a card, in a motif. */
    val print: PhotoEdge,
    val card: PhotoEdge,
    val motif: PhotoEdge,
    /** Cards lie crooked, as if put down by hand. */
    val tilts: Boolean,
    /** Threads, caps and other small parts of a motif. */
    val line: Int,
    /** Needles of the tree that carries photos. */
    val tree: ForestScene.Palette,
    val snowyTree: Boolean = false,
    /** Colors of the confetti. */
    val confetti: List<Int> = emptyList()
) {
    enum class Scene { NONE, CONFETTI, FOREST }
}

internal enum class CollageFont(val asset: String) {
    SERIF("fonts/CormorantGaramond-SemiBold.ttf"),
    DISPLAY("fonts/DMSerifDisplay-Regular.ttf"),
    HAND("fonts/Caveat-SemiBold.ttf"),
    SCRIPT("fonts/GreatVibes-Regular.ttf"),
    SANS("fonts/Jost-Medium.ttf"),

    /** Like the date a camera burns into a film. */
    STAMP("fonts/ShareTechMono-Regular.ttf")
}

/** [size] and [tracking] relative to the size of the title place. */
internal data class Lettering(val font: CollageFont, val size: Float, val color: Int, val rotation: Float = 0f)

internal data class DateLine(
    val font: CollageFont, val size: Float, val color: Int, val format: Format, val tracking: Float = 0f
) {
    enum class Format { NUMBERS, WORDS, CAPITALS, STAMP }
}

internal data class PhotoEdge(
    /** Width on all sides: fixed, or a share of the photo's width. */
    val side: Float = 0f,
    val sideShare: Float = 0f,
    /** Below the photo, as a share of its height; 0 = like the sides. */
    val bottomShare: Float = 0f,
    /** Take turns from photo to photo. */
    val colors: List<Int> = listOf(rgb(0xFCFAF4)),
    /** Corner radius of the photo. */
    val radius: Float = 0f,
    val shadow: Boolean = false,
    /** Color of a strip of adhesive tape. */
    val tape: Int? = null
) {
    fun color(index: Int): Int = colors[index % colors.size]
}

internal object CollageStyles {

    private val WHITE = rgb(0xFFFFFF)
    private val CARD_WHITE = rgb(0xFAF8F2)
    private val GOLD = rgb(0xD2AF6A)

    private val MAGAZINE = rgb(0x1D1B19).let { ink ->
        StyleSpec(
            paper = rgb(0xF5F2EC),
            title = Lettering(CollageFont.SERIF, 1.18f, ink),
            date = DateLine(CollageFont.SANS, 0.21f, rgb(0x857A6D), DateLine.Format.NUMBERS, tracking = 0.33f),
            print = PhotoEdge(),
            card = PhotoEdge(side = 14f, colors = listOf(WHITE), shadow = true),
            motif = PhotoEdge(),
            tilts = false,
            line = ink,
            tree = ForestScene.Palette.SAGE
        )
    }

    private val ANALOG = StyleSpec(
        paper = rgb(0xE8DCC7),
        grain = 60,
        title = Lettering(CollageFont.HAND, 1.25f, rgb(0x3A2F28), rotation = -1.5f),
        date = DateLine(CollageFont.HAND, 0.42f, rgb(0x8B5E45), DateLine.Format.WORDS),
        print = PhotoEdge(side = 20f, shadow = true),
        card = PhotoEdge(sideShare = 0.055f, bottomShare = 0.19f, shadow = true, tape = argb(217, 166, 121, 200)),
        motif = PhotoEdge(side = 13f, shadow = true),
        tilts = true,
        line = rgb(0x8B5E45),
        tree = ForestScene.Palette.SAGE
    )

    private val FOREST = StyleSpec(
        paper = rgb(0x1D4A37),
        scene = StyleSpec.Scene.FOREST,
        title = Lettering(CollageFont.SCRIPT, 1.25f, rgb(0xFCF6E8)),
        date = null,
        print = PhotoEdge(side = 20f, colors = listOf(CARD_WHITE), shadow = true),
        card = PhotoEdge(sideShare = 0.055f, bottomShare = 0.17f, colors = listOf(CARD_WHITE), shadow = true),
        motif = PhotoEdge(side = 13f, colors = listOf(CARD_WHITE), shadow = true),
        tilts = true,
        line = GOLD,
        tree = ForestScene.Palette.LIGHT,
        snowyTree = true
    )

    /** Film strip instead of paper: see [Arrangement.Variant.film]. */
    val FILM = ANALOG.copy(
        paper = rgb(0x191512),
        grain = 0,
        title = Lettering(CollageFont.HAND, 1.15f, rgb(0xF4EBDC)),
        date = DateLine(CollageFont.STAMP, 0.34f, rgb(0xFF8A3C), DateLine.Format.STAMP),
        print = PhotoEdge()
    )

    private fun festive(paper: Int, colors: List<Int>, ink: Int = 0xFFF3E4, date: Int = colors[1]): StyleSpec {
        val palette = colors.map(::rgb)
        return StyleSpec(
            paper = rgb(paper),
            scene = StyleSpec.Scene.CONFETTI,
            title = Lettering(CollageFont.DISPLAY, 1.05f, rgb(ink)),
            date = DateLine(CollageFont.SANS, 0.23f, rgb(date), DateLine.Format.CAPITALS, tracking = 0.2f),
            print = PhotoEdge(side = 16f, colors = listOf(rgb(0xFFF3E4)), radius = 24f),
            card = PhotoEdge(side = 16f, colors = palette, radius = 14f),
            motif = PhotoEdge(side = 13f, colors = palette),
            tilts = true,
            line = GOLD,
            tree = ForestScene.Palette.FESTIVE,
            confetti = palette
        )
    }

    private val FESTIVE = mapOf(
        Occasion.PARTY to festive(0x3B1530, listOf(0xFF6F59, 0xFFB45C, 0xF7B7C6, 0xFFF3E4)),
        Occasion.CHRISTMAS to festive(0x7A1626, listOf(0xE7C27A, 0xFFF3E4, 0xF08A6B, 0x2F7D5B)),
        Occasion.NEW_YEAR to festive(0x141B3A, listOf(0xE7C27A, 0xF6E7C4, 0x8FA6E0, 0xFFFFFF)),
        Occasion.WEDDING to festive(0xF4DDD6, listOf(0xC9807A, 0x8FA58A, 0xE3B27E, 0xFFFFFF), ink = 0x5B2B35, date = 0x64785F),
        Occasion.BIRTHDAY to festive(0x1F5C63, listOf(0xFF7A59, 0xFFC15E, 0xF9C6CF, 0xFFF3E4))
    )

    fun of(style: CollageStyle, occasion: Occasion): StyleSpec = when (style) {
        CollageStyle.MAGAZINE -> MAGAZINE
        CollageStyle.ANALOG -> ANALOG
        CollageStyle.FESTIVE -> FESTIVE.getValue(occasion)
        CollageStyle.FOREST -> FOREST
    }

    fun of(arrangement: Arrangement, look: CollageLook): StyleSpec =
        if (arrangement.isFilm(look.style)) FILM else of(look.style, look.occasion)
}
