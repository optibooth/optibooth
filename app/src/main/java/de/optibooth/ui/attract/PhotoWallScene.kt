package de.optibooth.ui.attract

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.withTransform
import de.optibooth.settings.AttractMood
import de.optibooth.ui.BoothMotion
import de.optibooth.ui.attract.PrintArt.drawPrint
import kotlin.math.abs
import kotlin.math.hypot

/** Prints float in three depths; the view shows a group of them, then each one almost as large as the screen, see [WallTour]. */
@Composable
internal fun PhotoWallScene(
    prints: AttractPrints,
    mood: AttractMood,
    clock: SceneClock,
    turns: ShuffleBag<AttractPrint>,
    turn: WallTurn,
    /** The view sets out to a print, or to a group (null). */
    onTravel: (AttractPrint?) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val unit = minOf(constraints.maxWidth, constraints.maxHeight).coerceAtLeast(1).toFloat()
        val tour = remember(constraints.maxWidth, constraints.maxHeight, mood, prints, turns, turn) {
            val world = WallWorld(constraints.maxWidth / unit.toDouble(), constraints.maxHeight / unit.toDouble())
            WallTour(world, WallPace.of(mood), prints, turns, turn, unit) { clock.ms }
        }
        val world = tour.world
        val travel by rememberUpdatedState(onTravel)
        val deleted = tour.hung.indices.filter { i -> tour.hung[i]?.let { prints.isDeleted(it.print) } == true }
        LaunchedEffect(tour, prints.all, prints.isComplete, deleted) { tour.fill(deleted) }
        LaunchedEffect(tour) { tour.run { travel(it) } }

        Canvas(Modifier.fillMaxSize()) {
            val now = clock.ms
            val leg = tour.leg ?: return@Canvas
            val sight = leg.sight(now)
            val pose = sight.pose
            val depth = leg.depth(now)
            val eye = Offset(center.x, size.height * (0.5 - sight.lift).toFloat())
            withTransform({ rotate(pose.roll.toFloat(), eye) }) {
                tour.hung.withIndex().mapNotNull { (i, h) -> h?.let { Triple(i, it, world.view(world.slots[i], pose)) } }
                    .filter { it.third.distance > WallOptics.nearest(sight.focus) }
                    .sortedByDescending { it.third.distance }
                    .forEach { (i, h, v) ->
                        val side = (WallWorld.PRINT_SIDE * v.scale * unit).toFloat()
                        val at = Offset(eye.x + (v.x * v.scale * unit).toFloat(), eye.y + (v.y * v.scale * unit).toFloat())
                        val reach = side * 0.75f
                        val far = hypot(size.width, size.height) / 2
                        if (abs(at.x - center.x) > far + reach || abs(at.y - center.y) > far + reach) return@forEach
                        val rel = v.distance / sight.focus
                        val fog = 1 - 0.5 * WallOptics.step(1.2, 2.7, v.distance)
                        val fresh = ((now - h.sinceMs) / BoothMotion.GRAND_MS.toDouble()).coerceIn(0.0, 1.0)
                        val closeUp = leg.closeUp(i, h.print)
                        val large = if (closeUp == null) 0.0 else WallOptics.large(leg.share(closeUp, now))
                        val (small, big, soft) = WallOptics.layers(WallOptics.passing(rel, sight.near, depth) * fog * fresh, large, WallOptics.softness(rel))
                        val tilt = world.slots[i].tilt
                        drawPrint(h.print.sharp, h.print.aspect, at, side, tilt, small)
                        if (closeUp != null) drawPrint(closeUp.large, h.print.aspect, at, side, tilt, big)
                        drawPrint(h.print.soft, h.print.aspect, at, side, tilt, soft)
                    }
            }
        }
    }
}
