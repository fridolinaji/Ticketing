# Plan — Provisioning Gerbang Sederhana (Opsi A: Base URL + Kode Gate + Kode Pairing)

**Tanggal:** 2026-12-17
**Status:** DISETUJUI — Fase 0–5 selesai; Fase 6: backend 754/2868, JS 66/66, E2E 15/15 lulus dan DB live identik; review independen + regresi perangkat/build APK dari snapshot bersih masih berjalan
**Catatan koreksi (hasil verifikasi kode, 17 Des 2026):** `DolanResponse::RC_OK = 200`
(bukan 0) ⇒ device hanya parse body bila HTTP 200 dan `response.code = 200`.
`Str::password(40)` tersedia (`Illuminate\Support\Str::password`) dan sudah dipakai
di `ReferenceDataSeeder`. `throttle:device` = 120/menit per terminal ⇒ **terlalu longgar
untuk pairing** ⇒ limiter baru `throttle:pairing` (5/menit per IP) sudah ditambahkan.
**Repo:** `/home/hype_amd/workspace/ticketing-wahana` · branch `main`
**Mirror plan:** `docs/superpowers/plans/2026-12-17-provisioning-gerbang-sederhana.md`

---

## 💡 Konsep

Gerbang saat ini minta **7 field** yang diketik teknisi manual (`baseUrl`, `mid`, `tid`,
`deviceToken` 40 char, `sn`, `sharedKeyHex` 48 hex, `deviceId`). Itu sumber kesalahan
terbesar saat pemasangan di lapangan: 88 karakter hex diketik manual + token 40 karakter.

**Opsi A** mengganti 7 field itu dengan **3 field**:

| Field | Siapa isi | Kapan |
|:--|:--|:--|
| `Base URL server` | Teknisi | Sekali |
| `Kode Gate` | Teknisi (dari panel admin) | Sekali |
| `Kode Pairing` (6 digit) | Admin terbitkan di panel | Sekali, berlaku 15 menit |

Server lalu **kirim otomatis** 5 nilai yang sebelumnya diketik manual/diperoleh dari setup:
`mid` · `terminal_code` (maps ke `tid`) · `device token` · `shared key` · `sn`.

⭐ **Yang TIDAK boleh hilang: device token.** Tanpa token, `device.auth` middleware tidak
bisa memastikan request berasal dari gerbang yang terdaftar ⇒ siapa pun yang tahu
`baseUrl` + `kode_gate` bisa meniru gerbang dan memotong saldo palsu. Kode pairing
menggantikan "token diketik manual", bukan "token ada".

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Field yang diketik teknisi | 7 field (88 char hex + 40 char token) | **3 field** (URL + angka + 6 digit) |
| `deviceToken` | diketik manual dari `.env` | **dikirim server** saat pairing |
| `sharedKeyHex` | diketik manual dari `artisan` | **dikirim server** saat pairing |
| `tid` | diketik manual | `terminal_code` dari terminal yang terikat pada kode pairing |
| `mid` | diketik manual | merchant code dikirim otomatis lewat response pairing |
| `sn` | Android ID dikirim device | disimpan dan dikirim kembali saat pairing |
| Otorisasi device | token statis (selalu aktif) | token + **pairing window 15 menit, sekali pakai** |
| Pairing code | — | **6 digit**, 15 menit, sekali pakai, hancur setelah dipakai |
| Alur admin | `php artisan gate:device-key export` (terminal) | **Tombol "Terbitkan Kode Pairing"** di halaman Terminal |
| Risiko gerbang dipalsukan | rendah (token manual) | **tetap rendah** — pairing code wajib |
| Kompatibilitas device lama | — | **APK lama tetap jalan** (field lama tidak dihapus) |

---

## 🗃️ Database

### Tabel baru: `device_pairing_codes`

