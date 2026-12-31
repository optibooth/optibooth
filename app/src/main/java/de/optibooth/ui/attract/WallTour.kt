package de.optibooth.ui.attract

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import de.optibooth.render.CollageShot
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** A print on the wall and since when. */
internal class Hung(val print: AttractPrint, val sinceMs: Long)

/** What the photo wall needs from [AttractPrints]. */
internal interface WallPhotos {
    val all: List<AttractPrint>
    val favorites: List<AttractPrint>
    val isComplete: Boolean
    fun isDeleted(print: AttractPrint): Boolean

    /** [print] with [longSide] pixels at most; null if it cannot be read any more. */
    suspend fun closeUp(print: AttractPrint, longSide: Int): ImageBitmap?

    /** The photos in a collage; empty for others, or if they are not known. */
    suspend fun inside(print: AttractPrint): List<CollageShot> = emptyList()

    /** The whole photo with as many pixels as [longSide] says for its format at most; null if it cannot be read. */
    suspend fun closeUp(shot: CollageShot, longSide: (aspect: Float) -> Int): LargePhoto? = null
}

internal class LargePhoto(val image: ImageBitmap, val aspect: Float)

/** Between the photo wall and whoever changes the scene: a change waits for the end of a group. */
@Stable
internal class WallTurn {
    /** Groups of which every photo had its close-up. */
    var groupsShown by mutableIntStateOf(0)

    /** Another scene is about to come: the view stays with the group as a whole. */
    var isLeaving by mutableStateOf(false)
}

/**
 * The way along the photo wall: a group as a whole, each of its photos almost as large as the screen,
 * the next group. In a collage the view goes on into each of its photos. A guest's new photo comes first. Prints are exchanged only where nobody sees it.
 * Only the photo on show and the next one are kept large. [unit]: short side of the screen in px. Unit-tested.
 */
