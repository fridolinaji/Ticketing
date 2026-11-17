package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.shared.api.TicketingCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Uji state machine alur loket.
 *
 * Fokus: aturan dua fase top-up (inquiry tidak boleh kredit) — ini aturan
 * bisnis yang paling rawan merusak pengalaman pelanggan dan uang pelanggan.
 */
class LoketFlowTest {

    @Test
    fun `top-up inquiry does NOT credit balance`() {
        val state = LoketFlow.onTopupInquiry(
            approvalCode = "APPR-123",
            cardNumber = "CARD-001",
            amount = 50000,
            prevBalance = 100000,
            reffNo = "REFF-1",
        )

        assertTrue(state is LoketState.TopupAwaitingConfirm)
        assertFalse(
            "inquiry TIDAK boleh mengubah saldo",
            LoketFlow.inquiryCreditsBalance(state),
        )
        assertFalse(
            "setelah inquiry saldo belum dianggap berubah",
            LoketFlow.balanceChanged(state),
        )
        assertEquals(100000, (state as LoketState.TopupAwaitingConfirm).prevBalance)
    }

    @Test
    fun `top-up confirm DOES credit balance`() {
        val state = LoketFlow.onTopupConfirmed(
            cardNumber = "CARD-001",
            amount = 50000,
            lastBalance = 150000,
            reffNo = "REFF-1",
        )

        assertTrue(LoketFlow.balanceChanged(state))
        assertEquals(150000, (state as LoketState.TopupConfirmed).lastBalance)
    }

    @Test
    fun `confirm button only enabled when approval code present`() {
        val withCode = LoketFlow.onTopupInquiry("APPR-1", "CARD-001", 50000, 0, "R1")
        val withoutCode = LoketFlow.onTopupInquiry("", "CARD-001", 50000, 0, "R1")

        assertTrue(LoketFlow.canConfirmTopup(withCode))
        assertFalse(LoketFlow.canConfirmTopup(withoutCode))
        assertFalse(LoketFlow.canConfirmTopup(LoketState.Idle))
        assertFalse(LoketFlow.canConfirmTopup(LoketState.AmountsLoaded(listOf(10000))))
    }

    @Test
    fun `card must exist, not blocked, not suspect to be usable`() {
        val ok = LoketFlow.onCardValidated("CARD-001", "UID", 50000, false, false, true)
        val missing = LoketFlow.onCardValidated("CARD-002", "UID", 0, false, false, false)
        val blocked = LoketFlow.onCardValidated("CARD-003", "UID", 50000, true, false, true)
        val suspect = LoketFlow.onCardValidated("CARD-004", "UID", 50000, false, true, true)

        assertTrue(LoketFlow.isCardUsable(ok))
        assertFalse(LoketFlow.isCardUsable(missing))
        assertFalse(LoketFlow.isCardUsable(blocked))
        assertFalse(LoketFlow.isCardUsable(suspect))

        assertEquals("Kartu tidak terdaftar", LoketFlow.cardBlockReason(missing))
        assertEquals("Kartu diblokir", LoketFlow.cardBlockReason(blocked))
        assertEquals("Kartu ditandai suspect", LoketFlow.cardBlockReason(suspect))
        assertEquals("", LoketFlow.cardBlockReason(ok))
    }

    @Test
    fun `amounts come from server`() {
        val state = LoketFlow.onAmountsLoaded(listOf(10000, 25000, 50000))

        assertTrue(state is LoketState.AmountsLoaded)
        assertEquals(3, (state as LoketState.AmountsLoaded).amounts.size)
    }

    @Test
    fun `deduct and refund mark balance as changed`() {
        val deducted = LoketFlow.onDeducted("CARD-001", 25000, 75000, "R2")
        val refunded = LoketFlow.onRefunded("CARD-001", 25000, "R3")

        assertTrue(LoketFlow.balanceChanged(deducted))
        assertTrue(LoketFlow.balanceChanged(refunded))
    }

    @Test
    fun `operator messages use prepaid code vocabulary`() {
        assertEquals("Berhasil", LoketFlow.operatorMessage(TicketingCode.NO_ERROR))
        assertEquals("Saldo tidak cukup", LoketFlow.operatorMessage(TicketingCode.ERROR_INSUFFICIENT_FUND))
        assertEquals("Kartu tidak ditemukan", LoketFlow.operatorMessage(TicketingCode.ERROR_CARD_NOT_FOUND))
        assertTrue(LoketFlow.operatorMessage(12345).contains("12345"))
    }
}
