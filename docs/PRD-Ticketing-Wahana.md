# PRD — Sistem Ticketing Wahana (Rebuild Server, Flow Existing)

| Item | Nilai |
|:--|:--|
| **Dokumen** | PRD v0.1 (DRAF AWAL untuk diskusi) |
| **Tanggal** | 11 November 2026 |
| **Klien** | TKL Ecopark — Magelang, Jawa Tengah |
| **Sumber** | Audit sistem existing 3 target (Web admin · APK Loket · Device Gate) |
| **Status** | 🟡 Draft — **belum disetujui** · menunggu review Aji |
| **Kedokumen** | Rujukan teknis lengkap: `Design-Doc-Ticketing-Wahana.md` |
| **Catatan** | Dokumen ini **tidak** memuat kredensial, kunci, atau path internal |

---

## 1. Latar Belakang

Sistem ticketing & operasional wahana TKL Ecopark berjalan hari ini dengan:

- **Web admin panel** — Flutter Web + backend Strapi v4. ⭐ Source backend **tidak ada**; server lama di site **sudah hilang**.
- **APK loket** (`com.mdd.dolan_tablet` v2.0.54) — POS + ticketing MIFARE, native + WebView, **tetap dipakai**.
- **Device gate** (`co.id.mdd.gatep18q` v1.56) — native Kotlin, **tetap dipakai**, 99 terminal terpetakan.

⭐ **Fakta penggerak:** server lama di site hilang → produk yang dibangun adalah **tier server**
(atu lokal di site + satu di kantor pusat), **bukan** aplikasi klien yang baru.

⭐ **Prinsip yang mengatur (Aji, Sesi 38):**

> *"Dari sistem existing yang kita gunakan ulang hanya flow nya saja, ingat hanya flow! Untuk
> semuanya itu kita akan build sendiri, yang penting flow nya tetap sama dengan sistem existing."*

| Kategori | Isi |
|:--|:--|
| ✅ **REUSE** — flow & spesifikasi saja | alur bisnis · struktur layar & navigasi · kontrak API (shape) · model data & aturan bisnis · format & algoritma kartu · tabel kode error · format laporan |
| 🔨 **BUILD** — 100% kode baru | backend API · admin panel web · **⭐ APK gate (Android/Kotlin)** · **⭐ APK loket (Android/Kotlin)** · panel operasional lisensi · sync service · **⭐ engine kartu (kripto: MAC/CRC + tulis value block + triple key)** |
| ⭐ **WAJIB kompatibel** — kontrak dengan **aset fisik klien** | Kartu MIFARE lama · hardware (SPI reader, USB DECARD, NFC, printer Sunmi, QR scanner) · alat bayar (TrendPos/UnikPay/PAX EDC) · format laporan 26 screen + floating money |

⭐ **Tidak ada satu baris kode / resource / binary / library vendor yang dipakai ulang.**

⭐ **Konsekuensi terbesar:** karena **app device juga dibangun sendiri**, **kripto kartu jadi WAJIB**
(bukan opsional) — algoritma MAC/CRC + derivasi `MASTER → WORKING → MAC` + **key ceremony server-side**
harus diimplementasikan.

⭐⭐⭐ **Perubahan scope (Sesi 47, 11 Nov 2026):** Aji mengoreksi — **APK gate & APK loket pun
kita bangun dari nol**, bukan hanya server. Ini menggeser jalur dari **Opsi A → Opsi B**
(pada Design Doc v1.3 §3.7.1).

⭐⭐⭐ **Temuan yang menguntungkan:** triple `MASTER/WORKING/MAC` **bukan konstanta statis di device** —
merupakan buffer berisi respons `/key-ceremony` yang terenkripsi (D21, Sesi 27). Artinya **key
ceremony bisa diimplementasikan penuh oleh kita**, dan sector key kartu = default `FF x6`.
⇒ Yang **wajib kompatibel** hanya: **format value block 16 byte** + **algoritma MAC 3 byte** —
supaya kartu lama yang masih holds saldo pelanggan tetap terbaca.

---

## 2. Tujuan & Indikator Keberhasilan

### 2.1 Tujuan produk

| # | Tujuan | Indikator |
|:--|:--|:--|
| T1 | Klien_operational **berhenti bergantung pada pihak ketiga** | Data & aplikasi di server milik klien; operasional tetap jalan tanpa internet |
| T2 | **Alur kerja kasir/loket/gate tidak berubah** | Petugas tidak perlu belajar ulang; alur identik dengan existing |
| T3 | **Aset fisik lama tetap terpakai** | Kartu MIFARE & device gate existing **tanpa recompile** & tanpa penggantian massal |
| T4 | **Kontrol lisensi** berpindah ke sisi kami | Lisensi durasi bulanan; billing transparan; enforcement 3 lapis |
| T5 | **Data tetap utuh & bisa diselamatkan** | Tidak pernah ada data dihapus/dikunci; export selalu tersedia |

### 2.2 Sasaran non-teknis (dari dokumen diskusi klien)

- ✅ Tim operasional **tidak perlu belajar aplikasi baru**
- 💰 Langganan **bulanan transparan**, tanpa biaya tersembunyi
- ✅ **Export data selalu tersedia** — klien selalu bisa mengambil salinan kapan pun
- ⚠️ Ekspektasi realistis: offline ≠ bisa ditagih; klien pegang root → **kontrak & audit**, bukan DRM mustahil ditembus

---

## 3. Lingkup

### 3.1 IN SCOPE

| Area | Modul |
|:--|:--|
| **Kasir & loket** | Penjualan tiket masuk & tiket wahana · top-up kartu 2 fase · cetak struk · tutup kasir per shift |
| **Kartu** | Aktivasi kartu · isi ID pelanggan · deposit sewa · refund sewa · stok kartu & opname |
| **Wahana** | Master wahana · harga per periode (weekday/weekend/musim ramai/paket) · kuota per sektor |
| **Gate** | Tap kartu → gerbang buka, saldo terpotong otomatis · scan QR tiket (inquiry → redeem → exit) · reset saldo saat keluar area |
| **Laporan** | Penjualan per wahana/loket/hari · saldo mengambang · refund · void · laporan kasir · rekap pendapatan |
| **Akuntansi** | Pisah pendapatan penjualan vs pendapatan sewa kartu · pajak & service charge · void · voucher |
| **Lisensi** | Durasi bulanan · 3 state · panel operasional internal · heartbeat & pengingat tagihan |
| **Aplikasi Android** | ⭐ **APK gate** (Kotlin): tap kartu · scan QR · kontrol gerbang serial 9600 · mode IN/OUT · offline penuh · key ceremony client |
| | ⭐ **APK loket** (Kotlin): top-up 2 fase · aktivasi kartu · redeem · refund · cetak struk · antrean offline · sync |
| **Sistem** | 5 permukaan API · sync master data · antrean offline · RBAC & audit log |

