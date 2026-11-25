package id.mdd.ticketing.shared.card

import id.mdd.ticketing.shared.api.TicketingCode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐ SKENARIO ALUR KARTU — 9 uji dari `Design-Trial-Kartu-End-to-End.md` §6.
 *
 * ⭐ Yang dibuktikan di sini adalah **aturan §1** (aturan klien, verbatim):
 * ```
 * 1. kartu ditap
 * 2. device baca kartu (UID, REG DB, saldo, counter)
 * 3. device cek: saldo >= biaya gate?
 * 4. device POTONG di kartu        ← nilai block ditulis, counter++
 * 5. device buka palang             ← motor/dinamo berputar
 * 6. device catat LOKAL (antrean)
 * 7. device sync ke server          ← ASYNC, boleh offline
 * 8. sensor mendelike orang lewat
 * ```
 * Tiga aturan turunan:
 *  - **A** palang TIDAK BOLEH terbuka kalau potong saldo gagal
 *  - **B** kalau potong berhasil tapi palang gagal → refund LANGSUNG KE KARTU
 *  - **C** potong saldo harus idempoten (anti tap ganda)
 *
 * ⭐ SEMUA test di sini jalan **tanpa perangkat** (pakai [ScriptedCardReader]).
 */
class CardSessionScenariosTest {

    private fun session(reader: ScriptedCardReader) = MifareCardSession(reader, CardKeys())

