package id.mdd.ticketing.bridge.http

import id.mdd.ticketing.bridge.BridgeMode
import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.bridge.gate.BarrierService
import id.mdd.ticketing.bridge.print.PrintService

/**
 * ⭐ F6.10 — Rute standar bridge.
 *
 * ⭐ Path-nya **harus sama** dengan yang dipanggil web app (`bridge-client.js`):
 *  - `GET  /health`         → cek koneksi (tanpa auth, dipakai badge "Bridge: online")
 *  - `POST /card/read`      → baca kartu
 *  - `POST /barrier/open`   → buka gerbang
 *  - `POST /barrier/close`  → tutup gerbang
 *  - `POST /print/receipt`  → cetak struk (mode loket)
 *
 * Mode gating + token auth ditangani `BridgeRouter` ✓ (fail-closed).
 */
object BridgeRoutes {

    fun standard(
        card: CardService? = null,
        barrier: BarrierService? = null,
        printer: PrintService? = null,
    ): List<BridgeRoute> = listOf(
        healthRoute(),
        cardReadRoute(card),
        barrierOpenRoute(barrier),
        barrierCloseRoute(barrier),
        printReceiptRoute(printer),
    )

    private fun healthRoute() = BridgeRoute(
        path = "/health",
        method = "GET",
        allowedModes = setOf(BridgeMode.GATE, BridgeMode.LOKET),
        handler = BridgeHandler {
            BridgeResponse.json(
                200,
                """{"status":"ok","service":"ticketing-bridge","protocol_version":1}""",
            )
        },
        // ⭐ Health boleh tanpa token: hanya menyatakan "ada bridge hidup".
        requireAuth = false,
    )

    private fun cardReadRoute(card: CardService?) = BridgeRoute(
        path = "/card/read",
        method = "POST",
        allowedModes = setOf(BridgeMode.GATE, BridgeMode.LOKET),
        handler = BridgeHandler { request ->
            val service = card
                ?: return@BridgeHandler BridgeResponse.json(503, """{"error":"reader_unavailable"}""")

            val expectedUid = JsonFields.string(request.body, "expected_uid")

            try {
                val result = service.read(expectedUid)
                BridgeResponse.json(
                    200,
                    """{"uid":"${result.uidHex}","balance":${result.balance},"counter":${result.counter}}""",
                )
            } catch (e: Exception) {
                BridgeResponse.json(
                    409,
                    """{"error":"card_read_failed","message":"${sanitize(e.message)}"}""",
                )
            }
        },
    )

    private fun barrierOpenRoute(barrier: BarrierService?) = BridgeRoute(
        path = "/barrier/open",
        method = "POST",
        allowedModes = setOf(BridgeMode.GATE, BridgeMode.LOKET),
        handler = BridgeHandler { request ->
            val service = barrier
                ?: return@BridgeHandler BridgeResponse.json(503, """{"error":"barrier_unavailable"}""")

            val channel = JsonFields.int(request.body, "channel") ?: 1

            if (service.open(channel)) {
                BridgeResponse.json(200, """{"opened":true,"channel":$channel}""")
            } else {
                BridgeResponse.json(502, """{"opened":false,"channel":$channel}""")
            }
        },
    )

    private fun barrierCloseRoute(barrier: BarrierService?) = BridgeRoute(
        path = "/barrier/close",
        method = "POST",
        allowedModes = setOf(BridgeMode.GATE, BridgeMode.LOKET),
        handler = BridgeHandler { request ->
            val service = barrier
                ?: return@BridgeHandler BridgeResponse.json(503, """{"error":"barrier_unavailable"}""")

            val channel = JsonFields.int(request.body, "channel") ?: 1

            if (service.close(channel)) {
                BridgeResponse.json(200, """{"closed":true,"channel":$channel}""")
            } else {
                BridgeResponse.json(502, """{"closed":false,"channel":$channel}""")
            }
        },
    )

    private fun printReceiptRoute(printer: PrintService?) = BridgeRoute(
        path = "/print/receipt",
        method = "POST",
        allowedModes = setOf(BridgeMode.LOKET),
        handler = BridgeHandler { request ->
            val service = printer
                ?: return@BridgeHandler BridgeResponse.json(503, """{"error":"printer_unavailable"}""")

            val lines = JsonFields.stringArray(request.body, "lines").orEmpty()

            if (lines.isEmpty()) {
                return@BridgeHandler BridgeResponse.json(422, """{"error":"lines_required"}""")
            }

            // ⭐ F6.15 — benar-benar kirim ke printer (bukan cuma hitung byte).
            val result = service.print(lines)

            if (result.printed) {
                BridgeResponse.json(
                    200,
                    """{"printed":true,"bytes":${result.bytes},"lines":${lines.size}}""",
                )
            } else {
                BridgeResponse.json(
                    502,
                    """{"printed":false,"bytes":${result.bytes},"error":"${sanitize(result.error)}"}""",
                )
            }
        },
    )

    /** Pesan error dibersihkan (tanpa newline/quote → aman untuk JSON). */
    private fun sanitize(message: String?): String {
        val raw = message ?: "unknown"
        return raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ").replace("\r", " ")
    }
}
