# Plan — Perbaikan Komunikasi APK Gate/Loket ↔ Server Lokal Klien

> **For Hermes:** Use `subagent-driven-development` skill to implement this plan task-by-task.

**Goal:** Menutup 3 cacat kontrak yang **proven** menyebabkan APK Gate/Loket gagal
berkomunikasi dengan server lokal klien (`192.168.2.8`), lalu menerbitkan paket APK
versi baru yang sudah terverifikasi.

**Architecture:** Server lokal klien sudah **hidup dan terbukti melayani APK** pada
21 Des 2026 (IIS log: 27 request `okhttp/4.12.0` dari tablet `192.168.2.49`, 24×
HTTP 200). Jadi bukan "APK tidak bisa connect" — melainkan **3 cacat kontrak** yang
memicu 401/302 dan penolakan pairing. Plan ini memperbaiki sisi kontrak
(server + shared client + rebuild), **bukan** melakukan redeploy server.

**Tech Stack:** PHP 8.5 / Laravel (PostgreSQL) · Kotlin + Retrofit + OkHttp (Android)
· Gradle 8.13 · IIS 8.5 / Windows Server 2012 R2

**Tanggal:** 2026-12-22 · **Milik:** Hermes · **Untuk:** Aji
**Repo:** `/home/hype_amd/workspace/ticketing-wahana` · branch `main`
**Mirror vault (source of truth):** `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Plan-Komunikasi-APK-Server-Lokal-2026-12-22.md`

---

## ⚠️ Koreksi Premis (wajib dibaca sebelum eksekusi)

**Premis awal: "APK Gate/Loket belum hit/connect ke server lokal."**

**Premis itu TERBUKTI SALAH.** Bukti keras (bukan inferensi):

| Bukti | Isi | Status |
|:--|:--|:--|
| IIS log `C:\inetpub\logs\LogFiles\W3SVC2\u_ex261221.log` | **27 request** `okhttp/4.12.0` dari `192.168.2.49` (tablet) → `192.168.2.8:443`, 21 Des 19:48–20:48 WIB | **PROVEN** |
| Endpoint Loket | `/api/v1/topup-amount-list` (9×), `/api/v1/card-validation` (7×), `/api/v1/topup-inquiry` (1×), `/dolan/v1/key-ceremony` (5×) → **semua 200** | **PROVEN** |
| Endpoint Gate | `/dolan/v1/device/pairing` (1× **200**), `/dolan/v1/gate/sync` (1× **200**) → **HTTP 200** | **PROVEN** |
| Audit DB `audit_logs` | `device.pairing.consumed` 21 Des **20:27:27** ⇒ **Gate pairing BERHASIL** | **PROVEN** |
| Request setelah 21 Des 20:48 | **NOL** — tablet tidak pernah contact lagi | **PROVEN** |

**Artinya:** APK **sudah bisa** komunikasi dengan server lokal. Yang belum terjadi
adalah **pengujian lapangan di tablet klien** (tablet sedang tidak di tangan Aji).

**Reklasifikasi 3 penyebab yang sebenarnya:**

| # | Gejala nyata | Penyebab | Status |
|:-:|:--|:--|:--|
| 1 | `POST /dolan/v1/key-ceremony` → **401** (19:48, 19:58, 19:59), lalu **200** (20:05) | Device token hasil `Str::password(32)` **mengandung simbol** (`; - * / ,`) yang rusak saat disalin/ketik manual ke tablet ⇒ token di tablet ≠ token server. **Sudah diperbaiki** di commit `5f4287f` (21 Des 20:07) untuk jalur Loket. | **PROVEN** (log + commit) |
| 2 | Pairing ditolak `invalidMapping` | `DevicePairingService.php:296` — `kode_gate` yang diminta ≠ mapping DB. Panduan menulis **`1`**, DB bilang **`2`** | **PROVEN** (query DB) |
| 3 | Error validasi muncul sebagai **302 redirect**, bukan JSON | Retrofit 2.11 **tidak** menambah header `Accept` otomatis; Laravel `$request->validate()` tanpa `Accept: application/json` ⇒ **302**. `DevicePairingController.php:38` `validate()` berada **di luar** try/catch `ValidationException` ⇒ 302 lolos ke luar, tidak jadi `DolanResponse::business(600)` | **PROVEN** (reproduksi langsung + `RequestBuilder.class` tanpa string `Accept`) |

### 🔎 Temuan tambahan (terverifikasi, masuk cakupan)

| # | Temuan | Bukti | Status |
|:-:|:--|:--|:--|
| 4 | Token Gate (40 char) masih **mengandung simbol** — `DevicePairingService.php:233` `Str::password(self::TOKEN_LENGTH)` (default → simbol). Gate aman selama token diterima via JSON, tapi **tidak konsisten** dengan jalur Loket | `php -r 'Str::password(40)'` → `z6??tT971lh???c?V5...` (8 simbol) | **PROVEN** |
| 5 | **APK di paket klien usang** — `loket-release.apk` build **19:42**, tapi `LoketViewModel.kt` & `LoketCardCoordinator.kt` berubah **21:03–21:04** (fix bug "Kartu tidak ditemukan" 65488) ⇒ fix **belum ada** di APK paket | `stat` mtime + `git status` | **PROVEN** |
| 6 | **Tidak ada guard re-pairing** — `redeem()` (`DevicePairingService.php:233-240`) diam-diam `forceFill` token_hash + sn ⇒ pairing tablet **baru** memblokir tablet **lama** tanpa pesan | baca `redeem()` | **PROVEN** |
| 7 | **3 versi panduan tidak sinkron** — `deploy/docs/Panduan-Setup-Device-Loket-Gate.md` = vault (`002e550c…`) ≠ paket klien (`3f23023f…`) | `sha256sum` | **PROVEN** |
| 8 | `versionCode` kedua APK = **1** ⇒ upgrade in-place dari build lama butuh versi naik | `build.gradle.kts` | **PROVEN** |

### ✅ Yang sudah benar — TIDAK perlu diubah (cek & pakai)

