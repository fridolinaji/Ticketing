# Plan — Provisioning Gerbang Sederhana (Opsi A: Base URL + Kode Gate + Kode Pairing)

**Tanggal:** 2026-12-17
**Status:** MENUNGGU PERSETUJUAN
**Catatan koreksi (hasil verifikasi kode, 17 Des 2026):** `DolanResponse::RC_OK = 200`
(bukan 0) ⇒ device hanya parse body bila HTTP 200 dan `response.code = 200`.
`Str::password(40)` tersedia (`Illuminate\Support\Str::password`) dan sudah dipakai
di `ReferenceDataSeeder`. `throttle:device` = 120/menit per terminal ⇒ **terlalu longgar
untuk pairing** ⇒ butuh limiter baru `throttle:pairing` (5/menit per IP).
**Repo:** `/home/hype_amd/workspace/ticketing-wahana` · branch `main`
**Mirror plan:** `docs/superpowers/plans/2026-12-17-provisioning-gerbang-sederhana.md`

---

## 💡 Konsep

Gerbang saat ini minta **7 field** yang diketik teknisi manual (`baseUrl`, `mid`, `tid`,
`deviceToken` 40 char, `sn`, `sharedKeyHex` 48 hex, `deviceId`). Itu sumber kesalahan
terbesar saat pemasangan di lapangan: 88 karakter hex diketik manual + token 40 karakter.

**Opsi A**_replace 7 field itu dengan **3 field**:

| Field | Siapa isi | Kapan |
|:--|:--|:--|
| `Base URL server` | Teknisi | Sekali |
| `Kode Gate` | Teknisi (dari panel admin) | Sekali |
| `Kode Pairing` (6 digit) | Admin terbitkan di panel | Sekali, berlaku 15 menit |

Server lalu **kirim otomatis** 4 hal yang sebelumnya diketik manual:
`terminal_code` · `device token` · `shared key` · `sn`.

⭐ **Yang TIDAK boleh hilang: device token.** Tanpa token, `device.auth` middleware tidak
bisa memastikanREQUEST berasal dari gerbang yang terdaftar ⇒ siapa pun yang tahu
`baseUrl` + `kode_gate` bisa meniru gerbang dan memotong saldo palsu. Kode pairing
menggantikan "token diketik manual", bukan "token ada".

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Field yang diketik teknisi | 7 field (88 char hex + 40 char token) | **3 field** (URL + angka + 6 digit) |
| `deviceToken` | diketik manual dari `.env` | **dikirim server** saat pairing |
| `sharedKeyHex` | diketik manual dari `artisan` | **dikirim server** saat pairing |
| `tid` | diketik manual | **diturunkan server** dari `kode_gate` |
| `sn` | diketik manual | **diturunkan server** dari `device_credentials` |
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
| 3 | ⚙️ `backend/app/Services/Device/DevicePairingService.php` | Terbitkan kode (hash), verifikasi, tukar kode → kredensial |
| 4 | 🔌 `backend/app/Http/Controllers/Api/Device/DevicePairingController.php` | `POST /dolan/v1/device/pairing` (device) + `POST /admin/terminal/{t}/pairing-code` (admin) |
| 5 | 🔌 `backend/routes/gate.php` | Route device pairing (middleware: **TIDAK** `device.auth` — device belum punya token!) |
| 5b | ⚙️ `backend/app/Providers/AppServiceProvider.php` | Rate limiter baru `pairing` (5/menit per IP) |
| 6 | 🔌 `backend/routes/web.php` | Route admin terbitkan pairing code |
| 7 | 🎨 `backend/resources/views/admin/terminal.blade.php` | Tombol "Pairing" + panel kode |
| 8 | 🔧 `backend/app/Http/Controllers/Admin/AdminTerminalController.php` | Method `issuePairingCode()` |
| 9 | 🧪 `backend/tests/Feature/Device/DevicePairingTest.php` | **BARU** — test endpoint device |
| 10 | 🧪 `backend/tests/Feature/Admin/AdminPairingCodeTest.php` | **BARU** — test endpoint admin |
| 11 | 📱 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DevicePairingApi.kt` | **BARU** — Retrofit API + DTO pairing |
| 12 | 📱 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DeviceSetupScreen.kt` | Ubah jadi 3 field + tombol pairing |
| 13 | 📱 `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DeviceConfig.kt` | Tambah `pairingCode` + `kodeGate` (transien, tidak wajib disimpan) |
| 14 | 📱 `device-apps/gate/src/main/java/id/mdd/ticketing/gate/MainActivity.kt` | Panggil pairing, simpan hasil, lanjut |
| 15 | 📱 `device-apps/loket/src/main/java/id/mdd/ticketing/loket/MainActivity.kt` | Sama (loket juga pakai layar ini) |
| 16 | 🧪 `device-apps/shared/src/test/java/id/mdd/ticketing/shared/device/DevicePairingTest.kt` | **BARU** — test logika pairing device |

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

