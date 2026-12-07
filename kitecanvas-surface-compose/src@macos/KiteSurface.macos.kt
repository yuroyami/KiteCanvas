/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind

/** A placeholder: native macOS Compose has no surface host, so no surface of this type exists. */
public actual class PlatformSurface private constructor()

/** Keeps its layout size and draws nothing. The first call prints the reason. */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    modifier: Modifier,
    kind: SurfaceKind,
) {
    if (!saidWhy) {
        saidWhy = true
        println("KiteSurface: native macOS Compose cannot host an AppKit view, so KiteSurface draws nothing. Use KiteSurfaceNSView in an AppKit app.")
    }
    Box(modifier)
}

// Read and written on the main thread only, where composition runs.
private var saidWhy = false
