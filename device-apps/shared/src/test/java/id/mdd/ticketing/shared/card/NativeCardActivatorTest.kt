package id.mdd.ticketing.shared.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST AKTIVASI KARTU VIA NATIVE VENDOR (Task 8).
 *
 * ⭐⭐⭐ KONTEKS — kenapa jalur ini ada
 * ------------------------------------
 * `dc_write_hex` ke blok 12 **terbukti GAGAL `FFFF` di SEMUA kartu**
 * (10 Des 2026, diuji di kartu venue `CB77F59F` yang top-up native-nya
 * berhasil):
 * ```
 * auth key A (FF×6) sektor 3        = LOLOS
 * access bits 000070 → write A|B     = DIIZINKAN (key A sah)
 * write no-op byte-identik           = GAGAL (FFFF)
 * kandidat key B #0/#1/#2             = GAGAL
 * dc_increment(12, 0) / decrement    = FFFF|Unknown
 * ```
 * ⇒ `ValueBlockActivator` (jalur internal) **tidak pernah bisa** mengaktifkan
 * kartu mana pun ⇒ aktivasi WAJIB lewat **native vendor**.
 *
 * ⭐ Aturan yang dijaga test ini:
 *  1. Kartu **sudah aktif** ⇒ sukses **tanpa menulis** (idempoten).
 *  2. Kartu **belum aktif** ⇒ native dipanggil **tepat sekali**.
 *  3. Native sukses ⇒ **read-back** value block & harus cocok ⇒ kalau tidak
 *     cocok ⇒ GAGAL (fail-closed).
 *  4. Native gagal ⇒ GAGAL, dan **tidak pernah** melempar exception.
 */
class NativeCardActivatorTest {

    private companion object {
        const val BLOCK = MifareLayout.MAIN_VALUE_BLOCK
    }

    /** Test double untuk [NativeActivationPort]. */
    private class FakeNativePort(
        var activateResult: Boolean = true,
        var readBack: ByteArray? = null,
        var persona: PersonaProfile? = null,
    ) : NativeActivationPort {
        var activateCalls = 0
        var readCalls = 0
        var personaCalls = 0
        var lastCardNumber: String? = null

        override fun activateNative(cardNumber: String): Boolean {
            activateCalls++
            lastCardNumber = cardNumber
            return activateResult
        }

        override fun readValueBlock(): ByteArray? {
            readCalls++
            return readBack
        }

        override fun readPersonaProfile(): PersonaProfile? {
            personaCalls++
            return persona
        }
    }

    /** Kunci sektor default (FF x 6) — cukup untuk fake reader. */
    private val keys = CardKeys()

    /**
     * ⭐ Susun value block dengan MAC **little-endian** (format venue).
     * MAC dihitung dengan algoritma produksi ([ValueBlockCrc]) supaya
     * fixture benar-benar valid — bukan hex tebakan.
     */
    private fun valueBlockLe(
        balance: Int,
        atc: Int = 0,
        counter: Int = 0xFF,
        previousMac: ByteArray = ByteArray(3) { 0xFF.toByte() },
    ): ByteArray {
        val raw = ByteArray(16)
        // saldo (LE)
        raw[0] = (balance and 0xFF).toByte()
        raw[1] = ((balance shr 8) and 0xFF).toByte()
        raw[2] = ((balance shr 16) and 0xFF).toByte()
        raw[3] = ((balance shr 24) and 0xFF).toByte()
        // ATC (LE)
        raw[4] = (atc and 0xFF).toByte()
        raw[5] = ((atc shr 8) and 0xFF).toByte()
        raw[6] = ((atc shr 16) and 0xFF).toByte()
        raw[7] = ((atc shr 24) and 0xFF).toByte()
        // counter
        raw[8] = counter.toByte()
        previousMac.copyInto(raw, 9)
        // MAC little-endian (algoritma produksi).
        // ⭐ Salin 4 byte MAC saja — `withMac()` mengembalikan 16 byte, jadi
        //   `copyInto(raw, 0, 12, 16)` menimpa SELURUH buffer dengan isi
        //   sumber (source & destination tumpang tindih ⇒ hasil acak).
        val mac = ValueBlockCrc.withMac(raw, BLOCK)
        mac.copyInto(raw, 12, 12, 16)
        return raw
    }

