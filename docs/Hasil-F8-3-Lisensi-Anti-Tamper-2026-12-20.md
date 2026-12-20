# Hasil F8.3 — Lisensi Anti-Tamper (Proteksi Pembayaran)

> **Tanggal:** 20 Des 2026 · **Keputusan:** Aji — "Opsi 2 (Lisensi-Locked + Anti-Tamper)"
> **Konteks:** sistem final dideploy ke **local server klien** (bukan public server)

---

## 0. Ringkasan Eksekutif

Sistem lisensi SUDAH ADA di kode sejak F5 (kode aktivasi bertanda tangan, `license:issue`,
panel redeem). Yang **hilang** adalah: (a) wiring ke paket deploy, (b)ktur anti-tamper
untuk skenario "server milik klien".

Audit menemukan **3 gap nyata** (semua terverifikasi di kode, bukan asumsi):

| # | Gap | Dampak |
|:-:|:--|:--|
| G1 | `.env.example` nol variabel `LICENSE_*` | Paket deploy jalan tanpa konfigurasi lisensi |
| G2 | `license_trusted_keys` tanpa seeder + public key penerbit **belum pernah dibuat** | Redeem kode **PASTI GAGAL** ("tanda tangan tidak cocok") — tidak ada key untuk dicocokkan |
| G3 | `ReferenceDataSeeder` membuat **lisensi 30 hari GRATIS**; `03-setup-app.sh` menjalankannya | Klien dapat lisensi **tanpa pernah membayar** |
| G4 | `LicenseState::fromModel()` baca `not_after`/`status` **raw dari DB** | `UPDATE licenses SET not_after=NULL` ⇒ PERPETUAL, sekali query |
| G5 | `license_trusted_keys` **di DB** ⇒ bisa diganti klien | Klien sign lisensi sendiri dengan private key-nya |
| G6 | Route API `topup-confirm`/`deduct`/`refund` **tanpa** middleware `license` | Lisensi expired **masih bisa top-up dari APK** — proteksi hanya di panel admin, uangnya lewat device |

---

## 1. Arsitektur Setelah F8.3

### Sumber kebenaran berubah

| Sebelum (rawam) | Sesudah (terverifikasi) |
|:--|:--|
| `licenses.not_after` (kolom DB) | **payload bertanda tangan** dari `licenses.grant_code` |
| `licenses.status` (kolom DB) | DB hanya untuk **kill switch `locked`** |
| `status='perpetual'` di DB | **diabaikan** — perpetual hanya sah dari payload (`not_after=null`) |
| `license_trusted_keys` (tabel DB) | **FILE** `/etc/ticketing/license/trusted-keys.json` (root, mode 644) |
| `licenses.token` (kolom) | dekoratif — ditulis acak, **tidak pernah diverifikasi** |

### Aturan status (setelah perubahan)

```
statustersimpan = locked          → LOCKED    (kill switch vendor, menang apa pun)
grant tidak ada / tanda tangan rusak → INVALID  (production) → write 403
payload not_after = null          → PERPETUAL
now > not_after                   → EXPIRED   → write 403
now >= not_after - 3 hari         → WARNING   → write BOLEH
lainnya                           → ACTIVE
```

> `INVALID` **tidak ada** di CHECK constraint DB ⇒ status ini hanya bisa dihitung
> runtime ⇒ klien tidak bisa memaksakannya lewat SQL.

---

## 2. Yang Terlindungi (terverifikasi)

| Serangan | Sebelum | Sesudah |
|:--|:--|:--|
| `UPDATE licenses SET not_after=NULL, status='perpetual'` | ✅ berhasil | ❌ **gagal** |
| Ganti public key di `license_trusted_keys` | ✅ berhasil | ❌ **gagal** (file yang dibaca) |
| Kode aktivasi bertanda tangan public key sendiri | ✅ diterima | ❌ **ditolak** |
| Hapus file trusted key | — | ❌ **fail-closed**: semua kode ditolak |
| **Top-up dari APK saat lisensi expired** | ✅ **berhasil** | ❌ **403** |
| Lisensi belum pernah diaktivasi | ✅ jalan | ❌ **403** (production) |

### Yang TIDAK terlindungi (disclosed)

Klien dengan **root** bisa mengganti file `/etc/ticketing/license/trusted-keys.json`
atau mem-patch PHP. **Tidak ada cara mencegah 100%** untuk software yang jalan di
mesih milik pihak lain. Yang achieved: hambatan naik dari *1 query SQL* → *root + patch
aplikasi*. Ditutup lanjut: kontrak + audit berkala (`license_events`,
`license_activations.last_seen_at`) + heartbeat opsional via cloud.

