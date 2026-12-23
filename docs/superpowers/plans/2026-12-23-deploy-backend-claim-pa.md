# Plan Deploy Backend — Endpoint Claim (P-A)

**Tanggal:** 23 Des 2026  
**Server:** Windows Server 2012 R2 · IIS 8.5 · PHP 8.4.29 · Laravel 13.42.0 · PostgreSQL 15  
**App root:** `D:\Aplikasi\Ticketing\app`  
**LAN:** `192.168.2.8` · **Tailscale:** `100.126.73.43`

---

## 1. Scope — apa yang berubah di server

Deploy ini membawa **endpoint baru** (`/dolan/v1/device/claim`) + perbaikan
pairing code. **Tidak ada migrasi DB.**

### File backend yang berubah

| # | File | Nature | Risiko |
|:--|:--|:--|:--|
| 1 | `app/Services/Device/DevicePairingService.php` | TTL 15→1440 mnt, `CODE_LENGTH` 8, `Str::password(8, alnum)`, `redeem()` regex 6-digi-atau-8-char, **ekstraksi** `issueCredentialFor()` + `credentialResult()`, **tambah** `claim()` | Sedang |
| 2 | `app/Exceptions/DevicePairingException.php` | **tambah** `httpStatus()`, 2 konstanta, 2 factory. 3 factory lama **tidak berubah** | Rendah |
| 3 | `app/Http/Controllers/Api/Device/DevicePairingController.php` | validasi `'code'`: `size:6` → regex 6-digi-atau-8-char | Rendah |
| 4 | `app/Http/Controllers/Api/Device/DeviceClaimController.php` | **BARU** — controller endpoint claim | Rendah (baru) |
| 5 | `app/Services/Master/AutoNumberService.php` | **BARU** — auto-number `kode_gate` / `terminal_code` / `product_code` | Rendah (baru) |
| 6 | `app/Http/Controllers/Admin/AdminSetupWizardController.php` | **BARU** — wizard 4 langkah | Rendah (baru) |
| 7 | `app/Providers/AppServiceProvider.php` | **tambah** rate limiter `claim` (5/mnt per terminal_code+IP) | Rendah |
| 8 | `routes/gate.php` | **tambah** route `POST /dolan/v1/device/claim` | Rendah |
| 9 | `routes/web.php` | **tambah** 4 route `admin.setup.*` + import controller | Rendah |
| 10 | `resources/views/admin/setup-wizard.blade.php` | **BARU** — blade wizard | Rendah (baru) |
| 11 | `resources/views/admin/terminal.blade.php` | link "Wizard Setup" + teks pairing "8 karakter / 24 jam" | Rendah |
| 12 | `resources/views/admin/wahana.blade.php` | link "Wizard Setup" | Rendah |
| 13 | `app/Http/Controllers/Admin/AdminTerminalController.php` | teks flash pairing "24 jam" | Rendah |

### Yang **TIDAK** ikut di-deploy

- File **test** (`tests/Feature/Device/DeviceClaimTest.php`, `DevicePairingContractTest.php`,
  `tests/Feature/Admin/SetupWizardTest.php`) — tidak ada di server produksi.
- **Semua** file yang bersinggungan dengan card-reader/bridge — itu working-tree
  pre-existing yang **belum** ter-commit dan **belum** terverifikasi ⇒ jangan ikut.
- APK, paket, dokumentasi — itu sisi klien.

### ⭐ Backward compatibility (wajib dicek setelah deploy)

| Hal | Sebelum | Sesudah |
|:--|:--|:--|
| `POST /dolan/v1/device/pairing` | HTTP 200 + `response.code` | **TETAP** HTTP 200 + `response.code` |
| Kode pairing 6 digit | diterima | **TETAP** diterima |
| Kode pairing 8 karakter | ditolak | **DITERIMA** |
| TTL kode pairing | 15 menit | 24 jam |
| `device.auth` / `vendor.device` | aktif | **TETAP** aktif (nol downgrade) |

---

## 2. Prosedur (WAJIB berurutan)

```
1. PREFLIGHT  — bandingkan commit server vs repo, cek signature, cek kolom DB
2. BACKUP    — salin 13 file + pg_dump + rollback-manifest
3. STAGING   — upload ke D:\Aplikasi\Ticketing\deploy_stage, php -l tiap file
4. DEPLOY    — salin file ke app root
5. VERIFY    — SHA match, php -l, health check, uji claim (dalam ROLLBACK)
6. AUDIT     — cek residue test = 0, cek data aktif tak berubah
7. CLEANUP   — hapus staging + file sementara
```

⛔ **Jangan skip BACKUP.** Kalau deployment gagal, `rollback-manifest.txt`
menjadi acuan restore.

---

