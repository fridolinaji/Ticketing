package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Policy deteksi kartu (retry sampai deadline).
 *
 * Latar (lapangan 28 Des 2026, Gate APK "Kode 5 / Kartu tidak ditemukan"):
 * jalur native (MddNativeEngine) hanya melakukan **satu** percobaan
 * anti-collision ⇒ kartu yang diletakkan sedikit telat tidak pernah
 * terdeteksi ⇒ langsung "tidak ditemukan".
 *
 * Jalur DECARD bridge sudah mengulang sampai timeout; policy ini
 * menyamakan perilaku itu, TANPA JNI ⇒ bisa diuji penuh di JVM.
 */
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
        // 1 percobaan awal + 1 retry per 200 ms
        assertEquals(1 + (1000 / 200), call)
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

    @Test
    fun `jeda antar percobaan tidak melewati sisa deadline`() {
        val clock = VirtualClock()
        val loop = CardDetectLoop(now = { clock.nowMs }, sleep = { clock.sleep(it) })
        loop.run(timeoutMs = 150) { DetectAttempt.NoCard }
        // sisa deadline 150 ms ⇒ jeda terakhir dipotong jadi 150 ms, bukan 200 ms
        assertTrue(clock.sleeps.all { it <= 200L })
        assertTrue(clock.nowMs <= 150L)
    }
}
