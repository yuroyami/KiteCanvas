// Depends on kitecanvas-pixels-testkit alone and uses the types of kitecanvas-pixels, so it compiles
// only when the testkit exports kitecanvas-pixels.
@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

val kitecanvasVersion = providers.gradleProperty("kitecanvasVersion").get()

kotlin {
    jvm()
    android {
        namespace = "io.github.yuroyami.kitecanvas.consumer.testkit"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 21
    }
    iosArm64()
    wasmJs { browser() }

    sourceSets {
        commonMain.dependencies {
            implementation("io.github.yuroyami:kitecanvas-pixels-testkit:$kitecanvasVersion")
        }
    }
}
