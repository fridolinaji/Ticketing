package id.mdd.ticketing.gate.domain

import android.content.Context
import android.util.Log
import id.mdd.ticketing.bridge.gate.BarrierService
import id.mdd.ticketing.gate.hardware.BarrierTransport
import id.mdd.ticketing.gate.hardware.GateBarrierProtocol
import id.mdd.ticketing.gate.hardware.BarrierTransportHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * ⭐⭐⭐ PEMBUKA PALANG — adapter untuk [GateCardCoordinator].
 *
 * ⭐ **Protokol gerbang dipakai ulang byte-per-byte**
 * (`gate/hardware/GateBarrierProtocol.kt`) lewat [BarrierService] — file ini
 * **tidak** menulis ulang format perintah/respons.
 *
 * ⭐⭐⭐ Aturan penting (lihat `GateCardCoordinator` + spec K-A1 17 Des 2026):
 * - Palang **hanya** dibuka setelah **server** mengizinkan
 *   (`may_open_barrier == true`) — server-authoritative, **fail-closed total**.
 * - Kalau palang gagal ⇒ coordinator melakukan **rollback ke SERVER**
 *   (bukan refund ke kartu — kartu tidak pernah disentuh).
 * - Server tidak terjangkau ⇒ tap **ditolak**, palang **TIDAK** dibuka
 *   (konsekuensi yang disengaja demi keamanan uang).
 *
 * ⭐⭐⭐ FASE 4 — **anti-ANR + fail-closed keras**:
 * - `open()`/`close()` sekarang **suspending**. Seluruh I/O blocking (tulis
 *   ke port serial + baca respons) dipindah ke **thread I/O khusus**, jadi
 *   **tidak pernah** memblokir thread UI.
 * - **Timeout keras** [IO_TIMEOUT_MS]: controller macet / kabel putus ⇒
 *   `open()` = false (bukan menggantung selamanya).
 * - **Auto-close**: palang yang berhasil dibuka ditutup otomatis setelah
 *   [openHoldMs] ⇒ relay tidak nyangkut terbuka.
 * - [lastError] diisi pesan jujur untuk operator.
 *
 * ⭐ Channel default = 1 (relay pertama). `GateBarrierProtocol` mendukung
 * channel 1..4 (`CHANNEL_COUNT`).
 */
object GateBarrierController {

    private const val TAG = "GateBarrier"

    /** Channel relay yang dipakai untuk buka palang. */
    const val DEFAULT_CHANNEL = 1

    /**
     * ⭐ Channel relay yang dipakai kalau pemanggil tidak menyebut channel.
     *
     * Di-set dari pengaturan perangkat (Fase 5) ⇒ operator/admin bisa
     * memindahkan palang ke channel lain tanpa rebuild APK.
     */
    var defaultChannel: Int
        get() = BarrierTransportHolder.channel
        set(value) {
            BarrierTransportHolder.channel = value
        }

    /**
     * ⭐ Batas keras satu operasi palang (buka/tutup) — **dalam milidetik**.
     *
     * ⭐⭐⭐ 30 Des 2026 — **1200 ms → 3000 ms** (diperbaiki setelah uji di
     * Gate asli Decard P18Q).
     *
     * Bukti (dari APK vendor DECARD `co.id.mdd.gatep18q` v1.62, dibedah dari
     * dex — kelas `co.id.mdd.p18qlib.gate.GateInterface`):
     *  · vendor memakai library `android.serialport.SerialPort` yang
     *    **tidak punya parameter timeout** sama sekali,
     *  · dan `SerialDevice` punya **reader thread background**
     *    (`f$0`/`f$1` → `run` → `onSerialRead`) ⇒ vendor **menunggu respons
     *    tanpa batas waktu**.
     *
     * ⇒ Batas 1200 ms kita **terlalu pendek** untuk papan relay yang
     *   menjawab lambat (MCU bangun, antrean perintah, atau board yang
     *   baru "di-fresh-kan" setelah app start).
     * Gejala di device: **"Gerbang tidak merespons dalam 1200 ms — palang
     * TIDAK dibuka"** (jam 20:56, Gate asli, kabel USB dicabut).
     *
     * ⭐⭐⭐ **Anggaran waktu TOTAL satu operasi palang** = 2600 ms
     * (30 Des 2026, setelah uji di Gate asli Decard P18Q).
     *
     * ⚠️ PENTING: ini **batas luar** (mencakup seluruh percobaan), bukan
     * batas per percobaan. Batas per percobaan tetap 1200 ms
     * (`BarrierConfig.timeoutMs`) ⇒ 2 percobaan = 2400 ms + margin 200 ms.
     *
     * Bukti device (20:56 WIB, 30 Des 2026): **"Gerbang tidak merespons
     * dalam 1200 ms — palang TIDAK dibuka"** ⇒ satu percobaan 1200 ms
     * TIDAK cukup untuk papan relay ini.
     *
     * Ruang tambahan diberikan lewat **2 percobaan** + **reader thread &
     * buffer persisten** di `SerialBarrierTransport` (balasan yang datang
     * telat tidak dibuang ⇒ percobaan kedua langsung menemukannya), BUKAN
     * lewat memperpanjang blokir tanpa batas.
     *
     * Fail-closed tetap berlaku (lewat 2600 ms ⇒ palang TIDAK dibuka ⇒
     * saldo di-rollback). 2600 ms tetap jauh di bawah batas ANR.
     */
     const val IO_TIMEOUT_MS = 2_600L

