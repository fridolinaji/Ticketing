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
 * TEST - kontrak payload venue untuk jalur TULIS native (Tahap 8).
 *
 * Bukti lapangan (9 Des 2026, kartu venue CB77F59F, reader 9595:40961):
 *
 *   VendorTopUp: probe: pakai payload venue ASLI (tanpa forge)
 *   VendorTopUp: TOPUP cSessionId=1796803837 amount=100 -> ok=true status=0x0000
 *
 * Jadi payload venue ASLI (triple venue asli) menulis kartu dengan sukses,
 * meskipun `mddTicketingValidateKeyJNI` mengembalikan false.
 *
 * Dua aturan produksi yang dikunci test ini:
 *  1. resolve() TIDAK boleh meng-forge MDD_WK dengan kunci kartu.
 *     Forge membuat Key B turunan jadi salah sehingga tulis ditolak 0x5001.
 *  2. resolve() TIDAK boleh membuka sesi native untuk memancing kunci kartu.
 *     Sesi native cukup dibuka sekali, di jalur tulis.
 */
class VenuePayloadProviderNativeWriteTest {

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

    @Test
    fun `resolve tidak meng-forge walau kunci kartu beda dari WK venue`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, syntheticPayload(wkVenue))

        val engine = FakeForgeEngine(hexToBytes(cardKeyHex))
        val result = VenuePayloadProvider.resolve(dir, seed, engine)

        assertNotNull(result)
        assertTrue(
            "payload venue asli tidak boleh di-forge untuk jalur tulis",
            !result!!.forged,
        )
        assertEquals(VenuePayloadProvider.FILE_VENUE, result.source)
        assertEquals(
            "forge tidak boleh dipanggil sama sekali di jalur tulis",
            0,
            VenuePayloadProvider.forgeInvocationCount,
        )
    }

    @Test
    fun `resolve tidak membuka sesi native untuk memancing kunci kartu`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, syntheticPayload(wkVenue))

        val engine = FakeForgeEngine(hexToBytes(cardKeyHex))
        VenuePayloadProvider.resolve(dir, seed, engine)

        assertEquals("sesi native tidak boleh dibuka saat resolve", 0, engine.sessionCalls)
        assertEquals("kartu tidak boleh dideteksi saat resolve", 0, engine.detectCalls)
        assertEquals("kartu tidak boleh dilepas saat resolve", 0, engine.releaseCalls)
    }

    @Test
    fun `payload venue asli dipakai apa adanya - isi hex tidak berubah`() {
        val dir = tmpDir()
        val venuePayload = syntheticPayload(wkVenue)
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, venuePayload)

        val engine = FakeForgeEngine(hexToBytes(cardKeyHex))
        val result = VenuePayloadProvider.resolve(dir, seed, engine)

        assertNotNull(result)
        assertEquals(venuePayload, result!!.hex)
    }

    @Test
    fun `MDD_WK payload venue tetap yang asli setelah resolve`() {
        val dir = tmpDir()
        writePayload(dir, VenuePayloadProvider.FILE_VENUE, syntheticPayload(wkVenue))

        val engine = FakeForgeEngine(hexToBytes(cardKeyHex))
        val result = VenuePayloadProvider.resolve(dir, seed, engine)

        assertNotNull(result)
        val key24 = VendorPayloadForge.buildKey(seed)
        val plain = VendorPayloadForge.decrypt(result!!.hex, key24)
        assertNotNull(plain)
        assertEquals(
            "MDD_WK harus tetap WK venue, bukan kunci kartu",
            wkVenue,
            VenuePayloadProvider.workingKeyOf(plain!!),
        )
    }

    @Test
    fun `tanpa payload venue resolve mengembalikan null`() {
        val dir = tmpDir()

        assertNull(VenuePayloadProvider.resolve(dir, seed, FakeForgeEngine(null)))
        assertEquals(0, VenuePayloadProvider.forgeInvocationCount)
    }

    // -- Helper --

    private fun tmpDir(): File {
        val dir = Files.createTempDirectory("venue-native-write-test").toFile()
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

    /** Engine palsu - hanya mencatat panggilan, tidak menyentuh native. */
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
