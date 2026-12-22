package consumer

import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.PixelLayout
import io.github.yuroyami.kitecanvas.surface.SurfaceClient
import io.github.yuroyami.kitecanvas.surface.compose.SurfaceOptions
import io.github.yuroyami.kitecanvas.surface.pixels.PixelSurfaceClient

/** kitecanvas-surface and kitecanvas-surface-pixels: common code makes a client for every platform. */
fun surfaceClient(): SurfaceClient =
    PixelSurfaceClient().apply { write(PixelBuffer.allocate(8, 8, PixelLayout.ArgbInt, AlphaKind.Opaque)) }

/** kitecanvas-surface-compose. */
fun surfaceOptions(): SurfaceOptions = SurfaceOptions.Default
