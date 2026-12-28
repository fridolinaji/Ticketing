# Hasil Uji Hardware Gate — Reader DECARD & Siklus Uang (28 Des 2026)

**Status:** 🟢 **TERBUKTI DI HARDWARE ASLI** (tablet SUNMI T2mini, Android 7.1.1, reader DECARD USB)
**Perangkat:** T2mini `TN03201E40006` · IP WiFi `192.168.1.39` · SN app `ANDROID-67835c85728ca960`
**APK uji:** Gate-DEBUG `0.3.3` (versionCode 6) · Loket-DEBUG `0.3.2` (versionCode 5)
**Server uji:** lokal `http://192.168.1.33:8010` (PostgreSQL `127.0.0.1:5433`, DB `ticketing`)

---

## 1. Ringkasan

Laporan klien: "APK Gate release → tap kartu → **kode 5 / Kartu tidak ditemukan**".
Temuan di lapangan: **bug APK nyata (3 cacat)** + **1 jebakan UI** + **1 cacat lingkungan**.

| # | Temuan | Status |
|:-:|:--|:--|
| C1 | Gate **tidak pernah** mendaftarkan konteks USB reader (`UsbReaderProvider.install()` hanya ada di Loket) ⇒ `dc_open` tak pernah jalan | ✅ **diperbaiki** (commit `82ed9d3`) |
| C2 | Gate membuat **instance engine native sendiri**, bukan `MddNativeEngine.shared` ⇒ dua stack native berebut reader & state kartu | ✅ **diperbaiki** (commit `82ed9d3`) |
| C3 | Jalur baca native **satu percobaan** anti-collision + `timeoutMs` diabaikan ⇒ kartu yang diletakkan telat tak terdeteksi & UI bisa menggantung | ✅ **diperbaiki** (commit `5e702ae` + `82ed9d3`) — `CardDetectLoop` (retry 200 ms sampai deadline) + `CardDetectGuard` (deadline paksa + single-flight) |
| U1 | Tombol **"Coba Lagi"** = kamera/QR, **bukan** reader kartu. Jalur kartu = tombol **"TAP KARTU"** | ⚠️ **perlu komunikasi ke klien** |
| U2 | Kode 5 dipakai untuk semua penyebab. Kini ada kode jujur: `65485` reader belum siap · `65486` timeout · `65487` reader sibuk | ✅ **diperbaiki** |
| E1 | Tablet **WAJIB mode USB HOST** — kabel ke PC mematikan reader (kabel dicabut saat uji) | ⚠️ ** SOP lapangan** |
| E2 | Windows Firewall **drop inbound** ⇒ tablet timeout. Port **8010 sudah diizinkan** ⇒ pakai `http://192.168.1.33:8010` (bukan 8000) | ⚠️ **catatan environment** |

---

## 2. Bukti di logcat (app Gate-DEBUG, PID 10076)

```
12-28 13:31:23.232 I UsbPermission: Permission USB reader: granted=true device=/dev/bus/usb/001/103
12-28 13:31:23.233 I UsbReaderProvider: Hasil permission USB reader: true (sudahDisetujuiOperator=true, ditolakTerakhir=false)
12-28 14:04:59.679 I MddNativeEngine: readCard: dc_card_n_hex status=0000      ← KARTU TERDETEKSI (bukan 1003 "no card")
12-28 14:04:59.690 I MddNativeEngine: readCard OK — uidTerbaca=true saldo=0 tipeKartu=0
```

Status reader dari `dumpsys usb`:
```
/dev/bus/usb/001/104: UsbDevice[mVendorId=9595,mProductId=40961,mManufacturerName=DC.Ltd,mProductName=Smart Card Reader]
```
⇒ VID `0x257B` / PID `0xA001` = reader DECARD ✔

---

## 3. Bukti siklus uang (DB lokal, kartu `CB77F59F` id=11)

