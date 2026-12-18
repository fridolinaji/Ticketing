package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST ORKESTRATOR KARTU DI LOKET — SERVER-AUTHORITATIVE.
 *
 * ⭐⚠️ File ini sebelumnya berisi test "KARTU DULU, SERVER SUSUL" —
 *arsitektur lama yang menulis value block kartu. **Isi diganti** pada Fase 1
 * plan kartu-token-uid (K-C): kartu tidak pernah ditulis.
 *
 * ⭐ Test detail ada di [LoketCardCoordinatorServerTest]. File ini
 * sengaja kept supaya tidak ada dua file menguji kontrak berbeda.
 */
class LoketCardCoordinatorTest {

    private fun service(reader: FakeCardReader) =
        CardService(reader = reader, keys = CardKeys())

    // ═══════════════════════════════════════════════════════════════════
    // Registrasi
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `registrasi - UID terbaca dan dikirim ke server`() {
        val reader = FakeCardReader()
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        val outcome = coordinator.registerCard(cardNumber = "CARD-001")

        assertNotNull("registrasi harus berhasil", outcome)
        assertEquals("4B0502B9112233", outcome!!.cardUidHex)
        assertEquals("CARD-001", outcome.cardNumber)
    }

    @Test
    fun `registrasi - tidak menulis ke kartu`() {
        val reader = FakeCardReader()
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        coordinator.registerCard(cardNumber = "CARD-002")

        assertEquals("⛔ registrasi tidak boleh menulis kartu", 0, reader.writeCalls)
        assertEquals("⛔ registrasi hanya boleh findCard", 1, reader.detectCalls)
    }

    @Test
    fun `registrasi - tidak membaca value block kartu`() {
        val reader = FakeCardReader()
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        coordinator.registerCard(cardNumber = "CARD-003")

        assertEquals("⛔ value block tidak otoritatif lagi", 0, reader.readCalls)
    }

    @Test
    fun `registrasi tanpa device key ditolak - kartu tidak disentuh`() {
        val reader = FakeCardReader()
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { false })

        val error = runCatching { coordinator.registerCard(cardNumber = "CARD-004") }
            .exceptionOrNull()

        assertTrue("harus lempar CardException", error is CardException)
        assertEquals(TicketingCode.DEVICE_KEY_NOT_READY, (error as CardException).ticketingCode)
        assertEquals(0, reader.detectCalls)
    }

    @Test
    fun `registrasi - kartu tidak terbaca menghasilkan null`() {
        val reader = FakeCardReader(failRead = true)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        val outcome = runCatching { coordinator.registerCard(cardNumber = "CARD-005") }
            .fold(onSuccess = { it }, onFailure = { null })

        assertNull("kartu tidak terbaca ⇒ tidak ada outcome", outcome)
    }

    // ═══════════════════════════════════════════════════════════════════
    // ⭐ NOL WRITE — guard arsitektur
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `koordinator tidak punya operasi tulis kartu`() {
        val methods = LoketCardCoordinator::class.java.methods.map { it.name }.toSet()

        assertTrue(
            "writeTopUpToCard harus dihapus",
            !methods.contains("writeTopUpToCard"),
        )
        assertTrue(
            "refundToCard harus dihapus",
            !methods.contains("refundToCard"),
        )
        assertTrue(
            "restoreAfterFailedDeduct harus dihapus",
            !methods.contains("restoreAfterFailedDeduct"),
        )
        assertTrue(
            "readCard harus dihapus — value block bukan sumber kebenaran",
            !methods.contains("readCard"),
        )
    }

    @Test
    fun `koordinator tidak punya fungsi top up atau refund ke kartu`() {
        val offending = LoketCardCoordinator::class.java.methods
            .map { it.name }
            .filter {
                it.contains("TopUp", ignoreCase = true) ||
                    it.contains("Write", ignoreCase = true) ||
                    it.contains("Refund", ignoreCase = true)
            }

        assertTrue("tidak boleh ada operasi tulis kartu: $offending", offending.isEmpty())
    }
}
