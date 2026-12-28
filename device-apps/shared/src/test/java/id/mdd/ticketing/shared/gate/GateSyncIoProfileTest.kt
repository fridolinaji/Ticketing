package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.gate.hardware.BarrierMedia
import id.mdd.ticketing.gate.hardware.IoProfile
import id.mdd.ticketing.gate.hardware.ReaderMode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Profil I/O ikut terbawa di respons `gate/sync`.
 *
 * 28 Des 2026: konfigurasi reader & palang per perangkat datang dari server
 * (`io_profile`) ⇒ perangkat berbeda tidak butuh rebuild APK.
 */
class GateSyncIoProfileTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    @Test
    fun `io profile terbaca dari payload gate sync`() {
        val payload = """
            {
              "terminal": "GATE01",
              "kode_gate": 2,
              "io_profile": {
                "reader":  { "mode": "com", "path": "/dev/dc_spi32765.0", "baud": 115200 },
                "barrier": { "media": "tcp", "host": "192.168.2.50", "port": "9911",
                             "channel": 1, "open_hold_ms": 5000 }
              }
            }
        """.trimIndent()

        val data = json.decodeFromString<GateSyncData>(payload)

        assertNotNull(data.ioProfile)
        val profile = IoProfile.from(data.ioProfile!!)
        assertEquals(ReaderMode.COM, profile.reader!!.mode)
        assertEquals("/dev/dc_spi32765.0", profile.reader!!.path)
        assertEquals(BarrierMedia.TCP, profile.barrier!!.media)
        assertEquals("192.168.2.50:9911", profile.barrier!!.tcpEndpoint)
    }

    @Test
    fun `payload lama tanpa io profile tetap aman`() {
        val data = json.decodeFromString<GateSyncData>("""{"terminal":"GATE01","kode_gate":2}""")
        assertNull(data.ioProfile)
        // ⭐ Profil kosong => device pakai heuristik/default sendiri.
        assertTrue(data.ioProfile?.let { IoProfile.from(it).reader } == null)
    }
}
