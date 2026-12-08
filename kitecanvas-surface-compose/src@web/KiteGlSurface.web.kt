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
        println("KiteGlSurface: the browser has no OpenGL host, so KiteGlSurface draws nothing. Use KiteSurface and a WebGL context on its canvas.")
    }
    Box(modifier)
}

// The browser runs composition on one thread.
private var saidWhy = false
