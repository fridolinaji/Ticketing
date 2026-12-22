# Design Doc — Penyederhanaan Setup & Provisioning Gate & Loket

**Status:** ✅ **DISETUJUI Aji 22 Des 2026** · plan implementasi: `docs/superpowers/plans/2026-12-22-sederhanakan-setup-provisioning-gate-loket.md`
**Tanggal:** 22 Des 2026
**Milik:** Hermes · **Untuk:** Aji (klien eksternal: TamanWahana)
**Konteks:** `Diskusi-Provisioning-User-Account-2026-12-22.md` (catatan brainstorming)

> ✅ **Disetujui Aji 22 Des 2026.** Keputusan D1–D5 sudah ditutup (lihat tabel §9). Plan implementasi:
> `docs/superpowers/plans/2026-12-22-sederhanakan-setup-provisioning-gate-loket.md`
> (mirror vault: `Plan-Sederhanakan-Setup-Provisioning-2026-12-22.md`)
> ⚠️ **Belum ada kode produk yang ditulis** — status implementasi ada di plan.
> Semua klaim di bawah sudah diverifikasi terhadap kode (path:line dicantumkan).

---

## 1. Intent — kenapa perubahan ini

### 1.1 Permintaan klien (verbatim)
> "Setup provisioning di APK Gate & Loket sekarang itu terlalu rumit dan makan waktu … untuk setup dan
> loginnya cukup pakai base URL aja dan untuk provisioningnya pakai akun user."

### 1.2 Keputusan Aji (22 Des 2026)
> "Untuk gate aku putuskan ikut reimasiku saja yaitu **P-A**."

### 1.3 Target akhir (ringkas)
1. **Tidak ada script luar** untuk setup device — provisioning lewat interaksi APK ↔ server.
2. **Setup terminal/wahana/gate disederhanakan** — manusia tidak lagi memilih nomor (kode gate, kode terminal).
3. **Jejak audit top-up/deduct menunjuk orang** (`username` tidak lagi hardcode `"cashier"`).

### 1.4 Non-goal (anti-goal)
- ❌ **Tidak** mengganti `device.auth` / `vendor.device` (lapisan keamanan runtime yang sudah bekerja).
- ❌ **Tidak** menghapus `device_token` dari Gate — Gate tetap wajib punya credential.
- ❌ **Tidak** redesign seluruh admin panel — hanya halaman yang terkait setup.
- ❌ **Tidak** menyentuh endpoint prepaid (`api/v1/*`) dalam scope dokumen ini.

---

## 2. Kondisi sekarang (terverifikasi)

### 2.1 Perjalanan setup admin — 4 langkah, 2 halaman, 1 script

```
[1] /admin/wahana    → products + product_sectors
      form: product_code, product_name, product_type, price, kode_gate,
            sector_name, quota_number, duration_minutes, rental_deposit, aktif
      ⚠️ kode_gate = NOMOR PILIHAN MANUAL (default 1)

[2] /admin/terminal  → terminals
      form: terminal_code, name, terminal_type_id, bank_mid, bank_tid, aktif, online
      ⚠️ terminal_code = KODE PILIHAN MANUAL

[3] /admin/terminal  → form "Mapping gerbang → wahana" → gate_sectors
      form: product_sector_id, quota_number

[4] provision-device.php (CLI di server)  ATAU  /admin/terminal → "Kode pairing" (6 digit, 15 menit)
```

Bukti:
- `AdminWahanaController::store()` — validasi `kode_gate` + `Rule::unique('product_sectors','kode_gate')`
- `AdminTerminalController::store()` — `terminal_code` unique, diisi manual
- `AdminTerminalController::storeGateSector()` — buat `gate_sectors`
- `AdminTerminalController::pairingCode()` — flash `"berlaku 15 menit, sekali pakai"`

### 2.2 Perjalanan setup operator

| Client | Field yang diisi | Sumber |
|:--|:--|:--|
| **Gate** | Base URL, Kode Gate, Kode Pairing (6 digit) | `DevicePairingSetupScreen.kt` |
| **Loket** | Base URL, Merchant ID, Kode Terminal, Device Token, SN, Shared Key (hex 48), Device ID | `LegacyDeviceSetupScreen` (`DeviceSetupScreen.kt`) |

