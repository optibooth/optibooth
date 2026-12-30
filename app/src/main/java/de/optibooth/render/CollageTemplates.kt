package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.MOSAIC_COLUMNS
import de.optibooth.settings.isSingleFrame
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

/** Every template as an [Arrangement]. Looks are in [CollageStyles]. */
internal object CollageTemplates {

    private val CARD = CanvasShape(CanvasShape.Side.LONG, CanvasShape.Ratio(4, 3))
    private val SQUARE = CanvasShape(CanvasShape.Side.SHORT, CanvasShape.Ratio(1, 1))
    private val PORTRAIT = CanvasShape(CanvasShape.Side.SHORT, CanvasShape.Ratio(4, 5))

    private fun tree(palette: ForestScene.Palette, x: Float, height: Float) = ForestScene.Tree(palette, x, 1.015f, height)
    private val GREEN = ForestScene.Palette.GREEN
    private val GOLD = ForestScene.Palette.GOLD
    private val CREAM = ForestScene.Palette.CREAM
    private val DARK = ForestScene.Palette.DARK
    private val WIDE_TREES = listOf(
        tree(GREEN, 0.96f, 0.20f), tree(GOLD, 0.04f, 0.19f), tree(CREAM, 0.15f, 0.11f), tree(DARK, 0.27f, 0.07f),
        tree(DARK, 0.73f, 0.075f), tree(CREAM, 0.85f, 0.10f)
    )

    /** Three cards like a hand of cards; as a magazine page three tall photos side by side. */
    private val FAN = Arrangement(
        1600f, 1200f, CARD, TitlePlace(800f, 158f, 118f, 1360f),
        listOf(Place.card(0, 350f, 690f, 500f, 610f, -6f), Place.card(2, 1250f, 690f, 500f, 610f, 6f), Place.card(1, 800f, 665f, 500f, 610f, 0f)),
        trees = listOf(
            tree(GREEN, 0.975f, 0.27f), tree(GOLD, 0.02f, 0.25f), tree(CREAM, 0.10f, 0.15f), tree(DARK, 0.33f, 0.10f),
            tree(GREEN, 0.53f, 0.085f), tree(DARK, 0.68f, 0.10f), tree(CREAM, 0.905f, 0.14f)
        ),
        variants = mapOf(CollageStyle.MAGAZINE to Arrangement.Variant(List(3) { Place.print(it, 80f + it * 488f, 320f, 464f, 760f) }))
    )

    /** Room for the white edges between the photos; without edges they are larger. */
    private val STRIP = Arrangement(
        620f, 1800f, CanvasShape(CanvasShape.Side.SHORT, CanvasShape.Ratio(31, 90), scale = 0.65f), TitlePlace(310f, 1630f, 92f, 530f),
        List(3) { Place.print(it, 34f, 34f + it * 495f, 552f, 460f) },
        printEdge = 8f,
        trees = listOf(
            tree(GOLD, 0.07f, 0.085f), tree(GREEN, 0.94f, 0.095f), tree(CREAM, 0.22f, 0.055f), tree(DARK, 0.80f, 0.05f),
            tree(CREAM, 0.67f, 0.035f), tree(DARK, 0.36f, 0.04f)
        ),
        variants = mapOf(
            CollageStyle.MAGAZINE to Arrangement.Variant(List(3) { Place.print(it, 34f, 34f + it * 490f, 552f, 470f) }),
            CollageStyle.ANALOG to Arrangement.Variant(List(3) { Place.print(it, 74f, 40f + it * 496f, 472f, 470f) }, film = true, titleWidth = 440f)
        )
    )

    private val HERO = Arrangement(
        1600f, 1200f, CARD, TitlePlace(800f, 125f, 100f, 1360f),
        listOf(
            Place.print(0, 110f, 235f, 1380f, 715f),
            Place.card(1, 390f, 965f, 290f, 250f, -4f), Place.card(2, 800f, 985f, 290f, 250f, 2f), Place.card(3, 1210f, 965f, 290f, 250f, 5f)
        ),
        printEdge = 20f,
        trees = listOf(
            tree(GREEN, 0.965f, 0.24f), tree(GOLD, 0.035f, 0.23f), tree(CREAM, 0.11f, 0.15f), tree(DARK, 0.37f, 0.10f),
            tree(GREEN, 0.63f, 0.10f), tree(DARK, 0.885f, 0.13f)
        )
    )

