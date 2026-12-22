// The device tests of the Android host of kitecanvas-surface.
// They use internal code of the module, so this module compiles its sources directly.
// Those sources use expect and actual, so this is a multiplatform module with one Android target.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
}

kotlin {
    android {
        namespace = "io.github.yuroyami.kitecanvas.devicetest.surface"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        // PixelCopy from a Surface needs API 24.
        minSdk = 24
        withDeviceTestBuilder { sourceSetTreeName = "test" }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    sourceSets {
        commonMain { kotlin.srcDir("../../../kitecanvas-surface/src") }
        androidMain { kotlin.srcDirs("../../../kitecanvas-surface/src@android", "../../../kitecanvas-surface/src@jvmAndAndroid") }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.activity)
            implementation(libs.kotlin.test)
            implementation(libs.androidx.test.core)
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.ext.junit)
        }
    }
}