### 2.3 Kenapa `provision-device.php` dipakai

Skrip itu membuat terminal + credential + device token + shared key, lalu **mencetak** token &
shared key **di console server** (`provision-device.php:164` `out('Device Token : '.$token)`).
Operator lalu **paste manual** ke tablet. Persis kebalikan dari "interaksi APK ↔ server".

### 2.4 Inventaris infrastruktur yang SUDAH ADA

| Aset | Status | Bukti |
|:--|:--|:--|
| `users` (`username`, `password_hash`, `merchant_id`, `outlet_id`, `role_id`, `is_active`) | ✅ ada | `User` model fillable |
| `roles` (SuperAdmin, Operator, Finance, Outlet) + `permissions` + `role_permissions` | ✅ ada | DB |
| `terminal_users` (user_id ↔ terminal_id ↔ outlet_id) | ✅ schema ada, **kosong** | DB |
| `user_sessions` (`refresh_token_hash`, `device_id`, `imei`, `expires_at`, `revoked_at`) | ✅ ada, **belum dipakai** | DB |
| `user_outlets` | ✅ ada | DB |
| Login web `AuthController` (`Auth::attempt`, bcrypt) + `throttle:login` (5/mnt per username+IP) | ✅ ada | `routes/web.php:22-26`, `AppServiceProvider` |
| `RequirePermission` middleware | ✅ ada | `app/Http/Middleware/` |
| `device_pairing_codes` + `device_credentials` | ✅ ada (mekanisme sekarang) | DB |
| `RateLimiter::for('pairing')` 5/mnt/IP | ✅ ada | `AppServiceProvider` |

### 2.5 Temuan yang membentuk desain

| # | Temuan | Bukti |
|:--|:--|:--|
| **F1** | **`username` hardcode `"cashier"`** di Loket ⇒ **belum ada identitas operator**. | `LoketViewModel.kt:40` |
| **F2** | `AuthenticateVendorDevice` **hanya cek `username` tidak kosong** — tidak cek tabel `users`. | `AuthenticateVendorDevice.php:88-91` |
| **F3** | **Gate WAJIB punya device token** — semua endpoint Gate di `middleware(['device.auth','throttle:device'])`. | `routes/gate.php:34-56` |
| **F4** | `AuthenticateDevice` balas 401 `device_token_required` bila `gate.require_device_token=true`. | `AuthenticateDevice.php:53-68`, `config/gate.php:17` |
| **F5** | Device **tidak mengirim `terminal`** saat runtime — `resolveToken()` hanya baca header `X-Device-Token` / body `debug_token`. `terminal_code` diambil dari **credential** hasil pairing. | `AuthenticateDevice.php:33-36, 275-295` |
| **F6** | `kode_gate` **sudah bisa auto-resolve** server: `gateCodeOf()` return null bila 1 terminal → >1 gate (fail-closed). | `AdminTerminalController.php:320-338` |
| **F7** | `redeem()` sudah **fail-closed** kalau mapping terminal→gate berubah sejak kode diterbitkan. | `DevicePairingService.php` (mappedGate !== kodeGate ⇒ throw) |
| **F8** | APK sudah bisa menyimpan hasil pairing lengkap: `toDeviceSettings()` isi `baseUrl, mid, tid, deviceToken, sn, sharedKeyHex`. | `DevicePairingApi.kt:161-171` |
| **F9** | Tipe terminal sudah jelas: `1=EDC, 2=Gate, 4=POS, 5=Kiosk, 6=Locker, 7=Dashboard`. | DB `terminal_types` |
| **F10** | `isGateTerminal()` = tipe `Gate` **atau** `code='2'`. | `AdminTerminalController.php:366-375` |
| **F11** | `device_pairing_codes` **sudah punya** `expires_at`, `consumed_at`, `consumed_by_sn` ⇒ pairing code 8 char/24 jam **tidak butuh kolom baru**. | migration `2026_12_17_000003` baris 39-41 |
| **F12** | TTL pairing code = `self::TTL_MINUTES` (kode 6 digit, `random_int(100000,999999)`) ⇒ tinggal diubah konstanta & formatnya. | `DevicePairingService.php:115,117` |
| **F13** | `terminal_types` berasal dari migration awal (bukan tabel reference terpisah) ⇒ tipe baru butuh migration. | `0001_01_01_000003_create_terminal.php:25` |

