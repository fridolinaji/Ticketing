# Plan: Fungsi Deduct Gate (kartu -> potong saldo -> palang -> laporan server)

> **Untuk Hermes:** gunakan skill `executing-plans` untuk menjalankan plan ini task per task. **Jangan melebar** -- plan ini punya 6 Fase dengan gate eksplisit. Setiap gate punya konsekuensi yang sudah dipetakan di dalam plan (tidak perlu re-plan). **JANGAN lanjut ke Fase berikutnya tanpa perintah Aji.**

**Goal:** Tap kartu di gerbang memotong saldo **di kartu fisik** lewat jalur native vendor yang terbukti, memotong tepat sejumlah harga gate yang diketahui, lalu melaporkan potong saldo ke server secara idempoten -- online maupun offline.

**Arsitektur:** Alur gate sudah lengkap di domain (`CardGateFlow` -> `GateCardCoordinator` -> `GateViewModel` -> `PrepaidDeductSync`). Yang **belum ada** bukan alurnya, tapi tiga hal: (1) `CardService.deduct()` masih memakai jalur tulis DECARD yang **terbukti gagal `FFFF` di semua kartu**, (2) harga gate di device **selalu 0** karena `GateFeeCache.save()` tak pernah dipanggil, (3) "antrean offline" di `GateViewModel` **hanya log, tidak pernah mengantre**. Plan menutup ketiganya, tidak membangun ulang alur yang sudah ada.

**Stack:** Kotlin/Gradle (`gate`, `bridge`, `shared`, `card-reader-vendor`), vendor native `libmdd-lib.so` (`mddTicketingDeductJNI`), backend Laravel (`SyncBatchService`, `TopupService`), MySQL.

---

## 💡 Konsep -- jawaban atas "fungsi deduct sudah ada belum?"

**Alurnya sudah ada dan sudah teruji (12+ test). Yang belum ada adalah jalur yang benar-benar bisa memotong saldo di kartu.**

Bukti dari kode nyata:

| Temuan | Status |
|:--|:--|
| `GateCardCoordinator.processTap()` sudah memanggil `cardService.deduct()` -> buka palang -> refund kalau palang gagal | **PROVEN** (`GateCardCoordinator.kt:144`) |
| `processTap` **sudah dipakai produksi** -- bukan orphan | **PROVEN** (`GateViewModel.kt:242` <- `MainActivity.kt:97` <- tombol GateScreen) |
| `CardService.deduct()` -> `MifareCardSession.deduct()` -> tulis value block via `writeAndVerify` -> **`dc_write_hex`** | **PROVEN** (`CardService.kt:342-361`) |
| `dc_write_hex` **gagal `FFFF` di SEMUA kartu**, termasuk kartu venue yang top-up native-nya berhasil | **PROVEN** (`CardServiceFactory.kt:74-77`; `Plan-Buka-Blokir` Fase 0) |
| Top-up **berhasil** karena punya jalur native `topUpNative()` (`mddTicketingBalanceTopupJNI`), terbukti `0x9000` 2x di device | **PROVEN** (`CardService.kt:227-310`) |
| `mddTicketingDeductJNI` **sudah ter-wrap** di `MddNativeEngine.deductWithOutcome()` + `NativeTopUpOperations.deduct()` -- tapi **tidak pernah dipanggil dari produksi** | **PROVEN** (`MddNativeEngine.kt:1189`, `MddEngine.kt:114`) |
| `NativeCardEngine` interface (yang dipakai bridge) **tidak punya** `deductWithOutcome` | **PROVEN** (`MddNativeEngine.kt:177-210`) |
| Harga gate di device **selalu 0**: `GateFeeCache.save()` nol call-site; `GateRepository.sync()` tidak pernah dipanggil dari gate | **PROVEN** (grep nol hit) |
| "Antrean offline" di `GateViewModel` **hanya `Log.w`**, tidak ada `enqueue` | **PROVEN** (`GateViewModel.kt:320-325`) |
| Vendor deduct: `findCard -> getCardType -> wajib cardType 3/4 -> mddTicketingDeductJNI`; `iArr2[0]` = saldo **sesudah** deduct | **PROVEN** (corpus `.corpus/mifare_mdd_lib/MifareTicketingV2.java`) |

**Arah yang direkomendasikan:** samakan `deduct()` dengan `topUp()` -- dual-path (native dulu, DECARD sebagai fallback), pattern-nya sudah ada dan sudah terbukti di device. Bukan menulis ulang, tapi mengaktifkan jalur yang sudah ada.

**Alternatif yang ditolak:** (a) *bikin fungsi deduct baru di gate* -- menduplikasi `CardService` plus logika UID/rollback yang sudah ada; (b) *pakai jalur DECARD lalu memperbaikinya* -- `dc_write_hex` sudah terbukti gagal di semua kartu, dan memperbaiki jalur itu = reimplementasi write value block sendiri, jauh lebih besar dari mengaktifkan `mddTicketingDeductJNI` yang sudah ter-wrap.

---

## 🎯 Sebelum vs Sesudah

| Item | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Jalur potong di kartu | `CardService.deduct()` -> DECARD `dc_write_hex` -> **gagal `FFFF`** | Native `mddTicketingDeductJNI` (default), DECARD hanya fallback |
| Harga gerbang | `GateFeeCache.fee` = **0** (sync tak pernah jalan) | `gate/sync` -> `product_price` -> `GateFeeCache.save()` |
| Tap saat harga belum diketahui | `require(amount>0)` -> exception generik | **Fail-closed**: tolak tap, palang tetap tertutup, pesan jelas |
| Verifikasi saldo setelah deduct | Tidak ada (vendor juga tidak) | `saldo_sebelum - amount == saldo_sesudah`, selisih -> gagal keras |
| Kartu non-venue | Tidak difilter di sisi device | `cardType` 3/4 dicek (ikut aturan vendor) |
| Laporan ke server saat online | Sudah ada (`api/v1/deduct`) | Tetap, tidak berubah |
| Laporan ke server saat offline | **Hanya log** -- transaksi hilang | Antrean Room lokal -> flush `api/v1/sync/batch` |
| Double-debit saat retry | Berisiko (key `deduct:` vs `sale:` berbeda) | Satu namespace key `deduct:{reff_no}` untuk online & offline |

---

## 🗃️ Database

**Tidak ada migrasi baru.** Tabel & kolom yang dipakai sudah ada:

