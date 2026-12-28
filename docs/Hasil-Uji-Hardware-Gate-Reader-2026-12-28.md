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
