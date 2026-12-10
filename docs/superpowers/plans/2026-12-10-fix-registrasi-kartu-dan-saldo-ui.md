# Fix Bug Registrasi Kartu & Saldo UI — Implementation Plan

> **Status (10 Des 2026):** Task 1–5 ✅ **SELESAI & terverifikasi** (semua load-bearing).
> Task 6 (build + deploy APK) & Task 7 (verifikasi lapangan) ⏳ **belum** —
> butuh kartu fisik di reader (`2BD2FA9E` untuk registrasi, `CB77F59F` untuk cek saldo).
>
> | Task | Commit | Status |
> |:-:|:--|:--|
> | 1 — backend kirim saldo prepaid | `d8d27a4` | ✅ RED→GREEN, load-bearing terbukti, `628 passed` |
> | 2 — DTO `cardBalance` | `b1f20dc` | ✅ BUILD SUCCESSFUL |
> | 3 — LOKET panel "Saldo:" | `393ccc7` | ✅ RED→GREEN, load-bearing terbukti |
> | 4 — `verify()` MAC big-endian | `393ccc7` | ✅ RED→GREEN, load-bearing terbukti |
> | 5 — aktivasi kartu persona vendor | `695f475` | ✅ RED→GREEN, load-bearing terbukti |
> | 6 — build & deploy APK | — | ✅ `assembleDebug` sukses · `pm install` Success · APK terpasang |
> | 7 — verifikasi lapangan | — | 🟡 **BUG #1 ✅** (panel "Saldo: Rp75.000" di layar + server live `card_balance='75000'`) · **BUG #2 ⛔ blocker baru** |
> | **8 — aktivasi kartu NATIVE** | `7dc814d` | ✅ **SELESAI** — `NativeCardActivator` + `MddNativeActivationPort` (SetPerso/SetCardType) · 13 test baru · regression **486 test / 0 failure** · APK ter-install |
> | **8b — fix `0x1027` + bug expiry delta** | (commit ini) | ✅ `NativeActivationPolicy` (READ gagal ≠ blocker write) · `NativePersonaParams` (param expiry = **DELTA**, bukan absolut) · +12 test |
> | **8c — ⛔ blocker hardware** | — | ⛔ `0x5001` saat write native ⇒ kartu `2BD2FA9E` **bukan kartu venue** (Key B turunan ≠ venue). Aktivasi butuh kartu yang sudah dipersonalisasi untuk venue |
>
> ⛔ **TEMUAN DECISIVE (10 Des) — akar sebenarnya Bug #2**
>
> `dc_write_hex` ke blok 12 **GAGAL `FFFF` di SEMUA kartu**, termasuk kartu
> venue `CB77F59F` yang top-up native-nya **berhasil**. Bukti keras
> (2× di hardware):
> ```
> auth key A (FF×6) sektor 3        = LOLOS
> byte access trailer[4..6] = 000070 → C1=0 C2=0 C3=0 ⇒ write A|B DIIZINKAN
> write no-op byte-identik           = GAGAL (FFFF)
> kandidat key B #0/#1/#2             = GAGAL
> dc_increment(12, 0) / decrement     = FFFF|Unknown
> blok 12 SESUDAH                    = UTUH (tidak ada kerusakan)
> ```
> ⇒ `ValueBlockActivator` (jalur internal `dc_write_hex`) **tidak pernah
> bisa mengaktifkan kartu mana pun**. Hipotesis "access bits" sudah
> dibatalkan 7 Des (Index.md Sesi C Tahap 2I).
>
> ⇒ **Perbaikan Task 5 = ganti jalur aktivasi ke NATIVE vendor**
> (`mddTicketingActivate` + `mddTicketingSetPerso`), persis seperti top-up.
> Binding native sudah tersedia di `mddMoneyLib.kt` + `MddNativeEngine`
> (`openVendorSession`, `topUpWithOutcome`, `activateLibrary`, `validateKey`).
>
> ⇒ **Tugas baru (Task 8):** `CardActivator` native — `ValueBlockActivator`
> jadi **fallback** (hanya untuk kartu yang value block-nya valid & sudah
> aktif), jalur utama = native `SetPerso`. Sequencing native (dari korpus
> vendor `MifareTicketingV2.postPersoCardPOSTask`):
> `findCard → getCardType → getCardInfoNative → getRegDB → checkHostValidation
> → mddTicketingSetPerso(name, regDb, cSessionId, hostCardExpirity, version,
> deposit, minBalance, out)`.
>
> ⭐ MAC dual-endian (Task 4) tetap dibutuhkan untuk **membaca** saldo
> (venue LE, kartu persona BE).

