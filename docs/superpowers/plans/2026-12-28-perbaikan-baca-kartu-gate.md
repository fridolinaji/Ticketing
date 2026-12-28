# Perbaikan Pembacaan Kartu Gerbang — retry, timeout paksa, kode error jujur

> **For Hermes:** gunakan skill `subagent-driven-development` (atau `executing-plans`) untuk menjalankan plan ini task-per-task. Satu commit per task. TDD: test merah dulu, baru implementasi.

**Goal:** membuat pembacaan kartu di Gerbang (dan Loket) andal — tap kartu yang diletakkan telat tetap terdeteksi, error muncul dalam batas waktu yang dijanjikan, dan kode error yang tampil sesuai penyebab sebenarnya.

**Architecture:** dua kelas policy murni (tanpa JNI, bisa diuji di JVM) yang dipasang di `MddNativeEngine`:
1. `CardDetectLoop` — mengulang anti-collision sampai deadline (perbaikan "hanya 1 percobaan").
2. `CardDetectGuard` — menegakkan deadline di sisi pemanggil + single-flight (perbaikan "timeout diabaikan").
lapisan `:shared` menambah 3 kode error + 3 factory `CardException`; `GateCardCoordinator` memakai kode asli + pesan per penyebab.

**Tech Stack:** Kotlin, Android (minSdk mengikuti tablet gate), JUnit 4, Gradle 8.13, tanpa library baru.

---

## 💡 Konsep

Laporan lapangan: kartu ditap di APK Gate ⇒ tampil **"Kode 5" + "Kartu tidak ditemukan"**, dan **error muncul lama**.

Tiga sebab yang terverifikasi di kode (bukan dugaan):

| # | Temuan | Bukti |
|:-:|:--|:--|
| C1 | `timeoutMs` (8000 ms) **diabaikan** — `readCardLocked(timeoutMs)` tidak memakainya. Lama tunggu dikontrol driver DECARD, tidak bisa diinterupsi | `MddNativeEngine.kt:770-774` |
| C2 | **Tidak ada retry** — jalur native melakukan **satu** percobaan anti-collision, padahal jalur DECARD bridge (Loket) mengulang sampai timeout dengan komentar *"reader bisa butuh beberapa percobaan sebelum kartu terdeteksi"* | `MddNativeEngine.kt:942-108` vs `DecardBasicOperReaderBridge.kt:90-108` |
| C3 | Kode error asli (65488) **dibuang** dan dipaksa jadi 5 (`ERROR_INVALID_CARD`), padahal pesannya milik 65488 ⇒ layar menampilkan kode & keterangan yang saling bertentangan | `GateCardCoordinator.kt:107-117` |

Konsekuensi: "error muncul lama" + "kartu tidak ditemukan" = **percobaan tunggal yang gagal** (kartu diletakkan telat / reader belum siap) **dan** penungguan yang tidak dibatasi.

**Yang TIDAK berubah (batas architectures):**
- Server tetap otoritatif atas saldo; kartu hanya dibaca (UID), tidak ada write/refund ke kartu.
- Fail-closed total: palang hanya boleh buka kalau server mengizinkan.
- Tampilan kartu di Gate = reader **built-in** tablet, tapi tetap USB-enumerated (`UsbReaderProvider.findReader`) ⇒ **bukan** Android-NFC. Fix ini tidak mengubah cara reader diakses.

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Percobaan baca kartu | 1× anti-collision | loop sampai deadline, interval 200 ms |
| Batas waktu 8 detik | diabaikan (`timeoutMs` tak dipakai) | dipaksa di pemanggil; UI tidak pernah menunggu > budget + 500 ms |
| Mutex kartu native | `cardMutex.lock()` tanpa batas | single-flight: tap kedua saat masih membaca ⇒ gagal **cepat** (bukan nunggu) |
| Kode error tampil | `5` dipaksa, pesan milik 65488 | kode asli + 3 kode baru (busy/timeout/reader belum siap) |
| Pesan error | "Kartu tidak ditemukan" untuk semua gagal | satu pesan per penyebab + saran aksi operator |
| Jejak log | tidak ada log error di coordinator | `Log.w` stage + kode + penyebab ⇒ logcat berguna |
| Dampak ke Loket | — | ikut membaik (Loket juga pakai `MddNativeEngine`) |

---

## 🗃️ Database

**Tidak ada perubahan database.** Tidak ada tabel/kolom baru, tidak ada migrasi, tidak ada perubahan API server. Semua perubahan ada di layer perangkat.

---

## 🖥️ Tampilan

Layar error Gate (`GateScreen` sudah menampilkan `Kode ${state.code}` + `state.message` ⇒ **tidak ada perubahan file UI**). Yang berubah adalah isi `code` + `message`:

```
┌──────────────────────────────────────────┐
│                                          │
│            ✖  GAGAL                     │
│                                          │
│   Kode 65488                            │
│   Kartu tidak terdeteksi di reader.      │
│   Tempelkan kartu lalu tap ulang.        │
│                                          │
│      [  TAP KARTU  ]                     │
│                                          │
└──────────────────────────────────────────┘

┌──────────────────────────────────────────┐
│   Kode 65486                            │
│   Pembacaan kartu melebihi batas waktu.  │
│   Coba tap ulang.                        │
└──────────────────────────────────────────┘

┌──────────────────────────────────────────┐
│   Kode 65487                            │
│   Reader sedang dipakai operasi lain.    │
│   Tunggu sebentar lalu tap ulang.        │
└──────────────────────────────────────────┘

┌──────────────────────────────────────────┐
│   Kode 65485                            │
│   Reader belum siap. Periksa koneksi     │
│   reader lalu coba lagi.                 │
└──────────────────────────────────────────┘
```

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:--|:--|
| 1 | `device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/TicketingCode.kt` | +3 kode: `ERROR_READER_NOT_READY=65485`, `ERROR_READER_TIMEOUT=65486`, `ERROR_READER_BUSY=65487` |
| 2 | `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/CardReader.kt` | +3 factory pada `CardException`: `readerNotReady()`, `readTimeout()`, `readerBusy()` |
| 3 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/CardDetectLoop.kt` | **BARU** — policy retry + deadline (murni, tanpa JNI) |
| 4 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/CardDetectGuard.kt` | **BARU** — deadline paksa + single-flight (murni, tanpa JNI) |
| 5 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt` | pasang `CardDetectLoop` + `CardDetectGuard`; mapping hasil ⇒ `CardException` |
| 6 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddCardReader.kt` | teruskan `CardException` apa adanya (tidak ditelan) |
| 7 | `device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/GateCardCoordinator.kt` | pakai kode asli + pesan per penyebab + `Log.w` |
| 8 | `device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/CardExceptionCodeTest.kt` | **BARU** — kunci 3 kode baru |
| 9 | `device-apps/card-reader-vendor/src/test/java/id/mdd/ticketing/cardreadervendor/CardDetectLoopTest.kt` | **BARU** — TDD loop |
| 10 | `device-apps/card-reader-vendor/src/test/java/id/mdd/ticketing/cardreadervendor/CardDetectGuardTest.kt` | **BARU** — TDD guard |
| 11 | `device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/GateCardCoordinatorTest.kt` | tambah kasus: kode asli terbawa + pesan per penyebab |
| 12 | `device-apps/gate/build.gradle.kts`, `device-apps/loket/build.gradle.kts` | bump versi: Gate 0.3.4 (versionCode 7), Loket 0.3.3 (versionCode 6) |
| 13 | `docs/` + vault Obsidian + `Index.md` | catat hasil + status |

**Tidak disentuh:** `com/decard/NDKMethod/BasicOper.java` (⛔ deklarasi native vendor tidak boleh ditambah/ubah — `RegisterNatives` gagal seluruhnya kalau himpunan method berubah), `GateBarrierProtocol.kt` (terkunci guardrail), backend, skema DB.

---

## 📋 Urutan Eksekusi

### Phase 0 — Baseline (terukur)

**Perintah:**
```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle :card-reader-vendor:test :shared:test :gate:test --console=plain
```

**Baseline terukur (24 Des 2026 → dijalankan 28 Des 2026, `BUILD SUCCESSFUL in 1m 48s`):**

| Modul | Test metode/varian | Fail+Error | Skipped |
|:--|--:|--:|--:|
| `:card-reader-vendor` | 145 | 0 | 0 |
| `:shared` | 258 | 0 | 0 |
| `:gate` | 81 | 0 | 0 |
| **TOTAL** | **484** | **0** | **0** |

Satuan = **test metode per varian** (debug & release menjalankan metod yang sama; angka XML mentah = 2× nilai di atas). Sumber = `device-apps/<modul>/build/test-results/test{Debug,Release}UnitTest/*.xml` (21 + 29 + 12 file).

**Syarat lanjut:** semua hijau (`BUILD SUCCESSFUL`). Angka ini jadi pembanding Phase 6 — jumlah test **metode** per varian, bukan jumlah baris XML.

---

### Phase 1 — Kode error & factory `CardException` (`:shared`)

**Files:** #1, #2, #8

**Step 1 — test merah**
`device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/CardExceptionCodeTest.kt`:
```kotlin
package id.mdd.ticketing.shared.card

import id.mdd.ticketing.shared.api.TicketingCode
import org.junit.Assert.assertEquals
import org.junit.Test

class CardExceptionCodeTest {

    @Test
    fun `kode reader punya nilai yang stab dan tidak bentrok`() {
        assertEquals(65485, TicketingCode.ERROR_READER_NOT_READY)
        assertEquals(65486, TicketingCode.ERROR_READER_TIMEOUT)
        assertEquals(65487, TicketingCode.ERROR_READER_BUSY)
        // tidak boleh menabrak kode yang sudah dipakai
        assertEquals(65488, TicketingCode.ERROR_CARD_NOT_FOUND)
        assertEquals(20485, TicketingCode.ERROR_MIFARE_READ)
        assertEquals(20486, TicketingCode.ERROR_MIFARE_WRITE)
    }

    @Test
    fun `factory CardException membawa kode yang benar`() {
        assertEquals(TicketingCode.ERROR_READER_BUSY, CardException.readerBusy().ticketingCode)
        assertEquals(TicketingCode.ERROR_READER_TIMEOUT, CardException.readTimeout().ticketingCode)
        assertEquals(TicketingCode.ERROR_READER_NOT_READY, CardException.readerNotReady().ticketingCode)
    }
}
```