```sql
CREATE TABLE device_pairing_codes (
    id              BIGSERIAL PRIMARY KEY,
    merchant_id     INTEGER      NOT NULL,
    terminal_id     INTEGER      NOT NULL,
    kode_gate       INTEGER      NOT NULL,
    code_hash       VARCHAR(255) NOT NULL,   -- bcrypt hash kode 6 digit
    expires_at      TIMESTAMPTZ  NOT NULL,
    consumed_at     TIMESTAMPTZ  NULL,       -- NULL = belum dipakai
    consumed_by_sn  VARCHAR(64)  NULL,
    created_by      INTEGER      NULL,       -- user admin yang menerbitkan
    created_at      TIMESTAMPTZ  NOT NULL,
    updated_at      TIMESTAMPTZ  NULL
);
CREATE INDEX ix_device_pairing_code_hash   ON device_pairing_codes (code_hash);
CREATE INDEX ix_device_pairing_terminal   ON device_pairing_codes (terminal_id);
CREATE INDEX ix_device_pairing_expires    ON device_pairing_codes (expires_at);
```

⭐ **`code_hash` = bcrypt, bukan plaintext.** Kode 6 digit hanya punya 1.000.000
kombinasi ⇒ hash bcrypt wajib (hash SHA-256 polos bisa di-brute-force dalam hitungan
menit). `expires_at` = `now() + 15 menit`. `consumed_at` diisi saat dipakai ⇒
sekali pakai.

### Tabel yang DIBAWAH (tidak diubah)

| Tabel | Perubahan |
|:--|:--|
| `device_credentials` | tidak diubah — device token & shared key **tetap di sini** |
| `gate_sectors` | tidak diubah — pemetaan `kode_gate` → terminal sudah ada (Fase 5) |

⭐ **Tidak ada plaintext token/shared key yang baru disimpan.** Yang dikirim ke device
adalah **nilai yang sudah ada** (`device_credentials.token_hash` tidak bisa dibaca —
jadi server perlu **generate token baru** saat pairing, ataumenyimpan token plaintext
sekali). **Keputusan: server generate token BARU saat pairing** (lihat Task 3) —
`device_credentials.token_hash` di-overwrite dengan hash token baru, dan token
plaintext hanya ada di respons HTTP pairing ( sekali, HTTPS/LAN).

---

## 🖥️ Tampilan

### 1. Panel Admin — Halaman Terminal (tombol baru per baris)

```
┌────────────────────────────────────────────────────────────────────────────┐
│ TERMINAL & GATE                                              [ + Terminal ]│
├────────────────────────────────────────────────────────────────────────────┤
│ Kode Terminal      │ Nama            │ Tipe │ Wahana Dijual      │ Aksi    │
├────────────────────────────────────────────────────────────────────────────┤
│ GATE01             │ Gerbang Wahana 2│ Gate │ Sektor 2 (gate 2)  │         │
│                    │                 │      │ Kuota: 20          │[Pairing]│
│                    │                 │      │                    │[Hapus]  │
├────────────────────────────────────────────────────────────────────────────┤
│ pos-taman-...0051  │ Gerbang Utama   │ Gate │ Sektor 1 (gate 1)  │         │
│                    │                 │      │ Kuota: 100         │[Pairing]│
│                    │                 │      │                    │[Hapus]  │
└────────────────────────────────────────────────────────────────────────────┘
```

### 2. Panel Admin — Modal/panel "Kode Pairing"

```
┌──────────────────────────────────────────────┐
│  KODE PAIRING — Gerbang Utama (gate 1)       │
├──────────────────────────────────────────────┤
│                                              │
│        7 4 2 9 0 6        ← 6 digit, besar   │
│                                              │
│  Berlaku sampai : 10:45 (15 menit)          │
│  Status         : BELUM DIPAKAI              │
│  Terminal       : pos-taman-kyai-langgeng-1-0051
│                                              │
│  [ Salin Kode ]   [ Tutup ]                  │
│                                              │
│  ⚠ Kode hanya berlaku 1x. Jangan difoto.    │
└──────────────────────────────────────────────┘
```