    /**
     * ⭐ Susun value block dengan MAC **big-endian** (format persona vendor).
     *
     * Bukti keras (dump kartu `2BD2FA9E`, 10 Des 2026):
     * ```
     * S03 B12   0000000000000000FFFFFFFFA56EE68C
     * ```
     * `crc32(seed=0, blk[0..11]) = 0xA56EE68C` ⇒ kartu menyimpannya
     * **big-endian** (venue memakai little-endian).
     */
    private fun valueBlockBe(
        balance: Int,
        atc: Int = 0,
        counter: Int = 0xFF,
        previousMac: ByteArray = ByteArray(3) { 0xFF.toByte() },
    ): ByteArray {
        val raw = ByteArray(16)
        raw[0] = (balance and 0xFF).toByte()
        raw[1] = ((balance shr 8) and 0xFF).toByte()
        raw[2] = ((balance shr 16) and 0xFF).toByte()
        raw[3] = ((balance shr 24) and 0xFF).toByte()
        raw[4] = (atc and 0xFF).toByte()
        raw[5] = ((atc shr 8) and 0xFF).toByte()
        raw[6] = ((atc shr 16) and 0xFF).toByte()
        raw[7] = ((atc shr 24) and 0xFF).toByte()
        raw[8] = counter.toByte()
        previousMac.copyInto(raw, 9)
        // MAC big-endian: crc dihitung atas 12 byte pertama, lalu dibalik
        val crc = ValueBlockCrc.crc32Seeded(raw.copyOfRange(0, 12), 0)
        raw[12] = ((crc shr 24) and 0xFF).toByte()
        raw[13] = ((crc shr 16) and 0xFF).toByte()
        raw[14] = ((crc shr 8) and 0xFF).toByte()
        raw[15] = (crc and 0xFF).toByte()
        return raw
    }

    // ── (1) Kartu SUDAH AKTIF → tidak menulis ──────────────────────────

