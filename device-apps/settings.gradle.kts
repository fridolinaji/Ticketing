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

// ⭐ Modul adapter NFC built-in (MifareClassic) — alternatif transport
//   reader yang TIDAK butuh kabel USB. Sesuai `Rencana-Flow-Kartu-Loket-Gate.md`:
//   engine USB DECARD adalah sumber seluruh keluhan hardware.
include(":card-reader-nfc")

// ⭐ Modul BRIDGE — 1 aplikasi, 2 mode (gate/loket), tanpa UI.
//   Menyediakan HTTP lokal 127.0.0.1:8xxx untuk web app (PWA).
include(":bridge")

// ⭐ APK gate
include(":gate")

// ⭐ APK diagnostik Gate (alat lapangan, S3 28 Des 2026).
include(":gate-diagnostic")

// ⭐ APK loket
include(":loket")

// ⭐ Modul APK PENERBIT LISENSI - alat publisher (BUKAN untuk klien).
//   Offline tanpa permission, private key tidak pernah ada di dalam APK.
include(":license-issuer")