### 3. Tablet — Layar Provisioning (SETELAH perubahan)

```
┌──────────────────────────────────────────────┐
│  Provisioning Gerbang                        │
├──────────────────────────────────────────────┤
│  Base URL server *                            │
│  [ http://192.168.1.24:8010/            ]     │
│                                              │
│  Kode Gate *                                 │
│  [ 1                                      ]   │
│                                              │
│  Kode Pairing *                              │
│  [ 742906                              ]     │
│                                              │
│  ─────────────────────────────────────────   │
│  [ Pairing & Mulai ]                          │
│                                              │
│  Status: menunggu server...                  │
│  ✅ Berhasil — gerbang siap dipakai           │
└──────────────────────────────────────────────┘
```

⭐ **Layar provisioning jadi SEKALI PAKAI.** Setelah pairing berhasil, device
menyimpan sendiri `terminal_code`, `deviceToken`, `sharedKeyHex`, `sn` ⇒ teknisi
tidak pernah perlu menyalin string panjang.

### 4. Tablet — Kalau pairing gagal

| Situasi | Pesan di layar |
|:--|:--|
| Kode pairing salah/kadaluarsa | "Kode pairing salah atau kedaluwarsa. Minta kode baru ke admin." |
| `kode_gate` tidak punya terminal | "Gate ini belum dipetakan ke terminal gerbang. Hubungi admin." |
| `kode_gate` punya >1 terminal | "Gate ini dipakai lebih dari satu gerbang. Minta admin untuk memberi kode terminal." |
| Server tidak terjangkau | "Tidak bisa menghubungi server. Cek Base URL & WiFi." |

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | 🗃️ `backend/database/migrations/2026_12_17_000003_create_device_pairing_codes_table.php` | Tabel `device_pairing_codes` |
| 2 | 🗃️ `backend/app/Models/DevicePairingCode.php` | Model Eloquent + scope `active()` |
| 3 | ⚙️ `backend/app/Services/Device/DevicePairingService.php` | Terbitkan kode bcrypt; redeem mengunci pairing row + terminal dalam DB transaction, generate token baru, provision shared key, tandai `consumed_at`; kegagalan me-rollback seluruh operasi; response menyertakan merchant code `mid` |
| 4 | 🔌 `backend/app/Http/Controllers/Api/Device/DevicePairingController.php` | `POST /dolan/v1/device/pairing`; `mid` dikirim, `merchant_id` internal dibuang |
| 5 | 🔌 `backend/routes/gate.php` | Route device pairing (middleware: **TIDAK** `device.auth` — device belum punya token!) |
| 5b | ⚙️ `backend/app/Providers/AppServiceProvider.php` | Rate limiter baru `pairing` (5/menit per IP) |
| 6 | 🔌 `backend/routes/web.php` | Route admin terbitkan pairing code |
| 7 | 🎨 `backend/resources/views/admin/terminal.blade.php` | Tombol "Pairing" + panel kode |
| 8 | 🔧 `backend/app/Http/Controllers/Admin/AdminTerminalController.php` | Method `pairingCode()` |
| 9 | 🧪 `backend/tests/Feature/Device/DevicePairingTest.php` | Test tabel + model pairing |
| 10 | 🧪 `backend/tests/Feature/Device/DevicePairingServiceTest.php` | Test issue/redeem, gate binding, rollback atomik |
| 11 | 🧪 `backend/tests/Feature/Device/DevicePairingApiTest.php` | Test endpoint, error bisnis, auth token, `mid` |
| 12 | 🧪 `backend/tests/Feature/Admin/AdminDevicePairingTest.php` | Test endpoint admin, tenant isolation, permission |
| 13 | 📱 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DevicePairingApi.kt` | Retrofit API, DTO pairing (`mid` termasuk), client + validasi respons |
| 14 | 📱 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DevicePairingSetupScreen.kt` | Setup Gate: Base URL + Kode Gate + Kode Pairing |
| 15 | 📱 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DeviceSetupScreen.kt` | Layar setup manual lama dipertahankan sebagai `LegacyDeviceSetupScreen` untuk Loket |
| 16 | 📱 `device-apps/gate/src/main/java/id/mdd/ticketing/gate/MainActivity.kt` | Panggil pairing; SN otomatis dari Android ID; simpan hasil dan lanjut |
| 17 | 📱 `device-apps/loket/src/main/java/id/mdd/ticketing/loket/MainActivity.kt` | Tetap memakai layar setup manual lama; endpoint pairing khusus Gate |
| 18 | 🧪 `device-apps/shared/src/test/java/id/mdd/ticketing/shared/device/DevicePairingTest.kt` | Test client, error, base URL, transport, dan mapping settings |

---

## 📋 Urutan Eksekusi

### Fase 0 — Baseline terukur

**Step 1. Baseline backend**
```bash
cd /home/hype_amd/workspace/ticketing-wahana/backend && php artisan test
```
Ekspektasi: **711 passed / 2738 assertions / 0 failed** (baseline Fase 7, exit 0).
⚠️ **Jalankan SATU-PROSES** — dua `php artisan test` paralel berebut lock `RefreshDatabase`.

**Step 2. Baseline device**
```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk17; export ANDROID_HOME=/home/hype_amd/android-sdk
export PATH=$JAVA_HOME/bin:/home/hype_amd/gradle-8.13/bin:$PATH
gradle test --offline
```
Ekspektasi: **583 methods/variant** (×2 varian debug+release = 1166 executions),
0 failures. Hitung dari `**/test-results/testDebugUnitTest/TEST-*.xml`
(`tests=` per file) — bukan raw total, karena tiap method dieksekusi di 2 varian.

**STOP Fase 0:** kedua baseline tercatat di file plan ini (angka di atas) ⇒ lanjut.
**LAPORAN, lalu tunggu perintah** sebelum mulai Fase 1.

---

### Fase 1 — Tabel + Model pairing code

**Step 1. Tulis test RED**
`backend/tests/Feature/Device/DevicePairingTest.php` — test awal:
```php
public function test_tabel_pairing_code_ada(): void
{
    $this->assertTrue(Schema::hasTable('device_pairing_codes'));
}
```
Jalankan: `php artisan test --filter=DevicePairingTest`
Ekspektasi: **FAIL** — "table not found".

**Step 2. Migration**
`backend/database/migrations/2026_12_17_000003_create_device_pairing_codes_table.php`
— DDL persis seperti blok 🗃️ Database di atas. Foreign key ke `terminals` & `merchants`
dengan `ON DELETE CASCADE`.

**Step 3. Model**
`backend/app/Models/DevicePairingCode.php`:
```php
protected $fillable = ['merchant_id','terminal_id','kode_gate','code_hash',
                       'expires_at','consumed_at','consumed_by_sn','created_by'];
