package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.TicketingCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Uji state machine gerbang mode KARTU.
 *
 * Membuktikan tiga aturan turunan §1 design doc:
 *  - **A** palang TIDAK BOLEH terbuka kalau potong saldo gagal
 *  - **B** potong berhasil tapi palang gagal → rollback ke kartu
 *  - **C** potong harus idempoten (anti tap ganda)
 */
class CardGateFlowTest {

    // ─────────────────────────────────────────────────────────────────────
    // Aturan A — palang tidak boleh terbuka saat saldo kurang
    // ─────────────────────────────────────────────────────────────────────

    @Test
    fun `saldo cukup menghasilkan state CardRead`() {
        val state = CardGateFlow.onCardRead(
            uidHex = "AABBCCDDEE",
            balance = 100000,
            fee = 50000,
            counter = 3,
        )

        assertTrue(state is CardGateState.CardRead)
        state as CardGateState.CardRead
        assertEquals(100000, state.balanceBefore)
        assertEquals(50000, state.fee)
        assertEquals(50000, state.balanceAfter)
        assertEquals(3, state.counter)
    }

    @Test
    fun `saldo kurang menghasilkan InsufficientFund dan palang tidak boleh dibuka`() {
        val state = CardGateFlow.onCardRead(
            uidHex = "AABBCCDDEE",
            balance = 10000,
            fee = 50000,
            counter = 3,
        )

        assertTrue(state is CardGateState.InsufficientFund)
        assertFalse(
            "⭐ ATURAN A: palang TIDAK boleh dibuka saat saldo kurang",
            CardGateFlow.canOpenBarrier(state),
        )
    }

    @Test
    fun `saldo tepat sama dengan biaya masih boleh dipotong`() {
        val state = CardGateFlow.onCardRead(
            uidHex = "AABBCCDDEE",
            balance = 50000,
            fee = 50000,
            counter = 1,
        )

        assertTrue("saldo == biaya harus cukup", state is CardGateState.CardRead)
    }

    @Test
    fun `palang hanya boleh dibuka setelah deduct sukses`() {
        val read = CardGateFlow.onCardRead("AABB", 100000, 50000, 2)

        assertFalse(
            "palang belum boleh dibuka sebelum deduct",
            CardGateFlow.canOpenBarrier(read),
        )

        val deducted = CardGateFlow.onDeductSuccess(read as CardGateState.CardRead)

        assertTrue(
            "⭐ palang boleh dibuka SETELAH deduct sukses",
            CardGateFlow.canOpenBarrier(deducted),
        )
    }

    @Test
    fun `deduct menaikkan counter anti replay`() {
        val read = CardGateFlow.onCardRead("AABB", 100000, 50000, 2) as CardGateState.CardRead
        val deducted = CardGateFlow.onDeductSuccess(read) as CardGateState.Deducted

        assertEquals("counter harus naik setelah deduct", 3, deducted.counter)
        assertEquals(100000, deducted.balanceBefore)
        assertEquals(50000, deducted.balanceAfter)
    }

    // ─────────────────────────────────────────────────────────────────────
    // Aturan B — rollback saat palang gagal
    // ─────────────────────────────────────────────────────────────────────

    @Test
    fun `palang gagal memicu state BarrierFailed dan butuh rollback`() {
        val read = CardGateFlow.onCardRead("AABB", 100000, 50000, 2) as CardGateState.CardRead
        val deducted = CardGateFlow.onDeductSuccess(read)

        val failed = CardGateFlow.onBarrierFailed(deducted as CardGateState.Deducted)

        assertTrue(failed is CardGateState.BarrierFailed)
        assertTrue(
            "⭐ ATURAN B: state BarrierFailed wajib minta rollback",
            CardGateFlow.needsRollback(failed),
        )
        assertEquals(
            "saldo awal harus tersimpan untuk rollback",
            100000,
            (failed as CardGateState.BarrierFailed).balanceBefore,
        )
        assertEquals(50000, failed.deducted)
    }