> **For Hermes:** Use subagent-driven-development skill to implement this plan task-by-task.

**Goal:** (1) Panel "Saldo:" di LOKET menampilkan saldo prepaid yang benar (bukan selalu Rp0). (2) Registrasi kartu via UI berhasil untuk kartu yang sudah ber-persona vendor (value block belum pernah dipakai), tanpa membuka celah menimpa kartu circulating.

**Architecture:** Bug #1 diperbaiki di **backend** (sumber kebenaran saldo) + 1 field wire baru di DTO Kotlin. Bug #2 diperbaiki di **`ValueBlockActivator`** (device) dengan klasifikasi value block yang lebih akurat: "belum pernah dipakai" (counter `0xFF` **dan** saldo `0`) alih-alih "semua byte `0xFF`".

**Tech Stack:** Laravel (PHP 8, PostgreSQL) · Kotlin/Compose (Android 7.1.1, T2mini `TN03201E40006`) · vendor JNI `libmdd-lib.so`.

**Disetujui Aji (10 Des 2026):** opsi backend-first untuk Bug #1 (tambah `card_balance`); longgarkan syarat aktivasi + tetap fail-closed untuk kartu bersaldo; lanjut fix keduanya lalu build & deploy APK LOKET.

---

## 💡 Konsep

### Bug #1 — Saldo UI selalu Rp0

```
LOKET UI ──POST /api/v1/card-validation──▶ backend
   ▲                                          │
   │ cardDepositAmount = "0"  ← wire field     │ 'card_deposit_amount' => (string) $this->deposit_amount
   │ (dipakai sebagai saldo)                   │   ↑ kolom "deposit sewa" (rekening), BUKAN saldo prepaid
   │                                          │ cards.balance_cached = 75000  ← saldo prepaid yang benar
   └── UI: "Saldo: Rp0"                        ▼
```

`deposit_amount` di DB **benar nilainya** (rekening sewa memang 0) — yang salah
adalah backend menaruh saldo prepaid di sana, lalu LOKET membacanya sebagai saldo.

**Kontrak wire.** Field `card_deposit_amount` berasal dari decompile APK vendor
(`depositAmount`) dan **dipakai vendor sebagai saldo kartu**. Supaya tidak
menyimpang dari vendor, `card_deposit_amount` diisi `balance_cached` (saldo
prepaid), dan field baru `card_balance` ditambahkan sebagai alias eksplisit
(yang akan dibaca LOKET). `deposit_amount` **tidak diubah** di DB — tetap dipakai
modul Library/rekening.

### Bug #2 — Registrasi gagal "kartu misterius"

Kartu uji `2BD2FA9E` (sudah ber-persona vendor):

```
S03 B12   00 00 00 00 00 00 00 00 FF FF FF FF A5 6E E6 8C
           └─ saldo 0 ─┘└─ ATC 0 ─┘ctr MACprev┘└─ MAC ─┘
                                        0xFF
```

Value block ini **sudah pernah diformat vendor** (bukan `0xFF` semua), jadi
`isBlank()` lama menolak ⇒ "kartu misterius".

⭐ **Klasifikasi baru** (tetap fail-closed):

| Keadaan blok 12 | Tindakan | Alasan |
|:--|:--|:--|
| MAC valid (LE atau BE) | **JANGAN tulis** — sudah aktif | sukses idempoten |
| counter `0xFF` **dan** saldo `0` | **TULIS** value block awal | value block belum pernah dipakai ⇒ aman |
| selain itu (counter dipakai / saldo ≠ 0) | **JANGAN tulis** → GAGAL | kartu circulating ⇒ jangan ditimpa |

`counter == 0xFF` = "belum pernah ada transaksi", `saldo == 0` = tidak ada uang
pelanggan di kartu. Dua-duanya harus benar.

⭐ **MAC big-endian.** Kartu vendor menyimpan MAC big-endian (`A56EE68C` =
crc32(seed=0, blk[0..11])), kartu venue little-endian. `verify()` hanyawartz
little-endian ⇒ kartu vendor terbaca "MAC invalid". Perbaikan: `verify()` menerima
**kedua konvensi**, dan `withMac()`/tulis **selalu** little-endian (format venue
yang sudah terbukti jalan: `F8C4D85C`).

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:------|:-----------|:-----------|
| Panel "Saldo:" (LOKET) | `Saldo: Rp0` padahal kartu 75.000 | `Saldo: Rp75.000` |
| Sumber saldo di UI | `card_deposit_amount` (= deposit sewa, 0) | `card_balance` (= `balance_cached`) |
| `POST /card-validation` | `card_deposit_amount = '0'` | `card_deposit_amount = '75000'` **dan** `card_balance = '75000'` |
| `cards.deposit_amount` di DB | 0 (deposit sewa) | 0 — **tidak berubah** (dipakai Library/rekening) |
| Registrasi kartu vendor | ❌ "kartu misterius" | ✅ berhasil (counter `0xFF` + saldo 0) |
| Registrasi kartu circulating | ❌ ditolak | ❌ **tetap ditolak** (fail-closed) |
| MAC big-endian | terbaca invalid | ✅ dikenali |
| `cards.balance_cached` | 75000 | 75000 — **tidak berubah** |

