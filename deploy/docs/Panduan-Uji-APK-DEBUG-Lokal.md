# Panduan Uji APK Gate & Loket (DEBUG) di Server Lokal

> Untuk: Aji — menguji APK debug di HP/tablet/emulator **tanpa** menyentuh server klien.
> Server lokal: `php artisan serve` di mesin ini, database PostgreSQL lokal (port 5433).

---

## ✅ Yang sudah disiapkan

| Komponen | Status |
|:--|:--|
| Server lokal | **JALAN** di `0.0.0.0:8000` · `/api/health` → 200 `{"status":"ok"}` |
| Database lokal | PostgreSQL lokal `ticketing` (port 5433) · 26 migrasi **semuanya Ran** |
| Lisensi lokal | aktif s/d **21 Jan 2027** (trusted key dev `k-devtest`) |
| Terminal uji | `GATE01` (tipe **Gate**) · `LOKET1` (tipe **Loket**) |
| Pemetaan wahana | `GATE01` → kode_gate 2 · `LOKET1` → kode_gate 77 |
| APK debug | `gate-debug.apk` · `loket-debug.apk` (label di launcher: **"Gate (DEBUG)"** / **"Loket (DEBUG)"**) |
| Endpoint teruji | `POST /dolan/v1/device/claim` → **200** (device_token + shared_key_hex) |

> ⭐ **Server klien TIDAK disentuh sama sekali.** Semua di atas lokal.

---

## 🖥️ Alamat server (pilih sesuai perangkat)

| Dipakai di | Base URL |
|:--|:--|
| **Emulator Android** | `http://10.0.2.2:8000/` |
| **Tablet/HP di LAN yang sama** | `http://192.168.1.33:8000/` (IP PC dev, 28 Des 2026 — cek ulang dengan `ip -4 addr show`) |
| **Tablet via kabel USB** (`adb reverse tcp:8000 tcp:8000`) | `http://127.0.0.1:8000/` |

Ketiganya sudah **di-whitelist** di `network_security_config` build **debug**
⚠️ **Whitelist = IP PC saat build.** Kalau IP PC berubah, tambahkan IP baru ke
`device-apps/{gate,loket}/src/debug/res/xml/network_security_config.xml` lalu build ulang
APK debug — kalau tidak, Android menolak HTTP dengan "Cleartext HTTP traffic not permitted".
(build **release** tetap HTTPS-only — itu aturan produksi).

---

## 👣 Langkah Uji

### 1. Pastikan server lokal hidup

```bash
curl -s http://127.0.0.1:8000/api/health     # harus: {"status":"ok",...}
```

Kalau belum jalan:

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
PHP_CLI_SERVER_WORKERS=4 php artisan serve --host=0.0.0.0 --port=8000
```

### 2. Terbitkan kode pairing (berlaku 24 jam)

```bash
cd /home/hype_amd/workspace/ticketing-wahana
php deploy/scripts/local-test-setup.php
```

Skrip mencetak **Kode Terminal** + **Kode Pairing** baru untuk `GATE01` & `LOKET1`.
Idempoten — jalankan ulang kapan saja untuk refresh kode.

### 3. Install APK debug

```bash
adb install -r device-apps/gate/build/outputs/apk/debug/gate-debug.apk
adb install -r device-apps/loket/build/outputs/apk/debug/loket-debug.apk
```

> Build debug memakai applicationId **berbeda** (`.debug`) ⇒ aman berdampingan
> dengan APK release di perangkat yang sama.

### 4. Isi form di layar "Hubungkan ke Server"

| Kolom | Isi |
|:--|:--|
| **Alamat Server** | `http://10.0.2.2:8000/` (emulator) · `http://192.168.1.33:8000/` (LAN) · `http://127.0.0.1:8000/` (adb reverse) |
| **Kode Terminal** | `GATE01` (untuk Gate) · `LOKET1` (untuk Loket) |
| **Kode Pairing** | dari output `local-test-setup.php` |
| **Nama Operator** | bebas, mis. `Aji` |

Tap **"Hubungkan ke Server"** → kalau server sehat, muncul token & shared key
⇒ app tersambung.

---

## 💰 Uji Alur Uang — Top-up (Loket) → Deduct (Gate)

⭐ Ini yang **benar-benar diuji**: uang masuk lewat Loket, lalu dibelanjakan di Gate.
Saldo **server-authoritative** dan disimpan **per `kode_gate`** ⇒ top-up harus diarahkan ke
`kode_gate` **yang sama** dengan gerbang tempat kartu dibelanjakan.

### Data uji (sudah disiapkan di DB lokal)

| Item | Nilai |
|:--|:--|
| Kartu | `CB77F59F` (sudah terdaftar, tipe 4) |
| Wahana / `kode_gate` | **2** (= `GATE01`) — pilih yang ini di layar top-up Loket |
| Saldo awal bucket kode_gate 2 | **50000** (sudah di-top-up manual) |
| Fee gate (potongan per tap) | **25000** |
| Kuota gate | 2 tiket |

