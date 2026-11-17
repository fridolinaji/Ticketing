# Plan F4 — 26 Screen Laporan & Akuntansi + Master Data

> Turunan dari: `Design-Doc-Ticketing-Wahana.md` (F4, Q15 = **"Ya (YAGNI)"** → mulai dari
> 26 screen laporan + master data) & `PRD-Ticketing-Wahana.md`.
> Sumber fakta existing: `Alur-Admin-Panel-Existing.md` §5.9, `Annex-Teknis-Internal.md` §3–6.
> Tanggal: 17 Nov 2026 · Branch: `docs/superpowers/plans/2026-11-11-rebuild-server-ticketing-wahana`

---

## 0. keputusan scope (tidak perlu ditunggu Aji — sudah terjawab di Design Doc)

| # | Pertanyaan | Jawaban | Sumber |
|:--|:--|:--|:--|
| Q15 | Admin panel: parity 134 route dulu, atau **26 screen laporan + master data**? | ⭐ **Ya (YAGNI)** | Design Doc v1.3 DISETUJUI Aji |
| — | Format respons 26 layar | ⭐ **Kontrak kita sendiri** (panel juga dibangun dari 0) | "untuk semuanya itu kita akan build sendiri" |
| — | Sumber data laporan | ⭐ **Ledger internal** (`card_transactions`, `ticket_usages`, `sales`, `cashier_sessions`, …) | skema ACC 47 tabel |
| — | Aturan bisnis | ⭐ **WAJIB sama dengan existing** (float money, revenue share, akuntansi terpisah) | Annex §6 |

⭐⭐ **Keputusan format (penting):** existing memakai `GET /merchant-api/*` dengan envelope
`{status, resume:{all,start_show,end_show}, data:[...], message}`. ⭐ Kita **tidak** meniru path/
shape itu — kita pakai REST-ish `/api/reports/*` dengan envelope sendiri, karena **panel juga
kita bangun dari nol**. Yang wajib dijaga: ⭐ **angka, definisi, dan aturan akuntansi** identik.

---

## 1. Temuan yang mengubah rencana

| Temuan | Dampak |
|:--|:--|
| ⭐ Tabel master & akuntansi **SUDAH ADA** (47 tabel ACC): `products` `product_categories` `product_sectors` `product_prices` `product_vouchers` `product_stock_configs` `sales` `sale_items` `rental_deposits` `rental_deposit_refunds` `voucher_usages` `cashier_sessions` `cash_banks` `revenue_shares` `members` `memberships` `member_benefits` | ⭐ **F4 tidak butuh kerja schema** — fokus ke data + report + UI |
| ⭐ **Daftar lengkap 39 produk tidak tersedia** di vault maupun corpus DEX (katalog produk berasal dari server existing, bukan hardcoded di APK) | ⭐ Bangun **importer CSV/Excel** (klien export dari sistem lama) + seeder data yang diketahui |
| ⭐ `product_prices.price_type` = harga per musim | ⭐ **CHECK constraint DB (sumber kebenaran)**: `default` / `weekday` / `weekend` / `high_season` / `special` — ⛔ bukan `regular` |
| ⭐ Akuntansi existing dipisah: `sales` · `rental_deposit` · `rental_deposit_refund` · `void_total` · `voucher_amount` · `tax_value` · `service_charge` · `grand_total_with_rental` | ⭐ Kolom turunan wajib ada di response revenue |
| ⭐ `floating-money-report` ada di existing | ⭐ Konsep float bukan karangan — wajib ada di F4 |
| ⭐ 2 entitas terpisah: **produk redeem per wahana** vs **terminal gate per wahana** | ⭐ Kalau digabung, laporan salah → model `product_type` + `kode_gate` harus memisahkan |

---

## 2. Peta 26 layar (dari `Alur-Admin-Panel-Existing.md` §5.9)

### Dashboard (8)
`get-dashboard` · `get-dashboard-operator` · `get-visitor-graph` · `get-visitor-graph-operator`
`get-transaction-graph` · `get-ticket-graph` · `get-ticket-merchant` · `get-ticket-merchant-operator`

### Laporan (20)
`revenue-report` · `outlet-revenue-report` · `product-report` · `terminal-report`
`card-balance-report` · `card-session-report` · `card-transaction-report`
`cashier-report` · `daily-cashier-report` · `daily-sales-report`
`floating-money-report` · `non-cash-payment-report`
`operator-product-report` · `payout-report` · `redeem-revenue-report`
`rental-deposit-refund-report` · `revenue-share-report`
`terminal-card-report` · `ticket-report` · `topup-refund-report`
`void-report` · `void-card-transaction-report`

