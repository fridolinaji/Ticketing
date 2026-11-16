# Arsitektur Kunci & Reader — Kartu MIFARE (Terverifikasi dari DEX)

> **Status:** ✅ **terbukti dari decompile APK loket** (`MifareTicketing.java`, `initEngine`)
> **Tanggal:** 11 November 2026
> **Implikasi:** menentukan batas nyata F6.1 (layer I/O MIFARE)

---

## 1. ⭐⭐⭐ Ada DUA LAPIS KUNCI — jangan dicampur

| Lapis | Kunci | Asal | Dipakai untuk |
|:--|:--|:--|:--|
| **A — API / transport** | `MK`, `MC`, `WK` (16 byte masing-masing) | ⭐ **`readerLib.getMKey()`** (48 byte = 3×16) | Enkripsi payload `library/v1/*` (AES/CBC/PKCS5Padding) |
| **B — kartu MIFARE** | `MASTER_KEY`, `WORKING_KEY`, `MAC_KEY` (buffer 32 byte di `.bss` `libmdd-lib.so`) | ⭐ **server** (key ceremony) → `readerMddTicketingLoadKey()` | Auth sektor + MAC value block + tulis block |

⭐ `MASTER_KEY` @ `0xe004`, `MAC_KEY` @ `0xe024`, `WORKING_KEY` @ `0xe044` (semua di `.bss`
`libmdd-lib.so`). Fungsi pengisi: `mddTicketingSetKey` @ `0x291c`, `mddLoadkey` @ `0x28e8`,
`mddTicketingGenerateKey` @ `0x2b78`, `mddTicketingValidateKey` @ `0x29a4`.

---

## 2. Urutan `initEngine` (WAJIB DIIKUTI — urutannya menentukan berhasil/tidak)

```java
nativeLib nativelib = new nativeLib(context, 1);
readerLib myReader   = new readerLib(context, true, driver);

nativelib.setRandom("0123456789AB0123456789AB");   // ⭐⭐ RANDUM DIPATOK!
nativelib.generateDebugCert();

myReader.activateDebug(context, debugResponse);     // ⭐ debug cert dari server
myReader.enableMifareClassicBaseCard(true);
myReader.readerMddTicketingLoadKey();               // ⭐ muat kunci kartu ke reader

mddMoneyLib mddLib = new mddMoneyLib();
initApiKey();                                       // ⭐ MK/MC/WK + initDeriveKey()
```

### ⭐⭐⭐ TEMUAN KRITIS — `setRandom` DIPATOK
`setRandom("0123456789AB0123456789AB")` (24 karakter ASCII, **nilai tetap, bukan acak**)
⇒ **IV 3DES pada key ceremony DETERMINISTIK** ⇒ payload debug certificate
**bisa direproduksi persis** oleh server kita sendiri.

⭐ Ini menjawab kekhawatiran lama "payload debug certificate tidak bisa ditiru" —
**bisa**, asal urutan `setRandom → generateDebugCert → activateDebug` sama persis.

> ⬜ Verifikasi lanjutan: bytes IV tepat 8 byte pertama PRNG tersebut (lihat
> `libnative-lib.so` fungsi `setRandom`/`generateDebugCert`).

---

## 3. `initApiKey()` — pemecahan `getMKey()` (48 byte)

```java
byte[] mKey = myReader.getMKey();          // 48 byte

// mKey[0..15]  → ByteArrayToHexString → 32 char ASCII → SecretKeySpec("AES") → MK
// mKey[16..31] → ByteArrayToHexString → 32 char ASCII → SecretKeySpec("AES") → MC
// mKey[32..47] → ByteArrayToHexString → 32 char ASCII → SecretKeySpec("AES") → WK
ApiUtils.initDeriveKey();
```

⚠️ **Penting:** yang dipakai sebagai kunci AES adalah **hex string 32 karakter**
(bukan 16 byte binary) ⇒ kunci AES-256 berbentuk teks heksadesimal.

⭐ `MC` = *MAC cipher* — inilah alasan kenapa endpoint `library/v1/*` memakai
`AES/CBC/PKCS5Padding` dengan kunci turunan MK/MC/WK.

---

## 4. ⭐ Auth MIFARE (Crypto1) dikerjakan FIRMWARE READER — bukan software

Bukti: `mifareAuth` di `libnative-lib.so` (@ `0x3be50`) adalah **JNI wrapper** yang
memanggil method Java pada objek reader (`CallBooleanMethod`), bukan menghitung
Crypto1 sendiri.peringkat: fungsi native yang melakukan Crypto1 tidak ada.

Konsekuensi:
- ✅ **Kita TIDAK perlu menulis Crypto1 sendiri** untuk operasi kartu.
- ⛔ **Kita tetap butuh `readerLib`** (SDK reader vendor) untuk Barrett/MCR.
- ⛔ **`readerLib` = kelas vendor** `com.medicom.dudikov.mybanklibrary.readerLib`
  (Java + JNI) ⇒ **berbenturan dengan aturan "tanpa pustaka vendor" (D15)**.

### ⚠️ Konsekuensi D15 — PERLU KEPUTUSAN AJI
| Opsi | Konsekuensi |
|:--|:--|
| **A. Pakai `readerLib` vendor** (reuse kelas + .so dari APK existing) | Cepat & pasti kompatibel, **tetap butuh persetujuan lisensi vendor** |
| **B. Tulis ulang driver reader sendiri** | Butuh protocol reader (ble/serial) — besar, tapi bebas lisensi |
| **C. Campur**: hash & MAC sendiri (sudah jadi), I/O lewat reader SDK | Matthias hanya berlaku pada library yang **[REDACTED]** |

⭐ Yang **sudah bebas** dari vendor: **MAC/CRC value block** (`ValueBlockCrc`) dan
**3DES no-padding** (`TripleDes`) — keduanya sudah ditulis ulang & terverifikasi.

---

## 5. Parameter konfigurasi dari server (`initParameter`)

| Parameter | Kegunaan | Default |
|:--|:--|:--|
| `mifare_mid` | Manufacturer ID kartu | `"0000000000000000"` |
| `mifare_tid` | Type ID kartu | `"0000000000000000"` |
| `mandiri_sam_pin` | PIN integrasi Mandiri | — |
| `mandiri_mid` / `mandiri_tid` | MID/TID Mandiri | — |
| `mandiri_sam_slot` | Slot SAM | `"0"` |
| `mandiri_mactos` | MACTOS Mandiri | dari flash reader |

⭐ `mifare_mid`/`mifare_tid` diteruskan ke `mddTicketingSetConfig(mid, tid)` —
**wajib diisi benar**, kalau tidak kartu akan ditolak.

---

## 6. Ringkasan temuan untuk keputusan

| # | Temuan | Status |
|:-:|:--|:--|
| 1 | MK/MC/WK berasal dari **reader**, bukan server | ✅ terbukti |
| 2 | Kunci kartu (MASTER/WORKING/MAC) berasal dari **server** via key ceremony | ✅ terbukti |
| 3 | Auth Crypto1 = **firmware reader** | ✅ terbukti |
| 4 | `setRandom` **dipatok** ⇒ key ceremony deterministik | ✅ terbukti |
| 5 | `readerLib` = vendor SDK → benturan D15 | 🔴 **perlu keputusan Aji** |
| 6 | `mifare_mid`/`mifare_tid` wajib dari server | ✅ terbukti |
