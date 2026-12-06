/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:JvmName("BufferedImages")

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
 * Returns a [BufferedImage] that shares the array of this [PixelLayout.ArgbInt] buffer. Does not copy.
 *
 * A later change to the array shows in the image, and a draw into the image changes the array.
 * The image type is [BufferedImage.TYPE_INT_ARGB] for [AlphaKind.Straight],
 * [BufferedImage.TYPE_INT_ARGB_PRE] for [AlphaKind.Premultiplied]
 * and [BufferedImage.TYPE_INT_RGB] for [AlphaKind.Opaque], which does not read the stored alpha.
 * Java2D does not accelerate an image that shares its array, so drawing it can be slower.
 * Throws [IllegalArgumentException] for a byte layout, or for a width or a height of 0.
 */
public fun PixelBuffer.asBufferedImage(): BufferedImage {
    require(layout == PixelLayout.ArgbInt) { "asBufferedImage needs an ArgbInt buffer, not $layout. Use toBufferedImage." }
    return wrapInBufferedImage(this)
}

/**
 * Returns a [BufferedImage] with a copy of the pixels of this buffer. Always copies.
 *
 * The image has a new `IntArray`, so a later change to the buffer does not show in the image.
 * The image type follows the alpha kind, as for [asBufferedImage].
 * Throws [IllegalArgumentException] for a width or a height of 0.
 */
public fun PixelBuffer.toBufferedImage(): BufferedImage = wrapInBufferedImage(copied(PixelLayout.ArgbInt, alphaKind))

/** Wraps the array of the [PixelLayout.ArgbInt] buffer [source] in a [BufferedImage] of the matching type. */
private fun wrapInBufferedImage(source: PixelBuffer): BufferedImage {
    val width = source.width
    val height = source.height
    val alphaKind = source.alphaKind
    require(width > 0 && height > 0) { "A BufferedImage cannot be ${width}x$height" }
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
        DataBufferInt(array, array.size - source.offset, source.offset),
        width,
        height,
        source.rowStride,
        masks,
        Point(0, 0),
    )
    return BufferedImage(colorModel, raster, alphaKind == AlphaKind.Premultiplied, null)
}

/**
 * Returns a [PixelBuffer] that shares the array of this image. Does not copy.
 *
 * It takes an image of type [BufferedImage.TYPE_INT_ARGB], [BufferedImage.TYPE_INT_ARGB_PRE] or
 * [BufferedImage.TYPE_INT_RGB] whose raster has a `DataBufferInt` of one bank.
 * The alpha kind is [AlphaKind.Straight], [AlphaKind.Premultiplied] or [AlphaKind.Opaque], in the same order as the types.
 * The `rowStride` of the buffer is the scanline stride of the raster.
 * A sub-image from [BufferedImage.getSubimage] is wrapped too, with an `offset`.
 * A later change to the array shows in the buffer, and the other way round.
 * Java2D stops accelerating an image after its array is shared in this way.
 * Throws [IllegalArgumentException] for any other image. Use [toPixelBuffer] for those.
 */
public fun BufferedImage.asPixelBuffer(): PixelBuffer =
    wrapInPixelBuffer(this) ?: throw IllegalArgumentException(
        "asPixelBuffer cannot share the array of an image of type $type. Use toPixelBuffer.",
    )

/**
 * Returns a [PixelBuffer] with a copy of the pixels of this image. Always copies.
 *
 * The buffer has a new array, so a later change to the image does not show in the buffer.
 * The function picks the layout, so read `layout` on the result.
 * An image that [asPixelBuffer] takes keeps its stored values and its alpha kind.
 * Every other image is read through [BufferedImage.getRGB], which converts it to 8-bit sRGB.
 * That copy is [AlphaKind.Straight],
 * or [AlphaKind.Opaque] when the colour model has no alpha.
 * Throws [IllegalArgumentException] when the copy would hold more than `Int.MAX_VALUE` pixels.
 */
public fun BufferedImage.toPixelBuffer(): PixelBuffer {
    val shared = wrapInPixelBuffer(this)
    if (shared != null) return shared.copied(PixelLayout.ArgbInt, shared.alphaKind)
    val pixels = IntArray(intArrayPixelCount(width, height))
    getRGB(0, 0, width, height, pixels, 0, width)
    val copyKind = if (colorModel.hasAlpha()) AlphaKind.Straight else AlphaKind.Opaque
    return PixelBuffer.ofInts(pixels, width, height, copyKind)
}

/** Wraps the array of [image] when its type and raster allow it, else returns null. */
private fun wrapInPixelBuffer(image: BufferedImage): PixelBuffer? {
    val kind = when (image.type) {
        BufferedImage.TYPE_INT_ARGB -> AlphaKind.Straight
        BufferedImage.TYPE_INT_ARGB_PRE -> AlphaKind.Premultiplied
        BufferedImage.TYPE_INT_RGB -> AlphaKind.Opaque
        else -> return null
    }
    val raster = image.raster
    val dataBuffer = raster.dataBuffer
    val sampleModel = raster.sampleModel
    if (dataBuffer !is DataBufferInt || dataBuffer.numBanks != 1 || sampleModel !is SinglePixelPackedSampleModel) return null
    // A sub-image moves its sample model by a negative translation, so its first pixel is further into the array.
    val stride = sampleModel.scanlineStride
    val start = dataBuffer.offset.toLong() - raster.sampleModelTranslateY.toLong() * stride - raster.sampleModelTranslateX
    return PixelBuffer.ofInts(dataBuffer.data, image.width, image.height, kind, stride, start.toInt())
}