---

## 3. File yang Diubah

### Backend

| File | Perubahan |
|:--|:--|
| `config/license.php` | `trusted_keys_path`, `require_signed_grant` (production dipaksa `true`) |
| `app/Services/License/TrustedKeyStore.php` | file = sumber kebenaran; fail-closed |
| `app/Services/License/LicenseState.php` | `trusted` flag + `fromSignedPayload()` + `untrusted()` |
| `app/Services/License/LicenseGuard.php` | verifikasi grant tiap request; `Invalid` handling; aman tanpa container |
| `app/Services/License/LicenseStatus.php` | enum case `Invalid` |
| `app/Services/License/ManualCodeProvider.php` | simpan `grant_code` + `grant_key_id` saat redeem |
| `app/Http/Middleware/EnsureLicenseIsActive.php` | tanpa lisensi valid ⇒ write 403; resolusi merchant dari `prepaid_merchant` |
| `app/Http/Middleware/AuthenticateDevice.php` | expose `prepaid_merchant` (dari terminal → merchant) |
| `app/Models/License.php` | `grant_code`, `grant_key_id` masuk fillable |
| `app/Console/Commands/LicenseRedeemCommand.php` | **BARU** — `php artisan license:redeem` |
| `database/migrations/2026_12_20_000001_add_grant_to_licenses_table.php` | **BARU** — 2 kolom |
| `database/seeders/ReferenceDataSeeder.php` | **berhenti** seed lisensi di production |
| `routes/prepaid.php` | `license` pada topup-inquiry/confirm/deduct/refund + card/register |
| `.env.example` | 7 variabel `LICENSE_*` |

### Tooling vendor (sisi kita — TIDAK masuk paket klien)

| File | Fungsi |
|:--|:--|
| `tools/license-vendor/generate-license-keypair.sh` | generate RSA-4096 + self-verify |
| `tools/license-vendor/issue-license.sh` | terbitkan kode aktivasi |
| `tools/license-vendor/README.md` | runbook |

**Private key:** `/home/hype_amd/secrets/ticketing-license-issuer/` (mode 700, **di luar repo**).
Public key: `deploy/tls/license/trusted-keys.json` (masuk paket).

### Paket deploy

| File | Perubahan |
|:--|:--|
| `deploy/tls/license/trusted-keys.json` | **BARU** — public key penerbit |
| `deploy/scripts/07-license-activate.sh` | **BARU** — redeem kode |
| `deploy/scripts/03-setup-app.sh` | pasang trusted key + set env lisensi |
| `deploy/scripts/06-verify-deployment.sh` | section 7: cek lisensi |
| `deploy/docs/Panduan-Lisensi.md` | **BARU** — panduan vendor + klien |

---

## 4. Alur Kerja

### Vendor (kita)

```bash
export LICENSE_ISSUER_KEY_ID=k202601
export LICENSE_ISSUER_PRIVATE_KEY_PATH=/home/hype_amd/secrets/ticketing-license-issuer/issuer-private-k202601.pem
bash tools/license-vendor/issue-license.sh --merchant=1 --months=1
# → LIC1.eyJ2Ijox...
```

Terbukti jalan: merchant `taman-kyai-langgeng (#1)`, periode **30 hari**
(20 Des 2026 → 20 Jan 2027).

### Klien (server lokal)

```bash
sudo bash scripts/07-license-activate.sh --code='LIC1...'
# atau: panel admin → /admin/license → "Redeem kode"
```

### Dampak operasional ke klien

| Situasi | Top-up & transaksi | Read / laporan |
|:--|:--|:--|
| Lisensi aktif | ✅ | ✅ |
| H-3 | ✅ (banner warning) | ✅ |
| Expired / locked / invalid | ❌ **403** | ✅ |
| Belum diaktivasi | ❌ **403** | ✅ |

Perpanjang: issue kode baru → redeem lagi. **Issue SEBELUM periode lama habis.**

---

## 5. Test

| Test | Hasil |
|:--|:--|
| `LicenseGrantIntegrityTest` | **10/10 pass** (RED nyata dibuktikan: 6 gagal → hijau) |
| `LicenseGrantIntegrityTest` (discriminatif) | 4 test ditulis ulang supaya benar-benar membuktikan perilaku (bukan lolos kebetulan) |
| Suite lisensi existing (`tests/Feature/License` + middleware + unit) | **108 passed / 319 assertions, 0 failure** |
| `LicenseRedeemCommandTest` | 4 test (status: lihat section 6) |

