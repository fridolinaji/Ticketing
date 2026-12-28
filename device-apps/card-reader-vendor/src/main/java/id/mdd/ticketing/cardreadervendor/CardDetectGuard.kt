package id.mdd.ticketing.cardreadervendor

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hasil satu operasi reader yang dibatasi deadline.
 */
sealed interface GuardResult<out T> {
    data class Value<T>(val value: T) : GuardResult<T>
    data class Failed(val cause: Throwable) : GuardResult<Nothing>
    object Timeout : GuardResult<Nothing>
    object Busy : GuardResult<Nothing>
}

/**
 * ⭐⭐⭐ Deadline paksa + single-flight untuk operasi reader yang memblokir.
 *
 * ⭐ LATAR: `dc_card_n_hex(int index)` (SDK DECARD, `BasicOper.java:116`)
 * **tidak punya parameter timeout** ⇒ pemanggil tidak bisa membatasi lama
 * tunggunya sendiri ⇒ UI bisa menggantung ("error muncul lama").
 * Guard memindahkan batas waktu ke sisi pemanggil.
 *
 * ⭐ Single-flight: hanya **satu** deteksi boleh berjalan pada satu waktu.
 * Tap kedua saat masih membaca ⇒ gagal **cepat** ([GuardResult.Busy]),
 * bukan menunggu (fail-closed, tidak menggantung).
 *
 * ⚠️ JNI tidak bisa dibatalkan. Kalau caller timeout, worker native tetap
 * berjalan sampai driver selesai ⇒ lock kartu tetap dipegang sampai itu.
 * Karena itu deteksi berikutnya dijawab [GuardResult.Busy] (cepat) alih-alih
 * menunggu lock selamanya.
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
            val future: Future<T> = executor.submit(
                Callable<T> {
                    try {
                        task()
                    } finally {
                        inFlight.set(false)
                    }
                },
            )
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
