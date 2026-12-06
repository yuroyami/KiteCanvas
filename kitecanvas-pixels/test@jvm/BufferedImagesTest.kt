/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard
import io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver
import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class BufferedImagesTest {

    private val imageTypes = mapOf(
        AlphaKind.Straight to BufferedImage.TYPE_INT_ARGB,
        AlphaKind.Premultiplied to BufferedImage.TYPE_INT_ARGB_PRE,
        AlphaKind.Opaque to BufferedImage.TYPE_INT_RGB,
    )

    private fun BufferedImage.intArray(): IntArray = (raster.dataBuffer as DataBufferInt).data

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val back = TestPattern.create(layout, alphaKind).toBufferedImage().toPixelBuffer()
            assertSamePixels(TestPattern.create(layout, alphaKind), back, tolerance = 0)
        }
    }

    @Test
    fun intPatternSurvivesARoundTripWithNoCopy() {
        for (alphaKind in AlphaKind.entries) for (padded in listOf(false, true)) {
            val source = if (padded) {
                TestPattern.createPadded(PixelLayout.ArgbInt, alphaKind)
            } else {
                TestPattern.create(PixelLayout.ArgbInt, alphaKind)
            }
            val back = source.asBufferedImage().asPixelBuffer()
            assertSame(source.ints, back.ints, "$alphaKind")
            assertSamePixels(TestPattern.create(PixelLayout.ArgbInt, alphaKind), back, tolerance = 0)
        }
    }

    @Test
    fun paddedPatternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val back = TestPattern.createPadded(layout, alphaKind).toBufferedImage().toPixelBuffer()
            assertSamePixels(TestPattern.create(layout, alphaKind), back, tolerance = 0)
        }
    }

    @Test
    fun intBufferWithOffsetIsWrappedWithNoCopy() {
        val buffer = TestPattern.createPadded(PixelLayout.ArgbInt, AlphaKind.Premultiplied)
        val image = buffer.asBufferedImage()
        assertSame(buffer.ints, image.intArray())
        for (y in 0..<buffer.height) for (x in 0..<buffer.width) {
            assertEquals(buffer.converted(PixelLayout.ArgbInt, AlphaKind.Straight).argbAt(x, y), image.getRGB(x, y), "pixel ($x, $y)")
        }
    }

    @Test
    fun intBufferIsWrappedWithNoCopy() {
        for (alphaKind in AlphaKind.entries) {
            val buffer = TestPattern.create(PixelLayout.ArgbInt, alphaKind)
            val image = buffer.asBufferedImage()
            assertSame(buffer.ints, image.intArray(), "$alphaKind")
            assertEquals(imageTypes.getValue(alphaKind), image.type, "$alphaKind")
        }
    }

    @Test
    fun toBufferedImageCopies() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val buffer = TestPattern.create(layout, alphaKind)
            val image = buffer.toBufferedImage()
            assertEquals(imageTypes.getValue(alphaKind), image.type, "$layout $alphaKind")
            if (layout == PixelLayout.ArgbInt) {
                assertNotSame(buffer.ints, image.intArray(), "$alphaKind")
                buffer.ints.fill(0)
            } else {
                buffer.bytes.fill(0)
            }
            assertSamePixels(TestPattern.create(layout, alphaKind), image.asPixelBuffer(), tolerance = 0)
        }
    }

    @Test
    fun asBufferedImageOfAByteBufferThrows() {
        for (layout in PixelLayout.entries - PixelLayout.ArgbInt) {
            assertFailsWith<IllegalArgumentException>("$layout") {
                TestPattern.create(layout, AlphaKind.Straight).asBufferedImage()
            }
        }
    }

    @Test
    fun rowStrideLargerThanTheRowGivesTheRightPixels() {
        val width = 3
        val height = 2
        val stride = 5
        val array = IntArray(stride * height) { 0x80000000.toInt() or (it * 0x010203) }
        val buffer = PixelBuffer.ofInts(array, width, height, AlphaKind.Straight, rowStride = stride)
        val image = buffer.asBufferedImage()
        assertEquals(width, image.width)
        assertEquals(height, image.height)
        for (y in 0..<height) for (x in 0..<width) {
            assertEquals(buffer.argbAt(x, y), image.getRGB(x, y), "pixel ($x, $y)")
        }
    }

    @Test
    fun straightPatternDrawsOverACheckerboardLikeSourceOver() = drawsLikeSourceOver(AlphaKind.Straight)

    @Test
    fun premultipliedPatternDrawsOverACheckerboardLikeSourceOver() = drawsLikeSourceOver(AlphaKind.Premultiplied)

    private fun drawsLikeSourceOver(alphaKind: AlphaKind) {
        val pattern = TestPattern.create(PixelLayout.ArgbInt, alphaKind)
        val expected = sourceOver(pattern, checkerboard(TestPattern.WIDTH, TestPattern.HEIGHT))
        val target = checkerboard(TestPattern.WIDTH, TestPattern.HEIGHT).toBufferedImage()
        val g = target.createGraphics()
        try {
            g.drawImage(pattern.toBufferedImage(), 0, 0, null)
        } finally {
            g.dispose()
        }
        assertSamePixels(expected, target.toPixelBuffer(), tolerance = 1)
    }

    @Test
    fun threeByteBgrImageIsCopiedAsOpaque() {
        val expected = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Opaque)
        val image = BufferedImage(TestPattern.WIDTH, TestPattern.HEIGHT, BufferedImage.TYPE_3BYTE_BGR)
        fill(image, expected)
        val buffer = image.toPixelBuffer()
        assertEquals(AlphaKind.Opaque, buffer.alphaKind)
        assertSamePixels(expected, buffer, tolerance = 0)
    }

    @Test
    fun fourByteAbgrImageIsCopiedAsStraight() {
        val expected = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight)
        val image = BufferedImage(TestPattern.WIDTH, TestPattern.HEIGHT, BufferedImage.TYPE_4BYTE_ABGR)
        fill(image, expected)
        val buffer = image.toPixelBuffer()
        assertEquals(AlphaKind.Straight, buffer.alphaKind)
        assertSamePixels(expected, buffer, tolerance = 0)
    }

    private fun fill(image: BufferedImage, pixels: PixelBuffer) {
        for (y in 0..<pixels.height) for (x in 0..<pixels.width) image.setRGB(x, y, pixels.argbAt(x, y))
    }

    @Test
    fun subImageIsWrappedAndGivesItsOwnPixels() {
        val pattern = TestPattern.create(PixelLayout.ArgbInt, AlphaKind.Straight)
        val parent = pattern.toBufferedImage()
        val buffer = parent.getSubimage(2, 1, 3, 2).asPixelBuffer()
        assertEquals(3, buffer.width)
        assertEquals(2, buffer.height)
        assertEquals(AlphaKind.Straight, buffer.alphaKind)
        assertSame(parent.intArray(), buffer.ints)
        for (y in 0..<2) for (x in 0..<3) {
            assertEquals(pattern.argbAt(x + 2, y + 1), buffer.argbAt(x, y), "pixel ($x, $y)")
        }
    }

    @Test
    fun intImageIsWrappedWithNoCopy() {
        for ((alphaKind, type) in imageTypes) {
            val image = BufferedImage(4, 3, type)
            val buffer = image.asPixelBuffer()
            assertSame(image.intArray(), buffer.ints, "$alphaKind")
            assertEquals(alphaKind, buffer.alphaKind)
            assertEquals(4, buffer.rowStride)
        }
    }

    @Test
    fun toPixelBufferCopiesAndKeepsTheAlphaKind() {
        for ((alphaKind, type) in imageTypes) {
            val expected = TestPattern.create(PixelLayout.ArgbInt, alphaKind)
            val image = expected.asBufferedImage()
            val copy = TestPattern.create(PixelLayout.ArgbInt, alphaKind).asBufferedImage().toPixelBuffer()
            assertEquals(type, image.type, "$alphaKind")
            assertEquals(alphaKind, copy.alphaKind, "$alphaKind")
            assertSamePixels(expected, copy, tolerance = 0)
            val sub = image.getSubimage(2, 1, 3, 2).toPixelBuffer()
            assertNotSame(image.intArray(), sub.ints, "$alphaKind")
            assertEquals(0, sub.offset, "$alphaKind")
            for (y in 0..<2) for (x in 0..<3) assertEquals(expected.argbAt(x + 2, y + 1), sub.argbAt(x, y), "$alphaKind ($x, $y)")
        }
    }

    @Test
    fun asPixelBufferOfAByteImageThrows() {
        for (type in listOf(BufferedImage.TYPE_4BYTE_ABGR, BufferedImage.TYPE_3BYTE_BGR)) {
            assertFailsWith<IllegalArgumentException>("$type") { BufferedImage(4, 3, type).asPixelBuffer() }
        }
    }

    @Test
    fun toPixelBufferOfAnImageWhosePixelCountOverflowsAnIntThrows() {
        // An image of a type that toPixelBuffer cannot share, with a size that no raster could hold.
        for ((w, h) in listOf(50_000 to 50_000, 65_536 to 65_537)) {
            val huge = object : BufferedImage(1, 1, TYPE_BYTE_GRAY) {
                override fun getWidth(): Int = w
                override fun getHeight(): Int = h
            }
            assertFailsWith<IllegalArgumentException>("${w}x$h") { huge.toPixelBuffer() }
        }
    }
}
