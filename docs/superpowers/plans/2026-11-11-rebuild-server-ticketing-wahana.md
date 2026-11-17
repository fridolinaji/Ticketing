# Rebuild Server Ticketing Wahana — Implementation Plan (F0 → F5)

> **Owner:** Hermes (profile `ticketing`) · **Klien:** Ecopark / klien eksternal
> **Source of truth:** `D:\Obsidian-Hermes\Projects\Ticketing Wahana\` (Obsidian)
> **Repo:** `/home/hype_amd/workspace/ticketing-wahana` (monorepo)
> **Status update:** 2026-11-11 — F0.1–F0.9 SELESAI & terverifikasi

**Goal:** Membangun sistem ticketing wahana dari nol — backend API + admin panel + app Android gate/loket —
dengan **flow identik** sistem existing, dan **seluruh kode baru**.

⭐ **Aturan utama (Aji):** yang dipakai ulang dari sistem existing **HANYA FLOW & SPESIFIKASI**
(alur, struktur layar, kontrak API, model data, aturan bisnis, format/algoritma kartu, kode error,
format laporan). **Seluruh kode produksi dibangun dari nol.**

**Architecture:** Satu monorepo: `backend/` (Laravel, API + admin panel, mode `cloud` & `site`),
`device-apps/` (Kotlin native Android untuk gate & loket), `tools/` (card-engine spec, oracle harness, validator).
Device & kartu existing = **kontrak kompatibilitas**, bukan kode yang dipakai ulang.

**Tech Stack (final):** ⭐ **Laravel 13.42.0** · PHP 8.5.4 · **PostgreSQL 18** · Blade + Alpine + Tailwind
· Kotlin + Android SDK (device app) · PHPUnit 11 (test)

> ⭐ **Catatan versi:** Aji semula memilih Laravel 11. Implementasi menaikkan ke **Laravel 13.42.0**
> karena Laravel 11 terkena **9 security advisories** (`v11.31.0`–`v11.57.1`); `laravel/tinker`
> ikut naik `^2.9` → `^3.1` (v2.9 tidak mendukung Illuminate v13). Composer:
> *"No security vulnerability advisories found."*

---

## 💡 1. Sebelum vs Sesudah

| | Sebelum (existing) | Sesudah (rebuild) |
|:--|:--|:--|
| Backend | Strapi v4 vendor (source hilang) | ⭐ **Laravel 13 baru** (mode cloud + site) |
| Admin panel | Flutter Web bundle vendor | ⭐ **Panel web baru** (26 screen laporan + master data) |
| App gate | `co.id.mdd.gatep18q` vendor | ⭐ **App Kotlin baru** (reader SPI on-board, alur QR, kartu) |
| App loket | `com.mdd.dolan_tablet` vendor | ⭐ **App Kotlin baru** (POS, top-up 2 fase, tulis kartu) |
| Kartu | Value block custom + MAC proprietary | ⭐ **Format & algoritma SAMA persis** (kartu & saldo lama terbaca) |
| Lisensi | Lisensi hardware DECARD (vendor) | ⭐ **Lisensi durasi bulanan milik kita**, 3 state, tanpa kuota |

---

## 🎯 2. Alur Gate (kontrak yang dipertahankan)

| Tahap | Endpoint / perilaku |
|:--|:--|
| Scan QR tiket | `POST /dolan/v1/ticket/inquiry` |
| Validasi | `expired_at` → 601 · `redeemed_at` → 602 |
| Redeem | set `redeemed_at` · **scan kedua wajib gagal** |
| Tap kartu | baca value block 12/13/14 + validasi MAC (engine kartu kita) |
| Potong saldo | `balance - price`, `atc+1`, `counter=(c+1)%6` |
| Tulis kartu | blok 12 & 13 + blok 14 audit trail |
| Push | `POST /gate/transaction` (`raw_data` = hex blok) |

Envelope: `{response:{code,message},data:{}}` · Error 600/601/602.

---

## 🗃️ 3. Database — 47 tabel / 9 modul (⭐ SKEMA SUDAH DI-ACC)

> ⭐ Nama tabel mengikuti **DDL yang di-ACC** (`Skema-Database.md`). Catatan: tenant = `merchants`
> (bukan `tenants`).

| Modul | Tabel | Fase |
|:--|:--|:--|
| M1 Tenancy | `merchants` `outlet_types` `outlets` `roles` `permissions` `role_permissions` `users` `user_outlets` `user_sessions` | F0 |
| M2 Master | `product_categories` `products` `product_sectors` `product_prices` `product_vouchers` `product_stock_configs` | F0/F4 |
| M3 Terminal | `terminal_types` `terminals` `terminal_users` `gate_sectors` | F0/F1 |
| M4 Kartu | `cards` `card_balances` `card_sessions` `card_transactions` `card_blocks` `card_histories` | F1 |
| M5 Top-up | `topup_intents` `topup_transactions` `topup_amount_items` `refund_transactions` `void_transactions` | F2 |
| M6 Akuntansi | `sales` `sale_items` `rental_deposits` `rental_deposit_refunds` `voucher_usages` `cashier_sessions` `cash_banks` `revenue_shares` | F4 |
| M7 Member | `members` `memberships` `member_benefits` | F4 |
| M8 Lisensi | `licenses` `license_activations` `license_events` | F0/F5 |
| M9 Settings/Audit/Sync | `settings` `audit_logs` `device_sync_batches` | F0/F3 |

**Hanya tabel M1/M8 yang sudah terisi F0.** Tabel M4–M7 menunggu modul terkait (F1/F2/F4).

---

## 📋 4. Urutan Eksekusi

### 🟢 FASE F0 — FONDASI

| # | Task | Status | Verifikasi |
|:-:|:-----|:-------|:-----------|
| F0.1 | Monorepo + git + `.gitignore` | ✅ | commit `2b7325c` |
| F0.2 | `php-pgsql` + PostgreSQL 18 (port 5433) | ✅ | `pg_isready` |
| F0.3 | Laravel **13** di `backend/` | ✅ | `php artisan --version` → 13.42.0 |
| F0.4 | `.env` pgsql + `APP_TIMEZONE=Asia/Jakarta` | ✅ | `config('app.timezone')` |
| F0.5 | ⭐ Card engine spec → `tools/card-engine/SPEC.md` | ⬜ | butuh data kartu nyata |
| F0.6 | Migration 47 tabel (DDL ACC, topologically sorted) | ✅ | 47/47 tabel, 106 FK, 0 orphan |
| F0.7 | Seeder referensi (tenant/outlet/terminal type/role/permission/lisensi/admin) | ✅ | `verify_f0.php` |
| F0.8 | Auth + RBAC | ✅ | login `username`, throttling, RBAC — 31 test lulus |
| F0.9 | License guard service + 3 state | ✅ | 11 unit test |
| F0.10 | Skeleton admin panel (shell + login + dashboard) | ✅ | terverifikasi di browser (screenshot) |
| F0.11 | ⭐ Verifikasi otomatis `tools/verify_f0.php` | ✅ | **46 check lolos, 0 gagal** |
| F0.12 | ⭐ Validator skema hidup `tools/validate_live_schema.py` | ✅ | 421 stmt, 13/13 aturan bisnis |
| F0.13 | ⭐ Halaman Pengaturan (route write nyata) + API health | ✅ | HTTP 200 di browser |

### 🔴 FASE F1 — API GATE + CARD ENGINE

| # | Task | Status | Verifikasi |
|:-:|:-----|:-------|:-----------|
| F1.1 | ⭐ Oracle harness — native vendor di tablet via adb (baca-saja) | ✅ | `tools/gate/card_engine.py` (extract/cert/decode/probe) |
| F1.2 | ⭐ Tentukan algoritma MAC/CRC | ✅ | **Sesi 48** — dibalik dari `libmdd-lib.so`: CRC-32 zlib, seed=counter, 4 byte LE di `vb[12..15]`, 12 byte tercakup. Oracle native `crc32(0,0xFF×12)=0xBB99FF8A` **tanpa kartu uji** |
| F1.3 | ⭐ Tentukan key ceremony (`debug_response` → MASTER→WORKING) | 🟡 | kontrak kripto terverifikasi; payload plaintext belum final |
| F1.3a | ⭐ **3DES DES-EDE3-CBC no-padding (enkripsi + dekripsi)** | ✅ | commit `4a0b1ed` — identik `openssl enc/-d -nopad` 2 arah, 80/80 |
| F1.4 | Card engine: read/write value block + MAC (Kotlin + PHP mirror) | 🟡 | ✅ MAC/CRC: PHP `ValueBlockCrc` (8 test) + Kotlin `ValueBlockCrc` (Sesi 50) · ⬜ tulis-baca value block fisik menunggu perangkat |
| F1.5–F1.10 | 6 endpoint gate (`inquiry`/`redeem`/`exit`/`sync`/`key-ceremony`/`gate/transaction`) | ✅ | E2E: inquiry→redeem→reject(602)→exit; double-scan atomic |
| F1.11–F1.13 | App gate Kotlin + alur end-to-end + tap kartu | ⏭ | ⭐ **dipindah ke F6** — Sesi 47: APK gate & loket **kita bangun dari nol**, bukan pakai APK existing |

### 🟡 FASE F2–F5

| # | Task | Status | Verifikasi |
|:-:|:-----|:-------|:-----------|
| **F2** | ⭐ **API prepaid/loket — 11 endpoint** | ✅ | **Sesi 49** — `PrepaidController` · top-up 2 fase · idempotensi confirm/deduct/refund · saldo atomik · 24 test (184 assertion) + HTTP nyata ✅ · ⭐ **Sesi 57** fix kontrak `topup-inquiry` (`bid` ≠ `mid`, dari DEX) + fallback merchant dibatasi (merchant tak dikenal ⇒ error, bukan diam-diam pakai merchant lain) + 2 regression test → **26 test (190 assertion)** |
| **F3** | ✅ **SELESAI (Sesi 53)** — antrean offline + master data sync | ✅ `sync/master` + `sync/batch` + `sync/status` · ✅ 4 tipe antrean · ✅ idempotensi berlapis · ✅ tipe antrean → vocabulary ledger ACC · ✅ 14 test (72 assertion) |
| ⭐ **F3b** | ⭐ **Server kripto `library/v1/*`** (terpisah dari server ticketing) | 🟡 **Sesi 58 — inti kripto SELESAI** | ⭐ Kontrak **terverifikasi dari DEX** (`ApiUtils.initDeriveKey`): `DK = hex(AES_CBC_PKCS5(hex(AES_CBC_PKCS5(MK,MC)),WK)[0..15])`, **IV = 16 byte NOL**, MK/MC/WK = 32 char ASCII hex · ✅ `crypto-service/` terpisah (material kunci sendiri, mode 600, tak pernah di repo) · ✅ gateway 9 endpoint (decrypt → forward → encrypt) · ✅ **parity Java JCE ≡ PHP OpenSSL 4/4** · ✅ phpunit **26 test (74 assertion)** · ✅ **E2E HTTP nyata 12/12** (`tools/e2e_http_test.sh`) · ✅ **Sesi 59 — `/internal/library/v1/*` di server ticketing SELESAI**: 9 endpoint + middleware token internal (fail-closed) · ✅ **24 test (116 assertion)** · ✅ **E2E loop penuh 6/6** (`crypto-service/tools/e2e_full_loop.sh`: APK→crypto→ticketing→DB, saldo DB benar berubah) · ✅ **koreksi 2 kode TicketingCode** (4099 & 1025) · ⭐⭐ **BUG: field wire `_` bukan `data`** (dari `@SerializedName("_")`) · ⭐⭐ **BUG: void-balance meng-credit, harus debit** · ⬜ rotasi kunci · ⬜ audit log crypto service · ⬜ TLS produksi · ⬜ provisioning kunci ke reader · ⬜ rotasi kunci |
| **F4** | Admin panel: 26 screen laporan & akuntansi + master data + import 39 produk | ⬜ | Butuh keputusan Aji: laporan dulu atau multi-outlet/bagi hasil |
| **F5** | Panel operasional lisensi (penerbitan, aktivasi device, event) | ⬜ | Butuh model lisensi final |

### 🟠⭐ FASE F6 — APLIKASI ANDROID (BARU, Sesi 47)
⭐ **Perubahan scope Aji (11 Nov 2026):** APK gate **dan** APK loket **juga dibangun dari nol**.
Previously Opsi A (APK existing dipakai) → sekarang **Opsi B** (client baru).

| # | Task | Status | Verifikasi |
|:-:|:-----|:-------|:-----------|
| F6.0 | ⭐ Toolchain: JDK 17 → Android SDK → Gradle → device uji | 🟡 | JDK 17.0.13 ✅ · Android SDK ✅ (build-tools 34/36, platforms 34/35/36, NDK 28.2) · **Gradle 8.13 ✅** · scaffold 3 modul (`shared`/`gate`/`loket`) + build nyata ⏳ · device uji ⬜ |
| F6.1 | ⭐ **Layer I/O MIFARE** (authenticate/read/write sector 12/13/14) | ✅ **SELESAI (Sesi 55)** | ⭐ **Keputusan Aji Sesi 54 → Opsi C (campuran)**: hardware reader tidak diganti. `CardReader` interface (kita) + `MifareCardSession` (kita) + 1 modul `card-reader-vendor` (satu-satunya terikat vendor). ✅ **14 test** (`MifareCardSessionTest` + `FakeCardReader`) — **tanpa perangkat** |
| F6.2 | ⭐ **Algoritma MAC/CRC value block** — reimplementasi | ✅ | **Sesi 48 (PHP)** + **Sesi 50 (Kotlin)** — CRC-32 zlib, seed=counter, 4 byte LE `vb[12..15]`, 12 byte tercakup · oracle native `0xBB99FF8A` |
| F6.2b | ⭐ **Arsitektur kunci & key ceremony** | ✅ **SELESAI (Sesi 56)** | ⭐ RE `libnative-lib.so`: `setRandom` menyimpan 24 byte seed apa adanya (tanpa PRNG) ⇒ **itu kuncinya**; `getKeyJNI`/`getDataJNI` terpetakan. ⭐ **shared key PER-DEVICE** (tidak pernah travels, tidak plaintext di DB) + **IV deterministik** `SHA-256(key‖label)[0..8]` ⇒ kontrak wire **tetap 5 field**. E2E server→wire→device dekripsi→runtime key ✅ |
| F6.3 | ⭐ **APK gate** — scan QR (inquiry/redeem/exit) + alur gerbang | 🟡 **Sesi 57** | ✅ state machine `GateFlow` murni (7 test) · ✅ repository + ViewModel + UI Compose · ✅ QR scanner CameraX + ML Kit **bundled** (offline) · ✅ config runtime via DataStore + layar provisioning. ⬜ tap kartu di gerbang · ⬜ serial gerbang 9600 · ⬜ mode IN/OUT · ⬜ integrasi reader NFC |
| F6.4 | ⭐ **APK loket** — top-up 2 fase · potong · refund | 🟡 **Sesi 57** | ✅ state machine `LoketFlow` (7 test) — ⭐ **inquiry ≠ kredit** dijaga eksplisit · ✅ repository + ViewModel + UI Compose · ✅ nominal dari server (bukan hardcode). ⬜ aktivasi kartu · ⬜ redeem · ⬜ struk · ⬜ integrasi reader NFC |
| F6.5 | ⭐ **Key ceremony client** di kedua app | ✅ **SELESAI (Sesi 56)** | shared key per-device + IV deterministik · kontrak wire tetap 5 field · E2E server→wire→device dekripsi→runtime key ✅ (PHP + Kotlin) |
| F6.6 | ⭐ **Provisioning shared key ke device** (UI/QR + import hex) | 🟡 | Layar provisioning device SUDAH ada (`DeviceSetupScreen`, field `sharedKeyHex`) — ⬜ alur issuance key dari server ke device belum ada |
| F6.7 | ⭐ Rotasi key ceremony | ⬜ | TODO produksi |
| F6.8 | ⭐ Konfigurasi runtime (tanpa host hardcoded) + heartbeat device | 🟡 | ✅ config runtime via DataStore (baseUrl/mid/tid/token/sn/sharedKey/deviceId) — ⬜ heartbeat & serial gerbang 9600 belum |

---

## ⚠️ 5. Blocker & Kebutuhan Fisik

| # | Kebutuhan | Status |
|:-:|:----------|:--------|
| B1 | ⭐ **Kartu uji** untuk menentukan MAC/CRC | perlu kartu nyata di tablet gate (read-only dulu) |
| B2 | Tablet gate tersambung adb | 🔴 **terputus** — device `p18q_dual_extend` (`00012700202211000010`) tidak terjangkau; butuh reconnect untuk konfirmasi byte-per-byte |
| B3 | Toolchain Android (JDK + SDK + Gradle) | 🟡 **JDK 17.0.13 ✅ sudah ada** di host → Android SDK + Gradle ⬜ |
| B4 | PC gate untuk mode `site` | milik klien, final F3 |
| B5 | ⭐ **Lisensi hardware DECARD** (`dctms.decard.com:40010`) | ⬜ kontrak vendor putus — wajib dikonfirmasi klien |
| B6 | Daftar **58 permission slug** lengkap | ⬜ admin existing mati; **baseline 22 slug** dipakai, sisanya menyusul per modul |
| B7 | ⭐ **Keputusan: kartu existing WAJIB kompatibel atau boleh re-issue?** (Sesi 47) | 🔴 **menunggu Aji** — menentukan apakah F6.2 (MAC/CRC) butuh kartu uji atau bebas desain |
| B8 | ⭐ **Izin pustaka kartu pihak ketiga** (D15) | 🔴 vendor tidak ada → tulis ulang layer I/O MIFARE sendiri |
| B9 | ⭐ **Perangkat uji F6** — tablet gate + tablet loket milik klien | ⬜ untuk uji end-to-end app |

---

## ✅ 6. Definition of Done per Fase

- **F0 selesai**: `migrate:fresh --seed` jalan di DB kosong · test suite hijau · `verify_f0.php` 0 gagal ·
  license guard 3 state teruji · admin panel login bisa.
- **F1 selesai**: 6 endpoint gate replying sesuai kontrak · **kartu sungguhan terbaca & saldo terpotong tepat** ·
  MAC 1 test vector lulus di PHP & Kotlin.

---

## 🔒 7. Aturan Keamanan yang Berlaku

- No secret di source/plan/log — hanya `.env` mode `600` atau file privat mode `600`.
- Password user = bcrypt/argon (`password_hash`), bukan MD5/SHA1/plaintext.
- Parameterized query — `raw_data` QR/kartu = input tak dipercaya.
- GLITCH: `LOCKED` → write/top-up/transaksi/config/login operasional ditolak; **read & export tetap**;
  saldo residual kartu dihormati.

---

*Diperbarui 2026-11-11 · F0.1–F0.9 selesai & terverifikasi · design v2.1 disetujui Aji*
