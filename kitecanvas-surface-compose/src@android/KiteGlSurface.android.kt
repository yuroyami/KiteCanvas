/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.yuroyami.kitecanvas.surface.EglGlClient
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView

/** Hosts a [KiteSurfaceView] whose client is an [EglGlClient]. */
@Composable
public actual fun KiteGlSurface(client: GlSurfaceClient, modifier: Modifier) {
    val host = remember(client) { EglGlClient(client) }
    AndroidView(
        factory = { context -> KiteSurfaceView(context) },
        modifier = modifier,
        update = { view -> view.client = host },
        // Clearing the client stops the context before the view goes.
        onRelease = { view -> view.client = null },
    )
}
