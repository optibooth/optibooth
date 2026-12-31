package de.optibooth.ui.attract

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import de.optibooth.settings.AttractMood
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.attract.PrintArt.drawPrint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.hypot

/** A print on the wall and since when. */
private class Hung(val print: AttractPrint, val sinceMs: Long)

/** One flight to a print. */
private class Flight(val slot: Int, val print: AttractPrint, val to: WallPose, val startMs: Long, val large: ImageBitmap)

private class WallPace(val speed: Double, val pauseMs: Long, val flightMs: Long, val travel: Double)

private val CALM_PACE = WallPace(speed = 1.0, pauseMs = 1_600, flightMs = 7_600, travel = 0.31)
private val PARTY_PACE = WallPace(speed = 2.2, pauseMs = 700, flightMs = 4_800, travel = 0.30)

/** Prints float in three depths; the view flies to one after the other, a guest's new photo first. */
@Composable
internal fun PhotoWallScene(prints: AttractPrints, mood: AttractMood, clock: SceneClock, onColors: (PhotoColors) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val unit = minOf(constraints.maxWidth, constraints.maxHeight).coerceAtLeast(1).toFloat()
        val world = remember(constraints.maxWidth, constraints.maxHeight) {
            WallWorld(constraints.maxWidth / unit.toDouble(), constraints.maxHeight / unit.toDouble())
        }
        val hung = remember(world) { mutableStateListOf<Hung?>().apply { repeat(world.slots.size) { add(null) } } }
        var flight by remember(world) { mutableStateOf<Flight?>(null) }
        val pace = if (mood == AttractMood.PARTY) PARTY_PACE else CALM_PACE
        val showColors by rememberUpdatedState(onColors)

        // Fills free places; what hangs stays, unless its photo was deleted.
        val spread = remember(world) { ShuffleBag<AttractPrint>() }
        val deleted = hung.indices.filter { i -> hung[i]?.let { prints.isDeleted(it.print) } == true }
        LaunchedEffect(world, prints.all, prints.isComplete, deleted) {
            deleted.forEach { hung[it] = null }
            spread.update(prints.all)
            if (prints.isComplete) {
                for (i in hung.indices) if (hung[i] == null) hung[i] = spread.next()?.let { Hung(it, clock.ms) }
            } else {
                // Each of the first ones hangs once, or the wall would consist of copies of them.
                val new = prints.all.filter { p -> hung.none { it?.print === p } }
                new.zip(hung.indices.filter { hung[it] == null }).forEach { (p, i) -> hung[i] = Hung(p, clock.ms) }
            }
        }

        val turns = remember(world) { ShuffleBag<AttractPrint>() }
        LaunchedEffect(world, pace) {
            flight = null
            snapshotFlow { prints.all.isNotEmpty() }.first { it }
            while (true) {
                delay(pace.pauseMs)
                turns.update(prints.favorites)
                var next = turns.next() ?: continue
                val from = world.wander((clock.ms + LOAD_MS) / 1000.0, pace.speed)
                fun way(i: Int) = world.view(world.slots[i], from).let { hypot(it.x, it.y) }
                // Photos that others have replaced go where nobody sees it.
                hung.indices.filter { i -> hung[i]?.let { it.print !in prints.all } == true && world.isHidden(world.slots[i], from) }
                    .forEach { hung[it] = spread.next()?.let { p -> Hung(p, clock.ms) } }
                // The middle layer: far enough to be a flight, with others still behind it.
                val middle = world.slots.indices.filter { world.slots[it].z in 1.3..2.1 }
                var slot = middle.filter { hung[it]?.print === next }.minByOrNull(::way)
                if (slot == null) {
                    slot = middle.filter { hung[it] == null || world.isHidden(world.slots[it], from) }.randomOrNull()
                    if (slot != null) hung[slot] = Hung(next, clock.ms)
                    else {
                        // No unseen place for it: one that hangs there already takes its turn.
                        slot = middle.filter { hung[it]?.print in prints.favorites }.minByOrNull(::way) ?: continue
                        next = hung[slot]?.print ?: continue
                    }
                }
                val large = prints.large(next)
                // Deleted meanwhile.
                if (large == null || hung[slot]?.print !== next) continue
                val start = world.wander(clock.ms / 1000.0, pace.speed)
                showColors(next.colors)
                flight = Flight(slot, next, world.inFrontOf(world.slots[slot], next.aspect, start), clock.ms, large)
                delay(pace.flightMs)
                flight = null
            }
        }

        Canvas(Modifier.fillMaxSize()) {
            val now = clock.ms
            val f = flight
            val p = if (f == null) 0.0 else (now - f.startMs).toDouble() / pace.flightMs
            val near = if (f == null) 0.0 else WallWorld.flight(p, pace.travel, BoothMotion.Travel::transform)
            val wander = world.wander(now / 1000.0, pace.speed)
            val pose = if (f == null) wander else wander.towards(f.to.copy(z = f.to.z + WallWorld.breath(p)), near)
            val focusAt = if (f == null) 1.0 else 1.0 + (world.slots[f.slot].z - f.to.z - 1.0) * near
            // Room for the title above and the button below: the view rests a little above the middle.
            val eye = Offset(center.x, size.height * (0.5f - 0.055f * near.toFloat()))
            withTransform({ rotate(pose.roll.toFloat(), eye) }) {
                hung.withIndex().mapNotNull { (i, h) -> h?.let { Triple(i, it, world.view(world.slots[i], pose)) } }
                    .filter { it.third.distance > 0.1 }
                    .sortedByDescending { it.third.distance }
                    .forEach { (i, h, v) ->
                        val isGoal = f != null && i == f.slot && h.print === f.print
                        val rel = v.distance / focusAt
                        // What the view passes on its way must not cover what it flies to.
                        val passing = if (isGoal) 1f else step(0.55, 0.9, rel)
                        val fog = 1f - 0.5f * step(1.2, 2.7, v.distance)
                        val fresh = ((now - h.sinceMs) / BoothMotion.GRAND_MS.toFloat()).coerceIn(0f, 1f)
                        val alpha = passing * fog * fresh
                        val soft = if (isGoal) (1 - near).toFloat() * softness(rel) else softness(rel)
                        val side = (WallWorld.PRINT_SIDE * v.scale * unit).toFloat()
                        val at = Offset(eye.x + (v.x * v.scale * unit).toFloat(), eye.y + (v.y * v.scale * unit).toFloat())
                        val reach = side * 0.75f
                        val far = hypot(size.width, size.height) / 2
                        if (abs(at.x - center.x) > far + reach || abs(at.y - center.y) > far + reach) return@forEach
                        val tilt = world.slots[i].tilt
                        // One lies on the other: together they are exactly as opaque as [alpha], at every softness.
                        if (soft < 0.996f) drawPrint(h.print.sharp, h.print.aspect, at, side, tilt, alpha * (1 - soft) / (1 - alpha * soft))
                        if (isGoal) drawPrint(f.large, h.print.aspect, at, side, tilt, alpha * step(0.35, 0.8, near))
                        if (soft > 0.01f) drawPrint(h.print.soft, h.print.aspect, at, side, tilt, alpha * soft)
                    }
            }
        }
    }
}

/** About as long as it takes to load a large print. */
private const val LOAD_MS = 200

/** 0: in focus, 1: far out of it; [rel]: distance compared with the one in focus. */
private fun softness(rel: Double): Float = ((abs(rel - 1) - 0.25) / 1.0).coerceIn(0.0, 1.0).toFloat()

private fun step(from: Double, to: Double, v: Double): Float {
    val t = ((v - from) / (to - from)).coerceIn(0.0, 1.0)
    return (t * t * (3 - 2 * t)).toFloat()
}
