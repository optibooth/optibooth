package de.optibooth.ui.attract

import de.optibooth.settings.AttractMood
import de.optibooth.settings.AttractScene

/** Which scenes take turns, and for how long. Unit-tested. */
internal object AttractPlan {

    /**
     * The scenes to play, in their order. The mirror needs a live view. As long as there is no guest
     * photo it is the better picture and plays alone; without it the others show sample prints.
     */
    fun scenes(chosen: Set<AttractScene>, hasGuestPhotos: Boolean, hasLiveView: Boolean): List<AttractScene> {
        val playable = AttractScene.entries.filter { it in chosen.ifEmpty { AttractScene.DEFAULT } && (it != AttractScene.MIRROR || hasLiveView) }
        return when {
            playable.isEmpty() -> listOf(AttractScene.FLOATING_PRINTS)
            !hasGuestPhotos && AttractScene.MIRROR in playable -> listOf(AttractScene.MIRROR)
            else -> playable
        }
    }

    fun holdMs(scene: AttractScene, mood: AttractMood): Long = when (scene) {
        AttractScene.FLOATING_PRINTS -> 32_000L
        // The camera works for this one: three styles, then it rests again.
        AttractScene.MIRROR -> 3 * mirrorStyleMs(mood)
        AttractScene.PRINT_RAIN -> RainMotion.roundMs(mood) * if (mood == AttractMood.PARTY) 3 else 2
    }

    /** How long the mirror wears one look and frame. */
    fun mirrorStyleMs(mood: AttractMood): Long = if (mood == AttractMood.PARTY) 2_600L else 3_600L
}
