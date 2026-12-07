/* Copyright 2026 yuroyami. Apache License, Version 2.0 (see LICENSE). */

package io.github.yuroyami.kitecanvas.devicetest.surface

import android.os.Bundle
import android.view.Surface
import androidx.activity.ComponentActivity
import io.github.yuroyami.kitecanvas.surface.KiteSurfaceView
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.SurfaceKind

/** Shows one KiteSurfaceView with the shared [client]. A relaunch makes the view again by itself. */
class SurfaceTestActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(KiteSurfaceView(this, kind).also { it.client = client })
    }

    companion object {
        @Volatile var kind: SurfaceKind = SurfaceKind.Overlay
        @Volatile var client: SurfaceClient<Surface>? = null
    }
}
