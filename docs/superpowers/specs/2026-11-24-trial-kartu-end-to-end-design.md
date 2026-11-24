# Design Doc — Trial Kartu End-to-End (TKL Ecopark)

> **Tanggal:** 24 Nov 2026 · **Fase:** P1-Trial · **Status:** ⏳ menunggu persetujuan
> **Sumber kebenaran domain:** audit binary `docs/device/Kontrak-Device.md` + decompile vendor
> (`docs/card-engine/Analisis-Korpus-APK-Loket.md`)
> ⭐ **Aturan urutan di §1 berasal dari kutipan klien**, diperkuat bukti decompile vendor —
> **bukan** dari `Kontrak-Device.md` (dokumen itu tidak menyebut urutan potong-vs-palang;
> yang tertulis hanya alur *tiket*: "server validasi → tablet buka barrier → sensor").
> (decompile `co_id_mdd_gatep18q.apk` / `GP18Q_1.56` + `dolan_tablet.apk`)

---

## 1. Catatan penting dari klien (dipakai sebagai aturan)

> "Ketika kartu di tap di gate dan **saldo sudah berhasil terpotong dari kartu**, maka
> dia akan menggerakkan/memutar motor/dinamo di palang gate agar terbuka."

### ⭐ Aturan urutan (WAJIB, tidak bisa ditawar)

```
1. kartu ditap
2. device baca kartu (UID, REG DB, saldo, counter)
3. device cek: saldo >= biaya gate?
4. device POTONG di kartu  ← nilai block ditulis, counter++
5. device buka palang  ← motor/dinamo berputar, *OUT{n}ON#
6. device catat LOKAL (antrean, SQLite/lokal queue)
7. device sync ke server  ← ASYNC, boleh offline
8. sensor mendelike orang lewat → lapor
```

### Tiga aturan turunan

| # | Aturan | Alasan |
|:-:|:--|:--|
| A | ⭐ **Palang TIDAK BOLEH terbuka kalau potong saldo gagal** | Saldo hilang + pengunjung terkunci = pengalaman terburuk |
| B | ⭐ **Kalau potong saldo SUDAH berhasil tapi palang gagal → refund LANGSUNG KE KARTU** | Duit visitor sudah terpotong, dia harus tetap bisa masuk. Refund ke **kartu** (bukan ke server) karena kartu = sumber kebenaran saldo |
| C | ⭐ Potong saldo harus **idempoten** (anti tap ganda) | `MifareCardSession` sudah punya counter anti-replay; `reff_no` di server jadi pagar kedua |

⭐ Konsekuensi untuk trial: **urutan 4→5→6 wajib diuji**, bukan cuma "saldo berubah".

---

## 2. Apa yang TERBUKTI dari audit APK (bukan asumsi)

### 2.1 Yang client gate (`GP18Q_1.56`)=pakai

| # | Endpoint | Body | Status |
|:-:|:--|:--|:--|
| 1 | `POST /dolan/v1/ticket/inquiry` | `{ticket_no, terminal}` | ✅ dipakai |
| 2 | `POST /dolan/v1/ticket/redeem` | `{ticket_no, terminal}` | ✅ dipakai |
| 3 | `POST /dolan/v1/ticket/exit` | `{ticket_no, terminal}` | ✅ dipakai |
| 4 | `POST /dolan/v1/gate/sync` | `{terminal}` | ✅ dipakai |
| 5 | `POST /dolan/v1/key-ceremony` | `{debug_token, sn, enable_mdd_card}` | ✅ dipakai |
| 6 | `POST /gate/transaction` | `CardTransaction` | ✅ dipakai |

⭐ 8 endpoint `GBKService` (`/gate/config`, `/gate/activity`, `/gate/availability`, …)
**tidak pernah dipanggil** di versi ini → tidak perlu diimplementasikan.

### 2.2 `TerminalData` (hasil `gate/sync`) — sumber harga di device

