package de.optibooth.render.frame

import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.security.MessageDigest
import java.util.Random

/**
 * Guards [FrameDecomposer.VERSION]: stored frames are only re-decomposed when VERSION changes, so
 * any change of the decomposition output must come with a bump. Fixed fixtures are decomposed and
 * hashed; the hash is pinned per VERSION.
 */
class FrameDecomposerGoldenTest {

    private val pinned = mapOf(
        2 to "6bfffe88d212831c",
        3 to "0041eb314592ae01", 4 to "0041eb314592ae01", // English part labels, same geometry
        5 to "5ba4328e483687a9" // closed frames are taken apart; with the fixture "ring"
    )

    private class Grid(val w: Int, val h: Int) {
        val a = IntArray(w * h)
        fun fill(x0: Int, y0: Int, x1: Int, y1: Int, v: Int = 255) {
            for (y in y0..y1) for (x in x0..x1) a[y * w + x] = v
        }
    }

    private fun fixtures(): List<Pair<String, Grid>> {
        val out = mutableListOf<Pair<String, Grid>>()
        out += "corner" to Grid(300, 200).apply { fill(240, 140, 280, 190) }
        out += "garland" to Grid(300, 200).apply { fill(0, 0, 299, 12) }
        out += "row" to Grid(300, 200).apply { for (i in 0 until 8) fill(10 + i * 36, 175, 30 + i * 36, 199) }
        out += "stripFigure" to Grid(300, 200).apply { fill(285, 0, 299, 199); fill(220, 40, 299, 199) }
        out += "ornaments" to Grid(300, 200).apply { fill(10, 0, 22, 40); fill(34, 0, 46, 50); fill(254, 0, 266, 50); fill(278, 0, 290, 40) }
        out += "portraitMixed" to Grid(160, 240).apply {
            fill(0, 0, 159, 8); fill(0, 0, 6, 239); fill(60, 100, 100, 140); fill(150, 230, 159, 239); fill(155, 120, 156, 121)
        }
        out += "softEdges" to Grid(200, 200).apply {
            for (x in 0 until 200) fill(x, 190, x, 199, (x * 255) / 199) // alpha ramp across the threshold
            fill(90, 0, 110, 30, 24) // exactly at the threshold: transparent
            fill(120, 0, 130, 30, 25)
        }
        out += "speckles" to Grid(240, 160).apply {
            val rnd = Random(42)
            repeat(400) { val x = rnd.nextInt(w); val y = rnd.nextInt(h); fill(x, y, x, y, 60 + rnd.nextInt(196)) }
            fill(0, 150, 239, 159)
        }
        out += "ring" to Grid(300, 200).apply { fill(0, 0, 299, 9); fill(0, 185, 299, 199); fill(0, 0, 9, 199); fill(290, 0, 299, 199); fill(0, 0, 29, 24) }
        return out
    }

    private fun canonical(name: String, f: AdaptiveFrame): String = buildString {
        append(name).append(' ').append(f.sourceW).append('x').append(f.sourceH).append('\n')
        for (p in f.parts) {
            append(p.id).append('|').append(p.label).append('|').append(p.anchor).append('|').append(p.fit).append('|')
            append(p.boundsL).append(',').append(p.boundsT).append(',').append(p.boundsR).append(',').append(p.boundsB)
            append('|').append(p.endCap).append('\n')
            for (pc in p.pieces) {
                append("  ").append(pc.file).append(' ').append(pc.srcL).append(',').append(pc.srcT).append(',')
                    .append(pc.srcR).append(',').append(pc.srcB).append('\n')
            }
        }
    }

    private fun actualHash(): String {
        val text = fixtures().joinToString("") { (name, g) ->
            canonical(name, FrameDecomposer.decompose(g.a, g.w, g.h, g.w * 20, g.h * 20))
        }
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)
    }

    @Test
    fun decompositionMatchesThePinnedHashOfThisVersion() {
        val actual = actualHash()
        val expected = pinned[FrameDecomposer.VERSION]
            ?: fail("no pinned hash for FrameDecomposer.VERSION=${FrameDecomposer.VERSION}: add ${FrameDecomposer.VERSION} to \"$actual\"")
        assertEquals(
            "decomposition rules changed – bump FrameDecomposer.VERSION and update the pinned hash (actual=$actual)",
            expected,
            actual
        )
    }
}
