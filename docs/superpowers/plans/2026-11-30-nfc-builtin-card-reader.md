# Plan: Adapter NFC Built-in + Kunci Sektor Literal (T1–T3)

> **Untuk Hermes:** eksekusi task-by-task memakai TDD (red → green). Source of truth: `Rencana-Flow-Kartu-Loket-Gate.md`.

**Goal:** Buktikan di tablet asli bahwa kartu venue bisa di-auth dengan `static_key1`/`static_key2` dan dibaca blok 12/13/14 — lewat NFC built-in, tanpa reader DECARD USB.

**Arsitektur:** Adapter baru `NfcCardReader` (Kotlin) mengimplementasikan interface `CardReader` milik kita sendiri, di atas `android.nfc.tech.MifareClassic`. Kunci sektor diambil dari `libloket-lib.so` saat build (tool extractor, bukan hardcode). Logika kartu (`MifareCardSession`, `ValueBlockCrc`, `CardKeys`) **tidak berubah** — semuanya sudah ada dan terverifikasi.

**Tech Stack:** Kotlin 2.x · Android SDK 35 (minSdk 24) · `android.nfc.tech.MifareClassic` · Gradle 8.13 + JDK 17 · JUnit4 (unit test, tanpa perangkat).

---

## 💡 Konsep

**Kenapa tidak pakai reader USB lagi?** Semua keluhan hardware Aji (dialog allow, re-enumerate tiap 74 dtk, `dc_open=-1`, crash `jmethodID was NULL`) berasal dari engine `USE_Dcard_D8_N=12`. Tablet punya NFC built-in NXP (`com.nxp.mifare`), dan Crypto1 dikerjakan firmware NXP — setara reader DECARD. Vendor sendiri punya engine `USE_NFC_NATIVE=0` (`isodepDriver`) yang persis memakai `MifareClassic`.

**Kenapa kunci literal?** MAC value block = CRC-32 **unkeyed** ⇒ tidak butuh master key. Yang butuh kunci hanya auth Crypto1 sektor, dan `libloket-lib.so` punya `static_key1`/`static_key2` sebagai literal 6 byte di `.data` (file-backed, terbukti tidak ditimpa runtime). Disasm `loketIsMyCard`(auth key1 → fallback key2 → baca blok 12/13/14) membuktikan pemakaiannya.

**Pemisahan tanggung jawab (dari Aji, Sesi 54) tetap dijaga:**
- Adapter = satu-satunya modul terikat hardware. Modul baru: `card-reader-nfc`.
- Logika kartu = kode kita, tidak boleh berubah karena transport diganti.

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:------|:-----------|:-----------|
| Transport | USB DECARD (`VendorCardReader`) | NFC built-in (`NfcCardReader`) |
| Dialog allow USB | Muncul tiap ~74 dtk | **Tidak ada** (tanpa kabel) |
| `dc_open` | `-1` (grant basi per device-path) | Tidak relevan |
| Crash `jmethodID NULL` | Belum tertutup | **Dilewati** — jalur ini tak sentuh `.so` |
| Kunci sektor | `CardKeys()` default FF×6 (gagal) | `static_key1` (S0) + `static_key2` (S1,2,3,5,6,7,8) |
| Master key (M1) | Dianggap blocker | **Tidak dibutuhkan** (MAC unkeyed) |
| Modul baru | — | `card-reader-nfc` (1 modul, 1 adapter) |

---

## 🗃️ Database

**Tidak ada perubahan database.** Kunci sektor berasal dari file `.so` vendor di repo, bukan dari server. `CardKeys` diisi in-memory saat runtime.

---

## 🖥️ Tampilan

Tidak ada perubahan UI pada T1–T3. Output T3 = **log probe** di logcat tablet:

```
I/NfcCardReader : reader mode aktif, flags=0x0002 (NFC_A|NFC_B)
I/NfcCardReader : tag ditemukan tech=MIFARE_CLASSIC uid=4B0502B9
I/NfcCardReader : auth sektor 0 dengan key1 -> OK
I/NfcCardReader : auth sektor 3 dengan key2 -> OK
I/NfcCardReader : blok 12 = 0012... (nilai disensor) mac=VALID saldo=25000
```

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | 📦 `device-apps/settings.gradle.kts` | `include(":card-reader-nfc")` |
| 2 | 📦 `device-apps/card-reader-nfc/build.gradle.kts` | **BARU** — modul library Android |
| 3 | 📦 `device-apps/card-reader-nfc/src/main/AndroidManifest.xml` | **BARU** — permission `NFC` |
| 4 | 🔑 `device-apps/card-reader-nfc/src/main/java/id/mdd/ticketing/cardreadernfc/NfcCardReader.kt` | **BARU** — adapter `CardReader` |
| 5 | 🔑 `device-apps/card-reader-nfc/src/main/java/id/mdd/ticketing/cardreadernfc/NfcReaderFactory.kt` | **BARU** — `enableReaderMode` + pemilihan tag |
| 6 | 🔑 `device-apps/card-reader-nfc/src/main/java/id/mdd/ticketing/cardreadernfc/SectorKeyProvider.kt` | **BARU** — muat `static_key1/2` dari `.so` |
| 7 | 🔧 `tools/extract_sector_keys.py` | **BARU** — extractor kunci dari `libloket-lib.so` |
| 8 | 🧪 `device-apps/card-reader-nfc/src/test/java/.../SectorKeyProviderTest.kt` | **BARU** — TDD extractor + peta sektor |
| 9 | 🧪 `device-apps/card-reader-nfc/src/test/java/.../NfcCardReaderContractTest.kt` | **BARU** — kontrak adapter |
| 10 | 🔧 `device-apps/loket/src/main/AndroidManifest.xml` | permission `NFC` (loket butuh) |
| 11 | 🔧 `device-apps/gate/src/main/AndroidManifest.xml` | permission `NFC` (gate butuh) |

---

## 📋 Urutan Eksekusi

### Task 1: Tool extractor kunci sektor
**Objective:** Tool Python Membaca `static_key1`/`static_key2` dari `libloket-lib.so` dan menuliskannya ke file JSON mode 600.

**Files:**
- Create: `tools/extract_sector_keys.py`
- Test: `device-apps/card-reader-nfc/src/test/java/id/mdd/ticketing/cardreadernfc/SectorKeyProviderTest.kt`

**Step 1: Tulis test gagal**
```kotlin
// SectorKeyProviderTest.kt
@Test fun `extractorreads both literal keys from libloket so`() {
    val so = File("../../card-reader-vendor/src/main/jniLibs/armeabi-v7a/libloket-lib.so")
    assertTrue("libloket-lib.so harus ada", so.exists())
    val keys = SectorKeyProvider.fromLibLoketSo(so.readBytes())
    assertEquals(6, keys.key1.size)
    assertEquals(6, keys.key2.size)
    assertFalse("key1 tidak boleh all-FF", keys.key1.all { it == 0xFF.toByte() })
}
```

**Step 2: Jalankan test — harus FAIL** (class belum ada)
```bash
cd device-apps && JAVA_HOME=/home/hype_amd/jdk17 ANDROID_HOME=/home/hype_amd/android-sdk \
  /home/hype_amd/gradle-8.13/bin/gradle :card-reader-nfc:testDebugUnitTest --tests '*SectorKeyProviderTest*'
```
Expected: FAIL — "Unresolved reference: SectorKeyProvider"

**Step 3: Implementasi extractor**
```python
# tools/extract_sector_keys.py — ringkas
# vaddr static_key1 = 0x6000, static_key2 = 0x6006
# LOAD RW: off 0x4e04 vaddr 0x5e04  => file = 0x4e04 + (va - 0x5e04)
# Tulis JSON {key1, key2, sha256} dengan chmod 600. JANGAN print nilai.
```

**Step 4: Jalankan test — harus PASS**
Expected: PASS

**Step 5: Commit**
```bash
git add tools/extract_sector_keys.py device-apps/card-reader-nfc/
git commit -m "feat(card-reader-nfc): ekstrak static_key1/2 dari libloket-lib.so"
```

---

### Task 2: Modul `card-reader-nfc` + `SectorKeyProvider`
**Objective:** Modul Android library baru yang bisa memuat kunci sektor dari `.so` dan memetakan sektor→kunci sesuai `Recon-Kartu-MIFARE-Format.md`.

