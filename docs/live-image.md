# LiveImage

Module: `kitecanvas-pixels-compose`.

`LiveImage` is one Compose image that takes new pixels many times per second, for example video frames.
`toImageBitmap` makes a new image for each call. `LiveImage` keeps one image and copies each new frame into it.

```kotlin
@OptIn(ExperimentalKiteCanvasApi::class)
@Composable
fun Player(frames: Flow<PixelBuffer>) {
    val live = remember { LiveImage() }
    DisposableEffect(live) { onDispose { live.close() } }
    LaunchedEffect(frames) {
        frames.collect { frame -> live.write(frame) }
    }
    Image(painter = live.painter, contentDescription = null)
}
```

## How it works

- `write(pixels)` copies a frame of any size into the image. A later change to `pixels` does not show in the image.
- Any thread can call `write`. When two threads write at the same time, the image shows the frame that finished last.
- `painter` draws the newest frame and draws again after each write. Its intrinsic size is the size of that frame.
- `version` is Compose state. It starts at 0 and grows by one after each write.
- Before the first write the image draws nothing.
- A thread that waits for the frame lock blocks. It does not spin.
- `close()` frees the platform image, on any thread, also during a write. On Android it recycles the bitmap. On the
  other platforms it closes the Skia bitmap. After `close()`, the painter draws nothing and `write` returns `false`.

## Draw it yourself

`draw` gives your code the newest frame inside a draw scope, for example to place it by a rule of your own. The scope
draws again after each write.

```kotlin
Canvas(Modifier.fillMaxSize()) {
    live.draw(this) { image, tag ->
        drawImage(image, topLeft = Offset(16f, 16f))
        onFrameShown(tag)
    }
}
```

- `tag` is the number that the producer gave to `write(frame, tag)`, for example the time of the frame.
- `draw` returns `false`, and does not call the block, when there is no frame.
- Use `image` in the block only. No write changes it while the block runs.

A shader takes the frame as an input, with no draw scope. `live.withFrame { image, tag -> }` gives the frame to such code
and returns the result of the block, or `null` when there is no frame. Call it while you draw.

## Render into the frame buffer

`write(width, height) { }` lets a producer render straight into the next frame buffer of the image. It saves the copy
that `write(pixels)` makes.

```kotlin
live.write(1920, 1080) { target ->
    // target.layout names the byte order. Write every pixel.
    renderer.renderInto(target.bytes, target.width, target.height, target.rowStride)
}
```

- `target` has no row padding and offset 0.
- Read `target.layout` before you render. It is `RgbaBytes` on Android, JS and wasmJs, and `BgraBytes` on the JVM,
  iOS and macOS.
- The alpha kind is `Premultiplied`, or `Opaque` for an opaque image.
- `target` can hold an older frame, so write every pixel. Do not keep `target` after the block returns.
- The frame shows when the block returns. When the block throws, the image keeps the frame that it shows.

## Opaque frames

`LiveImage(opaque = true)` ignores the alpha of each frame and draws every pixel with alpha 255. Use it for video, which
has no transparency.

## Errors

`write` throws `IllegalArgumentException` for a width or a height of 0, or when one frame does not fit in one
`ByteArray`.

## Limits

- A test on the JVM shows that a draw never shows parts of two frames. No test proves this on the other platforms yet.

## Large frames in a browser

On JS and wasmJs, each new frame costs time in proportion to its pixels. Skiko copies a frame into the memory of Skia
one byte at a time there, on the thread that draws, and it has no faster way. These are the times of one copy, measured
in Chrome on a MacBook Air M2 with Skiko 0.156.1:

| Frame | JS | wasmJs |
|---|---|---|
| 320 x 180 | 2 ms | 4 ms |
| 640 x 360 | 7 ms | 15 ms |
| 1280 x 720 | 32 ms | 61 ms |
| 1920 x 1080 | 72 ms | 148 ms |

- One refresh of a 60 Hz display is 16 ms, so keep the frames of a `LiveImage` at 640 x 360 or less there.
- For larger frames, use [`PixelSurfaceClient`](surface.md) with `KiteSurface`. It hands each frame to a canvas of the
  browser, which copies the whole frame at once.
- `toImageBitmap`, `toSkiaBitmap` and `toSkiaImage` copy in the same way, once for each call.

## The experimental marker

`@ExperimentalKiteCanvasApi` marks an API that can change in any release, with no notice in the API difference.
It marks `LiveImage` and the two [browser hand-offs](handoffs/browser.md).

The marker is an opt-in at the error level, so code that uses a marked API does not compile without an opt-in.
Opt in on the call site:

```kotlin
@OptIn(ExperimentalKiteCanvasApi::class)
```

Or opt in for a whole module with the compiler option
`-opt-in=io.github.yuroyami.kitecanvas.pixels.ExperimentalKiteCanvasApi`.
