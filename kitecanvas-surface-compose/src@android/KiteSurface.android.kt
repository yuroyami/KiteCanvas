/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import io.github.yuroyami.kitecanvas.surface.SurfaceZOrder

/** An Android `Surface`. */
public actual typealias PlatformSurface = Surface

/** Hosts a [KiteSurfaceView]. A new [kind] makes a new view. */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    modifier: Modifier,
    kind: SurfaceKind,
) {
    key(kind) {
        AndroidView(
            factory = { context -> KiteSurfaceView(context, kind) },
            modifier = modifier,
            update = { view -> view.client = client },
            // Clearing the client sends onSurfaceGone before the view goes.
            onRelease = { view -> view.client = null },
        )
    }
}

/**
 * Hosts a [KiteSurfaceView] with the Android options of [KiteSurfaceView.isSurfaceOpaque] and
 * [KiteSurfaceView.zOrder]. A new [kind] or [zOrder] makes a new view, because Android reads the
 * z-order only when it makes the surface.
 */
@Composable
public fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    zOrder: SurfaceZOrder,
    modifier: Modifier = Modifier,
    kind: SurfaceKind = SurfaceKind.Overlay,
    isOpaque: Boolean = true,
) {
    key(kind, zOrder) {
        AndroidView(
            factory = { context -> KiteSurfaceView(context, kind).also { it.zOrder = zOrder } },
            modifier = modifier,
            update = { view ->
                view.isSurfaceOpaque = isOpaque
                view.client = client
            },
            onRelease = { view -> view.client = null },
        )
    }
}
