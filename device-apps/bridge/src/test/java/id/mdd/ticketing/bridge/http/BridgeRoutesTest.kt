package id.mdd.ticketing.bridge.http

import id.mdd.ticketing.bridge.BridgeMode
import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.bridge.gate.BarrierService
import id.mdd.ticketing.bridge.print.PrintService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ F6.10 — Rute standar bridge.
 *
 * Path di sini **harus sama** dengan yang dipanggil web app (`bridge-client.js`).
 */
class BridgeRoutesTest {

    private fun router(
        mode: BridgeMode = BridgeMode.GATE,
        token: String? = "secret-token",
        barrier: BarrierService? = null,
        printer: PrintService? = null,
        card: CardService? = null,
    ) = BridgeRouter(
        mode = mode,
        cors = BridgeCors(setOf("http://127.0.0.1:8137")),
        authToken = token,
        routes = BridgeRoutes.standard(card = card, barrier = barrier, printer = printer),
    )

    @Test
    fun `health bisa diakses tanpa token`() {
        val response = router(token = "secret-token").handle(BridgeRequest("GET", "/health"))

        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"status\":\"ok\""))
    }

    @Test
    fun `endpoint lain menolak tanpa token`() {
        val response = router(token = "secret-token")
            .handle(BridgeRequest("POST", "/barrier/open", body = "{}"))

        assertEquals(401, response.status)
    }

    @Test
    fun `endpoint lain menolak dengan token salah`() {
        val response = router(token = "secret-token").handle(
            BridgeRequest("POST", "/barrier/open", headers = mapOf("x-bridge-token" to "salah"), body = "{}"),
        )

        assertEquals(401, response.status)
    }

    @Test
    fun `barrier open berhasil saat gerbang merespons OK`() {
        val barrier = BarrierService { "OUTPUT ON OK" }

        val response = router(barrier = barrier).handle(
            BridgeRequest(
                "POST",
                "/barrier/open",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = """{"channel":1}""",
            ),
        )

        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"opened\":true"))
    }

    @Test
    fun `barrier open gagal saat gerbang tidak merespons`() {
        val barrier = BarrierService { null }

        val response = router(barrier = barrier).handle(
            BridgeRequest(
                "POST",
                "/barrier/open",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = "{}",
            ),
        )

        assertEquals(502, response.status)
    }

    @Test
    fun `barrier tanpa service menjawab 503 bukan 500`() {
        val response = router(barrier = null).handle(
            BridgeRequest(
                "POST",
                "/barrier/open",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = "{}",
            ),
        )

        assertEquals(503, response.status)
    }

    @Test
    fun `card read tanpa reader menjawab 503`() {
        val response = router(card = null).handle(
            BridgeRequest(
                "POST",
                "/card/read",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = "{}",
            ),
        )

        assertEquals(503, response.status)
    }

    @Test
    fun `print receipt hanya boleh di mode loket`() {
        // ⭐ Printer palsu yang selalu menerima (transport ✓).
        val printer = PrintService { true }

        val diLoket = router(mode = BridgeMode.LOKET, printer = printer).handle(
            BridgeRequest(
                "POST",
                "/print/receipt",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = """{"lines":["STRUK"]}""",
            ),
        )
        assertEquals(200, diLoket.status)

        val diGate = router(mode = BridgeMode.GATE, printer = printer).handle(
            BridgeRequest(
                "POST",
                "/print/receipt",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = """{"lines":["STRUK"]}""",
            ),
        )
        assertEquals(403, diGate.status)
    }

    @Test
    fun `print receipt benar-benar mengirim ke printer`() {
        val sent = mutableListOf<ByteArray>()
        val printer = PrintService { bytes ->
            sent.add(bytes)
            true
        }

        val response = router(mode = BridgeMode.LOKET, printer = printer).handle(
            BridgeRequest(
                "POST",
                "/print/receipt",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = """{"lines":["STRUK","TOTAL 50000"]}""",
            ),
        )

        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"printed\":true"))
        assertEquals(1, sent.size)
        assertTrue(String(sent[0], Charsets.UTF_8).contains("TOTAL 50000"))
    }

    @Test
    fun `print receipt yang gagal menjawab 502 dengan alasan`() {
        val printer = PrintService { false }

        val response = router(mode = BridgeMode.LOKET, printer = printer).handle(
            BridgeRequest(
                "POST",
                "/print/receipt",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = """{"lines":["STRUK"]}""",
            ),
        )

        assertEquals(502, response.status)
        assertTrue(response.body.contains("\"printed\":false"))
        assertTrue(response.body.contains("Printer tidak merespons"))
    }

    @Test
    fun `print receipt tanpa baris menjawab 422`() {
        val response = router(mode = BridgeMode.LOKET, printer = PrintService()).handle(
            BridgeRequest(
                "POST",
                "/print/receipt",
                headers = mapOf("x-bridge-token" to "secret-token"),
                body = """{"lines":[]}""",
            ),
        )

        assertEquals(422, response.status)
    }

    @Test
    fun `route tak dikenal menjawab 404`() {
        val response = router().handle(BridgeRequest("GET", "/tidak-ada"))

        assertEquals(404, response.status)
    }
}
