package id.mdd.ticketing.bridge.http

import id.mdd.ticketing.bridge.BridgeMode
import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.MifareLayout
import id.mdd.ticketing.shared.card.ValueBlock
import id.mdd.ticketing.shared.card.ValueBlockCrc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ F8.1 — Route bridge untuk top-up & potong kartu.
 *
 * ⭐ Yang dibuktikan:
 *  1. Route `/card/topup` & `/card/deduct` ada & punya auth (fail-closed).
 *  2. Route `/card/deduct` **hanya boleh di mode GATE** (bukan LOKET) —
 *     potong saldo di loket = celah kebocoran.
 *  3. Nominal invalid ⇒ 422 (bukan 500).
 *  4. ⭐ Saldo kurang ⇒ HTTP **409** + kode ticketing **4099** — supaya
 *     web app menampilkan "saldo tidak cukup", bukan "Unknown error" (T-7).
 *  5. `expected_uid` yang tidak cocok ⇒ ditolak.
 *  6. Reader tidak tersedia ⇒ 503.
 */
class BridgeCardRoutesTest {

    private fun router(
        mode: BridgeMode = BridgeMode.GATE,
        card: CardService? = null,
    ) = BridgeRouter(
        mode = mode,
        cors = BridgeCors(setOf("http://127.0.0.1:8137")),
        authToken = "secret-token",
        routes = BridgeRoutes.standard(card = card),
    )

    private fun authed(path: String, body: String) = BridgeRequest(
        "POST",
        path,
        headers = mapOf("x-bridge-token" to "secret-token"),
        body = body,
    )

    // ── reader fake ──────────────────────────────────────────────────────

    private class StubReader(
        private val balance: Int,
        private val uid: ByteArray = ByteArray(7) { 0x22 },
    ) : CardReader {
        val blocks = mutableMapOf<Int, ByteArray>()
        var tapCount = 0
            private set

        init {
            seed(MifareLayout.MAIN_VALUE_BLOCK, balance)
        }

        fun seed(block: Int, value: Int) {
            val vb = ValueBlock(
                balance = value,
                atc = 0,
                counter = 0,
                previousMac = ByteArray(3),
                mac = ByteArray(4),
            )
            blocks[block] = ValueBlockCrc.withMac(vb.toRaw(), block)
        }

        override fun findCard(timeoutMs: Int): CardHandle? {
            tapCount++
            return CardHandle(uid, CardTech.MIFARE_CLASSIC)
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray) = true

        override fun readBlock(handle: CardHandle, block: Int): ByteArray =
            blocks[block] ?: throw IllegalStateException("blok $block kosong")

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            blocks[block] = data.copyOf()
            return true
        }

