/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.ui.graphics.ImageBitmap
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer

/**
 * Returns a Compose image with the pixels of this buffer. Copies the pixels.
 *
 * A later change to the buffer does not show in the image.
 * An [AlphaKind.Opaque] buffer gives an image with `hasAlpha` false.
 * The caller can call [ImageBitmap.prepareToDraw] to upload the image before the first draw.
 * Throws [IllegalArgumentException] for a buffer with a width or a height of 0.
 */
public expect fun PixelBuffer.toImageBitmap(): ImageBitmap

/**
 * Returns the pixels of this image as a new buffer with a new array. Copies the pixels.
 *
 * The pixels are 8-bit sRGB on every platform. The function picks the layout, so read `layout` on the result.
 * The alpha kind is [AlphaKind.Opaque] for an image with no alpha.
 * Otherwise it is [AlphaKind.Straight] on Android. On the other platforms it follows the Skia alpha type
 * of the image: [AlphaKind.Premultiplied] for an image from [toImageBitmap], and [AlphaKind.Straight]
 * for an unpremultiplied one.
 * Call `converted` on the result to get one fixed layout and alpha kind.
 * The image must come from this platform's Compose and hold a bitmap, as an image from
 * [toImageBitmap] does. Throws [IllegalArgumentException] for any other image,
 * and for an image that the platform hand-off cannot read.
 */
public expect fun ImageBitmap.toPixelBuffer(): PixelBuffer

/**
 * Copies the pixels of this image into [target], in the layout and alpha kind of [target].
 *
 * The values are those of [toPixelBuffer], and no temporary array holds the whole image.
 * Throws [IllegalArgumentException] for the same images as [toPixelBuffer],
 * and when the size of [target] differs from the size of the image.
 */
public expect fun ImageBitmap.readInto(target: PixelBuffer)

/** Runs [get], and turns the [UnsupportedOperationException] of an image with no platform bitmap into an [IllegalArgumentException]. */
internal inline fun <T> ImageBitmap.platformBitmap(get: ImageBitmap.() -> T): T = try {
    get()
} catch (e: UnsupportedOperationException) {
    throw IllegalArgumentException("This ImageBitmap holds no bitmap of this platform", e)
}
