/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

/** The Compose hand-off on the JVM, where Compose draws with Skia. */
class ImageBitmapsTest {

    private fun pairs(): List<Pair<PixelLayout, AlphaKind>> =
        PixelLayout.entries.flatMap { layout -> AlphaKind.entries.map { layout to it } }

    private fun imageKind(alpha: AlphaKind) = if (alpha == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        var largest = 0
        for ((layout, alpha) in pairs()) {
            val back = TestPattern.create(layout, alpha).toImageBitmap().toPixelBuffer()
            val expected = TestPattern.create(layout, alpha).converted(layout, imageKind(alpha))
            largest = maxOf(largest, largestDifference(expected, back))
            assertSamePixels(expected, back, tolerance = 0)
        }
        println("JVM round trip: largest difference $largest")
    }

    @Test
    fun sizeAndAlphaFollowTheBuffer() {
        for ((layout, alpha) in pairs()) {
            val image = TestPattern.create(layout, alpha).toImageBitmap()
            assertEquals(TestPattern.WIDTH, image.width, "$layout $alpha")
            assertEquals(TestPattern.HEIGHT, image.height, "$layout $alpha")
            assertEquals(alpha != AlphaKind.Opaque, image.hasAlpha, "$layout $alpha")
        }
    }

    @Test
    fun composeReadsTheRightChannelsAndAlpha() {
        var largest = 0
        for ((layout, alpha) in pairs()) {
            val image = TestPattern.create(layout, alpha).toImageBitmap()
            val ints = IntArray(image.width * image.height)
            // Compose gives straight ARGB ints.
            image.readPixels(ints)
            val readKind = if (alpha == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Straight
            val kind = imageKind(alpha)
            val actual = PixelBuffer.ofInts(ints, image.width, image.height, readKind).converted(PixelLayout.ArgbInt, kind)
            val expected = TestPattern.create(layout, alpha).converted(PixelLayout.ArgbInt, kind)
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
    val e = expected.converted(PixelLayout.ArgbInt, expected.alpha).copyTight()
    val a = actual.converted(PixelLayout.ArgbInt, actual.alpha).copyTight()
    val firstShift = if (expected.alpha == AlphaKind.Opaque) 16 else 24
    var largest = 0
    for (i in e.indices) for (shift in firstShift downTo 0 step 8) {
        largest = maxOf(largest, abs(((e[i] ushr shift) and 0xFF) - ((a[i] ushr shift) and 0xFF)))
    }
    return largest
}

private fun PixelBuffer.copyTight(): IntArray = IntArray(width * height) { ints[(it / width) * rowStride + it % width] }
