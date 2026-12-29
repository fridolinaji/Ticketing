package id.mdd.ticketing.bridge.card

import id.mdd.ticketing.cardreadervendor.MddNativeEngine
import id.mdd.ticketing.cardreadervendor.NativeCardEngine
import id.mdd.ticketing.cardreadervendor.VendorCardSession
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
 * Test jalur native top up pada CardService.
 *
 * Native sungguhan tidak pernah dipanggil di JVM test - dipakai fake
 * NativeCardEngine yang mencatat seluruh interaksi.
 *
 * Yang dikunci test ini:
 *  1. nativeEngine = null => jalur DECARD lama tetap hidup.
 *  2. openVendorSession gagal => CardException + tidak ada write.
 *  3. Native sukses => saldo hasil native dikembalikan.
 *  4. Mismatch saldo (saldo native != before + amount) => CardException.
 *  5. Session id native = unix detik (bukan milidetik).
 *  6. releaseCard() selalu dipanggil setelah operasi native.
 */
class CardServiceNativeTopUpTest {

    /** Reader palsu - mencatat penulisan value block. */
    private class FakeReader(
        private val uid: ByteArray = ByteArray(7) { 0x11 },
    ) : CardReader {
        private val blocks = mutableMapOf<Int, ByteArray>()

        var writeCount: Int = 0
            private set

        fun seedBlock(block: Int, raw: ByteArray) {
            blocks[block] = raw.copyOf()
        }

        override fun findCard(timeoutMs: Int): CardHandle? =
            CardHandle(uid, CardTech.MIFARE_CLASSIC)

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean = true

        override fun readBlock(handle: CardHandle, block: Int): ByteArray =
            blocks[block]?.copyOf() ?: throw CardException.readFailed("blok $block kosong")

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            writeCount++
            blocks[block] = data.copyOf()
            return true
        }

