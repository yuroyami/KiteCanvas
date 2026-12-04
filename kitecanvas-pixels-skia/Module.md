# Module kitecanvas-pixels-skia

The hand-off between a KiteCanvas pixel buffer and a Skia `Bitmap` or `Image` of Skiko.

It runs on every platform where Skiko runs: the JVM desktop, iOS, macOS, tvOS, Linux, JS and wasmJs.

# Package io.github.yuroyami.kitecanvas.pixels.skia

Start here:

- [toSkiaBitmap][io.github.yuroyami.kitecanvas.pixels.skia.toSkiaBitmap] and [toSkiaImage][io.github.yuroyami.kitecanvas.pixels.skia.toSkiaImage]: a buffer as a Skia bitmap or image. Both copy the pixels.
- [toPixelBuffer][io.github.yuroyami.kitecanvas.pixels.skia.toPixelBuffer]: the pixels of a Skia bitmap as a new buffer.
