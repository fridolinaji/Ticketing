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
        val first = candidates.first() as ChannelBoundTransport
        assertEquals("/dev/ttyHSL2", first.port)
    }

    @Test
    fun `tanpa profil tetap dipakai default vendor ttyS2`() {
        val candidates = BarrierTransportFactory.candidates(null, discoveryRoot = tempDev())
        val first = candidates.first() as ChannelBoundTransport
        assertEquals("/dev/ttyS2", first.port)
    }

    @Test
    fun `kandidat serial memakai baud dan timeout dari profil`() {
        val cfg = IoProfile.parse(
            """{"barrier":{"media":"serial","port":"/dev/ttyS3","baud":19200,"timeout_ms":800}}""",
        )!!.barrier!!
        val candidates = BarrierTransportFactory.candidates(cfg, discoveryRoot = tempDev())
        assertTrue(candidates.isNotEmpty())
        val first = candidates.first() as ChannelBoundTransport
        assertEquals("/dev/ttyS3", first.port)
        // ⭐ Baud dari profil harus dicoba pertama.
        assertEquals(19200, first.baud)
    }

    // ─────────────────────────────────────────────────────────────────────
    //  ⭐⭐⭐ 30 Des 2026 — kandidat matriks port × baud × channel.
    //
    //  Bukti DEX vendor `co.id.mdd.gatep18q`: channel palang =
    //  preference `GATE_INTERFACE_OUT` (Spinner `spGateOutputChannel`)
    //  ⇒ teknisi bisa menyetel channel 1/2/3 ⇒ app yang hardcode 1
    //  tidak akan pernah membuka palang di perangkat lain.
    // ─────────────────────────────────────────────────────────────────────

    @Test
    fun `matriks kandidat memuat semua channel relay`() {
        val candidates = BarrierTransportFactory.candidates(null, discoveryRoot = tempDev())
        val channels = candidates
            .filterIsInstance<ChannelBoundTransport>()
            .map { it.channel }
            .distinct()
            .sorted()

        // ⭐⭐⭐ 30 Des 2026 — board ASLI (terverifikasi via ADB) menjawab
        // pada channel 1/2/3, dan DEX vendor memuat `OUT 1`..`OUT 4`
        // ⇒ kandidat channel 1..4 (v0.3.9 hanya 1..3 ⇒ channel 4 terlewat).
        assertEquals(
            "channel 1..4 harus semuanya dicoba",
            listOf(1, 2, 3, 4),
            channels,
        )
    }

    @Test
    fun `kandidat pertama memakai port vendor baud vendor channel 1`() {
        val candidates = BarrierTransportFactory.candidates(null, discoveryRoot = tempDev())
        val first = candidates.first() as ChannelBoundTransport

        assertEquals("/dev/ttyS2", first.port)
        assertEquals(9600, first.baud)
        assertEquals(1, first.channel)
    }

    @Test
    fun `port firmware ttyHSL tidak dipakai sebagai palang`() {
        val candidates = BarrierTransportFactory.candidates(null, discoveryRoot = tempDev())
        val ports = candidates.filterIsInstance<ChannelBoundTransport>().mapNotNull { it.port }

        // ⭐ Di DEX vendor, ttyHSL1 dipakai FirmwareUpgrade.StartUpgrade
        assertFalse("ttyHSL tidak boleh jadi kandidat palang", ports.any { it.contains("ttyHSL") })
    }

    @Test
    fun `perintah ditulis ulang ke channel kandidat`() {
        val inner = RecordingTransport("OUTPUT OFF OK")
        val bound = ChannelBoundTransport(inner, channel = 2)

        bound.send(GateBarrierProtocol.openCommand(1))

        assertEquals("*OUT2ON#", inner.sent.last())
    }

    @Test
    fun `probe memakai channel kandidat`() {
        val inner = RecordingTransport("OUTPUT OFF OK")
        val bound = ChannelBoundTransport(inner, channel = 3)

        val ok = BarrierTransportFactory.probeWith(bound, null, 1)

        assertTrue("kandidat yang menjawab harus lolos probe", ok)
        assertEquals("*OUT3OFF#", inner.sent.last())
    }

    /** ⭐ Transport palsu yang mencatat perintah + mengembalikan respons tetap. */
    private class RecordingTransport(private val response: String?) : BarrierTransport {
        val sent = mutableListOf<String>()
        override fun send(command: String): String? {
            sent += command
            return response
        }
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
