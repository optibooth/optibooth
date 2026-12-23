package de.optibooth.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import de.optibooth.render.frame.FrameStore

class FrameAssignmentTest {

    private val pool = setOf("custom_c.png", "custom_a.png", "custom_b.svg")

    @Test
    fun previewAndFinalAgreeForTheSameFirstPhoto() {
        val firstShot = ByteArray(5000) { (it * 13).toByte() }
        // intermediate preview (1 shot), editor preview and final render all derive the same seed
        val previewSeed = FrameAssignment.seedFor(firstShot)
        val finalSeed = FrameAssignment.seedFor(firstShot.copyOf())
        assertEquals(previewSeed, finalSeed)
        assertEquals(
            FrameAssignment.assign(6, "none", pool, previewSeed),
            FrameAssignment.assign(6, "none", pool, finalSeed)
        )
    }

    @Test
    fun assignmentIsIndependentOfPoolIterationOrder() {
        val a = FrameAssignment.assign(9, "none", linkedSetOf("x", "y", "z"), 42L)
        val b = FrameAssignment.assign(9, "none", linkedSetOf("z", "x", "y"), 42L)
        assertEquals(a, b)
    }

    @Test
    fun eachCycleUsesEveryFrameAndNeighboursDiffer() {
        for (seed in 0L until 50L) {
            val out = FrameAssignment.assign(9, "none", pool, seed)
            assertEquals(9, out.size)
            for (c in 0 until 3) assertEquals(pool, out.subList(c * 3, c * 3 + 3).toSet())
            out.zipWithNext().forEach { (x, y) -> assertNotEquals("seed $seed: $out", x, y) }
        }
        val seeds = (0L until 20L).map { FrameAssignment.assign(3, "none", pool, it) }.toSet()
        assertTrue("seed actually varies the assignment", seeds.size > 1)
    }

    @Test
    fun degenerateCases() {
        assertEquals(List(3) { "custom_x.png" }, FrameAssignment.assign(3, "custom_x.png", emptySet(), 1L))
        assertEquals(List(3) { "solo" }, FrameAssignment.assign(3, "none", setOf("solo", " "), 1L))
        assertEquals(emptyList<String>(), FrameAssignment.assign(0, "none", pool, 1L))
    }

    @Test
    fun decorationFadeIsTheSameRuleForPreviewAndPrint() {
        assertEquals(1f, FrameAssignment.decorationFade(listOf("none", "none")), 0f)
        assertEquals(1f, FrameAssignment.decorationFade(listOf(FrameStore.RANDOM_FRAME_ID)), 0f)
        assertEquals(0.75f, FrameAssignment.decorationFade(listOf("none", "custom_a.png")), 0f)
    }

    @Test
    fun fixedFramesOverrideThePoolAndRandomNeverSurvives() {
        // fixed list wins over pool; missing entries fall back to the default frame
        assertEquals(listOf("b", "a", "d"), FrameAssignment.resolve(3, "d", pool, 7L, fixed = listOf("b", "a")))
        assertEquals(FrameAssignment.assign(4, "d", pool, 7L), FrameAssignment.resolve(4, "d", pool, 7L, fixed = null))
        assertEquals("none", FrameAssignment.fixed(FrameStore.RANDOM_FRAME_ID))
        assertEquals("none", FrameAssignment.fixed(""))
        assertEquals("custom_a.png", FrameAssignment.fixed("custom_a.png"))
    }
}
