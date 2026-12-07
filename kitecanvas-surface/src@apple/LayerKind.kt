/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/** The kind of Core Animation layer that an Apple host gives to its client. */
public enum class LayerKind {
    /** A plain `CALayer`. The client sets its `contents`, for example to a `CGImage`. */
    Plain,

    /**
     * A `CAMetalLayer`. The client draws with Metal. The host keeps the `drawableSize` of the
     * layer at the size in pixels.
     */
    Metal,
}
