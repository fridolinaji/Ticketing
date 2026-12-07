package id.mdd.ticketing.shared.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ Uji logika kartu (F6.1) — seluruhnya tanpa perangkat, memakai
 * [FakeCardReader].
 *
 * Yang diuji:
 *  1. Autentikasi sektor yang benar (sector 3 untuk blok 12)
 *  2. Validasi MAC saat baca → kode error **4135** (sama seperti native vendor)
 *  3. Top-up: saldo naik + counter naik + MAC ditulis ulang
 *  4. Deduct: saldo turun + error **4099** (`ERROR_INSUFFICIENT_FUND`, kode vendor) bila saldo kurang
 *  5. Read-after-write: saldo diverifikasi setelah tulis
 */
class MifareCardSessionTest {

    private fun session(reader: FakeCardReader) =
        MifareCardSession(reader, CardKeys())

    // ── ⭐⭐⭐ REGRESI: rangkaian kartu harus ATOMIK ────────────────────
    //
    // ⛔ BUG LAPANGAN (4 Des 2026): "klik registrasi → notif gagal", lalu
    //    "reader tidak mau membaca kartu lagi".
    //
    // ⛔ Akar: poller memindai kartu tiap ±400 ms. Bila `findCard` →
    //    `authenticate` → `readBlock` bukan SATU bagian atomik, poller bisa
    //    menyela di tengah ⇒ `dc_reset()` melepas kartu yang sedang
    //    diautentikasi ⇒ auth/read gagal DAN kartu tertinggal *selected*
    //    ⇒ anti-collision berikutnya selalu `1003` ⇒ reader macet.
    //
    // ✅ Perbaikan: `CardReader.withExclusiveAccess` membungkus seluruh
    //    rangkaian.
    //
    // ⭐ Test ini membuktikan `findCard` dijalankan DI DALAM scope eksklusif
    //    (bukan di luar/di sela).

