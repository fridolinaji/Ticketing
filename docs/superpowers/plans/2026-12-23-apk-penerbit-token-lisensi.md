# APK Penerbit Token Lisensi — Implementation Plan

> **For Hermes:** Use subagent-driven-development skill to implement this plan task-by-task.
> Pain Aji: jangan pakai sub-agent — eksekusi inline di sesi ini, satu commit per fase.

**Goal:** Mengganti penerbitan lisensi yang harus lewat script terminal dengan **satu APK Android** di mana durasi lisensi bisa dipilih bebas (Hari / Minggu / Bulan / Tahun), tanpa mengubah server klien sama sekali.

**Architecture:** Modul Android baru `:license-issuer` — **offline, tanpa permission INTERNET**. APK **tidak memuat private key sama sekali (0 byte)**: kunci penerbit di-*install* satu kali dari file PEM yang dipilih user, dienkripsi AES-256-GCM dengan passphrase, dan disimpan di storage privat app. Form memuat merchant + durasi + periode → payload JSON → tanda tangan RSA-SHA256 → kode `LIC1.<payload>.<signature>` (format identik dengan sekarang). Server klien **tidak disentuh**: ia sudah bisa membuat lisensi dari kode bertanda tangan via `ManualCodeProvider::redeem()`.

**Tech Stack:** Kotlin 2.0.21 · AGP 8.7.3 · Compose Material 3 · `java.security`/`javax.crypto` (stdlib) · minSdk 24 / targetSdk 35 · JDK 17 · Gradle 8.13 (binary di luar repo).

---

## 💡 Konsep

### 1. Masalah yang diselesaikan

Saat ini penerbitan lisensi butuh terminal + export env + file private key di disk:

```bash
export LICENSE_ISSUER_KEY_ID=k202601
export LICENSE_ISSUER_PRIVATE_KEY_PATH=/home/hype_amd/secrets/ticketing-license-issuer/issuer-private-k202601.pem
bash tools/license-vendor/issue-license.sh --merchant=1 --months=1      # bulanan
php  tools/license-vendor/issue-license-days.php --merchant=1 --days=7 --out=/tmp/x   # harian
```

Dua script terpisah (bulan & hari), durasi kaku, dan private key harus ada di disk mesin.

### 2. Tiga aturan yang tidak boleh dilanggar

| # | Aturan | Kenapa |
|:-:|:--|:--|
| 1 | **APK tidak boleh memuat private key** (0 byte) | Aturan eksplisit `backend/config/license.php`: *"Server klien TIDAK BOLEH punya private key — kalau ada, klien bisa menerbitkan lisensi sendiri dan nilai komersial lisensi hilang."* APK sangat mudah dibongkar (jadx/apktool). Isi APK bocor ⇒ hanya Public key. |
| 2 | **Server klien tidak boleh disentuh** | Kode `LIC1.` yang ditandatangani sudah cukup: `ManualCodeProvider::redeem()` membuat/memperbarui baris `licenses` dari payload. Nol perubahan DB/API di klien. |
| 3 | **Format kode & payload harus identik** | `LicenseSigner::verify()` di klien mewajibkan field `v, merchant_id, period, starts_at, not_after` dan `key_id` yang cocok dengan trusted key. Selisih satu byte ⇒ kode ditolak. |

### 3. Alur penggunaan (4 langkah)

```
① PASANG KUNCI (sekali)     ② ISI FORM         ③ TERBITKAN         ④ KIRIM KE KLIEN
   pilih .pem + passphrase  →  merchant,       →  sign RSA →        →  tempel di
   → AES-256-GCM →          durasi, periode   →  kode tampil        /admin/license
     storage privat app       →  [Terbitkan]     →  [Salin]            → redeem ✅
```

### 4. Kenapa kunci "di-install", bukan "dibundel"

| Opsi | Private key di APK? | Infra baru | Putusan |
|:--|:--|:--|:--|
| **A. Bundel PEM polos di `assets/`** | ya, plaintext | tidak | ❌ ditolak — APK bisa dibongkar ⇒ klien bisa menerbitkan lisensi sendiri ⇒ nilai komersial lisensi hilang |
| **B. Pasang kunci dari file PEM → storage privat app (AES-256-GCM + passphrase)** | tidak (0 byte) | tidak | ⭐ **dipilih** — APK bocor = nol material kunci; tetap offline & tanpa hosting baru |
| **C. APK → API penerbit di server** | tidak | ya (host + TLS + allowlist) | ⏸ cadangan — naik kelas kalau trigger terjadi: **"APK hilang / perangkat diruduh"** atau **"perlu penerbitan otomatis tanpa terminal"**. Konsekuensinya panjang, jadi bukan default. |

⭐ Yang dijamin di Opsi B: `unzip -p app-release.apk | strings | grep -c "BEGIN PRIVATE KEY"` → **0**. Kunci hanya pernah ada di storage privat app (hanya APK terpasang di perangkat itu yang bisa baca).

---

## 🎯 Sebelum vs Sesudah

| Fitur | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Cara terbitkan lisensi | 3 baris terminal + 2 export env + private key di disk | buka APK → isi durasi → tap "Terbitkan" → kode di layar |
| Durasi | bulanan (`--months`, maks 120) **atau** harian (`--days`, maks 365) — dua script | 1 form: unit **Hari / Minggu / Bulan / Tahun** + jumlah 1..3650 |
| Periode (`licenses.period`) | hardcoded `Y-m` | editable (maks 20 char, default `Y-m`) + peringatan menimpa |
| Private key | file PEM mode 600 di mesin penerbit | di-install 1× → storage privat app (AES-256-GCM); **APK 0 byte key** |
| Keluaran | stdout terminal / file mode 600 | di layar + tombol **Salin** + tombol **Simpan ke file** |
| Server klien | — | **tidak disentuh** (nol migrasi, nol endpoint) |
| Waktu per penerbitan | ±3 menit | ±20 detik |
| Jejak audit penerbitan | event `license_events` di server penerbit | **tidak ada** (lihat 🚫 Di luar scope) |

