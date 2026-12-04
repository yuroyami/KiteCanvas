# JVM: BufferedImage

Module: `kitecanvas-pixels`, on the JVM target.

```kotlin
val image: BufferedImage = ImageIO.read(File("photo.png"))
val buffer = image.toPixelBuffer()       // a copy, from any image type
val shown = buffer.toBufferedImage()     // a copy, safe to keep
```

## `as…` against `to…`

| Function | Copies? | Takes | Gives |
|---|---|---|---|
| `PixelBuffer.asBufferedImage()` | No. The image shares the array. | An `ArgbInt` buffer only | An image of the type that matches the alpha kind |
| `PixelBuffer.toBufferedImage()` | Yes | Any buffer | An image with its own `IntArray` |
| `BufferedImage.asPixelBuffer()` | No. The buffer shares the array. | `TYPE_INT_ARGB`, `TYPE_INT_ARGB_PRE` or `TYPE_INT_RGB` with one `DataBufferInt` bank | An `ArgbInt` buffer |
| `BufferedImage.toPixelBuffer()` | Yes | Any image | A new buffer. Read its `layout`. |

The image type follows the alpha kind: `Straight` gives `TYPE_INT_ARGB`, `Premultiplied` gives `TYPE_INT_ARGB_PRE`
and `Opaque` gives `TYPE_INT_RGB`.

Use `as…` when you draw into the same pixels again and again, for example with `Graphics2D` into a buffer that you
then hand on. Use `to…` when the image must stay as it is while your array changes.

!!! note
    Java2D does not accelerate an image that shares its array. Drawing that image to the screen can be slower.

## What the read-back gives

- An image that `asPixelBuffer` takes keeps its stored values and its alpha kind in `toPixelBuffer`.
- Every other image goes through `BufferedImage.getRGB`, which converts it to 8-bit sRGB.
  That copy is `Straight`, or `Opaque` when the colour model has no alpha.
- A sub-image from `getSubimage` is wrapped by `asPixelBuffer` too, with an `offset`.

## Errors

- `asBufferedImage` throws `IllegalArgumentException` for a byte layout.
- `asBufferedImage` and `toBufferedImage` throw `IllegalArgumentException` for a width or a height of 0.
- `asPixelBuffer` throws `IllegalArgumentException` for any image type it cannot share. Use `toPixelBuffer` for those.
