// The device tests of kitecanvas-pixels-compose, at its minSdk.
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.compose.compiler)
}

val kitecanvasVersion = providers.gradleProperty("kitecanvasVersion").get()

android {
    namespace = "io.github.yuroyami.kitecanvas.devicetest.compose"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    testOptions { targetSdk = 37 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    androidTestImplementation("io.github.yuroyami:kitecanvas-pixels-compose:$kitecanvasVersion")
    androidTestImplementation("io.github.yuroyami:kitecanvas-pixels-testkit:$kitecanvasVersion")
    // The tear test shows a LiveImage with Image in a ComponentActivity.
    androidTestImplementation(libs.compose.foundation)
    androidTestImplementation(libs.androidx.activity.compose)
    androidTestImplementation(libs.kotlin.test)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
