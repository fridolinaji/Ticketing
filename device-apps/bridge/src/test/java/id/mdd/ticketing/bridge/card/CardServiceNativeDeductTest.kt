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
 * ⭐⭐⭐ TEST JALUR NATIVE DEDUCT (Fase 2 — fungsi deduct gate).
 *
 * ⭐ Latar belakang (fakta terverifikasi):
 * - `dc_write_hex` (jalur DECARD) **terbukti GAGAL `FFFF` di SEMUA kartu** —
 *   termasuk kartu venue yang top-up native-nya **berhasil** (`0x9000`).
 * - Jadi jalur DECARD untuk deduct **tidak pernah benar-benar memotong**.
 * - Jalur native yang terbukti berhasil = `mddTicketingBalanceTopupJNI`
 *   (top-up). Padanannya untuk potong = `mddTicketingDeductJNI`.
 *
 * ⭐ Vendor (`MifareTicketingV2.deductBalanceCardTask`) **tidak** memverifikasi
 *   saldo — dia cuma menulis `lastCard.setBalance(iArr2[0])` (= saldo
 *   **sesudah** potong). Jadi **kita** yang wajib fail-closed:
 *   `saldo_sebelum - amount == saldo_sesudah`.
 *
 * ⭐ Yang dikunci test ini:
 *  1. Native deduct dipanggil dengan `amount` benar.
 *  2. Saldo sesudah == saldo sebelum - amount ⇒ sukses.
 *  3. Mismatch saldo ⇒ `CardException` (tidak boleh lolos).
 *  4. UID tidak cocok ⇒ **ditolak sebelum** native deduct dipanggil.
 *  5. Native gagal (`ok=false`) ⇒ `CardException`.
 *  6. Tanpa engine native / tanpa payload ⇒ fallback DECARD (tidak crash).
 */
class CardServiceNativeDeductTest {

    /** Reader palsu — mencatat penulisan value block (jalur DECARD). */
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

    /** Engine native palsu — mencatat seluruh interaksi native. */
    private class FakeNativeEngine(
        private val openOk: Boolean = true,
        private val openError: String? = "sesi vendor gagal",
        private val outcome: MddNativeEngine.TopUpOutcome? = null,
    ) : NativeCardEngine {

        var openCalls: Int = 0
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
        ): MddNativeEngine.TopUpOutcome =
            MddNativeEngine.TopUpOutcome(
                ok = true,
                balance = (before ?: 0) + amount,
                report = "RPT",
                errorCode = 0,
                error = null,
            )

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

    // -- 1. Native deduct dipanggil dengan amount benar --

