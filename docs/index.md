# KiteCanvas

KiteCanvas is a Kotlin Multiplatform library that puts pixels and drawings on the screen of every platform.
The pixels layer hands pixels to the image type of each platform and back. You keep your pixels in your own array. KiteCanvas wraps the array as a `PixelBuffer` and turns it into a
`BufferedImage`, an Android `Bitmap`, a `CGImage`, a Skia `Bitmap`, a Compose `ImageBitmap` or a browser `ImageData`.

```kotlin
val argb = IntArray(640 * 360)           // your pixels, 0xAARRGGBB
val buffer = PixelBuffer.ofInts(argb, width = 640, height = 360, AlphaKind.Straight)
val image: ImageBitmap = buffer.toImageBitmap()
```

A function that hands a buffer to a platform image type, or reads one back, is a **hand-off**.
A hand-off named `as…` shares the array with the image. A hand-off named `to…` copies the pixels.

## Which module do I need?

Every module has the group `io.github.yuroyami` and the version `0.3.0`.

| I want to... | Module |
|---|---|
| Hold pixels in common code, or hand them to a `BufferedImage`, an Android `Bitmap` or a `CGImage` | `kitecanvas-pixels` |
| Show pixels in Compose, as one still image or as frames that change | `kitecanvas-pixels-compose` |
| Hand pixels to a Skia `Bitmap` or `Image` of Skiko | `kitecanvas-pixels-skia` |
| Hand pixels to a browser `ImageData` on JS or wasmJs | `kitecanvas-pixels-browser` (experimental) |
| Test my own hand-off for an image type | `kitecanvas-pixels-testkit` |
| Host a video player or a GPU renderer in a view of the platform | `kitecanvas-surface` |
| Host a video player or a GPU renderer in Compose | `kitecanvas-surface-compose` |
| Show pixel frames on a native surface | `kitecanvas-surface-pixels` |
| Fill and stroke paths with no platform canvas | `kitecanvas-vector` |

`kitecanvas-pixels-compose`, `kitecanvas-pixels-skia` and `kitecanvas-pixels-browser` export `kitecanvas-pixels`,
so you do not add it a second time.

## Add the dependency

=== "Gradle"

    ```kotlin
    kotlin {
        sourceSets {
            commonMain.dependencies {
                implementation("io.github.yuroyami:kitecanvas-pixels-compose:0.3.0")
            }
            commonTest.dependencies {
                implementation("io.github.yuroyami:kitecanvas-pixels-testkit:0.3.0")
            }
        }
    }
    ```

=== "Kotlin Toolchain"

    ```yaml
    dependencies:
      - io.github.yuroyami:kitecanvas-pixels-compose:0.3.0

    test-dependencies:
      - io.github.yuroyami:kitecanvas-pixels-testkit:0.3.0
    ```

Each module builds for its own set of targets. Check [Targets and versions](targets-and-versions.md) before you add
a module to a source set that many targets share.

## Next steps

- [The pixel buffer](pixel-buffer.md): layouts, alpha kinds, `rowStride`, `offset` and `subBuffer`.
- The hand-offs: [JVM](handoffs/jvm.md), [Android](handoffs/android.md), [Apple](handoffs/apple.md),
  [Skia](handoffs/skia.md), [Compose](handoffs/compose.md) and [browser](handoffs/browser.md).
- [LiveImage](live-image.md): a Compose image for video frames.
- [The test kit](test-kit.md): tests for a hand-off that you write.
- [Native surfaces](surface.md): hosts for a video player or a GPU renderer.
- [Paths and strokes](vector.md): draw into pixels in plain Kotlin.
