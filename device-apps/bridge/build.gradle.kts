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
            // ⭐ Re-use `GateBarrierProtocol.kt` **byte-per-byte** dari modul gate.
            // File TIDAK dipindah & TIDAK diubah — hanya dimuat ke bridge.
            // (Modul `gate` adalah *application* → tidak bisa jadi dependency.)
            java.srcDir("../gate/src/main/java/id/mdd/ticketing/gate/hardware")
        }
    }
}

dependencies {
    // ⭐ Logika kartu (shared/card/*) — dipakai ulang, **tidak ditulis ulang**.
    implementation(project(":shared"))

    // ⭐ Bridge TANPA dependency runtime: hanya JDK (ServerSocket) + Kotlin stdlib.
    //  Tujuannya APK kecil & permukaan serang tetap kecil.
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
