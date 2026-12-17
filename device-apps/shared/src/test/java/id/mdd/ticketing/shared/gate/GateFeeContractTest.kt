package id.mdd.ticketing.shared.gate

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ FASE 7 — KONTRAK DEVICE: fee per `kode_gate`.
 *
 * Plan: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` Fase 7.
 *
 * ⭐ 1 terminal bisa melayani **BEBERAPA wahana** ⇒ tiap wahana punya
 * `kode_gate` sendiri (bucket sendiri) dan harganya bisa **beda**.
 *
 * Dulu server kirim `product_price` = harga produk PERTAMA ⇒ device cuma
 * punya 1 harga untuk semua wahana ⇒ potong bisa salah bucket.
 *
 * Yang dijaga:
 *  1. `gate_fees` terbaca dari JSON `gate_fees` (snake_case, sama gaya
 *     field lain di kontrak gate).
 *  2. `product_price` (field lama) **tetap ada** ⇒ device lama tidak rusak.
 *  3. Fee per gate bisa dicari lewat `feeFor(kodeGate)`.
 *  4. Gate yang tak ada ⇒ fee 0 (fail-closed, bukan tebakan).
 */
class GateFeeContractTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `gate_fees terbaca dari payload sync`() {
        val payload = """
            {
              "terminal": "GATE01",
              "product_price": 50000,
              "gate_fees": [
                {"kode_gate": 1, "product_code": "WHA-001", "product_name": "Wahana Utama", "price": 50000},
                {"kode_gate": 2, "product_code": "WHA-002", "product_name": "Wahana Dua", "price": 75000}
              ]
            }
        """.trimIndent()

        val data = json.decodeFromString<GateSyncData>(payload)

        assertEquals("jumlah fee per gate", 2, data.gateFees.size)
        assertEquals(50000, data.feeFor(1))
        assertEquals(75000, data.feeFor(2))
        assertEquals("WHA-002", data.gateFees.first { it.kodeGate == 2 }.productCode)
    }

    @Test
    fun `product_price lama tetap tersedia`() {
        val payload = """
            {"terminal": "GATE01", "product_price": 50000, "gate_fees": []}
        """.trimIndent()

        val data = json.decodeFromString<GateSyncData>(payload)

        assertEquals(50000, data.productPrice)
    }

    @Test
    fun `gate tanpa fee menghasilkan fee nol - fail closed`() {
        val data = json.decodeFromString<GateSyncData>(
            """{"terminal": "GATE01", "product_price": 50000, "gate_fees": []}""",
        )

        assertEquals("gate tak dikenal harus 0", 0, data.feeFor(99))
    }

    @Test
    fun `payload tanpa gate_fees tetap terbaca - device lama aman`() {
        val data = json.decodeFromString<GateSyncData>(
            """{"terminal": "GATE01", "product_price": 50000}""",
        )

        assertTrue("gate_fees default kosong", data.gateFees.isEmpty())
        assertEquals(50000, data.productPrice)
    }
}
