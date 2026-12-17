package id.mdd.ticketing.shared.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Uji pembentuk payload sync — logika murni (tanpa Android), bisa diuji
 * tanpa perangkat.
 */
class SyncPayloadBuilderTest {

    private fun item(type: String, reffNo: String, amount: Int = 1000, card: String = "6281") =
        SyncBatchItem(type = type, cardNumber = card, amount = amount, reffNo = reffNo)

    @Test
    fun `build batch carries all fields`() {
        val req = SyncPayloadBuilder.buildBatch(
            mid = "ECOPARK",
            tid = "GATE01",
            deviceId = "DEV01",
            batchRef = "DEV01-001",
            items = listOf(item("topup", "R1")),
        )

        assertEquals("ECOPARK", req.mid)
        assertEquals("GATE01", req.tid)
        assertEquals("DEV01", req.deviceId)
        assertEquals("DEV01-001", req.batchRef)
        assertEquals(1, req.items.size)
        assertEquals("topup", req.items[0].type)
        assertEquals("R1", req.items[0].reffNo)
        assertEquals(1000, req.items[0].amount)
    }

    @Test
    fun `chunk keeps single batch ref when items fit`() {
        val items = (1..10).map { item("sale", "R$it") }

        val chunks = SyncPayloadBuilder.chunk(items, "DEV01-001", maxItemsPerBatch = 50)

        assertEquals(1, chunks.size)
        assertEquals("DEV01-001", chunks[0].first)
        assertEquals(10, chunks[0].second.size)
    }

    @Test
    fun `chunk splits into unique batch refs when too many items`() {
        val items = (1..120).map { item("sale", "R$it") }

        val chunks = SyncPayloadBuilder.chunk(items, "DEV01-001", maxItemsPerBatch = 50)

        assertEquals(3, chunks.size)
        assertEquals(listOf("DEV01-001-0", "DEV01-001-1", "DEV01-001-2"), chunks.map { it.first })
        assertEquals(listOf(50, 50, 20), chunks.map { it.second.size })

        // ⭐ batch_ref harus unik — kalau sama, server menganggap batch sama
        //   dan item yang sudah diproses tidak dihitung lagi.
        assertEquals(chunks.size, chunks.map { it.first }.toSet().size)

        // ⭐ tidak ada item yang hilang atau dobel
        assertEquals(120, chunks.sumOf { it.second.size })
        assertEquals(120, chunks.flatMap { it.second }.map { it.reffNo }.toSet().size)
    }

    @Test
    fun `chunk of empty list returns empty`() {
        assertTrue(SyncPayloadBuilder.chunk(emptyList(), "DEV01-001").isEmpty())
    }

    // ── FASE 7 — DTO device membawa `kode_gate` ────────────────────

    /**
     * ⭐ Item sync HARUS membawa `kode_gate`.
     *
     * Server (D4) **menolak** item mutasi tanpa `kode_gate` — saldo masuk
     * bucket salah = uang hilang. Jadi device WAJIB mengirimnya.
     */
    @Test
    fun `item sync membawa kode gate`() {
        val req = SyncPayloadBuilder.buildBatch(
            mid = "ECOPARK",
            tid = "GATE01",
            deviceId = "DEV01",
            batchRef = "DEV01-001",
            items = listOf(
                SyncBatchItem(
                    type = "topup",
                    cardNumber = "6281",
                    amount = 1000,
                    reffNo = "R1",
                    kodeGate = 7,
                ),
            ),
        )

        assertEquals("kode_gate harus ikut", 7, req.items[0].kodeGate)
    }

    /**
     * ⭐ `kode_gate` default null (item lama) ⇒ server yang menolak
     * (D4), BUKAN device yang menebak.
     */
    @Test
    fun `kode gate default null - device tidak menebak`() {
        val req = SyncPayloadBuilder.buildBatch(
            mid = "ECOPARK",
            tid = "GATE01",
            deviceId = "DEV01",
            batchRef = "DEV01-001",
            items = listOf(item("topup", "R1")),
        )

        assertEquals("kode_gate harus null bila tidak diisi", null, req.items[0].kodeGate)
    }

    @Test
    fun `item types match server queue vocabulary`() {
        // ⭐ 4 tipe antrean yang dikenali server
        val types = listOf("topup", "sale", "refund", "close_cashier")
        types.forEach { type ->
            val req = SyncPayloadBuilder.buildBatch(
                mid = "ECOPARK", tid = "GATE01", deviceId = "DEV01",
                batchRef = "B", items = listOf(item(type, "R-$type")),
            )
            assertEquals(type, req.items[0].type)
        }
    }
}
