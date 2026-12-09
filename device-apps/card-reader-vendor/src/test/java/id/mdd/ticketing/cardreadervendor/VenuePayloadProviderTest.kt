package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * TEST - sumber payload venue untuk jalur top-up native.
 *
 * Aturan yang dijaga test ini:
 * - file forged selalu menang atas file venue asli;
 * - file venue asli dipakai kalau file forged tidak ada;
 * - tidak ada payload sama sekali -> null (fallback DECARD, bukan crash);
 * - payload kosong/blank dianggap tidak ada;
 * - forge (VendorPayloadForge) HANYA jalan kalau benar-benar dibutuhkan.
 *
 * Test ini TIDAK pernah memanggil native sungguhan - bagian forge diuji
 * dengan engine palsu yang hanya mencatat panggilan.
 */
class VenuePayloadProviderTest {

    /** Seed sintetis (bukan seed device sungguhan). */
    private val seed = "TESTSEED0000000"

    /** Triple sintetis 16 byte - bukan key venue sungguhan. */
    private val mk = "000102030405060708090A0B0C0D0E0F"
    private val mc = "101112131415161718191A1B1C1D1E1F"
    private val wkVenue = "202122232425262728292A2B2C2D2E2F"

    /** Kunci sintetis "kartu" 16 byte (isi blok 4 pada fixture). */
    private val cardKeyHex = "303132333435363738393A3B3C3D3E3F"

    @Before
    fun resetForgeCounter() {
        VenuePayloadProvider.resetForgeCounter()
    }

    // ── Test pemilihan file ─────────────────────────────────────────

