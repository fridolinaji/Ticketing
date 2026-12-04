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
