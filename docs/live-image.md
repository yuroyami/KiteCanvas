# LiveImage

Module: `kitecanvas-pixels-compose`.

`LiveImage` is one Compose image that takes new pixels many times per second, for example video frames.
`toImageBitmap` makes a new image for each call. `LiveImage` keeps one image and copies each new frame into it.

```kotlin
@OptIn(ExperimentalKiteCanvasApi::class)
@Composable
fun Player(frames: Flow<PixelBuffer>) {
    val live = remember { LiveImage(width = 640, height = 360) }
    DisposableEffect(live) { onDispose { live.close() } }
    LaunchedEffect(frames) {
        frames.collect { frame -> live.write(frame) }
    }
    Image(painter = live.painter, contentDescription = null)
}
```

## How it works

- `write(pixels)` copies a frame into the image. A later change to `pixels` does not show in the image.
- One thread at a time calls `write`. It can be any thread.
- `painter` draws the newest frame and draws again after each write.
- `version` is Compose state. It starts at 0 and grows by one after each write.
- Before the first write the image is transparent.
- A thread that waits for the frame lock blocks. It does not spin.
- `close()` frees the platform image. On Android it recycles the bitmap. On the other platforms it closes the Skia
  bitmap. After `close()`, the painter draws nothing.

Draw with `painter`. If you read `bitmap` yourself, read it inside a draw scope on the thread that draws, and read it
again in each draw. Do not keep the result for a later draw.

## Render into the frame buffer

`write(fill)` lets a producer render straight into the next frame buffer of the image. It saves the copy that
`write(pixels)` makes.

```kotlin
live.write { target ->
    // target.layout names the byte order. Write every pixel.
    renderer.renderInto(target.bytes, target.width, target.height, target.rowStride)
}
```

- `target` has the size of the image, no row padding and offset 0.
- Read `target.layout` before you render. It is `RgbaBytes` on Android, JS and wasmJs, and `BgraBytes` on the JVM,
  iOS and macOS.
- The alpha kind is `Premultiplied`, or `Opaque` for an opaque image.
- `target` holds an older frame, so write every pixel. Do not keep `target` after `fill` returns.
- The frame shows when `fill` returns. When `fill` throws, the image keeps the frame that it shows.

## Opaque frames

`LiveImage(width, height, opaque = true)` ignores the alpha of each frame and draws every pixel with alpha 255.
Before the first write it is black. Use it for video, which has no transparency.

## Errors

- The constructor throws `IllegalArgumentException` for a width or a height of 0, or when one frame does not fit in
  one `ByteArray`.
- `write` throws `IllegalArgumentException` when the frame size differs from the image size.
- Both `write` functions and `bitmap` throw `IllegalStateException` after `close()`.

## Limits

- A test on the JVM shows that a draw never shows parts of two frames. No test proves this on the other platforms yet.

## The experimental marker

`@ExperimentalKiteCanvasApi` marks an API that can change in any release, with no notice in the API difference.
In 0.1.0 it marks `LiveImage` and the two [browser hand-offs](handoffs/browser.md).

The marker is an opt-in at the error level, so code that uses a marked API does not compile without an opt-in.
Opt in on the call site:

```kotlin
@OptIn(ExperimentalKiteCanvasApi::class)
```

Or opt in for a whole module with the compiler option
`-opt-in=io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi`.
