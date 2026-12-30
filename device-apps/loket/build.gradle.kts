import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "id.mdd.ticketing.loket"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.mdd.ticketing.loket"
        minSdk = 24
        targetSdk = 35
                // ⭐ Fix pairing huruf besar (kode ditolak padahal baru).
        // ⭐⭐ 30 Des 2026 — naikkan ke 8/0.3.6: build 7/0.3.5 sudah dipakai
        // (terpasang di tablet uji & dikirim ke klien) ⇒ versi wajib beda.
        versionCode = 10
        versionName = "0.3.8"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // ⭐⭐⭐ ABI — WAJIB hanya armeabi-v7a.
        //
        // Library native VENDOR (`libnative-lib.so`, `libdc_mobile_mate.so`, ...)
        // HANYA ada build armeabi-v7a — tidak ada build arm64-v8a.
        //
        // ⚠️⚠️ Kalau APK ini ikut memuat folder `lib/arm64-v8a/` (mis. dari
        // AndroidX seperti `libdatastore_shared_counter.so`), Android akan
        // menetapkan `primaryCpuAbi=arm64-v8a` dan **TIDAK** mengekstrak lib
        // armeabi-v7a ⇒ `System.loadLibrary("native-lib")` GAGAL di tablet arm64.
        //
        // Gejalanya sangat menyesatkan: parity check return false tanpa log ⇒
        // UI menampilkan "Parity gagal: kunci native tidak cocok dengan material
        // server" — padahal penyebabnya library native tidak termuat sama sekali.
        // (Bukti 30 Des 2026: D2 Mini arm64-v8a, APK v0.3.4.)
        //
        // Fix: APK harus PAKET armeabi-v7a SAJA. Tablet arm64 tetap jalan karena
        // OS mendukung proses 32-bit (ro.product.cpu.abilist memuat armeabi-v7a).
        //
        // Verifikasi setelah build: `python3 device-apps/tools/check-apk-abi.py <apk>`
        ndk {
            abiFilters += listOf("armeabi-v7a")
        }
    }


    // ⭐⭐⭐ `android.util.Log` tidak di-mock di unit test JVM ⇒ crash
    //   "Method w in android.util.Log not mocked". Modul `shared` sudah
    //   pakai `isReturnDefaultValues = true`; LOKET harus sama supaya
    //   kode produksi yang logging (mis. `NativeCardActivator`) bisa
    //   diuji di unit test.
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    // ⭐ P0-1 — signing APK.
    // Kalau `keystore.properties` tersedia (kunci klien) → dipakai.
    //
    // ⭐⭐ P1 — WAJIB ada keystore untuk release build. Alasannya:
    //   1. APK tanpa signature → Android menolak install.
    //   2. Yang lebih penting: kalau signature-nya NANTI BERUBAH, Android
    //      menolak update → APK lama harus di-uninstall → **data lisensi,
    //      cache master data, dan antrean offline ikut HILANG**.
    //   3. Debug key itu PUBLIK diketahui semua orang (password "android")
    //      → tidak boleh jadi tanda tangan produksi.
    //   ⇒ release build TIDAK BOLEH diam-diam fallback ke debug key.
    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties().apply {
        if (keystorePropsFile.exists()) {
            keystorePropsFile.inputStream().use { load(it) }
        }
    }
    val hasReleaseKeystore = keystoreProps.getProperty("storeFile") != null
    // Opt-in eksplisit untuk APK pilot (signature debug) — harus conscious.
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
            // ⭐ Signed dengan kunci klien bila tersedia.
            // ⭐ Kalau TIDAK ada → BUILD GAGAL (kecuali opt-in eksplisit).
            signingConfig = if (hasReleaseKeystore) {
                signingConfigs.getByName("release")
            } else {
                logger.lifecycle("⚠️  Release build memakai DEBUG key (pilot) — jangan dipakai produksi!")
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    // ⭐⭐ P1 — GERUNG WAJIB: release build TANPA keystore klien harus GAGAL.
    //
    //   Ditaruh di level TASK (bukan saat konfigurasi) supaya:
    //     • `assembleDebug` tetap jalan normal (tidak terganggu) ✓
    //     • `assembleRelease` baru gagal — dan gagal SEBELUM APKproduced ✓
    //
    //   Kenapa wajib: debug key itu publik diketahui semua orang (password
    //   "android") ⇒ APK produksi signed dengan debug key bisa ditiru /
    //   di-"update" orang lain. Dan kalau signature berubah belakangan,
    //   Android menolak update ⇒ APK lama harus di-uninstall ⇒ data lisensi,
    //   cache master data, dan antrean offline ikut hilang.
    tasks.matching { it.name == "assembleRelease" || it.name.endsWith("Release") && it.name.startsWith("assemble") }
        .configureEach {
            doFirst {
                if (!hasReleaseKeystore && !allowDebugSignedRelease) {
                    throw GradleException(
                        "\n" +
                        "  ⛔ RELEASE BUILD butuh keystore klien (device-apps/keystore.properties).\n" +
                        "     Lihat: device-apps/keystore.properties.example\n" +
                        "          device-apps/tools/generate-keystore.sh\n" +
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

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

dependencies {
    implementation(project(":shared"))

    // ⭐ P0-1 — modul BRIDGE (HTTP lokal 127.0.0.1:8xxx).
    // Tanpa depend ini, service/receiver bridge TIDAK ikut ter-merge ke APK
    // ⇒ PWA tidak bisa buka gerbang / cetak struk di tablet.
    implementation(project(":bridge"))

    // ⭐⭐ F8.2b — adapter reader vendor (DECARD USB host transport).
    // Modul ini SATU-SATUNYA yang terikat vendor `.so`; modul `loket`
    // hanya boleh bicara interface `CardReader` milik kita.
    implementation(project(":card-reader-vendor"))

    // ⭐⭐ Adapter NFC built-in (MifareClassic) — jalur transport TANPA
    // kabel. Menghapus seluruh keluhan hardware reader DECARD USB:
    // dialog allow berulang, re-enumerate tiap ~74 detik, `dc_open = -1`.
    // Sesuai `Rencana-Flow-Kartu-Loket-Gate.md` (Opsi A).
    implementation(project(":card-reader-nfc"))

    // ⭐ BOM Compose WAJIB dipakai sebagai platform — tanpa ini library
    //   Compose tidak punya versi dan build gagal.
    implementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    // ⭐⭐ Test ViewModel butuh `runTest` / `StandardTestDispatcher` untuk
    // menguji debounce validasi kartu (LoketCardValidationDebounceTest).
    testImplementation(libs.kotlinx.coroutines.test)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
