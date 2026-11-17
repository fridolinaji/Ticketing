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
└── loket/                       ⭐ APK Loket
```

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