| Yang | Bukti | Status |
|:--|:--|:--|
| CA internal **bundled** di kedua APK | `assets/ticketing-ca.crt` ada di keduanya; sha identik `bf4bc311…`; `DeviceSsl` ref 5× di `classes3.dex` (Gate) & `classes2.dex` (Loket) | **PROVEN** |
| APK **Loket** sudah pakai CA internal | `javap` kelas release `LoketViewModelFactory.class` mtime 19:39:48 → memanggil `ApiClientFactory.okHttp(Function0, Z, Context)` (3-arg, ada Context) | **PROVEN** |
| APK **Gate** sudah pairing CA-aware | `classes3.dex` punya `apiFor` + `DeviceSsl` ×5; `DevicePairingApi.kt` staged sdh punya `apiFor()` | **PROVEN** |
| APK paket = APK build output | sha `02be4c45…` (Loket) & `2868382a…` (Gate) identik di `deploy/dist/staging-apk-client/` vs `build/outputs/apk/release/` | **PROVEN** |
| Signature APK | `CN=tkl-ecopark-pilot`, SHA-256 `c4993647…` — sama di keduanya ⇒ upgrade in-place aman | **PROVEN** |
| Cert server | RSA-2048/SHA-256, SAN cover `IP:192.168.2.8`, valid s/d Des 2029; CA valid s/d 2036 | **PROVEN** |
| `provision-device.php` | sha live server `571553bb…` = repo = paket klien ⇒ server & klien sinkron | **PROVEN** |
| Route backend | `api/v1/*` (prepaid.php) · `dolan/v1/*` (gate.php + prepaid.php) · `api/health` | **PROVEN** |
| TLS di tablet | `api/health` 200 via HTTPS + CA internal + `tls.cert` middleware aktif | **PROVEN** |

### ❌ Yang BELUM terbukti (jangan diasumsikan)

| Yang | Kenapa belum jelas | Cara memverifikasi |
|:--|:--|:--|
| **Jaringan tablet klien → `192.168.2.8`** | Tablet klien di SSID `RTO` **IP `192.168.0.122`** (subnet berbeda dari server `192.168.2.8/24`, gateway `192.168.2.1`). Butuh routing antar-subnet. Tablet uji 21 Des ada di `192.168.2.49` (sebelah server) ⇒ **berbeda kondisi** | Fase 4, Task 4.1 |
| **Durasi offline queue** | Tidak ada durable offline queue di Gate ⇒ fail-closed saat server mati | Di luar cakupan plan ini (sudah ada di residual go-live) |
| **Paket final_v1 vs final_v2** | Dipilih **v2** (Task 5.2) karena APK lama masih punya bug 65488 + token simbol | — |

---

## 💡 Konsep

Satu jalur, tiga perbaikan kontrak, satu rebuild, satu repack:

```
SEBELUM:
  Loket  → token 40/32 char BER-SIMBOL → disalin manual ke tablet → 401 device.auth
  Gate   → pairing kode_gate dari PANDUAN (1) ≠ mapping DB (2) → invalidMapping
  Semua  → validasi error tanpa header Accept → 302 redirect, bukan JSON
  Paket  → APK build 19:42, fix 65488 (21:03) TIDAK ikut

SESUDAH:
  Server → token ALFANUMERIK (satu format untuk Gate & Loket)
  Server → guard re-pairing: SN berbeda → tolak dengan pesan jelas
  Server → validate() dibungkus → 422 JSON (bukan 302)
  Client → header Accept: application/json otomatis
  APK    → rebuild dari source terkini (fix 65488 ikut) + versionCode 2
  Docs   → 1 panduan master, kode_gate BENAR, 3 salinan sinkron
```

**Fakta yang menentukan pilihan:** 24 dari 27 request sudah HTTP 200. Jadi yang
rusak **bukan transport** (TLS/route/network sudah terbukti jalan), melainkan
**kontrak token, konfirmasi kode gate, dan forma error**. Mengperbaiki 3 kontrak itu
adalah cara paling murah dan paling mungkin berhasil — bukan redesain jaringan.

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Format device token | Gate 40 char **ber-simbol** (`Str::password` default) · Loket 32 char alfanumerik — 2 format berbeda | **Satu format: alfanumerik 32 char**, Gate & Loket sama. Aman disalin manual maupun via JSON |
| Error validasi pairing | Tanpa `Accept: application/json` ⇒ **302 redirect** ⇒ app tak bisa baca pesan | Header `Accept` otomatis ⇒ **422 JSON** ⇒ pesan tampil di layar setup |
| Pairing ulang di terminal sama | Token lama **diam-diam** ditimpa (`forceFill`) ⇒ tablet lama mati tanpa penjelasan | **Tolak eksplisit**: "SN berbeda sudah terdaftar" + nama SN lama (masked) |
| `kode_gate` di panduan | Tulis **`1`** — DB mapping bilang **`2`** ⇒ pairing ditolak `invalidMapping` | Tulis **`2`** + kalimat "mappingsaat ini, konfirmasi di panel admin" |
| APK di paket klien | Build **19:42** — fix bug 65488 (21:03) **tidak ikut** | Rebuild dari source terkini, `versionCode 2` |
| Upgrade APK di tablet | `versionCode 1` ⇒ Chrome/ Files bisa menolak update | `versionCode 2` ⇒ upgrade in-place diterima |
| Jumlah versi panduan | **3** (`deploy/docs`, vault, paket) isinya beda | **1 master** di `deploy/docs/` → 2 salinan **byte-identical** (sha dicek) |
| Checklist di lapangan | Tidak ada diagnosis terukur | Skrip `verify-apk-connectivity.sh` + tabel status HTTP per endpoint |

---

## 🗃️ Database

**Tidak ada migrasi.** Semua perubahan bersifat kontrak aplikasi, bukan skema.

Verifikasi read-only yang sudah dijalankan (hasil dipakai sebagai baseline):

```sql
-- SUDAH DIVERIFIKASI (read-only, 22 Des 2026)
-- 1. Mapping gate yang sebenarnya (INI yang membongkar GUIDE SALAH)
SELECT t.id, t.terminal_code, tt.code AS type, gs.product_sector_id,
       ps.kode_gate, ps.sector_name, p.name AS product
FROM terminals t
JOIN terminal_types tt ON tt.id = t.terminal_type_id
LEFT JOIN gate_sectors gs ON gs.terminal_id = t.id
LEFT JOIN product_sectors ps ON ps.id = gs.product_sector_id
LEFT JOIN products p ON p.id = ps.product_id
ORDER BY t.id;

-- Hasil: terminal 01 (type Gate) -> product_sector_id 2 -> kode_gate = 2
--        product_sectors id 1 (kode_gate 1) TIDAK ter-map ke terminal manapun

-- 2. Semua pairing code yang pernah terbit: kode_gate = 2 (konsisten dengan #1)
-- 3. device_pairing_codes aktif saat ini: 0 (semua consumed/expired)
-- 4. device_credentials: LOKET1 (id 4) & Gate 01 (id 5) sudah punya credential
```

**Data yang perlu disiapkan ulang sebelum pengujian lapangan (Fase 4):**

| Tabel | Aksi | Alasan |
|:--|:--|:--|
| `device_pairing_codes` | Terbitkan **1 kode baru** via `POST /admin/terminal/5/pairing-code` | Semua kode lama `consumed`/`expired` (TTL 15 menit) |
| `device_credentials` | **Jangan dihapus.** Pairing baru akan rotasi token (itu yang_devices	wanted) | Auth lama sudah invalid setelah 21 Des |
| `audit_logs` | Jangan dihapus | Jejak audit pairing 21 Des = bukti baseline |