    private val MIX = Arrangement(
        1600f, 1200f, CARD, TitlePlace(800f, 112f, 98f, 1360f),
        listOf(
            Place.card(0, 470f, 452f, 545f, 340f, -4f), Place.card(1, 1130f, 442f, 545f, 340f, 3f),
            Place.card(2, 490f, 910f, 545f, 340f, 3.5f), Place.card(3, 1120f, 905f, 545f, 340f, -3f)
        ),
        trees = listOf(tree(GREEN, 0.98f, 0.20f), tree(GOLD, 0.02f, 0.19f), tree(CREAM, 0.50f, 0.10f), tree(DARK, 0.455f, 0.07f))
    )

    /** Room for the white edges between the photos; without edges they are larger. */
    private val STORY = Arrangement(
        1080f, 1920f, CanvasShape(CanvasShape.Side.SHORT, CanvasShape.Ratio(9, 16)), TitlePlace(540f, 1748f, 120f, 960f),
        listOf(Place.print(0, 48f, 48f, 984f, 844f), Place.print(1, 48f, 940f, 468f, 652f), Place.print(2, 564f, 940f, 468f, 652f)),
        printEdge = 12f,
        trees = listOf(tree(GREEN, 0.97f, 0.085f), tree(GOLD, 0.03f, 0.08f), tree(CREAM, 0.14f, 0.05f), tree(DARK, 0.84f, 0.045f)),
        variants = mapOf(
            CollageStyle.MAGAZINE to Arrangement.Variant(
                listOf(Place.print(0, 48f, 48f, 984f, 860f), Place.print(1, 48f, 932f, 480f, 660f), Place.print(2, 552f, 932f, 480f, 660f))
            )
        )
    )

    private fun heart(shot: Int, x: Float, y: Float, w: Float, tilt: Float) = Place.motif(shot, x, y, w, w * 0.95f, PhotoShape.HEART, tilt)

    private val HEARTS = Arrangement(
        1200f, 1200f, SQUARE, TitlePlace(600f, 125f, 96f, 1040f),
        listOf(heart(0, 440f, 640f, 780f, -5f), heart(1, 925f, 415f, 440f, 9f), heart(2, 915f, 895f, 460f, -6f)),
        trees = listOf(tree(GREEN, 0.97f, 0.13f), tree(GOLD, 0.03f, 0.13f), tree(CREAM, 0.12f, 0.08f), tree(DARK, 0.62f, 0.06f), tree(CREAM, 0.24f, 0.06f))
    )

    private fun disc(shot: Int, x: Float, y: Float, r: Float) = Place.motif(shot, x, y, 2 * r, 2 * r, PhotoShape.CIRCLE)

    private val TREE = Arrangement(
        1200f, 1500f, PORTRAIT, TitlePlace(600f, 135f, 100f, 1040f),
        listOf(disc(0, 600f, 615f, 140f), disc(1, 425f, 885f, 165f), disc(2, 790f, 925f, 165f), disc(3, 580f, 1205f, 172f)),
        Motif.TREE, motifBox = Box(100f, 200f, 1100f, 1445f), trees = WIDE_TREES
    )

    private val BAUBLES = Arrangement(
        1200f, 1200f, SQUARE, TitlePlace(600f, 1040f, 92f, 1040f),
        listOf(disc(0, 255f, 470f, 205f), disc(1, 625f, 690f, 235f), disc(2, 965f, 400f, 200f)),
        Motif.BAUBLES, motifBox = Box(50f, 130f, 1165f, 925f)
    )

    private fun star(shot: Int, x: Float, y: Float, r: Float, tilt: Float) = Place.motif(shot, x, y, 2 * r, 2 * r, PhotoShape.STAR, tilt)

    private val STARS = Arrangement(
        1200f, 1200f, SQUARE, TitlePlace(600f, 125f, 96f, 1040f),
        listOf(star(0, 435f, 640f, 400f, -6f), star(1, 925f, 400f, 235f, 10f), star(2, 925f, 880f, 250f, -8f)),
        trees = listOf(tree(GREEN, 0.97f, 0.13f), tree(GOLD, 0.03f, 0.13f), tree(CREAM, 0.12f, 0.08f), tree(DARK, 0.45f, 0.06f), tree(CREAM, 0.60f, 0.07f))
    )

