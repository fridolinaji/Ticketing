# Plan — Kartu Token UID (Server-Authoritative, Nol Write Kartu)

> **For Hermes:** Use `subagent-driven-development` skill to implement this plan task-by-task.

> ## ✅ STATUS: SELESAI (18 Des 2026) — Fase 1–5 semua hijau
>
> | Fase | Isi | Status | Commit |
> |:--|:--|:--|:--|
> | 1 | Guard anti-double-scan server-side (atomik, jendela 5 detik, kode 4116) | ✅ | `e3c6e9f` · `4a6ff70` · `8806ede` |
> | 2 | Endpoint `dolan/v1/card/*` device-auth · tutup P0 `api/v1/*` (`vendor.device`) · default persona server | ✅ | `9bf64a5` · `7fca21b` |
> | 3 | Gate server-authoritative (baca UID → deduct server → palang) | ✅ | `5334871` |
> | 4 | Loket nol write (baca UID + top-up server-authoritative) | ✅ | `0c6073d` |
> | 5 | E2E 10 skenario · bukti nol write · regresi · dokumentasi | ✅ | `0c6073d` |
>
> **Angka terukur:** backend **792 / 2985** (baseline 754) · device **574 methods/varian × 2** (baseline 588, delta −14 ter-audit) · JS **66/66** · E2E **10/10** · DB live **tidak berubah**.
> Detail + tabel perubahan + P0 yang ditutup ⇒ design doc **§10**.
> ⛔ **Sisa go-live (field work):** uji tablet + reader DECARD · mapping 99 terminal · hosting+HTTPS · LAN 99 gerbang · **build APK release UID-only** · durable offline queue.

**Goal:** Ubah Gate & Loket APK supaya kartu **hanya dibaca UID-nya**; seluruh pencatatan
saldo & transaksi berada di server (`card_gate_balances` + `card_transactions`).

**Architecture:** Backend sudah server-side (Fase 0–8 plan `2026-12-16-arsitektur-kartu-per-gate.md`
✅). Yang belum adalah **device APK**: ia masih tulis value block lalu lapor server.
Plan ini membalik urutan itu — device jadi HTTP client tipis: baca UID → server deduct →
palang buka. Tambah 2 endpoint device-auth baru + guard anti-double-tap server-side.

**Tech Stack:** PHP 8.5 / Laravel (PostgreSQL) · Kotlin + Retrofit (Android) · Gradle 8.13

**Tanggal:** 2026-12-17 · **Milik:** Hermes · **Untuk:** Aji
**Design doc (source of truth):** `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Design-Doc-Kartu-Token-UID-Server-Authoritative-2026-12-17.md`
**Repo:** `/home/hype_amd/workspace/ticketing-wahana` · branch `main`
**Mirror plan:** `docs/superpowers/plans/2026-12-17-kartu-token-uid-server-authoritative.md`

---

## 💡 Konsep

Kartu MIFARE **tidak lagi menyimpan saldo**. Kartu jadi **token identitas** — UID 7 byte
sebagai kunci lookup unik di server. Reader DECARD tetap dipakai, tapi **hanya** untuk
`findCard` (anti-collision → UID), tanpa autentikasi sektor, tanpa aktivasi, tanpa write.

```
SEBELUM:  tap → [tulis value block kartu] → [sync laporan ke server] → palang
SESUDAH:  tap → [baca UID] → [POST deduct ke server] → palang (server yang potong)
```

**Tiga keputusan Aji (17 Des 2026) yang jadi pondasi plan ini:**

| # | Keputusan | Nilai | Fakta yang mendasarinya |
|:--|:--|:--|:--|
| K-A | Gerbang saat server mati | **Fail-closed total** — tap ditolak, palang tak buka | Aman untuk uang. Konsekuensi: 99 terminal butuh LAN + runbook + supervisor |
| K-B | Kartu lama | **Hangus, pelanggan top-up ulang** | `card_gate_balances` sudah ada untuk `CB77F59F` (75.000) & `54082C39` (100.000) ⇒ 2 kartu itu **tidak** terpengaruh (backfill Fase 6, selisih 0) |
| K-C | Aktivasi kartu | **Tidak perlu** | `findCard` (`dc_reset`+`dc_config_card`+`dc_card_n_hex`) terbukti baca UID tanpa auth (26 Nov 2026). Aktivasi = WRITE persona ⇒ dihapus |

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Sumber kebenaran saldo | Value block kartu (ditulis device) | **`card_gate_balances` (server)**, bucket per `kode_gate` |
| Write ke kartu | Top-up + deduct + aktivasi | **Nol** — kartu tidak pernah disentuh lagi |
| Aktivasi kartu | `mddTicketingSetPerso` + `SetCardType(3)` (native write) | **Dihapus.** Registrasi = baca UID + simpan ke server |
| Persona kartu | Dibaca dari kartu (read-back native) | **Diisi server**: `card_expirity` wajib, `card_type` default 3, `reg_db` epoch |
| Urutan Gate | potong kartu → buka palang → sync async | **deduct server** → palang (server otoritatif) |
| Urutan Loket | tulis kartu → confirm server | **confirm server** saja (inquiry → confirm) |
| Anti-double-tap | Counter MIFARE di kartu | **Server**: `idempotency_key` + `session_id` + jendela waktu |
| Endpoint Gate | `POST /gate/transaction` (push laporan, tak otoritatif) | **BARU** `POST /dolan/v1/card/deduct` (device.auth, otoritatif) |
| `kode_gate` Gate | `kode_gate` dari device | **Mapping server** `gate_sectors` via `forTerminal()` |
| Auth `api/v1/*` | **Tanpa `device.auth`** (temuan P0 17 Des) | **`device.auth` di semua endpoint mutasi** |
| Kunci perangkat | Fail-closed bila parity tak terverifikasi | **Tetap** (untuk buka reader & baca UID) |

---

## 🗃️ Database

### Tidak ada tabel/kolom baru

Semua kebutuhan sudah terpenuhi oleh skema yang ada (verified via `pg_indexes`):

| Kebutuhan | Skema existing | Bukti |
|:--|:--|:--|
| Bucket saldo per gate | `card_gate_balances` UNIQUE `(card_id, kode_gate)` | `card_gate_balances_card_id_kode_gate_key` |
| Ledger transaksi | `card_transactions` UNIQUE `(merchant_id, idempotency_key)` | `card_transactions_merchant_id_idempotency_key_key` |
| Anti-double-tap | `card_sessions` UNIQUE `(merchant_id, session_id)` | `card_sessions_merchant_id_session_id_key` |
| Lookup tap terbaru | `card_transactions` INDEX `(card_id, created_at DESC)` | `ix_card_tx_card_time` |

⭐ **Konsekuensi**: `idempotency_key` sudah di-scope per gate
(`CardLedger::scopedIdempotencyKey()` → `gate:{kodeGate}:{sha256}`) ⇒ replay lintas-gate
tidak akan salah potong bucket lain.

### Migration baru — SATU-SATUNYA

**Tujuan**: index pendukung query anti-double-tap (cek tap terakhir kartu di gate yang sama).

```php
// database/migrations/2026_12_17_100000_add_index_card_tx_card_gate_time.php
<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration {
    public function up(): void
    {
        Schema::table('card_transactions', function (Blueprint $table) {
            // ⭐ Query anti-double-tap: "tap terakhir kartu ini di gate ini kapan?"
            $table->index(['card_id', 'kode_gate', 'created_at'], 'ix_card_tx_card_gate_time');
        });
    }

    public function down(): void
    {
        Schema::table('card_transactions', function (Blueprint $table) {
            $table->dropIndex('ix_card_tx_card_gate_time');
        });
    }
};
```

⭐ **Additive & reversible** — tidak mengubah DDL tabel existing ⇒ rollback = `down()`
saja, tanpa restore backup (Hard Rule 12 tidak terpicu: tidak ada data yang dimutasi).

### Data live — TIDAK diubah

`cards` & `card_gate_balances` tidak disentuh. Plan ini **tidak menulis ke DB live** —
seluruh verifikasi lewat DB test terisolasi.

---

## 🖥️ Tampilan

### Gate — alur tap (perubahan state UI)

```
SEBELUM:                                  SESUDAH:
┌──────────────────────────────┐          ┌──────────────────────────────┐
│ GATE — GERBANG               │          │ GATE — GERBANG               │
│ Kunci perangkat: OK          │          │ Kunci perangkat: OK          │
│ Reader: siap — tap kartu     │          │ Reader: siap — tap kartu     │
│                              │          │                              │
│ [Potong & Buka Palang]       │          │ [Potong & Buka Palang]       │
│                              │          │                              │
│ Saldo: 100.000               │          │ Saldo server: 100.000        │
└──────────────────────────────┘          └──────────────────────────────┘
                                          ⭐ Bedanya: "Saldo" = saldo server
                                             (bukan hasil baca kartu)
```

### Gate — hasil tap

| Situasi | Sebelum | Sesudah |
|:--|:--|:--|
| Sukses | Saldo kartu berkurang, palang buka | Saldo **server** berkurang, palang buka |
| Saldo kurang | 4099 dari baca kartu | **4099 dari server** (bucket gate) |
| Server mati | (tidak mungkin — offline total) | **"Server tidak terjangkau — gerbang menolak tap"**, palang TIDAK buka (K-A1) |
| Tap ganda | Counter MIFARE menolak | **Server menolak** (idempotency + session + jendela waktu) |

### Loket — registrasi kartu

```
SEBELUM (2 langkah, salah satunya bisa gagal):     SESUDAH (1 langkah):
┌──────────────────────────────┐                  ┌──────────────────────────────┐
│ Daftarkan Kartu              │                  │ Daftarkan Kartu              │
│                              │                  │                              │
│ 1. Tap kartu → TULIS persona │                  │ 1. Tap kartu → BACA UID      │
│    (native activate)         │                  │                              │
│ 2. POST /card/register       │                  │ 2. POST /card/register       │
│                              │                  │    (persona diisi server)     │
│ [Daftarkan]                  │                  │                              │
│                              │                  │ [Daftarkan]                  │
└──────────────────────────────┘                  └──────────────────────────────┘
```

### Error baru yang wajib tampil ke operator

