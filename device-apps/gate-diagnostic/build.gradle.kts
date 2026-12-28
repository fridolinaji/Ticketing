plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "id.mdd.ticketing.gatediagnostic"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.mdd.ticketing.gate.diagnostic"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // APK diagnostik = alat bantu internal/klien, bukan produksi ⇒
            // signed dengan key debug (dokumentasi eksplisit di Panduan).
            signingConfig = signingConfigs.getByName("debug")
        }
        debug {
            isMinifyEnabled = false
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
}

dependencies {
    // ⭐ Modul vendor: memberi BasicOper (driver DECARD) + lib native
    //    (dc_mobile_mate.so) untuk mencoba membuka reader.
    implementation(project(":card-reader-vendor"))

    testImplementation(libs.junit)
}