| Tabel | Kolom dipakai | Status |
|:--|:--|:--|
| `card_transactions` | `idempotency_key` (unique per merchant) | Sudah ada -- dipakai untuk anti double-debit |
| `card_transactions` | `transaction_type` = `deduct` | Sudah ada di CHECK constraint |
| `cards` | `balance_cached` | Di-update oleh `CardLedger::debit` |
| `card_balances` | `prev_balance`,`last_balance`,`diff` | Di-update oleh ledger |
| `device_sync_batches` | `batch_ref` (idempotensi level batch) | Sudah ada |
| `offline_queue` (Room, device) | `type`,`card_number`,`amount`,`reff_no`,`batch_ref`,`state` | Sudah ada di `:shared`, **belum dipakai** |

Hanya **satu perubahan backend** (bukan migrasi): menambah konstanta tipe item antrean `deduct` di `SyncBatchService` supaya key idempotensi offline **sama** dengan key online (`deduct:{reff_no}`). Detail di Task 4.1.

---

## 🖥️ Tampilan

Tidak ada layar baru. Yang berubah hanya **pesan error dan status** yang tampil di gate:

```
SEBELUH (harga 0):
+------------------------------+
|  ! Gagal memproses kartu:     |  <- exception generik, tak informatif
|    Requirement failed:        |
|    Nominal potong harus > 0   |
+------------------------------+

SESUDAH:
+------------------------------+
|  X Gerbang menolak tap.       |
|  Harga gerbang belum diketahui|  <- fail-closed, palang tetap tertutup
|  (sync master gagal).         |
+------------------------------+

+------------------------------+
|  X Kartu tidak bisa dipakai.  |
|  Jenis kartu tidak dikenali   |  <- cardType bukan 3/4
+------------------------------+

+------------------------------+
|  OK Saldo dipotong.            |
|  Sisa saldo: Rp 45.000         |
|  Laporan: terkirim / dalam     |
|  antrean (akan dikirim ulang)  |  <- antrean offline, jujur ke user
+------------------------------+
```

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | ⚠️ `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt` | Tambah `deductWithOutcome(sessionId, amount, before)` ke `NativeCardEngine` + implementasi di `MddNativeEngine`; ubah `NativeTopUpOperations.deduct` jadi menerima `before` dan memverifikasi `before - amount == after` |
| 2 | `device-apps/bridge/src/main/java/id/mdd/ticketing/bridge/card/CardService.kt` | `deduct()` jadi dual-path (native -> fallback DECARD); tambah `deductNative()`; `deductDecard()` cek UID **sebelum** tulis (parity dengan fix F8.2e di `topUpDecard`) |
| 3 | `device-apps/bridge/src/test/java/id/mdd/ticketing/bridge/card/CardServiceNativeTopUpTest.kt` | Update fake `NativeCardEngine` (method interface baru) |
| 4 | `device-apps/bridge/src/test/java/id/mdd/ticketing/bridge/card/CardServiceNativeDeductTest.kt` | **BARU** -- test jalur deduct native (fake port, tanpa perangkat) |
| 5 | `device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/GateCardCoordinator.kt` | Guard fail-closed saat `feeProvider() <= 0` (tolak tap sebelum sentuh kartu) |
| 6 | `device-apps/gate/src/main/java/id/mdd/ticketing/gate/ui/GateViewModel.kt` | Sync master saat start -> harga; `enqueue` beneran saat sync server gagal (ganti log-only) |
| 7 | `device-apps/gate/src/main/java/id/mdd/ticketing/gate/MainActivity.kt` | Wire `feeSaver` (Context) + `SyncManager`/`SyncApi` ke ViewModel |
| 8 | `device-apps/gate/build.gradle.kts` | Tambah `room-runtime` + `room-ktx` (Room ada di `:shared` tapi tidak terekspor transitif) |
| 9 | `backend/app/Services/Sync/SyncBatchService.php` | Tambah `TYPE_DEDUCT` -> ledger `deduct`, delta negatif, key `deduct:{reff_no}` |
| 10 | `backend/tests/Feature/Sync/SyncApiTest.php` | Test item `deduct`: memotong saldo, idempoten, sama dengan jalur online |
| 11 | `device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/GateCardCoordinatorTest.kt` | Test fail-closed saat fee = 0 |

⚠️ **File #1 overlap dengan sesi provisioning kartu stok.** Aturan di Fase 0.

---

## 📋 Urutan Eksekusi

### Fase 0 -- Baseline & cek kepribadian tenant (30 menit, read-only)

**Tujuan:** kunci angka baseline, konfirmasi batas aman, dan pastikan tidak bentrok dengan sesi provisioning yang sedang jalan.

**Step 1 -- Baseline test (wajib, sebelum ubah apa pun)**

```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export PATH=/home/hype_amd/gradle-8.13/bin:$PATH
gradle :shared:test :loket:test :card-reader-vendor:test :gate:test :bridge:test --console=plain
cd ../backend && php artisan test
```

Expected: suite hijau. **Catat jumlah test yang lulus** -- itu pembanding wajib di Fase 5.

**Step 2 -- Baca `PrepaidContext::fromRequest`** (merchant & tenant)

```bash
grep -rn "class PrepaidContext" -A 40 backend/app/
```

Expected: merchant & terminal diturunkan dari **device credential**, bukan dari payload `mid`. Kalau ternyata dari payload -> **temuan keamanan**, laporkan terpisah (jangan diperbaiki diam-diam di plan ini).

**Step 3 -- Cek overlap dengan sesi provisioning**

```bash
cd /home/hype_amd/workspace/ticketing-wahana && git status --porcelain && git log --oneline -3
```

**Gerbang Fase 0 -- semua verdict sudah punya konsekuensi di dalam plan:**

