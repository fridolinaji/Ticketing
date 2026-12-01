plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "id.mdd.ticketing.bridge"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        testOptions.targetSdk = 35
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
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

    sourceSets {
        getByName("main") {
            // ⭐ P0-1 — `GateBarrierProtocol.kt` kini tinggal di modul `:shared`
            // (byte-per-byte sama, package sama) supaya bisa dipakai gate DAN
            // bridge tanpa kelas dobel saat digabung ke satu APK.
        }
    }
}

dependencies {
    // ⭐ Logika kartu (shared/card/*) — dipakai ulang, **tidak ditulis ulang**.
    implementation(project(":shared"))
    implementation(project(":card-reader-vendor"))

    // ⭐ Bridge TANPA dependency runtime: hanya JDK (ServerSocket) + Kotlin stdlib.
    //  Tujuannya APK kecil & permukaan serang tetap kecil.
    implementation(libs.kotlinx.coroutines.android)

    // ⭐ P0-1 — DeviceConfig (shared) memakai DataStore Preferences.
    implementation(libs.datastore.preferences)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
