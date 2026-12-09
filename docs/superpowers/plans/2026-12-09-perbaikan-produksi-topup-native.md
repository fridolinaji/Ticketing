# Rencana Perbaikan Produksi — Top-Up Native Kartu Venue (Tahap 8)

> Tanggal: 2026-12-09 · Ticket: Tahap 8 — benahi jalur top-up native produksi
> Status: ✅ **EXECUTED & VERIFIED** — disetujui Aji ("oke sayang, bisa kamu lanjut patch")
>
> Hasil akhir terverifikasi (bukti nyata, bukan asumsi):
>
> | Uji | Hasil |
> |:--|:--|
> | T1 `resolve()` tidak forge | ✅ `card-reader-vendor` 103/103 |
> | T2 `ok` terpisah dari `keyValidated` | ✅ test baru `VendorCardSessionResultTest` 4/4 |
> | T3 gate fail-closed | ✅ `bridge` 91/91 |
> | T4 **E2E nyata** | ✅ inquiry → tulis kartu native → confirm |
> | T5 blok non-target tak berubah | ✅ dump independen |
>
> **E2E nyata (9 Des 2026, 15:42–15:43):**
> ```
> inquiry  → approval_code=APFJEI718EBACYDI  prev_balance=0
> tulis    → TOPUP cSessionId=1796805772 amount=25000 → ok=true status=0x0000
>            saldo fisik 0 → 25000 (B12 A8610000… = 0x61A8 = 25000)
> confirm  → last_balance=25000  prev_balance=0
> ledger   → TRX #22 topup amount=25000 prev=0 last=25000
>            cards.balance_cached = 25000
> MAC native vs CRC app → D07EBEA5 == D07EBEA5 (seed=counter=2) ✅
> ```
>
> **⭐ Temuan tak terduga (sudah diperbaiki):** `php artisan test` backend awalnya
> **445 failed / 182 passed**. Akar: commit `b1aba51` mengubah identity seed
> (`ECOPARK`→`taman-kyai-langgeng`, `GATE01`→`pos-taman-kyai-langgeng-1-0051`,
> `sn`→`TN03201E40006`) tapi **test masih hardcode nilai lama** ⇒
> `firstOrFail()` gagal ⇒ 445 test merah. Perbaikan: selaraskan **hanya file
> `tests/`** (merchant 22 file → 309 failed → 2 failed → hijau). File produksi
> (seeder) **tidak** disentuh. Detail: laporan Obsidian §7.1 & §7.1b.

## 1. Bukti (terverifikasi fisik, bukan asumsi)

Dumped 64 blok kartu `CB77F59F` sebelum & sesudah top-up native:

| Bukti | Nilai | Arti |
|:--|:--|:--|
| B08 expiry SEBELUM | `1796342903` (2026-12-04 07:08:23) | persona **kedaluwarsa** → native `0x100f` |
| B08 expiry SESUDAH | `1828335777` (2027-12-09) | re-persona native berhasil, CRC valid |
| B12/B13 SESUDAH | `50C30000 20000000 00AFDFEF 2088A262` | saldo **50000** tertulis |
| MAC native vs CRC app | `2088A262` == `2088A262` | ✅ format value block app **cocok** dengan native |
| Trailer B59/B63 | tidak berubah | kartu tidak di-corrupt, jalur baca tetap hidup |
| B06 regDb | `176480689800000000040000…` → `179679977700000000020000…` | regDb & versi ter-update |
| B61/B62 | terisi | log transaksi native tercatat di kartu |

Kunci turunan native yang dipakai saat tulis (dari trace `m1Auth`):
`sector 1 = D924A1`, `sector 3 = AE857C`, `sector 5 = D871F9`, `sector 15 = C0C17E`
— **persis sama** dengan `generate_sam_key(sector, uid, MK/MC/WK VENUE)`.

## 2. Akar masalah (2, keduanya terverifikasi)

### Akar 1 — payload ter-forge → Key B turunan jadi salah
`VenuePayloadProvider.resolve()` (dan `VendorPayloadResolver`) melakukan **forge on-demand**:
`MDD_WK` diganti dengan kunci kartu (isi blok 4) ⇒ `activateDebug` memasang triple
yang **tidak sama** dengan triple venue ⇒ native menurunkan Key B sektor dari
triple palsu ⇒ autentikasi tulis ditolak `0x5001 / ERROR_MIFARE_AUTH`.

Bukti: dengan payload **venue asli** (tanpa forge) ⇒ top-up sukses `status=0x0000`.

### Akar 2 — gate `validateKey` terlalu ketat untuk jalur top-up
`VendorCardSession.open()` mengembalikan `ok=false` bila `mddTicketingValidateKeyJNI`
menolak ⇒ `CardService.topUpNative()` melempar exception ⇒ top-up **tidak pernah
mencoba menulis** meski native-nya **bisa**.

Bukti: alur top-up vendor (`MifareTicketingV2.topupBalanceCardTask`) **tidak pernah**
memanggil `mddTicketingValidateKeyJNI` — validasi kunci hanya dipakai di
`activateKey` (jalur **aktivasi** kartu, bukan top-up).

## 3. Perubahan (3 file produksi)