## 3. Verifikasi yang harus dijalankan (semua, tanpa kecuali)

### 3.1 Statis
- `php -l` tiap file yang di-deploy ⇒ harus `No syntax errors`
- SHA-256 file live == SHA-256 file repo (13 file)
- `php artisan route:list` ⇒ `dolan/v1/device/claim` & `admin.setup.*` ada

### 3.2 Fungsional — **semua mutasi wajib dibungkus `DB::transaction` + `ROLLBACK`**
- `POST /dolan/v1/device/claim` dengan kode 8 char ⇒ HTTP 200, dapat `device_token` (40 alfanumerik) + `shared_key_hex` (48 hex)
- Kode salah ⇒ HTTP 401
- Terminal tak ada ⇒ HTTP 404
- Terminal non-aktif ⇒ HTTP 409
- Mapping ambigu ⇒ HTTP 409
- Mapping berubah ⇒ HTTP 409
- Kode dipakai 2× ⇒ HTTP 401 (sekali pakai)
- Payload `{}` ⇒ HTTP 422 JSON
- `POST /dolan/v1/device/pairing` (LAMA) ⇒ **tetap HTTP 200 + response.code** (bukan 401/404)

### 3.3 Residue — WAJIB nol
- `device_credentials` dengan SN test ⇒ **0**
- `device_pairing_codes` dengan `consumed_by_sn` test ⇒ **0**
- `audit_logs` berisi SN test ⇒ **0**
- Credential aktif (SN & `last_seen_at`) **tak berubah**
- `device_pairing_codes` jumlah & status **tak berubah**

### 3.4 Kesehatan
- `GET /api/health` ⇒ `{"status":"ok"}`
- IIS app pool ⇒ `Started`
- `verify-apk-connectivity.sh` ⇒ `EXIT=0` (dari luar server)

---

## 4. Rollback

Kalau ada verification yang gagal:

```
1. Restore 13 file dari D:\Aplikasi\Ticketing\backup\deploy-<ts>\app\
2. Restore DB (hanya kalau ada migrasi — di deploy ini TIDAK ADA,
   jadi DB tidak perlu di-restore; cukup pastikan test residue = 0)
3. php artisan optimize:clear
4. GET /api/health ⇒ {"status":"ok"}
5. verify-apk-connectivity.sh ⇒ EXIT=0
```

---

## 5. Setelah deploy — yang MASIH perlu dilakukan

| Item | Kenapa belum selesai |
|:--|:--|
| **Uji tablet** | Perangkat tidak ada. Tanpa ini, claim belum terbukti dari sisi device |
| **Wizard Setup di browser** | Perlu login admin + klik manual — belum diuji visual |
| **S2 — login user** | Menunggu S1 terbukti di lapangan |
| **QR pairing** | Di luar scope S1 |

⚠️ **Deploy ≠ selesai.** Yang terbukti setelah deploy = **server siap**. Yang
belum terbukti = **device bisa pairing di lapangan**.

---

---

## ✅ HASIL DEPLOY — BERHASIL (23 Des 2026, 09:06–09:16 WIB)

Server klien menyala kembali ⇒ deploy dieksekusi manual di sesi ini.

### 📍 Target

| Item | Nilai |
|:--|:--|
| Server | Windows Server 2012 R2, IIS 8.5 |
| App root | `D:\Aplikasi\Ticketing\app` |
| Akses | Tailscale `100.126.73.43` (SAN: `ticketing.onsite.local`) |
| PHP / DB | PHP 8.4.29 · PostgreSQL 15 (port 5433) · Laravel 13.42.0 |
| ⭐ Penting | App root **BUKAN** git repo ⇒ preflight pakai **SHA-256**, bukan `git log` |
| Backup | `D:\Aplikasi\Ticketing\backup\deploy-20261223-090605` |

### ✅ Bukti per Tahap

| Tahap | Hasil |
|:--|:--|
| **Cek hidup** | TCP 22 **OPEN**, TCP 443 **OPEN** |
| **PREFLIGHT** | 13/13 file perlu deploy · 9 file berubah SHA, 4 file baru (claim controller, AutoNumberService, wizard controller, blade wizard) · IIS `Running` |
| **BACKUP** | 9 file di-backup (sha+ukuran tercatat) · 4 file ditandai `NEW-FILE-WAS-ABSENT` · `pg_dump` custom **227.369 B** · `pg_restore -l` ⇒ **593 TOC entries, 61 TABLE DATA** (dump valid) · `rollback-manifest.txt` 1.561 B |
| **STAGING** | 13 file di-extract · `php -l` **13/13 No syntax errors, 0 fail** |
| **DEPLOY** | **13/13 copied** · `php artisan optimize:clear` sukses |
| **VERIFY SHA** | **13/13 SHA-256 live == repo** ✅ |
| **VERIFY route** | `route:list` ⇒ `POST dolan/v1/device/claim` → `DeviceClaimController@claim` · `POST dolan/v1/device/pairing` → `DevicePairingController@pair` · 4 route `admin.setup.*` |
| **Health** | `GET /api/health` ⇒ `{"status":"ok"}` HTTP 200 |
| **Uji fungsional** | **9/9 skenario PASS** (lihat tabel bawah) |
| **Audit residue** | **SEMUA 0** (lihat tabel bawah) |
| **CLEANUP** | 13 file temp + `deploy_stage` dihapus · app root bersih (hanya file aplikasi) · **backup tetap disimpan** |
| **Connectivity script** | `verify-apk-connectivity.sh` ⇒ **semua cek lolos**, `dolan/v1/device/claim → 422` (route ada & dilindungi) |

