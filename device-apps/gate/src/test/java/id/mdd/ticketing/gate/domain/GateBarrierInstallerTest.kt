package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.gate.hardware.BarrierTransport
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

/**
 * ⭐⭐⭐ FASE 5 — [GateBarrierInstaller]: pasang transport palang dari
 * pengaturan perangkat + tombol "Tes Palang".
 *
 * Yang diuji:
 *  1. `apply()` memasang transport, menyimpan channel & durasi tahan.
 *  2. `apply()` **tanpa** pabrik transport ⇒ palang **tidak** aktif
 *     (fail-closed) ⇒ pesan status jujur, bukan diam-diam.
 *  3. `test()` membuka palang lalu menutupnya (siklus tes).
 *  4. `test()` tanpa transport ⇒ gagal dengan pesan jelas untuk operator.
 */
class GateBarrierInstallerTest {

    private class FakeTransport(
        private val response: String? = "OUTPUT ON OK",
    ) : BarrierTransport {
        val sent = CopyOnWriteArrayList<String>()
        override fun send(command: String): String? {
            sent.add(command)
            return response
        }
    }

    @Before
    fun setUp() {
        GateBarrierInstaller.transportFactory = null
        GateBarrierController.transport = null
        GateBarrierController.openHoldMs = 5_000L
        GateBarrierController.defaultChannel = GateBarrierController.DEFAULT_CHANNEL
        GateBarrierController.lastError = null
        GateBarrierController.cancelScheduledClose()
    }

    @After
    fun tearDown() {
        GateBarrierInstaller.transportFactory = null
        GateBarrierController.transport = null
        GateBarrierController.cancelScheduledClose()
    }

    private val settings = GateBarrierInstaller.Settings(
        serialPort = "/dev/ttyS2",
        channel = 2,
        openHoldMs = 3_000L,
    )

    // ── 1. apply ─────────────────────────────────────────────────────

    @Test
    fun `apply memasang transport dan menyimpan channel serta durasi`() {
        val transport = FakeTransport()
        GateBarrierInstaller.transportFactory = { transport }

        val status = GateBarrierInstaller.apply(settings)

        assertTrue("transport harus terpasang", status.transportInstalled)
        assertEquals(2, status.channel)
        assertEquals(3_000L, status.openHoldMs)
        assertEquals(2, GateBarrierController.defaultChannel)
        assertEquals(3_000L, GateBarrierController.openHoldMs)
    }

    @Test
    fun `apply tanpa pabrik transport membuat palang tidak aktif`() {
        GateBarrierInstaller.transportFactory = null

        val status = GateBarrierInstaller.apply(settings)

        assertFalse("tanpa pabrik transport, palang tidak boleh aktif", status.transportInstalled)
        assertNotNull("status harus menjelaskan kenapa", status.lastError)
    }

    @Test
    fun `pabrik transport yang mengembalikan null tidak mengaktifkan palang`() {
        GateBarrierInstaller.transportFactory = { null }

        val status = GateBarrierInstaller.apply(settings)

        assertFalse(status.transportInstalled)
        assertNotNull(status.lastError)
    }

    // ── 2. test (tombol Tes Palang) ──────────────────────────────────

    @Test
    fun `tes palang membuka lalu menutup relay`() = runBlocking {
        val transport = FakeTransport()
        GateBarrierInstaller.transportFactory = { transport }
        GateBarrierInstaller.apply(settings)

        val hasil = GateBarrierInstaller.test()

        assertTrue("tes palang harus berhasil: ${hasil.message}", hasil.ok)
        assertTrue("perintah buka harus terkirim", transport.sent.contains("*OUT2ON#"))
        assertTrue("perintah tutup harus terkirim", transport.sent.contains("*OUT2OFF#"))
    }

    @Test
    fun `tes palang tanpa transport gagal dengan pesan jelas`() = runBlocking {
        GateBarrierInstaller.transportFactory = null
        GateBarrierInstaller.apply(settings)

        val hasil = GateBarrierInstaller.test()

        assertFalse(hasil.ok)
        assertNotNull(hasil.message)
        assertTrue(
            "pesan harus menjelaskan belum terpasang: ${hasil.message}",
            hasil.message.contains("palang", ignoreCase = true),
        )
    }

    @Test
    fun `tes palang gagal saat gerbang tidak merespons`() = runBlocking {
        // Transport membalas null = perangkat tidak merespons.
        GateBarrierInstaller.transportFactory = { FakeTransport(response = null) }
        GateBarrierInstaller.apply(settings)

        val hasil = GateBarrierInstaller.test()

        assertFalse(hasil.ok)
        assertNotNull(hasil.message)
    }
}