    /**
     * ⭐⭐⭐ Jumlah percobaan ulang bila balasan tak datang dalam
     * [IO_TIMEOUT_MS] (30 Des 2026).
     *
     * 1x percobaan ulang: papan relay kadang diam pada perintah pertama
     * (terutama tepat setelah app start / setelah probe CLOSE), lalu
     * menjawabnormal pada perintah berikutnya. Fail-closed tetap: kalau
     * seluruh percobaan gagal ⇒ palang TIDAK dibuka ⇒ rollback.
     */
    const val IO_RETRY_COUNT = 2

    /** Durasi default palang tetap terbuka sebelum ditutup otomatis (ms). */
    const val DEFAULT_OPEN_HOLD_MS = 5_000L

    /**
     * ⭐ Transport serial ke papan relay gerbang.
     *
     * Default = **tidak ada** (null) ⇒ `open()` mengembalikan false.
     *
     * ⚠️ Fail-closed: kalau transport tidak terpasang, `open()` = false ⇒
     * coordinator akan **rollback ke SERVER**. Itu perilaku yang AMAN
     * (tidak ada saldo hilang tanpa palang terbuka).
     *
     * Cara memasang: [installTransport] — dipanggil dari setup/installer
     * gerbang (Fase 3/5) saat mendeteksi port serial/SDK papan relay.
     *
     * ⭐ Tipe `BarrierTransport` tinggal di modul `:shared` supaya gate &
     * bridge memakai tipe yang sama.
     *
     * ⭐⭐⭐ FASE 6 — nilai ini **delegasi ke [BarrierTransportHolder]** ⇒
     * APK Gate & bridge memakai **satu transport yang sama** (satu sumber
     * kebenaran) ⇒ tidak ada dua jalur buka palang yang berbeda.
     */
    // ⭐ Tanpa `@Volatile`: properti delegasi tidak punya backing field —
    // field-nya ada di `BarrierTransportHolder` (yang sudah @Volatile).
    var transport: BarrierTransport?
        get() = BarrierTransportHolder.transport
        set(value) {
            BarrierTransportHolder.transport = value
        }

    /**
     * ⭐ Berapa lama palang dibiarkan terbuka sebelum ditutup otomatis (ms).
     *
     * Di-set dari pengaturan perangkat (Fase 5). Default [DEFAULT_OPEN_HOLD_MS].
     */
    @Volatile
    var openHoldMs: Long = DEFAULT_OPEN_HOLD_MS

    /**
     * ⭐ Pesan error terakhir (untuk operator & layar setup).
     *
     * `null` = operasi terakhir sukses.
     */
    @Volatile
    var lastError: String? = null

    /**
     * ⭐⭐⭐ **Respons mentah** dari papan relay (30 Des 2026).
     *
     * Kenapa perlu: tanpa ADB, satu-satunya cara teknisi memberi bukti
     * adalah **layar**. Tanpa respons mentah, operator hanya melihat
     * "tidak merespons dalam X ms" dan tidak bisa membedakan:
     *  · board **diam total** (tidak ada balasan sama sekali),
     *  · board **balas tapi formatnya beda** (mis. `"OUTPUT1 ON OK"`).
     *
     * Diisi oleh [kirimPalang] setiap kali ada balasan apa pun.
     */
    @Volatile
    var lastRawResponse: String? = null

