package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.gate.GateCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Uji state machine alur gerbang.
 *
 * DipURITY — alur gate adalah aturan bisnis inti; harus bisa dibuktikan
 * tanpa perangkat fisik.
 */
class GateFlowTest {

    @Test
    fun `inquiry success moves to ticket found`() {
        val state = GateFlow.onInquirySuccess("TKT-001", "GATE01", "2026-11-17 12:00:00")

        assertTrue(state is GateState.TicketFound)
        assertEquals("TKT-001", (state as GateState.TicketFound).ticketNo)
    }

    @Test
    fun `barrier may only open after redeem success`() {
        val found = GateFlow.onInquirySuccess("TKT-001", "GATE01", "")
        assertFalse("inquiry saja TIDAK boleh buka barrier", GateFlow.canOpenBarrier(found))

        val redeemed = GateFlow.onRedeemSuccess("TKT-001", "GATE01")
        assertTrue("redeem sukses HARUS boleh buka barrier", GateFlow.canOpenBarrier(redeemed))

        assertFalse(GateFlow.canOpenBarrier(GateState.Idle))
        assertFalse(GateFlow.canOpenBarrier(GateState.Completed("TKT-001")))
    }

    @Test
    fun `cannot scan next ticket while waiting for exit`() {
        val redeemed = GateFlow.onRedeemSuccess("TKT-001", "GATE01")

        assertFalse("masih menunggu exit -> jangan scan berikutnya", GateFlow.canScanNext(redeemed))
        assertFalse(GateFlow.canScanNext(GateState.GateOpen("TKT-001")))
        assertFalse(GateFlow.canScanNext(GateState.Busy(Operation.REDEEM)))

        assertTrue(GateFlow.canScanNext(GateState.Idle))
        assertTrue(GateFlow.canScanNext(GateState.Completed("TKT-001")))
        assertTrue(GateFlow.canScanNext(GateState.Error(602, "dipakai", Operation.INQUIRY)))
        assertTrue(GateFlow.canScanNext(GateFlow.onInquirySuccess("TKT-002", "GATE01", "")))
    }

    @Test
    fun `error keeps the operation that failed`() {
        val busy = GateState.Busy(Operation.REDEEM)

        val error = GateFlow.onError(busy, GateCode.TICKET_ALREADY_USED, "Tiket sudah pernah dipakai")

        assertTrue(error is GateState.Error)
        assertEquals(Operation.REDEEM, (error as GateState.Error).operation)
        assertEquals(GateCode.TICKET_ALREADY_USED, error.code)
    }

    @Test
    fun `exit success completes the cycle`() {
        val state = GateFlow.onExitSuccess("TKT-001")

        assertTrue(state is GateState.Completed)
        assertTrue(GateFlow.canScanNext(state))
    }

    @Test
    fun `operator messages cover all gate codes`() {
        assertEquals("Tiket sudah kedaluwarsa", GateFlow.operatorMessage(GateCode.TICKET_EXPIRED))
        assertEquals("Tiket sudah pernah dipakai", GateFlow.operatorMessage(GateCode.TICKET_ALREADY_USED))
        assertEquals("Tiket tidak ditemukan", GateFlow.operatorMessage(GateCode.NOT_FOUND))
        assertEquals("Berhasil", GateFlow.operatorMessage(GateCode.OK))
        assertTrue(GateFlow.operatorMessage(9999).contains("9999"))
    }

    @Test
    fun `only already-used ticket asks operator to scan next`() {
        assertTrue(GateFlow.shouldScanNext(GateCode.TICKET_ALREADY_USED))
        assertFalse(GateFlow.shouldScanNext(GateCode.TICKET_EXPIRED))
        assertFalse(GateFlow.shouldScanNext(GateCode.NOT_FOUND))
    }
}
