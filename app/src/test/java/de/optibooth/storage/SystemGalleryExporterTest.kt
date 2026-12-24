package de.optibooth.storage

import org.junit.Assert.assertEquals
import org.junit.Test

class SystemGalleryExporterTest {
    @Test
    fun `public folder is matched regardless of its letter case`() {
        assertEquals(
            "Android may report the folder as pictures/Optibooth/: with `=` public copies outlive the delete in the app",
            "relative_path LIKE ?",
            SystemGalleryExporter.IN_DIR,
        )
    }
}
