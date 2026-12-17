# Plan — Arsitektur Kartu Server-Side, Saldo per-Gate

> **STATUS: DISETUJUI Aji (16 Des 2026) — Fase 0–2 selesai; Fase 3 terverifikasi; Fase 4 berikutnya. Belum dideploy.**
> Keputusan D1–D7 + aturan R1–R2 sudah dikunci Aji. Plan ini menggantikan
> Fase 2 (native deduct) pada `Plan-Fungsi-Deduct-Gate-2026-12-16.md`.
> Hasil tiap fase dan batas yang belum selesai dicatat di §8; jangan deploy
> sebelum seluruh writer dan reader ter-scope per `kode_gate`.

**Tanggal:** 16 Des 2026 · **Sesi:** 78 · **Milik:** Hermes · **Untuk:** Aji
**Baseline Fase 0 (terukur):** `Baseline-Fase-0-Arsitektur-Kartu-Per-Gate-2026-12-16.md`
— backend **630 passed / 2451 assertion / 0 fail** · device **1144 tests / 0 fail** · census DB 14 tabel.
**Source of truth:** plan ini (Obsidian) + mirror repo
`ticketing-wahana/docs/superpowers/plans/2026-12-16-arsitektur-kartu-per-gate.md`

---

## 0. Ringkasan Eksekutif

**Kartu jadi token UID.** Saldo otoritatif pindah ke ledger server lokal,
**di-scope per `kode_gate`**. Satu kartu punya **satu bucket rupiah per gate**:
kredit di Loket Wahana X hanya bisa dipakai di Gate Wahana X.

**Bukan proyek baru.** `CardLedger` + `CardGateService` (F8.4) sudah embody
atomicity, lock, idempotency, inquiry→deduct→buka palang→rollback, dan sudah
E2E terbukti di browser. Plan ini **menyalakan kembali jalur `kodeGate` yang
sudah tersambung** (`LibraryCardService` sudah mengirim `kodeGate` ke ledger,
tapi `CardLedger` mengabaikannya saat hitung saldo) dan **memindahkan** fight
MIFARE (`dc_write_hex` → `FFFF` di semua kartu) keluar dari critical path.

---

## 1. Keputusan Terkunci (Aji, 16 Des 2026)

| # | Keputusan | Nilai |
|:--|:--|:--|
| **D1** | Unit saldo per gate | **Rupiah** (integer exact). Bukan counter kuota ride. Kuota = turunan `floor(saldo_bucket / harga_gate)`. |
| **D2** | Struktur tabel | **Tabel baru** `card_gate_balances` (additive). `card_balances` PK `card_id` tidak diubah. |
| **D3** | `cards.balance_cached` | **Agregat display** (sum semua bucket). DILARANG dipakai untuk otorisasi saldo. |
| **D4** | `kode_gate` kosong saat sync offline | **Tolak/quarantine**, jangan default. Salah default = saldo masuk bucket salah = uang hilang. |
| **D5** | Backfill saldo lama | Atribusi otomatis via `terminal_id` → `gate_sectors` → `kode_gate`. Sisa yang tak bisa diatribusi → **alokasi manual**, jangan ditebak. |
| **D6** | Harga per musim (`price_type`) | Fase ini **hanya** `price_type='default'`. Season pricing = task terpisah + **blokir go-live** bila klien mau high_season aktif bersamaan. |
| **D7** | Native deduct / offline | **Dump dari plan inti.** `mddTicketingDeductJNI` tidak wajib; native cukup READ untuk seed. |
| **R1** | 1 wahana → 1 `kode_gate` | **DILARANG.** `product_sectors` mengizinkan (`UNIQUE (product_id, kode_gate)`), tapi bikin 2 bucket → saldo "hilang". Ditegakkan di layer admin, tanpa ubah DDL. |
| **R2** | 1 terminal GATE → 1 `kode_gate` | **DILARANG.** Terminal gate yang melayani >1 wahana bikin fee ambigu (`->first()` diam-diam ambil satu). Multi-wahana tetap boleh di loket & paket. |

---

## 2. Bukti (PROVEN — dari kode, tidak asumsi)

### 2.1 Ledger server-side sudah ada & teruji
| Fakta | Sumber |
|:--|:--|
| **Baseline Fase 0 (sebelum Fase 3):** `mutate()` mengunci baris kartu dan menulis `card_transactions` + `card_balances` + `cards.balance_cached` + `card_histories`; rupiah integer; `idempotency_key` UNIQUE per merchant | `Baseline-Fase-0-Arsitektur-Kartu-Per-Gate-2026-12-16.md` |
| **Fase 3:** mutasi bergate mengunci bucket `(card_id, kode_gate)`, meng-scope idempotency per gate, menjaga agregat display, dan menolak mutasi tanpa gate setelah bucket per-gate terbentuk | `backend/app/Services/Prepaid/CardLedger.php` |
| Ordo inquiry → deduct → buka palang → rollback; docblock: *"sumber kebenaran saldo adalah ledger server, bukan value block MIFARE"* | `backend/app/Services/Card/CardGateService.php:1-60` |
| Endpoint web + bridge ada: `/card/register`, `/card/topup/inquiry`, `/card/topup/confirm`, `/card/deduct`; bridge `/card/read`, `/card/topup`, `/card/deduct` | `backend/routes/web.php:90-92,117` · `device-apps/bridge/.../BridgeRoutes.kt:52,94,147` |
| E2E browser: registrasi → top-up 2 fase → gate potong+buka → saldo kurang → rollback ✅ data uji dibersihkan | `Index.md` / `Hasil-F8-4` |

### 2.2 `kodeGate` sudah tersambung di service layer
`LibraryCardService` **sudah mengirim** `kodeGate:` ke ledger pada `topupTickets` & `redeemTicket`
(`backend/app/Services/Library/LibraryCardService.php:100-180`, `296-366`).
Pada baseline Fase 0 ledger mengabaikannya; **Fase 3 kini memakai bucket tersebut**.
Reader dan writer lain (`TopupService`, `CardGateService`, sinkronisasi, dan respons saldo)
masih harus disambungkan pada Fase 4/7 sebelum layak dipakai end-to-end.

### 2.3 Skema per-gate sudah ada di DB
| Bukti | Sumber |
|:--|:--|
| `card_transactions.kode_gate INTEGER` — nullable, **semua row existing NULL** | `0001_01_01_000004_create_card.php:81` · `tools/live_schema.sql` |
| `topup_amount_items` — `kode_gate INTEGER NOT NULL`, `amount BIGINT`, `quota_after`, `product_sector_id`. **0 baris, 0 writer di seluruh app** | `0001_01_01_000005_create_topup_refund.php` |
| `product_sectors` — `kode_gate INTEGER NOT NULL`, `quota_number` (kuota master), `UNIQUE (merchant_id, kode_gate)`, `UNIQUE (product_id, kode_gate)` | `0001_01_01_000002_create_master_product.php:48-60` |
| `gate_sectors` — `terminal_id → product_sector_id`, `UNIQUE (terminal_id, product_sector_id)`, **tanpa** unique di `product_sector_id` → **1 wahana bisa punya BANYAK terminal** | `0001_01_01_000003_create_terminal.php:55-63` |
| `card_balances` — `PRIMARY KEY (card_id)`, 1 row/kartu = global | `0001_01_01_000004_create_card.php:47` |
| `cards.balance_cached` + komentar *"KARTU = SUMBER KEBENARAN SALDO. Kolom di bawah hanya CACHE."* | `0001_01_01_000004_create_card.php:47` (blok `cards`) |
| `product_prices.price_type` CHECK `('default','weekday','weekend','high_season','special')` + `effective_from/to`, `UNIQUE (product_id, price_type, effective_from)` | `0001_01_01_000002_create_master_product.php:62-73` |
| `card_sessions.gate_id` — kolom gate sudah ada | `0001_01_01_000004_create_card.php` |