@Stable
internal class WallTour(
    val world: WallWorld,
    private val pace: WallPace,
    private val photos: WallPhotos,
    /** Outlives the scene: the next time it goes on with other photos. */
    private val turns: ShuffleBag<AttractPrint>,
    private val turn: WallTurn,
    private val unit: Float,
    private val now: () -> Long
) {
    private class Member(val slot: Int, val print: AttractPrint)
    /** What the view goes to next, with the picture for it. */
    private sealed interface Shot { val member: Member }
    private class PrintShot(override val member: Member, val large: ImageBitmap) : Shot
    private class InsideShot(val whole: CloseUp, val shot: CollageShot, val large: LargePhoto) : Shot {
        override val member = Member(whole.slot, whole.print)
    }

    val hung = mutableStateListOf<Hung?>().apply { repeat(world.slots.size) { add(null) } }

    /** null: there is nothing to see yet. */
    var leg by mutableStateOf<WallLeg?>(null)
        private set

    private val spread = ShuffleBag<AttractPrint>()
    private val waiting = ArrayDeque<Member>()

    /** Photos of the collage on show that the view has not gone into yet. */
    private val insets = ArrayDeque<CollageShot>()

    /** From where the present group is seen as a whole. */
    private var groupPose = WallPose(0.0, 0.0, 0.0, 0.0)

    /** Fills free places; what hangs stays, unless its photo was [deleted]. */
    fun fill(deleted: List<Int>) {
        deleted.forEach { hung[it] = null }
        spread.update(photos.all)
        if (photos.isComplete) {
            for (i in hung.indices) if (hung[i] == null) hung[i] = spread.next()?.let { Hung(it, now()) }
        } else {
            // Each of the first ones hangs once, or the wall would consist of copies of them.
            val new = photos.all.filter { p -> hung.none { it?.print === p } }
            new.zip(hung.indices.filter { hung[it] == null }).forEach { (p, i) -> hung[i] = Hung(p, now()) }
        }
    }

    /** Runs until it is cancelled. [onTravel]: the view sets out to a print, or to a group (null). */
    suspend fun run(onTravel: (AttractPrint?) -> Unit) {
        while (photos.favorites.isEmpty()) delay(POLL_MS)
        onTravel(null)
        var here: WallStop = gather()
        leg = WallLeg(here, here, now(), 0)
        while (true) {
            val restMs = when (here) {
                is Overview -> pace.overviewMs
                is CloseUp -> pace.closeUpMs
                is Inside -> pace.insideMs
            }
            val dueMs = now() + restMs
            // During the rest: what comes next is there before the view sets out.
            if (here is CloseUp) {
                insets.clear()
                insets += photos.inside(here.print)
            }
            var shot = nextShot(here)
            var group = if (shot == null) gather(dueMs + pace.returnMs) else null
            rest(here, dueMs)
            while (shot != null && !hangs(shot.member)) {
                shot = nextShot(here)
                if (shot == null) group = gather(now() + pace.returnMs)
            }
            val travelMs = when {
                shot == null -> pace.returnMs
                shot is InsideShot -> pace.dipMs
                here is Overview -> pace.approachMs
                else -> pace.hopMs
            }
            val startMs = now()
            val next = when (shot) {
                is PrintShot -> CloseUp(world, shot.member.slot, shot.member.print, shot.large, groupPose, startMs + travelMs, pace.closeUpMs)
                is InsideShot -> Inside(world, shot.whole, shot.shot, shot.large, groupPose, startMs + travelMs, pace.insideMs)
                null -> group ?: here
            }
            onTravel(shot?.member?.print)
            leg = WallLeg(here, next, startMs, travelMs)
            while (now() < startMs + travelMs) delay((startMs + travelMs - now()).coerceIn(MIN_WAIT_MS, POLL_MS))
            // The large print the view came from is not kept any longer.
            leg = WallLeg(next, next, now(), 0)
            here = next
            if (next is Overview) turn.groupsShown++
        }
    }

    /** Until [dueMs]; shorter if the photo is deleted, longer if another scene is about to come. */
    private suspend fun rest(here: WallStop, dueMs: Long) {
        val print = wholeOf(here)
        while (if (print != null) now() < dueMs && hangs(print) else now() < dueMs || turn.isLeaving) {
            delay((dueMs - now()).coerceIn(MIN_WAIT_MS, POLL_MS))
        }
    }

    private fun hangs(member: Member) = hung[member.slot]?.print === member.print
    private fun hangs(closeUp: CloseUp) = hung[closeUp.slot]?.print === closeUp.print
    private fun wholeOf(stop: WallStop): CloseUp? = (stop as? Inside)?.whole ?: stop as? CloseUp

    /** The next photo in the collage the view is [here] with, or else of the group, that can still be shown. */
    private suspend fun nextShot(here: WallStop): Shot? {
        val whole = wholeOf(here)
        while (whole != null && hangs(whole)) {
            val shot = insets.removeFirstOrNull() ?: break
            val large = photos.closeUp(shot) { aspect -> (world.closeUpSide(aspect) * unit).roundToInt() }
            if (large != null) return InsideShot(whole, shot, large)
        }
        while (true) {
            val member = waiting.removeFirstOrNull() ?: return null
            if (!hangs(member)) continue
            val large = photos.closeUp(member.print, (world.closeUpSide(member.print.aspect) * unit).roundToInt())
            if (large != null && hangs(member)) return PrintShot(member, large)
        }
    }

    /** Hangs the next group where it is not seen yet; the view arrives there at [arrivesMs]. */
    private fun gather(arrivesMs: Long = now()): Overview {
        val isFirst = leg == null
        val from = leg?.sight(now())?.pose ?: world.wander(now() / 1000.0, pace.speed)
        fun isUnseen(i: Int) = isFirst || hung[i] == null || world.isHidden(world.slots[i], from)
        // Photos that others have replaced go where nobody sees it.
        for (i in hung.indices) if (hung[i]?.let { it.print !in photos.all } == true && isUnseen(i)) hung[i] = spread.next()?.let { Hung(it, now()) }

        turns.update(photos.favorites)
        val group = world.group(from, isFirst, minOf(WallPace.GROUP, photos.favorites.size), ::isUnseen)
        val picks = LinkedHashSet<AttractPrint>()
        // Where one round ends and the next begins, a photo can come twice.
        repeat(2 * group.slots.size) { if (picks.size < group.slots.size) turns.next()?.let(picks::add) }
        waiting.clear()
        group.slots.zip(picks).forEach { (slot, print) ->
            val before = hung[slot]
            // It changes places instead of hanging there twice.
            if (before?.print !== print) hung.indices.firstOrNull { it !in group.slots && hung[it]?.print === print && isUnseen(it) }?.let { hung[it] = before }
            hung[slot] = Hung(print, now())
            waiting += Member(slot, print)
        }
        groupPose = WallPose(group.x, group.y, 0.0, 0.0)
        return Overview(world, pace.speed, group.x, group.y, arrivesMs + pace.overviewMs / 2)
    }

    private companion object {
        const val POLL_MS = 100L
        const val MIN_WAIT_MS = 4L
    }
}
