/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

@file:JvmName("BufferedImages")

package io.github.yuroyami.kitecanvas.pixels

import java.awt.Point
import java.awt.color.ColorSpace
import java.awt.image.BufferedImage
import java.awt.image.DataBuffer
import java.awt.image.DataBufferByte
import java.awt.image.DataBufferInt
import java.awt.image.DirectColorModel
import java.awt.image.PixelInterleavedSampleModel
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
 * [BufferedImage.TYPE_INT_RGB] in the sRGB colour space, whose raster has a `DataBufferInt` of one bank.
 * The alpha kind is [AlphaKind.Straight], [AlphaKind.Premultiplied] or [AlphaKind.Opaque], in the same order as the types.
 * The `rowStride` of the buffer is the scanline stride of the raster.
 * A sub-image from [BufferedImage.getSubimage] is wrapped too, with an `offset`.
 * A later change to the array shows in the buffer, and the other way round.
 * Java2D stops accelerating an image after its array is shared in this way.
 * Throws [IllegalArgumentException] for any other image. Use [toPixelBuffer] for those.
 */
public fun BufferedImage.asPixelBuffer(): PixelBuffer =
    wrapInts(this) ?: throw IllegalArgumentException(
        "asPixelBuffer cannot share the array of an image of type $type. Use toPixelBuffer.",
    )

/**
 * Returns a [PixelBuffer] with a copy of the pixels of this image. Always copies.
 *
 * The buffer has a new array, so a later change to the image does not show in the buffer.
 * The function picks the layout, so read `layout` on the result, or use [readInto] to choose it.
 *
 * - An image that [asPixelBuffer] takes keeps its stored values and its alpha kind.
 * - An sRGB image of type [BufferedImage.TYPE_4BYTE_ABGR] or [BufferedImage.TYPE_4BYTE_ABGR_PRE] does too,
 *   as [PixelLayout.AbgrBytes].
 * - Every other image becomes 8-bit sRGB in [PixelLayout.ArgbInt], as [BufferedImage.getRGB] converts it.
 *   That copy is [AlphaKind.Straight], or [AlphaKind.Opaque] when the colour model has no alpha.
 *
 * Throws [IllegalArgumentException] when the copy does not fit in one array.
 */
public fun BufferedImage.toPixelBuffer(): PixelBuffer {
    val shared = wrapInts(this) ?: wrapAbgr(this)
    if (shared != null) return shared.copied(shared.layout, shared.alphaKind)
    val copy = PixelBuffer.allocate(width, height, PixelLayout.ArgbInt, if (colorModel.hasAlpha()) AlphaKind.Straight else AlphaKind.Opaque)
    readRows(this, copy)
    return copy
}

/**
 * Copies the pixels of this image into [target], in the layout and alpha kind of [target].
 *
 * The values are those of [toPixelBuffer]. No temporary array holds more than one row.
 * Throws [IllegalArgumentException] when the size of [target] differs from the size of the image.
 */
public fun BufferedImage.readInto(target: PixelBuffer) {
    requireSameSize(target, width, height)
    val shared = wrapInts(this) ?: wrapAbgr(this)
    if (shared != null) shared.convertInto(target) else readRows(this, target)
}

/** Reads [image] into [target] one row at a time, through a row of packed pixels. */
private fun readRows(image: BufferedImage, target: PixelBuffer) {
    if (image.width == 0) return
    val row = IntArray(image.width)
    val kind = if (image.colorModel.hasAlpha()) AlphaKind.Straight else AlphaKind.Opaque
    val source = PixelBuffer.ofInts(row, image.width, 1, kind)
    val bgr = if (image.colorModel.colorSpace.isCS_sRGB) image.type else BufferedImage.TYPE_CUSTOM
    val samples = if (bgr == BufferedImage.TYPE_3BYTE_BGR) ByteArray(image.width * 3) else null
    for (y in 0..<image.height) {
        when (bgr) {
            BufferedImage.TYPE_3BYTE_BGR -> {
                // The elements of this raster are blue, green and red bytes, but it gives them as red, green and blue.
                image.raster.getDataElements(0, y, image.width, 1, samples)
                var i = 0
                for (x in row.indices) {
                    row[x] = ((samples!![i].toInt() and 0xFF) shl 16) or ((samples[i + 1].toInt() and 0xFF) shl 8) or (samples[i + 2].toInt() and 0xFF)
                    i += 3
                }
            }
            BufferedImage.TYPE_INT_BGR -> {
                image.raster.getDataElements(0, y, image.width, 1, row)
                for (x in row.indices) { val p = row[x]; row[x] = (p and 0xFF00) or ((p and 0xFF) shl 16) or ((p ushr 16) and 0xFF) }
            }
            else -> image.getRGB(0, y, image.width, 1, row, 0, image.width)
        }
        source.convertInto(target.subBuffer(0, y, image.width, 1))
    }
}

/** Wraps the byte array of an sRGB [image] with four bytes per pixel, alpha first, else returns null. */
private fun wrapAbgr(image: BufferedImage): PixelBuffer? {
    val kind = when (image.type) {
        BufferedImage.TYPE_4BYTE_ABGR -> AlphaKind.Straight
        BufferedImage.TYPE_4BYTE_ABGR_PRE -> AlphaKind.Premultiplied
        else -> return null
    }
    if (!image.colorModel.colorSpace.isCS_sRGB) return null
    val raster = image.raster
    val dataBuffer = raster.dataBuffer
    val sampleModel = raster.sampleModel
    if (dataBuffer !is DataBufferByte || dataBuffer.numBanks != 1 || sampleModel !is PixelInterleavedSampleModel) return null
    if (sampleModel.pixelStride != 4 || !sampleModel.bandOffsets.contentEquals(intArrayOf(3, 2, 1, 0))) return null
    val stride = sampleModel.scanlineStride
    val start = dataBuffer.offset.toLong() - raster.sampleModelTranslateY.toLong() * stride - raster.sampleModelTranslateX * 4L
    return PixelBuffer.ofBytes(dataBuffer.data, image.width, image.height, PixelLayout.AbgrBytes, kind, stride, start.toInt())
}

/** Wraps the int array of an sRGB [image] when its type and raster allow it, else returns null. */
private fun wrapInts(image: BufferedImage): PixelBuffer? {
    val kind = when (image.type) {
        BufferedImage.TYPE_INT_ARGB -> AlphaKind.Straight
        BufferedImage.TYPE_INT_ARGB_PRE -> AlphaKind.Premultiplied
        BufferedImage.TYPE_INT_RGB -> AlphaKind.Opaque
        else -> return null
    }
    // The JDK gives these types to a colour model with the usual masks in any RGB colour space, a linear one too.
    if (!image.colorModel.colorSpace.isCS_sRGB) return null
    val raster = image.raster
    val dataBuffer = raster.dataBuffer
    val sampleModel = raster.sampleModel
    if (dataBuffer !is DataBufferInt || dataBuffer.numBanks != 1 || sampleModel !is SinglePixelPackedSampleModel) return null
    // A sub-image moves its sample model by a negative translation, so its first pixel is further into the array.
    val stride = sampleModel.scanlineStride
    val start = dataBuffer.offset.toLong() - raster.sampleModelTranslateY.toLong() * stride - raster.sampleModelTranslateX
    return PixelBuffer.ofInts(dataBuffer.data, image.width, image.height, kind, stride, start.toInt())
}
