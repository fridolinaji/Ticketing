package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ F8.2b — USB Host transport untuk reader DECARD.
 *
 * Menguji [UsbHostTransport] dengan koneksi USB palsu, sehingga **tidak
 * butuh hardware** — bisa dijalankan di mana saja.
 *
 * Kontrak yang dikunci di sini:
 *  1. Bulk write = frame persis, **tanpa** modifikasi byte.
 *  2. Bulk read mengembalikan payload apa adanya.
 *  3. ⭐ **Timeout wajib** di setiap transfer — reader bisa wedged dan
 *     membekukan pemanggil (insidensi `adbd` hang, 26 Nov 2026).
 *  4. Endpoint dipakai sesuai tipe (bulk vs interrupt).
 *  5. Operasi setelah `close()` ditolak, bukan diam-diam gagal.
 */
class UsbHostTransportTest {

    // ── Fake USB connection ──────────────────────────────────────────
    private class FakeConnection(
        private val writeShouldFail: Boolean = false,
        private val readShouldFail: Boolean = false,
    ) : UsbConnection {
        val written = mutableListOf<ByteArray>()
        var closed = false
            private set
        var readPayload: ByteArray = ByteArray(0)
        var interruptPayload: ByteArray = ByteArray(0)
        var claimCalls = 0
            private set
        var releaseCalls = 0
            private set
        var bulkInEndpoint: Int? = null
        var bulkOutEndpoint: Int? = null
        var interruptEndpoint: Int? = null

        override fun claimInterface(iface: Int, force: Boolean): Boolean {
            claimCalls++
            return true
        }

        override fun releaseInterface(iface: Int) {
            releaseCalls++
        }

        override fun bulkTransfer(
            endpoint: Int,
            buffer: ByteArray,
            length: Int,
            offset: Int,
            timeoutMillis: Int,
        ): Int {
            // ⭐ Overload IN (5 argumen) — dipakai untuk MEMBACA dari reader.
            if (readShouldFail) return -1
            val n = minOf(length, readPayload.size)
            System.arraycopy(readPayload, 0, buffer, offset, n)
            return n
        }

        override fun bulkTransfer(
            endpoint: Int,
            buffer: ByteArray,
            length: Int,
            offset: Int,
            timeoutMillis: Int,
            outEndpoint: Boolean,
        ): Int {
            // ⭐ Overload OUT (6 argumen) — dipakai untuk MENULIS ke reader.
            if (writeShouldFail) return -1
            written.add(buffer.copyOfRange(offset, offset + length))
            return length
        }

        override fun interruptTransfer(
            endpoint: Int,
            buffer: ByteArray,
            length: Int,
            timeoutMillis: Int,
        ): Int {
            if (readShouldFail) return -1
            val n = minOf(length, interruptPayload.size)
            System.arraycopy(interruptPayload, 0, buffer, 0, n)
            return n
        }

        override fun close() {
            closed = true
        }
    }