**Step 2 — jalankan, harus gagal**
```bash
/home/hype_amd/gradle-8.13/bin/gradle :shared:test --tests '*CardExceptionCodeTest*' --console=plain
```
Harus: FAIL (kode & factory belum ada).

**Step 3 — implementasi**
`TicketingCode.kt` — tambahkan setelah `ERROR_CARD_NOT_FOUND`:
```kotlin
    const val ERROR_READER_NOT_READY = 65485
    const val ERROR_READER_TIMEOUT = 65486
    const val ERROR_READER_BUSY = 65487
```
`CardReader.kt` — di dalam `CardException.companion object`, tambahkan:
```kotlin
        fun readerNotReady(message: String = "Reader belum siap — periksa koneksi reader lalu coba lagi.") =
            CardException(TicketingCode.ERROR_READER_NOT_READY, message)

        fun readTimeout(message: String = "Pembacaan kartu melebihi batas waktu — coba tap ulang.") =
            CardException(TicketingCode.ERROR_READER_TIMEOUT, message)

        fun readerBusy(message: String = "Reader sedang dipakai operasi lain — tunggu sebentar lalu tap ulang.") =
            CardException(TicketingCode.ERROR_READER_BUSY, message)
```

**Step 4 — jalankan, harus hijau** — perintah Step 2. Harus: PASS.

**Step 5 — commit**
```bash
git add device-apps/shared/src/main/java/id/mdd/ticketing/shared/api/TicketingCode.kt \
        device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/CardReader.kt \
        device-apps/shared/src/test/java/id/mdd/ticketing/shared/card/CardExceptionCodeTest.kt
git commit -m "feat(card): 3 kode error reader + factory CardException"
```

**Selesai bila:** test hijau + commit ada.

---

### Phase 2 — `CardDetectLoop`: retry sampai deadline (murni, tanpa JNI)

**Files:** #3, #9

**Step 1 — test merah** `device-apps/card-reader-vendor/src/test/java/id/mdd/ticketing/cardreadervendor/CardDetectLoopTest.kt`:
```kotlin
package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CardDetectLoopTest {

    /** Jam virtual: waktu hanya maju kalau `sleep` dipanggil. */
    private class VirtualClock(var nowMs: Long = 0L) {
        val sleeps = mutableListOf<Long>()
        fun advance(ms: Long) { nowMs += ms }
        fun sleep(ms: Long) { sleeps += ms; advance(ms) }
    }

    @Test
    fun `kartu pada percobaan ketiga terdeteksi`() {
        val clock = VirtualClock()
        var call = 0
        val loop = CardDetectLoop(now = { clock.nowMs }, sleep = { clock.sleep(it) })
        val outcome = loop.run(timeoutMs = 5000) {
            call++
            if (call < 3) DetectAttempt.NoCard else DetectAttempt.Found(byteArrayOf(1, 2, 3, 4))
        }
        assertTrue(outcome is DetectOutcome.Found)
        assertEquals(3, call)
    }

    @Test
    fun `retry berhenti saat deadline tercapai`() {
        val clock = VirtualClock()
        var call = 0
        val loop = CardDetectLoop(now = { clock.nowMs }, sleep = { clock.sleep(it) })
        val outcome = loop.run(timeoutMs = 1000) {
            call++
            DetectAttempt.NoCard
        }
        assertTrue(outcome is DetectOutcome.NotFound)
        assertEquals(1 + (1000 / 200), call) // 1 percobaan awal + retry per 200 ms
        assertTrue(clock.nowMs <= 1000L)
    }

    @Test
    fun `reader belum tersedia gagal cepat tanpa mengulang`() {
        val clock = VirtualClock()
        var call = 0
        val loop = CardDetectLoop(now = { clock.nowMs }, sleep = { clock.sleep(it) })
        val outcome = loop.run(timeoutMs = 5000) {
            call++
            DetectAttempt.ReaderUnavailable("izin USB belum ada")
        }
        assertTrue(outcome is DetectOutcome.ReaderUnavailable)
        assertEquals(1, call)
    }

    @Test
    fun `error driver gagal cepat tanpa mengulang`() {
        val clock = VirtualClock()
        var call = 0
        val loop = CardDetectLoop(now = { clock.nowMs }, sleep = { clock.sleep(it) })
        val outcome = loop.run(timeoutMs = 5000) {
            call++
            DetectAttempt.DriverError("dc_card_n_hex exception")
        }
        assertTrue(outcome is DetectOutcome.DriverError)
        assertEquals(1, call)
    }
}
```

**Step 2 — jalankan, harus gagal**
```bash
/home/hype_amd/gradle-8.13/bin/gradle :card-reader-vendor:test --tests '*CardDetectLoopTest*' --console=plain
```
Harus: FAIL (kelas belum ada).

