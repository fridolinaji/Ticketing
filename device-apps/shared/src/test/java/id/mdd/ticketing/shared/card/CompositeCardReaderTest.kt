package id.mdd.ticketing.shared.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — PEMBACA KARTU DINAMIS (rantai transport).
 *
 * 28 Des 2026 — Aji: "kenapa gak reader-nya fleksibel? jangan hardcoded,
 * tapi dinamis sesuai device yang dipakai".
 *
 * Kenapa perlu:
 * APK Gate/Loket hanya bisa baca lewat reader DECARD USB `257B:A001`
 * (cocok eksak). Perangkat Gate klien diklaim punya **reader built-in**
 * ⇒ asumsi lama membuat "Kartu tidak ditemukan" selamanya.
 *
 * ⭐ Arsitektur **kartu token UID (K-C)**: kartu **tidak pernah ditulis**.
 * Satu-satunya operasi kartu = **baca UID** ⇒ satu-satunya hal yang perlu
 * di-*transport* adalah pembacaan UID ⇒ **rantai transport** cukup untuk
 * semua jenis reader.
 */
class CompositeCardReaderTest {

    /** Reader palsu: UID yang dikembalikan, atau null = tidak ada kartu. */
    private class Fake(
        override val id: String,
        private val available: Boolean,
        private val uid: String? = "CB77F59F",
        private val failWith: Exception? = null,
    ) : ProbeableCardReader {
        var attempts = 0
        override fun isAvailable(): Boolean = available
        override fun describe(): String = "$id(available=$available)"
        override fun findCard(timeoutMs: Int): CardHandle? {
            attempts++
            failWith?.let { throw it }
            return uid?.let {
                // ⭐ UID di CardHandle = byte MIFARE mentah (bukan ASCII).
                val bytes = ByteArray(it.length / 2) { i ->
                    it.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                }
                CardHandle(uid = bytes, tech = CardTech.MIFARE_CLASSIC)
            }
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean = false
        override fun readBlock(handle: CardHandle, block: Int): ByteArray = ByteArray(16)
        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean =
            throw UnsupportedOperationException("UID-token: tidak boleh menulis kartu")

        override fun isPresent(handle: CardHandle): Boolean = uid != null
        override fun release(handle: CardHandle) = Unit
        override fun <T> withExclusiveAccess(block: () -> T): T = block()
    }

    @Test
    fun `reader yang tidak tersedia dilewati dan reader berikutnya dipakai`() {
        val usb = Fake("DECARD_USB", available = false)
        val nfc = Fake("NFC_BUILTIN", available = true)
        val composite = CompositeCardReader(listOf(usb, nfc))

        val handle = composite.findCard(3000)

        assertEquals("CB77F59F", handle?.uidHex())
        assertEquals(0, usb.attempts)
        assertEquals(1, nfc.attempts)
    }

    @Test
    fun `transport aktif dilaporkan`() {
        val composite = CompositeCardReader(
            listOf(
                Fake("DECARD_USB", available = false),
                Fake("NFC_BUILTIN", available = true),
            ),
        )
        composite.findCard(3000)
        assertEquals("NFC_BUILTIN", composite.activeTransportId)
    }

    @Test
    fun `jika reader pertama gagal membaca kartu reader kedua dicoba`() {
        val usb = Fake("DECARD_USB", available = true, uid = null)
        val nfc = Fake("NFC_BUILTIN", available = true)
        val composite = CompositeCardReader(listOf(usb, nfc))

        val handle = composite.findCard(3000)

        assertEquals("CB77F59F", handle?.uidHex())
        assertEquals(1, usb.attempts)
        assertEquals(1, nfc.attempts)
    }

    @Test
    fun `semua reader gagal membaca kartu berarti null tanpa melempar`() {
        val composite = CompositeCardReader(
            listOf(
                Fake("DECARD_USB", available = true, uid = null),
                Fake("NFC_BUILTIN", available = true, uid = null),
            ),
        )
        assertNull(composite.findCard(3000))
    }

    @Test
    fun `tidak ada transport yang tersedia menghasilkan error jujur`() {
        val composite = CompositeCardReader(
            listOf(
                Fake("DECARD_USB", available = false),
                Fake("NFC_BUILTIN", available = false),
            ),
        )
        val error = runCatching { composite.findCard(3000) }.exceptionOrNull()

        assertTrue("harus lempar error jujur, bukan null diam-diam", error is CardException)
        val message = error!!.message.orEmpty()
        assertTrue(message.contains("DECARD_USB"))
        assertTrue(message.contains("NFC_BUILTIN"))
        // ⭐ TIDAK boleh menyebut "kartu tidak ditemukan" — itu menyesatkan
        assertTrue(
            "pesan jangan menyalahkan kartu",
            !message.contains("Kartu tidak ditemukan"),
        )
    }

    @Test
    fun `tidak ada reader yang terdaftar juga error jujur`() {
        val composite = CompositeCardReader(emptyList())
        val error = runCatching { composite.findCard(3000) }.exceptionOrNull()
        assertTrue(error is CardException)
    }

    @Test
    fun `operations tulis ditolak eksplisit karena arsitektur uid token`() {
        val composite = CompositeCardReader(listOf(Fake("DECARD_USB", available = true)))
        val handle = composite.findCard(3000)!!
        val error = runCatching {
            composite.writeBlock(handle, 12, ByteArray(16))
        }.exceptionOrNull()
        assertTrue(error is UnsupportedOperationException)
    }

    @Test
    fun `deskripsi diagnostik menyebut semua kandidat dan statusnya`() {
        val composite = CompositeCardReader(
            listOf(
                Fake("DECARD_USB", available = false),
                Fake("NFC_BUILTIN", available = true),
            ),
        )
        val text = composite.describe()
        assertTrue(text.contains("DECARD_USB"))
        assertTrue(text.contains("NFC_BUILTIN"))
        assertTrue(text.contains("aktif") || text.contains("aktif:"))
    }
}
