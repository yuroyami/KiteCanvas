/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout

/** Returns the stored channels at [x], [y] as `0xAARRGGBB`, with no alpha rule applied. */
internal fun PixelBuffer.storedArgb(x: Int, y: Int): Int {
    if (layout == PixelLayout.ArgbInt) return ints[y * rowStride + x]
    val i = y * rowStride + x * 4
    val bs = bytes
    val c0 = bs[i].toInt() and 0xFF
    val c1 = bs[i + 1].toInt() and 0xFF
    val c2 = bs[i + 2].toInt() and 0xFF
    val a = bs[i + 3].toInt() and 0xFF
    return if (layout == PixelLayout.RgbaBytes) pack(a, c0, c1, c2) else pack(a, c2, c1, c0)
}

internal fun pack(a: Int, r: Int, g: Int, b: Int): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

/** Writes [value] as `0x` and eight hex digits, for example `0x80402010`. */
internal fun hex(value: Int): String = "0x" + value.toUInt().toString(16).uppercase().padStart(8, '0')