**F5 adalah kunci P-A:** kalau `terminal_code` device **sudah** tersimpan di credential hasil pairing,
maka device **tidak perlu** mengirim `terminal` di setiap request. Cukup 1x saat pairing.

---

## 3. Pendekatan yang dipertimbangkan

### 3.1 Opsi provisioning Gate

| Opsi | Yang diketik operator | Rahasia | Trade-off |
|:--|:--|:--|:--|
| **P-A ⭐ (DIPILIH)** | Base URL + **Kode Terminal** | kode terminal (sudah ada di server, **tanpa plot SN**) | Operator ngetik 1 field tambahan; **tidak perlu plot SN per perangkat** |
| **P-B** | Base URL saja | SN device yang sudah di-plot admin | Paling sesuai kalimat klien, tapi admin wajib plot SN tiap gerbang |
| **P-C** | Base URL + Kode Terminal + Kode Pairing | 6 digit ephemeral | Paling aman, tapi **tidak** menghilangkan rasa "makan waktu" |

**P-A dipilih** atas instruksi Aji. Alasan teknis: `terminal_code` **sudah menjadi identitas** device
di sisi server (F5) — jadi ia bisa dipakai sebagai "rahasia" tanpa menambah tabel, tanpa plot manual,
tanpa mengubah runtime auth.

### 3.2 Opsi penyederhanaan setup admin

| Opsi | Cakupan | Trade-off |
|:--|:--|:--|
| **W1 — Wizard** ⭐ | 1 wizard 4 langkah menggantikan 3 form terpisah; `kode_gate` & `terminal_code` **auto**; halaman lama tetap ada | Perlu halaman baru; perlu auto-number yang aman |
| **W2 — Perbaikan per halaman** | Tiap form disederhanakan sendiri (hapus field, auto-number) | Lebih kecil scope, tapi admin masih bolak-balik 2 halaman |
| **W3 — Redesign penuh admin** | Ganti seluruh panel | Terlalu besar, di luar scope |

**W1 dipilih**: keluhan Aji ("aku sendiri pun bingung") berakar dari **lompat antar halaman + nomor
manual**, bukan dari isi form per se. W2 tidak menghapus lompatan.

### 3.3 Opsi pemecahan scope (stream)

| Stream | Isi | Risiko auth | Nilai |
|:--|:--|:--|:--|
| **S1** ⭐ | ARAH 3 (Loket → layar modern) + ARAH 1/W1 (wizard admin) + QR pairing | **tidak ada** | Menghilangkan 4 dari 7 field, menghapus sumber kebingungan, menghapus script dari jalur utama |
| **S2** | Login user Loket + plot user→terminal + `username` jadi identitas asli | **sedang** (tambah auth, tidak ganti) | Jejak audit per orang |

**S1 = lebih dulu.** Alasannya: S1 menghapus **script luar dari jalur utama** tanpa menyentuh auth sama
sekali. S2 (login user) adalah permintaan klien yang sah, tapi tidak perlu **menunggu** untuk
menghilangkan rasa "makan waktu".

---

## 4. Desain — bagian yang dipilih

### 4.1 P-A: Provisioning Gate via Kode Terminal

#### Alur
```
OPERATOR (tablet)                          SERVER
─────────────────                          ──────
1. buka APK
2. ketik Base URL
3. ketik Kode Terminal  ─────POST /dolan/v1/device/claim──►  validasi:
   (mis. "GTE-01")                                        · terminal ada & aktif
                                                          · merchant cocok
                                                          · tipe = Gate
                                                          · 1 mapping gate (F6)
                                                          · device belum punya
                                                            credential, atau credential
                                                            lama di-ROTATE (SN berubah)
                                    ◄──── 200 ──────────  device_token + shared_key_hex
                                                        + terminal_code + kode_gate + sn
4. simpan di APK (F8)  →  app jalan, tidak perlu kode pairing 6 digit
```

#### Kenapa ini aman (tidak ada pendaftaran device palsu)
- **Kode Terminal adalah rahasia** yang sudah ada di server. Tanpa itu, device tidak bisa dikaitkan
  ke terminal ⇒ `device_credentials` tidak terbentuk ⇒ semua endpoint Gate 401 (F3/F4).