| Waktu | id | tipe | kode_gate | amount | prev → last | device |
|:--|:--|:--|:--|--:|:--|:--|
| 14:04:47 | 33 | **deduct** | 2 | 25.000 | 50.000 → 25.000 | GATE01 |
| 14:04:48 | 34 | **refund** | 2 | 25.000 | 25.000 → **50.000** | GATE01 |
| 14:11:01 | 35 | **topup** | 77 | 50.000 | 0 → 50.000 | (Loket) |

Pairing yang terpakai:
```
id 7 | terminal GATE01 | kode_gate 2 | consumed 13:46:07 | ANDROID-67835c85728ca960
id 8 | terminal LOKET1 | kode_gate 77 | consumed 14:07:55 | ANDROID-67835C85728CA960
```
⇒⭐ Pairing **huruf besar** (Loket) & **huruf kecil** (Gate) sama-sama berhasil ⇒ hotfix case-insensitive bekerja dua arah.

### Perilaku palang (fail-closed) — terbukti
Deduct berhasil (server authoritative), **palang GAGAL** (transport Fase 3 belum ada) ⇒
UI: *"Gagal (kode -1) — Palang gagal, saldo dikembalikan ke kartu."* ⇒ **refund otomatis**, saldo kembali 50.000 ✔

### Top-up Loket — tulis native ke kartu berhasil
UI: *"TOP UP BERHASIL — Saldo sudah bertambah. Kartu: CB77F59F, Nominal: Rp50.000, Saldo baru: Rp50.000"* ✔

---

## 4. Cara akses tablet dari PC (runbook)

```bash
# 1) sekali saja (Administrator, UAC): bind USB/IP
usbipd bind --busid <BUSID>        # ⚠ busid berubah tiap re-enumerate (1-1 → 1-2)

# 2) udev rule WSL (sekali saja, butuh sudo)
echo 'SUBSYSTEM=="usb", ATTR{idVendor}=="05c6", MODE="0660", GROUP="plugdev"' \
  | sudo tee /etc/udev/rules.d/51-android-usb.rules >/dev/null
sudo udevadm control --reload-rules && sudo udevadm trigger --subsystem-match=usb

# 3) attach + adb
usbipd attach --busid <BUSID> --wsl
adb devices -l

# 4) ⭐ ADB NIRKABEL ⇒ kabel boleh dicabut (reader butuh mode HOST)
adb tcpip 5555 && adb connect 192.168.1.39:5555
adb -s 192.168.1.39:5555 shell input tap 170 408   # tombol "TAP KARTU"
```

**Base URL server lokal = `http://192.168.1.33:8010/`** (port 8010 sudah diizinkan Windows Firewall; 8000 **tidak**).

---

## 5. Yang MASIH terbuka

| Item | Status | Keterangan |
|:--|:--|:--|
| ⛔ **Fase 3 — transport palang konkret** | belum | Palang belum pernah terbuka; `SerialBarrierChannel` & `AutoBarrierTransport` sudah ada (Fase 1/2/4/4b/5/6) tapi belum ada adapter ke palang fisik |
| ⛔ Field test Gate **perangkat asli** | belum | Tablet uji ini adalah **device Loket**; Gate asli klien belum dipegang |
| ⚠️ Kamera T2mini gagal dibuka | belum | `Camera reopening attempted for 10000ms without success` + `Skipped 482 frames` ⇒ QR scanner perlu dimatikan saat mode kartu |
| ⚠️ Tombol "Coba Lagi" = kamera | belum | Perlu label/UX jelas: "TAP KARTU" untuk reader, "Coba Lagi" untuk QR |
| ⚠️ `adb reverse` erratic | workaround | `more than one device/emulator` ⇒ pakai jalur LAN 8010 |

---

## 6. Commit terkait

| Commit | Isi |
|:--|:--|
| `5e702ae` | `CardDetectLoop` + `CardDetectGuard` (policy murni, tanpa JNI) · kode error `65485/65486/65487` · factory `CardException` · 18 test baru (**503 test/varian hijau**, baseline 484) |
| `82ed9d3` | Gate `MainActivity`: `UsbReaderProvider.install()` + `requestPermission()` + `MddNativeEngine.shared(ctx)` · hunk `readCard` di `MddNativeEngine` (hunk pre-existing deduct tetap unstaged) |

