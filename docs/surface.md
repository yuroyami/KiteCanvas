# Native surfaces

Modules: `kitecanvas-surface` and `kitecanvas-surface-compose`. They are not published yet.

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

## Compose

`KiteSurface(client, modifier, kind)` in `kitecanvas-surface-compose` shows the host of the platform in Compose.
`client` is a `SurfaceClient<PlatformSurface>`. `PlatformSurface` is the surface type of the table above. In the browser it is a small class whose `canvas` property holds the `HTMLCanvasElement`.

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
- On the JVM, Compose content drawn over the surface does not show and gets no mouse input.
- On native macOS, Compose cannot host an AppKit view. `KiteSurface` keeps its layout size, draws nothing and prints
  the reason once. An AppKit app uses `KiteSurfaceNSView`.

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
