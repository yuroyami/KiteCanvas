# The test kit

Module: `kitecanvas-pixels-testkit`. Add it as a test dependency.

This page is for a library author who writes a hand-off between a `PixelBuffer` and an image type.
The test kit is the same set of helpers that the KiteCanvas hand-off tests use.

```kotlin
@Test
fun patternSurvivesTheRoundTrip() {
    for (layout in PixelLayout.entries) {
        for (alphaKind in AlphaKind.entries) {
            val source = TestPattern.createPadded(layout, alphaKind)
            val back = source.toMyImage().toPixelBuffer()
            // assertSamePixels needs equal alpha kinds, so bring the source to the form of the result.
            assertSamePixels(source.converted(back.layout, back.alphaKind), back, tolerance = 1)
        }
    }
}
```

`toMyImage` stands for your own hand-off.

## TestPattern

`TestPattern` is a small image of 7 by 5 pixels (`TestPattern.WIDTH` by `TestPattern.HEIGHT`).

- No two pixels are equal, so every row differs and every column differs.
- In every pixel red differs from blue.
- The alpha values 0, 1, 127, 128, 254 and 255 all appear.

A round trip through your hand-off then catches a vertical flip, a horizontal flip, a swap of the red and blue
channels, a swap of width and height, and lost alpha.

`TestPattern.create(layout, alphaKind)` returns the pattern in a tight array.
`TestPattern.createPadded(layout, alphaKind)` returns the same pixels inside a larger array, with a non-zero `offset`
and padding at the end of each row. A hand-off that ignores `offset` or `rowStride` reads the wrong pixels.
For a byte layout the offset and the padding are not multiples of 4.

Run the test for all fifteen pairs of layout and alpha kind, as the example does.

## assertSamePixels

`assertSamePixels(expected, actual, tolerance = 0)` fails with an `AssertionError` that names the first pixel that
differs, for example `pixel (3, 1): expected 0x80402010, actual 0x80102040`.

- It compares the stored alpha, red, green and blue of each pixel.
- The layouts can differ. The sizes and the alpha kinds must be equal.
- For `Opaque` buffers it does not compare the stored alpha.
- Each channel can differ by up to `tolerance`. A hand-off that premultiplies and then unpremultiplies loses
  precision at low alpha, so it may need a tolerance above 0 or a premultiplied comparison.

## Draw tests

- `checkerboard(width, height, cell = 2)` returns an opaque backdrop of two greys in squares of `cell` pixels.
  The top left square is light grey. A one-colour backdrop reads the same either way up, so this one shows a flip.
- `sourceOver(top, bottom)` draws `top` over `bottom` with the source-over rule in plain Kotlin. It is a slow
  reference to compare your draw result with.
