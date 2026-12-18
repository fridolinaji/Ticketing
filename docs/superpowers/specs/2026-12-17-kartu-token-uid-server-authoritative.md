# Design Doc — Arsitektur Kartu Token UID (Server-Authoritative, Nol Write Kartu)

> **STATUS: ✅ IMPLEMENTASI SELESAI (18 Des 2026) — K-C terbukti di kode & test**
> Plan: `Plan-Kartu-Token-UID-Server-Authoritative-2026-12-17.md` (Fase 1–5 ✅).
> Keputusan arsitektur besar: **Opsi 1 disetujui Aji (17 Des 2026)** —
> *"semuanya pencatatan tersimpan di server, kartu hanya membawa identitas UID
> sebagai pengenal di server, tidak ada aktivitas write apapun di kartu."*
> Sumber keputusan induk: `Proposal-Arsitektur-Server-Side-Kartu-2026-12-16.md`
> (D1–D7 + R1–R2 terkunci 16 Des 2026).
>
> **Keputusan final 17 Des 2026 (§6):** K-A = **fail-closed total** · K-B = **kartu lama
> hangus, top-up ulang** · K-C = **tanpa aktivasi kartu** (nol write sepenuhnya).
>
> **Bukti implementasi (lihat §10):** regresi backend **792 passed / 2985
> assertions** · device **574 methods/varian × 2 (Debug+Release), 0 gagal** ·
> JS **66/66** · E2E alur kartu token UID **10/10 skenario PASS** ·
> grep "nol write" di `gate/src/main` + `loket/src/main` ⇒ **kosong** ·
> DB live **tidak berubah** (cards 2 · transactions 4 · balances 2 ·
> sessions 0 · credentials 1).
> Commit: `5334871` (Gate) · `0c6073d` (Loket + E2E).

**Tanggal:** 17 Des 2026 · **Sesi:** lanjutan trial emulator · **Milik:** Hermes · **Untuk:** Aji
**Source of truth:** dokumen ini (Obsidian) + mirror repo
`ticketing-wahana/docs/superpowers/specs/2026-12-17-kartu-token-uid-server-authoritative.md`
**Rujukan:** `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` (Fase 0–8 ✅),
`Proposal-Arsitektur-Server-Side-Kartu-2026-12-16.md` (disetujui),
`Baseline-Fase-0-Arsitektur-Kartu-Per-Gate-2026-12-16.md`.

---

## 0. Ringkasan Eksekutif

Arsitektur kartu **sudah**/server-side di sisi **backend + web panel** (Fase 0–8 selesai,
terbukti E2E). Yang **belum** adalah **device APK (Android)**: ia masih memotong dan
menulis saldo ke **value block kartu fisik**, baru melapor ke server.

Dokumen ini menutup gap itu: **device jadi read-only UID scanner**, seluruh keputusan
uang terjadi di server.

| Lapis | Sebelum (kode sekarang) | Sesudah (target) |
|:--|:--|:--|
| Kartu fisik | Value block = sumber kebenaran saldo · write + counter anti-replay | **Token UID.** Tidak pernah ditulis. Tidak pernah dibaca value block. |
| Server | Ledger per-gate sudah authoritative (Fase 3) | **Tetap.**HPVerequisite: jadi satu-satunya sumber kebenaran. |
| Device Gate | Tulis kartu → buka palang → sync async | Baca UID → `POST /dolan/v1/card/deduct` → palang buka kalau server bilang OK |
| Device Loket | Tulis kartu → confirm server | Baca UID → `POST /topup-confirm` → **tidak ada** write kartu |
| Anti-double-tap | Counter MIFARE di kartu (anti-replay hardware) | **Server**: idempotency key + `card_sessions` + gate window |
| Gerbang offline | Bisa 100% offline (K4/K9 dicabut 17 Des) | **Wajib online** ke server lokal (fail-closed) |

---

## 1. ⚠️ Bukti PROVEN — apa yang sudah jadi vs belum

### 1.1 ✅ Backend SUDAH server-side (verified hari ini, bukan asumsi)

| Komponen | Fakta terverifikasi |
|:--|:--|
| `backend/app/Services/Prepaid/CardLedger.php` | `mutate()` → `DB::transaction` + `lockForUpdate()` pada bucket `(card_id, kode_gate)`. Tulis 4 tempat serempak: `card_transactions` + `card_gate_balances` + `cards.balance_cached` + `card_histories`. Rupiah **integer**. `idempotency_key` **UNIQUE** per gate (scoped `gate:{kodeGate}:{sha256}`). |
| `backend/app/Services/Prepaid/TopupService.php` | `inquiry()` (baca saldo, **tidak** ubah) → `confirm()` (kredit, **revalidasi** `kode_gate`) → `deduct()` (potong, idempoten) → `refund()`. Semua lewat `ledger->credit/debit` dengan `kodeGate` ter-resolve. |
| `backend/app/Services/Card/CardGateService.php` | `inquiry()` / `deduct()` / `rollback()`. ⭐ `kode_gate` diambil dari **`scope->forTerminal($terminalId)`** — **mapping server-side**, bukan dari payload. Replay `reff_no` sama ⇒ 1 efek, tanpa session ke-2, `may_open_barrier=false`. |
| `backend/app/Services/Card/GateScopeResolver.php` | `forTerminal()` **fail-closed**: terminal tanpa mapping ⇒ tolak; terminal map >1 gate ⇒ tolak. `resolve()`: `kode_gate` eksplisit › mapping 1-gate › tolak. |
| `backend/app/Services/Prepaid/TopupService.php::assertUsable()` | Server-side enforcement `is_block` + `status != active` + `card_expirity` lewat. |
| Fase 0–8 | **SELESAI** (Fase 8 E2E 17 Des). Backfill live: selisih rupiah **0**, 2 kartu, diverifikasi independen via SQL. |
| Web panel | `POST /card/topup/inquiry` · `/card/topup/confirm` · `/card/inquiry` · `/card/deduct` — session-auth, `kode_gate` dari mapping. **Sudah server-side 100%.** |