| Kode | Pesan | Arti |
|:--|:--|:--|
| `4116` (baru) | "Kartu baru saja dipakai di gerbang ini. Coba lagi." | Double-scan ditolak |
| `4111` | "Kartu kedaluwarsa" | `card_expirity` lewat (server-side) |
| `65488` | "Kartu tidak terdaftar" | UID belum ada di server |
| `1025` | "Server tidak terjangkau — gerbang menolak tap" | Fail-closed K-A1 |

---

## 📂 File yang Kena

### Backend

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | 🗃️ `backend/database/migrations/2026_12_17_100000_add_index_card_tx_card_gate_time.php` | **BARU** — index `(card_id, kode_gate, created_at)` |
| 2 | 🔧 `backend/app/Support/Prepaid/TicketingCode.php` | +`ERROR_DOUBLE_SCAN = 4116` |
| 3 | 🔧 `backend/app/Exceptions/PrepaidBusinessException.php` | + factory `doubleScan()` (namespace `App\Exceptions` — **bukan** `App\Support\Prepaid`) |
| 4 | 🔧 `backend/app/Services/Prepaid/CardLedger.php` | + parameter `?callable $guard = null` pada `mutatePerGate()` — dieksekusi **di dalam** transaksi, setelah `lockForUpdate` Card & bucket, sebelum `CardTransaction::create()`. `debit()` meneruskan guard. |
| 5 | 🔧 `backend/app/Services/Card/CardGateService.php` | + `assertNotDoubleScan()` (window 5 detik) & `DOUBLE_SCAN_WINDOW_SEC`; `deduct()` meneruskan guard ke ledger. `inquiry()`/`deduct()` — `kode_gate` **sudah** dari `forTerminal()` (verified, tidak diubah) |
| 6 | 🔧 `backend/app/Http/Controllers/Api/Gate/GateCardController.php` | **BARU** — `inquiry()` + `deduct()` + `rollback()` device-auth, prefix `dolan/v1` |
| 7 | 🔧 `backend/routes/gate.php` | + `POST /dolan/v1/card/inquiry`, `/deduct`, `/rollback` (dalam group `device.auth`) |
| 8 | 🔧 `backend/routes/prepaid.php` | + `device.auth` pada `/deduct`, `/topup-inquiry`, `/topup-confirm`, `/pos/refund`, `/card-validation` (temuan P0 §1.3 design doc) |
| 9 | 🔧 `backend/app/Services/Card/CardRegistrationService.php` | Default `card_expirity` = +1 thn saat kosong; default `card_type` = 3; `reg_db` = epoch + 6 nol bila kosong |
| 10 | 🧪 `backend/tests/Feature/Card/CardDoubleTapGuardTest.php` | **BARU** — test guard |
| 11 | 🧪 `backend/tests/Feature/Device/GateCardDeviceApiTest.php` | **BARU** — test endpoint device-auth |
| 12 | 🧪 `backend/tests/Feature/Card/CardRegistrationServiceTest.php` | + test default expiry/card_type/reg_db |

### Device (Android)

| # | File | Perubahan |
|:-:|:-----|:----------|
| 12 | 🔌 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidApi.kt` | + `cardInquiry()`, `cardDeduct()` (path `dolan/v1/card/*`) |
| 13 | 🔌 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidDtos.kt` | + `GateCardInquiryRequest/Response`, `GateCardDeductRequest`, `GateCardRollbackRequest`, `GateCardData` |
| 14 | 🔧 `device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/CardGateFlow.kt` | + nilai enum `CardStage.SYNC` (additive; enum lama tidak berubah) |
| 15 | 🔧 `device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/GateCardCoordinator.kt` | **Inti** — `processTap()`: baca UID → `cardDeduct()` server. `cardService.deduct()` **DIHAPUS** dari jalur ini |
| 16 | 🔧 `device-apps/gate/src/main/java/id/mdd/ticketing/gate/ui/GateViewModel.kt` | `syncDeductToServer()` **DIHAPUS** (deduct sudah sinkron di server); hapus `GateDeductSync` wiring |
| 17 | 🔧 `device-apps/gate/src/main/java/id/mdd/ticketing/gate/data/PrepaidDeductSync.kt` | **DIHAPUS** (file) — ganti `GateCardServerApi` |
| 18 | 🔧 `device-apps/gate/src/main/java/id/mdd/ticketing/gate/MainActivity.kt` | wiring coordinator: hapus `feeProvider`/barrier split, ganti API |
| 19 | 🔧 `device-apps/loket/src/main/java/id/mdd/ticketing/loket/domain/LoketCardCoordinator.kt` | **Inti** — hapus `writeTopUpToCard()` dari jalur konfirmasi; `registerCard()` tanpa aktivasi |
| 20 | 🔧 `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt` | `confirmTopup()`: hapus "Langkah 1 tulis kartu"; `registerCard()`: tanpa aktivasi/persona-read |
| 21 | 🔧 `device-apps/loket/src/main/java/id/mdd/ticketing/loket/data/LoketRepository.kt` | + pemanggil endpoint baru bila perlu |
| 22 | 🧪 `device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/GateCardCoordinatorServerTest.kt` | **BARU** |
| 23 | 🧪 `device-apps/loket/src/test/java/id/mdd/ticketing/loket/domain/LoketCardCoordinatorServerTest.kt` | **BARU** |
| 24 | 🧪 `device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketCardRegistrationServerTest.kt` | **BARU** |

### Tidak diubah (arsitektur sudah benar)

| File | Alasan |
|:--|:--|
| `backend/app/Services/Prepaid/CardLedger.php` | Sudah authoritative (lock + idempotency scoped per gate) |
| `backend/app/Services/Card/GateScopeResolver.php` | Sudah fail-closed (`forTerminal`) |
| `backend/app/Services/Prepaid/TopupService.php` | Sudah authoritative (`credit`/`debit` via ledger) |
| `backend/app/Services/Card/CardSessionWriter.php` | Sudah UNIQUE-safe (`updateOrInsert`) |
| `device-apps/card-reader-vendor/**` | Reader tetap dipakai untuk `findCard`; **tidak ada** write di jalur itu |
| `device-apps/shared/.../MifareCardSession.kt` | Dipakai `readBlock`/auth untuk **activate** — jalur itu dihapus dari Gate/Loket, tapi kelas tetap dipakai `bridge` |

---

## 📋 Urutan Eksekusi

### Fase 0 — Baseline terukur (READ-ONLY, tanpa ubah kode)

**Tujuan:** angka pembanding yang tercatat **di dalam plan ini**.

⭐ **ENVIRONMENT WAJIB — set sekali di awal, berlaku untuk semua task device di plan ini:**

```bash
# ⭐ Repo ini TIDAK punya Gradle wrapper (gradlew tidak ada) dan `java`
# tidak ada di PATH shell non-login. Tanpa ini, build/test device gagal.
export JAVA_HOME=/home/hype_amd/jdk17
export ANDROID_HOME=/home/hype_amd/android-sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"

# ⭐ Backend: /usr/bin/php TIDAK punya ext dom/mbstring/xmlwriter ⇒ PHPUnit gagal start.
# Selalu pakai /home/hype_amd/.local/bin/php.
```

**Step 1: Baseline backend**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
/home/hype_amd/.local/bin/php vendor/bin/phpunit --no-coverage 2>&1 | tail -5
```

⭐ **WAJIB pakai `/home/hype_amd/.local/bin/php`** — `/usr/bin/php` **tidak** punya ekstensi
`dom`/`mbstring`/`xmlwriter` ⇒ PHPUnit gagal start dengan error extension.

**Expected:** `Tests: 754, Assertions: 2868` · 0 failure/error

⭐ **Baseline terukur 17 Des 2026:** `754 tests / 2868 assertions` · 0 failure ·
durasi **08:04** (lambat karena `php artisan serve` di port 8010 jalan bersamaan —
matikan dulu kalau perlu baseline lebih cepat).

**Step 2: Baseline device (2 varian)**

⭐ **WAJIB — repo ini TIDAK punya Gradle wrapper (`gradlew` tidak ada).** Gunakan
gradle 8.13 yang terinstall + JDK 17 + Android SDK:

```bash
export JAVA_HOME=/home/hype_amd/jdk17
export ANDROID_HOME=/home/hype_amd/android-sdk
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export PATH="$JAVA_HOME/bin:$PATH"

cd /home/hype_amd/workspace/ticketing-wahana/device-apps
/home/hype_amd/gradle-8.13/bin/gradle test --no-daemon --console=plain
```

**Expected:** **588** test methods per varian (Debug + Release) = **1176** eksekusi · 0 gagal

⭐ **Baseline terukur 17 Des 2026** (dari XML report `build/test-results/`):
`shared` 189 · `card-reader-vendor` 145 · `card-reader-nfc` 20 · `bridge` 102 · `gate` 75 · `loket` 57 ⇒ **588 per varian**.
⭐ **6 modul** (lihat `settings.gradle.kts`) — jangan lupa `card-reader-vendor` & `card-reader-nfc` saat menghitung.

⭐ **JANGAN pakai `./gradlew`** — wrapper tidak ada di repo ⇒ galat
`timeout: failed to execute process: No such file or directory (os error 2)`.
Dan **`java` tidak ada di PATH** shell non-login ⇒ tanpa `JAVA_HOME` build gagal
`java: command not found`.

**Step 3: Baseline JS**

⭐ **WAJIB pakai wildcard** — `node --test tests/js/` **GAGAL** di Node 22
(`Error: Cannot find module '.../tests/js'`). Yang benar:

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
node --test "tests/js/*.test.mjs" 2>&1 | tail -8
```

**Expected:** `# tests 66` · `# pass 66` · `# fail 0`

**Unit penghitungan:** "test methods per varian" untuk Gradle (2 varian × 588 = 1176
eksekusi, **bukan** 1176 methods). Backend = test methods + assertions.

### Ringkasan Baseline Terukur (17 Des 2026) — WAJIB DIBANDINGKAN

| Stack | Perintah | Angka terukur |
|:--|:--|:--|
| Backend | `/home/hype_amd/.local/bin/php vendor/bin/phpunit --no-coverage` | **754 tests / 2868 assertions** · 0 fail |
| Device Debug | `gradle :shared :card-reader-vendor :card-reader-nfc :bridge :gate :loket` | **588 methods** · 0 fail |
| Device Release | `gradle test` (termasuk Release) | **588 methods** · 0 fail |
| Device total | 2 varian | **1176 eksekusi** · 0 fail |
| JS | `node --test "tests/js/*.test.mjs"` | **66 pass / 0 fail** |

⭐ **Angka device 588 dihitung dari 6 modul** (lihat `settings.gradle.kts`):
`shared` 189 · `card-reader-vendor` 145 · `card-reader-nfc` 20 · `bridge` 102 ·
`gate` 75 · `loket` 57.

**STOP:** catat angka di sini, lanjut ke Fase 1.

---

### Fase 1 — Guard anti-double-tap (SERVER) ⭐ PALING PENTING

**Kenapa pertama:** tanpa guard ini, tap dengan `reff_no` berbeda ⇒ saldo terpotong 2×
(Hard Rule 11 dilanggar). Ini melindungi uang ⇒ harus mendahului rewrite device.

#### Task 1.1 — Kode error baru

**Files:** Modify `backend/app/Support/Prepaid/TicketingCode.php`

**Step 1: Tulis test gagal**

```php
// backend/tests/Feature/Card/CardDoubleTapGuardTest.php
public function test_kode_double_scan_terdefinisi(): void
{
    $this->assertSame(4116, TicketingCode::ERROR_DOUBLE_SCAN);
}
```

**Step 2: Jalankan — harus FAIL**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
/home/hype_amd/.local/bin/php vendor/bin/phpunit --filter test_kode_double_scan_terdefinisi
```

Expected: `Error: Undefined constant App\Support\Prepaid\TicketingCode::ERROR_DOUBLE_SCAN`

**Step 3: Implementasi**

```php
    /**
     * ⭐ Tap ganda di gate yang sama ditolak.
     *
     * Kode 4116 (dipilih karena 4111–4115 & 4135 sudah dipakai vendor;
     * 4116 terverifikasi bebas di `TicketingCode.php` 17 Des 2026).
     */
    public const ERROR_DOUBLE_SCAN               = 4116;
