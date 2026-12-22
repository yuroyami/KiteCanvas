/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Immutable
import androidx.compose.ui.unit.IntSize
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import io.github.yuroyami.kitecanvas.surface.SurfaceZOrder

/**
 * The options of the [KiteSurfaceView] that [KiteSurface] shows. A new [kind], [zOrder] or [secure] makes a new surface.
 *
 * @throws IllegalArgumentException for a [zOrder], [secure] or [bufferSize] on [SurfaceKind.Texture], which has no such option.
 */
@Immutable
public actual class SurfaceOptions(
    /** The kind of view that makes the surface. */
    public val kind: SurfaceKind = SurfaceKind.Overlay,
    /** Where the surface sits, compared with the window. In front of the window, it hides the overlay of [KiteSurface]. */
    public val zOrder: SurfaceZOrder = SurfaceZOrder.Behind,
    /** `false` for a surface with see-through pixels. */
    public val isOpaque: Boolean = true,
    /** `true` keeps the surface out of screenshots and screen recordings. */
    public val secure: Boolean = false,
    /** The size of the buffers in pixels, or null for the size of the view. The compositor scales them. */
    public val bufferSize: IntSize? = null,
) {
    init {
        require(kind == SurfaceKind.Overlay || (zOrder == SurfaceZOrder.Behind && !secure && bufferSize == null)) {
            "zOrder, secure and bufferSize work with SurfaceKind.Overlay only"
        }
        require(bufferSize == null || (bufferSize.width > 0 && bufferSize.height > 0)) { "The buffer size must be positive, not $bufferSize" }
    }

    internal fun applyTo(view: KiteSurfaceView) {
        view.zOrder = zOrder
        view.isSurfaceOpaque = isOpaque
        view.secure = secure
        if (bufferSize != null) view.setBufferSize(bufferSize.width, bufferSize.height) else view.clearBufferSize()
    }

    override fun equals(other: Any?): Boolean =
        other is SurfaceOptions && kind == other.kind && zOrder == other.zOrder && isOpaque == other.isOpaque &&
            secure == other.secure && bufferSize == other.bufferSize

    override fun hashCode(): Int =
        (((kind.hashCode() * 31 + zOrder.hashCode()) * 31 + isOpaque.hashCode()) * 31 + secure.hashCode()) * 31 + bufferSize.hashCode()

    override fun toString(): String =
        "SurfaceOptions(kind=$kind, zOrder=$zOrder, isOpaque=$isOpaque, secure=$secure, bufferSize=$bufferSize)"

    public actual companion object {
        /** An opaque overlay behind the window. */
        public actual val Default: SurfaceOptions = SurfaceOptions()
    }
}
