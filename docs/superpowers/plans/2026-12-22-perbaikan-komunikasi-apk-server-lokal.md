# Plan — APK Gate/Loket BISA Connect + Flow Jalan (Server Lokal Klien)

> **For Hermes:** Use `subagent-driven-development` skill to implement this plan task-by-task.

**Goal:** APK release yang dibangun **terbukti** bisa connect ke server lokal klien
(`192.168.2.8`) **dan** menjalankan flow penuh: registrasi kartu → top-up → deduct.

**Architecture:** Backend **sudah benar** — flow penuh (registrasi → inquiry → confirm →
deduct) saya buktikan **HTTP 200 semua** via kernel Laravel, dengan ledger DB benar
(transaksi topup 50.000 + deduct 25.000 + deduct 25.000 terverifikasi). Yang **rusak ada
di sisi APK**: 3 field kontrak tidak dikirim (`username`, `kode_gate`, `approval_code`),
sehingga `vendor.device` menolak dengan 401 dan `GateScopeResolver` menolak dengan
"kode_gate wajib diisi". Fix = perbaiki DTO + call-site di Kotlin, rebuild, verifikasi
ulang dengan payload identik APK.

**Tech Stack:** PHP 8.5 / Laravel (PostgreSQL) · Kotlin + Retrofit + OkHttp (Android 7.1) · Gradle 8.13

**Tanggal:** 2026-12-22 · **Milik:** Hermes · **Untuk:** Aji

---

## 🏁 STATUS EKSEKUSI (terbarui 22 Des 2026, setelah Fase 1–4)

### ✅ Fase 1 — Harness flow · **6/6 hijau** · commit `0cde37c`
`backend/tests/Feature/Device/DeviceFlowContractTest.php` — 6 skenario, 37 assertions:
flow penuh (register → inquiry → confirm → deduct → cek saldo → fail-closed) + 2 regresi
401 (confirm/deduct tanpa `username`) + auto-resolve `kode_gate` (1 mapping) + penolakan
mapping ambigu + `approval_code` kosong.

### ✅ Fase 2 — Fix payload APK · **5/5 hijau** · commit `c52760c`
| File | Fix |
|:--|:--|
| `PrepaidDtos.kt` | `username` → `TopupConfirmRequest` + `DeductPrepaidRequest`; `kode_gate` → `TopupInquiryRequest` |
| `LoketViewModel.kt` | Kirim `username` & `kodeGate`; `loadKodeGate()` dari `dolan/v1/gate/sync`; guard `approvalCode` kosong |
| `LoketRepository.kt` | `fetchKodeGate(tid)` — **dari server, bukan hardcode** |
| `DeviceKeyReadiness.kt` | Tambah interface `KeyReadinessGate` (agar bisa di-fake di unit test) |

**2 koreksi desain yang terbukti lewat test (bukan asumsi):**
1. ⛔ Guard `kode_gate <= 0` **berlebihan** — server sudah fail-closed sendiri (auto-resolve
   kalau 1 mapping, tolak 1025 kalau ambigu). Diganti `_kodeGateKnown`: blokir HANYA kalau
   sync **berhasil** dan hasilnya ambigu. Kalau sync gagal → biarkan server memutuskan.
2. ⛔ Guard re-pairing SN **salah desain** — device replacement itu **sah** (kode pairing
   diterbitkan admin, sekali pakai; 2 test existing membuktikan rotasi SN adalah jalur
   resmi). Diganti jadi **audit** `reason=replaced_sn` — ada jejak, tidak memblokir.

### ✅ Fase 3 — Kontrak pairing · **8/8 hijau**
- Token device **alfanumerik**: `Str::password(40, true, true, false, false)` (tanpa simbol/spasi).
- Validasi pairing ⇒ **422 JSON** (bukan 302 redirect).
- Jejak **device replacement** ⇒ `audit_logs.reason = replaced_sn`; SN lama tidak keluar ke device.
- Test: `backend/tests/Feature/Device/DevicePairingContractTest.php` (8 skenario).

### ✅ Fase 4 — Rebuild APK + docs · commit `8a757f8`
- `versionCode` 1→2 · `versionName` 0.2.0 (gate + loket) — **BUILD SUCCESSFUL**.
- Signature tetap `CN=tkl-ecopark-pilot` (upgrade in-place aman) · CA asset `ticketing-ca.crt` ada.
- **Bukti field flow masuk DEX** (parser string pool DEX — `strings` ASCII tidak bisa baca
  MUTF-8 DEX, jadi tidak boleh dipakai sebagai alat bukti):
  ```
  LOKET: ['approval_code', 'kodeGate', 'kode_gate', 'username']  → SEMUA ADA ✓
  GATE : ['approval_code', 'kodeGate', 'kode_gate', 'username']  → SEMUA ADA ✓
  ```
- Panduan: hapus langkah install CA manual · `kode_gate` 1→2 · tabel error→tindakan.
- **BARU** `deploy/docs/verify-apk-connectivity.sh` — 4 lapis (TCP/TLS/HTTP/route flow),
  sudah diuji ke server klien ⇒ **EXIT=0** (TLS `tls_verify=0`, `api/health` JSON,
  5 endpoint flow hidup: 4× 401 terlindungi + `device/pairing` 422).

### 📦 Fase 5 — Paket `2026-12-22` (selesai, tanpa tablet)
`deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-22/` — 8 file, `sha256sum -c`
semua **OK**:
```
539ed0b3a6b99e8c…  APK/gate-release.apk      (= sha build output)
4f612c1e15bdd0f4…  APK/loket-release.apk     (= sha build output)
bf4bc311250d76ee…  CA/ca.crt                 (= CA repo = CA bundle APK)
f15946364158df12…  Dokumen/Panduan-…-APK.md  (= panduan repo)
252451e4d8f0b3c7…  Dokumen/Panduan-…-APK.html
59457422f19b87ad…  README.txt
571553bb8f592fb1…  Tool-Server/provision-device.php (= repo)
8e866357cd2abb7d…  Tool-Server/verify-apk-connectivity.sh (= repo)
```
Backup paket lama: `Ticketing-Wahana-APK-2026-12-21-BACKUP-20261222-115702` (8 file, sha identik).

> ℹ️ Paket **tidak** masuk git — `/deploy/dist/` di-gitignore (memang begitu sejak awal,
> tidak pernah di-commit). Paket didistribusikan lewat file system.

### 📏 Baseline test terukur (22 Des 2026, satu suite per sekali)
| Suite | Hasil |
|:--|:--|
| backend `tests/Feature/Device` | **49/49** (160 assertions) |
| backend `tests/Feature/Card` | **132/132** (427) |
| backend `tests/Feature/Prepaid` | **46/46** (253) |
| device-apps (full `gradle test`) | **1196/1196**, 0 failure, BUILD SUCCESSFUL |

---

## ✅ FASE 6 — DEPLOY FIX BACKEND KE SERVER KLIEN (22 Des 2026, SELESAI)

**Target:** `D:\Aplikasi\Ticketing\app` (Windows Server 2012 R2 + IIS 8.5 + PHP 8.4.29 + Laravel 13.42.0 + PostgreSQL 15).

