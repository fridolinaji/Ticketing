pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ticketing-device-apps"

// ⭐ Modul bersama: engine kartu, API client, antrean offline, crypto.
include(":shared")

// ⭐ Modul adapter vendor reader — SATU-SATUNYA modul terikat vendor.
include(":card-reader-vendor")

// ⭐ APK gate
include(":gate")

// ⭐ APK loket
include(":loket")
