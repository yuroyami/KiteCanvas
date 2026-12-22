# Changelog

## 0.4.0 - 2026-12-22

- A layer inside a knockout layer replaces the earlier paints by its shape. Its alpha and its mask now change the
  colour only, as ISO 32000-1, 11.4.6 asks. (#114)
- A stroked closed curve has no spike at its start any more. Points that differ by rounding count as one, and a full
  circle from `KitePath.Builder.arc` ends on its exact start. (#115)
- `RasterSurface.stroke` draws the dashes of a path of any length. It skips the dashes outside the surface, so the
  limit of 100,000 dashes is gone. A pattern shorter than half a pixel draws solid. (#116)
- A path with coordinates near the largest `Double` no longer throws, and an exception in a fill no longer marks the
  next paint. (#117)
- `KiteMatrix.invert` compares the determinant with the terms of the matrix, so a very small scale has an inverse.
  Gradients and elliptical strokes now draw at any scale. (#118)
- `pushClip` keeps the finite contours of a path that also has an infinite point. An infinite side of the `bounds`
  of a layer sets no limit there. (#119)
- `KitePath.Builder` starts a path with `MoveTo(0, 0)` when the first segment is not a move. A path without a first
  move starts at its own origin under every transform. (#120)
- `RasterSurface.clear` clears the current layer. Inside `capture` it used to clear the page. (#121)
- A gradient with stops gives each pixel its exact colour, so hard stops sit at their offset. `Spread.Pad` takes the
  outermost stop when two stops share an end. A paint prepares its colours once for all its fills. (#124)
- A layer that is not isolated keeps the pixels under it as its backdrop in every blend mode. `popLayer` takes them out
  again before the blend, as ISO 32000-1, 11.4.8 asks. Only `KiteBlendMode.Normal` did so before. (#122)
- A stroke of a tight curve has no spike in the middle of the curve any more. The `join` applies where two segments
  meet, and a turn inside one curve is round. (#123)
- Fills, clips and strokes are faster, with the same pixels. A path with many edges on one row takes time in proportion to the
  edges, a path outside the surface or the clip costs almost nothing, and whole runs of pixels fill at once.
  (#125, #126, #127)
- `pushClip` keeps no mask for a rectangle on whole pixels, and only the different rows for any other upright rectangle.
  `stroke` allocates no object for each segment. (#128, #129)
- `DepthScene` holds triangles, lines and points that hide each other by depth, and `RasterSurface.drawScene` draws them with
  smooth edges. (#112)
- `KitePath.transformed` and `KitePath.Builder.addPath` place a path under a matrix. `KitePath` copies its list, and it has no
  `copy` and no destructuring any more. (#130)
- `KiteColor` is the one colour type of the vector layer. A gradient takes a `GradientColors`, which is `Stops` or `Table` in
  place of `ColorTable`. `fill` and `stroke` take an `alpha`. Paints and colours have `equals`. (#131)
- The order is `fill(path, paint, transform, rule)`, `stroke(path, paint, style, transform)` and `pushClip(path, transform, rule)`,
  and `FillRule` replaces `evenOdd`. `StrokeStyle` has `copy` and `equals`. `StrokeFloor` holds the two limits in pixels. (#132)
- `PixelRect` is a box of whole pixels. `paintBounds` returns it, and `snapshot`, `capture` and `AlphaMask` take it. (#133)
- `RasterSurface(target)` draws into your own buffer. `asPixelBuffer` shares the pixels of a surface, and `toPixelBuffer` takes
  the alpha kind. (#134)
- `drawPixels` takes a transform from the pixels of the buffer, with row 0 at the top. A second `drawPixels` places a buffer at a
  pixel, with an alpha and a mask. `KiteMatrix.forUnitSquare` replaces `forPixels`. (#135)
- `RasterSurface.mark` and `restore` go back to earlier clips and layers. `popClip` and `popLayer` throw when nothing is
  open. (#136)
- `KiteBlendMode.Plus` adds colours. (#137)
- `KiteMatrix.translate` and `scale` are gone, because they ran in the other order than `concat`. (#138)
- Tests compare every blend mode with its formula, and joins, caps and curves with MuPDF. (#139)
- `PixelBuffer.allocate` makes a new clear buffer, and `PixelBuffer.asAlphaKind` reads the same array with another alpha
  kind. Every platform image has `readInto(target)`, which reads into a buffer of any layout and alpha kind. (#148)
- `BufferedImage` pixels in a colour space other than sRGB are converted. They were taken as sRGB. `asPixelBuffer` throws
  for such an image. (#140)
- `toPixelBuffer` keeps the bytes of a `TYPE_4BYTE_ABGR` or `TYPE_4BYTE_ABGR_PRE` image. It gives an `AbgrBytes` buffer, and
  a premultiplied image is no longer changed to straight alpha. `TYPE_3BYTE_BGR` images read faster. (#146)
- `toSkiaBitmap` takes a buffer with a row stride that is not a multiple of 4, and a part of a larger buffer no longer
  brings the whole array along. A bitmap over the size of one array throws `IllegalArgumentException`. (#141, #143)
- An empty buffer with a row stride converts to an empty buffer. It used to throw. (#142)
- The conversions run one tight loop per format, for every platform. On the JVM, a Full HD frame from straight to
  premultiplied ints takes less than half the time. (#144)
- On Android, `toAndroidBitmap` hands premultiplied ints over with no conversion. (#147)
- `LiveImage` has no fixed size: `LiveImage(opaque)` takes a frame of any size on each `write`. `write` can run on any
  thread, returns `false` after `close`, and gives each frame a tag. `draw` replaces `bitmap`, and hands out the frame with
  its tag. `withFrame` does the same for a shader input. (#149)
- The test kit has `TestPattern.formats`, `TestPattern.createShapes`, a `createPadded` that takes the offset and the padding,
  and `largestDifference`. (#150)
- The guide gives the time of one frame in a browser, where Skiko copies each byte on its own, and names `PixelSurfaceClient`
  as the fast way for frames larger than 640 x 360. (#145)
- `SurfaceClient` has no type parameter any more. Its functions take a `PlatformSurface` and a `SurfaceSize`, which holds the
  size in pixels and the scale of the display. A change of the scale alone is a resize. (#160)
- `SurfaceClient.onSurfaceRedrawNeeded` tells a client that the system cleared its surface. OpenGL and pixel clients draw
  their newest frame again. (#159)
- Every host uses one life cycle. A client that throws no longer keeps the surface, and a client can change the client of
  its host inside a call. (#156)
- `GlSurfaceClient.onContextGone(surface, isCurrent)` replaces `onContextLost`, and `onContextFailed(cause)` is new. The host
  makes a new context after a loss. (#153)
- A GL client on two surfaces keeps one context. The newest surface gets it, and late calls about the old one do
  nothing. (#152)
- `GlOptions` asks for a depth buffer and a stencil buffer. The macOS hosts no longer make a depth buffer that nobody asked
  for. (#172)
- On macOS, a GL client that asks for a frame in each draw follows the display. It used to draw without a limit. (#157)
- On a Mac, a desktop GL canvas shows its picture on the canvas in every layout. `MacLayerHost` keeps the layer of the caller
  in place too. (#151)
- The desktop GL code no longer replaces the X11 error handler of AWT, and it no longer leaves a dangling layer in
  the JDK. (#170)
- The native library goes to a cache folder and is unpacked once. It loads in a JDK that has not loaded `jawt` yet, and a
  library from another release gives an error that says so. (#171)
- `SurfaceCanvas` is an AWT canvas for a view that draws by itself. `KiteSurfaceCanvas` is final again and has no
  `release()`: set `client` to `null`. (#173)
- At a scale such as 150 percent, the size of a desktop surface follows the rule of AWT. It could be one pixel too
  large. (#176)
- On Android, a GL or decoder client gets a new surface after a client that draws with a canvas. (#154)
- On Android, the first frame after a resize has the new size. (#158)
- On Android, `zOrder`, `secure` and `setBufferSize` throw on a `SurfaceKind.Texture` view. They used to do nothing. (#175)
- `EglOffscreenGl.close` can run twice. The second call used to hang. (#155)
- `KiteGlUIView` makes no GL call when it appears or goes while the app is in the background. (#162)
- `KiteGlNSView` is freed when nothing holds it. (#165)
- The JVM and Android hosts print the stack of the render thread when the main thread waits for it for two seconds, and the
  KDoc of `GlSurfaceClient` says not to wait for the main thread. (#174)
- In a browser, each client gets a canvas of its own, and a CSS transform of a parent does not change the size of the
  surface. (#167, #168)
- `PixelSurfaceClient` is one class for all platforms, so common code can pass it to `KiteSurface`. On Apple platforms
  it works on a Metal layer too. (#161)
- On Apple platforms, `PixelSurfaceClient` keeps one waiting frame while the main thread is busy. (#164)
- `KiteSurface` and `KiteGlSurface` take one `SurfaceOptions` in place of the Android overloads. The `overlay` works on every
  platform. (#178)
- On the JVM, the overlay sees the composition locals of the caller, and a text field in it gets the keyboard. (#180)
- On iOS, Compose gets every touch over a hosted surface. (#169)
- `rememberGpuImage` and `rememberGpuImagePainter` replace `GpuImageView`, `newestFrame` and `ReleaseGpuImageFrames`. `GpuImage`
  needs `ExperimentalSurfaceApi`. (#179)
- A `GpuImage` keeps drawing inside a `Dialog` and a `Popup`. (#163)
- `GpuImage.close` and `resize` can run at the same time, a request before the context is ready gives a frame, and a wrong
  size leaves no thread behind. (#166)
- `SurfaceBinding` is gone. (#177)
- The guide has a page for paths and strokes, and the API site covers every module. (#181)

## 0.3.0 - 2026-12-21

- `KiteSurfaceView` takes a `zOrder` (`SurfaceZOrder`), `isSurfaceOpaque`, `secure`, and a fixed buffer size with
  `setBufferSize` and `clearBufferSize`. Its clip bounds also clip the `SurfaceView` inside it, which ignores the clip of
  its parent. An Android overload of `KiteSurface` takes `zOrder` and `isOpaque`.
- `KiteSurfaceUIView` and `KiteSurfaceNSView` show their layer as `surfaceLayer`, so a host can set what the client
  does not set, for example the `contentsGravity`.
- `KiteSurfaceCanvas` is open, so a player view can be the canvas itself.
- `kitecanvas-vector` is published, for 21 targets. (#111)
- `kitecanvas-vector` holds the 2D geometry that the vector layer draws with: `KiteMatrix`,
  `KitePath` with its `Builder`, `Bounds`, `KiteBlendMode`, `StrokeStyle` with `Cap` and `Join`,
  `KitePath.strokeOutline` and `strokePen`. `KitePath.Builder.arc` adds a circular arc as cubic curves. The module
  now builds for 21 targets, with the four Android Native targets. (#39)
- `RasterSurface` in `kitecanvas-vector` fills and strokes paths into pixels in plain Kotlin, with clips, layers
  (isolated, non-isolated and knockout), every blend mode, an `AlphaMask` per layer and `drawPixels`. `Paint` is a
  solid colour, a `LinearGradient` or a `RadialGradient` between two circles, with a `Spread` for each end.
  `KiteMatrix.forPixels` gives the transform that draws a buffer upright at its own size. (#40)
- `kitecanvas-vector` gives the same pixels on every target for drawings without arcs or round caps. Coverage
  now sums in `Double` instead of `Float`, which Kotlin/JS rounded differently, and lengths no longer come from the
  `hypot` of each platform. A set of scenes checks this on the JVM, JS, wasmJs, wasmWasi, macOS, Linux and
  Windows. (#41)
- `RasterSurface.paintBounds()` gives the box of device pixels that a paint can reach now. (#107)
- `RasterSurface.writePixels` writes a buffer into the current layer pixel for pixel, as the HTML canvas
  `putImageData` does: no transform, clip, alpha or blend mode applies. (#109)
- `RasterSurface.capture` paints its content into a separate buffer over a box and returns it, with the clips
  from before the call left out. Nothing reaches the layer under it. (#106)
- `LinearGradient` and `RadialGradient` take a `ColorTable` in place of stops: evenly spaced colours where a pixel
  takes the nearest entry, with no blend between entries. (#108)
- A fill no longer boxes the index of each edge to sort the edges.
- Below API 31, `GpuImage` now copies a new frame only after a draw took the last one, and posts no message per
  frame to the main thread. Before, a client that draws without pause kept the main thread busy all the time, so
  `ActivityScenario` and other code that waits for an idle main thread could wait for minutes. The client now draws no
  faster than Compose shows the frames. (#105)
- The build moves to the Kotlin Toolchain 0.15.0. The Wasm artifacts are `<artifact>-wasm-js` and
  `<artifact>-wasm-wasi` instead of `<artifact>-wasmjs` and `<artifact>-wasmwasi`. Gradle consumers find them
  through the module metadata. Only a direct dependency on the old artifact ID breaks.

## 0.2.2 - 2026-12-09

- `GpuImage.newestFrame(drawTimeMs)` gives the newest frame as an `ImageBitmap`, for a composable that draws the
  frames itself instead of `GpuImageView`. That composable calls the new `ReleaseGpuImageFrames(image)`, which frees
  each buffer once the UI renderer has finished the draws that showed it. (#102)
- `GpuImage.close()`, `EglGlClient.onSurfaceGone` and `EglOffscreenGl.close()` now wait for the client also on an
  interrupted thread, and keep the interrupt. Before, the wait threw `InterruptedException`. (#103)

## 0.2.1 - 2026-12-09

- `GpuImage.resize(widthPx, heightPx)` gives the frames a new size with the same OpenGL ES context. (#101)
- `GpuImage` now works below API 31: it copies each frame into a bitmap in CPU memory there. `GpuImage.staysOnGpu`
  says which path runs, and `GpuImage.isSupported()` now always returns `true`. (#101)
- From API 33, `GpuImage` waits for the GPU fence of each frame on its image thread, instead of a `glFinish` after
  each frame on the render thread. (#101)
- A new `GpuImageView` overload takes a `ContentScale` and a `FilterQuality`. (#101)
- `EglGlClient.onSurfaceReplaced` moves a context to another `Surface` with no new context. (#101)

## 0.2.0 - 2026-12-09

It publishes the surface layer: three modules that host a native video or GPU surface in a platform view or in
Compose, plus one JNI library for each desktop platform.

### Surface layer

- `kitecanvas-surface`: `SurfaceClient`, the contract of the drawing code, and `SurfaceBinding`. One host for each
  platform tells the client when its surface comes, changes size and goes:
  - Android: `KiteSurfaceView`.
  - iOS and tvOS: `KiteSurfaceUIView`.
  - macOS: `KiteSurfaceNSView`.
  - JVM: `KiteSurfaceCanvas`, with `nativeWindowHandle()` for a renderer that draws into a window by itself.
  - Browser: `KiteSurfaceElement`.
- OpenGL clients: `GlSurfaceClient` with a shared render loop. The hosts are `EglGlClient` and `EglOffscreenGl` on
  Android, `KiteGlUIView` on iOS and tvOS, `KiteGlNSView` on macOS and `AwtGlClient` on the JVM. `KiteGlUIView` stops
  all GL calls while the app is in the background.
- `kitecanvas-surface-compose`: the `KiteSurface` and `KiteGlSurface` composables. On the JVM, `KiteSurface` takes an
  `overlay` for Compose controls over the surface. On Android, `GpuImage` shows GPU frames in Compose with no copy to
  the CPU (API 31 and later).
- `kitecanvas-surface-pixels`: `PixelSurfaceClient`, a client that shows pixel frames, for example from a software
  video decoder.
- `kitecanvas-surface-natives-<platform>`: the JNI library that gives the native window handle on the JVM, for
  `linux-x64`, `linux-arm64`, `macos-x64`, `macos-arm64`, `windows-x64` and `windows-arm64`.

### Pixel layer

- `kitecanvas-pixels` and `kitecanvas-pixels-testkit` build for the four Android native targets.
- `LiveImage.write(fill)` hands the next frame buffer to the producer, so a frame needs no extra copy. Experimental.
- `LiveImage.close()` frees the platform bitmap. A writer that waits for the frame lock now blocks instead of spinning.
- Faster conversions: an opaque byte buffer goes to an Android `Bitmap` in one bulk copy, a Skia `Bitmap` fills in
  bands, and `ImageData` bytes move four at a time through the wasm memory.
- The JVM and Android reads check the pixel count of the image.

## 0.1.0 - 2026-12-06

The first release. It publishes the pixel layer: five modules that hand a pixel buffer to each platform and back.

- `kitecanvas-pixels`: `PixelBuffer`, the pixel buffer of KiteCanvas, with its `PixelLayout` and `AlphaKind`, and the conversions between layouts and alpha kinds. It hands a buffer to a JVM `BufferedImage`, an Android `Bitmap` and an Apple `CGImage`, and reads it back.
- `kitecanvas-pixels-testkit`: the test pattern and the pixel checks that the hand-off tests use, for tests in other libraries.
- `kitecanvas-pixels-skia`: the hand-off to a Skia `Bitmap` and `Image`, and back from a `Bitmap`.
- `kitecanvas-pixels-compose`: the hand-off to a Compose `ImageBitmap`, and back. `LiveImage` is an experimental Compose image that takes a new frame on each write.
- `kitecanvas-pixels-browser`: the experimental hand-off to a browser `ImageData`, and back, on JS and wasmJs.
- Each hand-off throws `IllegalArgumentException` for an image that it cannot read.
