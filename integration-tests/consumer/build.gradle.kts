plugins {
    // Kotlin shares the root classloader with the Android plugin.
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.kmp.library) apply false
}
