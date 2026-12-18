package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.ValueBlock

/**
 * ⭐ Fake reader untuk test LOKET server-authoritative (K-C).
 *
 * ⭐ Menyediakan counter:
 *  - [detectCalls] — berapa kali `findCard` dipanggil
 *  - [writeCalls] — berapa kali `writeBlock` dipanggil (harus 0!)
 *
 * ⚠️ Nilai UID sengaja `AABBCCDDEEFF` supaya Assertions di test jelas.
 */
class FakeCardReader(
    initialBalance: Int = 0,
    var failRead: Boolean = false,
    var failWrite: Boolean = false,
) : CardReader {

    val calls = mutableListOf<String>()

    var detectCalls = 0
    var writeCalls = 0
    var readCalls = 0
    var authenticateCalls = 0

    var stored: ValueBlock = ValueBlock(balance = initialBalance, counter = 0)
        .signedWithCounter(0)

    override fun findCard(timeoutMs: Int): CardHandle? {
        detectCalls++
        calls += "findCard"
        return if (failRead) null else CardHandle(uid = UID, tech = CardTech.MIFARE_CLASSIC)
    }

    override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
        authenticateCalls++
        calls += "authenticate($sector)"
        return true
    }

    override fun readBlock(handle: CardHandle, block: Int): ByteArray {
        readCalls++
        calls += "readBlock($block)"
        return stored.toRaw()
    }

    override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
        writeCalls++
        calls += "writeBlock($block)"
        if (failWrite) return false
        stored = ValueBlock().parse(data)
        return true
    }

    override fun isPresent(handle: CardHandle): Boolean = true

    companion object {
        /** ⭐ UID 7 byte ⇒ `uidHex()` = `4B0502B9112233` (uppercase). */
        val UID = byteArrayOf(
            0x4B.toByte(), 0x05.toByte(), 0x02.toByte(), 0xB9.toByte(),
            0x11.toByte(), 0x22.toByte(), 0x33.toByte(),
        )
    }
}
