/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.colorspace.ColorSpace
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The Compose hand-off on the JVM, where Compose draws with Skia. */
class ImageBitmapsTest {

    /** An image with no platform bitmap behind it, as a third-party ImageBitmap could be. */
    private val foreignImage = object : ImageBitmap {
        override val width: Int = 2
        override val height: Int = 2
        override val colorSpace: ColorSpace = ColorSpaces.Srgb
        override val hasAlpha: Boolean = true
        override val config: ImageBitmapConfig = ImageBitmapConfig.Argb8888
        override fun readPixels(buffer: IntArray, startX: Int, startY: Int, width: Int, height: Int, bufferOffset: Int, stride: Int) {}
        override fun prepareToDraw() {}
    }

    @Test
    fun imageWithNoPlatformBitmapThrows() {
        assertFailsWith<IllegalArgumentException> { foreignImage.toPixelBuffer() }
    }

    private fun pairs(): List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    private fun imageKind(alphaKind: AlphaKind) = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        var largest = 0
        for ((layout, alphaKind) in pairs()) for (padded in listOf(false, true)) {
            val source = if (padded) TestPattern.createPadded(layout, alphaKind) else TestPattern.create(layout, alphaKind)
            val back = source.toImageBitmap().toPixelBuffer()
            val expected = TestPattern.create(layout, alphaKind).converted(layout, imageKind(alphaKind))
            largest = maxOf(largest, largestDifference(expected, back))
            assertSamePixels(expected, back, tolerance = 0)
        }
        println("JVM round trip: largest difference $largest")
    }

    @Test
    fun sizeAndAlphaFollowTheBuffer() {
        for ((layout, alphaKind) in pairs()) {
            val image = TestPattern.create(layout, alphaKind).toImageBitmap()
            assertEquals(TestPattern.WIDTH, image.width, "$layout $alphaKind")
            assertEquals(TestPattern.HEIGHT, image.height, "$layout $alphaKind")
            assertEquals(alphaKind != AlphaKind.Opaque, image.hasAlpha, "$layout $alphaKind")
        }
    }

    @Test
    fun composeReadsTheRightChannelsAndAlpha() {
        var largest = 0
        for ((layout, alphaKind) in pairs()) {
            val image = TestPattern.create(layout, alphaKind).toImageBitmap()
            val ints = IntArray(image.width * image.height)
            // Compose gives straight ARGB ints.
            image.readPixels(ints)
            val readKind = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Straight
            val kind = imageKind(alphaKind)
            val actual = PixelBuffer.ofInts(ints, image.width, image.height, readKind).converted(PixelLayout.ArgbInt, kind)
            val expected = TestPattern.create(layout, alphaKind).converted(PixelLayout.ArgbInt, kind)
            largest = maxOf(largest, largestDifference(expected, actual))
            assertSamePixels(expected, actual, tolerance = 1)
        }
        println("JVM readPixels: largest difference $largest")
    }
}

/**
 * The largest difference of one stored channel between two buffers of the same size and alpha kind.
 * Skips alpha for opaque buffers.
 */
internal fun largestDifference(expected: PixelBuffer, actual: PixelBuffer): Int {
    // Ints with no row padding, in each buffer's own alpha kind, so the stored values stay as they are.
    val e = expected.converted(PixelLayout.ArgbInt, expected.alphaKind).copyTight()
    val a = actual.converted(PixelLayout.ArgbInt, actual.alphaKind).copyTight()
    val firstShift = if (expected.alphaKind == AlphaKind.Opaque) 16 else 24
    var largest = 0
    for (i in e.indices) for (shift in firstShift downTo 0 step 8) {
        largest = maxOf(largest, abs(((e[i] ushr shift) and 0xFF) - ((a[i] ushr shift) and 0xFF)))
    }
    return largest
}

private fun PixelBuffer.copyTight(): IntArray = IntArray(width * height) { ints[offset + (it / width) * rowStride + it % width] }
