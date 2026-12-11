package com.example.homepet.icons

/** Conservative checks for an IME window rectangle. Never substitutes an estimated keyboard height. */
object KeyboardBoundsPolicy {
    fun isReliable(screenWidth: Int, screenHeight: Int, left: Int, top: Int, right: Int, bottom: Int): Boolean {
        if (screenWidth <= 0 || screenHeight <= 0 || right <= left || bottom <= top) return false
        val l = left.coerceAtLeast(0)
        val t = top.coerceAtLeast(0)
        val r = right.coerceAtMost(screenWidth)
        val b = bottom.coerceAtMost(screenHeight)
        val width = r - l
        val height = b - t
        return width >= screenWidth * 0.28f && height >= screenHeight * 0.08f && height <= screenHeight * 0.75f
    }
}
