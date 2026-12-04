# Module kitecanvas-pixels

The pixel buffer type of KiteCanvas and its hand-off to the image types of the JVM, Android and Apple platforms.

A [PixelBuffer][io.github.yuroyami.kitecanvas.pixels.PixelBuffer] is a view of 8-bit sRGB pixels in an array that you own.
A hand-off function hands the buffer to a platform image type and back.
A function named `as…` shares the array with the image. A function named `to…` copies the pixels.
The module depends on kotlin-stdlib only.

# Package io.github.yuroyami.kitecanvas.pixels

The buffer, its two enums, the conversions and the platform hand-offs.

Start here:

- [PixelBuffer][io.github.yuroyami.kitecanvas.pixels.PixelBuffer]: wrap an `IntArray` or a `ByteArray` with `PixelBuffer.ofInts` or `PixelBuffer.ofBytes`.
- [PixelLayout][io.github.yuroyami.kitecanvas.pixels.PixelLayout] and [AlphaKind][io.github.yuroyami.kitecanvas.pixels.AlphaKind]: how one pixel is stored.
- [converted][io.github.yuroyami.kitecanvas.pixels.converted] and [convertInto][io.github.yuroyami.kitecanvas.pixels.convertInto]: change the layout or the alpha kind.
- On the JVM: `asBufferedImage`, `toBufferedImage`, `asPixelBuffer` and `toPixelBuffer`.
- On Android: `toAndroidBitmap` and `Bitmap.toPixelBuffer`.
- On Apple platforms: `toCGImage` and `CGImageRef.toPixelBuffer`.
