package id.mdd.ticketing.bridge.gate

import id.mdd.ticketing.bridge.BridgeMode
import id.mdd.ticketing.bridge.http.BridgeCors
import id.mdd.ticketing.bridge.http.BridgeRequest
import id.mdd.ticketing.bridge.http.BridgeRouter
import id.mdd.ticketing.bridge.http.BridgeRoutes
import id.mdd.ticketing.gate.hardware.BarrierTransport
import id.mdd.ticketing.gate.hardware.BarrierTransportHolder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ FASE 6 — bridge memakai **transport palang yang sama** dengan Gate.
 *
 * Kenapa penting:
 * · APK Gate memasang transport palang (Fase 5) ⇒ transport itu hidup di
 *   proses yang sama ⇒ bridge (server lokal untuk web app) **harus** memakai
 *   transport itu, bukan membuat koneksi sendiri.
 * · Transport boleh **berubah kapan saja** (kabel dicabut, port diganti,
 *   pengaturan diubah) ⇒ bridge harus **mencari transport saat request**,
 *   bukan memegang instance di waktu start.
 * · Tanpa transport ⇒ bridge menjawab `503 barrier_unavailable` (perilaku
 *   lama) ⇒ **fail-closed**, tidak pernah membuka palang tanpa perangkat.
 */
class BarrierSharedTransportTest {

    @After
    fun bersihkan() {
        BarrierTransportHolder.clear()
    }

    private fun request() = BridgeRequest(
        "POST",
        "/barrier/open",
        headers = mapOf("x-bridge-token" to "secret-token"),
        body = """{"channel":1}""",
    )

    private fun router(provider: () -> BarrierService?) = BridgeRouter(
        mode = BridgeMode.GATE,
        cors = BridgeCors(setOf("http://127.0.0.1:8137")),
        authToken = "secret-token",
        routes = BridgeRoutes.standard(barrierProvider = provider),
    )

    @Test
    fun `barrier open menjawab 503 saat transport belum terpasang`() {
        val response = router { null }.handle(request())

        assertEquals(503, response.status)
        assertTrue(response.body.contains("barrier_unavailable"))
    }

    @Test
    fun `barrier open memakai transport yang dipasang setelah bridge hidup`() {
        var perintahTerkirim = ""

        // ⭐ Provider mencari transport saat request — bukan saat bridge start.
        val provider = {
            val tr = BarrierTransportHolder.transport
            if (tr == null) null else BarrierService { command -> tr.send(command) }
        }
        val router = router(provider)

        // Sebelum ada transport ⇒ 503 (fail-closed).
        val sebelum = router.handle(request())
        assertEquals(503, sebelum.status)

        // Transport dipasang SETELAH bridge hidup ⇒ harus langsung dipakai.
        BarrierTransportHolder.transport = BarrierTransport { command ->
            perintahTerkirim = command
            "OUTPUT ON OK"
        }

        val sesudah = router.handle(request())
        assertEquals(200, sesudah.status)
        assertTrue(sesudah.body.contains("\"opened\":true"))
        assertTrue(perintahTerkirim.contains("*OUT"))
        assertTrue(perintahTerkirim.contains("ON#"))
    }

    @Test
    fun `barrier close juga memakai transport yang sama`() {
        var perintahTerkirim = ""

        BarrierTransportHolder.transport = BarrierTransport { command ->
            perintahTerkirim = command
            "OUTPUT OFF OK"
        }

        val provider = {
            val tr = BarrierTransportHolder.transport
            if (tr == null) null else BarrierService { command -> tr.send(command) }
        }

        val response = router(provider).handle(
            BridgeRequest(
                "POST",
                "/barrier/close",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = """{"channel":1}""",
            ),
        )

        assertEquals(200, response.status)
        assertTrue(perintahTerkirim.contains("OFF#"))
    }

    @Test
    fun `transport yang dilepas membuat bridge kembali 503`() {
        BarrierTransportHolder.transport = BarrierTransport { "OUTPUT ON OK" }

        val provider = {
            val tr = BarrierTransportHolder.transport
            if (tr == null) null else BarrierService { command -> tr.send(command) }
        }
        val router = router(provider)

        assertEquals(200, router.handle(request()).status)

        BarrierTransportHolder.clear()

        assertEquals(503, router.handle(request()).status)
    }
}
