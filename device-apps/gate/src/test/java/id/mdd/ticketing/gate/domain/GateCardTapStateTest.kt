package id.mdd.ticketing.gate.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST JALUR TAP KARTU DI GATE — state machine gate.
 *
 * Menguji transisi state untuk jalur **kartu** (bukan tiket QR):
 * ```
 * tap kartu → baca → potong saldo → palang terbuka → boleh tap berikutnya
 * ```
 */
class GateCardTapStateTest {

    @Test
    fun `tap kartu sukses - state jadi CardGateOpen dengan sisa saldo`() {
        val state = GateFlow.onCardTapSuccess(balanceAfter = 17_500)

        assertTrue("state harus CardGateOpen", state is GateState.CardGateOpen)
        assertEquals("sisa saldo harus tampil", 17_500, (state as GateState.CardGateOpen).balanceAfter)
        assertEquals("penanda tiket", "KARTU", state.ticketNo)
    }

    @Test
    fun `tap kartu sukses - operator boleh tap berikutnya`() {
        val state = GateFlow.onCardTapSuccess(balanceAfter = 17_500)

        assertTrue(
            "⭐ setelah palang terbuka, operator boleh lanjut tap",
            GateFlow.canScanNext(state),
        )
    }

    @Test
    fun `tiket QR redeemed - operator BELUM boleh scan berikutnya`() {
        val state = GateFlow.onRedeemSuccess(ticketNo = "T-001", terminal = "GATE-01")

        assertFalse(
            "⭐ masih menunggu exit, tidak boleh scan berikutnya",
            GateFlow.canScanNext(state),
        )
    }

    @Test
    fun `error - operator boleh coba lagi`() {
        val state = GateFlow.onError(
            current = GateState.Busy(Operation.CARD_TAP),
            code = -1,
            message = "Saldo tidak cukup",
        )

        assertTrue("setelah error, operator boleh coba lagi", GateFlow.canScanNext(state))
        assertEquals(
            "error harus tahu operasi mana yang gagal",
            Operation.CARD_TAP,
            (state as GateState.Error).operation,
        )
    }

    @Test
    fun `error tanpa konteks busy - fallback ke INQUIRY`() {
        val state = GateFlow.onError(
            current = GateState.Idle,
            code = -1,
            message = "x",
        )

        assertEquals(Operation.INQUIRY, (state as GateState.Error).operation)
    }

    @Test
    fun `busy CARD_TAP - operator tidak boleh scan berikutnya`() {
        val state = GateState.Busy(Operation.CARD_TAP)

        assertFalse("selagi proses kartu, jangan terima scan lain", GateFlow.canScanNext(state))
    }
}
