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
public class KiteGlNSView : NSView(frame = CGRectZero.readValue()) {

    private val host = KiteSurfaceNSView(LayerKind.Plain)

    // GL rows go from the bottom up and IOSurface rows from the top down, so this layer flips its frames.
    private val frameLayer = CALayer().apply { setAffineTransform(CGAffineTransformMakeScale(1.0, -1.0)) }
    private var loop: GlRenderLoop? = null
    private var hostLayer: CALayer? = null
    private var widthPx = 0
    private var heightPx = 0

    /**
     * The client that draws with OpenGL. A new client while the surface is ready gives
     * [GlSurfaceClient.onContextLost] to the old client, and a new context to the new one.
     */
    public var client: GlSurfaceClient? = null
        set(value) {
            if (field === value) return
            stopLoop()
            field = value
            if (hostLayer != null) startLoop()
        }

    init {
        host.autoresizingMask = NSViewWidthSizable or NSViewHeightSizable
        addSubview(host)
        host.client = object : SurfaceClient<CALayer> {
            override fun onSurfaceReady(surface: CALayer, widthPx: Int, heightPx: Int) {
                hostLayer = surface
                this@KiteGlNSView.widthPx = widthPx
                this@KiteGlNSView.heightPx = heightPx
                surface.addSublayer(frameLayer)
                placeFrameLayer()
                startLoop()
            }

            override fun onSurfaceResized(surface: CALayer, widthPx: Int, heightPx: Int) {
                this@KiteGlNSView.widthPx = widthPx
                this@KiteGlNSView.heightPx = heightPx
                placeFrameLayer()
                loop?.resize(widthPx, heightPx)
            }

            override fun onSurfaceGone(surface: CALayer) {
                stopLoop()
                frameLayer.removeFromSuperlayer()
                frameLayer.contents = null
                hostLayer = null
            }
        }
    }

    /** Resizes the view and the host view in it. */
    override fun setFrameSize(newSize: CValue<NSSize>) {
        super.setFrameSize(newSize)
        host.setFrame(bounds)
    }

    private fun placeFrameLayer() {
        val layer = hostLayer ?: return
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        layer.bounds.useContents {
            frameLayer.bounds = CGRectMake(0.0, 0.0, size.width, size.height)
            frameLayer.position = CGPointMake(size.width / 2, size.height / 2)
        }
        frameLayer.contentsScale = layer.contentsScale
        CATransaction.commit()
    }

    private fun startLoop() {
        val client = client ?: return
        val backend = IoSurfaceGlBackend { surface ->
            val image = interpretObjCPointer<Any>(surface.rawValue)
            dispatch_async(dispatch_get_main_queue()) {
                if (loop == null) return@dispatch_async
                CATransaction.begin()
                CATransaction.setDisableActions(true)
                frameLayer.contents = image
                CATransaction.commit()
            }
        }
        loop = GlRenderLoop(client, WorkerRenderThread("KiteGlNSView"), backend).also { it.start(widthPx, heightPx) }
    }

    private fun stopLoop() {
        loop?.stop()
        loop = null
    }

    /** The layer that shows the frames. For tests. */
    internal val frameLayerForTest: CALayer get() = frameLayer
}
