package id.mdd.ticketing.gate.domain

import android.content.Context
import android.util.Log
import id.mdd.ticketing.bridge.gate.BarrierService
import id.mdd.ticketing.gate.hardware.BarrierTransport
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
     * Alasannya: 9600 baud, perintah ~10 byte + respons ~12 byte ⇒ transfer
     * sendiri < 50 ms. 1200 ms memberi ruang ~20x tanpa membuat operator
     * menunggu lama. Lewat dari ini ⇒ perangkat dianggap tidak merespons ⇒
     * palang **tidak** dibuka (fail-closed) ⇒ coordinator rollback ke server.
     */
    const val IO_TIMEOUT_MS = 1200L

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
                lastError = "Respons gerbang tidak dikenali (channel $channel) — palang TIDAK dibuka"
                Log.w(TAG, lastError!!)
                false
            }
            IoOutcome.TimedOut -> {
                lastError = "Gerbang tidak merespons dalam ${IO_TIMEOUT_MS} ms — palang TIDAK dibuka"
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

    /** Menjalankan perintah buka (blocking) — dipanggil di thread I/O. */
    private fun blockingOpen(tr: BarrierTransport, channel: Int): Boolean =
        try {
            BarrierService(tr).open(channel)
        } catch (t: Throwable) {
            Log.e(TAG, "gagal buka palang: ${t.javaClass.simpleName}: ${t.message}")
            false
        }

    /** Menjalankan perintah tutup (blocking) — dipanggil di `Dispatchers.IO`. */
    private fun blockingClose(tr: BarrierTransport, channel: Int): Boolean =
        try {
            BarrierService(tr).close(channel)
        } catch (t: Throwable) {
            Log.e(TAG, "gagal tutup palang: ${t.javaClass.simpleName}: ${t.message}")
            false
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