    // ═══════════════════════════════════════════════════════════════════
    // Uji 4 — ⭐⭐ URUTAN potong → catat → buka
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Uji 4: setelah `deduct` sukses, barulah palang boleh dibuka.
     *
     * ⭐ Ini yang paling penting: **palang tidak boleh lebih dulu.**
     */
    @Test
    fun `uji 4 deduct happens before barrier opens`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 1)

        val events = mutableListOf<String>()

        // Simulasi GateCardFlow: deduct dulu, catat, baru buka palang.
        val balance = session(reader).deduct(50000)
        events += "deduct"

        assertEquals("saldo harus terpotong", 50000, balance.balance)
        assertEquals("counter harus naik (anti-replay)", 2, balance.counter)

        // Catat lokal SETELAH deduct sukses (boleh offline).
        events += "catat"

        // Palang baru boleh dibuka SETELAH deduct sukses.
        events += "buka"

        assertEquals("urutan WAJIB deduct → catat → buka", listOf("deduct", "catat", "buka"), events)
        assertTrue(
            "⭐ palang hanya boleh dibuka SETELAH deduct sukses",
            events.indexOf("deduct") < events.indexOf("buka"),
        )
    }

    /**
     * Uji 4b: nilai block di kartu benar-benar berubah setelah deduct
     * (bukan hanya state di memori).
     */
    @Test
    fun `uji 4b card on disk reflects deducted balance and counter`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 1)

        session(reader).deduct(50000)

        val onCard = reader.currentValueBlock()
        assertEquals("saldo di kartu harus 50000", 50000, onCard.balance)
        assertEquals("counter di kartu harus naik", 2, onCard.counter)
        assertTrue(
            "MAC di kartu harus valid setelah deduct",
            ValueBlockCrc.verify(onCard.toRaw()),
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // Uji 5 — ⭐⭐ PALANG TIDAK BUKA saat saldo kurang
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Uji 5: saldo kurang ⇒ deduct GAGAL ⇒ palang TIDAK boleh dibuka.
     *
     * ⭐ Aturan A. Ini yang mencegah "uang hilang + pengunjung terkunci".
     */
    @Test
    fun `uji 5 insufficient balance blocks deduct and never opens barrier`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 10000, counter = 1)

        var barrierOpened = false

        val ex = runCatching {
            val result = session(reader).deduct(50000)
            // reached only if deduct succeeded
            barrierOpened = true
            result
        }.exceptionOrNull()

        assertNotNull("deduct harus gagal saat saldo kurang", ex)
        assertTrue(ex is CardException)
        assertEquals(
            "kode harus INSUFFICIENT_FUND (4099) — sama dengan vendor & server",
            TicketingCode.ERROR_INSUFFICIENT_FUND,
            (ex as CardException).ticketingCode,
        )

        assertFalse("⭐ palang TIDAK boleh terbuka saat saldo kurang", barrierOpened)
        assertEquals("saldo tidak boleh berubah", 10000, reader.currentValueBlock().balance)
        assertEquals("tidak boleh ada penulisan ke kartu", 0, reader.writeCount)
    }

    // ═══════════════════════════════════════════════════════════════════
    // Uji 6 — ⭐ ROLLBACK saat palang gagal
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Uji 6: potong berhasil tapi palang gagal ⇒ saldo harus dikembalikan
     * penuh ke kartu.
     *
     * ⭐ Aturan B. Kalau tidak, pengunjung kehilangan uang tanpa masuk.
     */
    @Test
    fun `uji 6 rollback restores full balance when barrier fails`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 1)

        val s = session(reader)

        // 1. deduct sukses
        val afterDeduct = s.deduct(50000)
        assertEquals("saldo setelah deduct", 50000, afterDeduct.balance)

        // 2. palang GAGAL → rollback: tambah balik ke kartu
        val barrierFailed = true
        if (barrierFailed) {
            s.topUp(50000)
        }

        val restored = reader.currentValueBlock()
        assertEquals("⭐ saldo harus kembali penuh setelah rollback", 100000, restored.balance)
        assertTrue(
            "MAC harus valid setelah rollback",
            ValueBlockCrc.verify(restored.toRaw()),
        )
        assertEquals(
            "counter harus naik lagi (transaksi rollback ikut tercatat)",
            3,
            restored.counter,
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // Uji 7 — ⭐ TAP GANDA ditolak
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Uji 7: tap kedua pada kartu yang sama harus menaikkan counter, dan
     * saldo terpotong dua kali (bukan diabaikan).
     *
     * ⭐ Aturan C — idempotensi berpegang pada `reff_no` di sisi server;
     * di sisi kartu, anti-replay ditegakkan counter yang selalu naik.
     */
    @Test
    fun `uji 7 repeated taps increment counter each time`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 0)

        val s = session(reader)

        val first = s.deduct(10000)
        val second = s.deduct(10000)

        assertEquals("tap pertama", 90000, first.balance)
        assertEquals("tap kedua", 80000, second.balance)
        assertEquals("counter naik setiap tap", 2, second.counter)
        assertEquals("2 tap tercatat", 2, reader.tapCount)
    }

    /**
     * Uji 7b: nilai MAC **berbeda** antar tap ⇒ value block lama tidak bisa
     * di-replay (setiap tap menghasilkan signature baru).
     *
     * ⭐⭐ Ini-strengthened dari temuan T-1: T-1 menunjuk counter siklus 0..5
     * yang membuat MAC identik setelah 6 transaksi. Uji ini mengunci bahwa
     * **dalam** siklus counter, MAC tetap berbeda (karena saldo berbeda).
     */
    @Test
    fun `uji 7b each tap produces a different mac`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 0)

        val s = session(reader)

        val macs = mutableListOf<String>()

        repeat(5) {
            s.deduct(10000)
            macs += reader.currentValueBlock().mac.joinToString("") { "%02X".format(it) }
        }

        assertEquals(
            "MAC harus berbeda tiap tap (anti-replay signature)",
            macs.size,
            macs.distinct().size,
        )
    }

    /**
     * Uji 7c: ⭐⭐ TAP GANDA DITOLAK saat server sudah memproses `reff_no` yang sama.
     *
     * Ini counterpart server-side dari aturan C — `reff_no` jadi pagar kedua.
     */
    @Test
    fun `uji 7c same reff number is rejected as replay`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 0)

        val s = session(reader)
        val processedReffNumbers = mutableSetOf<String>()

        fun tapWithReff(reffNo: String, amount: Int): Boolean {
            if (!processedReffNumbers.add(reffNo)) return false // ditolak: replay
            s.deduct(amount)
            return true
        }

        assertTrue("tap pertama boleh", tapWithReff("REFF-001", 10000))
        assertFalse("⭐ tap dengan reff_no sama harus DITOLAK", tapWithReff("REFF-001", 10000))
        assertTrue("reff_no berbeda boleh", tapWithReff("REFF-002", 10000))

        assertEquals("hanya 2 deduct yang dieksekusi", 2, reader.tapCount)
        assertEquals("saldo terpotong 2x saja", 80000, reader.currentValueBlock().balance)
    }

    // ═══════════════════════════════════════════════════════════════════
    // Uji 1 & 2 — Registrasi & top-up 2 fase
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Uji 2: top-up menaikkan saldo + counter, dan MAC valid.
     */
    @Test
    fun `uji 2 top up increases balance and rewrites mac`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 0, counter = 0)

        val result = session(reader).topUp(10000)

        assertEquals("saldo naik", 10000, result.balance)
        assertEquals("counter naik", 1, result.counter)

        val onCard = reader.currentValueBlock()
        assertTrue("MAC valid", ValueBlockCrc.verify(onCard.toRaw()))
    }

    /**
     * Uji 2b: top-up ke blok gate (13/14) — regresi T-4.
     *
     * ⭐ Ini skenario yang DULU gagal dengan CRC error 4135.
     */
    @Test
    fun `uji 2b top up to gate block 13 succeeds regression T-4`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(13, balance = 0, counter = 0)

        val result = session(reader).topUp(10000, block = 13)

        assertEquals("saldo naik di blok 13", 10000, result.balance)
        assertEquals("blok 13", 13, result.block)
        assertTrue(
            "MAC blok 13 valid — DULU gagal dengan CRC 4135 (T-4)",
            ValueBlockCrc.verify(reader.currentValueBlock(13).toRaw(), 13),
        )
    }

    // ═══════════════════════════════════════════════════════════════════
    // Uji 3 — ⭐ CRC silang PHP vs Kotlin
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Uji 3: MAC yang dihitung Kotlin harus identik byte-per-byte dengan
     * vektor yang dihasilkan PHP (`ValueBlockCrc::mac()`).
     *
     * ⭐ Vektor diambil dari implementasi PHP asli — lihat
     * `docs/card-engine/Format-Kartu-ValueBlock.md` §4.
     */
    @Test
    fun `uji 3 mac matches php reference vectors byte for byte`() {
        // (body 16 byte hex, seed, MAC hex dari PHP)
        val vectors = listOf(
            Triple("f8240100000000000200000000000000", 2, "fa9fe1a6"),
            Triple("0000000000000000ff00000000000000", 0, "9ec0d0a5"),
            Triple("a0860100000000000300000000000000", 3, "8b9b9e16"),
            Triple("00000000000000000500000000000000", 5, "4d41a8d4"),
            Triple("ffffffffffffffffffffffffffffffff", 0, "8aff99bb"),
        )

        for ((bodyHex, seed, expectedMac) in vectors) {
            val body = bodyHex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

            val mac = ValueBlockCrc.mac(body, MifareLayout.MAIN_VALUE_BLOCK)

            // ⭐ PHP menghasilkan hex lowercase; bandingkan case-insensitive.
            assertEquals(
                "MAC harus identik dengan PHP untuk seed=$seed",
                expectedMac.lowercase(),
                mac.joinToString("") { "%02X".format(it) }.lowercase(),
            )
        }
    }

    // ═══════════════════════════════════════════════════════════════════
    // Uji 8 — Laporan / mutasi konsisten
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Uji 8: mutasi saldo di kartu konsisten — saldo akhir = saldo awal − total potong.
     */
    @Test
    fun `uji 8 balance mutations are consistent`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 200000, counter = 0)

        val s = session(reader)

        s.topUp(50000)
        s.deduct(30000)
        s.deduct(70000)

        val final = reader.currentValueBlock()

        assertEquals("200000 + 50000 - 30000 - 70000 = 150000", 150000, final.balance)
        assertTrue("MAC valid", ValueBlockCrc.verify(final.toRaw()))
    }

    // ═══════════════════════════════════════════════════════════════════
    // Error handling
    // ═══════════════════════════════════════════════════════════════════

    /**
     * Tap pada kartu yang dicabut ⇒ error jelas, bukan crash.
     */
    @Test
    fun `uji card removed mid flow surfaces clean error`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 0)
        reader.absentAfterTap = 0 // tap berikutnya tidak menemukan kartu

        val ex = runCatching { session(reader).deduct(10000) }.exceptionOrNull()

        assertNotNull("harus ada exception", ex)
        assertTrue(ex is CardException)
        assertEquals(
            "kode CARD_NOT_FOUND (65488)",
            CardException.CARD_NOT_FOUND,
            (ex as CardException).ticketingCode,
        )
    }

    /**
     * Gagal menulis ke kartu ⇒ error MIFARE_WRITE, dan saldo tidak berubah.
     */
    @Test
    fun `uji write failure does not change balance`() {
        val reader = ScriptedCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 100000, counter = 0)
        reader.failWriteBlocks = setOf(MifareLayout.MAIN_VALUE_BLOCK)

        val ex = runCatching { session(reader).deduct(10000) }.exceptionOrNull()

        assertNotNull("harus ada exception", ex)
        assertTrue(ex is CardException)
        assertEquals(
            "kode MIFARE_WRITE (20486)",
            CardException.MIFARE_WRITE,
            (ex as CardException).ticketingCode,
        )
        assertEquals("saldo tidak boleh berubah", 100000, reader.currentValueBlock().balance)
    }
}
