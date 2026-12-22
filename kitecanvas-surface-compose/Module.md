# Module kitecanvas-surface-compose

Shows a KiteCanvas surface in Compose Multiplatform.

It hosts a `SurfaceClient` or a `GlSurfaceClient` of `kitecanvas-surface` in the host view of the platform.

# Package io.github.yuroyami.kitecanvas.surface.compose

Start here:

- [KiteSurface][io.github.yuroyami.kitecanvas.surface.compose.KiteSurface]: hosts a `SurfaceClient`, with Compose content over it.
- [KiteGlSurface][io.github.yuroyami.kitecanvas.surface.compose.KiteGlSurface]: hosts a `GlSurfaceClient`. [hasGlSurface][io.github.yuroyami.kitecanvas.surface.compose.hasGlSurface] says if the platform has OpenGL.
- [SurfaceOptions][io.github.yuroyami.kitecanvas.surface.compose.SurfaceOptions]: the options of the platform host.
- On Android, `GpuImage` shows OpenGL frames as a Compose painter. It is experimental.