---

## 🗃️ Database

**Tidak ada migrasi.** Tidak ada kolom/tabel baru. Semua fix cukup di kode.

| Tabel | Kolom | Nilai sekarang | Setelah fix |
|:--|:--|:--|:--|
| `cards` | `balance_cached` | 75000 | 75000 (tidak berubah) |
| `cards` | `deposit_amount` | 0 | 0 (**tidak diubah** — deposit sewa) |
| `cards` | `card_deposit_amount` | — | bukan kolom DB (nama wire saja) |

---

## 🖥️ Tampilan

**Sebelum** (kartu venue `CB77F59F`, saldo server 75.000):

```
LOKET — KASIR
Kunci perangkat: OK
Reader: siap — tap kartu
Kartu
CB77F59F
Saldo: Rp0                          ← ❌ SALDO PALSU
Top Up | Potong | Refund
```

**Sesudah:**

```
LOKET — KASIR
Kunci perangkat: OK
Reader: siap — tap kartu
Kartu
CB77F59F
Saldo: Rp75.000                     ← ✅ SALDO BENAR
Top Up | Potong | Refund
```

**Kartu baru (belum terdaftar) — tombol registrasi:**

```
Kartu
2BD2FA9E
Saldo: Rp0                          ← kartu baru, memang 0
[Daftarkan kartu ini]               ← tombol muncul (isExists=false)
Kartu belum terdaftar di server. Tekan tombol untuk
mengaktifkan kartu lalu mendaftarkannya.
```

Setelah registrasi sukses → `isExists=true` ⇒ tombol hilang, kartu siap top-up.

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | 🧪 `backend/tests/Feature/Prepaid/PrepaidApiTest.php` | Tambah assertion: `card_deposit_amount` = saldo prepaid & `card_balance` ada |
| 2 | 🔧 `backend/app/Models/Card.php` | `toValidationPayload()`: `card_deposit_amount` → `balance_cached`, tambah `card_balance` |
| 3 | 🔧 `backend/app/Http/Controllers/Api/Prepaid/PrepaidController.php` | Respons kartu-tidak-ada (line ~133) sertakan `card_balance` = `'0'` |
| 4 | 🔌 `device-apps/shared/.../api/PrepaidDtos.kt` | `ValidationCardData`: tambah `cardBalance` (`@SerialName("card_balance")`) |
| 5 | 🔌 `device-apps/loket/.../ui/LoketViewModel.kt` | line 250: `balance` dari `cardBalance`, fallback `cardDepositAmount` |
| 6 | 🧪 `device-apps/loket/src/test/.../LoketCardValidationDebounceTest.kt` | Tambah test: saldo UI dari `card_balance` |
| 7 | 🧪 `device-apps/shared/src/test/.../card/ValueBlockActivatorTest.kt` | Tambah test: kartu counter `0xFF`+saldo 0 (MAC BE) → aktivasi BERHASIL |
| 8 | 🔧 `device-apps/shared/.../card/ValueBlockActivator.kt` | Klasifikasi: `isBlank()` → `isUnusedValueBlock()` (counter `0xFF` + saldo 0) |
| 9 | 🔧 `device-apps/shared/.../card/ValueBlockCrc.kt` | `verify()`: terima MAC little-endian **dan** big-endian |
| 10 | 🔧 `device-apps/shared/.../card/ValueBlock.kt` | helper parse saldo (untuk klasifikasi) bila belum ada |

---

## 📋 Urutan Eksekusi

### Task 1 — Backend: kirim saldo prepaid yang benar (RED → GREEN)

**Objective:** `POST /api/v1/card-validation` mengirim saldo prepaid di
`card_deposit_amount` + field baru `card_balance`.

**Files:**
- Modify: `backend/tests/Feature/Prepaid/PrepaidApiTest.php`
- Modify: `backend/app/Models/Card.php:67-82`
- Modify: `backend/app/Http/Controllers/Api/Prepaid/PrepaidController.php:125-137`

**Step 1: Tulis test gagal (RED)**

