# KiteCanvas

KiteCanvas is a Kotlin Multiplatform library that puts pixels and drawings on the screen of every platform. It is part of the Kite family.

**Status: early development. No version is released yet.** The plan is in the [issues](../../issues).

## Modules

KiteCanvas has three layers. A library gives its result to the layer that fits.

| Layer | Modules | Job | State |
|---|---|---|---|
| Pixels | `kitecanvas-pixels`, `kitecanvas-pixels-testkit`, `kitecanvas-pixels-skia`, `kitecanvas-pixels-compose` | Turn a pixel buffer into a platform image, and back. | In progress. The pixel buffer type exists. |
| Surface | `kitecanvas-surface`, `kitecanvas-surface-compose` | Host a native video or GPU surface in a platform view or in Compose. | Not started. |
| Vector | `kitecanvas-vector` | Draw paths and strokes in plain Kotlin, the same on every target. | Not started. |

## Contributing

[CONTRIBUTING.md](CONTRIBUTING.md) holds the rules for a change and the commands to run before a commit.

## License

Apache-2.0. See [LICENSE](LICENSE).