### 3.2 OUT OF SCOPE (disepakati)

| # | Item | Alasan |
|:--|:--|:--|
| 1 | Modul POS non-ticketing (dapur, supplier, meja, ingredient/modifier) | Di luar domain ticketing; tetap pakai POS existing |
| 2 | Integrasi akuntansi pihak ketiga (mis. Accurate) | Perlu konfirmasi klien apakah akses bisa diteruskan |
| 3 | Rebuild UI admin 132 layar dari nol | Bundle Flutter Web existing bisa **di-re-point** → cukup API + panel operasional internal |
| 4 | Integrasi vendor cloud `dctms.decard.com` | Site tanpa internet; device tetap jalan lewat server lokal |
| 5 | Modul membership/loyalty lanjutan | Ada di APK, tapi prioritas rendah (F5+) |

### 3.3 Batasan keras (dari hard rules project)

- **Tidak boleh ada** reuse kode/binary vendor
- **Uang = angka exact** (integer minor unit), tidak boleh float
- **Timezone Asia/Jakarta (WIB)** end-to-end, eksplisit di app layer **dan** DB layer
- **Double-scan / reuse tiket harus GAGAL** — cek **atomic**, bukan read-then-write
- **Tidak ada secret di dalam kode** — kredensial & kunci hanya di file `.env` (mode 600) di luar version control
- **HTTPS only di production** — QR tiket & token melintas jaringan
- **Tidak ada data dummy di data produksi** — test di copy/DB test
- **Backup sebelum deploy** — mysqldump/pg_dump + backup folder, verifikasi file tidak kosong
- **Isolasi tenant** — tidak boleh tercampur dengan project lain

---

## 4. Persona & Peran Pengguna

| Persona | Perangkat | Kebutuhan inti | Pain point saat ini |
|:--|:--|:--|:--|
| **Kasir / Petugas Loket** | APK loket (Android) + printer + reader | Top-up cepat, cetak struk, activate kartu, jalan saat server lokal mati | Antrean offline harus tetap aman |
| **Operator Gate** | Tablet gate (Android) | Tap/scan cepat, buka gerbang, toleransi offline penuh | Server tak pernah sync → saldo float tak terlihat |
| **Supervisor Ops** | Web admin panel | Rekap harian, void/refund, monitoring outlet | Bundle admin harus tetap jalan |
| **Finance / Akuntansi** | Web admin panel | Laporan penjualan, saldo mengambang, rekonsiliasi | 26 screen laporan harus utuh |
| **PIC Teknis Klien** | Web admin panel + server | Konfigurasi master, device, lisensi | Server milik sendiri, akses root |
| **⭐ Operator Kami (License Ops)** | Panel operasional internal | Terbitkan lisensi, pantau heartbeat, tagih | Kontrol lisensi harus tegas & adil |
| **Pelanggan** | Kartu fisik | Top-up & tap cepat | — |

---

## 5. Arsitektur (3 Tier)

```
┌── AREA TAMAN (LAN lokal, tanpa internet) ─────────────────────────────┐
│                                                                       │
│   SERVER LOKAL @ SITE  ← ⭐ INI YANG HILANG & KITA BANGUN            │
│     ├─ 5 permukaan API: Web · Library · Prepaid · Sync · License      │
│     ├─ PostgreSQL (50 tabel) + antrean sinkronisasi                   │
│     ├─ License enforcement (3 lapis)                                  │
│     └─ Gate ⇄ lokal (TIDAK PERNAH sync ke cloud — K10)               │
│                                                                       │
│   ↕ LAN                                                                │
│   PC Kasir · Device Loket (Android) · Gate · Printer · TV/Kiosk        │
└───────────────────────────────────────────────────────────────────────┘
              ↑ keluar ke internet HANYA untuk 2 hal:
                1. Pembayaran (wajib, seperti pembayaran online biasa)
                2. Cek lisensi langganan (otomatis, sekali per jam)
```

**Basis teknologi (terverifikasi di repo — bukan asumsi):**
`PHP 8.5` · `Laravel 13` · `PostgreSQL` · `Vite` + frontend SPA ·
`SESSION_DRIVER=database` · `QUEUE_CONNECTION=database` · `CACHE_STORE=database` ·
**timezone Asia/Jakarta (WIB) end-to-end** (app layer + DB layer).

⭐ **Target deployment (dari design doc §v2.0-B):** fleksibel — **VPS/DS (disarankan)** · shared
hosting modern · Docker. Constraint nyata: butuh `PHP 8.2+` + `ext-pgsql` + `ext-redis`, jadi
shared hosting lama **tidak cocok** → pakai VPS.
⭐ **Q14 masih terbuka:** tier lokal di **VPS per site** atau **PC gate existing** (dijalankan sebagai
service)? → keputusan Aji.

⭐ **Catatan:** admin web existing (Flutter Web + Strapi v4) **tidak** di-rebuild sebagai monolith
Strapi — backend dibangun dari nol di stack di atas, dan **bundle admin existing di-re-point** ke
API baru. Ini keputusan yang sudah diambil, bukan pilihan yang terbuka.

⭐ **Bukti arsitektur:** trace DECARD di tablet (Maret 2023) menunjukkan unduhan public key ke
`dctms.decard.com` **gagal** karena site tidak punya internet — perangkat tetap jalan lewat server lokal.
⭐ Gate **tidak** bicara langsung ke cloud.

### 5.1 Model lisensi

| State | Pemicu | Yang boleh | Yang ditolak |
|:--|:--|:--|:--|
| `TRIAL` | Awal periode | Semua | — |
| `AKTIF` | `now < not_after` | Semua, **tanpa batas transaksi** | — |
| `PERINGATAN` | H-3 hari | Semua + banner pengingat | — |
| `LOCKED` | `now >= not_after` | **Baca, laporan, export, heartbeat, activate** | **Semua operasi tulis** |
| `PERPETUAL` | Lisensi beli putus | Semua | — |

⭐ **Satu aturan:** `now < not_after` → jalan tanpa batas transaksi; `now >= not_after` → LOCKED.
Tidak ada counter kuota, tidak ada endpoint izin-transaksi.

⭐ **Prinsip yang dijaga:** **"Server off" = LOCKED MODE, bukan matikan service.** Data **tidak pernah**
dihapus atau dikunci. Alasannya: klien pegang root → mematikan service = sabotase, bukan enforcement.

