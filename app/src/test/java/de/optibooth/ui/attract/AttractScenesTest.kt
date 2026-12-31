package de.optibooth.ui.attract

import de.optibooth.settings.AttractMood
import de.optibooth.settings.AttractScene
import de.optibooth.settings.PhotoLook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Plan and geometry of the attract scenes: everything that is a function of time and size. */
class AttractScenesTest {

    private val screens = listOf(1.5625 to 1.0, 1.0 to 1.5625, 1.0 to 2.17, 2.17 to 1.0)

    @Test
    fun scenesFollowTheChoice() {
        val all = AttractScene.entries.toSet()
        assertEquals(AttractScene.entries.toList(), AttractPlan.scenes(all, hasGuestPhotos = true, hasLiveView = true))
        assertEquals("the mirror needs a live view", listOf(AttractScene.FLOATING_PRINTS, AttractScene.PRINT_RAIN), AttractPlan.scenes(all, hasGuestPhotos = true, hasLiveView = false))
        assertEquals("without guest photos the live picture is the better one", listOf(AttractScene.MIRROR), AttractPlan.scenes(all, hasGuestPhotos = false, hasLiveView = true))
        assertEquals("a chosen scene must not be replaced by the mirror", listOf(AttractScene.PRINT_RAIN), AttractPlan.scenes(setOf(AttractScene.PRINT_RAIN), hasGuestPhotos = false, hasLiveView = true))
        assertEquals("there is always something to show", listOf(AttractScene.FLOATING_PRINTS), AttractPlan.scenes(setOf(AttractScene.MIRROR), hasGuestPhotos = false, hasLiveView = false))
        assertEquals(AttractScene.DEFAULT.toList(), AttractPlan.scenes(emptySet(), hasGuestPhotos = true, hasLiveView = true))
    }

    @Test
    fun printsChangeSidesOfTheWallUnseen() {
        for ((w, h) in screens) for (speed in listOf(1.0, 2.2)) {
            val world = WallWorld(w, h)
            var before = world.slots.map { world.view(it, world.wander(0.0, speed)) }
            for (step in 1..6_000) {
                val t = step * 0.1
                val pose = world.wander(t, speed)
                val now = world.slots.map { world.view(it, pose) }
                now.indices.filter { abs(now[it].x - before[it].x) > 0.5 || abs(now[it].y - before[it].y) > 0.5 }.forEach {
                    assertTrue("print $it jumps in sight on ${w}x$h after $t s: a layer is too narrow (WallWorld.MARGIN)", world.isHidden(world.slots[it], pose))
                }
                before = now
            }
        }
    }

    @Test
    fun flightEndsInFrontOfThePrint() {
        for ((w, h) in screens) for (aspect in listOf(0.56f, 1f, 1.5f)) {
            val world = WallWorld(w, h)
            val from = world.wander(12.0, 1.0)
            for (slot in world.slots) {
                val pose = world.inFrontOf(slot, aspect, from)
                val v = world.view(slot, pose)
                val (pw, ph) = WallWorld.printSize(aspect)
                assertEquals(0.0, v.x, 1e-6)
                assertEquals(0.0, v.y, 1e-6)
                assertEquals("the view stands upright in front of the print", 0.0, slot.tilt + pose.roll, 1e-5)
                assertTrue("print must fit on ${w}x$h", pw * v.scale <= w * 0.75 && ph * v.scale <= h * 0.6)
            }
        }
    }

    @Test
    fun flightLeavesAndReturnsWithoutAJump() {
        val at = { p: Double -> WallWorld.flight(p, 0.3) { it } }
        assertEquals(0.0, at(0.0), 1e-6)
        assertEquals(1.0, at(0.5), 1e-6)
        assertEquals(0.0, at(1.0), 1e-6)
        for (i in 1..1000) assertTrue(abs(at(i / 1000.0) - at((i - 1) / 1000.0)) < 0.01)
    }

    @Test
    fun rainStartsAndEndsWithAnEmptyScreen() {
        for (mood in AttractMood.entries) for ((w, h) in screens) for (round in 0..3) {
            val end = RainMotion.roundMs(mood)
            val gust = end - RainMotion.CLEAR_MS
            fun poseAt(i: Int, ms: Long) = RainMotion.pose(i, ms - i * RainMotion.spacingMs(mood), ms - gust, round, w, h)
            for (i in 0 until RainMotion.PRINTS) {
                assertNull("print $i is left after the gust ($mood)", poseAt(i, end))
                var last: RainPose? = null
                for (ms in 0..end step 16) {
                    val pose = poseAt(i, ms)
                    val before = last
                    if (pose != null && before == null) assertTrue("print $i appears in sight", pose.y + RainMotion.PRINT_SIDE * pose.scale / 2 <= -h / 2 + 0.12)
                    if (pose == null && before != null) assertTrue("print $i vanishes in sight", before.x - RainMotion.PRINT_SIDE / 2 >= w / 2 - 0.12)
                    if (pose != null && before != null) assertTrue("print $i jumps at $ms ms", abs(pose.x - before.x) < 0.15 && abs(pose.y - before.y) < 0.15)
                    last = pose
                }
            }
        }
    }

    @Test
    fun mirrorStartsWithTheEventAndAlwaysChanges() {
        val styles = MirrorStyles(PhotoLook.SOFT_GLOW, listOf("a", "b"))
        assertEquals(MirrorStyle(PhotoLook.SOFT_GLOW, null), styles[0])
        assertEquals(setOf("a", "b"), (0..9).mapNotNull { styles[it].frameId }.toSet())
        for (event in PhotoLook.entries) for (n in 0..40) {
            val plain = MirrorStyles(event, emptyList())
            assertNotEquals("a wave of light must leave something new behind", plain[n], plain[n + 1])
        }
        val old = MirrorStyles(PhotoLook.NONE, emptyList(), canLook = false)
        assertEquals("before Android 13 there are no looks to show", old[0], old[1])
    }

    @Test
    fun colorsComeFromTheVividParts() {
        val gray = IntArray(1024) { 0xFF808080.toInt() }
        assertEquals("a black-and-white photo keeps the colors of the app", PhotoColors.DEFAULT, PhotoColors.of(gray))
        val blueWithRed = IntArray(1024) { if (it < 100) 0xFFCC2020.toInt() else if (it < 500) 0xFF2040CC.toInt() else 0xFF808080.toInt() }
        val c = PhotoColors.of(blueWithRed)
        assertTrue("most of it is blue: ${c.first.toUInt().toString(16)}", c.first and 0xFF > 150)
        assertTrue("then red: ${c.second.toUInt().toString(16)}", c.second shr 16 and 0xFF > 150)
    }
}
