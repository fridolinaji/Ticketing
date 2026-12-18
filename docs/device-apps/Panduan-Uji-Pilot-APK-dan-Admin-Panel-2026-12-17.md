# Panduan Uji Pilot — APK Device & Setup Admin Panel

**Tanggal:** 2026-12-17
**Status:** siap dites · **belum dideploy ke lokasi klien**

---

## 1. APK Device (sudah_signed, siap install)

| Aplikasi | File | Ukuran | Package | Versi |
|:--|:--|:--|:--|:--|
| **Gate** (gerbang) | `ticketing-GATE-pilot-v0.1.0.apk` | 44 MB | `id.mdd.ticketing.gate` | 0.1.0 (versionCode 1) |
| **Loket** (kasir) | `ticketing-LOKET-pilot-v0.1.0.apk` | 22 MB | `id.mdd.ticketing.loket` | 0.1.0 (versionCode 1) |

**Lokasi file** (di Windows):
```
C:\Users\HYPE AMD\Desktop\Ticketing-Wahana-APK\
  ├─ ticketing-GATE-pilot-v0.1.0.apk
  └─ ticketing-LOKET-pilot-v0.1.0.apk
```

**Signature (terverifikasi `apksigner verify` → exit 0):**
- Scheme: **APK Signature Scheme v2 = true**
- Signer DN: `CN=tkl-ecopark-pilot, OU=Mobile, O=Ticketing Wahana, L=Magelang, ST=Jawa Tengah, C=ID`
- Certificate SHA-256: `c4993647ff9a953516f5bc068f6c06a9c25a8a17e81944061fc0aa68208e32b8`
- Keystore: `/home/hype_amd/.ticketing/keystore/tkl-ecopark-pilot-release.p12` (mode 600, **di luar repo**)

⭐ **Kenapa pakai keystore sendiri (bukan debug key):** kalau signature berubah di kemudian
hari, Android **menolak update** ⇒ APK lama harus di-uninstall ⇒ data lisensi, cache master
data, dan antrean offline **hilang**. Pilot ini sudah pakai keystore yang sama untuk
build berikutnya.

⭐ **PENTING — simpan salinan keystore sekarang** (kalau hilang, APK tidak bisa di-update
selamanya):
```bash
cp /home/hype_amd/workspace/ticketing-wahana/device-apps/keystore.properties \
   ~/keystore-password-ticketing.txt && chmod 600 ~/keystore-password-ticketing.txt
```

### ⭐ APK terbaru (18 Des 2026) — ARSITEKTUR KARTU TOKEN UID (server-authoritative)

⭐⭐ **KARTU TIDAK PERNAH DITULIS.** Hanya UID yang dibaca; saldo/top-up/deduct
ditahan di server. Ini **menggantikan** APK 17 Des (arsitektur tulis-kartu).

Lokasi: `D:\Nugraha Group\Project Ticketing\APK Baru\`

| File | Package | Ukuran | SHA-256 | HTTP cleartext |
|:--|:--|--:|:--|:--|
| `gate-release.apk` | `id.mdd.ticketing.gate` | 46,750,410 B | `fe4497611db112297e7381d20a64e21d5aa0ee3283b62cbb54dfd2ed913d459d` | **DITOLAK** |
| `loket-release.apk` | `id.mdd.ticketing.loket` | 23,092,271 B | `8f7633c5754c89a55500fd2ac779a0f6eae4147159796c484a2b7fffc2350656` | **DITOLAK** |
| `gate-debug.apk` | `id.mdd.ticketing.gate.debug` | 53,870,646 B | `cd33b68275fd436dc93ffac51c339ea273fc1a00acf4e680a4317557a5213962` | BOLEH (IP dev) |
| `loket-debug.apk` | `id.mdd.ticketing.loket.debug` | 29,803,926 B | `7f223f370ff40fcf0698dff4ce42f083b9dbd9f0f77f28a3566490186dc62bba` | BOLEH (IP dev) |

Signature release terverifikasi `apksigner verify` → exit 0, **v2 = true**,
signer `CN=tkl-ecopark-pilot` — **SAMA** dengan APK 17 Des ⇒ **upgrade in-place
aman**, DataStore (nilai setup 7 field) **tidak hilang**.

⭐ **PENTING — release itu HTTPS-ONLY.** Verified dari APK final: tidak ada
`android:usesCleartextTraffic` dan tidak ada `networkSecurityConfig` ⇒ Android
(targetSdk 35) **menolak HTTP**. Layar setup form-nya **tidak** memvalidasi
https, jadi `http://` tetap bisa diketik lalu koneksi ditolak Android
(gejala: "Cleartext HTTP traffic not permitted"). **Pilih APK debug untuk
pilot LAN** — lihat §4.

