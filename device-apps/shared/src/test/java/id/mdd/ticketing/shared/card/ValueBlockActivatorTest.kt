package id.mdd.ticketing.shared.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST — Aktivasi kartu internal (Sesi C Tahap 2B).
 *
 * ⭐⭐⭐ KONTRAK YANG DIJAGA
 * --------------------------
 * 1. Kartu **kosong** (blok 12 = `0xFF` semua) ⇒ aktivasi **menulis** value
 *    block awal yang valid (saldo 0, ATC 0, counter 0, MAC CRC-32 4 byte).
 * 2. Kartu **sudah aktif** (MAC blok 12 sudah valid) ⇒ aktivasi **TIDAK
 *    menulis apa pun** dan tetap sukses (idempoten).
 *    ⭐ Ini yang protects **kartu circulating** — saldo yang sudah ada tidak
 *    boleh ditimpa.
 * 3. Kartu **misterius** (isi ≠ `0xFF` tapi MAC rusak) ⇒ aktivasi **TIDAK
 *    menulis** dan **GAGAL** (fail-closed).
 * 4. Autentikasi sektor gagal ⇒ **GAGAL**, tidak ada penulisan.
 * 5. Seluruh rangkaian (find → auth → read → write → verify) harus berjalan
 *    di dalam **satu** scope exclusive ⇒ poller tidak bisa menyela di tengah
 *    dan melepas kartu (`dc_reset`).
 *
 * ⭐ Fixture memakai nilai sintetis — **tidak pernah** memakai sidik jari
 * kunci kanonik.
 */
class ValueBlockActivatorTest {

    /** Kunci sektor sintetis (bukan kunci produksi). */
    private val syntheticKey = ByteArray(6) { (0x11 + it).toByte() }

    private fun keys(): CardKeys = CardKeys(
        sectorKeys = mapOf(3 to syntheticKey),
        defaultKey = syntheticKey,
    )

    /** Kartu kosong: semua blok = 0xFF (kartu MIFARE yang belum pernah ditulis). */
    private fun blankCard(): FakeCardReader {
        val reader = FakeCardReader()
        for (block in MifareLayout.VALUE_BLOCKS) {
            reader.seedRaw(block, ByteArray(16) { 0xFF.toByte() })
        }
        return reader
    }

    @Test
    fun `kartu kosong - aktivasi menulis value block awal yang valid`() {
        val reader = blankCard()
        val activator = ValueBlockActivator(reader, keys())

        assertTrue("aktivasi kartu kosong harus berhasil", activator.activate())

        assertEquals("harus tepat satu blok ditulis (blok 12)", 1, reader.writeCount)
        assertEquals(
            "hanya blok 12 boleh ditulis",
            listOf(MifareLayout.MAIN_VALUE_BLOCK),
            reader.writtenBlocks.toList(),
        )

        val written = reader.rawBlock(MifareLayout.MAIN_VALUE_BLOCK)!!
        assertEquals("panjang blok harus 16 byte", 16, written.size)
        assertTrue("MAC value block awal harus valid", ValueBlockCrc.verify(written, MifareLayout.MAIN_VALUE_BLOCK))

        val vb = ValueBlock().parse(written)
        assertEquals("saldo awal harus 0", 0, vb.balance)
        assertEquals("ATC awal harus 0", 0, vb.atc)
        assertEquals("counter awal harus 0", 0, vb.counter)
    }

    @Test
    fun `kartu sudah aktif - aktivasi tidak menulis dan tetap sukses`() {
        val reader = FakeCardReader()
        reader.seedValueBlock(MifareLayout.MAIN_VALUE_BLOCK, balance = 75_000, counter = 3)
        val activator = ValueBlockActivator(reader, keys())

        assertTrue("kartu yang sudah aktif dianggap sukses (idempoten)", activator.activate())

        assertEquals("kartu sudah aktif TIDAK boleh ditulis ulang", 0, reader.writeCount)

        val vb = ValueBlock().parse(reader.rawBlock(MifareLayout.MAIN_VALUE_BLOCK)!!)
        assertEquals("saldo lama harus utuh", 75_000, vb.balance)
        assertEquals("counter lama harus utuh", 3, vb.counter)
    }