        override fun isPresent(handle: CardHandle) = true
    }

    // ── 1. keberadaan route + auth ────────────────────────────────────────

    @Test
    fun `route card topup ada dan menolak tanpa token`() {
        val response = router(mode = BridgeMode.LOKET)
            .handle(BridgeRequest("POST", "/card/topup", body = """{"amount":10000}"""))

        assertEquals(401, response.status)
    }

    @Test
    fun `route card deduct ada dan menolak tanpa token`() {
        val response = router(mode = BridgeMode.GATE)
            .handle(BridgeRequest("POST", "/card/deduct", body = """{"amount":10000}"""))

        assertEquals(401, response.status)
    }

    // ── 2. gating mode ───────────────────────────────────────────────────

    @Test
    fun `card deduct DITOLAK di mode LOKET`() {
        val reader = StubReader(balance = 100000)
        val card = CardService(reader, CardKeys())

        val response = router(mode = BridgeMode.LOKET, card = card)
            .handle(authed("/card/deduct", """{"amount":10000}"""))

        assertEquals(
            "⭐ potong saldo hanya boleh di mode GATE",
            403,
            response.status,
        )
        assertEquals("kartu tidak boleh disentuh", 0, reader.tapCount)
    }

    @Test
    fun `card topup DITOLAK di mode GATE`() {
        val reader = StubReader(balance = 100000)
        val card = CardService(reader, CardKeys())

        val response = router(mode = BridgeMode.GATE, card = card)
            .handle(authed("/card/topup", """{"amount":10000}"""))

        assertEquals(
            "⭐ top-up hanya boleh di mode LOKET",
            403,
            response.status,
        )
        assertEquals("kartu tidak boleh disentuh", 0, reader.tapCount)
    }

    // ── 3. validasi nominal ──────────────────────────────────────────────

    @Test
    fun `nominal hilang menghasilkan 422`() {
        val reader = StubReader(balance = 100000)
        val card = CardService(reader, CardKeys())

        val response = router(mode = BridgeMode.LOKET, card = card)
            .handle(authed("/card/topup", "{}"))

        assertEquals(422, response.status)
        assertTrue(response.body.contains("amount_required"))
    }

    @Test
    fun `nominal nol atau negatif menghasilkan 422`() {
        val reader = StubReader(balance = 100000)
        val card = CardService(reader, CardKeys())

        listOf("0", "-5000").forEach { amount ->
            val response = router(mode = BridgeMode.LOKET, card = card)
                .handle(authed("/card/topup", """{"amount":$amount}"""))

            assertEquals("nominal $amount harus 422", 422, response.status)
            assertTrue(response.body.contains("amount_must_be_positive"))
        }
    }

    // ── 4. ⭐ top-up sukses ───────────────────────────────────────────────

    @Test
    fun `top up berhasil menambah saldo dan mengembalikan counter`() {
        val reader = StubReader(balance = 0)
        val card = CardService(reader, CardKeys())

        val response = router(mode = BridgeMode.LOKET, card = card)
            .handle(authed("/card/topup", """{"amount":50000}"""))

        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"balance\":50000"))
        assertTrue(response.body.contains("\"counter\":1"))
        assertTrue(response.body.contains("\"amount\":50000"))
    }

    // ── 5. ⭐ potong berhasil ─────────────────────────────────────────────

    @Test
    fun `deduct berhasil mengurangi saldo di kartu`() {
        val reader = StubReader(balance = 100000)
        val card = CardService(reader, CardKeys())

        val response = router(mode = BridgeMode.GATE, card = card)
            .handle(authed("/card/deduct", """{"amount":30000}"""))

        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"balance\":70000"))
        assertTrue(response.body.contains("\"amount\":30000"))
    }

    // ── 6. ⭐⭐ saldo kurang ⇒ 409 + kode 4099 ─────────────────────────────

    @Test
    fun `saldo kurang menghasilkan HTTP 409 dengan kode ticketing 4099`() {
        val reader = StubReader(balance = 10000)
        val card = CardService(reader, CardKeys())

        val response = router(mode = BridgeMode.GATE, card = card)
            .handle(authed("/card/deduct", """{"amount":50000}"""))

        assertEquals("⭐ saldo kurang = 409 Conflict", 409, response.status)

        assertTrue(
            "⭐ kode ticketing harus 4099 (bukan 4106) — $response",
            response.body.contains("\"code\":${TicketingCode.ERROR_INSUFFICIENT_FUND}"),
        )
        assertEquals(4099, TicketingCode.ERROR_INSUFFICIENT_FUND)
        assertTrue(
            "pesan harus menyebut saldo",
            response.body.contains("tidak cukup"),
        )
    }

    // ── 7. expected_uid ───────────────────────────────────────────────────

    @Test
    fun `expected uid yang tidak cocok ditolak`() {
        val reader = StubReader(balance = 100000)
        val card = CardService(reader, CardKeys())

        val response = router(mode = BridgeMode.GATE, card = card)
            .handle(
                authed(
                    "/card/deduct",
                    """{"amount":10000,"expected_uid":"DEADBEEF0000"}""",
                ),
            )

        assertTrue(
            "UID salah harus ditolak, dapat $response",
            response.status >= 400,
        )
        assertTrue(response.body.contains("WRONG_CARD_TYPE") || response.body.contains("card_deduct_failed"))
    }

    @Test
    fun `expected uid yang cocok diterima`() {
        val reader = StubReader(balance = 100000)
        val card = CardService(reader, CardKeys())

        val expectedUid = ByteArray(7) { 0x22 }.joinToString("") { "%02X".format(it) }

        val response = router(mode = BridgeMode.GATE, card = card)
            .handle(
                authed(
                    "/card/deduct",
                    """{"amount":10000,"expected_uid":"$expectedUid"}""",
                ),
            )

        assertEquals(200, response.status)
        assertTrue(response.body.contains("\"balance\":90000"))
    }

    // ── 8. reader tidak tersedia ─────────────────────────────────────────

    @Test
    fun `reader tidak tersedia menghasilkan 503`() {
        val response = router(mode = BridgeMode.LOKET, card = null)
            .handle(authed("/card/topup", """{"amount":10000}"""))

        assertEquals(503, response.status)
        assertTrue(response.body.contains("reader_unavailable"))
    }

    // ── 9. blok target ───────────────────────────────────────────────────

    @Test
    fun `top up ke blok gate 13 berhasil (regresi T-4 via HTTP)`() {
        val reader = StubReader(balance = 0)
        // ⭐ Seed blok 13 juga — pada kartu nyata blok gate (13/14) berisi
        //   value block sendiri yang sah.
        reader.seed(13, 0)
        val card = CardService(reader, CardKeys())

        val response = router(mode = BridgeMode.LOKET, card = card)
            .handle(authed("/card/topup", """{"amount":25000,"block":13}"""))

        assertEquals("blok 13 harus berhasil — DULU CRC 4135", 200, response.status)
        assertTrue(response.body.contains("\"balance\":25000"))

        // ⭐ Verifikasi MAC blok 13 valid (bukan hanya response HTTP).
        val block13 = reader.blocks[13]!!
        assertTrue(
            "MAC blok 13 harus valid",
            ValueBlockCrc.verify(block13, 13),
        )
    }
}
