# Device Apps — APK Gate & Loket (Baru,-built dari nol)

> **Status:** F6.0 (toolchain + scaffold) — build nyata sedang diverifikasi
> **Aji (Sesi 47):** APK gate **dan** APK loket **dibangun dari nol**.
> Existing hanya dipakai sebagai acuan **flow/alur kerja**, bukan kode.

---

## Struktur

```
device-apps/
├── settings.gradle.kts          3 modul: shared, gate, loket
├── build.gradle.kts
├── gradle/libs.versions.toml    catalog versi terpusat
├── gradle.properties
├── shared/                      ⭐ modul bersama (library)
│   ├── card/                    engine kartu (CRC/MAC, value block)
│   ├── api/                     DTO + Retrofit prepaid/loket
│   └── crypto/                  3DES DES-EDE3-CBC NoPadding
├── gate/                        ⭐ APK Gate
├── loket/                       ⭐ APK Loket
└── license-issuer/              ⭐ APK Penerbit Lisensi (alat PUBLISHER, bukan untuk klien)
```

## ⭐ Modul `license-issuer` — APK Penerbit Lisensi (alat publisher)

Modul **tidak** untuk klien. Membuat kode aktivasi lisensi (`LIC1.…`) yang
tandatangani RSA-SHA256 dengan private key penerbit.

| Aspek | Nilai |
|:--|:--|
| ID aplikasi | `id.mdd.ticketing.licenseissuer` · versi `0.1.0` (versionCode 1) |
| Permission | **tidak ada** (AndroidX menambah 1 permission internal signature-level milik app sendiri) |
| Private key | **TIDAK pernah ada di dalam APK** — di-install sekali dari berkas `.pem` ke storage privat app (AES-256-GCM + PBKDF2 200.000 iterasi) |
| Format kode | `LIC1.<base64url(payload)>.<base64url(signature)>`, RSA-SHA256 atas byte payload mentah |
| `key_id` penerbit | `k202601` (harus sama dengan trusted key di server klien) |
| Server klien | **tidak disentuh** — nol migrasi, nol endpoint |
| Panduan | `deploy/docs/Panduan-APK-Penerbit-Lisensi.md` |
| Verifikasi tanda tangan | `php deploy/scripts/verify-license-apk-token.php` (offline, cross-check Kotlin vs PHP) |

Bukti build release (`license-issuer-release.apk`, 6.508.900 byte, sha256 `6dadc77f…`):
`php deploy/scripts/verify-license-apk-no-key.php <apk> --no-assets` → `RESULT|AMAN`:
0 file `.pem`/`.key`/`issuer-key` · 0 private-key DER (71 kandidat base64 diperiksa) ·
marker `BEGIN PRIVATE KEY` hanya konstanta header (27 char) + teks pesan error (99 char) ·
aset hanya profil baseline AndroidX.

⚠️ `grep -c "BEGIN PRIVATE KEY"` **bukan** bukti yang sah — source code wajib memuat
header PEM untuk memeriksa format berkas. Yang menentukan: tidak ada **isi kunci** di APK.

## Toolchain (terverifikasi di host)

| Komponen | Versi | Lokasi |
|:--|:--|:--|
| JDK | 17.0.13 (Temurin) | `/home/hype_amd/jdk-17.0.13+11` |
| Android SDK | build-tools 34/36 · platforms 34/35/36 | `/home/hype_amd/android-sdk` |
| NDK | 28.2.13676358 | `/home/hype_amd/android-sdk/ndk` |
| Gradle | 8.13 | `/home/hype_amd/gradle-8.13` |
| AGP | 8.7.3 | (diunduh Gradle) |
| Kotlin | 2.0.21 | (diunduh Gradle) |

## Build

```bash
export ANDROID_HOME=/home/hype_amd/android-sdk
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11
cd device-apps
gradle :shared:testDebugUnitTest :gate:assembleDebug :loket:assembleDebug
```

`local.properties` (gitignored) berisi `sdk.dir`.

### ⭐⭐ Build RELEASE (paket klien)

```bash
export ANDROID_HOME=/home/hype_amd/android-sdk
export ANDROID_SDK_ROOT=/home/hype_amd/android-sdk
export JAVA_HOME=/home/hype_amd/jdk17          # Temurin 17.0.21.1
export PATH="$JAVA_HOME/bin:$PATH"
/home/hype_amd/gradle-8.13/bin/gradle :loket:assembleRelease :gate:assembleRelease --no-daemon --console=plain
```

- Keystore rilis: `~/.ticketing/keystore/tkl-ecopark-pilot-release.p12`
  (`CN=tkl-ecopark-pilot`) — **signature WAJIB sama** supaya upgrade in-place
  aman (data pairing & lisensi tidak hilang).
- `device-apps/keystore.properties` (gitignored) menunjuk keystore + alias.
- Output: `loket/build/outputs/apk/release/loket-release.apk`,
  `gate/build/outputs/apk/release/gate-release.apk`.

### ⭐⭐⭐ ABI WAJIB: APK hanya armeabi-v7a

Semua pustaka native **vendor** (`libnative-lib.so`, `libdc_mobile_mate.so`, …)
**hanya ada build armeabi-v7a**. Karena itu `defaultConfig` tiap aplikasi WAJIB
punya:

```kotlin
ndk { abiFilters += listOf("armeabi-v7a") }
```