Di `backend/tests/Feature/Prepaid/PrepaidApiTest.php`, tambahkan ke test
card-validation yang sudah ada:

```php
// ⭐ Saldo prepaid harus terkirim sebagai saldo (bukan deposit sewa).
$data = $this->postJson('/api/v1/card-validation', ['card_number' => $card->card_number])
    ->assertOk()
    ->json('data');

$this->assertSame((string) $card->balance_cached, $data['card_deposit_amount']);
$this->assertArrayHasKey('card_balance', $data);
$this->assertSame((string) $card->balance_cached, $data['card_balance']);
```

**Step 2: Jalankan — HARUS GAGAL**

```bash
cd backend && php artisan test --filter=PrepaidApiTest
```

Expected: FAIL — `card_deposit_amount` = `"0"` ≠ saldo, dan `card_balance`
tidak ada (`Undefined array key "card_balance"`).

**Step 3: Implementasi minimal**

`backend/app/Models/Card.php` — `toValidationPayload()`:

```php
public function toValidationPayload(): array
{
    return [
        'bin'                  => (string) ($this->bank_type ?? ''),
        'card_expirity_epoch'  => $this->epochSeconds($this->card_expirity),
        'card_extend_expirity' => (string) ($this->ticket_expirity ?? ''),
        'card_number'          => (string) ($this->card_number ?? ''),
        'card_uid'             => (string) $this->card_uid,
        // ⭐⭐⭐ SALDO PREPAID (bukan deposit sewa).
        // `deposit_amount` = uang jaminan/rekening (dipakai modul Library)
        // dan selalu 0 untuk kartu prepaid ⇒ LOKET menampilkan "Saldo: Rp0".
        // Kontrak vendor memakai nama wire `card_deposit_amount` untuk SALDO.
        'card_deposit_amount'  => (string) $this->balance_cached,
        // ⭐ Alias eksplisit — dibaca LOKET untuk panel "Saldo:".
        'card_balance'         => (string) $this->balance_cached,
        'is_block'             => (bool) $this->is_block,
        'is_exists'            => true,
        'is_suspect'           => false,
    ];
}
```

`backend/app/Http/Controllers/Api/Prepaid/PrepaidController.php` (respons kartu
belum terdaftar, ~line 125) — tambahkan `card_balance` => `'0'`:

```php
'card_deposit_amount'  => '0',
'card_balance'         => '0',
```

**Step 4: Jalankan — HARUS LULUS**

```bash
cd backend && php artisan test --filter=PrepaidApiTest
```

Expected: PASS.

**Step 5: Regression seluruh backend**

```bash
cd backend && php artisan test
```

Expected: **627 passed** (baseline sebelum plan ini). Tidak boleh ada test dihapus.

**Step 6: Commit**

```bash
git add backend/app/Models/Card.php \
        backend/app/Http/Controllers/Api/Prepaid/PrepaidController.php \
        backend/tests/Feature/Prepaid/PrepaidApiTest.php
git commit -m "fix(prepaid): kirim saldo prepaid di card-validation (card_deposit_amount + card_balance)"
```

---

### Task 2 — Device DTO: tambah field `cardBalance`

**Objective:** Kotlin `ValidationCardData` bisa menerima `card_balance`.

**Files:**
- Modify: `device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidDtos.kt:173-184`

**Step 1: Implementasi**

```kotlin
data class ValidationCardData(
    @SerialName("bin") val bin: String = "",
    @SerialName("card_expirity_epoch") val cardExpirityEpoch: String = "",
    @SerialName("card_extend_expirity") val cardExtendExpirity: String = "",
    @SerialName("card_number") val cardNumber: String = "",
    @SerialName("card_uid") val cardUid: String = "",
    /** ⭐ Saldo prepaid. Sumber: `cards.balance_cached`. */
    @SerialName("card_balance") val cardBalance: String = "",
    /** ⚠️ Warisan vendor = saldo prepaid (dikoreksi Task 1). Jangan dipakai
     *  untuk "deposit sewa" — itu kolom DB `deposit_amount`. */
    @SerialName("card_deposit_amount") val cardDepositAmount: String = "",
    @SerialName("is_block") val isBlock: Boolean = false,
    @SerialName("is_exists") val isExists: Boolean = false,
    @SerialName("is_suspect") val isSuspect: Boolean = false,
)
```

**Step 2: Compile**

```bash
cd device-apps && ./gradlew :shared:compileDebugKotlin
```

Expected: BUILD SUCCESSFUL.

**Step 3: Commit**

```bash
git add device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/PrepaidDtos.kt
git commit -m "feat(device): field card_balance di ValidationCardData"
```