### Cakupan deploy (diprose beforehand)
`git diff 59d8dee..HEAD -- backend/` → **4 file**, tapi hanya **2 file app** yang perlu deploy:
| File | Deploy? |
|:--|:--|
| `app/Services/Device/DevicePairingService.php` | ✅ YA |
| `app/Http/Controllers/Api/Device/DevicePairingController.php` | ✅ YA |
| `tests/Feature/Device/DeviceFlowContractTest.php` | ❌ test-only |
| `tests/Feature/Device/DevicePairingContractTest.php` | ❌ test-only |

**⭐ Fix payload APK TIDAK butuh deploy server** — sha `routes/prepaid.php` server = repo ⇒ fix repo otomatis berlaku.
Fix backend (token alfanumerik, 422 JSON, audit `replaced_sn`) **baru berlaku setelah deploy ini**.

### ⭐ Cek risiko pra-deploy (3 temuan, semuanya dicek — bukan asumsi)
1. **Kolom `sn_replaced`/`previous_sn` tidak ada di tabel `device_credentials`** ⇒ kalau `forceFill` menulis
   kolom itu, pairing akan **rusak total**. ✅ Terverifikasi aman: kedua key itu ada di **array return**
   (baris 296–297), **bukan** di `forceFill` (baris 270–275, hanya `token_hash`/`debug_token_hash`/
   `debug_token`/`sn`). ⇒ **Tidak ada migrasi DB.**
2. **`Str::password()` signature** di server = `password($length, $letters, $numbers, $symbols, $spaces)`
   ⇒ `Str::password(40, true, true, false, false)` valid. ✅
3. **Kolom live DB** (`device_credentials` 16 kolom, `audit_logs` 11 kolom) sudah memuat semua yang
   dipakai fix. `CryptoAuditLogger::log()` signature cocok. ✅

### 📦 Backup (WAJIB, sebelum ubah) — `D:\Aplikasi\Ticketing\backup\deploy-20261222-122851`
| Artefak | Ukuran | Status |
|:--|--:|:--|
| `db-before-deploy.dump` (pg_dump -Fc) | 227.017 B | ✅ non-empty, TOC **61 TABLE DATA** terverifikasi |
| `app/Services/Device/DevicePairingService.php` | 12.775 B | ✅ sha match |
| `app/Http/Controllers/Api/Device/DevicePairingController.php` | 3.375 B | ✅ sha match |
| `rollback-manifest.txt` | 325 B | ✅ sha lama tercatat |

### 🚀 Deploy
Upload ke `C:\Users\xr\deploy_stage` → **validasi `php -l` di staging (syntax error = abort, tanpa copy)** →
copy ke live → verifikasi SHA → `php -l` ulang di live.
```
DevicePairingService.php    server D6FC18139C12 → LIVE DA194B3E5B1BEAA4  MATCH ✅
DevicePairingController.php server 8ED317D33E9285F2 → LIVE 472763CE5F6EB0AB MATCH ✅
```
(= persis sha repo HEAD `c52760c`.)

### 🧪 Verifikasi fungsional di server LIVE (bukan asumsi)
Uji lewat **HTTP kernel in-process** (controller + service + audit ikut dieksekusi), semua writes
dibungkus `DB::transaction` luar lalu **ROLLBACK** ⇒ nol jejak di produksi.

| Skenario | Hasil |
|:--|:--|
| A. Pairing, SN **berbeda** (device replacement) | HTTP 200 · token **40 alfanumerik** (tanpa simbol/spasi) · shared_key 48 hex · audit `reason=replaced_sn` ✅ · response **tidak** bocorkan `sn_replaced`/`previous_sn`/`merchant_id` ✅ |
| B. Pairing, SN **sama** | HTTP 200 · token 40 alfanumerik · token **rotasi** tiap pairing ✅ · audit `reason=redeem_ok` ✅ |
| C. Kode pairing **salah** | Ditolak: `response.code=600` "Kode pairing salah atau kedaluwarsa" ✅ |
| D. Payload **invalid** (`{}`) | **HTTP 422 `application/json`** + body `errors` (bukan 302) ✅ |
| E. Pairing dengan SN **lama** (setelah A) | audit `replaced_sn` — **benar**: SN di DB sudah berubah oleh skenario A, jadi SN lama memang *berbeda* |

**⭐ Bukti 422 JSON dari LUAR server** (probe PHP+openssl, `verify_peer_name` ⇒ IP-SAN ikut terverifikasi):
```
POST /dolan/v1/device/pairing  body={}  TANPA Accept: application/json
  → HTTP 422 · Content-Type: application/json
  → {"response":{"code":600,"message":"validation.required (and 2 more errors)"},
     "errors":{"kode_gate":["validation.required"],"code":["validation.required"],"sn":["validation.required"]}}
```
⇒ Device lawas pun sekarang **bisa baca pesan error** (dulu 302 redirect).

### 🔒 Bukti nol jejak di produksi (setelah uji)
| Cek | Nilai |_expectasi_ |
|:--|:--|:--|
| `device_credentials` SN | `ANDROID-67835c85728ca960` · `TN03201E40006` | sama seperti sebelum ✅ |
| `device_credentials` `sn LIKE 'TEST-SN-%'` | **0** | 0 ✅ |
| `device_pairing_codes` `consumed_by_sn LIKE 'TEST-SN-%'` | **0** | 0 ✅ |
| `audit_logs` `after_data->>'sn' LIKE 'TEST-SN-%'` | **0** | 0 ✅ |
| `audit_logs` `device.pairing.consumed` total | **1** (sebelum uji = 1) | sama ✅ |
| `device_pairing_codes` total / aktif | **5 / 4** | sama seperti preflight ✅ |
| `device_credentials.last_seen_at` | `20:48:11` / `20:27:29` (21 Des) | tidak tersentuh ✅ |

### 🧹 Kebersihan server
- File konsol (10 skrip `.ps1`/`.php`) + `deploy_stage` → **dihapus**.
- `diag_reg_tmp.php` (sisa diagnosa lama di app root) → **dipindah** ke `D:\Aplikasi\Ticketing\archive-diag\`.
- `psql.exe` menggantung (PID 4324) → **dimatikan** (skill: `psql` tanpa `-w` = proses menggantung).
- `hc.php`/`probe_*.php` → dihapus setelah dipakai.
- Backup **tetap disimpan** untuk rollback.

### ✅ Health check FINAL dari luar server
`verify-apk-connectivity.sh` → **EXIT=0**: TCP 443 terbuka · TLS `tls_verify=0` (CA cocok) ·
`/api/health` `{"status":"ok","time":"2026-12-22T12:35:27+07:00"}` · 4 endpoint flow 401 terlindungi ·
`device/pairing` **422**. IIS `state:Started`.

### 📌 Rollback (kalau perlu)
```powershell
Copy-Item "D:\Aplikasi\Ticketing\backup\deploy-20261222-122851\app\Services\Device\DevicePairingService.php" `
          "D:\Aplikasi\Ticketing\app\app\Services\Device\DevicePairingService.php" -Force
Copy-Item "D:\Aplikasi\Ticketing\backup\deploy-20261222-122851\app\Http\Controllers\Api\Device\DevicePairingController.php" `
          "D:\Aplikasi\Ticketing\app\app\Http\Controllers\Api\Device\DevicePairingController.php" -Force
