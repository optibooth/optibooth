package de.optibooth.ui.attract

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import de.optibooth.settings.AttractMood
import de.optibooth.ui.attract.PrintArt.drawPrint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

private class Falling(val print: AttractPrint, val large: ImageBitmap)

/** Prints sail down onto a pile until a gust takes them away, see [RainMotion]. */
@Composable
internal fun PrintRainScene(prints: AttractPrints, mood: AttractMood, onColors: (PhotoColors) -> Unit) {
    val clock = rememberSceneClock()
    val showColors by rememberUpdatedState(onColors)
    val falling = remember { mutableStateMapOf<Int, Falling>() }
    var round by remember { mutableIntStateOf(0) }
    val turns = remember { ShuffleBag<AttractPrint>() }
    /** The clock runs on, a round starts when its first print is there. */
    var startMs by remember { mutableIntStateOf(Int.MAX_VALUE) }
    LaunchedEffect(mood) {
        snapshotFlow { prints.all.isNotEmpty() }.first { it }
        while (true) {
            falling.clear()
            for (i in 0 until RainMotion.PRINTS) {
                turns.update(prints.favorites)
                val next = turns.next()
                val large = next?.let { prints.large(it) }
                if (next != null && large != null) falling[i] = Falling(next, large)
                if (i == 0) startMs = clock.ms.toInt()
                val due = startMs + i * RainMotion.spacingMs(mood)
                delay((due - clock.ms).coerceAtLeast(0))
                next?.let { showColors(it.colors) }
            }
            delay((startMs + RainMotion.roundMs(mood) - clock.ms).coerceAtLeast(0))
            startMs = Int.MAX_VALUE
            round++
        }
    }
    LaunchedEffect(prints.all) {
        // A photo that was deleted meanwhile must not stay on the pile.
        falling.entries.filter { it.value.print !in prints.all }.forEach { falling.remove(it.key) }
    }
    Canvas(Modifier.fillMaxSize()) {
        val ms = clock.ms - startMs
        if (ms < 0) return@Canvas
        val unit = size.minDimension
        for (i in 0 until RainMotion.PRINTS) {
            val it = falling[i] ?: continue
            val pose = RainMotion.pose(i, ms, round, mood, size.width / unit.toDouble(), size.height / unit.toDouble()) ?: continue
            drawPrint(
                it.large, it.print.aspect,
                Offset(center.x + (pose.x * unit).toFloat(), center.y + (pose.y * unit).toFloat()),
                (RainMotion.PRINT_SIDE * pose.scale * unit).toFloat(), pose.angle.toFloat()
            )
        }
    }
}