protected $casts = ['expires_at'=>'datetime','consumed_at'=>'datetime'];
public function scopeActive($q) {
    return $q->whereNull('consumed_at')->where('expires_at','>',now());
}
```

**Step 4. Jalankan test** → **PASS**.

**Step 5. Commit**
```bash
git add backend/database/migrations/2026_12_17_000003_create_device_pairing_codes_table.php \
        backend/app/Models/DevicePairingCode.php \
        backend/tests/Feature/Device/DevicePairingTest.php
git commit -m "feat(device): tabel device_pairing_codes + model (pairing gerbang)"
```

**STOP Fase 1:** `php artisan test --filter=DevicePairingTest` hijau + commit ada.

---

### Fase 2 — Service pairing (terbitkan & verifikasi kode)

**Step 1. Tulis test RED** — `DevicePairingServiceTest.php`:
- kode tersimpan bcrypt (plaintext tidak masuk DB), expiry 15 menit, terminal Gate aktif,
  tenant & gate mapping wajib cocok, serta pairing code sekali pakai.
- redeem mengauto-provision credential bila belum ada; shared key dikirim dari
  `DeviceKeyService`; token lama ditolak setelah token baru dipasang.
- tes rollback: bila ekspor shared key gagal, transaksi harus membatalkan token/credential
  dan `consumed_at` tetap NULL.

**Step 2. Implementasi** `backend/app/Services/Device/DevicePairingService.php`:
```php
public function issue(int $terminalId, int $merchantId, int $kodeGate, ?int $createdBy): array
{
    // 1. Pastikan terminal aktif; credential device belum harus ada
    // 2. Generate kode 6 digit acak (random_int 100000..999999)
    // 3. Simpan code_hash = Hash::make($code), expires_at = now()->addMinutes(15)
    // 4. Return ['code' => $code, 'expires_at' => ..., 'terminal_code' => ...]
}