---

### Task 3 — LOKET: panel "Saldo:" pakai saldo prepaid (RED → GREEN)

**Objective:** `LoketViewModel` isi `CardReady.balance` dari `cardBalance`.

**Files:**
- Modify: `device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketCardValidationDebounceTest.kt`
- Modify: `device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt:247-254`

**Step 1: Tulis test gagal (RED)**

Di `LoketCardValidationDebounceTest.kt` ada `CountingPrepaidApi` (fake
`PrepaidApi`) yang sudah mengembalikan `cardDepositAmount = "0"`. **Ubah
fake itu** agar mengembalikan `cardBalance = "75000"` (sengaja `cardDepositAmount`
tetap `"0"` ⇒ test membuktikan LOKET membaca field yang benar), lalu tambah test:

```kotlin
// ⭐ di dalam CountingPrepaidApi.cardValidation():
data = ValidationCardData(
    cardNumber = body.cardNumber,
    cardUid = "4B0502B9112233",
    cardBalance = "75000",        // ⭐ saldo prepaid
    cardDepositAmount = "0",      // nilai lama — TIDAK boleh dipakai
    isBlock = false,
    isSuspect = false,
    isExists = true,
),

// ⭐ test baru:
@Test
fun `saldo di state CardReady diambil dari card_balance (saldo prepaid)`() = runTest {
    val api = CountingPrepaidApi()
    val vm = LoketViewModel(
        repository = LoketRepository(api),
        mid = "taman-kyai-langgeng",
        tid = "pos-taman-kyai-langgeng-1-0051",
    )

    vm.onCardRead("CB77F59F", "CB77F59F")
    advanceUntilIdle()

    val state = vm.state.value
    assertTrue("kartu harus tervalidasi", state is LoketState.CardReady)
    assertEquals(
        "saldo UI harus dari card_balance, bukan card_deposit_amount",
        75000,
        (state as LoketState.CardReady).balance,
    )
}
```

**Step 2: Jalankan — HARUS GAGAL**

```bash
cd device-apps && ./gradlew :loket:testDebugUnitTest --tests '*LoketCardValidationDebounceTest*'
```

Expected: FAIL — `balance` = `0` (karena masih baca `cardDepositAmount`).

**Step 3: Implementasi minimal**

`device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt` (~line 247):

```kotlin
_state.value = LoketFlow.onCardValidated(
    cardNumber = canonical,
    cardUid = v.cardUid,
    // ⭐ Saldo prepaid dari `card_balance`. Fallback ke
    // `card_deposit_amount` supaya APK lama / server lama tetap jalan.
    balance = (v.cardBalance.ifBlank { v.cardDepositAmount }).toIntOrNull() ?: 0,
    isBlocked = v.isBlock,
    isSuspect = v.isSuspect,
    isExists = v.isExists,
)
```

**Step 4: Jalankan — HARUS LULUS**

```bash
cd device-apps && ./gradlew :loket:testDebugUnitTest --tests '*LoketCardValidationDebounceTest*'
```

Expected: PASS.

**Step 5: Regression device**

```bash
cd device-apps && ./gradlew :shared:testDebugUnitTest :loket:testDebugUnitTest :bridge:testDebugUnitTest :card-reader-vendor:testDebugUnitTest
```

Expected: semua PASS (baseline 381 test / 0 failure — tidak boleh turun).

**Step 6: Commit**

```bash
git add device-apps/loket/src/main/java/id/mdd/ticketing/loket/ui/LoketViewModel.kt \
        device-apps/loket/src/test/java/id/mdd/ticketing/loket/ui/LoketCardValidationDebounceTest.kt
git commit -m "fix(loket): panel Saldo pakai saldo prepaid (card_balance)"
```

---

### Task 4 — Device: `verify()` menerima MAC big-endian (RED → GREEN)

**Objective:** Kartu vendor (MAC big-endian) terbaca valid.

**Files:**
- Modify: `device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/ValueBlockCrcTest.kt`
- Modify: `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlockCrc.kt`

**Step 1: Tulis test gagal (RED)**

```kotlin
@Test
fun `verify menerima MAC big-endian (kartu ber-persona vendor)`() {
    // blk[0..11] = 00 00 00 00 00 00 00 00 FF FF FF FF, counter=0xFF -> seed=0
    // crc32(seed=0, blk[0..11]) = 0xA56EE68C; kartu vendor menyimpannya big-endian.
    val block = byteArrayOf(
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0xA5.toByte(), 0x6E.toByte(), 0xE6.toByte(), 0x8C.toByte(),
    )
    assertTrue(ValueBlockCrc.verify(block))
}

@Test
fun `verify tetap menolak MAC yang bukan big-endian pun bukan little-endian`() {
    val block = byteArrayOf(
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
        0x01, 0x02, 0x03, 0x04,
    )
    assertFalse(ValueBlockCrc.verify(block))
}
```

