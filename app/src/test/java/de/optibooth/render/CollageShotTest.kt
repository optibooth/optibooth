package de.optibooth.render

import de.optibooth.settings.CaptureMode
import de.optibooth.settings.CollageLook
import de.optibooth.settings.CollageStyle
import de.optibooth.settings.PhotoLook
import de.optibooth.settings.isComposite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CollageShotTest {

    @Test
    fun everyPhotoOfEveryTemplateIsFoundOnceOnTheCollage() {
        for (mode in CaptureMode.entries.filter { it.isComposite }) for (style in CollageStyle.entries) for (hasTitle in listOf(true, false)) {
            val shots = CollageShot.of(mode, CollageLook(style), PhotoLook.NONE, hasTitle) { File("$it") to (it == 1) }
            val what = "$mode, $style"
            assertEquals("$what: one place for each photo, in the order they were taken", List(mode.photoCount) { "$it" }, shots.map { it.file.name })
            assertTrue("$what: mirroring belongs to its photo", shots.all { it.mirrored == (it.file.name == "1") })
            for (s in shots) assertTrue("$what: photo ${s.file} lies outside", s.x in 0f..1f && s.y in 0f..1f && s.w in 0.01f..1.1f && s.h in 0.01f..1.1f)
        }
    }

    @Test
    fun aMissingPhotoIsLeftOut() {
        val shots = CollageShot.of(CaptureMode.STRIP_3, CollageLook(), PhotoLook.NONE, hasTitle = true) { if (it == 0) null else File("$it") to false }
        assertEquals(listOf("1", "2"), shots.map { it.file.name })
    }
}
