# Changelog

## 0.1.0 - unreleased

The first release. It publishes the pixel layer: five modules that hand a pixel buffer to each platform and back.

- `kitecanvas-pixels`: `PixelBuffer`, the pixel buffer of KiteCanvas, with its `PixelLayout` and `AlphaKind`, and the conversions between layouts and alpha kinds. It hands a buffer to a JVM `BufferedImage`, an Android `Bitmap` and an Apple `CGImage`, and reads it back.
- `kitecanvas-pixels-testkit`: the test pattern and the pixel checks that the hand-off tests use, for tests in other libraries.
- `kitecanvas-pixels-skia`: the hand-off to a Skia `Bitmap` and `Image`, and back from a `Bitmap`.
- `kitecanvas-pixels-compose`: the hand-off to a Compose `ImageBitmap`, and back. `LiveImage` is an experimental Compose image that takes a new frame on each write.
- `kitecanvas-pixels-browser`: the experimental hand-off to a browser `ImageData`, and back, on JS and wasmJs.
- Each hand-off throws `IllegalArgumentException` for an image that it cannot read.
