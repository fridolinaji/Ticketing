package id.mdd.ticketing.gate.hardware

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/**
 * ⭐⭐⭐ [AutoBarrierTransport] — transport gerbang yang **memilih sendiri**
 * kandidat yang bisa dipakai.
 *
 * TUJUAN: palang harus **bertahan dalam segala kondisi** tanpa perlu teknisi
 * menjalankan script probe manual di tablet:
 *  · **auto-discovery** — daftar kandidat dibuat saat runtime (port serial,
 *    USB-serial, API platform), bukan dari konfigurasi manual;
 *  · **auto-select** — kandidat pertama yang **merespons** probe yang dipakai;
 *  · **auto-reconnect** — kandidat yang tiba-tiba gagal dibuang, kandidat
 *    dipilih ulang pada percobaan berikutnya (kabel nyutuk, controller reboot,
 *    tablet sleep, USB dicabut-colak);
 *  · **fail-closed** — tak ada kandidat yang merespons ⇒ `send()` = null ⇒
 *    palang tidak dibuka ⇒ coordinator rollback ke server.
 *
 * Ini murni logika (tanpa I/O) ⇒ diuji penuh di JVM.
 */
class AutoBarrierTransportTest {

    private class FakeTransport(
        private val probeResponse: String?,
        private val sendResponse: String? = "OUTPUT ON OK",
        private val throwOnSend: Throwable? = null,
    ) : BarrierTransport {
        /** Berapa kali dipakai sebagai PROBE (perintah tutup relay). */
        var probeCalls = 0

        /** Berapa kali dipakai sebagai perintah NYATA (buka/tutup palang). */
        var commandCalls = 0

        val sent = mutableListOf<String>()

        override fun send(command: String): String? {
            sent.add(command)
            if (command.startsWith("*OUT") && command.endsWith("OFF#")) {
                probeCalls++
                return probeResponse
            }
            commandCalls++
            throwOnSend?.let { throw it }
            return sendResponse
        }
    }

    // ── 1. Auto-select ───────────────────────────────────────────────

    @Test
    fun `kandidat pertama yang merespons probe dipakai`() {
        val kandidat = FakeTransport(probeResponse = "OUTPUT OFF OK")
        val transport = AutoBarrierTransport(candidates = { listOf(kandidat) })

        val respons = transport.send("*OUT1ON#")

        assertEquals("OUTPUT ON OK", respons)
        assertEquals(1, kandidat.probeCalls)
    }

    @Test
    fun `kandidat yang gagal probe dilewati dan yang berikutnya dipakai`() {
        val mati = FakeTransport(probeResponse = null)
        val hidup = FakeTransport(probeResponse = "OUTPUT OFF OK")
        val transport = AutoBarrierTransport(candidates = { listOf(mati, hidup) })

        val respons = transport.send("*OUT1ON#")

        assertEquals("OUTPUT ON OK", respons)
        assertEquals(1, mati.probeCalls)
        assertEquals(1, hidup.probeCalls)
        assertEquals("kandidat mati tidak boleh dipakai", 0, mati.commandCalls)
    }

    @Test
    fun `daftar kandidat tidak diambil saat konstruksi - hanya saat dipakai`() {
        val dipanggil = AtomicInteger(0)
        val kandidat = FakeTransport(probeResponse = "OUTPUT OFF OK")
        AutoBarrierTransport(candidates = {
            dipanggil.incrementAndGet()
            listOf(kandidat)
        })

        assertEquals("supplier tidak boleh dipanggil sebelum dipakai", 0, dipanggil.get())
    }

    // ── 2. Cache winner ──────────────────────────────────────────────

    @Test
    fun `kandidat aktif di-cache - probe tidak diulang`() {
        val kandidat = FakeTransport(probeResponse = "OUTPUT OFF OK")
        val transport = AutoBarrierTransport(candidates = { listOf(kandidat) })

        transport.send("*OUT1ON#")
        transport.send("*OUT1ON#")
        transport.send("*OUT1ON#")

        assertEquals("probe hanya sekali", 1, kandidat.probeCalls)
        assertEquals("tiga perintah nyata", 3, kandidat.commandCalls)
    }

