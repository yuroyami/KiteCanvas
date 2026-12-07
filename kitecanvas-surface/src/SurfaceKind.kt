/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface

/**
 * The kind of native surface that a host makes on Android. Other platforms ignore it.
 */
public enum class SurfaceKind {
    /**
     * A `SurfaceView`. The system compositor draws it, so it costs the least power.
     * It takes no alpha, no clip and no view animation.
     */
    Overlay,

    /**
     * A `TextureView`. It is a normal view, so alpha, clip and view animation apply to it.
     * It costs one more GPU copy for each frame.
     */
    Texture,
}