    @Test
    fun `kartu persona vendor dengan MAC big-endian yang belum dipakai - native dipanggil dan readback diverifikasi`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(BLOCK to valueBlockBe(balance = 0, atc = 0, counter = 0xFF)),
        )
        val port = FakeNativePort(
            activateResult = true,
            // native menulis value block dengan MAC little-endian (format venue)
            readBack = valueBlockLe(balance = 0, atc = 1, counter = 0x00),
        )

        val result = NativeCardActivator(reader, port, keys).activate()

        assertTrue("aktivasi harus sukses", result)
        assertEquals("native harus dipanggil tepat sekali", 1, port.activateCalls)
        assertEquals("read-back harus dilakukan", 1, port.readCalls)
        assertEquals("tidak boleh menulis lewat reader internal", 0, reader.writeCount)
    }

    @Test
    fun `kartu venue yang sudah dipakai dengan counter terpakai - sukses tanpa memanggil native`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(
                BLOCK to valueBlockLe(
                    balance = 75_000,
                    atc = 36,
                    counter = 0x03,
                    previousMac = byteArrayOf(0x00, 0x00, 0x00),
                ),
            ),
        )
        val port = FakeNativePort()

        val result = NativeCardActivator(reader, port, keys).activate()

        assertTrue("kartu sudah dipakai harus sukses (idempoten)", result)
        assertEquals("native TIDAK boleh dipanggil untuk kartu yang sudah dipakai", 0, port.activateCalls)
        assertEquals("tidak boleh menulis", 0, reader.writeCount)
    }

    @Test
    fun `kartu venue pristine dengan ATC 31 tapi counter 0xFF - TIDAK boleh ditulis (sudah ada riwayat)`() {
        // ⭐⭐⭐ DUMP ASLI kartu venue `CB77F59F` (5 Des 2026, pristine):
        // ```
        // S03 B12   000000001F000000FFAFDFEF7DDF7AE4
        //           saldo=0  ATC=0x1F(31)  counter=0xFF  macPrev=AFDFEF
        // ```
        // ⚠️ `counter == 0xFF` **TIDAK** berarti "belum pernah dipakai" —
        // kartu ini sudah 31 transaksi (ATC=31, macPrev≠FFFFFF). Klasifikasi
        // lama (`counter==0xFF && saldo==0`) akan menganggapnya "belum dipakai"
        // ⇒ **menimpa kartu yang sudah punya riwayat**.
        val reader = FakeCardReader(
            blocks = mutableMapOf(
                BLOCK to valueBlockLe(
                    balance = 0,
                    atc = 31,
                    counter = 0xFF,
                    previousMac = byteArrayOf(0xAF.toByte(), 0xDF.toByte(), 0xEF.toByte()),
                ),
            ),
        )
        val port = FakeNativePort()

        val result = NativeCardActivator(reader, port, keys).activate()

        assertTrue("kartu ber-riwayat harus sukses (tidak ditulis)", result)
        assertEquals("kartu ber-riwayat TIDAK boleh memanggil native", 0, port.activateCalls)
        assertEquals("kartu ber-riwayat TIDAK boleh ditulis", 0, reader.writeCount)
    }

    // ── (2) Native gagal → fail-closed ──────────────────────────────────

    @Test
    fun `native gagal - aktivasi gagal dan tidak melempar exception`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(BLOCK to valueBlockBe(balance = 0, atc = 0, counter = 0xFF)),
        )
        val port = FakeNativePort(activateResult = false)

        val result = NativeCardActivator(reader, port, keys).activate()

        assertFalse("native gagal ⇒ aktivasi gagal", result)
    }

    @Test
    fun `native sukses tapi readback tidak terbaca - aktivasi gagal (fail-closed)`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(BLOCK to valueBlockBe(balance = 0, atc = 0, counter = 0xFF)),
        )
        val port = FakeNativePort(activateResult = true, readBack = null)

        val result = NativeCardActivator(reader, port, keys).activate()

        assertFalse("readback kosong ⇒ GAGAL (fail-closed)", result)
    }

    @Test
    fun `native sukses tapi readback MAC tidak valid - aktivasi gagal (fail-closed)`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(BLOCK to valueBlockBe(balance = 0, atc = 0, counter = 0xFF)),
        )
        // MAC asal-asalan yang tidak cocok dengan isinya
        val badReadBack = valueBlockLe(balance = 0, atc = 1, counter = 0x00).also {
            it[12] = 1; it[13] = 2; it[14] = 3; it[15] = 4
        }
        val port = FakeNativePort(activateResult = true, readBack = badReadBack)

        val result = NativeCardActivator(reader, port, keys).activate()

        assertFalse("MAC readback tidak valid ⇒ GAGAL (fail-closed)", result)
    }

    // ── (3) Kartu tidak ada / rusak → gagal tanpa native ────────────────

    @Test
    fun `kartu tidak ditemukan - gagal tanpa memanggil native`() {
        val reader = FakeCardReader()
        reader.cardAbsent = true
        val port = FakeNativePort()

        val result = NativeCardActivator(reader, port, keys).activate()

        assertFalse("kartu tidak ada ⇒ gagal", result)
        assertEquals("native tidak boleh dipanggil tanpa kartu", 0, port.activateCalls)
    }

    @Test
    fun `kartu dengan MAC rusak dan isi bukan kosong - gagal tanpa menulis (fail-closed)`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(
                BLOCK to valueBlockLe(balance = 25_000, atc = 7, counter = 0x07).also {
                    it[12] = 9; it[13] = 9; it[14] = 9; it[15] = 9
                },
            ),
        )
        val port = FakeNativePort()

        val result = NativeCardActivator(reader, port, keys).activate()

        assertFalse("kartu misterius ⇒ GAGAL (fail-closed)", result)
        assertEquals("kartu misterius tidak boleh ditulis", 0, reader.writeCount)
        assertEquals("kartu misterius tidak boleh memanggil native", 0, port.activateCalls)
    }

    // ── ⭐⭐⭐ PROFIL PERSONA (T3.5, 14 Des 2026) ─────────────────────────

    @Test
    fun `profil persona diteruskan dari native port apa adanya`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(BLOCK to valueBlockLe(balance = 0)),
        )
        val profil = PersonaProfile(
            regDb = "1797235178000000",
            cardType = 3,
            cardExpiry = 1828771178L,
        )
        val port = FakeNativePort(persona = profil)
        val activator = NativeCardActivator(reader, port, keys)

        val hasil = activator.readPersonaProfile()

        assertNotNull("profil persona harus diteruskan", hasil)
        assertEquals("reg_db harus sama dengan read-back kartu", "1797235178000000", hasil!!.regDb)
        assertEquals("card_type harus sama dengan read-back kartu", 3, hasil.cardType!!)
        assertEquals("card_expirity harus sama dengan read-back kartu", 1828771178L, hasil.cardExpiry)
        assertEquals("native port harus dipanggil untuk read persona", 1, port.personaCalls)
    }

    @Test
    fun `card_type tidak diketahui dikembalikan null - server tidak mengarang tipe`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(BLOCK to valueBlockLe(balance = 0)),
        )
        // ⭐ cardType null = native `GetCardType` gagal ⇒ TIDAK boleh
        //    menjadi angka 0/tebakan yang tersimpan di server.
        val profil = PersonaProfile(
            regDb = "1797235178000000",
            cardType = null,
            cardExpiry = 1828771178L,
        )
        val port = FakeNativePort(persona = profil)
        val activator = NativeCardActivator(reader, port, keys)

        val hasil = activator.readPersonaProfile()

        assertNotNull("profil lain tetap terbaca", hasil)
        assertNull("card_type tidak diketahui harus null", hasil!!.cardType)
        assertEquals("reg_db tetap terbaca", "1797235178000000", hasil.regDb)
        assertEquals("card_expirity tetap terbaca", 1828771178L, hasil.cardExpiry)
    }

    @Test
    fun `profil persona tidak terbaca - dikembalikan null bukan nilai karangan`() {
        val reader = FakeCardReader(
            blocks = mutableMapOf(BLOCK to valueBlockLe(balance = 0)),
        )
        val port = FakeNativePort(persona = null)
        val activator = NativeCardActivator(reader, port, keys)

        // ⭐ Fail-closed: profil kosong ⇒ backend tidak memproteksi expiry,
        //   tapi LEBIH AMAN daripada mengirim nilai yang dikarang.
        assertNull("profil tidak terbaca harus null", activator.readPersonaProfile())
    }
}