    // ── 3. Auto-reconnect ────────────────────────────────────────────

    @Test
    fun `kandidat yang gagal lalu dipilih ulang pada percobaan berikutnya`() {
        val pertama = FakeTransport(probeResponse = "OUTPUT OFF OK", throwOnSend = IllegalStateException("port mati"))
        val kedua = FakeTransport(probeResponse = "OUTPUT OFF OK")
        val urutan = mutableListOf(pertama, kedua)
        val transport = AutoBarrierTransport(candidates = { urutan.toList() })

        // Percobaan 1: kandidat pertama error => gagal
        val hasil1 = transport.send("*OUT1ON#")
        assertNull("percobaan pertama harus gagal", hasil1)
        assertNotNull("lastError harus diisi", transport.lastError)

        // Kandidat pertama dicoret supaya hanya kedua yang bisa dipakai
        urutan.removeAt(0)

        // Percobaan 2: dipilih ulang => kandidat kedua
        val hasil2 = transport.send("*OUT1ON#")
        assertEquals("OUTPUT ON OK", hasil2)
        assertEquals(1, kedua.probeCalls)
    }

    @Test
    fun `kandidat yang tidak menjawab dibuang dan diganti`() {
        val bisu = FakeTransport(probeResponse = "OUTPUT OFF OK", sendResponse = null)
        val healthy = FakeTransport(probeResponse = "OUTPUT OFF OK")
        val transport = AutoBarrierTransport(candidates = { listOf(bisu, healthy) })

        // Percobaan 1: kandidat bisu (probe OK tapi respons perintah null)
        val hasil1 = transport.send("*OUT1ON#")
        assertNull("respons null harus dianggap gagal", hasil1)

        // Percobaan 2: kandidat bisu dibuang => pindah ke kandidat kedua
        val hasil2 = transport.send("*OUT1ON#")
        assertEquals("OUTPUT ON OK", hasil2)
    }

    // ── 4. Fail-closed ───────────────────────────────────────────────

    @Test
    fun `tidak ada kandidat yang merespons membuat send null`() {
        val transport = AutoBarrierTransport(candidates = { listOf(FakeTransport(probeResponse = null)) })

        val respons = transport.send("*OUT1ON#")

        assertNull("fail-closed: harus null", respons)
        assertNotNull("lastError harus diisi", transport.lastError)
    }

    @Test
    fun `daftar kandidat kosong membuat send null`() {
        val transport = AutoBarrierTransport(candidates = { emptyList() })

        assertNull(transport.send("*OUT1ON#"))
        assertNotNull(transport.lastError)
    }

    @Test
    fun `supplier yang melempar exception tidak membuat crash`() {
        val transport = AutoBarrierTransport(candidates = { throw IllegalStateException("device salah") })

        assertNull(transport.send("*OUT1ON#"))
        assertNotNull(transport.lastError)
    }

    // ── 5. Status ────────────────────────────────────────────────────

    @Test
    fun `status melaporkan kandidat aktif dan jumlah kandidat`() {
        val kandidat = FakeTransport(probeResponse = "OUTPUT OFF OK")
        val transport = AutoBarrierTransport(candidates = { listOf(kandidat) })

        transport.send("*OUT1ON#")
        val status = transport.status()

        assertEquals(0, status.activeIndex)
        assertEquals(1, status.candidateCount)
        assertNull("sukses => lastError bersih", status.lastError)
        assertNotNull("waktu sukses harus tercatat", status.lastSuccessAt)
    }

    @Test
    fun `status tanpa kandidat aktif sebelum dipakai`() {
        val transport = AutoBarrierTransport(candidates = { listOf(FakeTransport(probeResponse = null)) })

        val status = transport.status()

        assertNull(status.activeIndex)
        assertFalse("belum ada sukses", status.lastSuccessAt != null)
    }
}