### 2.4 Yang struggle HANYA karena saldo di kartu
`dc_write_hex` → **`FFFF` di SEMUA kartu** · top-up native `0x9000` ×2 ✅ ·
`mddTicketingDeductJNI` ter-wrap tapi **tak pernah dipanggil produksi** ·
triple kunci `MASTER/WORKING/MAC` belum ada di server · `GateFeeCache.save()` **nol call-site** ·
antrean offline **hanya `Log.w`**.
→ `Plan-Fungsi-Deduct-Gate-2026-12-16.md` Fase 0 + Amendemen 1/2.

### 2.5 Gate existing di lapangan sudah client-server
Tablet gate DECARD, IP statis `192.168.2.165/24`, gateway `192.168.2.1`,
server lokal `192.168.2.50`; `eth0` = `NO-CARRIER` (**kabel LAN belum tersambung**).
Gate APK vendor punya `baseUrl http://192.168.7.8:49190` + 6 endpoint `dolan/v1/*`
termasuk **`gate/transaction`** (push `CardTransaction`).
→ `Recon-Tablet-Gate-Existing.md` §2 & §4 · `Kontrak-Device.md`.

### 2.6 Negative findings (tidak ada kode yang melakukan ini)
| Temuan | Bukti |
|:--|:--|
| **Tidak ada writer `gate_sectors`** — hanya 2 reader: `AdminTerminalController.php:53` (display), `CardGateService.php:299` (baca) | grep seluruh `backend/app` |
| **Tidak ada writer `topup_amount_items`** — tabel master, 0 baris | grep seluruh `backend/app` |
| **`Card::balances()` menunjuk `CardBalance::class` yang filenya tidak ada** di `app/Models/` | `backend/app/Models/Card.php` + `ls app/Models/` |
| **`feeForTerminal()` mengabaikan `price_type`** — `orderByDesc(effective_from)->first()` | `CardGateService.php` |
| **`feeForTerminal()` & `GateController::sync()` ambil gate_sector PERTAMA** (`->orderBy('id')->first()` / `$products->first()`) → fee ambigu saat 1 terminal >1 wahana | `CardGateService.php` · `GateController.php:39-56` |
| **`CardMode.kt` tidak ada** (asumsi lama keliru) | `find device-apps -name 'CardMode*.kt'` → kosong |

---

## 3. 💡 Konsep

### 3.1 Dua dimensi, dua sumber
| Dimensi | Arti | Sumber kebenaran | Perilaku di plan ini |
|:--|:--|:--|:--|
| **Saldo (money)** | rupiah, untuk bayar | value block → **ledger server** | **Bucket per `(card_id, kode_gate)`** |
| **Kuota (ride count)** | sisa jatah main per wahana | master di server (`GateName.quantity`) | master tetap master; "sisa kuota" = **turunan** `floor(saldo_bucket / harga_gate)` |

**Tidak ada dua tabel saldo.** Satu ledger rupiah per gate. Kuota tidak jadi counter kedua
→ Hard Rule 15 (uang = integer exact) tetap aman.

### 3.2 Invarian yang dikunci
> Gate memotong saldo **`kode_gate` yang sama**, bukan saldo global.
> (`Fitur-dan-Alur-Bisnis-Client.md:150` + koreksi 7 Nov 2026:
> *"kuota master per wahana ada di server; kartu menyimpan sisanya"*)

### 3.3 Alur target
```
[Loket Wahana X]  top-up 2 fase (server confirm)  → credit bucket (card, kode_gate=X)
        ↓
[Gate Wahana X]    inquiry → cek bucket X ≥ fee(X) → deduct bucket X → buka palang
        ↓
[Gate Wahana Y]    tap kartu yang sama → bucket Y ≠ bucket X → INSUFFICIENT (ditolak)
```
**Bucket key = `kode_gate`, bukan `terminal_id`.** 1 wahana dengan 3 gate fisik
(3 terminal → 1 `product_sector`) = **1 bucket** ⇒ top-up di Loket Wahana X bisa
dipakai tap di gate mana pun milik Wahana X.

### 3.4 Batas-yang-tidak-dil-cross
- Bucket X **tidak** bisa dipakai di gate Y (sesuai invarian).
- Bucket X **tidak** dipakai untuk top-up di loket Y.
- Saldo global = **agregat display** saja (D3), banned untuk otorisasi.

---

## 4. 🎯 Sebelum vs Sesudah

| Aspek | Sebelum | Sesudah |
|:--|:--|:--|
| Sumber saldo | `card_balances` 1 row/kartu (global) + `cards.balance_cached` | **`card_gate_balances` `(card_id, kode_gate)` = otoritatif** |
| Scope saldo | Global — top-up Loket 1 bisa tap Gate 7 | Isolasi per gate |
| `card_transactions.kode_gate` | Kolom ada, **semua NULL** | **Selalu terisi** (topup & deduct) |
| Balance calc | `prev` dari transaksi **terakhir overall** | `prev` dari bucket `(card_id, kode_gate)` di bawah `lockForUpdate` |
| `topup_amount_items` | Tabel ada, 0 baris, 0 writer | **Writer dipakai** — catat credit per gate |
| Mapping terminal→wahana | `gate_sectors` 0 writer | **Punya writer admin** (Fase 5) |
| `cards.balance_cached` | Saldo global | **Agregat display** (D3) |
| `card_balances` | Saldo global | **Agregat display** (sama seperti `balance_cached`) |
| Laporan "pendapatan per wahana" | = penjualan di loket wahana | = **penjualan + terpakai**, grouped `kode_gate` |
| `SyncBatchService` | Tulis saldo global | Tulis bucket per gate; `kode_gate` kosong → **ditolak** (D4) |
| `LibraryCardService` | Kirim `kodeGate`, ledger abaikan | **Dihormati** (sambungan yang sudah ada) |
| `Card::balances()` | Menunjuk class tidak ada → **fatal bila dipanggil** | **Diperbaiki** (Fase 3) |
| Gate offline | `NO-CARRIER` | Butuh LAN — **Fase 9 terpisah**, di luar plan inti |

---

## 5. 🗃️ Database

**Strategi: ADDITIVE.** Tabel & kolom baru. Tidak ada perubahan PK tabel existing
→ rollback = drop objek baru, data lama utuh.

### 5.1 Migration baru

**File:** `backend/database/migrations/2026_12_16_000001_create_card_gate_balances.php`
(nomor berikutnya setelah `2026_11_24_000001_widen_device_secret_column.php`)

```sql
CREATE TABLE card_gate_balances (
    id            BIGSERIAL PRIMARY KEY,
    merchant_id   BIGINT NOT NULL REFERENCES merchants(id) ON DELETE CASCADE,
    card_id       BIGINT NOT NULL REFERENCES cards(id) ON DELETE CASCADE,
    kode_gate     INTEGER NOT NULL,             -- scope bucket; 0 = belum dialokasikan
    prev_balance  BIGINT NOT NULL DEFAULT 0,     -- rupiah, integer exact
    last_balance  BIGINT NOT NULL DEFAULT 0,     -- rupiah, integer exact
    diff          BIGINT NOT NULL DEFAULT 0,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (card_id, kode_gate)
);
CREATE INDEX ix_card_gate_bal_card ON card_gate_balances (card_id, kode_gate);
```

**`kode_gate = 0` = "belum dialokasikan"** — dipakai hanya untuk row hasil backfill yang
tidak bisa diatribusi (D5). Bucket 0 **tidak boleh** dipakai untuk deduct di gate mana pun.

### 5.2 Relasi ke tabel existing (tanpa mengubah DDL-nya)

| Tabel | Perubahan | Alasan |
|:--|:--|:--|
| `card_transactions` | **DDL tak berubah.** `kode_gate` (sudah ada) diisi writer | Kolom sudah ada di migration **dan** `tools/live_schema.sql` → kontrak vendor preserved |
| `cards.balance_cached` | Semantik → **agregat display**. Kolom tak berubah | Semua reader existing (report, card-validation, 3 fixture test) jalan tanpa edit |
| `card_balances` | Tetap ada; writer lama **dialihkan** jadi agregat sum | Reader existing aman; tabel tak dibongkar |
| `topup_amount_items` | **Writer baru** — isi `kode_gate`, `amount`, `quota_after`, `product_sector_id` | Tabel sudah ada di schema + live schema; tinggal diisi |
| `topup_intents` | **Kolom baru `kode_gate INTEGER`** (nullable) | Top-up 2 fase: `kode_gate` diikat saat **inquiry**, divalidasi ulang saat **confirm** |
| `card_histories` | Tidak diubah | Audit trail global, bukan ledger per-gate |
| `card_sessions` | Tidak diubah | `gate_id` sudah ada |

