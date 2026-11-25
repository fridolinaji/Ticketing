# Plan F8.4 — Server-side Alur Kartu (Trial Web-side)

> **For Hermes:** Use subagent-driven-development skill to implement this plan task-by-task.
> Turunan dari: `Design-Trial-Kartu-End-to-End.md` §5.1–§5.5 (sudah disetujui Aji 25 Nov 2026)
> Tanggal: 25 Nov 2026 · Fokus: **backend** · Butuh hardware: ❌ **TIDAK**

**Goal:** Registry kartu, top-up, dan tap-kartu di gerbang yang **terbukti benar
server-side** — sebelum kartu fisik & reader tersedia.

**Architecture:** 5 komponen BARU (design doc §5.1). Logika prepaid **TIDAK**
diduplikasi — `CardLedger`, `TopupService`, `ValueBlockCrc` dipakai apa adanya
(blast radius §9). Mode kartu = **jalur terpisah**, alur tiket non-kartu tidak
disentuh.

**Tech Stack:** Laravel 13 · PHP 8.5 · PostgreSQL · PHPUnit 11 · Alpine.js (PWA)

---

## 0. Temuan yang MENGUBAH rencana (hasil audit repo)

| # | Temuan | Dampak |
|:-:|:--|:--|
| 1 | ⭐ **`TopupService` SUDAH ada & matang** — inquiry/confirm 2 fase, deduct, refund, idempotensi `reff_no`, `CardLedger` atomic (`lockForUpdate`) | ⭐ Tidak perlu tulis ulang logika prepaid. Cukup **adapter** untuk surface web |
| 2 | ⭐ **Tabel `card_sessions` SUDAH ADA** (`0001_01_01_000004_create_card.php:56`) + **report-nya sudah ada** (`CardController::cardSessionReport`) — tapi **model & writer-nya belum** | Perlu: model `CardSession` + writer. **Bukan** migration baru |
| 3 | ⭐ `card_transactions` punya `UNIQUE (merchant_id, idempotency_key)` | ⭐ `CardLedger::debit()` sudah menuliskannya — **JANGAN insert manual** (design doc §5.3Loncat 6) |
| 4 | ⭐ `TicketingCode::ERROR_INSUFFICIENT_FUND` di PHP **sudah 4099** (cocok vendor) | T-7 yang dipatch di Kotlin jadi **parity** — bukan duplikasi |
| 5 | ⭐ `PrepaidContext::fromRequest()` sudah resolve merchant/outlet/terminal | Tapi untuk **web** tenant datang dari **sesi staf**, bukan body → butuh context dari session |
| 6 | ⭐ `product_prices` + `product_sectors` + `gate_sectors` sudah lengkap | Fee gate = `gate_sectors → product_sectors → product_prices` (pola sudah dipakai `GateController::sync`) |
| 7 | ⭐ Route web sudah ada: `api/web/loket/*` (perm `transaction.topup`), `api/web/gate/*` (perm `transaction.redeem`) | Cukup tambah method + route |
| 8 | ⚠️ `card_sessions.synced_at` = "waktu sync", `initial_balance`/`last_balance`/`diff` = saldo sebelum/sesudah **sesi** | Writer dipakai **per tap gate** (1 tap = 1 sesi) → `card-session-report` jadi bermakna |

---

## 1. Kontrak yang harus dijaga

| Kontrak | Jaminan |
|:--|:--|
| `CardLedger`, `TopupService`, `ValueBlockCrc` | **tidak dimodifikasi** — dipakai apa adanya |
| Alur tiket non-kartu | **tidak disentuh** — mode kartu = jalur terpisah |
| API prepaid 11 endpoint | kontrak tidak berubah |
| `cards` UNIQUE `(merchant_id, card_uid)` & `(merchant_id, card_number)` | registrasi duplikat ⇒ ditolak |
| `card_transactions` UNIQUE `(merchant_id, idempotency_key)` | insert kedua gagal ⇒ **idempotensi lewat `CardLedger`** |
| `card_sessions` UNIQUE `(merchant_id, session_id)` | sesi ulang ⇒ idempoten |

---

## 2. Kontrak API baru (surface web, sesi staf)

### Loket (`/api/web/loket/*`, permission `transaction.topup`)

| Method | Path | Fungsi |
|:--|:--|:--|
| POST | `/card/register` | Registrasi kartu → kartu aktif, `registered_at` terisi |
| GET | `/card/search` | Cari kartu (nomor/UID) → saldo + status |
| POST | `/card/topup/inquiry` | ⭐ **2 fase** — adaptasi `TopupService::inquiry` |
| POST | `/card/topup/confirm` | ⭐ **2 fase** — adaptasi `TopupService::confirm` |
| GET | `/card/list` | Daftar kartu tenant + saldo |

### Gate (`/api/web/gate/*`, permission `transaction.redeem`)

| Method | Path | Fungsi |
|:--|:--|:--|
| POST | `/card/inquiry` | Tap → baca saldo, hitung fee, **tidak** mengubah saldo |
| POST | `/card/deduct` | ⭐ **potong** (ledger) → boleh buka palang |
| POST | `/card/rollback` | ⭐ **refund** kalau palang gagal (2 baris: deduct → refund) |

⭐ **Aturan ordinalitas:** `deduct` (server, ledger) **HARUS** sukses sebelum
web app memanggil bridge `/barrier/open`. `inquiry` tidak boleh mengubah saldo.

