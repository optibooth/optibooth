package de.optibooth.ui.attract

import kotlin.random.Random

/**
 * Random slideshow order without the usual shuffle annoyances: every item is shown once per
 * round in a fresh random order, a round never starts with the item the previous one ended on,
 * and items that newly appear (a guest's fresh photo) jump the queue. Not thread-safe.
 */
class ShuffleBag<T>(private val random: Random = Random.Default) {
    private var known: Set<T> = emptySet()
    private val queue = ArrayDeque<T>()
    private var last: T? = null

    val isEmpty: Boolean get() = known.isEmpty()

    /** Replaces the item set; removed items leave the queue, new ones are shown next (newest first as given). */
    fun update(items: List<T>) {
        val next = items.toSet()
        queue.removeAll { it !in next }
        val fresh = if (known.isEmpty()) emptyList() else items.filter { it !in known }
        known = next
        for (item in fresh.asReversed()) {
            queue.remove(item)
            queue.addFirst(item)
        }
        if (last != null && last !in next) last = null
    }

    /** Next item, or null while empty. */
    fun next(): T? {
        if (known.isEmpty()) return null
        if (queue.isEmpty()) refill()
        return queue.removeFirst().also { last = it }
    }

    private fun refill() {
        val round = known.shuffled(random).toMutableList()
        val prev = last
        if (round.size > 1 && round.first() == prev) {
            // Swap the repeat away from the round boundary.
            val swapWith = 1 + random.nextInt(round.size - 1)
            round[0] = round[swapWith].also { round[swapWith] = round[0] }
        }
        queue.addAll(round)
    }
}
