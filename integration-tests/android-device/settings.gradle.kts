// The Android device tests of the KiteCanvas modules. The Kotlin Toolchain has no device test task, so this
// Gradle build runs them. It resolves the pixel modules by their coordinates from the local Maven repository:
// run `./kotlin publish mavenLocal -m <module> --non-transitive` in the repository root first.
// The modules `surface`, `surface-compose` and `surface-pixels` compile the sources of the surface modules directly,
// because their tests use internal code.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "android-device"

dependencyResolutionManagement {
    repositories {
        // The KiteCanvas modules come only from the local build of this checkout.
        exclusiveContent {
            forRepository { mavenLocal() }
            filter { includeModuleByRegex("io\\.github\\.yuroyami", "kitecanvas-.*") }
        }
        google()
        mavenCentral()
    }
}

include(":pixels", ":compose", ":surface", ":surface-compose", ":surface-pixels")
