/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.Canvas
import java.awt.Graphics
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import kotlin.math.roundToInt

/**
 * An AWT [Canvas] that reports its native surface to a [client].
 *
 * The surface is ready while the canvas is displayable and its size is not empty.
 * Sizes are in pixels: the component size times the scale of its graphics configuration.
 * The canvas calls [SurfaceClient.onSurfaceGone] in [removeNotify], before the peer goes, and
 * in [release].
 * Use the canvas on the AWT event thread only.
 *
 * The canvas is a heavyweight component: the native window system draws it above every
 * lightweight Swing component in the same window. A Swing popup, tooltip or overlay that
 * overlaps the canvas is hidden behind it.
 *
 * A subclass that overrides [paint], [update], [addNotify] or [removeNotify] calls the function
 * of this class too. A subclass can give [release] its own meaning, for example to drop what it
 * draws and keep the canvas for later use.
 */
public open class KiteSurfaceCanvas : Canvas() {

    private var ready = false
    private var released = false
    private var widthPx = 0
    private var heightPx = 0

    /**
     * The client that draws into the canvas.
     * A new client while the surface is ready gives [SurfaceClient.onSurfaceGone] to the old
     * client, then [SurfaceClient.onSurfaceReady] to the new one.
     */
    public var client: SurfaceClient<Canvas>? = null
        set(value) {
            val old = field
            if (old === value) return
            field = value
            if (ready) {
                old?.onSurfaceGone(this)
                value?.onSurfaceReady(this, widthPx, heightPx)
            }
        }

    /**
     * Runs on the event thread each time AWT paints the canvas. AWT has cleared the window by then,
     * so a client that draws only on request draws again here.
     */
    internal var onPaint: (() -> Unit)? = null

    /** Paints without the clear of [Canvas.update]: the client owns the pixels of the canvas. */
    override fun update(g: Graphics) {
        paint(g)
    }

    override fun paint(g: Graphics) {
        onPaint?.invoke()
    }

    init {
        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = update()
        })
        // A move to a screen with another scale changes the size in pixels only.
        addPropertyChangeListener("graphicsConfiguration") { update() }
    }

    /** Creates the peer and reports a ready surface when the size is not empty. */
    override fun addNotify() {
        super.addNotify()
        update()
    }

    /** Reports a gone surface, then removes the peer. */
    override fun removeNotify() {
        gone()
        super.removeNotify()
    }

    /**
     * Reports a gone surface and stops all reports for good.
     * Call it before you drop the canvas while it is still displayable.
     */
    public open fun release() {
        gone()
        released = true
    }

    private fun update() {
        if (released || !isDisplayable || width <= 0 || height <= 0) return
        val transform = graphicsConfiguration?.defaultTransform
        val w = (width * (transform?.scaleX ?: 1.0)).roundToInt()
        val h = (height * (transform?.scaleY ?: 1.0)).roundToInt()
        if (!ready) {
            ready = true
            widthPx = w
            heightPx = h
            client?.onSurfaceReady(this, w, h)
        } else if (w != widthPx || h != heightPx) {
            widthPx = w
            heightPx = h
            client?.onSurfaceResized(this, w, h)
        }
    }

    private fun gone() {
        if (!ready) return
        ready = false
        client?.onSurfaceGone(this)
    }
}