    /**
     * ⭐⭐⭐ REGRESI — kartu ber-persona vendor harus bisa diaktivasi.
     *
     * Bukti (10 Des 2026, tablet T2mini, kartu `2BD2FA9E`):
     * ```
     * S03 B12   0000000000000000FFFFFFFFA56EE68C
     * ```
     * Kartu ini SUDAH diformat vendor (persona + expiry di blok 0/1/2/6/8/9),
     * tapi value block prepaid-nya belum pernah dipakai: saldo 0, ATC 0,
     * counter `0xFF` (belum di-set).
     *
     * Dulu `isBlank()` mensyaratkan SEMUA 16 byte = `0xFF` ⇒ kartu ini
     * ditolak ⇒ "kartu misterius" ⇒ registrasi via UI gagal total.
     */
    @Test
    fun `kartu persona vendor - counter 0xFF dan saldo 0 - aktivasi berhasil`() {
        val reader = FakeCardReader()
        reader.seedRaw(
            MifareLayout.MAIN_VALUE_BLOCK,
            byteArrayOf(
                0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
                0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(),
                0xA5.toByte(), 0x6E.toByte(), 0xE6.toByte(), 0x8C.toByte(),
            ),
        )
        val activator = ValueBlockActivator(reader, keys())

        assertTrue("kartu persona vendor harus bisa diaktivasi", activator.activate())
        assertEquals("value block harus ditulis", 1, reader.writeCount)
        assertEquals(
            "harus menulis blok value block utama",
            listOf(MifareLayout.MAIN_VALUE_BLOCK),
            reader.writtenBlocks.toList(),
        )
    }

    @Test
    fun `kartu circulating bersaldo - tidak ditulis sama sekali`() {
        val reader = FakeCardReader()
        // Saldo 50.000, counter 0x05 ⇒ sudah pernah dipakai ⇒ jangan sentuh.
        reader.seedRaw(
            MifareLayout.MAIN_VALUE_BLOCK,
            ValueBlock(balance = 50_000, counter = 5).signedWithCounter(5).toRaw(),
        )
        val activator = ValueBlockActivator(reader, keys())

        // ⭐ Kartu ini MAC-nya VALID ⇒ "sudah aktif" ⇒ sukses idempoten
        // (tidak gagal), TAPI value block-nya TIDAK boleh ditulis ulang —
        // di sinilah saldo pelanggan 50.000 harus utuh.
        activator.activate()
        assertEquals("kartu circulating TIDAK boleh ditulis", 0, reader.writeCount)

        val vb = ValueBlock().parse(reader.rawBlock(MifareLayout.MAIN_VALUE_BLOCK)!!)
        assertEquals("saldo pelanggan harus utuh", 50_000, vb.balance)
        assertEquals("counter pelanggan harus utuh", 5, vb.counter)
    }

    @Test
    fun `kartu dengan counter terpakai tapi saldo 0 - tidak ditulis sama sekali`() {
        val reader = FakeCardReader()
        // Saldo 0 TAPI counter 0x07 ⇒ pernah dipakai ⇒ jangan sentuh.
        reader.seedRaw(
            MifareLayout.MAIN_VALUE_BLOCK,
            ValueBlock(balance = 0, counter = 7).signedWithCounter(7).toRaw(),
        )
        val activator = ValueBlockActivator(reader, keys())

        activator.activate()
        assertEquals("kartu terpakai TIDAK boleh ditulis", 0, reader.writeCount)

        val vb = ValueBlock().parse(reader.rawBlock(MifareLayout.MAIN_VALUE_BLOCK)!!)
        assertEquals("counter lama harus utuh", 7, vb.counter)
    }

    @Test
    fun `kartu dengan counter terpakai dan MAC rusak - aktivasi gagal tanpa menulis`() {
        val reader = FakeCardReader()
        // MAC rusak + counter pernah dipakai ⇒ fail-closed total.
        val raw = ValueBlock(balance = 0, counter = 9).signedWithCounter(9).toRaw()
        raw[15] = (raw[15].toInt() xor 0xFF).toByte()
        reader.seedRaw(MifareLayout.MAIN_VALUE_BLOCK, raw)
        val activator = ValueBlockActivator(reader, keys())

        assertFalse("kartu rusak & terpakai harus ditolak (fail-closed)", activator.activate())
        assertEquals("kartu rusak TIDAK boleh ditulis", 0, reader.writeCount)
    }

