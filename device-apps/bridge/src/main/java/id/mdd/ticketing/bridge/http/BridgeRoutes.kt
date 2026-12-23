package id.mdd.ticketing.bridge.http

import id.mdd.ticketing.bridge.BridgeMode
import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.bridge.gate.BarrierService
import id.mdd.ticketing.bridge.print.PrintService
import id.mdd.ticketing.gate.hardware.BarrierTransportHolder
import id.mdd.ticketing.shared.card.CardException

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

    /**
     * @param barrierProvider ⭐⭐⭐ **FASE 6** — sumber barrier yang dibaca
     * **saat request** (bukan saat rute dibuat).
     *
     * Dipakai bridge supaya ikut memakai transport palang yang **sama** dengan
     * APK Gate, dan supaya transport yang dipasang/berubah **nanti** tetap
     * terpakai. Kalau provider mengembalikan `null` ⇒ `503 barrier_unavailable`
     * (fail-closed, perilaku lama).
     */
    fun standard(
        card: CardService? = null,
        barrier: BarrierService? = null,
        printer: PrintService? = null,
        barrierProvider: () -> BarrierService? = { barrier },
    ): List<BridgeRoute> = listOf(
        healthRoute(),
        cardReadRoute(card),
        cardTopUpRoute(card),
        cardDeductRoute(card),
        barrierOpenRoute(barrier, barrierProvider),
        barrierCloseRoute(barrier, barrierProvider),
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

    /**
     * ⭐ F8.1 — Route top-up kartu (mode LOKET).
     *
     * Alur trial: pelanggan datang ke loket → top up kartu untuk tiket masuk.
     *
     * Body JSON:
     * ```json
     * { "amount": 10000, "expected_uid": "AABBCCDDEEFF", "block": 12 }
     * ```
     *
     * ⭐ `expected_uid` opsional tapi **sangat disarankan**: mencegah top-up
     * salah kartu saat ada antrean (kartu tertukar).
     *
     * ⭐ Response memakai kode ticketing yang **sama dengan server**
     * (lihat `TicketingCode`) ⇒ operator melihat pesan spesifik, bukan
     * "Unknown error".
     */
    private fun cardTopUpRoute(card: CardService?) = BridgeRoute(
        path = "/card/topup",
        method = "POST",
        allowedModes = setOf(BridgeMode.LOKET),
        handler = BridgeHandler { request ->
            val service = card
                ?: return@BridgeHandler BridgeResponse.json(503, """{"error":"reader_unavailable"}""")

            val amount = JsonFields.int(request.body, "amount")
                ?: return@BridgeHandler BridgeResponse.json(422, """{"error":"amount_required"}""")

            if (amount <= 0) {
                return@BridgeHandler BridgeResponse.json(422, """{"error":"amount_must_be_positive"}""")
            }

            val expectedUid = JsonFields.string(request.body, "expected_uid")
            val block = JsonFields.int(request.body, "block")

            try {
                val result = if (block != null) {
                    service.topUp(amount, timeoutMs = 5000, block = block, expectedUidHex = expectedUid)
                } else {
                    service.topUp(amount, timeoutMs = 5000, expectedUidHex = expectedUid)
                }

                BridgeResponse.json(
                    200,
                    """{"uid":"${result.uidHex}","balance":${result.balance},"counter":${result.counter},"amount":$amount}""",
                )
            } catch (e: CardException) {
                // ⭐ Kode ticketing diteruskan apa adanya ke web app.
                BridgeResponse.json(
                    cardErrorStatus(e.ticketingCode),
                    """{"error":"card_topup_failed","code":${e.ticketingCode},"message":"${sanitize(e.message)}"}""",
                )
            } catch (e: Exception) {
                BridgeResponse.json(
                    500,
                    """{"error":"card_topup_failed","message":"${sanitize(e.message)}"}""",
                )
            }
        },
    )

    /**
     * ⭐ F8.1 — Route potong saldo kartu (mode GATE).
     *
     * Alur trial: pelanggan tap kartu di gate → saldo terpotong → gerbang buka.
     *
     * ⭐ **Penting:** route ini hanya memotong saldo. Pembukaan gerbang tetap
     * route terpisah (`/barrier/open`) ⇒ web app wajib memanggil deduct
     * **DULU**, baru open (aturan §1 design doc).
     */
    private fun cardDeductRoute(card: CardService?) = BridgeRoute(
        path = "/card/deduct",
        method = "POST",
        allowedModes = setOf(BridgeMode.GATE),
        handler = BridgeHandler { request ->
            val service = card
                ?: return@BridgeHandler BridgeResponse.json(503, """{"error":"reader_unavailable"}""")

            val amount = JsonFields.int(request.body, "amount")
                ?: return@BridgeHandler BridgeResponse.json(422, """{"error":"amount_required"}""")

            if (amount <= 0) {
                return@BridgeHandler BridgeResponse.json(422, """{"error":"amount_must_be_positive"}""")
            }

            val expectedUid = JsonFields.string(request.body, "expected_uid")
            val block = JsonFields.int(request.body, "block")

            try {
                val result = if (block != null) {
                    service.deduct(amount, timeoutMs = 5000, block = block, expectedUidHex = expectedUid)
                } else {
                    service.deduct(amount, timeoutMs = 5000, expectedUidHex = expectedUid)
                }

                BridgeResponse.json(
                    200,
                    """{"uid":"${result.uidHex}","balance":${result.balance},"counter":${result.counter},"amount":$amount}""",
                )
            } catch (e: CardException) {
                // ⭐ Saldo kurang ⇒ 409 + kode 4099 (bukan "Unknown error").
                BridgeResponse.json(
                    cardErrorStatus(e.ticketingCode),
                    """{"error":"card_deduct_failed","code":${e.ticketingCode},"message":"${sanitize(e.message)}"}""",
                )
            } catch (e: Exception) {
                BridgeResponse.json(
                    500,
                    """{"error":"card_deduct_failed","message":"${sanitize(e.message)}"}""",
                )
            }
        },
    )

    /**
     * ⭐ Peta kode ticketing → HTTP status.
     *
     * - `INSUFFICIENT_FUND` (4099) → **409 Conflict** (permintaan sah, tapi
     *   kondisi kartu tidak memenuhi) — bukan 400, supaya web app bisa
     *   menampilkan "saldo tidak cukup" dengan benar.
     * - `CRC_ERROR` → 422 (kartu rusak).
     * - `CARD_NOT_FOUND` → 404.
     */
    private fun cardErrorStatus(code: Int): Int = when (code) {
        id.mdd.ticketing.shared.api.TicketingCode.ERROR_INSUFFICIENT_FUND -> 409
        id.mdd.ticketing.shared.api.TicketingCode.ERROR_CRC_ERROR -> 422
        id.mdd.ticketing.shared.api.TicketingCode.ERROR_CARD_NOT_FOUND -> 404
        id.mdd.ticketing.shared.api.TicketingCode.ERROR_MIFARE_AUTH,
        id.mdd.ticketing.shared.api.TicketingCode.ERROR_MIFARE_READ,
        id.mdd.ticketing.shared.api.TicketingCode.ERROR_MIFARE_WRITE,
        -> 502
        else -> 500
    }

    private fun barrierOpenRoute(
        barrier: BarrierService?,
        barrierProvider: () -> BarrierService? = { barrier },
    ) = BridgeRoute(
        path = "/barrier/open",
        method = "POST",
        allowedModes = setOf(BridgeMode.GATE, BridgeMode.LOKET),
        handler = BridgeHandler { request ->
            val service = barrierProvider()
                ?: return@BridgeHandler BridgeResponse.json(503, """{"error":"barrier_unavailable"}""")

            val channel = JsonFields.int(request.body, "channel") ?: BarrierTransportHolder.channel

            if (service.open(channel)) {
                BridgeResponse.json(200, """{"opened":true,"channel":$channel}""")
            } else {
                BridgeResponse.json(502, """{"opened":false,"channel":$channel}""")
            }
        },
    )

    private fun barrierCloseRoute(
        barrier: BarrierService?,
        barrierProvider: () -> BarrierService? = { barrier },
    ) = BridgeRoute(
        path = "/barrier/close",
        method = "POST",
        allowedModes = setOf(BridgeMode.GATE, BridgeMode.LOKET),
        handler = BridgeHandler { request ->
            val service = barrierProvider()
                ?: return@BridgeHandler BridgeResponse.json(503, """{"error":"barrier_unavailable"}""")

            val channel = JsonFields.int(request.body, "channel") ?: BarrierTransportHolder.channel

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
