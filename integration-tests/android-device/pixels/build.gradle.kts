// The device tests of kitecanvas-pixels and kitecanvas-pixels-testkit, at the minSdk of kitecanvas-pixels.
plugins {
    alias(libs.plugins.android.library)
}

val kitecanvasVersion = providers.gradleProperty("kitecanvasVersion").get()

android {
    namespace = "io.github.yuroyami.kitecanvas.devicetest"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 21
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    testOptions { targetSdk = 37 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    androidTestImplementation("io.github.yuroyami:kitecanvas-pixels:$kitecanvasVersion")
    androidTestImplementation("io.github.yuroyami:kitecanvas-pixels-testkit:$kitecanvasVersion")
    androidTestImplementation(libs.kotlin.test)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
