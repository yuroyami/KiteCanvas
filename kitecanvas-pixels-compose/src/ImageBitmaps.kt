/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.pixels.compose

import androidx.compose.ui.graphics.ImageBitmap
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout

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
 * Returns the pixels of this image as a new buffer. Copies the pixels.
 *
 * The layout and the alpha kind of the result depend on the platform.
 * On Android the result is [PixelLayout.ArgbInt] with [AlphaKind.Straight], or [AlphaKind.Opaque]
 * when the image has no alpha.
 * On the other platforms the result is [PixelLayout.BgraBytes] with [AlphaKind.Premultiplied],
 * or [AlphaKind.Opaque] for an opaque image.
 * Call `converted` on the result to get one fixed layout and alpha kind.
 * The image must come from this platform's Compose and hold a bitmap, as an image from
 * [toImageBitmap] does. Throws [UnsupportedOperationException] for any other image.
 */
public expect fun ImageBitmap.toPixelBuffer(): PixelBuffer
