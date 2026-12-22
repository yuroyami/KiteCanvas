# Targets and versions

## Targets

Each module builds for its own set of targets. A module that you add to a source set must build for every target
of that source set.

| Module | Targets |
|---|---|
| `kitecanvas-pixels` | 21: `jvm`, `android`, `iosArm64`, `iosSimulatorArm64`, `iosX64`, `macosArm64`, `tvosArm64`, `tvosSimulatorArm64`, `watchosArm64`, `watchosDeviceArm64`, `watchosSimulatorArm64`, `linuxX64`, `linuxArm64`, `mingwX64`, `androidNativeArm32`, `androidNativeArm64`, `androidNativeX64`, `androidNativeX86`, `js`, `wasmJs`, `wasmWasi` |
| `kitecanvas-pixels-testkit` | The same 21 |
| `kitecanvas-pixels-skia` | 11: `jvm`, `js`, `wasmJs`, `iosArm64`, `iosSimulatorArm64`, `iosX64`, `macosArm64`, `tvosArm64`, `tvosSimulatorArm64`, `linuxX64`, `linuxArm64` |
| `kitecanvas-pixels-compose` | 7: `jvm`, `android`, `js`, `wasmJs`, `iosArm64`, `iosSimulatorArm64`, `macosArm64` |
| `kitecanvas-pixels-browser` | 2: `js`, `wasmJs` |
| `kitecanvas-vector` | The same 21 as `kitecanvas-pixels` |
| `kitecanvas-surface` | 10: `jvm`, `android`, `iosArm64`, `iosSimulatorArm64`, `iosX64`, `tvosArm64`, `tvosSimulatorArm64`, `macosArm64`, `js`, `wasmJs` |
| `kitecanvas-surface-pixels` | The same 10 as `kitecanvas-surface` |
| `kitecanvas-surface-compose` | 7: `jvm`, `android`, `js`, `wasmJs`, `iosArm64`, `iosSimulatorArm64`, `macosArm64` |
| `kitecanvas-surface-natives-<platform>` | `jvm`. `<platform>` is `macos-arm64`, `macos-x64`, `linux-x64`, `linux-arm64`, `windows-x64` or `windows-arm64` |

On the targets with no platform image type, such as Linux, Windows, Android native and wasmWasi, `kitecanvas-pixels` gives the
buffer and its conversions only.

## Versions

| | Version |
|---|---|
| Kotlin | 2.5.0 |
| Compose Multiplatform (`kitecanvas-pixels-compose`, `kitecanvas-surface-compose`) | 1.13.0 |
| Skiko (`kitecanvas-pixels-skia`) | 0.156.1, the version that Compose Multiplatform 1.13.0 uses |
| kotlinx-browser (`kitecanvas-pixels-browser`, `kitecanvas-surface`) | 0.6.1 |
| JVM bytecode | 11 |
| Android `minSdk` | 21, and 24 for the Compose modules |

The Compose and Skia modules depend on these Compose and Skiko versions, so dependency resolution can raise the
versions in your app to them.

## The 0.x promise

- `PixelBuffer`, `PixelLayout` and `AlphaKind` stay compatible in every 0.x release.
- An API marked `@ExperimentalKiteCanvasApi` can change in any release.
- Any other break comes only in a minor release, such as 0.2.0. Its release notes show the API difference.

[CHANGELOG.md](https://github.com/yuroyami/KiteCanvas/blob/main/CHANGELOG.md) lists the changes of each release.
