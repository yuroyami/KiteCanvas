/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.readValue
import platform.CoreGraphics.CGRectZero
import platform.QuartzCore.CALayer
import platform.QuartzCore.CAMetalLayer
import platform.UIKit.UIView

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

    private val host = LayerHost(
        when (kind) {
            LayerKind.Plain -> CALayer()
            LayerKind.Metal -> CAMetalLayer()
        },
    )

    /**
     * The layer that the client gets, of the kind that [kind] picks. The view sizes it.
     * Read it to set what the client does not set, for example the `contentsGravity`.
     */
    public val surfaceLayer: CALayer get() = host.layer

    /**
     * The client that draws into the layer.
     * A new client while the surface is ready gives [SurfaceClient.onSurfaceGone] to the old
     * client, then [SurfaceClient.onSurfaceReady] to the new one.
     */
    public var client: SurfaceClient?
        get() = host.lifecycle.client
        set(value) {
            host.lifecycle.client = value
        }

    init {
        layer.addSublayer(surfaceLayer)
    }

    /** Sizes the layer to the bounds, then reports a ready or a resized surface. */
    override fun layoutSubviews() {
        super.layoutSubviews()
        host.update(this)
    }

    /** Reports a ready surface in a window, and a gone surface out of it. */
    override fun didMoveToWindow() {
        super.didMoveToWindow()
        host.update(this)
    }
}
