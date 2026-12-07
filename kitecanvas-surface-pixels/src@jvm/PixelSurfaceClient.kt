/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.asBufferedImage
import io.github.yuroyami.kitecanvas.pixels.convertInto
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import java.awt.AlphaComposite
import java.awt.Canvas
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import kotlin.math.roundToInt

/**
 * Shows pixel frames on an AWT `Canvas`, for example a `KiteSurfaceCanvas`.
 *
 * Set it as the client of a host. [write] copies a frame and shows it when the host has a surface.
 * A frame written with no surface stays, and it shows when the next surface is ready.
 * One thread at a time calls [write]. It can be any thread.
 * The canvas does not draw the frame again after the window system clears it, for example after
 * another window covered it. The next [write] or resize draws it again.
 * Call [close] to free the frames. After [close], [write] throws [IllegalStateException].
 */
public class PixelSurfaceClient @JvmOverloads constructor(
    /** How the frame scales to the surface. */
    public val scale: FrameScale = FrameScale.Fit,
) : SurfaceClient<Canvas> {

    // A frame keeps its array, so the next write of the same size and alpha kind reuses it.
    private class JvmFrame(val buffer: PixelBuffer, val image: BufferedImage)

    private val store = FrameStore<Canvas, JvmFrame>(
        convert = ::copy,
        draw = { surface, frame -> drawFrame(surface, frame.image) },
        free = { it.image.flush() },
    )

    internal val draws: Int get() = store.draws

    /** Copies [pixels] and shows them. A later change to [pixels] does not show. */
    public fun write(pixels: PixelBuffer) {
        store.write(pixels)
    }

    /** Frees the frames. A second call does nothing. */
    public fun close() {
        store.close()
    }

    override fun onSurfaceReady(surface: Canvas, widthPx: Int, heightPx: Int): Unit = store.ready(surface)

    override fun onSurfaceResized(surface: Canvas, widthPx: Int, heightPx: Int): Unit = store.ready(surface)

    override fun onSurfaceGone(surface: Canvas): Unit = store.gone(surface)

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

    private fun drawFrame(surface: Canvas, frame: BufferedImage) {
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
}
