# Native surfaces

Modules: `kitecanvas-surface`, `kitecanvas-surface-compose` and `kitecanvas-surface-pixels`, published since 0.2.0.
OpenGL on the JVM and the native window handle also need a `kitecanvas-surface-natives-<platform>` artifact, as
[Native window handle on the JVM](#native-window-handle-on-the-jvm) explains.

A video player or a 3D engine draws by itself into a native surface. The surface layer hosts that surface in a
platform view and tells the drawing code when the surface comes, changes size and goes.

## The client

The drawing code implements `SurfaceClient`. The functions get a `PlatformSurface`, which is the surface type of the
platform, and a `SurfaceSize`.

```kotlin
class Renderer : SurfaceClient {
    override fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize) {
        // Start to draw into surface.
    }

    override fun onSurfaceResized(surface: PlatformSurface, size: SurfaceSize) {
        // Draw at the new size.
    }

    override fun onSurfaceRedrawNeeded(surface: PlatformSurface) {
        // The system cleared the surface. Draw the newest frame again.
    }

    override fun onSurfaceGone(surface: PlatformSurface) {
        // Stop all drawing into surface before this function returns.
    }
}
```

- The host calls the functions on the main thread of the platform.
- `size.widthPx` and `size.heightPx` are in physical pixels. `size.scale` is the number of pixels in one layout unit,
  for example 2 on a Retina display. A change of the scale alone is a resize too.
- `onSurfaceRedrawNeeded` does nothing by default. A client that draws only when something changes must implement it.
- A client that draws on another thread stops that thread inside `onSurfaceGone`. The platform destroys the
  surface right after that function returns.
- A new client on a host with a ready surface makes the old client get `onSurfaceGone`, then the new client get
  `onSurfaceReady`. A client can change the client of its host inside a call.
- When a client throws, the host still frees the surface and throws the error after that.
- A client that draws with a canvas of the platform, not with a GPU, returns `true` from `drawsWithCanvas`. Android
  needs to know, because it never gives such a surface to OpenGL.

## The hosts

| Platform | Host | `PlatformSurface` | Ready while |
|---|---|---|---|
| Android | `KiteSurfaceView` | `android.view.Surface` | the platform has made the surface |
| iOS and tvOS | `KiteSurfaceUIView` | `CALayer` | the view is in a window and its bounds are not empty |
| macOS | `KiteSurfaceNSView` | `CALayer` | the view is in a window and its bounds are not empty |
| JVM | `KiteSurfaceCanvas` | `java.awt.Canvas` | the canvas is displayable and its size is not empty |
| Browser | `KiteSurfaceElement` | a class whose `canvas` holds the `HTMLCanvasElement` | the layout size of the canvas is not empty |

### Android

`KiteSurfaceView(context, kind)` is a `FrameLayout`. `kind` picks the child view:

- `SurfaceKind.Overlay` uses a `SurfaceView`. The system compositor draws it, so it costs the least power. Alpha
  and view animation do not apply to it. `zOrder`, `secure` and `setBufferSize` work with this kind only, and they
  throw on the other.
- `SurfaceKind.Texture` uses a `TextureView`. It is a normal view, so alpha, clip and view animation apply. It costs
  one more GPU copy for each frame.
- After `onSurfaceGone` returns, the view releases the `Surface`. Keep no reference to it.
- A client that uses OpenGL or a decoder after a client that drew with a canvas gets a new surface.

### iOS, tvOS and macOS

`KiteSurfaceUIView(kind)` and `KiteSurfaceNSView(kind)` give their client a Core Animation layer. `kind` picks the
layer:

- `LayerKind.Metal` gives a `CAMetalLayer`. The host keeps its `drawableSize` at the size in pixels.
- `LayerKind.Plain` gives a plain `CALayer`. The client sets its `contents`.

The size in pixels is the bounds times the scale of the screen. `KiteSurfaceNSView` reports a resized surface when
its window moves to a screen with another scale.

tvOS uses the same code as iOS. It is compiled, but no test runs on it.

### JVM

`KiteSurfaceCanvas` is an AWT `Canvas`. It reports a gone surface when it leaves its window. To take the surface from
the client earlier, set `client` to `null`.

- The canvas is a heavyweight component. The window system draws it above every lightweight Swing component in the
  same window, so a popup, tooltip or overlay that overlaps the canvas is hidden.
- A paint of the window system clears the canvas. The client then gets `onSurfaceRedrawNeeded`.
- A view that is a canvas itself, for example a player view, extends `SurfaceCanvas` and overrides its protected
  functions. It then has no public client.

### Browser

`KiteSurfaceElement(parent)` makes a canvas that fills `parent`. It sets the pixel size of the canvas to its layout size
in device pixels, and it reports a resized surface when the size or the pixel ratio changes. A CSS transform of a parent
does not change the size. `dispose()` reports a gone surface and removes the canvas.

The client picks its own context: 2D, WebGL or WebGPU. A canvas keeps its first kind of context for life, so each new
client gets a new canvas.

### Native window handle on the JVM

A renderer that draws into a window by itself, for example mpv with its `wid` option, needs the native window of the
canvas. Get it in `onSurfaceReady`:

```kotlin
override fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize) {
    when (val handle = surface.nativeWindowHandle()) {
        is NativeWindowHandle.Win32 -> player.setWindowId(handle.hwnd)
        is NativeWindowHandle.X11 -> player.setWindowId(handle.window)
        is NativeWindowHandle.MacLayerHost -> handle.setLayer(renderer.layerAddress)
    }
}
```

- On Windows the handle is the `HWND` of the canvas. On Linux it is the X11 window and the address of its `Display`.
- macOS gives no view for a canvas. AWT shows one `CALayer` of the client over the canvas. From `setLayer` to
  `removeLayer`, the handle keeps the layer on the canvas when the canvas moves or changes its size.
- A handle is valid from `onSurfaceReady` to `onSurfaceGone`. A canvas that gets a new native window reports gone, then
  ready, so get the handle again each time.
- The handle needs a JNI library. Add `kitecanvas-surface-natives-<platform>` for each system and CPU that the app ships
  on: `macos-arm64`, `macos-x64`, `linux-x64`, `linux-arm64`, `windows-x64` or `windows-arm64`. Without it, the call
  throws an `IllegalStateException` that names the artifact to add.
- An app that never calls `nativeWindowHandle` and uses no OpenGL client loads no native code.
- The library is unpacked once into a cache folder of the user, and every start uses that file.
  Without a cache folder that works, each start unpacks it into the temporary folder.
- A headless JVM and the Wayland toolkit of the JDK have no window handle.

## OpenGL clients

A client that draws with OpenGL implements `GlSurfaceClient`. A GL host owns the context and a render thread, and it
makes the calls on that thread with the context current.

```kotlin
class Clear : GlSurfaceClient {
    override fun onContextReady(surface: GlSurface) = surface.requestFrame()
    override fun onSurfaceResized(surface: GlSurface) = surface.requestFrame()
    override fun onDrawFrame(surface: GlSurface): Boolean {
        glBindFramebuffer(GL_FRAMEBUFFER, surface.framebuffer)
        glViewport(0, 0, surface.widthPx, surface.heightPx)
        glClear(GL_COLOR_BUFFER_BIT)
        return true
    }
    override fun onContextGone(surface: GlSurface, isCurrent: Boolean) {
        if (isCurrent) deleteMyTextures()
    }
    override fun onContextFailed(cause: Throwable) = showPixelFramesInstead()
}
```

- The host calls `onDrawFrame` only after `requestFrame`. Requests before a draw give one draw. A request during a
  draw gives one more draw, at the pace of the display.
- Bind `surface.framebuffer` before each frame. It is not always 0. Its origin is its lower left corner on every host.
- Free every GL object in `onContextGone` while `isCurrent` is `true`. When it is `false`, the context is lost or the
  app is in the background, so make no GL call and only forget the objects.
- `onContextFailed` says that the context could not start or got lost. After a loss, the host makes a new context and
  calls `onContextReady` again. It gives up when the new context fails before it shows a frame.
- **Warning:** never wait for the main thread inside a call. The main thread waits for the render thread when the
  surface goes, so the app would hang. The JVM and Android hosts print the stack of the render thread after two seconds.
- One client draws on one surface. When a second host gets the same client, the first context stops.

The framebuffer has colour only. Ask for more with `GlOptions`:

```kotlin
val host = EglGlClient(renderer, GlOptions(depthBits = 24, stencilBits = 8))
```

`GlSurface.depthBits` and `stencilBits` say what the context has.

| Platform | Host | Context | GL functions for native code |
|---|---|---|---|
| macOS (AppKit) | `KiteGlNSView(options)` | OpenGL 4.1 core, or 3.2 core | `dlsym` in `OpenGL.framework` |
| iOS and tvOS (UIKit) | `KiteGlUIView(options)` | OpenGL ES 3.0 | `dlsym` in `OpenGLES.framework` |
| JVM on Linux | `AwtGlClient(client, options)` on a `KiteSurfaceCanvas` | GLX on the X11 window | `glXGetProcAddressARB` in `libGL.so.1` |
| JVM on macOS | `AwtGlClient(client, options)` on a `KiteSurfaceCanvas` | OpenGL 4.1 core, or 3.2 core | `dlsym` in `OpenGL.framework` |
| Android | `EglGlClient(client, options)` on a `KiteSurfaceView` | OpenGL ES 3, or ES 2 | `eglGetProcAddress`, or `libGLESv2.so` |

- On macOS the context has no window. The client draws into an IOSurface, and the host shows each frame in a layer.
- The JVM host needs `kitecanvas-surface-natives-<platform>`. It has no context on Windows, on Wayland and on a
  headless JVM. `AwtGlClient.isSupported()` returns `false` there, so use pixel frames.
- `KiteGlUIView` stops every GL call when the app enters the background, because iOS ends an app that makes GL
  calls there. It draws one frame when the app comes back to the foreground.
- On Android, `EglOffscreenGl(client, widthPx, heightPx)` gives a client a context with no window. The client draws
  into an EGL pbuffer of that size. Call `close()` to free it.

## Compose

`KiteSurface(client, modifier, options, overlay)` in `kitecanvas-surface-compose` shows the host of the platform in
Compose.

```kotlin
@Composable
fun Video(renderer: SurfaceClient) {
    KiteSurface(renderer, Modifier.fillMaxSize()) {
        PlayerControls()
    }
}
```

When `KiteSurface` leaves the composition, the client gets `onSurfaceGone` before the view goes.

`options` is a `SurfaceOptions`. Common code uses `SurfaceOptions.Default`. Platform code makes its own:

- Android: `SurfaceOptions(kind, zOrder, isOpaque, secure, bufferSize)`.
- iOS: `SurfaceOptions(layer = LayerKind.Plain)`.
- The other platforms have no options.

Limits:

- The surface is not Compose content. Compose clip, alpha, rotation and shaders do not apply to it.
- On the JVM and in the browser, Compose content drawn over the surface does not show. Use the `overlay`.
- On native macOS, Compose cannot host an AppKit view. `KiteSurface` keeps its layout size, shows only the overlay and
  prints the reason once. An AppKit app uses `KiteSurfaceNSView`.

### Controls over the surface

The `overlay` composable has the size of the surface and works on every platform. It sees the composition locals of the
caller, for example the theme.

- On Android and iOS it is normal Compose content on top of the view.
- In the browser the surface goes behind the canvas of Compose, and Compose keeps its area clear.
- On the JVM the overlay shows in a borderless, transparent window that the window of the canvas owns. The window
  follows the canvas and cannot draw outside of it. It takes the keyboard only while a text field in it has the focus.
- On Linux, transparent windows need a compositor. Without one, the overlay covers the canvas.

### OpenGL clients in Compose

`KiteGlSurface(client, modifier, options, glOptions, overlay)` hosts a `GlSurfaceClient` in Compose. It shows the GL host
of the platform from the table of OpenGL clients.

```kotlin
@Composable
fun Scene(renderer: GlSurfaceClient) {
    KiteGlSurface(renderer, Modifier.fillMaxSize(), glOptions = GlOptions(depthBits = 24))
}
```

- When `KiteGlSurface` leaves the composition, the client gets `onContextGone` before the view goes.
- The limits of `KiteSurface` apply.
- Native macOS and the browser have no GL host. `hasGlSurface` is `false` there, and the client gets one call of
  `onContextFailed`.

### GPU frames in Compose on Android

`GpuImage` gives a `GlSurfaceClient` an OpenGL ES context and a ring of buffers. A painter draws the newest frame as
Compose content, so Compose clip, alpha, rotation and colour filters apply to it. The API is experimental: opt in to
`ExperimentalSurfaceApi`.

```kotlin
val image = rememberGpuImage(1920, 1080, renderer)
Image(rememberGpuImagePainter(image), contentDescription = null, Modifier.fillMaxSize())
```

- `rememberGpuImage` closes the image when the composable leaves the composition. A new size keeps the context, and the
  client gets `onSurfaceResized`. The old frame stays on screen until a frame of the new size comes.
- Outside of Compose, make a `GpuImage(widthPx, heightPx, client)`, call `resize` for a new size, and call `close()` after
  the last composable that shows it has left the composition.
- From API 31 the frames stay on the GPU. Below API 31 the image copies each frame into one bitmap in CPU memory.
  `image.staysOnGpu` says which path runs. The client code is the same for both.
- On the GPU path, a buffer is written again only after the GPU finished every frame that drew it. The frame metrics
  of the window give that proof, for an activity and for a `Dialog`. The window of a `Popup` has no frame metrics, so
  the painter copies each frame there, which is slower.
- From API 33 the image waits for the GPU fence of each frame on its own thread. Below API 33 the render thread
  calls `glFinish` after each frame.

## Pixel frames

`PixelSurfaceClient` in `kitecanvas-surface-pixels` is a client that shows pixel frames. Use it for code that renders
each frame into memory, for example a software video decoder. It is one class for all platforms, so common code can
pass it to `KiteSurface`.

```kotlin
val frames = PixelSurfaceClient(FrameScale.Fit)
hostView.client = frames
// On any thread, one thread at a time:
frames.write(pixelBuffer)
```

- `write` copies the frame. A later change to the buffer does not show.
- A frame written with no surface stays. It shows when the next surface is ready. The client also draws it again when the
  system clears the surface.
- `FrameScale.Fit` shows the whole frame with black bars. `FrameScale.Fill` covers the surface and cuts off the rest.
- `close()` frees the frames. After it, `write` throws `IllegalStateException`.

Platform notes:

- Android draws with a hardware canvas from API 26, and with a software canvas below.
- On iOS, tvOS and macOS, the frames show in a layer of their own inside the layer of the host, so both kinds of layer
  work. A write off the main thread shows at the next turn of the main run loop. When the main thread is busy, only the
  newest frame shows.
- In the browser, the client draws with the 2D context.

This path costs CPU time for each frame.