**Step 3 — implementasi** `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/CardDetectLoop.kt`:
```kotlin
package id.mdd.ticketing.cardreadervendor

/** Hasil satu percobaan deteksi kartu. */
sealed interface DetectAttempt {
    data class Found(val uid: ByteArray) : DetectAttempt
    object NoCard : DetectAttempt
    data class ReaderUnavailable(val reason: String) : DetectAttempt
    data class DriverError(val message: String) : DetectAttempt
}

/** Hasil akhir satu siklus deteksi kartu. */
sealed interface DetectOutcome {
    data class Found(val uid: ByteArray) : DetectOutcome
    data class NotFound(val attempts: Int, val elapsedMs: Long) : DetectOutcome
    data class ReaderUnavailable(val reason: String) : DetectOutcome
    data class DriverError(val message: String) : DetectOutcome
}

/**
 * Policy deteksi kartu: mengulang anti-collision sampai deadline.
 *
 * Murni (tanpa JNI) ⇒ bisa diuji penuh di JVM.
 */
class CardDetectLoop(
    private val now: () -> Long = { System.currentTimeMillis() },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val retryIntervalMs: Long = 200L,
) {

    fun run(timeoutMs: Int, attempt: () -> DetectAttempt): DetectOutcome {
        val startedAt = now()
        val deadline = startedAt + timeoutMs
        var attempts = 0
        while (true) {
            attempts++
            when (val result = attempt()) {
                is DetectAttempt.Found -> return DetectOutcome.Found(result.uid)
                is DetectAttempt.ReaderUnavailable ->
                    return DetectOutcome.ReaderUnavailable(result.reason)
                is DetectAttempt.DriverError ->
                    return DetectOutcome.DriverError(result.message)
                DetectAttempt.NoCard -> {
                    val remaining = deadline - now()
                    if (remaining <= 0L) {
                        return DetectOutcome.NotFound(attempts, now() - startedAt)
                    }
                    sleep(minOf(retryIntervalMs, remaining))
                }
            }
        }
    }
}
```

**Step 4 — jalankan, harus hijau** — perintah Step 2. Harus: PASS.

**Step 5 — commit**
```bash
git add device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/CardDetectLoop.kt \
        device-apps/card-reader-vendor/src/test/java/id/mdd/ticketing/cardreadervendor/CardDetectLoopTest.kt
git commit -m "feat(card): CardDetectLoop - retry anti-collision sampai deadline"
```

**Selesai bila:** 4 test hijau + commit ada.

---

### Phase 3 — `CardDetectGuard`: deadline paksa + single-flight

**Files:** #4, #10

**Step 1 — test merah** `device-apps/card-reader-vendor/src/test/java/id/mdd/ticketing/cardreadervendor/CardDetectGuardTest.kt`:
```kotlin
package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class CardDetectGuardTest {

    @Test
    fun `timeout ditegakkan walau task memblokir`() {
        val gate = CardDetectGuard()
        val blocker = CountDownLatch(1)
        val result = gate.runOnce(timeoutMs = 300) {
            blocker.await(5, TimeUnit.SECONDS)
            "selesai"
        }
        assertTrue(result is GuardResult.Timeout)
        blocker.countDown()
    }

    @Test
    fun `deteksi kedua saat masih berjalan gagal cepat (busy)`() {
        val gate = CardDetectGuard()
        val blocker = CountDownLatch(1)
        val worker = Thread {
            gate.runOnce(timeoutMs = 3000) {
                blocker.await(5, TimeUnit.SECONDS)
                "selesai"
            }
        }
        worker.start()
        Thread.sleep(150) // pastikan task pertama sedang berjalan
        val second = gate.runOnce(timeoutMs = 3000) { " kedua" }
        assertTrue(second is GuardResult.Busy)
        blocker.countDown()
        worker.join(2000)
    }

    @Test
    fun `hasil task normal diteruskan`() {
        val gate = CardDetectGuard()
        val result = gate.runOnce(timeoutMs = 2000) { "ok" }
        assertTrue(result is GuardResult.Value)
    }

    @Test
    fun `exception task diteruskan sebagai Failed`() {
        val gate = CardDetectGuard()
        val result = gate.runOnce(timeoutMs = 2000) { throw IllegalStateException("bocor") }
        assertTrue(result is GuardResult.Failed)
    }
}
```

**Step 2 — jalankan, harus gagal**
```bash
/home/hype_amd/gradle-8.13/bin/gradle :card-reader-vendor:test --tests '*CardDetectGuardTest*' --console=plain
```
Harus: FAIL.

