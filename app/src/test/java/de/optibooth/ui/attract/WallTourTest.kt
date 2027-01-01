package de.optibooth.ui.attract

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import de.optibooth.render.CollageSpot
import de.optibooth.settings.AttractMood
import de.optibooth.settings.AttractScene
import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.isComposite
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.random.Random

/** The way along the photo wall, run in virtual time: what is shown, how large, how long, and that nothing jumps. */
@OptIn(ExperimentalCoroutinesApi::class)
class WallTourTest {

    /** Width and height in short sides: tablets and phones, both ways round. */
    private val screens = listOf(1.5625 to 1.0, 1.0 to 1.5625, 1.0 to 2.17, 2.17 to 1.0)
    private val aspects = listOf(0.5f, 0.5625f, 0.667f, 0.75f, 1f, 1.333f, 1.5f, 1.778f, 3f)

    private class Picture(override val width: Int = 1, override val height: Int = 1) : ImageBitmap {
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha = true
        override val config = ImageBitmapConfig.Argb8888
        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) = Unit
        override fun prepareToDraw() = Unit
    }

    private fun print(name: String, aspect: Float) = AttractPrint(File(name), Picture(), Picture(), aspect, PhotoColors.DEFAULT)

    private class Photos(override var all: List<AttractPrint>, private val loadMs: Long = 300) : WallPhotos {
        override val favorites get() = all
        override val isComplete = true
        val unreadable = mutableSetOf<AttractPrint>()
        val sizes = mutableListOf<Int>()

        /** Every second photo is a collage of this template. */
        var collages: CaptureMode? = null
        override suspend fun inside(print: AttractPrint): List<CollageSpot> =
            collages?.takeIf { all.indexOf(print) % 2 == 0 }?.let { CollageSpot.of(it, CollageLook(), hasTitle = true) }.orEmpty()
        override fun isDeleted(print: AttractPrint) = print !in all
        override suspend fun closeUp(print: AttractPrint, longSide: Int): ImageBitmap? {
            delay(loadMs)
            sizes += longSide
            return if (print in unreadable) null else Picture()
        }
    }

    private class Walk(val tour: WallTour, val photos: Photos, val turn: WallTurn, val visits: MutableList<AttractPrint?>)

    private fun TestScope.walk(screen: Pair<Double, Double>, mood: AttractMood, photos: Photos, seed: Int = 1): Walk {
        val turn = WallTurn()
        val tour = WallTour(WallWorld(screen.first, screen.second), WallPace.of(mood), photos, ShuffleBag(Random(seed)), turn, 1_920f) { currentTime }
        val walk = Walk(tour, photos, turn, mutableListOf())
        tour.fill(emptyList())
        backgroundScope.launch { tour.run { walk.visits += it } }
        return walk
    }

    private fun photos(n: Int) = Photos(List(n) { print("$it.jpg", aspects[it % aspects.size]) })

    @Test
    fun everyPhotoOfAGroupGetsItsCloseUpThenTheNextGroupComes() = runTest {
        for (screen in screens) for (mood in AttractMood.entries) for (n in listOf(1, 2, 3, 4, 5, 24)) {
            val walk = walk(screen, mood, photos(n))
            delay(5 * WallPace.of(mood).groupMs(WallPace.GROUP))
            val groups = mutableListOf<MutableList<AttractPrint>>()
            walk.visits.forEach { if (it == null) groups += mutableListOf<AttractPrint>() else groups.last() += it }
            val what = "$n photos on $screen, $mood"
            val whole = groups.dropLast(1)
            assertTrue("$what: only ${whole.size} groups in the time of five", whole.size >= 4)
            whole.forEachIndexed { i, g ->
                assertEquals("$what: group $i shows a photo twice", g.size, g.toSet().size)
                assertEquals("$what: group $i is not complete; are there too few unseen places (WallWorld.group)?", minOf(n, WallPace.GROUP), g.size)
            }
            assertEquals("$what: some photos never get a close-up", minOf(n, whole.size * WallPace.GROUP), whole.flatten().toSet().size)
        }
    }

    @Test
    fun closeUpAlmostFillsTheScreen() {
        for ((w, h) in screens) for (aspect in aspects) {
            val world = WallWorld(w, h)
            val group = world.wander(12.0, 1.0)
            for (slot in world.slots.indices) {
                val stop = CloseUp(world, slot, print("a", aspect), Picture(), group, arrivesMs = 1_000, holdMs = 4_000)
                for (ms in 0L..9_000L step 500) {
                    val sight = stop.sight(ms)
                    val v = world.view(world.slots[slot], sight.pose)
                    val (pw, ph) = WallWorld.printSize(aspect)
                    val part = maxOf(pw * v.scale / w, ph * v.scale / h)
                    val what = "print of $aspect on ${w}x$h after $ms ms"
                    assertTrue("$what takes $part of the limiting side, 0.85..0.92 wanted (WallWorld.FILL_*)", part in 0.85..0.92)
                    assertEquals("$what is not in the middle", 0.0, hypot(v.x, v.y), 1e-6)
                    assertEquals("$what does not stand upright", 0.0, world.slots[slot].tilt + sight.pose.roll, 1e-5)
                    assertEquals("$what is out of focus", 1.0, v.distance / sight.focus, 1e-6)
                    val top = 0.5 - sight.lift - ph * v.scale / h / 2
                    assertTrue("$what is cut off at the top ($top): WallWorld.lift", top >= 0.0199)
                }
            }
        }
    }

    /** Templates with cards that lie askew, a grid, a shape and tiny tiles. */
    private val templates = listOf(CaptureMode.POLAROID_FAN_3, CaptureMode.STRIP_3, CaptureMode.HERO_POLAROIDS_4, CaptureMode.SHAPE_STAR, CaptureMode.MOSAIC_HEART)

    @Test
    fun theViewGoesIntoEveryPhotoOfACollage() = runTest {
        for (mode in templates) for (mood in AttractMood.entries) {
            val walk = walk(screens[0], mood, photos(4).apply { collages = mode })
            val stops = mutableListOf<WallStop>()
            while (walk.turn.groupsShown < 1) {
                delay(16)
                walk.tour.leg?.to?.let { if (stops.lastOrNull() !== it) stops += it }
            }
            val wholes = stops.filterIsInstance<CloseUp>()
            assertEquals("$mode, $mood: every photo of the group is still shown as a whole", 4, wholes.size)
            val expected = wholes.flatMap { whole ->
                val shots = walk.photos.inside(whole.print).size
                assertTrue("$mode: CollageSpot.of finds no photos", shots > 1 || walk.photos.all.indexOf(whole.print) % 2 == 1)
                listOf<Any>(whole) + List(shots) { whole.print }
            }
            val seen = stops.mapNotNull { (it as? Inside)?.whole?.print ?: it as? CloseUp }
            assertEquals("$mode, $mood: after a collage come its own photos, each once, then the next picture", expected, seen)
        }
    }

    @Test
    fun aPhotoWithItsEdgeAlmostFillsTheScreen() {
        for ((w, h) in screens) for (mode in CaptureMode.entries.filter { it.isComposite }) for (aspect in listOf(0.667f, 1f, 1.5f)) {
            val world = WallWorld(w, h)
            val group = world.wander(12.0, 1.0)
            val whole = CloseUp(world, 3, print("a", aspect), Picture(), group, 0, 4_000)
            for (spot in CollageSpot.of(mode, CollageLook(), hasTitle = true)) {
                val stop = Inside(world, whole, spot, group, arrivesMs = 1_000, holdMs = 3_000)
                val real = max(spot.w * WallWorld.printSize(aspect).first, spot.h * WallWorld.printSize(aspect).second)
                for (ms in 1_000L..4_000L step 1_000) {
                    val sight = stop.sight(ms)
                    val v = world.view(stop.inset.place, sight.pose)
                    val part = maxOf(stop.inset.w * v.scale / w, stop.inset.h * v.scale / h)
                    val what = "$mode of $aspect on ${w}x$h"
                    assertTrue("$what: the photo with its edge takes $part of the limiting side, 0.85..0.92 wanted", part in 0.85..0.92)
                    assertEquals("$what is not in the middle", 0.0, hypot(v.x, v.y), 1e-6)
                    assertEquals("$what does not stand upright", 0.0, stop.inset.place.tilt + sight.pose.roll, 1e-5)
                    assertEquals("$what: the collage must stay sharp", 1.0, world.view(world.slots[3], sight.pose).distance / sight.focus, 1e-6)
                }
                assertTrue("$mode: the frame cuts into the photo", max(stop.inset.w, stop.inset.h) >= real * 0.9)
                val at = world.view(world.slots[3], WallPose(stop.inset.place.x, stop.inset.place.y, 0.0, 0.0))
                assertTrue("$mode: the view looks past the collage", hypot(at.x, at.y) < WallWorld.PRINT_SIDE * 0.75)
            }
        }
    }

    @Test
    fun theCollageStaysLargeWhileTheViewIsInIt() = runTest {
        val walk = walk(screens[0], AttractMood.CALM, Photos(List(2) { print("$it", 1f) }).apply { collages = CaptureMode.SHAPE_STAR })
        while (walk.tour.leg?.to !is Inside) delay(16)
        while (true) {
            val leg = walk.tour.leg!!
            val whole = (leg.to as? Inside)?.whole ?: break
            assertTrue("the picture of the collage is swapped while the view is in it", leg.closeUp(whole.slot, whole.print) === whole)
            assertEquals("the collage gets blurred", 1.0, leg.share(whole, currentTime), 1e-9)
            delay(16)
        }
    }

    @Test
    fun aDeletedCollageDoesNotHoldUpTheTour() = runTest {
        val photos = photos(4).apply { collages = CaptureMode.STRIP_3 }
        val walk = walk(screens[0], AttractMood.PARTY, photos)
        while (walk.tour.leg?.to !is Inside) delay(16)
        val print = (walk.tour.leg!!.to as Inside).whole.print
        delay(WallPace.of(AttractMood.PARTY).dipMs + 200)
        photos.all -= print
        walk.tour.fill(walk.tour.hung.indices.filter { walk.tour.hung[it]?.print === print })
        delay(1_000)
        assertTrue("the view stays in a collage that was deleted", (walk.tour.leg!!.to as? Inside)?.whole?.print !== print)
        delay(90_000)
        assertTrue("the tour does not go on", walk.turn.groupsShown >= 1)
    }

    @Test
    fun largePrintHasTheResolutionOfItsCloseUp() = runTest {
        val walk = walk(1.5625 to 1.0, AttractMood.CALM, Photos(List(4) { print("$it", 1.5f) }))
        delay(20_000)
        // 91 % of 1920 px high, 1.5 times as wide.
        assertTrue("a landscape photo needs about 2621 px on 3000x1920, loaded: ${walk.photos.sizes}", walk.photos.sizes.all { it in 2_615..2_625 })
    }

    @Test
    fun nothingJumps() = runTest {
        for (screen in screens) for (mood in AttractMood.entries) for (template in listOf(null) + templates) {
            val walk = walk(screen, mood, photos(24).apply { collages = template })
            val world = walk.tour.world
            delay(1)
            var before = walk.tour.leg!!.sight(currentTime)
            var hung = walk.tour.hung.map { it?.print }
            var opacity = emptyMap<Int, Double>()
            val end = currentTime + (if (template == null) 3 else 2) * WallPace.of(mood).groupMs(WallPace.GROUP)
            while (currentTime < end) {
                delay(16)
                val sight = walk.tour.leg!!.sight(currentTime)
                val what = "$screen, $mood, collages $template, after $currentTime ms"
                val (a, b) = before.pose to sight.pose
                val near = sight.focus
                assertTrue("$what: the view is $near away from what is in focus", near > 0.07)
                val limit = if (mood == AttractMood.PARTY) 0.07 else 0.04
                assertTrue("$what: the view jumps or rushes sideways (WallLeg)", hypot(b.x - a.x, b.y - a.y) / near < limit)
                assertTrue("$what: the view jumps or rushes forward or back (WallLeg)", abs(b.z - a.z) / near < limit)
                assertTrue("$what: the view rolls by ${b.roll - a.roll} degrees at once", abs(b.roll - a.roll) < 0.4)
                assertTrue("$what: the middle of the view jumps", abs(sight.lift - before.lift) < 0.005)
                val seen = world.slots.indices.filter { !world.isHidden(world.slots[it], b) }
                val now = seen.associateWith { WallOptics.passing(world.view(world.slots[it], b).distance / near, sight.near, walk.tour.leg!!.depth(currentTime)) }
                for (i in seen) {
                    if (world.view(world.slots[i], b).distance < 1.1 * WallOptics.nearest(near)) assertTrue("$what: print $i vanishes at the eye while it is still visible", now.getValue(i) < 0.01)
                    opacity[i]?.let { assertTrue("$what: print $i flashes, opacity $it to ${now[i]}", abs(it - now.getValue(i)) < 0.12) }
                    assertTrue("$what: place $i gets another photo in sight", walk.tour.hung[i]?.print === hung[i])
                }
                before = sight
                hung = walk.tour.hung.map { it?.print }
                opacity = now
            }
        }
    }

    @Test
    fun groupIsInSightBeforeItsCloseUps() = runTest {
        for (screen in screens) for (mood in AttractMood.entries) {
            val walk = walk(screen, mood, photos(24))
            val (tour, pace) = walk.tour to WallPace.of(mood)
            repeat(4) { n ->
                while (walk.turn.groupsShown < n) delay(4)
                delay(pace.overviewMs - 100)
                assertTrue("group $n on $screen, $mood: the view does not rest with the group", tour.leg!!.to is Overview)
                val pose = tour.leg!!.sight(currentTime).pose
                val hung = tour.hung.map { it?.print }
                val seen = walk.visits.size
                delay(pace.groupMs(WallPace.GROUP) - pace.overviewMs - pace.returnMs)
                val group = walk.visits.drop(seen).filterNotNull().take(WallPace.GROUP)
                assertEquals("group $n on $screen, $mood", WallPace.GROUP, group.size)
                group.forEach { print ->
                    val isSeen = hung.indices.any { i ->
                        val v = tour.world.view(tour.world.slots[i], pose)
                        hung[i] === print && abs(v.x) * v.scale < screen.first / 2 && abs(v.y) * v.scale < screen.second / 2
                    }
                    assertTrue("group $n on $screen, $mood: ${print.file} gets a close-up but was not in sight with the group", isSeen)
                }
            }
        }
    }

    @Test
    fun sceneLastsForWholeGroups() = runTest {
        for (mood in AttractMood.entries) for (n in listOf(1, 3, 24)) {
            val walk = walk(screens[0], mood, photos(n))
            val plan = AttractPlan.holdMs(AttractScene.FLOATING_PRINTS, mood)
            val start = currentTime
            while (walk.turn.groupsShown < AttractPlan.WALL_GROUPS) {
                delay(16)
                assertTrue("$n photos, $mood: ${AttractPlan.WALL_GROUPS} groups take longer than the $plan ms of AttractPlan.holdMs", currentTime - start <= plan + 500)
            }
            walk.turn.isLeaving = true
            repeat(100) {
                assertTrue("$n photos, $mood: the scene changes while the view is on its way to a photo", walk.tour.leg!!.to is Overview)
                delay(100)
            }
            walk.turn.isLeaving = false
            delay(WallPace.of(mood).overviewMs)
            assertTrue("$n photos, $mood: the tour does not go on if no other scene came", walk.tour.leg!!.to is CloseUp)
        }
    }

    @Test
    fun deletedAndUnreadablePhotosAreLeftOut() = runTest {
        val photos = photos(6)
        photos.unreadable += photos.all[0]
        val walk = walk(screens[0], AttractMood.CALM, photos)
        while (walk.tour.leg?.to !is CloseUp) delay(16)
        delay(WallPace.of(AttractMood.CALM).approachMs + 500)
        val gone = (walk.tour.leg!!.to as CloseUp).print
        photos.all -= gone
        walk.tour.fill(walk.tour.hung.indices.filter { walk.tour.hung[it]?.print === gone })
        delay(1_000)
        assertTrue("the view stays with a photo that was deleted", (walk.tour.leg!!.to as? CloseUp)?.print !== gone)
        val before = walk.visits.size
        delay(120_000)
        val later = walk.visits.drop(before).filterNotNull().toSet()
        assertEquals("all others go on, without the deleted and the unreadable one", photos.all.toSet() - photos.unreadable, later)
    }

    @Test
    fun wallWithoutReadablePhotosKeepsMoving() = runTest {
        val photos = photos(2)
        photos.unreadable += photos.all
        val walk = walk(screens[0], AttractMood.PARTY, photos)
        delay(60_000)
        assertTrue("without a close-up the scene must still come to its end", walk.turn.groupsShown >= AttractPlan.WALL_GROUPS)
    }

    @Test
    fun onlyThePresentPrintIsKeptLargeDuringItsCloseUp() = runTest {
        val walk = walk(screens[0], AttractMood.CALM, photos(8))
        var rests = 0
        repeat(6_000) {
            delay(16)
            val leg = walk.tour.leg!!
            if (leg.from === leg.to) rests++
        }
        val pace = WallPace.of(AttractMood.CALM)
        val expected = 6_000 * (pace.overviewMs + 4 * pace.closeUpMs) / pace.groupMs(4)
        assertTrue("after the arrival the leg must let go of the print it came from: resting in $rests of 6000 frames, about $expected expected", rests > expected * 9 / 10)
    }

    @Test
    fun layersOfAPrintAreTogetherAsOpaqueAsOne() {
        val steps = listOf(0.0, 0.2, 0.5, 0.9, 1.0)
        for (alpha in steps) for (large in steps) for (soft in steps) {
            val (small, big, top) = WallOptics.layers(alpha, large, soft)
            val through = (1.0 - small) * (1.0 - big) * (1.0 - top)
            assertEquals("opacity $alpha, large $large, soft $soft: the print flickers while it gets sharper", alpha, 1 - through, 1e-5)
        }
    }

    @Test
    fun moodsStayDistinguishable() {
        val (calm, party) = WallPace.of(AttractMood.CALM) to WallPace.of(AttractMood.PARTY)
        val ratio = calm.groupMs(WallPace.GROUP).toDouble() / party.groupMs(WallPace.GROUP)
        assertTrue("a group in calm takes $ratio times as long as in party, at least 1.5 wanted", ratio >= 1.5)
        assertTrue("a close-up of ${party.closeUpMs} ms is too short to be enjoyed", party.closeUpMs >= 2_500)
    }
}
