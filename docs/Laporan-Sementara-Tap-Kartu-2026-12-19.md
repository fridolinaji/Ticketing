# Laporan-Sementara-Tap-Kartu-2026-12-19.md

> ⏸️ **STATUS: DIHENTIKAN SESAAT atas permintaan Aji (19 Des 2026, ~13:20 WIB).**
> Semua proses build/test sudah dihentikan. Tidak ada proses yang berjalan
> di background.Repo & tablet dalam kondisi **konsisten & terverifikasi**
> (bukan kondisi setengah jalan).

---

## 1. Ringkasan Eksekutif — 3 Masalah Found & Fixed

Tiga bug terisolasi, semuanya **terbukti dengan data nyata** (bukan asumsi):

| # | Masalah | Gejala ke Operator | Akar Masalah | Status |
|:--|:--|:--|:--|:--|
| **B1** | Error **HTTP 401** saat tap kartu | `GAGAL` / `Kode 65535` / `Tidak bisa menghubungi server: HTTP 401 Unauthorized` | `ValidationRequest` DTO **tidak punya** field `tid` + `username`, padahal endpoint `api/v1/card-validation` dilindungi middleware `vendor.device` yang mewajibkannya | ✅ **FIXED** |
| **B2** | UI tampil "Reader: belum terdeteksi" padahal reader hidup | `Reader: belum terdeteksi` (merah) | `onReaderState(true)` di `CardReaderPoller` **hanya** dipanggil saat reader **kosong**; saat kartu terbaca status tak pernah di-update | ✅ **FIXED** |
| **B3** | Koneksi tablet→server bermasalah | `Failed to connect to /127.0.0.1:8010` | Server dev di WSL2 NAT + tidak ada rule firewall inbound | ✅ **FIXED** (firewall + Base URL LAN) |

**Bukti utama (logcat tablet, 19 Des 2026):**
```
SEBELUM FIX:
  --> POST http://192.168.1.24:8010/api/v1/card-validation (49-byte body)
  <-- 401 Unauthorized http://192.168.1.24:8010/api/v1/card-validation

SESUDAH FIX:
  --> POST http://192.168.1.24:8010/api/v1/card-validation (117-byte body)
  <-- 200 OK http://192.168.1.24:8010/api/v1/card-validation (132ms)
```
Body naik 49 → 117 byte ⇒ identitas perangkat (`tid` + `username`) ikut terkirim.

---

## 2. Detail Masing-masing Bug

### 2.1 B1 — HTTP 401 pada `card-validation` (BLOCKER UTAMA)

**Bukti pembuktian (probe middleware server, 19 Des 2026):**
```
payload={"card_number":"DBA7FD9F"}                                            -> HTTP 401
payload={"card_number":"DBA7FD9F","tid":"pos-taman-kyai-langgeng-1-0051"}     -> HTTP 401
payload={"card_number":"DBA7FD9F","tid":"pos-...-0051","username":"kasir01"}  -> HTTP 200
```

**Kronologi akar masalah:**
1. `POST /api/v1/card-validation` berada di group middleware `vendor.device`
   (`backend/routes/prepaid.php:44-50`).
2. `AuthenticateVendorDevice` mewajibkan `tid` (terminal terdaftar + aktif)
   **DAN** `username` (jejak audit) — kalau kurang ⇒ 401.
3. `ValidationRequest` (`PrepaidDtos.kt`) hanya punya `bin`, `card_number`, `card_uid`.
4. DTO lain di file yang sama (`TopupInquiryRequest`) **sudah** punya `tid`+`username`
   ⇒ top-up jalan, validasi tidak. Pola benar sudah ada, cuma DTO validasi tertinggal.

**Perbaikan (APP — pilihan Aji):**
| File | Perubahan |
|:--|:--|
| `device-apps/shared/.../api/PrepaidDtos.kt` | Tambah `@SerialName("tid")` + `@SerialName("username")` ke `ValidationRequest` |
| `device-apps/loket/.../data/LoketRepository.kt` | `validateCard(cardNumber, cardUid, tid, username)` |
| `device-apps/loket/.../ui/LoketViewModel.kt` | `validateCardNow(number, uid)` → teruskan `tid` + `username` + UID reader |