    private val RINGS = Arrangement(
        1600f, 1200f, CARD, TitlePlace(800f, 160f, 118f, 1360f),
        listOf(disc(0, 484f, 690f, 372f), disc(1, 1116f, 690f, 372f)), Motif.RINGS, trees = WIDE_TREES
    )

    private val BALLOONS = Arrangement(
        1200f, 1500f, PORTRAIT, TitlePlace(600f, 135f, 100f, 1040f),
        listOf(
            Place.motif(0, 330f, 505f, 450f, 524f, PhotoShape.BALLOON), Place.motif(2, 860f, 480f, 464f, 540f, PhotoShape.BALLOON),
            Place.motif(1, 600f, 880f, 490f, 564f, PhotoShape.BALLOON)
        ),
        Motif.BALLOONS, motifBox = Box(300f, 1100f, 900f, 1470f), trees = WIDE_TREES
    )

    private val COUNTDOWN = Arrangement(
        1600f, 1000f, CanvasShape(CanvasShape.Side.LONG, CanvasShape.Ratio(8, 5)), TitlePlace(800f, 855f, 108f, 1360f),
        listOf(disc(0, 295f, 330f, 242f), disc(1, 800f, 400f, 242f), disc(2, 1305f, 330f, 242f)), Motif.COUNTDOWN,
        motifBox = Box(42f, 80f, 1558f, 670f)
    )

    /**
     * [shape] made of square tiles, [columns] across. Four photos take turns so that the same one never
     * stands next to itself.
     */
    private fun mosaic(shape: PhotoShape, box: Box, title: TitlePlace, trees: List<ForestScene.Tree>, columns: Int): Arrangement {
        val outline = ShapeOutline.of(shape, box.left, box.top, box.right, box.bottom)
        val cell = (box.right - box.left) / columns
        val gap = 7f
        val tiles = List(ceil((box.bottom - box.top) / cell).toInt() * columns) { i ->
            val column = i % columns
            val row = i / columns
            Place(
                (column + 2 * row) % 4, box.left + (column + 0.5f) * cell, box.top + (row + 0.5f) * cell, cell - gap, cell - gap,
                kind = Place.Kind.MOTIF, shape = shape, mosaic = box
            )
        }.filter { p ->
            // A sliver at the edge is no picture.
            val visible = ShapeOutline.clip(outline, p.x - p.w / 2f, p.y - p.h / 2f, p.x + p.w / 2f, p.y + p.h / 2f)
            ShapeOutline.area(visible) > cell * cell * 0.05f
        }
        return Arrangement(1200f, 1200f, SQUARE, title, tiles, Motif.MOSAIC, trees = trees)
    }

    private val MOSAIC_TREES = listOf(
        tree(GOLD, 0.05f, 0.36f), tree(GREEN, 0.96f, 0.40f), tree(CREAM, 0.17f, 0.15f), tree(DARK, 0.28f, 0.09f),
        tree(DARK, 0.72f, 0.09f), tree(CREAM, 0.83f, 0.15f)
    )
    private val ABOVE = TitlePlace(600f, 125f, 96f, 1040f)
    private val mosaics = ConcurrentHashMap<Pair<CaptureMode, Int>, Arrangement>()

    private fun mosaicOf(mode: CaptureMode, columns: Int): Arrangement = mosaics.getOrPut(mode to columns) {
        when (mode) {
            CaptureMode.MOSAIC_HEART -> mosaic(PhotoShape.HEART, Box(150f, 220f, 1050f, 1080f), ABOVE, MOSAIC_TREES, columns)
            CaptureMode.MOSAIC_TREE -> mosaic(PhotoShape.TREE, Box(170f, 255f, 1030f, 1125f), ABOVE, MOSAIC_TREES, columns)
            CaptureMode.MOSAIC_STAR -> mosaic(PhotoShape.STAR, Box(130f, 210f, 1070f, 1150f), ABOVE, emptyList(), columns)
            else -> mosaic(PhotoShape.CIRCLE, Box(210f, 130f, 990f, 910f), TitlePlace(600f, 1030f, 88f, 1040f), emptyList(), columns)
        }
    }