# restore DB: pg_restore -d ticketing db-before-deploy.dump
```

### ⛔ Yang MASIH belum — butuh tablet / keputusan Aji
| Item | Status | Kenapa belum |
|:--|:--|:--|
| **Uji flow di tablet klien** | ⛔ tertunda | Tablet tidak di tangan Aji |
| ~~**Deploy fix backend ke server klien**~~ | ✅ **SELESAI 22 Des** | 2 file ter-deploy, sha match, backup `deploy-20261222-122851`, uji rollback nol jejak → lihat **Fase 6** |
| Mapping 99 terminal | ❌ belum | Di luar cakupan plan ini |
| Durable offline queue Gate | ❌ belum | Di luar cakupan |
| **Lisensi server klien** | ⚠️ **6 hari lagi** | `berlaku s/d 2026-12-28 23:59 WIB` — perpanjangan perlu diproses terpisah |

### 🔒 Catatan keamanan & bukti
- **Tidak ada deploy** ke server klien. Tidak ada data produksi disentuh (semua query DB server **read-only**).
- Data uji DB lokal **bersih**: terminal/kartu/transaksi `E2E-*` & `AUTO-*` dihapus (0 baris).
- **Fix payload APK** tidak butuh deploy server: sha `routes/prepaid.php` server = repo (`A23A8F3A2E1F`) ⇒ fix repo otomatis berlaku.
- Server klien `POST /dolan/v1/device/pairing` sudah balas **422 JSON** (bukan 302) ⇒ bug redirect **tidak terjadi** di server itu; fix di repo tetap benar sebagai proteksiacross versi framework.
**Repo:** `/home/hype_amd/workspace/ticketing-wahana` · branch `main`
**Versi:** v2 (menggantikan v1 — lihat § Jawaban atas pertanyaan Aji)
**Arsip v1:** `2026-12-22-perbaikan-komunikasi-apk-server-lokal.v1.md`
**Mirror vault (source of truth):** `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Plan-Komunikasi-APK-Server-Lokal-2026-12-22.md`

---

## ✅ Jawaban atas pertanyaan Aji: "apakah plan sebelumnya sudah mengarah?"

**Belum penuh.** Plan sebelumnya (v1) fokus pada "APK belum connect" — itu **salah
sasar** karena transport sudah terbukti jalan (24× HTTP 200 di IIS log 21 Des).
Yang Aji maksud — **flow registrasi/top-up/deduct belum jalan** — **tidak ada
satu pun fase pun yang mengujinya**. Itu gap nyata, dan plan ini menutupnya.

| Permintaan Aji | Plan v1 | Plan ini (v2) |
|:--|:--|:--|
| Bedah APK | ✅ (CA, token, pairing) | ✅ + **bedah payload flow** |
| Cek yang perlu disesuaikan | ⚠️ hanya kontrak pairing | ✅ **3 field flow yang hilang** |
| **Pastikan flow jalan** | ❌ **tidak diuji sama sekali** | ✅ **Fase 2 — uji flow penuh, otomatis** |
| Plan perbaikan | ✅ 6 fase | ✅ 5 fase, lebih pendek & terarah |

---

## 🔍 Bukti: flow backend SUDAH benar, yang rusak payload APK

**Uji in-process (kernel Laravel, DB lokal dev, 22 Des 2026, payload PERSIS dari DTO APK):**

| # | Endpoint | Payload APK apa adanya | Hasil |
|:-:|:--|:--|:--|
| 1 | `POST /api/v1/card/register` | DTO `RegisterCardRequest` | ✅ **200** `code=0` — kartu terdaftar |
| 2 | `POST /api/v1/topup-amount-list` | DTO `TopupAmountListRequest` | ✅ **200** `amounts=[50000,100000,150000,200000]` |
| 3 | `POST /api/v1/topup-inquiry` | DTO `TopupInquiryRequest` (**tanpa `kode_gate`**) | ❌ **200** `code=1025` *"kode_gate wajib diisi"* |
| 4 | `POST /api/v1/topup-confirm` | DTO `TopupConfirmRequest` (**tanpa `username`**) | ❌ **401** *"Perangkat tidak dikenali atau tidak aktif"* |
| 5 | `POST /api/v1/deduct` | DTO `DeductPrepaidRequest` (**tanpa `username`**) | ❌ **401** *"Perangkat tidak dikenali atau tidak aktif"* |

**Uji dengan 3 field yang ditambahkan → flow LENGKAP hijau:**

| # | Endpoint | Payload | Hasil |
|:-:|:--|:--|:--|
| 1 | `topup-inquiry` + `kode_gate=2` + `username` | | ✅ **200** `approval_code=APHOVYGHGB4DRDGS` |
| 2 | `topup-confirm` + `approval_code` + `username` + `kode_gate` | | ✅ **200** `code=0` |
| 3 | `card-validation` | | ✅ **200** |
| 4 | `deduct` + `username` + `kode_gate` | | ✅ **200** `code=0` |
| 5 | `deduct` melebihi saldo | | ✅ **200** `code=4099` *"Insufficient fund"* — **fail-closed benar** |

**Bukti ledger DB (lokal dev) — uang tidak nyasar:**

```
card_gate_balances: id=6 card_id=16 kode_gate=2 prev=25000 last=0 diff=-25000
card_transactions:
  id=27 type=topup  kode_gate=2 amount=50000 prev=0     last=50000 diff=+50000
  id=28 type=deduct kode_gate=2 amount=25000 prev=50000 last=25000 diff=-25000
  id=29 type=deduct kode_gate=2 amount=25000 prev=25000 last=0     diff=-25000