```json
{ "terminal": "GATE01", "type": "2", "merchant": "ECOPARK",
  "product": ["Wahana Utama"], "product_code": ["WHA-001"],
  "default_product_code": "WHA-001", "product_price": 50000,
  "status": "online", "enable_mdd_card": 1, "debug_token": "…" }
```

⭐ **`product_price` datang dari server lewat sync** → device tahu harga tanpa
hardcode. `enable_mdd_card` = toggle mode kartu.

### 2.3 `CardTransaction` — memuat gate & produk

`gate_id, raw_data, bank_mid, bank_type, bank_tid, card_number, amount,
last_balance, prev_balance, reader_date, transaction_type, perso_reff,
product_id, kode_gate`

`transaction_type` ∈ `topup|deduct|redeem|refund|void|exit_reset|adjustment`

⭐ **`kode_gate` + `product_id`** → gerbang mana & produk mana → harga.
⭐ **`raw_data`** → jejak audit tap (bukti).

### 2.4 Hardware gerbang (serial, `co.id.mdd.p18qlib`)

| Perintah | Format | Respons |
|:--|:--|:--|
| Output ON | `*OUT{channel}ON#` | `OUTPUT ON OK` |
| Output OFF | `*OUT{channel}OFF#` | `OUTPUT OFF OK` |
| Trigger | `*TRIG{channel}#` | `TRIGGER OK` |
| Sensor | — | `INPUT ON` / `INPUT OFF` |

**9600 baud, 4 channel.** Tablet = gate controller.
⭐ `GateBarrierProtocol.kt` (sudah ada; terkunci lewat *unit test perilaku*) **tidak diubah**.

### 2.5 Setting device (`SettingsFragment`)

| Key | Default | Arti |
|:--|:--|:--|
| `GATE_INTERFACE_PORT` | `/dev/ttyS2` | port serial gerbang |
| `GATE_INTERFACE_IN` | `1` | channel sensor masuk |
| `GATE_INTERFACE_OUT` | `1` | channel trigger keluar |
| `GATE_INTERFACE_WAIT_INPUT` | `0` | timeout tunggu orang lewat |
| `MODE_GATE_OUT` | `false` | mode gate = scan **keluar** bukan masuk |
| `MINIMUM_EXPIRITY_DATE` | — | masa berlaku minimum kartu |
| `MIFARE MID / TID / Mandiri SAM slot` | — | parameter kartu + SAM |
| `SPV_PASSWORD` | `<factory default>` | ⚠️ **wajib dirotasi** |

⭐ `MODE_GATE_OUT` = **"gate masuk" vs "gate keluar" adalah setting device**,
bukan entitas terpisah.

⭐⭐ **`sam_report`** ada di body request top-up/deduct → **kartu memakai kripto
DESFire dengan SAM (Secure Access Module) yang ada di dalam device**.

### 2.6 Top-up 3 fase (loket)

```
POST /topup-inquiry    → validasi kartu & saldo → approval_code
POST /topup-amount-list → daftar nominal
POST /topup-confirm     → setor + approval_code + sam_report
```

### 2.8 ⭐⭐ TERVERIFIKASI LANGSUNG DARI KODE VENDOR (decompile, bukan asumsi)

Bukti lengkap: `docs/card-engine/Analisis-Korpus-APK-Loket.md` (47 KB, 8.493 file
`.java` hasil decompile APK loket `2.0.54-D8-TKL`).

**⭐ URUTAN TOP-UP — KARTU DULU, SERVER SUSULUL:**
```
PembayaranFragment.doTopUpBalance()            (:5011)
  └→ MifareTicketingV3.topupBalanceCard(ticket, amount)
       └→ topupBalanceCardTask()                (:1596)
            └→ mddTicketingBalanceTopupJNI()    ★ TULIS VALUE BLOCK KARTU
MainActivity.onSuccessTopupBalanceCard()        (:7879)
  └→ POST /topup-confirm                        ★ SERVER, SETELAH KARTU
```