> ⚠️ Blok `ndk { }` **harus di DALAM `defaultConfig { }`**. Di luar itu Kotlin DSL
> gagal: `Unresolved reference: ndk` → build stop.

**Kalau filter ini hilang**, APK ikut memuat `lib/arm64-v8a/` (pustaka
AndroidX) ⇒ Android menetapkan `primaryCpuAbi=arm64-v8a` dan **tidak**
mengekstrak 29 pustaka vendor armeabi-v7a ⇒ `System.loadLibrary("native-lib")`
GAGAL ⇒ pemeriksaan parity mengembalikan `false` **tanpa log** ⇒ UI menampilkan
**"Parity gagal: kunci native tidak cocok dengan material server"** — padahal
penyebabnya pustaka native tidak termuat, bukan soal kunci.

Verifikasi **setiap** APK hasil build:

```bash
python3 device-apps/tools/check-apk-abi.py <path/apk>
```

Guard itu menolak APK yang punya folder ABI lain tanpa pustaka vendor lengkap
(exit 1). Contoh nyata: D2 Mini **arm64-v8a** (30 Des 2026) — tablet 32-bit
aman karena kebetulan, tablet 64-bit rusak diam-diam.

## ⭐ Isi modul `shared` (sudah ada)

| Paket | Isi | Status |
|:--|:--|:--|
| `card` | `ValueBlockCrc` (CRC-32 zlib + seed counter) · `ValueBlock` (parse/serialize 16 byte) | ✅ **terverifikasi byte-per-byte vs native vendor** |
| `api` | `TicketingCode` (33 kode) · `ApiEnvelope` · DTO prepaid · `PrepaidApi` (Retrofit) | ✅ nama wire `snake_case` persis APK |
| `sync` | `SyncApi` + DTO · `SyncPayloadBuilder` (logika murni) · `SyncManager` · Room `SyncDatabase` (antrean offline + cache master data) | ✅ padanan persis endpoint F3 server (`/api/v1/sync/*`) |
| `crypto` | `TripleDes` (DES-EDE3-CBC NoPadding) | ✅ port dari PHP yang sudah cross-check vs OpenSSL |

## Aturan yang tidak boleh dilanggar

1. ⭐ **Nama field wire = `snake_case`** (`@SerializedName` model Kotlin APK).
   DTO Kotlin **wajib** memakai nama wire, bukan nama property Kotlin.
   - `topup_amount` (top-up) **≠** `deduct_amount` (deduct)
   - `card_expirity_epoch` berisi **epoch detik**, bukan tanggal
2. ⭐ **Semua error bisnis = HTTP 200** + `response.code` — jangan diubah jadi 4xx.
3. ⭐ **Angka uang = String** di wire (kecuali `amounts` yang `List<Int>`).
4. ⭐ **Kartu existing wajib kompatibel** — MAC/CRC harus identik dengan native.
5. ⭐ **Tanpa pustaka vendor** — layer I/O MIFARE ditulis sendiri (D15).
6. ⭐ **Harus jalan offline** — gate & loket tidak boleh bergantung pada koneksi cloud.

---

## ⭐ Toolchain build (environment ini)

Toolchain **tidak** ada di PATH secara default → dipakai eksplisit:

```bash
export JAVA_HOME=/home/hype_amd/jdk17            # Temurin JDK 17 (dipasang manual, tanpa root)
export ANDROID_HOME=/home/hype_amd/android-sdk   # sudah ada (3.1G), sdk.dir di local.properties

cd device-apps
/home/hype_amd/gradle-8.13/bin/gradle :bridge:test --console=plain
```

| Catatan | Detail |
|:--|:--|
| Gradle | Distribution **8.13** di `/home/hype_amd/gradle-8.13` (wrapper `gradlew` tidak ikut ter-commit) |
| JDK | **17** wajib (AGP 8.7.3 + Kotlin 2.0.21) → `jdkTarget = 17` |
| Android SDK | `local.properties` → `sdk.dir=/home/hype_amd/android-sdk` (platform 34/35/36, build-tools 34/36) |
| ⚠️ Classpath Android | `java.net.http.HttpClient` **tidak ada** di android.jar → untuk test HTTP pakai **raw socket** (`java.net.Socket`) |
| ⚠️ Test HTTP | `HttpURLConnection` tidak mendukung method `OPTIONS` (butuh preflight CORS) → raw socket |

### Modul bridge (F6.9)

`bridge/` = **1 aplikasi, 2 mode** (gate/loket), **tanpa UI** — UI pindah ke web app (PWA).
Bridge hanya "tangan hardware": baca kartu, gerbang, cetak struk.

| File | Isi |
|:--|:--|
| `bridge/http/BridgeServer.kt` | Server HTTP lokal (`ServerSocket`, **tanpa dependency**), bind **loopback** saja, body dibatasi 64 KB |
| `bridge/http/BridgeRouter.kt` | Routing + mode gating + auth token (constant-time) |
| `bridge/http/BridgeCors.kt` | CORS **whitelist origin** + `Access-Control-Allow-Private-Network` (PNA) |
| `bridge/http/BridgeHttp.kt` | `BridgeRequest` / `BridgeResponse` (parser JSON minimal) |
| `bridge/BridgeMode.kt` | `GATE` / `LOKET` |

⭐ **Kenapa auth token**: bridge hidup di jaringan lokal → tanpa token, halaman web
apa pun yang bisa dibuka di browser tablet bisa memanggilnya (mis. membuka gerbang).
