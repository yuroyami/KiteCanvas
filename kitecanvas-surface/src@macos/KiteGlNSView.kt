/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.interpretObjCPointer
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSView
import platform.AppKit.NSViewHeightSizable
import platform.AppKit.NSViewWidthSizable
import platform.CoreGraphics.CGAffineTransformMakeScale
import platform.CoreGraphics.CGPointMake
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.CGRectZero
import platform.Foundation.NSSize
import platform.QuartzCore.CALayer
import platform.QuartzCore.CATransaction
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * An AppKit view that owns an OpenGL context and a render thread, and drives a [GlSurfaceClient].
 *
 * The context is an OpenGL 4.1 core context, or 3.2 core where 4.1 is missing. It has no window:
 * the client draws into [GlSurface.framebuffer], whose colour image is an IOSurface, and the view
 * shows each frame in a layer. Sizes are in pixels: the bounds times the backing scale.
 * The surface is ready while the view is in a window and its bounds are not empty, as in
 * [KiteSurfaceNSView].
 *
 * Native code of a client finds the GL functions with `dlsym` in
 * `/System/Library/Frameworks/OpenGL.framework/OpenGL`.
 * Use the view on the main thread only.
 */
@OptIn(ExperimentalForeignApi::class)
public class KiteGlNSView(
    /** The buffers that the client needs besides colour. */
    public val options: GlOptions = GlOptions(),
) : NSView(frame = CGRectZero.readValue()) {

    // The client of the inner view must not hold this view: AppKit holds the inner view, and Kotlin/Native
    // does not free a cycle that goes through an Objective-C object.
    private val host = KiteSurfaceNSView(LayerKind.Plain)

    /**
     * The client that draws with OpenGL. A new client while the surface is ready gives
     * [GlSurfaceClient.onContextGone] to the old client, and a new context to the new one.
     */
    public var client: GlSurfaceClient? = null
        set(value) {
            if (field === value) return
            field = value
            host.client = value?.let { IoSurfaceGlClient(it, options) }
        }

    init {
        host.autoresizingMask = NSViewWidthSizable or NSViewHeightSizable
        addSubview(host)
    }

    /** Resizes the view and the host view in it. */
    override fun setFrameSize(newSize: CValue<NSSize>) {
        super.setFrameSize(newSize)
        host.setFrame(bounds)
    }

    /** The layer that shows the frames. For tests. */
    internal val frameLayerForTest: CALayer? get() = (host.client as? IoSurfaceGlClient)?.frameLayer
}

/** Gives a [GlSurfaceClient] a context with no window, and shows its frames in a sublayer of the surface. */
@OptIn(ExperimentalForeignApi::class)
internal class IoSurfaceGlClient(private val client: GlSurfaceClient, private val options: GlOptions) : SurfaceClient {

    // GL rows go from the bottom up and IOSurface rows from the top down, so this layer flips its frames.
    val frameLayer = CALayer().apply { setAffineTransform(CGAffineTransformMakeScale(1.0, -1.0)) }
    private val loops = GlLoopOwner()

    override fun onSurfaceReady(surface: CALayer, size: SurfaceSize) {
        surface.addSublayer(frameLayer)
        place(surface)
        loops.ready(surface, size) {
            lateinit var loop: GlRenderLoop
            val backend = IoSurfaceGlBackend(options) { frame, onShown ->
                val image = interpretObjCPointer<Any>(frame.rawValue)
                dispatch_async(dispatch_get_main_queue()) {
                    // A frame of a loop that stopped comes too late.
                    if (loops.loop === loop) show(image)
                    onShown()
                }
            }
            GlRenderLoop(client, WorkerRenderThread("KiteGlNSView"), backend).also { loop = it }
        }
    }

    override fun onSurfaceResized(surface: CALayer, size: SurfaceSize) {
        place(surface)
        loops.resized(surface, size)
    }

    override fun onSurfaceGone(surface: CALayer) {
        try {
            loops.gone(surface)
        } finally {
            frameLayer.removeFromSuperlayer()
            frameLayer.contents = null
        }
    }

    private fun place(surface: CALayer) = withoutAnimation {
        surface.bounds.useContents {
            frameLayer.bounds = CGRectMake(0.0, 0.0, size.width, size.height)
            frameLayer.position = CGPointMake(size.width / 2, size.height / 2)
        }
        frameLayer.contentsScale = surface.contentsScale
    }

    private fun show(image: Any) = withoutAnimation { frameLayer.contents = image }

    private inline fun withoutAnimation(change: () -> Unit) {
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        change()
        CATransaction.commit()
    }
}
