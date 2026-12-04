# KiteCanvas

KiteCanvas is a Kotlin Multiplatform library that puts pixels and drawings on the screen of every platform. It is part of the Kite family.

**Status: early development. No version is released yet.** The plan is in the [issues](../../issues).

## Modules

KiteCanvas has three layers. A library gives its result to the layer that fits.

| Layer | Modules | Job | State |
|---|---|---|---|
| Pixels | `kitecanvas-pixels`, `kitecanvas-pixels-testkit`, `kitecanvas-pixels-skia`, `kitecanvas-pixels-compose`, `kitecanvas-pixels-browser` | Turn a pixel buffer into a platform image, and back. | In progress. The pixel buffer, its conversions and the test kit exist. A buffer goes to a JVM `BufferedImage`, an Android `Bitmap`, an Apple `CGImage`, a Skia bitmap, a Compose `ImageBitmap` and a browser `ImageData`, and back. `LiveImage` is an experimental Compose image that takes a new frame on each write. The `ImageData` hand-off is experimental too. |
| Surface | `kitecanvas-surface`, `kitecanvas-surface-compose` | Host a native video or GPU surface in a platform view or in Compose. | Not started. Not published before 0.2.0. |
| Vector | `kitecanvas-vector` | Draw paths and strokes in plain Kotlin, the same on every target. | Not started. Not published before 0.3.0. |

## Install

0.1.0 is not on Maven Central yet. When it is, add the modules that you need:

```kotlin
dependencies {
    implementation("io.github.yuroyami:kitecanvas-pixels:0.1.0")
    implementation("io.github.yuroyami:kitecanvas-pixels-skia:0.1.0")
    implementation("io.github.yuroyami:kitecanvas-pixels-compose:0.1.0")
    implementation("io.github.yuroyami:kitecanvas-pixels-browser:0.1.0")
    testImplementation("io.github.yuroyami:kitecanvas-pixels-testkit:0.1.0")
}
```

## Compatibility in 0.x

- `PixelBuffer`, `PixelLayout` and `AlphaKind` stay compatible in every 0.x release.
- An API marked `@ExperimentalKiteCanvasApi` can change in any release.
- Any other break comes only in a minor release, such as 0.2.0. Its release notes show the API difference.

[CHANGELOG.md](CHANGELOG.md) lists the changes of each release.

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) holds the rules for a change and the commands to run before a commit.

## License

Apache-2.0. See [LICENSE](LICENSE).