> ⚠️ **Tidak ada yang boleh ditulis ke DB produksi klien tanpa persetujuan Aji.**
> Semua query di plan ini read-only kecuali Task 3.2 (guard, kode) dan Fase 4
> (kode pairing baru — itu **natural** dari alur admin, bukan data uji).

---

## 🖥️ Tampilan

### 4.1 Layar setup Gate — pairing (perubahan: pesan error jadi terbaca)

```
┌─────────────────────────────────────────┐
│  Provisioning Gerbang                   │
├─────────────────────────────────────────┤
│  Base URL server                        │
│  ┌───────────────────────────────────┐  │
│  │ https://192.168.2.8/              │  │
│  └───────────────────────────────────┘  │
│                                         │
│  Kode Gate                               │
│  ┌───────────────────────────────────┐  │
│  │ 2                                 │  │
│  └───────────────────────────────────┘  │
│  ⚠ Mapping saat ini: 2. Konfirmasi di   │
│    panel admin Terminal & Gate.         │
│                                         │
│  Kode Pairing                            │
│  ┌───────────────────────────────────┐  │
│  │ 6 digit dari admin                │  │
│  └───────────────────────────────────┘  │
│                                         │
│  Nomor Seri (SN)   ANDROID-xxxx         │
│                                         │
│  ┌───────────────────────────────────┐  │
│  │      Pairing & Mulai              │  │
│  └───────────────────────────────────┘  │
└─────────────────────────────────────────┘

SEBELUM (error tak terbaca — 302):
┌─────────────────────────────────────────┐
│  ⚠ Gagal pairing                        │
│  HTTP 302 — tidak ada pesan server      │
└─────────────────────────────────────────┘

SESUDAH (422 JSON — pesan terbaca):
┌─────────────────────────────────────────┐
│  ⚠ Gagal pairing                        │
│  Kode pairing salah atau kedaluwarsa.   │
│  Minta kode baru ke admin.              │
│                                        │
│  (atau)                                │
│  Terminal ini terpakai untuk kode gate   │
│  2, bukan 1.                            │
└─────────────────────────────────────────┘
```

### 4.2 Layar setup Loket — guard re-pairing

```
SEBELUM (diam-diam, tablet lama mati):
┌─────────────────────────────────────────┐
│  ⚠ Gagal pairing                        │
│  HTTP 200 (response.code 600)           │
│  (tidak ada penjelasan)                 │
│  → tablet LAMA ikut kehilangan akses     │
└─────────────────────────────────────────┘

SESUDAH (eksplisit):
┌─────────────────────────────────────────┐
│  ⚌ Terminal sudah dipakai                │
│                                         │
│  Terminal LOKET1 sudah terdaftar pada    │
│  perangkat: ANDROID-****7c96             │
│                                         │
│  Tablet ini tidak sama. Minta admin:     │
│  • reset credential terminal, atau       │
│  • pairing ulang di perangkat yang sama  │
└─────────────────────────────────────────┘
```

### 4.3 Panduan — satu master, 3 salinan sinkron

```
SEBELUM (3 versi, isi beda):
  deploy/docs/Panduan-Setup-Device-Loket-Gate.md   002e550c…  ← tulis "1"
  Obsidian vault (Panduan-Instalasi-APK-…)        002e550c…  ← tulis "1"
  Paket klien /Dokumen/Panduan-Instalasi-APK.md     3f23023f…  ← tulis "1"

SESUDAH (1 master, identik):
  deploy/docs/Panduan-Setup-Device-Loket-Gate.md   XXXXXXXX…  ← tulis "2"  ← MASTER
  Obsidian vault (Plan/Hasil mirror)               XXXXXXXX…  ← salinan
  Paket klien /Dokumen/Panduan-Instalasi-APK.md     XXXXXXXX…  ← salinan
  (sha256 ketiganya sama — diverifikasi di Task 5.1)
```

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | 🔧 `backend/app/Services/Device/DevicePairingService.php` | `:233` token → alfanumerik; guard re-pairing SN di `:233-240` |
| 2 | 🔧 `backend/app/Http/Controllers/Api/Device/DevicePairingController.php` | `:38` `validate()` dibungkus try/catch ⇒ 422 JSON bukan 302 |
| 3 | 🔧 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/network/ApiClientFactory.kt` | tambah header `Accept: application/json` di `DeviceHeaderInterceptor` |
| 4 | 🔧 `device-apps/gate/build.gradle.kts` · `device-apps/loket/build.gradle.kts` | `versionCode` 1→2, `versionName` 0.1.0→0.2.0 |
| 5 | 📄 `deploy/docs/Panduan-Setup-Device-Loket-Gate.md` | `kode_gate` 1→**2**; tambah tabel error→tindakan; hapus "install CA manual" (CA sudah bundled) |
| 6 | 📄 `deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/Dokumen/Panduan-Instalasi-APK.md` | regenerate dari #5 (byte-identical) |
| 7 | 📦 `deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/APK/{loket,gate}-release.apk` | rebuild + `versionCode 2` |
| 8 | 📦 `deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/SHA256SUMS` | regenerate |
| 9 | 🧪 `backend/tests/Feature/Device/DevicePairingServiceTest.php` | 3 test baru (alfanumerik, guard, 422) |
| 10 | 🧪 `backend/tests/Feature/Device/DevicePairingApiTest.php` | 1 test baru (422 JSON, bukan 302) |
| 11 | 🧪 `device-apps/shared/src/test/java/id/mdd/ticketing/shared/network/` | 1 test baru (header Accept terkirim) |
| 12 | 📜 `deploy/docs/verify-apk-connectivity.sh` | **BARU** — skrip diagnosis connectivity untuk lapangan |
| 13 | 📜 Obsidian vault `Plan-Komunikasi-APK-Server-Lokal-2026-12-22.md` | mirror plan ini |

---

## 📋 Urutan Eksekusi

> **Baseline terukur (22 Des 2026, dijalankan bersih, satu suite satu waktu):**

| Suite | Hasil | Durasi |
|:--|:--|:--|
| `tests/Feature/Device` | **43 passed** (123 assertions) | 21,83 s |
| `tests/Feature/Card` | **132 passed** (427 assertions) | 28,23 s |
| `tests/Feature/Prepaid` | **46 passed** (253 assertions) | ~79 s |
| `tests/Feature/Prepaid` + `tests/Feature/License` | 142 passed + 1 gagal | 79,41 s |

> ⚠️ **PENTING — cara menjalankan test:** **JALANKAN SATU SUITE PER SEKALI.**
> Dua run paralel di DB `ticketing_test` yang sama → `relation "migrations" does not
> exist` / `card_gate_balances does not exist` (11 gagal palsu). Suite yang sama
> dijalankan bersih = semua hijau. **Test DB perlu di-migrate sekali:**
> `cd backend && DB_DATABASE=ticketing_test php artisan migrate --force && DB_DATABASE=ticketing_test php artisan db:seed --class=ReferenceDataSeeder --force`

---

### FASE 0 — Baseline (repo-provable, tanpa tablet)

**Task 0.1 — Pastikan test DB siap**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
DB_DATABASE=ticketing_test php artisan migrate --force
DB_DATABASE=ticketing_test php artisan db:seed --class=ReferenceDataSeeder --force
```
**Done:** `INFO Nothing to migrate.` + `ReferenceDataSeeder ... DONE`

