package id.mdd.ticketing.cardreadervendor

import id.mdd.ticketing.cardreadervendor.MddNativeEngine.TopUpOutcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * ⭐⭐⭐ Test kontrak pemanggilan native top up / deduct.
 *
 * ⭐ Tidak pernah memanggil native sungguhan — memakai fake [NativeTopUpPort].
 *
 * ⭐ Yang dikunci test ini (regresi top-up native):
 *  1. Bentuk buffer harus `int[1]` / `String[1]` / `int[1]` — persis vendor
 *     (`MifareTicketingV2.java:1137-1187`), bukan `IntArray(16)`.
 *  2. `mddTicketingGenerateCrc` **TIDAK** boleh dipanggil dari kita.
 *  3. Mapping hasil native → [TopUpOutcome] (saldo, report, kode error).
 *  4. Cek mismatch saldo: `saldo lama + amount == saldo baru`.
 *  5. `sessionId` diteruskan apa adanya.
 */
class NativeTopUpCallTest {

    /** ⭐ Fake port native — merekam argumen & isi buffer keluaran. */
    private class FakeTopUpPort(
        private val result: Boolean = true,
        private val outBalance: Int = 0,
        private val outReport: String? = null,
        private val outErrorCode: Int = 0,
    ) : NativeTopUpPort {

        var topUpCalls: Int = 0
        var deductCalls: Int = 0

        var lastSessionId: Int? = null
        var lastAmount: Int? = null
        var lastBlocksSize: Int? = null
        var lastStringsSize: Int? = null
        var lastStatusSize: Int? = null

        override fun topUp(
            sessionId: Int,
            amount: Int,
            blocks: IntArray,
            strings: Array<String?>,
            status: IntArray,
        ): Boolean {
            topUpCalls++
            record(sessionId, amount, blocks, strings, status)
            return result
        }

        override fun deduct(
            sessionId: Int,
            amount: Int,
            blocks: IntArray,
            strings: Array<String?>,
            status: IntArray,
        ): Boolean {
            deductCalls++
            record(sessionId, amount, blocks, strings, status)
            return result
        }

        private fun record(
            sessionId: Int,
            amount: Int,
            blocks: IntArray,
            strings: Array<String?>,
            status: IntArray,
        ) {
            lastSessionId = sessionId
            lastAmount = amount
            lastBlocksSize = blocks.size
            lastStringsSize = strings.size
            lastStatusSize = status.size
            blocks[0] = outBalance
            strings[0] = outReport
            status[0] = outErrorCode
        }
    }

    // ── 1. Bentuk buffer ─────────────────────────────────────────────

    @Test
    fun `top up mengirim buffer satu elemen`() {
        val port = FakeTopUpPort(result = true, outBalance = 12_500)
        val outcome = NativeTopUpOperations(port).topUp(sessionId = 42, amount = 500, before = null)

        assertEquals(1, port.topUpCalls)
        assertEquals(1, port.lastBlocksSize)
        assertEquals(1, port.lastStringsSize)
        assertEquals(1, port.lastStatusSize)
        assertTrue(outcome.ok)
    }

    @Test
    fun `deduct mengirim buffer satu elemen`() {
        val port = FakeTopUpPort(result = true, outBalance = 7_000)
        val outcome = NativeTopUpOperations(port).deduct(sessionId = 42, amount = 500)

        assertEquals(1, port.deductCalls)
        assertEquals(1, port.lastBlocksSize)
        assertEquals(1, port.lastStringsSize)
        assertEquals(1, port.lastStatusSize)
        assertTrue(outcome.ok)
    }

    // ── 2. Tidak ada pemanggilan generator CRC ───────────────────────

    @Test
    fun `port native tidak punya method generator crc`() {
        val methods = NativeTopUpPort::class.java.methods
            .filter { it.declaringClass == NativeTopUpPort::class.java }

        assertEquals(2, methods.size)
        assertTrue(methods.none { it.name.contains("Crc", ignoreCase = true) })
        assertTrue(methods.none { it.name.contains("generate", ignoreCase = true) })
    }

