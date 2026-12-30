package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.gate.hardware.BarrierTransport
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ⭐⭐⭐ FASE 4 — [GateBarrierController]: anti-ANR + fail-closed.
 *
 * Yang diuji di sini:
 *  1. **Timeout keras** — `send()` yang macet (kabel putus / controller mati)
 *     TIDAK BOLEH menggantung palang. Anggaran keras `IO_TIMEOUT_MS`
 *     (2600 ms = 2 percobaan x 1200 ms; 30 Des 2026 — lihat catatan pada
 *     test `transport macet ...` untuk bukti device yang mengubah angka ini).
 *  2. **Tidak ada I/O blocking di thread UI** — `open()`/`close()` suspending,
 *     kerja blocking dipindah ke `Dispatchers.IO`.
 *  3. **Auto-close** — palang yang berhasil dibuka menutup otomatis setelah
 *     `openHoldMs`, supaya relay tidak nyangkut terbuka.
 *  4. **Fail-closed** — transport tidak terpasang ⇒ `open()` = false (dan
 *     coordinator melakukan rollback ke server).
 *  5. **`lastError`** — pesan jujur untuk operator (bukan "Unknown error").
 *
 * ⚠️ `GateBarrierProtocol` (format perintah) TIDAK diuji di sini — dia
 * dikunci guardrail checksum dan punya test sendiri.
 */
class GateBarrierControllerTest {

    /** Transport palsu: mencatat perintah, bisa "macet" (delay panjang). */
    private class FakeTransport(
        private val response: String? = "OUTPUT ON OK",
        private val delayMs: Long = 0L,
        private val throwWith: Throwable? = null,
    ) : BarrierTransport {
        val sent = CopyOnWriteArrayList<String>()

        override fun send(command: String): String? {
            if (delayMs > 0L) Thread.sleep(delayMs)
            throwWith?.let { throw it }
            sent.add(command)
            return response
        }
    }

    @Before
    fun setUp() {
        GateBarrierController.transport = null
        GateBarrierController.openHoldMs = 5_000L
        GateBarrierController.lastError = null
        GateBarrierController.cancelScheduledClose()
    }

    @After
    fun tearDown() {
        GateBarrierController.cancelScheduledClose()
        GateBarrierController.transport = null
    }

    // ── 1. Fail-closed ────────────────────────────────────────────────

    @Test
    fun `transport tidak terpasang membuat palang gagal`() = runBlocking {
        GateBarrierController.transport = null

        val ok = GateBarrierController.open()

        assertFalse("palang harus gagal kalau transport belum dipasang", ok)
        assertNotNull("lastError harus diisi", GateBarrierController.lastError)
    }

    @Test
    fun `transport lempar exception membuat palang gagal tanpa exception`() = runBlocking {
        GateBarrierController.transport = FakeTransport(throwWith = IllegalStateException("port mati"))

        val ok = GateBarrierController.open()

        assertFalse(ok)
        assertNotNull(GateBarrierController.lastError)
    }

    // ── 2. Respons ───────────────────────────────────────────────────

    @Test
    fun `respons sukses membuat palang terbuka`() = runBlocking {
        val transport = FakeTransport(response = "OUTPUT ON OK")
        GateBarrierController.transport = transport

        val ok = GateBarrierController.open(channel = 1)

        assertTrue(ok)
        assertEquals(listOf("*OUT1ON#"), transport.sent.toList())
        assertNull("sukses => lastError dibersihkan", GateBarrierController.lastError)
    }

    @Test
    fun `respons gagal membuat palang gagal`() = runBlocking {
        GateBarrierController.transport = FakeTransport(response = "OUTPUT FAIL")

        val ok = GateBarrierController.open()

        assertFalse(ok)
        assertNotNull(GateBarrierController.lastError)
    }

    // ── 3. ⭐ Timeout keras (anti-hang) ───────────────────────────────

    @Test
    fun `transport macet membuat palang gagal dalam batas timeout`() = runBlocking {
        // Fake memblokir 3 detik — jauh di atas batas keras (2 x 1200 ms).
        GateBarrierController.transport = FakeTransport(delayMs = 3_000L)

        val mulai = System.currentTimeMillis()
        val ok = GateBarrierController.open()
        val durasi = System.currentTimeMillis() - mulai

        assertFalse("palang harus gagal", ok)
        assertTrue(
            "timeout harus turun lebih dulu dari delay fake (durasi=$durasi ms)",
            // ⭐⭐⭐ 30 Des 2026 — anggaran total operasi 2600 ms (2 percobaan
            // x 1200 ms + margin). Sebelumnya 2500 ms, karena satu percobaan
            // 1200 ms proved BATAS dengan bukti device: "Gerbang tidak
            // merespons dalam 1200 ms — palang TIDAK dibuka" (Gate asli
            // Decard P18Q, 20:56 WIB). Anti-ANR tetap dijaga: 2600 ms jauh
            // di bawah batas ANR Android.
            durasi < 3_000L,
        )
        assertTrue("durasi harus >= batas timeout (durasi=$durasi ms)", durasi >= 1_000L)
        assertNotNull(GateBarrierController.lastError)
    }

    // ── 4. Auto-close ────────────────────────────────────────────────

    @Test
    fun `palang menutup otomatis setelah durasi tahan`() = runBlocking {
        val transport = FakeTransport(response = "OUTPUT ON OK")
        GateBarrierController.transport = transport
        GateBarrierController.openHoldMs = 50L

        assertTrue(GateBarrierController.open())

        delay(400) // tunggu auto-close berjalan

        assertTrue(
            "perintah tutup harus terkirim otomatis, terkirim=${transport.sent}",
            transport.sent.contains("*OUT1OFF#"),
        )
    }

    @Test
    fun `tutup manual mengirim perintah tutup`() = runBlocking {
        val transport = FakeTransport(response = "OUTPUT OFF OK")
        GateBarrierController.transport = transport

        val ok = GateBarrierController.close(channel = 2)

        assertTrue(ok)
        assertEquals(listOf("*OUT2OFF#"), transport.sent.toList())
    }
}
