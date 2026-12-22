/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.MediaQueryList
import org.w3c.dom.events.Event
import kotlin.math.roundToInt

/**
 * A browser host that makes a canvas inside [parent] and reports its life cycle to a [client].
 *
 * The canvas fills [parent]. Its size in pixels is its layout size times `devicePixelRatio`, so a CSS
 * transform of a parent does not change it.
 * The host reports a resized surface when the layout size or the pixel ratio changes.
 * The client picks its own context: 2D, WebGL or WebGPU. Each client gets a new canvas, because a canvas
 * keeps the kind of its first context.
 * The surface is ready while the layout size of the canvas is not empty.
 */
public class KiteSurfaceElement(
    /** The element that holds the canvas. */
    public val parent: HTMLElement,
) {
    private val lifecycle = SurfaceLifecycle()
    private var surface = PlatformSurface(newCanvas())
    private var stopObserver: () -> Unit = {}

    // True once a client could take a context of the canvas.
    private var hadClient = false
    private var disposed = false

    // The layout size in CSS pixels, and in device pixels where the browser tells it. 0 means unknown.
    private var cssWidth = 0.0
    private var cssHeight = 0.0
    private var deviceWidth = 0.0
    private var deviceHeight = 0.0

    private var ratioQuery: MediaQueryList? = null
    private val ratioListener: (Event) -> Unit = {
        ratioEvents++
        watchRatio()
        // The size in device pixels belongs to the old ratio. The observer reports the new one.
        deviceWidth = 0.0
        deviceHeight = 0.0
        update()
    }

    /** The media query that watches the pixel ratio now. For tests. */
    internal val currentRatioQuery: MediaQueryList?
        get() = ratioQuery

    /** How many ratio change events reached this host. For tests. */
    internal var ratioEvents: Int = 0
        private set

    /**
     * The client that draws into the canvas.
     * A new client while the surface is ready gives [SurfaceClient.onSurfaceGone] to the old
     * client, then [SurfaceClient.onSurfaceReady] with a new canvas to the new one.
     */
    public var client: SurfaceClient?
        get() = lifecycle.client
        set(value) {
            if (lifecycle.client === value) return
            if (value != null && hadClient && !disposed) {
                lifecycle.client = null
                stopObserver()
                val old = surface
                surface = PlatformSurface(newCanvas())
                parent.replaceChild(surface.canvas, old.canvas)
                observe()
                update()
            }
            if (value != null) hadClient = true
            lifecycle.client = value
        }

    init {
        parent.appendChild(surface.canvas)
        cssWidth = surface.canvas.clientWidth.toDouble()
        cssHeight = surface.canvas.clientHeight.toDouble()
        observe()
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
        val canvas = surface.canvas
        lifecycle.drop { canvas.remove() }
    }

    private fun newCanvas(): HTMLCanvasElement = (document.createElement("canvas") as HTMLCanvasElement).apply {
        style.display = "block"
        style.width = "100%"
        style.height = "100%"
    }

    private fun observe() {
        stopObserver = observeLayoutSize(surface.canvas) { width, height, widthPx, heightPx ->
            cssWidth = width
            cssHeight = height
            deviceWidth = widthPx
            deviceHeight = heightPx
            update()
        }
    }

    // A media query on the current ratio fires once when the ratio changes, so it is armed again.
    private fun watchRatio() {
        ratioQuery?.removeEventListener("change", ratioListener)
        if (disposed) return
        val query = window.matchMedia("(resolution: ${window.devicePixelRatio}dppx)")
        query.addEventListener("change", ratioListener)
        ratioQuery = query
    }

    private fun update() {
        if (disposed) return
        val ratio = window.devicePixelRatio
        val width = pixels(if (deviceWidth > 0) deviceWidth else cssWidth * ratio)
        val height = pixels(if (deviceHeight > 0) deviceHeight else cssHeight * ratio)
        val size = SurfaceSize.orNull(width, height, ratio.toFloat())
        if (size != null) {
            val canvas = surface.canvas
            if (canvas.width != width) canvas.width = width
            if (canvas.height != height) canvas.height = height
        }
        lifecycle.show(surface, size)
    }

    // The comparison is false for NaN too, so a missing ratio does not throw.
    private fun pixels(length: Double): Int = if (length >= 0.5) length.roundToInt() else 0
}

/**
 * Calls [onResize] when the layout size of [target] changes, with the size in CSS pixels, then in device pixels.
 * The device pixels are 0 where the browser does not tell them. Returns the function that stops it.
 */
private fun observeLayoutSize(target: HTMLElement, onResize: (Double, Double, Double, Double) -> Unit): () -> Unit = js(
    """{
        var observer = new ResizeObserver(function (entries) {
            var entry = entries[entries.length - 1];
            var device = entry.devicePixelContentBoxSize ? entry.devicePixelContentBoxSize[0] : null;
            onResize(entry.contentRect.width, entry.contentRect.height, device ? device.inlineSize : 0, device ? device.blockSize : 0);
        });
        try {
            observer.observe(target, { box: "device-pixel-content-box" });
        } catch (unsupported) {
            observer.observe(target);
        }
        return function () { observer.disconnect(); };
    }""",
)
