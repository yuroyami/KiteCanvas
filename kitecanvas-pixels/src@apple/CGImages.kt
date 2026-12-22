/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:OptIn(ExperimentalForeignApi::class, UnsafeNumber::class)

package io.github.yuroyami.kitecanvas.pixels

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.UnsafeNumber
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.CoreFoundation.CFDataCreateMutable
import platform.CoreFoundation.CFDataGetBytePtr
import platform.CoreFoundation.CFDataGetLength
import platform.CoreFoundation.CFDataGetMutableBytePtr
import platform.CoreFoundation.CFDataSetLength
import platform.CoreFoundation.CFStringCompare
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.kCFCompareEqualTo
import platform.CoreFoundation.CFRelease
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapInfo
import platform.CoreGraphics.CGColorSpaceCopyName
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextGetClipBoundingBox
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGDataProviderCopyData
import platform.CoreGraphics.CGDataProviderCreateWithCFData
import platform.CoreGraphics.CGDataProviderRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageCreate
import platform.CoreGraphics.CGImageGetBitmapInfo
import platform.CoreGraphics.CGImageGetBitsPerComponent
import platform.CoreGraphics.CGImageGetBitsPerPixel
import platform.CoreGraphics.CGImageGetBytesPerRow
import platform.CoreGraphics.CGImageGetColorSpace
import platform.CoreGraphics.CGImageGetDataProvider
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.CoreGraphics.kCGBitmapByteOrder32Little
import platform.CoreGraphics.kCGBitmapByteOrderDefault
import platform.CoreGraphics.kCGBitmapByteOrderMask
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.CoreGraphics.CGColorRenderingIntent
import platform.posix.memcpy

/** The bitmap info that stores [layout] with [alphaKind] as it is, with no conversion. */
private fun bitmapInfoOf(layout: PixelLayout, alphaKind: AlphaKind): CGBitmapInfo {
    val alphaLast: CGImageAlphaInfo = when (alphaKind) {
        AlphaKind.Straight -> CGImageAlphaInfo.kCGImageAlphaLast
        AlphaKind.Premultiplied -> CGImageAlphaInfo.kCGImageAlphaPremultipliedLast
        AlphaKind.Opaque -> CGImageAlphaInfo.kCGImageAlphaNoneSkipLast
    }
    val alphaFirst: CGImageAlphaInfo = when (alphaKind) {
        AlphaKind.Straight -> CGImageAlphaInfo.kCGImageAlphaFirst
        AlphaKind.Premultiplied -> CGImageAlphaInfo.kCGImageAlphaPremultipliedFirst
        AlphaKind.Opaque -> CGImageAlphaInfo.kCGImageAlphaNoneSkipFirst
    }
    // Every Apple target is little-endian, so an ArgbInt array holds B, G, R, A in memory.
    // With 8 bits per component, the default byte order is the big-endian order.
    return when (layout) {
        PixelLayout.RgbaBytes -> alphaLast.value
        PixelLayout.BgraBytes, PixelLayout.ArgbInt -> kCGBitmapByteOrder32Little or alphaFirst.value
        PixelLayout.ArgbBytes -> kCGBitmapByteOrder32Big or alphaFirst.value
        PixelLayout.AbgrBytes -> kCGBitmapByteOrder32Little or alphaLast.value
    }
}

/** [info] with the default byte order written as the big-endian order, which it is for 8 bits per component. */
private fun normalized(info: CGBitmapInfo): CGBitmapInfo =
    if ((info and kCGBitmapByteOrderMask) == kCGBitmapByteOrderDefault) info or kCGBitmapByteOrder32Big else info

/**
 * Returns a new sRGB `CGImage` with a copy of the pixels of this buffer.
 *
 * The function copies the pixels once and converts none of them, so a later change to the array
 * does not show in the image. The image has 8 bits per component and 32 bits per pixel.
 * Its bytes per row come from `rowStride`.
 * When [interpolate] is true, the image asks Core Graphics to smooth it when it is drawn at another size.
 * When it is false, the default, the image asks for no smoothing.
 * The caller owns the image and releases it with `CGImageRelease`.
 * Throws [IllegalArgumentException] for a buffer with a width or a height of 0,
 * and [IllegalStateException] when Core Graphics makes no image.
 */
