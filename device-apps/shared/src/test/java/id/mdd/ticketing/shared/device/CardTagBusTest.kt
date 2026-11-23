package id.mdd.ticketing.shared.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * ⭐ P0-1 — Bus tangkapan tag NFC.
 */
class CardTagBusTest {

    @Test
    fun `uid kartu diubah jadi hex kapital`() {
        val uid = byteArrayOf(0x04, 0xA1.toByte(), 0xB2.toByte(), 0xC3.toByte())

        assertEquals("04A1B2C3", CardTagBus.toHex(uid))
    }

    @Test
    fun `uid dengan byte negatif tetap benar`() {
        // 0x80 dan 0xFF harus jadi "80FF", bukan "80FF" salah kapital/negatif.
        assertEquals("80FF", CardTagBus.toHex(byteArrayOf(0x80.toByte(), 0xFF.toByte())))
        assertEquals("00", CardTagBus.toHex(byteArrayOf(0x00)))
    }

    @Test
    fun `uid tujuh byte menghasilkan empat belas karakter`() {
        val uid = ByteArray(7) { it.toByte() }

        val hex = CardTagBus.toHex(uid)

        assertEquals(14, hex.length)
    }

    @Test
    fun `publish menyimpan tag terakhir dan bisa dibersihkan`() {
        CardTagBus.clear()

        assertNull(CardTagBus.lastTagHex)

        CardTagBus.publish(byteArrayOf(0x01, 0x02))

        assertEquals("0102", CardTagBus.lastTagHex)
        assertNotNull(CardTagBus.lastSeenAt)

        CardTagBus.clear()

        assertNull(CardTagBus.lastTagHex)
    }
}
