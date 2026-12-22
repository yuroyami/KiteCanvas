# Skia: Bitmap and Image

Module: `kitecanvas-pixels-skia`. It runs where Skiko runs: the JVM desktop, iOS, macOS, tvOS, Linux, JS and wasmJs.

```kotlin
val image: Image = buffer.toSkiaImage()
canvas.drawImage(image, 0f, 0f)
image.close()
```

Skia has only `to…` hand-offs. Both directions copy.

| Function | Copies? | Gives |
|---|---|---|
| `PixelBuffer.toSkiaBitmap()` | Yes | An immutable Skia `Bitmap` |
| `PixelBuffer.toSkiaImage()` | Yes | A Skia `Image` |
| `Bitmap.toPixelBuffer()` | Yes | A new buffer. Read its `layout`. |

## Make a bitmap or an image

Skia copies the pixels into its own memory, so your array can change afterwards.

- A `Straight` or `Premultiplied` buffer gives premultiplied pixels in the colour type that Skia draws fastest on
  this platform.
- An `Opaque` buffer gives an opaque bitmap with alpha 255 in every pixel.
- The bitmap has no colour space, which Skia reads as sRGB.

A `Premultiplied` buffer in that colour type with offset 0 goes to Skia as it is. Every other buffer is converted
in bands of rows into the memory of the bitmap. No temporary array holds more than one band of 256 KiB.

`toSkiaImage` makes the image from `toSkiaBitmap`, so the rules and the errors are the same.

## Read a bitmap

`Bitmap.toPixelBuffer` returns 8-bit sRGB pixels in a new array. The function picks the layout, so read `layout`
on the result. Skia converts a bitmap in another colour space, such as Display P3,
while it reads. The alpha kind follows the alpha type of the bitmap:

| Skia alpha type | Alpha kind |
|---|---|
| `PREMUL` | `Premultiplied` |
| `UNPREMUL` | `Straight` |
| `OPAQUE` | `Opaque` |

## Errors

- `toSkiaBitmap` and `toSkiaImage` throw `IllegalArgumentException` for a width or a height of 0, or when the pixels
  do not fit in one `ByteArray`. They throw `IllegalStateException` when Skia refuses the pixels.
- `toPixelBuffer` throws `IllegalArgumentException` for any other alpha type, or when Skia cannot read the pixels.

## Large images in a browser

On JS and wasmJs, Skiko copies the pixels one byte at a time. A 1920 x 1080 image takes about 72 ms on JS and 148 ms on
wasmJs. See [Large frames in a browser](../live-image.md#large-frames-in-a-browser).