**Step 1. Tulis test RED** — di `DevicePairingTest.php`:
- `test_terbitkan_kode_menyimpan_hash_bukan_plaintext` — setelah terbitkan, DB tidak
  boleh berisi kode plaintext; `code_hash` harus bcrypt (`Hash::check` true).
- `test_kode_kedaluwarsa_ditolak` — `expires_at` di masa lalu ⇒ gagal.
- `test_kode_sudah_dipakai_ditolak` — `consumed_at` terisi ⇒ gagal.

**Step 2. Implementasi** `backend/app/Services/Device/DevicePairingService.php`:
```php
public function issue(int $terminalId, int $merchantId, int $kodeGate, ?int $createdBy): array
{
    // 1. Pastikan terminal aktif & punya device credential
    // 2. Generate kode 6 digit acak (random_int 100000..999999)
    // 3. Simpan code_hash = Hash::make($code), expires_at = now()->addMinutes(15)
    // 4. Return ['code' => $code, 'expires_at' => ..., 'terminal_code' => ...]
}

public function redeem(int $kodeGate, string $code, string $sn): array
{
    // 1. Cari pairing aktif untuk kode_gate + Hash::check(code)
    // 2. Kalau tidak ketemu / hash tidak cocok / expired → throw
    // 3. Tandai consumed_at = now(), consumed_by_sn = $sn (sekali pakai)
    // 4. Generate device token BARU (Str::password(40)) → hash ke device_credentials.token_hash
    // 5. Ambil shared key via DeviceKeyService::exportHex()
    // 6. Return [
    //      'terminal_code' => ..., 'device_token' => $token,
    //      'shared_key_hex' => $hex, 'sn' => $sn, 'kode_gate' => $kodeGate
    //    ]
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

**Step 1. Tulis test RED** — di `DevicePairingTest.php`:
| Test | Ekspektasi |
|:--|:--|
| `test_pairing_sukses_mengembalikan_kredensial` | `response.code = 200` (`DolanResponse::RC_OK`), `data.terminal_code`, `data.device_token`, `data.shared_key_hex` (48 hex), `data.sn` |
| `test_pairing_kode_salah_ditolak` | `response.code` ≠ 200 + pesan jelas |
| `test_pairing_kedaluwarsa_ditolak` | `response.code` ≠ 200 |
| `test_pairing_kode_sudah_dipakai_ditolak` | `response.code` ≠ 200 |
| `test_pairing_gate_ tanpa_terminal_ditolak` | pesan "belum dipetakan" |
| `test_pairing_token_baru_berfungsi` | token hasil pairing **lolos** `device.auth` (panggil `/dolan/v1/gate/sync` dengan `X-Device-Token`) |
| `test_pairing_audit_tercatat` | ada baris `audit_logs` untuk aksi pairing |

**Step 2. Route** — di `backend/routes/gate.php`, **TERPISAH dari group `device.auth`**:
```php
// ⭐ Pairing = saat device BELUM punya token ⇒ TIDAK boleh lewat device.auth
Route::post('/dolan/v1/device/pairing', [DevicePairingController::class, 'pair']);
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
        'kode_gate' => ['required','integer','min:1','max:255'],
        'code'      => ['required','string','size:6'],
        'sn'        => ['required','string','max:64'],
    ]);
    try {
        $result = $this->pairing->redeem((int)$data['kode_gate'], $data['code'], $data['sn']);
    } catch (PrepaidBusinessException $e) { ... }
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

