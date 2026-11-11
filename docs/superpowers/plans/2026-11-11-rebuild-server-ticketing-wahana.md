# Rebuild Server Ticketing Wahana — Implementation Plan (F0 → F1)

> **For Hermes:** Use `subagent-driven-development` skill to implement this plan task-by-task.
> **Owner:** Hermes (profile `ticketing`) · **Client:** Ecopark / external client
> **Source of truth dokumen:** `D:\Obsidian-Hermes\Projects\Ticketing Wahana\` (Obsidian)

**Goal:** Membangun sistem ticketing wahana dari nol — backend API + admin panel + app Android gate/loket — dengan **flow identik** sistem existing, dan **seluruh kode baru**.

**Architecture:** Satu monorepo dengan 3 paket: `backend/` (Laravel 11 + PostgreSQL, serves API + admin panel web), `device-apps/` (Kotlin native Android untuk gate & loket), `tools/` (card-engine spec & oracle harness). Satu codebase backend di-deploy **dua kali**: mode `cloud` (kantor pusat) dan mode `site` (PC gate, server lokal). Device existing dipakai **sebagai hardware**; aplikasinya kita bangun sendiri.

**Tech Stack:** Laravel 11 · PHP 8.5 · PostgreSQL 18 · Blade + Alpine + Tailwind (admin web) · Kotlin + Android SDK (device app) · Pest/PHPUnit (test)

---

## 💡 1. Konsep

| | Sebelum (existing) | Sesudah (rebuild) |
|:--|:--|:--|
| Backend | Strapi v4 di vendor (source hilang) | ⭐ **Laravel 11 baru** (mode cloud + mode site) |
| Admin panel | Flutter Web bundle vendor | ⭐ **Panel web baru** (modul laporan & akuntansi + master data, 26 screen laporan) |
| App gate | `co.id.mdd.gatep18q` vendor | ⭐ **App Kotlin baru** (reader SPI on-board, alur QR, kartu) |
| App loket | `com.mdd.dolan_tablet` vendor | ⭐ **App Kotlin baru** (POS, top-up 2 fase, tulis kartu) |
| Kartu | Value block custom + MAC proprietary | ⭐ **Format & algoritma SAMA persis** (kartu lama + saldo lama harus terbaca) |
| Lisensi | Lisensi hardware DECARD (vendor) | ⭐ **Lisensi durasi bulanan milik kita**, 3 state, tanpa kuota |

⭐ **Yang direuse HANYA flow & spesifikasi** — nol baris kode vendor.

---

## 🎯 2. Sebelum vs Sesudah — Alur Gate (salah satu contoh)

| Tahap | Existing | Rebuild (kita) |
|:--|:--|:--|
| 1. Gate scan QR tiket | `ticketInquiry` | sama → `POST /dolan/v1/ticket/inquiry` |
| 2. Validasi | `expired_at` → 601; `redeemed_at` → 602 | sama, di API + UI error |
| 3. Redeem | set `redeemed_at` | sama |
| 4. Tap kartu | baca value block 12/13/14, validasi MAC | ⭐ sama persis, engine kartu kita |
| 5. Potong saldo | `balance - price`, `atc+1`, `counter=(c+1)%6` | sama |
| 6. Tulis kartu | blok 12 & 13 + blok 14 audit trail | sama |
| 7. Push | `POST /gate/transaction` (`raw_data` = hex blok) | sama |

---

## 🗃️ 3. Database

⭐ **Skema 47 tabel / 9 modul sudah di-ACC** (`Skema-Database.md`, 69/69 statement valid).
Plan ini **tidak mengubah skema** — hanya mengimplementasikannya.

| Modul | Tabel inti | Fase |
|:--|:--|:--|
| core | `tenants`, `users`, `roles`, `permissions`, `role_permissions` | F0 |
| master | `products`, `product_sectors`, `terminals`, `outlets`, `payment_methods` | F0 |
| prepaid | `cards`, `card_balances` (cache), `topups`, `topup_approvals` | F1/F2 |
| ticketing | `tickets`, `ticket_usages`, `card_sessions` | F1 |
| gate | `gate_events`, `gate_redeems`, `gate_devices` | F1 |
| accounting | `sales`, `sale_items`, `floatings`, `cash_shifts`, `journals` | F4 |
| licensing | `licenses`, `license_events`, `device_activations` | F0/F5 |
| sync | `sync_cursors`, `sync_queues` | F3 |

**Seed minimum (F0):**
- 1 tenant = 1 site (Ec opark), 1 outlet (`TKL Ecopark`, kota `Magelang`)
- role `admin` + permission `*`
- 1 license `AKTIF`, `not_after` = +30 hari (durasi bulanan, tanpa kuota)

---

## 🖥️ 4. Tampilan — Admin Panel v1 (modul laporan & master data)

```
┌──────────────────────────────────────────────────────────────────────────┐
│ TICKETING WAHANA            [Site: Ecopark ▾]        [👤 Admin] [🔒 Lisensi] │
├───────────────┬──────────────────────────────────────────────────────────┤
│ 📊 LAPORAN    │  PENDAPATAN PER WAHANA        [Hari▾] [Wahana▾] [Cetak]  │
│  ├ Pendapatan │  ┌────────────┬──────────┬──────────┬───────────┐        │
│  ├ Transaksi  │  │ Wahana     │ Tiket    │ Pendapatan│ Share     │        │
│  ├ Floating   │  ├────────────┼──────────┼──────────┼───────────┤        │
│  └ Kartu      │  │ Wahana A   │ 128      │ 1.280.000 │ 42%       │        │
│ 🗂 MASTER DATA │  │ Wahana B   │  96      │   960.000 │ 31%       │        │
│  ├ Produk     │  │ Wahana C   │  41      │   410.000 │ 14%       │        │
│  ├ Wahana     │  └────────────┴──────────┴──────────┴───────────┘        │
│  ├ Terminal   │                                                           │
│  └ Gate       │  ⚠️ Server lokal: OFFLINE   ⏱ lisensi: 23 hari tersisa   │
├───────────────┴──────────────────────────────────────────────────────────┤
│ 🔄 Sync terakhir 11 Nov 09:40  ·  Antrean: 0  ·  Device: 2 online / 3     │
└──────────────────────────────────────────────────────────────────────────┘
```

---

## 📂 5. File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | `backend/` | **Create** — Laravel 11 skeleton |
| 2 | `backend/database/migrations/*` | **Create** — 47 tabel (dari `Skema-Database.md`) |
| 3 | `backend/database/seeders/*` | **Create** — tenant, role, lisensi, produk |
| 4 | `backend/app/Http/Controllers/Api/Gate/*` | **Create** — inquiry/redeem/exit/sync/transaction |
| 5 | `backend/app/Services/License/*` | **Create** — guard 3 state |
| 6 | `backend/app/Http/Controllers/Admin/Report/*` | **Create** — 26 screen laporan (F4) |
| 7 | `backend/resources/views/admin/*` | **Create** — shell admin panel |
| 8 | `device-apps/gate/` | **Create** — Android Kotlin app gate |
| 9 | `device-apps/loket/` | **Create** — Android Kotlin app loket |
| 10 | `tools/card-engine/` | **Create** — spesifikasi + implementasi engine kartu (MAC/CRC, value block) |
| 11 | `tools/oracle/` | **Create** — harness panggil native vendor di tablet (adb) sebagai oracle |
| 12 | `docs/superpowers/plans/` | **Create** — plan ini + plan per fase |

---

## 📋 6. Urutan Eksekusi

### 🟢 FASE F0 — FONDASI (target: 1 sesi)
| # | Task | Verifikasi |
|:-:|:-----|:-----------|
| F0.1 | Init monorepo + git + `.gitignore` + README | `git log` ada |
| F0.2 | Install `php-pgsql` + PostgreSQL 18 (root via `wsl.exe -u root`) | `php -m \| grep pgsql`, `pg_isready` |
| F0.3 | Buat Laravel 11 di `backend/` | `php artisan --version` |
| F0.4 | `.env` + `config/{cloud,site}.php` (mode deployment) | `php artisan config:show` |
| F0.5 | ⭐ **Card engine spec** (nilai & algoritma) → `tools/card-engine/SPEC.md` | file ada, semua claim terverifikasi |
| F0.6 | Migration 47 tabel | `php artisan migrate:fresh` sukses di DB kosong |
| F0.7 | Seeder (tenant, role, lisensi AKTIF, produk) | `php artisan db:seed` + query cek |
| F0.8 | Auth + RBAC (roles, 58 permission slug) | test suite hijau |
| F0.9 | License guard service + 3 state | unit test 3 state |
| F0.10 | Skeleton admin panel (shell + login + dashboard) | halaman 200 |

### 🔴 FASE F1 — API GATE + CARD ENGINE (target: 2–3 sesi)
| # | Task | Verifikasi |
|:-:|:-----|:-----------|
| F1.1 | ⭐ **Oracle harness** — panggil native vendor di tablet via adb (baca-saja) | output oracle tercatat |
| F1.2 | ⭐ **Tentukan algoritma MAC/CRC** dari pasangan (data, MAC) asli | 1 test vector lulus |
| F1.3 | ⭐ **Tentukan key ceremony** (`debug_response` → MASTER→WORKING) | oracle & server konsisten |
| F1.4 | Card engine: read/write value block + MAC (Kotlin + PHP mirror) | test vector lulus di 2 bahasa |
| F1.5 | `POST /dolan/v1/ticket/inquiry` | curl + test |
| F1.6 | `POST /dolan/v1/ticket/redeem` + proteksi scan ganda | 602 pada redeem kedua |
| F1.7 | `POST /dolan/v1/ticket/exit` | curl + test |
| F1.8 | `POST /dolan/v1/gate/sync` | curl + test |
| F1.9 | `POST /dolan/v1/key-ceremony` | curl + test |
| F1.10 | `POST /gate/transaction` (+ `raw_data`) | curl + test |
| F1.11 | App gate Kotlin: shell + reader SPI + scan QR | APK build + install ke tablet |
| F1.12 | App gate: alur inquiry→redeem→exit end-to-end | **gate sungguhan** lolos |
| F1.13 | App gate: tap kartu → baca → potong → tulis → push | kartu uji, saldo berubah benar |

---

## ⚠️ 7. Blocker & Kebutuhan Fisik

| # | Kebutuhan | Status |
|:-:|:----------|:--------|
| B1 | ⭐ **Kartu uji** (1 kartu, boleh kartu pelanggan tapi read-only dulu) untuk menentukan MAC | perlu Aji meletakkan kartu di tablet gate |
| B2 | **Tablet gate** tersambung adb | ✅ sudah (`00012700202211000010`) |
| B3 | Toolchain Android (JDK + SDK + Gradle) untuk build APK | belum terpasang — perlu install |
| B4 | PC gate untuk mode `site` (deploy server lokal) | milik klien, final di Fase F3 |

---

## ✅ 8. Definition of Done per Fase

- **F0 selesai**: `migrate:fresh --seed` jalan di DB kosong; test suite hijau; admin panel login bisa; license guard 3 state teruji.
- **F1 selesai**: 6 endpoint gate replying sesuai kontrak; **kartu sungguhan terbaca & saldo terpotong tepat**; MAC 1 test vector lulus di PHP & Kotlin.

---

*Draf 11 Nov 2026 · menunggu eksekusi · design v2.1 disetujui Aji (stack: Laravel 11 + PostgreSQL + Kotlin)*
