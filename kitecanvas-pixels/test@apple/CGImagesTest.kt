/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package io.github.yuroyami.kitecanvas.pixels

import io.github.yuroyami.kitecanvas.pixels.testkit.TestPattern
import io.github.yuroyami.kitecanvas.pixels.testkit.assertSamePixels
import io.github.yuroyami.kitecanvas.pixels.testkit.checkerboard
import io.github.yuroyami.kitecanvas.pixels.testkit.largestDifference
import io.github.yuroyami.kitecanvas.pixels.testkit.sourceOver
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.convert
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFDataCreate
import platform.CoreFoundation.CFStringCompare
import platform.CoreFoundation.kCFCompareEqualTo
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapInfo
import platform.CoreGraphics.CGColorSpaceRef
import platform.CoreGraphics.CGColorSpaceCopyName
import platform.CoreGraphics.CGColorSpaceCreateDeviceGray
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextGetClipBoundingBox
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGDataProviderCreateWithCFData
import platform.CoreGraphics.CGDataProviderRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageCreate
import platform.CoreGraphics.CGImageCreateWithImageInRect
import platform.CoreGraphics.CGImageGetAlphaInfo
import platform.CoreGraphics.CGImageGetBitmapInfo
import platform.CoreGraphics.CGImageGetBitsPerComponent
import platform.CoreGraphics.CGImageGetBitsPerPixel
import platform.CoreGraphics.CGImageGetBytesPerRow
import platform.CoreGraphics.CGImageGetColorSpace
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetShouldInterpolate
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGBitmapByteOrderDefault
import platform.CoreGraphics.kCGBitmapByteOrderMask
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.CGColorRenderingIntent
import platform.CoreGraphics.CGRectMake
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CGImagesTest {

    /** Runs [block] with [image] and releases the image after it. */
    private inline fun <T> CGImageRef.use(block: (CGImageRef) -> T): T =
        try {
            block(this)
        } finally {
            CGImageRelease(this)
        }

    @Test
    fun patternSurvivesARoundTripForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in TestPattern.formats) {
            val back = TestPattern.create(layout, alphaKind).toCGImage().use { it.toPixelBuffer() }
            assertEquals(alphaKind, back.alphaKind, "$layout $alphaKind")
            // An ArgbInt array holds B, G, R, A in memory on every Apple target.
            val expectedLayout = if (layout == PixelLayout.ArgbInt) PixelLayout.BgraBytes else layout
            assertEquals(expectedLayout, back.layout, "$layout $alphaKind")
            assertSamePixels(TestPattern.create(layout, alphaKind), back, tolerance = 0)
        }
    }

    @Test
    fun imageHasTheRightPropertiesForEveryLayoutAndAlphaKind() {
        for ((layout, alphaKind) in TestPattern.formats) {
            TestPattern.create(layout, alphaKind).toCGImage().use { image ->
                val name = "$layout $alphaKind"
                assertEquals(TestPattern.WIDTH.toLong(), CGImageGetWidth(image).convert<Long>(), name)
                assertEquals(TestPattern.HEIGHT.toLong(), CGImageGetHeight(image).convert<Long>(), name)
                assertEquals(8L, CGImageGetBitsPerComponent(image).convert<Long>(), name)
                assertEquals(32L, CGImageGetBitsPerPixel(image).convert<Long>(), name)
                assertEquals(TestPattern.WIDTH * 4L, CGImageGetBytesPerRow(image).convert<Long>(), name)
                assertEquals(expectedAlphaInfo(layout, alphaKind), CGImageGetAlphaInfo(image), name)
                val order = (CGImageGetBitmapInfo(image) and kCGBitmapByteOrderMask).convert<Long>()
                assertEquals(expectedOrder(layout).convert<Long>(), order, name)
                val space = CGColorSpaceCopyName(CGImageGetColorSpace(image))
                try {
                    assertTrue(space != null && CFStringCompare(space, kCGColorSpaceSRGB, 0.convert()).convert<Long>() == kCFCompareEqualTo.convert<Long>(), "$name is not sRGB")
                } finally {
                    if (space != null) CFRelease(space)
                }
            }
        }
    }

    private fun expectedOrder(layout: PixelLayout): CGBitmapInfo = when (layout) {
        PixelLayout.RgbaBytes -> kCGBitmapByteOrderDefault
        PixelLayout.ArgbBytes -> kCGBitmapByteOrder32Big
        PixelLayout.ArgbInt, PixelLayout.BgraBytes, PixelLayout.AbgrBytes -> kCGBitmapByteOrder32Little
    }

    private fun expectedAlphaInfo(layout: PixelLayout, alphaKind: AlphaKind): CGImageAlphaInfo {
        val last = when (layout) {
            PixelLayout.RgbaBytes, PixelLayout.AbgrBytes -> true
            PixelLayout.ArgbInt, PixelLayout.BgraBytes, PixelLayout.ArgbBytes -> false
        }
        return when (alphaKind) {
            AlphaKind.Straight -> if (last) CGImageAlphaInfo.kCGImageAlphaLast else CGImageAlphaInfo.kCGImageAlphaFirst
            AlphaKind.Premultiplied -> if (last) CGImageAlphaInfo.kCGImageAlphaPremultipliedLast else CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst
            AlphaKind.Opaque -> if (last) CGImageAlphaInfo.kCGImageAlphaNoneSkipLast else CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst
        }
    }

    @Test
    fun offsetAndRowStrideLargerThanTheRowGiveTheRightPixels() {
        for ((layout, alphaKind) in TestPattern.formats) {
            val elementBytes = if (layout == PixelLayout.ArgbInt) 4L else 1L
            for (buffer in TestPattern.createShapes(layout, alphaKind)) buffer.toCGImage().use { image ->
                assertEquals(buffer.rowStride * elementBytes, CGImageGetBytesPerRow(image).convert<Long>(), "$layout $alphaKind")
                val back = image.toPixelBuffer()
                assertEquals(buffer.rowStride * elementBytes, back.rowStride.toLong(), "$layout $alphaKind")
                assertSamePixels(TestPattern.create(layout, alphaKind), back, tolerance = 0)
            }
        }
    }

    @Test
    fun croppedImageGivesItsOwnPixels() {
        val pattern = TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Premultiplied)
        pattern.toCGImage().use { whole ->
            CGImageCreateWithImageInRect(whole, CGRectMake(2.0, 1.0, 3.0, 2.0))!!.use { part ->
                assertSamePixels(pattern.subBuffer(2, 1, 3, 2), part.toPixelBuffer(), tolerance = 0)
            }
        }
    }

    @Test
    fun readIntoGivesThePixelsInEveryFormat() {
        for (kind in AlphaKind.entries) TestPattern.create(PixelLayout.RgbaBytes, kind).toCGImage().use { image ->
            val copy = image.toPixelBuffer()
            for ((layout, alphaKind) in TestPattern.formats) for (target in TestPattern.createShapes(layout, alphaKind)) {
                image.readInto(target)
                assertSamePixels(copy.converted(layout, alphaKind), target)
            }
            assertFailsWith<IllegalArgumentException> { image.readInto(PixelBuffer.allocate(1, 1, PixelLayout.ArgbInt, kind)) }
        }
    }

    @Test
    fun interpolateSetsTheSmoothingFlagAndKeepsThePixels() {
        val buffer = TestPattern.create(PixelLayout.RgbaBytes, AlphaKind.Straight)
        buffer.toCGImage().use { assertFalse(CGImageGetShouldInterpolate(it), "default") }
        buffer.toCGImage(interpolate = false).use { assertFalse(CGImageGetShouldInterpolate(it), "false") }
        buffer.toCGImage(interpolate = true).use { image ->
            assertTrue(CGImageGetShouldInterpolate(image), "true")
            assertSamePixels(buffer, image.toPixelBuffer(), tolerance = 0)
        }
    }

    @Test
    fun changeToTheArrayAfterToCGImageDoesNotShowInTheImage() {
        for ((layout, alphaKind) in TestPattern.formats) {
            val buffer = TestPattern.create(layout, alphaKind)
            buffer.toCGImage().use { image ->
                if (layout == PixelLayout.ArgbInt) buffer.ints.fill(0) else buffer.bytes.fill(0)
                assertSamePixels(TestPattern.create(layout, alphaKind), image.toPixelBuffer(), tolerance = 0)
            }
        }
    }

    @Test
    fun patternDrawsOverACheckerboardLikeSourceOver() = drawsLikeSourceOver(deviceRgb = false)

    @Test
    fun deviceRgbPatternDrawsOverACheckerboardLikeSourceOverInADeviceRgbContext() = drawsLikeSourceOver(deviceRgb = true)

    private fun drawsLikeSourceOver(deviceRgb: Boolean) {
        val w = TestPattern.WIDTH
        val h = TestPattern.HEIGHT
        var largest = 0
        for ((layout, alphaKind) in TestPattern.formats) {
            val pattern = TestPattern.create(layout, alphaKind)
            val expected = sourceOver(pattern, checkerboard(w, h))
            val bytes = drawInBitmap(w, h, deviceRgb, checkerboard(w, h), pattern)
            val actual = PixelBuffer.ofBytes(bytes, w, h, PixelLayout.RgbaBytes, AlphaKind.Opaque)
            largest = maxOf(largest, largestDifference(expected, actual))
            assertSamePixels(expected, actual, tolerance = 1)
        }
        println("CGImagesTest draw, DeviceRGB $deviceRgb: largest difference $largest")
    }

    /**
     * Draws each buffer in [layers] in order into a premultiplied RGBA bitmap and returns its bytes.
     * When [deviceRgb] is true, the images and the bitmap are DeviceRGB, else sRGB.
     */
    private fun drawInBitmap(w: Int, h: Int, deviceRgb: Boolean, vararg layers: PixelBuffer): ByteArray {
        val bytes = ByteArray(w * h * 4)
        val space = if (deviceRgb) CGColorSpaceCreateDeviceRGB() else CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
        bytes.usePinned { pinned ->
            val context = CGBitmapContextCreate(
                pinned.addressOf(0),
                w.convert(),
                h.convert(),
                8.convert(),
                (w * 4).convert(),
                space,
                CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
            )!!
            for (layer in layers) {
                (if (deviceRgb) deviceRgbImage(layer) else layer.toCGImage()).use { image ->
                    CGContextDrawImage(context, CGContextGetClipBoundingBox(context), image)
                }
            }
            CGContextRelease(context)
        }
        CGColorSpaceRelease(space)
        return bytes
    }

    /** A DeviceRGB image with the bytes of [buffer], in the form that [toCGImage] gives the same layout. */
    private fun deviceRgbImage(buffer: PixelBuffer): CGImageRef {
        // An ArgbInt array holds B, G, R, A in memory on every Apple target.
        val bytes = if (buffer.layout == PixelLayout.ArgbInt) buffer.converted(PixelLayout.BgraBytes, buffer.alphaKind) else buffer
        val info = expectedOrder(buffer.layout) or expectedAlphaInfo(buffer.layout, buffer.alphaKind).value
        val space = CGColorSpaceCreateDeviceRGB()
        try {
            return imageFromBytes(bytes.bytes, bytes.width, bytes.height, 32, bytes.rowStride, space, info)
        } finally {
            CGColorSpaceRelease(space)
        }
    }

    @Test
    fun deviceRgbImageIsCopiedWithNoConversion() {
        for ((layout, alphaKind) in TestPattern.formats) {
            val pattern = TestPattern.create(layout, alphaKind)
            deviceRgbImage(pattern).use { image ->
                val back = image.toPixelBuffer()
                val expectedLayout = if (layout == PixelLayout.ArgbInt) PixelLayout.BgraBytes else layout
                // The layout and the alpha kind of the image show that the direct copy ran, not a draw.
                assertEquals(expectedLayout, back.layout, "$layout $alphaKind")
                assertEquals(alphaKind, back.alphaKind, "$layout $alphaKind")
                assertSamePixels(pattern, back, tolerance = 0)
            }
        }
    }

    @Test
    fun greyImageIsDrawnIntoPremultipliedRgba() {
        val w = TestPattern.WIDTH
        val h = TestPattern.HEIGHT
        // Every pixel has its own grey, so a flip shows.
        val greys = ByteArray(w * h) { (it * 7).toByte() }
        val space = CGColorSpaceCreateDeviceGray()
        val image = imageFromBytes(greys, w, h, 8, w, space, CGImageAlphaInfo.kCGImageAlphaNone.value)
        CGColorSpaceRelease(space)
        val expected = PixelBuffer.ofInts(
            IntArray(w * h) { val v = (it * 7) and 0xFF; (0xFF shl 24) or (v shl 16) or (v shl 8) or v },
            w,
            h,
            AlphaKind.Premultiplied,
        )
        checkDrawnCopy(image, expected, "grey")
    }

    @Test
    fun bigEndianArgbImageIsCopiedAsArgbBytes() {
        // An sRGB image with alpha first in big-endian order, so A, R, G, B in memory, as an ArgbBytes buffer stores it.
        val pattern = TestPattern.create(PixelLayout.ArgbBytes, AlphaKind.Premultiplied)
        val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
        val info = kCGBitmapByteOrder32Big or CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst.value
        val image = imageFromBytes(pattern.bytes, pattern.width, pattern.height, 32, pattern.width * 4, space, info)
        CGColorSpaceRelease(space)
        image.use {
            val buffer = it.toPixelBuffer()
            assertEquals(PixelLayout.ArgbBytes, buffer.layout)
            assertEquals(AlphaKind.Premultiplied, buffer.alphaKind)
            assertSamePixels(pattern, buffer, tolerance = 0)
        }
    }

    private fun checkDrawnCopy(image: CGImageRef, expected: PixelBuffer, name: String) {
        image.use {
            val buffer = it.toPixelBuffer()
            assertEquals(PixelLayout.RgbaBytes, buffer.layout, name)
            assertEquals(AlphaKind.Premultiplied, buffer.alphaKind, name)
            println("CGImagesTest $name: largest difference ${largestDifference(expected, buffer)}")
            assertSamePixels(expected, buffer, tolerance = 1)
        }
    }

    private fun imageFromBytes(
        bytes: ByteArray,
        w: Int,
        h: Int,
        bitsPerPixel: Int,
        bytesPerRow: Int,
        space: CGColorSpaceRef?,
        info: CGBitmapInfo,
    ): CGImageRef {
        val data = bytes.usePinned { CFDataCreate(null, it.addressOf(0).reinterpret<UByteVar>(), bytes.size.convert()) }
        val provider = CGDataProviderCreateWithCFData(data)
        CFRelease(data)
        val image = CGImageCreate(
            w.convert(), h.convert(), 8.convert(), bitsPerPixel.convert(), bytesPerRow.convert(),
            space, info, provider, null, false, CGColorRenderingIntent.kCGRenderingIntentDefault,
        )
        CGDataProviderRelease(provider)
        return image!!
    }

    @Test
    fun emptyBufferThrows() {
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofInts(IntArray(0), 0, 5, AlphaKind.Straight).toCGImage()
        }
        assertFailsWith<IllegalArgumentException> {
            PixelBuffer.ofBytes(ByteArray(0), 5, 0, PixelLayout.RgbaBytes, AlphaKind.Premultiplied).toCGImage()
        }
    }
}
