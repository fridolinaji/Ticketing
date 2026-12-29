package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.card.CardKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST LOKET — NOL WRITE KARTU (Fase 1 plan kartu-token-uid).
 *
 * ⭐ Arsitektur kartu token UID (K-C): kartu **tidak pernah ditulis**.
 * Loket hanya:
 *  - registrasi ⇒ BACA UID + daftar ke server (persona diisi server)
 *  - top-up    ⇒ inquiry → confirm ke server (tidak ada tulis kartu)
 *
 * ⭐ Test ini mengunci:
 *  1. Registrasi membaca UID **tanpa aktivasi** dan tanpa tulis kartu.
 *  2. Koordinator tidak punya operasi tulis/aktivasi kartu sama sekali.
 */
class LoketCardCoordinatorServerTest {

    private fun coordinator(
        reader: FakeCardReader,
        deviceReady: Boolean = true,
    ) = LoketCardCoordinator(
        cardService = CardService(reader = reader, keys = CardKeys()),
        deviceReady = { deviceReady },
    )

    // ═══════════════════════════════════════════════════════════════════
    // 1. Registrasi tanpa aktivasi & tanpa tulis kartu
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `registrasi membaca UID tanpa autentikasi sektor`() {
        val reader = FakeCardReader(initialBalance = 100_000)

        val outcome = coordinator(reader).registerCard(cardNumber = "6281000000030001")

        assertNotNull("registrasi harus berhasil", outcome)
        assertEquals("4B0502B9112233", outcome!!.cardUidHex)
        assertEquals(
            "⛔ tidak boleh ada autentikasi sektor (aktivasi)",
            0,
            reader.authenticateCalls,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ REGRESI BUG 21 Des 2026 — 65488 "Kartu tidak ditemukan"
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `registrasi dengan uid dari tap tidak membaca kartu lagi`() {
        val reader = FakeCardReader(initialBalance = 100_000)

        val outcome = coordinator(reader).registerCard(
            cardNumber = "6281000000030009",
            knownUidHex = "4B0502B9112233",
        )

        assertNotNull("registrasi harus berhasil", outcome)
        assertEquals("UID harus memakai uid dari tap", "4B0502B9112233", outcome!!.cardUidHex)
        assertEquals(
            "⛔ reader TIDAK boleh disentuh lagi (kartu sudah dilepas operator)",
            0,
            reader.detectCalls,
        )
    }

    @Test
    fun `registrasi tanpa uid dari tap tetap membaca kartu fisik`() {
        val reader = FakeCardReader(initialBalance = 100_000)

        val outcome = coordinator(reader).registerCard(cardNumber = "6281000000030010")

        assertNotNull("registrasi harus berhasil", outcome)
        assertEquals("UID harus dari pembacaan kartu", "4B0502B9112233", outcome!!.cardUidHex)
        assertEquals("reader harus dibaca", 1, reader.detectCalls)
    }

    @Test
    fun `registrasi tidak menulis ke kartu`() {
        val reader = FakeCardReader(initialBalance = 100_000)

        coordinator(reader).registerCard(cardNumber = "6281000000030002")

        assertEquals("⛔ registrasi TIDAK boleh menulis kartu", 0, reader.writeCalls)
    }

    @Test
    fun `registrasi tidak membaca value block kartu`() {
        val reader = FakeCardReader(initialBalance = 100_000)

        coordinator(reader).registerCard(cardNumber = "6281000000030003")

        assertEquals(
            "⛔ value block tidak lagi otoritatif — tidak perlu dibaca",
            0,
            reader.readCalls,
        )
    }

    @Test
    fun `registrasi tanpa device key ditolak sebelum baca kartu`() {
        val reader = FakeCardReader(initialBalance = 100_000)

        val error = runCatching {
            coordinator(reader, deviceReady = false)
                .registerCard(cardNumber = "6281000000030004")
        }.exceptionOrNull()

        assertTrue("harus lempar exception", error is Exception)
        assertEquals("kartu tidak boleh disentuh tanpa kunci terverifikasi", 0, reader.detectCalls)
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. ⭐ Tidak ada jalur tulis / aktivasi kartu
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `koordinator tidak punya operasi tulis kartu untuk top up`() {
        // ⭐ Setelah K-C, top-up murni server. `writeTopUpToCard` TIDAK
        //   boleh ada lagi di koordinator — kalau masih ada, berarti masih
        //   ada jalur yang menulis value block kartu.
        val methods = LoketCardCoordinator::class.java.methods.map { it.name }.toSet()

        assertTrue(
            "writeTopUpToCard harus dihapus — tidak boleh ada tulis kartu",
            !methods.contains("writeTopUpToCard"),
        )
        assertTrue(
            "refundToCard harus dihapus — refund bukan ke kartu",
            !methods.contains("refundToCard"),
        )
        assertTrue(
            "restoreAfterFailedDeduct harus dihapus",
            !methods.contains("restoreAfterFailedDeduct"),
        )
    }

    @Test
    fun `tidak ada fungsi top up refund atau aktivasi kartu`() {
        val methods = LoketCardCoordinator::class.java.methods
            .map { it.name }
            .filter {
                it.contains("TopUp", ignoreCase = true) ||
                    it.contains("Write", ignoreCase = true) ||
                    it.contains("Refund", ignoreCase = true) ||
                    it.contains("Activate", ignoreCase = true)
            }

        assertTrue(
            "tidak boleh ada fungsi tulis/aktivasi kartu: $methods",
            methods.isEmpty(),
        )
    }

    @Test
    fun `koordinator tidak punya parameter activator`() {
        val constructorParams = LoketCardCoordinator::class.java.constructors
            .first()
            .parameters
            .map { it.name }

        assertTrue(
            "⛔ parameter activator harus dihapus — kartu tidak diaktivasi",
            !constructorParams.contains("activator"),
        )
    }
}
