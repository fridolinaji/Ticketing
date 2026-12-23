# Plan Implementasi — Penyederhanaan Setup & Provisioning Gate & Loket

> **Untuk Hermes:** gunakan skill `subagent-driven-development` untuk menjalankan plan ini task-per-task dengan review 2 tahap (compliance spec → kualitas kode).

**Goal:** Hilangkan ketergantungan pada script luar untuk provisioning device, dan sederhanakan setup terminal/wahana/gate supaya operator cukup mengisi 2 field di tablet dan 1 wizard di browser.

**Arsitektur:** Satu endpoint baru `POST /dolan/v1/device/claim` (P-A) yang menukar `Kode Terminal` + `Kode Pairing 8 char` → `device_token` + `shared_key_hex`, mirip `POST /dolan/v1/device/pairing` yang sudah ada tapi route & kode terpisah. Sisi admin: wizard 4 langkah yang meng-*auto-number* `kode_gate` & `terminal_code`, plus pairing code 8 karakter berumur 24 jam. Lapisan auth runtime (`device.auth`, `vendor.device`, `device_token`) **tidak diubah**.

**Tech Stack:** Laravel 13 + PostgreSQL 15 (backend), Kotlin + Jetpack Compose + Retrofit (device-apps), Tailwind (admin view).

**Design doc:** `docs/superpowers/specs/2026-12-22-sederhanakan-setup-provisioning-gate-loket-design.md` (disetujui Aji 22 Des 2026)

---

## 📌 KEPUTUSAN YANG SUDAH DITETAPKAN (bukan pertanyaan terbuka)

| # | Keputusan | Jawaban | Fakta yang menutupnya |
|:--|:--|:--|:--|
| **D1** | Sub-opsi provisioning Gate | **P-A** (Base URL + Kode Terminal) **+ Kode Pairing 8 char/24 jam** | Aji: "untuk gate aku putuskan ikut rekomendasimu saja yaitu P-A". Ditambah Kode Pairing karena pola `GTE-01` terlalu diprediksi (lihat Risiko R1) |
| **D2** | Bentuk penyederhanaan admin | **Wizard 4 langkah** | Keluhan Aji: "aku sendiri pun bingung" — akar masalahnya lompat antar halaman + nomor manual (P1/P2/P3) |
| **D3** | Urutan pengerjaan | **S1 dulu** (wizard + Loket modern + pairing 8 char), **S2 menyusul** (login user + plot user→terminal) | S1 menghapus script luar **tanpa menyentuh auth** — risiko rendah, dampak langsung |
| **D4** | Nasib `provision-device.php` | Tetap sebagai **alat pemulihan**, bukan jalur setup utama | Aji: "menggantikan script luar" — tetap berguna saat device hilang |
| **D5** | `username` di Loket | S1: diisi operator & **divalidasi ke tabel `users`** (bukan hardcode) · S2: identitas asli | `LoketViewModel.kt:40` hardcode `"cashier"`; `AuthenticateVendorDevice.php:88-91` hanya cek non-kosong |

**D3 = S2 ditunda.** Aturan ini: jangan buildsistem auth baru sebelum alur S1 terbukti bekerja di lapangan (tablet). S2 punya surface keamanan lebih besar dan butuh UI admin baru.

---

## 💡 Konsep

**Sebelum:** setup butuh 4 langkah admin di 2 halaman + 1 script di server, lalu operator ketik 3 field (Gate) atau **7 field** (Loket) di tablet — token & shared key dicetak di console server lalu disalin manual.

**Sesudah:** admin sekali jalan di **1 wizard** (nomor dibuat server, tak perlu hafal), lalu terbitkan **QR / kode 8 karakter** yang berlaku 24 jam. Operator di tablet cukup **Base URL + Kode Terminal + Kode Pairing** — token & shared key masuk otomatis. `provision-device.php` tidak dipakai lagi untuk jalur setup normal.

---

## 🎯 Sebelum vs Sesudah

| Fitur | Sebelum ❌ | Sesudah ✅ |
|:------|:-----------|:-----------|
| Setup admin | 4 langkah, 2 halaman (`/admin/wahana` → `/admin/terminal` → mapping → pairing) | 1 wizard 4 langkah dalam 1 halaman |
| `kode_gate` | **diketik manual** di form wahana (default 1) | Dibuat **otomatis** server (1 wahana = 1 kode gate, tanpa bentrok) |
| `terminal_code` | **diketik manual** (`01`, `LOKET1`) | Dibuat **otomatis** (`GTE-01`, `LKT-01`, `KSR-01`) |
| Mapping gerbang | Pilih **angka** `kode_gate` di dropdown | Pilih **nama wahana** di dropdown |
| Kode pairing | 6 digit, **berlaku 15 menit**, sekali pakai | **8 karakter alfanumerik, berlaku 24 jam**, sekali pakai |
| Setup Gate di tablet | Base URL + pilih Kode Gate + kode 6 digit | **Base URL + Kode Terminal + Kode Pairing** (kode gate & token otomatis) |
| Setup Loket di tablet | **7 field** manual (Base URL, Merchant ID, Kode Terminal, Device Token, SN, Shared Key, Device ID) | **Base URL + Kode Terminal + Kode Pairing** (sama seperti Gate) |
| Token & shared key | Dicetak di **console server**, dicopy manual | Dikirim **otomatis** ke APK |
| Script luar | `provision-device.php` = jalur setup utama | Hanya **alat pemulihan** (device hilang) |
| `username` top-up/deduct | Hardcode `"cashier"` — jejak audit tak menunjuk orang | **Divalidasi ke tabel `users`** (S1) → S2: identitas asli per orang |
| Lapisan auth runtime | `device.auth` + `vendor.device` + `device_token` | **TIDAK BERUBAH** — nol downgrade |

---

## 🗃️ Database

**Tidak ada migrasi baru untuk S1.** Semua kolom yang dibutuhkan sudah ada:

| Tabel | Kolom yang dipakai | Status |
|:--|:--|:--|
| `device_pairing_codes` | `code_hash` (bcrypt), `expires_at`, `consumed_at`, `consumed_by_sn`, `terminal_id`, `kode_gate` | ✅ sudah ada (migration `2026_12_17_000003`) — **cukup untuk kode 8 char/24 jam** |
| `device_credentials` | `token_hash`, `debug_token_hash`, `debug_token`, `sn`, `imei`, `device_key_ciphertext`, `device_key_version` | ✅ sudah ada — pairing sudah meng-hash token|
| `terminals` | `terminal_code`, `terminal_type_id`, `merchant_id`, `active` | ✅ sudah ada |
| `product_sectors` | `kode_gate` (UNIQUE per merchant), `product_id`, `quota_number` | ✅ sudah ada — auto-number tinggal cari nomor free |
| `gate_sectors` | `terminal_id`, `product_sector_id`, `quota_number` | ✅ sudah ada |
| `users` | `username`, `password_hash`, `is_active`, `merchant_id` | ✅ sudah ada — untuk validasi `username` (D5/S1) |

**Contoh data setelah wizard dipakai** (merchant 1, ilustratif):
```
products        : (id=7, code='WHA-003', name='Kombo Ranger')
product_sectors : (id=7, product_id=7, kode_gate=3, quota_number=100, sector_name='Kombo Ranger')
terminals       : (id=12, terminal_code='GTE-01', name='Gerbang Utama', terminal_type_id=2)
gate_sectors    : (terminal_id=12, product_sector_id=7, quota_number=100)
device_pairing_codes: (terminal_id=12, kode_gate=3, code_hash=<bcrypt 8 char>, expires_at=+24h)
```

**Perubahan kode (bukan skema):**
- `DevicePairingService::TTL_MINUTES` 15 → **1440** (24 jam)
- Format kode pairing: 6 digit → **8 karakter alfanumerik** (`Str::password(8, true, true, false, false)`)
- `redeem()` menerima **dua format**: 6 digit (lama) **dan** 8 karakter (baru) ⇒ device lama di lapangan tidak mati

---

## 🖥️ Tampilan

### 1. Wizard admin — `/admin/setup` (BARU)

```
┌────────────────────────────────────────────────────────────────────────┐
│  Setup Gerbang & Wahana                          [Admin ▾]           │
├────────────────────────────────────────────────────────────────────────┤
│                                                                        │
│  ●━━ 1 Wahana  ──  2 Terminal  ──  3 Hubungkan  ──  4 Device          │
│  │                                                                        │
│  │  LANGKAH 1 — Tambah Wahana                                         │
│  │  ┌──────────────────────────────────────────────────────────────┐  │
│  │  │ Nama wahana    [ Kombo Ranger                    ]          │  │
│  │  │ Tipe           [ Wahana Families  ▾ ]                       │  │
│  │  │ Harga          [ 25000 ]   Durasi [ 10 ] menit             │  │
│  │  │ Kuota          [ 100 ]     [x] Aktif                       │  │
│  │  │                                                              │  │
│  │  │ Kode gate  : 3  (dibuat otomatis)                           │  │
│  │  │            │  ← tampil sebagai info, TIDAK bisa diedit      │  │
│  │  │                                        [ Simpan & Lanjut ]  │  │
│  │  └──────────────────────────────────────────────────────────────┘  │
│                                                                        │
└────────────────────────────────────────────────────────────────────────┘
```

### 2. Wizard langkah 2 — Tambah Terminal

```
│  LANGKAH 2 — Tambah Terminal                                          │
│  ┌──────────────────────────────────────────────────────────────┐    │
│  │ Nama terminal   [ Gerbang Utama              ]              │    │
│  │ Tipe            [ Gate ▾ ]                                   │    │
│  │ [x] Aktif   [x] Online                                        │    │
│  │ ▸ Detail lanjutan (opsional)  → bank_mid, bank_tid           │    │
│  │                                                              │    │
│  │ Kode terminal : GTE-01   (dibuat otomatis)                   │    │
│  │                                    [ Simpan & Lanjut ]       │    │
│  └──────────────────────────────────────────────────────────────┘    │
```

### 3. Wizard langkah 3 — Hubungkan

```
│  LANGKAH 3 — Hubungkan Gerbang ke Wahana                             │
│  ┌──────────────────────────────────────────────────────────────┐    │
│  │ Terminal  [ GTE-01 · Gerbang Utama        ▾ ]                │    │
│  │ Wahana    [ Kombo Ranger (kode gate 3)    ▾ ]                │    │
│  │ Kuota    [ 100 ]                                            │    │
│  │                                    [ Simpan & Lanjut ]       │    │
│  └──────────────────────────────────────────────────────────────┘    │
```

### 4. Wizard langkah 4 — Siapkan Device (kode pairing 8 char)

```
│  LANGKAH 4 — Siapkan Device                                          │
│  ┌──────────────────────────────────────────────────────────────┐    │
│  │ Terminal : GTE-01 · Gerbang Utama                             │    │
│  │                                                              │    │
│  │                                                              │    │
│  │  Kode pairing (8 karakter):  7 K 2 M 9 X Q P                 │    │
│  │  Berlaku sampai : 23 Des 2026 14:30 WIB  (24 jam)            │    │
│  │  [x] Sekali pakai                                             │    │
│  │                                                              │    │
│  │  Cara pakai di tablet:                                        │    │
│  │    1. Base URL     → https://192.168.2.8/                    │    │
│  │    2. Kode Terminal→ GTE-01                                  │    │
│  │    3. Kode Pairing→ 7K2M9XQP                                │    │
│  │                                                              │    │
│  │  ℹ️ Kode pairing terbit di halaman "Terminal & Gate"          │    │
│  │     (tombol "Kode pairing device").                           │    │
│  └──────────────────────────────────────────────────────────────┘    │
```

> ℹ️ **QR belum termasuk scope S1** — butuh library QR + font + test.
> S1 memakai **kode 8 karakter yang diketik**. QR = task terpisah bila Aji minta.

### 5. Tablet — Setup Gate (BARU, replaces `DeviceSetupScreen`)

```
┌──────────────────────────────────────┐
│  Setup Gerbang                       │
│                                      │
│  Base URL server *                   │
│  ┌──────────────────────────────────┐│
│  │ https://192.168.2.8/             ││
│  └──────────────────────────────────┘│
│                                      │
│  Kode Terminal *                     │
│  ┌──────────────────────────────────┐│
│  │ GTE-01                           ││
│  └──────────────────────────────────┘│
│                                      │
│  Kode Pairing *                      │
│  ┌──────────────────────────────────┐│
│  │ 7K2M9XQP                         ││
│  └──────────────────────────────────┘│
│                                      │
│  ─────────────────────────────────  │
│  Kode gate & token diisi otomatis    │
│  oleh server.                        │
│                                      │
│  [      Pairing & Mulai            ] │
└──────────────────────────────────────┘
```

### 6. Tablet — Setup Loket (BARU, replaces `LegacyDeviceSetupScreen`)

```
┌──────────────────────────────────────┐
│  Setup Loket                         │
│                                      │
│  Base URL server *                   │
│  ┌──────────────────────────────────┐│
│  │ https://192.168.2.8/             ││
│  └──────────────────────────────────┘│
│                                      │
│  Kode Terminal *                     │
│  ┌──────────────────────────────────┐│
│  │ LKT-01                           ││
│  └──────────────────────────────────┘│
│                                      │
│  Kode Pairing *                      │
│  ┌──────────────────────────────────┐│
│  │ 7K2M9XQP                         ││
│  └──────────────────────────────────┘│
│                                      │
│  ─────────────────────────────────  │
│  Token, shared key, dan identitas    │
│  diisi otomatis oleh server.         │
│                                      │
│  [      Pairing & Mulai            ] │
└──────────────────────────────────────┘
```