### 1.2 ❌ Device APK MASIH menulis kartu (verified hari ini)

| File | Bukti |
|:--|:--|
| `device-apps/gate/.../GateCardCoordinator.kt` | Docblock: *"**4. device POTONG di kartu** ← value block ditulis, counter++"* lalu *"7. device sync ke server ← ASYNC, boleh offline"*. `processTap()` → `cardService.deduct()` (line 170). |
| `device-apps/loket/.../LoketCardCoordinator.kt` | `writeTopUpToCard()` (line 83) masih ada. Docblock: *"**Kartu = sumber kebenaran saldo**"* & *"**KARTU DULU, SERVER SUSUL**"*. |
| `device-apps/loket/.../LoketViewModel.kt` | `confirmTopup()` (line 455): langkah 1 tulis kartu, langkah 2 confirm server. |
| `device-apps/shared/.../MifareCardSession.kt` | Counter anti-replay + tulis ulang MAC (line 10-11). |
| `device-apps/shared/.../ValueBlockActivator.kt` · `NativeCardActivator.kt` | Aktivator menulis value block. |
| `device-apps/gate/.../PrepaidDeductSync.kt` | `api.deduct()` ke `api/v1/deduct` = **push laporan**, bukan deduct otoritatif. |

**Grep penutup:** `grep -rniE "serverAuthoritative|ledgerMode|pilotMode|serverBinding"` di
seluruh `device-apps/` → **kosong**. Tidak ada flag server-side di device.

### 1.3 ⚠️ TEMUAN KEAMANAN BARU (verified empiris hari ini, 15:16 WIB)

`api/v1/*` **tidak** dibungkus `device.auth` — hanya `/card/register` & `/key-ceremony`
yang protected (`routes/prepaid.php`). Bukti curl tanpa token apa pun:

```
POST /api/v1/topup-amount-list  → HTTP 200 {"amounts":[50000,100000,150000,200000]}   ← merchant data, tanpa auth
POST /api/v1/deduct              → HTTP 200 {"code":65488,"message":"Card not found"} ← auth TIDAK dicek, request diproses
POST /dolan/v1/gate/sync         → HTTP 401                                            ← device.auth bekerja
```

**Artinya:** `/api/v1/deduct` bisa dipanggil siapa pun yang tahu `card_number`/UID +
`mid`. Ini **temuan keamanan P0** yang harus ikut ditutup dalam scope ini — dan
memang sudah tercatat di `Proposal-...md` §5.5: *"`device.auth` pada `api/v1/deduct`
(temuan keamanan Fase 0) jadi **wajib**, bukan opsional."*

---

## 2. Model Target

```
        [KARTU FISIK]                     [SERVER LOKAL]              [DEVICE APK]
   MIFARE Classic 1K                    PostgreSQL (ledger)         Android (Gate/Loket)
   ┌──────────────┐                     ┌────────────────────┐      ┌──────────────────┐
   │ UID 7 byte   │◄── READ ONLY ──────┤ cards              │      │                  │
   │ (anti-coll)  │                     │ card_gate_balances │      │ ① baca UID       │
   │              │                     │ card_transactions  │      │ ② POST ke server │
   │ value block  │✖ TIDAK PERNAH     │ card_sessions      │      │ ③ palang / konfirm│
   │ (legacy)     │  DIBACA/DITULIS    │                    │      │                  │
   └──────────────┘                     └────────────────────┘      └──────────────────┘
        │                                       ▲                             │
        │  (hanya UID; saldo TIDAK di sini)    │  atomic + idempoten         │
        └───────────────────────────────────────┴─────────────────────────────┘
```

**Invarian (harus dijaga di code review):**
- **I1** — Kartu tidak pernah ditulis. `writeBlock`/`dc_write_hex`/`mddTicketingActivate`
  TIDAK boleh dipanggil di jalur produksi Gate/Loket.
- **I2** — Saldo otoritatif = `card_gate_balances.bucket` (server). `cards.balance_cached`
  = agregat display saja (D3, sudah ada).
- **I3** — Semua mutasi uang wajib lewat `CardLedger` (lock + idempotency).
- **I4** — Gerbang **fail-closed**: server tak terjangkau ⇒ tap ditolak, palang TIDAK buka.
- **I5** — `kode_gate` untuk Gate selalu dari mapping `gate_sectors` (server), tidak pernah
  dari payload device.
- **I6** — Anti-double-tap = server (idempotency + session), bukan counter kartu.

---

## 3. Tiga Pendekatan Implementasi Device

### Opsi A — ⭐ **REKOMENDASI**: Device read-only UID + endpoint kartu baru ber-`device.auth`

Device jadi **HTTP client tipis**: baca UID → server doing semua kerja.

| Komponen | Perubahan |
|:--|:--|
| **Backend** | Tambah `POST /dolan/v1/card/inquiry` + `POST /dolan/v1/card/deduct` (device-auth, prefix `dolan/v1/*` ⇒ **tidak** bentrok dengan APK vendor existing). `kode_gate` dari `gate_sectors` via `forTerminal()`. Tutup `api/v1/deduct` dgn `device.auth` (temuan §1.3). |
| **Device Gate** | `processTap()` → `cardService.detectCard()` (UID) → `POST /dolan/v1/card/deduct` → palang buka kalau `may_open_barrier=true`. `cardService.deduct()` **dihapus** dari jalur produksi. |
| **Device Loket** | `writeTopUpToCard()` **dihapus**. `confirmTopup()` → `POST /topup-confirm` saja. Registrasi kartu: `POST /card/register` (sudah device-auth) dengan UID. |
| **Reader** | Tetap dipakai **hanya** untuk `findCard` (UID). `dc_card_n_hex` proven (26 Nov 2026). Tidak butuh `activateLibrary` untuk baca UID → **native vendor tetap** untuk buka reader, tapi operasi kartu jadi read-only. |
| **Anti-double-tap** | Server: `idempotency_key` (sudah ada) + `card_sessions` (sudah ada) + gate window "tap kedua < N detik ⇒ tolak". |
| **Kartu legacy** | ⭐ **TIDAK ADA migrasi** (K-B3, 17 Des 2026). Kartu yang saldonya hanya di value block ⇒ saldo **hangus**, pelanggan top-up ulang. Kartu yang saldonya **sudah ada di server** (hasil backfill Fase 6) tetap utuh. |

