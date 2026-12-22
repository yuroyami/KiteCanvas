/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

import org.w3c.dom.HTMLCanvasElement

/** Holds the canvas element of a browser surface. A host makes one for each canvas. */
public actual class PlatformSurface(
    /** The canvas that the client draws into, with a 2D, WebGL or WebGPU context. */
    public val canvas: HTMLCanvasElement,
)