⭐ **Tiga lapis kontrol lisensi:** (1) server/host LOCKED, (2) device key (key ceremony expired → tulis
kartu gagal, baca tetap), (3) heartbeat + audit trail.

---

## 6. Permodata Fungsional

> Format: **FR-x.y** · Prioritas: **M** (wajib) / **S** (sekunder) / **L** (lanjutan)

### 6.1 FR-1 Master data & produk

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-1.1 | CRUD produk/wahana: kode, nama, kategori, tipe (tiket masuk / tiket wahana / paket), durasi, deposit sewa, status aktif | M |
| FR-1.2 | Harga **per periode**: weekday / weekend / high season / special, dengan tanggal mulai–selesai | M |
| FR-1.3 | **Kuota per sektor** (sector × kode_gate × quota_number) — mekanisme kapasitas existing | M |
| FR-1.4 | Master outlet/loket, tipe terminal (Gate / POS / EDC / Kiosk / Locker / Dashboard) | M |
| FR-1.5 | Master pelanggan & membership (ID di kartu) | S |
| FR-1.6 | Voucher &benefit membership | L |

### 6.2 FR-2 Kartu & aktivasi

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-2.1 | Aktivasi kartu: kode aktivasi → validasi tipe → cek host → personalisasi → set tipe & masa berlaku → set deposit bila kartu baru → tulis kartu → cetak struk | M |
| FR-2.2 | Format kartu MIFARE Classic 4K — value block 16 byte kustom: `[0..3] saldo int32 LE` · `[4..7] ATC uint32 LE` · `[8] counter (wrap 0..5)` · `[9..11] MAC sebelumnya` · `[12..14] MAC sekarang` · `[15] padding` | M |
| FR-2.3 | Penulisan blok 12 & 13 (redundansi) + blok 14 (audit trail) | M |
| FR-2.4 | Validasi kartu: `isExists`, `isBlock`, `isSuspect`, `depositAmount`, `cardExpirity`, `cardExtendExpirity` | M |
| FR-2.5 | Stok kartu & opname | S |
| FR-2.6 | Master key & working key per kartu, derivasi `MASTER → WORKING → MAC` | M |

### 6.3 FR-3 Prepaid / top-up (2 FASE — jangan disederhanakan)

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-3.1 | **Fase 1 — inquiry:** loket pilih denom (dari `/topup-amount-list`) → tap kartu → baca saldo → `POST /topup-inquiry` → server balas `approvalCode`, `prevBalance`, `deductAmount`, `reffNo` | M |
| FR-3.2 | **Fase 2 — confirm:** setelah pembayaran terverifikasi → `POST /topup-confirm` (bawa `approvalCode`, `samReport`) → server balas saldo final | M |
| FR-3.3 | Top-up **tidak pernah terjadi tanpa confirm server** — `approvalCode` adalah kunci 2-fase | M |
| FR-3.4 | Tulis ke kartu: `topupBalanceCard` (saldo global) + `topupTicket` (slot per `kodeGate`) → **verifikasi baca ulang saldo** → cetak struk | M |
| FR-3.5 | Top-up tiket per wahana (`kodeGate`) + `auto_switch_balance` (otomatis pindah saldo antar slot saat slot tujuan kosong) | M |
| FR-3.6 | Refund: `refundDepositBalanceCard` (sewa/deposit) **terpisah** dari refund ride balance | M |
| FR-3.7 | Redeem di loket (bukan gate): pilih `kodeGate` → server (mode bound) atau tulis kartu (mode offline) | M |
| FR-3.8 | Block list kartu per merchant | S |

### 6.4 FR-4 Gate

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-4.1 | **Alur QR tiket:** scan → `inquiry` → `redeem` → `exit` (tiket sah & belum terpakai) | M |
| FR-4.2 | **Alur kartu:** tap → baca kartu via reader SPI on-board → auth sektor → baca value block 12/13/14 → validasi MAC → potong saldo + naikkan ATC + counter → tulis blok → buka gerbang | M |
| FR-4.3 | Gate memotong **sisa kuota per `kodeGate` yang tersimpan di kartu** (bukan saldo global) | M |
| FR-4.4 | Validasi anti-swap: cek UID terakhir kartu | M |
| FR-4.5 | Gate **100% offline** — tidak ada komunikasi server saat memotong saldo | M |
| FR-4.6 | Gate keluar: reset seluruh slot & saldo → 0 | M |
| FR-4.7 | Kontrol gerbang via **protokol serial 9600 baud**: `*TRIG{channel}#` · `*OUT{channel}ON#` · `*OUT{channel}OFF#` (respons `OUTPUT ON OK`) | M |
| FR-4.8 | Mode gate IN (scan masuk) / OUT (scan keluar) — `MODE_GATE_OUT` | S |

### 6.5 FR-5 Laporan & akuntansi

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-5.1 | **Laporan penjualan** (komersial): per wahana / loket / hari | M |
| FR-5.2 | **Laporan saldo mengambang** (`delta_floating_money`): sudah dibayar tapi belum terpakai | M |
| FR-5.3 | Rekap pendapatan per outlet (`outlet_revenue`), refund, void, laporan kasir | M |
| FR-5.4 | Pisah **pendapatan penjualan** vs **pendapatan sewa kartu** (`rental_deposit`) | M |
| FR-5.5 | Pajak & service charge, voucher, `ticket_sold[]` | M |
| FR-5.6 | 26 screen laporan akuntansi existing — parity bertahap | S |
| FR-5.7 | Export data (CSV/Excel) — **selalu tersedia, termasuk saat LOCKED** | M |

⭐ **Batasan yang harus ditulis terbuka di laporan:** karena gate tak pernah sync, server **tidak pernah**
melihat tap → laporan yang benar adalah **PENJUALAN**, bukan "jumlah orang naik".
⭐ **Prinsip: 5 laporan yang benar > 10 laporan yang menebak.**
⭐ Yang **tidak bisa** dilaporkan: jumlah pengunjung naik/wahana, okupansi real-time, rekap tap per gate.

### 6.6 FR-6 Lisensi & billing

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-6.1 | Terbitkan lisensi durasi bulanan (maks 6 periode → beli putus) | M |
| FR-6.2 | Lisensi state machine `TRIAL → AKTIF → PERINGATAN → LOCKED → PERPETUAL` | M |
| FR-6.3 | Enforcement berlapis: (a) host LOCKED, (b) device key ceremony expired, (c) heartbeat | M |
| FR-6.4 | LOCKED: read + export + laporan + heartbeat + activate tetap jalan; **tolak semua write** | M |
| FR-6.5 | Heartbeat ke license service (sekali per jam) + masa berlaku offline (TTL) | M |
| FR-6.6 | Pengingat otomatis (WhatsApp/email) sebelum periode berakhir | S |
| FR-6.7 | Panel operasional internal: terbit, perpanjang, audit, pantau device | M |