    @Test
    fun `read balance - seluruh rangkaian kartu jalan dalam satu scope eksklusif`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 75000, counter = 1)

        val result = session(reader).readBalance()

        assertEquals(75000, result.balance)
        assertTrue(
            "⭐⭐⭐ findCard WAJIB jalan di dalam scope eksklusif",
            reader.findCardInsideExclusive,
        )
        assertTrue(
            "⭐⭐⭐ scope eksklusif WAJIB dipakai",
            reader.exclusiveCallCount >= 1,
        )
    }

    @Test
    fun `top up - seluruh rangkaian baca tulis jalan dalam satu scope eksklusif`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 20_000, counter = 0)

        val result = session(reader).topUp(amount = 30_000)

        assertEquals(50_000, result.balance)
        assertTrue(
            "⭐⭐⭐ findCard WAJIB jalan di dalam scope eksklusif",
            reader.findCardInsideExclusive,
        )
    }

    // ── baca ─────────────────────────────────────────────────────────────
    @Test
    fun `read balance authenticates sector three and returns value`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 75000, counter = 2)

        val result = session(reader).readBalance()

        assertEquals(75000, result.balance)
        assertEquals(2, result.counter)
        assertEquals("blok 12 berada di sector 3", listOf(3), reader.authenticatedSectors)
    }

    @Test
    fun `read balance rejects card with broken mac using code 4135`() {
        val reader = FakeCardReader()
        // ⭐ MAC rusak → harus ditolak dengan kode 4135 (sama seperti native).
        val broken = ByteArray(16)
        broken[0] = 0x40
        reader.seedRaw(MifareLayout.MAIN_VALUE_BLOCK, broken)

        val ex = runCatching { session(reader).readBalance() }.exceptionOrNull()

        assertTrue("harus lempar CardException", ex is CardException)
        assertEquals(CardException.CRC_ERROR, (ex as CardException).ticketingCode)
    }

    @Test
    fun `read balance reports card not found`() {
        val reader = FakeCardReader()
        reader.cardAbsent = true

        val ex = runCatching { session(reader).readBalance() }.exceptionOrNull()

        assertTrue(ex is CardException)
        assertEquals(CardException.CARD_NOT_FOUND, (ex as CardException).ticketingCode)
    }

    @Test
    fun `read balance reports auth failure with code 20481`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, 1000)
        reader.authAlwaysFails = true

        val ex = runCatching { session(reader).readBalance() }.exceptionOrNull()

        assertTrue(ex is CardException)
        assertEquals(CardException.MIFARE_AUTH, (ex as CardException).ticketingCode)
    }

    @Test
    fun `read balance rejects non mifare classic card`() {
        val reader = FakeCardReader(tech = CardTech.DESFIRE)
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, 1000)

        val ex = runCatching { session(reader).readBalance() }.exceptionOrNull()

        assertTrue(ex is CardException)
        assertEquals(CardException.WRONG_CARD_TYPE, (ex as CardException).ticketingCode)
    }

    // ── top up ───────────────────────────────────────────────────────────
    @Test
    fun `top up increases balance increments counter and rewrites mac`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 10000, counter = 1)

        val result = session(reader).topUp(50000)

        assertEquals(60000, result.balance)
        assertEquals("counter harus naik satu", 2, result.counter)
        assertEquals(1, reader.writeCount)

        // ⭐ state di kartu harus benar-benar tersimpan & MAC valid
        val onCard = reader.currentValueBlock()
        assertEquals(60000, onCard.balance)
        assertEquals(2, onCard.counter)
        assertTrue(ValueBlockCrc.verify(reader.currentValueBlock().toRaw()))
    }

    @Test
    fun `top up wraps counter from max back to min`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 0, counter = 5)

        val result = session(reader).topUp(1000)

        assertEquals(1000, result.balance)
        assertEquals("counter wrap 5 -> 0", 0, result.counter)
    }

    @Test
    fun `top up treats counter ff as unset and starts from min`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 0, counter = 0xFF)

        val result = session(reader).topUp(1000)

        assertEquals("counter 0xFF -> nilai minimum", 0, result.counter)
        assertEquals(1000, result.balance)
    }

    // ── deduct ───────────────────────────────────────────────────────────
    @Test
    fun `deduct decreases balance and increments counter`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 3)

        val result = session(reader).deduct(30000)

        assertEquals(70000, result.balance)
        assertEquals(4, result.counter)
        assertEquals(70000, reader.currentValueBlock().balance)
    }

    @Test
    fun `deduct beyond balance fails with code 4099 and keeps balance`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 10000, counter = 1)

        val ex = runCatching { session(reader).deduct(50000) }.exceptionOrNull()

        assertTrue(ex is CardException)
        assertEquals(CardException.INSUFFICIENT_FUND, (ex as CardException).ticketingCode)
        assertEquals("saldo tidak boleh berubah", 10000, reader.currentValueBlock().balance)
        assertEquals("tidak boleh ada penulisan", 0, reader.writeCount)
    }

    // ── write robustness ─────────────────────────────────────────────────
    @Test
    fun `write failure surfaces error 20486`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 0, counter = 0)
        reader.failWriteBlocks = setOf(MifareLayout.MAIN_VALUE_BLOCK)

        val ex = runCatching { session(reader).topUp(1000) }.exceptionOrNull()

        assertTrue(ex is CardException)
        assertEquals(CardException.MIFARE_WRITE, (ex as CardException).ticketingCode)
    }

    @Test
    fun `read after write verifies the balance actually stored`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 0, counter = 0)

        // ⽇ reader "menggagal" menulis (tidak mengubah apa-apa) -> read-after-write
        //   harus mendeteksi saldo tidak sesuai.
        val sneaky = object : CardReader by reader {
            override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean = true
        }

        val ex = runCatching {
            MifareCardSession(sneaky, CardKeys()).topUp(5000)
        }.exceptionOrNull()

        assertNotNull("harus terdeteksi saat read-after-write", ex)
        assertTrue(ex is CardException)
        assertEquals(CardException.MIFARE_WRITE, (ex as CardException).ticketingCode)
    }

    // ── ⭐⭐⭐ REGRESI: auth WAJIB diulang setiap kartu di-select ulang ──
    //
    // ⛔ BUG LAPANGAN (D2 Mini, 7 Des 2026): top-up gagal padahal registrasi
    //    kartu BERHASIL. `findCard()` (re-select / anti-collision) me-reset
    //    state autentikasi di reader (vendor `dc_halt`/`dc_reset` saat
    //    recovery), TAPI cache `authenticatedSector` di lapisan Kotlin tidak
    //    pernah di-reset ⇒ `authenticateSector()` cache-hit ⇒ auth DILEWATI
    //    ⇒ `dc_read_hex` tanpa auth ⇒ status `FFFF` ⇒ top-up gagal.
    //
    // ✅ Perbaikan: **setiap `findCard` = kartu baru ter-select = auth diulang.**

    @Test
    fun `authentication happens again after the card is selected again`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 1000, counter = 0)

        val calls = mutableListOf<String>()
        val recording = recordingReader(reader, calls)

        val s = MifareCardSession(recording, CardKeys())
        s.readBalance()
        s.readBalance()

        assertEquals(
            "⭐⭐⭐ setiap findCard = kartu ter-select ulang ⇒ auth WAJIB diulang",
            listOf("find", "auth3", "find", "auth3"),
            calls,
        )
    }

    @Test
    fun `detect card invalidates the cached authentication`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 1000, counter = 0)

        val calls = mutableListOf<String>()
        val recording = recordingReader(reader, calls)

        val s = MifareCardSession(recording, CardKeys())
        s.readBalance()
        s.detectCard()
        s.readBalance()

        assertEquals(
            "⭐⭐⭐ detectCard = select ulang ⇒ cache auth WAJIB di-invalidasi",
            listOf("find", "auth3", "find", "find", "auth3"),
            calls,
        )
    }

    @Test
    fun `top up authenticates again after another flow already authenticated the card`() {
        // ⭐ REGRESI BUG D2 MINI (7 Des 2026): registrasi/aktivasi kartu
        //   (auth sektor 3 sukses) → top-up. `findCard` me-reset state auth
        //   di reader ⇒ auth WAJIB diulang, tidak boleh rely on cache.
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 10000, counter = 0)

        val calls = mutableListOf<String>()
        val recording = recordingReader(reader, calls)

        val s = MifareCardSession(recording, CardKeys())
        s.readBalance()               // "aktivasi" → find + auth
        val result = s.topUp(5000)    // top-up → find + auth (ULANG) + tulis + auth

        assertEquals(15000, result.balance)
        assertEquals(
            "⭐⭐⭐ top-up WAJIB mengulang auth setelah kartu di-select ulang",
            listOf("find", "auth3", "find", "auth3", "write", "auth3"),
            calls,
        )
    }

    /**
     * ⭐ Reader perekam urutan panggilan (`find` / `auth<sector>` / `write`)
     * — dipakai untuk membuktikan auth tidak pernah dilewati.
     */
    private fun recordingReader(
        reader: FakeCardReader,
        calls: MutableList<String>,
    ): CardReader = object : CardReader by reader {
        override fun findCard(timeoutMs: Int): CardHandle? {
            calls += "find"
            return reader.findCard(timeoutMs)
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
            calls += "auth$sector"
            return reader.authenticate(handle, sector, key)
        }

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            calls += "write"
            return reader.writeBlock(handle, block, data)
        }
    }

    @Test
    fun `custom sector key is used for authentication`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 1000, counter = 0)

        val customKey = ByteArray(6) { 0x12 }
        val s = MifareCardSession(reader, CardKeys(sectorKeys = mapOf(3 to customKey)))
        s.readBalance()

        assertTrue(reader.usedKeys.first().contentEquals(customKey))
    }
}
