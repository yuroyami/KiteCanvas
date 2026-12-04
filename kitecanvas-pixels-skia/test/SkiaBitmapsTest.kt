/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.skia

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.converted
import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard
import io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorSpace
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.impl.Managed
import org.jetbrains.skia.Surface
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SkiaBitmapsTest {

    private fun bitmapKind(alphaKind: AlphaKind) = if (alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val back = TestPattern.create(layout, alphaKind).toSkiaBitmap().toPixelBuffer()
            val expected = TestPattern.create(layout, alphaKind).converted(layout, bitmapKind(alphaKind))
            assertSamePixels(expected, back, tolerance = 0)
        }
    }

    @Test
    fun alphaTypeFollowsTheAlphaKindAndTheBitmapIsImmutable() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val bitmap = TestPattern.create(layout, alphaKind).toSkiaBitmap()
            val expected = if (alphaKind == AlphaKind.Opaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL
            assertEquals(expected, bitmap.imageInfo.colorInfo.alphaType, "$layout, $alphaKind")
            assertEquals(ColorType.N32, bitmap.imageInfo.colorInfo.colorType, "$layout, $alphaKind")
            assertTrue(bitmap.isImmutable, "$layout, $alphaKind")
        }
    }

    @Test
    fun opaqueBufferWithAnyStoredAlphaGivesAlpha255() {
        val w = TestPattern.WIDTH
        val h = TestPattern.HEIGHT
        for (layout in PixelLayout.entries) {
            // The opaque pattern, with every stored alpha changed to 0.
            val pattern = TestPattern.create(layout, AlphaKind.Opaque)
            val buffer = if (layout == PixelLayout.ArgbInt) {
                PixelBuffer.ofInts(IntArray(w * h) { pattern.ints[it] and 0x00FFFFFF }, w, h, AlphaKind.Opaque)
            } else {
                val bytes = pattern.bytes.copyOf()
                for (i in alphaByte(layout)..<bytes.size step 4) bytes[i] = 0
                PixelBuffer.ofBytes(bytes, w, h, layout, AlphaKind.Opaque)
            }
            val bitmap = buffer.toSkiaBitmap()
            // The bytes as Skia stores them: four per pixel, alpha last.
            val stored = assertNotNull(bitmap.readPixels(), "$layout")
            for (i in 3..<stored.size step 4) assertEquals(-1, stored[i].toInt(), "$layout, alpha byte $i")
            assertSamePixels(pattern, bitmap.toPixelBuffer())
        }
    }

    /** The byte of each pixel that holds alpha in a byte layout. */
    private fun alphaByte(layout: PixelLayout): Int = when (layout) {
        PixelLayout.RgbaBytes, PixelLayout.BgraBytes -> 3
        PixelLayout.ArgbBytes, PixelLayout.AbgrBytes -> 0
        PixelLayout.ArgbInt -> error("ArgbInt stores ints")
    }

    @Test
    fun displayP3BitmapComesBackAsSrgb() {
        val w = TestPattern.WIDTH
        val h = TestPattern.HEIGHT
        // The pattern bytes, read as Display P3 values.
        val p3Bytes = TestPattern.create(PixelLayout.BgraBytes, AlphaKind.Premultiplied).bytes
        val p3Info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL, ColorSpace.displayP3)
        val p3 = Bitmap()
        assertTrue(p3.installPixels(p3Info, p3Bytes, w * 4))

        // Skia's own conversion: draw the bitmap into an sRGB surface.
        val srgbInfo = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.PREMUL, ColorSpace.sRGB)
        val expected = Surface.makeRaster(srgbInfo).closing { surface ->
            Image.makeFromBitmap(p3).closing { surface.canvas.drawImage(it, 0f, 0f) }
            val bytes = Bitmap().closing { b ->
                assertTrue(b.allocPixels(srgbInfo))
                assertTrue(surface.readPixels(b, 0, 0))
                assertNotNull(b.readPixels(srgbInfo, w * 4, 0, 0))
            }
            PixelBuffer.ofBytes(bytes, w, h, PixelLayout.BgraBytes, AlphaKind.Premultiplied)
        }
        val back = p3.toPixelBuffer()
        p3.close()

        assertSamePixels(expected, back, tolerance = 1)
        // The values change, so the read converted them.
        assertTrue(p3Bytes.indices.any { abs((p3Bytes[it].toInt() and 0xFF) - (back.bytes[it].toInt() and 0xFF)) > 1 })
    }

    @Test
    fun bitmapWithNoAlphaTypeThrows() {
        // A new bitmap has no pixels and the alpha type UNKNOWN.
        Bitmap().closing { assertFailsWith<IllegalArgumentException> { it.toPixelBuffer() } }
    }

    @Test
    fun zeroSizeBufferThrows() {
        val empty = PixelBuffer.ofInts(IntArray(0), 0, 0, AlphaKind.Straight)
        assertFailsWith<IllegalArgumentException> { empty.toSkiaBitmap() }
    }

    @Test
    fun offsetAndRowStrideLargerThanTheRowGiveTheRightPixels() {
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val pattern = TestPattern.create(layout, alphaKind)
            val padded = TestPattern.createPadded(layout, alphaKind)
            assertSamePixels(pattern.converted(layout, bitmapKind(alphaKind)), padded.toSkiaBitmap().toPixelBuffer())
        }
    }

    @Test
    fun patternDrawsOverACheckerboardLikeSourceOver() {
        val w = TestPattern.WIDTH
        val h = TestPattern.HEIGHT
        for (layout in PixelLayout.entries) for (alphaKind in AlphaKind.entries) {
            val pattern = TestPattern.create(layout, alphaKind)
            val backdrop = checkerboard(w, h)
            val surface = Surface.makeRasterN32Premul(w, h)
            surface.canvas.drawImage(backdrop.toSkiaImage(), 0f, 0f)
            surface.canvas.drawImage(pattern.toSkiaImage(), 0f, 0f)
            val readback = Bitmap()
            assertTrue(readback.allocPixels(ImageInfo.makeN32Premul(w, h)))
            assertTrue(surface.readPixels(readback, 0, 0))
            // The backdrop is opaque, so every pixel has alpha 255 and the opaque view is exact.
            val actual = readback.toPixelBuffer().converted(PixelLayout.BgraBytes, AlphaKind.Opaque)
            assertSamePixels(sourceOver(pattern, backdrop), actual, tolerance = 1)
        }
    }

    @Test
    fun skiaPremultipliesLikeConverted() {
        val size = 256
        val input = ByteArray(size * size * 4)
        for (a in 0..<size) for (c in 0..<size) {
            val i = (a * size + c) * 4
            input[i] = c.toByte()
            input[i + 1] = c.toByte()
            input[i + 2] = c.toByte()
            input[i + 3] = a.toByte()
        }
        val bitmap = Bitmap()
        val straightInfo = ImageInfo(size, size, ColorType.BGRA_8888, ColorAlphaType.UNPREMUL)
        assertTrue(bitmap.installPixels(straightInfo, input, size * 4))
        val premulInfo = ImageInfo(size, size, ColorType.BGRA_8888, ColorAlphaType.PREMUL)
        val skia = assertNotNull(bitmap.readPixels(premulInfo, size * 4, 0, 0))
        val ours = PixelBuffer.ofBytes(input, size, size, PixelLayout.BgraBytes, AlphaKind.Straight)
            .converted(PixelLayout.BgraBytes, AlphaKind.Premultiplied).bytes

        // One value per pair of colour and alpha. The three colour channels of a pixel are equal.
        var differ = 0
        var largest = 0
        for (pixel in 0..<size * size) {
            var d = 0
            for (k in 0..3) {
                val i = pixel * 4 + k
                d = maxOf(d, abs((skia[i].toInt() and 0xFF) - (ours[i].toInt() and 0xFF)))
            }
            if (d != 0) differ++
            if (d > largest) largest = d
        }
        println("Skia premultiply against converted: $differ of ${size * size} values differ, largest difference $largest")
        assertEquals(0, differ, "values that differ")
    }
}

/** Runs [block] and closes this Skia object after it. Skia objects are not AutoCloseable on every target. */
private inline fun <T : Managed, R> T.closing(block: (T) -> R): R =
    try {
        block(this)
    } finally {
        close()
    }
