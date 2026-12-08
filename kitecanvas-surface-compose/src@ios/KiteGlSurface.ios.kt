/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import io.github.yuroyami.kitecanvas.surface.KiteGlUIView

/** Hosts a [KiteGlUIView]. */
@Composable
public actual fun KiteGlSurface(client: GlSurfaceClient, modifier: Modifier) {
    UIKitView(
        factory = { KiteGlUIView() },
        modifier = modifier,
        update = { view -> view.client = client },
        // Clearing the client stops the context before the view goes.
        onRelease = { view -> view.client = null },
    )
}