**Step 2: Jalankan — HARUS GAGAL**

```bash
cd device-apps && ./gradlew :shared:testDebugUnitTest --tests '*ValueBlockCrcTest*'
```

Expected: test pertama FAIL (big-endian ditolak).

**Step 3: Implementasi**

Di `ValueBlockCrc.kt`, ubah `verify()`:

```kotlin
fun verify(valueBlock: ByteArray, blockIndex: Int = MAIN_VALUE_BLOCK): Boolean {
    if (valueBlock.size != BLOCK_SIZE) return false

    val expected = mac(valueBlock, blockIndex)
    val stored = valueBlock.copyOfRange(12, 16)

    // ⭐ Kartu ber-persona vendor menyimpan MAC big-endian; kartu venue
    // (format yang kita tulis) little-endian. Terima keduanya.
    val expectedBe = byteArrayOf(expected[3], expected[2], expected[1], expected[0])

    return constantTimeEquals(expected, stored) || constantTimeEquals(expectedBe, stored)
}
```

**Step 4: Jalankan — HARUS LULUS**

```bash
cd device-apps && ./gradlew :shared:testDebugUnitTest --tests '*ValueBlockCrcTest*'
```

Expected: PASS.

**Step 5: Commit**

```bash
git add device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlockCrc.kt \
        device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/ValueBlockCrcTest.kt
git commit -m "feat(card): verify() menerima MAC big-endian (kartu persona vendor)"
```

---

### Task 5 — Device: aktivasi kartu ber-persona vendor (RED → GREEN)

**Objective:** Kartu dengan counter `0xFF` + saldo `0` boleh diaktivasi; kartu
bersaldo/bercounter tetap ditolak.

**Files:**
- Modify: `device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/ValueBlockActivatorTest.kt`
- Modify: `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlockActivator.kt`

**Step 1: Tulis test gagal (RED)**

Tambahkan 3 test:

> Fixture yang tersedia di `shared/src/test/.../FakeCardReader.kt`:
> `seedRaw(blockIndex, bytes)`, `writeCount`, `writtenBlocks`, `authenticatedSectors`.
> Kunci sector dari helper `keys()` di file test (sintetis, bukan produksi).

```kotlin
@Test
fun `kartu persona vendor - counter 0xFF dan saldo 0 - aktivasi berhasil`() {
    val reader = FakeCardReader()
    // value block kartu vendor: saldo 0, ATC 0, counter 0xFF, MAC big-endian
    reader.seedRaw(
        MifareLayout.MAIN_VALUE_BLOCK,
        byteArrayOf(
            0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
            0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
            0xA5.toByte(), 0x6E.toByte(), 0xE6.toByte(), 0x8C.toByte(),
        ),
    )
    val activator = ValueBlockActivator(reader, keys())

    assertTrue("kartu persona vendor harus bisa diaktivasi", activator.activate())
    assertEquals("value block harus ditulis", 1, reader.writeCount)
    assertEquals(
        "harus menulis blok value block utama",
        listOf(MifareLayout.MAIN_VALUE_BLOCK),
        reader.writtenBlocks.toList(),
    )
}

@Test
fun `kartu circulating bersaldo - aktivasi GAGAL tanpa menulis`() {
    val reader = FakeCardReader()
    // saldo 50.000, counter 0x05 ⇒ sudah dipakai ⇒ jangan sentuh
    reader.seedRaw(
        MifareLayout.MAIN_VALUE_BLOCK,
        ValueBlock(balance = 50_000, counter = 5).signedWithCounter(5).toRaw(),
    )
    val activator = ValueBlockActivator(reader, keys())

    assertFalse("kartu circulating harus ditolak (fail-closed)", activator.activate())
    assertEquals("kartu circulating TIDAK boleh ditulis", 0, reader.writeCount)
}

@Test
fun `kartu dengan counter terpakai tapi saldo 0 - aktivasi GAGAL tanpa menulis`() {
    val reader = FakeCardReader()
    // saldo 0 tapi counter 0x07 ⇒ pernah dipakai ⇒ jangan sentuh
    reader.seedRaw(
        MifareLayout.MAIN_VALUE_BLOCK,
        ValueBlock(balance = 0, counter = 7).signedWithCounter(7).toRaw(),
    )
    val activator = ValueBlockActivator(reader, keys())

    assertFalse("kartu terpakai harus ditolak (fail-closed)", activator.activate())
    assertEquals("kartu terpakai TIDAK boleh ditulis", 0, reader.writeCount)
}
```