public function redeem(int $kodeGate, string $code, string $sn): array
{
    // Dalam satu DB transaction: lock pairing row + terminal; verify kode; provision token/key;
    // tandai consumed. Kegagalan di langkah mana pun me-rollback seluruh perubahan.
    // Response berisi terminal_code, device_token, shared_key_hex, sn, kode_gate, dan merchant mid.
}
```
⭐ **Password token = `Str::password(40)`** (bukan `Str::random`, yang bisa menghasilkan karakter
ambigu) — dan **langsung di-`Hash::make`** sebelum disimpan.

**Step 3. Jalankan test** → **PASS**.

**Step 4. Commit**
```bash
git add backend/app/Services/Device/DevicePairingService.php \
        backend/tests/Feature/Device/DevicePairingTest.php
git commit -m "feat(device): DevicePairingService - terbitkan & tukar kode pairing"
```

**STOP Fase 2:** test hijau + commit.

---

### Fase 3 — Endpoint device `POST /dolan/v1/device/pairing`

**Step 1. Tulis test RED** — `DevicePairingApiTest.php`:
| Test | Ekspektasi |
|:--|:--|
| `test_pairing_sukses_mengembalikan_kredensial` | HTTP 200, `response.code = 200`, data berisi `terminal_code`, token, shared key, `sn`, `kode_gate`, `mid`; tidak ada `merchant_id` internal |
| kode salah / kedaluwarsa / sudah dipakai / gate tidak cocok | HTTP 200 dengan `response.code != 200` |
| token hasil pairing | token baru lolos `device.auth` pada `/dolan/v1/gate/sync` |
| kode gate sama lintas tenant pada kegagalan | audit tidak ditebakkan ke merchant pertama; tenant tidak diketahui ⇒ persistent audit row dilewati |

**Step 2. Route** — di `backend/routes/gate.php`, **TERPISAH dari group `device.auth`**:
```php
// ⭐ Pairing = saat device BELUM punya token ⇒ TIDAK boleh lewat device.auth
Route::post('/dolan/v1/device/pairing', [DevicePairingController::class, 'pair'])
    ->middleware('throttle:pairing');
