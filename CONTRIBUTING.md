# Contributing to KiteCanvas

KiteCanvas is a Kotlin Multiplatform library that puts pixels and drawings on the screen of every platform. This file holds the rules for a change and the commands to run before a commit.

## Layers and modules

KiteCanvas has three layers. A library gives its result to the layer that fits.

| Layer | Modules | Job |
|---|---|---|
| Pixels | `kitecanvas-pixels`, `kitecanvas-pixels-testkit`, `kitecanvas-pixels-skia`, `kitecanvas-pixels-compose`, `kitecanvas-pixels-browser` | Turn a pixel buffer into a platform image, and back. |
| Surface | `kitecanvas-surface`, `kitecanvas-surface-compose`, `kitecanvas-surface-pixels`, `kitecanvas-surface-natives-<platform>` | Host a native video or GPU surface in a platform view or in Compose, and show pixel frames on it. |
| Vector | `kitecanvas-vector` | Draw paths and strokes in plain Kotlin, the same on every target. |

The surface and vector modules build, but they are not published yet. Their publishing turns on in the release that ships their layer.

## The gate

Every change runs the JVM part of the gate. Then it runs the part for each kind of code that it touches. All of the commands must pass.

To work on one module, add `-m <module>`, for example `./kotlin test -p jvm -m kitecanvas-pixels`.

| The change touches | Run |
|---|---|
| Any code | `./kotlin test -p jvm` and `./kotlin check abi` |
| Common code or Android code | The Android host tests and `./kotlin check androidAbi` |
| Common code or Apple code | The macOS tests and `compileMetadataApple` |
| Common code or web code | `python3 scripts/web-tests/run.py` |
| A public declaration | The API check of each kind of dump (see "Public API") |
| `module.yaml`, `project.yaml`, a template or `libs.versions.toml` | The local publish and `python3 scripts/check-published.py` |

A Kotlin/Native build starts one compiler process for each target, and each process can use 3 GB of memory. Build only the platforms that your change touches, one module and one platform for each call. CI (`.github/workflows/ci.yml`) builds and tests the other platforms.

### JVM

```sh
./kotlin test -p jvm
./kotlin check abi
```

The JVM build needs zig 0.17 or later on the `PATH`. The `kitecanvas-surface-natives-<platform>` modules compile the C files in `native/` with `zig cc` for six desktop systems and CPUs. The `natives` build plugin in `build-plugins/natives` runs the command. Only those six modules hold native code.

### Android

The Android code has host tests. They run on the JVM with Robolectric, so they need no device and no emulator. They need the Android SDK in `ANDROID_HOME`:

```sh
./kotlin test -p android -m kitecanvas-pixels
./kotlin test -p android -m kitecanvas-pixels-compose
./kotlin build -p android
./kotlin check androidAbi
```

The tests run on SDK 26, 29 and 35. Below SDK 26, Robolectric does not run its native graphics: its bitmaps store straight alpha, which no device does. So the host tests do not cover `minSdk` 21 of `kitecanvas-pixels` and `minSdk` 24 of `kitecanvas-pixels-compose`. An emulator run covers them.

### Apple

The Apple code has native tests. On a Mac they run as a macOS program, with no simulator:

```sh
./kotlin test -p macosArm64 -m kitecanvas-pixels
```

`./kotlin build` and `./kotlin test` compile each platform on its own. The next command compiles the Apple code against the API that all Apple platforms share, so it finds a problem that only watchOS has:

```sh
./kotlin task :kitecanvas-pixels:compileMetadataApple
```

### Web

The web code has tests on JS, wasmJs and wasmWasi. `./kotlin test` cannot run the JS and wasmWasi tests, so a script runs them all. It runs the JS and wasmJs tests in headless Chrome, and the wasmWasi tests in Node. It needs Node and Python 3:

```sh
python3 scripts/web-tests/run.py
python3 scripts/web-tests/run.py --module kitecanvas-pixels --platform wasmJs
```

The toolchain links the JS tests of the modules that use Skia with no Skiko runtime. The script unpacks `skiko.mjs` and `skiko.wasm` from the Skiko runtime jar beside the test entry. It takes the jar from the Gradle cache or the Kotlin Toolchain cache, else it downloads the jar from Maven Central. The SHA-256 of the jar must match the one in Skiko's Gradle module file.

The run fails when a test fails, when a module runs no test, and when a test is ignored. It prints the Chrome version. It uses `$CHROME` when that is set, else the installed Google Chrome. CI uses the Chrome for Testing version that `scripts/web-tests/chrome-for-testing.txt` names.

### MuPDF fixtures

The vector module follows MuPDF where the PDF specification leaves a rule open, for example how nested clips combine. `kitecanvas-vector/test/MupdfFixtures.kt` holds small pages that MuPDF drew, and `MupdfRulesTest` compares our coverage with them. The tests need no MuPDF. To add a page or move to a new MuPDF version, edit `scripts/mupdf-fixtures/generate.py` and run it. It needs `mutool` on the `PATH`:

```sh
python3 scripts/mupdf-fixtures/generate.py
```

### Scenes

`SceneTest` draws a fixed set of 64 by 64 scenes and compares them with `SceneGoldens.kt`. Scenes without trigonometry must give the same pixels on every target, so the test compares a hash. Scenes with arcs or round caps may differ by one step per premultiplied channel. When a change moves pixels on purpose, record the scenes again on the JVM, then run the tests on the other targets:

```sh
KITECANVAS_RECORD_SCENES=$PWD/kitecanvas-vector/test/SceneGoldens.kt ./kotlin test -p jvm -m kitecanvas-vector
```

### Benchmark

`RasterBenchmarkTest` draws fixed scenes on `RasterSurface`, one of them at 1920 by 1080, and prints the time and the allocated bytes of each case. It fails when a case allocates more than its baseline in `BenchmarkBaseline.kt` plus 5 percent. It never checks the time, because machine load moves the time. Run it on its own:

```sh
./kotlin test -p jvm -m kitecanvas-vector --include-classes='*RasterBenchmarkTest'
```

When a change allocates more on purpose, or less, record the baseline again with the same command and `KITECANVAS_RECORD_BENCHMARK=$PWD/kitecanvas-vector/test@jvm/BenchmarkBaseline.kt` in front of it.

### Build files

A change to a `module.yaml`, `project.yaml`, a template or `libs.versions.toml` can change what a user downloads. Publish the five modules to the local Maven repository, then check the files:

```sh
./kotlin publish mavenLocal --non-transitive -m kitecanvas-pixels -m kitecanvas-pixels-testkit \
  -m kitecanvas-pixels-skia -m kitecanvas-pixels-compose -m kitecanvas-pixels-browser
python3 scripts/check-published.py
```

The publish compiles every platform of the modules at once. On a laptop, compile each native platform first, one module and one platform for each call, for example `./kotlin task :kitecanvas-pixels:compileIosArm64Release`.

The check reads each `.pom` and `.module` file. It checks the Maven Central fields, the version, the exported dependencies, every platform, the `minSdk` of each AAR, and that no surface or vector module is published.

The release zip may hold only the files that `scripts/central-files.txt` lists. When you add a platform to a published module, add the five files of each new artifact to that list. This check compares the list with the module files and needs no publish:

```sh
python3 scripts/check-published.py --central-list
```

`integration-tests/consumer` is a Gradle project that resolves the five modules by coordinates for the JVM, Android, iOS and wasmJs, as an app does. Build it after the local publish:

```sh
cd integration-tests/consumer
./gradlew --no-daemon --max-workers=2 build
```

With `-PkitecanvasRepository=<URL>` it reads another repository, for example a staged Maven Central deployment.

### Android device tests

The host tests do not run on a real Android renderer. `integration-tests/android-device` is a small Gradle build with instrumented tests for `kitecanvas-pixels` (module `pixels`, `minSdk` 21), `kitecanvas-pixels-compose` (module `compose`, `minSdk` 24), `kitecanvas-surface` (module `surface`, `minSdk` 24), `kitecanvas-surface-compose` (module `surface-compose`, `minSdk` 24) and `kitecanvas-surface-pixels` (module `surface-pixels`, `minSdk` 24). The Kotlin Toolchain has no device test task, so this build is Gradle.

The build reads the KiteCanvas modules from the local Maven repository. Publish them first, then start an emulator and run the tests:

```sh
./kotlin publish mavenLocal -m kitecanvas-pixels --non-transitive
cd integration-tests/android-device
./gradlew --no-daemon --max-workers=2 connectedAndroidTest
```

Publish `kitecanvas-pixels-testkit`, `kitecanvas-pixels-skia` and `kitecanvas-pixels-compose` the same way. A publish compiles every platform of the module, so compile each native platform first, one for each call.

The surface modules are not published yet. The modules `surface`, `surface-compose` and `surface-pixels` compile the sources of the surface modules directly. The module `surface-pixels` also reads `kitecanvas-pixels` and `kitecanvas-pixels-testkit` from the local Maven repository, so publish those two first:

```sh
cd integration-tests/android-device
./gradlew --no-daemon --max-workers=2 :surface:connectedAndroidTest :surface-compose:connectedAndroidTest :surface-pixels:connectedAndroidTest
```

### CI jobs

`.github/workflows/ci.yml` runs on each push to `main` and by hand. A commit with `[skip ci]` in its message, or a change to Markdown files alone, starts no run. Each platform of the published modules has a job that compiles it:

| Job | Compiles | Runs the tests of |
|---|---|---|
| `jvm` | `jvm`, `android` | `jvm`, `android` (host) |
| `linux` | `linuxX64`, `linuxArm64`, `androidNativeArm32`, `androidNativeArm64`, `androidNativeX64`, `androidNativeX86` | `linuxX64` |
| `windows` | `mingwX64` | `mingwX64` |
| `apple` | `macosArm64`, `iosSimulatorArm64`, and `iosArm64`, `tvosArm64`, `tvosSimulatorArm64` of `kitecanvas-surface` and `kitecanvas-surface-pixels`, and `iosArm64` of `kitecanvas-surface-compose` | `macosArm64`, `iosSimulatorArm64` (the surface modules: `macosArm64` only) |
| `web` | `js`, `wasmJs`, `wasmWasi` | `js`, `wasmJs`, `wasmWasi` (`kitecanvas-surface-compose`: none, it has no browser test) |
| `api` | every platform of every published module | none: it checks the klib API, links the iOS framework, publishes locally, checks the published files and builds the consumer project |
| `emulator` | the device tests | `android` on an emulator at API 21 and 37 |

### Targets that are only compiled

The tests of these targets do not run. Each target still compiles.

| Target | Modules | Why the tests do not run |
|---|---|---|
| `iosArm64`, `tvosArm64`, `watchosArm64`, `watchosDeviceArm64` | each module that has the target | They run only on a real device. |
| `iosSimulatorArm64` | `kitecanvas-pixels`, `-testkit`, `-skia`, `-compose`, `kitecanvas-surface`, `kitecanvas-surface-compose`, `kitecanvas-surface-pixels` | They need an iOS simulator. No run yet. |
| `iosX64` | `kitecanvas-pixels`, `-testkit`, `-skia`, `kitecanvas-surface`, `kitecanvas-surface-pixels` | It runs only on a Mac with an Intel processor. |
| `tvosSimulatorArm64`, `watchosSimulatorArm64` | each module that has the target, the surface modules included | No run on a tvOS or watchOS simulator. The Apple code is the same as on iOS. |
| `linuxX64`, `linuxArm64` | `kitecanvas-pixels`, `-testkit`, `-skia` | They need a Linux host. No run yet. |
| `mingwX64` | `kitecanvas-pixels`, `-testkit` | It needs a Windows host. No run yet. |
| `androidNativeArm32`, `androidNativeArm64`, `androidNativeX64`, `androidNativeX86` | `kitecanvas-pixels`, `-testkit` | They run only on an Android device or emulator. No run yet. |
| `android` on a device | `kitecanvas-pixels`, `-compose`, `kitecanvas-surface`, `kitecanvas-surface-compose`, `kitecanvas-surface-pixels` | The host tests run. The device tests in `integration-tests/android-device` have no run yet. |

When a change adds a test run for a target, update this table in the same change.

## Rules

1. No module depends on another Kite library.
2. `kitecanvas-pixels` and `kitecanvas-vector` use only the Kotlin standard library.
3. Code that needs Skia or Compose stays in the modules that have `skia` or `compose` in their name.
4. Every function that hands pixels to a platform has a pattern test. The pattern test sends a small test image through the function and back, and compares every pixel. The test image is in `kitecanvas-pixels-testkit`.
5. The KDoc of a function that hands pixels to a platform says if the function copies the pixels or wraps the caller's array.
6. A platform that no CI job compiles breaks without a sign. When you add a platform to a module, add it to CI in the same change.

## Public API

Explicit API mode is strict, so every public declaration needs an explicit visibility and a return type. Every public declaration also needs KDoc.

A change to the public API changes the committed dumps in `api/`. Update them and commit the diff with your change. Each check fails when the built API and the dump disagree, so a signature never changes by accident.

Each module has three kinds of dump:

| Dump | File | Update | Check |
|---|---|---|---|
| JVM | `api/jvm/<module>.api` | `./kotlin do updateAbi` | `./kotlin check abi` |
| Android | `api/android/<module>.api` | `./kotlin do updateAndroidAbi` | `./kotlin check androidAbi` |
| klib (native and web) | `api/<module>.klib.api` | `./kotlin do updateKlibAbi` | `./kotlin check klibAbi` |
| klib of `kitecanvas-pixels-browser` | `api/<module>.klib.api` | `./kotlin do updateKlibOnlyAbi` | `./kotlin check klibOnlyAbi` |

`kitecanvas-pixels-browser` has no JVM platform, and the JVM check needs one. So its klib dump has commands of its own, from `build-plugins/klib-abi-check`.

The Android commands read the Android classes. Run `./kotlin build -p android` first.

The klib commands read the klib of each platform in `klibPlatforms` of the module. Compile each klib first. Each native compile can use 3 GB of memory, so compile one module and one platform for each call:

```sh
./kotlin task :kitecanvas-pixels:compileMacosArm64Release
./kotlin task :kitecanvas-pixels:compileJs
```

`./kotlin show tasks` lists the compile task of each platform. Do not run a bare `./kotlin build` or `./kotlin build -p <native platform>` for this. Both start one compiler for each platform at the same time.

## Open work

Open work lives in the GitHub issues of this repository. Do not add planning files, task lists or work logs to the repository.

A commit that completes an issue names it in the commit body, one line per issue:

```text
Fixes #21
```

## Commit messages

Write the subject in lower case, as one plain sentence about what the commit does.

## License

KiteCanvas uses the Apache License 2.0. Your contribution uses the same license.