⭐ **Backup APK lama (arsitektur tulis-kartu):**
`D:\Nugraha Group\Project Ticketing\APK Backup\2026-12-18-arsitektur-tulis-kartu-lama\`
(terverifikasi: hash identik, file tidak kosong).

### Cara install di tablet
1. Copy `.apk` ke tablet (USB / WiFi / Google Drive).
2. Buka file di tablet → izinkan "Install unknown apps" untuk aplikasi browser/files.
3. Gate & Loket boleh dipasang **berdua** di tablet yang sama (package ID berbeda).

### Cara install via ADB (kalau tablet sudah terhubung)
```bash
# ADB dari Windows
adb connect 192.168.1.22:5555
adb -s 192.168.1.22:5555 install -r "C:\Users\HYPE AMD\Desktop\Ticketing-Wahana-APK\ticketing-GATE-pilot-v0.1.0.apk"
```
Script siap: `device-apps/tools/deploy_loket_tablet.sh` (butuh `ADB` env var).

---

## 2. Link Admin Panel

| Cara | URL |
|:--|:--|
| Dari **browser Windows** | **http://localhost:8010** |
| Dari **tablet/HP di WiFi yang sama** | **http://192.168.1.24:8010** |
| Dari **WSL langsung** | http://127.0.0.1:8010 |

**Server:** `php artisan serve --host=0.0.0.0 --port=8010` (sudah jalan).
**Login:** username `admin` · password = isi `SEED_ADMIN_PASSWORD` di
`backend/.env` (28 karakter, tidak dicetak di dokumen ini demi keamanan).

> ⚠️ Ini server **dev lokal** (DB `ticketing` di PostgreSQL localhost:5433), bukan server
> klien. Jangan pakai untuk transaksi nyata.

---

## 3. Setup Wahana & Pricing di Admin Panel

### ⚡ Konsep kunci (baca dulu, 30 detik)

Sistem ini **per wahana** (per `kode_gate`), bukan satu saldo global:

```
Kartu  ──►  1 bucket rupiah per kode_gate
              Wahana 1 (kode_gate 1)  → saldo sendiri
              Wahana 2 (kode_gate 2)  → saldo sendiri
```

- **1 wahana = 1 `kode_gate`** (divalidasi sistem; duplikat ditolak).
- Top-up di kasir **harus pilih wahana** ⇒ saldo masuk ke bucket wahana itu saja.
- Gerbang hanya boleh memotong saldo dari bucket **gate-nya sendiri**.

### Langkah A — Tambah Wahana (+ harga + kuota, 1 form)

Menu **Admin → Wahana** (atau langsung: `http://localhost:8010/admin/wahana`).

| Field | Isi | Catatan |
|:--|:--|:--|
| Kode Wahana | mis. `WHA-003` | Unik, maks 50 karakter |
| Nama Wahana | mis. `Kereta Mini` | |
| Tipe | `wahana` | |
| Kategori | (opsional) | |
| Durasi (menit) | mis. `5` | Durasi wahana |
| Sewa Deposit | `0` | Kalau tidak ada |
| **Harga** | mis. `25000` | **Rupiah penuh, tanpa titik** |
| **Kode Gate** | mis. `2` | **Wajib, ≥1, unik per wahana** |
| Nama Sektor | mis. `Sektor Wahana Mini` | Nama internal |
| Kuota | mis. `20` | Kuota main per sesi |

Klik **Simpan** ⇒ sistem otomatis membuat 3 hal sekaligus:
1. `products` (katalog wahana),
2. `product_sectors` (sektor + `kode_gate` + kuota),
3. `product_prices` (harga default, `price_type='default'`).

