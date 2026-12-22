/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient

/** Hosts a [KiteSurfaceView]. A new [SurfaceOptions.kind] makes a new view. */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient,
    modifier: Modifier,
    options: SurfaceOptions,
    overlay: (@Composable () -> Unit)?,
) {
    SurfaceWithOverlay(modifier, overlay) { surfaceModifier ->
        key(options.kind) {
            AndroidView(
                factory = { context -> KiteSurfaceView(context, options.kind) },
                modifier = surfaceModifier,
                update = { view ->
                    // The options come first, so a new view makes its first surface with them.
                    options.applyTo(view)
                    view.client = client
                },
                // Clearing the client sends onSurfaceGone before the view goes.
                onRelease = { view -> view.client = null },
            )
        }
    }
}