**Kenapa `mid`/`bid` SENGAJA tidak dikirim:** merchant harus ditentukan server
dari mapping terminal (`prepaid_merchant`), bukan dari payload ⇒ mencegah
cross-tenant. Kalau `mid` ikut payload dan berbeda ⇒ `merchant_mismatch` (401).

**TDD:**
- RED terbukti: `Unresolved reference 'tid'` / `'username'` saat DTO di-revert.
- GREEN: 4/4 test pass.
- Test baru: `device-apps/loket/src/test/.../LoketCardValidationAuthTest.kt` (4 test).

### 2.2 B2 — Status reader buntet di "belum terdeteksi"

**Bukti:** `dc_open = 180` (sukses), `readCard OK — uidTerbaca=true`,
`dumpsys usb` → reader ada di `/dev/bus/usb/001/007` (VID 9595 = 0x257B,
PID 40961 = 0xA001) — TAPI UI tetap `Reader: belum terdeteksi`.

**Akar:** `CardReaderPoller.kt:100-105` — `onReaderState(true)` hanya dipanggil
di cabang `handle == null` (reader kosong). Justru saat kartu **sedang terbaca**
status tidak pernah di-update.

**Perbaikan:** panggil `onReaderState(true)` juga di cabang kartu terbaca.
Kontrak fail-closed (`onReaderState(false)` saat gerbang belum terverifikasi)
**tidak berubah** — ada test khusus yang mengunci itu.

**TDD:** RED = 1 failure ("reader harus dilaporkan SIAP saat kartu terbaca"),
7 test lain tetap hijau. GREEN = 8/8.

### 2.3 B3 — Firewall Windows + Base URL LAN

- Rule `ticketing-dev-8010` — inbound TCP 8010, `Profile Any`,
  `RemoteAddress LocalSubnet` (bukan `Any` — hanya jaringan lokal).
- Base URL APK: `http://127.0.0.1:8010/` → `http://192.168.1.24:8010/`
  (patch protobuf binary-safe di DataStore, file 426 → 429 byte,
  hasil baca balik identik byte-per-byte).
- `192.168.1.24` **sudah** diizinkan di `network_security_config.xml` debug
  ⇒ tidak perlu rebuild APK untuk bagian ini.
- Helper: `device-apps/tools/open-lan-firewall.sh` (mode 700, `bash -n` lolos).

**Konsekuensi:** tablet **tidak lagi butuh `adb reverse`** ⇒ Micro-USB boleh
dicabut agar USB-A jadi host (syarat reader enumerate) **tanpa** memutus
koneksi ke server. Ini menghapus hambatan lama "harus pilih debugging atau reader".

---

## 3. Breakthrough: Reader DECARD Resmi Ter-enumerate

Ditemukan lewat `dumpsys usb` + dmesg (bukan `lsusb` — lihat §6):

```
USB Host State:
  /dev/bus/usb/001/007: UsbDevice[mVendorId=9595, mProductId=40961,
    mManufacturerName=DC.Ltd, mProductName=Smart Card Reader, mVersion=2.0]

dmesg:
  usb 1-1.3.2: New USB device found, idVendor=257b, idProduct=a001
  usb 1-1.3.2: Product: Smart Card Reader
  usb 1-1.3.2: Manufacturer: DC.Ltd
```
9595 = 0x257B ✅, 40961 = 0xA001 ✅ — persis target `VID_257B&PID_A001`.

**Urutan yang berhasil:**
1. Siapkan ADB WiFi dulu (`tcpip 5555` ganda → `connect 192.168.1.49:5555`
   → shell `ALIVE_VIA_TCP`).
2. Cabut Micro-USB ⇒ USB-A jadi host ⇒ reader enumerate.
3. Tablet tetap bisa talk server lewat WiFi (tunnel tidak relevan).

**⚠️ Koreksi penting atas kesimpulan lama:** Previously saya menyimpulkan
"reader tidak ter-enumerate". Itu **SALAH** — reader sebenarnya ada.
Akar symptoms-nya: **SELinux AVC deny** pada `/sys/bus/usb/devices/*`
(`avc: denied { getattr } ... comm="lsusb"`) ⇒ `lsusb`/`ls` dari shell dan
`run-as` selalu kosong ⇒ pemeriksaan lama selalu menyimpulkan "tidak ada".

---

