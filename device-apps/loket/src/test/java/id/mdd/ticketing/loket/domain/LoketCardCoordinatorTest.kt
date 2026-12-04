package id.mdd.ticketing.loket.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.card.CardActivator
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException
import id.mdd.ticketing.shared.card.CardHandle
import id.mdd.ticketing.shared.card.CardKeys
import id.mdd.ticketing.shared.card.CardReader
import id.mdd.ticketing.shared.card.CardTech
import id.mdd.ticketing.shared.card.ValueBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST ORKESTRATOR TOP-UP KARTU DI LOKET.
 *
 * Mematuhi urutan wajib dari `Design-Trial-Kartu-End-to-End.md` §2.8:
 * **KARTU DULU, SERVER SUSUL** — `mddTicketingBalanceTopupJNI()` menulis
 * value block, **SETELAH** itu server dikonfirmasi.
 *
 * Class ini murni sisi-kartu; pemanggil (ViewModel/repository) yang
 * mengurus HTTP. Test ini memastikan sisi-kartu tidak pernah "menulis
 * server dulu" dan refund tetap menulis ke kartu.
 */
class LoketCardCoordinatorTest {

    // ── Fake reader ──────────────────────────────────────────────────

    private class FakeCardReader(
        initialBalance: Int = 0,
        var failRead: Boolean = false,
        var failWrite: Boolean = false,
        /**
         * ⭐ Simulasi **kartu belum diaktivasi**: value block ada tapi
         * MAC-nya rusak ⇒ `ValueBlockCrc.verify` gagal ⇒ `read()` lempar
         * CRC error. Ini persis kondisi kartu baru sebelum aktivasi.
         */
        val brokenMac: Boolean = false,
    ) : CardReader {
        val calls = mutableListOf<String>()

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
            // ⭐ MAC rusak ⇒ byte terakhir dibalik ⇒ CRC/MAC tidak cocok.
            val raw = stored.toRaw()
            return if (brokenMac) {
                raw.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 0xFF).toByte() }
            } else {
                raw
            }
        }

        override fun writeBlock(handle: CardHandle, block: Int, data: ByteArray): Boolean {
            calls += "writeBlock($block)"
            if (failWrite) return false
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

    private fun service(reader: FakeCardReader) =
        CardService(reader = reader, keys = CardKeys())

    // ── Top-up ────────────────────────────────────────────────────────

    @Test
    fun `top up - saldo kartu bertambah dan ada penulisan`() {
        val reader = FakeCardReader(initialBalance = 20_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        val outcome = coordinator.writeTopUpToCard(amount = 50_000)

        assertEquals("saldo kartu harus naik", 70_000, outcome.balance)
        assertEquals(70_000, reader.stored.balance)
        assertTrue(
            "harus ada penulisan value block",
            reader.calls.any { it.startsWith("writeBlock") },
        )
    }

    @Test
    fun `top up - nominal harus positif`() {
        val reader = FakeCardReader(initialBalance = 20_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        var thrown = false
        try {
            coordinator.writeTopUpToCard(amount = 0)
        } catch (e: IllegalArgumentException) {
            thrown = true
        }
        assertTrue("nominal 0 harus ditolak", thrown)
    }

    @Test
    fun `top up - UID tidak cocok ditolak sebelum menulis`() {
        val reader = FakeCardReader(initialBalance = 20_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        var thrown = false
        try {
            coordinator.writeTopUpToCard(amount = 50_000, expectedUidHex = "AABBCCDDEEFF")
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue("UID salah harus ditolak", thrown)
        assertEquals(
            "⭐ saldo kartu TIDAK boleh berubah",
            20_000,
            reader.stored.balance,
        )
    }

    @Test
    fun `top up - tulis ditolak kartu, saldo tidak berubah`() {
        val reader = FakeCardReader(initialBalance = 20_000, failWrite = true)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        var thrown = false
        try {
            coordinator.writeTopUpToCard(amount = 50_000)
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue("gagal tulis harus lempar exception (fail-fast)", thrown)
        assertEquals("saldo kartu harus tetap", 20_000, reader.stored.balance)
    }

    // ── Refund (rollback / pembatalan) ────────────────────────────────

    @Test
    fun `refund - saldo kembali ke kartu`() {
        val reader = FakeCardReader(initialBalance = 50_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        val outcome = coordinator.refundToCard(amount = 50_000)

        assertEquals(100_000, outcome.balance)
        assertEquals(100_000, reader.stored.balance)
    }

    @Test
    fun `restore setelah deduct gagal - menulis ke kartu, bukan ke server`() {
        val reader = FakeCardReader(initialBalance = 50_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        val outcome = coordinator.restoreAfterFailedDeduct(amount = 50_000)

        assertEquals(100_000, outcome.balance)
        assertEquals(100_000, reader.stored.balance)
        assertTrue(
            "⭐ refund harus menulis ke KARTU",
            reader.calls.any { it.startsWith("writeBlock") },
        )
    }

    // ── Baca ─────────────────────────────────────────────────────────

    @Test
    fun `baca kartu - kembalikan saldo dan UID`() {
        val reader = FakeCardReader(initialBalance = 33_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { true })

        val read = coordinator.readCard()

        assertEquals(33_000, read.balance)
        assertEquals(
            "4B0502B9112233",
            read.uidHex.uppercase(),
        )
    }

    // ── Registrasi kartu ─────────────────────────────────────────────

    /**
     * ⭐ Aktivator palsu — mensimulasikan `mddTicketingActivate`.
     */
    private class FakeActivator(
        var succeed: Boolean = true,
    ) : CardActivator {
        var called = 0

        override fun activate(): Boolean {
            called++
            return succeed
        }
    }

    @Test
    fun `registrasi - aktivasi kartu lalu kembalikan identitas`() {
        val reader = FakeCardReader(initialBalance = 0)
        val activator = FakeActivator(succeed = true)

        val coordinator = LoketCardCoordinator(
            deviceReady = { true },
            cardService = service(reader),
            activator = activator,
        )

        val outcome = coordinator.registerCard(cardNumber = "CARD-001")

        assertTrue("harus berhasil", outcome != null)
        assertEquals("4B0502B9112233", outcome!!.cardUidHex.uppercase())
        assertEquals("CARD-001", outcome.cardNumber)
        assertEquals(1, activator.called)
    }

    @Test
    fun `registrasi - aktivasi gagal maka registrasi BATAL`() {
        val reader = FakeCardReader(initialBalance = 0)
        val activator = FakeActivator(succeed = false)

        val coordinator = LoketCardCoordinator(
            deviceReady = { true },
            cardService = service(reader),
            activator = activator,
        )

        val outcome = coordinator.registerCard()

        assertTrue("harus null (tidak boleh lanjut ke server)", outcome == null)
        assertEquals("aktivasi tetap dicoba", 1, activator.called)
    }

    @Test
    fun `registrasi tanpa aktivator menghasilkan null, tidak diam-diam sukses`() {
        val reader = FakeCardReader(initialBalance = 0)

        val coordinator = LoketCardCoordinator(cardService = service(reader), deviceReady = { true })

        assertTrue(coordinator.registerCard() == null)
    }

    /**
     * ⭐⭐⭐ REGRESI BUG-1 (lapangan 4 Des 2026): "klik tombol registrasi →
     * notif gagal".
     *
     * ⛔ VERSI LAMA: `registerCard()` menjalankan `cardService.read()` DULU.
     *    `read()` memverifikasi **MAC value block**. Kartu yang BELUM
     *    diaktivasi belum punya value block valid ⇒ CRC/MAC gagal ⇒
     *    exception ⇒ "notif gagal" ⇒ aktivasi **tidak pernah dijalankan**.
     *
     * ✅ VERSI BARU (urutan vendor `MifareTicketing.activateLibrary`):
     *    `detectCard` (UID saja, tanpa MAC) → `activate` → baru `read`.
     *
     * ⇒ Test ini memakai reader yang value block-nya **MAC-nya rusak**
     *   (simulasi kartu belum diaktivasi). Aktivasi HARUS tetap jalan.
     */
    @Test
    fun `registrasi - kartu belum diaktivasi MAC rusak, aktivasi tetap dijalankan`() {
        // ⭐ MAC rusak ⇒ `read()` akan gagal dengan CRC error.
        val reader = FakeCardReader(initialBalance = 0, brokenMac = true)
        val activator = FakeActivator(succeed = true)

        val coordinator = LoketCardCoordinator(
            deviceReady = { true },
            cardService = service(reader),
            activator = activator,
        )

        val outcome = coordinator.registerCard(cardNumber = "CARD-001")

        assertTrue("registrasi harus berhasil", outcome != null)
        assertEquals(
            "⭐⭐⭐ aktivasi WAJIB dijalankan sebelum baca MAC",
            1,
            activator.called,
        )
        assertEquals("4B0502B9112233", outcome!!.cardUidHex.uppercase())
    }

    /**
     * ⭐⭐⭐ REGRESI BUG-2 (lapangan 4 Des 2026): "setelah registrasi, reader
     * tidak mau membaca kartu lagi".
     *
     * ⛔ Akar: kartu tertinggal dalam state *selected* setelah auth gagal ⇒
     *    anti-collision berikutnya (`dc_card_n_hex`) selalu `1003` ⇒ reader
     *    "mati" walau app di-restart.
     *
     * ✅ Perbaikan: `dc_halt()` dipanggil saat auth gagal (kartu dilepas
     *    dengan rapi) ⇒ reader kembali normal.
     *
     * ⇒ Di level koordinator, ini berarti: **auth gagal tidak boleh
     *   menyisakan reader dalam keadaan rusak** — reader harus bisa
     *   digunakan lagi (kartu berikutnya).
     */
    @Test
    fun `registrasi - kartu tidak terbaca TIDAK boleh merusak reader untuk tap berikutnya`() {
        val reader = FakeCardReader(initialBalance = 0, failRead = true)
        val activator = FakeActivator(succeed = true)

        val coordinator = LoketCardCoordinator(
            deviceReady = { true },
            cardService = service(reader),
            activator = activator,
        )

        // Paksa error.
        var thrown = false
        try {
            coordinator.registerCard()
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue("kartu tidak terbaca harus lempar exception", thrown)

        // ⭐ Reader harus pulih: kartu berikutnya (dan kartu yang sama)
        //   masih bisa dibaca ⇒ `failRead` dimatikan.
        reader.failRead = false
        val second = coordinator.registerCard(cardNumber = "CARD-002")
        assertTrue(
            "⭐⭐⭐ reader harus pulih — kartu berikutnya harus bisa didaftarkan",
            second != null,
        )
        assertEquals("4B0502B9112233", second!!.cardUidHex.uppercase())
    }

    @Test
    fun `registrasi - kartu tidak terbaca maka gagal`() {
        val reader = FakeCardReader(failRead = true)
        val activator = FakeActivator(succeed = true)

        val coordinator = LoketCardCoordinator(
            deviceReady = { true },
            cardService = service(reader),
            activator = activator,
        )

        var thrown = false
        try {
            coordinator.registerCard()
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue("kartu tidak terbaca harus lempar exception", thrown)
        assertEquals("aktivasi TIDAK boleh dipanggil", 0, activator.called)
    }

    // ── ⭐⭐⭐ FAIL-CLOSED: kunci perangkat belum terverifikasi ─────────

    /**
     * ⭐⭐⭐ REGRESI KEAMANAN (2 Des 2026, Sesi B).
     *
     * Tanpa parity device↔server yang terbukti, loket **tidak boleh**
     * menulis value block kartu — kartu yang ditulis dengan kunci yang
     * belum terbukti benar bisa menghasilkan saldo yang rusak diam-diam.
     */
    @Test
    fun `top up ditolak kalau kunci perangkat belum terverifikasi`() {
        val reader = FakeCardReader(initialBalance = 20_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { false })

        val error = runCatching { coordinator.writeTopUpToCard(amount = 50_000) }
            .exceptionOrNull()

        assertTrue("harus lempar CardException", error is CardException)
        assertEquals(
            "kode harus DEVICE_KEY_NOT_READY",
            TicketingCode.DEVICE_KEY_NOT_READY,
            (error as CardException).ticketingCode,
        )
        assertTrue("reader tidak boleh disentuh", reader.calls.isEmpty())
        assertEquals("saldo kartu tidak boleh berubah", 20_000, reader.stored.balance)
    }

    /**
     * ⭐⭐⭐ Registrasi (aktivasi kartu) juga ditahan.
     *
     * Aktivasi = binding kartu ke produk — sulit dibatalkan, jadi lebih
     * baik ditolak daripada dilakukan dengan kunci yang belum terbukti.
     */
    @Test
    fun `registrasi ditolak kalau kunci perangkat belum terverifikasi`() {
        val reader = FakeCardReader()
        val activator = FakeActivator(succeed = true)
        val coordinator = LoketCardCoordinator(
            cardService = service(reader),
            activator = activator,
            deviceReady = { false },
        )

        val error = runCatching { coordinator.registerCard(cardNumber = "CARD-001") }
            .exceptionOrNull()

        assertTrue("harus lempar CardException", error is CardException)
        assertEquals(
            "kode harus DEVICE_KEY_NOT_READY",
            TicketingCode.DEVICE_KEY_NOT_READY,
            (error as CardException).ticketingCode,
        )
        assertEquals("activator TIDAK boleh dipanggil", 0, activator.called)
        assertTrue("reader tidak boleh disentuh", reader.calls.isEmpty())
    }

    /**
     * ⭐⭐⭐ Pengecualian yang disengaja: **refund tidak diblokir**.
     *
     * Uang pelanggan tidak boleh tertahan hanya karena penjaga kunci gagal
     * ⇒ jalur refund tetap boleh menulis ke kartu.
     */
    @Test
    fun `refund TIDAK diblokir walau kunci belum terverifikasi`() {
        val reader = FakeCardReader(initialBalance = 20_000)
        val coordinator = LoketCardCoordinator(service(reader), deviceReady = { false })

        val outcome = coordinator.refundToCard(amount = 50_000)

        assertEquals("saldo kartu bertambah", 70_000, outcome.balance)
    }
}