- `throttle` pada endpoint baru: **5/menit per (IP + kode_terminal)** — mengikuti `throttle:pairing`
  yang sudah ada, dan lebih ketat per-terminal.
- **Fail-closed**: kalau 1 terminal punya >1 mapping gate ⇒ tolak (F6). Kalau mapping berubah
  sesudah device terpasang ⇒ device **tidak** diam-diam pindah wahana; `gate/sync` akan mengembalikan
  mapping baru dan mismatch ketahuan (F7).
- **Anti-claim massal**: endpoint menolak kalau terminal sudah punya credential **aktif** dengan SN
  berbeda, kecuali memakai **token rotasi** yang eksplisit (pola yang sudah dipakai `provision-device.php`).
  ⇒ tablet hilang ≠ ada orang bebas take-over; perlu tindakan admin.

#### Yang TIDAK berubah
- `device.auth` tetap. `vendor.device` tetap. `device_token` tetap. Tidak ada downgrade keamanan.

#### Kontrak endpoint baru
```
POST /dolan/v1/device/claim
Headers: Content-Type: application/json, Accept: application/json
Body   : { "terminal_code": "GTE-01", "sn": "ANDROID-xxxx" }
        + opsional: { "rotate": true }  (hanya boleh dengan token admin, bukan dari tablet)
Respon 200: { terminal_code, device_token, shared_key_hex, sn, kode_gate, mid }
Respon 422/401/409: JSON dengan pesan jelas (bukan 302 — pelajaran dari Fase 3)
```
- **Route baru**, bukan mengubah `/dolan/v1/device/pairing` ⇒ pairing lama tetap utuh & bisa dimatikan
  bertahap.
- `POST /dolan/v1/device/pairing` **tetap ada** (dipakai device lama di lapangan).

### 4.2 W1: Wizard Setup Admin

```
Langkah 1 — Tambah Wahana
  form: nama, tipe, harga, durasi, kuota, [aktif]
  kode_gate  = OTOMATIS (server ambil nomor berikutnya yang free)
  sektor     = otomatis (1 sektor default per wahana)

Langkah 2 — Tambah Terminal
  form: nama, tipe terminal, [aktif], [online]
  terminal_code = OTOMATIS, pola: GTE-01 (Gate) / LKT-01 (POS) / KSR-01 (Kiosk)
  bank_mid / bank_tid = opsional, disembunyikan di balik "Detail lanjutan"

Langkah 3 — Hubungkan Gerbang
  pilih Terminal (dropdown, menampilkan kode+nama) + pilih Wahana (dropdown, nama + kode_gate)
  quota_number per mapping

Langkah 4 — Siapkan Device
  tombol "Kode Gerbang"  → QR (berisi terminal_code + base_url) + kode pendek untuk diketik
  berlaku 24 JAM (bukan 15 menit), bisa di-revoke
  tombol "Kode Pairing" (lama) tetap ada untuk device yang butuh
```

⭐ **Kode Pairing 8 karakter — tidak butuh migrasi.** `device_pairing_codes` sudah punya
`expires_at` + `consumed_at` (F11), jadi yang berubah hanya:
- `DevicePairingService::issue()` — format kode dari 6 digit (`random_int(100000,999999)`)
  → 8 karakter alfanumerik, dan `TTL_MINUTES` 15 → **1440** (24 jam).
- `redeem()` — regex `^\d{6}$` → `^[A-Za-z0-9]{8}$`.
- Alfanumerik (bukan simbol) supaya **aman disalin/diketik** & aman di QR — pelajaran dari Fase 3
  (token `Str::password` alphanumeric, validasi 422 JSON).

⚠️ **Kode 6 digit lama tetap bisa dipakai** — jangan diubah algoritme redeem secara destruktif;
 pakai cabang format (6 digit atau 8 karakter) supaya device lama di lapangan tidak mati.

**Auto-number harus aman** (anti tabrakan & anti tebak):
- `terminal_code` & `kode_gate` **dihasilkan server**, tidak pernah dari input user pada wizard.
- Pola kode terminal: prefix per tipe + nomor urut 2 digit, **dicek ulang** (`unique`) dalam transaksi.
- Kode pairing untuk langkah 4: **8 karakter** (bukan 6) + berlaku 24 jam ⇒ brute force jauh lebih
  mahal, dan tidak perlu admin & operator hadir bersamaan (operator bisa pairing kapan saja selama masa berlaku).

