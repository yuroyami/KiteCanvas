/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * Code that draws into a native surface by itself, for example a video player or a 3D engine.
 *
 * A host view calls the three functions on the main thread of the platform.
 * [T] is the surface type of the host: an Android `Surface`, a `CALayer`, an AWT `Canvas`
 * or an `HTMLCanvasElement`.
 * All sizes are in physical pixels.
 */
public interface SurfaceClient<T> {

    /** The host made [surface], and the client can start to draw into it. */
    public fun onSurfaceReady(surface: T, widthPx: Int, heightPx: Int)

    /** The size of [surface] changed. */
    public fun onSurfaceResized(surface: T, widthPx: Int, heightPx: Int)

    /**
     * The host is about to destroy [surface].
     * Stop all drawing into [surface] before this function returns.
     */
    public fun onSurfaceGone(surface: T)
}