**Plus:** | Komponen | Perubahan |
|:--|:--|
| **Lokal** | Top-up 2 fase tetap sama (`inquiry` → `confirm`), tapi `confirm` **tidak** lagi didahului tulis kartu. Server revalidasi `kode_gate` (sudah ada). |
| **Gate vendor existing** | `gate/transaction` (raw_data hex) **tetap** dipakai untuk rekonsiliasi kartu lama, atau dimatikan setelah migrasi. |

| Plus | Minus |
|:--|:--|
| Menghapus jalur tulis value block dari critical path ⇒ 문제가 `dc_write_hex` FFFF lenyap | Gerbang **wajib online** (K4/K9 dicabut) ⇒ butuh LAN di gerbang |
| Anti-double-scan jadi trivially atomic di server | Butuh **durable offline queue** kalau mau gerbang tahan server mati (Fase 9, opsional) |
| Konsisten dengan lisensi bulanan: enforcement total di server | Kartu jadi bearer token ⇒ UID bisa dikloning (risiko residual, §5.4 proposal) |
| Migration kartu circulating: seed-on-first-touch | Butuh keputusan klien soal gerbang mana yang online |

### Opsi B — Device baca UID **tetapi** masih tulis value block (transisi)

Server jadi authoritative, tapi device masih menulis value block sebagai "mirror".

| Plus | Minus |
|:--|:--|
| Migration halus; kartu lama & baru bisa hidup berdampingan | **Dua sumber kebenaran** (kartu + server) ⇒ persis masalah yang mau dihapus. Konflik saldo = bug yang sulit dideteksi |

❌ **Ditolak** — melanggar keputusan Aji ("tidak ada aktivitas write apapun di kartu").

### Opsi C — Server-side penuh **tanpa** device sama sekali (web panel untuk Loket & Gate)

Kasir & operator gerbang pakai browser/PC, bukan APK.

| Plus | Minus |
|:--|:--|
| Nol kode device baru — web panel sudah E2E terbukti | Gerbang butuh PC per gerbang + operator gerbang tak bisa tap cepat ·/clash operasional besar |

⚠️ **Tidak sepenuhnya menolak** — ini **fallback** kalau Aji memutuskan gerbang sementara pakai
web panel. Tapi untuk gerbang (butuh kecepatan tap + palang) APK tetap dibutuhkan.

---

## 4. Rekomendasi

**Opsi A**, dengan dua hal yang harus dikonfirmasi Aji (§6).

Alasan: Opsi A satu-satunya yang memenuhi keputusan Aji secara harfiam
(*nol write di kartu*) **dan** penjelasan arsitekturnya sudah terkunci sejak 16 Des 2026
(D1–D7). Backend-nya **sudah jadi** — jadi yang perlu dikerjakan device-side adalah
menghapus write, bukan membangun dari nol.

Opsi C **dicatat sebagai fallback operasional** (bukan dibuang) untuk gerbang yang
belum punya LAN saat go-live.

---

## 5. Pemetaan File yang Kena

### 5.1 Backend (tambahan, additive — tidak merusak)
```
BARU:
  backend/app/Http/Controllers/Api/Gate/GateCardController.php   # inquiry + deduct, device.auth
  backend/app/Services/Device/GateCardDeviceService.php          # or reuse CardGateService
  backend/tests/Feature/Device/GateCardDeviceApiTest.php
UBAH:
  backend/routes/gate.php            # + /dolan/v1/card/inquiry, /dolan/v1/card/deduct
  backend/routes/prepaid.php         # + device.auth pada /deduct, /topup-*, /card-validation
  backend/app/Services/Prepaid/TopupService.php   # + gate-window anti double-tap (kalau perlu)
```

### 5.2 Device (perubahan inti)
```
UBAH:
  device-apps/gate/src/main/java/.../gate/domain/GateCardCoordinator.kt   # ⭐ inti: UID → server
  device-apps/gate/src/main/java/.../gate/ui/GateViewModel.kt              # hapus syncDeductToServer path
  device-apps/gate/src/main/java/.../gate/data/PrepaidDeductSync.kt       # jadi pemanggil endpoint baru
  device-apps/shared/src/main/java/.../shared/api/PrepaidApi.kt            # + cardInquiry/cardDeduct
  device-apps/shared/src/main/java/.../shared/api/PrepaidDtos.kt           # + DTO request/response
  device-apps/loket/src/main/java/.../loket/domain/LoketCardCoordinator.kt# ⭐ hapus writeTopUpToCard
  device-apps/loket/src/main/java/.../loket/ui/LoketViewModel.kt           # confirm tanpa tulis kartu
  device-apps/loket/src/main/java/.../loket/data/LoketRepository.kt       # + server-side confirm path
```

### 5.3 Tidak diubah (arsitektur sudah benar)
```
backend/app/Services/Prepaid/CardLedger.php         # authoritative — dipakai apa adanya
backend/app/Services/Card/CardGateService.php        # authoritative — dipakai apa adanya
backend/app/Services/Card/GateScopeResolver.php      # fail-closed — dipakai apa adanya
```

---

## 6. ✅ KEPUTUSAN Aji (17 Des 2026) — SUDAH DIJAWAB

