package de.optibooth.ui.attract

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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

private class Falling(val print: AttractPrint, val large: ImageBitmap, val startMs: Long)

/** Prints sail down onto a pile until a gust takes them away, see [RainMotion]. */
@Composable
internal fun PrintRainScene(prints: AttractPrints, mood: AttractMood, onColors: (PhotoColors) -> Unit) {
    val clock = rememberSceneClock()
    val showColors by rememberUpdatedState(onColors)
    val falling = remember { mutableStateMapOf<Int, Falling>() }
    var round by remember { mutableIntStateOf(0) }
    var gustMs by remember { mutableLongStateOf(Long.MAX_VALUE) }
    val turns = remember { ShuffleBag<AttractPrint>() }
    LaunchedEffect(mood) {
        snapshotFlow { prints.all.isNotEmpty() }.first { it }
        falling.clear()
        gustMs = Long.MAX_VALUE
        while (true) {
            for (i in 0 until RainMotion.PRINTS) {
                val dueMs = clock.ms + if (i == 0) 0 else RainMotion.spacingMs(mood)
                turns.update(prints.favorites)
                val next = turns.next()
                val large = next?.let { prints.large(it) }
                delay((dueMs - clock.ms).coerceAtLeast(0))
                // It starts to fall when it is there, never in the middle of the air.
                if (next != null && large != null && next in prints.all) {
                    falling[i] = Falling(next, large, clock.ms)
                    showColors(next.colors)
                }
            }
            delay(RainMotion.PILE_MS)
            gustMs = clock.ms
            delay(RainMotion.CLEAR_MS)
            falling.clear()
            gustMs = Long.MAX_VALUE
            round++
        }
    }
    val deleted = falling.entries.filter { prints.isDeleted(it.value.print) }.map { it.key }
    LaunchedEffect(deleted) { deleted.forEach { falling.remove(it) } }
    Canvas(Modifier.fillMaxSize()) {
        val now = clock.ms
        val unit = size.minDimension
        for (i in 0 until RainMotion.PRINTS) {
            val print = falling[i] ?: continue
            val pose = RainMotion.pose(
                i, now - print.startMs, if (gustMs == Long.MAX_VALUE) -1L else now - gustMs, round, size.width / unit.toDouble(), size.height / unit.toDouble()
            ) ?: continue
            drawPrint(
                print.large, print.print.aspect,
                Offset(center.x + (pose.x * unit).toFloat(), center.y + (pose.y * unit).toFloat()),
                (RainMotion.PRINT_SIDE * pose.scale * unit).toFloat(), pose.angle.toFloat()
            )
        }
    }
}
