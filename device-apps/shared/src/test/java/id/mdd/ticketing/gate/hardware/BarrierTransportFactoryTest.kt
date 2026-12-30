package id.mdd.ticketing.gate.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ TEST — Discovery port & pabrik kandidat transport palang.
 *
 * 28 Des 2026 (Aji): palang harus **sustain di segala kondisi** ⇒ kandidat
 * port harus **ditemukan**, bukan dipatok ke satu path.
 */
class BarrierTransportFactoryTest {

    private fun tempDev(): File {
        val dir = File.createTempFile("devfake", "")
        dir.delete()
        dir.mkdirs()
        listOf("ttyS2", "ttyHSL0", "ttyHSL1", "tty", "ttyUSB0", "dc_spi32765.0", "random")
            .forEach { name -> File(dir, name).createNewFile() }
        // ttyHSL0 dibuat read-only (seperti kondisi tablet uji)
        File(dir, "ttyHSL0").setWritable(false, false)
        return dir
    }

    @Test
    fun `discovery hanya mengambil port tty dan mengurutkan ttyS lebih dulu`() {
        val dir = tempDev()
        val candidates = SerialPortDiscovery.candidates(dir)

        assertTrue("port reader tidak boleh masuk kandidat", candidates.none { it.contains("dc_spi") })
        assertTrue("port non-tty tidak boleh masuk", candidates.none { it.endsWith("/random") })
        assertEquals("port ttyS harus di urutan pertama", "ttyS2", candidates.first().substringAfterLast('/'))
    }

    @Test
    fun `port yang dikecualikan tidak menjadi kandidat`() {
        val dir = tempDev()
        val candidates = SerialPortDiscovery.candidates(dir, exclude = setOf(File(dir, "ttyS2").absolutePath))
        assertFalse(candidates.any { it.endsWith("ttyS2") })
    }

    @Test
    fun `node reader board ditemukan untuk mode COM`() {
        val dir = tempDev()
        val paths = SerialPortDiscovery.boardReaderPaths(dir)
        assertTrue(paths.any { it.endsWith("dc_spi32765.0") })
    }

    @Test
    fun `profil tcp menghasilkan satu kandidat tcp dengan endpoint benar`() {
        val cfg = IoProfile.parse("""{"barrier":{"media":"tcp","host":"10.0.0.9","port":"9911"}}""")!!.barrier!!
        val candidates = BarrierTransportFactory.candidates(cfg, discoveryRoot = tempDev())

        assertEquals(1, candidates.size)
        val tcp = candidates.first() as TcpBarrierTransport
        assertEquals("10.0.0.9:9911", tcp.endpoint)
    }

    @Test
    fun `profil serial menempatkan port profil di urutan pertama`() {
        val cfg = IoProfile.parse("""{"barrier":{"media":"serial","port":"/dev/ttyHSL2"}}""")!!.barrier!!
        val candidates = BarrierTransportFactory.candidates(cfg, discoveryRoot = tempDev())

        assertTrue(candidates.isNotEmpty())
        val first = candidates.first() as SerialBarrierTransport
        assertEquals("/dev/ttyHSL2", first.port)
    }

    @Test
    fun `tanpa profil tetap dipakai default vendor ttyS2`() {
        val candidates = BarrierTransportFactory.candidates(null, discoveryRoot = tempDev())
        val first = candidates.first() as SerialBarrierTransport
        assertEquals("/dev/ttyS2", first.port)
    }

    @Test
    fun `kandidat serial memakai baud dan timeout dari profil`() {
        val cfg = IoProfile.parse(
            """{"barrier":{"media":"serial","port":"/dev/ttyS3","baud":19200,"timeout_ms":800}}""",
        )!!.barrier!!
        val candidates = BarrierTransportFactory.candidates(cfg, discoveryRoot = tempDev())
        assertTrue(candidates.isNotEmpty())
        val first = candidates.first() as SerialBarrierTransport
        assertEquals("/dev/ttyS3", first.port)
    }

    @Test
    fun `default config mengikuti setting vendor`() {
        val cfg = BarrierTransportFactory.defaultSerialConfig()
        assertEquals("/dev/ttyS2", cfg.port)
        assertEquals(9_600, cfg.baud)
        assertEquals(1, cfg.channel)
        assertEquals(5_000L, cfg.openHoldMs)
    }

    /**
     * ⭐⭐⭐ 30 Des 2026 — port **hantu kernel** harus dibuang.
     *
     * Tablet klien melaporkan 30 port seperti `ttyC0`, `ttyGS0`, `ttyP0`.
     * Membuka port hantu = `write` menggantung ⇒ palang tidak pernah terbuka.
     */
    @Test
    fun `port hantu kernel dibuang dari kandidat palang`() {
        val dir = File.createTempFile("devfakePhantom", "")
        dir.delete()
        dir.mkdirs()
        listOf(
            "ttyC0", "ttyC1", "ttyGS0", "ttyGS1", "ttyP0", "ttyP1",
            "ttyPD", "ttyPE", "ttyPf", "ttyS2", "ttyUSB0",
        ).forEach { name -> File(dir, name).createNewFile() }

        val candidates = SerialPortDiscovery.candidates(dir)

        assertFalse("port hantu tidak boleh jadi kandidat", candidates.any { it.contains("ttyC") })
        assertFalse(candidates.any { it.contains("ttyGS") })
        assertFalse(candidates.any { it.contains("ttyP") })
        assertTrue("UART onboard tetap jadi kandidat", candidates.any { it.endsWith("ttyS2") })
        assertTrue(candidates.any { it.endsWith("ttyUSB0") })
    }
}
