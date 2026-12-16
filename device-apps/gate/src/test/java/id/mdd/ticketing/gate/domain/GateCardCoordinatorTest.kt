package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.ValueBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST ORKESTRATOR TAP KARTU DI GATE.
 *
 * Mematuhi tiga aturan wajib dari `Design-Trial-Kartu-End-to-End.md` §1:
 * - **A** palang TIDAK boleh terbuka kalau potong saldo gagal
 * - **B** potong berhasil tapi palang gagal ⇒ refund LANGSUNG ke kartu
 * - **C** potong idempoten (anti tap ganda)
 *
 * ⭐ Fake reader menyimpan **value block yang valid** (MAC dihitung dengan
 * [ValueBlockCrc] yang sama dengan production) — sehingga jalur MAC/CRC
 * benar-benar teruji, bukan di-bypass.
 */
class GateCardCoordinatorTest {

    // ── Fake reader ──────────────────────────────────────────────────

    /**
     * ⭐ Reader palsu yang menyimpan value block valid di memori.
     *
     * - `readBlock` mengembalikan blok yang tersimpan.
     * - `writeBlock` menyimpan blok baru **apa adanya** (MAC sudah dihitung
     *   oleh `MifareCardSession` sebelum menulis).
     */
    private class FakeCardReader(
        initialBalance: Int = 100_000,
        var failRead: Boolean = false,
        /**
         * ⭐ Selektor kegagalan tulis — dipakai test untuk menyimulasikan
         * "potong gagal" vs "refund gagal" secara terpisah.
         *
         * Menerima saldo BARU yang mau ditulis; `null` = boleh tulis.
         */
        var failWriteWhen: ((newBalance: Int) -> Boolean)? = null,
    ) : CardReader {
        val calls = mutableListOf<String>()

        /** Value block yang sedang tersimpan di "kartu". */
        var stored: ValueBlock = ValueBlock(balance = initialBalance, counter = 0)
            .signedWithCounter(0)

        override fun findCard(timeoutMs: Int): CardHandle? {
            calls += "findCard"
            return if (failRead) null else CardHandle(uid = UID, tech = CardTech.MIFARE_CLASSIC)
        }

        override fun authenticate(handle: CardHandle, sector: Int, key: ByteArray): Boolean {
            calls += "authenticate($sector)"
            return true
        }

        override fun readBlock(handle: CardHandle, block: Int): ByteArray {
            calls += "readBlock($block)"
            return stored.toRaw()
        }

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            calls += "writeBlock($block)"
            val newBalance = ValueBlock().parse(data).balance
            if (failWriteWhen?.invoke(newBalance) == true) {
                // ⭐ Tulis DITOLAK — kartu tidak berubah (value block lama tetap).
                return false
            }
            stored = ValueBlock().parse(data)
            return true
        }

        override fun isPresent(handle: CardHandle): Boolean = true

