// The Android device tests of the pixel modules. The Kotlin Toolchain has no device test task, so this
// Gradle build runs them. It resolves the modules by their coordinates from the local Maven repository:
// run `./kotlin publish mavenLocal -m <module> --non-transitive` in the repository root first.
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

include(":pixels", ":compose")