    @Test
    fun `rollback mengembalikan saldo penuh`() {
        val read = CardGateFlow.onCardRead("AABB", 100000, 50000, 2) as CardGateState.CardRead
        val deducted = CardGateFlow.onDeductSuccess(read) as CardGateState.Deducted
        val failed = CardGateFlow.onBarrierFailed(deducted)

        val rolledBack = CardGateFlow.onRollbackSuccess(failed as CardGateState.BarrierFailed)

        assertTrue(rolledBack is CardGateState.RolledBack)
        assertEquals(
            "⭐ saldo harus kembali penuh setelah rollback",
            100000,
            (rolledBack as CardGateState.RolledBack).restoredBalance,
        )
        assertFalse(
            "setelah rollback palang tidak boleh dibuka di state ini",
            CardGateFlow.canOpenBarrier(rolledBack),
        )
    }

    // ─────────────────────────────────────────────────────────────────────
    // Aturan C — anti tap ganda
    // ─────────────────────────────────────────────────────────────────────

    @Test
    fun `operator boleh scan berikutnya setelah error atau rollback`() {
        val read = CardGateFlow.onCardRead("AABB", 100000, 50000, 2) as CardGateState.CardRead
        val deducted = CardGateFlow.onDeductSuccess(read) as CardGateState.Deducted
        val failed = CardGateFlow.onBarrierFailed(deducted)
        val rolledBack = CardGateFlow.onRollbackSuccess(failed as CardGateState.BarrierFailed)

        assertTrue("boleh lanjut setelah rollback", CardGateFlow.canScanNext(rolledBack))
        assertTrue(
            "boleh lanjut setelah saldo kurang",
            CardGateFlow.canScanNext(
                CardGateFlow.onCardRead("AABB", 1000, 50000, 1),
            ),
        )
    }

    @Test
    fun `operator tidak boleh scan berikutnya saat masih memproses`() {
        val read = CardGateFlow.onCardRead("AABB", 100000, 50000, 2) as CardGateState.CardRead
        val deducted = CardGateFlow.onDeductSuccess(read)

        assertFalse("tidak boleh scan saat CardRead", CardGateFlow.canScanNext(read))
        assertFalse("tidak boleh scan saat Deducted", CardGateFlow.canScanNext(deducted))
        assertFalse(
            "tidak boleh scan saat Busy",
            CardGateFlow.canScanNext(CardGateState.Busy(CardStage.READ)),
        )
    }

    // ─────────────────────────────────────────────────────────────────────
    // Pesan operator
    // ─────────────────────────────────────────────────────────────────────

    @Test
    fun `pesan operator untuk saldo kurang menjelaskan gerbang tidak dibuka`() {
        val state = CardGateFlow.onCardRead("AABB", 10000, 50000, 1)

        val message = CardGateFlow.operatorMessage(state)

        assertTrue(
            "pesan harus menyebut saldo kurang: $message",
            message.contains("Saldo tidak cukup"),
        )
        assertTrue(
            "pesan harus tegas gerbang tidak dibuka: $message",
            message.contains("TIDAK dibuka"),
        )
    }

    @Test
    fun `pesan operator untuk kode error insufficient fund benar`() {
        // ⭐ T-7: kode yang BENAR (4099) harus punya pesan spesifik,
        // bukan "Unknown error".
        assertEquals(
            "Saldo tidak cukup",
            CardGateFlow.operatorMessage(TicketingCode.ERROR_INSUFFICIENT_FUND),
        )
    }

    @Test
    fun `pesan operator untuk kode error umum ada`() {
        listOf(
            TicketingCode.ERROR_CRC_ERROR,
            TicketingCode.ERROR_MIFARE_AUTH,
            TicketingCode.ERROR_CARD_NOT_FOUND,
        ).forEach { code ->
            val message = CardGateFlow.operatorMessage(code)
            assertFalse(
                "kode $code tidak boleh jadi pesan generik",
                message.contains("Gagal (kode"),
            )
        }
    }
}
