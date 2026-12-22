/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Immutable

/**
 * What a platform lets you choose about the native surface of [KiteSurface].
 *
 * Common code uses [Default]. Code of one platform makes its own:
 * - Android: the kind of view, the z order, opacity, protection from screenshots and the size of the buffers.
 * - iOS: the kind of layer.
 * - The other platforms have no options.
 */
@Immutable
public expect class SurfaceOptions {
    public companion object {
        /** The options that fit video: the fastest path that the platform has. */
        public val Default: SurfaceOptions
    }
}
