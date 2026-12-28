package id.mdd.ticketing.gate.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * ⭐⭐⭐ TEST END-TO-END — rantai palang terhadap **server TCP sungguhan**.
 *
 * 28 Des 2026 (Aji): palang harus bisa dibuktikan **tanpa perangkat Gate asli**.
 * ⇒ Test ini menjalankan controller relay4 sungguhan (socket TCP lokal) dan
 *   memakai **transport yang sama** dengan yang dipakai APK:
 *   `BarrierTransportFactory.buildAuto` → `AutoBarrierTransport` → `TcpBarrierTransport`.
 *
 * Yang dikunci:
 *  1. Probe (perintah TUTUP) berhasil ⇒ kandidat dianggap hidup.
 *  2. Perintah BUKA ⇒ respons `OUTPUT ON OK` ⇒ `GateBarrierProtocol.isSuccess` true.
 *  3. Perintah TUTUP ⇒ `OUTPUT OFF OK`.
 *  4. Server yang **diam** ⇒ `send` null ⇒ palang dianggap gagal (fail-closed).
 */
class BarrierChainEndToEndTest {

    /** ⭐ Controller relay4 palsu di socket TCP (meniru protocol vendor). */
    private class RelayServer(port: Int, respond: Boolean) {
        private val server = ServerSocket(port)
        private val executor = Executors.newSingleThreadExecutor()
        val commands = mutableListOf<String>()

        init {
            executor.submit {
                while (true) {
                    try {
                        val client = server.accept()
                        val input = client.getInputStream()
                        val output = client.getOutputStream()
                        val buf = StringBuilder()
                        while (true) {
                            val b = input.read()
                            if (b < 0) break
                            val ch = b.toChar()
                            buf.append(ch)
                            if (ch == '#' || ch == '\n') {
                                val cmd = buf.toString().trim()
                                buf.setLength(0)
                                if (cmd.isNotEmpty()) {
                                    synchronized(commands) { commands += cmd }
                                    val resp = if (!respond) null else responseFor(cmd)
                                    resp?.let { output.write((it + "\n").toByteArray()); output.flush() }
                                }
                            }
                        }
                        client.close()
                    } catch (_: Exception) {
                        break
                    }
                }
            }
        }

        private fun responseFor(cmd: String): String? = when {
            cmd.startsWith("*OUT") && cmd.endsWith("ON#") -> "OUTPUT ON OK"
            cmd.startsWith("*OUT") && cmd.endsWith("OFF#") -> "OUTPUT OFF OK"
            cmd.startsWith("*TRIG") -> "TRIGGER OK"
            else -> null
        }

        fun close() {
            runCatching { server.close() }
            executor.shutdownNow()
        }
    }

    private fun freePort(): Int = ServerSocket(0).use { it.localPort }

    @Test
    fun `rantai palang membuka dan menutup lewat server tcp sungguhan`() {
        val port = freePort()
        val relay = RelayServer(port, respond = true)
        try {
            val config = IoProfile.parse(
                """{"barrier":{"media":"tcp","host":"127.0.0.1","port":"$port","channel":1}}""",
            )!!.barrier!!

            val transport = BarrierTransportFactory.buildAuto(config, probeChannel = 1)
            assertNotNull("transport harus terbentuk", transport)

            // ① Perintah buka (dengan format GateBarrierProtocol).
            val openResponse = transport!!.send(GateBarrierProtocol.openCommand(1))
            assertEquals("OUTPUT ON OK", openResponse?.trim())
            assertTrue(GateBarrierProtocol.isSuccess(openResponse))

            // ② Probe = perintah tutup (fail-safe) ⇒ harus deemed hidup.
            val probeResponse = transport.send(GateBarrierProtocol.closeCommand(1))
            assertEquals("OUTPUT OFF OK", probeResponse?.trim())

            synchronized(relay.commands) {
                assertTrue(relay.commands.any { it == "*OUT1ON#" })
                assertTrue(relay.commands.any { it == "*OUT1OFF#" })
            }
        } finally {
            relay.close()
        }
    }

    @Test
    fun `palang yang diam dianggap gagal dan tidak membuka`() {
        val port = freePort()
        val relay = RelayServer(port, respond = false)
        try {
            val config = IoProfile.parse(
                """{"barrier":{"media":"tcp","host":"127.0.0.1","port":"$port","channel":1,"timeout_ms":400}}""",
            )!!.barrier!!

            val transport = BarrierTransportFactory.buildAuto(config, probeChannel = 1)
            assertNotNull(transport)

            val response = transport!!.send(GateBarrierProtocol.openCommand(1))
            // ⭐ Tidak ada respons ⇒ gagal ⇒ palang TIDAK boleh dianggap terbuka.
            assertEquals(null, response)
            assertTrue(!GateBarrierProtocol.isSuccess(response))
        } finally {
            relay.close()
        }
    }

    @Test
    fun `probe memakai perintah tutup relay dan toleran terhadap kandidat mati`() {
        val port = freePort()
        val relay = RelayServer(port, respond = true)
        try {
            val config = IoProfile.parse(
                """{"barrier":{"media":"tcp","host":"127.0.0.1","port":"$port","channel":2}}""",
            )!!.barrier!!

            val candidates = BarrierTransportFactory.candidates(config)
            assertEquals(1, candidates.size)

            val ok = BarrierTransportFactory.probeWith(candidates.first(), config, 2)
            assertTrue("kandidat yang menjawab harus lolos probe", ok)
            synchronized(relay.commands) {
                assertTrue("probe harus memakai perintah TUTUP (fail-safe)", relay.commands.any { it == "*OUT2OFF#" })
            }
        } finally {
            relay.close()
        }
    }
}
