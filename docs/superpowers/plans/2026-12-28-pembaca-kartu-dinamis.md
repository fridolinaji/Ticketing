# Plan — Pembaca Kartu Dinamis (Rantai Transport) — 28 Des 2026

**Status:** ✅ IMPLEMENTASI SELESAI — terverifikasi di perangkat nyata (T2mini)
**Pemicu:** Aji — *"kenapa gak reader-nya fleksibel? jangan hardcoded, tapi dinamis sesuai device yang dipakai."*
**Koreksi arsitektur yang dipakai:** **kartu token UID (K-C)** — kartu **tidak pernah ditulis**;
satu-satunya operasi kartu = **baca UID**.

---

## 1. Masalah

APK Gate/Loket hanya bisa membaca kartu lewat reader DECARD USB **`257B:A001`**:

| Tempat | Asumsi lama |
|:--|:--|
| `MddNativeEngine.ensureReaderOpen()` | `dc_open("AUSB", ctx, "257b:a001:bulk:bulk", 0)` |
| `UsbReaderProvider.findReader()` | filter **eksak** VID:PID |
| `UsbAttachReceiver` | hanya menerima attach reader proven |
| `UsbHostTransport` | konstanta `READER_VENDOR_ID`/`READER_PRODUCT_ID` |

Perangkat **Gate klien** diklaim punya **reader built-in** ⇒ modelnya belum tentu `257B:A001`
⇒ di sana aplikasi selalu bilang **"Kartu tidak ditemukan"** — padahal masalahnya
**bukan kartu**, tapi **asumsi transport**.

⭐ Bukti bahwa asumsi itu bisa dilepas: `dc_open` bersifat **generik per VID:PID** —
dibuktikan di tablet: `dc_open` sukses pada tiga device berbeda
(`257b:a001`, `058f:5608`, `0b95:772b`); yang membedakan reader sungguhan
adalah **apakah UID-nya bisa dibaca**.

---

## 2. Keputusan desain

**Rantai transport** (bukan satu reader tetap):

```
CardService
   └─ CompositeCardReader          (shared — murni, uji JVM)
        ├─ DecardUsbTransport  (DECARD_USB)  → MddCardReader
        └─ NfcMifareTransport  (NFC_BUILTIN) → NfcCardReader
```

Aturan:
1. Kandidat **tidak tersedia** ⇒ dilewati (tidak dicoba).
2. Kandidat **tersedia tapi kartu tidak terbaca** ⇒ coba kandidat berikutnya.
3. **Tidak ada kandidat tersedia** ⇒ error **jujur** yang menyebut apa saja yang dicek
   — **bukan** "Kartu tidak ditemukan".
4. Operasi **tulis** ditolak eksplisit (`UnsupportedOperationException`) —
   arsitektur UID-token tidak menulis kartu.
5. **Urutan = prioritas**, dan `DECARD_USB` **tetap pertama** ⇒ perangkat yang
   sudah terbukti bekerja **tidak berubah** (nol regresi).

⭐ Karena arsitektur K-C tidak menulis kartu, **fleksibilitas berlaku penuh untuk
Gate DAN Loket** — tanpa pengecualian.

---

## 3. Pekerjaan yang Diimplementasikan

| # | Item | File |
|:-:|:--|:--|
| 1 | SPI `ProbeableCardReader` (id / isAvailable / describe) | `shared/card/CompositeCardReader.kt` |
| 2 | `CompositeCardReader` (rantai, budget deadline dibagi, error jujur) | idem |
| 3 | `MddCardReader` → `ProbeableCardReader` | `card-reader-vendor/MddCardReader.kt` |
| 4 | `MddEngine.isReaderAvailable()` + `readerDescription()` (default method ⇒ fake test aman) | `card-reader-vendor/MddEngine.kt` |
| 5 | `dc_open` memakai **VID:PID device yang terdeteksi** | `card-reader-vendor/MddNativeEngine.kt` |
| 6 | `UsbReaderProvider.findCandidateReader()` — known-good dulu, lalu heuristik smartcard | `card-reader-vendor/UsbReaderProvider.kt` |
| 7 | `NfcCardReader` → `ProbeableCardReader`; `MifareGateway.isAvailable()`; `NfcReaderFactory.isReaderModeSupported()` | `card-reader-nfc/*` |
| 8 | Factory menyusun komposit + parameter `nfcReader` | `bridge/card/CardServiceFactory.kt` |
| 9 | Gate: kandidat NFC disiapkan di **main thread** (`enableReaderMode` wajib main thread) | `gate/MainActivity.kt` + `gate/build.gradle.kts` |

### Heuristik kandidat reader
`shared/device/CardReaderHeuristics` (sudah ada sejak S1): kenali perangkat sebagai
smartcard reader dari nama produk (`Smart Card Reader`, `CCID`, `PCSC`, `MIFARE`)
⇒ **reader built-in model lain tidak terlewat**.