### 6.7 FR-7 Sync, offline & resilience

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-7.1 | **Antrean offline di device loket:** `unsyncedSale`, `unsyncedTopup`, `unsyncedRefund`, `unsyncedCloseCashier` | M |
| FR-7.2 | Endpoint sinkron lokal + endpoint-hearted device | M |
| FR-7.3 | Idempotensi sinkron (tanpa duplikasi transaksi) | M |
| FR-7.4 | Master data sync (5 host runtime: HOST_CORE/HOST_DOLAN/HOST_NTP/HOST_PREPAID/HOST_STRAPI + `base_url.txt`) | M |
| FR-7.5 | Watchdog & auto-restart service lokal | S |

### 6.8 FR-8 Admin panel, RBAC & audit

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-8.1 | Role & permission (baseline 22 slug terverifikasi; target 58 slug dari admin existing — **tidak dikarang**) | M |
| FR-8.2 | Login memakai `username` (bukan email) — kontrak existing | M |
| FR-8.3 | Permission per menu & per aksi; SuperAdmin always-allow | M |
| FR-8.4 | Route → landing page per role (perilaku existing terverifikasi) | M |
| FR-8.5 | Audit log setiap perubahan data sensitif | M |
| FR-8.6 | Re-point bundle admin existing (file `assets/dotenv` → base URL) | M |

### 6.9 FR-9 Aplikasi Android (gate + loket)

| ID | Requirement | Prioritas |
|:--|:--|:--|
| FR-9.1 | **APK gate**: tap kartu via reader SPI on-board · auth sektor · baca value block 12/13/14 · validasi MAC · potong saldo + ATC++ + counter wrap 0..5 · tulis blok 12&13 + blok 14 audit trail | M |
| FR-9.2 | **APK gate**: scan QR tiket → `inquiry` → `redeem` → `exit`; ticket shape persis kontrak | M |
| FR-9.3 | **APK gate**: kontrol gerbang via protokol serial 9600 (`*TRIG{n}#`, `*OUT{n}ON/OFF#`, respons `OUTPUT ON OK`) | M |
| FR-9.4 | **APK gate**: mode `IN` / `OUT` (`MODE_GATE_OUT`) · reset saldo saat keluar area | M |
| FR-9.5 | **APK gate**: **100% offline** — potong saldo tanpa komunikasi server | M |
| FR-9.6 | **APK loket**: top-up 2 fase (inquiry → confirm) · tulis kartu + verifikasi baca ulang · cetak struk | M |
| FR-9.7 | **APK loket**: aktivasi kartu (kode aktivasi → validasi → personalisasi → tulis → struk) | M |
| FR-9.8 | **APK loket**: redeem · refund (sewa & ride balance terpisah) · blokir kartu | M |
| FR-9.9 | **APK loket**: antrean offline `unsyncedSale` / `unsyncedTopup` / `unsyncedRefund` / `unsyncedCloseCashier` | M |
| FR-9.10 | Kedua app: **key ceremony client** — `initDeriveKey` → `/key-ceremony` → simpan triple runtime; `state` invalid/expired → **tulis kartu GAGAL**, read & redeem saldo residual tetap jalan | M |
| FR-9.11 | Kedua app: konfigurasi runtime (`TERMINAL_ID`, `URL_SYNC`, `SPV_PASSWORD`, `GATE_INTERFACE_IN/OUT/PORT`, MIFARE MID/TID) — **tanpa host hardcoded** | M |
| FR-9.12 | Kedua app: heartbeat device + laporan status (SN, brand, tipe, CPU, disk, memori, baterai, versi) | S |

---

## 7. Permukaan API & Kontrak

### 7.1 Lima permukaan

| # | Permukaan | Prefix | Dipanggil oleh |
|:--|:--|:--|:--|
| 1 | **Web** | `/merchant-api/*` | Admin panel (Flutter Web existing) |
| 2 | **Library** | `/library/v1/*` | APK loket |
| 3 | **Prepaid** | `/topup-*`, `/deduct`, `/pos/refund`, `/card-validation`, `/get-block-list`, `/key-ceremony` | APK loket |
| 4 | **Sync** | `/dolan/v1/sync/*` | Device ↔ server lokal |
| 5 | **License** | `/cek`, `/registrasi` (pengganti `192.168.1.15:85`) | Device ↔ kontrol plane |

### 7.2 Kontrak yang WAJIB dipertahankan

**Envelope device (gate & loket):**
```json
{ "data": { }, "details": "",
  "response": { "code": 200, "message": "OK",
                "host_timestamp": "2026-11-11 12:54:06", "ip": "…", "latency": 12 } }
```

⭐ **Aturan wire wajib:**
- Format datetime = **`yyyy-MM-dd HH:mm:ss`** (tanpa suffix timezone) — client parse dengan `SimpleDateFormat`
- **Hasil bisnis wajib HTTP 200** + `response.code` — client hanya parse body bila HTTP 200
- **Path device di ROOT** (tanpa `/api`) — client pakai baseUrl + path relatif
- Auth device = **body `debug_token`** (bukan header Authorization)
- Field kosong harus **string kosong**, bukan null
- Angka pada wire loket diserialisasi sebagai **STRING**
- **Angka uang = integer minor unit**, tidak boleh float

**Kode error device:** `200` OK · `401` unauthorized · `404` not found · `600` error umum ·
`601` expired · `602` already used · `33` kode error domain (`TicketingCode`) untuk loket.

### 7.3 Endpoint Gate (6 — alur aktif, terverifikasi)

| Path | Body | `data` respons |
|:--|:--|:--|
| `POST /dolan/v1/ticket/inquiry` | `{ticket_no, terminal}` | `DolanTicket` |
| `POST /dolan/v1/ticket/redeem` | `{ticket_no, terminal}` | `DolanTicket` |
| `POST /dolan/v1/ticket/exit` | `{ticket_no, terminal}` | `DolanTicket` |
| `POST /dolan/v1/gate/sync` | `{terminal}` | `TerminalData` |
| `POST /dolan/v1/key-ceremony` | `{debug_token, sn, enable_mdd_card}` | `KeyCeremonyData` |
| `POST /gate/transaction` | `CardTransaction` (13 field, `raw_data` = hex blok) | bebas |