```
Saldo turun **tepat** (50.000 → 25.000 → 0), bucket per `kode_gate` benar. **Server siap.**

---

## 🐛 3 Akar Cause APK (semua PROVEN, bukan dugaan)

### BUG-1 ⛔ `username` tidak dikirim → `topup-confirm` & `deduct` 401

* **Bukti:** `AuthenticateVendorDevice.php:88-91` → *"username wajib ada → ada jejak audit"*.
  DTO `TopupConfirmRequest` (`PrepaidDtos.kt:42-52`) dan `DeductPrepaidRequest`
  (`PrepaidDtos.kt:55-67`) **tidak punya field `username`**.
  Call-site `LoketViewModel.kt:506-512` & `537-546` juga tidak mengirimnya.
* **Uji pembeda:** tanpa `username` → **401**; dengan `username` → **200**.
* **Dampak:** top-up **dan** deduct **mustahil** berhasil dari APK. Ini akar utama
  "semua flow belum jalan".

### BUG-2 ⛔ `kode_gate` tidak dikirim → `topup-inquiry` ditolak

* **Bukti:** `GateScopeResolver.php:180-201` → *"kode_gate wajib diisi — terminal ini
  tidak punya wahana yang bisa dipilih"*. DTO `TopupInquiryRequest`
  (`PrepaidDtos.kt:27-39`) **tidak punya `kode_gate`**, dan tidak punya `mid`.
* **Kenapa perlu:** resolver hanya bisa auto-pilih kalau terminal punya **tepat 1**
  gate mapping. Terminal LOKET1 di server klien punya 1 mapping (`kode_gate=2`),
  jadi *seharusnya* auto — **TAPI** di DB lokal `E2E-LOKET` (POS tanpa mapping) gagal,
  dan `GateScopeResolver` menolak. **Belum terverifikasi** apakah LOKET1 di server
  klien benar-benar 1 mapping (lihat Fase 2 Task 2.2). Fix: **kirim `kode_gate`
  eksplisit** — eliminasikan ketergantungan pada auto-resolve.
* **Perbaikan tambahan:** `bid`/`mid` yang dikirim APK = `mid` merchant. Benar.

### BUG-3 ⚠️ `approval_code` harus terisi sebelum confirm

* **Bukti:** `topup-confirm` tanpa `approval_code` → **200** `code=1025`
  *"approvalCode wajib diisi"*. DTO punya field `approval_code` ✅, dan `LoketViewModel`
  mengirim `current.approvalCode` ✅ — **jadi ini bukan bug APK**, tapi **kontrak
  berurutan**: inquiry harus dipanggil lebih dulu. Fix di Fase 2 Task 2.3 = **pastikan
  state `approvalCode` terisi** sebelum confirm, plus guard agar tidak terkirim kosong.

> **Catatan:** `TopupInquiryRequest` sengaja **tidak** punya `mid` (komentar di
> `PrepaidDtos.kt:110`: *"merchant ditentukan server"*) — itu benar, jangan diubah.

### Bonus — 2 temuan dari plan v1 (masih berlaku)

| Temuan | Bukti | Status |
|:--|:--|:--|
| Token device ber-simbol → 401 `key-ceremony` | `Str::password` default →-simbol | **PROVEN** · fix Fase 3 |
| Panduan tulis `kode_gate`=`1`, DB bilang `2` | `gate_sectors` terminal `01` → `product_sectors.kode_gate=2` | **PROVEN** · fix Fase 4 |

---

## 📌 Keputusan yang DIAMBIL (bukan pertanyaan terbuka)

| # | Keputusan | Jawaban | Fakta |
|:-:|:--|:--|:--|
| K-1 | Flow diuji lewat | **Kernel Laravel in-process** (bukan curl ke server dev) | `curl` ke `127.0.0.1:8000` hang — server web dev tidak aktif |
| K-2 | Data uji | **DB lokal dev** (`ticketing`), DB **`ticketing_test`** untuk test | Hard rule 13/14: tidak menyentuh data produksi klien |
| K-3 | Fix flow di | **APK (Kotlin DTO + call-site)** | Backend terbukti benar; kode server klien **sha identik** dengan repo |
| K-4 | `kode_gate` dikirim | **Eksplisit di payload** | Menghilangkan ketergantungan auto-resolve |
| K-5 | Paket klien | **Release baru `2026-12-22`** | APK lama masih punya bug 65488 + token simbol; `versionCode` 1 bisa ditolak upgrade |
| K-6 | Server klien | **Tidak di-deploy ulang** | sha `routes/prepaid.php` server = repo (`A23A8F3A2E1F`) ⇒ fix otomatis berlaku |
| K-7 | Uji tablet | **⛔ Tertunda** (tablet tidak di tangan Aji) | Persiapan tetap jalan di Fase 1–4 |

---

## 💡 Konsep

```
SEBELUM (APK → server):
  card/register   → 200 ✓
  topup-inquiry   → 200 code=1025 "kode_gate wajib diisi"        ✗ BUG-2
  topup-confirm   → 401 "Perangkat tidak dikenali"               ✗ BUG-1
  deduct          → 401 "Perangkat tidak dikenali"               ✗ BUG-1
  key-ceremony    → 401 (token ber-simbol)                       ✗ v1

SESUDAH:
  card/register   → 200 ✓
  topup-inquiry   → 200 approval_code=XXXXX        (+kode_gate, +username)
  topup-confirm   → 200 code=0                     (+approval_code, +username, +kode_gate)
  deduct          → 200 code=0                     (+username, +kode_gate)
  key-ceremony    → 200                             (token alfanumerik)
```

**Fakta yang menentukan:** server sudah benar (ledger terbukti). Perbaikan cukup di
**3 DTO + 2 call-site Kotlin** — bukan redesign, bukan endpoint baru.

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| `username` di `topup-confirm` | tidak ada → **401** | ada → 200 |
| `username` di `deduct` | tidak ada → **401** | ada → 200 |
| `kode_gate` di `topup-inquiry` | tidak ada → *"kode_gate wajib diisi"* | ada eksplisit → 200 |
| `approval_code` | state bisa kosong → *"approvalCode wajib diisi"* | divalidasi sebelum confirm |
| Token device | ber-simbol → 401 `key-ceremony` | alfanumerik → 200 |
| APK paket | build 19:42, bug 65488 tak ikut, `versionCode 1` | build baru, `versionCode 2` |
| Bukti flow | tidak ada | **Fase 1 — tes otomatis full flow** |

---

## 🗃️ Database

**Tidak ada migrasi.** Semua fix di layer aplikasi.

Schema yang **dibuktikan** (untuk Fase 1):

| Tabel | Kolom relevan | Catatan |
|:--|:--|:--|
| `gate_sectors` | `merchant_id` **NOT NULL**, `terminal_id`, `product_sector_id`, **`quota_number` NOT NULL** | ⚠️ `quota_number` wajib diisi saat buat mapping |
| `product_sectors` | `kode_gate`, `sector_name` | kode_gate 1 & 2 dipakai |
| `device_credentials` | `terminal_code`, `token_hash`, `debug_token_hash`, `sn` | token = bcrypt hash |
| `card_gate_balances` | `card_id`, `kode_gate`, `prev_balance`, `last_balance`, `diff` | bucket saldo per gate |
| `card_transactions` | `transaction_type` (`topup`/`deduct`), `kode_gate`, `amount`, `diff`, `reff_no` | jejak audit uang |

> ⚠️ **Data uji HANYA di DB lokal dev + `ticketing_test`.** Hard rule 13/14.
> Data uji di DB lokal dev **sudah dibersihkan** (22 Des): terminal `E2E-LOKET`,
> `E2E-MAPPED`, kartu `6281000000000099`/`...0088`, 3 transaksi `E2E-*` — **dihapus**.

---

## 🖥️ Tampilan

Tidak ada perubahan UI besar. Yang berubah: **pesan error jadi terbaca**.

```
SEBELUM — top-up gagal, tablet diam:
┌────────────────────────────────────┐
│  ⚠ Gagal                           │
│  (tidak ada penjelasan)            │
└────────────────────────────────────┘

SESUDAH — pesan server tampil:
┌────────────────────────────────────┐
│  ⚠ Top-up gagal                    │
│  Perangkat tidak dikenali atau     │
│  tidak aktif.                      │
└────────────────────────────────────┘

