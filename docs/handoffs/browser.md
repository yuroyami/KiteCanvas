# Browser: ImageData

Module: `kitecanvas-pixels-browser`, on JS and wasmJs.

!!! warning "Experimental"
    Both functions carry `@ExperimentalKiteCanvasApi`. They stay experimental while kotlinx-browser, which gives the
    DOM types, is Alpha. See [LiveImage and the experimental marker](../live-image.md#the-experimental-marker).

```kotlin
@OptIn(ExperimentalKiteCanvasApi::class)
fun draw(context: CanvasRenderingContext2D, buffer: PixelBuffer) {
    context.putImageData(buffer.toImageData(), 0.0, 0.0)
}
```

The browser has only `to…` hand-offs. Both directions copy, in one bulk copy and not one call for each byte.

| Function | Copies? | Gives |
|---|---|---|
| `PixelBuffer.toImageData()` | Yes | An `ImageData` with straight RGBA bytes in the colour space `"srgb"` |
| `ImageData.toPixelBuffer()` | Yes | An `RgbaBytes` buffer with `Straight` alpha |

## Make an ImageData

A buffer in another layout or alpha kind is converted once. An `Opaque` buffer gives alpha 255 in every pixel.

## Read an ImageData

A browser that gives the `ImageData` no colour space counts as `"srgb"`.
An `ImageData` in another colour space, such as `"display-p3"`, is not read: the function throws.

## Errors

- `toImageData` throws `IllegalArgumentException` for a width or a height of 0.
- `toPixelBuffer` throws `IllegalArgumentException` for an `ImageData` whose colour space is not `"srgb"`.

The module is tested in Chromium.