### 4.3 S1: Loket memakai alur modern

- `LegacyDeviceSetupScreen` (7 field) **diganti** alur modern.
- Field yang hilang: Merchant ID (dari server), Device Token, SN, Shared Key (semua dari server),
  Device ID (dari device).
- Field yang tersisa: **Base URL + username + password** (S2) **atau** Base URL + kode terminal (S1).
  ⇒ **S1 memakai Base URL + Kode Terminal** — sama persis dengan Gate P-A.
- `username` tidak lagi hardcode: diisi operator di layar, **divalidasi server** (bukan cuma non-kosong).

### 4.4 Alur yang dihasilkan (setelah S1+S2)

```
ADMIN (browser, wizard)                 OPERATOR (tablet)
─────────────────────────                ─────────────────
Wahana  → auto kode_gate                Gate : Base URL + Kode Terminal
Terminal → auto kode                            (server balas token+shared key)
Hubungkan → pilih2 dropdown
Kode Gerbang → QR / kode 8 char
                                        Loket: Base URL + username + password
                                                (server balas token+shared key + sesi)
```

**`provision-device.php` tidak lagi dipakai** untuk jalur setup normal.
Tetap tersedia sebagai **alat pemulihan** (mis. device hilang & admin perlu reset credential) —
dan itu memang rightful-nya sebagai tool operasional, bukan jalur setup utama.

---

## 5. Kontrak & batasan yang harus dijaga

| Batasan | Cara menjaganya |
|:--|:--|
| Tidak ada pendaftaran device palsu | Kode Terminal = rahasia; throttle 5/mnt per (IP+terminal); tolak claim ke terminal yang sudah terikat SN lain tanpa rotasi eksplisit |
| `device.auth`/`vendor.device` tetap utuh | Tidak ada perubahan pada middleware & route prepaid |
| Device tidak menyimpan password | Password hanya untuk **1x tukar token**; device menyimpan `device_token` yang bisa di-revoke |
| `username` benar-benar identitas | Validasi ke tabel `users` + cek `terminal_users` (S2) — bukan hanya non-kosong (F2) |
| Tenant isolation | Semua query device/terminal/wahana dibatasi `merchant_id` dari user yang login |
| Password hashing | `password_hash()`/`Hash::make` (bcrypt) — tidak pernah plaintext |
| HTTPS | Tidak berubah — QR/kode/base URL lewat HTTPS; CA internal tetap bundled di APK |
| Tidak ada data uji di produksi | Uji provisioning pakai DB `ticketing_test` + transaksi rollback |

---

## 6. Yang TIDAK termasuk scope ini

| Item | Alasan |
|:--|:--|
| Mengganti `device.auth` dengan auth user runtime | Lapisan ini sudah bekerja; diganti = risiko tanpa perlu |
| Redesign seluruh admin panel | Di luar kebutuhan; hanya halaman setup yang disentuh |
| Mapping 99 terminal | Butuh data klien; bukan pekerjaan kode |
| Uji tablet | Tablet tidak di tangan Aji — jadi ada **plan uji manual** terpisah |
| Perpanjangan lisensi server | Terpisah; jatuh tempo 28 Des 2026 |

---

## 7. Rencana pengujian (ringkas — detail di plan)

| Level | Cakupan |
|:--|:--|
| Feature test backend | `device/claim`: valid, terminal tak ada, terminal non-Gate, mapping ambigu, claim ke terminal terikat, throttle, rotasi |
| Feature test | Wizard: auto-number unik, mapping dropdown, kode pairing 8 char/24 jam |
| Unit test device-app | Payload `device/claim` (body + header),simpan kredensial, error handling 401/409/422 |
| Regresi | `device.auth` suite, prepaid suite, device suite yang ada — semua tetap hijau |
| Manual |UALITY: scanner Gate & Loket, pairing, scan tiket, top-up, deduct — **menunggu tablet** |

---

## 8. Risiko & mitigasi