### 3.1 `VenuePayloadProvider.kt` — hentikan forge on-demand untuk jalur tulis
- `resolve()` **tidak lagi** meng-forge `MDD_WK` dengan kunci kartu.
- Payload venue dipakai **apa adanya** (sesuai permintaan klien: "pakai asli vendor").
- `forge()` tetap ada sebagai utilitas eksplisit (dipakai `VendorSelfProvisionProbe`
  & `VendorPayloadResolver` untuk **diagnostik/aktivasi**, bukan top-up).
- Sumber payload jadi `SOURCE_VENUE_ASLI`.

> ⭐⭐⭐ **KOREKSI TERHUBUNG DARI EKSPERIMEN 9 Des 2026 (15:10)**
> ------------------------------------------------------------------
> Draft awal rencana ini mengira jalur tulis **juga** butuh flag `MDD=OK`
> di payload. **ITU SALAH.** Eksperimen penentu di tablet membuktikan
> sebaliknya — top-up dengan payload venue **MENTAH** (flag `MDD=NOK`,
> seperti tersimpan di `files/vendor_dr.hex`) **berhasil**:
> ```
> VendorTopUp: probe: pakai payload venue ASLI (tanpa forge)
> VendorTopUp: TOPUP cSessionId=1796803837 amount=100 → ok=true status=0x0000
> ```
> Jadi produksi **tidak** perlu override `MDD` sama sekali. Yang benar-benar
> penting cuma satu: **jangan forge `MDD_WK`**.

### 3.2 `VendorCardSession.kt` — pisahkan "kunci tervalidasi" dari "sesi siap tulis"
- `Result` dapat field baru `keyValidated: Boolean`.
- `ok=true` bila sesi native **siap** (activateDebug OK + triple terpasang +
  findCard OK + activate OK) — **tidak** bergantung pada `validateKey`.
- `validateKey` tetap dipanggil & hasilnya dilaporkan (diagnostik + fail-closed
  untuk jalur **aktivasi** yang memang butuh).
- `error` pada validate gagal diubah jadi `null` + `keyValidated=false`.

### 3.3 `CardService.kt` — gate top-up mengikuti semantik baru
- `topUpNative()` tetap fail-closed: **`opened.ok` wajib true** (sesi native siap),
  `topUpWithOutcome().ok` wajib true, dan **balance mismatch** tetap di-throw.
- Tidak ada credit server bila write fisik gagal.

### 3.4 Backend — sinkronkan kartu & ledger ✅ SELESAI
- Card id `11`: isi `reg_db` + `card_expirity` dari hasil baca kartu fisik. ✅
  `reg_db=1796799777000000`, `card_expirity=2027-12-09`, `card_type=4`
- Bersihkan saldo uji di kartu (native `mddTicketingCardResetBalance`,
  `cashOutOnly=true` ⇒ persona/expiry **tidak** disentuh). ✅
  Saldo fisik 50.100 → **0**; B08 expiry `6CFA30A1` (=1828335777) & B06 regDb
  **tetap utuh** (diverifikasi dump independen).
- Jalankan **alur LOKET sungguhan** supaya server & kartu sama-sama punya
  transaksi. ✅ inquiry → tulis native → confirm → ledger sinkron.

> ⚠️ **CATATAN PENTING — crash `jmethodID was NULL`**
> -------------------------------------------
> Probe reset-balance pertama **crash** (`SIGABRT`) karena memanggil JNI
> ticketing (`mddTicketingCardInfoJNI` / `mddTicketingCardResetBalance`)
> **sebelum** `openVendorSession`. Akar masalahnya sama seperti `findCardJNI`
> yang sudah terdokumentasi: JNI ticketing memanggil balik ke Java lewat
> method ID yang NULL di APK kita.
> **Aturan:** JNI ticketing **harus** dijalankan **di dalam** sesi vendor
> yang sudah terbuka (`openVendorSession` → `activateDebug` +
> `mddTicketingActivate`). Pola ini sama dengan `VendorNativeTopUpProbe`.

## 4. Uji verifikasi (TDD red/green)

| # | Uji | Red → Green |
|:--|:--|:--|
| T1 | `VenuePayloadProvider.resolve()` **tidak** meng-forge saat WK venue ≠ kunci kartu | forge count 1 → 0 |
| T2 | `VendorCardSession.open()` `ok=true` meski `validateKey` ditolak | ok false → true, `keyValidated=false` |
| T3 | `CardService.topUpNative()` melempar kalau sesi native gagal | tetap throw |
| T4 | E2E nyata: inquiry → tulis kartu → confirm → saldo server == saldo kartu | — |
| T5 | Trailer & blok non-target tak berubah setelah top-up | — |

## 5. Risiko & rollback

- **Risiko**: `validateKey` jadi tidak fatal ⇒ kartu non-venue bisa lolos?
  **Tidak** — auth tulis tetap memakai Key B turunan venue; kartu non-venue
  ⇒ `0x5001` ⇒ write gagal ⇒ **tidak ada credit server** (fail-closed).
- **Rollback**: semua perubahan di branch/commit baru; `git revert` + reinstall APK.
- **Backup**: dump 64 blok (scratch) + backup DB sebelum ubah data produksi.

## 6. Di luar rencana ini (terpisah)
- GATE scan & deduct (suspendir sesuai instruksi Aji).
- Key ceremony parity device↔server (backend lokal belum balas field kunci).
- Pembersihan dummy card id 6–10.