---

## 3. 💡 Konsep — apa yang sebenarnya dibangun

**Kartu virtual** (trial web-side, tanpa reader): baris `cards` + ledger server.
`cards.balance_cached` = cache; `card_transactions` = sumber kebenaran.

**Registrasi** → `cards` (status `active`, `registered_at`) [+ saldo awal via `CardLedger::credit`].

**Tap gate** (versi web, tanpa MIFARE):
```
1. find card by uid/number  → assert usable (aktif, tak kedaluwarsa, tak diblokir)
2. fee = gate_sectors → product_sectors → product_prices   (harga efektif)
3. balance < fee  → GAGAL (4099). palang TIDAK boleh dibuka
4. CardLedger::debit(...)          ← sumber kebenaran; idempoten via idempotency_key
5. tulis card_sessions (initial_balance → last_balance, diff)
6. balas "boleh buka palang"
   ── kalau palang GAGAL ──
7. CardLedger::credit(...)         ← refund; 2 baris (deduct → refund), bukan void
```

⭐ Bedanya dengan produksi: di produksi **kartu** yang sumber kebenaran (potong
di kartu dulu, baru sync). Di trial web-side, **ledger server** yang sumber
kebenaran. Contract & aturan (“potong dulu, baru buka”) **sama** — supaya
saat perangkat datang, tinggal ganti lapisan fisiknya.

---

## 4. 📋 Urutan Eksekusi (TDD — RED → GREEN tiap task)

| # | Task | File | Verifikasi |
|:-:|:--|:--|:--|
| T1 | Model `CardSession` | `app/Models/CardSession.php` | mapping 13 kolom |
| T2 | `CardSessionWriter` (idempoten) | `app/Services/Card/CardSessionWriter.php` | sesi sama ⇒ tak dobel |
| T3 | `CardRegistrationService` | `app/Services/Card/CardRegistrationService.php` | kartu aktif, duplikat ditolak |
| T4 | `CardGateService` — fee + inquiry | `app/Services/Card/CardGateService.php` | fee dari gate_sectors; inquiry tak ubah saldo |
| T5 | `CardGateService` — deduct + rollback | idem | saldo kurang⇒4099 & tak ubah; rollback⇒2 baris |
| T6 | `LoketWebController` +4 method | `app/Http/Controllers/Api/Loket/LoketWebController.php` | HTTP nyata |
| T7 | `GateWebController` +3 method | `app/Http/Controllers/Api/Gate/GateWebController.php` | HTTP nyata |
| T8 | Routes | `routes/web.php` | permission + license benar |
| T9 | 3 layar | `resources/views/card/index.blade.php` + tab di `gate` | E2E browser |
| T10 | Test regresi penuh | — | 543 + baru, semua hijau |

---

## 5. 🗃️ Database

⭐ **TIDAK ada migration baru.** Semua tabel sudah ada:
- `cards` (punya `registered_at`, `status`, `balance_cached`) ✅
- `card_sessions` (13 kolom, `UNIQUE(merchant_id, session_id)`) ✅
- `card_transactions` (`UNIQUE(merchant_id, idempotency_key)`) ✅

Yang perlu: **model `CardSession`** (tabel ada, model belum).

---

## 6. 🖥️ Tampilan

**A. Registrasi kartu** — `/loket/kartu/registrasi`
```
┌──────────────────────────────────────────────┐
│ REGISTRASI KARTU                             │
├──────────────────────────────────────────────┤
│ Nomor kartu  [____________________]          │
│ Nama pemilik [____________________]          │
│ Masa berlaku [__/__/____]                    │
│ Saldo awal   [________] Rp                   │
│                                              │
│ [ DAFTARKAN KARTU ]                           │
├──────────────────────────────────────────────┤
│ ✅ Kartu 6281...0001 aktif · saldo 0         │
└──────────────────────────────────────────────┘
```

**B. Top-up kartu** — `/loket/kartu/topup` · **C. Gate mode kartu** — tab di `/gate`

---

## 7. Definition of Done

| Fase | DoD | Repo-provable? |
|:--|:--|:--|
| F8.4 | Registrasi + top-up 2 fase + tap gate + rollback, **semua lewat HTTP nyata** | ✅ **ya** — `php artisan test` |

⭐ **Field work (BUKAN bagian F8.4):** penulisan value block MIFARE asli, palang
fisik, reader DECARD, kunci kartu di perangkat. Itu F8.2–F8.3.

---

## 8. Aturan yang tidak boleh dilanggar

1. **Jangan duplikasi logika prepaid** — `TopupService` & `CardLedger` dipakai apa adanya.
2. **Jangan insert `card_transactions` manual** — `CardLedger` sudah menuliskannya.
3. **Uang = integer** — tak ada float.
4. **Tenant dari SESI**, bukan dari body (anti cross-tenant).
5. **Error bisnis ⇒ HTTP 200 + `response.code`** (kontrak `PrepaidResponse` untuk surface prepaid; surface web kalau pakai `PrepaidResponse` juga).
6. **Wajib `license` middleware** untuk endpoint yang MENULIS.
7. **Idempotensi** di `idempotency_key` & `session_id`.

---

*Plan ini menunggu persetujuan sebelum ada kode yang ditulis.*