**⭐ URUTAN DEDUCT — POTONG KARTU DULU, SERVER ASYNC:**
```
setPrevBalanceCardDeduct()  → cek "Saldo Tidak Mencukupi" → doDeduct()
  └→ MifareTicketingV3.deductBalanceCardTask()  (:2018)
       └→ mddTicketingDeductJNI()               ★ POTONG SALDO DI KARTU
  └→ onSuccessDeductBalanceCard() → Prepaid{DEDUCT} → SQLite lokal
  └→ CloudService.SyncData() → POST /pos/transaction   ★ ASYNC, BISA OFFLINE
```

| Konsekuensi | Arti untuk desain kita |
|:--|:--|
| ⭐ **Kartu sudah berisi saldo baru saat `topup-confirm` dipanggil** | **Kartu = sumber kebenaran saldo.** Ledger server = cermin/rekonsiliasi, bukan kebenaran |
| ⭐ Kalau `topup-confirm` gagal/offline, saldo kartu **tetap bertambah** | wajib ada jalur kirim ulang (`SyncDataPrepaidTopupNotConfirm`) — pola yang sudah kita punya di `device_sync_batches` ✓ |
| ⭐ Server sync **asinkron & boleh offline** | ⭐ **Palang TIDAK boleh menunggu server.** Pembukaan palang ditentukan oleh sukses di KARTU |
| ⭐ Identitas kartu = `ticket.getRegDb()` → `perso_reff` | lookup kartu pakai **REG DB**, bukan `card_number` |
| ⭐ `getMKey()` native 48 byte → `initApiKey()` memecah MK/MC/WK (16+16+16) → `initDeriveKey()` menurunkan DK | ⭐ **Device memegang kunci** ⇒ Opsi A terkonfirmasi sebagai model vendor untuk build TKL |
| ⭐ `library/v1/*` hanya aktif di build `-sb-` (server-binding); build TKL `2.0.54-D8-TKL` **tidak** memakainya | Opsi B = deployment berbeda, bukan mode yang dipakai klien ini |
| ⚠️ `ApiUtils.encryptRequest()` menulis **DK ke logfile** tiap request | ⭐ **JANGAN tiru** — aturan no-secrets-in-code kita |

### 2.9 ⚠️ 9 endpoint `library/v1/*` — server kripto TERPISAH (8 kontrak vendor + `audit-history` tambahan kita)

`card-info`, `topup-balance`, `deduct-balance`, `post-perso`, `redeem-ticket`,
`card-refund`, `topup-tickets`, `void-balance`

Body = `SecureApiRequest { "data": "<base64>" }`, terenkripsi **AES/CBC/PKCS5Padding**.
⭐ Milik server kripto kartu terpisah — **kontrak & kunci TIDAK boleh di-reuse**
(hard rule: isolasi tenant, no secrets in code). → **butuh keputusan klien** (§7).

---

## 3. Model domain final (dikonfirmasi klien)

⭐ **Kartu = stored value (prepaid) murni. Tidak ada tiket menempel di kartu.**

| Alur | Peristiwa | Dampak saldo |
|:-:|:--|:--|
| 1 | **Registrasi kartu** (loket) | saldo awal (opsional) |
| 2 | **Top-up kartu** (loket) | **+ nominal** (2 fase, lalu tulis value block) |
| 3 | **Tap GATE MASUK** | **− biaya masuk** → palang buka |
| 4 | **Tap GATE WAHANA** | **− harga wahana** → palang buka |
| 5 | Keluar (opsional) | `exit_reset` |

⭐ Tidak ada "tiket masuk" terpisah — **biaya masuk = harga produk pada gate masuk**.

### Rantai master data (sudah ada di DB)

```
TERMINAL (GATE01) ──gate_sectors──> PRODUCT_SECTOR ──> PRODUCTS (code, price)
        │
        └─ TAP KARTU → potong harga produk dari saldo (CardLedger::debit)
                       → catat card_transactions (lewat `CardLedger::debit`) → catat `card_session`
  ⭐ **writer `card_sessions` BELUM ada di produksi** (hanya report yang membacanya) ⇒ pekerjaan BARU
```