⭐ **8 endpoint GBK (`gate/config`, `gate/verify`, `gate/availability`, `gate/activity`, `gate/promo`,
`gate/init-promo`, `gate/user-action`, `gate/transaction`) = KODE LAYAK** — `GBKService` tidak pernah
dipanggil di APK versi `GP18Q_1.56`. Hanya didokumentasikan.

### 7.4 Endpoint Loket (11 milik server ticketing)

`/topup-inquiry` · `/topup-amount-list` · `/topup-confirm` · `/card-validation` · `/key-ceremony` ·
`/deduct` · `/dolan/v1/edc/refund` · `/get-block-list` · `/dolan/v1/edc/card-history` ·
`/dolan/v1/terminal/product-code` · `/dolan/v1/diagnostic`

⭐ Plus **8 endpoint `library/v1/*`** (`card-info`, `topup-balance`, `topup-tickets`, `deduct-balance`,
`void-balance`, `card-refund`, `redeem-ticket`, `post-perso`, `audit-history`) dengan body
`SecureApiRequest { data }` terenkripsi `AES/CBC/PKCS5Padding` — ⚠️ **menuju server kriptografi kartu
terpisah, BUKAN server ticketing.** ⭐ Tidak di-reuse (hard rule no-secrets + isolasi tenant);
**menunggu keputusan Aji** (§16).

### 7.5 Admin Web

132 screen · 134 custom route `/merchant-api/*` · envelope `{status, resume, data, message}` ·
role → landing page · 43 screen permission-gated.

---

## 8. Model Data (ringkas)

**50 tabel PostgreSQL** — 47 tabel dari DDL yang di-ACC + 3 tabel additif baru.

| Modul | Isi |
|:--|:--|
| M1 Tenant & Auth | merchants · outlets · outlet_types · users · roles · permissions · role_permissions · user_outlets · user_sessions · sessions |
| M2 Wahana | products · product_categories · product_prices · product_sectors · gate_sectors |
| M3 Terminal | terminals · terminal_types · terminal_users · device_sync_batches |
| M4 Kartu | cards · card_balances · card_sessions · card_transactions · card_blocks · card_histories |
| M5 Top-up | topup_intents · topup_transactions · topup_amount_items · refund_transactions · void_transactions |
| M6 Akuntansi | sales · sale_items · rental_deposits · rental_deposit_refunds · voucher_usages · cashier_sessions · cash_banks · revenue_shares |
| M7 Lisensi | licenses · license_audit? · settings |
| M8 Audit | audit_logs |
| M9 **Baru (M10)** | **tickets** · **ticket_usages** · **device_credentials** |

⭐ **Temuan arsitektural (penting):** **"sesi wahana" direpresentasikan oleh `product_sectors`
(produk × `kode_gate` × `quota_number`) + `gate_sectors` (terminal ↔ sector + kuota)** — BUKAN tabel
`sessions` (itu session Laravel). ⭐ Kode tipe terminal = **ANGKA** (`2` = Gate), bukan teks.

---

## 9. Kebutuhan Non-Fungsional

| ID | Kategori | Requirement |
|:--|:--|:--|
| NFR-1 | **Ketersediaan** | Server lokal harus hidup saat jam operasional; watchdog + auto-restart |
| NFR-2 | **Performa** | Endpoint gate < 300 ms di LAN; API admin < 1 s untuk daftar |
| NFR-3 | **Offline** | Gate 100% offline; loket boleh offline dengan antrean; laporan tetap bisa dibaca |
| NFR-4 | **Integritas uang** | Semua nilai uang integer minor unit; total rekonsiliasi harus nol |
| NFR-5 | **Idempotensi** | `reff_no` unik → transaksi tidak tercatat ganda saat retry/sync |
| NFR-6 | **Atomicitas** | Redeem tiket & top-up WAJIB atomic (conditional UPDATE), bukan read-then-write |
| NFR-7 | **Timezone** | WIB end-to-end; eksplisit di app layer & DB layer |
| NFR-8 | **Keamanan** | HTTPS only di production; bcrypt/argon untuk password; parameterized query; secret hanya di `.env` mode 600 |
| NFR-9 | **Backup** | Backup harian otomatis + backup sebelum deploy; verifikasi file tidak kosong |
| NFR-10 | **Observabilitas** | Audit log + health endpoint + heartbeat lisensi |
| NFR-11 | **Skala** |Master device existing: 8 gate · 3 gate masuk · 9 loket wahana · 7 loket topup · 8 POS · 3 kiosk · 99 terminal |
| NFR-12 | **Kompatibilitas** | ⚠️ **REVISI Sesi 47:** APK existing **tidak** dipakai lagi → digantikan APK kita. Yang wajib kompatibel: **kartu MIFARE existing** (format value block + MAC) & **hardware** (reader SPI, NFC, printer Sunmi, QR scanner, alat bayar) |
| NFR-13 | **Offline Android** | Gate: 100% offline. Loket: antrean offline dengan sinkron idempoten |
| NFR-14 | **Android build** | Toolchain: JDK 17 (✅ sudah ada di host) + Android SDK + Gradle → wajib dipakai untuk build & rilis APK |
| NFR-15 | **Kesiapan perangkat** | APK harus jalan di perangkat klien yang ada (gate p18q_dual_extend Android 9) — minSdk & storageConstraints ditetapkan dari device nyata |

---

## 10. Keamanan

| Area | Ketentuan |
|:--|:--|
| Autentikasi admin | `username` + password hash (bcrypt/argon) · throttling 5×/menit · pesan error tidak membocorkan keberadaan user |
| Autentikasi device | Token per-terminal (hash), diterima via body `debug_token` atau header `X-Device-Token` |
| Otorisasi | Permission per menu & aksi; SuperAdmin always-allow; endpoint tulis butuh permission |
| Lisensi | Enforcement 3 lapis; LOCKED hanya menolak write |
| Kripto kartu | `DESede/CBC/NoPadding`; kunci tidak pernah di repo; material di file rahasia mode 600 |
| SQL | 100% parameterized; payload QR diperlakukan sebagai input tak dipercaya |
| Jaringan | HTTPS only di production; QR tiket & token session melewati jaringan |
| Audit | Log perubahan data sensitif + login gagal + keputusan lisensi |

---

## 11. Kriteria Penerimaan per Fase

