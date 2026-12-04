/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.testkit

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import kotlin.test.Test
import kotlin.test.assertEquals

class StoredArgbTest {

    // One pixel with a = 0x80, r = 0x40, g = 0x20, b = 0x10, written by hand in each byte order.
    private val argb = 0x80402010.toInt()

    @Test
    fun eachLayoutGivesTheStoredChannels() {
        for (layout in PixelLayout.entries) {
            // One branch per layout and no else, so a new layout fails the build of this test too.
            val buffer = when (layout) {
                PixelLayout.ArgbInt -> PixelBuffer.ofInts(intArrayOf(argb), 1, 1, AlphaKind.Premultiplied)
                PixelLayout.RgbaBytes -> bytes(layout, 0x40, 0x20, 0x10, 0x80)
                PixelLayout.BgraBytes -> bytes(layout, 0x10, 0x20, 0x40, 0x80)
                PixelLayout.ArgbBytes -> bytes(layout, 0x80, 0x40, 0x20, 0x10)
                PixelLayout.AbgrBytes -> bytes(layout, 0x80, 0x10, 0x20, 0x40)
            }
            // Premultiplied, so a read that applied an alpha rule would change the value.
            assertEquals(argb, buffer.storedArgb(0, 0), "$layout")
        }
    }

    @Test
    fun offsetAndRowStrideAreRead() {
        for (layout in PixelLayout.entries) {
            val buffer = TestPattern.createPadded(layout, AlphaKind.Premultiplied)
            val tight = TestPattern.create(layout, AlphaKind.Premultiplied)
            for (y in 0..<buffer.height) for (x in 0..<buffer.width) {
                assertEquals(tight.storedArgb(x, y), buffer.storedArgb(x, y), "$layout ($x, $y)")
            }
        }
    }

    private fun bytes(layout: PixelLayout, vararg b: Int): PixelBuffer =
        PixelBuffer.ofBytes(ByteArray(4) { b[it].toByte() }, 1, 1, layout, AlphaKind.Premultiplied)
}