⭐ `product_prices` + `gate_sectors` + `product_sectors` sudah ada; tinggal diisi
produk **biaya masuk** + produk **wahana**.

---

## 4. Pendekatan + rekomendasi

| # | Pendekatan | Trade-off |
|:-:|:--|:--|
| 3 | ~~Emulator Android~~ | ❌ buang — KVM tidak tersedia, sudah 3x dicoba |
| 1 | Kartu virtual "klik" di browser | ⚠️ cepat, tapi **kripto value block asli tidak tersentuh** → lapisan paling rawan tidak teruji |
| **2** | ⭐ **Kartu simulasi dengan kripto asli** | ✅ **REKOMENDASI** — `CardReader` interface 5 method → cukup 1 implementasi baru. `MifareCardSession`, `ValueBlockCrc`, `CardLedger` **dipakai apa adanya** |

### Kenapa Opsi 2

⭐ `CardReader` sudah berupa interface:

```kotlin
interface CardReader {
    fun findCard(timeoutMs: Int = 5000): CardHandle?
    fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean
    fun readBlock(handle: CardHandle, block: Int): ByteArray
    fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean
    fun isPresent(handle: CardHandle): Boolean
}
```

⇒ kartu simulasi = 1 kelas baru. **Tidak ada kode produksi yang ditulis ulang**,
tidak ada crypto yang diduplikasi (server & device tetap 1 sumber kebenaran
per bidangnya: value block = device, ledger saldo = server).

⭐ **Status paritas CRC (hasil builder check):** algoritma PHP & Kotlin **sudah IDENTIK**
(tabel CRC-32 & semantik xor sama; MAC blok `50c30000010000000200000000000000` →
`98807df5` di kedua sisi).
⭐ **Yang BELUM ada: fixture bersama** — vektor PHP (12) & Kotlin (17) **0 yang identik**,
jadi paritasnya kebetulan benar tapi belum *terkunci*.
⭐ **Pola sudah ada** → `crypto-service/tests/Fixtures/golden_vectors.json` +
`parity_vectors.txt` + `docs/crypto-service/Kontrak-Library-Crypto.md`.
⇒ **Perbaikan: satu fixture JSON yang dibaca PHP & Kotlin** (di luar cakupan trial,
tapi wajib sebelum kartu fisik dipakai).

---

## 5. Desain

### 5.1 Komponen baru

### 5.0 ⭐⭐ YANG SUDAH ADA — reuse, jangan tulis ulang

⭐ Ditemukan saat verifikasi (bukan asumsi) — **7 dari 12 kebutuhan sudah jadi**:

| Kebutuhan | Sudah ada di | Bukti |
|:--|:--|:--|
| ⭐ **Kripto kartu sisi server** (cardInfo/topup/deduct/refund/void/redeem/perso/audit) | `app/Services/Library/LibraryCardService.php` (9 method) + `routes/internal.php` → `/internal/library/v1/*` | ⭐ **INI yang membuat trial bisa web-only** |
| ⭐ **Service kripto terpisah** | `crypto-service/` (31 file, service PHP mandiri) + `docs/crypto-service/Kontrak-Library-Crypto.md` | Kontrak "terverifikasi byte-per-byte (PHP OpenSSL == Java JCE)". Punya `tests/Fixtures/golden_vectors.json` + `parity_vectors.txt` — ⭐ **pola fixture bersama sudah ada, tinggal ditiru untuk PHP↔Kotlin** |
| ⭐ **Ledger saldo + sesi** | `app/Services/Prepaid/CardLedger.php` | `credit()`/`debit()` → `card_balances` |
| ⭐ **Top-up 2 fase** | `app/Services/Prepaid/TopupService.php` | `inquiry`→`approved`→`confirm` |
| ⭐ **Sinkron offline kartu** (topup/deduct/refund, idempoten) | `app/Services/Sync/SyncBatchService.php` | `TYPE_TOPUP`/`TYPE_SALE`/`TYPE_REFUND`; test "same reff no tidak dihitung dua kali" |
| ⭐ **Harga per gerbang ke device** | `app/Services/Sync/MasterDataService.php` | `kodeGate` + `nameGate` + `quantity` + **`price`** + `productCode` |
| ⭐ **Laporan kartu** | `app/Http/Controllers/Api/Report/CardController.php` | mutasi saldo, `kode_gate`, `card_sessions` |
| ⭐ **Protokol palang** (pure, teruji) | `shared/.../gate/hardware/GateBarrierProtocol.kt` | `*OUT{n}ON#` → `OUTPUT ON OK` — **tidak diubah** |