| Risiko | Dampak | Mitigasi |
|:--|:--|:--|
| Kode Terminal jadi "rahasia" ⇒ bisa ditebak (`GTE-01`) | Device palsu bisa claim terminal | `terminal_code` **tidak** cukup jadi rahasia ⇒ tambahkan **kode pairing 8 char** di langkah 4 (wizard) yang wajib dipakai saat claim. **Keputusan final: claim = Kode Terminal + Kode Pairing (8 char, 24 jam).** |
| Auto-number bentrok | Gagal saat create | Generate dalam transaksi + retry + `unique` check |
| 99 terminal belum dipetakan | Terminal tak bisa dipakai | Wizard + laporan "terminal belum dipetakan" |
| Tablet tidak tersedia untuk uji | Tidak bisa Buktikan end-to-end | Plan uji manual terpisah + test otomatis menyeluruh |

> ⭐ **Catatan penting**: tabel risiko di atas menunjukkan **P-A murni (Kode Terminal saja) masih
> menyisakan celah tebak**, karena pola `GTE-01` sangat mudah diprediksi. Karena itu desain final
> menambahkan **Kode Pairing 8 karakter berumur 24 jam** yang diterbitkan wizard — operator tetap
> **tidak perlu menunggu admin** (tidak harus cocok dalam 15 menit), tapi **device palsu tidak bisa
> claim terminal orang lain**. Yang hilang adalah **script luar** + **paste manual 7 field** +
> **kode pairing 6 digit berjangka waktu 15 menit** — bukan semua kontrol keamanan.

---

## 9. Keputusan yang perlu Aji setujui

| # | Keputusan | Usul Hermes |
|:--|:--|:--|
| D1 | Sub-opsi provisioning Gate | **P-A** (sudah diputuskan Aji) + Kode Pairing 8 char/24 jam |
| D2 | Bentuk penyederhanaan admin | **W1 Wizard** |
| D3 | Urutan pengerjaan | **S1 dulu** (Loket modern + wizard + QR/kode), **S2 menyusul** (login user + plot user→terminal) |
| D4 | Nasib `provision-device.php` | Tetap sebagai **alat pemulihan**, bukan jalur setup utama |
| D5 | `username` di Loket | S2: username asli terautentikasi; S1 sementara: diisi operator & divalidasi ke `users` |

**Kalau Aji setuju semua**, langkah berikutnya = tulis plan implementasi (task kecil-kecil + TDD),
simpan di `docs/superpowers/plans/2026-12-22-…md`, mirror ke Obsidian, **baru** eksekusi.

---

## 10. Lampiran — bukti (path:line)

| Klaim | Bukti |
|:--|:--|
| `kode_gate` diisi manual, default 1 | `backend/resources/views/admin/wahana.blade.php:179` · `AdminWahanaController.php:68` |
| `terminal_code` diisi manual | `AdminTerminalController.php:114` · `resources/views/admin/terminal.blade.php` |
| Kode pairing 6 digit, 15 menit, sekali pakai | `AdminTerminalController.php:257-312` · `DevicePairingService::issue()` |
| Gate wajib device token | `routes/gate.php:34-56` · `AuthenticateDevice.php:53-68` · `config/gate.php:17` |
| Device tidak kirim `terminal` saat runtime | `AuthenticateDevice.php:275-295` (`resolveToken`) |
| `kode_gate` auto-resolve + fail-closed | `AdminTerminalController.php:320-338` (`gateCodeOf`) |
| `username` hardcode `"cashier"` | `device-apps/loket/.../LoketViewModel.kt:40` |
| `vendor.device` hanya cek non-kosong | `backend/app/Http/Middleware/AuthenticateVendorDevice.php:88-91` |
| APK bisa simpan hasil pairing | `device-apps/shared/.../DevicePairingApi.kt:161-171` · `DeviceConfig.kt:26-56` |
| `terminal_users` & `user_sessions` ada tapi kosong | DB `information_schema` |
| Login web + throttle | `routes/web.php:22-26` · `AppServiceProvider` `RateLimiter::for('login')` |
| Tipe terminal | DB `terminal_types`: 1 EDC, 2 Gate, 4 POS, 5 Kiosk, 6 Locker, 7 Dashboard |
| Script mencetak token di console | `deploy/windows/provision-device.php:164` |