### 5.3 Yang TIDAK diubah
`cards` · `product_sectors` · `product_prices` · `products` · `terminals` ·
`terminal_types` · `gate_sectors` · `topup_transactions` · device contract `dolan/v1/*`.

### 5.4 Backfill (Fase 6 — butuh backup, JAUH dari fase lain)
1. Backup DB → **verifikasi file ada & tidak kosong** (Hard Rule 12).
2. Iterasi `card_transactions` lama yang `kode_gate IS NULL`:
   - resolve `terminal_id` → `gate_sectors` → `product_sectors.kode_gate` → **atribusi**
   - tidak resolve → **bucket 0** + masuk daftar "perlu alokasi manual"
3. Tulis `card_transactions.kode_gate` hasil atribusi (nullable → nullable, aman).
4. Bangun `card_gate_balances` dari agregasi transaksi per `(card_id, kode_gate)`.
5. `cards.balance_cached` & `card_balances` ← sum bucket.
6. **Selisih rupiah = 0** atau plan dianggap gagal.

---

## 6. 🖥️ Tampilan

| Layar | Perubahan |
|:--|:--|
| **Admin Wahana** (`admin/wahana`) | Tambah field `kode_gate` saat edit (R1: 1 wahana = 1 kode_gate, **tolak** duplikat). `price_type` **tidak** dibuka (D6). |
| **Admin Terminal ↔ Wahana** (BARU, Fase 5) | Layar mapping `gate_sectors`: pilih Terminal → pilih Wahana. Tolak >1 wahana untuk terminal tipe GATE (R2). |
| **Loket top-up** (`loket/card/topup`) | Tambah **pilihan wahana** → `kode_gate` terkirim ke server. Tampil "Saldo gate ini". Saldo global tetap tampil (backward-compat) sebagai total. |
| **Gate inquiry/deduct** | Inquiry: saldo **bucket gate ini** + "sisa kuota" turunan. Deduct: menolak bila bucket gate ini kurang **walaupun bucket lain cukup**. |
| **Card validation** | Payload lama tetap; **tambah** `gate_balances[]` (array per gate). Field lama = agregat. |
| **Report kartu** | Tambah kolom/filter `kode_gate`. Laporan "pendapatan per wahana" = penjualan + terpakai. |
| **Device gate** | Tampil `kode_gate` hasil resolusi (biar kasir bisa verifikasi salah mapping). `GateFeeCache` jadi per-`kode_gate` (bukan global) → 2 device wahana sama tidak saling timpa harga. |

---

## 7. 📂 File yang Kena

### BARU
```
backend/database/migrations/2026_12_16_000001_create_card_gate_balances.php
backend/app/Models/CardGateBalance.php
backend/app/Models/CardBalance.php                     # fix relasi Card::balances() yg menunjuk class tak ada
backend/app/Services/Card/CardGateBalanceService.php   # lock + read/write bucket per (card, kode_gate)
backend/app/Http/Controllers/Admin/AdminGateSectorController.php
backend/resources/views/admin/gate-sector.blade.php
```

### UBAH — backend
```
backend/app/Services/Prepaid/CardLedger.php            # mutate() gaining kodeGate; prev dari bucket
backend/app/Services/Card/CardGateService.php           # deduct per-gate; fee per gate; hapus ->first() ambigu
backend/app/Services/Prepaid/TopupService.php           # top-up 2 fase membawa + validasi kode_gate
backend/app/Services/Library/LibraryCardService.php     # kodeGate SUDAH dikirim — kini dihormati
backend/app/Services/Sync/SyncBatchService.php           # recordLedger: global → per-gate; kode_gate kosong DITOLAK (D4)
backend/app/Models/Card.php                             # currentBalance() + toValidationPayload() + balances()
backend/app/Http/Controllers/Api/Prepaid/PrepaidController.php   # cardValidation + topupAmounts
backend/app/Http/Controllers/Api/Loket/LoketWebController.php    # top-up payload + display gate
backend/app/Http/Controllers/Api/Gate/GateWebController.php      # inquiry/deduct response
backend/app/Http/Controllers/Api/Gate/GateController.php          # sync: fee per kode_gate, bukan first()
backend/app/Http/Controllers/Api/Report/CardController.php       # + kolom kode_gate
backend/app/Support/Report/ReportRegistry.php
backend/app/Http/Controllers/Admin/AdminWahanaController.php    # validasi R1 (kode_gate unik per wahana)
backend/database/migrations/..._create_topup_refund.php  # + kolom kode_gate di topup_intents (atau migration baru)
```

### UBAH — frontend & device
```
backend/resources/views/loket/card/topup.blade.php
backend/resources/views/admin/wahana.blade.php
backend/resources/js/card-api.js
backend/resources/js/card-gate-flow.js
device-apps/shared/src/main/java/id/mdd/ticketing/shared/gate/GateDtos.kt   # sync fee per kode_gate
device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/GateFeeCache.kt # per-kode_gate
device-apps/gate/src/main/java/id/mdd/ticketing/gate/ui/GateViewModel.kt
device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidDtos.kt # topup inquiry/confirm + kode_gate
```

### DOKUMEN
```
D:\Obsidian-Hermes\Projects\Ticketing Wahana\Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md  (file ini)
D:\Obsidian-Hermes\Projects\Ticketing Wahana\Proposal-Arsitektur-Server-Side-Kartu-2026-12-16.md   (status → disetujui)
D:\Obsidian-Hermes\Projects\Ticketing Wahana\Plan-Fungsi-Deduct-Gate-2026-12-16.md                      (Fase 2 → superseded)
D:\Obsidian-Hermes\Projects\Ticketing Wahana\Discussion-Log.md                                          (append Sesi 78)
D:\Obsidian-Hermes\Projects\Ticketing Wahana\Index.md                                                  (+ entri plan)
D:\Obsidian-Hermes\Projects\Ticketing Wahana\Design-Doc-Ticketing-Wahana.md                            (K4/K9/K10 dicabut)
ticketing-wahana/docs/superpowers/plans/2026-12-16-arsitektur-kartu-per-gate.md                         (mirror repo)
```

---

## 8. 📋 Urutan Eksekusi

> Tiap fase punya **STOP CONDITION** — tidak lanjut kalau gagal.
> TDD: **RED → GREEN → REFACTOR**. Test dulu, kode depois.
>-git: commit per fase, pesan jelas. **Cek `git status` dulu — repo mungkin dirty
> karena sesi paralel.** Jangan commit file milik sesi lain.

### Fase 0 — Baseline & verifikasi (READ-ONLY, tanpa ubah kode)
**STOP:** baseline tercatat, D1–D7 + R1–R2 tertulis (sudah di §1), open items terjawab.

```bash
cd /home/hype_amd/workspace/ticketing-wahana
git branch --show-current && git status --porcelain
cd backend && php artisan test 2>&1 | tail -30
cd ../device-apps && ./gradlew test 2>&1 | tail -30
```
- Catat **angka pass/fail aktual** — angka dari plan lain **TIDAK** dipakai.
- Verifikasi path: `ls backend/database/migrations/` (nomor berikutnya), `ls backend/app/Models/` (konfirmasi `CardBalance.php` memang tidak ada).
- Cek `product_prices.price_type` distinct di DB, dan isi `settings.key='prepaid.topup_amounts'`.
- ⚠️ **Tooling (wajib):** `device-apps/` **tidak punya `gradlew`** ⇒ pakai gradle global
  `/home/hype_amd/gradle-8.13/bin/gradle` + `JAVA_HOME=/home/hype_amd/jdk17`
  + `ANDROID_HOME=/home/hype_amd/android-sdk`. Tanpa itu: `bash: ./gradlew: No such file`.
  Cek `mtime` XML hasil run — file lama bisa lebih tua dari run terakhir.
