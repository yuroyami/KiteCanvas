/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.fail

class ConvertTest {

    // Stored channels as (a, r, g, b). Red, green and blue differ in each pixel,
    // and some colour channels are larger than alpha.
    private val pattern = listOf(
        intArrayOf(0, 200, 100, 50),
        intArrayOf(1, 1, 0, 255),
        intArrayOf(127, 10, 127, 90),
        intArrayOf(128, 64, 129, 255),
        intArrayOf(254, 253, 3, 128),
        intArrayOf(255, 17, 34, 51),
    )
    private val width = 3
    private val height = 2

    @Test
    fun allPairsMatchTheReference() {
        for (srcLayout in PixelLayout.entries) for (srcAlpha in AlphaKind.entries) {
            for (dstLayout in PixelLayout.entries) for (dstAlpha in AlphaKind.entries) {
                val source = encode(pattern, srcLayout, srcAlpha)
                val expected = encode(pattern.map { reference(it, srcAlpha, dstAlpha) }, dstLayout, dstAlpha)
                val actual = encode(pattern.map { intArrayOf(0, 0, 0, 0) }, dstLayout, dstAlpha)
                source.convertInto(actual)
                val name = "$srcLayout $srcAlpha to $dstLayout $dstAlpha"
                assertEquals(dstLayout, actual.layout, name)
                assertEquals(dstAlpha, actual.alphaKind, name)
                if (dstLayout == PixelLayout.ArgbInt) {
                    assertContentEquals(expected.ints, actual.ints, name)
                } else {
                    assertContentEquals(expected.bytes, actual.bytes, name)
                }
            }
        }
    }

    @Test
    fun mulDiv255RoundsHalfUp() {
        for (c in 0..255) for (a in 0..255) {
            assertEquals((2 * c * a + 255) / 510, mulDiv255(c, a), "c = $c, a = $a")
        }
    }

    /** Every colour value under every alpha, through each pair of formats that changes the values. */
    @Test
    fun everyColourAndAlphaMatchesTheReferenceInEveryFormat() {
        val ints = IntArray(256 * 256) { i -> val c = i and 255; ((i ushr 8) shl 24) or (c shl 16) or ((255 - c) shl 8) or (c xor 0x55) }
        for (from in AlphaKind.entries) for (to in AlphaKind.entries) for (layout in PixelLayout.entries) {
            val out = PixelBuffer.ofInts(ints, 256, 256, from).converted(layout, from).converted(layout, to).converted(PixelLayout.ArgbInt, to).ints
            for (i in ints.indices) {
                val p = ints[i]
                val a = if (from == AlphaKind.Opaque) 255 else p ushr 24
                fun channel(shift: Int): Int {
                    val c = p ushr shift and 255
                    return when {
                        from == AlphaKind.Straight && to == AlphaKind.Premultiplied -> slowMul(c, a)
                        from == AlphaKind.Premultiplied && to != AlphaKind.Premultiplied -> slowUnpremultiply(c, a)
                        else -> c
                    }
                }
                val want = ((if (to == AlphaKind.Opaque) 255 else a) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
                if (want != out[i]) fail("$from to $to in $layout: ${p.toUInt().toString(16)} gives ${out[i].toUInt().toString(16)}, not ${want.toUInt().toString(16)}")
            }
        }
    }

    @Test
    fun anEmptyBufferWithARowStrideConvertsToAnEmptyBuffer() {
        for (kind in AlphaKind.entries) for (layout in PixelLayout.entries) {
            val source = PixelBuffer.ofInts(IntArray(0), 0, 5, AlphaKind.Straight, rowStride = 10)
            assertEquals(0, source.converted(layout, kind).width)
            assertEquals(5, source.converted(layout, kind).height)
            assertEquals(0, PixelBuffer.ofBytes(ByteArray(0), 0, 5, PixelLayout.RgbaBytes, kind, rowStride = 10).converted(layout, kind).width)
        }
    }

    @Test
    fun convertedAlwaysCopies() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val source = encode(pattern, layout, alphaKind)
            val same = source.converted(layout, alphaKind)
            val name = "$layout $alphaKind"
            assertNotSame(source, same, name)
            // The result never shares the array, also when the layout and the alpha kind already match.
            if (layout == PixelLayout.ArgbInt) assertNotSame(source.ints, same.ints, name) else assertNotSame(source.bytes, same.bytes, name)
            // An opaque copy gets alpha 255, so compare the pixels as the buffer reads them.
            for (y in 0..<height) for (x in 0..<width) assertEquals(source.argbAt(x, y), same.argbAt(x, y), "$name ($x, $y)")
        }