**Task 0.2 — Catat baseline hijau (satu suite per sekali)**

```bash
php artisan test tests/Feature/Device     # expect: 43 passed
php artisan test tests/Feature/Card       # expect: 132 passed
php artisan test tests/Feature/Prepaid    # expect: 46 passed
```
**Done:** 3 baris "Tests: N passed" tanpa FAILED.

**Task 0.3 — Rekam baseline APK saat ini**

```bash
cd /home/hype_amd/workspace/ticketing-wahana
sha256sum deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/APK/*.apk
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11
"$JAVA_HOME/bin/java" -jar /home/hype_amd/android-sdk/build-tools/34.0.0/lib/apksigner.jar \
  verify --print-certs deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/APK/gate-release.apk
```
**Done:** sha Gate `2868382a…`, Loket `02be4c45…`, signer `CN=tkl-ecopark-pilot`.

---

### FASE 1 — Kontrak server (repo-provable)

**Task 1.1 — Token device jadi alfanumerik (Gate & Loket satu format)**

*Files:* `backend/app/Services/Device/DevicePairingService.php:233`

**Step 1 — tulis test gagal**

Tambah ke `backend/tests/Feature/Device/DevicePairingServiceTest.php`:

```php
public function test_token_device_alfanumerik_saja_tanpa_simbol(): void
{
    // arrange: terminal gate + kode pairing aktif
    $kode = $this->issuePairingCodeForGate();

    // act
    $result = $this->pairing->redeem($kode['kode_gate'], $kode['code'], 'ANDROID-testaa');

    // assert: token hanya [A-Za-z0-9] dan panjang 32
    $this->assertSame(32, strlen($result['device_token']));
    $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{32}$/', $result['device_token']);
}
```

**Step 2 — jalankan, harus FAIL**

```bash
cd backend && php artisan test tests/Feature/Device/DevicePairingServiceTest.php --filter=alfanumerik
```
**Expect:** FAIL — token 40 char, mengandung simbol.

**Step 3 — implementasi minimal**

Di `DevicePairingService.php`, ganti:

```php
// SEBELUM
$deviceToken = Str::password(self::TOKEN_LENGTH);

// SESUDAH — alfanumerik saja, TANPA simbol/spasi (sama seperti provision-device.php)
$deviceToken = Str::password(self::TOKEN_LENGTH, true, true, false, false);
```

> ⚠️ **Cek panjang token:** `TOKEN_LENGTH` saat ini **40**. Padding `Str::password`
> dengan 4 argumen menghasilkan panjang **tepat** `TOKEN_LENGTH` (Laravel tidak
> memotong). Kalau test gagal karena panjang ≠ 32, **ubah `TOKEN_LENGTH` jadi 32**
> agar identik dengan `provision-device.php` — dan cek `DevicePairingApi.kt`
> (`credentials.deviceToken.length != 40`) ikut menyesuaikan. **Jangan** diam-diam
> hanya memaksa regex; samakan konstantanya.

**Step 4 — jalankan, harus PASS**

```bash
cd backend && php artisan test tests/Feature/Device/DevicePairingServiceTest.php
```
**Expect:** semua passed.

**Step 5 — commit**

```bash
git add backend/app/Services/Device/DevicePairingService.php \
        backend/tests/Feature/Device/DevicePairingServiceTest.php
git commit -m "fix(device): token device alfanumerik tanpa simbol"
```

---

**Task 1.2 — Validasi pairing balas 422 JSON, bukan 302**

*Files:* `backend/app/Http/Controllers/Api/Device/DevicePairingController.php:38`

**Step 1 — tulis test gagal**

Tambah ke `backend/tests/Feature/Device/DevicePairingApiTest.php`:

```php
public function test_validasi_gagal_balas_422_json_bukan_302(): void
{
    $response = $this->postJson('/dolan/v1/device/pairing', [
        'kode_gate' => 'bukan-angka',   // melanggar rule integer
        'code'      => '12',             // melanggar rule size:6
        'sn'        => 'ANDROID-x',
    ]);

    $response->assertStatus(422);
    $response->assertJsonStructure(['errors' => ['kode_gate']]);
}

public function test_validasi_gagal_tanpa_header_accept_tetap_json(): void
{
    // Tanpa Accept: application/json → dulu jadi 302 redirect
    $response = $this->post('/dolan/v1/device/pairing', [
        'kode_gate' => 'abc', 'code' => '12', 'sn' => 'ANDROID-x',
    ]);

    $this->assertNotSame(302, $response->getStatusCode());
    $this->assertSame(422, $response->getStatusCode());
}
```

**Step 2 — jalankan, harus FAIL**

```bash
cd backend && php artisan test tests/Feature/Device/DevicePairingApiTest.php --filter=422
```
**Expect:** FAIL — status 302 (Laravel redirect) atau 500.

**Step 3 — implementasi minimal**

Di `DevicePairingController.php`, bungkus `validate()`:

```php
public function pair(Request $request): JsonResponse
{
    try {
        $data = $request->validate([
            'base_url' => ['nullable', 'string', 'max:255'],
            'kode_gate' => ['required', 'integer', 'min:1', 'max:100000'],
            'code'      => ['required', 'string', 'size:6'],
            'sn'        => ['required', 'string', 'max:64'],
        ]);
    } catch (ValidationException $e) {
        // ⭐ Tanpa Accept: application/json, Laravel akan redirect 302.
        //   Device HANYA boleh baca JSON ⇒ always 422 JSON.
        return response()->json([
            'response' => ['code' => 600, 'message' => $e->getMessage()],
        ], 422);
    }
    // ... sisanya tidak berubah
```