    @Test
    fun `native deduct dipanggil dengan amount dan saldo sebelum benar`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native)

        val result = service.deduct(25_000)

        assertEquals(1, native.deductCalls)
        assertEquals(25_000, native.lastAmount)
        assertEquals("saldo sebelum harus diteruskan", 50_000, native.lastBefore)
        assertEquals("sesi vendor harus dibuka tepat sekali", 1, native.openCalls)
        assertEquals("PAYLOAD-VENUE", native.lastPayload)
        assertEquals("saldo hasil harus dikembalikan", 25_000, result.balance)
        assertEquals("11111111111111", result.uidHex)
    }

    // -- 2. Saldo sesudah = saldo sebelum - amount --

    @Test
    fun `saldo sesudah sama dengan saldo sebelum dikurangi amount`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine(
            outcome = MddNativeEngine.TopUpOutcome(
                ok = true,
                balance = 25_000,
                report = "RPT",
                errorCode = 0,
                error = null,
            ),
        )
        val service = service(reader, native = native)

        val result = service.deduct(25_000)

        assertEquals(25_000, result.balance)
    }

    // -- 3. Mismatch saldo ⇒ DITOLAK (fail-closed) --

    @Test
    fun `mismatch saldo setelah deduct native ditolak`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine(
            outcome = MddNativeEngine.TopUpOutcome(
                ok = true,
                balance = 50_000, // ⚠️ saldo TIDAK berkurang ⇒ tidak boleh lolos
                report = "RPT",
                errorCode = 0,
                error = null,
            ),
        )
        val service = service(reader, native = native)

        val error = assertThrows(CardException::class.java) {
            service.deduct(25_000)
        }

        assertEquals(CardException.MIFARE_WRITE, error.ticketingCode)
    }

    @Test
    fun `saldo sesudah lebih besar dari seharusnya juga ditolak`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine(
            outcome = MddNativeEngine.TopUpOutcome(
                ok = true,
                balance = 80_000, // ⚠️ saldo NAIK padahal potong 25.000
                report = "RPT",
                errorCode = 0,
                error = null,
            ),
        )
        val service = service(reader, native = native)

        val error = assertThrows(CardException::class.java) {
            service.deduct(25_000)
        }

        assertEquals(CardException.MIFARE_WRITE, error.ticketingCode)
    }

    // -- 4. UID tidak cocok ⇒ DITOLAK SEBELUM native deduct --

    @Test
    fun `uid tidak cocok ditolak sebelum native deduct dipanggil`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native)

        val error = assertThrows(CardException::class.java) {
            service.deduct(25_000, expectedUidHex = "AABBCCDDEEFF")
        }

        assertEquals(CardException.WRONG_CARD_TYPE, error.ticketingCode)
        assertEquals("native deduct TIDAK boleh dipanggil", 0, native.deductCalls)
        assertEquals("sesi vendor TIDAK boleh dibuka", 0, native.openCalls)
    }

    // -- 5. Native gagal ⇒ CardException --

    @Test
    fun `native deduct gagal dilempar`() {
        val reader = readerWithBalance(balance = 50_000)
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
            service.deduct(25_000)
        }

        assertEquals(CardException.MIFARE_WRITE, error.ticketingCode)
        assertTrue("kartu harus dilepas", native.releaseCalls >= 1)
    }

    @Test
    fun `sesi vendor gagal dilempar dan native deduct tidak jalan`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine(openOk = false)
        val service = service(reader, native = native)

        val error = assertThrows(CardException::class.java) {
            service.deduct(25_000)
        }

        assertEquals(CardException.MIFARE_WRITE, error.ticketingCode)
        assertEquals("native deduct tidak boleh jalan", 0, native.deductCalls)
        assertTrue("kartu harus dilepas", native.releaseCalls >= 1)
    }

    // -- 6. Fallback DECARD tetap hidup --

    @Test
    fun `tanpa engine native jatuh ke jalur decard`() {
        val reader = readerWithBalance(balance = 50_000)
        val service = service(reader, native = null)

        val result = service.deduct(25_000)

        assertEquals(25_000, result.balance)
        assertTrue("jalur DECARD harus menulis value block", reader.writeCount >= 1)
    }

    @Test
    fun `engine native tanpa payload jatuh ke jalur decard`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native, payload = null)

        val result = service.deduct(25_000)

        assertEquals(25_000, result.balance)
        assertEquals("native tidak boleh dipanggil tanpa payload", 0, native.openCalls)
        assertEquals(0, native.deductCalls)
        assertTrue(reader.writeCount >= 1)
    }

    // -- 7. Nominal tidak valid --

    @Test
    fun `nominal nol ditolak`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native)

        assertThrows(IllegalArgumentException::class.java) {
            service.deduct(0)
        }

        assertEquals("native deduct tidak boleh jalan", 0, native.deductCalls)
    }

    // -- 8. Kartu dilepas setelah operasi native --

    @Test
    fun `kartu dilepas setelah deduct native`() {
        val reader = readerWithBalance(balance = 50_000)
        val native = FakeNativeEngine()
        val service = service(reader, native = native)

        service.deduct(25_000)

        assertEquals("kartu harus dilepas tepat satu kali", 1, native.releaseCalls)
    }
}