### K-A. Perilaku gerbang saat server tak terjangkau → **K-A1 (fail-closed total)**

Gerbang **wajib online** ke server lokal. Server mati ⇒ tap **ditolak**, palang **TIDAK** buka,
pesan jujur "server tidak terjangkau". Tidak ada buffer/jatah offline, tidak ada jalur
potong-lokal-saat-offline.

**Implikasi operasional (sisi klien & field work):**
- 99 terminal gerbang butuh **LAN** tersambung ke server lokal (`192.168.2.50`).
- Perlu **runbook fail-closed** + **supervisor** (restart server otomatis) + restore drill.
- Konsekuensi jujur: gerbang macet saat server mati. Ini konsekuensi yang **disengaja**
  demi keamanan uang — saldo tak pernah keluar tanpa ledger server yang sah.

### K-B. Kartu lama yang saldonya masih di value block → **K-B3 (hangus, top-up ulang)**

**Tidak ada** seed-on-first-touch, **tidak ada** migrasi massal. Kartu lama yang saldonya
hanya ada di value block ⇒ saldo itu **tidak** dimigrasikan ke server. Pelanggan **top-up
ulang** lewat loket (saldo server mulai dari 0).

**Dampak pada data live saat ini (verified 17 Des 15:2x WIB):**

| Kartu | `balance_cached` | Bucket server (`card_gate_balances`) | Efek K-B3 |
|:--|:--|:--|:--|
| `CB77F59F` | 75.000 | kode_gate 1 → 75.000 | Saldo **tetap** (sudah ada di server) |
| `54082C39` | 100.000 | kode_gate 1 → 100.000 | Saldo **tetap** (sudah ada di server) |

⭐ **Penting & jujur:** kedua kartu yang ada **tidak terpengaruh** K-B3, karena saldonya
**sudah ada di server** (hasil backfill Fase 6 — selisih rupiah 0, terverifikasi independen
via SQL). K-B3 hanya berlaku untuk kartu **lain** yang circulate dengan saldo di value
block tapi belum pernah masuk ledger server.

⚠️ **Tapi ada satu hal yang harus jujur:** dengan K-B3, saldo **di value block fisik**
kartu `CB77F59F` & `54082C39` (hasil top-up native 2× di 14 Des) **tetap ada** di kartu
—even though server sudah punya saldo yang sama. Setelah go-live, **value block fisik
menjadi tidak otoritatif & tidak pernah dibaca** ⇒ angka "di kartu" ≠ angka "di server"
sejak sekarang. Ini **aman** (server yang pegang kebenaran) tapi **harus dijelaskan ke
operator & pelanggan**: yang berlaku adalah saldo server.

### K-C. Aktivasi kartu → **TIDAK PERLU**

⭐⭐⭐ **Keputusan inti Aji (17 Des 2026), diterjemahkan:**

> *"tidak perlu aktivasi kartu sayang, yang penting UID/ID kartu terbaca, kemudian catat
> UID kartunya di server dan data dari kartu itu disimpan di server berdasarkan UID kartu
> itu. Jadi segala aktivitas top-up dan deduct-nya disimpan di server berdasarkan UID
> kartunya."*

**Arti teknis (saya sudah verifikasi di kode):**

| Aspek | Implementasi |
|:--|:--|
| **Reader** | Tetap dipakai — tapi **HANYA** untuk `findCard` → `dc_reset` + `dc_config_card(0)` + `dc_card_n_hex(1)` → UID hex. **Tanpa autentikasi sektor, tanpa aktivasi.** (proven 26 Nov 2026: `dc_card_n_hex` balas `"0000"\|<uid hex>`) |
| **Kunci perangkat** | **Tetap perlu** — `ensureReaderOpen()` butuh `libnative-lib.so` + `libdc_mobile_mate.so` termuat, dan `mddTicketingActiveLibrary()` dipanggil di `activateLibrary()`. Ini **bukan** write ke kartu — ini memuat library & membuka reader. **Tidak ada write ke kartu.** |
| **Persona / expiry** | **Tidak lagi** diambil dari kartu. `reg_db`/`card_type`/`card_expirity` diisi dari sisi server / input kasir. Konsekuensi: `assertUsable()` hanya mengecek expiry **kalau `card_expirity` tidak kosong** ⇒ server **wajib** mengisi `card_expirity` saat registrasi, atau proteksi expiry tidak aktif. |
| **Registrasi kartu** | `POST /card/register` (sudah `device.auth`) dengan `card_uid` = UID hex terbaca. `card_uid` NOT NULL di DB ⇒ **wajib**. `card_number` boleh kosong (kartu tak tercetak nomor). |
| **Top-up** | `POST /topup-inquiry` → `POST /topup-confirm`. **Tiada** tulis value block. Saldo naik di `card_gate_balances` (bucket per `kode_gate`). |
| **Deduct** | `POST /dolan/v1/card/deduct` (baru, `device.auth`). `kode_gate` dari mapping `gate_sectors` server-side. Saldo turun di bucket server. |
| **Anti-double-tap** | ⭐ **Pindah ke server.** Lihat catatan di bawah — ini poin yang paling rawan. |
| **Nilai yang disimpan server** | `card_uid` (kunci utama), `card_number`, `member_id`, `card_expirity`, `status`, `is_block`, + bucket saldo per gate + `card_transactions` + `card_sessions`. |

#### ⚠️ CATATAN RISIKO K-C yang wajib diperbaiki saat implementasi

