package id.mdd.ticketing.bridge.print

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * ⭐ F6.15 — Cetak struk: bingkai ESC/POS + pengiriman sungguhan ke transport.
 */
class PrintServicePrintTest {

    /** Transport palsu: mencatat byte, selalu berhasil. */
    private class RecordingTransport(private val succeed: Boolean = true) : PrintTransport {
        val received = ByteArrayOutputStream()

        override fun send(bytes: ByteArray): Boolean {
            received.write(bytes)

            return succeed
        }
    }

    @Test
    fun `print mengirim byte struk dan potong kertas ke transport`() {
        val transport = RecordingTransport()
        val service = PrintService(transport)

        val result = service.print(listOf("STRUK", "TOTAL 50000"))

        assertTrue(result.printed)
        assertEquals(null, result.error)

        val bytes = transport.received.toByteArray()

        assertTrue("harus ada ESC @", contains(bytes, byteArrayOf(0x1B, 0x40)))
        assertTrue("harus ada GS V (potong)", contains(bytes, byteArrayOf(0x1D, 0x56, 0x00)))
        assertTrue("isi struk ikut terkirim", String(bytes, Charsets.UTF_8).contains("TOTAL 50000"))
    }

    @Test
    fun `print tanpa isi struk ditolak`() {
        val result = PrintService(RecordingTransport()).print(emptyList())

        assertFalse(result.printed)
        assertEquals("Isi struk kosong.", result.error)
    }

    @Test
    fun `printer yang tidak merespons menghasilkan pesan jelas`() {
        val result = PrintService(RecordingTransport(succeed = false)).print(listOf("STRUK"))

        assertFalse(result.printed)
        assertEquals("Printer tidak merespons.", result.error)
    }

    @Test
    fun `tanpa transport hasilnya gagal dengan pesan jelas`() {
        val result = PrintService(null).print(listOf("STRUK"))

        assertFalse(result.printed)
        assertEquals("Printer belum dikonfigurasi.", result.error)
    }

    @Test
    fun `transport yang melempar exception tidak membuat crash`() {
        val exploding = PrintTransport { throw java.io.IOException("printer lepas") }

        val result = PrintService(exploding).print(listOf("STRUK"))

        assertFalse(result.printed)
        assertEquals("IOException", result.error)
    }

    @Test
    fun `tanpa potong kertas tidak ada GS V`() {
        val transport = RecordingTransport()

        PrintService(transport).print(listOf("STRUK"), cut = false)

        assertFalse(contains(transport.received.toByteArray(), byteArrayOf(0x1D, 0x56, 0x00)))
    }

    // ── TCP transport: diuji terhadap ServerSocket lokal ──────────────

    @Test
    fun `tcp transport benar-benar mengirim byte ke server`() {
        val server = ServerSocket(0)
        val received = ByteArrayOutputStream()
        val latch = CountDownLatch(1)

        val thread = Thread {
            latch.await(5, TimeUnit.SECONDS)

            server.accept().use { socket ->
                val buffer = ByteArray(1024)
                val read = socket.getInputStream().read(buffer)

                if (read > 0) {
                    received.write(buffer, 0, read)
                }
            }
        }

        thread.isDaemon = true
        thread.start()

        val transport = TcpPrintTransport("127.0.0.1", server.localPort, 3000)
        val ok = transport.send("STRUK-LOKET".toByteArray(Charsets.UTF_8))

        assertTrue("transport harus berhasil", ok)

        latch.countDown()
        thread.join(5000)

        val text = String(received.toByteArray(), Charsets.UTF_8)

        assertTrue("server harus menerima byte, dapat: '$text'", text.contains("STRUK-LOKET"))

        server.close()
    }

    @Test
    fun `tcp transport ke port yang tidak ada gagal tanpa exception`() {
        // Port 1 di localhost hampir pasti tidak dipakai.
        val transport = TcpPrintTransport("127.0.0.1", 1, 500)

        assertFalse(transport.send(byteArrayOf(0x01)))
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return true
        }
        return false
    }
}
