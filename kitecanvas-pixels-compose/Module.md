# Module kitecanvas-pixels-compose

The hand-off between a KiteCanvas pixel buffer and a Compose `ImageBitmap`, and `LiveImage` for frames that change many times per second.

It runs on Android, the JVM desktop, iOS, macOS, JS and wasmJs.

# Package io.github.yuroyami.kitecanvas.pixels.compose

Start here:

- [toImageBitmap][io.github.yuroyami.kitecanvas.pixels.compose.toImageBitmap]: one still image from a buffer. It copies the pixels.
- [toPixelBuffer][io.github.yuroyami.kitecanvas.pixels.compose.toPixelBuffer]: the pixels of an `ImageBitmap` as a new buffer.
- [LiveImage][io.github.yuroyami.kitecanvas.pixels.compose.LiveImage]: one image that takes a new frame on each write. It is experimental.
