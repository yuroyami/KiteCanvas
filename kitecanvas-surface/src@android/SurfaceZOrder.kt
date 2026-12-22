/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * Where the surface of a [SurfaceKind.Overlay] host sits, compared with its window.
 * A [SurfaceKind.Texture] host is a normal view, so it takes [Behind] only.
 */
public enum class SurfaceZOrder {
    /** Behind the window. The window cuts a hole where the surface shows. */
    Behind,

    /** Above another surface that is behind the window, and still behind the window itself. */
    MediaOverlay,

    /** Above the window. Views of the window cannot draw over the surface. */
    OnTop,
}
