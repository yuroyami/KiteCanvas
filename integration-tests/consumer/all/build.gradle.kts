// Uses each published module except the JNI libraries, on the JVM, Android, iOS and wasmJs.
@file:OptIn(org.jetbrains.kotlin.gradle.ExperimentalWasmDsl::class)

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
}

val kitecanvasVersion = providers.gradleProperty("kitecanvasVersion").get()

kotlin {
    jvm()
    android {
        namespace = "io.github.yuroyami.kitecanvas.consumer"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 24
    }
    iosArm64()
    wasmJs { browser() }

    // kitecanvas-pixels-skia has every platform here except Android.
    applyDefaultHierarchyTemplate {
        common {
            group("skiko") {
                withJvm()
                withIos()
                withWasmJs()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation("io.github.yuroyami:kitecanvas-pixels-compose:$kitecanvasVersion")
            implementation("io.github.yuroyami:kitecanvas-pixels-testkit:$kitecanvasVersion")
            implementation("io.github.yuroyami:kitecanvas-surface-compose:$kitecanvasVersion")
            implementation("io.github.yuroyami:kitecanvas-surface-pixels:$kitecanvasVersion")
            implementation("io.github.yuroyami:kitecanvas-vector:$kitecanvasVersion")
        }
        getByName("skikoMain").dependencies {
            implementation("io.github.yuroyami:kitecanvas-pixels-skia:$kitecanvasVersion")
        }
        wasmJsMain.dependencies {
            implementation("io.github.yuroyami:kitecanvas-pixels-browser:$kitecanvasVersion")
        }
    }
}
