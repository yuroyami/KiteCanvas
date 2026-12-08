// The device tests of the Android part of kitecanvas-surface-compose.
// The surface modules are not published yet, so this module compiles their sources directly.
// Those sources use expect and actual, so this is a multiplatform module with one Android target.
plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.compiler)
}

kotlin {
    android {
        namespace = "io.github.yuroyami.kitecanvas.devicetest.surfacecompose"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 24
        withDeviceTestBuilder { sourceSetTreeName = "test" }.configure {
            instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        }
    }
    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }
    sourceSets {
        commonMain {
            kotlin.srcDirs("../../../kitecanvas-surface/src", "../../../kitecanvas-surface-compose/src")
            dependencies {
                implementation(libs.compose.foundation)
            }
        }
        androidMain {
            kotlin.srcDirs("../../../kitecanvas-surface/src@android", "../../../kitecanvas-surface/src@jvmAndAndroid", "../../../kitecanvas-surface-compose/src@android")
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.kotlin.test)
            implementation(libs.androidx.test.core)
            implementation(libs.androidx.test.runner)
            implementation(libs.androidx.test.ext.junit)
        }
    }
}