| Fase | Isi | Kriteria terima |
|:--|:--|:--|
| **F0 — Fondasi** | Repo, config, PostgreSQL, 50 tabel, auth, RBAC, lisensi service, admin shell | ✅ 47 tabel ACC terbentuk (106 FK, 0 orphan) · ✅ login `username` + throttling + RBAC · ✅ middleware lisensi (blokir write, read tetap) · ✅ suite test hijau |
| **F1 — API Gate** | 6 endpoint gate + tier lokal + key ceremony | ✅ inquiry/redeem/exit: 200/601/404/602 · ✅ **double-scan ditolak (atomic)** · ✅ `gate/sync` & `key-ceremony` shape persis APK · ✅ key ceremony byte-per-byte = device ⏳ |
| **F2 — Prepaid Loket** | ✅ **SELESAI (Sesi 49)** · 11 endpoint prepaid/loket | ✅ inquiry→approval_code→confirm (2 fase, inquiry tak pernah kredit saldo) · ✅ 33 kode `TicketingCode` + nilai int · ✅ wire `snake_case` (`@SerializedName`) · ✅ idempotensi confirm/deduct/refund · ✅ saldo atomik (`FOR UPDATE`) · ✅ 24 test (184 assertion) + HTTP nyata · ⏳ tulis-baca kartu fisik (butuh perangkat) |
| **F3 — Library + Sync** | ✅ **SELESAI (Sesi 53)** — antrean offline + master data sync | ✅ 3 endpoint (`sync/master`, `sync/batch`, `sync/status`) · ✅ 4 antrean offline (topup/sale/refund/close_cashier) · ✅ idempotensi berlapis (batch_ref + idempotency_key) · ✅ tipe antrean dipetakan ke vocabulary ledger skema ACC (tanpa migrasi) · ✅ 14 test (72 assertion) · ⏳ `library/v1/*` (AES/CBC) masih tertunda — butuh keputusan server kripto · ⭐ **Sesi 58**: kontrak kripto `library/v1/*` **terverifikasi dari DEX** (DK 3 tahap, IV 16 byte NOL, Base64 Android-DEFAULT) + **crypto-service terpisah** (26 test, parity Java≡PHP 4/4, E2E HTTP 12/12) |
| **F4 — Admin Web Parity** | Route `/merchant-api/*` + re-point bundle | 🟡 **F4.1 master produk + import SELESAI** (seeder 6 kategori, importer CSV w/ savepoint per-baris, UI Blade, E2E HTTP 15/15, 197 test) · ⏳ **F4.2–F4.7** (report engine, 26 screen laporan, UI) |
| **F5 — Reporting + Hardening** | Laporan akhir, panel lisensi, hardening | ✅ 5 laporan wajib benar · ✅ export selalu jalan saat LOCKED · ✅ audit & backup terverifikasi |
| **⭐ F6 — Aplikasi Android** | ⭐ **APK gate** (Kotlin) · ⭐ **APK loket** (Kotlin) | ✅ **F6.0** toolchain + scaffold 3 modul · ✅ **F6.1** layer I/O MIFARE (interface `CardReader` + `MifareCardSession`, 14 test tanpa perangkat) · ✅ **F6.2** MAC/CRC terverifikasi vs native · ✅ antrean offline device (Room) + cache master data · ✅ DTO API gate · ✅ **F6.5** key ceremony (**shared key per-device + IV deterministik**, kontrak wire tetap 5 field, E2E server→device terverifikasi) · ✅ **F6.3** alur APK gate (state machine + QR scanner offline + protokol gerbang 9600 baud) · ✅ **F6.4** alur APK loket (state machine top-up 2 fase + potong + refund) · ✅ konfigurasi runtime device (DataStore) + layar provisioning · ⏳ issuance shared key ke device · ⏳ tap kartu di gerbang · ⏳ heartbeat & mode IN/OUT · ⛔ `activateDebug` + integrasi reader NFC butuh file SDK reader · ⬜ APK jalan di perangkat klien |

⭐ **Fakta terverifikasi tambahan (Sesi 59)** — surface `library/v1/*`:
· ⭐⭐⭐ **Wire request = `{"_": "<base64>"}`** — `SecureApiRequest` memakai
  `@SerializedName("_")`, BUKAN `"data"`. (Crypto-service menerima `_` + alias `data`.)
· Response umum = `TicketingResult { code, message, readerCode, ticket }`
· `ticket` = `Ticket` (camelCase, 21 field); `listGate` = `Gate{kodeGate,quantity}`
· `audit-history` = `HistoryCardResponse { data, response }` + `DataCard`
· Payload saldo = `BalanceRequest` (snake_case: card_number, amount, mid, bid, tid,
  reff_no, prev_balance, last_balance, sam_report, request/device_timestamp)
· `redeem-ticket` = `CardRedeemTicketRequest` (campuran: card_uid & auto_switch_balance
  snake, kodeGate & terminal & amount camel)
· ⭐ **29 `TicketingCode`** dari DEX; ⭐ koreksi: `INSUFFICIENT_FUND` **4099**
  (bukan 4106) & `HOST_VALIDATION_FAILED` **1025** (bukan 2049)
· ⭐ Route internal ticketing: `/internal/library/v1/*` (JSON biasa, token internal);
  public `/library/v1/*` (terenkripsi) hanya di crypto-service
· ⭐ `void-balance` = **debit** (membatalkan topup), bukan credit

⭐ **Fakta terverifikasi tambahan (Sesi 58)** — kripto `library/v1/*`:
· `initDeriveKey()` (dari DEX `ApiUtils`): `DK = hex(AES_CBC_PKCS5(hex(AES_CBC_PKCS5(MK,MC)),WK)[0..15])`
· ⭐ **IV = 16 byte NOL** (bukan acak) ⇒ enkripsi deterministik
· Kunci MK/MC/WK = **32 char ASCII hex** (hex dari 16 byte lapisan `mKey`)
· Body request = `{data: Base64(AES(json, DK))}`; respons = **ciphertext Base64 MENTAH**
· APK pakai `Base64.DEFAULT` ⇒ 76 char/baris + newline ⇒ server harus toleran whitespace
· `getMKey()` (48 byte) **dari reader**, bukan server ⇒ kunci harus di-provision
  ke crypto service saat instalasi (tidak boleh hardcoded)

⭐ **Fakta terverifikasi tambahan (Sesi 57)** — alur APK:
· **Dua kosakata kode berbeda**: gate `/dolan/v1/*` sukses = **200**;
  prepaid/loket `/api/v1/*` sukses = **0** (`NO_ERROR`). Envelope mirip,
  kode sukses berbeda — **tidak boleh dicampur**
· **Protokol gerbang hardware** (dari audit device existing): 9600 baud,
  4 channel; buka `*OUT{n}ON#` -> `OUTPUT ON OK`; tutup `*OUT{n}OFF#` ->
  `OUTPUT OFF OK`; trigger `*TRIG{n}#`
· **Top-up dua fase** dijaga di kode (bukan UI saja): `LoketFlow.inquiryCreditsBalance`
  adalah satu sumber kebenaran ⇒ inquiry tidak boleh mengubah saldo
