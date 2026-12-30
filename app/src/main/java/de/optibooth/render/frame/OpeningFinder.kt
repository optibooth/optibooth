package de.optibooth.render.frame

/**
 * Finds the opening for the photo in an uploaded frame: a see-through area in the middle with frame on
 * all sides. The photo is then cropped to it, instead of lying hidden below the frame.
 */
internal object OpeningFinder {
    private const val CLEAR = 24

    /** Smaller ones are holes of the drawing; larger ones a thin edge that may well lie on the photo. */
    private const val MIN_SHARE = 0.3f
    private const val MAX_SHARE = 0.93f

    /** @return left, top, right, bottom as shares of the picture, or null: the frame lies on the photo. */
    fun find(alpha: IntArray, gw: Int, gh: Int): FrameWindow? {
        val (l, t, r, b) = hole(alpha, gw, gh) ?: return null
        // One cell more on every side: the photo has to reach below the soft edge of the frame.
        val window = FrameWindow(
            (l - 1).coerceAtLeast(0) / gw.toFloat(), (t - 1).coerceAtLeast(0) / gh.toFloat(),
            (r + 2).coerceAtMost(gw) / gw.toFloat(), (b + 2).coerceAtMost(gh) / gh.toFloat()
        )
        return window.takeIf { it.width * it.height in MIN_SHARE..MAX_SHARE }
    }

    /** Bounds (left, top, right, bottom; last cells included) of the see-through area around the center, or null if it is not closed. */
    fun hole(alpha: IntArray, gw: Int, gh: Int): IntArray? {
        require(alpha.size == gw * gh)
        val start = (gh / 2) * gw + gw / 2
        if (alpha[start] > CLEAR) return null
        val seen = BooleanArray(alpha.size)
        val queue = IntArray(alpha.size)
        var head = 0
        var tail = 0
        seen[start] = true
        queue[tail++] = start
        var l = gw
        var t = gh
        var r = 0
        var b = 0
        while (head < tail) {
            val i = queue[head++]
            val x = i % gw
            val y = i / gw
            if (x == 0 || y == 0 || x == gw - 1 || y == gh - 1) return null // open to the edge: separate motifs
            l = minOf(l, x); r = maxOf(r, x); t = minOf(t, y); b = maxOf(b, y)
            for (n in intArrayOf(i - 1, i + 1, i - gw, i + gw)) {
                if (!seen[n] && alpha[n] <= CLEAR) {
                    seen[n] = true
                    queue[tail++] = n
                }
            }
        }
        return intArrayOf(l, t, r, b)
    }
}
