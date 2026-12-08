/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient

/** Keeps its layout size and draws nothing. The first call prints the reason. */
@Composable
public actual fun KiteGlSurface(client: GlSurfaceClient, modifier: Modifier) {
    if (!saidWhy) {
        saidWhy = true
        println("KiteGlSurface: native macOS Compose cannot host an AppKit view, so KiteGlSurface draws nothing. Use KiteGlNSView in an AppKit app.")
    }
    Box(modifier)
}

// Read and written on the main thread only, where composition runs.
private var saidWhy = false