· **QR scan offline**: ML Kit **bundled** (bukan Play Services) ⇒ tetap jalan
  di tablet tanpa internet
· Kontrak **tidak pernah dipecah**: key ceremony tetap 5 field, gate &
  prepaid tetap pakai nama field yang sudah diverifikasi

⭐ **Fakta terverifikasi tambahan (Sesi 56)** — key ceremony:
· `setRandom(seed)` di native **menyimpan 24 byte seed apa adanya** (tanpa PRNG) ⇒
  kunci 3DES device = "random" tersebut
· `getKeyJNI()` mengembalikan 24 byte itu; `getDataJNI()` mengembalikan plaintext
· Kunci card engine server **≠** konstanta hardcoded APK ⇒ ada 2 lapis: factory/
  handshake key vs runtime key ⇒ protokol: shared key per-device → server
  enkripsi runtime key → device dekripsi → `setRandom(runtime key)` → kunci kartu
· **IV acak = handshake mustahil** (device tak bisa dekripsi 64-bit IV) ⇒
  digantikan IV deterministik `SHA-256(sharedKey‖"ticketing-debug-iv-v1")[0..8]`
· `debug_iv` **tidak perlu** dikirim ⇒ kontrak wire tetap **persis 5 field**

⭐ Status nyata (per 11 Nov 2026): **F0 ✅ selesai** (46 check lolos) · **F1 API Gate ✅ terimplementasi
& terverifikasi end-to-end** · **F2 Prepaid ✅ selesai** (11 endpoint, 24 test, HTTP nyata terverifikasi) ·
**MAC/CRC kartu ✅ terverifikasi byte-per-byte vs native** · suite penuh **121 lulus (467 assertion)** ·
key ceremony device ⏳ masih butuh konfirmasi perangkat fisik.

---

## 12. Risiko & Mitigasi

| # | Risiko | Dampak | Mitigasi | Status |
|:--|:--|:--|:--|:--|
| R1 | ⭐ **Algoritma MAC/CRC kartu** | ~~belum diketahui~~ → **✅ TERVERIFIKASI** (Sesi 48): CRC-32 zlib, seed=counter, 4 byte LE di `[12..15]`, 12 byte tercakup — **tanpa kartu uji** (oracle native via emulasi Unicorn) | 🟢 selesai |
| R2 | Admin Web 134 route, hanya ~40 terverifikasi method/body | Parity bertahap | Prioritaskan 26 screen laporan + akuntansi | 🟡 |
| R3 | Gate butuh server lokal aktif | Gate offline total → aman | Deploy tier lokal + watchdog; antrean offline di loket | 🟢 |
| R4 | Master data vendor tak tersedia | Master data kosong | Seed dari admin Web existing (produk, terminal, wahana) | 🟡 |
| R5 | Klien pegang root server | Lisensi bisa dilewati teknis | Kontrak + audit + 3 lapis enforcement; tulis jujur di kontrak | 🟢 |
| R6 | ⭐ **8 endpoint `library/v1/*` ke server kripto terpisah** | Alur personalisasi kartu tertutup | Butuh keputusan Aji: buildservices kripto sendiri / arahkan vendor / defer | 🔴 terbuka |
| R7 | Tablet terputus → oracle tak bisa dijalankan | Konfirmasi key ceremony vs device lama tak bisa | Reconnect tablet + authorize adb — **tidak lagi blocker** (device baru = device kita) | 🟡 turun |
| R8 | ~~`openssl_decrypt` 3DES tidak bisa dipakai di PHP build ini~~ | — | ✅ **SELESAI Sesi 46**: dekripsi no-padding via blok-crafted + OpenSSL, terverifikasi 2 arah (80/80) | ✅ |
| R9 | ⭐ **Toolchain Android belum lengkap** | APK gate & loket tidak bisa dibangun/dirilis | JDK 17 ✅ sudah ada di host → perlu Android SDK + Gradle + uji di tablet | 🔴 terbuka |
| R10 | ⭐ **D15 — izin pustaka kartu pihak ketiga** (`com.medicom...readerLib`, `id.mdd.mifare_mdd_lib`) | Tidak boleh pakai ulang kode vendor → **harus tulis ulang layer I/O MIFARE sendiri** | Tulis implementasi MIFARE sendiri (read/write/authenticate) berbasis spesifikasi NXP; konfirmasi pustaka alternatif yang sah | 🔴 terbuka |

---

## 13. Yang Sudah Terverifikasi vs Belum

### ✅ Terverifikasi (output tool nyata)

- 47 tabel DDL di-ACC & divalidasi (106 FK, 0 orphan) · 50 tabel setelah M10
- 6 endpoint gate + shape request/response + tipe asli + aturan HTTP 200
- 11 endpoint loket + 12 model request (angka = STRING)
- 8 endpoint GBK = **kode legacy**
- Protokol serial gerbang (9600 baud, 4 channel)
- Kode tipe terminal = angka (`2` = Gate)
- Mekanisme kapasitas = `product_sectors` + `gate_sectors`
- Format kartu MIFARE 16 byte value block + MAC 3 byte + counter wrap 0..5
- Top-up 2 fase (`approvalCode`) · 33 kode error domain
- Aturan lisensi durasi bulanan tanpa kuota, 3 state
- Envelope & format datetime dari bytecode APK
- Alamat kunci 3DES di `.so` (24 byte, entropy 4.585) + algoritma `DESede/CBC/NoPadding`
- ⭐ **3DES enkripsi + dekripsi no-padding terverifikasi** vs `openssl enc/-d -nopad` dua arah (80/80 match, commit `4a0b1ed`)

### 🔴 Belum terverifikasi (jangan diasumsikan)

- Payload plaintext `debug_response` (pointer `getDataJNI` belum resolve)
- Konfirmasi byte-per-byte `debug_response` vs device asli (butuh tablet tersambung) — **tidak lagi blocker**: device baru = device kita
- ⭐ ~~Dekripsi 3DES no-padding~~ → **TERVERIFIKASI** (Sesi 46): identik `openssl enc/-d -nopad` dua arah, 80/80, commit `4a0b1ed`
- ⭐ **Algoritma MAC/CRC kartu byte-per-byte** → ✅ **TERVERIFIKASI** (Sesi 48): CRC-32 zlib, seed = counter (`vb[8]`), 4 byte little-endian di `vb[12..15]`, mencakup 12 byte `[0..11]` · test vector native `crc32(0, 0xFF×12) = 0xBB99FF8A`
- `checkHostValidation` lengkap
- Mekanisme float (`delta_floating_money`) — hipotesis: device loket baca kartu saat pelanggan kembali & lapor sisa saldo
- Jumlah permission slug lengkap (baseline 22, target 58 dari admin existing yang mati)
- Topologi server multi-lokasi & jumlah device per lokasi