> **PENTING — jangan pakai `DolanResponse::business(600, ...)` di sini.** Itu
>_returns HTTP 200_ dengan `response.code` ≠ 200. App sudah_card itu Handle
> (`DevicePairingClient` membaca `response.code`), **tetapi untuk HTTP error
> (422) Retrofit melempar `HttpException`** — dan pesan JSON-nya yang tampil.
> Supaya **satu jalur** (422 + JSON) untuk semua error validasi, **tambahkan juga
> `Accept: application/json` di Task 3.1** supaya Laravel tak pernah mengarang 302.

**Step 4 — jalankan, harus PASS**

```bash
cd backend && php artisan test tests/Feature/Device/DevicePairingApiTest.php
```
**Expect:** semua passed.

**Step 5 — commit**

```bash
git add backend/app/Http/Controllers/Api/Device/DevicePairingController.php \
        backend/tests/Feature/Device/DevicePairingApiTest.php
git commit -m "fix(device): validasi pairing balas 422 JSON bukan 302 redirect"
```

---

**Task 1.3 — Guard re-pairing: jangan blockir tablet lama diam-diam**

*Files:* `backend/app/Services/Device/DevicePairingService.php:225-240`

**Step 1 — tulis test gagal**

Tambah ke `backend/tests/Feature/Device/DevicePairingServiceTest.php`:

```php
public function test_pairing_sn_berbeda_ditolak_dengan_pesan_jelas(): void
{
    $kode = $this->issuePairingCodeForGate();

    // Tabung device pertama
    $this->pairing->redeem($kode['kode_gate'], $kode['code'], 'ANDROID-PERTA');

    // Kode baru, device berbeda
    $kode2 = $this->issuePairingCodeForGate();

    try {
        $this->pairing->redeem($kode2['kode_gate'], $kode2['code'], 'ANDROID-KEDUA');
        $this->fail('Harus ditolak: SN berbeda pada terminal yang sama');
    } catch (DevicePairingException $e) {
        $this->assertStringContainsString('sudah terdaftar', $e->getMessage());
    }
}

public function test_pairing_sn_sama_boleh_mengulang(): void
{
    // Kontrol positif: perangkat yang sama boleh pairing ulang (mis. ganti app)
    // → token dirotasi, credential tetap milik SN itu
}
```

**Step 2 — jalankan, harus FAIL**

```bash
cd backend && php artisan test tests/Feature/Device/DevicePairingServiceTest.php --filter=sudah_terdaftar
```
**Expect:** FAIL — pairing kedua **berhasil** (token ditimpa diam-diam).

**Step 3 — implementasi minimal**

Di `redeem()`, sebelum `forceFill`, sisipkan:

```php
// ⭐ Guard re-pairing: jangan rotasi token milik perangkat lain diam-diam.
$existingSn = (string) $credential->sn;
if ($existingSn !== '' && $sn !== '' && $existingSn !== $sn) {
    throw DevicePairingException::invalidMapping(
        "Terminal ini sudah terdaftar pada perangkat: "
        . $this->maskSn($existingSn)
        . '. Minta admin reset credential atau pairing ulang di perangkat yang sama.'
    );
}
```

Tambahkan helper private di kelas yang sama:

```php
private function maskSn(string $sn): string
{
    if (strlen($sn) <= 8) {
        return $sn;
    }
    return substr($sn, 0, 4) . '****' . substr($sn, -4);
}
```

> ⚠️ **Jangan** pakai `invalidMapping` kalau pesannya soal SN — buat exception
> baru bila ada (`DevicePairingException::terminalOccupied($message)`) supaya
> admin bisa bedakan "mapping gate berubah" vs "terminal sudah dipakai".
> Kalau menambah method baru, tambahkan juga di
> `backend/app/Exceptions/Device/DevicePairingException.php`.

**Step 4 — jalankan, harus PASS**

```bash
cd backend && php artisan test tests/Feature/Device/DevicePairingServiceTest.php
```
**Expect:** semua passed (test kontrol positif tetap hijau).

**Step 5 — commit**

```bash
git add backend/app/Services/Device/DevicePairingService.php \
        backend/app/Exceptions/Device/DevicePairingException.php \
        backend/tests/Feature/Device/DevicePairingServiceTest.php
git commit -m "fix(device): tolak re-pairing SN berbeda dengan pesan jelas"
```

---

### FASE 2 — Kontrak client (repo-provable)

**Task 2.1 — Header `Accept: application/json` otomatis**

*Files:* `device-apps/shared/src/main/java/id/mdd/ticketing/shared/network/ApiClientFactory.kt:26-40`

**Step 1 — tulis test gagal**

Buat `device-apps/shared/src/test/java/id/mdd/ticketing/shared/network/DeviceHeaderInterceptorTest.kt`:

```kotlin
class DeviceHeaderInterceptorTest {
    @Test
    fun `interceptor menambah header Accept json`() {
        val chain = FakeChain(
            Request.Builder().url("https://192.168.2.8/dolan/v1/device/pairing").build()
        )
        DeviceHeaderInterceptor(tokenProvider = { "" }).intercept(chain)
        assertEquals("application/json", chain.lastRequest.header("Accept"))
    }

    @Test
    fun `interceptor tetap menambah X-Device-Token bila ada`() {
        val chain = FakeChain(Request.Builder().url("https://192.168.2.8/x").build())
        DeviceHeaderInterceptor(tokenProvider = { "TOKEN123" }).intercept(chain)
        assertEquals("TOKEN123", chain.lastRequest.header("X-Device-Token"))
    }
}
```

> `DeviceHeaderInterceptor` saat ini `private` di dalam `ApiClientFactory`
> (inner class). **TARUH TEST DI PACKAGE YANG SAMA** (`id.mdd.ticketing.shared.network`)
> supaya `internal`/visibility bisa diatur. Kalau class-nya `private`, ubah jadi
> `internal` (bukan `public`) agar tetap tidak bocor ke API publik.

**Step 2 — jalankan, harus FAIL**

```bash
cd device-apps && /home/hype_amd/gradle-8.13/bin/gradle :shared:test --tests '*DeviceHeaderInterceptorTest*'
```
**Expect:** FAIL — header `Accept` null.

**Step 3 — implementasi minimal**

Di `DeviceHeaderInterceptor.intercept`:

```kotlin
override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
    val token = tokenProvider()
    val request = chain.request().newBuilder()
        // ⭐ Laravel hanya balas JSON (bukan redirect 302) bila
        //   Accept: application/json ada. Tanpa ini, error validasi
        //   jadi 302 dan app tak bisa baca pesannya.
        .addHeader("Accept", "application/json")
        .apply {
            if (token.isNotBlank()) {
                addHeader("X-Device-Token", token)
            }
        }
        .build()
    return chain.proceed(request)
}
```

**Step 4 — jalankan, harus PASS**

```bash
cd device-apps && /home/hype_amd/gradle-8.13/bin/gradle :shared:test --tests '*DeviceHeaderInterceptorTest*'
```
**Expect:** PASS.