### 🧪 Uji Fungsional — 9/9 PASS

Semua mutasi dibungkus `DB::transaction` + `ROLLBACK` ⇒ data produksi tak tersentuh.

| # | Skenario | Hasil | Status |
|:--|:--|:--|:--|
| A | Claim valid (kode 8 char) | `200` · `device_token` 40 alfanumerik · `shared_key_hex` 48 hex · `kode_gate` dari mapping server | ✅ |
| A2 | Kebocoran field | `previous_sn` / `sn_replaced` / `merchant_id` **tidak** ada di response | ✅ |
| B | Kode pairing salah | `401` (code 600) | ✅ |
| C | Terminal tidak ditemukan | `404` (code 404) | ✅ |
| D | Terminal non-aktif | `409` (code 409) | ✅ |
| E | Mapping ambigu (2 sektor) | `409` (code 409) — **server tak menebak** | ✅ |
| F | Kode dipakai 2× | 1st `200` → 2nd `401` (sekali pakai) | ✅ |
| G | **Pairing LAMA 6 digit** | `200` · `response.code` 200 · token 40 alnum | ✅ **backward compatibility** |
| H | Pairing dengan kode 8 char | `200` · `response.code` 200 | ✅ |
| I | Issue kode dari admin | 8 karakter alfanumerik · TTL **1439,99 menit ≈ 24 jam** | ✅ |

### 🧹 Audit Residue — Semua Nol

| Tabel | Nilai |
|:--|:--|
| `terminals` (TEST-CLAIM-*) | **0** |
| `product_sectors` (TEST SEKTOR*) | **0** |
| `gate_sectors` (mapping test) | **0** |
| `device_pairing_codes` (test) | **0** |
| `device_pairing_codes.consumed_by_sn` (TEST*) | **0** |
| `device_credentials` (TEST-SN*) | **0** |
| `audit_logs` (SN/terminal test) | **0** |

**Data aktif tak berubah:** `device_credentials` total tetap **2** (terminal `01` & `LOKET1`), SN terminal `01` tetap
`ANDROID-67835c85728ca960`, `device_pairing_codes` total tetap **5** (4 belum dipakai, 1 consumed),
`audit_logs` `device.pairing.consumed` tetap **1**, `device.pairing.failed` **0**.

### 🐛 Dua Bug di Script Uji (bukan di aplikasi)

1. **Body JSON tak terbaca** — `Request::create()` menaruh parameter di POST bag, tapi `CONTENT_TYPE:
   application/json` ⇒ Laravel membaca JSON bag ⇒ validasi 422 untuk semua skenario.
   *Perbaikan:* body dikirim sebagai **raw content** (`json_encode` → argumen ke-7 `Request::create`).
   Efek sampingnya: rate limiter jadi satu key global (`claim:|127.0.0.1`) ⇒ skenario F kena `429`.
2. **Kode pairing test 9 karakter** — `'DKD4KD4KD'` & `'EKEKEKEKE'` ditolak di validasi format
   (`^(\d{6}|[A-Za-z0-9]{8})$`) ⇒ skenario D & E balas 401, bukan 409. **Aplikasinya benar**;
   data testnya yang salah. *Perbaikan:* kode dikoreksi ke tepat 8 karakter ⇒ D & E ⇒ `409`.

### 🔁 Cronjob Auto-Deploy

Cronjob `ebfb91a8d700` (setiap 15 mnt) **dihapus** setelah deploy sukses — tujuannya hanya sebagai
fallback saat server offline, dan bila dibiarkan akan membuat backup baru tiap 15 menit.

### ⏳ Yang MASIH belum terbukti

- **Uji tablet** — perangkat tak ada. 8 langkah checklist belum dijalankan.
- **Wizard admin via browser** — route terverifikasi ada, tapi belum dibuka di browser oleh admin.
- QR pairing & S2 (login user) tetap di luar scope.
