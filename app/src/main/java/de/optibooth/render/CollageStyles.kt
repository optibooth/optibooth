package de.optibooth.render

import de.optibooth.settings.CollageColor
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle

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
    val forest: ForestScene.Colors = ForestScene.GREEN_FOREST,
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
    BRUSH("fonts/KaushanScript-Regular.ttf"),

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

/** Paper, inks and four accents that go together. */
internal class Palette(val paper: Int, val ink: Int, val date: Int, val accents: List<Int>)

internal object CollageStyles {

    private val WHITE = rgb(0xFFFFFF)
    private val CARD_WHITE = rgb(0xFAF8F2)
    private val GOLD = rgb(0xD2AF6A)

    private fun palette(paper: Int, ink: Int, date: Int, vararg accents: Int) = Palette(rgb(paper), rgb(ink), rgb(date), accents.map(::rgb))

    private val PALETTES = mapOf(
        CollageColor.CREAM to palette(0xF5F2EC, 0x1D1B19, 0x857A6D, 0xB08D57, 0x8FA58A, 0xC9807A, 0xE3B27E),
        CollageColor.SAND to palette(0xE8DCC7, 0x3A2F28, 0x8B5E45, 0xC9774F, 0x8B5E45, 0x7F9478, 0xFCFAF4),
        CollageColor.BLUSH to palette(0xF4DDD6, 0x5B2B35, 0x64785F, 0xC9807A, 0x8FA58A, 0xE3B27E, 0xFFFFFF),
        CollageColor.RED to palette(0x7A1626, 0xFFF3E4, 0xFFF3E4, 0xE7C27A, 0xFFF3E4, 0xF08A6B, 0x2F7D5B),
        CollageColor.PLUM to palette(0x3B1530, 0xFFF3E4, 0xFFB45C, 0xFF6F59, 0xFFB45C, 0xF7B7C6, 0xFFF3E4),
        CollageColor.NIGHT to palette(0x141B3A, 0xFFF3E4, 0xF6E7C4, 0xE7C27A, 0xF6E7C4, 0x8FA6E0, 0xFFFFFF),
        CollageColor.PETROL to palette(0x1F5C63, 0xFFF3E4, 0xFFC15E, 0xFF7A59, 0xFFC15E, 0xF9C6CF, 0xFFF3E4),
        CollageColor.GREEN to palette(0x1D4A37, 0xFCF6E8, 0xE6D3A3, 0xD2AF6A, 0xF6EEDC, 0x8DB89A, 0xE08A6B),
        CollageColor.BLACK to palette(0x17171A, 0xF5F2EC, 0xE8CFA0, 0xE8CFA0, 0xFFFFFF, 0x8A8A90, 0xD98C7A)
    )

    fun palette(color: CollageColor): Palette = PALETTES.getValue(color)

    /** The first kind of tree that stands out from the paper. */
    private fun treeOn(paper: Int, vararg kinds: ForestScene.Palette): ForestScene.Palette =
        kinds.firstOrNull { ColorMath.contrast(it.upper, paper) >= 1.5f } ?: kinds.last()

    private fun magazine(p: Palette) = StyleSpec(
        paper = p.paper,
        title = Lettering(CollageFont.SERIF, 1.18f, p.ink),
        date = DateLine(CollageFont.SANS, 0.21f, p.date, DateLine.Format.NUMBERS, tracking = 0.33f),
        print = PhotoEdge(),
        card = PhotoEdge(side = 14f, colors = listOf(WHITE), shadow = true),
        motif = PhotoEdge(),
        tilts = false,
        line = p.ink,
        tree = treeOn(p.paper, ForestScene.Palette.SAGE, ForestScene.Palette.FESTIVE)
    )

    private fun analog(p: Palette, color: CollageColor) = StyleSpec(
        paper = p.paper,
        grain = 60,
        title = Lettering(CollageFont.HAND, 1.25f, p.ink, rotation = -1.5f),
        date = DateLine(CollageFont.HAND, 0.42f, p.date, DateLine.Format.WORDS),
        print = PhotoEdge(side = 20f, shadow = true),
        card = PhotoEdge(
            sideShare = 0.055f, bottomShare = 0.19f, shadow = true,
            tape = if (color == CollageColor.SAND) argb(217, 166, 121, 200) else (p.accents[0] and 0xFFFFFF) or (0xD2 shl 24)
        ),
        motif = PhotoEdge(side = 13f, shadow = true),
        tilts = true,
        line = p.date,
        tree = treeOn(p.paper, ForestScene.Palette.SAGE, ForestScene.Palette.FESTIVE)
    )

    private fun festive(p: Palette) = StyleSpec(
        paper = p.paper,
        scene = StyleSpec.Scene.CONFETTI,
        title = Lettering(CollageFont.DISPLAY, 1.05f, p.ink),
        date = DateLine(CollageFont.SANS, 0.23f, p.date, DateLine.Format.CAPITALS, tracking = 0.2f),
        print = PhotoEdge(side = 16f, colors = listOf(if (ColorMath.lightness(p.paper) > 0.5f) WHITE else rgb(0xFFF3E4)), radius = 24f),
        card = PhotoEdge(side = 16f, colors = p.accents, radius = 14f),
        motif = PhotoEdge(side = 13f, colors = p.accents),
        tilts = true,
        line = GOLD,
        tree = treeOn(p.paper, ForestScene.Palette.FESTIVE, ForestScene.Palette.SAGE),
        confetti = p.accents
    )

    private fun forest(p: Palette, color: CollageColor) = StyleSpec(
        paper = p.paper,
        scene = StyleSpec.Scene.FOREST,
        title = Lettering(CollageFont.SCRIPT, 1.25f, p.ink),
        date = null,
        print = PhotoEdge(side = 20f, colors = listOf(CARD_WHITE), shadow = true),
        card = PhotoEdge(sideShare = 0.055f, bottomShare = 0.17f, colors = listOf(CARD_WHITE), shadow = true),
        motif = PhotoEdge(side = 13f, colors = listOf(CARD_WHITE), shadow = true),
        tilts = true,
        line = GOLD,
        tree = ForestScene.Palette.LIGHT,
        forest = if (color == CollageColor.GREEN) ForestScene.GREEN_FOREST else ForestScene.forestOf(p.paper),
        snowyTree = true
    )

    /** Film strip instead of paper, a dark shade of the color: see [Arrangement.Variant.film]. */
    private fun film(p: Palette, color: CollageColor) = analog(p, color).copy(
        paper = if (color == CollageColor.SAND) rgb(0x191512) else ColorMath.withLightness(p.paper, 0.09f, 0.6f),
        grain = 0,
        title = Lettering(CollageFont.HAND, 1.15f, rgb(0xF4EBDC)),
        date = DateLine(CollageFont.STAMP, 0.34f, rgb(0xFF8A3C), DateLine.Format.STAMP),
        print = PhotoEdge()
    )

    fun of(look: CollageLook): StyleSpec {
        val color = look.shownColor
        val p = palette(color)
        return when (look.style) {
            CollageStyle.MAGAZINE -> magazine(p)
            CollageStyle.ANALOG -> analog(p, color)
            CollageStyle.FESTIVE -> festive(p)
            CollageStyle.FOREST -> forest(p, color)
        }
    }

    fun of(arrangement: Arrangement, look: CollageLook): StyleSpec =
        if (arrangement.isFilm(look.style)) film(palette(look.shownColor), look.shownColor) else of(look)
}
