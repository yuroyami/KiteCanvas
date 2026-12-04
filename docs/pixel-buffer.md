# The pixel buffer

A `PixelBuffer` is a view of 8-bit sRGB pixels in an array that you own.
The buffer never copies your array. A change to the array shows in the buffer.

```kotlin
// Two pixels: opaque red, then half-transparent blue.
val argb = intArrayOf(0xFFFF0000.toInt(), 0x800000FF.toInt())
val buffer = PixelBuffer.ofInts(argb, width = 2, height = 1, AlphaKind.Straight)
buffer.argbAt(1, 0) // 0x800000FF
val rgba = buffer.converted(PixelLayout.RgbaBytes, AlphaKind.Premultiplied)
```

## Make a buffer

- `PixelBuffer.ofInts` wraps an `IntArray` with one pixel in each `Int`, packed as `0xAARRGGBB`.
- `PixelBuffer.ofBytes` wraps a `ByteArray` with four bytes for each pixel, in the layout that you name.

Both check the sizes against the array and throw `IllegalArgumentException` when the array is too small.
Neither can check that the values are sRGB. That is your part.

## Layouts

`PixelLayout` says how one pixel is stored. The set is complete, so a `when` over it needs no `else`.

| Layout | Storage of one pixel |
|---|---|
| `ArgbInt` | One `Int`, packed as `0xAARRGGBB` |
| `RgbaBytes` | Bytes red, green, blue, alpha |
| `BgraBytes` | Bytes blue, green, red, alpha |
| `ArgbBytes` | Bytes alpha, red, green, blue |
| `AbgrBytes` | Bytes alpha, blue, green, red |

## Alpha kinds

`AlphaKind` says how alpha relates to the colour channels. This set is complete too.

| Alpha kind | Meaning |
|---|---|
| `Straight` | The colour channels are not multiplied by alpha. |
| `Premultiplied` | Each colour channel is already multiplied by alpha. |
| `Opaque` | Every pixel is fully opaque. The stored alpha is ignored. |

`argbAt(x, y)` always returns straight ARGB, whatever the layout and alpha kind of the buffer.

## `rowStride` and `offset`

Rows run from the top. Two numbers place them in the array:

- `offset` is the array element where the first row starts.
- `rowStride` is the number of array elements from the start of one row to the start of the next.
  It can be larger than one row of pixels, so a row can end with padding.

Both count `Int` elements for `ArgbInt` and bytes for the byte layouts.
Pixel (x, y) is element `offset + y * rowStride + x` of `ints`, or starts at byte `offset + y * rowStride + 4 * x` of `bytes`.

```kotlin
// 3 pixels wide, with each row padded to 16 bytes.
val bytes = ByteArray(16 * 2)
val padded = PixelBuffer.ofBytes(
    bytes, width = 3, height = 2, PixelLayout.RgbaBytes, AlphaKind.Straight, rowStride = 16,
)
```

## `subBuffer`

`subBuffer(x, y, width, height)` returns a part of the buffer. The part shares the same array and keeps the
layout, the alpha kind and the `rowStride`. Only `offset` and the size change.

```kotlin
val full = PixelBuffer.ofInts(IntArray(16 * 8), width = 16, height = 8, AlphaKind.Premultiplied)
val part = full.subBuffer(x = 4, y = 2, width = 8, height = 4)
// part.offset == 36 (2 * 16 + 4), part.rowStride == 16
```

## Convert between layouts

- `converted(layout, alphaKind)` always copies. It returns a new buffer with a new array, no row padding and
  `offset` 0, also when the layout and the alpha kind already match.
- `convertInto(target)` writes into a buffer that you made, and allocates nothing. The target can wrap the same array
  with the same `offset` and `rowStride`, so the conversion runs in place.

## 8-bit sRGB for good

Every `PixelBuffer` holds 8-bit sRGB pixels, and this never changes. The buffer has no colour space field.

Every hand-off that reads a platform image gives 8-bit sRGB values. Where the platform image is in another colour
space, the platform converts it while KiteCanvas reads, or the hand-off throws. Each hand-off page says which.

Deeper samples or other colour spaces will come as a second buffer type, with hand-off functions of the same names.
Code that uses `PixelBuffer` today does not change meaning when that type arrives.

See [PixelBuffer](https://yuroyami.github.io/KiteCanvas/api/kitecanvas-pixels/io.github.yuroyami.kitecanvas.pixels/-pixel-buffer/index.html)
in the API reference for the full contract.
