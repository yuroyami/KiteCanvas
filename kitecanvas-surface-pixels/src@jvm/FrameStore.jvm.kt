/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.asBufferedImage
import io.github.yuroyami.kitecanvas.pixels.convertInto
import io.github.yuroyami.kitecanvas.surface.PlatformSurface
import java.awt.AlphaComposite
import java.awt.Canvas
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

internal actual fun newFrameStore(scale: FrameScale): FrameStore<PlatformSurface, *> =
    FrameStore<PlatformSurface, JvmFrame>(
        convert = ::copy,
        draw = { surface, frame -> draw(surface, frame.image, scale) },
        free = { it.image.flush() },
    )

/** A frame keeps its array, so the next write of the same size and alpha kind reuses it. */
private class JvmFrame(val buffer: PixelBuffer, val image: BufferedImage)

private fun copy(pixels: PixelBuffer, reuse: JvmFrame?): JvmFrame {
    // Premultiplied ints are the form that Java2D draws fastest. An opaque frame skips the alpha.
    val kind = if (pixels.alphaKind == AlphaKind.Opaque) AlphaKind.Opaque else AlphaKind.Premultiplied
    val target = reuse?.buffer?.takeIf { it.width == pixels.width && it.height == pixels.height && it.alphaKind == kind }
    if (target != null) {
        pixels.convertInto(target)
        return reuse
    }
    val buffer = PixelBuffer.ofInts(IntArray(pixels.width * pixels.height), pixels.width, pixels.height, kind)
    pixels.convertInto(buffer)
    return JvmFrame(buffer, buffer.asBufferedImage())
}

private fun draw(surface: Canvas, frame: BufferedImage, scale: FrameScale) {
    val g = surface.graphics as? Graphics2D ?: return
    try {
        // Graphics works in AWT units. The transform of the screen scales them to pixels.
        val w = surface.width
        val h = surface.height
        val place = placeFrame(frame.width, frame.height, w.toDouble(), h.toDouble(), scale)
        val x = place.left.roundToInt()
        val y = place.top.roundToInt()
        val dw = place.width.roundToInt()
        val dh = place.height.roundToInt()
        g.color = Color.BLACK
        // Only the bars, so the frame area does not flash black.
        if (x > 0) g.fillRect(0, 0, x, h)
        if (x + dw < w) g.fillRect(x + dw, 0, w - x - dw, h)
        if (y > 0) g.fillRect(0, 0, w, y)
        if (y + dh < h) g.fillRect(0, y + dh, w, h - y - dh)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        // The frame replaces what the canvas shows, so it needs no blend.
        g.composite = AlphaComposite.Src
        g.drawImage(frame, x, y, dw, dh, null)
    } finally {
        g.dispose()
    }
}
