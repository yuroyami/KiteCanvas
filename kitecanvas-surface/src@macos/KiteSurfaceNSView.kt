/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.CValue
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.AppKit.NSView
import platform.AppKit.NSWindow
import platform.AppKit.NSWindowWillCloseNotification
import platform.Foundation.NSNotificationCenter
import platform.darwin.NSObjectProtocol
import platform.CoreGraphics.CGRectZero
import platform.CoreGraphics.CGSizeMake
import platform.Foundation.NSSize
import platform.QuartzCore.CALayer
import platform.QuartzCore.CAMetalLayer
import platform.QuartzCore.CATransaction
import kotlin.math.roundToInt
import kotlin.experimental.ExperimentalNativeApi
import kotlin.native.ref.WeakReference

/**
 * An AppKit view that hosts one Core Animation layer and reports its life cycle to a [client].
 *
 * The view hosts its own layer, of the kind that [kind] selects. The client gets that layer.
 * Do not add subviews: AppKit does not draw the subviews of a view that hosts its layer.
 * The surface is ready while the view is in a window and its bounds are not empty.
 * Sizes are in pixels: the bounds times the backing scale of the window. A move to a screen
 * with another scale reports a resized surface.
 * The view calls [SurfaceClient.onSurfaceGone] when it leaves its window, and when its window
 * closes. After its window closes, the view reports a ready surface again only when it moves to a
 * window. A closed window that shows again does not give the surface back.
 * Use the view on the main thread only.
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalNativeApi::class)
public class KiteSurfaceNSView(
    /** The kind of layer that this view gives to its client. */
    public val kind: LayerKind = LayerKind.Metal,
) : NSView(frame = CGRectZero.readValue()) {

    /**
     * The layer that the client gets, of the kind that [kind] picks. The view sizes it.
     * Read it to set what the client does not set, for example the `contentsGravity`.
     */
    public val surfaceLayer: CALayer = when (kind) {
        LayerKind.Plain -> CALayer()
        LayerKind.Metal -> CAMetalLayer()
    }
    private var ready = false
    private var widthPx = 0
    private var heightPx = 0
    private var closeObserver: NSObjectProtocol? = null

    // A closed window can stay the window of the view, so the view remembers the close.
    private var windowClosed = false

    /**
     * The client that draws into the layer.
     * A new client while the surface is ready gives [SurfaceClient.onSurfaceGone] to the old
     * client, then [SurfaceClient.onSurfaceReady] to the new one.
     */
    public var client: SurfaceClient<CALayer>? = null
        set(value) {
            val old = field
            if (old === value) return
            field = value
            if (ready) {
                old?.onSurfaceGone(surfaceLayer)
                value?.onSurfaceReady(surfaceLayer, widthPx, heightPx)
            }
        }

    init {
        // Setting the layer before wantsLayer makes the view host this exact layer.
        layer = surfaceLayer
        wantsLayer = true
    }

    /** Resizes the view, then reports a ready or a resized surface. */
    override fun setFrameSize(newSize: CValue<NSSize>) {
        super.setFrameSize(newSize)
        update()
    }

    /** Watches the next window, so that a window that closes takes the surface with it. */
    override fun viewWillMoveToWindow(newWindow: NSWindow?) {
        super.viewWillMoveToWindow(newWindow)
        closeObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        windowClosed = false
        // The block holds the view weakly, so a registered observer cannot keep the view alive.
        val self = WeakReference(this)
        closeObserver = newWindow?.let {
            NSNotificationCenter.defaultCenter.addObserverForName(NSWindowWillCloseNotification, it, null) { _ ->
                self.get()?.windowWillClose()
            }
        }
    }

    /** Reports a ready surface in a window, and a gone surface out of it. */
    override fun viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        if (window == null) gone() else update()
    }

    /** Reports a resized surface when the backing scale changes. */
    override fun viewDidChangeBackingProperties() {
        super.viewDidChangeBackingProperties()
        update()
    }

    private fun update() {
        val scale = window?.backingScaleFactor ?: 1.0
        val (w, h) = bounds.useContents { (size.width * scale).roundToInt() to (size.height * scale).roundToInt() }
        // No implicit animation, or the layer slides into place on each resize.
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        surfaceLayer.contentsScale = scale
        (surfaceLayer as? CAMetalLayer)?.drawableSize = CGSizeMake(w.toDouble(), h.toDouble())
        CATransaction.commit()
        if (window == null || windowClosed || w <= 0 || h <= 0) return
        if (!ready) {
            ready = true
            widthPx = w
            heightPx = h
            client?.onSurfaceReady(surfaceLayer, w, h)
        } else if (w != widthPx || h != heightPx) {
            widthPx = w
            heightPx = h
            client?.onSurfaceResized(surfaceLayer, w, h)
        }
    }

    // The window is about to close: drop the surface and the observer, which would keep the view alive.
    private fun windowWillClose() {
        windowClosed = true
        gone()
        closeObserver?.let { NSNotificationCenter.defaultCenter.removeObserver(it) }
        closeObserver = null
    }

    /** True while the view watches its window for a close. For tests. */
    internal val watchesWindowClose: Boolean
        get() = closeObserver != null

    private fun gone() {
        if (!ready) return
        ready = false
        client?.onSurfaceGone(surfaceLayer)
    }
}