```
⚠️ **JANGAN** taruh route ini di dalam `Route::middleware(['device.auth', ...])` —
device belum punya token saat pairing ⇒ 401.

**Throttle khusus pairing** — tambahkan di `backend/app/Providers/AppServiceProvider.php`
(rumah `RateLimiter::for(...)`):
```php
// ⭐ Pairing device — 5 percobaan/menit per IP (kode 6 digit bisa ditebak)
RateLimiter::for('pairing', function (Request $request) {
    return Limit::perMinute(5)->by('pairing:'.$request->ip());
});
```
Route: `->middleware('throttle:pairing')`.
⭐ **JANGAN reuse `throttle:device`** — itu 120/menit per `terminal`/IP; untuk pairing
kode 6 digit sudah terlalu longgar.

**Step 3. Controller** `backend/app/Http/Controllers/Api/Device/DevicePairingController.php`:
```php
public function pair(Request $request): JsonResponse
{
    $data = $request->validate([
        'base_url'  => ['nullable','string','max:255'],
        'kode_gate' => ['required','integer','min:1','max:100000'],
        'code'      => ['required','string','size:6'],
        'sn'        => ['required','string','max:64'],
    ]);
    try {
        $result = $this->pairing->redeem((int)$data['kode_gate'], $data['code'], $data['sn']);
    } catch (DevicePairingException $e) { ... }
    // ⭐ Device HANYA parse body bila HTTP 200 ⇒ error bisnis juga HTTP 200.
    return DolanResponse::make(DolanResponse::RC_OK, 'OK', $result);
}
```
⭐ Pakai bentuk envelope yang **sama** dengan device yang sudah ada
(`data` + `response.code`) — lihat `DolanResponse`.

**Step 4. Jalankan test** → **PASS**.

**Step 5. Commit**
```bash
git add backend/app/Http/Controllers/Api/Device/DevicePairingController.php \
        backend/routes/gate.php backend/tests/Feature/Device/DevicePairingTest.php
git commit -m "feat(device): endpoint POST /dolan/v1/device/pairing"
```

**STOP Fase 3:** `php artisan test --filter=DevicePairingTest` hijau + commit.

---

### Fase 4 — Panel admin: terbitkan kode pairing

**Step 1. Tulis test RED** — `backend/tests/Feature/Admin/AdminDevicePairingTest.php`:
| Test | Ekspektasi |
|:--|:--|
| admin menerbitkan pairing | redirect sukses, row pairing terikat ke terminal dan gate mapping |
| kode flash sekali | kode 6 digit hanya tersedia pada flash response pertama |
| token/shared key | tidak pernah ada di flash/admin response |
| tenant lain / guest / terminal non-Gate / mapping kosong | 404, login redirect, atau error validasi; tanpa row pairing |

**Step 2. Controller** — `AdminTerminalController::pairingCode(Request $request, int $terminal)`:
- Route berada di group permission terminal/gate yang ada.
- Ambil `kode_gate` dari `gate_sectors` → `product_sectors` (WAJIB ada; kalau tidak,
  error jelas "terminal ini belum dipetakan ke wahana").
- Panggil `DevicePairingService::issue(...)` dengan tenant, terminal, gate hasil mapping, dan actor.
- Return redirect dengan kode dan expiry pada flash session; kode tidak bisa dibaca ulang dari DB.

**Step 3. Route** — di `backend/routes/web.php`, di dalam group admin:
```php
Route::post('/admin/terminal/{terminal}/pairing-code', [AdminTerminalController::class,'pairingCode'])
    ->name('admin.terminal.pairing-code');
```

**Step 4. View** — `resources/views/admin/terminal.blade.php`:
- Tombol **"Pairing"** per baris (form POST ke route di atas).
- Panel hasil menampilkan kode 6 digit (font besar) + expiry + peringatan sekali pakai.
- ⚠️ **Jangan** tampilkan `device_token`/`shared_key` di halaman ini.

**Step 5. Jalankan test** → **PASS**.

**Step 6. Commit**
```bash
git add backend/app/Http/Controllers/Admin/AdminTerminalController.php \
        backend/routes/web.php backend/resources/views/admin/terminal.blade.php \
        backend/tests/Feature/Admin/AdminPairingCodeTest.php