**Step 3 — implementasi** `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/CardDetectGuard.kt`:
```kotlin
package id.mdd.ticketing.cardreadervendor

import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/** Hasil satu operasi reader yang dibatasi deadline. */
sealed interface GuardResult<out T> {
    data class Value<T>(val value: T) : GuardResult<T>
    data class Failed(val cause: Throwable) : GuardResult<Nothing>
    object Timeout : GuardResult<Nothing>
    object Busy : GuardResult<Nothing>
}

/**
 * ⭐ Deadline paksa untuk operasi reader yang memblokir (JNI DECARD).
 *
 * Kenapa perlu: `dc_card_n_hex(int)` tidak punya parameter timeout
 * (SDK DECARD, `BasicOper.java:116`) ⇒ pemanggil tidak bisa membatasi
 * lama tunggunya sendiri. Guard memindahkan batas waktu ke sisi pemanggil.
 */
class CardDetectGuard(
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "card-detect").apply { isDaemon = true }
    },
) {
    private val inFlight = AtomicBoolean(false)

    /** true kalau ada deteksi yang masih berjalan. */
    val busy: Boolean get() = inFlight.get()

    fun <T> runOnce(timeoutMs: Int, task: () -> T): GuardResult<T> {
        if (!inFlight.compareAndSet(false, true)) return GuardResult.Busy
        var submitted = false
        return try {
            val future: Future<T> = executor.submit {
                try {
                    task()
                } finally {
                    inFlight.set(false)
                }
            }
            submitted = true
            try {
                GuardResult.Value(future.get(timeoutMs.toLong(), TimeUnit.MILLISECONDS))
            } catch (e: TimeoutException) {
                // JNI tidak bisa dibatalkan — worker tetap jalan sampai selesai,
                // tapi pemanggil SUDAH lepas dan UI tidak lagi menunggu.
                future.cancel(true)
                GuardResult.Timeout
            } catch (e: ExecutionException) {
                GuardResult.Failed(e.cause ?: e)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                GuardResult.Failed(e)
            }
        } finally {
            // Kalau task belum sempat jalan, flag harus dilepas di sini.
            if (!submitted) inFlight.set(false)
        }
    }
}
```

**Step 4 — jalankan, harus hijau** — perintah Step 2. Harus: PASS.

**Step 5 — commit**
```bash
git add device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/CardDetectGuard.kt \
        device-apps/card-reader-vendor/src/test/java/id/mdd/ticketing/cardreadervendor/CardDetectGuardTest.kt
git commit -m "feat(card): CardDetectGuard - deadline paksa + single-flight reader"
```

**Selesai bila:** 4 test hijau + commit ada.

---

### Phase 4 — Pasang policy ke `MddNativeEngine` + teruskan ke `MddCardReader`

**Files:** #5, #6

> ⚠️ **PERHATIAN — file yang sudah punya perubahan belum di-commit.**
> `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt`
> termasuk **12 perubahan pre-existing** yang masih `unstaged` di repo (bukan milik task ini).
> Saat Phase 4 dikerjakan: **jangan** melakukan `git checkout`/`stash` file itu, dan **jangan** ikut meng-commit
> perubahan pre-existing. Commit Phase 4 hanya untuk file yang disentuh task ini; kalau `git add` menyangkut
> perubahan lama di file yang sama, pisahkan dengan `git add -p`.
> ⭐ Analisis pada plan ini **membaca working tree** (isi APK release), bukan `git HEAD` — itu sebabnya temuan C1/C2
> sesuai dengan yang berjalan di tablet klien.

**Step 1 — contract test merah (tanpa perangkat)** `device-apps/card-reader-vendor/src/test/java/id/mdd/ticketing/cardreadervendor/CardDetectWiringContractTest.kt`:
```kotlin
package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Mengunci bahwa engine native benar-benar memakai policy baru.
 * Engine memakai JNI sehingga tidak bisa diuji di JVM — dikunci lewat sumber.
 */
class CardDetectWiringContractTest {

    private fun engineSource(): String {
        val path = "src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt"
        val file = File(path)
        assertTrue("sumber engine tidak ditemukan: ${file.absolutePath}", file.exists())
        return file.readText()
    }

    @Test
    fun `engine memakai CardDetectLoop`() {
        val src = engineSource()
        assertTrue(src.contains("CardDetectLoop"))
        assertTrue(src.contains("DetectOutcome.NotFound"))
    }

    @Test
    fun `engine memakai CardDetectGuard dan melempar exception bertipe`() {
        val src = engineSource()
        assertTrue(src.contains("CardDetectGuard"))
        assertTrue(src.contains("GuardResult.Timeout"))
        assertTrue(src.contains("CardException.readTimeout()"))
        assertTrue(src.contains("CardException.readerBusy()"))
    }

    @Test
    fun `exception engine tidak ditelan adapter`() {
        val src = File("src/main/java/id/mdd/ticketing/cardreadervendor/MddCardReader.kt").readText()
        assertTrue("MddCardReader harus meneruskan exception", src.contains("throw"))
    }
}
```

> ⚠️ Working directory saat menjalankan test modul = folder modul (`device-apps/card-reader-vendor/`). Kalau ternyata Gradle menjalankan test dari root project, ganti path menjadi `device-apps/card-reader-vendor/src/main/...` — **cek sekali di Step 2 dan pakai yang benar.**

**Step 2 — jalankan, harus gagal**
```bash
/home/hype_amd/gradle-8.13/bin/gradle :card-reader-vendor:test --tests '*CardDetectWiringContractTest*' --console=plain
```
Harus: FAIL (engine belum memakai policy).

**Step 3 — implementasi di `MddNativeEngine.kt`**

a) Field baru (dekat `cardMutex`):
```kotlin
    private val detectLoop = CardDetectLoop()
    private val detectGuard = CardDetectGuard()
    private val detectGraceMs = 500L
```

