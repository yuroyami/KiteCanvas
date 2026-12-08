/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateWithName
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGContextScaleCTM
import platform.CoreGraphics.CGContextTranslateCTM
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.kCGColorSpaceSRGB
import platform.QuartzCore.CALayer
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.OsFamily
import kotlin.native.Platform

/** Renders [layer] at [width] by [height] pixels and returns each pixel as 0xAARRGGBB, top row first. */
@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
internal fun readLayer(layer: CALayer, width: Int, height: Int): IntArray = memScoped {
    val bytes = allocArray<UByteVar>(width * height * 4)
    val space = CGColorSpaceCreateWithName(kCGColorSpaceSRGB)
    val context = CGBitmapContextCreate(bytes, width.toULong(), height.toULong(), 8u, (width * 4).toULong(), space, CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
    val bounds = layer.bounds
    val (bw, bh) = bounds.useContents { size.width to size.height }
    // Row 0 of the bitmap memory is the top row of what Core Animation renders. On iOS and tvOS,
    // renderInContext expects the flipped context of UIKit, with the origin at the top left.
    if (Platform.osFamily != OsFamily.MACOSX) {
        CGContextTranslateCTM(context, 0.0, height.toDouble())
        CGContextScaleCTM(context, 1.0, -1.0)
    }
    CGContextScaleCTM(context, width / bw, height / bh)
    layer.renderInContext(context)
    CGContextRelease(context)
    CGColorSpaceRelease(space)
    IntArray(width * height) { i ->
        val o = i * 4
        (bytes[o + 3].toInt() shl 24) or (bytes[o].toInt() shl 16) or (bytes[o + 1].toInt() shl 8) or bytes[o + 2].toInt()
    }
}
