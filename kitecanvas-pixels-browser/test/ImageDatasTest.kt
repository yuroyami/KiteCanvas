/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalKiteCanvasApi::class)

package io.github.yuroyami.kitecanvas.pixels.browser

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard
import io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver
import org.w3c.dom.ImageData
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ImageDatasTest {

    private val w = TestPattern.WIDTH
    private val h = TestPattern.HEIGHT

    private fun pairs(): List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    /** The bytes of [image] as JavaScript reads them, 0 to 255, through a path that does not use [bytesOf]. */
    private fun dataOf(image: ImageData): IntArray = IntArray(image.width * image.height * 4) { byteAt(image, it) }

    @Test
    fun imageDataHoldsTheStraightRgbaBytesForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in pairs()) for (padded in listOf(false, true)) {
            val source = if (padded) TestPattern.createPadded(layout, alphaKind) else TestPattern.create(layout, alphaKind)
            val name = "$layout $alphaKind padded $padded"
            val image = source.toImageData()
            assertEquals(w, image.width, name)
            assertEquals(h, image.height, name)
            assertEquals("srgb", colorSpaceOf(image), name)
            val expected = TestPattern.create(layout, alphaKind).converted(PixelLayout.RgbaBytes, AlphaKind.Straight).bytes
            val actual = dataOf(image)
            for (i in actual.indices) assertEquals(expected[i].toInt() and 0xFF, actual[i], "$name byte $i")
        }
    }

    @Test
    fun imageDataIsACopy() {
        val source = TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Straight)
        val image = source.toImageData()
        source.bytes.fill(0)
        assertEquals(TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Straight).bytes[3].toInt() and 0xFF, byteAt(image, 3))
    }

    @Test
    fun imageDataThatJavaScriptFilledComesBackExact() {
        // Every byte value from 0 to 255, so a byte of 0x80 or more that turns into 0 shows.
        val image = filledImageData(16, 4) { (it * 7 + 3) and 0xFF }
        val buffer = image.toPixelBuffer()
        assertEquals(PixelLayout.RgbaBytes, buffer.layout)
        assertEquals(AlphaKind.Straight, buffer.alphaKind)
        assertEquals(16, buffer.width)
        assertEquals(4, buffer.height)
        for (i in 0..<16 * 4 * 4) assertEquals((i * 7 + 3) and 0xFF, buffer.bytes[i].toInt() and 0xFF, "byte $i")
    }

    /**
     * Byte i of an image that holds every value of two neighbouring bytes, 0x0000 to 0xFFFF, in both pairs of a pixel.
     * Pixel v has red and green, and blue and alpha, set to the low and the high byte of v.
     * The wasmJs transfer puts two bytes into one string character, so this covers every lone surrogate.
     */
    private fun everyPairByte(i: Int): Int {
        val v = i / 4
        return if (i % 2 == 0) v and 0xFF else v shr 8
    }

    @Test
    fun everyPairOfBytesSurvivesTheHandOffInBothPositionsOfAPixel() {
        // Straight RGBA, which no conversion changes.
        val bytes = ByteArray(256 * 256 * 4) { everyPairByte(it).toByte() }
        val image = PixelBuffer.ofBytes(bytes, 256, 256, PixelLayout.RgbaBytes, AlphaKind.Straight).toImageData()
        for (i in bytes.indices) assertEquals(everyPairByte(i), byteAt(image, i), "ImageData byte $i")
    }

    @Test
    fun everyPairOfBytesSurvivesTheReadBackInBothPositionsOfAPixel() {
        // JavaScript fills the ImageData, so only the read-back is under test.
        val buffer = filledImageData(256, 256) { everyPairByte(it) }.toPixelBuffer()
        for (i in 0..<256 * 256 * 4) assertEquals(everyPairByte(i), buffer.bytes[i].toInt() and 0xFF, "read-back byte $i")
    }

    @Test
    fun patternSurvivesARoundTrip() {
        for ((layout, alphaKind) in pairs()) {
            val back = TestPattern.createPadded(layout, alphaKind).toImageData().toPixelBuffer()
            val expected = TestPattern.create(layout, alphaKind).converted(PixelLayout.RgbaBytes, AlphaKind.Straight)
            assertSamePixels(expected, back, tolerance = 0)
        }
    }

    @Test
    fun displayP3ImageDataThrows() {
        val image = displayP3ImageData(2, 2)
        assertEquals("display-p3", colorSpaceOf(image))
        assertFailsWith<IllegalArgumentException> { image.toPixelBuffer() }
    }

    @Test
    fun emptyBufferThrows() {
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(0), 0, 3, PixelLayout.RgbaBytes, AlphaKind.Straight).toImageData()
        }
    }

    @Test
    fun patternDrawnOverACheckerboardEqualsSourceOver() {
        var largest = 0
        for ((layout, alphaKind) in pairs()) {
            val pattern = TestPattern.create(layout, alphaKind)
            val expected = sourceOver(pattern, checkerboard(w, h))
            // The checkerboard is opaque, and so is the result, so no pixel with partial alpha goes through a canvas
            // and back.
            val drawn = drawOver(checkerboard(w, h).toImageData(), pattern.toImageData()).toPixelBuffer()
            val actual = drawn.converted(PixelLayout.RgbaBytes, AlphaKind.Opaque)
            largest = maxOf(largest, largestDifference(expected, actual))
            assertSamePixels(expected, actual, tolerance = 1)
        }
        println("Browser draw: largest difference $largest")
    }

    private fun largestDifference(expected: PixelBuffer, actual: PixelBuffer): Int {
        var largest = 0
        for (y in 0..<expected.height) for (x in 0..<expected.width) {
            val e = expected.argbAt(x, y)
            val a = actual.argbAt(x, y)
            for (shift in listOf(16, 8, 0)) largest = maxOf(largest, kotlin.math.abs(((e ushr shift) and 0xFF) - ((a ushr shift) and 0xFF)))
        }
        return largest
    }
}

/** Byte [index] of the data of [image], 0 to 255, read in JavaScript. */
internal expect fun byteAt(image: ImageData, index: Int): Int

/** A new sRGB ImageData whose byte i JavaScript sets to [value] of i. */
internal expect fun filledImageData(width: Int, height: Int, value: (Int) -> Int): ImageData

/** A new ImageData in the colour space "display-p3". */
internal expect fun displayP3ImageData(width: Int, height: Int): ImageData

/**
 * Puts [bottom] on a canvas, draws [top] over it from a second canvas with source-over, and reads the canvas back.
 * The canvases are sRGB.
 */
internal expect fun drawOver(bottom: ImageData, top: ImageData): ImageData
