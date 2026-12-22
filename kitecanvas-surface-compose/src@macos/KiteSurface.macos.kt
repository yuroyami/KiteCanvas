/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.SurfaceClient

/** Keeps its layout size and shows only the [overlay]. The first call prints the reason. */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient,
    modifier: Modifier,
    options: SurfaceOptions,
    overlay: (@Composable () -> Unit)?,
) {
    if (!saidWhy) {
        saidWhy = true
        println("KiteSurface: native macOS Compose cannot host an AppKit view, so KiteSurface shows no surface. Use KiteSurfaceNSView in an AppKit app.")
    }
    Box(modifier) {
        if (overlay != null) Box(Modifier.matchParentSize()) { overlay() }
    }
}

// Read and written on the main thread only, where composition runs.
private var saidWhy = false