## 4. Angka Verifikasi (hasil run nyata)

| Suite | Hasil |
|:--|:--|
| Backend PHPUnit (Feature) | **780 tests / 2967 assertions — OK**, 0 failure/error |
| Device Debug (loket+shared+gate) | **313 tests — 0 failure / 0 error** |
| Device Release (loket+shared+gate) | **313 tests — 0 failure / 0 error** |
| ├ loket | 56 tests |
| ├ shared | 195 tests (dari 193, +2 test baru poller) |
| └ gate | 62 tests |
| TDD baru | `LoketCardValidationAuthTest` 4/4 · `CardReaderPollerTest` 8/8 |

**Belum dijalankan (saya hentikan sesuai permintaan):**
- JS test suite (`node --test tests/js/*.test.mjs`)
- Backend test suite **Unit** (hanya Feature yang dijalankan)
- E2E `GateCardE2EServerTest` (10 skenario) — tidak diulang
- Device full regression 4 varian (hanya Debug + Release unit test yang dihitung)

---

## 5. State Saat Ini & Artifact

### 5.1 APK ter-install di tablet (VERIFIED)
| Item | Nilai |
|:--|:--|
| Package | `id.mdd.ticketing.loket.debug` |
| Launcher label | `Loket (DEBUG)` |
| SHA-256 | `84ca6f5753891347544741fb763d26ef26dedadf6561df3e6a613eb90fbe9851` |
| Lokasi | `/mnt/d/Nugraha Group/Project Ticketing/APK Baru/loket-debug.apk` |
| Install | `Success` (upgrade in-place, DataStore dipertahankan) |
| Base URL | `http://192.168.1.24:8010/` |
| Tampilan akhir | `Kunci perangkat: OK` · `Reader: siap — tap kartu` |

**Perubahan UI setelah fix (bukti):**
```
SEBELUM:  Kartu=DBA7FD9F · GAGAL · Kode 65535 · HTTP 401 Unauthorized
SESUDAH:  Kartu=DBA7FD9F · "TIDAK BISA DIPAKAI: Kartu tidak terdaftar"
          + tombol "Daftarkan kartu ini"
          + "Kartu belum terdaftar di server. Tekan tombol untuk
             mengaktifkan kartu lalu mendaftarkannya."
```
⇒ Error **401 hilang**. Yang tampil sekarang adalah **respons bisnis yang
benar** (kartu memang belum terdaftar di server), bukan kegagalan sistem.

### 5.2 Git state
Commit terakhir: `b153364 docs(pilot): Base URL tablet -> LAN + helper firewall`

**File yang saya ubah (belum di-commit):**
```
 M device-apps/loket/.../data/LoketRepository.kt              (+30/-…)
 M device-apps/loket/.../ui/LoketViewModel.kt                (+21/-…)
 M device-apps/shared/.../api/PrepaidDtos.kt                 (+25)
 M device-apps/shared/.../card/CardReaderPoller.kt           (+10)
 M device-apps/shared/.../card/CardReaderPollerTest.kt        (+68)
?? device-apps/loket/src/test/.../LoketCardValidationAuthTest.kt  (baru, 9.6 KB)
```

**File dirty SESI PARALEL — TIDAK saya sentuh (harus dihormati):**
```
 M device-apps/bridge/.../card/CardService.kt
 M device-apps/bridge/.../SharedCodeIntegrityTest.kt
 M device-apps/bridge/.../card/CardServiceNativeTopUpTest.kt
 M device-apps/card-reader-vendor/.../MddNativeEngine.kt
 M device-apps/loket/src/main/AndroidManifest.xml   ← probe MasterCardDumpProbe (bukan saya)
?? device-apps/bridge/.../CardServiceNativeDeductTest.kt
?? device-apps/card-reader-vendor/.../MasterCardDumpProbe.kt
?? device-apps/card-reader-vendor/.../MasterHierarchyProbe.kt
?? device-apps/card-reader-vendor/.../MasterCardDumpProbeTest.kt
```
⚠️ File-file ini **tidak boleh ikut ter-commit** tanpa izin Aji.

---

## 6. Temuan Teknis yang Perlu Diketahui

