/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.surface.compose

import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind

/** An Android `Surface`. */
public actual typealias PlatformSurface = Surface

/** Hosts a [KiteSurfaceView]. A new [kind] makes a new view. */
@Composable
public actual fun KiteSurface(
    client: SurfaceClient<PlatformSurface>,
    modifier: Modifier,
    kind: SurfaceKind,
) {
    key(kind) {
        AndroidView(
            factory = { context -> KiteSurfaceView(context, kind) },
            modifier = modifier,
            update = { view -> view.client = client },
            // Clearing the client sends onSurfaceGone before the view goes.
            onRelease = { view -> view.client = null },
        )
    }
}