    /** Scope internal untuk penjadwalan auto-close. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Job auto-close yang sedang berjalan (dibatal kalau palang dibuka lagi). */
    @Volatile
    private var closeJob: Job? = null

    /**
     * ⭐ Thread khusus I/O palang.
     *
     * ⚠️ Kenapa perlu executor sendiri (bukan `Dispatchers.IO` saja):
     * `transport.send()` itu **blocking** (tulis ke port + baca respons).
     * Coroutine **tidak bisa** interrupting kode blocking — `withTimeout`
     * baruqed setelah blok selesai. Jadi batas keras **harus ditegakkan di
     * thread** ⇒ dipakai `Future.get(timeout)` + `cancel(true)`.
     */
    private val ioExecutor: ExecutorService = Executors.newCachedThreadPool { r ->
        Thread(r, "gate-barrier-io").apply { isDaemon = true }
    }

    /** Hasil satu operasi I/O palang, dengan alasan kegagalan. */
    private sealed interface IoOutcome {
        /** Perangkat menjawab (bernilai benar = palang berhasil). */
        data class Success(val value: Boolean) : IoOutcome

        /** Perangkat tidak menjawab dalam batas waktu ⇒ dibatalkan. */
        data object TimedOut : IoOutcome

        /** Error tak terduga (port hilang, I/O gagal, ...). */
        data class Failed(val cause: Throwable) : IoOutcome
    }

    /**
     * ⭐ Pasang transport palang.
     *
     * Dipanggil sekali saat app start / dari layar setup. Aman dipanggil
     * berkali-kali (transport lama dilepas).
     */
    fun installTransport(newTransport: BarrierTransport?) {
        transport = newTransport
        lastError = null
        Log.i(TAG, "transport palang ${if (newTransport == null) "dilepas" else "dipasang"}")
    }

    /**
     * ⭐ Buka palang.
     *
     * @return true kalau palang **terbuka** (respons gerbang sukses).
     */
    suspend fun open(context: Context? = null, channel: Int = defaultChannel): Boolean {
        val tr = transport
        if (tr == null) {
            lastError = "Transport palang belum dipasang — palang TIDAK dibuka"
            Log.w(TAG, lastError!!)
            return false
        }

        // Batalkan auto-close yang masih tertunda (palang dibuka ulang).
        cancelScheduledClose()

        return when (val hasil = runBarrierIo { blockingOpen(tr, channel) }) {
            is IoOutcome.Success -> if (hasil.value) {
                lastError = null
                scheduleAutoClose(channel)
                Log.i(TAG, "buka palang channel=$channel -> true")
                true
            } else {
                lastError = "Respons gerbang tidak dikenali (channel $channel) — palang TIDAK dibuka" + balasMentah()
                Log.w(TAG, lastError!!)
                false
            }
            IoOutcome.TimedOut -> {
                lastError = "Gerbang tidak merespons dalam ${IO_TIMEOUT_MS} ms — palang TIDAK dibuka" + balasMentah()
                Log.w(TAG, lastError!!)
                false
            }
            is IoOutcome.Failed -> {
                lastError = "Kesalahan komunikasi palang: ${hasil.cause.javaClass.simpleName} — palang TIDAK dibuka"
                Log.e(TAG, lastError!!)
                false
            }
        }
    }

    /**
     * ⭐ Tutup palang (untuk siklus berikutnya / auto-close).
     */
    suspend fun close(context: Context? = null, channel: Int = defaultChannel): Boolean {
        val tr = transport ?: return false
        val ok = when (val hasil = runBarrierIo { blockingClose(tr, channel) }) {
            is IoOutcome.Success -> hasil.value
            IoOutcome.TimedOut -> false
            is IoOutcome.Failed -> false
        }
        if (!ok) {
            lastError = "Palang gagal ditutup (channel $channel)"
            Log.w(TAG, lastError!!)
        }
        return ok
    }

    /** Batalkan auto-close yang terjadwal (dipakai test & saat palang dibuka ulang). */
    internal fun cancelScheduledClose() {
        closeJob?.cancel()
        closeJob = null
    }