```

Tambahkan setelah `ERROR_DAILY_VALIDATION = 4115;`.

**Step 4: Jalankan — harus PASS**

Expected: `OK (1 test, 1 assertion)`

**Step 5: Commit**

```bash
git add backend/app/Support/Prepaid/TicketingCode.php backend/tests/Feature/Card/CardDoubleTapGuardTest.php
git commit -m "feat(card): kode error 4116 untuk double-scan gate"
```

---

#### Task 1.2 — Migration index

**Files:** Create `backend/database/migrations/2026_12_17_100000_add_index_card_tx_card_gate_time.php`

**Step 1: Jalankan migration**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
/home/hype_amd/.local/bin/php artisan migrate --force
```

**Expected:** `2026_12_17_100000_add_index_card_tx_card_gate_time ... DONE`

**Step 2: Verifikasi index benar-benar ada**

```bash
/home/hype_amd/.local/bin/php artisan tinker --execute="
foreach(\DB::select(\"select indexname from pg_indexes where tablename='card_transactions' and indexname='ix_card_tx_card_gate_time'\") as \$r){ echo 'INDEX OK: '.\$r->indexname.PHP_EOL; }"
```

Expected: `INDEX OK: ix_card_tx_card_gate_time`

**Step 3: Test schema (TDD — tulis test dulu)**

```php
// backend/tests/Feature/Card/CardGateBalanceSchemaTest.php (tambah test baru)
public function test_index_anti_double_tap_ada(): void
{
    $idx = \DB::select(
        "select 1 from pg_indexes where tablename='card_transactions' and indexname='ix_card_tx_card_gate_time'"
    );
    $this->assertNotEmpty($idx, 'index ix_card_tx_card_gate_time wajib ada');
}
```

**Step 4: Commit**

```bash
git add backend/database/migrations/2026_12_17_100000_add_index_card_tx_card_gate_time.php backend/tests/Feature/Card/CardGateBalanceSchemaTest.php
git commit -m "feat(card): index (card_id, kode_gate, created_at) untuk guard anti-double-tap"
```

---

#### Task 1.3 — Guard double-scan di `CardGateService::deduct()`

**Files:** Modify `backend/app/Services/Card/CardGateService.php` ·
Test `backend/tests/Feature/Card/CardDoubleTapGuardTest.php`

**⭐ Semantik yang dikunci (penting — jangan diubah tanpa alasan):**