**Step 5 — commit**

```bash
git add device-apps/shared/src/main/java/id/mdd/ticketing/shared/network/ApiClientFactory.kt \
        device-apps/shared/src/test/java/id/mdd/ticketing/shared/network/DeviceHeaderInterceptorTest.kt
git commit -m "fix(network): kirim header Accept application/json agar error Laravel terbaca"
```

---

### FASE 3 — Rebuild APK (repo-provable, tanpa tablet)

**Task 3.1 — Bump versionCode & versionName**

*Files:* `device-apps/gate/build.gradle.kts`, `device-apps/loket/build.gradle.kts`

```kotlin
defaultConfig {
    versionCode = 2        // SEBELUM: 1
    versionName = "0.2.0"  // SEBELUM: "0.1.0"
    ...
}
```

**Done:** kedua file `versionCode = 2`.

**Task 3.2 — Build APK release**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11
export PATH="$JAVA_HOME/bin:$PATH"
/home/hype_amd/gradle-8.13/bin/gradle :gate:assembleRelease :loket:assembleRelease
```

**Task 3.3 — Verifikasi APK baru (4 pemeriksaan)**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11
BT=/home/hype_amd/android-sdk/build-tools/34.0.0

# (a) versionCode naik + package benar
for a in loket gate; do
  "$BT/aapt2" dump badging build/outputs/apk/release/$a-release.apk 2>/dev/null \
    | grep -E "^package:|sdkVersion|targetSdkVersion"
done
# EXPECT: package: name='id.mdd.ticketing.loket' versionCode='2' versionName='0.2.0'

# (b) signature tetap sama ⇒ upgrade in-place aman
for a in loket gate; do
  "$JAVA_HOME/bin/java" -jar "$BT/lib/apksigner.jar" verify --print-certs \
    build/outputs/apk/release/$a-release.apk | grep -E "Signer #1 certificate DN|SHA-256 digest"
done
# EXPECT: CN=tkl-ecopark-pilot, digest c4993647…

# (c) CA internal masih bundled
for a in loket gate; do
  unzip -l build/outputs/apk/release/$a-release.apk | grep ticketing-ca.crt
done
# EXPECT: assets/ticketing-ca.crt ada di keduanya

# (d) DeviceSsl + apiFor masih ada di DEX
for a in loket gate; do
  for d in classes.dex classes2.dex classes3.dex; do
    unzip -p build/outputs/apk/release/$a-release.apk "$d" > /tmp/x.dex 2>/dev/null
    n=$(strings -n 8 /tmp/x.dex | grep -c 'shared/network/DeviceSsl')
    [ "$n" -gt 0 ] && echo "$a $d DeviceSsl=$n"
  done
done
# EXPECT: DeviceSsl=5 muncul di salah satu dex tiap APK
```

**Task 3.4 — Pastikan fix 65488 ikut (pembuktian, bukan asumsi)**

```bash
cd /home/hype_amd/workspace/ticketing-wahana
git diff --stat device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt \
              device-apps/loket/src/main/java/id/mdd/ticketing/loket/domain/LoketCardCoordinator.kt
```
**Done:** diff **tidak kosong** (fix 21:03–21:04 ikut ter-build, karena build
menjalankan source terkini).

> ⚠️ Working tree punya banyak file belum di-commit (lihat `git status`).
> **Commit dulu** perubahan lokal yang relevan SEBELUM build, supaya APK =
> source yang tercatat di git. Kalau tidak, APK berisi fix yang tak terlacak.

**Task 3.5 — Jalankan test device-apps**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
/home/hype_amd/gradle-8.13/bin/gradle test
```
**Done:** tidak ada FAILED. Rekam jumlahnya sebagai baseline baru.

**Task 3.6 — Commit**

```bash
git add device-apps/gate/build.gradle.kts device-apps/loket/build.gradle.kts
git commit -m "build(device): bump versionCode 2 dan versionName 0.2.0"
```

---

### FASE 4 — Dokumentasi & skrip diagnosis (repo-provable)

**Task 4.1 — Perbaiki `kode_gate` di panduan master**

*File:* `deploy/docs/Panduan-Setup-Device-Loket-Gate.md:91`

SEBELUM:
```
| **Kode Gate** | Kode wahana yang dipetakan untuk gerbang tersebut. Pemetaan saat paket ini disiapkan adalah `1`; konfirmasikan di panel admin sebelum dipakai. |
```

SESUDAH:
```
| **Kode Gate** | Kode wahana yang dipetakan untuk gerbang tersebut. **Untuk gerbang ini: `2`.** Konfirmasi di panel admin **Terminal & Gate** sebelum dipakai — bila dort sudah berubah, mintalah kode pairing baru ke admin. |
```

> **Fakta yang mendasar:** query DB 22 Des 2026 → terminal `01` (type Gate) →
> `gate_sectors.product_sector_id = 2` → `product_sectors.kode_gate = **2**`.
> Semua `device_pairing_codes` yang pernah terbit juga `kode_gate = 2`.
> Yang tertulis `1` = `product_sectors` id 1 yang **tidak ter-map** ke terminal manapun.

**Task 4.2 — Hapus instruksi "install CA manual" (sudah tidak relevan)**

*File:* sama

CA sudah **bundled** di APK (proven: `assets/ticketing-ca.crt` + `DeviceSsl` ref 5×).
Manual CA install **tidak bisa** di tablet Android 7.1 (gagal: `credential not
saved, err: 0` — tercatat di `Provisioning-LOKET1-…-2026-12-21.md`). Ganti bagian
itu dengan: "CA internal sudah dibundel di dalam APK — **tidak perlu** install CA
manual. Langkah ini hanya relevan bila teknisi memakai Chrome untuk cek server."

**Task 4.3 — Tambah tabel diagnosis**

*File:* sama — tambahkan baris:

| Gejala | Tindakan |
|:--|:--|
| `401` di `key-ceremony` | Device Token tidak cocok dengan server. Jalankan `provision-device.php` ulang **tanpa** `--rotate` bila terminal belum dipakai; bila sudah, minta admin reset credential. |
| `422` saat pairing | Baca pesan JSON di layar — kode pairing salah/kedaluwarsa, atau `kode_gate` ≠ mapping. |
| `Terminal ini sudah terdaftar pada perangkat: ANDROID-****xxxx` | Tablet ini bukan perangkat yang terdaftar. Minta admin reset credential atau pakai tablet yang benar. |
| `302` / app diam | APK versi lama. Pasang APK `versionCode 2`. |
| `Peringatan sertifikat` di Chrome | Chrome **tidak** memakai CA yang dibundel APK. Ini normal — verifikasi lewat app, bukan Chrome. |

**Task 4.4 — Buat skrip diagnosis lapangan**

*File baru:* `deploy/docs/verify-apk-connectivity.sh`

```bash
#!/usr/bin/env bash
# verify-apk-connectivity.sh — diagnosis konektivitas tablet → server lokal klien.
# Pakai: jalankan dari PC yang SUDAH di jaringan yang sama dengan tablet.
set -uo pipefail
BASE="${1:-https://192.168.2.8/}"
CA="${2:-deploy/windows/tls/ca.crt}"

