# Native surfaces

Modules: `kitecanvas-surface`, `kitecanvas-surface-compose` and `kitecanvas-surface-pixels`, published since 0.2.0.
The JVM native window handle also needs a `kitecanvas-surface-natives-<platform>` artifact, as
[Native window handle on the JVM](#native-window-handle-on-the-jvm) explains.

A video player or a 3D engine draws by itself into a native surface. The surface layer hosts that surface in a
platform view and tells the drawing code when the surface comes, changes size and goes.

## The client

The drawing code implements `SurfaceClient<T>`. `T` is the surface type of the host.

```kotlin
class Renderer : SurfaceClient<Surface> {
    override fun onSurfaceReady(surface: Surface, widthPx: Int, heightPx: Int) {
        // Start to draw into surface.
    }

    override fun onSurfaceResized(surface: Surface, widthPx: Int, heightPx: Int) {
        // Draw at the new size.
    }

    override fun onSurfaceGone(surface: Surface) {
        // Stop all drawing into surface before this function returns.
    }
}
```

- The host calls the three functions on the main thread of the platform.
- All sizes are in physical pixels.
- A client that draws on another thread stops that thread inside `onSurfaceGone`. The platform destroys the
  surface right after that function returns.
- A new client on a host with a ready surface makes the old client get `onSurfaceGone`, then the new client get
  `onSurfaceReady`.

## The hosts

| Platform | Host | Surface type | Ready while |
|---|---|---|---|
| Android | `KiteSurfaceView` | `android.view.Surface` | the platform has made the surface |
| iOS and tvOS | `KiteSurfaceUIView` | `CALayer` | the view is in a window and its bounds are not empty |
| macOS | `KiteSurfaceNSView` | `CALayer` | the view is in a window and its bounds are not empty |
| JVM | `KiteSurfaceCanvas` | `java.awt.Canvas` | the canvas is displayable and its size is not empty |
| Browser | `KiteSurfaceElement` | `HTMLCanvasElement` | the CSS size of the canvas is not empty |

### Android

`KiteSurfaceView(context, kind)` is a `FrameLayout`. `kind` picks the child view:

- `SurfaceKind.Overlay` uses a `SurfaceView`. The system compositor draws it, so it costs the least power. Alpha,
  clip and view animation do not apply to it.
- `SurfaceKind.Texture` uses a `TextureView`. It is a normal view, so alpha, clip and view animation apply. It costs
  one more GPU copy for each frame.
- After `onSurfaceGone` returns, the view releases the `Surface`. Keep no reference to it.

### iOS, tvOS and macOS

`KiteSurfaceUIView(kind)` and `KiteSurfaceNSView(kind)` give their client a Core Animation layer. `kind` picks the
layer:

- `LayerKind.Metal` gives a `CAMetalLayer`. The host keeps its `drawableSize` at the size in pixels.
- `LayerKind.Plain` gives a plain `CALayer`. The client sets its `contents`.

The size in pixels is the bounds times the scale of the screen. `KiteSurfaceNSView` reports a resized surface when
its window moves to a screen with another scale.

tvOS uses the same code as iOS. It is compiled, but no test runs on it.

### JVM

`KiteSurfaceCanvas` is an AWT `Canvas`. It reports a gone surface in `removeNotify` and in `release()`.

The canvas is a heavyweight component. The window system draws it above every lightweight Swing component in the
same window, so a popup, tooltip or overlay that overlaps the canvas is hidden.

### Browser

`KiteSurfaceElement(parent)` makes a canvas that fills `parent`. It sets the pixel size of the canvas to its CSS size
times `devicePixelRatio`, and it reports a resized surface when either one changes. `dispose()` reports a gone
surface and removes the canvas. The client picks its own context: 2D, WebGL or WebGPU.

### Native window handle on the JVM

A renderer that draws into a window by itself, for example mpv with its `wid` option, needs the native window of the
canvas. Get it in `onSurfaceReady`:

```kotlin
override fun onSurfaceReady(surface: Canvas, widthPx: Int, heightPx: Int) {
    when (val handle = surface.nativeWindowHandle()) {
        is NativeWindowHandle.Win32 -> player.setWindowId(handle.hwnd)
        is NativeWindowHandle.X11 -> player.setWindowId(handle.window)
        is NativeWindowHandle.MacLayerHost -> handle.setLayer(renderer.layerAddress)
    }
}
```

- On Windows the handle is the `HWND` of the canvas. On Linux it is the X11 window and the address of its `Display`.
- macOS gives no view for a canvas. AWT shows one `CALayer` of the client over the canvas and keeps it on the bounds of
  the canvas.
- A handle is valid from `onSurfaceReady` to `onSurfaceGone`. A canvas that gets a new native window reports gone, then
  ready, so get the handle again each time.
- The handle needs a JNI library. Add `kitecanvas-surface-natives-<platform>` for each system and CPU that the app ships
  on: `macos-arm64`, `macos-x64`, `linux-x64`, `linux-arm64`, `windows-x64` or `windows-arm64`. Without it, the call
  throws an `IllegalStateException` that names the artifact to add.
- An app that never calls `nativeWindowHandle` loads no native code.
- A headless JVM and the Wayland toolkit of the JDK have no window handle.

## OpenGL clients

A client that draws with OpenGL implements `GlSurfaceClient`. A GL host owns the context and a render thread, and it
makes every call on that thread with the context current.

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
    override fun onContextLost() = Unit
}
```

- The host calls `onDrawFrame` only after `requestFrame`. Requests before a draw give one draw. A request during a
  draw gives one more draw.
- Bind `surface.framebuffer` before each frame. It is not always 0. Its origin is its lower left corner on every host.
- Free every GL object in `onContextLost`. The context is still current there.

| Platform | Host | Context | GL functions for native code |
|---|---|---|---|
| macOS (AppKit) | `KiteGlNSView` | OpenGL 4.1 core, or 3.2 core | `dlsym` in `OpenGL.framework` |
| iOS and tvOS (UIKit) | `KiteGlUIView` | OpenGL ES 3.0 | `dlsym` in `OpenGLES.framework` |
| JVM on Linux | `AwtGlClient` on a `KiteSurfaceCanvas` | GLX on the X11 window | `glXGetProcAddressARB` in `libGL.so.1` |
| JVM on macOS | `AwtGlClient` on a `KiteSurfaceCanvas` | OpenGL 4.1 core, or 3.2 core | `dlsym` in `OpenGL.framework` |
| Android | `EglGlClient` on a `KiteSurfaceView` | OpenGL ES 3, or ES 2 | `eglGetProcAddress`, or `libGLESv2.so` |

- On macOS the context has no window. The client draws into an IOSurface, and the host shows each frame in a layer.
- The JVM host needs `kitecanvas-surface-natives-<platform>`. It has no context on Windows, on Wayland and on a
  headless JVM. Call `AwtGlClient.isSupported()` first, and use pixel frames where it returns `false`.
- `KiteGlUIView` stops every GL call when the app enters the background, because iOS ends an app that makes GL
  calls there. It draws one frame when the app comes back to the foreground.
- On Android, `EglOffscreenGl(client, widthPx, heightPx)` gives a client a context with no window. The client draws
  into an EGL pbuffer of that size. Call `close()` to free it.

## Compose

`KiteSurface(client, modifier, kind)` in `kitecanvas-surface-compose` shows the host of the platform in Compose.
`client` is a `SurfaceClient<PlatformSurface>`. `PlatformSurface` is the surface type of the table above.
In the browser it is a small class whose `canvas` property holds the `HTMLCanvasElement`.

```kotlin
@Composable
fun Video(renderer: SurfaceClient<PlatformSurface>) {
    KiteSurface(renderer, Modifier.fillMaxSize())
}
```

- When `KiteSurface` leaves the composition, the client gets `onSurfaceGone` before the view goes.
- `kind` applies on Android only.

Limits:

- The surface is not Compose content. Compose clip, alpha, rotation and shaders do not apply to it.
- On the JVM, Compose content drawn over the surface does not show and gets no mouse input. Use the overlay below.
- On native macOS, Compose cannot host an AppKit view. `KiteSurface` keeps its layout size, draws nothing and prints
  the reason once. An AppKit app uses `KiteSurfaceNSView`.

### Controls over the surface on the JVM

On the JVM, `KiteSurface` has an overload with an `overlay` composable, for example for the controls of a player:

```kotlin
KiteSurface(renderer, Modifier.fillMaxSize()) {
    PlayerControls()
}
```

- The overlay shows in a borderless, transparent window that the window of the canvas owns. Its transparent parts
  show the canvas, and its buttons get clicks.
- The overlay window follows the canvas when the canvas moves or changes size.
- On Linux, transparent windows need a compositor. Without one, the overlay covers the canvas.
- The overlay runs in a composition of its own. It does not see the composition locals of the caller, for example
  the theme, so provide them again inside the overlay.

### OpenGL clients in Compose

`KiteGlSurface(client, modifier)` hosts a `GlSurfaceClient` in Compose. It shows the GL host of the platform from
the table of OpenGL clients.

```kotlin
@Composable
fun Scene(renderer: GlSurfaceClient) {
    KiteGlSurface(renderer, Modifier.fillMaxSize())
}
```

- When `KiteGlSurface` leaves the composition, the client gets `onContextLost` before the view goes.
- The limits of `KiteSurface` apply. On the JVM it has the same `overlay` overload.
- Native macOS and the browser have no GL host. `KiteGlSurface` keeps its layout size, draws nothing and prints the
  reason once.

### GPU frames in Compose on Android

`GpuImage(widthPx, heightPx, client)` gives a `GlSurfaceClient` an OpenGL ES context and a ring of buffers.
`GpuImageView(image)` draws the newest frame as Compose content, so Compose clip, alpha and rotation apply to it.

```kotlin
val image = remember { GpuImage(1920, 1080, renderer) }
GpuImageView(image, Modifier.fillMaxSize())
```

- From API 31 the frames stay on the GPU. Below API 31 the image copies each frame into one bitmap in CPU memory.
  `image.staysOnGpu` says which path runs. The client code is the same for both.
- On the GPU path, a buffer is written again only after the GPU finished every frame that drew it. The frame metrics
  of the window give that proof, so the view must be in an activity window.
- From API 33 the image waits for the GPU fence of each frame on its own thread. Below API 33 the render thread
  calls `glFinish` after each frame.
- `image.resize(widthPx, heightPx)` gives the frames a new size with the same context. The client gets
  `onSurfaceResized`. The old frame stays on screen until a frame of the new size comes.
- `GpuImageView(image, modifier, contentScale, filterQuality)` scales the frame by a `ContentScale` and centres it.
  The two-argument form stretches the frame to the view.
- Call `close()` after the last composable that shows the image has left the composition.

To draw the frames in your own composable, call `image.newestFrame(drawTimeMs)` inside the draw, with the
`View.drawingTime` of that draw. Call `ReleaseGpuImageFrames(image)` in the same composable, so the buffers are freed
once the draws that showed them have finished.

```kotlin
val view = LocalView.current
ReleaseGpuImageFrames(image)
Canvas(Modifier.fillMaxSize()) {
    val frame = image.newestFrame(view.drawingTime) ?: return@Canvas
    drawImage(frame)
}
```

- Draw the frame in the same draw only, and do not keep it: its buffer is written again after that draw.
- Reading `newestFrame` in a draw makes the draw run again for each new frame.

## Pixel frames

`PixelSurfaceClient` in `kitecanvas-surface-pixels` is a client that shows pixel frames. Use it for code that renders
each frame into memory, for example a software video decoder. Each platform has a class of this name for its surface
type.

```kotlin
val frames = PixelSurfaceClient(FrameScale.Fit)
hostView.client = frames
// On any thread, one thread at a time:
frames.write(pixelBuffer)
```

- `write` copies the frame. A later change to the buffer does not show.
- A frame written with no surface stays. It shows when the next surface is ready.
- `FrameScale.Fit` shows the whole frame with black bars. `FrameScale.Fill` covers the surface and cuts off the rest.
- `close()` frees the frames. After it, `write` throws `IllegalStateException`.

Platform notes:

- Android draws with a hardware canvas from API 26, and with a software canvas below.
- On iOS, tvOS and macOS, make the host with `LayerKind.Plain`. A Metal layer does not show `contents`. A write off
  the main thread shows at the next turn of the main run loop.
- On the JVM, the canvas does not draw the frame again after the window system clears it. The next write or resize
  draws it again.
- In the browser, the client draws with the 2D context, so the canvas must not have another context.

This path costs CPU time for each frame.

## SurfaceBinding

`SurfaceBinding<Owner, Session>` keeps one session attached to one owner while a surface exists. A session is the
object that draws, for example a video renderer. The owner feeds it, for example a player.

```kotlin
val binding = SurfaceBinding<Player, Renderer>(
    createSession = { Renderer() },
    attach = { player, renderer -> player.attach(renderer) },
    detach = { player, renderer -> player.detach(renderer) },
    close = { renderer -> renderer.close() },
)
binding.setOwner(player)
// From the host callbacks:
binding.surfaceReady(surface)
binding.surfaceGone(surface)
```

The binding follows four rules:

1. When the surface goes, it closes and detaches the session before `surfaceGone` returns.
2. When the owner changes, it closes and detaches the old session before it creates the new one.
3. A repeated callback does nothing.
4. A callback about a surface that is not the current one does nothing.

The class is not thread-safe. Make every call on the main thread.
