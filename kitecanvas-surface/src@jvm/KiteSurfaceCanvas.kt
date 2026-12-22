/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * A [SurfaceCanvas] that gives its native surface to a [client].
 *
 * Set [client] to `null` before you drop the canvas while it is still displayable: the client then gets
 * [SurfaceClient.onSurfaceGone] at once. Use the canvas on the AWT event thread only.
 */
public class KiteSurfaceCanvas : SurfaceCanvas() {

    private val forClient = SurfaceLifecycle()

    /**
     * The client that draws into the canvas.
     * A new client while the surface is ready gives [SurfaceClient.onSurfaceGone] to the old
     * client, then [SurfaceClient.onSurfaceReady] to the new one.
     */
    public var client: SurfaceClient? by forClient::client

    override fun onSurfaceReady(size: SurfaceSize): Unit = forClient.show(this, size)

    override fun onSurfaceResized(size: SurfaceSize): Unit = forClient.show(this, size)

    override fun onSurfaceRedrawNeeded(): Unit = forClient.redraw()

    override fun onSurfaceGone(): Unit = forClient.drop()
}