echo "== Target: $BASE"
echo "== 1. TCP 443"
timeout 5 bash -c "cat < /dev/null > /dev/tcp/${BASE#https://}" 2>/dev/null \
  && echo "   OK: port 443 terbuka" || echo "   GAGAL: port 443 TIDAK terbuka (cek Wi-Fi/subnet)"

echo "== 2. TLS + CA internal"
curl -sS -o /dev/null -w "   HTTP %{http_code} (TLS %{ssl_verify_result})\n" \
  --cacert "$CA" "${BASE}api/health" 2>&1 || echo "   GAGAL: TLS/CA"

echo "== 3. API health"
curl -sS --cacert "$CA" "${BASE}api/health" 2>&1 | head -3
echo
```

`chmod +x` lalu jalankan **dari PC di subnet yang sama dengan tablet** — hasilnya
menjadi checklist pra-pasang untuk teknisi.

**Task 4.5 — Sinkronkan 3 salinan panduan**

```bash
cd /home/hype_amd/workspace/ticketing-wahana
cp deploy/docs/Panduan-Setup-Device-Loket-Gate.md \
   "deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/Dokumen/Panduan-Instalasi-APK.md"
sha256sum deploy/docs/Panduan-Setup-Device-Loket-Gate.md \
          "deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/Dokumen/Panduan-Instalasi-APK.md"
```
**Done:** dua sha **identik**.

**Task 4.6 — Commit**

```bash
git add deploy/docs/Panduan-Setup-Device-Loket-Gate.md \
        deploy/docs/verify-apk-connectivity.sh \
        "deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-21/Dokumen/Panduan-Instalasi-APK.md"
git commit -m "docs(deploy): kode_gate 2, hapus langkah install CA, tambah skrip diagnosis"
```

---

### FASE 5 — Repack paket klien (perlu persetujuan Aji)

> ⛔ **Fase ini menyentuh artefak yang dikirim ke klien.** Backup dulu (Task 5.1).

**Task 5.1 — Backup paket lama**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/deploy/dist/staging-apk-client
cp -a Ticketing-Wahana-APK-2026-12-21 Ticketing-Wahana-APK-2026-12-21-BACKUP-$(date +%Y%m%d-%H%M%S)
ls -la Ticketing-Wahana-APK-2026-12-21-BACKUP-* | head -5
```
**Done:** folder backup ada, **tidak kosong** (verifikasi isi, bukan cuma `ls` dir).

**Task 5.2 — Rename paket ke versi baru + salin APK baru**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/deploy/dist/staging-apk-client
mv Ticketing-Wahana-APK-2026-12-21 Ticketing-Wahana-APK-2026-12-22
cp /home/hype_amd/workspace/ticketing-wahana/device-apps/loket/build/outputs/apk/release/loket-release.apk \
   Ticketing-Wahana-APK-2026-12-22/APK/loket-release.apk
cp /home/hype_amd/workspace/ticketing-wahana/device-apps/gate/build/outputs/apk/release/gate-release.apk \
   Ticketing-Wahana-APK-2026-12-22/APK/gate-release.apk
```

> **Kenapa paket baru, bukan patch:** APK `19:42` masih membawa bug 65488 +
> token ber-simbol. Upgrade in-place di tablet **mungkin** ditolak kalau ada
> versi lama dengan `versionCode` sama. `versionCode 2` (Task 3.1) menutup ini.

**Task 5.3 — Regenerate SHA256SUMS**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-22
find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
sha256sum -c SHA256SUMS | tail -5
```
**Done:** semua `OK`.

**Task 5.4 — Verifikasi isi paket final**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/deploy/dist/staging-apk-client/Ticketing-Wahana-APK-2026-12-22
ls -R | head -30
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11
"$JAVA_HOME/bin/java" -jar /home/hype_amd/android-sdk/build-tools/34.0.0/lib/apksigner.jar \
  verify --print-certs APK/gate-release.apk | grep "Signer #1"
```
**Done:** 2 APK + panduan + Tool-Server + SHA256SUMS, signer `tkl-ecopark-pilot`.

**Task 5.5 — Commit**

```bash
git add deploy/dist/staging-apk-client/
git commit -m "build(client): paket APK 2026-12-22 (versionCode 2, token alfanumerik, 422 JSON)"
```

---

### FASE 6 — Uji lapangan (⛔ BUTUH TABLET — belum bisa)

> ⛔ **Aji menyatakan tablet sedang tidak di tangan.** Fase ini **ditunda**,
> bukan dilewati. Persiapannya sudah selesai di Fase 1–5.

**Task 6.1 — Gate di tablet klien** (⛔ butuh tablet + akses server)

```bash
# Di PC admin (bukan tablet): terbitkan kode pairing
curl -k -X POST "https://192.168.2.8/api/admin/terminal/5/pairing-code" \
  -b "SESSION=<cookie admin>" -H "Accept: application/json"
```
Lalu di tablet Gate: Base URL `https://192.168.2.8/`, Kode Gate `2`, Kode
Pairing 6 digit → **Pairing & Mulai**.

**Done (terbukti):** IIS log 22 Des menunjukkan `POST /dolan/v1/device/pairing`
→ **200** dari IP tablet, DAN `audit_logs` baris `device.pairing.consumed`
untuk SN tablet.

```bash
# Verifikasi di server
python3 /home/hype_amd/.hermes/profiles/ticketing/tools/ssh_exec.py \
  "powershell -NoProfile -Command \"Get-Content 'C:\inetpub\logs\LogFiles\W3SVC2\u_ex261222.log' | Select-String 'okhttp' | Select-Object -Last 15\""
```

**Task 6.2 — Loket di tablet klien** (⛔ butuh tablet)

Jalankan `provision-device.php` di server → salin output ke tablet (Base URL,
Merchant ID, Kode Terminal, Device Token, SN, Shared Key 48 hex, Device ID).

**Done (terbukti):** `POST /dolan/v1/key-ceremony` → **200** (bukan 401) dari IP tablet.

**Task 6.3 — Cek CHECKLIST panduan (bagian 6)** — 8 butir centang.

**Task 6.4 — Bersihkan data uji**

> Hapus hanya row yang benar-benar dibuat Fase 6 (pairing code consumption,
> audit log uji) **setelah** Aji mengonfirmasi. **Jangan** menyentuh `device_credentials`
> yang sudah dipakai produksi.