git commit -m "feat(admin): terbitkan kode pairing gerbang dari halaman Terminal"
```

**STOP Fase 4:** test hijau + commit.

---

### Fase 5 — Device: pairing 3 field

**Step 1. Test TDD** — `device-apps/shared/src/test/java/id/mdd/ticketing/shared/device/DevicePairingTest.kt`:
| Test | Ekspektasi |
|:--|:--|
| `berhasil pairing menghasilkan konfigurasi lengkap termasuk mid` | `mid` dipetakan ke `DeviceSettings`; kredensial lengkap; `deviceId`/`bridgePort` lokal tetap |
| `kode pairing salah menampilkan pesan server` | error bisnis HTTP 200 (`response.code != 200`) menampilkan pesan server |
| `base url tanpa slash ditolak sebelum request` | API factory tidak dipanggil |
| `server tidak terjangkau menampilkan pesan jelas` | `IOException` menjadi pesan koneksi yang jelas |
| `response gate tidak cocok ditolak` | response gate berbeda dari input tidak disimpan |

**Step 2. API client** — `DevicePairingApi.kt` mengirim `base_url`, `kode_gate`, `code`, `sn`;
membaca `terminal_code`, `device_token`, `shared_key_hex`, `sn`, `kode_gate`, dan merchant code
`mid`. Client memakai envelope `ApiEnvelope` yang ada, tidak mengirim device token saat pairing,
memvalidasi gate dan kelengkapan/format kredensial. Path endpoint tanpa prefix `/api`.

**Step 3. Setup Gate** — `DevicePairingSetupScreen.kt` berisi Base URL (diakhiri `/`), Kode Gate
(integer positif), Kode Pairing (6 digit), dan tombol **"Pairing & Mulai"**. Hasil sukses digabung
ke `DeviceSettings` lama; field `tid`, `deviceToken`, `sn`, `sharedKeyHex` dan `isConfigured`
tidak diubah, jadi konfigurasi APK lama tetap dapat dibaca.

**Step 4. State dan identity** — kode pairing hanya berada di state UI sementara, tidak ditulis
ke `DeviceConfig`/DataStore. SN berasal dari Android ID. Merchant code `mid` berasal dari response
server karena diperlukan request transaksi device.

**Step 5. Integrasi aplikasi** — Gate memakai layar pairing baru saat belum terkonfigurasi.
Loket tetap memakai `LegacyDeviceSetupScreen` (setup manual lama); pairing endpoint khusus Gate.

**Step 6. Verifikasi device**
```bash
cd device-apps && gradle :shared:test :gate:test :loket:test --offline
```
Hasil aktual: **321 test methods per variant** (shared 189, gate 75, loket 57), 0 failures/errors
pada debug dan release unit-test variants.

**Step 7. Commit** — stage hanya file pairing/Gate/Loket yang diubah untuk task ini; jangan stage
file dirty/untracked dari sesi paralel di `bridge/` atau `card-reader-vendor/`.

**STOP Fase 5:** task Gradle di atas hijau; hasil dicatat; file paralel tidak ikut staging.

---

### Fase 6 — Verifikasi E2E + regresi + dokumentasi

**Step 1. Full backend suite**
```bash
cd backend && php artisan test
```
Hasil aktual setelah audit isolation fix: **754 passed / 2868 assertions / 0 failed**, exit 0, durasi 185,29 detik.

**Step 2. Full device suite**
```bash
cd device-apps && gradle test --offline
```
Ekspektasi: **583 + test baru methods/variant, 0 failures**.

**Step 3. JS test**
```bash
cd backend && node --test tests/js/*.test.mjs
```
Hasil aktual: **66 passed / 0 failed**, exit 0.

**Step 4. E2E pairing (HTTP, DB terisolasi)**
Hasil aktual: DB `ticketing_e2e` di-migrate+seed, lalu runner HTTP memberi **15 PASS / 0 gagal**:
login admin → terbit kode → kode hanya muncul sekali dan admin tidak menerima token/shared key → pairing berhasil (`mid`, terminal, format token/key, tanpa `merchant_id`) → token baru lolos `gate/sync` → replay kode ditolak.
Read-back DB: 1 pairing row consumed oleh SN uji; hash kode bcrypt; expiry tepat 900 detik; token hash bcrypt; key ciphertext terisi; 2 audit rows dan 0 penyebutan field `device_token`/`shared_key_hex`.

**Step 5. Bersihkan dan bandingkan DB live** — server port 8138 dihentikan (port menolak koneksi); DB `ticketing_e2e` di-DROP dan query katalog mengembalikan `[]`.
Hitungan DB live sebelum dan sesudah identik: `cards=2`, `card_transactions=4`, `card_sessions=0`, `card_gate_balances=2`, `device_credentials=1`, `audit_logs=170`; prefix E2E pada cards/credential/audit = 0 sebelum dan sesudah.

**Step 6. Dokumentasi Obsidian**
- `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` — blok Fase 9 (pairing).
- `Laporan-Provisioning-Gerbang-2026-12-17.md` — **BARU**.
- `Index.md` · `Project-Map.md` · `Discussion-Log.md` Sesi 90.
- `Panduan-Uji-Pilot-APK-dan-Admin-Panel-2026-12-17.md` — **update** §4 (setup tablet
  sekarang 3 field, bukan 4).
- Copy byte-identik ke mirror `docs/superpowers/plans/2026-12-17-provisioning-gerbang-sederhana.md`
  (SHA-256 harus sama).

**Step 7. Commit**
```bash
git add docs/superpowers/plans/2026-12-17-provisioning-gerbang-sederhana.md
git commit -m "docs(plan): provisioning gerbang sederhana - E2E terverifikasi"
```

**STOP Fase 6 (akhir):** full suite hijau + E2E pairing lolos + DB bersih + dokumen
terupdate + commit ada.

---

## 📌 Batas Pekerjaan (repo-provable vs field work)

| Bagian | Jenis | Bukti |
|:--|:--|:--|
| Tabel + service + endpoint + panel + layar device | **Repo-provable** | `php artisan test`, `gradle test` |
| E2E pairing via HTTP | **Repo-provable** | script E2E + DB terisolasi |
| Pasang APK di tablet & scan pair di lapangan | **Field work** | perlu tablet nyata |
| Mapping 99 terminal existing | **Field work** | butuh input klien |
| Durable offline queue | ⛔ **di luar scope** | belum ada ⇒ go-live tetap diblokir |

---

## ⚠️ Risiko & keputusan yang sudah diambil

| Risiko | Mitigasi |
|:--|:--|
| Kode 6 digit bisa ditebak | 15 menit + sekali pakai + bcrypt hash + **rate limit** `throttle:pairing` (max 5 percobaan/menit per IP) |
| Kode pairing dibocorkan | `consumed_at` + audit log `device.pairing.issued` / `.consumed` |
| Device lama (APK eksisting) rusak | Field lama **tidak dihapus** dari `DeviceSettings`; `isConfigured` tidak berubah |
| Terminal berbagi `kode_gate` | Pairing code diterbitkan untuk `terminal_id` spesifik; redeem memverifikasi mapping gate-terminal yang sama |
| Shared key bocor lewat pairing | Shared key **tetap per-device**; hanya dikirim setelah kode sekali pakai valid, dan operasi redeem atomik |

---

## ✅ Definition of Done

- [ ] Semua test baru & lama hijau (backend + device + JS)
- [ ] HTTP E2E membuktikan kode benar → kredensial + token lolos gate sync + replay ditolak; API tests mencakup kode salah/kedaluwarsa
- [ ] Device token hasil pairing **berfungsi** di `device.auth`
- [ ] Panel admin bisa terbitkan kode pairing; **tidak** menampilkan token/shared key
- [ ] APK lama (4 field) **tetak** berfungsi
- [ ] DB live **0 baris test**; DB E2E di-drop
- [ ] Dokumen Obsidian terupdate + mirror SHA-256 identik
- [ ] File dirty/untracked sesi paralel di `device-apps/bridge/`, `device-apps/card-reader-vendor/`, dan `device-apps/loket/src/main/AndroidManifest.xml` tidak diubah atau distage
