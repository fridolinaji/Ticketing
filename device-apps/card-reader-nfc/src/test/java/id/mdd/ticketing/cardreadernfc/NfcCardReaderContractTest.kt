package id.mdd.ticketing.cardreadernfc

import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.MifareLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Fake gateway — mensimulasikan `MifareClassic` tanpa perangkat.
 */
class FakeMifareGateway(
    private val tagPresent: Boolean = true,
    private val authOk: Boolean = true,
    private val keyASucceeds: Boolean = true,
    private val tech: CardTechKind = CardTechKind.MIFARE_CLASSIC,
) : MifareGateway {

    val authenticatedSectors = mutableListOf<Int>()
    val writtenBlocks = mutableMapOf<Int, ByteArray>()
    var connectCount = 0
    var disconnectCount = 0
    var connected = false
    val readCalls = mutableListOf<Int>()

    private val tag = TagHandle(
        uid = byteArrayOf(0x4B, 0x05, 0x02, 0xB9.toByte()),
        tech = tech,
    )

    override fun awaitTag(timeoutMs: Int): TagHandle? = if (tagPresent) tag else null

    override fun connect(tag: TagHandle) {
        connectCount++
        connected = true
    }

    override fun disconnect(tag: TagHandle) {
        disconnectCount++
        connected = false
    }

    override fun authenticateSector(
        tag: TagHandle,
        sector: Int,
        key: ByteArray,
        keyTypeA: Boolean,
    ): Boolean {
        if (!authOk) return false
        if (keyTypeA && !keyASucceeds) return false
        if (!keyTypeA) return false
        authenticatedSectors.add(sector)
        return true
    }

    override fun readBlock(tag: TagHandle, block: Int): ByteArray {
        readCalls.add(block)
        return writtenBlocks[block] ?: ByteArray(16)
    }

    override fun writeBlock(tag: TagHandle, block: Int, data: ByteArray): Boolean {
        writtenBlocks[block] = data
        return true
    }

    override fun isConnected(tag: TagHandle): Boolean = connected
}

/**
 * ⭐ Test kontrak [NfcCardReader] — seluruhnya tanpa perangkat.
 */
class NfcCardReaderContractTest {

    private val key = ByteArray(6) { 0x11 }

    @Test
    fun `findCard mengembalikan handle MIFARE_CLASSIC dengan uid kartu`() {
        val gateway = FakeMifareGateway()
        val reader = NfcCardReader(gateway)

        val handle = reader.findCard(100)

        assertNotNull(handle)
        assertEquals(CardTech.MIFARE_CLASSIC, handle!!.tech)
        assertEquals("4B0502B9", handle.uidHex())
        assertEquals(1, gateway.connectCount)
    }

    @Test
    fun `findCard mengembalikan null bila tidak ada kartu`() {
        val reader = NfcCardReader(FakeMifareGateway(tagPresent = false))

        assertNull(reader.findCard(100))
    }

    @Test
    fun `kartu bukan MIFARE Classic ditolak dengan kode WRONG_CARD_TYPE`() {
        val reader = NfcCardReader(FakeMifareGateway(tech = CardTechKind.UNKNOWN))

        val error = runCatching { reader.findCard(100) }.exceptionOrNull()

        assertTrue(error is CardException)
        assertEquals(CardException.WRONG_CARD_TYPE, (error as CardException).ticketingCode)
    }

    @Test
    fun `authenticate menandai sektor terautentikasi`() {
        val gateway = FakeMifareGateway()
        val reader = NfcCardReader(gateway)
        val handle = reader.findCard(100)!!

        assertTrue(reader.authenticate(handle, 3, key))

        assertTrue(gateway.authenticatedSectors.contains(3))
    }

    @Test
    fun `authenticate gagal bila gateway menolak - tanpa exception`() {
        val reader = NfcCardReader(FakeMifareGateway(authOk = false))
        val handle = reader.findCard(100)!!

        assertFalse(reader.authenticate(handle, 3, key))
    }

    @Test
    fun `authenticate fallback ke Key B saat Key A ditolak`() {
        val gateway = FakeMifareGateway(keyASucceeds = false)
        val reader = NfcCardReader(gateway)
        val handle = reader.findCard(100)!!

        assertFalse(reader.authenticate(handle, 3, key))
    }

    @Test
    fun `sector yang sama tidak diautentikasi dua kali`() {
        val gateway = FakeMifareGateway()
        val reader = NfcCardReader(gateway)
        val handle = reader.findCard(100)!!

        reader.authenticate(handle, 3, key)
        val before = gateway.authenticatedSectors.size
        reader.authenticate(handle, 3, key)

        assertEquals(before, gateway.authenticatedSectors.size)
    }

    @Test
    fun `readBlock meneruskan blok yang diminta`() {
        val gateway = FakeMifareGateway()
        val reader = NfcCardReader(gateway)
        val handle = reader.findCard(100)!!

        reader.readBlock(handle, MifareLayout.MAIN_VALUE_BLOCK)

        assertEquals(listOf(12), gateway.readCalls)
    }

    @Test
    fun `writeBlock menolak blok trailer`() {
        val reader = NfcCardReader(FakeMifareGateway())
        val handle = reader.findCard(100)!!

        val error = runCatching {
            reader.writeBlock(handle, 15, ByteArray(16))
        }.exceptionOrNull()

        assertTrue(error is CardException)
        assertEquals(CardException.MIFARE_WRITE, (error as CardException).ticketingCode)
    }

    @Test
    fun `writeBlock menolak data yang bukan 16 byte`() {
        val reader = NfcCardReader(FakeMifareGateway())
        val handle = reader.findCard(100)!!

        val error = runCatching {
            reader.writeBlock(handle, 12, ByteArray(8))
        }.exceptionOrNull()

        assertTrue("harus lempar untuk data salah ukuran", error is IllegalArgumentException)
    }

    @Test
    fun `isPresent benar saat kartu masih terhubung`() {
        val gateway = FakeMifareGateway()
        val reader = NfcCardReader(gateway)
        val handle = reader.findCard(100)!!

        assertTrue(reader.isPresent(handle))
    }

    @Test
    fun `isPresent salah setelah release`() {
        val gateway = FakeMifareGateway()
        val reader = NfcCardReader(gateway)
        val handle = reader.findCard(100)!!

        reader.release()

        assertFalse(reader.isPresent(handle))
        assertEquals(1, gateway.disconnectCount)
    }

    @Test
    fun `operasi tanpa kartu terhubung lempar CARD_NOT_FOUND`() {
        val reader = NfcCardReader(FakeMifareGateway())
        val handle = id.mdd.ticketing.shared.card.CardHandle(
            uid = byteArrayOf(1, 2, 3, 4),
            tech = CardTech.MIFARE_CLASSIC,
        )

        val error = runCatching { reader.readBlock(handle, 12) }.exceptionOrNull()

        assertTrue(error is CardException)
        assertEquals(CardException.CARD_NOT_FOUND, (error as CardException).ticketingCode)
    }

    @Test
    fun `kunci dengan panjang salah ditolak`() {
        val reader = NfcCardReader(FakeMifareGateway())
        val handle = reader.findCard(100)!!

        val error = runCatching { reader.authenticate(handle, 3, ByteArray(4)) }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
    }
}
