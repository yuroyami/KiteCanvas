// The device tests of the Android client of kitecanvas-surface-pixels.
// The surface modules are not published yet, so this module compiles their sources directly.
// It reads kitecanvas-pixels and its test kit from the local Maven repository.
plugins {
    alias(libs.plugins.android.library)
}

val kitecanvasVersion = providers.gradleProperty("kitecanvasVersion").get()

android {
    namespace = "io.github.yuroyami.kitecanvas.devicetest.surfacepixels"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        // PixelCopy from a Surface needs API 24.
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    testOptions { targetSdk = 37 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    sourceSets.getByName("main").kotlin.srcDirs(
        "../../../kitecanvas-surface/src",
        "../../../kitecanvas-surface/src@android",
        "../../../kitecanvas-surface/src@jvmAndAndroid",
        "../../../kitecanvas-surface-pixels/src",
        "../../../kitecanvas-surface-pixels/src@android",
    )
    // The common tests of the module run on the device too.
    sourceSets.getByName("androidTest").kotlin.srcDirs("../../../kitecanvas-surface-pixels/test")
}

dependencies {
    implementation("io.github.yuroyami:kitecanvas-pixels:$kitecanvasVersion")
    implementation(libs.atomicfu)
    androidTestImplementation("io.github.yuroyami:kitecanvas-pixels-testkit:$kitecanvasVersion")
    androidTestImplementation(libs.androidx.activity)
    androidTestImplementation(libs.kotlin.test)
    // Maps kotlin.test.Test of the shared tests to JUnit 4.
    androidTestImplementation(libs.kotlin.test.junit)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