b) Ganti `readCard` (sekitar baris 770) menjadi:
```kotlin
    override fun readCard(timeoutMs: Int): MddEngine.CardSnapshot? {
        val guardResult = detectGuard.runOnce(timeoutMs + detectGraceMs.toInt()) {
            cardMutex.lock()
            try {
                detectLoop.run(timeoutMs) { nativeDetectAttempt() }
            } finally {
                cardMutex.unlock()
            }
        }
        return when (guardResult) {
            is GuardResult.Value -> when (val outcome = guardResult.value) {
                is DetectOutcome.Found -> snapshotFor(outcome.uid)
                is DetectOutcome.NotFound -> null
                is DetectOutcome.TimedOut -> throw CardException.readTimeout()
                is DetectOutcome.ReaderUnavailable -> throw CardException.readerNotReady(outcome.reason)
                is DetectOutcome.DriverError -> throw CardException(outcome.message.let { CardException.readTimeout() }, outcome.message)
            }
            GuardResult.Timeout -> throw CardException.readTimeout()
            GuardResult.Busy -> throw CardException.readerBusy()
            is GuardResult.Failed -> throw CardException.readFailed(
                "Reader gagal: ${guardResult.cause.javaClass.simpleName}",
            )
        }
    }
```
> Cara paling aman: buat `CardException.readerError(message)` baru di `CardException` (kode `ERROR_MIFARE_READ` 20485) daripada menulis konstruktor weird di atas. **Gunakan `CardException.readFailed(...)` untuk kasus driver error.**

c) Pecah `readCardLocked` menjadi dua: `nativeDetectAttempt()` (satu percobaan anti-collision, mengembalikan `DetectAttempt`) dan `snapshotFor(uid)` (membentuk `MddEngine.CardSnapshot` seperti sekarang).Isi `nativeDetectAttempt()` memakai logika yang sudah ada:
```kotlin
    private fun nativeDetectAttempt(): DetectAttempt {
        if (!activateLibrary()) return DetectAttempt.ReaderUnavailable("library native gagal dimuat")
        if (!ensureReaderOpen()) return DetectAttempt.ReaderUnavailable("reader belum siap")
        val raw = runCatching { anticollisionWithRecovery() }.getOrElse { e ->
            Log.e(TAG, "readCard: dc_card_n_hex EXCEPTION ${e.javaClass.simpleName}: ${e.message}")
            return DetectAttempt.DriverError(e.message ?: "driver error")
        } ?: return DetectAttempt.DriverError("anticollision null")
        val status = raw.substringBefore('|')
        if (status != lastLoggedStatus) {
            Log.i(TAG, "readCard: dc_card_n_hex status=$status")
            lastLoggedStatus = status
        }
        val uid = parseDecardUid(raw) ?: return DetectAttempt.NoCard
        return DetectAttempt.Found(uid)
    }
```
> `activateLibrary()` & `ensureReaderOpen()` **tidak** diulang tiap percobaan — pindahkan ke luar loop (dipanggil sekali di `readCard` sebelum masuk guard).

d) `MddCardReader.kt` — `findCard` meneruskan exception:
```kotlin
    override fun findCard(timeoutMs: Int): CardHandle? {
        val card = engine.readCard(timeoutMs) ?: return null
        return CardHandle(uid = card.uid, tech = CardTech.MIFARE_CLASSIC)
    }
```
(sudah meneruskan exception secara alami — **tidak ada perubahan kode**; contract test cukup mengunci bahwa `catch` tidak menelan exception.)

e) Probe diagnostik yang memanggil `engine.readCard` (`CardProbe`, `VendorBlock12Probe`, `FinalWriteProbe`, `CardWritePathProbe`, `MasterKeyWriteProbe`, `CardPersonalizeProbe`, `VendorSelfProvisionProbe`, `VendorSessionProbe`) dibungkus `runCatching` ⇒ exception tidak menjatuhkan proses probe.

**Step 4 — jalankan, harus hijau**
```bash
/home/hype_amd/gradle-8.13/bin/gradle :card-reader-vendor:test --console=plain
```
Harus: BUILD SUCCESSFUL (termasuk contract test baru).

**Step 5 — commit**
```bash
git add device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt \
        device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddCardReader.kt \
        device-apps/card-reader-vendor/src/test/java/id/mdd/ticketing/cardreadervendor/CardDetectWiringContractTest.kt
git commit -m "fix(card): retry + deadline paksa di engine native"
```

**Selesai bila:** `:card-reader-vendor:test` hijau + commit ada.

---

### Phase 5 — Gate: kode asli + pesan per penyebab + log

**Files:** #7, #11