**Step 2: Jalankan — HARUS GAGAL**

```bash
cd device-apps && ./gradlew :shared:testDebugUnitTest --tests '*ValueBlockActivatorTest*'
```

Expected: test vendor FAIL ("kartu misterius"), 2 test fail-closed PASS.

**Step 3: Implementasi**

`ValueBlockActivator.kt` — ganti `isBlank()` dengan klasifikasi baru:

```kotlin
/**
 * ⭐⭐⭐ Klasifikasi: value block **belum pernah dipakai**?
 *
 * | Keadaan                        | Arti                              |
 * |:-------------------------------|:----------------------------------|
 * | counter `0xFF` **dan** saldo 0 | belum pernah dipakai ⇒ aman tulis |
 * | counter `0xFF` **dan** saldo ≠ 0 | anomali ⇒ jangan tulis           |
 * | counter ≠ `0xFF`                | sudah dipakai ⇒ jangan tulis     |
 *
 * ⚠️.cards "kosong" versi lama (semua byte `0xFF`) **tidak cukup**:
 * kartu ber-persona vendor sudah punya value block berisi `0x00…0x00 FF FF FF FF`
 * (saldo 0, ATC 0, counter belum di-set) ⇒ ditolak sebagai "kartu misterius"
 * padahal belum pernah dipakai untuk transaksi prepaid.
 */
private fun isUnusedValueBlock(raw: ByteArray): Boolean {
    if (raw.size != ValueBlockCrc.BLOCK_SIZE) return false
    val counter = raw[8].toInt() and 0xFF
    if (counter != 0xFF) return false
    val saldo = ValueBlock().parse(raw).balance
    return saldo == 0
}
```

Lalu di `activateCard()`, ganti cabang `isBlank` menjadi `isUnusedValueBlock`,
dan sesuaikan penamaan variabel + log:

```kotlin
val unused = isUnusedValueBlock(current)
when {
    macValid -> {
        // sudah aktif → jangan tulis
        Log.i(TAG, "aktivasi: kartu sudah aktif (MAC valid) — tidak menulis")
        return true
    }
    unused -> Log.i(TAG, "aktivasi: value block belum pernah dipakai — menulis value block awal")
    else -> {
        Log.w(TAG, "aktivasi GAGAL: kartu misterius (MAC tidak valid, value block pernah dipakai)")
        return false
    }
}
```

> Catatan: `macValid` dihitung dengan `ValueBlockCrc.verify()` yang setelah
> Task 4 menerima MAC big-endian ⇒ kartu vendor dengan MAC valid tapi
> counter ≠ `0xFF` tetap aman (tidak ditulis).

**Step 4: Jalankan — HARUS LULUS**

```bash
cd device-apps && ./gradlew :shared:testDebugUnitTest --tests '*ValueBlockActivatorTest*'
```

Expected: PASS (semua 13 test).

**Step 5: Regression device**

```bash
cd device-apps && ./gradlew :shared:testDebugUnitTest :loket:testDebugUnitTest :bridge:testDebugUnitTest :card-reader-vendor:testDebugUnitTest
```

Expected: semua PASS.

**Step 6: Commit**

```bash
git add device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlockActivator.kt \
        device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/ValueBlockActivatorTest.kt
git commit -m "fix(card): aktivasi kartu persona vendor (counter 0xFF + saldo 0), fail-closed untuk kartu terpakai"
```

---

### Task 6 — Build & deploy APK LOKET ke tablet

**Objective:** APK terpasang di tablet dengan kode terbaru.

**Files:** tidak ada (build artifact).

**Step 1: Build**

```bash
cd device-apps && ./gradlew :loket:assembleDebug
```

Expected: `BUILD SUCCESSFUL`, APK di `device-apps/loket/build/outputs/apk/debug/`.

**Step 2: Install**

```bash
/mnt/c/bstools/platform-tools/adb.exe -s 192.168.1.45:5555 install -r \
  device-apps/loket/build/outputs/apk/debug/loket-debug.apk
```

Expected: `Success`.

**Step 3: Smoke — app start & kunci terverifikasi**

```bash
/mnt/c/bstools/platform-tools/adb.exe -s 192.168.1.45:5555 shell am start \
  -n id.mdd.ticketing.loket.debug/id.mdd.ticketing.loket.MainActivity
```

Lalu dump UI & pastikan `Kunci perangkat: OK`.

**Step 4: Commit** — tidak ada file yang berubah; skip.