> ℹ️ **Identitas operator (D5/S1):** field `username` masuk di layar **Operasional Loket**
> (bukan layar setup) — diisi setiap kali kasir mulai shift. Server memvalidasi ke tabel `users`.
> Ini menggantikan hardcode `"cashier"`. Detail S2 (login + password) menyusul.

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | 🗃️ `backend/app/Services/Device/DevicePairingService.php` | Tambah `TTL_MINUTES` 24 jam · format kode 8 char alfanumerik · `redeem()` terima 6 digit **dan** 8 char · **tambah method `claim()`** (P-A) |
| 2 | 🔧 `backend/app/Http/Controllers/Api/Device/DeviceClaimController.php` | **BARU** — endpoint `POST /dolan/v1/device/claim`, 422 JSON, audit `device.pairing.consumed` |
| 3 | 🔧 `backend/routes/gate.php` | Tambah route `device/claim` (public + `throttle:claim`) · route `device/pairing` **tetap** |
| 4 | 🔧 `backend/app/Providers/AppServiceProvider.php` | Tambah `RateLimiter::for('claim')` — 5/mnt per (IP + terminal_code) |
| 5 | 🔧 `backend/app/Services/Master/AutoNumberService.php` | **BARU** — `nextKodeGate(merchantId)` + `nextTerminalCode(merchantId, typeCode)` (transaction-safe, retry, unique-check) |
| 6 | 🔧 `backend/app/Http/Controllers/Admin/AdminSetupWizardController.php` | **BARU** — 4 aksi wizard: wahana, terminal, hubungkan, terbitkan-kode |
| 7 | 🔧 `backend/app/Http/Controllers/Admin/AdminTerminalController.php` | `store()` — `terminal_code` jadi opsional (auto) · `pairingCode()` — 8 char + 24 jam |
| 8 | 🔧 `backend/app/Http/Controllers/Admin/AdminWahanaController.php` | `store()` — `kode_gate` jadi opsional (auto) |
| 9 | 🎨 `backend/resources/views/admin/setup-wizard.blade.php` | **BARU** — wizard 4 langkah + QR |
| 10 | 🎨 `backend/resources/views/admin/terminal.blade.php` | Tambah link "Setup wizard" · pairing code display 8 char |
| 11 | 🎨 `backend/resources/views/admin/wahana.blade.php` | Tambah link "Setup wizard" · `kode_gate` jadi read-only + info auto |
| 12 | 🔧 `backend/routes/web.php` | Tambah route `admin/setup` (GET + 4 POST) |
| 13 | 🧪 `backend/tests/Feature/Device/DeviceClaimTest.php` | **BARU** — 9 skenario claim |
| 14 | 🧪 `backend/tests/Feature/Device/DevicePairingContractTest.php` | Tambah: kode 8 char, TTL 24 jam, redeem 6 digit lama tetap jalan |
| 15 | 🧪 `backend/tests/Feature/Admin/SetupWizardTest.php` | **BARU** — 7 skenario wizard + auto-number |
| 16 | 🔧 `device-apps/shared/.../device/DeviceClaimApi.kt` | **BARU** — Retrofit `POST dolan/v1/device/claim` + DTO |
| 17 | 🔧 `device-apps/shared/.../device/DevicePairingSetupScreen.kt` | Ubah form: Kode Gate → Kode Terminal + pairing code 8 char |
| 18 | 🔧 `device-apps/shared/.../device/DeviceSetupScreen.kt` | `LegacyDeviceSetupScreen` → **hapus usages**, arahkan ke layar modern |
| 19 | 🔧 `device-apps/loket/.../MainActivity.kt` | Ganti `LegacyDeviceSetupScreen` → `DeviceSetupScreen` |
| 20 | 🔧 `device-apps/loket/.../ui/LoketViewModel.kt` | `username` hardcode `"cashier"` → state dari input operator, divalidasi server |
| 21 | 🧪 `device-apps/shared/src/test/.../DeviceClaimTest.kt` | **BARU** — payload & simpan kredensial |
| 22 | 🧪 `device-apps/loket/src/test/.../LoketUsernameTest.kt` | **BARU** — username bukan hardcode lagi |
| 23 | 📄 `deploy/docs/Panduan-Setup-Device-Loket-Gate.md` | Update: 2 field + kode pairing 8 char + alur wizard |
| 24 | 📄 `deploy/docs/verify-apk-connectivity.sh` | Tambah cek endpoint `device/claim` |

---

## 📋 Urutan Eksekusi

### FASE 0 — Baseline terukur (SELESAI — 22 Des 2026)

**Unit penghitung:** test methods (bukan assertion). Device-apps punya **2 variant** (debug + release) ⇒ total XML = 2× jumlah methods per variant.

| Suite | Perintah | Hasil |
|:--|:--|:--|
| Backend Feature | `cd backend && DB_DATABASE=ticketing_test php artisan test --testsuite=Feature` | **811 passed (3073 assertions)** |
| Backend Device (sub-suite) | `cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Device` | ikut terhitung di 811 |
| device-apps | `cd device-apps && JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk /home/hype_amd/gradle-8.13/bin/gradle test` | **1196 methods total** (598/variant × 2) · **1 gagal (flaky)** |

⚠️ **Perintah device-apps yang benar** (gradle wrapper TIDAK ada di `device-apps/`):
```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11
export ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle test
```

⚠️ **Baseline device-apps punya 1 test FLAKY (pre-existing, bukan dari plan ini):**
`shared` / `CardReaderPollerTest.kartu dicabut lalu ditarik lagi menghasilkan callback baru`
— `expected:<2> but was:<1>`.

**PROVEN flaky (2 bukti independen, 22 Des 2026):**
1. Lulus saat dijalankan sendiri:
   `gradle :shared:testDebugUnitTest --tests "*CardReaderPollerTest*"` → **BUILD SUCCESSFUL**
2. Lulus saat **seluruh modul `shared`** dijalankan ulang:
   `gradle :shared:testDebugUnitTest` → **BUILD SUCCESSFUL**, XML `shared/testDebugUnitTest`
   = **201 tests, 0 failures** — termasuk `kartu dicabut lalu ditarik lagi menghasilkan
   callback baru` (PASS, 0.454s).

Tidak terkait plan ini (tidak menyentuh card reader). **Aturan:** kalau test ini gagal,
**ulang 1×** sebelum dianggap regresi.

⚠️ **Backend: satu suite per sekali.** 2 run paralel di DB `ticketing_test` yang sama
⇒ 11 gagal palsu (terbukti 22 Des 2026).

**Stop condition Fase 0:** ✅ baseline tercatat di atas. Lanjut ke Fase 1.

---

### FASE 1 — Inti: pairing code 8 char + endpoint claim (repo-provable)

> Tidak menyentuh auth runtime. Ini fondasi untuk wizard (Fase 2) dan APK (Fase 3).

#### Task 1.1 — Ubah `DevicePairingService`: TTL 24 jam + format 8 karakter

**Files:**
- Modify: `backend/app/Services/Device/DevicePairingService.php:54` (`TTL_MINUTES`), `:115` (generasi kode), `:146-160` (validasi redeem)

**Step 1: tulis test gagal** — `backend/tests/Feature/Device/DevicePairingContractTest.php`, tambahkan:

```php
public function test_pairing_code_delapan_karakter_berlaku_24_jam(): void
{
    $terminal = $this->gateTerminal('gate-ctr-ttl-1');
    $this->mapToGate($terminal, 401);

    $issued = $this->pairing->issue(
        (int) $terminal->id,
        (int) $this->merchant->id,
        401,
        null,
    );

    // 8 karakter ALFANUMERIK (tanpa simbol/spasi) — aman diketik & di QR
    $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{8}$/', $issued['code']);

    // berlaku 24 jam, bukan 15 menit
    $hours = $issued['expires_at']->diffInMinutes(now()) / 60;
    $this->assertGreaterThan(
        23.5,
        $hours,
        'pairing code harus berlaku ~24 jam (bukan 15 menit)',
    );
}

public function test_kode_pairing_lama_enam_digit_masih_bisa_diredeem(): void
{
    // BACKWARD COMPAT: device lama di lapangan pakai kode 6 digit
    $terminal = $this->gateTerminal('gate-ctr-legacy-1');
    $this->mapToGate($terminal, 402);

    $plain = '123456';
    DevicePairingCode::create([
        'merchant_id' => $this->merchant->id,
        'terminal_id' => $terminal->id,
        'kode_gate'   => 402,
        'code_hash'   => Hash::make($plain),
        'expires_at'  => now()->addMinutes(15),
    ]);

    $result = $this->pairing->redeem(402, $plain, 'ANDROID-legacy');

    $this->assertSame('ANDROID-legacy', $result['sn']);
    $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{40}$/', $result['device_token']);
}
```

> ✅ **VERIFIKASI (22 Des 2026):** pakai helper yang **sudah ada** di
> `DevicePairingContractTest`: `gateTerminal(string $code): Terminal` (baris 275) &
> `mapToGate(Terminal $terminal, int $kodeGate): void` (baris 288). Properti yang tersedia:
> `$this->merchant` (baris 44), `$this->pairing` (baris 45). **TIDAK ADA** properti
> `$this->terminal` / `$this->sector` / `$this->user` ⇒ jangan pakai.
> `DevicePairingCode::create([...])` dipakai tanpa `created_by` (boleh null).

**Step 2: jalankan test, harus gagal**
```bash
cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Device/DevicePairingContractTest.php
```
Expected: FAIL — `test_pairing_code_delapan_karakter_berlaku_24_jam` (kode masih 6 digit)

**Step 3: implementasi minimal** — di `DevicePairingService.php`:

```php
// ⭐ 22 Des 2026 — pairing code 8 karakter, berlaku 24 JAM (bukan 15 menit).
// Alasan: operator tidak harus menunggu admin (penyebab utama "makan waktu"),
// tapi device palsu tetap tidak bisa menebak (8 char alfanumerik vs 6 digit).
public const TTL_MINUTES = 1440;   // 24 jam

public const CODE_LENGTH = 8;
```

Di `issue()`, ganti:
```php
// ❌ LAMA: $code = (string) random_int(100000, 999999);
// ✅ BARU: 8 karakter alfanumerik — tanpa simbol/spasi (aman diketik operator
//         & aman di QR). Pelajaran dari token device: `Str::password` default
//         bisa menghasilkan `; - * / ,` + SPASI ⇒ rusak saat disalin.
$code = Str::password(self::CODE_LENGTH, true, true, false, false);
```

Di `redeem()`, ganti validasi:
```php
// ⭐ Backward-compatible: 6 digit (lama) ATAU 8 karakter (baru).
if (! preg_match('/^(\d{6}|[A-Za-z0-9]{8})$/', $code)) {
    throw DevicePairingException::invalidCode(
        'Kode pairing harus 6 digit atau 8 karakter.'
    );
}
```

**Step 4: jalankan test, harus lulus**
```bash
cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Device/DevicePairingContractTest.php
```
Expected: PASS (semua test di file, termasuk 2 yang baru)

**Step 5: commit**
```bash
git add backend/app/Services/Device/DevicePairingService.php backend/tests/Feature/Device/DevicePairingContractTest.php
git commit -m "feat(device): pairing code 8 karakter alfanumerik, berlaku 24 jam

Kode lama 6 digit tetap bisa diredeem (backward compatibility device lapangan).
Disetujui di design doc 22 Des 2026 (D1)."
```

#### Task 1.2 — `AutoNumberService`: auto-number `kode_gate` & `terminal_code`

**Files:**
- Create: `backend/app/Services/Master/AutoNumberService.php`
- Test: `backend/tests/Feature/Admin/SetupWizardTest.php`

**Step 1: tulis test gagal** — file baru `backend/tests/Feature/Admin/SetupWizardTest.php`:

```php
<?php

namespace Tests\Feature\Admin;

use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Master\AutoNumberService;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Tests\TestCase;

/**
 * ⭐ Auto-number untuk wizard setup (design doc 22 Des 2026, D2).
 *
 * Tujuan: manusia TIDAK lagi memilih nomor (kode_gate, terminal_code).
 */
class SetupWizardTest extends TestCase
{
    use RefreshDatabase;

    private AutoNumberService $auto;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);
        $this->auto = app(AutoNumberService::class);
    }

    public function test_kode_gate_otomatis_naik_dan_tidak_bentrok(): void
    {
        $merchantId = (int) Merchant::query()->value('id');

        $first = $this->auto->nextKodeGate($merchantId);
        $second = $this->auto->nextKodeGate($merchantId);

        $this->assertSame($first + 1, $second);
        // tidak bentrok dengan kode gate yang sudah dipakai
        $this->assertNotContains($first, ProductSector::query()
            ->where('merchant_id', $merchantId)->pluck('kode_gate')->all());
    }

    public function test_kode_gate_otomatis_melewati_kode_yang_sudah_terpakai(): void
    {
        $merchantId = (int) Merchant::query()->value('id');
        $used = ProductSector::query()->where('merchant_id', $merchantId)
            ->pluck('kode_gate')->all();
        $this->assertNotEmpty($used);

        $next = $this->auto->nextKodeGate($merchantId);

        $this->assertGreaterThan(max($used), $next);
    }

    public function test_kode_terminal_otomatis_pakai_prefix_tipe(): void
    {
        $merchantId = (int) Merchant::query()->value('id');
        $gateType = TerminalType::query()->where('code', '2')->firstOrFail();

        $code = $this->auto->nextTerminalCode($merchantId, (string) $gateType->code);

        $this->assertMatchesRegularExpression('/^GTE-\d{2,}$/', $code);
        $this->assertFalse(Terminal::query()->where('terminal_code', $code)->exists());
    }

    public function test_kode_terminal_otomatis_tidak_bentrok(): void
    {
        $merchantId = (int) Merchant::query()->value('id');
        $gateType = TerminalType::query()->where('code', '2')->firstOrFail();

        $a = $this->auto->nextTerminalCode($merchantId, (string) $gateType->code);
        $b = $this->auto->nextTerminalCode($merchantId, (string) $gateType->code);

        $this->assertNotSame($a, $b);
    }
}
```

**Step 2: jalankan, harus gagal**
```bash
cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Admin/SetupWizardTest.php
```
Expected: FAIL — class `App\Services\Master\AutoNumberService` not found

**Step 3: implementasi** — `backend/app/Services/Master/AutoNumberService.php`:

```php
<?php

namespace App\Services\Master;

use App\Models\ProductSector;
use App\Models\Terminal;
use Illuminate\Support\Facades\DB;

/**
 * ⭐ Auto-number untuk wizard setup (design doc 22 Des 2026, D2).
 *
 *.prurpose: manusia tidak lagi memilih nomor — `kode_gate` & `terminal_code`
 * dibuat server. Menghilangkan sumber kebingungan utama di setup admin.
 *
 * ⭐ Anti-bentrok: nomor dihitung dari data yang SUDAH ADA (max+1) DAN
 *   diverifikasi ulang dengan query existence sebelum dikembalikan.
 *   `product_sectors.kode_gate` UNIQUE per merchant ⇒ DB juga menolak duplikat.
 */
class AutoNumberService
{
    /** Prefix per `terminal_types.code`. */
    private const TERMINAL_PREFIX = [
        '1' => 'EDC',   // EDC
        '2' => 'GTE',   // Gate
        '4' => 'LKT',   // POS
        '5' => 'KSR',   // Kiosk
        '6' => 'LCK',   // Locker
        '7' => 'DSH',   // Dashboard
    ];

    /**
     * Kode gate berikutnya untuk 1 merchant (1-based, skip yang terpakai).
     */
    public function nextKodeGate(int $merchantId): int
    {
        $used = ProductSector::query()
            ->where('merchant_id', $merchantId)
            ->max('kode_gate');

        $candidate = ((int) $used) + 1;

        // skip kalau ada yang bentrok (mis. gap lama)
        while (ProductSector::query()
            ->where('merchant_id', $merchantId)
            ->where('kode_gate', $candidate)
            ->exists()) {
            $candidate++;
        }

        return $candidate;
    }

    /**
     * Kode terminal berikutnya untuk 1 merchant + 1 tipe terminal.
     * Contoh: `GTE-01`, `GTE-02`, `LKT-01`.
     */
    public function nextTerminalCode(int $merchantId, string $typeCode): string
    {
        $prefix = self::TERMINAL_PREFIX[$typeCode] ?? 'TRM';

        $existing = Terminal::query()
            ->where('merchant_id', $merchantId)
            ->where('terminal_code', 'like', $prefix.'-%')
            ->pluck('terminal_code')
            ->all();

        $max = 0;
        foreach ($existing as $code) {
            $suffix = (int) substr((string) $code, strlen($prefix) + 1);
            if ($suffix > $max) {
                $max = $suffix;
            }
        }

        $candidate = $prefix.'-'.str_pad((string) ($max + 1), 2, '0', STR_PAD_LEFT);

        // anti-bentrok (kalau ada kode non-standar di DB)
        while (Terminal::query()->where('terminal_code', $candidate)->exists()) {
            $candidate = $prefix.'-'.str_pad((string) (++$max + 1), 2, '0', STR_PAD_LEFT);
        }

        return $candidate;
    }
}
```

**Step 4: jalankan, harus lulus**
```bash
cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Admin/SetupWizardTest.php
```
Expected: PASS — 4 passed

**Step 5: commit**
```bash
git add backend/app/Services/Master/AutoNumberService.php backend/tests/Feature/Admin/SetupWizardTest.php
git commit -m "feat(master): auto-number kode_gate & terminal_code untuk wizard setup"
```

#### Task 1.3 — Endpoint `POST /dolan/v1/device/claim` (P-A)

**Files:**
- Create: `backend/app/Http/Controllers/Api/Device/DeviceClaimController.php`
- Create: `backend/tests/Feature/Device/DeviceClaimTest.php`
- Modify: `backend/routes/gate.php:31-32` (tambah route)
- Modify: `backend/app/Providers/AppServiceProvider.php:41-43` (tambah rate limiter)

**Step 1: tulis test gagal** — `backend/tests/Feature/Device/DeviceClaimTest.php`:

```php
<?php

namespace Tests\Feature\Device;

use App\Models\DeviceCredential;
use App\Models\DevicePairingCode;
use App\Models\GateSector;
use App\Models\Merchant;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Device\DevicePairingService;
use Database\Seeders\ReferenceDataSeeder;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Hash;
use Tests\TestCase;

/**
 * ⭐ Endpoint claim (P-A) — design doc 22 Des 2026.
 *
 * POST /dolan/v1/device/claim
 * body: { terminal_code: "GTE-01", code: "7K2M9XQP", sn: "ANDROID-xxx" }
 *
 * ⭐ Bedakan dari /dolan/v1/device/pairing:
 *   - pairing  : endpoint LAMA (kode 6 digit, 15 menit) — TETAP ADA.
 *                Kontraknya TIDAK berubah: HTTP 200 + response.code ≠ 200.
 *   - claim    : endpoint BARU (kode 8 char, 24 jam) — device tak perlu
 *                tahu kode_gate; server yang menentukannya dari mapping.
 *                Kontraknya BARU: HTTP status sebenarnya (401/404/409)
 *                + body JSON berisi `response.code` & `response.message`.
 *
 * ⭐ Peta status (DevicePairingException::httpStatus()):
 *   600 (invalidCode)          → HTTP 401
 *   404 (terminalNotFound)     → HTTP 404
 *   409 (stateConflict)        → HTTP 409
 */
class DeviceClaimTest extends TestCase
{
    use RefreshDatabase;

    private Merchant $merchant;
    private Terminal $terminal;
    private ProductSector $sector;
    private string $plainCode;

    protected function setUp(): void
    {
        parent::setUp();
        $this->seed(ReferenceDataSeeder::class);

        $this->merchant = Merchant::query()->firstOrFail();
        $type = TerminalType::query()->where('code', '2')->firstOrFail();
        $product = Product::query()->firstOrFail();

        $this->terminal = Terminal::create([
            'merchant_id' => $this->merchant->id,
            'terminal_type_id' => $type->id,
            'terminal_code' => 'GTE-01',
            'name' => 'Gerbang Uji',
            'online' => true,
            'active' => true,
        ]);

        $this->sector = ProductSector::create([
            'merchant_id' => $this->merchant->id,
            'product_id' => $product->id,
            'kode_gate' => 2,
            'quota_number' => 100,
            'sector_name' => 'Sektor Uji',
            'active' => true,
        ]);

        GateSector::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'product_sector_id' => $this->sector->id,
            'quota_number' => 100,
        ]);

        $this->plainCode = '7K2M9XQP';
        DevicePairingCode::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'kode_gate' => $this->sector->kode_gate,
            'code_hash' => Hash::make($this->plainCode),
            'expires_at' => now()->addHours(24),
        ]);
    }

    private function claim(array $payload = []): \Illuminate\Testing\TestResponse
    {
        return $this->postJson('/dolan/v1/device/claim', array_merge([
            'terminal_code' => 'GTE-01',
            'code' => $this->plainCode,
            'sn' => 'ANDROID-uji-001',
        ], $payload));
    }

    public function test_claim_berhasil_mengembalikan_token_dan_shared_key(): void
    {
        $res = $this->claim();

        $res->assertOk();
        $data = $res->json('data');
        $this->assertSame('GTE-01', $data['terminal_code']);
        $this->assertSame(2, $data['kode_gate']);
        $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{40}$/', $data['device_token']);
        $this->assertSame(48, strlen($data['shared_key_hex']));
    }

    public function test_claim_membuat_credential_device(): void
    {
        $this->claim()->assertOk();

        $this->assertDatabaseHas('device_credentials', [
            'terminal_code' => 'GTE-01',
            'sn' => 'ANDROID-uji-001',
        ]);
    }

    public function test_claim_menolak_kode_salah_dengan_401(): void
    {
        $res = $this->claim(['code' => 'SALAH123']);

        $res->assertStatus(401);
        $this->assertStringContainsString('salah', strtolower($res->json('response.message')));
    }

    public function test_claim_menolak_terminal_tidak_ada(): void
    {
        $res = $this->claim(['terminal_code' => 'TIDAK-ADA']);

        $res->assertStatus(404);
    }

    public function test_claim_menolak_terminal_non_aktif(): void
    {
        $this->terminal->update(['active' => false]);

        // ⭐ 409 (stateConflict), bukan 403 — `pairingCode` 409 → HTTP 409.
        $this->claim()->assertStatus(409);
    }

    public function test_claim_menolak_terminal_yang_belum_petakan_wahana(): void
    {
        GateSector::query()->delete();

        $res = $this->claim();

        $res->assertStatus(409);
        $this->assertStringContainsString('dipetakan', $res->json('response.message'));
    }

    public function test_claim_menolak_terminal_dengan_mapping_ambigu(): void
    {
        $sector2 = ProductSector::create([
            'merchant_id' => $this->merchant->id,
            'product_id' => $this->sector->product_id,
            'kode_gate' => 7,
            'quota_number' => 50,
            'sector_name' => 'Sektor Kedua',
            'active' => true,
        ]);
        GateSector::create([
            'merchant_id' => $this->merchant->id,
            'terminal_id' => $this->terminal->id,
            'product_sector_id' => $sector2->id,
            'quota_number' => 50,
        ]);

        $this->claim()->assertStatus(409);
    }

    public function test_claim_kode_hanya_bisa_dipakai_satu_kali(): void
    {
        $this->claim()->assertOk();
        $this->claim()->assertStatus(401);
    }

    public function test_claim_menolak_payload_kosong_dengan_422_json(): void
    {
        $res = $this->postJson('/dolan/v1/device/claim', []);

        $res->assertStatus(422);
        $this->assertNotNull($res->json('errors'));
    }

    public function test_claim_mencatat_audit_pairing_consumed(): void
    {
        $this->claim()->assertOk();

        $audit = DB::select(
            "SELECT after_data->>'terminal_code' AS tc FROM audit_logs
             WHERE action = 'device.pairing.consumed' ORDER BY id DESC LIMIT 1"
        );
        $this->assertNotEmpty($audit);
        $this->assertSame('GTE-01', $audit[0]->tc);
    }
}
```

**Step 2: jalankan, harus gagal**
```bash
cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Device/DeviceClaimTest.php
```
Expected: FAIL — route not found (404)

**Step 3: implementasi** — `backend/app/Http/Controllers/Api/Device/DeviceClaimController.php`:

```php
<?php

namespace App\Http\Controllers\Api\Device;

use App\Exceptions\DevicePairingException;
use App\Http\Controllers\Controller;
use App\Services\Audit\CryptoAuditLogger;
use App\Services\Device\DevicePairingService;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Validation\ValidationException;

/**
 * ⭐⭐⭐ Endpoint CLAIM (P-A) — provisioning device tanpa kode gate.
 *
 * Plan: `docs/superpowers/plans/2026-12-22-sederhanakan-setup-provisioning-gate-loket.md`
 * Task 1.3.
 *
 * `POST /dolan/v1/device/claim`
 * body: `{ terminal_code: "GTE-01", code: "8char", sn: "ANDROID-..." }`
 *
 * ⭐ BEDA dari `/dolan/v1/device/pairing`:
 *   - device TIDAK perlu tahu `kode_gate` — server menentukannya dari
 *     mapping `gate_sectors` (fail-closed kalau ambigu).
 *   - endpoint LAMA (`pairing`) TETAP ADA untuk device lapangan.
 *
 * ⭐ Tidak lewat `device.auth` — device belum punya token saat provisioning.
 *    Dibatasi `throttle:claim` (5/menit per IP + terminal_code).
 *
 * ⭐ Validasi ⇒ 422 JSON, bukan 302 (pelajaran 22 Des 2026).
 */
class DeviceClaimController extends Controller
{
    public function __construct(
        private readonly DevicePairingService $pairing,
        private readonly CryptoAuditLogger $audit,
    ) {}

    public function claim(Request $request): JsonResponse
    {
        try {
            $data = $request->validate([
                'terminal_code' => ['required', 'string', 'max:50'],
                'code' => ['required', 'string', 'max:64'],
                'sn' => ['required', 'string', 'max:64'],
            ]);
        } catch (ValidationException $e) {
            return response()->json([
                'response' => ['code' => 600, 'message' => $e->getMessage()],
                'errors' => $e->errors(),
            ], 422);
        }

        try {
            $result = $this->pairing->claim(
                (string) $data['terminal_code'],
                (string) $data['code'],
                (string) $data['sn'],
            );
        } catch (DevicePairingException $e) {
            // ⭐ `pairingCode` 404/409 → HTTP 404/409; 600 → HTTP 401.
            //    Endpoint pairing LAMA tetap HTTP 200 + response.code (tidak berubah).
            return response()->json([
                'response' => [
                    'code' => $e->pairingCode,
                    'message' => $e->getMessage(),
                ],
            ], $e->httpStatus());
        }

        return response()->json([
            'data' => [
                'terminal_code' => $result['terminal_code'],
                'device_token'  => $result['device_token'],
                'shared_key_hex'=> $result['shared_key_hex'],
                'sn'            => $result['sn'],
                'kode_gate'     => $result['kode_gate'],
                'mid'           => $result['mid'],
            ],
            'response' => ['code' => 200, 'message' => 'OK'],
        ]);
    }
}
```

Tambahkan `httpStatus()` ke `DevicePairingException` (`backend/app/Exceptions/DevicePairingException.php`) — cek dulu apakah method ini sudah ada; kalau belum, tambahkan:

```php
/**
 * ⭐ Status HTTP per jenis kegagalan (dipakai endpoint claim).
 * 401 = kode/terminal ditolak · 403 = tidak berwenang · 404 = tidak ada
 * 409 = konflik state (mapping ambigu / belum dipetakan).
 */
public function httpStatus(): int
{
    return match ($this->reason) {
        'invalid_code' => 401,
        'invalid_terminal' => 404,
        'invalid_mapping' => 409,
        default => 401,
    };
}
```

**✅ TERVERIFIKASI (22 Des 2026, baca file `app/Exceptions/DevicePairingException.php`):**
class-nya **sudah punya** `public readonly int $pairingCode = 600` (bukan `$reason`).
Artinya **JANGAN** tambah constructor/properties baru — pakai `pairingCode` yang ada.
Tambahkan method `httpStatus()` **saja** (method baru, tidak mengubah constructor):

```php
/**
 * ⭐ Status HTTP per jenis kegagalan pairing (dipakai endpoint claim).
 *
 * ⚠️ TIDAK mengubah kontrak `pairingCode` (dipakai `DolanResponse::business`).
 * ⚠️ Endpoint `/dolan/v1/device/pairing` (LAMA) tetap mengembalikan HTTP 200
 *    + `response.code` ≠ 200 ⇒ **TIDAK boleh ikut berubah**.
 *    Endpoint `/dolan/v1/device/claim` (BARU) boleh HTTP 401/404/409 karena
 *    client-nya baru & contract-nya sendiri.
 */
public function httpStatus(): int
{
    return match ($this->pairingCode) {
        404 => 404,   // terminal tidak ditemukan
        409 => 409,   // konflik state (mapping ambigu / belum dipetakan)
        default => 401, // kode pairing salah / kedaluwarsa
    };
}
```