**Status test saat ini:** 🟢 **503 test/varian** (`card-reader-vendor` 157 · `shared` 261 · `gate` 85) — 0 fail/error/skipped.
| `82ed9d3`+ | `GateCardCoordinator`: baca kartu dipindah ke `Dispatchers.IO` (UI beku 8 detik → hilang) + test `GateCardCoordinatorCardReadThreadTest` |


---

## 7. DIAGNOSTIK READER (S1 in-app + S3 APK mandiri) — 28 Des 2026

### Kenapa
Perangkat Gate diklaim punya **reader built-in**; APK Gate hanya bisa baca lewat
reader DECARD USB `257B:A001` (**cocok eksak** di 4 tempat, termasuk path
`dc_open` yang di-hardcode). Kita **tidak memegang** perangkat Gate asli ⇒
perangkatnya harus **melapor kemampuannya sendiri**.

### S1 — Diagnostik di dalam APK Gate (ikut build release)
| Komponen | Isi |
|:--|:--|
| `shared/device/ReaderCapabilities` | model murni (tanpa Android): USB, kapabilitas NFC, port serial, pemilihan transport runtime (`DECARD_USB` → `NFC_BUILTIN`), **pesan error jujur** |
| `shared/device/CardReaderHeuristics` | kandidat reader smartcard dari nama produk (`Smart Card Reader`, `CCID`, `PCSC`, `MIFARE`) ⇒ reader built-in model lain tidak terlewat |
| `card-reader-vendor/AndroidDeviceCapabilitiesProbe` | probe Android (USB + NFC + `/dev/tty*`), tanpa UID/saldo/token |
| UI Gate | tombol **"Diagnostik Reader"** di footer layar operator + section di layar Setup (device belum pairing) ⇒ **Salin** (clipboard) / **Simpan Berkas** |

### S3 — APK diagnostik mandiri (`id.mdd.ticketing.gate.diagnostic`)
- Tidak butuh server / pairing / login ⇒ bisa diinstall teknisi klien langsung di perangkat Gate asli.
- Mencoba `dc_open` pada **setiap** USB device dengan VID:PID **yang terdeteksi** (bukan hardcode) ⇒ membuktikan apakah reader built-in bisa dibuka driver DECARD.
- Laporan: info perangkat · daftar USB · hasil buka reader · NFC · kandidat port serial · **kesimpulan jujur**.

### Bukti di tablet T2mini (28 Des 2026)
In-app Gate:
```
transport aktif: DECARD_USB
reader DECARD USB: ada (izin=true)
NFC: adapter=true enabled=true readerModeSupported=false
perangkat USB (3): 058f:5608 (WebCam) · 0b95:772b (AX88772B) · 257b:a001 (Smart Card Reader, izin=YA)
```
APK mandiri:
```
--- 3. UJI BUKA READER (BasicOper.dc_open) ---
  257b:a001: dc_open=180, card=1003|无卡或无法寻到卡片   ← reader TERBUKA, kartu belum menempel
  058f:5608: dc_open=180, card=0001|操作失败
  0b95:772b: dc_open=180, card=FFFF|未知错误
--- 5. PORT SERIAL (kandidat palang) ---
  /dev/tty (rw) · /dev/ttyHSL0 (r) · /dev/ttyHSL1 (rw) · /dev/ttyHSL2 (rw) · /dev/ttyHSL3 (rw)
```

### ⭐⭐ TEMUAN PENTING — default port palang salah
`/dev/ttyS2` (default `DeviceSettings.gateSerialPort` di repo) **TIDAK ADA** di tablet ini.
Kandidat yang bisa read+write: **`/dev/ttyHSL1`, `/dev/ttyHSL2`, `/dev/ttyHSL3`** (`HSL0` read-only).
⇒ Fase 3 (transport palang) **wajib** memakai port dari device nyata, bukan default hardcode.

