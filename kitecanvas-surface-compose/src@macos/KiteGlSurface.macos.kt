/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.GlOptions
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient

/** Keeps its layout size and shows only the [overlay]. The [client] gets [GlSurfaceClient.onContextFailed] once. */
@Composable
public actual fun KiteGlSurface(
    client: GlSurfaceClient,
    modifier: Modifier,
    options: SurfaceOptions,
    glOptions: GlOptions,
    overlay: (@Composable () -> Unit)?,
) {
    LaunchedEffect(client) {
        client.onContextFailed(UnsupportedOperationException("KiteGlSurface has no host on native macOS, because Compose cannot host an AppKit view there. Use KiteGlNSView in an AppKit app."))
    }
    Box(modifier) {
        if (overlay != null) Box(Modifier.matchParentSize()) { overlay() }
    }
}

/** Always `false`: Compose cannot host an AppKit view on native macOS. */
public actual val hasGlSurface: Boolean get() = false
