/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.browser

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.pixels.convertInto
import io.github.yuroyami.kitecanvas.pixels.converted
import org.w3c.dom.ImageData

/**
 * Returns a new `ImageData` with a copy of the pixels of this buffer. Always copies.
 *
 * The `ImageData` holds straight RGBA bytes in the colour space "srgb". A buffer in another layout or alpha kind
 * is converted once. An [AlphaKind.Opaque] buffer gives alpha 255 in every pixel.
 * The bytes go into the `ImageData` in one bulk copy, not one call for each byte.
 *
 * The module is tested in Chromium. It is experimental while kotlinx-browser is Alpha.
 * Throws [IllegalArgumentException] for a buffer with a width or a height of 0.
 */
@ExperimentalKiteCanvasApi
public fun PixelBuffer.toImageData(): ImageData {
    require(width > 0 && height > 0) { "An ImageData cannot be ${width}x$height" }
    val rgba = if (layout == PixelLayout.RgbaBytes && alphaKind == AlphaKind.Straight) {
        this
    } else {
        converted(PixelLayout.RgbaBytes, AlphaKind.Straight)
    }
    return imageDataOf(rgba)
}

/**
 * Returns a new [PixelLayout.RgbaBytes] buffer with [AlphaKind.Straight] and a copy of the pixels of this image.
 * Always copies.
 *
 * The bytes leave the `ImageData` in one bulk copy. A browser that gives the `ImageData` no colour space
 * counts as "srgb".
 * The module is tested in Chromium. It is experimental while kotlinx-browser is Alpha.
 * Throws [IllegalArgumentException] for an `ImageData` whose colour space is not "srgb", such as "display-p3".
 */
@ExperimentalKiteCanvasApi
public fun ImageData.toPixelBuffer(): PixelBuffer {
    val space = colorSpaceOf(this)
    require(space == null || space == "srgb") { "An ImageData in the colour space $space is not sRGB" }
    return PixelBuffer.ofBytes(bytesOf(this), width, height, PixelLayout.RgbaBytes, AlphaKind.Straight)
}

/**
 * Copies the pixels of this image into [target], in the layout and alpha kind of [target].
 *
 * The copy goes through one temporary array of the size of the image.
 * Throws [IllegalArgumentException] for the same images as [toPixelBuffer],
 * and when the size of [target] differs from the size of the image.
 */
@ExperimentalKiteCanvasApi
public fun ImageData.readInto(target: PixelBuffer) {
    require(target.width == width && target.height == height) {
        "Target is ${target.width}x${target.height}, but the image is ${width}x$height"
    }
    toPixelBuffer().convertInto(target)
}

/** A new sRGB `ImageData` with the pixels of [source], a [PixelLayout.RgbaBytes] buffer with straight alpha. */
internal expect fun imageDataOf(source: PixelBuffer): ImageData

/** A new array with a copy of the bytes of [image]. */
internal expect fun bytesOf(image: ImageData): ByteArray

/** The colour space of [image], or null when the browser gives none. */
internal expect fun colorSpaceOf(image: ImageData): String?