---

## 14. Kebutuhan dari Klien

| # | Kebutuhan | Untuk apa | Prioritas |
|:--|:--|:--|:--|
| 1 | Contoh kartu & perangkat gate | Kompatibilitas aset lama | Tinggi |
| 2 | Contoh kartu teraktivasi + kode aktivasi | Menutup alur personalisasi end-to-end | Tinggi |
| 3 | Kunci enkripsi kartu (master key) & akses ke penyedia kartu | Tanpa kunci sama, kartu **tidak akan terbaca** di sistem baru | Tinggi |
| 4 | Kepemilikan akun kanal pembayaran (TrendPos / UnikPay / PAX EDC) | Top-up 2 fase butuh konfirmasi "pembayaran berhasil" | Tinggi |
| 5 | Konfirmasi topologi server (tiap lokasi server sendiri?) | Arsitektur & cara penagihan | Tinggi |
| 6 | Izin penggunaan pustaka kartu pihak ketiga | Strategi kartu | Tinggi |
| 7 | Daftar device yang akan dipasang (jumlah & jenis) | Perkapasitasan server | Sedang |
| 8 | Kanal pembayaran ke depan (QRIS/transfer/debit) | Integrasi pembayaran | Sedang |
| 9 | PIC teknis sisi klien | Pendampingan & serah terima | Sedang |

---

## 15. Pertanyaan Terbuka untuk Aji

| # | Pertanyaan | Rekomendasi |
|:--|:--|:--|
| 1 | ✅ **8 endpoint `library/v1/*`** → **DIBANGUN SENDIRI** (keputusan Aji, Sesi 54) | ⭐ Kunci `MK`/`MC`/`WK` dari **reader** (`getMKey()` 48 B), `MC` = MAC cipher, `setRandom` **dipatok** ⇒ payload deterministik & bisa direproduksi. ⭐ **Keputusan Aji: server kripto kita bangun sendiri** — bukan vendor, bukan ditunda |
| 2 | ⭐ **Uang di wire loket = STRING** — pertahankan atau ubah ke number? | **Pertahankan** (kontrak device) |
| 3 | **Server perlu mendekripsi payload dari device?** | Jika tidak → blokir F2 selesai tanpa pure-PHP DES |
| 4 | **Re-point bundle admin** atau bangun UI baru? | Re-point (hemat 132 layar) + bangun panel operasional internal |
| 5 | **Lisensi:bill per lokasi atau global?** | Per lokasi bila multi-lokasi |
| 6 | **"Library"/"Release"/"Rent"** = istilah bisnis apa? | Perlu konfirmasi klien |
| 7 | **Denda pengunjung tidak kembali**: void penuh atau nominal? | Perlu konfirmasi klien |
| 8 | Prioritas modul setelah F2? | Reporting dulu (26 screen) atau multi-outlet/bagi hasil? |
| 9 | ✅ **Kartu existing WAJIB kompatibel** (keputusan Aji, Sesi 47) | **Diputuskan: WAJIB kompatibel.** ⭐ Algoritma MAC/CRC sudah terverifikasi tanpa kartu uji (Sesi 48) → hanya konfirmasi end-to-end di perangkat yang tersisa |
| 11 | ⭐ **F4 — urutan pengerjaan admin**: **26 screen laporan dulu**, atau **multi-outlet/bagi hasil dulu**? | ✅ **KEPUTUSAN AJI (Sesi 54): ikut rekomendasi** → **26 screen laporan & akuntansi DULU** | ⭐ Alasan: (a) angka untuk operasional & pajak itu kebutuhan harian klien; (b) multi-outlet/bagi hasil mengunci keputusan model bisnis (bagi hasil per outlet? per produk? siapa pemilik data?) yang belum ada; (c) laporan dulu **tidak mengunci** keputusan model bisnis |

| 10 | ✅ **D15 — `readerLib` vendor** → **OPSI C (campuran)** (keputusan Aji, Sesi 54) | ⭐ **Aji: untuk hardware yang dipakai TIDAK ADA YANG DIGANTI, hanya software-nya yang dibangun ulang.** ⇒ SDK reader yang kompatibel dengan hardware itu WAJIB ada. Rekomendasi yang disetujui: `readerLib` vendor dipakai **hanya** sebagai adapter I/O MIFARE (dibungkus **interface `CardReader` milik kita**), sedangkan **seluruh logika kartu** — MAC/CRC, value block, key ceremony, state machine, alur gate/loket — **ditulis ulang milik kita**. ✅ Yang sudah bebas vendor: MAC/CRC + 3DES. ⭐ Isolasi: 1 modul adapter saja yang perlu diganti bila lisensi/SDK berubah |
| 10 | ⭐ **Android SDK + Gradle boleh dipasang di host?** | Diperlukan untuk F6 (2 APK). JDK 17 sudah ada |
| 11 | ⭐ **Perangkat uji untuk F6** — tablet gate + tablet loket milik klien | Tanpa ini tidak ada uji end-to-end app |

---

## 16. Lampiran — Peta Dokumen

| Dokumen | Isi |
|:--|:--|
| `Design-Doc-Ticketing-Wahana.md` | Spec teknis: arsitektur, lisensi, model data, kontrak API, roadmap |
| `Rangkuman-Analisis-Existing.md` | Rangkuman audit 3 target + alur utuh + gap |
| `Kontrak-Device.md` | Kontrak wire lengkap (gate + loket + legacy GBK + serial + provisioning) |
| `Skema-Database.md` | DDL 47 tabel + ERD + mapping kontrak existing |
| `Alur-Admin-Panel-Existing.md` | 132 layar per domain · role→landing · 160 endpoint · 10 alur |
| `Evidence-Endpoint-Inventory.md` | Inventaris endpoint + SHA-256 bundle + metodologi probe |
| `Fitur-dan-Alur-Bisnis-Client.md` | Peta fitur & 7 alur bisnis dari APK |
| `Plan-Rebuild-Server-Ticketing-Wahana.md` | Plan implementasi F0–F5 (status per task, DoD, blocker) |
| `Discussion-Log.md` | Catatan 44 sesi (audit, keputusan, bug) |
| `Diskusi-Klien-Ticketing-Wahana.md` | Dokumen untuk klien (sanitized) |

---

*11 Nov 2026 · PRD v0.1 draft · seluruh klaim "terverifikasi" bersumber dari output tool nyata;
yang belum terverifikasi ditandai eksplisit di §13*