### 6.1 SELinux AVC deny pada `/sys/bus/usb/devices`
```
avc:  denied  { getattr } for  pid=8383 comm="lsusb"
```
Shell & `run-as` **tidak bisa** `ls`/`lsusb` ke sysfs USB.
⇒ **Selalu** verifikasi reader via `dumpsys usb` (bagian "USB Host State")
   dan `dmesg | grep usb` — BUKAN `lsusb`.

### 6.2 `adb reverse` di atas transport TCP tidak bisa dipakai
- Client: `more than one device/emulator` (device-selection).
- Raw protocol: service `reverse:forward:...` → `FAIL unknown host service`.
- `forward` (bukan reverse) **berhasil** dengan `-s` yang sama.
⇒ Dinormalisasi lewat **LAN langsung** + firewall, bukan tunneling.
(USB reverse tetap hidup sebagai fallback.)

### 6.3 Endpoint `api/v1/card-validation` tidak punya scoping merchant di handler
`PrepaidController::cardValidation()` query `Card::query()->where(card_number|uid)`
**tanpa filter merchant**. Middleware sudah mengunci merchant ke terminal,
jadi jalur ini aman — tapi_card_ lookup-nya sendiri tidak di-scope.
⇒ **Catatan untuk review keamanan terpisah** (bukan blocker pilot).

---

## 7. Yang BELUM Selesai / Risiko Terbuka

| Item | Status | Catatan |
|:--|:--|:--|
| **Kartu DBA7FD9F belum terdaftar** | ⏳ | Butuh tap tombol "Daftarkan kartu ini" → alur registrasi K-C (UID-only, persona default server). Perlu diuji end-to-end. |
| Flow **top-up** di tablet | ⏳ | `topup-inquiry`/`topup-confirm` sudah punya `tid`+`username` ⇒ DUGAAN aman, tapi **belum diverifikasi di tablet**. |
| Flow **potong / refund** | ⏳ | Belum disentuh di pilot ini. |
| JS test suite | ⏸️ | Tidak dijalankan ( dihentikan ). |
| Backend Unit suite | ⏸️ | Tidak dijalankan ( dihentikan ). |
| E2E 10 skenario | ⏸️ | Tidak diulang. |
| Audit server `card.inquiry` | ❌ | **Belum pernah tercatat** — `card-validation` tidak writes ke `audit_logs` (hanya `crypto.key_ceremony.*`). Jadi verifikasi alur Loket harus lewat **UI + logcat + isi respons**, bukan audit. |
| Release APK | ⏳ | Hanya debug yang di-build ulang. Release masih perlu rebuild agar ikut membawa fix B1 + B2. |
| `GateController::keyCeremony()` | ⚠️ | Masih bisa menimpa SN kredensial server dari request device (catatan review keamanan, di luar scope sesi ini). |
| Durable offline queue | ❌ | Belum ada — K-A1 tetap memblokir go-live. |

---

## 8. Langkah Berikutnya (saat Aji lanjut)

1. **Verifikasi final tap di tablet** (Aji): tap kartu → cek tombol
   "Daftarkan kartu ini" → tap → kartu terdaftar → panel "Saldo:" tampil.
2. **Test top-up** di tablet: pilih nominal → Top Up → cek approval code
   → konfirmasi → cek saldo server naik.
3. **Commit** 6 file + 1 test file saya (tanpa ikut dirty files sesi paralel).
4. **Rebuild release APK** agar membawa fix B1 + B2 (release tetap HTTPS-only).
5. Lanjut test **Gate** dengan kartu yang sama.

---

## 9. Catatan Jujur

- **Tidak ada klaim tanpa bukti.** Semua angka di laporan ini hasil run nyata
  (logcat tablet, `dumpsys usb`, dmesg, output PHPUnit/Gradle, probe HTTP).
- **Koreksi atas kesimpulan sebelumnya:** "reader tidak ter-enumerate" ternyata
  **salah** — reader ada; yang masalah adalah akses sysfs yang diblokir SELinux.
- **Satu kebocoran nilai di log terminal** (bukan di dokumen ini): saat
  parser protobuf salah baca, hexdump DataStore sempat tercetak dan berisi
  device token + shared key. File scratch yang memuatnya sudah dihapus;
  nilai server tidak berubah. Tidak ada secret di dokumen ini.
- **Tidak ada proses yang dibiarkan berjalan.** Semua background process
  sudah berhenti.