### Export (2)
`product-report-ratio` · `get-export-transactions`

---

## 3. Fase kerja (TDD: red → green → refactor)

### F4.1 — Master data & import produk ⭐ ✅ SELESAI (17 Nov 2026)
- [x] `ProductCatalogSeeder` — 6 kategori existing (Bundle, Wahana, Wahana Tambahan, Event, Deposit, Ticket) + contoh produk + harga musim
- [x] `ProductImportService` — baca CSV (`str_getcsv`, BOM dibuang), validasi, dry-run, upsert idempoten
- [x] `ProductImportController` — `POST /admin/products/import` (multipart, `?dry_run=1`), `GET /admin/products/import-template`
      ⭐ Path mengikuti konvensi panel admin (bukan `/api/*` seperti initially direncanakan)
- [x] **Halaman UI import** — `GET /admin/products/import` (Blade, tombol Dry-Run + Import, hasil per-baris)
      ⭐ Sidebar menu "Produk" → halaman import
- [x] **Angka uang = integer rupiah**; `price_type` dipetakan ke `product_prices.price_type`
- [x] `product_sectors` (kode_gate + quota_number) ikut ter-import — kuota master per wahana
- [x] Test: golden CSV valid, baris invalid ditolak per-baris, import idempoten, dry-run tidak writes
- [x] **Verifikasi HTTP nyata** — `backend/tools/e2e_product_import.sh` (login → template → dry-run → import → cek DB → poison test → cleanup)

⭐ **Temuan penting saat F4.1:**
1. ⭐ **`product_sectors` UNIQUE `(merchant_id, kode_gate)`** ⇒ **1 kode_gate = 1 wahana per merchant**
   (cocok Annex: "produk redeem per wahana" vs "terminal gate per wahana" terpisah).
   Upsert sektor harus by `kode_gate`, **bukan** by `product_id` — kalau by product_id kena unique violation.
2. ⭐ **CHECK violation di PostgreSQL membatalkan SELURUH transaksi** ⇒ import jadi "racun"
   (1 baris salah → semua baris berikutnya ikut gagal). Solusi: **savepoint per baris** +
   **validasi vocabulary sebelum tulis**.
3. ⭐ **Pemisah ribuan gaya Indonesia** (`10.000` = 10000) vs **desimal** (`10000.50` = pecahan, ditolak)
   — aturan: titik dianggap ribuan HANYA kalau pola `\d{1,3}(\.\d{3})+`.
4. ⭐ **Kategori baru (custom)** tidak ada di vocabulary `product_type` ⇒ fallback `'ticket'`.
   Kategori dibuat **di dalam** transaksi baris ⇒ ikut rollback kalau baris gagal.
5. ⭐ Money = integer rupiah, `product_prices.price` integer; tidak ada float di jalur ini.
6. ⭐⭐ **ISOLASI DB E2E — jebakan Laravel yang costing tinggi:**
   - ⭐ Laravel memuat **SATU** file env (bukan merge). `.env.testing` yang dibuat
     manual berisi sedikit key → 43 key hilang (termasuk `APP_KEY`) → app 500
     *"No application encryption key"*. Solusi: `.env.testing` = **salinan LENGKAP**
     `.env`, hanya `DB_DATABASE` → `ticketing_test` (generator `backend/tools/make_env_testing.sh`).
   - ⭐ Laravel pakai `Dotenv::create` (= **MUTABLE**) → nilai `.env` **SELALU**
     menimpa env var shell. Jadi `export DB_DATABASE=...` **diabaikan** oleh artisan.
     WAJIB pakai `--env=testing` (artisan) / `APP_ENV=testing` (web server).
   - ⭐ `artisan serve` me-respawn `php -S` dengan `$_ENV` hasil load `.env`
     → server memakai DB **development**. Solusi: jalankan `php -S` **langsung**
     dari `cwd=public/` dengan router resmi Laravel
     (`vendor/laravel/framework/src/Illuminate/Foundation/resources/server.php`).
   - ⭐ **Server basi yang masih memegang port** membuat `php -S` baru gagal bind
     tanpa error → `curl` menyambung ke server lama (DB development).
     Solusi: port acak + **guard PID listener** + hard guard "0 baris E2E di DB dev".
   - ⭐⭐ **HARD RULE:** E2E WAJIB punya guard keras — kalau baris test mendarat
     di DB development, script harus **GAGAL keras**, bukan lolos diam-diam.