### 5.1 Komponen BARU (hanya 5)

| # | Komponen | Lokasi | Peran |
|:-:|:--|:--|:--|
| 1 | `CardRegistrationService` | `backend/app/Services/Card/` | registrasi kartu (loket): buat `cards` + **writer `card_sessions` baru** (tabel & report sudah ada, writer-nya belum) |
| 2 | `CardGateService` | `backend/app/Services/Card/` | ⭐ **orchestrasi tap kartu di gerbang** (urutan §5.3) |
| 3 | `GateWebController` (+method kartu) | `backend/app/Http/Controllers/Api/Gate/` | endpoint web mode kartu |
| 4 | `LoketWebController` (+method kartu) | `backend/app/Http/Controllers/Api/Loket/` | registrasi + top-up kartu |
| 5 | `card/index.blade.php` + tab kartu di `gate` | `backend/resources/views/` | 3 layar: registrasi · top-up · gate mode kartu |

⭐ **Trial 100% web-side** — tanpa perubahan Android, tanpa reader, tanpa kartu fisik.
Kartu virtual pada trial = baris `cards` + ledger server; **penulisan value block
MIFARE asli baru relevan saat kartu fisik ditap** (fase berikutnya).

### 5.2 Layar

**A. Registrasi kartu** (`/loket/kartu/registrasi`)
Input: nomor kartu, nama (opsional), masa berlaku, saldo awal (opsional).
Aksi: validasi → simpan (`cards.registered_at`, `status=active`) → tampilkan kartu.

**B. Top-up kartu** (`/loket/kartu/topup`)
Cari kartu → tampilkan saldo → pilih nominal (`topup-amount-list`) →
`topup-inquiry` → `topup-confirm` → **tulis saldo ke kartu** → struk.

**C. Gate mode kartu** (`/gate` → tab Kartu)
Terminal → tap → tampilkan saldo sebelum / biaya / saldo sesudah →
**Potong & buka palang** (urutan 1→8) → palang **tidak** buka bila saldo kurang.

**D. Panel kartu virtual** (`/trial/kartu`)
Daftar kartu + saldo + tombol **"Tap"** (meniru reader) + value block hex.

### 5.3 `CardGateService` — inti urutan (aturan §1)

```
tap(cardUid)
 1. authenticate + read balance            (MifareCardSession.readBalance)
 2. fee = harga produk untuk gate ini      (product_prices + gate_sectors)
 3. if balance < fee → GAGAL, palang TIDAK dibuka, pesan "saldo kurang"
 4. deduct di kartu                        (MifareCardSession.deduct → counter++)
 5. ⭐ buka palang: *OUT{n}ON# → "OUTPUT ON OK"   ← TIDAK menunggu server
 6. catat LOKAL + antrean sync              (idempoten reff_no)
    ⭐⭐ JANGAN insert `card_transactions` sendiri — `CardLedger::debit()` sudah
       menuliskannya (satu transaksi: card_transactions + card_balances +
       cards.balance_cached + card_histories). Tabel punya
       UNIQUE(merchant_id, idempotency_key) ⇒ insert kedua akan GAGAL.
 7. if palang GAGAL → rollback: refund LANGSUNG KE KARTU + catat refund
    ⭐ **Keputusan audit: 2 baris** (`deduct` lalu `refund`), bukan 1 baris `void`
       — lebih mudah direkonsiliasi dengan mutasi yang terjadi di kartu
 8. sync ke server saat online              (async, boleh offline)
```

