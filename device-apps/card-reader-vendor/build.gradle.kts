plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "id.mdd.ticketing.cardreadervendor"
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
}

dependencies {
    // ⭐ Modul ini SATU-SATUNYA yang terikat SDK reader vendor.
    //    Semua logika kartu ada di `:shared` dan tidak pernah menyentuh
    //    kelas vendor secara langsung.
    implementation(project(":shared"))

    // ⭐ Test guardrail integritas `.so` vendor ( checksum + symbol JNI ).
    testImplementation(libs.junit)
}