- **Open items yang harus terjawab sebelum Fase 4** (lihat §10).

### Fase 1 — Dokumen & proposal ✅ **SELESAI (16 Des 2026)**
**STOP:** file plan ada di Obsidian + mirror repo, proposal ter-update, Discussion-Log ter-append, `Index.md` ter-update, `Plan-Fungsi-Deduct-Gate` Fase 2 ditandai superseded.
- Tidak ada kode produk. Commit `ef87635` (O1/O2 final).

### Fase 2 — Skema ledger per-gate ✅ **SELESAI (16 Des 2026)**
**STOP:** migration jalan di DB **test**, tabel terbentuk, **rollback diuji** (drop → app lama masih jalan).

- **RED:** `tests/Feature/Card/CardGateBalanceSchemaTest.php` → 6 failed ("Class CardGateBalance not found").
- **GREEN:** migration `2026_12_16_000001_create_card_gate_balances.php` + model `CardGateBalance` + model `CardBalance` (fix relasi `Card::balances()` yang menunjuk class tak ada) → **7 passed / 19 assertion**.
- **Rollback dibuktikan:** `migrate:rollback --path=...card_gate_balances.php` → tabel Pending, **migrasi lain tetap Ran**; `migrate` lagi → kembali Ran; `route:list` & `artisan about` normal ⇒ app lama tetap jalan.
- Tabel existing **tidak diubah** (dicek di test: `card_balances` tetap PK `card_id`, `card_transactions.kode_gate` tetap ada).
- File baru: `database/migrations/2026_12_16_000001_create_card_gate_balances.php` ·
  `app/Models/CardGateBalance.php` · `app/Models/CardBalance.php` ·
  `tests/Feature/Card/CardGateBalanceSchemaTest.php`
- **Regresi:** `php artisan test` → **637 passed / 2472 assertion / 0 fail** (630 baseline + 7 test baru).

### ⚠️ Temuan flaky (reported, BUKAN regresi — sudah ada precedent di plan lama)

Suite penuh sesekali gagal 2–3 test di `AdminMasterDataTest` / `CryptoAuditLogTest`
(`UniqueConstraintViolationException` di `ReferenceDataSeeder` → `$role->permissions()->sync($ids)`).

**Bukti bahwa ini bukan efek Fase 2:**
1. Baseline (file Fase 2 dikeluarkan) → `630 passed / 0 fail`.
2. Migration + 2 model **tanpa** test file → `630 passed / 0 fail`.
3. Migration + 2 model **dengan** test file → `637 passed / 0 fail` (run 3), `637 passed / 0 fail` (run 4).
4. Run 1 & 2 gagal ⇒ **nondeterministik** (jumlah failed bervariasi 2 → 3).
5. 3 kelas itu **lolos** kalau dijalankan berdua (`--filter='CardGateBalanceSchemaTest|AdminMasterDataTest|CryptoAuditLogTest'` → 41 passed).
6. Error terjadi di **seeder** (`role_permissions` pivot, PK `(role_id, permission_id)`), bukan di kode Fase 2.

⇒ Test interdependence yang **sudah ada sebelum Fase 2** (juga tercatat di
`Plan-Fungsi-Deduct-Gate-2026-12-16.md` §"Temuan flaky"). **Reported, TIDAK diperbaiki di Fase 2**
— di luar scope plan ini (menyentuh seeder global = risiko lintas fitur).
**Status terbaru:** full suite Fase 3 lulus (`644 passed / 2509 assertions / 0 fail`).
Kegagalan historis pada run sebelumnya tetap **belum punya root cause terverifikasi**;
kelulusan terbaru tidak membuktikan penyebab lama sudah hilang. Jika muncul lagi,
simpan output lengkap dan diagnosis sebelum mengubah seeder.

### Fase 3 — Ledger per-gate (`CardLedger`)
**STOP:** isolasi gate, idempotency, legacy fail-closed, concurrency, regresi Library,
full suite, syntax, dan diff bersih terbukti. **Fase 3 selesai di repo; belum dideploy.**
Fase 4 harus mengubah semua caller lama yang belum mengirim `kodeGate` sebelum alur digunakan.

- **RED/GREEN:** test isolasi saldo, idempotency, saldo legacy, dan caller tanpa gate.
  Dua test guard legacy awalnya gagal (mutasi global tetap diterima), lalu hijau setelah
  guard fail-closed ditambahkan.
- **GREEN:**
  - `CardLedger::mutate()` terima `kodeGate`; `prev`/`last` dari bucket `(card_id, kode_gate)`.
  - `lockForUpdate()` pada baris bucket menjadi lock saldo authoritative. Saat bucket pertama diinisialisasi, lock baris kartu dan baca ulang legacy balance untuk terserialisasi dengan jalur legacy yang lama.
  - Pembaruan `card_balances` dan `cards.balance_cached` tetap atomik; karena keduanya baris agregat per kartu, operasi lintas-gate pada kartu sama dapat berserialisasi singkat saat memperbarui tampilan.
  - Tulis `card_transactions.kode_gate`.
  - `idempotency_key` path gate diberi scope `kode_gate` dengan key turunan stabil (reff_no bisa sama antar gate).
  - Update agregat `cards.balance_cached` + `card_balances` agar sama dengan sum bucket, termasuk bucket 0 untuk saldo legacy belum teralokasi.
- **Ruling 1:** fixture `LibraryInternalApiTest` sebelumnya hanya mengisi `cards.balance_cached=100000` tanpa ledger/gate. Nilai global itu tidak boleh memberi hak deduct pada gate 3; fixture kini mengkredit bucket gate 3 melalui ledger. Tidak ada fallback saldo global ke gate; backfill Fase 6 tetap wajib.
- **Ruling 2 (hasil self-review):** setelah bucket per-gate ada, mutasi tanpa `kodeGate` ditolak. Tanpa scope gate, legacy write akan membuat histori global berbeda dari jumlah bucket dan `currentBalance()` menjadi stale; caller wajib mengirim gate eksplisit. Dampaknya: `TopupService`/`CardGateService` versi lama fail-closed sampai wiring Fase 4 selesai; karena itu Fase 3 **tidak untuk deploy sendiri**.
- **Test wajib:**
  1. Isolation: credit gate 1 ≠ gate 2.
  2. Double-scan: 2 deduct pada gate sama dengan idempotency yang sama → 1 efek.
  3. Concurrency: 2 deduct paralel gate sama → satu sukses, satu insufficient, saldo tidak negatif.
  4. Regresi: saldo legacy tetap menjadi agregat bucket 0 dan tidak dapat dipakai deduct sampai dialokasikan.
  5. Integrasi `LibraryInternalApiTest`: fixture redeem memakai saldo gate 3, bukan hanya cache global.
  6. Legacy credit dan debit tanpa `kodeGate` setelah bucket aktif ditolak tanpa mengubah transaksi/agregat.
- **Hasil verifikasi (16 Des 2026):** folder Card **75 passed / 228 assertions**; `LibraryInternalApiTest` **24 passed / 116 assertions**; suite penuh **644 passed / 2509 assertions / 0 fail / 194.73s**.
- **Bukti concurrency:** `php tests/Support/card-ledger-concurrency-smoke.php` pada DB `ticketing_test` → `parallel_successes=1; insufficient_rejections=1; gate_balance=40000`; cleanup kartu, ledger, dan merchant **0 row**.
- **Syntax/whitespace:** `php -l` pada 5 file PHP terdampak + `git diff --check` → lulus.