public fun PixelBuffer.toCGImage(interpolate: Boolean = false): CGImageRef {
    require(width > 0 && height > 0) { "A CGImage cannot be ${width}x$height" }
    val elementBytes = if (layout == PixelLayout.ArgbInt) 4L else 1L
    val bytesPerRow = rowStride * elementBytes
    val length = bytesPerRow * height
    val available = ((if (layout == PixelLayout.ArgbInt) ints.size else bytes.size) - offset) * elementBytes
    // The last row can lack its padding in the array. The data always holds full rows.
    val copied = minOf(length, available)

    val data = checkNotNull(CFDataCreateMutable(null, 0.convert())) { "Core Graphics made no data" }
    CFDataSetLength(data, length.convert())
    val target = CFDataGetMutableBytePtr(data)
    if (layout == PixelLayout.ArgbInt) {
        ints.usePinned { memcpy(target, it.addressOf(offset), copied.convert()) }
    } else {
        bytes.usePinned { memcpy(target, it.addressOf(offset), copied.convert()) }
    }
    val provider = CGDataProviderCreateWithCFData(data)
    CFRelease(data)
    val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
    val image = CGImageCreate(
        width.convert(),
        height.convert(),
        8.convert(),
        32.convert(),
        bytesPerRow.convert(),
        space,
        bitmapInfoOf(layout, alphaKind),
        provider,
        null,
        interpolate,
        CGColorRenderingIntent.kCGRenderingIntentDefault,
    )
    CGColorSpaceRelease(space)
    CGDataProviderRelease(provider)
    return checkNotNull(image) { "Core Graphics made no image for $this" }
}

/**
 * Returns a new [PixelBuffer] with a new array and a copy of the pixels of this image.
 *
 * The function always copies, and the pixels are 8-bit sRGB. The function picks the layout,
 * so read `layout` on the result.
 * An sRGB or DeviceRGB image with 8 bits per component and 32 bits per pixel,
 * in one of the forms that [toCGImage] makes, is copied with no conversion.
 * Its DeviceRGB values count as sRGB values, so a DeviceRGB image from another library keeps its values.
 * Its buffer keeps the alpha kind of the image, and its `rowStride` is the bytes per row.
 * Every other image is drawn into an sRGB bitmap and comes back with [AlphaKind.Premultiplied].
 * In both cases the first row of the buffer is the top row of the image.
 * Throws [IllegalArgumentException] when the image does not fit in one `ByteArray`,
 * or when Core Graphics cannot make a bitmap context to draw it into.
 */
public fun CGImageRef.toPixelBuffer(): PixelBuffer = copyDirect() ?: copyByDrawing()

/**
 * Copies the pixels of this image into [target], in the layout and alpha kind of [target].
 *
 * The values are those of [toPixelBuffer]. The copy goes through one temporary array of the size of the image.
 * Throws [IllegalArgumentException] for the same images as [toPixelBuffer],
 * and when the size of [target] differs from the size of the image.
 */
public fun CGImageRef.readInto(target: PixelBuffer) {
    requireSameSize(target, CGImageGetWidth(this).convert(), CGImageGetHeight(this).convert())
    toPixelBuffer().convertInto(target)
}