⭐ **Status F4.1 (17 Nov 2026):**
- Backend suite: **197 lulus (761 assertion)** · verifier **48/48** · E2E HTTP **15/15**
- Halaman UI import Blade + sidebar sudah ada · frontend build sukses

---

### F4.2 — Report engine + Dashboard (8)
- [ ] `ReportContext` (merchant, range tanggal WIB, terminal/outlet filter, pagination)
- [ ] `ReportService` — helper agregasi (sum, count, group-by tanggal) di atas query builder, **WIB** (`Asia/Jakarta`)
- [ ] `DashboardController` — 8 endpoint
- [ ] Bentuk response: `{data, meta:{from,to,timezone,total,page,per_page}, summary:{...}}`
- [ ] Test: agregasi benar untuk fixtureKnown, filter tanggal WIB (tepuk tengah malam), filter terminal

### F4.3 — Laporan pendapatan (4)
- [ ] `revenue-report` (akuntansi terpisah: sales + rental + refund + void + voucher + tax + service charge → `grand_total_with_rental`)
- [ ] `outlet-revenue-report` (per outlet + revenue share)
- [ ] `product-report` (pendapatan per produk/wahana + rasio)
- [ ] `terminal-report` (per terminal)

### F4.4 — Laporan kartu (3)
- [ ] `card-balance-report` (saldo kartu: topup/deduct/refund/void)
- [ ] `card-session-report` (sesi kartu)
- [ ] `card-transaction-report` (mutasi kartu per tipe)

### F4.5 — Laporan kasir & uang (5)
- [ ] `cashier-report` · `daily-cashier-report` · `daily-sales-report`
- [ ] `floating-money-report` ⭐ (saldo mengambang — bayar tapi belum terpakai)
- [ ] `non-cash-payment-report` (QRIS/debit/e-wallet)

### F4.6 — Laporan lain + export (6)
- [ ] `operator-product-report` · `payout-report` · `redeem-revenue-report`
- [ ] `rental-deposit-refund-report` · `revenue-share-report` · `terminal-card-report`
- [ ] `ticket-report` · `topup-refund-report` · `void-report` · `void-card-transaction-report`
- [ ] `product-report-ratio` · `get-export-transactions` (CSV streaming)

### F4.7 — UI admin (26 screen)
- [ ] Shell + navigasi (sidebar per permission)
- [ ] 8 dashboard widget
- [ ] 20 halaman laporan (filter tanggal/terminal/outlet, paginasi, export)
- [ ] Halaman import produk

---

## 4. Aturan yang tidak boleh dilanggar (dari hard rule project)

1. ⭐ **Uang = integer rupiah** (minor unit / DECIMAL fixed) — JANGAN float
2. ⭐ **Timezone WIB** di app layer DAN DB layer
3. ⭐ **Tidak ada dummy data di DB asli** — import & test lewat `ticketing_test`
4. ⭐ **Bersihkan data test** setelah verifikasi
5. ⭐ **Parameterized query** — tidak boleh SQL concatenation dari input
6. ⭐ **Permission-gated** — laporan ikut RBAC yang sudah ada (44 permission)
7. ⭐ **Hanya baca** — laporan TIDAK boleh mutate ledger

---

## 5. Definition of Done per fase
- [ ] Test otomatis hijau (jumlah & assertion tercatat)
- [ ] Verifikasi **HTTP nyata** (curl ke route, cek isi respons) — bukan hanya inspeksi statis
- [ ] Angka pada laporan dicek ulang terhadap fixture yang dihitung manual
- [ ] Tidak ada data test tersisa di DB
- [ ] Update PRD + plan + vault (`Discussion-Log.md`, `Index.md`)
- [ ] Commit

---

## 6. Di luar scope F4 (tidak boleh masuk)
- ❌ E2E perangkat fisik (kartu/tablet/gate asli) → setelah F5
- ❌ Integrasi reader NFC (butuh SDK vendor)
- ❌ Rotasi key ceremony (F6.7)
- ❌ Parity 134 route admin (Q15 = YAGNI, fokus 26 laporan dulu)