---

## 🗃️ Database

### ⭐ TIDAK ADA perubahan database

| Sisi | Tabel/kolom | Perubahan |
|:--|:--|:--|
| Server klien | — | **NOL**. Tidak ada migrasi, tidak ada INSERT/UPDATE, tidak ada endpoint baru. |
| Server penerbit | — | **NOL**. APK tidak butuh database apa pun. |
| APK | — | **NOL**. Key & preferensi disimpan sebagai file di storage privat app, bukan SQLite/Room. |

**Justifikasi (PROVEN):** kode bertanda tangan adalah "grant mandiri". `ManualCodeProvider::redeem()` (server klien) melakukan `upsertLicense($payload, $merchantId, $code)` ⇒ baris `licenses` dibuat dari isi payload + `grant_code` disimpan. Server klien butuh **public key saja** — sudah punya di `D:\Aplikasi\Ticketing\license\trusted-keys.json`.

### Tabel yang HANYA dibaca (untuk konteks, tidak diubah)

| Tabel | Kolom relevan | Fakta live (23 Des 2026) |
|:--|:--|:--|
| `licenses` | `period` | `character varying(20)` NOT NULL |
| `licenses` | UNIQUE | `licenses_merchant_id_period_key (merchant_id, period)` — **1 lisensi per merchant per periode** |
| `licenses` | `grant_code`, `grant_key_id` | sumber kebenaran status lisensi (F8.3, `require_signed_grant=true` di production) |
| `licenses` | `starts_at`, `not_after` | baris live: `2026-12-21 00:00+07` → `2026-12-28 23:59:59+07` |
| `merchants` | `id`, `code`, `name` | live: `id=1`, `code=taman-kyai-langgeng`, `name=Taman Wahana Ecopark` |

### ⚠️ Konsekuensi yang WAJIB diketahui pengguna

**Periode yang sama = menimpa, bukan menambah.** `upsertLicense()` memakai `(merchant_id, period)` sebagai kunci upsert ⇒ kalau Aji menerbitkan 2 kode dengan periode `2026-12`, kode kedua **mengganti** `not_after` baris pertama di server klien (tidak menambah lisensi kedua).

Mitigasi di UI (wajib, bukan opsional):
1. Field **Periode** editable ⇒ Aji bisa memberi periode berbeda bila memang ingin baris terpisah.
2. **Kotak peringatan** di bawah form: *"Kode dengan periode yang sama akan MENGGANTI lisensi periode tersebut di server klien."*
3. Teks masa berlaku selalu ditampilkan sebelum penerbitan ⇒ Aji bisa memastikan tidak shortening tanpa sengaja.

---

## 🖥️ Tampilan

### Layar 1 — Pasang Kunci (muncul hanya kalau kunci belum ada)

```
┌────────────────────────────────────────────┐
│  🔐  Penerbit Lisensi              v0.1.0   │
├────────────────────────────────────────────┤
│  ⚠️ Kunci penerbit belum terpasang.        │
│     Tanpa kunci, kode tidak bisa ditandatangani. │
│                                            │
│  Berkas kunci   [ Pilih file .pem ]       │
│                 issuer-private-k202601.pem  │
│                                            │
│  Passphrase    [ •••••••••••••••• ]         │
│                                            │
│           [  Pasang Kunci  ]               │
│                                            │
│  ℹ️ Kunci dienkripsi (AES-256-GCM) lalu     │
│     disimpan di penyimpanan privat aplikasi.│
│     Private key TIDAK ada di dalam APK.     │
│     Passphrase tidak pernah disimpan.      │
└────────────────────────────────────────────┘
```

### Layar 2 — Terbitkan (setelah kunci terpasang)

```
┌────────────────────────────────────────────┐
│  🔐  Penerbit Lisensi              v0.1.0   │
├────────────────────────────────────────────┤
│  Kunci penerbit: k202601   ✅ terpasang      │
│  [ Hapus Kunci ]                            │
│                                            │
│  Merchant         [ 1 ▾  Taman Wahana…  ]  │
│  Durasi           [  1  ] [ Bulan ▾ ]      │
│  Mulai            23 Des 2026 (WIB)        │
│  Periode          [ 2026-12 ]              │
│  Device (opsional)[                     ]   │
│                                            │
│  Berlaku 23 Des 2026 00:00 → 23 Jan 2027 23:59:59 │
│                                            │
│       [  🔑  Terbitkan Kode  ]              │
│                                            │
│  ⚠️ Periode 2026-12 akan MENGGANTI lisensi  │
│     periode tersebut di server klien.      │
├────────────────────────────────────────────┤
│  ✅ Kode terbit (512 karakter)             │
│  ┌──────────────────────────────────────┐  │
│  │ LIC1.eyJ2IjoxLCJtbmVy…               │  │
│  └──────────────────────────────────────┘  │
│  [ 📋 Salin ]        [ 💾 Simpan ke File ] │
└────────────────────────────────────────────┘
```

### Layar 3 — Error