/** The direct copy, or null when the image is not in one of the forms of [toCGImage]. */
private fun CGImageRef.copyDirect(): PixelBuffer? {
    if (CGImageGetBitsPerComponent(this).convert<Long>() != 8L) return null
    if (CGImageGetBitsPerPixel(this).convert<Long>() != 32L) return null
    if (!isSrgbOrDeviceRgb()) return null
    val info = CGImageGetBitmapInfo(this)
    val form = forms.firstOrNull { (layout, alphaKind) -> normalized(bitmapInfoOf(layout, alphaKind)) == normalized(info) }
        ?: return null

    val width = CGImageGetWidth(this).convert<Long>()
    val height = CGImageGetHeight(this).convert<Long>()
    val bytesPerRow = CGImageGetBytesPerRow(this).convert<Long>()
    val length = bytesPerRow * height
    require(length <= Int.MAX_VALUE) { "A ${width}x$height image does not fit in one ByteArray" }

    val data = CGDataProviderCopyData(CGImageGetDataProvider(this)) ?: return null
    try {
        val available = CFDataGetLength(data).convert<Long>()
        if (available < bytesPerRow * (height - 1) + width * 4) return null
        val bytes = ByteArray(length.toInt())
        val copied = minOf(length, available)
        if (copied > 0) {
            bytes.usePinned { memcpy(it.addressOf(0), CFDataGetBytePtr(data), copied.convert()) }
        }
        return PixelBuffer.ofBytes(bytes, width.toInt(), height.toInt(), form.first, form.second, bytesPerRow.toInt())
    } finally {
        CFRelease(data)
    }
}

/** The forms of [toCGImage] that [copyDirect] reads, as their byte layout and alpha kind. */
private val forms: List<Pair<PixelLayout, AlphaKind>> =
    PixelLayout.entries.filter { it != PixelLayout.ArgbInt }.flatMap { layout -> AlphaKind.entries.map { layout to it } }

/** True when the colour space of the image is named sRGB, or has the name of the DeviceRGB space. */
private fun CGImageRef.isSrgbOrDeviceRgb(): Boolean {
    val name = CGColorSpaceCopyName(CGImageGetColorSpace(this)) ?: return false
    val deviceSpace = CGColorSpaceCreateDeviceRGB()
    val deviceName = CGColorSpaceCopyName(deviceSpace)
    CGColorSpaceRelease(deviceSpace)
    try {
        return name.sameText(kCGColorSpaceSRGB) || (deviceName != null && name.sameText(deviceName))
    } finally {
        CFRelease(name)
        if (deviceName != null) CFRelease(deviceName)
    }
}

private fun CFStringRef.sameText(other: CFStringRef?): Boolean =
    CFStringCompare(this, other, 0.convert()).convert<Long>() == kCFCompareEqualTo.convert<Long>()

/** Draws the image into a premultiplied RGBA sRGB bitmap and returns its bytes, top row first. */
private fun CGImageRef.copyByDrawing(): PixelBuffer {
    val width = CGImageGetWidth(this).convert<Long>()
    val height = CGImageGetHeight(this).convert<Long>()
    require(width * height * 4 <= Int.MAX_VALUE) { "A ${width}x$height image does not fit in one ByteArray" }
    val w = width.toInt()
    val h = height.toInt()
    val bytes = ByteArray(w * h * 4)
    if (bytes.isEmpty()) return PixelBuffer.ofBytes(bytes, w, h, PixelLayout.RgbaBytes, AlphaKind.Premultiplied)

    val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
    try {
        bytes.usePinned { pinned ->
            val context = requireNotNull(
                CGBitmapContextCreate(
                    pinned.addressOf(0),
                    w.convert(),
                    h.convert(),
                    8.convert(),
                    (w * 4).convert(),
                    space,
                    CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
                ),
            ) { "Core Graphics made no bitmap context for a ${w}x$h image" }
            // A new context clips to its full size, so this rect is the whole bitmap, with no CGFloat to build.
            // The memory of a bitmap context starts at its top row, so the bytes come out top row first.
            CGContextDrawImage(context, CGContextGetClipBoundingBox(context), this)
            CGContextRelease(context)
        }
    } finally {
        CGColorSpaceRelease(space)
    }
    return PixelBuffer.ofBytes(bytes, w, h, PixelLayout.RgbaBytes, AlphaKind.Premultiplied)
}