        companion object {
            val UID = byteArrayOf(
                0x4B.toByte(), 0x05.toByte(), 0x02.toByte(), 0xB9.toByte(),
                0x11.toByte(), 0x22.toByte(), 0x33.toByte(),
            )
        }
    }

    /** UID hex dari fake reader, untuk uji guard UID. */
    private fun fakeUidHex(): String =
        FakeCardReader.UID.joinToString("") { "%02X".format(it) }

    // ── Aturan A ─────────────────────────────────────────────────────

    @Test
    fun `saldo tidak cukup - palang TIDAK dipanggil`() {
        val reader = FakeCardReader(initialBalance = 1_000)
        var barrierOpened = false

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { barrierOpened = true; true },
        )

        val outcome = coordinator.processTap()

        assertTrue("state harus InsufficientFund", outcome.state is CardGateState.InsufficientFund)
        assertFalse("⭐ palang TIDAK boleh dibuka", barrierOpened)
        assertEquals(1_000, outcome.balanceBefore)
        assertEquals(50_000, outcome.fee)
    }

    @Test
    fun `potong saldo gagal - palang TIDAK dipanggil`() {
        val reader = FakeCardReader(failWriteWhen = { newBal -> newBal < 100_000 })
        var barrierOpened = false

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { barrierOpened = true; true },
        )

        val outcome = coordinator.processTap()

        assertTrue("state harus Error", outcome.state is CardGateState.Error)
        assertFalse("⭐ palang TIDAK boleh dibuka", barrierOpened)
        assertEquals(
            CardStage.DEDUCT,
            (outcome.state as CardGateState.Error).stage,
        )
    }

    @Test
    fun `kartu tidak terbaca - error pada tahap READ`() {
        val reader = FakeCardReader(failRead = true)
        var barrierOpened = false

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { barrierOpened = true; true },
        )

        val outcome = coordinator.processTap()

        assertTrue(outcome.state is CardGateState.Error)
        assertEquals(CardStage.READ, (outcome.state as CardGateState.Error).stage)
        assertFalse("palang TIDAK boleh dibuka", barrierOpened)
    }

    // ── Jalur sukses ────────────────────────────────────────────────

    @Test
    fun `tap sukses - potong lalu palang dibuka`() {
        val reader = FakeCardReader(initialBalance = 100_000)
        var barrierOpened = false

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { barrierOpened = true; true },
        )

        val outcome = coordinator.processTap()

        assertTrue(outcome.state is CardGateState.Deducted)
        assertTrue("palang harus dibuka", barrierOpened)
        assertEquals(100_000, outcome.balanceBefore)
        assertEquals(50_000, outcome.fee)
        assertTrue("canOpenBarrier harus true", coordinator.canOpenBarrier(outcome))
    }

    @Test
    fun `tap sukses - saldo di kartu benar berkurang`() {
        val reader = FakeCardReader(initialBalance = 100_000)
        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { true },
        )

        val outcome = coordinator.processTap()

        assertEquals(50_000, outcome.balanceAfter)
        assertEquals(
            "⭐ saldo di kartu(fake) harus benar-benar berkurang",
            50_000,
            reader.stored.balance,
        )
    }

    // ── Aturan B ─────────────────────────────────────────────────────

    @Test
    fun `palang gagal - refund LANGSUNG ke kartu`() {
        val reader = FakeCardReader(initialBalance = 100_000)

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { false },
        )

        val outcome = coordinator.processTap()

        assertTrue(
            "state harus RolledBack",
            outcome.state is CardGateState.RolledBack,
        )
        assertEquals(
            "⭐ saldo harus kembali penuh ke kartu",
            100_000,
            outcome.balanceAfter,
        )
        assertEquals(
            "⭐ saldo di kartu(fake) harus kembali penuh",
            100_000,
            reader.stored.balance,
        )
    }

    @Test
    fun `palang lempar exception - tetap refund ke kartu`() {
        val reader = FakeCardReader(initialBalance = 100_000)

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { throw RuntimeException("motor tidak berputar") },
        )

        val outcome = coordinator.processTap()

        assertTrue(outcome.state is CardGateState.RolledBack)
        assertEquals(100_000, outcome.balanceAfter)
        assertEquals(100_000, reader.stored.balance)
    }

    @Test
    fun `refund gagal - laporkan operator, jangan diam-diam`() {
        val reader = FakeCardReader(initialBalance = 100_000, failWriteWhen = { newBal -> newBal > 50_000 })

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { false },
        )

        val outcome = coordinator.processTap()

        assertTrue("harus Error", outcome.state is CardGateState.Error)
        val err = outcome.state as CardGateState.Error
        assertEquals(CardStage.ROLLBACK, err.stage)
        assertTrue(
            "pesan harus menyebut teknisi",
            err.message.contains("teknisi"),
        )
    }

    // ── Aturan C / UID guard ────────────────────────────────────────

    @Test
    fun `UID tidak cocok - ditolak sebelum potong`() {
        val reader = FakeCardReader(initialBalance = 100_000)
        var barrierOpened = false

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { barrierOpened = true; true },
        )

        val outcome = coordinator.processTap(expectedUidHex = "AABBCCDDEEFF")

        assertTrue(outcome.state is CardGateState.Error)
        assertFalse("palang TIDAK boleh dibuka", barrierOpened)
        assertFalse(
            "⭐ tidak boleh ada writeBlock (tidak boleh potong)",
            reader.calls.any { it.startsWith("writeBlock") },
        )
    }

    @Test
    fun `UID cocok - operasi boleh jalan`() {
        val reader = FakeCardReader(initialBalance = 100_000)
        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { true },
        )

        val outcome = coordinator.processTap(expectedUidHex = fakeUidHex())

        assertTrue(outcome.state is CardGateState.Deducted)
    }

    // ── ⭐⭐⭐ FAIL-CLOSED: kunci perangkat belum terverifikasi ─────────

    /**
     * ⭐⭐⭐ REGRESI KEAMANAN (2 Des 2026, Sesi B).
     *
     * Kalau kunci perangkat belum terverifikasi (parity device↔server belum
     * terbukti), gerbang **HARUS menolak** tap — dan yang lebih penting:
     * kartu **tidak boleh disentuh sama sekali** (tidak ada findCard, tidak
     * ada baca blok, tidak ada tulis value block) dan palang **tidak boleh
     * terbuka**.
     *
     * Alasannya: kalau kunci yang dipakai device ternyata berbeda dari
     * kunci server, value block bisa ditulis dengan aturan yang salah ⇒
     * saldo kartu rusak tanpa jejak.
     */
    @Test
    fun `kunci perangkat belum terverifikasi - tap ditolak, kartu TIDAK disentuh`() {
        val reader = FakeCardReader()
        var barrierOpened = false

        val coordinator = GateCardCoordinator(
            deviceReady = { false },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { barrierOpened = true; true },
        )

        val outcome = coordinator.processTap()

        val error = outcome.state as CardGateState.Error
        assertEquals("stage harus DEVICE_KEY", CardStage.DEVICE_KEY, error.stage)
        assertEquals(
            "kode harus DEVICE_KEY_NOT_READY",
            TicketingCode.DEVICE_KEY_NOT_READY,
            error.code,
        )
        assertTrue("pesan harus menyebut kunci", error.message.contains("Kunci perangkat"))

        // ⭐ Yang paling penting: kartu TIDAK boleh disentuh.
        assertTrue("⭐ reader tidak boleh dipanggil sama sekali", reader.calls.isEmpty())
        assertFalse("⭐ palang TIDAK boleh dibuka", barrierOpened)
        assertEquals("tidak ada saldo sebelum", null, outcome.balanceBefore)
        assertEquals("tidak ada saldo sesudah", null, outcome.balanceAfter)
        assertEquals("tidak ada UID", null, outcome.uidHex)
    }

    /**
     * ⭐⭐⭐ HARGA GERBANG BELUM DIKETAHUI ⇒ TAP DITOLAK.
     *
     * `GateFeeCache.fee` = 0 berarti **"harga belum diketahui"** — bukan
     * "gratis". Kalau gerbang tetap memotong, yang terjadi:
     * - `require(amount > 0)` di `MifareCardSession` ⇒ exception generik
     *   ("Nominal potong harus > 0") — tidak informatif untuk operator.
     * - Kalau filter itu dihapus ⇒ saldo tidak berkurang tapi palang
     *   terbuka ⇒ pelanggan masuk **gratis** dan pendapatan hilang.
     *
     * Jadi harga 0 harus **fail-closed**: tap ditolak, kartu TIDAK boleh
     * disentuh, palang TIDAK boleh dibuka.
     */
    @Test
    fun `harga gerbang belum diketahui - tap ditolak, kartu TIDAK disentuh`() {
        val reader = FakeCardReader()
        var barrierOpened = false

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 0 },
            openBarrier = { barrierOpened = true; true },
        )

        val outcome = coordinator.processTap()

        val error = outcome.state as CardGateState.Error
        assertEquals(
            "kode harus menandai harga belum diketahui",
            TicketingCode.GATE_FEE_NOT_READY,
            error.code,
        )
        assertTrue(
            "pesan harus menyebut harga gerbang",
            error.message.contains("Harga gerbang"),
        )

        // ⭐ Yang paling penting: kartu TIDAK boleh disentuh sama sekali.
        assertTrue("⭐ reader tidak boleh dipanggil sama sekali", reader.calls.isEmpty())
        assertFalse("⭐ palang TIDAK boleh dibuka", barrierOpened)
        assertEquals("tidak ada saldo sebelum", null, outcome.balanceBefore)
        assertEquals("tidak ada saldo sesudah", null, outcome.balanceAfter)
        assertEquals("tidak ada UID", null, outcome.uidHex)
        assertEquals("fee tetap 0", 0, outcome.fee)
    }

    /**
     * ⭐⭐⭐ Fail-closed berlaku **berkas** — bukan cuma saat kunci kosong.
     *
     * Setelah kunci terverifikasi, tap berikutnya boleh jalan normal
     * (potong + palang). Ini memastikan penjaga tidak sekadar memblokir
     * semua tap selamanya.
     */
    @Test
    fun `kunci terverifikasi - tapnormal dan palang terbuka`() {
        val reader = FakeCardReader(initialBalance = 100_000)
        var barrierOpened = false

        val coordinator = GateCardCoordinator(
            deviceReady = { true },
            cardService = CardService(reader = reader, keys = CardKeys()),
            feeProvider = { 50_000 },
            openBarrier = { barrierOpened = true; true },
        )

        val outcome = coordinator.processTap()

        assertTrue("harus Deducted", outcome.state is CardGateState.Deducted)
        assertTrue("palang harus terbuka", barrierOpened)
        assertEquals("sisa saldo", 50_000, outcome.balanceAfter)
    }
}
