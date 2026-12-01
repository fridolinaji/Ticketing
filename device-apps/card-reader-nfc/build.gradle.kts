plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "id.mdd.ticketing.cardreadernfc"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // ⭐ Modul ini adalah ADAPTER hardware (NFC built-in) — sejajar dengan
    //    `:card-reader-vendor` yang mengikat USB DECARD. Logika kartu tetap
    //    di `:shared` dan tidak pernah menyentuh kelas hardware langsung.
    implementation(project(":shared"))
    // ⭐ `SectorKeyProvider` (peng ekstrak kunci sektor dari libloket-lib.so)
    // berada di card-reader-vendor — dipakai NfcCardReader & NfcProbe.
    implementation(project(":card-reader-vendor"))

    //    BENDA dari `static_key1`/`static_key2` (lihat SectorKeyProvider).
    //    Tidak ada materi kunci lain yang duplikat di repo.

    testImplementation(libs.junit)
}
