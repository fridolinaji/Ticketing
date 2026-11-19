package id.mdd.ticketing.bridge.card

import id.mdd.ticketing.bridge.card.CardService.CardRead
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.MifareLayout
import id.mdd.ticketing.shared.card.ValueBlock
import id.mdd.ticketing.shared.card.ValueBlockCrc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ F6.10 — `CardService` memakai ulang logika `shared/card/…`.
 *
 * Diuji dengan reader palsu (tanpa perangkat) — persis seperti desain
 * shared: layer logika hanya bergantung pada interface `CardReader`.
 */
class CardServiceTest {

    /** Reader palsu: menyajikan value block yang valid. */
    private class FakeReader(
        private val uid: ByteArray = ByteArray(7) { 0x11 },
        private val cardAbsent: Boolean = false,
    ) : CardReader {
        private val blocks = mutableMapOf<Int, ByteArray>()

        fun seedBlock(block: Int, raw: ByteArray) {
            blocks[block] = raw.copyOf()
        }

        fun currentBlock(block: Int): ByteArray? = blocks[block]?.copyOf()

        override fun findCard(timeoutMs: Int): CardHandle? =
            if (cardAbsent) null else CardHandle(uid, CardTech.MIFARE_CLASSIC)

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean = true

        override fun readBlock(handle: CardHandle, block: Int): ByteArray =
            blocks[block]?.copyOf() ?: throw CardException.readFailed("blok $block kosong")

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            blocks[block] = data.copyOf()
            return true
        }

        override fun isPresent(handle: CardHandle): Boolean = true
    }

    private fun readerWithBalance(balance: Int, counter: Int = 1): FakeReader {
        val reader = FakeReader()
        val block = MifareLayout.MAIN_VALUE_BLOCK
        val valueBlock = ValueBlock(balance = balance, atc = 1, counter = counter)
        // MAC valid → `MifareCardSession` tidak menolak dengan CRC error.
        reader.seedBlock(block, ValueBlockCrc.withMac(valueBlock.toRaw(), block))
        return reader
    }

    @Test
    fun `baca saldo kartu mengembalikan uid dan saldo`() {
        val reader = readerWithBalance(balance = 75000)
        val service = CardService(reader, CardKeys())

        val result: CardRead = service.read()

        assertEquals("11111111111111", result.uidHex)
        assertEquals(75000, result.balance)
    }

    @Test
    fun `uid yang tidak cocok ditolak`() {
        val reader = readerWithBalance(balance = 75000)
        val service = CardService(reader, CardKeys())

        val error = assertThrows(CardException::class.java) {
            service.read(expectedUidHex = "AABBCCDDEEFF01")
        }

        assertEquals(CardException.WRONG_CARD_TYPE, error.ticketingCode)
    }

    @Test
    fun `uid yang cocok diterima`() {
        val reader = readerWithBalance(balance = 75000)
        val service = CardService(reader, CardKeys())

        val result = service.read(expectedUidHex = "11111111111111")

        assertEquals(75000, result.balance)
    }

    @Test
    fun `kartu tidak ada menghasilkan error kartu tidak ditemukan`() {
        val reader = FakeReader(cardAbsent = true)
        val service = CardService(reader, CardKeys())

        val error = assertThrows(CardException::class.java) { service.read() }

        assertEquals(CardException.CARD_NOT_FOUND, error.ticketingCode)
    }

    @Test
    fun `top up menaikkan saldo dan counter`() {
        val reader = readerWithBalance(balance = 10000, counter = 1)
        val service = CardService(reader, CardKeys())

        val result = service.topUp(25000)

        assertEquals(35000, result.balance)
        assertTrue("counter harus naik", result.counter > 1)
    }
}