    @Test
    fun `kartu misterius - MAC rusak dan isi bukan 0xFF - aktivasi gagal tanpa menulis`() {
        val reader = FakeCardReader()
        // Isi "aneh": bukan 0xFF semua, tapi MAC-nya tidak valid.
        reader.seedRaw(
            MifareLayout.MAIN_VALUE_BLOCK,
            ByteArray(16) { if (it < 12) 0x5A.toByte() else 0x00 },
        )
        val activator = ValueBlockActivator(reader, keys())

        assertFalse("kartu misterius harus gagal (fail-closed)", activator.activate())
        assertEquals("kartu misterius TIDAK boleh ditulis", 0, reader.writeCount)
    }

    @Test
    fun `autentikasi gagal - aktivasi gagal tanpa menulis`() {
        val reader = blankCard()
        reader.authAlwaysFails = true
        val activator = ValueBlockActivator(reader, keys())

        assertFalse("auth gagal harus membuat aktivasi gagal", activator.activate())
        assertEquals("tidak boleh ada penulisan saat auth gagal", 0, reader.writeCount)
    }

    @Test
    fun `penulisan ditolak reader - aktivasi gagal`() {
        val reader = blankCard()
        reader.failWriteBlocks = setOf(MifareLayout.MAIN_VALUE_BLOCK)
        val activator = ValueBlockActivator(reader, keys())

        assertFalse("write yang ditolak harus membuat aktivasi gagal", activator.activate())
    }

    @Test
    fun `seluruh rangkaian aktivasi berjalan dalam satu scope exclusive`() {
        val reader = blankCard()
        val activator = ValueBlockActivator(reader, keys())

        activator.activate()

        assertTrue(
            "aktivasi harus memakai withExclusiveAccess",
            reader.exclusiveCallCount >= 1,
        )
        assertTrue(
            "pencilekan kartu harus terjadi DI DALAM scope exclusive",
            reader.findCardInsideExclusive,
        )
        assertTrue(
            "penulisan harus terjadi DI DALAM scope exclusive",
            reader.writeInsideExclusive,
        )
    }

    @Test
    fun `aktivasi gagal - kartu dilepas dari reader supaya reader tidak macet`() {
        val reader = blankCard()
        reader.authAlwaysFails = true
        val activator = ValueBlockActivator(reader, keys())

        assertFalse(activator.activate())

        assertTrue(
            "kartu WAJIB dilepas saat aktivasi gagal (dc_halt + dc_reset) — " +
                "kalau tidak, kartu tertinggal *selected* dan reader macet",
            reader.released,
        )
    }

    @Test
    fun `aktivasi kartu misterius - kartu dilepas dari reader`() {
        val reader = FakeCardReader()
        reader.seedRaw(
            MifareLayout.MAIN_VALUE_BLOCK,
            ByteArray(16) { if (it < 12) 0x5A.toByte() else 0x00 },
        )
        val activator = ValueBlockActivator(reader, keys())

        assertFalse(activator.activate())
        assertTrue("kartu misterius juga harus dilepas", reader.released)
    }

    @Test
    fun `aktivasi sukses - kartu tidak dilepas (tetap bisa lanjut dipakai)`() {
        val reader = blankCard()
        val activator = ValueBlockActivator(reader, keys())

        assertTrue(activator.activate())
        assertFalse("kartu yang berhasil diaktivasi tidak perlu dilepas", reader.released)
    }

    @Test
    fun `aktivasi memakai kunci sektor value block utama`() {
        val reader = blankCard()
        val activator = ValueBlockActivator(reader, keys())

        activator.activate()

        assertEquals(
            "harus autentikasi sektor value block utama",
            listOf(MifareLayout.sectorOf(MifareLayout.MAIN_VALUE_BLOCK)),
            reader.authenticatedSectors.toList(),
        )
        assertTrue(
            "kunci yang dipakai harus kunci sektor yang-mapping",
            reader.usedKeys.first().contentEquals(syntheticKey),
        )
    }
}