⭐ **Kontrak factory method** (`DevicePairingException.php:27-42` — sudah ada, JANGAN diubah):
| Factory | pairingCode | Digunakan untuk |
|:--|:--|:--|
| `invalidCode(string $message)` | 600 | kode pairing salah/kedaluwarsa/ambigu |
| `invalidMapping(string $message)` | 600 | mapping berubah / ambigu / belum dipetakan |
| `invalidTerminal(string $message)` | 600 | terminal tidak ada / tidak aktif |

⭐ **Karena `pairingCode` cuma 600**, pemisahan status HTTP untuk `claim` dilakukan
**di dalam `claim()`** dengan melempar factory yang **sama** tetapi pesan berbeda, lalu
`DeviceClaimController` memetakan ke status lewat `httpStatus()`. Agar bisa membedakan,
**tambahkan 2 konstanta baru di `DevicePairingException`** (TIDAK mengubah yang lama):

```php
/** ⭐ Untuk endpoint claim: terminal tidak ditemukan. */
public const PAIRING_TERMINAL_NOT_FOUND = 404;

/** ⭐ Untuk endpoint claim: konflik state (mapping ambigu / belum dipetakan). */
public const PAIRING_STATE_CONFLICT = 409;
```

lalu tambahkan 2 factory baru (yang lama TETAP ADA & tidak berubah):
```php
public static function terminalNotFound(string $message): self
{
    return new self(self::PAIRING_TERMINAL_NOT_FOUND, $message);
}

public static function stateConflict(string $message): self
{
    return new self(self::PAIRING_STATE_CONFLICT, $message);
}
```
⇒ `httpStatus()` memetakan 404→404, 409→409, 600→401.
**`invalidCode`/`invalidMapping`/`invalidTerminal` tetap 600** ⇒ endpoint pairing LAMA
tetap HTTP 200 + response.code=600, **tanpa regresi**.

Implementasi `claim()` di `DevicePairingService.php`:

```php
/**
 * ⭐ CLAIM (P-A) — tukar (Kode Terminal + Kode Pairing) → kredensial device.
 *
 * BEDA dari redeem(): device TIDAK mengirim kode_gate. Server menentukannya
 * dari mapping terminal → gate_sectors → product_sectors.kode_gate.
 * Mapping ambigu (1 terminal → >1 gate) ⇒ FAIL-CLOSED (tolak).
 */
public function claim(string $terminalCode, string $code, string $sn): array
{
    $code = trim($code);

    if (! preg_match('/^(\d{6}|[A-Za-z0-9]{8})$/', $code)) {
        throw DevicePairingException::invalidCode(
            'Kode pairing harus 6 digit atau 8 karakter.'
        );
    }

    return DB::transaction(function () use ($terminalCode, $code, $sn) {
        $terminal = Terminal::query()
            ->where('terminal_code', $terminalCode)
            ->lockForUpdate()
            ->first();

        if ($terminal === null) {
            throw DevicePairingException::terminalNotFound('Terminal tidak ditemukan.');
        }
        if (! $terminal->active) {
            throw DevicePairingException::stateConflict('Terminal tidak aktif.');
        }

        // ⭐ Kode gate dari mapping server (bukan dari device).
        $mappedGate = $this->mappedGateOf($terminal, (int) $terminal->merchant_id);
        if ($mappedGate === null) {
            throw DevicePairingException::stateConflict(
                'Terminal ini belum dipetakan ke wahana. Petakan di halaman Terminal.'
            );
        }

        // ⭐ Cari pairing code AKTIF untuk terminal ini (bukan per gate).
        $candidates = DevicePairingCode::query()
            ->where('terminal_id', $terminal->id)
            ->active()
            ->orderByDesc('id')
            ->lockForUpdate()
            ->get();

        $matches = [];
        foreach ($candidates as $candidate) {
            if (Hash::check($code, $candidate->code_hash)) {
                $matches[] = $candidate;
            }
        }

        if ($matches === []) {
            throw DevicePairingException::invalidCode(
                'Kode pairing salah atau kedaluwarsa. Minta kode baru ke admin.'
            );
        }
        if (count($matches) > 1) {
            throw DevicePairingException::invalidCode(
                'Kode pairing ambigu. Minta admin menerbitkan kode baru.'
            );
        }

        $matched = $matches[0];

        // ⭐ Mapping harus MASIH sama seperti saat kode diterbitkan.
        if ((int) $matched->kode_gate !== $mappedGate) {
            throw DevicePairingException::stateConflict(
                'Mapping gerbang sudah berubah. Minta kode pairing baru ke admin.'
            );
        }

        // ... (lanjut: buat/rotasi credential, token alfanumerik, shared key,
        //      tandai pairing code consumed, audit) — SALIN dari redeem()
        //      dengan perbedaan: kode_gate = $mappedGate, dan lookup
        //      pairing code berdasarkan terminal_id (bukan kode_gate).
    });
}
```

> ⚠️ **BLOCKER RESOLUSI:** `claim()` memakai logic Issued credential + shared key yang sudah ada di
> `redeem()`. **EKSTRAK** logic itu jadi method private `issueCredentialFor(Terminal $terminal, int $merchantId, int $kodeGate, string $sn): array` dan panggil dari `redeem()` **dan** `claim()`. Jangan tulis ulang logikanya 2× (DRY) dan jangan berubah perilakunya.

Tambahkan route di `backend/routes/gate.php` (tepat setelah blok `device/pairing`):

```php
// ⭐ Endpoint CLAIM (P-A) — design doc 22 Des 2026, Task 1.3.
// Device TIDAK perlu tahu kode_gate — server menentukannya dari mapping.
Route::post('/dolan/v1/device/claim', [DeviceClaimController::class, 'claim'])
    ->middleware('throttle:claim');
```

(`use App\Http\Controllers\Api\Device\DeviceClaimController;` di bagian `use`)

Tambahkan rate limiter di `backend/app/Providers/AppServiceProvider.php` (setelah blok `pairing`):

```php
// ⭐ Claim device (P-A) — 5 percobaan/menit per (IP + terminal_code).
//   Lebih ketat dari `pairing` per-IP:=kode pairing 8 karakter, dan
//   kunci per terminal ⇒ satu terminal tak bisa dikunci dari IP lain.
RateLimiter::for('claim', function (Request $request) {
    $key = 'claim:'.strtoupper((string) $request->input('terminal_code')).'|'.$request->ip();

    return Limit::perMinute(5)->by($key);
});
```

**Step 4: jalankan, harus lulus**
```bash
cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Device/DeviceClaimTest.php
```
Expected: PASS — 10 passed

**Step 5: jalankan regresi Device suite**
```bash
cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Device
```
Expected: PASS — semua hijau (baseline: 49 methods dari plan sebelumnya + test baru)

**Step 6: commit**
```bash
git add backend/app/Http/Controllers/Api/Device/DeviceClaimController.php \
        backend/app/Services/Device/DevicePairingService.php \
        backend/app/Exceptions/DevicePairingException.php \
        backend/app/Providers/AppServiceProvider.php backend/routes/gate.php \
        backend/tests/Feature/Device/DeviceClaimTest.php
git commit -m "feat(device): endpoint POST /dolan/v1/device/claim (P-A)

Device cukup kirim Kode Terminal + Kode Pairing; kode_gate ditentukan
server dari mapping gate_sectors (fail-closed kalau ambigu).
Route pairing lama TETAK ADA untuk device lapangan."
```

**Stop condition Fase 1:** (a) `DeviceClaimTest` PASS, (b) `tests/Feature/Device` PASS, (c) `php artisan test --testsuite=Feature` PASS dengan total **≥ 811 + 14** (811 baseline + 4 SetupWizardTest + 10 DeviceClaimTest). Lanjut ke Fase 2.

---

### FASE 2 — Wizard admin + auto-number (repo-provable)

#### Task 2.1 — Wizard: aksi create wahana & terminal dengan auto-number

**Files:**
- Create: `backend/app/Http/Controllers/Admin/AdminSetupWizardController.php`
- Create: `backend/resources/views/admin/setup-wizard.blade.php`
- Modify: `backend/routes/web.php` (tambah route)
- Modify: `backend/app/Http/Controllers/Admin/AdminWahanaController.php:68` (`kode_gate` opsional)
- Modify: `backend/app/Http/Controllers/Admin/AdminTerminalController.php:114` (`terminal_code` opsional)
- Test: `backend/tests/Feature/Admin/SetupWizardTest.php` (tambah test)

**Step 1: tulis test gagal** — tambah ke `SetupWizardTest.php`:

```php
public function test_wizard_tambah_wahana_membuat_kode_gate_otomatis(): void
{
    $this->actingAs($this->adminUser());

    $res = $this->post(route('admin.setup.wahana.store'), [
        'product_name' => 'Wahana Uji Wizard',
        'product_type' => 'wahana_families',
        'price' => 25000,
        'duration_minutes' => 10,
        'quota_number' => 100,
    ]);

    $res->assertRedirect();
    $sector = ProductSector::query()
        ->whereHas('product', fn ($q) => $q->where('name', 'Wahana Uji Wizard'))
        ->firstOrFail();
    $this->assertGreaterThan(0, $sector->kode_gate);
}

public function test_wizard_tambah_terminal_membuat_kode_terminal_otomatis(): void
{
    $this->actingAs($this->adminUser());
    $gateType = TerminalType::query()->where('code', '2')->firstOrFail();

    $res = $this->post(route('admin.setup.terminal.store'), [
        'name' => 'Gerbang Wizard',
        'terminal_type_id' => $gateType->id,
    ]);

    $res->assertRedirect();
    $terminal = Terminal::query()->where('name', 'Gerbang Wizard')->firstOrFail();
    $this->assertMatchesRegularExpression('/^GTE-\d{2,}$/', $terminal->terminal_code);
}
```

> ⚠️ **Helper `adminUser()` belum ada** — tambahkan di `SetupWizardTest.php`:
> ```php
> private function adminUser(): \App\Models\User
> {
>     $user = \App\Models\User::query()->firstOrFail();
>     $user->forceFill(['merchant_id' => $this->merchant->id])->save();
>     return $user;
> }
> ```
**✅ TERVERIFIKASI (22 Des 2026) — nama field PERSIS:**

`AdminWahanaController::store()` (baris 57-76) — WAJIB: `product_code` (unique),
`product_name`, `sector_name`, `price`. OPSIONAL: `product_type`
(`in:wahana,bundle,wahana_tambahan,event,deposit,ticket,voucher`),
`category_id`, `duration_minutes`, `rental_deposit`, `quota_number`.
⚠️ `store()` juga membuat **`ProductPrice`** (baris 104-111) — wizard WAJIB ikut
membuatnya, kalau tidak harga historis hilang.

`AdminTerminalController::store()` (baris 113-121) — WAJIB: `name`, `terminal_type_id`.
OPSIONAL: `bank_code`, `bank_mid`, `bank_tid`, `online`, `active`.
⚠️ `terminal_code` ada di form lama, tapi untuk wizard dibikin **opsional**
(otomatis dari `AutoNumberService`).

**Perubahan yang harus dilakukan pada controller LAMA (supaya form lama tetap jalan):**
- `AdminWahanaController::store()`: `kode_gate` → `['nullable', 'integer', 'min:1', 'max:255', ...]`
  + kalau null ⇒ isi dari `AutoNumberService::nextKodeGate()`.
- `AdminTerminalController::store()`: `terminal_code` → `['nullable', 'string', 'max:50', ...]`
  + kalau null ⇒ isi dari `AutoNumberService::nextTerminalCode()`.
  (uniqness tetap dijaga DB + pengecekan existing, bukan hanya validasi Laravel.)

**Step 2: jalankan, harus gagal**
```bash
cd backend && DB_DATABASE=ticketing_test php artisan test tests/Feature/Admin/SetupWizardTest.php
```
Expected: FAIL — route `admin.setup.wahana.store` not defined

**Step 3: implementasi controller** — `backend/app/Http/Controllers/Admin/AdminSetupWizardController.php`:

```php
<?php

namespace App\Http\Controllers\Admin;

use App\Http\Controllers\Controller;
use App\Models\Product;
use App\Models\ProductSector;
use App\Models\GateSector;
use App\Models\Terminal;
use App\Models\TerminalType;
use App\Services\Master\AutoNumberService;
use Illuminate\Http\RedirectResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\View\View;

/**
 * ⭐ Wizard setup gerbang & wahana (design doc 22 Des 2026, D2).
 *
 * 1 wizard, 4 langkah — menggantikan 3 form terpisah di 2 halaman.
 * ⭐ `kode_gate` & `terminal_code` DIBUAT OTOMATIS — manusia tak pilih nomor.
 */
class AdminSetupWizardController extends Controller
{
    public function __construct(private readonly AutoNumberService $auto) {}

    public function index(Request $request): View
    {
        $merchantId = (int) $request->user()->merchant_id;

        return view('admin.setup-wizard', [
            'types' => TerminalType::query()->orderBy('id')->get(),
            'terminals' => Terminal::query()->where('merchant_id', $merchantId)
                ->with('terminalType')->orderBy('id')->get(),
            'sectors' => ProductSector::query()->where('merchant_id', $merchantId)
                ->with('product')->orderBy('id')->get(),
        ]);
    }

    /** Langkah 1 — Tambah Wahana (kode_gate otomatis). */
    public function storeWahana(Request $request): RedirectResponse
    {
        $data = $request->validate([
            'product_name' => ['required', 'string', 'max:150'],
            'product_type' => ['required', 'string', 'max:50'],
            'price' => ['required', 'integer', 'min:0'],
            'duration_minutes' => ['nullable', 'integer', 'min:0', 'max:1440'],
            'quota_number' => ['nullable', 'integer', 'min:0'],
            'sector_name' => ['nullable', 'string', 'max:150'],
            'active' => ['nullable', 'boolean'],
        ]);

        $merchantId = (int) $request->user()->merchant_id;

        $product = DB::transaction(function () use ($data, $merchantId) {
            $product = Product::create([
                'merchant_id' => $merchantId,
                'code' => 'WHA-'.strtoupper(bin2hex(random_bytes(3))),
                'name' => $data['product_name'],
                'product_type' => $data['product_type'],
                'price' => (int) $data['price'],
                'duration_minutes' => (int) ($data['duration_minutes'] ?? 0),
                'rental_deposit' => 0,
                'active' => (bool) ($data['active'] ?? true),
            ]);

            ProductSector::create([
                'merchant_id' => $merchantId,
                'product_id' => $product->id,
                'kode_gate' => $this->auto->nextKodeGate($merchantId),
                'quota_number' => (int) ($data['quota_number'] ?? 0),
                'sector_name' => $data['sector_name'] ?: $data['product_name'],
                'active' => true,
            ]);

            return $product;
        });

        return back()->with('status', 'Wahana "'.$product->name.'" dibuat dengan kode gate otomatis.');
    }

    /** Langkah 2 — Tambah Terminal (terminal_code otomatis). */
    public function storeTerminal(Request $request): RedirectResponse
    {
        $data = $request->validate([
            'name' => ['required', 'string', 'max:150'],
            'terminal_type_id' => ['required', 'integer', 'exists:terminal_types,id'],
            'bank_mid' => ['nullable', 'string', 'max:100'],
            'bank_tid' => ['nullable', 'string', 'max:100'],
            'active' => ['nullable', 'boolean'],
            'online' => ['nullable', 'boolean'],
        ]);

        $merchantId = (int) $request->user()->merchant_id;
        $type = TerminalType::query()->findOrFail((int) $data['terminal_type_id']);

        $terminal = DB::transaction(function () use ($data, $merchantId, $type) {
            return Terminal::create([
                'merchant_id' => $merchantId,
                'terminal_type_id' => $type->id,
                'terminal_code' => $this->auto->nextTerminalCode($merchantId, (string) $type->code),
                'name' => $data['name'],
                'bank_mid' => $data['bank_mid'] ?? null,
                'bank_tid' => $data['bank_tid'] ?? null,
                'online' => (bool) ($data['online'] ?? true),
                'active' => (bool) ($data['active'] ?? true),
            ]);
        });

        return back()->with('status', 'Terminal "'.$terminal->name.'" dibuat dengan kode '.$terminal->terminal_code.'.');
    }

    /** Langkah 3 — Hubungkan gerbang ke wahana. */
    public function storeMapping(Request $request): RedirectResponse
    {
        $data = $request->validate([
            'terminal_id' => ['required', 'integer', 'exists:terminals,id'],
            'product_sector_id' => ['required', 'integer', 'exists:product_sectors,id'],
            'quota_number' => ['nullable', 'integer', 'min:0'],
        ]);

        $merchantId = (int) $request->user()->merchant_id;

        $terminal = Terminal::query()->where('merchant_id', $merchantId)
            ->findOrFail((int) $data['terminal_id']);
        $sector = ProductSector::query()->where('merchant_id', $merchantId)
            ->findOrFail((int) $data['product_sector_id']);

        GateSector::create([
            'merchant_id' => $merchantId,
            'terminal_id' => $terminal->id,
            'product_sector_id' => $sector->id,
            'quota_number' => (int) ($data['quota_number'] ?? 0),
        ]);

        return back()->with('status', 'Gerbang '.$terminal->terminal_code.' dipetakan ke kode gate '.$sector->kode_gate.'.');
    }
}
```

> ⚠️ **VERIFIKIKASI** nama route `admin.terminal.store` & `admin.wahana.store` yang sudah ada, dan
> **`product_type`**: cek nilai yang diizinkan dari `AdminWahanaController::store()` (baca file!).
> Jika `product_type` punya daftar nilai terbatas, pakai **nilai yang valid** di test.

Route di `backend/routes/web.php` — di dalam group `middleware('auth')`:

```php
// ⭐ Wizard setup gerbang & wahana (design doc 22 Des 2026, D2).
Route::get('/admin/setup', [AdminSetupWizardController::class, 'index'])
    ->middleware('license')->name('admin.setup');
Route::post('/admin/setup/wahana', [AdminSetupWizardController::class, 'storeWahana'])
    ->middleware('license')->name('admin.setup.wahana.store');
Route::post('/admin/setup/terminal', [AdminSetupWizardController::class, 'storeTerminal'])
    ->middleware('license')->name('admin.setup.terminal.store');
Route::post('/admin/setup/mapping', [AdminSetupWizardController::class, 'storeMapping'])
    ->middleware('license')->name('admin.setup.mapping.store');
```

> ⚠️ **VERIFIKASI**: nama route `admin.terminal.store` yang sudah ada dipanggil dari blade dengan
> `route('admin.terminal.store')` ⇒ nama route-nya persis `admin.terminal.store`. Cek juga
> `admin.terminal.pairing-code` (dari blade `route('admin.terminal.pairing-code', ...)`).

#### Task 2.2 — Blade wizard 4 langkah + QR

**Files:**
- Create: `backend/resources/views/admin/setup-wizard.blade.php`

Buat blade yang:
1. Extends `layouts.admin` (pola sama dengan `admin/terminal.blade.php`)
2. 4 section (step 1-4) dengan heading & form action ke route wizard
3. **Step 4** menampilkan QR pairing. ⭐ **TIDAK** pakai package QR baru (YAGNI) —
   pakai CSS/JS ringan: render QR dari string via API publik **TIDAK** (server tak boleh
   keluar internet). **Solusi sederhana & aman:** tampilkan **kode 8 karakter besar +
   URL teks** yang bisa operator ketik, plus instruksi "pindai QR dari halaman Terminal".
   ⇒ **Kode pairing tetap diterbitkan dari `admin/terminal` (tombol existing)**, wizard step 4
   hanya mengarahkan ke sana + menampilkan kode pairing terbaru untuk terminal terpilih.

   > ⭐ **KOREKSI SCOPE:** QR generator butuh library + font + test ⇒ **di luar scope S1**.
   > S1 fokus: **kode 8 char + 24 jam + wizard**. QR menyusul sebagai task terpisah bila Aji minta.

4. Link dari `admin/terminal.blade.php` & `admin/wahana.blade.php` → `route('admin.setup')`

**Step 3: verifikasi manual** (dev server)
```bash
cd backend && php artisan serve --port=8001 &
# buka http://127.0.0.1:8001/admin/setup → HARUS 200 (kalau belum login → 302 ke /login, itu normal)
```
T shuts down: `kill %1`

**Step 4: commit**
```bash
git add backend/app/Http/Controllers/Admin/AdminSetupWizardController.php \
        backend/resources/views/admin/setup-wizard.blade.php backend/routes/web.php \
        backend/resources/views/admin/terminal.blade.php backend/resources/views/admin/wahana.blade.php \
        backend/tests/Feature/Admin/SetupWizardTest.php
git commit -m "feat(admin): wizard setup 4 langkah + auto-number kode_gate/terminal_code"
```

#### Task 2.3 — Pairing code 8 char tampil di halaman Terminal

**Files:**
- Modify: `backend/app/Http/Controllers/Admin/AdminTerminalController.php:257-312` (`pairingCode()`)
- Modify: `backend/resources/views/admin/terminal.blade.php:48-64` (display pairing code)
- Test: `backend/tests/Feature/Device/DevicePairingContractTest.php` (tambah 1 test)

**Step 1:** tambah test — pairing code dari admin punya 8 karakter & 24 jam:

```php
public function test_admin_terbitkan_kode_pairing_delapan_karakter(): void
{
    $response = $this->actingAs($this->user)->post(
        route('admin.terminal.pairing-code', $this->terminal)
    );

    $response->assertRedirect();
    $code = session('pairing_code');
    $this->assertMatchesRegularExpression('/^[A-Za-z0-9]{8}$/', (string) $code);
}
```

> ⚠️ **VERIFIKASI** nama route pairing-code & cara `actingAs` dipakai di test yang ada
> (`grep -n "actingAs\|pairing-code" backend/tests/Feature/Device/*.php backend/tests/Feature/Admin/*.php`).

**Step 2:** jalankan → harus gagal (kode masih 6 digit)

**Step 3:** implementasi — di `pairingCode()`, ubah teks flash:
```php
->with('status', 'Kode pairing untuk '.$model->terminal_code.' berhasil dibuat (berlaku 24 jam, sekali pakai).')
```
dan di blade, ubah penjelasan "berlaku 15 menit" → "berlaku 24 jam".

**Step 4:** jalankan `php artisan test tests/Feature/Device` → PASS

**Step 5:** commit

**Stop condition Fase 2:** (a) `SetupWizardTest` PASS, (b) `tests/Feature/Device` PASS,
(c) `php artisan test --testsuite=Feature` PASS dengan total **≥ 811 + 16**. Lanjut ke Fase 3.

---

### FASE 3 — APK: Gate & Loket pakai alur claim (repo-provable)

#### Task 3.1 — `DeviceClaimApi.kt` (client Retrofit)

**Files:**
- Create: `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DeviceClaimApi.kt`
- Test: `device-apps/shared/src/test/java/id/mdd/ticketing/shared/device/DeviceClaimTest.kt`

**Step 1: tulis test gagal:**

```kotlin
package id.mdd.ticketing.shared.device

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceClaimTest {

    @Test
    fun `claim memakai kode terminal dan pairing code tanpa kode gate`() = runTest {
        val api = FakeClaimApi(
            ApiEnvelope(
                data = ClaimCredentials(
                    terminalCode = "GTE-01",
                    deviceToken = "T".repeat(40),
                    sharedKeyHex = "A1".repeat(24),
                    sn = "ANDROID-abc",
                    kodeGate = 3,
                    mid = "taman-kyai-langgeng",
                ),
                response = ApiResponse(code = 200, message = "OK"),
            ),
        )
        val client = DeviceClaimClient(ClaimApiFactory { api })

        val outcome = client.claim(
            baseUrl = "https://ticketing.example/",
            terminalCode = "GTE-01",
            code = "7K2M9XQP",
            sn = "ANDROID-abc",
        )

        assertTrue(outcome is ClaimOutcome.Success)
        val credentials = (outcome as ClaimOutcome.Success).credentials
        assertEquals("GTE-01", credentials.terminalCode)
        assertEquals(3, credentials.kodeGate)
        assertEquals("taman-kyai-langgeng", credentials.mid)
    }

    @Test
    fun `claim gagal memberi pesan yang terbaca`() = runTest {
        val api = FakeClaimApi(
            ApiEnvelope(
                data = null,
                response = ApiResponse(code = 600, message = "Kode pairing salah."),
            ),
        )
        val client = DeviceClaimClient(ClaimApiFactory { api })

        val outcome = client.claim("https://ticketing.example/", "GTE-01", "SALAH123", "ANDROID-abc")

        assertTrue(outcome is ClaimOutcome.Failure)
        assertEquals("Kode pairing salah.", (outcome as ClaimOutcome.Failure).message)
    }
}

/** Fake API untuk test — mengikuti pola `FakePairingApi` di DevicePairingTest.kt. */
private class FakeClaimApi(
    private val response: ApiEnvelope<ClaimCredentials>,
) : DeviceClaimApi {
    override suspend fun claim(body: ClaimRequest): ApiEnvelope<ClaimCredentials> = response
}
```

**✅ TERVERIFIKASI (22 Des 2026) — signature PERSIS:**
```kotlin
// shared/src/main/java/id/mdd/ticketing/shared/api/ApiEnvelope.kt:16-29
data class ApiEnvelope<T>(
    @SerialName("data") val data: T? = null,
    @SerialName("response") val response: ApiResponse? = null,
    @SerialName("errors") val errors: List<ApiError> = emptyList(),
)
data class ApiResponse(
    @SerialName("code") val code: Int = 0,
    @SerialName("message") val message: String = "",
    @SerialName("host_timestamp") val hostTimestamp: String = "",
    @SerialName("ip") val ip: String = "",
    @SerialName("latency") val latency: Double = 0.0,
)
```
⭐ **PENTING:** `ApiResponse` **nullable** (`response: ApiResponse?`) ⇒ selalu pakai
safe-call `envelope.response?.code`.
⭐ Pola validasi kredensial + pesan error **sudah ada & terbukti** di
`DevicePairingClient.pair()` (`DevicePairingApi.kt:88-158`) — **COPY persis**:
validasi `baseUrl` berakhir `/`, prefix http(s), `code` regex, `sn` tidak kosong;
lalu cek `response?.code != 200` → `Failure(message)`; kalau 200 → validasi
`credentials.kodeGate`/`terminalCode`/`mid`/`deviceToken.length == 40`/
`sharedKeyHex.matches(Regex("^[0-9A-Fa-f]{48}$"))`/`sn` → `Success`.
⭐ Untuk `claim`: **tidak ada** cek `credentials.kodeGate != kodeGate` (device tak
kirim kode_gate) — cukup `kodeGate > 0`.
⭐ `HttpException` handling: 429 → "Terlalu banyak percobaan…", selain itu → pesan HTTP.**

**Step 2:** jalankan → harus gagal (class belum ada)
```bash
cd device-apps && export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle :shared:testDebugUnitTest --tests "*DeviceClaimTest*"
```

**Step 3: implementasi** — `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DeviceClaimApi.kt`:

```kotlin
package id.mdd.ticketing.shared.device

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.network.ApiClientFactory
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.http.Body
import retrofit2.http.POST
import java.io.IOException

/** Request endpoint claim (P-A) — device tidak perlu tahu kode_gate. */
@Serializable
data class ClaimRequest(
    @SerialName("terminal_code") val terminalCode: String,
    @SerialName("code") val code: String,
    @SerialName("sn") val sn: String,
)

/** Credential device hasil claim. */
@Serializable
data class ClaimCredentials(
    @SerialName("terminal_code") val terminalCode: String,
    @SerialName("device_token") val deviceToken: String,
    @SerialName("shared_key_hex") val sharedKeyHex: String,
    @SerialName("sn") val sn: String,
    @SerialName("kode_gate") val kodeGate: Int,
    @SerialName("mid") val mid: String,
)

/** Endpoint tanpa `/api`; sesuai `backend/routes/gate.php`. */
interface DeviceClaimApi {
    @POST("dolan/v1/device/claim")
    suspend fun claim(@Body body: ClaimRequest): ApiEnvelope<ClaimCredentials>
}

fun interface ClaimApiFactory {
    fun create(baseUrl: String): DeviceClaimApi
}

sealed interface ClaimOutcome {
    data class Success(val credentials: ClaimCredentials) : ClaimOutcome
    data class Failure(val message: String) : ClaimOutcome
}

/** Client untuk proses claim (P-A). */
class DeviceClaimClient(
    private val apiFactory: ClaimApiFactory = ClaimApiFactory { baseUrl ->
        val retrofit: Retrofit = ApiClientFactory.retrofit(
            baseUrl = baseUrl,
            client = ApiClientFactory.okHttp(tokenProvider = { "" }),
        )
        retrofit.create(DeviceClaimApi::class.java)
    },
) {
    suspend fun claim(
        baseUrl: String,
        terminalCode: String,
        code: String,
        sn: String,
    ): ClaimOutcome {
        return try {
            val api = apiFactory.create(baseUrl.trim())
            val envelope = api.claim(
                ClaimRequest(
                    terminalCode = terminalCode.trim(),
                    code = code.trim(),
                    sn = sn.trim(),
                )
            )
            val data = envelope.data
            if (data != null && envelope.response.code == 200) {
                ClaimOutcome.Success(data)
            } else {
                ClaimOutcome.Failure(envelope.response.message)
            }
        } catch (e: HttpException) {
            ClaimOutcome.Failure("Server menolak (HTTP ${e.code()}). Cek Kode Terminal & Kode Pairing.")
        } catch (e: IOException) {
            ClaimOutcome.Failure("Tidak bisa menghubungi server. Cek Base URL & jaringan.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ClaimOutcome.Failure(e.message ?: "Provisioning gagal.")
        }
    }
}

/** Konversi credential claim → DeviceSettings (device siap dipakai). */
fun ClaimCredentials.toDeviceSettings(
    baseUrl: String,
    previous: DeviceSettings,
): DeviceSettings = previous.copy(
    baseUrl = baseUrl.trim(),
    mid = mid,
    tid = terminalCode,
    deviceToken = deviceToken,
    sn = sn,
    sharedKeyHex = sharedKeyHex.uppercase(),
)
```

> ⚠️ **VERIFIKASI** signature `ApiClientFactory.retrofit(...)` & `ApiClientFactory.okHttp(...)`:
> `grep -n "fun retrofit\|fun okHttp" -A 6 device-apps/shared/src/main/java/id/mdd/ticketing/shared/network/ApiClientFactory.kt`
> **Copy call site yang sudah dipakai `DevicePairingClient`** (`DevicePairingApi.kt:56-63`) — jangan menebak.

**Step 4:** jalankan test → PASS

**Step 5:** commit

#### Task 3.2 — Ganti form setup Gate & Loket

**Files:**
- Modify: `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DevicePairingSetupScreen.kt`
- Modify: `device-apps/loket/src/main/java/id/mdd/ticketing/loket/MainActivity.kt`
- Modify: `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DeviceSetupScreen.kt`

**Step 1:** ubah `DeviceSetupScreen` (dalam `DevicePairingSetupScreen.kt`):
- Ganti field "Kode Gate" (Angka) → **"Kode Terminal"** (Text, mis `GTE-01`)
- Ganti field "Kode Pairing" → regex `^[A-Za-z0-9]{6,8}$` ( diterima 6 digit lama & 8 char baru)
- Panggil `pairingClient.claim(...)` (bukan `pair(...)`)
- Ganti teks "Token, terminal, dan shared key akan diisi otomatis."

**Step 2:** ubah `MainActivity` Loket: `LegacyDeviceSetupScreen(` → `DeviceSetupScreen(` dengan
argumen yang sama seperti Gate (`initial`, `deviceSn`, `pairingClient`, `onSave`).

> ⚠️ **VERIFIKASI** signature `DeviceSetupScreen` (`DevicePairingSetupScreen.kt:36-41`) dan cara
> Gate/MainActivity memakainya (`gate/.../MainActivity.kt:85-91`) — **copy persis**.
> `LegacyDeviceSetupScreen` **jangan dihapus** di task ini (dipakai device lain?); cukup hapus
> **usage**-nya. Hapus file-nya di task terpisah kalau sudah tak terpakai.

**Step 3:** jalankan test device-apps
```bash
cd device-apps && export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle test
```
Expected: BUILD SUCCESSFUL. Total methods ≥ **1196** (baseline) + test baru.

⚠️ Kalau `CardReaderPollerTest` gagal → **ulang 1×** (flaky pre-existing, lihat Fase 0).

**Step 4:** commit

#### Task 3.3 — `username` Loket bukan hardcode lagi (D5/S1)

**Files:**
- Modify: `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt:40`
- Modify: `device-apps/loket/src/main/java/id/mdd/ticketing/loket/MainActivity.kt` (input "Nama Operator")
- Create: `device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketUsernameTest.kt`

**Konteks terverifikasi:** `LoketViewModel` **sudah** menerima `username` sebagai parameter
constructor (`LoketViewModel.kt:40` — `private val username: String = "cashier"`).
Test `LoketFlowPayloadTest` memakainya sungguhan (`username = "kasir01"`).
⇒ Yang berubah: **hapus default `"cashier"`** + tambah state UI + validasi server.

**Step 1: tulis test gagal** — `device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketUsernameTest.kt`:

```kotlin
package id.mdd.ticketing.loket.ui

import id.mdd.ticketing.loket.data.LoketRepository
import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import id.mdd.ticketing.shared.api.DataDeductPrepaid
import id.mdd.ticketing.shared.api.DataTopupAmountList
import id.mdd.ticketing.shared.api.DataTopupConfirm
import id.mdd.ticketing.shared.api.DataTopupInquiry
import id.mdd.ticketing.shared.api.DeductPrepaidRequest
import id.mdd.ticketing.shared.api.PrepaidApi
import id.mdd.ticketing.shared.api.PrepaidBlockListRequest
import id.mdd.ticketing.shared.api.RefundPrepaidRequest
import id.mdd.ticketing.shared.api.RegisterCardData
import id.mdd.ticketing.shared.api.RegisterCardRequest
import id.mdd.ticketing.shared.api.TopupAmountListRequest
import id.mdd.ticketing.shared.api.TopupConfirmRequest
import id.mdd.ticketing.shared.api.TopupInquiryRequest
import id.mdd.ticketing.shared.api.ValidationCardData
import id.mdd.ticketing.shared.api.ValidationRequest
import id.mdd.ticketing.shared.device.DeviceSettings
import id.mdd.ticketing.shared.gate.GateApi
import id.mdd.ticketing.shared.gate.GateSyncData
import id.mdd.ticketing.shared.gate.GateSyncRequest
import id.mdd.ticketing.shared.gate.GateTransactionRequest
import id.mdd.ticketing.shared.gate.KeyCeremonyData
import id.mdd.ticketing.shared.gate.KeyCeremonyRequest
import id.mdd.ticketing.shared.gate.KeyReadinessGate
import id.mdd.ticketing.shared.gate.KeyReadinessState
import id.mdd.ticketing.shared.gate.KeyReadinessStatus
import id.mdd.ticketing.shared.gate.TicketData
import id.mdd.ticketing.shared.gate.TicketRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐ REGRESI — `username` operator TIDAK boleh lagi hardcode "cashier".
 *
 * Design doc 22 Des 2026 (D5): `username` adalah **jejak audit**.
 * `LoketViewModel.kt:40` masih `= "cashier"` ⇒ semua top-up/deduct tercatat
 * sebagai "cashier" — tidak bisa ditelusuri ke orang.
 *
 * Test ini mengunci: payload WAJIB memakai username yang supplied, dan
 * ViewModel TOLAK menambah username default diam-diam.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class LoketUsernameTest {

    private val dispatcher = StandardTestDispatcher()

    @Test
    fun `payload deduct memakai username yang supplied bukan cashier`() = runTest(dispatcher) {
        val api = CapturingApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(2)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "kasir01",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.deduct(25000, "REFF-U1")
        advanceUntilIdle()

        assertEquals(
            "username harus dari operator, bukan hardcode 'cashier' (D5)",
            "kasir01",
            api.deductBody?.username,
        )
    }

    @Test
    fun `username kosong tidak pernah dikirim ke server`() = runTest(dispatcher) {
        val api = CapturingApi()
        val vm = LoketViewModel(
            LoketRepository(api, gateApi = FakeGateApi(2)),
            mid = "taman-kyai-langgeng",
            tid = "LOKET1",
            username = "",
            keyReadiness = FakeKeyReadiness(),
        )

        vm.deduct(25000, "REFF-U2")
        advanceUntilIdle()

        assertEquals(
            "username kosong harus ditolak di client (fail-closed) — "
                + "middleware vendor.device akan menolak 401, lebih baik tak terkirim",
            null,
            api.deductBody?.username,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ Mock API yang MENANGKAP payload
    // ═══════════════════════════════════════════════════════════════════

    private class CapturingApi : PrepaidApi {
        var deductBody: DeductPrepaidRequest? = null

        override suspend fun cardValidation(body: ValidationRequest): ApiEnvelope<ValidationCardData> =
            ApiEnvelope(
                data = ValidationCardData(isExists = true, isSuspect = false),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupAmountList(body: TopupAmountListRequest): ApiEnvelope<DataTopupAmountList> =
            ApiEnvelope(
                data = DataTopupAmountList(listOf(50000)),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupInquiry(body: TopupInquiryRequest): ApiEnvelope<DataTopupInquiry> =
            ApiEnvelope(
                data = DataTopupInquiry(
                    approvalCode = "APPROVAL-1",
                    cardNumber = body.cardNumber,
                    prevBalance = "0",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun topupConfirm(body: TopupConfirmRequest): ApiEnvelope<DataTopupConfirm> =
            ApiEnvelope(
                data = DataTopupConfirm(
                    cardNumber = body.cardNumber,
                    lastBalance = "50000",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )

        override suspend fun deduct(body: DeductPrepaidRequest): ApiEnvelope<DataDeductPrepaid> {
            deductBody = body
            return ApiEnvelope(
                data = DataDeductPrepaid(
                    cardNumber = body.cardNumber,
                    lastBalance = "25000",
                    reffNo = body.reffNo,
                ),
                response = ApiResponse(code = 0, message = "OK"),
            )
        }

        override suspend fun refund(body: RefundPrepaidRequest): ApiEnvelope<id.mdd.ticketing.shared.api.DataRefundPrepaid> =
            throw UnsupportedOperationException()

        override suspend fun blockList(body: PrepaidBlockListRequest): ApiEnvelope<id.mdd.ticketing.shared.api.DataBlockList> =
            throw UnsupportedOperationException()

        override suspend fun registerCard(body: RegisterCardRequest): ApiEnvelope<RegisterCardData> =
            throw UnsupportedOperationException()

        override suspend fun cardInquiry(body: id.mdd.ticketing.shared.api.GateCardInquiryRequest): ApiEnvelope<id.mdd.ticketing.shared.api.GateCardData> =
            throw UnsupportedOperationException()

        override suspend fun cardDeduct(body: id.mdd.ticketing.shared.api.GateCardDeductRequest): ApiEnvelope<id.mdd.ticketing.shared.api.GateCardData> =
            throw UnsupportedOperationException()

        override suspend fun cardRollback(body: id.mdd.ticketing.shared.api.GateCardRollbackRequest): ApiEnvelope<id.mdd.ticketing.shared.api.GateCardData> =
            throw UnsupportedOperationException()
    }

    private class FakeGateApi(private val kodeGate: Int) : GateApi {
        override suspend fun sync(body: GateSyncRequest): ApiEnvelope<GateSyncData> =
            ApiEnvelope(
                data = GateSyncData(terminal = body.terminal, kodeGate = kodeGate),
                response = ApiResponse(code = 200, message = "OK"),
            )

        override suspend fun inquiry(body: TicketRequest): ApiEnvelope<TicketData> =
            throw UnsupportedOperationException()

        override suspend fun redeem(body: TicketRequest): ApiEnvelope<TicketData> =
            throw UnsupportedOperationException()

        override suspend fun exit(body: TicketRequest): ApiEnvelope<TicketData> =
            throw UnsupportedOperationException()

        override suspend fun keyCeremony(body: KeyCeremonyRequest): ApiEnvelope<KeyCeremonyData> =
            throw UnsupportedOperationException()

        override suspend fun transaction(body: GateTransactionRequest): ApiEnvelope<Map<String, String>> =
            throw UnsupportedOperationException()
    }

    private class FakeKeyReadiness : KeyReadinessGate {
        private val _state = MutableStateFlow(
            KeyReadinessState(
                status = KeyReadinessStatus.VERIFIED,
                message = "Kunci perangkat terverifikasi (test)",
                isParityVerified = true,
            )
        )
        override val state: StateFlow<KeyReadinessState> = _state.asStateFlow()
        override val isVerified: Boolean get() = _state.value.isVerified
        override suspend fun verify(settings: DeviceSettings): KeyReadinessState = _state.value
    }
}
```

> ⚠️ **VERIFIKASI** nama interface `PrepaidApi` (method + signature) & `GateApi` sebelum menulis:
> `grep -n "interface PrepaidApi" -A 25 device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidApi.kt`
> dan `grep -n "interface GateApi" -A 18 device-apps/shared/src/main/java/id/mdd/ticketing/shared/gate/GateApi.kt`.
> Test di atas **menyalin pola `LoketFlowPayloadTest.kt`** — pakai pola yang sama.

**Step 2: jalankan, harus gagal**
```bash
cd device-apps && export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle :loket:testDebugUnitTest --tests "*LoketUsernameTest*"
```
Expected: FAIL — test 2 gagal (`username = ""` masih terkirim apa adanya).

**Step 3: implementasi:**

