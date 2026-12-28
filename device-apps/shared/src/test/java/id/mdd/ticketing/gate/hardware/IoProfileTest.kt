package id.mdd.ticketing.gate.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Profil I/O per perangkat (reader & palang).
 *
 * 28 Des 2026 (Aji): palang harus **sustain di segala kondisi** ⇒ konfigurasi
 * I/O harus **dari server**, bukan dipatok di APK.
 */
class IoProfileTest {

    @Test
    fun `json profil lengkap terbaca dengan benar`() {
        val json = """
            {
              "reader": { "mode": "com", "path": "/dev/dc_spi32765.0", "baud": 115200 },
              "barrier": { "media": "serial", "port": "/dev/ttyS2", "baud": 9600, "channel": 2, "open_hold_ms": 4000 }
            }
        """.trimIndent()

        val profile = IoProfile.parse(json)

        assertNotNull(profile)
        val reader = profile!!.reader!!
        assertEquals(ReaderMode.COM, reader.mode)
        assertEquals("/dev/dc_spi32765.0", reader.path)
        assertEquals(115_200, reader.baud)

        val barrier = profile.barrier!!
        assertEquals(BarrierMedia.SERIAL, barrier.media)
        assertEquals("/dev/ttyS2", barrier.port)
        assertEquals(9600, barrier.baud)
        assertEquals(2, barrier.channel)
        assertEquals(4_000L, barrier.openHoldMs)
    }

    @Test
    fun `profil tcp dengan host terbaca dan endpoint dirakit`() {
        val json = """{"barrier":{"media":"tcp","host":"192.168.2.50","port":"9911"}}"""
        val barrier = IoProfile.parse(json)!!.barrier!!
        assertEquals(BarrierMedia.TCP, barrier.media)
        assertEquals("192.168.2.50:9911", barrier.tcpEndpoint)
        assertNull(barrier.serialPort)
    }

    @Test
    fun `tcp tanpa host ditolak agar tidak menebak endpoint`() {
        val json = """{"barrier":{"media":"tcp","port":"9911"}}"""
        assertNull(IoProfile.parse(json)!!.barrier)
    }

    @Test
    fun `serial tanpa port ditolak`() {
        val json = """{"barrier":{"media":"serial","port":""}}"""
        assertNull(IoProfile.parse(json)!!.barrier)
    }

    @Test
    fun `channel di luar rentang dijepit ke satu sampai empat`() {
        val json = """{"barrier":{"media":"serial","port":"/dev/ttyS2","channel":9}}"""
        assertEquals(4, IoProfile.parse(json)!!.barrier!!.channel)
    }

    @Test
    fun `baud tidak valid memakai default`() {
        val json = """{"reader":{"mode":"com","path":"/dev/dc_spi32765.0","baud":0},"barrier":{"media":"serial","port":"/dev/ttyS2","baud":-5}}"""
        val profile = IoProfile.parse(json)!!
        assertEquals(115_200, profile.reader!!.baud)
        assertEquals(9_600, profile.barrier!!.baud)
    }

    @Test
    fun `perintah custom dari server dipakai apa adanya`() {
        val json = """
            {"barrier":{"media":"serial","port":"/dev/ttyS2",
              "open_command":"RELAY1=1","close_command":"RELAY1=0",
              "expect_open":"ON","expect_close":"OFF"}}
        """.trimIndent()
        val barrier = IoProfile.parse(json)!!.barrier!!
        assertEquals("RELAY1=1", barrier.openCommand)
        assertEquals("RELAY1=0", barrier.closeCommand)
        assertEquals("ON", barrier.expectOpen)
        assertEquals("OFF", barrier.expectClose)
    }

    @Test
    fun `json rusak tidak membuat crash dan menghasilkan profil kosong`() {
        assertNull(IoProfile.parse("{bukan json"))
        assertNull(IoProfile.parse(null))
        assertNull(IoProfile.parse(""))
        assertTrue(IoProfile.empty().reader == null)
    }

    @Test
    fun `field tak dikenal diabaikan agar aman terhadap server baru`() {
        val json = """{"barrier":{"media":"serial","port":"/dev/ttyS2","mystery":123},"future":true}"""
        assertEquals("/dev/ttyS2", IoProfile.parse(json)!!.barrier!!.port)
    }

    @Test
    fun `hint board reader vendor tersedia sebagai kandidat cadangan`() {
        assertTrue(ReaderConfig.VENDOR_BOARD_HINTS.isNotEmpty())
        assertTrue(ReaderConfig.VENDOR_BOARD_HINTS.any { it.first.startsWith("/dev/dc_") })
    }
}
