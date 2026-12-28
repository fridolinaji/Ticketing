package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ⭐⭐⭐ TEST — Deadline paksa untuk operasi reader yang memblokir.
 *
 * Latar: `dc_card_n_hex(int)` (SDK DECARD) **tidak punya parameter timeout**
 * ⇒ pemanggil tidak bisa membatasi lama tunggunya ⇒ UI bisa menggantung
 * ("error muncul lama"). Guard memindahkan batas waktu ke sisi pemanggil.
 */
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
            gate.runOnce(timeoutMs = 5000) {
                blocker.await(10, TimeUnit.SECONDS)
                "selesai"
            }
        }
        worker.start()
        Thread.sleep(200) // pastikan task pertama sedang berjalan
        val second = gate.runOnce(timeoutMs = 5000) { "kedua" }
        assertTrue(second is GuardResult.Busy)
        blocker.countDown()
        worker.join(3000)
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
