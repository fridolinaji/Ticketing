package id.mdd.ticketing.gate.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Transport palang TCP.
 *
 * 28 Des 2026: palang harus **sustain di segala kondisi** ⇒ multi-media.
 * Mode TCP juga membuat palang bisa dibuktikan **tanpa perangkat asli**
 * (simulator `tools/barrier-sim/palang_sim.py`).
 */
class TcpBarrierTransportTest {

    /** Kanal palsu: mencatat yang ditulis, mengembalikan respons berurutan. */
    private class FakeChannel(
        private val responses: MutableList<String?> = mutableListOf(),
    ) : ByteChannel {
        val written = mutableListOf<String>()
        var closed = false

        override fun write(text: String) {
            written += text
        }

        override fun readUntil(terminators: Set<Char>, timeoutMs: Long): String? =
            if (responses.isEmpty()) null else responses.removeAt(0)

        override fun close() {
            closed = true
        }
    }

    @Test
    fun `perintah dikirim dan respons mentah dikembalikan`() {
        val fake = FakeChannel(mutableListOf("OUTPUT ON OK"))
        val transport = TcpBarrierTransport("127.0.0.1", 9911) { fake }

        val response = transport.send("*OUT1ON#")

        assertEquals("OUTPUT ON OK", response)
        assertEquals(listOf("*OUT1ON#"), fake.written)
        assertTrue(GateBarrierProtocol.isSuccess(response))
    }

    @Test
    fun `kirim perintah kedua memakai kanal yang sama`() {
        val fake = FakeChannel(mutableListOf("OUTPUT ON OK", "OUTPUT OFF OK"))
        val transport = TcpBarrierTransport("127.0.0.1", 9911) { fake }

        transport.send("*OUT1ON#")
        val second = transport.send("*OUT1OFF#")

        assertEquals("OUTPUT OFF OK", second)
        assertEquals(2, fake.written.size)
    }

    @Test
    fun `tanpa respons hasil null dan kanal ditutup agar koneksi berikutnya bersih`() {
        val fake = FakeChannel(mutableListOf(null))
        val transport = TcpBarrierTransport("127.0.0.1", 9911) { fake }

        assertNull(transport.send("*OUT1ON#"))
        assertTrue("kanal harus ditutup setelah tidak ada respons", fake.closed)
    }

    @Test
    fun `exception saat menulis menghasilkan null bukan crash`() {
        val transport = TcpBarrierTransport("127.0.0.1", 9911) {
            object : ByteChannel {
                override fun write(text: String) = throw java.io.IOException("broken pipe")
                override fun readUntil(terminators: Set<Char>, timeoutMs: Long): String? = null
                override fun close() = Unit
            }
        }

        assertNull(transport.send("*OUT1ON#"))
    }

    @Test
    fun `endpoint dicatat untuk diagnostik tanpa secret`() {
        val transport = TcpBarrierTransport("192.168.2.50", 9911) { FakeChannel() }
        assertEquals("192.168.2.50:9911", transport.endpoint)
    }
}
