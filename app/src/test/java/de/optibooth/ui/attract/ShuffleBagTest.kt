package de.optibooth.ui.attract

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ShuffleBagTest {

    private fun round(bag: ShuffleBag<Int>, n: Int) = List(n) { bag.next()!! }

    @Test
    fun everyItemOncePerRoundInRandomOrder() {
        val items = (1..30).toList()
        val bag = ShuffleBag<Int>(Random(7)).apply { update(items) }
        val first = round(bag, 30)
        val second = round(bag, 30)
        assertEquals(items.toSet(), first.toSet())
        assertEquals(items.toSet(), second.toSet())
        assertNotEquals("not newest-first", items, first)
        assertNotEquals("rounds differ", first, second)
    }

    @Test
    fun noRepeatAcrossRoundBoundaries() {
        for (seed in 0 until 200) {
            val bag = ShuffleBag<Int>(Random(seed)).apply { update(listOf(1, 2, 3)) }
            var prev = bag.next()
            repeat(30) {
                val next = bag.next()
                assertNotEquals("seed $seed", prev, next)
                prev = next
            }
        }
    }

    @Test
    fun freshItemsJumpTheQueueAndRemovedOnesDisappear() {
        val bag = ShuffleBag<Int>(Random(1)).apply { update(listOf(1, 2, 3, 4)) }
        bag.next()
        bag.update(listOf(10, 1, 2, 3))   // 10 is new (newest first), 4 was deleted
        assertEquals(10, bag.next())
        val rest = List(6) { bag.next() }
        assertTrue(4 !in rest)
    }

    @Test
    fun emptyAndSingleItem() {
        val bag = ShuffleBag<String>()
        assertNull(bag.next())
        bag.update(listOf("only"))
        assertEquals(listOf("only", "only"), listOf(bag.next(), bag.next()))
        bag.update(emptyList())
        assertNull(bag.next())
    }
}
