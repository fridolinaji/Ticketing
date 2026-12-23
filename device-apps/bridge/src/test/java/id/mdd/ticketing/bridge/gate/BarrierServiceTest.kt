package id.mdd.ticketing.bridge.gate

import id.mdd.ticketing.gate.hardware.BarrierTransport
import id.mdd.ticketing.gate.hardware.GateBarrierProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ F6.10 — `BarrierService` memakai ulang `GateBarrierProtocol` byte-per-byte.
 *
 * ⭐ FASE 1 — `Transport` kini `BarrierTransport` (modul `:shared`), satu tipe
 * untuk `:gate` + `:bridge`.
 */
class BarrierServiceTest {

    /** Transport palsu: mencatat perintah, mengembalikan respons tetap. */
    private class FakeTransport(private val response: String?) : BarrierTransport {
        val sent = mutableListOf<String>()

        override fun send(command: String): String? {
            sent.add(command)
            return response
        }
    }

    @Test
    fun `perintah buka persis sama dengan GateBarrierProtocol`() {
        val transport = FakeTransport(response = "OUTPUT ON OK")
        val service = BarrierService(transport)

        service.open(channel = 2)

        assertEquals(1, transport.sent.size)
        assertEquals(GateBarrierProtocol.openCommand(2), transport.sent[0])
    }

    @Test
    fun `perintah tutup persis sama dengan GateBarrierProtocol`() {
        val transport = FakeTransport(response = "OUTPUT ON OK")
        val service = BarrierService(transport)

        service.close(channel = 1)

        assertEquals(GateBarrierProtocol.closeCommand(1), transport.sent[0])
    }

    @Test
    fun `respons sukses menghasilkan true`() {
        val service = BarrierService(FakeTransport(response = "OUTPUT ON OK"))

        assertTrue(service.open())
    }

    @Test
    fun `respons gagal menghasilkan false`() {
        val service = BarrierService(FakeTransport(response = "OUTPUT ON FAIL"))

        assertFalse(service.open())
    }

    @Test
    fun `tanpa respons menghasilkan false`() {
        val service = BarrierService(FakeTransport(response = null))

        assertFalse(service.open())
    }
}