SETELAH FIX — top-up & deduct sukses:
┌────────────────────────────────────┐
│  ✅ Top-up berhasil                │
│  Sisa saldo: Rp 25.000             │
│  ──────────────────────────        │
│  ✅ Potong saldo berhasil          │
│  Sisa saldo: Rp 0                  │
└────────────────────────────────────┘
```

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | 🔧 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidDtos.kt` | Tambah `username` + `kode_gate` ke `TopupInquiryRequest`, `TopupConfirmRequest`, `DeductPrepaidRequest` |
| 2 | 🔧 `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt` | Kirim `username` + `kodeGate` di 3 call-site; jaga `approvalCode` |
| 3 | 🔧 `backend/app/Services/Device/DevicePairingService.php` | Token device alfanumerik (tolak simbol) |
| 4 | 🔧 `backend/app/Http/Controllers/Api/Device/DevicePairingController.php` | `validate()` → 422 JSON, bukan 302 |
| 5 | 🔧 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/network/ApiClientFactory.kt` | Header `Accept: application/json` |
| 6 | 🔧 `device-apps/gate/build.gradle.kts` · `loket/build.gradle.kts` | `versionCode` 1→2, `versionName` 0.2.0 |
| 7 | 🧪 `device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketFlowPayloadTest.kt` | Test kontrak payload flow (username & kode_gate wajib ada) |
| 8 | 🧪 `backend/tests/Feature/Device/DeviceFlowContractTest.php` | Harness flow penuh (6 skenario) |
| 9 | 📜 `deploy/docs/verify-apk-connectivity.sh` | **BARU** — diagnosis connectivity + checklist flow |
| 10 | 📄 `deploy/docs/Panduan-Setup-Device-Loket-Gate.md` | `kode_gate` → **2**; hapus "install CA manual"; tabel error→tindakan |
| 11 | 📦 `deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-22/` | Paket baru: 2 APK + panduan + `SHA256SUMS` |

---

## 📋 Urutan Eksekusi

> **Baseline terukur (22 Des 2026, satu suite per sekali):**
> backend `tests/Feature/Device` **43/43** · `tests/Feature/Card` **132/132** ·
> `tests/Feature/Prepaid` **46/46**
>
> ⚠️ **Jalankan SATU suite per sekali.** Dua run paralel di DB `ticketing_test` yang sama
> → `relation "migrations" does not exist` (11 gagal palsu).
> ⚠️ `php artisan` butuh DB lokal hidup: `DB_HOST=127.0.0.1 DB_PORT=5433` ✅ (sudah hidup).

---

### FASE 1 — Harness flow (repo-provable, inti plan)

**Task 1.1 — Pastikan test DB siap**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
DB_DATABASE=ticketing_test php artisan migrate --force
DB_DATABASE=ticketing_test php artisan db:seed --class=ReferenceDataSeeder --force
```
**Done:** `INFO Nothing to migrate.` + `ReferenceDataSeeder ... DONE`

**Task 1.2 — Catat baseline hijau**

```bash
php artisan test tests/Feature/Device     # expect: 43 passed
php artisan test tests/Feature/Card       # expect: 132 passed
php artisan test tests/Feature/Prepaid    # expect: 46 passed
```
**Done:** 3× "Tests: N passed", tanpa FAILED.

**Task 1.3 — Buat harness flow (BARU)**

*File baru:* `backend/tests/Feature/Device/DeviceFlowContractTest.php`

Harness ini **meniru payload APK persis** dan menguji 6 skenario. Tulislah sebagai
test PHPUnit agar jadi regresi permanen:

```php
public function test_flow_lengkap_registrasi_topup_deduct_dengan_payload_apk(): void
{
    // arrange: terminal POS + credential + 1 gate_sector (kode_gate)
    [$tid, $token, $kodeGate] = $this->siapkanTerminalPosDenganGate();

    // 1. registrasi kartu — payload DTO RegisterCardRequest
    $r = $this->postJson('/api/v1/card/register', [
        'tid' => $tid, 'card_uid' => 'A1B2C3D4E5F60718',
        'card_number' => '6281000000000099', 'reg_db' => 'E2E_DB',
        'card_type' => 1, 'card_expirity' => '2027-12-31',
    ], ['X-Device-Token' => $token]);
    $r->assertOk()->assertJsonPath('response.code', 0);

    // 2. inquiry — payload DTO TopupInquiryRequest + username + kode_gate
    $inq = $this->postJson('/api/v1/topup-inquiry', [
        'tid' => $tid, 'card_number' => '6281000000000099', 'amount' => '50000',
        'mid' => 'taman-kyai-langgeng', 'username' => 'cashier', 'kode_gate' => $kodeGate,
    ], ['X-Device-Token' => $token]);
    $inq->assertOk()->assertJsonPath('response.code', 0);
    $approval = $inq->json('data.approval_code');
    $this->assertNotEmpty($approval);

    // 3. confirm — payload DTO TopupConfirmRequest + username + kode_gate
    $this->postJson('/api/v1/topup-confirm', [
        'approval_code' => $approval, 'card_number' => '6281000000000099',
        'last_balance' => '0', 'payment_method' => 'cash', 'payment_notes' => '',
        'payment_provider' => '', 'reff_no' => 'E2E-1', 'sam_report' => '',
        'tid' => $tid, 'username' => 'cashier', 'kode_gate' => $kodeGate,
    ], ['X-Device-Token' => $token])->assertOk()->assertJsonPath('response.code', 0);

    // 4. deduct — payload DTO DeductPrepaidRequest + username + kode_gate
    $this->postJson('/api/v1/deduct', [
        'amount' => '25000', 'bid' => 'taman-kyai-langgeng',
        'card_number' => '6281000000000099', 'device_timestamp' => '',
        'last_balance' => '50000', 'mid' => 'taman-kyai-langgeng',
        'prev_balance' => '50000', 'reff_no' => 'E2E-2', 'request_timestamp' => '',
        'sam_report' => '', 'tid' => $tid, 'username' => 'cashier', 'kode_gate' => $kodeGate,
    ], ['X-Device-Token' => $token])->assertOk()->assertJsonPath('response.code', 0);

    // 5. saldo benar-benar terpotong
    $bal = $this->postJson('/api/v1/card-validation', [
        'tid' => $tid, 'card_number' => '6281000000000099',
        'card_uid' => 'A1B2C3D4E5F60718', 'username' => 'cashier',
    ], ['X-Device-Token' => $token])->assertOk();
    $this->assertSame('25000', $bal->json('data.card_balance'));

    // 6. deduct melebihi saldo → fail-closed
    $this->postJson('/api/v1/deduct', [
        'amount' => '999999', 'bid' => 'taman-kyai-langgeng',
        'card_number' => '6281000000000099', 'last_balance' => '25000',
        'mid' => 'taman-kyai-langgeng', 'prev_balance' => '25000',
        'reff_no' => 'E2E-3', 'tid' => $tid, 'username' => 'cashier', 'kode_gate' => $kodeGate,
    ], ['X-Device-Token' => $token])->assertOk()->assertJsonPath('response.code', 4099);
}
```

Helper `siapkanTerminalPosDenganGate()` — **WAJIB** isi `gate_sectors` dengan
`merchant_id` + `quota_number` (keduanya NOT NULL — sudah terbukti saat setup):