---

## 5b. Dua Temuan Tambahan (dari eksekusi, bukan asumsi)

### 5b-1. ⭐ Jebakan `(bool) env()` — Ditangkap audit P0 yang sudah ada

Full suite backend pertama: **805 passed, 1 failed** —
`P0SecurityAuditTest > tidak ada jebakan bool env di seluruh config`.

**Root cause:** `config/license.php` saya menulis
```php
: (bool) env('LICENSE_REQUIRE_SIGNED_GRANT', false),
```
`(bool) "false"` di PHP = **TRUE**. Jadi kalau env diisi `false`, maksa jadi
"WAJIB signed grant" — arahnya terbalik.

**Fix (pola yang sudah dipakai config/app.php & config/tls.php):**
```php
: (filter_var(env('LICENSE_REQUIRE_SIGNED_GRANT', false), FILTER_VALIDATE_BOOL, FILTER_NULL_ON_FAILURE) ?? false),
```

⭐ **Pelajaran:** aturan ini sudah ada di repo (`P0SecurityAuditTest`) — tidak
perlu ditebak. **Jalankan audit ini sebelum commit.** Kerugian hanya 1 test,
tapi konfigurasi yang salah akan sempat terkirim ke klien.

### 5b-2. ⭐ UX: 403 lisensi tampil sebagai "tidak bisa menghubungi server"

`LoketRepository.call{}` menangkap **semua** exception ⇒ `HttpException` (403)
jadi:
> "Tidak bisa menghubungi server: HTTP 403 Client Error"

Operator mengira server mati — padahal server hidup dan masalahnya **lisensi
kedaluwarsa**. Persis kelas bug yang sudah pernah dikeluhkan.

**Fix:** `shared/.../api/ApiErrorMapper.kt`
- `HttpException` + body envelope ⇒ **pesan asli server ditampilkan**
- `HttpException` tanpa body ⇒ pesan informatif per kode (401/403/404/429/5xx)
- IOException / masalah koneksi ⇒ tetap "Tidak bisa menghubungi server" (akurat)

Test: `ApiErrorMapperTest` (6) + `LoketRepositoryLicenseErrorTest` (2, jalur
repository sungguhan via `PrepaidApi` fake).

## 6. Status & Yang Masih Terbuka

### Terverifikasi lewat EKSEKUSI NYATA (bukan hanya test)

| Uji | Hasil |
|:--|:--|
| `license:issue` (tool vendor) | kode `LIC1.…` terbit, merchant #1, periode 30 hari (20 Des → 20 Jan) |
| `license:redeem` + trusted key dari FILE | **"Lisensi berhasil diaktivasi"** — berlaku s/d 2027-01-20, status `active` |
| `license:redeem` dengan kode dari **public key penyerang** | **DITOLAK** — "tanda tangan tidak cocok" |
| **Kasus A** — grant valid, DB dipaksa `expired` | status dihitung **`active`** (grant menang), `allowsWrite=true` ⇒ DB tak berpengaruh |
| **Kasus B** — grant expired, DB dipaksa `perpetual` | status dihitung **`expired`**, `allowsWrite=false` ⇒ **serangan DB gagal** |
| `grant_code` tersimpan di DB | YA (`LIC1.…`, key_id `k-devtest`) |
| `LicenseRedeemCommandTest` | **4/4 pass** |
| `LicenseGrantIntegrityTest` | **10/10 pass** |
| Suite lisensi existing | **108 pass / 319 assertions, 0 failure** |
| Paket deploy | 291 file, audit LOLOS, **tanpa private key**, checksum 0 gagal |

### Masih terbuka

| Item | Status |
|:--|:--|
| Full suite backend | ✅ **806 pass / 3015 assertions, 0 failure** (run-1: 805 pass / 1 fail = audit bool-env, sudah diperbaiki) |
| Commit | ✅ `42ed6ff` (paket deploy + tools vendor) · ✅ `d02a34c` (backend lisensi + device) |
| Uji di server klien nyata | belum |
| `deploy/dist/` | sudah di-ignore (44 MB tidak masuk git) |
| Rotasi kunci | belum diuji end-to-end |

### 📦 Artefak Final (20 Des 2026 ~21:00 WIB)