⭐ Langkah 7 (rollback) adalah **pen tambahan** yang tidak ada di kontrak lama —
tetapi wajib, kalau tidak pengunjung kehilangan uang tanpa masuk.

### 5.4 Key ceremony

⭐ Audit menunjukkan device meminta sesi kunci ke `POST /dolan/v1/key-ceremony`
dengan `{debug_token, sn, enable_mdd_card}`.
Untuk trial: server membangkitkan bahan kunci **per-terminal-per-sesi**, dipakai
`CardKeys` di device. Kunci **tidak** pernah disimpan dalam repo atau log.

### 5.5 Data trial

| Data | Nilai |
|:--|:--|
| Tenant | `ECOPARK` |
| Produk 1 | `ENT-001` "Tiket Masuk Taman" — harga **10.000** ⭐ **BELUM ADA di DB** |
| Produk 2 | `WHA-001` "Wahana Utama" — harga **50.000** (sudah ada) |
| Produk 3 | `WHA-002` "Kereta Mini" — harga **25.000** |
| Terminal | `GATE01` (pintu masuk → ENT-001), `GATE02` (wahana → WHA-001) ⭐ **`GATE02` belum ada** (hanya GATE01) |

⭐ **Data trial harus DIBUAT** (bukan "diisi") — 4 tabel: `products` + `product_prices` +
`product_sectors` (kode_gate) + `gate_sectors` (terminal_id → product_sector_id).
| Kartu demo | 3 kartu, saldo awal 0 |

---

## 6. Yang TIDAK bisa dikerjakan di trial ini (jujur)

| # | Item | Alasan | Kapan |
|:-:|:--|:--|:--|
| 1 | ⭐ **Kartu fisik sungguhan** | butuh **reader + kartu fisik**. ⭐ **SDK vendor SUDAH DITEMUKAN** (`mifare_mdd_lib`, `getMKey()` 48 byte, `initApiKey()` pecah MK/MC/WK) — yang kurang tinggal perangkat + kartu | saat hardware tersedia |
| 2 | ⭐ **Server kripto `library/v1/*`** | server & kunci terpisah, tidak ada di repo | **butuh keputusan klien** (§7) |
| 3 | Motor/dinamo palang asli | butuh gerbang fisik | saat hardware tersedia |
| 4 | Cetak struk final | butuh contoh struk + logo klien | saat contoh diberikan |
| 5 | QRIS / EDC | integrasi pihak ketiga | fase lanjutan |
| 6 | APK gate terpasang di tablet | butuh tablet | saat tablet tersedia |

⭐ **Yang TIDAK dilakukan:** APK asli `co_id_mdd_gatep18q.apk` **tidak ada di
mesin ini** — audit-nya ada (`Kontrak-Device.md`), file APK-nya tidak.
⇒ Kalau klien bisa menyediakan APK-nya, alur/UI bisa dicocokkan **persis**
dengan aslinya. Permintaan ini.

---

## 7. Keputusan yang dibutuhkan dari klien

### ⭐ Keputusan 1 — ⭐⭐ SUDAH TERJAWAB DARI KODE (tidak perlu diputuskan manual)

⭐ **Kedua jalur sudah ada di kode kita**, jadi pertanyaannya gugur:

| Jalur | Status di repo kita |
|:--|:--|
| **A** — device pegang kunci (SAM), server submahan lewat key ceremony | ✅ `MifareTicketing.initApiKey()` (vendor) + `CardKeyService` (kita, untuk device) |
| **B** — server kripto terpisah pegang kunci | ✅ **`LibraryCardService` + `/internal/library/v1/*` — SUDAH TERBANGUN** |

