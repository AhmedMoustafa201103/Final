package com.example.homepet.character

import org.junit.Assert.*
import org.junit.Test

class FrameMathTest {
    private fun seq(frames: List<String>, ord: FrameOrdering = FrameOrdering.LISTED, dir: Direction = Direction.FORWARD) =
        AnimationDef("a", "A", AnimFormat.PNG, PngType.SEQUENCE, frames = frames, ordering = ord, direction = dir)

    @Test fun listedOrderIsKept() {
        assertArrayEquals(intArrayOf(0, 1, 2), FrameMath.playbackOrder(seq(listOf("f10.png", "f2.png", "f1.png"))))
    }
    @Test fun naturalOrderSortsNumbersCorrectly() {
        val d = seq(listOf("f10.png", "f2.png", "f1.png"), FrameOrdering.NATURAL)
        assertArrayEquals(intArrayOf(2, 1, 0), FrameMath.playbackOrder(d))
    }
    @Test fun reverseDirection() {
        assertArrayEquals(intArrayOf(2, 1, 0), FrameMath.playbackOrder(seq(listOf("a", "b", "c"), dir = Direction.REVERSE)))
    }
    @Test fun naturalCompare() {
        assertTrue(FrameMath.naturalCompare("frame_2", "frame_10") < 0)
        assertTrue(FrameMath.naturalCompare("frame_002", "frame_2") == 0)
    }
    @Test fun spriteSheetRects() {
        val s = SpriteSheet("s.png", 8, 8, 2, 4, 8)
        assertArrayEquals(intArrayOf(0, 0, 8, 8), FrameMath.sheetRect(s, 0))
        assertArrayEquals(intArrayOf(24, 0, 32, 8), FrameMath.sheetRect(s, 3))
        assertArrayEquals(intArrayOf(8, 8, 16, 16), FrameMath.sheetRect(s, 5))
    }
    @Test fun spriteSheetFrameCountUsed() {
        val d = AnimationDef("s", "S", AnimFormat.PNG, PngType.SPRITESHEET, sheet = SpriteSheet("s.png", 8, 8, 2, 4, 6))
        assertEquals(6, FrameMath.playbackOrder(d).size)
    }
    @Test fun frameDelay() {
        assertEquals(100L, FrameMath.frameDelayMs(seq(listOf("a")).copy(fps = 10f, speed = 1f)))
        assertEquals(50L, FrameMath.frameDelayMs(seq(listOf("a")).copy(fps = 10f, speed = 2f)))
    }
}