| Situasi | Pesan di layar |
|:--|:--|
| Passphrase salah saat pasang/decrypt | "Passphrase salah atau berkas kunci rusak." (tanpa stack trace) |
| Berkas bukan PEM private key | "Berkas ini bukan private key PEM yang valid." |
| Durasi di luar 1..3650 | "Durasi harus antara 1 dan 3650." |
| Periode > 20 karakter | "Periode maksimal 20 karakter." |
| Kunci belum terpasang | "Pasang kunci penerbit dulu." + tombol ke Layar 1 |

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:--|:--|
| 1 | `device-apps/settings.gradle.kts` | `+ include(":license-issuer")` |
| 2 | `device-apps/license-issuer/build.gradle.kts` | **BARU** — `namespace/applicationId = id.mdd.ticketing.licenseissuer`, `versionCode 1`, `versionName 0.1.0`, minSdk 24, targetSdk 35, release wajib signed (pola sama `gate/build.gradle.kts`) |
| 3 | `device-apps/license-issuer/src/main/AndroidManifest.xml` | **BARU** — 1 activity, **tanpa permission INTERNET** |
| 4 | `device-apps/license-issuer/src/main/java/id/mdd/ticketing/licenseissuer/LicensePayload.kt` | **BARU** — data class payload + serializer JSON compact dengan urutan key tetap (`v, merchant_id, period, starts_at, not_after, issued_at, code_id, key_id`) |
| 5 | `…/LicenseTokenBuilder.kt` | **BARU** — bangun payload → `Signature.getInstance("SHA256withRSA")` → `Base64.getUrlEncoder().withoutPadding()` → `LIC1.<p>.<s>` |
| 6 | `…/IssuerKeyStore.kt` | **BARU** — pasang/baca key: PBKDF2-HMAC-SHA256 (200.000 iterasi) + AES-256-GCM; simpan `filesDir/issuer-key.bin`; hapus kunci |
| 7 | `…/DurationSpec.kt` | **BARU** — unit (Hari/Minggu/Bulan/Tahun) + jumlah → `startsAt`/`notAfter` (WIB) + teks ringkas |
| 8 | `…/LicenseIssuerScreen.kt` + `…/MainActivity.kt` | **BARU** — UI Compose 2 layar + state di `MainActivity` (tanpa ViewModel library agar dependency tetap minimum) |
| 9 | `device-apps/license-issuer/src/test/java/…/LicenseTokenBuilderTest.kt` | **BARU** — bentuk kode, base64url, payload, Field wajib |
| 10 | `…/DurationSpecTest.kt` | **BARU** — semantik unit, clamping bulan (31 Jan + 1 bulan), WIB |
| 11 | `…/IssuerKeyStoreTest.kt` | **BARU** — roundtrip enkripsi, passphrase salah ditolak |
| 12 | `deploy/scripts/verify-license-apk-token.php` | **BARU** — cross-check offline: verifikasi signature APK dengan **public key** (`openssl_verify`) + bandingkan signature vs `openssl_sign` PHP |
| 13 | `deploy/docs/Panduan-APK-Penerbit-Lisensi.md` | **BARU** — panduan publisher (bukan untuk klien) |
| 14 | `device-apps/README.md` | `+` 1 baris: modul `:license-issuer` + catatan "tidak untuk klien" |
| 15 | `docs/superpowers/plans/2026-12-23-apk-penerbit-token-lisensi.md` | plan ini (sudah ada) |
| 16 | `deploy/scripts/build-apk-package.sh` | **TIDAK diubah** — paket untuk klien (`staging-apk-client`) **dilarang** memuat APK lisensi. Dicatat sebagai keputusan, bukan perubahan. |

**File yang TIDAK boleh ikut berubah (working tree pre-existing):** `device-apps/bridge/**`, `device-apps/card-reader-vendor/**`, `device-apps/loket/src/main/AndroidManifest.xml`, `device-apps/loket/**/LoketCardCoordinator.kt` + test-nya. Semua perubahan lokal itu harus tetap **unstaged** saat commit.

---

## 📋 Urutan Eksekusi

> Semua perintah Android memakai env eksplisit (repo **tidak** punya `gradlew`):
> `export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk`
> `GRADLE=/home/hype_amd/gradle-8.13/bin/gradle`
> Flutter/Node tidak dipakai.

### Fase 0 — Baseline (ukur, catat, janganskip)

**Tujuan:** angka pembanding sebelum ada perubahan.

| # | Perintah | Expected (TERUKUR 23 Des 2026) |
|:-:|:--|:--|
| 0.1 | `cd backend && php artisan test --testsuite=Feature` | **837 passed, 1 skipped, 0 failures** |
| 0.2 | `cd device-apps && $GRADLE :shared:test :gate:test :loket:test` | shared 446 + gate 124 + loket 142 = **712 test, 0 failure, 0 error** |

**Stop condition:** kedua angka tertulis di Phase 0 plan (tempel di baris di atas kalau berbeda). Modul baru tidak boleh mengubah angka modul lain — kalau berubah, itu regresi.

⚠️ Test backend **HARUS serial** (satu suite per proses). Menjalankan dua suite berbaris pada DB `ticketing_test` yang sama menghasilkan failure palsu.

### Fase 1 — Skeleton modul + wiring Gradle

**Files:** #1, #2, #3

1. `device-apps/settings.gradle.kts` → tambahkan `include(":license-issuer")` + komentar 1 baris.
2. `device-apps/license-issuer/build.gradle.kts` → salin **pola persis** `gate/build.gradle.kts` (signing release WAJIB pakai `keystore.properties`, guard "release build tanpa keystore = GAGAL", `testOptions.unitTests.isReturnDefaultValues = true`, Java 17, Compose BOM). Dependencies: **hanya** `libs.androidx.core.ktx`, `activity.compose`, `compose.material3`, `compose.ui`, `lifecycle.runtime.ktx`, `libs.junit` — **TIDAK** `:shared`, **TIDAK** `:bridge`, **TIDAK** network lib.
3. `AndroidManifest.xml` → 1 activity `MainActivity`, `exported=true`, `android:label="Penerbit Lisensi"`, **tanpa `<uses-permission>`**.

**Verifikasi:**
```bash
cd device-apps && $GRADLE :license-issuer:assembleDebug
```
Expected: `BUILD SUCCESSFUL`, APK debug muncul di `device-apps/license-issuer/build/outputs/apk/debug/`.

**Stop condition:** build hijau + `aapt dump permissions` APK debug → **0 permission**.

