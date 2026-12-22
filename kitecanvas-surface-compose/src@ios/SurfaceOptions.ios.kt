/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Immutable
import io.github.yuroyami.kitecanvas.surface.LayerKind

/** The options of the `KiteSurfaceUIView` that [KiteSurface] shows. `KiteGlSurface` ignores them. */
@Immutable
public actual class SurfaceOptions(
    /** The kind of layer that the client gets. A change makes a new view. */
    public val layer: LayerKind = LayerKind.Metal,
) {
    override fun equals(other: Any?): Boolean = other is SurfaceOptions && layer == other.layer

    override fun hashCode(): Int = layer.hashCode()

    override fun toString(): String = "SurfaceOptions(layer=$layer)"

    public actual companion object {
        /** A Metal layer. */
        public actual val Default: SurfaceOptions = SurfaceOptions()
    }
}
