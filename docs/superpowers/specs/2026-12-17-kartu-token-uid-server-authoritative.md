# Design Doc — Arsitektur Kartu Token UID (Server-Authoritative, Nol Write Kartu)

> **STATUS: MENGAJUKAN PERSETUJUAN Aji — belum ada kode produk ditulis.**
> Keputusan arsitektur besar: **Opsi 1 disetujui Aji (17 Des 2026)** —
> *"semuanya pencatatan tersimpan di server, kartu hanya membawa identitas UID
> sebagai pengenal di server, tidak ada aktivitas write apapun di kartu."*
> Sumber keputusan induk: `Proposal-Arsitektur-Server-Side-Kartu-2026-12-16.md`
> (D1–D7 + R1–R2 terkunci 16 Des 2026).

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
| **Kartu legacy** | Seed-on-first-touch (default §5.3 proposal): baca saldo value block **sekali** saat aktivasi, seed ke ledger server, lalu kartu jadi UID-only. ⭐ Ini **satu-satunya** write yang boleh terjadi — dan opsional, hanya untuk migrasi kartu lama. |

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

## 6. ❓ Keputusan yang Memerlukan Konfirmasi Aji (STOP — jangan dieksekusi dulu)

### K-A. Perilaku gerbang saat server tak terjangkau

Opsi A ⇒ gerbang **wajib online**. Kalau server mati ⇒ tap ditolak, palang tidak buka
(fail-closed, I4). Konsekuensi: **antrean menumpuk di gerbang**.

| # | Opsi | Dampak |
|:--|:--|:--|
| **K-A1** ⭐ | **Fail-closed total** (usulan proposal §5.1) | Aman untuk uang. Gerbang macet saat server mati. Butuh LAN 100% + runbook + supervisor. |
| **K-A2** | Fail-closed **+** jatah offline (buffer) | Gate boleh potong sampai buffer habis saat server mati. Butuh durable queue + reservasi anti-dobel antar gerbang. Jauh lebih kompleks. |
| **K-A3** | Fail-closed + **jalur manual** (petugas buka palang manual, catat di log) | Kompromise. Butuh prosedur operasional + audit. |

### K-B. Kartu lama yang masih ada saldonya di value block

Ada kartu circulating dengan saldo di kartu. Tanpa write, saldo itu tidak terbaca.

| # | Opsi | Dampak |
|:--|:--|:--|
| **K-B1** ⭐ | **Seed-on-first-touch** (default proposal §5.3) | Saat kartu pertama kali di-loket, **baca** saldo lama (native READ proven) → seed ke ledger server → kartu jadi UID-only. Butuh 1 write opsional (aktivasi), lalu selesai. |
| **K-B2** | Migrasi massal offline (baca semua kartu via batch reader) | Perlu perangkat & jadwal. Hanya kalau klien minta. |
| **K-B3** | Kartu lama = hangus, pelanggan top-up ulang | Paling sederhana, tapi ada risiko reputasi ke pelanggan. |

### K-C. Registrasi kartu di Loket — masih perlu aktivasi native?

Aktivasi native (`mddTicketingActivate`) = **WRITE** ke kartu. Kalau Aji mau **nol write
absolut**, aktivasi harus dilewati ⇒ kartu baru **tidak punya** value block valid ⇒
`readBalance` (MAC verify) tidak bisa dipakai, dan persona (`reg_db`/`card_type`/
`card_expirity`) tidak bisa dibaca dari kartu.

| # | Opsi | Dampak |
|:--|:--|:--|
| **K-C1** ⭐ | **Aktivasi tetap, tapi HANYA saat registrasi** (1x seumur kartu) | Kartu yang sudah aktivasi tetap punya persona & value block valid. Sesudah itu **tidak pernah** write lagi. Ini "nol write setelah registrasi", bukan "nol write absolut". |
| **K-C2** | Aktivasi dihapus total | Benar-benar nol write. Tapi persona/expiry tak terbaca → server pakai default ⇒ proteksi expiry melemah. |

> **Rekomendasi K-C: K-C1** — karena `cards.card_expirity` dipakai `assertUsable()` untuk
> proteksi expiry (server-side), dan nilainya hanya bisa didapat dari read-back kartu.
> Ini **tetap 1 write**, di luar jalur transaksi harian.

---

## 7. Dampak ke Go-live & Risiko

| # | Risiko | Mitigasi |
|:--|:--|:--|
| R1 | **Gerbang wajib online** — 99 terminal butuh LAN | Mapping 99 terminal (blokir go-live) + LAN + runbook fail-closed + supervisor |
| R2 | **Durable offline queue belum ada** | Kalau K-A2 dipilih ⇒ harus dibuat. Kalau K-A1 ⇒ cukup fail-closed + prosedur operasional |
| R3 | **UID bisa dikloning** (kartu = bearer token) | `block` kartu + `customer_id` + log device + audit `card_sessions` (proposal §5.4) |
| R4 | **`api/v1/*` tanpa `device.auth`** (temuan §1.3) | Tutup dalam scope ini — `device.auth` pada semua endpoint mutasi |
| R5 | **APK vendor existing di lapangan** masih `gate/transaction` raw_data | coexistence plan: rekonsiliasi, lalu matikan |
| R6 | **Kartu lama tanpa device ID** | Seed-on-first-touch (K-B1) |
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
- [x] Keputusan yang butuh konfirmasi Aji dipisah eksplisit (K-A, K-B, K-C)
- [x] Tidak ada kode produk ditulis sebelum disetujui
- [ ] ⛔ Menunggu persetujuan Aji + jawaban K-A / K-B / K-C