| # | Aturan | Perilaku |
|:--|:--|:--|
| G1 | `reff_no` **sama** | **Replay** ⇒ tidak potong lagi, `may_open_barrier=false`. (Sudah ada — E2E Fase 4 #4 terbukti `tx_reff_E2E-STEP4 = 1`) |
| G2 | `session_id` **sama** | **Replay** ⇒ tidak potong lagi, `may_open_barrier=false` |
| G3 | `reff_no` & `session_id` **beda**, tap sebelumnya < **5 detik** lalu, kartu & gate **sama** | **Double-scan** ⇒ tolak dengan kode `4116`, saldo tidak berubah, `may_open_barrier=false` |
| G4 | `reff_no` & `session_id` **beda**, tap sebelumnya ≥ 5 detik lalu | **Tap sah** ⇒ potong normal |

⭐ **Jendela 5 detik** dipilih karena: `CardReaderPoller` sudah tunggu kartu dicabut
(`cardRemovalTimeoutMs = 2500L`) ⇒ kartu tertinggal **tidak** memicu tap ulang dari sisi
device. Jendela server menutup kasus "pelanggan tap 2× dalam 1 detik" (double-scan
nyata) tanpa menolak tap sah kedua (mis. pelanggan keluar-masuk wahana).

⭐ **Kontrol** (dari populasi live, `card_transactions` 4 baris):

| Kontrol | Data | Harapan |
|:--|:--|:--|
| Positif (harus LOLOS) | `reff_no` & `session_id` baru, ≥5 detik dari tap sebelumnya | saldo berkurang 1× |
| Negatif (harus DITOLAK) | `reff_no` & `session_id` baru, <5 detik dari tap sebelumnya | kode `4116`, saldo **tidak** berubah |

**Step 1: Tulis test gagal**

```php
public function test_tap_kedua_dengan_reff_berbeda_dalam_5_detik_ditolak(): void
{
    $card = $this->makeCard(['balance_cached' => 100000]);

    // Tap pertama — sah.
    $r1 = $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', [
        'card_uid'   => $card->card_uid,
        'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
        'reff_no'    => 'REFF-DT-1',
        'session_id' => 'SES-DT-1',
    ]);
    $r1->assertStatus(200);
    $this->assertTrue($r1->json('data.may_open_barrier'));

    // Tap kedua — reff & session BERBEDA (kartu tertinggal / tap 2x cepat).
    $r2 = $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', [
        'card_uid'   => $card->card_uid,
        'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
        'reff_no'    => 'REFF-DT-2',
        'session_id' => 'SES-DT-2',
    ]);
    $r2->assertStatus(200);

    $this->assertSame(4116, $r2->json('response.code'), 'tap kedua <5 detik harus ditolak 4116');
    $this->assertFalse($r2->json('data.may_open_barrier'));
    // ⭐ Saldo TIDAK berubah — hanya 1 deduct.
    $this->assertSame(1, \App\Models\CardTransaction::where('card_id', $card->id)->count());
}

public function test_session_id_sama_menghasilkan_replay_bukan_double_scan(): void
{
    $card = $this->makeCard(['balance_cached' => 100000]);

    $body = [
        'card_uid'   => $card->card_uid,
        'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
        'reff_no'    => 'REFF-DT-3',
        'session_id' => 'SES-SAMA',
    ];

    $r1 = $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', $body);
    $r2 = $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', $body);

    $this->assertTrue($r1->json('data.may_open_barrier'));
    // ⭐ Replay ⇒ may_open_barrier false, TIDAK kode 4116 (itu untuk kasus berbeda).
    $this->assertFalse($r2->json('data.may_open_barrier'));
    $this->assertNotSame(4116, $r2->json('response.code'));
    $this->assertSame(1, \App\Models\CardTransaction::where('card_id', $card->id)->count());
}
```

**Step 2: Jalankan — harus FAIL**

Expected: `Failed asserting that 200 is identical to 4116` (tap kedua belum ditolak)

**Step 3: Implementasi**

⭐ **WAJIB DIBACA DULU — di mana guard harus diletakkan.**

Terverifikasi pada kode (17 Des 2026):

- `CardGateService::deduct()` (baris 83) **belum** dibungkus `DB::transaction()` sendiri.
- `CardLedger::mutate()` (baris 88) → `DB::transaction` (baris 123) + `lockForUpdate()` baris `Card` (baris 128).
- `CardLedger::mutatePerGate()` (baris 199) → `DB::transaction` (baris 222) + `lockForUpdate()` baris `Card` (baris ~240) + `lockForUpdate()` bucket `card_gate_balances` (baris ~290).
- Cek idempotency **sudah ada DI DALAM** transaksi ledger (baris 297–320) ⇒ `idempotency_key` aman dari race.

⇒ **Guard double-scan harus dievaluasi DI DALAM transaksi yang sama dengan debit.**
Kalau dicek di luar (read-then-write), dua request bersamaan bisa lolos ⇒ Hard Rule 11
dilanggar ("cek harus atomic, bukan read-then-write yang race").

⭐ **Pendekatan yang dipakai:** tambahkan parameter callback ke `CardLedger::mutatePerGate()`
— yaitu `?callable $guard = null` — yang dieksekusi **setelah** baris `Card` dan bucket
sudah terkunci (`lockForUpdate`) dan **sebelum** baris `CardTransaction::create()`.
Dengan begitu:
- `lockForUpdate` baris `Card` ⇒ request konkuren untuk kartu yang sama **berhenti**
  di lock ⇒ tidak ada race.
- Guard dieksekusi di dalam transaksi ⇒ lihat data yang sudah ter-commit.

Tambahkan ke `CardLedger`:

```php
    /**
     * @param callable|null $guard  Dieksekusi DI DALAM transaksi, setelah
     *                              baris Card & bucket terkunci, sebelum
     *                              transaksi ditulis. Dipakai guard
     *                              anti-double-scan (lihat CardGateService).
     */
    private function mutatePerGate(
        // ... parameter yang sudah ada ...
        ?callable $guard = null,
    ): array {
        return DB::transaction(function () use (/* ... */, $guard) {
            // ... lock baris Card ...
            // ... lock bucket ...
            // ... cek idempotency ...

            // ⭐⭐ GUARD — setelah lock, sebelum tulis.
            if ($guard !== null) {
                $guard($locked, $kodeGate, $type);
            }

            $prev = (int) $bucket->last_balance;
            // ... sisanya tidak berubah ...
        });
    }
```

Tambahkan ke `CardGateService`:

```php
    /**
     * ⭐ Jendela anti-double-scan (detik).
     *
     * Nilai 5 detik: `CardReaderPoller` sudah menunggu kartu dicabut
     * (`cardRemovalTimeoutMs = 2500L`) ⇒ kartu tertinggal tidak memicu
     * tap ulang dari device. Jendela ini menutup tap ganda yang SENGaja
     * (pelanggan tap 2x dalam 1 detik) tanpa menolak tap sah kedua.
     */
    public const DOUBLE_SCAN_WINDOW_SEC = 5;

    /**
     * ⭐⭐ GUARD ANTI-DOUBLE-SCAN — dipanggil dari dalam transaksi ledger.
     *
     * Dulu MIFARE counter di kartu yang mencegah tap ganda. Sekarang kartu
     * tidak pernah ditulis ⇒ proteksi WAJIB pindah ke server.
     *
     * @param Card      $locked   Baris Card yang sudah terkunci (lockForUpdate).
     * @param int       $kodeGate Gate tujuan.
     * @param string    $type     Jenis mutasi ('deduct'/'topup'/'refund').
     */
    private function assertNotDoubleScan(Card $locked, int $kodeGate, string $type): void
    {
        // ⭐ Hanya 'deduct' yang diblokir — 'refund' (rollback palang gagal)
        // TIDAK boleh memblokir tap berikutnya.
        if ($type !== 'deduct') {
            return;
        }

        $last = CardTransaction::query()
            ->where('card_id', (int) $locked->id)
            ->where('kode_gate', $kodeGate)
            ->where('transaction_type', 'deduct')
            ->orderByDesc('created_at')
            ->first();

        if (! $last) {
            return;
        }

        $lastAt = Carbon::parse($last->created_at);

        if ($lastAt->diffInSeconds(now()) >= self::DOUBLE_SCAN_WINDOW_SEC) {
            return; // ⭐ Tap sah (≥ 5 detik) — boleh potong.
        }

        throw PrepaidBusinessException::doubleScan(
            'Kartu baru saja dipakai di gerbang ini — tap kedua ditolak.'
        );
    }
```

Tambahkan factory di `backend/app/Exceptions/PrepaidBusinessException.php`
(⭐ namespace `App\Exceptions` — **bukan** `App\Support\Prepaid`; sudah diverifikasi):

```php
    /**
     * ⭐ Tap ganda di gate yang sama ditolak (Hard Rule 11).
     *
     * Dipakai `CardGateService::assertNotDoubleScan()`.
     */
    public static function doubleScan(string $message = 'Tap kedua ditolak.'): self
    {
        return new self($message, TicketingCode::ERROR_DOUBLE_SCAN);
    }
```

Lalu sambungkan di `CardGateService::deduct()` — teruskan guard ke ledger:

```php
        $result = $this->ledger->debit(
            card: $card,
            amount: $scope->fee,
            type: 'deduct',
            reffNo: $reffNo,
            terminalId: $terminalId,
            outletId: $ctx->outlet?->id,
            kodeGate: $scope->kodeGate,
            idempotencyKey: $idempotencyKey,
            deviceId: $ctx->terminal?->terminal_code,
            description: 'Deduct kartu di gate',
            // ⭐⭐ GUARD — dieksekusi di dalam transaksi ledger.
            guard: fn (Card $locked, int $kodeGate, string $type) =>
                $this->assertNotDoubleScan($locked, $kodeGate, $type),
        );
```

`CardLedger::debit()` (baris 69) meneruskan `$guard` ke `mutatePerGate()`.

⭐ **Teks pesan**: exception-butuh `TicketingCode::message()` fallback, jadi pesan
eksplisit di atas dipakai apa adanya.

**Step 4: Jalankan — harus PASS**

```bash
/home/hype_amd/.local/bin/php vendor/bin/phpunit --filter CardDoubleTapGuardTest
```

Expected: `OK (2 tests, N assertions)`

**Step 5: Regresi kartu — harus tetap hijau**

```bash
/home/hype_amd/.local/bin/php vendor/bin/phpunit --filter "CardWebApiTest|CardGateServiceTest|CardGatePerGateTest"
```

Expected: `OK` — khusus-nya `test_gate_deduct_may_open_barrier_only_after_success` & replay.

**Step 6: Commit**

```bash
git add backend/app/Services/Card/CardGateService.php backend/tests/Feature/Card/CardDoubleTapGuardTest.php
git commit -m "feat(card): guard anti-double-scan server-side (session_id + jendela 5 detik)"
```

---

#### Task 1.4 — `session_id` dari device (TIDAK PERLU UBAH KODE — VERIFIKASI SAJA)

**Files:** Verify only — `backend/app/Services/Card/CardGateService.php`

⭐ **Terverifikasi (17 Des 2026)** — `sessionIdFor()` sudah membaca `session_id` dari
payload dengan fallback `'SES-'.$reffNo`:

```php
// app/Services/Card/CardGateService.php baris 325-330
private function sessionIdFor(array $p, string $reffNo): string
{
    $sessionId = trim((string) (self::field($p, 'session_id') ?? ''));

    return $sessionId !== '' ? $sessionId : 'SES-'.$reffNo;
}
```

⇒ **Tidak ada perubahan kode yang diperlukan.** Device cukup mengirim `session_id`
di payload deduct.

**Step 1: Tulis test — mengunci perilaku yang sudah ada**

```php
public function test_session_id_dari_payload_dipakai(): void
{
    $card = $this->makeCard(['balance_cached' => 100000]);
    $r = $this->actingAs($this->admin)->postJson('/api/web/gate/card/deduct', [
        'card_uid'   => $card->card_uid,
        'terminal'   => 'pos-taman-kyai-langgeng-1-0051',
        'reff_no'    => 'REFF-SES-1',
        'session_id' => 'SES-EXPLICIT-123',
    ]);
    $this->assertSame('SES-EXPLICIT-123', $r->json('data.session_id'));
}
```

⭐ **Catatan route:** route web untuk gate kartu ada di `routes/web.php` baris 119
(`Route::post('/card/deduct', [GateWebController::class, 'cardDeduct'])`) di dalam
prefix `api/web/gate` — **bukan** `/api/web/gate/card/deduct` yang saya tulis di atas.
Path lengkapnya: **`POST /api/web/gate/card/deduct`**. Middleware: `permission:transaction.redeem`
+ `license`.

**Step 2: Jalankan → harus PASS (fitur sudah ada, test ini mengunci perilaku)**

**Step 3: Commit**

```bash
git add backend/tests/Feature/Card/CardDoubleTapGuardTest.php
git commit -m "test(card): kunci session_id dari payload dipakai untuk dedup"
```

---

### Fase 2 — Endpoint device-auth untuk Gate

#### Task 2.1 — `GateCardController`

**Files:** Create `backend/app/Http/Controllers/Api/Gate/GateCardController.php`

**Kontrak response:** prefix `dolan/v1` ⇒ **`DolanResponse`** (`response.code`, HTTP 200
untuk error bisnis). Prefix `api/v1` ⇒ `PrepaidResponse`. **Jangan campur.**

**Step 1: Tulis test gagal**

```php
// backend/tests/Feature/Device/GateCardDeviceApiTest.php
public function test_deduct_tanpa_device_token_ditolak(): void
{
    $r = $this->postJson('/dolan/v1/card/deduct', [
        'card_uid' => 'ABCDEF0123',
        'reff_no'  => 'X1',
    ]);
    $r->assertStatus(401);
}

public function test_deduct_dengan_device_token_memotong_server(): void
{
    $card = $this->makeCard(['balance_cached' => 100000]);

    $r = $this->withDeviceToken()->postJson('/dolan/v1/card/deduct', [
        'card_uid' => $card->card_uid,
        'reff_no'  => 'DEV-DEDUCT-1',
    ]);

    $r->assertStatus(200);
    $this->assertTrue($r->json('data.may_open_barrier'));
    // ⭐ Saldo SERVER yang berubah — bukan kartu.
    $this->assertLessThan(100000, (int) $card->fresh()->balance_cached);
}
```

**Step 2: Jalankan — harus FAIL (route belum ada → 404)**

**Step 3: Implementasi controller**

```php
<?php

namespace App\Http\Controllers\Api\Gate;

use App\Http\Controllers\Controller;
use App\Exceptions\PrepaidBusinessException;
use App\Models\Merchant;
use App\Models\Terminal;
use App\Services\Card\CardGateService;
use App\Services\Prepaid\PrepaidContext;
use App\Support\Gate\DolanResponse;
use Illuminate\Http\Request;

/**
 * ⭐⭐⭐ ENDPOINT KARTU UNTUK DEVICE GATE — server-authoritative.
 *
 * Berbeda dengan `GateWebController` (session auth, untuk panel web):
 * controller ini memakai **device.auth** — identitas terminal & merchant
 * diambil dari **kredensial device**, BUKAN dari payload.
 *
 * ⭐ `kode_gate` TIDAK pernah diambil dari payload device — selalu dari
 * mapping `gate_sectors` via `CardGateService::forTerminal()` (fail-closed).
 */
class GateCardController extends Controller
{
    public function __construct(private readonly CardGateService $cards) {}

    /** Baca saldo bucket gate (tidak mengubah apa pun). */
    public function inquiry(Request $request): JsonResponse
    {
        $ctx = $this->context($request);
        if ($ctx === null) {
            return DolanResponse::protocol(401, 'Terminal tidak valid atau tidak aktif');
        }

        try {
            $data = $this->cards->inquiry($request->all(), $ctx, (int) $ctx->terminal->id);
        } catch (PrepaidBusinessException $e) {
            return DolanResponse::business($e->ticketingCode, $e->getMessage());
        }

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $data);
    }

    /** Potong saldo server. `may_open_barrier` = izin buka palang. */
    public function deduct(Request $request): JsonResponse
    {
        $ctx = $this->context($request);
        if ($ctx === null) {
            return DolanResponse::protocol(401, 'Terminal tidak valid atau tidak aktif');
        }

        try {
            $data = $this->cards->deduct($request->all(), $ctx, (int) $ctx->terminal->id);
        } catch (PrepaidBusinessException $e) {
            // ⭐ Gagal ⇒ palang TIDAK boleh dibuka.
            return DolanResponse::business($e->ticketingCode, $e->getMessage(), [
                'may_open_barrier' => false,
            ]);
        }

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $data + [
            'may_open_barrier' => true,
        ]);
    }

    /** Konteks prepaid dari kredensial device — merchant TAK bisa dari payload. */
    private function context(Request $request): ?PrepaidContext
    {
        $terminal = $request->attributes->get('gate_terminal');
        if (! $terminal instanceof Terminal || ! $terminal->active) {
            return null;
        }

        $merchant = Merchant::query()->find($terminal->merchant_id);
        if (! $merchant) {
            return null;
        }

        return new PrepaidContext($merchant, null, $terminal);
    }
}
```

**Step 4: Daftarkan route**

Di `backend/routes/gate.php`, **dalam** group `device.auth`:

```php
    Route::post('/dolan/v1/card/inquiry', [GateCardController::class, 'inquiry']);
    Route::post('/dolan/v1/card/deduct',  [GateCardController::class, 'deduct']);
    Route::post('/dolan/v1/card/rollback', [GateCardController::class, 'rollback']);
```

**Step 4b: Tambah method `rollback()` di controller**

⭐ `CardGateService::rollback()` **sudah ada** (baris 183) dan sudah memakai
`scopedIdempotencyKey('cardgate-refund:'.$reffNo, $scope->kodeGate)` ⇒ refund
mengembali ke bucket gate yang **sama** (bukan bucket global). Yang dibutuhkan
hanya pembungkus HTTP:

```php
    /**
     * ⭐ Rollback — palang gagal dibuka ⇒ kembalikan saldo ke bucket yang sama.
     *
     * `CardGateService::rollback()` sudah idempoten per `reff_no`.
     */
    public function rollback(Request $request): JsonResponse
    {
        $ctx = $this->context($request);
        if ($ctx === null) {
            return DolanResponse::protocol(401, 'Terminal tidak valid atau tidak aktif');
        }

        try {
            $data = $this->cards->rollback($request->all(), $ctx, (int) $ctx->terminal->id);
        } catch (PrepaidBusinessException $e) {
            return DolanResponse::business($e->ticketingCode, $e->getMessage());
        }

        return DolanResponse::business(DolanResponse::RC_OK, 'OK', $data);
    }
```

⭐ **Signature `CardGateService::rollback()` sudah DIVERIFIKASI (17 Des 2026):**

```php
public function rollback(array $p, PrepaidContext $ctx, int $terminalId): array
```

⇒ identik dengan `deduct()`. Return:
`array{card_id:int, card_uid:string, kode_gate:int, refunded:int, balance_after:int, reff_no:string}`.

⭐ Perilaku penting yang sudah terverifikasi:
- `reff_no` **wajib** — kosong ⇒ `PrepaidBusinessException(ERROR_HOST_VALIDATION_FAILED, 'reff_no wajib diisi untuk rollback')`.
- Idempotency: `cardgate:{reffNo}` (deduct) & `cardgate-refund:{reffNo}` (refund), keduanya di-scope per `kode_gate` ⇒ rollback **tidak** bisa mengembalikan ke bucket gate lain.
- `findCard($p, $ctx)` ⇒ rollback juga butuh `card_uid` di payload.

**Step 5: Jalankan — harus PASS**

```bash
/home/hype_amd/.local/bin/php vendor/bin/phpunit --filter GateCardDeviceApiTest
```

Expected: `OK (N tests, N assertions)`

**Step 6: Commit**

```bash
git add backend/app/Http/Controllers/Api/Gate/GateCardController.php backend/routes/gate.php backend/tests/Feature/Device/GateCardDeviceApiTest.php
git commit -m "feat(gate): endpoint device-auth /dolan/v1/card/{inquiry,deduct} (server-authoritative)"
```

---

#### Task 2.2 — Tutup temuan keamanan `api/v1/*` tanpa `device.auth`

> ✅ **SELESAI 18 Des 2026** — commit `9bf64a5`.
> Middleware `vendor.device` (`AuthenticateVendorDevice`) + `PrepaidContext`
> prioritaskan merchant server. Test: `VendorDeviceSessionTest` 8/8.
> Regresi: full backend **779 tests / 2932 assertions — 0 failure, 0 error**.

**Files:** Modify `backend/routes/prepaid.php`

**⭐ Kenapa:** ditemukan 17 Des 2026 — `POST /api/v1/deduct` **tanpa token** diproses
sampai "Card not found" (auth tak dicek). `Proposal-...md` §5.5 sudah menandai ini wajib.

**⚠️ Risiko kompatibilitas:** `api/v1/*` dipakai **APK loket existing** di lapangan
(`Recon-Tablet-Vendor-Dependency.md`: top-up inquiry via `api-url`). Menambahkan
`device.auth` **PATUT** cek apakah APK lama mengirim `X-Device-Token`.

**Step 1: Probe perilaku device lama (read-only, lewat DEX/dex)**

```bash
cd /home/hype_amd/workspace/ticketing-wahana
grep -rn "X-Device-Token\|debugToken\|debug_token" vendor/ 2>/dev/null | head -10
```

**Step 2: Tulis test**

```php
public function test_api_v1_deduct_tanpa_token_ditolak(): void
{
    $r = $this->postJson('/api/v1/deduct', [
        'mid' => 'taman-kyai-langgeng', 'tid' => 'pos-taman-kyai-langgeng-1-0051',
        'card_number' => 'ZZZ', 'amount' => 1000,
    ]);
    $this->assertSame(401, $r->getStatusCode(), 'api/v1/deduct wajib device-auth');
}
```

**Step 3: Implementasi — `device.auth` pada endpoint mutasi**

```php
    // ⭐⭐ MUTASI WAJIB device-auth (temuan keamanan 17 Des 2026).
    // Tanpa ini: `POST /api/v1/deduct` tanpa token diproses sampai
    // "Card not found" ⇒ auth TIDAK dicek.
    Route::middleware('device.auth')->group(function () {
        Route::post('/topup-inquiry', [PrepaidController::class, 'inquiry']);
        Route::post('/topup-confirm', [PrepaidController::class, 'confirm']);
        Route::post('/deduct',         [PrepaidController::class, 'deduct']);
        Route::post('/pos/refund',     [PrepaidController::class, 'refund']);
        Route::post('/card-validation',[PrepaidController::class, 'cardValidation']);
    });
```

**Step 4: Verifikasi probe yang tadi GAGAL**

```bash
curl -s -o /dev/null -w "HTTP %{http_code}\n" -X POST http://127.0.0.1:8010/api/v1/deduct \
  -H 'Content-Type: application/json' -d '{"mid":"taman-kyai-langgeng","tid":"pos-taman-kyai-langgeng-1-0051","card_number":"ZZZ","amount":1000}'
```

Expected: `HTTP 401` (sebelumnya `HTTP 200` + `{"code":65488,"message":"Card not found"}`)

**Step 5: Regresi — device existing**

```bash
/home/hype_amd/.local/bin/php vendor/bin/phpunit --filter "PrepaidApiTest|PrepaidControllerTest|CardWebApiTest"
```

Expected: `OK`. **Kalau ada yang FAIL** ⇒ `api/v1` tidak kompatibel dengan device lama
⇒ **STOP**, laporkan ke Aji, jangan dipaksa.

**Step 6: Commit**

```bash
git add backend/routes/prepaid.php backend/tests/Feature/
git commit -m "fix(security): device.auth pada endpoint mutasi api/v1 (temuan P0 17 Des)"
```

---

#### Task 2.3 — Default persona kartu saat registrasi

**Files:** Modify `backend/app/Services/Card/CardRegistrationService.php`

**⭐ Kenapa:** tanpa aktivasi, `card_expirity` tak terbaca dari kartu. `assertUsable()`
**hanya** cek expiry bila kolom terisi ⇒ kolom kosong = proteksi expiry MATI.

**Step 1: Tulis test gagal**

```php
public function test_registrasi_mengisi_expiry_card_type_dan_reg_db_default(): void
{
    $card = $this->register(['card_uid' => 'AA11BB22CC33']);

    $this->assertNotNull($card->card_expirity, 'expiry wajib terisi');
    $this->assertSame(3, (int) $card->card_type, 'card_type default 3 (tipe persona vendor)');
    $this->assertMatchesRegularExpression('/^\d{16}$/', (string) $card->reg_db);
}
```

**Step 2: Implementasi**

```php
        // ⭐⭐ DEFAULT PERSONA (K-C — 17 Des 2026).
        //
        // Tanpa aktivasi kartu, persona tak terbaca dari kartu ⇒ server
        // yang mengisinya. `card_expirity` WAJIB terisi, karena
        // `TopupService::assertUsable()` hanya memproteksi expiry bila
        // kolom ini tidak kosong.
        $expiry = trim((string) (self::field($p, 'card_expirity') ?? ''));
        $expiry = $expiry !== ''
            ? Carbon::parse($expiry)->format('Y-m-d')
            : now()->addYear()->format('Y-m-d');

        // ⭐ `card_type` default 3 = tipe persona vendor (kontrak ke vendor).
        $cardType = self::field($p, 'card_type');
        $cardType = ($cardType === null || $cardType === '') ? 3 : (int) $cardType;

        // ⭐ `reg_db` = 16 digit (epoch detik + 6 nol) — penanda "terdaftar sejak".
        $regDb = trim((string) (self::field($p, 'reg_db') ?? ''));
        $regDb = $regDb !== '' ? $regDb : sprintf('%d000000', time());
```

Lalu pakai variabel tersebut di `Card::create([...])`.

**Step 3: Jalankan → PASS · Step 4: Commit**

```bash
git add backend/app/Services/Card/CardRegistrationService.php backend/tests/Feature/Card/CardRegistrationServiceTest.php
git commit -m "feat(card): default persona server saat registrasi (expiry 1 thn, card_type 3, reg_db epoch)"
```

---

### Fase 3 — Device Gate: server-authoritative (TDD)

#### Task 3.1 — Kontrak API di `:shared`

**Files:** Modify `device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidApi.kt`
+ `PrepaidDtos.kt`
Test: **BARU** `device-apps/shared/src/test/java/id/mdd/ticketing/shared/api/GateCardApiContractTest.kt`

⭐ **Pola existing yang terverifikasi** (`PrepaidApi.kt`): `@POST("api/v1/...")` +
`suspend fun x(@Body body: X): ApiEnvelope<DataX>`. `ApiEnvelope<T>` punya
`data: T?`, `response: ApiResponse?` (`code`, `message`), `errors: List<ApiError>`.

⭐ **⭐ PENTING — prefix path.** Device `PrepaidApi` memakai prefix **`api/v1/`**
(RELATIF ke base URL). Endpoint baru kita buat di prefix **`dolan/v1/`** (prefix
`/dolan/v1` di server). ⇒ Path di Retrofit = **`dolan/v1/card/deduct`** (tanpa
leading slash, tanpa `api/`). Sama seperti `PrepaidController` sudah punya
`@POST("dolan/v1/edc/card-history")` (terverifikasi di `routes/prepaid.php` baris 40).

**Step 1: Tulis test gagal**

```kotlin
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.PrepaidApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.http.POST

class GateCardApiContractTest {
    @Test
    fun `endpoint kartu gate ada di PrepaidApi`() {
        val methods = PrepaidApi::class.java.methods.map { it.name }.toSet()
        assertTrue("cardInquiry harus ada", methods.contains("cardInquiry"))
        assertTrue("cardDeduct harus ada", methods.contains("cardDeduct"))
        assertTrue("cardRollback harus ada", methods.contains("cardRollback"))
    }

    @Test
    fun `path endpoint kartu gate benar`() {
        val ann = PrepaidApi::class.java.getMethod("cardDeduct", GateCardDeductRequest::class.java)
            .getAnnotation(POST::class.java)
        assertEquals("dolan/v1/card/deduct", ann.value)
    }
}
```

**Step 2: Implementasi DTO**

```kotlin
@Serializable
data class GateCardInquiryRequest(
    @SerialName("card_uid") val cardUid: String,
    @SerialName("tid") val tid: String = "",
)

@Serializable
data class GateCardDeductRequest(
    @SerialName("card_uid") val cardUid: String,
    @SerialName("reff_no") val reffNo: String,
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("tid") val tid: String = "",
)

@Serializable
data class GateCardRollbackRequest(
    @SerialName("card_uid") val cardUid: String,
    @SerialName("reff_no") val reffNo: String,
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("tid") val tid: String = "",
)

@Serializable
data class GateCardData(
    @SerialName("card_id") val cardId: Int = 0,
    @SerialName("card_uid") val cardUid: String = "",
    @SerialName("card_number") val cardNumber: String? = null,
    @SerialName("kode_gate") val kodeGate: Int = 0,
    @SerialName("balance_before") val balanceBefore: Int = 0,
    @SerialName("balance_after") val balanceAfter: Int = 0,
    @SerialName("fee") val fee: Int = 0,
    @SerialName("sufficient") val sufficient: Boolean = false,
    @SerialName("quota_remaining") val quotaRemaining: Int? = null,
    @SerialName("may_open_barrier") val mayOpenBarrier: Boolean = false,
    @SerialName("session_id") val sessionId: String = "",
    @SerialName("reff_no") val reffNo: String = "",
)
```

⭐ **Nama field response backend sudah terverifikasi** dari `CardGateService::deduct()`:
`card_id`, `card_uid`, `kode_gate`, `balance_before`, `balance_after`, `fee`,
`quota_remaining`, `may_open_barrier`, `session_id`, `reff_no`.

⭐ **⭐ `inquiry()` return shape berbeda dari `deduct()`** (terverifikasi baris 58–68):
`inquiry()` mengembalikan `card_uid`, `card_number`, `kode_gate`, `balance_before`,
`fee`, `balance_after`, **`sufficient`**, `quota_remaining` — **TIDAK** punya
`may_open_barrier`, `session_id`, `reff_no`.
⇒ Karena itu `GateCardData` dipakai untuk kedua endpoint dengan default
(`may_open_barrier=false`, `session_id=""`, `reff_no=""`) — field yang tidak dikirim
server akan memakai nilai default. `sufficient` **wajib** ada di DTO (hanya di inquiry).

```kotlin
    /** ⭐ Endpoint kartu gate — server-authoritative (device.auth). */
    @POST("dolan/v1/card/inquiry")
    suspend fun cardInquiry(@Body body: GateCardInquiryRequest): ApiEnvelope<GateCardData>

    @POST("dolan/v1/card/deduct")
    suspend fun cardDeduct(@Body body: GateCardDeductRequest): ApiEnvelope<GateCardData>

    @POST("dolan/v1/card/rollback")
    suspend fun cardRollback(@Body body: GateCardRollbackRequest): ApiEnvelope<GateCardData>
```

⭐ `quota_remaining` nullable karena `GateScope::remainingQuota()` mengembalikan
`?int` (`null` kalau `fee <= 0` atau saldo negatif — terverifikasi di `GateScope.php`
baris 33).

**Step 3: Jalankan — harus PASS**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
/home/hype_amd/gradle-8.13/bin/gradle :shared:testDebugUnitTest --tests "*GateCardApiContractTest" --no-daemon --console=plain
```

**Step 4: Commit**

```bash
git add device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/ \
        device-apps/shared/src/test/java/id/mdd/ticketing/shared/api/
git commit -m "feat(shared): kontrak API kartu gate (dolan/v1/card/{inquiry,deduct,rollback})"
```

---

#### Task 3.2 — `CardStage.SYNC` (nilai enum baru)

**Files:** Modify `device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/CardGateFlow.kt`

⭐ **Terverifikasi (17 Des 2026):** enum `CardStage` saat ini =
`READ | DEDUCT | BARRIER | RECORD | ROLLBACK | DEVICE_KEY`.
`RECORD` = "Mencatat transaksi lokal" — yang justru dihapus di plan ini.
Maka perlu nilai baru untuk "menunggu jawaban server".

**Step 1: Tambah nilai enum**

```kotlin
    /**
     * ⭐⭐⭐ Menunggu jawaban server (deduct / inquiry).
     *
     *Menggantikan nilai `RECORD` yang artinya "mencatat transaksi lokal" — recording
     * lokal sudah dihapus karena server yang otoritatif.
     */
    SYNC,
```

**Step 2: Jalankan regresi gate**

```bash
/home/hype_amd/gradle-8.13/bin/gradle :gate:testDebugUnitTest --no-daemon --console=plain
```

⭐ Menambah nilai enum bersifat **additive** — switch statement yang exhaustive di
Kotlin akan complains, jadi perbaiki bersama semua `when` yang memproses `CardStage`.

**Step 3: Commit**

```bash
git add device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/CardGateFlow.kt
git commit -m "feat(gate): tambah CardStage.SYNC (menunggu jawaban server)"
```

---

#### Task 3.3 — `GateCardCoordinator`: UID → server deduct

**Files:** Modify `device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/GateCardCoordinator.kt`
Test: **BARU** `device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/GateCardCoordinatorServerTest.kt`

**⭐ PERUBAHAN INTI. Perilaku baru:**

```
SEBELUM: processTap() → cardService.deduct() [TULIS KARTU] → barrier → sync async
SESUDAH: processTap() → reader.findCard() [BACA UID]
                            → api.cardDeduct() [SERVER POTONG]
                            → barrier kalau may_open_barrier
```

⭐ **Signature existing yang terverifikasi (17 Des 2026):**
- `TapOutcome(state, balanceBefore: Int?, balanceAfter: Int?, fee: Int, uidHex: String?)`
- `processTap(timeoutMs: Int = 5000, expectedUidHex: String? = null)`
- `CardGateState.Deducted(uidHex, balanceBefore, balanceAfter, fee, counter)` — 5 argumen
- `CardGateState.RolledBack(uidHex, restoredBalance)` — 2 argumen
- `CardGateState.Error(code: Int, message: String, stage: CardStage)`
- `TicketingCode.DEVICE_KEY_NOT_READY = 20490` (device-side)

**Step 1: Tulis test gagal**

```kotlin
class GateCardCoordinatorServerTest {
    private val reader = FakeCardReader()
    private val api = FakeGateCardApi()
    private var opened = false

    private fun coordinator(api: FakeGateCardApi = this.api) = GateCardCoordinator(
        reader = reader,
        gateApi = api,
        openBarrier = { opened = true; true },
        deviceReady = { true },
    )

    @Test
    fun `tap membaca UID lalu deduct ke server dan palang dibuka`() {
        val outcome = coordinator().processTap()

        assertTrue(opened)
        assertEquals(1, api.deductCalls)
        assertEquals("AABBCCDDEEFF", api.lastCardUid)
        assertEquals(50_000, outcome.balanceAfter)
    }

    @Test
    fun `tap gagal saat server unreachable TIDAK buka palang`() {
        val outcome = coordinator(FakeGateCardApi(failWith = SocketTimeoutException("timeout")))
            .processTap()

        assertFalse(opened)
        assertTrue(outcome.state is CardGateState.Error)
    }

    @Test
    fun `server menolak double scan TIDAK buka palang`() {
        api.deductResult = GateCardData(mayOpenBarrier = false, fee = 50_000)
        val outcome = coordinator().processTap()

        assertFalse(opened)
    }
}
```

**Step 2: Jalankan — harus FAIL (koordinator masih signature lama)**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
/home/hype_amd/gradle-8.13/bin/gradle :gate:testDebugUnitTest --tests "*GateCardCoordinatorServerTest" --no-daemon --console=plain
```

**Step 3: Implementasi**

Ganti dependency coordinator:

```kotlin
class GateCardCoordinator(
    /** ⭐ Reader HANYA untuk baca UID — tidak pernah menulis kartu. */
    private val reader: CardReader,
    /** ⭐ Server = sumber kebenaran saldo. */
    private val gateApi: GateCardApi,
    /** Aksi buka palang. Return true kalau berhasil. */
    private val openBarrier: () -> Boolean,
    private val deviceReady: () -> Boolean = { false },
)
```

`processTap()` baru:

```kotlin
    fun processTap(timeoutMs: Int = 5000): TapOutcome {
        // ── LANGKAH 0: fail-closed kunci perangkat ────────────────────
        if (!deviceReady()) {
            return TapOutcome(
                state = CardGateState.Error(
                    code = TicketingCode.DEVICE_KEY_NOT_READY,
                    message = "Kunci perangkat belum terverifikasi — gerbang menolak tap.",
                    stage = CardStage.DEVICE_KEY,
                ),
            )
        }

        // ── LANGKAH 1: BACA UID saja (TIDAK menulis kartu) ───────────
        val uid = try {
            reader.findCard(timeoutMs)?.uid?.toHexString()?.uppercase()
        } catch (e: Exception) {
            null
        } ?: return TapOutcome(
            state = CardGateState.Error(
                code = TicketingCode.ERROR_INVALID_CARD,
                message = "Kartu tidak terbaca — tap ulang.",
                stage = CardStage.READ,
            ),
            uidHex = null,
        )

        // ── LANGKAH 2: DEDUCT DI SERVER (otoritatif) ──────────────────
        val reffNo = "GATE-${System.currentTimeMillis()}-$uid"
        val sessionId = "SES-$reffNo"

        val result = try {
            gateApi.deduct(GateCardDeductRequest(
                cardUid = uid, reffNo = reffNo, sessionId = sessionId,
            ))
        } catch (e: Exception) {
            // ⭐ K-A1 fail-closed: server tak terjangkau ⇒ tolak tap.
            return TapOutcome(
                state = CardGateState.Error(
                    code = TicketingCode.ERROR_HOST_VALIDATION_FAILED,
                    message = "Server tidak terjangkau — gerbang menolak tap.",
                    stage = CardStage.SYNC,
                ),
                uidHex = uid,
            )
        }

        val data = result.data
        if (data == null || !data.mayOpenBarrier) {
            return TapOutcome(
                state = CardGateState.Error(
                    code = result.response?.code ?: TicketingCode.ERROR_UNKNOWN,
                    message = result.response?.message ?: "Deduct ditolak server.",
                    stage = CardStage.DEDUCT,
                ),
                uidHex = uid,
                balanceAfter = data?.balanceAfter,
                fee = data?.fee ?: 0,
            )
        }

        // ── LANGKAH 3: BUKA PALANG ────────────────────────────────────
        val opened = openBarrier()
        if (!opened) {
            // ⭐ Rollback: kembalikan saldo ke bucket yang sama (server).
            gateApi.rollback(GateCardRollbackRequest(
                cardUid = uid, reffNo = reffNo, sessionId = sessionId,
            ))
            return TapOutcome(
                state = CardGateState.RolledBack(
                    uidHex = uid,
                    restoredBalance = data.balanceAfter,
                ),
                balanceAfter = data.balanceAfter,
                fee = data.fee,
                uidHex = uid,
            )
        }

        return TapOutcome(
            state = CardGateState.Deducted(
                uidHex = uid,
                balanceBefore = data.balanceBefore,
                balanceAfter = data.balanceAfter,
                fee = data.fee,
                counter = 0,
            ),
            balanceBefore = data.balanceBefore,
            balanceAfter = data.balanceAfter,
            fee = data.fee,
            uidHex = uid,
        )
    }
```

⭐ **CATATAN PENTING — apa yang TIDAK boleh ikut hilang:**
- `deviceReady()` fail-closed **tetap** (kunci perangkat).
- `openBarrier()` **tetap** — palang tetap dikontrol device.
- `readCard`/`writeBlock` **tidak pernah** dipanggil. `cardService.deduct()` **DIHAPUS**
  dari file ini.

**Step 4: Jalankan — harus PASS**

```bash
/home/hype_amd/gradle-8.13/bin/gradle :gate:testDebugUnitTest --tests "*GateCardCoordinatorServerTest" --no-daemon --console=plain
```

**Step 5: Test lama yang harus ikut adaptsi**

`GateCardCoordinatorTest.kt` (test lama) menguji "potong di kartu". **GANTI** isi file
itu dengan test server-authoritative (keep nama file, ganti isi) — supaya tidak ada dua
file menguji coordinator yang kontranya beda.

⭐ **PENTING**: baca dulu signature `processTap()` existing & `expectedUidHex`
karena ada parameter itu di kode lama — putuskan apakah masih dipakai (UI mungkin
menerima UID dari server saat mode "kartu dépôt"). **Jangan dihapus tanpa cek** pemanggilnya.

**Step 6: Regresi gate**

```bash
/home/hype_amd/gradle-8.13/bin/gradle :gate:testDebugUnitTest --no-daemon --console=plain
```

**Step 7: Commit**

```bash
git add device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/GateCardCoordinator.kt \
        device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/
git commit -m "feat(gate): coordinator tap server-authoritative (baca UID, deduct server, nol write kartu)"
```

---

#### Task 3.4 — `GateViewModel` + wiring

**Files:** Modify `device-apps/gate/src/main/java/id/mdd/ticketing/gate/ui/GateViewModel.kt`
+ `data/PrepaidDeductSync.kt` (hapus) + `MainActivity.kt`

**Step 1: Hapus jalur sync async**

Di `GateViewModel`:
- Hapus field `deductSync: GateDeductSync?` & parameter constructor-nya.
- Hapus fungsi `syncDeductToServer()` **seluruhnya**.
- Di `onCardTapped()`: hapus pemanggilan `syncDeductToServer(tap)` — deduct sudah
  terjadi di server saat `processTap`.

**Step 2: Hapus `PrepaidDeductSync.kt`**

```bash
git rm device-apps/gate/src/main/java/id/mdd/ticketing/gate/data/PrepaidDeductSync.kt
```

**Step 3: Wiring di `MainActivity`**

Ganti `GateCardCoordinator(cardService = ...)` menjadi yang baru: reader + `gateApi`.

**Step 4: Jalankan regresi**

```bash
/home/hype_amd/gradle-8.13/bin/gradle :gate:testDebugUnitTest --no-daemon --console=plain
```

**Step 5: Commit**

```bash
git add device-apps/gate/
git commit -m "feat(gate): hapus sync deduct async (server sudah otoritatif) + wiring baru"
```

---

### Fase 4 — Device Loket: nol write (TDD)

#### Task 4.1 — `LoketCardCoordinator`: konfirmasi tanpa tulis kartu

**Files:** Modify `device-apps/loket/src/main/java/id/mdd/ticketing/loket/domain/LoketCardCoordinator.kt`
Test: **BARU** `device-apps/loket/src/test/java/id/mdd/ticketing/loket/domain/LoketCardCoordinatorServerTest.kt`

**Step 1: Tulis test gagal**

```kotlin
class LoketCardCoordinatorServerTest {
    @Test
    fun `konfirmasi top up TIDAK menulis ke kartu`() {
        val reader = FakeCardReader()
        val coordinator = LoketCardCoordinator(reader = reader, deviceReady = { true })

        val outcome = coordinator.confirmTopUp(amount = 50_000)

        assertTrue(outcome.success)
        assertEquals(0, reader.writeBlockCalls, "TIDAK boleh ada writeBlock sama sekali")
    }

    @Test
    fun `registrasi membaca UID tanpa aktivasi dan tanpa tulis kartu`() {
        val reader = FakeCardReader()
        val coordinator = LoketCardCoordinator(reader = reader, deviceReady = { true })

        val reg = coordinator.registerCard()

        assertEquals("AABBCCDDEEFF", reg?.cardUidHex)
        assertEquals(0, reader.writeBlockCalls, "registrasi juga TIDAK boleh menulis kartu")
        assertEquals(0, reader.activateCalls, "aktivasi kartu dihapus (K-C)")
    }
}
```

**Step 2: Implementasi**

- `writeTopUpToCard()` — **hapus** dari jalur konfirmasi. (Metodenya boleh dihapus
  seluruhnya; kalau masih dipakai test lama, adaptasi test.)
- `registerCard()` — ubah jadi: `detectCard()` → UID → **tanpa** `activator.activate()`,
  **tanpa** `readPersonaProfile()`, **tanpa** baca saldo. Kembalikan UID + nomor saja.
- `refundToCard()` / `restoreAfterFailedDeduct()` — **hapus** (tidak ada lagi refund ke
  kartu; refund server-side handled backend).

⭐ **PENTING — baca signature existing dulu.** `registerCard()` & `confirmTopUp()`
di kode lama punya signature & return type sendiri. **Baca file aslinya** sebelum
menulis ulang, jangan menebak. Yang pasti: `registerCard()` sekarang memanggil
`activator.activate()` + `readPersonaProfile()` — dua-duanya dihapus.

**Step 3: Jalankan → PASS**

```bash
/home/hype_amd/gradle-8.13/bin/gradle :loket:testDebugUnitTest --tests "*LoketCardCoordinatorServerTest" --no-daemon --console=plain
```

**Step 4: Adaptasi test lama** — `LoketCardCoordinatorTest.kt` & `LoketTopUpOrderingTest.kt`
menguji "kartu dulu, server susul". **Ganti** dengan test server-side (nama file tetap).

**Step 5: Commit**

```bash
git add device-apps/loket/
git commit -m "feat(loket): konfirmasi top up tanpa tulis kartu (server-authoritative)"
```

---

#### Task 4.2 — `LoketViewModel.confirmTopup()` & registrasi

**Files:** Modify `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt`

**Step 1: `confirmTopup()` — hapus "Langkah 1: tulis kartu"**

Langkah "1. TULIS KARTU (dulu)" **dihapus**; sisanya (kirim `POST /topup-confirm`) tetap.
`coordinator == null` ⇒ **tidak lagi** memblokir (tidak ada lagi yang perlu reader untuk
top-up).

**Step 2: `registerCard()` — tanpa aktivasi**

Kirim `POST /card/register` dengan:
- `card_uid` = UID terbaca (**wajib**)
- `card_number` = nomor yang diketik operator (boleh kosong)
- `reg_db` / `card_type` / `card_expirity` — **tidak lagi** dari kartu; biarkan kosong ⇒
  server isi default (Task 2.3).

⭐ **Penting:** `RegisterCardRequest` di `PrepaidDtos.kt` **sudah punya** field
`reg_db`, `card_type`, `card_expirity` (terverifikasi baris 105–121) ⇒ **tidak perlu
ubah DTO**, cukup berhenti mengirim nilai yang dibaca dari kartu.

**Step 3: Jalankan → PASS · Step 4: Commit**

```bash
git add device-apps/loket/
git commit -m "feat(loket): registrasi kartu tanpa aktivasi (persona dari server)"
```

---

### Fase 5 — Verifikasi end-to-end & bersih-bersih

#### Task 5.1 — E2E HTTP terisolasi (DB test, bukan live)

**Files:** Create `backend/tests/Feature/Card/GateCardE2EServerTest.php`
(atau skrip `/home/hype_amd/.hermes/profiles/ticketing/cache/scratch/p7_card_token_e2e.php`)

**Skenario wajib (mengikuti E2E Fase 4, tapi tanpa kartu):**

| # | Skenario | Expectasi |
|:--|:--|:--|
| E1 | Register kartu (UID) → inquiry | `approval_code` ada, saldo **belum** berubah |
| E2 | Top-up confirm | saldo bucket naik **1×** |
| E3 | Top-up confirm lagi dengan `approval_code` sama | saldo **tidak** naik lagi |
| E4 | Gate deduct | saldo bucket turun, `may_open_barrier=true` |
| E5 | Gate deduct lagi `reff_no` sama | replay ⇒ saldo **tidak** turun, `may_open_barrier=false` |
| E6 | Gate deduct lagi `reff_no` & `session_id` baru (<5 detik) | **4116**, saldo **tidak** turun |
| E7 | Gate di mapping lain (kode_gate berbeda) | bucket berbeda, saldo bucket 1 **tidak** tersentuh |
| E8 | Deduct tanpa device token | **401** |
| E9 | Deduct dengan device token | sukses, saldo **server** berubah |
| E10 | Kartu tak terdaftar | **65488**, saldo tidak berubah |

**Step 1: Jalankan** → expected: semua PASS, 0 FAIL.

**Step 2: Buktikan DB live tidak berubah**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend
/home/hype_amd/.local/bin/php artisan tinker --execute="
foreach(['cards','card_transactions','card_gate_balances','card_sessions','device_credentials'] as \$t){
  echo str_pad(\$t,22).': '.DB::table(\$t)->count().PHP_EOL; }"
```

Expected (harus **sama** dengan sebelum): cards 2 · card_transactions 4 · card_gate_balances 2 ·
card_sessions 0 · device_credentials 1

**Step 3: Commit**

```bash
git add backend/tests/
git commit -m "test(card): E2E alur kartu token UID (register→topup→deduct→double-scan)"
```

---

#### Task 5.2 — Regresi penuh + angka pembanding

```bash
# Backend
cd /home/hype_amd/workspace/ticketing-wahana/backend
/home/hype_amd/.local/bin/php vendor/bin/phpunit --no-coverage 2>&1 | tail -5
# Expected: Tests: <N> passed, 0 failed — N ≥ 754 (baseline)

# Device (2 varian)
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
/home/hype_amd/gradle-8.13/bin/gradle test --no-daemon --console=plain -q
# Expected: ≥ 588 methods/varian, 0 failed

# JS
cd /home/hype_amd/workspace/ticketing-wahana/backend
node --test "tests/js/*.test.mjs" 2>&1 | tail -8
# Expected: # tests 66 / # pass 66 / # fail 0
```

---

#### Task 5.3 — Bukti "nol write kartu" (grep + review)

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
echo "=== write di jalur Gate/Loket (harus kosong) ==="
grep -rn "writeTopUpToCard\|cardService.deduct" \
  gate/src/main/java/ loket/src/main/java/
```

Expected: **kosong**.

```bash
grep -rn "writeBlock\|dc_write_hex" \
  gate/src/main/java/ loket/src/main/java/
```

Expected: **kosong**.

```bash
grep -rn "activate()" loket/src/main/java/
```

Expected: **kosong** (K-C).

---

#### Task 5.4 — Dokumentasi

**Files:** Modify
`D:\Obsidian-Hermes\Projects\Ticketing Wahana\Design-Doc-Kartu-Token-UID-Server-Authoritative-2026-12-17.md`
+ `Index.md` + `Project-Map.md`

Tandai: design doc §6.1 "STATUS: SELESAI" · catat angka regresi · catat temuan keamanan
P0 yang ditutup · update `Project-Map.md` §kartu.

---

## 📌 Batas Plan & Yang TIDAK Termasuk

| Item | Alasan |
|:--|:--|
| Durable offline queue gerbang | K-A1 = fail-closed ⇒ tak butuh. Blokir GO-LIVE terpisah kalau klien mau gerbang tahan server mati |
| Mapping 99 terminal | Butuh input klien (kode terminal ↔ wahana). Field work |
| Deploy hosting klien + HTTPS | Terpisah; belum ada domain klien final |
| Uji tablet asli + reader DECARD | Field work (butuh Aji tap kartu fisik) |
| Rotasi `card_type`/`reg_db` untuk kartu lama | K-B3 = kartu lama hangus, top-up ulang |
| Hapus jalur tulis dari `:bridge` & `:card-reader-vendor` | Dipakai tool/diagnostic — **bukan** jalur produksi Gate/Loket. Invariant I1 = "tidak dipanggil di jalur produksi Gate/Loket" |

---

## ⚠️ Risiko & Mitigasi

| # | Risiko | Mitigasi | Status |
|:--|:--|:--|:--|
| R1 | `api/v1/*` + `device.auth` ⇒ APK loket **existing** di lapangan bisa break | ✅ **TERBUKTI** (DEX vendor, 18 Des): vendor APK **tidak** kirim token. Solusi: middleware `vendor.device` (bukan `device.auth`). Commit `9bf64a5` | ✅ RESOLVED — backward-compatible |
| R2 | Android device yang tap 2× dalam 1 detik ⇒ terpotong 2× | Guard Task 1.3 (session_id + jendela 5 detik), atomic di dalam transaksi ledger | ✅ |
| R3 | `card_expirity` kosong ⇒ proteksi expiry mati | Default +1 thn (Task 2.3) | ✅ |
| R4 | UID bisa dikloning (bearer token) | `member_id` + `is_block` + audit `card_sessions`/`card_transactions` + expiry wajib | ⚠️ Risiko residual diterima (proposal §5.4) |
| R5 | 99 gerbang butuh LAN | Field work klien + runbook + supervisor | ⛔ **Blokir go-live** |
| R6 | Regresi test lama (device test bergantung tulis kartu) | TDD: tulis test baru **sebelum** hapus jalur lama; ganti isi file test lama | ✅ |
| R7 | Menambah nilai enum `CardStage.SYNC` ⇒ `when` exhaustive jadi error compile | Compiler Kotlin akan menunjukkan → perbaiki semua `when` yang memproses `CardStage` | ✅ |

---

## ✅ Definition of Done

| # | Item | Cara verifikasi | Jenis |
|:--|:--|:--|:--|
| 1 | Guard anti-double-tap server-side | `CardDoubleTapGuardTest` hijau + kontrol positif & negatif | Repo-provable |
| 2 | Endpoint `dolan/v1/card/{inquiry,deduct,rollback}` device-auth | `GateCardDeviceApiTest` hijau; tanpa token ⇒ 401 | Repo-provable |
| 3 | `api/v1/*` mutasi wajib `device.auth` | curl tanpa token ⇒ 401 (sebelumnya 200) | Repo-provable |
| 4 | Default persona saat registrasi | test: expiry terisi, `card_type`=3, `reg_db` 16 digit | Repo-provable |
| 5 | Gate tap: baca UID → deduct server → palang | `GateCardCoordinatorServerTest` hijau | Repo-provable |
| 6 | Loket: konfirmasi & registrasi tanpa tulis kartu | `LoketCardCoordinatorServerTest` hijau; `writeBlockCalls == 0` | Repo-provable |
| 7 | **Nol write kartu** di jalur produksi | grep `writeBlock`/`dc_write_hex`/`activate()` di `gate/src/main` & `loket/src/main` ⇒ kosong | Repo-provable |
| 8 | E2E alur kartu token UID | 10 skenario PASS di DB terisolasi | Repo-provable |
| 9 | DB live tidak berubah | row count identik sebelum/sesudah | Repo-provable |
| 10 | Regresi penuh | backend ≥ 754, device ≥ 588/varian, JS 66 | Repo-provable |
| 11 | Key ceremony & status "Kunci perangkat: OK" | sudah terbukti di trial emulator (17 Des) | ✅ Selesai |
| 12 | Baca UID di reader DECARD nyata | `dc_card_n_hex` terbukti 26 Nov 2026 | ✅ Selesai |
| 13 | **Uji tablet asli + reader DECARD** | Butuh Aji tap kartu fisik | ⛔ **Field work** |
| 14 | **Go-live** | Butuh #13 + LAN 99 terminal + hosting klien + HTTPS | ⛔ **Field work** |

---

## 📚 Referensi

- Design doc: `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Design-Doc-Kartu-Token-UID-Server-Authoritative-2026-12-17.md`
- Plan induk (backend, Fase 0–8 ✅): `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md`
- Proposal (disetujui 16 Des): `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Proposal-Arsitektur-Server-Side-Kartu-2026-12-16.md`
- Kontrak API prepaid: `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Kontrak-API-Prepaid.md`
- Format kartu: `D:\Obsidian-Hermes\Projects\Ticketing Wahana\Recon-Kartu-MIFARE-Format.md`
- Plan sebelumnya (provisioning, ✅): `docs/superpowers/plans/2026-12-17-provisioning-gerbang-sederhana.md`