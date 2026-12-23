package de.optibooth.camera.driver.sony

import de.optibooth.camera.FocusArea
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Keeps the frame of a face at the size of the face. The body draws it around the eye as soon as it
 * focuses, so the frame would jump with every change between sharp and not sharp.
 */
internal class SonyFaceTracker {
    /** [area]: the whole face. [eye]: frame of its eye when the body switched to it, [face] at that moment. */
    private class Head(val area: FocusArea, val face: FocusArea = area, val eye: FocusArea? = null, lastEyeWidth: Float? = null) {
        /** Frames below this width are the eye, above it the face; both grow when somebody comes closer. */
        val eyeLimit = lastEyeWidth?.let { sqrt(it * area.width) } ?: (area.width * EYE_SHARE)
    }

    private var heads: List<Head> = emptyList()

    /** [frames] of one live-view image; returns whole faces. */
    fun update(frames: List<FocusArea>): List<FocusArea> {
        if (frames.isEmpty()) return emptyList() // remember the faces: they often come back as an eye
        heads = frames.map { frame ->
            val head = heads.filter { it.area.contains(frame) }.minByOrNull { abs(it.area.x - frame.x) + abs(it.area.y - frame.y) }
            if (head == null || frame.width > head.eyeLimit) Head(frame) else follow(head, frame)
        }
        return heads.map { it.area }
    }

    private fun follow(head: Head, eye: FocusArea): Head {
        val first = head.eye ?: eye
        val face = if (head.eye == null) head.area else head.face
        val scale = eye.width / first.width // comes closer or steps back
        val area = FocusArea(
            x = eye.x + (face.x - first.x) * scale,
            y = eye.y + (face.y - first.y) * scale,
            width = face.width * scale,
            height = face.height * scale,
            sharp = eye.sharp
        )
        return Head(area, face, first, eye.width)
    }

    private fun FocusArea.contains(other: FocusArea) = abs(other.x - x) <= width * REACH && abs(other.y - y) <= height * REACH

    private companion object {
        /** An eye frame starts at about a third of the face. */
        const val EYE_SHARE = 0.6f

        /** Half the face plus some movement between two images. */
        const val REACH = 0.75f
    }
}