    @Test
    fun `file forged dipilih kalau ada`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_FORGED, "AABB")
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, "CCDD")

        val selected = VenuePayloadProvider.select(dir)

        assertNotNull(selected)
        assertEquals("AABB", selected!!.hex)
        assertTrue(selected.forged)
        assertEquals(VenuePayloadProvider.FILE_FORGED, selected.source)
    }

    @Test
    fun `file venue asli dipilih kalau file forged tidak ada`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, "CCDD")

        val selected = VenuePayloadProvider.select(dir)

        assertNotNull(selected)
        assertEquals("CCDD", selected!!.hex)
        assertTrue(!selected.forged)
        assertEquals(VenuePayloadProvider.FILE_VENUE, selected.source)
    }

    @Test
    fun `tidak ada file payload berarti null - fallback DECARD`() {
        val dir = tmpDir()

        assertNull(VenuePayloadProvider.select(dir))
        assertNull(VenuePayloadProvider.resolve(dir, seed, null))
    }

    @Test
    fun `payload kosong atau blank dianggap tidak ada`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_FORGED, "   \n\t  ")

        assertNull(VenuePayloadProvider.select(dir))

        // Blank di file forged -> file venue asli yang dipakai.
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, "EEFF")
        val selected = VenuePayloadProvider.select(dir)
        assertNotNull(selected)
        assertEquals("EEFF", selected!!.hex)
        assertEquals(VenuePayloadProvider.FILE_VENUE, selected.source)
    }

    @Test
    fun `forge tidak dipanggil saat pemilihan file biasa`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_FORGED, "AABB")
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, "CCDD")

        VenuePayloadProvider.select(dir)
        VenuePayloadProvider.venueFile(dir)
        VenuePayloadProvider.forgedFile(dir)

        assertEquals(0, VenuePayloadProvider.forgeInvocationCount)
    }

    // ── Test parsing payload ────────────────────────────────────────

    @Test
    fun `field MDD_WK dibaca dari plaintext payload`() {
        val plain = VendorPayloadForge.buildPlain(
            linkedMapOf("MDD_MK" to mk, "MDD_MC" to mc, "MDD_WK" to wkVenue),
        )

        assertEquals(wkVenue, VenuePayloadProvider.workingKeyOf(plain))
        assertNull(VenuePayloadProvider.workingKeyOf("SIGNATURE 1.00\nTANPA = 1"))
    }

    // ── Test forge on-demand (tanpa native) ─────────────────────────

    @Test
    fun `payload venue tidak di-forge walau MDD_WK tidak cocok dengan kartu`() {
        // ⭐ Kontrak berubah (Tahap 8): jalur TULIS native memakai payload venue
        //   APA ADINYA. Forge=on-demand merusak Key B turunan sehingga auth
        //   tulis ditolak 0x5001. Bukti: kartu CB77F59F, top-up sukses
        //   `status=0x0000` hanya dengan payload venue tanpa forge.
        val dir = tmpDir()
        val venuePayload = syntheticPayload(wkVenue)
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, venuePayload)

        val engine = FakeForgeEngine(hexToBytes(cardKeyHex))
        val result = VenuePayloadProvider.resolve(dir, seed, engine)

        assertNotNull(result)
        assertTrue("payload venue tidak boleh di-forge", !result!!.forged)
        assertEquals(VenuePayloadProvider.FILE_VENUE, result.source)
        assertEquals("forge tidak boleh dipanggil", 0, VenuePayloadProvider.forgeInvocationCount)

        // Sesi native TIDAK dibuka untuk memancing kunci kartu.
        assertEquals(0, engine.detectCalls)
        assertEquals(0, engine.sessionCalls)
        assertEquals(0, engine.releaseCalls)

        // Isi payload tetap venue: MDD_WK bukan kunci kartu.
        val key24 = VendorPayloadForge.buildKey(seed)
        val plain = VendorPayloadForge.decrypt(result.hex, key24)
        assertEquals(wkVenue, VenuePayloadProvider.workingKeyOf(plain))
    }

    @Test
    fun `payload venue dipakai apa adanya tanpa membuka sesi native`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, syntheticPayload(wkVenue))

        val engine = FakeForgeEngine(hexToBytes(wkVenue))
        val result = VenuePayloadProvider.resolve(dir, seed, engine)

        assertNotNull(result)
        assertTrue(!result!!.forged)
        assertEquals(VenuePayloadProvider.FILE_VENUE, result.source)
        assertEquals(0, VenuePayloadProvider.forgeInvocationCount)

        // Sesi native cukup dibuka di jalur tulis, bukan saat resolve.
        assertEquals(0, engine.sessionCalls)
        assertEquals(0, engine.releaseCalls)
    }

    @Test
    fun `payload dari file forged dipakai tanpa sesi native`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_FORGED, syntheticPayload(wkVenue))

        val engine = FakeForgeEngine(hexToBytes(cardKeyHex))
        val result = VenuePayloadProvider.resolve(dir, seed, engine)

        assertNotNull(result)
        assertTrue(result!!.forged)
        assertEquals(VenuePayloadProvider.FILE_FORGED, result.source)
        assertEquals(0, VenuePayloadProvider.forgeInvocationCount)
        assertEquals(0, engine.sessionCalls)
        assertEquals(0, engine.releaseCalls)
    }

    // ── Helper ──────────────────────────────────────────────────────

    private fun tmpDir(): File {
        val dir = Files.createTempDirectory("venue-payload-test").toFile()
        dir.deleteOnExit()
        return dir
    }

    private fun writePayload(dir: File, name: String, content: String) {
        File(dir, name).writeText(content)
    }

    /** Payload venue sintetis (hex terenkripsi) dengan `MDD_WK` tertentu. */
    private fun syntheticPayload(workingKeyHex: String): String {
        val key24 = VendorPayloadForge.buildKey(seed)
        val plain = VendorPayloadForge.buildPlain(
            linkedMapOf("MDD_MK" to mk, "MDD_MC" to mc, "MDD_WK" to workingKeyHex),
        )
        return VendorPayloadForge.encrypt(plain, key24)
    }

    private fun hexToBytes(hex: String): ByteArray =
        ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }

    /**
     * Engine palsu - hanya mencatat panggilan, tidak menyentuh native.
     */
    private class FakeForgeEngine(private val cardKey: ByteArray?) :
        VenuePayloadProvider.ForgeEngine {

        var detectCalls = 0
        var sessionCalls = 0
        var releaseCalls = 0

        override fun <T> runExclusive(block: () -> T): T = block()

        override fun detectCard(timeoutMs: Int): Boolean {
            detectCalls++
            return cardKey != null
        }

        override fun openVendorSession(payload: String): VendorCardSession.Result {
            sessionCalls++
            return VendorCardSession.Result(
                ok = cardKey != null,
                cardKey = cardKey,
                error = if (cardKey == null) "kartu tidak ada" else null,
            )
        }

        override fun releaseCard() {
            releaseCalls++
        }
    }
}
