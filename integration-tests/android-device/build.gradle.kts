plugins {
    // Kotlin and the Compose compiler share the root classloader with the built-in Kotlin of AGP.
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.compose.compiler) apply false
}