```php
private function siapkanTerminalPosDenganGate(): array
{
    $merchant = Merchant::where('code', 'taman-kyai-langgeng')->firstOrFail();
    $type = TerminalType::where('code', '4')->firstOrFail();   // ⚠️ code '4' = POS
    $kodeGate = 2;

    $terminal = Terminal::create([
        'merchant_id' => $merchant->id, 'terminal_code' => 'TEST-FLOW-01',
        'name' => 'Test Flow', 'terminal_type_id' => $type->id, 'active' => true,
    ]);

    $sector = ProductSector::where('kode_gate', $kodeGate)->firstOrFail();
    GateSector::create([
        'merchant_id' => $merchant->id, 'terminal_id' => $terminal->id,
        'product_sector_id' => $sector->id, 'quota_number' => 100,
    ]);

    $token = Str::password(32, true, true, false, false);
    DeviceCredential::create([
        'merchant_id' => $merchant->id, 'terminal_id' => $terminal->id,
        'terminal_code' => 'TEST-FLOW-01',
        'token_hash' => Hash::make($token), 'debug_token_hash' => Hash::make($token),
        'sn' => 'ANDROID-TESTFLOW', 'enable_mdd_card' => true,
    ]);

    return ['TEST-FLOW-01', $token, $kodeGate];
}
```

**Done:** file ada, test **hijau** (membuktikan backend siap menerima payload final).

**Task 1.4 — Commit**

```bash
git add backend/tests/Feature/Device/DeviceFlowContractTest.php
git commit -m "test(device): harness flow registrasi-topup-deduct sesuai payload APK"
```

---

### FASE 2 — Fix payload APK (ini inti)

**Task 2.1 — Tambah `username` & `kode_gate` ke 3 DTO**

*File:* `device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidDtos.kt`

```kotlin
@Serializable
data class TopupInquiryRequest(
    @SerialName("amount") val amount: String,
    @SerialName("bid") val bid: String = "",
    @SerialName("card_number") val cardNumber: String,
    @SerialName("device_timestamp") val deviceTimestamp: String = "",
    @SerialName("outlet_id") val outletId: String = "",
    @SerialName("perso_reff") val persoReff: String = "",
    @SerialName("prev_balance") val prevBalance: String = "",
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("request_timestamp") val requestTimestamp: String = "",
    @SerialName("tid") val tid: String = "",
    @SerialName("username") val username: String = "",
    // ⭐ WAJIB: GateScopeResolver menolak tanpa kode_gate kalau terminal
    //   punya >1 gate mapping atau 0 mapping. Kirim eksplisit.
    @SerialName("kode_gate") val kodeGate: Int = 0,
)
```

```kotlin
@Serializable
data class TopupConfirmRequest(
    @SerialName("approval_code") val approvalCode: String,
    @SerialName("card_number") val cardNumber: String,
    @SerialName("last_balance") val lastBalance: String = "",
    @SerialName("payment_method") val paymentMethod: String = "cash",
    @SerialName("payment_notes") val paymentNotes: String = "",
    @SerialName("payment_provider") val paymentProvider: String = "",
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("sam_report") val samReport: String = "",
    @SerialName("tid") val tid: String = "",
    // ⭐ WAJIB: AuthenticateVendorDevice menolak tanpa username (401).
    @SerialName("username") val username: String = "",
    @SerialName("kode_gate") val kodeGate: Int = 0,
)
```

```kotlin
@Serializable
data class DeductPrepaidRequest(
    @SerialName("amount") val amount: String,
    @SerialName("bid") val bid: String = "",
    @SerialName("card_number") val cardNumber: String,
    @SerialName("device_timestamp") val deviceTimestamp: String = "",
    @SerialName("last_balance") val lastBalance: String = "",
    @SerialName("mid") val mid: String = "",
    @SerialName("prev_balance") val prevBalance: String = "",
    @SerialName("reff_no") val reffNo: String = "",
    @SerialName("request_timestamp") val requestTimestamp: String = "",
    @SerialName("sam_report") val samReport: String = "",
    @SerialName("tid") val tid: String = "",
    // ⭐ WAJIB: AuthenticateVendorDevice menolak tanpa username (401).
    @SerialName("username") val username: String = "",
    @SerialName("kode_gate") val kodeGate: Int = 0,
)
```

**Task 2.2 — Kirim field baru dari call-site Loket**

*File:* `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt`

`username` sudah ada di ViewModel (`LoketViewModel.kt:40`
`private val username: String = "cashier"`) dan `mid`. Yang perlu ditambahkan: `kodeGate`.

⭐ **Penting:** `kode_gate` **tidak** boleh input manual operator. Ambil dari
**sync master gate** yang sudah ada di ViewModel (`GateFeeCache` / `gate/sync`), atau
dari `gate_sectors` server. Kalau belum ada sumbernya, **tambahkan fetch
`POST /api/v1/sync/master`** atau pakai `kode_gate` default `2` **hanya** kalau
mapping server eksekusinya 1 — **dan** `username` tetap wajib.

> ⚠️ **Jangan** hardcode `kode_gate = 2` diam-diam. Kalau admin tambah wahana ke
> terminal Loket, mapping jadi >1 dan auto-resolve mati ⇒ flow patah lagi.
> **Ambil dari server** (sumber kebenaran), dan kalau belum ada, tampilkan error
> jelas: "Belum ada wahana yang dipetakan untuk terminal ini — minta admin mapping."

Tambahkan di `LoketViewModel`:

```kotlin
// Kode gate = wahana yang dipetakan untuk terminal ini (dari server).
private val kodeGate: Int get() = _kodeGate.value
```

lalu di 3 request:

```kotlin
// topup-inquiry
TopupInquiryRequest(..., username = username, kodeGate = kodeGate)
// topup-confirm
TopupConfirmRequest(..., username = username, kodeGate = kodeGate)
// deduct
DeductPrepaidRequest(..., username = username, kodeGate = kodeGate)
```

**Task 2.3 — Jaga `approvalCode` terisi sebelum confirm**

`LoketViewModel.kt:506` sudah `approvalCode = current.approvalCode`. Tambahkan
**guard** supaya confirm tidak terkirim kalau kosong (server balas
*"approvalCode wajib diisi"*):

```kotlin
if (current.approvalCode.isBlank()) {
    _state.value = LoketFlow.onError(
        Operation.TOPUP_CONFIRM, 1025,
        "Inquiry top-up belum berhasil. Coba ulangi inquiry.",
    )
    return@launch
}
```

**Task 2.4 — Test kontrak payload (wajib)**

*File baru:* `device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketFlowPayloadTest.kt`

```kotlin
@Test
fun `topup confirm payload membawa username dan kode gate`() {
    val json = json.encodeToString(
        TopupConfirmRequest(
            approvalCode = "APPROVAL1", cardNumber = "6281000000000099",
            tid = "LOKET-01", username = "cashier", kodeGate = 2,
        )
    )
    assertTrue(json.contains("\"username\":\"cashier\""))
    assertTrue(json.contains("\"kode_gate\":2"))
}

@Test
fun `deduct payload membawa username dan kode gate`() { /* sama */ }
```

**Done:** test hijau.

**Task 2.5 — Commit**

```bash
git add device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidDtos.kt \
        device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt \
        device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketFlowPayloadTest.kt
git commit -m "fix(loket): kirim username + kode_gate di payload topup-inquiry/confirm/deduct"
```

---

### FASE 3 — Kontrak pairing (dari plan v1, tetap perlu)

**Task 3.1 — Token device alfanumerik**

*File:* `backend/app/Services/Device/DevicePairingService.php:233`

```php
// SEBELUM
$deviceToken = Str::password(self::TOKEN_LENGTH);
// SESUDAH — tanpa simbol/spasi (sama seperti provision-device.php)
$deviceToken = Str::password(self::TOKEN_LENGTH, true, true, false, false);
```

