/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import io.github.yuroyami.kitecanvas.surface.EglGlClient
import io.github.yuroyami.kitecanvas.surface.GlOptions
import io.github.yuroyami.kitecanvas.surface.GlSurfaceClient

/** Hosts a [io.github.yuroyami.kitecanvas.surface.KiteSurfaceView] whose client is an [EglGlClient]. */
@Composable
public actual fun KiteGlSurface(
    client: GlSurfaceClient,
    modifier: Modifier,
    options: SurfaceOptions,
    glOptions: GlOptions,
    overlay: (@Composable () -> Unit)?,
) {
    KiteSurface(remember(client, glOptions) { EglGlClient(client, glOptions) }, modifier, options, overlay)
}

/** Always `true`: every Android device has OpenGL ES. */
public actual val hasGlSurface: Boolean get() = true
