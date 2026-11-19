package id.mdd.ticketing.bridge

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * ⭐ F6.9 — Mode bridge: 1 aplikasi, 2 mode.
 */
class BridgeModeTest {

    @Test
    fun `nilai mode dikenal diparse dengan benar`() {
        assertEquals(BridgeMode.GATE, BridgeMode.from("gate"))
        assertEquals(BridgeMode.GATE, BridgeMode.from("GATE"))
        assertEquals(BridgeMode.LOKET, BridgeMode.from("loket"))
        assertEquals(BridgeMode.LOKET, BridgeMode.from("LOKET"))
        assertEquals(BridgeMode.LOKET, BridgeMode.from(" loket "))
    }

    @Test
    fun `nilai mode tak dikenal jatuh ke gate`() {
        // ⭐ Mode paling dibatasi (tidak bisa membuka barrier tanpa izin).
        assertEquals(BridgeMode.GATE, BridgeMode.from(null))
        assertEquals(BridgeMode.GATE, BridgeMode.from(""))
        assertEquals(BridgeMode.GATE, BridgeMode.from("entah"))
    }
}