⭐ Untuk **trial** → pakai **B** (server-side) karena tidak butuh reader/kartu fisik.
⭐ Untuk **produksi** → vendor memakai **A** pada build TKL (server-binding hanya di
build `-sb-`). ⭐ **⇒ kita implementasikan BOTH**: trial pakai B, dan bridge Android
sudah punya jalur A (`MifareCardSession`) untuk kartu fisik.

⭐ **Yang TIDAK boleh tiru dari vendor:** `ApiUtils.encryptRequest()` menulis **DK ke
logfile** tiap request. Rules kita: kunci tidak pernah masuk log.

### (arsip) Opsi A vs B — sudah selesai, tetap diringkas

| Opsi | Isi | Implikasi trial |
|:--|:--|:--|
| **A** ⭐ | **Device pegang kunci** (SAM di dalam device; server hanya submahan kunci lewat key ceremony) | ✅ **TERKONFIRMASI dari kode vendor** (`getMKey` → MK/MC/WK → DK, di device). Build TKL `2.0.54-D8-TKL` memang memakai mode ini |
| **B** | Server kripto terpisah (`library/v1/*`) yang memegang kunci | ❌ **Terblokir** — butuh server + kunci klien |

⭐ **Rekomendasi: A untuk trial** — sesuai kontrak `key-ceremony` yang sudah
terdokumentasi, dan **tidak melanggar aturan isolasi** (kunci tidak di-reuse,
tidak masuk repo). Kalau ternyata klien punya server kripto (B), layer itu
saja yang diganti — kontrak & alur loket tetap sama.

### Keputusan 2 (opsional, bisa menyusul)
Untuk trial, **kartu simulasi**menggantikan kartu fisik ya? (rekomendasi: ya, supaya
alur inti bisa dicoba sebelum hardware siap).

---

## 8. Rencana verifikasi

| # | Uji | Cara | Lolos bila |
|:-:|:--|:--|:--|
| 1 | Registrasi kartu | UI + API test | kartu aktif, `registered_at` terisi |
| 2 | Top-up 2 fase | UI + API test | saldo naik, ledger `credit` cocok |
| 3 | ⭐ **CRC silang** | fixture blok sama → PHP vs Kotlin | **byte identik** |
| 4 | ⭐ **Urutan potong→catat→buka** | E2E | urutan terbukti, `*OUT1ON#` terkirim **setelah** deduct |
| 5 | ⭐ **Palang tidak buka saat saldo kurang** | E2E | respons gagal, **tidak ada** `*OUT{n}ON#` |
| 5b | ⭐⭐ **Urutan `*OUT{n}ON#` TERKIRIM SETELAH potong saldo** | E2E + stub bridge yang mencatat timestamp | log stub: `deduct` → `barrier/open` (bukan sebaliknya) |
| 6 | ⭐ **Rollback saat palang gagal** | E2E (paksa palang error) | saldo kembali penuh + transaksi refund tercatat |
| 7 | Tap ganda | E2E | counter naik → tap kedua ditolak |
| 8 | Laporan | UI laporan | mutasi saldo & pendapatan konsisten |
| 9 | Regression | suite penuh | 543 lulus + test baru |

---

## 9. Blast radius (tidak boleh rusak)

| Komponen | Jaminan |
|:--|:--|
| `shared/card/*` | **tidak diubah** — saat ini terkunci lewat *unit test perilaku*. ⭐ belum ada manifest checksum; bila ingin klaim "byte-per-byte" bertahan → perlu guard integritas (file baru, di luar cakupan trial) |
| `shared/crypto/TripleDes.kt` | **tidak diubah** |
| `GateBarrierProtocol.kt` | **tidak diubah** |
| Alur tiket non-kartu | **tidak disentuh** — mode kartu = jalur terpisah |
| `CardLedger`, `TopupService`, `ValueBlockCrc` | dipakai apa adanya, tanpa modifikasi |
| API prepaid 11 endpoint | kontrak tidak berubah |

---

*Design doc ini menunggu persetujuan sebelum ada kode yang ditulis.*
