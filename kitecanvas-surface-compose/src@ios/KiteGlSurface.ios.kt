/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import io.github.yuroyami.kitecanvas.surface.GlOptions
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient
import io.github.yuroyami.kitecanvas.surface.KiteGlUIView

/** Hosts a [KiteGlUIView]. New [glOptions] make a new view. */
@Composable
public actual fun KiteGlSurface(
    client: GlSurfaceClient,
    modifier: Modifier,
    options: SurfaceOptions,
    glOptions: GlOptions,
    overlay: (@Composable () -> Unit)?,
) {
    SurfaceWithOverlay(modifier, overlay) { surfaceModifier ->
        key(glOptions) {
            UIKitView(
                factory = { KiteGlUIView(glOptions) },
                modifier = surfaceModifier,
                update = { view -> view.client = client },
                // Clearing the client stops the context before the view goes.
                onRelease = { view -> view.client = null },
                properties = NoTouches,
            )
        }
    }
}

/** Always `true`: iOS has OpenGL ES 3. */
public actual val hasGlSurface: Boolean get() = true
