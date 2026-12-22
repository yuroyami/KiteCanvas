/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import java.awt.Canvas
import java.awt.Graphics
import java.awt.event.ComponentAdapter
import java.awt.event.ComponentEvent
import kotlin.math.ceil

/**
 * An AWT [Canvas] that tells its subclass about its native surface.
 *
 * Extend it for a component that draws by itself, for example a player view that keeps its renderer to
 * itself. Use [KiteSurfaceCanvas] for a component whose user picks the client.
 *
 * The surface is ready while the canvas is displayable and its size is not empty. Sizes are in physical
 * pixels: the component size times the scale of its graphics configuration, rounded as AWT rounds a window.
 * [onSurfaceGone] comes in [removeNotify], before the native window goes. The calls come on the AWT event
 * thread and never nest. Use the canvas on that thread only.
 *
 * The canvas is a heavyweight component: the native window system draws it above every
 * lightweight Swing component in the same window. A Swing popup, tooltip or overlay that
 * overlaps the canvas is hidden behind it.
 *
 * A subclass that overrides [paint], [update], [addNotify] or [removeNotify] calls the function
 * of this class too.
 */
public abstract class SurfaceCanvas : Canvas() {

    private val lifecycle = SurfaceLifecycle()

    /** The canvas has a native window of [size], and the subclass can start to draw into it. */
    protected abstract fun onSurfaceReady(size: SurfaceSize)

    /** The size or the scale of the native window changed. */
    protected abstract fun onSurfaceResized(size: SurfaceSize)

    /** The window system cleared the canvas, for example after another window covered it. Draw the newest picture again. */
    protected abstract fun onSurfaceRedrawNeeded()

    /** The native window is about to go. Stop all drawing into the canvas before this function returns. */
    protected abstract fun onSurfaceGone()

    init {
        lifecycle.client = object : SurfaceClient {
            override fun onSurfaceReady(surface: Canvas, size: SurfaceSize) = this@SurfaceCanvas.onSurfaceReady(size)
            override fun onSurfaceResized(surface: Canvas, size: SurfaceSize) = this@SurfaceCanvas.onSurfaceResized(size)
            override fun onSurfaceRedrawNeeded(surface: Canvas) = this@SurfaceCanvas.onSurfaceRedrawNeeded()
            override fun onSurfaceGone(surface: Canvas) = this@SurfaceCanvas.onSurfaceGone()
        }
        addComponentListener(object : ComponentAdapter() {
            override fun componentResized(e: ComponentEvent) = follow()
        })
        // A move to a screen with another scale changes the size in pixels only.
        addPropertyChangeListener("graphicsConfiguration") { follow() }
    }

    /** Paints without the clear of [Canvas.update]: the subclass owns the pixels of the canvas. */
    override fun update(g: Graphics) {
        paint(g)
    }

    /** Asks for a new picture. AWT has cleared the canvas by then. */
    override fun paint(g: Graphics) {
        lifecycle.redraw()
    }

    /** Makes the native window, then reports a ready surface when the size is not empty. */
    override fun addNotify() {
        super.addNotify()
        follow()
    }

    /** Reports a gone surface, then removes the native window. */
    override fun removeNotify() {
        try {
            lifecycle.drop()
        } finally {
            super.removeNotify()
        }
    }

    private fun follow() {
        if (!isDisplayable) return
        val transform = graphicsConfiguration?.defaultTransform
        val scaleX = transform?.scaleX ?: 1.0
        val scaleY = transform?.scaleY ?: 1.0
        lifecycle.show(this, SurfaceSize.orNull(windowPixels(width, scaleX), windowPixels(height, scaleY), scaleX.toFloat()))
    }
}

/** The pixels of a side of [length] AWT units. AWT rounds a half down when it sizes the native window. */
internal fun windowPixels(length: Int, scale: Double): Int = ceil(length * scale - 0.5).toInt()