**Files:**
- Create: `device-apps/settings.gradle.kts` (edit)
- Create: `device-apps/card-reader-nfc/build.gradle.kts`
- Create: `device-apps/card-reader-nfc/src/main/AndroidManifest.xml`
- Create: `device-apps/card-reader-nfc/src/main/java/id/mdd/ticketing/cardreadernfc/SectorKeyProvider.kt`
- Modify: `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/CardKeys.kt` (helper `forVenueSector`)

**Step 1: Tulis test gagal** — `SectorKeyProviderTest.kt`
```kotlin
@Test fun `sektor 0 pakai key1 dan sektor 3 serta 5 pakai key2`() {
    val keys = SectorKeyProvider.venueKeys(key1 = ByteArray(6){1}, key2 = ByteArray(6){2})
    assertContentEquals(ByteArray(6){1}, keys.keyFor(0))
    assertContentEquals(ByteArray(6){2}, keys.keyFor(3))
    assertContentEquals(ByteArray(6){2}, keys.keyFor(5))
    assertContentEquals(ByteArray(6){2}, keys.keyFor(6))
}
```

**Step 2: Jalankan — FAIL**

**Step 3: Implementasi `SectorKeyProvider`**
```kotlin
object SectorKeyProvider {
    fun venueKeys(key1: ByteArray, key2: ByteArray): CardKeys = CardKeys(
        sectorKeys = mapOf(
            0 to key1,
            1 to key2, 2 to key2, 3 to key2,
            5 to key2, 6 to key2, 7 to key2, 8 to key2,
        ),
        defaultKey = key2,
    )
}
```
⚠️ Sektor 4 **tidak** ada di peta (venue tidak memakainya) — default fallback `key2`.

**Step 4: Jalankan — PASS**

**Step 5: Commit**

---

### Task 3: `NfcCardReader` — adapterCardReader
**Objective:** Implementasi `CardReader` di atas `android.nfc.tech.MifareClassic` yang sepenuhnya bisa diuji tanpa perangkat (lewat interface kecil yang di-fake).

**Files:**
- Create: `device-apps/card-reader-nfc/src/main/java/id/mdd/ticketing/cardreadernfc/NfcCardReader.kt`
- Create: `device-apps/card-reader-nfc/src/main/java/id/mdd/ticketing/cardreadernfc/MifareGateway.kt` (interface yang di-fake)
- Create: `device-apps/card-reader-nfc/src/test/java/id/mdd/ticketing/cardreadernfc/NfcCardReaderContractTest.kt`

**Step 1: Tulis test gagal**
```kotlin
@Test fun `authenticate memakai kunci sektor yang benar dan menandai sektor terautentikasi`() {
    val fake = FakeMifareGateway()
    val reader = NfcCardReader(fake)
    val handle = reader.findCard(100)!!
    assertTrue(reader.authenticate(handle, 3, key2))
    assertTrue("sektor 3 harus terautentikasi", fake.authenticatedSectors.contains(3))
}

@Test fun `authenticate gagal bila gateway menolak`() {
    val fake = FakeMifareGateway(authOk = false)
    val reader = NfcCardReader(fake)
    val handle = reader.findCard(100)!!
    assertFalse(reader.authenticate(handle, 3, key2))
}
```

**Step 2: Jalankan — FAIL**

**Step 3: Implementasi**
- `findCard(timeoutMs)`: minta tag dari gateway → `MifareClassic.get(tag)` → `connect()` → return `CardHandle(uid, CardTech.MIFARE_CLASSIC)`.
- `authenticate(handle, sector, key)`: `authenticateSectorWithKeyA(sector, key)` (fallback KeyB bila A gagal) → catat sektor terautentikasi.
- `readBlock(handle, block)`: `readBlock(block)` → 16 byte.
- `writeBlock(handle, block, data)`: `writeBlock(block, data)`.
- `isPresent(handle)`: cek koneksi masih hidup.
- **Blokir tulis ke trailer** (`MifareLayout.isTrailer`) → lempar `CardException.writeFailed`.

**Step 4: Jalankan — PASS**

**Step 5: Commit**

---

### Task 4: `NfcReaderFactory` — enableReaderMode
**Objective:** Mengaktifkan `NfcAdapter.enableReaderMode` di activity foreground + meneruskan tag ke `NfcCardReader`.

**Files:**
- Create: `device-apps/card-reader-nfc/src/main/java/id/mdd/ticketing/cardreadernfc/NfcReaderFactory.kt`