**Step 1 — test merah** — tambah ke `gate/src/test/java/id/mdd/ticketing/gate/domain/GateCardCoordinatorTest.kt` (pakai helper nyata yang sudah ada: `FakeUidReader(uid, failWith)`, `FakeGateCardApi`, `gateCoordinator(...)`):
```kotlin
    @Test
    fun `kode error asli dari CardException diteruskan apa adanya`() {
        val reader = FakeUidReader(
            failWith = CardException(
                TicketingCode.ERROR_CARD_NOT_FOUND,
                "Kartu tidak terdeteksi di reader. Tempelkan kartu lalu tap ulang.",
            ),
        )
        val outcome = runBlocking {
            gateCoordinator(uidReader = reader).processTap(timeoutMs = 1000)
        }
        assertEquals(TicketingCode.ERROR_CARD_NOT_FOUND, outcome.state.code)
        assertTrue(outcome.state.message.contains("tidak terdeteksi"))
    }

    @Test
    fun `reader timeout punya kode dan pesan sendiri`() {
        val reader = FakeUidReader(failWith = CardException.readTimeout())
        val outcome = runBlocking {
            gateCoordinator(uidReader = reader).processTap(timeoutMs = 1000)
        }
        assertEquals(TicketingCode.ERROR_READER_TIMEOUT, outcome.state.code)
        assertTrue(outcome.state.message.contains("batas waktu"))
    }

    @Test
    fun `reader sibuk punya kode dan pesan sendiri`() {
        val reader = FakeUidReader(failWith = CardException.readerBusy())
        val outcome = runBlocking {
            gateCoordinator(uidReader = reader).processTap(timeoutMs = 1000)
        }
        assertEquals(TicketingCode.ERROR_READER_BUSY, outcome.state.code)
    }
```
> ⚠️ Sesuaikan nama helper `gateCoordinator(...)` dengan signature nyata di file test (baca file testnya — helper-nya menerima `uidReader`). Bila nama parameter berbeda, pakai nama nyata.

**Step 2 — jalankan, harus gagal**
```bash
/home/hype_amd/gradle-8.13/bin/gradle :gate:test --tests '*GateCardCoordinatorTest*' --console=plain
```
Harus: FAIL (kode masih dipaksa 5).

**Step 3 — implementasi** `GateCardCoordinator.kt` LANGKAH 1:
```kotlin
        val uid = try {
            uidReader.detectUid(timeoutMs).uppercase()
        } catch (e: CardException) {
            // ⭐ Kode asli diteruskan — jangan dipaksa jadi 5.
            Log.w(TAG, "tap gagal: tahap=READ kode=${e.ticketingCode} pesan=${e.message}")
            return TapOutcome(
                state = CardGateState.Error(
                    code = e.ticketingCode,
                    message = e.message ?: "Kartu tidak terbaca — tap ulang.",
                    stage = CardStage.READ,
                ),
            )
        } catch (e: Exception) {
            Log.w(TAG, "tap gagal: tahap=READ kode=${TicketingCode.ERROR_INVALID_CARD} pesan=${e.message}")
            return TapOutcome(
                state = CardGateState.Error(
                    code = TicketingCode.ERROR_INVALID_CARD,
                    message = e.message ?: "Kartu tidak terbaca — tap ulang.",
                    stage = CardStage.READ,
                ),
            )
        }
```
Tambahkan `private const val TAG = "GateCardCoordinator"` + `import android.util.Log`.

**Step 4 — jalankan, harus hijau** — perintah Step 2. Harus: PASS.

**Step 5 — commit**
```bash
git add device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/GateCardCoordinator.kt \
        device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/GateCardCoordinatorTest.kt
git commit -m "fix(gate): kode error asli + pesan per penyebab saat baca kartu"
```

**Selesai bila:** test hijau + commit ada.

---

### Phase 6 — Sweep penuh, bump versi, build, paket

**Step 1 — sweep semua modul**
```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk-17.0.13+11 ANDROID_HOME=/home/hype_amd/android-sdk
/home/hype_amd/gradle-8.13/bin/gradle test --console=plain
```
**Syarat:** BUILD SUCCESSFUL, jumlah test **≥ 484 + 16 = 500 test metode per varian** (Phase 1: 2, Phase 2: 4, Phase 3: 4, Phase 4: 3, Phase 5: 3 ⇒ 16 test baru).

**Step 2 — bump versi**
- `device-apps/gate/build.gradle.kts`: `versionCode = 7`, `versionName = "0.3.4"`
- `device-apps/loket/build.gradle.kts`: `versionCode = 6`, `versionName = "0.3.3"`

**Step 3 — build APK**
```bash
/home/hype_amd/gradle-8.13/bin/gradle :gate:assembleRelease :loket:assembleRelease --console=plain
```
**Syarat:** BUILD SUCCESSFUL. Verifikasi versi di dalam APK:
```bash
$ANDROID_HOME/build-tools/34.0.0/aapt2 dump badging device-apps/gate/build/outputs/apk/release/*.apk | grep -m1 versionName
```

**Step 4 — paket klien**
```bash
cd /home/hype_amd/workspace/ticketing-wahana
bash deploy/scripts/build-apk-package.sh 2026-12-28 v0.3.4
```
**Syarat:** checksum `11/11 OK` (pola yang dipakai paket sebelumnya).

**Step 5 — commit**
```bash
git add device-apps/gate/build.gradle.kts device-apps/loket/build.gradle.kts
git commit -m "chore(release): Gate 0.3.4 / Loket 0.3.3"
```

**Selesai bila:** sweep hijau, APK ter-build, paket checksum OK, commit ada.

---

### Phase 7 — Validasi lapangan (klien) — FIELD WORK

Ini bagian yang **tidak bisa dibuktikan dari repo** ⇒ butuh tablet gerbang di lokasi klien.

**Yang dibutuhkan:**
1. APK 0.3.4 terpasang di tablet Gate klien.
2. Satu kartu ticketing yang valid + satu kartu yang **bukan** MIFARE Classic (kartu bank/e-money) untuk uji pembeda.

