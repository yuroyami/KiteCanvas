/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern

/** The test pattern, opaque, with each pixel as a [BLOCK] by [BLOCK] block, so a bilinear scale keeps the block centres. */
internal object FramePattern {
    const val BLOCK: Int = 8
    const val WIDTH: Int = TestPattern.WIDTH * BLOCK
    const val HEIGHT: Int = TestPattern.HEIGHT * BLOCK

    val source: PixelBuffer = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Opaque)

    fun create(): PixelBuffer {
        val ints = IntArray(WIDTH * HEIGHT) { i -> source.argbAt((i % WIDTH) / BLOCK, (i / WIDTH) / BLOCK) }
        return PixelBuffer.ofInts(ints, WIDTH, HEIGHT, AlphaKind.Opaque)
    }

    /**
     * Checks the centre of each block of a [width] by [height] readback that shows the pattern at its whole size.
     * [argbAt] reads one pixel of the readback. Returns the mismatches, or an empty list.
     */
    fun mismatches(width: Int, height: Int, tolerance: Int, argbAt: (x: Int, y: Int) -> Int): List<String> {
        val out = mutableListOf<String>()
        for (py in 0..<TestPattern.HEIGHT) for (px in 0..<TestPattern.WIDTH) {
            val x = ((px + 0.5) * width / TestPattern.WIDTH).toInt()
            val y = ((py + 0.5) * height / TestPattern.HEIGHT).toInt()
            val want = source.argbAt(px, py)
            val got = argbAt(x, y)
            val off = (0..2).maxOf { c -> kotlin.math.abs(((want shr (c * 8)) and 0xFF) - ((got shr (c * 8)) and 0xFF)) }
            if (off > tolerance) out += "block $px,$py at $x,$y: want ${want.toUInt().toString(16)} got ${got.toUInt().toString(16)}"
        }
        return out
    }
}
