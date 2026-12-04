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
| `ImageBitmap.toPixelBuffer()` | Yes | A buffer in the layout of the platform |

## Make an image

A later change to the buffer does not show in the image.
An `Opaque` buffer gives an image with `hasAlpha` false.
Call `prepareToDraw` on the result to upload it before the first draw.

On Android the image wraps a bitmap from the [Android hand-off](android.md).
On the other platforms it wraps a bitmap from the [Skia hand-off](skia.md).

## Read an image

The pixels are 8-bit sRGB on every platform. The layout and the alpha kind depend on the platform:

| Platform | Layout | Alpha kind |
|---|---|---|
| Android | `ArgbInt` | `Straight`, or `Opaque` when the image has no alpha |
| All others | `BgraBytes` | Follows the Skia alpha type, as in the [Skia hand-off](skia.md#read-a-bitmap) |

An image from `toImageBitmap` reads back as `Premultiplied` on the Skia platforms, or as `Opaque` when the buffer was opaque.

Call `converted` on the result when you need one fixed layout and alpha kind on every platform.

## Errors

- `toImageBitmap` throws `IllegalArgumentException` for a width or a height of 0.
- `toPixelBuffer` throws `IllegalArgumentException` for an image that does not come from this platform's Compose
  or holds no bitmap, and for an image that the platform hand-off cannot read.