### Fase 4 — Alur gate & top-up
**STOP:** E2E browser — top-up Loket Wahana 1 → tap Gate 1 **sukses** → tap Gate 7 dengan kartu sama **GAGAL insufficient** → double-scan Gate 1 **GAGAL**.
**Status (16 Des 2026):** kode butir 1–7 selesai & terverifikasi (lihat "Hasil verifikasi" di bawah).
STOP condition E2E browser **TERPENUHI** — 4/4 langkah lolos di browser sungguhan (lihat "STOP condition E2E browser" di bawah).

- `CardGateService` inquiry/deduct/rollback → bucket = `kode_gate` hasil resolusi; tidak membaca agregat global untuk otorisasi.
- Samakan pemeriksaan idempotency `CardGateService` dengan key turunan gate di `CardLedger`; replay tidak boleh membuat session kedua atau memicu buka palang ulang.
- `feeForTerminal()` → **hapus `->first()`**; 1 terminal >1 wahana ⇒ **tolak dengan pesan jelas** (R2), bukan ambil yang pertama.
- `TopupService` inquiry/confirm → terima, simpan, dan **validasi ulang** `kode_gate` saat confirm (2 fase); top-up/refund/void generik harus memilih gate atau ditolak.
- `topup_amount_items` → **writer pertama** (isi 4 kolom).
- `SyncBatchService::recordLedger` → per-gate; `kode_gate` kosong → **tolak** (D4).
- `LibraryCardService` → verifikasi `kodeGate` dihormati dan field saldo respons memakai bucket gate, bukan jumlah semua gate.
- `PrepaidController::cardValidation` → tambah `gate_balances[]`.
- Gate inquiry/deduct response → saldo bucket gate + sisa kuota turunan.

**Hasil implementasi (16 Des 2026):**

- **Butir 1–3 — `CardGateService` per-gate.** `GateScope` + `GateScopeResolver` (fail-closed R2:
  terminal tanpa mapping / >1 `kode_gate` ⇒ tolak dengan pesan jelas, bukan `->first()`).
  Inquiry/deduct/rollback memakai bucket `(card_id, kode_gate)`; idempotensi memakai key turunan
  gate yang sama dengan `CardLedger` (`gate:{kodeGate}:{sha256(raw)}`) sehingga replay tidak
  membuat session kedua dan tidak memicu buka palang ulang.
- **Butir 4 — `TopupService` 2 fase + `topup_amount_items`.** Migration
  `2026_12_16_000002_add_kode_gate_to_topup_intents.php` menambah `topup_intents.kode_gate`
  (nullable, additive, ada `down()`). Inquiry mengikat gate; confirm memvalidasi ulang gate
  yang sama sebelum kredit — request confirm dari device berbeda tidak mengkreditkan bucket
  salah. `topup_amount_items` kini punya writer pertama: `topup_transaction_id`,
  `product_sector_id`, `kode_gate`, `amount`, `quota_after`.
  **Ruling (self-review):** resolver harus menerima ID sector dari Eloquent (`id`) maupun
  JOIN (`product_sector_id`); tanpa normalisasi `product_sector_id ?? id` test top-up gagal
  (`product_sector_id=0`).
- **Butir 5 — `SyncBatchService::recordLedger` per-gate + D4.** Penulisan saldo pindah ke
  `card_gate_balances` di bawah `lockForUpdate()`; `card_transactions.kode_gate` terisi;
  key idempotensi turunan gate ⇒ `reff_no` sama di gate berbeda tidak saling menimpa.
  Item mutasi kartu tanpa `kode_gate` (atau `<= 0`) ⇒ **DITOLAK** `ERROR_HOST_VALIDATION_FAILED`,
  item lain dalam batch tetap jalan (quarantine per item, bukan fail seluruh batch).
  Bucket `kode_gate=0` (belum dialokasikan) dibuat hanya bila kartu belum punya bucket,
  sama seperti `CardLedger::mutatePerGate()`.
- **Butir 6 — `LibraryCardService`.** `existingByIdempotency()` searching key turunan gate
  (plus key mentah sebagai fallback) supaya replay terdeteksi; `recordIssuance` memakai key
  turunan gate juga; cabang topup-kuota-tanpa-nominal memakai saldo **bucket gate**
  (`CardGateBalance::balanceOf`), bukan jumlah semua gate; **void membalik bucket asal**
  (`kode_gate` transaksi yang dibatalkan) — sebelum ini void bisa mengembalikan saldo ke
  gate yang salah (D1).
- **Butir 7 — `cardValidation` `gate_balances[]`.** `Card::gateBalancesPayload()` mengirim
  daftar `{kode_gate, balance}` terurut `kode_gate`; bucket 0 tetap dikirim supaya nilainya
  tidak hilang. Kartu tak terdaftar ⇒ `gate_balances: []`.

**Kontrak sync berubah (wajib disinkronkan ke device sebelum dipakai):** item mutasi kartu di
`/api/v1/sync/batch` **wajib** membawa `kode_gate`. DTO device `SyncBatchItem` (Kotlin)
belum punya field itu — itu pekerjaan **Fase 7** (sync DTO device). Test `SyncApiTest`
diperbarui conscious: item kartu lama diisi `kode_gate`, dan ada test baru yang memastikan
item tanpa gate ditolak.

**Ruling (self-review):** "idempotensi key turunan gate" memakai `sha256` atas raw key, jadi
raw key (`{tipe_antrean}:{reff_no}`) tidak lagi terbaca langsung di kolom `idempotency_key`.
Test `SyncApiTest` untuk pemetaan tipe antrean diperbarui ke helper
`CardLedger::scopedIdempotencyKey(...)` — perilaku (tipe antrean tidak bentrok dengan tipe
ledger) tetap terbukti lewat `transaction_type` + `diff`.

**Hasil verifikasi (16 Des 2026):**
- Target Fase 4 butir 5+6+7 (`CardPerGateSurfaceTest`) **9 passed / 43 assertions**.
- `CardPerGateSurfaceTest|SyncApiTest|LibraryInternalApiTest` **47 passed / 237 assertions**.
- `CardGatePerGateTest` **14 passed**; `TopupPerGateTest` **8 passed** ⇒ total target Fase 4 **31 passed**.
- `php -l` semua file PHP Fase 4 + `git diff --check -- backend/` → lulus.
- Test JS (`node --test tests/js/*.test.mjs`) → **60 passed / 0 failed**.

**⭐ STOP condition E2E browser — TERPENUHI (4/4, 16 Des 2026)**

DB E2E terisolasi `ticketing_e2e` (tidak menyentuh DB live `ticketing` — kartu live tetap
2 baris, 0 baris E2E). Server `127.0.0.1:8137`, login via cookie (tanpa mengetik password),
kartu uji `E2E-UID-0002`. Semua angka diambil dari `fetch` dalam halaman + read-back `psql`.

| # | Langkah | Bukti terukur |
|:-:|:--|:--|
| 1 | Top-up Loket Wahana 1 (2 fase) | inquiry `code 0`, intent `kode_gate=1` — **tidak kredit** (bucket masih kosong); confirm `code 0` → bucket 1 = 100000. `topup_amount_items` 1 baris: `product_sector_id=1, kode_gate=1, amount=100000, quota_after=100` |
| 2 | Tap Gate 1 | inquiry `kode_gate=1, balance_before=100000, fee=50000, sufficient=true, quota_remaining=2` → deduct `may_open_barrier=true`, saldo 50000. DB: `card_transactions` deduct `prev=100000 last=50000`, `card_sessions` 1 baris, kunci `gate:1:sha256(...)` |
| 3 | Tap Gate 7, kartu sama | inquiry `kode_gate=7, balance_before=0, fee=120000, sufficient=false` → deduct **ditolak `4099 Insufficient fund`**. DB: `tx_gate7 = 0`, saldo gate 1 tak berubah, session tak bertambah — **bucket tak bocor antar gate** |
| 4 | Double-scan Gate 1 | deduct dengan `reff_no` sama: #1 potong (`may_open_barrier=true`), #2 **`may_open_barrier=false`**, saldo tetap, session tak diduplikasi. DB: `tx_reff_E2E-STEP4 = 1` (bukan 2) |

⭐ Bukti diambil dari sisi **server** (transaksi/DB), bukan badge UI — sesuai aturan skill E2E.

