import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "id.mdd.ticketing.licenseissuer"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.mdd.ticketing.licenseissuer"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // ⭐ Signing — kebijakan SAMA dengan modul gate/loket: pakai keystore klien
    //   bila tersedia. Release build TANPA keystore harus GAGAL (lihat guard
    //   di bawah) — APK tanpa signature stable ditolak Android, dan kalau
    //   signature berubah belakangan Android menolak update.
    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.exists()) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }
    val hasReleaseKeystore = keystoreProps.getProperty("storeFile") != null
    val allowDebugSignedRelease =
        (project.findProperty("allowDebugSignedRelease") as String?)?.toBoolean() ?: false

    signingConfigs {
        create("release") {
            if (hasReleaseKeystore) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                logger.lifecycle("\u26A0\uFE0F  Release build memakai DEBUG key (pilot) - jangan dipakai produksi!")
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    // ⭐ GUARD: release build tanpa keystore klien harus GAGAL.
    tasks.matching { it.name == "assembleRelease" || it.name.endsWith("Release") && it.name.startsWith("assemble") }
        .configureEach {
            doFirst {
                if (!hasReleaseKeystore && !allowDebugSignedRelease) {
                    throw GradleException(
                        "\n" +
                        "  \u26D4 RELEASE BUILD butuh keystore klien (device-apps/keystore.properties).\n" +
                        "     Lihat: device-apps/keystore.properties.example\n" +
                        "     Untuk APK pilot sementara saja, tambahkan:\n" +
                        "        gradle assembleRelease -PallowDebugSignedRelease=true\n"
                    )
                }
            }
        }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
