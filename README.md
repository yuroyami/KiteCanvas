# KiteCanvas

A Kotlin Multiplatform library that puts pixels and drawings on the screen of every platform. It has three layers:

- **Pixels**: keep your pixels in your own array, and show them as a `BufferedImage`, an Android `Bitmap`, a `CGImage`,
  a Skia `Bitmap`, a Compose `ImageBitmap` or a browser `ImageData`.
- **Surface**: host a video player or a GPU renderer in a view of the platform or in Compose.
- **Vector**: fill and stroke paths in plain Kotlin, with no platform canvas.

<sub>AI tools wrote much of the code, tests and documentation in this project, under the
direction and review of its author.</sub>

[![CI](https://img.shields.io/github/actions/workflow/status/yuroyami/KiteCanvas/ci.yml?branch=main&label=CI)](https://github.com/yuroyami/KiteCanvas/actions/workflows/ci.yml)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.5.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose Multiplatform](https://img.shields.io/badge/Compose_Multiplatform-1.13.0-4285F4)](https://www.jetbrains.com/compose-multiplatform/)
[![License](https://img.shields.io/badge/license-Apache--2.0-blue)](LICENSE)

**[Documentation](docs/index.md)**: guide pages for each layer. The API reference builds with `./kotlin do dokkaSite`.

A library that makes pixels needs its own code for each platform image type: `Bitmap.setPixels` on
Android, `CGImageCreate` on Apple, `Raster` on the JVM, `installPixels` on Skia. KiteCanvas puts that code in one
place. You wrap your array as a `PixelBuffer`, and one hand-off function per platform gives the image.
A hand-off named `as…` shares your array with the image. A hand-off named `to…` copies the pixels.

## Example

```kotlin
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import io.github.yuroyami.kitecanvas.pixels.AlphaKind
import io.github.yuroyami.kitecanvas.pixels.PixelBuffer
import io.github.yuroyami.kitecanvas.pixels.compose.toImageBitmap

@Composable
fun Gradient() {
    val image = remember {
        // 256 by 1 pixels, from transparent to opaque red, as 0xAARRGGBB.
        val argb = IntArray(256) { x -> (x shl 24) or 0xFF0000 }
        PixelBuffer.ofInts(argb, width = 256, height = 1, AlphaKind.Straight).toImageBitmap()
    }
    Image(bitmap = image, contentDescription = null)
}
```

## Install

```kotlin
commonMain.dependencies {
    implementation("io.github.yuroyami:kitecanvas-pixels-compose:0.3.0")
}
commonTest.dependencies {
    implementation("io.github.yuroyami:kitecanvas-pixels-testkit:0.3.0")
}
```

A project on the Kotlin Toolchain lists the same coordinates in its `module.yaml`:

```yaml
dependencies:
  - io.github.yuroyami:kitecanvas-pixels-compose:0.3.0
```

The surface and vector layers are modules of their own. Add them in the same way:

```kotlin
commonMain.dependencies {
    implementation("io.github.yuroyami:kitecanvas-surface-compose:0.3.0")
    implementation("io.github.yuroyami:kitecanvas-vector:0.3.0")
}
```

## Modules

KiteCanvas has three layers. A library gives its result to the layer that fits. All three layers are published.

| Layer | Modules | Job | State |
|---|---|---|---|
| Pixels | `kitecanvas-pixels`, `kitecanvas-pixels-testkit`, `kitecanvas-pixels-skia`, `kitecanvas-pixels-compose`, `kitecanvas-pixels-browser` | Turn a pixel buffer into a platform image, and back. | Published. `LiveImage` and the `ImageData` hand-off are experimental. |
| Surface | `kitecanvas-surface`, `kitecanvas-surface-compose`, `kitecanvas-surface-pixels` | Host a native video or GPU surface in a platform view or in Compose. | Published since 0.2.0. See [Native surfaces](docs/surface.md). |
| Vector | `kitecanvas-vector` | Draw paths and strokes in plain Kotlin, the same on every target. | Published since 0.3.0, for 21 targets. See [Paths and strokes](docs/vector.md). |

The pixel modules, with the group `io.github.yuroyami`:

| Module | What it does | Targets |
|---|---|---|
| `kitecanvas-pixels` | `PixelBuffer`, its layouts and alpha kinds, and the conversions. Hands a buffer to a JVM `BufferedImage`, an Android `Bitmap` and an Apple `CGImage`, and back. Depends on kotlin-stdlib only. | 21: JVM, Android, Apple, Linux, Windows, Android native, JS, wasmJs, wasmWasi |
| `kitecanvas-pixels-compose` | Hands a buffer to a Compose `ImageBitmap`, and back. `LiveImage` shows frames that change many times per second. | 7: JVM, Android, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, JS, wasmJs |
| `kitecanvas-pixels-skia` | Hands a buffer to a Skia `Bitmap` or `Image`, and back from a `Bitmap`. | 11: JVM, iOS, macOS, tvOS, Linux, JS, wasmJs |
| `kitecanvas-pixels-browser` | Hands a buffer to a browser `ImageData`, and back. Experimental. | JS, wasmJs |
| `kitecanvas-pixels-testkit` | The test pattern and the pixel checks for a library that writes its own hand-off. | The same 21 as `kitecanvas-pixels` |

The modules of the other two layers:

| Module | What it does | Targets |
|---|---|---|
| `kitecanvas-surface` | Hosts a native surface or an OpenGL context in a view of the platform. | 10: JVM, Android, iOS, tvOS, `macosArm64`, JS, wasmJs |
| `kitecanvas-surface-compose` | Hosts a surface in Compose, with Compose content over it. | 7: JVM, Android, `iosArm64`, `iosSimulatorArm64`, `macosArm64`, JS, wasmJs |
| `kitecanvas-surface-pixels` | Shows `PixelBuffer` frames on a surface. | The same 10 as `kitecanvas-surface` |
| `kitecanvas-surface-natives-<platform>` | The JNI library that OpenGL and native window handles need on the JVM. | One artifact for each of six desktop systems |
| `kitecanvas-vector` | Fills and strokes paths into a `PixelBuffer`. | The same 21 as `kitecanvas-pixels` |

[Targets and versions](docs/targets-and-versions.md) lists every target by name.

## What it does

### Hand pixels to a platform image

```kotlin
val buffer = PixelBuffer.ofInts(argb, width, height, AlphaKind.Straight)

val awt = buffer.asBufferedImage()     // JVM, shares the array
val bitmap = buffer.toAndroidBitmap()  // Android, copies
val cgImage = buffer.toCGImage()       // Apple, copies; release it with CGImageRelease
val skia = buffer.toSkiaImage()        // Skia, copies
```

### Read a platform image

```kotlin
val pixels = bitmap.toPixelBuffer()
pixels.argbAt(0, 0) // the top left pixel as straight 0xAARRGGBB
```

Every read gives 8-bit sRGB pixels in a new array. The read picks the layout, so read `layout` on the result, or call
`converted(layout, alphaKind)` when you need one fixed form.

### Show video frames in Compose

```kotlin
val live = remember { LiveImage() }
DisposableEffect(live) { onDispose { live.close() } }
// On each frame, of any size and from any thread:
live.write(frame)
// In the UI:
Image(painter = live.painter, contentDescription = null)
```

`LiveImage` needs `@OptIn(ExperimentalKiteCanvasApi::class)`. See [LiveImage](docs/live-image.md).

### Host a native surface in Compose

A video player or a 3D engine draws into a native surface by itself. `KiteSurface` shows that surface, and Compose content over it:

```kotlin
class Renderer : SurfaceClient {
    override fun onSurfaceReady(surface: PlatformSurface, size: SurfaceSize) = start(surface, size.widthPx, size.heightPx)
    override fun onSurfaceResized(surface: PlatformSurface, size: SurfaceSize) = resize(size.widthPx, size.heightPx)
    override fun onSurfaceGone(surface: PlatformSurface) = stop()
}

@Composable
fun Video(renderer: Renderer) {
    KiteSurface(renderer, Modifier.fillMaxSize()) {
        PlayerControls()
    }
}
```

See [Native surfaces](docs/surface.md).

### Draw paths

```kotlin
val surface = RasterSurface(width = 48, height = 48)
val dot = KitePath.Builder().apply { arc(24.0, 24.0, 20.0, 0.0, 360.0); close() }.build()
surface.fill(dot, Paint.Solid(KiteColor.argb(0xFF2060C0.toInt())))
val image = surface.asPixelBuffer().toImageBitmap()
```

The same drawing gives the same pixels on every target. See [Paths and strokes](docs/vector.md).

## Limits

- Every `PixelBuffer` holds 8-bit sRGB pixels. 16-bit samples, float samples and wide colour spaces are not supported.
- The `LiveImage` test that a draw never shows parts of two frames runs on the JVM only.
- The Skia and Compose tests run on wasmJs, not on JS.
- The Android host tests use Robolectric from API 26. API 21 to 25 has no host test.

## Compatibility in 0.x

- `PixelBuffer`, `PixelLayout` and `AlphaKind` stay compatible in every 0.x release.
- An API marked `@ExperimentalKiteCanvasApi` can change in any release.
- Any other break comes only in a minor release, such as 0.2.0. Its release notes show the API difference.

[CHANGELOG.md](CHANGELOG.md) lists the changes of each release.

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) holds the rules for a change and the commands to run before a commit.
The plan is in the [issues](https://github.com/yuroyami/KiteCanvas/issues).

## License

Apache-2.0. See [LICENSE](LICENSE).

Related: [ImageKodec](https://github.com/yuroyami/ImageKodec) decodes image files to pixels in common Kotlin.
[KitePDF](https://github.com/yuroyami/KitePDF) renders PDF pages.