✅ **Sudah dibuktikan jalan**: uji POST nyata dari panel → `WHA-TEST-99` terbentuk lengkap
(produk + sektor kode_gate 9 + harga default 30000), lalu dihapus lagi.

### Langkah B — Ubah Harga Wahana yang Sudah Ada

Di tabel wahana, baris wahana → form **Ubah** (inline di halaman yang sama).
Isi **Harga** baru ⇒ harga default ikut diperbarui (`product_prices.price_type='default'`).

> ⚠️ **Belum ada season pricing.** Yang aktif hanya `price_type='default'`.
> Kalau klien mau hargahigh-season, itu fitur terpisah (D6) — dan **go-live diblokir**
> selama belum diimplementasikan.

### Langkah C — Petakan Terminal Gerbang → Wahana

Menu **Admin → Terminal** (`http://localhost:8010/admin/terminal`).

1. Cari baris terminal gerbang.
2. Di kolom **"Wahana Dijual"**, pilih sektor/wahana dari dropdown.
3. Isi **Kuota** (opsional, default ikut dari wahana).
4. Klik **Simpan** ⇒ muncul badge sektor + kode gate.

⭐ **Aturan (sistem menolak, bukan error 500):**
- Terminal bertipe **GATE** hanya boleh punya **SATU** wahana (R2). Kalau mau ganti,
  hapus mapping lama dulu.
- Terminal **LOKET** boleh punya banyak wahana.
- Mapping wajib **1 terminal GATE ↔ 1 `kode_gate`** supaya gerbang tahu bucket mana
  yang dipotong.

### Langkah D — Verifikasi (WAJIB, sebelum tes device)

Buka **Admin → Laporan → Pendapatan per Wahana**
(`http://localhost:8010/admin/reports/gate-revenue-report`).

Harus muncul **1 baris per `kode_gate`** yang/setup, kolom:
`Kode Gate` · `Kode Wahana` · `Nama Wahana` · `Penjualan` · `Terpakai` ·
`Pendapatan` · `Saldo Wahana` · `Jumlah Transaksi`.

- `Saldo Wahana` = **saldo bucket** (sumber kebenaran yang sama dengan otorisasi).
- `Pendapatan` = Penjualan + Terpakai.

### Langkah E — Uji Alur (di panel, tanpa tablet)

Menu **Loket → Top-up Kartu** (`http://localhost:8010/loket/kartu/topup`):
1. Register kartu (UID kartu).
2. Pilih **wahana** (dropdown) → isi nominal → **Inquiry** → **Confirm**.
3. Saldo harus muncul di blok **"Saldo per wahana"**.
4. Struk harus menyebut **nama wahana** + **kode gate**.

---

## 4. Setup Awal di Tablet (device)

### Gate — Opsi A (APK baru): pairing 3 field

Pada instalasi Gate yang belum dikonfigurasi, layar meminta:

| Field | Isi | Darimana |
|:--|:--|:--|
| **Base URL** | mis. `http://192.168.1.24:8010/` (**akhiri `/`**) | URL server di LAN |
| **Kode Gate** | integer positif, mis. `1` | Admin → Terminal → mapping wahana |
| **Kode Pairing** | 6 digit, sekali pakai, berlaku 15 menit | Admin → Terminal → **Terbitkan Kode Pairing** |

1. Pastikan terminal Gate sudah dibuat dan dipetakan ke tepat satu wahana.
2. Dari **Admin → Terminal**, terbitkan kode untuk terminal tersebut. Kode hanya tampil sekali; masukkan segera di tablet.
3. Ketuk **Pairing & Mulai**. Server mengirim `mid`, `terminal_code`, device token, shared key, dan SN; aplikasi menyimpan konfigurasi otomatis.
4. Jika kode salah/kedaluwarsa/terpakai, minta kode baru. Jangan foto atau membagikan kode.

Token dan shared key **tidak perlu diketik** dan tidak ditampilkan pada halaman admin. Kode pairing juga tidak disimpan di konfigurasi tablet.

> Tablet & komputer harus berada pada WiFi/LAN yang dapat saling menjangkau. `localhost` pada tablet menunjuk ke tablet itu sendiri. HTTP pada contoh hanya untuk dev/pilot lokal; **production wajib HTTPS**.

