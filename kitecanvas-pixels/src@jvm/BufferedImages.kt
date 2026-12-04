/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels

import java.awt.Point
import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.awt.image.DataBuffer
import java.awt.image.DataBufferInt
import java.awt.image.DirectColorModel
import java.awt.image.Raster
import java.awt.image.SinglePixelPackedSampleModel

private const val RED_MASK: Int = 0x00FF0000
private const val GREEN_MASK: Int = 0x0000FF00
private const val BLUE_MASK: Int = 0x000000FF
private const val ALPHA_MASK: Int = -0x1000000

/**
 * Returns a [BufferedImage] that shows the pixels of this buffer.
 *
 * A [PixelLayout.ArgbInt] buffer is wrapped, with no copy, so a later change to the array shows in the image.
 * A byte buffer is copied once into a new `IntArray`, and the image wraps that array.
 * The image type is [BufferedImage.TYPE_INT_ARGB] for [AlphaKind.Straight],
 * [BufferedImage.TYPE_INT_ARGB_PRE] for [AlphaKind.Premultiplied]
 * and [BufferedImage.TYPE_INT_RGB] for [AlphaKind.Opaque], which does not read the stored alpha.
 * Java2D does not accelerate an image that shares its array, so drawing it can be slower.
 * Throws [IllegalArgumentException] for a buffer with a width or a height of 0.
 */
public fun PixelBuffer.toBufferedImage(): BufferedImage {
    require(width > 0 && height > 0) { "A BufferedImage cannot be ${width}x$height" }
    val source = if (layout == PixelLayout.ArgbInt) this else converted(PixelLayout.ArgbInt, alphaKind)
    val array = source.ints
    val masks = if (alphaKind == AlphaKind.Opaque) {
        intArrayOf(RED_MASK, GREEN_MASK, BLUE_MASK)
    } else {
        intArrayOf(RED_MASK, GREEN_MASK, BLUE_MASK, ALPHA_MASK)
    }
    val colorModel = when (alphaKind) {
        AlphaKind.Opaque -> DirectColorModel(24, RED_MASK, GREEN_MASK, BLUE_MASK, 0)
        else -> DirectColorModel(
            ColorSpace.getInstance(ColorSpace.CS_sRGB),
            32,
            RED_MASK,
            GREEN_MASK,
            BLUE_MASK,
            ALPHA_MASK,
            alphaKind == AlphaKind.Premultiplied,
            DataBuffer.TYPE_INT,
        )
    }
    val raster = Raster.createPackedRaster(
        DataBufferInt(array, array.size),
        width,
        height,
        source.rowStride,
        masks,
        Point(0, 0),
    )
    return BufferedImage(colorModel, raster, alphaKind == AlphaKind.Premultiplied, null)
}

/**
 * Returns a [PixelBuffer] with the pixels of this image.
 *
 * An image of type [BufferedImage.TYPE_INT_ARGB], [BufferedImage.TYPE_INT_ARGB_PRE] or
 * [BufferedImage.TYPE_INT_RGB] is wrapped, with no copy, when its raster starts at the origin of a
 * `DataBufferInt` with one bank and offset 0. The buffer then shares the image's array, its `rowStride` is the
 * scanline stride, and its alpha kind is [AlphaKind.Straight], [AlphaKind.Premultiplied] or
 * [AlphaKind.Opaque], in the same order as the types.
 * Java2D stops accelerating an image after its array is shared in this way.
 * Every other image, for example another type or a sub-image from [BufferedImage.getSubimage],
 * is copied through [BufferedImage.getRGB] into a new array.
 * The copy is [AlphaKind.Straight], or [AlphaKind.Opaque] when the colour model has no alpha.
 */
public fun BufferedImage.toPixelBuffer(): PixelBuffer {
    val kind = when (type) {
        BufferedImage.TYPE_INT_ARGB -> AlphaKind.Straight
        BufferedImage.TYPE_INT_ARGB_PRE -> AlphaKind.Premultiplied
        BufferedImage.TYPE_INT_RGB -> AlphaKind.Opaque
        else -> null
    }
    val raster = raster
    val dataBuffer = raster.dataBuffer
    val sampleModel = raster.sampleModel
    val wrappable = kind != null &&
        dataBuffer is DataBufferInt &&
        dataBuffer.numBanks == 1 &&
        dataBuffer.offset == 0 &&
        sampleModel is SinglePixelPackedSampleModel &&
        raster.sampleModelTranslateX == 0 &&
        raster.sampleModelTranslateY == 0
    if (wrappable) {
        return PixelBuffer.ofInts(dataBuffer.data, width, height, kind, sampleModel.scanlineStride)
    }
    val pixels = IntArray(width * height)
    getRGB(0, 0, width, height, pixels, 0, width)
    val copyKind = if (colorModel.hasAlpha()) AlphaKind.Straight else AlphaKind.Opaque
    return PixelBuffer.ofInts(pixels, width, height, copyKind)
}