a) `LoketViewModel.kt` — hapus default hardcode:
```kotlin
// ❌ LAMA: private val username: String = "cashier",
// ✅ BARU: WAJIB diisi operator (D5 — username = jejak audit).
//    Default "cashier" membuat semua top-up/deduct tercatat sebagai
//    "cashier" ⇒ tak bisa ditelusuri ke orang.
private val username: String,
```

b) Fail-closed di client — sebelum memanggil `topup`/`deduct`, tolak kalau username kosong:
```kotlin
if (username.isBlank()) {
    _state.value = _state.value.copy(
        error = "Nama operator wajib diisi — dipakai untuk jejak audit transaksi.",
    )
    return
}
```
> ⚠️ **VERIFIKASI** nama state error di `LoketViewModel` (`grep -n "data class LoketState" -A 25 ...`)
> sebelum memakai `copy(...)`. Pakai nama field yang benar.

c) `MainActivity.kt` — tambah input "Nama Operator" di layar operasional + teruskan ke `LoketViewModel`.
> ⚠️ **VERIFIKASI** cara `LoketViewModelFactory` / `LoketViewModel` dibuat di `MainActivity`
> (`grep -n "LoketViewModelFactory\|username" device-apps/loket/src/main/java/id/mdd/ticketing/loket/MainActivity.kt`)
> — kirim username dari state UI, bukan string konstan.

d) **Semua call site** `LoketViewModel(...)` harus menyertakan `username = ...` (termasuk test
   `LoketFlowPayloadTest.kt` yang sudah menyertakannya ⇒ tidak perlu diubah).

**Step 4: jalankan test → PASS**
```bash
cd device-apps && export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle :loket:testDebugUnitTest --tests "*LoketUsernameTest*" --tests "*LoketFlowPayloadTest*"
```
Expected: BUILD SUCCESSFUL

**Step 5: jalankan seluruh device-apps**
```bash
cd device-apps && export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle test
```
Expected: BUILD SUCCESSFUL, total methods ≥ **1196** + test baru.

**Step 6: commit**
```bash
git add device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt \
        device-apps/loket/src/main/java/id/mdd/ticketing/loket/MainActivity.kt \
        device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketUsernameTest.kt
git commit -m "feat(loket): username operator jadi wajib — hapus hardcode cashier

D5 dari design doc 22 Des 2026: username = jejak audit. Default 'cashier'
mencatat semua top-up/deduct sebagai 'cashier' => tak bisa ditelusuri ke orang.
Client fail-closed: username kosong tidak dikirim."
```

**Stop condition Fase 3:** (a) `:shared:testDebugUnitTest --tests "*DeviceClaimTest*"` PASS,
(b) `gradle test` BUILD SUCCESSFUL dengan total ≥ 1196, (c) `php artisan test --testsuite=Feature` PASS
(total ≥ 811 + 16). Lanjut ke Fase 4.

---

### FASE 4 — Build APK + dokumentasi + paket (repo-provable, ⛔ butuh tablet untuk uji)

#### Task 4.1 — Bump version + build release

**Files:**
- Modify: `device-apps/gate/build.gradle.kts` (versionCode 2→3, versionName 0.2.0→0.3.0)
- Modify: `device-apps/loket/build.gradle.kts` (sama)

```bash
cd device-apps && export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle :gate:assembleRelease :loket:assembleRelease
```
Expected: `BUILD SUCCESSFUL`

Verifikasi:
```bash
cd device-apps
$ANDROID_HOME/build-tools/*/aapt2 dump badging gate/build/outputs/apk/release/gate-release.apk | head -3
```
Expected: `versionCode='3'` `versionName='0.3.0'`

#### Task 4.2 — Update panduan

**Files:**
- Modify: `deploy/docs/Panduan-Setup-Device-Loket-Gate.md`
- Modify: `deploy/docs/verify-apk-connectivity.sh` (tambah cek `device/claim`)

Isi panduan baru: alur **Base URL + Kode Terminal + Kode Pairing (8 char, 24 jam)** untuk Gate & Loket.
Hapuspanduan "Kode Gate" & "kode pairing 6 digit 15 menit".

#### Task 4.3 — Repack paket

```bash
cd deploy/dist/staging-apk-client
cp -a Ticketing-Wahana-APK-2026-12-22 Ticketing-Wahana-APK-2026-12-22-BACKUP-$(date +%Y%m%d-%H%M%S)
mv Ticketing-Wahana-APK-2026-12-22 Ticketing-Wahana-APK-2026-12-23
cd Ticketing-Wahana-APK-2026-12-23
cp ../../../../device-apps/gate/build/outputs/apk/release/gate-release.apk APK/
cp ../../../../device-apps/loket/build/outputs/apk/release/loket-release.apk APK/
cp ../../../../deploy/docs/Panduan-Setup-Device-Loket-Gate.md Dokumen/Panduan-Instalasi-APK.md
find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
sha256sum -c SHA256SUMS
```
Expected: semua `OK`

#### Task 4.4 — ⛔ Uji lapangan (BUTUH TABLET — tidak bisa di sesi ini)

| # | Langkah | Expectasi |
|:--|:--|:--|
| 1 | Buka APK Gate → isi Base URL + Kode Terminal + Kode Pairing | "Pairing & Mulai" sukses, tanpa kode gate |
| 2 | Cek `device_credentials` di server | SN device ada, `kode_gate` = mapping yang benar |
| 3 | Scan tiket di Gate | tiket validasi, palang jalan |
| 4 | Buka APK Loket → Base URL + Kode Terminal + Kode Pairing | sukses |
| 5 | Top-up kartu di Loket | HTTP 200, saldo naik |
| 6 | Potong saldo di Loket | HTTP 200, saldo turun, tidak `65488` |
| 7 | Isi "Nama Operator" | top-up/deduct tercatat dengan username asli (bukan "cashier") |
| 8 | `audit_logs` | ada baris `device.pairing.consumed` untuk terminal yang diklaim |

**⚠️ STATUS TABLET: TIDAK TERSEDIA** — langkah 1–8 **belum bisa dijalankan**. Yang bisa dibuktikan
sebelum tablet ada: seluruh otomatis (test backend + test device-apps + build sukses).

**Stop condition Fase 4:** (a) build release sukses, (b) `sha256sum -c` paket OK,
(c) panduan updated. (d) Uji lapangan **TERTUNDA** — bukan "selesai".

---

## 🔒 Batas Bukti

| Yang | Bukti | Cara verifikasi |
|:--|:--|:--|
| Endpoint claim benar & aman | test otomatis | `php artisan test tests/Feature/Device/DeviceClaimTest.php` |
| Auto-number anti-bentrok | test otomatis | `php artisan test tests/Feature/Admin/SetupWizardTest.php` |
| Kode 8 char + 24 jam + backward compat 6 digit | test otomatis | `DevicePairingContractTest` |
| Wizard 4 langkah jalan | test otomatis + manual | `SetupWizardTest` + `php artisan serve` |
| APK kirim payload benar & simpan kredensial | test otomatis | `gradle :shared:testDebugUnitTest --tests "*DeviceClaimTest*"` |
| `username` bukan hardcode | test otomatis | `LoketUsernameTest` |
| Build APK release | build | `gradle :gate:assembleRelease :loket:assembleRelease` |
| **Field baru masuk APK** | parser DEX string pool | `dexdump` — **BUKAN** `strings` ASCII (buta utk MUTF-8 DEX) |
| **QR pairing** | ❌ **di luar scope S1** | perlu library QR + font |
| **Login user (S2)** | ❌ **ditunda** | butuh UI admin + session management |
| **Uji tablet end-to-end** | ❌ **field work** | tablet tidak di tangan Aji |

## 📌 Residual (di luar cakupan — jangan dianggap beres)

| Item | Alasan |
|:--|:--|
| **S2 — login user Loket + plot user→terminal** | D3: menunggu S1 terbukti di lapangan. Butuh UI admin (`admin/user`) + session management |
| **QR pairing** | Perlu library + font + test. S1 pakai kode 8 char yang diketik |
| **Mapping 99 terminal** | Butuh data klien |
| **Uji tablet** | Tablet tidak di tangan Aji |
| **Perpanjangan lisensi server** | Jatuh tempo **28 Des 2026** — 6 hari lagi (di luar cakupan) |
| **Deploy backend ke server klien** | Setelah S1 selesai & teruji ⇒ fase tersendiri (backup → deploy → verifikasi) |
| **`provision-device.php` dihapus** | Tetap sebagai alat pemulihan (D4) — **tidak dihapus** |

---

## 📋 Hasil Eksekusi (terverifikasi — 23 Des 2026)

Semua di bawah **diukur**, bukan asumsi. Command & output nyata ada di riwayat
sesi. ⛔ Item yang **belum** terbukti ditandai eksplisit.

### Commit

| Commit | Task | Isi |
|:--|:--|:--|
| `03a48a7` | plan | Koreksi 3 blok "⚠️ VERIFIKASI" dari pembacaan file (bukan tebakan) |
| `fbe690d` | 1.1 | Pairing code **8 char alfanumerik** + TTL **24 jam**; `redeem()` tetap terima 6 digit (lama) |
| `96869cd` | 1.2 | `DevicePairingException::httpStatus()` + `terminalNotFound()` (404) + `stateConflict()` (409) |
| `7f5c55c` | 1.3 | Endpoint **`POST /dolan/v1/device/claim`** + route + rate limiter + audit |
| `539d506` | 2.1–2.3 | Wizard admin 4 langkah + `AutoNumberService` + link dari Terminal/Wahana |
| `9837a67` | 3.1 | `DeviceClaimApi` + `DeviceClaimClient` (11 test) |
| `547650d` | 3.2–3.3 | Setup screen P-A (Gate & Loket 3 field) + `username` wajib (jejak audit) |
| `2c896a3` | 4.1–4.2 | Versi 0.3.0 + panduan tulis ulang + cek `device/claim` |

### Angka terverifikasi

| Suite | Command | Hasil |
|:--|:--|:--|
| Backend Feature | `php artisan test --testsuite=Feature` | **835 passed (3139 assertions)** — baseline 811, **+24**, 0 gagal |
| Backend Device | `php artisan test tests/Feature/Device` | 72/72 |
| Backend Admin | `php artisan test tests/Feature/Admin` | 55 passed, 1 skipped (fixture tenant-2 belum ada) |
| Device-apps | `gradle test` | **1190 test, 0 fail, 0 err, 0 skip** (shared 430 · gate 124 · loket 142 · bridge 204 · card-reader-vendor 290) |
| `CardReaderPollerTest` (flaky pre-existing) | — | **lulus di run penuh** ini (8/8) |
| Release build | `gradle :gate:assembleRelease :loket:assembleRelease` | **BUILD SUCCESSFUL** (1m 21s) |
| APK metadata | `aapt2 dump badging` | `versionCode='3'` `versionName='0.3.0'` (kedua APK) |
| APK signer | `apksigner verify --print-certs` | `CN=tkl-ecopark-pilot` (kedua APK ⇒ **upgrade in-place aman**) |
| CA | sha256 | identik di **4 lokasi** (APK asset, CA paket, `shared/src/main/assets`, `deploy/windows/tls`) |
| Field baru di APK rilis | parser DEX string pool | `dolan/v1/device/claim`, `terminal_code`, `device_token`, `shared_key_hex`, `kode_gate`, `mid` **ADA** (Gate + Loket); `username`, `operator_name` **ADA** (Loket); `dolan/v1/device/pairing` **masih ada** (backward compat) |
| Paket | `sha256sum -c SHA256SUMS` | **8/8 OK**; APK paket **identik** dengan build output |

### Perbaikan yang ditemukan saat eksekusi (bukan di plan semula)

| Temuan | Perbaikan |
|:--|:--|
| Controller validasi `size:6` hardcoded ⇒ kode 8 char ditolak | regex `^(\d{6}\|[A-Za-z0-9]{8})$` |
| `mappedGateOf()` lempar 600→401; mapping ambigu harus **409** | catch → `stateConflict()` |
| `terminal_code` unik **per merchant**, bukan global | kandidat terminal dicari lintas merchant, di-narrow pairing code milik terminal |
| `terminal_types.code` itu **ANGKA** (Gate=2) ⇒ prefix jadi `2-01` | prefix dari `terminal_types.name` → `GTE-01` |
| Mapping submit 2× ⇒ **HTTP 500** (unique constraint) | `updateOrCreate` + pesan ramah |
| `DevicePairingException` punya `pairingCode` (bukan `reason`) | tambah `httpStatus()` + 2 konstanta/factory **baru**; 3 factory lama **tidak berubah** |

### ⛔ Yang BELUM terbukti

| Item | Alasan |
|:--|:--|
| **Uji tablet end-to-end** | Tablet tidak di tangan Aji. 8 langkah checklist di Task 4.4 belum dijalankan |
| **QR pairing** | Di luar scope S1 (butuh library + font + test) |
| **S2 — login user + plot user→terminal** | Menunggu S1 terbukti di lapangan |
| **Mapping 99 terminal** | Butuh data klien |

### Deploy

Deploy backend ke server klien = **fase tersendiri** (backup → deploy → verifikasi),
bukan bagian Fase 4. Lihat `Plan-Deploy-Backend-Claim-2026-12-23.md`.

---

## 📱 Fase 5 — APK 0.3.1 untuk Operator Non-IT (23 Des 2026, 09:31–09:45 WIB)

Backend claim sudah live ⇒ APK perlu facilitating operator yang **bukan orang IT**.

### 🔧 6 Perubahan APK

| # | Perubahan | Kenapa | Bukti |
|:--|:--|:--|:--|
| 1 | **Alamat Server terisi otomatis** (`https://192.168.2.8/`) | Sumber salah ketik #1 bagi operator dihilangkan | DEX: `Alamat Server` ADA |
| 2 | ⭐ **FIX keyboard Kode Pairing**: `Password` → `Text` | **Bug nyata** — keyboard `Password` di Android sering tanpa tombol huruf ⇒ operator tak bisa mengetik kode 8 karakter | DEX `Hubungkan ke Server` ADA; `KeyboardType.Password` = 0 |
| 3 | Judul layar "Provisioning Device" → **"Setup DEVICE"** | Bahasa operator | DEX ADA |
| 4 | Tombol "Pairing & Mulai" → **"Hubungkan ke Server"** | Tindakan jadi jelas | DEX ADA |
| 5 | **Pesan error per HTTP status** (401/404/409/422/429/5xx) | Tiap kode ⇒ *apa yang terjadi* + *apa yang harus dilakukan*; detail server tetap untuk admin | DEX: `Kode Terminal tidak dikenal server`, `Kode Pairing tidak sesuai format` ADA |
| 6 | **`ErrorEnvelope` terpisah** | Server kirim `errors` sebagai OBJECT; model utama memakainya sebagai LIST ⇒ deserialisasi gagal. DTO khusus + `ignoreUnknownKeys` | 8 test baru |