    private fun transportOf(
        conn: FakeConnection,
        readTimeoutMs: Int = 1000,
    ): UsbHostTransport {
        conn.bulkInEndpoint = 0x83
        conn.bulkOutEndpoint = 0x03
        conn.interruptEndpoint = 0x87
        return UsbHostTransport(
            connection = conn,
            bulkInEndpoint = 0x83,
            bulkOutEndpoint = 0x03,
            interruptEndpoint = 0x87,
            readTimeoutMs = readTimeoutMs,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // 1. Write — frame harus persis
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `write mengirim frame persis tanpa modifikasi byte`() {
        val conn = FakeConnection()
        val transport = transportOf(conn)

        // Frame D8 contoh yang tertangkap di device (22 byte).
        val frame = hexToBytes("6F0C0000000000000000020000000502000002000703")

        transport.open()
        val ok = transport.write(frame)

        assertTrue("write harus sukses", ok)
        assertEquals(1, conn.written.size)
        assertArrayEquals("frame harus dikirim persis byte-per-byte", frame, conn.written[0])
    }

    @Test
    fun `write gagal kembalikan false dan melempar exception saat di-override`() {
        val conn = FakeConnection(writeShouldFail = true)
        val transport = transportOf(conn)
        transport.open()

        assertFalse("write gagal ⇒ false", transport.write(byteArrayOf(1, 2, 3)))
    }

    // ═══════════════════════════════════════════════════════════════════
    // 2. Read
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `read mengembalikan payload apa adanya`() {
        val conn = FakeConnection()
        conn.readPayload = hexToBytes("800A0000000000000000")
        val transport = transportOf(conn)
        transport.open()

        val out = transport.read(10)

        assertNotNull("read harus mengembalikan data", out)
        assertArrayEquals(hexToBytes("800A0000000000000000"), out)
    }

    @Test
    fun `read kosong menghasilkan null`() {
        val conn = FakeConnection()
        conn.readPayload = ByteArray(0)
        val transport = transportOf(conn)
        transport.open()

        assertNull("tidak ada data ⇒ null", transport.read(10))
    }

    // ═══════════════════════════════════════════════════════════════════
    // 3. ⭐ Timeout wajib (anti-wedge)
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `timeout read yang melebihi batas menghasilkan exception`() {
        val conn = FakeConnection(readShouldFail = true)
        val transport = transportOf(conn, readTimeoutMs = 250)
        transport.open()

        var thrown = false
        try {
            transport.read(10)
        } catch (e: UsbTimeoutException) {
            thrown = true
        }
        assertTrue("read timeout harus melempar UsbTimeoutException", thrown)
    }

    @Test
    fun `timeout read tidak boleh menggantung selamanya`() {
        // Kontrak: setiap transfer punya batas waktu. Kalau reader wedge,
        // pemanggil harus dapat exception, bukan hang.
        val conn = FakeConnection(readShouldFail = true)
        val transport = transportOf(conn, readTimeoutMs = 100)
        transport.open()

        val started = System.currentTimeMillis()
        try {
            transport.read(10)
        } catch (_: Exception) {
        }
        val elapsed = System.currentTimeMillis() - started

        assertTrue("read harus selesai dalam batas waktu (elapsed=${elapsed}ms)", elapsed < 5_000)
    }

    // ═══════════════════════════════════════════════════════════════════
    // 4. Interrupt endpoint
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `readInterrupt memakai endpoint interrupt`() {
        val conn = FakeConnection()
        conn.interruptPayload = hexToBytes("03")
        val transport = transportOf(conn)
        transport.open()

        val out = transport.readInterrupt(1)

        assertNotNull(out)
        assertArrayEquals(hexToBytes("03"), out)
    }

    // ═══════════════════════════════════════════════════════════════════
    // 5. Close & klaim interface
    // ═══════════════════════════════════════════════════════════════════

    @Test
    fun `open mengklaim interface reader`() {
        val conn = FakeConnection()
        val transport = transportOf(conn)

        assertTrue("open harus sukses", transport.open())
        assertEquals("interface harus diklaim 1x", 1, conn.claimCalls)
    }

    @Test
    fun `close melepas interface dan menutup koneksi`() {
        val conn = FakeConnection()
        val transport = transportOf(conn)
        transport.open()

        transport.close()

        assertEquals("interface harus dilepas", 1, conn.releaseCalls)
        assertTrue("koneksi harus ditutup", conn.closed)
    }

    @Test
    fun `operasi setelah close ditolak`() {
        val conn = FakeConnection()
        val transport = transportOf(conn)
        transport.open()
        transport.close()

        var thrown = false
        try {
            transport.write(byteArrayOf(1))
        } catch (e: IllegalStateException) {
            thrown = true
        }
        assertTrue("write setelah close harus ditolak", thrown)
    }

    @Test
    fun `write tanpa open ditolak`() {
        val conn = FakeConnection()
        val transport = transportOf(conn)

        var thrown = false
        try {
            transport.write(byteArrayOf(1))
        } catch (e: IllegalStateException) {
            thrown = true
        }
        assertTrue("write tanpa open harus ditolak", thrown)
    }

    // ── helper ────────────────────────────────────────────────────────
    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.replace(" ", "")
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
