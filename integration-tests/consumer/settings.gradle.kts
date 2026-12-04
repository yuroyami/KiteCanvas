// A consumer of the five published modules. It resolves them by coordinates and Gradle metadata, as an app
// does. By default it reads the local Maven repository: run `./kotlin publish mavenLocal` in the repository
// root first. With -PkitecanvasRepository=<URL> it reads that repository instead, for example a staged
// Maven Central deployment.
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "consumer"

val stagedRepository = providers.gradleProperty("kitecanvasRepository").orNull

dependencyResolutionManagement {
    repositories {
        // The KiteCanvas modules come only from the repository under test.
        exclusiveContent {
            forRepository {
                if (stagedRepository != null) maven { url = uri(stagedRepository) } else mavenLocal()
            }
            filter { includeModuleByRegex("io\\.github\\.yuroyami", "kitecanvas-.*") }
        }
        google()
        mavenCentral()
    }
}

include(":all", ":testkit-only")