**Bug nyata yang ditemukan & diperbaiki saat E2E (16 Des 2026):**

1. `TopupService.php` — `(string  ($tx->reff_no ?? ''))` (dua spasi, tanpa `)`). PHP melexing
   ini sebagai **function call** `string()`, bukan cast ⇒ HTTP 500 di jalur replay idempotensi
   deduct. Fix → `(string) (...)`; scan `app/` + `tests/` → 0 occurrences tersisa.
2. **Envelope web loket salah** — `card/wahana` & `card/list` mengirim `response.code = 200`,
   sedangkan `normalizeCardResponse` (frontend) hanya menerima `code === 0` sebagai sukses ⇒
   **seluruh alur kartu loket selalu menampilkan "Gagal memuat..."**. Fix server-side ke
   `PrepaidResponse::business` (code 0) + test regresi baru (`test_loket_card_list_uses_business_envelope`).
3. `CardGateServiceTest` — fixture masih menambah saldo global ⇒ otorisasi tak pernah membaca
   bucket. Fix → set bucket `kode_gate=1` (Ruling 1 Fase 3).
4. `PrepaidApiTest` (4 failure) — caller lama tanpa `kode_gate`: `seedBalance` → kredit bucket
   gate 1 lewat ledger; `basePayload` + payload literal → `kode_gate => 1`.

**⭐ Fitur O1 — pemilih wahana di web loket (baru, 16 Des 2026):**

Top-up generic **wajib** memilih wahana (O1). Tanpa itu server menolak (fail-closed). Dampak
ke UI: `TopupService` sudah mengikat gate saat inquiry & memvalidasi ulang saat confirm —
request confirm dari device berbeda tidak mengkreditkan bucket salah.

- `GateScopeResolver::listGates()` → daftar wahana tenant (`kode_gate`, nama, fee, kuota).
- `LoketWebController::cardWahana()` + route `GET /api/web/loket/card/wahana`.
- `topup.blade.php` → dropdown "Pilih wahana (gate)", tombol inquiry disabled tanpa gate,
  gate ditampilkan di approval.
- `pwa.js` `cardTopupApp` → `loadWahana()`, `form.kode_gate`, kirim `kode_gate` di inquiry.
- Bundle Vite **di-build ulang** (`vite v6.4.6` → `pwa-DGksVjd8.js`) — tanpa build ulang
  browser masih memuat bundle lama dan hasil E2E tak valid. `public/build` **di-gitignore**.

- **Suite penuh backend: `679 passed / 2622 assertions / 0 failed / 0 errors`** (exit 0, dijalankan
  **tunggal** — tanpa proses PHP lain bersamaan; semula sempat 16 failure akibat dua proses berebut
  lock `RefreshDatabase` di DB test yang sama, setelah tunggal → 0 failure).
- **Pembersihan data uji (Hard Rule 14):** baris E2E dihapus (8 tabel → 0) lalu DB `ticketing_e2e`
  di-drop; DB live `ticketing` diverifikasi utuh (2 kartu · 4 `card_transactions` · 0 `card_sessions`
  · 0 `card_gate_balances` · 0 `topup_amount_items` · 0 kartu `E2E-%`).
- Detail lengkap: `Laporan-Fase-4-2026-12-16.md`.
- **Commit Fase 4: `ba6d54f`** (`feat(card): Fase 4 - alur gate & top-up per-gate`) — 23 file
  (22 `backend/` + 1 mirror plan). `device-apps/` **tidak** di-stage (sesi paralel).

### Fase 5 — Mapping admin `gate_sectors` (writer) ✅ SELESAI
**STOP:** Terminal Loket Wahana N & Gate N resolve ke `kode_gate` **sama**, terbukti test.

- Controller + view + validasi.
- **R2 ditegakkan:** terminal tipe GATE → max 1 wahana.
- **R1 ditegakkan:** 1 wahana → max 1 `kode_gate` (tolak duplikat di `AdminWahanaController`).
- Seed/mapping 99 terminal existing = **butuh input klien** (jadwal terpisah, bukan fase ini).

**Hasil implementasi Fase 5 (2026-12-17):**

| Item | Detail |
|:--|:--|
| Writer | `AdminTerminalController::storeGateSector()` + `destroyGateSector()` |
| Route | `POST /admin/terminal/{terminal}/gate-sectors` · `DELETE /admin/terminal/{terminal}/gate-sectors/{mapping}` |
| View | `resources/views/admin/terminal.blade.php` — badge "gate N · sektor" + form "petakan" + tombol "hapus" |
| Permission | `permission:master.terminal,master.gate` (OR) — form tampil di halaman Terminal **dan** Gate, jadi user gate-only tak terkunci 403 |
| Tenant isolation | Terminal & sektor dari tenant lain ⇒ **404** (bukan 403/500); tenant diambil dari SESI |
| **R2** | Terminal tipe `Gate` → mapping wahana kedua **DITOLAK** dengan pesan jelas; terminal non-Gate boleh banyak |
| **R1** | `product_sectors` punya UNIQUE `(merchant_id, kode_gate)` ⇒ 1 wahana = 1 `kode_gate` dijamin skema; `AdminWahanaController` tambah validasi `Rule::unique` scoped tenant ⇒ error **JELAS**, bukan 500 |
| ⭐ STOP | `AdminGateSectorMappingTest::test_loket_dan_gate_wahana_yang_sama_resolve_ke_kode_gate_sama` — 2 terminal (Loket + Gate) dipetakan ke sektor sama ⇒ **`GateScopeResolver` resolve `kode_gate` IDENTIK** ⇒ 1 bucket (D1) |
| Test | `backend/tests/Feature/Admin/AdminGateSectorMappingTest.php` — **11 test / 35 assertions** (writer, R2, R1, tenant isolation, validasi, auth, permission, view) |
| Suite penuh | ✅ **690 passed / 2657 assertions / 0 failed / 0 errors** (exit 0) · JS ✅ **60 passed / 0 failed** |

**Commit Fase 5: `dd564f3`** (`feat(admin): Fase 5 - writer mapping gate_sectors (terminal -> wahana)`)
— 6 file · 657 insertions / 8 deletions. ⛔ `device-apps/` tidak di-stage (sesi paralel).

**Bug nyata yang ditemukan & diperbaiki di fase ini:**
- Query daftar sektor di `AdminTerminalController::index` → `merchant_id` & `active` **ambigu**
  (ada di `products` DAN `product_sectors`) ⇒ HTTP **500** di halaman Terminal/Gate.
  Fix: qualify `product_sectors.merchant_id` & `product_sectors.active`.
- Route mapping awalnya hanya di bawah `permission:master.terminal`, padahal form-nya tampil
  di halaman Gate (`master.gate`) ⇒ user gate-only dapat **403** saat menyimpan.
  Fix: `permission:master.terminal,master.gate` (middleware sudah mendukung OR).

### Fase 6 — Backfill data live ⚠️ ✅ SELESAI
**STOP:** backup terverifikasi **ada & tidak kosong** sebelum apa pun; selisih rupiah **= 0**.

- Backup → verifikasi → **baru** mutate.
- Atribusi via `terminal_id` (D5); sisanya → bucket 0 + daftar alokasi manual.
- Tulis `card_transactions.kode_gate`; bangun `card_gate_balances`; agregat di-backfill.
- **Jangan** menyentuh data real tanpa backup (Hard Rule 12/13).

**Hasil Fase 6 (2026-12-17):**

