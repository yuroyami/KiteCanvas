/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceUIView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind
import platform.QuartzCore.CALayer

/** A `CALayer`. */
public actual typealias PlatformSurface = CALayer

/** Hosts a [KiteSurfaceUIView] with a metal layer. */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    modifier: Modifier,
    kind: SurfaceKind,
) {
    UIKitView(
        factory = { KiteSurfaceUIView() },
        modifier = modifier,
        update = { view -> view.client = client },
        // Clearing the client sends onSurfaceGone before the view goes.
        onRelease = { view -> view.client = null },
    )
}