        override fun isPresent(handle: CardHandle): Boolean = true
    }

    /** Engine native palsu - mencatat seluruh interaksi native. */
    private class FakeNativeEngine(
        private val openOk: Boolean = true,
        private val openError: String? = "sesi vendor gagal",
        private val outcome: MddNativeEngine.TopUpOutcome? = null,
    ) : NativeCardEngine {

        var openCalls: Int = 0
            private set
        var topUpCalls: Int = 0
            private set
        var deductCalls: Int = 0
            private set
        var releaseCalls: Int = 0
            private set

        var lastPayload: String? = null
            private set
        var lastSessionId: Int? = null
            private set
        var lastAmount: Int? = null
            private set
        var lastBefore: Int? = null
            private set

        override fun <T> withExclusiveAccess(block: () -> T): T = block()

        override fun openVendorSession(payload: String): VendorCardSession.Result {
            openCalls++
            lastPayload = payload
            return VendorCardSession.Result(ok = openOk, cardKey = null, error = openError)
        }

        override fun topUpWithOutcome(
            sessionId: Int,
            amount: Int,
            before: Int?,
        ): MddNativeEngine.TopUpOutcome {
            topUpCalls++
            lastSessionId = sessionId
            lastAmount = amount
            lastBefore = before
            return outcome ?: MddNativeEngine.TopUpOutcome(
                ok = true,
                balance = (before ?: 0) + amount,
                report = "RPT",
                errorCode = 0,
                error = null,
            )
        }

        override fun deductWithOutcome(
            sessionId: Int,
            amount: Int,
            before: Int?,
        ): MddNativeEngine.TopUpOutcome {
            deductCalls++
            lastSessionId = sessionId
            lastAmount = amount
            lastBefore = before
            return outcome ?: MddNativeEngine.TopUpOutcome(
                ok = true,
                balance = (before ?: 0) - amount,
                report = "RPT",
                errorCode = 0,
                error = null,
            )
        }

        override fun releaseCard() {
            releaseCalls++
        }
    }

    private fun readerWithBalance(balance: Int, counter: Int = 1): FakeReader {
        val reader = FakeReader()
        val block = MifareLayout.MAIN_VALUE_BLOCK
        val valueBlock = ValueBlock(balance = balance, atc = 1, counter = counter)
        reader.seedBlock(block, ValueBlockCrc.withMac(valueBlock.toRaw(), block))
        return reader
    }

    private fun service(
        reader: FakeReader,
        native: FakeNativeEngine?,
        payload: String? = if (native == null) null else "PAYLOAD-VENUE",
    ): CardService = CardService(
        reader = reader,
        keys = CardKeys(),
        nativeEngine = native,
        nativePayloadProvider = { payload },
    )

    // -- 1. Fallback DECARD tetap hidup --

    @Test
    fun `tanpa engine native jalur lama decard tetap dipakai`() {
        val reader = readerWithBalance(balance = 10_000)
        val service = service(reader, native = null)

        val result = service.topUp(25_000)

        assertEquals(35_000, result.balance)
        assertTrue("jalur DECARD harus menulis value block", reader.writeCount >= 1)
    }

    @Test
    fun `engine native tanpa payload jatuh ke jalur decard`() {
        val reader = readerWithBalance(balance = 10_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native, payload = null)

        val result = service.topUp(25_000)

        assertEquals(35_000, result.balance)
        assertEquals("native tidak boleh dipanggil tanpa payload", 0, native.openCalls)
        assertEquals(0, native.topUpCalls)
        assertTrue(reader.writeCount >= 1)
    }

    // -- 2. Sesi vendor gagal --

    @Test
    fun `sesi vendor gagal dilempar dan tidak ada write`() {
        val reader = readerWithBalance(balance = 10_000)
        val native = FakeNativeEngine(openOk = false)
        val service = service(reader, native = native)

        val error = assertThrows(CardException::class.java) {
            service.topUp(25_000)
        }

        assertEquals(CardException.MIFARE_WRITE, error.ticketingCode)
        assertEquals("top up native tidak boleh jalan", 0, native.topUpCalls)
        assertEquals("tidak boleh ada penulisan kartu", 0, reader.writeCount)
        assertTrue("kartu harus dilepas", native.releaseCalls >= 1)
    }

    // -- 3. Native sukses --

    @Test
    fun `native sukses mengembalikan saldo hasil native`() {
        val reader = readerWithBalance(balance = 10_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native)

        val result = service.topUp(25_000)

        assertEquals(35_000, result.balance)
        assertEquals("11111111111111", result.uidHex)
        assertEquals("sesi vendor harus dibuka tepat sekali", 1, native.openCalls)
        assertEquals(1, native.topUpCalls)
        assertEquals(25_000, native.lastAmount)
        assertEquals(10_000, native.lastBefore)
        assertEquals("PAYLOAD-VENUE", native.lastPayload)
    }

    // -- 4. Mismatch saldo --

    @Test
    fun `mismatch saldo native ditolak`() {
        val reader = readerWithBalance(balance = 10_000)
        val native = FakeNativeEngine(
            outcome = MddNativeEngine.TopUpOutcome(
                ok = true,
                balance = 99_999,
                report = "RPT",
                errorCode = 0,
                error = null,
            ),
        )
        val service = service(reader, native = native)

        val error = assertThrows(CardException::class.java) {
            service.topUp(25_000)
        }

        assertEquals(CardException.MIFARE_WRITE, error.ticketingCode)
    }

    @Test
    fun `native gagal dilempar`() {
        val reader = readerWithBalance(balance = 10_000)
        val native = FakeNativeEngine(
            outcome = MddNativeEngine.TopUpOutcome(
                ok = false,
                balance = null,
                report = null,
                errorCode = 0x9001,
                error = "0x9001",
            ),
        )
        val service = service(reader, native = native)

        val error = assertThrows(CardException::class.java) {
            service.topUp(25_000)
        }

        assertEquals(CardException.MIFARE_WRITE, error.ticketingCode)
    }

    // -- 5. Session id unix detik --

    @Test
    fun `session id native memakai unix detik bukan milidetik`() {
        val reader = readerWithBalance(balance = 10_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native)

        service.topUp(1_000)

        val nowSeconds = System.currentTimeMillis() / 1000L
        val sessionId = native.lastSessionId!!.toLong()

        assertTrue(
            "session id harus unix detik (sekitar $nowSeconds), dapat: $sessionId",
            sessionId >= nowSeconds - 2 && sessionId <= nowSeconds + 2,
        )
        assertTrue(
            "session id tidak boleh milidetik",
            sessionId < 100_000_000_000L,
        )
    }

    @Test
    fun `session id service juga unix detik`() {
        val service = service(readerWithBalance(balance = 10_000), native = null)

        val nowSeconds = System.currentTimeMillis() / 1000L
        val sessionId = service.nativeSessionId().toLong()

        assertTrue(
            "session id harus unix detik (sekitar $nowSeconds), dapat: $sessionId",
            sessionId >= nowSeconds - 2 && sessionId <= nowSeconds + 2,
        )
    }

    // -- 6. Kartu dilepas setelah operasi native --

    @Test
    fun `kartu dilepas setelah top up native`() {
        val reader = readerWithBalance(balance = 10_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native)

        service.topUp(25_000)

        assertEquals("kartu harus dilepas tepat satu kali", 1, native.releaseCalls)
    }
}
