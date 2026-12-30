package de.optibooth.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MotionTokensTest {

    @Test
    fun durationsComeFromBoothMotion() {
        val bare = Regex("""\btween\(\s*(durationMillis = )?[0-9]""")
        val found = File("src/main/java/de/optibooth/ui").walkTopDown().filter { it.extension == "kt" && it.name != "BoothMotion.kt" }
            .flatMap { f -> f.readLines().withIndex().filter { bare.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}" } }
            .toList()
        assertTrue("Use BoothMotion.quick()/standard()/scene()/... or a named constant instead of a bare duration: $found", found.isEmpty())
    }
}