### Langkah

| # | Aplikasi | Aksi | Harap terlihat |
|:-:|:--|:--|:--|
| 1 | **Loket** | Layar top-up → pilih wahana **kode_gate 2**, kartu `CB77F59F`, nominal (mis. 50000) → konfirmasi | "Top-up berhasil", saldo naik |
| 2 | **Gate** | Tap kartu `CB77F59F` | Saldo sebelum 50000 → setelah **25000**, "tap berhasil" |
| 3 | **Gate** | Tap kartu yang sama lagi | Saldo 25000 → **0**, atau "saldo tidak cukup" |
| 4 | **Loket** | Lihat saldo kartu | Saldo terpotong sesuai tap |

### Kalau hasilnya "Insufficient fund" (4099)

Saldo dibaca dari bucket `(kartu, kode_gate)`. Kalau top-up diarahkan ke `kode_gate` lain
(mis. 77 = `LOKET1`), uangnya **tidak** terlihat di gate `kode_gate 2` ⇒ 4099.
⇒ Pastikan di langkah 1 wahana yang dipilih = kode_gate **2**.

### Kalau palang tidak terbuka

`may_open_barrier` = true hanya kalau saldo cukup **dan** server mengizinkan.
Palang **belum terpasang** (Fase 3 belum dikerjakan) ⇒ deduct tetap sukses, saldo tetap terpotong,
tetapi pintu tidak terbuka. Itu normal sampai Fase 3 selesai.

## 🛠️ Kalau Ada Masalah

| Gejala | Penyebab | Solusi |
|:--|:--|:--|
| "Tidak bisa menghubungi server" | Base URL salah / server mati | Cek `curl http://127.0.0.1:8000/api/health`, pastikan URL **diawali `http://`** + **diakhiri `/`** |
| Cleartext HTTP ditolak | host tak ada di whitelist debug | Pakai `10.0.2.2` / `127.0.0.1` / `192.168.1.33` — IP PC lain harus ditambah dulu di `network_security_config` (debug) lalu build ulang |
| "Kode pairing salah atau kedaluwarsa" | kode dipakai atau lewat 24 jam | Jalankan ulang `local-test-setup.php` |
| "Terminal tidak ditemukan" | kode terminal salah | Pakai `GATE01` / `LOKET1` persis |
| "Perangkat tidak dikenali" (401) | device token lama | Hapus data app / install ulang (`adb uninstall` lalu `adb install`) |
| Tablet tak bisa kontak `192.168.1.33` | firewall / beda WiFi | Pakai `adb reverse tcp:8000 tcp:8000` → Base URL `http://127.0.0.1:8000/` |
| APK label sama dengan release | salah pasang APK | Yang benar berlabel **"(DEBUG)"** di launcher |

---

## 🧹 Mematikan Server

```bash
# cari PID listener lalu kill (jangan pkill blanket — ada service lain)
ss -lptn "sport = :8000" | grep -oP 'pid=\K[0-9]+' | head -1 | xargs -r kill
```

---

## ⚠️ Batasan Penting

1. **Data uji ada di DB lokal** — tidak ada hubungannya dengan data server klien.
   Menghapus/merusak isi DB lokal tidak merusak data klien.
2. **Kode pairing lokal** berumur 24 jam dan **sekali pakai** (sudah
   diuji: claim kedua dengan kode sama → HTTP 401).
3. **Build debug mengizinkan HTTP cleartext** ke 4 host. **Jangan pakai APK
   debug di perangkat yang dipakai klien** — build release tetap HTTPS-only.
4. **Butuh KVM untuk emulator.** Emulator Android x86_64 butuh akses `/dev/kvm`.
   Kalau error *"This user doesn't have permissions to use KVM"*, jalankan sekali:

   ```bash
   sudo usermod -aG kvm $USER
   exec newgrp kvm          # atau restart WSL
   ```

   Setelah itu: `adb devices` harus menampilkan `emulator-5554`.

---

## 📎 Lampiran — Data Uji Lokal

| Objek | Nilai |
|:--|:--|
| Merchant | id 1 · `taman-kyai-langgeng` · Taman Wahana Ecopark |
| Akun admin | `admin` (SuperAdmin) — password ada di `.env` lokal |
| Terminal Gate | `GATE01` → kode_gate 2 |
| Terminal Loket | `LOKET1` → kode_gate 77 |
| Tipe Loket | `terminal_types.code = 3` (sama dengan produksi, Opsi B 23 Des 2026) |
| Endpoint device | `POST /dolan/v1/device/claim` |
| Skrip setup | `deploy/scripts/local-test-setup.php` (idempoten) |