        val source = encode(pattern, PixelLayout.RgbaBytes, AlphaKind.Straight)
        val swapped = source.converted(PixelLayout.BgraBytes, AlphaKind.Straight)
        assertNotSame(source.bytes, swapped.bytes)
        val premultiplied = source.converted(PixelLayout.RgbaBytes, AlphaKind.Premultiplied)
        assertNotSame(source.bytes, premultiplied.bytes)
        assertEquals(width * 4, premultiplied.rowStride)
        assertEquals(width, source.converted(PixelLayout.ArgbInt, AlphaKind.Straight).rowStride)
    }

    @Test
    fun convertedDropsPaddingAndOffset() {
        val padded = PixelBuffer.ofInts(IntArray(20) { it }, width = 3, height = 2, AlphaKind.Straight, rowStride = 7, offset = 4)
        val copy = padded.converted(PixelLayout.ArgbInt, AlphaKind.Straight)
        assertEquals(0, copy.offset)
        assertEquals(3, copy.rowStride)
        assertContentEquals(intArrayOf(4, 5, 6, 11, 12, 13), copy.ints)
    }

    @Test
    fun differentRowStridesConvertAndKeepPadding() {
        val sentinelByte: Byte = 0x5A
        val sentinelInt = 0x5A5A5A5A
        // Source: RGBA bytes with 5 bytes of padding per row.
        val srcStride = width * 4 + 5
        val srcBytes = ByteArray(srcStride * height) { 0x77 }
        for (y in 0..<height) for (x in 0..<width) {
            val (a, r, g, b) = pattern[y * width + x].toList()
            val i = y * srcStride + x * 4
            srcBytes[i] = r.toByte(); srcBytes[i + 1] = g.toByte(); srcBytes[i + 2] = b.toByte(); srcBytes[i + 3] = a.toByte()
        }
        val source = PixelBuffer.ofBytes(srcBytes, width, height, PixelLayout.RgbaBytes, AlphaKind.Straight, srcStride)

        // Int target with 3 ints of padding per row.
        val intStride = width + 3
        val ints = IntArray(intStride * height) { sentinelInt }
        source.convertInto(PixelBuffer.ofInts(ints, width, height, AlphaKind.Straight, intStride))
        for (y in 0..<height) for (x in 0..<intStride) {
            val value = ints[y * intStride + x]
            if (x < width) assertEquals(source.argbAt(x, y), value, "($x, $y)") else assertEquals(sentinelInt, value, "padding ($x, $y)")
        }

        // Byte target with 7 bytes of padding per row.
        val byteStride = width * 4 + 7
        val bytes = ByteArray(byteStride * height) { sentinelByte }
        val target = PixelBuffer.ofBytes(bytes, width, height, PixelLayout.BgraBytes, AlphaKind.Straight, byteStride)
        source.convertInto(target)
        for (y in 0..<height) {
            for (x in 0..<width) assertEquals(source.argbAt(x, y), target.argbAt(x, y), "($x, $y)")
            for (i in width * 4..<byteStride) assertEquals(sentinelByte, bytes[y * byteStride + i], "padding $i of row $y")
        }
    }

    @Test
    fun offsetsOnBothSidesConvertAndLeaveTheRestAlone() {
        for (srcLayout in PixelLayout.entries) for (dstLayout in PixelLayout.entries) {
            val tight = encode(pattern, srcLayout, AlphaKind.Straight)
            // The source is the bottom right part of a larger buffer, and the target sits after unused elements.
            val big = PixelBuffer.ofInts(IntArray((width + 2) * (height + 1)) { 0x11223344 }, width + 2, height + 1, AlphaKind.Straight)
                .converted(srcLayout, AlphaKind.Straight)
            tight.convertInto(big.subBuffer(2, 1, width, height))
            val source = big.subBuffer(2, 1, width, height)
            val target = if (dstLayout == PixelLayout.ArgbInt) {
                PixelBuffer.ofInts(IntArray(5 + width * height) { 0x5A5A5A5A }, width, height, AlphaKind.Premultiplied, offset = 5)
            } else {
                PixelBuffer.ofBytes(ByteArray(3 + width * height * 4) { 0x5A }, width, height, dstLayout, AlphaKind.Premultiplied, offset = 3)
            }
            source.convertInto(target)
            val name = "$srcLayout to $dstLayout"
            val expected = tight.converted(dstLayout, AlphaKind.Premultiplied)
            for (y in 0..<height) for (x in 0..<width) assertEquals(expected.argbAt(x, y), target.argbAt(x, y), "$name ($x, $y)")
            if (dstLayout == PixelLayout.ArgbInt) {
                for (i in 0..<5) assertEquals(0x5A5A5A5A, target.ints[i], "$name element $i")
            } else {
                for (i in 0..<3) assertEquals(0x5A, target.bytes[i].toInt(), "$name byte $i")
            }
        }
    }

    @Test
    fun sameFormatWithPaddedRowsCopiesEveryPixelAndKeepsThePadding() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val tight = encode(pattern, layout, alphaKind)
            val name = "$layout $alphaKind"
            // The source has 2 elements of padding per row and the target 3, both after an offset.
            val source = if (layout == PixelLayout.ArgbInt) {
                PixelBuffer.ofInts(IntArray(1 + (width + 2) * height) { 0x11111111 }, width, height, alphaKind, width + 2, offset = 1)
            } else {
                PixelBuffer.ofBytes(ByteArray(4 + (width + 2) * 4 * height) { 0x11 }, width, height, layout, alphaKind, (width + 2) * 4, offset = 4)
            }
            tight.convertInto(source)
            val target = if (layout == PixelLayout.ArgbInt) {
                PixelBuffer.ofInts(IntArray(2 + (width + 3) * height) { 0x5A5A5A5A }, width, height, alphaKind, width + 3, offset = 2)
            } else {
                PixelBuffer.ofBytes(ByteArray(8 + (width + 3) * 4 * height) { 0x5A }, width, height, layout, alphaKind, (width + 3) * 4, offset = 8)
            }
            source.convertInto(target)
            for (y in 0..<height) for (x in 0..<width) assertEquals(tight.argbAt(x, y), target.argbAt(x, y), "$name ($x, $y)")
            if (layout == PixelLayout.ArgbInt) {
                for (y in 0..<height) for (x in width..<width + 3) assertEquals(0x5A5A5A5A, target.ints[2 + y * (width + 3) + x], "$name padding")
                assertEquals(0x5A5A5A5A, target.ints[0], name)
            } else {
                for (y in 0..<height) for (i in width * 4..<(width + 3) * 4) assertEquals(0x5A, target.bytes[8 + y * (width + 3) * 4 + i].toInt(), "$name padding")
                assertEquals(0x5A, target.bytes[0].toInt(), name)
            }
        }
    }

    @Test
    fun inPlaceSameFormatLeavesThePixels() {
        for (layout in PixelLayout.entries) {
            val source = encode(pattern, layout, AlphaKind.Straight)
            val before = encode(pattern, layout, AlphaKind.Straight)
            val inPlace = if (layout == PixelLayout.ArgbInt) {
                PixelBuffer.ofInts(source.ints, width, height, AlphaKind.Straight)
            } else {
                PixelBuffer.ofBytes(source.bytes, width, height, layout, AlphaKind.Straight)
            }
            source.convertInto(inPlace)
            for (y in 0..<height) for (x in 0..<width) assertEquals(before.argbAt(x, y), inPlace.argbAt(x, y), "$layout ($x, $y)")
        }
    }

    @Test
    fun inPlaceWithDifferentOffsetThrows() {
        val bytes = ByteArray(64)
        val source = PixelBuffer.ofBytes(bytes, 2, 2, PixelLayout.RgbaBytes, AlphaKind.Straight, 8)
        val target = PixelBuffer.ofBytes(bytes, 2, 2, PixelLayout.BgraBytes, AlphaKind.Straight, 8, offset = 4)
        assertFailsWith<IllegalArgumentException> { source.convertInto(target) }
    }

    @Test
    fun inPlaceEqualsTheCopyingPath() {
        for (alphaKind in listOf(AlphaKind.Straight, AlphaKind.Premultiplied)) {
            val source = encode(pattern, PixelLayout.RgbaBytes, AlphaKind.Straight)
            val copied = source.converted(PixelLayout.BgraBytes, alphaKind)
            val inPlace = PixelBuffer.ofBytes(source.bytes, width, height, PixelLayout.BgraBytes, alphaKind)
            source.convertInto(inPlace)
            assertContentEquals(copied.bytes, inPlace.bytes, "to $alphaKind")
        }
    }

    @Test
    fun inPlaceWithDifferentRowStrideThrows() {
        val bytes = ByteArray(64)
        val source = PixelBuffer.ofBytes(bytes, 2, 2, PixelLayout.RgbaBytes, AlphaKind.Straight, 8)
        val target = PixelBuffer.ofBytes(bytes, 2, 2, PixelLayout.BgraBytes, AlphaKind.Straight, 12)
        assertFailsWith<IllegalArgumentException> { source.convertInto(target) }

        val ints = IntArray(16)
        val intSource = PixelBuffer.ofInts(ints, 2, 2, AlphaKind.Straight, 2)
        val intTarget = PixelBuffer.ofInts(ints, 2, 2, AlphaKind.Premultiplied, 3)
        assertFailsWith<IllegalArgumentException> { intSource.convertInto(intTarget) }
    }

    @Test
    fun sizeMismatchThrows() {
        val source = PixelBuffer.ofInts(IntArray(6), 3, 2, AlphaKind.Straight)
        assertFailsWith<IllegalArgumentException> { source.convertInto(PixelBuffer.ofInts(IntArray(6), 2, 3, AlphaKind.Straight)) }
        assertFailsWith<IllegalArgumentException> {
            source.convertInto(PixelBuffer.ofBytes(ByteArray(32), 3, 1, PixelLayout.RgbaBytes, AlphaKind.Straight))
        }
    }

    @Test
    fun rowRangeEqualsTheSameRowsOfAFullConversion() {
        // Four rows of three pixels, so a range can start and end inside the buffer.
        val tall = PixelBuffer.ofInts(IntArray(12) { (it * 21 shl 24) or (it * 0x0A0B0C) }, 3, 4, AlphaKind.Straight)
        for (srcLayout in PixelLayout.entries) for (dstLayout in PixelLayout.entries) {
            for (dstAlpha in AlphaKind.entries) {
                val source = tall.converted(srcLayout, AlphaKind.Straight)
                val full = source.converted(dstLayout, dstAlpha)
                // A target of three rows, so the row after the range stays as it was.
                val target = PixelBuffer.ofInts(IntArray(9), 3, 3, AlphaKind.Straight).converted(dstLayout, dstAlpha)
                val untouched = target.argbAt(0, 2)
                source.convertRowsInto(target, firstRow = 1, rows = 2)
                val name = "$srcLayout to $dstLayout $dstAlpha"
                for (y in 0..<2) for (x in 0..<3) {
                    assertEquals(full.argbAt(x, y + 1), target.argbAt(x, y), "$name ($x, $y)")
                }
                assertEquals(untouched, target.argbAt(0, 2), "$name, row after the range")
            }
        }
    }

    @Test
    fun rowRangeReadsAndWritesWithEachRowStride() {
        val srcStride = 5
        val source = PixelBuffer.ofInts(IntArray(srcStride * 3) { 0x7F000000 or it }, 3, 3, AlphaKind.Straight, srcStride)
        val byteStride = 3 * 4 + 2
        val bytes = ByteArray(byteStride * 2) { 0x5A }
        val target = PixelBuffer.ofBytes(bytes, 3, 2, PixelLayout.RgbaBytes, AlphaKind.Straight, byteStride)
        source.convertRowsInto(target, firstRow = 1, rows = 2)
        for (y in 0..<2) {
            for (x in 0..<3) assertEquals(source.argbAt(x, y + 1), target.argbAt(x, y), "($x, $y)")
            for (i in 12..<byteStride) assertEquals(0x5A, bytes[y * byteStride + i].toInt(), "padding $i of row $y")
        }
    }

    @Test
    fun rowRangeOutsideTheBufferThrows() {
        val source = PixelBuffer.ofInts(IntArray(12), 3, 4, AlphaKind.Straight)
        val target = PixelBuffer.ofInts(IntArray(6), 3, 2, AlphaKind.Straight)
        assertFailsWith<IllegalArgumentException> { source.convertRowsInto(target, firstRow = 3, rows = 2) }
        assertFailsWith<IllegalArgumentException> { source.convertRowsInto(target, firstRow = -1, rows = 1) }
        assertFailsWith<IllegalArgumentException> { source.convertRowsInto(target, firstRow = 0, rows = 3) }
        assertFailsWith<IllegalArgumentException> {
            source.convertRowsInto(PixelBuffer.ofInts(IntArray(8), 4, 2, AlphaKind.Straight), firstRow = 0, rows = 2)
        }
        assertFailsWith<IllegalArgumentException> {
            source.convertRowsInto(PixelBuffer.ofInts(source.ints, 3, 2, AlphaKind.Premultiplied), firstRow = 1, rows = 1)
        }
        // An empty range is allowed and writes nothing.
        source.convertRowsInto(target, firstRow = 4, rows = 0)
    }

    /** The stored (a, r, g, b) in the target, from the alpha rules, written apart from the code under test. */
    private fun reference(stored: IntArray, from: AlphaKind, to: AlphaKind): IntArray {
        val (a, r, g, b) = stored.toList()
        // An opaque target always stores alpha 255, also from an opaque source.
        if (from == to) return if (to == AlphaKind.Opaque) intArrayOf(255, r, g, b) else stored
        // Straight colour and alpha as the source means them.
        val straightA = if (from == AlphaKind.Opaque) 255 else a
        val colour = if (from == AlphaKind.Premultiplied) listOf(r, g, b).map { slowUnpremultiply(it, a) } else listOf(r, g, b)
        return when (to) {
            AlphaKind.Opaque -> intArrayOf(255, colour[0], colour[1], colour[2])
            AlphaKind.Straight -> intArrayOf(straightA, colour[0], colour[1], colour[2])
            AlphaKind.Premultiplied -> intArrayOf(straightA, slowMul(colour[0], straightA), slowMul(colour[1], straightA), slowMul(colour[2], straightA))
        }
    }

    @Test
    fun aPixelCountLargerThanAnIntThrows() {
        assertEquals(46_340 * 46_340, intArrayPixelCount(46_340, 46_340))
        assertEquals(Int.MAX_VALUE, intArrayPixelCount(Int.MAX_VALUE, 1))
        // 50,000 by 50,000 overflows to a negative Int. 65,536 by 65,537 overflows to 65,536.
        assertFailsWith<IllegalArgumentException> { intArrayPixelCount(50_000, 50_000) }
        assertFailsWith<IllegalArgumentException> { intArrayPixelCount(65_536, 65_537) }
    }

    private fun slowMul(c: Int, a: Int): Int = floor(c * a / 255.0 + 0.5).toInt()

    private fun slowUnpremultiply(c: Int, a: Int): Int = if (a == 0) 0 else minOf(floor(c * 255.0 / a + 0.5).toInt(), 255)

    /** Writes stored (a, r, g, b) pixels into a new buffer with no padding. */
    private fun encode(pixels: List<IntArray>, layout: PixelLayout, alphaKind: AlphaKind): PixelBuffer {
        if (layout == PixelLayout.ArgbInt) {
            val ints = IntArray(pixels.size) { val (a, r, g, b) = pixels[it].toList(); (a shl 24) or (r shl 16) or (g shl 8) or b }
            return PixelBuffer.ofInts(ints, width, height, alphaKind)
        }
        val bytes = ByteArray(pixels.size * 4)
        for ((n, p) in pixels.withIndex()) {
            val (a, r, g, b) = p.toList()
            val order = when (layout) {
                PixelLayout.ArgbInt -> error("handled above")
                PixelLayout.RgbaBytes -> listOf(r, g, b, a)
                PixelLayout.BgraBytes -> listOf(b, g, r, a)
                PixelLayout.ArgbBytes -> listOf(a, r, g, b)
                PixelLayout.AbgrBytes -> listOf(a, b, g, r)
            }
            for (k in 0..3) bytes[n * 4 + k] = order[k].toByte()
        }
        return PixelBuffer.ofBytes(bytes, width, height, layout, alphaKind)
    }
}
