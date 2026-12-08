/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.AwtGlClient
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient

/** Hosts a [io.github.yuroyami.kitecanvas.surface.KiteSurfaceCanvas] whose client is an [AwtGlClient]. */
@Composable
public actual fun KiteGlSurface(client: GlSurfaceClient, modifier: Modifier) {
    val host = remember(client) { AwtGlClient(client) }
    KiteSurface(host, modifier)
}

/**
 * Hosts an OpenGL [client] and shows [overlay] over it, as the `KiteSurface` overload with an
 * `overlay` parameter does.
 */
@Composable
public fun KiteGlSurface(client: GlSurfaceClient, modifier: Modifier = Modifier, overlay: @Composable () -> Unit) {
    val host = remember(client) { AwtGlClient(client) }
    KiteSurface(host, modifier, overlay = overlay)
}
