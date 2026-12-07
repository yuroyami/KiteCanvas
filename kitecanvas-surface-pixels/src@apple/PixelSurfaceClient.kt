/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.pixels

import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.toCGImage
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.interpretObjCPointer
import platform.CoreGraphics.CGColorCreateSRGB
import platform.CoreGraphics.CGColorRelease
import platform.CoreGraphics.CGImageRef
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGImageRetain
import platform.Foundation.NSThread
import platform.QuartzCore.CALayer
import platform.QuartzCore.CATransaction
import platform.QuartzCore.kCAGravityResizeAspect
import platform.QuartzCore.kCAGravityResizeAspectFill
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Shows pixel frames on a `CALayer`, for example the layer of a `KiteSurfaceUIView` or a `KiteSurfaceNSView`.
 *
 * Set it as the client of a host made with `LayerKind.Plain`. The client sets the `contents` of the layer,
 * and a Metal layer does not show `contents`.
 * [write] copies a frame and shows it when the host has a surface.
 * A frame written with no surface stays, and it shows when the next surface is ready.
 * One thread at a time calls [write]. It can be any thread. A write off the main thread shows the frame
 * at the next turn of the main run loop.
 * Core Animation scales the frame, with the gravity that [scale] picks.
 * Call [close] to free the frames. After [close], [write] throws [IllegalStateException].
 */
@OptIn(ExperimentalForeignApi::class)
public class PixelSurfaceClient(
    /** How the frame scales to the surface. */
    public val scale: FrameScale = FrameScale.Fit,
) : SurfaceClient<CALayer> {

    private val store: FrameStore<CALayer, CGImageRef> = FrameStore(
        convert = { pixels, _ -> pixels.toCGImage(interpolate = true) },
        draw = ::drawFrame,
        free = ::CGImageRelease,
    )

    internal val draws: Int get() = store.draws

    /** Copies [pixels] and shows them. A later change to [pixels] does not show. */
    public fun write(pixels: PixelBuffer) {
        store.write(pixels)
    }

    /** Frees the frames. A second call does nothing. The layer keeps the last frame that it shows. */
    public fun close() {
        store.close()
    }

    override fun onSurfaceReady(surface: CALayer, widthPx: Int, heightPx: Int) {
        surface.contentsGravity = if (scale == FrameScale.Fit) kCAGravityResizeAspect else kCAGravityResizeAspectFill
        surface.masksToBounds = true
        // Black bars, as on the other platforms.
        val black = CGColorCreateSRGB(0.0, 0.0, 0.0, 1.0)
        surface.backgroundColor = black
        CGColorRelease(black)
        store.ready(surface)
    }

    override fun onSurfaceResized(surface: CALayer, widthPx: Int, heightPx: Int) {
        // Core Animation scales the contents again by itself.
    }

    override fun onSurfaceGone(surface: CALayer) {
        store.gone(surface)
        surface.contents = null
    }

    private fun drawFrame(surface: CALayer, frame: CGImageRef) {
        if (NSThread.isMainThread) {
            show(surface, frame)
            return
        }
        // The store can free the frame before the block runs, so the block holds its own reference.
        CGImageRetain(frame)
        dispatch_async(dispatch_get_main_queue()) {
            if (store.isCurrent(surface)) show(surface, frame)
            CGImageRelease(frame)
        }
    }

    private fun show(surface: CALayer, frame: CGImageRef) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        surface.contents = interpretObjCPointer<Any>(frame.rawValue)
        CATransaction.commit()
    }
}
