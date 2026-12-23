package de.optibooth.io

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class AtomicFilesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun writesAndReplacesWithoutLeavingTempFiles() {
        val dir = tmp.newFolder()
        val f = File(dir, "a.json")
        AtomicFiles.writeText(f, "one")
        AtomicFiles.writeText(f, "two")
        assertEquals("two", f.readText())
        assertEquals(listOf("a.json"), dir.list()!!.toList())
    }

    @Test
    fun failedWriteKeepsTheOldFileIntact() {
        val dir = tmp.newFolder()
        val f = File(dir, "src.jpg")
        AtomicFiles.write(f, byteArrayOf(1, 2, 3))
        try {
            AtomicFiles.write(f) { out ->
                out.write(byteArrayOf(9, 9))
                throw IOException("disk full")
            }
            fail("expected IOException")
        } catch (_: IOException) {
        }
        assertArrayEquals(byteArrayOf(1, 2, 3), f.readBytes())
        assertEquals("no temp leftovers", 1, dir.listFiles()!!.size)
    }

    @Test
    fun createsMissingParentAndCleansStaleTemps() {
        val dir = File(tmp.root, "nested/deeper")
        AtomicFiles.write(File(dir, "x.bin"), byteArrayOf(5))
        assertTrue(File(dir, "x.bin").isFile)
        val stale = File(dir, ".x.bin.tmp-123").apply { writeText("half") }
        assertTrue(AtomicFiles.isTempFile(stale))
        assertFalse(AtomicFiles.isTempFile(File(dir, "x.bin")))
        AtomicFiles.cleanTempFiles(dir)
        assertFalse(stale.exists())
        assertTrue(File(dir, "x.bin").exists())
    }
}