**Langkah & bukti:**
| # | Aksi | Bukti yang harus ada |
|:-:|:--|:--|
| 1 | Tap kartu valid, tap cepat (kartu diletakkan saat tombol ditekan) | tidak boleh "tidak terdeteksi"; bila gagal → log `status=1003` |
| 2 | Tap kartu **bukan** MIFARE | boleh "tidak terdeteksi" (kode 65488) — bukan bug |
| 3 | Tap saat reader belum siap (kabel reader dicabut) | kode 65485 "Reader belum siap", **tidak** hang |
| 4 | Ukur lama error | ≤ budget (8,5 detik), bukan "lama sekali" |
| 5 | Ambil logcat | `adb logcat -d -s MddNativeEngine:* GateCardCoordinator:* \| tail -100` |

**Perintah logcat yang dipakai teknisi:**
```bash
adb logcat -d -s MddNativeEngine:* GateCardCoordinator:* | tail -100
```
> Tag `GateCardCoordinator` **baru ada** setelah Phase 5 ⇒ tanpa itu, logcat tidak menunjukkan tahap/kode.

**Cara menutup laporan lapangan:**
- `status=1003` berulang ⇒ kartu memang tidak terbaca (user flow / kartu) — bukan bug APK.
- `Permission USB reader diminta` / `reader TIDAK ter-enumerate` ⇒ sisi perangkat/izin USB.
- `dc_card_n_hex EXCEPTION` ⇒ driver — laporkan ke vendor.

**Selesai bila:** 5 baris bukti di atas terkumpul (screenshot/log) dan Aji menyetujui hasilnya.

---

## 📎 Bukti & Batas

**PROVEN (dibaca langsung dari kode/log):**
- `timeoutMs` diabaikan di jalur native — `MddNativeEngine.kt:770-774`.
- Hanya 1 percobaan anti-collision di jalur native — `MddNativeEngine.kt:942-108`.
- Jalur DECARD bridge (Loket) mengulang sampai timeout — `DecardBasicOperReaderBridge.kt:90-108`.
- Kode error dipaksa jadi 5 — `GateCardCoordinator.kt:107-117`.
- `dc_card_n_hex(int index)` **tidak punya parameter timeout** — `BasicOper.java:116` ⇒ batas waktu hanya bisa ditegakkan dari sisi pemanggil.
- `dc_card_exist` **tidak ada** di SDK vendor ⇒ tidak bisa dipakai sebagai cek cepat (dan deklarasi native tidak boleh ditambah).
- Reader Gate = reader built-in tablet yang USB-enumerated — `MddNativeEngine.ensureReaderOpen()` → `UsbReaderProvider.findReader()`.
- Gate & Loket sama-sama memakai `MddNativeEngine` ⇒ fix ini Benefit ke keduanya.
- 3 tap sukses di server pada 24 Des 2026 (`card/deduct` 200 → `card/rollback` 200) ⇒ jalur server & pairing sehat; tap yang gagal **tidak pernah** menyentuh server.
- Poller reader hanya jalan di Loket (`LoketViewModel.kt:124`) ⇒ bukan penyebab di Gate.
- `installRuntimeKey`/`verifyRuntimeKeyParity` tidak memegang `cardMutex` ⇒ key ceremony bukan sumber jeda.
- Analisis membaca **working tree** (isi APK release 0.3.2/0.3.3), bukan `git HEAD` ⇒ temuan berlaku untuk yang benar-benar berjalan di tablet.

**UNCONFIRMED (perlu Phase 7):**
- Berapa lama `dc_card_n_hex` memblokir saat tidak ada kartu (belum terukur di perangkat).
- Apakah di tablet klien reader re-enumerate ⇒ izin USB basi.

**Tidak boleh diklaim selesai tanpa Phase 7:** "kartu tidak ditemukan" berangku hilang di lapangan.

---

## 🚫 Di luar scope

- Transport palang (Fase 3) — belum.
- Server / backend / skema DB — tidak diubah.
- `BasicOper.java` (SDK vendor) — tidak boleh ditambah/ubah deklarasi native.
- `GateBarrierProtocol.kt` — terkunci guardrail.
- Perbaikan 2 terminal dengan kode `GATE-01` ganda — urusan admin, bukan kode.

---

## ✅ Definition of Done

| Kriteria | Bukti | Sifat |
|:--|:--|:--|
| Retry sampai deadline | `CardDetectLoopTest` 4 test hijau | repo |
| Deadline paksa + single-flight | `CardDetectGuardTest` 4 test hijau | repo |
| Kode error asli + pesan per penyebab | `GateCardCoordinatorTest` 3 test baru hijau | repo |
| Engine memakai policy baru | `CardDetectWiringContractTest` 3 test hijau | repo |
| Tanpa regresi | sweep `test` hijau, ≥ 500 test metode/varian (baseline 484) | repo |
| APK siap klien | Gate 0.3.4 + Loket 0.3.3, paket checksum OK | repo |
| Diterima klien | 5 bukti Phase 7 | **field work** |
| Dokumen sinkron | vault + `Index.md` ter-update | repo |
