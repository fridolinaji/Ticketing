package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.NativeActivationPort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — LOKET TIDAK MENGGUNAKAN AKTIVASI NATIVE LAGI.
 *
 * ⭐⚠️ File ini sebelumnya berisi test aktivasi kartu native
 * (`mddTicketingSetPerso` + `mddTicketingSetCardType`) — bukti keras di
 * hardware bahwa value block **tidak pernah bisa ditulis** lewat
 * `dc_write_hex`, sehingga aktivasi dulu dianggap wajib.
 *
 * ⭐⭐⭐ Pada arsitektur **kartu token UID (K-C)**, premis itu tidak lagi
 * relevan: kartu **tidak pernah ditulis sama sekali** — value block,
 * persona, tipe kartu, semuanya tidak disentuh. Aktivasi native adalah
 * **write ke kartu** ⇒ harus dihapus dari jalur produksi.
 *
 * ⭐ File ini mengunci bahwaported aktivasi native tidak lagi dipakai
 * oleh koordinator LOKET.
 */
class LoketNativeActivationTest {

    private companion object {
        /** UID kartu persona vendor `2BD2FA9E` (dalam byte). */
        val UID = byteArrayOf(
            0x2B, 0xD2.toByte(), 0xFA.toByte(), 0x9E.toByte(),
            0x11, 0x22, 0x33,
        )
    }

    /** Fake reader: mencatat semua operasi kartu. */
    private class FakeCardReader(var cardAbsent: Boolean = false) : CardReader {
        val calls = mutableListOf<String>()
        var writeCount = 0

        override fun findCard(timeoutMs: Int): CardHandle? {
            calls += "findCard"
            return if (cardAbsent) null else CardHandle(uid = UID, tech = CardTech.MIFARE_CLASSIC)
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
            calls += "authenticate($sector)"
            return true
        }

        override fun isPresent(handle: CardHandle): Boolean = !cardAbsent

        override fun readBlock(handle: CardHandle, block: Int): ByteArray {
            calls += "readBlock($block)"
            return ByteArray(16)
        }

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            calls += "writeBlock($block)"
            writeCount++
            return true
        }

        override fun release(handle: CardHandle) {
            calls += "release"
        }
    }

    /** Fake native port — kalau dipanggil, itu berarti regresi. */
    private class SpyNativePort : NativeActivationPort {
        var activateCalls = 0

        override fun activateNative(cardNumber: String): Boolean {
            activateCalls++
            return true
        }

        override fun readValueBlock(): ByteArray? = null
    }

    private val keys = CardKeys()

    private fun coordinator(reader: CardReader) =
        LoketCardCoordinator(
            cardService = CardService(reader = reader, keys = keys),
            deviceReady = { true },
        )

    // ═══════════════════════════════════════════════════════════════════
    // Guard: aktivasi native TIDAK lagi di jalur LOKET
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `koordinator LOKET tidak punya parameter activator native`() {
        val constructorParams = LoketCardCoordinator::class.java.constructors
            .first()
            .parameters
            .map { it.name }

        assertTrue(
            "⛔ `activator` harus dihapus — native activation adalah WRITE kartu",
            !constructorParams.contains("activator"),
        )
    }

    @Test
    fun `registrasi LOKET tidak menyentuh native port sama sekali`() {
        val reader = FakeCardReader()
        val port = SpyNativePort()

        // Port sengaja tidak di-wire ke koordinator — kalau koordinator
        // masih butuh aktivasi, compile akan gagal (parameter activator).
        val outcome = coordinator(reader).registerCard(cardNumber = "CARD-001")

        assertEquals(0, port.activateCalls)
        assertEquals("2BD2FA9E112233", outcome?.cardUidHex)
        assertEquals(
            "⛔ tidak boleh ada penulisan kartu",
            0,
            reader.writeCount,
        )
    }

    @Test
    fun `registrasi LOKET hanya memindai UID - tanpa auth sektor dan tanpa baca blok`() {
        val reader = FakeCardReader()

        coordinator(reader).registerCard(cardNumber = "CARD-002")

        assertTrue(
            "⛔ hanya findCard — tanpa autentikasi sektor (itu aktivasi)",
            reader.calls.none { it.startsWith("authenticate") },
        )
        assertTrue(
            "⛔ tanpa baca value block",
            reader.calls.none { it.startsWith("readBlock") },
        )
        assertTrue(
            "⛔ tanpa tulis blok",
            reader.calls.none { it.startsWith("writeBlock") },
        )
    }
}