    @Test
    fun `engine production tidak memanggil generate crc`() {
        val source = File(
            "src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt",
        )
        assertTrue("File engine tidak ditemukan: ${source.absolutePath}", source.isFile)

        val text = source.readText()
        assertFalse(
            "Engine TIDAK boleh memanggil mddTicketingGenerateCrc — native meng-generate CRC sendiri",
            text.contains("mddTicketingGenerateCrc("),
        )
    }

    @Test
    fun `port native hanya menerima lima argumen`() {
        for (method in NativeTopUpPort::class.java.methods
            .filter { it.declaringClass == NativeTopUpPort::class.java }) {
            assertEquals(
                "Method ${method.name} harus menerima 5 argumen",
                5,
                method.parameterCount,
            )
        }
    }

    // ── 3. Mapping hasil sukses ──────────────────────────────────────

    @Test
    fun `hasil sukses dipetakan ke outcome`() {
        val port = FakeTopUpPort(result = true, outBalance = 12_500, outReport = "RPT", outErrorCode = 0)
        val outcome = NativeTopUpOperations(port).topUp(sessionId = 7, amount = 500, before = null)

        assertTrue(outcome.ok)
        assertEquals(12_500, outcome.balance)
        assertEquals("RPT", outcome.report)
        assertEquals(0, outcome.errorCode)
        assertNull(outcome.error)
    }

    // ── 4. Mapping hasil gagal ───────────────────────────────────────

    @Test
    fun `hasil gagal dipetakan ke kode error hex`() {
        val port = FakeTopUpPort(result = false, outErrorCode = 0x9001)
        val outcome = NativeTopUpOperations(port).topUp(sessionId = 7, amount = 500, before = null)

        assertFalse(outcome.ok)
        assertEquals(0x9001, outcome.errorCode)
        assertTrue(
            "Error harus memuat kode hex 9001, dapat: ${outcome.error}",
            outcome.error?.contains("9001") == true,
        )
    }

    // ── 5. Mismatch saldo terdeteksi ────────────────────────────────

    @Test
    fun `mismatch saldo terdeteksi`() {
        val port = FakeTopUpPort(result = true, outBalance = 1_200)
        val outcome = NativeTopUpOperations(port).topUp(sessionId = 7, amount = 500, before = 1_000)

        assertFalse(outcome.ok)
        assertTrue(
            "Error harus menyebut mismatch, dapat: ${outcome.error}",
            outcome.error?.contains("mismatch", ignoreCase = true) == true,
        )
    }

    // ── 6. Mismatch dilewati saat saldo sebelum tidak diketahui ──────

    @Test
    fun `mismatch saldo tidak diperiksa saat saldo sebelum null`() {
        val port = FakeTopUpPort(result = true, outBalance = 9_999)
        val outcome = NativeTopUpOperations(port).topUp(sessionId = 7, amount = 500, before = null)

        assertTrue("Saldo sebelum null ⇒ cek mismatch dilewati", outcome.ok)
        assertEquals(9_999, outcome.balance)
        assertNull(outcome.error)
    }

    // ── 7. sessionId diteruskan apa adanya ──────────────────────────

    @Test
    fun `session id diteruskan apa adanya ke native`() {
        val port = FakeTopUpPort(result = true, outBalance = 100)
        val ops = NativeTopUpOperations(port)

        ops.topUp(sessionId = 1_700_000_000, amount = 250, before = null)
        assertEquals(1_700_000_000, port.lastSessionId)
        assertEquals(250, port.lastAmount)

        ops.deduct(sessionId = 42, amount = 100)
        assertEquals(42, port.lastSessionId)
        assertEquals(100, port.lastAmount)
    }

    // ── 8. Bentuk outcome tetap sama dengan kontrak kaya ────────────

    @Test
    fun `outcome kaya menyimpan seluruh hasil native`() {
        val port = FakeTopUpPort(result = true, outBalance = 100, outReport = "OK", outErrorCode = 0)
        val outcome: TopUpOutcome = NativeTopUpOperations(port).deduct(sessionId = 1, amount = 10)

        assertTrue(outcome.ok)
        assertEquals(100, outcome.balance)
        assertEquals("OK", outcome.report)
        assertEquals(0, outcome.errorCode)
        assertNull(outcome.error)
    }
}
