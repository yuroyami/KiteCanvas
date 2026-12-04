/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:kotlin.jvm.JvmName("SourceOver")

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer

/**
 * [top] drawn over [bottom] with the source-over rule, in plain Kotlin.
 *
 * It is a slow reference for draw tests. It works in premultiplied values:
 * `out = top + bottom * (255 - topAlpha) / 255`, rounded to the nearest value,
 * for each colour channel and for alpha.
 * The two buffers can have any layout and alpha kind.
 * The result is a new [PixelLayout.ArgbInt][io.github.yuroyami.kitecanvas.pixels.PixelLayout.ArgbInt] buffer.
 * It is [AlphaKind.Opaque] when [bottom] is opaque, else [AlphaKind.Premultiplied].
 * Throws [IllegalArgumentException] when the sizes differ.
 */
public fun sourceOver(top: PixelBuffer, bottom: PixelBuffer): PixelBuffer {
    require(top.width == bottom.width && top.height == bottom.height) {
        "top is ${top.width}x${top.height}, but bottom is ${bottom.width}x${bottom.height}"
    }
    val width = top.width
    val height = top.height
    val out = IntArray(width * height)
    for (y in 0..<height) for (x in 0..<width) {
        val t = top.premultipliedChannels(x, y)
        val b = bottom.premultipliedChannels(x, y)
        val keep = 255 - t[0]
        // The clamp keeps a broken premultiplied input (a colour above its alpha) inside one byte.
        val c = IntArray(4) { k -> minOf(t[k] + roundedDiv255(b[k] * keep), 255) }
        out[y * width + x] = pack(c[0], c[1], c[2], c[3])
    }
    val kind = if (bottom.alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
    return PixelBuffer.ofInts(out, width, height, kind)
}

/** Returns alpha, red, green and blue of the pixel at [x], [y] as premultiplied values. */
private fun PixelBuffer.premultipliedChannels(x: Int, y: Int): IntArray {
    val p = storedArgb(x, y)
    val a = if (alphaKind == AlphaKind.Opaque) 255 else p ushr 24
    val rgb = intArrayOf((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
    val colour = if (alphaKind == AlphaKind.Straight) IntArray(3) { roundedDiv255(rgb[it] * a) } else rgb
    return intArrayOf(a, colour[0], colour[1], colour[2])
}

/** Returns `n / 255` rounded to the nearest value, half up. */
private fun roundedDiv255(n: Int): Int = (2 * n + 255) / 510
