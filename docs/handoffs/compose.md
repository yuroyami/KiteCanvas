# Compose: ImageBitmap

Module: `kitecanvas-pixels-compose`. It runs on Android, the JVM desktop, iOS, macOS, JS and wasmJs.

```kotlin
@Composable
fun Picture(buffer: PixelBuffer) {
    val image = remember(buffer) { buffer.toImageBitmap() }
    Image(bitmap = image, contentDescription = null)
}
```

Compose has only `to…` hand-offs. Both directions copy.
For frames that change many times per second, use [LiveImage](../live-image.md) instead.

| Function | Copies? | Gives |
|---|---|---|
| `PixelBuffer.toImageBitmap()` | Yes | A Compose `ImageBitmap` |
| `ImageBitmap.toPixelBuffer()` | Yes | A new buffer. Read its `layout`. |

## Make an image

A later change to the buffer does not show in the image.
An `Opaque` buffer gives an image with `hasAlpha` false.
Call `prepareToDraw` on the result to upload it before the first draw.

On Android the image wraps a bitmap from the [Android hand-off](android.md).
On the other platforms it wraps a bitmap from the [Skia hand-off](skia.md).

## Read an image

The pixels are 8-bit sRGB in a new array on every platform. The function picks the layout, so read `layout` on the
result. The alpha kind depends on the platform:

| Platform | Alpha kind |
|---|---|
| Android | `Straight`, or `Opaque` when the image has no alpha |
| All others | Follows the Skia alpha type, as in the [Skia hand-off](skia.md#read-a-bitmap) |

An image from `toImageBitmap` reads back as `Premultiplied` on the Skia platforms, or as `Opaque` when the buffer was opaque.

Call `converted` on the result when you need one fixed layout and alpha kind on every platform.

## Errors

- `toImageBitmap` throws `IllegalArgumentException` for a width or a height of 0.
- `toPixelBuffer` throws `IllegalArgumentException` for an image that does not come from this platform's Compose
  or holds no bitmap, and for an image that the platform hand-off cannot read.

## Large images in a browser

On JS and wasmJs, Skiko copies the pixels one byte at a time. A 1920 x 1080 image takes about 72 ms on JS and 148 ms on
wasmJs. See [Large frames in a browser](../live-image.md#large-frames-in-a-browser).
