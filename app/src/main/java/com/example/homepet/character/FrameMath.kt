package com.example.homepet.character

/** Pure playback maths (unit-tested): frame order, sprite-sheet cells, timing. */
object FrameMath {
    private val TOK = Regex("\\d+|\\D+")

    fun frameCount(d: AnimationDef) = if (d.type == PngType.SPRITESHEET) d.sheet?.frameCount ?: 0 else d.frames.size

    /** Order in which frame indices are shown. Never assumes file names sort correctly. */
    fun playbackOrder(d: AnimationDef): IntArray {
        var idx = (0 until frameCount(d)).toList()
        if (d.type == PngType.SEQUENCE && d.ordering == FrameOrdering.NATURAL)
            idx = idx.sortedWith(Comparator { x, y -> naturalCompare(d.frames[x], d.frames[y]) })
        if (d.direction == Direction.REVERSE) idx = idx.reversed()
        return idx.toIntArray()
    }

    /** left, top, right, bottom of a cell inside a sprite sheet (row-major). */
    fun sheetRect(s: SpriteSheet, i: Int): IntArray {
        val c = i % s.columns
        val r = i / s.columns
        return intArrayOf(c * s.frameWidth, r * s.frameHeight, (c + 1) * s.frameWidth, (r + 1) * s.frameHeight)
    }

    fun frameDelayMs(d: AnimationDef): Long = (1000f / (d.fps * d.speed)).toLong().coerceAtLeast(8L)

    fun naturalCompare(a: String, b: String): Int {
        val ta = TOK.findAll(a).map { it.value }.toList()
        val tb = TOK.findAll(b).map { it.value }.toList()
        for (i in 0 until minOf(ta.size, tb.size)) {
            val x = ta[i]; val y = tb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) {
                val xs = x.trimStart('0'); val ys = y.trimStart('0')
                if (xs.length != ys.length) xs.length - ys.length else xs.compareTo(ys)
            } else x.compareTo(y)
            if (c != 0) return c
        }
        return ta.size - tb.size
    }
}
