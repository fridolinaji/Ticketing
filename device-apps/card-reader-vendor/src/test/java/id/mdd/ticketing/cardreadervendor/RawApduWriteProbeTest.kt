package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ Test penjaga NAMA KELAS RECEIVER (15 Des 2026, Fase 1).
 *
 * Bug nyata yang tertangkap kelas ini:
 * `RawApduWriteProbe.ProbeReceiver` awalnya diletakkan DI DALAM
 * `companion object`. Kotlin/JVM lalu memberi nama
 * `RawApduWriteProbe$Companion$ProbeReceiver`, sedangkan manifest
 * mereferensikan `RawApduWriteProbe$ProbeReceiver`.
 *
 * Akibatnya broadcast gagal dengan
 * `ClassNotFoundException: Didn't find class
 *  id.mdd.ticketing.cardreadervendor.RawApduWriteProbe$ProbeReceiver`
 * — probe tidak pernah jalan, dan tidak ada error yang menunjuk ke
 * penyebab sebenarnya.
 *
 * Test ini mengunci nama JVM yang WAJIB dipakai manifest.
 */
class RawApduWriteProbeTest {

    @Test
    fun `ProbeReceiver adalah nested class langsung - bukan di dalam companion object`() {
        val name = RawApduWriteProbe.ProbeReceiver::class.java.name
        assertEquals(
            "id.mdd.ticketing.cardreadervendor.RawApduWriteProbe\$ProbeReceiver",
            name,
        )
    }

    @Test
    fun `ProbeReceiver bukan BroadcastReceiver di dalam Companion`() {
        // Penjaga tambahan: kalau nama contain "$Companion$", nama itu salah.
        val name = RawApduWriteProbe.ProbeReceiver::class.java.name
        assertTrue(
            "ProbeReceiver tidak boleh bersarang di dalam companion object: $name",
            !name.contains("\$Companion\$"),
        )
    }

    @Test
    fun `ProbeReceiver adalah BroadcastReceiver yang bisa di-instantiate`() {
        val r: BroadcastReceiver = RawApduWriteProbe.ProbeReceiver()
        assertTrue(r is BroadcastReceiver)
    }

    @Test
    fun `kartu stock sacrificial adalah satu-satunya yang boleh di-write`() {
        // Guard write di dalam probe: kalau kartu lain masuk, probe berhenti.
        val field = RawApduWriteProbe::class.java.getDeclaredField("ALLOWED_UID")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val allowed = field.get(null) as String
        assertEquals("CBD9049F", allowed)
    }
}
