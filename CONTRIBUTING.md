# Contributing to KiteCanvas

KiteCanvas is a Kotlin Multiplatform library that puts pixels and drawings on the screen of every platform. This file holds the rules for a change and the commands to run before a commit.

## Layers and modules

KiteCanvas has three layers. A library gives its result to the layer that fits.

| Layer | Modules | Job |
|---|---|---|
| Pixels | `kitecanvas-pixels`, `kitecanvas-pixels-testkit`, `kitecanvas-pixels-skia`, `kitecanvas-pixels-compose`, `kitecanvas-pixels-browser` | Turn a pixel buffer into a platform image, and back. |
| Surface | `kitecanvas-surface`, `kitecanvas-surface-compose` | Host a native video or GPU surface in a platform view or in Compose. |
| Vector | `kitecanvas-vector` | Draw paths and strokes in plain Kotlin, the same on every target. |

The surface and vector modules build, but they are not published yet. Their publishing turns on in the release that ships their layer.

## The gate

Run these commands before every commit. All of them must pass.

```sh
./kotlin build -p jvm
```

```sh
./kotlin test -p jvm
```

```sh
./kotlin check abi
```

To work on one module, add `-m <module>`, for example `./kotlin test -p jvm -m kitecanvas-pixels`.

The Android code has host tests. They run on the JVM with Robolectric, so they need no device and no emulator. They need the Android SDK in `ANDROID_HOME`. Run them when your change touches Android code or common code:

```sh
./kotlin test -p android -m kitecanvas-pixels
./kotlin test -p android -m kitecanvas-pixels-compose
```

The tests run on SDK 26, 29 and 35. Below SDK 26, Robolectric does not run its native graphics: its bitmaps store straight alpha, which no device does. So the host tests do not cover `minSdk` 21 of `kitecanvas-pixels` and `minSdk` 24 of `kitecanvas-pixels-compose`. An emulator run covers them.

A Kotlin/Native build starts one compiler process for each target, and each process can use 3 GB of memory. Build only the platforms that your change touches, for example `./kotlin build -m kitecanvas-pixels -p macosArm64`.

The Apple code has native tests. On a Mac they run as a macOS program, with no simulator. Run them when your change touches Apple code:

```sh
./kotlin test -p macosArm64 -m kitecanvas-pixels
```

`./kotlin build` and `./kotlin test` compile each platform on its own. The next command compiles the Apple code against the API that all Apple platforms share, so it finds a problem that only watchOS has:

```sh
./kotlin task :kitecanvas-pixels:compileMetadataApple
```

The web code has tests on JS, wasmJs and wasmWasi. `./kotlin test` cannot run the JS and wasmWasi tests, so a script runs them all. It runs the JS and wasmJs tests in headless Chrome, and the wasmWasi tests in Node. It needs Node and Python 3:

```sh
python3 scripts/web-tests/run.py
python3 scripts/web-tests/run.py --module kitecanvas-pixels --platform wasmJs
```

The modules that use Skia run their web tests on wasmJs only. The toolchain does not put the Skiko runtime beside their JS tests.

The run fails when a test fails, when a module runs no test, and when a test is ignored. It prints the Chrome version. It uses `$CHROME` when that is set, else the installed Google Chrome. CI uses the Chrome for Testing version that `scripts/web-tests/chrome-for-testing.txt` names.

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