---

## 4. Test

| Module | Test | Hasil |
|:--|:--|:--|
| `shared` | `CompositeCardReaderTest` (8) — kandidat tak tersedia dilewati, fallback saat kartu tak terbaca, error jujur, tulis ditolak | 8/8 ✅ |
| `card-reader-vendor` | `DynamicReaderContractTest` (5) — **tidak boleh ada** `257b:a001` hardcode; `dc_open` wajib pakai VID:PID terdeteksi; known-good tetap prioritas pertama | 5/5 ✅ |
| `gate` | `GateDynamicReaderContractTest` (3) — factory memakai komposit, kandidat NFC diteruskan, `:card-reader-nfc` jadi dependensi Gate | 3/3 ✅ |

**Total suite 5 modul: 657 test/varian, 0 fail/error.**

---

## 5. Verifikasi di perangkat nyata (T2mini, 28 Des 2026)

1. APK Gate debug **dibangun & terpasang** (54,277,820 byte).
2. Pairing ulang ke server lokal (`GATE01`, kode pairing 8 karakter) ⇒ **berhasil**,
   app masuk layar "GERBANG — SCAN TIKET".
3. **Diagnostik in-app** ⇒ `Reader aktif: DECARD_USB`,
   `transport aktif: DECARD_USB`, `reader DECARD USB: ada (izin=true)`,
   `NFC: readerModeSupported=false` ⇒ jalur NFC **otomatis dilewati**.
4. ⚠️ **Temuan lapangan:** app **Loket** yang masih jalan di background **memegang
   sesi reader DECARD** ⇒ Gate melingkup "Kode 5". Reader DECARD bersifat
   **eksklusif per proses** ⇒ saat menguji di satu perangkat, app lain harus
   di-force-stop.

---

---

## 7. VERIFIKASI SIKLUS PENUH DI PERANGKAT NYATA (T2mini, 28 Des 2026 15:37)

**Alur**: top-up lewat **Loket** → tap di **Gate** → palang gagal → rollback.

### Bukti log (Gate, reader DINAMIS)
```
ensureReaderOpen: dc_open(257b:a001) = 180      ← VID:PID dari device TERDETEKSI
dc_config_card(0) = 0000|
readCard: dc_card_n_hex status=0000
readCard OK — uidTerbaca=true saldo=0 tipeKartu=0
okhttp --> POST http://192.168.1.33:8010/dolan/v1/card/deduct
okhttp <-- 200 OK /dolan/v1/card/deduct
GateBarrier: Transport palang belum dipasang — palang TIDAK dibuka
```
UI Gate: **"Gagal (kode -1) — Palang gagal, saldo dikembalikan ke kartu."**

### Bukti ledger (DB test lokal)
| id | tipe | kode_gate | saldo sebelum → sesudah | sumber |
|--:|:--|--:|:--|:--|
| 37 | **topup** | 2 | 0 → 50.000 | Loket (terminal 13) |
| 38 | **deduct** | 2 | 50.000 → 25.000 | Gate GATE01 (terminal 6) |
| 39 | **refund** | 2 | 25.000 → 50.000 | rollback otomatis (palang gagal) |

**Saldo akhir = 50.000** ⇒ tidak ada uang hilang, palang **fail-closed** ✔

### Catatan setup uji ini (khusus DB lokal, BUKAN produksi)
- Mapping `gate_sectors` terminal **13 (LOKET1)** diubah dari `product_sector 12`
  (kode_gate 77) → **`product_sector 11` (kode_gate 2)** ⇒ Loket & Gate memakai
  **gate yang sama**, supaya top-up benar-benar bisa dipakai Gate.
  Mapping produksi **tidak** disentuh.
- App **Loket** mengambil `kode_gate` dari server saat start (`dolan/v1/gate/sync`)
  ⇒ setelah mapping diubah, app harus **restart** agar memakai gate baru.
- Card **BB60DD9E** dipakai untuk uji ini (saldo gate 2 = 0 ⇒ 4099 Insufficient fund
  yang **benar**, bukan bug reader).

## 8. Yang BELUM dikerjakan (sengaja)

- **Release 0.3.4** belum dibangun — Aji meminta **build ditahan** dulu (28 Des 2026).
- Modul `:card-reader-nfc` belum pernah dipakai di produksi — jalur NFC **belum
  terverifikasi** di perangkat mana pun (T2mini tidak mendukungnya).
- Jalur native write DECARD (`NativeTopUpOperations`, `MddNativeEngine.topUp/deduct`)
  masih ada di kode sebagai **warisan** dan **belum dipakai** alur Gate/Loket
  (arsitektur K-C = server-authoritative). Ini kandidat penghapusan terpisah.
