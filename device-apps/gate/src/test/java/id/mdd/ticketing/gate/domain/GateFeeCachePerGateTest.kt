package id.mdd.ticketing.gate.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ FASE 7 — `GateFeeCache` **per-`kode_gate`**.
 *
 * Plan: `Plan-Arsitektur-Server-Side-Kartu-Per-Gate-2026-12-16.md` Fase 7.
 *
 * ⭐ 1 gerbang bisa melayani BEBERAPA wahana ⇒ harga tiap wahana BEDA.
 * Cache lama cuma punya 1 `fee` global ⇒ harga salah untuk wahana lain
 * ⇒ saldo kartu bisa dipotong dari bucket yang salah.
 *
 * Yang dijaga:
 *  1. Fee disimpan & dibaca **per `kode_gate`**.
 *  2. Fee 0 = "belum diketahui" ⇒ **tidak** menimpa fee valid (fail-closed).
 *  3. Gate yang belum pernah ada ⇒ fee 0 (bukan tebakan).
 *  4. `fee` (global) tetap ada ⇒ dipakai device lama / fallback.
 *
 * ⚠️ `GateFeeCache` butuh `Context` (SharedPreferences) ⇒ test ini memakai
 *   cache **in-memory** lewat `GateFeeCache.MemoryStore` supaya tidak
 *   bergantung Android runtime.
 */
class GateFeeCachePerGateTest {

    @Test
    fun `fee disimpan dan dibaca per kode gate`() {
        val store = GateFeeCache.MemoryStore()

        GateFeeCache.save(store, kodeGate = 1, fee = 50_000)
        GateFeeCache.save(store, kodeGate = 2, fee = 75_000)

        assertEquals("fee gate 1", 50_000, GateFeeCache.feeOf(store, 1))
        assertEquals("fee gate 2", 75_000, GateFeeCache.feeOf(store, 2))
    }

    @Test
    fun `fee nol tidak menimpa fee valid - fail closed`() {
        val store = GateFeeCache.MemoryStore()

        GateFeeCache.save(store, kodeGate = 1, fee = 50_000)
        GateFeeCache.save(store, kodeGate = 1, fee = 0)

        assertEquals("fee 0 tidak boleh menimpa", 50_000, GateFeeCache.feeOf(store, 1))
    }

    @Test
    fun `gate yang belum ada menghasilkan fee nol`() {
        val store = GateFeeCache.MemoryStore()

        assertEquals("gate tak dikenal harus 0", 0, GateFeeCache.feeOf(store, 99))
    }

    @Test
    fun `fee gate nol adalah bucket belum dialokasikan - tidak boleh dipakai`() {
        val store = GateFeeCache.MemoryStore()

        GateFeeCache.save(store, kodeGate = 0, fee = 50_000)

        assertEquals(
            "kode_gate 0 = belum dialokasikan, tak boleh jadi fee gerbang",
            0,
            GateFeeCache.feeOf(store, 0),
        )
    }

    @Test
    fun `harga default tetap ada untuk device lama`() {
        val store = GateFeeCache.MemoryStore()

        GateFeeCache.save(store, kodeGate = 1, fee = 50_000)

        assertTrue("fee global harus terisi", GateFeeCache.defaultFee(store) > 0)
    }
}
