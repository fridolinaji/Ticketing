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

## 📍 Status Deploy — TERBLOKIR (23 Des 2026, ~15:55 WIB)

### ⛔ Blocker: SERVER KLIEN OFFLINE

| Bukti | Hasil |
|:--|:--|
| `tailscale status` | `100.126.73.43 win-0tt3geqp005.tail1ddce4.ts.net` ⇒ **offline, last seen 2h ago** |
| `tailscale status --json` | `Online: False`, `LastSeen: 2026-12-22T06:33:07.1Z` (= 22 Des **13:33 WIB**) |
| `tailscale ping` (2×) | timeout, timeout |
| TCP 22/443/80 ke `100.126.73.43` | semua timeout (bukan refused) |
| TCP 22/443 ke `192.168.2.8` (LAN) | timeout — WSL ada di `192.168.1.x`, LAN klien `192.168.2.0/24` tak di-rout |
| `ping 100.66.38.93` (peer lain) | **PING OK** ⇒ **Tailscale sehat**, masalahnya khusus node klien |

**Interpretasi:** node Tailscale di server klien tidak terhubung sama sekali
(`tx > 0, rx = 0` ⇒ paket kita masuk tapi tak pernah dibalas). Kemungkinan
mesin mati / mati listrik / jaringan LAN klien turun / Tailscale service
berhenti. ⛔ **Ini di luar kendali & di luar cakupan kode.**

### ✅ Yang SUDAH siap (tinggal 1 perintah begitu server hidup)

| Item | Status |
|:--|:--|
| Bundle deploy 13 file | ✅ `deploy/dist/deploy-stage-claim-pa/` — `php -l` **13/13 No syntax errors** |
| `SHA256SUMS` bundle | ✅ 13 entri |
| Plan deploy | ✅ dokumen ini (backup → staging → deploy → verify → audit → cleanup) |
| Paket APK 0.3.0 | ✅ `deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-23/` — `sha256sum -c` 8/8 OK |
| Backup paket lama | ✅ `Ticketing-Wahana-APK-2026-12-22-BACKUP-20261222-160000` |

### ⏭️ Langkah berikutnya (saat server hidup)

```bash
# 1) Cek hidup dulu
python3 ~/.hermes/profiles/ticketing/tools/ssh_exec.py "cd /d /Aplikasi/Ticketing/app && git log --oneline -1"

# 2) PREFLIGHT — bandingkan commit server vs repo, cek signature & kolom DB
# 3) BACKUP  — 13 file + pg_dump + rollback-manifest.txt
# 4) STAGING — upload bundle, php -l tiap file
# 5) DEPLOY  — salin file
# 6) VERIFY  — SHA match, route:list, health, uji claim (DB::transaction + ROLLBACK)
# 7) AUDIT   — residue test = 0, credential aktif tak berubah
# 8) CLEANUP — hapus staging
```

### ⚠️ Catatan risiko

- Server **mati 2 jam** ⇒ kemungkinan ada state setengah jadi (mis. reboot
  saat Tailscale start). **PREFLIGHT wajib** cek `git status` server & kolom
  DB sebelum deploy apa pun.
- `device_pairing_codes` & `audit_logs` **tak boleh** diubah sepihak.
- Semua uji mutasi wajib `DB::transaction` + `ROLLBACK` ⇒ **residue test = 0**.

### 🔁 Deploy otomatis (checkpoint)

Deploy **tidak** diotomatisasi lewat cron — server-nya offline dan deploy
membutuhkan keputusan (backup → verify → rollback). Aji menyalakan
server ⇒ jalankan manual.