**Step 1: Tulis test gagal** — logika callback mapping (mode flags, extras).
**Step 2: Jalankan — FAIL**
**Step 3: Implementasi** — `enableReaderMode(activity, flags, callback, handler)`; extras `EXTRA_READER_PRESENCE` menentukan `isPresent`.
**Step 4: Jalankan — PASS**
**Step 5: Commit**

---

### Task 5: Permission NFC + integrasi modul ke gate & loket
**Objective:** Manifest gate & loket punya `<uses-permission android:name="android.permission.NFC" />`, dan `card-reader-nfc` jadi dependency `shared` (atau gate/loket).

**Files:**
- Modify: `device-apps/loket/src/main/AndroidManifest.xml`
- Modify: `device-apps/gate/src/main/AndroidManifest.xml`

**Step 1:** Tambah permission.
**Step 2:** `+ uses-feature android:name="android.hardware.nfc" android:required="false"` (tablet & gate punya NFC, tapi jangan crash device tanpa NFC).
**Step 3:** Build `:loket:assembleDebug` dan `:gate:assembleDebug` → sukses.
**Step 4:** Commit.

---

### Task 6: Uji tablet asli (T3 dari rencana induk) ⭐ FIELD WORK
**Objective:** Buktikan auth + baca blok 12/13/14 pada kartu sample venue.

**Files:**
- Modify: `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/CardProbe.kt` (tambah probe NFC)

**Step 1:** Tambah probe `probeNfcRead()` di `CardProbe` — aktifkan reader mode, tap kartu, auth sektor 0 (key1), auth sektor 3 (key2), baca blok 12/13/14, validasi MAC via `ValueBlockCrc.verify`.
**Step 2:** Build + install APK.
**Step 3:** Jalankan di tablet, kumpulkan logcat.
**Step 4:** **Verifikasi**: auth sektor 0 OK, auth sektor 3 OK, blok 12 terbaca, MAC valid.
**Step 5:** Update vault + commit.

---

## 🧪 Perintah Verifikasi

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk17
export ANDROID_HOME=/home/hype_amd/android-sdk
export PATH=/home/hype_amd/gradle-8.13/bin:$PATH

# Unit test modul baru
gradle :card-reader-nfc:testDebugUnitTest

# Regresi: seluruh suite device-apps
gradle test

# Build APK
gradle :loket:assembleDebug :gate:assembleDebug
```

---

## 🎯 Definition of Done

| Item | Jenis | Bukti |
|:--|:--|:--|
| `NfcCardReader` memenuhi kontrak `CardReader` | ✅ repo-provable | unit test hijau |
| Extractor kunci membaca `.so` dengan benar | ✅ repo-provable | unit test + fingerprint cocok |
| Peta sektor→kunci sesuai recon | ✅ repo-provable | unit test |
| `MifareCardSession` + `CardKeys` tak berubah | ✅ repo-provable | suite 440/440 tetap hijau |
| APK gate & loket build | ✅ repo-provable | `assembleDebug` sukses |
| **Auth sektor 0 & 3 di kartu venue** | ⚠️ **field work** | log tablet asli |
| **Blok 12/13/14 terbaca + MAC valid** | ⚠️ **field work** | log tablet asli |

---

## ⚠️ Batas & Risiko

1. **`enableReaderMode` belum pernah diuji di ROM SUNMI T2mini** — `dumpsys nfc` menunjukkan `mEnableReader=false` dan default route = secure element. Ini risiko T6 utama. Bila gagal,Alternatif: `NfcAdapter.enableForegroundDispatch` dengan intent filter, atau vendor app.
2. **Kartu venue mungkin bukan kartu `static_key1/2`** (mis. prepaid MDD hasil provisioning key ceremony). Bila auth gagal → Task T7 (fallback master key).
3. **Tidak ada bypass ROM.** Tidak ada format kunci baru. Semua memakai kontrak reader yang sudah ada.
4. **Keyring produksi tidak diubah.** Kunci literal dibaca dari `.so`, bukan dari server.
5. **Nilai kunci tidak pernah dicatat** ke log, dokumen, atau git. Hanya fingerprint SHA-256 yang boleh muncul.
6. **T1–T5 = repo-provable; T6 = field work** (butuh kartu sample venue + tablet Aji).
