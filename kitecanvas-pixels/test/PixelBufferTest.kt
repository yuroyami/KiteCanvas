/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class PixelBufferTest {

    // One pixel with a = 0x80, r = 0x40, g = 0x20, b = 0x10.
    private val argb = 0x80402010.toInt()
    private val rgba = byteArrayOf(0x40, 0x20, 0x10, 0x80.toByte())
    private val bgra = byteArrayOf(0x10, 0x20, 0x40, 0x80.toByte())
    private val argbBytes = byteArrayOf(0x80.toByte(), 0x40, 0x20, 0x10)
    private val abgrBytes = byteArrayOf(0x80.toByte(), 0x10, 0x20, 0x40)

    // Unpremultiplied by hand: (c * 255 + 64) / 128 gives 0x80, 0x40, 0x20.
    private val unpremultiplied = 0x80804020.toInt()
    private val opaque = 0xFF402010.toInt()

    @Test
    fun negativeSizesThrow() {
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(4), -1, 2, AlphaKind.Straight, 2) }
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(4), 2, -1, AlphaKind.Straight) }
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(16), -1, 2, PixelLayout.RgbaBytes, AlphaKind.Straight, 8)
        }
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(16), 2, -1, PixelLayout.RgbaBytes, AlphaKind.Straight)
        }
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(0), 0, 0, AlphaKind.Straight, -1) }
    }

    @Test
    fun shortArrayThrows() {
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(5), 2, 3, AlphaKind.Straight) }
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(23), 2, 3, PixelLayout.BgraBytes, AlphaKind.Opaque)
        }
        // With a stride of 4, three rows of 2 need 4 * 2 + 2 = 10 ints.
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(9), 2, 3, AlphaKind.Straight, 4) }
        PixelBuffer.ofInts(IntArray(10), 2, 3, AlphaKind.Straight, 4)
    }

    @Test
    fun sizeCheckDoesNotOverflow() {
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofInts(IntArray(8), 1, Int.MAX_VALUE, AlphaKind.Straight, Int.MAX_VALUE)
        }
    }

    @Test
    fun smallRowStrideThrows() {
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(16), 4, 2, AlphaKind.Straight, 3) }
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(64), 4, 2, PixelLayout.RgbaBytes, AlphaKind.Straight, 15)
        }
    }

    @Test
    fun ofBytesRejectsArgbInt() {
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(4), 1, 1, PixelLayout.ArgbInt, AlphaKind.Straight)
        }
    }

    @Test
    fun accessorsReturnTheWrappedArray() {
        val ints = IntArray(4)
        val intBuffer = PixelBuffer.ofInts(ints, 2, 2, AlphaKind.Straight)
        assertSame(ints, intBuffer.ints)
        assertFailsWith<IllegalStateException> { intBuffer.bytes }

        val bytes = ByteArray(16)
        val byteBuffer = PixelBuffer.ofBytes(bytes, 2, 2, PixelLayout.RgbaBytes, AlphaKind.Straight)
        assertSame(bytes, byteBuffer.bytes)
        assertFailsWith<IllegalStateException> { byteBuffer.ints }
    }

    @Test
    fun argbIntForEachAlphaKind() {
        assertEquals(argb, PixelBuffer.ofInts(intArrayOf(argb), 1, 1, AlphaKind.Straight).argbAt(0, 0))
        assertEquals(unpremultiplied, PixelBuffer.ofInts(intArrayOf(argb), 1, 1, AlphaKind.Premultiplied).argbAt(0, 0))
        assertEquals(opaque, PixelBuffer.ofInts(intArrayOf(argb), 1, 1, AlphaKind.Opaque).argbAt(0, 0))
    }

    @Test
    fun rgbaBytesForEachAlphaKind() {
        assertEquals(argb, bytesBuffer(rgba, PixelLayout.RgbaBytes, AlphaKind.Straight).argbAt(0, 0))
        assertEquals(unpremultiplied, bytesBuffer(rgba, PixelLayout.RgbaBytes, AlphaKind.Premultiplied).argbAt(0, 0))
        assertEquals(opaque, bytesBuffer(rgba, PixelLayout.RgbaBytes, AlphaKind.Opaque).argbAt(0, 0))
    }

    @Test
    fun bgraBytesForEachAlphaKind() {
        assertEquals(argb, bytesBuffer(bgra, PixelLayout.BgraBytes, AlphaKind.Straight).argbAt(0, 0))
        assertEquals(unpremultiplied, bytesBuffer(bgra, PixelLayout.BgraBytes, AlphaKind.Premultiplied).argbAt(0, 0))
        assertEquals(opaque, bytesBuffer(bgra, PixelLayout.BgraBytes, AlphaKind.Opaque).argbAt(0, 0))
    }

    @Test
    fun argbBytesForEachAlphaKind() {
        assertEquals(argb, bytesBuffer(argbBytes, PixelLayout.ArgbBytes, AlphaKind.Straight).argbAt(0, 0))
        assertEquals(unpremultiplied, bytesBuffer(argbBytes, PixelLayout.ArgbBytes, AlphaKind.Premultiplied).argbAt(0, 0))
        assertEquals(opaque, bytesBuffer(argbBytes, PixelLayout.ArgbBytes, AlphaKind.Opaque).argbAt(0, 0))
    }

    @Test
    fun abgrBytesForEachAlphaKind() {
        assertEquals(argb, bytesBuffer(abgrBytes, PixelLayout.AbgrBytes, AlphaKind.Straight).argbAt(0, 0))
        assertEquals(unpremultiplied, bytesBuffer(abgrBytes, PixelLayout.AbgrBytes, AlphaKind.Premultiplied).argbAt(0, 0))
        assertEquals(opaque, bytesBuffer(abgrBytes, PixelLayout.AbgrBytes, AlphaKind.Opaque).argbAt(0, 0))
    }

    @Test
    fun unpremultiplyRoundsAndCaps() {
        // Alpha 0 gives 0 in every channel.
        assertEquals(0, PixelBuffer.ofInts(intArrayOf(0x00FFFFFF), 1, 1, AlphaKind.Premultiplied).argbAt(0, 0))
        // (1 * 255 + 64) / 128 = 2, where truncation would give 1.
        assertEquals(0x80020202.toInt(), PixelBuffer.ofInts(intArrayOf(0x80010101.toInt()), 1, 1, AlphaKind.Premultiplied).argbAt(0, 0))
        // A channel larger than alpha caps at 255.
        assertEquals(0x64FFFFFF, PixelBuffer.ofInts(intArrayOf(0x64C8C8C8), 1, 1, AlphaKind.Premultiplied).argbAt(0, 0))
    }

    @Test
    fun opaqueIgnoresStoredAlpha() {
        assertEquals(0xFF112233.toInt(), PixelBuffer.ofInts(intArrayOf(0x00112233), 1, 1, AlphaKind.Opaque).argbAt(0, 0))
    }

    @Test
    fun largeRowStrideReadsTheRightPixels() {
        // Two rows of 2 pixels, a stride of 3 ints. Index 2 is padding.
        val ints = intArrayOf(1, 2, -1, 3, 4)
        val intBuffer = PixelBuffer.ofInts(ints, 2, 2, AlphaKind.Straight, 3)
        assertEquals(listOf(1, 2, 3, 4), listOf(intBuffer.argbAt(0, 0), intBuffer.argbAt(1, 0), intBuffer.argbAt(0, 1), intBuffer.argbAt(1, 1)))

        // Two rows of 1 pixel, a stride of 6 bytes. Bytes 4 and 5 are padding.
        val bytes = byteArrayOf(0x11, 0x22, 0x33, 0x44, 0x7F, 0x7F, 0x55, 0x66, 0x77, 0x88.toByte())
        val byteBuffer = PixelBuffer.ofBytes(bytes, 1, 2, PixelLayout.RgbaBytes, AlphaKind.Straight, 6)
        assertEquals(0x44112233, byteBuffer.argbAt(0, 0))
        assertEquals(0x88556677.toInt(), byteBuffer.argbAt(0, 1))
    }

    @Test
    fun offsetMovesTheFirstPixel() {
        // Two rows of 2 pixels at a stride of 3, after 4 unused ints.
        val ints = intArrayOf(-1, -1, -1, -1, 1, 2, -1, 3, 4)
        val intBuffer = PixelBuffer.ofInts(ints, 2, 2, AlphaKind.Straight, 3, offset = 4)
        assertEquals(4, intBuffer.offset)
        assertEquals(listOf(1, 2, 3, 4), listOf(intBuffer.argbAt(0, 0), intBuffer.argbAt(1, 0), intBuffer.argbAt(0, 1), intBuffer.argbAt(1, 1)))

        // One pixel after 3 unused bytes, so the pixel does not start at a multiple of 4.
        val bytes = byteArrayOf(0x7F, 0x7F, 0x7F, 0x11, 0x22, 0x33, 0x44)
        assertEquals(0x44112233, PixelBuffer.ofBytes(bytes, 1, 1, PixelLayout.RgbaBytes, AlphaKind.Straight, offset = 3).argbAt(0, 0))
    }

    @Test
    fun offsetOutsideTheArrayOrTooLateThrows() {
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(4), 2, 2, AlphaKind.Straight, offset = -1) }
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(4), 2, 2, AlphaKind.Straight, offset = 1) }
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(16), 2, 2, PixelLayout.BgraBytes, AlphaKind.Straight, offset = 1)
        }
        assertFailsWith<IllegalArgumentException> { PixelBuffer.ofInts(IntArray(4), 0, 0, AlphaKind.Straight, offset = 5) }
        PixelBuffer.ofInts(IntArray(5), 2, 2, AlphaKind.Straight, offset = 1)
        PixelBuffer.ofInts(IntArray(4), 0, 0, AlphaKind.Straight, offset = 4)
    }

    @Test
    fun subBufferSharesTheArrayAndReadsItsPart() {
        for (layout in PixelLayout.entries) {
            val whole = PixelBuffer.ofInts(IntArray(20) { 0x7F000000 or it }, 5, 4, AlphaKind.Straight).converted(layout, AlphaKind.Straight)
            val part = whole.subBuffer(1, 2, 3, 2)
            assertEquals(3, part.width, "$layout")
            assertEquals(2, part.height, "$layout")
            assertEquals(whole.rowStride, part.rowStride, "$layout")
            if (layout == PixelLayout.ArgbInt) assertSame(whole.ints, part.ints) else assertSame(whole.bytes, part.bytes)
            for (y in 0..<2) for (x in 0..<3) assertEquals(whole.argbAt(x + 1, y + 2), part.argbAt(x, y), "$layout ($x, $y)")
            // A part of a part adds both offsets.
            assertEquals(whole.argbAt(3, 3), part.subBuffer(2, 1, 1, 1).argbAt(0, 0), "$layout")
        }
    }

    @Test
    fun subBufferOutsideTheBufferThrows() {
        val buffer = PixelBuffer.ofInts(IntArray(12), 4, 3, AlphaKind.Straight)
        assertFailsWith<IllegalArgumentException> { buffer.subBuffer(-1, 0, 1, 1) }
        assertFailsWith<IllegalArgumentException> { buffer.subBuffer(0, -1, 1, 1) }
        assertFailsWith<IllegalArgumentException> { buffer.subBuffer(3, 0, 2, 1) }
        assertFailsWith<IllegalArgumentException> { buffer.subBuffer(0, 2, 1, 2) }
        assertFailsWith<IllegalArgumentException> { buffer.subBuffer(0, 0, -1, 1) }
        buffer.subBuffer(4, 3, 0, 0)
    }

    @Test
    fun argbAtOutsideThrows() {
        val buffer = PixelBuffer.ofInts(IntArray(6), 3, 2, AlphaKind.Straight)
        assertFailsWith<IndexOutOfBoundsException> { buffer.argbAt(3, 0) }
        assertFailsWith<IndexOutOfBoundsException> { buffer.argbAt(0, 2) }
        assertFailsWith<IndexOutOfBoundsException> { buffer.argbAt(-1, 0) }
        assertFailsWith<IndexOutOfBoundsException> { buffer.argbAt(0, -1) }
    }

    @Test
    fun allocateMakesAClearTightBuffer() {
        for (layout in PixelLayout.entries) for (kind in AlphaKind.entries) {
            val buffer = PixelBuffer.allocate(3, 2, layout, kind)
            assertEquals(layout, buffer.layout)
            assertEquals(kind, buffer.alphaKind)
            assertEquals(0, buffer.offset)
            assertEquals(if (layout == PixelLayout.ArgbInt) 6 else 24, if (layout == PixelLayout.ArgbInt) buffer.ints.size else buffer.bytes.size)
            assertEquals(if (kind == AlphaKind.Opaque) 0xFF000000.toInt() else 0, buffer.argbAt(2, 1))
        }
        assertFailsWith<IllegalArgumentException> { PixelBuffer.allocate(-1, 2, PixelLayout.ArgbInt, AlphaKind.Straight) }
        assertFailsWith<IllegalArgumentException> { PixelBuffer.allocate(50_000, 50_000, PixelLayout.ArgbInt, AlphaKind.Straight) }
        assertFailsWith<IllegalArgumentException> { PixelBuffer.allocate(30_000, 30_000, PixelLayout.RgbaBytes, AlphaKind.Straight) }
    }

    @Test
    fun asAlphaKindSharesTheArrayAndKeepsTheShape() {
        val source = PixelBuffer.ofInts(IntArray(20), 3, 2, AlphaKind.Straight, rowStride = 5, offset = 4).subBuffer(1, 1, 2, 1)
        val same = source.asAlphaKind(AlphaKind.Premultiplied)
        assertEquals(AlphaKind.Premultiplied, same.alphaKind)
        assertEquals(listOf(source.width, source.height, source.rowStride, source.offset), listOf(same.width, same.height, same.rowStride, same.offset))
        same.ints[same.offset] = 0xFF112233.toInt()
        assertEquals(0xFF112233.toInt(), source.argbAt(0, 0))
    }

    @Test
    fun emptyBufferIsValid() {
        PixelBuffer.ofInts(IntArray(0), 0, 5, AlphaKind.Straight)
        PixelBuffer.ofInts(IntArray(0), 5, 0, AlphaKind.Straight)
        PixelBuffer.ofBytes(ByteArray(0), 0, 5, PixelLayout.RgbaBytes, AlphaKind.Straight)
        PixelBuffer.ofBytes(ByteArray(0), 5, 0, PixelLayout.BgraBytes, AlphaKind.Opaque)
    }

    @Test
    fun toStringNamesSizeLayoutAndAlpha() {
        val buffer = PixelBuffer.ofBytes(ByteArray(140), 7, 5, PixelLayout.RgbaBytes, AlphaKind.Premultiplied)
        assertEquals("PixelBuffer(7x5, RgbaBytes, Premultiplied)", buffer.toString())
    }

    private fun bytesBuffer(bytes: ByteArray, layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer =
        PixelBuffer.ofBytes(bytes, 1, 1, layout, alphaKind)
}
