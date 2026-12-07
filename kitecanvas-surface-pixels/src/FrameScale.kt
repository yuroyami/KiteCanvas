/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

/** How a pixel client scales a frame to its surface. Both keep the aspect ratio of the frame. */
public enum class FrameScale {
    /** The whole frame shows. Black bars fill the rest of the surface. */
    Fit,

    /** The frame covers the whole surface. The parts outside the surface are cut off. */
    Fill,
}

/** Where a frame goes on a surface, in surface pixels. The rectangle can reach outside the surface. */
internal class FrameRect(val left: Double, val top: Double, val width: Double, val height: Double)

/** Places a [frameWidth] by [frameHeight] frame in the centre of a [surfaceWidth] by [surfaceHeight] surface. */
internal fun placeFrame(frameWidth: Int, frameHeight: Int, surfaceWidth: Double, surfaceHeight: Double, scale: FrameScale): FrameRect {
    val sx = surfaceWidth / frameWidth
    val sy = surfaceHeight / frameHeight
    val s = if (scale == FrameScale.Fit) minOf(sx, sy) else maxOf(sx, sy)
    val w = frameWidth * s
    val h = frameHeight * s
    return FrameRect((surfaceWidth - w) / 2, (surfaceHeight - h) / 2, w, h)
}