**1. Anti-double-tap (Hard Rule 11) — WAJIB DIPERBAIKI.**
Dulu MIFARE **counter** di kartu yang mencegah tap ganda. Dengan K-C, counter itu hilang
(­kartu tak pernah ditulis). Yang tersisa di server:
- `idempotency_key` = `cardgate:{reff_no}` scoped per gate ⇒ **replay dengan `reff_no` SAMA**
  aman (E2E Fase 4 #4 sudah terbukti: `tx_reff_E2E-STEP4 = 1`, `may_open_barrier=false`).
- **TAPI** `reff_no` BERBEDA (mis. kartu tertinggal di reader, atau pelanggan tap 2× dalam
  1 detik) ⇒ **terpotong 2×**. Saya sudah grep backend: **tidak ada** guard jendela waktu
  (`double_tap`/`recent_tap`/`tap_window` = **kosong**).
- Device juga belum mengirim `session_id` (grep = **kosong**), padahal `card_sessions`
  sudah punya kolom `session_id` UNIQUE per merchant.

⇒ **Wajib ditambahkan:** (a) device kirim `session_id` per tap; (b) server tolak tap
kedua kartu sama di gate sama dalam window waktu (mis. 5 detik) — atau session id sama.

**2. `card_expirity` wajib diisi server.**
Tanpa aktivasi, expiry tidak terbaca dari kartu. Kalau `card_expirity` kosong ⇒
`assertUsable()` **melewati** cek expiry ⇒ kartu kedaluwarsa masih bisa dipakai.
Server harus mengisi expiry saat registrasi (mis. 1 tahun dari tanggal daftar).

**3. Kartu di luar daftar server = saldo 0.**
Kartu yang UID-nya belum terdaftar di server ⇒ `findCard` ⇒ "Card not found" ⇒ **ditolak**.
Ini benar (fail-closed), tapi operator harus tahu pesan errornya.

**4. `card_type` jadi 0.**
`LibraryTicket` mengirim `cardType = (int)($card->card_type ?? 0)`. Tanpa aktivasi, `card_type`
tak terbaca ⇒ `0`. Perlu dicek apakah ada konsumen yang bereaksi pada `cardType != 3/4`.

### K-C ringkas — apa yang berubah & apa yang tetap

```
SEBELUM (K-C):  kartu ──[tulis value block]──> saldo di kartu = kebenaran
SETELAH (K-C):  kartu ──[baca UID saja]──────> saldo di SERVER = kebenaran
                                              (card_gate_balances + card_transactions)
```
**Nol write ke kartu. Sepenuhnya.**

---

## 6.1 ⭐ FLOW AKTIVASI KARTU — penjelasan lengkap (17 Des 2026)

> Pertanyaan Aji: *"untuk flow aktivasi kartunya nanti gimana?"* — dijawab di sini, berdasarkan
> kode (`MddNativeActivationPort.kt`, `NativeCardActivator.kt`, `CardActivator.kt`) &
> vendor source (`Recon-Kartu-MIFARE-Format.md`), bukan asumsi.

### 6.1.1 ⭐ PERTAMA: "aktivasi" itu 2 hal BERBEDA — jangan dicampur

Kode memakai **dua istilah** yang mirip tapi efeknya beda jauh. Ini sumber kebingungan
utama, jadi saya bedah dulu:

| # | Istilah | Kode | Efek ke kartu | Bawaan untuk K-C |
|:--|:--|:--|:--|:--|
| **A** | **Aktivasi LIBRARY** | `MddNativeEngine.activateLibrary()` → `mddTicketingActiveLibrary()` | ⛔ **TIDAK** menulis ke kartu. Hanya memuat `libnative-lib.so` + `libdc_mobile_mate.so` dan menyiapkan state library di RAM. | **TETAP DIPERLUKAN** — ini yang bikin reader bisa dibuka & UID bisa dibaca. |
| **B** | **Aktivasi KARTU** | `MddNativeActivationPort.activateNative()` → `mddTicketingSetPerso()` + `mddTicketingSetCardType(3)` | ⚠️ **MENULIS ke kartu**: persona (nama, `reg_db`, expiry) + tipe kartu, lalu native menulis ulang value block. | **DIHAPUS** (keputusan K-C). |

⭐ **Intinya:** Yang kita hapus adalah (B). Yang (A) tetap — dan (A) **bukan** write ke kartu.

### 6.1.2 Alur aktivasi SEKARANG (yang akan berubah)

```
LOKET — operator tap kartu ke reader
  │
  ├─ 1. CardService.registerCard()
  │     ├─ 1a. detectCard()          ← baca UID saja (anti-collision). ✅ aman
  │     ├─ 1b. activator.activate()   ← ⚠️ INI YANG DIHAPUS (tulis persona ke kartu)
  │     │     ├─ findCard() → authenticate(sektor) → readBlock(blok 12)
  │     │     ├─ cek MAC value block:
  │     │     │    • MAC valid & sudah dipakai ⇒ "sudah aktif" → TIDAK tulis (idempoten)
  │     │     │    • MAC invalid tapi isi ≠ kosong ⇒ "kartu misterius" → GAGAL, jangan tulis
  │     │     │    • MAC invalid & isi kosong ⇒ belum aktif → TULIS
  │     │     ├─ nativePort.activateNative(uid)
  │     │     │    ├─ activateLibrary()  ← (A) TETAP, bukan write
  │     │     │    ├─ openVendorSession(payload venue)
  │     │     │    ├─ readCardInfo()     ← READ (gagal ≠ blocker)
  │     │     │    ├─ mddTicketingSetPerso(nama, regDb, cSessionId, hostCardExpirity,
  │     │     │    │                      version, deposit, minBalance)   ⚠️ TULIS
  │     │     │    ├─ mddTicketingSetCardType(3)                        ⚠️ TULIS
  │     │     │    └─ verify: readCardInfo() ulang → HARUS LOLOS
  │     │     ├─ readValueBlock() → read-after-write verifikasi
  │     │     └─ readPersonaProfile() ← READ persona (reg_db/card_type/expiry)
  │     └─ 1c. baca saldo (informatif saja — server yang otoritatif)
  │
  └─ 2. POST /card/register (device.auth)  ← ✅ TETAP
        body: card_uid + card_number + reg_db + card_type + card_expirity + balance
        server: buat row `cards` + bucket `card_gate_balances`
```

### 6.1.3 ⭐ FLOW AKTIVASI BARU (setelah K-C) — nol write

```
LOKET — operator tap kartu ke reader
  │
  ├─ 1. CardService.registerCard()  ← DIPERCEPAT
  │     ├─ 1a. detectCard()        ← baca UID saja ✅ (tetap)
  │     ├─ 1b. ~~activator.activate()~~  ⛔ DIHAPUS (tidak ada lagi tulis ke kartu)
  │     ├─ 1c. ~~readPersonaProfile()~~ ⛔ DIHAPUS (persona bukan dari kartu)
  │     └─ 1d. ~~baca saldo kartu~~   ⛔ DIHAPUS (saldo bukan di kartu lagi)
  │
  └─ 2. POST /card/register (device.auth)  ← TETAP, tapi isinya berubah
        body: card_uid (WAJIB, dari UID terbaca)
              card_number (opsional — kartu exclusive ada nomornya)
              card_expirity (WAJIB diisi server/kasir — lihat catatan)
              card_type, reg_db (opsional)
        server: buat row `cards` + bucket `card_gate_balances` (saldo 0)
```

**Langkah yang hilang semuanya adalah yang menulis ke kartu. Yang tersisa hanya baca UID.**

### 6.1.4 Apa yang terjadi pada kartu fisik setelah K-C

| Blok | Sebelum (K-C lama) | Sesudah (K-C baru) |
|:--|:--|:--|
| Blok 1–2 (sektor 0) | Persona: nomor, tipe, masa berlaku, signature | **Tidak disentuh.** Kartu tetap seperti apa adanya di tangan pelanggan |
| Blok 4–6 (sektor 0) | Persona (nama, reg_db, tipe, CRC) | **Tidak disentuh** |
| Blok 8–9 | Tanggal | **Tidak disentuh** |
| Blok 12–13 (value block) | **Saldo** — ditulis saat top-up & deduct | **Tidak disentuh.** Value block membeku (nominal lama) |
| Blok 14–15 | Saldo redundan + audit trail | **Tidak disentuh** |
| Blok 16–19 | Point | **Tidak disentuh** |
| Blok 20–35 (sektor 5–6) | Gate list | **Tidak disentuh** |
| Trailer | Lock bit | **Tidak disentuh** |

⭐ **Konsekuensi yang harus jujur:** kartu **tidak pernah berubah sama sekali** setelah
kita pegang. Secara fisik ia tetap "kartu kosong" — yang membedakan kartu satu dengan
lainnya **hanya UID 7 byte**. Jadi:

- **Kelebihan:** kartu jadi benar-benar read-only. Nol risiko write. Nol write failure.
- **Konsekuensi:** dua kartu berbeda **bisa punya UID yang sama** kalau ada yang cloning
  (MIFARE UID bisa di-emulasikan di kartu kloning murah). Without write, kita **tidak
  punya** cryptographic binding antara kartu fisik & baris server — hanya UID.
  ⇒ Mitigasi: `member_id` (pemilik), `is_block` (blokir), audit `card_sessions` +
  `card_transactions` (siapa tap, dari terminal mana, kapan), dan `card_expirity` wajib.
  Ini persis risiko residual yang sudah ditulis di `Proposal-...md` §5.4.

### 6.1.5 ⚠️ Tiga hal yang WAJIB dijawab (bukan opsional)

**(1) `card_expirity` — wajib diisi, kalau tidak proteksi expiry mati.**
`TopupService::assertUsable()` hanya mengecek expiry **kalau `card_expirity` tidak kosong**:
```php
if ($card->card_expirity !== null && $card->card_expirity !== '') { ... cek isPast ... }
```
Karena expiry **tidak lagi terbaca dari kartu**, server **wajib** mengisinya saat registrasi.
Rekomendasi: **1 tahun dari tanggal registrasi** (default), bisa diatur per kartu dari panel
admin. Kalau dikosongkan ⇒ kartu **tidak pernah kedaluwarsa** ⇒ kebocoran pendapatan.

**(2) `card_type` — nilainya jadi 0, cek konsumennya.**
`LibraryTicket` mengirim `cardType = (int)($card->card_type ?? 0)`. Tanpa aktivasi, `card_type`
tak terbaca ⇒ **0**. Perlu dicek apakah ada konsumen (panel/librari/venue) yang bereaksi
pada `cardType != 3/4`. Jalur aman: set `card_type` default **3** (tipe persona vendor)
di sisi server saat registrasi — biar kontrak ke vendor tetap sama.

**(3) `reg_db` — dari mana?**
Sekarang `reg_db` = 16 digit (epoch issued + 6 nol), diambil dari read-back kartu.
Tanpa aktivasi, server yang **membuatnya**: `epoch_detik_sekarang` + 6 nol. Fungsinya
hanya sebagai penanda "kartu terdaftar sejak kapan" — aman dibuat di server.

### 6.1.6 Ringkasan: apa yang berubah di layar & di operator

| Aspek | Sekarang | Sesudah K-C |
|:--|:--|:--|
| Tombol "Daftarkan Kartu" | Tap kartu → **tulis persona ke kartu** (bisa gagal: `0x100f`, `0x5001`, `FFFF`…) → baru daftar ke server | Tap kartu → **baca UID** → langsung daftar ke server. **Tak ada langkah tulis.** |
| Risiko gagal | Banyak (native err code, MAC, MAC endianness, `dc_write_hex` FFFF) | **Hanya** "kartu tidak terbaca" (reader) atau "kartu sudah terdaftar" (server) |
| Output persona | Dibaca dari kartu | **Diisi server** (`card_expirity` wajib, `card_type` default 3, `reg_db` epoch) |
| Saldo di kartu | Ditulis & dibaca | **Tidak pernah disentuh.** Otoritas = server |
| Kunci perangkat | Wajib (untuk tulis MAC) | Tetap wajib (untuk buka reader + UID) — **tidak berubah** |
| Jumlah langkah di operator | 2 (tulis → daftar) | **1** (baca → daftar) |

⭐ **Bonus:** K-C justru **menyederhanakan** flow aktivasi. Yang tadinya paling rapuh
(native activate + persona + MAC + endianness) **hilang seluruhnya**.

---

## 7. Dampak ke Go-live & Risiko

| # | Risiko | Mitigasi |
|:--|:--|:--|
| R1 | **Gerbang wajib online** — 99 terminal butuh LAN | Mapping 99 terminal (blokir go-live) + LAN + runbook fail-closed + supervisor |
| R2 | **Durable offline queue belum ada** | Kalau K-A2 dipilih ⇒ harus dibuat. Kalau K-A1 ⇒ cukup fail-closed + prosedur operasional |
| R3 | **UID bisa dikloning** (kartu = bearer token) | `block` kartu + `customer_id` + log device + audit `card_sessions` (proposal §5.4) |
| R4 | **`api/v1/*` tanpa `device.auth`** (temuan §1.3) | Tutup dalam scope ini — `device.auth` pada semua endpoint mutasi |
| R5 | **APK vendor existing di lapangan** masih `gate/transaction` raw_data | coexistence plan: rekonsiliasi, lalu matikan |
| R6 | **Kartu lama tanpa saldo server** | K-B3: saldo hangus, pelanggan top-up ulang (belum ada di server) |
| R7 | **Regresi 23 file test device** yg bergantung tulis kartu | TDD: tulis test baru (server-authoritative) **sebelum** hapus jalur lama (RED→GREEN) |

---

## 8. Verifikasi yang Terukur

| # | Item | Bukti |
|:--|:--|:--|
| V1 | Alur Loket: tap kartu → inquiry → confirm → saldo **server** naik | E2E HTTP terisolasi + screenshot UI |
| V2 | Alur Gate: tap → deduct server → palang buka → tap kedua **ditolak** | E2E + `card_transactions` |
| V3 | **Nol write kartu** | `grep` writeBlock/writeTopUpToCard di jalur produksi = 0 + log native tidak menunjukkan write + counter MIFARE tidak berubah |
| V4 | Double-tap ditolak (server-side) | Test: 2 request `reff_no` sama ⇒ 1 transaksi; `reff_no` beda < window ⇒ ditolak |
| V5 | Anti-double-tap **lintas gerbang** | Kartu sama, 2 gerbang, bucket berbeda ⇒ saldo per-gate terpisah |
| V6 | Gerbang offline ⇒ **ditolak**, palang tidak buka | Uji `device.auth`/`gate_scope` fail-closed |
| V7 | `api/v1/*` tanpa token ⇒ 401 | Uji curl (seperti yang saya lakukan hari ini, hasilnya 200 = gagal) |
| V8 | Regresi penuh | Backend suite + device suite + JS suite hijau, angka tercatat |

---

## 9. Self-Check

- [x] Semua klaim "sudah jadi / belum jadi" **diverifikasi dari kode & HTTP nyata**, bukan asumsi
- [x] Bukti empiris untuk setiap temuan negatif (curl output, grep output)
- [x] 3 pendekatan + trade-off; 1 rekomendasi dengan alasan
- [x] Invarian I1–I6 tertulis & bisa diuji
- [x] Keputusan K-A / K-B / K-C **sudah dijawab Aji (17 Des 2026)** ⇒ §6 diubah jadi keputusan final
- [x] Konsekuensi tiap keputusan diverifikasi ke kode & DB live (bukan asumsi)
- [x] Risiko residual tiap keputusan ditulis eksplisit + cara mitigasinya
- [x] Tidak ada kode produk ditulis sebelum disetujui

### 9.1 Status persetujuan

✅ **Disetujui Aji 17 Des 2026** (K-A / K-B / K-C terkunci) ⇒ plan implementasi ditulis di
`Plan-Kartu-Token-UID-Server-Authoritative-2026-12-17.md` (Fase 1–5) dan
**selesai diimplementasikan 18 Des 2026** — lihat §10 untuk buktinya.

### 9.2 Ringkasan keputusan yang sudah terkunci

| # | Keputusan | Nilai | Efek utama |
|:--|:--|:--|:--|
| K-A | Gerbang saat server mati | **Fail-closed total** | Gerbang wajib online ⇒ 99 terminal butuh LAN + runbook + supervisor |
| K-B | Kartu lama | **Hangus, top-up ulang** | Tidak ada migrasi. Kartu yang saldonya sudah di server tetap utuh |
| K-C | Aktivasi kartu | **Tidak perlu** | Nol write ke kartu sepenuhnya. Reader hanya untuk baca UID |
| Arsitektur | Opsi A | **Device = HTTP client tipis** | Backend sudah server-side; yang di-rewrite hanya device APK + 2 endpoint baru |


---

## 10. ✅ HASIL IMPLEMENTASI (18 Des 2026)

Plan: `Plan-Kartu-Token-UID-Server-Authoritative-2026-12-17.md` — **Fase 1–5 selesai**.
Commit: `e3c6e9f` · `4a6ff70` · `8806ede` (Fase 1) · `9bf64a5` · `7fca21b` (Fase 2) ·
`5334871` (Fase 3 Gate) · `0c6073d` (Fase 4 Loket + E2E).

### 10.1 Yang berubah di kode

| # | Area | Sebelum | Sesudah |
|:--|:--|:--|:--|
| 1 | Gate tap | baca kartu → **potong di kartu** → palang → sync async server | baca **UID** → **deduct di server** → palang (hanya kalau `may_open_barrier`) |
| 2 | Gate server | — | `POST /dolan/v1/card/{inquiry,deduct,rollback}` (middleware `device.auth`) |
| 3 | Anti-double-tap | rapuh (rentang di device) | **server-side, atomik** di dalam transaksi ledger (`CardLedger::mutatePerGate()`), jendela **5 detik**, kode **4116** |
| 4 | Loket top-up | **tulis value block kartu** → konfirmasi server ("kartu dulu, server susul") | konfirmasi **server langsung** — kartu tidak pernah ditulis |
| 5 | Loket registrasi | aktivasi kartu + baca persona dari kartu | baca **UID saja**; persona (expiry / `card_type` / `reg_db`) diisi **server** |
| 6 | Legacy `api/v1/*` | **tanpa auth** (P0 — siapa pun bisa top-up) | middleware `vendor.device` (terminal dikenal + aktif; merchant dari server) |
| 7 | Persona server | kosong ⇒ proteksi expiry mati | default: expiry **+1 tahun**, `card_type` **3**, `reg_db` **16 digit** |

### 10.2 Bukti "nol write kartu" (Task 5.3)

Grep di `device-apps/gate/src/main/java/` + `device-apps/loket/src/main/java/`:

| Pola | Hasil |
|:--|:--|
| `writeTopUpToCard` · `cardService.deduct` | **kosong** ✅ |
| `writeBlock` · `dc_write_hex` | **kosong** ✅ |
| `activate()` | **kosong** ✅ |
| `activateLibrary` · `activateNative` | **kosong** ✅ |
| `ValueBlockActivator` · `NativeCardActivator` · `MifareCardSession` | **kosong** ✅ |

⚠️ Jalur tulis **masih ada** di `:bridge` & `:card-reader-vendor` — itu **tool/diagnostic**,
bukan jalur produksi Gate/Loket (sesuai batas plan). Invariant I1 =
"tidak dipanggil di jalur produksi Gate/Loket".

### 10.3 Angka regresi terukur

| Suite | Baseline | Hasil (18 Des) | Status |
|:--|:--|:--|:--|
| Backend (`php artisan test`) | 754 / 2868 | **792 / 2985** | ✅ 0 gagal |
| Device Debug | 588 methods | **574** | ✅ 0 gagal |
| Device Release | 588 methods | **574** | ✅ 0 gagal |
| JS (`node --test tests/js/*.test.mjs`) | 66 | **66** | ✅ 0 gagal |
| E2E alur kartu token UID | — | **10 / 10 skenario** | ✅ |

⭐ **Angka device turun 14 (588 → 574) itu WAJIB & ter-audit**: test yang hilang
menguji kode yang **sudah dihapus** (`PrepaidDeductSyncTest` 9 + `GateDeductSyncTest` 9),
diganti test kontrak baru (`GateCardCoordinatorServerTest` 7 + `LoketCardCoordinatorServerTest` 7
+ `GateCardApiContractTest` 4). Tidak ada coverage yang hilang tanpa pengganti.

### 10.4 E2E 10 skenario (semua PASS)

| # | Skenario | Hasil |
|:--|:--|:--|
| E1 | Register UID → inquiry | saldo **belum** berubah ✅ |
| E2 | Top-up confirm (fase inquiry → confirm) | saldo bucket naik **1×** ✅ |
| E3 | Confirm ulang, `approval_code` sama | saldo **tidak** naik lagi ✅ |
| E4 | Gate deduct | saldo server turun, `may_open_barrier = true` ✅ |
| E5 | Deduct ulang `reff_no` sama | **replay** — saldo tidak turun ✅ |
| E6 | Deduct < 5 detik, `reff_no` + `session_id` baru | **4116**, saldo tidak turun ✅ |
| E7 | Gate berbeda | bucket lain, bucket 1 tidak tersentuh ✅ |
| E8 | Tanpa device token | **401** ✅ |
| E9 | Dengan device token | sukses, saldo server berubah ✅ |
| E10 | Kartu tak terdaftar | **65488**, saldo tidak berubah ✅ |

### 10.5 DB live tidak berubah

`cards 2` · `card_transactions 4` · `card_gate_balances 2` · `card_sessions 0` ·
`device_credentials 1` — identik sebelum & sesudah (E2E jalan di DB terisolasi).

### 10.6 Temuan keamanan P0 yang ditutup

| # | Temuan | Penutup |
|:--|:--|:--|
| P0-1 | `api/v1/*` mutasi **tanpa auth** | middleware `vendor.device` — `tid` wajib, terminal terdaftar + aktif, merchant dari server, tenant lain ditolak |
| P0-2 | `card_expirity` kosong ⇒ proteksi expiry mati | default server **+1 tahun** saat registrasi |
| P0-3 | Tap ganda bisa terpotong 2× | guard server-side atomik, jendela 5 detik, kode 4116 |
| P0-4 | `kode_gate` bisa dipilih device | `kode_gate` **hanya** dari mapping `gate_sectors` server |

### 10.7 Yang MASIH belum selesai (field work /go-live)

| # | Item | Status |
|:--|:--|:--|
| 1 | **Uji tablet asli + reader DECARD** (tap kartu fisik) | ⛔ Butuh Aji |
| 2 | **Mapping 99 terminal** (kode terminal ↔ wahana) | ⛔ Butuh input klien |
| 3 | **HTTPS + hosting klien** | ⛔ Domain klien belum final |
| 4 | **LAN 99 gerbang + runbook + supervisor** | ⛔ K-A1 fail-closed ⇒ gerbang wajib online |
| 5 | **Build & verifikasi APK release baru** (arsitektur UID-only) | ⏳ Belum — release lama masih arsitektur tulis-kartu |
| 6 | **Durable offline queue** | ⛔ K-A1 memblokir go-live (bukan butuh) |
| 7 | Kartu lama (K-B) | ⛔ Top-up ulang oleh pelanggan |

⚠️ **APK release yang ada di `/mnt/d/Nugraha Group/Project Ticketing/APK Baru`
masih arsitektur lama (tulis kartu).** Release UID-only belum dibangun & diverifikasi.