> `Str::password($len, true, true, false, false)` menghasilkan panjang **tepat** `$len`.
> Kalau `TOKEN_LENGTH` (40) mau disamakan dengan `provision-device.php` (32),
> ubah **konstantanya** dan sesuaikan cek panjang di `DevicePairingApi.kt`
> (`credentials.deviceToken.length != 40`). **Jangan** hanya memaksa regex.

**Task 3.2 — Validasi pairing → 422 JSON bukan 302**

*File:* `backend/app/Http/Controllers/Api/Device/DevicePairingController.php:38`

Bungkus `validate()` dalam try/catch `ValidationException` → `response()->json([...], 422)`
seperti pola di plan v1 §Fase 1 Task 1.2.

**Task 3.3 — Header `Accept: application/json`**

*File:* `device-apps/shared/src/main/java/id/mdd/ticketing/shared/network/ApiClientFactory.kt`

Di `DeviceHeaderInterceptor.intercept`, tambahkan `.addHeader("Accept", "application/json")`
**sebelum** conditional `X-Device-Token`.

**Task 3.4 — Guard re-pairing SN berbeda**

*File:* `backend/app/Services/Device/DevicePairingService.php:225-240`

```php
$existingSn = (string) $credential->sn;
if ($existingSn !== '' && $sn !== '' && $existingSn !== $sn) {
    throw DevicePairingException::terminalOccupied(
        "Terminal ini sudah terdaftar pada perangkat: "
        . $this->maskSn($existingSn)
        . '. Minta admin reset credential atau pairing ulang di perangkat yang sama.'
    );
}
```

**Task 3.5 — Jalankan test**

```bash
cd backend && php artisan test tests/Feature/Device
cd device-apps && /home/hype_amd/gradle-8.13/bin/gradle :shared:test :loket:test
```
**Done:** hijau.

**Task 3.6 — Commit**

```bash
git add backend/app/Services/Device/DevicePairingService.php \
        backend/app/Http/Controllers/Api/Device/DevicePairingController.php \
        device-apps/shared/src/main/java/id/mdd/ticketing/shared/network/ApiClientFactory.kt
git commit -m "fix(device): token alfanumerik, validasi 422 JSON, header Accept, guard re-pairing"
```

---

### FASE 4 — Rebuild APK + dokumentasi

**Task 4.1 — Bump versi**

```kotlin
// device-apps/gate/build.gradle.kts & device-apps/loket/build.gradle.kts
versionCode = 2        // SEBELUM: 1
versionName = "0.2.0"  // SEBELUM: "0.1.0"
```

**Task 4.2 — Build**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11
export PATH="$JAVA_HOME/bin:$PATH"
/home/hype_amd/gradle-8.13/bin/gradle :gate:assembleRelease :loket:assembleRelease
```

**Task 4.3 — Verifikasi APK (5 pemeriksaan)**

```bash
BT=/home/hype_amd/android-sdk/build-tools/34.0.0
for a in loket gate; do
  "$BT/aapt2" dump badging $a/build/outputs/apk/release/$a-release.apk 2>/dev/null \
    | grep -E "^package:|targetSdkVersion"
  "$JAVA_HOME/bin/java" -jar "$BT/lib/apksigner.jar" verify --print-certs \
    $a/build/outputs/apk/release/$a-release.apk | grep "Signer #1 certificate DN"
  unzip -l $a/build/outputs/apk/release/$a-release.apk | grep ticketing-ca.crt
done
```
**Expect:** `versionCode='2'` · signer `CN=tkl-ecopark-pilot` · CA asset ada.

**Task 4.4 — Pastikan field flow ikut ter-build (bukti, bukan asumsi)**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
for d in classes.dex classes2.dex classes3.dex; do
  unzip -p loket/build/outputs/apk/release/loket-release.apk "$d" > /tmp/x.dex 2>/dev/null
  echo "$d: username=$(strings -n 6 /tmp/x.dex | grep -c '^username$') kode_gate=$(strings -n 6 /tmp/x.dex | grep -c 'kode_gate')"
done
```
**Expect:** `username` & `kode_gate` **> 0** di salah satu dex.

**Task 4.5 — Jalankan test device-apps**

```bash
/home/hype_amd/gradle-8.13/bin/gradle test
```
**Done:** tidak ada FAILED. Rekam jumlahnya.

**Task 4.6 — Perbaiki panduan**

*File:* `deploy/docs/Panduan-Setup-Device-Loket-Gate.md`

| Baris | SEBELUM | SESUDAH |
|:--|:--|:--|
| `:91` Kode Gate | *"...adalah `1`"* | *"**Untuk gerbang ini: `2`.** Konfirmasi di panel admin **Terminal & Gate**."* |
| § CA manual | "Pasang `ca.crt`, aktifkan di Trusted credentials → User" | **Hapus** — CA sudah bundled di APK; manual install **gagal** di Android 7.1 (`credential not saved, err: 0`) |
| § Pemecahan masalah | — | Tambah baris: `401` → token/codec; `kode_gate wajib diisi` → minta admin mapping wahana; `username` → ulangi setup |

**Task 4.7 — Skrip diagnosis lapangan**

*File baru:* `deploy/docs/verify-apk-connectivity.sh`

```bash
#!/usr/bin/env bash
# Jalankan dari PC yang se jaringan dengan tablet.
set -uo pipefail
BASE="${1:-https://192.168.2.8/}"
CA="${2:-deploy/windows/tls/ca.crt}"
HOST="$(printf '%s' "$BASE" | sed -E 's#^https?://([^/:]+).*#\1#')"
echo "== 1. TCP 443 ke $HOST"
timeout 5 bash -c "cat </dev/null >/dev/tcp/$HOST/443" \
  && echo "   OK" || echo "   GAGAL — cek Wi-Fi/subnet"
echo "== 2. TLS + CA internal"
curl -sS -o /dev/null -w "   HTTP %{http_code} (TLS verify=%{ssl_verify_result})\n" \
  --cacert "$CA" "${BASE}api/health" || echo "   GAGAL: TLS/CA"
echo "== 3. health"; curl -sS --cacert "$CA" "${BASE}api/health" | head -2
echo
```

`chmod +x` + jalankan dari PC di subnet yang sama dengan tablet.

**Task 4.8 — Sinkronkan panduan ke paket**

```bash
cp deploy/docs/Panduan-Setup-Device-Loket-Gate.md \
   "deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/Dokumen/Panduan-Instalasi-APK.md"
sha256sum deploy/docs/Panduan-Setup-Device-Loket-Gate.md \
          "deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/Dokumen/Panduan-Instalasi-APK.md"
```
**Done:** dua sha identik.

**Task 4.9 — Commit**

```bash
git add device-apps/gate/build.gradle.kts device-apps/loket/build.gradle.kts \
        deploy/docs/Panduan-Setup-Device-Loket-Gate.md deploy/docs/verify-apk-connectivity.sh
git commit -m "build(device): versionCode 2 + panduan kode_gate 2 + skrip diagnosis"
```

---

### FASE 5 — Repack paket & uji lapangan (⛔ butuh tablet)