### Loket — layar setup manual lama (7 field, TIDAK berubah)

Pairing Opsi A **khusus Gate**. Loket masih memakai `LegacyDeviceSetupScreen` — sama
seperti APK pilot sebelumnya, jadi **konfigurasi tablet yang sudah ada tetap terbaca**
saat APK di-upgrade (signature & `versionCode` sama ⇒ `adb install -r` tidak menghapus data).

#### ⚠️ PILIH APK DULU — release (HTTPS) atau debug (HTTP LAN)?

| | `loket-release.apk` | `loket-debug.apk` |
|:--|:--|:--|
| Package | `id.mdd.ticketing.loket` | `id.mdd.ticketing.loket.debug` |
| Base URL `http://192.168.1.24:8010/` | ❌ **ditolak Android** | ✅ boleh |
| Base URL `https://…` | ✅ | ✅ |
| Kapan | **produksi** (domain klien + HTTPS) | **pilot LAN sekarang** |
| Signing | `CN=tkl-ecopark-pilot` | debug key |

⭐ **Untuk pilot LAN pakai `loket-debug.apk`** — server dev masih HTTP.
Release **wajib** HTTPS (hard rule #10) dan APK final sudah diverifikasi:
tidak ada `usesCleartextTraffic`, tidak ada `networkSecurityConfig` ⇒ Android
menolak HTTP. Layar setup **tidak** memvalidasi https, jadi `http://` tetap
bisa diketik lalu koneksi ditolak Android — gejalanya:
`CLEARTEXT communication to 192.168.1.24 not permitted by network security policy`.

⭐ **Debug & release bisa dipasang berdua** (package berbeda) ⇒ Aji bisa pasang
release sekarang (untuk lihat tampilan final) DAN debug untuk uji pilot LAN.

⚠️ Cleartext di build debug **HANYA** diizinkan ke `192.168.1.24`, `10.0.2.2`,
`127.0.0.1`, `localhost`. Kalau IP server berubah ⇒ tambah domain-nya di
`device-apps/loket/src/debug/res/xml/network_security_config.xml` lalu build ulang.

Layar asks **7 field** (bukan 4 — ini koreksi terhadap versi panduan sebelumnya):

| Field | Isi | Wajib? | Darimana |
|:--|:--|:--|:--|
| **Base URL server** | `http://192.168.1.24:8010/` (**akhiri `/`**) | ✅ | URL server di LAN |
| **Merchant ID** | `taman-kyai-langgeng` | ✅ | `Admin → Wahana/Outlet` |
| **Kode Terminal** | mis. `pos-taman-kyai-langgeng-1-0051` | ✅ | `Admin → Terminal` |
| **Device Token** | 40 karakter | ✅ | `backend/.env` → `SEED_DEVICE_TOKEN` |
| **Nomor Seri (SN)** | mis. `TN03201E40006` | ✅ | label device / `Admin → Device` |
| **Shared Key (hex 48)** | 48 karakter hex (24 byte) | ✅ | `php artisan gate:device-key export --sn=<SN>` |
| **Device ID** | id untuk antrean offline | ⬜ | boleh kosong (offline queue belum ada) |

Tombol **Simpan & Mulai** aktif hanya bila: Base URL berakhir `/`, Kode Terminal terisi,
dan Shared Key kosong **atau** tepat 48 karakter.

> ⚠️ Device Token **wajib** di produksi: `GATE_REQUIRE_DEVICE_TOKEN=true` ⇒ request
> tanpa `X-Device-Token` dijawab **401 "Device token required"** (terverifikasi).
> Shared key dipakai lokal untuk key ceremony; tidak pernah dikirim ke server.

### Cara dapat nilai 7 field (Loket) — sudah terverifikasi

```bash
cd /home/hype_amd/workspace/ticketing-wahana
bash device-apps/tools/loket-setup-values.sh
```
Skrip membaca `backend/.env` (device token), men-export shared key dari server, mengambil
`mid`/`tid`/`sn` dari DB, lalu **memverifikasi device token ke server** (hasil: HTTP 200).
Tambahkan `--no-secret` kalau hanya mau field non-rahasia.

> ⚠️ Output skrip berisi **secret** (device token + shared key). Jalankan langsung di
> terminal, tempel ke tablet, jangan di-screenshot/di-share/di-paste ke chat atau dokumen.
> Fingerprint shared key saat ini: `6C1B10` (hanya untuk pencocokan, bukan kredensial).

**Ringkas (nilai di dev lokal, terverifikasi 17 Des 2026):**

| Field | Nilai |
|:--|:--|
| Base URL | `http://192.168.1.24:8010/` |
| Merchant ID | `taman-kyai-langgeng` |
| Kode Terminal | `pos-taman-kyai-langgeng-1-0051` |
| Nomor Seri (SN) | `TN03201E40006` |
| Device ID | kosong (offline queue belum ada) |
| Device Token | dari `backend/.env` → `SEED_DEVICE_TOKEN` (40 karakter) |
| Shared Key | 48 hex dari `php artisan gate:device-key export --sn=TN03201E40006` |

> ⚠️ **Device token tidak bisa dibaca dari DB** (disimpan bcrypt) ⇒ sumbernya hanya
> `backend/.env` (khusus device seed) atau pairing Opsi A (khusus Gate). Kalau token di
> `.env` berubah, tablet harus diisi ulang.

### Urutan pasang Loket — PILOT LAN (18 Des 2026)
1. Pastikan server dev hidup:
   ```bash
   cd /home/hype_amd/workspace/ticketing-wahana/backend
   /home/hype_amd/.local/bin/php artisan serve --host=0.0.0.0 --port=8010
   ```
   (sudah dijalankan Hermes 18 Des — `proc_40c985646367`; probe `POST /dolan/v1/gate/sync`
   → **401** = API hidup.)
2. Tablet & PC satu LAN. Dari browser tablet buka `http://192.168.1.24:8010/admin` ⇒
   harus bisa (kalau tidak ⇒ bukan masalah APK, tapi jaringan).
3. Pasang APK **debug** untuk pilot:
   ```bash
   adb -s 192.168.1.22:5555 install -r \
     "D:\Nugraha Group\Project Ticketing\APK Baru\loket-debug.apk"
   ```
   (`loket-release.apk` juga boleh dipasang berdua; signature sama ⇒ upgrade in-place aman.)
4. Ambil 7 field (output berisi secret — jangan di-screenshot/di-share):
   ```bash
   cd /home/hype_amd/workspace/ticketing-wahana
   bash device-apps/tools/loket-setup-values.sh
   ```
   Helper sekarang **mendeteksi port API dengan probe** (bukan asal ambil port listen) —
   dan memverifikasi device token ke server (`HTTP 200 — device token diterima server`).
5. Tempel 7 field ke layar provisioning. **Base URL**: `http://192.168.1.24:8010/`
   (WAJIB diakhiri `/`).
6. Ketuk **Simpan & Mulai** → aplikasi masuk layar kasir.
7. **Cek "Kunci perangkat: OK"** di layar (status key ceremony + parity device↔server).
   Ini yang membuktikan device ter-provisioning dengan benar.
8. Cek status device di `Admin → Device` (kolom online/heartbeat).

### Urutan pasang Loket — PRODUKSI (nanti, setelah ada domain + HTTPS)
1. Siapkan domain klien + sertifikat TLS (Let's Encrypt / CA klien) + reverse proxy
   (nginx) yang meneruskan ke Laravel.
2. Base URL diisi `https://domain-klien/` (WAJIB berakhir `/`).
3. Pasang `loket-release.apk` (upgrade in-place dari versi lama — signature sama).
4. 나머ian sama (7 field, key ceremony, "Kunci perangkat: OK").

### Checklist sebelum pasang APK
- [ ] Tablet & PC berada di jaringan yang dapat saling menjangkau; gunakan IP server, bukan `localhost` pada tablet.
- [ ] URL server dapat dibuka dari browser tablet; untuk production, endpoint pairing wajib HTTPS.
- [ ] Terminal Gate sudah dipetakan ke satu wahana dan Kode Gate cocok.
- [ ] Terbitkan pairing code baru tepat sebelum setup; berlaku 15 menit dan sekali pakai.
- [ ] Untuk Loket, siapkan credential manual melalui jalur privat yang disetujui.

---

## 5. Yang BELUM siap (penting, supaya tidak salah expectation)

| Item | Status |
|:--|:--|
| **Deploy ke hosting klien** | ⛔ **belum** — ini masih dev lokal |
| **HTTPS untuk release** | ⛔ butuh domain klien + sertifikat TLS ⇒ release APK belum bisa dipakai pilot LAN (HTTP) |
| **Mapping 99 terminal existing** | ⛔ butuh input klien (nama terminal ↔ wahana) |
| **Durable offline queue** | ⛔ **belum ada** ⇒ gerbang wajib online saat potong saldo (K-A1 fail-closed) |
| **E2E di lokasi** | ⛔ butuh kabel LAN + reader DECARD tersambung ke tablet |
| **Uji tablet asli + tap kartu fisik** | ⛔ butuh Aji tap kartu di reader |
| Season pricing (`high_season`) | ⛔ di luar scope |

⭐ **Arsitektur kartu (K-C, 18 Des 2026) — sudah final, bukan "di luar scope":**
kartu adalah **token identitas pasif** — hanya UID yang dibaca, **tidak ada write
ke kartu sama sekali** (tanpa aktivasi value block, tanpa top-up/deduct fisik).
Saldo, top-up, deduct, histori, expiry, dan status kartu ditahan di **server**.
Konsekuensi untuk pilot: **tidak ada top-up ke kartu fisik** — top-up = kredit
di server. Kartu lama (K-B) perlu top-up ulang.

---

## 6. Ringkasan file APK

⭐ **Build 18 Des 2026 — arsitektur kartu token UID (UID-only)**:

| Item | Nilai |
|:--|:--|
| Build release | `gradle :gate:assembleRelease :loket:assembleRelease` → **BUILD SUCCESSFUL in 1m 33s** |
| Build debug | `gradle :gate:assembleDebug :loket:assembleDebug` → **BUILD SUCCESSFUL in 58s** |
| SHA-256 gate-release | `fe4497611db112297e7381d20a64e21d5aa0ee3283b62cbb54dfd2ed913d459d` (46.750.410 B) |
| SHA-256 loket-release | `8f7633c5754c89a55500fd2ac779a0f6eae4147159796c484a2b7fffc2350656` (23.092.271 B) |
| SHA-256 gate-debug | `cd33b68275fd436dc93ffac51c339ea273fc1a00acf4e680a4317557a5213962` (53.870.646 B) |
| SHA-256 loket-debug | `7f223f370ff40fcf0698dff4ce42f083b9dbd9f0f77f28a3566490186dc62bba` (29.803.926 B) |
| Verifikasi signature | `apksigner verify --print-certs` → **exit 0**, v2 scheme **true** |
| Signer release | `CN=tkl-ecopark-pilot` · cert SHA-256 `c4993647ff9a953516f5bc068f6c06a9c25a8a17e81944061fc0aa68208e32b8` (**sama** dengan APK 17 Des ⇒ upgrade in-place aman) |
| Copy ke folder tujuan | hash sumber == tujuan (4/4 identik) ✅ |
| Backup APK lama | `APK Backup\2026-12-18-arsitektur-tulis-kartu-lama\` (hash identik, file tidak kosong) ✅ |
| Cleartext di release | **tidak ada** `usesCleartextTraffic` / `networkSecurityConfig` ⇒ HTTPS-only ✅ |
| Binary | `keystore.properties` (mode 600, di-gitignore) + `~/.ticketing/keystore/tkl-ecopark-pilot-release.p12` (mode 600) |

Regresi (18 Des 2026): backend **792 passed / 2985 assertions** · device **574
methods/varian × 2 (Debug+Release)** · JS **66/66** · E2E alur kartu token UID
**10/10 skenario**. Bukti "nol write": grep `writeBlock`/`dc_write_hex`/`activate()`
di `gate/src/main` + `loket/src/main` ⇒ **kosong**.

Lihat detail ⇒ [[Design-Doc-Kartu-Token-UID-Server-Authoritative-2026-12-17]] §10.