**Step 1. Tulis test RED** — `backend/tests/Feature/Admin/AdminPairingCodeTest.php`:
| Test | Ekspektasi |
|:--|:--|
| `test_admin_bisa_terbitkan_kode_pairing` | 200/302, response berisi kode 6 digit |
| `test_pairing_code_tidak_menampilkan_token_device` | response **tidak** berisi `device_token`/`shared_key` |
| `test_admin_tanpa_permission_ditolak` | 403 |
| `test_admin_tenant_lain_ditolak` | 404/403 (tenant isolation) |
| `test_kode_hanya_satu_terminal` | kode memetakan 1 terminal saja |

**Step 2. Controller** — `AdminTerminalController::issuePairingCode(int $terminal)`:
- Validasi permission `master.terminal` (atau `master.gate`).
- Ambil `kode_gate` dari `gate_sectors` → `product_sectors` (WAJIB ada; kalau tidak,
  error jelas "terminal ini belum dipetakan ke wahana").
- `DevicePairingService::issue(...)`.
- Return JSON `{ code, expires_at, terminal_code }`.

**Step 3. Route** — di `backend/routes/web.php`, di dalam group admin:
```php
Route::post('/admin/terminal/{terminal}/pairing-code', [AdminTerminalController::class,'issuePairingCode'])
    ->name('admin.terminal.pairing-code');
```

**Step 4. View** — `resources/views/admin/terminal.blade.php`:
- Tombol **"Pairing"** per baris (form POST ke route di atas).
- Panel hasil menampilkan kode 6 digit (font besar) + waktu berlaku + tombol "Salin".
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

**Step 1. Tulis test RED** — `device-apps/shared/src/test/java/id/mdd/ticketing/shared/device/DevicePairingTest.kt`:
| Test | Ekspektasi |
|:--|:--|
| `test_berhasil_pairing_menyimpan_semua_kredensial` | `baseUrl`, `tid`, `deviceToken`, `sharedKeyHex` (48), `sn` terisi |
| `test_kode_salah_menampilkan_pesan_jelas` | pesan "salah atau kedaluwarsa" |
| `test_base_url_tanpa_slash_ditolak` | validasi sebelum request |
| `test_server_tidak_terjangkau_menampilkan_pesan` | pesan "Tidak bisa menghubungi server" |

**Step 2. API client** — `device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/DevicePairingApi.kt`:
```kotlin
data class PairingRequest(
    @SerialName("base_url") val baseUrl: String,
    @SerialName("kode_gate") val kodeGate: Int,
    @SerialName("code") val code: String,
    @SerialName("sn") val sn: String,
)
data class PairingResult(
    @SerialName("terminal_code") val terminalCode: String,
    @SerialName("device_token") val deviceToken: String,
    @SerialName("shared_key_hex") val sharedKeyHex: String,
    @SerialName("sn") val sn: String,
    @SerialName("kode_gate") val kodeGate: Int,
)
interface DevicePairingApi {
    @POST("dolan/v1/device/pairing")
    suspend fun pair(@Body body: PairingRequest): ApiEnvelope<PairingResult>
}
```
⚠️ Path **tanpa** prefix `/api` — device Retrofit memakai `baseUrl` langsung
(lihat `routes/gate.php` yang juga tanpa prefix).

⭐ Bentuk envelope **harus** persis `ApiEnvelope` yang sudah ada
(`device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/ApiEnvelope.kt`):
`{ "data": T, "response": { "code", "message", "host_timestamp", "ip", "latency" }, "errors": [] }`
⇒ **server WAJIB balas HTTP 200** untuk error bisnis juga (device hanya parse body
kalau HTTP 200).

**Step 3. `DeviceSetupScreen`** — ubah jadi 3 field:
- `baseUrl` (wajib, ending `/`)
- `kodeGate` (Int, wajib ≥1)
- `pairingCode` (6 digit, wajib)
- Tombol **"Pairing & Mulai"** → memanggil API → sukses ⇒ `onSave(DeviceSettings(...))`
  dengan semua field terisi otomatis.