**Commit:** `feat(license-issuer): skeleton modul APK penerbit lisensi`

### Fase 2 — Inti token (TDD, JVM) — DurationSpec, payload, signer

**Files:** #4, #5, #7 + test #9, #10

Task 2.1 — `DurationSpecTest` (RED): tulis test lebih dulu
- `1 Bulan` dari `2026-12-23` ⇒ `startsAt 2026-12-23T00:00+07:00`, `notAfter 2027-01-23T23:59:59+07:00`
- `7 Hari` ⇒ `notAfter 2026-12-30T23:59:59+07:00` (⭐ sama dengan `issue-license-days.php --days=7`)
- `1 Tahun` ⇒ `2027-12-23T23:59:59+07:00`
- `2 Minggu` ⇒ `+14 hari`
- **Clamping bulan:** mulai `2026-01-31` + 1 bulan ⇒ `2026-02-28` (PHP `addMonths` juga clamp ⇒ sama)
- Durasi 0 / 3661 ⇒ ditolak
- Timezone: hasil selalu `+07:00` walau mesin di UTC

Task 2.2 — `DurationSpec` (GREEN): implementasi minimal sampai hijau.

Task 2.3 — `LicenseTokenBuilderTest` (RED):
- payload JSON compact, **urutan key persis**: `v, merchant_id, period, starts_at, not_after, issued_at, code_id, key_id`
- kode berbentuk `LIC1.<A>.<B>`; A & B hanya `[A-Za-z0-9_-]`, **tanpa `=`**
- `b64uDecode(A)` = payload bytes; `b64uDecode(B)` = signature sepanjang 256 byte (RSA-2048)
- field wajib `v, merchant_id, period, starts_at, not_after` **ada**

