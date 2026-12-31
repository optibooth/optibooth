package de.optibooth.ui.attract

import androidx.compose.ui.graphics.ImageBitmap
import de.optibooth.settings.AttractMood
import kotlin.math.abs
import kotlin.math.hypot

/** How long the view rests in front of the photo wall and how long it is on its way, in ms. */
internal class WallPace(
    /** Of the drift along the wall. */
    val speed: Double,
    val overviewMs: Long,
    val approachMs: Long,
    val closeUpMs: Long,
    /** From one close-up to the next. */
    val hopMs: Long,
    val returnMs: Long
) {
    /** From the first sight of a group of [photos] to the first sight of the next one. */
    fun groupMs(photos: Int): Long = overviewMs + approachMs + photos * closeUpMs + (photos - 1) * hopMs + returnMs

    companion object {
        /** Photos of a group. */
        const val GROUP = 4

        private val CALM = WallPace(speed = 1.0, overviewMs = 4_500, approachMs = 2_800, closeUpMs = 4_800, hopMs = 2_800, returnMs = 3_200)
        private val PARTY = WallPace(speed = 2.2, overviewMs = 2_600, approachMs = 1_700, closeUpMs = 2_600, hopMs = 1_500, returnMs = 1_900)

        fun of(mood: AttractMood): WallPace = if (mood == AttractMood.PARTY) PARTY else CALM
    }
}

/** What the viewer sees: [near] 0 the group, 1 a single print; [focusZ] the depth that is sharp; [lift] of the middle, part of the height. */
internal class WallSight(val pose: WallPose, val focusZ: Double, val near: Double, val lift: Double) {
    val focus: Double get() = focusZ - pose.z
}

/** Where the view rests. */
internal sealed interface WallStop {
    fun sight(ms: Long): WallSight
}

/** A group as a whole, drifting past. Its middle is at [x], [y] at the time [middleMs]. */
internal class Overview(private val world: WallWorld, private val speed: Double, x: Double, y: Double, middleMs: Long) : WallStop {
    private val dx: Double
    private val dy: Double

    init {
        val there = world.wander(middleMs / 1000.0, speed)
        dx = x - there.x
        dy = y - there.y
    }

    override fun sight(ms: Long): WallSight {
        val pose = world.wander(ms / 1000.0, speed)
        return WallSight(pose.copy(x = pose.x + dx, y = pose.y + dy), FOCUS_Z, near = 0.0, lift = 0.0)
    }

    private companion object {
        /** Between the front and the middle layer: both are sharp. */
        const val FOCUS_Z = 1.2
    }
}

/** One print, almost as large as the screen; while the view rests it still comes a little closer. */
internal class CloseUp(
    world: WallWorld,
    /** Index of its place. */
    val slot: Int,
    val print: AttractPrint,
    val large: ImageBitmap,
    /** Where the group was seen from: its prints repeat themselves along the wall. */
    group: WallPose,
    private val arrivesMs: Long,
    private val holdMs: Long
) : WallStop {
    private val first = world.inFrontOf(world.slots[slot], print.aspect, group, WallWorld.FILL_FROM)
    private val last = world.inFrontOf(world.slots[slot], print.aspect, group, WallWorld.FILL_TO)
    private val focusZ = world.slots[slot].z
    private val lift = world.lift(print.aspect)

    override fun sight(ms: Long) =
        WallSight(first.towards(last, WallOptics.step(0.0, 1.0, (ms - arrivesMs).toDouble() / holdMs)), focusZ, near = 1.0, lift)
}

/** The view travels between two stops; afterwards it rests at [to]. A function of time only. Unit-tested. */
internal class WallLeg(val from: WallStop, val to: WallStop, private val startMs: Long, private val travelMs: Long) {

    /** From one close-up to the next the view steps back, the farther the more: both are in sight on the way. */
    private val stepBack: Double = if (from is CloseUp && to is CloseUp) {
        val a = from.sight(startMs).pose
        val b = to.sight(startMs).pose
        (0.55 * hypot(b.x - a.x, b.y - a.y)).coerceAtMost(0.8)
    } else 0.0

    /** Softer than [de.optibooth.ui.BoothMotion.Travel], which would rush the whole picture past the eyes. */
    private fun progress(ms: Long): Double {
        if (travelMs <= 0) return 1.0
        val t = ((ms - startMs).toDouble() / travelMs).coerceIn(0.0, 1.0)
        return t * t * t * (t * (6 * t - 15) + 10)
    }

    fun sight(ms: Long): WallSight {
        val p = progress(ms)
        val a = from.sight(ms)
        val b = to.sight(ms)
        fun mix(from: Double, to: Double, part: Double = p) = from + (to - from) * part
        // The closer the view is, the faster the prints seem to pass: sideways it goes when it is far away.
        val far = WallWorld.MIDDLE_Z - a.pose.z
        val near = WallWorld.MIDDLE_Z - b.pose.z
        val aside = p * (far + (near - far) * p / 2) / ((far + near) / 2)
        val pose = WallPose(
            mix(a.pose.x, b.pose.x, aside), mix(a.pose.y, b.pose.y, aside),
            mix(a.pose.z, b.pose.z) - stepBack * 4 * p * (1 - p), mix(a.pose.roll, b.pose.roll)
        )
        return WallSight(pose, mix(a.focusZ, b.focusZ), mix(a.near, b.near), mix(a.lift, b.lift))
    }

    /** 0..1: how much of the view belongs to [stop]. */
    fun share(stop: WallStop, ms: Long): Double = when {
        from === to -> 1.0
        stop === to -> progress(ms)
        else -> 1 - progress(ms)
    }

    /** The close-up of [print] at place [slot], if the view comes from there or goes there. */
    fun closeUp(slot: Int, print: AttractPrint): CloseUp? = of(to, slot, print) ?: of(from, slot, print)

    private fun of(stop: WallStop, slot: Int, print: AttractPrint) = (stop as? CloseUp)?.takeIf { it.slot == slot && it.print === print }
}

/** What distance does to a print. Unit-tested. */
internal object WallOptics {
    /** 0: in focus, 1: far out of it; [rel]: distance compared with the one in focus. */
    fun softness(rel: Double): Double = ((abs(rel - 1) - 0.25) / 1.0).coerceIn(0.0, 1.0)

    /** What the view passes on its way to a print must not cover it: opacity at [rel] while the view is as [near]. */
    fun passing(rel: Double, near: Double): Double = 1 - step(0.0, 0.3, near) * (1 - step(0.55, 0.9, rel))

    /** How much of the print in screen resolution is seen when the view is [near] it: it comes in while everything moves. */
    fun large(near: Double): Double = step(0.5, 0.85, near)

    /**
     * Opacities of the same print, lying on each other from bottom to top: as it hangs, in screen
     * resolution ([large] 0..1), out of focus ([soft] 0..1). Together they are exactly as opaque as [alpha].
     */
    fun layers(alpha: Double, large: Double, soft: Double): Triple<Float, Float, Float> {
        val top = alpha * soft
        val big = alpha * (1 - soft) * large
        val small = alpha * (1 - soft) * (1 - large)
        fun below(part: Double, covered: Double) = if (part <= 0) 0f else (part / (1 - covered)).coerceIn(0.0, 1.0).toFloat()
        return Triple(below(small, top + big), below(big, top), top.toFloat())
    }

    fun step(from: Double, to: Double, v: Double): Double {
        val t = ((v - from) / (to - from)).coerceIn(0.0, 1.0)
        return t * t * (3 - 2 * t)
    }
}