| Item | Detail |
|:--|:--|
| Command | `php artisan card:backfill-gate-balances --backup=<file> [--dry-run] [--merchant=N]` |
| Guard backup | Tanpa `--backup` valid ⇒ **berhenti, tidak mutate** (exit 1). Backup kosong / tak ada ⇒ **ditolak** |
| Mutasi | **SATU transaksi DB** ⇒ gagal ⇒ rollback otomatis |
| ⭐ STOP #1 | Backup `ticketing_pre_fase6_backfill_20261217_083015.sql` = **212.527 bytes**, ada & **tidak kosong** (diverifikasi SEBELUM mutate) |
| ⭐ STOP #2 | **Selisih rupiah = 0** untuk 2 kartu — diverifikasi independen via SQL (bukan cuma output command): `bucket_sum − balance_cached = 0` untuk kartu 11 & 12 |
| D5 atribusi | `terminal_id` → `gate_sectors` → `product_sectors.kode_gate`. 4 transaksi legacy ⇒ **4 teratribusi** (`kode_gate=1`, terminal 1 → sektor 1), **0 tak teratribusi** |
| Bucket | `card_gate_balances`: kartu 11 → gate 1 = **75000**; kartu 12 → gate 1 = **100000** |
| Agregat | `card_balances` + `cards.balance_cached` di-backfill dari jumlah bucket |
| `card_transactions` | `kode_gate` terisi (22→1, 23→1, 24→1, 25→1); `prev/last_balance` **dipertahankan global** (histori utuh) |
| Command `--dry-run` | Rencana tanpa menulis apa pun — dipakai sebelum mutate |
| Idempoten | Jalankan 2× ⇒ hasil identik (test) |
| Test | `backend/tests/Feature/Card/CardBackfillGateBalanceTest.php` — **9 test / 31 assertions** (RED 9 failed → GREEN 9 passed) |
| Suite penuh | ✅ **699 passed / 2689 assertions / 0 failed / 0 errors** (exit 0) · JS ✅ **60 passed / 0 failed** |

**Commit Fase 6: `80b7ecd`** (`feat(card): Fase 6 - backfill saldo lama ke bucket per-kode_gate`)
— 3 file · 815 insertions / 1 deletion. ⛔ `device-apps/` tidak di-stage (sesi paralel).
File backup data live disimpan **di luar repo** (`~/.hermes/profiles/ticketing/cache/scratch/backup/`).

**Semantik bucket (penting):** bucket dibangun dari **running sum `diff`** tiap transaksi
(urut `id`), bukan dari `prev/last_balance` global lama — nilai global tak bisa
dipeisah ke per-gate tanpa tebakan. `diff` bucket = `last_balance − prev_balance`
(delta bucket terakhir), sama semantik dengan `CardLedger`.

### Fase 7 — Laporan, tampilan, device contract
**STOP:** laporan "pendapatan per wahana" cocok dengan penjumlahan bucket; DTO device ter-sync; struk menyebut gate.

- Report `+ kode_gate`; "pendapatan per wahana" = penjualan + terpakai.
- Blade loket: pilih wahana + saldo gate; struk sebut gate.
- Admin: validasi R1; mapping gate_sectors. ✅ (Fase 5)
- Device: `GateFeeCache` per-`kode_gate`; `GateSyncData` fee per `kode_gate`; tampil `kode_gate` di UI.
- `GateController::sync` → fee per kode_gate (bukan `$products->first()`).

**Hasil Fase 7 (2026-12-17):**

| Item | Detail |
|:--|:--|
| ⭐ STOP | Laporan "Pendapatan per Wahana" — `balance_total` diambil dari **penjumlahan bucket** `card_gate_balances`, BUKAN sumber terpisah ⇒ angka laporan = sumber kebenaran otorisasi (D1/D3). `revenue_total` = penjualan + terpakai |
| Endpoint | `GET /api/reports/card/gate-revenue-report` (permission `report.card`) + entri registry "Pendapatan per Wahana" |
| Isi baris | `kode_gate` · `product_code` · `product_name` · `topup_total` · `deduct_total` · `revenue_total` · `balance_total` · `card_count` · `unallocated` (gate 0 ditandai eksplisit) |
| `GateController::sync` | **Fee per `kode_gate`** — `gate_fees[]` (kode_gate, product_code, product_name, price). Dulu `product_price` = harga produk **PERTAMA** ⇒ harga salah untuk wahana lain. Field baru ditaruh di **AKHIR** payload ⇒ field lama tidak bergeser |
| Blade loket | Blok "Saldo per wahana" (dari `gate_balances[]` di `cardPayload`) + struk menyebut **nama wahana** + **gate** + saldo akhir |
| Device — DTO | `GateSyncData.gateFees: List<GateFee>` + `feeFor(kodeGate)` (tak dikenal ⇒ **0**, fail-closed) |
| Device — cache | `GateFeeCache` **per `kode_gate`** (`fee_gate_<n>`) + `Store`/`MemoryStore`/`PrefsStore` abstraksi (unit test tanpa Android runtime). `kode_gate <= 0` ⇒ ditolak (bucket "belum dialokasikan" bukan gate) |
| Device — sync | `SyncBatchItem.kodeGate: Int?` (default `null` ⇒ device **tidak menebak**; server D4 yang menolak) ⇒ **blokir D4 di device sudah teratasi** |
| Test backend | `backend/tests/Feature/Report/GateRevenueReportTest.php` — **11 test** (report cocok bucket · nama wahana · penjualan+terpakai · auth 401 · permission 403 · tenant isolation · fee per gate sync · default fee · saldo gate loket · struk sebut gate) |
| Test device | `GateFeeContractTest` (shared) · `GateFeeCachePerGateTest` (gate) · `SyncPayloadBuilderTest` +2 test `kode_gate` |
| Suite backend | ✅ **711 passed / 2738 assertions / 0 failed / 0 errors** (exit 0) |
| Test JS | ✅ **66 passed / 0 failed** (+6 test `card-gate-label.test.mjs`) |
| Suite device | ✅ **583 passed / 0 failures / 0 errors** (`gradle test --offline`, 6 modul) |
| Vite | ✅ `vite build` sukses — bundle `pwa-BoJi2966.js` |

**Commit Fase 7: `157b5c2`** (`feat(card): Fase 7 - laporan per wahana, fee per gate, device contract`)
— 22 file · 1293 insertions / 17 deletions. ⛔ `device-apps/bridge` · `card-reader-vendor` · `loket`
(8 file dirty = sesi paralel) **tidak** di-stage.

**Perubahan yang harus diketahui klien:**
- `GateController::sync` kini menambah 1 field: `gate_fees[]`. **Field lama TIDAK berubah**
  (`product_price` tetap = harga gate pertama) ⇒ device lama tetap jalan.
- Kontrak sync batch item menambah `kode_gate` (nullable) ⇒ device lama tetap jalan,
  tapi item mutasi **tanpa** `kode_gate` akan ditolak server (D4) — sama seperti
  perilaku server yang sudah berjalan sejak Fase 3.

### Fase 8 — Verifikasi E2E + bersih-bersih ✅ SELESAI (2026-12-17)
**STOP:** alur nyata `top-up loket → tap gate → main → tap lagi` lolos; **0 baris test** di tabel ticketing (Hard Rule 14); dump DB bersih.

- E2E nyata di lokasi (butuh kabel LAN — **Fase 9**).
- Hapus semua kartu/session/akun test.
- Update dokumen Obsidian (Index, Design-Doc K4/K9/K10, Diskusi-Log).

**Hasil terukur:**
| Item | Angka |
|:--|:--|
| E2E alur nyata (script `e2e_fase8.py`, DB terisolasi `ticketing_e2e`) | ✅ **61 assertion lulus / 0 gagal** |
| Cakupan | login · daftar wahana (2 gate) · registrasi 2 kartu · top-up 2 fase (gate 1 & gate 7) · tap gate 1 (potong + palang) · **tap kedua ditolak** (tanpa potong saldo) · **gate 7 insufficient → 4099** · laporan per wahana cocok bucket · gate sync `gate_fees[]` + `kode_gate` |
| Baris test di DB live `ticketing` | ✅ **0** (cards · sessions · gate_balances · transactions · topup_intents) |
| DB live utuh | ✅ 2 kartu · 4 transaksi asli · 2 bucket · 0 transaksi `kode_gate IS NULL` |
| Dump DB bersih | ✅ `ticketing_post_fase8_clean_20261217_094022.sql` — **223.725 bytes** |
| DB E2E | ✅ 0 baris di 7 tabel → **DROP** database `ticketing_e2e` (+ 6 DB test leftover) |
| Dokumen | ✅ Design-Doc **K4 / K9 / K10 direvisi** + §4.4 (float & reporting) · Index · Project-Map · Diskusi-Log Sesi 88 · Laporan-Fase-8 |