Task 2.4 — `LicenseTokenBuilder` (GREEN):
- `payloadJson()` dibangun manual (bukan `org.json`/`kotlinx` otomatis) ⇒ urutan key & escaping terkontrol; semua nilai ASCII (angka + ISO-8601) ⇒ identik dengan `json_encode(..., JSON_UNESCAPED_SLASHES|JSON_UNESCAPED_UNICODE)` PHP
- `sign()` → `KeyFactory.getInstance("RSA")` + `PKCS8EncodedKeySpec` (PEM penerbit = **PKCS#8**, header `-----BEGIN PRIVATE KEY-----`) + `Signature.getInstance("SHA256withRSA")`
- base64url: `Base64.getUrlEncoder().withoutPadding()` (Java sudah pakai `-_`, tanpa `=`) ⇒ identik dengan `rtrim(strtr(base64_encode($r,'+/','-_'),'=')` PHP

Task 2.5 — **Cross-check dengan PHP (wajib,nalis offline):** `deploy/scripts/verify-license-apk-token.php`
- Ambil payload & signature dari test APK (file fixture di `build/`), verifikasi dengan **public key** penerbit: `openssl_verify($raw, $sig, $pub, 'sha256')` → harus **1**
- Bandingkan dengan `openssl_sign($raw, $sig2, 'sha256', $priv)` ⇒ signature **harus identik** (bukti PKCS#1 v1.5 deterministik & urutan argumen benar di kedua sisi)
- **Perhatian urutan argumen `openssl_sign`:** PHP lokal = 8.5 (urutan baru: `$data, &$sig, $priv, $algo`), server klien = 8.2 (urutan lama). Skrip WAJIB mendeteksi lewat `ReflectionFunction` seperti `LicenseSigner::detectSignArgOrder()` — jangan hardcode satu urutan.

**Verifikasi:**
```bash
cd device-apps && $GRADLE :license-issuer:test
cd backend && php ../deploy/scripts/verify-license-apk-token.php
```
Expected: test hijau; skrip prints `SIGNATURE_MATCH|1` dan `IDENTICAL|true`.

**Stop condition:** signature APK == signature PHP untuk payload yang sama (bukan "verifikasi saja").

**Commit:** `feat(license-issuer): issuer token RSA + durasi custom (TDD)`

### Fase 3 — IssuerKeyStore (install/enkripsi/dekripsi/hapus) — TDD

**Files:** #6 + test #11

Task 3.1 — `IssuerKeyStoreTest` (RED):
- roundtrip: pasang key (PEM fixture) → baca lagi → **byte identik** dengan file asli
- passphrase salah ⇒ `InvalidPassphraseException` (exception kustom), **bukan** `AEADBadTagException` mentah
- file bukan PEM ⇒ `InvalidKeyFileException`
- "hapus kunci" ⇒ file `filesDir/issuer-key.bin` hilang
- file terenkripsi **tidak** mengandung string `BEGIN PRIVATE KEY` (asersi anti-regresi)

Task 3.2 — implementasi:
- Format file: `magic "LICKEY1" (8B) | salt 16B | iv 12B | ciphertext+tag`
- KDF: `PBKDF2WithHmacSHA256`, 200.000 iterasi, salt acak 16 byte, kunci 256 bit
- `SecretKeySpec` AES-256-GCM, `GCMParameterSpec(128, iv)`, AAD = `key_id` (mengikat key_id ke blob)
- `key_id` disimpan di dalam blob ⇒ UI bisa menampilkan "k202601" danklien bisa mencocokkan dengan `trusted-keys.json`

Task 3.3 — `key_id` diturunkan dari nama file? **TIDAK** — `key_id` diambil dari **payload** saat penerbitan: field `key_id` diisi dari nilai yang tersimpan di blob. Bila Aji memasang key yang `key_id`-nya tidak ada di `trusted-keys.json` server klien ⇒ kode ditolak `"unknown_key"` ⇒ **wajib** ada catatan ini di panduan.

**Verifikasi:**
```bash
cd device-apps && $GRADLE :license-issuer:test
```
Expected: hijau.

**Commit:** `feat(license-issuer): issuer key store terenkripsi (AES-256-GCM)`

### Fase 4 — UI Compose (2 layar)

**Files:** #8

Task 4.1 — `MainActivity`: state Compose (`rememberSaveable`), navigasi 2 layar by state, tanpa ViewModel library.
Task 4.2 — `LicenseIssuerScreen`:
- Status bar "Kunci penerbit: `<key_id>` ✅ terpasang" + tombol "Hapus Kunci"
- Field: Merchant (**dropdown** merchant 1 "Taman Wahana Ecopark" — hardcode 1 tenant saat ini + opsi manual), Durasi (angka + dropdown unit), Mulai (readonly, tampil tanggal hari ini WIB), Periode (text, default `Y-m`, maks 20), Device (opsional, text)
- Pratinjau masa berlaku **sebelum** penerbitan
- Kotak peringatan periode menimpa
- Tombol "Terbitkan Kode" → hasil: kode dalam kotak mono + [Salin] + [Simpan ke File]
- "Simpan ke File" ⇒ `MediaStore`/`ACTION_CREATE_DOCUMENT` (Storage Access Framework, **tanpa permission**)
- Semua pesan error dalam bahasa awam (tanpa istilah `exception`, `PKCS#8`, `GCM`)

Task 4.3 — uji manual di emulator/tablet (field work, lihat batas bawah).

**Stop condition:** `BUILD SUCCESSFUL` + semua test hijau.

**Commit:** `feat(license-issuer): UI terbitkan kode`

### Fase 5 — Build APK release + bukti "0 byte key"

**Files:** #2 (build.gradle.kts sudah ada)

```bash
cd device-apps
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
$GRADLE :license-issuer:assembleRelease
```

**Verifikasi wajib (3 bukti):**
1. `versionCode=1`, `versionName=0.1.0`, signer = `CN=tkl-ecopark-pilot` (sama seperti Gate/Loket ⇒ signature konsisten)
2. `unzip -p app-release.apk | strings | grep -c "BEGIN PRIVATE KEY"` ⇒ **0**
3. `unzip -l app-release.apk | grep -c "assets/"` ⇒ **0 file aset** (APK tidak boleh punya aset apa pun)

**Stop condition:** 3 bukti lolos.

**Commit:** `chore(license-issuer): build APK release 0.1.0`

### Fase 6 — Verifikasi token end-to-end (offline, tanpa menyentuh klien)

**Files:** #12 (sudah dibuat di Fase 2), dipakai ulang

1. Generate 1 kode dari unit test → simpan payload+signature ke `build/fixtures/`
2. `php deploy/scripts/verify-license-apk-token.php` ⇒ `SIGNATURE_MATCH|1`, `IDENTICAL|true`, payload field lengkap
3. **Decode payload** dan cocokkan dengan yang diharapkan (merchant 1, periode, masa berlaku)
4. **Uji negatif:** 1 byte diubah pada signature ⇒ `SIGNATURE_MATCH|0` (membuktikan tanda tangan benar-benar dipakai)

**Stop condition:** keempat langkah lolos, **tanpa** menyentuh server klien.

### Fase 7 — Uji live redeem di server klien (⚠️ PERLU PERSETUJUAN Aji)

> **Tidak dijalankan tanpa persetujuan eksplisit.** Redeem kode **mengubah lisensi live** (baris `licenses` untuk periode terkait).

Langkah (kalau disetujui):
1. `pg_dump` sebelum berubah ⇒ simpan di `D:\Aplikasi\Ticketing\backup\<stamp>-lisensi-live`
2. Terbitkan kode dari APK (periode **baru**, mis. `2027-01`) ⇒ redeem via `php artisan license:redeem` di server ⇒ verifikasi `license:status`
3. **Bersihkan**: hapus baris uji ⇒ **kembalikan** lisensi lama (periode `2026-12`, s/d 28 Des 2026) seperti semula
4. Bukti: `license_events` hanya berisi event uji; `licenses` = 1 baris seperti semula

**Kalau Aji tidak menyetujui** ⇒ Fase 7 dilewati, hasil apk tetap lengkap karena verifikasi Fase 6 memakai algoritma verifikasi yang **sama persis** dengan yang dipakai klien (`openssl_verify` atas `grant_code`).

### Fase 8 — Dokumentasi + commit akhir

**Files:** #13, #14

1. `deploy/docs/Panduan-APK-Penerbit-Lisensi.md` — panduan **publisher** (Aji): pasang kunci → terbitkan → kirim ke klien → redeem di `/admin/license`; tabel troubleshooting (`bad_signature`, `unknown_key`, `merchant_mismatch`, `payload_invalid`); **PERINGATAN: APK ini TIDAK boleh dibagikan ke klien**.
2. `device-apps/README.md` — 1 baris modul baru + aturan "modul vendor, jangan masuk paket klien".
3. Update plan ini dengan hasil terukur tiap fase + mirror ke Obsidian (`Plan-APK-Penerbit-Token-Lisensi-2026-12-23.md`) — **byte-identik**.
4. Update `Index.md` vault (baris baru: `APK-Penerbit-Lisensi-2026-12-23`).

**Commit:** `docs(license-issuer): panduan publisher + update plan & vault`

---

## 🔐 Batas Keamanan (wajib dibaca sebelum eksekusi)

| # | Batas | Mitigasi di plan |
|:-:|:--|:--|
| 1 | APK bisa dibongkar | Private key **tidak pernah** masuk APK ⇒ bukti Fase 5.2 (`grep -c "BEGIN PRIVATE KEY"` = 0) |
| 2 | Passphrase lemah ⇒ brute force offline | Panduan wajib passphrase ≥ 12 karakter (idealnya 20+ acak); PBKDF2 200.000 iterasi memperlambat |
| 3 | Perangkat root / instrumentasi bisa baca key saat didekripsi | **Risiko residual yang diterima** untuk alat publisher. APK ini tidak boleh keluar dari tangan publisher |
| 4 | Key hilang (perangkat hilang) | Backup PEM asli tetap ada di mesin penerbit (`/home/hype_amd/secrets/...`, mode 600) ⇒ key bisa dipasang ulang |
| 5 | `key_id` tidak cocok dengan `trusted-keys.json` klien | Kodenya ditolak `"unknown_key"`. UI menampilkan `key_id`; panduan menyebut harusnya `k202601` |
| 6 | Klien dapat menerbitkan lisensi sendiri | Server klien tetap **tanpa** private key (`LICENSE_ISSUER_PRIVATE_KEY_PATH=` kosong di `.env` klien) ⇒ aturan F5/F8.3 terjaga |

---

## 🚫 Di luar scope (sengaja tidak dikerjakan)

| Item | Alasan |
|:--|:--|
| Multi-user / login di APK | Satu publisher, satu perangkat ⇒ YAGNI |
| Arsip/audit penerbitan di perangkat | Tidak ada requirement; jejak audit tetap ada di `license_events` server klien saat redeem |
| Server penerbit / API online (Opsi C) | Butuh hosting + TLS + allowlist + selalu online; belum ada gunanya sampai trigger terjadi |
| Rotasi kunci / `key_id` baru | Trusted key store sudah mendukung, tapi tidak ada kebutuhan sekarang |
| Perpanjangan otomatis via cloud | `LICENSE_CLOUD_API_URL` masih kosong; tidak ada request |
| APK lisensi masuk paket untuk klien | **DILARANG** — paket `staging-apk-client` hanya Gate & Loket |
| Field test di tablet sungguhan | Tablet belum ada ⇒ lihat batas field work |

---

## 📎 Lampiran — Rekaman Fakta (evidence boundary)

| Klaim | Status | Sumber |
|:--|:--|:--|
| Format kode `LIC1.<base64url(payload)>.<base64url(signature)>` | **PROVEN** | `backend/app/Services/License/LicenseSigner.php` (`PREFIX='LIC1'`, `b64uEncode`) |
| Tanda tangan = RSA-SHA256 atas **byte payload mentah** | **PROVEN** | `LicenseSigner::sign()` → `openssl_sign($raw,…,'sha256')` |
| base64url tanpa padding (`+/`→`-_`, buang `=`) | **PROVEN** | `LicenseSigner::b64uEncode()` |
| Field payload wajib: `v, merchant_id, period, starts_at, not_after` | **PROVEN** | `LicenseSigner::verify()` |
| `key_id` dalam payload **wajib** = `key_id` trusted key | **PROVEN** | `LicenseSigner::verify()` → `unknown_key` |
| Private key penerbit: PKCS#8 PEM, mode 600, **di luar repo** | **PROVEN** | `/home/hype_amd/secrets/ticketing-license-issuer/issuer-private-k202601.pem` (header `BEGIN PRIVATE KEY`, mode 600, 3272 B) |
| `key_id` penerbit = `k202601`; klien punya public key `k202601` | **PROVEN** | `deploy/tls/license/trusted-keys.json` & `D:\Aplikasi\Ticketing\license\trusted-keys.json` (962 B) |
| Server klien **tidak** punya private key | **PROVEN** | `.env` klien: `LICENSE_ISSUER_PRIVATE_KEY_PATH=` (kosong) |
| Klien membuat lisensi dari kode (tanpa sync cloud) | **PROVEN** | `ManualCodeProvider::redeem()` → `upsertLicense()` |
| Sumber kebenaran status = `grant_code` bertanda tangan | **PROVEN** | `config/license.php` (`require_signed_grant`) + `LicenseGuard::status()` |
| `licenses.period` varchar(20) + UNIQUE(merchant_id, period) | **PROVEN** | schema live (`information_schema` + `pg_indexes`) |
| Semantik masa berlaku: mulai 00:00 → +N unit, selesai 23:59:59 | **PROVEN** | `LicenseIssueCommand` (`addMonths`) & `issue-license-days.php` (`addDays`) |
| Lisensi live: merchant 1, periode `2026-12`, s/d `2026-12-28 23:59:59+07`, grant `k202601` | **PROVEN** | query live 23 Des 2026 |
| Baseline test: backend Feature 837 passed / 1 skipped; Android 712 test 0 failure | **TERUKUR** 23 Des 2026 | Fase 0 |
| PKCS#1 v1.5 deterministik ⇒ signature APK == signature PHP | **INFERRED** (dibuktikan Fase 2.5) | standar RSASSA-PKCS1-v1_5 |
| Klien bisa menerima kode dari APK | **INFERRED** (dibuktikan Fase 6; live=Fase 7 opsional) | `LicenseSigner::verify()` |

### Perbaikan premis yang lebih lama
Catatan lama menyebut "lisensi kedaluwarsa 28 Des 2026" — itu **tanggal `not_after` lisensi live** (`2026-12-28 23:59:59+07`), bukan tanggal kadaluarsa lisensi APK. APK penerbit tidak punya masa berlaku sendiri.

---

## 🧾 Checklist Review Plan (self-check sebelum dieksekusi)

- [x] Hanya 1 jalur utama dipilih (Opsi B), alternatif + trigger-nya dicatat
- [x] Setiap fase punya perintah + angka/verdict penutup
- [x] Fase 0 = baseline terukur, perbandingan jelas
- [x] Tidak ada perubahan DB (dinyatakan eksplisit, dengan justifikasi)
- [x] Format lama (kode `LIC1.`, payload) punya task kompatibilitas: Fase 2.5 + Fase 6
- [x] Semua simbol yang disebut sudah dibaca dari sumber (nama file & method)
- [x] Klaim diberi status PROVEN / INFERRED / TERUKUR / UNCONFIRMED
- [x] Field work dipisahkan dari repo-provable
- [x] Tidak ada file pre-existing (bridge/card-reader/loket) ikut ter-commit
- [x] APK lisensi dilarang masuk paket klien

---

## 📊 Hasil Eksekusi (diisi per fase)

### ✅ Fase 0 — Baseline (TERUKUR)

| Yang diukur | Perintah | Hasil |
|:--|:--|:--|
| Backend Feature | `cd backend && php artisan test --testsuite=Feature` | **837 passed, 1 skipped, 0 failures** (3146 assertions, 367.85 s) |
| Android | `cd device-apps && gradle :shared:test :gate:test :loket:test` | **712 test, 0 failure** (shared 446 + gate 124 + loket 142) |

### ✅ Fase 1 — Skeleton modul

| Yang dilakukan | Hasil |
|:--|:--|
| `settings.gradle.kts` + `include(":license-issuer")` | OK |
| `build.gradle.kts` (pola persis gate: signing wajib, guard release, Java 17) | OK |
| `AndroidManifest.xml` | **0 `<uses-permission>` deklarasi sendiri** |
| `assembleDebug` | BUILD SUCCESSFUL |

> **Koreksi rencana:** APK final punya **1 permission** — `...DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` — yang **disuntikkan AndroidX core** (proteksi signature, hanya untuk app ini sendiri, tanpa akses data pengguna). Bukan permission yang kita minta. Android 13+ mewajibkan begini untuk `registerReceiver`. Tidak ada INTERNET, tidak ada storage.

### ✅ Fase 2 — Inti token (TDD)

| Langkah | Hasil |
|:--|:--|
| RED | `Unresolved reference 'DurationSpec' / 'DurationUnit' / 'LicenseTokenBuilder' / 'IssuerKeyStore'` — 22 test gagal compile ✅ |
| GREEN | **22 test, 0 failure** |
| 1 test gagal saat pertama hijau | Assertion test-nya salah (`substringAfterLast('+')` menghasilkan `07:00`, bukan `+07:00`) → assertion diperbaiki, bukan implementasi |

**Semantics yang dijaga (terverifikasi oleh test):**
- `1 Bulan` dari 2026-12-23 → `2026-12-23T00:00:00+07:00` → `2027-01-23T23:59:59+07:00`
- `7 Hari` → `2026-12-30T23:59:59+07:00` (**identik** dengan `issue-license-days.php --days=7`)
- Clamping bulan: 31 Jan 2026 + 1 bulan → 28 Feb 2026; 31 Jan 2028 → 29 Feb 2028 (sama dengan `Carbon::addMonths`)
- Durasi 0 / −1 / 3651 ditolak
- Always `+07:00` walau mesin di zona lain
- Kode: `LIC1.<a>.<b>`, `a`/`b` hanya `[A-Za-z0-9_-]`, tanpa padding `=`
- Payload JSON compact, urutan field tetap, field wajib lengkap

### ✅ Fase 2.5 — Cross-check tanda tangan APK vs PHP (OFFLINE)

Skrip: `deploy/scripts/verify-license-apk-token.php` (mendeteksi sendiri urutan argumen `openssl_sign` PHP ≤8.4 vs ≥8.5 lewat reflection — server klien PHP 8.2).

**Mode 1 — key sekali pakai (dummy):**
```
PASS|SIGNATURE_MATCH|len=256
PASS|IDENTICAL|signature APK == signature PHP (byte per byte)
PASS|NEGATIVE|1 byte diubah => verifikasi ditolak (benar)
PASS|NEGATIVE_PAYLOAD|payload diubah => verifikasi ditolak (benar)
PASS|PAYLOAD_OK|field wajib lengkap, kode decode ke payload yang sama
RESULT|ALL_OK
```

**Mode 2 — private key penerbit ASLI** (`LICENSE_ISSUER_KEY_PATH=…issuer-private-k202601.pem`):
```
USED_REAL_ISSUER_KEY|YA
PASS|SIGNATURE_MATCH|len=512
PASS|IDENTICAL|signature APK == signature PHP (byte per byte)
PASS|NEGATIVE|1 byte diubah => verifikasi ditolak (benar)
PASS|NEGATIVE_PAYLOAD|payload diubah => verifikasi ditolak (benar)
PASS|PAYLOAD_OK|field wajib lengkap, kode decode ke payload yang sama
RESULT|ALL_OK
```

> ⭐ **Temuan baru (koreksi plan):** signature publisher sepanjang **512 byte ⇒ private key penerbit = RSA-4096-bit**, bukan 2048 seperti dugaan awal. `trusted-keys.json` di server klien memakai key yang sama (`key_id = k202601`), jadi tetap cocok. APK menandatangani dengan key 4096-bit tanpa masalah (Java `SHA256withRSA` otomatis).

### ✅ Fase 3 — IssuerKeyStore

| Yang dijamin | Bukti |
|:--|:--|
| Roundtrip install → load ⇒ PEM identik | test |
| Passphrase salah ⇒ `InvalidPassphraseException` (bukan error kripto mentah) | test |
| Berkas bukan PEM ⇒ `InvalidKeyFileException` | test |
| File terenkripsi **tidak** memuat `BEGIN PRIVATE KEY` | test |
| Hapus kunci ⇒ file hilang, status jadi belum terpasang | test |

Format blob: `MAGIC(8) | keyIdLen(1) | keyId | salt(16) | iv(12) | ciphertext+tag` · AES-256-GCM + PBKDF2-HMAC-SHA256 200.000 iterasi · AAD = `key_id`.

### ✅ Fase 4 — UI Compose

| Item | Status |
|:--|:--|
| Layar 1 — Pasang Kunci (pilih `.pem` via SAF + passphrase) | implemented |
| Layar 2 — Terbitkan (merchant, jumlah, satuan dropdown, periode, device, pratinjau masa berlaku, peringatan periode menimpa) | implemented |
| Hasil: kode mono + tombol Salin + Simpan ke File (SAF, tanpa permission) | implemented |
| Passphrase **tidak** memakai `rememberSaveable` (kalau iya, ikut ter-serialize ke bundle Activity ⇒ terbaca disk) | implemented |
| `assembleDebug` | BUILD SUCCESSFUL |

> **Bug yang saya temukan & perbaiki saat menulis UI:** dropdown satuan sempat tidak fungsional (`unitMenuAktif` tak dideklarasi + `expanded = false` hardcode) dan passphrase sempat tidak tersambung ke aksi terbitkan. UI ditulis ulang bersih sebelum build.

### ✅ Fase 5 — Build APK release + bukti "tidak ada private key"

| Item | Nilai |
|:--|:--|
| Build | `gradle :license-issuer:test :license-issuer:assembleRelease` → **BUILD SUCCESSFUL in 1m 44s** |
| APK | `license-issuer-release.apk` · **6.508.900 byte** · sha256 `6dadc77f34c33800d68fd6b636e8db3379463d462284501590551210c4b1316e` |
| Versi | `versionCode=1`, `versionName=0.1.0` |
| Signer | `CN=tkl-ecopark-pilot, OU=Mobile, O=Ticketing Wahana, L=Magelang, ST=Jawa Tengah, C=ID` — **sama** dengan Gate/Loket |
| Permission | 1: `...DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` (disuntik AndroidX, signature-level, tanpa akses data pengguna) |

> ⭐ **KOREKSI KRITERIA (plan lama salah).** Plan ini semula menulis stop condition
> `grep -c "BEGIN PRIVATE KEY" = 0` dan `unzip -l | grep -c assets/ = 0`. **Keduanya
> naïf dan SALAH**, karena:
> - source code **wajib** memuat konstanta string `-----BEGIN PRIVATE KEY-----` untuk
>   **memeriksa format** berkas .pem yang dipilih user. Itu **header, bukan kunci**.
>   Hasil grep nyata = **2** (satu header 27 char + satu di dalam teks pesan error 99 char).
> - `assets/` berisi **profil baseline AndroidX** (`assets/dexopt/baseline.prof` +
>   `.profm`, 7.348 byte) — artefak optimizer ART, **bukan rahasia**.
>
> **Kriteria yang benar** (dan sekarang dipakai skrip `deploy/scripts/verify-license-apk-no-key.php`):
> | Cek | Hasil APK release 0.1.0 |
> |:--|:--|
> | File `.pem`/`.key`/`.p12`/`.pfx`/`issuer-key` di dalam APK | **0** |
> | String base64 yang de-decode jadi PKCS#8 RSA private key | **0** (71 kandidat diperiksa) |
> | Marker `BEGIN PRIVATE KEY` | hanya konstanta header + teks pesan — **tanpa body kunci** |
> | Aset di dalam APK | hanya profil baseline AndroidX (tanpa rahasia) |
>
> ```
> PASS|CEK1|tidak ada file .pem/.key/.p12/issuer-key di dalam APK
> PASS|CEK1b|aset hanya profil baseline AndroidX (2 file, tanpa rahasia)
> PASS|CEK2|71 kandidat base64 diperiksa, 0 private key DER
> PASS|CEK3|marker hanya konstanta header / teks pesan (tanpa body kunci)
> RESULT|AMAN - APK tidak memuat private key
> ```
> Skrip yang sama juga dipakai untuk **APK Gate** ⇒ `RESULT|AMAN` (tidak ada false positive).

### ✅ Fase 6 — Verifikasi token end-to-end (OFFLINE, tanpa sentuh klien)

| Langkah | Hasil |
|:--|:--|
| Fixture dibuat dari test Kotlin | `device-apps/license-issuer/build/fixtures/license-token-fixture.json` |
| `openssl_verify` signature APK vs public key | **PASS** (mode key dummy: 256 byte · mode key asli: 512 byte) |
| PHP re-sign payload sama | **PASS — byte per byte identik** |
| Uji negatif: 1 byte signature diubah | **PASS** (ditolak) |
| Uji negatif: payload diubah | **PASS** (ditolak) |
| Field wajib payload + kode decode ke payload sama | **PASS** |
| Kontak server klien | **0** — seluruhnya offline |

### ⏭️ Fase 7 — DILEWATI (sesuai keputusan Aji)

Uji live redeem **tidak dijalankan** ⇒ lisensi live tidak disentuh sama sekali.

### ✅ Fase 8 — Dokumentasi

| File | Isi |
|:--|:--|
| `deploy/docs/Panduan-APK-Penerbit-Lisensi.md` + `.html` | panduan publisher: pasang APK, pasang kunci, terbitkan, kirim ke klien, redeem di `/admin/license`; arti tiap kolom; aturan periode; tabel troubleshooting; penjelasan keamanan + jebakan `grep` |
| `device-apps/README.md` | tabel modul `:license-issuer` + fakta + perintah verifikasi |
| `deploy/scripts/verify-license-apk-no-key.php` | bukti "APK bebas private key" (4 cek) |
| plan ini + mirror vault | byte-identik |

### ✅ Sweep test akhir (regresi check, seluruh modul)

`gradle :shared:test :gate:test :loket:test :license-issuer:test` → **BUILD SUCCESSFUL**

| Modul | Test (debug + release) | Failures | Errors |
|:--|:--|:--|:--|
| shared | 446 (223 + 223) | 0 | 0 |
| gate | 124 (62 + 62) | 0 | 0 |
| loket | 142 (71 + 71) | 0 | 0 |
| **license-issuer (baru)** | **46** (23 + 23) | 0 | 0 |
| **TOTAL** | **758** | **0** | **0** |

> ⭐ **Tanpa regresi:** baseline lama (shared+gate+loket) = **712**, identik dengan Fase 0.
> Modul baru menyumbang **46 test** (22 inti + 1 fixture export + 23 turunan variant release).
