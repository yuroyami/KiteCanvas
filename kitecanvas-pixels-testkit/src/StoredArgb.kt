/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout

/** Returns the stored channels at [x], [y] as `0xAARRGGBB`, with no alpha rule applied. */
internal fun PixelBuffer.storedArgb(x: Int, y: Int): Int {
    val i = offset + y * rowStride + x * 4
    // One branch per layout and no else, so a new layout fails the build here.
    return when (layout) {
        PixelLayout.ArgbInt -> ints[offset + y * rowStride + x]
        PixelLayout.RgbaBytes -> bytesArgb(i, aAt = 3, rAt = 0, gAt = 1, bAt = 2)
        PixelLayout.BgraBytes -> bytesArgb(i, aAt = 3, rAt = 2, gAt = 1, bAt = 0)
        PixelLayout.ArgbBytes -> bytesArgb(i, aAt = 0, rAt = 1, gAt = 2, bAt = 3)
        PixelLayout.AbgrBytes -> bytesArgb(i, aAt = 0, rAt = 3, gAt = 2, bAt = 1)
    }
}

private fun PixelBuffer.bytesArgb(i: Int, aAt: Int, rAt: Int, gAt: Int, bAt: Int): Int {
    val bs = bytes
    return pack(bs[i + aAt].toInt() and 0xFF, bs[i + rAt].toInt() and 0xFF, bs[i + gAt].toInt() and 0xFF, bs[i + bAt].toInt() and 0xFF)
}

internal fun pack(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

/** Writes [value] as `0x` and eight hex digits, for example `0x80402010`. */
internal fun hex(value: Int): String = "0x" + value.toUInt().toString(16).uppercase().padStart(8, '0')