    /**
     * ⭐ Jalankan [block] (blocking) di thread I/O dengan **batas keras**.
     *
     * Batas ditegakkan di thread (bukan lewat `withTimeout`) ⇒ blocking call
     * yang macet **tetap** bisa dihentikan tepat waktu.
     */
    private fun runBarrierIo(block: () -> Boolean): IoOutcome {
        val future = ioExecutor.submit(Callable { block() })
        return try {
            val nilai = future.get(IO_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            IoOutcome.Success(nilai)
        } catch (e: TimeoutException) {
            future.cancel(true)
            Log.w(TAG, "operasi palang melewati batas ${IO_TIMEOUT_MS} ms — dibatalkan")
            IoOutcome.TimedOut
        } catch (e: InterruptedException) {
            future.cancel(true)
            Thread.currentThread().interrupt()
            IoOutcome.Failed(e)
        } catch (e: ExecutionException) {
            IoOutcome.Failed(e.cause ?: e)
        }
    }

    /**
     * ⭐⭐⭐ Tambahkan respons mentah mentah ke pesan error (30 Des 2026).
     *
     * Tujuannya: **layar jadi alat bukti**. Tanpa ini, teknisi yang tidak
     * punya ADB hanya melihat "tidak merespons dalam X ms" dan tidak bisa
     * memastikan apakah board diam total atau membalas dengan format lain.
     */
    private fun balasMentah(): String {
        val raw = lastRawResponse ?: return ""
        return " ⓘ balasan terakhir: [" + raw.trim() + "]"
    }

    /**
     * ⭐⭐⭐ Menjalankan perintah buka (blocking) — dipanggil di thread I/O.
     *
     * 30 Des 2026 — + **1x percobaan ulang** + **log respons mentah**.
     *
     * Log respons mentah WAJIB ada: tanpa itu, di device kita hanya tahu
     * "tidak merespons dalam X ms" tanpa tahu **apa** yang sebenarnya
     * dibalas board (mis. `"OUTPUT1 ON OK"` vs `"OUTPUT ON OK"` vs kosong).
     */
    private fun blockingOpen(tr: BarrierTransport, channel: Int): Boolean {
        return try {
            kirimPalang(tr, GateBarrierProtocol.openCommand(channel), "buka")
        } catch (t: Throwable) {
            Log.e(TAG, "gagal buka palang: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /**
     * ⭐⭐⭐ Kirim satu perintah palang + tunggu respons, dengan **1x percobaan
     * ulang** dan **log respons mentah** (30 Des 2026).
     *
     * @param label `buka` atau `tutup` — hanya untuk log.
     */
    private fun kirimPalang(tr: BarrierTransport, perintah: String, label: String): Boolean {
        var percobaan = 0
        while (percobaan < IO_RETRY_COUNT) {
            percobaan++
            val mulai = System.currentTimeMillis()
            val respons = tr.send(perintah)
            val durasi = System.currentTimeMillis() - mulai
            val teks = respons ?: "NULL"
            lastRawResponse = respons
            Log.i(TAG, "palang $label percobaan=" + percobaan + " perintah=" + perintah + " durasi=" + durasi + "ms respons=[" + teks + "]")
            // ⭐⭐⭐ 30 Des 2026 — respons board ASLI = `*out1onok#` / `*out1offok#`
            // ⇒ cocokkan dengan PERINTAH (channel diverifikasi), fail-closed.
            if (GateBarrierProtocol.matchesCommand(respons, perintah)) return true
            // Ada jawaban tapi tidak dikenali ⇒ jangan ulangi (fail-closed).
            if (respons != null) return false
            // Board diam ⇒ coba sekali lagi.
            Log.w(TAG, "palang $label tidak dijawab (percobaan " + percobaan + ") — ulangi")
        }
        return false
    }

    /**
     * ⭐⭐⭐ Menjalankan perintah tutup (blocking) — dipanggil di thread I/O.
     *
     * 30 Des 2026 — + **1x percobaan ulang** + **log respons mentah**
     * (sama seperti [blockingOpen]).
     */
    private fun blockingClose(tr: BarrierTransport, channel: Int): Boolean {
        return try {
            kirimPalang(tr, GateBarrierProtocol.closeCommand(channel), "tutup")
        } catch (t: Throwable) {
            Log.e(TAG, "gagal tutup palang: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /**
     * ⭐ Jadwalkan penutupan otomatis setelah [openHoldMs].
     *
     * Tujuannya: relay tidak nyangkut terbuka kalau app mati / macet.
     */
    private fun scheduleAutoClose(channel: Int) {
        cancelScheduledClose()
        closeJob = scope.launch {
            delay(openHoldMs)
            val tr = transport ?: return@launch
            runBarrierIo { blockingClose(tr, channel) }
            Log.i(TAG, "auto-close palang channel=$channel setelah ${openHoldMs} ms")
        }
    }
}