| Artefak | Lokasi | Bukti |
|:--|:--|:--|
| Paket deploy | `deploy/dist/deploy-ticketing-wahana-20261220.tar.gz` (44 MB) | 292 file · SHA256SUMS 0 mismatch · audit LOLOS |
| APK release Loket | `Project Ticketing/APK Baru/loket-release.apk` | `a6ac39fce9877d9…` · signature valid · cleartext=false · trust system+user |
| APK release Gate | `Project Ticketing/APK Baru/gate-release.apk` | `fde156f7faece732…` · idem |
| APK debug Loket | `Project Ticketing/APK Baru/loket-debug.apk` | `3ebd05fbc63b18b6…` · pkg `.debug` · whitelist IP dev |
| APK debug Gate | `Project Ticketing/APK Baru/gate-debug.apk` | `0d4248ec81b64032…` · idem |
| Public key penerbit | `deploy/tls/license/trusted-keys.json` | 1 `BEGIN PUBLIC KEY`, 0 `PRIVATE KEY` |
| Private key penerbit | `/home/hype_amd/secrets/ticketing-license-issuer/` | mode 700, DI LUAR repo, di-ignore git |

⭐ APK di dalam paket == APK di folder "APK Baru" (hash identik).
⭐ Skrip `deploy/scripts/build-release-apk.sh` = build + verifikasi + salin
   (sudah teruji eksekusi nyata, exit=0).

### ✅ Angka Test Final (F8.3)

| Suite | Hasil |
|:--|:--|
| Backend full | **806 pass / 3015 assertions / 0 failure** |
| Device (12 task: 6 modul × debug+release) | **1122 test / 0 failure / 0 error** |
| ↳ `shared` debug 201 · `shared` release 201 | `ApiErrorMapperTest` 6/6 di kedua variant |
| ↳ `loket` release 59 · `loket` debug 3 | `LoketRepositoryLicenseErrorTest` 3/3 |
| Lisensi (backend) | `LicenseGrantIntegrityTest` 10/10 · `LicenseRedeemCommandTest` 4/4 · suite existing 108 pass |
| Audit P0 | 17/17 pass |

### ✅ Commit

| Commit | Isi |
|:--|:--|
| `42ed6ff` | paket deploy (291 file, audit LOLOS) + tools vendor + panduan lisensi + laporan ini |
| `d02a34c` | backend lisensi anti-tamper (17 file) + device (15 file) — full suite 806 pass / 0 failure |
| `e1f68e5` | fix path absolut `build-release-apk.sh` + laporan |
| `9050ddf` | skrip build+verifikasi APK (path absolut, anti-SIGPIPE, debug ikut) |

### ⚠️ PENTING: Konflik DB test (diagnosis)

`QueryException` pada `LicenseRedeemCommandTest` **bukan bug kode** — test suite
backend & test lisensi memakai **DB test yang sama** (`ticketing_test`). Dua
runner bersamaan ⇒ `migrate:fresh` saling menabrakkan tabel + sesi PostgreSQL
yatim (`idle in transaction (aborted)`) ⇒ lock chain ⇒ `migrate:fresh` hang di
"Dropping all tables".

**Pola:** JANGAN pernah menjalankan dua test suite bersamaan di repo ini.
Pembersihan: `pg_terminate_backend` untuk semua pid di `pg_stat_activity`
(datname `ticketing_test`), lalu jalankan ulang.

**Cara paling aman menjalankan test:**
```bash
cd backend && php artisan test tests/Feature/License/   # satu directory saja
```
DB dev = `ticketing`; DB test = `ticketing_test` (phpunit.xml). `artisan tinker`
memakai DB **dev** — jadi aman dipakai untuk probe.

---

## 7. Pelajaran

1. ⭐ **Server milik klien = asumsi keamanan berubah total.** Semua "sumber kebenaran"
   yang tinggal di DB bisa diedit sekali query. Yang aman: nilai yang **berasal dari
   signature**.
2. ⭐ **Proteksi hanya di panel admin itu perlindungan kosong.** Jalur uang lewat device API
   wajib dicek juga — `topup-confirm` dari APK adalah jalur pembayaran sesungguhnya.
3. ⭐ **Fail-closed > fail-open.** File trusted key hilang ⇒ tolak semua kode, bukan
   fallback ke sumber yang bisa diedit.
4. ⭐ **Status `invalid` sebagai nilai computed** (bukan kolom) menutup jalan "paksa
   status lewat SQL".
5. ⭐ **Deploy script bisa jadi lubang.** `03-setup-app.sh` menjalankan seeder yang
   membuat lisensi gratis — debris dari legacy yang diam-diam jadi celah pembayaran.
