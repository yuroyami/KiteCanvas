/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * Code that draws into a native surface by itself, for example a video player or a 3D engine.
 *
 * A host view, such as `KiteSurfaceView` on Android, makes every call on the main thread of the platform.
 * The calls never nest: a change that the client makes to its host inside a call takes effect after that
 * call returns. Each [onSurfaceReady] is followed by one [onSurfaceGone], also when the client throws.
 */
public interface SurfaceClient {

    /**
     * `true` for a client that draws with the 2D canvas of the platform, such as `Surface.lockCanvas`.
     *
     * Android can never give such a surface to OpenGL or to a video decoder. So `KiteSurfaceView` makes
     * a new surface for the next client. The other hosts do not read it.
     */
    public val drawsWithCanvas: Boolean get() = false

    /** The host made [surface], and the client can start to draw into it. */
    public fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize)

    /** The size or the scale of [surface] changed. */
    public fun onSurfaceResized(surface: PlatformSurface, size: SurfaceSize)

    /**
     * The system lost the picture of [surface], for example because another window covered it.
     * Draw the newest picture again. A client that draws all the time can ignore the call.
     */
    public fun onSurfaceRedrawNeeded(surface: PlatformSurface) {}

    /**
     * The host is about to destroy [surface].
     * Stop all drawing into [surface] before this function returns.
     */
    public fun onSurfaceGone(surface: PlatformSurface)
}