- **Field lama (`tid`, `deviceToken`, `sn`, `sharedKeyHex`) TIDAK dihapus dari
  `DeviceSettings`** — hanya disembunyikan di layar ini ⇒ **APK/tabel lama tetap jalan**
  (settings lama yang sudah tersimpan tetap valid).

**Step 4. `DeviceConfig`** — tambah 2 key transient: `KODE_GATE`, `PAIRING_CODE`.
`isConfigured` **tidak** diubah (tetap `baseUrl` + `tid`) ⇒ device lama tidak rusak.

**Step 5. `MainActivity` (gate & loket)** — saat `!settings.isConfigured`, tampilkan
`DeviceSetupScreen`; tombol pairing memanggil API pairing.

**Step 6. Jalankan test device**
```bash
cd device-apps && gradle :shared:test --offline
```
Ekspektasi: **PASS**, dan **tidak ada** test lama yang gagal (regresi).

**Step 7. Commit**
```bash
git add device-apps/shared/src/main/java/id/mdd/ticketing/shared/device/ \
        device-apps/shared/src/test/java/id/mdd/ticketing/shared/device/ \
        device-apps/gate/src/main/java/id/mdd/ticketing/gate/MainActivity.kt \
        device-apps/loket/src/main/java/id/mdd/ticketing/loket/MainActivity.kt
git commit -m "feat(device): provisioning 3 field (base URL + kode gate + kode pairing)"
```

**STOP Fase 5:** `:shared:test` hijau + `:gate:test` + `:loket:test` hijau + commit.

---

### Fase 6 — Verifikasi E2E + regresi + dokumentasi

**Step 1. Full backend suite**
```bash
cd backend && php artisan test
```
Ekspektasi: **≥ 711 + test baru, 0 failed** (regresi). Catat angka persisnya.

**Step 2. Full device suite**
```bash
cd device-apps && gradle test --offline
```
Ekspektasi: **583 + test baru methods/variant, 0 failures**.

**Step 3. JS test**
```bash
cd backend && node --test tests/js/*.test.mjs
```
Ekspektasi: **66 passed / 0 failed**.

**Step 4. E2E pairing (HTTP, DB terisolasi)**
Buat DB `ticketing_e2e` (pola Fase 8), migrate+seed, lalu:
1. Admin terbitkan kode pairing untuk terminal gate 1.
2. `POST /dolan/v1/device/pairing` dengan `kode_gate=1` + kode ⇒ dapat
   `device_token` + `shared_key_hex` + `terminal_code`.
3. Pakai `device_token` itu → `POST /dolan/v1/gate/sync` ⇒ **200** (auth lolos).
4. Pairing ulang dengan kode yang sama ⇒ **ditolak** (sekali pakai).
5. Verifikasi `audit_logs` berisi jejak pairing.

**Step 5. Bersihkan** — hapus semua baris `E2E-%` di DB E2E, **DROP** database E2E,
verifikasi DB live **0 baris test**.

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
| Kode pairing dibocorkan | `consumed_at` + audit log `crypto.device_pairing.issued` / `.consumed` |
| Device lama (APK eksisting) rusak | Field lama **tidak dihapus** dari `DeviceSettings`; `isConfigured` tidak berubah |
| `kode_gate` → >1 terminal | Server menolak dengan pesan jelas + **tampilkan daftar kandidat** di respons ⇒ device fallback ke input `terminal_code` manual |
| Shared key bocor lewat pairing | Shared key **tetap per-device**; pairing hanya mengirim ke device yangETERSebut, dicatat di audit |

---

## ✅ Definition of Done

- [ ] Semua test baru & lama hijau (backend + device + JS)
- [ ] E2E pairing terbukti: kode benar → kredensial; kode salah/kedaluwarsa/terpakai → ditolak
- [ ] Device token hasil pairing **berfungsi** di `device.auth`
- [ ] Panel admin bisa terbitkan kode pairing; **tidak** menampilkan token/shared key
- [ ] APK lama (4 field) **tetak** berfungsi
- [ ] DB live **0 baris test**; DB E2E di-drop
- [ ] Dokumen Obsidian terupdate + mirror SHA-256 identik
- [ ] Tidak ada file `device-apps/bridge` · `card-reader-vendor` · `loket` yang disentuh (sesi paralel)