**⭐ Revisi Konsekuensi (hasil E2E, bukan asumsi):**
- **K4** — gate **tidak bisa** 100% offline tanpa **antrean offline durable** ⇒ **blokir go-live**.
- **K9** — gate masuk/keluar **butuh** jalur server saat deduct.
- **K10** — asumsi "server tak pernah tahu saldo terpakai" **tidak berlaku lagi**: ledger
  server-side ⇒ `card_transactions` tipe `deduct` per `kode_gate` ⇒ **float bisa dihitung**
  (topup − deduct) & laporan "pendapatan per wahana" jadi satu sumber angka.

### Fase 9 — Native / offline (OPSIONAL, TERPISAH — di luar plan inti)
Server ledger = otoritatif ⇒ `mddTicketingDeductJNI` **tidak wajib**.
Native cukup **READ** value block untuk seed/migrasi + write persona saat aktivasi (write ini sudah terbukti `0x9000`).
Butuh: kabel LAN gerbang (`eth0` NO-CARRIER) + runbook fail-closed +`), tanpa `kode_gate` kosong → D4.

---

## 9. Batas Scope (di luar plan ini)

| Item | Alasan |
|:--|:--|
| Season pricing (`price_type` ≠ default) | D6 — butuh form admin + filter `feeForTerminal()`. **Blokir go-live** bila klien minta high_season aktif bersamaan. |
| Native deduct MIFARE | D7 — tidak wajib; ledger server otoritatif. |
| Deduct offline / antrean offline | Butuh durable server queue + reservasi. Fase 9. |
| Kabel LAN 99 terminal | Field work klien. |
| Mapping 99 terminal existing | Butuh input klien (kode terminal ↔ wahana). |
| Migrasi 24 produk `REDEEM <wahana>` | Terpisah. |
| `delta_floating_money` (D13) | Butuh model attendance (scan masuk/keluar) — **bukan** ledger saldo. Terpisah. |

---

## 10. Open Items (harus terjawab sebelum Fase 4)

| # | Item | Keputusan | Status |
|:--|:--|:--|:--|
| **O1** | **7 Loket Topup** (generic) — top-up ke wahana mana? | ✅ **Layar wajib PILIH wahana** → `kode_gate` eksplisit. Tanpa pilihan → **ditolak**. | ✅ **KEPUTUSAN Aji 16 Des** |
| **O2** | **3 Gate masuk** — berbayar? | ✅ **Masing-masing 1 wahana "akses masuk" sendiri** (`kode_gate` sendiri per terminal, R2), `price` default **0** (free) sampai klien set. Mapping wajib; tanpa mapping → **tolak fail-closed** (sama dgn gate biasa). | ✅ **KEPUTUSAN Aji 16 Des** |
| **O3** | Aturan `price_type` per hari | D6: default dulu. | ✅ **default** (DB hanya punya `default`) |
| **O4** | Sisa bucket 0 (backfill tak teratribusi) | Layar alokasi manual admin. | ✅ **tak perlu** — 4 transaksi lama semuanya teratribusi ke `kode_gate` 1 (terminal 1). Layar tetap berguna utk data baru. |

### 10.1 Aturan implementasi O1 & O2 (final)

**O1 — Loket Topup generic (7 terminal)**
- Layar top-up **wajib** menampilkan pemilih wahana; daftar = `product_sectors` aktif merchant.
- Wahana dipilih → `kode_gate` dikirim ke server & **diikat saat inquiry** (2 fase).
- **Tidak ada pilihan** ⇒ server **tolak** (bukan default ke gate mana pun).
- Wajib konsisten dgn R1: 1 wahana = 1 `kode_gate` ⇒ 1 baris `product_sectors` = 1 opsi.

**O2 — 3 Gate masuk**
- Tiap terminal gate masuk ⇒ **1** `product_sector` dengan `kode_gate` sendiri + product "akses masuk".
- `price` default **0** (free) — klien bisa set lewat admin Wahana.
- Mapping wajib ada ⇒ tanpa mapping: **tolak fail-closed** (pesan sama gate biasa).
- Fee 0 ⇒ ledger **tetap menulis** row bucket dengan saldo 0 (agar bucket tercatat),
  **tanpa** mensyaratkan saldo > 0.
- Wahana "akses masuk" **masuk daftar** pemilih O1 (bisa di-top-up dari Loket Topup generic).

---

## 11. Rollback

| Fase | Rollback |
|:--|:--|
| 2 | `DROP TABLE card_gate_balances` — app lama (belum pakai) tetap jalan |
| 3–4 | Revert commit. `card_transactions.kode_gate` nullable → aman. `cards.balance_cached` = agregat, kolom tak berubah |
| 5 | Revert commit — `gate_sectors` data tetap ada (tabel tak diubah) |
| 6 | **Restore dari backup** (Hard Rule 12). Backfill = tulis, bukan destructive drop |
| 7–8 | Revert commit |

**Invarian:** tidak ada fase yang mengubah PK/DDL tabel existing ⇒ rollback tidak butuh
pulih data, kecuali Fase 6 yang wajib restore dari backup.

---

## 12. Self-Check Plan

- [ ] Semua path file **diverifikasi ada** (atau ditandai BARU)
- [ ] Semua nama kolom **salin-paste dari DDL**, bukan karangan
- [ ] Tidak ada angka baseline yang tidak diukur (Fase 0 mengukurnya)
- [ ] Tiap fase punya STOP CONDITION terukur
- [ ] Tidak ada credential/secret dalam plan ini
- [ ] D1–D7 + R1–R2 eksplisit, tanpa opsi terbuka tersembunyi
- [ ] 3 gate + 3 gate masuk + 7 loket topup dibahas di O1/O2
- [ ] Tidak ada foreign-script corruption (dicek setelah tulis)
- [ ] Negative findings dicatat (§2.6) — plan ini **tidak** mengklaim fitur yang tidak ada

---

## 13. Verifikasi Manual yang Wajib Dijalankan (Hard Rule 16)

Sebelum mengklaim Fase selesai, jalankan dan **tunjukkan output**:

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
php artisan test --filter=CardGateBalance
php artisan test --filter=Topup
php artisan test --filter=Sync
php artisan test --filter=Report
cd ../device-apps && ./gradlew test
```
Lalu E2E manual di browser:
1. Top-up Loket Wahana 1 → saldo bucket 1 bertambah, bucket 7 tetap 0.
2. Tap Gate 1 → bucket 1 berkurang, palang buka.
3. Tap Gate 7 dengan kartu sama → **ditolak insufficient** (bucket 7 = 0).
4. Scan ulang Gate 1 → **ditolak double-scan**.
5. Laporan "pendapatan per wahana" cocok penjumlahan bucket.

**Tidak ada klaim sukses tanpa output nyata di atas.**

---

*Sesi 78 · 16 Des 2026 · Plan disetujui Aji (D1–D7, R1–R2) · analisis berbasis kode nyata
(`backend/app/Services/{Prepaid/CardLedger,Card/CardGateService,Prepaid/TopupService,Library/LibraryCardService,Sync/SyncBatchService}.php`,
`backend/app/Models/{Card,ProductPrice}.php`, `backend/app/Http/Controllers/{Api/Prepaid/PrepaidController,Api/Loket/LoketWebController,Api/Gate/GateWebController,Api/Gate/GateController,Api/Report/CardController,Admin/AdminWahanaController,Admin/AdminTerminalController}.php`,
`backend/database/migrations/0001_01_01_00000{2,3,4,5}_*.php`, `device-apps/{gate,shared}/src/main/java/**`,
`Plan-Fungsi-Deduct-Gate-2026-12-16.md`, `Recon-Tablet-Gate-Existing.md`, `Kontrak-Device.md`, `Fitur-dan-Alur-Bisnis-Client.md`).*