### 🐛 Dua Bug yang Saya Temukan & Perbaiki Saat Build

| Bug | Akar masalah | Perbaikan |
|:--|:--|:--|
| **Compile error** — `Modifier 'internal' is not applicable inside 'interface'` | Helper `friendlyMessage` tersisip **di dalam `interface DeviceClaimApi`** (`s.index('suspend fun claim(')` menemukan yang pertama, yaitu di interface) | Blok helper dipindah ke level top-level; interface dirapikan |
| **1 test gagal** — `expected:<Kode [pairing salah.]>` | Test lama meng-*assertEquals* pesan mentah server; pesan **sengaja** diperkaya | Test diperbarui (assert `contains`), pesan direstrukturisasi: detail server hanya ditambahkan bila inti pesan belum cover-nya (anti-redundansi) |

### 📊 Verifikasi

| Yang diukur | Hasil |
|:--|:--|
| Test `shared` + `gate` + `loket` | **712 test, 0 failure, 0 error** (446 / 124 / 142) |
| Release build | `BUILD SUCCESSFUL` — Gate 09:41:01, Loket 09:41:16 |
| Versi APK | `versionCode='4'` `versionName='0.3.1'` (kedua APK) |
| Signer | `CN=tkl-ecopark-pilot` — SHA-256 cert `c4993647…` **tetap sama** ⇒ **upgrade in-place aman** (data lisensi & cache tak hilang) |
| CA | `bf4bc311250d76ee` identik di 3 lokasi (paket / APK asset / repo) |
| DEX | Semua string baru ADA di kedua APK |
| Paket | `Ticketing-Wahana-APK-2026-12-23-v0.3.1` — 10 file, `SHA256SUMS` **9/9 OK** |
| APK paket == APK build output | **IDENTIK** (`9a762b92…` gate, `fc494a7f…` loket) |

### 📚 Dokumentasi

| File | Untuk siapa |
|:--|:--|
| `deploy/docs/Panduan-Instalasi-APK-Sederhana.md` + `.html` | ⭐ **Kasir & petugas gerbang** — 3 langkah, tabel "Ada Masalah", tanpa istilah teknis |
| `deploy/docs/Panduan-Setup-Device-Loket-Gate.md` | Tim teknis (referensi) |
| `deploy/docs/README-paket-0.3.1.txt` | Isi paket + ringkasan |
| `deploy/scripts/build-apk-package.sh` | Rakit paket + checksum (1 perintah) |

### ⚠️ Catatan

- `deploy/dist/` **tetap gitignored** — artefak paket tak masuk VCS.
- APK **memuat** perubahan pre-existing `LoketCardCoordinator.kt` (fix bug field "Kartu tidak ditemukan" 65488) karena modul `loket` dikompilasi dari working tree. Perubahan itu **tidak** di-commit (milik sesi lain) — statusnya tetap unstaged.
- Paket versi 0.3.0 (lama) **tidak dihapus** — tetap ada untuk fallback & perbandingan.

---

## 📘 Fase 6 — Panduan Admin Panel (Terminal & Wahana) untuk Non-IT (23 Des 2026)

### 📄 Dokumen

| File | Isi |
|:--|:--|
| `deploy/docs/Panduan-Admin-Setup-Terminal-Wahana.md` | Panduan utama (230 baris) |
| `deploy/docs/Panduan-Admin-Setup-Terminal-Wahana.html` | Versi browser/print |
| `deploy/dist/.../Dokumen/Panduan-Admin-Panel.md` + `.html` | Salinan di dalam paket |

Struktur: 3 istilah dasar → LANGKAH 0 login → **Wizard 4 langkah** (tambah Wahana → tambah Terminal → hubungkan → terbitkan kode pairing) → cara manual → checklist → tabel masalah → catatan keamanan → kontak → lampiran teknis.

### 🔍 Semua Klaim Diverifikasi ke Kode & DB Live (bukan karangan)

| Klaim di panduan | Sumber verifikasi |
|:--|:--|
| Tipe terminal yang tersedia | ⭐ **DB live**: `terminal_types` = EDC(1), Gate(2), POS(4), Kiosk(5), Locker(6), Dashboard(7) — **TIDAK ADA "Loket"** |
| Terminal `LOKET1` | ⭐ **DB live**: `terminal_type_id=3` — **tidak ada di `terminal_types`** (type 3 kosong) |
| Terminal `01` | DB live: type=2 (Gate), aktif |
| Prefix kode otomatis | `AutoNumberService::terminalCodePrefix()` — GATE→`GTE`, KIOSK→`KSK`, LOCKER→`LCK`, DASHBOARD→`DSH`, EDC→`EDC`, POS→`POS`; format `<PREFIX>-<2 digit>` |
| Dropdown "Tipe" | `AdminSetupWizardController` & blade: `TerminalType::query()->orderBy('id')->get()` |
| ⭐ **Gate hanya boleh 1 wahana** | `AdminTerminalController::storeGateSector()` — aturan R2, pesan "Terminal tipe Gate hanya boleh dipetakan ke SATU wahana" |
| Form pemetaan hanya untuk tipe Gate | `terminal.blade.php`: `@if (strtolower($terminal->terminalType?->name ?? '') === 'gate')` |
| Wizard Steps 1–4 & nama field | `setup-wizard.blade.php` — teks UI dibaca langsung |
| Tombol "Kode pairing device" | `terminal.blade.php` baris 50 |
| "Kode ini tidak bisa dilihat lagi… hanya hash-nya" | `terminal.blade.php` + `Hash::make` |
| Route & permission | `routes/web.php` — `/admin/setup` (master.terminal/gate/sector, salah satu) · `/admin/terminal` (master.terminal) · `/admin/wahana` (master.sector) |
| Pesan lisensi persis | `EnsureLicenseIsActive::messageFor()` — Expired / Locked / Invalid |
| Pairing 8 char · 24 jam · sekali pakai · hash-only | `DevicePairingService` |
| Claim: mapping ambigu ⇒ 409 | `DevicePairingService::claim()` — sudah dibuktikan live (9/9 uji) |

### 🚨 Dua Temuan yang Perlu Diketahui Aji

1. **Tipe "Loket" tidak ada** di `terminal_types` (live). Dropdown Tipe tak punya "Loket".
   - consequence untuk admin: untuk alat kasir/loket pilih **Kiosk** atau **POS** — panduan sudah menjelaskan ini.
   - consequence teknis: terminal `LOKET1` menunjuk `terminal_type_id=3` yang **tidak ada** ⇒ kalau admin
     menyimpan ulang baris itu, validasi `exists:terminal_types,id` **menolak**.
   - ⭐ **Usulan perbaikan (perlu persetujuan Aji — ini menyentuh data produksi):**
     `INSERT INTO terminal_types (code, name) VALUES (3, 'Loket')` — code 3 sengaja dilompati
     seeder (`EDC=1, Gate=2, POS=4, …`), jadi ini melengkapi wire contract tanpa bentrok.
     Setelah itu `LOKET1` jadi valid & dropdown punya "Loket" (prefix otomatis `LOK-xx`).
2. **Gateway hanya boleh 1 wahana.** Wizard `storeMapping` **tidak** menegakkan aturan ini
   (hanya `AdminTerminalController` yang menegakkannya) ⇒ admin bisa memetakan 1 Gate ke 2 wahana
   ⇒ tablet lalu ditolak saat setup dengan "Kode Terminal belum siap dipakai" (409 mapping ambigu).
   Panduan sudah memberi peringatan eksplisit di Langkah 3.

### 📦 Paket

`Ticketing-Wahana-APK-2026-12-23-v0.3.1` ⇒ **12 file** · `SHA256SUMS` **11/11 OK**
(APK 2 + CA 1 + Dokumen 5 + Tool-Server 2 + README + SHA256SUMS)

---

## 🧩 Fase 7 — Opsi B: Tipe "Loket" (23 Des 2026) — LIVE di server

### 🎯 Masalah yang Dissembunyikan

Ternyata `terminal_types.id` **≠** `terminal_types.code` (id = PK auto-increment, code = wire contract).
`LOKET1.terminal_type_id = 3` ⇒ baris id=3 ⇒ **code 4 = POS**. Jadi LOKET1 **memang bertipe POS**, bukan referensi rusak.

Konsekuensi (semua terverifikasi ke kode + DB live):

| Fakta | Bukti |
|:--|:--|
| Kode pairing **hanya** untuk Gate | `AdminTerminalController::pairingCode()` → `isGateTerminal()` + `DevicePairingService::issue()` → `where('code','2')` ⇒ **2 lapis penolak** |
| POS/Kiosk/EDC/Locker/Dashboard **tidak bisa** dapat kode pairing |stonya karena `isGateTerminal()` hanya true utk name `gate` / code `2` |
| LOKET1 dibuat **tanpa** pairing code | ⭐ DB live: **5 pairing code semuanya milik terminal `01` (Gate)**, LOKET1 = **0**. Credential LOKET1 dibuat 21 Des 18:50 (1j37m sebelum pairing Gate pertama) ⇒ via `provision-device.php --type=POS` yang bypass pairing |
| `type` ke device **tak berpengaruh** | device hanya menyimpannya di DB lokal (`SyncManager`) — tak pernah bercabang |

### 🛠️ Perubahan (7 file backend + 1 perubahan DB)

| File | Perubahan |
|:--|:--|
| `app/Models/TerminalType.php` | + `CODE_GATE='2'`, `CODE_LOKET='3'`, + `isGateOrLoket(?name, ?code): bool` |
| `app/Services/Device/DevicePairingService.php` | `issue()` ⇒ **Gate ATAU Loket**; pesan ⇒ *"Pairing hanya untuk terminal bertipe Gate atau Loket."* |
| `app/Http/Controllers/Admin/AdminTerminalController.php` | `isGateTerminal()` ⇒ `isGateOrLoket()`; guard pairing-code & aturan 1-wahana ikut Loket; pesan di-update |
| `resources/views/admin/terminal.blade.php` | Tombol "Kode pairing" tampil untuk **Gate atau Loket** |
| `app/Services/Master/AutoNumberService.php` | prefix `LOKET → LOK` (⇒ kode terminal kasir `LOK-01`) |
| `database/seeders/ReferenceDataSeeder.php` | + `'3' => 'Loket'` (slot code 3 yang memang dilompati seeder) |
| `deploy/windows/provision-device.php` | + `--type LOKET` |

**Perubahan DB (live, 1 transaksi):**
```sql
INSERT INTO terminal_types (code, name) SELECT '3','Loket' WHERE NOT EXISTS (...);
UPDATE terminals SET terminal_type_id = (SELECT id FROM terminal_types WHERE code='3')
WHERE terminal_code='LOKET1' AND terminal_type_id <> (...);
```
⇒ `terminal_types` id=7 code=3 "Loket" · `LOKET1` → tipe Loket · `01` tetap Gate · mapping LOKET1 tetap **1**.
**`terminal_code` tidak berubah** ⇒ tablet tak perlu provisioning ulang.

### 🧪 Verifikasi

| Yang diukur | Hasil |
|:--|:--|
| Test Feature (full) | **837 passed, 1 skipped, 0 failure** (baseline 835 ⇒ +2 test baru) |
| Test baru | `DevicePairingServiceTest::…terminal bertipe loket` ✅ · `AdminDevicePairingTest::…terminal loket` ✅ · POS **tetap ditolak** ✅ |
| Deploy | 7/7 file · `php -l` 7/7 · **SHA live == repo 7/7** · `optimize:clear` ✅ |
| Uji live (in-process, `ROLLBACK`) | LOKET1 (tipe Loket) ⇒ **kode pairing terbit**, 8 karakter alfanumerik, `kode_gate=2` dari mapping, **plaintext tidak disimpan** (hash saja), berlaku 24 jam ✅ |
| POS live | ditolak: *"Kode pairing hanya untuk terminal bertipe Gate atau Loket."* + 0 kode terbit ✅ |
| Residue | pairing LOKET1 **0** · terminal probe **0** · total pairing **5 = 5** (sebelum) · audit LOKET1 **16 = 16** (sebelum) · audit probe **0** ✅ |
| Health eksternal | `/api/health` **200** · `/login` **200** · `/admin/terminal` & `/admin/setup` **302** (login, auth-protected) ✅ |
| Backup | `D:\Aplikasi\Ticketing\backup\deploy-20261223-loket-type` — 7 file + `pg_dump` 227.244 B + `rollback-manifest.txt` 928 B |

### 🐛 Dua Jebakan Selama Eksekusi

1. **`Set-Content -Value @(...)+$manifest`** ⇒ PS 4.0 error *"A positional parameter cannot be found that accepts argument '+'"* — array + array tak bisa digabung langsung. Fix: `New-Object System.Collections.ArrayList` + `[void]$mf.Add(...)`.
2. **Path relatif keliru** — project root = `D:\Aplikasi\Ticketing\app`, dan kode Laravel ada di `app\app\` (standar Laravel). Jadi `app\Models\...` **benar**; yang keliru hanya `provision-device.php` (ada di project root, bukan `app\`).

### 📚 Panduan Diperbaiki

`Panduan-Admin-Setup-Terminal-Wahana.md` (235 baris) — versi lama **salah** ("pilih Kiosk/POS untuk kasir"karena membuat tablet kasir tak bisa setup. Sekarang: **pilih tipe "Loket"**, + peringatan eksplisit "Jangan pilih POS untuk kasir", + `LOK-xx`, + baris tabel masalah untuk tombol pairing yang tak muncul. HTML & paket di-refresh (**12 file**, `SHA256SUMS` **11/11 OK**).
