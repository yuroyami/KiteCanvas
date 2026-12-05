# Apple: CGImage

Module: `kitecanvas-pixels`, on iOS, macOS, tvOS and watchOS.

```kotlin
val image = buffer.toCGImage()
try {
    val uiImage = UIImage.imageWithCGImage(image)
    imageView.image = uiImage
} finally {
    CGImageRelease(image)   // you own the CGImage
}
```

Apple has only `to…` hand-offs. Both directions copy.

| Function | Copies? | Gives |
|---|---|---|
| `PixelBuffer.toCGImage()` | Yes, once, with no conversion | An sRGB `CGImage` that you release |
| `CGImageRef.toPixelBuffer()` | Yes | A new buffer. Read its `layout`. |

## Make a CGImage

`toCGImage` copies the bytes once and converts none of them. Core Graphics reads every layout and alpha kind as it
is stored. The image has 8 bits per component and 32 bits per pixel. Its bytes per row come from `rowStride`.

By default the image asks Core Graphics for no smoothing when it is drawn at another size, so pixels stay sharp.
`toCGImage(interpolate = true)` asks for smoothing, for example for a photo that is scaled down.

You own the result. Release it with `CGImageRelease` when you no longer need it.

## Read a CGImage

`CGImageRef.toPixelBuffer` takes one of two paths:

- An sRGB or DeviceRGB image with 8 bits per component and 32 bits per pixel, in one of the forms that `toCGImage`
  makes, is copied with no conversion. The buffer keeps the alpha kind of the image, and its `rowStride` is the
  bytes per row. DeviceRGB values count as sRGB values.
- Every other image is drawn into an sRGB bitmap. That buffer has `Premultiplied` alpha.

The function picks the layout, so read `layout` on the result.

In both cases the first row of the buffer is the top row of the image.

## Errors

- `toCGImage` throws `IllegalArgumentException` for a width or a height of 0,
  and `IllegalStateException` when Core Graphics makes no image.
- `toPixelBuffer` throws `IllegalArgumentException` when the image does not fit in one `ByteArray`,
  or when Core Graphics cannot make the bitmap to draw into.