### Bug yang ditemukan & diperbaiki
`onProgress` dipanggil dari thread background tapi menyentuh `View` ⇒
`CalledFromWrongThreadException` ⇒ diagnostik gagal total di perangkat lapangan.
Semua progress kini lewat `main.post`.

### Commit & test
- `6394174` — S1 + S3 + fix thread UI.
- Test: shared 273 · gate 85 · card-reader-vendor 157 · gate-diagnostic 8 ⇒ **523 test/varian, 0 fail**.


---

## 8. SIKLUS UANG LENGKAP (reader dinamis) — 28 Des 2026 15:37

Top-up (Loket) → tap (Gate) → palang gagal → rollback, **semua di tablet nyata**:

| Tahap | Bukti |
|:--|:--|
| Reader dibuka dinamis | `ensureReaderOpen: dc_open(257b:a001) = 180` (VID:PID dari device terdeteksi) |
| Kartu dibaca | `dc_card_n_hex status=0000`, `uidTerbaca=true`, `saldo=0` (kartu tak pernah ditulis) |
| Deduct | `POST /dolan/v1/card/deduct` → **200 OK** |
| Palang | `Transport palang belum dipasang — palang TIDAK dibuka` (fail-closed) |
| Rollback | UI: "Palang gagal, saldo dikembalikan ke kartu." |
| Ledger | topup 0→50.000 · deduct 50.000→25.000 · refund 25.000→**50.000** (kode_gate 2) |

⭐ Saldo akhir **50.000** ⇒ tidak ada uang hilang.
⭐ Mapping `gate_sectors` terminal 13 (LOKET1) → kode_gate 2 **khusus DB test lokal**
(lmapping produksi tidak disentuh) ⇒ Loket & Gate satu gerbang.


---

## Tambahan 28 Des 2026 (sore) — P1–P3: I/O dinamis + profil server

**Commit:** `60987ab` (implementasi) · `5241736` (status plan).

### Yang sudah terbukti (tanpa Gate asli)
| Bukti | Hasil |
|:--|:--|
| Simulator palang (TCP relay4) | `*OUT1ON#` → `OUTPUT ON OK`, `*OUT1OFF#` → `OUTPUT OFF OK` |
| Rantai palang end-to-end vs **server TCP sungguhan** (`BarrierChainEndToEndTest`) | buka → OK, tutup → OK, server diam → **gagal (fail-closed)** |
| Profil I/O server (whitelist + clamp + default aman) | 7/7 backend test hijau |
| Device test suite | shared 309 · vendor 171 · nfc 20 · bridge 106 · gate 88 · diagnostic 8 ⇒ **0 fail/error** |

### Akar "Kode 5" di klien (konfirmasi dari RE vendor)
Reader Gate asli = **SPI on-board** `/dev/dc_spi32765.0`, vendor membuka dengan
`dc_open("COM", null, path, 115200)`. Tablet uji tidak punya reader USB ⇒ APK
lama (hanya mode AUSB) **tidak akan pernah** membacanya. Kini mode `COM`
masuk rantai kandidat: profil server → USB auto-pick → USB VID:PID → COM/board
→ hint vendor. APK diagnostik juga mencoba mode `COM` ⇒ teknisi bisa membuktikan
mode reader di perangkat asli.

### Status palang di UI
Footer operator menampilkan **"Palang: siap (ch N)"** atau
**"Palang: belum terkonfigurasi"** ⇒ palang mati tidak diam-diam.

### TERBLOKIR — P4 (uji perangkat)
Tablet **T2mini offline** (Wi-Fi down, 28 Des ~20:20) ⇒ bukti "`*OUT1ON#` dari
Gate menuju simulator" belum bisa dijalankan. Server lokal (8000/8010) dan
simulator (19911) sudah hidup & siap; begitu tablet online, uji langsung
dilanjutkan (tanpa perlu rebuild).