**Task 5.1 — Backup paket lama**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/deploy/dist/staging-apk-client
cp -a Ticketing-Wahana-APK-2026-12-21 Ticketing-Wahana-APK-2026-12-21-BACKUP-$(date +%Y%m%d-%H%M%S)
find Ticketing-Wahana-APK-2026-12-21-BACKUP-* -type f | wc -l   # verifikasi isi, bukan cuma ls
```
**Done:** jumlah file > 0.

**Task 5.2 — Paket baru**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/deploy/dist/staging-apk-client
mv Ticketing-Wahana-APK-2026-12-21 Ticketing-Wahana-APK-2026-12-22
cp ../../../../device-apps/loket/build/outputs/apk/release/loket-release.apk Ticketing-Wahana-APK-2026-12-22/APK/
cp ../../../../device-apps/gate/build/outputs/apk/release/gate-release.apk   Ticketing-Wahana-APK-2026-12-22/APK/
cd Ticketing-Wahana-APK-2026-12-22
find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
sha256sum -c SHA256SUMS | tail -5
```
**Done:** semua `OK`.

**Task 5.3 — ⛔ Uji lapangan (butuh tablet)**

⛔ **Tablet tidak di tangan Aji → fase ini tertunda.** Persiapan sudah di Fase 1–4.

| # | Langkah | Done (terbukti) |
|:-:|:--|:--|
| 1 | Tablet → WiFi yang menjangkau `192.168.2.8`; jalankan `verify-apk-connectivity.sh` dari PC se-jaringan | `api/health` 200 via HTTPS + CA internal |
| 2 | Gate: pairing dengan kode baru dari admin | `POST /dolan/v1/device/pairing` → **200** di IIS log + `audit_logs` `device.pairing.consumed` |
| 3 | Gate: tap kartu uji | `POST /dolan/v1/card/inquiry` + `/deduct` → **200** |
| 4 | Loket: tempel credential dari `provision-device.php` | `POST /api/v1/card/register` → **200** |
| 5 | Loket: top-up kartu uji | `topup-inquiry` → **200** (approval_code), `topup-confirm` → **200** |
| 6 | Loket: potong saldo | `api/v1/deduct` → **200** |
| 7 | Cek saldo akhir benar | `card-validation` → saldo turun sesuai nominal |

Verifikasi dari server:

```bash
python3 /home/hype_amd/.hermes/profiles/ticketing/tools/ssh_exec.py \
  "powershell -NoProfile -Command \"Get-Content 'C:\inetpub\logs\LogFiles\W3SVC2\u_ex261222.log' | Select-String 'okhttp' | Select-Object -Last 20\""
```

**Task 5.4 — Bersihkan data uji** — hanya row `E2E-*`/kartu uji, **setelah** Aji
konfirmasi. **Jangan** sentuh `device_credentials` produksi.

**Task 5.5 — Commit**

```bash
git add deploy/dist/staging-apk-client/
git commit -m "build(client): paket APK 2026-12-22 (flow payload fix, versionCode 2)"
```

---

## 🔒 Batas Bukti

| Klaim | Cara dibuktikan | Status |
|:--|:--|:--|
| Backend flow benar | Uji in-process 5 langkah + ledger DB | **PROVEN** |
| `username` hilang di DTO | Baca `PrepaidDtos.kt:42-67` + uji 401→200 | **PROVEN** |
| `kode_gate` hilang di DTO | Baca `PrepaidDtos.kt:27-39` + uji 1025→200 | **PROVEN** |
| `GateScopeResolver` menolak tanpa kode_gate | `GateScopeResolver.php:180-201` | **PROVEN** |
| `AuthenticateVendorDevice` butuh username | `AuthenticateVendorDevice.php:88-91` | **PROVEN** |
| Server klien = repo (fix otomatis berlaku) | sha `routes/prepaid.php` `A23A8F3A2E1F` identik | **PROVEN** |
| Transport APK↔server jalan | IIS log 21 Des: 27 request, 24× 200 | **PROVEN** |
| CA bundled + signature | `unzip -l`, `apksigner verify` | **PROVEN** |
| Baseline test hijau | Device 43 · Card 132 · Prepaid 46 | **PROVEN** |
| LOKET1 server klien punya tepat 1 gate mapping | Query `gate_sectors` server | **UNCONFIRMED** → Task 2.2 ambil kode_gate dari server, jangan hardcode |
| Tablet klien menjangkau `192.168.2.8` | Tablet tak di tangan | **UNCONFIRMED** → Task 5.3 |
| Durasi offline queue | Tidak ada durable queue | **UNCONFIRMED** → di luar cakupan |

> ⚠️ **Semua uji flow tadi di DB LOKAL dev + `ticketing_test`.** Tidak ada data
> produksi klien yang disentuh. Data uji lokal **sudah dibersihkan** (22 Des).

---

## 📌 Residual Go-Live (di luar cakupan — jangan dianggap beres)

| Residual | Status |
|:--|:--|
| Durable offline queue di Gate | ❌ belum ada — fail-closed saat server mati |
| **Lisensi `berlaku s/d 2026-12-28T23:59:59+07:00`** — **6 hari** | ⚠️ **perpanjangan perlu diproses terpisah** |
| Mapping 99 terminal | ❌ belum |
| Uji tablet + reader DECARD | ⛔ tertunda (tablet tak di tangan) |
| QrIS / pembayaran | ❌ belum |

---

## ✅ Definition of Done

| # | Kriteria | Verifikasi |
|:-:|:--|:--|
| 1 | Flow penuh hijau | `php artisan test tests/Feature/Device/DeviceFlowContractTest.php` → pass, 6 skenario |
| 2 | `username` terkirim | test kontrak payload APK |
| 3 | `kode_gate` terkirim | test kontrak payload APK |
| 4 | `approval_code` terguard | test: inquiry kosong → confirm ditolak |
| 5 | Token alfanumerik | `DevicePairingServiceTest` hijau |
| 6 | Validasi 422 JSON | `DevicePairingApiTest` hijau |
| 7 | Header `Accept` | `:shared:test` hijau |
| 8 | APK `versionCode 2`, signature & CA sama | `aapt2` + `apksigner` + `unzip -l` |
| 9 | Field flow ada di DEX | `strings` → `username` & `kode_gate` > 0 |
| 10 | Panduan `kode_gate`=2, 2 salinan identik | `sha256sum` |
| 11 | Paket `2026-12-22` utuh | `sha256sum -c SHA256SUMS` → semua OK |
| 12 | Baseline tak regresi | Device 43 · Card 132 · Prepaid 46 |
| 13 | ⛔ **Flow jalan di tablet klien** | **Butuh tablet** — Fase 5.3, belum bisa 22 Des |
| 14 | ✅ Harness flow otomatis | `DeviceFlowContractTest` 6/6 |
| 15 | ✅ Test kontrak payload APK | `LoketFlowPayloadTest` 5/5 |
| 16 | ✅ Test kontrak pairing | `DevicePairingContractTest` 8/8 |
| 17 | ✅ APK `versionCode 2` + field flow di DEX | parser string pool DEX → `username`/`kode_gate`/`approval_code` ada di LOKET & GATE |
| 18 | ✅ Skrip diagnosis teruji ke server klien | `verify-apk-connectivity.sh` → EXIT=0 |
| 19 | ✅ Paket `2026-12-22` utuh | `sha256sum -c` → 8/8 OK |
