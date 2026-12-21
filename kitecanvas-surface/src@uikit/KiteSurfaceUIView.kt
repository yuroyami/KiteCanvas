/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectZero
import platform.CoreGraphics.CGSizeMake
import platform.QuartzCore.CALayer
import platform.QuartzCore.CAMetalLayer
import platform.QuartzCore.CATransaction
import platform.UIKit.UIView
import kotlin.math.roundToInt

/**
 * A UIKit view that hosts one Core Animation layer and reports its life cycle to a [client].
 *
 * The layer is a sublayer that fills the view. Its kind is [kind].
 * The surface is ready while the view is in a window and its bounds are not empty.
 * Sizes are in pixels: the bounds times the content scale factor of the view.
 * The view calls [SurfaceClient.onSurfaceGone] when it leaves its window.
 * Use the view on the main thread only.
 */
@OptIn(ExperimentalForeignApi::class)
public class KiteSurfaceUIView(
    /** The kind of layer that this view gives to its client. */
    public val kind: LayerKind = LayerKind.Metal,
) : UIView(frame = CGRectZero.readValue()) {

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
        layer.addSublayer(surfaceLayer)
    }

    /** Sizes the layer to the bounds, then reports a ready or a resized surface. */
    override fun layoutSubviews() {
        super.layoutSubviews()
        update()
    }

    /** Reports a ready surface in a window, and a gone surface out of it. */
    override fun didMoveToWindow() {
        super.didMoveToWindow()
        if (window == null) gone() else update()
    }

    private fun update() {
        val scale = contentScaleFactor
        val (w, h) = bounds.useContents { (size.width * scale).roundToInt() to (size.height * scale).roundToInt() }
        // No implicit animation, or the layer slides into place on each rotation.
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        surfaceLayer.frame = bounds
        surfaceLayer.contentsScale = scale
        (surfaceLayer as? CAMetalLayer)?.drawableSize = CGSizeMake(w.toDouble(), h.toDouble())
        CATransaction.commit()
        if (window == null || w <= 0 || h <= 0) return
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

    private fun gone() {
        if (!ready) return
        ready = false
        client?.onSurfaceGone(surfaceLayer)
    }
}