    /** Rows of equal height, for collages of older versions: every photo keeps a place when they are edited. */
    private fun tiles(vararg rows: Int): Arrangement {
        val left = 100f
        val top = 225f
        val width = 1400f
        val height = 885f
        val gap = 24f
        val rowH = (height - gap * (rows.size - 1)) / rows.size
        var shot = 0
        val places = rows.flatMapIndexed { row, columns ->
            val w = (width - gap * (columns - 1)) / columns
            List(columns) { Place.print(shot++, left + it * (w + gap), top + row * (rowH + gap), w, rowH) }
        }
        return Arrangement(1600f, 1200f, CARD, TitlePlace(800f, 130f, 100f, 1360f), places, printEdge = 10f, trees = WIDE_TREES)
    }

    private val TILES_2 = tiles(2)
    private val TILES_3 = tiles(3).copy(
        photos = listOf(Place.print(0, 100f, 225f, 924f, 885f), Place.print(1, 1048f, 225f, 452f, 430.5f), Place.print(2, 1048f, 679.5f, 452f, 430.5f))
    )
    private val TILES_4 = tiles(2, 2)
    private val TILES_5 = tiles(2, 3)
    private val TILES_6 = tiles(3, 3)
    private val TILES_9 = tiles(3, 3, 3)

    /** One photo on the whole canvas. */
    private val FULL = Arrangement(
        1500f, 1000f, CanvasShape(CanvasShape.Side.LONG, CanvasShape.Ratio(3, 2)), TitlePlace(750f, 900f, 80f, 1300f),
        listOf(Place.print(0, 0f, 0f, 1500f, 1000f))
    )

    fun of(mode: CaptureMode, mosaicColumns: Int = MOSAIC_COLUMNS): Arrangement = when (mode) {
        CaptureMode.MOSAIC_HEART, CaptureMode.MOSAIC_TREE, CaptureMode.MOSAIC_BAUBLE, CaptureMode.MOSAIC_STAR -> mosaicOf(mode, mosaicColumns.coerceIn(1, 5))
        CaptureMode.SINGLE, CaptureMode.BOOMERANG -> FULL
        CaptureMode.POLAROID_FAN_3 -> FAN
        CaptureMode.STRIP_3, CaptureMode.FILMSTRIP_3, CaptureMode.STRIP_DOUBLE -> STRIP
        CaptureMode.HERO_POLAROIDS_4, CaptureMode.RECAP_HERO_4 -> HERO
        CaptureMode.POLAROID_4 -> MIX
        CaptureMode.STORY_3 -> STORY
        CaptureMode.SHAPE_HEART -> HEARTS
        CaptureMode.SHAPE_TREE -> TREE
        CaptureMode.SHAPE_BAUBLE -> BAUBLES
        CaptureMode.SHAPE_STAR -> STARS
        CaptureMode.SHAPE_RINGS -> RINGS
        CaptureMode.SHAPE_BALLOONS -> BALLOONS
        CaptureMode.COUNTDOWN_3 -> COUNTDOWN
        CaptureMode.COLLAGE_2 -> TILES_2
        CaptureMode.COLLAGE_3 -> TILES_3
        CaptureMode.COLLAGE_4, CaptureMode.GRID_4_GOLD, CaptureMode.NEW_YEAR_4 -> TILES_4
        CaptureMode.COLLAGE_5 -> TILES_5
        CaptureMode.RECAP_YEAR_6 -> TILES_6
        CaptureMode.RECAP_GRID_9 -> TILES_9
    }

    /**
     * Whether the selected frame is drawn on the photos of [mode]. Single photos always; collages
     * per photo when enabled; photos in a motif never (a frame needs a rectangle). Renderer and live
     * viewfinder both use this, so the viewfinder shows exactly what the result will contain.
     */
    fun framesApply(mode: CaptureMode, framesOnCollages: Boolean): Boolean = when {
        mode.isSingleFrame -> true
        of(mode).photos.any { it.shape != PhotoShape.RECT } -> false
        else -> framesOnCollages
    }

    /**
     * Frame the live viewfinder shows for the photo with index [photo] of [mode]: null when none will be on
     * it. "Random" is drawn from [randomPool] by [seed], see [FrameAssignment.drawn].
     */
    fun liveFrameId(
        mode: CaptureMode,
        selectedFrameId: String,
        framesOnCollages: Boolean,
        availableFrameIds: Set<String>,
        randomPool: Collection<String>,
        seed: Long,
        photo: Int
    ): String? {
        if (!framesApply(mode, framesOnCollages)) return null
        return FrameAssignment.drawn(selectedFrameId, photo, randomPool, seed).takeIf { it != "none" && it in availableFrameIds }
    }
}