| Verdict | Konsekuensi |
|:--|:--|
| Semua test hijau | Lanjut Fase 1 |
| Ada test gagal **sebelum** perubahan | Catat sebagai pre-existing, laporkan terpisah, **lanjut** Fase 1 (jangan diperbaiki di sini) |
| `PrepaidContext` dari payload (temuan keamanan) | **Tetap lanjut** Fase 1-4, tapi tambahkan Task 4.3 (wajib device-auth di `api/v1/deduct`) sebelum Fase 5 |
| Working tree dirty dari sesi provisioning | **Tunggu** commit sesi provisioning (file #1 sama), lalu rebase. Fase 1-3 boleh jalan karena tidak menyentuh file #1 |

**Step 4 -- Commit**

```bash
git commit --allow-empty -m "docs(plan): plan fungsi deduct gate - baseline fase 0"
```

---

### Fase 1 -- Harga gerbang + fail-closed (60 menit, repo-only)

**Tujuan:** gerbang tahu harga yang benar dan menolak tap bila harga belum diketahui. Ini prasyarat -- tanpa ini, potong selalu salah nominal.

**Task 1.1 -- Test fail-closed (RED)**

`device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/GateCardCoordinatorTest.kt` -- tambah:

```kotlin
@Test
fun `fee nol - tap ditolak sebelum kartu disentuh`() {
    val fake = FakeCardService()
    val coordinator = GateCardCoordinator(
        cardService = fake,
        feeProvider = { 0 },
        openBarrier = { true },
        deviceReady = { true },
    )

    val outcome = coordinator.processTap()

    assertTrue(outcome.state is CardGateState.Error)
    assertEquals(0, fake.deductCalls)      // kartu TIDAK boleh disentuh
    assertFalse(coordinator.canOpenBarrier(outcome))
}
```

**Step 2 -- Jalankan, harus GAGAL**

```bash
cd device-apps && export PATH=/home/hype_amd/gradle-8.13/bin:$PATH
gradle :gate:test --tests '*GateCardCoordinatorTest*' --console=plain
```
Expected: FAIL -- belum ada guard fee.

**Step 3 -- Implementasi guard**

`GateCardCoordinator.kt`, di `processTap()`, **sebelum** `cardService.read(...)`:

```kotlin
val fee = feeProvider()

// Harga 0 = "belum diketahui" (lihat GateFeeCache). Potong 0 = saldo
// tidak berkurang tapi palang terbuka => pelanggan masuk gratis.
if (fee <= 0) {
    return TapOutcome(
        state = CardGateState.Error(
            code = TicketingCode.ERROR_UNKNOWN,
            message = "Harga gerbang belum diketahui - gerbang menolak tap. " +
                "Sync master gagal atau belum pernah dijalankan.",
            stage = CardStage.DEVICE_KEY,
        ),
        fee = fee,
    )
}
```

**Step 4 -- Lanjut, harus LULUS** -> `gradle :gate:test --tests '*GateCardCoordinatorTest*'`

**Task 1.2 -- Sync harga saat app start**

`GateViewModel`: tambah parameter `feeSaver: (Int) -> Unit = {}` dan fungsi:

```kotlin
suspend fun refreshMasterFee() {
    val result = repository.sync(GateSyncRequest(terminal = terminal))
    if (result is GateRepository.Result.Success) {
        val price = result.data.productPrice
        if (price > 0) feeSaver(price) else Log.w("GateViewModel", "product_price=0 - harga tidak disimpan")
    }
}
```

`MainActivity`: pada `LaunchedEffect(Unit)` yang sudah ada, tambahkan `vm.refreshMasterFee()`; factory menyuplai `feeSaver = { GateFeeCache.save(applicationContext, it) }`.

**Step 5 -- Test**: `GateViewModel` (fakes `GateRepository`) -- `sync` sukses dengan `productPrice = 25000` -> `feeSaver` dipanggil dengan `25000`; `productPrice = 0` -> `feeSaver` **tidak** dipanggil.

**Step 6 -- Commit**

```bash
git add device-apps/gate device-apps/shared
git commit -m "feat(gate): sync harga gate dari gate/sync + fail-closed saat fee 0"
```

---

### Fase 2 -- Jalur native deduct (90 menit, repo-only, TDD)

**Tujuan:** `CardService.deduct()` memotong lewat `mddTicketingDeductJNI` -- jalur yang terbukti berhasil untuk top-up.

> ⚠️ **File #1 (`MddNativeEngine.kt`) di-touch di fase ini.** Bila Fase 0 menemukan working tree dirty, **tunggu commit sesi provisioning lalu `git pull --rebase`** sebelum mulai.

**Task 2.1 -- Tambah kontrak interface (RED)**

`MddNativeEngine.kt`, interface `NativeCardEngine`:

```kotlin
/**
 * Potong saldo + hasil kaya, dengan saldo sebelum diketahui.
 *
 * Aturan vendor (`MifareTicketingV2.deductBalanceCardTask`):
 * saldo SEBELUM dikurangi `amount`; `blocks[0]` = saldo SESUDAH.
 */
fun deductWithOutcome(sessionId: Int, amount: Int, before: Int?): TopUpOutcome
```

Implementasi di `MddNativeEngine` (mengikuti `topUpWithOutcome`):

```kotlin
override fun deductWithOutcome(sessionId: Int, amount: Int, before: Int?): TopUpOutcome {
    val port = nativeTopUpPort()
        ?: return TopUpOutcome(ok = false, balance = null, report = null,
            errorCode = 0, error = "library ticketing belum aktif")
    val outcome = withCardLock {
        NativeTopUpOperations(port).deduct(sessionId, amount, before)
    }
    if (outcome.ok) outcome.balance?.let { knownBalance = it }
    else Log.w(TAG, "deduct gagal: ${outcome.error}")
    return outcome
}
```

`NativeTopUpOperations.deduct` -- **ubah aturan verifikasi** (sekarang `before = null, verifyBalance = false`):

```kotlin
/**
 * Potong saldo + verifikasi mismatch.
 *
 * Untuk DEDUCT aturannya berlawanan dengan top-up:
 *   `saldo_sebelum - amount == saldo_sesudah`
 *   (vendor `deductBalanceCardTask` tidak memverifikasi; kita fail-closed).
 */
fun deduct(sessionId: Int, amount: Int, before: Int?): MddNativeEngine.TopUpOutcome =
    execute(before, amount, verifyBalance = true, verify = ::verifyDeduct) { blocks, strings, status ->
        port.deduct(sessionId, amount, blocks, strings, status)
    }

private fun verifyDeduct(before: Int, after: Int, amount: Int): Boolean =
    before.toLong() - amount.toLong() == after.toLong()
```

`execute()` signature gaining parameter `verify: (Int, Int, Int) -> Boolean` (default `::verifyBalance`).

**Step 2 -- Jalankan test yang sudah ada**

```bash
gradle :card-reader-vendor:test :bridge:test --console=plain
```
Expected: FAIL -- fake `NativeCardEngine` di `CardServiceNativeTopUpTest` belum punya method baru.

**Step 3 -- Update fake** di `CardServiceNativeTopUpTest.kt` (tambah `deductWithOutcome` ke fake).

**Task 2.2 -- `CardService.deduct` dual-path**

`CardService.kt`:

```kotlin
fun deduct(
    amount: Int,
    timeoutMs: Int = 5000,
    block: Int? = null,
    expectedUidHex: String? = null,
): CardRead {
    val native = nativeEngine
    val payload = native?.let { nativePayloadProvider() }

    // Tanpa engine native ATAU tanpa payload venue => jalur lama (DECARD).
    if (native == null || payload.isNullOrBlank()) {
        return deductDecard(amount, timeoutMs, block, expectedUidHex)
    }
    return deductNative(native, payload, amount, timeoutMs, block, expectedUidHex)
}
```

`deductNative()` -- **meniru `topUpNative` persis** (baca -> cek UID -> native -> mismatch -> lepas kartu):

```kotlin
private fun deductNative(
    native: NativeCardEngine,
    payload: String,
    amount: Int,
    timeoutMs: Int,
    block: Int?,
    expectedUidHex: String?,
): CardRead {
    require(amount > 0) { "Nominal potong harus > 0" }
    val targetBlock = block ?: MifareLayout.MAIN_VALUE_BLOCK

    // (a) Baca saldo SEBELUM potong => `before` diketahui + UID terkunci
    val before = session.readBalance(timeoutMs, targetBlock)
    val uidHex = before.handle.uidHex()
    assertUidMatches(uidHex, expectedUidHex)

    // (b) Native deduct WAJIB di dalam sesi vendor yang sudah dibuka.
    val outcome: TopUpOutcome = try {
        native.withExclusiveAccess {
            val opened = native.openVendorSession(payload)
            if (!opened.ok) {
                throw CardException(
                    CardException.MIFARE_WRITE,
                    "Sesi kartu vendor gagal dibuka: ${opened.error ?: "tidak diketahui"}",
                )
            }
            native.deductWithOutcome(nativeSessionId(), amount, before.balance)
        }
    } finally {
        runCatching { native.releaseCard() }
    }

    if (!outcome.ok) {
        throw CardException(
            CardException.MIFARE_WRITE,
            "Deduct native gagal: ${outcome.error ?: "tidak diketahui"}",
        )
    }

    val newBalance = outcome.balance
        ?: throw CardException(CardException.MIFARE_WRITE, "Deduct native tidak mengembalikan saldo")

    // (c) Cek mismatch: saldo SEBELUM - amount == saldo SESUDAH
    if (newBalance.toLong() != before.balance.toLong() - amount.toLong()) {
        throw CardException(
            CardException.MIFARE_WRITE,
            "Mismatch saldo setelah deduct native (sebelum ${before.balance}, " +
                "sesudah $newBalance, potong $amount)",
        )
    }

    verifyUidAfterNative(expectedUidHex, targetBlock)

    return CardRead(uidHex = uidHex, balance = newBalance, counter = before.counter)
}
```

`deductDecard()` -- tambahkan cek UID **sebelum** tulis (parity dengan `topUpDecard`, bug F8.2e):

```kotlin
private fun deductDecard(
    amount: Int,
    timeoutMs: Int,
    block: Int?,
    expectedUidHex: String?,
): CardRead {
    if (expectedUidHex != null) {
        val before = session.readBalance(timeoutMs, block ?: MifareLayout.MAIN_VALUE_BLOCK)
        assertUidMatches(before.handle.uidHex(), expectedUidHex)
    }
    val balance = if (block != null) {
        session.deduct(amount, timeoutMs = timeoutMs, block = block)
    } else {
        session.deduct(amount, timeoutMs = timeoutMs)
    }
    assertUidMatches(balance.handle.uidHex(), expectedUidHex)
    return CardRead(
        uidHex = balance.handle.uidHex(),
        balance = balance.balance,
        counter = balance.counter,
    )
}
```

**Task 2.3 -- Test (BARU)** `CardServiceNativeDeductTest.kt`:

| Test | Ekspektasi |
|:--|:--|
| native deduct dipanggil dengan amount benar | port menerima `amount` |
| saldo-before dikurangi amount = saldo-after | `before=50000, amount=25000, after=25000` -> sukses |
| mismatch saldo -> exception | `after=50000` (tidak berkurang) -> `CardException` |
| UID tidak cocok -> exception sebelum tulis | port `deduct` **tidak** dipanggil |
| native gagal (`ok=false`) -> exception | `CardException` |
| payload venue kosong -> fallback DECARD | port native tidak dipanggil |

**Step 4 -- Jalankan**

```bash
gradle :card-reader-vendor:test :bridge:test :gate:test --console=plain
```
Expected: semua hijau, jumlah test >= baseline + 6.

**Step 5 -- Commit**

```bash
git add device-apps/card-reader-vendor device-apps/bridge
git commit -m "feat(card): deduct lewat native vendor (mddTicketingDeductJNI) + verifikasi mismatch saldo"
```

---

### Fase 3 -- Filter jenis kartu + pesan error (45 menit, repo-only)

**Tujuan:** kartu non-venue (mis. kartu stok yang belum diprovisioning) ditolak dengan pesan jelas, bukan gagal diam-diam.

**Task 3.1** -- `MddNativeEngine` menyimpan `cardType` hasil `findCardJNI` (dipakai juga oleh vendor untuk gate 3/4) lalu `CardService.deductNative` menolak bila bukan 3 atau 4:

```kotlin
// Vendor: kartu venue (3) & master (4) boleh deduct.
if (cardType != 3 && cardType != 4) {
    throw CardException(
        CardException.WRONG_CARD_TYPE,
        "Jenis kartu tidak dikenali (tipe $cardType) - kartu venue/master saja",
    )
}
```

**Task 3.2** -- pesan error di `GateCardCoordinator`/`GateViewModel` dibedakan: `WRONG_CARD_TYPE` -> "Kartu tidak bisa dipakai di gerbang"; `MIFARE_WRITE` -> "Gagal memotong saldo - hubungi teknisi"; `INSUFFICIENT_FUND` -> "Saldo tidak cukup".

**Task 3.3** -- test: cardType 1/2/5 -> ditolak, port deduct tidak dipanggil.

```bash
gradle :bridge:test :gate:test --console=plain
git commit -m "feat(card): tolak kartu non-venue di deduct + pesan error per jenis kegagalan"
```

---

### Fase 4 -- Laporan server & antrean offline (90 menit, repo + backend)

**Tujuan:** potong saldo di kartu **tidak pernah hilang** dari pembukuan server, baik online maupun offline, dan tidak bisa dobel potong.

**Task 4.1 -- Backend: tipe antrean `deduct`**

`backend/app/Services/Sync/SyncBatchService.php`:

```php
public const TYPE_DEDUCT = 'deduct';

// di LEDGER_TYPE:
self::TYPE_DEDUCT => 'deduct',

// di $delta match:
self::TYPE_DEDUCT => -$amount,
```

Effect: item antrean `deduct` memakai `idempotency_key = 'deduct:' . $reff_no` -- **sama** dengan `TopupService::deduct` (line 186). Akibatnya: tap yang online sukses lalu di-retry lewat antrean offline -> server menemukan transaksi yang sudah ada -> **tidak dobel potong**. (Perhatikan: `sale` memakai key `sale:` -- sengaja dipisah dari `deduct:`; memakai `sale` untuk gate akan membuka risiko double-debit.)

**Task 4.2 -- Backend test** `backend/tests/Feature/Sync/SyncApiTest.php`:

```php
public function test_item_deduct_memotong_saldo_dan_idempoten(): void
{
    // item deduct -> saldo turun, balance_cached ikut turun
    // item deduct dengan reff_no sama -> saldo TIDAK turun lagi
    // reff_no sama via endpoint prepaid /deduct -> juga tidak dobel
}
```

```bash
cd backend && php artisan test --filter=Sync
```

**Task 4.3 -- (hanya kalau Fase 0 menemukan temuan tenant) Device-auth untuk `api/v1/deduct`**

`backend/routes/prepaid.php`: `Route::post('/deduct', ...)` -> tambahkan `->middleware('device.auth')` **hanya** kalau `PrepaidContext::fromRequest` ternyata memercayai payload `mid`. Kalau tidak -- **lewati task ini** dan tulis di laporan sebagai temuan terpisah.

**Task 4.4 -- Device: Room + enqueue beneran**

`device-apps/gate/build.gradle.kts`:

```kotlin
implementation(libs.room.runtime)
implementation(libs.room.ktx)
```

`GateViewModel`: ganti blok log-only dengan antrean sungguhan -- perlu `SyncManager` + `SyncApi` di-wire dari `MainActivity` (Retrofit sudah ada di sana):

```kotlin
private suspend fun syncDeductToServer(tap: GateCardCoordinator.TapOutcome) {
    val sync = deductSync ?: return
    val uid = tap.uidHex.orEmpty()
    if (uid.isBlank()) return

    val reffNo = reffNoFactory(uid)          // SEBELUM request, dipakai ulang saat retry

    val queued = runCatching {
        GateDeductSyncPolicy.reportDeduct(sync, tap, reffNo)
    }.getOrElse { true }

    if (queued) {
        // ANTREAN OFFLINE - bukan cuma log.
        syncQueue?.enqueue(
            type = SyncItemType.DEDUCT,       // "deduct"
            cardNumber = uid,
            amount = tap.fee,
            reffNo = reffNo,
            batchRef = "GATE-${System.currentTimeMillis()}",
        )
        syncQueue?.flush()                    // coba kirim sekarang juga
    }
}
```

`SyncManager.enqueue` + `flush` sudah ada (`:shared`) -- tinggal dipakai.

**Task 4.5 -- Test**: `GateViewModel` dengan `deductSync` fake yang selalu gagal -> item masuk antrean dengan `reff_no` yang **sama** dengan percobaan online (bukti anti double-debit).

```bash
gradle :gate:test :shared:test --console=plain && cd backend && php artisan test
git commit -m "feat(sync): antrean offline deduct di gate + tipe item deduct idempoten di server"
```

---

### Fase 5 -- Uji perangkat & rekonsiliasi (60 menit, field work)

> **Gerbang fisik Fase 5:** tablet T2mini (ADB TCP `192.168.1.22:5555`) + reader DECARD USB + **kartu venue `54082C39`** (saldo known 100.000, `cards.id=12`).
> **Blokir:** sesi provisioning kartu stok juga memakai tablet & reader => **Fase 5 baru jalan setelah sesi provisioning selesai** (atau setelah Aji mengoordinasikan giliran). Kartu `54082C39` juga dipakai LOKET.
> **Nilai addresses/credential tidak ditulis di plan ini** -- diambil dari `device-apps/tools/run_activation_54082C39.sh` saat eksekusi.

**Step 1 -- Build APK gate**

```bash
cd device-apps && export PATH=/home/hype_amd/gradle-8.13/bin:$PATH
gradle :gate:assembleDebug --console=plain
```
Expected: `device-apps/gate/build/outputs/apk/debug/gate-debug.apk` (perhatikan: **APK gate belum pernah di-build** -- folder outputs masih kosong).

**Step 2 -- Install ke tablet**

```bash
bash device-apps/tools/run_activation_54082C39.sh   # runner precedent (isi ADB device & app)
```
Expected: APK terpasang.

**Step 3 -- Uji deduct nyata**

1. `gate/sync` dijalankan -> harga tampil di log `GateFeeCache` (nilai > 0).
2. Kartu `54082C39` tap -> log harus memuat: `deductWithOutcome` dipanggil, saldo 100.000 -> 100.000 - harga, MAC valid, counter naik 1.
3. **Uji negatif wajib (bukan opsional):** tap **lagi** -> saldo berkurang lagi (dua tap = dua rides, memang harus potong 2x) **tetapi** `balance_cached` di server naik **satu** per tap -- buktikan lewat `GET /api/v1/card-validation` atau query `cards.balance_cached`.
4. **Uji saldo kurang:** tap kartu dengan saldo < harga -> `InsufficientFund`, **palang tidak boleh terbuka**.
5. **Uji palang gagal:** matikan palang -> potong berhasil => refund ke kartu; saldo kembali ke nilai awal (verifikasi saldo kartu, bukan cuma log).
6. **Uji offline:** matikan jaringan tablet -> tap -> saldo terpotong di kartu, laporan masuk antrean, UI jujur menyebut "dalam antrean".
7. Nyalakan jaringan -> flush -> `cards.balance_cached` **sama** dengan saldo kartu (selisih 0).

**Step 4 -- Bersihkan saldo uji**

Gunakan `MddNativeEngine.resetCardBalance()` (hanya saldo; persona/expiry/regDb tidak disentuh) -- **hanya** kalau kartu uji memang bukan kartu operasional. Kalau kartu `54082C39` dipakai LOKET secara operasional, **jangan** di-reset; catat saldo akhir dan serahkan ke Aji.

**Step 5 -- Rekonsiliasi**

```bash
cd backend && php artisan tinker --execute="
  \$c = App\Models\Card::find(12);
  dump(['balance_cached' => \$c->balance_cached]);
"
```
Expected: `balance_cached` == saldo fisik kartu.

**Step 6 -- Test akhir + commit**

```bash
cd device-apps && gradle :shared:test :loket:test :card-reader-vendor:test :gate:test :bridge:test --console=plain
cd ../backend && php artisan test
git commit -m "test(gate): bukti field deduct native + rekonsiliasi saldo"
```

---

## 📌 AMENDMENT 1 — 16 Des 2026 (hasil eksekusi Fase 0)

**Fase 0 SELESAI.** Semua langkah dijalankan, semua verdict sudah punya konsekuensi.

### Baseline terukur (wajib — pembanding Fase 5)

| Suite | Angka | Status |
|:--|:--|:--|
| `device-apps` — `shared` | **178** test, 0 failure | ✅ hijau |
| `device-apps` — `loket` | **57** test, 0 failure | ✅ hijau |
| `device-apps` — `card-reader-vendor` | **138** test, 0 failure | ✅ hijau |
| `device-apps` — `gate` | **65** test, 0 failure | ✅ hijau |
| `device-apps` — `bridge` | **91** test, 0 failure | ✅ hijau |
| **TOTAL device-apps (unik)** | **529** test | ✅ `BUILD SUCCESSFUL in 4m 39s` |
| `backend` | **630 passed (2451 assertions)** | ✅ hijau, 324.09s |

> ⚠️ Angka device-apps dihitung **per variant** (debug + release jalan dua kali). Angka unik = 529. Kalau nanti dihitung total mentah, hasilnya **1058** (= 529 x 2) — itu duplikasi, **bukan** addition.

### Verdict Fase 0

| Gerbang | Verdict | Konsekuensi yang dijalankan |
|:--|:--|:--|
| Semua test hijau | ✅ Ya | Lanjut Fase 1 |
| Test gagal sebelum perubahan | ✅ Tidak ada | — |
| `PrepaidContext` dari payload | ⚠️ **YA — temuan keamanan terkonfirmasi** | **Task 4.3 AKTIF** (lihat bawah) |
| Working tree dirty | ⚠️ Ya — **dari sesi provisioning** (`RawApduWriteProbe.kt` + testnya) | File #1 (`MddNativeEngine.kt`) **bersih** ⇒ Fase 2 aman jalan. Yang dirty **tidak boleh** di-commit oleh sesi ini |

### Temuan keamanan terkonfirmasi (Task 4.3 menjadi WAJIB, bukan opsional)

`backend/app/Services/Prepaid/PrepaidContext.php:26-63` — `fromRequest()` **membaca `mid` dari payload** (`$payload['mid'] ?? $payload['bid']`), lalu mencari merchant berdasarkan kode itu. `backend/routes/prepaid.php:21` — `Route::post('/deduct', ...)` **tidak** memakai middleware `device.auth` (bandingkan `/card/register` & `/key-ceremony` yang memakainya, baris 31-37).

Artinya: siapa pun yang bisa memanggil `POST /api/v1/deduct` dengan `mid` milik tenant lain bisa memotong saldo kartu tenant itu. `AuthenticateDevice` (yang ada di `bootstrap/app.php:70`) sudah mendukung `tid` dari body (`resolveTerminalCode` baris 253: `['terminal','gate_id','terminal_code','tid']`) **dan** header `X-Terminal`, dan `ApiClientFactory.DeviceHeaderInterceptor` sudah mengirim `X-Device-Token`. Device gate sudah mengirim `tid` di body `DeductPrepaidRequest` ⇒ **menambah `device.auth` ke `/deduct` tidak breaking device** — header token sudah dikirim, dan `tid` sudah ada di body.

> Catatan: `require_device_token` default `true` (`config('gate.require_device_token', true)`). Device yang belum punya token tertoken hash akan ditolak — harus dicek device gate sungguhan saat eksekusi Task 4.3 (bagian Fase 5).

### Koreksi minor terhadap isi plan (hasil baca kode langsung)

1. **`GateCardCoordinatorTest` tidak punya `FakeCardService`** — test memakai `FakeCardReader` (fake `CardReader` + `CardService` nyata di atasnya). Test fail-closed fee-0 harus dibuat dengan pola `FakeCardReader`, bukan `FakeCardService`. Cara asserting "kartu tidak disentuh" = `FakeCardReader` tidak merekam panggilan tulis.
2. **`CardGateState.Error(code, message, stage)`** — signature-nya `stage: CardStage`, bukan `operation`. `CardStage` punya: `READ`, `DEDUCT`, `BARRIER`, `RECORD`, `ROLLBACK`. Untuk guard fee-0 dipakai `CardStage.READ` (tap ditolak sebelum menyentuh kartu).
3. **`GateRepository.sync()` mengembalikan `GateResult<GateSyncData>`** (`GateResult.Success(data)` / `GateResult.Failure(code, message)`), bukan `Result.Success`. Penyesuaian di Task 1.2.
4. **`GateViewModel` sudah punya `terminal: String`** sebagai constructor param ⇒ `GateSyncRequest(terminal = terminal)` tidak perlu param baru.
5. **`GateFeeCache.load(applicationContext)`** dipanggil di `MainActivity:60` — pola untuk `save` sudah ada di file yang sama.

---

## 📌 AMENDMENT 2 — 16 Des 2026 (hasil eksekusi Fase 1)

**Fase 1 SELESAI.** Commit `cd68a64`. Semua task plan dikerjakan, TDD merah→hijau.

### Yang dikerjakan

| Task | Status | Bukti |
|:--|:--|:--|
| Task 1.1 — RED test fail-closed fee-0 | ✅ | Gagal compile: `GATE_FEE_NOT_READY` belum ada → RED terbukti |
| Task 1.1 — GREEN guard fee-0 | ✅ | `GateCardCoordinatorTest` 13 testcase, 0 failure |
| Task 1.2 — sync harga saat app start | ✅ | `GateViewModelFeeTest` 4 testcase, 0 failure |
| Gate suite penuh | ✅ | 70 test, 0 failure (baseline 65, **+5**) |
| device-apps suite penuh | ✅ | **BUILD SUCCESSFUL**, 536 unik, 0 failure |
| Backend kontrak `gate/sync` | ✅ | `GateApiTest` **35 passed (100 assertions)** |
| Backend suite penuh | ✅ | lihat tabel di bawah |

### Angka test (per variant — JANGAN dijumlahkan mentah)

| Modul | Baseline | Fase 1 | Δ | Sumber |
|:--|--:|--:|--:|:--|
| `shared` | 178 | 178 | +0 | baseline |
| `loket` | 57 | 57 | +0 | baseline |
| `card-reader-vendor` | 138 | 140 | **+2** | ⭐ **bukan saya** — sesi provisioning (probe native) |
| `gate` | 65 | **70** | **+5** | ✅ saya (1 coordinator + 4 viewmodel) |
| `bridge` | 91 | 91 | +0 | baseline |
| **TOTAL** | 529 | **536** | **+7** | +5 saya, +2 sesi lain |

### File yang berubah (6 file, semua milik sesi ini)

| File | Perubahan |
|:--|:--|
| `shared/.../api/TicketingCode.kt` | + `GATE_FEE_NOT_READY = 20491` (kode lokal, tidak pernah dikirim ke server) |
| `gate/.../domain/GateCardCoordinator.kt` | + guard fee-0 **sebelum** kartu disentuh (26 baris) |
| `gate/.../ui/GateViewModel.kt` | + `feeSaver` param, + `refreshMasterFee()` (40 baris) |
| `gate/MainActivity.kt` | + `LaunchedEffect { vm.refreshMasterFee() }`, + `feeSaver` wiring (10 baris) |
| `gate/.../test/.../GateCardCoordinatorTest.kt` | + 1 test fee-0 |
| `gate/.../test/.../GateViewModelFeeTest.kt` | **BARU** — 4 test sync harga |

> ✅ **Semua 6 file ini BERSIH dari checksum-pin** `SharedCodeIntegrityTest`
> (file ter-pin: `CardService.kt`, `CardGateFlow.kt`, `GateBarrierProtocol.kt`,
> `CardKeys.kt`, `CardReader.kt`, `MifareCardSession.kt`, `MifareLayout.kt`,
> `ValueBlock.kt`, `ValueBlockCrc.kt`, `TripleDes.kt`).

### Koreksi terhadap isi plan (hasil eksekusi — plan dikoreksi, bukan reality)

1. **`FakeCardService` TIDAK ADA** di repo. Test memakai `FakeCardReader` (fake
   `CardReader` + `CardService` nyata di atasnya). Cara asserting "kartu tidak
   disentuh" = `reader.calls.isEmpty()`.
2. **`TicketingCode.ERROR_UNKNOWN` TIDAK CUKUP.** Plan pakai kode generik —
   diganti kode khusus `GATE_FEE_NOT_READY = 20491` (pola sama dengan
   `DEVICE_KEY_NOT_READY = 20490` dari Sesi B).
3. **`stage = CardStage.DEVICE_KEY` SALAH maknanya.** `DEVICE_KEY` = "kunci
   perangkat belum terverifikasi". Harga belum diketahui bukan urusan kunci ⇒
   dipakai `CardStage.READ` (tap ditolak di tahap sebelum baca kartu).
4. **`GateRepository.Result.Success` → `GateResult.Success`** (sealed interface
   `GateResult<T>` di `gate/data/GateRepository.kt`, bukan `Result` Kotlin).
5. **`refreshMasterFee()` bukan `suspend`** — dibuat `fun` yang memakai
   `viewModelScope.launch`, supaya bisa dipanggil dari `LaunchedEffect`
   tanpa suspend. Pattern sama dengan `refreshKeyReadiness()`.
6. **Test `GateViewModel` fakes `GateApi`, bukan `GateRepository`** —
   `GateRepository` adalah class konkret (bukan interface) yang membungkus
   `GateApi`. Jadi fake dibuat di level Retrofit interface.
7. **`GateCode.OK = 200`** (bukan 0). Test fake awalnya pakai `code = 0` ⇒
   dianggap gagal ⇒ 1 test merah. Sudah diperbaiki ke `GateCode.OK`.
8. **`GateFeeCache.save(context, newFee)` sudah menolak `newFee <= 0`** sendiri
   ⇒ `refreshMasterFee()` juga memeriksa `price > 0` (double guard, defense in depth).

### Rantai server yang sudah diverifikasi end-to-end (bukan asumsi)

```
device  GateSyncRequest(terminal = settings.tid)      // tid = "Kode terminal/gerbang"
   ↓  HTTP POST dolan/v1/gate/sync   [middleware: device.auth + throttle:device]
backend AuthenticateDevice::resolveTerminalCode → 'terminal' → Terminal::where('terminal_code')
   ↓
backend GateController::sync → 'product_price' => (int) ($price?->price ?? 0)
   ↓  RC_OK = 200  ==  device GateCode.OK = 200  ✅
device  GateSyncData.productPrice → feeSaver → GateFeeCache.save(ctx, price)
   ↓
gate    feeProvider = { GateFeeCache.fee } → guard fee-0
```

Verifikasi tambahan:
- Nama field backend **identik** dengan `@SerialName` di `GateSyncData` (17 field).
- `ApiClientFactory` ⇒ `ignoreUnknownKeys = true` (field baru server aman).
- `GateApiTest::test_sync_product_price_and_enable_mdd_card_are_integers`
  sudah mengunci `product_price` = `50000` (integer) — **kontrak server sudah ada**.
- Route `dolan/v1/gate/sync` **sudah** memakai `device.auth` + `throttle:device`.

### ⚠️ Temuan flaky (bukan regresi — tapi wajib dicatat)

`shared` → `CardReaderPollerTest > kartu dicabut lalu ditarik lagi menghasilkan
callback baru` **gagal sesaat** saat suite penuh berjalan paralel:
`expected:<2> but was:<1>`.

Bukti itu flaky, bukan regresi:
- File test **tidak saya ubah**; tidak ada hubungannya dengan `TicketingCode`
  / `GateCardCoordinator` / `GateViewModel`.
- Isolasi: **3× debug + 2× release ⇒ BUILD SUCCESSFUL** semua.
- Suite penuh berikutnya: **BUILD SUCCESSFUL**.
- Penyebab: test berbasis `delay(150)` + `pollIntervalMs = 50` — butuh
  scheduling presisi; saat 5 modul jalan paralel + ada build sesi lain,
  scheduling terlambat ⇒ callback ke-2 belum sampai.

> 📌 **Belum diperbaiki** — di luar scope Fase 1 dan bukan regresi. Kalau
> Aji mau, bisa dijadwalkan sebagai "kebersihan test" terpisah (ganti
> `delay()` jadi `advanceUntilIdle()` + fake scheduler).

### Status & keputusan

- **Fase 2 (native deduct) siap dijalankan** — file `MddNativeEngine.kt` saat
  ini **bersih** (sesi provisioning sudah commit-nya di `d9b6f92`).
- **`CardService.kt` TER-PIN checksum** ⇒ Fase 2 WAJIB punya update pin
  eksplisit + alasan (preseden: Sesi B, "Perubahan ADITIF SAJA"). Sudah
  dicatat di Fase 2.

---

## 🛡️ Aturan Pelaksanaan

1. **Jangan melebar** -- hanya file #1-#11 yang boleh disentuh. Temuan baru di tengah jalan dicatat di plan, tidak dieksekusi diam-diam.
2. **Tidak bentrok dengan sesi provisioning** -- file #1 (`MddNativeEngine.kt`) milik kedua sesi. Aturan: **tidak boleh ada dua sesi mengedit file itu tanpa commit di antaranya.** Kalau working tree dirty -> tunggu commit + `git pull --rebase`.
3. **Tidak ada data dummy di data asli** -- uji deduct memakai kartu venue nyata `54082C39`; setelah uji, saldo dikembalikan persis dan ledger diverifikasi. Tidak ada kartu/sesi/akun test yang ditinggalkan.
4. **Uang = angka exact** -- `Int` rupiah di semua layer; tidak ada float, tidak ada string desimal.
5. **IDEMPOTENSI** -- `reff_no` dihitung **sebelum** request pertama, dipakai ulang saat retry; server punya `idempotency_key` unique.
6. **Anti double-scan** -- nilai value block & MAC dicek vendor; pemotongan kedua hanya sah bila itu ride kedua (server tetap mencatat 2 transaksi berbeda).
7. **Fail-closed** -- harga 0, kunci perangkat belum terverifikasi, jenis kartu salah, atau write gagal => palang **tidak** terbuka, saldo **tidak** berubah.
8. **HTTPS only** -- BASE_URL device wajib HTTPS di produksi.
9. **Tidak ada secret di dokumen** -- alamat/credential device & backend tidak ditulis ke plan atau dokumen repo.

---

## ✅ Definition of Done

**Repo-provable (bukti di repo, otomatis):**

| Kriteria | Bukti |
|:--|:--|
| `deduct()` memakai native vendor | Test `CardServiceNativeDeductTest` -- port native dipanggil |
| Mismatch saldo terdeteksi | Test: `after != before - amount` -> exception |
| UID dicek sebelum tulis | Test: UID salah => port tidak dipanggil |
| Harga gate masuk device | Test: `product_price` -> `feeSaver` dipanggil |
| Fee 0 => tap ditolak | Test: `fee=0` => `deductCalls == 0` |
| Antrean offline benar-benar mengantre | Test: sync gagal => item masuk antrean dengan `reff_no` sama |
| Anti double-debit server | `php artisan test --filter=Sync` -- item `deduct` 2x => saldo turun 1x |
| Tak ada regresi | Semua suite >= baseline Fase 0, hijau |

**Field work (butuh perangkat -- TIDAK boleh diklaim selesai tanpa ini):**

| Kriteria | Bukti |
|:--|:--|
| APK gate ter-build & ter-install | File APK ada + `adb shell pm list packages` |
| Saldo kartu benar-benar berkurang | Log native + baca value block sebelum/sesudah |
| `balance_cached` == saldo fisik | Query server + banding |
| Saldo kurang => palang tertutup | Uji negatif |
| Palang gagal => refund ke kartu | Saldo kembali ke nilai awal |
| Offline => antrean => flush | Uji offline/online + rekonsiliasi |

---

## 📌 Catatan Koreksi (agar plan ini tidak menyesatkan pembaca berikutnya)

1. **`GateCardCoordinator.processTap()` BUKAN orphan** -- catatan sesi sebelumnya menyebut "belum dipakai di UI gate". **Salah.** Terbukti dipakai di `GateViewModel.kt:242` <- `MainActivity.kt:97` <- tombol GateScreen. Plan ini karena itu **tidak** menambah coordinator atau mengulang flow -- hanya menutup celah di bawahnya.
2. **`CardService.deduct()` sudah ada** -- yang belum ada adalah **jalur native**-nya. Plan ini tidak menulis fungsi deduct dari nol.
3. **`NativeTopUpOperations.deduct` sengaja tanpa verifikasi mismatch** (ikut vendor). Plan mengubahnya karena gate perlu fail-closed: `before - amount == after`.
4. **Kode error yang dipakai**: `ERROR_WRONG_CARD_TYPE` (20482), `ERROR_DEDUCT_BALANCE` (523), `ERROR_INSUFFICIENT_FUND` (4099/4107), `DEVICE_KEY_NOT_READY` (20490).
5. **Tidak ada migrasi DB**; satu perubahan backend adalah konstanta tipe antrean, bukan skema.

**Temuan dilaporkan, tidak diperbaiki di plan ini:**
- `api/v1/deduct` di `backend/routes/prepaid.php` **tidak** memakai `device.auth` (berbeda dari `/card/register` & `/key-ceremony` yang memakainya). Kalau `PrepaidContext::fromRequest` memercayai `mid` dari payload, ini permukaan cross-tenant -> **temuan keamanan terpisah**, ditangani di Task 4.3 hanya kalau dibuktikan Fase 0.
- `CardReaderReceiver` (gate, `nfc/`) terdaftar di manifest tapi **tidak** menggerakkan tap -- pemicu tap saat ini tombol manual di GateScreen. Bukan bagian scope fungsi deduct.
- APK gate belum pernah di-build (`device-apps/gate/build/outputs` kosong) -> harus dibangun di Fase 5.

---

## 📎 Referensi

- Spec alur kartu: vault `Design-Trial-Kartu-End-to-End.md`, `Plan-Alur-Terpadu-Kartu-Stock-dan-Venue-2026-12-15.md`
- Blokir jalur tulis: `Plan-Buka-Blokir-Provisioning-Kartu-Stock-2026-12-15.md` (Fase 0: `dc_write_hex` FFFF di semua kartu)
- Vendor: `.corpus/mifare_mdd_lib/MifareTicketingV2.java` -> `deductBalanceCardTask`
- Kode kunci: `CardService.kt:227-310` (topUpNative, precedent yang ditiru), `MddNativeEngine.kt:1134-1207`, `GateCardCoordinator.kt:78-217`, `GateViewModel.kt:212-326`, `TopupService.php:169-215`, `CardLedger.php:46-130`, `SyncBatchService.php:78-370`
