# Module kitecanvas-surface

Hosts a native video or GPU surface and tells the drawing code when it comes, changes size and goes.

The drawing code implements [SurfaceClient][io.github.yuroyami.kitecanvas.surface.SurfaceClient], or [GlSurfaceClient][io.github.yuroyami.kitecanvas.surface.GlSurfaceClient] for OpenGL. Each platform has a host
view for it.

# Package io.github.yuroyami.kitecanvas.surface

Start here:

- [SurfaceClient][io.github.yuroyami.kitecanvas.surface.SurfaceClient]: the calls that a client gets, with the surface and its [SurfaceSize][io.github.yuroyami.kitecanvas.surface.SurfaceSize].
- [GlSurfaceClient][io.github.yuroyami.kitecanvas.surface.GlSurfaceClient] and [GlSurface][io.github.yuroyami.kitecanvas.surface.GlSurface]: the same for a client that draws with OpenGL on a render thread.
- On Android: `KiteSurfaceView`, `EglGlClient` and `EglOffscreenGl`.
- On iOS and tvOS: `KiteSurfaceUIView` and `KiteGlUIView`.
- On macOS: `KiteSurfaceNSView` and `KiteGlNSView`.
- On the JVM: `KiteSurfaceCanvas`, `AwtGlClient` and `nativeWindowHandle`.
- In the browser: `KiteSurfaceElement`.
