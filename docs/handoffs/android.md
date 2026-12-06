# Android: Bitmap

Module: `kitecanvas-pixels`, on the Android target. Android API 21 and later.

```kotlin
var bitmap: Bitmap? = null

fun show(frame: PixelBuffer) {
    // Writes into the same bitmap on each frame when it fits, else makes a new one.
    bitmap = frame.toAndroidBitmap(reuse = bitmap)
    imageView.setImageBitmap(bitmap)
}
```

Android has only `to…` hand-offs. A `Bitmap` keeps its pixels in memory that Kotlin cannot share, so both
directions copy.

| Function | Copies? | Gives |
|---|---|---|
| `PixelBuffer.toAndroidBitmap(reuse)` | Yes | A mutable `ARGB_8888` bitmap |
| `Bitmap.toPixelBuffer()` | Yes | A new buffer. Read its `layout`. |

## Write into a bitmap

`toAndroidBitmap` writes into `reuse` when `reuse` is mutable, not recycled, `ARGB_8888` and of the same size.
From API 26, `reuse` must also be sRGB. Otherwise it makes a new sRGB bitmap.

An `Opaque` buffer gives a bitmap with `hasAlpha()` false and alpha 255 in every pixel.

Three cases copy with no temporary array:

- an `ArgbInt` buffer with `Straight` alpha;
- a `Premultiplied` byte buffer in the byte order that the bitmap stores, with no row padding;
- an `Opaque` byte buffer in that byte order, with no row padding.
  One draw then sets the alpha of every pixel to 255 and keeps the colour.

A device stores red first, so the byte order is `RgbaBytes`.

Every other buffer is converted in bands of rows.

## Read a bitmap

`Bitmap.toPixelBuffer` reads with `Bitmap.getPixels`, which gives 8-bit sRGB values also for a bitmap in another
colour space. The function picks the layout, so read `layout` on the result.
The result is `Straight` when `hasAlpha()` is true, else `Opaque`.

!!! warning
    A `HARDWARE` bitmap cannot be read. Copy it to a software bitmap first, for example with
    `bitmap.copy(Bitmap.Config.ARGB_8888, false)`.

## Errors

- `toAndroidBitmap` throws `IllegalArgumentException` for a width or a height of 0.
- `toPixelBuffer` throws `IllegalArgumentException` for a `HARDWARE` bitmap and for a recycled bitmap.
