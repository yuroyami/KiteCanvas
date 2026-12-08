// The device tests of the Android host of kitecanvas-surface.
// The surface modules are not published yet, so this module compiles their sources directly.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.yuroyami.kitecanvas.devicetest.surface"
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
    )
}

dependencies {
    androidTestImplementation(libs.androidx.activity)
    androidTestImplementation(libs.kotlin.test)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