---

### Task 7 — Verifikasi lapangan (WAJIB DI LAPANGAN)

**Objective:** Bukti nyata kedua bug diperbaiki di tablet asli.

> ⚠️ **Task ini butuh perangkat & kartu fisik** — tidak bisa digantikan test
> otomatis. Butuh: tablet `TN03201E40006` tersambung TCP, reader USB aktif,
> kartu `CB77F59F` (venue, saldo 75.000) **dan** kartu `2BD2FA9E` (baru).

**Step 1 — Saldo UI (Bug #1)**

1. Letakkan `CB77F59F` di reader.
2. `adb shell uiautomator dump` → pastikan baris **`Saldo: Rp75.000`**.
3. Bandingkan dengan server: `cards.balance_cached` = 75000.

**Step 2 — Registrasi (Bug #2)**

1. Letakkan `2BD2FA9E` di reader ⇒ UI harus tampil `2BD2FA9E` + tombol
   **`Daftarkan kartu ini`**.
2. Tap tombol ⇒ log harus menunjukkan:
   ```
   I/ValueBlockActivator: aktivasi: value block belum pernah dipakai — menulis value block awal
   I/ValueBlockActivator: aktivasi: blok 12 ditulis (saldo 0, ATC 0, counter 0)
   I/ValueBlockActivator: aktivasi: VERIFIKASI OK — MAC valid, saldo=0
   ```
   dan TIDAK ada `aktivasi GAGAL: kartu misterius`.
3. UI harus berubah: tombol registrasi hilang, kartu jadi `isExists=true`.
4. Server: `SELECT id, card_number, card_uid, status FROM cards WHERE card_uid='2BD2FA9E';`
   ⇒ harus ada 1 baris, `status='active'`.
5. Dump fisik (LOKET di-stop dulu, probe butuh engine idle):
   ```
   S03 B12   <16 byte>  ← saldo 0, counter 0x00, MAC little-endian valid
   ```
   Verifikasi MAC dengan `ValueBlockCrc` (seed = counter).

**Step 3 — Fail-closed masih berlaku**

1. Letakkan `CB77F59F` (saldo 75.000, counter 0x03) ⇒ **jangan** daftarkan.
2. Kalau dipaksa, aktivasi harus GAGAL (`counter ≠ 0xFF`) dan server TIDAK
   membuat kartu baru.

**Step 4 — Catat hasil ke Obsidian**

Update `Laporan-Status-2026-12-09-Sesi-C-Tahap-8-Topup-Native-Produksi.md`
§7.12 dengan hasil +\$1 konfirmasi, dan `Index.md`.

---

## ⚠️ Batas Verifikasi

| Bagian | Jenis | Bukti |
|:--|:--|:--|
| Task 1 (backend saldo) | ✅ Repo-provable | `php artisan test` — 627 passed |
| Task 2–5 (device) | ✅ Repo-provable | Gradle test — 381 test / 0 failure |
| Task 6 (deploy APK) | 🔧 Field work | install adb sukses |
| Task 7 (UI + kartu fisik) | 🔧 Field work | dump UI + dump kartu + query DB |

⭐ Task 7 **wajib** — test otomatis tidak membuktikan UI LOKET menampilkan
saldo yang benar nor registrasi berhasil di kartu sungguhan.

---

## 🛡️ Jaga Fail-Closed

Tidak ada task yang boleh:

- ❌ Menulis value block ke kartu yang `counter != 0xFF` atau `saldo != 0`.
- ❌ Mengubah arti kolom `cards.deposit_amount` (dipakai modul Library/rekening).
- ❌ Menghapus/melewati test yang gagal — harus perbaiki penyebabnya.
- ❌ Mengganti urutan "tulis kartu → konfirmasi server" (tetap kartu dulu).

---

## ✅ Definition of Done

- [ ] `backend: php artisan test` → **627 passed** (baseline tercapai, 0 test dihapus)
- [ ] `device-apps: ./gradlew :shared :loket :bridge :card-reader-vendor test` → **381 test / 0 failure**
- [ ] `POST /api/v1/card-validation` mengembalikan `card_deposit_amount` = saldo prepaid **dan** `card_balance` ada
- [ ] UI LOKET menampilkan `Saldo: Rp75.000` untuk kartu venue 🔧 *field work*
- [ ] Registrasi kartu `2BD2FA9E` berhasil via UI, row DB terbentuk, value block di kartu valid 🔧 *field work*
- [ ] Kartu circulating (`CB77F59F`) tetap ditolak aktivasi 🔧 *field work*
- [ ] Laporan Obsidian + Index ter-update
