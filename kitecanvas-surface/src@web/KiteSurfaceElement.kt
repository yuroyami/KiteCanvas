/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.browser.window
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.MediaQueryList
import org.w3c.dom.events.Event
import kotlin.math.roundToInt

/**
 * A browser host that makes one canvas inside [parent] and reports its life cycle to a [client].
 *
 * The canvas fills [parent]. Its size in pixels is its CSS size times `devicePixelRatio`.
 * The host reports a resized surface when the CSS size or the pixel ratio changes.
 * The client picks its own context: 2D, WebGL or WebGPU.
 * The surface is ready while the CSS size of the canvas is not empty.
 */
public class KiteSurfaceElement(
    /** The element that holds the canvas. */
    public val parent: HTMLElement,
) {
    private val canvas: HTMLCanvasElement = newCanvas()
    private var ready = false
    private var disposed = false
    private var widthPx = 0
    private var heightPx = 0
    private var ratioQuery: MediaQueryList? = null
    private val ratioListener: (Event) -> Unit = {
        ratioEvents++
        watchRatio()
        update()
    }

    /** The media query that watches the pixel ratio now. For tests. */
    internal val currentRatioQuery: MediaQueryList?
        get() = ratioQuery

    /** How many ratio change events reached this host. For tests. */
    internal var ratioEvents: Int = 0
        private set
    private val stopObserver: () -> Unit

    /**
     * The client that draws into the canvas.
     * A new client while the surface is ready gives [SurfaceClient.onSurfaceGone] to the old
     * client, then [SurfaceClient.onSurfaceReady] to the new one.
     */
    public var client: SurfaceClient<HTMLCanvasElement>? = null
        set(value) {
            val old = field
            if (old === value) return
            field = value
            if (ready) {
                old?.onSurfaceGone(canvas)
                value?.onSurfaceReady(canvas, widthPx, heightPx)
            }
        }

    init {
        canvas.style.display = "block"
        canvas.style.width = "100%"
        canvas.style.height = "100%"
        parent.appendChild(canvas)
        stopObserver = observeResize(canvas) { update() }
        watchRatio()
        update()
    }

    /** Reports a gone surface, removes the canvas and stops all reports. Safe to call twice. */
    public fun dispose() {
        if (disposed) return
        disposed = true
        stopObserver()
        ratioQuery?.removeEventListener("change", ratioListener)
        ratioQuery = null
        if (ready) {
            ready = false
            client?.onSurfaceGone(canvas)
        }
        canvas.remove()
    }

    // A media query on the current ratio fires once when the ratio changes, so it is armed again.
    private fun watchRatio() {
        ratioQuery?.removeEventListener("change", ratioListener)
        if (disposed) return
        val query = window.matchMedia("(resolution: ${window.devicePixelRatio}dppx)")
        query.addEventListener("change", ratioListener)
        ratioQuery = query
    }

    internal fun update() {
        if (disposed) return
        val ratio = window.devicePixelRatio
        val box = canvas.getBoundingClientRect()
        val width = box.width * ratio
        val height = box.height * ratio
        // The comparison is false for NaN too, so a missing ratio does not throw.
        if (!(width >= 0.5 && height >= 0.5)) return
        val w = width.roundToInt()
        val h = height.roundToInt()
        if (canvas.width != w) canvas.width = w
        if (canvas.height != h) canvas.height = h
        if (!ready) {
            ready = true
            widthPx = w
            heightPx = h
            client?.onSurfaceReady(canvas, w, h)
        } else if (w != widthPx || h != heightPx) {
            widthPx = w
            heightPx = h
            client?.onSurfaceResized(canvas, w, h)
        }
    }
}

/** Makes a detached canvas element. */
internal expect fun newCanvas(): HTMLCanvasElement

/** Calls [onResize] when the size of [target] changes. Returns the function that stops it. */
internal expect fun observeResize(target: HTMLElement, onResize: () -> Unit): () -> Unit