---

## 📌 Keputusan yang Sudah_DIMPUTuskan (dari sesi 21–22 Des 2026)

| # | Keputusan | Jawaban | Fakta yang mendasarinya |
|:-:|:--|:--|:--|
| K-1 | Error validasi server | **422 JSON**, bukan 302 redirect | Laravel tanpa `Accept: application/json` → 302 (reproduksi langsung) |
| K-2 | Format device token | **Alfanumerik, satu format untuk Gate & Loket** | `Str::password` default menghasilkan simbol (`; - * / ,`) yang merusak input manual — 3× 401 di log 21 Des |
| K-3 | Re-pairing di terminal sama | **Tolak eksplisit** bila SN berbeda, pesan menyebut SN lama (masked) | `redeem()` kini menimpa token diam-diam → tablet lama mati tanpa penjelasan |
| K-4 | Paket klien | **Release paket baru** `2026-12-22`, bukan patch | APK lama masih punya bug 65488 + token simbol; `versionCode 1` bisa ditolak upgrade |
| K-5 | `kode_gate` di panduan | **`2`** (bukan `1`) | Query DB: `gate_sectors` terminal `01` → `product_sectors.kode_gate = 2`; semua pairing code = 2 |
| K-6 | Instalasi CA manual | **Dihapus** dari panduan | CA sudah bundled di APK; manual install **gagal** di tablet Android 7.1 (`credential not saved, err: 0`) |
| K-7 | Server lokal klien | **TIDAK di-deploy ulang** | Server terbukti melayani 24/27 request 200 pada 21 Des — yang rusak kontrak, bukan server |

### Alternatif yang dipertimbangkan & DITOLAK

| Alternatif | Kenapa ditolak |
|:--|:--|
| **Redesign jaringan / tambah router** | Bukti menunjukkan transport sudah jalan (24× HTTP 200, TLS CA internal OK, route lengkap). Biaya tinggi, tidak menyentuh penyebab sebenarnya. Jalur ini tetap jadi **Task 6.1** sebagaiprasyarat verifikasi, bukan prasyarat kode. |
| **Buat endpoint pairing khusus Loket (JSON-RPC)** | YAGNI. Yang rusak adalah 3 baris kontrak token + 1 guard. Endpoint baru menambah surface & beban pengujian tanpa menutup bug nyata. |
| **Kirim patch APK ke tablet klien via ADB** | Tablet sedang tidak di tangan Aji + bug 65488 juga ada di APK lama ⇒ tetap butuh release baru. |
| **Biarkan `kode_gate` mismatch, andalkan admin panel** | Admin panel sudah benar (menampilkan mapping). Yang salah adalah panduan tertulis ⇒ fix dokumentasi 1 baris lebih murah daripada update server. |

---

## 🔒 Batas Bukti (Evidence Boundary)

**Semua query DB & probe server di plan ini READ-ONLY.** Tidak ada perubahan
production yang terdokumentasi. Yang tertulis di sini:

| Klaim | Cara dibuktikan | Status |
|:--|:--|:--|
| APK sudah pernah connect | IIS log 21 Des (27 request okhttp) | **PROVEN** |
| Gate pairing pernah sukses | `audit_logs` `device.pairing.consumed` 21 Des 20:27:27 | **PROVEN** |
| 401 = token salah | 3× 401 sebelum 20:05, lalu 200; commit `5f4287f` memperbaiki token | **PROVEN** |
| `kode_gate` = 2 | Query `gate_sectors` + `product_sectors` | **PROVEN** |
| 302 terjadi tanpa `Accept` | Reproduksi langsung ke server + `RequestBuilder.class` tanpa string `Accept` | **PROVEN** |
| CA bundled di kedua APK | `unzip -l` + `strings` DEX + sha asset | **PROVEN** |
| APK Loket sudah CA-aware | `javap` kelas release (3-arg `okHttp` + Context) | **PROVEN** |
| Signature sama | `apksigner verify --print-certs` | **PROVEN** |
| Baseline test hijau | Dijalankan 22 Des: Device 43/43, Card 132/132, Prepaid 46/46 | **PROVEN** |
| Tablet klien bisa menjangkau `192.168.2.8` | **Belum diuji** — tablet tak di tangan; subnet berbeda (`192.168.0.x` vs `192.168.2.x`) | **UNCONFIRMED** → Task 6.1 |
| Durasi offline queue | Tidak ada durable queue di Gate | **UNCONFIRMED** → di luar cakupan |

---

## 📌 Residual Go-Live (di luar cakupan plan ini — jangan dianggap beres)

| Residual | Status |
|:--|:--|
| Durable offline queue di Gate | ❌ belum ada — fail-closed saat server mati |
| Mapping 99 terminal + biaya langganan lisensi | ❌ belum |
| Lisensi: `berlaku s/d 2026-12-28T23:59:59+07:00` — **6 hari** dari tanggal plan | ⚠️ **perpanjangan perlu diproses terpisah** |
| Uji tablet + reader DECARD | ⛔ tertunda (tablet tak di tangan) |
| QrIS / pembayaran | ❌ belum ada |

---

## ✅ Definition of Done

| # | Kriteria | Cara verifikasi |
|:-:|:--|:--|
| 1 | Token device alfanumerik 32 char, Gate & Loket | `php artisan test tests/Feature/Device/DevicePairingServiceTest.php` → hijau |
| 2 | Validasi pairing → 422 JSON, bukan 302 | `php artisan test tests/Feature/Device/DevicePairingApiTest.php` → hijau |
| 3 | Re-pairing SN berbeda ditolak dengan pesan jelas | `php artisan test ... --filter=sudah_terdaftar` → hijau |
| 4 | Header `Accept: application/json` terkirim | `gradle :shared:test --tests '*DeviceHeaderInterceptorTest*'` → PASS |
| 5 | APK baru `versionCode 2`, signature & CA sama | `aapt2 dump badging` + `apksigner verify` + `unzip -l` |
| 6 | Fix 65488 ikut ter-build | `git diff --stat` source Loket tidak kosong saat build |
| 7 | Panduan: `kode_gate` = 2, 3 salinan byte-identik | `sha256sum` 3 file identik |
| 8 | Skrip diagnosis ada & jalan | `./deploy/docs/verify-apk-connectivity.sh https://192.168.2.8/` |
| 9 | Paket `2026-12-22` utuh | `sha256sum -c SHA256SUMS` → semua OK |
| 10 | Baseline test tak regresi | Device 43 · Card 132 · Prepaid 46 → semua passed |
| 11 | ⛔ Uji lapangan Gate & Loket 200 di IIS log | **Butuh tablet** — Fase 6, belum bisa 22 Des |
